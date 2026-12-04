#if canImport(SwiftUI)
import SwiftUI
import CoreText

/// Ein Farbschema für die ganze App. Jedes Schema bringt Flächen, Text, Signalfarbe mit Verlauf,
/// die Stärke des Leuchtens und die beiden Farbcodes für Bild und Ton mit. Limette ist der Standard.
public enum SignalColorTheme: String, CaseIterable, Identifiable, Sendable {
    case limette, bernstein, signalrot, kobalt, phosphor, neon, graphit
    // Dunkle Schemata der zweiten Runde.
    case oled, mitternacht, petrol, kupfer, aurora, karmin
    case papier

    public var id: String { rawValue }

    public var label: String {
        switch self {
        case .limette: return "LIMETTE"
        case .bernstein: return "BERNSTEIN"
        case .signalrot: return "SIGNALROT"
        case .kobalt: return "KOBALT"
        case .phosphor: return "PHOSPHOR"
        case .neon: return "NEON"
        case .graphit: return "GRAPHIT"
        case .oled: return "OLED"
        case .mitternacht: return "MITTERNACHT"
        case .petrol: return "PETROL"
        case .kupfer: return "KUPFER"
        case .aurora: return "AURORA"
        case .karmin: return "KARMIN"
        case .papier: return "PAPIER"
        }
    }

    /// Kurze Beschreibung unter dem Namen in den Einstellungen.
    public var detail: String {
        switch self {
        case .limette: return "STANDARD"
        case .bernstein: return "WARM"
        case .signalrot: return "KRÄFTIG"
        case .kobalt: return "KÜHL"
        case .phosphor: return "TERMINAL"
        case .neon: return "LEUCHTEND"
        case .graphit: return "OHNE FARBE"
        case .oled: return "TIEFSCHWARZ"
        case .mitternacht: return "INDIGO"
        case .petrol: return "TIEFSEE"
        case .kupfer: return "GEDÄMPFT"
        case .aurora: return "VIOLETT"
        case .karmin: return "KINO"
        case .papier: return "HELL"
        }
    }

    /// Helle Schemata stellen das System auf hell, damit Statusleiste und Systemelemente passen.
    public var isLight: Bool { self == .papier }

