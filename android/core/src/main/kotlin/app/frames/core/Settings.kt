package app.frames.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale
import kotlin.math.floor

/** Reihenfolge der Quellenliste. */
enum class StreamSort(val raw: String, val label: String) {
    RECOMMENDED("recommended", "BESTE ZUERST"), BITRATE("bitrate", "BITRATE"), SMALLEST("smallest", "KLEINSTE"),
    AUDIO("audio", "TON"), RELEASE("release", "FASSUNG")
}

/**
 * Auswahl in der Quellenliste. Innerhalb einer Gruppe genügt ein Treffer, zwischen den Gruppen müssen alle passen.
 * Eine leere Gruppe schränkt nicht ein.
 */
data class StreamFilter(
    val resolutions: Set<StreamInfo.Resolution> = emptySet(),
    val pictures: Set<Picture> = emptySet(),
    val sounds: Set<Sound> = emptySet(),
    val services: Set<StreamInfo.Service> = emptySet(),
    val releases: Set<StreamInfo.Release> = emptySet(),
    val languages: Set<String> = emptySet(),
) {
    enum class Picture(val raw: String, val label: String) {
        DOLBY_VISION("dolbyVision", "DOLBY VISION"), HDR("hdr", "HDR"), SDR("sdr", "SDR")
    }

    enum class Sound(val raw: String, val label: String) {
        ATMOS("atmos", "ATMOS"), LOSSLESS("lossless", "TRUEHD · DTS-HD"), SURROUND("surround", "DD · DTS"), STEREO("stereo", "AAC")
    }

    val activeCount: Int
        get() = resolutions.size + pictures.size + sounds.size + services.size + releases.size + languages.size
    val isEmpty: Boolean get() = activeCount == 0

    fun matches(info: StreamInfo): Boolean =
        (resolutions.isEmpty() || info.resolution in resolutions) &&
            (pictures.isEmpty() || pictureOf(info) in pictures) &&
            (sounds.isEmpty() || soundOf(info) in sounds) &&
            (services.isEmpty() || info.service in services) &&
            (releases.isEmpty() || info.release in releases) &&
            (languages.isEmpty() || languages.any { it in info.languages })

    fun apply(streams: List<SourcedStream>): List<SourcedStream> = if (isEmpty) streams else streams.filter { matches(it.info) }

    fun toJson(): JsonObject = buildJsonObject {
        put("resolutions", JsonArray(resolutions.map { JsonPrimitive(it.lines) }))
        put("pictures", JsonArray(pictures.map { JsonPrimitive(it.raw) }))
        put("sounds", JsonArray(sounds.map { JsonPrimitive(it.raw) }))
        put("services", JsonArray(services.map { JsonPrimitive(it.raw) }))
        put("releases", JsonArray(releases.map { JsonPrimitive(it.rank) }))
        put("languages", JsonArray(languages.map { JsonPrimitive(it) }))
    }

    companion object {
        /** Unbekannte Werte aus einer neueren Version fallen weg, statt die gespeicherte Auswahl zu verwerfen. */
        fun from(json: JsonObject): StreamFilter = StreamFilter(
            resolutions = json.list("resolutions") { e -> StreamInfo.Resolution.entries.firstOrNull { it.lines.toString() == e.asText } }.toSet(),
            pictures = json.list("pictures") { e -> Picture.entries.firstOrNull { it.raw == e.asText } }.toSet(),
            sounds = json.list("sounds") { e -> Sound.entries.firstOrNull { it.raw == e.asText } }.toSet(),
            services = json.list("services") { e -> StreamInfo.Service.entries.firstOrNull { it.raw == e.asText } }.toSet(),
            releases = json.list("releases") { e -> StreamInfo.Release.entries.firstOrNull { it.rank.toString() == e.asText } }.toSet(),
            languages = json.strings("languages").toSet(),
        )

        /** Ohne Angabe im Namen gilt ein Stream als SDR. */
        fun pictureOf(info: StreamInfo): Picture = when (info.dynamicRange) {
            StreamInfo.DynamicRange.DOLBY_VISION -> Picture.DOLBY_VISION
            StreamInfo.DynamicRange.HDR10, StreamInfo.DynamicRange.HDR10_PLUS -> Picture.HDR
            null -> Picture.SDR
        }

        fun soundOf(info: StreamInfo): Sound? = when (info.audio) {
            StreamInfo.Audio.ATMOS -> Sound.ATMOS
            StreamInfo.Audio.TRUE_HD, StreamInfo.Audio.DTS_HD -> Sound.LOSSLESS
            StreamInfo.Audio.DOLBY_DIGITAL, StreamInfo.Audio.DOLBY_DIGITAL_PLUS, StreamInfo.Audio.DTS -> Sound.SURROUND
            StreamInfo.Audio.AAC -> Sound.STEREO
            null -> null
        }

        fun languageLabel(code: String): String = when (code) {
            "de" -> "DEUTSCH"
            "en" -> "ENGLISCH"
            "multi" -> "MULTI"
            else -> code.uppercase()
        }
    }
}

