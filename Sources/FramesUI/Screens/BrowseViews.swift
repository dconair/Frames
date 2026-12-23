#if canImport(SwiftUI)
import SwiftUI
import FramesCore

// MARK: Kachel

/// Poster mit Titel darunter. Gleitet der Fokus darauf, wächst sie und leuchtet.
struct PosterCard: View {
    let title: String
    let poster: URL?
    var shape: PosterShape = .poster
    var progress: Double?
    var width: CGFloat = Signal.pt(240)
    /// Weitere Adressen, falls das Poster nicht lädt, etwa Metahub hinter dem Jellyfin-Server.
    var fallbacks: [URL] = []

    var body: some View {
        VStack(alignment: .leading, spacing: Signal.pt(12)) {
            ZStack(alignment: .bottom) {
                Rectangle().fill(Signal.Palette.panel)
                ChainedImage(urls: ArtworkChoices.unique([poster] + fallbacks)) {
                    Text(title)
                        .font(.signal(20, .semibold))
                        .foregroundStyle(Signal.Palette.textMuted)
                        .multilineTextAlignment(.center)
                        .padding(Signal.pt(14))
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
                if let progress {
                    GeometryReader { proxy in
                        ZStack(alignment: .leading) {
                            Rectangle().fill(Color.black.opacity(0.6))
                            Rectangle().fill(Signal.Palette.limeFill).frame(width: proxy.size.width * progress)
                        }
                    }
                    .frame(height: max(3, Signal.pt(6)))
                }
            }
            .frame(width: width, height: width / shape.aspectRatio)
            .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
            .overlay { RoundedRectangle(cornerRadius: 6, style: .continuous).stroke(Signal.Palette.line, lineWidth: 1) }

            Text(title)
                .font(.signal(20, .medium))
                .foregroundStyle(Signal.Palette.textSoft)
                .lineLimit(1)
                .frame(width: width, alignment: .leading)
        }
    }
}

/// Waagerechte Reihe mit Überschrift und Zähler, wie auf dem Home-Entwurf.
struct MediaRow<Item: Identifiable, Card: View>: View {
    let title: String
    let items: [Item]
    @ViewBuilder let card: (Item) -> Card

    var body: some View {
        VStack(alignment: .leading, spacing: Signal.pt(8)) {
            HStack(spacing: Signal.pt(20)) {
                Text(title.uppercased())
                    .font(.signalMono(17, .bold))
                    .tracking(1.2)
                    .foregroundStyle(Signal.Palette.text)
                    .lineLimit(1)
                    // Vorrang vor der Linie, sonst bricht die Überschrift um, obwohl Platz ist.
                    .layoutPriority(1)
                Rectangle().fill(Signal.Palette.line).frame(minWidth: 12).frame(height: 1)
                Text(String(format: "%02d", items.count))
                    .font(.signalMono(17))
                    .foregroundStyle(Signal.Palette.textMuted)
            }
            .padding(.horizontal, PageInsets.horizontal)

            ScrollView(.horizontal) {
                LazyHStack(alignment: .top, spacing: Signal.pt(24)) {
                    ForEach(items) { item in
                        card(item)
                    }
                }
                .padding(.horizontal, PageInsets.horizontal)
                // Platz für die wachsende Kachel und ihren Lichtschein.
                .padding(.vertical, Signal.pt(28))
            }
            .scrollIndicators(.hidden)
            .scrollClipDisabled()
            .environment(\.heroScope, title)
        }
    }
}

/// Breite Kachel wie bei Google TV: Szenenbild, darauf unten links das Logo des Titels, darunter eine Zeile in Mono.
struct LandscapeCard: View {
    let title: String
    let images: [URL]
    let logos: [URL]
    var subtitle: String?
    var progress: Double?
    var width: CGFloat = Signal.pt(440)
    @Environment(\.isFocused) private var isFocused

