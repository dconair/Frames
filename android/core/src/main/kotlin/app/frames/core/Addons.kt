package app.frames.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject

/** Wie `runCatching`, reicht aber einen Abbruch der Aufgabe weiter. */
internal inline fun <T> attempt(block: () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

/**
 * Ein im Stremio-Konto installiertes Addon.
 *
 * Achtung: `transportUrl` enthält bei Debrid-Addons oft den persönlichen Schlüssel.
 * Die Adresse gehört deshalb nie in Logs, Fehlermeldungen oder Analysen.
 */
data class InstalledAddon(
    val transportUrl: String,
    val manifest: AddonManifest,
    val isOfficial: Boolean = false,
    val isProtected: Boolean = false,
) {
    val id: String get() = transportUrl

    /** Basisadresse ohne `/manifest.json`. `null` bei Addons im alten Protokoll, die Frames nicht anspricht. */
    val baseUrl: String? get() = if (transportUrl.endsWith(SUFFIX)) transportUrl.dropLast(SUFFIX.length) else null

    /** Addons, die auf dem Rechner mit der Stremio-Desktop-App laufen, sind von hier aus nicht erreichbar. */
    val isReachable: Boolean
        get() {
            if (baseUrl == null) return false
            val host = UrlParts.parse(transportUrl)?.host ?: return false
            return host.isNotEmpty() && host != "127.0.0.1" && host != "localhost" && host != "::1"
        }

    /** Ob das Addon die Ressource (`meta`, `stream`, `subtitles`) für diesen Typ und diese id anbietet. */
    fun supports(resource: String, type: String, id: String): Boolean {
        val entry = manifest.resources.firstOrNull { it.name == resource } ?: return false
        if (type !in (entry.types ?: manifest.types)) return false
        val prefixes = entry.idPrefixes ?: manifest.idPrefixes ?: return true
        return prefixes.any { id.startsWith(it) }
    }

    /** Welche Arten von Inhalt das Addon liefert, für die Anzeige in der Addon-Liste. */
    val capabilities: List<String> get() = manifest.resources.map { it.name }.distinct()

    // Damit die Adresse auch bei einem Absturz oder einer Ausgabe nirgends landet.
    override fun toString(): String = "InstalledAddon(${manifest.name})"

    companion object {
        private const val SUFFIX = "/manifest.json"

        fun from(json: JsonObject): InstalledAddon? {
            val url = validUrl(json.string("transportUrl")) ?: return null
            val manifest = AddonManifest.from(json.obj("manifest") ?: return null)
            val flags = json.obj("flags")
            return InstalledAddon(url, manifest, flags?.bool("official") ?: false, flags?.bool("protected") ?: false)
        }
    }
}

/** Verweis auf einen Katalog eines Addons, etwa „Popular – Filme“ aus Cinemeta. */
data class CatalogRef(val addon: InstalledAddon, val catalog: ManifestCatalog) {
    val id: String get() = "${addon.id}|${catalog.type}|${catalog.id}"
    val title: String get() = catalog.name ?: addon.manifest.name
    val type: String get() = catalog.type
}

val List<InstalledAddon>.reachable: List<InstalledAddon> get() = filter { it.isReachable }

/** Kataloge, die ohne weitere Angaben als Reihe auf dem Home-Screen stehen können. */
fun List<InstalledAddon>.homeCatalogs(type: String? = null): List<CatalogRef> = reachable.flatMap { addon ->
    addon.manifest.catalogs.filter { !it.hasRequiredExtra && (type == null || it.type == type) }.map { CatalogRef(addon, it) }
}

fun List<InstalledAddon>.searchCatalogs(): List<CatalogRef> = reachable.flatMap { addon ->
    addon.manifest.catalogs
        .filter { catalog -> catalog.supportsSearch && catalog.extra.none { it.isRequired && it.name != "search" } }
        .map { CatalogRef(addon, it) }
}

fun List<InstalledAddon>.providing(resource: String, type: String, id: String): List<InstalledAddon> =
    reachable.filter { it.supports(resource, type, id) }

/** Spricht das Stremio-Addon-Protokoll: Manifest, Kataloge, Details, Streams, Untertitel. */
class AddonClient(private val http: HttpTransport) {
    suspend fun manifest(transportUrl: String): AddonManifest = AddonManifest.from(parseObject(http.getText(transportUrl)))

    suspend fun catalog(ref: CatalogRef, extra: List<Pair<String, String>> = emptyList()): CatalogPage =
        CatalogPage.from(parseObject(http.getText(resourceUrl(ref.addon, "catalog", ref.catalog.type, ref.catalog.id, extra))))

    suspend fun meta(addon: InstalledAddon, type: String, id: String): Meta {
        val answer = parseObject(http.getText(resourceUrl(addon, "meta", type, id)))
        return Meta.from(answer.obj("meta") ?: throw FramesError.Decoding("Antwort ohne meta"))
    }

    suspend fun streams(addon: InstalledAddon, type: String, id: String): List<Stream> =
        parseObject(http.getText(resourceUrl(addon, "stream", type, id))).objects("streams", Stream::from)

    suspend fun subtitles(
        addon: InstalledAddon, type: String, id: String, extra: List<Pair<String, String>> = emptyList(),
    ): List<Subtitle> = parseObject(http.getText(resourceUrl(addon, "subtitles", type, id, extra))).objects("subtitles", Subtitle::from)

    companion object {
        /** Baut `{basis}/{ressource}/{typ}/{id}[/{extra}].json`. Jeder Teil wird wie mit `encodeURIComponent` kodiert. */
        fun resourceUrl(
            addon: InstalledAddon, resource: String, type: String, id: String, extra: List<Pair<String, String>> = emptyList(),
        ): String {
            val base = addon.baseUrl ?: throw FramesError.InvalidUrl(addon.manifest.name)
            var path = "$base/${encodeComponent(resource)}/${encodeComponent(type)}/${encodeComponent(id)}"
            if (extra.isNotEmpty()) {
                path += "/" + extra.joinToString("&") { "${encodeComponent(it.first)}=${encodeComponent(it.second)}" }
            }
            return "$path.json"
        }
    }
}

/** Fragt mehrere Addons gleichzeitig ab und führt die Antworten zusammen. */
class ContentService(private val client: AddonClient) {
    suspend fun catalog(ref: CatalogRef, skip: Int = 0): CatalogPage =
        client.catalog(ref, if (skip > 0) listOf("skip" to skip.toString()) else emptyList())

    /** Details vom ersten Addon, das den Titel kennt, in der Reihenfolge des Nutzers. */
    suspend fun meta(type: String, id: String, addons: List<InstalledAddon>): Meta {
        var lastError: Exception = FramesError.Api(null, "Kein Addon liefert Details zu diesem Titel.")
        for (addon in addons.providing("meta", type, id)) {
            try {
                return client.meta(addon, type, id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                lastError = error
            }
        }
        throw lastError
    }

    /** Streams aller passenden Addons. Fällt ein Addon aus, liefern die übrigen trotzdem. */
    suspend fun streams(type: String, id: String, addons: List<InstalledAddon>): List<SourcedStream> = coroutineScope {
        val providers = addons.providing("stream", type, id)
        val answers = providers.map { addon -> async { attempt { client.streams(addon, type, id) }.orEmpty() } }.awaitAll()
        var index = 0
        providers.zip(answers).flatMap { (addon, streams) ->
            streams.map { SourcedStream.of(it, addon.manifest.name, index++, Webtor.isWebtor(addon)) }
        }
    }

    /** Untertitel aller Addons, die welche für diesen Titel anbieten. */
    suspend fun subtitles(type: String, id: String, addons: List<InstalledAddon>): List<Subtitle> = coroutineScope {
        addons.providing("subtitles", type, id)
            .map { addon -> async { attempt { client.subtitles(addon, type, id) }.orEmpty() } }.awaitAll()
            .flatten().distinctBy { it.url }
    }

    /** Suche über alle Kataloge, die das unterstützen. Ergebnis je Katalog, leere fallen weg. */
    suspend fun search(query: String, addons: List<InstalledAddon>): List<Pair<CatalogRef, List<Meta>>> = coroutineScope {
        val term = query.trim()
        if (term.isEmpty()) return@coroutineScope emptyList()
        val catalogs = addons.searchCatalogs()
        val answers = catalogs.map { ref -> async { attempt { client.catalog(ref, listOf("search" to term)) }?.metas.orEmpty() } }.awaitAll()
        catalogs.zip(answers).filter { it.second.isNotEmpty() }
    }
}
