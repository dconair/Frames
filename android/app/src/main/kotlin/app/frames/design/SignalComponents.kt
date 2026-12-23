package app.frames.design

import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// MARK: Text

/** Text ohne Material-Abhängigkeit. */
@Composable
fun Text(
    text: String, style: TextStyle, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Ellipsis, align: TextAlign? = null,
) = BasicText(text, modifier, if (align == null) style else style.copy(textAlign = align), overflow = overflow, maxLines = maxLines, softWrap = maxLines != 1)

/** Titel, der bis auf `minimum` der Größe schrumpft, wenn der Platz nicht reicht. */
@Composable
fun FittingText(text: String, style: TextStyle, modifier: Modifier = Modifier, maxLines: Int = 1, minimum: Float = 0.5f) = BasicText(
    text, modifier, style, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    autoSize = TextAutoSize.StepBased(style.fontSize * minimum, style.fontSize, 1.sp),
)

/** Kleine Zeile in Mono-Versalien über Titeln, etwa „EINSTELLUNGEN // WIEDERGABE“. */
@Composable
fun SignalEyebrow(text: String, modifier: Modifier = Modifier, color: Color = Signal.Palette.accent) =
    Text(text.uppercase(), signalMono(17, 500, color, 0.06), modifier, maxLines = 2)

/** Überschrift eines Abschnitts innerhalb einer Seite. */
@Composable
fun SignalSectionHeader(text: String) = SignalEyebrow(text, Modifier.padding(top = Signal.pt(40), bottom = Signal.pt(8)))

@Composable
fun SignalPageHeader(eyebrow: String, title: String, modifier: Modifier = Modifier) = Column(modifier, Arrangement.spacedBy(Signal.pt(10))) {
    SignalEyebrow(eyebrow)
    FittingText(title, signal(84, 700, tracking = -0.05).copy(lineHeight = 1.1.em))
}

// MARK: Logo

/** Das Zeichen „Einzelbilder“: drei versetzte Rahmen, der vorderste in Signalfarbe. */
@Composable
fun FramesLogo(modifier: Modifier = Modifier) {
    val border = Signal.Palette.border
    val background = Signal.Palette.background
    val muted = Signal.Palette.textMuted
    val accent = Signal.Palette.accent
    Canvas(modifier) {
        val unit = minOf(size.width / 130, size.height / 120)
        val frame = Size(78 * unit, 58 * unit)
        drawRect(border, Offset(6 * unit, 6 * unit), frame, style = Stroke(9 * unit))
        drawRect(background, Offset(26 * unit, 30 * unit), frame)
        drawRect(muted, Offset(26 * unit, 30 * unit), frame, style = Stroke(9 * unit))
        drawRect(accent, Offset(46 * unit, 54 * unit), frame)
    }
}

/** Zeichen und Wortmarke „frames“. */
@Composable
fun FramesWordmark(size: Int = 32, modifier: Modifier = Modifier) = Row(
    modifier.clearAndSetSemantics { contentDescription = "Frames" },
    Arrangement.spacedBy(Signal.pt(size * 0.32f)), Alignment.CenterVertically,
) {
    val height = Signal.atLeast(11, size) * 1.06f
    FramesLogo(Modifier.size(height * (130f / 120f), height))
    Text("frames", signal(size, 700, tracking = -0.03).copy(fontFamily = SignalFonts.sans), maxLines = 1)
}

// MARK: Flächen

/** Fläche mit Verlauf, Rahmen und Lichtkante oben. */
fun Modifier.signalPanel(active: Boolean = false, radius: Dp = 8.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    val fill = if (active) SolidColor(Signal.Palette.panelActive) else Signal.Palette.panel
    return background(fill, shape)
        .border(1.dp, Signal.Palette.line, shape)
        .drawWithContent {
            drawContent()
            val r = radius.toPx()
            clipRect(bottom = r + 1.dp.toPx()) {
                drawRoundRect(Color.White.copy(alpha = 0.1f), cornerRadius = CornerRadius(r), style = Stroke(1.dp.toPx()))
            }
        }
}