    var body: some View {
        VStack(alignment: .leading, spacing: Signal.pt(12)) {
            ZStack(alignment: .bottomLeading) {
                Rectangle().fill(Signal.Palette.panel)
                ChainedImage(urls: images, size: .card) {
                    Text(title)
                        .font(.signal(22, .semibold))
                        .foregroundStyle(Signal.Palette.textMuted)
                        .padding(Signal.pt(16))
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
                LinearGradient(
                    stops: [.init(color: .clear, location: 0.35), .init(color: .black.opacity(0.78), location: 1)],
                    startPoint: .top, endPoint: .bottom
                )
                TitleLogo(
                    title: title, urls: logos, maxWidth: width * 0.56, maxHeight: width * 0.2, fontSize: 30,
                    backdrop: images.first, region: CGRect(x: 0.04, y: 0.6, width: 0.6, height: 0.36)
                )
                    .padding(.horizontal, Signal.pt(18))
                    .padding(.bottom, Signal.pt(progress == nil ? 16 : 24))
                if let progress {
                    GeometryReader { proxy in
                        ZStack(alignment: .leading) {
                            Rectangle().fill(Color.white.opacity(0.25))
                            Rectangle().fill(Signal.Palette.limeFill).frame(width: proxy.size.width * progress)
                        }
                    }
                    .frame(height: max(3, Signal.pt(5)))
                    .padding(.horizontal, Signal.pt(18))
                    .padding(.bottom, Signal.pt(12))
                    .frame(maxHeight: .infinity, alignment: .bottom)
                }
            }
            .frame(width: width, height: width * 9 / 16)
            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
            .overlay { RoundedRectangle(cornerRadius: 8, style: .continuous).stroke(Signal.Palette.line, lineWidth: 1) }

            Text((subtitle ?? title).uppercased())
                .font(.signalMono(15))
                .foregroundStyle(isFocused ? Signal.Palette.text : Signal.Palette.textMuted)
                .lineLimit(1)
                .frame(width: width, alignment: .leading)
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel(title)
    }
}

/// Kachel für einen Titel aus einem Katalog, je nach Einstellung hoch oder breit.
struct MetaCard: View {
    let meta: Meta
    var progress: Double?
    var subtitle: String?
    var landscape: URL?

    var body: some View {
        let art = ArtworkChoices(meta: meta)
        if SignalAppearance.shared.homeLayout == .landscape {
            LandscapeCard(
                title: meta.name, images: ArtworkChoices.unique([landscape] + art.landscapes), logos: art.logos,
                subtitle: subtitle ?? Self.line(for: meta), progress: progress
            )
        } else {
            PosterCard(title: meta.name, poster: meta.poster, shape: meta.posterShape, progress: progress, fallbacks: art.posters)
        }
    }

    /// „FILM · 2024 · DRAMA“
    static func line(for meta: Meta) -> String {
        let kind = meta.type == "series" ? "Serie" : meta.type == "movie" ? "Film" : nil
        return [kind, meta.releaseInfo, meta.genres.first].compactMap { $0 }.joined(separator: " · ")
    }
}

/// Die Bühne oben auf Home, wie bei Google TV: Titel aus dem ersten Katalog wechseln alle acht Sekunden.
/// Logo und Text wechseln mit eigener Bewegung, die Striche unten füllen sich bis zum nächsten Titel.
/// Das Bild dazu liegt als `HomeBackdrop` hinter der ganzen Seite, damit es bis an jeden Rand reicht.
struct HomeHero: View {
    let ref: CatalogRef
    @Binding var current: Meta?
    @Environment(AppModel.self) private var model
    @State private var metas: [Meta] = []
    @State private var index = 0
    @State private var cycle = 0
    @State private var fill: CGFloat = 0
    @FocusState private var focused: Bool

    private static let seconds = 8.0

    /// Mindesthöhe. Braucht der Text mehr, wächst die Bühne mit, statt ihn abzuschneiden.
    static var height: CGFloat {
        #if os(tvOS)
        return 760
        #else
        return max(300, Signal.pt(640))
        #endif
    }

    var body: some View {
        ZStack(alignment: .bottomLeading) {
            Color.clear
            if let meta = metas.indices.contains(index) ? metas[index] : nil {
                content(meta, art: ArtworkChoices(meta: meta))
                    .id("text-\(meta.id)")
                    .transition(.asymmetric(
                        insertion: .opacity.combined(with: .offset(x: Signal.pt(60))),
                        removal: .opacity.combined(with: .offset(x: -Signal.pt(30)))
                    ))
            }
        }
        .frame(maxWidth: .infinity, minHeight: Self.height, alignment: .bottomLeading)
        .animation(Signal.Motion.hero, value: index)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("home-buehne")
        #if os(iOS)
        .contentShape(Rectangle())
        .gesture(DragGesture(minimumDistance: 30).onEnded { value in
            guard !metas.isEmpty, abs(value.translation.width) > abs(value.translation.height) else { return }
            advance(by: value.translation.width < 0 ? 1 : -1)
        })
        #endif
        .task(id: ref.id) {
            guard metas.isEmpty else { return }
            let page = try? await model.content.catalog(ref)
            let picked = (page?.metas ?? []).filter { $0.background != nil || Artwork.imdbID(from: $0.id) != nil }.prefix(6)
            withAnimation(Signal.Motion.hero) {
                metas = Array(picked)
                current = metas.first
            }
            if let first = metas.first { TitleLink<EmptyView>.warmUp(MetaRoute(first)) }
            cycle += 1
        }
        .task(id: cycle) {
            guard !metas.isEmpty else { return }
            fill = 0
            withAnimation(.linear(duration: Self.seconds)) { fill = 1 }
            try? await Task.sleep(for: .seconds(Self.seconds))
            guard !Task.isCancelled else { return }
            advance(by: 1)
        }
    }

    private func advance(by step: Int) {
        guard !metas.isEmpty else { return }
        withAnimation(Signal.Motion.hero) {
            index = (index + step + metas.count) % metas.count
            current = metas[index]
        }
        TitleLink<EmptyView>.warmUp(MetaRoute(metas[index]))
        cycle += 1
    }

    private func content(_ meta: Meta, art: ArtworkChoices) -> some View {
        VStack(alignment: .leading, spacing: Signal.pt(18)) {
            SignalEyebrow("\(ref.title) // \(meta.type == "series" ? "Serien" : "Filme")")
            TitleLogo(
                title: meta.name, urls: art.logos, maxWidth: Signal.pt(620), maxHeight: Signal.pt(190), fontSize: 80,
                backdrop: art.backgrounds.first, region: CGRect(x: 0.05, y: 0.32, width: 0.5, height: 0.3)
            )
            let facts = [meta.releaseInfo, meta.runtime, meta.imdbRating.map { "IMDb \($0)" }].compactMap { $0 }
            if !facts.isEmpty {
                Text(facts.joined(separator: "  ·  ").uppercased())
                    .font(.signalMono(18))
                    .foregroundStyle(Signal.Palette.textSoft)
            }
            if let description = meta.description {
                Text(description)
                    .font(.signal(22))
                    .foregroundStyle(Signal.Palette.textSoft)
                    .lineLimit(2)
                    .frame(maxWidth: Signal.pt(760), alignment: .leading)
            }
            HStack(spacing: Signal.pt(20)) {
                // Ohne Zoom: Die Bühne ist keine Kachel, aus der etwas wachsen könnte. Die Detailseite setzt
                // stattdessen mit ihrer eigenen Bewegung ein.
                NavigationLink(value: MetaRoute(meta)) {
                    Text("▶  ANSEHEN")
                }
                .buttonStyle(SignalButtonStyle(.primary))
                .focused($focused)
                .accessibilityIdentifier("buehne-ansehen")
                pager
            }
            .padding(.top, Signal.pt(6))
        }
        .padding(.horizontal, PageInsets.horizontal + Signal.pt(20))
        .padding(.bottom, Signal.pt(40))
    }

    /// Ein Strich je Titel. Der aktuelle ist breiter und füllt sich bis zum Wechsel.
    private var pager: some View {
        HStack(spacing: Signal.pt(8)) {
            ForEach(metas.indices, id: \.self) { position in
                Capsule()
                    .fill(Signal.Palette.textMuted.opacity(0.35))
                    .frame(width: position == index ? Signal.pt(54) : Signal.pt(14), height: max(3, Signal.pt(5)))
                    .overlay(alignment: .leading) {
                        if position == index {
                            Capsule().fill(Signal.Palette.lime).frame(width: Signal.pt(54) * fill)
                        }
                    }
            }
        }
        .animation(Signal.Motion.select, value: index)
        .accessibilityHidden(true)
    }
}

/// Bild der Bühne hinter der ganzen Home-Seite: reicht bis an jeden Rand (auch unter die Seitenränder
/// des Apple TV), fährt beim Scrollen mit halber Geschwindigkeit nach oben und blendet aus.
private struct HomeBackdrop: View {
    let meta: Meta?
    let height: CGFloat
    let scrolled: CGFloat

    var body: some View {
        let offset = max(0, scrolled)
        VStack(spacing: 0) {
            ZStack {
                if let meta {
                    ChainedImage(urls: ArtworkChoices(meta: meta).backgrounds, size: .backdrop, develops: false) { Color.clear }
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .clipped()
                        .id("bild-\(meta.id)")
                        .transition(.asymmetric(
                            insertion: .opacity.combined(with: .scale(scale: 1.08, anchor: .trailing)),
                            removal: .opacity
                        ))
                }
                LinearGradient(
                    stops: [.init(color: Signal.Palette.background.opacity(0.95), location: 0),
                            .init(color: Signal.Palette.background.opacity(0.55), location: 0.45),
                            .init(color: .clear, location: 0.8)],
                    startPoint: .leading, endPoint: .trailing
                )
                LinearGradient(colors: [.clear, Signal.Palette.background], startPoint: .center, endPoint: .bottom)
            }
            .frame(maxWidth: .infinity)
            .frame(height: max(height, 1))
            .clipped()
            .offset(y: -offset * 0.5)
            .opacity(height > 0 ? 1 - min(1, offset / height) * 0.9 : 0)
            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .animation(Signal.Motion.hero, value: meta?.id)
        .ignoresSafeArea()
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

// MARK: Home, Filme, Serien

struct HomeView: View {
    /// `nil` zeigt alles, sonst nur Kataloge dieses Typs.
    let type: String?
    @Environment(AppModel.self) private var model
    @State private var heroMeta: Meta?
    @State private var heroHeight: CGFloat = 0
    @State private var scrolled: CGFloat = 0

    private var heading: (String, String) {
        switch type {
        case "movie": return ("Kataloge // Filme", "Filme")
        case "series": return ("Kataloge // Serien", "Serien")
        default: return ("Aus deinen Addons", "Home")
        }
    }

    var body: some View {
        let catalogs = model.addons.homeCatalogs(type: type)
        let resume = type == nil ? model.library.continueWatching : []
        let wide = SignalAppearance.shared.homeLayout == .landscape
        let shelves = model.jellyfinShelves.filter { shelf in
            switch type {
            case "movie": return shelf.id != "series"
            case "series": return shelf.id != "movies"
            default: return true
            }
        }
        ScrollView {
            LazyVStack(alignment: .leading, spacing: Signal.pt(28)) {
                if wide, let first = catalogs.first {
                    HomeHero(ref: first, current: $heroMeta)
                        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { heroHeight = $0 }
                        .padding(.bottom, -Signal.pt(20))
                } else {
                    SignalPageHeader(eyebrow: heading.0, title: heading.1)
                        .padding(.horizontal, PageInsets.horizontal)
                        .padding(.top, PageInsets.top)
                }

                if !resume.isEmpty {
                    MediaRow(title: "Weiter ansehen", items: resume) { item in
                        TitleLink(route: MetaRoute(item)) {
                            if wide {
                                let art = ArtworkChoices(item: item)
                                LandscapeCard(title: item.name, images: art.landscapes, logos: art.logos, subtitle: item.name, progress: item.progress)
                            } else {
                                PosterCard(title: item.name, poster: item.poster, shape: item.posterShape, progress: item.progress)
                            }
                        }
                    }
                    .rowEntrance(0)
                }

                ForEach(Array(shelves.enumerated()), id: \.element.id) { position, shelf in
                    MediaRow(title: shelf.title, items: shelf.items) { entry in
                        TitleLink(route: MetaRoute(entry.meta)) {
                            MetaCard(meta: entry.meta, progress: entry.progress, subtitle: entry.subtitle, landscape: entry.landscape)
                        }
                    }
                    .rowEntrance(position + 1)
                }

                if catalogs.isEmpty {
                    if model.isBusy {
                        SignalNotice("Addons werden geladen", isLoading: true)
                    } else {
                        SignalNotice(
                            "Keine Kataloge",
                            detail: model.errorMessage ?? "In deinem Stremio-Konto ist kein Addon mit Katalogen installiert."
                        )
                    }
                }

                ForEach(catalogs) { ref in
                    CatalogRow(ref: ref, showsType: type == nil)
                }
            }
            .padding(.bottom, PageInsets.bottom)
        }
        .scrollIndicators(.hidden)
        .onScrollGeometryChange(for: CGFloat.self) { $0.contentOffset.y + $0.contentInsets.top } action: { _, y in
            scrolled = y
        }
        .background(alignment: .top) {
            if wide {
                HomeBackdrop(meta: heroMeta, height: heroHeight, scrolled: scrolled)
            }
        }
        .signalPage()
        .ignoresSafeArea(edges: wide ? .top : [])
    }
}

extension View {
    /// Reihen setzen beim ersten Erscheinen nacheinander ein, jede ein Stück später und von weiter unten.
    func rowEntrance(_ position: Int) -> some View {
        modifier(RowEntrance(position: position))
    }
}

private struct RowEntrance: ViewModifier {
    let position: Int
    @State private var shown = false

    func body(content: Content) -> some View {
        let step = min(position, 4) * 2
        content
            .opacity(shown ? 1 : 0)
            .animation(Signal.Motion.entranceFade(step), value: shown)
            .offset(y: shown ? 0 : Signal.pt(40))
            .animation(Signal.Motion.entrance(step), value: shown)
            .onAppear { shown = true }
    }
}

/// Lädt seinen Katalog erst, wenn die Reihe in Sicht kommt. Leere Kataloge verschwinden.
private struct CatalogRow: View {
    let ref: CatalogRef
    let showsType: Bool
    @Environment(AppModel.self) private var model
    @State private var metas: [Meta]?

    private var title: String {
        guard showsType else { return ref.title }
        let kind: String
        switch ref.type {
        case "movie": kind = "Filme"
        case "series": kind = "Serien"
        default: kind = ref.type
        }
        return "\(ref.title) // \(kind)"
    }

    var body: some View {
        Group {
            if let metas {
                if !metas.isEmpty {
                    MediaRow(title: title, items: metas) { meta in
                        TitleLink(route: MetaRoute(meta)) {
                            MetaCard(meta: meta)
                        }
                    }
                    // Die Reihe rückt beim Erscheinen ein Stück nach oben, statt nur aufzublenden.
                    .transition(.opacity.combined(with: .offset(y: Signal.pt(40))).combined(with: .scale(scale: 0.98, anchor: .topLeading)))
                }
            } else {
                // Platzhalter in Reihenhöhe, damit die Seite beim Laden nicht springt.
                Color.clear.frame(height: SignalAppearance.shared.homeLayout == .landscape
                    ? Signal.pt(440) * 9 / 16 + Signal.pt(120)
                    : Signal.pt(240) * 1.5 + Signal.pt(120))
            }
        }
        .animation(Signal.Motion.appear, value: metas?.count)
        .task(id: ref.id) {
            guard metas == nil else { return }
            let page = try? await model.content.catalog(ref)
            metas = page?.metas ?? []
        }
    }
}

// MARK: Bibliothek

struct LibraryView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let items = model.library.library
        ScrollView {
            VStack(alignment: .leading, spacing: Signal.pt(32)) {
                SignalPageHeader(eyebrow: "Synchron mit deinem Stremio-Konto", title: "Bibliothek")
                if items.isEmpty {
                    SignalNotice("Noch nichts gespeichert", detail: "Titel, die du in Stremio zur Bibliothek hinzufügst, erscheinen hier.")
                } else {
                    LazyVGrid(
                        columns: [GridItem(.adaptive(minimum: Signal.pt(240)), spacing: Signal.pt(24), alignment: .top)],
                        alignment: .leading,
                        spacing: Signal.pt(36)
                    ) {
                        ForEach(items) { item in
                            TitleLink(route: MetaRoute(item)) {
                                PosterCard(title: item.name, poster: item.poster, shape: item.posterShape, progress: item.progress)
                            }
                        }
                    }
                    .environment(\.heroScope, "bibliothek")
                }
            }
            .padding(.horizontal, PageInsets.horizontal)
            .padding(.top, PageInsets.top)
            .padding(.bottom, PageInsets.bottom)
        }
        .scrollIndicators(.hidden)
        .signalPage()
    }
}

// MARK: Suche

struct SearchView: View {
    @Environment(AppModel.self) private var model
    @State private var query = ""
    @State private var results: [SearchGroup] = []
    @State private var isSearching = false
    @State private var searched = false

    struct SearchGroup: Identifiable {
        let ref: CatalogRef
        let metas: [Meta]
        var id: String { ref.id }
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: Signal.pt(28)) {
                VStack(alignment: .leading, spacing: Signal.pt(28)) {
                    SignalPageHeader(eyebrow: "In allen Addons", title: "Suche")
                    TextField("Titel suchen", text: $query)
                        .font(.signal(28, .medium))
                        .signalFieldText()
                        .autocorrectionDisabled()
                        .submitLabel(.search)
                        #if os(macOS)
                        .textFieldStyle(.plain)
                        #endif
                        #if !os(tvOS)
                        .padding(.horizontal, Signal.pt(26))
                        .frame(minHeight: Signal.Control.fieldHeight)
                        .signalPanel()
                        #endif
                }
                .padding(.horizontal, PageInsets.horizontal)
                .padding(.top, PageInsets.top)

                if isSearching {
                    SignalNotice("Suche läuft", isLoading: true)
                } else if results.isEmpty, searched {
                    SignalNotice("Nichts gefunden", detail: "Kein Addon kennt einen Titel mit diesem Namen.")
                }

                ForEach(results) { group in
                    MediaRow(title: "\(group.ref.title) // \(group.ref.addon.manifest.name)", items: group.metas) { meta in
                        TitleLink(route: MetaRoute(meta)) {
                            PosterCard(title: meta.name, poster: meta.poster, shape: meta.posterShape)
                        }
                    }
                }
            }
            .padding(.bottom, PageInsets.bottom)
        }
        .scrollIndicators(.hidden)
        .signalPage()
        // Sucht kurz nach der letzten Eingabe. Jede neue Eingabe bricht die laufende Suche ab.
        .task(id: query) {
            let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
            guard term.count >= 2 else {
                results = []
                searched = false
                isSearching = false
                return
            }
            try? await Task.sleep(for: .milliseconds(450))
            guard !Task.isCancelled else { return }
            isSearching = true
            let found = await model.content.search(term, addons: model.addons)
            guard !Task.isCancelled else { return }
            withAnimation(Signal.Motion.sheet) {
                results = found.map { SearchGroup(ref: $0.0, metas: $0.1) }
                searched = true
                isSearching = false
            }
        }
    }
}
#endif
