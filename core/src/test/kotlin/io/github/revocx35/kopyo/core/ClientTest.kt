package io.github.revocx35.kopyo.core

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertNotEquals
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ClientTest {
    @Test fun admToasts() {
        val notices = AdmNotices()
        val done = AdmUpdate("old", "Finished", true)
        val job = AdmUpdate("current", "Searching")
        val jobs = listOf(done, job)
        assertEquals("Searching", notices.next("server", 1, jobs))
        assertEquals("Searching", notices.next("server", 1, jobs))
        assertEquals("Downloading", notices.next("server", 1, listOf(job.copy(text = "Downloading"))))
        assertEquals("Finished", notices.next("server", 1, listOf(done.copy(id = job.id))))
        assertNull(notices.next("server", 2, listOf(done)))
    }

    private val kopyo = FakeKopyo()
    @After fun close() = kopyo.close()

    @Test fun `native posters and logos do not reuse the English cache entry`() {
        val c = kopyo.client()
        val result = kotlinx.serialization.json.Json.decodeFromString<Found>(
            """{"titles":[{"imdb":"tt8442644","title":"Organize İşler: Sazan Sarmalı","art_variant":"ab1234"},{"imdb":"tt8442644"}]}"""
        )
        val (native, legacy) = result.titles
        for (kind in listOf("poster", "logo")) {
            val path = "/api/img/tt8442644/$kind"
            assertEquals(c.url(path).toString(), c.art(legacy.imdb, kind, legacy.art_variant))
            assertEquals(c.url("$path?v=ab1234").toString(), c.art(native.imdb, kind, native.art_variant))
        }
    }

    private suspend fun code(f: suspend () -> Unit): Int = try { f(); fail("no error"); 0 } catch (e: ApiException) { e.code }

    @Test fun `signing in keeps only Kopyo's cookie`() = runBlocking {
        val c = kopyo.client()
        try { c.login("alex", "wrong"); fail() } catch (e: ApiException) { assertEquals("Wrong username or password.", e.message) }
        assertNull(kopyo.store.cookie)
        c.login("alex", "right")
        assertEquals(SessionJar.origin(kopyo.url) + " abc", kopyo.store.cookie)
        assertTrue("the clock of the server is read from its answers", kotlin.math.abs(c.ahead!!) < 5)
        assertEquals("alex", c.session().user?.username)
    }

    /** Android ends the app when its main thread closes a connection. */
    @Test fun `an answer nobody waits for any more is closed on another thread`() = runTest {
        val closedOn = CompletableFuture<Thread>()
        val body = object : ForwardingSource(Buffer()) { override fun close() { closedOn.complete(Thread.currentThread()) } }.buffer().asResponseBody(null, -1)
        lateinit var answer: Callback
        val call = Proxy.newProxyInstance(Call::class.java.classLoader, arrayOf(Call::class.java)) { _, m, args -> if (m.name == "enqueue") answer = args[0] as Callback; null } as Call
        val job = launch { call.await() }
        runCurrent()
        answer.onResponse(call, Response.Builder().request(Request.Builder().url("https://kopyo.example/").build()).protocol(Protocol.HTTP_1_1).code(200).message("").body(body).build())
        job.cancel()                                  // the screen is left while the answer is on its way to it
        runCurrent()
        assertNotEquals(Thread.currentThread(), closedOn.get(5, TimeUnit.SECONDS))
    }

    @Test fun `the cookie goes to Kopyo only`() {
        kopyo.store.cookie = "https://kopyo.example:443 abc"
        val jar = SessionJar(kopyo.store).apply { server = "https://kopyo.example/".toHttpUrl() }
        assertEquals(1, jar.loadForRequest("https://kopyo.example/api".toHttpUrl()).size)
        listOf("https://kopyo.example:8460/", "http://kopyo.example/", "https://evil.example/", "https://a.kopyo.example/").forEach {
            assertTrue(it, jar.loadForRequest(it.toHttpUrl()).isEmpty())
        }
        // signing in to another server while the old session is still kept
        jar.server = "https://other.example/".toHttpUrl()
        assertTrue(jar.loadForRequest("https://other.example/api/session".toHttpUrl()).isEmpty())
    }

    @Test fun `a new CSRF token is picked up, a lost session is told`() = runBlocking {
        kopyo.signedIn()
        val c = kopyo.client()
        c.progress(1, 20.0, 1.0)
        kopyo.csrf = "token-2"
        c.progress(1, 30.0, 2.0)
        assertEquals(2, kopyo.progress.size)
        var lost = 0
        c.onLost = { lost++ }
        kopyo.store.cookie = null
        assertEquals(401, code { c.home() })
        assertEquals(1, lost)
    }

    @Test fun `an unknown certificate and a server that is away are different things`() = runBlocking {
        assertEquals(ApiException.CERTIFICATE, code { KopyoClient(kopyo.url, OkHttpClient()).session() })
        val c = kopyo.client()
        kopyo.close()
        assertEquals(ApiException.UNREACHABLE, code { c.session() })
    }

    @Test fun addresses() {
        fun ok(s: String) = (ServerAddress.parse(s) as ServerAddress.Parsed.Ok).url.toString()
        assertEquals("https://kopyo.example.com/", ok(" kopyo.example.com "))
        assertEquals("https://192.168.1.5:8460/", ok("https://me:pw@192.168.1.5:8460/#/home?x=1"))
        assertEquals(ServerAddress.Parsed.Cleartext, ServerAddress.parse("http://kopyo.lan"))
        listOf("", "a b", "ftp://x", "https://").forEach { assertEquals(it, ServerAddress.Parsed.Invalid, ServerAddress.parse(it)) }
        assertTrue(ServerAddress.isLan("192.168.1.5") && ServerAddress.isLan("nas.local") && !ServerAddress.isLan("1.1.1.1"))
    }

    @Test fun words() {
        assertEquals("2 h 5 min", Say.span(7500.0))
        assertEquals("1:02:03", Say.clock(3723.9))
        assertEquals("1.4 GB", Say.size(1_350_000_000))
        assertEquals("Turkish", Say.language("tr"))
        assertEquals("", textAt(listOf(Cue(1.0, 2.0, "a")), 2.0))
        assertEquals("Season 2", Say.seasons(listOf(2)))
        assertEquals("Seasons 1 to 3", Say.seasons(listOf(1, 2, 3)))
        assertEquals("Seasons 1, 3", Say.seasons(listOf(1, 3)))
        assertEquals("never", Say.ago(null, 1000.0))
        assertEquals("just now", Say.ago(980.0, 1000.0))
        assertEquals("5 min ago", Say.ago(700.0, 1000.0))
        assertEquals("2 h ago", Say.ago(2800.0, 10000.0))
        assertEquals("3 days ago", Say.ago(1000.0, 1000.0 + 3 * 86400))
    }

    @Test fun `admin and ADM endpoints round-trip`() = runBlocking {
        kopyo.signedIn()
        val c = kopyo.client()
        val cfg = c.adminSettings()
        assertEquals(listOf("TR"), cfg.native.countries)
        assertEquals("/media/movies", cfg.libraries.single().path)
        val saved = c.adminSaveSettings("playback", buildJsonObject { put("gpu", "vaapi") })
        assertEquals("vaapi", saved.playback.gpu)
        assertEquals(1, c.adminSaveLibraries(listOf(LibraryFolder("movies", "/media/movies"))).libraries.size)
        val lib = c.adminLibrary()
        assertEquals(12, lib.movies)
        assertEquals("Mystery", lib.unmatched.single().title)
        c.adminScanLibrary()
        c.adminMatchTitle(9, "tt1234567")
        assertEquals(listOf("/media/movies", "/media/shows"), c.adminFolders("/media").folders)
        val play = c.adminPlaying()
        assertEquals("VAAPI", play.sessions.single().on)
        assertEquals("Intel", play.gpu.name)
        assertEquals("alex", c.adminUsers().single().username)
        assertEquals("sam", c.adminAddUser("sam", "longpassword1").username)
        assertEquals("admin", c.adminEditUser(2, role = "admin").role)
        c.adminDeleteUser(2)
        val test = c.adminTestService("radarr")
        assertTrue(test.ok)
        assertEquals("HD-1080p", test.profiles.single().name)
        assertEquals("jf1", c.adminJellyfin().people.single().jellyfin_user)
        c.adminLinkJellyfin(1, "jf1")
        assertEquals(8, c.adminSubtitles().languages.single().have)
        assertEquals("Film", c.adminFillSubtitles().now)
        assertEquals("adm", c.adminGiveToAdm(5, "m1", "sonnet").state)
        assertEquals("downloading", c.adminTakeBackFromAdm(5).state)

        val adm = c.adminAdm()
        assertEquals("nas", adm.machines.single().name)
        assertEquals("Claude Code on nas", adm.runners.single().label)
        assertEquals("1080p", c.adminSaveAdm(kotlinx.serialization.json.buildJsonObject {}).agent.guidance)
        assertTrue(c.adminTestTelerouter().ok)
        assertEquals("SHA256:abc", c.adminHostKey("192.168.1.5", 22).fingerprint)
        assertEquals("box", c.adminAddMachine(kotlinx.serialization.json.buildJsonObject {}).machines.single().name)
        assertTrue(c.adminTestMachine("m1").ok)
        assertTrue(c.adminEditMachine("m1", kotlinx.serialization.json.buildJsonObject {}).machines.isEmpty())
        assertTrue(c.adminDeleteMachine("m1").machines.isEmpty())
        val job = c.adminAdmJob("j1")
        assertEquals("working", job.state)
        assertEquals("Started", job.events.single().text)
    }

    @Test fun `dub endpoints round-trip`() = runBlocking {
        kopyo.signedIn()
        val c = kopyo.client()
        val q = c.fetchDub("tt1", "tr", first = 1)
        assertEquals(1, q.queued)
        assertEquals("working", q.state)
        val md = c.mediaDubs(1)
        assertEquals(2, md.audios.size)
        assertEquals("adm", md.audios.last().source)
        assertEquals(-3, md.audios.last().index)
    }
}
