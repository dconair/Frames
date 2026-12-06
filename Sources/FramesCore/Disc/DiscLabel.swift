import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Alles, was auf Hülle und Disc gedruckt wird, wenn der Player pausiert.
///
/// Frames zeichnet beides selbst aus einer festen Vorlage. Die Felder kommen aus mehreren Quellen,
/// jede füllt nur, was noch fehlt: zuerst das Addon (Cinemeta), dann TMDB (mit eigenem Schlüssel),
/// dann Wikidata (frei, ohne Schlüssel). Echte Disc-Bilder liefert fanart.tv (mit eigenem Schlüssel).
/// Was keine Quelle kennt, bleibt leer und wird auf Hülle und Disc einfach weggelassen.
public struct DiscLabel: Sendable, Hashable {
    public struct Credit: Sendable, Hashable {
        public var role: Role
        public var names: [String]

        public init(role: Role, names: [String]) {
            self.role = role
            self.names = names
        }
    }

    /// Reihenfolge wie im Abspannblock eines Filmplakats.
    public enum Role: String, Sendable, Hashable, CaseIterable {
        case music, camera, editor, writer, producer, creator, director

        public var label: String {
            switch self {
            case .music: return "MUSIK"
            case .camera: return "KAMERA"
            case .editor: return "SCHNITT"
            case .writer: return "DREHBUCH"
            case .producer: return "PRODUZIERT VON"
            case .creator: return "IDEE"
            case .director: return "REGIE"
            }
        }
    }

    public var title: String
    /// Bei Serien die Staffel der laufenden Folge.
    public var season: Int?
    public var year: String?
    public var runtimeMinutes: Int?
    /// Altersfreigabe, nur die Zahl: „12“.
    public var rating: String?
    public var studio: String?
    public var tagline: String?
    public var cast: [String]
    public var director: String?
    public var credits: [Credit]
    public var poster: URL?
    public var logo: URL?
    /// Szenenbild ohne Schrift. Darauf steht der Aufdruck der Disc, damit der Titel nicht doppelt erscheint.
    public var backdrop: URL?
    /// Eingescanntes Disc-Bild von fanart.tv, rund mit durchsichtigem Loch.
    public var discArt: URL?
    /// Welche Quellen beigetragen haben, in dieser Reihenfolge.
    public var sources: [String]

    public init(
        title: String, season: Int? = nil, year: String? = nil, runtimeMinutes: Int? = nil, rating: String? = nil,
        studio: String? = nil, tagline: String? = nil, cast: [String] = [], director: String? = nil,
        credits: [Credit] = [], poster: URL? = nil, logo: URL? = nil, backdrop: URL? = nil, discArt: URL? = nil,
        sources: [String] = []
    ) {
        self.title = title
        self.season = season
        self.year = year
        self.runtimeMinutes = runtimeMinutes
        self.rating = rating
        self.studio = studio
        self.tagline = tagline
        self.cast = cast
        self.director = director
        self.credits = credits
        self.poster = poster
        self.logo = logo
        self.backdrop = backdrop
        self.discArt = discArt
        self.sources = sources
    }

    /// Übernimmt aus `other`, was hier noch fehlt. Vorhandenes bleibt, die Rollen im Abspann werden ergänzt.
    public func filling(from other: DiscLabel, source: String) -> DiscLabel {
        var copy = self
        var used = false
        func take<T>(_ path: WritableKeyPath<DiscLabel, T?>) {
            if copy[keyPath: path] == nil, let value = other[keyPath: path] {
                copy[keyPath: path] = value
                used = true
            }
        }
        take(\.year)
        take(\.runtimeMinutes)
        take(\.rating)
        take(\.studio)
        take(\.tagline)
        take(\.director)
        take(\.poster)
        take(\.logo)
        take(\.backdrop)
        take(\.discArt)
        if copy.cast.isEmpty, !other.cast.isEmpty {
            copy.cast = other.cast
            used = true
        }
        for credit in other.credits where !credit.names.isEmpty && !copy.credits.contains(where: { $0.role == credit.role }) {
            copy.credits.append(credit)
            used = true
        }
        copy.credits.sort { Role.allCases.firstIndex(of: $0.role)! < Role.allCases.firstIndex(of: $1.role)! }
        if used, !copy.sources.contains(source) { copy.sources.append(source) }
        return copy
    }

