package io.github.revocx35.kopyo.ui

import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.max
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import io.github.revocx35.kopyo.core.ApiException
import io.github.revocx35.kopyo.core.Home
import io.github.revocx35.kopyo.core.RequestBadge
import io.github.revocx35.kopyo.core.Say
import io.github.revocx35.kopyo.core.Title
import io.github.revocx35.kopyo.core.Wish
import io.github.revocx35.kopyo.player.PlayerActivity
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** The lower edge melts into whatever colour the page has. */
fun Modifier.melt() = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
    drawContent()
    drawRect(Brush.verticalGradient(0.72f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
}

val FADE = Brush.verticalGradient(0f to Color(0x55000000), 0.3f to Color.Transparent, 0.62f to Color(0x66000000), 1f to Color(0xD9000000))

@Composable
fun HomeScreen(open: (String) -> Unit, tab: (String) -> Unit, room: (Color) -> Unit) {
    val graph = LocalGraph.current
    val page = load("home") { c -> coroutineScope { val h = async { c.home() }; val w = async { c.wishes() }; h.await() to w.await() } }
    var live by remember { mutableStateOf<List<Wish>?>(null) }
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(page.value, page.error) { pulled = false; live = null }

    // back from the player or from another screen: places and downloads have moved
    var first by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (!first) page.again(); first = false }

    val owner = LocalLifecycleOwner.current
    LaunchedEffect(page.value) {
        val was = page.value?.second?.filter { it.open }.orEmpty()
        if (was.isEmpty()) return@LaunchedEffect
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(5000)
                val now = try { graph.client.value?.wishes() ?: continue } catch (_: ApiException) { continue }
                if (now.filter { it.open }.map { it.id to it.state } != was.map { it.id to it.state }) page.again() else live = now
            }
        }
    }
    Show(page) { (home, wishes) ->
        PullToRefreshBox(pulled, { pulled = true; page.again() }) { Rows(home, (live ?: wishes).filter { it.open || it.failed }, open, tab, room) }
    }
}

@Composable
private fun Rows(home: Home, way: List<Wish>, open: (String) -> Unit, tab: (String) -> Unit, room: (Color) -> Unit) {
    val go: (Title) -> Unit = { open(it.key) }
    val known = remember(home) { (home.recent + home.rows.flatMap { it.titles } + home.featured + home.`continue`).associateBy { it.key } }
    val graph = LocalGraph.current
    var popular by remember { mutableStateOf<List<Title>?>(null) }
    LazyColumn(Modifier.fillMaxSize().testTag("home_list"), contentPadding = PaddingValues(bottom = 28.dp)) {
        val top = home.featured.ifEmpty { home.recent.take(5) }.distinctBy { it.key }
        if (top.isNotEmpty()) item("top") { Featured(top, way, open, room) }
        else item("none") {
            Nothing("Nothing here yet", "Find a movie or a show and add it. It appears here when it is ready.", Modifier.padding(top = 120.dp)) { Pill("Discover", { tab("discover") }, primary = true) }
        }
        if (home.`continue`.isNotEmpty()) item("continue") { Shelf("Continue watching") { Going(home.`continue`.distinctBy { it.key }, open) } }
        if (way.isNotEmpty()) item("way") {
            Shelf("On the way") {
                LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(way.distinctBy { it.id }, key = { it.id }) { w ->
                        val t = known[w.key] ?: Title(key = w.key, imdb = w.key, kind = w.kind, title = w.title, year = w.year)
                        Wide(t, listOfNotNull(client()?.art(t.imdb, "backdrop")), if (w.failed) null else w.progress.toFloat(),
                            if (w.state == "downloading") "${(w.progress * 100).toInt()}%" + (if (w.eta > 0 && w.eta < 864_000) ", ${Say.span(w.eta)} left" else "") else Say.state(w.state),
                            false, { open(w.key) }, { open(w.key) }, if (w.failed) K.warn else K.mut)
                    }
                }
            }
        }
        if (home.recent.isNotEmpty()) item("recent") { Shelf("Recently added") { Posters(home.recent, go) } }
        items(home.rows.distinctBy { it.id + it.kind }, key = { "row " + it.id + it.kind }) { r ->
            Shelf(r.name, if (r.count > r.titles.size && r.kind.isNotEmpty()) { { tab(if (r.kind == "show") "shows" else "movies") } } else null) { Posters(r.titles, go) }
        }
        item("popular") {
            LaunchedEffect(Unit) {
                if (popular != null) return@LaunchedEffect
                val c = graph.client.value ?: return@LaunchedEffect
                popular = try {
                    val (a, b) = coroutineScope { val a = async { c.discover("movie", "popular", "", 0) }; val b = async { c.discover("show", "popular", "", 0) }; a.await().titles to b.await().titles }
                    a.flatMapIndexed { i, t -> listOfNotNull(t, b.getOrNull(i)) }.filter { !it.in_library && it.request == null }.take(24)
                } catch (_: ApiException) { emptyList() }
            }
            if ((popular?.size ?: 0) > 5) Shelf("Popular right now", { tab("discover") }) { Posters(popular!!, go) }
        }
    }
}

