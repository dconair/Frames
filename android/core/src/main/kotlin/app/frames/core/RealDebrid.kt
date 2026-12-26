package app.frames.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.time.Duration
import java.time.Instant

/**
 * Real-Debrid holt Torrents auf seinen Servern und gibt Frames einen gewöhnlichen Link zur Datei.
 * Auf dem Gerät läuft dabei kein Torrent, es passt also zur Regel von Frames.
 *
 * Angemeldet wird über den Gerätecode (wie auf dem Fernseher üblich) oder mit dem privaten API-Schlüssel
 * von real-debrid.com/apitoken. Schlüssel und Tokens gehören nie in Logs oder Meldungen.
 */
object RealDebrid {
    const val REST_URL = "https://api.real-debrid.com/rest/1.0/"
    const val OAUTH_URL = "https://api.real-debrid.com/oauth/v2/"

    /** Die Client-ID, die Real-Debrid für quelloffene Apps freigibt. */
    const val OPEN_SOURCE_CLIENT_ID = "X245A4XAIBGVM"
    const val DEVICE_GRANT = "http://oauth.net/grant_type/device/1.0"

    /** Hier gibt man den Gerätecode ein. */
    const val DEVICE_URL = "https://real-debrid.com/device"

    /** Hier steht der private API-Schlüssel. */
    const val TOKEN_PAGE_URL = "https://real-debrid.com/apitoken"
}

/** Was Frames von Real-Debrid aufbewahrt. Liegt verschlüsselt auf dem Gerät. */
@Serializable
data class RealDebridCredentials(
    val kind: Kind,
    val accessToken: String,
    val refreshToken: String? = null,
    val clientId: String? = null,
    val clientSecret: String? = null,
    val expiresAtMillis: Long? = null,
) {
    /** `DEVICE`: über den Gerätecode verbunden, läuft ab und wird erneuert. `API_TOKEN`: privater Schlüssel, läuft nicht ab. */
    @Serializable
    enum class Kind { DEVICE, API_TOKEN }

    /** Eine Minute Puffer, damit ein Token nicht mitten in einer Anfrage abläuft. */
    fun needsRefresh(now: Instant = Instant.now()): Boolean =
        kind == Kind.DEVICE && expiresAtMillis != null && expiresAtMillis - now.toEpochMilli() < 60_000

    override fun toString(): String = "RealDebridCredentials($kind)"

    companion object {
        fun apiToken(token: String) = RealDebridCredentials(Kind.API_TOKEN, token.trim())

        /** Ein privater Schlüssel hat bei Real-Debrid 52 Zeichen aus Großbuchstaben und Ziffern. */
        fun looksLikeApiToken(text: String): Boolean {
            val value = text.trim()
            return value.length in 20..80 && value.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
        }
    }
}

/** Der Code, den der Nutzer auf real-debrid.com/device eintippt. */
data class RealDebridDeviceCode(
    val deviceCode: String, val userCode: String, val intervalSeconds: Double, val expiresAt: Instant, val verificationUrl: String,
)

/** Das Konto, wie `/user` es beschreibt. */
data class RealDebridUser(val username: String, val isPremium: Boolean, val expiration: Instant?) {
    /** Ganze Tage bis zum Ende von Premium, `null` ohne Datum. */
    fun premiumDaysLeft(now: Instant = Instant.now()): Int? =
        if (!isPremium || expiration == null) null else maxOf(0, Duration.between(now, expiration).toDays().toInt())
}

sealed class RealDebridError(message: String) : Exception(message) {
    /** Token ungültig oder zurückgezogen. Neu verbinden. */
    class BadToken : RealDebridError("Real-Debrid nimmt die Anmeldung nicht mehr an. Verbinde Real-Debrid in den Einstellungen neu.")

    /** Kein Premium, gesperrt oder für die Aktion nicht freigegeben. */
    class NotPremium : RealDebridError("Real-Debrid liefert Torrents nur mit Premium. Prüfe dein Konto auf real-debrid.com.")

