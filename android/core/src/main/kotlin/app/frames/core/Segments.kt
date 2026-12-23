package app.frames.core

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject

/** Abschnitte einer Folge, die man überspringen kann: Rückblick, Intro, Abspann, Vorschau. */
enum class SegmentKind(
    /** Beschriftung der Taste im Player. */
    val skipLabel: String,
    /** Kurze Meldung nach dem automatischen Sprung. */
    val skippedLabel: String,
) {
    RECAP("RÜCKBLICK ÜBERSPRINGEN", "RÜCKBLICK ÜBERSPRUNGEN"),
    INTRO("INTRO ÜBERSPRINGEN", "INTRO ÜBERSPRUNGEN"),
    CREDITS("ABSPANN ÜBERSPRINGEN", "ABSPANN ÜBERSPRUNGEN"),
    PREVIEW("VORSCHAU ÜBERSPRINGEN", "VORSCHAU ÜBERSPRUNGEN"),
}

/** Woher die Zeitmarken einer Folge stammen. */
enum class SegmentSource(val label: String) {
    INTRO_DB("IntroDB"), THE_INTRO_DB("TheIntroDB"), ANI_SKIP("AniSkip"), CHAPTERS("Kapitel"), TEST("Test")
}

/** Ein Abschnitt in Sekunden auf der Zeitachse des Players. Ohne Ende reicht er bis zum Schluss. */
data class MediaSegment(val kind: SegmentKind, val start: Double, val end: Double?, val source: SegmentSource) {
    /** Ende, wobei ein offenes Ende die Dauer der Datei nimmt. */
    fun end(duration: Double): Double = end ?: if (duration > 0) duration else Double.MAX_VALUE

    fun contains(time: Double, duration: Double): Boolean = time >= start && time < end(duration)

    /** Unbrauchbare Angaben (Ende vor Anfang, null Sekunden lang) fallen weg. */
    internal val isUsable: Boolean
        get() = start.isFinite() && start >= 0 && (end == null || (end.isFinite() && end - start >= 1))
}

/** Alle bekannten Abschnitte einer Folge. */
class MediaSegments(segments: List<MediaSegment> = emptyList()) {
    val segments: List<MediaSegment> = segments.filter { it.isUsable }.sortedBy { it.start }
    val isEmpty: Boolean get() = segments.isEmpty()

    /** Rückblick oder Intro an dieser Stelle, sofern danach noch genug übrig ist, dass sich ein Sprung lohnt. */
    fun skippable(time: Double, duration: Double): MediaSegment? = segments.firstOrNull {
        (it.kind == SegmentKind.INTRO || it.kind == SegmentKind.RECAP) && it.contains(time, duration) && it.end(duration) - time > 1.5
    }

    /**
     * Ab hier läuft der Abspann. Ein Abschnitt in der ersten Hälfte gilt nicht: manche Quellen nennen
     * den Vorspann mit Namen auch „credits“. Einer hinter dem Ende stammt von einer anderen Schnittfassung.
     */
    fun creditsStart(duration: Double): Double? = segments
        .filter { it.kind == SegmentKind.CREDITS || it.kind == SegmentKind.PREVIEW }
        .filter { duration <= 0 || (it.start >= duration * 0.5 && it.start < duration) }
        .minOfOrNull { it.start }

    /** Ein Kapitel, wie es die Datei mitbringt. */
    data class Chapter(val name: String, val start: Double, val duration: Double)

    companion object {
        /** Führt mehrere Quellen zusammen. Je Art zählt die erste Quelle, die sie kennt. */
        fun merged(sets: List<MediaSegments>): MediaSegments = MediaSegments(
            SegmentKind.entries.flatMap { kind ->
                sets.map { set -> set.segments.filter { it.kind == kind } }.firstOrNull { it.isNotEmpty() }.orEmpty()
            },
        )

        /**
         * Liest Abschnitte aus Kapitelnamen wie „Intro“, „Opening“, „Recap“, „Abspann“ oder „ED“.
         * Nummerierte Kapitel („Chapter 01“) tragen nichts bei.
         */
        fun fromChapters(chapters: List<Chapter>): MediaSegments = MediaSegments(
            chapters.mapNotNull { chapter ->
                val kind = kindOfChapter(chapter.name)?.takeIf { chapter.duration > 0 } ?: return@mapNotNull null
                MediaSegment(kind, chapter.start, chapter.start + chapter.duration, SegmentSource.CHAPTERS)
            },
        )

        fun kindOfChapter(name: String): SegmentKind? {
            val words = foldAccents(name).split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return null
            val text = words.joinToString(" ")
            fun has(vararg phrases: String) = phrases.any { if (' ' in it) it in text else it in words }
            return when {
                has("recap", "previously", "ruckblick", "rueckblick", "bisher", "zuvor") -> SegmentKind.RECAP
                has("preview", "vorschau", "next episode", "naechste folge", "nachste folge", "next time") -> SegmentKind.PREVIEW
                // Vor dem Abspann prüfen, damit „Opening Credits“ als Intro gilt.
                has("intro", "opening", "op", "vorspann", "titelsequenz") -> SegmentKind.INTRO
                has("credits", "credit", "ending", "ed", "outro", "abspann", "nachspann") -> SegmentKind.CREDITS
                else -> null
            }
        }
    }
}

