import Foundation

/// Sprungweite der Skip-Tasten. Vor und zurück sind getrennt einstellbar.
public enum SkipInterval: Int, Codable, Sendable, CaseIterable, Identifiable {
    case five = 5, ten = 10, twenty = 20

    public var id: Int { rawValue }
    public var seconds: Double { Double(rawValue) }
    public var label: String { "\(rawValue) S" }
}

/// Wie Frames mit Intro oder Rückblick umgeht. „Automatisch“ zeigt die Taste mit einem Verlauf, der sich
/// bis zum Sprung füllt. Man kann früher springen oder „Ansehen“ wählen und bleibt dann im Abschnitt.
public enum IntroSkipMode: String, Codable, Sendable, CaseIterable, Identifiable {
    case showButton, automatic, off

    public var id: String { rawValue }

    public var label: String {
        switch self {
        case .automatic: return "AUTOMATISCH"
        case .showButton: return "NUR TASTE"
        case .off: return "AUS"
        }
    }
}

/// Wartezeit, bis automatisch übersprungen wird. So lange füllt sich die Taste.
public enum AutoSkipDelay: Int, Codable, Sendable, CaseIterable, Identifiable {
    case three = 3, five = 5, eight = 8, twelve = 12

    public var id: Int { rawValue }
    public var label: String { "\(rawValue) S" }
}

/// Wie Titel-Logos auf Hintergrundbildern lesbar bleiben.
public enum LogoStyle: String, Codable, Sendable, CaseIterable, Identifiable {
    /// Weicher Schatten, wie bisher.
    case shadow
    /// Feine Kante um jede Linie, dazu Schatten.
    case outline
    /// Weich auslaufende Abdunklung hinter dem Logo.
    case scrim
    /// Unscharfe dunkle Platte hinter dem Logo.
    case glass
    /// Misst Hintergrund und Logofarbe und wählt Richtung und Stärke selbst.
    case automatic

    public var id: String { rawValue }

    public var label: String {
        switch self {
        case .shadow: return "SCHATTEN"
        case .outline: return "KONTUR"
        case .scrim: return "SCHLEIER"
        case .glass: return "GLAS"
        case .automatic: return "AUTO"
        }
    }
}

public enum LogoStrength: Int, Codable, Sendable, CaseIterable, Identifiable {
    case light = 1, medium, strong

    public var id: Int { rawValue }
    /// 0,3 · 0,6 · 0,9: so stark greifen Kontur, Schleier und Platte.
    public var factor: Double { Double(rawValue) * 0.3 }

    public var label: String {
        switch self {
        case .light: return "LEICHT"
        case .medium: return "MITTEL"
        case .strong: return "STARK"
        }
    }
}

/// Was beim Pausieren erscheint.
public enum PauseDiscStyle: String, Codable, Sendable, CaseIterable, Identifiable {
    case off
    /// Oben rechts eine Hülle, aus der die Disc gleitet.
    case sleeve
    /// Nach ein paar Sekunden ohne Eingabe: dunkles Bild, große Hülle und Disc, Position und Ende-Uhrzeit.
    case screensaver
    /// Die Disc in der Mitte ist zugleich die Weiter-Taste.
    case center

    public var id: String { rawValue }

    public var label: String {
        switch self {
        case .off: return "AUS"
        case .sleeve: return "HÜLLE"
        case .screensaver: return "RUHEBILD"
        case .center: return "MITTE"
        }
    }
}

/// Was auf der Disc zu sehen ist.
public enum DiscPrint: String, Codable, Sendable, CaseIterable, Identifiable {
    /// Cover, Logo und Angaben, von Frames gedruckt.
    case cover
    /// Die schillernde Unterseite.
    case data
    /// Eingescanntes Disc-Bild von fanart.tv, sonst das Cover.
    case scan

    public var id: String { rawValue }

    public var label: String {
        switch self {
        case .cover: return "COVER"
        case .data: return "DATENSEITE"
        case .scan: return "ECHTE DISC"
        }
    }
}

/// Sekunden pro Umdrehung.
public enum DiscSpeed: Int, Codable, Sendable, CaseIterable, Identifiable {
    case slow = 12, medium = 6, fast = 3

    public var id: Int { rawValue }
    public var seconds: Double { Double(rawValue) }

    public var label: String {
        switch self {
        case .slow: return "LANGSAM"
        case .medium: return "MITTEL"
        case .fast: return "SCHNELL"
        }
    }
}

/// Farbe der Hülle. „Nach Quelle“: schwarz bei 4K wie eine UHD-Blu-ray, sonst blau.
public enum DiscCaseColor: String, Codable, Sendable, CaseIterable, Identifiable {
    case source, black, blue

    public var id: String { rawValue }

    public var label: String {
        switch self {
        case .source: return "NACH QUELLE"
        case .black: return "SCHWARZ"
        case .blue: return "BLAU"
        }
    }
}

/// Wartezeit, bis das Ruhebild erscheint.
public enum ScreensaverDelay: Int, Codable, Sendable, CaseIterable, Identifiable {
    case three = 3, five = 5, ten = 10, twenty = 20

    public var id: Int { rawValue }
    public var seconds: Double { Double(rawValue) }
    public var label: String { "\(rawValue) S" }
}

