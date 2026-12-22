package app.frames.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Jellyfin ist der eigene Medienserver neben Stremio-Addons und Webtor. Frames spielt dessen Dateien
 * direkt ab (statisch, ohne Umwandlung), zeigt „Weiter ansehen“ und „Neu“ auf Home und nimmt
 * Logos und Hintergründe des Servers, wenn er welche hat.
 *
 * Angemeldet wird mit Benutzername und Passwort oder mit Quick Connect. Gespeichert wird nur
 * das Zugangstoken, nie das Passwort.
 */
object Jellyfin {
    private const val CLIENT_NAME = "Frames"
    private const val CLIENT_VERSION = "0.5.0"

    /** Präfix der ids von Titeln, die nur auf dem Server liegen und keine IMDb-Nummer haben. */
    const val ID_PREFIX = "jellyfin:"

    /** Name, unter dem die Quellen in der Liste erscheinen. */
    const val SOURCE_NAME = "Jellyfin"

    /**
     * Macht aus dem, was jemand eintippt, die Grundadresse des Servers:
     * `192.168.1.5:8096` → `http://192.168.1.5:8096`, `https://jf.example.com/web/#/home` → `https://jf.example.com`.
     */
    fun normalize(address: String): String? {
        var text = address.trim()
        if (text.isEmpty() || " " in text) return null
        if (!text.startsWith("http://", true) && !text.startsWith("https://", true)) text = "http://$text"
        val parts = UrlParts.parse(text)?.takeIf { it.host.isNotEmpty() } ?: return null
        var path = parts.path
        // Die Weboberfläche liegt unter /web, die Schnittstelle eine Ebene darüber.
        val web = path.lastIndexOf("/web", ignoreCase = true)
        if (web >= 0 && path.substring(web + 4).let { it.isEmpty() || it.startsWith("/") }) path = path.substring(0, web)
        return "${parts.scheme}://${parts.authority}${path.trimEnd('/')}"
    }

    /** Kopfzeile, mit der sich jede Anfrage ausweist. Ohne Token für die Anmeldung selbst. */
    fun authorization(deviceName: String, deviceId: String, token: String?): String =
        "MediaBrowser " + listOfNotNull(
            "Client" to CLIENT_NAME, "Device" to deviceName, "DeviceId" to deviceId, "Version" to CLIENT_VERSION,
            token?.let { "Token" to it },
        ).joinToString(", ") { "${it.first}=\"${it.second.replace("\"", "")}\"" }

    /** Jellyfin rechnet Zeiten in Ticks zu 100 Nanosekunden. */
    fun seconds(ticks: Long): Double = ticks / 10_000_000.0
}

/** Was Frames vom Jellyfin-Server aufbewahrt. Liegt verschlüsselt auf dem Gerät. */
@Serializable
data class JellyfinServer(
    val url: String, val serverName: String, val userId: String, val userName: String, val accessToken: String,
    /** Kennung dieses Geräts beim Server. Bleibt gleich, damit der Server es wiedererkennt. */
    val deviceId: String,
) {
    override fun toString(): String = "JellyfinServer($serverName)"
}

/** Öffentliche Angaben des Servers, abrufbar ohne Anmeldung. */
data class JellyfinPublicInfo(val serverName: String, val version: String?, val id: String?)

/** Code für Quick Connect. `code` tippt man in der anderen App ein, `secret` bleibt in Frames. */
data class JellyfinQuickConnect(val code: String, val secret: String)

sealed class JellyfinError(message: String) : Exception(message) {
    class NotJellyfin : JellyfinError("Unter dieser Adresse antwortet kein Jellyfin-Server. Stimmen Adresse und Port (meist 8096)?")
    class WrongCredentials : JellyfinError("Benutzername oder Passwort stimmen nicht.")
    class QuickConnectDisabled :
        JellyfinError("Quick Connect ist auf diesem Server ausgeschaltet. Melde dich mit Passwort an oder schalte es im Dashboard ein.")

