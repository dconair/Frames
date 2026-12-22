package app.frames.core

import app.frames.core.StreamInfo.Audio
import app.frames.core.StreamInfo.DynamicRange
import app.frames.core.StreamInfo.Release
import app.frames.core.StreamInfo.Resolution
import app.frames.core.StreamInfo.Service
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamInfoTests {
    @Test
    fun typicalDebridRelease() {
        val info = StreamInfo.parse("[RD+] Quelle\n4k DV | HDR10+\nFilm.2026.2160p.UHD.BluRay.REMUX.DV.HDR10Plus.HEVC.TrueHD.7.1.Atmos-GRP.mkv\n💾 58.2 GB")
        assertEquals(Resolution.UHD, info.resolution)
        assertEquals(DynamicRange.DOLBY_VISION, info.dynamicRange)
        assertEquals(Audio.ATMOS, info.audio)
        assertEquals("7.1", info.channels)
        assertEquals(StreamInfo.Codec.HEVC, info.codec)
        assertEquals(true, info.isCached)
        assertEquals("58,2 GB", info.sizeLabel)
        assertEquals("ATMOS 7.1", info.audioLabel)
    }

    @Test
    fun webRelease() {
        val info = StreamInfo.parse("Serie.S01E02.1080p.WEB-DL.DDP5.1.H.264-GRP\n1.9 GB")
        assertEquals(Resolution.FULL_HD, info.resolution)
        assertNull(info.dynamicRange)
        assertEquals(Audio.DOLBY_DIGITAL_PLUS, info.audio)
        assertEquals("5.1", info.channels)
        assertEquals(StreamInfo.Codec.H264, info.codec)
        assertNull(info.isCached)
    }

    @Test
    fun variants() {
        val small = StreamInfo.parse("Film 720p x265 AAC 2.0 850 MB")
        assertEquals(Resolution.HD, small.resolution)
        assertEquals(Audio.AAC, small.audio)
        assertEquals("2.0", small.channels)
        assertEquals("850 MB", small.sizeLabel)
        assertEquals(Audio.DTS_HD, StreamInfo.parse("Film.1080p.HDR.DTS-HD.MA.5.1").audio)
        assertEquals(DynamicRange.HDR10, StreamInfo.parse("Film.1080p.HDR.DTS-HD.MA.5.1").dynamicRange)
        assertEquals(Audio.DTS, StreamInfo.parse("Film.1080p.BluRay.DTS.x264").audio)
        assertEquals(Audio.DOLBY_DIGITAL, StreamInfo.parse("Film.1080p.DD5.1").audio)
        assertEquals(Audio.DOLBY_DIGITAL, StreamInfo.parse("Film.1080p.AC3").audio)
        assertEquals(DynamicRange.HDR10_PLUS, StreamInfo.parse("Film 2160p AV1 HDR10+").dynamicRange)
        assertEquals(StreamInfo.Codec.AV1, StreamInfo.parse("Film 2160p AV1 HDR10+").codec)
        assertEquals(false, StreamInfo.parse("[RD download] Film 1080p").isCached)
    }

    @Test
    fun noFalsePositives() {
        // „Add“, „Madden“ oder eine Größe wie 5.1 GB dürfen keine Technik-Angaben auslösen.
        val info = StreamInfo.parse("The Addams Family Hidden Edition 5.1 GB")
        assertNull(info.audio)
        assertNull(info.channels)
        assertNull(info.dynamicRange)
        assertNull(info.resolution)
        assertEquals("5,1 GB", info.sizeLabel)
        assertNull("„dv“ nur als eigenes Wort", StreamInfo.parse("Advent 1080p").dynamicRange)
    }

    @Test
    fun kinds() {
        assertEquals("https://x.example/a.mkv", Stream(url = "https://x.example/a.mkv").playableUrl)
        assertNull(Stream(infoHash = "abc").playableUrl)
        assertEquals(StreamKind.Torrent, Stream(url = "magnet:?xt=urn:btih:abc").kind)
        assertEquals(StreamKind.Youtube("abc"), Stream(ytId = "abc").kind)
        assertEquals(StreamKind.Unknown, Stream().kind)
    }

    private fun sourced(text: String, index: Int) = SourcedStream.of(Stream(url = "https://x.example/$index", name = text), "A", index)

    @Test
    fun rankingPrefersCachedThenQuality() {
        val streams = listOf("1080p WEB DDP5.1", "[RD download] 2160p DV Atmos", "2160p HDR", "2160p DV TrueHD 7.1", "720p").mapIndexed { i, t -> sourced(t, i) }
        assertEquals(listOf(3, 2, 0, 4, 1), StreamRanker.ranked(streams).map { it.index })
    }

    @Test
    fun rankingRespectsResolutionCapAndDolbyVisionSwitch() {
        val streams = listOf("2160p DV", "1080p HDR", "1080p", "2160p HDR").mapIndexed { i, t -> sourced(t, i) }
        // Über der Obergrenze zählt weiter die Bildqualität: Dolby Vision vor HDR.
        assertEquals(listOf(1, 2, 0, 3), StreamRanker.ranked(streams, PlaybackSettings(maxResolution = Resolution.FULL_HD)).map { it.index })
        assertEquals(3, StreamRanker.ranked(streams, PlaybackSettings(preferDolbyVision = false)).first().index)
    }

    @Test
    fun rankingKeepsAddonOrderOnTies() {
        assertEquals(listOf(0, 1, 2), StreamRanker.ranked((0..2).map { sourced("1080p", it) }).map { it.index })
    }
}