/// Alles, was unter Einstellungen › Wiedergabe steht.
public struct PlaybackSettings: Codable, Sendable, Hashable {
    public var skipForward: SkipInterval = .ten
    public var skipBackward: SkipInterval = .ten
    public var scrubPreview: Bool = true
    /// Intro und Rückblick getrennt: wer den Rückblick sehen will, das Intro aber nicht, stellt es so ein.
    public var introSkip: IntroSkipMode = .automatic
    public var recapSkip: IntroSkipMode = .automatic
    public var autoSkipDelay: AutoSkipDelay = .five
    public var autoplayNextEpisode: Bool = true
    public var maxResolution: StreamInfo.Resolution = .uhd
    public var preferDolbyVision: Bool = true
    public var audioLanguage: String = "de"
    public var subtitleLanguage: String?
    /// Sortierung und Filter der Quellenliste. Sie gelten weiter, bis man sie ändert.
    public var streamSort: StreamSort = .recommended
    public var streamFilter = StreamFilter()
    /// Titel-Logos auf Detailseite und Home-Bühne.
    public var logoStyle: LogoStyle = .automatic
    public var logoStrength: LogoStrength = .medium
    /// Fast schwarze Logos auf dunklem Grund hell einfärben (nur bei „Auto“).
    public var logoTintDark: Bool = true
    /// Disc beim Pausieren.
    public var pauseDisc: PauseDiscStyle = .screensaver
    public var discPrint: DiscPrint = .cover
    public var discSpeed: DiscSpeed = .medium
    public var discCaseColor: DiscCaseColor = .source
    public var screensaverDelay: ScreensaverDelay = .five
    /// Freigabe, Studio und Abspann aus Wikidata ergänzen. Frei, ohne Schlüssel.
    public var discWikidata: Bool = true

    public init() {}

    // Fehlende Felder aus älteren Versionen bekommen ihre Vorgabe, statt die gespeicherten Einstellungen zu verwerfen.
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: AnyKey.self)
        let defaults = PlaybackSettings()
        skipForward = c.value("skipForward") ?? defaults.skipForward
        skipBackward = c.value("skipBackward") ?? defaults.skipBackward
        scrubPreview = c.bool("scrubPreview") ?? defaults.scrubPreview
        introSkip = c.value("introSkip") ?? defaults.introSkip
        // Ältere Versionen kannten nur eine Einstellung für beides.
        recapSkip = c.value("recapSkip") ?? c.value("introSkip") ?? defaults.recapSkip
        autoSkipDelay = c.value("autoSkipDelay") ?? defaults.autoSkipDelay
        autoplayNextEpisode = c.bool("autoplayNextEpisode") ?? defaults.autoplayNextEpisode
        maxResolution = c.value("maxResolution") ?? defaults.maxResolution
        preferDolbyVision = c.bool("preferDolbyVision") ?? defaults.preferDolbyVision
        audioLanguage = c.string("audioLanguage") ?? defaults.audioLanguage
        subtitleLanguage = c.string("subtitleLanguage")
        streamSort = c.value("streamSort") ?? defaults.streamSort
        streamFilter = c.value("streamFilter") ?? defaults.streamFilter
        logoStyle = c.value("logoStyle") ?? defaults.logoStyle
        logoStrength = c.value("logoStrength") ?? defaults.logoStrength
        logoTintDark = c.bool("logoTintDark") ?? defaults.logoTintDark
        pauseDisc = c.value("pauseDisc") ?? defaults.pauseDisc
        discPrint = c.value("discPrint") ?? defaults.discPrint
        discSpeed = c.value("discSpeed") ?? defaults.discSpeed
        discCaseColor = c.value("discCaseColor") ?? defaults.discCaseColor
        screensaverDelay = c.value("screensaverDelay") ?? defaults.screensaverDelay
        discWikidata = c.bool("discWikidata") ?? defaults.discWikidata
    }
}

extension PlaybackSettings {
    /// Was für diesen Abschnitt gilt. Abspann und Vorschau regelt die Karte „Nächste Folge“.
    public func skipMode(for kind: SegmentKind) -> IntroSkipMode {
        switch kind {
        case .intro: return introSkip
        case .recap: return recapSkip
        case .credits, .preview: return .off
        }
    }
}

public enum SkipDirection: Sendable {
    case forward, backward
}

extension PlaybackSettings {
    /// Zielposition nach einem Druck auf eine Skip-Taste, begrenzt auf Anfang und Ende.
    public func seekTarget(from position: Double, duration: Double?, direction: SkipDirection) -> Double {
        let target: Double
        switch direction {
        case .forward: target = position + skipForward.seconds
        case .backward: target = position - skipBackward.seconds
        }
        let upper = duration.map { max(0, $0) } ?? .greatestFiniteMagnitude
        return min(max(0, target), upper)
    }
}

/// Zeitanzeige im Player: „11:42“ oder „1:07:03“.
public func formatPlaybackTime(_ seconds: Double) -> String {
    guard seconds.isFinite, seconds >= 0 else { return "0:00" }
    let total = Int(seconds.rounded(.down))
    let hours = total / 3600
    let minutes = (total % 3600) / 60
    let rest = total % 60
    return hours > 0
        ? String(format: "%d:%02d:%02d", hours, minutes, rest)
        : String(format: "%d:%02d", minutes, rest)
}
