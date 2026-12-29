package io.github.revocx35.kopyo.data

import android.content.Context
import androidx.core.content.edit
import io.github.revocx35.kopyo.core.Quality

data class CaptionStyle(
    val size: Float = 1f, val font: String = "Default", val text: String = "White", val background: String = "Black",
    val opacity: Int = 60, val position: String = "Bottom", val bold: Boolean = false, val italic: Boolean = false,
    val outline: Boolean = false, val shadow: Boolean = false,
)

/** Choices on this phone. Nothing secret: the session and the authentik sign-in are in [KeystoreBox]es. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("kopyo", Context.MODE_PRIVATE)

    var server: String get() = sp.getString("server", "")!!; set(v) = sp.edit { putString("server", v) }
    var username: String get() = sp.getString("username", "")!!; set(v) = sp.edit { putString("username", v) }
    var role: String get() = sp.getString("role", "")!!; set(v) = sp.edit { putString("role", v) }

    /** The account on its server, by numbers that stay the same when a name or an address changes ([AppGraph.owner]). */
    var owner: String get() = sp.getString("owner", "")!!; set(v) = sp.edit { putString("owner", v) }

    /** The server's clock minus this phone's, in seconds. */
    var ahead: Double get() = sp.getFloat("ahead", 0f).toDouble(); set(v) = sp.edit { putFloat("ahead", v.toFloat()) }

    /** The last choice for downloads. */
    var quality: Quality
        get() = Quality(sp.getInt("dl_height", 720), sp.getString("dl_codec", "hevc")!!, sp.getString("dl_audio", "")!!)
        set(v) = sp.edit { putInt("dl_height", v.height); putString("dl_codec", v.codec); putString("dl_audio", v.audio) }
    var wifiOnly: Boolean get() = sp.getBoolean("wifi_only", true); set(v) = sp.edit { putBoolean("wifi_only", v) }

    /** Highest picture while streaming; 0 = the best there is. */
    var streamWifi: Int get() = sp.getInt("stream_wifi", 0); set(v) = sp.edit { putInt("stream_wifi", v) }
    var streamMobile: Int get() = sp.getInt("stream_mobile", 720); set(v) = sp.edit { putInt("stream_mobile", v) }

    /** Language of the last chosen subtitles, "off", or null when nobody chose yet. */
    var subtitles: String? get() = sp.getString("subs", null); set(v) = sp.edit { putString("subs", v) }
    var captions: CaptionStyle
        get() {
            val d = CaptionStyle()
            return CaptionStyle(sp.getFloat("sub_size", d.size), sp.getString("sub_font", d.font)!!,
                sp.getString("sub_text", d.text)!!, sp.getString("sub_bg", d.background)!!,
                sp.getInt("sub_opacity", d.opacity), sp.getString("sub_position", d.position)!!,
                sp.getBoolean("sub_bold", false), sp.getBoolean("sub_italic", false),
                sp.getBoolean("sub_outline", false), sp.getBoolean("sub_shadow", false))
        }
        set(v) = sp.edit {
            putFloat("sub_size", v.size); putString("sub_font", v.font); putString("sub_text", v.text)
            putString("sub_bg", v.background); putInt("sub_opacity", v.opacity); putString("sub_position", v.position)
            putBoolean("sub_bold", v.bold); putBoolean("sub_italic", v.italic)
            putBoolean("sub_outline", v.outline); putBoolean("sub_shadow", v.shadow)
        }

    fun forgetAccount() = sp.edit { remove("username"); remove("role"); remove("owner"); remove("subs") }
}