@Composable
private fun Featured(list: List<Title>, way: List<Wish>, open: (String) -> Unit, room: (Color) -> Unit) {
    val pager = rememberPagerState { list.size }
    val now = list[pager.settledPage.coerceIn(list.indices)]
    val tone = tone(client()?.art(now.imdb, "backdrop"))
    LaunchedEffect(tone) { room(tone) }
    // as tall as the picture likes, but the first row below it stays in sight on wide and square screens
    val tall = LocalWindowInfo.current.containerDpSize.height * 0.72f
    BoxWithConstraints {
        val height = min(maxWidth / 0.82f, max(tall, 330.dp))
        HorizontalPager(pager, Modifier.testTag("featured"), key = { list[it].key }) { i -> Banner(list[i], way, Modifier.height(height), dots = list.size > 1, open) }
        // not part of the pages: the dots stay where they are while the pictures move
        if (list.size > 1) Row(Modifier.align(Alignment.BottomStart).padding(18.dp).testTag("dots"), Arrangement.spacedBy(6.dp)) {
            list.indices.forEach { Box(Modifier.size(if (it == pager.currentPage) 18.dp else 6.dp, 6.dp).clip(CircleShape).background(if (it == pager.currentPage) Color.White else K.surf3)) }
        }
    }
}

@Composable
private fun Banner(t: Title, way: List<Wish>, modifier: Modifier, dots: Boolean, open: (String) -> Unit) {
    val context = LocalContext.current
    Box(modifier.fillMaxWidth().clickable { open(t.key) }) {
        Box(Modifier.fillMaxSize().melt()) {
            AsyncImage(client()?.art(t.imdb, "backdrop"), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(FADE))
        }
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp).padding(bottom = if (dots) 16.dp else 0.dp).widthIn(max = 520.dp), Arrangement.spacedBy(10.dp)) {
            Logo(t)
            Text(facts(t), color = K.mut, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(t.overview, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val n = t.next
                val w = way.firstOrNull { it.key == t.key && it.open }
                if (n != null && n.media_id != 0) Pill(playText(t), { PlayerActivity.open(context, n.media_id) }, icon = Ico.play, primary = true)
                else if (w != null) Pill(badge(RequestBadge(w.state, w.progress)), { open(t.key) }, progress = w.progress.toFloat())
                Pill(if (t.isShow) "Episodes" else "Details", { open(t.key) })
            }
        }
    }
}

fun playText(t: Title): String {
    val n = t.next ?: return "Play"
    val what = if (n.finished) "Watch again" else if (n.position > 0) "Continue" else "Play"
    return if (t.isShow && !n.finished) "$what ${Say.code(n.season, n.episode)}" else what
}

@Composable
private fun Going(list: List<Title>, open: (String) -> Unit) {
    val c = client()
    val context = LocalContext.current
    LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(list, key = { it.key }) { t ->
            val n = t.next ?: return@items
            val where = if (t.isShow) Say.code(n.season, n.episode) else ""
            Wide(t, listOfNotNull(if (t.isShow) c?.still(t.imdb, n.season, n.episode) else null, c?.art(t.imdb, "backdrop")),
                if (n.position > 0 && n.duration > 0) (n.position / n.duration).toFloat() else null,
                if (n.position > 0) listOf(where, "${Say.span(n.duration - n.position)} left").filter { it.isNotEmpty() }.joinToString(", ") else "Next up: $where",
                true, { PlayerActivity.open(context, n.media_id) }, { open(t.key) })
        }
    }
}

@Composable
private fun Wide(t: Title, pics: List<String>, part: Float?, label: String, play: Boolean, onFace: () -> Unit, onName: () -> Unit, tint: Color = K.mut) = Column(Modifier.width(250.dp)) {
    Picture(t, pics, Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = if (play) "Play ${t.title}" else "Open", onClick = onFace)) {
        Box(Modifier.fillMaxSize()) {
            if (play) Icon(Ico.play, null, Modifier.align(Alignment.Center).clip(CircleShape).background(Color(0x99000000)).padding(12.dp).size(22.dp))
            part?.let { Bar(it, Modifier.align(Alignment.BottomCenter).padding(10.dp)) }
        }
    }
    Column(Modifier.fillMaxWidth().clickable(onClick = onName).padding(top = 6.dp)) {
        Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = MaterialTheme.typography.bodySmall, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
