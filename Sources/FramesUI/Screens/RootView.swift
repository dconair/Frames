#if canImport(SwiftUI)
import SwiftUI
import FramesCore

/// Einstieg der App: Anmeldung oder Hauptansicht, je nach Zustand.
public struct RootView: View {
    @State private var model: AppModel
    /// Die Start-Animation liegt über allem, bis sie durchgelaufen ist.
    @State private var showsLaunch = TestHooks.video == nil
    private let launchStyle = StartPreferences.styleForThisLaunch

    @MainActor
    public init() {
        _model = State(initialValue: AppModel())
    }

    @MainActor
    public init(model: AppModel) {
        _model = State(initialValue: model)
    }

    /// Für den Test mit `-frames-folgen`: der Testfilm als erste Folge einer bekannten Serie.
    private static let episodeTestItem = PlaybackItem(
        metaId: "tt0903747", type: "series", name: "Breaking Bad", poster: nil,
        videoId: "tt0903747:1:1", subtitle: "S01 E01 · Pilot"
    )

    /// Echte Titel für die Aufnahmen von Hülle und Disc. Alles Weitere holt die App wie sonst auch aus den Quellen.
    private static var discTestItem: (item: PlaybackItem, resolution: StreamInfo.Resolution) {
        switch TestHooks.discTitle {
        case "breakingbad":
            return (PlaybackItem(
                metaId: "tt0903747", type: "series", name: "Breaking Bad", poster: nil,
                videoId: "tt0903747:2:1", subtitle: "S02 E01 · Seven Thirty-Seven", year: 2008
            ), .fullHD)
        case "oppenheimer":
            return (PlaybackItem(
                metaId: "tt15398776", type: "movie", name: "Oppenheimer", poster: nil,
                videoId: "tt15398776", subtitle: "2023", runtimeMinutes: 180, year: 2023
            ), .uhd)
        case "interstellar":
            return (PlaybackItem(
                metaId: "tt0816692", type: "movie", name: "Interstellar", poster: nil,
                videoId: "tt0816692", subtitle: "2014", runtimeMinutes: 169, year: 2014
            ), .fullHD)
        default:
            return (PlaybackItem(
                metaId: "tt15239678", type: "movie", name: "Dune: Part Two", poster: nil,
                videoId: "tt15239678", subtitle: "2024", runtimeMinutes: 167, year: 2024,
                cast: ["Timothée Chalamet", "Zendaya", "Rebecca Ferguson", "Javier Bardem"]
            ), .uhd)
        }
    }

    public var body: some View {
        ZStack {
            Signal.Palette.background.ignoresSafeArea()
            switch model.phase {
            case .launching:
                Color.clear
            case .loggedOut:
                LoginView()
                    .transition(.opacity)
            case .setup:
                SetupView()
                    .transition(.opacity.combined(with: .move(edge: .trailing)))
            case .ready:
                if let video = TestHooks.video {
                    NavigationStack {
                        PlayerView(route: PlayerRoute(url: video, headers: [:], item: TestHooks.playsEpisodes
                            ? Self.episodeTestItem
                            : TestHooks.discFilm
                            ? Self.discTestItem.item
                            : TestHooks.opensXRay
                            ? PlaybackItem(
                                metaId: "tt0903747", type: "series", name: "Breaking Bad", poster: nil,
                                videoId: "tt0903747:2:3", subtitle: "S02 E03 · Bit by a Dead Bee", year: 2008
                            )
                            : PlaybackItem(
                                metaId: "frames-test", type: "movie", name: "Testvideo", poster: nil,
                                videoId: "frames-test", subtitle: nil
                            ), origin: TestHooks.discFilm
                                ? StreamOrigin(addonName: "Test", bingeGroup: nil, resolution: Self.discTestItem.resolution, service: nil)
                                : nil))
                    }
                } else {
                    MainView()
                        .transition(.opacity.combined(with: .move(edge: .trailing)))
                }
            }
            if showsLaunch {
                LaunchAnimation(style: launchStyle)
                    .transition(.opacity)
                    .zIndex(1)
            }
        }
        .animation(Signal.Motion.sheet, value: model.phase)
        .modifier(DeepLinkPresenter())
        .environment(model)
        .preferredColorScheme(SignalAppearance.shared.isLight ? .light : .dark)
        .tint(Signal.Palette.lime)
        .task { await model.start() }
        .task { StartPreferences.shared.applyDockIcon() }
        .task {
            try? await Task.sleep(for: .milliseconds(launchStyle.duration))
            withAnimation(Signal.Motion.sheet) { showsLaunch = false }
        }
        .onChange(of: model.settings) { _, _ in model.saveSettings() }
        .onOpenURL { model.open($0) }
    }
}

