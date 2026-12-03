import Foundation

/// Ein Torrent aus der Antwort eines Addons, etwa von Torrentio ohne eigenen Debrid-Schlüssel.
public struct TorrentRef: Sendable, Hashable {
    public var infoHash: String
    /// Stelle der Datei im Torrent, ab 0 gezählt, so wie Stremio-Addons sie angeben.
    public var fileIndex: Int?
    public var filename: String?
    /// Staffel und Folge, wenn eine Serienfolge gesucht ist. Hilft bei Staffelpaketen ohne `fileIdx`.
    public var episode: Episode?
    public var trackers: [String]

    public struct Episode: Sendable, Hashable {
        public var season: Int
        public var number: Int
        public init(season: Int, number: Int) {
            self.season = season
            self.number = number
        }
    }

    public init(infoHash: String, fileIndex: Int? = nil, filename: String? = nil, episode: Episode? = nil, trackers: [String] = []) {
        self.infoHash = infoHash.lowercased()
        self.fileIndex = fileIndex
        self.filename = filename
        self.episode = episode
        self.trackers = trackers
    }

    public var magnet: String {
        var parts = URLComponents()
        parts.scheme = "magnet"
        var items = [URLQueryItem(name: "xt", value: "urn:btih:\(infoHash)")]
        if let filename { items.append(URLQueryItem(name: "dn", value: filename)) }
        items += trackers.prefix(10).map { URLQueryItem(name: "tr", value: $0) }
        parts.queryItems = items
        return parts.string ?? "magnet:?xt=urn:btih:\(infoHash)"
    }

    /// Liest Staffel und Folge aus einer Stremio-id wie `tt0903747:2:3`.
    public static func episode(fromVideoID id: String) -> Episode? {
        let parts = id.split(separator: ":")
        guard parts.count >= 3, let season = Int(parts[parts.count - 2]), let number = Int(parts[parts.count - 1]) else { return nil }
        return Episode(season: season, number: number)
    }
}

/// Eine eigene Adresse für Torrents, die erst beim Abspielen über Real-Debrid zum Link werden.
///
/// So bleibt die ganze Kette (Liste, Filter, nächste Folge, Player) bei einer URL, und erst der Player
/// fragt Real-Debrid. Die Adresse enthält nur den Hash, nie einen Schlüssel.
public enum TorrentLink {
    public static let scheme = "frames-torrent"

    public static func url(for ref: TorrentRef) -> URL {
        var parts = URLComponents()
        parts.scheme = scheme
        parts.host = ref.infoHash
        var items: [URLQueryItem] = []
        if let index = ref.fileIndex { items.append(URLQueryItem(name: "file", value: String(index))) }
        if let name = ref.filename { items.append(URLQueryItem(name: "name", value: name)) }
        if let episode = ref.episode { items.append(URLQueryItem(name: "ep", value: "\(episode.season):\(episode.number)")) }
        items += ref.trackers.prefix(10).map { URLQueryItem(name: "tr", value: $0) }
        parts.queryItems = items.isEmpty ? nil : items
        return parts.url!
    }

    public static func isTorrentLink(_ url: URL) -> Bool {
        url.scheme?.lowercased() == scheme
    }

    public static func parse(_ url: URL) -> TorrentRef? {
        guard isTorrentLink(url), let parts = URLComponents(url: url, resolvingAgainstBaseURL: false),
              let hash = parts.host, !hash.isEmpty else { return nil }
        let items = parts.queryItems ?? []
        func value(_ name: String) -> String? { items.first { $0.name == name }?.value }
        let episode = value("ep").flatMap { TorrentRef.episode(fromVideoID: "x:" + $0) }
        return TorrentRef(
            infoHash: hash, fileIndex: value("file").flatMap(Int.init), filename: value("name"),
            episode: episode, trackers: items.filter { $0.name == "tr" }.compactMap(\.value)
        )
    }
}

extension Stream {
    /// Der Torrent hinter dem Stream, wenn das Addon nur einen Hash liefert.
    public func torrentRef(videoID: String? = nil) -> TorrentRef? {
        guard let hash = infoHash, hash.count >= 32 else { return nil }
        let trackers = sources.compactMap { source -> String? in
            source.hasPrefix("tracker:") ? String(source.dropFirst("tracker:".count)) : nil
        }
        return TorrentRef(
            infoHash: hash, fileIndex: fileIndex, filename: filename,
            episode: videoID.flatMap(TorrentRef.episode(fromVideoID:)), trackers: trackers
        )
    }
}

/// Macht aus Torrents in einer Quellenliste Quellen, die Real-Debrid beim Abspielen auflöst.
public enum TorrentStreams {
    /// Ohne Debrid bleibt die Liste, wie sie ist: Torrents fallen beim Sortieren heraus.
    ///
    /// Mit Debrid wird jeder Torrent zu einer Frames-Adresse. Doppelte fallen weg: ein Torrent, den ein
    /// Debrid-Addon schon als fertigen Link liefert (dessen Adresse den Hash enthält), und derselbe Torrent
    /// von mehreren Addons.
    public static func prepare(_ streams: [SourcedStream], videoID: String, debrid: Bool) -> [SourcedStream] {
        guard debrid else { return streams }
        let directAddresses = streams.compactMap { item -> String? in
            if case .direct(let url) = item.stream.kind { return url.absoluteString.lowercased() }
            return nil
        }
        var seen = Set<String>()
        var result: [SourcedStream] = []
        result.reserveCapacity(streams.count)
        for item in streams {
            guard case .torrent = item.stream.kind, let ref = item.stream.torrentRef(videoID: videoID) else {
                result.append(item)
                continue
            }
            let key = "\(ref.infoHash)#\(ref.fileIndex.map(String.init) ?? "-")"
            guard seen.insert(key).inserted else { continue }
            if directAddresses.contains(where: { $0.contains(ref.infoHash) }) { continue }
            var converted = item
            converted.stream.url = TorrentLink.url(for: ref)
            converted.isTorrentViaDebrid = true
            if converted.info.service == nil { converted.info.service = .realDebrid }
            result.append(converted)
        }
        return result
    }
}

