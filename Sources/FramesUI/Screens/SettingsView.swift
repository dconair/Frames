#if canImport(SwiftUI)
import SwiftUI
import FramesCore
#if !os(tvOS)
import AuthenticationServices
#endif

/// Einstellungen: Wiedergabe mit den Skip-Intervallen, darunter Erscheinungsbild und Konto.
struct SettingsView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var model = model
        @Bindable var appearance = SignalAppearance.shared
        ScrollView {
            VStack(alignment: .leading, spacing: Signal.pt(10)) {
                SignalPageHeader(eyebrow: "Einstellungen // Wiedergabe", title: "Wiedergabe")
                    .padding(.bottom, Signal.pt(24))

                SettingRow("Vorspulen", detail: "Sprung nach vorn pro Tastendruck") {
                    SignalSegments(SkipInterval.allCases.map { ($0, $0.label) }, selection: $model.settings.skipForward)
                }
                SettingRow("Zurückspulen", detail: "Sprung zurück pro Tastendruck") {
                    SignalSegments(SkipInterval.allCases.map { ($0, $0.label) }, selection: $model.settings.skipBackward)
                }
                SettingRow("Bildvorschau beim Spulen", detail: "Vorschaubild mit Zeitmarke über der Zeitleiste") {
                    SignalSegments([(true, "AN"), (false, "AUS")], selection: $model.settings.scrubPreview)
                }
                SettingRow("Intro überspringen", detail: "Automatisch: die Taste füllt sich, dann wird gesprungen. Mit „Ansehen“ bleibst du drin") {
                    SignalSegments(IntroSkipMode.allCases.map { ($0, $0.label) }, selection: $model.settings.introSkip)
                }
                SettingRow("Rückblick überspringen", detail: "„Was bisher geschah“ am Anfang einer Folge") {
                    SignalSegments(IntroSkipMode.allCases.map { ($0, $0.label) }, selection: $model.settings.recapSkip)
                }
                SettingRow("Wartezeit bis zum Sprung", detail: "So lange läuft der Verlauf auf der Taste") {
                    SignalSegments(AutoSkipDelay.allCases.map { ($0, $0.label) }, selection: $model.settings.autoSkipDelay)
                }
                SettingRow("Nächste Folge automatisch", detail: "Countdown von \(EpisodeFlow.countdown) Sekunden, sobald der Abspann läuft") {
                    SignalSegments([(true, "AN"), (false, "AUS")], selection: $model.settings.autoplayNextEpisode)
                }
                SettingRow("Höchste Auflösung", detail: "Größere Streams rücken nach hinten") {
                    SignalSegments(
                        [(StreamInfo.Resolution.hd, "720p"), (StreamInfo.Resolution.fullHD, "1080p"), (StreamInfo.Resolution.uhd, "2160p")],
                        selection: $model.settings.maxResolution
                    )
                }
                SettingRow("Dolby Vision bevorzugen", detail: "Wird bei „Abspielen“ zuerst gewählt") {
                    SignalSegments([(true, "AN"), (false, "AUS")], selection: $model.settings.preferDolbyVision)
                }

                SignalSectionHeader("Einstellungen // Erscheinungsbild")

                ColorThemePicker()
                SettingRow("Schrift", detail: "Standard oder kantig wie auf einer Konsole") {
                    SignalSegments(SignalTypeface.allCases.map { ($0, $0.label) }, selection: $appearance.typeface)
                }
                SettingRow("Tastenform", detail: "Kantig mit Rahmen oder rund als Kapsel") {
                    SignalSegments(SignalButtonLook.allCases.map { ($0, $0.label) }, selection: $appearance.buttonLook)
                }
                SettingRow("Kacheln auf Home", detail: "Poster hochkant oder breit mit Szenenbild und Logo, wie bei Google TV") {
                    SignalSegments(SignalHomeLayout.allCases.map { ($0, $0.label) }, selection: $appearance.homeLayout)
                }
                TMDBKeyRow()

                LogoDiscSettings()

                SpotifySettings()

                StartSettingsSection()

                SignalSectionHeader("Einstellungen // Verbindungen")

                SettingRow("Real-Debrid", detail: realDebridText) {
                    if model.isRealDebridConnected {
                        Button("TRENNEN") { model.disconnectRealDebrid() }
                            .buttonStyle(SignalButtonStyle())
                    } else {
                        Button("VERBINDEN") { model.openSetup() }
                            .buttonStyle(SignalButtonStyle(.primary))
                    }
                }
                SettingRow("Webtor", detail: webtorText) {
                    EmptyView()
                }
                SettingRow("Jellyfin", detail: jellyfinText) {
                    if model.isJellyfinConnected {
                        Button("TRENNEN") { model.disconnectJellyfin() }
                            .buttonStyle(SignalButtonStyle())
                    } else {
                        Button("VERBINDEN") { model.openSetup() }
                            .buttonStyle(SignalButtonStyle(.primary))
                    }
                }
                SettingRow("Einrichtung und Verbindungstest", detail: "Real-Debrid, Webtor, Jellyfin und Addons Schritt für Schritt, am Ende ein Test") {
                    Button("EINRICHTUNG ÖFFNEN") { model.openSetup() }
                        .buttonStyle(SignalButtonStyle())
                        .accessibilityIdentifier("einrichtung-oeffnen")
                }

                SignalSectionHeader("Einstellungen // Konto")

                SettingRow("Stremio", detail: model.session?.email ?? "Nicht angemeldet") {
                    Button("ABMELDEN") { model.logout() }
                        .buttonStyle(SignalButtonStyle())
                }
                SettingRow("Letzter Sync", detail: syncText) {
                    Button(model.isBusy ? "LÄDT" : "JETZT SYNCHRONISIEREN") {
                        Task { await model.refresh() }
                    }
                    .buttonStyle(SignalButtonStyle())
                    .disabled(model.isBusy)
                }
            }
            .padding(.horizontal, PageInsets.horizontal)
            .padding(.top, PageInsets.top)
            .padding(.bottom, PageInsets.bottom)
        }
        .scrollIndicators(.hidden)
        .signalPage()
        .task { await model.refreshRealDebridUser() }
    }

    private var realDebridText: String {
        guard model.isRealDebridConnected else { return "Nicht verbunden · Torrents ohne Debrid-Addon bleiben ausgeblendet" }
        guard let user = model.realDebridUser else { return "Verbunden" }
        if let days = user.premiumDaysLeft() { return "\(user.username) · Premium noch \(days) Tage" }
        return user.isPremium ? "\(user.username) · Premium" : "\(user.username) · kein Premium"
    }

    private var webtorText: String {
        guard let webtor = model.addons.first(where: Webtor.isWebtor) else { return "Nicht eingerichtet · optional" }
        return Webtor.isSignedIn(webtor) ? "Verbunden über das Addon im Stremio-Konto" : "Installiert, aber ohne persönliche Adresse"
    }

    private var jellyfinText: String {
        guard let server = model.jellyfin else { return "Nicht verbunden · eigener Medienserver, optional" }
        return "\(server.serverName) · \(server.userName) · \(server.url.host ?? "")"
    }

    private var syncText: String {
        guard let date = model.lastSync else { return "Noch nicht synchronisiert" }
        return "\(model.library.library.count) Titel · \(date.formatted(date: .omitted, time: .shortened))"
    }
}

