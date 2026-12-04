#if canImport(SwiftUI)
import SwiftUI

/// Flug von der Kachel in die Detailseite auf Apple TV und Mac.
///
/// Dort gibt es den Zoom-Übergang des Systems nicht; die Navigation blendet nur über. Damit die Seite trotzdem
/// aus der gewählten Kachel kommt, hebt sich deren Bild beim Drücken ab, wächst mit einer Feder auf die ganze
/// Fläche und wird dabei zum Bühnenbild der Detailseite. Danach löst es sich auf, und darunter steht die Seite.
@Observable
final class HeroFlight {
    struct Launch: Equatable {
        var id: String
        /// Wo die Kachel steht, in Koordinaten des Fensters.
        var rect: CGRect
        /// Das Bild der Kachel und das Bühnenbild, in das es übergeht.
        var start: [URL]
        var end: [URL]
        var serial: Int
    }

    /// Der laufende Flug. Nur er wird beobachtet; das Mitschreiben der Kachelposition löst nichts aus.
    var active: Launch?
    @ObservationIgnored private var serial = 0

    func launch(id: String, rect: CGRect, start: [URL], end: [URL]) {
        guard rect.width > 1, rect.height > 1 else { return }
        serial += 1
        active = Launch(id: id, rect: rect, start: start, end: end, serial: serial)
    }

    func finish(_ launch: Launch) {
        if active?.serial == launch.serial { active = nil }
    }
}

/// Wo eine Kachel gerade steht. Ein Objekt statt eines Zustands, damit Scrollen die Kachel nicht neu zeichnet.
final class FrameBox {
    var rect: CGRect = .zero
}

/// Die Ebene über allem, auf der der Flug stattfindet.
struct HeroFlightLayer: View {
    let flight: HeroFlight

    var body: some View {
        GeometryReader { proxy in
            if let launch = flight.active {
                FlightCard(launch: launch, bounds: proxy.frame(in: .global)) { flight.finish(launch) }
                    .id(launch.serial)
            }
        }
        .ignoresSafeArea()
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

private struct FlightCard: View {
    let launch: HeroFlight.Launch
    let bounds: CGRect
    let done: () -> Void
    @State private var landed = false
    @State private var gone = false

    var body: some View {
        let from = launch.rect.offsetBy(dx: -bounds.minX, dy: -bounds.minY)
        let to = CGRect(origin: .zero, size: bounds.size)
        let frame = landed ? to : from
        ZStack {
            Signal.Palette.panel
            PipelineImage(urls: launch.start, size: .card, develops: false) { Color.clear }
            // Unterwegs geht das Bild der Kachel in das Bühnenbild über.
            PipelineImage(urls: launch.end, size: .backdrop, develops: false) { Color.clear }
                .opacity(landed ? 1 : 0)
            // Dieselben Verläufe wie auf der Detailseite, damit der Übergang am Ende nicht springt.
            LinearGradient(
                stops: [
                    .init(color: Signal.Palette.background.opacity(0.94), location: 0),
                    .init(color: Signal.Palette.background.opacity(0.7), location: 0.32),
                    .init(color: .clear, location: 0.68),
                ],
                startPoint: .leading, endPoint: .trailing
            )
            .opacity(landed ? 1 : 0)
        }
        .frame(width: frame.width, height: frame.height)
        .clipShape(RoundedRectangle(cornerRadius: landed ? 0 : 8, style: .continuous))
        .shadow(color: .black.opacity(landed ? 0 : 0.5), radius: 30, y: 14)
        .position(x: frame.midX, y: frame.midY)
        .opacity(gone ? 0 : 1)
        .onAppear {
            withAnimation(Signal.Motion.flight) {
                landed = true
            } completion: {
                withAnimation(.easeOut(duration: 0.32)) {
                    gone = true
                } completion: {
                    done()
                }
            }
        }
    }
}

private struct HeroFlightKey: EnvironmentKey {
    static let defaultValue: HeroFlight? = nil
}

/// Was beim Drücken einer Kachel passiert, zusätzlich zum Öffnen.
private struct CardPressKey: EnvironmentKey {
    static let defaultValue: (() -> Void)? = nil
}

extension EnvironmentValues {
    var heroFlight: HeroFlight? {
        get { self[HeroFlightKey.self] }
        set { self[HeroFlightKey.self] = newValue }
    }

    var cardPress: (() -> Void)? {
        get { self[CardPressKey.self] }
        set { self[CardPressKey.self] = newValue }
    }
}
#endif