enum AppSection: String, CaseIterable, Identifiable {
    case home, movies, series, library, search, addons, settings

    var id: String { rawValue }

    var title: String {
        switch self {
        case .home: return "Home"
        case .movies: return "Filme"
        case .series: return "Serien"
        case .library: return "Bibliothek"
        case .search: return "Suche"
        case .addons: return "Addons"
        case .settings: return "Einstellungen"
        }
    }

    var symbol: String {
        switch self {
        case .home: return "house"
        case .movies: return "film"
        case .series: return "tv"
        case .library: return "square.stack"
        case .search: return "magnifyingglass"
        case .addons: return "puzzlepiece.extension"
        case .settings: return "gearshape"
        }
    }

    /// Die untere Gruppe der Seitenleiste, unter der Trennlinie.
    var isSystem: Bool { self == .addons || self == .settings }
}

/// Die vier Punkte der unteren Leiste auf dem iPhone. Filme und Serien liegen unter Home, Addons und Einstellungen unter Mehr.
enum CompactTab: String, CaseIterable, Identifiable {
    case home, search, library, more

    init(_ section: AppSection) {
        switch section {
        case .home, .movies, .series: self = .home
        case .search: self = .search
        case .library: self = .library
        case .addons, .settings: self = .more
        }
    }

    var id: String { rawValue }

    var title: String {
        switch self {
        case .home: return "Home"
        case .search: return "Suche"
        case .library: return "Bibliothek"
        case .more: return "Mehr"
        }
    }

    var symbol: String {
        switch self {
        case .home: return "house"
        case .search: return "magnifyingglass"
        case .library: return "square.stack"
        case .more: return "ellipsis"
        }
    }

    /// Der Bereich, den ein Tipp auf den Punkt öffnet.
    var root: AppSection {
        switch self {
        case .home: return .home
        case .search: return .search
        case .library: return .library
        case .more: return .settings
        }
    }

    /// Die Auswahl oben auf der Seite, wenn der Punkt mehrere Bereiche bündelt.
    var segments: [(AppSection, String)] {
        switch self {
        case .home: return [(.home, "ALLE"), (.movies, "FILME"), (.series, "SERIEN")]
        case .more: return [(.settings, "EINSTELLUNGEN"), (.addons, "ADDONS")]
        case .search, .library: return []
        }
    }
}

/// Seitenleiste links auf Fernseher, iPad und Mac. Auf schmalen Geräten eine Leiste unten.
struct MainView: View {
    @State private var section: AppSection = .home
    /// Was im Bereich geöffnet ist. Auf breiten Geräten weicht die Seitenleiste, sobald eine Detailseite offen ist:
    /// So steht das Hintergrundbild über die ganze Breite und wird nicht beschnitten.
    @State private var path = NavigationPath()
    @Namespace private var hero
    @Namespace private var focusScope
    @State private var flight = HeroFlight()
    @Environment(AppModel.self) private var model

