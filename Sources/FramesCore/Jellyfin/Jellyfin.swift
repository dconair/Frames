import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Jellyfin ist der eigene Medienserver neben Stremio-Addons und Webtor. Frames spielt dessen Dateien
/// direkt ab (statisch, ohne Umwandlung), zeigt „Weiter ansehen“ und „Neu“ auf Home und nimmt
/// Logos und Hintergründe des Servers, wenn er welche hat.
///
/// Angemeldet wird mit Benutzername und Passwort oder mit Quick Connect: Der Fernseher zeigt einen Code,
/// den man in einer schon angemeldeten Jellyfin-App unter „Quick Connect“ bestätigt. Gespeichert wird nur
/// das Zugangstoken, nie das Passwort.
public enum Jellyfin {
    public static let clientName = "Frames"
    public static let clientVersion = "0.5.0"
    /// Präfix der ids von Titeln, die nur auf dem Server liegen und keine IMDb-Nummer haben.
    public static let idPrefix = "jellyfin:"
    /// Name, unter dem die Quellen in der Liste erscheinen.
    public static let sourceName = "Jellyfin"

    /// Macht aus dem, was jemand eintippt, die Grundadresse des Servers:
    /// `192.168.1.5:8096` → `http://192.168.1.5:8096`, `https://jf.example.com/web/#/home` → `https://jf.example.com`.
    public static func normalize(_ address: String) -> URL? {
        var text = address.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty, !text.contains(" ") else { return nil }
        if !text.lowercased().hasPrefix("http://"), !text.lowercased().hasPrefix("https://") {
            text = "http://" + text
        }
        guard var parts = URLComponents(string: text), let host = parts.host, !host.isEmpty else { return nil }
        parts.fragment = nil
        parts.query = nil
        var path = parts.path
        // Die Weboberfläche liegt unter /web, die Schnittstelle eine Ebene darüber.
        if let range = path.range(of: "/web", options: [.caseInsensitive, .backwards]),
           path[range.upperBound...].isEmpty || path[range.upperBound...].hasPrefix("/") {
            path = String(path[..<range.lowerBound])
        }
        while path.hasSuffix("/") { path.removeLast() }
        parts.path = path
        return parts.url
    }

    /// Kopfzeile, mit der sich jede Anfrage ausweist. Ohne Token für die Anmeldung selbst.
    public static func authorization(deviceName: String, deviceID: String, token: String?) -> String {
        var fields = [
            ("Client", clientName), ("Device", deviceName), ("DeviceId", deviceID), ("Version", clientVersion),
        ]
        if let token { fields.append(("Token", token)) }
        let joined = fields.map { "\($0.0)=\"\($0.1.replacingOccurrences(of: "\"", with: ""))\"" }.joined(separator: ", ")
        return "MediaBrowser " + joined
    }

    /// Jellyfin rechnet Zeiten in Ticks zu 100 Nanosekunden.
    public static func seconds(ticks: Int64) -> Double { Double(ticks) / 10_000_000 }
}

// MARK: Zugangsdaten

/// Was Frames vom Jellyfin-Server aufbewahrt. Liegt im Schlüsselbund.
public struct JellyfinServer: Codable, Sendable, Hashable {
    public var url: URL
    public var serverName: String
    public var userID: String
    public var userName: String
    public var accessToken: String
    /// Kennung dieses Geräts beim Server. Bleibt gleich, damit der Server es wiedererkennt.
    public var deviceID: String

    public init(url: URL, serverName: String, userID: String, userName: String, accessToken: String, deviceID: String) {
        self.url = url
        self.serverName = serverName
        self.userID = userID
        self.userName = userName
        self.accessToken = accessToken
        self.deviceID = deviceID
    }
}

/// Öffentliche Angaben des Servers, abrufbar ohne Anmeldung.
public struct JellyfinPublicInfo: Sendable, Hashable {
    public var serverName: String
    public var version: String?
    public var id: String?
}

