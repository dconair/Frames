package app.frames

import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import app.frames.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.Instant

val LocalAppModel = staticCompositionLocalOf<AppModel> { error("Kein AppModel") }

/** Eine Meldung unter einem Formular: Text und ob es ein Fehler ist. */
data class Note(val text: String, val isError: Boolean)

/** Zustand der ganzen App: Anmeldung, Addons, Bibliothek, Einstellungen. */
class AppModel(val store: SessionStore, val http: HttpTransport = OkHttpTransport()) {
    /** `SETUP` ist die geführte Ersteinrichtung nach der Anmeldung: Real-Debrid, Webtor, Jellyfin, Addons, Test. */
    enum class Phase { LAUNCHING, LOGGED_OUT, SETUP, READY }

    /** Lebt so lange wie die App. Was hier läuft, übersteht das Schließen einer Seite. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val api = StremioApi(http)
    private val client = AddonClient(http)
    val content = ContentService(client)
    val connectionCheck = ConnectionCheck(api, client, content)
    val realDebridAuth = RealDebridAuth(http)

    var phase by mutableStateOf(Phase.LAUNCHING)
        private set
    var session by mutableStateOf<AuthSession?>(null)
        private set
    var addons by mutableStateOf<List<InstalledAddon>>(emptyList())
        private set
    var library by mutableStateOf<List<LibraryItem>>(emptyList())
        private set
    var isBusy by mutableStateOf(false)
        private set
    var lastSync by mutableStateOf<Instant?>(null)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set

    /** Solange der Player läuft, gehört ihm der ganze Bildschirm. */
    var isPlayerActive by mutableStateOf(false)

    private var storedSettings by mutableStateOf(store.settings)
    var settings: PlaybackSettings
        get() = storedSettings
        set(value) {
            storedSettings = value
            store.settings = value
        }

    /** Ein Titel, den ein Link von außen öffnen soll. */
    var deepLink by mutableStateOf<MetaRoute?>(null)

    /** Real-Debrid, wenn verbunden. Daran hängt, ob Torrents aus den Addons abspielbar sind. */
    var realDebrid by mutableStateOf<RealDebridAccount?>(null)
        private set
    var realDebridUser by mutableStateOf<RealDebridUser?>(null)
        private set
    var jellyfin by mutableStateOf<JellyfinServer?>(null)
        private set
    var jellyfinShelves by mutableStateOf<List<JellyfinShelf>>(emptyList())
        private set
    var tmdbKey by mutableStateOf<String?>(null)
        private set
    var fanartKey by mutableStateOf<String?>(null)
        private set

    private val discLabels = DiscLabelService(http)
    private val artworkCache = HashMap<String, Artwork?>()
    private val catalogCache = HashMap<String, List<Meta>>()
    private val metaCache = HashMap<String, Meta>()

    /** Nur zum Testen ohne Konto: Stremios Grundausstattung an Addons. */
    private var isGuest = false

    // MARK: Anmeldung

    /** Beim Start: gespeicherte Sitzung wieder aufnehmen und Addons laden. */
    suspend fun start(guest: Boolean) {
        if (phase != Phase.LAUNCHING) return
        if (guest) {
            isGuest = true
            phase = Phase.READY
            refresh()
            return
        }
        store.realDebrid?.let { realDebrid = account(it) }
        jellyfin = store.jellyfin
        tmdbKey = store.tmdbKey
        fanartKey = store.fanartKey
        val saved = store.session
        if (saved == null) {
            phase = Phase.LOGGED_OUT
            return
        }
        session = saved
        phase = if (store.isSetupCompleted) Phase.READY else Phase.SETUP
        refresh()
    }

    suspend fun login(email: String, password: String) {
        if (email.isBlank() || password.isEmpty()) {
            errorMessage = "Bitte E-Mail und Passwort eingeben."
            return
        }
        isBusy = true
        errorMessage = null
        try {
            val fresh = api.login(email.trim(), password)
            store.session = fresh
            session = fresh
            phase = if (store.isSetupCompleted) Phase.READY else Phase.SETUP
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            errorMessage = describe(error)
            return
        } finally {
            isBusy = false
        }
        refresh()
    }

