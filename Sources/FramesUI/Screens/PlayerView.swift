#if canImport(SwiftUI)
import SwiftUI
import AetherEngine
import FramesCore

/// Der Player. Bild und Ton kommen aus der Engine, die Bedienung ist die von Frames:
/// Skip mit den eingestellten Intervallen, Zeitleiste, Bildvorschau beim Spulen, Ton- und Untertitelwahl.
struct PlayerView: View {
    let route: PlayerRoute
    @Environment(AppModel.self) private var model
    @State private var session: PlayerSession?
    @State private var engineFailed = false
    /// Die Folge, die gerade läuft. Wechselt, wenn die nächste Folge startet oder eine aus der Liste gewählt wird.
    @State private var current: PlayerRoute?
    @State private var flow = EpisodeFlow()

    private var playing: PlayerRoute { current ?? route }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let session {
                PlayerStage(route: playing, session: session, flow: flow)
            } else if engineFailed {
                SignalNotice("Wiedergabe nicht möglich", detail: "Der Player ließ sich auf diesem Gerät nicht starten.")
            }
        }
        .navigationBarBackButtonHidden()
        #if os(iOS)
        .toolbar(.hidden, for: .navigationBar)
        .persistentSystemOverlays(.hidden)
        #endif
        .task {
            guard session == nil else { return }
            guard let engine = PlayerEngine.shared else {
                engineFailed = true
                return
            }
            let newSession = PlayerSession(engine: engine)
            session = newSession
            flow.isPlaying = { [weak newSession] in newSession?.isPlaying ?? false }
            flow.onPlay = { next in Task { await switchEpisode(to: next) } }
            flow.onSkip = { [weak newSession] segment, announce in
                guard let newSession else { return }
                newSession.jump(to: segment.end(duration: newSession.duration), flash: announce ? segment.kind.skippedLabel : nil)
            }
            let resume = model.resumePosition(metaId: route.item.metaId, videoId: route.item.videoId)
            await newSession.start(route, settings: model.settings, resumeAt: resume, resolver: model.linkResolver)
        }
        .onAppear {
            model.isPlayerActive = true
            // Der Player bleibt dunkel, auch wenn ein helles Farbschema gewählt ist.
            SignalAppearance.shared.isOnStage = true
        }
        .onDisappear {
            model.isPlayerActive = false
            SignalAppearance.shared.isOnStage = false
            flow.stop()
            guard let session else { return }
            let progress = session.progress(for: playing.item)
            session.stop()
            Task { await model.saveProgress(progress) }
        }
    }

    /// Spielt eine andere Folge im selben Player, ohne zurück zur Quellenliste.
    private func switchEpisode(to next: PlayerRoute) async {
        guard let session else { return }
        let progress = session.progress(for: playing.item)
        Task { await model.saveProgress(progress) }
        current = next
        let resume = model.resumePosition(metaId: next.item.metaId, videoId: next.item.videoId)
        await session.start(next, settings: model.settings, resumeAt: resume, resolver: model.linkResolver)
    }
}

private struct PlayerStage: View {
    let route: PlayerRoute
    let session: PlayerSession
    let flow: EpisodeFlow
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    #if os(iOS)
    @Environment(\.horizontalSizeClass) private var widthClass
    @Environment(\.verticalSizeClass) private var heightClass
    #endif
    @State private var controlsVisible = true
    @State private var panel: Panel?
    @State private var hideTask: Task<Void, Never>?
    @State private var xray = XRayModel()
    @State private var disc = PauseDiscModel()
    /// Das Ruhebild liegt über dem Bild. Jede Taste weckt, „Auswählen“ spielt weiter.
    @State private var resting = false
    /// Größe ohne die sicheren Ränder. Daraus folgt, wie viel Platz Hülle und Vorschau neben den Tasten haben.
    @State private var stage: CGSize = .zero
    @FocusState private var focus: FocusTarget?

    private var pauseStyle: PauseDiscStyle { model.settings.pauseDisc }

    private var discLook: DiscLook {
        DiscLook(settings: model.settings, resolution: route.origin?.resolution, dynamicRange: session.formatLabel)
    }

    /// In der Pause, mit Bild, ohne offene Liste und nicht am Ende des Films.
    private var isPausedOnPicture: Bool {
        !session.isPlaying && session.hasPicture && !session.isBusy && !session.hasEnded && session.failure == nil && panel == nil
    }

    /// Noch kein Bild oder der Puffer ist leer.
    private var isLoading: Bool { session.failure == nil && (session.isBusy || !session.hasPicture) }

    /// Die Tasten in der Mitte gibt es nur zum Antippen, auf dem Fernseher übernimmt die Fernbedienung.
    private var showsTransport: Bool {
        #if os(tvOS)
        false
        #else
        controlsVisible && session.failure == nil
        #endif
    }