/// Code für Quick Connect. `code` tippt man in der anderen App ein, `secret` bleibt in Frames.
public struct JellyfinQuickConnect: Sendable, Hashable {
    public var code: String
    public var secret: String

    public init(code: String, secret: String) {
        self.code = code
        self.secret = secret
    }
}

public enum JellyfinError: Error, Equatable, LocalizedError, Sendable {
    case notJellyfin
    case wrongCredentials
    case quickConnectDisabled
    case quickConnectPending
    case unauthorized
    case server(Int)

    public var errorDescription: String? {
        switch self {
        case .notJellyfin:
            return "Unter dieser Adresse antwortet kein Jellyfin-Server. Stimmen Adresse und Port (meist 8096)?"
        case .wrongCredentials:
            return "Benutzername oder Passwort stimmen nicht."
        case .quickConnectDisabled:
            return "Quick Connect ist auf diesem Server ausgeschaltet. Melde dich mit Passwort an oder schalte es im Dashboard ein."
        case .quickConnectPending:
            return "Der Code ist noch nicht bestätigt."
        case .unauthorized:
            return "Der Jellyfin-Server nimmt die Anmeldung nicht mehr an. Verbinde ihn in den Einstellungen neu."
        case .server(let status):
            return "Der Jellyfin-Server antwortet mit Fehler \(status)."
        }
    }
}

// MARK: Einträge

public struct JellyfinMediaStream: Decodable, Sendable, Hashable {
    public var type: String
    public var codec: String?
    public var width: Int?
    public var height: Int?
    /// `DOVI`, `DOVIWithHDR10`, `HDR10`, `HDR10Plus`, `HLG` oder `SDR`.
    public var videoRangeType: String?
    public var channels: Int?
    public var profile: String?
    public var language: String?
    public var displayTitle: String?

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: AnyKey.self)
        type = c.string("Type") ?? ""
        codec = c.string("Codec")
        width = c.int("Width")
        height = c.int("Height")
        videoRangeType = c.string("VideoRangeType")
        channels = c.int("Channels")
        profile = c.string("Profile")
        language = c.string("Language")
        displayTitle = c.string("DisplayTitle")
    }
}

public struct JellyfinMediaSource: Decodable, Sendable, Hashable {
    public var id: String
    public var name: String?
    public var container: String?
    public var size: Int64?
    public var path: String?
    public var streams: [JellyfinMediaStream]

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: AnyKey.self)
        id = c.string("Id") ?? ""
        name = c.string("Name")
        container = c.string("Container")
        size = c.double("Size").map { Int64($0) }
        path = c.string("Path")
        streams = c.list("MediaStreams")
    }

    var video: JellyfinMediaStream? { streams.first { $0.type == "Video" } }
    var audio: [JellyfinMediaStream] { streams.filter { $0.type == "Audio" } }
}