    var colors: SignalColors {
        switch self {
        case .limette:
            return SignalColors(
                background: 0x0E1012, panelTop: 0x20252B, panelBottom: 0x121518, panelActive: 0x1C2025,
                sidebarTop: 0x191C20, sidebarBottom: 0x0F1113, line: 0x2A2F36, border: 0x4A515B,
                text: 0xE8EAED, textSoft: 0xC4CAD2, textMuted: 0xAAB2BC,
                accent: 0xC6F24E, accentTop: 0xDCFF73, accentBottom: 0xA9D62F, onAccent: 0x0E1012,
                picture: 0xA895FF, sound: 0x5FE0E6, glow: 0.35
            )
        case .bernstein:
            return SignalColors(
                background: 0x12100C, panelTop: 0x2A251D, panelBottom: 0x17140F, panelActive: 0x25211A,
                sidebarTop: 0x1E1A14, sidebarBottom: 0x110F0B, line: 0x332D23, border: 0x5A5142,
                text: 0xF0EBE1, textSoft: 0xD2CABB, textMuted: 0xB3AA99,
                accent: 0xFFB23E, accentTop: 0xFFC869, accentBottom: 0xE8951C, onAccent: 0x16110A,
                picture: 0xFF8A6B, sound: 0x7FD4C1, glow: 0.35
            )
        case .signalrot:
            return SignalColors(
                background: 0x0F0F10, panelTop: 0x232325, panelBottom: 0x141415, panelActive: 0x1F1F21,
                sidebarTop: 0x1A1A1C, sidebarBottom: 0x0E0E0F, line: 0x2D2D30, border: 0x525257,
                text: 0xEDEDED, textSoft: 0xC9C9CC, textMuted: 0xA9A9AE,
                accent: 0xFF5A36, accentTop: 0xFF7A58, accentBottom: 0xE8401C, onAccent: 0x140604,
                picture: 0xF5C84B, sound: 0x7CC4FF, glow: 0.4
            )
        case .kobalt:
            return SignalColors(
                background: 0x0A0E15, panelTop: 0x1B2534, panelBottom: 0x0F151F, panelActive: 0x18212E,
                sidebarTop: 0x141B27, sidebarBottom: 0x0A0E15, line: 0x243043, border: 0x42546F,
                text: 0xE6ECF5, textSoft: 0xBFCBDB, textMuted: 0x9FADC2,
                accent: 0x5B9DFF, accentTop: 0x82B6FF, accentBottom: 0x3D7FE8, onAccent: 0x04101F,
                picture: 0xC3A6FF, sound: 0x6FE8C8, glow: 0.45
            )
        case .phosphor:
            return SignalColors(
                background: 0x090E0B, panelTop: 0x19241D, panelBottom: 0x0D1410, panelActive: 0x17211B,
                sidebarTop: 0x131B16, sidebarBottom: 0x090E0B, line: 0x223128, border: 0x3F5548,
                text: 0xE3EDE6, textSoft: 0xBDCDC3, textMuted: 0x9CAFA3,
                accent: 0x4DF29A, accentTop: 0x7CFFB8, accentBottom: 0x2BD47C, onAccent: 0x03140B,
                picture: 0xE5F06A, sound: 0x6CCBFF, glow: 0.35
            )
        case .neon:
            return SignalColors(
                background: 0x0F0B14, panelTop: 0x251C30, panelBottom: 0x15101C, panelActive: 0x21192B,
                sidebarTop: 0x1B1524, sidebarBottom: 0x0E0A13, line: 0x30263D, border: 0x554769,
                text: 0xEEE8F5, textSoft: 0xCDC3DA, textMuted: 0xADA2BD,
                accent: 0xFF58D0, accentTop: 0xFF85DE, accentBottom: 0xE836B5, onAccent: 0x1A0414,
                picture: 0x9B8CFF, sound: 0x57E6CB, glow: 0.45
            )
        case .graphit:
            return SignalColors(
                background: 0x0D0D0E, panelTop: 0x232426, panelBottom: 0x141415, panelActive: 0x1F2022,
                sidebarTop: 0x1A1A1C, sidebarBottom: 0x0D0D0E, line: 0x2C2D30, border: 0x505257,
                text: 0xECECEC, textSoft: 0xC8C9CC, textMuted: 0xA6A8AD,
                accent: 0xF2F2F0, accentTop: 0xFFFFFF, accentBottom: 0xD6D6D2, onAccent: 0x0D0D0E,
                picture: 0xC9BFEA, sound: 0xB5DDE0, glow: 0.2
            )
        case .oled:
            // Echtes Schwarz für OLED-Fernseher: Flächen heben sich nur über Linien ab, nicht über Grau.
            return SignalColors(
                background: 0x000000, panelTop: 0x15161A, panelBottom: 0x08080A, panelActive: 0x131418,
                sidebarTop: 0x050506, sidebarBottom: 0x000000, line: 0x22242A, border: 0x3E424B,
                text: 0xF2F3F5, textSoft: 0xC9CDD4, textMuted: 0x9AA0AA,
                accent: 0x8FE3FF, accentTop: 0xB4EEFF, accentBottom: 0x5CCCF2, onAccent: 0x00131A,
                picture: 0xB39CFF, sound: 0x7DF0C4, glow: 0.4
            )
        case .mitternacht:
            return SignalColors(
                background: 0x0B0C1A, panelTop: 0x1D1F38, panelBottom: 0x101123, panelActive: 0x1A1C33,
                sidebarTop: 0x14152B, sidebarBottom: 0x0A0B18, line: 0x262946, border: 0x464A78,
                text: 0xE9EAF7, textSoft: 0xC4C6E2, textMuted: 0xA1A4C6,
                accent: 0x9A8CFF, accentTop: 0xB6ABFF, accentBottom: 0x7D6CF2, onAccent: 0x0C0824,
                picture: 0xFF9BD2, sound: 0x6FE3E8, glow: 0.45
            )
        case .petrol:
            return SignalColors(
                background: 0x071214, panelTop: 0x15292C, panelBottom: 0x0B1A1C, panelActive: 0x132528,
                sidebarTop: 0x0F2022, sidebarBottom: 0x061012, line: 0x1C3336, border: 0x3A5B5F,
                text: 0xE1F0EF, textSoft: 0xBAD3D1, textMuted: 0x97B4B1,
                accent: 0x2EE6CF, accentTop: 0x6CF5E2, accentBottom: 0x14C4AE, onAccent: 0x021412,
                picture: 0xF2C66D, sound: 0x8FB8FF, glow: 0.4
            )
        case .kupfer:
            return SignalColors(
                background: 0x120D0B, panelTop: 0x2A1E19, panelBottom: 0x18110E, panelActive: 0x261B17,
                sidebarTop: 0x1E1512, sidebarBottom: 0x100B09, line: 0x35271F, border: 0x5E4639,
                text: 0xF2E8E2, textSoft: 0xD6C5BB, textMuted: 0xB6A296,
                accent: 0xE8875A, accentTop: 0xF4A47D, accentBottom: 0xCC6A3D, onAccent: 0x1A0B04,
                picture: 0xD9A6FF, sound: 0x77D4C4, glow: 0.35
            )
        case .aurora:
            return SignalColors(
                background: 0x0D0A14, panelTop: 0x221B33, panelBottom: 0x140F1E, panelActive: 0x1F182E,
                sidebarTop: 0x181225, sidebarBottom: 0x0B0811, line: 0x2C2440, border: 0x4F4370,
                text: 0xEFEAF7, textSoft: 0xCEC5E0, textMuted: 0xADA2C4,
                accent: 0x7CF5B4, accentTop: 0xA6FFCF, accentBottom: 0x52DE94, onAccent: 0x04170C,
                picture: 0xC59CFF, sound: 0x6FC8FF, glow: 0.45
            )
        case .karmin:
            return SignalColors(
                background: 0x100A0C, panelTop: 0x28181D, panelBottom: 0x170E11, panelActive: 0x24151A,
                sidebarTop: 0x1C1014, sidebarBottom: 0x0E0809, line: 0x33212A, border: 0x5A3C47,
                text: 0xF4E9EC, textSoft: 0xD8C3C9, textMuted: 0xB79EA6,
                accent: 0xFF3D6E, accentTop: 0xFF6E92, accentBottom: 0xE01F52, onAccent: 0x1A0309,
                picture: 0xFFC46B, sound: 0x7AD8FF, glow: 0.45
            )
        case .papier:
            return SignalColors(
                background: 0xECEAE4, panelTop: 0xF8F7F3, panelBottom: 0xE9E6DF, panelActive: 0xFFFFFF,
                sidebarTop: 0xE4E1DA, sidebarBottom: 0xDAD7CF, line: 0xCFCBC2, border: 0xA39E93,
                text: 0x17181A, textSoft: 0x3A3C40, textMuted: 0x5C5F65,
                accent: 0xE0471C, accentTop: 0xEE5C30, accentBottom: 0xCC3A12, onAccent: 0xFFFFFF,
                picture: 0x5A45D0, sound: 0x0B7F86, glow: 0.25, danger: 0xC2321A
            )
        }
    }

