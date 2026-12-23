package app.frames.core

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import kotlin.math.roundToLong

/** Wiedergabestand eines Titels, wie Frames ihn ans Stremio-Konto meldet. Zeiten in Sekunden. */
data class WatchProgress(
    val metaId: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    /** Bei Serien die id der Folge, bei Filmen die des Titels. */
    val videoId: String,
    val position: Double,
    val duration: Double,
) {
    val fraction: Double get() = if (duration > 0) (position / duration).coerceIn(0.0, 1.0) else 0.0
    val isFinished: Boolean get() = fraction >= FINISHED_FRACTION

    /** Stände aus den ersten Sekunden lohnen keinen Eintrag. */
    val isWorthSaving: Boolean get() = duration > 0 && position.isFinite() && (position >= 15 || isFinished)

    companion object {
        /** Ab hier gilt der Titel als gesehen und verschwindet aus „Weiter ansehen“. */
        const val FINISHED_FRACTION = 0.95
    }
}

/**
 * Baut den Bibliothekseintrag, der zurück ans Konto geht.
 *
 * Der vorhandene Eintrag wird unverändert übernommen und nur im Wiedergabestand angepasst.
 * So gehen Felder, die Frames nicht kennt, beim Zurückschreiben nicht verloren.
 */
object LibraryProgress {
    fun apply(progress: WatchProgress, existing: JsonObject?, now: Instant): JsonObject {
        val stamp = StremioDate.format(now)
        val item = LinkedHashMap(existing ?: newTemporaryItem(progress, stamp))
        val state = LinkedHashMap(item["state"].asObject ?: JsonObject(emptyMap()))
        val old = JsonObject(state.toMap())

        val sameVideo = old.string("video_id") == progress.videoId
        state["video_id"] = JsonPrimitive(progress.videoId)
        state["lastWatched"] = JsonPrimitive(stamp)
        state["duration"] = JsonPrimitive((progress.duration * 1000).roundToLong())
        if (progress.isFinished) {
            // Zu Ende gesehen: Stand zurücksetzen und als gesehen zählen.
            val times = old.double("timesWatched") ?: 0.0
            val wasFinished = sameVideo && (old.double("timeOffset") ?: 0.0) == 0.0 && times > 0
            state["timeOffset"] = JsonPrimitive(0)
            if (!wasFinished) state["timesWatched"] = JsonPrimitive(times.toLong() + 1)
            state["flaggedWatched"] = JsonPrimitive(1)
        } else {
            state["timeOffset"] = JsonPrimitive((progress.position * 1000).roundToLong())
        }
        item["state"] = JsonObject(state)
        item["_mtime"] = JsonPrimitive(stamp)
        return JsonObject(item)
    }

    /**
     * Titel, die nicht in der Bibliothek stehen, bekommen wie in Stremio einen vorübergehenden Eintrag,
     * der nur den Wiedergabestand trägt.
     */
    private fun newTemporaryItem(progress: WatchProgress, stamp: String): JsonObject = buildJsonObject {
        put("_id", progress.metaId)
        put("name", progress.name)
        put("type", progress.type)
        put("posterShape", "poster")
        put("removed", true)
        put("temp", true)
        put("_ctime", stamp)
        put("_mtime", stamp)
        put("state", buildJsonObject {
            put("lastWatched", stamp)
            put("timeWatched", 0)
            put("timeOffset", 0)
            put("overallTimeWatched", 0)
            put("timesWatched", 0)
            put("flaggedWatched", 0)
            put("duration", 0)
            put("video_id", progress.videoId)
            put("watched", JsonNull)
            put("noNotif", false)
        })
        put("behaviorHints", buildJsonObject {
            put("defaultVideoId", JsonNull)
            put("featuredVideoId", JsonNull)
            put("hasScheduledVideos", false)
        })
        progress.poster?.let { put("poster", it) }
    }
}
