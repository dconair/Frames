import XCTest
@testable import FramesCore

final class DiscLabelTests: XCTestCase {
    func testFreigabeWirdVereinheitlicht() {
        XCTAssertEqual(DiscLabel.normalizedRating("FSK 12"), "12")
        XCTAssertEqual(DiscLabel.normalizedRating("ab 16"), "16")
        XCTAssertEqual(DiscLabel.normalizedRating("0"), "0")
        XCTAssertEqual(DiscLabel.normalizedRating("PG-13"), "PG-13")
        XCTAssertNil(DiscLabel.normalizedRating(" "))
    }

    func testLaufzeitAusAddonAngaben() {
        XCTAssertEqual(DiscLabel.minutes(from: "158 min"), 158)
        XCTAssertEqual(DiscLabel.minutes(from: "2h 38min"), 158)
        XCTAssertEqual(DiscLabel.minutes(from: "47"), 47)
        XCTAssertNil(DiscLabel.minutes(from: nil))
    }

    func testQuellenFuellenNurLuecken() {
        let addon = DiscLabel(title: "Dune", year: "2024", cast: ["Timothée Chalamet"], sources: ["Addon"])
        let tmdb = DiscLabel(title: "Dune: Part Two", year: "1999", rating: "12", tagline: "Long live the fighters.",
                             credits: [.init(role: .music, names: ["Hans Zimmer"])])
        let wiki = DiscLabel(title: "", rating: "16", studio: "Legendary Pictures",
                             credits: [.init(role: .music, names: ["Jemand"]), .init(role: .camera, names: ["Greig Fraser"])])
        let merged = addon.filling(from: tmdb, source: "TMDB").filling(from: wiki, source: "Wikidata")
        XCTAssertEqual(merged.title, "Dune")
        XCTAssertEqual(merged.year, "2024")
        XCTAssertEqual(merged.rating, "12")
        XCTAssertEqual(merged.studio, "Legendary Pictures")
        XCTAssertEqual(merged.credits.map(\.role), [.music, .camera])
        XCTAssertEqual(merged.credits.first?.names, ["Hans Zimmer"])
        XCTAssertEqual(merged.sources, ["Addon", "TMDB", "Wikidata"])
    }

    func testTMDBFilm() throws {
        let json = try XCTUnwrap(JSONSerialization.jsonObject(with: Data("""
        {"title":"Dune: Teil Zwei","tagline":"Lang leben die Kämpfer.","release_date":"2024-02-27","runtime":167,
         "production_companies":[{"name":"Legendary Pictures"}],"poster_path":"/p.jpg",
         "release_dates":{"results":[{"iso_3166_1":"US","release_dates":[{"certification":"PG-13"}]},
                                     {"iso_3166_1":"DE","release_dates":[{"certification":""},{"certification":"12"}]}]},
         "credits":{"cast":[{"name":"Timothée Chalamet"},{"name":"Zendaya"}],
                    "crew":[{"job":"Director","name":"Denis Villeneuve"},{"job":"Original Music Composer","name":"Hans Zimmer"},
                            {"job":"Director of Photography","name":"Greig Fraser"},{"job":"Screenplay","name":"Jon Spaihts"},
                            {"job":"Screenplay","name":"Denis Villeneuve"},{"job":"Screenplay","name":"Dritter"}]}}
        """.utf8)) as? [String: Any])
        let label = TMDBDiscSource.parseMovie(json)
        XCTAssertEqual(label.rating, "12")
        XCTAssertEqual(label.studio, "Legendary Pictures")
        XCTAssertEqual(label.tagline, "Lang leben die Kämpfer.")
        XCTAssertEqual(label.year, "2024")
        XCTAssertEqual(label.runtimeMinutes, 167)
        XCTAssertEqual(label.director, "Denis Villeneuve")
        XCTAssertEqual(label.credits.first { $0.role == .writer }?.names, ["Jon Spaihts", "Denis Villeneuve"])
        XCTAssertEqual(label.poster?.absoluteString, "https://image.tmdb.org/t/p/w500/p.jpg")
    }

