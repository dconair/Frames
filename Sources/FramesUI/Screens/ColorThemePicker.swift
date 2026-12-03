#if canImport(SwiftUI)
import SwiftUI

/// Einstellungen › Erscheinungsbild › Farbschema: jedes Schema als kleine Vorschau mit seinen eigenen Farben.
/// Ein Tipp stellt die ganze App um: Flächen, Signalfarbe, Verläufe, Leuchten und Badges.
struct ColorThemePicker: View {
    private var appearance: SignalAppearance { .shared }

    var body: some View {
        VStack(alignment: .leading, spacing: Signal.pt(18)) {
            VStack(alignment: .leading, spacing: Signal.pt(5)) {
                Text("Farbschema")
                    .font(.signal(26, .semibold))
                    .foregroundStyle(Signal.Palette.text)
                Text("Farben der ganzen App · \(appearance.theme.label) gewählt".uppercased())
                    .font(.signalMono(15))
                    .foregroundStyle(Signal.Palette.textMuted)
                    .accessibilityIdentifier("farbschema-stand")
            }
            SignalFlow(spacing: Signal.pt(14)) {
                ForEach(SignalColorTheme.allCases) { theme in
                    Button {
                        withAnimation(Signal.Motion.sheet) { appearance.theme = theme }
                    } label: {
                        ThemeSwatch(theme: theme)
                    }
                    .buttonStyle(SwatchStyle(isSelected: appearance.theme == theme))
                    .accessibilityLabel(theme.label)
                    .accessibilityIdentifier("farbe-\(theme.rawValue)")
                    .accessibilityAddTraits(appearance.theme == theme ? .isSelected : [])
                }
            }
        }
        .padding(.horizontal, Signal.pt(26))
        .padding(.vertical, Signal.pt(18))
        .frame(maxWidth: .infinity, alignment: .leading)
        .signalPanel()
    }
}

/// Kachel mit Mini-Oberfläche im jeweiligen Schema: Seitenleiste, Fläche mit Titel, Haupttaste, Badges.
private struct ThemeSwatch: View {
    let theme: SignalColorTheme

    private var colors: SignalColors { theme.colors }
    private func color(_ hex: UInt32) -> Color { Color(hex: hex) }

    static var width: CGFloat { max(132, Signal.pt(228)) }
    static var height: CGFloat { (width * 0.6).rounded() }

