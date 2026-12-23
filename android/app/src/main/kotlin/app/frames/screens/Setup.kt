package app.frames.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.frames.AppModel
import app.frames.LocalAppModel
import app.frames.Note
import app.frames.core.AddonAddress
import app.frames.core.ConnectionCheckItem
import app.frames.core.FramesError
import app.frames.core.JellyfinError
import app.frames.core.JellyfinQuickConnect
import app.frames.core.RealDebridCredentials
import app.frames.core.RealDebridDeviceCode
import app.frames.core.RealDebridError
import app.frames.core.RecommendedAddon
import app.frames.core.UrlParts
import app.frames.core.Webtor
import app.frames.design.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private const val STEPS = 6

private fun stepLine(number: Int) = String.format(Locale.ROOT, "Einrichtung // Schritt %02d von %02d", number, STEPS)

/** Rahmen für Anmeldung und Einrichtung: mittige Spalte mit begrenzter Breite, rollt bei Bedarf. */
@Composable
private fun FormPage(width: Dp, top: Dp, content: @Composable ColumnScope.() -> Unit) {
    val insets = LocalPageInsets.current
    Box(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()), Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = width).fillMaxWidth().padding(horizontal = Signal.Page.horizontal).padding(top = top + insets.top, bottom = top + insets.bottom),
            Arrangement.spacedBy(Signal.pt(28)), content = content,
        )
    }
}

/** Setzt den Fokus am Fernseher auf die Haupttaste, sobald sie da ist. */
@Composable
fun rememberPrimaryFocus(key: Any? = Unit): Modifier {
    val requester = remember { FocusRequester() }
    if (Signal.isTv) {
        LaunchedEffect(key) {
            delay(250)
            runCatching { requester.requestFocus() }
        }
    }
    return Modifier.focusRequester(requester)
}

// MARK: Anmeldung

/** Anmeldung mit dem Stremio-Konto. Danach lädt Frames die dort installierten Addons. */
@Composable
fun LoginView() {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    fun submit() {
        if (!model.isBusy) model.scope.launch { model.login(email, password) }
    }
    FormPage(Signal.atLeast(480, 900) + Signal.Page.horizontal * 2, Signal.pt(if (Signal.isTv) 64 else 96)) {
        FramesWordmark(44, Modifier.padding(bottom = Signal.pt(if (Signal.isTv) 0 else 24)))
        Column(Modifier, Arrangement.spacedBy(Signal.pt(10))) {
            SignalEyebrow(stepLine(1))
            FittingText("Mit Stremio anmelden", signal(72, 700, tracking = -0.05), maxLines = 2)
            Text(
                "Frames lädt die Addons und die Bibliothek aus deinem Konto. Danach verbindest du Real-Debrid und Webtor für Torrents " +
                    "und prüfst alles mit einem Test.",
                signal(24, color = Signal.Palette.textSoft),
            )
        }
        Column(Modifier, Arrangement.spacedBy(Signal.pt(14))) {
            SignalField(email, { email = it }, "E-Mail", rememberPrimaryFocus(), type = KeyboardType.Email, action = ImeAction.Next)
            SignalField(password, { password = it }, "Passwort", secret = true, action = ImeAction.Go, onSubmit = ::submit)
        }
        model.errorMessage?.let { Text(it.uppercase(), signalMono(17, color = Signal.Palette.danger)) }
        SignalButton(if (model.isBusy) "ANMELDUNG LÄUFT" else "ANMELDEN", ::submit, Modifier.fillMaxWidth(), ButtonKind.PRIMARY, !model.isBusy)
        Text(
            "DEIN PASSWORT GEHT NUR AN STREMIO. FRAMES SPEICHERT ALLEIN DEN SITZUNGSSCHLÜSSEL, VERSCHLÜSSELT AUF DIESEM GERÄT.",
            signalMono(15, color = Signal.Palette.textMuted),
        )
    }
}

// MARK: Rahmen der Einrichtung

private enum class SetupStep(val number: Int, val title: String) {
    REAL_DEBRID(2, "Real-Debrid verbinden"), WEBTOR(3, "Webtor einrichten"), JELLYFIN(4, "Jellyfin verbinden"),
    ADDONS(5, "Addons prüfen"), CHECK(6, "Verbindung testen")
}

