package app.frames.player

import android.app.Activity
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import app.frames.DebugLaunch
import app.frames.LocalAppModel
import app.frames.PlayerRoute
import app.frames.core.DiscLabel
import app.frames.core.PauseDiscStyle
import app.frames.core.formatPlaybackTime
import app.frames.design.*
import app.frames.disc.CaseWithDisc
import app.frames.disc.DiscLook
import app.frames.disc.PauseCenterDisc
import app.frames.disc.PauseScreensaver
import app.frames.disc.discRequest
import app.frames.screens.LocalNavigator
import app.frames.screens.LocalPageInsets
import app.frames.xray.XRayModel
import app.frames.xray.XRayPanel
import app.frames.xray.XRayTeaser
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Panel { AUDIO, SUBTITLES, XRAY, EPISODES }

/**
 * Der Player. Bild und Ton kommen aus der Engine, die Bedienung ist die von Frames:
 * Skip mit den eingestellten Intervallen, Zeitleiste, Bildvorschau beim Spulen, Ton- und Untertitelwahl.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(start: PlayerRoute) {
    val model = LocalAppModel.current
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    // Die Folge, die gerade läuft. Wechselt, wenn die nächste startet oder eine aus der Liste gewählt wird.
    var route by remember { mutableStateOf(start) }
    val current by rememberUpdatedState(route)
    val session = remember { PlayerSession(context.applicationContext, scope) }
    fun save() = model.saveProgress(session.progress(current.item))
    val flow = remember {
        EpisodeFlow(scope, { session.isPlaying }, { next ->
            save()
            route = next
        }) { segment, announce -> session.jump(segment.end(session.duration), if (announce) segment.kind.skippedLabel else null) }
    }
    val xray = remember { XRayModel(model.http) }

    // Der Player bleibt dunkel, auch wenn ein helles Farbschema gewählt ist, und bekommt den ganzen Bildschirm.
    DisposableEffect(Unit) {
        model.isPlayerActive = true
        SignalAppearance.isOnStage = true
        val controller = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            model.isPlayerActive = false
            SignalAppearance.isOnStage = false
            controller?.show(WindowInsetsCompat.Type.systemBars())
            save()
            session.release()
        }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                session.pause()
                save()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(session.isPlaying) {
        view.keepScreenOn = session.isPlaying
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(route) { session.start(route, model.settings, model.resumePosition(route.item.metaId, route.item.videoId), model.linkResolver) }
    // Besetzung und Musik schon beim Start laden, damit das X-Ray beim Pausieren sofort da ist. Für jede Folge neu.
    LaunchedEffect(route.item.videoId) { xray.load(route.item.xrayRequest) }
    LaunchedEffect(route) { flow.load(route, model) }
    // Zwischenstand sichern, falls die App während der Wiedergabe beendet wird.
    LaunchedEffect(route.item.videoId) {
        while (true) {
            delay(60_000)
            if (session.isPlaying) save()
        }
    }
    LaunchedEffect(session.chapters) { flow.useChapters(session.chapters) }
    LaunchedEffect(Unit) {
        snapshotFlow { Triple(session.time, session.duration, session.scrubTime != null) }
            .collect { (time, duration, scrubbing) -> flow.update(time, duration, scrubbing, model.settings) }
    }
    if (DebugLaunch.startsPaused) LaunchedEffect(session.hasPicture) { if (session.hasPicture) session.pause() }
    LaunchedEffect(session.hasEnded) { if (session.hasEnded) flow.playbackEnded(model.settings) }
    LaunchedEffect(session.isPlaying) { if (!session.isPlaying && session.hasPicture) save() }

    // Hülle und Disc: was das Addon weiß sofort, der Rest aus TMDB, Wikidata und fanart.tv.
    val style = model.settings.pauseDisc
    var label by remember { mutableStateOf<DiscLabel?>(null) }
    val request = route.discRequest(flow.meta)
    LaunchedEffect(request, style == PauseDiscStyle.OFF) {
        if (style == PauseDiscStyle.OFF) return@LaunchedEffect
        if (label?.title != request.title || label?.season != request.season) label = request.base
        // Regie und Poster kommen mit der Seite des Titels. Kommt die nicht, wird trotzdem nachgeschlagen.
        if (flow.meta == null) delay(3000)
        label = model.discLabel(request)
    }

    Stage(route, session, flow, xray, label) { navigator.pop() }
}

@Composable
private fun Stage(route: PlayerRoute, session: PlayerSession, flow: EpisodeFlow, xray: XRayModel, label: DiscLabel?, onClose: () -> Unit) {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()
    val settings = model.settings
    val style = settings.pauseDisc
    var controlsVisible by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    // Das Ruhebild liegt über dem Bild. Jede Taste weckt, „Auswählen“ spielt weiter.
    var resting by remember { mutableStateOf(false) }
    // Zählt Eingaben. Jede neue setzt die Wartezeit bis zum Ausblenden zurück.
    var touches by remember { mutableIntStateOf(0) }
    val surface = remember { FocusRequester() }
    val buttons = remember { FocusRequester() }
    val overlay = remember { FocusRequester() }
    var surfaceFocused by remember { mutableStateOf(false) }
    // Höhe von Zeitleiste und Tasten. Am Handy brechen die Tasten je nach Folge in zwei Zeilen um.
    var deckHeight by remember { mutableStateOf(0.dp) }

    /** Setzt den Fokus sofort. Ist das Ziel noch nicht gezeichnet oder hält eine Tafel ihn noch fest, folgen weitere Versuche. */
    fun focus(target: FocusRequester) {
        if (!Signal.isTv) return
        scope.launch {
            repeat(10) {
                if (runCatching { target.requestFocus() }.getOrDefault(false)) return@launch
                delay(80)
            }
        }
    }
    fun showControls() {
        controlsVisible = true
        touches += 1
    }
    fun wake() {
        resting = false
        showControls()
        focus(surface)
    }
    fun closePanel() {
        panel = null
        touches += 1
        focus(surface)
    }
    fun open(next: Panel) {
        // Wie bei Prime Video hält das X-Ray den Film an.
        if (next == Panel.XRAY) session.pause()
        panel = next
    }
    fun skip(forward: Boolean) {
        session.skip(forward, settings)
        showControls()
    }
    SideEffect {
        session.onSkipRequest = ::skip
        session.onNextRequest = { flow.playNext(settings) }
    }
    val pausedOnPicture = !session.isPlaying && session.hasPicture && !session.isBusy && !session.hasEnded && session.failure == null && panel == null

    LaunchedEffect(Unit) { focus(surface) }
    LaunchedEffect(session.isPlaying) {
        if (session.isPlaying) resting = false else controlsVisible = true
        touches += 1
    }
    // Blendet die Bedienung nach ein paar Sekunden aus, solange der Film läuft und nichts offen ist.
    // In der Pause legt sich nach der eingestellten Zeit das Ruhebild darüber, wenn es gewählt ist.
    LaunchedEffect(touches, session.isPlaying, session.hasPicture, panel, pausedOnPicture, session.scrubTime != null) {
        if (panel != null || session.scrubTime != null || !controlsVisible) return@LaunchedEffect
        if (session.isPlaying) {
            // Solange noch kein Bild da ist, bleibt der Titel stehen: sonst sähe langsames Laden wie ein Hänger aus.
            if (!session.hasPicture) return@LaunchedEffect
            delay(4000)
            controlsVisible = false
            // Taste und Karte bleiben stehen, wenn die Bedienung verschwindet, ihr Fokus also auch.
            if (flow.activeSkip == null && flow.card == null) focus(surface)
        } else if (pausedOnPicture && style == PauseDiscStyle.SCREENSAVER) {
            delay(settings.screensaverDelay * 1000L)
            // Nicht, solange eine Taste zum Überspringen oder die nächste Folge wartet oder der Fokus auf einer Taste liegt.
            if (flow.card == null && flow.activeSkip == null && label != null && (surfaceFocused || !Signal.isTv)) {
                resting = true
                controlsVisible = false
            }
        }
    }
    // Erscheint „Intro überspringen“ oder die Karte zur nächsten Folge, liegt der Fokus darauf.
    // Wer schon auf einer Taste unten steht, behält seinen Fokus.
    val offersSomething = flow.card != null || flow.activeSkip != null
    LaunchedEffect(offersSomething, flow.card?.javaClass, flow.skipRemaining == null) {
        if (!Signal.isTv || panel != null) return@LaunchedEffect
        if (offersSomething) { if (surfaceFocused || flow.card != null) focus(overlay) } else focus(surface)
    }

    BackHandler {
        when {
            resting -> wake()
            panel != null -> closePanel()
            flow.card != null && flow.card != EpisodeFlow.Card.Loading -> { flow.dismissCard(); focus(surface) }
            Signal.isTv && controlsVisible && session.isPlaying -> { controlsVisible = false; focus(surface) }
            else -> onClose()
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { event ->
            // Medientasten der Fernbedienung wirken immer, egal wo der Fokus liegt.
            val action: (() -> Unit)? = when (event.key) {
                Key.MediaPlayPause -> session::togglePlay
                Key.MediaPlay -> session::play
                Key.MediaPause -> session::pause
                Key.MediaFastForward, Key.MediaStepForward -> ({ skip(true) })
                Key.MediaRewind, Key.MediaStepBackward -> ({ skip(false) })
                Key.MediaNext -> ({ flow.playNext(settings) })
                else -> null
            }
            if (action != null && event.type == KeyEventType.KeyDown) {
                action()
                showControls()
            }
            action != null
        },
    ) {
        Picture(session, controlsVisible)
        session.failure?.let { SignalNotice("Wiedergabe nicht möglich", it, modifier = Modifier.align(Alignment.Center)) }
        if (session.failure == null && (session.isBusy || !session.hasPicture) && !session.hasEnded) SignalSpinner(Signal.atLeast(36, 72), Modifier.align(Alignment.Center))

        // Fängt Eingaben ab, die keinem Bedienelement gelten. Am Fernseher sitzt hier der Fokus:
        // links und rechts springen, die Mitte pausiert, hoch und runter holen die Bedienung.
        val touch = remember { MutableInteractionSource() }
        Box(
            Modifier.fillMaxSize().focusRequester(surface).onFocusChanged { surfaceFocused = it.isFocused }
                .then(
                    if (Signal.isTv) {
                        Modifier.onKeyEvent { event ->
                            val known = event.key in setOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.DirectionCenter, Key.Enter, Key.NumPadEnter)
                            if (!known) return@onKeyEvent false
                            if (event.type != KeyEventType.KeyDown) return@onKeyEvent true
                            val sideways = event.key == Key.DirectionLeft || event.key == Key.DirectionRight
                            if (event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter) {
                                // Beim Gedrückthalten nicht flackern.
                                if (event.nativeKeyEvent.repeatCount == 0) {
                                    resting = false
                                    session.togglePlay()
                                    showControls()
                                }
                            } else if (resting) {
                                // Seitwärts weckt nur, damit kein Sprung passiert.
                                wake()
                            } else if (sideways) {
                                skip(event.key == Key.DirectionRight)
                            } else {
                                showControls()
                                if (event.key == Key.DirectionDown) focus(buttons)
                                if (event.key == Key.DirectionUp && offersSomething) focus(overlay)
                            }
                            true
                        }.focusable(interactionSource = touch)
                    } else {
                        Modifier.clickable(touch, null) { if (controlsVisible) controlsVisible = false else showControls() }
                    },
                )
                .semantics { contentDescription = "Wiedergabe" },
        )

        AnimatedVisibility(controlsVisible, enter = fadeIn(Signal.Motion.sheet()), exit = fadeOut(Signal.Motion.sheet())) {
            Controls(route, session, flow, xray, label, pausedOnPicture, buttons, onClose, ::skip, { touches += 1 }, ::open, { deckHeight = it }) { focus(surface) }
        }

        // Hülle oben rechts oder Disc in der Mitte (am Fernseher), solange angehalten ist.
        val look = DiscLook.of(settings, route.origin?.resolution, session.formatLabel)
        val shown = label
        val insets = LocalPageInsets.current
        AnimatedVisibility(
            shown != null && pausedOnPicture && !resting && style == PauseDiscStyle.SLEEVE && controlsVisible,
            Modifier.align(Alignment.TopEnd).padding(horizontal = Signal.atLeast(20, 80)).padding(top = (if (Signal.isTv) Signal.pt(140) else 110.dp) + insets.top),
            slideInHorizontally(Signal.Motion.sheet()) { it / 2 } + fadeIn(), slideOutHorizontally(Signal.Motion.sheet()) { it / 2 } + fadeOut(),
        ) { shown?.let { CaseWithDisc(it, look, Signal.atLeast(104, 250), true, settings.discSpeed.seconds, toLeft = true, reach = 0.6f) } }
        if (Signal.isTv) {
            AnimatedVisibility(
                shown != null && pausedOnPicture && !resting && style == PauseDiscStyle.CENTER, Modifier.align(Alignment.Center).offset(y = -Signal.pt(70)),
                scaleIn(Signal.Motion.sheet(), 0.6f) + fadeIn(), scaleOut(Signal.Motion.sheet(), 0.6f) + fadeOut(),
            ) { shown?.let { PauseCenterDisc(it, look, Signal.pt(360), settings.discSpeed.seconds, "AUSWÄHLEN · WEITER") } }
        }

        EpisodeOverlay(session, flow, if (controlsVisible) deckHeight else null, panel == null, overlay, ::skip, { showControls(); focus(buttons) }) {
            focus(surface)
        }

        AnimatedVisibility(
            panel != null, Modifier.fillMaxSize(), slideInHorizontally(Signal.Motion.sheet()) { it / 3 } + fadeIn(), slideOutHorizontally(Signal.Motion.sheet()) { it / 3 } + fadeOut(),
        ) {
            // Beim Schließen bleibt der letzte Inhalt stehen, bis die Tafel draußen ist.
            val kept = remember { mutableStateOf(panel) }
            if (panel != null) kept.value = panel
            when (kept.value) {
                Panel.XRAY -> XRayPanel(xray, listOfNotNull(route.item.name, route.item.subtitle).joinToString(" · "), ::closePanel)
                Panel.EPISODES -> EpisodesPanel(flow, { video ->
                    closePanel()
                    flow.play(video, settings)
                }, ::closePanel)
                Panel.AUDIO -> TrackPanel("Player // Ton", session.audioTracks, null, ::closePanel)
                Panel.SUBTITLES -> TrackPanel("Player // Untertitel", session.subtitleTracks, PlayerTrack("aus", "Aus", session.subtitlesAreOff, session::turnSubtitlesOff), ::closePanel)
                null -> Unit
            }
        }

        AnimatedVisibility(resting && shown != null, Modifier.fillMaxSize(), fadeIn(tween(600)), fadeOut(tween(400))) {
            Box(if (Signal.isTv) Modifier else Modifier.clickable(remember { MutableInteractionSource() }, null) { wake() }) {
                shown?.let { PauseScreensaver(it, look, route.item.subtitle, session.time, session.duration, settings.discSpeed.seconds) }
            }
        }
    }
}

