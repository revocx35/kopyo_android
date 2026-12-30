package io.github.revocx35.kopyo.ui

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.revocx35.kopyo.core.ApiException
import io.github.revocx35.kopyo.core.Download
import io.github.revocx35.kopyo.core.DownloadState
import io.github.revocx35.kopyo.core.Episode
import io.github.revocx35.kopyo.core.Say
import io.github.revocx35.kopyo.core.SubStatus
import io.github.revocx35.kopyo.core.Title
import io.github.revocx35.kopyo.core.Wish
import io.github.revocx35.kopyo.data.DownloadWorker
import io.github.revocx35.kopyo.player.PlayerActivity
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private fun today() = LocalDate.now().toString()

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TitleScreen(key: String, back: () -> Unit, open: (String) -> Unit, openAgents: () -> Unit = {}, room: (Color) -> Unit) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val admin = graph.me.collectAsStateWithLifecycle().value?.admin == true
    val page = load("title", key) { c ->
        coroutineScope { val t = async { c.title(key) }; val w = async { c.wishes(admin) }; t.await() to w.await().firstOrNull { it.key == key && (it.open || it.failed) } }
    }
    var live by remember { mutableStateOf<Wish?>(null) }
    LaunchedEffect(page.value) {
        live = null
        val was = page.value?.second?.takeIf { it.open } ?: return@LaunchedEffect
        while (true) {
            delay(4000)
            val now = try { graph.client.value?.wishes(admin)?.firstOrNull { it.id == was.id } } catch (_: ApiException) { continue }
            if (now == null || now.state != was.state) { page.again(); break }
            live = now
        }
    }
    var first by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (!first) page.again(); first = false }
    val items by graph.downloads.items.collectAsStateWithLifecycle()
    var saving by remember { mutableStateOf<List<Episode>?>(null) }           // what the download sheet is about
    var asking by remember { mutableStateOf(false) }                           // which seasons to add to the library
    var season by rememberSaveable { mutableStateOf<Int?>(null) }

    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        Show(page) { (t, wish) ->
            val tone = tone(client()?.art(t.imdb, "backdrop"))
            LaunchedEffect(tone) { room(tone) }
            val run: (suspend (io.github.revocx35.kopyo.core.KopyoClient) -> Unit) -> Unit = { f -> scope.launch { if (attempt(say) { f(graph.client.value!!) }) page.again() } }
            fun add(seasons: List<Int>?) = run { val w = it.wish(t.key, seasons); say(if (w.direct) "ADM is looking for ${t.title}" else "${t.title} sent to ${w.manager}") }
            val seasons = remember(t) { t.episodes.map { it.season }.distinct().sortedWith(compareBy({ it == 0 }, { it })) }
            val cur = season?.takeIf { it in seasons } ?: t.next?.season?.takeIf { it in seasons } ?: seasons.firstOrNull()
            val eps = remember(t, cur) { t.episodes.filter { it.season == cur } }
            val missing = t.isShow && t.imdb.isNotEmpty() && t.episodes.any { !it.here && it.aired.isNotEmpty() && it.aired <= today() }

            val top: LazyListScope.() -> Unit = {
                item("top") {
                    Box(Modifier.fillMaxWidth().heightIn(min = 340.dp)) {
                        Box(Modifier.matchParentSize().melt()) {
                            AsyncImage(client()?.art(t.imdb, "backdrop"), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxSize().background(FADE))
                        }
                        Column(Modifier.align(Alignment.BottomStart).padding(18.dp).padding(top = 150.dp), Arrangement.spacedBy(10.dp)) {
                            Logo(t)
                            Text(facts(t), color = K.mut, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                item("about") {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            val n = t.next
                            if (n != null && n.media_id != 0) {
                                Pill(playText(t), { PlayerActivity.open(context, n.media_id) }, Modifier.testTag("play"), Ico.play, primary = true)
                                if (!t.isShow) Keep(items.firstOrNull { it.mediaId == n.media_id }) { saving = emptyList() }
                            } else if (wish == null && t.imdb.isNotEmpty()) Pill("Add to library", { if (t.isShow) asking = true else add(null) }, icon = Ico.plus, primary = true)
                            if (n != null && missing && wish == null) Pill("More episodes", { asking = true }, icon = Ico.plus)
                            if (t.in_library) {
                                val seen = if (t.isShow) t.episodes.filter { it.here }.all { it.watched } else t.watched
                                Pill(if (seen) "Watched" else "Mark as watched", { run { it.watched(t.key, null, null, !seen) } }, icon = Ico.check, tint = if (seen) K.ok else null)
                            }
                        }
                        (live ?: wish)?.let { w -> OnTheWay(w, admin, openAgents, { page.again() }) { f -> run(f) } }
                        if (t.overview.isNotEmpty()) Text(t.overview)
                    }
                }
            }
            val rest: LazyListScope.() -> Unit = {
                if (t.isShow && seasons.isNotEmpty()) item("seasons") {
                    Column(Modifier.padding(top = 10.dp), Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp), Arrangement.spacedBy(8.dp)) {
                            seasons.forEach { s -> Chip(if (s == 0) "Specials" else "Season $s", s == cur, { season = s }) }
                        }
                        val own = eps.filter { it.here }
                        if (own.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp)) {
                            val left = own.filter { e -> items.none { it.mediaId == e.media_id && it.state != DownloadState.Failed } }
                            if (left.isNotEmpty()) Pill(if (left.size == own.size) "Download season" else "Download the other ${left.size}", { saving = left }, Modifier.testTag("season"), Ico.phone, quiet = true)
                            val all = own.all { it.watched }
                            Pill(if (all) "Mark as not watched" else "Mark as watched", { run { it.watched(t.key, cur, null, !all) } }, icon = Ico.check, quiet = true)
                        }
                    }
                }
                items(eps, key = { "e${it.season}-${it.episode}" }) { e ->
                    EpisodeRow(t, e, items.firstOrNull { e.here && it.mediaId == e.media_id }, { PlayerActivity.open(context, e.media_id) }, { saving = listOf(e) }) {
                        run { it.watched(t.key, e.season, e.episode, !e.watched) }
                    }
                }
                if (t.in_library && t.imdb.isNotEmpty()) item("subs") { Subtitles(t) }
                if (t.cast.isNotEmpty() || t.director.isNotEmpty()) item("credits") {
                    Panel(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                        Text("About", style = MaterialTheme.typography.titleMedium)
                        listOf((if (t.director.size > 1) "Directors" else "Director") to t.director, "Cast" to t.cast, "Genres" to t.genres).filter { it.second.isNotEmpty() }.forEach { (k, v) ->
                            Row { Text(k, Modifier.width(90.dp), color = K.mut); Text(v.joinToString(", ")) }
                        }
                    }
                }
                item("similar") {
                    val more = load("similar", key) { it.similar(key) }.value.orEmpty()
                    if (more.size > 3) Shelf("More like this") { Posters(more, { open(it.key) }) }
                }
            }
            // opened like a book: the title on one page, episodes and the rest on the other
            if (roomForTwo() && (t.episodes.isNotEmpty() || t.cast.isNotEmpty() || t.director.isNotEmpty())) TwoPanes({ LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp), content = top) },
                { LazyColumn(Modifier.fillMaxSize().statusBarsPadding().testTag("second"), list, PaddingValues(top = 8.dp, bottom = 28.dp), content = rest) })
            else LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = 28.dp)) { top(); rest() }
            saving?.let { list -> DownloadSheet(t, list) { saving = null } }
            if (asking) Seasons(t, { asking = false }) { asking = false; add(it) }
        }
        Round(Ico.back, "Back", back, Modifier.statusBarsPadding().padding(8.dp).clip(CircleShape).background(Color(0x66000000)))
    }
}

