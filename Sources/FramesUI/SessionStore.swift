#if canImport(SwiftUI)
import Foundation
import Security
import FramesCore

/// Bewahrt die Sitzung im Schlüsselbund auf und die Einstellungen in den UserDefaults.
/// Das Passwort wird nie gespeichert, nur der Sitzungsschlüssel, den Stremio nach der Anmeldung ausgibt.
public struct SessionStore: Sendable {
    private let service: String
    private let settingsKey = "frames.playbackSettings"

    public init(service: String = "app.frames.stremio-session") {
        self.service = service
    }

    private let setupKey = "frames.setupCompleted"

    private func baseQuery(_ account: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
    }

    private func load<Value: Decodable>(_ type: Value.Type, account: String) -> Value? {
        var query = baseQuery(account)
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess, let data = item as? Data else {
            return nil
        }
        return try? JSONDecoder().decode(type, from: data)
    }

    private func save<Value: Encodable>(_ value: Value?, account: String) {
        SecItemDelete(baseQuery(account) as CFDictionary)
        guard let value, let data = try? JSONEncoder().encode(value) else { return }
        var query = baseQuery(account)
        query[kSecValueData as String] = data
        query[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlock
        SecItemAdd(query as CFDictionary, nil)
    }

    public func loadSession() -> AuthSession? { load(AuthSession.self, account: "stremio") }

    public func saveSession(_ session: AuthSession?) { save(session, account: "stremio") }

    /// Real-Debrid-Token liegen wie der Stremio-Schlüssel im Schlüsselbund.
    public func loadRealDebrid() -> RealDebridCredentials? { load(RealDebridCredentials.self, account: "realdebrid") }

    public func saveRealDebrid(_ credentials: RealDebridCredentials?) { save(credentials, account: "realdebrid") }

    /// Jellyfin-Server mit Zugangstoken. Das Passwort wird nie gespeichert.
    public func loadJellyfin() -> JellyfinServer? { load(JellyfinServer.self, account: "jellyfin") }

    public func saveJellyfin(_ server: JellyfinServer?) { save(server, account: "jellyfin") }

    /// Eigener TMDB-Schlüssel für Logos und Hintergründe, optional.
    public func loadTMDBKey() -> String? { load(String.self, account: "tmdb") }

    public func saveTMDBKey(_ key: String?) { save(key, account: "tmdb") }

    /// Eigener fanart.tv-Schlüssel für eingescannte Disc-Bilder, optional.
    public func loadFanartKey() -> String? { load(String.self, account: "fanart") }

    public func saveFanartKey(_ key: String?) { save(key, account: "fanart") }

    /// Kennung dieses Geräts für Jellyfin. Bleibt über Neustarts gleich.
    public var deviceID: String {
        let key = "frames.deviceID"
        if let id = UserDefaults.standard.string(forKey: key) { return id }
        let id = UUID().uuidString
        UserDefaults.standard.set(id, forKey: key)
        return id
    }

    /// Ob die Ersteinrichtung einmal durchlaufen wurde. Danach startet die App direkt in Home.
    public var isSetupCompleted: Bool {
        get { UserDefaults.standard.bool(forKey: setupKey) }
        nonmutating set { UserDefaults.standard.set(newValue, forKey: setupKey) }
    }

    public func loadSettings() -> PlaybackSettings {
        guard let data = UserDefaults.standard.data(forKey: settingsKey),
              let settings = try? JSONDecoder().decode(PlaybackSettings.self, from: data)
        else { return PlaybackSettings() }
        return settings
    }

    public func saveSettings(_ settings: PlaybackSettings) {
        guard let data = try? JSONEncoder().encode(settings) else { return }
        UserDefaults.standard.set(data, forKey: settingsKey)
    }
}
#endif
