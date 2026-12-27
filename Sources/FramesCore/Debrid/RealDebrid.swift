import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Real-Debrid holt Torrents auf seinen Servern und gibt Frames einen gewöhnlichen Link zur Datei.
/// Auf dem Gerät läuft dabei kein Torrent, es passt also zur Regel von Frames.
///
/// Angemeldet wird über den Gerätecode (wie auf dem Fernseher üblich) oder mit dem privaten API-Schlüssel
/// von real-debrid.com/apitoken. Schlüssel und Tokens gehören nie in Logs oder Meldungen.
public enum RealDebrid {
    public static let restURL = URL(string: "https://api.real-debrid.com/rest/1.0/")!
    public static let oauthURL = URL(string: "https://api.real-debrid.com/oauth/v2/")!
    /// Die Client-ID, die Real-Debrid für quelloffene Apps freigibt.
    public static let openSourceClientID = "X245A4XAIBGVM"
    public static let deviceGrant = "http://oauth.net/grant_type/device/1.0"
    /// Hier gibt man den Gerätecode ein.
    public static let deviceURL = URL(string: "https://real-debrid.com/device")!
    /// Hier steht der private API-Schlüssel.
    public static let tokenPageURL = URL(string: "https://real-debrid.com/apitoken")!
}

// MARK: Zugangsdaten

/// Was Frames von Real-Debrid aufbewahrt. Liegt im Schlüsselbund, nie in den UserDefaults.
public struct RealDebridCredentials: Codable, Sendable, Hashable {
    public enum Kind: String, Codable, Sendable {
        /// Über den Gerätecode verbunden. Das Token läuft ab und wird mit `refreshToken` erneuert.
        case device
        /// Privater API-Schlüssel. Läuft nicht ab.
        case apiToken
    }

    public var kind: Kind
    public var accessToken: String
    public var refreshToken: String?
    public var clientID: String?
    public var clientSecret: String?
    public var expiresAt: Date?

    public init(
        kind: Kind, accessToken: String, refreshToken: String? = nil, clientID: String? = nil,
        clientSecret: String? = nil, expiresAt: Date? = nil
    ) {
        self.kind = kind
        self.accessToken = accessToken
        self.refreshToken = refreshToken
        self.clientID = clientID
        self.clientSecret = clientSecret
        self.expiresAt = expiresAt
    }

    public static func apiToken(_ token: String) -> RealDebridCredentials {
        RealDebridCredentials(kind: .apiToken, accessToken: token.trimmingCharacters(in: .whitespacesAndNewlines))
    }

    /// Eine Minute Puffer, damit ein Token nicht mitten in einer Anfrage abläuft.
    public func needsRefresh(now: Date = Date()) -> Bool {
        guard kind == .device, let expiresAt else { return false }
        return expiresAt.timeIntervalSince(now) < 60
    }

    /// Ein privater Schlüssel hat bei Real-Debrid 52 Zeichen aus Großbuchstaben und Ziffern.
    public static func looksLikeAPIToken(_ text: String) -> Bool {
        let value = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return value.count >= 20 && value.count <= 80 && value.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber) }
    }
}

/// Der Code, den der Nutzer auf real-debrid.com/device eintippt.
public struct RealDebridDeviceCode: Sendable, Hashable {
    public var deviceCode: String
    public var userCode: String
    public var interval: TimeInterval
    public var expiresAt: Date
    public var verificationURL: URL

    public init(deviceCode: String, userCode: String, interval: TimeInterval, expiresAt: Date, verificationURL: URL) {
        self.deviceCode = deviceCode
        self.userCode = userCode
        self.interval = interval
        self.expiresAt = expiresAt
        self.verificationURL = verificationURL
    }
}

/// Das Konto, wie `/user` es beschreibt.
public struct RealDebridUser: Sendable, Hashable {
    public var username: String
    public var isPremium: Bool
    public var expiration: Date?

    public init(username: String, isPremium: Bool, expiration: Date?) {
        self.username = username
        self.isPremium = isPremium
        self.expiration = expiration
    }

    /// Ganze Tage bis zum Ende von Premium, `nil` ohne Datum.
    public func premiumDaysLeft(now: Date = Date()) -> Int? {
        guard isPremium, let expiration else { return nil }
        return max(0, Int(expiration.timeIntervalSince(now) / 86_400))
    }
}