    /// Der Player bleibt immer dunkel, auch im hellen Schema: Video wirkt nur auf Schwarz.
    /// Helle Schemata behalten dort ihre Signalfarbe, Flächen und Text kommen aus Graphit.
    var stageColors: SignalColors {
        guard isLight else { return colors }
        let dark = SignalColorTheme.graphit.colors
        let own = colors
        return SignalColors(
            background: dark.background, panelTop: dark.panelTop, panelBottom: dark.panelBottom, panelActive: dark.panelActive,
            sidebarTop: dark.sidebarTop, sidebarBottom: dark.sidebarBottom, line: dark.line, border: dark.border,
            text: dark.text, textSoft: dark.textSoft, textMuted: dark.textMuted,
            accent: 0xFF5A30, accentTop: 0xFF7A52, accentBottom: own.accentBottom, onAccent: own.onAccent,
            picture: 0xA895FF, sound: 0x5FE0E6, glow: 0.35
        )
    }
}

struct SignalColors {
    let background, panelTop, panelBottom, panelActive, sidebarTop, sidebarBottom, line, border: UInt32
    let text, textSoft, textMuted, accent, accentTop, accentBottom, onAccent, picture, sound: UInt32
    /// Deckkraft des Lichtscheins um fokussierte Elemente, bezogen auf Limette mit 0,35.
    let glow: Double
    var danger: UInt32 = 0xFF7A66
}

