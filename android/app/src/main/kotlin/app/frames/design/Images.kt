package app.frames.design

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.frames.core.LogoMeasurement
import app.frames.core.LogoTreatment
import app.frames.core.LogoStyle
import app.frames.core.PlaybackSettings
import coil3.SingletonImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.allowRgb565
import coil3.request.transformations
import coil3.size.Dimension
import coil3.toBitmap
import coil3.transform.Transformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Breite, in der ein Bild geladen wird. Kleine Fire-TV-Sticks haben 1 GB Speicher, deshalb nie größer als nötig. */
enum class ImageSize(val pixels: Int) { BLUR(48), THUMB(440), POSTER(480), CARD(880), BACKDROP(if (Signal.isTv) 1920 else 1440) }

/**
 * Wie lange eine Adresse laden darf, bevor die nächste drankommt. Ein Heimserver, der von unterwegs nicht
 * erreichbar ist, antwortet oft gar nicht statt mit einem Fehler; ohne Frist bliebe die Fläche dann leer.
 */
private const val PATIENCE = 6000L

private fun request(context: android.content.Context, url: String, size: ImageSize) = ImageRequest.Builder(context).data(url)
    .size(Dimension(size.pixels), Dimension.Undefined)
    .allowRgb565(Signal.isTv)
    .apply { if (size == ImageSize.BLUR) allowHardware(false).transformations(SoftBlur) }
    .build()

/** Holt Bilder schon in den Speicher, bevor ihre Seite aufgeht. */
fun warmImages(context: android.content.Context, urls: List<String>, size: ImageSize) {
    urls.firstOrNull()?.let { SingletonImageLoader.get(context).enqueue(request(context, it, size)) }
}

/**
 * Lädt die erste Adresse der Liste, die ein Bild liefert. Liegt das Bild schon im Speicher, steht es sofort da,
 * sonst setzt es sich beim Erscheinen: aufblenden und dabei ein Stück zur Ruhe kommen.
 */
@Composable
fun ChainedImage(
    urls: List<String>, modifier: Modifier = Modifier, size: ImageSize = ImageSize.POSTER, contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center, develops: Boolean = true, placeholder: @Composable () -> Unit = {},
) {
    if (urls.isEmpty()) {
        Box(modifier, Alignment.Center) { placeholder() }
        return
    }
    val context = LocalContext.current
    var index by remember(urls) { mutableIntStateOf(0) }
    val url = urls[index.coerceIn(urls.indices)]
    val painter = rememberAsyncImagePainter(remember(url, size) { request(context, url, size) }, contentScale = contentScale)
    val state by painter.state.collectAsStateCompat()
    val loaded = state is AsyncImagePainter.State.Success
    val fromMemory = (state as? AsyncImagePainter.State.Success)?.result?.dataSource == coil3.decode.DataSource.MEMORY_CACHE
    val shown by animateFloatAsState(if (loaded) 1f else 0f, Signal.Motion.spring(0.55, 0.0), label = "bild")
    val alpha = if (fromMemory) 1f else shown
    LaunchedEffect(url, state is AsyncImagePainter.State.Error) {
        if (state is AsyncImagePainter.State.Error) {
            if (index < urls.lastIndex) index += 1
        } else {
            delay(PATIENCE)
            if (painter.state.value !is AsyncImagePainter.State.Success && index < urls.lastIndex) index += 1
        }
    }
    Box(modifier, Alignment.Center) {
        if (!loaded || alpha < 1f) placeholder()
        Image(
            painter, null,
            Modifier.fillMaxSize().graphicsLayer {
                this.alpha = alpha.coerceIn(0f, 1f)
                val zoom = if (develops) 1.04f - 0.04f * alpha else 1f
                scaleX = zoom
                scaleY = zoom
            },
            alignment, contentScale,
        )
    }
}

@Composable
private fun <T> kotlinx.coroutines.flow.StateFlow<T>.collectAsStateCompat() = androidx.compose.runtime.produceState(value, this) {
    this@collectAsStateCompat.collect { this.value = it }
}

/** Weiche Kopie eines Bilds für den Grund. In kleiner Fassung gerechnet, damit sie auch ältere Geräte nichts kostet. */
private object SoftBlur : Transformation() {
    override val cacheKey = "frames.softblur"
    override suspend fun transform(input: Bitmap, size: coil3.size.Size): Bitmap = boxBlur(input.copy(Bitmap.Config.ARGB_8888, true), 3, 3)
}

