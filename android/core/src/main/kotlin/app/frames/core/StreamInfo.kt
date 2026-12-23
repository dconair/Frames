package app.frames.core

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Technische Angaben zu einem Stream, gelesen aus Name, Beschreibung und Dateiname.
 * Daraus entstehen die farbigen Badges: Auflösung, Bild, Ton.
 */
data class StreamInfo(
    val resolution: Resolution? = null,
    val dynamicRange: DynamicRange? = null,
    val audio: Audio? = null,
    val channels: String? = null,
    val codec: Codec? = null,
    val sizeBytes: Long? = null,
    /** Bei Debrid-Addons: liegt die Datei schon beim Dienst und startet sofort? */
    val isCached: Boolean? = null,
    val service: Service? = null,
    val release: Release? = null,
    /** Sprachen der Tonspuren als Kürzel (`de`, `en`), dazu `multi` für Fassungen mit mehreren Sprachen. */
    val languages: Set<String> = emptySet(),
) {
    enum class Resolution(val lines: Int) {
        SD(480), HD(720), FULL_HD(1080), UHD(2160);

        val label: String get() = "${lines}p"
    }

    enum class DynamicRange(val rank: Int, val label: String) {
        HDR10(1, "HDR10"), HDR10_PLUS(2, "HDR10+"), DOLBY_VISION(3, "DOLBY VISION")
    }

    enum class Audio(val rank: Int, val label: String) {
        AAC(1, "AAC"), DOLBY_DIGITAL(2, "DD"), DTS(3, "DTS"), DOLBY_DIGITAL_PLUS(4, "DD+"),
        DTS_HD(5, "DTS-HD"), TRUE_HD(6, "TRUEHD"), ATMOS(7, "ATMOS")
    }

    enum class Codec(val label: String) { H264("H.264"), HEVC("HEVC"), AV1("AV1") }

    /** Der Dienst, der die Datei ausliefert: ein Debrid-Dienst oder Webtor. `raw` steht in gespeicherten Einstellungen. */
    enum class Service(val raw: String, val label: String, val displayName: String) {
        REAL_DEBRID("realDebrid", "RD", "Real-Debrid"), ALL_DEBRID("allDebrid", "AD", "AllDebrid"),
        PREMIUMIZE("premiumize", "PM", "Premiumize"), DEBRID_LINK("debridLink", "DL", "Debrid-Link"),
        TOR_BOX("torBox", "TB", "TorBox"), OFFCLOUD("offcloud", "OC", "Offcloud"),
        EASY_DEBRID("easyDebrid", "ED", "EasyDebrid"), WEBTOR("webtor", "WEBTOR", "Webtor"),
        JELLYFIN("jellyfin", "JF", "Jellyfin")
    }

    /** Woher die Fassung stammt. Die Reihenfolge ist die der Güte. */
    enum class Release(val rank: Int, val label: String) {
        CAM(1, "CAM"), TV(2, "HDTV"), WEB(3, "WEB"), BLU_RAY(4, "BLURAY"), REMUX(5, "REMUX")
    }

    /** Größe als kurzer Text, etwa „58,2 GB“. */
    val sizeLabel: String?
        get() {
            val bytes = sizeBytes?.takeIf { it > 0 } ?: return null
            val gigabytes = bytes / 1_073_741_824.0
            return if (gigabytes >= 1) String.format(Locale.GERMANY, "%.1f GB", gigabytes)
            else String.format(Locale.GERMANY, "%.0f MB", bytes / 1_048_576.0)
        }

    /** Mittlere Bitrate in Mbit/s, aus Dateigröße und Laufzeit geschätzt. */
    fun bitrate(runtimeMinutes: Int?): Double? {
        val bytes = sizeBytes?.takeIf { it > 0 } ?: return null
        val minutes = runtimeMinutes?.takeIf { it > 0 } ?: return null
        return bytes * 8.0 / (minutes * 60) / 1_000_000
    }

    /** Bitrate als kurzer Text, etwa „41,5 MBIT/S“. */
    fun bitrateLabel(runtimeMinutes: Int?): String? = bitrate(runtimeMinutes)?.let {
        String.format(Locale.GERMANY, if (it >= 10) "%.0f MBIT/S" else "%.1f MBIT/S", it)
    }

    val audioLabel: String? get() = if (audio == null) channels else listOfNotNull(audio.label, channels).joinToString(" ")

    companion object {
        fun of(stream: Stream): StreamInfo {
            val text = listOfNotNull(stream.name, stream.title, stream.filename).joinToString("\n")
            val info = parse(text)
            return info.copy(
                sizeBytes = stream.videoSize?.takeIf { it > 0 } ?: info.sizeBytes,
                service = service(stream.name, text, stream.url),
            )
        }

        fun parse(text: String): StreamInfo {
            fun has(pattern: String) = Patterns.matches(pattern, text)

            val languages = mutableSetOf<String>()
            if ("🇩🇪" in text || has("\\b(german|deutsch|ger)\\b")) languages += "de"
            if ("🇬🇧" in text || "🇺🇸" in text || has("\\b(english|eng)\\b")) languages += "en"
            // „German.DL“ heißt in Szene-Namen: deutsche und englische Tonspur.
            if (has("\\bgerman[ .]dl\\b")) languages += "en"
            if (has("\\b(multi|dual[ .\\-]?audio)\\b") || languages.size > 1) languages += "multi"

            return StreamInfo(
                resolution = when {
                    has("\\b(2160p|4k|uhd)\\b") -> Resolution.UHD
                    has("\\b1080[pi]\\b") -> Resolution.FULL_HD
                    has("\\b720p\\b") -> Resolution.HD
                    has("\\b(480p|576p|dvdrip)\\b") -> Resolution.SD
                    else -> null
                },
                dynamicRange = when {
                    has("\\b(dv|dovi|dolby[ .\\-]?vision)\\b") -> DynamicRange.DOLBY_VISION
                    has("\\bhdr10(\\+|plus)") -> DynamicRange.HDR10_PLUS
                    has("\\bhdr(10)?\\b") -> DynamicRange.HDR10
                    else -> null
                },
                audio = when {
                    has("\\batmos\\b") -> Audio.ATMOS
                    has("\\btrue[ \\-]?hd\\b") -> Audio.TRUE_HD
                    has("\\bdts[ .\\-]?(hd|ma|x)\\b") -> Audio.DTS_HD
                    has("(?<![a-z0-9])(ddp|dd\\+|e-?ac-?3)") -> Audio.DOLBY_DIGITAL_PLUS
                    has("\\bdts\\b") -> Audio.DTS
                    has("(?<![a-z0-9])(dd(?![a-z+])|ac-?3)") -> Audio.DOLBY_DIGITAL
                    has("\\baac") -> Audio.AAC
                    else -> null
                },
                channels = Patterns.find("(?<![0-9])(?<![0-9]\\.)([257])\\.([01])(?![0-9])(?!\\s?(?:gb|mb|gib|mib))", text)
                    ?.let { "${it.groupValues[1]}.${it.groupValues[2]}" },
                codec = when {
                    has("\\b(hevc|[hx][ .]?265)\\b") -> Codec.HEVC
                    has("\\bav1\\b") -> Codec.AV1
                    has("\\b([hx][ .]?264|avc)\\b") -> Codec.H264
                    else -> null
                },
                sizeBytes = Patterns.find("([0-9]+(?:[.,][0-9]+)?)\\s?(gb|gib|mb|mib)\\b", text)?.let { match ->
                    val unit = if (match.groupValues[2].lowercase().startsWith("g")) 1_073_741_824.0 else 1_048_576.0
                    match.groupValues[1].replace(',', '.').toDoubleOrNull()?.let { (it * unit).toLong() }
                },
                // Schreibweisen der verbreiteten Debrid-Addons: „[RD+]“ oder Blitz für vorhanden, „[RD download]“ oder Pfeil für nicht.
                // Webtor schreibt „[P2P]“, wenn die Datei erst aus dem Schwarm geholt werden muss.
                isCached = when {
                    has("\\[(rd|ad|pm|dl|tb|oc|ed)\\+\\]") || has("\\[jf\\]") || "⚡" in text -> true
                    has("\\[(rd|ad|pm|dl|tb|oc|ed) download\\]") || has("\\[p2p\\]") || "⬇" in text || "⏳" in text -> false
                    else -> null
                },
                service = service(null, text, null),
                release = when {
                    has("\\bremux\\b") -> Release.REMUX
                    has("\\b(blu[ \\-]?ray|bdrip|brrip|bd25|bd50)\\b") -> Release.BLU_RAY
                    has("\\bweb([ .\\-]?(dl|rip))?\\b") -> Release.WEB
                    has("\\b(hdtv|pdtv|dvb)\\b") -> Release.TV
                    has("\\b(cam(rip)?|hdcam|telesync|hdts|telecine)\\b") -> Release.CAM
                    else -> null
                },
                languages = languages,
            )
        }

        private val serviceTags = listOf(
            "rd" to Service.REAL_DEBRID, "ad" to Service.ALL_DEBRID, "pm" to Service.PREMIUMIZE, "dl" to Service.DEBRID_LINK,
            "tb" to Service.TOR_BOX, "oc" to Service.OFFCLOUD, "ed" to Service.EASY_DEBRID, "wt" to Service.WEBTOR,
            "jf" to Service.JELLYFIN,
        )

        private val serviceNames = listOf(
            "real[ \\-]?debrid" to Service.REAL_DEBRID, "all[ \\-]?debrid" to Service.ALL_DEBRID, "premiumize" to Service.PREMIUMIZE,
            "debrid[ \\-]?link" to Service.DEBRID_LINK, "torbox" to Service.TOR_BOX, "offcloud" to Service.OFFCLOUD,
            "easy[ \\-]?debrid" to Service.EASY_DEBRID, "webtor" to Service.WEBTOR,
        )

        /** Liest den Dienst aus den Schreibweisen der Addons: „[RD+]“, „[⚡WT]“, „RD ⚡“, ausgeschrieben oder aus der Adresse. */
        fun service(name: String?, text: String, url: String?): Service? {
            // In eckigen Klammern, mit Blitz, Plus oder „download“ davor oder dahinter.
            for ((tag, service) in serviceTags) {
                if (Patterns.matches("\\[[⚡⬇⏳ ]*$tag(\\+|⚡| download)?[ ⚡⬇⏳]*\\]", text)) return service
            }
            // Frei stehendes Kürzel in der Kopfzeile, etwa „Addon RD ⚡“. „DL“ bleibt außen vor, das steht auch in „WEB-DL“.
            name?.lineSequence()?.firstOrNull { it.isNotEmpty() }?.let { head ->
                for ((tag, service) in serviceTags) {
                    if (tag != "dl" && Patterns.matches("(?<![A-Za-z0-9.\\-])${tag.uppercase()}(?![A-Za-z0-9])", head, ignoreCase = false)) {
                        return service
                    }
                }
            }
            // Ausgeschrieben, aber nur in der Kopfzeile: in Dateinamen wäre es Zufall.
            if (name != null) serviceNames.firstOrNull { Patterns.matches(it.first, name) }?.let { return it.second }
            if (url != null) {
                val host = UrlParts.parse(url)?.host.orEmpty()
                if (host.endsWith("real-debrid.com")) return Service.REAL_DEBRID
                if (host.endsWith("torbox.app")) return Service.TOR_BOX
                if (host.endsWith("webtor.io") || Webtor.isResolveLink(url)) return Service.WEBTOR
            }
            return null
        }
    }
}

