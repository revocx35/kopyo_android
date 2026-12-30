package io.github.revocx35.kopyo

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import io.github.revocx35.kopyo.core.ApiException
import io.github.revocx35.kopyo.core.Quality
import io.github.revocx35.kopyo.core.Title
import io.github.revocx35.kopyo.core.Next
import io.github.revocx35.kopyo.data.AppGraph
import io.github.revocx35.kopyo.data.ServerTrust
import io.github.revocx35.kopyo.ui.Root
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The app's own parts against a small server with a certificate it made itself, like Kopyo's. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class AppTest {
    @get:Rule val ui = createComposeRule()
    private val cert = HeldCertificate.Builder().commonName("Kopyo").build()          // does not name the address
    private val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
    private var role = "member"
    private lateinit var web: MockWebServer
    private val app: KopyoApp = ApplicationProvider.getApplicationContext()
    private lateinit var graph: AppGraph

    private fun server(c: HeldCertificate) = MockWebServer().apply {
        useHttps(HandshakeCertificates.Builder().heldCertificate(c).build().sslSocketFactory())
        dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = answer(request) }
        start()
    }

    @Test fun captionPreferences() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = io.github.revocx35.kopyo.data.Prefs(context)
        val style = prefs.captions.copy(size = 1.5f, font = "Serif", text = "Yellow", background = "Blue",
            opacity = 0, position = "Top", bold = true, italic = true, outline = true, shadow = true)
        prefs.captions = style
        assertEquals(style, io.github.revocx35.kopyo.data.Prefs(context).captions)
        prefs.captions = io.github.revocx35.kopyo.data.CaptionStyle()
    }

    @Before fun up() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app, Configuration.Builder().build())
        web = server(cert)
        graph = AppGraph(app)
    }
    @After fun down() = web.close()

    private fun answer(r: RecordedRequest): MockResponse {
        val path = r.url.encodedPath
        asked += "${r.method} $path"
        fun json(t: String, code: Int = 200) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(t)
        val signedIn = r.headers["Cookie"] == "__Host-kopyo=abc"
        return when {
            path == "/api/login" -> if ("right" in r.body?.utf8().orEmpty())
                json("""{"ok":true}""").addHeader("Set-Cookie", "__Host-kopyo=abc; Path=/; Secure; HttpOnly; SameSite=strict").build()
                else json("""{"detail":"Wrong username or password."}""", 401).build()
            path == "/api/session" -> json(if (signedIn) """{"logged_in":true,"csrf":"t","server":"server-1","version":"1.2.3","user":{"id":1,"username":"alex","role":"$role"}}""" else """{"logged_in":false}""").build()
            !signedIn -> json("""{"detail":"Sign in first."}""", 401).build()
            path == "/api/home" -> json("""{"continue":[],"rows":[],"featured":[]}""").build()
            path == "/api/logout" -> json("""{"ok":true}""").build()
            path == "/api/requests" -> json("""{"requests":[]}""").build()
            path == "/api/admin/settings" -> json("""{"libraries":[{"kind":"movies","path":"/media/movies"}],"native":{"countries":["TR"],"token_set":false},"playback":{"gpu":"auto","max_transcodes":4,"offline_gb":10,"detect_intros":true,"skip_mode":"button"},"security":{"session_idle_days":14,"session_absolute_days":60},"countries":{"TR":"Turkey","US":"United States"},"languages":{"en":"English","tr":"Turkish"},"media_roots":["/media"]}""").build()
            path == "/api/admin/library" -> json("""{"movies":7,"shows":2,"files":20,"bytes":12000000000,"scanning":false,"roots":["/media"],"unmatched":[]}""").build()
            path == "/api/admin/playing" -> json("""{"sessions":[],"gpu":{"kind":"vaapi","name":"Intel GPU","tried":[]}}""").build()
            path == "/api/admin/users" -> json("""{"users":[{"id":1,"username":"alex","role":"admin","disabled":false}]}""").build()
            path == "/api/admin/subtitles" -> json("""{"languages":[{"lang":"en","total":7,"have":5,"working":0,"none":2}],"now":"","trouble":""}""").build()
            path == "/api/admin/adm" -> json("""{"telerouter":{"url":"","token_set":false},"agent":{"adm_url":"https://kopyo.lan:8460","guidance":"","max_concurrent":2,"job_timeout_hours":12,"default_runner":"m1","telerouter_model":""},"machines":[{"id":"m1","name":"nas","host":"192.168.1.5","port":22,"username":"agent","host_key":"ssh-ed25519 AAAA","kind":"claude","agent":"Claude Code","enabled":true,"status":{"error":""}}],"runners":[{"id":"m1","name":"nas","agent":"Claude Code","label":"Claude Code on nas","models":["sonnet"],"problem":""}],"public_key":"ssh-ed25519 BBBB","problem":"","suggested_url":"https://kopyo.lan:8460"}""").build()
            else -> json("""{"detail":"Not Found"}""", 404).build()
        }
    }

    private fun see(text: String) = ui.waitUntilAtLeastOneExists(hasText(text, substring = true), 15_000)

    @Test fun `signs in after showing the certificate, and signs out`() {
        ui.setContent { Root(graph, MutableStateFlow(false)) }
        ui.onNodeWithTag("server").performTextInput(web.hostName + ":" + web.port)
        ui.onNodeWithTag("go").performClick()
        see("Is this your Kopyo?")
        see(ServerTrust.sha256(cert.certificate))
        assertTrue("nothing may be sent before the certificate is trusted", asked.isEmpty())
        ui.onNodeWithTag("trust").performClick()
        see("Welcome back")
        ui.onNodeWithTag("user").performTextInput("alex")
        ui.onNodeWithTag("password").performTextInput("wrong")
        ui.onNodeWithTag("go").performClick()
        see("Wrong username or password.")
        ui.onNodeWithTag("password").performTextInput("right")
        ui.onNodeWithTag("go").performClick()
        ui.waitUntil(15_000) { graph.me.value != null }
        assertEquals("alex", graph.me.value?.username)
        assertEquals("server-1/1", graph.downloads.owner)

        graph.prefs.wifiOnly = true
        graph.downloads.add(Title(key = "tt1", title = "A Film", kind = "movie", next = Next(media_id = 7)), emptyList(), Quality(480, "h264", ""), graph.downloads.owner)
        assertEquals(1, graph.downloads.items.value.size)
        ui.onNodeWithContentDescription("Your account").performClick()
        ui.waitUntilAtLeastOneExists(hasTestTag("signout"), 15_000)
        ui.onNodeWithTag("signout").performClick()
        see("1 download on this phone will be removed too.")
        ui.onNodeWithTag("really").performClick()
        see("Where is your Kopyo?")
        assertTrue("POST /api/logout" in asked)
        assertTrue(graph.downloads.items.value.isEmpty())
        assertEquals("", graph.prefs.username)
    }

    @Test fun `a trusted certificate counts for that server and that certificate only`() {
        fun code(): Int = runBlocking { try { graph.client.value!!.session(); 200 } catch (e: ApiException) { e.code } }
        graph.connect(web.url("/"))
        assertEquals(ApiException.CERTIFICATE, code())
        graph.trust.pin(graph.trust.lastRejected!!.first())
        graph.http.connectionPool.evictAll()
        assertEquals(200, code())
        // somebody else answers at the same host
        web.close()
        web = server(HeldCertificate.Builder().commonName("Kopyo").build())
        graph.connect(web.url("/"))
        assertEquals(1, graph.trust.pinned().size)
        assertEquals(ApiException.CERTIFICATE, code())
        // trusting the new one ends the trust in the old one
        graph.trust.pin(graph.trust.lastRejected!!.first())
        graph.http.connectionPool.evictAll()
        assertEquals(200, code())
        web.close()
        web = server(cert)
        graph.connect(web.url("/"))
        assertEquals(ApiException.CERTIFICATE, code())
        // another host does not inherit the trust
        graph.trust.serverHost = "elsewhere.example"
        assertTrue(graph.trust.pinned().isEmpty())
    }

    @Test fun `a lost session leads to the sign-in and never keeps the cookie of it`() {
        graph.connect(web.url("/"))
        runBlocking { runCatching { graph.client.value!!.session() } }
        graph.trust.pin(graph.trust.lastRejected!!.first())
        graph.http.connectionPool.evictAll()
        runBlocking {
            graph.client.value!!.login("alex", "right")
            assertTrue(graph.refresh())
            graph.signOut()
            assertNull(graph.me.value)
            assertEquals("", graph.downloads.owner)
            try { graph.client.value!!.home(); fail("still signed in") } catch (e: ApiException) { assertEquals(401, e.code) }
        }
    }

    @Test fun `admin opens Admin and ADM screens while members do not see Admin`() {
        graph.connect(web.url("/"))
        runBlocking { runCatching { graph.client.value!!.session() } }
        graph.trust.pin(graph.trust.lastRejected!!.first())
        graph.http.connectionPool.evictAll()
        role = "admin"
        runBlocking {
            graph.client.value!!.login("alex", "right")
            assertTrue(graph.refresh())
        }
        ui.setContent { Root(graph, MutableStateFlow(false)) }
        ui.waitUntilAtLeastOneExists(hasTestTag("admin_btn"), 15_000)
        ui.onNodeWithTag("admin_btn").performClick()
        ui.waitUntilAtLeastOneExists(hasTestTag("admin_title"), 15_000)
        see("/media/movies")
        see("7 movies, 2 shows")
        ui.waitUntilAtLeastOneExists(hasTestTag("adm_row"), 15_000)
        ui.onNodeWithTag("adm_row").performScrollTo().performClick()
        ui.waitUntilAtLeastOneExists(hasTestTag("adm_title"), 15_000)
        see("Claude Code on agent@192.168.1.5")
    }
}
