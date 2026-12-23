package app.frames.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.frames.DebugLaunch
import app.frames.LocalAppModel
import app.frames.MetaRoute
import app.frames.PlaybackItem
import app.frames.PlayerRoute
import app.frames.Route
import app.frames.StartPreferences
import app.frames.StreamsRoute
import app.frames.AppModel
import app.frames.design.*
import app.frames.player.PlayerScreen
import app.frames.xray.SpotifyAccount
import kotlinx.coroutines.delay

val LocalStart = staticCompositionLocalOf<StartPreferences> { error("Keine Startwahl") }
val LocalSpotify = staticCompositionLocalOf<SpotifyAccount> { error("Kein Spotify-Konto") }
val LocalNavigator = staticCompositionLocalOf<Navigator> { error("Kein Navigator") }

/** Ob die Seite gerade oben liegt. Verdeckte Seiten halten ihre Bewegung an und nehmen keinen Fokus. */
val LocalIsOnTop = compositionLocalOf { true }

/** Platz, den Statusleiste und Navigationsleiste brauchen. */
data class PageInsets(val top: Dp = 0.dp, val bottom: Dp = 0.dp)

val LocalPageInsets = compositionLocalOf { PageInsets() }

/** Einstieg der App: Anmeldung, Einrichtung oder Hauptansicht, je nach Zustand. Darüber die Start-Animation. */
@Composable
fun RootView(probe: DebugLaunch) {
    val model = LocalAppModel.current
    val style = LocalStart.current.styleForThisLaunch
    var showsLaunch by remember { mutableStateOf(probe.video == null && probe.animated) }
    LaunchedEffect(Unit) { model.start(probe.guest) }
    LaunchedEffect(Unit) {
        delay(style.millis.toLong())
        showsLaunch = false
    }
    val bars = PageInsets(
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding(), WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
    )
    Box(Modifier.fillMaxSize().background(Signal.Palette.background)) {
        CompositionLocalProvider(LocalPageInsets provides bars) {
            when (model.phase) {
                AppModel.Phase.LAUNCHING -> Unit
                AppModel.Phase.LOGGED_OUT -> LoginView()
                AppModel.Phase.SETUP -> SetupView()
                AppModel.Phase.READY -> MainView(probe)
            }
        }
        AnimatedVisibility(showsLaunch, enter = fadeIn(), exit = fadeOut(Signal.Motion.sheet())) { LaunchCover(style) }
    }
}

// MARK: Stapel der Seiten

/** Ein geöffnetes Blatt. `origin`: die Kachel, aus der es herauswächst, in Koordinaten des Fensters. */
class NavEntry(val id: Int, val route: Route, val origin: Rect?)

/** Der Verlauf über einem Bereich. Verdeckte Seiten bleiben erhalten: Beim Zurückgehen steht alles, wo es war. */
class Navigator {
    val entries = mutableStateListOf<NavEntry>()
    var leaving by mutableStateOf<NavEntry?>(null)
    private var nextId = 0

    fun push(route: Route, origin: Rect? = null) {
        entries.add(NavEntry(nextId++, route, origin))
    }

    fun pop() {
        if (entries.isNotEmpty()) leaving = entries.removeAt(entries.lastIndex)
    }

    fun clear() {
        entries.clear()
        leaving = null
    }
}

/**
 * Lässt beim Bewegen mit der Fernbedienung den Fokus etwa im oberen Drittel stehen und schiebt den Inhalt darunter durch.
 * So bleiben Überschriften im Bild, und man sieht, was als Nächstes kommt.
 */
