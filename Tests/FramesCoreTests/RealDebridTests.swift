import XCTest
@testable import FramesCore
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Antwortet über eine Funktion, damit sich Abläufe mit wechselndem Zustand nachspielen lassen.
private final class ScriptedTransport: HTTPTransport, @unchecked Sendable {
    typealias Handler = (URLRequest) -> (Int, String)
    private let lock = NSLock()
    private var recorded: [URLRequest] = []
    private let handler: Handler

    init(_ handler: @escaping Handler) { self.handler = handler }

    var requests: [URLRequest] { lock.withLock { recorded } }

    func paths() -> [String] {
        requests.map { "\($0.httpMethod ?? "GET") \($0.url!.path)" }
    }

    func send(_ request: URLRequest) async throws -> HTTPResponse {
        lock.withLock { recorded.append(request) }
        let (status, body) = handler(request)
        return HTTPResponse(status: status, data: Data(body.utf8))
    }
}

/// Ohne Netz, bis `online` gesetzt ist.
private struct OfflineTransport: HTTPTransport {
    let online: LockedBox<Bool>
    let then: any HTTPTransport

    func send(_ request: URLRequest) async throws -> HTTPResponse {
        guard online.value else { throw FramesError.network("offline") }
        return try await then.send(request)
    }
}

private func body(_ request: URLRequest) -> String {
    request.httpBody.map { String(decoding: $0, as: UTF8.self) } ?? ""
}

final class RealDebridTests: XCTestCase {
    private let hash = "0123456789abcdef0123456789abcdef01234567"

    // MARK: Anmeldung

