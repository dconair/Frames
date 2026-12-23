package app.frames.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.frames.LocalAppModel
import app.frames.R
import app.frames.StartPreferences
import app.frames.core.*
import app.frames.design.*
import app.frames.disc.CaseWithDisc
import app.frames.disc.DiscLook
import app.frames.player.EpisodeFlow
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val onOff = listOf(true to "AN", false to "AUS")

/** Einstellungen: Wiedergabe mit den Skip-Intervallen, darunter Erscheinungsbild, Verbindungen und Konto. */
@Composable
fun SettingsView() {
    val model = LocalAppModel.current
    val insets = LocalPageInsets.current
    val scope = rememberCoroutineScope()
    val s = model.settings
    fun set(next: PlaybackSettings) { model.settings = next }
    LaunchedEffect(Unit) { model.refreshRealDebridUser() }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Signal.Page.horizontal)
            .padding(top = Signal.Page.top + insets.top, bottom = Signal.Page.bottom + insets.bottom),
        Arrangement.spacedBy(Signal.pt(10)),
    ) {
        SignalPageHeader("Einstellungen // Wiedergabe", "Wiedergabe", Modifier.padding(bottom = Signal.pt(24)))
        fun seconds(values: List<Int>) = values.map { it to "$it S" }
        Setting("Vorspulen", "Sprung nach vorn pro Tastendruck") { SignalSegments(seconds(PlaybackSettings.skipOptions), s.skipForward) { set(s.copy(skipForward = it)) } }
        Setting("Zurückspulen", "Sprung zurück pro Tastendruck") { SignalSegments(seconds(PlaybackSettings.skipOptions), s.skipBackward) { set(s.copy(skipBackward = it)) } }
        Setting("Bildvorschau beim Spulen", "Das Bild läuft beim Spulen mit, bevor gesprungen wird") { SignalSegments(onOff, s.scrubPreview) { set(s.copy(scrubPreview = it)) } }
        Setting("Intro überspringen", "Automatisch: die Taste füllt sich, dann wird gesprungen. Mit „Ansehen“ bleibst du drin") {
            SignalSegments(IntroSkipMode.entries.map { it to it.label }, s.introSkip) { set(s.copy(introSkip = it)) }
        }
        Setting("Rückblick überspringen", "„Was bisher geschah“ am Anfang einer Folge") {
            SignalSegments(IntroSkipMode.entries.map { it to it.label }, s.recapSkip) { set(s.copy(recapSkip = it)) }
        }
        Setting("Wartezeit bis zum Sprung", "So lange läuft der Verlauf auf der Taste") {
            SignalSegments(seconds(PlaybackSettings.autoSkipOptions), s.autoSkipDelay) { set(s.copy(autoSkipDelay = it)) }
        }
        Setting("Nächste Folge automatisch", "Countdown von ${EpisodeFlow.COUNTDOWN} Sekunden, sobald der Abspann läuft") {
            SignalSegments(onOff, s.autoplayNextEpisode) { set(s.copy(autoplayNextEpisode = it)) }
        }
        Setting("Höchste Auflösung", "Größere Streams rücken nach hinten") {
            SignalSegments(StreamInfo.Resolution.entries.drop(1).map { it to it.label }, s.maxResolution) { set(s.copy(maxResolution = it)) }
        }
        Setting("Dolby Vision bevorzugen", "Wird bei „Abspielen“ zuerst gewählt") { SignalSegments(onOff, s.preferDolbyVision) { set(s.copy(preferDolbyVision = it)) } }

        SignalSectionHeader("Einstellungen // Erscheinungsbild")
        ColorThemePicker()
        Setting("Schrift", "Standard oder kantig wie auf einer Konsole") {
            SignalSegments(SignalTypeface.entries.map { it to it.label }, SignalAppearance.typeface) { SignalAppearance.choose(it) }
        }
        Setting("Tastenform", "Kantig mit Rahmen oder rund als Kapsel") {
            SignalSegments(SignalButtonLook.entries.map { it to it.label }, SignalAppearance.buttonLook) { SignalAppearance.choose(it) }
        }
        Setting("Kacheln auf Home", "Poster hochkant oder breit mit Szenenbild und Logo") {
            SignalSegments(SignalHomeLayout.entries.map { it to it.label }, SignalAppearance.homeLayout) { SignalAppearance.choose(it) }
        }
        KeyRow(
            "Bilder von TMDB", model.tmdbKey != null, "Optional · mit eigenem Schlüssel deutsche Logos und Hintergründe ohne Text",
            "Aktiv · Logos und Hintergründe kommen zuerst von TMDB", 20, model::chooseTmdbKey,
        )

        LogoDiscSettings(s, ::set)
        SpotifySettings()
        StartSettings()

        SignalSectionHeader("Einstellungen // Verbindungen")
        val user = model.realDebridUser
        Setting(
            "Real-Debrid",
            when {
                !model.isRealDebridConnected -> "Nicht verbunden · Torrents ohne Debrid-Addon bleiben ausgeblendet"
                user == null -> "Verbunden"
                else -> user.username + (user.premiumDaysLeft()?.let { " · Premium noch $it Tage" } ?: if (user.isPremium) " · Premium" else " · kein Premium")
            },
        ) {
            if (model.isRealDebridConnected) SignalButton("TRENNEN", model::disconnectRealDebrid)
            else SignalButton("VERBINDEN", model::openSetup, kind = ButtonKind.PRIMARY)
        }
        val webtor = model.addons.firstOrNull(Webtor::isWebtor)
        Setting(
            "Webtor",
            if (webtor == null) "Nicht eingerichtet · optional"
            else if (Webtor.isSignedIn(webtor)) "Verbunden über das Addon im Stremio-Konto" else "Installiert, aber ohne persönliche Adresse",
        )
        val server = model.jellyfin
        Setting(
            "Jellyfin",
            if (server == null) "Nicht verbunden · eigener Medienserver, optional"
            else listOf(server.serverName, server.userName, UrlParts.parse(server.url)?.host.orEmpty()).joinToString(" · "),
        ) {
            if (server != null) SignalButton("TRENNEN", model::disconnectJellyfin) else SignalButton("VERBINDEN", model::openSetup, kind = ButtonKind.PRIMARY)
        }
        Setting("Einrichtung und Verbindungstest", "Real-Debrid, Webtor, Jellyfin und Addons Schritt für Schritt, am Ende ein Test") {
            SignalButton("EINRICHTUNG ÖFFNEN", model::openSetup)
        }

        SignalSectionHeader("Einstellungen // Konto")
        Setting("Stremio", model.session?.email ?: "Nicht angemeldet") { SignalButton("ABMELDEN", model::logout) }
        val sync = model.lastSync?.let { "${model.library.library.size} Titel · ${DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()).format(it)}" }
        Setting("Letzter Sync", sync ?: "Noch nicht synchronisiert") {
            SignalButton(if (model.isBusy) "LÄDT" else "JETZT SYNCHRONISIEREN", { scope.launch { model.refresh() } }, enabled = !model.isBusy)
        }
        Setting("Version", "Frames ${app.frames.BuildConfig.VERSION_NAME} für ${if (Signal.isTv) "Fire TV und Android TV" else "Android"}")
    }
}

