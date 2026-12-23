package app.frames.disc

import android.graphics.Paint
import android.graphics.Typeface
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.frames.core.DiscCaseColor
import app.frames.core.DiscLabel
import app.frames.core.DiscPrint
import app.frames.core.LogoStyle
import app.frames.core.PlaybackSettings
import app.frames.core.StreamInfo
import app.frames.design.*
import kotlinx.coroutines.delay
import kotlin.math.exp

/** Wie Hülle und Disc aussehen: Aufdruck, Farbe der Hülle, Bildformat der laufenden Quelle („2160p · HDR10“). */
data class DiscLook(val print: DiscPrint, val blackCase: Boolean, val uhd: Boolean, val format: String) {
    companion object {
        fun of(settings: PlaybackSettings, resolution: StreamInfo.Resolution?, dynamicRange: String?): DiscLook {
            val shown = resolution ?: StreamInfo.Resolution.FULL_HD
            val uhd = shown == StreamInfo.Resolution.UHD
            val black = when (settings.discCaseColor) {
                DiscCaseColor.SOURCE -> uhd
                DiscCaseColor.BLACK -> true
                DiscCaseColor.BLUE -> false
            }
            return DiscLook(settings.discPrint, black, uhd, listOfNotNull(shown.label, dynamicRange).joinToString(" · "))
        }
    }
}

private const val CASE_WIDTH = 270
private const val CASE_HEIGHT = 342
private const val DISC = 300

/** Durchmesser der Disc zur Breite der Hülle, wie bei einer echten Blu-ray (135 × 171 mm, Disc 120 mm). */
private const val DISC_TO_CASE = 0.89f

/**
 * Hülle und Disc werden in festen Entwurfsmaßen gezeichnet und dann auf die gewünschte Größe gebracht:
 * Innerhalb gilt eine eigene Dichte, ein Entwurfspunkt ist ein dp. So stehen Schrift und Abstände auf jedem
 * Gerät im selben Verhältnis und bleiben dabei scharf.
 */
@Composable
private fun Drafted(width: Dp, draftWidth: Int, draftHeight: Int, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val density = LocalDensity.current
    Box(modifier.size(width, width * draftHeight / draftWidth)) {
        CompositionLocalProvider(LocalDensity provides Density(density.density * (width.value / draftWidth), 1f)) {
            Box(Modifier.requiredSize(draftWidth.dp, draftHeight.dp), content = content)
        }
    }
}

// MARK: Schrift in Entwurfsmaßen

private fun sans(size: Double, weight: Int = 700, tracking: Double = 0.0, color: Color = Color.White) =
    TextStyle(fontFamily = SignalFonts.sans, fontSize = size.sp, fontWeight = FontWeight(weight), letterSpacing = tracking.sp, color = color)

private fun mono(size: Double, color: Color = Color.White) = TextStyle(fontFamily = SignalFonts.mono, fontSize = size.sp, fontWeight = FontWeight(500), color = color)

private val condensedFamily = FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL))

/** Schmale Schrift wie im Abspannblock eines Filmplakats. */
private fun condensed(size: Double, weight: Int = 400, tracking: Double = 0.0, color: Color = Color.White) =
    TextStyle(fontFamily = condensedFamily, fontSize = size.sp, fontWeight = FontWeight(weight), letterSpacing = tracking.sp, color = color)

/** Altersfreigabe als farbiges Feld, wie auf deutschen Hüllen. */
@Composable
private fun RatingBadge(rating: String, size: Double = 22.0) {
    val (ground, ink) = when (rating) {
        "0" -> Color.White to Color.Black
        "6" -> hex(0xF5D90A) to Color.Black
        "12" -> hex(0x2FA84F) to Color.White
        "16" -> hex(0x1C79C0) to Color.White
        "18" -> hex(0xD52B1E) to Color.White
        else -> hex(0x333333) to Color.White
    }
    val isNumber = rating.all { it.isDigit() }
    val shape = RoundedCornerShape((size * 0.1).dp)
    Column(
        Modifier.height(size.dp).then(if (isNumber) Modifier.width(size.dp) else Modifier.widthIn(min = size.dp)).background(ground, shape)
            .border(0.6.dp, Color.White.copy(alpha = 0.6f), shape).padding(horizontal = if (isNumber) 0.dp else (size * 0.15).dp),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        if (isNumber) Text("FSK", sans(size * 0.23, color = ink).copy(lineHeight = 1.em), maxLines = 1)
        Text(rating, sans(size * if (isNumber) 0.5 else 0.3, color = ink).copy(lineHeight = 1.em), maxLines = 1)
    }
}

