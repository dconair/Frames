package app.frames.xray

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.frames.LocalAppModel
import app.frames.core.CastService
import app.frames.core.HttpTransport
import app.frames.core.SoundtrackService
import app.frames.core.SpotifyClient
import app.frames.core.SpotifyDestination
import app.frames.core.XRayPerson
import app.frames.core.XRayRequest
import app.frames.core.XRaySoundtrack
import app.frames.core.XRayTrack
import app.frames.design.*
import app.frames.player.PlayerPanel
import app.frames.quietly
import app.frames.screens.LocalSpotify
import app.frames.screens.QrCode
import app.frames.screens.openInBrowser
import app.frames.screens.rememberPrimaryFocus
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Lädt Besetzung und Musik für das X-Ray, sobald der Player startet. Beides kommt unabhängig voneinander,
 * damit die Besetzung nicht auf MusicBrainz wartet, das nur eine Anfrage pro Sekunde erlaubt.
 */
class XRayModel(http: HttpTransport) {
    private val castService = CastService(http)
    private val soundtrackService = SoundtrackService(http)
    private var request: XRayRequest? = null

    /** `null`, solange geladen wird. */
    var cast by mutableStateOf<List<XRayPerson>?>(null)
        private set
    var soundtracks by mutableStateOf<List<XRaySoundtrack>?>(null)
        private set

    /** MusicBrainz war nicht erreichbar oder hat abgewiesen. Dann gibt es „erneut versuchen“. */
    var musicFailed by mutableStateOf(false)
        private set

    val trackCount: Int get() = soundtracks.orEmpty().sumOf { it.tracks.size }
    val isEmpty: Boolean get() = cast?.isEmpty() == true && soundtracks?.isEmpty() == true && !musicFailed

    /** Startet im selben Player die nächste Folge, ersetzt ein neuer Auftrag den alten: die Gäste wechseln je Folge. */
    suspend fun load(request: XRayRequest) = coroutineScope {
        val sameTitle = this@XRayModel.request?.metaId == request.metaId
        this@XRayModel.request = request
        cast = null
        launch {
            // Direkt beim Start der Wiedergabe ist die Leitung am vollsten, daher ein zweiter Anlauf.
            cast = quietly { castService.cast(request) }.orEmpty().ifEmpty {
                delay(8000)
                quietly { castService.cast(request) }.orEmpty()
            }
        }
        // Der Soundtrack gehört zum Titel, nicht zur Folge.
        if (!sameTitle || soundtracks == null) loadMusic()
    }

    suspend fun loadMusic() {
        val request = request ?: return
        soundtracks = null
        musicFailed = false
        val found = quietly { soundtrackService.soundtracks(request) }
        musicFailed = found == null
        soundtracks = found.orEmpty()
    }
}

/** Das X-Ray im Player: Besetzung mit Fotos und Rollen, daneben die Musik mit dem Weg zu Spotify. */
@Composable
fun XRayPanel(model: XRayModel, title: String, onClose: () -> Unit) {
    val spotify = LocalSpotify.current
    val scope = LocalAppModel.current.scope
    val context = LocalContext.current
    var showsMusic by remember { mutableStateOf(false) }
    var qrTrack by remember { mutableStateOf<XRayTrack?>(null) }
    fun count(value: Int) = if (value > 0) "  $value" else ""

    PlayerPanel(Signal.atLeast(330, 780), "X-Ray // $title", onClose, header = {
        SignalSegments(
            listOf(false to "BESETZUNG${count(model.cast.orEmpty().size)}", true to "MUSIK${count(model.trackCount)}"), showsMusic, onSelect = { showsMusic = it },
        )
    }, overlay = {
        qrTrack?.let { track -> QrCard(track) { qrTrack = null } }
    }) {
        if (showsMusic) {
            MusicList(model, { scope.launch { model.loadMusic() } }) { track ->
                when {
                    !SpotifyAccount.supportsLogin -> qrTrack = track
                    spotify.isConnected -> scope.launch { spotify.save(track) }
                    else -> openInBrowser(context, SpotifyClient.searchLink(track.title, track.artist))
                }
            }
        } else {
            CastList(model)
        }
    }
}

@Composable
private fun Footnote(text: String) = Text(text, signalMono(13, color = Signal.Palette.textMuted), Modifier.padding(top = Signal.pt(10)))

