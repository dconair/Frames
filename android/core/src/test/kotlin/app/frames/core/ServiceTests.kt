package app.frames.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class JellyfinTests {
    private val base = "http://jf.local:8096"
    private val server = JellyfinServer(base, "Wohnzimmer", "u1", "dav", "TOKEN", "dev")
    private val publicInfo = """{"ServerName":"Wohnzimmer","Version":"10.11.2","Id":"srv"}"""
    private val session = """{"AccessToken":"TOKEN","User":{"Id":"u1","Name":"dav"}}"""
    private val movie = """
        {"Id":"m1","Name":"Dune: Part Two","Type":"Movie","ProductionYear":2024,"Overview":"Paul.","RunTimeTicks":99000000000,
         "CommunityRating":8.3,"Genres":["Sci-Fi"],"ProviderIds":{"Imdb":"tt15239678","Tmdb":"693134"},
         "ImageTags":{"Primary":"a","Logo":"b","Thumb":"c"},"BackdropImageTags":["d"],
         "UserData":{"PlaybackPositionTicks":12000000000,"PlayedPercentage":12.5},
         "MediaSources":[{"Id":"src1","Container":"mkv","Size":61234567890,"Path":"/media/Dune.Part.Two.2024.2160p.REMUX.mkv",
           "MediaStreams":[{"Type":"Video","Codec":"hevc","Width":3840,"Height":2160,"VideoRangeType":"DOVIWithHDR10"},
                           {"Type":"Audio","Codec":"truehd","Channels":8,"Profile":"Dolby TrueHD + Dolby Atmos","Language":"eng"}]}]}"""

    private fun auth(http: HttpTransport) = JellyfinAuth(base, "Fire TV", "dev", http)
    private fun client(http: HttpTransport = MockTransport()) = JellyfinClient(server, "x", http)
    private fun path(url: String?) = UrlParts.parse(url!!)!!.path

    @Test
    fun normalizesAddresses() {
        assertEquals("http://192.168.1.5:8096", Jellyfin.normalize("192.168.1.5:8096"))
        assertEquals("https://jf.example.com", Jellyfin.normalize("https://jf.example.com/web/#/home.html"))
        assertEquals("https://example.com/jellyfin", Jellyfin.normalize("https://example.com/jellyfin/web/index.html"))
        assertEquals("https://example.com/jellyfin", Jellyfin.normalize("https://example.com/jellyfin/"))
        assertNull(Jellyfin.normalize(""))
        assertNull(Jellyfin.normalize("kein server"))
    }

    @Test
    fun authorizationHeader() {
        val header = Jellyfin.authorization("Fire TV", "abc", "T")
        assertEquals("MediaBrowser Client=\"Frames\", Device=\"Fire TV\", DeviceId=\"abc\", Version=\"0.5.0\", Token=\"T\"", header)
        assertFalse("Token" in Jellyfin.authorization("x", "y", null))
    }

    @Test
    fun signInWithPassword() = runBlocking {
        val http = MockTransport().on("System/Info/Public", publicInfo).on("Users/AuthenticateByName", session)
        assertEquals(server, auth(http).signIn("dav", "geheim"))
        assertEquals("""{"Username":"dav","Pw":"geheim"}""", http.requests.last().body)
        expect<JellyfinError.WrongCredentials> {
            auth(MockTransport().on("System/Info/Public", publicInfo).on("Users/AuthenticateByName", "{}", 401)).signIn("a", "b")
        }
        expect<JellyfinError.NotJellyfin> { auth(MockTransport().on("System/Info/Public", "<html></html>")).publicInfo() }
        Unit
    }

    @Test
    fun quickConnect() = runBlocking {
        val open = """{"Secret":"S3CR3T","Code":"482913","Authenticated":false}"""
        val http = MockTransport().on("QuickConnect/Initiate", open).on("QuickConnect/Connect", open)
        val code = auth(http).initiateQuickConnect()
        assertEquals(JellyfinQuickConnect("482913", "S3CR3T"), code)
        expect<JellyfinError.QuickConnectPending> { auth(http).pollQuickConnect(code) }
        val confirmed = MockTransport().on("QuickConnect/Connect", """{"Secret":"S3CR3T","Authenticated":true}""")
            .on("System/Info/Public", publicInfo).on("Users/AuthenticateWithQuickConnect", session)
        assertEquals(server, auth(confirmed).pollQuickConnect(code))
        expect<JellyfinError.QuickConnectDisabled> { auth(MockTransport().on("QuickConnect/Initiate", "{}", 401)).initiateQuickConnect() }
        Unit
    }

    @Test
    fun itemDecodingAndMeta() {
        val item = JellyfinItem.from(parseObject(movie))!!
        assertEquals("tt15239678", item.imdbId)
        assertEquals(0.125, item.progress!!, 0.001)
        val meta = client().meta(item)
        assertEquals("tt15239678", meta.id)
        assertEquals("movie", meta.type)
        assertEquals("165 min", meta.runtime)
        assertEquals("/Items/m1/Images/Logo", path(meta.logo))
        assertEquals("/Items/m1/Images/Backdrop", path(meta.background))
        assertEquals("/Items/m1/Images/Thumb", path(client().landscapeUrl(item)))
        assertEquals("8.3", meta.imdbRating)
    }

    @Test
    fun streamsCarryBadgesAndHeaders() {
        val stream = client().streams(JellyfinItem.from(parseObject(movie))!!).single()
        assertEquals("/Videos/m1/stream", path(stream.url))
        assertTrue("static=true" in stream.url!! && "mediaSourceId=src1" in stream.url!!)
        assertTrue("Token=\"TOKEN\"" in stream.requestHeaders["Authorization"]!!)
        val info = StreamInfo.of(stream)
        assertEquals(StreamInfo.Resolution.UHD, info.resolution)
        assertEquals(StreamInfo.DynamicRange.DOLBY_VISION, info.dynamicRange)
        assertEquals(StreamInfo.Service.JELLYFIN, info.service)
        assertEquals(true, info.isCached)
        assertEquals(StreamInfo.Audio.ATMOS, info.audio)
    }

    @Test
    fun findsEpisodeByImdbNumber() = runBlocking {
        val http = MockTransport()
            .on("Shows/s1/Episodes", """{"Items":[{"Id":"e1","Type":"Episode","ParentIndexNumber":1,"IndexNumber":1},{"Id":"e2","Name":"Cat's in the Bag","Type":"Episode","ParentIndexNumber":1,"IndexNumber":2}]}""")
            .on("ids=e2", """{"Items":[{"Id":"e2","Type":"Episode","MediaSources":[{"Id":"x","Container":"mkv","MediaStreams":[{"Type":"Video","Width":1920,"Height":1080}]}]}]}""")
            .on("searchTerm=Breaking", """{"Items":[{"Id":"s9","Name":"Breaking Bad","Type":"Series","ProviderIds":{"Imdb":"tt9999999"}},{"Id":"s1","Name":"Breaking Bad","Type":"Series","ProviderIds":{"Imdb":"tt0903747"}}]}""")
        val stream = client(http).streams("tt0903747:1:2", "series", "Breaking Bad", 2008).single()
        assertEquals("/Videos/e2/stream", path(stream.url))
        assertTrue("1080p" in stream.title!!)
    }

    @Test
    fun matchingByNameNeedsSameYearWithoutImdb() {
        val items = JellyfinItem.list("""[{"Id":"a","Name":"Dune","ProductionYear":1984},{"Id":"b","Name":"Dune","ProductionYear":2021}]""")
        assertEquals("b", JellyfinClient.bestMatch(items, null, "Dune", 2021)?.id)
        assertNull(JellyfinClient.bestMatch(items, null, "Dune", 2000))
    }
}

