package app.frames.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.frames.AppModel
import app.frames.LocalAppModel
import app.frames.MetaRoute
import app.frames.PlaybackItem
import app.frames.StreamsRoute
import app.frames.core.ArtworkChoices
import app.frames.core.Meta
import app.frames.core.Video
import app.frames.design.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Detailseite eines Titels: Hintergrund über die ganze Fläche, Logo statt Schriftzug, Cover, Angaben,
 * bei Serien Staffeln und Folgen.
 *
 * Auf breiten Geräten steht das Bild über die ganze Breite. Auf dem Handy steht es in voller Breite oben
 * und läuft über eine verschwommene Kopie in die Seite aus.
 */
@Composable
fun DetailView(route: MetaRoute, grewFromTile: Boolean) {
    val model = LocalAppModel.current
    val navigator = LocalNavigator.current
    val insets = LocalPageInsets.current
    var meta by remember { mutableStateOf<Meta?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var season by remember { mutableStateOf<Int?>(null) }
    var art by remember { mutableStateOf(route.preview?.let(ArtworkChoices::of) ?: ArtworkChoices.of(route.id, null, null, null)) }
    LaunchedEffect(route) {
        try {
            val loaded = model.meta(route.type, route.id)
            meta = loaded
            // Bei Serien gleich die Staffel zeigen, in der man zuletzt war.
            season = startEpisode(loaded, model)?.first?.season ?: loaded.seasons.firstOrNull()
            // Ein Bild, das schon dasteht, bleibt vorn: sonst springt die Bühne beim Nachladen.
            val fresh = ArtworkChoices.of(loaded)
            art = if (fresh.backgrounds.firstOrNull() in art.backgrounds) fresh.copy(backgrounds = (art.backgrounds + fresh.backgrounds).distinct()) else fresh
            model.enhancedArtwork(loaded)?.let { art = art.preferring(it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure = AppModel.describe(error)
        }
    }
    // Was sich schon zeigen lässt: die vollen Details oder, bis sie da sind, was die Kachel wusste.
    val shown = meta ?: route.preview
    val title = shown?.name ?: route.name
    val list = rememberLazyListState()
    fun depth(): Float = if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toFloat() else 100_000f
    fun open(item: Meta, episode: Video?) = navigator.push(StreamsRoute(playbackItem(item, episode, art.backgrounds.firstOrNull())))

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 700.dp
        val stageHeight = maxHeight * 0.84f
        val stageWidth = maxWidth
        val side = if (wide) Signal.Page.horizontal + Signal.pt(40) else Signal.Page.horizontal
        if (wide) WideBackdrop(art.backgrounds, !grewFromTile, ::depth) else CompactBackdrop(art.backgrounds)
        LazyColumn(
            Modifier.fillMaxSize(), list, PaddingValues(bottom = Signal.Page.bottom + insets.bottom), verticalArrangement = Arrangement.spacedBy(Signal.pt(10)),
        ) {
            item("bühne") {
                Box(Modifier.padding(bottom = Signal.pt(30))) {
                    if (wide) {
                        WideHero(route, shown, title, art, stageHeight, side) { Actions(meta, failure != null, ::open) }
                    } else {
                        CompactHero(route, shown, title, art, stageWidth, ::depth) { Actions(meta, failure != null, ::open) }
                    }
                }
            }
            val loaded = meta
            if (loaded == null) {
                item("stand") {
                    failure?.let { SignalNotice("Details nicht verfügbar", it) } ?: if (route.preview == null) SignalNotice("Wird geladen", isLoading = true) else Unit
                }
                return@LazyColumn
            }
            if (loaded.isSeries) {
                val current = season ?: loaded.seasons.firstOrNull() ?: 1
                item("staffeln") { Seasons(loaded, current, side) { season = it } }
                val episodes = loaded.episodes(current)
                itemsIndexed(episodes, { _, it -> it.id }) { position, episode ->
                    SignalCard({ open(loaded, episode) }, Modifier.padding(horizontal = side).widthIn(max = Signal.pt(1300)).entrance(minOf(position, 6)), 8.dp, false) {
                        EpisodeRow(episode)
                    }
                }
            }
            item("stab") { Credits(loaded, side) }
        }
    }
}

private fun startEpisode(meta: Meta, model: AppModel): Pair<Video, String>? {
    // Dort weiter, wo man aufgehört hat, sonst mit der ersten Folge.
    model.library.firstOrNull { it.id == meta.id }?.videoId?.let(meta::video)?.let { return it to "WEITER · ${it.code ?: it.title}".uppercase() }
    val first = meta.seasons.firstOrNull()?.let { meta.episodes(it).firstOrNull() } ?: return null
    return first to "ABSPIELEN · ${first.code ?: first.title}".uppercase()
}

private fun playbackItem(meta: Meta, episode: Video?, backdrop: String?) = PlaybackItem(
    metaId = meta.id, type = meta.type, name = meta.name, poster = meta.poster, videoId = meta.streamId(episode),
    subtitle = if (episode != null) listOfNotNull(episode.code, episode.title).joinToString(" · ") else meta.releaseInfo,
    runtimeMinutes = meta.runtimeMinutes, year = meta.year, cast = meta.cast, backdrop = backdrop,
)

// MARK: Bühne

/** Fernseher und Tablet: das Bild füllt die ganze Fläche. Verläufe von links und unten tragen den Text. */
@Composable
private fun WideBackdrop(urls: List<String>, settles: Boolean, depth: () -> Float) {
    val background = Signal.Palette.background
    var settled by remember { mutableStateOf(!settles) }
    LaunchedEffect(Unit) { settled = true }
    val zoom by animateFloatAsState(if (settled) 1f else 1.08f, Signal.Motion.hero(), label = "setzen")
    // Langsames Heranfahren. Verdeckt oder im Hintergrund steht es still.
    val drift = if (LocalIsOnTop.current) {
        rememberInfiniteTransition(label = "fahrt").animateFloat(0f, 1f, infiniteRepeatable(tween(24_000, 1000), RepeatMode.Reverse), "fahrt")
    } else {
        null
    }
    // Bild und Verlauf wandern zusammen, sonst käme beim Rollen die Unterkante des Bilds unter dem Verlauf hervor.
    Box(Modifier.fillMaxSize().graphicsLayer { translationY = -depth().coerceAtMost(size.height * 2) * 0.3f }) {
        ChainedImage(
            urls,
            Modifier.fillMaxSize().graphicsLayer {
                val scale = zoom * (1 + 0.05f * (drift?.value ?: 0f))
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(1f, 0f)
            },
            ImageSize.BACKDROP, develops = false,
        )
        Box(
            Modifier.fillMaxSize()
                .background(Brush.horizontalGradient(0f to background.copy(alpha = 0.94f), 0.32f to background.copy(alpha = 0.7f), 0.68f to Color.Transparent))
                .background(Brush.verticalGradient(0.45f to Color.Transparent, 0.98f to background))
                .drawWithContent { drawRect(background.copy(alpha = (depth() / 1400.dp.toPx() * Signal.scale * 2).coerceIn(0f, 0.75f))) },
        )
    }
}

/** Handy: unscharfe Kopie des Bilds als Grund der ganzen Seite. Das scharfe Bild steht im Inhalt. */
@Composable
private fun CompactBackdrop(urls: List<String>) {
    val background = Signal.Palette.background
    Box(Modifier.fillMaxSize()) {
        ChainedImage(urls, Modifier.fillMaxSize().graphicsLayer { alpha = 0.5f }, ImageSize.BLUR, develops = false)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to background.copy(alpha = 0.3f), 0.5f to background)))
    }
}

