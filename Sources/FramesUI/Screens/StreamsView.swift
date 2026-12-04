#if canImport(SwiftUI)
import SwiftUI
import FramesCore

/// Quellen für einen Film oder eine Folge, die beste zuerst. Nur direkte Links, also Debrid und Webtor.
/// Darüber Sortierung und Filter, gebaut aus dem, was die Liste wirklich enthält.
struct StreamsView: View {
    let route: StreamsRoute
    @Environment(AppModel.self) private var model
    /// Alle abspielbaren Quellen, ungefiltert.
    @State private var playable: [SourcedStream]?
    @State private var hiddenCount = 0
    @State private var showsFilters = false
    @Environment(\.dismiss) private var dismiss
    @FocusState private var firstRowFocused: Bool

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Signal.pt(28)) {
                VStack(alignment: .leading, spacing: Signal.pt(10)) {
                    SignalEyebrow(route.item.subtitle ?? "Quellen")
                    Text(route.item.name)
                        .font(.signal(64, .bold))
                        .tracking(-0.04 * Signal.text(64))
                        .foregroundStyle(Signal.Palette.text)
                        .lineLimit(2)
                        .minimumScaleFactor(0.6)
                }

                if let playable {
                    let streams = model.settings.streamFilter.apply(
                        to: StreamRanker.ranked(playable, preferences: model.settings, sort: model.settings.streamSort)
                    )
                    if !playable.isEmpty {
                        StreamControls(playable: playable, shown: streams.count, isOpen: $showsFilters)
                    }
                    if playable.isEmpty {
                        SignalNotice(
                            "Keine abspielbare Quelle",
                            detail: hiddenCount > 0
                                ? (model.isRealDebridConnected
                                    ? "Deine Addons liefern hierfür nur Torrents ohne Hash. Die kann auch Real-Debrid nicht abholen."
                                    : "Deine Addons liefern hierfür nur Torrents. Verbinde Real-Debrid unter Einstellungen, dann holt Frames sie dort ab.")
                                : "Keines deiner Addons hat hierfür einen Stream."
                        )
                        #if os(tvOS)
                        // Ohne ein fokussierbares Element käme man auf dem Fernseher von dieser Seite nicht zurück.
                        Button("ZURÜCK") { dismiss() }
                            .buttonStyle(SignalButtonStyle(.primary))
                            .frame(maxWidth: .infinity)
                        #endif
                    } else if streams.isEmpty {
                        SignalNotice(
                            "Kein Treffer mit diesen Filtern",
                            detail: "\(playable.count) Quellen sind da, aber keine passt zu deiner Auswahl."
                        )
                        Button("FILTER ZURÜCKSETZEN") { resetFilter() }
                            .buttonStyle(SignalButtonStyle(.primary))
                            .frame(maxWidth: .infinity)
                    } else {
                        LazyVStack(spacing: Signal.pt(10)) {
                            ForEach(Array(streams.enumerated()), id: \.element.id) { position, item in
                                if let url = item.stream.playableURL {
                                    NavigationLink(value: PlayerRoute(
                                        url: url, headers: item.stream.requestHeaders, item: route.item,
                                        origin: StreamOrigin(item)
                                    )) {
                                        StreamRow(
                                            item: item,
                                            isRecommended: position == 0 && model.settings.streamSort == .recommended,
                                            isFirst: position == 0,
                                            runtimeMinutes: route.item.runtimeMinutes
                                        )
                                    }
                                    .buttonStyle(SignalCardButtonStyle(radius: 8, grows: false))
                                    .focused($firstRowFocused, when: position == 0)
                                    .cascade(position)
                                    .transition(.asymmetric(
                                        insertion: .identity,
                                        removal: .opacity.combined(with: .scale(scale: 0.97))
                                    ))
                                }
                            }
                        }
                        if hiddenCount > 0 {
                            Text("\(hiddenCount) WEITERE QUELLEN OHNE DIREKTEN LINK AUSGEBLENDET")
                                .font(.signalMono(15))
                                .foregroundStyle(Signal.Palette.textMuted)
                        }
                    }
                } else {
                    StreamSkeleton()
                        .transition(.opacity)
                }
            }
            .padding(.horizontal, PageInsets.horizontal)
            .padding(.top, PageInsets.top)
            .padding(.bottom, PageInsets.bottom)
        }
        .scrollIndicators(.hidden)
        .background(alignment: .top) { backdrop }
        .signalPage()
        .task(id: route) {
            guard playable == nil else { return }
            let all: [SourcedStream]
            if let sample = TestHooks.sampleStreams {
                // Die Beispielliste, davor was ein verbundener Jellyfin-Server zu dem Titel hat.
                all = await model.jellyfinStreams(type: route.item.type, id: route.item.videoId, name: route.item.name, year: route.item.year) + sample
            } else {
                all = await model.streams(type: route.item.type, id: route.item.videoId, name: route.item.name, year: route.item.year)
            }
            let ranked = StreamRanker.ranked(all, preferences: model.settings)
            // Die Zeilen bringen ihre eigene Bewegung mit (siehe `cascade`), hier wechselt nur der Platzhalter.
            withAnimation(Signal.Motion.appear) {
                hiddenCount = all.count - ranked.count
                playable = ranked
            }
            #if os(tvOS) || os(macOS)
            // Während der Abfrage gibt es hier nichts zu fokussieren, der Fokus weicht in die Seitenleiste aus.
            // Sobald die Quellen da sind, gehört er auf die empfohlene.
            try? await Task.sleep(for: .milliseconds(150))
            firstRowFocused = true
            #endif
        }
    }

    /// Das Bühnenbild der Detailseite läuft oben weiter und verläuft in den Grund. Es liegt schon im Speicher,
    /// steht also ab dem ersten Bild da.
    @ViewBuilder
    private var backdrop: some View {
        if let url = route.item.backdrop {
            ChainedImage(urls: [url], size: .backdrop, develops: false) { Color.clear }
                .frame(maxWidth: .infinity)
                .frame(height: Signal.pt(560))
                .clipped()
                .opacity(0.45)
                .overlay {
                    LinearGradient(
                        colors: [Signal.Palette.background.opacity(0.2), Signal.Palette.background],
                        startPoint: .top, endPoint: .bottom
                    )
                }
                .ignoresSafeArea()
                .allowsHitTesting(false)
                .accessibilityHidden(true)
        }
    }

    private func resetFilter() {
        // Gespeichert wird zentral, sobald sich die Einstellungen ändern (RootView).
        withAnimation(Signal.Motion.select) { model.settings.streamFilter = StreamFilter() }
    }
}

