#if canImport(SwiftUI)
import SwiftUI
import ImageIO

/// Lädt Bilder einmal, verkleinert sie abseits des Hauptthreads auf die Größe, in der sie gezeigt werden,
/// und hält sie fertig dekodiert im Speicher.
///
/// Darauf beruht, dass Übergänge nicht stocken: Öffnet man eine Detailseite zum zweiten Mal oder geht zurück
/// auf Home, steht jedes Bild schon im ersten Bild der Animation da, statt neu zu laden und aufzublenden.
/// Ein Bild, das mehrere Ansichten zugleich wollen (Hintergrund und unscharfe Kopie), wird nur einmal geladen.
final class ImagePipeline: @unchecked Sendable {
    static let shared = ImagePipeline()

    /// Größenstufen in Pixeln an der längsten Kante. Eine Ansicht bekommt die kleinste Stufe, die reicht.
    enum Size: Int, CaseIterable, Comparable {
        /// Unscharfe Kopien hinter Seiten: winzig reicht, die Unschärfe verdeckt den Rest.
        case blur = 160
        case thumb = 480
        case poster = 720
        /// Breite Kacheln und Titellogos.
        case card = 960
        case backdrop = 1920
        case full = 3840

        static func < (lhs: Size, rhs: Size) -> Bool { lhs.rawValue < rhs.rawValue }
    }

    private final class Entry {
        let image: CGImage
        init(_ image: CGImage) { self.image = image }
    }

    private let memory = NSCache<NSString, Entry>()
    private let session: URLSession
    private let lock = NSLock()
    private var running: [String: Task<CGImage, Error>] = [:]

    private init() {
        #if os(tvOS)
        memory.totalCostLimit = 220 * 1024 * 1024
        #else
        memory.totalCostLimit = 160 * 1024 * 1024
        #endif
        let configuration = URLSessionConfiguration.default
        let folder = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first?
            .appendingPathComponent("frames-bilder", isDirectory: true)
        configuration.urlCache = URLCache(memoryCapacity: 24 * 1024 * 1024, diskCapacity: 500 * 1024 * 1024, directory: folder)
        configuration.requestCachePolicy = .returnCacheDataElseLoad
        configuration.httpMaximumConnectionsPerHost = 6
        configuration.timeoutIntervalForRequest = 20
        session = URLSession(configuration: configuration)
    }

    private func key(_ url: URL, _ size: Size) -> String { "\(size.rawValue)|\(url.absoluteString)" }

    /// Ein fertiges Bild ohne zu warten, wenn es schon im Speicher liegt. Eine größere Stufe tut es auch.
    func cached(_ url: URL, size: Size) -> CGImage? {
        for stage in Size.allCases where stage >= size {
            if let entry = memory.object(forKey: key(url, stage) as NSString) { return entry.image }
        }
        return nil
    }

    /// Lädt und dekodiert ein Bild. Läuft dieselbe Anfrage schon, wartet man auf sie, statt neu zu laden.
    func image(_ url: URL, size: Size) async throws -> CGImage {
        if let image = cached(url, size: size) { return image }
        let id = key(url, size)
        let task: Task<CGImage, Error> = lock.withLock {
            if let existing = running[id] { return existing }
            let created = Task.detached(priority: .userInitiated) { [session] () throws -> CGImage in
                let (data, response) = try await session.data(from: url)
                if let http = response as? HTTPURLResponse, !(200..<300).contains(http.statusCode) {
                    throw URLError(.badServerResponse)
                }
                guard let image = Self.decode(data, maxPixel: size.rawValue) else { throw URLError(.cannotDecodeContentData) }
                return image
            }
            running[id] = created
            return created
        }
        defer { lock.withLock { running[id] = nil } }
        let image = try await task.value
        memory.setObject(Entry(image), forKey: id as NSString, cost: image.bytesPerRow * image.height)
        return image
    }

    /// Holt Bilder vorab, etwa sobald eine Kachel den Fokus hat. Fehler sind hier egal.
    func prefetch(_ urls: [URL], size: Size) {
        for url in urls where cached(url, size: size) == nil {
            Task.detached(priority: .utility) { _ = try? await self.image(url, size: size) }
        }
    }

    /// Verkleinert beim Dekodieren, statt erst das volle Bild auszupacken. Das spart Speicher und Zeit
    /// und lässt den Hauptthread frei, der sonst beim ersten Zeichnen dekodieren müsste.
    private static func decode(_ data: Data, maxPixel: Int) -> CGImage? {
        let sourceOptions = [kCGImageSourceShouldCache: false] as CFDictionary
        guard let source = CGImageSourceCreateWithData(data as CFData, sourceOptions) else { return nil }
        let options = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: maxPixel,
        ] as CFDictionary
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options)
    }
}

