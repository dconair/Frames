package app.frames.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.frames.LocalAppModel
import app.frames.PlayerRoute
import app.frames.StreamsRoute
import app.frames.core.SourcedStream
import app.frames.core.StreamFacets
import app.frames.core.StreamFilter
import app.frames.core.StreamInfo
import app.frames.core.StreamOrigin
import app.frames.core.StreamRanker
import app.frames.core.StreamSort
import app.frames.design.*
import kotlinx.coroutines.delay

/**
 * Quellen für einen Film oder eine Folge, die beste zuerst. Nur direkte Links, also Debrid, Webtor und Jellyfin.
 * Darüber Sortierung und Filter, gebaut aus dem, was die Liste wirklich enthält.
 */
@Composable
fun StreamsView(route: StreamsRoute) {
    val model = LocalAppModel.current
    val navigator = LocalNavigator.current
    val insets = LocalPageInsets.current
    val settings = model.settings
    // Alle abspielbaren Quellen, ungefiltert.
    var playable by remember { mutableStateOf<List<SourcedStream>?>(null) }
    var hiddenCount by remember { mutableStateOf(0) }
    var showsFilters by remember { mutableStateOf(false) }
    val firstRow = remember { FocusRequester() }
    LaunchedEffect(route) {
        val all = model.streams(route.item)
        val ranked = StreamRanker.ranked(all, model.settings)
        hiddenCount = all.size - ranked.size
        playable = ranked
        if (Signal.isTv) {
            // Sobald die Quellen da sind, gehört der Fokus auf die empfohlene.
            delay(150)
            runCatching { firstRow.requestFocus() }
        }
    }
    val all = playable
    val streams = remember(all, settings) { all?.let { settings.streamFilter.apply(StreamRanker.ranked(it, settings, settings.streamSort)) }.orEmpty() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val narrow = maxWidth < 700.dp
        // Das Bühnenbild der Detailseite läuft oben weiter und verläuft in den Grund.
        route.item.backdrop?.let { url ->
            val background = Signal.Palette.background
            ChainedImage(listOf(url), Modifier.fillMaxWidth().height(Signal.pt(560)).graphicsLayer { alpha = 0.45f }, ImageSize.BACKDROP, develops = false)
            Box(Modifier.fillMaxWidth().height(Signal.pt(560)).background(Brush.verticalGradient(listOf(background.copy(alpha = 0.2f), background))))
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(Signal.Page.horizontal, Signal.Page.top + insets.top, Signal.Page.horizontal, Signal.Page.bottom + insets.bottom),
            verticalArrangement = Arrangement.spacedBy(Signal.pt(10)),
        ) {
            item("kopf") {
                Column(Modifier.padding(bottom = Signal.pt(18)), Arrangement.spacedBy(Signal.pt(10))) {
                    SignalEyebrow(route.item.subtitle ?: "Quellen")
                    FittingText(route.item.name, signal(64, 700, tracking = -0.04), maxLines = 2, minimum = 0.6f)
                }
            }
            if (all == null) {
                item("lädt") { StreamSkeleton() }
                return@LazyColumn
            }
            if (all.isEmpty()) {
                item("leer") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        SignalNotice(
                            "Keine abspielbare Quelle",
                            when {
                                hiddenCount == 0 -> "Keines deiner Addons hat hierfür einen Stream."
                                model.isRealDebridConnected -> "Deine Addons liefern hierfür nur Torrents ohne Hash. Die kann auch Real-Debrid nicht abholen."
                                else -> "Deine Addons liefern hierfür nur Torrents. Verbinde Real-Debrid unter Einstellungen, dann holt Frames sie dort ab."
                            },
                        )
                        SignalButton("ZURÜCK", { navigator.pop() }, Modifier.focusRequester(firstRow), ButtonKind.PRIMARY)
                    }
                }
                return@LazyColumn
            }
            item("filter") { Box(Modifier.padding(bottom = Signal.pt(14))) { StreamControls(all, streams.size, showsFilters, narrow) { showsFilters = !showsFilters } } }
            if (streams.isEmpty()) {
                item("kein-treffer") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        SignalNotice("Kein Treffer mit diesen Filtern", "${all.size} Quellen sind da, aber keine passt zu deiner Auswahl.")
                        SignalButton("FILTER ZURÜCKSETZEN", { model.settings = settings.copy(streamFilter = StreamFilter()) }, Modifier.focusRequester(firstRow), ButtonKind.PRIMARY)
                    }
                }
            }
            itemsIndexed(streams, { _, it -> it.id }) { position, item ->
                SignalCard(
                    { item.stream.playableUrl?.let { navigator.push(PlayerRoute(it, item.stream.requestHeaders, route.item, StreamOrigin(item))) } },
                    (if (position == 0) Modifier.focusRequester(firstRow) else Modifier).animateItem().then(if (position < 12) Modifier.entrance(position, Signal.pt(30)) else Modifier),
                    8.dp, false,
                ) { StreamRow(item, position == 0 && settings.streamSort == StreamSort.RECOMMENDED, position == 0, route.item.runtimeMinutes, narrow) }
            }
            if (hiddenCount > 0 && streams.isNotEmpty()) {
                item("verborgen") {
                    Text("$hiddenCount WEITERE QUELLEN OHNE DIREKTEN LINK AUSGEBLENDET", signalMono(15, color = Signal.Palette.textMuted), Modifier.padding(top = Signal.pt(14)))
                }
            }
        }
    }
}

