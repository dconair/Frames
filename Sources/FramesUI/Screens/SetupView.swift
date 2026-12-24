#if canImport(SwiftUI)
import SwiftUI
import FramesCore

/// Die Schritte der Ersteinrichtung. Schritt 1 ist die Anmeldung bei Stremio (`LoginView`).
enum SetupStep: Int, CaseIterable, Identifiable {
    case realDebrid = 2, webtor, jellyfin, addons, check

    static let total = 6
    var id: Int { rawValue }

    static func eyebrow(_ number: Int) -> String {
        String(format: "Einrichtung // Schritt %02d von %02d", number, total)
    }

    var title: String {
        switch self {
        case .realDebrid: return "Real-Debrid verbinden"
        case .webtor: return "Webtor einrichten"
        case .jellyfin: return "Jellyfin verbinden"
        case .addons: return "Addons prüfen"
        case .check: return "Verbindung testen"
        }
    }

    var label: String {
        switch self {
        case .realDebrid: return "REAL-DEBRID"
        case .webtor: return "WEBTOR"
        case .jellyfin: return "JELLYFIN"
        case .addons: return "ADDONS"
        case .check: return "TEST"
        }
    }
}

/// Geführte Ersteinrichtung nach der Anmeldung: Real-Debrid, Webtor, Jellyfin, Addons, Verbindungstest.
/// Jeder Schritt lässt sich überspringen und später unter Einstellungen wieder öffnen.
struct SetupView: View {
    @Environment(AppModel.self) private var model
    @State private var step: SetupStep = .realDebrid

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Signal.pt(28)) {
                HStack(alignment: .center) {
                    FramesWordmark(size: 36)
                    Spacer(minLength: Signal.pt(20))
                    SetupProgress(step: step)
                }
                .padding(.bottom, Signal.pt(8))

                VStack(alignment: .leading, spacing: Signal.pt(10)) {
                    SignalEyebrow(SetupStep.eyebrow(step.rawValue))
                    Text(step.title)
                        .font(.signal(64, .bold))
                        .tracking(-0.04 * Signal.text(64))
                        .foregroundStyle(Signal.Palette.text)
                        .minimumScaleFactor(0.5)
                        .lineLimit(2)
                        .accessibilityIdentifier("einrichtung-titel")
                }

                Group {
                    switch step {
                    case .realDebrid: RealDebridStep()
                    case .webtor: WebtorStep()
                    case .jellyfin: JellyfinStep()
                    case .addons: AddonsStep()
                    case .check: CheckStep()
                    }
                }
                .id(step)
                .transition(.asymmetric(
                    insertion: .opacity.combined(with: .move(edge: .trailing)),
                    removal: .opacity
                ))

                footer
            }
            // Erst volle Breite, dann begrenzt: so bleibt jeder Schritt gleich breit, auch mit wenig Inhalt.
            .frame(maxWidth: .infinity, alignment: .leading)
            .frame(maxWidth: max(340, Signal.pt(1100)), alignment: .leading)
            .padding(.horizontal, PageInsets.horizontal)
            .padding(.vertical, Signal.pt(72))
            .frame(maxWidth: .infinity)
        }
        .scrollIndicators(.hidden)
        .animation(Signal.Motion.sheet, value: step)
    }

    private var isDone: Bool {
        switch step {
        case .realDebrid: return model.isRealDebridConnected
        case .webtor: return model.addons.contains { Webtor.isWebtor($0) && Webtor.isSignedIn($0) }
        case .jellyfin: return model.isJellyfinConnected
        case .addons, .check: return true
        }
    }

    private var footer: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: Signal.pt(14)) { footerButtons }
            VStack(alignment: .leading, spacing: Signal.pt(12)) { footerButtons }
        }
        .padding(.top, Signal.pt(12))
        #if os(tvOS) || os(macOS)
        .focusSection()
        #endif
    }

    @ViewBuilder
    private var footerButtons: some View {
        if let previous = SetupStep(rawValue: step.rawValue - 1) {
            Button("ZURÜCK") { step = previous }
                .buttonStyle(SignalButtonStyle())
        }
        Spacer(minLength: 0)
        if let next = SetupStep(rawValue: step.rawValue + 1) {
            if !isDone {
                Button("ÜBERSPRINGEN") { step = next }
                    .buttonStyle(SignalButtonStyle())
                    .accessibilityIdentifier("einrichtung-ueberspringen")
            }
            Button("WEITER") { step = next }
                .buttonStyle(SignalButtonStyle(isDone ? .primary : .secondary))
                .accessibilityIdentifier("einrichtung-weiter")
        } else {
            Button("FERTIG · LOS GEHT'S") { model.finishSetup() }
                .buttonStyle(SignalButtonStyle(.primary))
                .accessibilityIdentifier("einrichtung-fertig")
                .setupPrimaryFocus()
        }
    }
}