    /** Der Nutzer hat den Code noch nicht bestätigt. */
    class AuthorizationPending : RealDebridError("Der Code ist noch nicht bestätigt.")
    class CodeExpired : RealDebridError("Der Code ist abgelaufen. Fordere einen neuen an.")

    /** Die Datei liegt noch nicht bei Real-Debrid. Fortschritt in Prozent, wenn bekannt. */
    class NotCached(val progress: Int?) : RealDebridError(
        "Real-Debrid lädt diese Datei gerade erst herunter${progress?.let { " ($it %)" } ?: ""}. Nimm solange eine Quelle mit ⚡ " +
            "oder versuch es in ein paar Minuten wieder. Der Download läuft bei Real-Debrid weiter.",
    )

    class TorrentFailed(val reason: String) :
        RealDebridError("Real-Debrid kann diesen Torrent nicht laden ($reason). Nimm eine andere Quelle.")

    class NoVideoFile : RealDebridError("In diesem Torrent steckt keine Videodatei. Nimm eine andere Quelle.")
    class TooManyRequests : RealDebridError("Real-Debrid bremst gerade die Anfragen. Versuch es in einer Minute noch einmal.")
    class ServiceUnavailable : RealDebridError("Real-Debrid ist gerade nicht erreichbar. Versuch es gleich noch einmal.")
    class Api(val code: Int?, text: String) : RealDebridError("Real-Debrid meldet: $text")

    companion object {
        /** Ordnet die Fehlercodes aus der API-Dokumentation zu. */
        fun from(status: Int, code: Int?, message: String?): RealDebridError = when (code) {
            8 -> BadToken()
            9, 14, 15, 20 -> NotPremium()
            5, 34 -> TooManyRequests()
            25 -> ServiceUnavailable()
            29 -> TorrentFailed("zu groß")
            30 -> TorrentFailed("ungültig")
            35 -> TorrentFailed("gesperrt")
            else -> when (status) {
                401 -> BadToken()
                403 -> NotPremium()
                429 -> TooManyRequests()
                // Störungen beim Dienst sagen nichts über die Anmeldung aus.
                in 500..599 -> ServiceUnavailable()
                else -> Api(code, message ?: "Fehler $status")
            }
        }

        internal fun from(response: HttpResponse): RealDebridError {
            val json = runCatching { parseObject(response.text) }.getOrNull()
            return from(response.status, json?.int("error_code"), json?.string("error"))
        }
    }
}

/** Anmeldung über den Gerätecode, wie Real-Debrid sie für quelloffene Apps vorsieht. */
class RealDebridAuth(private val http: HttpTransport, private val clientId: String = RealDebrid.OPEN_SOURCE_CLIENT_ID) {
    /** Schritt 1: Code holen, den der Nutzer auf real-debrid.com/device eintippt. */
    suspend fun requestDeviceCode(now: Instant = Instant.now()): RealDebridDeviceCode {
        val json = send(HttpRequest(withQuery(RealDebrid.OAUTH_URL + "device/code", listOf("client_id" to clientId, "new_credentials" to "yes"))))
        return RealDebridDeviceCode(
            deviceCode = json.string("device_code") ?: throw FramesError.Decoding("Gerätecode fehlt"),
            userCode = json.string("user_code") ?: throw FramesError.Decoding("Gerätecode fehlt"),
            intervalSeconds = maxOf(2.0, json.double("interval") ?: 5.0),
            expiresAt = now.plusSeconds(json.long("expires_in") ?: 600),
            verificationUrl = json.string("verification_url") ?: RealDebrid.DEVICE_URL,
        )
    }

