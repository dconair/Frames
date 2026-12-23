package app.frames.design

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.frames.core.LaunchStyle
import kotlinx.coroutines.delay
import kotlin.math.PI

/**
 * Start-Animation. Es gibt acht davon, [LaunchStyle] nennt sie. Alle enden beim Logo „Einzelbilder“ mit der Wortmarke.
 * Jede läuft als Folge von Schritten: Ein Schritt setzt den Zustand, dazwischen wird weich überführt.
 */
@Composable
fun LaunchAnimation(style: LaunchStyle, modifier: Modifier = Modifier, unit: Float = if (Signal.isTv) 0.75f else 1f) {
    var step by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        style.delays.forEachIndexed { index, millis ->
            delay(millis.toLong())
            step = index + 1
        }
    }
    val spec = style.spec(step)
    Box(modifier.background(Signal.Palette.background).clearAndSetSemantics { contentDescription = "Frames" }, Alignment.Center) {
        when (style) {
            LaunchStyle.ZEICHNEN -> Row(Modifier, Arrangement.spacedBy((24 * unit).dp), Alignment.CenterVertically) {
                FrameMark(style.pieces(step), spec, Modifier.size((104 * unit).dp, (96 * unit).dp))
                Wordmark(step >= 4, 40 * unit)
            }
            LaunchStyle.ABTASTER -> ScanScene(step, unit)
            LaunchStyle.COUNTDOWN -> {
                CountdownScene(step, unit)
                Finale(style, step, spec, unit)
            }
            else -> Finale(style, step, spec, unit)
        }
    }
}

@Composable
private fun Finale(style: LaunchStyle, step: Int, spec: AnimationSpec<Float>, unit: Float) =
    Column(Modifier, Arrangement.spacedBy((30 * unit).dp), Alignment.CenterHorizontally) {
        FrameMark(style.pieces(step), spec, Modifier.size((156 * unit).dp, (144 * unit).dp))
        when (style) {
            LaunchStyle.AUFFAECHERN -> TypedWordmark(step, unit)
            LaunchStyle.FILMSTREIFEN, LaunchStyle.COUNTDOWN -> Wordmark(step >= 5, 44 * unit)
            else -> Wordmark(step >= 4, 44 * unit)
        }
    }

/** Pause vor jedem Schritt in Millisekunden. */
private val LaunchStyle.delays: List<Int>
    get() = when (this) {
        LaunchStyle.STAPEL -> listOf(200, 260, 260, 260)
        LaunchStyle.FILMSTREIFEN -> listOf(150, 170, 170, 520, 330)
        LaunchStyle.AUFFAECHERN -> listOf(250, 300, 300, 70, 70, 70, 70, 70, 70, 700)
        LaunchStyle.ZEICHNEN -> listOf(150, 450, 450, 450)
        LaunchStyle.BLITZ -> listOf(250, 300, 450, 260)
        LaunchStyle.ABTASTER -> listOf(250, 150, 1000)
        LaunchStyle.COUNTDOWN -> listOf(250, 480, 480, 480, 300)
        LaunchStyle.HUEPFER -> listOf(200, 600, 200, 200)
    }

/** Feder aus Antwortzeit und Dämpfung. */
private fun response(seconds: Double, damping: Float) = SpringSpec<Float>(damping, ((2 * PI / seconds) * (2 * PI / seconds)).toFloat())

private fun LaunchStyle.spec(step: Int): AnimationSpec<Float> = when (this) {
    LaunchStyle.HUEPFER -> if (step == 1) SpringSpec(0.38f, 140f) else if (step == 4) Signal.Motion.sheet() else response(0.35, 0.55f)
    LaunchStyle.BLITZ -> if (step == 1) tween(200, easing = EaseIn) else if (step == 2) tween(500, easing = EaseOut) else Signal.Motion.sheet()
    LaunchStyle.ZEICHNEN -> if (step <= 2) tween(420, easing = EaseInOut) else Signal.Motion.sheet()
    LaunchStyle.FILMSTREIFEN -> if (step == 4) response(0.5, 0.78f) else Signal.Motion.sheet()
    LaunchStyle.COUNTDOWN -> response(0.3, 0.7f)
    else -> Signal.Motion.sheet()
}

private fun wordStyle(size: Float) = TextStyle(
    fontFamily = SignalFonts.sans, fontSize = size.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.03).em, color = Signal.Palette.text,
)

@Composable
private fun Wordmark(shown: Boolean, size: Float) {
    val value by animateFloatAsState(if (shown) 1f else 0f, Signal.Motion.sheet(), label = "wortmarke")
    Text("frames", wordStyle(size), Modifier.graphicsLayer {
        alpha = value.coerceIn(0f, 1f)
        translationY = (1 - value) * 14.dp.toPx()
    }, maxLines = 1)
}