/// Ein Strich je Schritt oben rechts: erledigt, aktuell, offen.
private struct SetupProgress: View {
    let step: SetupStep

    var body: some View {
        HStack(spacing: Signal.pt(8)) {
            ForEach(1...SetupStep.total, id: \.self) { number in
                Capsule()
                    .fill(number <= step.rawValue ? Signal.Palette.lime : Signal.Palette.line)
                    .frame(width: number == step.rawValue ? Signal.pt(44) : Signal.pt(22), height: 4)
            }
        }
        .animation(Signal.Motion.select, value: step)
        .accessibilityLabel("Schritt \(step.rawValue) von \(SetupStep.total)")
    }
}

// MARK: Gemeinsame Teile

/// Am Fernseher landet der Fokus beim Öffnen eines Schritts auf dessen Haupttaste,
/// statt dort zu bleiben, wo die Taste „Weiter“ des vorigen Schritts war.
private struct PrimaryFocus: ViewModifier {
    @FocusState private var isFocused: Bool

    func body(content: Content) -> some View {
        content
            .focused($isFocused)
            #if os(tvOS)
            .task {
                try? await Task.sleep(for: .milliseconds(300))
                isFocused = true
            }
            #endif
    }
}

private extension View {
    func setupPrimaryFocus() -> some View { modifier(PrimaryFocus()) }
}

/// Erklärender Absatz in der Grundschrift.
private struct SetupText: View {
    let text: String
    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text)
            .font(.signal(22))
            .foregroundStyle(Signal.Palette.textSoft)
            .fixedSize(horizontal: false, vertical: true)
    }
}

/// Zeile mit Punkt und Zustand, etwa „VERBUNDEN · frames · PREMIUM NOCH 87 TAGE“.
private struct StatusLine: View {
    let text: String
    let color: Color
    var identifier: String? = nil

    var body: some View {
        HStack(spacing: Signal.pt(10)) {
            Circle().fill(color).frame(width: 9, height: 9)
            Text(text.uppercased())
                .font(.signalMono(16, .bold))
                .foregroundStyle(color)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier(identifier ?? "")
        }
    }
}

/// Eingabefeld im Stil der App, wie bei den Addons.
private struct SetupField: View {
    let placeholder: String
    @Binding var text: String
    var identifier: String
    var onSubmit: () -> Void

    var body: some View {
        TextField(placeholder, text: $text)
            .font(.signalMono(18))
            .signalFieldText()
            .autocorrectionDisabled()
            .submitLabel(.done)
            .onSubmit(onSubmit)
            .accessibilityIdentifier(identifier)
            #if !os(macOS)
            .textInputAutocapitalization(.never)
            #endif
            #if os(macOS)
            .textFieldStyle(.plain)
            #endif
            #if !os(tvOS)
            .padding(.horizontal, Signal.pt(26))
            .frame(minWidth: 220, minHeight: Signal.Control.fieldHeight)
            .signalPanel()
            #endif
    }
}

/// QR-Code für eine Adresse, damit man sie am Fernseher mit dem Handy öffnen kann.
private struct SetupQR: View {
    let url: URL
    var size: CGFloat = 220

    var body: some View {
        if let image = QRCode.image(for: url.absoluteString) {
            Image(decorative: image, scale: 1)
                .interpolation(.none)
                .resizable()
                .frame(width: Signal.pt(size), height: Signal.pt(size))
                .padding(Signal.pt(12))
                .background(Color.white, in: RoundedRectangle(cornerRadius: 8))
                .accessibilityLabel("QR-Code für \(url.host ?? "")")
        }
    }
}

// MARK: Schritt 2: Real-Debrid

private struct RealDebridStep: View {
    @Environment(AppModel.self) private var model
    #if !os(tvOS)
    @Environment(\.openURL) private var openURL
    #endif
    @State private var code: RealDebridDeviceCode?
    @State private var isRequesting = false
    @State private var message: (text: String, isError: Bool)?
    @State private var showsTokenField = false
    @State private var token = ""

