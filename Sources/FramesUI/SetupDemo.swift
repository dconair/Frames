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
        return try await live.send(request)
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