/** Bild im richtigen Seitenverhältnis, darin die Untertitel. Bildbasierte Untertitel sitzen so genau dort, wo sie hingehören. */
@OptIn(UnstableApi::class)
@Composable
private fun BoxScope.Picture(session: PlayerSession, raised: Boolean) = BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
    val size = session.videoSize
    val ratio = if (size.width > 0 && size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 16f / 9f
    val width = min(maxWidth, maxHeight * ratio)
    val height = width / ratio
    Box(Modifier.size(width, height)) {
        AndroidView({ SurfaceView(it).also(session::attach) }, Modifier.fillMaxSize(), onRelease = session::detach)
        // Untertitel dürfen den schwarzen Balken nicht brauchen, aber auch nicht unter der Zeitleiste liegen.
        val context = LocalContext.current
        val type = remember { runCatching { context.resources.getFont(app.frames.R.font.space_grotesk_500) }.getOrNull() }
        AndroidView(
            { SubtitleView(it) }, Modifier.fillMaxSize(),
            update = { subtitles ->
                subtitles.setStyle(CaptionStyleCompat(-1, 0, 0, CaptionStyleCompat.EDGE_TYPE_OUTLINE, -0x34000000, type))
                subtitles.setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, if (Signal.isTv) 22f else (height.value * 0.062f).coerceIn(14f, 24f))
                subtitles.setBottomPaddingFraction(if (raised) 0.24f else 0.07f)
                subtitles.setCues(session.cues.cues)
            },
        )
    }
}

