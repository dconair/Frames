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

/// Lädt die erste Adresse der Liste, die ein Bild liefert, und blendet es weich ein.
struct ChainedImage<Placeholder: View>: View {
    let urls: [URL]
    var contentMode: ContentMode = .fill
    @ViewBuilder var placeholder: () -> Placeholder
    @State private var index = 0

    var body: some View {
        let current = index < urls.count ? urls[index] : nil
        AsyncImage(url: current, transaction: Transaction(animation: Signal.Motion.appear)) { phase in
            switch phase {
            case .success(let image):
                image.resizable().aspectRatio(contentMode: contentMode)
                    .transition(.opacity)
            case .failure:
                placeholder()
                    .task(id: current) {
                        if index < urls.count { index += 1 }
                    }
            default:
                placeholder()
                    .task(id: current) {
                        try? await Task.sleep(for: artworkPatience)
                        guard !Task.isCancelled, let current, index < urls.count, urls[index] == current else { return }
                        index += 1
                    }
            }
        }
        .onChange(of: urls) { _, _ in index = 0 }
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
    /// Das Bild hinter dem Logo und der Bereich darin, in dem das Logo steht (Anteile 0…1). Daran misst „Auto“.
    var backdrop: URL? = nil
    var region: CGRect = CGRect(x: 0.2, y: 0.3, width: 0.5, height: 0.25)
    @Environment(AppModel.self) private var model
    @State private var index = 0
    @State private var gaveUp = false
    @State private var measured: LogoTreatment?
    /// Das Logo ohne durchsichtigen Rand, sobald es geladen ist. So sitzt es wirklich mittig.
    @State private var trimmed: (url: URL, image: CGImage)?

    /// Was für dieses Logo gilt: die feste Variante aus den Einstellungen oder das Ergebnis der Messung.
    private var treatment: LogoTreatment {
        let settings = model.settings
        guard settings.logoStyle == .automatic else {
            return LogoTreatment.preset(settings.logoStyle, strength: settings.logoStrength)
        }
        return measured ?? LogoTreatment()
    }

    private var measureKey: String {
        let settings = model.settings
        let logo = (gaveUp || urls.isEmpty) ? "text" : urls[min(index, urls.count - 1)].absoluteString
        return "\(logo)|\(backdrop?.absoluteString ?? "-")|\(settings.logoStyle.rawValue)|\(settings.logoStrength.rawValue)|\(settings.logoTintDark)"
    }

    var body: some View {
        Group {
            if gaveUp || urls.isEmpty {
                fallback
            } else {
                let url = urls[min(index, urls.count - 1)]
                Group {
                    if let trimmed, trimmed.url == url {
                        logoImage(Image(decorative: trimmed.image, scale: 1))
                            .transition(.opacity.combined(with: .scale(scale: 0.94, anchor: alignment.unitPoint)))
                    } else {
                        loading(url)
                    }
                }
                .frame(maxWidth: maxWidth, maxHeight: maxHeight, alignment: alignment)
                .frame(height: maxHeight, alignment: alignment.vertical == .top ? .top : .bottom)
                .task(id: url) {
                    if let image = await LogoAnalyzer.shared.trimmedLogo(url), !Task.isCancelled {
                        withAnimation(Signal.Motion.appear) { trimmed = (url, image) }
                    }
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(title)
        .accessibilityIdentifier("title-logo")
        .accessibilityValue(treatmentDescription)
        .animation(Signal.Motion.appear, value: treatment)
        .onChange(of: urls) { _, _ in
            index = 0
            gaveUp = false
        }
        .task(id: measureKey) { await measure() }
    }

    private func logoImage(_ image: Image) -> some View {
        (treatment.tint ? image.renderingMode(.template) : image.renderingMode(.original))
            .resizable().aspectRatio(contentMode: .fit)
            .foregroundStyle(Color(white: 0.95))
            .modifier(LogoLook(treatment: treatment))
    }

    /// Bis das zugeschnittene Logo da ist: das Bild wie geliefert. Schlägt es fehl, kommt die nächste Adresse dran.
    private func loading(_ url: URL) -> some View {
        AsyncImage(url: url, transaction: Transaction(animation: Signal.Motion.appear)) { phase in
            switch phase {
            case .success(let image):
                logoImage(image)
                    .transition(.opacity.combined(with: .scale(scale: 0.94, anchor: alignment.unitPoint)))
            case .failure:
                Color.clear.task(id: url) {
                    if index + 1 < urls.count { index += 1 } else { gaveUp = true }
                }
            default:
                Color.clear.task(id: url) {
                    try? await Task.sleep(for: artworkPatience)
                    guard !Task.isCancelled, urls.indices.contains(index), urls[index] == url else { return }
                    if index + 1 < urls.count { index += 1 } else { gaveUp = true }
                }
            }
        }
    }

    /// Für die Simulator-Tests: welche Hilfe gerade gilt.
    private var treatmentDescription: String {
        let t = treatment
        return "stil=\(model.settings.logoStyle.rawValue) richtung=\(t.darkAid ? "dunkel" : "hell") schleier=\(Int(t.scrim * 100)) "
            + "kontur=\(Int(t.outline * 100)) platte=\(Int(t.plate * 100)) einfaerben=\(t.tint)"
    }

    /// Nur bei „Auto“: Logo und Grund messen. Der Titel in Schrift zählt als helles Logo.
    private func measure() async {
        let settings = model.settings
        guard settings.logoStyle == .automatic else { return }
        let logoY: Double?
        if gaveUp || urls.isEmpty {
            logoY = 0.82
        } else {
            logoY = await LogoAnalyzer.shared.logoLuminance(urls[min(index, urls.count - 1)])
        }
        guard let logoY, !Task.isCancelled else { return }
        let measurement = await LogoAnalyzer.shared.measure(logoLuminance: logoY, backdrop: backdrop, region: region)
        guard !Task.isCancelled else { return }
        measured = measurement.automatic(strength: settings.logoStrength, tintDark: settings.logoTintDark)
    }

    private var fallback: some View {
        Text(title)
            .font(.signal(fontSize, .bold))
            .tracking(-0.045 * Signal.text(fontSize))
            .foregroundStyle(Signal.Palette.text)
            .multilineTextAlignment(alignment.horizontal == .center ? .center : .leading)
            .lineLimit(2)
            .minimumScaleFactor(0.5)
            .modifier(LogoLook(treatment: treatment))
            .frame(maxWidth: maxWidth, alignment: alignment)
            .transition(.opacity)
    }
}

private extension Alignment {
    var unitPoint: UnitPoint {
        if horizontal == .center { return .bottom }
        if horizontal == .trailing { return .bottomTrailing }
        return .bottomLeading
    }
}

/// Bühne hinter Detailseite und Home-Bühne: das Bild füllt die Fläche, fährt langsam heran
/// und läuft über Verläufe in den Grund aus. Bei `fitsWidth` wird es nie beschnitten, sondern in voller
/// Breite gezeigt; darunter setzt eine verschwommene Kopie das Bild fort, damit keine harte Kante entsteht.
struct BackdropStage: View {
    let urls: [URL]
    var fitsWidth = false
    var drifts = true
    @State private var zoomed = false
    @State private var appeared = false

    var body: some View {
        GeometryReader { proxy in
            ZStack(alignment: .top) {
                Signal.Palette.background
                if fitsWidth {
                    // Unscharfe Kopie füllt die Höhe, das scharfe Bild liegt in voller Breite oben.
                    ChainedImage(urls: urls) { Color.clear }
                        .frame(width: proxy.size.width, height: proxy.size.height)
                        .blur(radius: 40)
                        .opacity(0.55)
                        .clipped()
                    ChainedImage(urls: urls, contentMode: .fit) { Color.clear }
                        .frame(width: proxy.size.width, height: proxy.size.width * 9 / 16)
                        .scaleEffect(zoomed ? 1.05 : 1, anchor: .center)
                        .mask {
                            LinearGradient(
                                stops: [.init(color: .black, location: 0), .init(color: .black, location: 0.7), .init(color: .clear, location: 1)],
                                startPoint: .top, endPoint: .bottom
                            )
                        }
                } else {
                    ChainedImage(urls: urls) { Color.clear }
                        .frame(width: proxy.size.width, height: proxy.size.height)
                        .scaleEffect(zoomed ? 1.06 : 1, anchor: .topTrailing)
                        .clipped()
                }
            }
            .frame(width: proxy.size.width, height: proxy.size.height)
            .opacity(appeared ? 1 : 0)
            .scaleEffect(appeared ? 1 : 1.04)
        }
        .ignoresSafeArea()
        .allowsHitTesting(false)
        .onAppear {
            withAnimation(Signal.Motion.hero) { appeared = true }
            guard drifts else { return }
            withAnimation(Signal.Motion.drift) { zoomed = true }
        }
    }
}
#endif