/// Holt für einen Torrent über Real-Debrid den Link zur Datei.
public struct RealDebridTorrentResolver: Sendable {
    public typealias Sleep = @Sendable (Double) async throws -> Void

    private let account: RealDebridAccount
    private let sleep: Sleep
    /// Wie lange auf einen Torrent gewartet wird, der schon bei Real-Debrid liegt, aber noch umgewandelt wird.
    private let patience: Double

    public init(account: RealDebridAccount, patience: Double = 8, sleep: @escaping Sleep = { try await Task.sleep(nanoseconds: UInt64($0 * 1_000_000_000)) }) {
        self.account = account
        self.patience = patience
        self.sleep = sleep
    }

    public func resolve(_ ref: TorrentRef) async throws -> URL {
        // Liegt der Torrent schon im Konto, wird er wiederverwendet. So entstehen keine Doppel bei Real-Debrid.
        if let existing = try? await account.torrents().first(where: { $0.hash == ref.infoHash }) {
            let torrent = try await account.info(existing.id)
            if let file = Self.chooseFile(in: torrent.files, for: ref), file.selected {
                if torrent.isReady, let link = torrent.link(for: file.id) {
                    return try await account.unrestrict(link)
                }
                if torrent.isWorking { throw RealDebridError.notCached(progress: torrent.progress) }
            }
        }

        let id = try await account.addMagnet(ref.magnet)
        var torrent = try await wait(for: id) { $0.status != "magnet_conversion" }
        if torrent.hasFailed {
            await account.delete(id)
            throw RealDebridError.torrentFailed(Self.describe(torrent.status))
        }
        guard let file = Self.chooseFile(in: torrent.files, for: ref) else {
            await account.delete(id)
            throw RealDebridError.noVideoFile
        }
        if torrent.status == "waiting_files_selection" || !file.selected {
            try await account.selectFiles(id, files: [file.id])
        }
        // Liegt die Datei schon bei Real-Debrid, ist sie nach der Auswahl sofort fertig.
        torrent = try await wait(for: id) { $0.isReady || $0.hasFailed || $0.status == "downloading" }
        if torrent.hasFailed {
            await account.delete(id)
            throw RealDebridError.torrentFailed(Self.describe(torrent.status))
        }
        guard torrent.isReady, let link = torrent.link(for: file.id) else {
            throw RealDebridError.notCached(progress: torrent.progress)
        }
        return try await account.unrestrict(link)
    }

    private func wait(for id: String, until done: (RealDebridTorrent) -> Bool) async throws -> RealDebridTorrent {
        var torrent = try await account.info(id)
        var waited = 0.0
        while !done(torrent), waited < patience {
            try await sleep(1)
            waited += 1
            torrent = try await account.info(id)
        }
        return torrent
    }

    static let videoExtensions: Set<String> = ["mkv", "mp4", "m4v", "avi", "mov", "ts", "m2ts", "webm", "wmv", "mpg", "mpeg"]

    static func isVideo(_ name: String) -> Bool {
        guard let dot = name.lastIndex(of: ".") else { return false }
        return videoExtensions.contains(name[name.index(after: dot)...].lowercased())
    }

    /// Welche Datei im Torrent gemeint ist: zuerst nach Namen, dann nach Stelle, dann nach Folge, sonst die größte.
    static func chooseFile(in files: [RealDebridTorrent.File], for ref: TorrentRef) -> RealDebridTorrent.File? {
        let videos = files.filter { isVideo($0.path) }
        if let name = ref.filename?.lowercased(), let match = videos.first(where: { $0.name.lowercased() == name }) {
            return match
        }
        // Real-Debrid zählt Dateien ab 1 in der Reihenfolge des Torrents, Stremio ab 0.
        if let index = ref.fileIndex, let match = files.first(where: { $0.id == index + 1 }), isVideo(match.path) {
            return match
        }
        if let episode = ref.episode {
            let pattern = String(format: #"s0*%d[ ._\-]?e0*%d(?![0-9])|(?<![0-9])%dx0*%d(?![0-9])"#,
                                 episode.season, episode.number, episode.season, episode.number)
            let matches = videos.filter { $0.name.range(of: pattern, options: [.regularExpression, .caseInsensitive]) != nil }
            if let best = matches.max(by: { $0.bytes < $1.bytes }) { return best }
        }
        return videos.max(by: { $0.bytes < $1.bytes })
    }

    private static func describe(_ status: String) -> String {
        switch status {
        case "magnet_error": return "Magnet fehlerhaft"
        case "virus": return "als Virus gemeldet"
        case "dead": return "keine Quellen mehr"
        default: return "Fehler"
        }
    }
}