/**
 * Eine Folge, wie Stremio sie benennt: „tt0903747:1:2“ für Serien mit IMDb-Nummer,
 * „kitsu:1376:5“ für Anime aus Kitsu-Katalogen.
 */
sealed interface EpisodeRef {
    data class Imdb(val id: String, val season: Int, val episode: Int) : EpisodeRef
    data class Kitsu(val id: Int, val episode: Int) : EpisodeRef

    companion object {
        fun parse(videoId: String): EpisodeRef? {
            val parts = videoId.split(":")
            if (parts.size != 3) return null
            val second = parts[1].toIntOrNull() ?: return null
            val third = parts[2].toIntOrNull() ?: return null
            return if (parts[0].startsWith("tt")) Imdb(parts[0], second, third)
            else if (parts[0] == "kitsu") Kitsu(second, third) else null
        }
    }
}

/**
 * Holt Zeitmarken für Rückblick, Intro und Abspann aus offenen Datenbanken.
 *
 * - IntroDB (introdb.app) und TheIntroDB (theintrodb.org) kennen Serien über die IMDb-Nummer.
 *   Beide werden gefragt, IntroDB hat Vorrang, TheIntroDB füllt Lücken.
 * - AniSkip kennt Anime über die MyAnimeList-Nummer. Die kommt aus der Zuordnung von arm.haglund.dev.
 *
 * Ohne Antwort bleibt die Liste leer, die Wiedergabe läuft normal.
 */
class SegmentService(private val http: HttpTransport) {
    suspend fun segments(videoId: String): MediaSegments = when (val ref = EpisodeRef.parse(videoId)) {
        null -> MediaSegments()
        is EpisodeRef.Imdb -> coroutineScope {
            val query = listOf("imdb_id" to ref.id, "season" to ref.season.toString(), "episode" to ref.episode.toString())
            val first = async { ask("https://api.introdb.app/segments", query, ::parseIntroDb) }
            val second = async { ask("https://api.theintrodb.org/v2/media", query, ::parseTheIntroDb) }
            MediaSegments.merged(listOf(first.await(), second.await()))
        }
        is EpisodeRef.Kitsu -> {
            val mapping = withQuery("https://arm.haglund.dev/api/v2/ids", listOf("source" to "kitsu", "id" to ref.id.toString()))
            val mal = attempt { parseObject(http.getText(mapping)) }?.int("myanimelist")
            if (mal == null) MediaSegments() else ask(
                "https://api.aniskip.com/v2/skip-times/$mal/${ref.episode}",
                listOf("types" to "op", "types" to "ed", "types" to "recap", "types" to "mixed-op", "types" to "mixed-ed", "episodeLength" to "0"),
                ::parseAniSkip,
            )
        }
    }

    private suspend fun ask(url: String, query: List<Pair<String, String>>, read: (JsonObject) -> MediaSegments): MediaSegments =
        attempt { read(parseObject(http.getText(withQuery(url, query)))) } ?: MediaSegments()

    companion object {
        fun parseIntroDb(json: JsonObject): MediaSegments = MediaSegments(
            listOf("recap" to SegmentKind.RECAP, "intro" to SegmentKind.INTRO, "outro" to SegmentKind.CREDITS).mapNotNull { (key, kind) ->
                val part = json.obj(key) ?: return@mapNotNull null
                val start = part.double("start_sec") ?: part.double("start_ms")?.div(1000) ?: return@mapNotNull null
                MediaSegment(kind, start, part.double("end_sec") ?: part.double("end_ms")?.div(1000), SegmentSource.INTRO_DB)
            },
        )

        fun parseTheIntroDb(json: JsonObject): MediaSegments = MediaSegments(
            listOf(
                "recap" to SegmentKind.RECAP, "intro" to SegmentKind.INTRO, "credits" to SegmentKind.CREDITS, "preview" to SegmentKind.PREVIEW,
            ).flatMap { (key, kind) ->
                json.objects(key) { range ->
                    val start = range.double("start_ms")?.div(1000)
                    val end = range.double("end_ms")?.div(1000)
                    // Fehlt der Anfang, beginnt der Abschnitt mit der Folge.
                    if (start == null && end == null) null else MediaSegment(kind, start ?: 0.0, end, SegmentSource.THE_INTRO_DB)
                }
            },
        )

        fun parseAniSkip(json: JsonObject): MediaSegments = MediaSegments(
            json.objects("results") { result ->
                val kind = when (result.string("skipType")) {
                    "op", "mixed-op" -> SegmentKind.INTRO
                    "ed", "mixed-ed" -> SegmentKind.CREDITS
                    "recap" -> SegmentKind.RECAP
                    else -> null
                }
                val interval = result.obj("interval")
                val start = interval?.double("startTime")
                if (kind == null || start == null) null else MediaSegment(kind, start, interval.double("endTime"), SegmentSource.ANI_SKIP)
            },
        )
    }
}