/**
 * Geführte Ersteinrichtung nach der Anmeldung. Jeder Schritt lässt sich überspringen und später
 * unter Einstellungen wieder öffnen.
 */
@Composable
fun SetupView() {
    val model = LocalAppModel.current
    var step by remember { mutableStateOf(SetupStep.REAL_DEBRID) }
    val isDone = when (step) {
        SetupStep.REAL_DEBRID -> model.isRealDebridConnected
        SetupStep.WEBTOR -> model.addons.any { Webtor.isWebtor(it) && Webtor.isSignedIn(it) }
        SetupStep.JELLYFIN -> model.jellyfin != null
        else -> true
    }
    val previous = SetupStep.entries.getOrNull(step.ordinal - 1)
    val next = SetupStep.entries.getOrNull(step.ordinal + 1)
    androidx.activity.compose.BackHandler(previous != null) { previous?.let { step = it } }
    FormPage(Signal.atLeast(560, 1100) + Signal.Page.horizontal * 2, Signal.pt(if (Signal.isTv) 56 else 72)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FramesWordmark(36)
            Push()
            // Ein Strich je Schritt: erledigt, aktuell, offen.
            Row(Modifier.semantics { contentDescription = "Schritt ${step.number} von $STEPS" }, Arrangement.spacedBy(Signal.pt(8))) {
                for (number in 1..STEPS) {
                    val width by animateDpAsState(Signal.pt(if (number == step.number) 44 else 22), Signal.Motion.select(), label = "schritt")
                    Box(Modifier.size(width, 4.dp).background(if (number <= step.number) Signal.Palette.accent else Signal.Palette.line, CircleShape))
                }
            }
        }
        AnimatedContent(
            step, label = "schritt",
            transitionSpec = { (fadeIn(Signal.Motion.sheet()) + slideInHorizontally(Signal.Motion.sheet()) { it / 8 }) togetherWith fadeOut(Signal.Motion.fade()) },
        ) { shown ->
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(Signal.pt(28))) {
                Column(Modifier, Arrangement.spacedBy(Signal.pt(10))) {
                    SignalEyebrow(stepLine(shown.number))
                    FittingText(shown.title, signal(64, 700, tracking = -0.04), maxLines = 2)
                }
                Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(Signal.pt(22))) {
                    when (shown) {
                        SetupStep.REAL_DEBRID -> RealDebridStep()
                        SetupStep.WEBTOR -> WebtorStep()
                        SetupStep.JELLYFIN -> JellyfinStep()
                        SetupStep.ADDONS -> AddonsStep()
                        SetupStep.CHECK -> CheckStep()
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = Signal.pt(12)), Arrangement.spacedBy(Signal.pt(14))) {
            if (previous != null) SignalButton("ZURÜCK", { step = previous })
            Push()
            if (next != null) {
                // Eine Taste genügt: Solange nichts verbunden ist, heißt sie „Überspringen“.
                SignalButton(if (isDone) "WEITER" else "ÜBERSPRINGEN", { step = next }, kind = if (isDone) ButtonKind.PRIMARY else ButtonKind.SECONDARY)
            } else {
                SignalButton("FERTIG · LOS GEHT'S", model::finishSetup, rememberPrimaryFocus(), ButtonKind.PRIMARY)
            }
        }
    }
}

// MARK: Gemeinsame Teile

@Composable
private fun SetupText(text: String) = Text(text, signal(22, color = Signal.Palette.textSoft))

/** Zeile mit Punkt und Zustand, etwa „VERBUNDEN · FRAMES · PREMIUM NOCH 87 TAGE“. */
@Composable
private fun StatusLine(text: String, isError: Boolean = false) {
    val color = if (isError) Signal.Palette.danger else Signal.Palette.accent
    Row(Modifier, Arrangement.spacedBy(Signal.pt(10)), Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).background(color, CircleShape))
        Text(text.uppercase(), signalMono(16, 700, color))
    }
}

@Composable
private fun SetupPanel(active: Boolean = true, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().signalPanel(active).padding(Signal.pt(26)), Arrangement.spacedBy(Signal.pt(16)), content = content)

