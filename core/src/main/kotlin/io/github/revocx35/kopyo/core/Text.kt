package io.github.revocx35.kopyo.core

import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Serializable data class Cue(val start: Double, val end: Double, val text: String)

/** What to show at [at]. [cues] are sorted by start; a few can overlap. */
fun textAt(cues: List<Cue>, at: Double): String {
    var lo = 0
    var hi = cues.size
    while (lo < hi) { val mid = (lo + hi) ushr 1; if (cues[mid].start <= at) lo = mid + 1 else hi = mid }
    return (max(0, lo - 8) until lo).filter { cues[it].end > at }.joinToString("\n") { cues[it].text }
}

/** The words of the web page (ui.js), so that both say the same. */
object Say {
    fun span(seconds: Double): String {
        val m = max(1, (seconds / 60).roundToInt())
        return if (m < 60) "$m min" else "${m / 60} h" + if (m % 60 != 0) " ${m % 60} min" else ""
    }

    fun clock(seconds: Double): String {
        val s = max(0L, seconds.toLong())
        return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    }

    fun size(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> String.format(Locale.ROOT, "%.1f GB", bytes / 1e9)
        else -> "${max(1, (bytes / 1e6).roundToLong())} MB"
    }

    fun speed(bytesPerSecond: Double): String =
        if (bytesPerSecond >= 1e6) String.format(Locale.ROOT, "%.1f MB/s", bytesPerSecond / 1e6) else "${(bytesPerSecond / 1e3).roundToInt()} KB/s"

    fun code(season: Int, episode: Int) = "S$season E$episode"
    fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

    fun language(code: String): String {
        if (code.isEmpty()) return "Unknown language"
        val name = Locale.forLanguageTag(code).getDisplayName(Locale.ENGLISH)
        return name.ifEmpty { code }.replaceFirstChar { it.uppercase() }
    }

    fun channels(n: Int) = when { n > 6 -> "7.1"; n > 2 -> "5.1"; n == 2 -> "Stereo"; else -> "Mono" }

    fun state(state: String) = when (state) {
        "new" -> "Waiting"; "searching" -> "Searching"; "downloading" -> "Downloading"; "adm" -> "ADM is looking"; "importing" -> "Adding to library"
        "done" -> "Ready"; "failed" -> "Did not work"; "cancelled" -> "Cancelled"; else -> state
    }

    fun wish(w: Wish): String {
        val left = if (w.eta > 0 && w.eta < 864_000) "${span(w.eta)} left" else ""
        val parts = listOf(if (w.state == "downloading" && w.speed > 0) speed(w.speed) else "", if (w.state == "downloading") left else "", w.note)
        return parts.filter { it.isNotEmpty() }.joinToString(". ").ifEmpty { state(w.state) }
    }

    fun cap(s: String): String = s.replaceFirstChar { it.uppercase() }

    fun seasons(seasons: List<Int>): String = when {
        seasons.isEmpty() -> ""
        seasons.size == 1 -> "Season ${seasons[0]}"
        seasons.last() - seasons.first() == seasons.size - 1 -> "Seasons ${seasons.first()} to ${seasons.last()}"
        else -> "Seasons ${seasons.joinToString(", ")}"
    }

    fun ago(epochSeconds: Double?, nowSeconds: Double = System.currentTimeMillis() / 1000.0): String {
        if (epochSeconds == null || epochSeconds <= 0) return "never"
        val d = max(0L, (nowSeconds - epochSeconds).toLong())
        return when {
            d < 60 -> "just now"
            d < 3600 -> "${d / 60} min ago"
            d < 86400 -> "${d / 3600} h ago"
            else -> "${d / 86400} ${if (d / 86400 == 1L) "day" else "days"} ago"
        }
    }
}
