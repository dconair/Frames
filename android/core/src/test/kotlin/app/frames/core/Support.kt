package app.frames.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.fail

fun fixture(name: String): String = object {}.javaClass.getResource("/$name.json")!!.readText()

/** Beantwortet Anfragen aus einer Tabelle und merkt sich, was gefragt wurde. */
class MockTransport : HttpTransport {
    private val routes = mutableListOf<Triple<String, Int, String>>()
    val requests: MutableList<HttpRequest> = java.util.Collections.synchronizedList(mutableListOf())

    /** `match` ist ein Teil der Adresse. Der erste passende Eintrag gewinnt. */
    fun on(match: String, json: String, status: Int = 200) = apply { routes.add(Triple(match, status, json)) }

    override suspend fun send(request: HttpRequest): HttpResponse {
        requests.add(request)
        val route = routes.firstOrNull { it.first in request.url } ?: throw FramesError.Network("keine Antwort hinterlegt")
        return HttpResponse(route.second, route.third)
    }
}

/** Antwortet über eine Funktion, damit sich Abläufe mit wechselndem Zustand nachspielen lassen. */
class ScriptedTransport(private val handler: (HttpRequest) -> Pair<Int, String>) : HttpTransport {
    val requests: MutableList<HttpRequest> = java.util.Collections.synchronizedList(mutableListOf())

    override suspend fun send(request: HttpRequest): HttpResponse {
        requests.add(request)
        val (status, body) = handler(request)
        return HttpResponse(status, body)
    }

    val paths: List<String> get() = requests.map { "${it.method} ${it.path}" }
}

val HttpRequest.path: String get() = UrlParts.parse(url)!!.path

fun addon(
    name: String, base: String = "https://addon.example", resources: List<String> = listOf("stream"),
    types: List<String> = listOf("movie", "series"), idPrefixes: List<String>? = listOf("tt"), catalogs: List<ManifestCatalog> = emptyList(),
) = InstalledAddon(
    "$base/manifest.json",
    AddonManifest("test.$name", name, types = types, resources = resources.map { ManifestResource(it) }, idPrefixes = idPrefixes, catalogs = catalogs),
)

inline fun <reified T : Throwable> expect(crossinline block: suspend () -> Unit): T = runBlocking {
    try {
        block()
    } catch (error: Throwable) {
        if (error is T) return@runBlocking error
        throw AssertionError("Falscher Fehler: $error")
    }
    fail("Erwartet einen Fehler vom Typ ${T::class.simpleName}")
    error("unerreichbar")
}