// MARK: Fehler

public enum RealDebridError: Error, Equatable, LocalizedError, Sendable {
    /// Token ungültig oder zurückgezogen. Neu verbinden.
    case badToken
    /// Kein Premium, gesperrt oder für die Aktion nicht freigegeben.
    case notPremium
    /// Der Nutzer hat den Code noch nicht bestätigt.
    case authorizationPending
    case codeExpired
    /// Die Datei liegt noch nicht bei Real-Debrid. Fortschritt in Prozent, wenn bekannt.
    case notCached(progress: Int?)
    case torrentFailed(String)
    case noVideoFile
    case tooManyRequests
    case serviceUnavailable
    case api(code: Int?, message: String)

    public var errorDescription: String? {
        switch self {
        case .badToken:
            return "Real-Debrid nimmt die Anmeldung nicht mehr an. Verbinde Real-Debrid in den Einstellungen neu."
        case .notPremium:
            return "Real-Debrid liefert Torrents nur mit Premium. Prüfe dein Konto auf real-debrid.com."
        case .authorizationPending:
            return "Der Code ist noch nicht bestätigt."
        case .codeExpired:
            return "Der Code ist abgelaufen. Fordere einen neuen an."
        case .notCached(let progress):
            let stand = progress.map { " (\($0) %)" } ?? ""
            return "Real-Debrid lädt diese Datei gerade erst herunter\(stand). Nimm solange eine Quelle mit ⚡ "
                + "oder versuch es in ein paar Minuten wieder. Der Download läuft bei Real-Debrid weiter."
        case .torrentFailed(let reason):
            return "Real-Debrid kann diesen Torrent nicht laden (\(reason)). Nimm eine andere Quelle."
        case .noVideoFile:
            return "In diesem Torrent steckt keine Videodatei. Nimm eine andere Quelle."
        case .tooManyRequests:
            return "Real-Debrid bremst gerade die Anfragen. Versuch es in einer Minute noch einmal."
        case .serviceUnavailable:
            return "Real-Debrid ist gerade nicht erreichbar. Versuch es gleich noch einmal."
        case .api(_, let message):
            return "Real-Debrid meldet: \(message)"
        }
    }

    /// Ordnet die Fehlercodes aus der API-Dokumentation zu.
    static func from(status: Int, code: Int?, message: String?) -> RealDebridError {
        switch code {
        case 8: return .badToken
        case 9, 14, 15, 20: return .notPremium
        case 5, 34: return .tooManyRequests
        case 25: return .serviceUnavailable
        case 29: return .torrentFailed("zu groß")
        case 30: return .torrentFailed("ungültig")
        case 35: return .torrentFailed("gesperrt")
        default: break
        }
        switch status {
        case 401: return .badToken
        case 403: return .notPremium
        case 429: return .tooManyRequests
        // Störungen beim Dienst sagen nichts über die Anmeldung aus.
        case 500...: return .serviceUnavailable
        default: return .api(code: code, message: message ?? "Fehler \(status)")
        }
    }
}

// MARK: Anmeldung

/// Anmeldung über den Gerätecode, wie Real-Debrid sie für quelloffene Apps vorsieht.
public struct RealDebridAuth: Sendable {
    private let http: any HTTPTransport
    private let clientID: String

    public init(http: any HTTPTransport = URLSessionTransport(), clientID: String = RealDebrid.openSourceClientID) {
        self.http = http
        self.clientID = clientID
    }

    /// Schritt 1: Code holen, den der Nutzer auf real-debrid.com/device eintippt.
    public func requestDeviceCode(now: Date = Date()) async throws -> RealDebridDeviceCode {
        var parts = URLComponents(url: RealDebrid.oauthURL.appendingPathComponent("device/code"), resolvingAgainstBaseURL: false)!
        parts.queryItems = [URLQueryItem(name: "client_id", value: clientID), URLQueryItem(name: "new_credentials", value: "yes")]
        let object = try await RealDebridHTTP.json(http, request: URLRequest(url: parts.url!))
        guard let device = object["device_code"] as? String, let user = object["user_code"] as? String else {
            throw FramesError.decoding("Gerätecode fehlt")
        }
        return RealDebridDeviceCode(
            deviceCode: device,
            userCode: user,
            interval: max(2, (object["interval"] as? NSNumber)?.doubleValue ?? 5),
            expiresAt: now.addingTimeInterval((object["expires_in"] as? NSNumber)?.doubleValue ?? 600),
            verificationURL: (object["verification_url"] as? String).flatMap(URL.init(string:)) ?? RealDebrid.deviceURL
        )
    }