class StreamFilterTests {
    private fun item(name: String, title: String, index: Int, url: String = "https://cdn.example/file", webtor: Boolean = false) =
        SourcedStream.of(Stream(url = url, name = name, title = title), if (webtor) "Webtor.io" else "Addon", index, webtor)

    private val sample = listOf(
        item("[RD+] Addon 4k", "Film.2160p.UHD.BluRay.REMUX.DV.TrueHD.7.1.Atmos-GRP\n💾 58.2 GB", 0),
        item("[RD+] Addon 4k", "Film.2160p.WEB-DL.HDR10.DDP5.1.Atmos.German.DL-GRP\n💾 18 GB 🇩🇪", 1),
        item("[RD+] Addon 1080p", "Film.1080p.BluRay.DTS-HD.MA.5.1.x264-GRP\n💾 14 GB", 2),
        item("[⚡WT]\nAddon 1080p", "Film.1080p.WEB-DL.DD5.1.H.264-GRP\n💾 4.1 GB", 3, "https://webtor.io/token/abc/stremio/resolve/jwt", true),
        item("[P2P]\nAddon 720p", "Film.720p.HDTV.AAC.German-GRP\n💾 900 MB", 4, "https://webtor.io/token/abc/stremio/resolve/jwt2", true),
    )

    private fun service(name: String, title: String = "Film") = StreamInfo.of(Stream(name = name, title = title)).service
    private fun List<SourcedStream>.indices() = map { it.index }

    @Test
    fun serviceIsReadFromTheCommonSpellings() {
        assertEquals(
            listOf(Service.REAL_DEBRID, Service.REAL_DEBRID, Service.REAL_DEBRID, Service.WEBTOR, Service.WEBTOR), sample.map { it.info.service },
        )
        assertEquals(Service.REAL_DEBRID, service("Addon RD ⚡", "Film.1080p.WEB-DL"))
        assertEquals(Service.TOR_BOX, service("[TB⚡] Addon"))
        assertEquals(Service.ALL_DEBRID, service("[AD download] Addon"))
        assertEquals(Service.REAL_DEBRID, service("Addon\nReal-Debrid"))
        assertEquals(Service.REAL_DEBRID, service("[⚡RD]\nWebtor.io"))
        // „DL“ in WEB-DL ist kein Debrid-Link, und ein Dateiname macht noch keinen Dienst.
        assertNull(service("Addon 1080p", "Film.1080p.WEB-DL.German.DL.PM.torbox.mkv"))
        assertNull(service("BIRD 4k"))
    }

    @Test
    fun webtorStatesBecomeCachedOrNot() {
        assertEquals(true, sample[3].info.isCached)
        assertEquals(false, sample[4].info.isCached)
        assertNull(item("[WT]\nAddon", "Film 1080p", 0, webtor = true).info.isCached)
        assertEquals(Service.WEBTOR, item("⭐ [WT]\nWebtor.io", "Film", 0, webtor = true).info.service)
        assertEquals(Service.WEBTOR, item("Webtor.io\n1080p", "Film", 0, webtor = true).info.service)
    }