public struct JellyfinItem: Decodable, Sendable, Hashable, Identifiable {
    public var id: String
    public var name: String
    /// `Movie`, `Series`, `Episode`, `Season`.
    public var type: String
    public var seriesID: String?
    public var seriesName: String?
    public var season: Int?
    public var episode: Int?
    public var year: Int?
    public var overview: String?
    public var runTimeTicks: Int64?
    public var communityRating: Double?
    public var genres: [String]
    public var providerIDs: [String: String]
    public var imageTags: [String: String]
    public var backdropTags: [String]
    public var parentBackdropItemID: String?
    public var parentLogoItemID: String?
    public var parentThumbItemID: String?
    public var seriesPrimaryImageTag: String?
    public var playbackPositionTicks: Int64?
    public var playedPercentage: Double?
    public var mediaSources: [JellyfinMediaSource]
    public var people: [String]

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: AnyKey.self)
        guard let id = c.string("Id") else {
            throw DecodingError.keyNotFound(AnyKey("Id"), .init(codingPath: c.codingPath, debugDescription: "Eintrag ohne Id"))
        }
        self.id = id
        name = c.string("Name") ?? id
        type = c.string("Type") ?? ""
        seriesID = c.string("SeriesId")
        seriesName = c.string("SeriesName")
        season = c.int("ParentIndexNumber")
        episode = c.int("IndexNumber")
        year = c.int("ProductionYear")
        overview = c.string("Overview")
        runTimeTicks = c.double("RunTimeTicks").map { Int64($0) }
        communityRating = c.double("CommunityRating")
        genres = c.strings("Genres")
        providerIDs = c.value("ProviderIds", as: [String: String].self) ?? [:]
        imageTags = c.value("ImageTags", as: [String: String].self) ?? [:]
        backdropTags = c.strings("BackdropImageTags")
        parentBackdropItemID = c.string("ParentBackdropItemId")
        parentLogoItemID = c.string("ParentLogoItemId")
        parentThumbItemID = c.string("ParentThumbItemId")
        seriesPrimaryImageTag = c.string("SeriesPrimaryImageTag")
        let user = try? c.nestedContainer(keyedBy: AnyKey.self, forKey: AnyKey("UserData"))
        playbackPositionTicks = user?.double("PlaybackPositionTicks").map { Int64($0) }
        playedPercentage = user?.double("PlayedPercentage")
        mediaSources = c.list("MediaSources")
        struct Person: Decodable {
            let name: String?
            let type: String?
            init(from decoder: Decoder) throws {
                let c = try decoder.container(keyedBy: AnyKey.self)
                name = c.string("Name")
                type = c.string("Type")
            }
        }
        people = c.list("People", of: Person.self).filter { $0.type == "Actor" }.compactMap(\.name)
    }

    /// IMDb-Nummer, wenn der Server sie kennt. Der Schlüssel heißt je nach Version „Imdb“ oder „IMDB“.
    public var imdbID: String? {
        providerIDs.first { $0.key.lowercased() == "imdb" }?.value.nilIfEmpty
    }

    public var tmdbID: String? {
        providerIDs.first { $0.key.lowercased() == "tmdb" }?.value.nilIfEmpty
    }

    public var isMovie: Bool { type == "Movie" }
    public var isSeries: Bool { type == "Series" }
    public var isEpisode: Bool { type == "Episode" }

    /// Gesehener Anteil zwischen 0 und 1, wenn begonnen.
    public var progress: Double? {
        guard let playedPercentage, playedPercentage > 0 else { return nil }
        return min(1, playedPercentage / 100)
    }
}

struct JellyfinItemList: Decodable {
    let items: [JellyfinItem]
    init(from decoder: Decoder) throws {
        if let list = try? [Lossy<JellyfinItem>](from: decoder) {
            items = list.compactMap(\.value)
            return
        }
        items = try decoder.container(keyedBy: AnyKey.self).list("Items")
    }
}

private extension String {
    var nilIfEmpty: String? { isEmpty ? nil : self }
}

// MARK: Anmeldung

/// Anmeldung am Server. Ohne gespeicherte Zugangsdaten nutzbar.
public struct JellyfinAuth: Sendable {
    public let baseURL: URL
    private let http: any HTTPTransport
    private let deviceName: String
    private let deviceID: String

    public init(baseURL: URL, deviceName: String, deviceID: String, http: any HTTPTransport = URLSessionTransport()) {
        self.baseURL = baseURL
        self.http = http
        self.deviceName = deviceName
        self.deviceID = deviceID
    }

    private func request(_ path: String, method: String = "GET", query: [URLQueryItem] = [], body: [String: Any]? = nil) -> URLRequest {
        var parts = URLComponents(url: baseURL.appendingPathComponent(path), resolvingAgainstBaseURL: false)!
        if !query.isEmpty { parts.queryItems = query }
        var request = URLRequest(url: parts.url!)
        request.httpMethod = method
        request.timeoutInterval = 15
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue(Jellyfin.authorization(deviceName: deviceName, deviceID: deviceID, token: nil), forHTTPHeaderField: "Authorization")
        if let body {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try? JSONSerialization.data(withJSONObject: body)
        }
        return request
    }

