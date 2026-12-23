package app.frames

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.frames.core.AuthSession
import app.frames.core.FramesJson
import app.frames.core.JellyfinServer
import app.frames.core.PlaybackSettings
import app.frames.core.RealDebridCredentials
import app.frames.core.SpotifyToken
import app.frames.core.parseObject
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Bewahrt Zugänge verschlüsselt auf und die Einstellungen offen. Der Schlüssel liegt im Android-Keystore
 * und verlässt das Gerät nicht. Das Passwort wird nie gespeichert, nur der Sitzungsschlüssel.
 */
class SessionStore(context: Context) {
    private val secrets = context.getSharedPreferences("frames.secrets", Context.MODE_PRIVATE)
    private val plain = context.getSharedPreferences("frames.settings", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
        }.generateKey()
    }

    private fun <T> load(name: String, serializer: KSerializer<T>): T? = runCatching {
        val bytes = Base64.decode(secrets.getString(name, null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV)) }
        FramesJson.decodeFromString(serializer, cipher.doFinal(bytes, IV, bytes.size - IV).decodeToString())
    }.getOrNull()

    private fun <T> save(name: String, serializer: KSerializer<T>, value: T?) {
        if (value == null) {
            secrets.edit().remove(name).apply()
            return
        }
        runCatching {
            val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
            val bytes = cipher.iv + cipher.doFinal(FramesJson.encodeToString(serializer, value).encodeToByteArray())
            secrets.edit().putString(name, Base64.encodeToString(bytes, Base64.NO_WRAP)).apply()
        }
    }

    var session: AuthSession?
        get() = load("stremio", AuthSession.serializer())
        set(value) = save("stremio", AuthSession.serializer(), value)

    var realDebrid: RealDebridCredentials?
        get() = load("realdebrid", RealDebridCredentials.serializer())
        set(value) = save("realdebrid", RealDebridCredentials.serializer(), value)

    var jellyfin: JellyfinServer?
        get() = load("jellyfin", JellyfinServer.serializer())
        set(value) = save("jellyfin", JellyfinServer.serializer(), value)

    var spotify: SpotifyToken?
        get() = load("spotify", SpotifyToken.serializer())
        set(value) = save("spotify", SpotifyToken.serializer(), value)

    /** Eigene Schlüssel für Bilder (TMDB) und Disc-Scans (fanart.tv), beide optional. */
    var tmdbKey: String?
        get() = load("tmdb", String.serializer())
        set(value) = save("tmdb", String.serializer(), value)

    var fanartKey: String?
        get() = load("fanart", String.serializer())
        set(value) = save("fanart", String.serializer(), value)

    /** Kennung dieses Geräts für Jellyfin. Bleibt über Neustarts gleich. */
    val deviceId: String
        get() = plain.getString("deviceId", null) ?: UUID.randomUUID().toString().also { plain.edit().putString("deviceId", it).apply() }

    /** Ob die Ersteinrichtung einmal durchlaufen wurde. Danach startet die App direkt in Home. */
    var isSetupCompleted: Boolean
        get() = plain.getBoolean("setupCompleted", false)
        set(value) = plain.edit().putBoolean("setupCompleted", value).apply()

    var settings: PlaybackSettings
        get() = plain.getString("playback", null)?.let { runCatching { PlaybackSettings.from(parseObject(it)) }.getOrNull() } ?: PlaybackSettings()
        set(value) = plain.edit().putString("playback", value.toJson().toString()).apply()

    fun text(name: String): String? = plain.getString(name, null)
    fun setText(name: String, value: String?) = plain.edit().putString(name, value).apply()

    private companion object {
        const val ALIAS = "frames"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV = 12
    }
}
