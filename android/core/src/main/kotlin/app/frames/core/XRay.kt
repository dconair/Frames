package app.frames.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs

/**
 * Was das X-Ray im Player zeigt: wer mitspielt und welche Musik zum Titel gehört.
 *
 * Szenengenaue Angaben gibt es nicht als freie Quelle. Frames zeigt deshalb die Besetzung des Titels
 * (bei Serien mit den Gaststars der laufenden Folge) und den offiziellen Soundtrack.
 */
data class XRayRequest(
    val metaId: String, val type: String, val name: String, val year: Int? = null, val season: Int? = null, val episode: Int? = null,
    /** Namen der Besetzung, wie das Addon sie liefert. Grundlage, wenn TVmaze den Titel nicht kennt. */
    val castNames: List<String> = emptyList(),
) {
    val imdbId: String? get() = metaId.substringBefore(':').takeIf { it.startsWith("tt") && it.length > 2 && it.drop(2).all(Char::isDigit) }
    val isSeries: Boolean get() = type == "series" || season != null

    companion object {
        /** Liest Staffel und Folge aus einer Stremio-id wie „tt0903747:2:3“. */
        fun of(metaId: String, type: String, name: String, videoId: String, year: Int? = null, castNames: List<String> = emptyList()): XRayRequest {
            val episode = TorrentRef.episode(videoId)
            return XRayRequest(metaId, type, name, year, episode?.season, episode?.number, castNames)
        }
    }
}

/** Eine Person aus der Besetzung. Spielt jemand mehrere Rollen, stehen sie mit „ / “ getrennt. */
data class XRayPerson(val name: String, val character: String? = null, val photo: String? = null, val isGuest: Boolean = false)

/** Ein Stück aus einem Soundtrack. Dauer in Sekunden. */
data class XRayTrack(val id: String, val title: String, val artist: String, val duration: Double? = null) {
    val durationLabel: String? get() = duration?.let(::formatPlaybackTime)
}

/** Ein Soundtrack-Album, etwa „Music From the Original Series“ oder die Filmmusik (`isScore`). */
data class XRaySoundtrack(val id: String, val title: String, val year: Int? = null, val isScore: Boolean = false, val tracks: List<XRayTrack> = emptyList()) {
    /** Cover des Albums aus dem Cover Art Archive. Fehlt dort eins, antwortet die Adresse mit 404. */
    val cover: String get() = "https://coverartarchive.org/release-group/$id/front-250"
}

/**
 * Besetzung mit Fotos und Rollen von TVmaze. Frei nutzbar, ohne Schlüssel, Lizenz CC BY-SA.
 *
 * Serien findet TVmaze über die IMDb-id, dazu kommen die Gaststars der laufenden Folge.
 * Für Filme kennt TVmaze keine Besetzung, dort ergänzt es nur die Fotos zu den Namen aus dem Addon.
 */
class CastService(private val http: HttpTransport, private val base: String = "https://api.tvmaze.com") {
    suspend fun cast(request: XRayRequest): List<XRayPerson> {
        val imdb = request.imdbId
        if (request.isSeries && imdb != null) {
            val show = get("lookup/shows", "imdb" to imdb).asObject?.int("id")
            if (show != null) {
                val people = coroutineScope {
                    val main = async { credits(get("shows/$show/cast"), false) }
                    val guests = async { guests(show, request.season, request.episode) }
                    merge(main.await() + guests.await())
                }
                if (people.isNotEmpty()) return people
            }
        }
        return withPhotos(request.castNames)
    }

    private suspend fun guests(show: Int, season: Int?, episode: Int?): List<XRayPerson> {
        if (season == null || episode == null) return emptyList()
        val id = get("shows/$show/episodebynumber", "number" to "$episode", "season" to "$season").asObject?.int("id") ?: return emptyList()
        return credits(get("episodes/$id/guestcast"), true)
    }

    private fun credits(json: JsonElement?, guest: Boolean): List<XRayPerson> = json.asArray.orEmpty().mapNotNull { entry ->
        val person = entry.asObject?.obj("person") ?: return@mapNotNull null
        XRayPerson(person.string("name") ?: return@mapNotNull null, entry.asObject?.obj("character")?.string("name"), photo(person), guest)
    }

    private fun photo(person: JsonObject): String? = person.obj("image")?.let { validUrl(it.string("medium") ?: it.string("original")) }

    /** Hauptbesetzung zuerst, dann die Gäste. Spielt jemand mehrere Rollen, wird daraus eine Zeile. */
    private fun merge(all: List<XRayPerson>): List<XRayPerson> {
        val result = LinkedHashMap<String, XRayPerson>()
        for (person in all) {
            val known = result[person.name]
            result[person.name] = if (known == null) person else known.copy(
                character = if (person.character != null && person.character !in known.character.orEmpty()) {
                    listOfNotNull(known.character, person.character).joinToString(" / ")
                } else {
                    known.character
                },
                photo = known.photo ?: person.photo,
            )
        }
        return result.values.toList()
    }

    /** Sucht zu den ersten zwölf Namen ein Foto. TVmaze erlaubt 20 Anfragen in zehn Sekunden. */
    private suspend fun withPhotos(names: List<String>): List<XRayPerson> = coroutineScope {
        val unique = names.distinct()
        val photos = unique.take(12).map { name ->
            async {
                val wanted = normalizedName(name)
                get("search/people", "q" to name).asArray.orEmpty().mapNotNull { it.asObject?.obj("person") }
                    .firstOrNull { normalizedName(it.string("name").orEmpty()) == wanted && photo(it) != null }?.let(::photo)
            }
        }.awaitAll()
        unique.mapIndexed { index, name -> XRayPerson(name, photo = photos.getOrNull(index)) }
    }

