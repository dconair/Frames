package app.frames.core

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

// MARK: Manifest

/** Beschreibung eines Addons, wie sie unter `/manifest.json` steht. */
data class AddonManifest(
    val id: String,
    val name: String,
    val version: String = "0.0.0",
    val description: String? = null,
    val logo: String? = null,
    val types: List<String> = emptyList(),
    val resources: List<ManifestResource> = emptyList(),
    val idPrefixes: List<String>? = null,
    val catalogs: List<ManifestCatalog> = emptyList(),
    val isAdult: Boolean = false,
    val isP2P: Boolean = false,
    val needsConfiguration: Boolean = false,
) {
    companion object {
        fun from(json: JsonObject): AddonManifest {
            val id = json.string("id") ?: throw FramesError.Decoding("Manifest ohne id")
            val hints = json.obj("behaviorHints")
            return AddonManifest(
                id = id,
                name = json.string("name") ?: id,
                version = json.string("version") ?: "0.0.0",
                description = json.string("description"),
                logo = json.string("logo"),
                types = json.strings("types"),
                resources = json.list("resources", ManifestResource::from),
                idPrefixes = json.strings("idPrefixes").ifEmpty { null },
                catalogs = json.objects("catalogs", ManifestCatalog::from),
                isAdult = hints?.bool("adult") ?: false,
                isP2P = hints?.bool("p2p") ?: false,
                needsConfiguration = hints?.bool("configurationRequired") ?: false,
            )
        }
    }
}

/** Eine Ressource steht im Manifest entweder als bloßer Name oder als Objekt mit eigenen Typen und Präfixen. */
data class ManifestResource(val name: String, val types: List<String>? = null, val idPrefixes: List<String>? = null) {
    companion object {
        fun from(json: JsonElement): ManifestResource? {
            if (json is JsonPrimitive) return if (json.isString) ManifestResource(json.content) else null
            val source = json.asObject ?: return null
            val name = source.string("name") ?: return null
            return ManifestResource(name, source.strings("types").ifEmpty { null }, source.strings("idPrefixes").ifEmpty { null })
        }
    }
}

data class ManifestCatalog(val type: String, val id: String, val name: String? = null, val extra: List<CatalogExtra> = emptyList()) {
    /** Kataloge mit Pflichtangaben (etwa ein Genre) lassen sich nicht ohne Auswahl als Reihe zeigen. */
    val hasRequiredExtra: Boolean get() = extra.any { it.isRequired }
    val supportsSearch: Boolean get() = extra.any { it.name == "search" }

    /** Reine Suchkataloge verlangen einen Suchbegriff. */
    val isSearchOnly: Boolean get() = extra.any { it.name == "search" && it.isRequired }
    val supportsPaging: Boolean get() = extra.any { it.name == "skip" }

    companion object {
        fun from(json: JsonObject): ManifestCatalog? {
            val type = json.string("type") ?: return null
            val id = json.string("id") ?: return null
            var extra = json.objects("extra", CatalogExtra::from)
            // Ältere Schreibweise: zwei Namenslisten statt der Objektliste.
            if (extra.isEmpty()) {
                val required = json.strings("extraRequired").toSet()
                val supported = json.strings("extraSupported")
                val names = supported + required.filter { it !in supported }.sorted()
                extra = names.map { CatalogExtra(it, it in required) }
            }
            return ManifestCatalog(type, id, json.string("name"), extra)
        }
    }
}

data class CatalogExtra(val name: String, val isRequired: Boolean = false, val options: List<String> = emptyList()) {
    companion object {
        fun from(json: JsonObject): CatalogExtra? = json.string("name")?.let {
            CatalogExtra(it, json.bool("isRequired") ?: false, json.strings("options"))
        }
    }
}

// MARK: Titel

enum class PosterShape(val raw: String, val aspectRatio: Float) {
    POSTER("poster", 2f / 3f), LANDSCAPE("landscape", 16f / 9f), SQUARE("square", 1f);

