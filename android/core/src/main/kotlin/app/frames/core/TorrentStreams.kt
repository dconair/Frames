package app.frames.core

import kotlinx.coroutines.delay

/** Ein Torrent aus der Antwort eines Addons, etwa von Torrentio ohne eigenen Debrid-Schlüssel. */
data class TorrentRef(
    val infoHash: String,
    /** Stelle der Datei im Torrent, ab 0 gezählt, so wie Stremio-Addons sie angeben. */
    val fileIndex: Int? = null,
    val filename: String? = null,
    /** Staffel und Folge, wenn eine Serienfolge gesucht ist. Hilft bei Staffelpaketen ohne `fileIdx`. */
    val episode: Episode? = null,
    val trackers: List<String> = emptyList(),
) {
    data class Episode(val season: Int, val number: Int)

    val magnet: String
        get() = "magnet:?xt=urn:btih:$infoHash" + (filename?.let { "&dn=" + encodeComponent(it) } ?: "") +
            trackers.take(10).joinToString("") { "&tr=" + encodeComponent(it) }

    companion object {
        /** Liest Staffel und Folge aus einer Stremio-id wie `tt0903747:2:3`. */
        fun episode(videoId: String): Episode? {
            val parts = videoId.split(":")
            if (parts.size < 3) return null
            return Episode(parts[parts.size - 2].toIntOrNull() ?: return null, parts.last().toIntOrNull() ?: return null)
        }
    }
}

/**
 * Eine eigene Adresse für Torrents, die erst beim Abspielen über Real-Debrid zum Link werden.
 *
 * So bleibt die ganze Kette (Liste, Filter, nächste Folge, Player) bei einer Adresse, und erst der Player
 * fragt Real-Debrid. Die Adresse enthält nur den Hash, nie einen Schlüssel.
 */
object TorrentLink {
    const val SCHEME = "frames-torrent"

    fun url(ref: TorrentRef): String = withQuery("$SCHEME://${ref.infoHash}", buildList {
        ref.fileIndex?.let { add("file" to it.toString()) }
        ref.filename?.let { add("name" to it) }
        ref.episode?.let { add("ep" to "${it.season}:${it.number}") }
        ref.trackers.take(10).forEach { add("tr" to it) }
    })

    fun isTorrentLink(url: String): Boolean = url.startsWith("$SCHEME:", ignoreCase = true)

    fun parse(url: String): TorrentRef? {
        if (!isTorrentLink(url)) return null
        val parts = UrlParts.parse(url)?.takeIf { it.host.isNotEmpty() } ?: return null
        val items = parts.queryItems
        fun value(name: String) = items.firstOrNull { it.first == name }?.second
        return TorrentRef(
            parts.host, value("file")?.toIntOrNull(), value("name"), value("ep")?.let { TorrentRef.episode("x:$it") },
            items.filter { it.first == "tr" }.map { it.second },
        )
    }
}

/** Der Torrent hinter dem Stream, wenn das Addon nur einen Hash liefert. */
fun Stream.torrentRef(videoId: String? = null): TorrentRef? {
    val hash = infoHash?.takeIf { it.length >= 32 } ?: return null
    return TorrentRef(
        hash.lowercase(), fileIndex, filename, videoId?.let(TorrentRef::episode),
        sources.filter { it.startsWith("tracker:") }.map { it.removePrefix("tracker:") },
    )
}

/** Macht aus Torrents in einer Quellenliste Quellen, die Real-Debrid beim Abspielen auflöst. */
object TorrentStreams {
    /**
     * Ohne Debrid bleibt die Liste, wie sie ist: Torrents fallen beim Sortieren heraus.
     *
     * Mit Debrid wird jeder Torrent zu einer Frames-Adresse. Doppelte fallen weg: ein Torrent, den ein
     * Debrid-Addon schon als fertigen Link liefert (dessen Adresse den Hash enthält), und derselbe Torrent
     * von mehreren Addons.
     */
    fun prepare(streams: List<SourcedStream>, videoId: String, debrid: Boolean): List<SourcedStream> {
        if (!debrid) return streams
        val direct = streams.mapNotNull { (it.stream.kind as? StreamKind.Direct)?.url?.lowercase() }
        val seen = HashSet<String>()
        return streams.mapNotNull { item ->
            val ref = if (item.stream.kind == StreamKind.Torrent) item.stream.torrentRef(videoId) else null
            if (ref == null) return@mapNotNull item
            if (!seen.add("${ref.infoHash}#${ref.fileIndex ?: "-"}")) return@mapNotNull null
            if (direct.any { ref.infoHash in it }) return@mapNotNull null
            item.copy(
                stream = item.stream.copy(url = TorrentLink.url(ref)),
                isTorrentViaDebrid = true,
                info = if (item.info.service == null) item.info.copy(service = StreamInfo.Service.REAL_DEBRID) else item.info,
            )
        }
    }
}