/** Was in einer Quellenliste überhaupt vorkommt. Daraus entstehen die Filter, damit keiner ins Leere führt. */
class StreamFacets(streams: List<SourcedStream>, selected: StreamFilter = StreamFilter()) {
    // Die Werte der Liste, dazu die schon gewählten: eine Auswahl von einem anderen Titel muss sich abwählen lassen.
    private val infos = streams.map { it.info }
    val resolutions = (infos.mapNotNull { it.resolution } + selected.resolutions).distinct().sortedDescending()
    val pictures = (infos.map(StreamFilter::pictureOf) + selected.pictures).distinct().sorted()
    val sounds = (infos.mapNotNull(StreamFilter::soundOf) + selected.sounds).distinct().sorted()
    val services = (infos.mapNotNull { it.service } + selected.services).distinct().sorted()
    val releases = (infos.mapNotNull { it.release } + selected.releases).distinct().sortedDescending()
    val languages = (infos.flatMap { it.languages } + selected.languages).toSet().let { found -> listOf("de", "en", "multi").filter { it in found } }
}

/**
 * Wie Frames mit Intro oder Rückblick umgeht. „Automatisch“ zeigt die Taste mit einem Verlauf, der sich
 * bis zum Sprung füllt. Man kann früher springen oder „Ansehen“ wählen und bleibt dann im Abschnitt.
 */
enum class IntroSkipMode(val raw: String, val label: String) {
    SHOW_BUTTON("showButton", "NUR TASTE"), AUTOMATIC("automatic", "AUTOMATISCH"), OFF("off", "AUS")
}

/** Wie Titel-Logos auf Hintergrundbildern lesbar bleiben. */
enum class LogoStyle(val raw: String, val label: String) {
    /** Weicher Schatten. */
    SHADOW("shadow", "SCHATTEN"),

    /** Feine Kante um jede Linie, dazu Schatten. */
    OUTLINE("outline", "KONTUR"),

    /** Weich auslaufende Abdunklung hinter dem Logo. */
    SCRIM("scrim", "SCHLEIER"),

    /** Unscharfe dunkle Platte hinter dem Logo. */
    GLASS("glass", "GLAS"),

    /** Misst Hintergrund und Logofarbe und wählt Richtung und Stärke selbst. */
    AUTOMATIC("automatic", "AUTO"),
}

enum class LogoStrength(val raw: Int, val label: String) {
    LIGHT(1, "LEICHT"), MEDIUM(2, "MITTEL"), STRONG(3, "STARK");

    /** 0,3 · 0,6 · 0,9: so stark greifen Kontur, Schleier und Platte. */
    val factor: Double get() = raw * 0.3
}

/** Was beim Pausieren erscheint. */
enum class PauseDiscStyle(val raw: String, val label: String) {
    OFF("off", "AUS"),

    /** Oben rechts eine Hülle, aus der die Disc gleitet. */
    SLEEVE("sleeve", "HÜLLE"),

    /** Nach ein paar Sekunden ohne Eingabe: dunkles Bild, große Hülle und Disc, Position und Ende-Uhrzeit. */
    SCREENSAVER("screensaver", "RUHEBILD"),

    /** Die Disc in der Mitte ist zugleich die Weiter-Taste. */
    CENTER("center", "MITTE"),
}

/** Was auf der Disc zu sehen ist. */
enum class DiscPrint(val raw: String, val label: String) {
    COVER("cover", "COVER"), DATA("data", "DATENSEITE"), SCAN("scan", "ECHTE DISC")
}

