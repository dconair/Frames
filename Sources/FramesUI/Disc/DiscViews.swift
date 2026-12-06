#if canImport(SwiftUI)
import SwiftUI
import FramesCore

/// Hülle und Disc werden in festen Entwurfsmaßen gezeichnet (Hülle 270 × 342, Disc 300 × 300,
/// wie eine echte Blu-ray: 135 × 171 mm, Disc 120 mm) und dann auf die gewünschte Größe skaliert.
/// So stehen Schrift und Abstände auf jedem Gerät im selben Verhältnis.
enum DiscGeometry {
    static let caseSize = CGSize(width: 270, height: 342)
    static let discSize: CGFloat = 300
    /// Durchmesser der Disc zur Breite der Hülle.
    static let discToCase: CGFloat = 0.89

    static func caseHeight(forWidth width: CGFloat) -> CGFloat { width * caseSize.height / caseSize.width }
}

/// Wie Hülle und Disc aussehen: Aufdruck, Farbe der Hülle, Bildformat der laufenden Quelle.
struct DiscLook: Hashable {
    var print: DiscPrint = .cover
    var blackCase = true
    var uhd = true
    /// „2160p · HDR10“ oder „1080p“.
    var format = "2160p"

    init(print: DiscPrint = .cover, blackCase: Bool = true, uhd: Bool = true, format: String = "2160p") {
        self.print = print
        self.blackCase = blackCase
        self.uhd = uhd
        self.format = format
    }

    /// Aus den Einstellungen und der laufenden Quelle.
    init(settings: PlaybackSettings, resolution: StreamInfo.Resolution?, dynamicRange: String?) {
        let uhd = (resolution ?? .fullHD) >= .uhd
        self.print = settings.discPrint
        switch settings.discCaseColor {
        case .source: blackCase = uhd
        case .black: blackCase = true
        case .blue: blackCase = false
        }
        self.uhd = uhd
        format = [(resolution ?? .fullHD).label, dynamicRange].compactMap { $0 }.joined(separator: " · ")
    }
}

// MARK: Schrift in Entwurfsmaßen

private enum DiscFont {
    static func sans(_ size: CGFloat, _ weight: SignalWeight = .bold) -> Font {
        SignalFonts.make(family: "Space Grotesk", size: size, weight: weight)
    }

    static func mono(_ size: CGFloat, _ weight: SignalWeight = .medium) -> Font {
        SignalFonts.make(family: "JetBrains Mono", size: size, weight: weight)
    }

    /// Schmale Schrift wie im Abspannblock eines Filmplakats.
    static func condensed(_ size: CGFloat, _ weight: Font.Weight = .light) -> Font {
        .system(size: size, weight: weight).width(.condensed)
    }
}

/// Altersfreigabe als farbiges Feld, wie auf deutschen Hüllen.
private struct RatingBadge: View {
    let rating: String
    var size: CGFloat = 22

    private var colors: (Color, Color) {
        switch rating {
        case "0": return (.white, .black)
        case "6": return (Color(hex: 0xF5D90A), .black)
        case "12": return (Color(hex: 0x2FA84F), .white)
        case "16": return (Color(hex: 0x1C79C0), .white)
        case "18": return (Color(hex: 0xD52B1E), .white)
        default: return (Color(white: 0.2), .white)
        }
    }

    var body: some View {
        let isNumber = rating.allSatisfy(\.isNumber)
        VStack(spacing: 0) {
            if isNumber {
                Text("FSK").font(DiscFont.sans(size * 0.23, .bold)).tracking(size * 0.02)
            }
            Text(rating).font(DiscFont.sans(isNumber ? size * 0.5 : size * 0.3, .bold)).lineLimit(1).minimumScaleFactor(0.5)
        }
        .foregroundStyle(colors.1)
        .frame(width: isNumber ? size : nil, height: size)
        .padding(.horizontal, isNumber ? 0 : size * 0.15)
        .background(colors.0, in: RoundedRectangle(cornerRadius: size * 0.1))
        .overlay { RoundedRectangle(cornerRadius: size * 0.1).stroke(Color.white.opacity(0.6), lineWidth: 0.6) }
    }
}

