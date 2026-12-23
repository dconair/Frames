package app.frames.core

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject

/**
 * Alles, was auf Hülle und Disc gedruckt wird, wenn der Player pausiert.
 *
 * Frames zeichnet beides selbst aus einer festen Vorlage. Die Felder kommen aus mehreren Quellen,
 * jede füllt nur, was noch fehlt: zuerst das Addon, dann TMDB (mit eigenem Schlüssel), dann Wikidata
 * (frei, ohne Schlüssel). Echte Disc-Bilder liefert fanart.tv (mit eigenem Schlüssel).
 * Was keine Quelle kennt, bleibt leer und wird einfach weggelassen.
 */
data class DiscLabel(
    val title: String,
    /** Bei Serien die Staffel der laufenden Folge. */
    val season: Int? = null,
    val year: String? = null,
    val runtimeMinutes: Int? = null,
    /** Altersfreigabe, nur die Zahl: „12“. */
    val rating: String? = null,
    val studio: String? = null,
    val tagline: String? = null,
    val cast: List<String> = emptyList(),
    val director: String? = null,
    val credits: List<Credit> = emptyList(),
    val poster: String? = null,
    val logo: String? = null,
    /** Szenenbild ohne Schrift. Darauf steht der Aufdruck der Disc, damit der Titel nicht doppelt erscheint. */
    val backdrop: String? = null,
    /** Eingescanntes Disc-Bild von fanart.tv, rund mit durchsichtigem Loch. */
    val discArt: String? = null,
    /** Welche Quellen beigetragen haben, in dieser Reihenfolge. */
    val sources: List<String> = emptyList(),
) {
    data class Credit(val role: Role, val names: List<String>)

    /** Reihenfolge wie im Abspannblock eines Filmplakats. */
    enum class Role(val label: String) {
        MUSIC("MUSIK"), CAMERA("KAMERA"), EDITOR("SCHNITT"), WRITER("DREHBUCH"), PRODUCER("PRODUZIERT VON"), CREATOR("IDEE"), DIRECTOR("REGIE")
    }

    /** Übernimmt aus `other`, was hier noch fehlt. Vorhandenes bleibt, die Rollen im Abspann werden ergänzt. */
    fun filling(other: DiscLabel, source: String): DiscLabel {
        val merged = copy(
            year = year ?: other.year, runtimeMinutes = runtimeMinutes ?: other.runtimeMinutes, rating = rating ?: other.rating,
            studio = studio ?: other.studio, tagline = tagline ?: other.tagline, director = director ?: other.director,
            poster = poster ?: other.poster, logo = logo ?: other.logo, backdrop = backdrop ?: other.backdrop,
            discArt = discArt ?: other.discArt, cast = cast.ifEmpty { other.cast },
            credits = (credits + other.credits.filter { new -> new.names.isNotEmpty() && credits.none { it.role == new.role } }).sortedBy { it.role },
        )
        return if (merged != this.copy(credits = credits.sortedBy { it.role }) && source !in sources) merged.copy(sources = sources + source) else merged
    }

    companion object {
        /** „FSK 12“, „ab 12“, „12“ → „12“. Andere Systeme („PG-13“, „TV-MA“) bleiben, wie sie sind. */
        fun normalizedRating(raw: String?): String? {
            val text = raw?.nilIfBlank ?: return null
            val upper = text.uppercase()
            if (!upper.startsWith("FSK") && !upper.startsWith("AB ") && !upper.all { it.isDigit() }) return text
            return upper.filter { it.isDigit() }.toIntOrNull()?.toString()
        }

        /** Laufzeit aus Angaben wie „158 min“, „2h 38min“ oder „158“. */
        fun minutes(runtime: String?): Int? {
            val text = runtime?.lowercase()?.ifEmpty { null } ?: return null
            val numbers = Regex("[0-9]+").findAll(text).mapNotNull { it.value.toIntOrNull() }.toList()
            if ('h' in text && numbers.size >= 2) return numbers[0] * 60 + numbers[1]
            if ('h' in text && numbers.size == 1 && 'm' !in text) return numbers[0] * 60
            return numbers.firstOrNull()
        }
    }
}

