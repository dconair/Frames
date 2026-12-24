#if canImport(SwiftUI)
import Foundation
import FramesCore

/// Startschalter für die automatischen Tests im Simulator. In der ausgelieferten App ohne Wirkung.
enum TestHooks {
    #if DEBUG
    private static let process = ProcessInfo.processInfo

    /// Führt die Ersteinrichtung vor: Anmeldung, Real-Debrid per Gerätecode, Webtor, Addons und Verbindungstest.
    /// Stremio-Konto, Real-Debrid und Webtor beantwortet dabei ein Testdienst, alles andere geht ins echte Netz.
    static var setupDemo: Bool { process.arguments.contains("-frames-einrichtung") }

    static var transport: any HTTPTransport {
        setupDemo || jellyfinDemo ? SetupDemoTransport.shared : URLSessionTransport()
    }

    /// Ein Jellyfin-Server zum Vorführen ist schon verbunden: Reihen auf Home und Quellen in der Liste.
    /// Antworten kommen vom Testdienst, Bilder fallen auf Metahub zurück.
    static var jellyfinDemo: Bool { process.arguments.contains("-frames-jellyfin-demo") }

    /// In der Vorführung steht die Adresse des Testservers schon im Feld.
    static var demoJellyfinAddress: String { setupDemo ? SetupDemoTransport.jellyfinAddress : "" }

    /// In der Vorführung stehen Zugangsdaten und Webtor-Adresse schon in den Feldern, auch am Fernseher.
    static var demoEmail: String { setupDemo ? "du@beispiel.de" : "" }
    static var demoPassword: String { setupDemo ? "vorfuehrung" : "" }
    static var demoWebtorAddress: String { setupDemo ? SetupDemoTransport.webtorAddress : "" }

    /// Ohne Konto starten, mit der Grundausstattung an Addons, die Stremio jedem neuen Konto gibt.
    static var isGuest: Bool { process.arguments.contains("-frames-gast") }

    /// Erzwingt eine Start-Animation: `-frames-start blitz`.
    static var launchStyle: LaunchStyle? {
        guard let index = process.arguments.firstIndex(of: "-frames-start"), index + 1 < process.arguments.count else { return nil }
        return LaunchStyle(rawValue: process.arguments[index + 1])
    }

    /// Zugangsdaten, mit denen sich die App beim Start selbst anmeldet.
    static var login: (email: String, password: String)? {
        guard let email = process.environment["FRAMES_TEST_EMAIL"], !email.isEmpty,
              let password = process.environment["FRAMES_TEST_PASSWORD"], !password.isEmpty else { return nil }
        return (email, password)
    }

    /// Ein Video, das statt der Hauptansicht sofort im Player läuft.
    static var video: URL? {
        process.environment["FRAMES_TEST_VIDEO"].flatMap(URL.init(string:))
    }

    /// Der Testfilm tritt als bekannte Serienfolge auf, damit das X-Ray echte Besetzung und Musik zeigt.
    static var opensXRay: Bool { process.arguments.contains("-frames-xray") }

    /// Der Testfilm tritt als erste Folge einer bekannten Serie auf, mit festen Zeitmarken für Rückblick,
    /// Intro und Abspann. So lassen sich Überspringen, Countdown und Folgenliste ohne Konto zeigen.
    static var playsEpisodes: Bool { process.arguments.contains("-frames-folgen") }

    /// Rückblick und Intro mit Countdown automatisch überspringen statt nur die Taste zu zeigen.
    static var autoSkip: Bool { process.arguments.contains("-frames-auto-skip") }

    /// Disc beim Pausieren vorwählen: `-frames-disc screensaver`.
    static var discStyle: PauseDiscStyle? { argument("-frames-disc").flatMap(PauseDiscStyle.init(rawValue:)) }

    /// Aufdruck der Disc vorwählen: `-frames-disc-print data`.
    static var discPrint: DiscPrint? { argument("-frames-disc-print").flatMap(DiscPrint.init(rawValue:)) }

    /// Logo-Hilfe vorwählen: `-frames-logo glass`.
    static var logoStyle: LogoStyle? { argument("-frames-logo").flatMap(LogoStyle.init(rawValue:)) }

    /// Der Testfilm tritt als bekannter Film auf, damit Hülle und Disc echte Angaben zeigen.
    static var discFilm: Bool { process.arguments.contains("-frames-disc-film") || discTitle != nil }

    /// `-frames-disc-titel breakingbad`: anderer echter Titel für Hülle und Disc.
    static var discTitle: String? { argument("-frames-disc-titel") }

    private static func argument(_ name: String) -> String? {
        guard let index = process.arguments.firstIndex(of: name), index + 1 < process.arguments.count else { return nil }
        return process.arguments[index + 1]
    }

