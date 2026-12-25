package io.github.revocx35.kopyo.core

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class AuthentikTest {
    private fun answer(r: Request, body: String) = Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("OK")
        .body(body.toResponseBody("application/json".toMediaType())).build()

    /** Signed in to a.example; while its request is out, the viewer signs in to b.example. */
    @Test fun `a token never goes to another server, not even with a second try`() {
        val a = AuthentikTokens("https://a.example", "https://auth.example/", "app", "token-a", "refresh-a", Long.MAX_VALUE)
        val store = object : AuthentikTokenStore { override fun load() = a; override fun save(tokens: AuthentikTokens?) = Unit }
        val ak = Authentik(store, OkHttpClient.Builder().addInterceptor { answer(it.request(), """{"access_token":"token-b","refresh_token":"refresh-b","expires_in":300}""") }.build())
        val sent = mutableListOf<Pair<String, String?>>()
        val http = OkHttpClient.Builder().addInterceptor(ak.interceptor).addInterceptor { chain ->
            val r = chain.request()
            sent += r.url.host to r.header("Authorization")
            if (sent.size == 1) {
                val p = ak.begin("https://b.example/".toHttpUrl(), "https://auth.example/".toHttpUrl(), "app", "x:/authentik")
                ak.complete(p, "https://x.example/?code=1&state=${p.state}".toHttpUrl())
                throw AuthentikRequiredException(null)
            }
            answer(r, "{}")
        }.build()
        try { http.newCall(Request.Builder().url("https://a.example/api").build()).execute(); fail() } catch (_: AuthentikRequiredException) { }
        assertEquals(listOf("a.example" to "Bearer token-a"), sent.toList())
        http.newCall(Request.Builder().url("https://b.example/api").build()).execute().close()
        http.newCall(Request.Builder().url("https://a.example/api").build()).execute().close()
        assertEquals("Bearer token-b", sent[1].second)
        assertNull(sent[2].second)
    }
}