/** Die Wortmarke Buchstabe für Buchstabe, hinten ein Cursor in Signalfarbe. */
@Composable
private fun TypedWordmark(step: Int, unit: Float) =
    Row(Modifier.width((190 * unit).dp).height((56 * unit).dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Text("frames".take((step - 3).coerceIn(0, 6)), wordStyle(44 * unit), maxLines = 1)
        if (step in 3..9) Box(Modifier.size((8 * unit).dp, (38 * unit).dp).background(Signal.Palette.accent))
    }

@Composable
private fun ScanScene(step: Int, unit: Float) {
    val progress by animateFloatAsState(if (step >= 2) 1f else 0f, Signal.Motion.linear(900), label = "abtaster")
    val line by animateFloatAsState(if (step in 1..2) 1f else 0f, tween(300), label = "linie")
    val accent = Signal.Palette.accent
    Box(
        Modifier.size((340 * unit).dp, (250 * unit).dp).drawWithContent {
            clipRect(bottom = size.height * progress) { this@drawWithContent.drawContent() }
            val y = size.height * progress
            val glow = 14.dp.toPx()
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.4f), Color.Transparent), y - glow, y + glow),
                Offset(0f, y - glow), Size(size.width, 2 * glow), alpha = line,
            )
            drawRect(accent, Offset(0f, y - 1.5.dp.toPx()), Size(size.width, 3.dp.toPx()), alpha = line)
        },
        Alignment.Center,
    ) {
        Column(Modifier, Arrangement.spacedBy((30 * unit).dp), Alignment.CenterHorizontally) {
            FrameMark(stack, Signal.Motion.sheet(), Modifier.size((156 * unit).dp, (144 * unit).dp))
            Text("frames", wordStyle(44 * unit), maxLines = 1)
        }
    }
}

/** Der Vorspann: Rahmen mit Fadenkreuz, darin die Zahl. */
@Composable
private fun CountdownScene(step: Int, unit: Float) {
    val shown by animateFloatAsState(if (step in 1..3) 1f else 0f, response(0.3, 0.7f), label = "vorspann")
    val border = Signal.Palette.border
    val hair = Signal.Palette.line
    Box(
        Modifier.size((190 * unit).dp, (140 * unit).dp).graphicsLayer {
            alpha = shown.coerceIn(0f, 1f)
            val zoom = if (step >= 4) 0.6f + 0.4f * shown else 1f
            scaleX = zoom
            scaleY = zoom
        }.drawBehind {
            drawRect(border, style = Stroke(3.dp.toPx()))
            drawRect(hair, Offset(size.width / 2 - 1.dp.toPx(), 8.dp.toPx()), Size(2.dp.toPx(), size.height - 16.dp.toPx()))
            drawRect(hair, Offset(8.dp.toPx(), size.height / 2 - 1.dp.toPx()), Size(size.width - 16.dp.toPx(), 2.dp.toPx()))
        },
        Alignment.Center,
    ) {
        Text(
            "${(4 - step).coerceIn(1, 3)}",
            TextStyle(fontFamily = SignalFonts.mono, fontSize = (104 * unit).sp, fontWeight = FontWeight.Bold, color = Signal.Palette.accent), maxLines = 1,
        )
    }
}

// MARK: Das Zeichen in Teilen

/** Zustand eines der drei Bilder. Standard ist: sichtbar und an seinem Platz im Stapel. `trim`: wie weit der Rahmen gezeichnet ist. */
private data class MarkPiece(
    val opacity: Float = 1f, val dx: Float = 0f, val dy: Float = 0f, val scale: Float = 1f, val trim: Float = 1f, val glow: Float = 0f,
)

private val hidden = MarkPiece(opacity = 0f)
private val stack = listOf(MarkPiece(), MarkPiece(), MarkPiece(glow = 1f))

