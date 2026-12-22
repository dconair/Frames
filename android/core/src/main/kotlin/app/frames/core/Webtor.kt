package app.frames.core

import kotlinx.coroutines.CancellationException

/**
 * Webtor holt Torrents auf seinen eigenen Servern und liefert Frames einen gewöhnlichen Link.
 * Auf dem Gerät läuft dabei kein Torrent, es passt also zur Regel von Frames.
 *
 * Das Addon ist persönlich: die Adresse aus dem Webtor-Profil trägt den Schlüssel des Kontos und ist
 * damit die ganze Anmeldung. Sie gehört wie die Adressen der Debrid-Addons nie in Logs.
 */
object Webtor {
    const val MANIFEST_ID = "org.stremio.webtor.io"

    fun isWebtor(addon: InstalledAddon): Boolean {
        if (addon.manifest.id == MANIFEST_ID) return true
        val host = UrlParts.parse(addon.transportUrl)?.host.orEmpty()
        return host == "webtor.io" || host.endsWith(".webtor.io")
    }

    /** Ohne Schlüssel in der Adresse liefert das Addon nichts. So sieht die Adresse aus dem Addon-Verzeichnis aus. */
    fun isSignedIn(addon: InstalledAddon): Boolean =
        !addon.manifest.needsConfiguration && "/token/" in UrlParts.parse(addon.transportUrl)?.path.orEmpty()

    /** Webtor gibt für jeden Stream einen Link auf sich selbst aus, der erst beim Abspielen zur Datei weiterleitet. */
    fun isResolveLink(url: String): Boolean = "/stremio/resolve/" in UrlParts.parse(url)?.path.orEmpty()

    /** Statt des Films leitet Webtor ohne bezahlten Tarif auf ein kurzes Hinweisvideo um. */
    fun isPaywallClip(url: String): Boolean = "/pub/stremio/paywall" in UrlParts.parse(url)?.path.orEmpty()
}

/**
 * Klärt vor dem Start des Players, wohin ein Link führt.
 *
 * So bekommt der Player gleich die Adresse der Datei, und was Webtor ablehnt, erscheint als verständlicher
 * Hinweis statt als Fehler des Players oder als Hinweisvideo. Alle anderen Links gehen unverändert durch.
 */
class StreamLinkResolver(
    private val probe: suspend (String, Map<String, String>) -> RedirectReply = OkHttpTransport::probe,
    /** Holt für einen Torrent den Link zur Datei, bei Frames über Real-Debrid. */
    private val torrents: (suspend (TorrentRef) -> String)? = null,
) {
    sealed interface Outcome {
        data class Play(val url: String) : Outcome
        data class Blocked(val message: String) : Outcome
    }

    suspend fun resolve(url: String, headers: Map<String, String> = emptyMap()): Outcome {
        TorrentLink.parse(url)?.let { return resolveTorrent(it) }
        if (!Webtor.isResolveLink(url)) return Outcome.Play(url)
        // Gelingt die Nachfrage nicht, soll es der Player selbst versuchen.
        val reply = attempt { probe(url, headers) } ?: return Outcome.Play(url)
        return when (reply.status) {
            in 300..399 -> {
                val target = reply.location ?: return Outcome.Play(url)
                if (Webtor.isPaywallClip(target)) {
                    Outcome.Blocked(
                        "Diese Quelle müsste Webtor selbst ausliefern, und das geht nur mit einem bezahlten Webtor-Tarif. " +
                            "Quellen, die schon bei deinem Debrid-Dienst liegen, laufen ohne.",
                    )
                } else {
                    Outcome.Play(target)
                }
            }
            401 -> Outcome.Blocked(
                "Webtor nimmt den Link nicht mehr an. Lade die Quellen neu. " +
                    "Hilft das nicht, erzeuge im Webtor-Profil eine neue Addon-Adresse und füge sie unter Addons ein.",
            )
            403 -> Outcome.Blocked("Webtor gibt diesen Torrent für dein Konto nicht frei.")
            404 -> Outcome.Blocked("Webtor findet zu dieser Quelle keine abspielbare Datei. Nimm eine andere Quelle.")
            in 500..599 -> Outcome.Blocked(
                "Webtor konnte den Stream gerade nicht bereitstellen. Versuch es gleich noch einmal oder nimm eine andere Quelle.",
            )
            else -> Outcome.Play(url)
        }
    }

    private suspend fun resolveTorrent(ref: TorrentRef): Outcome {
        val torrents = torrents ?: return Outcome.Blocked(
            "Diese Quelle ist ein Torrent. Verbinde Real-Debrid in den Einstellungen, dann holt Frames ihn dort ab.",
        )
        return try {
            Outcome.Play(torrents(ref))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: RealDebridError) {
            Outcome.Blocked(error.message ?: "Real-Debrid hat den Torrent abgelehnt.")
        } catch (_: Exception) {
            Outcome.Blocked("Real-Debrid ist gerade nicht erreichbar. Versuch es gleich noch einmal.")
        }
    }
}

/** Liest eine Addon-Adresse, wie sie jemand einfügt: mit `stremio://`, mit Leerzeichen, mit oder ohne `/manifest.json`. */
object AddonAddress {
    fun normalize(text: String): String? {
        var value = text.trim()
        if (value.isEmpty() || value.any { it.isWhitespace() }) return null
        if (value.startsWith("stremio://", ignoreCase = true)) value = "https://" + value.drop("stremio://".length)
        else if ("://" !in value) value = "https://$value"
        val parts = UrlParts.parse(value) ?: return null
        if (parts.scheme != "https" || "." !in parts.host) return null
        var path = parts.path
        if (!path.endsWith("/manifest.json")) {
            // Webtor zeigt im Profil auch die Einrichtungsseite. Die Adresse davor ist dieselbe.
            path = path.removeSuffix("/configure").removeSuffix("/") + "/manifest.json"
        }
        return "https://${parts.authority}$path" + (parts.query?.let { "?$it" } ?: "")
    }
}