    @Test
    fun releaseAndLanguage() {
        assertEquals(listOf(Release.REMUX, Release.WEB, Release.BLU_RAY, Release.WEB, Release.TV), sample.map { it.info.release })
        assertEquals(setOf("de", "en", "multi"), sample[1].info.languages)
        assertEquals(setOf("de"), sample[4].info.languages)
        assertEquals(emptySet<String>(), sample[0].info.languages)
        assertEquals(setOf("de", "en", "multi"), StreamInfo.parse("Film 1080p 🇬🇧 / 🇩🇪").languages)
        assertEquals(setOf("multi"), StreamInfo.parse("Film.MULTi.1080p").languages)
        assertNull(StreamInfo.parse("Film.1080p.DTS.mkv").release)
    }

    @Test
    fun bitrate() {
        assertEquals(61.27, sample[0].info.bitrate(136)!!, 0.05)
        assertEquals("61 MBIT/S", sample[0].info.bitrateLabel(136))
        assertEquals("2,8 MBIT/S", sample[4].info.bitrateLabel(45))
        assertNull(sample[0].info.bitrateLabel(null))
        assertNull(StreamInfo.parse("Film 1080p").bitrateLabel(100))
    }

    @Test
    fun runtimeSpellings() {
        assertEquals(148, Meta.minutes("148 min"))
        assertEquals(148, Meta.minutes("2h 28min"))
        assertEquals(120, Meta.minutes("2 h"))
        assertEquals(148, Meta.minutes("2:28"))
        assertEquals(45, Meta.minutes("45"))
        assertNull(Meta.minutes("unbekannt"))
        assertNull(Meta.minutes(null))
    }

    @Test
    fun filterGroupsCombine() {
        var filter = StreamFilter()
        assertEquals(5, filter.apply(sample).size)
        filter = filter.copy(resolutions = setOf(Resolution.UHD, Resolution.FULL_HD))
        assertEquals(listOf(0, 1, 2, 3), filter.apply(sample).indices())
        filter = filter.copy(pictures = setOf(StreamFilter.Picture.SDR))
        assertEquals(listOf(2, 3), filter.apply(sample).indices())
        filter = filter.copy(services = setOf(Service.WEBTOR))
        assertEquals(listOf(3), filter.apply(sample).indices())
        assertEquals(4, filter.activeCount)
        assertEquals(listOf(0, 1, 2), StreamFilter(sounds = setOf(StreamFilter.Sound.ATMOS, StreamFilter.Sound.LOSSLESS)).apply(sample).indices())
        assertEquals(listOf(1, 4), StreamFilter(languages = setOf("de")).apply(sample).indices())
        assertEquals(listOf(0), StreamFilter(releases = setOf(Release.REMUX)).apply(sample).indices())
    }

    @Test
    fun facetsListOnlyWhatExistsPlusTheSelection() {
        val facets = StreamFacets(sample)
        assertEquals(listOf(Resolution.UHD, Resolution.FULL_HD, Resolution.HD), facets.resolutions)
        assertEquals(StreamFilter.Picture.entries.toList(), facets.pictures)
        assertEquals(StreamFilter.Sound.entries.toList(), facets.sounds)
        assertEquals(listOf(Service.REAL_DEBRID, Service.WEBTOR), facets.services)
        assertEquals(listOf(Release.REMUX, Release.BLU_RAY, Release.WEB, Release.TV), facets.releases)
        assertEquals(listOf("de", "en", "multi"), facets.languages)

        val selected = StreamFacets(sample, StreamFilter(resolutions = setOf(Resolution.SD), services = setOf(Service.TOR_BOX)))
        assertEquals(listOf(Resolution.UHD, Resolution.FULL_HD, Resolution.HD, Resolution.SD), selected.resolutions)
        assertEquals(listOf(Service.REAL_DEBRID, Service.TOR_BOX, Service.WEBTOR), selected.services)
    }

    @Test
    fun sortOrders() {
        fun order(sort: StreamSort, settings: PlaybackSettings = PlaybackSettings()) = StreamRanker.ranked(sample, settings, sort).indices()
        assertEquals(listOf(0, 1, 2, 3, 4), order(StreamSort.RECOMMENDED))
        assertEquals(listOf(0, 1, 2, 3, 4), order(StreamSort.BITRATE))
        // Die kleinste zuerst, aber was erst geladen werden muss, bleibt hinten.
        assertEquals(listOf(3, 2, 1, 0, 4), order(StreamSort.SMALLEST))
        assertEquals(listOf(0, 1, 2, 3, 4), order(StreamSort.AUDIO))
        assertEquals(listOf(0, 2, 1, 3, 4), order(StreamSort.RELEASE))
        val capped = PlaybackSettings(maxResolution = Resolution.FULL_HD)
        assertEquals(listOf(0, 1, 2, 3, 4), order(StreamSort.BITRATE, capped))
        assertEquals(listOf(2, 3, 0, 1, 4), order(StreamSort.RECOMMENDED, capped))
    }

