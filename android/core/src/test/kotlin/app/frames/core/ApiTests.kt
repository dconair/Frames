package app.frames.core

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Liest echte, gekürzte Antworten von Cinemeta und der Konto-API. */
class DecodingTests {
    @Test
    fun manifest() {
        val manifest = AddonManifest.from(parseObject(fixture("manifest")))
        assertEquals("com.linvo.cinemeta", manifest.id)
        assertEquals("Cinemeta", manifest.name)
        assertEquals(listOf("movie", "series"), manifest.types)
        assertEquals(listOf("catalog", "meta", "addon_catalog"), manifest.resources.map { it.name })
        assertEquals(listOf("tt"), manifest.idPrefixes)
        val popular = manifest.catalogs.first()
        assertEquals("Popular", popular.name)
        assertTrue(popular.supportsSearch)
        assertTrue(popular.supportsPaging)
        assertFalse(popular.hasRequiredExtra)
        assertTrue("Der Jahreskatalog verlangt ein Genre und taugt nicht als Home-Reihe", manifest.catalogs.first { it.id == "year" }.hasRequiredExtra)
    }

    @Test
    fun catalogExtraInLegacyNotation() {
        val catalog = ManifestCatalog.from(parseObject("""{"type":"movie","id":"old","extraSupported":["search","skip"],"extraRequired":["search"]}"""))!!
        assertTrue(catalog.isSearchOnly)
        assertTrue(catalog.supportsPaging)
    }

    @Test
    fun addonCollection() = runBlocking {
        val addons = StremioApi(MockTransport().on("addonCollectionGet", fixture("addonCollection"))).addonCollection("key")
        assertEquals(7, addons.size)
        assertEquals("Cinemeta", addons.first().manifest.name)
        assertTrue(addons.first().isOfficial)
        assertEquals("https://v3-cinemeta.strem.io", addons.first().baseUrl)
        // Das lokale Addon der Desktop-App und das im alten Protokoll sind von hier nicht ansprechbar.
        assertEquals(5, addons.reachable.size)
        assertFalse(addons.reachable.any { "127.0.0.1" in it.transportUrl })
        // Ressourcen in Objektform tragen eigene Typen und Präfixe.
        val local = addons.last()
        assertEquals(listOf("local:", "bt:"), local.manifest.resources.first().idPrefixes)
        assertTrue(local.supports("stream", "movie", "tt123"))
        assertFalse(local.supports("meta", "movie", "tt123"))
        assertTrue(addons.homeCatalogs().isNotEmpty())
        assertTrue(addons.homeCatalogs().none { it.catalog.hasRequiredExtra })
        assertEquals("Cinemeta", addons.providing("meta", "series", "tt0903747").first().manifest.name)
        assertFalse("Die Adresse gehört in keine Ausgabe", "strem.io" in addons.first().toString())
    }

    @Test
    fun catalogPage() {
        val page = CatalogPage.from(parseObject(fixture("catalog")))
        assertEquals(3, page.metas.size)
        assertTrue(page.hasMore)
        val first = page.metas.first()
        assertEquals("tt7526136", first.id)
        assertEquals("movie", first.type)
        assertEquals(listOf("David Ayer"), first.directors)
        assertEquals("7.2", first.imdbRating)
        assertNotNull(first.poster)
        assertNotNull(first.released)
    }

    @Test
    fun seriesMeta() {
        val meta = Meta.from(parseObject(fixture("meta")).obj("meta")!!)
        assertEquals("Breaking Bad", meta.name)
        assertTrue(meta.isSeries)
        assertEquals(listOf(1, 2), meta.seasons)
        assertEquals("director ist hier null", emptyList<String>(), meta.directors)
        assertEquals("49 min", meta.runtime)
        val episodes = meta.episodes(1)
        assertEquals(3, episodes.size)
        assertEquals(episodes.map { it.episode ?: 0 }.sorted(), episodes.map { it.episode ?: 0 })
        assertEquals(episodes.first().id, meta.streamId(episodes.first()))
        assertTrue(episodes.first().id.startsWith("tt0903747:1:"))
        assertNotNull(episodes.first().code)
        assertNotNull(episodes.first().released)
    }

    @Test
    fun oneBrokenEntryDoesNotLoseTheList() {
        val page = CatalogPage.from(
            parseObject("""{"metas":[{"id":"tt1","type":"movie","name":"A","imdbRating":8.1,"runtime":101},{"name":"ohne id"},"quatsch",{"id":"tt2","type":"movie","name":"B","genre":"Drama","director":"X"}]}"""),
        )
        assertEquals(listOf("tt1", "tt2"), page.metas.map { it.id })
        assertEquals("8.1", page.metas[0].imdbRating)
        assertEquals("101", page.metas[0].runtime)
        assertEquals(listOf("Drama"), page.metas[1].genres)
        assertEquals(listOf("X"), page.metas[1].directors)
    }