/** Was der Player über den laufenden Titel weiß. Daraus entsteht der Grundstock der Beschriftung. */
data class DiscRequest(
    val metaId: String, val isSeries: Boolean, val title: String, val season: Int? = null, val year: String? = null, val runtime: String? = null,
    val cast: List<String> = emptyList(), val directors: List<String> = emptyList(),
    val poster: String? = null, val logo: String? = null, val backdrop: String? = null,
) {
    /** Was das Addon und Metahub schon mitbringen, ganz ohne Anfrage. */
    val base: DiscLabel
        get() {
            val art = Artwork.basic(metaId, logo, backdrop, poster)
            return DiscLabel(
                title, season, year?.take(4), DiscLabel.minutes(runtime), cast = cast.take(4), director = directors.firstOrNull(),
                poster = art.poster, logo = art.logo, backdrop = art.background, sources = listOf("Addon"),
            )
        }
}

/** Holt die Beschriftung aus allen Quellen und merkt sich die Antworten für die Sitzung. */
class DiscLabelService(private val http: HttpTransport) {
    private data class Answers(val tmdb: DiscLabel?, val wiki: DiscLabel?, val disc: String?) {
        val isEmpty: Boolean get() = tmdb == null && wiki == null && disc == null
    }

    private val lock = Mutex()
    private val answers = HashMap<String, Answers>()

    suspend fun label(request: DiscRequest, tmdbKey: String?, fanartKey: String?, useWikidata: Boolean = true): DiscLabel {
        val imdb = Artwork.imdbId(request.metaId) ?: return request.base
        val tmdb = tmdbKey?.nilIfBlank
        val fanart = fanartKey?.nilIfBlank
        val key = "$imdb|${request.isSeries}|${request.season}|${tmdb != null}|${fanart != null}|$useWikidata"
        // Ein zweiter Aufruf für denselben Titel wartet auf das Ergebnis des ersten.
        val found = lock.withLock {
            answers[key] ?: ask(imdb, request, tmdb, fanart, useWikidata).also { if (!it.isEmpty) answers[key] = it }
        }
        return compose(request.base, found, request.season)
    }

    private suspend fun ask(imdb: String, request: DiscRequest, tmdb: String?, fanart: String?, useWikidata: Boolean): Answers = coroutineScope {
        val fromTmdb = async { tmdb?.let { key -> attempt { TmdbDiscSource(key, http).label(imdb, request.isSeries, request.season) } } }
        val fromWiki = async { if (useWikidata) attempt { WikidataDiscSource(http).label(imdb, request.isSeries) } else null }
        val disc = async { if (fanart != null && !request.isSeries) attempt { FanartDiscSource(fanart, http).discArt(imdb) } else null }
        Answers(fromTmdb.await(), fromWiki.await(), disc.await())
    }

    private fun compose(base: DiscLabel, found: Answers, season: Int?): DiscLabel {
        var label = base
        found.tmdb?.let { tmdb ->
            // TMDB kennt Staffelposter und deutsche Logos: die gehen vor die Angaben des Addons.
            label = label.copy(
                poster = if (season != null) tmdb.poster ?: label.poster else label.poster,
                logo = tmdb.logo ?: label.logo, backdrop = tmdb.backdrop ?: label.backdrop,
            ).filling(tmdb, "TMDB")
        }
        found.wiki?.let { label = label.filling(it, "Wikidata") }
        found.disc?.let { label = label.copy(discArt = it, sources = label.sources + "fanart.tv") }
        return label
    }
}

/** Freigabe, Studio, Slogan und Abspann von TMDB. Braucht denselben Schlüssel wie die Bilder. */
internal class TmdbDiscSource(key: String, http: HttpTransport, private val language: String = "de") {
    private val requests = TmdbRequests(key, http)

    suspend fun label(imdbId: String, series: Boolean, season: Int?): DiscLabel? {
        val found = requests.get("find/$imdbId", listOf("external_source" to "imdb_id"))
        val id = found.objects(if (series) "tv_results" else "movie_results") { it.int("id") }.firstOrNull() ?: return null
        val details = requests.get(
            "${if (series) "tv" else "movie"}/$id",
            listOf(
                "language" to language, "append_to_response" to if (series) "content_ratings,images" else "release_dates,credits,images",
                "include_image_language" to "$language,en,null",
            ),
        )
        val label = if (series) parseSeries(details, language) else parseMovie(details, language)
        if (!series || season == null) return label
        val poster = attempt { requests.get("tv/$id/season/$season", listOf("language" to language)) }?.string("poster_path")
        return if (poster == null) label else label.copy(poster = TmdbArtwork.IMAGE_BASE + "w500" + poster)
    }