@OptIn(ExperimentalFoundationApi::class)
private object PivotScroll : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        // Was schon bequem im Bild steht, bleibt stehen. Sonst rollte jede Seite beim Öffnen gleich ein Stück weg.
        if (offset >= containerSize * 0.03f && offset + size <= containerSize * 0.88f) return 0f
        val target = containerSize * 0.32f
        // Sehr hohe Elemente oben ausrichten, statt sie nach unten hinauszuschieben.
        val start = if (size > containerSize - target) maxOf(0f, containerSize - size).coerceAtMost(target) else target
        return offset - start
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StackHost(navigator: Navigator, root: @Composable () -> Unit) {
    val pivot = if (Signal.isTv) PivotScroll else LocalBringIntoViewSpec.current
    CompositionLocalProvider(LocalBringIntoViewSpec provides pivot, LocalNavigator provides navigator) {
        Box(Modifier.fillMaxSize()) {
            var covered by remember { mutableStateOf<Set<Int>>(emptySet()) }
            // Eine Seite verschwindet erst aus dem Bild, wenn die darüber ganz da ist.
            fun hides(index: Int) = navigator.entries.drop(index).any { it.id in covered }
            Sheet(navigator.entries.isEmpty(), hides(0), root)
            val shown = navigator.entries + listOfNotNull(navigator.leaving)
            shown.forEachIndexed { index, entry ->
                key(entry.id) {
                    EntrySheet(
                        entry, entry === navigator.entries.lastOrNull(), entry === navigator.leaving, hides(index + 1),
                        { settled -> covered = if (settled) covered + entry.id else covered - entry.id },
                    ) {
                        covered = covered - entry.id
                        if (navigator.leaving === entry) navigator.leaving = null
                    }
                }
            }
            BackHandler(navigator.entries.isNotEmpty() && navigator.entries.last().route !is PlayerRoute) { navigator.pop() }
        }
    }
}