    var body: some View {
        VStack(alignment: .leading, spacing: Signal.pt(22)) {
            SetupText("Real-Debrid holt Torrents auf seinen eigenen Servern und gibt Frames einen normalen Link zur Datei. "
                + "Auf deinem Gerät läuft kein Torrent. Mit Real-Debrid spielt Frames auch Torrents aus Addons wie Torrentio ab, "
                + "ohne dass dein Schlüssel in einer Addon-Adresse landet.")

            if model.isRealDebridConnected {
                connected
            } else if let code {
                pending(code)
            } else {
                choices
            }

            // Erfolg zeigt schon die Tafel oben, darunter stehen nur Fehler.
            if let message, message.isError || !model.isRealDebridConnected {
                StatusLine(text: message.text, color: message.isError ? Signal.Palette.danger : Signal.Palette.lime, identifier: "realdebrid-meldung")
            }
        }
        .task(id: code?.deviceCode) { await poll() }
    }

    private var connected: some View {
        VStack(alignment: .leading, spacing: Signal.pt(16)) {
            StatusLine(text: connectedText, color: Signal.Palette.lime, identifier: "realdebrid-status")
            Button("TRENNEN") {
                model.disconnectRealDebrid()
                message = nil
            }
            .buttonStyle(SignalButtonStyle())
        }
        .padding(Signal.pt(26))
        .frame(maxWidth: .infinity, alignment: .leading)
        .signalPanel(active: true)
    }

    private var connectedText: String {
        guard let user = model.realDebridUser else { return "Verbunden" }
        var parts = ["Verbunden", user.username]
        if let days = user.premiumDaysLeft() { parts.append("Premium noch \(days) Tage") }
        else if !user.isPremium { parts.append("kein Premium") }
        return parts.joined(separator: " · ")
    }

    private var choices: some View {
        VStack(alignment: .leading, spacing: Signal.pt(16)) {
            Button(isRequesting ? "CODE WIRD ANGEFORDERT" : "MIT CODE VERBINDEN") { requestCode() }
                .buttonStyle(SignalButtonStyle(.primary))
                .disabled(isRequesting)
                .accessibilityIdentifier("realdebrid-code")
                .setupPrimaryFocus()
            #if !os(tvOS)
            // Am Fernseher ist Abtippen mühsam, dort reicht der Code.
            if showsTokenField {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: Signal.pt(14)) { tokenField; tokenButton }
                    VStack(alignment: .leading, spacing: Signal.pt(14)) { tokenField; tokenButton }
                }
            } else {
                Button("ODER API-SCHLÜSSEL EINFÜGEN") { showsTokenField = true }
                    .buttonStyle(SignalButtonStyle())
            }
            #endif
        }
    }

    private var tokenField: some View {
        SetupField(placeholder: "API-Schlüssel von real-debrid.com/apitoken", text: $token, identifier: "realdebrid-schluessel") {
            useToken()
        }
    }

    private var tokenButton: some View {
        Button("PRÜFEN") { useToken() }
            .buttonStyle(SignalButtonStyle(.primary))
            .disabled(token.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || isRequesting)
    }

    private func pending(_ code: RealDebridDeviceCode) -> some View {
        ViewThatFits(in: .horizontal) {
            HStack(alignment: .center, spacing: Signal.pt(40)) {
                codeText(code)
                SetupQR(url: code.verificationURL)
            }
            VStack(alignment: .leading, spacing: Signal.pt(20)) {
                codeText(code)
            }
        }
        .padding(Signal.pt(26))
        .frame(maxWidth: .infinity, alignment: .leading)
        .signalPanel(active: true)
    }

    private func codeText(_ code: RealDebridDeviceCode) -> some View {
        VStack(alignment: .leading, spacing: Signal.pt(14)) {
            Text("ÖFFNE \(code.verificationURL.host ?? "real-debrid.com")\(code.verificationURL.path) UND GIB EIN:")
                .font(.signalMono(16, .bold))
                .foregroundStyle(Signal.Palette.textMuted)
            Text(code.userCode)
                .font(.signalMono(64, .bold))
                .tracking(6)
                .foregroundStyle(Signal.Palette.lime)
                .accessibilityIdentifier("realdebrid-geraetecode")
            HStack(spacing: Signal.pt(12)) {
                ProgressView().tint(Signal.Palette.lime)
                Text("WARTET AUF BESTÄTIGUNG")
                    .font(.signalMono(15))
                    .foregroundStyle(Signal.Palette.textMuted)
            }
            #if !os(tvOS)
            Button("SEITE ÖFFNEN") { openURL(code.verificationURL) }
                .buttonStyle(SignalButtonStyle())
            #endif
            Button("ABBRECHEN") { self.code = nil }
                .buttonStyle(SignalButtonStyle())
        }
    }

    private func requestCode() {
        isRequesting = true
        message = nil
        Task {
            do {
                code = try await model.realDebridAuth.requestDeviceCode()
            } catch {
                message = (Self.describe(error), true)
            }
            isRequesting = false
        }
    }

    /// Fragt im vorgegebenen Abstand nach, bis der Code bestätigt oder abgelaufen ist.
    private func poll() async {
        guard let code else { return }
        let auth = model.realDebridAuth
        while !Task.isCancelled {
            try? await Task.sleep(for: .seconds(code.interval))
            if Task.isCancelled { return }
            do {
                let credentials = try await auth.poll(code)
                let user = try await model.connectRealDebrid(credentials)
                self.code = nil
                message = ("Verbunden als \(user.username)", false)
                return
            } catch RealDebridError.authorizationPending {
                continue
            } catch {
                self.code = nil
                message = (Self.describe(error), true)
                return
            }
        }
    }

    private func useToken() {
        let value = token.trimmingCharacters(in: .whitespacesAndNewlines)
        guard RealDebridCredentials.looksLikeAPIToken(value) else {
            message = ("Das sieht nicht nach einem API-Schlüssel aus. Er steht auf real-debrid.com/apitoken.", true)
            return
        }
        isRequesting = true
        message = nil
        Task {
            do {
                let user = try await model.connectRealDebrid(.apiToken(value))
                token = ""
                showsTokenField = false
                message = ("Verbunden als \(user.username)", false)
            } catch {
                message = (Self.describe(error), true)
            }
            isRequesting = false
        }
    }

    private static func describe(_ error: Error) -> String {
        if let error = error as? LocalizedError, let text = error.errorDescription { return text }
        return "Real-Debrid ist gerade nicht erreichbar."
    }
}