/// Bild von einer Adresse, das während des Ladens und bei Fehlern still leer bleibt.
private struct QuietImage: View {
    let url: URL?
    var mode: ContentMode = .fill

    var body: some View {
        AsyncImage(url: url, transaction: Transaction(animation: Signal.Motion.appear)) { phase in
            if case .success(let image) = phase {
                image.resizable().aspectRatio(contentMode: mode).transition(.opacity)
            } else {
                Color.clear
            }
        }
    }
}

/// Titel als Logo, sonst in Schrift.
private struct DiscTitle: View {
    let label: DiscLabel
    let maxWidth: CGFloat
    let maxHeight: CGFloat
    var fontSize: CGFloat = 24
    /// Ohne durchsichtigen Rand, damit das Logo wirklich mittig steht.
    @State private var trimmed: (url: URL, image: CGImage)?

    var body: some View {
        Group {
            if let logo = label.logo, let trimmed, trimmed.url == logo {
                Image(decorative: trimmed.image, scale: 1).resizable().aspectRatio(contentMode: .fit)
            } else if let logo = label.logo {
                AsyncImage(url: logo, transaction: Transaction(animation: Signal.Motion.appear)) { phase in
                    switch phase {
                    case .success(let image):
                        image.resizable().aspectRatio(contentMode: .fit)
                    case .failure:
                        text
                    default:
                        Color.clear
                    }
                }
            } else {
                text
            }
        }
        .frame(maxWidth: maxWidth, maxHeight: maxHeight)
        .shadow(color: .black.opacity(0.7), radius: 6, y: 2)
        .task(id: label.logo) {
            guard let logo = label.logo, let image = await LogoAnalyzer.shared.trimmedLogo(logo), !Task.isCancelled else { return }
            trimmed = (logo, image)
        }
    }

    private var text: some View {
        Text(label.title.uppercased())
            .font(DiscFont.sans(fontSize, .bold))
            .tracking(fontSize * 0.12)
            .foregroundStyle(.white)
            .multilineTextAlignment(.center)
            .lineLimit(2)
            .minimumScaleFactor(0.4)
    }
}

extension DiscLabel {
    /// Der Abspannblock: Studio, Regie, Besetzung, dann der Stab, wie unten auf einem Filmplakat.
    var billing: String {
        var parts: [String] = []
        if let studio { parts.append("\(studio) präsentiert") }
        if let director { parts.append("einen Film von \(director)") }
        parts.append(contentsOf: cast.prefix(5))
        parts.append("„\(title)“")
        for credit in credits where credit.role != .director {
            parts.append("\(credit.role.label.lowercased()) \(credit.names.joined(separator: " und "))")
        }
        if let director { parts.append("regie \(director)") }
        return parts.joined(separator: " · ").uppercased()
    }

    var seasonLine: String? { season.map { "STAFFEL \($0)" } }
}

// MARK: Hülle

/// Vorderseite einer Blu-ray-Hülle: Band oben (schwarz „4K ULTRA HD“ oder blau „BLU-RAY DISC“),
/// darunter das Cover mit Besetzung, Logo, Slogan, Abspannblock, Freigabe und Studio.
struct BluRayCase: View {
    let label: DiscLabel
    let look: DiscLook
    let width: CGFloat

    var body: some View {
        CaseFace(label: label, look: look)
            .frame(width: DiscGeometry.caseSize.width, height: DiscGeometry.caseSize.height)
            .scaleEffect(width / DiscGeometry.caseSize.width, anchor: .topLeading)
            .frame(width: width, height: DiscGeometry.caseHeight(forWidth: width), alignment: .topLeading)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Hülle \(label.title)")
            .accessibilityIdentifier("disc-case")
    }
}

private struct CaseFace: View {
    let label: DiscLabel
    let look: DiscLook