// MARK: Bedienung

@Composable
private fun Controls(
    route: PlayerRoute, session: PlayerSession, flow: EpisodeFlow, xray: XRayModel, label: DiscLabel?, pausedOnPicture: Boolean, buttons: FocusRequester,
    onClose: () -> Unit, skip: (Boolean) -> Unit, onTouch: () -> Unit, open: (Panel) -> Unit, onDeck: (Dp) -> Unit, toSurface: () -> Unit,
) {
    val density = LocalDensity.current
    val settings = LocalAppModel.current.settings
    val insets = LocalPageInsets.current
    val shade = Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.75f), 0.3f to Color.Transparent, 0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))
    Box(Modifier.fillMaxSize().background(shade)) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = Signal.atLeast(20, 80)).padding(top = Signal.atLeast(16, 56) + insets.top, bottom = Signal.atLeast(16, 56) + insets.bottom),
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Signal.pt(24)), Alignment.Top) {
                if (!Signal.isTv) SignalButton("‹  ZURÜCK", onClose)
                Column(Modifier.weight(1f), Arrangement.spacedBy(Signal.pt(6))) {
                    route.item.subtitle?.let { SignalEyebrow(it) }
                    Text(route.item.name, signal(44, 700, tracking = -0.03), maxLines = 1)
                }
                session.formatLabel?.let { SignalBadge(it, BadgeKind.PICTURE) }
            }
            Box(Modifier.weight(1f))
            // Am Handy steht an derselben Stelle „Intro überspringen“ oder die nächste Folge, die gehen vor.
            val isTaken = !Signal.isTv && (flow.activeSkip != null || flow.card != null)
            if (pausedOnPicture && !isTaken) Box(Modifier.padding(bottom = Signal.pt(20))) { XRayTeaser(xray) }
            Flash(session.flash, Modifier.align(Alignment.CenterHorizontally).padding(bottom = Signal.pt(16)))
            Column(Modifier.onSizeChanged { onDeck(with(density) { it.height.toDp() }) }) {
                ScrubBar(session, settings.scrubPreview, onTouch)
                Row(Modifier.fillMaxWidth().padding(top = Signal.pt(22)), Arrangement.spacedBy(Signal.Control.spacing), Alignment.CenterVertically) {
                    if (Signal.isTv) {
                        Text("◀ ${settings.skipBackward} S   ·   ${settings.skipForward} S ▶", signalMono(15, color = Signal.Palette.textMuted), maxLines = 1)
                    }
                    Push()
                    SignalFlow(
                        // Von den Tasten führt „hoch“ zurück ins Bild.
                        Modifier.focusRequester(buttons).focusGroup().onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown) onTouch()
                            val up = Signal.isTv && event.key == Key.DirectionUp
                            if (up && event.type == KeyEventType.KeyDown) toSurface()
                            up
                        },
                        Signal.Control.spacing, Alignment.End,
                    ) {
                        if (flow.isSeries) SignalButton("FOLGEN", { open(Panel.EPISODES) })
                        if (flow.next != null) SignalButton("NÄCHSTE FOLGE  »", { flow.playNext(settings) })
                        if (!xray.isEmpty) SignalButton("X-RAY", { open(Panel.XRAY) })
                        if (session.audioTracks.size > 1) SignalButton("TON", { open(Panel.AUDIO) })
                        if (session.subtitleTracks.isNotEmpty()) SignalButton("UNTERTITEL", { open(Panel.SUBTITLES) })
                    }
                }
            }
        }
        if (!Signal.isTv && session.failure == null) {
            // Mitten im Bild brauchen die Tasten einen eigenen Grund, sonst verschwindet die Schrift auf hellen Szenen.
            val ground = Modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            // Quer ist es eng: Steht rechts „Intro überspringen“ oder die nächste Folge, rücken die Tasten ein Stück hoch.
            val isTight = LocalConfiguration.current.screenHeightDp < 480 && (flow.activeSkip != null || flow.card != null)
            Row(Modifier.align(Alignment.Center).offset(y = if (isTight) (-30).dp else 0.dp), Arrangement.spacedBy(Signal.pt(28)), Alignment.CenterVertically) {
                SignalButton("«  ${settings.skipBackward} S", { skip(false) }, ground)
                if (settings.pauseDisc == PauseDiscStyle.CENTER && pausedOnPicture && label != null) {
                    Box(Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = session::togglePlay)) {
                        PauseCenterDisc(label, DiscLook.of(settings, route.origin?.resolution, session.formatLabel), 118.dp, settings.discSpeed.seconds, "▶  WEITER")
                    }
                } else {
                    SignalButton(if (session.isPlaying) "PAUSE" else "▶  WEITER", { session.togglePlay(); onTouch() }, kind = ButtonKind.PRIMARY)
                }
                SignalButton("${settings.skipForward} S  »", { skip(true) }, ground)
            }
        }
    }
}