/** Ein Stream zusammen mit dem Addon, das ihn geliefert hat, und seinen technischen Angaben. */
data class SourcedStream(
    val stream: Stream,
    val addonName: String,
    val index: Int,
    val info: StreamInfo,
    /**
     * Ein Torrent, den Frames beim Abspielen selbst über Real-Debrid holt. Ob die Datei dort schon liegt,
     * zeigt sich erst dann, deshalb stehen solche Quellen hinter fertigen Debrid-Links.
     */
    val isTorrentViaDebrid: Boolean = false,
) {
    val id: String get() = "$addonName#$index"

    companion object {
        fun of(stream: Stream, addonName: String, index: Int, isWebtorAddon: Boolean = false): SourcedStream {
            var info = StreamInfo.of(stream)
            // Webtor nennt bei Streams, die es selbst ausliefert, nicht immer einen Dienst.
            if (isWebtorAddon && info.service == null) info = info.copy(service = StreamInfo.Service.WEBTOR)
            return SourcedStream(stream, addonName, index, info)
        }
    }
}

/** Merkmale der Quelle, die gerade läuft. Daran wird für die nächste Folge eine passende gesucht. */
data class StreamOrigin(
    val addonName: String, val bingeGroup: String?, val resolution: StreamInfo.Resolution?, val service: StreamInfo.Service?,
) {
    constructor(item: SourcedStream) : this(item.addonName, item.stream.bingeGroup, item.info.resolution, item.info.service)
}

