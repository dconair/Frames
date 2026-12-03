import Foundation

/// Ergebnis einer Prüfung im Verbindungstest der Einrichtung.
public struct ConnectionCheckItem: Sendable, Hashable, Identifiable {
    public enum State: Sendable, Hashable {
        case ok, warning, failed, skipped
    }

    public var id: String
    public var title: String
    public var detail: String
    public var state: State

    public init(id: String, title: String, detail: String, state: State) {
        self.id = id
        self.title = title
        self.detail = detail
        self.state = state
    }
}

/// Addons, die Frames in der Einrichtung mit einem Tipp vorschlägt.
public enum RecommendedAddon {
    /// Torrentio ohne eigenen Debrid-Schlüssel: liefert Torrents, die Frames selbst über Real-Debrid holt.
    /// So landet der Real-Debrid-Schlüssel nicht in einer Addon-Adresse im Stremio-Konto.
    public static let torrentio = URL(string: "https://torrentio.strem.fun/manifest.json")!
}

/// Der Verbindungstest am Ende der Einrichtung. Jede Prüfung steht für sich, damit die Oberfläche
/// sie nacheinander zeigen kann. Keine Meldung enthält eine Addon-Adresse oder einen Schlüssel.
public struct ConnectionCheck: Sendable {
    /// Ein bekannter Film, zu dem fast jedes Stream-Addon etwas hat.
    public static let probeTitle = (type: "movie", id: "tt1375666", name: "Inception")

    private let api: StremioAPI
    private let client: AddonClient
    private let content: ContentService

    public init(api: StremioAPI = StremioAPI(), client: AddonClient = AddonClient(), content: ContentService = ContentService()) {
        self.api = api
        self.client = client
        self.content = content
    }

    /// Gilt die Sitzung noch, und welche Addons hat das Konto?
    public func stremio(authKey: String?) async -> (ConnectionCheckItem, [InstalledAddon]) {
        let title = "Stremio-Konto"
        guard let authKey else {
            return (ConnectionCheckItem(id: "stremio", title: title, detail: "Nicht angemeldet", state: .failed), [])
        }
        do {
            let addons = try await api.addonCollection(authKey: authKey)
            return (ConnectionCheckItem(id: "stremio", title: title, detail: "Angemeldet · \(addons.count) Addons im Konto", state: .ok), addons)
        } catch FramesError.api(let code, _) where code == 1 {
            return (ConnectionCheckItem(id: "stremio", title: title, detail: "Sitzung abgelaufen, bitte neu anmelden", state: .failed), [])
        } catch {
            return (ConnectionCheckItem(id: "stremio", title: title, detail: Self.describe(error), state: .failed), [])
        }
    }

    /// Antworten die Addons, die Streams liefern? Alle gleichzeitig, jedes mit eigener Zeitgrenze.
    public func addons(_ addons: [InstalledAddon]) async -> ConnectionCheckItem {
        let title = "Stream-Addons"
        let streaming = addons.filter { $0.manifest.resources.contains { $0.name == "stream" } }
        let unreachable = streaming.filter { !$0.isReachable }.count
        let candidates = streaming.filter(\.isReachable)
        guard !candidates.isEmpty else {
            return ConnectionCheckItem(id: "addons", title: title, detail: "Kein Addon liefert Streams. Füge eines hinzu.", state: .failed)
        }
        let client = client
        let failed = await withTaskGroup(of: String?.self) { group in
            for addon in candidates {
                group.addTask {
                    let manifest = try? await client.manifest(at: addon.transportURL)
                    if manifest == nil || manifest?.needsConfiguration == true { return addon.manifest.name }
                    if Webtor.isWebtor(addon), !Webtor.isSignedIn(addon) { return addon.manifest.name }
                    return nil
                }
            }
            var names: [String] = []
            for await name in group { if let name { names.append(name) } }
            return names.sorted()
        }
        let working = candidates.count - failed.count
        var detail = "\(working) von \(streaming.count) antworten"
        if !failed.isEmpty { detail += " · Probleme: " + failed.joined(separator: ", ") }
        if unreachable > 0 { detail += " · \(unreachable) nur am Rechner erreichbar" }
        let state: ConnectionCheckItem.State = working == 0 ? .failed : (failed.isEmpty ? .ok : .warning)
        return ConnectionCheckItem(id: "addons", title: title, detail: detail, state: state)
    }

