#if canImport(SwiftUI)
import SwiftUI
import FramesCore

/// Bilder eines Titels als Listen: die erste Adresse, die lädt, gewinnt. So fällt ein fehlendes Logo vom Server
/// auf das von Metahub zurück, ohne dass eine leere Fläche stehen bleibt.
struct ArtworkChoices: Hashable, Sendable {
    var logos: [URL] = []
    var backgrounds: [URL] = []
    var landscapes: [URL] = []
    var posters: [URL] = []

    /// Was ohne Anfrage bekannt ist: Angaben des Addons, dahinter Metahub.
    init(meta: Meta) {
        self.init(id: meta.id, logo: meta.logo, background: meta.background, poster: meta.poster)
    }

    init(item: LibraryItem) {
        self.init(id: item.id, logo: nil, background: nil, poster: item.poster)
    }

    init(id: String, logo: URL?, background: URL?, poster: URL?) {
        let metahub = Artwork.basic(id: id, logo: nil, background: nil, poster: nil)
        logos = Self.unique([logo, metahub.logo])
        backgrounds = Self.unique([background, metahub.background])
        landscapes = Self.unique([background, metahub.landscape, metahub.background])
        posters = Self.unique([poster, metahub.poster])
    }

    init() {}

    /// Bessere Bilder (TMDB, Jellyfin) kommen nach vorn, die bisherigen bleiben als Rückfall dahinter.
    func preferring(_ artwork: Artwork) -> ArtworkChoices {
        var copy = self
        copy.logos = Self.unique([artwork.logo] + logos)
        copy.backgrounds = Self.unique([artwork.background] + backgrounds)
        copy.landscapes = Self.unique([artwork.landscape] + landscapes)
        copy.posters = Self.unique([artwork.poster] + posters)
        return copy
    }

    static func unique(_ urls: [URL?]) -> [URL] {
        var seen = Set<URL>()
        return urls.compactMap { $0 }.filter { seen.insert($0).inserted }
    }
}

/// Wie lange eine Adresse laden darf, bevor die nächste drankommt. Ein Heimserver, der von unterwegs nicht
/// erreichbar ist, antwortet oft gar nicht statt mit einem Fehler; ohne Frist bliebe die Fläche dann leer.
let artworkPatience: Duration = .seconds(6)

/// Lädt die erste Adresse der Liste, die ein Bild liefert. Liegt das Bild schon im Speicher, steht es sofort da,
/// sonst wird es beim Erscheinen scharf (siehe `PipelineImage`).
struct ChainedImage<Placeholder: View>: View {
    let urls: [URL]
    var contentMode: ContentMode = .fill
    var size: ImagePipeline.Size = .poster
    var develops = true
    @ViewBuilder var placeholder: () -> Placeholder

    var body: some View {
        PipelineImage(urls: urls, size: size, contentMode: contentMode, develops: develops, placeholder: placeholder)
    }
}

/// Logo eines Titels statt des Namens in Schrift, wie bei Apple TV und Jellyfin. Gibt es keins,
/// steht der Name in der Titelschrift. Während das Logo lädt, bleibt die Fläche leer, damit nichts springt.
struct TitleLogo: View {
    let title: String
    let urls: [URL]
    var maxWidth: CGFloat
    var maxHeight: CGFloat
    var alignment: Alignment = .leading
    var fontSize: CGFloat = 96
    @State private var gaveUp = false

    var body: some View {
        Group {
            if gaveUp || urls.isEmpty {
                fallback
            } else {
                PipelineImage(urls: urls, size: .card, contentMode: .fit, onFailure: { withAnimation(Signal.Motion.appear) { gaveUp = true } }) {
                    Color.clear
                }
                .shadow(color: .black.opacity(0.55), radius: 18, y: 6)
                .frame(maxWidth: maxWidth, maxHeight: maxHeight, alignment: alignment)
                .frame(height: maxHeight, alignment: alignment.vertical == .top ? .top : .bottom)
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(title)
        .onChange(of: urls) { _, _ in gaveUp = false }
    }

    private var fallback: some View {
        Text(title)
            .font(.signal(fontSize, .bold))
            .tracking(-0.045 * Signal.text(fontSize))
            .foregroundStyle(Signal.Palette.text)
            .multilineTextAlignment(alignment.horizontal == .center ? .center : .leading)
            .lineLimit(2)
            .minimumScaleFactor(0.5)
            .shadow(color: .black.opacity(0.5), radius: 14, y: 4)
            .frame(maxWidth: maxWidth, alignment: alignment)
            .transition(.opacity)
    }
}

/// Bühne hinter Detailseite und Home-Bühne: das Bild füllt die Fläche, fährt langsam heran
/// und läuft über Verläufe in den Grund aus. Bei `fitsWidth` wird es nie beschnitten, sondern in voller
/// Breite gezeigt; darunter setzt eine verschwommene Kopie das Bild fort, damit keine harte Kante entsteht.
struct BackdropStage: View {
    let urls: [URL]
    var fitsWidth = false
    var drifts = true
    /// Fährt beim Öffnen ein Stück zurück. Bleibt aus, wenn die Kachel schon als Bild hereingeflogen ist.
    var settles = true
    @State private var zoomed = false
    @State private var settled = false

    var body: some View {
        GeometryReader { proxy in
            ZStack(alignment: .top) {
                Signal.Palette.background
                if fitsWidth {
                    // Unscharfe Kopie füllt die Höhe, das scharfe Bild liegt in voller Breite oben.
                    // Die Kopie kommt in kleiner Stufe: Die Unschärfe verdeckt das, und sie kostet kaum etwas.
                    ChainedImage(urls: urls, size: .blur, develops: false) { Color.clear }
                        .frame(width: proxy.size.width, height: proxy.size.height)
                        .blur(radius: 40)
                        .opacity(0.55)
                        .clipped()
                    ChainedImage(urls: urls, contentMode: .fit, size: .backdrop, develops: false) { Color.clear }
                        .frame(width: proxy.size.width, height: proxy.size.width * 9 / 16)
                        .scaleEffect(zoomed ? 1.05 : 1, anchor: .center)
                        .mask {
                            LinearGradient(
                                stops: [.init(color: .black, location: 0), .init(color: .black, location: 0.7), .init(color: .clear, location: 1)],
                                startPoint: .top, endPoint: .bottom
                            )
                        }
                } else {
                    ChainedImage(urls: urls, size: .backdrop, develops: false) { Color.clear }
                        .frame(width: proxy.size.width, height: proxy.size.height)
                        .scaleEffect(zoomed ? 1.06 : 1, anchor: .topTrailing)
                        .clipped()
                }
            }
            .frame(width: proxy.size.width, height: proxy.size.height)
            // Beim Öffnen fährt die Kamera ein Stück zurück: Das Bild kommt etwas zu nah herein und setzt sich.
            .scaleEffect(settled ? 1 : 1.08)
            .clipped()
        }
        .ignoresSafeArea()
        .allowsHitTesting(false)
        .onAppear {
            if settles {
                withAnimation(Signal.Motion.hero) { settled = true }
            } else {
                settled = true
            }
            guard drifts else { return }
            withAnimation(Signal.Motion.drift.delay(1)) { zoomed = true }
        }
    }
}
#endif