@Composable
private fun Waiting() = Row(Modifier, Arrangement.spacedBy(Signal.pt(12)), Alignment.CenterVertically) {
    SignalSpinner(Signal.atLeast(16, 28))
    Text("WARTET AUF BESTÄTIGUNG", signalMono(15, color = Signal.Palette.textMuted), maxLines = 1)
}

/** Feld und Taste, nebeneinander oder auf dem Handy untereinander. */
@Composable
fun FieldWithButton(field: @Composable (Modifier) -> Unit, button: @Composable () -> Unit) = androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    if (maxWidth >= 480.dp) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(Signal.pt(14)), Alignment.CenterVertically) {
            field(Modifier.weight(1f))
            button()
        }
    } else {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(Signal.pt(20))) {
            field(Modifier.fillMaxWidth())
            button()
        }
    }
}

/** QR-Code, damit man eine Adresse am Fernseher mit dem Handy öffnen kann. */
@Composable
fun QrCode(text: String, size: Dp, label: String) {
    val image = remember(text) {
        val hints = mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        val pixels = IntArray(matrix.width * matrix.height) { if (matrix.get(it % matrix.width, it / matrix.width)) -0x1000000 else -1 }
        Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    Box(Modifier.background(Color.White, RoundedCornerShape(8.dp)).padding(Signal.atLeast(12, 24))) {
        Image(image, label, Modifier.size(size), filterQuality = FilterQuality.None)
    }
}

/** Öffnet eine Adresse im Browser oder in der passenden App. */
fun openInBrowser(context: android.content.Context, url: String): Boolean =
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

// MARK: Schritt 2: Real-Debrid

@Composable
private fun RealDebridStep() {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var code by remember { mutableStateOf<RealDebridDeviceCode?>(null) }
    var isRequesting by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Note?>(null) }
    var showsToken by remember { mutableStateOf(false) }
    var token by remember { mutableStateOf("") }

    // Fragt im vorgegebenen Abstand nach, bis der Code bestätigt oder abgelaufen ist.
    LaunchedEffect(code) {
        val current = code ?: return@LaunchedEffect
        while (true) {
            delay((current.intervalSeconds * 1000).toLong())
            try {
                model.connectRealDebrid(model.realDebridAuth.poll(current))
                code = null
                message = null
                return@LaunchedEffect
            } catch (_: RealDebridError.AuthorizationPending) {
            } catch (_: FramesError.Network) {
                // Ein Aussetzer im WLAN beendet das Warten nicht.
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                code = null
                message = Note(AppModel.describe(error), true)
                return@LaunchedEffect
            }
        }
    }
    fun run(block: suspend () -> Unit) {
        isRequesting = true
        message = null
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = Note(AppModel.describe(error), true)
            }
            isRequesting = false
        }
    }
    fun useToken() {
        if (!RealDebridCredentials.looksLikeApiToken(token)) {
            message = Note("Das sieht nicht nach einem API-Schlüssel aus. Er steht auf real-debrid.com/apitoken.", true)
            return
        }
        run {
            model.connectRealDebrid(RealDebridCredentials.apiToken(token))
            token = ""
            showsToken = false
        }
    }

    SetupText(
        "Real-Debrid holt Torrents auf seinen eigenen Servern und gibt Frames einen normalen Link zur Datei. Auf deinem Gerät läuft kein Torrent. " +
            "Mit Real-Debrid spielt Frames auch Torrents aus Addons wie Torrentio ab, ohne dass dein Schlüssel in einer Addon-Adresse landet.",
    )
    val waiting = code
    if (model.isRealDebridConnected) {
        SetupPanel {
            val user = model.realDebridUser
            val days = user?.premiumDaysLeft()
            StatusLine(
                listOfNotNull("Verbunden", user?.username, if (days != null) "Premium noch $days Tage" else if (user?.isPremium == false) "kein Premium" else null)
                    .joinToString(" · "),
            )
            SignalButton("TRENNEN", { model.disconnectRealDebrid(); message = null })
        }
    } else if (waiting != null) {
        SetupPanel {
            SideBySide(Modifier.fillMaxWidth(), Signal.pt(40), Signal.pt(20), {
                Column(Modifier, Arrangement.spacedBy(Signal.pt(14))) {
                    val address = waiting.verificationUrl.substringAfter("://")
                    Text("ÖFFNE $address UND GIB EIN:", signalMono(16, 700, Signal.Palette.textMuted))
                    FittingText(waiting.userCode, signalMono(64, 700, Signal.Palette.accent, 0.1))
                    Waiting()
                    SignalFlow(spacing = Signal.Control.spacing) {
                        if (!Signal.isTv) SignalButton("SEITE ÖFFNEN", { openInBrowser(context, waiting.verificationUrl) })
                        SignalButton("ABBRECHEN", { code = null }, rememberPrimaryFocus())
                    }
                }
            }, { if (Signal.isTv) QrCode(waiting.verificationUrl, Signal.pt(220), "QR-Code für real-debrid.com") })
        }
    } else {
        SignalButton(
            if (isRequesting && !showsToken) "CODE WIRD ANGEFORDERT" else "MIT CODE VERBINDEN", { run { code = model.realDebridAuth.requestDeviceCode() } },
            rememberPrimaryFocus(), ButtonKind.PRIMARY, !isRequesting,
        )
        // Am Fernseher ist Abtippen mühsam, dort reicht der Code.
        if (!Signal.isTv) {
            if (showsToken) {
                FieldWithButton({ SignalField(token, { value -> token = value }, "API-Schlüssel von real-debrid.com/apitoken", it, true, true, onSubmit = ::useToken) }) {
                    SignalButton("PRÜFEN", ::useToken, kind = ButtonKind.PRIMARY, enabled = token.isNotBlank() && !isRequesting)
                }
            } else {
                SignalButton("ODER API-SCHLÜSSEL EINFÜGEN", { showsToken = true })
            }
        }
    }
    message?.let { StatusLine(it.text, it.isError) }
}