private val discSettings = PlaybackSettings(logoStyle = LogoStyle.SHADOW)

/** Titel als Logo, sonst in Schrift. */
@Composable
private fun DiscTitle(label: DiscLabel, width: Int, height: Int, fontSize: Int) =
    TitleLogo(label.title.uppercase(), listOfNotNull(label.logo), discSettings, width.dp, height.dp, Modifier.width(width.dp), centered = true, fontSize = (fontSize / Signal.scale).toInt())

/** Der Abspannblock: Studio, Regie, Besetzung, dann der Stab, wie unten auf einem Filmplakat. */
private val DiscLabel.billing: String
    get() = buildList {
        studio?.let { add("$it präsentiert") }
        director?.let { add("einen Film von $it") }
        addAll(cast.take(5))
        add("„$title“")
        for (credit in credits) if (credit.role != DiscLabel.Role.DIRECTOR) add("${credit.role.label.lowercase()} ${credit.names.joinToString(" und ")}")
        director?.let { add("regie $it") }
    }.joinToString(" · ").uppercase()

// MARK: Hülle

/**
 * Vorderseite einer Blu-ray-Hülle: Band oben (schwarz „4K ULTRA HD“ oder blau „BLU-RAY DISC“),
 * darunter das Cover mit Besetzung, Logo, Slogan, Abspannblock, Freigabe und Studio.
 */
@Composable
fun BluRayCase(label: DiscLabel, look: DiscLook, width: Dp, modifier: Modifier = Modifier) = Drafted(
    width, CASE_WIDTH, CASE_HEIGHT, modifier.clearAndSetSemantics { contentDescription = "Hülle ${label.title}" },
) {
    val plastic = if (look.blackCase) listOf(0x050506L, 0x1A1B1EL, 0x0B0B0CL) else listOf(0x0D3B8CL, 0x2A6FE0L, 0x1D5FD1L)
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.fillMaxSize().dropShadow(shape, Shadow(22.dp, Color.Black.copy(alpha = 0.6f), offset = DpOffset(0.dp, 14.dp))).clip(shape)
            .background(Brush.horizontalGradient(0f to hex(plastic[0]), 0.06f to hex(plastic[1]), 0.12f to hex(plastic[2])))
            .drawWithContent {
                drawContent()
                // Glanz auf der Folie und die Kante der Hülle.
                drawRect(
                    Brush.linearGradient(
                        0f to Color.White.copy(alpha = 0.22f), 0.34f to Color.Transparent, 0.7f to Color.Transparent, 1f to Color.White.copy(alpha = 0.06f),
                        start = Offset.Zero, end = Offset(size.width, size.height),
                    ),
                )
                drawRoundRect(Color.White.copy(alpha = 0.2f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()), style = Stroke(1.dp.toPx()))
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.height(30.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            if (look.uhd) {
                Text("4K", sans(15.0, tracking = 0.8), maxLines = 1)
                Text("ULTRA HD", sans(13.0, 500, 2.8), maxLines = 1)
            } else {
                Text("BLU-RAY DISC", sans(13.0, 500, 2.8), maxLines = 1)
            }
        }
        CaseCover(label, look)
    }
}