/// Eigener TMDB-Schlüssel: Logos in deutscher Sprache und Hintergründe ohne Schrift, wie Jellyfin sie holt.
/// Ohne Schlüssel kommen Logos und Hintergründe von Metahub.
private struct TMDBKeyRow: View {
    @Environment(AppModel.self) private var model
    @State private var key = ""

    var body: some View {
        SettingRow(
            "Bilder von TMDB",
            detail: model.tmdbKey == nil
                ? "Optional · mit eigenem Schlüssel deutsche Logos und Hintergründe ohne Text"
                : "Aktiv · Logos und Hintergründe kommen zuerst von TMDB"
        ) {
            if model.tmdbKey != nil {
                Button("ENTFERNEN") { model.setTMDBKey(nil) }
                    .buttonStyle(SignalButtonStyle())
            } else {
                HStack(spacing: Signal.Control.spacing) {
                    TextField("API-Schlüssel", text: $key)
                        .font(.signalMono(18))
                        .foregroundStyle(Signal.Palette.text)
                        .autocorrectionDisabled()
                        .onSubmit { save() }
                        #if os(iOS)
                        .textInputAutocapitalization(.never)
                        #endif
                        #if os(macOS)
                        .textFieldStyle(.plain)
                        #endif
                        #if !os(tvOS)
                        .padding(.horizontal, Signal.pt(26))
                        .frame(minWidth: 200, maxWidth: 360, minHeight: Signal.Control.fieldHeight)
                        .signalPanel()
                        #endif
                    Button("SICHERN") { save() }
                        .buttonStyle(SignalButtonStyle(.primary))
                        .disabled(key.trimmingCharacters(in: .whitespacesAndNewlines).count < 20)
                }
            }
        }
    }