/** Die Leiste über der Liste: eine Taste, die Sortierung und Filter aufklappt, und daneben der Stand. */
@Composable
private fun StreamControls(playable: List<SourcedStream>, shown: Int, isOpen: Boolean, narrow: Boolean, toggle: () -> Unit) {
    val model = LocalAppModel.current
    val settings = model.settings
    val filter = settings.streamFilter
    val facets = remember(playable, filter) { StreamFacets(playable, filter) }
    fun change(next: StreamFilter) { model.settings = settings.copy(streamFilter = next) }
    fun <T> Set<T>.toggled(value: T): Set<T> = if (value in this) this - value else this + value

    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(Signal.pt(14))) {
        val summary = listOfNotNull(
            settings.streamSort.label, "${filter.activeCount} FILTER".takeIf { !filter.isEmpty },
            if (shown == playable.size) "$shown QUELLEN" else "$shown VON ${playable.size} QUELLEN",
        ).joinToString(" · ")
        SignalFlow(spacing = Signal.pt(16)) {
            SignalChip(if (isOpen) "SORTIEREN & FILTERN  ▴" else "SORTIEREN & FILTERN  ▾", false, onClick = toggle)
            Box(Modifier.heightIn(min = Signal.Control.compactHeight), Alignment.CenterStart) {
                Text(summary, signalMono(15, color = if (filter.isEmpty) Signal.Palette.textMuted else Signal.Palette.accent), maxLines = 1)
            }
        }
        AnimatedVisibility(isOpen, enter = fadeIn() + expandVertically(Signal.Motion.sheet()), exit = fadeOut() + shrinkVertically(Signal.Motion.sheet())) {
            Column(Modifier.fillMaxWidth().signalPanel().padding(Signal.pt(20)), Arrangement.spacedBy(Signal.pt(12))) {
                FilterGroup("Sortierung", StreamSort.entries, { it.label }, { it == settings.streamSort }, narrow, true) { model.settings = settings.copy(streamSort = it) }
                FilterGroup("Auflösung", facets.resolutions, { it.label }, { it in filter.resolutions }, narrow) { change(filter.copy(resolutions = filter.resolutions.toggled(it))) }
                FilterGroup("Bild", facets.pictures, { it.label }, { it in filter.pictures }, narrow) { change(filter.copy(pictures = filter.pictures.toggled(it))) }
                FilterGroup("Ton", facets.sounds, { it.label }, { it in filter.sounds }, narrow) { change(filter.copy(sounds = filter.sounds.toggled(it))) }
                FilterGroup("Fassung", facets.releases, { it.label }, { it in filter.releases }, narrow) { change(filter.copy(releases = filter.releases.toggled(it))) }
                FilterGroup("Quelle", facets.services, { it.label }, { it in filter.services }, narrow) { change(filter.copy(services = filter.services.toggled(it))) }
                FilterGroup("Sprache", facets.languages, StreamFilter::languageLabel, { it in filter.languages }, narrow) { change(filter.copy(languages = filter.languages.toggled(it))) }
            }
        }
    }
}

/** Eine Zeile mit Namen und Tasten. Gibt es nichts zu wählen, entfällt sie. */
@Composable
private fun <T> FilterGroup(
    title: String, options: List<T>, label: (T) -> String, isOn: (T) -> Boolean, narrow: Boolean, always: Boolean = false, choose: (T) -> Unit,
) {
    if (!always && options.size < 2 && options.none(isOn)) return
    val head = @Composable { modifier: Modifier -> Text(title.uppercase(), signalMono(15, 700, Signal.Palette.textMuted, 0.06), modifier, maxLines = 1) }
    val chips = @Composable { SignalFlow(spacing = Signal.atLeast(8, 10)) { options.forEach { SignalChip(label(it), isOn(it)) { choose(it) } } } }
    if (narrow) {
        Column(Modifier, Arrangement.spacedBy(Signal.pt(8))) {
            head(Modifier)
            chips()
        }
    } else {
        Row(Modifier, Arrangement.spacedBy(Signal.pt(16)), Alignment.CenterVertically) {
            head(Modifier.width(Signal.atLeast(96, 170)))
            chips()
        }
    }
}