@Composable
private fun EntrySheet(entry: NavEntry, isTop: Boolean, isLeaving: Boolean, isHidden: Boolean, onSettled: (Boolean) -> Unit, onGone: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(isLeaving) {
        if (isLeaving) {
            onSettled(false)
            progress.animateTo(0f, if (entry.origin != null) Signal.Motion.flightBack() else Signal.Motion.sheet())
            onGone()
        } else {
            progress.animateTo(1f, if (entry.origin != null) Signal.Motion.flight() else Signal.Motion.hero())
            onSettled(true)
        }
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val radius = 10.dp
    Sheet(
        isTop, isHidden,
        modifier = Modifier.onSizeChanged { size = it }.graphicsLayer {
            val p = progress.value
            val origin = entry.origin
            if (origin != null && size.width > 0) {
                // Die Seite wächst aus der Kachel: gleiche Mitte, gleiche Breite, dann auf die ganze Fläche.
                val start = origin.width / size.width
                val zoom = start + (1 - start) * p
                val x = origin.left * (1 - p)
                val y = origin.top * (1 - p)
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = zoom
                scaleY = zoom
                translationX = x
                translationY = y
                alpha = (p * 3.2f).coerceIn(0f, 1f)
                clip = p < 0.999f
                val visible = lerp(origin.height / zoom.coerceAtLeast(0.01f), size.height.toFloat(), p)
                shape = TopRounded(visible, radius.toPx() / zoom.coerceAtLeast(0.05f) * (1 - p).coerceAtLeast(0f))
            } else {
                alpha = (p * 1.6f).coerceIn(0f, 1f)
                if (entry.route !is PlayerRoute) translationX = (1 - p) * 60.dp.toPx()
            }
        },
    ) {
        when (val route = entry.route) {
            is MetaRoute -> DetailView(route, entry.origin != null)
            is StreamsRoute -> StreamsView(route)
            is PlayerRoute -> PlayerScreen(route)
        }
    }
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Rechteck mit runden Ecken, das nur bis zu einer Höhe reicht. */
private class TopRounded(val height: Float, val radius: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
        androidx.compose.ui.graphics.Outline.Rounded(
            androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, height.coerceIn(1f, maxOf(1f, size.height)), androidx.compose.ui.geometry.CornerRadius(radius)),
        )
}

/**
 * Eine Seite im Stapel. Nur die oberste nimmt Eingaben an. Am Fernseher bekommt sie den Fokus, sobald etwas zum
 * Fokussieren da ist, und beim Zurückgehen landet er wieder auf dem Element, von dem aus man gegangen ist.
 */
@Composable
private fun Sheet(isTop: Boolean, isHidden: Boolean, content: @Composable () -> Unit) = Sheet(isTop, isHidden, Modifier, content)

@Composable
private fun Sheet(isTop: Boolean, isHidden: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val requester = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    val memory = remember { FocusMemory() }
    if (Signal.isTv) {
        LaunchedEffect(isTop) {
            if (!isTop) return@LaunchedEffect
            repeat(8) {
                val last = memory.last ?: return@repeat
                if (runCatching { last.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                delay(60)
            }
            // „Down“ sucht von oben nach unten. Ohne Richtung nähme Compose das linkeste Element, in den Einstellungen mitten auf der Seite.
            // Inhalte kommen aus dem Netz: warten, bis etwas da ist, das den Fokus nehmen kann.
            repeat(100) {
                if (hasFocus) return@LaunchedEffect
                runCatching { requester.requestFocus(FocusDirection.Down) }
                delay(150)
            }
        }
    }
    Box(
        modifier.fillMaxSize()
            .drawWithContent { if (!isHidden) drawContent() }
            .then(if (isTop) Modifier else Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.forEach { it.consume() } } })
            .focusRequester(requester)
            .onFocusChanged { hasFocus = it.hasFocus }
            .focusProperties {
                onExit = { if (isTop && Signal.isTv) cancelFocusChange() }
                onEnter = { if (!isTop) cancelFocusChange() }
            }
            .focusGroup()
            .background(Signal.Palette.background)
            .pointerInput(Unit) {},
    ) { CompositionLocalProvider(LocalIsOnTop provides isTop, LocalFocusMemory provides memory) { content() } }
}

// MARK: Bereiche

enum class AppSection(val title: String) {
    HOME("Home"), MOVIES("Filme"), SERIES("Serien"), LIBRARY("Bibliothek"), SEARCH("Suche"), ADDONS("Addons"), SETTINGS("Einstellungen");

    /** Die untere Gruppe der Seitenleiste, unter der Trennlinie. */
    val isSystem: Boolean get() = this == ADDONS || this == SETTINGS
}

/** Die vier Punkte der unteren Leiste auf dem Handy. Filme und Serien liegen unter Home, Addons und Einstellungen unter Mehr. */
private enum class CompactTab(val title: String, val root: AppSection, val segments: List<Pair<AppSection, String>> = emptyList()) {
    HOME("Home", AppSection.HOME, listOf(AppSection.HOME to "ALLE", AppSection.MOVIES to "FILME", AppSection.SERIES to "SERIEN")),
    SEARCH("Suche", AppSection.SEARCH),
    LIBRARY("Bibliothek", AppSection.LIBRARY),
    MORE("Mehr", AppSection.SETTINGS, listOf(AppSection.SETTINGS to "EINSTELLUNGEN", AppSection.ADDONS to "ADDONS"));

    companion object {
        fun of(section: AppSection) = entries.firstOrNull { tab -> tab.root == section || tab.segments.any { it.first == section } } ?: HOME
    }
}

/** Sicherer Rand links am Fernseher: Manche Geräte schneiden die äußeren Prozent des Bilds ab. */
private val sidebarEdge: Dp get() = if (Signal.isTv) Signal.pt(80) else 0.dp
private val sidebarWidth: Dp get() = if (Signal.isTv) Signal.pt(320) + sidebarEdge else Signal.pt(280) + 40.dp

/** Seitenleiste links auf Fernseher und Tablet, auf dem Handy eine Leiste unten. */
@Composable
fun MainView(probe: DebugLaunch) {
    val model = LocalAppModel.current
    val navigator = remember { Navigator() }
    var section by remember { mutableStateOf(AppSection.entries.firstOrNull { it.name.equals(probe.section, true) } ?: AppSection.HOME) }
    fun choose(next: AppSection) {
        navigator.clear()
        section = next
    }
    LaunchedEffect(Unit) {
        probe.video?.let { video -> probe.item?.let { navigator.push(PlayerRoute(video, item = it)) } }
    }
    LaunchedEffect(model.deepLink) {
        model.deepLink?.let {
            model.deepLink = null
            if (navigator.entries.lastOrNull()?.route is PlayerRoute) navigator.pop()
            navigator.push(it)
        }
    }
    BackHandler(!Signal.isTv && navigator.entries.isEmpty() && section != AppSection.HOME) { section = AppSection.HOME }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 700.dp
        val insets = LocalPageInsets.current
        val hasBar = !wide && !model.isPlayerActive
        // Ein gemeinsamer Seitenstapel für beide Aufbauten: Beim Drehen des Handys wechselt nur die Startseite darunter,
        // geöffnete Seiten und der laufende Film bleiben, wie sie sind.
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                CompositionLocalProvider(LocalPageInsets provides if (hasBar) insets.copy(bottom = 0.dp) else insets) {
                    StackHost(navigator) {
                        if (wide) WideRoot(section, navigator.entries.isEmpty(), ::choose) else CompactRoot(section, insets.top, ::choose)
                    }
                }
            }
            if (hasBar) BottomBar(section, ::choose)
        }
    }
}

