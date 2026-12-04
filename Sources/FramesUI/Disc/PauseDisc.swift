#if canImport(SwiftUI)
import SwiftUI
import FramesCore

/// Lädt die Beschriftung für Hülle und Disc des laufenden Titels. Zuerst steht da, was das Addon mitbringt,
/// dann füllen TMDB, Wikidata und fanart.tv die Lücken.
@MainActor @Observable
final class PauseDiscModel {
    private(set) var label: DiscLabel?

    func load(_ request: DiscRequest, metaReady: Bool, model: AppModel) async {
        if label?.title != request.title || label?.season != request.season {
            label = request.base
        }
        // Regie und Poster kommen mit der Seite des Titels. Kommt die nicht, wird trotzdem nachgeschlagen.
        if !metaReady { try? await Task.sleep(for: .seconds(3)) }
        guard !Task.isCancelled else { return }
        let full = await model.discLabel(for: request)
        guard !Task.isCancelled else { return }
        label = full
    }
}

extension PlayerRoute {
    /// Was der Player über den Titel weiß, als Anfrage für die Beschriftung.
    func discRequest(meta: Meta?) -> DiscRequest {
        let parts = item.videoId.split(separator: ":")
        let season = item.type == "series" && parts.count >= 3 ? Int(parts[parts.count - 2]) : nil
        return DiscRequest(
            metaId: item.metaId,
            isSeries: item.type == "series",
            title: meta?.name ?? item.name,
            season: season,
            year: item.year.map(String.init) ?? meta?.releaseInfo,
            runtime: item.runtimeMinutes.map { "\($0) min" } ?? meta?.runtime,
            cast: item.cast.isEmpty ? (meta?.cast ?? []) : item.cast,
            directors: meta?.directors ?? [],
            poster: item.poster.flatMap(URL.init(string:)) ?? meta?.poster,
            logo: meta?.logo,
            backdrop: meta?.background
        )
    }
}

/// Ruhebild: nach einer Weile in der Pause dunkelt das Bild ab, links stehen Titel und Stand,
/// rechts liegt die Hülle mit der Disc, die sich langsam dreht.
struct PauseScreensaver: View {
    let label: DiscLabel
    let look: DiscLook
    let subtitle: String?
    let time: Double
    let duration: Double
    let period: Double