    /// Schritt 2 und 3: fragt einmal nach, ob der Code bestätigt ist. Wenn ja, gibt es gleich das Token.
    /// Wirft `authorizationPending`, solange der Nutzer noch nicht bestätigt hat.
    public func poll(_ code: RealDebridDeviceCode, now: Date = Date()) async throws -> RealDebridCredentials {
        if now >= code.expiresAt { throw RealDebridError.codeExpired }
        var parts = URLComponents(url: RealDebrid.oauthURL.appendingPathComponent("device/credentials"), resolvingAgainstBaseURL: false)!
        parts.queryItems = [URLQueryItem(name: "client_id", value: clientID), URLQueryItem(name: "code", value: code.deviceCode)]
        let response = try await http.send(URLRequest(url: parts.url!))
        // Bis zur Bestätigung antwortet Real-Debrid mit einem Fehler.
        guard (200..<300).contains(response.status),
              let object = try? JSONSerialization.jsonObject(with: response.data) as? [String: Any],
              let id = object["client_id"] as? String, let secret = object["client_secret"] as? String
        else { throw RealDebridError.authorizationPending }
        return try await token(clientID: id, clientSecret: secret, code: code.deviceCode, now: now)
    }

    /// Holt mit dem Refresh-Token ein neues Zugangstoken. Wirft `badToken` nur, wenn Real-Debrid es ablehnt.
    public func refresh(_ credentials: RealDebridCredentials, now: Date = Date()) async throws -> RealDebridCredentials {
        guard credentials.kind == .device, let id = credentials.clientID, let secret = credentials.clientSecret,
              let refresh = credentials.refreshToken else { return credentials }
        var renewed = try await token(clientID: id, clientSecret: secret, code: refresh, now: now, failure: RealDebridHTTP.renewalError)
        // Kommt kein neues Refresh-Token mit, gilt das alte weiter. Ohne eines wäre nach einer Stunde Schluss.
        if renewed.refreshToken == nil { renewed.refreshToken = refresh }
        return renewed
    }

    private func token(
        clientID: String, clientSecret: String, code: String, now: Date,
        failure: (HTTPResponse) -> RealDebridError = RealDebridHTTP.error
    ) async throws -> RealDebridCredentials {
        var request = URLRequest(url: RealDebrid.oauthURL.appendingPathComponent("token"))
        request.httpMethod = "POST"
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        request.httpBody = RealDebridHTTP.form([
            ("client_id", clientID), ("client_secret", clientSecret), ("code", code), ("grant_type", RealDebrid.deviceGrant),
        ])
        let object = try await RealDebridHTTP.json(http, request: request, failure: failure)
        guard let access = object["access_token"] as? String else { throw FramesError.decoding("Token fehlt") }
        let expires = (object["expires_in"] as? NSNumber)?.doubleValue
        return RealDebridCredentials(
            kind: .device, accessToken: access, refreshToken: object["refresh_token"] as? String,
            clientID: clientID, clientSecret: clientSecret, expiresAt: expires.map { now.addingTimeInterval($0) }
        )
    }
}

// MARK: Konto und Torrents

