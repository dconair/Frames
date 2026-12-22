package app.frames.core

import kotlinx.serialization.json.JsonObject
import kotlin.math.cbrt
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Bilder zu einem Titel: Logo (Schriftzug mit transparentem Grund), breites Hintergrundbild, Poster.
 *
 * Grundlage sind die Angaben der Addons. Fehlen sie, springt Metahub ein, das Bildarchiv hinter Cinemeta,
 * das Logos und Hintergründe aus TMDB und fanart.tv nach IMDb-Nummer ausliefert, ohne Schlüssel.
 * Mit einem eigenen TMDB-Schlüssel holt Frames zusätzlich deutsche Logos und Hintergründe ohne Text.
 */
data class Artwork(
    val logo: String? = null,
    val background: String? = null,
    val poster: String? = null,
    /** Breites Bild für Kacheln. Meist ein Szenenbild, sonst der Hintergrund. */
    val landscape: String? = null,
) {
    companion object {
        /** Was ohne Netzanfrage bekannt ist: Angaben des Addons, sonst Metahub über die IMDb-Nummer. */
        fun basic(id: String, logo: String? = null, background: String? = null, poster: String? = null): Artwork {
            val imdb = imdbId(id)
            return Artwork(
                logo = logo ?: imdb?.let { Metahub.url("logo", "medium", it) },
                background = background ?: imdb?.let { Metahub.url("background", "large", it) },
                poster = poster ?: imdb?.let { Metahub.url("poster", "medium", it) },
                landscape = background ?: imdb?.let { Metahub.url("background", "medium", it) },
            )
        }

        /** `tt0903747` aus `tt0903747`, `tt0903747:1:2` oder nichts bei anderen ids. */
        fun imdbId(id: String): String? = id.substringBefore(':').takeIf { head ->
            head.startsWith("tt") && head.length > 3 && head.drop(2).all { it in '0'..'9' }
        }
    }
}

/** Bildadressen von Metahub. Liefert für unbekannte Titel einen Fehler, den die Oberfläche als „kein Bild“ nimmt. */
object Metahub {
    fun url(kind: String, size: String, imdbId: String): String = "https://images.metahub.space/$kind/$size/$imdbId/img"
}

/**
 * Bilder eines Titels als Listen: die erste Adresse, die lädt, gewinnt. So fällt ein fehlendes Logo vom Server
 * auf das von Metahub zurück, ohne dass eine leere Fläche stehen bleibt.
 */
data class ArtworkChoices(
    val logos: List<String> = emptyList(),
    val backgrounds: List<String> = emptyList(),
    val landscapes: List<String> = emptyList(),
    val posters: List<String> = emptyList(),
) {
    /** Bessere Bilder (TMDB, Jellyfin) kommen nach vorn, die bisherigen bleiben als Rückfall dahinter. */
    fun preferring(artwork: Artwork) = ArtworkChoices(
        logos = (listOfNotNull(artwork.logo) + logos).distinct(),
        backgrounds = (listOfNotNull(artwork.background) + backgrounds).distinct(),
        landscapes = (listOfNotNull(artwork.landscape) + landscapes).distinct(),
        posters = (listOfNotNull(artwork.poster) + posters).distinct(),
    )

    companion object {
        fun of(meta: Meta) = of(meta.id, meta.logo, meta.background, meta.poster)
        fun of(item: LibraryItem) = of(item.id, null, null, item.poster)

        fun of(id: String, logo: String?, background: String?, poster: String?): ArtworkChoices {
            val metahub = Artwork.basic(id)
            return ArtworkChoices(
                logos = listOfNotNull(logo, metahub.logo).distinct(),
                backgrounds = listOfNotNull(background, metahub.background).distinct(),
                landscapes = listOfNotNull(background, metahub.landscape, metahub.background).distinct(),
                posters = listOfNotNull(poster, metahub.poster).distinct(),
            )
        }
    }
}

/** Gemeinsame Anfragen an TMDB. Nimmt einen API-Key v3 (32 Zeichen) oder einen Lesetoken v4 (langes JWT). */
internal class TmdbRequests(key: String, private val http: HttpTransport) {
    private val key = key.trim()
    val isBearer: Boolean get() = key.length > 40

    suspend fun get(path: String, query: List<Pair<String, String>> = emptyList()): JsonObject {
        val headers = mutableMapOf("Accept" to "application/json")
        if (isBearer) headers["Authorization"] = "Bearer $key"
        val items = if (isBearer) query else query + ("api_key" to key)
        val response = http.send(HttpRequest(withQuery("https://api.themoviedb.org/3/$path", items), headers = headers, timeoutSeconds = 12))
        if (!response.isSuccess) throw FramesError.Http(response.status)
        return parseObject(response.text)
    }
}

/**
 * Optionaler Abgleich mit TMDB, wie Jellyfin ihn macht: Logo in der eigenen Sprache, Hintergrund ohne Schrift.
 * Braucht einen kostenlosen Schlüssel von themoviedb.org.
 */
class TmdbArtwork(key: String, http: HttpTransport, private val language: String = "de") {
    private val requests = TmdbRequests(key, http)

    /** Bilder zu einer IMDb-Nummer. `null`, wenn TMDB den Titel nicht kennt. */
    suspend fun artwork(imdbId: String, series: Boolean): Artwork? {
        val found = requests.get("find/$imdbId", listOf("external_source" to "imdb_id"))
        val id = found.objects(if (series) "tv_results" else "movie_results") { it.int("id") }.firstOrNull() ?: return null
        val images = requests.get(
            "${if (series) "tv" else "movie"}/$id/images", listOf("include_image_language" to "$language,en,null"),
        )
        return pick(images, language)
    }