/** Zeile mit Titel, Erklärung in Mono und dem Bedienelement rechts. Auf schmalen Geräten darunter. */
@Composable
private fun Setting(title: String, detail: String, control: @Composable () -> Unit = {}) = Box(
    Modifier.fillMaxWidth().signalPanel().heightIn(min = Signal.atLeast(64, 96)).padding(horizontal = Signal.pt(26), vertical = Signal.pt(18)), Alignment.CenterStart,
) { SideBySide(Modifier.fillMaxWidth(), Signal.pt(24), Signal.pt(18), { SettingLabels(title, detail) }, control) }

@Composable
private fun SettingLabels(title: String, detail: String) = Column(Modifier, Arrangement.spacedBy(Signal.pt(5))) {
    Text(title, signal(26, 600))
    Text(detail.uppercase(), signalMono(15, color = Signal.Palette.textMuted), maxLines = 3)
}

@Composable
private fun SettingBlock(title: String, detail: String, content: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().signalPanel().padding(horizontal = Signal.pt(26), vertical = Signal.pt(18)), Arrangement.spacedBy(Signal.pt(18)),
) {
    SettingLabels(title, detail)
    content()
}

/** Ein eigener Schlüssel für einen Bilddienst: eintragen oder entfernen. */
@Composable
private fun KeyRow(title: String, isSet: Boolean, empty: String, active: String, minimum: Int, save: (String?) -> Unit) {
    var key by remember { mutableStateOf("") }
    fun submit() {
        if (key.trim().length >= minimum) {
            save(key)
            key = ""
        }
    }
    if (isSet) {
        Setting(title, active) { SignalButton("ENTFERNEN", { save(null) }) }
    } else {
        SettingBlock(title, empty) {
            FieldWithButton({ SignalField(key, { value -> key = value }, "API-Schlüssel", it, true, true, onSubmit = ::submit) }) {
                SignalButton("SICHERN", ::submit, kind = ButtonKind.PRIMARY, enabled = key.trim().length >= minimum)
            }
        }
    }
}

