package io.github.revocx35.kopyo.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.serializer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** [code] is the HTTP status, or one of the negative ones below. The message is fit for the screen. */
class ApiException(val code: Int, message: String, cause: Throwable? = null) : IOException(message, cause) {
    companion object {
        const val UNREACHABLE = 0
        const val AUTHENTIK = -1            // the proxy in front wants an authentik sign-in
        const val CERTIFICATE = -2
        const val NOT_KOPYO = -3
    }
    val offline get() = code == UNREACHABLE
    /** Trying again later can help. */
    val passing get() = code == UNREACHABLE || code == 429 || code >= 500
}

/** Keeps the session cookie with the address it belongs to ("address value"); the app encrypts it. */
interface CookieStore {
    var cookie: String?
}

/** Only Kopyo's session cookie, and only for Kopyo's own address. */
class SessionJar(private val store: CookieStore) : CookieJar {
    @Volatile var server: HttpUrl? = null

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (server?.let { ServerAddress.same(it, url) } != true) return
        val c = cookies.lastOrNull { it.name == NAME } ?: return
        store.cookie = c.value.takeIf { it.isNotEmpty() && c.expiresAt > System.currentTimeMillis() }?.let { "${origin(url)} $it" }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val (home, value) = store.cookie?.split(' ', limit = 2)?.takeIf { it.size == 2 } ?: return emptyList()
        // the session of another server is still there while people sign in to a new one
        if (home != origin(url) || server?.let { ServerAddress.same(it, url) } != true) return emptyList()
        return listOf(Cookie.Builder().name(NAME).value(value).hostOnlyDomain(url.host).path("/").secure().httpOnly().build())
    }

    companion object {
        const val NAME = "__Host-kopyo"
        fun origin(url: HttpUrl) = "${url.scheme}://${url.host}:${url.port}"
    }
}

/** Kopyo's API. The session is the same as a browser's: a cookie, and a CSRF token on every change. */
class KopyoClient(val server: HttpUrl, val http: OkHttpClient) {
    @Volatile private var csrf = ""

    /** Told when the server does not know this session any more. */
    @Volatile var onLost: (() -> Unit)? = null

    /** The server's clock minus this phone's in seconds, as its answers tell (they know whole seconds only). */
    @Volatile var ahead: Double? = null
        private set

    /** Extracting subtitles from a film can take the server minutes. */
    private val patient = http.newBuilder().readTimeout(5, TimeUnit.MINUTES).build()

    fun url(path: String): HttpUrl = server.resolve(path) ?: throw ApiException(UNKNOWN, "Bad address.")
    fun art(imdb: String, what: String, variant: String = ""): String? {
        if (imdb.isEmpty()) return null
        val image = url("/api/img/$imdb/$what")
        return if (variant.isEmpty()) image.toString() else image.newBuilder().addQueryParameter("v", variant).build().toString()
    }
    fun still(imdb: String, season: Int, episode: Int): String? = if (imdb.isEmpty()) null else url("/api/img/$imdb/$season/$episode").toString()

    // -- signing in ----------------------------------------------------------------------------------------------
    suspend fun session(): Session {
        val s = get<Session>("/api/session")
        csrf = s.csrf
        return s
    }

    suspend fun login(username: String, password: String): LoginAnswer =
        send("POST", "/api/login", buildJsonObject { put("username", username.trim()); put("password", password) }, serializer(), open = true)

    suspend fun totp(code: String): LoginAnswer =
        send("POST", "/api/login/totp", buildJsonObject { put("code", code.filterNot { it.isWhitespace() }) }, serializer(), open = true)

    suspend fun logout() {
        send("POST", "/api/logout", JsonObject(emptyMap()), serializer<JsonElement>(), open = true)
        csrf = ""
    }

    // -- the library ---------------------------------------------------------------------------------------------
    suspend fun home(): Home = get("/api/home")
    suspend fun library(): Library = get("/api/library")
    suspend fun title(key: String): Title = get("/api/titles/$key")
    suspend fun similar(key: String): List<Title> = get<Found>("/api/titles/$key/similar").titles
    suspend fun discover(kind: String, sort: String, genre: String, skip: Int): Found =
        get(url("/api/discover").newBuilder().addQueryParameter("kind", kind).addQueryParameter("sort", sort)
            .addQueryParameter("genre", genre).addQueryParameter("skip", skip.toString()).build())
    suspend fun search(q: String): Found = get(url("/api/search").newBuilder().addQueryParameter("q", q).build())