/// Lädt die erste Adresse der Liste, die ein Bild liefert. Liegt es schon im Speicher, steht es sofort da.
/// Kommt es erst aus dem Netz, entwickelt es sich: Es wird von leicht unscharf und etwas zu groß scharf und
/// setzt sich mit einer Feder, statt nur aufzublenden.
struct PipelineImage<Placeholder: View>: View {
    let urls: [URL]
    var size: ImagePipeline.Size
    var contentMode: ContentMode = .fill
    /// Bei großen Flächen bleibt die Unschärfe weg, dort genügt Schärfen über die Größe.
    var develops = true
    var onFailure: (() -> Void)?
    @ViewBuilder var placeholder: () -> Placeholder

    @State private var image: CGImage?
    @State private var shown: URL?

    init(
        urls: [URL], size: ImagePipeline.Size, contentMode: ContentMode = .fill, develops: Bool = true,
        onFailure: (() -> Void)? = nil, @ViewBuilder placeholder: @escaping () -> Placeholder
    ) {
        self.urls = urls
        self.size = size
        self.contentMode = contentMode
        self.develops = develops
        self.onFailure = onFailure
        self.placeholder = placeholder
        // Schon beim Anlegen nachsehen, damit das erste Bild der Animation das fertige Bild zeigt.
        for url in urls {
            if let image = ImagePipeline.shared.cached(url, size: size) {
                _image = State(initialValue: image)
                _shown = State(initialValue: url)
                break
            }
        }
    }

    var body: some View {
        ZStack {
            if let image {
                Image(decorative: image, scale: 1)
                    .resizable()
                    .aspectRatio(contentMode: contentMode)
                    .id(shown)
                    .transition(.develop(blurs: develops))
            } else {
                placeholder()
                    .transition(.opacity)
            }
        }
        .task(id: urls) { await load() }
    }

    private func load() async {
        for url in urls {
            // Steht schon ein Bild, das mindestens so weit vorn in der Liste liegt, bleibt es.
            if url == shown, image != nil { return }
            if let ready = ImagePipeline.shared.cached(url, size: size) {
                show(ready, from: url)
                return
            }
            let loaded = await Self.fetch(url, size: size)
            if Task.isCancelled { return }
            if let loaded {
                show(loaded, from: url)
                return
            }
        }
        if image == nil { onFailure?() }
    }

    private func show(_ loaded: CGImage, from url: URL) {
        withAnimation(Signal.Motion.develop) {
            image = loaded
            shown = url
        }
    }

    /// Mit Frist: Ein Heimserver, der von unterwegs nicht antwortet, soll die Fläche nicht leer halten.
    /// Das Laden selbst läuft weiter und landet im Speicher, falls es doch noch kommt.
    private static func fetch(_ url: URL, size: ImagePipeline.Size) async -> CGImage? {
        let loading = Task { try? await ImagePipeline.shared.image(url, size: size) }
        let timer = Task { try? await Task.sleep(for: artworkPatience) }
        let gate = FirstAnswer()
        return await withCheckedContinuation { continuation in
            Task {
                let image = await loading.value
                timer.cancel()
                if gate.claim() { continuation.resume(returning: image) }
            }
            Task {
                await timer.value
                if gate.claim() { continuation.resume(returning: nil) }
            }
        }
    }
}

/// Lässt von zwei Antworten nur die erste durch.
private final class FirstAnswer: @unchecked Sendable {
    private let lock = NSLock()
    private var answered = false

    func claim() -> Bool {
        lock.withLock {
            defer { answered = true }
            return !answered
        }
    }
}

/// Wie ein Bild aus dem Netz erscheint: von leicht unscharf und etwas zu groß an seinen Platz.
private struct Develop: ViewModifier {
    let amount: CGFloat
    let blurs: Bool

    func body(content: Content) -> some View {
        content
            .opacity(1 - amount)
            .blur(radius: blurs ? 12 * amount : 0)
            .scaleEffect(1 + 0.04 * amount)
    }
}

extension AnyTransition {
    static func develop(blurs: Bool) -> AnyTransition {
        .modifier(active: Develop(amount: 1, blurs: blurs), identity: Develop(amount: 0, blurs: blurs))
    }
}
#endif