/// Ein Schriftpaar: eine Schrift für Titel und Fließtext, eine Mono für Metadaten.
public enum SignalTypeface: String, CaseIterable, Sendable {
    /// Space Grotesk und JetBrains Mono.
    case standard
    /// Chakra Petch und Azeret Mono.
    case konsole

    public var label: String {
        switch self {
        case .standard: return "STANDARD"
        case .konsole: return "KONSOLE"
        }
    }
}

/// Form der Tasten. „Kantig“ ist der Signal-Look mit Rahmen, „Kapsel“ der weichere Gegenentwurf:
/// runde Enden, matte Fläche statt Rahmen, die Haupttaste leuchtet.
public enum SignalButtonLook: String, CaseIterable, Sendable {
    case kantig, kapsel

    public var label: String {
        switch self {
        case .kantig: return "KANTIG"
        case .kapsel: return "KAPSEL"
        }
    }
}

/// Kacheln auf Home. „Poster“ sind die hohen Cover, „Breit“ arbeitet wie Google TV mit Szenenbildern
/// und Logos und setzt oben eine große Bühne mit wechselnden Titeln.
public enum SignalHomeLayout: String, CaseIterable, Sendable {
    case poster, landscape

    public var label: String {
        switch self {
        case .poster: return "POSTER"
        case .landscape: return "BREIT"
        }
    }
}

/// Das gewählte Erscheinungsbild. Views, die Farben oder Schriften aus `Signal` lesen,
/// zeichnen sich bei einer Änderung von selbst neu. Die Wahl bleibt über Neustarts erhalten.
@Observable
public final class SignalAppearance: @unchecked Sendable {
    public static let shared = SignalAppearance()

    private static let themeKey = "frames.appearance.theme"
    private static let typefaceKey = "frames.appearance.typeface"
    private static let buttonLookKey = "frames.appearance.buttonLook"
    private static let homeLayoutKey = "frames.appearance.homeLayout"

    private var storedTheme: SignalColorTheme
    private var storedTypeface: SignalTypeface
    private var storedButtonLook: SignalButtonLook
    private var storedHomeLayout: SignalHomeLayout

    /// Wahr, solange der Player zu sehen ist. Dann gelten die dunklen Bühnenfarben des Schemas.
    public var isOnStage = false

    /// Die Farben, die gerade gelten.
    var colors: SignalColors { isOnStage ? storedTheme.stageColors : storedTheme.colors }

    /// Ob gerade hell gezeichnet wird. Im Player nie.
    public var isLight: Bool { storedTheme.isLight && !isOnStage }

    public var buttonLook: SignalButtonLook {
        get { storedButtonLook }
        set {
            storedButtonLook = newValue
            UserDefaults.standard.set(newValue.rawValue, forKey: Self.buttonLookKey)
        }
    }

    public var homeLayout: SignalHomeLayout {
        get { storedHomeLayout }
        set {
            storedHomeLayout = newValue
            UserDefaults.standard.set(newValue.rawValue, forKey: Self.homeLayoutKey)
        }
    }

    public var theme: SignalColorTheme {
        get { storedTheme }
        set {
            storedTheme = newValue
            UserDefaults.standard.set(newValue.rawValue, forKey: Self.themeKey)
        }
    }

    public var typeface: SignalTypeface {
        get { storedTypeface }
        set {
            storedTypeface = newValue
            UserDefaults.standard.set(newValue.rawValue, forKey: Self.typefaceKey)
        }
    }

    private init() {
        let defaults = UserDefaults.standard
        var theme = defaults.string(forKey: Self.themeKey).flatMap(SignalColorTheme.init(rawValue:)) ?? .limette
        #if DEBUG
        // Für die Aufnahmen im Simulator: `-frames-farbe kobalt` startet direkt im gewünschten Schema.
        let arguments = ProcessInfo.processInfo.arguments
        if let index = arguments.firstIndex(of: "-frames-farbe"), index + 1 < arguments.count,
           let forced = SignalColorTheme(rawValue: arguments[index + 1]) {
            theme = forced
        }
        #endif
        var layout = defaults.string(forKey: Self.homeLayoutKey).flatMap(SignalHomeLayout.init(rawValue:)) ?? .poster
        #if DEBUG
        // `-frames-home landscape` startet mit breiten Kacheln.
        if let index = arguments.firstIndex(of: "-frames-home"), index + 1 < arguments.count,
           let forced = SignalHomeLayout(rawValue: arguments[index + 1]) {
            layout = forced
        }
        #endif
        storedHomeLayout = layout
        storedTheme = theme
        storedTypeface = defaults.string(forKey: Self.typefaceKey).flatMap(SignalTypeface.init(rawValue:)) ?? .standard
        // Standard bleibt der kantige Signal-Look, die Kapsel ist in den Einstellungen wählbar.
        storedButtonLook = defaults.string(forKey: Self.buttonLookKey).flatMap(SignalButtonLook.init(rawValue:)) ?? .kantig
    }
}