    /**
     * Schritt 2 und 3: fragt einmal nach, ob der Code bestätigt ist. Wenn ja, gibt es gleich das Token.
     * Wirft [RealDebridError.AuthorizationPending], solange der Nutzer noch nicht bestätigt hat.
     */
    suspend fun poll(code: RealDebridDeviceCode, now: Instant = Instant.now()): RealDebridCredentials {
        if (!now.isBefore(code.expiresAt)) throw RealDebridError.CodeExpired()
        val response = http.send(
            HttpRequest(withQuery(RealDebrid.OAUTH_URL + "device/credentials", listOf("client_id" to clientId, "code" to code.deviceCode))),
        )
        // Bis zur Bestätigung antwortet Real-Debrid mit einem Fehler.
        val json = if (response.isSuccess) runCatching { parseObject(response.text) }.getOrNull() else null
        val id = json?.string("client_id") ?: throw RealDebridError.AuthorizationPending()
        val secret = json.string("client_secret") ?: throw RealDebridError.AuthorizationPending()
        return token(id, secret, code.deviceCode, now)
    }

    /** Holt mit dem Refresh-Token ein neues Zugangstoken. */
    suspend fun refresh(credentials: RealDebridCredentials, now: Instant = Instant.now()): RealDebridCredentials {
        if (credentials.kind != RealDebridCredentials.Kind.DEVICE) return credentials
        return token(
            credentials.clientId ?: return credentials, credentials.clientSecret ?: return credentials,
            credentials.refreshToken ?: return credentials, now,
        ).let { it.copy(refreshToken = it.refreshToken ?: credentials.refreshToken) }
    }

    private suspend fun token(id: String, secret: String, code: String, now: Instant): RealDebridCredentials {
        val json = send(
            HttpRequest(
                RealDebrid.OAUTH_URL + "token", "POST", mapOf("Content-Type" to "application/x-www-form-urlencoded"),
                formBody(listOf("client_id" to id, "client_secret" to secret, "code" to code, "grant_type" to RealDebrid.DEVICE_GRANT)),
            ),
        )
        return RealDebridCredentials(
            RealDebridCredentials.Kind.DEVICE,
            accessToken = json.string("access_token") ?: throw FramesError.Decoding("Token fehlt"),
            refreshToken = json.string("refresh_token"), clientId = id, clientSecret = secret,
            expiresAtMillis = json.long("expires_in")?.let { now.toEpochMilli() + it * 1000 },
        )
    }

    private suspend fun send(request: HttpRequest): JsonObject {
        val response = http.send(request)
        if (!response.isSuccess) throw RealDebridError.from(response)
        return parseObject(response.text)
    }
}