    companion object {
        fun of(raw: String?): PosterShape = entries.firstOrNull { it.raw == raw } ?: POSTER
    }
}

/** Ein Film, eine Serie oder ein anderer Titel. Kataloge liefern die Kurzform, `/meta` die volle. */
data class Meta(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val posterShape: PosterShape = PosterShape.POSTER,
    val background: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val runtime: String? = null,
    val genres: List<String> = emptyList(),
    val imdbRating: String? = null,
    val cast: List<String> = emptyList(),
    val directors: List<String> = emptyList(),
    val released: Instant? = null,
    val videos: List<Video> = emptyList(),
    val defaultVideoId: String? = null,
) {
    val isSeries: Boolean get() = videos.isNotEmpty() && defaultVideoId == null && videos.any { it.season != null }

    /** Staffelnummern aufsteigend, Specials (Staffel 0) ans Ende. */
    val seasons: List<Int>
        get() {
            val all = videos.mapNotNull { it.season }.toSortedSet().toList()
            return all.filter { it > 0 } + all.filter { it == 0 }
        }

    fun episodes(season: Int): List<Video> = videos.filter { it.season == season }.sortedBy { it.episode ?: 0 }

    /** Die id, mit der Streams angefragt werden: bei Filmen die des Titels, bei Serien die der Folge. */
    fun streamId(video: Video? = null): String = video?.id ?: defaultVideoId ?: id

    /** Erstes Jahr aus Angaben wie „2023“ oder „2008–2013“. */
    val year: Int?
        get() = releaseInfo?.let { yearPattern.find(it) }?.value?.toInt() ?: released?.atZone(ZoneOffset.UTC)?.year

    /** Laufzeit in Minuten, gelesen aus Angaben wie „148 min“, „2h 28min“ oder „2:28“. */
    val runtimeMinutes: Int? get() = minutes(runtime)

    fun video(id: String): Video? = videos.firstOrNull { it.id == id }

    /**
     * Die Folge nach dieser, über Staffelgrenzen hinweg. Specials folgen nur auf Specials,
     * noch nicht erschienene Folgen zählen nicht.
     */
    fun episodeAfter(videoId: String, now: Instant = Instant.now()): Video? {
        val current = video(videoId) ?: return null
        val season = current.season ?: return null
        val order = videos.filter { it.season != null && (it.season == 0) == (season == 0) }
            .sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))
        val index = order.indexOfFirst { it.id == current.id }
        if (index < 0) return null
        return order.drop(index + 1).firstOrNull { it.released == null || !it.released.isAfter(now) }
    }

    companion object {
        private val yearPattern = Regex("[0-9]{4}")
        private val hourPattern = Regex("([0-9]+)\\s*(h|std)")
        private val minutePattern = Regex("([0-9]+)\\s*m")

        fun from(json: JsonObject): Meta {
            val id = json.string("id") ?: json.string("imdb_id") ?: throw FramesError.Decoding("Titel ohne id")
            return Meta(
                id = id,
                type = json.string("type") ?: "other",
                name = json.string("name") ?: id,
                poster = validUrl(json.string("poster")),
                posterShape = PosterShape.of(json.string("posterShape")),
                background = validUrl(json.string("background")),
                logo = validUrl(json.string("logo")),
                description = json.string("description"),
                releaseInfo = json.string("releaseInfo") ?: json.string("year"),
                runtime = json.string("runtime"),
                genres = json.strings("genres").ifEmpty { json.strings("genre") },
                imdbRating = json.string("imdbRating"),
                cast = json.strings("cast"),
                directors = json.strings("director"),
                released = json.date("released"),
                videos = json.objects("videos", Video::from),
                defaultVideoId = json.obj("behaviorHints")?.string("defaultVideoId"),
            )
        }

        fun minutes(text: String?): Int? {
            val value = text?.lowercase() ?: return null
            val hours = hourPattern.find(value)?.groupValues?.get(1)?.toIntOrNull()
            val minutes = minutePattern.find(value)?.groupValues?.get(1)?.toIntOrNull()
            if (hours != null || minutes != null) return ((hours ?: 0) * 60 + (minutes ?: 0)).takeIf { it > 0 }
            val parts = value.split(":").map { it.trim().toIntOrNull() }
            if (parts.size == 2 && parts[0] != null && parts[1] != null) return parts[0]!! * 60 + parts[1]!!
            return value.trim().toIntOrNull()?.takeIf { it > 0 }
        }
    }
}

