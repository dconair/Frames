package app.frames.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

private const val HASH = "0123456789abcdef0123456789abcdef01234567"

class RealDebridTests {
    private val now = Instant.ofEpochSecond(1_000_000)

    private fun device(token: String, expires: Long? = null) =
        RealDebridCredentials(RealDebridCredentials.Kind.DEVICE, token, "REF", "CID", "SEC", expires)

    @Test
    fun deviceFlowFromCodeToToken() = runBlocking {
        var approved = false
        val http = ScriptedTransport { request ->
            when {
                request.path.endsWith("device/code") -> {
                    assertTrue("client_id=X245A4XAIBGVM" in request.url && "new_credentials=yes" in request.url)
                    200 to """{"device_code":"DEV","user_code":"ABCD1234","interval":5,"expires_in":600,"verification_url":"https://real-debrid.com/device"}"""
                }
                request.path.endsWith("device/credentials") ->
                    if (approved) 200 to """{"client_id":"CID","client_secret":"SEC"}""" else 403 to """{"error":"authorization_pending"}"""
                request.path.endsWith("token") -> {
                    assertEquals("POST", request.method)
                    assertTrue("client_id=CID" in request.body!! && "code=DEV" in request.body!!)
                    assertTrue("grant_type=http%3A%2F%2Foauth.net%2Fgrant_type%2Fdevice%2F1.0" in request.body!!)
                    200 to """{"access_token":"ACC","expires_in":3600,"refresh_token":"REF","token_type":"Bearer"}"""
                }
                else -> 404 to "{}"
            }
        }
        val auth = RealDebridAuth(http)
        val code = auth.requestDeviceCode(now)
        assertEquals("ABCD1234", code.userCode)
        assertEquals(5.0, code.intervalSeconds, 0.0)
        expect<RealDebridError.AuthorizationPending> { auth.poll(code, now) }
        approved = true
        assertEquals(RealDebridCredentials(RealDebridCredentials.Kind.DEVICE, "ACC", "REF", "CID", "SEC", now.toEpochMilli() + 3_600_000), auth.poll(code, now))
        expect<RealDebridError.CodeExpired> { auth.poll(code, now.plusSeconds(601)) }
        Unit
    }

    @Test
    fun expiredTokenIsRefreshedAndStored() = runBlocking {
        var stored: RealDebridCredentials? = null
        val http = ScriptedTransport { request ->
            if (request.path.endsWith("oauth/v2/token")) {
                assertTrue("code=REF" in request.body!!)
                200 to """{"access_token":"NEU","expires_in":3600,"refresh_token":"REF2"}"""
            } else {
                assertEquals("Bearer NEU", request.headers["Authorization"])
                200 to """{"username":"frames","type":"premium","expiration":"2027-01-20T10:00:00.000Z"}"""
            }
        }
        val user = RealDebridAccount(device("ALT", now.toEpochMilli() + 10_000), http, { now }) { stored = it }.user()
        assertEquals("frames", user.username)
        assertTrue(user.isPremium)
        assertEquals("NEU", stored?.accessToken)
        assertEquals("REF2", stored?.refreshToken)
    }

    @Test
    fun rejectedTokenIsRetriedOnceAfterRefresh() = runBlocking {
        var calls = 0
        val http = ScriptedTransport { request ->
            if (request.path.endsWith("oauth/v2/token")) return@ScriptedTransport 200 to """{"access_token":"NEU","expires_in":3600,"refresh_token":"REF"}"""
            calls += 1
            if (request.headers["Authorization"] == "Bearer ALT") 401 to """{"error":"bad_token","error_code":8}"""
            else 200 to """{"username":"frames","type":"free"}"""
        }
        assertFalse(RealDebridAccount(device("ALT"), http).user().isPremium)
        assertEquals(2, calls)
    }

    @Test
    fun offlineDuringRefreshIsNotABadToken() {
        // Sonst verlöre man die Verbindung, nur weil der Fernseher beim Start noch kein Netz hat.
        val account = RealDebridAccount(device("ALT", now.toEpochMilli()), MockTransport(), { now })
        expect<FramesError.Network> { account.user() }
        assertEquals("ALT", account.currentCredentials.accessToken)
    }