    companion object {
        private fun country(language: String) = if (language == "de") "DE" else language.uppercase()

        fun parseMovie(json: JsonObject, language: String = "de"): DiscLabel {
            val crew = json.obj("credits")?.objects("crew") { it }.orEmpty()
            fun names(vararg jobs: String) =
                crew.filter { it.string("job") in jobs }.mapNotNull { it.string("name") }.distinct().take(2)
            val certificates = json.obj("release_dates")?.objects("results") { it }.orEmpty()
                .firstOrNull { it.string("iso_3166_1") == country(language) }
                ?.objects("release_dates") { it.string("certification")?.nilIfBlank }.orEmpty()
            return common(json, language).copy(
                year = json.string("release_date")?.take(4)?.nilIfBlank,
                runtimeMinutes = json.int("runtime")?.takeIf { it > 0 },
                rating = DiscLabel.normalizedRating(certificates.firstOrNull()),
                credits = listOf(
                    DiscLabel.Role.MUSIC to names("Original Music Composer", "Music"),
                    DiscLabel.Role.CAMERA to names("Director of Photography"), DiscLabel.Role.EDITOR to names("Editor"),
                    DiscLabel.Role.WRITER to names("Screenplay", "Writer"), DiscLabel.Role.PRODUCER to names("Producer"),
                    DiscLabel.Role.DIRECTOR to names("Director"),
                ).filter { it.second.isNotEmpty() }.map { DiscLabel.Credit(it.first, it.second) },
                director = names("Director").firstOrNull(),
                cast = json.obj("credits")?.objects("cast") { it.string("name") }.orEmpty().take(4),
            )
        }

        fun parseSeries(json: JsonObject, language: String = "de"): DiscLabel {
            val label = common(json, language)
            val creators = json.objects("created_by") { it.string("name") }.take(2)
            return label.copy(
                year = json.string("first_air_date")?.take(4)?.nilIfBlank,
                runtimeMinutes = json.list("episode_run_time") { it.asText?.toIntOrNull() }.firstOrNull(),
                rating = DiscLabel.normalizedRating(
                    json.obj("content_ratings")?.objects("results") { it }.orEmpty()
                        .firstOrNull { it.string("iso_3166_1") == country(language) }?.string("rating"),
                ),
                credits = if (creators.isEmpty()) emptyList() else listOf(DiscLabel.Credit(DiscLabel.Role.CREATOR, creators)),
                studio = label.studio ?: json.objects("networks") { it.string("name") }.firstOrNull(),
            )
        }

        /** Was Filme und Serien gemeinsam haben: Titel, Slogan, Studio, Poster und Logo. */
        private fun common(json: JsonObject, language: String): DiscLabel {
            val art = json.obj("images")?.let { TmdbArtwork.pick(it, language) }
            return DiscLabel(
                title = json.string("title") ?: json.string("name").orEmpty(),
                tagline = json.string("tagline")?.nilIfBlank,
                studio = json.objects("production_companies") { it.string("name")?.nilIfBlank }.firstOrNull(),
                poster = art?.poster ?: json.string("poster_path")?.let { TmdbArtwork.IMAGE_BASE + "w500" + it },
                logo = art?.logo, backdrop = art?.background,
            )
        }
    }
}

/** Freie Wissensdatenbank, ohne Schlüssel. Kennt für viele Filme die FSK, das Studio und den Abspann. */
internal class WikidataDiscSource(private val http: HttpTransport) {
    suspend fun label(imdbId: String, series: Boolean): DiscLabel? {
        val values = properties.keys.joinToString(" ") { "wdt:$it" }
        val query = "SELECT ?p ?vLabel WHERE { ?item wdt:P345 \"$imdbId\" . VALUES ?p { $values } ?item ?p ?v . " +
            "SERVICE wikibase:label { bd:serviceParam wikibase:language \"de,en\". } }"
        val response = http.send(
            HttpRequest(
                withQuery("https://query.wikidata.org/sparql", listOf("query" to query, "format" to "json")),
                // Wikidata verlangt einen erkennbaren Namen für automatische Anfragen.
                headers = mapOf("Accept" to "application/sparql-results+json", "User-Agent" to "Frames/1.0 (Stremio-Client)"),
                timeoutSeconds = 12,
            ),
        )
        if (!response.isSuccess) throw FramesError.Http(response.status)
        return parse(response.text, series)
    }