// MARK: Schritt 3: Webtor

@Composable
private fun WebtorStep() {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var isInstalling by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Note?>(null) }
    val webtor = model.addons.firstOrNull(Webtor::isWebtor)
    fun install() {
        if (isInstalling) return
        val parts = AddonAddress.normalize(address)?.let(UrlParts::parse)
        if (parts != null && parts.host.endsWith("webtor.io") && "/token/" !in parts.path) {
            message = Note("Das ist die allgemeine Adresse. Nimm die persönliche aus deinem Webtor-Profil.", true)
            return
        }
        isInstalling = true
        message = null
        scope.launch {
            val result = model.installAddon(address)
            if (!result.isError) address = ""
            message = result
            isInstalling = false
        }
    }
    SetupText(
        "Webtor ist WebTorrent in der Cloud: Es lädt Torrents auf seinen Servern und streamt die Datei zu Frames. Auf deinem Gerät läuft auch hier kein Torrent. " +
            "Webtor ist optional und ergänzt Real-Debrid. Was Webtor selbst ausliefert, braucht einen bezahlten Webtor-Tarif.",
    )
    if (webtor != null && Webtor.isSignedIn(webtor)) {
        SetupPanel { StatusLine("Verbunden · Addon im Stremio-Konto") }
        return
    }
    if (webtor != null) StatusLine("Installiert, aber ohne persönliche Adresse", true)
    SideBySide(Modifier.fillMaxWidth(), Signal.pt(32), leading = {
        Column(Modifier, Arrangement.spacedBy(Signal.pt(10))) {
            val steps = listOf(
                "Auf webtor.io anmelden", "Im Profil unter Stremio „Generate addon URL“ wählen",
                // Am Fernseher tippt niemand so eine Adresse ab. Das Addon liegt im Konto, also geht es am Handy bequemer.
                if (Signal.isTv) "Die Adresse am Handy in Frames oder Stremio einfügen: sie gilt dann auch hier" else "Die Adresse kopieren und hier einfügen",
            )
            steps.forEachIndexed { index, text ->
                Row(Modifier, Arrangement.spacedBy(Signal.pt(14)), Alignment.CenterVertically) {
                    Text(String.format(Locale.ROOT, "%02d", index + 1), signalMono(16, 700, Signal.Palette.accent))
                    Text(text, signal(21))
                }
            }
            Text("DIE ADRESSE GILT NUR FÜR DEIN KONTO. BEHANDLE SIE WIE EIN PASSWORT.", signalMono(14, color = Signal.Palette.textMuted), Modifier.padding(top = Signal.pt(6)))
        }
    }, trailing = { if (Signal.isTv) QrCode("https://webtor.io", Signal.pt(180), "QR-Code für webtor.io") })
    FieldWithButton({ SignalField(address, { value -> address = value }, "https://webtor.io/token/…/manifest.json", it, true, type = KeyboardType.Uri, onSubmit = ::install) }) {
        SignalButton(if (isInstalling) "WIRD GEPRÜFT" else "PRÜFEN & HINZUFÜGEN", ::install, kind = ButtonKind.PRIMARY, enabled = !isInstalling && address.isNotBlank())
    }
    message?.let { StatusLine(it.text, it.isError) }
}

