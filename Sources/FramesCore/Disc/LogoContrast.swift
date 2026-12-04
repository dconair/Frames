import Foundation

/// Wie ein Titel-Logo gezeichnet wird: Richtung (dunkle oder helle Hilfe), Schatten, Kontur, Schleier, Platte.
/// Alle Stärken liegen zwischen 0 und 1.
public struct LogoTreatment: Sendable, Hashable {
    /// Dunkle Hilfen für helle Logos, helle für dunkle.
    public var darkAid: Bool
    public var shadow: Double
    public var outline: Double
    public var scrim: Double
    /// Deckkraft der unscharfen Platte. 0 heißt keine Platte.
    public var plate: Double
    /// Das Logo wird hell eingefärbt, weil es selbst fast schwarz ist.
    public var tint: Bool

    public init(darkAid: Bool = true, shadow: Double = 0.55, outline: Double = 0, scrim: Double = 0, plate: Double = 0, tint: Bool = false) {
        self.darkAid = darkAid
        self.shadow = shadow
        self.outline = outline
        self.scrim = scrim
        self.plate = plate
        self.tint = tint
    }

    /// Feste Varianten. „Auto“ ohne Messung fällt auf den Schatten zurück.
    public static func preset(_ style: LogoStyle, strength: LogoStrength) -> LogoTreatment {
        let s = strength.factor
        switch style {
        case .shadow, .automatic: return LogoTreatment()
        case .outline: return LogoTreatment(shadow: 0.5, outline: 0.35 + 0.6 * s)
        case .scrim: return LogoTreatment(scrim: 0.2 + 0.55 * s)
        case .glass: return LogoTreatment(shadow: 0.25, plate: 0.2 + 0.5 * s)
        }
    }
}

/// Messwerte hinter und im Logo. Helligkeiten als relative Luminanz (0…1), Unruhe als Streuung von L* (0…100).
public struct LogoMeasurement: Sendable, Hashable {
    public var logoLuminance: Double
    public var backgroundLuminance: Double
    public var busyness: Double

    public init(logoLuminance: Double, backgroundLuminance: Double, busyness: Double) {
        self.logoLuminance = logoLuminance
        self.backgroundLuminance = backgroundLuminance
        self.busyness = busyness
    }

    /// Kontrastverhältnis nach WCAG.
    public static func contrast(_ a: Double, _ b: Double) -> Double {
        (max(a, b) + 0.05) / (min(a, b) + 0.05)
    }

    /// L* (0…100) aus relativer Luminanz.
    public static func lightness(_ y: Double) -> Double {
        y > 0.008856 ? 116 * cbrt(y) - 16 : 903.3 * y
    }

    /// Relative Luminanz aus sRGB-Werten 0…1.
    public static func luminance(red: Double, green: Double, blue: Double) -> Double {
        func linear(_ c: Double) -> Double { c <= 0.04045 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4) }
        return 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue)
    }

    /// Die Wahl von „Auto“: je weniger Kontrast und je unruhiger der Grund, desto mehr Hilfe.
    /// Helle Logos (L* ab 45) bekommen dunkle Hilfen, dunkle helle. Fast schwarze Logos auf dunklem
    /// Grund werden auf Wunsch hell eingefärbt, dann wirken die dunklen Hilfen.
    public func automatic(strength: LogoStrength, tintDark: Bool) -> LogoTreatment {
        var logo = logoLuminance
        var tint = false
        if tintDark, logo < 0.06, Self.contrast(logo, backgroundLuminance) < 3.2 {
            tint = true
            logo = 0.88
        }
        let darkAid = tint || Self.lightness(logo) >= 45
        let contrast = Self.contrast(logo, backgroundLuminance)
        let need = min(1, max(0, (4.5 - contrast) / 3.5))
        let noise = min(1, max(0, (busyness - 8) / 16))
        let amount = min(1, max(need, noise * 0.8) * (0.4 + strength.factor))
        let scrim = amount < 0.12 ? 0 : (darkAid ? 0.15 + 0.5 * amount : 0.12 + 0.4 * amount)
        let outline = (need > 0.35 || noise > 0.25) ? 0.3 + 0.55 * amount : 0
        return LogoTreatment(darkAid: darkAid, shadow: darkAid ? 0.55 : 0.35, outline: outline, scrim: scrim, tint: tint)
    }
}
