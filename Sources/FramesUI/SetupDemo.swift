#if canImport(SwiftUI) && DEBUG
import Foundation
import FramesCore

/// Testdienst für die Vorführung der Einrichtung im Simulator. Nur in Debug-Builds.
///
/// Beantwortet Anmeldung und Addon-Liste von Stremio, den Gerätecode von Real-Debrid und eine Webtor-Adresse,
/// ohne echte Konten. Der Code gilt nach acht Sekunden als bestätigt, wie wenn jemand ihn am Handy eingibt.
/// Alles andere (Kataloge, Torrentio, Bilder) geht unverändert ins echte Netz.
final class SetupDemoTransport: HTTPTransport, @unchecked Sendable {
    static let shared = SetupDemoTransport()

    private let live = URLSessionTransport()
    private let lock = NSLock()
    private var addons: [[String: Any]]
    private var codeIssued: Date?

    static let webtorAddress = "https://webtor.io/token/vorfuehrung/stremio/manifest.json"

    private init() {
        addons = [
            [
                "transportUrl": "https://v3-cinemeta.strem.io/manifest.json",
                "transportName": "",
                "flags": ["official": true, "protected": true],
                "manifest": [
                    "id": "com.linvo.cinemeta", "name": "Cinemeta", "version": "3.0.13",
                    "types": ["movie", "series"], "idPrefixes": ["tt"],
                    "resources": ["catalog", "meta", "addon_catalog"],
                    "catalogs": [
                        ["type": "movie", "id": "top", "name": "Popular", "extra": [["name": "search"], ["name": "skip"]]],
                        ["type": "series", "id": "top", "name": "Popular", "extra": [["name": "search"], ["name": "skip"]]],
                    ],
                ] as [String: Any],
            ],
            [
                "transportUrl": "https://opensubtitles-v3.strem.io/manifest.json",
                "transportName": "",
                "flags": ["official": true, "protected": false],
                "manifest": [
                    "id": "org.stremio.opensubtitlesv3", "name": "OpenSubtitles v3", "version": "1.0.0",
                    "types": ["movie", "series"], "idPrefixes": ["tt"], "resources": ["subtitles"], "catalogs": [],
                ] as [String: Any],
            ],
        ]
    }

    func send(_ request: URLRequest) async throws -> HTTPResponse {
        guard let url = request.url, let host = url.host else { return try await live.send(request) }
        if host == "api.strem.io" { return stremio(url.lastPathComponent, body: request.httpBody) }
        if host == "api.real-debrid.com" {
            try? await Task.sleep(for: .milliseconds(400))
            return realDebrid(url.path)
        }
        if url.absoluteString == Self.webtorAddress { return Self.reply(Self.webtorManifest) }
        if host == Self.jellyfinHost {
            try? await Task.sleep(for: .milliseconds(250))
            return jellyfin(url)
        }
        return try await live.send(request)
    }

    // MARK: Jellyfin

    static let jellyfinHost = "jellyfin.vorfuehrung"
    static let jellyfinAddress = "http://\(jellyfinHost):8096"
    private var quickConnectIssued: Date?

    /// Für `-frames-jellyfin-demo`: schon verbunden, ohne Einrichtung.
    static func jellyfinServer(deviceID: String) -> JellyfinServer {
        JellyfinServer(
            url: URL(string: jellyfinAddress)!, serverName: "Wohnzimmer", userID: "vorfuehrung", userName: "du",
            accessToken: "vorfuehrung", deviceID: deviceID
        )
    }

    private static let jellyfinMovies: [(id: String, name: String, year: Int, imdb: String)] = [
        ("m1", "Dune: Part Two", 2024, "tt15239678"), ("m2", "Oppenheimer", 2023, "tt15398776"),
        ("m3", "Blade Runner 2049", 2017, "tt1856101"), ("m4", "Arrival", 2016, "tt2543164"),
        ("m5", "Interstellar", 2014, "tt0816692"), ("m6", "Mad Max: Fury Road", 2015, "tt1392190"),
    ]