    fun logout() {
        val key = session?.authKey
        store.session = null
        session = null
        addons = emptyList()
        library = emptyList()
        catalogCache.clear()
        lastSync = null
        phase = Phase.LOGGED_OUT
        if (key != null) scope.launch { runCatching { api.logout(key) } }
    }

    /** Lädt Addons und Bibliothek neu aus dem Stremio-Konto. */
    suspend fun refresh() {
        val key = session?.authKey
        if (key == null && !isGuest) return
        isBusy = true
        try {
            coroutineScope {
                val loadedAddons = async { api.addonCollection(key) }
                val loadedLibrary = async { key?.let { quietly { api.libraryItems(it) } } }
                val shelves = async { refreshJellyfin() }
                val fresh = loadedAddons.await()
                if (fresh.map { it.id } != addons.map { it.id }) catalogCache.clear()
                addons = fresh
                loadedLibrary.await()?.let { library = it }
                shelves.await()
            }
            lastSync = Instant.now()
            errorMessage = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (error is FramesError.Api && error.code == 1) {
                // Die Sitzung gilt nicht mehr, etwa nach einer Passwortänderung.
                logout()
                errorMessage = error.text
            } else {
                errorMessage = describe(error)
            }
        } finally {
            isBusy = false
        }
    }

    /** Position in Sekunden, an der dieses Video zuletzt verlassen wurde. */
    fun resumePosition(metaId: String, videoId: String): Double? = library.resumePosition(metaId, videoId)

    /**
     * Meldet den Wiedergabestand ans Stremio-Konto, damit „Weiter ansehen“ auf allen Geräten stimmt.
     * Schlägt das fehl, läuft die Wiedergabe ungestört weiter. Der nächste Versuch kommt von selbst.
     */
    fun saveProgress(progress: WatchProgress) {
        val key = session?.authKey
        if (!progress.isWorthSaving || key == null) return
        scope.launch {
            val saved = quietly { api.saveProgress(progress, key) } ?: return@launch
            library = if (library.any { it.id == saved.id }) library.map { if (it.id == saved.id) saved else it } else library + saved
        }
    }

    /** Öffnet, was ein Link wie `frames://detail?type=movie&id=tt123` meint. */
    fun open(url: String) {
        val parts = UrlParts.parse(url) ?: return
        if (parts.scheme != "frames" || parts.host != "detail") return
        val items = parts.queryItems.toMap()
        val type = items["type"]?.ifEmpty { null } ?: return
        val id = items["id"]?.ifEmpty { null } ?: return
        deepLink = MetaRoute(type, id, library.firstOrNull { it.id == id }?.name ?: "")
    }

    /**
     * Installiert ein Addon über seine Adresse im Stremio-Konto. Die Adresse selbst taucht in keiner Meldung auf:
     * sie trägt oft einen persönlichen Schlüssel.
     */
    suspend fun installAddon(address: String): Note {
        val url = AddonAddress.normalize(address)
            ?: return Note("Das ist keine Addon-Adresse. Sie beginnt mit https:// und endet auf /manifest.json.", true)
        val key = session?.authKey ?: return Note("Melde dich erst mit deinem Stremio-Konto an.", true)
        val name = try {
            api.installAddon(url, key).name
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return Note(
                when {
                    error is FramesError.Http && error.status in setOf(401, 403, 404) ->
                        "Unter dieser Adresse antwortet kein Addon. Ist sie vollständig und noch gültig?"
                    error is FramesError.Decoding -> "Unter dieser Adresse liegt kein Stremio-Addon."
                    else -> describe(error)
                },
                true,
            )
        }
        refresh()
        return Note("$name ist installiert", false)
    }

    // MARK: Einrichtung

    fun finishSetup() {
        if (!isGuest) store.isSetupCompleted = true
        phase = Phase.READY
    }

    fun openSetup() {
        if (session != null || isGuest) phase = Phase.SETUP
    }

    // MARK: Real-Debrid

    val isRealDebridConnected: Boolean get() = realDebrid != null

    // Erneuerte Tokens gleich sichern, sonst wäre nach dem nächsten Start das alte Refresh-Token verbraucht.
    private fun account(credentials: RealDebridCredentials) = RealDebridAccount(credentials, http) { store.realDebrid = it }

