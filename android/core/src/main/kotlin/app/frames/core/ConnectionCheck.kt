package app.frames.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.Instant

/** Ergebnis einer Prüfung im Verbindungstest der Einrichtung. */
data class ConnectionCheckItem(val id: String, val title: String, val detail: String, val state: State) {
    enum class State { OK, WARNING, FAILED, SKIPPED }
}

/** Addons, die Frames in der Einrichtung mit einem Tipp vorschlägt. */
object RecommendedAddon {
    /**
     * Torrentio ohne eigenen Debrid-Schlüssel: liefert Torrents, die Frames selbst über Real-Debrid holt.
     * So landet der Real-Debrid-Schlüssel nicht in einer Addon-Adresse im Stremio-Konto.
     */
    const val TORRENTIO = "https://torrentio.strem.fun/manifest.json"
}

/**
 * Der Verbindungstest am Ende der Einrichtung. Jede Prüfung steht für sich, damit die Oberfläche
 * sie nacheinander zeigen kann. Keine Meldung enthält eine Addon-Adresse oder einen Schlüssel.
 */
class ConnectionCheck(private val api: StremioApi, private val client: AddonClient, private val content: ContentService) {
    /** Gilt die Sitzung noch, und welche Addons hat das Konto? */
    suspend fun stremio(authKey: String?): Pair<ConnectionCheckItem, List<InstalledAddon>> {
        fun item(detail: String, state: ConnectionCheckItem.State) = ConnectionCheckItem("stremio", "Stremio-Konto", detail, state)
        if (authKey == null) return item("Nicht angemeldet", ConnectionCheckItem.State.FAILED) to emptyList()
        return try {
            val addons = api.addonCollection(authKey)
            item("Angemeldet · ${addons.size} Addons im Konto", ConnectionCheckItem.State.OK) to addons
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val detail = if (error is FramesError.Api && error.code == 1) "Sitzung abgelaufen, bitte neu anmelden" else describe(error)
            item(detail, ConnectionCheckItem.State.FAILED) to emptyList()
        }
    }

    /** Antworten die Addons, die Streams liefern? Alle gleichzeitig, jedes mit eigener Zeitgrenze. */
    suspend fun addons(addons: List<InstalledAddon>): ConnectionCheckItem = coroutineScope {
        val title = "Stream-Addons"
        val streaming = addons.filter { addon -> addon.manifest.resources.any { it.name == "stream" } }
        val candidates = streaming.filter { it.isReachable }
        val unreachable = streaming.size - candidates.size
        if (candidates.isEmpty()) {
            return@coroutineScope ConnectionCheckItem(
                "addons", title, "Kein Addon liefert Streams. Füge eines hinzu.", ConnectionCheckItem.State.FAILED,
            )
        }
        val failed = candidates.map { addon ->
            async {
                val manifest = attempt { client.manifest(addon.transportUrl) }
                val broken = manifest == null || manifest.needsConfiguration || (Webtor.isWebtor(addon) && !Webtor.isSignedIn(addon))
                if (broken) addon.manifest.name else null
            }
        }.awaitAll().filterNotNull().sorted()
        val working = candidates.size - failed.size
        var detail = "$working von ${streaming.size} antworten"
        if (failed.isNotEmpty()) detail += " · Probleme: " + failed.joinToString(", ")
        if (unreachable > 0) detail += " · $unreachable nur am Rechner erreichbar"
        ConnectionCheckItem(
            "addons", title, detail,
            if (working == 0) ConnectionCheckItem.State.FAILED
            else if (failed.isEmpty()) ConnectionCheckItem.State.OK else ConnectionCheckItem.State.WARNING,
        )
    }

    /** Ist Real-Debrid verbunden, und läuft Premium noch eine Weile? */
    suspend fun realDebrid(account: RealDebridAccount?, now: Instant = Instant.now()): ConnectionCheckItem {
        fun item(detail: String, state: ConnectionCheckItem.State) = ConnectionCheckItem("realdebrid", "Real-Debrid", detail, state)
        if (account == null) {
            return item("Nicht verbunden · Torrents ohne Debrid-Addon bleiben ausgeblendet", ConnectionCheckItem.State.SKIPPED)
        }
        return try {
            val user = account.user()
            if (!user.isPremium) return item("${user.username} · kein Premium, Torrents gehen nicht", ConnectionCheckItem.State.FAILED)
            val days = user.premiumDaysLeft(now)
            val rest = days?.let { " · Premium noch $it ${if (it == 1) "Tag" else "Tage"}" } ?: " · Premium"
            item(user.username + rest, if ((days ?: 99) < 7) ConnectionCheckItem.State.WARNING else ConnectionCheckItem.State.OK)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            item(describe(error), ConnectionCheckItem.State.FAILED)
        }
    }

    /** Ist Webtor eingerichtet und mit persönlicher Adresse angemeldet? */
    suspend fun webtor(addons: List<InstalledAddon>): ConnectionCheckItem {
        fun item(detail: String, state: ConnectionCheckItem.State) =
            ConnectionCheckItem("webtor", "Webtor (WebTorrent in der Cloud)", detail, state)
        val webtor = addons.firstOrNull(Webtor::isWebtor) ?: return item("Nicht eingerichtet · optional", ConnectionCheckItem.State.SKIPPED)
        if (!Webtor.isSignedIn(webtor)) return item("Installiert, aber ohne persönliche Adresse", ConnectionCheckItem.State.WARNING)
        return try {
            client.manifest(webtor.transportUrl)
            item("Angemeldet und erreichbar", ConnectionCheckItem.State.OK)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            item(describe(error), ConnectionCheckItem.State.FAILED)
        }
    }

    /** Fragt Quellen für einen bekannten Film ab und zählt, was Frames davon abspielen kann. */
    suspend fun sources(addons: List<InstalledAddon>, debrid: Boolean): ConnectionCheckItem {
        val title = "Testabfrage „$PROBE_NAME“"
        val all = content.streams("movie", PROBE_ID, addons)
        val ranked = StreamRanker.ranked(TorrentStreams.prepare(all, PROBE_ID, debrid))
        val viaDebrid = ranked.count { it.isTorrentViaDebrid }
        val direct = ranked.size - viaDebrid
        val hidden = all.count { it.stream.kind == StreamKind.Torrent }
        if (ranked.isEmpty()) {
            val detail = if (hidden > 0 && !debrid) "$hidden Torrents gefunden, aber ohne Real-Debrid nicht abspielbar"
            else "Keine abspielbare Quelle gefunden"
            return ConnectionCheckItem("sources", title, detail, ConnectionCheckItem.State.FAILED)
        }
        val parts = listOfNotNull(
            "${ranked.size} abspielbare Quellen", "$direct direkt".takeIf { direct > 0 },
            "$viaDebrid Torrents über Real-Debrid".takeIf { viaDebrid > 0 },
        )
        return ConnectionCheckItem("sources", title, parts.joinToString(" · "), ConnectionCheckItem.State.OK)
    }

    companion object {
        /** Ein bekannter Film, zu dem fast jedes Stream-Addon etwas hat. */
        const val PROBE_ID = "tt1375666"
        const val PROBE_NAME = "Inception"

        fun describe(error: Throwable): String = when {
            error is FramesError && error.requiresPasswordReset -> "Stremio verlangt ein neues Passwort"
            error is RealDebridError || error is FramesError || error is JellyfinError -> error.message ?: "Fehler"
            else -> "Keine Verbindung"
        }
    }
}