    @Test
    fun troubleDuringRefreshKeepsTheConnection() {
        fun account(status: Int) = RealDebridAccount(device("ALT", now.toEpochMilli()), ScriptedTransport { status to "{}" }, { now })
        expect<RealDebridError.ServiceUnavailable> { account(502).user() }
        expect<RealDebridError.ServiceUnavailable> { account(503).user() }
        expect<RealDebridError.TooManyRequests> { account(429).user() }
        expect<RealDebridError.BadToken> { account(400).user() }
        expect<RealDebridError.BadToken> { account(401).user() }
    }

    @Test
    fun apiTokenErrorsBecomeReadableMessages() {
        val http = ScriptedTransport { 403 to """{"error":"permission_denied","error_code":9}""" }
        val error = expect<RealDebridError.NotPremium> { RealDebridAccount(RealDebridCredentials.apiToken("TOKEN"), http).user() }
        assertFalse("TOKEN" in error.message!!)
        assertTrue(RealDebridCredentials.looksLikeApiToken("ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789ABCDEFGHIJKLMNOP"))
        assertFalse(RealDebridCredentials.looksLikeApiToken("kein token"))
    }

    private fun torrentInfo(status: String, selected: Boolean, links: List<String> = emptyList(), progress: Int = 0): String {
        val on = if (selected) 1 else 0
        return """{"id":"T1","hash":"${HASH.uppercase()}","status":"$status","progress":$progress,
            "files":[{"id":1,"path":"/Show.S01E01.1080p.mkv","bytes":1000,"selected":$on},{"id":2,"path":"/Show.S01E02.1080p.mkv","bytes":1200,"selected":$on},
            {"id":3,"path":"/Sample.txt","bytes":5,"selected":0}],"links":[${links.joinToString(",") { "\"$it\"" }}]}"""
    }

    private fun resolver(http: HttpTransport) = RealDebridTorrentResolver(RealDebridAccount(RealDebridCredentials.apiToken("T"), http), pause = {})

    @Test
    fun cachedTorrentBecomesDownloadLink() = runBlocking {
        var selected: String? = null
        val http = ScriptedTransport { request ->
            val path = request.path
            when {
                path.endsWith("/torrents") -> 200 to "[]"
                path.endsWith("addMagnet") -> {
                    assertTrue("magnet%3A%3Fxt%3Durn%3Abtih%3A$HASH" in request.body!!)
                    201 to """{"id":"T1","uri":"x"}"""
                }
                path.endsWith("selectFiles/T1") -> { selected = request.body; 204 to "" }
                path.endsWith("info/T1") -> 200 to if (selected == null) torrentInfo("waiting_files_selection", false)
                else torrentInfo("downloaded", true, listOf("https://real-debrid.com/d/E02"), 100)
                path.endsWith("unrestrict/link") -> {
                    assertTrue("E02" in request.body!!)
                    200 to """{"download":"https://abc.download.real-debrid.com/d/E02/Show.S01E02.mkv"}"""
                }
                else -> 404 to "{}"
            }
        }
        assertEquals("https://abc.download.real-debrid.com/d/E02/Show.S01E02.mkv", resolver(http).resolve(TorrentRef(HASH, fileIndex = 1)))
        // Stremio zählt ab 0, Real-Debrid ab 1: fileIdx 1 ist die Datei mit der id 2.
        assertEquals("files=2", selected)
    }

    @Test
    fun torrentAlreadyInAccountIsReused() = runBlocking {
        val http = ScriptedTransport { request ->
            when {
                request.path.endsWith("/torrents") -> 200 to """[{"id":"T1","hash":"$HASH","status":"downloaded"}]"""
                request.path.endsWith("info/T1") -> 200 to torrentInfo("downloaded", true, listOf("https://real-debrid.com/d/E01", "https://real-debrid.com/d/E02"), 100)
                request.path.endsWith("unrestrict/link") -> {
                    assertTrue("E01" in request.body!!)
                    200 to """{"download":"https://dl.example/E01.mkv"}"""
                }
                else -> error("Unerwartete Anfrage")
            }
        }
        assertEquals("https://dl.example/E01.mkv", resolver(http).resolve(TorrentRef(HASH, episode = TorrentRef.Episode(1, 1))))
        assertFalse(http.paths.any { "addMagnet" in it })
    }