@Composable
private fun CompactRoot(section: AppSection, top: Dp, choose: (AppSection) -> Unit) {
    val segments = CompactTab.of(section).segments
    Column(Modifier.fillMaxSize().padding(top = top)) {
        if (segments.isNotEmpty()) {
            SignalSegments(segments, section, Modifier.padding(start = Signal.Page.horizontal, end = Signal.Page.horizontal, top = 10.dp), choose)
        }
        CompositionLocalProvider(LocalPageInsets provides PageInsets()) { key(section) { SectionContent(section) } }
    }
}

@Composable
private fun WideRoot(section: AppSection, sidebarShown: Boolean, choose: (AppSection) -> Unit) {
    val bar = remember { FocusRequester() }
    val content = remember { FocusRequester() }
    var barFocused by remember { mutableStateOf(false) }
    var contentFocused by remember { mutableStateOf(false) }
    var barTouched by remember { mutableStateOf(false) }
    if (Signal.isTv) {
        // „Zurück“ führt erst in die Seitenleiste, von dort aus der App.
        BackHandler(sidebarShown && !barFocused) { bar.requestFocus() }
        // Beim Start liegt der Fokus im Inhalt, nicht in der Leiste. Der Inhalt kommt aus dem Netz, bis dahin wird gewartet.
        val inputMode = LocalInputModeManager.current
        LaunchedEffect(Unit) {
            // Manche Geräte starten im Touch-Modus, darin kann nichts den Fokus bekommen.
            inputMode.requestInputMode(InputMode.Keyboard)
            // Android setzt den Fokus beim Öffnen selbst in die Leiste. Das zählt nicht, erst eine Taste des Nutzers.
            while (!contentFocused && !barTouched) {
                runCatching { content.requestFocus(FocusDirection.Down) }
                delay(200)
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().padding(start = sidebarWidth).focusRequester(content).onFocusChanged { contentFocused = it.hasFocus }.focusGroup(),
        ) { key(section) { SectionContent(section) } }
        AnimatedVisibility(
            sidebarShown, enter = slideInHorizontally(Signal.Motion.hero()) { -it }, exit = slideOutHorizontally(Signal.Motion.hero()) { -it },
        ) {
            Sidebar(
                section,
                Modifier.focusRequester(bar).onFocusChanged { barFocused = it.hasFocus }.onPreviewKeyEvent {
                    barTouched = true
                    false
                }, choose,
            )
        }
    }
}

@Composable
private fun SectionContent(section: AppSection) = when (section) {
    AppSection.HOME -> HomeView(null)
    AppSection.MOVIES -> HomeView("movie")
    AppSection.SERIES -> HomeView("series")
    AppSection.LIBRARY -> LibraryView()
    AppSection.SEARCH -> SearchView()
    AppSection.ADDONS -> AddonsView()
    AppSection.SETTINGS -> SettingsView()
}

@Composable
private fun Sidebar(section: AppSection, modifier: Modifier, choose: (AppSection) -> Unit) {
    val insets = LocalPageInsets.current
    val line = Signal.Palette.line
    val selected = remember { FocusRequester() }
    Column(
        modifier
            // Wer in die Leiste wechselt, landet auf dem Bereich, in dem er gerade ist, nicht auf „Home“.
            .focusProperties { onEnter = { selected.requestFocus() } }
            .focusGroup()
            .width(sidebarWidth).fillMaxHeight().background(Signal.Palette.sidebar)
            .drawBehind { drawRect(line, Offset(size.width - 1.dp.toPx(), 0f), Size(1.dp.toPx(), size.height)) }
            .padding(start = sidebarEdge, top = insets.top),
    ) {
        FramesWordmark(32, Modifier.padding(start = Signal.pt(32), top = Signal.pt(56), bottom = Signal.pt(44)))
        for (item in AppSection.entries) {
            if (item == AppSection.ADDONS) HairLine(Modifier.padding(horizontal = Signal.pt(32), vertical = Signal.pt(20)).fillMaxWidth().height(1.dp))
            SidebarItem(item, item == section, if (item == section) Modifier.focusRequester(selected) else Modifier) { choose(item) }
        }
    }
}

@Composable
private fun SidebarItem(item: AppSection, isSelected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val state = rememberInteraction()
    val lit = isSelected || state.active
    val fill by animateColorAsState(if (lit) Signal.Palette.panelActive else Color.Transparent, label = "zeile")
    val mark by animateDpAsState(if (isSelected) 4.dp else 0.dp, Signal.Motion.select(), label = "marke")
    val accent = Signal.Palette.accent
    val glow = if (state.active) (0.16f * Signal.Palette.glow).coerceAtMost(0.4f) else 0f
    Box(
        modifier.fillMaxWidth().heightIn(min = Signal.Control.height)
            .drawBehind {
                drawRect(fill)
                // Fokus: die Zeile leuchtet von der Marke aus in Signalfarbe auf.
                if (glow > 0) drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(accent.copy(alpha = glow), Color.Transparent)))
                drawRect(accent, size = Size(mark.toPx().coerceAtLeast(0f), size.height))
            }
            .clickable(state.source, null, role = Role.Tab, onClick = onClick)
            .semantics { selected = isSelected }
            .padding(horizontal = Signal.pt(32)),
        Alignment.CenterStart,
    ) { Text(item.title, signal(23, if (isSelected) 600 else 500, if (lit) Signal.Palette.text else Signal.Palette.textMuted), maxLines = 1) }
}

