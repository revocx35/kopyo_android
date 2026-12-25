package io.github.revocx35.kopyo.data

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import io.github.revocx35.kopyo.core.AudioTrack
import io.github.revocx35.kopyo.core.Original

/** What this phone can play, in the server's words (playback.CAPS). */
class Caps(context: Context) {
    val all: Set<String> by lazy { find(context.applicationContext) }

    private fun find(context: Context): Set<String> {
        val out = mutableSetOf("h264", "mp3")
        val decoders = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder } }.getOrDefault(emptyList())
        fun has(mime: String, ten: Set<Int>? = null) = decoders.any { d ->
            d.supportedTypes.any { it.equals(mime, true) } && (ten == null || runCatching { d.getCapabilitiesForType(mime).profileLevels.any { it.profile in ten } }.getOrDefault(false))
        }
        val tens = listOf(
            Triple("hevc", "video/hevc", setOf(CodecProfileLevel.HEVCProfileMain10, CodecProfileLevel.HEVCProfileMain10HDR10)),
            Triple("av1", "video/av01", setOf(CodecProfileLevel.AV1ProfileMain10, CodecProfileLevel.AV1ProfileMain10HDR10)),
            Triple("vp9", "video/x-vnd.on2.vp9", setOf(CodecProfileLevel.VP9Profile2, CodecProfileLevel.VP9Profile2HDR)),
        )
        for ((name, mime, ten) in tens) {
            if (has(mime)) out += name
            if (has(mime, ten)) out += name + "10"
        }
        mapOf("ac3" to "audio/ac3", "eac3" to "audio/eac3", "opus" to "audio/opus", "flac" to "audio/flac").forEach { (k, mime) -> if (has(mime)) out += k }
        val screen = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        @Suppress("DEPRECATION")
        val hdr = if (Build.VERSION.SDK_INT >= 34) screen?.mode?.supportedHdrTypes?.isNotEmpty() else screen?.hdrCapabilities?.supportedHdrTypes?.isNotEmpty()
        if (hdr == true) out += "hdr"
        return out
    }

    /** Why the original is no good here, or "" when it is. The server converts nothing in it. */
    fun trouble(o: Original, audios: List<AudioTrack>): String {
        val codec = if (o.bits > 8 && o.codec != "h264") o.codec + "10" else o.codec
        val boxes = setOf("matroska", "webm", "mov", "mp4", "mpegts", "ogg")
        return when {
            o.container.isNotEmpty() && o.container.split(',').none { it in boxes } -> "This phone can't open this kind of file"
            codec !in all || o.codec == "h264" && o.bits > 8 -> "This phone can't show ${o.codec.uppercase()} video of this kind"
            audios.isNotEmpty() && audios.none { it.codec in all || it.codec == "aac" || it.codec == "vorbis" } -> "Without sound: this phone can't play ${audios.first().codec.uppercase()}"
            else -> ""
        }
    }
}