object StreamRanker {
    /**
     * Sortiert abspielbare Streams so, dass der gewünschte zuerst steht.
     * Reihenfolge der Kriterien: sofort verfügbar, Auflösung bis zur Obergrenze, Bild, Ton, Größe.
     * Nicht abspielbare Quellen (Torrents ohne Debrid, externe Seiten) fallen heraus.
     *
     * Mit einer anderen Sortierung rückt deren Kriterium nach vorn. Was erst geladen werden muss, bleibt immer hinten.
     */
    fun ranked(
        streams: List<SourcedStream>, preferences: PlaybackSettings = PlaybackSettings(), sort: StreamSort = StreamSort.RECOMMENDED,
    ): List<SourcedStream> = streams
        .filter { it.stream.playableUrl != null }
        // Schlüssel einmal je Quelle berechnen statt bei jedem Vergleich.
        .map { it to key(it, preferences, sort) }
        .sortedWith { a, b -> compareKeys(b.second, a.second) }
        .map { it.first }

    private fun compareKeys(a: List<Long>, b: List<Long>): Int {
        for (index in 0 until minOf(a.size, b.size)) if (a[index] != b[index]) return a[index].compareTo(b[index])
        return 0
    }

    private fun key(item: SourcedStream, preferences: PlaybackSettings, sort: StreamSort): List<Long> {
        val base = score(item, preferences)
        val megabytes = (item.info.sizeBytes ?: 0) / 1_048_576
        val lead: List<Long> = when (sort) {
            StreamSort.RECOMMENDED -> emptyList()
            // Bei gleicher Laufzeit ist die größte Datei die mit der höchsten Bitrate.
            StreamSort.BITRATE -> listOf(megabytes)
            // Ohne Größenangabe ans Ende, sonst die kleinste zuerst.
            StreamSort.SMALLEST -> listOf(if (megabytes > 0) 1 else 0, -megabytes)
            StreamSort.AUDIO -> listOf(item.info.audio?.rank?.toLong() ?: 0, channelCount(item.info.channels))
            StreamSort.RELEASE -> listOf(item.info.release?.rank?.toLong() ?: 0)
        }
        return listOf(base[0]) + lead + base.drop(1)
    }

