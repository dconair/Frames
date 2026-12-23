package app.frames.screens

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.frames.LocalAppModel
import app.frames.MetaRoute
import app.frames.core.ArtworkChoices
import app.frames.core.Artwork
import app.frames.core.CatalogRef
import app.frames.core.Meta
import app.frames.core.PosterShape
import app.frames.core.continueWatching
import app.frames.core.homeCatalogs
import app.frames.core.library
import app.frames.design.*
import app.frames.disc.reducesMotion
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

// MARK: Kacheln

/** Öffnet die Detailseite. Sie wächst aus dem Bild der Kachel heraus, ihre Bilder lädt schon der Fokus. */
@Composable
fun TitleLink(route: MetaRoute, content: @Composable (active: Boolean, image: Modifier) -> Unit) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val spot = remember { arrayOfNulls<LayoutCoordinates>(1) }
    SignalCard(
        {
            val bounds = spot[0]?.takeIf { it.isAttached }?.boundsInWindow()?.takeIf { it.width > 1 && it.height > 1 }
            navigator.push(route, bounds)
        },
        label = route.name,
        onWarm = { route.preview?.let { warmImages(context, ArtworkChoices.of(it).backgrounds, ImageSize.BACKDROP) } },
    ) { active -> content(active, Modifier.onGloballyPositioned { spot[0] = it }) }
}

/** Poster mit Titel darunter. */
@Composable
fun PosterCard(
    title: String, posters: List<String>, image: Modifier, shape: PosterShape = PosterShape.POSTER, progress: Double? = null, width: Dp = Signal.pt(240),
) = Column(Modifier.width(width), Arrangement.spacedBy(Signal.pt(12))) {
    val corner = RoundedCornerShape(6.dp)
    Box(image.width(width).height(width / shape.aspectRatio).clip(corner).background(Signal.Palette.panel).border(1.dp, Signal.Palette.line, corner)) {
        ChainedImage(posters, Modifier.fillMaxSize()) {
            Text(title, signal(20, 600, Signal.Palette.textMuted), Modifier.padding(Signal.pt(14)), maxLines = 4, align = TextAlign.Center)
        }
        if (progress != null) ProgressLine(progress.toFloat(), Signal.atLeast(3, 6), Modifier.align(Alignment.BottomCenter))
    }
    Text(title, signal(20, 500, Signal.Palette.textSoft), Modifier.fillMaxWidth(), maxLines = 1)
}

/** Breite Kachel: Szenenbild, darauf unten links das Logo des Titels, darunter eine Zeile in Mono. */
@Composable
fun LandscapeCard(
    title: String, images: List<String>, logos: List<String>, subtitle: String?, image: Modifier, active: Boolean, progress: Double? = null,
    width: Dp = Signal.pt(440),
) = Column(Modifier.width(width), Arrangement.spacedBy(Signal.pt(12))) {
    val corner = RoundedCornerShape(8.dp)
    Box(image.width(width).height(width * 9 / 16).clip(corner).background(Signal.Palette.panel).border(1.dp, Signal.Palette.line, corner)) {
        ChainedImage(images, Modifier.fillMaxSize(), ImageSize.CARD)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f))))
        TitleLogo(
            title, logos, LocalAppModel.current.settings, width * 0.56f, width * 0.2f,
            Modifier.align(Alignment.BottomStart).padding(start = Signal.pt(18), end = Signal.pt(18), bottom = Signal.pt(if (progress == null) 16 else 24)),
            fontSize = 30, backdrop = images.firstOrNull(), region = region(0.04, 0.6, 0.6, 0.36),
        )
        if (progress != null) {
            ProgressLine(
                progress.toFloat(), Signal.atLeast(3, 5),
                Modifier.align(Alignment.BottomCenter).padding(horizontal = Signal.pt(18)).padding(bottom = Signal.pt(12)), Color.White.copy(alpha = 0.25f),
            )
        }
    }
    Text(
        (subtitle?.ifEmpty { null } ?: title).uppercase(), signalMono(15, color = if (active) Signal.Palette.text else Signal.Palette.textMuted),
        Modifier.fillMaxWidth(), maxLines = 1,
    )
}