    private enum Panel {
        case audio, subtitles, xray, episodes
    }

    private enum FocusTarget: Hashable {
        case surface, tracks, xray, episodes, segmentSkip, segmentWatch, nextEpisode
    }

    var body: some View {
        ZStack {
            AetherPlayerSurface(engine: session.engine)
                .ignoresSafeArea()

            subtitles

            if let failure = session.failure {
                SignalNotice("Wiedergabe nicht möglich", detail: failure)
            } else if isLoading, !showsTransport {
                ProgressView()
                    .tint(Signal.Palette.lime)
                    .scaleEffect(1.6)
            }

            surface

            if controlsVisible {
                controls.transition(.opacity.combined(with: .scale(scale: 1.02)))
            }

            #if !os(tvOS)
            if showsTransport {
                transport.transition(.opacity)
            }
            #endif

            pauseDiscLayer

            episodeOverlay

            if panel == .xray {
                XRayPanel(model: xray, title: route.item.subtitle.map { "\(route.item.name) · \($0)" } ?? route.item.name) {
                    closePanel()
                }
                .transition(.move(edge: .trailing).combined(with: .opacity))
            } else if panel == .episodes {
                EpisodesPanel(flow: flow, onSelect: { video in
                    closePanel()
                    flow.play(video: video, settings: model.settings)
                }, onClose: closePanel)
                .transition(.move(edge: .trailing).combined(with: .opacity))
            } else if let panel {
                trackPanel(panel)
                    .transition(.move(edge: .trailing).combined(with: .opacity))
            }

            if resting, let label = disc.label {
                PauseScreensaver(
                    label: label, look: discLook, subtitle: route.item.subtitle,
                    time: session.time, duration: session.duration, period: model.settings.discSpeed.seconds
                )
                .contentShape(Rectangle())
                #if os(tvOS)
                .allowsHitTesting(false)
                #else
                .onTapGesture { wake() }
                #endif
                .transition(.opacity)
            }

            if TestHooks.video != nil || TestHooks.sampleStreams != nil {
                // Daran lesen die Simulator-Tests ab, ob Bild und Zeit wirklich laufen.
                Color.clear
                    .frame(width: 1, height: 1)
                    .accessibilityElement()
                    .accessibilityIdentifier("player-status")
                    .accessibilityLabel(
                        "bild=\(session.hasPicture) spielt=\(session.isPlaying) zeit=\(Int(session.time)) "
                            + "dauer=\(Int(session.duration)) fehler=\(session.failure ?? "-") "
                            + "folge=\(route.item.videoId) taste=\(flow.activeSkip?.kind.rawValue ?? "-") "
                            + "zaehler=\(flow.skipRemaining.map(String.init) ?? "-") "
                            + "karte=\(flow.card.map { String(describing: $0) } ?? "-") folgen=\(flow.meta?.videos.count ?? 0) "
                            + "disc=\(pauseStyle.rawValue) ruhe=\(resting) angaben=\(disc.label?.sources.joined(separator: "+") ?? "-")"
                    )
            }
        }
        .onGeometryChange(for: CGSize.self) { $0.size } action: { stage = $0 }
        .animation(Signal.Motion.sheet, value: controlsVisible)
        .animation(Signal.Motion.sheet, value: panel)
        .animation(Signal.Motion.focus, value: isLoading)
        .animation(.easeInOut(duration: 0.6), value: resting)
        .animation(Signal.Motion.sheet, value: session.isPlaying)
        .onAppear {
            focus = .surface
            scheduleHide()
        }
        // Besetzung und Musik schon beim Start laden, damit das X-Ray beim Pausieren sofort da ist.
        // Für jede Folge neu: startet die nächste im selben Player, gehören Gäste und Musik zu ihr.
        .task(id: route.item.videoId) { await xray.load(route.item.xrayRequest) }
        // Zeitmarken und Folgenliste für jede Folge neu, auch wenn die nächste im selben Player startet.
        .task(id: route.item.videoId) { await flow.load(route, model: model) }
        // Hülle und Disc: was das Addon weiß sofort, der Rest aus TMDB, Wikidata und fanart.tv.
        .task(id: pauseStyle == .off ? nil : route.discRequest(meta: flow.meta)) {
            guard pauseStyle != .off else { return }
            await disc.load(route.discRequest(meta: flow.meta), metaReady: flow.meta != nil, model: model)
        }
        .onChange(of: session.time) { _, time in
            flow.update(
                time: time, duration: session.duration, isScrubbing: session.scrubTime != nil, settings: model.settings
            )
        }
        .onChange(of: session.chapters) { _, chapters in flow.useChapters(chapters) }
        .onChange(of: session.hasEnded) { _, ended in
            if ended { flow.playbackEnded(settings: model.settings) }
        }
        #if os(tvOS)
        // Erscheint „Intro überspringen“ oder die Karte zur nächsten Folge, liegt der Fokus darauf wie bei Netflix.
        .onChange(of: flow.activeSkip) { _, segment in
            // Die Taste bekommt den Fokus auch bei eingeblendeter Bedienung, sonst pausiert „Auswählen“ nur.
            // Wer schon auf einer Taste unten steht, behält seinen Fokus.
            if segment != nil, panel == nil, focus == .surface || focus == nil {
                focusSoon(.segmentSkip)
            } else if segment == nil, focus == .segmentSkip || focus == .segmentWatch {
                focus = .surface
            }
        }
        .onChange(of: focus) { _, target in flow.holdsSkipCountdown = target == .segmentWatch }
        .onChange(of: flow.card) { old, card in
            if card != nil, old == nil, panel == nil {
                focusSoon(.nextEpisode)
            } else if card == nil, focus == .nextEpisode {
                focus = .surface
            }
        }
        #endif
        .onChange(of: session.isPlaying) { _, isPlaying in
            if isPlaying {
                resting = false
                scheduleHide()
            } else {
                showControls()
                Task { await model.saveProgress(session.progress(for: route.item)) }
            }
        }
        // Zwischenstand sichern, falls die App während der Wiedergabe beendet wird.
        // An die Folge gebunden, sonst landete der Stand nach „Nächste Folge“ noch bei der vorigen.
        .task(id: route.item.videoId) {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(60))
                guard !Task.isCancelled, session.isPlaying else { continue }
                await model.saveProgress(session.progress(for: route.item))
            }
        }
        #if os(tvOS) || os(macOS)
        .onExitCommand {
            if resting {
                wake()
            } else if panel != nil {
                panel = nil
                focus = .surface
            } else if flow.card != nil, flow.card != .loading {
                flow.dismissCard()
                focus = .surface
            } else if controlsVisible, session.isPlaying {
                controlsVisible = false
                focus = .surface
            } else {
                dismiss()
            }
        }
        #endif
    }

    // MARK: Bildfläche

    /// Fängt Eingaben ab, die keinem Bedienelement gelten. Auf dem Fernseher sitzt hier der Fokus:
    /// links und rechts springen, die Mitte pausiert, hoch und runter holen die Bedienung.
    private var surface: some View {
        Button {
            #if os(tvOS)
            resting = false
            session.togglePlay()
            showControls()
            #else
            if controlsVisible {
                controlsVisible = false
            } else {
                showControls()
            }
            #endif
        } label: {
            Color.clear.contentShape(Rectangle())
        }
        .buttonStyle(BareButtonStyle())
        .focused($focus, equals: .surface)
        .disabled(panel != nil)
        .ignoresSafeArea()
        .accessibilityLabel("Wiedergabe")
        #if os(tvOS)
        .onMoveCommand { direction in
            if resting {
                // Seitwärts weckt nur, damit kein Sprung passiert. Hoch und runter wirken wie gewohnt.
                wake()
                if direction == .left || direction == .right { return }
            }
            switch direction {
            case .left: skip(.backward)
            case .right: skip(.forward)
            case .down:
                // Die Fläche füllt den ganzen Bildschirm, darunter liegt für die Fokus-Steuerung nichts.
                // Deshalb führt „runter“ ausdrücklich zu den Tasten unten: bei Serien zuerst zu den Folgen, sonst zum X-Ray, sonst zu Ton und Untertitel.
                showControls()
                focusSoon(flow.isSeries ? .episodes : (xray.isEmpty ? .tracks : .xray))
            default: showControls()
            }
        }
        .onPlayPauseCommand {
            session.togglePlay()
            showControls()
        }
        #endif
    }

    private var subtitles: some View {
        VStack {
            Spacer()
            if let text = session.subtitleText {
                Text(text)
                    .font(.signal(40, .medium))
                    .foregroundStyle(.white)
                    .multilineTextAlignment(.center)
                    .shadow(color: .black, radius: 2, x: 0, y: 1)
                    .shadow(color: .black.opacity(0.9), radius: 8)
                    .padding(.horizontal, Signal.pt(160))
                    // Rückt nach oben, solange die Zeitleiste zu sehen ist.
                    .padding(.bottom, controlsVisible ? Signal.pt(230) : Signal.pt(70))
            }
        }
        .frame(maxWidth: .infinity)
        .allowsHitTesting(false)
        .animation(Signal.Motion.sheet, value: controlsVisible)
    }

    // MARK: Bedienung

    #if !os(tvOS)
    /// Breite und Höhe der Tasten in der Mitte: zweimal Spulen, dazwischen „Weiter“ oder „Pause“.
    private static let transportSize = (width: 296.0, height: 52.0)

    /// Spulen, Pause und Weiter, immer genau in der Mitte des Bildes. Früher standen sie in derselben Spalte
    /// wie die Vorschau darunter und sprangen bei jeder Pause ein Stück nach oben.
    private var transport: some View {
        HStack(spacing: Signal.pt(28)) {
            // Die Beschriftung bleibt in einer Zeile, auch wenn in der Mitte die Disc Platz braucht.
            Button("«  \(model.settings.skipBackward.label)") { skip(.backward) }
                .buttonStyle(SignalButtonStyle(onPicture: true))
                .lineLimit(1)
                .fixedSize()
            if pauseStyle == .center, isPausedOnPicture, let label = disc.label {
                Button {
                    session.togglePlay()
                    scheduleHide()
                } label: {
                    PauseCenterDisc(
                        label: label, look: discLook, diameter: max(104, Signal.pt(210)),
                        period: model.settings.discSpeed.seconds, caption: "▶  WEITER"
                    )
                }
                .buttonStyle(.plain)
                .transition(.scale(scale: 0.6).combined(with: .opacity))
            } else {
                playPause
            }
            Button("\(model.settings.skipForward.label)  »") { skip(.forward) }
                .buttonStyle(SignalButtonStyle(onPicture: true))
                .lineLimit(1)
                .fixedSize()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .ignoresSafeArea()
    }

    /// Beim Laden dreht sich an der Stelle der Taste der Ladekreis, statt halb dahinter hervorzuschauen.
    /// „Pause“ ist so breit wie „Weiter“, damit die Tasten daneben beim Wechsel stehen bleiben.
    private var playPause: some View {
        Button {
            session.togglePlay()
            scheduleHide()
        } label: {
            ZStack {
                Text("▶  WEITER").hidden()
                Text(session.isPlaying ? "PAUSE" : "▶  WEITER")
            }
            .lineLimit(1)
            .fixedSize()
        }
        .buttonStyle(SignalButtonStyle(.primary))
        .accessibilityLabel(session.isPlaying ? "PAUSE" : "▶  WEITER")
        .opacity(isLoading ? 0 : 1)
        .disabled(isLoading)
        .overlay {
            if isLoading {
                ProgressView()
                    .tint(Signal.Palette.lime)
                    .scaleEffect(1.6)
                    .transition(.opacity)
            }
        }
    }
    #endif

    private var controls: some View {
        VStack(spacing: 0) {
            HStack(alignment: .top, spacing: Signal.pt(24)) {
                #if !os(tvOS)
                Button("‹  ZURÜCK") { dismiss() }
                    .buttonStyle(SignalButtonStyle())
                #endif
                VStack(alignment: .leading, spacing: Signal.pt(6)) {
                    if let subtitle = route.item.subtitle {
                        SignalEyebrow(subtitle)
                    }
                    Text(route.item.name)
                        .font(.signal(44, .bold))
                        .tracking(-0.03 * Signal.text(44))
                        .foregroundStyle(Signal.Palette.text)
                        .lineLimit(1)
                }
                Spacer(minLength: 0)
                if let format = session.formatLabel {
                    SignalBadge(format, kind: .picture)
                }
            }

            Spacer(minLength: 0)

            if !session.isPlaying, session.hasPicture, panel == nil, hasRoomForTeaser {
                XRayTeaser(model: xray, maxWidth: teaserWidth)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.bottom, Signal.pt(20))
                    .transition(.opacity.combined(with: .move(edge: .leading)))
            }

            if let flash = session.flash {
                Text(flash)
                    .font(.signalMono(26, .bold))
                    .foregroundStyle(Signal.Palette.lime)
                    .shadow(color: .black.opacity(0.8), radius: 8)
                    .contentTransition(.numericText())
                    .transition(.scale(scale: 0.7).combined(with: .opacity))
                    .padding(.bottom, Signal.pt(16))
            }

            ScrubBar(session: session, previewEnabled: model.settings.scrubPreview) { scheduleHide() }
                .padding(.bottom, Signal.pt(22))

            bottomButtons
                .focused($focus, equals: .tracks)
            #if os(tvOS)
            // Von den Tasten führt „hoch“ zurück ins Bild.
            .onMoveCommand { direction in
                if direction == .up { focus = .surface }
            }
            #endif
        }
        .padding(.horizontal, max(20, Signal.pt(80)))
        .padding(.vertical, max(16, Signal.pt(56)))
        .background {
            LinearGradient(
                stops: [
                    .init(color: .black.opacity(0.75), location: 0),
                    .init(color: .clear, location: 0.3),
                    .init(color: .clear, location: 0.55),
                    .init(color: .black.opacity(0.85), location: 1),
                ],
                startPoint: .top, endPoint: .bottom
            )
            .ignoresSafeArea()
            .allowsHitTesting(false)
        }
    }

    /// Die Tasten unter der Zeitleiste.
    private var bottomButtons: some View {
        #if os(iOS)
        // Mit Folgen, Ton und Untertiteln werden es bis zu fünf Tasten. Hochkant wandern die letzten in eine zweite Zeile,
        // statt dass die Wörter in den Tasten umbrechen.
        ViewThatFits(in: .horizontal) {
            HStack(spacing: Signal.Control.spacing) {
                Spacer(minLength: 0)
                panelButtons
            }
            SignalFlow(spacing: Signal.Control.spacing) { panelButtons }
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        #else
        HStack(spacing: Signal.Control.spacing) {
            #if os(tvOS)
            Text("◀ \(model.settings.skipBackward.label)   ·   \(model.settings.skipForward.label) ▶")
                .font(.signalMono(15))
                .foregroundStyle(Signal.Palette.textMuted)
            #endif
            Spacer(minLength: 0)
            panelButtons
        }
        #endif
    }

    @ViewBuilder
    private var panelButtons: some View {
        if flow.isSeries {
            Button("FOLGEN") { open(.episodes) }
                .buttonStyle(SignalButtonStyle())
                .lineLimit(1)
                .focused($focus, equals: .episodes)
                .accessibilityIdentifier("episodes-button")
        }
        if flow.next != nil {
            Button("NÄCHSTE FOLGE  »") { flow.playNext(settings: model.settings) }
                .buttonStyle(SignalButtonStyle())
                .lineLimit(1)
        }
        if !xray.isEmpty {
            Button("X-RAY") { openXRay() }
                .buttonStyle(SignalButtonStyle())
                .lineLimit(1)
                .focused($focus, equals: .xray)
                .accessibilityIdentifier("xray-button")
        }
        if session.audioTracks.count > 1 || TestHooks.showsTrackButtons {
            Button("TON") { open(.audio) }
                .buttonStyle(SignalButtonStyle())
                .lineLimit(1)
        }
        if !session.subtitleTracks.isEmpty || TestHooks.showsTrackButtons {
            Button("UNTERTITEL") { open(.subtitles) }
                .buttonStyle(SignalButtonStyle())
                .lineLimit(1)
        }
    }

    private func trackPanel(_ kind: Panel) -> some View {
        // Liest den Zähler, damit die Markierung der gewählten Spur nachzieht.
        let _ = session.trackRevision
        let tracks = kind == .audio ? session.audioTracks : session.subtitleTracks
        return HStack(spacing: 0) {
            Spacer(minLength: 0)
            VStack(alignment: .leading, spacing: Signal.pt(10)) {
                SignalEyebrow(kind == .audio ? "Player // Ton" : "Player // Untertitel")
                    .padding(.bottom, Signal.pt(10))
                ScrollView {
                    VStack(spacing: Signal.pt(10)) {
                        if kind == .subtitles {
                            trackRow("Aus", isActive: session.subtitlesAreOff) {
                                session.turnSubtitlesOff()
                            }
                        }
                        ForEach(tracks) { track in
                            trackRow(track.label, isActive: track.isActive()) {
                                track.select()
                            }
                        }
                    }
                    .padding(Signal.pt(10))
                }
                .scrollClipDisabled()
                Button("SCHLIESSEN") { closePanel() }
                    .buttonStyle(SignalButtonStyle())
            }
            .padding(Signal.pt(32))
            .frame(width: max(300, Signal.pt(620)))
            .frame(maxHeight: .infinity, alignment: .topLeading)
            .background(Signal.Palette.sidebar.ignoresSafeArea())
            .overlay(alignment: .leading) {
                Rectangle().fill(Signal.Palette.lime).frame(width: 3).ignoresSafeArea()
            }
            #if os(tvOS) || os(macOS)
            .focusSection()
            #endif
        }
    }

    private func trackRow(_ label: String, isActive: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: Signal.pt(14)) {
                Circle()
                    .fill(isActive ? Signal.Palette.lime : Color.clear)
                    .overlay { Circle().stroke(isActive ? Signal.Palette.lime : Signal.Palette.border, lineWidth: 1) }
                    .frame(width: 10, height: 10)
                Text(label)
                    .font(.signal(24, isActive ? .semibold : .medium))
                    .foregroundStyle(Signal.Palette.text)
                    .lineLimit(1)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, Signal.pt(20))
            .frame(maxWidth: .infinity, minHeight: max(44, Signal.pt(64)), alignment: .leading)
            .signalPanel(active: isActive)
        }
        .buttonStyle(SignalCardButtonStyle(radius: 8, grows: false))
    }

    // MARK: Abläufe

    private func skip(_ direction: SkipDirection) {
        session.skip(direction, settings: model.settings)
        showControls()
    }

    private func open(_ kind: Panel) {
        hideTask?.cancel()
        panel = kind
    }

    /// Wie bei Prime Video hält das X-Ray den Film an.
    private func openXRay() {
        if session.isPlaying { session.togglePlay() }
        open(.xray)
    }

    /// Setzt den Fokus, sobald das Ziel gezeichnet ist. Direkt beim Einblenden greift er auf dem Fernseher noch nicht.
    /// Während die Taste noch hereinfährt, nimmt der Fernseher den Fokus manchmal nicht an, daher ein paar Versuche.
    private func focusSoon(_ target: FocusTarget) {
        Task { @MainActor in
            for _ in 0..<6 {
                try? await Task.sleep(for: .milliseconds(200))
                guard focus != target else { return }
                focus = target
            }
        }
    }

    private func closePanel() {
        panel = nil
        focus = .surface
        scheduleHide()
    }

    // MARK: Disc beim Pausieren

    /// Quer auf dem iPhone reicht die Vorschau bis auf die Höhe der Tasten. Dort bekommt sie nur den Platz links davon.
    private var teaserWidth: CGFloat? {
        #if os(iOS)
        if heightClass == .compact, stage.width > 0 {
            return stage.width / 2 - Self.transportSize.width / 2 - 10 - max(20, Signal.pt(80))
        }
        #endif
        return nil
    }

    /// Auf dem kleinsten iPhone hochkant bliebe unter den Tasten kein Platz für die Vorschau. Die Taste „X-Ray“ bleibt.
    private var hasRoomForTeaser: Bool {
        #if os(iOS)
        if heightClass == .regular, widthClass == .compact { return stage.height == 0 || stage.height >= 660 }
        #endif
        return true
    }

    /// Breite der Hülle. Auf kleinen Bildschirmen schrumpft sie, damit sie die Tasten in der Mitte frei lässt.
    private var sleeveWidth: CGFloat? {
        let preferred = max(104, Signal.pt(250))
        #if os(tvOS)
        return preferred
        #else
        return PlayerLayout.sleeveWidth(
            preferred: Double(preferred), stage: (Double(stage.width), Double(stage.height)),
            top: Double(sleeveTop), trailing: Double(max(20, Signal.pt(80))), controls: Self.transportSize,
            aspect: Double(DiscGeometry.caseSize.height / DiscGeometry.caseSize.width),
            overhang: Double(DiscGeometry.discToCase * 0.6)
        ).map { CGFloat($0) }
        #endif
    }

    /// Auf dem schmalen iPhone hochkant liegt die Hülle unter dem Titel, sonst würde sie lange Titel verdecken.
    private var sleeveTop: CGFloat {
        #if os(iOS)
        if widthClass == .compact, heightClass == .regular { return 150 }
        #endif
        return max(60, Signal.pt(140))
    }

    /// Hülle oben rechts oder Disc in der Mitte (auf dem Fernseher), solange angehalten ist.
    @ViewBuilder
    private var pauseDiscLayer: some View {
        if let label = disc.label, isPausedOnPicture, !resting {
            if pauseStyle == .sleeve, controlsVisible, let sleeveWidth {
                CaseWithDisc(
                    label: label, look: discLook, caseWidth: sleeveWidth, spinning: true,
                    period: model.settings.discSpeed.seconds, towardLeading: true, reach: 0.6
                )
                // Ein Element statt der vielen kleinen Aufdrucke. Es liegt als leere Fläche darüber: Die Hülle selbst
                // meldet auch Schatten und die Ecken der drehenden Disc mit und wäre viel größer als zu sehen.
                .accessibilityHidden(true)
                .overlay {
                    Color.clear
                        .accessibilityElement()
                        .accessibilityLabel("Hülle und Disc: \(label.title)")
                        .accessibilityIdentifier("pause-disc")
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
                .padding(.horizontal, max(20, Signal.pt(80)))
                .padding(.top, sleeveTop)
                .allowsHitTesting(false)
                .transition(.move(edge: .trailing).combined(with: .opacity))
            }
            #if os(tvOS)
            if pauseStyle == .center {
                PauseCenterDisc(
                    label: label, look: discLook, diameter: Signal.pt(360),
                    period: model.settings.discSpeed.seconds, caption: "AUSWÄHLEN · WEITER"
                )
                .offset(y: -Signal.pt(70))
                .allowsHitTesting(false)
                .transition(.scale(scale: 0.6).combined(with: .opacity))
            }
            #endif
        }
    }

    // MARK: Folgen

    /// Unten rechts: „Intro überspringen“ und im Abspann die Karte zur nächsten Folge.
    /// Beides steht auch ohne eingeblendete Bedienung und rückt nach oben, solange die Zeitleiste zu sehen ist.
    private var episodeOverlay: some View {
        VStack(alignment: .trailing, spacing: Signal.pt(16)) {
            Spacer(minLength: 0)
            if !controlsVisible, let flash = session.flash {
                Text(flash)
                    .font(.signalMono(22, .bold))
                    .foregroundStyle(Signal.Palette.lime)
                    .shadow(color: .black.opacity(0.8), radius: 8)
                    .contentTransition(.numericText())
                    .transition(.scale(scale: 0.7, anchor: .trailing).combined(with: .opacity))
            }
            if flow.card != nil {
                NextEpisodeCard(flow: flow, onPlay: {
                    flow.playNext(settings: model.settings)
                }, onDismiss: {
                    flow.dismissCard()
                    focus = .surface
                })
                .focused($focus, equals: .nextEpisode)
                .transition(.move(edge: .trailing).combined(with: .opacity))
            } else if let segment = flow.activeSkip, panel == nil {
                HStack(spacing: Signal.Control.spacing) {
                    // Während der Verlauf läuft: wer den Abschnitt doch sehen will, bleibt mit „Ansehen“ drin.
                    if flow.skipProgress != nil {
                        Button("ANSEHEN") {
                            flow.watchSegment()
                            focusSoon(.segmentSkip)
                        }
                        .buttonStyle(SignalButtonStyle(.secondary, onPicture: true))
                        .shadow(color: .black.opacity(0.6), radius: 18, y: 8)
                        .accessibilityIdentifier("segment-watch")
                        .focused($focus, equals: .segmentWatch)
                        #if os(tvOS)
                        .onMoveCommand { direction in
                            if direction == .right { focus = .segmentSkip }
                        }
                        #endif
                        .transition(.move(edge: .trailing).combined(with: .opacity))
                    }
                    skipButton(segment)
                }
                .animation(Signal.Motion.sheet, value: flow.skipProgress == nil)
                .transition(.move(edge: .trailing).combined(with: .opacity))
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
        .padding(.horizontal, max(20, Signal.pt(80)))
        .padding(.bottom, controlsVisible ? Signal.pt(250) : max(24, Signal.pt(80)))
        .animation(Signal.Motion.sheet, value: controlsVisible)
        .animation(Signal.Motion.sheet, value: flow.activeSkip)
        .animation(Signal.Motion.sheet, value: flow.card)
    }

    private func skipButton(_ segment: MediaSegment) -> some View {
                SkipSegmentButton(segment: segment, progress: flow.skipProgress) {
                    flow.skip(segment)
                    focus = .surface
                }
                .focused($focus, equals: .segmentSkip)
                #if os(tvOS)
                .onMoveCommand { direction in
                    switch direction {
                    case .left where flow.skipProgress != nil: focus = .segmentWatch
                    case .left: skip(.backward)
                    case .right: skip(.forward)
                    case .down:
                        // Wie auf der Bildfläche: runter führt zu den Tasten unten.
                        showControls()
                        focusSoon(flow.isSeries ? .episodes : (xray.isEmpty ? .tracks : .xray))
                    default:
                        focus = .surface
                        showControls()
                    }
                }
                #endif
    }

    private func showControls() {
        controlsVisible = true
        scheduleHide()
    }

    /// Holt die Bedienung aus dem Ruhebild zurück. Der Film bleibt angehalten.
    private func wake() {
        resting = false
        focus = .surface
        showControls()
    }

    /// Blendet die Bedienung nach ein paar Sekunden aus, solange der Film läuft und nichts offen ist.
    /// In der Pause legt sich nach der eingestellten Zeit das Ruhebild darüber, wenn es gewählt ist.
    private func scheduleHide() {
        hideTask?.cancel()
        let restsLater = !session.isPlaying && pauseStyle == .screensaver
        hideTask = Task {
            try? await Task.sleep(for: .seconds(restsLater ? model.settings.screensaverDelay.seconds : 4))
            guard !Task.isCancelled, panel == nil, session.scrubTime == nil else { return }
            if restsLater {
                // Nicht, solange eine Taste zum Überspringen oder die nächste Folge wartet oder der Fokus auf einer Taste liegt.
                guard isPausedOnPicture, pauseStyle == .screensaver, flow.card == nil, flow.activeSkip == nil,
                      focus == .surface || focus == nil, disc.label != nil else { return }
                resting = true
                controlsVisible = false
                focus = .surface
                return
            }
            guard session.isPlaying else { return }
            controlsVisible = false
            // Taste und Karte bleiben stehen, wenn die Bedienung verschwindet, ihr Fokus also auch.
            if focus != .segmentSkip, focus != .segmentWatch, focus != .nextEpisode { focus = .surface }
        }
    }
}

/// Taste ohne eigene Darstellung, für die unsichtbare Fläche über dem Bild.
private struct BareButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
    }
}

