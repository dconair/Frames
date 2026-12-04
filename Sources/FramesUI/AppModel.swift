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

    /// Der eigene Jellyfin-Server, wenn verbunden: dritte Quelle neben Addons und Webtor.
    public private(set) var jellyfin: JellyfinServer?
    /// Reihen für Home: angefangen und neu auf dem Server.
    private(set) var jellyfinShelves: [JellyfinShelf] = []
    /// Eigener TMDB-Schlüssel für Logos in der eigenen Sprache und Hintergründe ohne Text.
    public private(set) var tmdbKey: String?
    /// Eigener fanart.tv-Schlüssel für echte Disc-Bilder.
    public private(set) var fanartKey: String?
    /// Beschriftung für Hülle und Disc aus Addon, TMDB, Wikidata und fanart.tv.
    @ObservationIgnored private(set) lazy var discLabels = DiscLabelService(http: http)
    @ObservationIgnored private var artworkCache: [String: Artwork] = [:]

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
            settings.recapSkip = settings.introSkip
            settings.autoSkipDelay = .five
        }
        #if DEBUG
        if let style = TestHooks.discStyle {
            settings.pauseDisc = style
        } else if TestHooks.video != nil {
            // Die übrigen Player-Tests pausieren und erwarten danach die Bedienung, nicht das Ruhebild.
            settings.pauseDisc = .off
        }
        if let print = TestHooks.discPrint { settings.discPrint = print }
        if let style = TestHooks.logoStyle { settings.logoStyle = style }
        #endif
    }

    /// Beim Start: gespeicherte Sitzung wieder aufnehmen und Addons laden.
    public func start() async {
        guard phase == .launching else { return }
        if TestHooks.isGuest {
            isGuest = true
            #if DEBUG
            if TestHooks.jellyfinDemo {
                jellyfin = SetupDemoTransport.jellyfinServer(deviceID: store.deviceID)
            }
            #endif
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
        jellyfin = store.loadJellyfin()
        tmdbKey = store.loadTMDBKey()
        fanartKey = store.loadFanartKey()
        #if DEBUG
        if TestHooks.jellyfinDemo, jellyfin == nil {
            jellyfin = SetupDemoTransport.jellyfinServer(deviceID: store.deviceID)
        }
        #endif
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
            async let shelves: Void = await refreshJellyfin()
            addons = try await loadedAddons
            library = await loadedLibrary ?? library
            await shelves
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
        return RealDebridAccount(credentials: credentials, http: http, store: { renewed in
            if persists { store.saveRealDebrid(renewed) }
        })
    }

    /// Löst beim Abspielen Webtor-Links und Torrents auf. Torrents gehen an Real-Debrid, wenn verbunden.
    var linkResolver: StreamLinkResolver {
        guard let realDebrid else { return StreamLinkResolver() }
        let resolver = RealDebridTorrentResolver(account: realDebrid)
        return StreamLinkResolver(torrents: { try await resolver.resolve($0) })
    }

    /// Quellen aller Addons für einen Titel, dazu die Fassungen auf dem Jellyfin-Server.
    /// Mit Real-Debrid werden Torrents darunter abspielbar.
    func streams(type: String, id: String, name: String = "", year: Int? = nil) async -> [SourcedStream] {
        let onlyJellyfin = id.hasPrefix(Jellyfin.idPrefix)
        let content = content, addons = addons
        async let fromAddons: [SourcedStream] = onlyJellyfin ? [] : await content.streams(type: type, id: id, addons: addons)
        async let fromServer = await jellyfinStreams(type: type, id: id, name: name, year: year)
        let all = await fromAddons
        let own = await fromServer
        return own + TorrentStreams.prepare(all, videoID: id, debrid: isRealDebridConnected)
    }

    func jellyfinStreams(type: String, id: String, name: String, year: Int?) async -> [SourcedStream] {
        guard let client = jellyfinClient else { return [] }
        let found = (try? await client.streams(videoID: id, type: type, name: name, year: year)) ?? []
        return found.enumerated().map { SourcedStream(stream: $1, addonName: Jellyfin.sourceName, index: $0) }
    }

    /// Details zu einem Titel: vom Jellyfin-Server, wenn er nur dort liegt, sonst von den Addons.
    func meta(type: String, id: String) async throws -> Meta {
        guard id.hasPrefix(Jellyfin.idPrefix) else {
            return try await content.meta(type: type, id: id, addons: addons)
        }
        guard let client = jellyfinClient else {
            throw FramesError.api(code: nil, message: "Verbinde deinen Jellyfin-Server, um diesen Titel zu öffnen.")
        }
        let itemID = id.dropFirst(Jellyfin.idPrefix.count).split(separator: ":").first.map(String.init) ?? ""
        guard let item = try await client.item(id: itemID) else {
            throw FramesError.api(code: nil, message: "Der Titel liegt nicht mehr auf dem Jellyfin-Server.")
        }
        let episodes = item.isSeries ? try await client.episodes(seriesID: item.id) : []
        return client.meta(for: item, episodes: episodes)
    }

    // MARK: Jellyfin

    public var isJellyfinConnected: Bool { jellyfin != nil }

    static var deviceName: String {
        #if os(tvOS)
        return "Apple TV"
        #elseif os(macOS)
        return "Mac"
        #else
        return "iPhone"
        #endif
    }

    var jellyfinClient: JellyfinClient? {
        jellyfin.map { JellyfinClient(server: $0, deviceName: Self.deviceName, http: http) }
    }

    /// Für die Anmeldung in der Einrichtung. `nil`, wenn die Adresse keine ist.
    func jellyfinAuth(address: String) -> JellyfinAuth? {
        guard let url = Jellyfin.normalize(address) else { return nil }
        return JellyfinAuth(baseURL: url, deviceName: Self.deviceName, deviceID: store.deviceID, http: http)
    }

    func connectJellyfin(_ server: JellyfinServer) async {
        if persists { store.saveJellyfin(server) }
        jellyfin = server
        await refreshJellyfin()
    }

    public func disconnectJellyfin() {
        if persists { store.saveJellyfin(nil) }
        jellyfin = nil
        jellyfinShelves = []
    }

    /// Holt „Weiter ansehen“ und die neuesten Filme und Serien vom Server. Fällt er aus, bleibt Home wie es ist.
    func refreshJellyfin() async {
        guard let client = jellyfinClient else { return }
        async let resume = try? await client.resume()
        async let movies = try? await client.latest(type: "movie")
        async let shows = try? await client.latest(type: "series")
        let (r, m, s) = await (resume, movies, shows)
        if r == nil, m == nil, s == nil {
            // Erreichbarkeit prüfen: abgelaufenes Token heißt neu verbinden, ein schlafender Server nicht.
            do {
                _ = try await client.resume(limit: 1)
            } catch JellyfinError.unauthorized {
                disconnectJellyfin()
                errorMessage = JellyfinError.unauthorized.errorDescription
            } catch {}
            return
        }
        var shelves: [JellyfinShelf] = []
        let name = client.server.serverName
        if let r, !r.isEmpty { shelves.append(JellyfinShelf(id: "resume", title: "\(name) // Weiter ansehen", items: r.map { JellyfinShelf.Entry($0, client: client) })) }
        if let m, !m.isEmpty { shelves.append(JellyfinShelf(id: "movies", title: "\(name) // Neue Filme", items: m.map { JellyfinShelf.Entry($0, client: client) })) }
        if let s, !s.isEmpty { shelves.append(JellyfinShelf(id: "series", title: "\(name) // Neue Serien", items: s.map { JellyfinShelf.Entry($0, client: client) })) }
        jellyfinShelves = shelves
    }

    // MARK: Bilder

    public func setTMDBKey(_ key: String?) {
        let trimmed = key?.trimmingCharacters(in: .whitespacesAndNewlines)
        let value = (trimmed?.isEmpty ?? true) ? nil : trimmed
        if persists { store.saveTMDBKey(value) }
        tmdbKey = value
        artworkCache = [:]
    }

    public func setFanartKey(_ key: String?) {
        let trimmed = key?.trimmingCharacters(in: .whitespacesAndNewlines)
        let value = (trimmed?.isEmpty ?? true) ? nil : trimmed
        if persists { store.saveFanartKey(value) }
        fanartKey = value
    }

    /// Was auf Hülle und Disc steht. Jede Quelle füllt nur, was die vorige offen ließ.
    func discLabel(for request: DiscRequest) async -> DiscLabel {
        await discLabels.label(
            for: request, keys: .init(tmdb: tmdbKey, fanart: fanartKey), useWikidata: settings.discWikidata
        )
    }

    /// Bilder in besserer Fassung, wenn ein TMDB-Schlüssel hinterlegt ist. Merkt sich jedes Ergebnis.
    func enhancedArtwork(for meta: Meta) async -> Artwork? {
        guard let key = tmdbKey, let imdb = Artwork.imdbID(from: meta.id) else { return nil }
        if let cached = artworkCache[imdb] { return cached }
        let found = try? await TMDBArtwork(key: key, http: http).artwork(imdbID: imdb, series: meta.type == "series")
        artworkCache[imdb] = found ?? Artwork()
        return found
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

/// Eine Reihe vom Jellyfin-Server für Home.
struct JellyfinShelf: Identifiable, Equatable {
    struct Entry: Identifiable, Equatable {
        let id: String
        let meta: Meta
        /// Breites Bild: bei Folgen das Szenenbild der Folge.
        let landscape: URL?
        let progress: Double?
        /// Bei Folgen „S02 E04 · Titel“.
        let subtitle: String?

        init(_ item: JellyfinItem, client: JellyfinClient) {
            id = item.id
            meta = client.meta(for: item)
            landscape = client.landscapeURL(for: item)
            progress = item.progress
            subtitle = item.isEpisode
                ? [item.season.flatMap { s in item.episode.map { String(format: "S%02d E%02d", s, $0) } }, item.name]
                    .compactMap { $0 }.joined(separator: " · ")
                : item.year.map(String.init)
        }
    }

    let id: String
    let title: String
    let items: [Entry]
}

public struct AddonInstallFailure: Error, Equatable {
    public let message: String
    init(_ message: String) { self.message = message }
}
#endif