    func testTMDBSerie() throws {
        let json = try XCTUnwrap(JSONSerialization.jsonObject(with: Data("""
        {"name":"Breaking Bad","first_air_date":"2008-01-20","episode_run_time":[47],"networks":[{"name":"AMC"}],
         "created_by":[{"name":"Vince Gilligan"}],
         "content_ratings":{"results":[{"iso_3166_1":"DE","rating":"16"}]}}
        """.utf8)) as? [String: Any])
        let label = TMDBDiscSource.parseSeries(json)
        XCTAssertEqual(label.rating, "16")
        XCTAssertEqual(label.studio, "AMC")
        XCTAssertEqual(label.runtimeMinutes, 47)
        XCTAssertEqual(label.credits, [.init(role: .creator, names: ["Vince Gilligan"])])
    }

    func testWikidata() {
        func row(_ p: String, _ v: String) -> String {
            #"{"p":{"value":"http://www.wikidata.org/prop/direct/\#(p)"},"vLabel":{"value":"\#(v)"}}"#
        }
        let data = Data("""
        {"results":{"bindings":[\([row("P1981", "FSK 12"), row("P272", "Legendary Pictures"), row("P86", "Hans Zimmer"),
            row("P344", "Greig Fraser"), row("P57", "Denis Villeneuve"), row("P2047", "165"), row("P58", "Q99999")].joined(separator: ","))]}}
        """.utf8)
        let label = WikidataDiscSource.parse(data, series: false)
        XCTAssertEqual(label?.rating, "12")
        XCTAssertEqual(label?.studio, "Legendary Pictures")
        XCTAssertEqual(label?.runtimeMinutes, 165)
        XCTAssertEqual(label?.director, "Denis Villeneuve")
        XCTAssertNil(label?.credits.first { $0.role == .writer }, "Kennungen ohne Namen gehören nicht auf die Hülle.")
    }

    func testFanartNimmtBlurayInEigenerSprache() {
        let data = Data("""
        {"moviedisc":[{"url":"https://a/dvd-de.png","lang":"de","likes":"9","disc_type":"dvd"},
                      {"url":"https://a/br-en.png","lang":"en","likes":"5","disc_type":"bluray"},
                      {"url":"https://a/br-de.png","lang":"de","likes":"1","disc_type":"bluray"}]}
        """.utf8)
        XCTAssertEqual(FanartDiscSource.pick(data)?.absoluteString, "https://a/br-de.png")
        XCTAssertNil(FanartDiscSource.pick(Data("{}".utf8)))
    }

