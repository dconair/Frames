import XCTest
@testable import FramesCore

final class ConnectionCheckTests: XCTestCase {
    private let hash = "0123456789abcdef0123456789abcdef01234567"

    func testRealDebridStates() async {
        let check = ConnectionCheck(api: StremioAPI(http: MockTransport()))
        let missing = await check.realDebrid(nil)
        XCTAssertEqual(missing.state, .skipped)

        let now = Date(timeIntervalSince1970: 1_800_000_000)
        let soon = ISO8601DateFormatter().string(from: now.addingTimeInterval(3 * 86_400 + 60))
        let http = MockTransport()
        http.on("/user", json: #"{"username":"frames","type":"premium","expiration":"\#(soon)"}"#)
        let item = await check.realDebrid(RealDebridAccount(credentials: .apiToken("T"), http: http), now: now)
        XCTAssertEqual(item.state, .warning, "Weniger als eine Woche Premium ist eine Warnung")
        XCTAssertEqual(item.detail, "frames · Premium noch 3 Tage")

        let free = MockTransport()
        free.on("/user", json: #"{"username":"frames","type":"free"}"#)
        let freeItem = await check.realDebrid(RealDebridAccount(credentials: .apiToken("T"), http: free), now: now)
        XCTAssertEqual(freeItem.state, .failed)
    }

    func testSourcesCountTorrentsOnlyWithDebrid() async {
        let http = MockTransport()
        http.on("/stream/movie/tt1375666.json", json: #"{"streams":[{"name":"Torrentio\n1080p","title":"Inception.1080p.mkv","infoHash":"\#(hash)"},{"name":"[RD+] X","url":"https://dl.example/a.mkv"}]}"#)
        let torrentio = addon("Torrentio", resources: [ManifestResource(name: "stream")])
        let check = ConnectionCheck(content: ContentService(client: AddonClient(http: http)))

        let without = await check.sources([torrentio], debrid: false)
        XCTAssertEqual(without.state, .ok)
        XCTAssertEqual(without.detail, "1 abspielbare Quellen · 1 direkt")

        let with = await check.sources([torrentio], debrid: true)
        XCTAssertEqual(with.detail, "2 abspielbare Quellen · 1 direkt · 1 Torrents über Real-Debrid")
    }

    func testOnlyTorrentsWithoutDebridIsAFailureWithHint() async {
        let http = MockTransport()
        http.on("/stream/movie/tt1375666.json", json: #"{"streams":[{"name":"Torrentio","infoHash":"\#(hash)"}]}"#)
        let check = ConnectionCheck(content: ContentService(client: AddonClient(http: http)))
        let item = await check.sources([addon("Torrentio", resources: [ManifestResource(name: "stream")])], debrid: false)
        XCTAssertEqual(item.state, .failed)
        XCTAssertTrue(item.detail.contains("ohne Real-Debrid"))
    }

    func testAddonsThatDoNotAnswerAreNamedWithoutAddress() async {
        let http = MockTransport()
        http.on("gut.example/manifest.json", json: #"{"id":"gut","name":"Gut","version":"1.0.0","types":["movie"],"resources":["stream"]}"#)
        let good = addon("Gut", base: "https://gut.example", resources: [ManifestResource(name: "stream")])
        let bad = addon("Kaputt", base: "https://kaputt.example/geheim", resources: [ManifestResource(name: "stream")])
        let item = await ConnectionCheck(client: AddonClient(http: http)).addons([good, bad])
        XCTAssertEqual(item.state, .warning)
        XCTAssertEqual(item.detail, "1 von 2 antworten · Probleme: Kaputt")
        XCTAssertFalse(item.detail.contains("geheim"))
    }
}