/** Dreifacher Kastenfilter, kommt einem Gauß sehr nah. */
internal fun boxBlur(bitmap: Bitmap, radius: Int, passes: Int): Bitmap {
    val w = bitmap.width
    val h = bitmap.height
    var source = IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) }
    var target = IntArray(w * h)
    fun pass(length: Int, lines: Int, step: Int, lineStep: Int) {
        for (line in 0 until lines) {
            val start = line * lineStep
            for (i in 0 until length) {
                var a = 0; var r = 0; var g = 0; var b = 0
                for (k in -radius..radius) {
                    val p = source[start + (i + k).coerceIn(0, length - 1) * step]
                    a += p ushr 24; r += p shr 16 and 255; g += p shr 8 and 255; b += p and 255
                }
                val n = 2 * radius + 1
                target[start + i * step] = (a / n shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
            }
        }
        val swap = source; source = target; target = swap
    }
    repeat(passes) {
        pass(w, h, 1, w)
        pass(h, w, w, 1)
    }
    bitmap.setPixels(source, 0, w, 0, 0, w, h)
    return bitmap
}

// MARK: Titel-Logos

/** Ein Logo ohne durchsichtigen Rand, dazu sein weicher Schatten und seine mittlere Helligkeit. */
class PreparedLogo(val image: ImageBitmap, val shadow: ImageBitmap, val shadowPadding: Float, val luminance: Double)

/** Misst, wie hell ein Logo ist und wie hell und unruhig der Grund dahinter. Jedes Bild nur einmal. */
object LogoAnalyzer {
    private val logos = LruCache<String, PreparedLogo>(if (Signal.isTv) 40 else 60)
    private val grounds = LruCache<String, Pair<Double, Double>>(120)

    fun ready(url: String): PreparedLogo? = logos.get(url)

    private suspend fun bitmap(context: android.content.Context, url: String, width: Int): Bitmap? {
        val request = ImageRequest.Builder(context).data(url).size(Dimension(width), Dimension.Undefined).allowHardware(false).build()
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
        return result.image.toBitmap().let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }
    }

    suspend fun logo(context: android.content.Context, url: String): PreparedLogo? {
        ready(url)?.let { return it }
        val full = bitmap(context, url, 640) ?: return null
        return withContext(Dispatchers.Default) { prepare(full) }?.also { logos.put(url, it) }
    }

    /**
     * Viele Logos haben links, rechts oder unten leere Fläche, dann sitzt der Schriftzug sichtbar neben der Mitte.
     * Zugeschnitten steht er dort, wo er hingehört.
     */
    private fun prepare(full: Bitmap): PreparedLogo? {
        val w = full.width
        val h = full.height
        val pixels = IntArray(w * h).also { full.getPixels(it, 0, w, 0, 0, w, h) }
        var left = w; var top = h; var right = -1; var bottom = -1
        var sum = 0.0; var weight = 0.0
        for (y in 0 until h) for (x in 0 until w) {
            val p = pixels[y * w + x]
            val alpha = p ushr 24
            if (alpha <= 12) continue
            if (x < left) left = x
            if (x > right) right = x
            if (y < top) top = y
            if (y > bottom) bottom = y
            if (alpha > 51 && (x + y) % 3 == 0) {
                sum += LogoMeasurement.luminance((p shr 16 and 255) / 255.0, (p shr 8 and 255) / 255.0, (p and 255) / 255.0) * alpha
                weight += alpha
            }
        }
        if (right < left || weight == 0.0) return null
        val cut = Bitmap.createBitmap(full, left, top, right - left + 1, bottom - top + 1)
        // Schatten: Umriss klein rechnen, weichzeichnen, später groß ziehen. `pad` lässt ihm Platz zum Auslaufen.
        val small = 72f / maxOf(cut.width, cut.height)
        val pad = 12
        val sw = maxOf(1, (cut.width * small).roundToInt())
        val sh = maxOf(1, (cut.height * small).roundToInt())
        val shadow = Bitmap.createBitmap(sw + 2 * pad, sh + 2 * pad, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(shadow).drawBitmap(
            Bitmap.createScaledBitmap(cut, sw, sh, true), pad.toFloat(), pad.toFloat(),
            android.graphics.Paint().apply { colorFilter = android.graphics.PorterDuffColorFilter(-1, android.graphics.PorterDuff.Mode.SRC_IN) },
        )
        boxBlur(shadow, 2, 3)
        return PreparedLogo(cut.asImageBitmap(), shadow.asImageBitmap(), pad / small / cut.width, sum / weight)
    }

    /** Helligkeit und Unruhe im Bereich hinter dem Logo. `region` in Anteilen des Bilds. */
    suspend fun measure(context: android.content.Context, logoLuminance: Double, backdrop: String?, region: Rect): LogoMeasurement {
        // Ohne Hintergrundbild steht das Logo auf dem dunklen Grund der Seite.
        val dark = LogoMeasurement(logoLuminance, 0.01, 0.0)
        if (backdrop == null) return dark
        val key = "$backdrop|$region"
        val stats = grounds.get(key) ?: bitmap(context, backdrop, 160)?.let { bitmap ->
            withContext(Dispatchers.Default) { stats(bitmap, region) }
        }?.also { grounds.put(key, it) } ?: return dark
        return LogoMeasurement(logoLuminance, stats.first, stats.second)
    }

    private fun stats(bitmap: Bitmap, region: Rect): Pair<Double, Double>? {
        val x0 = (region.left * bitmap.width).toInt().coerceIn(0, bitmap.width)
        val x1 = (region.right * bitmap.width).toInt().coerceIn(0, bitmap.width)
        val y0 = (region.top * bitmap.height).toInt().coerceIn(0, bitmap.height)
        val y1 = (region.bottom * bitmap.height).toInt().coerceIn(0, bitmap.height)
        if (x1 <= x0 || y1 <= y0) return null
        val pixels = IntArray((x1 - x0) * (y1 - y0)).also { bitmap.getPixels(it, 0, x1 - x0, x0, y0, x1 - x0, y1 - y0) }
        var sumY = 0.0; var sumL = 0.0; var sumL2 = 0.0
        for (p in pixels) {
            val y = LogoMeasurement.luminance((p shr 16 and 255) / 255.0, (p shr 8 and 255) / 255.0, (p and 255) / 255.0)
            val l = LogoMeasurement.lightness(y)
            sumY += y; sumL += l; sumL2 += l * l
        }
        val mean = sumL / pixels.size
        return sumY / pixels.size to sqrt(maxOf(0.0, sumL2 / pixels.size - mean * mean))
    }
}

