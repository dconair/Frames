#if canImport(SwiftUI)
import SwiftUI
import FramesCore

// SwiftUI kennt selbst einen Typ dieses Namens. In der App ist immer der Bibliothekseintrag gemeint.
public typealias LibraryItem = FramesCore.LibraryItem

struct MetaRoute: Hashable {
    var type: String
    var id: String
    var name: String
    /// Was die Kachel schon über den Titel weiß (Katalog-Eintrag): Bilder, Text, Jahr. Damit steht die
    /// Detailseite ab dem ersten Bild des Übergangs, statt leer hereinzuzoomen und dann aufzufüllen.
    var preview: Meta?
    /// Die Kachel, aus der die Seite herauswächst. Derselbe Titel kann in mehreren Reihen stehen,
    /// deshalb gehört die Reihe mit zur Kennung.
    var source: String?

    init(type: String, id: String, name: String, preview: Meta? = nil, source: String? = nil) {
        self.type = type
        self.id = id
        self.name = name
        self.preview = preview
        self.source = source
    }

    init(_ meta: Meta, source: String? = nil) {
        self.init(type: meta.type, id: meta.id, name: meta.name, preview: meta, source: source)
    }

    init(_ item: LibraryItem, source: String? = nil) {
        self.init(
            type: item.type, id: item.id, name: item.name,
            preview: Meta(id: item.id, type: item.type, name: item.name, poster: item.poster, posterShape: item.posterShape),
            source: source
        )
    }

    // Die Vorschau zählt nicht zur Gleichheit: Es bleibt derselbe Titel, wie viel man auch schon weiß.
    static func == (lhs: MetaRoute, rhs: MetaRoute) -> Bool {
        lhs.type == rhs.type && lhs.id == rhs.id && lhs.source == rhs.source
    }

    func hash(into hasher: inout Hasher) {
        hasher.combine(type)
        hasher.combine(id)
        hasher.combine(source)
    }
}

/// Was abgespielt wird: der Titel und bei Serien die Folge. Reist von der Detailseite bis in den Player,
/// damit der Wiedergabestand dem richtigen Eintrag im Konto zugeordnet wird.
struct PlaybackItem: Hashable {
    var metaId: String
    var type: String
    var name: String
    var poster: String?
    /// Bei Serien die id der Folge, bei Filmen die des Titels.
    var videoId: String
    /// Zweite Zeile, etwa „S03 E01 · Titel der Folge“ oder das Jahr.
    var subtitle: String?
    /// Laufzeit in Minuten, wenn das Addon sie nennt. Daraus schätzt die Quellenliste die Bitrate.
    var runtimeMinutes: Int? = nil
    /// Erscheinungsjahr und Besetzung laut Addon. Damit findet das X-Ray im Player Soundtrack und Fotos.
    var year: Int? = nil
    var cast: [String] = []
    /// Bühnenbild des Titels. Die Quellenliste zeigt es oben, damit der Weg von der Detailseite zusammenhängt.
    var backdrop: URL? = nil
}

struct StreamsRoute: Hashable {
    var item: PlaybackItem
}

struct PlayerRoute: Hashable {
    var url: URL
    var headers: [String: String]
    var item: PlaybackItem
    /// Addon, Gruppe und Auflösung der gewählten Quelle. Daran sucht der Player die Quelle der nächsten Folge aus.
    var origin: StreamOrigin? = nil
}

extension View {
    /// Meldet die Ziele an, die jeder Bereich der App öffnen kann.
    func framesDestinations() -> some View {
        self
            .navigationDestination(for: MetaRoute.self) { DetailView(route: $0).heroZoom(id: $0.source) }
            .navigationDestination(for: StreamsRoute.self) { StreamsView(route: $0) }
            .navigationDestination(for: PlayerRoute.self) { PlayerView(route: $0) }
    }

    /// Gemeinsamer Rahmen der Seiten: dunkler Grund, keine Systemleiste.
    func signalPage() -> some View {
        self
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(Signal.Palette.background.ignoresSafeArea())
            #if os(iOS)
            .toolbarBackground(Signal.Palette.background, for: .navigationBar)
            .navigationBarTitleDisplayMode(.inline)
            #endif
    }
}

/// Abstand der Seiteninhalte zum Rand, wie im Entwurf.
enum PageInsets {
    static var horizontal: CGFloat { max(16, Signal.pt(40)) }
    static var top: CGFloat { Signal.pt(56) }
    /// Luft unter dem letzten Element, damit es nicht am Rand oder unter der Leiste klebt.
    static var bottom: CGFloat { Signal.pt(80) }
}

/// Bild aus dem Netz in kleiner Stufe, etwa Vorschaubilder von Folgen. Siehe `PipelineImage`.
struct FadingImage<Placeholder: View>: View {
    let url: URL?
    @ViewBuilder var placeholder: () -> Placeholder

    var body: some View {
        PipelineImage(urls: url.map { [$0] } ?? [], size: .thumb, placeholder: placeholder)
    }
}
#endif