    /// „FSK 12“, „ab 12“, „12“ → „12“. Andere Systeme („PG-13“, „TV-MA“) bleiben, wie sie sind.
    public static func normalizedRating(_ raw: String?) -> String? {
        guard let raw = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else { return nil }
        let upper = raw.uppercased()
        if upper.hasPrefix("FSK") || upper.hasPrefix("AB ") || upper.allSatisfy({ $0.isNumber }) {
            let digits = upper.filter(\.isNumber)
            return digits.isEmpty ? nil : String(Int(digits) ?? 0)
        }
        return raw
    }

    /// Laufzeit aus Angaben wie „158 min“, „2h 38min“ oder „158“.
    public static func minutes(from runtime: String?) -> Int? {
        guard let runtime = runtime?.lowercased(), !runtime.isEmpty else { return nil }
        let numbers = runtime.split(whereSeparator: { !$0.isNumber }).compactMap { Int($0) }
        if runtime.contains("h"), numbers.count >= 2 { return numbers[0] * 60 + numbers[1] }
        if runtime.contains("h"), numbers.count == 1, !runtime.contains("m") { return numbers[0] * 60 }
        return numbers.first
    }
}

/// Was der Player über den laufenden Titel weiß. Daraus entsteht der Grundstock der Beschriftung.
public struct DiscRequest: Sendable, Hashable {
    public var metaId: String
    public var isSeries: Bool
    public var title: String
    public var season: Int?
    public var year: String?
    public var runtime: String?
    public var cast: [String]
    public var directors: [String]
    public var poster: URL?
    public var logo: URL?
    public var backdrop: URL?

    public init(
        metaId: String, isSeries: Bool, title: String, season: Int? = nil, year: String? = nil, runtime: String? = nil,
        cast: [String] = [], directors: [String] = [], poster: URL? = nil, logo: URL? = nil, backdrop: URL? = nil
    ) {
        self.metaId = metaId
        self.isSeries = isSeries
        self.title = title
        self.season = season
        self.year = year
        self.runtime = runtime
        self.cast = cast
        self.directors = directors
        self.poster = poster
        self.logo = logo
        self.backdrop = backdrop
    }

    var imdbID: String? { Artwork.imdbID(from: metaId) }

    /// Was das Addon und Metahub schon mitbringen, ganz ohne Anfrage.
    public var base: DiscLabel {
        let art = Artwork.basic(id: metaId, logo: logo, background: backdrop, poster: poster)
        return DiscLabel(
            title: title, season: season, year: year.map { String($0.prefix(4)) },
            runtimeMinutes: DiscLabel.minutes(from: runtime), cast: Array(cast.prefix(4)),
            director: directors.first, poster: art.poster, logo: art.logo, backdrop: art.background, sources: ["Addon"]
        )
    }
}

