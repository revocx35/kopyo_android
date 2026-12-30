package io.github.revocx35.kopyo.core

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer

/** The part of Kopyo that downloads need, over TLS, with the same rules for cookie, CSRF token and ranges. */
class FakeKopyo : AutoCloseable {
    val cert = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
    private val web = MockWebServer()
    val film = ByteArray(3_000_000) { (it * 31 % 251).toByte() }
    val jobs = linkedMapOf<String, String>()                  // id -> state
    val asked = mutableListOf<String>()
    val ranges = mutableListOf<String?>()
    val progress = mutableListOf<String>()
    val delays = mutableListOf<String>()
    var known = "{}"                                          // the delays the server tells
    var csrf = "token-1"
    var sent = film
    var cutAfter = 0                                          // break the next transfer after so many bytes
    var totp = false
    @Volatile var down = false
    @Volatile var slow = false
    @Volatile var failing = false                             // every conversion
    var shift = 0                                             // answer the next range from this many bytes earlier
    private var serial = 0

    init {
        web.useHttps(HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory())
        web.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answer(request)
        }
        web.start()
    }

    val url get() = web.url("/")
    val store = object : CookieStore { override var cookie: String? = null }

    fun signedIn() { store.cookie = SessionJar.origin(url) + " abc" }

    fun client(): KopyoClient {
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val jar = SessionJar(store).apply { server = url }
        return KopyoClient(url, OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager).cookieJar(jar).build())
    }

    private fun json(text: String, code: Int = 200) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").setHeader("Date", java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC))).body(text)

    /** One at a time: several connections ask at once, and an answer that fails halfway never arrives. */
    @Synchronized private fun answer(r: RecordedRequest): MockResponse {
        val path = r.url.encodedPath
        val body = r.body?.utf8().orEmpty()
        asked += "${r.method} $path"
        if (down) return json("""{"detail":"Down."}""", 503).build()
        if (path == "/api/login") {
            if ("right" !in body) return json("""{"detail":"Wrong username or password."}""", 401).build()
            return json("""{"ok":true,"totp_needed":$totp}""").addHeader("Set-Cookie", "__Host-kopyo=abc; Max-Age=1000; Path=/; Secure; HttpOnly; SameSite=strict")
                .addHeader("Set-Cookie", "other=1; Path=/").build()
        }
        val signedIn = r.headers["Cookie"] == "__Host-kopyo=abc"
        if (path == "/api/session") return json(if (signedIn) """{"logged_in":true,"csrf":"$csrf","user":{"id":1,"username":"alex","role":"admin"},"version":"9"}""" else """{"logged_in":false}""").build()
        if (!signedIn) return json("""{"detail":"Sign in first."}""", 401).build()
        if (r.method != "GET" && r.headers["X-CSRF-Token"] != csrf) return json("""{"detail":"Reload the page and try again."}""", 403).build()
        val id = path.split('/').getOrElse(3) { "" }
        return when {
            path.endsWith("/delay") -> { delays += path.split('/')[3] + " " + body; json("""{"delays":{}}""") }
            path == "/api/progress" -> { progress += body; json("""{"watched":false}""") }
            path.endsWith("/offline") && path.startsWith("/api/media/") ->
                json("""{"media_id":$id,"duration":100,"smaller":[{"height":720,"codec":"h264","size":2900000},{"height":480,"codec":"h264","size":900}],
                    "original":{"size":9000000,"height":1080,"codec":"hevc"},"audios":[{"index":1,"lang":"en","default":true},{"index":2,"lang":"tr"}]}""")
            path == "/api/offline" && r.method == "POST" -> { val j = "job${++serial}"; jobs[j] = if (failing) "failed" else "waiting"; json("""{"id":"$j","state":"waiting","size":0}""") }
            path == "/api/offline" -> {
                val out = jobs.entries.joinToString(",") { (k, s) -> """{"id":"$k","state":"$s","size":${film.size},"progress":0.5,"error":"${if (s == "failed") "Broken." else ""}"}""" }
                jobs.entries.forEach { if (it.value == "waiting") it.setValue("converting") else if (it.value == "converting") it.setValue("ready") }
                json("""{"jobs":[$out]}""")
            }
            path.startsWith("/api/offline/") && r.method == "DELETE" -> { jobs -= id; json("""{"ok":true}""") }
            path.endsWith("/file") -> {
                if (jobs[id] != "ready") return json("""{"detail":"Gone."}""", 404).build()
                val range = r.headers["Range"]
                ranges += range
                val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                val start = if (range == null) 0 else from - shift
                val part = sent.copyOfRange(start, start + sent.size - from)
                val b = MockResponse.Builder().code(if (range == null) 200 else 206)
                if (range != null) b.addHeader("Content-Range", "bytes $start-${start + sent.size - from - 1}/${sent.size}").also { shift = 0 }
                if (cutAfter > 0) {
                    b.body(Buffer().write(part, 0, cutAfter)).setHeader("Content-Length", part.size.toString()).onResponseEnd(mockwebserver3.SocketEffect.ShutdownConnection)
                    cutAfter = 0
                } else b.body(Buffer().write(part))
                if (slow) b.throttleBody(200_000, 100, java.util.concurrent.TimeUnit.MILLISECONDS)
                b
            }
            path.startsWith("/api/titles/") && path.endsWith("/dubs") && r.method == "POST" -> json("""{"id":7,"state":"working","queued":1}""")
            path.startsWith("/api/media/") && path.endsWith("/dubs") -> json("""{"audios":[{"index":1,"lang":"en","title":"","channels":2,"codec":"aac","source":"video"},{"index":-3,"lang":"tr","title":"Turkish","channels":6,"codec":"ac3","source":"adm"}],"active":[]}""")
            path.startsWith("/api/media/") && path.contains("/subtitles/") -> json("""{"cues":[[1.0,2.5,"Hello"],[2.0,4,"there"]]}""")
            path.startsWith("/api/media/") -> json("""{"media_id":$id,"now":5,"title":"X","duration":100,"languages":["tr"],"markers":{"credits":[90,99]},"key":"tt1","kind":"show","season":${if (id.toInt() > 20) 2 else 1},"episode":${id.toInt() % 10},"delays":$known,"names":{"tr":"Turkish"},
                "subtitles":[{"ref":"s1","lang":"tr"},{"ref":"e3","lang":"fi"}]}""")
            path.startsWith("/api/img/") -> MockResponse.Builder().code(404)
            path == "/api/admin/settings" -> json("""{"libraries":[{"kind":"movies","path":"/media/movies"}],"native":{"countries":["TR"],"token_set":false},"radarr":{"url":"http://192.168.1.20:7878","api_key_set":true},"playback":{"gpu":"auto","max_transcodes":4,"offline_gb":10,"detect_intros":true,"skip_mode":"button"},"security":{"session_idle_days":14,"session_absolute_days":60},"countries":{"TR":"Turkey","US":"United States"},"languages":{"en":"English","tr":"Turkish"},"media_roots":["/media"]}""")
            path.startsWith("/api/admin/settings/") && r.method == "PUT" -> json("""{"libraries":[],"native":{"countries":["TR"],"token_set":false},"playback":{"gpu":"vaapi","max_transcodes":6,"offline_gb":20,"detect_intros":false,"skip_mode":"auto"},"security":{"session_idle_days":30,"session_absolute_days":90},"countries":{"TR":"Turkey"},"languages":{"en":"English"},"media_roots":["/media"]}""")
            path == "/api/admin/libraries" && r.method == "PUT" -> json("""{"libraries":[{"kind":"movies","path":"/media/movies"}],"media_roots":["/media"]}""")
            path == "/api/admin/library" -> json("""{"movies":12,"shows":3,"files":40,"bytes":50000000000,"scanning":false,"last":{"at":1700000000},"roots":["/media"],"unmatched":[{"id":9,"title":"Mystery","kind":"movie","folder":"Mystery (2024)"}]}""")
            path == "/api/admin/library/scan" && r.method == "POST" -> json("""{"ok":true}""")
            path == "/api/admin/library/match" && r.method == "POST" -> json("""{"ok":true}""")
            path == "/api/admin/folders" -> json("""{"path":"/media","folders":["/media/movies","/media/shows"]}""")
            path == "/api/admin/playing" -> json("""{"sessions":[{"user":"alex","title":"Film","kind":"movie","mode":"transcode","height":720,"on":"VAAPI","position":120,"duration":3600}],"gpu":{"kind":"vaapi","name":"Intel","tried":[]}}""")
            path == "/api/admin/users" && r.method == "GET" -> json("""{"users":[{"id":1,"username":"alex","role":"admin","disabled":false,"totp_enabled":false}]}""")
            path == "/api/admin/users" && r.method == "POST" -> json("""{"id":2,"username":"sam","role":"member","disabled":false,"totp_enabled":false}""")
            path.startsWith("/api/admin/users/") && r.method == "PATCH" -> json("""{"id":2,"username":"sam","role":"admin","disabled":false,"totp_enabled":false}""")
            path.startsWith("/api/admin/users/") && r.method == "DELETE" -> json("""{"ok":true}""")
            path.startsWith("/api/admin/test/") && r.method == "POST" -> json("""{"ok":true,"message":"Connected, version 5.0","version":"5.0","profiles":[{"id":1,"name":"HD-1080p"}],"roots":["/movies"]}""")
            path == "/api/admin/jellyfin" -> json("""{"jellyfin_users":[{"id":"jf1","name":"Alex"}],"people":[{"id":1,"username":"alex","jellyfin_user":"jf1","jellyfin_name":"Alex","at":1700000000,"matched":5,"problem":""}]}""")
            path.startsWith("/api/admin/jellyfin/links/") && r.method == "PUT" -> json("""{"ok":true}""")
            path == "/api/admin/subtitles" -> json("""{"languages":[{"lang":"en","total":10,"have":8,"working":0,"none":2}],"now":"","trouble":""}""")
            path == "/api/admin/subtitles/fill" && r.method == "POST" -> json("""{"languages":[{"lang":"en","total":10,"have":8,"working":2,"none":0}],"now":"Film","trouble":""}""")
            path == "/api/admin/requests/5/adm" && r.method == "POST" -> json("""{"id":5,"title":"Film","state":"adm","key":"tt1"}""")
            path == "/api/admin/requests/5/back" && r.method == "POST" -> json("""{"id":5,"title":"Film","state":"downloading","key":"tt1"}""")
            path == "/api/admin/adm" && (r.method == "GET" || r.method == "PUT") -> json("""{"telerouter":{"url":"https://tr.lan:8443","token_set":true},"agent":{"adm_url":"https://kopyo.lan:8460","guidance":"1080p","max_concurrent":2,"job_timeout_hours":12,"default_runner":"m1","telerouter_model":""},"machines":[{"id":"m1","name":"nas","host":"192.168.1.5","port":22,"username":"agent","host_key":"ssh-ed25519 AAAA","kind":"claude","agent":"Claude Code","enabled":true,"status":{"error":""}}],"runners":[{"id":"m1","name":"nas","agent":"Claude Code","label":"Claude Code on nas","models":["sonnet","opus"],"problem":""}],"public_key":"ssh-ed25519 BBBB","problem":"","suggested_url":"https://kopyo.lan:8460"}""")
            path == "/api/admin/adm/test" && r.method == "POST" -> json("""{"ok":true,"message":"Connected. Machines: nas"}""")
            path == "/api/admin/adm/hostkey" && r.method == "POST" -> json("""{"host_key":"ssh-ed25519 AAAA","fingerprint":"SHA256:abc"}""")
            path == "/api/admin/adm/machines" && r.method == "POST" -> json("""{"machines":[{"id":"m2","name":"box","host":"192.168.1.6","port":22,"username":"bot","kind":"codex","agent":"Codex","enabled":true}],"runners":[],"public_key":"ssh-ed25519 BBBB"}""")
            path.startsWith("/api/admin/adm/machines/") && path.endsWith("/test") && r.method == "POST" -> json("""{"ok":true,"message":"Signed in."}""")
            path.startsWith("/api/admin/adm/machines/") && (r.method == "PUT" || r.method == "DELETE") -> json("""{"machines":[],"runners":[],"public_key":"ssh-ed25519 BBBB"}""")
            path.startsWith("/api/admin/adm/jobs/") -> json("""{"id":"j1","title":"Film","state":"working","agent":"Claude Code on nas","message":"Looking","screen":"$ ls","events":[{"at":1700000000,"kind":"progress","text":"Started"}]}""")
            else -> json("""{"detail":"No such title."}""", 404)
        }.build()
    }

    override fun close() = web.close()
}
