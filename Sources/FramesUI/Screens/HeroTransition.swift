#if canImport(SwiftUI)
import SwiftUI

/// Der gemeinsame Raum für den Übergang von einer Kachel in die Detailseite.
private struct HeroNamespaceKey: EnvironmentKey {
    static let defaultValue: Namespace.ID? = nil
}

/// Die Reihe oder der Bereich, in dem eine Kachel steht. Derselbe Titel kann in „Weiter ansehen“ und in einem
/// Katalog zugleich stehen; der Zoom soll aus genau der Kachel kommen, die man gewählt hat.
private struct HeroScopeKey: EnvironmentKey {
    static let defaultValue = "seite"
}

/// Was eine Kachel vorab laden kann, sobald sie den Fokus hat oder gedrückt wird.
private struct CardWarmUpKey: EnvironmentKey {
    static let defaultValue: (() -> Void)? = nil
}

extension EnvironmentValues {
    var heroNamespace: Namespace.ID? {
        get { self[HeroNamespaceKey.self] }
        set { self[HeroNamespaceKey.self] = newValue }
    }

    var heroScope: String {
        get { self[HeroScopeKey.self] }
        set { self[HeroScopeKey.self] = newValue }
    }

    var cardWarmUp: (() -> Void)? {
        get { self[CardWarmUpKey.self] }
        set { self[CardWarmUpKey.self] = newValue }
    }
}

/// Kachel, die die Detailseite eines Titels öffnet. Die Seite wächst aus genau dieser Kachel heraus,
/// und ihre Bilder werden schon geladen, während der Fokus auf der Kachel liegt oder der Finger darauf.
struct TitleLink<Label: View>: View {
    let route: MetaRoute
    @ViewBuilder var label: () -> Label
    @Environment(\.heroScope) private var scope
    @Environment(\.heroFlight) private var flight
    @State private var frame = FrameBox()

    var body: some View {
        let source = "\(scope)/\(route.id)"
        var target = route
        target.source = source
        return NavigationLink(value: target) { label() }
            .buttonStyle(SignalCardButtonStyle())
            .heroSource(id: source)
            .environment(\.cardWarmUp, { Self.warmUp(route) })
            #if !os(iOS)
            // Wo die Kachel steht, wird nur mitgeschrieben, nicht gezeichnet. Beim Drücken startet von hier der Flug.
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { frame.rect = $0 }
            .environment(\.cardPress, { launch() })
            #endif
    }

    private func launch() {
        guard let flight else { return }
        let art = route.preview.map(ArtworkChoices.init(meta:))
            ?? ArtworkChoices(id: route.id, logo: nil, background: nil, poster: nil)
        let start = SignalAppearance.shared.homeLayout == .landscape && scope != "bibliothek" ? art.landscapes : art.posters
        flight.launch(id: route.id, rect: frame.rect, start: start, end: art.backgrounds)
    }

    /// Holt Bühnenbild, Logo und Cover der Detailseite in den Speicher.
    static func warmUp(_ route: MetaRoute) {
        let art = route.preview.map(ArtworkChoices.init(meta:))
            ?? ArtworkChoices(id: route.id, logo: nil, background: nil, poster: nil)
        let pipeline = ImagePipeline.shared
        pipeline.prefetch(Array(art.backgrounds.prefix(1)), size: .backdrop)
        pipeline.prefetch(Array(art.logos.prefix(1)), size: .card)
        #if os(iOS)
        pipeline.prefetch(Array(art.backgrounds.prefix(1)), size: .blur)
        #endif
        pipeline.prefetch(Array(art.posters.prefix(1)), size: .poster)
    }
}

extension View {
    /// Markiert eine Kachel als Ausgangspunkt: Auf iPhone und iPad wächst die Detailseite aus ihr heraus
    /// und schrumpft beim Zurückgehen wieder in sie hinein.
    func heroSource(id: String) -> some View {
        modifier(HeroSource(id: id))
    }

    /// Die Detailseite, die aus einer Kachel wächst. Ohne Kachel (etwa von der Bühne) gibt es keinen Zoom.
    func heroZoom(id: String?) -> some View {
        modifier(HeroZoom(id: id))
    }
}

private struct HeroSource: ViewModifier {
    let id: String
    @Environment(\.heroNamespace) private var namespace

    func body(content: Content) -> some View {
        #if os(iOS)
        if let namespace {
            content.matchedTransitionSource(id: id, in: namespace) { source in
                source.clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
            }
        } else {
            content
        }
        #else
        content
        #endif
    }
}

private struct HeroZoom: ViewModifier {
    let id: String?
    @Environment(\.heroNamespace) private var namespace

    func body(content: Content) -> some View {
        #if os(iOS)
        if let namespace, let id {
            content.navigationTransition(.zoom(sourceID: id, in: namespace))
        } else {
            content
        }
        #else
        content
        #endif
    }
}
#endif
