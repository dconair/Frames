import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Zugang zu Spotify, um Songs aus dem X-Ray in „Lieblingssongs“ zu legen.
///
/// Spotify gibt keinen allgemeinen Schlüssel für Apps wie Frames heraus. Jeder legt im Spotify-Dashboard
/// eine eigene App an und trägt deren Client-ID in Frames ein. Die Anmeldung läuft mit PKCE, ohne Geheimnis in der App.
/// Als Rücksprungadresse erlaubt Spotify nur HTTPS oder die eigene Maschine, deshalb nimmt Frames
/// den Code über eine kurz geöffnete Adresse auf 127.0.0.1 entgegen.
public struct SpotifyToken: Codable, Sendable, Hashable {
    public var accessToken: String
    public var refreshToken: String?
    public var expiresAt: Date

    public init(accessToken: String, refreshToken: String?, expiresAt: Date) {
        self.accessToken = accessToken
        self.refreshToken = refreshToken
        self.expiresAt = expiresAt
    }

    public var isExpired: Bool { expiresAt.timeIntervalSinceNow < 60 }
}

public struct SpotifyTrack: Sendable, Hashable {
    public var uri: String
    public var name: String
    public var artist: String
    public var link: URL?
    /// Name und Cover des Albums, auf dem der Song ursprünglich erschien.
    public var album: String?
    public var cover: URL?
}

/// Wohin ein Song aus dem X-Ray kommt.
public enum SpotifyDestination: String, Codable, Sendable, CaseIterable {
    /// Eine eigene Playlist „Frames“, wie Shazam es macht. Wird beim ersten Song angelegt.
    case playlist
    /// „Lieblingssongs“ des Kontos.
    case liked
}

public struct SpotifyClient: Sendable {
    public static let port: UInt16 = 43821
    public static let redirectURI = "http://127.0.0.1:43821/spotify"
    public static let scopes = "user-library-modify user-library-read playlist-modify-private playlist-modify-public"
    public static let playlistName = "Frames"

    public let clientId: String
    private let transport: HTTPTransport

    public init(clientId: String, transport: HTTPTransport = URLSessionTransport()) {
        self.clientId = clientId.trimmingCharacters(in: .whitespacesAndNewlines)
        self.transport = transport
    }

    /// Spotify-Client-IDs sind 32 Zeichen aus Ziffern und a bis f.
    public static func isValidClientId(_ text: String) -> Bool {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.count == 32 && trimmed.allSatisfy { $0.isHexDigit }
    }

    // MARK: Anmeldung

    public func authorizeURL(codeChallenge: String, state: String) -> URL {
        var components = URLComponents(string: "https://accounts.spotify.com/authorize")!
        components.queryItems = [
            URLQueryItem(name: "client_id", value: clientId),
            URLQueryItem(name: "response_type", value: "code"),
            URLQueryItem(name: "redirect_uri", value: Self.redirectURI),
            URLQueryItem(name: "code_challenge_method", value: "S256"),
            URLQueryItem(name: "code_challenge", value: codeChallenge),
            URLQueryItem(name: "scope", value: Self.scopes),
            URLQueryItem(name: "state", value: state),
        ]
        return components.url!
    }

    /// Liest Code oder Fehler aus der Rücksprungadresse, etwa „/spotify?code=…&state=…“.
    public static func callback(from target: String, expectedState: String) -> Result<String, FramesError> {
        guard let components = URLComponents(string: target.hasPrefix("http") ? target : "http://127.0.0.1" + target) else {
            return .failure(.invalidURL(target))
        }
        let items = Dictionary((components.queryItems ?? []).map { ($0.name, $0.value ?? "") }) { a, _ in a }
        if let error = items["error"] {
            return .failure(.api(code: nil, message: error == "access_denied" ? "Spotify-Anmeldung abgebrochen." : "Spotify meldet: \(error)"))
        }
        guard items["state"] == expectedState else {
            return .failure(.api(code: nil, message: "Die Antwort von Spotify passt nicht zu dieser Anmeldung."))
        }
        guard let code = items["code"], !code.isEmpty else {
            return .failure(.api(code: nil, message: "Spotify hat keinen Code geschickt."))
        }
        return .success(code)
    }

    public func exchange(code: String, verifier: String) async throws -> SpotifyToken {
        try await token([
            "grant_type": "authorization_code",
            "code": code,
            "redirect_uri": Self.redirectURI,
            "client_id": clientId,
            "code_verifier": verifier,
        ], previousRefresh: nil)
    }