/// Das Signal-Design: dunkle Flächen, eine Signalfarbe, Mono für Metadaten, weiche Bewegung.
/// Farben und Schriften folgen dem gewählten Erscheinungsbild.
public enum Signal {
    public enum Palette {
        private static var colors: SignalColors { SignalAppearance.shared.colors }

        public static var background: Color { Color(hex: colors.background) }
        public static var panelTop: Color { Color(hex: colors.panelTop) }
        public static var panelBottom: Color { Color(hex: colors.panelBottom) }
        public static var panelActive: Color { Color(hex: colors.panelActive) }
        public static var sidebarTop: Color { Color(hex: colors.sidebarTop) }
        public static var sidebarBottom: Color { Color(hex: colors.sidebarBottom) }
        public static var line: Color { Color(hex: colors.line) }
        public static var border: Color { Color(hex: colors.border) }
        public static var text: Color { Color(hex: colors.text) }
        public static var textSoft: Color { Color(hex: colors.textSoft) }
        public static var textMuted: Color { Color(hex: colors.textMuted) }
        /// Signalfarbe des Themas und Farbcode für die Auflösung. Im Thema Limette ist sie limettengrün.
        public static var lime: Color { Color(hex: colors.accent) }
        public static var limeTop: Color { Color(hex: colors.accentTop) }
        public static var limeBottom: Color { Color(hex: colors.accentBottom) }
        /// Farbcode für Bildangaben wie Dolby Vision.
        public static var violet: Color { Color(hex: colors.picture) }
        /// Farbcode für Tonangaben wie Atmos.
        public static var cyan: Color { Color(hex: colors.sound) }
        /// Text und Zeichen auf einer Fläche in Signalfarbe.
        public static var onAccent: Color { Color(hex: colors.onAccent) }
        public static var danger: Color { Color(hex: colors.danger) }
        /// Faktor für Lichtscheine: 1 bei Limette, weniger bei Graphit, mehr bei Kobalt und Neon.
        public static var glow: Double { colors.glow / 0.35 }

        public static var panel: LinearGradient { LinearGradient(colors: [panelTop, panelBottom], startPoint: .top, endPoint: .bottom) }
        public static var sidebar: LinearGradient { LinearGradient(colors: [sidebarTop, sidebarBottom], startPoint: .top, endPoint: .bottom) }
        public static var limeFill: LinearGradient { LinearGradient(colors: [limeTop, limeBottom], startPoint: .top, endPoint: .bottom) }
    }