/** Auftritt beim Öffnen der Seite: Teile gleiten nacheinander mit einer Feder an ihren Platz. */
@Composable
private fun WideHero(route: MetaRoute, meta: Meta?, title: String, art: ArtworkChoices, height: Dp, side: Dp, actions: @Composable () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = height).padding(horizontal = side).padding(top = Signal.pt(60)),
    Arrangement.spacedBy(Signal.pt(48)), Alignment.Bottom,
) {
    // Das Cover links neben den Angaben, wie im Regal.
    val corner = RoundedCornerShape(10.dp)
    Box(
        Modifier.entrance(1).size(Signal.pt(250), Signal.pt(375))
            .dropShadow(corner, Shadow(24.dp, Color.Black.copy(alpha = 0.6f), offset = androidx.compose.ui.unit.DpOffset(0.dp, 10.dp)))
            .clip(corner).background(Signal.Palette.panel).border(1.dp, Color.White.copy(alpha = 0.12f), corner),
    ) { ChainedImage(art.posters, Modifier.fillMaxSize()) }
    Column(Modifier.weight(1f), Arrangement.spacedBy(Signal.pt(20))) {
        SignalEyebrow(eyebrow(route, meta), Modifier.entrance(0))
        TitleLogo(
            title, art.logos, LocalAppModel.current.settings, Signal.pt(720), Signal.pt(220), Modifier.entrance(1),
            backdrop = art.backgrounds.firstOrNull(), region = region(0.22, 0.3, 0.5, 0.24),
        )
        Box(Modifier.entrance(2)) { Facts(meta, false) }
        meta?.description?.let {
            Text(it, signal(24, color = Signal.Palette.textSoft).copy(lineHeight = 1.45.em), Modifier.entrance(3).widthIn(max = Signal.pt(900)), maxLines = 4)
        }
        Box(Modifier.entrance(4).padding(top = Signal.pt(8))) { actions() }
    }
}