/** The download button, or how far the download is. */
@Composable
private fun Keep(d: Download?, start: () -> Unit) {
    val graph = LocalGraph.current
    when {
        d == null || d.state == DownloadState.Failed -> Pill("Download", start, Modifier.testTag("download"), Ico.phone)
        d.done -> Pill("On this phone", {}, icon = Ico.check, tint = K.ok)
        d.state == DownloadState.Paused -> Pill("Resume download", { graph.downloads.resume(d.id); DownloadWorker.enqueue(graph) }, icon = Ico.phone)
        else -> Pill(if (d.state == DownloadState.Converting) "Converting ${(d.part * 100).toInt()}%" else if (d.state == DownloadState.Fetching) "Downloading ${(DownloadWorker.share(d) * 100).toInt()}%" else graph.held.ifEmpty { "Waiting" },
            { graph.downloads.pause(d.id) }, icon = Ico.pause, progress = DownloadWorker.share(d))
    }
}

@Composable
private fun EpisodeRow(t: Title, e: Episode, d: Download?, play: () -> Unit, save: () -> Unit, mark: () -> Unit) {
    val c = client()
    var more by remember { mutableStateOf(false) }
    val later = e.aired.isEmpty() || e.aired > today()
    Column(Modifier.fillMaxWidth().alpha(if (e.here) 1f else 0.55f).clickable { more = !more }.padding(horizontal = 18.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Picture(t.copy(title = "${e.episode}"), remember(t.imdb, e.episode) { listOfNotNull(c?.still(t.imdb, e.season, e.episode)) },
                Modifier.width(124.dp).aspectRatio(16 / 9f).clickable(e.here, onClickLabel = "Play episode ${e.episode}", onClick = play)) {
                Box(Modifier.fillMaxSize()) {
                    if (e.here) Icon(Ico.play, "Play episode ${e.episode}", Modifier.align(Alignment.Center).clip(CircleShape).background(Color(0x99000000)).padding(8.dp).size(16.dp))
                    if (e.position > 0 && e.duration > 0) Bar((e.position / e.duration).toFloat(), Modifier.align(Alignment.BottomCenter).padding(6.dp), 3.dp)
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("${e.episode}. ${e.name}", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val left = when {
                    e.here && e.position > 0 -> "${Say.span(e.duration - e.position)} left"
                    e.here -> Say.span(e.duration)
                    later && e.aired.isNotEmpty() -> "Comes " + runCatching { LocalDate.parse(e.aired).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) }.getOrDefault(e.aired)
                    later -> "Not out yet"
                    else -> "Not in the library"
                }
                Text(left + if (e.watched) ", watched" else "", style = MaterialTheme.typography.bodySmall, color = K.mut)
            }
            if (e.here) when {
                d == null || d.state == DownloadState.Failed -> Round(Ico.phone, "Download episode ${e.episode}", save, tint = K.mut)
                d.done -> Box(Modifier.size(48.dp), Alignment.Center) { Icon(Ico.phone, "On this phone", Modifier.size(24.dp), tint = K.ok) }
                else -> Box(Modifier.size(48.dp), Alignment.Center) { Text("${(DownloadWorker.share(d) * 100).toInt()}%", style = MaterialTheme.typography.labelMedium) }
            }
        }
        if (more) Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(4.dp)) {
            if (e.overview.isNotEmpty()) Text(e.overview, style = MaterialTheme.typography.bodyMedium, color = K.mut)
            if (e.here) Pill(if (e.watched) "Mark as not watched" else "Mark as watched", mark, icon = Ico.check, quiet = true, tint = if (e.watched) K.ok else null)
        }
    }
}

