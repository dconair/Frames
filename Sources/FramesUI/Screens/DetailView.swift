#if canImport(SwiftUI)
import SwiftUI
import FramesCore

/// Detailseite eines Titels: Hintergrund über die ganze Fläche, Logo statt Schriftzug, Cover, Angaben,
/// bei Serien Staffeln und Folgen.
///
/// Das Hintergrundbild wird nie beschnitten: Auf breiten Geräten weicht die Seitenleiste, das Bild steht
/// im Format 16:9 über die ganze Breite. Auf dem iPhone steht es in voller Breite oben und läuft über eine
/// verschwommene Kopie in die Seite aus.
struct DetailView: View {
    let route: MetaRoute
    @Environment(AppModel.self) private var model
    @Environment(\.heroFlight) private var flight
    @State private var meta: Meta?
    @State private var failure: String?
    @State private var season: Int?
    @State private var art: ArtworkChoices
    @State private var revealed: Bool
    /// Wie weit die Seite gescrollt ist. Liegt in einem eigenen Objekt, damit beim Scrollen nur die Bühne
    /// neu gezeichnet wird und nicht die ganze Seite.
    @State private var depth = ScrollDepth()

    /// Ob gerade die Kachel dieses Titels auf die ganze Fläche fliegt. Dann bringt sie das Bühnenbild schon mit,
    /// und es muss sich nicht noch einmal setzen.
    private var flightLands: Bool {
        guard let active = flight?.active else { return false }
        return active.id == route.id && active.direction == .out
    }

    init(route: MetaRoute) {
        self.route = route
        // Schon vor dem Laden der Details: Bilder aus der Kachel und über die IMDb-Nummer, damit die Seite
        // ab dem ersten Bild des Übergangs steht.
        if let preview = route.preview {
            _art = State(initialValue: ArtworkChoices(meta: preview))
        } else {
            _art = State(initialValue: ArtworkChoices(id: route.id, logo: nil, background: nil, poster: nil))
        }
        // Wächst die Seite aus der Kachel heraus, trägt der Zoom den Auftritt. Dann steht alles schon,
        // statt während des Zooms noch nachzurücken.
        _revealed = State(initialValue: Self.zooms(route))
    }

    /// Den Zoom aus der Kachel gibt es auf iPhone und iPad.
    private static func zooms(_ route: MetaRoute) -> Bool {
        #if os(iOS)
        return route.source != nil
        #else
        return false
        #endif
    }

    /// Was sich schon zeigen lässt: die vollen Details oder, bis sie da sind, was die Kachel wusste.
    private var shown: Meta? { meta ?? route.preview }

