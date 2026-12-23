package app.frames.disc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.frames.LocalAppModel
import app.frames.PlayerRoute
import app.frames.core.DiscLabel
import app.frames.core.DiscRequest
import app.frames.core.Meta
import app.frames.core.TorrentRef
import app.frames.core.formatPlaybackTime
import app.frames.design.*
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Was der Player über den Titel weiß, als Anfrage für die Beschriftung. */
fun PlayerRoute.discRequest(meta: Meta?): DiscRequest = DiscRequest(
    metaId = item.metaId,
    isSeries = item.type == "series",
    title = meta?.name ?: item.name,
    season = if (item.type == "series") TorrentRef.episode(item.videoId)?.season else null,
    year = item.year?.toString() ?: meta?.releaseInfo,
    runtime = item.runtimeMinutes?.let { "$it min" } ?: meta?.runtime,
    cast = item.cast.ifEmpty { meta?.cast.orEmpty() },
    directors = meta?.directors.orEmpty(),
    poster = item.poster ?: meta?.poster,
    logo = meta?.logo,
    backdrop = meta?.background ?: item.backdrop,
)

/**
 * Ruhebild: nach einer Weile in der Pause dunkelt das Bild ab, links stehen Titel und Stand,
 * rechts liegt die Hülle mit der Disc, die sich langsam dreht.
 */
@Composable
fun PauseScreensaver(label: DiscLabel, look: DiscLook, subtitle: String?, time: Double, duration: Double, period: Int) = BoxWithConstraints(
    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.82f)),
) {
    val ratio = 270f / 342f
    val tall = maxHeight
    val broad = maxWidth
    if (broad > tall * 1.2f) {
        Row(Modifier.fillMaxSize().padding(horizontal = Signal.atLeast(28, 110)), Arrangement.spacedBy(Signal.pt(40)), Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Details(label, subtitle, time, duration) }
            CaseWithDisc(label, look, min(tall * 0.62f * ratio, broad * 0.25f), true, period, toLeft = true, reach = 0.5f)
        }
    } else {
        // Hochkant: Hülle und Disc oben, die Angaben darunter.
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp), Arrangement.spacedBy(28.dp, Alignment.CenterVertically)) {
            CaseWithDisc(label, look, min(broad * 0.42f, tall * 0.36f * ratio), true, period, Modifier.align(Alignment.CenterHorizontally), reach = 0.5f)
            Details(label, subtitle, time, duration)
        }
    }
}

@Composable
private fun Details(label: DiscLabel, subtitle: String?, time: Double, duration: Double) = Column(Modifier, Arrangement.spacedBy(Signal.pt(14))) {
    SignalEyebrow("Pausiert")
    TitleLogo(label.title, listOfNotNull(label.logo), LocalAppModel.current.settings, Signal.atLeast(240, 560), Signal.atLeast(64, 150), fontSize = 64)
    if (subtitle != null && subtitle != label.year) Text(subtitle.uppercase(), signalMono(20, color = Signal.Palette.textMuted), maxLines = 1)
    val facts = listOfNotNull(
        label.year, label.rating?.let { if (it.all(Char::isDigit)) "FSK $it" else it }, label.studio?.uppercase(), label.director?.let { "REGIE ${it.uppercase()}" },
    )
    if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), signalMono(18, color = Signal.Palette.text.copy(alpha = 0.85f)), maxLines = 2)
    label.tagline?.let { Text("„$it“", signal(24, 500, Signal.Palette.text.copy(alpha = 0.9f)), maxLines = 2) }
    Column(Modifier.padding(top = Signal.pt(16)), Arrangement.spacedBy(Signal.pt(10))) {
        val fraction = if (duration > 0) (time / duration).toFloat() else 0f
        ProgressLine(fraction, Signal.atLeast(3, 6), Modifier.width(Signal.atLeast(240, 520)), Color.White.copy(alpha = 0.18f), true)
        Text("${formatPlaybackTime(time)}  /  ${formatPlaybackTime(duration)}", signalMono(20), maxLines = 1)
        if (duration > 0) {
            val left = maxOf(0.0, duration - time).toLong()
            val end = ZonedDateTime.now(ZoneId.systemDefault()).plusSeconds(left).format(DateTimeFormatter.ofPattern("HH:mm"))
            val rest = if (left >= 3600) "${left / 3600} H ${left % 3600 / 60} MIN" else "${left / 60} MIN"
            Text("ENDE UM $end  ·  NOCH $rest", signalMono(18, color = Signal.Palette.textMuted), maxLines = 1)
        }
    }
    Text(
        if (Signal.isTv) "AUSWÄHLEN · WEITER     ANDERE TASTE · BEDIENUNG" else "TIPPEN · BEDIENUNG",
        signalMono(16, color = Signal.Palette.accent.copy(alpha = 0.85f)), Modifier.padding(top = Signal.pt(22)), maxLines = 1,
    )
    Text("ANGABEN · ${label.sources.joinToString(" · ").uppercase()}", signalMono(13, color = Signal.Palette.textMuted.copy(alpha = 0.8f)), maxLines = 1)
}

/** Disc in der Mitte: am Fernseher anstelle der Pausenanzeige, auf dem Handy als Taste „Weiter“. */
@Composable
fun PauseCenterDisc(label: DiscLabel, look: DiscLook, diameter: Dp, period: Int, caption: String, modifier: Modifier = Modifier) =
    Column(modifier, Arrangement.spacedBy(Signal.pt(18)), Alignment.CenterHorizontally) {
        SpinningDisc(label, look, diameter, true, period)
        Text(
            caption, signalMono(17), Modifier.background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(horizontal = Signal.pt(16), vertical = Signal.pt(6)), maxLines = 1,
        )
    }