/// Die Leiste über der Liste: eine Taste, die Sortierung und Filter aufklappt, und daneben der Stand.
private struct StreamControls: View {
    let playable: [SourcedStream]
    let shown: Int
    @Binding var isOpen: Bool
    @Environment(AppModel.self) private var model

    var body: some View {
        let filter = model.settings.streamFilter
        let facets = StreamFacets(playable, selected: filter)
        VStack(alignment: .leading, spacing: Signal.pt(14)) {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: Signal.pt(20)) {
                    toggle(filter)
                    summary(filter)
                    Spacer(minLength: 0)
                }
                VStack(alignment: .leading, spacing: Signal.pt(10)) {
                    toggle(filter)
                    summary(filter)
                }
            }
            if isOpen {
                VStack(alignment: .leading, spacing: Signal.pt(12)) {
                    group("Sortierung", StreamSort.allCases.map { sort in
                        Choice(label: sort.label, isOn: model.settings.streamSort == sort) {
                            model.settings.streamSort = sort
                        }
                    }, always: true)
                    group("Auflösung", facets.resolutions.map { value in
                        choice(value.label, \.resolutions, value)
                    })
                    group("Bild", facets.pictures.map { value in
                        choice(value.label, \.pictures, value)
                    })
                    group("Ton", facets.sounds.map { value in
                        choice(value.label, \.sounds, value)
                    })
                    group("Fassung", facets.releases.map { value in
                        choice(value.label, \.releases, value)
                    })
                    group("Quelle", facets.services.map { value in
                        choice(value.label, \.services, value)
                    })
                    group("Sprache", facets.languages.map { value in
                        choice(StreamFilter.languageLabel(value), \.languages, value)
                    })
                }
                .padding(Signal.pt(20))
                .frame(maxWidth: .infinity, alignment: .leading)
                .signalPanel()
                // Klappt von der Taste aus auf.
                .transition(.opacity.combined(with: .scale(scale: 0.97, anchor: .top)))
            }
        }
    }

    private func toggle(_ filter: StreamFilter) -> some View {
        Button {
            withAnimation(Signal.Motion.sheet) { isOpen.toggle() }
        } label: {
            Text(isOpen ? "SORTIEREN & FILTERN  ▴" : "SORTIEREN & FILTERN  ▾")
        }
        .buttonStyle(SignalChipStyle(isSelected: false))
        .accessibilityIdentifier("quellen-filter")
    }

    private func summary(_ filter: StreamFilter) -> some View {
        var parts = [model.settings.streamSort.label]
        if !filter.isEmpty { parts.append("\(filter.activeCount) FILTER") }
        parts.append(shown == playable.count ? "\(shown) QUELLEN" : "\(shown) VON \(playable.count) QUELLEN")
        return Text(parts.joined(separator: " · "))
            .font(.signalMono(15))
            .foregroundStyle(filter.isEmpty ? Signal.Palette.textMuted : Signal.Palette.lime)
            .lineLimit(1)
            .minimumScaleFactor(0.7)
            .accessibilityIdentifier("quellen-stand")
    }

    private struct Choice {
        var label: String
        var isOn: Bool
        var action: () -> Void
    }

    private func choice<Value: Hashable>(
        _ label: String, _ path: WritableKeyPath<StreamFilter, Set<Value>>, _ value: Value
    ) -> Choice {
        Choice(label: label, isOn: model.settings.streamFilter[keyPath: path].contains(value)) {
            if model.settings.streamFilter[keyPath: path].contains(value) {
                model.settings.streamFilter[keyPath: path].remove(value)
            } else {
                model.settings.streamFilter[keyPath: path].insert(value)
            }
        }
    }

    /// Eine Zeile mit Namen und Tasten. Gibt es nichts zu wählen, entfällt sie.
    @ViewBuilder
    private func group(_ title: String, _ choices: [Choice], always: Bool = false) -> some View {
        if always || choices.count > 1 || choices.contains(where: \.isOn) {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: Signal.pt(16)) {
                    groupTitle(title).frame(width: max(96, Signal.pt(170)), alignment: .leading)
                    chips(choices)
                    Spacer(minLength: 0)
                }
                VStack(alignment: .leading, spacing: Signal.pt(8)) {
                    groupTitle(title)
                    SignalFlow(spacing: max(8, Signal.pt(10))) { chipButtons(choices) }
                }
            }
            #if os(tvOS) || os(macOS)
            .focusSection()
            #endif
        }
    }

    private func groupTitle(_ title: String) -> some View {
        Text(title.uppercased())
            .font(.signalMono(15, .bold))
            .tracking(1)
            .foregroundStyle(Signal.Palette.textMuted)
    }

    private func chips(_ choices: [Choice]) -> some View {
        HStack(spacing: max(8, Signal.pt(10))) { chipButtons(choices) }
    }

    private func chipButtons(_ choices: [Choice]) -> some View {
        ForEach(Array(choices.enumerated()), id: \.offset) { _, choice in
            Button(choice.label) {
                withAnimation(Signal.Motion.select) { choice.action() }
            }
            .buttonStyle(SignalChipStyle(isSelected: choice.isOn))
            .accessibilityAddTraits(choice.isOn ? .isSelected : [])
        }
    }
}