data class Video(
    val id: String,
    val title: String,
    val season: Int? = null,
    val episode: Int? = null,
    val released: Instant? = null,
    val thumbnail: String? = null,
    val overview: String? = null,
) {
    /** Kurzform wie „S03 E01“. */
    val code: String? get() = if (season != null && episode != null) episodeCode(season, episode) else null

    companion object {
        fun from(json: JsonObject): Video? {
            val id = json.string("id") ?: return null
            return Video(
                id = id,
                title = json.string("title") ?: json.string("name") ?: id,
                season = json.int("season"),
                episode = json.int("episode") ?: json.int("number"),
                released = json.date("released") ?: json.date("firstAired"),
                thumbnail = validUrl(json.string("thumbnail")),
                overview = json.string("overview") ?: json.string("description"),
            )
        }
    }
}

fun episodeCode(season: Int, episode: Int): String = String.format(Locale.ROOT, "S%02d E%02d", season, episode)

data class CatalogPage(val metas: List<Meta>, val hasMore: Boolean = false) {
    companion object {
        fun from(json: JsonObject) = CatalogPage(json.objects("metas", Meta::from), json.bool("hasMore") ?: false)
    }
}

// MARK: Quellen

/** Eine Quelle für einen Titel, wie sie ein Addon unter `/stream` liefert. */
data class Stream(
    val url: String? = null,
    val infoHash: String? = null,
    /** Stelle der Datei im Torrent, ab 0 gezählt. Nur bei Torrents. */
    val fileIndex: Int? = null,
    /** Tracker und DHT-Hinweise zum Torrent, etwa `tracker:udp://…`. */
    val sources: List<String> = emptyList(),
    val ytId: String? = null,
    val externalUrl: String? = null,
    val name: String? = null,
    val title: String? = null,
    val filename: String? = null,
    val videoSize: Long? = null,
    val bingeGroup: String? = null,
    val notWebReady: Boolean = false,
    val requestHeaders: Map<String, String> = emptyMap(),
    val subtitles: List<Subtitle> = emptyList(),
) {
    val kind: StreamKind
        get() {
            val scheme = url?.let(UrlParts::parse)?.scheme
            return when {
                url != null && (scheme == "http" || scheme == "https") -> StreamKind.Direct(url)
                infoHash != null || scheme == "magnet" -> StreamKind.Torrent
                ytId != null -> StreamKind.Youtube(ytId)
                externalUrl != null -> StreamKind.External(externalUrl)
                else -> StreamKind.Unknown
            }
        }

    /**
     * Frames spielt nur direkte Links ab, also das, was Debrid-Addons liefern. Torrents laufen auf dem Gerät nicht.
     * Ausnahme: Torrents, die [TorrentStreams] für Real-Debrid vorbereitet hat. Die löst der Player über Real-Debrid auf.
     */
    val playableUrl: String?
        get() = (kind as? StreamKind.Direct)?.url ?: url?.takeIf(TorrentLink::isTorrentLink)

    companion object {
        fun from(json: JsonObject): Stream {
            val hints = json.obj("behaviorHints")
            return Stream(
                url = validUrl(json.string("url")),
                infoHash = json.string("infoHash"),
                fileIndex = json.int("fileIdx"),
                sources = json.strings("sources"),
                ytId = json.string("ytId"),
                externalUrl = validUrl(json.string("externalUrl")),
                name = json.string("name"),
                // Neuere Addons schreiben den Beschreibungstext nach `description`, ältere nach `title`.
                title = json.string("description") ?: json.string("title"),
                filename = hints?.string("filename"),
                videoSize = hints?.double("videoSize")?.toLong(),
                bingeGroup = hints?.string("bingeGroup"),
                notWebReady = hints?.bool("notWebReady") ?: false,
                requestHeaders = hints?.obj("proxyHeaders")?.stringMap("request") ?: emptyMap(),
                subtitles = json.objects("subtitles", Subtitle::from),
            )
        }
    }
}

