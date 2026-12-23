package app.frames.xray

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.frames.BuildConfig
import app.frames.SessionStore
import app.frames.core.FramesError
import app.frames.core.HttpTransport
import app.frames.core.SpotifyClient
import app.frames.core.SpotifyDestination
import app.frames.core.SpotifyPlaylistMissing
import app.frames.core.SpotifyToken
import app.frames.core.SpotifyTrack
import app.frames.core.XRayTrack
import app.frames.quietly
import app.frames.screens.openInBrowser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Das verbundene Spotify-Konto. Ohne Verbindung öffnet ein Song einfach die Spotify-Suche, verbunden landet er
 * mit einem Tipp in der Playlist. Am Fernseher gibt es keinen Browser für die Anmeldung, dort zeigt das X-Ray einen QR-Code.
 */
class SpotifyAccount(private val context: Context, private val store: SessionStore, private val http: HttpTransport) {
    sealed interface SaveState {
        data object Saving : SaveState
        data object Saved : SaveState
        data object NotFound : SaveState
        data class Failed(val message: String) : SaveState
    }

    var clientId by mutableStateOf(store.text("spotify.clientId").orEmpty())
        private set
    var destination by mutableStateOf(SpotifyDestination.entries.firstOrNull { it.raw == store.text("spotify.destination") } ?: SpotifyDestination.PLAYLIST)
        private set
    var isConnecting by mutableStateOf(false)
        private set
    private var token by mutableStateOf(store.spotify)
    val isConnected: Boolean get() = token != null

    /** Treffer bei Spotify je Song aus dem X-Ray, mit dem Cover des Originalalbums. */
    val matches = mutableStateMapOf<String, SpotifyTrack>()

    /** Zustand je Song aus dem X-Ray. */
    val states = mutableStateMapOf<String, SaveState>()
    private val lookedUp = mutableSetOf<String>()
    private val client get() = SpotifyClient(clientId, http)

    fun chooseClientId(value: String) {
        clientId = value
        store.setText("spotify.clientId", value)
    }

    fun choose(value: SpotifyDestination) {
        destination = value
        store.setText("spotify.destination", value.raw)
    }

    private fun keep(value: SpotifyToken?) {
        token = value
        store.spotify = value
    }

    fun disconnect() {
        keep(null)
        states.clear()
        matches.clear()
        lookedUp.clear()
        store.setText("spotify.playlist", null)
    }

    /** Meldet bei Spotify an. Gibt eine Meldung zurück, wenn es nicht geklappt hat. */
    suspend fun connect(): String? {
        if (isConnecting) return null
        isConnecting = true
        val verifier = randomString(64)
        val state = randomString(16)
        val challenge = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.encodeToByteArray()), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        return try {
            val target = withContext(Dispatchers.IO) {
                // Nur auf 127.0.0.1 erreichbar: Der Code verlässt das Gerät nicht.
                ServerSocket(SpotifyClient.PORT, 4, InetAddress.getByName("127.0.0.1")).use { server ->
                    server.soTimeout = 1000
                    if (!openInBrowser(context, client.authorizeUrl(challenge, state))) return@withContext null
                    withTimeoutOrNull(300_000) { waitForCallback(server) }
                }
            } ?: return "Die Anmeldung wurde nicht abgeschlossen. Versuch es noch einmal."
            keep(client.exchange(SpotifyClient.codeFromCallback(target, state), verifier))
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: FramesError.NotLoggedIn) {
            "Spotify hat die Anmeldung abgelehnt. Steht die Redirect-URI genau so in deiner Spotify-App?"
        } catch (error: FramesError) {
            error.message
        } catch (_: Exception) {
            "Frames konnte die Anmeldung nicht vorbereiten. Versuch es gleich noch einmal."
        } finally {
            isConnecting = false
        }
    }

    /** Nimmt die Rückleitung von Spotify an und schickt den Browser zurück in die App. */
    private suspend fun waitForCallback(server: ServerSocket): String {
        while (true) {
            kotlinx.coroutines.yield()
            val socket = try {
                server.accept()
            } catch (_: SocketTimeoutException) {
                continue
            }
            socket.use {
                it.soTimeout = 3000
                // Erste Zeile: „GET /spotify?code=…&state=… HTTP/1.1“
                val target = runCatching { it.getInputStream().bufferedReader().readLine() }.getOrNull()?.split(" ")?.getOrNull(1).orEmpty()
                val body = "<html><body style=\"background:#0E1012;color:#E8EAED;font-family:sans-serif\"><p>Zurück zu Frames …</p></body></html>".encodeToByteArray()
                val head = "HTTP/1.1 302 Found\r\nLocation: frames://zurueck\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                runCatching { it.getOutputStream().apply { write(head.encodeToByteArray()); write(body); flush() } }
                if (target.startsWith("/spotify")) return target
            }
        }
    }

    private fun randomString(length: Int): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        val random = SecureRandom()
        return String(CharArray(length) { alphabet[random.nextInt(alphabet.length)] })
    }

    /** Sucht den Song bei Spotify, sobald seine Zeile erscheint, damit das Cover des Originalalbums zu sehen ist. */
    suspend fun lookUp(track: XRayTrack) {
        if (isConnected && lookedUp.add(track.id)) quietly { find(track) }?.let { matches[track.id] = it }
    }

    private suspend fun freshToken(): SpotifyToken {
        val current = token ?: throw FramesError.NotLoggedIn
        return if (current.isExpired) client.refresh(current).also(::keep) else current
    }

    private suspend fun find(track: XRayTrack): SpotifyTrack? {
        matches[track.id]?.let { return it }
        val current = freshToken()
        return try {
            client.findTrack(track.title, track.artist, current)
        } catch (_: FramesError.NotLoggedIn) {
            // Der Zugang ist abgelaufen, bevor die Uhr es wusste. Einmal erneuern und nochmal.
            client.findTrack(track.title, track.artist, client.refresh(current).also(::keep))
        }
    }

    /** Legt den Song in die Playlist „Frames“ oder in die Lieblingssongs, ohne Spotify zu öffnen. */
    suspend fun save(track: XRayTrack) {
        if (states[track.id] == SaveState.Saving) return
        states[track.id] = SaveState.Saving
        states[track.id] = try {
            val found = find(track)
            if (found == null) SaveState.NotFound else {
                matches[track.id] = found
                if (destination == SpotifyDestination.LIKED) client.save(listOf(found.uri), freshToken()) else addToPlaylist(found.uri)
                SaveState.Saved
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: FramesError.NotLoggedIn) {
            disconnect()
            SaveState.Failed("Spotify-Verbindung abgelaufen. Bitte in den Einstellungen neu verbinden.")
        } catch (error: Exception) {
            SaveState.Failed((error as? FramesError)?.message ?: "Speichern fehlgeschlagen.")
        }
    }

    /** Legt die Playlist beim ersten Song an. Hat man sie in Spotify gelöscht, entsteht sie neu. */
    private suspend fun addToPlaylist(uri: String) {
        val current = freshToken()
        store.text("spotify.playlist")?.let { known ->
            try {
                client.add(listOf(uri), known, current)
                return
            } catch (_: SpotifyPlaylistMissing) {
                store.setText("spotify.playlist", null)
            }
        }
        val created = client.createPlaylist(current)
        store.setText("spotify.playlist", created)
        client.add(listOf(uri), created, current)
    }

    companion object {
        /** Kann dieses Gerät sich selbst bei Spotify anmelden? */
        val supportsLogin: Boolean = !BuildConfig.IS_TV
    }
}
