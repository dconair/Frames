package app.frames

import app.frames.core.LibraryItem
import app.frames.core.Meta
import app.frames.core.StreamOrigin
import app.frames.core.XRayRequest

/** Eine Seite über den Bereichen der App. */
sealed interface Route

/**
 * Detailseite. `preview` ist, was die Kachel schon über den Titel weiß: damit steht die Seite ab dem ersten Bild
 * des Übergangs, statt leer hereinzukommen und dann aufzufüllen.
 */
data class MetaRoute(val type: String, val id: String, val name: String, val preview: Meta? = null) : Route {
    constructor(meta: Meta) : this(meta.type, meta.id, meta.name, meta)
    constructor(item: LibraryItem) : this(
        item.type, item.id, item.name, Meta(item.id, item.type, item.name, poster = item.poster, posterShape = item.posterShape),
    )
}

/**
 * Was abgespielt wird: der Titel und bei Serien die Folge. Reist von der Detailseite bis in den Player,
 * damit der Wiedergabestand dem richtigen Eintrag im Konto zugeordnet wird.
 */
data class PlaybackItem(
    val metaId: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    /** Bei Serien die id der Folge, bei Filmen die des Titels. */
    val videoId: String,
    /** Zweite Zeile, etwa „S03 E01 · Titel der Folge“ oder das Jahr. */
    val subtitle: String? = null,
    /** Laufzeit in Minuten, wenn das Addon sie nennt. Daraus schätzt die Quellenliste die Bitrate. */
    val runtimeMinutes: Int? = null,
    val year: Int? = null,
    val cast: List<String> = emptyList(),
    /** Bühnenbild des Titels. Die Quellenliste zeigt es oben, damit der Weg von der Detailseite zusammenhängt. */
    val backdrop: String? = null,
) {
    val xrayRequest: XRayRequest get() = XRayRequest.of(metaId, type, name, videoId, year, cast)
}

data class StreamsRoute(val item: PlaybackItem) : Route

/** `origin`: Addon, Gruppe und Auflösung der gewählten Quelle. Daran sucht der Player die Quelle der nächsten Folge aus. */
data class PlayerRoute(
    val url: String, val headers: Map<String, String> = emptyMap(), val item: PlaybackItem, val origin: StreamOrigin? = null,
) : Route {
    // Adressen von Debrid-Diensten tragen Zugänge und gehören in keine Ausgabe.
    override fun toString(): String = "PlayerRoute(${item.videoId})"
}