// MARK: Schritt 3: Webtor

private struct WebtorStep: View {
    @Environment(AppModel.self) private var model
    @State private var address = TestHooks.demoWebtorAddress
    @State private var isInstalling = false
    @State private var message: (text: String, isError: Bool)?

    private var webtor: InstalledAddon? { model.addons.first(where: Webtor.isWebtor) }

    var body: some View {
        VStack(alignment: .leading, spacing: Signal.pt(22)) {
            SetupText("Webtor ist WebTorrent in der Cloud: Es lädt Torrents auf seinen Servern und streamt die Datei zu Frames. "
                + "Auf deinem Gerät läuft auch hier kein Torrent. Webtor ist optional und ergänzt Real-Debrid. "
                + "Was Webtor selbst ausliefert, braucht einen bezahlten Webtor-Tarif.")

            if let webtor, Webtor.isSignedIn(webtor) {
                StatusLine(text: "Verbunden · Addon im Stremio-Konto", color: Signal.Palette.lime, identifier: "webtor-status")
                    .padding(Signal.pt(26))
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .signalPanel(active: true)
            } else {
                if webtor != nil {
                    StatusLine(text: "Installiert, aber ohne persönliche Adresse", color: Signal.Palette.danger)
                }
                ViewThatFits(in: .horizontal) {
                    HStack(alignment: .top, spacing: Signal.pt(32)) {
                        steps
                        SetupQR(url: URL(string: "https://webtor.io")!, size: 180)
                    }
                    steps
                }
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: Signal.pt(14)) { field; button }
                    VStack(alignment: .leading, spacing: Signal.pt(14)) { field; button }
                }
            }

            if let message {
                StatusLine(text: message.text, color: message.isError ? Signal.Palette.danger : Signal.Palette.lime, identifier: "webtor-meldung")
            }
        }
    }

    private var steps: some View {
        VStack(alignment: .leading, spacing: Signal.pt(10)) {
            ForEach(Array([
                "Auf webtor.io anmelden",
                "Im Profil unter Stremio „Generate addon URL“ wählen",
                "Die Adresse kopieren und hier einfügen",
            ].enumerated()), id: \.offset) { index, text in
                HStack(alignment: .firstTextBaseline, spacing: Signal.pt(14)) {
                    Text(String(format: "%02d", index + 1))
                        .font(.signalMono(16, .bold))
                        .foregroundStyle(Signal.Palette.lime)
                    Text(text)
                        .font(.signal(21))
                        .foregroundStyle(Signal.Palette.text)
                }
            }
            Text("DIE ADRESSE GILT NUR FÜR DEIN KONTO. BEHANDLE SIE WIE EIN PASSWORT.")
                .font(.signalMono(14))
                .foregroundStyle(Signal.Palette.textMuted)
                .padding(.top, Signal.pt(6))
        }
    }

    private var field: some View {
        SetupField(placeholder: "https://webtor.io/token/…/manifest.json", text: $address, identifier: "webtor-adresse") { install() }
    }

    private var button: some View {
        Button(isInstalling ? "WIRD GEPRÜFT" : "PRÜFEN & HINZUFÜGEN") { install() }
            .buttonStyle(SignalButtonStyle(.primary))
            .disabled(isInstalling || address.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            .accessibilityIdentifier("webtor-hinzufuegen")
            .setupPrimaryFocus()
    }

    private func install() {
        guard !isInstalling else { return }
        if let url = AddonAddress.normalize(address), url.host?.lowercased().hasSuffix("webtor.io") == true,
           !url.path.contains("/token/") {
            message = ("Das ist die allgemeine Adresse. Nimm die persönliche aus deinem Webtor-Profil.", true)
            return
        }
        isInstalling = true
        message = nil
        Task {
            switch await model.installAddon(address: address) {
            case .success(let name):
                address = ""
                message = ("\(name) ist im Stremio-Konto installiert", false)
            case .failure(let failure):
                message = (failure.message, true)
            }
            isInstalling = false
        }
    }
}

