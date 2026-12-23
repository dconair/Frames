package app.frames.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Zugang zu Spotify, um Songs aus dem X-Ray in eine Playlist oder in „Lieblingssongs“ zu legen.
 *
 * Jeder legt im Spotify-Dashboard eine eigene App an und trägt deren Client-ID in Frames ein.
 * Die Anmeldung läuft mit PKCE, ohne Geheimnis in der App. Als Rücksprungadresse erlaubt Spotify nur HTTPS
 * oder die eigene Maschine, deshalb nimmt Frames den Code über eine kurz geöffnete Adresse auf 127.0.0.1 entgegen.
 */
@Serializable
data class SpotifyToken(val accessToken: String, val refreshToken: String?, val expiresAtMillis: Long) {
    val isExpired: Boolean get() = expiresAtMillis - System.currentTimeMillis() < 60_000
    override fun toString(): String = "SpotifyToken"
}

data class SpotifyTrack(val uri: String, val name: String, val artist: String, val link: String?, val album: String?, val cover: String?)

/** Wohin ein Song kommt: eigene Playlist „Frames“ (wird beim ersten Song angelegt) oder „Lieblingssongs“. */
enum class SpotifyDestination(val raw: String) { PLAYLIST("playlist"), LIKED("liked") }

class SpotifyPlaylistMissing : Exception()

class SpotifyClient(clientId: String, private val http: HttpTransport) {
    val clientId = clientId.trim()

    fun authorizeUrl(codeChallenge: String, state: String): String = withQuery(
        "https://accounts.spotify.com/authorize",
        listOf(
            "client_id" to clientId, "response_type" to "code", "redirect_uri" to REDIRECT_URI, "code_challenge_method" to "S256",
            "code_challenge" to codeChallenge, "scope" to SCOPES, "state" to state,
        ),
    )

    suspend fun exchange(code: String, verifier: String): SpotifyToken = token(
        listOf(
            "grant_type" to "authorization_code", "code" to code, "redirect_uri" to REDIRECT_URI, "client_id" to clientId,
            "code_verifier" to verifier,
        ),
        null,
    )