@Composable
private fun BottomBar(section: AppSection, choose: (AppSection) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val current = CompactTab.of(section)
    val line = Signal.Palette.line
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(Signal.Palette.sidebar).drawBehind { drawRect(line, size = Size(size.width, 1.dp.toPx())) }.navigationBarsPadding(),
    ) {
        val cell = maxWidth / CompactTab.entries.size
        // Der Strich über dem gewählten Punkt gleitet beim Wechsel hinüber.
        val x by animateDpAsState(cell * current.ordinal + (cell - 28.dp) / 2, Signal.Motion.select(), label = "strich")
        Box(Modifier.offset(x = x).size(28.dp, 3.dp).background(Signal.Palette.accent))
        Row(Modifier.fillMaxWidth().padding(top = 7.dp)) {
            for (tab in CompactTab.entries) {
                val isSelected = tab == current
                val color = if (isSelected) Signal.Palette.accent else Signal.Palette.textMuted
                Column(
                    Modifier.weight(1f).heightIn(min = 52.dp)
                        .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) {
                            if (!isSelected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            choose(tab.root)
                        }
                        .semantics { selected = isSelected },
                    Arrangement.spacedBy(5.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                ) {
                    TabGlyph(tab, color)
                    Text(tab.title, signal(18, if (isSelected) 600 else 500, color), maxLines = 1)
                }
            }
        }
    }
}

/** Die Zeichen der unteren Leiste, aus Strichen gezeichnet und so kantig wie das Logo. */
@Composable
private fun TabGlyph(tab: CompactTab, color: Color) = Canvas(Modifier.size(24.dp)) {
    val u = size.width / 24
    val stroke = Stroke(1.8f * u, cap = StrokeCap.Square, join = StrokeJoin.Miter)
    fun line(vararg p: Float) = drawPath(Path().apply {
        moveTo(p[0] * u, p[1] * u)
        for (i in 2 until p.size step 2) lineTo(p[i] * u, p[i + 1] * u)
    }, color, style = stroke)
    fun frame(x: Float, y: Float, w: Float, h: Float) = drawRect(color, Offset(x * u, y * u), Size(w * u, h * u), style = stroke)
    when (tab) {
        CompactTab.HOME -> { line(3f, 11.5f, 12f, 4f, 21f, 11.5f); line(5.5f, 10f, 5.5f, 20f, 18.5f, 20f, 18.5f, 10f) }
        CompactTab.SEARCH -> { drawCircle(color, 6.3f * u, Offset(10.5f * u, 10.5f * u), style = stroke); line(15.4f, 15.4f, 20f, 20f) }
        CompactTab.LIBRARY -> { line(7f, 4f, 17f, 4f); line(5f, 7.5f, 19f, 7.5f); frame(3.5f, 11f, 17f, 9f) }
        CompactTab.MORE -> for (x in listOf(4f, 10.4f, 16.8f)) drawRect(color, Offset(x * u, 10.4f * u), Size(3.2f * u, 3.2f * u))
    }
}