// MARK: Schritt 4: Jellyfin

/// Der eigene Medienserver als dritte Quelle. Adresse eingeben, dann Quick Connect (Code in einer
/// angemeldeten Jellyfin-App bestätigen) oder Benutzername und Passwort.
private struct JellyfinStep: View {
    @Environment(AppModel.self) private var model
    @State private var address = TestHooks.demoJellyfinAddress
    @State private var serverName: String?
    @State private var code: JellyfinQuickConnect?
    @State private var username = ""
    @State private var password = ""
    @State private var showsPassword = false
    @State private var isWorking = false
    @State private var message: (text: String, isError: Bool)?

    var body: some View {
        VStack(alignment: .leading, spacing: Signal.pt(22)) {
            SetupText("Hast du einen eigenen Jellyfin-Server, holt Frames deine Filme und Serien direkt von dort: "
                + "„Weiter ansehen“ und Neues erscheinen auf Home, und bei jedem Titel steht deine eigene Datei ganz oben "
                + "in der Quellenliste. Logos und Hintergründe des Servers nutzt Frames mit. Optional.")

            if let server = model.jellyfin {
                connected(server)
            } else if let code {
                pending(code)
            } else if serverName != nil {
                signIn
            } else {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: Signal.pt(14)) { addressField; findButton }
                    VStack(alignment: .leading, spacing: Signal.pt(14)) { addressField; findButton }
                }
                Text("ZUM BEISPIEL 192.168.1.20:8096 ODER HTTPS://JELLYFIN.DEINE-DOMAIN.DE")
                    .font(.signalMono(14))
                    .foregroundStyle(Signal.Palette.textMuted)
            }