// MARK: Farbschema

/** Jedes Schema als kleine Vorschau mit seinen eigenen Farben. Ein Tipp stellt die ganze App um. */
@Composable
private fun ColorThemePicker() = SettingBlock("Farbschema", "Farben der ganzen App · ${SignalAppearance.theme.label} gewählt") {
    SignalFlow(spacing = Signal.pt(14)) { SignalColorTheme.entries.forEach { ThemeSwatch(it) } }
}

@Composable
private fun ThemeSwatch(theme: SignalColorTheme) {
    val isSelected = SignalAppearance.theme == theme
    val width = Signal.atLeast(132, 228)
    SignalCard({ SignalAppearance.choose(theme) }, Modifier.semantics { selected = isSelected }, 12.dp, label = theme.label) { active ->
        Column(
            Modifier.background(if (active) Signal.Palette.panelActive else Color.Transparent, RoundedCornerShape(12.dp))
                .border(2.dp, if (isSelected) Signal.Palette.accent else Color.Transparent, RoundedCornerShape(12.dp)).padding(Signal.pt(10)),
            Arrangement.spacedBy(Signal.pt(10)),
        ) {
            Box {
                MiniInterface(theme.colors, Modifier.size(width, width * 0.6f).clip(RoundedCornerShape(8.dp)).border(1.dp, theme.colors.line, RoundedCornerShape(8.dp)))
                if (isSelected) CheckMark(Modifier.align(Alignment.TopEnd).padding(Signal.pt(10)))
            }
            Column(Modifier.width(width), Arrangement.spacedBy(Signal.pt(2))) {
                Text(theme.label, signalMono(15, 700, if (isSelected) Signal.Palette.accent else Signal.Palette.text), maxLines = 1)
                Text(theme.detail, signalMono(12, color = Signal.Palette.textMuted), maxLines = 1)
            }
        }
    }
}

@Composable
private fun CheckMark(modifier: Modifier) {
    val color = Signal.Palette.onAccent
    Canvas(modifier.size(Signal.atLeast(20, 32)).background(Signal.Palette.accentFill, CircleShape)) {
        val u = size.width / 20
        drawPath(Path().apply { moveTo(5.5f * u, 10.5f * u); lineTo(8.8f * u, 13.6f * u); lineTo(14.6f * u, 6.8f * u) }, color, style = Stroke(2.2f * u))
    }
}