    /** Prüft die Zugangsdaten mit einer Anfrage an `/user` und behält sie nur, wenn das klappt. */
    suspend fun connectRealDebrid(credentials: RealDebridCredentials): RealDebridUser {
        val account = account(credentials)
        val user = account.user()
        store.realDebrid = account.currentCredentials
        realDebrid = account
        realDebridUser = user
        return user
    }

    fun disconnectRealDebrid() {
        store.realDebrid = null
        realDebrid = null
        realDebridUser = null
    }

    suspend fun refreshRealDebridUser() {
        val account = realDebrid ?: return
        try {
            realDebridUser = account.user()
        } catch (error: RealDebridError.BadToken) {
            // Zurückgezogen oder abgelaufen: nicht stillschweigend weiterverwenden.
            disconnectRealDebrid()
            errorMessage = error.message
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
    }

    /** Löst beim Abspielen Webtor-Links und Torrents auf. Torrents gehen an Real-Debrid, wenn verbunden. */
    val linkResolver: StreamLinkResolver
        get() = StreamLinkResolver(torrents = realDebrid?.let { account -> { ref -> RealDebridTorrentResolver(account).resolve(ref) } })

    // MARK: Inhalte

    /** Titel eines Katalogs. Einmal geladen, stehen sie beim Wechsel zwischen den Bereichen sofort wieder da. */
    suspend fun catalog(ref: CatalogRef): List<Meta> = catalogCache[ref.id]
        ?: quietly { content.catalog(ref).metas }?.also { if (it.isNotEmpty()) catalogCache[ref.id] = it } ?: emptyList()

    fun cachedCatalog(ref: CatalogRef): List<Meta>? = catalogCache[ref.id]

    /** Quellen aller Addons für einen Titel, dazu die Fassungen auf dem Jellyfin-Server. */
    suspend fun streams(item: PlaybackItem): List<SourcedStream> = coroutineScope {
        val fromAddons = async {
            if (item.videoId.startsWith(Jellyfin.ID_PREFIX)) emptyList() else content.streams(item.type, item.videoId, addons)
        }
        val fromServer = async {
            quietly { jellyfinClient?.streams(item.videoId, item.type, item.name, item.year) }.orEmpty()
                .mapIndexed { index, stream -> SourcedStream.of(stream, Jellyfin.SOURCE_NAME, index) }
        }
        fromServer.await() + TorrentStreams.prepare(fromAddons.await(), item.videoId, isRealDebridConnected)
    }

    /** Details zu einem Titel: vom Jellyfin-Server, wenn er nur dort liegt, sonst von den Addons. */
    suspend fun meta(type: String, id: String): Meta {
        metaCache["$type|$id"]?.let { return it }
        if (!id.startsWith(Jellyfin.ID_PREFIX)) return content.meta(type, id, addons).also { metaCache["$type|$id"] = it }
        val client = jellyfinClient ?: throw FramesError.Api(null, "Verbinde deinen Jellyfin-Server, um diesen Titel zu öffnen.")
        val item = client.item(id.removePrefix(Jellyfin.ID_PREFIX).substringBefore(':'))
            ?: throw FramesError.Api(null, "Der Titel liegt nicht mehr auf dem Jellyfin-Server.")
        return client.meta(item, if (item.isSeries) client.episodes(item.id) else emptyList())
    }

    // MARK: Jellyfin

    val jellyfinClient: JellyfinClient? get() = jellyfin?.let { JellyfinClient(it, deviceName, http) }

    /** Für die Anmeldung in der Einrichtung. `null`, wenn die Adresse keine ist. */
    fun jellyfinAuth(address: String): JellyfinAuth? = Jellyfin.normalize(address)?.let { JellyfinAuth(it, deviceName, store.deviceId, http) }

    suspend fun connectJellyfin(server: JellyfinServer) {
        store.jellyfin = server
        jellyfin = server
        refreshJellyfin()
    }

    fun disconnectJellyfin() {
        store.jellyfin = null
        jellyfin = null
        jellyfinShelves = emptyList()
    }

    /** Holt „Weiter ansehen“ und die neuesten Titel vom Server. Fällt er aus, bleibt Home, wie es ist. */
    private suspend fun refreshJellyfin() {
        val client = jellyfinClient ?: return
        var expired = false
        suspend fun ask(block: suspend () -> List<JellyfinItem>): List<JellyfinItem>? = try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // Abgelaufenes Token heißt neu verbinden, ein schlafender Server nicht.
            if (error is JellyfinError.Unauthorized) expired = true
            null
        }
        val answers = coroutineScope {
            listOf(async { ask { client.resume() } }, async { ask { client.latest("movie") } }, async { ask { client.latest("series") } }).map { it.await() }
        }
        if (answers.all { it == null }) {
            if (expired) {
                disconnectJellyfin()
                errorMessage = JellyfinError.Unauthorized().message
            }
            return
        }
        val name = client.server.serverName
        jellyfinShelves = listOf("resume" to "Weiter ansehen", "movies" to "Neue Filme", "series" to "Neue Serien").zip(answers)
            .filter { !it.second.isNullOrEmpty() }
            .map { (head, items) -> JellyfinShelf(head.first, "$name // ${head.second}", items.orEmpty().map { JellyfinShelf.Entry.of(it, client) }) }
    }