    private var plastic: [Color] {
        look.blackCase
            ? [Color(hex: 0x050506), Color(hex: 0x1A1B1E), Color(hex: 0x0B0B0C)]
            : [Color(hex: 0x0D3B8C), Color(hex: 0x2A6FE0), Color(hex: 0x1D5FD1)]
    }

    var body: some View {
        ZStack(alignment: .top) {
            RoundedRectangle(cornerRadius: 8, style: .continuous)
                .fill(LinearGradient(
                    stops: [.init(color: plastic[0], location: 0), .init(color: plastic[1], location: 0.06), .init(color: plastic[2], location: 0.12)],
                    startPoint: .leading, endPoint: .trailing
                ))
            band
            cover
                .frame(width: 254, height: 304)
                .clipShape(RoundedRectangle(cornerRadius: 2))
                .padding(.top, 30)
            // Glanz auf der Folie.
            RoundedRectangle(cornerRadius: 8, style: .continuous)
                .fill(LinearGradient(
                    stops: [
                        .init(color: .white.opacity(0.22), location: 0), .init(color: .white.opacity(0), location: 0.34),
                        .init(color: .white.opacity(0), location: 0.7), .init(color: .white.opacity(0.06), location: 1),
                    ],
                    startPoint: .topLeading, endPoint: .bottomTrailing
                ))
                .allowsHitTesting(false)
            RoundedRectangle(cornerRadius: 8, style: .continuous)
                .stroke(Color.white.opacity(0.2), lineWidth: 1)
        }
        .compositingGroup()
        .shadow(color: .black.opacity(0.6), radius: 20, y: 14)
    }

    private var band: some View {
        HStack(spacing: 6) {
            if look.uhd {
                Text("4K").font(DiscFont.sans(15, .bold)).tracking(0.8)
                Text("ULTRA HD").font(DiscFont.sans(13, .medium)).tracking(2.8)
            } else {
                Text("BLU-RAY DISC").font(DiscFont.sans(13, .medium)).tracking(2.8)
            }
        }
        .foregroundStyle(.white)
        .frame(height: 30)
    }

    private var cover: some View {
        ZStack {
            Color(hex: 0x15120F)
            // Das Poster steht in voller Breite oben an. Sein eigener Titel liegt fast immer unten und verschwindet
            // im schwarzen Feld, darüber kommt das Logo. So steht der Titel nicht doppelt hinter dem Text.
            // Fester Rahmen: ein füllendes Bild würde sonst den Stapel größer machen und unten Text abschneiden.
            QuietImage(url: label.poster)
                .frame(width: 254, height: 381)
                .frame(width: 254, height: 304, alignment: .top)
                .clipped()
            LinearGradient(
                stops: [
                    .init(color: .black.opacity(0.35), location: 0), .init(color: .clear, location: 0.2),
                    .init(color: .clear, location: 0.4), .init(color: Color(hex: 0x0A0603).opacity(0.86), location: 0.62),
                    .init(color: Color(hex: 0x0A0603), location: 0.72), .init(color: Color(hex: 0x0A0603), location: 1),
                ],
                startPoint: .top, endPoint: .bottom
            )
            VStack(spacing: 0) {
                if !label.cast.isEmpty {
                    Text(label.cast.prefix(3).joined(separator: "   ").uppercased())
                        .font(DiscFont.condensed(9.5, .medium))
                        .tracking(1.6)
                        .lineLimit(1)
                        .minimumScaleFactor(0.6)
                        .padding(.top, 9)
                        .padding(.horizontal, 10)
                }
                // Der Werbesatz steht wie auf echten Hüllen oben, unten ist der Platz für Titel und Angaben.
                if let tagline = label.tagline {
                    Text(tagline.uppercased())
                        .font(DiscFont.condensed(8, .light))
                        .tracking(2)
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                        .foregroundStyle(.white.opacity(0.9))
                        .padding(.top, 4)
                        .padding(.horizontal, 14)
                }
                Spacer(minLength: 0)
                DiscTitle(label: label, maxWidth: 200, maxHeight: 50, fontSize: 24)
                    .shadow(color: .black.opacity(0.7), radius: 6, y: 2)
                if let line = label.seasonLine {
                    Text(line).font(DiscFont.sans(9, .medium)).tracking(3).padding(.top, 5)
                }
                Text(label.billing)
                    .font(DiscFont.condensed(6, .light))
                    .tracking(0.35)
                    .lineSpacing(0.5)
                    .multilineTextAlignment(.center)
                    .lineLimit(5)
                    .minimumScaleFactor(0.8)
                    .foregroundStyle(.white.opacity(0.82))
                    .padding(.top, 10)
                    .padding(.horizontal, 18)
                HStack(alignment: .center, spacing: 6) {
                    if let rating = label.rating {
                        RatingBadge(rating: rating)
                    }
                    Spacer(minLength: 0)
                    Text(specLine)
                        .font(DiscFont.mono(6.5))
                        .foregroundStyle(.white.opacity(0.85))
                        .lineLimit(1)
                    Spacer(minLength: 0)
                    if let studio = label.studio {
                        Text(studio.uppercased())
                            .font(DiscFont.condensed(8, .semibold))
                            .tracking(1.6)
                            .lineLimit(1)
                            .minimumScaleFactor(0.6)
                            .frame(maxWidth: 80, alignment: .trailing)
                    }
                }
                .frame(height: 24)
                .padding(.horizontal, 9)
                .padding(.top, 8)
                .padding(.bottom, 7)
            }
            .foregroundStyle(.white)
            .frame(width: 254, height: 304)
        }
        .frame(width: 254, height: 304)
    }

