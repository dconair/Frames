#if canImport(SwiftUI)
import SwiftUI
import ImageIO
import CoreGraphics
import FramesCore

/// Misst einmal pro Bildpaar, wie hell das Logo ist und wie hell und unruhig der Grund dahinter.
/// Beide Bilder kommen aus demselben Zwischenspeicher wie die Anzeige, werden also nicht doppelt geladen.
actor LogoAnalyzer {
    static let shared = LogoAnalyzer()
    /// Fertig beschnittene Logos, ohne Warten lesbar: so steht ein Logo beim zweiten Mal sofort da,
    /// auch mitten in einem Übergang.
    // NSCache ist threadsicher, darum darf jeder ohne Warten hineinsehen.
    nonisolated(unsafe) private static let ready = NSCache<NSURL, CGImage>()

    nonisolated static func readyLogo(_ url: URL) -> CGImage? {
        ready.object(forKey: url as NSURL)
    }

    private var logos: [URL: Double] = [:]
    private var trimmedLogos: [URL: CGImage] = [:]
    private var backgrounds: [String: BackgroundStats] = [:]
    /// Messen und Zuschneiden fragen oft gleichzeitig nach demselben Bild: geladen wird es nur einmal.
    private var downloads: [URL: Task<Data?, Never>] = [:]

    struct BackgroundStats: Sendable {
        var luminance: Double
        var busyness: Double
    }

    /// Mittlere Helligkeit eines Logos. `nil`, wenn es sich nicht laden lässt.
    func logoLuminance(_ url: URL) async -> Double? {
        if let cached = logos[url] { return cached }
        guard let data = await self.data(url), let value = Self.logoLuminance(data) else { return nil }
        logos[url] = value
        return value
    }

    /// Das Logo ohne durchsichtigen Rand. Viele Logos haben links, rechts oder unten leere Fläche,
    /// dann sitzt der Schriftzug sichtbar neben der Mitte. Zugeschnitten steht er dort, wo er hingehört.
    func trimmedLogo(_ url: URL) async -> CGImage? {
        if let cached = trimmedLogos[url] { return cached }
        guard let data = await self.data(url), let image = Self.trimmed(data) else { return nil }
        trimmedLogos[url] = image
        Self.ready.setObject(image, forKey: url as NSURL)
        return image
    }

    /// Helligkeit und Unruhe im Bereich hinter dem Logo.
    func background(_ url: URL, region: CGRect) async -> BackgroundStats? {
        let key = "\(url.absoluteString)|\(region.debugDescription)"
        if let cached = backgrounds[key] { return cached }
        guard let data = await self.data(url), let stats = Self.regionStats(data, region: region) else { return nil }
        let value = BackgroundStats(luminance: stats.luminance, busyness: stats.busyness)
        backgrounds[key] = value
        return value
    }

    /// Logo und Grund zusammen. Ohne Hintergrundbild steht das Logo auf dem dunklen Grund der Seite.
    func measure(logoLuminance: Double, backdrop: URL?, region: CGRect) async -> LogoMeasurement {
        guard let backdrop, let stats = await background(backdrop, region: region) else {
            return LogoMeasurement(logoLuminance: logoLuminance, backgroundLuminance: 0.01, busyness: 0)
        }
        return LogoMeasurement(logoLuminance: logoLuminance, backgroundLuminance: stats.luminance, busyness: stats.busyness)
    }

    private func data(_ url: URL) async -> Data? {
        if let running = downloads[url] { return await running.value }
        let task = Task { await Self.download(url) }
        downloads[url] = task
        let data = await task.value
        downloads[url] = nil
        return data
    }

    private static func download(_ url: URL) async -> Data? {
        var request = URLRequest(url: url)
        request.timeoutInterval = 10
        guard let (data, response) = try? await URLSession.shared.data(for: request),
              (response as? HTTPURLResponse).map({ (200..<300).contains($0.statusCode) }) ?? true else { return nil }
        return data
    }

    /// Kleine Fassung des Bilds als RGBA-Pixel.
    private static func pixels(_ data: Data, maxSize: Int) -> (bytes: [UInt8], width: Int, height: Int)? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil) else { return nil }
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceThumbnailMaxPixelSize: maxSize,
            kCGImageSourceCreateThumbnailWithTransform: true,
        ]
        guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        let width = image.width, height = image.height
        guard width > 0, height > 0 else { return nil }
        var bytes = [UInt8](repeating: 0, count: width * height * 4)
        let drawn: Bool = bytes.withUnsafeMutableBytes { buffer in
            guard let context = CGContext(
                data: buffer.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ) else { return false }
            context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        return drawn ? (bytes, width, height) : nil
    }

    /// Schneidet den durchsichtigen Rand ab. Die Grenzen kommen aus einer kleinen Fassung, geschnitten wird das volle Bild.
    static func trimmed(_ data: Data) -> CGImage? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let full = CGImageSourceCreateImageAtIndex(source, 0, nil),
              let (bytes, width, height) = pixels(data, maxSize: 256) else { return nil }
        var minX = width, minY = height, maxX = -1, maxY = -1
        for y in 0..<height {
            for x in 0..<width where bytes[(y * width + x) * 4 + 3] > 12 {
                minX = min(minX, x)
                maxX = max(maxX, x)
                minY = min(minY, y)
                maxY = max(maxY, y)
            }
        }
        guard maxX >= minX, maxY >= minY else { return nil }
        // Ein Pixel Luft, damit Kanten nicht abgeschnitten wirken. Im Puffer wie beim Zuschneiden steht die oberste Zeile vorn.
        let sx = Double(full.width) / Double(width), sy = Double(full.height) / Double(height)
        let rect = CGRect(
            x: Double(max(0, minX - 1)) * sx,
            y: Double(max(0, minY - 1)) * sy,
            width: Double(min(width, maxX + 2) - max(0, minX - 1)) * sx,
            height: Double(min(height, maxY + 2) - max(0, minY - 1)) * sy
        ).integral
        return full.cropping(to: rect) ?? full
    }

    /// Mittlere Helligkeit der sichtbaren Pixel, gewichtet mit ihrer Deckkraft.
    static func logoLuminance(_ data: Data) -> Double? {
        guard let (bytes, width, height) = pixels(data, maxSize: 96) else { return nil }
        var sum = 0.0, weight = 0.0
        for index in stride(from: 0, to: width * height * 4, by: 4) {
            let alpha = Double(bytes[index + 3]) / 255
            guard alpha > 0.2 else { continue }
            // Vormultipliziert: zurückrechnen auf die eigentliche Farbe.
            let y = LogoMeasurement.luminance(
                red: Double(bytes[index]) / 255 / alpha, green: Double(bytes[index + 1]) / 255 / alpha, blue: Double(bytes[index + 2]) / 255 / alpha
            )
            sum += y * alpha
            weight += alpha
        }
        return weight > 0 ? sum / weight : nil
    }

    /// Helligkeit und Unruhe im Bereich hinter dem Logo. `region` in Anteilen des Bilds (0…1).
    static func regionStats(_ data: Data, region: CGRect) -> (luminance: Double, busyness: Double)? {
        guard let (bytes, width, height) = pixels(data, maxSize: 160) else { return nil }
        let x0 = max(0, Int(region.minX * Double(width))), x1 = min(width, Int(region.maxX * Double(width)))
        let y0 = max(0, Int(region.minY * Double(height))), y1 = min(height, Int(region.maxY * Double(height)))
        guard x1 > x0, y1 > y0 else { return nil }
        var sumY = 0.0, sumL = 0.0, sumL2 = 0.0, count = 0.0
        for y in y0..<y1 {
            for x in x0..<x1 {
                let index = (y * width + x) * 4
                let lum = LogoMeasurement.luminance(
                    red: Double(bytes[index]) / 255, green: Double(bytes[index + 1]) / 255, blue: Double(bytes[index + 2]) / 255
                )
                let lightness = LogoMeasurement.lightness(lum)
                sumY += lum
                sumL += lightness
                sumL2 += lightness * lightness
                count += 1
            }
        }
        let meanL = sumL / count
        return (sumY / count, sqrt(max(0, sumL2 / count - meanL * meanL)))
    }
}