private fun LaunchStyle.pieces(step: Int): List<MarkPiece> = when (this) {
    // Jedes Bild startet auf dem Platz seines Vorgängers und gleitet auf seinen eigenen.
    LaunchStyle.STAPEL -> (0..2).map { index ->
        (if (step >= 1 + index) MarkPiece() else hidden.copy(dx = -20f, dy = -24f)).copy(glow = if (index == 2 && step >= 3) 1f else 0f)
    }
    // Drei Bilder nebeneinander, dann rücken sie zum Stapel zusammen.
    LaunchStyle.FILMSTREIFEN -> (0..2).map { index ->
        val opacity = if (step >= 1 + index || step >= 4) 1f else 0f
        val glow = if (index == 2 && step >= 1) 1f else 0f
        if (step < 4) MarkPiece(opacity, -35f + 35 * index, 24f - 24 * index, 0.6f, glow = glow) else MarkPiece(opacity, glow = glow)
    }
    // Das leuchtende Bild steht zuerst allein, die beiden anderen fächern sich dahinter auf.
    LaunchStyle.AUFFAECHERN -> listOf(
        if (step >= 3) MarkPiece() else hidden.copy(dx = 40f, dy = 48f), if (step >= 2) MarkPiece() else hidden.copy(dx = 20f, dy = 24f),
        if (step >= 1) MarkPiece(glow = 1f) else hidden,
    )
    // Die Rahmen werden gezeichnet, dann füllt sich das vorderste Bild.
    LaunchStyle.ZEICHNEN -> listOf(
        if (step >= 1) MarkPiece() else hidden.copy(trim = 0f), if (step >= 2) MarkPiece() else hidden.copy(trim = 0f),
        if (step >= 3) MarkPiece(glow = 1f) else hidden.copy(scale = 0.8f),
    )
    // Das vorderste Bild bläht sich zum Blitz über den Bildschirm und zieht sich zusammen.
    LaunchStyle.BLITZ -> listOf(
        if (step >= 3) MarkPiece() else hidden.copy(dx = -40f, dy = -48f), if (step >= 3) MarkPiece() else hidden.copy(dx = -20f, dy = -24f),
        if (step == 0) hidden.copy(scale = 0.3f) else if (step == 1) MarkPiece(scale = 42f) else MarkPiece(glow = 1f),
    )
    LaunchStyle.ABTASTER -> stack
    LaunchStyle.COUNTDOWN -> if (step >= 4) stack else listOf(hidden, hidden, hidden)
    // Das vorderste Bild fällt herein und federt, die anderen springen dahinter auf.
    LaunchStyle.HUEPFER -> listOf(
        if (step >= 3) MarkPiece() else hidden.copy(scale = 0.5f), if (step >= 2) MarkPiece() else hidden.copy(scale = 0.5f),
        (if (step >= 1) MarkPiece() else hidden.copy(dy = -320f)).copy(glow = if (step >= 2) 1f else 0f),
    )
}

@Composable
private fun animated(piece: MarkPiece, spec: AnimationSpec<Float>): MarkPiece {
    val opacity by animateFloatAsState(piece.opacity, spec, label = "deckkraft")
    val dx by animateFloatAsState(piece.dx, spec, label = "x")
    val dy by animateFloatAsState(piece.dy, spec, label = "y")
    val scale by animateFloatAsState(piece.scale, spec, label = "größe")
    val trim by animateFloatAsState(piece.trim, spec, label = "strich")
    val glow by animateFloatAsState(piece.glow, spec, label = "schein")
    return MarkPiece(opacity.coerceIn(0f, 1f), dx, dy, scale, trim.coerceIn(0f, 1f), glow.coerceIn(0f, 1f))
}

@Composable
private fun FrameMark(pieces: List<MarkPiece>, spec: AnimationSpec<Float>, modifier: Modifier) {
    val (back, middle, front) = pieces.map { animated(it, spec) }
    val border = Signal.Palette.border
    val background = Signal.Palette.background
    val muted = Signal.Palette.textMuted
    val accent = Signal.Palette.accent
    Canvas(modifier) {
        val unit = minOf(size.width / 130, size.height / 120)
        val frame = Size(78 * unit, 58 * unit)
        fun place(piece: MarkPiece, x: Float, y: Float, draw: DrawScope.(Offset) -> Unit) {
            if (piece.opacity <= 0.001f) return
            val origin = Offset((x + piece.dx) * unit, (y + piece.dy) * unit)
            scale(piece.scale, piece.scale, origin + Offset(frame.width / 2, frame.height / 2)) { draw(origin) }
        }
        place(back, 6f, 6f) { outline(it, frame, back, border, 9 * unit) }
        place(middle, 26f, 30f) {
            drawRect(background, it, frame, alpha = middle.opacity)
            outline(it, frame, middle, muted, 9 * unit)
        }
        place(front, 46f, 54f) { origin ->
            if (front.glow > 0 && front.scale < 3) {
                val radius = frame.width * 1.05f
                val center = origin + Offset(frame.width / 2, frame.height / 2)
                drawCircle(
                    Brush.radialGradient(listOf(accent.copy(alpha = 0.38f * front.glow), Color.Transparent), center, radius), radius, center, alpha = front.opacity,
                )
            }
            drawRect(accent, origin, frame, alpha = front.opacity)
        }
    }
}

private fun DrawScope.outline(origin: Offset, frame: Size, piece: MarkPiece, color: Color, width: Float) {
    if (piece.trim >= 0.999f) {
        drawRect(color, origin, frame, alpha = piece.opacity, style = Stroke(width))
        return
    }
    val path = Path().apply { addRect(androidx.compose.ui.geometry.Rect(origin, frame)) }
    val measure = PathMeasure().apply { setPath(path, false) }
    val part = Path()
    measure.getSegment(0f, measure.length * piece.trim, part, true)
    drawPath(part, color, piece.opacity, Stroke(width))
}

/** Die Start-Animation über dem ganzen Bildschirm. */
@Composable
fun LaunchCover(style: LaunchStyle) = LaunchAnimation(style, Modifier.fillMaxSize())
