import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Bilder zu einem Titel: Logo (Schriftzug mit transparentem Grund), breites Hintergrundbild, Poster.
///
/// Grundlage sind die Angaben der Addons. Fehlen sie, springt Metahub ein, das Bildarchiv hinter Cinemeta,
/// das Logos und Hintergründe aus TMDB und fanart.tv nach IMDb-Nummer ausliefert, ohne Schlüssel.
/// Mit einem eigenen TMDB-Schlüssel holt Frames wie Jellyfin zusätzlich deutsche Logos und Hintergründe ohne Text.
public struct Artwork: Sendable, Hashable {
    public var logo: URL?
    public var background: URL?
    public var poster: URL?
    /// Breites Bild für Kacheln. Meist ein Szenenbild, sonst der Hintergrund.
    public var landscape: URL?

    public init(logo: URL? = nil, background: URL? = nil, poster: URL? = nil, landscape: URL? = nil) {
        self.logo = logo
        self.background = background
        self.poster = poster
        self.landscape = landscape
    }

    /// Was ohne Netzanfrage bekannt ist: Angaben des Addons, sonst Metahub über die IMDb-Nummer.
    public static func basic(id: String, logo: URL?, background: URL?, poster: URL?) -> Artwork {
        let imdb = imdbID(from: id)
        return Artwork(
            logo: logo ?? imdb.map { Metahub.url(.logo, size: .medium, imdbID: $0) },
            background: background ?? imdb.map { Metahub.url(.background, size: .large, imdbID: $0) },
            poster: poster ?? imdb.map { Metahub.url(.poster, size: .medium, imdbID: $0) },
            landscape: background ?? imdb.map { Metahub.url(.background, size: .medium, imdbID: $0) }
        )
    }

    public static func basic(for meta: Meta) -> Artwork {
        basic(id: meta.id, logo: meta.logo, background: meta.background, poster: meta.poster)
    }

    /// `tt0903747` aus `tt0903747`, `tt0903747:1:2` oder nichts bei anderen ids.
    public static func imdbID(from id: String) -> String? {
        let head = id.split(separator: ":").first.map(String.init) ?? id
        guard head.hasPrefix("tt"), head.count > 3, head.dropFirst(2).allSatisfy(\.isNumber) else { return nil }
        return head
    }
}

/// Bildadressen von Metahub. Liefert für unbekannte Titel einen Fehler, den die Oberfläche als „kein Bild“ nimmt.
public enum Metahub {
    public enum Kind: String, Sendable { case logo, background, poster }
    public enum Size: String, Sendable { case small, medium, large }

    public static func url(_ kind: Kind, size: Size, imdbID: String) -> URL {
        URL(string: "https://images.metahub.space/\(kind.rawValue)/\(size.rawValue)/\(imdbID)/img")!
    }
}

// MARK: TMDB

/// Optionaler Abgleich mit TMDB, wie Jellyfin ihn macht: Logo in der eigenen Sprache, Hintergrund ohne Schrift.
/// Braucht einen kostenlosen Schlüssel (API-Key v3 oder Lesetoken v4) von themoviedb.org.
public struct TMDBArtwork: Sendable {
    public static let imageBase = "https://image.tmdb.org/t/p/"
    private let key: String
    private let http: any HTTPTransport
    private let language: String

    public init(key: String, language: String = "de", http: any HTTPTransport = URLSessionTransport()) {
        self.key = key.trimmingCharacters(in: .whitespacesAndNewlines)
        self.language = language
        self.http = http
    }

    /// Ein v4-Lesetoken ist ein langes JWT, ein v3-Schlüssel 32 Zeichen.
    var isBearer: Bool { key.count > 40 }

    private func request(_ path: String, _ query: [(String, String)]) -> URLRequest {
        var parts = URLComponents(string: "https://api.themoviedb.org/3/\(path)")!
        var items = query.map { URLQueryItem(name: $0.0, value: $0.1) }
        if !isBearer { items.append(URLQueryItem(name: "api_key", value: key)) }
        parts.queryItems = items
        var request = URLRequest(url: parts.url!)
        request.timeoutInterval = 12
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if isBearer { request.setValue("Bearer \(key)", forHTTPHeaderField: "Authorization") }
        return request
    }

    private func object(_ request: URLRequest) async throws -> [String: Any] {
        let response = try await http.send(request)
        guard (200..<300).contains(response.status),
              let object = try JSONSerialization.jsonObject(with: response.data) as? [String: Any] else {
            throw FramesError.http(response.status)
        }
        return object
    }

    /// Bilder zu einer IMDb-Nummer. `nil`, wenn TMDB den Titel nicht kennt.
    public func artwork(imdbID: String, series: Bool) async throws -> Artwork? {
        let found = try await object(request("find/\(imdbID)", [("external_source", "imdb_id")]))
        let results = (found[series ? "tv_results" : "movie_results"] as? [[String: Any]])
            ?? (found[series ? "movie_results" : "tv_results"] as? [[String: Any]]) ?? []
        guard let id = results.first?["id"] as? Int else { return nil }
        let images = try await object(request(
            "\(series ? "tv" : "movie")/\(id)/images", [("include_image_language", "\(language),en,null")]
        ))
        return Self.pick(images, language: language)
    }

    /// Logo: eigene Sprache vor Englisch vor ohne Sprache, je Gruppe das beliebteste.
    /// Hintergrund: ohne Text (Sprache `null`) vor allem anderen.
    static func pick(_ images: [String: Any], language: String) -> Artwork {
        func best(_ list: [[String: Any]], order: [String?]) -> String? {
            for wanted in order {
                let matching = list.filter { ($0["iso_639_1"] as? String) == wanted }
                if let top = matching.max(by: { score($0) < score($1) }), let path = top["file_path"] as? String { return path }
            }
            return list.max(by: { score($0) < score($1) })?["file_path"] as? String
        }
        func score(_ entry: [String: Any]) -> Double {
            (entry["vote_average"] as? Double ?? 0) * 10 + Double(entry["vote_count"] as? Int ?? 0)
        }
        let logos = images["logos"] as? [[String: Any]] ?? []
        let backdrops = images["backdrops"] as? [[String: Any]] ?? []
        let posters = images["posters"] as? [[String: Any]] ?? []
        // SVG-Logos kann die Oberfläche nicht zeichnen.
        let logo = best(logos.filter { ($0["file_path"] as? String)?.hasSuffix(".svg") == false }, order: [language, "en", nil])
        let backdrop = best(backdrops, order: [nil, language, "en"])
        let poster = best(posters, order: [language, "en", nil])
        return Artwork(
            logo: logo.flatMap { URL(string: imageBase + "w780" + $0) },
            background: backdrop.flatMap { URL(string: imageBase + "original" + $0) },
            poster: poster.flatMap { URL(string: imageBase + "w500" + $0) },
            landscape: backdrop.flatMap { URL(string: imageBase + "w1280" + $0) }
        )
    }
}