    @Test
    fun uncachedTorrentReportsProgressAndKeepsDownloading() {
        var selected = false
        val http = ScriptedTransport { request ->
            when {
                request.path.endsWith("/torrents") -> 200 to "[]"
                request.path.endsWith("addMagnet") -> 201 to """{"id":"T1"}"""
                request.path.endsWith("selectFiles/T1") -> { selected = true; 204 to "" }
                request.path.endsWith("info/T1") -> 200 to if (selected) torrentInfo("downloading", true, progress = 12) else torrentInfo("waiting_files_selection", false)
                else -> 404 to "{}"
            }
        }
        val error = expect<RealDebridError.NotCached> { resolver(http).resolve(TorrentRef(HASH, filename = "Show.S01E01.1080p.mkv")) }
        assertEquals(12, error.progress)
        assertTrue("12 %" in error.message!!)
        assertFalse("Der Download soll bei Real-Debrid weiterlaufen", http.paths.any { it.startsWith("DELETE") })
    }

    @Test
    fun deadTorrentIsRemovedAgain() {
        val http = ScriptedTransport { request ->
            when {
                request.path.endsWith("/torrents") -> 200 to "[]"
                request.path.endsWith("addMagnet") -> 201 to """{"id":"T9"}"""
                request.path.endsWith("info/T9") -> 200 to """{"id":"T9","hash":"x","status":"magnet_error","files":[],"links":[]}"""
                else -> 204 to ""
            }
        }
        assertEquals("Magnet fehlerhaft", expect<RealDebridError.TorrentFailed> { resolver(http).resolve(TorrentRef(HASH)) }.reason)
        assertTrue("DELETE /rest/1.0/torrents/delete/T9" in http.paths)
    }

    @Test
    fun choosesTheRightFile() {
        fun file(id: Int, path: String, bytes: Long) = RealDebridTorrent.File(id, path, bytes, false)
        fun choose(files: List<RealDebridTorrent.File>, ref: TorrentRef) = RealDebridTorrentResolver.chooseFile(files, ref)?.id
        val files = listOf(
            file(1, "/Pack/Show.S02E01.mkv", 900), file(2, "/Pack/Show.S02E02.mkv", 800), file(3, "/Pack/Show.2x03.mkv", 700),
            file(4, "/Pack/Extras/Making.Of.mp4", 5000), file(5, "/Pack/info.nfo", 1),
        )
        assertEquals(2, choose(files, TorrentRef(HASH, filename = "show.s02e02.mkv")))
        assertEquals(1, choose(files, TorrentRef(HASH, fileIndex = 0)))
        assertEquals(3, choose(files, TorrentRef(HASH, episode = TorrentRef.Episode(2, 3))))
        assertEquals("Ohne Hinweis die größte Videodatei", 4, choose(files, TorrentRef(HASH)))
        assertNull(choose(listOf(file(1, "/a.nfo", 1)), TorrentRef(HASH)))
    }

    @Test
    fun torrentsBecomePlayableOnlyWithDebrid() {
        val stream = Stream.from(
            parseObject("""{"name":"Torrentio\n4k","title":"Film.2160p.mkv\n👤 12","infoHash":"$HASH","fileIdx":0,"sources":["tracker:udp://tracker.example:1337","dht:$HASH"]}"""),
        )
        assertEquals(0, stream.fileIndex)
        assertEquals(2, stream.sources.size)
        val sourced = listOf(SourcedStream.of(stream, "Torrentio", 0))
        assertTrue(StreamRanker.ranked(TorrentStreams.prepare(sourced, "tt1", false)).isEmpty())
        val prepared = StreamRanker.ranked(TorrentStreams.prepare(sourced, "tt1", true)).single()
        assertTrue(prepared.isTorrentViaDebrid)
        assertEquals(StreamInfo.Service.REAL_DEBRID, prepared.info.service)
        val ref = TorrentLink.parse(prepared.stream.playableUrl!!)!!
        assertEquals(TorrentRef(HASH, 0, trackers = listOf("udp://tracker.example:1337")), ref)
        assertTrue(ref.magnet.startsWith("magnet:?xt=urn:btih:$HASH"))
    }

