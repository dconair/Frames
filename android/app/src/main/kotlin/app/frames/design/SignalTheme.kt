package app.frames.design

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.frames.BuildConfig
import app.frames.R
import kotlin.math.PI
import kotlin.math.roundToInt

/** Farben eines Schemas. `glow`: Deckkraft des Lichtscheins um fokussierte Elemente, bezogen auf Limette mit 0,35. */
class SignalColors(
    background: Long, panelTop: Long, panelBottom: Long, panelActive: Long, sidebarTop: Long, sidebarBottom: Long, line: Long, border: Long,
    text: Long, textSoft: Long, textMuted: Long, accent: Long, accentTop: Long, accentBottom: Long, onAccent: Long, picture: Long, sound: Long,
    val glow: Float, danger: Long = 0xFF7A66,
) {
    val background = hex(background)
    val panelTop = hex(panelTop)
    val panelBottom = hex(panelBottom)
    val panelActive = hex(panelActive)
    val sidebarTop = hex(sidebarTop)
    val sidebarBottom = hex(sidebarBottom)
    val line = hex(line)
    val border = hex(border)
    val text = hex(text)
    val textSoft = hex(textSoft)
    val textMuted = hex(textMuted)
    val accent = hex(accent)
    val accentTop = hex(accentTop)
    val accentBottom = hex(accentBottom)
    val onAccent = hex(onAccent)
    val picture = hex(picture)
    val sound = hex(sound)
    val danger = hex(danger)
}

fun hex(value: Long): Color = Color(0xFF000000 or value)

/**
 * Ein Farbschema für die ganze App. Jedes Schema bringt Flächen, Text, Signalfarbe mit Verlauf,
 * die Stärke des Leuchtens und die beiden Farbcodes für Bild und Ton mit. Limette ist der Standard.
 */
enum class SignalColorTheme(val raw: String, val label: String, val detail: String, val colors: SignalColors) {
    LIMETTE(
        "limette", "LIMETTE", "STANDARD",
        SignalColors(
            0x0E1012, 0x20252B, 0x121518, 0x1C2025, 0x191C20, 0x0F1113, 0x2A2F36, 0x4A515B,
            0xE8EAED, 0xC4CAD2, 0xAAB2BC, 0xC6F24E, 0xDCFF73, 0xA9D62F, 0x0E1012, 0xA895FF, 0x5FE0E6, 0.35f,
        ),
    ),
    BERNSTEIN(
        "bernstein", "BERNSTEIN", "WARM",
        SignalColors(
            0x12100C, 0x2A251D, 0x17140F, 0x25211A, 0x1E1A14, 0x110F0B, 0x332D23, 0x5A5142,
            0xF0EBE1, 0xD2CABB, 0xB3AA99, 0xFFB23E, 0xFFC869, 0xE8951C, 0x16110A, 0xFF8A6B, 0x7FD4C1, 0.35f,
        ),
    ),
    SIGNALROT(
        "signalrot", "SIGNALROT", "KRÄFTIG",
        SignalColors(
            0x0F0F10, 0x232325, 0x141415, 0x1F1F21, 0x1A1A1C, 0x0E0E0F, 0x2D2D30, 0x525257,
            0xEDEDED, 0xC9C9CC, 0xA9A9AE, 0xFF5A36, 0xFF7A58, 0xE8401C, 0x140604, 0xF5C84B, 0x7CC4FF, 0.4f,
        ),
    ),
    KOBALT(
        "kobalt", "KOBALT", "KÜHL",
        SignalColors(
            0x0A0E15, 0x1B2534, 0x0F151F, 0x18212E, 0x141B27, 0x0A0E15, 0x243043, 0x42546F,
            0xE6ECF5, 0xBFCBDB, 0x9FADC2, 0x5B9DFF, 0x82B6FF, 0x3D7FE8, 0x04101F, 0xC3A6FF, 0x6FE8C8, 0.45f,
        ),
    ),
    PHOSPHOR(
        "phosphor", "PHOSPHOR", "TERMINAL",
        SignalColors(
            0x090E0B, 0x19241D, 0x0D1410, 0x17211B, 0x131B16, 0x090E0B, 0x223128, 0x3F5548,
            0xE3EDE6, 0xBDCDC3, 0x9CAFA3, 0x4DF29A, 0x7CFFB8, 0x2BD47C, 0x03140B, 0xE5F06A, 0x6CCBFF, 0.35f,
        ),
    ),
    NEON(
        "neon", "NEON", "LEUCHTEND",
        SignalColors(
            0x0F0B14, 0x251C30, 0x15101C, 0x21192B, 0x1B1524, 0x0E0A13, 0x30263D, 0x554769,
            0xEEE8F5, 0xCDC3DA, 0xADA2BD, 0xFF58D0, 0xFF85DE, 0xE836B5, 0x1A0414, 0x9B8CFF, 0x57E6CB, 0.45f,
        ),
    ),
    GRAPHIT(
        "graphit", "GRAPHIT", "OHNE FARBE",
        SignalColors(
            0x0D0D0E, 0x232426, 0x141415, 0x1F2022, 0x1A1A1C, 0x0D0D0E, 0x2C2D30, 0x505257,
            0xECECEC, 0xC8C9CC, 0xA6A8AD, 0xF2F2F0, 0xFFFFFF, 0xD6D6D2, 0x0D0D0E, 0xC9BFEA, 0xB5DDE0, 0.2f,
        ),
    ),