class SegmentTests {
    private val introDb = """{"imdb_id":"tt0903747","season":1,"episode":2,"intro":{"start_sec":314.5,"end_sec":331,"start_ms":314500,"end_ms":331000},"recap":null,"outro":{"start_sec":2843,"end_sec":2901}}"""
    private val aniSkip = """{"found":true,"results":[{"interval":{"startTime":28.783,"endTime":118.783},"skipType":"op"},
        {"interval":{"startTime":1387.996,"endTime":1500},"skipType":"ed"},{"interval":{"startTime":132.773,"endTime":201.296},"skipType":"recap"}]}"""

    private fun kinds(segments: MediaSegments) = segments.segments.map { it.kind }

    @Test
    fun episodeRefs() {
        assertEquals(EpisodeRef.Imdb("tt0903747", 1, 2), EpisodeRef.parse("tt0903747:1:2"))
        assertEquals(EpisodeRef.Kitsu(1376, 5), EpisodeRef.parse("kitsu:1376:5"))
        assertNull(EpisodeRef.parse("tt0133093"))
        assertNull(EpisodeRef.parse("yt_id:UC123:abc"))
    }

    @Test
    fun introDbAnswer() {
        val segments = SegmentService.parseIntroDb(parseObject(introDb))
        assertEquals(listOf(SegmentKind.INTRO, SegmentKind.CREDITS), kinds(segments))
        assertEquals(331.0, segments.skippable(320.0, 2900.0)?.end)
        assertNull("Eine Sekunde vor dem Ende lohnt kein Sprung.", segments.skippable(330.0, 2900.0))
        assertNull(segments.skippable(200.0, 2900.0))
        assertEquals(2843.0, segments.creditsStart(2905.0))
        assertNull("Eine Marke hinter dem Ende stammt von einer anderen Schnittfassung.", segments.creditsStart(2700.0))
    }

