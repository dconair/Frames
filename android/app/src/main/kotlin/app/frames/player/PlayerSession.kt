package app.frames.player

import android.content.Context
import android.media.MediaMetadata as SessionMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.metadata.Chapter
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import app.frames.PlaybackItem
import app.frames.PlayerRoute
import app.frames.core.MediaSegments
import app.frames.core.OkHttpTransport
import app.frames.core.PlaybackSettings
import app.frames.core.StreamLinkResolver
import app.frames.core.WatchProgress
import app.frames.design.Signal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Eine Ton- oder Untertitelspur zur Auswahl im Player. */
class PlayerTrack(val id: String, val label: String, val isActive: Boolean, val select: () -> Unit)

/**
 * Zustand einer laufenden Wiedergabe, aufbereitet für die Bedienoberfläche.
 *
 * Bild, Ton, Spuren und Untertitel liefert ExoPlayer: das Bild über die Decoder des Geräts (HEVC, AV1, HDR, Dolby Vision),
 * den Ton je nach Anlage durchgereicht oder über FFmpeg. Hier entsteht daraus, was die Oberfläche zeigt:
 * Zeit, Zeitleiste, Spulen mit Vorschau, Skip mit den eingestellten Intervallen.
 */
@OptIn(UnstableApi::class)
class PlayerSession(private val context: Context, private val scope: CoroutineScope) {
    var isPlaying by mutableStateOf(false)
        private set
    var isBusy by mutableStateOf(true)
        private set
    var hasPicture by mutableStateOf(false)
        private set
    var hasEnded by mutableStateOf(false)
        private set
    var failure by mutableStateOf<String?>(null)
        private set
    var duration by mutableDoubleStateOf(0.0)
        private set
    var time by mutableDoubleStateOf(0.0)
        private set
    var buffered by mutableDoubleStateOf(0.0)
        private set
    var formatLabel by mutableStateOf<String?>(null)
        private set
    var audioTracks by mutableStateOf<List<PlayerTrack>>(emptyList())
        private set
    var subtitleTracks by mutableStateOf<List<PlayerTrack>>(emptyList())
        private set
    var cues by mutableStateOf(CueGroup.EMPTY_TIME_ZERO)
        private set
    var videoSize by mutableStateOf(VideoSize.UNKNOWN)
        private set

    /** Zielposition, solange gespult wird. `null`, wenn die Zeitleiste der Wiedergabe folgt. */
    var scrubTime by mutableStateOf<Double?>(null)
        private set
    var flash by mutableStateOf<String?>(null)
        private set

    /** Kapitel der Datei. Heißen sie „Intro“ oder „Abspann“, dienen sie als Zeitmarken zum Überspringen. */
    var chapters by mutableStateOf<List<MediaSegments.Chapter>>(emptyList())
        private set

    private var commitJob: Job? = null
    private var flashJob: Job? = null
    private var isReleased = false