/// Holt die Beschriftung aus allen Quellen und merkt sich das Ergebnis für die Sitzung.
public actor DiscLabelService {
    public struct Keys: Sendable, Hashable {
        public var tmdb: String?
        public var fanart: String?

        public init(tmdb: String? = nil, fanart: String? = nil) {
            self.tmdb = tmdb?.nilIfBlank
            self.fanart = fanart?.nilIfBlank
        }
    }

    private let http: any HTTPTransport
    /// Was die Quellen geliefert haben. Gemerkt wird nur das, nicht die fertige Beschriftung: kommt die Seite
    /// des Titels später (Poster, Regie), wird mit den gemerkten Antworten neu zusammengesetzt.
    private var answers: [String: Answers] = [:]
    /// Läuft für denselben Titel schon eine Abfrage, wartet ein zweiter Aufruf auf deren Ergebnis.
    private var running: [String: Task<Answers, Never>] = [:]

    private struct Answers: Sendable {
        var tmdb: DiscLabel?
        var wiki: DiscLabel?
        var disc: URL?
        var isEmpty: Bool { tmdb == nil && wiki == nil && disc == nil }
    }

    public init(http: any HTTPTransport = URLSessionTransport()) {
        self.http = http
    }

    public func label(for request: DiscRequest, keys: Keys, useWikidata: Bool = true) async -> DiscLabel {
        guard let imdb = request.imdbID else { return request.base }
        let cacheKey = "\(imdb)|\(request.isSeries)|\(request.season ?? -1)|\(keys.tmdb != nil)|\(keys.fanart != nil)|\(useWikidata)"
        let found: Answers
        if let cached = answers[cacheKey] {
            found = cached
        } else if let pending = running[cacheKey] {
            found = await pending.value
        } else {
            let http = http
            let task = Task { await Self.ask(imdb: imdb, request: request, keys: keys, useWikidata: useWikidata, http: http) }
            running[cacheKey] = task
            found = await task.value
            running[cacheKey] = nil
            // Kam gar nichts zurück (etwa ohne Netz), wird es beim nächsten Mal wieder versucht.
            if !found.isEmpty { answers[cacheKey] = found }
        }
        return Self.compose(request.base, found, season: request.season)
    }

    private static func ask(imdb: String, request: DiscRequest, keys: Keys, useWikidata: Bool, http: any HTTPTransport) async -> Answers {
        async let tmdb: DiscLabel? = {
            guard let key = keys.tmdb else { return nil }
            return try? await TMDBDiscSource(key: key, http: http).label(imdbID: imdb, series: request.isSeries, season: request.season)
        }()
        async let wiki: DiscLabel? = {
            guard useWikidata else { return nil }
            return try? await WikidataDiscSource(http: http).label(imdbID: imdb, series: request.isSeries)
        }()
        async let fanart: URL? = {
            guard let key = keys.fanart, !request.isSeries else { return nil }
            return try? await FanartDiscSource(key: key, http: http).discArt(imdbID: imdb)
        }()
        let (fromTMDB, fromWiki, disc) = await (tmdb, wiki, fanart)
        return Answers(tmdb: fromTMDB, wiki: fromWiki, disc: disc)
    }

    private static func compose(_ base: DiscLabel, _ found: Answers, season: Int?) -> DiscLabel {
        var label = base
        if let fromTMDB = found.tmdb {
            // TMDB kennt Staffelposter und deutsche Logos: die gehen vor die Angaben des Addons.
            if season != nil, let poster = fromTMDB.poster { label.poster = poster }
            if let logo = fromTMDB.logo { label.logo = logo }
            if let backdrop = fromTMDB.backdrop { label.backdrop = backdrop }
            label = label.filling(from: fromTMDB, source: "TMDB")
        }
        if let fromWiki = found.wiki { label = label.filling(from: fromWiki, source: "Wikidata") }
        if let disc = found.disc {
            label.discArt = disc
            label.sources.append("fanart.tv")
        }
        return label
    }
}

extension String {
    var nilIfBlank: String? {
        let trimmed = trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }
}

// MARK: TMDB

/// Freigabe, Studio, Slogan und Abspann von TMDB. Braucht denselben Schlüssel wie die Bilder.
struct TMDBDiscSource: Sendable {
    let key: String
    let http: any HTTPTransport
    var language = "de"

    private var isBearer: Bool { key.count > 40 }