    private func object(_ request: URLRequest, failure: (Int) -> Error) async throws -> [String: Any] {
        let response = try await http.send(request)
        guard (200..<300).contains(response.status) else { throw failure(response.status) }
        guard let object = try? JSONSerialization.jsonObject(with: response.data) as? [String: Any] else {
            throw JellyfinError.notJellyfin
        }
        return object
    }

    /// Prüft, ob unter der Adresse ein Jellyfin-Server antwortet.
    public func publicInfo() async throws -> JellyfinPublicInfo {
        let object = try await object(request("System/Info/Public")) { _ in JellyfinError.notJellyfin }
        guard let id = object["Id"] as? String, let name = object["ServerName"] as? String else { throw JellyfinError.notJellyfin }
        return JellyfinPublicInfo(serverName: name, version: object["Version"] as? String, id: id)
    }

    public func signIn(username: String, password: String) async throws -> JellyfinServer {
        let info = try await publicInfo()
        let object = try await object(
            request("Users/AuthenticateByName", method: "POST", body: ["Username": username, "Pw": password])
        ) { status in
            status == 401 || status == 400 ? JellyfinError.wrongCredentials : JellyfinError.server(status)
        }
        return try server(from: object, info: info)
    }

    /// Schritt 1 von Quick Connect: Code holen.
    public func initiateQuickConnect() async throws -> JellyfinQuickConnect {
        let object = try await object(request("QuickConnect/Initiate", method: "POST")) { status in
            status == 401 || status == 403 || status == 400 ? JellyfinError.quickConnectDisabled : JellyfinError.server(status)
        }
        guard let code = object["Code"] as? String, let secret = object["Secret"] as? String else {
            throw JellyfinError.notJellyfin
        }
        return JellyfinQuickConnect(code: code, secret: secret)
    }

    /// Schritt 2: einmal nachfragen. Ist der Code bestätigt, gibt es gleich die Zugangsdaten.
    /// Wirft `quickConnectPending`, solange niemand bestätigt hat.
    public func pollQuickConnect(_ code: JellyfinQuickConnect) async throws -> JellyfinServer {
        let state = try await object(request("QuickConnect/Connect", query: [URLQueryItem(name: "secret", value: code.secret)])) {
            JellyfinError.server($0)
        }
        guard state["Authenticated"] as? Bool == true else { throw JellyfinError.quickConnectPending }
        let info = try await publicInfo()
        let object = try await object(
            request("Users/AuthenticateWithQuickConnect", method: "POST", body: ["Secret": code.secret])
        ) { JellyfinError.server($0) }
        return try server(from: object, info: info)
    }

    private func server(from object: [String: Any], info: JellyfinPublicInfo) throws -> JellyfinServer {
        guard let token = object["AccessToken"] as? String, let user = object["User"] as? [String: Any],
              let userID = user["Id"] as? String else { throw JellyfinError.wrongCredentials }
        return JellyfinServer(
            url: baseURL, serverName: info.serverName, userID: userID, userName: user["Name"] as? String ?? "",
            accessToken: token, deviceID: deviceID
        )
    }
}

// MARK: Bibliothek und Wiedergabe

/// Alles, was nach der Anmeldung passiert: Listen für Home, Titel suchen, Quellen bauen.
public struct JellyfinClient: Sendable {
    public let server: JellyfinServer
    private let http: any HTTPTransport
    private let deviceName: String

    static let itemFields = "ProviderIds,Overview,Genres,MediaSources,ParentId,People"

    public init(server: JellyfinServer, deviceName: String, http: any HTTPTransport = URLSessionTransport()) {
        self.server = server
        self.deviceName = deviceName
        self.http = http
    }

    var authorization: String {
        Jellyfin.authorization(deviceName: deviceName, deviceID: server.deviceID, token: server.accessToken)
    }