    var body: some View {
        GeometryReader { proxy in
            let wide = proxy.size.width >= 700
            ScrollView {
                VStack(alignment: .leading, spacing: Signal.pt(40)) {
                    if wide {
                        wideHero(height: proxy.size.height)
                    } else {
                        compactHero(width: proxy.size.width)
                    }
                    Group {
                        if let meta {
                            VStack(alignment: .leading, spacing: Signal.pt(40)) {
                                if meta.isSeries {
                                    episodes(of: meta)
                                }
                                credits(of: meta)
                            }
                            // Folgen und Besetzung rücken von unten nach, sobald die Details da sind.
                            .transition(.asymmetric(
                                insertion: .offset(y: Signal.pt(48)).combined(with: .opacity),
                                removal: .opacity
                            ))
                        } else if let failure {
                            SignalNotice("Details nicht verfügbar", detail: failure)
                        } else if route.preview == nil {
                            SignalNotice("Wird geladen", isLoading: true)
                        }
                    }
                    .padding(.horizontal, wide ? PageInsets.horizontal + Signal.pt(40) : PageInsets.horizontal)
                    .frame(maxWidth: wide ? Signal.pt(1300) : .infinity, alignment: .leading)
                }
                .padding(.bottom, PageInsets.bottom)
                .frame(width: proxy.size.width, alignment: .leading)
            }
            .scrollIndicators(.hidden)
            .scrollClipDisabled()
            .onScrollGeometryChange(for: CGFloat.self) { $0.contentOffset.y + $0.contentInsets.top } action: { _, y in
                depth.offset = y
            }
            .background {
                if wide {
                    wideBackdrop
                } else {
                    compactBackdrop
                }
            }
        }
        .background(Signal.Palette.background.ignoresSafeArea())
        #if os(iOS)
        .ignoresSafeArea(edges: .top)
        .toolbarBackground(.hidden, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        #endif
        .onAppear { revealed = true }
        .task(id: route) { await load() }
    }

    private func load() async {
        guard meta == nil else { return }
        do {
            let loaded = try await model.meta(type: route.type, id: route.id)
            withAnimation(Signal.Motion.entrance(0)) {
                meta = loaded
                season = loaded.seasons.first
                art = ArtworkChoices(meta: loaded)
            }
            if let better = await model.enhancedArtwork(for: loaded) {
                withAnimation(Signal.Motion.sheet) { art = art.preferring(better) }
            }
        } catch {
            failure = (error as? LocalizedError)?.errorDescription ?? "Kein Addon liefert Details zu diesem Titel."
        }
    }

    // MARK: Bühne

    /// Fernseher, iPad, Mac: das Bild füllt die ganze Fläche. Verläufe von links und unten tragen den Text.
    private var wideBackdrop: some View {
        ZStack {
            BackdropStage(urls: art.backgrounds, settles: !flightLands)
                .modifier(BackdropParallax(depth: depth))
            LinearGradient(
                stops: [
                    .init(color: Signal.Palette.background.opacity(0.94), location: 0),
                    .init(color: Signal.Palette.background.opacity(0.7), location: 0.32),
                    .init(color: .clear, location: 0.68),
                ],
                startPoint: .leading, endPoint: .trailing
            )
            LinearGradient(
                stops: [.init(color: .clear, location: 0.45), .init(color: Signal.Palette.background, location: 0.98)],
                startPoint: .top, endPoint: .bottom
            )
        }
        .ignoresSafeArea()
        .allowsHitTesting(false)
    }

    /// iPhone: unscharfe Kopie des Bilds als Grund der ganzen Seite. Das scharfe Bild steht im Inhalt.
    private var compactBackdrop: some View {
        ZStack {
            ChainedImage(urls: art.backgrounds, size: .blur, develops: false) { Color.clear }
                .blur(radius: 50)
                .opacity(0.5)
            LinearGradient(
                colors: [Signal.Palette.background.opacity(0.3), Signal.Palette.background],
                startPoint: .top, endPoint: .center
            )
        }
        .ignoresSafeArea()
        .allowsHitTesting(false)
    }

    private func wideHero(height: CGFloat) -> some View {
        HStack(alignment: .bottom, spacing: Signal.pt(48)) {
            cover
                .reveal(revealed, 1, from: .leading)
            VStack(alignment: .leading, spacing: Signal.pt(20)) {
                SignalEyebrow(eyebrow)
                    .reveal(revealed, 0)
                TitleLogo(
                    title: shown?.name ?? route.name, urls: art.logos, maxWidth: Signal.pt(720), maxHeight: Signal.pt(220),
                    backdrop: art.backgrounds.first, region: CGRect(x: 0.22, y: 0.3, width: 0.5, height: 0.24)
                )
                    .reveal(revealed, 1)
                facts(centered: false)
                    .reveal(revealed, 2)
                if let description = shown?.description {
                    Text(description)
                        .font(.signal(24))
                        .lineSpacing(Signal.pt(7))
                        .foregroundStyle(Signal.Palette.textSoft)
                        .frame(maxWidth: Signal.pt(900), alignment: .leading)
                        .lineLimit(4)
                        .reveal(revealed, 3)
                }
                actions
                    .padding(.top, Signal.pt(8))
                    .reveal(revealed, 4)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, PageInsets.horizontal + Signal.pt(40))
        // Die Bühne nimmt fast die ganze Höhe ein, Folgen und Besetzung schauen unten heraus.
        .frame(minHeight: height * 0.84, alignment: .bottomLeading)
    }

    private func compactHero(width: CGFloat) -> some View {
        VStack(spacing: Signal.pt(22)) {
            // Das Bild in voller Breite und vollem Format, nichts wird abgeschnitten.
            ChainedImage(urls: art.backgrounds, contentMode: .fit, size: .backdrop, develops: false) {
                Color.clear
            }
            .frame(width: width, height: width * 9 / 16)
            .mask {
                LinearGradient(
                    stops: [.init(color: .black, location: 0), .init(color: .black, location: 0.62), .init(color: .clear, location: 1)],
                    startPoint: .top, endPoint: .bottom
                )
            }
            // Zieht man die Seite nach unten, dehnt sich das Bild nach oben mit, statt eine Lücke zu lassen.
            // Beim Hochscrollen bleibt es etwas zurück, das gibt Tiefe.
            .modifier(StretchyHeader(depth: depth, height: width * 9 / 16))
            .overlay(alignment: .bottom) {
                TitleLogo(
                    title: shown?.name ?? route.name, urls: art.logos, maxWidth: width * 0.72, maxHeight: Signal.pt(150),
                    alignment: .center, fontSize: 72,
                    backdrop: art.backgrounds.first, region: CGRect(x: 0.14, y: 0.58, width: 0.72, height: 0.42)
                )
                .offset(y: Signal.pt(46))
                .reveal(revealed, 1)
            }
            .padding(.bottom, Signal.pt(40))

            VStack(spacing: Signal.pt(20)) {
                SignalEyebrow(eyebrow)
                    .reveal(revealed, 2)
                facts(centered: true)
                    .reveal(revealed, 2)
                actions
                    .reveal(revealed, 3)
                if let description = shown?.description {
                    Text(description)
                        .font(.signal(24))
                        .lineSpacing(Signal.pt(7))
                        .foregroundStyle(Signal.Palette.textSoft)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .lineLimit(6)
                        .reveal(revealed, 4)
                }
            }
            .padding(.horizontal, PageInsets.horizontal)
        }
        .frame(width: width)
    }

    /// Das Cover links neben den Angaben, wie im Regal.
    private var cover: some View {
        ChainedImage(urls: art.posters, size: .poster) {
            Rectangle().fill(Signal.Palette.panel)
        }
        .frame(width: Signal.pt(250), height: Signal.pt(375))
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        .overlay { RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(Color.white.opacity(0.12), lineWidth: 1) }
        .shadow(color: .black.opacity(0.6), radius: 30, y: 16)
        .accessibilityHidden(true)
    }

    @ViewBuilder
    private func facts(centered: Bool) -> some View {
        if let meta = shown {
            VStack(alignment: centered ? .center : .leading, spacing: Signal.pt(14)) {
                let line = [meta.releaseInfo, meta.runtime].compactMap { $0 }
                HStack(spacing: Signal.pt(14)) {
                    if !line.isEmpty {
                        Text(line.joined(separator: "  ·  ").uppercased())
                            .font(.signalMono(19))
                            .foregroundStyle(Signal.Palette.textSoft)
                    }
                    if let rating = meta.imdbRating {
                        Text("IMDb \(rating)")
                            .font(.signalMono(16, .bold))
                            .foregroundStyle(Color.black)
                            .padding(.horizontal, Signal.pt(10))
                            .padding(.vertical, Signal.pt(4))
                            .background(Color(hex: 0xF5C518), in: RoundedRectangle(cornerRadius: 4))
                    }
                }
                if !meta.genres.isEmpty {
                    HStack(spacing: Signal.pt(8)) {
                        ForEach(meta.genres.prefix(4), id: \.self) { SignalBadge($0) }
                    }
                }
            }
        }
    }

    /// Bis die Details da sind, hält eine unsichtbare Taste den Platz frei, damit darunter nichts springt.
    @ViewBuilder
    private var actions: some View {
        if meta == nil, failure == nil {
            Button {} label: { Text("▶  ABSPIELEN") }
                .buttonStyle(SignalButtonStyle(.primary))
                .hidden()
                .accessibilityHidden(true)
        }
        if let meta {
            if meta.isSeries {
                if let target = startEpisode(of: meta) {
                    NavigationLink(value: streamsRoute(meta, episode: target.video)) {
                        Text("▶  \(target.label)")
                    }
                    .buttonStyle(SignalButtonStyle(.primary))
                    .accessibilityIdentifier("detail-abspielen")
                }
            } else {
                NavigationLink(value: streamsRoute(meta, episode: nil)) {
                    Text("▶  ABSPIELEN")
                }
                .buttonStyle(SignalButtonStyle(.primary))
                .accessibilityIdentifier("detail-abspielen")
            }
        }
    }

    /// Bei Serien: dort weiter, wo man aufgehört hat, sonst mit der ersten Folge.
    private func startEpisode(of meta: Meta) -> (video: Video, label: String)? {
        if let videoId = model.library.first(where: { $0.id == meta.id })?.videoId,
           let video = meta.videos.first(where: { $0.id == videoId }) {
            return (video, "WEITER · \(video.code ?? video.title)".uppercased())
        }
        guard let first = meta.seasons.first, let video = meta.episodes(inSeason: first).first else { return nil }
        return (video, "ABSPIELEN · \(video.code ?? video.title)".uppercased())
    }

    private func streamsRoute(_ meta: Meta, episode: Video?) -> StreamsRoute {
        StreamsRoute(item: PlaybackItem(
            metaId: meta.id, type: meta.type, name: meta.name, poster: meta.poster?.absoluteString,
            videoId: meta.streamId(for: episode),
            subtitle: episode.map { [$0.code, $0.title].compactMap { $0 }.joined(separator: " · ") } ?? meta.releaseInfo,
            runtimeMinutes: meta.runtimeMinutes, year: meta.year, cast: meta.cast,
            backdrop: art.backgrounds.first
        ))
    }

    private var eyebrow: String {
        let kind: String
        switch route.type {
        case "movie": kind = "Film"
        case "series": kind = "Serie"
        default: kind = route.type
        }
        if let meta = shown, meta.isSeries, !meta.videos.isEmpty {
            let count = meta.seasons.filter { $0 > 0 }.count
            return "\(kind) // \(count) \(count == 1 ? "Staffel" : "Staffeln")"
        }
        return kind
    }

    // MARK: Folgen und Besetzung

    @ViewBuilder
    private func episodes(of meta: Meta) -> some View {
        let seasons = meta.seasons
        let current = season ?? seasons.first ?? 1
        VStack(alignment: .leading, spacing: Signal.pt(20)) {
            if seasons.count > 1 {
                ScrollView(.horizontal) {
                    SignalSegments(
                        seasons.map { ($0, $0 == 0 ? "SPECIALS" : String(format: "S%02d", $0)) },
                        selection: Binding(get: { current }, set: { season = $0 })
                    )
                    // Nur oben und unten Luft für den Fokusrahmen, links bleibt die Reihe bündig mit dem Titel.
                    .padding(.vertical, Signal.pt(8))
                }
                .scrollIndicators(.hidden)
                .scrollClipDisabled()
            } else {
                SignalEyebrow(seasons.first == 0 ? "Specials" : String(format: "Staffel %d", current))
            }
            LazyVStack(spacing: Signal.pt(10)) {
                ForEach(Array(meta.episodes(inSeason: current).enumerated()), id: \.element.id) { position, episode in
                    NavigationLink(value: streamsRoute(meta, episode: episode)) {
                        EpisodeRow(episode: episode)
                    }
                    .buttonStyle(SignalCardButtonStyle(radius: 8, grows: false))
                    .rowEntrance(min(position, 6))
                }
            }
            .id(current)
            .transition(.opacity.combined(with: .offset(x: Signal.pt(40))))
        }
        .animation(Signal.Motion.sheet, value: current)
    }

    @ViewBuilder
    private func credits(of meta: Meta) -> some View {
        let rows = [("Regie", meta.directors), ("Besetzung", meta.cast)].filter { !$0.1.isEmpty }
        if !rows.isEmpty {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(rows, id: \.0) { row in
                    HStack(alignment: .top, spacing: Signal.pt(24)) {
                        Text(row.0.uppercased())
                            .foregroundStyle(Signal.Palette.textMuted)
                            .frame(width: Signal.pt(200), alignment: .leading)
                        Text(row.1.prefix(6).joined(separator: ", "))
                            .foregroundStyle(Signal.Palette.text)
                        Spacer(minLength: 0)
                    }
                    .font(.signalMono(17))
                    .padding(.vertical, Signal.pt(12))
                    .overlay(alignment: .top) { Rectangle().fill(Signal.Palette.line).frame(height: 1) }
                }
            }
            .frame(maxWidth: Signal.pt(1100), alignment: .leading)
        }
    }
}

extension View {
    /// Auftritt beim Öffnen der Seite: Teile gleiten nacheinander mit einer Feder an ihren Platz.
    /// Das Aufblenden ist kurz und früh vorbei, die Bewegung trägt den Auftritt.
    func reveal(_ shown: Bool, _ position: Int, from edge: Edge = .bottom) -> some View {
        let distance = Signal.pt(edge == .leading || edge == .trailing ? 70 : 34)
        let offset: CGSize
        switch edge {
        case .leading: offset = CGSize(width: -distance, height: 0)
        case .trailing: offset = CGSize(width: distance, height: 0)
        case .top: offset = CGSize(width: 0, height: -distance)
        case .bottom: offset = CGSize(width: 0, height: distance)
        }
        return self
            .opacity(shown ? 1 : 0)
            .animation(Signal.Motion.entranceFade(position), value: shown)
            .offset(shown ? .zero : offset)
            .scaleEffect(shown ? 1 : 0.96, anchor: edge == .leading ? .leading : .bottomLeading)
            .animation(Signal.Motion.entrance(position), value: shown)
    }
}

/// Wie weit eine Seite gescrollt ist, für Bewegungen, die daran hängen.
@Observable
final class ScrollDepth {
    var offset: CGFloat = 0
}

/// Das Bild oben auf dem iPhone: Zieht man die Seite nach unten, dehnt es sich nach oben mit, statt eine Lücke
/// zu lassen. Beim Hochscrollen bleibt es etwas zurück, das gibt Tiefe.
private struct StretchyHeader: ViewModifier {
    let depth: ScrollDepth
    let height: CGFloat