/** Mini-Oberfläche im jeweiligen Schema: Seitenleiste, Titel, Badges, Haupttaste, Fortschritt. */
@Composable
private fun MiniInterface(c: SignalColors, modifier: Modifier) = Canvas(modifier) {
    val u = size.width / 228
    fun bar(color: Color, x: Float, y: Float, w: Float, h: Float, r: Float = 2f) = drawRoundRect(color, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(r * u))
    drawRect(c.background)
    drawRect(Brush.verticalGradient(listOf(c.sidebarTop, c.sidebarBottom)), size = Size(52 * u, size.height))
    bar(c.accent, 8f, 10f, 14f, 10f)
    bar(c.panelActive, 0f, 32f, 52f, 10f, 0f)
    bar(c.accent, 0f, 32f, 2f, 10f, 0f)
    for (row in 0..2) bar(c.textMuted.copy(alpha = 0.5f), 6f, 50f + row * 11, 26f, 4f)
    bar(c.accent, 62f, 12f, 40f, 4f)
    bar(c.text, 62f, 23f, 84f, 12f)
    listOf(c.accent, c.picture, c.sound).forEachIndexed { index, color ->
        drawRoundRect(color.copy(alpha = 0.8f), Offset((62 + index * 22) * u, 43 * u), Size(18 * u, 8 * u), CornerRadius(1.5f * u), Stroke(1.dp.toPx()))
    }
    val bottom = size.height / u
    drawRoundRect(
        Brush.verticalGradient(listOf(c.accentTop, c.accentBottom), (bottom - 38) * u, (bottom - 20) * u), Offset(62 * u, (bottom - 38) * u), Size(58 * u, 18 * u), CornerRadius(3 * u),
    )
    bar(c.onAccent, 78f, bottom - 30.5f, 26f, 3f)
    bar(c.panelTop, 126f, bottom - 38, 44f, 18f, 3f)
    drawRoundRect(c.border, Offset(126 * u, (bottom - 38) * u), Size(44 * u, 18 * u), CornerRadius(3 * u), Stroke(1.dp.toPx()))
    bar(c.line, 62f, bottom - 12, 156f, 3f)
    bar(c.accent, 62f, bottom - 12, 70f, 3f)
}

// MARK: Logos und Disc

@Composable
private fun LogoDiscSettings(s: PlaybackSettings, set: (PlaybackSettings) -> Unit) {
    SignalSectionHeader("Einstellungen // Logos und Disc")
    LogoDiscPreview(s)
    Setting("Titel-Logos", "Hilfe für Logos auf hellen oder unruhigen Bildern. Auto misst Logo und Hintergrund") {
        SignalSegments(LogoStyle.entries.map { it to it.label }, s.logoStyle) { set(s.copy(logoStyle = it)) }
    }
    Setting("Stärke", "Wie deutlich Schatten, Kontur, Schleier oder Glas wirken") {
        SignalSegments(LogoStrength.entries.map { it to it.label }, s.logoStrength) { set(s.copy(logoStrength = it)) }
    }
    Setting("Dunkle Logos aufhellen", "Fast schwarze Logos auf dunklem Grund werden hell eingefärbt") { SignalSegments(onOff, s.logoTintDark) { set(s.copy(logoTintDark = it)) } }
    Setting("Disc beim Pausieren", "Hülle oben rechts, Ruhebild nach einer Weile oder Disc in der Mitte") {
        SignalSegments(PauseDiscStyle.entries.map { it to it.label }, s.pauseDisc) { set(s.copy(pauseDisc = it)) }
    }
    if (s.pauseDisc != PauseDiscStyle.OFF) {
        Setting("Aufdruck", "Cover wie im Laden, silberne Datenseite oder der echte Scan von fanart.tv") {
            SignalSegments(DiscPrint.entries.map { it to it.label }, s.discPrint) { set(s.copy(discPrint = it)) }
        }
        Setting("Umdrehung", "Eine Runde in ${s.discSpeed.seconds} Sekunden") { SignalSegments(DiscSpeed.entries.map { it to it.label }, s.discSpeed) { set(s.copy(discSpeed = it)) } }
        Setting("Hülle", "Nach Quelle: schwarz bei 4K, blau bei Blu-ray") {
            SignalSegments(DiscCaseColor.entries.map { it to it.label }, s.discCaseColor) { set(s.copy(discCaseColor = it)) }
        }
        if (s.pauseDisc == PauseDiscStyle.SCREENSAVER) {
            Setting("Ruhebild nach", "So lange bleibt die Bedienung in der Pause stehen") {
                SignalSegments(PlaybackSettings.screensaverOptions.map { it to "$it S" }, s.screensaverDelay) { set(s.copy(screensaverDelay = it)) }
            }
        }
    }
    Setting("Angaben von Wikidata", "Freigabe, Studio, Musik und Kamera, ohne Schlüssel") { SignalSegments(onOff, s.discWikidata) { set(s.copy(discWikidata = it)) } }
    val model = LocalAppModel.current
    KeyRow(
        "Disc-Scans von fanart.tv", model.fanartKey != null, "Optional · mit eigenem Schlüssel echte Disc-Aufdrucke, sonst das Cover",
        "Aktiv · Filme bekommen den Scan ihrer Blu-ray", 16, model::chooseFanartKey,
    )
}