    private func request(_ path: String, _ query: [(String, String)] = []) -> URLRequest {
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

    func label(imdbID: String, series: Bool, season: Int?) async throws -> DiscLabel? {
        let found = try await object(request("find/\(imdbID)", [("external_source", "imdb_id")]))
        let results = found[series ? "tv_results" : "movie_results"] as? [[String: Any]] ?? []
        guard let id = results.first?["id"] as? Int else { return nil }
        let extra = series ? "content_ratings,images" : "release_dates,credits,images"
        let details = try await object(request(
            "\(series ? "tv" : "movie")/\(id)",
            [("language", language), ("append_to_response", extra), ("include_image_language", "\(language),en,null")]
        ))
        var label = series ? Self.parseSeries(details, language: language) : Self.parseMovie(details, language: language)
        if series, let season,
           let seasonDetails = try? await object(request("tv/\(id)/season/\(season)", [("language", language)])),
           let path = seasonDetails["poster_path"] as? String {
            label.poster = URL(string: TMDBArtwork.imageBase + "w500" + path)
        }
        return label
    }

    static func parseMovie(_ json: [String: Any], language: String = "de") -> DiscLabel {
        var label = common(json, language: language)
        label.year = (json["release_date"] as? String).map { String($0.prefix(4)) }?.nilIfBlank
        label.runtimeMinutes = (json["runtime"] as? Int).flatMap { $0 > 0 ? $0 : nil }
        if let dates = (json["release_dates"] as? [String: Any])?["results"] as? [[String: Any]] {
            let country = language == "de" ? "DE" : language.uppercased()
            let entry = dates.first { ($0["iso_3166_1"] as? String) == country }
            let certificates = (entry?["release_dates"] as? [[String: Any]] ?? []).compactMap { ($0["certification"] as? String)?.nilIfBlank }
            label.rating = DiscLabel.normalizedRating(certificates.first)
        }
        let crew = (json["credits"] as? [String: Any])?["crew"] as? [[String: Any]] ?? []
        func names(_ jobs: Set<String>) -> [String] {
            var seen: [String] = []
            for member in crew {
                guard let job = member["job"] as? String, jobs.contains(job), let name = member["name"] as? String else { continue }
                if !seen.contains(name) { seen.append(name) }
            }
            return Array(seen.prefix(2))
        }
        let roles: [(DiscLabel.Role, Set<String>)] = [
            (.music, ["Original Music Composer", "Music"]), (.camera, ["Director of Photography"]),
            (.editor, ["Editor"]), (.writer, ["Screenplay", "Writer"]), (.producer, ["Producer"]), (.director, ["Director"]),
        ]
        label.credits = roles.map { DiscLabel.Credit(role: $0.0, names: names($0.1)) }.filter { !$0.names.isEmpty }
        label.director = names(["Director"]).first
        let cast = (json["credits"] as? [String: Any])?["cast"] as? [[String: Any]] ?? []
        label.cast = cast.prefix(4).compactMap { $0["name"] as? String }
        return label
    }

    static func parseSeries(_ json: [String: Any], language: String = "de") -> DiscLabel {
        var label = common(json, language: language)
        label.year = (json["first_air_date"] as? String).map { String($0.prefix(4)) }?.nilIfBlank
        label.runtimeMinutes = (json["episode_run_time"] as? [Int])?.first
        if let ratings = (json["content_ratings"] as? [String: Any])?["results"] as? [[String: Any]] {
            let country = language == "de" ? "DE" : language.uppercased()
            label.rating = DiscLabel.normalizedRating(ratings.first { ($0["iso_3166_1"] as? String) == country }?["rating"] as? String)
        }
        let creators = (json["created_by"] as? [[String: Any]] ?? []).compactMap { $0["name"] as? String }
        if !creators.isEmpty { label.credits = [DiscLabel.Credit(role: .creator, names: Array(creators.prefix(2)))] }
        if label.studio == nil {
            label.studio = ((json["networks"] as? [[String: Any]])?.first?["name"] as? String)?.nilIfBlank
        }
        return label
    }

    /// Was Filme und Serien gemeinsam haben: Titel, Slogan, Studio, Poster und Logo.
    private static func common(_ json: [String: Any], language: String) -> DiscLabel {
        let title = (json["title"] as? String) ?? (json["name"] as? String) ?? ""
        var label = DiscLabel(title: title)
        label.tagline = (json["tagline"] as? String)?.nilIfBlank
        label.studio = ((json["production_companies"] as? [[String: Any]])?.first?["name"] as? String)?.nilIfBlank
        if let images = json["images"] as? [String: Any] {
            let art = TMDBArtwork.pick(images, language: language)
            label.poster = art.poster
            label.logo = art.logo
            label.backdrop = art.background
        }
        if label.poster == nil, let path = json["poster_path"] as? String {
            label.poster = URL(string: TMDBArtwork.imageBase + "w500" + path)
        }
        return label
    }
}

// MARK: Wikidata

/// Freie Wissensdatenbank, ohne Schlüssel. Kennt für viele Filme die FSK, das Studio und den Abspann.
struct WikidataDiscSource: Sendable {
    let http: any HTTPTransport

    static let properties: [(String, String)] = [
        ("P1981", "rating"), ("P272", "studio"), ("P449", "network"), ("P86", "music"), ("P344", "camera"),
        ("P1040", "editor"), ("P58", "writer"), ("P162", "producer"), ("P57", "director"), ("P2047", "duration"),
    ]

    func label(imdbID: String, series: Bool) async throws -> DiscLabel? {
        let values = Self.properties.map { "wdt:\($0.0)" }.joined(separator: " ")
        let query = """
        SELECT ?p ?vLabel WHERE { ?item wdt:P345 "\(imdbID)" . VALUES ?p { \(values) } ?item ?p ?v . \
        SERVICE wikibase:label { bd:serviceParam wikibase:language "de,en". } }
        """
        var parts = URLComponents(string: "https://query.wikidata.org/sparql")!
        parts.queryItems = [URLQueryItem(name: "query", value: query), URLQueryItem(name: "format", value: "json")]
        var request = URLRequest(url: parts.url!)
        request.timeoutInterval = 12
        request.setValue("application/sparql-results+json", forHTTPHeaderField: "Accept")
        // Wikidata verlangt einen erkennbaren Namen für automatische Anfragen.
        request.setValue("Frames/1.0 (Stremio-Client)", forHTTPHeaderField: "User-Agent")
        let response = try await http.send(request)
        guard (200..<300).contains(response.status) else { throw FramesError.http(response.status) }
        return Self.parse(response.data, series: series)
    }