    private func save() {
        model.setTMDBKey(key)
        key = ""
    }
}

/// Titel-Logos und die Disc beim Pausieren, jedes Teil einzeln wählbar. Oben zeigt eine Vorschau, wie es aussieht.
private struct LogoDiscSettings: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var model = model
        SignalSectionHeader("Einstellungen // Logos und Disc")

        LogoDiscPreview()

        SettingRow("Titel-Logos", detail: "Hilfe für Logos auf hellen oder unruhigen Bildern. Auto misst Logo und Hintergrund") {
            WideSegments(LogoStyle.allCases.map { ($0, $0.label) }, selection: $model.settings.logoStyle)
        }
        SettingRow("Stärke", detail: "Wie deutlich Schatten, Kontur, Schleier oder Glas wirken") {
            SignalSegments(LogoStrength.allCases.map { ($0, $0.label) }, selection: $model.settings.logoStrength)
        }
        SettingRow("Dunkle Logos aufhellen", detail: "Fast schwarze Logos auf dunklem Grund werden hell eingefärbt") {
            SignalSegments([(true, "AN"), (false, "AUS")], selection: $model.settings.logoTintDark)
        }
        SettingRow("Disc beim Pausieren", detail: "Hülle oben rechts, Ruhebild nach einer Weile oder Disc in der Mitte") {
            WideSegments(PauseDiscStyle.allCases.map { ($0, $0.label) }, selection: $model.settings.pauseDisc)
        }
        if model.settings.pauseDisc != .off {
            SettingRow("Aufdruck", detail: "Cover wie im Laden, silberne Datenseite oder der echte Scan von fanart.tv") {
                WideSegments(DiscPrint.allCases.map { ($0, $0.label) }, selection: $model.settings.discPrint)
            }
            SettingRow("Umdrehung", detail: "Eine Runde in \(model.settings.discSpeed.rawValue) Sekunden") {
                SignalSegments(DiscSpeed.allCases.map { ($0, $0.label) }, selection: $model.settings.discSpeed)
            }
            SettingRow("Hülle", detail: "Nach Quelle: schwarz bei 4K, blau bei Blu-ray") {
                WideSegments(DiscCaseColor.allCases.map { ($0, $0.label) }, selection: $model.settings.discCaseColor)
            }
            if model.settings.pauseDisc == .screensaver {
                SettingRow("Ruhebild nach", detail: "So lange bleibt die Bedienung in der Pause stehen") {
                    SignalSegments(ScreensaverDelay.allCases.map { ($0, $0.label) }, selection: $model.settings.screensaverDelay)
                }
            }
        }
        SettingRow("Angaben von Wikidata", detail: "Freigabe, Studio, Musik und Kamera, ohne Schlüssel") {
            SignalSegments([(true, "AN"), (false, "AUS")], selection: $model.settings.discWikidata)
        }
        FanartKeyRow()
    }
}

/// Viele Optionen in einer Zeile. Passt die Zeile nicht, lässt sie sich seitwärts schieben, statt die Wörter umzubrechen.
private struct WideSegments<Value: Hashable>: View {
    let options: [(Value, String)]
    @Binding var selection: Value

    init(_ options: [(Value, String)], selection: Binding<Value>) {
        self.options = options
        self._selection = selection
    }

    var body: some View {
        ViewThatFits(in: .horizontal) {
            SignalSegments(options, selection: $selection)
                .fixedSize(horizontal: true, vertical: false)
            ScrollView(.horizontal) {
                SignalSegments(options, selection: $selection)
                    .fixedSize(horizontal: true, vertical: false)
                    .padding(.vertical, 4)
            }
            .scrollIndicators(.hidden)
            .scrollClipDisabled()
        }
    }
}

/// Logo auf einem Szenenbild und Hülle mit Disc, beides mit den gewählten Einstellungen.
private struct LogoDiscPreview: View {
    @Environment(AppModel.self) private var model
    @State private var label: DiscLabel?

