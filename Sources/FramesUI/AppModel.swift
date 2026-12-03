#if canImport(SwiftUI)
import SwiftUI
import FramesCore
#if os(tvOS)
import TVServices
#endif

/// Zustand der ganzen App: Anmeldung, Addons, Bibliothek, Einstellungen.
@MainActor
@Observable
public final class AppModel {
    public enum Phase: Equatable {
        /// `setup` ist die geführte Ersteinrichtung nach der Anmeldung: Real-Debrid, Webtor, Addons, Test.
        case launching, loggedOut, setup, ready
    }

    public private(set) var phase: Phase = .launching
    public private(set) var session: AuthSession?
    public private(set) var addons: [InstalledAddon] = []
    public private(set) var library: [LibraryItem] = []
    public private(set) var isBusy = false
    public private(set) var lastSync: Date?
    public var errorMessage: String?
    /// Solange der Player läuft, gehört ihm der ganze Bildschirm: Seitenleiste und untere Leiste weichen.
    public var isPlayerActive = false
    public var settings: PlaybackSettings
    /// Ein Titel, den ein Link von außen öffnen soll, etwa aus dem Top Shelf auf dem Apple TV.
    var deepLink: DeepLinkTarget?

    /// Real-Debrid, wenn verbunden. Daran hängt, ob Torrents aus den Addons abspielbar sind.
    public private(set) var realDebrid: RealDebridAccount?
    /// Konto und Premium-Stand, wie Real-Debrid sie zuletzt gemeldet hat.
    public private(set) var realDebridUser: RealDebridUser?

    public let content: ContentService
    /// Alle Anfragen der App laufen hierüber. In der Vorführung der Einrichtung antwortet ein Testdienst.
    let http: any HTTPTransport
    private let api: StremioAPI
    private let store: SessionStore
    /// In der Vorführung bleibt nichts im Schlüsselbund liegen.
    private var persists: Bool { !TestHooks.setupDemo }
    /// Nur in den automatischen Tests: ohne Konto, mit Stremios Grundausstattung an Addons.
    private var isGuest = false

    public convenience init() {
        let http = TestHooks.transport
        self.init(http: http, api: StremioAPI(http: http), content: ContentService(client: AddonClient(http: http)))
    }

    public init(
        http: any HTTPTransport,
        api: StremioAPI = StremioAPI(),
        content: ContentService = ContentService(),
        store: SessionStore = SessionStore()
    ) {
        self.http = http
        self.api = api
        self.content = content
        self.store = store
        self.settings = store.loadSettings()
        if TestHooks.playsEpisodes {
            settings.introSkip = TestHooks.autoSkip ? .automatic : .showButton
        }
    }

    /// Beim Start: gespeicherte Sitzung wieder aufnehmen und Addons laden.
    public func start() async {
        guard phase == .launching else { return }
        if TestHooks.isGuest {
            isGuest = true
            phase = .ready
            await refresh()
            return
        }
        if TestHooks.setupDemo {
            phase = .loggedOut
            return
        }
        if let saved = store.loadRealDebrid() {
            attachRealDebrid(saved)
        }
        if let login = TestHooks.login {
            phase = .loggedOut
            await self.login(email: login.email, password: login.password)
            return
        }
        guard let saved = store.loadSession() else {
            phase = .loggedOut
            return
        }
        session = saved
        phase = store.isSetupCompleted ? .ready : .setup
        await refresh()
    }

    public func login(email: String, password: String) async {
        let email = email.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !email.isEmpty, !password.isEmpty else {
            errorMessage = "Bitte E-Mail und Passwort eingeben."
            return
        }
        isBusy = true
        errorMessage = nil
        defer { isBusy = false }
        do {
            let newSession = try await api.login(email: email, password: password)
            if persists { store.saveSession(newSession) }
            session = newSession
            // Die automatischen Tests mit Konto springen über die Einrichtung, die Vorführung zeigt sie.
            if TestHooks.setupDemo {
                phase = .setup
            } else {
                phase = store.isSetupCompleted || TestHooks.login != nil ? .ready : .setup
            }
        } catch {
            errorMessage = Self.describe(error)
            return
        }
        await refresh()
    }

    public func logout() {
        let key = session?.authKey
        if persists { store.saveSession(nil) }
        session = nil
        addons = []
        library = []
        syncTopShelf()
        lastSync = nil
        phase = .loggedOut
        if let key {
            let api = api
            Task.detached { _ = try? await api.logout(authKey: key) }
        }
    }

