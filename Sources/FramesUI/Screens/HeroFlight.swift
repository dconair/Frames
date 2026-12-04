#if canImport(SwiftUI)
import SwiftUI

/// Flug von der Kachel in die Detailseite und wieder zurück, auf Apple TV und Mac.
///
/// Dort gibt es den Zoom-Übergang des Systems nicht; die Navigation blendet nur über. Damit die Seite trotzdem
/// aus der gewählten Kachel kommt, hebt sich deren Bild beim Drücken ab, wächst mit einer Feder auf die ganze
/// Fläche und wird dabei zum Bühnenbild der Detailseite. Danach löst es sich auf, und darunter steht die Seite.
/// Beim Zurückgehen läuft dasselbe rückwärts: Das Bühnenbild zieht sich in die Kachel zusammen, aus der die
/// Seite kam, und wird dabei wieder zu ihrem Bild.
@Observable
final class HeroFlight {
    enum Direction {
        /// Von der Kachel auf die ganze Fläche.
        case out
        /// Von der ganzen Fläche zurück in die Kachel.
        case back
    }

    struct Launch: Equatable {
        var id: String
        var direction: Direction
        /// Wo die Kachel steht, in Koordinaten des Fensters.
        var rect: CGRect
        /// Das Bild der Kachel und das Bühnenbild der Detailseite.
        var tile: [URL]
        var backdrop: [URL]
        var serial: Int
    }

    /// Eine geöffnete Detailseite, die aus einer Kachel kam. Merkt sich die Kachel, damit der Rückweg dort landet,
    /// wo sie jetzt steht, auch wenn die Reihe sich seither verschoben hat.
    private struct Trail {
        var id: String
        var box: FrameBox
        var tile: [URL]
        var backdrop: [URL]
        var pressed: Date
        /// Die Tiefe im Navigationsverlauf, auf der die Detailseite liegt. Fehlt, bis die Seite wirklich geöffnet ist.
        var depth: Int?
    }

    /// Der laufende Flug. Nur er wird beobachtet; das Mitschreiben der Kachelposition löst nichts aus.
    var active: Launch?
    @ObservationIgnored private var serial = 0
    @ObservationIgnored private var trails: [Trail] = []

    func launch(id: String, box: FrameBox, tile: [URL], backdrop: [URL]) {
        let rect = box.rect
        guard rect.width > 1, rect.height > 1 else { return }
        // Eine Kachel, die gedrückt, aber nicht geöffnet wurde, zählt nicht mehr.
        trails.removeAll { $0.depth == nil }
        trails.append(Trail(id: id, box: box, tile: tile, backdrop: backdrop, pressed: .now))
        start(Launch(id: id, direction: .out, rect: rect, tile: tile, backdrop: backdrop, serial: 0))
    }

    /// Der Navigationsverlauf hat sich geändert. Eine neue Seite übernimmt die zuletzt gedrückte Kachel;
    /// geht es genau eine Seite zurück, fliegt deren Bühnenbild in ihre Kachel.
    func pathChanged(from old: Int, to new: Int) {
        if new > old {
            if let index = trails.lastIndex(where: { $0.depth == nil }),
               Date.now.timeIntervalSince(trails[index].pressed) < 2 {
                trails[index].depth = new
            }
            trails.removeAll { $0.depth == nil }
            return
        }
        let leaving = trails.first { $0.depth == old }
        trails.removeAll { ($0.depth ?? .max) > new }
        guard old - new == 1, let trail = leaving else { return }
        let rect = trail.box.rect
        guard rect.width > 1, rect.height > 1 else { return }
        start(Launch(id: trail.id, direction: .back, rect: rect, tile: trail.tile, backdrop: trail.backdrop, serial: 0))
    }

    /// Ein Wechsel des Bereichs leert den Verlauf; dabei soll nichts zurückfliegen.
    func forget() {
        trails.removeAll()
    }

    func finish(_ launch: Launch) {
        if active?.serial == launch.serial { active = nil }
    }

    private func start(_ launch: Launch) {
        serial += 1
        var launch = launch
        launch.serial = serial
        active = launch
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
    /// Wie weit der Flug ist: false steht am Anfang, true am Ziel.
    @State private var arrived = false
    @State private var shown: Bool
    @State private var gone = false

    init(launch: HeroFlight.Launch, bounds: CGRect, done: @escaping () -> Void) {
        self.launch = launch
        self.bounds = bounds
        self.done = done
        // Hinaus startet die Karte sichtbar auf der Kachel. Zurück blendet sie über der Detailseite kurz auf,
        // damit Schrift und Tasten der Seite nicht mit einem Schlag verschwinden.
        _shown = State(initialValue: launch.direction == .out)
    }

    var body: some View {
        let tile = launch.rect.offsetBy(dx: -bounds.minX, dy: -bounds.minY)
        let full = CGRect(origin: .zero, size: bounds.size)
        let outbound = launch.direction == .out
        // Ob die Karte gerade die ganze Fläche füllt. Hinaus am Ziel, zurück am Anfang.
        let wide = outbound == arrived
        let frame = wide ? full : tile
        ZStack {
            Signal.Palette.panel
            PipelineImage(urls: launch.tile, size: .card, develops: false) { Color.clear }
            // Unterwegs geht das Bild der Kachel in das Bühnenbild über, oder zurück.
            PipelineImage(urls: launch.backdrop, size: .backdrop, develops: false) { Color.clear }
                .opacity(wide ? 1 : 0)
            // Dieselben Verläufe wie auf der Detailseite, damit Anfang und Ende nicht springen.
            LinearGradient(
                stops: [
                    .init(color: Signal.Palette.background.opacity(0.94), location: 0),
                    .init(color: Signal.Palette.background.opacity(0.7), location: 0.32),
                    .init(color: .clear, location: 0.68),
                ],
                startPoint: .leading, endPoint: .trailing
            )
            .opacity(wide ? 1 : 0)
        }
        .frame(width: frame.width, height: frame.height)
        .clipShape(RoundedRectangle(cornerRadius: wide ? 0 : 8, style: .continuous))
        .shadow(color: .black.opacity(wide ? 0 : 0.5), radius: 30, y: 14)
        .position(x: frame.midX, y: frame.midY)
        .opacity(shown && !gone ? 1 : 0)
        .onAppear(perform: fly)
    }

    private func fly() {
        let motion = launch.direction == .out ? Signal.Motion.flight : Signal.Motion.flightBack
        if launch.direction == .back {
            withAnimation(.easeOut(duration: 0.14)) { shown = true }
        }
        withAnimation(motion) {
            arrived = true
        } completion: {
            // Am Ziel löst sich die Karte auf. Zurück schneller, denn darunter steht schon dieselbe Kachel.
            let fade = launch.direction == .out ? 0.32 : 0.2
            withAnimation(.easeOut(duration: fade)) {
                gone = true
            } completion: {
                done()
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