    @Test
    fun duplicateTorrentsAreDropped() {
        val other = Stream(infoHash = "f".repeat(40), name = "Torrentio\n720p", title = "Show.S01E03.720p.mkv")
        val items = listOf(
            SourcedStream.of(Stream(infoHash = HASH.uppercase(), fileIndex = 2, name = "Torrentio\n1080p", title = "Show.S01E03.1080p.mkv"), "Torrentio", 0),
            SourcedStream.of(
                Stream(url = "https://torrentio.strem.fun/resolve/realdebrid/KEY/$HASH/null/2/Show.S01E03.mkv", name = "[RD+] Torrentio\n1080p", title = "Show.S01E03.1080p.mkv"),
                "Torrentio RD", 1,
            ),
            SourcedStream.of(other, "Torrentio", 2), SourcedStream.of(other, "Anderes Addon", 3),
        )
        val prepared = TorrentStreams.prepare(items, "tt1:1:3", true)
        assertEquals("Doppelte Torrents und solche mit fertigem Debrid-Link fallen weg", listOf(1, 2), prepared.map { it.index })
        val ranked = StreamRanker.ranked(prepared)
        assertEquals("Fertige Debrid-Links stehen vor Torrents, die erst nachgefragt werden", 1, ranked.first().index)
        assertEquals(TorrentRef.Episode(1, 3), TorrentLink.parse(ranked[1].stream.url!!)?.episode)
    }

    @Test
    fun playerGetsAHintWithoutDebrid() = runBlocking {
        val link = TorrentLink.url(TorrentRef(HASH))
        assertTrue("Real-Debrid" in (StreamLinkResolver().resolve(link) as StreamLinkResolver.Outcome.Blocked).message)
        val outcome = StreamLinkResolver(torrents = { assertEquals(HASH, it.infoHash); "https://dl.example/film.mkv" }).resolve(link)
        assertEquals(StreamLinkResolver.Outcome.Play("https://dl.example/film.mkv"), outcome)
        val refused = StreamLinkResolver(torrents = { throw RealDebridError.NotCached(40) }).resolve(link)
        assertTrue("40 %" in (refused as StreamLinkResolver.Outcome.Blocked).message)
    }
}

class WebtorTests {
    private val link = "https://webtor.io/token/abc/stremio/resolve/eyJhbGciOiJIUzI1NiJ9.x.y"
    private val address = "https://webtor.io/token/abc/stremio/manifest.json"

    private fun outcome(reply: RedirectReply?) = runBlocking {
        StreamLinkResolver(probe = { _, _ -> reply ?: throw FramesError.Network("aus") }).resolve(link)
    }

    @Test
    fun recognisesTheAddon() {
        val installed = InstalledAddon(address, AddonManifest(Webtor.MANIFEST_ID, "Webtor.io"))
        assertTrue(Webtor.isWebtor(installed))
        assertTrue(Webtor.isSignedIn(installed))
        val bare = InstalledAddon("https://webtor.io/stremio/manifest.json", AddonManifest(Webtor.MANIFEST_ID, "Webtor.io", needsConfiguration = true))
        assertTrue(Webtor.isWebtor(bare))
        assertFalse(Webtor.isSignedIn(bare))
        assertFalse(Webtor.isWebtor(addon("Anderes")))
        assertTrue(Webtor.isWebtor(installed.copy(transportUrl = "https://mein.server/token/abc/stremio/manifest.json")))
    }

    @Test
    fun linksAreCheckedBeforePlayback() = runBlocking {
        val direct = "https://cdn.example/film.mkv"
        assertEquals(StreamLinkResolver.Outcome.Play(direct), StreamLinkResolver(probe = { _, _ -> error("Fremde Links werden nicht angefragt") }).resolve(direct))
        val file = "https://node.webtor.io/abc/film.mkv?token=1"
        assertEquals(StreamLinkResolver.Outcome.Play(file), outcome(RedirectReply(302, file)))
        val clip = outcome(RedirectReply(302, "https://webtor.io/pub/stremio/paywall-de.mp4?v=12345678"))
        assertTrue("bezahlten Webtor-Tarif" in (clip as StreamLinkResolver.Outcome.Blocked).message)
        for (status in listOf(401, 403, 404, 500, 503)) {
            val message = (outcome(RedirectReply(status)) as StreamLinkResolver.Outcome.Blocked).message
            assertFalse("Der Schlüssel gehört nicht in die Meldung", "abc" in message || "http" in message)
        }
        // Im Zweifel versucht es der Player.
        for (reply in listOf(null, RedirectReply(200), RedirectReply(302))) assertEquals(StreamLinkResolver.Outcome.Play(link), outcome(reply))
    }