private struct StreamRow: View {
    let item: SourcedStream
    let isRecommended: Bool
    let isFirst: Bool
    let runtimeMinutes: Int?

    private var detail: String {
        let text = item.stream.filename ?? item.stream.title ?? item.stream.name ?? ""
        return text.split(whereSeparator: \.isNewline).first.map(String.init) ?? ""
    }

    var body: some View {
        let info = item.info
        ViewThatFits(in: .horizontal) {
            HStack(spacing: Signal.pt(20)) {
                title
                Spacer(minLength: Signal.pt(12))
                badges(info)
            }
            // Auf dem iPhone ist die Zeile zu schmal, dort rücken die Angaben unter den Namen.
            VStack(alignment: .leading, spacing: 8) {
                title
                SignalFlow(spacing: max(6, Signal.pt(8))) { badgeList(info) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.vertical, 10)
        }
        .padding(.horizontal, Signal.pt(24))
        .frame(maxWidth: .infinity, minHeight: max(56, Signal.pt(92)), alignment: .leading)
        .signalPanel(active: isFirst)
    }

    private var title: some View {
        VStack(alignment: .leading, spacing: Signal.pt(6)) {
            HStack(spacing: Signal.pt(12)) {
                Text(item.addonName)
                    .font(.signal(26, .semibold))
                    .foregroundStyle(Signal.Palette.text)
                    .lineLimit(1)
                if isRecommended {
                    Text("EMPFOHLEN")
                        .font(.signalMono(14, .bold))
                        .foregroundStyle(Signal.Palette.onAccent)
                        .padding(.horizontal, Signal.pt(8))
                        .padding(.vertical, Signal.pt(3))
                        .background(Signal.Palette.limeFill, in: RoundedRectangle(cornerRadius: 3))
                        .fixedSize()
                }
            }
            Text(detail)
                .font(.signalMono(15))
                .foregroundStyle(Signal.Palette.textMuted)
                .lineLimit(1)
                .truncationMode(.middle)
        }
    }

    private func badges(_ info: StreamInfo) -> some View {
        HStack(spacing: Signal.pt(8)) { badgeList(info) }
            .fixedSize()
    }

    @ViewBuilder
    private func badgeList(_ info: StreamInfo) -> some View {
        if let resolution = info.resolution {
            SignalBadge(resolution.label, kind: .resolution)
        }
        if let range = info.dynamicRange {
            SignalBadge(range.label, kind: .picture)
        }
        if let audio = info.audioLabel {
            SignalBadge(audio, kind: .audio)
        }
        if let size = info.sizeLabel {
            SignalBadge(size)
        }
        if let bitrate = info.bitrateLabel(runtimeMinutes: runtimeMinutes) {
            SignalBadge(bitrate)
        }
        if let service = info.service {
            SignalBadge(service.label)
        }
        if info.isCached == false {
            SignalBadge("LÄDT ERST")
        }
        if item.isTorrentViaDebrid {
            // Ob die Datei schon bei Real-Debrid liegt, zeigt sich erst beim Abspielen.
            SignalBadge("TORRENT")
        }
    }
}

/// Platzhalter in Form der Zeilen, solange die Addons antworten. Ein Lichtstreif läuft darüber,
/// die Seite steht schon in ihrer Form da und springt nicht, wenn die Quellen kommen.
private struct StreamSkeleton: View {
    @State private var sweep = false