    /// Ist Real-Debrid verbunden, und läuft Premium noch eine Weile?
    public func realDebrid(_ account: RealDebridAccount?, now: Date = Date()) async -> ConnectionCheckItem {
        let title = "Real-Debrid"
        guard let account else {
            return ConnectionCheckItem(id: "realdebrid", title: title, detail: "Nicht verbunden · Torrents ohne Debrid-Addon bleiben ausgeblendet", state: .skipped)
        }
        do {
            let user = try await account.user()
            guard user.isPremium else {
                return ConnectionCheckItem(id: "realdebrid", title: title, detail: "\(user.username) · kein Premium, Torrents gehen nicht", state: .failed)
            }
            let days = user.premiumDaysLeft(now: now)
            let rest = days.map { " · Premium noch \($0) \($0 == 1 ? "Tag" : "Tage")" } ?? " · Premium"
            return ConnectionCheckItem(
                id: "realdebrid", title: title, detail: user.username + rest,
                state: (days ?? 99) < 7 ? .warning : .ok
            )
        } catch {
            return ConnectionCheckItem(id: "realdebrid", title: title, detail: Self.describe(error), state: .failed)
        }
    }

    /// Ist Webtor eingerichtet und mit persönlicher Adresse angemeldet?
    public func webtor(_ addons: [InstalledAddon]) async -> ConnectionCheckItem {
        let title = "Webtor (WebTorrent in der Cloud)"
        guard let webtor = addons.first(where: Webtor.isWebtor) else {
            return ConnectionCheckItem(id: "webtor", title: title, detail: "Nicht eingerichtet · optional", state: .skipped)
        }
        guard Webtor.isSignedIn(webtor) else {
            return ConnectionCheckItem(id: "webtor", title: title, detail: "Installiert, aber ohne persönliche Adresse", state: .warning)
        }
        do {
            _ = try await client.manifest(at: webtor.transportURL)
            return ConnectionCheckItem(id: "webtor", title: title, detail: "Angemeldet und erreichbar", state: .ok)
        } catch {
            return ConnectionCheckItem(id: "webtor", title: title, detail: Self.describe(error), state: .failed)
        }
    }

    /// Fragt Quellen für einen bekannten Film ab und zählt, was Frames davon abspielen kann.
    public func sources(_ addons: [InstalledAddon], debrid: Bool) async -> ConnectionCheckItem {
        let title = "Testabfrage „\(Self.probeTitle.name)“"
        let probe = Self.probeTitle
        let all = await content.streams(type: probe.type, id: probe.id, addons: addons)
        let prepared = TorrentStreams.prepare(all, videoID: probe.id, debrid: debrid)
        let ranked = StreamRanker.ranked(prepared)
        let viaDebrid = ranked.filter(\.isTorrentViaDebrid).count
        let direct = ranked.count - viaDebrid
        let hiddenTorrents = all.filter { if case .torrent = $0.stream.kind { return true } else { return false } }.count
        if ranked.isEmpty {
            let detail = hiddenTorrents > 0 && !debrid
                ? "\(hiddenTorrents) Torrents gefunden, aber ohne Real-Debrid nicht abspielbar"
                : "Keine abspielbare Quelle gefunden"
            return ConnectionCheckItem(id: "sources", title: title, detail: detail, state: .failed)
        }
        var parts = ["\(ranked.count) abspielbare Quellen"]
        if direct > 0 { parts.append("\(direct) direkt") }
        if viaDebrid > 0 { parts.append("\(viaDebrid) Torrents über Real-Debrid") }
        return ConnectionCheckItem(id: "sources", title: title, detail: parts.joined(separator: " · "), state: .ok)
    }

    static func describe(_ error: Error) -> String {
        if let error = error as? RealDebridError { return error.errorDescription ?? "Fehler" }
        if let error = error as? FramesError {
            if error.requiresPasswordReset { return "Stremio verlangt ein neues Passwort" }
            return error.errorDescription ?? "Fehler"
        }
        return "Keine Verbindung"
    }
}