    // MARK: Bilder

    fun chooseTmdbKey(key: String?) {
        tmdbKey = key?.trim()?.ifEmpty { null }
        store.tmdbKey = tmdbKey
        artworkCache.clear()
    }

    fun chooseFanartKey(key: String?) {
        fanartKey = key?.trim()?.ifEmpty { null }
        store.fanartKey = fanartKey
    }

    /** Was auf Hülle und Disc steht. Jede Quelle füllt nur, was die vorige offen ließ. */
    suspend fun discLabel(request: DiscRequest): DiscLabel = discLabels.label(request, tmdbKey, fanartKey, settings.discWikidata)

    /** Bilder in besserer Fassung, wenn ein TMDB-Schlüssel hinterlegt ist. Merkt sich jedes Ergebnis. */
    suspend fun enhancedArtwork(meta: Meta): Artwork? {
        val key = tmdbKey ?: return null
        val imdb = Artwork.imdbId(meta.id) ?: return null
        if (imdb in artworkCache) return artworkCache[imdb]
        return quietly { TmdbArtwork(key, http).artwork(imdb, meta.type == "series") }.also { artworkCache[imdb] = it }
    }

    companion object {
        /** So meldet sich das Gerät bei Jellyfin, etwa „Fire TV“ oder „Pixel 9“. */
        val deviceName: String
            get() = if (BuildConfig.IS_TV) (if (Build.MANUFACTURER.equals("Amazon", true)) "Fire TV" else "Android TV") else Build.MODEL

        fun describe(error: Throwable): String = when {
            error is FramesError && error.requiresPasswordReset ->
                "Stremio verlangt ein neues Passwort. Setze es auf stremio.com zurück und melde dich dann neu an."
            error is FramesError.Api && (error.code == 2 || error.code == 3) -> "E-Mail oder Passwort stimmen nicht."
            error is FramesError || error is RealDebridError || error is JellyfinError -> error.message ?: "Das hat nicht geklappt."
            else -> "Das hat nicht geklappt."
        }
    }
}

/** Fehler zählen als „nichts bekommen“, ein Abbruch bricht weiter ab. */
suspend fun <T> quietly(block: suspend () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

/** Eine Reihe vom Jellyfin-Server für Home. */
data class JellyfinShelf(val id: String, val title: String, val items: List<Entry>) {
    /** `landscape`: bei Folgen das Szenenbild der Folge. `subtitle`: bei Folgen „S02 E04 · Titel“. */
    data class Entry(val id: String, val meta: Meta, val landscape: String?, val progress: Double?, val subtitle: String?) {
        companion object {
            fun of(item: JellyfinItem, client: JellyfinClient): Entry {
                val season = item.season
                val episode = item.episode
                val subtitle = if (item.isEpisode) {
                    listOfNotNull(if (season != null && episode != null) episodeCode(season, episode) else null, item.name).joinToString(" · ")
                } else {
                    item.year?.toString()
                }
                return Entry(item.id, client.meta(item), client.landscapeUrl(item), item.progress, subtitle)
            }
        }
    }
}