    suspend fun watched(key: String, season: Int?, episode: Int?, watched: Boolean) =
        change("POST", "/api/watched") { put("key", key); season?.let { put("season", it) }; episode?.let { put("episode", it) }; put("watched", watched) }

    /** [at]: when it was there, by the server's clock. */
    suspend fun progress(mediaId: Int, position: Double, at: Double) =
        change("POST", "/api/progress") { put("media_id", mediaId); put("position", maxOf(0.0, position)); put("at", at) }

    // -- requests ------------------------------------------------------------------------------------------------
    suspend fun admActivity(): List<AdmUpdate> = get("/api/adm/activity")
    suspend fun wishes(all: Boolean = false): List<Wish> = get<Wishes>("/api/requests" + if (all) "?all=true" else "").requests
    suspend fun wish(key: String, seasons: List<Int>?): Wish = send("POST", "/api/requests", buildJsonObject {
        put("key", key); seasons?.let { put("seasons", JsonArray(it.map(::JsonPrimitive))) }
    }, serializer())
    suspend fun cancelWish(id: Int) = change("DELETE", "/api/requests/$id")
    suspend fun retryWish(id: Int) = change("POST", "/api/requests/$id/retry")

    // -- playing -------------------------------------------------------------------------------------------------
    suspend fun extras(mediaId: Int): Extras = get("/api/media/$mediaId")
    suspend fun play(mediaId: Int, position: Double, caps: Collection<String>, maxHeight: Int, audio: Int?): Stream =
        send("POST", "/api/play", buildJsonObject {
            put("media_id", mediaId); put("position", position); put("caps", JsonArray(caps.map(::JsonPrimitive))); put("max_height", maxHeight)
            audio?.let { put("audio", it) }
        }, serializer(), slow = true)
    suspend fun seek(stream: String, position: Double, maxHeight: Int, audio: Int?): Stream =
        send("POST", "/api/play/$stream/seek", buildJsonObject { put("position", position); put("max_height", maxHeight); audio?.let { put("audio", it) } },
            serializer(), slow = true)
    suspend fun ping(stream: String, position: Double) = change("POST", "/api/play/$stream/ping") { put("position", maxOf(0.0, position)) }
    suspend fun stop(stream: String) = change("DELETE", "/api/play/$stream")

    // -- subtitles -----------------------------------------------------------------------------------------------
    suspend fun cues(mediaId: Int, ref: String): List<Cue> = cuesFrom(get<JsonObject>("/api/media/$mediaId/subtitles/$ref", slow = true))
    suspend fun subtitles(key: String): SubStatus = get("/api/titles/$key/subtitles")
    /** For a show always every season and episode, [first] (the file being watched) before the others. */
    suspend fun fetchSubtitles(key: String, lang: String, first: Int = 0): SubStatus =
        send("POST", "/api/titles/$key/subtitles", buildJsonObject {
            put("languages", JsonArray(listOf(JsonPrimitive(lang)))); if (first != 0) put("first", first)
        }, serializer())
    suspend fun otherSubtitles(mediaId: Int, ref: String) = change("POST", "/api/media/$mediaId/subtitles/$ref/another")
    suspend fun delay(mediaId: Int, lang: String, d: SubDelay) =
        change("PUT", "/api/media/$mediaId/delay") { put("lang", lang); put("seconds", d.seconds); put("scope", d.scope) }

    // -- dubs ----------------------------------------------------------------------------------------------------
    suspend fun fetchDub(key: String, lang: String, first: Int = 0): DubQueued =
        send("POST", "/api/titles/$key/dubs", buildJsonObject {
            put("lang", lang); if (first != 0) put("first", first)
        }, serializer())
    suspend fun mediaDubs(mediaId: Int): MediaDubs = get("/api/media/$mediaId/dubs")

    // -- files for this phone ------------------------------------------------------------------------------------
    suspend fun offlineOptions(mediaId: Int): OfflineOptions = get("/api/media/$mediaId/offline")
    suspend fun offlineJobs(): List<OfflineJob> = get<OfflineJobs>("/api/offline").jobs
    suspend fun offlineCreate(mediaId: Int, height: Int, codec: String, audio: Int?): OfflineJob = send("POST", "/api/offline", buildJsonObject {
        put("media_id", mediaId); put("height", height); if (height > 0) put("codec", codec); audio?.let { put("audio", it) }
    }, serializer())
    suspend fun offlineDrop(id: String) = change("DELETE", "/api/offline/$id")

    /** The file from byte [from] on. The caller closes the response. */
    suspend fun offlineFile(id: String, from: Long): Response =
        raw(Request.Builder().url(url("/api/offline/$id/file")).header("Accept-Encoding", "identity").apply { if (from > 0) header("Range", "bytes=$from-") }.build(), http)