    private static let sample = DiscRequest(
        metaId: "tt15239678", isSeries: false, title: "Dune: Part Two", year: "2024", runtime: "167 min",
        cast: ["Timothée Chalamet", "Zendaya", "Rebecca Ferguson", "Javier Bardem"], directors: ["Denis Villeneuve"]
    )
    private static let backdrop = Metahub.url(.background, size: .medium, imdbID: "tt15239678")
    private static let logo = Metahub.url(.logo, size: .medium, imdbID: "tt15239678")

    var body: some View {
        let settings = model.settings
        ViewThatFits(in: .horizontal) {
            HStack(alignment: .center, spacing: Signal.pt(48)) {
                scene
                disc(settings)
                Spacer(minLength: 0)
            }
            VStack(alignment: .leading, spacing: Signal.pt(28)) {
                scene
                disc(settings)
            }
        }
        .padding(Signal.pt(26))
        .frame(maxWidth: .infinity, alignment: .leading)
        .signalPanel()
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("logo-disc-vorschau")
        .task { label = await model.discLabel(for: Self.sample) }
    }

    private var scene: some View {
        ZStack {
            Color.black
            AsyncImage(url: Self.backdrop) { phase in
                if case .success(let image) = phase { image.resizable().aspectRatio(contentMode: .fill) }
            }
            TitleLogo(
                title: "Dune: Part Two", urls: [Self.logo], maxWidth: max(150, Signal.pt(340)), maxHeight: max(50, Signal.pt(110)),
                alignment: .center, fontSize: 60, backdrop: Self.backdrop, region: CGRect(x: 0.2, y: 0.32, width: 0.6, height: 0.36)
            )
        }
        .frame(width: max(260, Signal.pt(560)), height: max(146, Signal.pt(315)))
        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
    }

    @ViewBuilder
    private func disc(_ settings: PlaybackSettings) -> some View {
        let shown = label ?? Self.sample.base
        VStack(alignment: .leading, spacing: Signal.pt(14)) {
            if settings.pauseDisc == .off {
                Text("DISC AUS")
                    .font(.signalMono(18, .medium))
                    .foregroundStyle(Signal.Palette.textMuted)
            } else {
                CaseWithDisc(
                    label: shown,
                    look: DiscLook(settings: settings, resolution: .uhd, dynamicRange: "HDR10"),
                    caseWidth: max(110, Signal.pt(220)), spinning: true, period: settings.discSpeed.seconds, reach: 0.6
                )
            }
            Text("ANGABEN · \(shown.sources.joined(separator: " · ").uppercased())")
                .font(.signalMono(14))
                .foregroundStyle(Signal.Palette.textMuted)
        }
    }
}

/// Eigener Schlüssel für fanart.tv: echte Disc-Scans für den Aufdruck „Echte Disc“.
private struct FanartKeyRow: View {
    @Environment(AppModel.self) private var model
    @State private var key = ""

    var body: some View {
        SettingRow(
            "Disc-Scans von fanart.tv",
            detail: model.fanartKey == nil
                ? "Optional · mit eigenem Schlüssel echte Disc-Aufdrucke, sonst das Cover"
                : "Aktiv · Filme bekommen den Scan ihrer Blu-ray"
        ) {
            if model.fanartKey != nil {
                Button("ENTFERNEN") { model.setFanartKey(nil) }
                    .buttonStyle(SignalButtonStyle())
            } else {
                HStack(spacing: Signal.Control.spacing) {
                    TextField("API-Schlüssel", text: $key)
                        .font(.signalMono(18))
                        .foregroundStyle(Signal.Palette.text)
                        .autocorrectionDisabled()
                        .onSubmit { save() }
                        #if os(iOS)
                        .textInputAutocapitalization(.never)
                        #endif
                        #if os(macOS)
                        .textFieldStyle(.plain)
                        #endif
                        #if !os(tvOS)
                        .padding(.horizontal, Signal.pt(26))
                        .frame(minWidth: 200, maxWidth: 360, minHeight: Signal.Control.fieldHeight)
                        .signalPanel()
                        #endif
                    Button("SICHERN") { save() }
                        .buttonStyle(SignalButtonStyle(.primary))
                        .disabled(key.trimmingCharacters(in: .whitespacesAndNewlines).count < 16)
                }
            }
        }
    }

    private func save() {
        model.setFanartKey(key)
        key = ""
    }
}