    class QuickConnectPending : JellyfinError("Der Code ist noch nicht bestätigt.")
    class Unauthorized : JellyfinError("Der Jellyfin-Server nimmt die Anmeldung nicht mehr an. Verbinde ihn in den Einstellungen neu.")
    class Server(val status: Int) : JellyfinError("Der Jellyfin-Server antwortet mit Fehler $status.")
}

data class JellyfinMediaStream(
    val type: String, val codec: String?, val width: Int?, val height: Int?,
    /** `DOVI`, `DOVIWithHDR10`, `HDR10`, `HDR10Plus`, `HLG` oder `SDR`. */
    val videoRangeType: String?,
    val channels: Int?, val profile: String?, val language: String?, val displayTitle: String?,
) {
    companion object {
        fun from(json: JsonObject) = JellyfinMediaStream(
            json.string("Type").orEmpty(), json.string("Codec"), json.int("Width"), json.int("Height"), json.string("VideoRangeType"),
            json.int("Channels"), json.string("Profile"), json.string("Language"), json.string("DisplayTitle"),
        )
    }
}

data class JellyfinMediaSource(
    val id: String, val name: String?, val container: String?, val size: Long?, val path: String?, val streams: List<JellyfinMediaStream>,
) {
    val video: JellyfinMediaStream? get() = streams.firstOrNull { it.type == "Video" }
    val audio: List<JellyfinMediaStream> get() = streams.filter { it.type == "Audio" }

    companion object {
        fun from(json: JsonObject) = JellyfinMediaSource(
            json.string("Id").orEmpty(), json.string("Name"), json.string("Container"), json.long("Size"), json.string("Path"),
            json.objects("MediaStreams", JellyfinMediaStream::from),
        )
    }
}

data class JellyfinItem(
    val id: String,
    val name: String,
    /** `Movie`, `Series`, `Episode`, `Season`. */
    val type: String,
    val seriesId: String?,
    val seriesName: String?,
    val season: Int?,
    val episode: Int?,
    val year: Int?,
    val overview: String?,
    val runTimeTicks: Long?,
    val communityRating: Double?,
    val genres: List<String>,
    val providerIds: Map<String, String>,
    val imageTags: Map<String, String>,
    val backdropTags: List<String>,
    val parentBackdropItemId: String?,
    val parentLogoItemId: String?,
    val parentThumbItemId: String?,
    val seriesPrimaryImageTag: String?,
    val playbackPositionTicks: Long?,
    val playedPercentage: Double?,
    val mediaSources: List<JellyfinMediaSource>,
    val people: List<String>,
) {
    /** IMDb-Nummer, wenn der Server sie kennt. Der Schlüssel heißt je nach Version „Imdb“ oder „IMDB“. */
    val imdbId: String? get() = providerIds.entries.firstOrNull { it.key.equals("imdb", true) }?.value?.ifEmpty { null }

    val isSeries: Boolean get() = type == "Series"
    val isEpisode: Boolean get() = type == "Episode"

    /** Gesehener Anteil zwischen 0 und 1, wenn begonnen. */
    val progress: Double? get() = playedPercentage?.takeIf { it > 0 }?.let { minOf(1.0, it / 100) }

    companion object {
        fun from(json: JsonObject): JellyfinItem? {
            val id = json.string("Id") ?: return null
            val user = json.obj("UserData")
            return JellyfinItem(
                id = id,
                name = json.string("Name") ?: id,
                type = json.string("Type").orEmpty(),
                seriesId = json.string("SeriesId"),
                seriesName = json.string("SeriesName"),
                season = json.int("ParentIndexNumber"),
                episode = json.int("IndexNumber"),
                year = json.int("ProductionYear"),
                overview = json.string("Overview"),
                runTimeTicks = json.long("RunTimeTicks"),
                communityRating = json.double("CommunityRating"),
                genres = json.strings("Genres"),
                providerIds = json.stringMap("ProviderIds"),
                imageTags = json.stringMap("ImageTags"),
                backdropTags = json.strings("BackdropImageTags"),
                parentBackdropItemId = json.string("ParentBackdropItemId"),
                parentLogoItemId = json.string("ParentLogoItemId"),
                parentThumbItemId = json.string("ParentThumbItemId"),
                seriesPrimaryImageTag = json.string("SeriesPrimaryImageTag"),
                playbackPositionTicks = user?.long("PlaybackPositionTicks"),
                playedPercentage = user?.double("PlayedPercentage"),
                mediaSources = json.objects("MediaSources", JellyfinMediaSource::from),
                people = json.objects("People") { it.string("Name").takeIf { _ -> it.string("Type") == "Actor" } },
            )
        }

        internal fun list(text: String): List<JellyfinItem> {
            val json = parseJson(text)
            val items = json as? JsonArray ?: json.asObject?.get("Items").asArray ?: return emptyList()
            return items.mapNotNull { it.asObject?.let(::from) }
        }
    }
}