    suspend fun bytes(path: String): ByteArray = raw(Request.Builder().url(url(path)).build(), http).use { r -> withContext(Dispatchers.IO) { r.body.bytes() } }

    // -- admin ---------------------------------------------------------------------------------------------------
    suspend fun adminSettings(): AdminSettings = get("/api/admin/settings")
    suspend fun adminSaveSettings(section: String, body: JsonObject): AdminSettings = send("PUT", "/api/admin/settings/$section", body, serializer())
    suspend fun adminSaveLibraries(libraries: List<LibraryFolder>): AdminSettings = send("PUT", "/api/admin/libraries", buildJsonObject {
        put("libraries", JsonArray(libraries.map { buildJsonObject { put("kind", it.kind); put("path", it.path) } }))
    }, serializer())
    suspend fun adminLibrary(): AdminLibrary = get("/api/admin/library")
    suspend fun adminScanLibrary() = change("POST", "/api/admin/library/scan")
    suspend fun adminMatchTitle(titleId: Int, imdb: String) = change("POST", "/api/admin/library/match") { put("title_id", titleId); put("imdb", imdb) }
    suspend fun adminFolders(path: String): FolderListing = get(url("/api/admin/folders").newBuilder().addQueryParameter("path", path).build())
    suspend fun adminPlaying(): PlayingResponse = get("/api/admin/playing")
    suspend fun adminUsers(): List<AdminUser> = get<AdminUsers>("/api/admin/users").users
    suspend fun adminAddUser(username: String, password: String, role: String = "member"): AdminUser =
        send("POST", "/api/admin/users", buildJsonObject { put("username", username.trim()); put("password", password); put("role", role) }, serializer())
    suspend fun adminEditUser(id: Int, role: String? = null, disabled: Boolean? = null, password: String? = null): AdminUser =
        send("PATCH", "/api/admin/users/$id", buildJsonObject {
            role?.let { put("role", it) }; disabled?.let { put("disabled", it) }; password?.let { put("password", it) }
        }, serializer())
    suspend fun adminDeleteUser(id: Int) = change("DELETE", "/api/admin/users/$id")
    suspend fun adminTestService(what: String): ServiceTest = send("POST", "/api/admin/test/$what", JsonObject(emptyMap()), serializer())
    suspend fun adminJellyfin(): JellyfinInfo = get("/api/admin/jellyfin")
    suspend fun adminLinkJellyfin(userId: Int, jellyfinUser: String) = change("PUT", "/api/admin/jellyfin/links/$userId") { put("jellyfin_user", jellyfinUser) }
    suspend fun adminSubtitles(): AdminSubtitles = get("/api/admin/subtitles")
    suspend fun adminFillSubtitles(): AdminSubtitles = send("POST", "/api/admin/subtitles/fill", JsonObject(emptyMap()), serializer())
    suspend fun adminGiveToAdm(requestId: Int, runner: String, model: String): Wish =
        send("POST", "/api/admin/requests/$requestId/adm", buildJsonObject { put("runner", runner); put("model", model) }, serializer())
    suspend fun adminTakeBackFromAdm(requestId: Int): Wish = send("POST", "/api/admin/requests/$requestId/back", JsonObject(emptyMap()), serializer())

    // -- adm -----------------------------------------------------------------------------------------------------
    suspend fun adminAdm(): AdmState = get("/api/admin/adm")
    suspend fun adminSaveAdm(body: JsonObject): AdmState = send("PUT", "/api/admin/adm", body, serializer())
    suspend fun adminTestTelerouter(): ServiceTest = send("POST", "/api/admin/adm/test", JsonObject(emptyMap()), serializer())
    suspend fun adminHostKey(host: String, port: Int): AdmHostKey = send("POST", "/api/admin/adm/hostkey", buildJsonObject { put("host", host); put("port", port) }, serializer())
    suspend fun adminAddMachine(body: JsonObject): AdmState = send("POST", "/api/admin/adm/machines", body, serializer())
    suspend fun adminEditMachine(id: String, body: JsonObject): AdmState = send("PUT", "/api/admin/adm/machines/$id", body, serializer())
    suspend fun adminDeleteMachine(id: String): AdmState = send("DELETE", "/api/admin/adm/machines/$id", JsonObject(emptyMap()), serializer())
    suspend fun adminTestMachine(id: String): AdmMachineTest = send("POST", "/api/admin/adm/machines/$id/test", JsonObject(emptyMap()), serializer(), slow = true)
    suspend fun adminAdmJob(id: String): AdmJob = get("/api/admin/adm/jobs/$id")