    var body: some View {
        GeometryReader { proxy in
            if proxy.size.width >= 700 {
                // Die Seitenleiste liegt über dem Inhalt, statt ihm Platz wegzunehmen. Öffnet sich eine Detailseite,
                // gleitet sie nur hinaus; der Inhalt muss sich nicht mitten im Übergang neu anordnen.
                // Die Startseite eines Bereichs hält dafür links den Platz der Leiste frei.
                content(compact: false)
                    .overlay(alignment: .leading) {
                        if !model.isPlayerActive, path.isEmpty {
                            Sidebar(section: $section)
                                .frame(width: Self.sidebarWidth)
                                .transition(.move(edge: .leading))
                        }
                    }
                    .animation(Signal.Motion.sheet, value: model.isPlayerActive)
                    .animation(Signal.Motion.hero, value: path.isEmpty)
                    #if os(tvOS)
                    .focusScope(focusScope)
                    #endif
                    #if !os(iOS)
                    .environment(\.heroFlight, flight)
                    .overlay { HeroFlightLayer(flight: flight) }
                    .onChange(of: path.count) { old, new in flight.pathChanged(from: old, to: new) }
                    #endif
            } else {
                VStack(spacing: 0) {
                    content(compact: true)
                    if !model.isPlayerActive {
                        BottomBar(section: $section)
                    }
                }
            }
        }
    }

    static var sidebarWidth: CGFloat { Signal.pt(280) + 40 }

    private func content(compact: Bool) -> some View {
        let segments = compact ? CompactTab(section).segments : []
        return NavigationStack(path: $path) {
            VStack(spacing: 0) {
                if !segments.isEmpty {
                    SignalSegments(segments, selection: $section)
                        .padding(.horizontal, PageInsets.horizontal)
                        .padding(.top, 10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                switch section {
                case .home: HomeView(type: nil)
                case .movies: HomeView(type: "movie")
                case .series: HomeView(type: "series")
                case .library: LibraryView()
                case .search: SearchView()
                case .addons: AddonsView()
                case .settings: SettingsView()
                }
            }
            .background(Signal.Palette.background)
            // Der Abschnitt für den Fokus endet an der Seitenleiste. Reichte er unter sie, fände der Fokus
            // von der Leiste aus nach rechts keinen Weg in den Inhalt.
            #if os(tvOS) || os(macOS)
            .focusSection()
            #endif
            #if os(tvOS)
            // Beim Start liegt der Fokus im Inhalt, nicht in der Leiste, die über ihm liegt.
            .prefersDefaultFocus(true, in: focusScope)
            #endif
            .padding(.leading, compact ? 0 : Self.sidebarWidth)
            .framesDestinations()
        }
        // Jeder Bereich bekommt seinen eigenen Verlauf.
        .id(section)
        .onChange(of: section) { _, _ in
            flight.forget()
            path = NavigationPath()
        }
        .environment(\.heroNamespace, hero)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Signal.Palette.background)
    }
}

private struct Sidebar: View {
    @Binding var section: AppSection
    @FocusState private var focused: AppSection?
    /// Die Markierung des gewählten Bereichs gleitet beim Wechsel zur neuen Zeile.
    @Namespace private var selection

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            FramesWordmark(size: 32)
                .padding(.horizontal, Signal.pt(32))
                .padding(.top, Signal.pt(56))
                .padding(.bottom, Signal.pt(44))
            ForEach(AppSection.allCases.filter { !$0.isSystem }) { item in
                row(item)
            }
            Rectangle()
                .fill(Signal.Palette.line)
                .frame(height: 1)
                .padding(.horizontal, Signal.pt(32))
                .padding(.vertical, Signal.pt(20))
            ForEach(AppSection.allCases.filter(\.isSystem)) { item in
                row(item)
            }
            Spacer(minLength: 0)
        }
        .frame(maxHeight: .infinity, alignment: .top)
        .background(Signal.Palette.sidebar.ignoresSafeArea())
        .overlay(alignment: .trailing) {
            Rectangle().fill(Signal.Palette.line).frame(width: 1).ignoresSafeArea()
        }
        #if os(tvOS) || os(macOS)
        .focusSection()
        #endif
        #if os(tvOS)
        // Wer in die Seitenleiste wechselt, landet auf dem Bereich, in dem er gerade ist, nicht auf „Home“.
        .defaultFocus($focused, section)
        #endif
    }

    private func row(_ item: AppSection) -> some View {
        Button {
            withAnimation(Signal.Motion.select) { section = item }
        } label: {
            Text(item.title)
        }
        .buttonStyle(SidebarItemStyle(isSelected: item == section, selection: selection))
        .focused($focused, equals: item)
    }
}