/** Anmeldung am Server. Ohne gespeicherte Zugangsdaten nutzbar. */
class JellyfinAuth(val baseUrl: String, private val deviceName: String, private val deviceId: String, private val http: HttpTransport) {
    private suspend fun send(
        path: String, method: String = "GET", query: List<Pair<String, String>> = emptyList(), body: JsonObject? = null,
        failure: (Int) -> Exception,
    ): JsonObject {
        val headers = mutableMapOf("Accept" to "application/json", "Authorization" to Jellyfin.authorization(deviceName, deviceId, null))
        if (body != null) headers["Content-Type"] = "application/json"
        val response = http.send(HttpRequest(withQuery("$baseUrl/$path", query), method, headers, body?.toString(), 15))
        if (!response.isSuccess) throw failure(response.status)
        return runCatching { parseObject(response.text) }.getOrNull() ?: throw JellyfinError.NotJellyfin()
    }

    /** Prüft, ob unter der Adresse ein Jellyfin-Server antwortet. */
    suspend fun publicInfo(): JellyfinPublicInfo {
        val json = send("System/Info/Public") { JellyfinError.NotJellyfin() }
        return JellyfinPublicInfo(
            json.string("ServerName") ?: throw JellyfinError.NotJellyfin(), json.string("Version"),
            json.string("Id") ?: throw JellyfinError.NotJellyfin(),
        )
    }

    suspend fun signIn(username: String, password: String): JellyfinServer {
        val info = publicInfo()
        val json = send("Users/AuthenticateByName", "POST", body = buildJsonObject {
            put("Username", username)
            put("Pw", password)
        }) { if (it == 401 || it == 400) JellyfinError.WrongCredentials() else JellyfinError.Server(it) }
        return server(json, info)
    }

    /** Schritt 1 von Quick Connect: Code holen. */
    suspend fun initiateQuickConnect(): JellyfinQuickConnect {
        val json = send("QuickConnect/Initiate", "POST") {
            if (it == 401 || it == 403 || it == 400) JellyfinError.QuickConnectDisabled() else JellyfinError.Server(it)
        }
        return JellyfinQuickConnect(
            json.string("Code") ?: throw JellyfinError.NotJellyfin(), json.string("Secret") ?: throw JellyfinError.NotJellyfin(),
        )
    }

    /**
     * Schritt 2: einmal nachfragen. Ist der Code bestätigt, gibt es gleich die Zugangsdaten.
     * Wirft [JellyfinError.QuickConnectPending], solange niemand bestätigt hat.
     */
    suspend fun pollQuickConnect(code: JellyfinQuickConnect): JellyfinServer {
        val state = send("QuickConnect/Connect", query = listOf("secret" to code.secret)) { JellyfinError.Server(it) }
        if (state.bool("Authenticated") != true) throw JellyfinError.QuickConnectPending()
        val info = publicInfo()
        val json = send("Users/AuthenticateWithQuickConnect", "POST", body = buildJsonObject { put("Secret", code.secret) }) {
            JellyfinError.Server(it)
        }
        return server(json, info)
    }