@Composable
private fun CastList(model: XRayModel) {
    val cast = model.cast
    if (cast == null) return SignalNotice("Lädt Besetzung", isLoading = true)
    if (cast.isEmpty()) return SignalNotice("Keine Besetzung", "Zu diesem Titel gibt es keine Angaben.")
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = Signal.pt(10)), verticalArrangement = Arrangement.spacedBy(Signal.pt(10))) {
        items(cast, { it.name }) { person ->
            // Am Fernseher muss jede Zeile den Fokus nehmen können, sonst lässt sich die Liste nicht rollen.
            if (Signal.isTv) SignalCard({}, radius = 8.dp, grows = false) { PersonRow(person) } else PersonRow(person)
        }
        item { Footnote("BESETZUNG: TVMAZE.COM · CC BY-SA") }
    }
}

@Composable
private fun PersonRow(person: XRayPerson) = Row(
    Modifier.fillMaxWidth().signalPanel().padding(horizontal = Signal.pt(14), vertical = Signal.pt(10)), Arrangement.spacedBy(Signal.pt(18)), Alignment.CenterVertically,
) {
    Portrait(person.photo, person.name, Signal.atLeast(44, 84))
    Column(Modifier.weight(1f), Arrangement.spacedBy(Signal.pt(4))) {
        Text(person.name, signal(24, 600), maxLines = 1)
        person.character?.let { Text(it.uppercase(), signalMono(15, color = Signal.Palette.textSoft), maxLines = 1) }
    }
    if (person.isGuest) SignalBadge("Gast", BadgeKind.PICTURE)
}

@Composable
private fun MusicList(model: XRayModel, retry: () -> Unit, act: (XRayTrack) -> Unit) {
    val spotify = LocalSpotify.current
    val albums = model.soundtracks
    if (albums == null) return SignalNotice("Sucht Soundtrack", isLoading = true)
    if (model.musicFailed) {
        return Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            SignalNotice("MusicBrainz antwortet gerade nicht", "Der Dienst lässt nur wenige Anfragen zu.")
            SignalButton("ERNEUT VERSUCHEN", retry)
        }
    }
    if (albums.isEmpty()) return SignalNotice("Kein Soundtrack gefunden", "MusicBrainz kennt zu diesem Titel kein Soundtrack-Album.")
    val hint = when {
        !SpotifyAccount.supportsLogin -> "Song wählen, QR-Code mit dem Handy scannen, in Spotify öffnen."
        !spotify.isConnected -> "Mit Spotify verbinden (Einstellungen), dann landet ein Song mit einem Tipp in deiner Playlist „Frames“. Ohne Verbindung öffnet er Spotify."
        spotify.destination == SpotifyDestination.PLAYLIST -> "Song wählen: er landet in deiner Spotify-Playlist „Frames“."
        else -> "Song wählen: er landet in deinen Spotify-Lieblingssongs."
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = Signal.pt(10)), verticalArrangement = Arrangement.spacedBy(Signal.pt(10))) {
        item("hinweis") { Text(hint.uppercase(), signalMono(14, color = Signal.Palette.textMuted)) }
        for (album in albums) {
            item(album.id) {
                Row(Modifier.padding(top = Signal.pt(14)), Arrangement.spacedBy(Signal.pt(16)), Alignment.CenterVertically) {
                    Cover(album.cover, Signal.atLeast(56, 110))
                    Column(Modifier, Arrangement.spacedBy(Signal.pt(8))) {
                        Text(album.title, signal(22, 600), maxLines = 2)
                        Row(Modifier, Arrangement.spacedBy(Signal.pt(8))) {
                            if (album.isScore) SignalBadge("Score", BadgeKind.AUDIO)
                            album.year?.let { SignalBadge(it.toString()) }
                            SignalBadge("${album.tracks.size} Songs")
                        }
                    }
                }
            }
            items(album.tracks, { "${album.id}-${it.id}" }) { track ->
                LaunchedEffect(track.id) { spotify.lookUp(track) }
                // Mit Spotify-Verbindung das Cover des Albums, auf dem der Song ursprünglich erschien.
                TrackRow(track, spotify.matches[track.id]?.cover ?: album.cover, spotify.states[track.id], spotify) { act(track) }
            }
        }
        item("quelle") { Footnote("SOUNDTRACK DES TITELS, NICHT DER SZENE · MUSICBRAINZ.ORG") }
    }
}