/** Kachel für einen Titel aus einem Katalog, je nach Einstellung hoch oder breit. */
@Composable
fun MetaTile(meta: Meta, progress: Double? = null, subtitle: String? = null, landscape: String? = null) = TitleLink(MetaRoute(meta)) { active, image ->
    val art = remember(meta) { ArtworkChoices.of(meta) }
    if (SignalAppearance.homeLayout == SignalHomeLayout.LANDSCAPE) {
        LandscapeCard(meta.name, (listOfNotNull(landscape) + art.landscapes).distinct(), art.logos, subtitle ?: factLine(meta), image, active, progress)
    } else {
        PosterCard(meta.name, art.posters, image, meta.posterShape, progress)
    }
}

/** „Film · 2024 · Drama“ */
private fun factLine(meta: Meta): String = listOfNotNull(
    when (meta.type) {
        "series" -> "Serie"
        "movie" -> "Film"
        else -> null
    },
    meta.releaseInfo, meta.genres.firstOrNull(),
).joinToString(" · ")

/** Waagerechte Reihe mit Überschrift und Zähler. */
@Composable
fun <T : Any> MediaRow(title: String, items: List<T>, id: (T) -> String, first: FocusRequester? = null, card: @Composable (T) -> Unit) = Column(Modifier, Arrangement.spacedBy(Signal.pt(8))) {
    SignalRule(title, String.format(Locale.ROOT, "%02d", items.size), Modifier.padding(horizontal = Signal.Page.horizontal))
    val unique = remember(items) { items.distinctBy(id) }
    LazyRow(
        Modifier.fillMaxWidth(),
        // Platz für die wachsende Kachel und ihren Lichtschein.
        contentPadding = PaddingValues(horizontal = Signal.Page.horizontal, vertical = Signal.pt(28)),
        horizontalArrangement = Arrangement.spacedBy(Signal.pt(24)),
    ) {
        itemsIndexed(unique, { _, item -> id(item) }) { index, item ->
            Box(if (index == 0 && first != null) Modifier.focusRequester(first) else Modifier) { card(item) }
        }
    }
}

/** Auftritt einer Reihe: rückt ein Stück nach oben und blendet dabei auf, jede folgende etwas später. */
@Composable
fun Modifier.entrance(position: Int, distance: Dp = Signal.pt(40)): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(position.coerceAtMost(8) * 45L)
        progress.animateTo(1f, Signal.Motion.spring(0.62, 0.12))
    }
    return graphicsLayer {
        alpha = (progress.value * 2.4f).coerceIn(0f, 1f)
        translationY = (1 - progress.value) * distance.toPx()
    }
}

// MARK: Bühne

/** Höhe der Bühne. Braucht der Text mehr, wächst sie mit. */
private val heroHeight: Dp get() = if (Signal.isTv) Signal.pt(760) else 360.dp

/**
 * Die Bühne oben auf Home: Titel aus dem ersten Katalog wechseln alle acht Sekunden. Die Striche unten füllen sich
 * bis zum nächsten Titel. Das Bild dazu liegt hinter der ganzen Seite, damit es bis an jeden Rand reicht.
 */
