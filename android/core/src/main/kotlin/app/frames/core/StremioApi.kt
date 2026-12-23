package app.frames.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

/** Anmeldung am Stremio-Konto. Der `authKey` ist das Einzige, was Frames danach aufbewahrt. */
@Serializable
data class AuthSession(val authKey: String, val userId: String, val email: String)

/** Die Konto-API von Stremio: Anmeldung, installierte Addons, Bibliothek. */
class StremioApi(private val http: HttpTransport, private val baseUrl: String = "https://api.strem.io/api/") {
    suspend fun login(email: String, password: String): AuthSession {
        val result = call("login", buildJsonObject {
            put("type", "Login")
            put("email", email)
            put("password", password)
            put("facebook", false)
        }).asObject
        val key = result?.string("authKey") ?: throw FramesError.Decoding("Anmeldung ohne Schlüssel")
        val user = result.obj("user")
        return AuthSession(key, user?.string("_id") ?: "", user?.string("email") ?: email)
    }

    suspend fun logout(authKey: String) {
        call("logout", buildJsonObject {
            put("type", "Logout")
            put("authKey", authKey)
        })
    }

    /**
     * Die im Konto installierten Addons in der Reihenfolge des Nutzers.
     * Ohne `authKey` liefert Stremio die Grundausstattung, die jedes neue Konto bekommt.
     */
    suspend fun addonCollection(authKey: String?): List<InstalledAddon> =
        (rawCollection(authKey) ?: throw FramesError.Decoding("Antwort ohne Addons")).objects("addons", InstalledAddon::from)

    /** Alle Einträge der Bibliothek, auch entfernte. Die Auswahl trifft [LibraryItem.isInLibrary]. */
    suspend fun libraryItems(authKey: String): List<LibraryItem> {
        val result = call("datastoreGet", buildJsonObject {
            put("authKey", authKey)
            put("collection", "libraryItem")
            put("ids", JsonArray(emptyList()))
            put("all", true)
        }).asArray ?: throw FramesError.Decoding("Bibliothek nicht lesbar")
        return result.mapNotNull { entry -> entry.asObject?.let(LibraryItem::from) }
    }

    /**
     * Schreibt den Wiedergabestand ins Konto und gibt den Eintrag zurück, wie er jetzt gespeichert ist.
     * Der vorhandene Eintrag wird dafür frisch geholt, damit nichts überschrieben wird, was sich
     * inzwischen auf einem anderen Gerät geändert hat.
     */
    suspend fun saveProgress(progress: WatchProgress, authKey: String, now: Instant = Instant.now()): LibraryItem? {
        val existing = call("datastoreGet", buildJsonObject {
            put("authKey", authKey)
            put("collection", "libraryItem")
            put("ids", buildJsonArray { add(JsonPrimitive(progress.metaId)) })
            put("all", false)
        }).asArray?.firstOrNull().asObject
        val item = LibraryProgress.apply(progress, existing, now)
        call("datastorePut", buildJsonObject {
            put("authKey", authKey)
            put("collection", "libraryItem")
            put("changes", JsonArray(listOf(item)))
        })
        return LibraryItem.from(item)
    }

    /**
     * Installiert ein Addon im Stremio-Konto, so wie es die Stremio-App tut. Danach kennen es alle Geräte.
     *
     * Die Liste wird dafür frisch geholt und unverändert zurückgeschrieben, nur um das neue Addon ergänzt.
     * Ein schon vorhandenes Addon mit derselben id wird an seinem Platz ersetzt, etwa nach einer neuen Webtor-Adresse.
     */
    suspend fun installAddon(transportUrl: String, authKey: String): AddonManifest {
        val rawManifest = parseObject(http.getText(transportUrl))
        val manifest = AddonManifest.from(rawManifest)
        if (manifest.needsConfiguration) {
            throw FramesError.Api(
                null,
                "Diese Adresse ist noch nicht eingerichtet. " +
                    "Richte das Addon auf seiner Seite ein und füge die persönliche Adresse ein, die du dort bekommst.",
            )
        }
        // Ohne lesbare Liste wird nichts geschrieben: sonst gingen die vorhandenen Addons verloren.
        val current = rawCollection(authKey)?.get("addons").asArray
        val addons = current?.mapNotNull { it.asObject }.orEmpty().toMutableList()
        if (addons.isEmpty() || addons.size != current?.size) throw FramesError.Decoding("Addon-Liste des Kontos nicht lesbar")
        if (addons.any { it.string("transportUrl") == transportUrl }) return manifest

        val entry = buildJsonObject {
            put("transportUrl", transportUrl)
            put("transportName", "")
            put("manifest", rawManifest)
            put("flags", buildJsonObject {
                put("official", false)
                put("protected", false)
            })
        }
        val index = addons.indexOfFirst { it.obj("manifest")?.string("id") == manifest.id }
        if (index >= 0) addons[index] = entry else addons.add(entry)
        call("addonCollectionSet", buildJsonObject {
            put("type", "AddonCollectionSet")
            put("authKey", authKey)
            put("addons", JsonArray(addons))
        })
        return manifest
    }

    private suspend fun rawCollection(authKey: String?): JsonObject? = call("addonCollectionGet", buildJsonObject {
        put("type", "AddonCollectionGet")
        put("authKey", authKey?.let(::JsonPrimitive) ?: JsonNull)
        put("update", true)
    }).asObject

    private suspend fun call(method: String, body: JsonObject): JsonElement {
        val response = http.send(
            HttpRequest(baseUrl + method, "POST", mapOf("Content-Type" to "application/json"), body.toString()),
        )
        if (!response.isSuccess) throw FramesError.Http(response.status)
        val answer = parseObject(response.text)
        answer.obj("error")?.let { error ->
            throw FramesError.Api(error.int("code"), error.string("message") ?: "Unbekannter Fehler")
        }
        return answer["result"] ?: throw FramesError.Decoding("Antwort ohne result")
    }
}