/// Spotify für das X-Ray: Songs aus dem Player landen in den eigenen Lieblingssongs.
private struct SpotifySettings: View {
    @State private var message: String?
    #if !os(tvOS)
    @Environment(\.webAuthenticationSession) private var webAuthenticationSession
    #endif

    var body: some View {
        @Bindable var spotify = SpotifyAccount.shared
        SignalSectionHeader("Einstellungen // X-Ray und Spotify")

        #if os(tvOS)
        SettingRow("Spotify", detail: "Im X-Ray zeigt jeder Song einen QR-Code. Scannen öffnet ihn in Spotify auf dem Handy.") {
            EmptyView()
        }
        #else
        if spotify.isConnected {
            SettingRow("Spotify", detail: "Verbunden. Ein Tipp im X-Ray legt den Song ab, Spotify bleibt zu.") {
                Button("TRENNEN") { spotify.disconnect() }
                    .buttonStyle(SignalButtonStyle())
            }
            SettingRow("Songs landen in", detail: "Die Playlist „Frames“ entsteht beim ersten Song, wie bei Shazam") {
                SignalSegments(
                    [(SpotifyDestination.playlist, "PLAYLIST FRAMES"), (SpotifyDestination.liked, "LIEBLINGSSONGS")],
                    selection: $spotify.destination
                )
            }
        } else {
            SettingRow("Spotify-Client-ID", detail: "Aus deiner App auf developer.spotify.com") {
                TextField("32 Zeichen", text: $spotify.clientId)
                    .font(.signalMono(18))
                    .foregroundStyle(Signal.Palette.text)
                    .autocorrectionDisabled()
                    .accessibilityIdentifier("spotify-client-id")
                    #if os(iOS)
                    .textInputAutocapitalization(.never)
                    #endif
                    #if os(macOS)
                    .textFieldStyle(.plain)
                    #endif
                    .padding(.horizontal, Signal.pt(26))
                    .frame(minWidth: 240, maxWidth: 420, minHeight: Signal.Control.fieldHeight)
                    .signalPanel()
            }
            SettingRow("Mit Spotify verbinden", detail: "Redirect-URI in der Spotify-App: \(SpotifyClient.redirectURI)") {
                Button(spotify.isConnecting ? "VERBINDET" : "VERBINDEN") {
                    Task { message = await spotify.connect(using: webAuthenticationSession) }
                }
                .buttonStyle(SignalButtonStyle(.primary))
                .disabled(spotify.isConnecting || !spotify.hasValidClientId)
            }
            Text(
                "Ohne Verbindung öffnet ein Song aus dem X-Ray die Suche in Spotify. Zum Verbinden auf developer.spotify.com "
                    + "eine App anlegen (Web API), die Redirect-URI oben eintragen und die Client-ID hier einfügen. "
                    + "Spotify verlangt dafür ein Premium-Konto."
            )
            .font(.signal(18))
            .foregroundStyle(Signal.Palette.textMuted)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, Signal.pt(26))
        }
        if let message {
            Text(message)
                .font(.signal(18, .medium))
                .foregroundStyle(Signal.Palette.danger)
                .padding(.horizontal, Signal.pt(26))
        }
        #endif
    }
}

/// Zeile mit Titel, Erklärung in Mono und dem Bedienelement rechts. Auf schmalen Geräten darunter.
private struct SettingRow<Control: View>: View {
    private let title: String
    private let detail: String
    private let control: Control

    init(_ title: String, detail: String, @ViewBuilder control: () -> Control) {
        self.title = title
        self.detail = detail
        self.control = control()
    }

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: Signal.pt(24)) {
                labels
                Spacer(minLength: Signal.pt(24))
                control
            }
            VStack(alignment: .leading, spacing: Signal.pt(18)) {
                labels
                control
            }
        }
        .padding(.horizontal, Signal.pt(26))
        .padding(.vertical, Signal.pt(18))
        .frame(maxWidth: .infinity, minHeight: max(64, Signal.pt(96)), alignment: .leading)
        .signalPanel()
    }

    private var labels: some View {
        VStack(alignment: .leading, spacing: Signal.pt(5)) {
            Text(title)
                .font(.signal(26, .semibold))
                .foregroundStyle(Signal.Palette.text)
            Text(detail.uppercased())
                .font(.signalMono(15))
                .foregroundStyle(Signal.Palette.textMuted)
                .lineLimit(2)
        }
    }
}
#endif