    private var specLine: String {
        [label.runtimeMinutes.map { "\($0) MIN" }, label.year, look.format].compactMap { $0 }.joined(separator: " · ")
    }
}

// MARK: Disc

/// Ring zwischen zwei Radien, als Anteil des halben Durchmessers.
struct DiscRing: Shape {
    var inner: CGFloat
    var outer: CGFloat = 1

    func path(in rect: CGRect) -> Path {
        let radius = min(rect.width, rect.height) / 2
        let center = CGPoint(x: rect.midX, y: rect.midY)
        var path = Path()
        path.addEllipse(in: CGRect(x: center.x - radius * outer, y: center.y - radius * outer, width: 2 * radius * outer, height: 2 * radius * outer))
        path.addEllipse(in: CGRect(x: center.x - radius * inner, y: center.y - radius * inner, width: 2 * radius * inner, height: 2 * radius * inner))
        return path
    }
}

/// Schrift entlang eines Kreises. Mit Mono-Schrift hat jedes Zeichen dieselbe Breite, das hält die Rechnung einfach.
private struct CurvedText: View {
    let text: String
    /// Abstand zur Mitte in Entwurfspunkten (Disc 300 × 300).
    let radius: CGFloat
    let size: CGFloat
    /// Oben liest man von außen, unten von innen.
    let top: Bool
    var color: Color = .white.opacity(0.8)

    var body: some View {
        let characters = Array(text)
        let advance = size * 0.62
        let step = advance / radius
        let span = step * CGFloat(max(0, characters.count - 1))
        ZStack {
            ForEach(Array(characters.enumerated()), id: \.offset) { index, character in
                let offset = CGFloat(index) * step - span / 2
                let angle = top ? -CGFloat.pi / 2 + offset : CGFloat.pi / 2 - offset
                Text(String(character))
                    .font(DiscFont.mono(size, .medium))
                    .foregroundStyle(color)
                    .rotationEffect(.radians(Double(top ? angle + .pi / 2 : angle - .pi / 2)))
                    .position(x: 150 + radius * cos(angle), y: 150 + radius * sin(angle))
            }
        }
        .frame(width: 300, height: 300)
    }
}

/// Läuft beim Pausieren weich an und beim Fortsetzen weich aus. Nicht beobachtet, damit nicht jedes Bild die Ansicht neu baut.
final class DiscSpin {
    private(set) var angle: Double = 0
    private var speed: Double = 0
    private var last: Date?

