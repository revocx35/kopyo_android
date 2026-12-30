package io.github.revocx35.kopyo.data

import io.github.revocx35.kopyo.core.AdmNotices
import android.content.Context
import android.net.ConnectivityManager
import android.os.StatFs
import coil3.SingletonImageLoader
import io.github.revocx35.kopyo.BuildConfig
import io.github.revocx35.kopyo.core.ApiException
import io.github.revocx35.kopyo.core.Authentik
import io.github.revocx35.kopyo.core.CookieStore
import io.github.revocx35.kopyo.core.Downloads
import io.github.revocx35.kopyo.core.Extras
import io.github.revocx35.kopyo.core.KopyoClient
import io.github.revocx35.kopyo.core.ServerAddress
import io.github.revocx35.kopyo.core.SessionJar
import io.github.revocx35.kopyo.core.SubDelay
import io.github.revocx35.kopyo.core.User
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Everything the app shares. One server, one account. */
class AppGraph(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val prefs = Prefs(context)
    val caps = Caps(context)
    val trust = ServerTrust(context)

    /** For authentik itself: the system's certificates, no cookies, nothing of Kopyo's. */
    private val plain = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).followRedirects(false).build()
    val authentik = Authentik(KeystoreAuthentikStore(context), plain)

    private val session = object : CookieStore {
        private val box = KeystoreBox(context, "session.bin", "kopyo_session")
        private var loaded = false
        override var cookie: String? = null
            get() = synchronized(this) { if (!loaded) { field = box.read(); loaded = true }; field }
            set(v) = synchronized(this) { loaded = true; if (field != v) { field = v; box.write(v) } }
    }
    private val jar = SessionJar(session)

    /** The only client that talks to Kopyo: API, pictures, video and downloads. */
    val http: OkHttpClient = OkHttpClient.Builder()
        .sslSocketFactory(trust.socketFactory, trust)
        .hostnameVerifier(trust.hostnameVerifier)
        .cookieJar(jar)
        .followRedirects(false)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor { it.proceed(it.request().newBuilder().header("User-Agent", "Kopyo Android ${BuildConfig.VERSION_NAME}").build()) }
        .addInterceptor(authentik.interceptor)
        .addNetworkInterceptor(authentik.networkInterceptor)
        .build()

    private val videos = File(context.filesDir, "offline")
    val downloads = Downloads(videos, { free() }, disk = Executors.newSingleThreadExecutor())

    /** Closes the player, wherever it is. Set while there is one. */
    var stopPlayer: (() -> Unit)? = null
    fun free(): Long = runCatching { StatFs(context.filesDir.path).availableBytes }.getOrDefault(0L)

    val client = MutableStateFlow<KopyoClient?>(null)
    /** Null: nobody is signed in. Kept while the server is away. */
    // Shared by the main and player activities so switching screens does not repeat a toast.
    val admNotices = AdmNotices()
    val me = MutableStateFlow<User?>(null)
    val serverVersion = MutableStateFlow("")
    /** Why the server can't be used right now, if so. */
    val trouble = MutableStateFlow<ApiException?>(null)

    fun start() {
        downloads.owner = prefs.owner
        val url = prefs.server.toHttpUrlOrNull() ?: return
        connect(url)
        if (session.cookie != null && prefs.username.isNotEmpty()) {
            me.value = User(username = prefs.username, role = prefs.role)
            scope.launch { refresh() }
        }
    }

    /** Point the app at a server. Its session is only known after [refresh] or a sign-in. */
    fun connect(url: HttpUrl): KopyoClient {
        client.value?.let { if (ServerAddress.same(it.server, url)) return it }
        jar.server = url
        trust.serverHost = url.host
        return KopyoClient(url, http).also {
            it.onLost = { scope.launch { if (client.value === it && me.value != null) { me.value = null; trouble.value = null } } }
            client.value = it
        }
    }

    /** Ask the server who we are. True when signed in. */
    suspend fun refresh(): Boolean {
        val c = client.value ?: return false
        return try {
            val s = c.session()
            if (client.value !== c) return false                // another server was chosen meanwhile
            trouble.value = null
            serverVersion.value = s.version
            c.ahead?.let { if (abs(it - prefs.ahead) > 2) prefs.ahead = it }
            val u = s.user
            if (s.logged_in && u != null) {
                if (prefs.server != c.server.toString()) prefs.server = c.server.toString()
                prefs.username = u.username
                prefs.role = u.role
                val owner = "${s.server.ifEmpty { SessionJar.origin(c.server) }}/${u.id}"
                if (owner != downloads.owner) {
                    // somebody else: nothing of the last account may go on under this name
                    stopPlayer?.invoke()
                    DownloadWorker.cancel(context)
                    downloads.idle()
                    prefs.owner = owner
                    downloads.owner = owner
                }
                me.value = u
                if (downloads.hasWork && !downloads.busy) DownloadWorker.enqueue(this)
                scope.launch { flush() }
                true
            } else { me.value = null; false }
        } catch (e: ApiException) {
            trouble.value = e
            false
        }
    }

    /** Somewhere in the app the server did or did not answer. */
    fun heard(e: ApiException?) {
        if (e == null) { if (trouble.value != null) scope.launch { refresh() } } else if (e.code <= 0) trouble.value = e
    }

    suspend fun signOut() {
        val c = client.value
        stopPlayer?.invoke()                                    // tells its place, so before anything else
        DownloadWorker.cancel(context)
        runCatching { flush() }
        runCatching { c?.logout() }
        downloads.idle()
        withContext(Dispatchers.IO) { authentik.signOut(); downloads.clear(downloads.owner) }
        session.cookie = null
        prefs.forgetAccount()
        downloads.owner = ""
        SingletonImageLoader.get(context).run { memoryCache?.clear(); withContext(Dispatchers.IO) { diskCache?.clear() } }
        me.value = null
    }

    // -- where people are --------------------------------------------------------------------------------------------
    /** [owner]: who was watching, which need not be who is signed in by now. */
    fun saw(mediaId: Int, position: Double, owner: String) {
        val at = System.currentTimeMillis() / 1000.0 + prefs.ahead
        if (owner != downloads.owner) return
        downloads.saw(mediaId, position, at, owner)
        scope.launch {
            flush()
        }
    }

    /** A subtitle delay, for the server and for what is on this phone. */
    fun delay(x: Extras, lang: String, d: SubDelay, owner: String) {
        if (owner != downloads.owner) return
        val before = keeping
        keeping = scope.launch {
            before?.join()
            withContext(Dispatchers.IO) { downloads.delay(x, lang, d, owner) }
            flush()
        }
    }
    private var keeping: Job? = null

    /** Until the last delay is kept: the next episode asks for it at once. Not for long, the server may be away. */
    suspend fun kept() { withTimeoutOrNull(2000) { keeping?.join() } }

    suspend fun flush() {
        val c = client.value ?: return
        if (me.value != null) withContext(Dispatchers.IO) { runCatching { downloads.flush(c, downloads.owner) } }
    }

    /** Why downloads can't go on right now, in words, or "". */
    val held: String
        get() = when {
            context.getSystemService(ConnectivityManager::class.java).activeNetwork == null -> "Waiting for a connection"
            prefs.wifiOnly && metered -> "Waiting for Wi-Fi"
            else -> ""
        }

    val metered: Boolean get() = context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
}