    private func url(_ path: String, _ query: [(String, String)] = []) -> URL {
        var parts = URLComponents(url: server.url.appendingPathComponent(path), resolvingAgainstBaseURL: false)!
        if !query.isEmpty { parts.queryItems = query.map { URLQueryItem(name: $0.0, value: $0.1) } }
        return parts.url!
    }

    private func items(_ path: String, _ query: [(String, String)]) async throws -> [JellyfinItem] {
        var request = URLRequest(url: url(path, query))
        request.timeoutInterval = 15
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue(authorization, forHTTPHeaderField: "Authorization")
        let response = try await http.send(request)
        if response.status == 401 { throw JellyfinError.unauthorized }
        guard (200..<300).contains(response.status) else { throw JellyfinError.server(response.status) }
        return try decodeJSON(JellyfinItemList.self, from: response.data).items
    }

    /// Angefangene Filme und Folgen.
    public func resume(limit: Int = 20) async throws -> [JellyfinItem] {
        try await items("UserItems/Resume", [
            ("userId", server.userID), ("limit", String(limit)), ("mediaTypes", "Video"),
            ("fields", Self.itemFields), ("enableImageTypes", "Primary,Backdrop,Thumb,Logo"),
        ])
    }

    /// Zuletzt hinzugefügt, Filme oder Serien.
    public func latest(type: String, limit: Int = 24) async throws -> [JellyfinItem] {
        try await items("Items/Latest", [
            ("userId", server.userID), ("limit", String(limit)), ("includeItemTypes", type == "series" ? "Series" : "Movie"),
            ("fields", Self.itemFields), ("groupItems", "true"),
        ])
    }

    public func item(id: String) async throws -> JellyfinItem? {
        try await items("Items", [("userId", server.userID), ("ids", id), ("fields", Self.itemFields)]).first
    }

    public func episodes(seriesID: String) async throws -> [JellyfinItem] {
        try await items("Shows/\(seriesID)/Episodes", [("userId", server.userID), ("fields", Self.itemFields)])
    }

    /// Sucht einen Film oder eine Serie über den Namen und gleicht dann die IMDb-Nummer ab.
    /// Ohne passende Nummer zählt ein Treffer mit gleichem Namen und Jahr.
    public func find(imdbID: String?, name: String, year: Int?, series: Bool) async throws -> JellyfinItem? {
        let found = try await items("Items", [
            ("userId", server.userID), ("recursive", "true"), ("searchTerm", name), ("limit", "30"),
            ("includeItemTypes", series ? "Series" : "Movie"), ("fields", Self.itemFields),
        ])
        return Self.bestMatch(in: found, imdbID: imdbID, name: name, year: year)
    }

    static func bestMatch(in items: [JellyfinItem], imdbID: String?, name: String, year: Int?) -> JellyfinItem? {
        if let imdbID, let match = items.first(where: { $0.imdbID == imdbID }) { return match }
        let wanted = simplify(name)
        return items.first { item in
            simplify(item.name) == wanted && (year == nil || item.year == nil || abs((item.year ?? 0) - (year ?? 0)) <= 1)
                && (imdbID == nil || item.imdbID == nil)
        }
    }

    static func simplify(_ name: String) -> String {
        name.lowercased().folding(options: .diacriticInsensitive, locale: nil).filter { $0.isLetter || $0.isNumber }
    }

    // MARK: Bilder

    public enum ImageKind: String, Sendable {
        case primary = "Primary", backdrop = "Backdrop", logo = "Logo", thumb = "Thumb"
    }

    /// Bildadresse. Ohne Token: Jellyfin gibt Bilder ohne Anmeldung heraus.
    public func imageURL(itemID: String, kind: ImageKind, maxWidth: Int = 1280) -> URL {
        url("Items/\(itemID)/Images/\(kind.rawValue)", [("maxWidth", String(maxWidth)), ("quality", "90")])
    }

