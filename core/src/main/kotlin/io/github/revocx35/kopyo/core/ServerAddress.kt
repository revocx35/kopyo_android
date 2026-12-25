package io.github.revocx35.kopyo.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress

/** Kopyo's address from what was typed. Only HTTPS: the app sends a password and a session with it. */
object ServerAddress {
    sealed interface Parsed {
        data class Ok(val url: HttpUrl) : Parsed
        data object Invalid : Parsed
        data object Cleartext : Parsed
    }

    /** `kopyo.example.com` or `192.168.1.5:8460/#/home` -> the server's root. */
    fun parse(input: String): Parsed {
        val text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return Parsed.Invalid
        if (text.startsWith("http://", ignoreCase = true)) return Parsed.Cleartext
        val url = (if ("://" in text) text else "https://$text").toHttpUrlOrNull() ?: return Parsed.Invalid
        if (!url.isHttps) return Parsed.Invalid
        return Parsed.Ok(url.newBuilder().username("").password("").encodedPath("/").query(null).fragment(null).build())
    }

    fun show(url: HttpUrl): String = url.toString().removePrefix("https://").removeSuffix("/")

    /** Same scheme, host and port: only such requests get the session. */
    fun same(a: HttpUrl, b: HttpUrl) = a.scheme == b.scheme && a.host.equals(b.host, true) && a.port == b.port

    /** Android 17 asks before an app may reach the local network. May do a DNS lookup: call it off the main thread. */
    fun isLan(host: String): Boolean {
        val h = host.lowercase().trim('[', ']')
        if (listOf(".local", ".lan", ".home.arpa", ".internal").any { h.endsWith(it) }) return true
        return runCatching { InetAddress.getAllByName(h) }.getOrNull().orEmpty().any {
            it.isSiteLocalAddress || it.isLinkLocalAddress || (it.address.size == 16 && (it.address[0].toInt() and 0xfe) == 0xfc)
        }
    }
}