    /// Zeitmarken passend zum etwa 52 Sekunden langen Testfilm.
    static var sampleSegments: MediaSegments? {
        guard playsEpisodes else { return nil }
        // Mit langem Rückblick bleibt Zeit, mit der Fernbedienung zu „Ansehen“ zu gehen, auch im langsamen Simulator.
        let long = process.arguments.contains("-frames-langer-rueckblick")
        return MediaSegments([
            MediaSegment(kind: .recap, start: 1, end: long ? 22 : 10, source: .test),
            MediaSegment(kind: .intro, start: long ? 25 : 14, end: long ? 35 : 24, source: .test),
            MediaSegment(kind: .credits, start: 36, end: nil, source: .test),
        ])
    }

    /// Jede Folge spielt im Test wieder den freien Testfilm.
    static var episodeStreams: [SourcedStream]? {
        guard playsEpisodes, let video else { return nil }
        return [SourcedStream(
            stream: FramesCore.Stream(url: video, name: "[RD+] Test 1080p", title: "Serie.S01E02.1080p.WEB-DL.mkv", bingeGroup: "test|1080p"),
            addonName: "Test", index: 0
        )]
    }

    /// Eine feste Quellenliste statt der Antworten der Addons, damit sich Sortierung und Filter ohne Konto zeigen lassen.
    /// Jede Zeile spielt dasselbe frei verfügbare Testvideo.
    static var sampleStreams: [SourcedStream]? {
        guard process.arguments.contains("-frames-beispielquellen") else { return nil }
        let video = URL(string: "https://test-videos.co.uk/vids/jellyfish/mkv/1080/Jellyfish_1080_10s_5MB.mkv")!
        let rows: [(addon: String, name: String, title: String, webtor: Bool)] = [
            ("AIOStreams", "[RD+] AIOStreams 4K", "Film.2160p.UHD.BluRay.REMUX.DV.HDR10.TrueHD.7.1.Atmos-FRAMES.mkv\n💾 58.2 GB", false),
            ("AIOStreams", "[RD+] AIOStreams 4K", "Film.2160p.WEB-DL.DV.HDR10Plus.DDP5.1.Atmos.German.DL-FRAMES.mkv\n💾 24.6 GB 🇩🇪 🇬🇧", false),
            ("AIOStreams", "[RD+] AIOStreams 4K", "Film.2160p.WEB-DL.HDR10.DDP5.1.HEVC-FRAMES.mkv\n💾 16.3 GB", false),
            ("Webtor.io", "[⚡WT]\nTorrentio 4K", "Film.2160p.UHD.BluRay.HDR10.DTS-HD.MA.7.1.German.DL-FRAMES.mkv\n💾 41.9 GB 🇩🇪 🇬🇧", true),
            ("AIOStreams", "[RD+] AIOStreams 1080p", "Film.1080p.BluRay.REMUX.AVC.DTS-HD.MA.5.1-FRAMES.mkv\n💾 29.4 GB", false),
            ("AIOStreams", "[RD+] AIOStreams 1080p", "Film.1080p.BluRay.German.DL.DTS.x264-FRAMES.mkv\n💾 12.8 GB 🇩🇪 🇬🇧", false),
            ("Webtor.io", "[⚡WT]\nTorrentio 1080p", "Film.1080p.WEB-DL.DDP5.1.H.264-FRAMES.mkv\n💾 6.4 GB", true),
            ("Webtor.io", "[WT]\nTorrentio 1080p", "Film.1080p.WEBRip.German.AC3.x265-FRAMES.mkv\n💾 3.1 GB 🇩🇪", true),
            ("AIOStreams", "[RD+] AIOStreams 720p", "Film.720p.WEB-DL.AAC.2.0.H.264-FRAMES.mkv\n💾 1.4 GB", false),
            ("Webtor.io", "[P2P]\nTorrentio 720p", "Film.720p.HDTV.German.AAC.x264-FRAMES.mkv\n💾 950 MB 🇩🇪", true),
        ]
        return rows.enumerated().map { index, row in
            SourcedStream(
                stream: FramesCore.Stream(url: video, name: row.name, title: row.title),
                addonName: row.addon, index: index, isWebtorAddon: row.webtor
            )
        }
    }

    /// „Ton“ und „Untertitel“ auch ohne passende Spuren zeigen, damit alle Tasten unten im Player zu sehen sind.
    static var showsTrackButtons: Bool { process.arguments.contains("-frames-spuren") }
    #else
    static let showsTrackButtons = false
    static let setupDemo = false
    static var transport: any HTTPTransport { URLSessionTransport() }
    static let demoEmail = ""
    static let demoPassword = ""
    static let demoWebtorAddress = ""
    static let demoJellyfinAddress = ""
    static let jellyfinDemo = false
    static let isGuest = false
    static let launchStyle: LaunchStyle? = nil
    static let sampleStreams: [SourcedStream]? = nil
    static let login: (email: String, password: String)? = nil
    static let video: URL? = nil
    static let opensXRay = false
    static let playsEpisodes = false
    static let autoSkip = false
    static let sampleSegments: MediaSegments? = nil
    static let episodeStreams: [SourcedStream]? = nil
    static let discFilm = false
    static let discTitle: String? = nil
    #endif
}
#endif