@Composable
private fun TrackRow(track: XRayTrack, cover: String, state: SpotifyAccount.SaveState?, spotify: SpotifyAccount, onClick: () -> Unit) = SignalCard(
    onClick, radius = 8.dp, grows = false, enabled = state != SpotifyAccount.SaveState.Saving && state != SpotifyAccount.SaveState.Saved,
) {
    Row(
        Modifier.fillMaxWidth().signalPanel(state == SpotifyAccount.SaveState.Saved).heightIn(min = Signal.atLeast(52, 88))
            .padding(horizontal = Signal.pt(12), vertical = Signal.pt(10)),
        Arrangement.spacedBy(Signal.pt(16)), Alignment.CenterVertically,
    ) {
        Cover(cover, Signal.atLeast(40, 68))
        Column(Modifier.weight(1f), Arrangement.spacedBy(Signal.pt(4))) {
            Text(track.title, signal(22, 500), maxLines = 1)
            Text(listOfNotNull(track.artist.ifEmpty { null }, track.durationLabel).joinToString(" · ").uppercase(), signalMono(14, color = Signal.Palette.textMuted), maxLines = 1)
            if (state is SpotifyAccount.SaveState.Failed) Text(state.message, signal(16, color = Signal.Palette.danger))
        }
        val playlist = spotify.destination == SpotifyDestination.PLAYLIST
        when (state) {
            SpotifyAccount.SaveState.Saving -> SignalSpinner(Signal.atLeast(18, 32))
            SpotifyAccount.SaveState.Saved -> SignalBadge(if (playlist) "✓ In Frames" else "✓ Gespeichert", BadgeKind.RESOLUTION)
            SpotifyAccount.SaveState.NotFound -> SignalBadge("Nicht bei Spotify")
            else -> SignalBadge(
                if (!SpotifyAccount.supportsLogin) "QR · Spotify" else if (!spotify.isConnected) "↗ Spotify" else if (playlist) "+ Frames" else "+ Lieblingssongs", BadgeKind.AUDIO,
            )
        }
    }
}

@Composable
private fun QrCard(track: XRayTrack, onDone: () -> Unit) = Column(
    Modifier.fillMaxSize().background(Signal.Palette.background).padding(Signal.pt(36)),
    Arrangement.spacedBy(Signal.pt(18), Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    androidx.activity.compose.BackHandler(onBack = onDone)
    SignalEyebrow("Spotify // Mit dem Handy scannen")
    QrCode(SpotifyClient.searchLink(track.title, track.artist), Signal.pt(320), "QR-Code für ${track.title}")
    Text(track.title, signal(26, 600), align = TextAlign.Center)
    Text(track.artist.uppercase(), signalMono(16, color = Signal.Palette.textMuted), align = TextAlign.Center)
    SignalButton("FERTIG", onDone, rememberPrimaryFocus(), ButtonKind.PRIMARY)
}

/** Quadratisches Albumcover mit Notenzeichen, solange keins da ist. */
@Composable
private fun Cover(url: String?, size: Dp) {
    val shape = RoundedCornerShape(4.dp)
    ChainedImage(listOfNotNull(url), Modifier.size(size).clip(shape).background(Signal.Palette.panelActive).border(1.dp, Signal.Palette.border, shape), ImageSize.THUMB) {
        Text("♪", signal(size.value * 0.4f / Signal.scale, 700, Signal.Palette.textMuted))
    }
}

/** Rundes Foto mit Initialen, solange keins da ist. */
@Composable
private fun Portrait(url: String?, name: String, size: Dp) = ChainedImage(
    listOfNotNull(url), Modifier.size(size).clip(CircleShape).background(Signal.Palette.panelActive).border(1.dp, Signal.Palette.border, CircleShape), ImageSize.THUMB,
    alignment = Alignment.TopCenter,
) {
    Text(
        name.split(" ").filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1) }, signalMono(size.value * 0.32f / Signal.scale, 700, Signal.Palette.textMuted), maxLines = 1,
    )
}

/** Kleine Leiste über der Zeitleiste, solange pausiert ist: die ersten Gesichter und wie viel Musik es gibt. */
@Composable
fun XRayTeaser(model: XRayModel) {
    val cast = model.cast.orEmpty()
    if (cast.isEmpty()) return
    val cell = Signal.atLeast(64, 140)
    BoxWithConstraints {
        val room = ((maxWidth - Signal.pt(36)) / (cell + Signal.pt(18))).toInt().coerceIn(1, 5)
        Column(
            Modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(10.dp)).padding(Signal.pt(18)), Arrangement.spacedBy(Signal.pt(12)),
        ) {
            SignalEyebrow("X-Ray // ${cast.size} Personen${if (model.trackCount > 0) " · ${model.trackCount} Songs" else ""}")
            Row(Modifier, Arrangement.spacedBy(Signal.pt(18))) {
                for (person in cast.take(room)) {
                    Column(Modifier.width(cell), Arrangement.spacedBy(Signal.pt(8)), Alignment.CenterHorizontally) {
                        Portrait(person.photo, person.name, Signal.atLeast(40, 88))
                        Text(person.name, signal(16, 500), maxLines = 2, align = TextAlign.Center)
                        person.character?.let { Text(it.uppercase(), signalMono(12, color = Signal.Palette.textMuted), maxLines = 1, align = TextAlign.Center) }
                    }
                }
            }
        }
    }
}