    private static let jellyfinShows: [(id: String, name: String, year: Int, imdb: String)] = [
        ("s1", "Severance", 2022, "tt11280740"), ("s2", "The Bear", 2022, "tt14452776"),
        ("s3", "Breaking Bad", 2008, "tt0903747"), ("s4", "Shōgun", 2024, "tt2788316"),
    ]

    private static func jellyfinItem(_ entry: (id: String, name: String, year: Int, imdb: String), type: String, progress: Double? = nil) -> [String: Any] {
        var item: [String: Any] = [
            "Id": entry.id, "Name": entry.name, "Type": type, "ProductionYear": entry.year,
            "ProviderIds": ["Imdb": entry.imdb], "ImageTags": ["Primary": "p", "Logo": "l", "Thumb": "t"],
            "BackdropImageTags": ["b"], "RunTimeTicks": 90_000_000_000,
        ]
        if let progress { item["UserData"] = ["PlayedPercentage": progress * 100] }
        if type != "Series" { item["MediaSources"] = [jellyfinSource(name: entry.name, year: entry.year)] }
        return item
    }

    private static func jellyfinSource(name: String, year: Int) -> [String: Any] {
        let file = name.replacingOccurrences(of: " ", with: ".").replacingOccurrences(of: ":", with: "")
        return [
            "Id": "quelle", "Container": "mkv", "Size": 58_400_000_000,
            "Path": "/media/\(name) (\(year))/\(file).\(year).2160p.UHD.BluRay.REMUX.mkv",
            "MediaStreams": [
                ["Type": "Video", "Codec": "hevc", "Width": 3840, "Height": 2160, "VideoRangeType": "DOVIWithHDR10"],
                ["Type": "Audio", "Codec": "truehd", "Channels": 8, "Profile": "Dolby TrueHD + Dolby Atmos", "Language": "ger"],
            ] as [[String: Any]],
        ]
    }

    private func jellyfin(_ url: URL) -> HTTPResponse {
        lock.lock(); defer { lock.unlock() }
        let path = url.path
        let query = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        func value(_ name: String) -> String? { query.first { $0.name.lowercased() == name.lowercased() }?.value }
        let auth: [String: Any] = ["AccessToken": "vorfuehrung", "User": ["Id": "vorfuehrung", "Name": "du"]]
        switch true {
        case path.hasSuffix("System/Info/Public"):
            return Self.reply(["ServerName": "Wohnzimmer", "Version": "10.11.2", "Id": "vorfuehrung"])
        case path.hasSuffix("QuickConnect/Initiate"):
            quickConnectIssued = Date()
            return Self.reply(["Code": "318274", "Secret": "vorfuehrung", "Authenticated": false])
        case path.hasSuffix("QuickConnect/Connect"):
            let done = quickConnectIssued.map { Date().timeIntervalSince($0) > 8 } ?? false
            return Self.reply(["Code": "318274", "Secret": "vorfuehrung", "Authenticated": done])
        case path.hasSuffix("AuthenticateWithQuickConnect"), path.hasSuffix("AuthenticateByName"):
            return Self.reply(auth)
        case path.hasSuffix("UserItems/Resume"):
            let items = [Self.jellyfinItem(Self.jellyfinMovies[0], type: "Movie", progress: 0.42),
                         Self.jellyfinItem(Self.jellyfinMovies[2], type: "Movie", progress: 0.71),
                         Self.jellyfinItem(Self.jellyfinMovies[4], type: "Movie", progress: 0.18)]
            return Self.reply(["Items": items])
        case path.hasSuffix("Items/Latest"):
            let series = value("includeItemTypes") == "Series"
            let items = series
                ? Self.jellyfinShows.map { Self.jellyfinItem($0, type: "Series") }
                : Self.jellyfinMovies.map { Self.jellyfinItem($0, type: "Movie") }
            return Self.reply(items)
        case path.contains("/Shows/"):
            let episodes = (1...8).map { number -> [String: Any] in
                ["Id": "e\(number)", "Name": "Folge \(number)", "Type": "Episode", "ParentIndexNumber": 1, "IndexNumber": number,
                 "SeriesId": "s1", "MediaSources": [Self.jellyfinSource(name: "Folge \(number)", year: 2024)]]
            }
            return Self.reply(["Items": episodes])
        case path.hasSuffix("/Items"):
            if let ids = value("ids") {
                let all = Self.jellyfinMovies.map { Self.jellyfinItem($0, type: "Movie") } + Self.jellyfinShows.map { Self.jellyfinItem($0, type: "Series") }
                return Self.reply(["Items": all.filter { ($0["Id"] as? String) == ids }])
            }
            // Jeder gesuchte Titel liegt in der Vorführung auch auf dem Server.
            let name = value("searchTerm") ?? "Film"
            let type = value("includeItemTypes") ?? "Movie"
            var item = Self.jellyfinItem(("x", name, 0, ""), type: type)
            item["ProviderIds"] = [String: String]()
            item.removeValue(forKey: "ProductionYear")
            return Self.reply(["Items": [item]])
        default:
            return HTTPResponse(status: 404, data: Data())
        }
    }