@Composable
private fun CaseCover(label: DiscLabel, look: DiscLook) {
    val ground = hex(0x0A0603)
    Box(Modifier.size(254.dp, 304.dp).clip(RoundedCornerShape(2.dp)).background(hex(0x15120F))) {
        // Das Poster steht in voller Breite oben an. Sein eigener Titel liegt fast immer unten und verschwindet
        // im schwarzen Feld, darüber kommt das Logo. So steht der Titel nicht doppelt hinter dem Text.
        ChainedImage(listOfNotNull(label.poster), Modifier.fillMaxSize(), alignment = Alignment.TopCenter)
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.35f), 0.2f to Color.Transparent, 0.4f to Color.Transparent, 0.62f to ground.copy(alpha = 0.86f), 0.72f to ground, 1f to ground,
                ),
            ),
        )
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (label.cast.isNotEmpty()) {
                FittingText(
                    label.cast.take(3).joinToString("   ").uppercase(), condensed(9.5, 500, 1.6).copy(textAlign = TextAlign.Center),
                    Modifier.fillMaxWidth().padding(top = 9.dp, start = 10.dp, end = 10.dp), minimum = 0.6f,
                )
            }
            // Der Werbesatz steht wie auf echten Hüllen oben, unten ist der Platz für Titel und Angaben.
            label.tagline?.let {
                FittingText(
                    it.uppercase(), condensed(8.0, 400, 2.0, Color.White.copy(alpha = 0.9f)).copy(textAlign = TextAlign.Center),
                    Modifier.fillMaxWidth().padding(top = 4.dp, start = 14.dp, end = 14.dp), minimum = 0.7f,
                )
            }
            Box(Modifier.weight(1f))
            DiscTitle(label, 200, 50, 24)
            label.season?.let { Text("STAFFEL $it", sans(9.0, 500, 3.0), Modifier.padding(top = 5.dp), maxLines = 1) }
            Text(
                label.billing, condensed(6.0, 400, 0.35, Color.White.copy(alpha = 0.82f)).copy(lineHeight = 1.2.em),
                Modifier.padding(top = 10.dp, start = 18.dp, end = 18.dp), maxLines = 5, align = TextAlign.Center,
            )
            Row(Modifier.fillMaxWidth().padding(start = 9.dp, end = 9.dp, top = 8.dp, bottom = 7.dp).height(24.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Box(Modifier.weight(1f), Alignment.CenterStart) { label.rating?.let { RatingBadge(it) } }
                Text(
                    listOfNotNull(label.runtimeMinutes?.let { "$it MIN" }, label.year, look.format).joinToString(" · "), mono(6.5, Color.White.copy(alpha = 0.85f)), maxLines = 1,
                )
                Box(Modifier.weight(1f), Alignment.CenterEnd) {
                    label.studio?.let { FittingText(it.uppercase(), condensed(8.0, 600, 1.2).copy(textAlign = TextAlign.End), minimum = 0.6f) }
                }
            }
        }
    }
}

// MARK: Disc

/**
 * Aufbau wie bei einer gepressten Disc, in Anteilen des Radius:
 * Loch bis 0,125, klare Nabe bis 0,26, Spiegelring bis 0,36, Aufdruck bis 0,975, klarer Rand.
 */
private const val HOLE = 0.125f
private const val HUB = 0.26f
private const val MIRROR = 0.36f
private const val PRINT = 0.975f

/** Ring zwischen zwei Radien, als Anteil des halben Durchmessers. */
private fun ring(size: Size, inner: Float, outer: Float): Path {
    val center = Offset(size.width / 2, size.height / 2)
    val radius = size.minDimension / 2
    return Path().apply {
        fillType = PathFillType.EvenOdd
        addOval(Rect(center, radius * outer))
        addOval(Rect(center, radius * inner))
    }
}

private fun Modifier.clipRing(inner: Float, outer: Float): Modifier = drawWithContent { clipPath(ring(size, inner, outer)) { this@drawWithContent.drawContent() } }

private val rainbow = listOf(0xFFC6E4L, 0xBFEAFFL, 0xFFF4B8L, 0xD3C2FFL, 0xB4F3D8L, 0xFFC6E4L, 0xBFEAFFL, 0xFFF4B8L, 0xD3C2FFL, 0xB4F3D8L, 0xFFC6E4L).map(::hex)
private val silver = listOf(0xD9DEE4L, 0x9EA5AEL, 0xF2F4F7L, 0xA9B0B9L, 0xE4E8ECL, 0x959CA6L, 0xD9DEE4L).map(::hex)

/** Ob das System Bewegung abgeschaltet hat (Bedienungshilfen). Dann steht die Disc still. */
@Composable
fun reducesMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/**
 * Winkel der Disc. Läuft beim Pausieren weich an und beim Fortsetzen weich aus.
 * Gelesen wird er erst beim Zeichnen, damit nicht jedes Bild die Ansicht neu baut.
 */
@Composable
private fun rememberSpin(spinning: Boolean, period: Int): () -> Float {
    val angle = remember { mutableFloatStateOf(0f) }
    val target by rememberUpdatedState(if (spinning && !reducesMotion()) 360f / period else 0f)
    LaunchedEffect(spinning) {
        var speed = 0f
        var last = 0L
        while (spinning || speed > 0.05f) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceIn(0f, 0.05f)
                last = now
                speed += (target - speed) * (1 - exp(-dt * if (target > speed) 1.6f else 2.4f))
                angle.floatValue = (angle.floatValue + speed * dt) % 360
            }
        }
    }
    return { angle.floatValue }
}