sealed interface StreamKind {
    data class Direct(val url: String) : StreamKind
    data object Torrent : StreamKind
    data class Youtube(val id: String) : StreamKind
    data class External(val url: String) : StreamKind
    data object Unknown : StreamKind
}

data class Subtitle(val id: String, val url: String, val lang: String) {
    companion object {
        fun from(json: JsonObject): Subtitle? {
            val url = validUrl(json.string("url")) ?: return null
            return Subtitle(json.string("id") ?: url, url, json.string("lang") ?: "und")
        }
    }
}

// MARK: Bibliothek

/** Ein Eintrag der Stremio-Bibliothek samt Wiedergabestand, wie ihn das Konto speichert. */
data class LibraryItem(
    val id: String,
    val name: String,
    val type: String,
    val poster: String? = null,
    val posterShape: PosterShape = PosterShape.POSTER,
    val removed: Boolean = false,
    val temp: Boolean = false,
    val modified: Instant? = null,
    val lastWatched: Instant? = null,
    /** Position und Länge in Millisekunden. */
    val timeOffset: Double = 0.0,
    val duration: Double = 0.0,
    val videoId: String? = null,
    val timesWatched: Int = 0,
) {
    /** In der Bibliothek sichtbar: weder entfernt noch nur vorübergehend für den Wiedergabestand angelegt. */
    val isInLibrary: Boolean get() = !removed && !temp

    /** Anteil zwischen 0 und 1, `null` wenn nichts angefangen wurde. */
    val progress: Double? get() = if (duration > 0 && timeOffset > 0) minOf(1.0, timeOffset / duration) else null

    /** Angefangen, aber nicht zu Ende gesehen. Entfernte Einträge zählen mit, solange ihr Stand noch gilt. */
    val isContinueWatching: Boolean
        get() = progress?.let { it < WatchProgress.FINISHED_FRACTION && !(removed && !temp) } ?: false

    companion object {
        fun from(json: JsonObject): LibraryItem? {
            val id = json.string("_id") ?: return null
            val state = json.obj("state")
            return LibraryItem(
                id = id,
                name = json.string("name") ?: id,
                type = json.string("type") ?: "other",
                poster = validUrl(json.string("poster")),
                posterShape = PosterShape.of(json.string("posterShape")),
                removed = json.bool("removed") ?: false,
                temp = json.bool("temp") ?: false,
                modified = json.date("_mtime"),
                lastWatched = state?.date("lastWatched"),
                timeOffset = state?.double("timeOffset") ?: 0.0,
                duration = state?.double("duration") ?: 0.0,
                videoId = state?.string("video_id"),
                timesWatched = state?.int("timesWatched") ?: 0,
            )
        }
    }
}

val List<LibraryItem>.library: List<LibraryItem>
    get() = filter { it.isInLibrary }.sortedByDescending { it.modified ?: Instant.MIN }

val List<LibraryItem>.continueWatching: List<LibraryItem>
    get() = filter { it.isContinueWatching }.sortedByDescending { it.lastWatched ?: Instant.MIN }

/** Position in Sekunden, an der die Wiedergabe dieses Videos weitergeht. `null`, wenn es von vorn beginnt. */
fun List<LibraryItem>.resumePosition(metaId: String, videoId: String): Double? {
    val item = firstOrNull { it.id == metaId } ?: return null
    if (item.videoId != null && item.videoId != videoId) return null
    val fraction = item.progress ?: return null
    if (fraction >= WatchProgress.FINISHED_FRACTION || item.timeOffset < 15_000) return null
    return item.timeOffset / 1000
}