@Composable
private fun Flash(text: String?, modifier: Modifier = Modifier) = AnimatedVisibility(
    text != null, modifier, scaleIn(Signal.Motion.press(), 0.7f) + fadeIn(Signal.Motion.press()), scaleOut(Signal.Motion.sheet(), 0.7f) + fadeOut(),
) {
    val kept = remember { arrayOf("") }
    if (text != null) kept[0] = text
    Text(kept[0], signalMono(26, 700, Signal.Palette.accent), maxLines = 1)
}

/** Zeitleiste mit Puffer, Position und beim Spulen der Zeitmarke über dem Ziel. */
@Composable
private fun ScrubBar(session: PlayerSession, preview: Boolean, onTouch: () -> Unit) {
    val duration = session.duration
    val shown = session.scrubTime ?: session.time
    val fraction = if (duration > 0) (shown / duration).toFloat().coerceIn(0f, 1f) else 0f
    val ahead = if (duration > 0) (session.buffered / duration).toFloat().coerceIn(0f, 1f) else 0f
    val scrubbing = session.scrubTime != null
    val line = Signal.Palette.line
    val accent = Signal.Palette.accent
    val fill = Signal.Palette.accentFill
    val bar = Signal.atLeast(6, 10)
    // Am Handy greift der Finger eine höhere Zone, gezeichnet wird nur der schmale Strich in ihrer Mitte.
    val grip = if (Signal.isTv) bar else 40.dp
    val knob = Signal.atLeast(14, 22) * if (scrubbing) 1.35f else 1f
    val length by rememberUpdatedState(duration)
    val live by rememberUpdatedState(preview)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(if (Signal.isTv) Signal.pt(14) else 0.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(grip)) {
            val width = maxWidth
            Box(
                Modifier.fillMaxSize()
                    .then(
                        // Ziehen spult. Am Fernseher übernehmen das die Richtungstasten.
                        if (Signal.isTv) Modifier else Modifier.graphicsLayer { clip = false }.pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                fun move(x: Float) {
                                    if (length <= 0) return
                                    session.scrub((x / size.width).coerceIn(0f, 1f) * length, live)
                                    onTouch()
                                }
                                down.consume()
                                move(down.position.x)
                                horizontalDrag(down.id) {
                                    it.consume()
                                    move(it.position.x)
                                }
                                session.commitScrub()
                                onTouch()
                            }
                        },
                    )
                    .drawBehind {
                        val height = bar.toPx()
                        val corner = CornerRadius(height / 2)
                        val origin = Offset(0f, (size.height - height) / 2)
                        drawRoundRect(line, origin, Size(size.width, height), corner)
                        drawRoundRect(accent.copy(alpha = 0.35f), origin, Size(size.width * ahead, height), corner)
                        drawRoundRect(fill, origin, Size(size.width * fraction, height), corner)
                        val center = Offset(size.width * fraction, size.height / 2)
                        val radius = knob.toPx() / 2
                        val halo = radius * if (scrubbing) 3.2f else 2.4f
                        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.5f), Color.Transparent), center, halo), halo, center)
                        drawCircle(accent, radius, center)
                    },
            )
            if (scrubbing) {
                val tag = Signal.atLeast(64, 120)
                Box(
                    Modifier.offset(x = (width * fraction - tag / 2).coerceIn(0.dp, (width - tag).coerceAtLeast(0.dp)), y = (grip - bar) / 2 - Signal.atLeast(40, 74))
                        .background(Signal.Palette.accentFill, RoundedCornerShape(5.dp)).padding(horizontal = Signal.pt(10), vertical = Signal.pt(4)),
                ) { Text(formatPlaybackTime(shown), signalMono(20, 700, Signal.Palette.onAccent), maxLines = 1) }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Text(formatPlaybackTime(shown), signalMono(19), maxLines = 1)
            Push()
            if (duration > 0) Text("−" + formatPlaybackTime(maxOf(0.0, duration - shown)), signalMono(19), maxLines = 1)
        }
    }
}