@Composable
private fun CompactHero(
    route: MetaRoute, meta: Meta?, title: String, art: ArtworkChoices, width: Dp, depth: () -> Float, actions: @Composable () -> Unit,
) = Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    val stage = width * 9 / 16 + LocalPageInsets.current.top
    Box(Modifier.fillMaxWidth().height(stage + Signal.pt(46) + Signal.pt(40))) {
        // Das Bild läuft unten in die Seite aus. Beim Hochscrollen bleibt es etwas zurück, das gibt Tiefe.
        ChainedImage(
            art.backgrounds,
            Modifier.fillMaxWidth().height(stage)
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    translationY = depth().coerceAtMost(size.height) * 0.35f
                }
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.verticalGradient(0.62f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                },
            ImageSize.BACKDROP, ContentScale.Crop, develops = false,
        )
        TitleLogo(
            title, art.logos, LocalAppModel.current.settings, width * 0.72f, Signal.pt(150),
            Modifier.align(Alignment.BottomCenter).padding(bottom = Signal.pt(40)).entrance(1), centered = true, fontSize = 72,
            backdrop = art.backgrounds.firstOrNull(), region = region(0.14, 0.58, 0.72, 0.42),
        )
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = Signal.Page.horizontal), Arrangement.spacedBy(Signal.pt(20)), Alignment.CenterHorizontally) {
        SignalEyebrow(eyebrow(route, meta), Modifier.entrance(2))
        Box(Modifier.entrance(2)) { Facts(meta, true) }
        Box(Modifier.entrance(3)) { actions() }
        meta?.description?.let {
            Text(it, signal(24, color = Signal.Palette.textSoft).copy(lineHeight = 1.45.em), Modifier.fillMaxWidth().entrance(4), maxLines = 6)
        }
    }
}

private fun eyebrow(route: MetaRoute, meta: Meta?): String {
    val kind = when (route.type) {
        "movie" -> "Film"
        "series" -> "Serie"
        else -> route.type
    }
    if (meta == null || !meta.isSeries) return kind
    val count = meta.seasons.count { it > 0 }
    return "$kind // $count ${if (count == 1) "Staffel" else "Staffeln"}"
}

@Composable
private fun Facts(meta: Meta?, centered: Boolean) {
    if (meta == null) return
    Column(Modifier, Arrangement.spacedBy(Signal.pt(14)), if (centered) Alignment.CenterHorizontally else Alignment.Start) {
        val line = listOfNotNull(meta.releaseInfo, meta.runtime)
        if (line.isNotEmpty() || meta.imdbRating != null) {
            Row(Modifier, Arrangement.spacedBy(Signal.pt(14)), Alignment.CenterVertically) {
                if (line.isNotEmpty()) Text(line.joinToString("  ·  ").uppercase(), signalMono(19, color = Signal.Palette.textSoft), maxLines = 1)
                meta.imdbRating?.let {
                    Text(
                        "IMDb $it", signalMono(16, 700, Color.Black),
                        Modifier.background(hex(0xF5C518), RoundedCornerShape(4.dp)).padding(horizontal = Signal.pt(10), vertical = Signal.pt(4)), maxLines = 1,
                    )
                }
            }
        }
        if (meta.genres.isNotEmpty()) SignalFlow(spacing = Signal.pt(8)) { meta.genres.take(4).forEach { SignalBadge(it) } }
    }
}

