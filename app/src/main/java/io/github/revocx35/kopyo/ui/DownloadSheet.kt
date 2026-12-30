package io.github.revocx35.kopyo.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.revocx35.kopyo.core.ApiException
import io.github.revocx35.kopyo.core.Downloads
import io.github.revocx35.kopyo.core.Episode
import io.github.revocx35.kopyo.core.OfflineOptions
import io.github.revocx35.kopyo.core.Quality
import io.github.revocx35.kopyo.core.Say
import io.github.revocx35.kopyo.core.Title
import io.github.revocx35.kopyo.core.pick
import io.github.revocx35.kopyo.data.DownloadWorker

@Composable
fun Toggle(text: String, note: String, on: Boolean, change: (Boolean) -> Unit, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(on, role = Role.Switch, onValueChange = change).padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(text)
            if (note.isNotEmpty()) Text(note, color = K.mut, style = MaterialTheme.typography.bodySmall)
        }
        Switch(on, null, colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Color.White))
    }

/** Which size to keep. [episodes] is empty for a film; for several, the first one stands for all of them. */
@Composable
fun DownloadSheet(t: Title, episodes: List<Episode>, close: () -> Unit) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val context = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val one = episodes.firstOrNull()
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { close() }

    ModalBottomSheet(close, sheetState = sheet, containerColor = K.sheet) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp), Arrangement.spacedBy(6.dp)) {
            Text(when { one == null -> t.title; episodes.size == 1 -> "${t.title}, ${Say.code(one.season, one.episode)}"; else -> "${t.title}, ${Say.plural(episodes.size, "episode")}" },
                style = MaterialTheme.typography.titleLarge)
            Text("Keep it on this phone and watch without a connection.", color = K.mut)
            val l = load("offline", t.key) { c ->
                try { c.offlineOptions(one?.media_id ?: t.next!!.media_id) } catch (e: ApiException) {
                    throw if (e.code == 404 && e.message == "Not Found") ApiException(404, "This Kopyo server is too old for downloads. Update it first.") else e
                }
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 240.dp)) {
                Show(l, Modifier.height(240.dp)) { o ->
                    // sizes of the others are not known before they are asked for: about the same for their length
                    val scale = if (episodes.size > 1 && o.duration > 0) episodes.sumOf { it.duration } / o.duration else 1.0
                    Options(o, scale, episodes.size > 1) { q ->
                        graph.prefs.quality = q
                        graph.downloads.add(t, episodes, q, graph.downloads.owner)
                        DownloadWorker.enqueue(graph)
                        say(if (graph.prefs.wifiOnly && graph.metered) "It starts when you are on Wi-Fi" else "See how far it is under Downloads")
                        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                            notify.launch(Manifest.permission.POST_NOTIFICATIONS) else close()
                    }
                }
            }
        }
    }
}

@Composable
private fun Options(o: OfflineOptions, scale: Double, several: Boolean, go: (Quality) -> Unit) {
    val graph = LocalGraph.current
    val last = remember { graph.prefs.quality }
    val hasHevc = o.smaller.any { it.codec == "hevc" } && "hevc" in graph.caps.all
    var small by remember { mutableStateOf(last.codec == "hevc") }
    val codec = if (small && hasHevc) "hevc" else "h264"
    var lang by remember { mutableStateOf(o.audios.firstOrNull { it.lang.isNotEmpty() && it.lang == last.audio }?.lang.orEmpty()) }
    var height by remember { mutableStateOf(pick(o, last).height) }
    val embedded = remember(o) { o.audios.filter { it.source == "video" }.ifEmpty { o.audios } }
    val trouble = remember(o) { graph.caps.trouble(o.original, embedded) }
    val list = o.smaller.filter { it.codec == codec }
    fun about(n: Long) = (if (several) "about " else "") + Say.size((n * scale).toLong())

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        @Composable fun line(h: Int, name: String, size: Long, note: String, bad: Boolean = false) =
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (height == h) K.surf2 else Color.Transparent).selectable(height == h, role = Role.RadioButton) { height = h }
                .testTag("q$h").padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                RadioButton(height == h, null, colors = RadioButtonDefaults.colors(selectedColor = Color.White))
                Column(Modifier.weight(1f)) { Text(name, style = MaterialTheme.typography.titleMedium); if (note.isNotEmpty()) Text(note, color = if (bad) K.warn else K.mut, style = MaterialTheme.typography.bodySmall) }
                Text(about(size), color = K.mut)
            }
        line(0, "Original", o.original.size, trouble.ifEmpty { "${o.original.height}p, as it is on the server" }, trouble.isNotEmpty())
        list.forEach { line(it.height, "${it.height}p", it.size, when (it.height) { 1080 -> "Sharp on any phone"; 720 -> "Good on a phone"; 480 -> "Fine on a small screen"; else -> "Smallest" }) }
        if (o.smaller.isEmpty()) Text("Smaller copies would hardly save anything for this file.", Modifier.padding(12.dp), color = K.mut, style = MaterialTheme.typography.bodySmall)
        if (hasHevc && height > 0) Toggle("Use H.265", "About 40% smaller for the same picture", small, { small = it }, Modifier.padding(horizontal = 12.dp))
        val pool = if (height == 0) embedded else o.audios
        val langs = pool.filter { it.lang.isNotEmpty() }.distinctBy { it.lang }
        if (langs.size > 1) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column { Text("Sound"); Text(if (height == 0) "The original keeps embedded tracks" else "A smaller copy has one language", color = K.mut, style = MaterialTheme.typography.bodySmall) }
            val chosen = if (langs.any { it.lang == lang }) lang else (pool.firstOrNull { it.default } ?: pool.first()).lang
            Choice(langs.map { it.lang to Say.language(it.lang) }, chosen) { lang = it }
        }
        // the height can vanish when H.265 is switched off or on
        val h = if (height == 0 || list.any { it.height == height }) height else list.firstOrNull { it.height < height }?.height ?: 0
        if (h != height) height = h
        val need = ((if (h == 0) o.original.size else list.first { it.height == h }.size) * scale).toLong()
        val room = graph.free() - Downloads.SPARE
        Text("${Say.size(maxOf(0, room))} free on this phone" + if (h > 0) ". The server converts it first, which takes a while." else ".",
            Modifier.padding(12.dp), color = if (need > room) K.warn else K.mut, style = MaterialTheme.typography.bodySmall)
        Pill(if (need > room) "Not enough room" else "Download", { go(Quality(h, if (h == 0) last.codec else codec, lang)) }, Modifier.fillMaxWidth().testTag("start"), Ico.phone, primary = true, enabled = need <= room)
    }
}