private val sample = DiscRequest(
    "tt15239678", false, "Dune: Part Two", year = "2024", runtime = "167 min",
    cast = listOf("Timothée Chalamet", "Zendaya", "Rebecca Ferguson", "Javier Bardem"), directors = listOf("Denis Villeneuve"),
)

/** Logo auf einem Szenenbild und Hülle mit Disc, beides mit den gewählten Einstellungen. */
@Composable
private fun LogoDiscPreview(s: PlaybackSettings) {
    val model = LocalAppModel.current
    var label by remember { mutableStateOf(sample.base) }
    LaunchedEffect(Unit) { label = model.discLabel(sample) }
    val backdrop = Metahub.url("background", "medium", "tt15239678")
    Box(Modifier.fillMaxWidth().signalPanel().padding(Signal.pt(26))) {
        SignalFlow(spacing = Signal.pt(48)) {
            Box(Modifier.widthIn(max = Signal.atLeast(300, 560)).fillMaxWidth().height(Signal.atLeast(168, 315)).clip(RoundedCornerShape(8.dp)).background(Color.Black), Alignment.Center) {
                ChainedImage(listOf(backdrop), Modifier.fillMaxSize(), ImageSize.CARD)
                TitleLogo(
                    "Dune: Part Two", listOf(Metahub.url("logo", "medium", "tt15239678")), s, Signal.atLeast(180, 340), Signal.atLeast(56, 110),
                    centered = true, fontSize = 60, backdrop = backdrop, region = region(0.2, 0.32, 0.6, 0.36),
                )
            }
            Column(Modifier, Arrangement.spacedBy(Signal.pt(14))) {
                if (s.pauseDisc == PauseDiscStyle.OFF) {
                    Text("DISC AUS", signalMono(18, color = Signal.Palette.textMuted))
                } else {
                    CaseWithDisc(label, DiscLook.of(s, StreamInfo.Resolution.UHD, "HDR10"), Signal.atLeast(110, 220), LocalIsOnTop.current, s.discSpeed.seconds, reach = 0.6f)
                }
                Text("ANGABEN · ${label.sources.joinToString(" · ").uppercase()}", signalMono(14, color = Signal.Palette.textMuted))
            }
        }
    }
}

// MARK: Spotify

/** Spotify für das X-Ray: Songs aus dem Player landen in der eigenen Playlist oder den Lieblingssongs. */
@Composable
private fun SpotifySettings() {
    val spotify = LocalSpotify.current
    val scope = LocalAppModel.current.scope
    var message by remember { mutableStateOf<String?>(null) }
    SignalSectionHeader("Einstellungen // X-Ray und Spotify")
    if (Signal.isTv) {
        Setting("Spotify", "Im X-Ray zeigt jeder Song einen QR-Code. Scannen öffnet ihn in Spotify auf dem Handy.")
        return
    }
    if (spotify.isConnected) {
        Setting("Spotify", "Verbunden. Ein Tipp im X-Ray legt den Song ab, Spotify bleibt zu.") { SignalButton("TRENNEN", spotify::disconnect) }
        Setting("Songs landen in", "Die Playlist „Frames“ entsteht beim ersten Song") {
            SignalSegments(listOf(SpotifyDestination.PLAYLIST to "PLAYLIST FRAMES", SpotifyDestination.LIKED to "LIEBLINGSSONGS"), spotify.destination, onSelect = spotify::choose)
        }
        return
    }
    SettingBlock("Mit Spotify verbinden", "Redirect-URI in der Spotify-App: ${SpotifyClient.REDIRECT_URI}") {
        Text(
            "Ohne Verbindung öffnet ein Song aus dem X-Ray die Suche in Spotify. Zum Verbinden auf developer.spotify.com eine App anlegen (Web API), " +
                "die Redirect-URI oben eintragen und die Client-ID hier einfügen. Spotify verlangt dafür ein Premium-Konto.",
            signal(18, color = Signal.Palette.textMuted),
        )
        FieldWithButton({ SignalField(spotify.clientId, spotify::chooseClientId, "Client-ID, 32 Zeichen", it, true) }) {
            SignalButton(
                if (spotify.isConnecting) "VERBINDET" else "VERBINDEN", { scope.launch { message = spotify.connect() } }, kind = ButtonKind.PRIMARY,
                enabled = !spotify.isConnecting && SpotifyClient.isValidClientId(spotify.clientId),
            )
        }
        message?.let { Text(it, signal(18, 500, Signal.Palette.danger)) }
    }
}

