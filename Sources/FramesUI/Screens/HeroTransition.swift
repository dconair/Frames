#if canImport(SwiftUI)
import SwiftUI

/// Der gemeinsame Raum für den Übergang von einer Kachel in die Detailseite.
private struct HeroNamespaceKey: EnvironmentKey {
    static let defaultValue: Namespace.ID? = nil
}

extension EnvironmentValues {
    var heroNamespace: Namespace.ID? {
        get { self[HeroNamespaceKey.self] }
        set { self[HeroNamespaceKey.self] = newValue }
    }
}

extension View {
    /// Markiert eine Kachel als Ausgangspunkt: Auf iPhone und iPad wächst die Detailseite aus ihr heraus
    /// und schrumpft beim Zurückgehen wieder in sie hinein.
    func heroSource(id: String) -> some View {
        modifier(HeroSource(id: id))
    }

    /// Die Detailseite, die aus einer Kachel wächst.
    func heroZoom(id: String) -> some View {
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
    let id: String
    @Environment(\.heroNamespace) private var namespace

    func body(content: Content) -> some View {
        #if os(iOS)
        if let namespace {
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