/** Die Disc. Der Aufdruck dreht sich, Spiegelung und Nabe bleiben stehen, wie bei einer echten Disc im Licht. */
@Composable
fun SpinningDisc(label: DiscLabel, look: DiscLook, diameter: Dp, spinning: Boolean, period: Int, modifier: Modifier = Modifier) {
    val angle = rememberSpin(spinning, period)
    val usesScan = look.print == DiscPrint.SCAN && label.discArt != null
    val isData = look.print == DiscPrint.DATA && !usesScan
    Drafted(diameter, DISC, DISC, modifier.clearAndSetSemantics { contentDescription = "Disc ${label.title}" }) {
        Canvas(Modifier.fillMaxSize()) {
            // Weicher Schatten auf dem Untergrund.
            val radius = size.minDimension / 2
            val center = Offset(size.width / 2, size.height / 2 + 7.dp.toPx())
            drawCircle(Brush.radialGradient(0.86f to Color.Black.copy(alpha = 0.5f), 1f to Color.Transparent, center = center, radius = radius * 1.08f), radius * 1.08f, center)
            // Klarer Kunststoff: Nabe und Außenrand. Darüber die spiegelnde Schicht, bei der Datenseite bis an den Rand.
            drawPath(ring(size, HOLE, 1f), Color(0xFFC7C7C7).copy(alpha = 0.32f))
            drawPath(ring(size, HUB, if (isData) PRINT else MIRROR), Brush.sweepGradient(silver))
        }
        Box(Modifier.fillMaxSize().graphicsLayer {
            rotationZ = angle()
            compositingStrategy = CompositingStrategy.Offscreen
        }) {
            if (usesScan) {
                ChainedImage(listOfNotNull(label.discArt), Modifier.fillMaxSize().clipRing(HUB, 1f), ImageSize.CARD, ContentScale.Fit)
            } else {
                Engraving(label, look)
                if (!isData) CoverPrint(label, look)
            }
        }
        // Licht: auf dem Spiegel ein Regenbogen, auf dem Aufdruck nur ein matter Glanz.
        Canvas(Modifier.fillMaxSize()) {
            rotate(20f) { drawPath(ring(size, HUB, if (isData) PRINT else MIRROR), Brush.sweepGradient(rainbow), alpha = if (isData) 0.5f else 0.35f) }
            drawPath(
                ring(size, HOLE, 1f),
                Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.28f), 0.35f to Color.Transparent, 0.7f to Color.Transparent, 0.85f to Color.White.copy(alpha = 0.1f), 1f to Color.Transparent,
                    start = Offset.Zero, end = Offset(size.width, size.height),
                ),
            )
            // Kanten: Loch, Stapelring, Ende des Spiegels und der Außenrand.
            val radius = size.minDimension / 2
            fun edge(color: Color, at: Float, width: Float) = drawCircle(color, radius * at, style = Stroke(width.dp.toPx()))
            edge(Color.White.copy(alpha = 0.55f), HOLE, 0.8f)
            edge(Color.White.copy(alpha = 0.28f), 0.2f, 2.2f)
            edge(Color.Black.copy(alpha = 0.18f), HUB, 0.6f)
            edge(Color.White.copy(alpha = 0.35f), 0.997f, 0.8f)
        }
    }
}

/** Eingeprägte Kennung im Spiegelring, wie bei jeder gepressten Disc. */
@Composable
private fun Engraving(label: DiscLabel, look: DiscLook) {
    val number = label.title.codePoints().toArray().sum() % 900 + 100
    CurvedText("${if (look.uhd) "BD-66" else "BD-50"} · IFPI L$number · ${label.title.uppercase().take(18)} · 1", 46.5f, 3.6f, true, hex(0x3C434D).copy(alpha = 0.7f))
}

/** Schrift entlang eines Kreises: oben liest man von außen, unten von innen. */
@Composable
private fun CurvedText(text: String, radius: Float, size: Float, top: Boolean, color: Color) {
    val face = androidx.compose.ui.text.font.createFontFamilyResolver(LocalContext.current).resolve(SignalFonts.mono, FontWeight(500)).value as? Typeface
    Canvas(Modifier.fillMaxSize()) {
        val unit = 1.dp.toPx()
        val r = radius * unit
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = face
            textSize = size * unit
            this.color = color.toArgb()
            textAlign = Paint.Align.CENTER
        }
        val center = Offset(this.size.width / 2, this.size.height / 2)
        val oval = android.graphics.RectF(center.x - r, center.y - r, center.x + r, center.y + r)
        val path = android.graphics.Path().apply { if (top) addArc(oval, 90f, 359.9f) else addArc(oval, 270f, -359.9f) }
        drawContext.canvas.nativeCanvas.drawTextOnPath(text, path, 0f, size * unit * 0.35f, paint)
    }
}