    private val http = OkHttpDataSource.Factory(
        OkHttpTransport.shared.newBuilder().readTimeout(30, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build(),
    )

    private val player: ExoPlayer = run {
        val renderers = DefaultRenderersFactory(context)
            // Zuerst die Decoder des Geräts und das Durchreichen an die Anlage, FFmpeg für alles, was dann noch stumm bliebe (DTS, TrueHD).
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS)
        // Große 4K-Dateien brauchen Vorrat, kleine Sticks haben aber wenig Speicher.
        val bytes = if (Signal.isTv) 80 shl 20 else 130 shl 20
        val load = DefaultLoadControl.Builder().setBufferDurationsMs(30_000, 90_000, 1500, 3000)
            .setTargetBufferBytes(bytes).setPrioritizeTimeOverSizeThresholds(false).build()
        ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http), extractors))
            .setLoadControl(load)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    /** Was die Oberfläche bei „vor“, „zurück“ und „nächste Folge“ aus der Mediensitzung tut. */
    var onSkipRequest: (forward: Boolean) -> Unit = {}
    var onNextRequest: () -> Unit = {}

    /**
     * Damit Sprachbefehle, Kopfhörertasten und die Tasten der Fernbedienung ankommen.
     * Bewusst die Sitzung des Systems: Die von Media3 stürzt ab, wenn eine Taste ohne Absender eintrifft.
     */
    private val mediaSession = MediaSession(context, "Frames").apply {
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() = play()
            override fun onPause() = pause()
            override fun onStop() = pause()
            override fun onSeekTo(position: Long) = jump(position / 1000.0)
            override fun onFastForward() = onSkipRequest(true)
            override fun onRewind() = onSkipRequest(false)
            override fun onSkipToNext() = onNextRequest()
        })
        isActive = true
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = readState()
        override fun onRenderedFirstFrame() { hasPicture = true }
        override fun onVideoSizeChanged(size: VideoSize) { videoSize = size }
        override fun onCues(group: CueGroup) { cues = group }
        override fun onTracksChanged(tracks: Tracks) = readTracks(tracks)
        override fun onPlayerError(error: PlaybackException) { failure = describe(error) }
    }

    init {
        player.addListener(listener)
        scope.launch {
            while (isActive) {
                readClock()
                delay(200)
            }
        }
    }

    // MARK: Laden und Beenden

    suspend fun start(route: PlayerRoute, settings: PlaybackSettings, resumeAt: Double?, resolver: StreamLinkResolver) {
        player.stop()
        player.clearMediaItems()
        failure = null
        hasEnded = false
        hasPicture = false
        isBusy = true
        time = resumeAt ?: 0.0
        duration = 0.0
        scrubTime = null
        chapters = emptyList()
        formatLabel = null
        // Webtor leitet erst beim Abspielen zur Datei weiter, Torrents holt Real-Debrid erst jetzt ab.
        // Was dabei abgelehnt wird, wird hier zum Hinweis.
        val url = when (val outcome = resolver.resolve(route.url, route.headers)) {
            is StreamLinkResolver.Outcome.Play -> outcome.url
            is StreamLinkResolver.Outcome.Blocked -> {
                failure = outcome.message
                isBusy = false
                return
            }
        }
        if (isReleased) return
        // Kopfzeilen gelten nur für die Adresse, zu der sie gehören: nach einer Weiterleitung zu einem anderen Dienst entfallen sie.
        http.setDefaultRequestProperties(if (url == route.url) route.headers else emptyMap())
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setPreferredAudioLanguages(settings.audioLanguage, "en")
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setPreferredTextLanguage(settings.subtitleLanguage)
            .setIgnoredTextSelectionFlags(if (settings.subtitleLanguage == null) C.SELECTION_FLAG_DEFAULT else 0)
            .build()
        val item = MediaItem.Builder().setUri(url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(route.item.name).setSubtitle(route.item.subtitle).build()).build()
        player.setMediaItem(item, resumeAt?.let { (it * 1000).toLong() } ?: C.TIME_UNSET)
        player.playWhenReady = true
        player.prepare()
    }

    fun attach(surface: SurfaceView) = player.setVideoSurfaceView(surface)
    fun detach(surface: SurfaceView) {
        if (!isReleased) player.clearVideoSurfaceView(surface)
    }

    fun release() {
        if (isReleased) return
        isReleased = true
        commitJob?.cancel()
        flashJob?.cancel()
        player.removeListener(listener)
        mediaSession.release()
        player.release()
    }

    /** Stand der Wiedergabe für das Stremio-Konto. */
    fun progress(item: PlaybackItem) = WatchProgress(item.metaId, item.type, item.name, item.poster, item.videoId, if (hasEnded) duration else time, duration)

    // MARK: Bedienung

    fun togglePlay() {
        if (hasEnded) player.seekTo(0)
        if (player.playWhenReady && !hasEnded) player.pause() else player.play()
    }

    fun pause() = player.pause()
    fun play() = player.play()

    /**
     * Ein Druck auf eine Skip-Taste. Mehrere schnell hintereinander summieren sich, die Zeitleiste zeigt das Ziel,
     * und gesprungen wird einmal am Ende.
     */
    fun skip(forward: Boolean, settings: PlaybackSettings) {
        val target = settings.seekTarget(scrubTime ?: time, duration.takeIf { it > 0 }, forward)
        show("${if (forward) "+" else "−"}${if (forward) settings.skipForward else settings.skipBackward} S")
        scrub(target, settings.scrubPreview)
        commitJob?.cancel()
        commitJob = scope.launch {
            delay(450)
            commitScrub()
        }
    }

    /** Spulen mit dem Finger: die Zeitleiste folgt, und mit Vorschau läuft das Bild gleich mit. Gesprungen wird beim Loslassen. */
    fun scrub(target: Double, preview: Boolean) {
        val clamped = target.coerceIn(0.0, if (duration > 0) duration else maxOf(0.0, target))
        scrubTime = clamped
        if (preview && player.isCurrentMediaItemSeekable) {
            player.setScrubbingModeEnabled(true)
            player.seekTo((clamped * 1000).toLong())
        }
    }

    fun commitScrub() {
        commitJob?.cancel()
        val target = scrubTime ?: return
        time = target
        hasEnded = false
        player.setScrubbingModeEnabled(false)
        player.seekTo((target * 1000).toLong())
        scrubTime = null
    }

    /** Springt ohne Vorschau direkt an eine Stelle, etwa ans Ende des Intros. */
    fun jump(target: Double, announce: String? = null) {
        announce?.let(::show)
        scrubTime = target.coerceIn(0.0, if (duration > 0) duration else maxOf(0.0, target))
        commitScrub()
    }

    private fun show(text: String) {
        flashJob?.cancel()
        flash = text
        flashJob = scope.launch {
            delay(900)
            flash = null
        }
    }

    val subtitlesAreOff: Boolean get() = subtitleTracks.none { it.isActive }

    fun turnSubtitlesOff() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
    }

    // MARK: Aufbereitung

    private fun readClock() {
        if (isReleased) return
        duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.div(1000.0) ?: duration
        buffered = player.bufferedPosition / 1000.0
        if (scrubTime == null && player.playbackState != Player.STATE_IDLE) time = maxOf(0.0, player.currentPosition / 1000.0)
    }

    private fun readState() {
        if (isReleased) return
        val state = player.playbackState
        hasEnded = state == Player.STATE_ENDED
        isPlaying = player.playWhenReady && !hasEnded && player.playerError == null && state != Player.STATE_IDLE
        isBusy = failure == null && (state == Player.STATE_BUFFERING || (state == Player.STATE_IDLE && player.playerError == null))
        readClock()
        reportState(state)
    }

    /** Meldet dem System, was läuft. Danach richtet sich, welche Tasten und Sprachbefehle bei der App landen. */
    private fun reportState(state: Int) {
        val shown = when {
            failure != null || player.playerError != null -> PlaybackState.STATE_ERROR
            state == Player.STATE_IDLE -> PlaybackState.STATE_NONE
            state == Player.STATE_ENDED -> PlaybackState.STATE_STOPPED
            state == Player.STATE_BUFFERING -> PlaybackState.STATE_BUFFERING
            isPlaying -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        mediaSession.setPlaybackState(
            PlaybackState.Builder().setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                    PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_SKIP_TO_NEXT,
            ).setState(shown, player.currentPosition, if (shown == PlaybackState.STATE_PLAYING) 1f else 0f).build(),
        )
        val about = player.mediaMetadata
        mediaSession.setMetadata(
            SessionMetadata.Builder().putString(SessionMetadata.METADATA_KEY_TITLE, about.title?.toString())
                .putString(SessionMetadata.METADATA_KEY_ARTIST, about.subtitle?.toString())
                .putLong(SessionMetadata.METADATA_KEY_DURATION, (duration * 1000).toLong()).build(),
        )
    }

    private fun readTracks(tracks: Tracks) {
        fun list(type: Int, fallback: String): List<PlayerTrack> {
            var position = 0
            return tracks.groups.filter { it.type == type }.flatMap { group ->
                (0 until group.length).mapNotNull { index ->
                    if (!group.isTrackSupported(index, true)) return@mapNotNull null
                    position += 1
                    val format = group.getTrackFormat(index)
                    val detail = if (type == C.TRACK_TYPE_AUDIO) audioDetail(format.sampleMimeType, format.channelCount) else null
                    val language = format.language?.takeIf { it != "und" }?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.GERMAN).ifEmpty { it } }
                    val parts = listOfNotNull(language, format.label?.takeIf { it.isNotBlank() && !it.equals(language, true) }, detail)
                    PlayerTrack("$type-$position", parts.joinToString(" · ").ifEmpty { "$fallback $position" }, group.isTrackSelected(index)) {
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(type, false).setIgnoredTextSelectionFlags(0)
                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index)).build()
                    }
                }
            }
        }
        audioTracks = list(C.TRACK_TYPE_AUDIO, "Spur")
        subtitleTracks = list(C.TRACK_TYPE_TEXT, "Untertitel")
        val video = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { group -> (0 until group.length).filter(group::isTrackSelected).map(group::getTrackFormat) }.firstOrNull()
        formatLabel = when {
            video == null -> null
            video.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION -> "DOLBY VISION"
            video.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> "HDR10"
            video.colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> "HLG"
            else -> null
        }
        val found = tracks.groups.flatMap { group -> (0 until group.length).mapNotNull { group.getTrackFormat(it).metadata } }
            .flatMap { metadata -> (0 until metadata.length()).mapNotNull { metadata.get(it) as? Chapter } }
        chapters = found.filter { !it.isHidden && it.startTimeMs != C.TIME_UNSET }.sortedBy { it.startTimeMs }.let { sorted ->
            sorted.mapIndexed { index, chapter ->
                val end = chapter.endTimeMs.takeIf { it != C.TIME_UNSET } ?: sorted.getOrNull(index + 1)?.startTimeMs ?: chapter.startTimeMs
                MediaSegments.Chapter(chapter.title?.value.orEmpty(), chapter.startTimeMs / 1000.0, (end - chapter.startTimeMs) / 1000.0)
            }
        }.distinct()
    }

    private fun audioDetail(mime: String?, channels: Int): String? {
        val codec = when (mime) {
            MimeTypes.AUDIO_E_AC3_JOC -> "Atmos"
            MimeTypes.AUDIO_E_AC3 -> "DD+"
            MimeTypes.AUDIO_AC3 -> "DD"
            MimeTypes.AUDIO_TRUEHD -> "TrueHD"
            MimeTypes.AUDIO_DTS -> "DTS"
            MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS, MimeTypes.AUDIO_DTS_X -> "DTS-HD"
            MimeTypes.AUDIO_AAC -> "AAC"
            MimeTypes.AUDIO_FLAC -> "FLAC"
            MimeTypes.AUDIO_OPUS -> "Opus"
            else -> null
        }
        val layout = when (channels) {
            1 -> "Mono"
            2 -> "2.0"
            6 -> "5.1"
            8 -> "7.1"
            else -> null
        }
        return listOfNotNull(codec, layout).joinToString(" ").ifEmpty { null }
    }

    /** Fehler in Worten. Die Meldungen der Engine nennen teils die Adresse, die gehört nicht auf den Bildschirm. */
    private fun describe(error: PlaybackException): String = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            "Die Quelle antwortet nicht. Prüfe die Internetverbindung oder nimm eine andere Quelle."
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
            "Der Link gilt nicht mehr. Lade die Quellen neu oder nimm eine andere."
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODING_FAILED ->
            "Dieses Gerät kann das Bildformat der Quelle nicht abspielen. Nimm eine andere Quelle, etwa in 1080p."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
            "Die Datei lässt sich nicht lesen. Nimm eine andere Quelle."
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED, PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ->
            "Der Ton ließ sich nicht ausgeben. Wähle eine andere Tonspur oder Quelle."
        else -> "Die Wiedergabe ist abgebrochen (${error.errorCodeName.removePrefix("ERROR_CODE_")})."
    }
}