    func body(content: Content) -> some View {
        let y = depth.offset
        let pull = max(0, -y)
        content
            .scaleEffect((max(height, 1) + pull) / max(height, 1), anchor: .bottom)
            .offset(y: y > 0 ? y * 0.35 : 0)
    }
}

/// Die Bühne hinter der Detailseite bleibt beim Scrollen zurück und dunkelt ab, wie bei Apple TV.
private struct BackdropParallax: ViewModifier {
    let depth: ScrollDepth

    func body(content: Content) -> some View {
        let y = max(0, depth.offset)
        content
            .offset(y: -y * 0.3)
            .overlay { Signal.Palette.background.opacity(min(0.55, y / 1400)).ignoresSafeArea() }
    }
}

private struct EpisodeRow: View {
    let episode: Video

    var body: some View {
        HStack(spacing: Signal.pt(20)) {
            FadingImage(url: episode.thumbnail) {
                Rectangle().fill(Signal.Palette.background)
            }
            .frame(width: Signal.pt(220), height: Signal.pt(124))
            .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))

            VStack(alignment: .leading, spacing: Signal.pt(5)) {
                if let code = episode.code {
                    Text(code)
                        .font(.signalMono(15))
                        .foregroundStyle(Signal.Palette.lime)
                }
                Text(episode.title)
                    .font(.signal(26, .semibold))
                    .foregroundStyle(Signal.Palette.text)
                    .lineLimit(1)
                if let overview = episode.overview {
                    Text(overview)
                        .font(.signal(18))
                        .foregroundStyle(Signal.Palette.textMuted)
                        .lineLimit(2)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(Signal.pt(14))
        .frame(maxWidth: .infinity, alignment: .leading)
        .signalPanel()
    }
}
#endif