/// Hält die Zugangsdaten, erneuert das Token rechtzeitig und meldet neue Daten zum Speichern.
public actor RealDebridAccount {
    public typealias Store = @Sendable (RealDebridCredentials) -> Void

    private var credentials: RealDebridCredentials
    private let http: any HTTPTransport
    private let auth: RealDebridAuth
    private let store: Store
    private let now: @Sendable () -> Date
    private var refreshing: Task<RealDebridCredentials, any Error>?

    public init(
        credentials: RealDebridCredentials, http: any HTTPTransport = URLSessionTransport(),
        now: @escaping @Sendable () -> Date = { Date() }, store: @escaping Store = { _ in }
    ) {
        self.credentials = credentials
        self.http = http
        self.auth = RealDebridAuth(http: http)
        self.store = store
        self.now = now
    }

    public var currentCredentials: RealDebridCredentials { credentials }

    public func user() async throws -> RealDebridUser {
        let object = try await rest("GET", "user")
        let expiration = (object["expiration"] as? String).flatMap(RealDebridHTTP.date)
        return RealDebridUser(
            username: object["username"] as? String ?? "",
            isPremium: (object["type"] as? String) == "premium",
            expiration: expiration
        )
    }

    /// Die zuletzt hinzugefügten Torrents, um vorhandene wiederzuverwenden statt neue anzulegen.
    func torrents(limit: Int = 100) async throws -> [RealDebridTorrent] {
        let list = try await restList("torrents?limit=\(limit)")
        return list.compactMap(RealDebridTorrent.init(json:))
    }

    func addMagnet(_ magnet: String) async throws -> String {
        let object = try await rest("POST", "torrents/addMagnet", form: [("magnet", magnet)])
        guard let id = object["id"] as? String else { throw FramesError.decoding("Torrent ohne id") }
        return id
    }

    func info(_ id: String) async throws -> RealDebridTorrent {
        let object = try await rest("GET", "torrents/info/\(id)")
        guard let torrent = RealDebridTorrent(json: object) else { throw FramesError.decoding("Torrent unlesbar") }
        return torrent
    }

    func selectFiles(_ id: String, files: [Int]) async throws {
        _ = try await rest("POST", "torrents/selectFiles/\(id)", form: [("files", files.map(String.init).joined(separator: ","))])
    }

    func delete(_ id: String) async {
        _ = try? await rest("DELETE", "torrents/delete/\(id)")
    }

    func unrestrict(_ link: String) async throws -> URL {
        let object = try await rest("POST", "unrestrict/link", form: [("link", link)])
        guard let download = (object["download"] as? String).flatMap(URL.init(string:)) else {
            throw FramesError.decoding("Link ohne download")
        }
        return download
    }

    // MARK: Anfragen

    private func rest(_ method: String, _ path: String, form: [(String, String)]? = nil) async throws -> [String: Any] {
        let data = try await send(method, path, form: form)
        if data.isEmpty { return [:] }
        guard let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw FramesError.decoding("Antwort ist kein Objekt")
        }
        return object
    }

    private func restList(_ path: String) async throws -> [[String: Any]] {
        let data = try await send("GET", path, form: nil)
        if data.isEmpty { return [] }
        return (try? JSONSerialization.jsonObject(with: data) as? [[String: Any]]) ?? []
    }

    private func send(_ method: String, _ path: String, form: [(String, String)]?, retried: Bool = false) async throws -> Data {
        if credentials.needsRefresh(now: now()) { try await refresh(credentials) }
        let used = credentials
        guard let url = URL(string: path, relativeTo: RealDebrid.restURL)?.absoluteURL else { throw FramesError.invalidURL(path) }
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.timeoutInterval = 20
        request.setValue("Bearer \(used.accessToken)", forHTTPHeaderField: "Authorization")
        if let form {
            request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
            request.httpBody = RealDebridHTTP.form(form)
        }
        let response = try await http.send(request)
        if (200..<300).contains(response.status) { return response.data }
        let error = RealDebridHTTP.error(response)
        // Ein abgelaufenes Token einmal erneuern und die Anfrage wiederholen.
        if error == .badToken, !retried, used.kind == .device, used.refreshToken != nil {
            try await refresh(used)
            return try await send(method, path, form: form, retried: true)
        }
        throw error
    }

    /// Erneuert nur, wenn nicht schon eine andere Anfrage dasselbe getan hat: ein Refresh-Token gilt nur einmal.
    ///
    /// Fehler gehen unverändert weiter. Auf `badToken` hin löscht die App die Verbindung, deshalb entscheidet
    /// `RealDebridHTTP.renewalError` streng, was als Ablehnung zählt.
    private func refresh(_ stale: RealDebridCredentials) async throws {
        guard credentials == stale else { return }
        if let refreshing {
            credentials = try await refreshing.value
            return
        }
        let auth = auth, moment = now()
        let task = Task { try await auth.refresh(stale, now: moment) }
        refreshing = task
        defer { refreshing = nil }
        credentials = try await task.value
        store(credentials)
    }
}