/** Hält die Zugangsdaten, erneuert das Token rechtzeitig und meldet neue Daten zum Speichern. */
class RealDebridAccount(
    credentials: RealDebridCredentials,
    private val http: HttpTransport,
    private val now: () -> Instant = Instant::now,
    private val store: (RealDebridCredentials) -> Unit = {},
) {
    @Volatile
    var currentCredentials: RealDebridCredentials = credentials
        private set
    private val auth = RealDebridAuth(http)
    private val refreshing = Mutex()

    suspend fun user(): RealDebridUser {
        val json = rest("GET", "user")
        return RealDebridUser(json.string("username") ?: "", json.string("type") == "premium", json.date("expiration"))
    }

    /** Die zuletzt hinzugefügten Torrents, um vorhandene wiederzuverwenden statt neue anzulegen. */
    internal suspend fun torrents(limit: Int = 100): List<RealDebridTorrent> {
        val text = send("GET", "torrents?limit=$limit", null)
        if (text.isEmpty()) return emptyList()
        return runCatching { parseJson(text) }.getOrNull().asArray.orEmpty().mapNotNull { it.asObject?.let(RealDebridTorrent::from) }
    }

    internal suspend fun addMagnet(magnet: String): String =
        rest("POST", "torrents/addMagnet", listOf("magnet" to magnet)).string("id") ?: throw FramesError.Decoding("Torrent ohne id")

    internal suspend fun info(id: String): RealDebridTorrent =
        RealDebridTorrent.from(rest("GET", "torrents/info/$id")) ?: throw FramesError.Decoding("Torrent unlesbar")

    internal suspend fun selectFiles(id: String, files: List<Int>) {
        rest("POST", "torrents/selectFiles/$id", listOf("files" to files.joinToString(",")))
    }

    internal suspend fun delete(id: String) {
        attempt { rest("DELETE", "torrents/delete/$id") }
    }

    internal suspend fun unrestrict(link: String): String =
        validUrl(rest("POST", "unrestrict/link", listOf("link" to link)).string("download")) ?: throw FramesError.Decoding("Link ohne download")

    private suspend fun rest(method: String, path: String, form: List<Pair<String, String>>? = null): JsonObject {
        val text = send(method, path, form)
        return if (text.isEmpty()) JsonObject(emptyMap()) else parseObject(text)
    }

    private suspend fun send(method: String, path: String, form: List<Pair<String, String>>?, retried: Boolean = false): String {
        if (currentCredentials.needsRefresh(now())) refresh(currentCredentials)
        val used = currentCredentials
        val headers = mutableMapOf("Authorization" to "Bearer ${used.accessToken}")
        if (form != null) headers["Content-Type"] = "application/x-www-form-urlencoded"
        val response = http.send(HttpRequest(RealDebrid.REST_URL + path, method, headers, form?.let(::formBody)))
        if (response.isSuccess) return response.text
        val error = RealDebridError.from(response)
        // Ein abgelaufenes Token einmal erneuern und die Anfrage wiederholen.
        if (error is RealDebridError.BadToken && !retried && used.kind == RealDebridCredentials.Kind.DEVICE && used.refreshToken != null) {
            refresh(used)
            return send(method, path, form, retried = true)
        }
        throw error
    }

    /** Erneuert nur, wenn nicht schon eine andere Anfrage dasselbe getan hat: ein Refresh-Token gilt nur einmal. */
    private suspend fun refresh(stale: RealDebridCredentials) = refreshing.withLock {
        if (currentCredentials != stale) return@withLock
        currentCredentials = try {
            auth.refresh(stale, now())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: RealDebridError) {
            // Ungültig ist die Anmeldung erst, wenn Real-Debrid sie ablehnt. Kein Netz, eine Störung oder zu viele
            // Anfragen dürfen die Verbindung nicht kosten.
            throw if (error is RealDebridError.ServiceUnavailable || error is RealDebridError.TooManyRequests) error else RealDebridError.BadToken()
        }
        store(currentCredentials)
    }
}

/** Ein Torrent bei Real-Debrid, wie `/torrents/info` ihn beschreibt. */
internal data class RealDebridTorrent(
    val id: String, val hash: String, val status: String, val progress: Int?, val files: List<File>, val links: List<String>,
) {
    data class File(val id: Int, val path: String, val bytes: Long, val selected: Boolean) {
        val name: String get() = path.substringAfterLast('/')
    }

    val isReady: Boolean get() = status == "downloaded"
    val isWorking: Boolean get() = status in setOf("queued", "downloading", "compressing", "uploading", "magnet_conversion")
    val hasFailed: Boolean get() = status in setOf("magnet_error", "error", "virus", "dead")

    /** Der Link zur Datei. Real-Debrid gibt einen Link je gewählter Datei aus, in der Reihenfolge der Datei-ids. */
    fun link(fileId: Int): String? {
        val index = files.filter { it.selected }.map { it.id }.sorted().indexOf(fileId)
        // Ältere Torrents mit nur einem Link: der gehört zur einzigen Datei.
        return if (index in links.indices) links[index] else links.singleOrNull()
    }

    companion object {
        fun from(json: JsonObject): RealDebridTorrent? = RealDebridTorrent(
            id = json.string("id") ?: return null,
            hash = json.string("hash").orEmpty().lowercase(),
            status = json.string("status").orEmpty(),
            progress = json.double("progress")?.toInt(),
            files = json.objects("files") { file ->
                file.int("id")?.let { File(it, file.string("path").orEmpty(), file.long("bytes") ?: 0, file.int("selected") == 1) }
            },
            links = json.strings("links"),
        )
    }
}