/** Bereich in Anteilen eines Bilds. */
fun region(x: Double, y: Double, width: Double, height: Double) = Rect(x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + height).toFloat())

/**
 * Logo eines Titels statt des Namens in Schrift. Gibt es keins, steht der Name in der Titelschrift.
 * Während das Logo lädt, bleibt die Fläche leer, damit nichts springt.
 */
@Composable
fun TitleLogo(
    title: String, urls: List<String>, settings: PlaybackSettings, maxWidth: Dp, maxHeight: Dp, modifier: Modifier = Modifier,
    centered: Boolean = false, fontSize: Int = 96, backdrop: String? = null, region: Rect = region(0.2, 0.3, 0.5, 0.25),
) {
    val context = LocalContext.current
    var logo by remember(urls) { mutableStateOf(urls.firstNotNullOfOrNull(LogoAnalyzer::ready)) }
    var gaveUp by remember(urls) { mutableStateOf(urls.isEmpty()) }
    LaunchedEffect(urls) {
        if (logo != null) return@LaunchedEffect
        for (url in urls) {
            logo = kotlinx.coroutines.withTimeoutOrNull(PATIENCE) { LogoAnalyzer.logo(context, url) }
            if (logo != null) return@LaunchedEffect
        }
        gaveUp = true
    }
    var measured by remember { mutableStateOf<LogoTreatment?>(null) }
    LaunchedEffect(logo, gaveUp, backdrop, settings.logoStyle, settings.logoStrength, settings.logoTintDark) {
        if (settings.logoStyle != LogoStyle.AUTOMATIC) return@LaunchedEffect
        // Der Titel in Schrift zählt als helles Logo.
        val luminance = logo?.luminance ?: if (gaveUp) 0.82 else return@LaunchedEffect
        measured = LogoAnalyzer.measure(context, luminance, backdrop, region).automatic(settings.logoStrength, settings.logoTintDark)
    }
    val treatment = if (settings.logoStyle == LogoStyle.AUTOMATIC) measured ?: LogoTreatment()
    else LogoTreatment.preset(settings.logoStyle, settings.logoStrength)
    val shown by animateFloatAsState(if (logo != null || gaveUp) 1f else 0f, Signal.Motion.appear(), label = "logo")

    Box(
        modifier.widthIn(max = maxWidth).height(maxHeight).clearAndSetSemantics { contentDescription = title }.graphicsLayer {
            alpha = shown.coerceIn(0f, 1f)
            val zoom = 0.94f + 0.06f * shown
            scaleX = zoom
            scaleY = zoom
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (centered) 0.5f else 0f, 1f)
        },
        if (centered) Alignment.BottomCenter else Alignment.BottomStart,
    ) {
        val ready = logo
        if (ready != null) {
            Box(Modifier.fillMaxSize().drawBehind { drawLogo(ready, treatment, if (centered) 0f else -1f) })
        } else if (gaveUp) {
            val aid = if (treatment.darkAid) Color.Black else Color.White
            FittingText(
                title,
                signal(fontSize, 700, tracking = -0.045).copy(
                    textAlign = if (centered) TextAlign.Center else TextAlign.Start,
                    shadow = Shadow(aid.copy(alpha = treatment.shadow.toFloat()), Offset(0f, 4f), 18f),
                ),
                maxLines = 2, minimum = 0.4f,
            )
        }
    }
}

