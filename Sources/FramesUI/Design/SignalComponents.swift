#if canImport(SwiftUI)
import SwiftUI

// MARK: Logo

/// Das Zeichen „Einzelbilder“: drei versetzte Rahmen, der vorderste in Signalfarbe.
public struct FramesLogo: View {
    public init() {}

    public var body: some View {
        Canvas { context, size in
            let unit = min(size.width / 130, size.height / 120)
            func frame(_ x: CGFloat, _ y: CGFloat) -> Path {
                Path(CGRect(x: x * unit, y: y * unit, width: 78 * unit, height: 58 * unit))
            }
            context.stroke(frame(6, 6), with: .color(Signal.Palette.border), lineWidth: 9 * unit)
            context.fill(frame(26, 30), with: .color(Signal.Palette.background))
            context.stroke(frame(26, 30), with: .color(Signal.Palette.textMuted), lineWidth: 9 * unit)
            context.fill(frame(46, 54), with: .color(Signal.Palette.lime))
        }
        .aspectRatio(130.0 / 120.0, contentMode: .fit)
        .accessibilityHidden(true)
    }
}

/// Zeichen und Wortmarke „frames“.
public struct FramesWordmark: View {
    private let size: CGFloat

    public init(size: CGFloat = 32) {
        self.size = size
    }

    public var body: some View {
        HStack(spacing: Signal.pt(size * 0.32)) {
            FramesLogo().frame(height: Signal.text(size) * 1.06)
            Text("frames")
                .font(.signal(size, .bold))
                .tracking(-0.03 * Signal.text(size))
                .foregroundStyle(Signal.Palette.text)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Frames")
    }
}

// MARK: Flächen

private struct SignalPanel: ViewModifier {
    var active: Bool
    var radius: CGFloat

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        content
            .background {
                if active {
                    shape.fill(Signal.Palette.panelActive)
                } else {
                    shape.fill(Signal.Palette.panel)
                }
            }
            // Lichtkante oben, wie in der Farbvariante „Limette plus Farbcodes“.
            .overlay(alignment: .top) {
                shape.stroke(Color.white.opacity(0.1), lineWidth: 1)
                    .mask(alignment: .top) { Rectangle().frame(height: radius + 1) }
            }
            .overlay { shape.stroke(Signal.Palette.line, lineWidth: 1) }
    }
}

extension View {
    /// Fläche mit Verlauf, Rahmen und Lichtkante.
    public func signalPanel(active: Bool = false, radius: CGFloat = 8) -> some View {
        modifier(SignalPanel(active: active, radius: radius))
    }

    /// Fokusrahmen in Limette mit Lichtschein.
    /// Der Lichtschein wird nur für die fokussierte Kachel gezeichnet. Ein Schatten an jeder Kachel kostet
    /// beim Scrollen durch lange Reihen je einen eigenen Zeichendurchgang, auch wenn er unsichtbar ist.
    public func signalFocusRing(_ focused: Bool, radius: CGFloat = 8, inset: CGFloat = 6) -> some View {
        self
            .background {
                if focused {
                    RoundedRectangle(cornerRadius: radius + inset, style: .continuous)
                        .fill(Signal.Palette.lime.opacity(0.45 * Signal.Palette.glow))
                        .padding(-inset)
                        .blur(radius: 18)
                        .transition(.opacity)
                }
            }
            .overlay {
                RoundedRectangle(cornerRadius: radius + inset, style: .continuous)
                    .stroke(Signal.Palette.lime, lineWidth: 3)
                    .padding(-inset)
                    .opacity(focused ? 1 : 0)
            }
    }
}

// MARK: Text

/// Kleine Zeile in Mono-Versalien über Titeln, etwa „EINSTELLUNGEN // WIEDERGABE“.
public struct SignalEyebrow: View {
    private let text: String
    private let color: Color

    public init(_ text: String, color: Color = Signal.Palette.lime) {
        self.text = text
        self.color = color
    }

