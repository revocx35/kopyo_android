package io.github.revocx35.kopyo.ui

import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.revocx35.kopyo.core.Download
import io.github.revocx35.kopyo.core.DownloadState
import io.github.revocx35.kopyo.core.Say
import io.github.revocx35.kopyo.core.Title
import io.github.revocx35.kopyo.data.DownloadWorker
import io.github.revocx35.kopyo.player.PlayerActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What is on this phone, and what is on its way. Works without the server. [open] is null when nobody is signed in. */
@Composable
fun DownloadsScreen(open: ((String) -> Unit)?) {
    val graph = LocalGraph.current
    val scope = rememberCoroutineScope()
    val items by graph.downloads.items.collectAsStateWithLifecycle()
    val speed by graph.downloads.speed.collectAsStateWithLifecycle()
    var held by remember { mutableStateOf(graph.held) }
    LaunchedEffect(Unit) { while (true) { held = graph.held; delay(2000) } }
    var gone by remember { mutableStateOf<List<Download>?>(null) }
    // what was watched elsewhere
    LaunchedEffect(Unit) {
        val c = graph.client.value ?: return@LaunchedEffect
        if (open != null) withContext(Dispatchers.IO) { runCatching { items.filter { it.done }.map { it.key }.distinct().take(30).forEach { graph.downloads.learn(c, it, graph.downloads.owner) } } }
    }
    LazyVerticalGrid(GridCells.Adaptive(330.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp, 8.dp, 18.dp, 28.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        item("head", { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(6.dp)) {
                Text("Downloads", style = MaterialTheme.typography.headlineLarge)
                Text("${if (items.isEmpty()) "Nothing" else Say.size(maxOf(0, graph.downloads.used))} used, ${Say.size(graph.free())} free", color = K.mut)
                var others by remember { mutableStateOf(graph.downloads.others) }
                if (others > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Another account keeps ${Say.size(others)} on this phone.", Modifier.weight(1f), color = K.mut, style = MaterialTheme.typography.bodySmall)
                    Pill("Remove", { scope.launch(Dispatchers.IO) { graph.downloads.clearOthers(); others = graph.downloads.others } }, quiet = true)
                }
                val seen = items.filter { it.done && it.watched }
                if (seen.isNotEmpty()) Pill("Remove ${seen.size} watched", { gone = seen }, icon = Ico.bin)
            }
        }
        if (items.isEmpty()) item("none", { GridItemSpan(maxLineSpan) }) { Nothing("Nothing on this phone yet", "Open a movie or an episode and choose Download. You pick how large it may be.") }
        val going = items.filter { !it.done }
        if (going.isNotEmpty()) {
            item("way", { GridItemSpan(maxLineSpan) }) {
                Text("On the way", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
                if (held.endsWith("Wi-Fi") && going.any { it.active }) Text("You are on mobile data. You can allow that for downloads under your account.", Modifier.padding(bottom = 8.dp), color = K.mut, style = MaterialTheme.typography.bodySmall)
            }
            items(going, key = { it.id }) { Item(it, speed, null, held) { gone = listOf(it) } }
        }
        items.filter { it.done }.groupBy { if (it.isShow) it.key else "" }.toSortedMap().forEach { (key, list) ->
            item("g$key", { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().clickable(key.isNotEmpty() && open != null) { open?.invoke(key) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (key.isEmpty()) "Movies" else list.first().title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (key.isNotEmpty() && open != null) Icon(Ico.right, null, Modifier.size(18.dp), tint = K.mut)
                }
            }
            items(list.sortedWith(if (key.isEmpty()) compareBy { it.title } else compareBy({ it.season }, { it.episode })), key = { it.id }) { Item(it, 0.0, open) { gone = listOf(it) } }
        }
    }
    gone?.let { list ->
        AlertDialog({ gone = null }, { Pill("Remove", { gone = null; scope.launch(Dispatchers.IO) { graph.downloads.remove(list.map { it.id }); if (graph.downloads.hasWork) DownloadWorker.enqueue(graph) } }, Modifier.testTag("remove"), primary = true) },
            dismissButton = { Pill("Keep", { gone = null }, quiet = true) }, title = { Text(if (list.size == 1) "Remove ${DownloadWorker.name(list[0])}?" else "Remove ${list.size} downloads?") },
            text = { Text("Only the copy on this phone goes. It stays in your library.") })
    }
}

@Composable
private fun Item(d: Download, speed: Double, open: ((String) -> Unit)?, held: String = "", remove: () -> Unit) {
    val graph = LocalGraph.current
    val context = LocalContext.current
    fun again() { graph.downloads.resume(d.id); DownloadWorker.enqueue(graph) }
    Row(Modifier.fillMaxWidth().clickable(d.done, onClickLabel = "Play") { PlayerActivity.open(context, d.mediaId) }.padding(vertical = 8.dp).testTag("item"), verticalAlignment = Alignment.CenterVertically) {
        val pics = remember(d.id, d.done) { listOf(graph.downloads.still(d), graph.downloads.poster(d)).filter { it.isFile }.ifEmpty { listOfNotNull(graph.client.value?.art(d.imdb, "backdrop")) } }
        Picture(Title(key = d.key, title = d.title), pics, Modifier.width(118.dp).aspectRatio(16 / 9f)) {
            if (d.done && d.position > 0 && d.duration > 0) Box(Modifier.fillMaxSize()) { Bar((d.position / d.duration).toFloat(), Modifier.align(Alignment.BottomCenter).padding(6.dp), 3.dp) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp), Arrangement.spacedBy(3.dp)) {
            Text(if (!d.isShow) d.title else if (d.done) "${Say.code(d.season, d.episode)}. ${d.name}" else "${d.title}, ${Say.code(d.season, d.episode)}",
                style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val left = if (d.done && d.position > 0) ", ${Say.span(d.duration - d.position)} left" else if (d.done && d.watched) ", watched" else ""
            val fast = if (d.state == DownloadState.Fetching && speed > 0) ", ${Say.speed(speed)}" else ""
            Text(if (d.active && held.isNotEmpty()) held else DownloadWorker.line(d) + left + fast, style = MaterialTheme.typography.bodySmall, color = if (d.state == DownloadState.Failed) K.warn else K.mut)
            if (d.active || d.state == DownloadState.Paused) Bar(DownloadWorker.share(d))
        }
        when {
            d.active -> Round(Ico.pause, "Pause", { graph.downloads.pause(d.id) })
            d.state == DownloadState.Paused -> Round(Ico.down, "Resume", { again() })
            d.state == DownloadState.Failed -> Round(Ico.again, "Try again", { again() })
        }
        Round(Ico.bin, "Remove", remove, size = 22.dp, tint = K.mut)
    }
}