/**
 * Fokusrahmen in Signalfarbe mit Lichtschein. Den Schein zeichnet nur das fokussierte Element:
 * ein Schatten an jeder Kachel kostet beim Scrollen durch lange Reihen Bilder, auch wenn er unsichtbar ist.
 */
@Composable
fun Modifier.signalFocusRing(focused: Boolean, radius: Dp = 8.dp, inset: Dp = if (Signal.isTv) 3.dp else 4.dp): Modifier {
    val shown by animateFloatAsState(if (focused) 1f else 0f, Signal.Motion.focus(), label = "fokus")
    val accent = Signal.Palette.accent
    val glow = (0.45f * Signal.Palette.glow * shown).coerceIn(0f, 1f)
    val shadow = if (shown > 0.01f) {
        val context = LocalGraphicsContext.current.shadowContext
        val painter = remember(context, radius, inset, accent, glow) {
            context.createDropShadowPainter(RoundedCornerShape(radius + inset), Shadow(14.dp, accent, inset, alpha = glow))
        }
        // Nur außerhalb des Rahmens: Unter dem Poster steht der Titel ohne eigenen Grund, dort darf nichts durchscheinen.
        Modifier.drawBehind {
            val out = inset.toPx()
            val inside = Path().apply { addRoundRect(RoundRect(-out, -out, size.width + out, size.height + out, CornerRadius(radius.toPx() + out))) }
            clipPath(inside, ClipOp.Difference) { with(painter) { draw(size) } }
        }
    } else {
        Modifier
    }
    return this.then(shadow).drawWithContent {
        drawContent()
        if (shown > 0.01f) {
            val out = inset.toPx()
            drawRoundRect(
                accent.copy(alpha = shown.coerceIn(0f, 1f)), Offset(-out, -out), Size(size.width + 2 * out, size.height + 2 * out),
                CornerRadius(radius.toPx() + out), Stroke(if (Signal.isTv) 2.dp.toPx() else 2.5.dp.toPx()),
            )
        }
    }
}

/** Ragt links und rechts über den Rand hinaus, damit eine rollende Reihe das Leuchten der äußeren Tasten nicht abschneidet. */
fun Modifier.bleed(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val placed = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth + 2 * extra))
    layout((placed.width - 2 * extra).coerceAtLeast(0), placed.height) { placed.placeRelative(-extra, 0) }
}

/** Merkt sich je Seite, welche Kachel oder Taste zuletzt den Fokus hatte. Nach „Zurück“ landet er wieder genau dort. */
class FocusMemory { var last: FocusRequester? = null }

val LocalFocusMemory = staticCompositionLocalOf<FocusMemory?> { null }

@Composable
fun Modifier.remembersFocus(): Modifier {
    if (!Signal.isTv) return this
    val memory = LocalFocusMemory.current ?: return this
    val requester = remember { FocusRequester() }
    return focusRequester(requester).onFocusChanged { if (it.isFocused) memory.last = requester }
}

// MARK: Badges

/** Die Farbe sagt, worum es geht: Limette Auflösung, Violett Bild, Türkis Ton. */
enum class BadgeKind { RESOLUTION, PICTURE, AUDIO, NEUTRAL }

@Composable
fun SignalBadge(text: String, kind: BadgeKind = BadgeKind.NEUTRAL, modifier: Modifier = Modifier) {
    val color = when (kind) {
        BadgeKind.RESOLUTION -> Signal.Palette.accent
        BadgeKind.PICTURE -> Signal.Palette.picture
        BadgeKind.AUDIO -> Signal.Palette.sound
        BadgeKind.NEUTRAL -> Signal.Palette.text
    }
    Text(
        text.uppercase(), signalMono(15, 500, color),
        modifier
            .border(1.dp, if (kind == BadgeKind.NEUTRAL) Signal.Palette.border else color.copy(alpha = 0.6f), RoundedCornerShape(3.dp))
            .padding(horizontal = Signal.pt(9), vertical = Signal.pt(4)),
        maxLines = 1,
    )
}