@Composable
private fun HomeHero(metas: List<Meta>, index: Int, eyebrow: String, advance: (Int) -> Unit) {
    val navigator = LocalNavigator.current
    val isOnTop = LocalIsOnTop.current
    val fill = remember { Animatable(0f) }
    // Ohne Animationen endet das Füllen sofort. Die Bühne wechselte dann in jedem Bild, also bleibt sie stehen.
    val still = reducesMotion()
    LaunchedEffect(index, isOnTop, metas.size) {
        if (still) fill.snapTo(1f)
        if (still || !isOnTop || metas.size < 2) return@LaunchedEffect
        fill.snapTo(0f)
        fill.animateTo(1f, Signal.Motion.linear(8000))
        advance(1)
    }
    Column(
        Modifier.fillMaxWidth().heightIn(min = heroHeight)
            .pointerInput(metas.size) {
                var drag = 0f
                detectHorizontalDragGestures(onDragStart = { drag = 0f }, onDragEnd = { if (abs(drag) > 40.dp.toPx()) advance(if (drag < 0) 1 else -1) }) { _, x -> drag += x }
            }
            .padding(horizontal = Signal.Page.horizontal + Signal.pt(20)).padding(top = Signal.pt(80), bottom = Signal.pt(40)),
        Arrangement.Bottom,
    ) {
        AnimatedContent(
            index, contentAlignment = Alignment.BottomStart, label = "bühne",
            transitionSpec = {
                (fadeIn(Signal.Motion.hero()) + slideInHorizontally(Signal.Motion.hero()) { it / 14 }) togetherWith
                    (fadeOut(Signal.Motion.fade()) + slideOutHorizontally(Signal.Motion.hero()) { -it / 28 })
            },
        ) { shown ->
            val meta = metas.getOrNull(shown) ?: return@AnimatedContent
            val art = remember(meta) { ArtworkChoices.of(meta) }
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(Signal.pt(18))) {
                SignalEyebrow(eyebrow)
                TitleLogo(
                    meta.name, art.logos, LocalAppModel.current.settings, Signal.pt(620), Signal.pt(190), fontSize = 80,
                    backdrop = art.backgrounds.firstOrNull(), region = region(0.05, 0.32, 0.5, 0.3),
                )
                val facts = listOfNotNull(meta.releaseInfo, meta.runtime, meta.imdbRating?.let { "IMDb $it" })
                if (facts.isNotEmpty()) Text(facts.joinToString("  ·  ").uppercase(), signalMono(18, color = Signal.Palette.textSoft), maxLines = 1)
                meta.description?.let { Text(it, signal(22, color = Signal.Palette.textSoft), Modifier.widthIn(max = Signal.pt(760)), maxLines = 2) }
            }
        }
        Row(Modifier.padding(top = Signal.pt(24)), Arrangement.spacedBy(Signal.pt(20)), Alignment.CenterVertically) {
            SignalButton("▶  ANSEHEN", { metas.getOrNull(index)?.let { navigator.push(MetaRoute(it)) } }, kind = ButtonKind.PRIMARY)
            // Ein Strich je Titel. Der aktuelle ist breiter und füllt sich bis zum Wechsel.
            Row(Modifier, Arrangement.spacedBy(Signal.pt(8))) {
                val accent = Signal.Palette.accent
                val quiet = Signal.Palette.textMuted.copy(alpha = 0.35f)
                for (position in metas.indices) {
                    val width by animateDpAsState(if (position == index) Signal.pt(54) else Signal.pt(14), Signal.Motion.select(), label = "strich")
                    Box(Modifier.width(width).height(Signal.atLeast(3, 5)).drawBehind {
                        val corner = CornerRadius(size.height / 2)
                        drawRoundRect(quiet, cornerRadius = corner)
                        if (position == index) drawRoundRect(accent, size = Size(size.width * fill.value, size.height), cornerRadius = corner)
                    })
                }
            }
        }
    }
}

/** Bild der Bühne hinter der ganzen Seite: fährt beim Scrollen mit halber Geschwindigkeit nach oben und blendet aus. */
@Composable
private fun HomeBackdrop(meta: Meta?, height: Dp, scrolled: () -> Float) {
    val background = Signal.Palette.background
    Box(
        Modifier.fillMaxWidth().height(height).graphicsLayer {
            val y = scrolled()
            translationY = -y * 0.5f
            alpha = 1 - (y / size.height).coerceIn(0f, 1f) * 0.9f
        },
    ) {
        AnimatedContent(
            meta, Modifier.fillMaxSize(), contentKey = { it?.id }, label = "bild",
            transitionSpec = { (fadeIn(Signal.Motion.hero()) + scaleIn(Signal.Motion.hero(), 1.08f)) togetherWith fadeOut(Signal.Motion.hero()) },
        ) { shown -> if (shown != null) ChainedImage(ArtworkChoices.of(shown).backgrounds, Modifier.fillMaxSize(), ImageSize.BACKDROP, develops = false) }
        Box(
            Modifier.fillMaxSize()
                .background(Brush.horizontalGradient(0f to background.copy(alpha = 0.95f), 0.45f to background.copy(alpha = 0.55f), 0.8f to Color.Transparent))
                .background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to background)),
        )
    }
}

// MARK: Home, Filme, Serien