    public func refresh(_ token: SpotifyToken) async throws -> SpotifyToken {
        guard let refreshToken = token.refreshToken else { throw FramesError.notLoggedIn }
        return try await self.token([
            "grant_type": "refresh_token",
            "refresh_token": refreshToken,
            "client_id": clientId,
        ], previousRefresh: refreshToken)
    }

    private func token(_ form: [String: String], previousRefresh: String?) async throws -> SpotifyToken {
        var request = URLRequest(url: URL(string: "https://accounts.spotify.com/api/token")!)
        request.httpMethod = "POST"
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        request.httpBody = Data(Self.formEncode(form).utf8)
        let response = try await transport.send(request)
        guard (200..<300).contains(response.status) else {
            if response.status == 400 { throw FramesError.notLoggedIn }
            throw FramesError.http(response.status)
        }
        let decoded = try decodeJSON(TokenResponse.self, from: response.data)
        return SpotifyToken(
            accessToken: decoded.access_token,
            refreshToken: decoded.refresh_token ?? previousRefresh,
            expiresAt: Date().addingTimeInterval(TimeInterval(decoded.expires_in ?? 3600))
        )
    }

    // MARK: Songs

    /// Der beste Treffer für Titel und Künstler, oder nil. Lieber kein Treffer als ein falscher Song in der Playlist.
    public func findTrack(title: String, artist: String, token: SpotifyToken) async throws -> SpotifyTrack? {
        // Erst genau nach Titel und Künstler. Spotify schreibt manche Namen anders als MusicBrainz,
        // deshalb danach noch einmal frei, dann muss aber auch der Künstler passen.
        let strict = try await search(Self.searchQuery(title: title, artist: artist), token: token)
        if let found = Self.bestMatch(in: strict, title: title, artist: artist, needsArtist: false) { return found }
        let loose = try await search("\(Self.cleanTitle(title)) \(artist)".trimmingCharacters(in: .whitespaces), token: token)
        return Self.bestMatch(in: loose, title: title, artist: artist, needsArtist: !artist.isEmpty)
    }

    private func search(_ query: String, token: SpotifyToken) async throws -> [SearchResponse.Item] {
        var components = URLComponents(string: "https://api.spotify.com/v1/search")!
        components.queryItems = [
            URLQueryItem(name: "q", value: query),
            URLQueryItem(name: "type", value: "track"),
            URLQueryItem(name: "limit", value: "5"),
        ]
        var request = URLRequest(url: components.url!)
        request.setValue("Bearer \(token.accessToken)", forHTTPHeaderField: "Authorization")
        let response = try await transport.send(request)
        try Self.check(response)
        return try decodeJSON(SearchResponse.self, from: response.data).tracks?.items ?? []
    }

    /// Der Titel muss stimmen. Gleicht auch der Künstler, geht dieser Treffer vor, danach zählt die Reihenfolge von Spotify.
    private static func bestMatch(
        in items: [SearchResponse.Item], title: String, artist: String, needsArtist: Bool
    ) -> SpotifyTrack? {
        let wanted = normalizedName(cleanTitle(title))
        guard !wanted.isEmpty else { return nil }
        let wantedArtist = " \(normalizedName(artist)) "
        func sameArtist(_ item: SearchResponse.Item) -> Bool {
            item.artists.contains {
                let name = " \(normalizedName($0.name)) "
                return name.count > 2 && (wantedArtist.contains(name) || (wantedArtist.count > 2 && name.contains(wantedArtist)))
            }
        }
        let sameTitle = items.filter {
            let name = normalizedName($0.name)
            return name == wanted || name.hasPrefix(wanted + " ")
        }
        let best = sameTitle.first(where: sameArtist) ?? (needsArtist ? nil : sameTitle.first)
        return best.map {
            SpotifyTrack(
                uri: $0.uri, name: $0.name, artist: $0.artists.map(\.name).joined(separator: ", "),
                link: $0.external_urls?.spotify.flatMap(URL.init(string:)),
                album: $0.album?.name,
                cover: $0.album?.coverURL
            )
        }
    }

    /// Legt die Songs in „Lieblingssongs“ des angemeldeten Kontos.
    public func save(uris: [String], token: SpotifyToken) async throws {
        var components = URLComponents(string: "https://api.spotify.com/v1/me/library")!
        components.queryItems = [URLQueryItem(name: "uris", value: uris.prefix(40).joined(separator: ","))]
        var request = URLRequest(url: components.url!)
        request.httpMethod = "PUT"
        request.setValue("Bearer \(token.accessToken)", forHTTPHeaderField: "Authorization")
        let response = try await transport.send(request)
        try Self.check(response)
    }

