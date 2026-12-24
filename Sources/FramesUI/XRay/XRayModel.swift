#if canImport(SwiftUI)
import SwiftUI
import FramesCore

/// Lädt Besetzung und Musik für das X-Ray, sobald der Player startet. Beides kommt unabhängig voneinander,
/// damit die Besetzung nicht auf MusicBrainz wartet, das nur eine Anfrage pro Sekunde erlaubt.
@MainActor
@Observable
final class XRayModel {
    enum Phase: Equatable {
        case idle, loading, loaded
    }

    private(set) var cast: [XRayPerson] = []
    private(set) var soundtracks: [XRaySoundtrack] = []
    private(set) var castPhase: Phase = .idle
    private(set) var musicPhase: Phase = .idle
    /// MusicBrainz war nicht erreichbar oder hat abgewiesen. Dann gibt es „erneut versuchen“.
    private(set) var musicFailed = false
    /// Während „erneut versuchen“ läuft, bleibt der Hinweis stehen.
    private(set) var isRetryingMusic = false
    fileprivate var request: XRayRequest?
    /// Zählt die Aufträge. Antworten auf einen älteren Auftrag werden verworfen.
    @ObservationIgnored fileprivate var generation = 0

    private let castService: CastService
    fileprivate let soundtrackService: SoundtrackService

    init(castService: CastService = CastService(), soundtrackService: SoundtrackService = SoundtrackService(cache: .shared)) {
        self.castService = castService
        self.soundtrackService = soundtrackService
    }

    var trackCount: Int { soundtracks.reduce(0) { $0 + $1.tracks.count } }
    var isEmpty: Bool { castPhase == .loaded && musicPhase == .loaded && cast.isEmpty && soundtracks.isEmpty }

    /// Lädt Besetzung und Musik für einen Eintrag. Startet im selben Player die nächste Folge,
    /// kommt ein neuer Auftrag und ersetzt den alten, damit das X-Ray nicht die Gäste der vorigen Folge zeigt.
    func load(_ request: XRayRequest) async {
        guard request != self.request else { return }
        generation += 1
        let current = generation
        self.request = request
        cast = []
        soundtracks = []
        musicFailed = false
        isRetryingMusic = false
        castPhase = .loading
        musicPhase = .loading
        let castService = castService
        let soundtrackService = soundtrackService
        await withTaskGroup(of: Void.self) { group in
            group.addTask { @MainActor [weak self] in
                let people = await castService.cast(for: request)
                // Ein Auftrag für eine neuere Folge hat diesen abgelöst.
                guard let self, self.generation == current else { return }
                self.cast = people
                self.castPhase = .loaded
            }
            group.addTask { @MainActor [weak self] in
                await self?.loadMusic(request, using: soundtrackService, generation: current)
                // MusicBrainz weist oft nur kurz ab. Von selbst nachfassen, solange der Player offen ist.
                for delay in [10, 30, 60, 120] {
                    guard let self, self.generation == current, self.musicFailed else { return }
                    try? await Task.sleep(for: .seconds(delay))
                    guard !Task.isCancelled, self.generation == current, self.musicFailed else { return }
                    await self.reloadMusic()
                }
            }
        }
    }
}

extension XRayModel {
    func reloadMusic() async {
        guard let request, musicPhase != .loading, !isRetryingMusic else { return }
        await loadMusic(request, using: soundtrackService, generation: generation)
    }

    private func loadMusic(_ request: XRayRequest, using service: SoundtrackService, generation current: Int) async {
        if musicFailed { isRetryingMusic = true } else { musicPhase = .loading }
        let result: Result<[XRaySoundtrack], Error>
        do {
            result = .success(try await service.soundtracks(for: request))
        } catch {
            result = .failure(error)
        }
        guard generation == current else { return }
        switch result {
        case .success(let found):
            soundtracks = found
            musicFailed = false
        case .failure: musicFailed = true
        }
        isRetryingMusic = false
        musicPhase = .loaded
    }
}

extension PlaybackItem {
    /// Was das X-Ray zu diesem Eintrag nachschlägt.
    var xrayRequest: XRayRequest {
        XRayRequest(metaId: metaId, type: type, name: name, videoId: videoId, year: year, castNames: cast)
    }
}
#endif