    /// Bewegung. Alles federt statt auf festen Kurven zu laufen: Federn nehmen die Geschwindigkeit
    /// einer laufenden Bewegung mit, wenn mitten drin ein neues Ziel kommt. So bleibt schnelles Wischen
    /// und Durchklicken flüssig, statt bei jedem Wechsel neu anzusetzen.
    public enum Motion {
        /// Fokus gleitet weiter und setzt mit einem Hauch Nachschwingen auf.
        public static let focus = Animation.spring(duration: 0.36, bounce: 0.24)
        /// Tafeln und Seiten gleiten herein und blenden dabei auf. Ohne Nachschwingen, ruhig.
        public static let sheet = Animation.spring(duration: 0.5, bounce: 0.06)
        /// Tasten geben beim Drücken schnell nach und federn beim Loslassen zurück.
        public static let press = Animation.spring(duration: 0.24, bounce: 0.32)
        /// Auswahl wandert, etwa die Markierung in der Seitenleiste oder bei Segmenten.
        public static let select = Animation.spring(duration: 0.42, bounce: 0.2)
        /// Inhalte, die nachgeladen erscheinen: Poster, Reihen, Bilder.
        public static let appear = Animation.spring(duration: 0.6, bounce: 0)
        /// Große Auftritte: die Bühne auf Home, der Einstieg in die Detailseite. Schnell los, weich aus, ein Hauch Schwung.
        public static let hero = Animation.spring(duration: 0.72, bounce: 0.14)
        /// Elemente, die nacheinander einsetzen: jedes folgende 70 ms später, wie eine kleine Welle.
        public static func staggered(_ index: Int) -> Animation {
            Animation.spring(duration: 0.64, bounce: 0.16).delay(Double(index) * 0.07)
        }
        /// Ein Bild aus dem Netz wird scharf und setzt sich. Ohne Nachschwingen, damit nichts wackelt.
        public static let develop = Animation.spring(duration: 0.55, bounce: 0)
        /// Bewegung beim Öffnen einer Seite: Teile gleiten an ihren Platz, die nächsten setzen 45 ms später ein.
        /// Die Bewegung trägt den Auftritt, nicht das Aufblenden.
        public static func entrance(_ index: Int) -> Animation {
            Animation.spring(duration: 0.62, bounce: 0.12).delay(Double(index) * 0.045)
        }
        /// Das Aufblenden dazu: kurz und früh fertig, damit kein Überblenden stehen bleibt.
        public static func entranceFade(_ index: Int) -> Animation {
            Animation.easeOut(duration: 0.22).delay(Double(index) * 0.045)
        }
        /// Zeilen einer Liste, die nacheinander einlaufen: alle 35 ms die nächste.
        public static func cascade(_ index: Int) -> Animation {
            Animation.spring(duration: 0.5, bounce: 0.1).delay(Double(index) * 0.035)
        }
        /// Die Kachel wächst auf Apple TV und Mac zur Detailseite: zügig los, weich aufsetzen.
        public static let flight = Animation.spring(duration: 0.66, bounce: 0.06)
        /// Der Rückweg in die Kachel: etwas schneller als der Hinweg und mit einem Hauch Nachgeben beim Aufsetzen,
        /// damit die Kachel spürbar an ihrem Platz ankommt.
        public static let flightBack = Animation.spring(duration: 0.56, bounce: 0.1)
        /// Langsames Heranfahren an Hintergrundbilder, wie bei Apple TV.
        public static let drift = Animation.easeInOut(duration: 24).repeatForever(autoreverses: true)
        /// Die fokussierte Kachel wächst auf 106 %.
        public static let focusScale: CGFloat = 1.06
        /// Gedrückte Tasten und Kacheln geben auf 96 % nach.
        public static let pressScale: CGFloat = 0.96
    }

    /// Maße der Bedienelemente, damit Tasten, Segmente und Chips überall gleich hoch und gleich rund sind.
    public enum Control {
        /// Höhe normaler Tasten und Segmente. Auf dem iPhone mindestens 44 Punkte, wie Apple es für Fingertipps vorsieht.
        public static var height: CGFloat { max(44, Signal.pt(60)) }
        /// Höhe der kleinen Chips für Sortierung und Filter.
        public static var compactHeight: CGFloat { max(36, Signal.pt(48)) }
        public static var paddingH: CGFloat { Signal.pt(26) }
        public static var compactPaddingH: CGFloat { Signal.pt(16) }
        public static let radius: CGFloat = 8
        public static let compactRadius: CGFloat = 6
        /// Höhe der Eingabefelder.
        public static var fieldHeight: CGFloat { max(48, Signal.pt(72)) }
        /// Abstand zwischen Tasten in einer Reihe.
        public static var spacing: CGFloat { max(8, Signal.pt(12)) }
    }

    /// Die Entwürfe sind für den Fernseher bemaßt. Auf den anderen Geräten wird kleiner gesetzt.
    public static var scale: CGFloat {
        #if os(tvOS)
        return 1
        #elseif os(macOS)
        return 0.6
        #else
        return 0.56
        #endif
    }

    /// Rechnet ein Maß aus dem tvOS-Entwurf auf das aktuelle Gerät um.
    public static func pt(_ tvPoints: CGFloat) -> CGFloat {
        (tvPoints * scale).rounded()
    }

