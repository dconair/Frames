import XCTest
@testable import FramesCore
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

final class JellyfinTests: XCTestCase {
    private let base = URL(string: "http://jf.local:8096")!

    private var server: JellyfinServer {
        JellyfinServer(url: base, serverName: "Wohnzimmer", userID: "u1", userName: "dav", accessToken: "TOKEN", deviceID: "dev")
    }

    private let publicInfo = #"{"ServerName":"Wohnzimmer","Version":"10.11.2","Id":"srv"}"#

    private let movie = #"""
    {"Id":"m1","Name":"Dune: Part Two","Type":"Movie","ProductionYear":2024,"Overview":"Paul.","RunTimeTicks":99000000000,
     "CommunityRating":8.3,"Genres":["Sci-Fi"],"ProviderIds":{"Imdb":"tt15239678","Tmdb":"693134"},
     "ImageTags":{"Primary":"a","Logo":"b","Thumb":"c"},"BackdropImageTags":["d"],
     "UserData":{"PlaybackPositionTicks":12000000000,"PlayedPercentage":12.5},
     "MediaSources":[{"Id":"src1","Container":"mkv","Size":61234567890,"Path":"/media/Dune.Part.Two.2024.2160p.REMUX.mkv",
       "MediaStreams":[{"Type":"Video","Codec":"hevc","Width":3840,"Height":2160,"VideoRangeType":"DOVIWithHDR10"},
                       {"Type":"Audio","Codec":"truehd","Channels":8,"Profile":"Dolby TrueHD + Dolby Atmos","Language":"eng"}]}]}
    """#

    func testNormalizesAddresses() {
        XCTAssertEqual(Jellyfin.normalize("192.168.1.5:8096")?.absoluteString, "http://192.168.1.5:8096")
        XCTAssertEqual(Jellyfin.normalize("https://jf.example.com/web/#/home.html")?.absoluteString, "https://jf.example.com")
        XCTAssertEqual(Jellyfin.normalize("https://example.com/jellyfin/web/index.html")?.absoluteString, "https://example.com/jellyfin")
        XCTAssertEqual(Jellyfin.normalize("https://example.com/jellyfin/")?.absoluteString, "https://example.com/jellyfin")
        XCTAssertNil(Jellyfin.normalize(""))
        XCTAssertNil(Jellyfin.normalize("kein server"))
    }

    func testAuthorizationHeader() {
        let header = Jellyfin.authorization(deviceName: "Apple TV", deviceID: "abc", token: "T")
        XCTAssertTrue(header.hasPrefix("MediaBrowser Client=\"Frames\""))
        XCTAssertTrue(header.contains("Device=\"Apple TV\""))
        XCTAssertTrue(header.contains("DeviceId=\"abc\""))
        XCTAssertTrue(header.hasSuffix("Token=\"T\""))
        XCTAssertFalse(Jellyfin.authorization(deviceName: "x", deviceID: "y", token: nil).contains("Token"))
    }

    func testSignInWithPassword() async throws {
        let http = MockTransport()
        http.on("System/Info/Public", json: publicInfo)
        http.on("Users/AuthenticateByName", json: #"{"AccessToken":"TOKEN","User":{"Id":"u1","Name":"dav"}}"#)
        let auth = JellyfinAuth(baseURL: base, deviceName: "iPhone", deviceID: "dev", http: http)
        let signedIn = try await auth.signIn(username: "dav", password: "geheim")
        XCTAssertEqual(signedIn, server)
        let body = try XCTUnwrap(http.requests.last?.httpBody)
        let sent = try XCTUnwrap(JSONSerialization.jsonObject(with: body) as? [String: String])
        XCTAssertEqual(sent, ["Username": "dav", "Pw": "geheim"])
    }

    func testWrongPasswordAndNoServer() async {
        let http = MockTransport()
        http.on("System/Info/Public", json: publicInfo)
        http.on("Users/AuthenticateByName", status: 401, json: "{}")
        do {
            _ = try await JellyfinAuth(baseURL: base, deviceName: "x", deviceID: "y", http: http).signIn(username: "a", password: "b")
            XCTFail("Falsches Passwort muss scheitern")
        } catch {
            XCTAssertEqual(error as? JellyfinError, .wrongCredentials)
        }
        let other = MockTransport()
        other.on("System/Info/Public", status: 200, json: "<html></html>")
        do {
            _ = try await JellyfinAuth(baseURL: base, deviceName: "x", deviceID: "y", http: other).publicInfo()
            XCTFail("Eine Webseite ist kein Jellyfin")
        } catch {
            XCTAssertEqual(error as? JellyfinError, .notJellyfin)
        }
    }

    func testQuickConnect() async throws {
        let http = MockTransport()
        http.on("QuickConnect/Initiate", json: #"{"Secret":"S3CR3T","Code":"482913","Authenticated":false}"#)
        http.on("QuickConnect/Connect", json: #"{"Secret":"S3CR3T","Code":"482913","Authenticated":false}"#)
        let auth = JellyfinAuth(baseURL: base, deviceName: "Apple TV", deviceID: "dev", http: http)
        let code = try await auth.initiateQuickConnect()
        XCTAssertEqual(code, JellyfinQuickConnect(code: "482913", secret: "S3CR3T"))
        do {
            _ = try await auth.pollQuickConnect(code)
            XCTFail("Noch nicht bestätigt")
        } catch {
            XCTAssertEqual(error as? JellyfinError, .quickConnectPending)
        }

        let confirmed = MockTransport()
        confirmed.on("QuickConnect/Connect", json: #"{"Secret":"S3CR3T","Authenticated":true}"#)
        confirmed.on("System/Info/Public", json: publicInfo)
        confirmed.on("Users/AuthenticateWithQuickConnect", json: #"{"AccessToken":"TOKEN","User":{"Id":"u1","Name":"dav"}}"#)
        let result = try await JellyfinAuth(baseURL: base, deviceName: "Apple TV", deviceID: "dev", http: confirmed).pollQuickConnect(code)
        XCTAssertEqual(result.accessToken, "TOKEN")
        XCTAssertEqual(result.serverName, "Wohnzimmer")

        let disabled = MockTransport()
        disabled.on("QuickConnect/Initiate", status: 401, json: "{}")
        do {
            _ = try await JellyfinAuth(baseURL: base, deviceName: "x", deviceID: "y", http: disabled).initiateQuickConnect()
            XCTFail("Ausgeschaltet")
        } catch {
            XCTAssertEqual(error as? JellyfinError, .quickConnectDisabled)
        }
    }

    func testItemDecodingAndMeta() throws {
        let item = try JSONDecoder().decode(JellyfinItem.self, from: Data(movie.utf8))
        XCTAssertEqual(item.imdbID, "tt15239678")
        XCTAssertEqual(item.tmdbID, "693134")
        XCTAssertEqual(item.progress ?? 0, 0.125, accuracy: 0.001)
        let client = JellyfinClient(server: server, deviceName: "x", http: MockTransport())
        let meta = client.meta(for: item)
        XCTAssertEqual(meta.id, "tt15239678")
        XCTAssertEqual(meta.type, "movie")
        XCTAssertEqual(meta.runtime, "165 min")
        XCTAssertEqual(meta.logo?.path, "/Items/m1/Images/Logo")
        XCTAssertEqual(meta.background?.path, "/Items/m1/Images/Backdrop")
        XCTAssertEqual(client.landscapeURL(for: item)?.path, "/Items/m1/Images/Thumb")
        XCTAssertEqual(meta.imdbRating, "8.3")
    }

    func testStreamsCarryBadgesAndHeaders() throws {
        let item = try JSONDecoder().decode(JellyfinItem.self, from: Data(movie.utf8))
        let client = JellyfinClient(server: server, deviceName: "x", http: MockTransport())
        let stream = try XCTUnwrap(client.streams(for: item).first)
        let url = try XCTUnwrap(stream.url)
        XCTAssertEqual(url.path, "/Videos/m1/stream")
        XCTAssertTrue(url.query?.contains("static=true") == true)
        XCTAssertTrue(url.query?.contains("mediaSourceId=src1") == true)
        XCTAssertTrue(stream.requestHeaders["Authorization"]?.contains("Token=\"TOKEN\"") == true)
        let info = StreamInfo(stream: stream)
        XCTAssertEqual(info.resolution, .uhd)
        XCTAssertEqual(info.dynamicRange, .dolbyVision)
        XCTAssertEqual(info.service, .jellyfin)
        XCTAssertEqual(info.isCached, true)
        XCTAssertEqual(info.audio, .atmos)
    }

    func testFindsEpisodeByImdbNumber() async throws {
        let http = MockTransport()
        http.on("Shows/s1/Episodes", json: #"{"Items":[{"Id":"e1","Name":"Pilot","Type":"Episode","ParentIndexNumber":1,"IndexNumber":1,"SeriesId":"s1"},{"Id":"e2","Name":"Cat's in the Bag","Type":"Episode","ParentIndexNumber":1,"IndexNumber":2,"SeriesId":"s1"}]}"#)
        http.on("ids=e2", json: #"{"Items":[{"Id":"e2","Name":"Cat's in the Bag","Type":"Episode","MediaSources":[{"Id":"x","Container":"mkv","MediaStreams":[{"Type":"Video","Width":1920,"Height":1080}]}]}]}"#)
        http.on("searchTerm=Breaking", json: #"{"Items":[{"Id":"s9","Name":"Breaking Bad","Type":"Series","ProviderIds":{"Imdb":"tt9999999"}},{"Id":"s1","Name":"Breaking Bad","Type":"Series","ProviderIds":{"Imdb":"tt0903747"}}]}"#)
        let client = JellyfinClient(server: server, deviceName: "x", http: http)
        let streams = try await client.streams(videoID: "tt0903747:1:2", type: "series", name: "Breaking Bad", year: 2008)
        XCTAssertEqual(streams.count, 1)
        XCTAssertEqual(streams.first?.url?.path, "/Videos/e2/stream")
        XCTAssertTrue(streams.first?.title?.contains("1080p") == true)
    }

    func testMatchingByNameNeedsSameYearWithoutImdb() throws {
        let items = try JSONDecoder().decode(JellyfinItemList.self, from: Data(#"[{"Id":"a","Name":"Dune","Type":"Movie","ProductionYear":1984},{"Id":"b","Name":"Dune","Type":"Movie","ProductionYear":2021}]"#.utf8)).items
        XCTAssertEqual(JellyfinClient.bestMatch(in: items, imdbID: nil, name: "Dune", year: 2021)?.id, "b")
        XCTAssertNil(JellyfinClient.bestMatch(in: items, imdbID: nil, name: "Dune", year: 2000))
    }
}