    /** Echtes Schwarz für OLED: Flächen heben sich nur über Linien ab, nicht über Grau. */
    OLED(
        "oled", "OLED", "TIEFSCHWARZ",
        SignalColors(
            0x000000, 0x15161A, 0x08080A, 0x131418, 0x050506, 0x000000, 0x22242A, 0x3E424B,
            0xF2F3F5, 0xC9CDD4, 0x9AA0AA, 0x8FE3FF, 0xB4EEFF, 0x5CCCF2, 0x00131A, 0xB39CFF, 0x7DF0C4, 0.4f,
        ),
    ),
    MITTERNACHT(
        "mitternacht", "MITTERNACHT", "INDIGO",
        SignalColors(
            0x0B0C1A, 0x1D1F38, 0x101123, 0x1A1C33, 0x14152B, 0x0A0B18, 0x262946, 0x464A78,
            0xE9EAF7, 0xC4C6E2, 0xA1A4C6, 0x9A8CFF, 0xB6ABFF, 0x7D6CF2, 0x0C0824, 0xFF9BD2, 0x6FE3E8, 0.45f,
        ),
    ),
    PETROL(
        "petrol", "PETROL", "TIEFSEE",
        SignalColors(
            0x071214, 0x15292C, 0x0B1A1C, 0x132528, 0x0F2022, 0x061012, 0x1C3336, 0x3A5B5F,
            0xE1F0EF, 0xBAD3D1, 0x97B4B1, 0x2EE6CF, 0x6CF5E2, 0x14C4AE, 0x021412, 0xF2C66D, 0x8FB8FF, 0.4f,
        ),
    ),
    KUPFER(
        "kupfer", "KUPFER", "GEDÄMPFT",
        SignalColors(
            0x120D0B, 0x2A1E19, 0x18110E, 0x261B17, 0x1E1512, 0x100B09, 0x35271F, 0x5E4639,
            0xF2E8E2, 0xD6C5BB, 0xB6A296, 0xE8875A, 0xF4A47D, 0xCC6A3D, 0x1A0B04, 0xD9A6FF, 0x77D4C4, 0.35f,
        ),
    ),
    AURORA(
        "aurora", "AURORA", "VIOLETT",
        SignalColors(
            0x0D0A14, 0x221B33, 0x140F1E, 0x1F182E, 0x181225, 0x0B0811, 0x2C2440, 0x4F4370,
            0xEFEAF7, 0xCEC5E0, 0xADA2C4, 0x7CF5B4, 0xA6FFCF, 0x52DE94, 0x04170C, 0xC59CFF, 0x6FC8FF, 0.45f,
        ),
    ),
    KARMIN(
        "karmin", "KARMIN", "KINO",
        SignalColors(
            0x100A0C, 0x28181D, 0x170E11, 0x24151A, 0x1C1014, 0x0E0809, 0x33212A, 0x5A3C47,
            0xF4E9EC, 0xD8C3C9, 0xB79EA6, 0xFF3D6E, 0xFF6E92, 0xE01F52, 0x1A0309, 0xFFC46B, 0x7AD8FF, 0.45f,
        ),
    ),
    PAPIER(
        "papier", "PAPIER", "HELL",
        SignalColors(
            0xECEAE4, 0xF8F7F3, 0xE9E6DF, 0xFFFFFF, 0xE4E1DA, 0xDAD7CF, 0xCFCBC2, 0xA39E93,
            0x17181A, 0x3A3C40, 0x5C5F65, 0xE0471C, 0xEE5C30, 0xCC3A12, 0xFFFFFF, 0x5A45D0, 0x0B7F86, 0.25f, 0xC2321A,
        ),
    );