    func testDienstFragtAlleQuellenUndMerktSich() async {
        let http = MockTransport()
        http.on("find/tt15239678", json: #"{"movie_results":[{"id":693134}]}"#)
        http.on("movie/693134", json: #"{"title":"Dune","tagline":"Slogan","production_companies":[{"name":"Legendary"}],"release_dates":{"results":[]}}"#)
        http.on("query.wikidata.org", json: #"{"results":{"bindings":[{"p":{"value":"x/P1981"},"vLabel":{"value":"FSK 12"}}]}}"#)
        http.on("fanart.tv", json: #"{"moviedisc":[{"url":"https://a/disc.png","lang":"de","disc_type":"bluray"}]}"#)
        let service = DiscLabelService(http: http)
        let request = DiscRequest(metaId: "tt15239678", isSeries: false, title: "Dune: Part Two", year: "2024", runtime: "167 min")
        let label = await service.label(for: request, keys: .init(tmdb: String(repeating: "a", count: 32), fanart: "key"))
        XCTAssertEqual(label.title, "Dune: Part Two")
        XCTAssertEqual(label.tagline, "Slogan")
        XCTAssertEqual(label.studio, "Legendary")
        XCTAssertEqual(label.rating, "12")
        XCTAssertEqual(label.runtimeMinutes, 167)
        XCTAssertEqual(label.discArt?.absoluteString, "https://a/disc.png")
        XCTAssertEqual(label.sources, ["Addon", "TMDB", "Wikidata", "fanart.tv"])
        let count = http.requests.count
        _ = await service.label(for: request, keys: .init(tmdb: String(repeating: "a", count: 32), fanart: "key"))
        XCTAssertEqual(http.requests.count, count, "Das zweite Mal kommt aus dem Speicher.")
    }

    func testSpaeteAngabenDerSeiteKommenTrotzSpeicherDazu() async {
        let http = MockTransport()
        http.on("query.wikidata.org", json: #"{"results":{"bindings":[{"p":{"value":"x/P272"},"vLabel":{"value":"Legendary"}}]}}"#)
        let service = DiscLabelService(http: http)
        let early = DiscRequest(metaId: "tt15239678", isSeries: false, title: "Dune: Part Two")
        _ = await service.label(for: early, keys: .init())
        let count = http.requests.count
        var later = early
        later.directors = ["Denis Villeneuve"]
        let label = await service.label(for: later, keys: .init())
        XCTAssertEqual(label.director, "Denis Villeneuve", "Regie aus der später geladenen Seite fehlt.")
        XCTAssertEqual(label.studio, "Legendary")
        XCTAssertEqual(http.requests.count, count, "Die Quellen wurden nicht noch einmal gefragt.")
    }

    func testOhneAntwortWirdErneutGefragt() async {
        let http = MockTransport()
        let service = DiscLabelService(http: http)
        let request = DiscRequest(metaId: "tt15239678", isSeries: false, title: "Dune: Part Two")
        _ = await service.label(for: request, keys: .init())
        let count = http.requests.count
        _ = await service.label(for: request, keys: .init())
        XCTAssertGreaterThan(http.requests.count, count, "Ohne Antwort soll der nächste Aufruf es noch einmal versuchen.")
    }

    func testOhneSchluesselNurWikidata() async {
        let http = MockTransport()
        http.on("query.wikidata.org", json: #"{"results":{"bindings":[{"p":{"value":"x/P272"},"vLabel":{"value":"AMC"}}]}}"#)
        let label = await DiscLabelService(http: http).label(
            for: DiscRequest(metaId: "tt0903747:2:1", isSeries: true, title: "Breaking Bad", season: 2), keys: .init()
        )
        XCTAssertEqual(label.studio, "AMC")
        XCTAssertEqual(label.season, 2)
        XCTAssertNotNil(label.poster, "Metahub liefert das Poster über die IMDb-Nummer.")
        XCTAssertTrue(http.requests.allSatisfy { $0.url?.host == "query.wikidata.org" })
    }

    func testAlteEinstellungenBekommenVorgaben() throws {
        let settings = try JSONDecoder().decode(PlaybackSettings.self, from: Data(#"{"skipForward":20}"#.utf8))
        XCTAssertEqual(settings.pauseDisc, .screensaver)
        XCTAssertEqual(settings.logoStyle, .automatic)
        let changed: PlaybackSettings = {
            var s = PlaybackSettings()
            s.pauseDisc = .center
            s.discPrint = .data
            s.logoStyle = .glass
            return s
        }()
        let back = try JSONDecoder().decode(PlaybackSettings.self, from: JSONEncoder().encode(changed))
        XCTAssertEqual(back.pauseDisc, .center)
        XCTAssertEqual(back.discPrint, .data)
        XCTAssertEqual(back.logoStyle, .glass)
    }
}

final class LogoContrastTests: XCTestCase {
    func testHellesLogoImNebelBekommtDunkleHilfe() {
        let m = LogoMeasurement(logoLuminance: 1, backgroundLuminance: 0.34, busyness: 12)
        let t = m.automatic(strength: .medium, tintDark: true)
        XCTAssertTrue(t.darkAid)
        XCTAssertGreaterThan(t.scrim, 0.2)
        XCTAssertGreaterThan(t.outline, 0)
        XCTAssertFalse(t.tint)
    }

    func testGuterKontrastBrauchtNurSchatten() {
        let m = LogoMeasurement(logoLuminance: 0.9, backgroundLuminance: 0.02, busyness: 4)
        let t = m.automatic(strength: .medium, tintDark: true)
        XCTAssertEqual(t.scrim, 0)
        XCTAssertEqual(t.outline, 0)
    }

    func testSchwarzesLogoWirdHellEingefaerbt() {
        let m = LogoMeasurement(logoLuminance: 0.02, backgroundLuminance: 0.02, busyness: 4)
        XCTAssertTrue(m.automatic(strength: .medium, tintDark: true).tint)
        let untinted = m.automatic(strength: .medium, tintDark: false)
        XCTAssertFalse(untinted.tint)
        XCTAssertFalse(untinted.darkAid, "Ohne Einfärben hilft ein heller Schein.")
    }

    func testFesteVariantenWachsenMitDerStaerke() {
        XCTAssertLessThan(LogoTreatment.preset(.scrim, strength: .light).scrim, LogoTreatment.preset(.scrim, strength: .strong).scrim)
        XCTAssertEqual(LogoTreatment.preset(.shadow, strength: .strong), LogoTreatment())
        XCTAssertGreaterThan(LogoTreatment.preset(.glass, strength: .medium).plate, 0)
    }
}