// MARK: Zeitleiste

/// Zeitleiste mit Puffer, Position und der Vorschau beim Spulen: Bild und Zeitmarke über dem Ziel.
private struct ScrubBar: View {
    let session: PlayerSession
    let previewEnabled: Bool
    let onInteraction: () -> Void

    private var barHeight: CGFloat { max(6, Signal.pt(10)) }
    private var handleSize: CGFloat { max(14, Signal.pt(22)) }
    private var previewWidth: CGFloat { max(150, Signal.pt(300)) }

    var body: some View {
        let duration = session.duration
        let shown = session.scrubTime ?? session.time
        let fraction = duration > 0 ? min(1, max(0, shown / duration)) : 0
        let bufferedFraction = duration > 0 ? min(1, max(0, session.buffered / duration)) : 0

        VStack(spacing: Signal.pt(14)) {
            GeometryReader { proxy in
                let width = proxy.size.width
                ZStack(alignment: .leading) {
                    Capsule().fill(Signal.Palette.line)
                    Capsule().fill(Signal.Palette.lime.opacity(0.35)).frame(width: width * bufferedFraction)
                    Capsule().fill(Signal.Palette.limeFill).frame(width: width * fraction)
                }
                .frame(height: barHeight)
                .overlay(alignment: .leading) {
                    Circle()
                        .fill(Signal.Palette.lime)
                        .frame(width: handleSize, height: handleSize)
                        .shadow(color: Signal.Palette.lime.opacity(0.6), radius: session.scrubTime != nil ? 18 : 12)
                        // Beim Spulen wächst der Griff, damit man sieht, dass man ihn hält.
                        .scaleEffect(session.scrubTime != nil ? 1.35 : 1)
                        .offset(x: width * fraction - handleSize / 2)
                }
                .overlay(alignment: .bottomLeading) {
                    if session.scrubTime != nil {
                        preview(time: shown)
                            .offset(
                                x: min(max(0, width * fraction - previewWidth / 2), max(0, width - previewWidth)),
                                y: -(barHeight + Signal.pt(24))
                            )
                            .transition(.scale(scale: 0.9, anchor: .bottom).combined(with: .opacity))
                    }
                }
                .animation(Signal.Motion.focus, value: session.scrubTime != nil)
                .contentShape(Rectangle().inset(by: -18))
                .scrubGesture(width: width, duration: duration, session: session, previewEnabled: previewEnabled, onInteraction: onInteraction)
            }
            .frame(height: barHeight)

            HStack {
                Text(formatPlaybackTime(shown))
                Spacer()
                Text(duration > 0 ? "−" + formatPlaybackTime(max(0, duration - shown)) : "")
            }
            .font(.signalMono(19))
            .foregroundStyle(Signal.Palette.text)
        }
    }