/// Ein Torrent bei Real-Debrid, wie `/torrents/info` ihn beschreibt.
struct RealDebridTorrent: Sendable, Hashable {
    struct File: Sendable, Hashable {
        var id: Int
        var path: String
        var bytes: Int64
        var selected: Bool
        var name: String { path.split(separator: "/").last.map(String.init) ?? path }
    }

    var id: String
    var hash: String
    var status: String
    var progress: Int?
    var files: [File]
    var links: [String]

    init?(json: [String: Any]) {
        guard let id = json["id"] as? String else { return nil }
        self.id = id
        hash = (json["hash"] as? String ?? "").lowercased()
        status = json["status"] as? String ?? ""
        progress = (json["progress"] as? NSNumber)?.intValue
        links = json["links"] as? [String] ?? []
        files = (json["files"] as? [[String: Any]] ?? []).compactMap { file in
            guard let id = (file["id"] as? NSNumber)?.intValue else { return nil }
            return File(
                id: id, path: file["path"] as? String ?? "",
                bytes: (file["bytes"] as? NSNumber)?.int64Value ?? 0,
                selected: (file["selected"] as? NSNumber)?.intValue == 1
            )
        }
    }

    var isReady: Bool { status == "downloaded" }
    var isWorking: Bool { ["queued", "downloading", "compressing", "uploading", "magnet_conversion"].contains(status) }
    var hasFailed: Bool { ["magnet_error", "error", "virus", "dead"].contains(status) }

    /// Der Link zur Datei. Real-Debrid gibt einen Link je gewählter Datei aus, in der Reihenfolge der Datei-ids.
    func link(for fileID: Int) -> String? {
        let selected = files.filter(\.selected).map(\.id).sorted()
        guard let index = selected.firstIndex(of: fileID), index < links.count else {
            // Ältere Torrents mit nur einem Link: der gehört zur einzigen Datei.
            return links.count == 1 ? links[0] : nil
        }
        return links[index]
    }
}

// MARK: Kleinkram

enum RealDebridHTTP {
    static func form(_ fields: [(String, String)]) -> Data {
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._~")
        let body = fields.map { name, value in
            "\(name)=\(value.addingPercentEncoding(withAllowedCharacters: allowed) ?? value)"
        }.joined(separator: "&")
        return Data(body.utf8)
    }

    static func json(
        _ http: any HTTPTransport, request: URLRequest, failure: (HTTPResponse) -> RealDebridError = error
    ) async throws -> [String: Any] {
        var request = request
        request.timeoutInterval = 20
        let response = try await http.send(request)
        guard (200..<300).contains(response.status) else { throw failure(response) }
        guard let object = try? JSONSerialization.jsonObject(with: response.data) as? [String: Any] else {
            throw FramesError.decoding("Antwort ist kein Objekt")
        }
        return object
    }

    static func error(_ response: HTTPResponse) -> RealDebridError {
        let object = (try? JSONSerialization.jsonObject(with: response.data)) as? [String: Any]
        return RealDebridError.from(
            status: response.status,
            code: (object?["error_code"] as? NSNumber)?.intValue,
            message: object?["error"] as? String
        )
    }

    /// Der Fehler beim Erneuern des Tokens. `badToken` nur, wenn Real-Debrid das Refresh-Token selbst ablehnt.
    ///
    /// Unbekannte Zugangsdaten beantwortet Real-Debrid hier mit 400 und Code 2, dazu kommen 8 (Token ungültig) und
    /// 9 (Zugriff verweigert). Zeitüberschreitungen, 5xx und Sperrseiten von Proxys oder WLAN-Portalen, die kein
    /// JSON liefern, sagen nichts über die Anmeldung aus.
    static func renewalError(_ response: HTTPResponse) -> RealDebridError {
        if [400, 401, 403].contains(response.status),
           let object = (try? JSONSerialization.jsonObject(with: response.data)) as? [String: Any],
           [nil, 2, 8, 9].contains((object["error_code"] as? NSNumber)?.intValue) {
            return .badToken
        }
        let other = error(response)
        return other == .badToken ? .serviceUnavailable : other
    }

    static func date(_ text: String) -> Date? {
        let withFraction = ISO8601DateFormatter()
        withFraction.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return withFraction.date(from: text) ?? ISO8601DateFormatter().date(from: text)
    }
}