    suspend fun refresh(token: SpotifyToken): SpotifyToken {
        val refresh = token.refreshToken ?: throw FramesError.NotLoggedIn
        return token(listOf("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId), refresh)
    }

    private suspend fun token(form: List<Pair<String, String>>, previousRefresh: String?): SpotifyToken {
        val response = http.send(
            HttpRequest("https://accounts.spotify.com/api/token", "POST", mapOf("Content-Type" to "application/x-www-form-urlencoded"), formBody(form)),
        )
        if (response.status == 400) throw FramesError.NotLoggedIn
        if (!response.isSuccess) throw FramesError.Http(response.status)
        val json = parseObject(response.text)
        return SpotifyToken(
            json.string("access_token") ?: throw FramesError.Decoding("Token fehlt"), json.string("refresh_token") ?: previousRefresh,
            System.currentTimeMillis() + (json.long("expires_in") ?: 3600) * 1000,
        )
    }

    private suspend fun api(path: String, token: SpotifyToken, method: String = "GET", body: String? = null): HttpResponse {
        val headers = mutableMapOf("Authorization" to "Bearer ${token.accessToken}")
        if (body != null) headers["Content-Type"] = "application/json"
        return http.send(HttpRequest("https://api.spotify.com/v1/$path", method, headers, body))
    }

    /** Der beste Treffer für Titel und Künstler, oder nichts. */
    suspend fun findTrack(title: String, artist: String, token: SpotifyToken): SpotifyTrack? {
        val response = check(api(withQuery("search", listOf("q" to searchQuery(title, artist), "type" to "track", "limit" to "5")), token))
        val items = parseObject(response.text).obj("tracks")?.objects("items") { it }.orEmpty()
        val wanted = normalizedName(cleanTitle(title))
        val best = items.firstOrNull { normalizedName(it.string("name").orEmpty()).startsWith(wanted) } ?: items.firstOrNull() ?: return null
        val album = best.obj("album")
        // Das kleinste Bild ab 200 Pixel, sonst das größte.
        val images = album?.objects("images") { it }.orEmpty().sortedBy { it.int("width") ?: 0 }
        return SpotifyTrack(
            uri = best.string("uri") ?: return null, name = best.string("name").orEmpty(),
            artist = best.objects("artists") { it.string("name") }.joinToString(", "),
            link = best.obj("external_urls")?.string("spotify"), album = album?.string("name"),
            cover = (images.firstOrNull { (it.int("width") ?: 0) >= 200 } ?: images.lastOrNull())?.string("url"),
        )
    }

    /** Legt die Songs in „Lieblingssongs“ des angemeldeten Kontos. */
    suspend fun save(uris: List<String>, token: SpotifyToken) {
        check(api(withQuery("me/library", listOf("uris" to uris.take(40).joinToString(","))), token, "PUT"))
    }

    /** Legt die private Playlist „Frames“ an und gibt ihre id zurück. */
    suspend fun createPlaylist(token: SpotifyToken): String {
        val body = buildJsonObject {
            put("name", PLAYLIST_NAME)
            put("public", false)
            put("description", "Songs aus dem X-Ray von Frames")
        }
        return parseObject(check(api("me/playlists", token, "POST", body.toString())).text).string("id") ?: throw FramesError.Decoding("Playlist ohne id")
    }

    /** Hängt Songs an eine Playlist an. Wurde sie gelöscht, kommt [SpotifyPlaylistMissing]. */
    suspend fun add(uris: List<String>, playlistId: String, token: SpotifyToken) {
        val body = buildJsonObject { put("uris", JsonArray(uris.take(100).map(::JsonPrimitive))) }
        val response = api("playlists/${encodeComponent(playlistId, "")}/items", token, "POST", body.toString())
        if (response.status == 404) throw SpotifyPlaylistMissing()
        check(response)
    }

    private fun check(response: HttpResponse): HttpResponse = when (response.status) {
        in 200..299 -> response
        401 -> throw FramesError.NotLoggedIn
        403 -> throw FramesError.Api(403, "Spotify lässt dieses Konto nicht zu. Ist es in deiner Spotify-App unter „User Management“ eingetragen?")
        else -> throw FramesError.Http(response.status)
    }

    companion object {
        const val PORT = 43821
        const val REDIRECT_URI = "http://127.0.0.1:43821/spotify"
        const val SCOPES = "user-library-modify user-library-read playlist-modify-private playlist-modify-public"
        const val PLAYLIST_NAME = "Frames"

        /** Spotify-Client-IDs sind 32 Zeichen aus Ziffern und a bis f. */
        fun isValidClientId(text: String): Boolean = text.trim().matches(Regex("[0-9a-fA-F]{32}"))

        /** Liest den Code aus der Rücksprungadresse, etwa „/spotify?code=…&state=…“. Wirft bei Abbruch oder fremder Antwort. */
        fun codeFromCallback(target: String, expectedState: String): String {
            val items = UrlParts.parse(if (target.startsWith("http")) target else "http://127.0.0.1$target")?.queryItems.orEmpty().toMap()
            items["error"]?.let {
                throw FramesError.Api(null, if (it == "access_denied") "Spotify-Anmeldung abgebrochen." else "Spotify meldet: $it")
            }
            if (items["state"] != expectedState) throw FramesError.Api(null, "Die Antwort von Spotify passt nicht zu dieser Anmeldung.")
            return items["code"]?.ifEmpty { null } ?: throw FramesError.Api(null, "Spotify hat keinen Code geschickt.")
        }

        /** Öffnet die Suche in Spotify, auf dem Handy direkt in der Spotify-App. */
        fun searchLink(title: String, artist: String): String =
            "https://open.spotify.com/search/" + encodeComponent("$title $artist".trim())

        fun searchQuery(title: String, artist: String): String {
            val first = artist.split(',', '&').first().replace(" feat.", "").trim()
            val clean = cleanTitle(title)
            return if (first.isEmpty()) "track:$clean" else "track:$clean artist:$first"
        }

        /** Zusätze wie „(From "Oppenheimer")“ oder „- Remastered“ verwirren die Suche. */
        fun cleanTitle(title: String): String = listOf(" (", " [", " - ").fold(title) { text, marker -> text.substringBefore(marker) }
    }
}