/** Gefülltes Schild in Signalfarbe, etwa „EMPFOHLEN“ oder „LÄUFT“. */
@Composable
fun SignalTag(text: String) = Text(
    text, signalMono(14, 700, Signal.Palette.onAccent),
    Modifier.background(Signal.Palette.accentFill, RoundedCornerShape(3.dp)).padding(horizontal = Signal.pt(8), vertical = Signal.pt(3)), maxLines = 1,
)

// MARK: Tasten

enum class ButtonKind { PRIMARY, SECONDARY }

/** Trägt den Zustand eines bedienbaren Elements: Zeiger zählt wie Fokus. */
class Interaction(val source: MutableInteractionSource, val active: Boolean, val pressed: Boolean)

@Composable
fun rememberInteraction(): Interaction {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    return Interaction(source, focused || hovered, pressed)
}

/**
 * Das gemeinsame Gesicht aller Tasten: normale Tasten, Segmente, Chips und Countdown-Tasten.
 * Höhe, Rundung, Rahmen, Fokus und Bewegung kommen von hier, damit sie überall gleich sind.
 *
 * `progress` füllt die Taste von links nach rechts, etwa beim Countdown.
 */
@Composable
fun SignalButton(
    label: String, onClick: () -> Unit, modifier: Modifier = Modifier, kind: ButtonKind = ButtonKind.SECONDARY, enabled: Boolean = true,
    compact: Boolean = false, progress: Float? = null, minWidth: Dp = Dp.Unspecified, isSelected: Boolean? = null, fill: Boolean = false,
) {
    val state = rememberInteraction()
    val capsule = SignalAppearance.buttonLook == SignalButtonLook.KAPSEL
    val filled = kind == ButtonKind.PRIMARY || isSelected == true
    val lit = filled || progress != null || state.pressed
    val radius = if (capsule) 100.dp else if (compact) 6.dp else 8.dp
    val shape = RoundedCornerShape(radius)
    val height = if (compact) Signal.Control.compactHeight else Signal.Control.height
    val base = if (capsule && state.active) 1.04f else 1f
    val scale by animateFloatAsState(if (state.pressed) base * Signal.Motion.PRESS_SCALE else base, Signal.Motion.press(), label = "druck")
    val shownFill by animateFloatAsState(if (lit) 1f else 0f, Signal.Motion.select(), label = "füllung")
    val textColor by animateColorAsState(if (lit) Signal.Palette.onAccent else Signal.Palette.text, Signal.Motion.select(), label = "schrift")
    val quiet by animateColorAsState(
        if (capsule) Signal.Palette.text.copy(alpha = if (state.active) 0.16f else 0.07f)
        else if (state.active) Signal.Palette.panelActive else Color.Transparent,
        label = "fläche",
    )
    val accent = Signal.Palette.accent
    val accentFill = Signal.Palette.accentFill
    val borderColor = if (capsule) Signal.Palette.text.copy(alpha = 0.14f) else Signal.Palette.border
    val glow = if (capsule && lit) Modifier.dropShadow(shape, Shadow(12.dp, accent, alpha = (0.35f * Signal.Palette.glow).coerceAtMost(1f))) else Modifier

    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.4f
            }
            .then(glow)
            .signalFocusRing(state.active && enabled, if (capsule) height / 2 else radius, if (Signal.isTv) 2.dp else 4.dp)
            .background(quiet, shape)
            .drawBehind {
                val corner = CornerRadius(minOf(radius.toPx(), size.height / 2))
                if (progress != null) {
                    drawRoundRect(accent.copy(alpha = 0.55f), cornerRadius = corner)
                    clipRect(right = size.width * progress.coerceIn(0f, 1f)) { drawRoundRect(accentFill, cornerRadius = corner) }
                } else if (shownFill > 0.01f) {
                    drawRoundRect(accentFill, cornerRadius = corner, alpha = shownFill.coerceIn(0f, 1f))
                }
            }
            .border(1.dp, if (lit) Color.Transparent else borderColor, shape)
            .remembersFocus().clickable(state.source, null, enabled, role = Role.Button, onClick = onClick)
            .semantics { if (isSelected != null) selected = isSelected }
            .then(if (minWidth != Dp.Unspecified) Modifier.defaultMinSize(minWidth = minWidth) else Modifier)
            .heightIn(min = height)
            .then(if (fill) Modifier.fillMaxWidth() else Modifier)
            .padding(horizontal = if (compact) Signal.Control.compactPaddingH else Signal.Control.paddingH),
        Alignment.Center,
    ) {
        Text(label, signalMono(if (compact) 16 else 18, if (filled || progress != null) 700 else 500, textColor), maxLines = 1)
    }
}

