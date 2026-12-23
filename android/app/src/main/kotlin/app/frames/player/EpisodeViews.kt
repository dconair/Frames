package app.frames.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.frames.LocalAppModel
import app.frames.core.MediaSegment
import app.frames.core.Video
import app.frames.design.*
import app.frames.screens.LocalPageInsets
import app.frames.screens.SeasonPicker

/**
 * Unten rechts: „Intro überspringen“ und im Abspann die Karte zur nächsten Folge.
 * Beides steht auch ohne eingeblendete Bedienung und rückt nach oben, solange die Zeitleiste zu sehen ist.
 *
 * `deckHeight` ist die Höhe der eingeblendeten Zeitleiste mit ihren Tasten, `null` ohne Bedienung.
 */
@Composable
fun EpisodeOverlay(
    session: PlayerSession, flow: EpisodeFlow, deckHeight: Dp?, isOpen: Boolean, focus: FocusRequester,
    skip: (Boolean) -> Unit, toButtons: () -> Unit, toSurface: () -> Unit,
) {
    val settings = LocalAppModel.current.settings
    val insets = LocalPageInsets.current
    // Am Handy bringt die hohe Griffzone der Zeitleiste ihren Abstand schon mit.
    val deckGap = if (Signal.isTv) Signal.pt(28) else 0.dp
    val bottom by animateDpAsState((if (deckHeight != null) deckHeight + Signal.atLeast(16, 56) + deckGap else Signal.atLeast(24, 80)) + insets.bottom, Signal.Motion.sheet(), label = "höhe")
    val appear = slideInHorizontally(Signal.Motion.sheet()) { it / 3 } + fadeIn()
    val vanish = slideOutHorizontally(Signal.Motion.sheet()) { it / 3 } + fadeOut()
    Column(
        Modifier.fillMaxSize().padding(horizontal = Signal.atLeast(20, 80)).padding(bottom = bottom.coerceAtLeast(0.dp)),
        Arrangement.spacedBy(Signal.pt(16), Alignment.Bottom), Alignment.End,
    ) {
        if (deckHeight == null) session.flash?.let { Text(it, signalMono(22, 700, Signal.Palette.accent), maxLines = 1) }
        val card = flow.card
        AnimatedVisibility(card != null && isOpen, enter = appear, exit = vanish) {
            NextEpisodeCard(flow, Modifier.focusRequester(focus).focusGroup(), { flow.playNext(settings) }) {
                flow.dismissCard()
                toSurface()
            }
        }
        var kept by remember { mutableStateOf<MediaSegment?>(null) }
        if (flow.activeSkip != null) kept = flow.activeSkip
        AnimatedVisibility(card == null && flow.activeSkip != null && isOpen, enter = appear, exit = vanish) {
            val segment = kept ?: return@AnimatedVisibility
            val remaining = flow.skipRemaining
            Row(
                Modifier.onPreviewKeyEvent { event ->
                    // Hoch führt ins Bild, runter zu den Tasten. Seitwärts wechselt zwischen den beiden Tasten, sonst wird gesprungen.
                    if (!Signal.isTv) return@onPreviewKeyEvent false
                    val action: (() -> Unit)? = when (event.key) {
                        Key.DirectionUp -> toSurface
                        Key.DirectionDown -> toButtons
                        Key.DirectionLeft -> if (remaining == null) ({ skip(false) }) else null
                        Key.DirectionRight -> if (remaining == null) ({ skip(true) }) else null
                        else -> null
                    }
                    if (event.type == KeyEventType.KeyDown) action?.invoke()
                    action != null
                },
                Arrangement.spacedBy(Signal.Control.spacing),
            ) {
                // Während der Verlauf läuft: wer den Abschnitt doch sehen will, bleibt mit „Ansehen“ drin.
                if (remaining != null) SignalButton("ANSEHEN", flow::watchSegment)
                CountdownButton("${segment.kind.skipLabel}  »", remaining, flow.skipTotal, Modifier.focusRequester(focus)) {
                    flow.skip(segment)
                    toSurface()
                }
            }
        }
    }
}

/** Taste, die sich bis zum Ende des Countdowns von links nach rechts füllt. Ohne Countdown ist sie ganz gefüllt. */
@Composable
private fun CountdownButton(label: String, remaining: Int?, total: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val target = if (remaining == null) 1f else (total - remaining + 1f) / total
    val progress by animateFloatAsState(target, if (remaining == null) Signal.Motion.sheet() else Signal.Motion.linear(1000), label = "countdown")
    SignalButton(label, onClick, modifier, progress = progress)
}