/** Sekunden pro Umdrehung. */
enum class DiscSpeed(val seconds: Int, val label: String) { SLOW(12, "LANGSAM"), MEDIUM(6, "MITTEL"), FAST(3, "SCHNELL") }

/** Farbe der Hülle. „Nach Quelle“: schwarz bei 4K wie eine UHD-Blu-ray, sonst blau. */
enum class DiscCaseColor(val raw: String, val label: String) {
    SOURCE("source", "NACH QUELLE"), BLACK("black", "SCHWARZ"), BLUE("blue", "BLAU")
}

/** Alles, was unter Einstellungen › Wiedergabe steht. */
data class PlaybackSettings(
    /** Sprungweite der Skip-Tasten in Sekunden, vor und zurück getrennt. */
    val skipForward: Int = 10,
    val skipBackward: Int = 10,
    val scrubPreview: Boolean = true,
    /** Intro und Rückblick getrennt: wer den Rückblick sehen will, das Intro aber nicht, stellt es so ein. */
    val introSkip: IntroSkipMode = IntroSkipMode.AUTOMATIC,
    val recapSkip: IntroSkipMode = IntroSkipMode.AUTOMATIC,
    /** Wartezeit in Sekunden, bis automatisch übersprungen wird. So lange füllt sich die Taste. */
    val autoSkipDelay: Int = 5,
    val autoplayNextEpisode: Boolean = true,
    val maxResolution: StreamInfo.Resolution = StreamInfo.Resolution.UHD,
    val preferDolbyVision: Boolean = true,
    val audioLanguage: String = "de",
    val subtitleLanguage: String? = null,
    /** Sortierung und Filter der Quellenliste. Sie gelten weiter, bis man sie ändert. */
    val streamSort: StreamSort = StreamSort.RECOMMENDED,
    val streamFilter: StreamFilter = StreamFilter(),
    /** Titel-Logos auf Detailseite und Home-Bühne. */
    val logoStyle: LogoStyle = LogoStyle.AUTOMATIC,
    val logoStrength: LogoStrength = LogoStrength.MEDIUM,
    /** Fast schwarze Logos auf dunklem Grund hell einfärben (nur bei „Auto“). */
    val logoTintDark: Boolean = true,
    /** Disc beim Pausieren. */
    val pauseDisc: PauseDiscStyle = PauseDiscStyle.SCREENSAVER,
    val discPrint: DiscPrint = DiscPrint.COVER,
    val discSpeed: DiscSpeed = DiscSpeed.MEDIUM,
    val discCaseColor: DiscCaseColor = DiscCaseColor.SOURCE,
    /** Wartezeit in Sekunden, bis das Ruhebild erscheint. */
    val screensaverDelay: Int = 5,
    /** Freigabe, Studio und Abspann aus Wikidata ergänzen. Frei, ohne Schlüssel. */
    val discWikidata: Boolean = true,
) {
    /** Was für diesen Abschnitt gilt. Abspann und Vorschau regelt die Karte „Nächste Folge“. */
    fun skipMode(kind: SegmentKind): IntroSkipMode = when (kind) {
        SegmentKind.INTRO -> introSkip
        SegmentKind.RECAP -> recapSkip
        SegmentKind.CREDITS, SegmentKind.PREVIEW -> IntroSkipMode.OFF
    }

    /** Zielposition nach einem Druck auf eine Skip-Taste, begrenzt auf Anfang und Ende. */
    fun seekTarget(position: Double, duration: Double?, forward: Boolean): Double {
        val target = if (forward) position + skipForward else position - skipBackward
        return minOf(maxOf(0.0, target), duration?.let { maxOf(0.0, it) } ?: Double.MAX_VALUE)
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("skipForward", skipForward)
        put("skipBackward", skipBackward)
        put("scrubPreview", scrubPreview)
        put("introSkip", introSkip.raw)
        put("recapSkip", recapSkip.raw)
        put("autoSkipDelay", autoSkipDelay)
        put("autoplayNextEpisode", autoplayNextEpisode)
        put("maxResolution", maxResolution.lines)
        put("preferDolbyVision", preferDolbyVision)
        put("audioLanguage", audioLanguage)
        subtitleLanguage?.let { put("subtitleLanguage", it) }
        put("streamSort", streamSort.raw)
        put("streamFilter", streamFilter.toJson())
        put("logoStyle", logoStyle.raw)
        put("logoStrength", logoStrength.raw)
        put("logoTintDark", logoTintDark)
        put("pauseDisc", pauseDisc.raw)
        put("discPrint", discPrint.raw)
        put("discSpeed", discSpeed.seconds)
        put("discCaseColor", discCaseColor.raw)
        put("screensaverDelay", screensaverDelay)
        put("discWikidata", discWikidata)
    }

    companion object {
        val skipOptions = listOf(5, 10, 20)
        val autoSkipOptions = listOf(3, 5, 8, 12)
        val screensaverOptions = listOf(3, 5, 10, 20)

        /** Fehlende Felder aus älteren Versionen bekommen ihre Vorgabe, statt die gespeicherten Einstellungen zu verwerfen. */
        fun from(json: JsonObject): PlaybackSettings {
            val d = PlaybackSettings()
            fun mode(key: String) = json.string(key)?.let { raw -> IntroSkipMode.entries.firstOrNull { it.raw == raw } }
            fun number(key: String, allowed: List<Int>, fallback: Int) = json.int(key)?.takeIf { it in allowed } ?: fallback
            return PlaybackSettings(
                skipForward = number("skipForward", skipOptions, d.skipForward),
                skipBackward = number("skipBackward", skipOptions, d.skipBackward),
                scrubPreview = json.bool("scrubPreview") ?: d.scrubPreview,
                introSkip = mode("introSkip") ?: d.introSkip,
                // Ältere Versionen kannten nur eine Einstellung für beides.
                recapSkip = mode("recapSkip") ?: mode("introSkip") ?: d.recapSkip,
                autoSkipDelay = number("autoSkipDelay", autoSkipOptions, d.autoSkipDelay),
                autoplayNextEpisode = json.bool("autoplayNextEpisode") ?: d.autoplayNextEpisode,
                maxResolution = StreamInfo.Resolution.entries.firstOrNull { it.lines == json.int("maxResolution") } ?: d.maxResolution,
                preferDolbyVision = json.bool("preferDolbyVision") ?: d.preferDolbyVision,
                audioLanguage = json.string("audioLanguage") ?: d.audioLanguage,
                subtitleLanguage = json.string("subtitleLanguage"),
                streamSort = StreamSort.entries.firstOrNull { it.raw == json.string("streamSort") } ?: d.streamSort,
                streamFilter = json.obj("streamFilter")?.let(StreamFilter::from) ?: d.streamFilter,
                logoStyle = LogoStyle.entries.firstOrNull { it.raw == json.string("logoStyle") } ?: d.logoStyle,
                logoStrength = LogoStrength.entries.firstOrNull { it.raw == json.int("logoStrength") } ?: d.logoStrength,
                logoTintDark = json.bool("logoTintDark") ?: d.logoTintDark,
                pauseDisc = PauseDiscStyle.entries.firstOrNull { it.raw == json.string("pauseDisc") } ?: d.pauseDisc,
                discPrint = DiscPrint.entries.firstOrNull { it.raw == json.string("discPrint") } ?: d.discPrint,
                discSpeed = DiscSpeed.entries.firstOrNull { it.seconds == json.int("discSpeed") } ?: d.discSpeed,
                discCaseColor = DiscCaseColor.entries.firstOrNull { it.raw == json.string("discCaseColor") } ?: d.discCaseColor,
                screensaverDelay = number("screensaverDelay", screensaverOptions, d.screensaverDelay),
                discWikidata = json.bool("discWikidata") ?: d.discWikidata,
            )
        }
    }
}

/** Zeitanzeige im Player: „11:42“ oder „1:07:03“. */
fun formatPlaybackTime(seconds: Double): String {
    if (!seconds.isFinite() || seconds < 0) return "0:00"
    val total = floor(seconds).toLong()
    val hours = total / 3600
    val minutes = total % 3600 / 60
    val rest = total % 60
    return if (hours > 0) String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, rest)
    else String.format(Locale.ROOT, "%d:%02d", minutes, rest)
}