    // -- the wire ------------------------------------------------------------------------------------------------
    private suspend inline fun <reified T> get(path: String, slow: Boolean = false): T = get(url(path), slow)
    private suspend inline fun <reified T> get(url: HttpUrl, slow: Boolean = false): T = decode(raw(Request.Builder().url(url).build(), if (slow) patient else http), serializer())

    private suspend fun change(method: String, path: String, body: JsonObjectBuilder.() -> Unit = {}) {
        send(method, path, buildJsonObject(body), serializer<JsonElement>())
    }

    /** [open]: no session needed yet, so none is asked for. */
    private suspend fun <T> send(method: String, path: String, body: JsonObject, type: KSerializer<T>, open: Boolean = false, slow: Boolean = false): T {
        fun request() = Request.Builder().url(url(path)).header("X-CSRF-Token", csrf)
            .method(method, if (method == "DELETE") null else body.toString().toRequestBody(JSON)).build()
        if (!open && csrf.isEmpty()) session()
        val client = if (slow) patient else http
        return try {
            decode(raw(request(), client), type)
        } catch (e: ApiException) {
            if (open || e.code != 403) throw e
            // the token belongs to a session that was renewed meanwhile
            val old = csrf
            session()
            if (csrf == old || csrf.isEmpty()) throw e
            decode(raw(request(), client), type)
        }
    }

    private suspend fun <T> decode(r: Response, type: KSerializer<T>): T = withContext(Dispatchers.IO) {
        r.use {
            val text = try { it.body.string() } catch (e: IOException) { throw translate(e) }
            try { KopyoJson.decodeFromString(type, text) } catch (e: IllegalArgumentException) {
                throw ApiException(ApiException.NOT_KOPYO, "That address does not answer like Kopyo.", e)
            }
        }
    }

    /** A successful answer, or an [ApiException]. */
    private suspend fun raw(request: Request, client: OkHttpClient): Response {
        val r = try { client.newCall(request).await() } catch (e: IOException) { throw translate(e) }
        if (r.networkResponse != null && r.cacheResponse == null) r.headers.getDate("Date")?.let { ahead = it.time / 1000.0 + 0.5 - System.currentTimeMillis() / 1000.0 }
        if (r.isSuccessful) return r
        val detail = withContext(Dispatchers.IO) {
            r.use { runCatching { it.peekBody(8192).string() }.getOrDefault("") }
        }.let { t -> runCatching { (KopyoJson.parseToJsonElement(t).jsonObject["detail"] as? JsonPrimitive)?.contentOrNull }.getOrNull() }
        if (r.code == 401 && !request.url.encodedPath.startsWith("/api/login")) onLost?.invoke()
        throw ApiException(r.code, detail ?: when (r.code) {
            401 -> "Sign in first."
            404 -> "That is not there."
            502, 503, 504 -> "Kopyo does not answer right now."
            else -> "The server answered with an error (${r.code})."
        })
    }

    companion object {
        private const val UNKNOWN = -9
        private val JSON = "application/json".toMediaType()

        fun translate(e: IOException): ApiException {
            if (e is ApiException) return e
            val all = generateSequence<Throwable>(e) { it.cause }.take(6).flatMap { sequenceOf(it) + it.suppressed.asSequence() }.toList()
            return when {
                all.any { it is AuthentikRequiredException } -> ApiException(ApiException.AUTHENTIK, "This server is protected by authentik.", e)
                all.any { it is SSLException } -> ApiException(ApiException.CERTIFICATE, "The server's certificate is not trusted.", e)
                else -> ApiException(ApiException.UNREACHABLE, "Kopyo can't be reached. Check your connection.", e)
            }
        }

        fun cuesFrom(o: JsonObject): List<Cue> = o["cues"]?.jsonArray.orEmpty().mapNotNull {
            runCatching { it.jsonArray.let { c -> Cue(c[0].jsonPrimitive.content.toDouble(), c[1].jsonPrimitive.content.toDouble(), c[2].jsonPrimitive.content) } }.getOrNull()
        }
    }
}

suspend fun Call.await(): Response = suspendCancellableCoroutine { c ->
    c.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { if (!c.isCancelled) c.resumeWithException(e) }
        // Too late, nobody waits any more. That is noticed on the main thread, where Android forbids closing a connection.
        override fun onResponse(call: Call, response: Response) = c.resume(response) { _, r, _ -> Dispatchers.IO.dispatch(EmptyCoroutineContext) { r.close() } }
    })
}