/** Kleine An-Aus-Taste für Sortierung und Filter. */
@Composable
fun SignalChip(label: String, isSelected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) =
    SignalButton(label, onClick, modifier, compact = true, isSelected = isSelected)

/**
 * Für Kacheln und Listenzeilen: Fokus zeigt Rahmen und Lichtschein, Kacheln wachsen zusätzlich.
 * `onWarm` lädt, was hinter der Kachel liegt: beim Drücken sofort, bei Fokus erst, wenn er kurz liegen bleibt.
 */
@Composable
fun SignalCard(
    onClick: () -> Unit, modifier: Modifier = Modifier, radius: Dp = 6.dp, grows: Boolean = true, enabled: Boolean = true, label: String? = null,
    onWarm: (() -> Unit)? = null, content: @Composable (active: Boolean) -> Unit,
) {
    val state = rememberInteraction()
    val base = if (state.active && grows) Signal.Motion.FOCUS_SCALE else 1f
    val press = if (grows) Signal.Motion.PRESS_SCALE else 0.985f
    val scale by animateFloatAsState(
        if (state.pressed) base * press else base, if (state.pressed) Signal.Motion.press() else Signal.Motion.focus(), label = "kachel",
    )
    if (onWarm != null) {
        LaunchedEffect(state.active, state.pressed) {
            if (state.pressed) onWarm()
            if (state.active) {
                delay(250)
                onWarm()
            }
        }
    }
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .signalFocusRing(state.active, radius)
            .remembersFocus().clickable(state.source, null, enabled, role = Role.Button, onClick = onClick)
            .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier),
    ) { content(state.active) }
}

// MARK: Auswahl

/** Segmentierte Auswahl wie bei den Skip-Intervallen: 5 S | 10 S | 20 S. Bricht um, wenn die Breite nicht reicht. */
@Composable
fun <T> SignalSegments(options: List<Pair<T, String>>, selection: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) =
    SignalFlow(modifier, Signal.atLeast(6, 8)) {
        for ((value, label) in options) {
            SignalButton(label, { onSelect(value) }, minWidth = Signal.pt(84), isSelected = value == selection)
        }
    }