    func testDeviceFlowFromCodeToToken() async throws {
        var approved = false
        let http = ScriptedTransport { request in
            let path = request.url!.path
            if path.hasSuffix("device/code") {
                XCTAssertTrue(request.url!.query!.contains("client_id=X245A4XAIBGVM"))
                XCTAssertTrue(request.url!.query!.contains("new_credentials=yes"))
                return (200, #"{"device_code":"DEV","user_code":"ABCD1234","interval":5,"expires_in":600,"verification_url":"https://real-debrid.com/device"}"#)
            }
            if path.hasSuffix("device/credentials") {
                return approved ? (200, #"{"client_id":"CID","client_secret":"SEC"}"#) : (403, #"{"error":"authorization_pending"}"#)
            }
            if path.hasSuffix("token") {
                XCTAssertEqual(request.httpMethod, "POST")
                let form = body(request)
                XCTAssertTrue(form.contains("client_id=CID"))
                XCTAssertTrue(form.contains("code=DEV"))
                XCTAssertTrue(form.contains("grant_type=http%3A%2F%2Foauth.net%2Fgrant_type%2Fdevice%2F1.0"))
                return (200, #"{"access_token":"ACC","expires_in":3600,"refresh_token":"REF","token_type":"Bearer"}"#)
            }
            return (404, "{}")
        }
        let auth = RealDebridAuth(http: http)
        let now = Date(timeIntervalSince1970: 1_000_000)
        let code = try await auth.requestDeviceCode(now: now)
        XCTAssertEqual(code.userCode, "ABCD1234")
        XCTAssertEqual(code.interval, 5)

        do {
            _ = try await auth.poll(code, now: now)
            XCTFail("Vor der Bestätigung gibt es kein Token")
        } catch let error as RealDebridError {
            XCTAssertEqual(error, .authorizationPending)
        }

        approved = true
        let credentials = try await auth.poll(code, now: now)
        XCTAssertEqual(credentials.kind, .device)
        XCTAssertEqual(credentials.accessToken, "ACC")
        XCTAssertEqual(credentials.refreshToken, "REF")
        XCTAssertEqual(credentials.clientID, "CID")
        XCTAssertEqual(credentials.expiresAt, now.addingTimeInterval(3600))

        do {
            _ = try await auth.poll(code, now: now.addingTimeInterval(601))
            XCTFail("Abgelaufene Codes werden nicht mehr angefragt")
        } catch let error as RealDebridError {
            XCTAssertEqual(error, .codeExpired)
        }
    }

    func testExpiredTokenIsRefreshedAndStored() async throws {
        let stored = LockedBox<RealDebridCredentials?>(nil)
        let http = ScriptedTransport { request in
            if request.url!.path.hasSuffix("oauth/v2/token") {
                XCTAssertTrue(body(request).contains("code=REF"))
                return (200, #"{"access_token":"NEU","expires_in":3600,"refresh_token":"REF2"}"#)
            }
            XCTAssertEqual(request.value(forHTTPHeaderField: "Authorization"), "Bearer NEU")
            return (200, #"{"username":"frames","type":"premium","expiration":"2027-01-20T10:00:00.000Z"}"#)
        }
        let now = Date(timeIntervalSince1970: 1_000_000)
        let old = RealDebridCredentials(
            kind: .device, accessToken: "ALT", refreshToken: "REF", clientID: "CID", clientSecret: "SEC",
            expiresAt: now.addingTimeInterval(10)
        )
        let account = RealDebridAccount(credentials: old, http: http, now: { now }, store: { stored.value = $0 })
        let user = try await account.user()
        XCTAssertEqual(user.username, "frames")
        XCTAssertTrue(user.isPremium)
        XCTAssertEqual(stored.value?.accessToken, "NEU")
        XCTAssertEqual(stored.value?.refreshToken, "REF2")
    }

    func testRejectedTokenIsRetriedOnceAfterRefresh() async throws {
        let calls = LockedBox(0)
        let http = ScriptedTransport { request in
            if request.url!.path.hasSuffix("oauth/v2/token") {
                return (200, #"{"access_token":"NEU","expires_in":3600,"refresh_token":"REF"}"#)
            }
            calls.value += 1
            if request.value(forHTTPHeaderField: "Authorization") == "Bearer ALT" {
                return (401, #"{"error":"bad_token","error_code":8}"#)
            }
            return (200, #"{"username":"frames","type":"free"}"#)
        }
        let credentials = RealDebridCredentials(kind: .device, accessToken: "ALT", refreshToken: "REF", clientID: "C", clientSecret: "S")
        let user = try await RealDebridAccount(credentials: credentials, http: http).user()
        XCTAssertFalse(user.isPremium)
        XCTAssertEqual(calls.value, 2)
    }

    /// Abgelaufen, muss also vor der ersten Anfrage erneuert werden.
    private let expired = RealDebridCredentials(
        kind: .device, accessToken: "ALT", refreshToken: "REF", clientID: "C", clientSecret: "S", expiresAt: .distantPast
    )

    /// Lehnt Real-Debrid das Refresh-Token ab, kommt `badToken`. Genau darauf löscht `refreshRealDebridUser` die Verbindung.
    func testRejectionDuringRefreshEndsTheConnection() async {
        let rejections = [
            // So antwortet Real-Debrid auf unbekannte Zugangsdaten.
            (400, #"{"error":"wrong_parameter","error_code":2}"#),
            (401, #"{"error":"bad_token","error_code":8}"#),
            (403, #"{"error":"permission_denied","error_code":9}"#),
            (400, #"{"error":"invalid_grant"}"#),
        ]
        for (status, answer) in rejections {
            let error = await refreshFailure(ScriptedTransport { _ in (status, answer) })
            XCTAssertEqual(error as? RealDebridError, .badToken, "\(status) \(answer)")
        }
    }

    /// Störungen gehen weiter, aber nie als `badToken`: die Verbindung bleibt gespeichert.
    func testTroubleDuringRefreshKeepsTheConnection() async {
        let troubles: [(Int, String, RealDebridError)] = [
            (500, "{}", .serviceUnavailable),
            (502, "<html>Bad Gateway</html>", .serviceUnavailable),
            (503, #"{"error":"service_unavailable","error_code":25}"#, .serviceUnavailable),
            (503, #"{"error":"bad_token","error_code":8}"#, .serviceUnavailable),
            (504, "", .serviceUnavailable),
            (429, "{}", .tooManyRequests),
            (408, "", .api(code: nil, message: "Fehler 408")),
            // Sperrseite eines Proxys oder WLAN-Portals, nicht von Real-Debrid.
            (401, "<html>Anmelden</html>", .serviceUnavailable),
            (403, "<html>Gesperrt</html>", .notPremium),
        ]
        for (status, answer, expected) in troubles {
            let error = await refreshFailure(ScriptedTransport { _ in (status, answer) })
            XCTAssertEqual(error as? RealDebridError, expected, "\(status) \(answer)")
        }
    }

    /// Offline oder Zeitüberschreitung: der Netzfehler kommt unverändert an, und sobald das Netz da ist, geht es weiter.
    func testOfflineDuringRefreshKeepsTheConnection() async throws {
        let online = LockedBox(false)
        let http = OfflineTransport(online: online, then: ScriptedTransport { request in
            request.url!.path.hasSuffix("oauth/v2/token")
                ? (200, #"{"access_token":"NEU","expires_in":3600,"refresh_token":"REF2"}"#)
                : (200, #"{"username":"frames","type":"premium"}"#)
        })
        let stored = LockedBox<RealDebridCredentials?>(nil)
        let account = RealDebridAccount(credentials: expired, http: http, store: { stored.value = $0 })
        do {
            _ = try await account.user()
            XCTFail("Erwartet einen Fehler")
        } catch {
            XCTAssertEqual(error as? FramesError, .network("offline"))
        }
        let kept = await account.currentCredentials
        XCTAssertEqual(kept, expired)
        XCTAssertNil(stored.value)

        online.value = true
        let user = try await account.user()
        XCTAssertEqual(user.username, "frames")
        XCTAssertEqual(stored.value?.refreshToken, "REF2")
    }

    /// Fragt das Konto mit abgelaufenem Token ab und gibt den Fehler zurück. Gespeichert werden darf dabei nichts.
    private func refreshFailure(_ http: any HTTPTransport, line: UInt = #line) async -> (any Error)? {
        let stored = LockedBox(0)
        let account = RealDebridAccount(credentials: expired, http: http, store: { _ in stored.value += 1 })
        do {
            _ = try await account.user()
            XCTFail("Erwartet einen Fehler", line: line)
            return nil
        } catch {
            let kept = await account.currentCredentials
            XCTAssertEqual(kept, expired, line: line)
            XCTAssertEqual(stored.value, 0, line: line)
            return error
        }
    }

    func testParallelRequestsRefreshOnlyOnce() async throws {
        let refreshes = LockedBox(0)
        let stored = LockedBox<RealDebridCredentials?>(nil)
        let http = ScriptedTransport { request in
            if request.url!.path.hasSuffix("oauth/v2/token") {
                refreshes.value += 1
                // Ohne neues Refresh-Token in der Antwort gilt das alte weiter.
                return (200, #"{"access_token":"NEU","expires_in":3600}"#)
            }
            return (200, #"{"username":"frames","type":"premium"}"#)
        }
        let account = RealDebridAccount(credentials: expired, http: http, store: { stored.value = $0 })
        try await withThrowingTaskGroup(of: RealDebridUser.self) { group in
            for _ in 0..<8 { group.addTask { try await account.user() } }
            for try await user in group { XCTAssertTrue(user.isPremium) }
        }
        XCTAssertEqual(refreshes.value, 1)
        XCTAssertEqual(stored.value?.refreshToken, "REF")
    }

    func testAPITokenErrorsBecomeReadableMessages() async {
        let http = ScriptedTransport { _ in (403, #"{"error":"permission_denied","error_code":9}"#) }
        let account = RealDebridAccount(credentials: .apiToken("TOKEN"), http: http)
        do {
            _ = try await account.user()
            XCTFail("Erwartet einen Fehler")
        } catch let error as RealDebridError {
            XCTAssertEqual(error, .notPremium)
            XCTAssertFalse(error.errorDescription!.contains("TOKEN"))
        } catch {
            XCTFail("Falscher Fehler: \(error)")
        }
        XCTAssertTrue(RealDebridCredentials.looksLikeAPIToken("ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789ABCDEFGHIJKLMNOP"))
        XCTAssertFalse(RealDebridCredentials.looksLikeAPIToken("kein token"))
    }

    // MARK: Torrent zum Link

    private func torrentInfo(status: String, selected: Bool, links: [String] = [], progress: Int = 0) -> String {
        """
        {"id":"T1","hash":"\(hash.uppercased())","status":"\(status)","progress":\(progress),
         "files":[{"id":1,"path":"/Show.S01E01.1080p.mkv","bytes":1000,"selected":\(selected ? 1 : 0)},
                  {"id":2,"path":"/Show.S01E02.1080p.mkv","bytes":1200,"selected":\(selected ? 1 : 0)},
                  {"id":3,"path":"/Sample.txt","bytes":5,"selected":0}],
         "links":\(links.map { "\"\($0)\"" })}
        """
    }

    func testCachedTorrentBecomesDownloadLink() async throws {
        let selectedFile = LockedBox<String?>(nil)
        let http = ScriptedTransport { [self] request in
            let path = request.url!.path
            switch true {
            case path.hasSuffix("/torrents"): return (200, "[]")
            case path.hasSuffix("addMagnet"):
                XCTAssertTrue(body(request).contains("magnet%3A%3Fxt%3Durn%3Abtih%3A\(hash)"))
                return (201, #"{"id":"T1","uri":"x"}"#)
            case path.hasSuffix("selectFiles/T1"):
                selectedFile.value = body(request)
                return (204, "")
            case path.hasSuffix("info/T1"):
                return selectedFile.value == nil
                    ? (200, torrentInfo(status: "waiting_files_selection", selected: false))
                    : (200, torrentInfo(status: "downloaded", selected: true, links: ["https://real-debrid.com/d/E02"], progress: 100))
            case path.hasSuffix("unrestrict/link"):
                XCTAssertTrue(body(request).contains("E02"))
                return (200, #"{"download":"https://abc.download.real-debrid.com/d/E02/Show.S01E02.mkv"}"#)
            default: return (404, "{}")
            }
        }
        let resolver = RealDebridTorrentResolver(account: RealDebridAccount(credentials: .apiToken("T"), http: http), sleep: { _ in })
        let url = try await resolver.resolve(TorrentRef(infoHash: hash, fileIndex: 1))
        XCTAssertEqual(url.absoluteString, "https://abc.download.real-debrid.com/d/E02/Show.S01E02.mkv")
        // Stremio zählt ab 0, Real-Debrid ab 1: fileIdx 1 ist die Datei mit der id 2.
        XCTAssertEqual(selectedFile.value, "files=2")
    }

    func testTorrentAlreadyInAccountIsReused() async throws {
        let http = ScriptedTransport { [self] request in
            let path = request.url!.path
            if path.hasSuffix("/torrents") { return (200, #"[{"id":"T1","hash":"\#(hash)","status":"downloaded"}]"#) }
            if path.hasSuffix("info/T1") {
                return (200, torrentInfo(status: "downloaded", selected: true, links: ["https://real-debrid.com/d/E01", "https://real-debrid.com/d/E02"], progress: 100))
            }
            if path.hasSuffix("unrestrict/link") {
                XCTAssertTrue(body(request).contains("E01"))
                return (200, #"{"download":"https://dl.example/E01.mkv"}"#)
            }
            XCTFail("Unerwartete Anfrage \(path)")
            return (404, "{}")
        }
        let resolver = RealDebridTorrentResolver(account: RealDebridAccount(credentials: .apiToken("T"), http: http), sleep: { _ in })
        let ref = TorrentRef(infoHash: hash, episode: .init(season: 1, number: 1))
        let url = try await resolver.resolve(ref)
        XCTAssertEqual(url.absoluteString, "https://dl.example/E01.mkv")
        XCTAssertFalse(http.paths().contains { $0.contains("addMagnet") })
    }

    func testUncachedTorrentReportsProgressAndKeepsDownloading() async {
        let selected = LockedBox(false)
        let http = ScriptedTransport { [self] request in
            let path = request.url!.path
            if path.hasSuffix("/torrents") { return (200, "[]") }
            if path.hasSuffix("addMagnet") { return (201, #"{"id":"T1"}"#) }
            if path.hasSuffix("selectFiles/T1") { selected.value = true; return (204, "") }
            if path.hasSuffix("info/T1") {
                return (200, selected.value
                    ? torrentInfo(status: "downloading", selected: true, progress: 12)
                    : torrentInfo(status: "waiting_files_selection", selected: false))
            }
            return (404, "{}")
        }
        let resolver = RealDebridTorrentResolver(account: RealDebridAccount(credentials: .apiToken("T"), http: http), sleep: { _ in })
        do {
            _ = try await resolver.resolve(TorrentRef(infoHash: hash, filename: "Show.S01E01.1080p.mkv"))
            XCTFail("Nicht vorhandene Dateien spielen nicht")
        } catch let error as RealDebridError {
            XCTAssertEqual(error, .notCached(progress: 12))
            XCTAssertTrue(error.errorDescription!.contains("12 %"))
        } catch {
            XCTFail("Falscher Fehler: \(error)")
        }
        XCTAssertFalse(http.paths().contains { $0.hasPrefix("DELETE") }, "Der Download soll bei Real-Debrid weiterlaufen")
    }

    func testDeadTorrentIsRemovedAgain() async {
        let http = ScriptedTransport { request in
            let path = request.url!.path
            if path.hasSuffix("/torrents") { return (200, "[]") }
            if path.hasSuffix("addMagnet") { return (201, #"{"id":"T9"}"#) }
            if path.hasSuffix("info/T9") { return (200, #"{"id":"T9","hash":"x","status":"magnet_error","files":[],"links":[]}"#) }
            return (204, "")
        }
        let resolver = RealDebridTorrentResolver(account: RealDebridAccount(credentials: .apiToken("T"), http: http), sleep: { _ in })
        do {
            _ = try await resolver.resolve(TorrentRef(infoHash: hash))
            XCTFail("Erwartet einen Fehler")
        } catch {
            XCTAssertEqual(error as? RealDebridError, .torrentFailed("Magnet fehlerhaft"))
        }
        XCTAssertTrue(http.paths().contains("DELETE /rest/1.0/torrents/delete/T9"))
    }

    func testChoosesTheRightFile() {
        func file(_ id: Int, _ path: String, _ bytes: Int64) -> RealDebridTorrent.File {
            .init(id: id, path: path, bytes: bytes, selected: false)
        }
        let files = [
            file(1, "/Pack/Show.S02E01.mkv", 900), file(2, "/Pack/Show.S02E02.mkv", 800),
            file(3, "/Pack/Show.2x03.mkv", 700), file(4, "/Pack/Extras/Making.Of.mp4", 5000), file(5, "/Pack/info.nfo", 1),
        ]
        XCTAssertEqual(RealDebridTorrentResolver.chooseFile(in: files, for: TorrentRef(infoHash: hash, filename: "show.s02e02.mkv"))?.id, 2)
        XCTAssertEqual(RealDebridTorrentResolver.chooseFile(in: files, for: TorrentRef(infoHash: hash, fileIndex: 0))?.id, 1)
        XCTAssertEqual(RealDebridTorrentResolver.chooseFile(in: files, for: TorrentRef(infoHash: hash, episode: .init(season: 2, number: 3)))?.id, 3)
        XCTAssertEqual(RealDebridTorrentResolver.chooseFile(in: files, for: TorrentRef(infoHash: hash))?.id, 4, "Ohne Hinweis die größte Videodatei")
        XCTAssertNil(RealDebridTorrentResolver.chooseFile(in: [file(1, "/a.nfo", 1)], for: TorrentRef(infoHash: hash)))
    }

    // MARK: Quellenliste

    func testTorrentsBecomePlayableOnlyWithDebrid() throws {
        let json = #"{"streams":[{"name":"Torrentio\n4k","title":"Film.2160p.mkv\n👤 12","infoHash":"\#(hash)","fileIdx":0,"sources":["tracker:udp://tracker.example:1337","dht:\#(hash)"]}]}"#
        let streams = try JSONDecoder().decode(StreamsEnvelope.self, from: Data(json.utf8)).streams
        XCTAssertEqual(streams[0].fileIndex, 0)
        XCTAssertEqual(streams[0].sources.count, 2)
        let sourced = [SourcedStream(stream: streams[0], addonName: "Torrentio", index: 0)]

        XCTAssertTrue(StreamRanker.ranked(TorrentStreams.prepare(sourced, videoID: "tt1", debrid: false)).isEmpty)

        let prepared = StreamRanker.ranked(TorrentStreams.prepare(sourced, videoID: "tt1", debrid: true))
        XCTAssertEqual(prepared.count, 1)
        XCTAssertTrue(prepared[0].isTorrentViaDebrid)
        XCTAssertEqual(prepared[0].info.service, .realDebrid)
        let link = try XCTUnwrap(prepared[0].stream.playableURL)
        XCTAssertEqual(link.scheme, TorrentLink.scheme)
        let ref = try XCTUnwrap(TorrentLink.parse(link))
        XCTAssertEqual(ref.infoHash, hash)
        XCTAssertEqual(ref.fileIndex, 0)
        XCTAssertEqual(ref.trackers, ["udp://tracker.example:1337"])
        XCTAssertTrue(ref.magnet.hasPrefix("magnet:?xt=urn:btih:\(hash)"))
    }

    func testDuplicateTorrentsAreDropped() {
        let torrent = FramesCore.Stream(infoHash: hash.uppercased(), fileIndex: 2, name: "Torrentio\n1080p", title: "Show.S01E03.1080p.mkv")
        let debridLink = FramesCore.Stream(
            url: URL(string: "https://torrentio.strem.fun/resolve/realdebrid/KEY/\(hash)/null/2/Show.S01E03.mkv")!,
            name: "[RD+] Torrentio\n1080p", title: "Show.S01E03.1080p.mkv"
        )
        let other = FramesCore.Stream(infoHash: String(repeating: "f", count: 40), name: "Torrentio\n720p", title: "Show.S01E03.720p.mkv")
        let items = [
            SourcedStream(stream: torrent, addonName: "Torrentio", index: 0),
            SourcedStream(stream: debridLink, addonName: "Torrentio RD", index: 1),
            SourcedStream(stream: other, addonName: "Torrentio", index: 2),
            SourcedStream(stream: other, addonName: "Anderes Addon", index: 3),
        ]
        let prepared = TorrentStreams.prepare(items, videoID: "tt1:1:3", debrid: true)
        XCTAssertEqual(prepared.map(\.index), [1, 2], "Doppelte Torrents und solche mit fertigem Debrid-Link fallen weg")
        let ranked = StreamRanker.ranked(prepared)
        XCTAssertEqual(ranked.first?.index, 1, "Fertige Debrid-Links stehen vor Torrents, die erst nachgefragt werden")
        XCTAssertEqual(TorrentLink.parse(ranked[1].stream.url!)?.episode, .init(season: 1, number: 3))
    }

    func testPlayerGetsAHintWithoutDebrid() async {
        let link = TorrentLink.url(for: TorrentRef(infoHash: hash))
        guard case .blocked(let message) = await StreamLinkResolver().resolve(link) else {
            return XCTFail("Ohne Real-Debrid spielt kein Torrent")
        }
        XCTAssertTrue(message.contains("Real-Debrid"))

        let file = URL(string: "https://dl.example/film.mkv")!
        let outcome = await StreamLinkResolver(torrents: { ref in
            XCTAssertEqual(ref.infoHash, self.hash)
            return file
        }).resolve(link)
        XCTAssertEqual(outcome, .play(file))

        let refused = await StreamLinkResolver(torrents: { _ in throw RealDebridError.notCached(progress: 40) }).resolve(link)
        guard case .blocked(let text) = refused else { return XCTFail("Erwartet einen Hinweis") }
        XCTAssertTrue(text.contains("40 %"))
    }
}

final class LockedBox<Value>: @unchecked Sendable {
    private let lock = NSLock()
    private var stored: Value
    init(_ value: Value) { stored = value }
    var value: Value {
        get { lock.withLock { stored } }
        set { lock.withLock { stored = newValue } }
    }
}
