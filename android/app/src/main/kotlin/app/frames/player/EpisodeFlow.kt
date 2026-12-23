package app.frames.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.frames.AppModel
import app.frames.PlayerRoute
import app.frames.core.EpisodeRef
import app.frames.core.IntroSkipMode
import app.frames.core.MediaSegment
import app.frames.core.MediaSegments
import app.frames.core.Meta
import app.frames.core.PlaybackSettings
import app.frames.core.SegmentService
import app.frames.core.StreamOrigin
import app.frames.core.StreamRanker
import app.frames.core.Video
import app.frames.quietly
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Alles rund um Folgen im Player: Rückblick und Intro überspringen, die nächste Folge mit Countdown
 * und die Folgenliste zum Durchblättern.
 *
 * Die Zeitmarken kommen aus IntroDB und TheIntroDB (Serien mit IMDb-Nummer), aus AniSkip (Anime über Kitsu)
 * und sonst aus den Kapiteln der Datei, wenn die „Intro“, „Opening“ oder „Abspann“ heißen.
 */
class EpisodeFlow(
    private val scope: CoroutineScope,
    private val isPlaying: () -> Boolean,
    /** Startet eine Folge im laufenden Player. */
    private val onPlay: (PlayerRoute) -> Unit,
    /** Springt ans Ende eines Abschnitts, mit oder ohne Einblendung. */
    private val onSkip: (MediaSegment, Boolean) -> Unit,
) {
    sealed interface Card {
        /** Der Abspann läuft, die nächste Folge startet, wenn der Zähler null erreicht. */
        data class Counting(val remaining: Int) : Card

        /** Ohne Autoplay: die Karte steht, bis man sie wählt. */
        data object Waiting : Card

        /** Die Quelle der Folge wird gesucht. */
        data object Loading : Card

        /** Kein Addon liefert eine abspielbare Quelle für die Folge. */
        data object NoSource : Card
    }

    var meta by mutableStateOf<Meta?>(null)
        private set

    /** Rückblick oder Intro, in dem die Wiedergabe gerade steht. */
    var activeSkip by mutableStateOf<MediaSegment?>(null)
        private set

    /** Sekunden bis zum automatischen Sprung. `null` ohne Countdown. */
    var skipRemaining by mutableStateOf<Int?>(null)
        private set
    var skipTotal = 1
        private set

    /** Die Folge nach der laufenden. */
    var next by mutableStateOf<Video?>(null)
        private set

    /** Die Karte unten rechts. `null`, solange der Abspann nicht läuft oder sie weggeklickt wurde. */
    var card by mutableStateOf<Card?>(null)
        private set

    /** Die Folge, um die es auf der Karte geht: die nächste oder die in der Liste gewählte. */
    var cardVideo by mutableStateOf<Video?>(null)
        private set

    private var model: AppModel? = null
    private var route: PlayerRoute? = null
    private var segments = MediaSegments()
    private var fileSegments = MediaSegments()
    private var remoteSegments = MediaSegments()

    /** Abschnitte, die schon automatisch übersprungen wurden. Wer zurückspult, bekommt dort die Taste. */
    private val autoSkipped = mutableSetOf<Double>()
    private var creditsDismissed = false
    private var countdownJob: Job? = null
    private var skipJob: Job? = null
    private var prefetch: Deferred<PlayerRoute?>? = null
    private var prefetchedId: String? = null

    val isSeries: Boolean get() = meta?.isSeries == true
    val currentVideoId: String? get() = route?.item?.videoId

    /** Neue Folge: alles zurücksetzen, Zeitmarken und Folgenliste laden. */
    suspend fun load(route: PlayerRoute, model: AppModel) {
        val known = meta.takeIf { this.route?.item?.metaId == route.item.metaId }
        this.route = route
        this.model = model
        reset()
        val item = route.item
        if (item.type != "series" && EpisodeRef.parse(item.videoId) == null) return
        // Direkt nach dem Start der App können die Addons noch unterwegs sein.
        var tries = 0
        while (model.addons.isEmpty() && tries++ < 20) delay(500)
        coroutineScope {
            val loadedMeta = async { known ?: patiently { model.meta(item.type, item.metaId) } }
            val loadedSegments = async { SegmentService(model.http).segments(item.videoId) }
            meta = loadedMeta.await()
            next = meta?.episodeAfter(item.videoId)
            remoteSegments = loadedSegments.await()
            rebuild()
        }
    }

    /** Ohne die Folgenliste fehlen Folgen, nächste Folge und Autoplay. Bei schwachem WLAN lohnt ein zweiter und dritter Anlauf. */
    private suspend fun <T> patiently(work: suspend () -> T?): T? {
        repeat(3) { attempt ->
            quietly { work() }?.let { return it }
            delay(3000L * (attempt + 1))
        }
        return null
    }

    /** Kapitel der Datei. Sie füllen nur, was die Datenbanken offenlassen. */
    fun useChapters(chapters: List<MediaSegments.Chapter>) {
        fileSegments = MediaSegments.fromChapters(chapters)
        rebuild()
    }

    private fun rebuild() {
        segments = MediaSegments.merged(listOf(remoteSegments, fileSegments))
    }

    private fun reset() {
        countdownJob?.cancel()
        cancelSkipCountdown()
        prefetch?.cancel()
        prefetch = null
        prefetchedId = null
        segments = MediaSegments()
        remoteSegments = MediaSegments()
        fileSegments = MediaSegments()
        activeSkip = null
        card = null
        cardVideo = null
        next = null
        autoSkipped.clear()
        creditsDismissed = false
    }

    // MARK: Während der Wiedergabe

    /** Bei jeder neuen Zeit: Taste für Rückblick oder Intro, im Modus „Automatisch“ mit Countdown, Karte im Abspann. */
    fun update(time: Double, duration: Double, isScrubbing: Boolean, settings: PlaybackSettings) {
        val segment = segments.skippable(time, duration)?.takeIf { settings.skipMode(it.kind) != IntroSkipMode.OFF }
        if (segment != activeSkip) {
            cancelSkipCountdown()
            activeSkip = segment
        }
        if (segment != null && settings.skipMode(segment.kind) == IntroSkipMode.AUTOMATIC) {
            if (isScrubbing) {
                // Wer selbst spult, entscheidet: für diesen Abschnitt bleibt es bei der Taste.
                if (skipJob != null) autoSkipped += segment.start
                cancelSkipCountdown()
            } else if (skipJob == null && segment.start !in autoSkipped) {
                startSkipCountdown(segment, settings.autoSkipDelay)
            }
        }
        val next = next ?: return
        if (duration <= 0 || card == Card.Loading) return
        // Ohne Marken erscheint die Karte 25 Sekunden vor Schluss, aber nur bei Folgenlänge.
        val creditsAt = segments.creditsStart(duration) ?: if (duration >= 600) duration - 25 else Double.MAX_VALUE
        if (time >= creditsAt && card == null && !creditsDismissed && !isScrubbing) {
            showCard(next, settings)
        } else if (time < creditsAt - 2 && card != null) {
            // Zurückgespult: die Karte geht wieder weg.
            hideCard()
            creditsDismissed = false
        }
        // Eine Minute vor dem Abspann schon die Quelle suchen, damit es danach ohne Warten weitergeht.
        if (time >= creditsAt - 60 && prefetchedId != next.id) {
            prefetchedId = next.id
            prefetch = lookup(next, settings)
        }
    }

    /** Die Taste füllt sich in der eingestellten Zeit, dann wird gesprungen. Pausiert, steht der Countdown. */
    private fun startSkipCountdown(segment: MediaSegment, seconds: Int) {
        skipTotal = maxOf(1, seconds)
        skipRemaining = skipTotal
        skipJob = scope.launch {
            var remaining = skipTotal
            while (remaining > 0) {
                delay(1000)
                if (!isPlaying()) continue
                remaining -= 1
                if (remaining > 0) skipRemaining = remaining
            }
            skip(segment, true)
        }
    }

    private fun cancelSkipCountdown() {
        val job = skipJob
        skipJob = null
        skipRemaining = null
        job?.cancel()
    }

    /** „Ansehen“: der automatische Sprung entfällt für diesen Abschnitt. Die Taste bleibt. */
    fun watchSegment() {
        activeSkip?.let { autoSkipped += it.start }
        cancelSkipCountdown()
    }

    /** Springt über Rückblick oder Intro, per Taste oder nach dem Countdown. */
    fun skip(segment: MediaSegment, announce: Boolean = false) {
        autoSkipped += segment.start
        onSkip(segment, announce)
        cancelSkipCountdown()
    }

    /** Die Folge ist zu Ende. Mit Autoplay geht es sofort weiter, sonst bleibt die Karte stehen. */
    fun playbackEnded(settings: PlaybackSettings) {
        val next = next ?: return
        if (card == Card.Loading) return
        if (settings.autoplayNextEpisode && !creditsDismissed) {
            play(next, settings)
        } else {
            countdownJob?.cancel()
            cardVideo = next
            card = Card.Waiting
        }
    }

    private fun showCard(video: Video, settings: PlaybackSettings) {
        cardVideo = video
        if (!settings.autoplayNextEpisode) {
            card = Card.Waiting
            return
        }
        card = Card.Counting(COUNTDOWN)
        countdownJob?.cancel()
        countdownJob = scope.launch {
            var remaining = COUNTDOWN
            while (remaining > 0) {
                delay(1000)
                if (!isPlaying()) continue
                remaining -= 1
                if (remaining > 0) card = Card.Counting(remaining)
            }
            play(video, settings)
        }
    }

    private fun hideCard() {
        countdownJob?.cancel()
        card = null
    }

    /** „Abspann ansehen“: die Karte verschwindet für diese Folge. */
    fun dismissCard() {
        creditsDismissed = true
        hideCard()
    }

    // MARK: Folge starten

    fun playNext(settings: PlaybackSettings) {
        next?.let { play(it, settings) }
    }

    /** Eine Folge aus der Liste oder die nächste: passende Quelle suchen, dann im selben Player abspielen. */
    fun play(video: Video, settings: PlaybackSettings) {
        cardVideo = video
        card = Card.Loading
        val search = prefetch.takeIf { video.id == prefetchedId } ?: lookup(video, settings)
        scope.launch {
            val found = search?.await()
            if (cardVideo?.id != video.id) return@launch
            if (found != null) onPlay(found) else card = Card.NoSource
        }
        countdownJob?.cancel()
    }

    /** Fragt die Addons nach Quellen für die Folge und nimmt die, die zur laufenden Quelle passt. */
    private fun lookup(video: Video, settings: PlaybackSettings): Deferred<PlayerRoute?>? {
        val route = route ?: return null
        val meta = meta ?: return null
        val model = model ?: return null
        // Vom laufenden Eintrag ausgehen, damit alles Übrige (Poster, Laufzeit) erhalten bleibt.
        val item = route.item.copy(videoId = meta.streamId(video), subtitle = listOfNotNull(video.code, video.title).joinToString(" · "))
        return scope.async {
            val streams = quietly { model.streams(item) }.orEmpty()
            val pick = StreamRanker.continuation(streams, route.origin, settings) ?: return@async null
            pick.stream.playableUrl?.let { PlayerRoute(it, pick.stream.requestHeaders, item, StreamOrigin(pick)) }
        }
    }

    companion object {
        /** Sekunden, die der Countdown zur nächsten Folge läuft. */
        const val COUNTDOWN = 10
    }
}