/** `type`: `null` zeigt alles, sonst nur Kataloge dieses Typs. */
@Composable
fun HomeView(type: String?) {
    val model = LocalAppModel.current
    val insets = LocalPageInsets.current
    val catalogs = remember(model.addons, type) { model.addons.homeCatalogs(type) }
    val resume = if (type == null) model.library.continueWatching else emptyList()
    val wide = SignalAppearance.homeLayout == SignalHomeLayout.LANDSCAPE
    val shelves = model.jellyfinShelves.filter { shelf -> if (type == "movie") shelf.id != "series" else if (type == "series") shelf.id != "movies" else true }

    var stage by remember(catalogs.firstOrNull()?.id) { mutableStateOf<List<Meta>>(emptyList()) }
    var index by remember(catalogs.firstOrNull()?.id) { mutableIntStateOf(0) }
    val first = catalogs.firstOrNull()
    if (wide && first != null) {
        LaunchedEffect(first.id) { stage = model.catalog(first).filter { it.background != null || Artwork.imdbId(it.id) != null }.take(6) }
    }
    val context = LocalContext.current
    LaunchedEffect(stage, index) { stage.getOrNull((index + 1) % maxOf(1, stage.size))?.let { warmImages(context, ArtworkChoices.of(it).backgrounds, ImageSize.BACKDROP) } }

    val list = rememberLazyListState()
    var stageHeight by remember { mutableStateOf(heroHeight) }
    val density = LocalDensity.current
    val scrolled by remember { derivedStateOf { if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset.toFloat() else Float.MAX_VALUE } }

    // Beschnitten, damit das Bühnenbild beim Rollen nicht hinter die Filterleiste am Handy läuft.
    Box(Modifier.fillMaxSize().clipToBounds()) {
        if (wide) HomeBackdrop(stage.getOrNull(index), stageHeight + insets.top) { scrolled.coerceAtMost(100_000f) }
        LazyColumn(
            Modifier.fillMaxSize(), list, PaddingValues(top = insets.top, bottom = Signal.Page.bottom + insets.bottom),
            verticalArrangement = Arrangement.spacedBy(Signal.pt(28)),
        ) {
            item("kopf") {
                if (wide && first != null) {
                    Box(Modifier.onSizeChanged { stageHeight = with(density) { it.height.toDp() } }) {
                        if (stage.isEmpty()) Gap(height = heroHeight) else {
                            HomeHero(stage, index, "${first.title} // ${if (first.type == "series") "Serien" else "Filme"}") { step ->
                                index = (index + step + stage.size) % stage.size
                            }
                        }
                    }
                } else {
                    val (eyebrow, title) = when (type) {
                        "movie" -> "Kataloge // Filme" to "Filme"
                        "series" -> "Kataloge // Serien" to "Serien"
                        else -> "Aus deinen Addons" to "Home"
                    }
                    SignalPageHeader(eyebrow, title, Modifier.padding(horizontal = Signal.Page.horizontal).padding(top = Signal.Page.top))
                }
            }
            if (resume.isNotEmpty()) {
                item("weiter") {
                    Box(Modifier.entrance(0)) {
                        MediaRow("Weiter ansehen", resume, { it.id }) { item ->
                            TitleLink(MetaRoute(item)) { active, image ->
                                val art = remember(item) { ArtworkChoices.of(item) }
                                if (wide) LandscapeCard(item.name, art.landscapes, art.logos, item.name, image, active, item.progress)
                                else PosterCard(item.name, art.posters, image, item.posterShape, item.progress)
                            }
                        }
                    }
                }
            }
            items(shelves, { "jellyfin-${it.id}" }) { shelf ->
                Box(Modifier.entrance(1)) {
                    MediaRow(shelf.title, shelf.items, { it.id }) { MetaTile(it.meta, it.progress, it.subtitle, it.landscape) }
                }
            }
            if (catalogs.isEmpty()) {
                item("leer") {
                    if (model.isBusy) SignalNotice("Addons werden geladen", isLoading = true)
                    else SignalNotice("Keine Kataloge", model.errorMessage ?: "In deinem Stremio-Konto ist kein Addon mit Katalogen installiert.")
                }
            }
            items(catalogs, { it.id }) { CatalogRow(it, type == null, it.id == first?.id) }
        }
    }
}

