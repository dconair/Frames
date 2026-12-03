#if canImport(SwiftUI)
import SwiftUI
import CoreText

/// Ein Farbschema für die ganze App. Jedes Schema bringt Flächen, Text, Signalfarbe mit Verlauf,
/// die Stärke des Leuchtens und die beiden Farbcodes für Bild und Ton mit. Limette ist der Standard.
public enum SignalColorTheme: String, CaseIterable, Identifiable, Sendable {
    case limette, bernstein, signalrot, kobalt, phosphor, neon, graphit, papier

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

/// Das gewählte Erscheinungsbild. Views, die Farben oder Schriften aus `Signal` lesen,
/// zeichnen sich bei einer Änderung von selbst neu. Die Wahl bleibt über Neustarts erhalten.
@Observable
public final class SignalAppearance: @unchecked Sendable {
    public static let shared = SignalAppearance()

    private static let themeKey = "frames.appearance.theme"
    private static let typefaceKey = "frames.appearance.typeface"
    private static let buttonLookKey = "frames.appearance.buttonLook"

    private var storedTheme: SignalColorTheme
    private var storedTypeface: SignalTypeface
    private var storedButtonLook: SignalButtonLook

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
        public static let focus = Animation.spring(duration: 0.38, bounce: 0.18)
        /// Tafeln und Seiten gleiten herein und blenden dabei auf. Ohne Nachschwingen, ruhig.
        public static let sheet = Animation.spring(duration: 0.5, bounce: 0.06)
        /// Tasten geben beim Drücken schnell nach und federn beim Loslassen zurück.
        public static let press = Animation.spring(duration: 0.24, bounce: 0.32)
        /// Auswahl wandert, etwa die Markierung in der Seitenleiste oder bei Segmenten.
        public static let select = Animation.spring(duration: 0.42, bounce: 0.2)
        /// Inhalte, die nachgeladen erscheinen: Poster, Reihen, Bilder.
        public static let appear = Animation.spring(duration: 0.6, bounce: 0)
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