@Composable
private fun StreamRow(item: SourcedStream, isRecommended: Boolean, isFirst: Boolean, runtimeMinutes: Int?, narrow: Boolean) {
    val detail = (item.stream.filename ?: item.stream.title ?: item.stream.name).orEmpty().lineSequence().firstOrNull().orEmpty()
    val title = @Composable {
        Column(Modifier, Arrangement.spacedBy(Signal.pt(6))) {
            Row(Modifier, Arrangement.spacedBy(Signal.pt(12)), Alignment.CenterVertically) {
                Text(item.addonName, signal(26, 600), Modifier.weight(1f, false), maxLines = 1)
                if (isRecommended) SignalTag("EMPFOHLEN")
            }
            Text(detail, signalMono(15, color = Signal.Palette.textMuted), maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        }
    }
    Box(
        Modifier.fillMaxWidth().signalPanel(isFirst).heightIn(min = Signal.atLeast(56, 92)).padding(horizontal = Signal.pt(24), vertical = if (narrow) 10.dp else 0.dp),
        Alignment.CenterStart,
    ) {
        if (narrow) {
            // Auf dem Handy ist die Zeile zu schmal, dort rücken die Angaben unter den Namen.
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                title()
                SignalFlow(spacing = 6.dp) { Badges(item, runtimeMinutes) }
            }
        } else {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Signal.pt(20)), Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { title() }
                Row(Modifier, Arrangement.spacedBy(Signal.pt(8))) { Badges(item, runtimeMinutes) }
            }
        }
    }
}

@Composable
private fun Badges(item: SourcedStream, runtimeMinutes: Int?) {
    val info: StreamInfo = item.info
    info.resolution?.let { SignalBadge(it.label, BadgeKind.RESOLUTION) }
    info.dynamicRange?.let { SignalBadge(it.label, BadgeKind.PICTURE) }
    info.audioLabel?.let { SignalBadge(it, BadgeKind.AUDIO) }
    info.sizeLabel?.let { SignalBadge(it) }
    info.bitrateLabel(runtimeMinutes)?.let { SignalBadge(it) }
    info.service?.let { SignalBadge(it.label) }
    if (info.isCached == false) SignalBadge("LÄDT ERST")
    // Ob die Datei schon bei Real-Debrid liegt, zeigt sich erst beim Abspielen.
    if (item.isTorrentViaDebrid) SignalBadge("TORRENT")
}

/** Platzhalter in Form der Zeilen, solange die Addons antworten. Ein Lichtstreif läuft darüber. */
@Composable
private fun StreamSkeleton() {
    val sweep by rememberInfiniteTransition(label = "suche").animateFloat(-0.5f, 1f, infiniteRepeatable(tween(1300), RepeatMode.Restart), label = "streif")
    val bar = Signal.Palette.textMuted.copy(alpha = 0.18f)
    val shape = RoundedCornerShape(3.dp)
    Column(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Quellen werden abgefragt" }.drawWithContent {
            drawContent()
            val width = size.width * 0.5f
            val x = size.width * sweep
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.07f), Color.Transparent), x, x + width), Offset(x, 0f), Size(width, size.height))
        },
        Arrangement.spacedBy(Signal.pt(10)),
    ) {
        Text("QUELLEN WERDEN ABGEFRAGT", signalMono(15, color = Signal.Palette.textMuted), Modifier.padding(bottom = Signal.pt(8)))
        for (row in 0 until 5) {
            Row(
                Modifier.fillMaxWidth().graphicsLayer { alpha = 1 - row * 0.16f }.signalPanel().heightIn(min = Signal.atLeast(56, 92)).padding(horizontal = Signal.pt(24)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(Signal.pt(10))) {
                    Box(Modifier.size(Signal.pt(if (row % 2 == 0) 220 else 180), Signal.pt(22)).background(bar, shape))
                    Box(Modifier.size(Signal.pt(if (row % 2 == 0) 320 else 270), Signal.pt(14)).background(bar, shape))
                }
                Row(Modifier, Arrangement.spacedBy(Signal.pt(8))) { repeat(3) { Box(Modifier.size(Signal.pt(64), Signal.pt(26)).background(bar, shape)) } }
            }
        }
    }
}
