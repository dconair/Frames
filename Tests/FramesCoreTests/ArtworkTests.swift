import XCTest
@testable import FramesCore

final class ArtworkTests: XCTestCase {
    func testMetahubFillsGapsForImdbTitles() {
        let art = Artwork.basic(id: "tt0903747", logo: nil, background: nil, poster: nil)
        XCTAssertEqual(art.logo?.absoluteString, "https://images.metahub.space/logo/medium/tt0903747/img")
        XCTAssertEqual(art.background?.absoluteString, "https://images.metahub.space/background/large/tt0903747/img")
        XCTAssertEqual(art.landscape?.absoluteString, "https://images.metahub.space/background/medium/tt0903747/img")

        let own = URL(string: "https://addon.example/logo.png")!
        XCTAssertEqual(Artwork.basic(id: "tt0903747:1:2", logo: own, background: nil, poster: nil).logo, own)

        let other = Artwork.basic(id: "kitsu:123", logo: nil, background: nil, poster: nil)
        XCTAssertNil(other.logo)
        XCTAssertNil(other.background)
    }

    func testImdbID() {
        XCTAssertEqual(Artwork.imdbID(from: "tt0903747:2:3"), "tt0903747")
        XCTAssertNil(Artwork.imdbID(from: "jellyfin:abc"))
        XCTAssertNil(Artwork.imdbID(from: "ttabc"))
    }

    func testTMDBPicksLocalLogoAndTextlessBackdrop() {
        let images: [String: Any] = [
            "logos": [
                ["iso_639_1": "en", "file_path": "/en.png", "vote_average": 5.5, "vote_count": 3],
                ["iso_639_1": "de", "file_path": "/de.png", "vote_average": 5.2, "vote_count": 1],
                ["iso_639_1": "de", "file_path": "/de.svg", "vote_average": 9.0, "vote_count": 9],
            ],
            "backdrops": [
                ["iso_639_1": "en", "file_path": "/text.jpg", "vote_average": 6.0, "vote_count": 5],
                ["iso_639_1": NSNull(), "file_path": "/clean.jpg", "vote_average": 5.0, "vote_count": 2],
            ],
        ]
        let art = TMDBArtwork.pick(images, language: "de")
        XCTAssertEqual(art.logo?.absoluteString, "https://image.tmdb.org/t/p/w780/de.png")
        XCTAssertEqual(art.background?.absoluteString, "https://image.tmdb.org/t/p/original/clean.jpg")
    }

    func testTMDBLookup() async throws {
        let http = MockTransport()
        http.on("find/tt0903747", json: #"{"movie_results":[],"tv_results":[{"id":1396}]}"#)
        http.on("tv/1396/images", json: #"{"logos":[{"iso_639_1":"en","file_path":"/bb.png","vote_average":5,"vote_count":1}],"backdrops":[],"posters":[]}"#)
        let art = try await TMDBArtwork(key: "0123456789abcdef0123456789abcdef", http: http).artwork(imdbID: "tt0903747", series: true)
        XCTAssertEqual(art?.logo?.lastPathComponent, "bb.png")
        XCTAssertTrue(http.requests.first?.url?.query?.contains("api_key=") == true)
    }
}