/**
 * Ganzflächiger Druck wie auf einer Kauf-Disc: Szenenbild, oben das Logo, unten Format, Freigabe und Studio,
 * am Rand der Rechtehinweis. Alles liegt im Druckbereich zwischen Spiegelring und Rand.
 */
@Composable
private fun BoxScope.CoverPrint(label: DiscLabel, look: DiscLook) {
    Box(Modifier.fillMaxSize().clipRing(MIRROR, PRINT).background(hex(0x0E0C0A))) {
        ChainedImage(listOfNotNull(label.backdrop ?: label.poster), Modifier.fillMaxSize(), ImageSize.CARD, alignment = if (label.backdrop == null) Alignment.TopCenter else Alignment.Center)
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.45f), 0.36f to Color.Transparent, 0.6f to Color.Transparent, 0.86f to Color.Black.copy(alpha = 0.7f), 1f to Color.Black.copy(alpha = 0.8f),
                ),
            ).drawBehind {
                // Weicher dunkler Grund unter dem Logo, damit auch dünne Schriftzüge auf unruhigen Bildern stehen.
                val center = Offset(150.dp.toPx(), 62.dp.toPx())
                drawOval(
                    Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent), center, 120.dp.toPx()),
                    Offset(center.x - 120.dp.toPx(), center.y - 50.dp.toPx()), Size(240.dp.toPx(), 100.dp.toPx()),
                )
            },
        )
    }
    val titleTop = if (label.season == null) 40 else 34
    Box(Modifier.align(Alignment.TopCenter).offset(y = titleTop.dp)) { DiscTitle(label, 170, 48, 18) }
    label.season?.let { Text("STAFFEL $it", sans(6.5, 500, 2.4), Modifier.align(Alignment.TopCenter).offset(y = 84.dp), maxLines = 1) }
    Row(Modifier.align(Alignment.TopCenter).offset(y = 212.dp).height(16.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
        if (look.uhd) {
            Text("4K", sans(10.0), maxLines = 1)
            Column {
                Text("ULTRA", sans(4.2, tracking = 0.6).copy(lineHeight = 1.1.em), maxLines = 1)
                Text("HD", sans(4.2, tracking = 0.6).copy(lineHeight = 1.1.em), maxLines = 1)
            }
        } else {
            Text("BLU-RAY", sans(6.4, tracking = 0.4), maxLines = 1)
            Text("DISC", sans(6.4, 500, 0.4), maxLines = 1)
        }
    }
    Row(Modifier.align(Alignment.TopCenter).offset(y = 234.dp).size(150.dp, 20.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Box { label.rating?.let { RatingBadge(it, 15.0) } }
        label.studio?.let {
            Text(it.uppercase(), condensed(7.0, 600, 1.0, Color.White.copy(alpha = 0.92f)).copy(lineHeight = 1.1.em), Modifier.width(60.dp), maxLines = 2, align = TextAlign.End)
        }
    }
    val rights = listOfNotNull("©", label.year, label.studio?.uppercase()).joinToString(" ")
    CurvedText("$rights · ALLE RECHTE VORBEHALTEN", 137f, 3.8f, false, Color.White.copy(alpha = 0.7f))
}

/** Hülle mit Disc dahinter, die nach dem Erscheinen herausgleitet. `reach`: wie weit sie herausschaut, als Anteil ihres Durchmessers. */
@Composable
fun CaseWithDisc(
    label: DiscLabel, look: DiscLook, caseWidth: Dp, spinning: Boolean, period: Int, modifier: Modifier = Modifier, toLeft: Boolean = false, reach: Float = 0.72f,
) {
    val diameter = caseWidth * DISC_TO_CASE
    val shift = diameter * reach
    val out = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(300)
        out.animateTo(1f, Signal.Motion.spring(0.8, 0.12))
    }
    val room = shift - (caseWidth - diameter) / 2
    Box(modifier.width(caseWidth + room).requiredHeight(caseWidth * CASE_HEIGHT / CASE_WIDTH), if (toLeft) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(Modifier.width(caseWidth), Alignment.Center) {
            SpinningDisc(label, look, diameter, spinning, period, Modifier.graphicsLayer { translationX = shift.toPx() * out.value * if (toLeft) -1 else 1 })
        }
        BluRayCase(label, look, caseWidth)
    }
}