    private suspend fun get(path: String, vararg query: Pair<String, String>): JsonElement? =
        attempt { parseJson(http.getText(withQuery("$base/$path", query.toList()))) }
}

/**
 * Offizielle Soundtracks aus MusicBrainz. Frei nutzbar, ohne Schlüssel, höchstens eine Anfrage pro Sekunde.
 *
 * Gesucht werden Alben mit dem Typ „Soundtrack“, deren Titel mit dem Namen des Films oder der Serie beginnt.
 * Songs („Music From …“) stehen vor der Filmmusik („Original Score“).
 */
class SoundtrackService(
    private val http: HttpTransport, private val base: String = "https://musicbrainz.org/ws/2", private val pauseMillis: Long = 1100,
) {
    /**
     * Bis zu `limit` Alben mit ihren Stücken. Wirft, wenn MusicBrainz nicht antwortet,
     * damit die App „erneut versuchen“ anbieten kann statt „kein Soundtrack“ zu melden.
     */
    suspend fun soundtracks(request: XRayRequest, limit: Int = 2): List<XRaySoundtrack> {
        val query = "releasegroup:\"${request.name.replace("\"", "")}\" AND secondarytype:soundtrack"
        val found = get("release-group", "query" to query, "limit" to "15") ?: return emptyList()
        return pick(found.objects("release-groups", Group::from), request).take(limit).mapNotNull { group ->
            val releases = get("release", "release-group" to group.id, "inc" to "recordings+artist-credits", "status" to "official", "limit" to "1")
            val tracks = releases?.objects("releases") { tracks(it) }?.firstOrNull().orEmpty()
            if (tracks.isEmpty()) null else XRaySoundtrack(group.id, group.title, group.year, group.isScore, tracks)
        }
    }

    data class Group(val id: String, val title: String, val year: Int? = null) {
        val isScore: Boolean
            get() = normalizedName(title).let { "score" in it && "songs" !in it && "music from" !in it }

        companion object {
            fun from(json: JsonObject): Group? = Group(
                json.string("id") ?: return null, json.string("title") ?: return null,
                json.string("first-release-date")?.take(4)?.toIntOrNull(),
            )
        }
    }

    private fun tracks(release: JsonObject): List<XRayTrack> = release.objects("media") { medium ->
        medium.objects("tracks") { track ->
            val artist = track.objects("artist-credit") { it.string("name").orEmpty() + (it["joinphrase"].let { p -> p as? kotlinx.serialization.json.JsonPrimitive }?.content ?: "") }
            XRayTrack(track.string("id")!!, track.string("title")!!, artist.joinToString("").trim(), track.double("length")?.div(1000))
        }
    }.flatten()

    /** `null` heißt: MusicBrainz kennt das nicht. Ein Fehler heißt: keine Antwort. */
    private suspend fun get(path: String, vararg query: Pair<String, String>): JsonObject? {
        val url = withQuery("$base/$path", query.toList() + ("fmt" to "json"))
        // MusicBrainz verlangt, dass sich jede Anwendung mit Namen meldet.
        val request = HttpRequest(url, headers = mapOf("Accept" to "application/json", "User-Agent" to "Frames/0.1 (Stremio-Client)"))
        // MusicBrainz antwortet mit 503, wenn Anfragen zu dicht kommen. Dann mit wachsendem Abstand bis zu viermal versuchen.
        var lastError: FramesError = FramesError.Network("MusicBrainz antwortet nicht")
        for (attempt in 0 until 4) {
            throttle(pauseMillis shl attempt)
            try {
                val response = http.send(request)
                if (response.status == 503 || response.status == 429) {
                    lastError = FramesError.Http(response.status)
                    continue
                }
                return if (response.isSuccess) runCatching { parseObject(response.text) }.getOrNull() else null
            } catch (error: FramesError) {
                lastError = error
            }
        }
        throw lastError
    }

    companion object {
        private val lock = Mutex()
        private var next = 0L

        /** Hält alle Anfragen der App an MusicBrainz auseinander, auch über mehrere Player hinweg. */
        private suspend fun throttle(gap: Long) {
            val wait = lock.withLock {
                val now = System.nanoTime() / 1_000_000
                val start = maxOf(now, next)
                next = start + gap
                start - now
            }
            if (wait > 0) delay(wait)
        }

        /** Wählt aus den Treffern die Alben, die wirklich zu diesem Titel gehören. */
        fun pick(groups: List<Group>, request: XRayRequest): List<Group> {
            val name = normalizedName(request.name)
            if (name.isEmpty()) return emptyList()
            return groups.filter { group ->
                val title = normalizedName(group.title)
                if (title != name && !title.startsWith("$name ")) return@filter false
                // Parodien, Cover-Alben und Hörspiele sind keine Soundtracks des Titels.
                val rest = title.drop(name.length)
                if (listOf("parody", "tribute", "inspired by", "karaoke", "cover").any { it in rest }) return@filter false
                // Bei Filmen erscheint der Soundtrack fast immer im selben Jahr. So fallen Neuverfilmungen heraus.
                request.isSeries || request.year == null || group.year == null || abs(group.year - request.year) <= 1
            }.sortedBy { it.isScore }
        }
    }
}