    @Test
    fun specialsComeLast() {
        val meta = Meta("tt1", "series", "X", videos = listOf(Video("a", "Special", 0, 1), Video("b", "Pilot", 1, 1), Video("c", "Zwei", 2, 1)))
        assertEquals(listOf(1, 2, 0), meta.seasons)
    }

    @Test
    fun libraryItems() = runBlocking {
        val http = MockTransport().on(
            "datastoreGet",
            """
            {"result":[
             {"_id":"tt1","name":"Angefangen","type":"movie","poster":"https://img.example/1","removed":false,"temp":false,
              "_mtime":"2026-11-01T10:00:00.000Z","state":{"lastWatched":"2026-11-10T20:00:00.000Z","timeOffset":1800000,"duration":7200000,"video_id":"tt1","timesWatched":0}},
             {"_id":"tt2","name":"Fertig","type":"movie","removed":false,"temp":false,"_mtime":"2026-11-05T10:00:00.000Z",
              "state":{"lastWatched":"2026-11-12T20:00:00.000Z","timeOffset":7100000,"duration":7200000,"timesWatched":1}},
             {"_id":"tt3","name":"Nur Stand","type":"series","removed":true,"temp":true,
              "state":{"lastWatched":"2026-11-13T20:00:00.000Z","timeOffset":600000,"duration":2400000,"video_id":"tt3:1:2"}},
             {"_id":"tt4","name":"Entfernt","type":"movie","removed":true,"temp":false,"state":{"timeOffset":600000,"duration":2400000}},
             {"kaputt":true}
            ]}
            """,
        )
        val items = StremioApi(http).libraryItems("key")
        assertEquals(4, items.size)
        assertEquals(listOf("tt2", "tt1"), items.library.map { it.id })
        assertEquals(listOf("tt3", "tt1"), items.continueWatching.map { it.id })
        assertEquals(0.25, items[0].progress!!, 0.001)
        assertEquals("tt3:1:2", items[2].videoId)
    }
}

class ApiTests {
    @Test
    fun loginSendsCredentialsAndReturnsSession() = runBlocking {
        val http = MockTransport().on("/api/login", """{"result":{"authKey":"abc123","user":{"_id":"u1","email":"du@beispiel.de"}}}""")
        assertEquals(AuthSession("abc123", "u1", "du@beispiel.de"), StremioApi(http).login("du@beispiel.de", "geheim"))
        val request = http.requests.first()
        assertEquals("POST", request.method)
        assertEquals("https://api.strem.io/api/login", request.url)
        val body = parseObject(request.body!!)
        assertEquals("Login", body.string("type"))
        assertEquals("du@beispiel.de", body.string("email"))
        assertEquals("geheim", body.string("password"))
    }

    @Test
    fun errorsSurface() {
        val wrong = MockTransport().on("/api/login", """{"error":{"code":3,"message":"Wrong passphrase","wrongPass":true}}""")
        assertEquals(FramesError.Api(3, "Wrong passphrase"), expect<FramesError> { StremioApi(wrong).login("a@b.c", "x") })
        val broken = MockTransport().on("/api/login", "Bad Gateway", 502)
        assertEquals(FramesError.Http(502), expect<FramesError> { StremioApi(broken).login("a@b.c", "x") })
        assertTrue(FramesError.Api(7, "Your password needs to be reset due to security reasons.").requiresPasswordReset)
        assertFalse(FramesError.Api(2, "Wrong password").requiresPasswordReset)
    }

    @Test
    fun resourceUrls() {
        // Debrid-Addons tragen ihre Einstellungen als Pfadteil in der Adresse.
        assertEquals(
            "https://debrid.example/realdebrid=KEY%7Csort=quality/stream/series/tt0903747%3A1%3A7.json",
            AddonClient.resourceUrl(addon("Debrid", "https://debrid.example/realdebrid=KEY%7Csort=quality"), "stream", "series", "tt0903747:1:7"),
        )
        assertEquals(
            "https://v3-cinemeta.strem.io/catalog/movie/top/search=Zw%C3%B6lf%20Uhr%20%26%20mehr&skip=50.json",
            AddonClient.resourceUrl(addon("Cinemeta", "https://v3-cinemeta.strem.io"), "catalog", "movie", "top", listOf("search" to "Zwölf Uhr & mehr", "skip" to "50")),
        )
        // Unkodierte Striche in der Adresse dürfen das Addon nicht unerreichbar machen.
        assertTrue(addon("Torrentio", "https://torrentio.example/providers=a,b|sort=size").isReachable)
        val legacy = InstalledAddon("https://opensubtitles.strem.io/stremio/v1", AddonManifest("old", "Alt"))
        assertNull(legacy.baseUrl)
        assertFalse(legacy.isReachable)
        assertThrows(FramesError.InvalidUrl::class.java) { AddonClient.resourceUrl(legacy, "subtitles", "movie", "tt1") }
    }