    @Test
    fun settingsKeepSortAndFilter() {
        fun read(json: String) = PlaybackSettings.from(parseObject(json))
        val settings = PlaybackSettings(
            streamSort = StreamSort.BITRATE,
            streamFilter = StreamFilter(
                resolutions = setOf(Resolution.UHD), services = setOf(Service.WEBTOR, Service.REAL_DEBRID), releases = setOf(Release.WEB), languages = setOf("de"),
            ),
        )
        assertEquals(settings, read(settings.toJson().toString()))
        // Ältere Einstellungen ohne diese Felder und unbekannte Werte bleiben lesbar.
        val old = read("""{"skipForward":20}""")
        assertEquals(StreamSort.RECOMMENDED, old.streamSort)
        assertTrue(old.streamFilter.isEmpty)
        val odd = read("""{"streamSort":"neu","streamFilter":{"services":["webtor","neu"]}}""")
        assertEquals(StreamSort.RECOMMENDED, odd.streamSort)
        assertEquals(setOf(Service.WEBTOR), odd.streamFilter.services)
    }
}

class PlaybackSettingsTests {
    @Test
    fun skipIntervalsAreIndependent() {
        val settings = PlaybackSettings(skipForward = 20, skipBackward = 5)
        assertEquals(120.0, settings.seekTarget(100.0, 3600.0, true), 0.0)
        assertEquals(95.0, settings.seekTarget(100.0, 3600.0, false), 0.0)
    }

    @Test
    fun seekIsClampedToStartAndEnd() {
        val settings = PlaybackSettings()
        assertEquals(0.0, settings.seekTarget(4.0, 3600.0, false), 0.0)
        assertEquals(3600.0, settings.seekTarget(3595.0, 3600.0, true), 0.0)
        assertEquals(60.0, settings.seekTarget(50.0, null, true), 0.0)
    }

    @Test
    fun settingsSurviveStorage() {
        val settings = PlaybackSettings(
            skipForward = 5, maxResolution = Resolution.FULL_HD, introSkip = IntroSkipMode.SHOW_BUTTON, subtitleLanguage = "en",
            pauseDisc = PauseDiscStyle.CENTER, discPrint = DiscPrint.DATA, logoStyle = LogoStyle.GLASS, discSpeed = DiscSpeed.FAST,
        )
        assertEquals(settings, PlaybackSettings.from(parseObject(settings.toJson().toString())))
    }

    @Test
    fun olderStoredSettingsGetDefaults() {
        val restored = PlaybackSettings.from(parseObject("""{"skipForward":20,"unbekannt":1,"introSkip":"off"}"""))
        assertEquals(20, restored.skipForward)
        assertEquals(10, restored.skipBackward)
        assertTrue(restored.scrubPreview)
        assertEquals("Ältere Versionen kannten nur eine Einstellung für beides", IntroSkipMode.OFF, restored.recapSkip)
        assertEquals(PauseDiscStyle.SCREENSAVER, restored.pauseDisc)
        assertEquals(LogoStyle.AUTOMATIC, restored.logoStyle)
    }

    @Test
    fun timeFormatting() {
        assertEquals("0:00", formatPlaybackTime(0.0))
        assertEquals("11:42", formatPlaybackTime(702.9))
        assertEquals("1:07:03", formatPlaybackTime(4023.0))
        assertEquals("0:00", formatPlaybackTime(Double.NaN))
    }
}

class LaunchPoolTests {
    @Test
    fun rotatingNeverRepeatsAndReachesEveryStyle() {
        for (last in LaunchStyle.entries) repeat(50) { assertTrue(LaunchPool.next(null, last) != last) }
        val seen = generateSequence(LaunchPool.next(null, null)) { LaunchPool.next(null, it) }.take(500).toSet()
        assertEquals(LaunchStyle.entries.toSet(), seen)
        assertEquals(LaunchStyle.BLITZ, LaunchPool.next(LaunchStyle.BLITZ, LaunchStyle.BLITZ))
        for (style in LaunchStyle.entries) assertEquals(style, LaunchStyle.of(style.raw))
        assertNull(LaunchStyle.of(LaunchPool.ROTATING))
        assertEquals(AppIconChoice.EINZELBILDER, AppIconChoice.of("unbekannt"))
    }
}