// MARK: Schritt 4: Jellyfin

/**
 * Der eigene Medienserver als dritte Quelle. Adresse eingeben, dann Quick Connect (Code in einer
 * angemeldeten Jellyfin-App bestätigen) oder Benutzername und Passwort.
 */
@Composable
private fun JellyfinStep() {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var serverName by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf<JellyfinQuickConnect?>(null) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showsPassword by remember { mutableStateOf(false) }
    var isWorking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Note?>(null) }

    fun describe(error: Exception) = if (error is FramesError.Network) JellyfinError.NotJellyfin().message.orEmpty() else AppModel.describe(error)
    fun run(block: suspend () -> Unit) {
        if (isWorking) return
        isWorking = true
        message = null
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = Note(describe(error), true)
            }
            isWorking = false
        }
    }
    fun find() {
        val auth = model.jellyfinAuth(address)
        if (auth == null) message = Note("Das ist keine Adresse. Gib Rechnername oder IP mit Port ein, etwa 192.168.1.20:8096.", true)
        else run { serverName = auth.publicInfo().serverName }
    }
    fun signIn() {
        val auth = model.jellyfinAuth(address) ?: return
        run {
            model.connectJellyfin(auth.signIn(username, password))
            password = ""
        }
    }
    LaunchedEffect(code) {
        val current = code ?: return@LaunchedEffect
        val auth = model.jellyfinAuth(address) ?: return@LaunchedEffect
        while (true) {
            delay(2000)
            try {
                val server = auth.pollQuickConnect(current)
                code = null
                model.connectJellyfin(server)
                return@LaunchedEffect
            } catch (_: JellyfinError.QuickConnectPending) {
            } catch (_: FramesError.Network) {
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                code = null
                message = Note(describe(error), true)
                return@LaunchedEffect
            }
        }
    }

    SetupText(
        "Hast du einen eigenen Jellyfin-Server, holt Frames deine Filme und Serien direkt von dort: „Weiter ansehen“ und Neues erscheinen auf Home, " +
            "und bei jedem Titel steht deine eigene Datei ganz oben in der Quellenliste. Optional.",
    )
    val server = model.jellyfin
    val waiting = code
    when {
        server != null -> SetupPanel {
            StatusLine("Verbunden · ${server.serverName} · ${server.userName}")
            Text(server.url.uppercase(), signalMono(15, color = Signal.Palette.textMuted))
            SignalButton("TRENNEN", { model.disconnectJellyfin(); serverName = null; message = null })
        }
        waiting != null -> SetupPanel {
            Text("ÖFFNE JELLYFIN AUF HANDY ODER COMPUTER › PROFIL › QUICK CONNECT UND GIB EIN:", signalMono(16, 700, Signal.Palette.textMuted))
            FittingText(waiting.code, signalMono(64, 700, Signal.Palette.accent, 0.12))
            Waiting()
            SignalButton("ABBRECHEN", { code = null }, rememberPrimaryFocus())
        }
        serverName != null -> SetupPanel(false) {
            StatusLine("Gefunden · $serverName")
            SignalButton(
                if (isWorking && !showsPassword) "CODE WIRD ANGEFORDERT" else "MIT QUICK CONNECT ANMELDEN",
                { model.jellyfinAuth(address)?.let { auth -> run { code = auth.initiateQuickConnect() } } }, rememberPrimaryFocus(), ButtonKind.PRIMARY, !isWorking,
            )
            if (showsPassword) {
                SignalField(username, { username = it }, "Benutzername", mono = true, action = ImeAction.Next)
                SignalField(password, { password = it }, "Passwort", mono = true, secret = true, action = ImeAction.Go, onSubmit = ::signIn)
                SignalButton("ANMELDEN", ::signIn, kind = ButtonKind.PRIMARY, enabled = !isWorking && username.isNotEmpty())
            } else {
                SignalButton("ODER MIT PASSWORT", { showsPassword = true })
            }
            SignalButton("ANDERE ADRESSE", { serverName = null; message = null })
        }
        else -> {
            FieldWithButton({ SignalField(address, { value -> address = value }, "Adresse deines Jellyfin-Servers", it, true, type = KeyboardType.Uri, onSubmit = ::find) }) {
                SignalButton(if (isWorking) "WIRD GESUCHT" else "SERVER SUCHEN", ::find, kind = ButtonKind.PRIMARY, enabled = !isWorking && address.isNotBlank())
            }
            Text("ZUM BEISPIEL 192.168.1.20:8096 ODER HTTPS://JELLYFIN.DEINE-DOMAIN.DE", signalMono(14, color = Signal.Palette.textMuted))
        }
    }
    message?.let { StatusLine(it.text, it.isError) }
}

