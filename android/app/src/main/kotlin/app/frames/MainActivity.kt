package app.frames

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import app.frames.design.SignalAppearance
import app.frames.screens.LocalSpotify
import app.frames.screens.LocalStart
import app.frames.screens.RootView

class MainActivity : ComponentActivity() {
    private val frames get() = application as FramesApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val probe = DebugLaunch.from(intent)
        setContent {
            val light = SignalAppearance.isLight
            LaunchedEffect(light) {
                val style = if (light) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT)
                enableEdgeToEdge(style, style)
            }
            CompositionLocalProvider(LocalAppModel provides frames.model, LocalStart provides frames.start, LocalSpotify provides frames.spotify) {
                RootView(remember { probe })
            }
        }
        if (savedInstanceState == null) intent?.dataString?.let(frames.model::open)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.dataString?.let(frames.model::open)
    }
}

/**
 * Startoptionen für Tests, nur in Debug-Fassungen und mit `-PframesTest=true`: `--ez gast true` startet ohne Konto mit Stremios Grundausstattung,
 * `--es video <adresse>` öffnet direkt den Player, mit `--es titel <imdb>`, `--es name <name>` und `--es folge <staffel>:<folge>` als bestimmter Titel.
 */
data class DebugLaunch(val guest: Boolean = false, val video: String? = null, val section: String? = null, val animated: Boolean = true, val item: PlaybackItem? = null) {
    companion object {
        /** `--ez angehalten true`: Der Player hält beim ersten Bild an, damit man seine Bedienung in Ruhe prüfen kann. */
        var startsPaused = false
            private set

        fun from(intent: Intent?): DebugLaunch {
            if (!BuildConfig.HAS_PROBES || intent == null) return DebugLaunch()
            intent.getStringExtra("schema")?.let { raw ->
                app.frames.design.SignalColorTheme.entries.firstOrNull { it.raw == raw }?.let(SignalAppearance::choose)
            }
            intent.getStringExtra("kacheln")?.let { raw ->
                app.frames.design.SignalHomeLayout.entries.firstOrNull { it.raw == raw }?.let(SignalAppearance::choose)
            }
            startsPaused = intent.getBooleanExtra("angehalten", false)
            val title = intent.getStringExtra("titel") ?: "frames-test"
            val episode = intent.getStringExtra("folge")
            val item = PlaybackItem(
                title, if (episode == null) "movie" else "series", intent.getStringExtra("name") ?: "Testvideo", videoId = listOfNotNull(title, episode).joinToString(":"),
            )
            return DebugLaunch(
                intent.getBooleanExtra("gast", false), intent.getStringExtra("video"), intent.getStringExtra("bereich"), intent.getBooleanExtra("vorspann", true), item,
            )
        }
    }
}