    var body: some View {
        VStack(alignment: .leading, spacing: Signal.pt(10)) {
            Text("QUELLEN WERDEN ABGEFRAGT")
                .font(.signalMono(15))
                .foregroundStyle(Signal.Palette.textMuted)
                .padding(.bottom, Signal.pt(8))
            ForEach(0..<5, id: \.self) { row in
                HStack(spacing: Signal.pt(20)) {
                    VStack(alignment: .leading, spacing: Signal.pt(10)) {
                        bar(width: Signal.pt(row % 2 == 0 ? 220 : 180), height: Signal.pt(22))
                        bar(width: Signal.pt(row % 2 == 0 ? 420 : 360), height: Signal.pt(14))
                    }
                    Spacer(minLength: 0)
                    HStack(spacing: Signal.pt(8)) {
                        ForEach(0..<3, id: \.self) { _ in bar(width: Signal.pt(64), height: Signal.pt(26)) }
                    }
                }
                .padding(.horizontal, Signal.pt(24))
                .frame(maxWidth: .infinity, minHeight: max(56, Signal.pt(92)), alignment: .leading)
                .signalPanel()
                .opacity(1 - Double(row) * 0.16)
            }
        }
        .overlay {
            GeometryReader { proxy in
                LinearGradient(
                    colors: [.clear, Color.white.opacity(0.07), .clear],
                    startPoint: .leading, endPoint: .trailing
                )
                .frame(width: proxy.size.width * 0.5)
                .offset(x: sweep ? proxy.size.width : -proxy.size.width * 0.5)
            }
            .allowsHitTesting(false)
        }
        .clipped()
        .onAppear {
            withAnimation(.easeInOut(duration: 1.3).repeatForever(autoreverses: false)) { sweep = true }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Quellen werden abgefragt")
    }

    private func bar(width: CGFloat, height: CGFloat) -> some View {
        RoundedRectangle(cornerRadius: 3, style: .continuous)
            .fill(Signal.Palette.textMuted.opacity(0.18))
            .frame(width: width, height: height)
    }
}

private extension View {
    /// Zeilen laufen nacheinander von unten ein, jede 35 ms nach der vorigen. Nur die ersten, die man sieht;
    /// was erst beim Scrollen auftaucht, steht sofort da.
    func cascade(_ position: Int) -> some View {
        modifier(Cascade(position: position))
    }

    /// Bindet den Fokus nur an die Zeile, für die die Bedingung gilt.
    @ViewBuilder
    func focused(_ binding: FocusState<Bool>.Binding, when condition: Bool) -> some View {
        if condition {
            focused(binding)
        } else {
            self
        }
    }
}
private struct Cascade: ViewModifier {
    let position: Int
    @State private var shown: Bool

    init(position: Int) {
        self.position = position
        _shown = State(initialValue: position >= 12)
    }

    func body(content: Content) -> some View {
        content
            .opacity(shown ? 1 : 0)
            .animation(Signal.Motion.entranceFade(position).speed(1.3), value: shown)
            .offset(y: shown ? 0 : Signal.pt(30))
            .scaleEffect(shown ? 1 : 0.98, anchor: .top)
            .animation(Signal.Motion.cascade(position), value: shown)
            .onAppear { shown = true }
    }
}
#endif