            if let message, message.isError || !model.isJellyfinConnected {
                StatusLine(text: message.text, color: message.isError ? Signal.Palette.danger : Signal.Palette.lime, identifier: "jellyfin-meldung")
            }
        }
        .task(id: code?.secret) { await poll() }
    }

    private var addressField: some View {
        SetupField(placeholder: "Adresse deines Jellyfin-Servers", text: $address, identifier: "jellyfin-adresse") { find() }
    }

    private var findButton: some View {
        Button(isWorking ? "WIRD GESUCHT" : "SERVER SUCHEN") { find() }
            .buttonStyle(SignalButtonStyle(.primary))
            .disabled(isWorking || address.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            .accessibilityIdentifier("jellyfin-suchen")
            .setupPrimaryFocus()
    }

    private var signIn: some View {
        VStack(alignment: .leading, spacing: Signal.pt(16)) {
            StatusLine(text: "Gefunden · \(serverName ?? "")", color: Signal.Palette.lime, identifier: "jellyfin-gefunden")
            Button(isWorking ? "CODE WIRD ANGEFORDERT" : "MIT QUICK CONNECT ANMELDEN") { startQuickConnect() }
                .buttonStyle(SignalButtonStyle(.primary))
                .disabled(isWorking)
                .accessibilityIdentifier("jellyfin-quickconnect")
                .setupPrimaryFocus()
            if showsPassword {
                SetupField(placeholder: "Benutzername", text: $username, identifier: "jellyfin-benutzer") {}
                SecureField("Passwort", text: $password)
                    .font(.signalMono(18))
                    .signalFieldText()
                    .onSubmit { signInWithPassword() }
                    #if os(macOS)
                    .textFieldStyle(.plain)
                    #endif
                    #if !os(tvOS)
                    .padding(.horizontal, Signal.pt(26))
                    .frame(minWidth: 220, minHeight: Signal.Control.fieldHeight)
                    .signalPanel()
                    #endif
                Button("ANMELDEN") { signInWithPassword() }
                    .buttonStyle(SignalButtonStyle(.primary))
                    .disabled(isWorking || username.isEmpty)
            } else {
                Button("ODER MIT PASSWORT") { showsPassword = true }
                    .buttonStyle(SignalButtonStyle())
            }
            Button("ANDERE ADRESSE") {
                serverName = nil
                message = nil
            }
            .buttonStyle(SignalButtonStyle())
        }
        .padding(Signal.pt(26))
        .frame(maxWidth: .infinity, alignment: .leading)
        .signalPanel()
    }

    private func pending(_ code: JellyfinQuickConnect) -> some View {
        VStack(alignment: .leading, spacing: Signal.pt(14)) {
            Text("ÖFFNE JELLYFIN AUF HANDY ODER COMPUTER › PROFIL › QUICK CONNECT UND GIB EIN:")
                .font(.signalMono(16, .bold))
                .foregroundStyle(Signal.Palette.textMuted)
                .fixedSize(horizontal: false, vertical: true)
            Text(code.code)
                .font(.signalMono(64, .bold))
                .tracking(8)
                .foregroundStyle(Signal.Palette.lime)
                .accessibilityIdentifier("jellyfin-code")
            HStack(spacing: Signal.pt(12)) {
                ProgressView().tint(Signal.Palette.lime)
                Text("WARTET AUF BESTÄTIGUNG")
                    .font(.signalMono(15))
                    .foregroundStyle(Signal.Palette.textMuted)
            }
            Button("ABBRECHEN") { self.code = nil }
                .buttonStyle(SignalButtonStyle())
        }
        .padding(Signal.pt(26))
        .frame(maxWidth: .infinity, alignment: .leading)
        .signalPanel(active: true)
    }

    private func connected(_ server: JellyfinServer) -> some View {
        VStack(alignment: .leading, spacing: Signal.pt(16)) {
            StatusLine(
                text: "Verbunden · \(server.serverName) · \(server.userName)", color: Signal.Palette.lime, identifier: "jellyfin-status"
            )
            Text(server.url.absoluteString.uppercased())
                .font(.signalMono(15))
                .foregroundStyle(Signal.Palette.textMuted)
            Button("TRENNEN") {
                model.disconnectJellyfin()
                serverName = nil
                message = nil
            }
            .buttonStyle(SignalButtonStyle())
        }
        .padding(Signal.pt(26))
        .frame(maxWidth: .infinity, alignment: .leading)
        .signalPanel(active: true)
    }

    private func find() {
        guard !isWorking else { return }
        guard let auth = model.jellyfinAuth(address: address) else {
            message = ("Das ist keine Adresse. Gib Rechnername oder IP mit Port ein, etwa 192.168.1.20:8096.", true)
            return
        }
        isWorking = true
        message = nil
        Task {
            do {
                let info = try await auth.publicInfo()
                withAnimation(Signal.Motion.sheet) { serverName = info.serverName }
            } catch {
                message = (Self.describe(error), true)
            }
            isWorking = false
        }
    }

    private func startQuickConnect() {
        guard let auth = model.jellyfinAuth(address: address) else { return }
        isWorking = true
        message = nil
        Task {
            do {
                code = try await auth.initiateQuickConnect()
            } catch {
                message = (Self.describe(error), true)
            }
            isWorking = false
        }
    }

    private func poll() async {
        guard let code, let auth = model.jellyfinAuth(address: address) else { return }
        while !Task.isCancelled {
            try? await Task.sleep(for: .seconds(2))
            if Task.isCancelled { return }
            do {
                let server = try await auth.pollQuickConnect(code)
                await model.connectJellyfin(server)
                self.code = nil
                message = ("Verbunden mit \(server.serverName)", false)
                return
            } catch JellyfinError.quickConnectPending {
                continue
            } catch {
                self.code = nil
                message = (Self.describe(error), true)
                return
            }
        }
    }

    private func signInWithPassword() {
        guard let auth = model.jellyfinAuth(address: address), !isWorking else { return }
        isWorking = true
        message = nil
        Task {
            do {
                let server = try await auth.signIn(username: username, password: password)
                password = ""
                await model.connectJellyfin(server)
                message = ("Verbunden mit \(server.serverName)", false)
            } catch {
                message = (Self.describe(error), true)
            }
            isWorking = false
        }
    }

    private static func describe(_ error: Error) -> String {
        if let error = error as? JellyfinError, let text = error.errorDescription { return text }
        if let failure = error as? FramesError, case .network = failure { return JellyfinError.notJellyfin.errorDescription ?? "" }
        return (error as? LocalizedError)?.errorDescription ?? "Der Server ist gerade nicht erreichbar."
    }
}