    /// Lädt Addons und Bibliothek neu aus dem Stremio-Konto.
    public func refresh() async {
        let key = session?.authKey
        guard key != nil || isGuest else { return }
        isBusy = true
        defer { isBusy = false }
        let api = api
        do {
            async let loadedAddons = api.addonCollection(authKey: key)
            async let loadedLibrary = Self.loadLibrary(api, authKey: key)
            addons = try await loadedAddons
            library = await loadedLibrary ?? library
            syncTopShelf()
            lastSync = Date()
            errorMessage = nil
        } catch FramesError.api(let code, let message) where code == 1 {
            // Die Sitzung gilt nicht mehr, etwa nach einer Passwortänderung.
            logout()
            errorMessage = message
        } catch {
            errorMessage = Self.describe(error)
        }
    }

    /// Position in Sekunden, an der dieses Video zuletzt verlassen wurde.
    public func resumePosition(metaId: String, videoId: String) -> Double? {
        library.resumePosition(metaId: metaId, videoId: videoId)
    }

    /// Meldet den Wiedergabestand ans Stremio-Konto, damit „Weiter ansehen“ auf allen Geräten stimmt.
    /// Schlägt das fehl, läuft die Wiedergabe ungestört weiter. Der nächste Versuch kommt von selbst.
    public func saveProgress(_ progress: WatchProgress) async {
        guard progress.isWorthSaving, let key = session?.authKey else { return }
        guard let saved = try? await api.saveProgress(progress, authKey: key) else { return }
        if let index = library.firstIndex(where: { $0.id == saved.id }) {
            library[index] = saved
        } else {
            library.append(saved)
        }
        syncTopShelf()
    }

    /// Öffnet, was ein Link wie `frames://detail?type=movie&id=tt123` meint.
    public func open(_ url: URL) {
        guard let target = DeepLinkTarget(url: url, library: library) else { return }
        deepLink = target
    }

    // MARK: Top Shelf

    #if os(tvOS)
    private var topShelfBackgrounds: [String: URL] = [:]
    private var topShelfTask: Task<Void, Never>?
    #endif

    /// Schreibt den Stand von „Weiter ansehen“ für die Top-Shelf-Erweiterung auf dem Apple TV.
    /// Breite Bilder holt sie sich einmal je Titel bei den Addons. Auf den anderen Geräten tut das nichts.
    private func syncTopShelf() {
        #if os(tvOS)
        topShelfTask?.cancel()
        let library = library, addons = addons, content = content
        var backgrounds = topShelfBackgrounds
        topShelfTask = Task { [weak self] in
            let wanted = TopShelfSnapshot.entries(from: library)
            for entry in wanted where backgrounds[entry.id] == nil {
                if Task.isCancelled { return }
                if let meta = try? await content.meta(type: entry.type, id: entry.id, addons: addons),
                   let background = meta.background {
                    backgrounds[entry.id] = background
                }
            }
            if Task.isCancelled { return }
            self?.topShelfBackgrounds = backgrounds
            let snapshot = TopShelfSnapshot(entries: TopShelfSnapshot.entries(from: library, backgrounds: backgrounds))
            if snapshot.write() {
                TVTopShelfContentProvider.topShelfContentDidChange()
            }
        }
        #endif
    }

    /// Installiert ein Addon über seine Adresse im Stremio-Konto. Gibt den Namen zurück, wenn es geklappt hat.
    /// Die Adresse selbst taucht in keiner Meldung auf: sie trägt oft einen persönlichen Schlüssel.
    public func installAddon(address: String) async -> Result<String, AddonInstallFailure> {
        guard let url = AddonAddress.normalize(address) else {
            return .failure(.init("Das ist keine Addon-Adresse. Sie beginnt mit https:// und endet auf /manifest.json."))
        }
        guard let key = session?.authKey else {
            return .failure(.init("Melde dich erst mit deinem Stremio-Konto an."))
        }
        isBusy = true
        let api = api
        let result: Result<String, AddonInstallFailure>
        do {
            let manifest = try await api.installAddon(at: url, authKey: key)
            result = .success(manifest.name)
        } catch FramesError.http(let status) where status == 401 || status == 403 || status == 404 {
            result = .failure(.init("Unter dieser Adresse antwortet kein Addon. Ist sie vollständig und noch gültig?"))
        } catch FramesError.decoding {
            result = .failure(.init("Unter dieser Adresse liegt kein Stremio-Addon."))
        } catch {
            result = .failure(.init(Self.describe(error)))
        }
        isBusy = false
        if case .success = result { await refresh() }
        return result
    }