/// Wendet die gewählte Hilfe auf ein Logo oder den Titel in Schrift an.
struct LogoLook: ViewModifier {
    let treatment: LogoTreatment

    func body(content: Content) -> some View {
        let aid: Color = treatment.darkAid ? .black : .white
        content
            .shadow(color: aid.opacity(treatment.outline), radius: 0.6)
            .shadow(color: aid.opacity(treatment.outline), radius: 0.6)
            .shadow(color: aid.opacity(treatment.outline * 0.7), radius: 1.8)
            .shadow(color: aid.opacity(treatment.shadow), radius: 18, y: treatment.darkAid ? 6 : 0)
            .background {
                if treatment.scrim > 0 {
                    Rectangle()
                        .fill(EllipticalGradient(
                            stops: [
                                .init(color: aid.opacity(treatment.scrim), location: 0),
                                .init(color: aid.opacity(treatment.scrim * 0.55), location: 0.55),
                                .init(color: aid.opacity(0), location: 1),
                            ],
                            center: .center, startRadiusFraction: 0, endRadiusFraction: 0.5
                        ))
                        .scaleEffect(x: 1.45, y: 2.2)
                        .allowsHitTesting(false)
                }
            }
            .background {
                if treatment.plate > 0 {
                    // Mattes Glas ohne Kanten: in der Mitte voll, nach außen läuft es weich ins Bild aus.
                    ZStack {
                        Rectangle().fill(.ultraThinMaterial)
                        Rectangle().fill(Color.black.opacity(treatment.plate))
                    }
                    .environment(\.colorScheme, .dark)
                    .mask {
                        EllipticalGradient(
                            stops: [
                                .init(color: .black, location: 0),
                                .init(color: .black, location: 0.42),
                                .init(color: .black.opacity(0.55), location: 0.7),
                                .init(color: .clear, location: 1),
                            ],
                            center: .center, startRadiusFraction: 0, endRadiusFraction: 0.5
                        )
                    }
                    .padding(.horizontal, -Signal.pt(90))
                    .padding(.vertical, -Signal.pt(56))
                    .allowsHitTesting(false)
                }
            }
    }
}
#endif