    func angle(at date: Date, spinning: Bool, period: Double) -> Double {
        let dt = min(0.05, max(0, date.timeIntervalSince(last ?? date)))
        last = date
        let target = spinning ? 360 / max(1, period) : 0
        let rate = target > speed ? 1.6 : 2.4
        speed += (target - speed) * (1 - exp(-dt * rate))
        if speed < 0.05, !spinning { speed = 0 }
        angle = (angle + speed * dt).truncatingRemainder(dividingBy: 360)
        return angle
    }
}

/// Die Disc. Der Aufdruck dreht sich, Spiegelung und Nabe bleiben stehen, wie bei einer echten Disc im Licht.
struct SpinningDisc: View {
    let label: DiscLabel
    let look: DiscLook
    let diameter: CGFloat
    var spinning: Bool
    var period: Double = 6
    @State private var spin = DiscSpin()
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 60, paused: reduceMotion)) { context in
            DiscFace(label: label, look: look, angle: spin.angle(at: context.date, spinning: spinning && !reduceMotion, period: period))
        }
        .frame(width: DiscGeometry.discSize, height: DiscGeometry.discSize)
        .scaleEffect(diameter / DiscGeometry.discSize, anchor: .topLeading)
        .frame(width: diameter, height: diameter, alignment: .topLeading)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Disc \(label.title)")
        .accessibilityValue(spinning ? "dreht" : "steht")
        .accessibilityIdentifier("disc")
    }
}

/// Aufbau wie bei einer gepressten Disc, in Anteilen des Radius:
/// Loch bis 0,125, klare Nabe bis 0,26, Spiegelring bis 0,36, Aufdruck bis 0,975, klarer Rand.
private enum DiscZones {
    static let hole: CGFloat = 0.125
    static let hub: CGFloat = 0.26
    static let mirror: CGFloat = 0.36
    static let print: CGFloat = 0.975
}

private struct DiscFace: View {
    let label: DiscLabel
    let look: DiscLook
    let angle: Double

    private var usesScan: Bool { look.print == .scan && label.discArt != nil }

    var body: some View {
        ZStack {
            // Schatten auf dem Untergrund.
            DiscRing(inner: DiscZones.hole)
                .fill(Color.black.opacity(0.55), style: FillStyle(eoFill: true))
                .blur(radius: 9)
                .offset(y: 7)
            // Klarer Kunststoff: Nabe und Außenrand.
            DiscRing(inner: DiscZones.hole)
                .fill(Color(white: 0.78, opacity: 0.32), style: FillStyle(eoFill: true))
            // Spiegelnde Schicht. Bei der Datenseite reicht sie bis an den Rand.
            DiscRing(inner: DiscZones.hub, outer: look.print == .data && !usesScan ? DiscZones.print : DiscZones.mirror)
                .fill(mirror, style: FillStyle(eoFill: true))
            Group {
                if usesScan {
                    QuietImage(url: label.discArt, mode: .fit)
                        .frame(width: 300, height: 300)
                        .mask(DiscRing(inner: DiscZones.hub).fill(style: FillStyle(eoFill: true)))
                } else if look.print == .data {
                    engraving
                } else {
                    engraving
                    coverPrint
                }
            }
            .rotationEffect(.degrees(angle))
            // Licht: auf dem Spiegel ein Regenbogen, auf dem Aufdruck nur ein matter Glanz.
            if look.print == .data && !usesScan {
                DiscRing(inner: DiscZones.hub, outer: DiscZones.print)
                    .fill(AngularGradient(colors: Self.rainbow, center: .center, angle: .degrees(20)), style: FillStyle(eoFill: true))
                    .opacity(0.5)
            } else {
                DiscRing(inner: DiscZones.hub, outer: DiscZones.mirror)
                    .fill(AngularGradient(colors: Self.rainbow, center: .center, angle: .degrees(20)), style: FillStyle(eoFill: true))
                    .opacity(0.35)
            }
            DiscRing(inner: DiscZones.hole)
                .fill(LinearGradient(
                    stops: [
                        .init(color: .white.opacity(0.28), location: 0), .init(color: .white.opacity(0), location: 0.35),
                        .init(color: .white.opacity(0), location: 0.7), .init(color: .white.opacity(0.1), location: 0.85),
                        .init(color: .white.opacity(0), location: 1),
                    ],
                    startPoint: .topLeading, endPoint: .bottomTrailing
                ), style: FillStyle(eoFill: true))
            edges
        }
        .frame(width: 300, height: 300)
        .compositingGroup()
    }