/** Bis die Details da sind, hält eine leere Fläche den Platz der Taste frei, damit darunter nichts springt. */
@Composable
private fun Actions(meta: Meta?, failed: Boolean, open: (Meta, Video?) -> Unit) {
    val model = LocalAppModel.current
    if (meta == null) {
        if (!failed) Gap(height = Signal.Control.height)
        return
    }
    val requester = remember { FocusRequester() }
    if (Signal.isTv && LocalIsOnTop.current) {
        LaunchedEffect(Unit) {
            delay(60)
            runCatching { requester.requestFocus() }
        }
    }
    val target = if (meta.isSeries) startEpisode(meta, model) else null
    if (target != null) SignalButton("▶  ${target.second}", { open(meta, target.first) }, Modifier.focusRequester(requester), ButtonKind.PRIMARY)
    else if (!meta.isSeries) SignalButton("▶  ABSPIELEN", { open(meta, null) }, Modifier.focusRequester(requester), ButtonKind.PRIMARY)
}

// MARK: Folgen und Besetzung

/** Staffelauswahl als Reihe, die sich seitwärts schieben lässt. */
@Composable
fun SeasonPicker(seasons: List<Int>, current: Int, side: Dp, choose: (Int) -> Unit) = LazyRow(
    Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = side, vertical = Signal.pt(10)), horizontalArrangement = Arrangement.spacedBy(Signal.pt(8)),
) {
    items(seasons) { number ->
        SignalButton(
            if (number == 0) "SPECIALS" else String.format(Locale.ROOT, "S%02d", number), { choose(number) },
            minWidth = Signal.pt(84), isSelected = number == current,
        )
    }
}

@Composable
private fun Seasons(meta: Meta, current: Int, side: Dp, choose: (Int) -> Unit) {
    val seasons = meta.seasons
    if (seasons.size > 1) SeasonPicker(seasons, current, side, choose)
    else SignalEyebrow(if (seasons.firstOrNull() == 0) "Specials" else "Staffel $current", Modifier.padding(horizontal = side))
}

@Composable
private fun EpisodeRow(episode: Video) = Row(
    Modifier.fillMaxWidth().signalPanel().padding(Signal.pt(14)), Arrangement.spacedBy(Signal.pt(20)), Alignment.CenterVertically,
) {
    ChainedImage(
        listOfNotNull(episode.thumbnail),
        Modifier.size(Signal.pt(220), Signal.pt(124)).clip(RoundedCornerShape(6.dp)).background(Signal.Palette.background), ImageSize.THUMB,
    )
    Column(Modifier.weight(1f), Arrangement.spacedBy(Signal.pt(5))) {
        episode.code?.let { Text(it, signalMono(15, color = Signal.Palette.accent), maxLines = 1) }
        Text(episode.title, signal(26, 600), maxLines = 1)
        episode.overview?.let { Text(it, signal(18, color = Signal.Palette.textMuted), maxLines = 2) }
    }
}

@Composable
private fun Credits(meta: Meta, side: Dp) {
    val rows = listOf("Regie" to meta.directors, "Besetzung" to meta.cast).filter { it.second.isNotEmpty() }
    Column(Modifier.padding(horizontal = side).padding(top = Signal.pt(30)).widthIn(max = Signal.pt(1100))) {
        for ((title, names) in rows) {
            HairLine()
            Row(Modifier.fillMaxWidth().padding(vertical = Signal.pt(12)), Arrangement.spacedBy(Signal.pt(24))) {
                Text(title.uppercase(), signalMono(17, color = Signal.Palette.textMuted), Modifier.width(Signal.atLeast(96, 200)), maxLines = 1)
                Text(names.take(6).joinToString(", "), signalMono(17), Modifier.weight(1f))
            }
        }
    }
}