    @Test
    fun theIntroDbAnswerDropsEmptyAndEarlyCredits() {
        val segments = SegmentService.parseTheIntroDb(
            parseObject("""{"intro":[{"start_ms":530066,"end_ms":580416}],"recap":[{"start_ms":0,"end_ms":0}],"credits":[{"start_ms":530572,"end_ms":579474},{"start_ms":4392676,"end_ms":null}]}"""),
        )
        assertFalse("Ein Rückblick von 0 bis 0 ist keiner.", SegmentKind.RECAP in kinds(segments))
        assertEquals(SegmentKind.INTRO, segments.skippable(540.0, 4550.0)?.kind)
        // Der frühe „credits“-Abschnitt ist der Vorspann und darf den Countdown nicht auslösen.
        assertEquals(4392.676, segments.creditsStart(4550.0))
        assertEquals(4550.0, segments.segments.last().end(4550.0), 0.0)
    }

    @Test
    fun aniSkipAnswerAndMerge() {
        val segments = SegmentService.parseAniSkip(parseObject(aniSkip))
        assertEquals(listOf(SegmentKind.INTRO, SegmentKind.RECAP, SegmentKind.CREDITS), kinds(segments))
        assertEquals(1387.996, segments.creditsStart(1500.0))
        val merged = MediaSegments.merged(
            listOf(
                MediaSegments(listOf(MediaSegment(SegmentKind.INTRO, 10.0, 40.0, SegmentSource.INTRO_DB))),
                MediaSegments(listOf(MediaSegment(SegmentKind.INTRO, 12.0, 41.0, SegmentSource.THE_INTRO_DB), MediaSegment(SegmentKind.RECAP, 0.0, 9.0, SegmentSource.THE_INTRO_DB))),
            ),
        )
        assertEquals(listOf(SegmentKind.RECAP, SegmentKind.INTRO), kinds(merged))
        assertEquals(SegmentSource.INTRO_DB, merged.segments.last().source)
    }

    @Test
    fun serviceAsksTheRightDatabases() = runBlocking {
        val both = MockTransport().on("api.introdb.app", introDb).on("api.theintrodb.org", """{"recap":[{"start_ms":0,"end_ms":45000}]}""")
        assertEquals(listOf(SegmentKind.RECAP, SegmentKind.INTRO, SegmentKind.CREDITS), kinds(SegmentService(both).segments("tt0903747:1:2")))
        assertEquals(2, both.requests.size)
        assertTrue(both.requests.any { "imdb_id=tt0903747&season=1&episode=2" in it.url })
        val anime = MockTransport().on("arm.haglund.dev", """{"kitsu":1376,"myanimelist":1535}""").on("api.aniskip.com/v2/skip-times/1535/3", aniSkip)
        assertEquals(3, SegmentService(anime).segments("kitsu:1376:3").segments.size)
        assertTrue(SegmentService(MockTransport().on("api.introdb.app", "{}", 500)).segments("tt0903747:1:2").isEmpty)
    }

    @Test
    fun chapterNames() {
        val expected = mapOf(
            "Intro" to SegmentKind.INTRO, "Opening Credits" to SegmentKind.INTRO, "OP" to SegmentKind.INTRO, "Vorspann" to SegmentKind.INTRO,
            "Previously on" to SegmentKind.RECAP, "Rückblick" to SegmentKind.RECAP, "End Credits" to SegmentKind.CREDITS, "ED" to SegmentKind.CREDITS,
            "Abspann" to SegmentKind.CREDITS, "Next Episode Preview" to SegmentKind.PREVIEW, "Chapter 01" to null, "Operation" to null, "Edward" to null,
        )
        for ((name, kind) in expected) assertEquals(name, kind, MediaSegments.kindOfChapter(name))
        val segments = MediaSegments.fromChapters(
            listOf(
                MediaSegments.Chapter("Chapter 1", 0.0, 60.0), MediaSegments.Chapter("Opening", 60.0, 90.0),
                MediaSegments.Chapter("Chapter 3", 150.0, 1200.0), MediaSegments.Chapter("Ending", 1350.0, 90.0),
            ),
        )
        assertEquals(150.0, segments.skippable(70.0, 1440.0)?.end)
        assertEquals(1350.0, segments.creditsStart(1440.0))
    }