    static let rainbow: [Color] = ([0xFFC6E4, 0xBFEAFF, 0xFFF4B8, 0xD3C2FF, 0xB4F3D8, 0xFFC6E4, 0xBFEAFF, 0xFFF4B8, 0xD3C2FF, 0xB4F3D8, 0xFFC6E4] as [UInt32])
        .map { Color(hex: $0) }

    private var mirror: AngularGradient {
        AngularGradient(
            colors: [Color(hex: 0xD9DEE4), Color(hex: 0x9EA5AE), Color(hex: 0xF2F4F7), Color(hex: 0xA9B0B9), Color(hex: 0xE4E8EC), Color(hex: 0x959CA6), Color(hex: 0xD9DEE4)],
            center: .center
        )
    }

    /// Eingeprägte Kennung im Spiegelring, wie bei jeder gepressten Disc.
    private var engraving: some View {
        CurvedText(
            text: "\(look.uhd ? "BD-66" : "BD-50") · IFPI L\(label.title.unicodeScalars.reduce(0) { $0 + Int($1.value) } % 900 + 100) · \(label.title.uppercased().prefix(18)) · 1",
            radius: 46.5, size: 3.6, top: true, color: Color(hex: 0x3C434D, opacity: 0.7)
        )
    }

    /// Kanten: Loch, Stapelring, Ende des Spiegels und der Außenrand.
    private var edges: some View {
        ZStack {
            Circle().stroke(Color.white.opacity(0.55), lineWidth: 0.8).frame(width: 300 * DiscZones.hole, height: 300 * DiscZones.hole)
            Circle().stroke(Color.white.opacity(0.28), lineWidth: 2.2).frame(width: 300 * 0.2, height: 300 * 0.2)
            Circle().stroke(Color.black.opacity(0.18), lineWidth: 0.6).frame(width: 300 * DiscZones.hub, height: 300 * DiscZones.hub)
            Circle().stroke(Color.white.opacity(0.35), lineWidth: 0.8).frame(width: 300 - 1, height: 300 - 1)
        }
        .allowsHitTesting(false)
    }