    @Test
    fun streamsMergeAcrossAddonsAndSurviveFailures() = runBlocking {
        val http = MockTransport()
            .on(
                "a.example/stream/movie/tt1.json",
                """
                {"streams":[
                  {"name":"[RD+] A\n2160p","description":"Film.2160p.DV.Atmos.mkv\n58.2 GB","url":"https://dl.example/a.mkv","behaviorHints":{"bingeGroup":"a|2160p","filename":"Film.2160p.DV.Atmos.mkv","videoSize":62491000000}},
                  {"name":"A 1080p","infoHash":"0123456789abcdef0123456789abcdef01234567","fileIdx":0}
                ]}
                """,
            )
            .on("b.example/stream", "kaputt", 500)
            .on("c.example/stream/movie/tt1.json", """{"streams":[{"title":"C 720p","url":"https://dl.example/c.mp4"}]}""")
        val addons = listOf(
            addon("A", "https://a.example"), addon("B", "https://b.example"), addon("C", "https://c.example"),
            addon("Nur Serien", "https://d.example", types = listOf("series")), addon("Lokal", "http://127.0.0.1:11470/local-addon"),
        )
        val streams = ContentService(AddonClient(http)).streams("movie", "tt1", addons)
        assertEquals(listOf("A", "A", "C"), streams.map { it.addonName })
        assertEquals("Die Angabe des Addons schlägt die aus dem Text", 62_491_000_000, streams[0].info.sizeBytes)
        assertEquals(StreamKind.Torrent, streams[1].stream.kind)
        assertFalse(http.requests.any { "d.example" in it.url || "127.0.0.1" in it.url })
        // Nur direkte Links bleiben übrig, der beste zuerst.
        assertEquals(listOf("https://dl.example/a.mkv", "https://dl.example/c.mp4"), StreamRanker.ranked(streams).map { it.stream.playableUrl })
    }

    @Test
    fun metaFallsBackToNextAddon() = runBlocking {
        val http = MockTransport().on("first.example/meta", "{}", 404)
            .on("second.example/meta/movie/tt1.json", """{"meta":{"id":"tt1","type":"movie","name":"Gefunden"}}""")
        val addons = listOf(addon("Eins", "https://first.example", listOf("meta")), addon("Zwei", "https://second.example", listOf("meta")))
        assertEquals("Gefunden", ContentService(AddonClient(http)).meta("movie", "tt1", addons).name)
    }

    @Test
    fun searchSkipsEmptyCatalogs() = runBlocking {
        val http = MockTransport().on("a.example/catalog/movie/top/search=dune.json", """{"metas":[{"id":"tt1","type":"movie","name":"Dune"}]}""")
            .on("a.example/catalog/series/top/search=dune.json", """{"metas":[]}""")
        val search = listOf(CatalogExtra("search"))
        val source = addon(
            "A", "https://a.example", listOf("catalog"),
            catalogs = listOf(ManifestCatalog("movie", "top", "Filme", search), ManifestCatalog("series", "top", "Serien", search), ManifestCatalog("movie", "neu", "Ohne Suche")),
        )
        val results = ContentService(AddonClient(http)).search("  dune ", listOf(source))
        assertEquals(1, results.size)
        assertEquals("Filme", results.first().first.title)
        assertEquals("Dune", results.first().second.first().name)
        assertEquals(2, http.requests.size)
    }
}

class WatchProgressTests {
    private val now = Instant.ofEpochSecond(1_794_672_000)

    private fun progress(position: Double, duration: Double = 3600.0, video: String = "tt1:1:2") =
        WatchProgress("tt1", "series", "Serie", "https://img.example/p", video, position, duration)

    private val JsonObject.state get() = obj("state")!!

    @Test
    fun existingItemKeepsUnknownFields() {
        val existing = parseObject(
            """{"_id":"tt1","name":"Serie","type":"series","removed":false,"temp":false,"_ctime":"2026-01-01T00:00:00.000Z","eigenesFeld":{"bleibt":true},
            "state":{"timeOffset":1000,"duration":2000,"video_id":"tt1:1:1","timesWatched":3,"watched":"abc","noNotif":true}}""",
        )
        val item = LibraryProgress.apply(progress(600.0), existing, now)
        assertEquals("Ein Bibliothekseintrag bleibt in der Bibliothek", false, item.bool("removed"))
        assertEquals("2026-01-01T00:00:00.000Z", item.string("_ctime"))
        assertNotNull(item["eigenesFeld"])
        assertEquals("abc", item.state.string("watched"))
        assertEquals(true, item.state.bool("noNotif"))
        assertEquals("600000", item.state["timeOffset"].toString())
        assertEquals("3600000", item.state["duration"].toString())
        assertEquals("tt1:1:2", item.state.string("video_id"))
        assertEquals(3, item.state.int("timesWatched"))
        assertEquals(StremioDate.format(now), item.string("_mtime"))
        assertEquals(StremioDate.format(now), item.state.string("lastWatched"))
    }