    private fun server(json: JsonObject, info: JellyfinPublicInfo): JellyfinServer {
        val user = json.obj("User")
        return JellyfinServer(
            baseUrl, info.serverName, user?.string("Id") ?: throw JellyfinError.WrongCredentials(), user.string("Name").orEmpty(),
            json.string("AccessToken") ?: throw JellyfinError.WrongCredentials(), deviceId,
        )
    }
}

/** Alles, was nach der Anmeldung passiert: Listen für Home, Titel suchen, Quellen bauen. */
class JellyfinClient(val server: JellyfinServer, private val deviceName: String, private val http: HttpTransport) {
    val authorization: String get() = Jellyfin.authorization(deviceName, server.deviceId, server.accessToken)

    private fun url(path: String, query: List<Pair<String, String>> = emptyList()) = withQuery("${server.url}/$path", query)

    private suspend fun items(path: String, vararg query: Pair<String, String>): List<JellyfinItem> {
        val headers = mapOf("Accept" to "application/json", "Authorization" to authorization)
        val response = http.send(HttpRequest(url(path, query.toList()), headers = headers, timeoutSeconds = 15))
        if (response.status == 401) throw JellyfinError.Unauthorized()
        if (!response.isSuccess) throw JellyfinError.Server(response.status)
        return JellyfinItem.list(response.text)
    }

    /** Angefangene Filme und Folgen. */
    suspend fun resume(limit: Int = 20): List<JellyfinItem> = items(
        "UserItems/Resume", "userId" to server.userId, "limit" to limit.toString(), "mediaTypes" to "Video",
        "fields" to ITEM_FIELDS, "enableImageTypes" to "Primary,Backdrop,Thumb,Logo",
    )

    /** Zuletzt hinzugefügt, Filme oder Serien. */
    suspend fun latest(type: String, limit: Int = 24): List<JellyfinItem> = items(
        "Items/Latest", "userId" to server.userId, "limit" to limit.toString(),
        "includeItemTypes" to if (type == "series") "Series" else "Movie", "fields" to ITEM_FIELDS, "groupItems" to "true",
    )

    suspend fun item(id: String): JellyfinItem? =
        items("Items", "userId" to server.userId, "ids" to id, "fields" to ITEM_FIELDS).firstOrNull()

    suspend fun episodes(seriesId: String): List<JellyfinItem> =
        items("Shows/$seriesId/Episodes", "userId" to server.userId, "fields" to ITEM_FIELDS)

    /**
     * Sucht einen Film oder eine Serie über den Namen und gleicht dann die IMDb-Nummer ab.
     * Ohne passende Nummer zählt ein Treffer mit gleichem Namen und Jahr.
     */
    suspend fun find(imdbId: String?, name: String, year: Int?, series: Boolean): JellyfinItem? = bestMatch(
        items(
            "Items", "userId" to server.userId, "recursive" to "true", "searchTerm" to name, "limit" to "30",
            "includeItemTypes" to if (series) "Series" else "Movie", "fields" to ITEM_FIELDS,
        ),
        imdbId, name, year,
    )

    /** Bildadresse. Ohne Token: Jellyfin gibt Bilder ohne Anmeldung heraus. */
    fun imageUrl(itemId: String, kind: String, maxWidth: Int = 1280): String =
        url("Items/$itemId/Images/$kind", listOf("maxWidth" to maxWidth.toString(), "quality" to "90"))

