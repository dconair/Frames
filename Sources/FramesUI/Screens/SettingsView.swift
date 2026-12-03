#if canImport(SwiftUI)
import SwiftUI
import FramesCore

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