    /// Wie `pt`, aber mit Untergrenze, damit Text auf kleinen Geräten lesbar bleibt.
    public static func text(_ tvPoints: CGFloat) -> CGFloat {
        max(11, pt(tvPoints))
    }
}

extension Color {
    public init(hex: UInt32, opacity: Double = 1) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xFF) / 255,
            green: Double((hex >> 8) & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255,
            opacity: opacity
        )
    }
}

public enum SignalWeight: CGFloat, Sendable {
    case regular = 400, medium = 500, semibold = 600, bold = 700
}

public enum SignalFonts {
    private static let registered: Bool = {
        let files = [
            "SpaceGrotesk", "JetBrainsMono", "AzeretMono",
            "ChakraPetch-Regular", "ChakraPetch-Medium", "ChakraPetch-SemiBold", "ChakraPetch-Bold",
        ]
        for name in files {
            guard let url = Bundle.module.url(forResource: name, withExtension: "ttf") else { continue }
            CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
        }
        return true
    }()

    /// Meldet die mitgelieferten Schriften an. Mehrfache Aufrufe sind harmlos.
    public static func register() {
        _ = registered
    }

    /// Schriften werden bei jedem Zeichnen angefragt. Das Erzeugen aus der Beschreibung ist teuer,
    /// deshalb wird jede Kombination aus Familie, Größe und Strichstärke nur einmal gebaut.
    private static let cache = FontCache()

    /// Für variable Fonts. Die Strichstärke wird über die Achse `wght` gesetzt.
    static func make(family: String, size: CGFloat, weight: SignalWeight) -> Font {
        cache.font(for: "\(family)|\(size)|\(weight.rawValue)") {
            register()
            let weightAxis = NSNumber(value: 0x7767_6874)
            let attributes: [CFString: Any] = [
                kCTFontFamilyNameAttribute: family,
                kCTFontVariationAttribute: [weightAxis: NSNumber(value: Double(weight.rawValue))],
            ]
            let descriptor = CTFontDescriptorCreateWithAttributes(attributes as CFDictionary)
            return Font(CTFontCreateWithFontDescriptor(descriptor, size, nil))
        }
    }

    /// Chakra Petch liegt als einzelne Schnitte vor, einer je Strichstärke.
    static func makeChakraPetch(size: CGFloat, weight: SignalWeight) -> Font {
        register()
        let cut: String
        switch weight {
        case .regular: cut = "Regular"
        case .medium: cut = "Medium"
        case .semibold: cut = "SemiBold"
        case .bold: cut = "Bold"
        }
        return cache.font(for: "ChakraPetch-\(cut)|\(size)") {
            Font(CTFontCreateWithName("ChakraPetch-\(cut)" as CFString, size, nil))
        }
    }
}

/// Merkt sich fertige Schriften. Von mehreren Threads aus nutzbar.
private final class FontCache: @unchecked Sendable {
    private var fonts: [String: Font] = [:]
    private let lock = NSLock()

    func font(for key: String, make: () -> Font) -> Font {
        lock.lock()
        defer { lock.unlock() }
        if let font = fonts[key] { return font }
        let font = make()
        fonts[key] = font
        return font
    }
}

extension Font {
    /// Schrift für Titel und Fließtext. Die Größe ist ein Maß aus dem tvOS-Entwurf.
    public static func signal(_ tvSize: CGFloat, _ weight: SignalWeight = .regular) -> Font {
        switch SignalAppearance.shared.typeface {
        case .standard:
            return SignalFonts.make(family: "Space Grotesk", size: Signal.text(tvSize), weight: weight)
        case .konsole:
            return SignalFonts.makeChakraPetch(size: Signal.text(tvSize), weight: weight)
        }
    }

    /// Mono für Metadaten, Badges und Tasten.
    public static func signalMono(_ tvSize: CGFloat, _ weight: SignalWeight = .medium) -> Font {
        switch SignalAppearance.shared.typeface {
        case .standard:
            return SignalFonts.make(family: "JetBrains Mono", size: Signal.text(tvSize), weight: weight)
        case .konsole:
            // Azeret Mono läuft breiter und wird deshalb etwas kleiner gesetzt.
            return SignalFonts.make(family: "Azeret Mono", size: (Signal.text(tvSize) * 0.93).rounded(), weight: weight)
        }
    }
}
#endif