    @Test
    fun unknownTitleGetsTemporaryItem() {
        val item = LibraryProgress.apply(progress(600.0), null, now)
        assertEquals("tt1", item.string("_id"))
        assertEquals(true, item.bool("removed"))
        assertEquals(true, item.bool("temp"))
        assertEquals("https://img.example/p", item.string("poster"))
        // Der Eintrag muss sich so lesen lassen, wie Frames die Bibliothek liest.
        val decoded = LibraryItem.from(item)!!
        assertFalse(decoded.isInLibrary)
        assertTrue(decoded.isContinueWatching)
        assertEquals("tt1:1:2", decoded.videoId)
        assertEquals(600.0 / 3600.0, decoded.progress!!, 0.001)
        assertEquals(now, decoded.modified)
    }

    @Test
    fun finishingResetsOffsetAndCountsOnce() {
        var item = LibraryProgress.apply(progress(3500.0), null, now)
        assertEquals(0, item.state.int("timeOffset"))
        assertEquals(1, item.state.int("timesWatched"))
        assertEquals(1, item.state.int("flaggedWatched"))
        // Ein zweites Speichern am Ende derselben Folge zählt nicht noch einmal.
        item = LibraryProgress.apply(progress(3590.0), item, now)
        assertEquals(1, item.state.int("timesWatched"))
        // Die nächste Folge zu Ende zu sehen zählt wieder.
        item = LibraryProgress.apply(progress(3590.0, video = "tt1:1:3"), item, now)
        assertEquals(2, item.state.int("timesWatched"))
    }

    @Test
    fun worthSavingAndResume() {
        assertFalse(progress(5.0).isWorthSaving)
        assertTrue(progress(20.0).isWorthSaving)
        assertFalse(progress(20.0, 0.0).isWorthSaving)
        assertFalse(progress(Double.NaN).isWorthSaving)
        val items = listOf(
            LibraryItem("tt1", "A", "series", timeOffset = 600_000.0, duration = 3_600_000.0, videoId = "tt1:1:2"),
            LibraryItem("tt2", "B", "movie", timeOffset = 3_550_000.0, duration = 3_600_000.0, videoId = "tt2"),
            LibraryItem("tt3", "C", "movie", timeOffset = 5_000.0, duration = 3_600_000.0, videoId = "tt3"),
        )
        assertEquals(600.0, items.resumePosition("tt1", "tt1:1:2")!!, 0.0)
        assertNull("Andere Folge beginnt von vorn", items.resumePosition("tt1", "tt1:1:3"))
        assertNull("Fast zu Ende beginnt von vorn", items.resumePosition("tt2", "tt2"))
        assertNull(items.resumePosition("tt3", "tt3"))
        assertNull(items.resumePosition("tt9", "tt9"))
    }

    @Test
    fun saveProgressReadsThenWrites() = runBlocking {
        val http = MockTransport()
            .on("datastoreGet", """{"result":[{"_id":"tt1","name":"Serie","type":"series","removed":false,"temp":false,"fremd":7,"state":{"timeOffset":0,"duration":0,"timesWatched":0}}]}""")
            .on("datastorePut", """{"result":{"success":true}}""")
        val saved = StremioApi(http).saveProgress(progress(600.0), "key", now)!!
        assertEquals(600_000.0, saved.timeOffset, 0.0)
        assertTrue(saved.isInLibrary)
        assertEquals(listOf("/api/datastoreGet", "/api/datastorePut"), http.requests.map { it.path })
        assertEquals(listOf("tt1"), parseObject(http.requests[0].body!!).strings("ids"))
        val put = parseObject(http.requests[1].body!!)
        assertEquals("libraryItem", put.string("collection"))
        assertEquals("key", put.string("authKey"))
        val change = put.objects("changes") { it }.first()
        assertEquals(7, change.int("fremd"))
        assertEquals("tt1:1:2", change.state.string("video_id"))
    }

    @Test
    fun withoutReadEntryNothingIsWritten() {
        val http = MockTransport().on("datastoreGet", """{"error":{"code":1,"message":"Session does not exist"}}""")
        assertEquals(FramesError.Api(1, "Session does not exist"), expect<FramesError> { StremioApi(http).saveProgress(progress(600.0), "alt", now) })
        assertEquals(1, http.requests.size)
    }
}