    companion object {
        const val IMAGE_BASE = "https://image.tmdb.org/t/p/"

        /**
         * Logo: eigene Sprache vor Englisch vor ohne Sprache, je Gruppe das beliebteste.
         * Hintergrund: ohne Text (Sprache `null`) vor allem anderen.
         */
        fun pick(images: JsonObject, language: String): Artwork {
            fun best(kind: String, order: List<String?>, accept: (String) -> Boolean = { true }): String? {
                val list = images.objects(kind) { it }.filter { entry -> entry.string("file_path")?.let(accept) == true }
                fun score(entry: JsonObject) = (entry.double("vote_average") ?: 0.0) * 10 + (entry.double("vote_count") ?: 0.0)
                for (wanted in order) {
                    list.filter { it.string("iso_639_1") == wanted }.maxByOrNull(::score)?.let { return it.string("file_path") }
                }
                return list.maxByOrNull(::score)?.string("file_path")
            }
            // SVG-Logos kann die Oberfläche nicht zeichnen.
            val logo = best("logos", listOf(language, "en", null)) { !it.endsWith(".svg") }
            val backdrop = best("backdrops", listOf(null, language, "en"))
            val poster = best("posters", listOf(language, "en", null))
            return Artwork(
                logo = logo?.let { IMAGE_BASE + "w780" + it },
                background = backdrop?.let { IMAGE_BASE + "original" + it },
                poster = poster?.let { IMAGE_BASE + "w500" + it },
                landscape = backdrop?.let { IMAGE_BASE + "w1280" + it },
            )
        }
    }
}

// MARK: Lesbarkeit der Logos

/**
 * Wie ein Titel-Logo gezeichnet wird: Richtung (dunkle oder helle Hilfe), Schatten, Kontur, Schleier, Platte.
 * Alle Stärken liegen zwischen 0 und 1.
 */
data class LogoTreatment(
    /** Dunkle Hilfen für helle Logos, helle für dunkle. */
    val darkAid: Boolean = true,
    val shadow: Double = 0.55,
    val outline: Double = 0.0,
    val scrim: Double = 0.0,
    /** Deckkraft der unscharfen Platte. 0 heißt keine Platte. */
    val plate: Double = 0.0,
    /** Das Logo wird hell eingefärbt, weil es selbst fast schwarz ist. */
    val tint: Boolean = false,
) {
    companion object {
        /** Feste Varianten. „Auto“ ohne Messung fällt auf den Schatten zurück. */
        fun preset(style: LogoStyle, strength: LogoStrength): LogoTreatment {
            val s = strength.factor
            return when (style) {
                LogoStyle.SHADOW, LogoStyle.AUTOMATIC -> LogoTreatment()
                LogoStyle.OUTLINE -> LogoTreatment(shadow = 0.5, outline = 0.35 + 0.6 * s)
                LogoStyle.SCRIM -> LogoTreatment(scrim = 0.2 + 0.55 * s)
                LogoStyle.GLASS -> LogoTreatment(shadow = 0.25, plate = 0.2 + 0.5 * s)
            }
        }
    }
}

/** Messwerte hinter und im Logo. Helligkeiten als relative Luminanz (0…1), Unruhe als Streuung von L* (0…100). */
data class LogoMeasurement(val logoLuminance: Double, val backgroundLuminance: Double, val busyness: Double) {
    /**
     * Die Wahl von „Auto“: je weniger Kontrast und je unruhiger der Grund, desto mehr Hilfe.
     * Helle Logos (L* ab 45) bekommen dunkle Hilfen, dunkle helle. Fast schwarze Logos auf dunklem
     * Grund werden auf Wunsch hell eingefärbt, dann wirken die dunklen Hilfen.
     */
    fun automatic(strength: LogoStrength, tintDark: Boolean): LogoTreatment {
        var logo = logoLuminance
        val tint = tintDark && logo < 0.06 && contrast(logo, backgroundLuminance) < 3.2
        if (tint) logo = 0.88
        val darkAid = tint || lightness(logo) >= 45
        val need = ((4.5 - contrast(logo, backgroundLuminance)) / 3.5).coerceIn(0.0, 1.0)
        val noise = ((busyness - 8) / 16).coerceIn(0.0, 1.0)
        val amount = min(1.0, max(need, noise * 0.8) * (0.4 + strength.factor))
        val scrim = if (amount < 0.12) 0.0 else if (darkAid) 0.15 + 0.5 * amount else 0.12 + 0.4 * amount
        val outline = if (need > 0.35 || noise > 0.25) 0.3 + 0.55 * amount else 0.0
        return LogoTreatment(darkAid, if (darkAid) 0.55 else 0.35, outline, scrim, tint = tint)
    }

    companion object {
        /** Kontrastverhältnis nach WCAG. */
        fun contrast(a: Double, b: Double): Double = (max(a, b) + 0.05) / (min(a, b) + 0.05)

        /** L* (0…100) aus relativer Luminanz. */
        fun lightness(y: Double): Double = if (y > 0.008856) 116 * cbrt(y) - 16 else 903.3 * y

        /** Relative Luminanz aus sRGB-Werten 0…1. */
        fun luminance(red: Double, green: Double, blue: Double): Double {
            fun linear(c: Double) = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
            return 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue)
        }
    }
}