    public var body: some View {
        Text(text.uppercased())
            .font(.signalMono(17, .medium))
            .tracking(1)
            .foregroundStyle(color)
    }
}

/// Überschrift eines Abschnitts innerhalb einer Seite, etwa „Einstellungen // Konto“.
/// Hält überall denselben Abstand zum Abschnitt davor und zur ersten Zeile.
public struct SignalSectionHeader: View {
    private let text: String

    public init(_ text: String) {
        self.text = text
    }

    public var body: some View {
        SignalEyebrow(text)
            .padding(.top, Signal.pt(40))
            .padding(.bottom, Signal.pt(8))
    }
}

public struct SignalPageHeader: View {
    private let eyebrow: String
    private let title: String

    public init(eyebrow: String, title: String) {
        self.eyebrow = eyebrow
        self.title = title
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: Signal.pt(10)) {
            SignalEyebrow(eyebrow)
            Text(title)
                .font(.signal(84, .bold))
                .tracking(-0.05 * Signal.text(84))
                .foregroundStyle(Signal.Palette.text)
                .lineLimit(1)
                .minimumScaleFactor(0.5)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

extension View {
    /// Schriftfarbe eines Eingabefelds. tvOS malt das gewählte Feld weiß, helle Schrift wäre darauf unsichtbar.
    func signalFieldText() -> some View {
        modifier(SignalFieldText())
    }
}

private struct SignalFieldText: ViewModifier {
    #if os(tvOS)
    @FocusState private var focused: Bool

    func body(content: Content) -> some View {
        content
            .focused($focused)
            .foregroundStyle(focused ? Color.black : Signal.Palette.text)
    }
    #else
    func body(content: Content) -> some View {
        content.foregroundStyle(Signal.Palette.text)
    }
    #endif
}

// MARK: Badges

/// Technik-Badge. Die Farbe sagt, worum es geht: Limette Auflösung, Violett Bild, Türkis Ton.
public struct SignalBadge: View {
    public enum Kind {
        case resolution, picture, audio, neutral

        var color: Color {
            switch self {
            case .resolution: return Signal.Palette.lime
            case .picture: return Signal.Palette.violet
            case .audio: return Signal.Palette.cyan
            case .neutral: return Signal.Palette.text
            }
        }
    }

    private let text: String
    private let kind: Kind

    public init(_ text: String, kind: Kind = .neutral) {
        self.text = text
        self.kind = kind
    }

    public var body: some View {
        Text(text.uppercased())
            .font(.signalMono(15, .medium))
            .foregroundStyle(kind.color)
            .lineLimit(1)
            .fixedSize()
            .padding(.horizontal, Signal.pt(9))
            .padding(.vertical, Signal.pt(4))
            .overlay {
                RoundedRectangle(cornerRadius: 3)
                    .stroke(kind == .neutral ? Signal.Palette.border : kind.color.opacity(0.6), lineWidth: 1)
            }
    }
}

// MARK: Tasten

/// Das gemeinsame Gesicht aller Tasten: normale Tasten, Segmente, Chips und Countdown-Tasten.
/// Höhe, Rundung, Rahmen, Fokus und Bewegung kommen von hier, damit sie überall gleich sind.
struct SignalControlFace: View {
    enum Size {
        /// Tasten und Segmente.
        case regular
        /// Chips für Sortierung und Filter.
        case compact
    }

    let configuration: ButtonStyleConfiguration
    var size: Size = .regular
    /// In Signalfarbe gefüllt: die Haupttaste oder das gewählte Segment.
    var isFilled: Bool = false
    /// Füllt die Taste von links nach rechts, etwa beim Countdown. `nil` heißt ohne Countdown.
    var progress: Double?
    var minWidth: CGFloat?
    /// Steht direkt über einem Film: dunkler Grund, damit die Schrift auch auf hellen Bildern lesbar bleibt.
    var onPicture = false
    /// Gewählte Segmente teilen sich eine Füllung, die beim Wechsel hinübergleitet.
    var selection: Namespace.ID?

    @Environment(\.isFocused) private var isFocused
    @Environment(\.isEnabled) private var isEnabled
    @State private var isHovered = false

    private var look: SignalButtonLook { SignalAppearance.shared.buttonLook }

    private var radius: CGFloat {
        // Größer als die halbe Höhe ergibt runde Enden, SwiftUI kappt den Radius dort.
        if look == .kapsel { return 100 }
        return size == .regular ? Signal.Control.radius : Signal.Control.compactRadius
    }

    private var borderColor: Color {
        look == .kapsel ? Signal.Palette.text.opacity(0.14) : Signal.Palette.border
    }

    var body: some View {
        let active = isFocused || isHovered
        // Eine Taste mit Rahmen leuchtet beim Drücken kurz in Signalfarbe auf.
        let lit = isFilled || progress != nil || configuration.isPressed
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        configuration.label
            .font(.signalMono(size == .regular ? 18 : 16, isFilled || progress != nil ? .bold : .medium))
            .foregroundStyle(lit ? Signal.Palette.onAccent : Signal.Palette.text)
            .modifier(CompactLabel(isCompact: size == .compact))
            .padding(.horizontal, size == .regular ? Signal.Control.paddingH : Signal.Control.compactPaddingH)
            .frame(minWidth: minWidth, minHeight: size == .regular ? Signal.Control.height : Signal.Control.compactHeight)
            .background { fill(shape, lit: lit, active: active) }
            .overlay { shape.strokeBorder(lit ? Color.clear : borderColor, lineWidth: 1) }
            // Die Kapsel trägt oben eine feine Lichtkante und leuchtet gefüllt nach unten aus.
            .overlay {
                if look == .kapsel, lit {
                    shape.strokeBorder(
                        LinearGradient(colors: [Color.white.opacity(0.45), .clear], startPoint: .top, endPoint: .center),
                        lineWidth: 1
                    )
                }
            }
            .shadow(color: Signal.Palette.lime.opacity(look == .kapsel && lit ? 0.35 * Signal.Palette.glow : 0), radius: 14, y: 4)
            .contentShape(shape)
            .signalFocusRing(active, radius: radius, inset: 4)
            .scaleEffect(scale(active: active))
            .opacity(isEnabled ? 1 : 0.4)
            .animation(Signal.Motion.press, value: configuration.isPressed)
            .animation(Signal.Motion.focus, value: active)
            .animation(Signal.Motion.select, value: isFilled)
            .trackHover($isHovered)
    }

    private func scale(active: Bool) -> CGFloat {
        // Die Kapsel hebt sich beim Fokus zusätzlich etwas an.
        let base: CGFloat = look == .kapsel && active ? 1.04 : 1
        return configuration.isPressed ? base * Signal.Motion.pressScale : base
    }

    @ViewBuilder
    private func fill(_ shape: RoundedRectangle, lit: Bool, active: Bool) -> some View {
        if let progress {
            GeometryReader { proxy in
                ZStack(alignment: .leading) {
                    shape.fill(Signal.Palette.lime.opacity(0.55))
                    Rectangle()
                        .fill(Signal.Palette.limeFill)
                        .frame(width: proxy.size.width * min(1, max(0, progress)))
                }
                .clipShape(shape)
            }
        } else if isFilled, let selection {
            shape.fill(Signal.Palette.limeFill)
                .matchedGeometryEffect(id: "auswahl", in: selection)
        } else if lit {
            shape.fill(Signal.Palette.limeFill)
        } else if look == .kapsel, !onPicture {
            shape.fill(Signal.Palette.text.opacity(active ? 0.16 : 0.07))
        } else if onPicture, !active {
            shape.fill(Color.black.opacity(0.6))
        } else {
            shape.fill(active ? Signal.Palette.panelActive : Color.clear)
        }
    }

    /// Chips stehen immer in einer Zeile und so breit wie ihr Text.
    private struct CompactLabel: ViewModifier {
        let isCompact: Bool

        @ViewBuilder
        func body(content: Content) -> some View {
            if isCompact {
                content.lineLimit(1).fixedSize()
            } else {
                content
            }
        }
    }
}

/// Taste im Signal-Stil. `primary` ist die gefüllte Limetten-Taste, `secondary` die mit Rahmen.
public struct SignalButtonStyle: ButtonStyle {
    public enum Kind {
        case primary, secondary
    }

    private let kind: Kind
    private let onPicture: Bool

    /// - Parameter onPicture: Die Taste steht direkt über einem Film und bekommt einen dunklen Grund.
    public init(_ kind: Kind = .secondary, onPicture: Bool = false) {
        self.kind = kind
        self.onPicture = onPicture
    }

    public func makeBody(configuration: Configuration) -> some View {
        SignalControlFace(configuration: configuration, isFilled: kind == .primary, onPicture: onPicture)
    }
}

/// Primärtaste, die sich während eines Countdowns von links nach rechts füllt.
public struct CountdownButtonStyle: ButtonStyle {
    private let progress: Double

    public init(progress: Double) {
        self.progress = progress
    }

    public func makeBody(configuration: Configuration) -> some View {
        SignalControlFace(configuration: configuration, progress: progress)
    }
}

/// Für Kacheln und Listenzeilen: Fokus zeigt Rahmen und Lichtschein, Kacheln wachsen zusätzlich.
/// Beim Drücken geben sie kurz nach und federn zurück.
public struct SignalCardButtonStyle: ButtonStyle {
    private let radius: CGFloat
    private let grows: Bool

    public init(radius: CGFloat = 6, grows: Bool = true) {
        self.radius = radius
        self.grows = grows
    }

    public func makeBody(configuration: Configuration) -> some View {
        Card(radius: radius, grows: grows, configuration: configuration)
    }

    private struct Card: View {
        let radius: CGFloat
        let grows: Bool
        let configuration: Configuration
        @Environment(\.isFocused) private var isFocused
        @Environment(\.cardWarmUp) private var warmUp
        @Environment(\.cardPress) private var press
        @State private var isHovered = false

        var body: some View {
            let active = isFocused || isHovered
            configuration.label
                .signalFocusRing(active, radius: radius)
                .scaleEffect(scale(active: active))
                .brightness(configuration.isPressed ? -0.06 : 0)
                .animation(Signal.Motion.press, value: configuration.isPressed)
                .animation(Signal.Motion.focus, value: active)
                .trackHover($isHovered)
                // Was hinter der Kachel liegt, lädt schon, bevor sie gewählt wird: beim Drücken sofort,
                // bei Fokus erst, wenn er kurz liegen bleibt, damit schnelles Durchwischen nichts anstößt.
                .onChange(of: configuration.isPressed) { _, pressed in
                    if pressed {
                        warmUp?()
                        press?()
                    }
                }
                .task(id: active) {
                    guard active, let warmUp else { return }
                    try? await Task.sleep(for: .milliseconds(250))
                    if !Task.isCancelled { warmUp() }
                }
        }

        private func scale(active: Bool) -> CGFloat {
            let base = active && grows ? Signal.Motion.focusScale : 1
            // Zeilen ohne Wachsen geben weniger nach, sonst wirkt es bei breiten Flächen zu stark.
            let press = grows ? Signal.Motion.pressScale : 0.985
            return configuration.isPressed ? base * press : base
        }
    }
}

extension View {
    /// Mauszeiger zählt auf Mac und iPad wie Fokus. Auf dem Fernseher gibt es keinen.
    @ViewBuilder
    func trackHover(_ isHovered: Binding<Bool>) -> some View {
        #if os(tvOS)
        self
        #else
        self.onHover { isHovered.wrappedValue = $0 }
        #endif
    }
}

// MARK: Auswahl

/// Segmentierte Auswahl wie bei den Skip-Intervallen: 5 S | 10 S | 20 S.
/// Die Füllung des gewählten Segments gleitet beim Wechsel zum neuen hinüber.
public struct SignalSegments<Value: Hashable>: View {
    private let options: [(Value, String)]
    @Binding private var selection: Value
    private let wraps: Bool
    @Namespace private var namespace

    /// - Parameter wraps: Bricht in die nächste Zeile um, wenn die Breite nicht reicht.
    public init(_ options: [(Value, String)], selection: Binding<Value>, wraps: Bool = false) {
        self.options = options
        self._selection = selection
        self.wraps = wraps
    }

    public var body: some View {
        let layout = wraps
            ? AnyLayout(SignalFlow(spacing: Signal.pt(8)))
            : AnyLayout(HStackLayout(spacing: Signal.pt(8)))
        layout {
            ForEach(Array(options.enumerated()), id: \.offset) { _, option in
                Button {
                    withAnimation(Signal.Motion.select) { selection = option.0 }
                } label: {
                    Text(option.1)
                }
                .buttonStyle(SegmentStyle(isSelected: option.0 == selection, namespace: namespace))
                .accessibilityAddTraits(option.0 == selection ? .isSelected : [])
            }
        }
    }

    private struct SegmentStyle: ButtonStyle {
        let isSelected: Bool
        let namespace: Namespace.ID

        func makeBody(configuration: Configuration) -> some View {
            SignalControlFace(
                configuration: configuration, isFilled: isSelected, minWidth: Signal.pt(84), selection: namespace
            )
        }
    }
}

/// Kleine An-Aus-Taste für Sortierung und Filter. Gewählt ist sie in Limette gefüllt.
public struct SignalChipStyle: ButtonStyle {
    private let isSelected: Bool

    public init(isSelected: Bool) {
        self.isSelected = isSelected
    }

    public func makeBody(configuration: Configuration) -> some View {
        SignalControlFace(configuration: configuration, size: .compact, isFilled: isSelected)
    }
}

/// Reiht Elemente wie Wörter auf und bricht in die nächste Zeile um, wenn die Breite nicht reicht.
public struct SignalFlow: Layout {
    private let spacing: CGFloat

    public init(spacing: CGFloat = 8) {
        self.spacing = spacing
    }

    public func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = arrange(subviews, width: proposal.width ?? .infinity)
        return CGSize(width: rows.width, height: rows.height)
    }

    public func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let rows = arrange(subviews, width: bounds.width)
        for (index, origin) in rows.origins.enumerated() {
            subviews[index].place(
                at: CGPoint(x: bounds.minX + origin.x, y: bounds.minY + origin.y), anchor: .topLeading, proposal: .unspecified
            )
        }
    }