    var body: some View {
        let unit = Self.width / 228
        VStack(alignment: .leading, spacing: Signal.pt(10)) {
            HStack(spacing: 0) {
                // Seitenleiste mit Markierung für den gewählten Bereich.
                VStack(alignment: .leading, spacing: 7 * unit) {
                    RoundedRectangle(cornerRadius: 2 * unit).fill(color(colors.accent)).frame(width: 14 * unit, height: 10 * unit)
                        .padding(.bottom, 4 * unit)
                    HStack(spacing: 0) {
                        Rectangle().fill(color(colors.accent)).frame(width: 2 * unit)
                        Rectangle().fill(color(colors.panelActive))
                    }
                    .frame(height: 10 * unit)
                    ForEach(0..<3, id: \.self) { _ in
                        Capsule().fill(color(colors.textMuted).opacity(0.5)).frame(width: 26 * unit, height: 4 * unit)
                            .padding(.leading, 6 * unit)
                    }
                    Spacer(minLength: 0)
                }
                .padding(.vertical, 10 * unit)
                .frame(width: 52 * unit)
                .frame(maxHeight: .infinity)
                .background(LinearGradient(colors: [color(colors.sidebarTop), color(colors.sidebarBottom)], startPoint: .top, endPoint: .bottom))

                VStack(alignment: .leading, spacing: 7 * unit) {
                    Capsule().fill(color(colors.accent)).frame(width: 40 * unit, height: 4 * unit)
                    RoundedRectangle(cornerRadius: 2 * unit).fill(color(colors.text)).frame(width: 84 * unit, height: 12 * unit)
                    HStack(spacing: 4 * unit) {
                        badge(colors.accent)
                        badge(colors.picture)
                        badge(colors.sound)
                    }
                    Spacer(minLength: 0)
                    HStack(spacing: 6 * unit) {
                        RoundedRectangle(cornerRadius: 3 * unit)
                            .fill(LinearGradient(colors: [color(colors.accentTop), color(colors.accentBottom)], startPoint: .top, endPoint: .bottom))
                            .overlay { Capsule().fill(color(colors.onAccent)).frame(width: 26 * unit, height: 3 * unit) }
                            .frame(width: 58 * unit, height: 18 * unit)
                            .shadow(color: color(colors.accent).opacity(colors.glow), radius: 6 * unit)
                        RoundedRectangle(cornerRadius: 3 * unit)
                            .fill(LinearGradient(colors: [color(colors.panelTop), color(colors.panelBottom)], startPoint: .top, endPoint: .bottom))
                            .overlay { RoundedRectangle(cornerRadius: 3 * unit).stroke(color(colors.border), lineWidth: 1) }
                            .frame(width: 44 * unit, height: 18 * unit)
                    }
                    // Fortschritt wie unter den Kacheln in „Weiterschauen“.
                    ZStack(alignment: .leading) {
                        Capsule().fill(color(colors.line))
                        Capsule().fill(color(colors.accent)).frame(width: 70 * unit)
                    }
                    .frame(height: 3 * unit)
                }
                .padding(10 * unit)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                .background(color(colors.background))
            }
            .frame(width: Self.width, height: Self.height)
            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
            .overlay {
                RoundedRectangle(cornerRadius: 8, style: .continuous).stroke(color(colors.line), lineWidth: 1)
            }

            VStack(alignment: .leading, spacing: Signal.pt(2)) {
                Text(theme.label)
                    .font(.signalMono(15, .bold))
                Text(theme.detail)
                    .font(.signalMono(12))
                    .foregroundStyle(Signal.Palette.textMuted)
            }
            .lineLimit(1)
            .frame(width: Self.width, alignment: .leading)
        }
    }

    private func badge(_ hex: UInt32) -> some View {
        RoundedRectangle(cornerRadius: 1.5)
            .stroke(color(hex).opacity(0.8), lineWidth: 1)
            .frame(width: 18 * Self.width / 228, height: 8 * Self.width / 228)
    }
}

/// Gewählt: Rahmen und Haken in Signalfarbe. Fokus und Zeiger heben die Kachel an, wie bei den Postern.
private struct SwatchStyle: ButtonStyle {
    let isSelected: Bool

    func makeBody(configuration: Configuration) -> some View {
        Face(isSelected: isSelected, configuration: configuration)
    }

    private struct Face: View {
        let isSelected: Bool
        let configuration: ButtonStyleConfiguration
        @Environment(\.isFocused) private var isFocused
        @State private var isHovered = false

        var body: some View {
            let active = isFocused || isHovered
            let shape = RoundedRectangle(cornerRadius: 12, style: .continuous)
            configuration.label
                .foregroundStyle(isSelected ? Signal.Palette.lime : Signal.Palette.text)
                .padding(Signal.pt(8))
                .background { shape.fill(active ? Signal.Palette.panelActive : Color.clear) }
                .overlay(alignment: .topTrailing) {
                    if isSelected {
                        Image(systemName: "checkmark")
                            .font(.system(size: max(10, Signal.pt(16)), weight: .bold))
                            .foregroundStyle(Signal.Palette.onAccent)
                            .frame(width: max(20, Signal.pt(32)), height: max(20, Signal.pt(32)))
                            .background(Signal.Palette.limeFill, in: Circle())
                            .padding(Signal.pt(16))
                            .transition(.scale.combined(with: .opacity))
                    }
                }
                .overlay {
                    shape.strokeBorder(isSelected ? Signal.Palette.lime : Color.clear, lineWidth: 2)
                }
                .contentShape(shape)
                .signalFocusRing(active, radius: 12, inset: 4)
                .scaleEffect(configuration.isPressed ? Signal.Motion.pressScale : (active ? 1.04 : 1))
                .animation(Signal.Motion.press, value: configuration.isPressed)
                .animation(Signal.Motion.focus, value: active)
                .animation(Signal.Motion.select, value: isSelected)
                .trackHover($isHovered)
        }
    }
}
#endif