/** Lädt seinen Katalog erst, wenn die Reihe in Sicht kommt. Leere Kataloge verschwinden. */
@Composable
private fun CatalogRow(ref: CatalogRef, showsType: Boolean, isFirst: Boolean) {
    val model = LocalAppModel.current
    var metas by remember(ref.id) { mutableStateOf(model.cachedCatalog(ref)) }
    LaunchedEffect(ref.id) { if (metas == null) metas = model.catalog(ref) }
    val kind = when (ref.type) {
        "movie" -> "Filme"
        "series" -> "Serien"
        else -> ref.type
    }
    val found = metas
    if (found == null) {
        // Platzhalter in Reihenhöhe, damit die Seite beim Laden nicht springt.
        val height = if (SignalAppearance.homeLayout == SignalHomeLayout.LANDSCAPE) Signal.pt(440) * 9 / 16 + Signal.pt(120) else Signal.pt(360) + Signal.pt(120)
        // Die oberste Reihe zeigt, dass etwas kommt. Bei langsamer Verbindung stünde sonst nur die Überschrift da.
        Box(Modifier.fillMaxWidth().height(height), Alignment.Center) { if (isFirst) SignalSpinner(Signal.atLeast(28, 48)) }
    } else if (found.isNotEmpty()) {
        Box(Modifier.entrance(0)) { MediaRow(if (showsType) "${ref.title} // $kind" else ref.title, found, { it.id }) { MetaTile(it) } }
    }
}

// MARK: Bibliothek

@Composable
fun LibraryView() {
    val items = LocalAppModel.current.library.library
    val insets = LocalPageInsets.current
    LazyVerticalGrid(
        GridCells.Adaptive(Signal.pt(240)), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(Signal.Page.horizontal, Signal.Page.top + insets.top, Signal.Page.horizontal, Signal.Page.bottom + insets.bottom),
        horizontalArrangement = Arrangement.spacedBy(Signal.pt(24)), verticalArrangement = Arrangement.spacedBy(Signal.pt(36)),
    ) {
        item("kopf", { GridItemSpan(maxLineSpan) }) { SignalPageHeader("Synchron mit deinem Stremio-Konto", "Bibliothek") }
        if (items.isEmpty()) {
            item("leer", { GridItemSpan(maxLineSpan) }) {
                SignalNotice("Noch nichts gespeichert", "Titel, die du in Stremio zur Bibliothek hinzufügst, erscheinen hier.")
            }
        }
        items(items, { it.id }) { item ->
            TitleLink(MetaRoute(item)) { _, image -> PosterCard(item.name, remember(item) { ArtworkChoices.of(item).posters }, image, item.posterShape, item.progress) }
        }
    }
}

// MARK: Suche

@Composable
fun SearchView() {
    val model = LocalAppModel.current
    val insets = LocalPageInsets.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Pair<CatalogRef, List<Meta>>>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    // Sucht kurz nach der letzten Eingabe. Jede neue Eingabe bricht die laufende Suche ab.
    LaunchedEffect(query, model.addons) {
        val term = query.trim()
        isSearching = false
        if (term.length < 2) {
            results = emptyList()
            searched = false
            return@LaunchedEffect
        }
        delay(450)
        isSearching = true
        results = model.content.search(term, model.addons)
        searched = true
        isSearching = false
    }
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = PaddingValues(top = Signal.Page.top + insets.top, bottom = Signal.Page.bottom + insets.bottom),
        verticalArrangement = Arrangement.spacedBy(Signal.pt(28)),
    ) {
        item("kopf") {
            Column(Modifier.padding(horizontal = Signal.Page.horizontal), Arrangement.spacedBy(Signal.pt(28))) {
                SignalPageHeader("In allen Addons", "Suche")
                SignalField(query, { query = it }, "Titel suchen", action = ImeAction.Search, below = first)
            }
        }
        if (isSearching) item("sucht") { SignalNotice("Suche läuft", isLoading = true) }
        else if (results.isEmpty() && searched) item("leer") { SignalNotice("Nichts gefunden", "Kein Addon kennt einen Titel mit diesem Namen.") }
        if (!isSearching) {
            itemsIndexed(results, { _, result -> result.first.id }) { index, (ref, metas) ->
                MediaRow("${ref.title} // ${ref.addon.manifest.name}", metas, { it.id }, first.takeIf { index == 0 }) { meta ->
                    TitleLink(MetaRoute(meta)) { _, image -> PosterCard(meta.name, remember(meta) { ArtworkChoices.of(meta).posters }, image, meta.posterShape) }
                }
            }
        }
    }
}