    var body: some View {
        GeometryReader { proxy in
            let size = proxy.size
            let ratio = DiscGeometry.caseSize.width / DiscGeometry.caseSize.height
            if size.width > size.height * 1.2 {
                // Quer: links die Angaben, rechts Hülle und Disc.
                let caseWidth = min(size.height * 0.62 * ratio, size.width * 0.25)
                HStack(alignment: .center, spacing: Signal.pt(40)) {
                    details
                        .frame(maxWidth: .infinity, alignment: .leading)
                    CaseWithDisc(label: label, look: look, caseWidth: caseWidth, spinning: true, period: period, towardLeading: true, reach: 0.5)
                }
                .padding(.horizontal, max(28, Signal.pt(110)))
                .frame(width: size.width, height: size.height)
            } else {
                // Hochkant: Hülle und Disc oben, die Angaben darunter.
                let caseWidth = min(size.width * 0.42, size.height * 0.36 * ratio)
                VStack(alignment: .leading, spacing: 28) {
                    CaseWithDisc(label: label, look: look, caseWidth: caseWidth, spinning: true, period: period, towardLeading: false, reach: 0.5)
                        .frame(maxWidth: .infinity)
                    details
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(.horizontal, 28)
                .frame(width: size.width, height: size.height)
            }
        }
        .background {
            ZStack {
                Color.black.opacity(0.72)
                RadialGradient(
                    colors: [Color.black.opacity(0), Color.black.opacity(0.6)],
                    center: .trailing, startRadius: 0, endRadius: 900
                )
            }
            .ignoresSafeArea()
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("disc-ruhebild")
    }

    private var details: some View {
        VStack(alignment: .leading, spacing: Signal.pt(14)) {
            SignalEyebrow("Pausiert")
            DiscHeadline(label: label)
            if let subtitle, subtitle != label.year {
                Text(subtitle.uppercased())
                    .font(.signalMono(20, .medium))
                    .foregroundStyle(Signal.Palette.textMuted)
                    .lineLimit(1)
            }
            if !facts.isEmpty {
                Text(facts)
                    .font(.signalMono(18))
                    .foregroundStyle(Signal.Palette.text.opacity(0.85))
                    .lineLimit(2)
            }
            if let tagline = label.tagline {
                Text("„\(tagline)“")
                    .font(.signal(24, .medium))
                    .foregroundStyle(Signal.Palette.text.opacity(0.9))
                    .lineLimit(2)
            }

            VStack(alignment: .leading, spacing: Signal.pt(10)) {
                GeometryReader { bar in
                    ZStack(alignment: .leading) {
                        Capsule().fill(Color.white.opacity(0.18))
                        Capsule().fill(Signal.Palette.limeFill).frame(width: bar.size.width * fraction)
                    }
                }
                .frame(maxWidth: max(160, Signal.pt(520)))
                .frame(height: max(3, Signal.pt(6)))
                Text("\(formatPlaybackTime(time))  /  \(formatPlaybackTime(duration))")
                    .font(.signalMono(20, .medium))
                    .foregroundStyle(Signal.Palette.text)
                if let end = endLine {
                    Text(end)
                        .font(.signalMono(18))
                        .foregroundStyle(Signal.Palette.textMuted)
                }
            }
            .padding(.top, Signal.pt(16))

            Text(hint)
                .font(.signalMono(16, .medium))
                .foregroundStyle(Signal.Palette.lime.opacity(0.85))
                .padding(.top, Signal.pt(22))
            Text("ANGABEN · \(label.sources.joined(separator: " · ").uppercased())")
                .font(.signalMono(13))
                .foregroundStyle(Signal.Palette.textMuted.opacity(0.8))
                .accessibilityIdentifier("disc-quellen")
        }
    }

    private var fraction: CGFloat { duration > 0 ? CGFloat(min(1, max(0, time / duration))) : 0 }

    private var facts: String {
        [label.year, label.rating.map { $0.allSatisfy(\.isNumber) ? "FSK \($0)" : $0 }, label.studio?.uppercased(), label.director.map { "REGIE \($0.uppercased())" }]
            .compactMap { $0 }
            .joined(separator: "  ·  ")
    }

    private var endLine: String? {
        guard duration > 0 else { return nil }
        let left = max(0, duration - time)
        let end = Date().addingTimeInterval(left).formatted(date: .omitted, time: .shortened)
        let hours = Int(left) / 3600, minutes = (Int(left) % 3600) / 60
        let rest = hours > 0 ? "\(hours) H \(minutes) MIN" : "\(minutes) MIN"
        return "ENDE UM \(end)  ·  NOCH \(rest)"
    }

    private var hint: String {
        #if os(tvOS)
        "AUSWÄHLEN · WEITER     ANDERE TASTE · BEDIENUNG"
        #else
        "TIPPEN · BEDIENUNG"
        #endif
    }
}

/// Titel als Logo oder in großer Schrift.
private struct DiscHeadline: View {
    let label: DiscLabel

    var body: some View {
        Group {
            if let logo = label.logo {
                AsyncImage(url: logo) { phase in
                    if case .success(let image) = phase {
                        image.resizable().aspectRatio(contentMode: .fit)
                    } else {
                        text
                    }
                }
                .frame(maxWidth: max(200, Signal.pt(560)), maxHeight: max(60, Signal.pt(150)), alignment: .leading)
            } else {
                text
            }
        }
        .shadow(color: .black.opacity(0.6), radius: 12, y: 4)
    }

    private var text: some View {
        Text(label.title)
            .font(.signal(64, .bold))
            .tracking(-0.03 * Signal.text(64))
            .foregroundStyle(Signal.Palette.text)
            .lineLimit(2)
            .minimumScaleFactor(0.6)
    }
}

/// Disc in der Mitte: auf dem Fernseher anstelle der Pausenanzeige, auf dem iPhone als Taste „Weiter“.
struct PauseCenterDisc: View {
    let label: DiscLabel
    let look: DiscLook
    let diameter: CGFloat
    let period: Double
    var caption: String?

    var body: some View {
        VStack(spacing: Signal.pt(18)) {
            SpinningDisc(label: label, look: look, diameter: diameter, spinning: true, period: period)
                .shadow(color: .black.opacity(0.5), radius: 30, y: 16)
            if let caption {
                Text(caption)
                    .font(.signalMono(17, .medium))
                    .foregroundStyle(Signal.Palette.text)
                    .padding(.horizontal, Signal.pt(16))
                    .padding(.vertical, Signal.pt(6))
                    .background(Color.black.opacity(0.55), in: Capsule())
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("pause-disc")
    }
}
#endif