/** Karte im Abspann: Vorschaubild, Code und Titel der Folge, darunter die Taste mit dem Countdown. */
@Composable
private fun NextEpisodeCard(flow: EpisodeFlow, modifier: Modifier, onPlay: () -> Unit, onDismiss: () -> Unit) {
    val video = flow.cardVideo ?: return
    val shape = RoundedCornerShape(12.dp)
    val accent = Signal.Palette.accent
    var state by remember { mutableStateOf(flow.card) }
    if (flow.card != null) state = flow.card
    Column(
        modifier.widthIn(max = Signal.atLeast(340, 640)).dropShadow(shape, Shadow(24.dp, Color.Black.copy(alpha = 0.6f), offset = DpOffset(0.dp, 10.dp)))
            .background(Signal.Palette.sidebar, shape).border(1.dp, Signal.Palette.border, shape)
            .drawBehind { drawRect(accent, Offset(0f, 12.dp.toPx()), Size(3.dp.toPx(), size.height - 24.dp.toPx())) }
            .padding(Signal.pt(20)),
        Arrangement.spacedBy(Signal.pt(14)),
    ) {
        Row(Modifier, Arrangement.spacedBy(Signal.pt(16))) {
            Thumbnail(video, Modifier.size(Signal.pt(190), Signal.pt(107)))
            Column(Modifier, Arrangement.spacedBy(Signal.pt(6))) {
                SignalEyebrow(if (video.id == flow.next?.id) "Nächste Folge" else "Folge")
                video.code?.let { Text(it, signalMono(16, 700, Signal.Palette.accent), maxLines = 1) }
                Text(video.title, signal(24, 600), maxLines = 2)
            }
        }
        when (val shown = state) {
            is EpisodeFlow.Card.Counting -> SignalFlow(spacing = Signal.Control.spacing) {
                CountdownButton("▶  NÄCHSTE FOLGE  ${shown.remaining}", shown.remaining, EpisodeFlow.COUNTDOWN, onClick = onPlay)
                SignalButton("ABSPANN ANSEHEN", onDismiss)
            }
            EpisodeFlow.Card.Waiting -> SignalFlow(spacing = Signal.Control.spacing) {
                SignalButton("▶  NÄCHSTE FOLGE", onPlay, kind = ButtonKind.PRIMARY)
                SignalButton("SCHLIESSEN", onDismiss)
            }
            EpisodeFlow.Card.Loading -> Row(Modifier.heightIn(min = Signal.Control.height), Arrangement.spacedBy(Signal.pt(12)), Alignment.CenterVertically) {
                SignalSpinner(Signal.atLeast(18, 32))
                Text("QUELLE WIRD GESUCHT", signalMono(16, color = Signal.Palette.textMuted), maxLines = 1)
            }
            EpisodeFlow.Card.NoSource -> Column(Modifier, Arrangement.spacedBy(Signal.pt(10))) {
                Text("KEINE DIREKTE QUELLE FÜR DIESE FOLGE", signalMono(15, color = Signal.Palette.danger))
                SignalButton("SCHLIESSEN", onDismiss)
            }
            null -> Unit
        }
    }
}

@Composable
private fun Thumbnail(video: Video, modifier: Modifier) =
    ChainedImage(listOfNotNull(video.thumbnail), modifier.clip(RoundedCornerShape(6.dp)).background(Signal.Palette.background), ImageSize.THUMB)

/** Staffeln und Folgen zum Durchblättern, rechts im Player. Die laufende Folge ist markiert. */
@Composable
fun EpisodesPanel(flow: EpisodeFlow, onSelect: (Video) -> Unit, onClose: () -> Unit) {
    val meta = flow.meta
    var season by remember { mutableStateOf<Int?>(null) }
    val current = season ?: flow.currentVideoId?.let { meta?.video(it) }?.season ?: meta?.seasons?.firstOrNull() ?: 1
    PlayerPanel(Signal.atLeast(420, 820), "Player // Folgen", onClose, header = {
        if (meta != null) {
            Text(meta.name, signal(32, 700), maxLines = 1)
            if (meta.seasons.size > 1) Box(Modifier.bleed(10.dp)) { SeasonPicker(meta.seasons, current, 10.dp) { season = it } }
        }
    }) {
        if (meta == null) return@PlayerPanel SignalNotice("Folgen werden geladen", isLoading = true)
        val episodes = meta.episodes(current)
        val list = rememberLazyListState()
        LaunchedEffect(current) { list.scrollToItem(maxOf(0, episodes.indexOfFirst { it.id == flow.currentVideoId } - 1)) }
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(vertical = Signal.pt(10)), verticalArrangement = Arrangement.spacedBy(Signal.pt(10))) {
            items(episodes, { it.id }) { episode ->
                val isPlaying = episode.id == flow.currentVideoId
                SignalCard({ if (!isPlaying) onSelect(episode) else onClose() }, radius = 8.dp, grows = false) { EpisodeLine(episode, isPlaying) }
            }
        }
    }
}

@Composable
private fun EpisodeLine(episode: Video, isPlaying: Boolean) = Row(
    Modifier.fillMaxWidth().signalPanel(isPlaying).padding(Signal.pt(12)), Arrangement.spacedBy(Signal.pt(18)), Alignment.CenterVertically,
) {
    val shape = RoundedCornerShape(6.dp)
    Box {
        Thumbnail(episode, Modifier.size(Signal.pt(200), Signal.pt(112)).then(if (isPlaying) Modifier.border(2.dp, Signal.Palette.accent, shape) else Modifier))
    }
    Column(Modifier.weight(1f), Arrangement.spacedBy(Signal.pt(5))) {
        Row(Modifier, Arrangement.spacedBy(Signal.pt(10)), Alignment.CenterVertically) {
            episode.code?.let { Text(it, signalMono(15, color = Signal.Palette.accent), maxLines = 1) }
            if (isPlaying) SignalTag("LÄUFT")
        }
        Text(episode.title, signal(24, 600), maxLines = 1)
        episode.overview?.let { Text(it, signal(17, color = Signal.Palette.textMuted), maxLines = 2) }
    }
}