private struct SidebarItemStyle: ButtonStyle {
    let isSelected: Bool
    let selection: Namespace.ID

    func makeBody(configuration: Configuration) -> some View {
        Item(isSelected: isSelected, selection: selection, configuration: configuration)
    }

    private struct Item: View {
        let isSelected: Bool
        let selection: Namespace.ID
        let configuration: ButtonStyleConfiguration
        @Environment(\.isFocused) private var isFocused
        @State private var isHovered = false

        var body: some View {
            let active = isFocused || isHovered
            configuration.label
                .font(.signal(23, isSelected ? .semibold : .medium))
                .foregroundStyle(isSelected || active ? Signal.Palette.text : Signal.Palette.textMuted)
                .padding(.horizontal, Signal.pt(28))
                .frame(maxWidth: .infinity, minHeight: Signal.Control.height, alignment: .leading)
                .background {
                    if isSelected {
                        // Fläche und Leiste links wandern gemeinsam zum gewählten Bereich.
                        Signal.Palette.panelActive
                            .overlay(alignment: .leading) {
                                Rectangle().fill(Signal.Palette.lime).frame(width: 4)
                            }
                            .matchedGeometryEffect(id: "bereich", in: selection)
                    } else if active {
                        Signal.Palette.panelActive
                    }
                }
                .shadow(color: Signal.Palette.lime.opacity(active ? 0.3 * Signal.Palette.glow : 0), radius: active ? 18 : 0)
                .contentShape(Rectangle())
                .offset(x: configuration.isPressed ? 2 : 0)
                .animation(Signal.Motion.press, value: configuration.isPressed)
                .animation(Signal.Motion.focus, value: active)
                .trackHover($isHovered)
        }
    }
}

private struct BottomBar: View {
    @Binding var section: AppSection
    /// Der Strich über dem gewählten Punkt gleitet beim Wechsel hinüber.
    @Namespace private var selection

    var body: some View {
        let current = CompactTab(section)
        HStack(spacing: 0) {
            ForEach(CompactTab.allCases) { tab in
                Button {
                    guard tab != current else { return }
                    withAnimation(Signal.Motion.select) { section = tab.root }
                } label: {
                    VStack(spacing: 5) {
                        Image(systemName: tab.symbol)
                            .font(.system(size: 20, weight: .medium))
                            .frame(height: 24)
                        Text(tab.title)
                            .font(.signal(18, tab == current ? .semibold : .medium))
                            .lineLimit(1)
                    }
                    .foregroundStyle(tab == current ? Signal.Palette.lime : Signal.Palette.textMuted)
                    .frame(maxWidth: .infinity, minHeight: 52)
                    .overlay(alignment: .top) {
                        if tab == current {
                            Rectangle()
                                .fill(Signal.Palette.lime)
                                .frame(width: 28, height: 3)
                                .matchedGeometryEffect(id: "punkt", in: selection)
                                .offset(y: -7)
                        }
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(tab.title)
                .accessibilityAddTraits(tab == current ? .isSelected : [])
            }
        }
        .padding(.top, 7)
        .background(Signal.Palette.sidebar.ignoresSafeArea(edges: .bottom))
        .overlay(alignment: .top) { Rectangle().fill(Signal.Palette.line).frame(height: 1) }
        #if os(iOS)
        .sensoryFeedback(.selection, trigger: current)
        #endif
    }
}
#endif