    // MARK: Einrichtung

    /// Schließt die Einrichtung ab. Danach startet die App direkt in Home.
    public func finishSetup() {
        if persists { store.isSetupCompleted = true }
        phase = .ready
    }

    /// Öffnet die Einrichtung noch einmal, etwa aus den Einstellungen.
    public func openSetup() {
        guard session != nil || isGuest else { return }
        phase = .setup
    }

    // MARK: Real-Debrid

    public var isRealDebridConnected: Bool { realDebrid != nil }

    /// Für den Gerätecode in der Einrichtung.
    var realDebridAuth: RealDebridAuth { RealDebridAuth(http: http) }

    /// Der Verbindungstest am Ende der Einrichtung, mit denselben Anschlüssen wie die App.
    var connectionCheck: ConnectionCheck {
        ConnectionCheck(api: api, client: AddonClient(http: http), content: content)
    }

    /// Prüft die Zugangsdaten mit einer Anfrage an `/user` und behält sie nur, wenn das klappt.
    @discardableResult
    public func connectRealDebrid(_ credentials: RealDebridCredentials) async throws -> RealDebridUser {
        let account = makeRealDebridAccount(credentials)
        let user = try await account.user()
        if persists { store.saveRealDebrid(await account.currentCredentials) }
        realDebrid = account
        realDebridUser = user
        return user
    }

    public func disconnectRealDebrid() {
        if persists { store.saveRealDebrid(nil) }
        realDebrid = nil
        realDebridUser = nil
    }

    /// Fragt den Premium-Stand neu ab, etwa für die Einstellungen.
    public func refreshRealDebridUser() async {
        guard let realDebrid else { return }
        do {
            realDebridUser = try await realDebrid.user()
        } catch RealDebridError.badToken {
            // Zurückgezogen oder abgelaufen: nicht stillschweigend weiterverwenden.
            disconnectRealDebrid()
            errorMessage = RealDebridError.badToken.errorDescription
        } catch {}
    }

    private func attachRealDebrid(_ credentials: RealDebridCredentials) {
        realDebrid = makeRealDebridAccount(credentials)
    }

    private func makeRealDebridAccount(_ credentials: RealDebridCredentials) -> RealDebridAccount {
        let store = store, persists = persists
        // Erneuerte Tokens gleich sichern, sonst wäre nach dem nächsten Start das alte Refresh-Token verbraucht.
        return RealDebridAccount(credentials: credentials, http: http) { renewed in
            if persists { store.saveRealDebrid(renewed) }
        }
    }

    /// Löst beim Abspielen Webtor-Links und Torrents auf. Torrents gehen an Real-Debrid, wenn verbunden.
    var linkResolver: StreamLinkResolver {
        guard let realDebrid else { return StreamLinkResolver() }
        let resolver = RealDebridTorrentResolver(account: realDebrid)
        return StreamLinkResolver(torrents: { try await resolver.resolve($0) })
    }

    /// Quellen aller Addons für einen Titel. Mit Real-Debrid werden Torrents darunter abspielbar.
    func streams(type: String, id: String) async -> [SourcedStream] {
        let all = await content.streams(type: type, id: id, addons: addons)
        return TorrentStreams.prepare(all, videoID: id, debrid: isRealDebridConnected)
    }

    public func saveSettings() {
        // Der Test mit der Beispielliste soll keine Filter hinterlassen, die spätere Läufe einengen.
        guard TestHooks.sampleStreams == nil else { return }
        store.saveSettings(settings)
    }

    private nonisolated static func loadLibrary(_ api: StremioAPI, authKey: String?) async -> [LibraryItem]? {
        guard let authKey else { return nil }
        return try? await api.libraryItems(authKey: authKey)
    }

    private static func describe(_ error: Error) -> String {
        if let error = error as? FramesError, error.requiresPasswordReset {
            return "Stremio verlangt ein neues Passwort. Setze es auf stremio.com zurück und melde dich dann neu an."
        }
        if case FramesError.api(let code, _) = error, code == 2 || code == 3 {
            return "E-Mail oder Passwort stimmen nicht."
        }
        return (error as? LocalizedError)?.errorDescription ?? "Das hat nicht geklappt."
    }
}

public struct AddonInstallFailure: Error, Equatable {
    public let message: String
    init(_ message: String) { self.message = message }
}
#endif