// MARK: Schritt 5: Addons

private struct AddonsStep: View {
    @Environment(AppModel.self) private var model
    @State private var address = ""
    @State private var isInstalling = false
    @State private var message: (text: String, isError: Bool)?

    private var streaming: [InstalledAddon] {
        model.addons.filter { $0.manifest.resources.contains { $0.name == "stream" } }
    }

    private var hasTorrentio: Bool {
        model.addons.contains { $0.transportURL.host?.lowercased().contains("torrentio") == true }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Signal.pt(22)) {
            SetupText("Addons liefern Kataloge und Quellen. Sie liegen in deinem Stremio-Konto und gelten damit auf allen Geräten. "
                + "Für Streams braucht es mindestens ein Addon, das Quellen liefert.")

            if model.isRealDebridConnected && !hasTorrentio {
                suggestion
            }

            VStack(alignment: .leading, spacing: Signal.pt(10)) {
                HStack(spacing: Signal.pt(20)) {
                    Text("IM KONTO")
                        .font(.signalMono(17, .bold))
                        .tracking(1.2)
                        .foregroundStyle(Signal.Palette.text)
                        .fixedSize()
                    Rectangle().fill(Signal.Palette.line).frame(height: 1)
                    Text("\(streaming.count) MIT STREAMS · \(model.addons.count) GESAMT")
                        .font(.signalMono(15))
                        .foregroundStyle(streaming.isEmpty ? Signal.Palette.danger : Signal.Palette.textMuted)
                        .fixedSize()
                        .accessibilityIdentifier("addons-stand")
                }
                if model.addons.isEmpty {
                    SignalNotice(model.isBusy ? "Addons werden geladen" : "Keine Addons", isLoading: model.isBusy)
                }
                ForEach(model.addons) { addon in
                    AddonRow(addon: addon)
                }
            }

            ViewThatFits(in: .horizontal) {
                HStack(spacing: Signal.pt(14)) { field; button }
                VStack(alignment: .leading, spacing: Signal.pt(14)) { field; button }
            }

            if let message {
                StatusLine(text: message.text, color: message.isError ? Signal.Palette.danger : Signal.Palette.lime, identifier: "addons-meldung")
            }
        }
        .task { if model.addons.isEmpty { await model.refresh() } }
    }

    private var suggestion: some View {
        VStack(alignment: .leading, spacing: Signal.pt(14)) {
            SignalEyebrow("Vorschlag")
            Text("Torrentio")
                .font(.signal(30, .semibold))
                .foregroundStyle(Signal.Palette.text)
            Text("Liefert Torrents zu Filmen und Serien. Frames holt sie über dein Real-Debrid ab, ohne Schlüssel in der Addon-Adresse.")
                .font(.signal(20))
                .foregroundStyle(Signal.Palette.textSoft)
                .fixedSize(horizontal: false, vertical: true)
            Button(isInstalling ? "WIRD HINZUGEFÜGT" : "TORRENTIO HINZUFÜGEN") {
                install(RecommendedAddon.torrentio.absoluteString)
            }
            .buttonStyle(SignalButtonStyle(.primary))
            .disabled(isInstalling)
            .accessibilityIdentifier("torrentio-hinzufuegen")
            .setupPrimaryFocus()
        }
        .padding(Signal.pt(26))
        .frame(maxWidth: .infinity, alignment: .leading)
        .signalPanel(active: true)
    }

    private var field: some View {
        SetupField(placeholder: "Weitere Addon-Adresse …/manifest.json", text: $address, identifier: "addon-adresse") {
            install(address)
        }
    }

    private var button: some View {
        Button("HINZUFÜGEN") { install(address) }
            .buttonStyle(SignalButtonStyle())
            .disabled(isInstalling || address.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
    }

    private func install(_ text: String) {
        guard !isInstalling else { return }
        isInstalling = true
        message = nil
        Task {
            switch await model.installAddon(address: text) {
            case .success(let name):
                if text == address { address = "" }
                message = ("\(name) ist installiert", false)
            case .failure(let failure):
                message = (failure.message, true)
            }
            isInstalling = false
        }
    }
}

// MARK: Schritt 6: Verbindungstest

private struct CheckStep: View {
    @Environment(AppModel.self) private var model
    @State private var items: [ConnectionCheckItem] = []
    @State private var isRunning = false
    @State private var run = 0

    private static let pending = [
        "Stremio-Konto", "Stream-Addons", "Real-Debrid", "Webtor (WebTorrent in der Cloud)", "Jellyfin", "Testabfrage „Inception“",
    ]

