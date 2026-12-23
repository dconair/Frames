package app.frames

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.frames.core.AppIconChoice
import app.frames.core.LaunchPool
import app.frames.core.LaunchStyle

/** Welche Start-Animation läuft und welches App-Symbol die App trägt. Beides wählt man unter Einstellungen › Start. */
class StartPreferences(private val context: Context, private val store: SessionStore) {
    /** `null`: bei jedem Start eine andere. */
    var fixedStyle by mutableStateOf(LaunchStyle.of(store.text("start.animation")))
        private set
    var icon by mutableStateOf(AppIconChoice.of(store.text("start.icon")))
        private set

    /** Die Animation dieses Starts. „Wechselnd“ nimmt nie dieselbe wie beim letzten Mal. */
    val styleForThisLaunch: LaunchStyle = LaunchPool.next(fixedStyle, LaunchStyle.of(store.text("start.last"))).also { store.setText("start.last", it.raw) }

    fun choose(style: LaunchStyle?) {
        fixedStyle = style
        store.setText("start.animation", style?.raw ?: LaunchPool.ROTATING)
    }

    /** Schaltet das Symbol um: ein Eintrag je Symbol im Manifest, immer genau einer ist aktiv. */
    fun choose(choice: AppIconChoice) {
        if (!canChangeIcon || choice == icon) return
        fun component(it: AppIconChoice) = ComponentName(context.packageName, "app.frames.Icon_${it.raw}")
        val manager = context.packageManager
        manager.setComponentEnabledSetting(component(choice), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        for (other in AppIconChoice.entries) {
            if (other != choice) manager.setComponentEnabledSetting(component(other), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
        icon = choice
        store.setText("start.icon", choice.raw)
    }

    companion object {
        /** Am Fernseher bleibt das Symbol fest: Der Startbildschirm des Fire TV merkt sich die Kachel. */
        val canChangeIcon: Boolean = !BuildConfig.IS_TV
    }
}