    companion object {
        private val properties = mapOf(
            "P1981" to "rating", "P272" to "studio", "P449" to "network", "P86" to "music", "P344" to "camera", "P1040" to "editor",
            "P58" to "writer", "P162" to "producer", "P57" to "director", "P2047" to "duration",
        )

        fun parse(text: String, series: Boolean): DiscLabel? {
            val bindings = runCatching { parseObject(text) }.getOrNull()?.obj("results")?.objects("bindings") { it } ?: return null
            val grouped = HashMap<String, MutableList<String>>()
            for (binding in bindings) {
                val name = properties[binding.obj("p")?.string("value")?.substringAfterLast('/')] ?: continue
                val value = binding.obj("vLabel")?.string("value")?.nilIfBlank ?: continue
                // Ohne deutsches oder englisches Etikett liefert Wikidata nur die Kennung, etwa „Q12345“.
                if (value.startsWith("Q") && value.drop(1).all { it.isDigit() }) continue
                val list = grouped.getOrPut(name) { mutableListOf() }
                if (value !in list) list.add(value)
            }
            if (grouped.isEmpty()) return null
            fun first(key: String) = grouped[key]?.firstOrNull()
            val roles = if (series) listOf(DiscLabel.Role.MUSIC to "music", DiscLabel.Role.CAMERA to "camera", DiscLabel.Role.PRODUCER to "producer")
            else listOf(
                DiscLabel.Role.MUSIC to "music", DiscLabel.Role.CAMERA to "camera", DiscLabel.Role.EDITOR to "editor",
                DiscLabel.Role.WRITER to "writer", DiscLabel.Role.PRODUCER to "producer", DiscLabel.Role.DIRECTOR to "director",
            )
            return DiscLabel(
                title = "",
                rating = DiscLabel.normalizedRating(first("rating")),
                studio = if (series) first("network") ?: first("studio") else first("studio"),
                runtimeMinutes = first("duration")?.toDoubleOrNull()?.toInt()?.takeIf { it > 0 },
                // Bei Serien führt Wikidata jede Folgenregie auf, das passt nicht auf eine Hülle.
                director = if (series) null else first("director"),
                credits = roles.mapNotNull { (role, key) -> grouped[key]?.let { DiscLabel.Credit(role, it.take(2)) } },
            )
        }
    }
}

/** Eingescannte Disc-Bilder. Braucht einen kostenlosen persönlichen Schlüssel von fanart.tv. */
internal class FanartDiscSource(private val key: String, private val http: HttpTransport) {
    suspend fun discArt(imdbId: String): String? {
        val response = http.send(
            HttpRequest(withQuery("https://webservice.fanart.tv/v3/movies/$imdbId", listOf("api_key" to key)), timeoutSeconds = 12),
        )
        if (!response.isSuccess) throw FramesError.Http(response.status)
        return pick(response.text)
    }

    companion object {
        /** Blu-ray vor DVD, eigene Sprache vor Englisch vor ohne Sprache, dann die meisten Likes. */
        fun pick(text: String, language: String = "de"): String? {
            val discs = runCatching { parseObject(text) }.getOrNull()?.objects("moviedisc") { it }.orEmpty()
            return discs.maxByOrNull { disc ->
                val type = disc.string("disc_type")?.lowercase().orEmpty()
                val lang = disc.string("lang")?.lowercase().orEmpty()
                minOf(disc.int("likes") ?: 0, 999) + (if (type == "bluray") 10_000 else if (type == "3d") 5_000 else 0) +
                    (if (lang == language) 3_000 else if (lang == "en") 2_000 else if (lang == "00" || lang.isEmpty()) 1_000 else 0)
            }?.string("url")
        }
    }
}