    private func stremio(_ method: String, body: Data?) -> HTTPResponse {
        lock.lock(); defer { lock.unlock() }
        switch method {
        case "login":
            return Self.reply(["result": ["authKey": "vorfuehrung", "user": ["_id": "vorfuehrung", "email": "du@beispiel.de"]]])
        case "addonCollectionGet":
            return Self.reply(["result": ["addons": addons]])
        case "addonCollectionSet":
            if let body, let object = try? JSONSerialization.jsonObject(with: body) as? [String: Any],
               let list = object["addons"] as? [[String: Any]] {
                addons = list
            }
            return Self.reply(["result": ["success": true]])
        case "datastoreGet":
            return Self.reply(["result": [Any]()])
        default:
            return Self.reply(["result": [String: Any]()])
        }
    }

    private func realDebrid(_ path: String) -> HTTPResponse {
        lock.lock(); defer { lock.unlock() }
        if path.hasSuffix("device/code") {
            codeIssued = Date()
            return Self.reply([
                "device_code": "VORFUEHRUNG", "user_code": "FRMS4K2D", "interval": 2, "expires_in": 600,
                "verification_url": "https://real-debrid.com/device",
            ])
        }
        if path.hasSuffix("device/credentials") {
            guard let codeIssued, Date().timeIntervalSince(codeIssued) > 8 else {
                return HTTPResponse(status: 403, data: Data(#"{"error":"authorization_pending"}"#.utf8))
            }
            return Self.reply(["client_id": "vorfuehrung", "client_secret": "vorfuehrung"])
        }
        if path.hasSuffix("oauth/v2/token") {
            return Self.reply(["access_token": "vorfuehrung", "expires_in": 86_400, "refresh_token": "vorfuehrung", "token_type": "Bearer"])
        }
        if path.hasSuffix("/user") {
            let expiration = ISO8601DateFormatter().string(from: Date().addingTimeInterval(87 * 86_400 + 3600))
            return Self.reply(["username": "frames-demo", "type": "premium", "expiration": expiration])
        }
        return HTTPResponse(status: 404, data: Data(#"{"error":"unknown_ressource","error_code":7}"#.utf8))
    }

    private static let webtorManifest: [String: Any] = [
        "id": Webtor.manifestID, "name": "Webtor.io", "version": "0.1.0", "types": ["movie", "series"],
        "resources": ["stream"], "catalogs": [], "idPrefixes": ["tt"],
    ]

    private static func reply(_ object: Any) -> HTTPResponse {
        HTTPResponse(status: 200, data: (try? JSONSerialization.data(withJSONObject: object)) ?? Data())
    }
}
#endif