// MARK: Schritt 5: Addons

@Composable
private fun AddonsStep() {
    val model = LocalAppModel.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var isInstalling by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Note?>(null) }
    val streaming = model.addons.count { addon -> addon.manifest.resources.any { it.name == "stream" } }
    val hasTorrentio = model.addons.any { "torrentio" in UrlParts.parse(it.transportUrl)?.host.orEmpty() }
    LaunchedEffect(Unit) { if (model.addons.isEmpty()) model.refresh() }
    fun install(text: String) {
        if (isInstalling) return
        isInstalling = true
        message = null
        scope.launch {
            val result = model.installAddon(text)
            if (!result.isError && text == address) address = ""
            message = result
            isInstalling = false
        }
    }
    SetupText(
        "Addons liefern Kataloge und Quellen. Sie liegen in deinem Stremio-Konto und gelten damit auf allen Geräten. " +
            "Für Streams braucht es mindestens ein Addon, das Quellen liefert.",
    )
    if (model.isRealDebridConnected && !hasTorrentio) {
        SetupPanel {
            SignalEyebrow("Vorschlag")
            Text("Torrentio", signal(30, 600))
            Text("Liefert Torrents zu Filmen und Serien. Frames holt sie über dein Real-Debrid ab, ohne Schlüssel in der Addon-Adresse.", signal(20, color = Signal.Palette.textSoft))
            SignalButton(
                if (isInstalling) "WIRD HINZUGEFÜGT" else "TORRENTIO HINZUFÜGEN", { install(RecommendedAddon.TORRENTIO) }, rememberPrimaryFocus(), ButtonKind.PRIMARY, !isInstalling,
            )
        }
    }
    Column(Modifier, Arrangement.spacedBy(Signal.pt(10))) {
        SignalRule("Im Konto", "$streaming MIT STREAMS · ${model.addons.size} GESAMT", trailingColor = if (streaming == 0) Signal.Palette.danger else Signal.Palette.textMuted)
        if (model.addons.isEmpty()) SignalNotice(if (model.isBusy) "Addons werden geladen" else "Keine Addons", isLoading = model.isBusy)
        model.addons.forEach { AddonRow(it) }
    }
    FieldWithButton({ SignalField(address, { value -> address = value }, "Weitere Addon-Adresse …/manifest.json", it, true, type = KeyboardType.Uri, onSubmit = { install(address) }) }) {
        SignalButton("HINZUFÜGEN", { install(address) }, enabled = !isInstalling && address.isNotBlank())
    }
    message?.let { StatusLine(it.text, it.isError) }
}

// MARK: Schritt 6: Verbindungstest