/** Holt für einen Torrent über Real-Debrid den Link zur Datei. */
class RealDebridTorrentResolver(
    private val account: RealDebridAccount,
    /** Wie viele Sekunden auf einen Torrent gewartet wird, der schon bei Real-Debrid liegt, aber noch umgewandelt wird. */
    private val patience: Int = 8,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun resolve(ref: TorrentRef): String {
        // Liegt der Torrent schon im Konto, wird er wiederverwendet. So entstehen keine Doppel bei Real-Debrid.
        attempt { account.torrents().firstOrNull { it.hash == ref.infoHash } }?.let { existing ->
            val torrent = account.info(existing.id)
            val file = chooseFile(torrent.files, ref)
            if (file != null && file.selected) {
                val link = if (torrent.isReady) torrent.link(file.id) else null
                if (link != null) return account.unrestrict(link)
                if (torrent.isWorking) throw RealDebridError.NotCached(torrent.progress)
            }
        }

        val id = account.addMagnet(ref.magnet)
        var torrent = wait(id) { it.status != "magnet_conversion" }
        failIfBroken(id, torrent)
        val file = chooseFile(torrent.files, ref) ?: run {
            account.delete(id)
            throw RealDebridError.NoVideoFile()
        }
        if (torrent.status == "waiting_files_selection" || !file.selected) account.selectFiles(id, listOf(file.id))
        // Liegt die Datei schon bei Real-Debrid, ist sie nach der Auswahl sofort fertig.
        torrent = wait(id) { it.isReady || it.hasFailed || it.status == "downloading" }
        failIfBroken(id, torrent)
        val link = (if (torrent.isReady) torrent.link(file.id) else null) ?: throw RealDebridError.NotCached(torrent.progress)
        return account.unrestrict(link)
    }

    private suspend fun failIfBroken(id: String, torrent: RealDebridTorrent) {
        if (!torrent.hasFailed) return
        account.delete(id)
        throw RealDebridError.TorrentFailed(
            when (torrent.status) {
                "magnet_error" -> "Magnet fehlerhaft"
                "virus" -> "als Virus gemeldet"
                "dead" -> "keine Quellen mehr"
                else -> "Fehler"
            },
        )
    }

    private suspend fun wait(id: String, done: (RealDebridTorrent) -> Boolean): RealDebridTorrent {
        var torrent = account.info(id)
        var waited = 0
        while (!done(torrent) && waited < patience) {
            pause(1000)
            waited += 1
            torrent = account.info(id)
        }
        return torrent
    }

    companion object {
        private val videoExtensions = setOf("mkv", "mp4", "m4v", "avi", "mov", "ts", "m2ts", "webm", "wmv", "mpg", "mpeg")

        internal fun isVideo(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in videoExtensions

        /** Welche Datei im Torrent gemeint ist: zuerst nach Namen, dann nach Stelle, dann nach Folge, sonst die größte. */
        internal fun chooseFile(files: List<RealDebridTorrent.File>, ref: TorrentRef): RealDebridTorrent.File? {
            val videos = files.filter { isVideo(it.path) }
            ref.filename?.let { name -> videos.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { return it } }
            // Real-Debrid zählt Dateien ab 1 in der Reihenfolge des Torrents, Stremio ab 0.
            ref.fileIndex?.let { index -> videos.firstOrNull { it.id == index + 1 }?.let { return it } }
            ref.episode?.let { (season, number) ->
                val pattern = Regex(
                    "s0*$season[ ._\\-]?e0*$number(?![0-9])|(?<![0-9])${season}x0*$number(?![0-9])", RegexOption.IGNORE_CASE,
                )
                videos.filter { pattern.containsMatchIn(it.name) }.maxByOrNull { it.bytes }?.let { return it }
            }
            return videos.maxByOrNull { it.bytes }
        }
    }
}