    @Test
    fun addressesAsPeoplePasteThem() {
        assertEquals(address, AddonAddress.normalize("  $address\n"))
        assertEquals(address, AddonAddress.normalize("stremio://webtor.io/token/abc/stremio/manifest.json"))
        assertEquals(address, AddonAddress.normalize("webtor.io/token/abc/stremio"))
        assertEquals(address, AddonAddress.normalize("https://webtor.io/token/abc/stremio/configure"))
        assertEquals("https://addon.example/a%7Cb=1/manifest.json", AddonAddress.normalize("https://addon.example/a%7Cb=1/manifest.json"))
        for (bad in listOf("", "http://addon.example/manifest.json", "kein addon", "localhost")) assertNull(bad, AddonAddress.normalize(bad))
    }

    private val manifest = """{"id":"org.stremio.webtor.io","version":"0.1.0","name":"Webtor.io","types":["movie","series"],"resources":["stream","catalog","meta"],"stremioAddonsConfig":{"issuer":"x"}}"""
    private val collection = """{"result":{"addons":[
        {"transportUrl":"https://v3-cinemeta.strem.io/manifest.json","transportName":"","manifest":{"id":"com.linvo.cinemeta","name":"Cinemeta","version":"3.0.13","unbekannt":{"a":[1,2]}},"flags":{"official":true,"protected":true}},
        {"transportUrl":"https://debrid.example/geheim/manifest.json","manifest":{"id":"debrid","name":"Debrid"},"flags":{}}]}}"""

    private fun written(http: MockTransport) = http.requests.firstOrNull { it.path.endsWith("addonCollectionSet") }?.let { request ->
        val body = parseObject(request.body!!)
        assertEquals("AddonCollectionSet", body.string("type"))
        assertEquals("key", body.string("authKey"))
        body.objects("addons") { it }
    }

    @Test
    fun installAppendsAndKeepsEverythingElseAsItWas() = runBlocking {
        val http = MockTransport().on("webtor.io/token/abc", manifest).on("/api/addonCollectionGet", collection).on("/api/addonCollectionSet", """{"result":{"success":true}}""")
        assertEquals("Webtor.io", StremioApi(http).installAddon(address, "key").name)
        val addons = written(http)!!
        assertEquals(
            listOf("https://v3-cinemeta.strem.io/manifest.json", "https://debrid.example/geheim/manifest.json", address),
            addons.map { it.string("transportUrl") },
        )
        // Felder, die Frames nicht kennt, überleben den Weg hin und zurück.
        assertEquals("""{"a":[1,2]}""", addons[0].obj("manifest")!!["unbekannt"].toString())
        assertEquals(true, addons[0].obj("flags")!!.bool("protected"))
        assertNotNull(addons[2].obj("manifest")!!["stremioAddonsConfig"])
        assertEquals(false, addons[2].obj("flags")!!.bool("official"))
    }

    @Test
    fun newAddressReplacesTheOldOneInPlace() = runBlocking {
        val http = MockTransport().on("webtor.io/token/neu", manifest)
            .on("/api/addonCollectionGet", """{"result":{"addons":[{"transportUrl":"https://webtor.io/token/alt/stremio/manifest.json","manifest":{"id":"org.stremio.webtor.io","name":"Webtor.io"}},{"transportUrl":"https://debrid.example/manifest.json","manifest":{"id":"debrid"}}]}}""")
            .on("/api/addonCollectionSet", """{"result":{"success":true}}""")
        StremioApi(http).installAddon("https://webtor.io/token/neu/stremio/manifest.json", "key")
        assertEquals(listOf("https://webtor.io/token/neu/stremio/manifest.json", "https://debrid.example/manifest.json"), written(http)!!.map { it.string("transportUrl") })
    }