    /// Breites Bild für Kacheln: eigenes Vorschaubild, sonst Hintergrund, sonst der des Elterntitels.
    public func landscapeURL(for item: JellyfinItem) -> URL? {
        if item.imageTags["Thumb"] != nil { return imageURL(itemID: item.id, kind: .thumb, maxWidth: 960) }
        if !item.backdropTags.isEmpty { return imageURL(itemID: item.id, kind: .backdrop, maxWidth: 960) }
        if item.isEpisode, item.imageTags["Primary"] != nil { return imageURL(itemID: item.id, kind: .primary, maxWidth: 960) }
        if let parent = item.parentThumbItemID { return imageURL(itemID: parent, kind: .thumb, maxWidth: 960) }
        if let parent = item.parentBackdropItemID { return imageURL(itemID: parent, kind: .backdrop, maxWidth: 960) }
        return nil
    }

    public func logoURL(for item: JellyfinItem) -> URL? {
        if item.imageTags["Logo"] != nil { return imageURL(itemID: item.id, kind: .logo, maxWidth: 800) }
        if let parent = item.parentLogoItemID { return imageURL(itemID: parent, kind: .logo, maxWidth: 800) }
        return nil
    }

    public func posterURL(for item: JellyfinItem) -> URL? {
        if item.isEpisode, let series = item.seriesID, item.seriesPrimaryImageTag != nil {
            return imageURL(itemID: series, kind: .primary, maxWidth: 480)
        }
        return item.imageTags["Primary"] != nil ? imageURL(itemID: item.id, kind: .primary, maxWidth: 480) : nil
    }

    // MARK: Titel für die App

    /// Ein Titel des Servers als `Meta`. Mit IMDb-Nummer trägt er sie als id, damit Details und Addon-Quellen
    /// wie gewohnt funktionieren. Sonst `jellyfin:<id>`.
    public func meta(for item: JellyfinItem, episodes: [JellyfinItem] = []) -> Meta {
        let isSeries = item.isSeries || item.isEpisode
        let id: String
        if item.isEpisode, let series = item.seriesID {
            id = Jellyfin.idPrefix + series
        } else {
            id = item.imdbID ?? (Jellyfin.idPrefix + item.id)
        }
        let videos = episodes.map { episode in
            Video(
                id: "\(id):\(episode.season ?? 0):\(episode.episode ?? 0)", title: episode.name, season: episode.season ?? 0,
                episode: episode.episode, thumbnail: imageURL(itemID: episode.id, kind: .primary, maxWidth: 640),
                overview: episode.overview
            )
        }
        let minutes = item.runTimeTicks.map { Int(Jellyfin.seconds(ticks: $0) / 60) }
        return Meta(
            id: id, type: isSeries ? "series" : "movie", name: item.isEpisode ? (item.seriesName ?? item.name) : item.name,
            poster: posterURL(for: item), posterShape: .poster,
            background: item.backdropTags.isEmpty
                ? item.parentBackdropItemID.map { imageURL(itemID: $0, kind: .backdrop, maxWidth: 1920) }
                : imageURL(itemID: item.id, kind: .backdrop, maxWidth: 1920),
            logo: logoURL(for: item), description: item.overview, releaseInfo: item.year.map(String.init),
            runtime: minutes.map { "\($0) min" }, genres: item.genres,
            imdbRating: item.communityRating.map { String(format: "%.1f", $0) }, cast: item.people,
            videos: videos, defaultVideoId: isSeries ? nil : id
        )
    }

    // MARK: Quellen

    /// Direkter Link zur Datei: statisch, also ohne dass der Server umwandelt. Der Player kann MKV, HEVC und Dolby Vision.
    public func streamURL(itemID: String, source: JellyfinMediaSource) -> URL {
        var query = [("static", "true"), ("mediaSourceId", source.id), ("deviceId", server.deviceID), ("api_key", server.accessToken)]
        if let container = source.container { query.append(("container", container)) }
        return url("Videos/\(itemID)/stream", query)
    }