// MARK: Tafeln rechts

/** Rahmen der Tafeln im Player: gleitet von rechts herein, hält am Fernseher den Fokus, unten „Schließen“. */
@Composable
fun PlayerPanel(
    width: Dp, eyebrow: String, onClose: () -> Unit, header: @Composable () -> Unit = {}, overlay: @Composable () -> Unit = {}, content: @Composable () -> Unit,
) {
    val insets = LocalPageInsets.current
    val requester = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    if (Signal.isTv) {
        LaunchedEffect(Unit) {
            repeat(20) {
                delay(100)
                if (hasFocus) return@LaunchedEffect
                runCatching { requester.requestFocus(FocusDirection.Down) }
            }
        }
    }
    val accent = Signal.Palette.accent
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, enabled = !Signal.isTv, onClick = onClose), Alignment.CenterEnd) {
        Box(
            Modifier.widthIn(max = width).fillMaxWidth().fillMaxHeight().focusRequester(requester).onFocusChanged { hasFocus = it.hasFocus }
                .focusProperties { onExit = { if (Signal.isTv) cancelFocusChange() } }.focusGroup()
                .background(Signal.Palette.sidebar).drawBehind { drawRect(accent, size = Size(3.dp.toPx(), size.height)) }
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } },
        ) {
            Column(
                Modifier.fillMaxSize().padding(
                    // Am Fernseher rechts, oben und unten der sichere Rand wie bei der Zeitleiste.
                    start = Signal.pt(32), end = if (Signal.isTv) Signal.pt(80) else Signal.pt(32),
                    top = Signal.pt(if (Signal.isTv) 56 else 32) + insets.top, bottom = Signal.pt(if (Signal.isTv) 56 else 32) + insets.bottom,
                ), Arrangement.spacedBy(Signal.pt(16)),
            ) {
                SignalEyebrow(eyebrow)
                header()
                Box(Modifier.weight(1f)) { content() }
                SignalButton("SCHLIESSEN", onClose)
            }
            overlay()
        }
    }
}

@Composable
private fun TrackPanel(eyebrow: String, tracks: List<PlayerTrack>, off: PlayerTrack?, onClose: () -> Unit) = PlayerPanel(Signal.atLeast(300, 620), eyebrow, onClose) {
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Signal.pt(10)), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = Signal.pt(10))) {
        items(listOfNotNull(off) + tracks, { it.id }) { track ->
            SignalCard(track.select, radius = 8.dp, grows = false) {
                Row(
                    Modifier.fillMaxWidth().signalPanel(track.isActive).heightIn(min = Signal.atLeast(44, 64)).padding(horizontal = Signal.pt(20)),
                    Arrangement.spacedBy(Signal.pt(14)), Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(Signal.atLeast(10, 18)).background(if (track.isActive) Signal.Palette.accent else Signal.Palette.border.copy(alpha = 0.5f), CircleShape))
                    Text(track.label, signal(24, if (track.isActive) 600 else 500), maxLines = 1)
                }
            }
        }
    }
}