    @Test
    fun nothingIsWrittenWhenThereIsNothingToDoOrSomethingIsOff() {
        // Schon installiert.
        var http = MockTransport().on("debrid.example", """{"id":"debrid","name":"Debrid"}""").on("/api/addonCollectionGet", collection)
        runBlocking { StremioApi(http).installAddon("https://debrid.example/geheim/manifest.json", "key") }
        assertNull(written(http))
        // Noch nicht eingerichtet: die Adresse ohne Schlüssel.
        http = MockTransport().on("webtor.io/stremio", """{"id":"org.stremio.webtor.io","behaviorHints":{"configurationRequired":true}}""").on("/api/addonCollectionGet", collection)
        expect<FramesError.Api> { StremioApi(http).installAddon("https://webtor.io/stremio/manifest.json", "key") }
        assertNull(written(http))
        // Die Liste des Kontos kommt nicht lesbar an: lieber abbrechen als die Addons überschreiben.
        for (reply in listOf("""{"result":{"addons":[]}}""", """{"result":{}}""", """{"result":{"addons":[7]}}""", """{"error":{"code":1,"message":"Session does not exist"}}""")) {
            http = MockTransport().on("webtor.io/token/abc", manifest).on("/api/addonCollectionGet", reply).on("/api/addonCollectionSet", """{"result":{"success":true}}""")
            expect<FramesError> { StremioApi(http).installAddon(address, "key") }
            assertNull(written(http))
        }
        // Keine Addon-Adresse.
        http = MockTransport().on("example.org", "<html>")
        expect<FramesError.Decoding> { StremioApi(http).installAddon("https://example.org/manifest.json", "key") }
        assertTrue(http.requests.all { "example.org" in it.url })
    }
}

class ConnectionCheckTests {
    private fun check(http: HttpTransport) = AddonClient(http).let { ConnectionCheck(StremioApi(http), it, ContentService(it)) }

    @Test
    fun realDebridStates() = runBlocking {
        val now = Instant.ofEpochSecond(1_800_000_000)
        val check = check(MockTransport())
        assertEquals(ConnectionCheckItem.State.SKIPPED, check.realDebrid(null).state)
        fun account(json: String) = RealDebridAccount(RealDebridCredentials.apiToken("T"), MockTransport().on("/user", json))
        val item = check.realDebrid(account("""{"username":"frames","type":"premium","expiration":"${now.plusSeconds(3 * 86_400 + 60)}"}"""), now)
        assertEquals("Weniger als eine Woche Premium ist eine Warnung", ConnectionCheckItem.State.WARNING, item.state)
        assertEquals("frames · Premium noch 3 Tage", item.detail)
        assertEquals(ConnectionCheckItem.State.FAILED, check.realDebrid(account("""{"username":"frames","type":"free"}"""), now).state)
    }

    @Test
    fun sourcesCountTorrentsOnlyWithDebrid() = runBlocking {
        val both = MockTransport().on("/stream/movie/tt1375666.json", """{"streams":[{"name":"Torrentio\n1080p","infoHash":"$HASH"},{"name":"[RD+] X","url":"https://dl.example/a.mkv"}]}""")
        assertEquals("1 abspielbare Quellen · 1 direkt", check(both).sources(listOf(addon("Torrentio")), false).detail)
        assertEquals("2 abspielbare Quellen · 1 direkt · 1 Torrents über Real-Debrid", check(both).sources(listOf(addon("Torrentio")), true).detail)
        val only = MockTransport().on("/stream/movie/tt1375666.json", """{"streams":[{"name":"Torrentio","infoHash":"$HASH"}]}""")
        val item = check(only).sources(listOf(addon("Torrentio")), false)
        assertEquals(ConnectionCheckItem.State.FAILED, item.state)
        assertTrue("ohne Real-Debrid" in item.detail)
    }

    @Test
    fun addonsThatDoNotAnswerAreNamedWithoutAddress() = runBlocking {
        val http = MockTransport().on("gut.example/manifest.json", """{"id":"gut","name":"Gut","types":["movie"],"resources":["stream"]}""")
        val item = check(http).addons(listOf(addon("Gut", "https://gut.example"), addon("Kaputt", "https://kaputt.example/geheim")))
        assertEquals(ConnectionCheckItem.State.WARNING, item.state)
        assertEquals("1 von 2 antworten · Probleme: Kaputt", item.detail)
    }
}