    private fun channelCount(channels: String?): Long = channels?.split(".")?.sumOf { it.toLongOrNull() ?: 0 } ?: 0

    private fun score(item: SourcedStream, preferences: PlaybackSettings): List<Long> {
        val info = item.info
        // Fertig bei einem Dienst vor „erst bei Real-Debrid nachsehen“ vor „muss erst geladen werden“.
        val cached = if (info.isCached == false) 0L else if (item.isTorrentViaDebrid) 1L else 2L
        // Über der Obergrenze liegende Auflösungen rutschen hinter alle passenden.
        val resolution = info.resolution?.let { if (it <= preferences.maxResolution) it.lines.toLong() else -it.lines.toLong() } ?: 0L
        val range = info.dynamicRange
            ?.takeIf { preferences.preferDolbyVision || it != StreamInfo.DynamicRange.DOLBY_VISION }?.rank?.toLong() ?: 0L
        // Bei Gleichstand bleibt die Reihenfolge des Addons erhalten.
        return listOf(
            cached, resolution, range, info.audio?.rank?.toLong() ?: 0L, (info.sizeBytes ?: 0) / 1_048_576, -item.index.toLong(),
        )
    }

    /**
     * Die Quelle für die nächste Folge, ohne dass man wählen muss.
     *
     * Zuerst dieselbe `bingeGroup` wie bisher: so kennzeichnen Addons Dateien aus derselben Reihe.
     * Danach dasselbe Addon mit derselben Auflösung und demselben Dienst, dann dasselbe Addon,
     * sonst die beste Quelle nach den eigenen Einstellungen und Filtern.
     */
    fun continuation(
        streams: List<SourcedStream>, origin: StreamOrigin?, preferences: PlaybackSettings = PlaybackSettings(),
    ): SourcedStream? {
        val ranked = ranked(streams, preferences)
        if (ranked.isEmpty()) return null
        val preferred = preferences.streamFilter.apply(ranked).firstOrNull() ?: ranked.first()
        if (origin == null) return preferred
        origin.bingeGroup?.let { group -> ranked.firstOrNull { it.stream.bingeGroup == group }?.let { return it } }
        val sameAddon = ranked.filter { it.addonName == origin.addonName }
        return sameAddon.firstOrNull { it.info.resolution == origin.resolution && it.info.service == origin.service }
            ?: sameAddon.firstOrNull { it.info.resolution == origin.resolution }
            ?: sameAddon.firstOrNull()
            ?: preferred
    }
}

/**
 * Übersetzte Suchmuster, einmal je Muster statt bei jedem Aufruf. Bei Addons mit mehreren hundert Quellen
 * kostet das Übersetzen sonst den größten Teil der Zeit, bis die Liste erscheint.
 */
internal object Patterns {
    private val cache = ConcurrentHashMap<String, Regex>()

    private fun regex(pattern: String, ignoreCase: Boolean): Regex = cache.getOrPut((if (ignoreCase) "i:" else "s:") + pattern) {
        if (ignoreCase) Regex(pattern, RegexOption.IGNORE_CASE) else Regex(pattern)
    }

    fun find(pattern: String, text: String, ignoreCase: Boolean = true): MatchResult? = regex(pattern, ignoreCase).find(text)

    fun matches(pattern: String, text: String, ignoreCase: Boolean = true): Boolean = regex(pattern, ignoreCase).containsMatchIn(text)
}