// MARK: Start

@Composable
private fun StartSettings() {
    val start = LocalStart.current
    // Nummer des laufenden Probelaufs. Eine neue Nummer startet die Animation von vorn.
    var run by remember { mutableIntStateOf(0) }
    var preview by remember { mutableStateOf<LaunchStyle?>(null) }
    fun show(style: LaunchStyle) {
        preview = style
        run += 1
    }
    SignalSectionHeader("Einstellungen // Start")
    SettingBlock("Start-Animation", "Wechselt bei jedem Start oder bleibt fest") {
        SignalFlow(spacing = Signal.pt(8)) {
            SignalChip("WECHSELND", start.fixedStyle == null) {
                start.choose(null as LaunchStyle?)
                show(LaunchStyle.entries.random())
            }
            LaunchStyle.entries.forEach { style ->
                SignalChip(style.label, start.fixedStyle == style) {
                    start.choose(style)
                    show(style)
                }
            }
        }
        preview?.let { style ->
            Box(Modifier.fillMaxWidth().height(Signal.atLeast(200, 300)).clipToBounds().border(1.dp, Signal.Palette.line)) {
                key(run) { LaunchAnimation(style, Modifier.fillMaxSize(), if (Signal.isTv) 0.45f else 0.7f) }
                SignalButton("NOCH MAL", { run += 1 }, Modifier.align(Alignment.TopEnd).padding(Signal.pt(12)), compact = true)
            }
        }
    }
    if (StartPreferences.canChangeIcon) IconPicker(start)
}

@Composable
private fun IconPicker(start: StartPreferences) = SettingBlock("App-Symbol", "Der Startbildschirm braucht nach dem Wechsel einen Moment") {
    val side: Dp = 60.dp
    SignalFlow(spacing = Signal.pt(14)) {
        for (choice in AppIconChoice.entries) {
            val isOn = start.icon == choice
            SignalCard({ start.choose(choice) }, Modifier.semantics { selected = isOn }, label = choice.label) {
                Column(Modifier.width(96.dp), Arrangement.spacedBy(Signal.pt(8)), Alignment.CenterHorizontally) {
                    val shape = RoundedCornerShape(side * 0.225f)
                    Image(
                        painterResource(choice.preview), null,
                        Modifier.size(side).clip(shape).border(if (isOn) 3.dp else 1.dp, if (isOn) Signal.Palette.accent else Signal.Palette.line, shape),
                    )
                    Text(choice.label, signalMono(12, if (isOn) 700 else 500, if (isOn) Signal.Palette.accent else Signal.Palette.textMuted), maxLines = 2, align = TextAlign.Center)
                }
            }
        }
    }
}

private val AppIconChoice.preview: Int
    get() = when (this) {
        AppIconChoice.EINZELBILDER -> R.drawable.vorschau_einzelbilder
        AppIconChoice.EINZELBILDER_LIMETTE -> R.drawable.vorschau_einzelbilderlimette
        AppIconChoice.SCHRAEGSTRICH -> R.drawable.vorschau_schraegstrich
        AppIconChoice.SUCHER -> R.drawable.vorschau_sucher
        AppIconChoice.BALKEN_F -> R.drawable.vorschau_balkenf
        AppIconChoice.ZEITLEISTE -> R.drawable.vorschau_zeitleiste
        AppIconChoice.KONTAKTBOGEN -> R.drawable.vorschau_kontaktbogen
    }