/** A title that is on its way into the library: where it is, and how to stop it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnTheWay(w: Wish, admin: Boolean, openAgents: () -> Unit, refresh: () -> Unit, run: (suspend (io.github.revocx35.kopyo.core.KopyoClient) -> Unit) -> Unit) {
    var sure by remember { mutableStateOf(false) }
    var giveAdm by remember { mutableStateOf(false) }
    Panel {
        Text(when { !w.failed -> Say.state(w.state); else -> "This did not work" } + if (w.seasons.isNotEmpty()) ", season ${w.seasons.joinToString(", ")}" else "", style = MaterialTheme.typography.titleMedium)
        if (w.open) Bar(w.progress.toFloat())
        Text(Say.wish(w), color = if (w.failed) K.warn else K.mut)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (w.failed) { Pill("Try again", { run { it.retryWish(w.id) } }); Pill("Remove", { run { it.cancelWish(w.id) } }, quiet = true) }
            else {
                if (admin && w.state == "adm" && !w.direct) Pill("Take back from ADM", { run { it.adminTakeBackFromAdm(w.id) } })
                if (admin && w.state in setOf("searching", "downloading", "importing")) Pill("Give to ADM", { giveAdm = true })
                Pill("Cancel", { sure = true }, quiet = true)
            }
        }
    }
    if (giveAdm) GiveToAdmDialog(w, openAgents, { giveAdm = false }, refresh)
    if (sure) AlertDialog({ sure = false }, { Pill("Cancel it", { sure = false; run { it.cancelWish(w.id) } }, primary = true) },
        dismissButton = { Pill("Keep it", { sure = false }, quiet = true) }, title = { Text("Cancel ${w.title}?") }, text = { Text("The unfinished download on the server is removed.") })
}

@Composable
private fun Seasons(t: Title, close: () -> Unit, go: (List<Int>) -> Unit) {
    val want = remember { t.episodes.groupBy { it.season }.filter { (_, e) -> e.any { !it.here } }.toSortedMap() }
    val out = remember { want.filter { (_, e) -> e.any { it.aired.isNotEmpty() && it.aired <= today() } }.keys }
    var on by remember { mutableStateOf(out.ifEmpty { want.keys }.toSet()) }
    AlertDialog(close, { Pill(if (on.size == want.size) "Add all" else "Add ${Say.plural(on.size, "season")}", { go(on.sorted()) }, primary = true, enabled = on.isNotEmpty()) },
        dismissButton = { Pill("Cancel", close, quiet = true) }, title = { Text("Which seasons?") }, text = {
            LazyColumn {
                items(want.entries.toList(), key = { it.key }) { (n, e) ->
                    Row(Modifier.fillMaxWidth().toggleable(n in on, role = Role.Checkbox) { on = if (it) on + n else on - n }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(n in on, null, Modifier.padding(12.dp), colors = CheckboxDefaults.colors(checkedColor = Color.White, checkmarkColor = Color.Black))
                        Text(if (n == 0) "Specials" else "Season $n", Modifier.weight(1f))
                        val have = e.count { it.here }
                        if (have > 0) Text("$have/${e.size}", color = K.mut)
                    }
                }
            }
        })
}

@Composable
private fun Subtitles(t: Title) {
    val graph = LocalGraph.current
    val say = LocalSay.current
    val scope = rememberCoroutineScope()
    val l = load("subs", t.key, t.in_library) { it.subtitles(t.key) }
    var new by remember { mutableStateOf<SubStatus?>(null) }
    val s = new ?: l.value ?: return
    LaunchedEffect(s) {
        if (s.languages.any { it.working > 0 }) { delay(4000); new = try { graph.client.value?.subtitles(t.key) } catch (_: ApiException) { null } ?: s.copy() }
    }
    Panel(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
        Text("Subtitles", style = MaterialTheme.typography.titleMedium)
        s.languages.forEach { x ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.names[x.lang] ?: Say.language(x.lang), Modifier.weight(1f))
                Text(if (x.total == 1) (if (x.have > 0) "Ready" else if (x.working > 0) "Looking" else if (x.none > 0) "Not found" else "Missing")
                    else "${x.have} of ${x.total}" + if (x.working > 0) ", looking" else "", color = K.mut)
            }
        }
        if (s.trouble.isNotEmpty()) Text("Subtitles wait: ${s.trouble}", color = K.warn)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(listOf("" to "Get another language") + s.names.toList().sortedBy { it.second }, "") { lang ->
                if (lang.isNotEmpty()) scope.launch {
                    attempt(say) {
                        val a = graph.client.value!!.fetchSubtitles(t.key, lang)
                        new = a
                        say(if (a.queued > 0) "Looking for ${s.names[lang]} subtitles" + (if (t.isShow) " for ${Say.plural(a.queued, "episode")}" else "") else "${s.names[lang]} is already there")
                    }
                }
            }
        }
    }
}