    @Test
    fun nextEpisode() {
        val past = Instant.EPOCH
        val meta = Meta(
            "tt1", "series", "Serie",
            videos = listOf(
                Video("tt1:1:2", "Zwei", 1, 2, past), Video("tt1:1:1", "Eins", 1, 1, past), Video("tt1:2:1", "Staffel zwei", 2, 1, past),
                Video("tt1:2:2", "Kommt noch", 2, 2, Instant.now().plusSeconds(86_400 * 30)), Video("tt1:0:1", "Special", 0, 1, past),
            ),
        )
        assertEquals("tt1:1:2", meta.episodeAfter("tt1:1:1")?.id)
        assertEquals("Über die Staffelgrenze, an den Specials vorbei.", "tt1:2:1", meta.episodeAfter("tt1:1:2")?.id)
        assertNull("Die nächste Folge ist noch nicht erschienen.", meta.episodeAfter("tt1:2:1"))
        assertNull(meta.episodeAfter("tt1:0:1"))
        assertNull(meta.episodeAfter("tt9:1:1"))
    }

    @Test
    fun continuationKeepsBingeGroup() {
        fun stream(addon: String, title: String, group: String, index: Int) =
            SourcedStream.of(Stream(url = "https://debrid.example/$index.mkv", name = "[RD+] $addon", title = title, bingeGroup = group), addon, index)
        val streams = listOf(
            stream("A", "Serie.S01E02.2160p.WEB-DL.DV.Atmos.mkv", "a|4k", 0), stream("B", "Serie.S01E02.1080p.WEB-DL.mkv", "b|1080p", 1),
            stream("A", "Serie.S01E02.1080p.WEB-DL.mkv", "a|1080p", 2),
        )
        val origin = StreamOrigin("A", "a|1080p", StreamInfo.Resolution.FULL_HD, StreamInfo.Service.REAL_DEBRID)
        assertEquals(2, StreamRanker.continuation(streams, origin)?.index)
        // Ohne passende Gruppe: dasselbe Addon in derselben Auflösung. Ganz ohne Vorlauf: die beste Quelle.
        assertEquals(2, StreamRanker.continuation(streams, origin.copy(bingeGroup = "weg"))?.index)
        assertEquals(0, StreamRanker.continuation(streams, null)?.index)
        assertNull(StreamRanker.continuation(emptyList(), origin))
    }
}

class XRayTests {
    private val clientId = "0123456789abcdef0123456789abcdef"
    private val token = SpotifyToken("tok", "ref", System.currentTimeMillis() + 3_600_000)

    @Test
    fun requestReadsSeasonAndEpisode() {
        val request = XRayRequest.of("tt0903747", "series", "Breaking Bad", "tt0903747:2:3")
        assertEquals(2 to 3, request.season to request.episode)
        assertEquals("tt0903747", request.imdbId)
        assertFalse(XRayRequest.of("tt15398776", "movie", "Oppenheimer", "tt15398776").isSeries)
        assertNull(XRayRequest("kitsu:1", "series", "X").imdbId)
    }

    @Test
    fun seriesCastWithGuestsFromTvMaze() = runBlocking {
        val http = MockTransport().on("lookup/shows", """{"id":169}""")
            .on("shows/169/cast", """[{"person":{"name":"Bryan Cranston","image":{"medium":"https://img.example/bc.jpg"}},"character":{"name":"Walter White"}},{"person":{"name":"Aaron Paul","image":null},"character":{"name":"Jesse Pinkman"}},{"broken":true}]""")
            .on("episodebynumber", """{"id":12201}""")
            .on("episodes/12201/guestcast", """[{"person":{"name":"Raymond Cruz","image":{"medium":"https://img.example/rc.jpg"}},"character":{"name":"Tuco Salamanca"}},{"person":{"name":"Bryan Cranston"},"character":{"name":"Heisenberg"}}]""")
        val people = CastService(http).cast(XRayRequest.of("tt0903747", "series", "Breaking Bad", "tt0903747:2:3"))
        assertEquals(listOf("Bryan Cranston", "Aaron Paul", "Raymond Cruz"), people.map { it.name })
        assertEquals("Walter White / Heisenberg", people[0].character)
        assertEquals("https://img.example/bc.jpg", people[0].photo)
        assertNull(people[1].photo)
        assertTrue(people[2].isGuest)
        assertTrue(http.requests.any { "season=2" in it.url })
    }