    /** Helle Schemata stellen auch Status- und Navigationsleiste auf hell. */
    val isLight: Boolean get() = this == PAPIER

    /** Der Player bleibt immer dunkel: Video wirkt nur auf Schwarz. Helle Schemata behalten dort ihre Signalfarbe. */
    val stageColors: SignalColors get() = if (isLight) paperOnStage else colors
}

private val paperOnStage = SignalColors(
    0x0D0D0E, 0x232426, 0x141415, 0x1F2022, 0x1A1A1C, 0x0D0D0E, 0x2C2D30, 0x505257,
    0xECECEC, 0xC8C9CC, 0xA6A8AD, 0xFF5A30, 0xFF7A52, 0xCC3A12, 0xFFFFFF, 0xA895FF, 0x5FE0E6, 0.35f,
)

/** Ein Schriftpaar: Space Grotesk mit JetBrains Mono oder Chakra Petch mit Azeret Mono. */
enum class SignalTypeface(val raw: String, val label: String) { STANDARD("standard", "STANDARD"), KONSOLE("konsole", "KONSOLE") }

/** Form der Tasten: kantig mit Rahmen oder runde Enden mit matter Fläche. */
enum class SignalButtonLook(val raw: String, val label: String) { KANTIG("kantig", "KANTIG"), KAPSEL("kapsel", "KAPSEL") }

/** Kacheln auf Home: hohe Poster oder breite Szenenbilder mit Logo und großer Bühne. */
enum class SignalHomeLayout(val raw: String, val label: String) { POSTER("poster", "POSTER"), LANDSCAPE("landscape", "BREIT") }

/** Das gewählte Erscheinungsbild. Was Farben oder Schriften aus [Signal] liest, zeichnet sich bei einer Änderung neu. */
object SignalAppearance {
    private var store: SharedPreferences? = null

    var theme by mutableStateOf(SignalColorTheme.LIMETTE)
        private set
    var typeface by mutableStateOf(SignalTypeface.STANDARD)
        private set
    var buttonLook by mutableStateOf(SignalButtonLook.KANTIG)
        private set
    var homeLayout by mutableStateOf(SignalHomeLayout.POSTER)
        private set

    /** Wahr, solange der Player zu sehen ist. Dann gelten die dunklen Bühnenfarben des Schemas. */
    var isOnStage by mutableStateOf(false)

    val colors: SignalColors get() = if (isOnStage) theme.stageColors else theme.colors
    val isLight: Boolean get() = theme.isLight && !isOnStage

    fun load(context: Context) {
        val prefs = context.getSharedPreferences("frames.appearance", Context.MODE_PRIVATE)
        store = prefs
        theme = SignalColorTheme.entries.firstOrNull { it.raw == prefs.getString("theme", null) } ?: SignalColorTheme.LIMETTE
        typeface = SignalTypeface.entries.firstOrNull { it.raw == prefs.getString("typeface", null) } ?: SignalTypeface.STANDARD
        buttonLook = SignalButtonLook.entries.firstOrNull { it.raw == prefs.getString("buttonLook", null) } ?: SignalButtonLook.KANTIG
        homeLayout = SignalHomeLayout.entries.firstOrNull { it.raw == prefs.getString("homeLayout", null) } ?: SignalHomeLayout.POSTER
    }