    var body: some View {
        VStack(alignment: .leading, spacing: Signal.pt(16)) {
            SetupText("Frames prüft jetzt jede Verbindung und fragt zum Schluss echte Quellen für einen bekannten Film ab.")

            ForEach(Array(Self.pending.enumerated()), id: \.offset) { index, title in
                if index < items.count {
                    CheckRow(item: items[index])
                        .transition(.opacity.combined(with: .move(edge: .bottom)))
                } else {
                    CheckRow(item: ConnectionCheckItem(id: title, title: title, detail: isRunning && index == items.count ? "Wird geprüft" : "Wartet", state: .skipped),
                             isRunning: isRunning && index == items.count)
                }
            }

            if !isRunning, !items.isEmpty {
                Text(summary.uppercased())
                    .font(.signalMono(16, .bold))
                    .foregroundStyle(items.contains { $0.state == .failed } ? Signal.Palette.danger : Signal.Palette.lime)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("test-ergebnis")
                Button("ERNEUT TESTEN") { run += 1 }
                    .buttonStyle(SignalButtonStyle())
            }
        }
        .animation(Signal.Motion.sheet, value: items)
        .task(id: run) { await check() }
    }

    private var summary: String {
        let failed = items.filter { $0.state == .failed }.count
        let warnings = items.filter { $0.state == .warning }.count
        if failed > 0 { return "\(failed) \(failed == 1 ? "Prüfung" : "Prüfungen") fehlgeschlagen · du kannst trotzdem starten und es später unter Einstellungen erneut testen" }
        if warnings > 0 { return "Alles verbunden, \(warnings) \(warnings == 1 ? "Hinweis" : "Hinweise")" }
        return "Alles verbunden. Viel Spaß mit Frames."
    }

    private func check() async {
        isRunning = true
        items = []
        let check = model.connectionCheck
        let (stremio, addons) = await check.stremio(authKey: model.session?.authKey)
        items.append(stremio)
        let list = addons.isEmpty ? model.addons : addons
        items.append(await check.addons(list))
        items.append(await check.realDebrid(model.realDebrid))
        items.append(await check.webtor(list))
        items.append(await jellyfinCheck())
        items.append(await check.sources(list, debrid: model.isRealDebridConnected))
        isRunning = false
    }
}

extension CheckStep {
    /// Jellyfin ist optional: ohne Server „übersprungen“, sonst eine kleine Anfrage an die Bibliothek.
    fileprivate func jellyfinCheck() async -> ConnectionCheckItem {
        guard let client = model.jellyfinClient else {
            return ConnectionCheckItem(id: "jellyfin", title: "Jellyfin", detail: "Nicht verbunden, optional", state: .skipped)
        }
        do {
            let resume = try await client.resume(limit: 5)
            return ConnectionCheckItem(
                id: "jellyfin", title: "Jellyfin",
                detail: "\(client.server.serverName) erreichbar · \(resume.count) angefangen", state: .ok
            )
        } catch {
            return ConnectionCheckItem(
                id: "jellyfin", title: "Jellyfin",
                detail: (error as? LocalizedError)?.errorDescription ?? "Nicht erreichbar", state: .failed
            )
        }
    }
}

private struct CheckRow: View {
    let item: ConnectionCheckItem
    var isRunning = false

    private var symbol: (String, Color) {
        switch item.state {
        case .ok: return ("✓", Signal.Palette.lime)
        case .warning: return ("!", Color(hex: 0xF2C14E))
        case .failed: return ("✕", Signal.Palette.danger)
        case .skipped: return ("–", Signal.Palette.textMuted)
        }
    }

    var body: some View {
        HStack(spacing: Signal.pt(20)) {
            ZStack {
                if isRunning {
                    ProgressView().tint(Signal.Palette.lime)
                } else {
                    Text(symbol.0)
                        .font(.signalMono(22, .bold))
                        .foregroundStyle(symbol.1)
                }
            }
            .frame(width: max(32, Signal.pt(44)))
            VStack(alignment: .leading, spacing: Signal.pt(4)) {
                Text(item.title)
                    .font(.signal(24, .semibold))
                    .foregroundStyle(Signal.Palette.text)
                Text(item.detail.uppercased())
                    .font(.signalMono(15))
                    .foregroundStyle(item.state == .failed ? Signal.Palette.danger : Signal.Palette.textMuted)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, Signal.pt(24))
        .padding(.vertical, Signal.pt(16))
        .frame(maxWidth: .infinity, minHeight: max(56, Signal.pt(88)), alignment: .leading)
        .signalPanel(active: item.state == .ok)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("test-\(item.id)")
    }
}
#endif