    /// Legt die private Playlist „Frames“ an und gibt ihre id zurück.
    public func createPlaylist(token: SpotifyToken) async throws -> String {
        var request = URLRequest(url: URL(string: "https://api.spotify.com/v1/me/playlists")!)
        request.httpMethod = "POST"
        request.setValue("Bearer \(token.accessToken)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONSerialization.data(withJSONObject: [
            "name": Self.playlistName,
            "public": false,
            "description": "Songs aus dem X-Ray von Frames",
        ])
        let response = try await transport.send(request)
        try Self.check(response)
        return try decodeJSON(PlaylistResponse.self, from: response.data).id
    }

    /// Hängt Songs an eine Playlist an. Wurde die Playlist gelöscht, kommt `playlistMissing`.
    public func add(uris: [String], toPlaylist playlistId: String, token: SpotifyToken) async throws {
        let id = playlistId.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? playlistId
        var request = URLRequest(url: URL(string: "https://api.spotify.com/v1/playlists/\(id)/items")!)
        request.httpMethod = "POST"
        request.setValue("Bearer \(token.accessToken)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONSerialization.data(withJSONObject: ["uris": Array(uris.prefix(100))])
        let response = try await transport.send(request)
        if response.status == 404 { throw SpotifyError.playlistMissing }
        try Self.check(response)
    }

    // MARK: Ohne Anmeldung

    /// Öffnet die Suche in Spotify. Auf dem iPhone springt der Link direkt in die Spotify-App.
    public static func searchLink(title: String, artist: String) -> URL {
        let term = "\(title) \(artist)".trimmingCharacters(in: .whitespaces)
        let encoded = term.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed.subtracting(CharacterSet(charactersIn: "/?#"))) ?? ""
        return URL(string: "https://open.spotify.com/search/\(encoded)")!
    }

    static func searchQuery(title: String, artist: String) -> String {
        let clean = cleanTitle(title)
        let firstArtist = artist.components(separatedBy: CharacterSet(charactersIn: ",&")).first?
            .replacingOccurrences(of: " feat.", with: "")
            .trimmingCharacters(in: .whitespaces) ?? artist
        return firstArtist.isEmpty ? "track:\(clean)" : "track:\(clean) artist:\(firstArtist)"
    }

    /// Zusätze wie „(From "Oppenheimer")“ oder „- Remastered“ verwirren die Suche.
    static func cleanTitle(_ title: String) -> String {
        var clean = title
        for marker in [" (", " [", " - "] {
            if let range = clean.range(of: marker) { clean = String(clean[..<range.lowerBound]) }
        }
        return clean
    }

    static func formEncode(_ form: [String: String]) -> String {
        var allowed = CharacterSet.alphanumerics
        allowed.insert(charactersIn: "-._~")
        return form.sorted { $0.key < $1.key }
            .map { "\($0.key)=\($0.value.addingPercentEncoding(withAllowedCharacters: allowed) ?? "")" }
            .joined(separator: "&")
    }

    private static func check(_ response: HTTPResponse) throws {
        switch response.status {
        case 200..<300: return
        case 401: throw FramesError.notLoggedIn
        case 403:
            throw FramesError.api(code: 403, message: "Spotify lässt dieses Konto nicht zu. Ist es in deiner Spotify-App unter „User Management“ eingetragen?")
        default: throw FramesError.http(response.status)
        }
    }
}

// MARK: Antworten von Spotify

private struct TokenResponse: Decodable {
    let access_token: String
    let refresh_token: String?
    let expires_in: Int?
}

public enum SpotifyError: Error, Equatable {
    case playlistMissing
}

private struct PlaylistResponse: Decodable {
    let id: String
}

private struct SearchResponse: Decodable {
    struct Page: Decodable { let items: [Item] }
    struct Item: Decodable {
        let uri: String
        let name: String
        let artists: [Artist]
        let external_urls: Links?
        let album: Album?
    }
    struct Album: Decodable {
        let name: String?
        let images: [Image]?

        /// Das kleinste Bild ab 200 Pixel, sonst das größte.
        var coverURL: URL? {
            let sorted = (images ?? []).sorted { ($0.width ?? 0) < ($1.width ?? 0) }
            let pick = sorted.first { ($0.width ?? 0) >= 200 } ?? sorted.last
            return pick.flatMap { URL(string: $0.url) }
        }
    }
    struct Image: Decodable {
        let url: String
        let width: Int?
    }
    struct Artist: Decodable { let name: String }
    struct Links: Decodable { let spotify: String? }
    let tracks: Page?
}