    /** Breites Bild für Kacheln: eigenes Vorschaubild, sonst Hintergrund, sonst der des Elterntitels. */
    fun landscapeUrl(item: JellyfinItem): String? = when {
        "Thumb" in item.imageTags -> imageUrl(item.id, "Thumb", 960)
        item.backdropTags.isNotEmpty() -> imageUrl(item.id, "Backdrop", 960)
        item.isEpisode && "Primary" in item.imageTags -> imageUrl(item.id, "Primary", 960)
        item.parentThumbItemId != null -> imageUrl(item.parentThumbItemId, "Thumb", 960)
        item.parentBackdropItemId != null -> imageUrl(item.parentBackdropItemId, "Backdrop", 960)
        else -> null
    }

    fun logoUrl(item: JellyfinItem): String? =
        if ("Logo" in item.imageTags) imageUrl(item.id, "Logo", 800) else item.parentLogoItemId?.let { imageUrl(it, "Logo", 800) }

    fun posterUrl(item: JellyfinItem): String? = when {
        item.isEpisode && item.seriesId != null && item.seriesPrimaryImageTag != null -> imageUrl(item.seriesId, "Primary", 480)
        "Primary" in item.imageTags -> imageUrl(item.id, "Primary", 480)
        else -> null
    }

    /**
     * Ein Titel des Servers als [Meta]. Mit IMDb-Nummer trägt er sie als id, damit Details und Addon-Quellen
     * wie gewohnt funktionieren. Sonst `jellyfin:<id>`.
     */
    fun meta(item: JellyfinItem, episodes: List<JellyfinItem> = emptyList()): Meta {
        val isSeries = item.isSeries || item.isEpisode
        val id = if (item.isEpisode && item.seriesId != null) Jellyfin.ID_PREFIX + item.seriesId
        else item.imdbId ?: (Jellyfin.ID_PREFIX + item.id)
        return Meta(
            id = id,
            type = if (isSeries) "series" else "movie",
            name = if (item.isEpisode) item.seriesName ?: item.name else item.name,
            poster = posterUrl(item),
            background = if (item.backdropTags.isEmpty()) item.parentBackdropItemId?.let { imageUrl(it, "Backdrop", 1920) }
            else imageUrl(item.id, "Backdrop", 1920),
            logo = logoUrl(item),
            description = item.overview,
            releaseInfo = item.year?.toString(),
            runtime = item.runTimeTicks?.let { "${(Jellyfin.seconds(it) / 60).toInt()} min" },
            genres = item.genres,
            imdbRating = item.communityRating?.let { String.format(Locale.ROOT, "%.1f", it) },
            cast = item.people,
            videos = episodes.map { episode ->
                Video(
                    id = "$id:${episode.season ?: 0}:${episode.episode ?: 0}", title = episode.name, season = episode.season ?: 0,
                    episode = episode.episode, thumbnail = imageUrl(episode.id, "Primary", 640), overview = episode.overview,
                )
            },
            defaultVideoId = if (isSeries) null else id,
        )
    }

    /** Direkter Link zur Datei: statisch, also ohne dass der Server umwandelt. */
    fun streamUrl(itemId: String, source: JellyfinMediaSource): String = url(
        "Videos/$itemId/stream",
        listOfNotNull(
            "static" to "true", "mediaSourceId" to source.id, "deviceId" to server.deviceId, "api_key" to server.accessToken,
            source.container?.let { "container" to it },
        ),
    )