    static func parse(_ data: Data, series: Bool) -> DiscLabel? {
        guard let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let bindings = (json["results"] as? [String: Any])?["bindings"] as? [[String: Any]] else { return nil }
        var grouped: [String: [String]] = [:]
        for binding in bindings {
            guard let property = ((binding["p"] as? [String: Any])?["value"] as? String)?.split(separator: "/").last,
                  let value = ((binding["vLabel"] as? [String: Any])?["value"] as? String)?.nilIfBlank,
                  let name = properties.first(where: { $0.0 == property })?.1 else { continue }
            // Ohne deutsches oder englisches Etikett liefert Wikidata nur die Kennung, etwa „Q12345“.
            if value.hasPrefix("Q"), value.dropFirst().allSatisfy(\.isNumber) { continue }
            if !(grouped[name] ?? []).contains(value) { grouped[name, default: []].append(value) }
        }
        guard !grouped.isEmpty else { return nil }
        var label = DiscLabel(title: "")
        label.rating = DiscLabel.normalizedRating(grouped["rating"]?.first)
        label.studio = series ? (grouped["network"]?.first ?? grouped["studio"]?.first) : grouped["studio"]?.first
        label.runtimeMinutes = grouped["duration"]?.first.flatMap { Int(Double($0) ?? 0) }.flatMap { $0 > 0 ? $0 : nil }
        // Bei Serien führt Wikidata jede Folgenregie auf, das passt nicht auf eine Hülle.
        if !series { label.director = grouped["director"]?.first }
        let roles: [(DiscLabel.Role, String)] = series
            ? [(.music, "music"), (.camera, "camera"), (.producer, "producer")]
            : [(.music, "music"), (.camera, "camera"), (.editor, "editor"), (.writer, "writer"), (.producer, "producer"), (.director, "director")]
        label.credits = roles.compactMap { role, key in
            guard let names = grouped[key], !names.isEmpty else { return nil }
            return DiscLabel.Credit(role: role, names: Array(names.prefix(2)))
        }
        return label
    }
}

// MARK: fanart.tv

/// Eingescannte Disc-Bilder. Braucht einen kostenlosen persönlichen Schlüssel von fanart.tv.
struct FanartDiscSource: Sendable {
    let key: String
    let http: any HTTPTransport
    var language = "de"

    func discArt(imdbID: String) async throws -> URL? {
        var parts = URLComponents(string: "https://webservice.fanart.tv/v3/movies/\(imdbID)")!
        parts.queryItems = [URLQueryItem(name: "api_key", value: key)]
        var request = URLRequest(url: parts.url!)
        request.timeoutInterval = 12
        let response = try await http.send(request)
        guard (200..<300).contains(response.status) else { throw FramesError.http(response.status) }
        return Self.pick(response.data, language: language)
    }

    /// Blu-ray vor DVD, eigene Sprache vor Englisch vor ohne Sprache, dann die meisten Likes.
    static func pick(_ data: Data, language: String = "de") -> URL? {
        guard let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let discs = json["moviedisc"] as? [[String: Any]], !discs.isEmpty else { return nil }
        func score(_ disc: [String: Any]) -> Int {
            let type = (disc["disc_type"] as? String)?.lowercased() ?? ""
            let lang = (disc["lang"] as? String)?.lowercased() ?? ""
            let likes = Int(disc["likes"] as? String ?? "") ?? (disc["likes"] as? Int ?? 0)
            var value = min(likes, 999)
            if type == "bluray" { value += 10_000 } else if type == "3d" { value += 5_000 }
            if lang == language { value += 3_000 } else if lang == "en" { value += 2_000 } else if lang == "00" || lang.isEmpty { value += 1_000 }
            return value
        }
        let best = discs.max { score($0) < score($1) }
        return (best?["url"] as? String).flatMap(URL.init(string:))
    }
}