    @Test
    fun movieCastGetsPhotosByName() = runBlocking {
        val http = MockTransport()
            .on("q=Cillian", """[{"person":{"name":"Gillian Murphy","image":{"medium":"https://img.example/wrong.jpg"}}},{"person":{"name":"Cillian Murphy","image":{"medium":"https://img.example/cm.jpg"}}}]""")
            .on("lookup/shows", "{}", 404).on("search/people", "[]")
        val people = CastService(http).cast(XRayRequest("tt15398776", "movie", "Oppenheimer", castNames = listOf("Cillian Murphy", "Emily Blunt", "Cillian Murphy")))
        assertEquals(listOf(XRayPerson("Cillian Murphy", photo = "https://img.example/cm.jpg"), XRayPerson("Emily Blunt")), people)
        val unknown = CastService(http).cast(XRayRequest.of("tt0000001", "series", "X", "tt0000001:1:1", castNames = listOf("A", "B")))
        assertEquals(listOf("A", "B"), unknown.map { it.name })
    }

    @Test
    fun picksMatchingSoundtracksSongsFirst() {
        fun group(id: String, title: String, year: Int) = SoundtrackService.Group(id, title, year)
        val groups = listOf(
            group("1", "Breaking Bad: Original Score From the Television Series", 2012), group("2", "Faking Bad (The Unauthorised 'Breaking Bad' Parody Methsical)", 2019),
            group("3", "Breaking Bad: Music From the Original Series", 2010), group("4", "El Camino: A Breaking Bad Movie (Original Motion Picture Soundtrack)", 2020),
            group("5", "Breaking Bad Parody Songs", 2014),
        )
        assertEquals(listOf("3", "1"), SoundtrackService.pick(groups, XRayRequest("tt0903747", "series", "Breaking Bad")).map { it.id })
        val remakes = listOf(group("old", "Dune: Original Motion Picture Soundtrack", 1984), group("new", "Dune (Original Motion Picture Soundtrack)", 2021))
        assertEquals(listOf("new"), SoundtrackService.pick(remakes, XRayRequest("tt1160419", "movie", "Dune", 2021)).map { it.id })
    }

    @Test
    fun loadsTracksAndRetries() = runBlocking {
        val http = MockTransport()
            .on("release-group?", """{"release-groups":[{"id":"rg1","title":"Oppenheimer: Original Motion Picture Soundtrack","first-release-date":"2023-07-21"}]}""")
            .on("release?", """{"releases":[{"media":[{"tracks":[{"id":"t1","title":"Fission","length":278600,"artist-credit":[{"name":"Ludwig Göransson","joinphrase":""}]},{"id":"t2","title":"Duet","artist-credit":[{"name":"A","joinphrase":" & "},{"name":"B"}]}]}]}]}""")
        val album = SoundtrackService(http, pauseMillis = 0).soundtracks(XRayRequest("tt15398776", "movie", "Oppenheimer", 2023)).single()
        assertEquals(listOf("Fission", "Duet"), album.tracks.map { it.title })
        assertEquals(listOf("Ludwig Göransson", "A & B"), album.tracks.map { it.artist })
        assertEquals("4:38", album.tracks[0].durationLabel)
        assertEquals("https://coverartarchive.org/release-group/rg1/front-250", album.cover)
        assertEquals("Frames/0.1 (Stremio-Client)", http.requests.first().headers["User-Agent"])
        val busy = MockTransport().on("release-group?", "{}", 503)
        assertEquals(FramesError.Http(503), expect<FramesError> { SoundtrackService(busy, pauseMillis = 0).soundtracks(XRayRequest("tt1", "movie", "X")) })
        assertEquals(4, busy.requests.size)
    }

