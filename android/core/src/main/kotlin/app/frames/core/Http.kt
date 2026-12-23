package app.frames.core

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Fehler mit einem Text, den die Oberfläche so zeigen kann. Enthält nie Adressen oder Schlüssel. */
sealed class FramesError(message: String) : Exception(message) {
    data class Network(val detail: String) : FramesError("Keine Verbindung: $detail")
    data class Http(val status: Int) : FramesError("Der Server antwortet mit Fehler $status.")
    data class Api(val code: Int?, val text: String) : FramesError(text)
    data class Decoding(val detail: String) : FramesError("Die Antwort des Servers ließ sich nicht lesen.")
    data class InvalidUrl(val detail: String) : FramesError("Die Adresse ist ungültig.")
    data object NotLoggedIn : FramesError("Du bist nicht angemeldet.") {
        private fun readResolve(): Any = NotLoggedIn
    }

    /** Stremio sperrt die Anmeldung, bis das Passwort auf stremio.com neu gesetzt ist. */
    val requiresPasswordReset: Boolean
        get() = this is Api && text.lowercase().contains("password needs to be reset")
}

class HttpRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val timeoutSeconds: Long = 20,
)

class HttpResponse(val status: Int, val text: String) {
    val isSuccess: Boolean get() = status in 200..299
}

/** Dünne Schicht über dem Netzwerk, damit sich alles ohne echte Anfragen testen lässt. */
fun interface HttpTransport {
    suspend fun send(request: HttpRequest): HttpResponse
}

/** Antwort auf eine Anfrage, bei der Weiterleitungen nicht verfolgt werden. */
data class RedirectReply(val status: Int, val location: String? = null)

class OkHttpTransport(private val client: OkHttpClient = shared) : HttpTransport {
    override suspend fun send(request: HttpRequest): HttpResponse =
        execute(client.withTimeout(request.timeoutSeconds), request) { response ->
            HttpResponse(response.code, response.body.string())
        }

    companion object {
        val shared: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).build()
        }

        private fun OkHttpClient.withTimeout(seconds: Long): OkHttpClient =
            newBuilder().callTimeout(seconds, TimeUnit.SECONDS).readTimeout(seconds, TimeUnit.SECONDS).build()

        /** Fragt mit HEAD an und folgt der Weiterleitung nicht. */
        suspend fun probe(url: String, headers: Map<String, String>): RedirectReply {
            val client = shared.withTimeout(45).newBuilder().followRedirects(false).followSslRedirects(false).build()
            return execute(client, HttpRequest(url, "HEAD", headers)) { response ->
                val location = response.header("Location")?.let { response.request.url.resolve(it)?.toString() ?: it }
                RedirectReply(response.code, location)
            }
        }

        /** Wird die aufrufende Aufgabe abgebrochen, bricht auch die Anfrage ab. */
        private suspend fun <T> execute(client: OkHttpClient, request: HttpRequest, read: (Response) -> T): T {
            val built = try {
                Request.Builder().url(request.url).apply {
                    request.headers.forEach { (name, value) -> header(name, value) }
                    val type = request.headers["Content-Type"]?.toMediaTypeOrNull()
                    val body = request.body?.encodeToByteArray()?.toRequestBody(type)
                        ?: if (request.method in setOf("POST", "PUT")) ByteArray(0).toRequestBody() else null
                    method(request.method, body)
                }.build()
            } catch (error: IllegalArgumentException) {
                throw FramesError.InvalidUrl("ungültig")
            }
            return suspendCancellableCoroutine { continuation ->
                val call = client.newCall(built)
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (continuation.isActive) continuation.resumeWithException(FramesError.Network(describe(e)))
                    }

                    override fun onResponse(call: Call, response: Response) {
                        val result = runCatching { response.use(read) }
                        if (!continuation.isActive) return
                        result.fold(
                            { continuation.resume(it) },
                            { continuation.resumeWithException(FramesError.Network(describe(it))) },
                        )
                    }
                })
            }
        }

        // Die Meldungen von OkHttp nennen teils Host und Adresse. Beides gehört nicht auf den Bildschirm.
        private fun describe(error: Throwable): String = when (error) {
            is java.net.UnknownHostException -> "Server nicht gefunden"
            is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> "Zeitüberschreitung"
            is java.net.ConnectException -> "Server nicht erreichbar"
            is javax.net.ssl.SSLException -> "Sichere Verbindung fehlgeschlagen"
            else -> "Übertragung abgebrochen"
        }
    }
}

suspend fun HttpTransport.getText(url: String): String {
    val response = send(HttpRequest(url, headers = mapOf("Accept" to "application/json")))
    if (!response.isSuccess) throw FramesError.Http(response.status)
    return response.text
}

// MARK: Adressen

/** Zerlegt eine Adresse. Tolerant gegenüber Zeichen wie „|“, die in Addon-Adressen vorkommen. */
class UrlParts private constructor(
    val scheme: String, val authority: String, val path: String, val query: String?,
) {
    val host: String
        get() {
            val address = authority.substringAfterLast('@')
            return (if (address.startsWith("[")) address.substringAfter('[').substringBefore(']') else address.substringBefore(':')).lowercase()
        }

    val queryItems: List<Pair<String, String>>
        get() = query?.split("&").orEmpty().filter { it.isNotEmpty() }
            .map { decodeComponent(it.substringBefore('=')) to decodeComponent(it.substringAfter('=', "")) }

    companion object {
        private val pattern = Regex("^([A-Za-z][A-Za-z0-9+.\\-]*):(?://([^/?#]*))?([^?#]*)(?:\\?([^#]*))?(?:#(.*))?$")

        fun parse(url: String): UrlParts? {
            val match = pattern.find(url) ?: return null
            val groups = match.groups
            return UrlParts(
                groups[1]!!.value.lowercase(), groups[2]?.value.orEmpty(), groups[3]?.value.orEmpty(), groups[4]?.value,
            )
        }
    }
}

/** Kodiert wie `encodeURIComponent` in JavaScript. */
fun encodeComponent(text: String, keep: String = "-_.!~*'()"): String = buildString {
    for (byte in text.encodeToByteArray()) {
        val char = (byte.toInt() and 0xFF).toChar()
        if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || (char.code < 128 && char in keep)) {
            append(char)
        } else {
            append('%').append("0123456789ABCDEF"[char.code shr 4]).append("0123456789ABCDEF"[char.code and 15])
        }
    }
}

fun decodeComponent(text: String): String = runCatching {
    java.net.URLDecoder.decode(text.replace("+", "%2B"), "UTF-8")
}.getOrDefault(text)

fun withQuery(base: String, query: List<Pair<String, String>>): String =
    if (query.isEmpty()) base else base + "?" + query.joinToString("&") { encodeComponent(it.first) + "=" + encodeComponent(it.second) }

fun formBody(fields: List<Pair<String, String>>): String =
    fields.joinToString("&") { encodeComponent(it.first, "-._~") + "=" + encodeComponent(it.second, "-._~") }

/** Eine brauchbare Adresse oder nichts. */
internal fun validUrl(text: String?): String? = text?.trim()?.takeIf { it.isNotEmpty() && ' ' !in it }