    private func preview(time: Double) -> some View {
        VStack(alignment: .leading, spacing: Signal.pt(6)) {
            Text(formatPlaybackTime(time))
                .font(.signalMono(20, .bold))
                .foregroundStyle(Signal.Palette.onAccent)
                .padding(.horizontal, Signal.pt(10))
                .padding(.vertical, Signal.pt(4))
                .background(Signal.Palette.limeFill, in: RoundedRectangle(cornerRadius: 5, style: .continuous))
            if previewEnabled, let image = session.scrubImage {
                Image(decorative: image, scale: 1)
                    .resizable()
                    .aspectRatio(contentMode: .fill)
                    .frame(width: previewWidth, height: previewWidth * 9 / 16)
                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
                    .overlay {
                        RoundedRectangle(cornerRadius: 8, style: .continuous).stroke(Signal.Palette.lime, lineWidth: 2)
                    }
                    .shadow(color: .black.opacity(0.7), radius: 24, y: 12)
                    .shadow(color: Signal.Palette.lime.opacity(0.3), radius: 20)
                    .transition(.opacity)
            }
        }
        .frame(width: previewWidth, alignment: .leading)
        .animation(Signal.Motion.focus, value: session.scrubImage != nil)
    }
}

extension View {
    /// Ziehen auf der Zeitleiste spult. Auf dem Fernseher übernehmen das die Richtungstasten.
    @ViewBuilder
    fileprivate func scrubGesture(
        width: CGFloat, duration: Double, session: PlayerSession, previewEnabled: Bool, onInteraction: @escaping () -> Void
    ) -> some View {
        #if os(tvOS)
        self
        #else
        self.gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { value in
                    guard duration > 0, width > 0 else { return }
                    session.scrub(to: Double(value.location.x / width) * duration, preview: previewEnabled)
                    onInteraction()
                }
                .onEnded { _ in
                    session.commitScrub()
                    onInteraction()
                }
        )
        #endif
    }
}
#endif