    @Test
    fun spotifyLogin() {
        val query = UrlParts.parse(SpotifyClient(" $clientId ", MockTransport()).authorizeUrl("challenge", "xyz"))!!.queryItems.toMap()
        assertEquals(clientId, query["client_id"])
        assertEquals("S256", query["code_challenge_method"])
        assertEquals("http://127.0.0.1:43821/spotify", query["redirect_uri"])
        assertTrue(SpotifyClient.isValidClientId(clientId))
        assertFalse(SpotifyClient.isValidClientId("kein-schluessel"))
        assertEquals("abc", SpotifyClient.codeFromCallback("/spotify?code=abc&state=s1", "s1"))
        expect<FramesError.Api> { SpotifyClient.codeFromCallback("/spotify?code=abc&state=other", "s1") }
        expect<FramesError.Api> { SpotifyClient.codeFromCallback("/spotify?error=access_denied&state=s1", "s1") }
    }

    @Test
    fun spotifyFindSaveAndPlaylist() = runBlocking {
        val http = MockTransport()
            .on("v1/search", """{"tracks":{"items":[{"uri":"spotify:track:other","name":"Something Else"},{"uri":"spotify:track:abc","name":"Fission","artists":[{"name":"Ludwig Göransson"}],"external_urls":{"spotify":"https://open.spotify.com/track/abc"},"album":{"name":"OST","images":[{"url":"https://i.scdn.co/640.jpg","width":640},{"url":"https://i.scdn.co/300.jpg","width":300},{"url":"https://i.scdn.co/64.jpg","width":64}]}}]}}""")
            .on("me/library", "").on("me/playlists", """{"id":"pl1"}""", 201).on("playlists/gone/items", "{}", 404).on("playlists/pl1/items", "{}", 201)
        val client = SpotifyClient(clientId, http)
        val track = client.findTrack("Fission (Remastered)", "Ludwig Göransson", token)!!
        assertEquals("spotify:track:abc", track.uri)
        assertEquals("https://i.scdn.co/300.jpg", track.cover)
        assertTrue("track:Fission artist:Ludwig Göransson" in decodeComponent(http.requests.first().url))
        client.save(listOf(track.uri), token)
        assertEquals("PUT", http.requests.last().method)
        assertEquals("Bearer tok", http.requests.last().headers["Authorization"])
        assertEquals("pl1", client.createPlaylist(token))
        client.add(listOf(track.uri), "pl1", token)
        assertEquals("""{"uris":["spotify:track:abc"]}""", http.requests.last().body)
        expect<SpotifyPlaylistMissing> { client.add(listOf(track.uri), "gone", token) }
        assertEquals("https://open.spotify.com/search/Baby%20Blue%20Badfinger", SpotifyClient.searchLink("Baby Blue", "Badfinger"))
    }

    @Test
    fun spotifyExpiredSession() = runBlocking {
        val http = MockTransport().on("api/token", """{"access_token":"new","expires_in":3600}""").on("me/library", "{}", 401)
        val old = SpotifyToken("old", "keep", 0)
        assertTrue(old.isExpired)
        val fresh = SpotifyClient(clientId, http).refresh(old)
        assertEquals("new" to "keep", fresh.accessToken to fresh.refreshToken)
        expect<FramesError.NotLoggedIn> { SpotifyClient(clientId, http).save(listOf("x"), fresh) }
        Unit
    }
}

class ArtworkTests {
    @Test
    fun metahubFillsGapsForImdbTitles() {
        val art = Artwork.basic("tt0903747")
        assertEquals("https://images.metahub.space/logo/medium/tt0903747/img", art.logo)
        assertEquals("https://images.metahub.space/background/large/tt0903747/img", art.background)
        assertEquals("https://images.metahub.space/background/medium/tt0903747/img", art.landscape)
        assertEquals("https://addon.example/logo.png", Artwork.basic("tt0903747:1:2", logo = "https://addon.example/logo.png").logo)
        assertEquals(Artwork(), Artwork.basic("kitsu:123"))
        assertEquals("tt0903747", Artwork.imdbId("tt0903747:2:3"))
        assertNull(Artwork.imdbId("jellyfin:abc"))
        assertNull(Artwork.imdbId("ttabc"))
    }

    @Test
    fun tmdbPicksLocalLogoAndTextlessBackdrop() = runBlocking {
        val images = """{"logos":[{"iso_639_1":"en","file_path":"/en.png","vote_average":5.5,"vote_count":3},{"iso_639_1":"de","file_path":"/de.png","vote_average":5.2,"vote_count":1},{"iso_639_1":"de","file_path":"/de.svg","vote_average":9.0,"vote_count":9}],
            "backdrops":[{"iso_639_1":"en","file_path":"/text.jpg","vote_average":6.0,"vote_count":5},{"iso_639_1":null,"file_path":"/clean.jpg","vote_average":5.0,"vote_count":2}]}"""
        val http = MockTransport().on("find/tt0903747", """{"movie_results":[],"tv_results":[{"id":1396}]}""").on("tv/1396/images", images)
        val art = TmdbArtwork("0123456789abcdef0123456789abcdef", http).artwork("tt0903747", true)!!
        assertEquals("https://image.tmdb.org/t/p/w780/de.png", art.logo)
        assertEquals("https://image.tmdb.org/t/p/original/clean.jpg", art.background)
        assertTrue("api_key=" in http.requests.first().url)
    }

