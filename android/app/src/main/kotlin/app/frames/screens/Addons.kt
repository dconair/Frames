package app.frames.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.frames.LocalAppModel
import app.frames.Note
import app.frames.core.InstalledAddon
import app.frames.core.Webtor
import app.frames.design.*
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Die im Stremio-Konto installierten Addons. Neue lassen sich über ihre Adresse hinzufügen,
 * etwa das persönliche Webtor-Addon. Entfernt wird weiterhin in Stremio.
 */
@Composable
fun AddonsView() {
    val model = LocalAppModel.current
    val insets = LocalPageInsets.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<Note?>(null) }
    var isInstalling by remember { mutableStateOf(false) }
    fun submit() {
        if (isInstalling) return
        isInstalling = true
        note = null
        scope.launch {
            val result = model.installAddon(address)
            if (!result.isError) address = ""
            note = result
            isInstalling = false
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(Signal.Page.horizontal, Signal.Page.top + insets.top, Signal.Page.horizontal, Signal.Page.bottom + insets.bottom),
        verticalArrangement = Arrangement.spacedBy(Signal.pt(10)),
    ) {
        item("kopf") {
            Box(Modifier.padding(bottom = Signal.pt(22))) {
                SideBySide(Modifier.fillMaxWidth(), Signal.pt(24), leading = { SignalPageHeader("Synchron mit deinem Stremio-Konto", "Addons") }, trailing = {
                    SignalButton(if (model.isBusy) "LÄDT" else "NEU LADEN", { scope.launch { model.refresh() } }, enabled = !model.isBusy)
                })
            }
        }
        item("zahl") { SignalRule("Installiert", String.format(Locale.ROOT, "%02d", model.addons.size), Modifier.padding(bottom = Signal.pt(6))) }
        if (model.addons.isEmpty()) {
            item("leer") {
                SignalNotice(
                    if (model.isBusy) "Addons werden geladen" else "Keine Addons",
                    if (model.isBusy) null else model.errorMessage ?: "Installiere Addons in Stremio, dann erscheinen sie hier.", model.isBusy,
                )
            }
        }
        items(model.addons, { it.id }) { AddonRow(it, focusable = true) }
        item("hinzu") {
            Column(Modifier.padding(top = Signal.pt(28)), Arrangement.spacedBy(Signal.pt(14))) {
                model.errorMessage?.takeIf { model.addons.isNotEmpty() }?.let { Text(it.uppercase(), signalMono(15, color = Signal.Palette.danger)) }
                SignalRule("Addon hinzufügen")
                Text(
                    if (Signal.isTv) {
                        "Am bequemsten geht es am Handy: Was du dort in Frames oder Stremio hinzufügst, gilt nach „Neu laden“ auch hier. " +
                            "Du kannst die Adresse aber auch direkt eintippen."
                    } else {
                        "Füge die Adresse des Addons ein. Für Webtor: auf webtor.io anmelden, im Profil unter Stremio „Generate addon URL“ wählen und die Adresse " +
                            "hierher kopieren. Sie gilt nur für dein Konto, also behandle sie wie ein Passwort. Das Addon landet in deinem Stremio-Konto und gilt damit auf allen Geräten."
                    },
                    signal(21, color = Signal.Palette.textSoft),
                )
                FieldWithButton({ SignalField(address, { value -> address = value }, "https://…/manifest.json", it, true, type = KeyboardType.Uri, onSubmit = ::submit) }) {
                    SignalButton(if (isInstalling) "WIRD GEPRÜFT" else "HINZUFÜGEN", ::submit, kind = ButtonKind.PRIMARY, enabled = !isInstalling && address.isNotBlank())
                }
                note?.let { Text(it.text.uppercase(), signalMono(15, color = if (it.isError) Signal.Palette.danger else Signal.Palette.accent)) }
            }
        }
    }
}

/** `focusable`: am Fernseher muss jede Zeile den Fokus nehmen können, sonst lässt sich die Liste nicht rollen. */
@Composable
fun AddonRow(addon: InstalledAddon, focusable: Boolean = false) {
    if (focusable && Signal.isTv) SignalCard({}, radius = 8.dp, grows = false) { AddonFace(addon) } else AddonFace(addon)
}

@Composable
private fun AddonFace(addon: InstalledAddon) {
    val name = addon.manifest.name
    val initials = name.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        .let { words -> if (words.size >= 2) words[0].take(1) + words[1].take(1) else name.take(2) }.uppercase()
    // Feste Farbe je Addon, unabhängig von der Reihenfolge.
    val tints = listOf(Signal.Palette.accent, hex(0x8A7BFF), Signal.Palette.text, hex(0xE59A62), hex(0x17BEBB), hex(0xF2C14E), Signal.Palette.sound)
    val tint = tints[addon.manifest.id.codePoints().toArray().fold(0) { sum, char -> (sum + char) % 9973 } % tints.size]
    // Webtor ohne persönliche Adresse und andere Addons, die noch eingerichtet werden wollen, liefern nichts.
    val (status, color) = when {
        !addon.isReachable -> "NICHT ERREICHBAR" to Signal.Palette.textMuted
        addon.manifest.needsConfiguration || (Webtor.isWebtor(addon) && !Webtor.isSignedIn(addon)) -> "EINRICHTUNG FEHLT" to Signal.Palette.danger
        else -> "AKTIV" to Signal.Palette.accent
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val roomy = maxWidth >= 620.dp || Signal.isTv
        Row(
            Modifier.fillMaxWidth().signalPanel().heightIn(min = Signal.atLeast(56, 92)).padding(horizontal = Signal.pt(24)),
            Arrangement.spacedBy(Signal.pt(20)), Alignment.CenterVertically,
        ) {
            Box(Modifier.size(Signal.atLeast(36, 52)).background(tint, RoundedCornerShape(6.dp)), Alignment.Center) {
                Text(initials, signalMono(20, 700, Signal.Palette.background), maxLines = 1)
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(Signal.pt(4))) {
                Text(name, signal(26, 600), maxLines = 1)
                Text("v${addon.manifest.version}${if (addon.isOfficial) " · OFFIZIELL" else ""}", signalMono(15, color = Signal.Palette.textMuted), maxLines = 1)
            }
            if (roomy) {
                Row(Modifier, Arrangement.spacedBy(Signal.pt(8))) {
                    for (capability in addon.capabilities) {
                        val label = when (capability) {
                            "catalog" -> "KATALOG"
                            "meta" -> "META"
                            "stream" -> "STREAMS"
                            "subtitles" -> "UNTERTITEL"
                            "addon_catalog" -> continue
                            else -> capability.uppercase()
                        }
                        SignalBadge(label)
                    }
                }
            }
            Row(Modifier, Arrangement.spacedBy(Signal.pt(8)), Alignment.CenterVertically) {
                Box(Modifier.size(Signal.atLeast(8, 12)).background(color, CircleShape))
                Text(status, signalMono(15, color = color), maxLines = 1)
            }
        }
    }
}