    /// Ganzflächiger Druck wie auf einer Kauf-Disc: Szenenbild, oben das Logo, unten Format, Freigabe und Studio,
    /// am Rand der Rechtehinweis. Alles liegt im Druckbereich zwischen Spiegelring und Rand.
    private var coverPrint: some View {
        ZStack {
            ZStack {
                Color(hex: 0x0E0C0A)
                if let backdrop = label.backdrop {
                    QuietImage(url: backdrop)
                        .frame(width: 300, height: 300)
                        .clipped()
                } else {
                    QuietImage(url: label.poster)
                        .frame(width: 300, height: 450)
                        .offset(y: 40)
                }
                LinearGradient(
                    stops: [
                        .init(color: .black.opacity(0.45), location: 0), .init(color: .clear, location: 0.36),
                        .init(color: .clear, location: 0.6), .init(color: .black.opacity(0.7), location: 0.86),
                        .init(color: .black.opacity(0.8), location: 1),
                    ],
                    startPoint: .top, endPoint: .bottom
                )
            }
            .frame(width: 300, height: 300)
            .mask(DiscRing(inner: DiscZones.mirror, outer: DiscZones.print).fill(style: FillStyle(eoFill: true)))

            // Weicher dunkler Grund unter dem Logo, damit auch dünne Schriftzüge auf unruhigen Bildern stehen.
            Ellipse()
                .fill(Color.black.opacity(0.5))
                .frame(width: 190, height: 62)
                .blur(radius: 14)
                .position(x: 150, y: label.season == nil ? 64 : 60)
                .mask(DiscRing(inner: DiscZones.mirror, outer: DiscZones.print).fill(style: FillStyle(eoFill: true)))
            DiscTitle(label: label, maxWidth: 170, maxHeight: 48, fontSize: 18)
                .position(x: 150, y: label.season == nil ? 64 : 58)
            if let line = label.seasonLine {
                Text(line).font(DiscFont.sans(6.5, .medium)).tracking(2.4).foregroundStyle(.white)
                    .position(x: 150, y: 86)
            }

            formatMark
                .position(x: 150, y: 220)
            HStack(spacing: 0) {
                if let rating = label.rating {
                    RatingBadge(rating: rating, size: 15)
                }
                Spacer(minLength: 0)
                if let studio = label.studio {
                    Text(studio.uppercased())
                        .font(DiscFont.condensed(7, .semibold))
                        .tracking(1.2)
                        .foregroundStyle(.white.opacity(0.92))
                        .lineLimit(2)
                        .multilineTextAlignment(.trailing)
                        .frame(width: 56, alignment: .trailing)
                }
            }
            .frame(width: 150)
            .position(x: 150, y: 244)
            CurvedText(
                text: "© \(label.year ?? "") \(label.studio?.uppercased() ?? "") · ALLE RECHTE VORBEHALTEN",
                radius: 137, size: 3.8, top: false, color: .white.opacity(0.7)
            )
        }
        .frame(width: 300, height: 300)
    }

    /// Formatzeichen wie auf dem Etikett: „4K ULTRA HD“ oder „BLU-RAY DISC“.
    private var formatMark: some View {
        HStack(spacing: 3) {
            if look.uhd {
                Text("4K").font(DiscFont.sans(10, .bold))
                VStack(alignment: .leading, spacing: -1) {
                    Text("ULTRA").font(DiscFont.sans(4.2, .bold)).tracking(0.6)
                    Text("HD").font(DiscFont.sans(4.2, .bold)).tracking(0.6)
                }
            } else {
                Text("BLU-RAY").font(DiscFont.sans(6.4, .bold)).tracking(0.4)
                Text("DISC").font(DiscFont.sans(6.4, .medium)).tracking(0.4)
            }
        }
        .foregroundStyle(.white)
        .shadow(color: .black.opacity(0.6), radius: 2)
    }
}

/// Hülle mit Disc dahinter, die nach dem Erscheinen herausgleitet. `towardLeading`: nach links heraus.
struct CaseWithDisc: View {
    let label: DiscLabel
    let look: DiscLook
    let caseWidth: CGFloat
    var spinning: Bool
    var period: Double
    var towardLeading = false
    /// Wie weit die Disc herausschaut, als Anteil ihres Durchmessers.
    var reach: CGFloat = 0.72
    @State private var out = false

    var body: some View {
        let height = DiscGeometry.caseHeight(forWidth: caseWidth)
        let diameter = caseWidth * DiscGeometry.discToCase
        let shift = diameter * reach * (towardLeading ? -1 : 1)
        ZStack {
            SpinningDisc(label: label, look: look, diameter: diameter, spinning: spinning, period: period)
                .offset(x: out ? shift : 0)
            BluRayCase(label: label, look: look, width: caseWidth)
        }
        .frame(width: caseWidth, height: height)
        .padding(towardLeading ? .leading : .trailing, abs(shift))
        .onAppear {
            withAnimation(.spring(duration: 0.8, bounce: 0.12).delay(0.3)) { out = true }
        }
        .onChange(of: spinning) { _, isSpinning in
            withAnimation(.spring(duration: 0.7, bounce: 0.08).delay(isSpinning ? 0.2 : 0)) { out = isSpinning }
        }
    }
}
#endif