@Composable
private fun CheckStep() {
    val model = LocalAppModel.current
    var items by remember { mutableStateOf<List<ConnectionCheckItem>>(emptyList()) }
    var isRunning by remember { mutableStateOf(true) }
    var run by remember { mutableIntStateOf(0) }
    LaunchedEffect(run) {
        isRunning = true
        items = emptyList()
        val check = model.connectionCheck
        val (stremio, addons) = check.stremio(model.session?.authKey)
        items = items + stremio
        val list = addons.ifEmpty { model.addons }
        items = items + check.addons(list)
        items = items + check.realDebrid(model.realDebrid)
        items = items + check.webtor(list)
        items = items + jellyfinCheck(model)
        items = items + check.sources(list, model.isRealDebridConnected)
        isRunning = false
    }
    SetupText("Frames prüft jetzt jede Verbindung und fragt zum Schluss echte Quellen für einen bekannten Film ab.")
    val titles = listOf("Stremio-Konto", "Stream-Addons", "Real-Debrid", "Webtor (WebTorrent in der Cloud)", "Jellyfin", "Testabfrage „Inception“")
    Column(Modifier, Arrangement.spacedBy(Signal.pt(10))) {
        titles.forEachIndexed { index, title ->
            val active = isRunning && index == items.size
            CheckRow(items.getOrNull(index) ?: ConnectionCheckItem(title, title, if (active) "Wird geprüft" else "Wartet", ConnectionCheckItem.State.SKIPPED), active)
        }
    }
    if (!isRunning) {
        val failed = items.count { it.state == ConnectionCheckItem.State.FAILED }
        val warnings = items.count { it.state == ConnectionCheckItem.State.WARNING }
        val summary = when {
            failed > 0 -> "$failed ${if (failed == 1) "Prüfung" else "Prüfungen"} fehlgeschlagen · du kannst trotzdem starten und es später unter Einstellungen erneut testen"
            warnings > 0 -> "Alles verbunden, $warnings ${if (warnings == 1) "Hinweis" else "Hinweise"}"
            else -> "Alles verbunden. Viel Spaß mit Frames."
        }
        Text(summary.uppercase(), signalMono(16, 700, if (failed > 0) Signal.Palette.danger else Signal.Palette.accent))
        SignalButton("ERNEUT TESTEN", { run += 1 })
    }
}

/** Jellyfin ist optional: ohne Server „übersprungen“, sonst eine kleine Anfrage an die Bibliothek. */
private suspend fun jellyfinCheck(model: AppModel): ConnectionCheckItem {
    fun item(detail: String, state: ConnectionCheckItem.State) = ConnectionCheckItem("jellyfin", "Jellyfin", detail, state)
    val client = model.jellyfinClient ?: return item("Nicht verbunden, optional", ConnectionCheckItem.State.SKIPPED)
    return try {
        item("${client.server.serverName} erreichbar · ${client.resume(5).size} angefangen", ConnectionCheckItem.State.OK)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        item(AppModel.describe(error), ConnectionCheckItem.State.FAILED)
    }
}

@Composable
private fun CheckRow(item: ConnectionCheckItem, isRunning: Boolean) {
    val (symbol, color) = when (item.state) {
        ConnectionCheckItem.State.OK -> "✓" to Signal.Palette.accent
        ConnectionCheckItem.State.WARNING -> "!" to hex(0xF2C14E)
        ConnectionCheckItem.State.FAILED -> "✕" to Signal.Palette.danger
        ConnectionCheckItem.State.SKIPPED -> "–" to Signal.Palette.textMuted
    }
    Row(
        Modifier.fillMaxWidth().signalPanel(item.state == ConnectionCheckItem.State.OK).heightIn(min = Signal.atLeast(56, 88))
            .padding(horizontal = Signal.pt(24), vertical = Signal.pt(14)),
        Arrangement.spacedBy(Signal.pt(20)), Alignment.CenterVertically,
    ) {
        Box(Modifier.width(Signal.atLeast(24, 44)), Alignment.Center) {
            if (isRunning) SignalSpinner(Signal.atLeast(18, 32)) else Text(symbol, signalMono(22, 700, color))
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(Signal.pt(4))) {
            Text(item.title, signal(24, 600))
            Text(item.detail.uppercase(), signalMono(15, color = if (item.state == ConnectionCheckItem.State.FAILED) Signal.Palette.danger else Signal.Palette.textMuted))
        }
    }
}