/** Reiht Elemente wie Wörter auf und bricht in die nächste Zeile um. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SignalFlow(modifier: Modifier = Modifier, spacing: Dp = 8.dp, align: Alignment.Horizontal = Alignment.Start, content: @Composable () -> Unit) =
    FlowRow(modifier, Arrangement.spacedBy(spacing, align), Arrangement.spacedBy(spacing)) { content() }

/** Nebeneinander, wenn beides in eine Zeile passt, sonst untereinander. `trailing` rückt nebeneinander nach rechts. */
@Composable
fun SideBySide(modifier: Modifier = Modifier, spacing: Dp, stackedSpacing: Dp = spacing, leading: @Composable () -> Unit, trailing: @Composable () -> Unit) {
    Layout({ Box { leading() }; Box { trailing() } }, modifier) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val wantsTrailing = measurables[1].maxIntrinsicWidth(constraints.maxHeight)
        // Text links darf umbrechen, braucht aber mindestens gut ein Drittel der Breite.
        val leadingRoom = width - wantsTrailing - gap
        val fits = leadingRoom >= minOf(measurables[0].maxIntrinsicWidth(constraints.maxHeight), (width * 0.36f).toInt())
        if (fits) {
            val second = measurables[1].measure(loose)
            val first = measurables[0].measure(loose.copy(maxWidth = maxOf(0, width - second.width - gap)))
            val height = maxOf(first.height, second.height, constraints.minHeight)
            layout(width, height) {
                first.place(0, (height - first.height) / 2)
                second.place(width - second.width, (height - second.height) / 2)
            }
        } else {
            val first = measurables[0].measure(loose)
            val second = measurables[1].measure(loose)
            val between = if (second.height == 0) 0 else stackedSpacing.roundToPx()
            layout(width, first.height + between + second.height) {
                first.place(0, 0)
                second.place(0, first.height + between)
            }
        }
    }
}

// MARK: Eingabe

/** Eingabefeld im Stil der App. Am Fernseher öffnet „Auswählen“ die Tastatur, hoch und runter verlassen das Feld. */
@Composable
fun SignalField(
    value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, mono: Boolean = false, secret: Boolean = false,
    type: KeyboardType = KeyboardType.Text, action: ImeAction = ImeAction.Done,
    /** Wohin „runter“ führt. Ohne Angabe wählt Compose das nächstliegende Element, unter einem breiten Feld also eins in der Mitte. */
    below: FocusRequester? = null, onSubmit: () -> Unit = {},
) {
    val state = rememberInteraction()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val style = if (mono) signalMono(18) else signal(26, 500)
    BasicTextField(
        value, onChange,
        modifier
            .onPreviewKeyEvent { event ->
                val direction = when (event.key) {
                    Key.DirectionUp -> FocusDirection.Up
                    Key.DirectionDown -> FocusDirection.Down
                    else -> null
                }
                if (direction == null || !Signal.isTv) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) {
                    val found = direction == FocusDirection.Down && below != null && runCatching { below.requestFocus() }.getOrDefault(false)
                    if (!found) focus.moveFocus(direction)
                }
                true
            }
            .semantics { contentDescription = placeholder },
        textStyle = style, singleLine = true, interactionSource = state.source, cursorBrush = SolidColor(Signal.Palette.accent),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, false, if (secret) KeyboardType.Password else type, action),
        keyboardActions = KeyboardActions(onAny = {
            if (action == ImeAction.Next) focus.moveFocus(FocusDirection.Down) else {
                // Am Fernseher bleibt der Fokus stehen, ohne ihn wüsste man nicht, wo man ist. Nur die Tastatur geht zu.
                if (Signal.isTv) keyboard?.hide() else focus.clearFocus()
                onSubmit()
            }
        }),
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().signalFocusRing(state.active, 8.dp).signalPanel(state.active)
                    .heightIn(min = Signal.Control.fieldHeight).padding(horizontal = Signal.pt(26)),
                Alignment.CenterStart,
            ) {
                if (value.isEmpty()) Text(placeholder, style.copy(color = Signal.Palette.textMuted), maxLines = 1)
                inner()
            }
        },
    )
}

// MARK: Zustände