    private fun save(key: String, value: String) {
        store?.edit()?.putString(key, value)?.apply()
    }

    fun choose(value: SignalColorTheme) { theme = value; save("theme", value.raw) }
    fun choose(value: SignalTypeface) { typeface = value; save("typeface", value.raw) }
    fun choose(value: SignalButtonLook) { buttonLook = value; save("buttonLook", value.raw) }
    fun choose(value: SignalHomeLayout) { homeLayout = value; save("homeLayout", value.raw) }
}

/** Das Signal-Design: dunkle Flächen, eine Signalfarbe, Mono für Metadaten, weiche Bewegung. */
object Signal {
    val isTv: Boolean = BuildConfig.IS_TV

    /**
     * Die Entwürfe sind für einen Fernseher mit 1920 Punkten Breite bemaßt. Android rechnet dort mit 960 dp, also halb.
     * Auf Handy und Tablet gilt der Maßstab der iPhone-Fassung.
     */
    val scale: Float = if (isTv) 0.5f else 0.56f

    /** Rechnet ein Maß aus dem Entwurf auf das Gerät um. */
    fun pt(design: Number): Dp = (design.toFloat() * scale).let { if (isTv) it.dp else it.roundToInt().dp }

    /** Wie [pt], auf Handy und Tablet mit Untergrenze für Fingertipps. Am Fernseher zählt nur der Entwurf. */
    fun atLeast(minimum: Int, design: Number): Dp = if (isTv) pt(design) else maxOf(minimum.dp, pt(design))

    fun text(design: Number): TextUnit = if (isTv) (design.toFloat() * scale).sp else maxOf(11, (design.toFloat() * scale).roundToInt()).sp

    object Palette {
        private val c get() = SignalAppearance.colors
        val background get() = c.background
        val panelActive get() = c.panelActive
        val line get() = c.line
        val border get() = c.border
        val text get() = c.text
        val textSoft get() = c.textSoft
        val textMuted get() = c.textMuted

        /** Signalfarbe des Schemas und Farbcode für die Auflösung. */
        val accent get() = c.accent

        /** Farbcode für Bildangaben wie Dolby Vision. */
        val picture get() = c.picture

        /** Farbcode für Tonangaben wie Atmos. */
        val sound get() = c.sound
        val onAccent get() = c.onAccent
        val danger get() = c.danger

        /** Faktor für Lichtscheine: 1 bei Limette, weniger bei Graphit, mehr bei Kobalt und Neon. */
        val glow get() = c.glow / 0.35f
        val panel get() = Brush.verticalGradient(listOf(c.panelTop, c.panelBottom))
        val sidebar get() = Brush.verticalGradient(listOf(c.sidebarTop, c.sidebarBottom))
        val accentFill get() = Brush.verticalGradient(listOf(c.accentTop, c.accentBottom))
    }

    /**
     * Bewegung. Alles federt statt auf festen Kurven zu laufen: Federn nehmen die Geschwindigkeit
     * einer laufenden Bewegung mit, wenn mitten drin ein neues Ziel kommt.
     */
    object Motion {
        /** Feder wie auf den Apple-Geräten: Dauer in Sekunden und Nachschwingen von 0 bis 1. */
        fun <T> spring(duration: Double, bounce: Double): SpringSpec<T> {
            val omega = 2 * PI / duration
            return SpringSpec(dampingRatio = (1 - bounce).toFloat(), stiffness = (omega * omega).toFloat())
        }

        fun <T> focus(): SpringSpec<T> = spring(0.36, 0.24)
        fun <T> sheet(): SpringSpec<T> = spring(0.5, 0.06)
        fun <T> press(): SpringSpec<T> = spring(0.24, 0.32)
        fun <T> select(): SpringSpec<T> = spring(0.42, 0.2)
        fun <T> appear(): SpringSpec<T> = spring(0.6, 0.0)
        fun <T> hero(): SpringSpec<T> = spring(0.72, 0.14)