    @Test
    fun logoTreatment() {
        fun auto(logo: Double, ground: Double, busy: Double, tint: Boolean = true) = LogoMeasurement(logo, ground, busy).automatic(LogoStrength.MEDIUM, tint)
        val fog = auto(1.0, 0.34, 12.0)
        assertTrue(fog.darkAid && fog.scrim > 0.2 && fog.outline > 0 && !fog.tint)
        val clear = auto(0.9, 0.02, 4.0)
        assertEquals(0.0, clear.scrim, 0.0)
        assertEquals(0.0, clear.outline, 0.0)
        assertTrue(auto(0.02, 0.02, 4.0).tint)
        assertFalse("Ohne Einfärben hilft ein heller Schein.", auto(0.02, 0.02, 4.0, false).darkAid)
        assertTrue(LogoTreatment.preset(LogoStyle.SCRIM, LogoStrength.LIGHT).scrim < LogoTreatment.preset(LogoStyle.SCRIM, LogoStrength.STRONG).scrim)
        assertEquals(LogoTreatment(), LogoTreatment.preset(LogoStyle.SHADOW, LogoStrength.STRONG))
    }
}

class DiscLabelTests {
    private fun credit(role: DiscLabel.Role, vararg names: String) = DiscLabel.Credit(role, names.toList())

    @Test
    fun ratingAndRuntime() {
        assertEquals(listOf("12", "16", "0", "PG-13", null), listOf("FSK 12", "ab 16", "0", "PG-13", " ").map(DiscLabel::normalizedRating))
        assertEquals(listOf(158, 158, 47, null), listOf("158 min", "2h 38min", "47", null).map(DiscLabel::minutes))
    }

    @Test
    fun sourcesOnlyFillGaps() {
        val merged = DiscLabel("Dune", year = "2024", cast = listOf("Timothée Chalamet"), sources = listOf("Addon"))
            .filling(DiscLabel("Dune: Part Two", year = "1999", rating = "12", tagline = "Long live the fighters.", credits = listOf(credit(DiscLabel.Role.MUSIC, "Hans Zimmer"))), "TMDB")
            .filling(DiscLabel("", rating = "16", studio = "Legendary Pictures", credits = listOf(credit(DiscLabel.Role.MUSIC, "Jemand"), credit(DiscLabel.Role.CAMERA, "Greig Fraser"))), "Wikidata")
        assertEquals("Dune", merged.title)
        assertEquals("2024", merged.year)
        assertEquals("12", merged.rating)
        assertEquals("Legendary Pictures", merged.studio)
        assertEquals(listOf(credit(DiscLabel.Role.MUSIC, "Hans Zimmer"), credit(DiscLabel.Role.CAMERA, "Greig Fraser")), merged.credits)
        assertEquals(listOf("Addon", "TMDB", "Wikidata"), merged.sources)
    }

    @Test
    fun tmdbMovieAndSeries() {
        val movie = TmdbDiscSource.parseMovie(
            parseObject(
                """{"title":"Dune: Teil Zwei","tagline":"Lang leben die Kämpfer.","release_date":"2024-02-27","runtime":167,"production_companies":[{"name":"Legendary Pictures"}],"poster_path":"/p.jpg",
                "release_dates":{"results":[{"iso_3166_1":"US","release_dates":[{"certification":"PG-13"}]},{"iso_3166_1":"DE","release_dates":[{"certification":""},{"certification":"12"}]}]},
                "credits":{"cast":[{"name":"Timothée Chalamet"}],"crew":[{"job":"Director","name":"Denis Villeneuve"},{"job":"Screenplay","name":"Jon Spaihts"},{"job":"Screenplay","name":"Denis Villeneuve"},{"job":"Screenplay","name":"Dritter"}]}}""",
            ),
        )
        assertEquals("12", movie.rating)
        assertEquals("Legendary Pictures", movie.studio)
        assertEquals("2024", movie.year)
        assertEquals(167, movie.runtimeMinutes)
        assertEquals("Denis Villeneuve", movie.director)
        assertEquals(listOf("Jon Spaihts", "Denis Villeneuve"), movie.credits.first { it.role == DiscLabel.Role.WRITER }.names)
        assertEquals("https://image.tmdb.org/t/p/w500/p.jpg", movie.poster)
        val series = TmdbDiscSource.parseSeries(
            parseObject("""{"name":"Breaking Bad","first_air_date":"2008-01-20","episode_run_time":[47],"networks":[{"name":"AMC"}],"created_by":[{"name":"Vince Gilligan"}],"content_ratings":{"results":[{"iso_3166_1":"DE","rating":"16"}]}}"""),
        )
        assertEquals("16", series.rating)
        assertEquals("AMC", series.studio)
        assertEquals(47, series.runtimeMinutes)
        assertEquals(listOf(credit(DiscLabel.Role.CREATOR, "Vince Gilligan")), series.credits)
    }