/** Kreisender Bogen in Signalfarbe. */
@Composable
fun SignalSpinner(size: Dp = Signal.atLeast(22, 40), modifier: Modifier = Modifier) {
    val turn by rememberInfiniteTransition(label = "lädt").animateFloat(0f, 360f, InfiniteRepeatableSpec(Signal.Motion.linear(900)), label = "drehung")
    val accent = Signal.Palette.accent
    val track = Signal.Palette.line
    Canvas(modifier.size(size).semantics { contentDescription = "Lädt" }) {
        val stroke = Stroke(this.size.width * 0.12f, cap = StrokeCap.Butt)
        val inset = stroke.width / 2
        val box = Size(this.size.width - stroke.width, this.size.height - stroke.width)
        drawArc(track, 0f, 360f, false, Offset(inset, inset), box, style = stroke)
        drawArc(accent, turn, 90f, false, Offset(inset, inset), box, style = stroke)
    }
}

/** Ladeanzeige und Hinweise für leere oder fehlgeschlagene Inhalte. */
@Composable
fun SignalNotice(title: String, detail: String? = null, isLoading: Boolean = false, modifier: Modifier = Modifier) = Column(
    modifier.fillMaxWidth().padding(Signal.pt(48)), Arrangement.spacedBy(Signal.pt(14)), Alignment.CenterHorizontally,
) {
    if (isLoading) SignalSpinner()
    Text(title.uppercase(), signalMono(17, 700, tracking = 0.06), align = TextAlign.Center)
    if (detail != null) Text(detail, signal(21, color = Signal.Palette.textSoft), align = TextAlign.Center)
}

/** Name eines Abschnitts mit Linie und Zähler rechts, wie über den Reihen auf Home. */
@Composable
fun SignalRule(title: String, trailing: String? = null, modifier: Modifier = Modifier, trailingColor: Color = Signal.Palette.textMuted) = Layout(
    {
        Text(title.uppercase(), signalMono(17, 700, tracking = 0.07), maxLines = 1)
        HairLine(Modifier.height(1.dp))
        if (trailing != null) Text(trailing, signalMono(17, color = trailingColor), maxLines = 1)
    }, modifier.fillMaxWidth(),
) { parts, constraints ->
    // Erst der Zähler, dann die Überschrift, die Linie bekommt den ganzen Rest und bleibt auch bei langen Titeln sichtbar.
    val gap = Signal.pt(20).roundToPx()
    val loose = constraints.copy(minWidth = 0, minHeight = 0)
    val end = parts.getOrNull(2)?.measure(loose)
    val taken = if (end == null) 0 else end.width + gap
    val start = parts[0].measure(loose.copy(maxWidth = (constraints.maxWidth - taken - gap - 24.dp.roundToPx()).coerceAtLeast(0)))
    val line = parts[1].measure(Constraints.fixedWidth((constraints.maxWidth - taken - gap - start.width).coerceAtLeast(0)))
    val height = maxOf(start.height, end?.height ?: 0)
    layout(constraints.maxWidth, height) {
        start.placeRelative(0, (height - start.height) / 2)
        line.placeRelative(start.width + gap, height / 2)
        end?.placeRelative(constraints.maxWidth - end.width, (height - end.height) / 2)
    }
}

@Composable
fun HairLine(modifier: Modifier = Modifier.fillMaxWidth().height(1.dp), color: Color = Signal.Palette.line) = Box(modifier.background(color))

/** Fortschrittsbalken, etwa unter Kacheln in „Weiter ansehen“. */
@Composable
fun ProgressLine(fraction: Float, height: Dp, modifier: Modifier = Modifier, track: Color = Color.Black.copy(alpha = 0.6f), round: Boolean = false) {
    val fill: Brush = Signal.Palette.accentFill
    Canvas(modifier.fillMaxWidth().height(height)) {
        val corner = CornerRadius(if (round) size.height / 2 else 0f)
        drawRoundRect(track, cornerRadius = corner)
        drawRoundRect(fill, size = Size(size.width * fraction.coerceIn(0f, 1f), size.height), cornerRadius = corner)
    }
}

/** Abstand, der eine Zeile auseinanderzieht. */
@Composable
fun RowScope.Push() = Box(Modifier.weight(1f))

@Composable
fun Gap(width: Dp = 0.dp, height: Dp = 0.dp) = Box(Modifier.width(width).height(height))