    private func arrange(_ subviews: Subviews, width: CGFloat) -> (origins: [CGPoint], width: CGFloat, height: CGFloat) {
        var origins = [CGPoint]()
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowHeight: CGFloat = 0
        var widest: CGFloat = 0
        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if x > 0, x + size.width > width {
                x = 0
                y += rowHeight + spacing
                rowHeight = 0
            }
            origins.append(CGPoint(x: x, y: y))
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
            widest = max(widest, x - spacing)
        }
        return (origins, widest, y + rowHeight)
    }
}

// MARK: Zustände

/// Ladeanzeige und Hinweise für leere oder fehlgeschlagene Inhalte.
public struct SignalNotice: View {
    private let title: String
    private let detail: String?
    private let isLoading: Bool

    public init(_ title: String, detail: String? = nil, isLoading: Bool = false) {
        self.title = title
        self.detail = detail
        self.isLoading = isLoading
    }

    public var body: some View {
        VStack(spacing: Signal.pt(14)) {
            if isLoading {
                ProgressView().tint(Signal.Palette.lime)
            }
            Text(title.uppercased())
                .font(.signalMono(17, .bold))
                .tracking(1)
                .foregroundStyle(Signal.Palette.text)
            if let detail {
                Text(detail)
                    .font(.signal(21))
                    .foregroundStyle(Signal.Palette.textSoft)
                    .multilineTextAlignment(.center)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(Signal.pt(48))
    }
}
#endif