    /// Je Fassung des Titels eine Quelle, beschriftet wie die Addon-Quellen, damit Auflösung, HDR und Ton
    /// als Badges erscheinen.
    public func streams(for item: JellyfinItem) -> [Stream] {
        item.mediaSources.map { source in
            let video = source.video
            var tags: [String] = []
            if let height = video?.height, let width = video?.width {
                tags.append(Self.resolutionLabel(width: width, height: height))
            }
            switch video?.videoRangeType?.uppercased() ?? "" {
            case let range where range.hasPrefix("DOVI"): tags.append("DV")
            case "HDR10PLUS": tags.append("HDR10+")
            case "HDR10", "HDR": tags.append("HDR10")
            case "HLG": tags.append("HLG")
            default: break
            }
            if let codec = video?.codec?.uppercased() { tags.append(codec == "H265" ? "HEVC" : codec) }
            if let audio = source.audio.first {
                let codec = (audio.codec ?? "").uppercased()
                let isAtmos = (audio.profile ?? "").lowercased().contains("atmos") || (audio.displayTitle ?? "").lowercased().contains("atmos")
                tags.append(codec == "TRUEHD" ? "TrueHD" : codec == "EAC3" ? "DDP" : codec)
                if let channels = audio.channels { tags.append(channels >= 8 ? "7.1" : channels >= 6 ? "5.1" : "2.0") }
                if isAtmos { tags.append("Atmos") }
            }
            let file = source.path.map { ($0 as NSString).lastPathComponent } ?? source.name ?? item.name
            return Stream(
                url: streamURL(itemID: item.id, source: source),
                name: "[JF] \(Jellyfin.sourceName)\n\(server.serverName)",
                title: ([file] + [tags.joined(separator: " ")]).joined(separator: "\n"),
                filename: file, videoSize: source.size, bingeGroup: "jellyfin|\(server.serverName)",
                requestHeaders: ["Authorization": authorization]
            )
        }
    }

    static func resolutionLabel(width: Int, height: Int) -> String {
        if width >= 3200 || height >= 1800 { return "2160p" }
        if width >= 1800 || height >= 1000 { return "1080p" }
        if width >= 1200 || height >= 700 { return "720p" }
        return "\(height)p"
    }

    /// Quellen für eine Stremio-id: `tt123` (Film), `tt123:1:2` (Folge) oder `jellyfin:<id>[:staffel:folge]`.
    /// Name und Jahr helfen, wenn der Server keine IMDb-Nummer kennt.
    public func streams(videoID: String, type: String, name: String, year: Int?) async throws -> [Stream] {
        let parts = videoID.split(separator: ":").map(String.init)
        var episodeNumbers: (Int, Int)?
        let base: JellyfinItem?
        if videoID.hasPrefix(Jellyfin.idPrefix) {
            let id = parts.count > 1 ? parts[1] : ""
            if parts.count >= 4, let season = Int(parts[2]), let episode = Int(parts[3]) { episodeNumbers = (season, episode) }
            base = try await item(id: id)
        } else {
            if parts.count >= 3, let season = Int(parts[1]), let episode = Int(parts[2]) { episodeNumbers = (season, episode) }
            base = try await find(imdbID: parts.first, name: name, year: year, series: type == "series" || episodeNumbers != nil)
        }
        guard let base else { return [] }
        if let (season, number) = episodeNumbers {
            let all = try await episodes(seriesID: base.isEpisode ? (base.seriesID ?? base.id) : base.id)
            guard let match = all.first(where: { $0.season == season && $0.episode == number }) else { return [] }
            // Die Folgenliste bringt Fassungen nicht immer mit, dann einzeln nachfragen.
            let full = match.mediaSources.isEmpty ? (try await item(id: match.id)) ?? match : match
            return streams(for: full)
        }
        let full = base.mediaSources.isEmpty ? (try await item(id: base.id)) ?? base : base
        return streams(for: full)
    }
}