        /** Die Kachel wächst zur Detailseite, und der etwas schnellere Rückweg. */
        fun <T> flight(): SpringSpec<T> = spring(0.66, 0.06)
        fun <T> flightBack(): SpringSpec<T> = spring(0.56, 0.1)
        fun <T> fade(): AnimationSpec<T> = tween(220)
        fun <T> linear(millis: Int): TweenSpec<T> = tween(millis, easing = androidx.compose.animation.core.LinearEasing)
        const val FOCUS_SCALE = 1.06f
        const val PRESS_SCALE = 0.96f
    }

    /** Maße der Bedienelemente, damit Tasten, Segmente und Chips überall gleich hoch und gleich rund sind. */
    object Control {
        val height get() = atLeast(44, 60)
        val compactHeight get() = atLeast(36, 48)
        val paddingH get() = pt(26)
        val compactPaddingH get() = pt(16)
        val fieldHeight get() = atLeast(48, 72)
        val spacing get() = atLeast(8, 12)
    }

    /** Abstand der Seiteninhalte zum Rand. Am Fernseher zählt der Rand mit, den manche Geräte abschneiden. */
    object Page {
        val horizontal get() = atLeast(16, 40)
        val top get() = pt(56)
        val bottom get() = pt(80)
    }
}

private fun weight(value: Int) = FontWeight(value)

private val spaceGrotesk = FontFamily(
    Font(R.font.space_grotesk_400, weight(400)), Font(R.font.space_grotesk_500, weight(500)),
    Font(R.font.space_grotesk_600, weight(600)), Font(R.font.space_grotesk_700, weight(700)),
)
private val jetBrainsMono = FontFamily(
    Font(R.font.jetbrains_mono_400, weight(400)), Font(R.font.jetbrains_mono_500, weight(500)), Font(R.font.jetbrains_mono_700, weight(700)),
)
private val chakraPetch = FontFamily(
    Font(R.font.chakra_petch_regular, weight(400)), Font(R.font.chakra_petch_medium, weight(500)),
    Font(R.font.chakra_petch_semibold, weight(600)), Font(R.font.chakra_petch_bold, weight(700)),
)
private val azeretMono = FontFamily(
    Font(R.font.azeret_mono_400, weight(400)), Font(R.font.azeret_mono_500, weight(500)), Font(R.font.azeret_mono_700, weight(700)),
)

/** Schriften unabhängig vom gewählten Paar, für Wortmarke, Hülle und Disc. */
object SignalFonts {
    val sans: FontFamily = spaceGrotesk
    val mono: FontFamily = jetBrainsMono
}

/** Schrift für Titel und Fließtext. Die Größe ist ein Maß aus dem Entwurf, `tracking` ein Anteil der Größe. */
fun signal(size: Number, weight: Int = 400, color: Color = Signal.Palette.text, tracking: Double = 0.0): TextStyle = TextStyle(
    fontFamily = if (SignalAppearance.typeface == SignalTypeface.STANDARD) spaceGrotesk else chakraPetch,
    fontSize = Signal.text(size), fontWeight = FontWeight(weight), color = color, letterSpacing = tracking.em, lineHeight = 1.25.em,
)

/** Mono für Metadaten, Badges und Tasten. */
fun signalMono(size: Number, weight: Int = 500, color: Color = Signal.Palette.text, tracking: Double = 0.0): TextStyle {
    val console = SignalAppearance.typeface == SignalTypeface.KONSOLE
    return TextStyle(
        fontFamily = if (console) azeretMono else jetBrainsMono,
        // Azeret Mono läuft breiter und wird deshalb etwas kleiner gesetzt.
        fontSize = Signal.text(size) * if (console) 0.93f else 1f,
        fontWeight = FontWeight(weight), color = color, letterSpacing = tracking.em, lineHeight = 1.3.em,
    )
}