/** Zeichnet das Logo mit seiner Lesehilfe: Schleier oder Platte dahinter, Schatten, Kontur, dann das Logo selbst. */
private fun DrawScope.drawLogo(logo: PreparedLogo, treatment: LogoTreatment, bias: Float) {
    val image = logo.image
    val fit = minOf(size.width / image.width, size.height / image.height)
    val width = image.width * fit
    val height = image.height * fit
    val left = (BiasAlignment.Horizontal(bias).align(width.roundToInt(), size.width.roundToInt(), layoutDirection)).toFloat()
    val top = size.height - height
    val aid = if (treatment.darkAid) Color.Black else Color.White
    val center = Offset(left + width / 2, top + height / 2)

    fun ellipse(brush: List<Pair<Float, Color>>, radiusX: Float, radiusY: Float) = scale(1f, radiusY / radiusX, center) {
        drawCircle(Brush.radialGradient(*brush.toTypedArray(), center = center, radius = radiusX), radiusX, center)
    }
    if (treatment.scrim > 0) {
        val a = treatment.scrim.toFloat()
        ellipse(listOf(0f to aid.copy(alpha = a), 0.55f to aid.copy(alpha = a * 0.55f), 1f to aid.copy(alpha = 0f)), width * 0.725f, height * 1.1f)
    }
    if (treatment.plate > 0) {
        val a = (0.25f + treatment.plate.toFloat()).coerceAtMost(0.95f)
        ellipse(
            listOf(0f to Color.Black.copy(alpha = a), 0.42f to Color.Black.copy(alpha = a), 0.7f to Color.Black.copy(alpha = a * 0.55f), 1f to Color.Transparent),
            width * 0.5f + 60.dp.toPx(), height * 0.5f + 36.dp.toPx(),
        )
    }
    if (treatment.shadow > 0) {
        val pad = logo.shadowPadding * width
        drawImage(
            logo.shadow, dstOffset = IntOffset((left - pad).roundToInt(), (top - pad + if (treatment.darkAid) 4.dp.toPx() else 0f).roundToInt()),
            dstSize = IntSize((width + 2 * pad).roundToInt(), (height + 2 * pad).roundToInt()),
            alpha = treatment.shadow.toFloat(), colorFilter = ColorFilter.tint(aid, BlendMode.SrcIn),
        )
    }
    fun draw(dx: Float, dy: Float, alpha: Float, filter: ColorFilter?) = translate(dx, dy) {
        drawImage(
            image, dstOffset = IntOffset(left.roundToInt(), top.roundToInt()), dstSize = IntSize(width.roundToInt(), height.roundToInt()),
            alpha = alpha, colorFilter = filter,
        )
    }
    if (treatment.outline > 0) {
        val step = 0.75.dp.toPx()
        val filter = ColorFilter.tint(aid, BlendMode.SrcIn)
        for (dx in -1..1) for (dy in -1..1) if (dx != 0 || dy != 0) draw(dx * step, dy * step, treatment.outline.toFloat() * 0.5f, filter)
    }
    draw(0f, 0f, 1f, if (treatment.tint) ColorFilter.tint(Color(0xFFF2F2F2), BlendMode.SrcIn) else null)
}