    /**
     * Je Fassung des Titels eine Quelle, beschriftet wie die Addon-Quellen, damit Auflösung, HDR und Ton
     * als Badges erscheinen.
     */
    fun streams(item: JellyfinItem): List<Stream> = item.mediaSources.map { source ->
        val video = source.video
        val range = video?.videoRangeType?.uppercase().orEmpty()
        val tags = buildList {
            if (video?.height != null && video.width != null) add(resolutionLabel(video.width, video.height))
            when {
                range.startsWith("DOVI") -> add("DV")
                range == "HDR10PLUS" -> add("HDR10+")
                range == "HDR10" || range == "HDR" -> add("HDR10")
                range == "HLG" -> add("HLG")
            }
            video?.codec?.uppercase()?.let { add(if (it == "H265") "HEVC" else it) }
            source.audio.firstOrNull()?.let { audio ->
                val codec = audio.codec.orEmpty().uppercase()
                add(if (codec == "TRUEHD") "TrueHD" else if (codec == "EAC3") "DDP" else codec)
                audio.channels?.let { add(if (it >= 8) "7.1" else if (it >= 6) "5.1" else "2.0") }
                if (audio.profile.orEmpty().contains("atmos", true) || audio.displayTitle.orEmpty().contains("atmos", true)) add("Atmos")
            }
        }
        val file = source.path?.substringAfterLast('/')?.substringAfterLast('\\') ?: source.name ?: item.name
        Stream(
            url = streamUrl(item.id, source),
            name = "[JF] ${Jellyfin.SOURCE_NAME}\n${server.serverName}",
            title = "$file\n${tags.joinToString(" ")}",
            filename = file, videoSize = source.size, bingeGroup = "jellyfin|${server.serverName}",
            requestHeaders = mapOf("Authorization" to authorization),
        )
    }

    /**
     * Quellen für eine Stremio-id: `tt123` (Film), `tt123:1:2` (Folge) oder `jellyfin:<id>[:staffel:folge]`.
     * Name und Jahr helfen, wenn der Server keine IMDb-Nummer kennt.
     */
    suspend fun streams(videoId: String, type: String, name: String, year: Int?): List<Stream> {
        val parts = videoId.split(":").filter { it.isNotEmpty() }
        val own = videoId.startsWith(Jellyfin.ID_PREFIX)
        val first = if (own) 2 else 1
        val season = parts.getOrNull(first)?.toIntOrNull()
        val number = parts.getOrNull(first + 1)?.toIntOrNull()
        val isEpisode = season != null && number != null
        val base = (if (own) item(parts.getOrNull(1).orEmpty()) else find(parts.firstOrNull(), name, year, type == "series" || isEpisode))
            ?: return emptyList()
        val target = if (isEpisode) {
            episodes(if (base.isEpisode) base.seriesId ?: base.id else base.id)
                .firstOrNull { it.season == season && it.episode == number } ?: return emptyList()
        } else {
            base
        }
        // Listen bringen Fassungen nicht immer mit, dann einzeln nachfragen.
        return streams(if (target.mediaSources.isEmpty()) item(target.id) ?: target else target)
    }

    companion object {
        private const val ITEM_FIELDS = "ProviderIds,Overview,Genres,MediaSources,ParentId,People"

        fun bestMatch(items: List<JellyfinItem>, imdbId: String?, name: String, year: Int?): JellyfinItem? {
            if (imdbId != null) items.firstOrNull { it.imdbId == imdbId }?.let { return it }
            val wanted = simplify(name)
            return items.firstOrNull { item ->
                simplify(item.name) == wanted && (year == null || item.year == null || abs(item.year - year) <= 1) &&
                    (imdbId == null || item.imdbId == null)
            }
        }

        private fun simplify(name: String): String = foldAccents(name).filter { it.isLetterOrDigit() }

        fun resolutionLabel(width: Int, height: Int): String = when {
            width >= 3200 || height >= 1800 -> "2160p"
            width >= 1800 || height >= 1000 -> "1080p"
            width >= 1200 || height >= 700 -> "720p"
            else -> "${height}p"
        }
    }
}

/** Kleinbuchstaben ohne Akzente, für Vergleiche: „Rückblick“ wird „ruckblick“. */
internal fun foldAccents(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

/** Vergleicht Namen ohne Groß- und Kleinschreibung, Akzente und Satzzeichen. */
fun normalizedName(text: String): String =
    foldAccents(text).map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }.joinToString(" ")
