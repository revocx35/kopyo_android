package io.github.revocx35.kopyo.core

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ClientTest {
    private val kopyo = FakeKopyo()
    @After fun close() = kopyo.close()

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
    }
}