    @Test
    fun wikidataAndFanart() {
        val rows = listOf("P1981" to "FSK 12", "P272" to "Legendary Pictures", "P57" to "Denis Villeneuve", "P2047" to "165", "P58" to "Q99999")
            .joinToString(",") { """{"p":{"value":"http://www.wikidata.org/prop/direct/${it.first}"},"vLabel":{"value":"${it.second}"}}""" }
        val label = WikidataDiscSource.parse("""{"results":{"bindings":[$rows]}}""", false)!!
        assertEquals("12", label.rating)
        assertEquals("Legendary Pictures", label.studio)
        assertEquals(165, label.runtimeMinutes)
        assertEquals("Denis Villeneuve", label.director)
        assertTrue("Kennungen ohne Namen gehören nicht auf die Hülle.", label.credits.none { it.role == DiscLabel.Role.WRITER })
        assertEquals(
            "https://a/br-de.png",
            FanartDiscSource.pick("""{"moviedisc":[{"url":"https://a/dvd-de.png","lang":"de","likes":"9","disc_type":"dvd"},{"url":"https://a/br-en.png","lang":"en","likes":"5","disc_type":"bluray"},{"url":"https://a/br-de.png","lang":"de","likes":"1","disc_type":"bluray"}]}"""),
        )
        assertNull(FanartDiscSource.pick("{}"))
    }

    @Test
    fun serviceAsksAllSourcesAndRemembers() = runBlocking {
        val http = MockTransport().on("find/tt15239678", """{"movie_results":[{"id":693134}]}""")
            .on("movie/693134", """{"title":"Dune","tagline":"Slogan","production_companies":[{"name":"Legendary"}]}""")
            .on("query.wikidata.org", """{"results":{"bindings":[{"p":{"value":"x/P1981"},"vLabel":{"value":"FSK 12"}}]}}""")
            .on("fanart.tv", """{"moviedisc":[{"url":"https://a/disc.png","lang":"de","disc_type":"bluray"}]}""")
        val service = DiscLabelService(http)
        val request = DiscRequest("tt15239678", false, "Dune: Part Two", year = "2024", runtime = "167 min")
        val label = service.label(request, "a".repeat(32), "key")
        assertEquals("Dune: Part Two", label.title)
        assertEquals("Slogan", label.tagline)
        assertEquals("Legendary", label.studio)
        assertEquals("12", label.rating)
        assertEquals("https://a/disc.png", label.discArt)
        assertEquals(listOf("Addon", "TMDB", "Wikidata", "fanart.tv"), label.sources)
        val count = http.requests.size
        // Regie aus der später geladenen Seite kommt trotz Speicher dazu, ohne neue Anfrage.
        assertEquals("Denis Villeneuve", service.label(request.copy(directors = listOf("Denis Villeneuve")), "a".repeat(32), "key").director)
        assertEquals(count, http.requests.size)
    }

    @Test
    fun withoutAnswerItAsksAgain() = runBlocking {
        val http = MockTransport()
        val service = DiscLabelService(http)
        val label = service.label(DiscRequest("tt0903747:2:1", true, "Breaking Bad", 2), null, null)
        assertNotNull("Metahub liefert das Poster über die IMDb-Nummer.", label.poster)
        assertTrue(http.requests.all { "query.wikidata.org" in it.url })
        val count = http.requests.size
        service.label(DiscRequest("tt0903747:2:1", true, "Breaking Bad", 2), null, null)
        assertTrue(http.requests.size > count)
    }
}
