package io.github.revocx35.kopyo.ui

import io.github.revocx35.kopyo.core.KopyoClient
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import androidx.collection.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.revocx35.kopyo.core.ApiException
import io.github.revocx35.kopyo.core.RequestBadge
import io.github.revocx35.kopyo.core.Say
import io.github.revocx35.kopyo.core.Title
import io.github.revocx35.kopyo.data.AppGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

val LocalGraph = staticCompositionLocalOf<AppGraph> { error("no graph") }
/** Say something short at the bottom of the screen. */
@Composable fun client(): KopyoClient? = LocalGraph.current.client.collectAsStateWithLifecycle().value
val LocalSay = staticCompositionLocalOf<(String) -> Unit> { {} }

// -- controls ----------------------------------------------------------------------------------------------------------
@Composable
fun Pill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, primary: Boolean = false, quiet: Boolean = false,
         enabled: Boolean = true, tint: Color? = null, progress: Float? = null) {
    val ink = if (primary) MaterialTheme.colorScheme.onPrimary else tint ?: K.ink
    Box(modifier.clip(CircleShape).background(if (primary) Color.White else if (quiet) Color.Transparent else K.surf2)
        .clickable(enabled, role = Role.Button, onClick = onClick).alpha(if (enabled) 1f else 0.5f).heightIn(min = 46.dp)) {
        if (progress != null) Box(Modifier.matchParentSize()) { Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(K.surf3)) }
        Row(Modifier.align(Alignment.Center).padding(horizontal = if (quiet) 14.dp else 20.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            icon?.let { Icon(it, null, Modifier.size(20.dp), tint = ink) }
            Text(text, color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable
fun Round(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = K.ink, enabled: Boolean = true) {
    Box(modifier.size(48.dp).clip(CircleShape).clickable(enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) {
        Icon(icon, null, Modifier.size(size).alpha(if (enabled) 1f else 0.4f), tint = tint)
    }
}

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit, trailing: ImageVector? = null) {
    Row(Modifier.clip(CircleShape).background(if (on) Color.White else K.surf2).clickable(role = Role.Tab, onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Text(text, color = if (on) Color(0xFF111111) else K.ink, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        trailing?.let { Icon(it, null, Modifier.size(16.dp), tint = if (on) Color(0xFF111111) else K.ink) }
    }
}

@Composable
fun Bar(part: Float, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    Box(modifier.fillMaxWidth().height(height).clip(CircleShape).background(Color(0x55FFFFFF))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(part.coerceIn(0.02f, 1f)).background(Color.White))
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(K.surf).padding(16.dp), Arrangement.spacedBy(10.dp), content = content)

@Composable
fun Waiting(modifier: Modifier = Modifier) = Box(modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp) }

@Composable
fun Nothing(title: String, text: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) =
    Column(modifier.fillMaxWidth().padding(28.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(text, color = K.mut, textAlign = TextAlign.Center)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), content = actions)
    }

// -- loading -----------------------------------------------------------------------------------------------------------
/** Something from the server: null while loading. [again] asks once more and keeps what is shown meanwhile. */
class Loaded<T>(val value: T?, val error: ApiException?, val again: () -> Unit)

@Composable
fun <T> load(vararg keys: Any?, ask: suspend (io.github.revocx35.kopyo.core.KopyoClient) -> T): Loaded<T> {
    val graph = LocalGraph.current
    var turn by remember { mutableStateOf(0) }
    var value by remember(*keys) { mutableStateOf<T?>(null) }
    var error by remember(*keys) { mutableStateOf<ApiException?>(null) }
    LaunchedEffect(turn, *keys) {
        val c = graph.client.value ?: return@LaunchedEffect
        try {
            value = ask(c)
            error = null
            graph.heard(null)
        } catch (e: ApiException) {
            error = e
            graph.heard(e)
        }
    }
    return Loaded(value, error) { turn++ }
}

@Composable
fun <T> Show(l: Loaded<T>, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val v = l.value
    if (v != null) content(v) else if (l.error != null) Box(modifier.fillMaxSize(), Alignment.Center) {
        Nothing("This did not load", l.error.message ?: "") { Pill("Try again", l.again, primary = true) }
    } else Waiting(modifier)
}

/** Run an action from a button; a problem is said at the bottom. */
suspend fun attempt(say: (String) -> Unit, f: suspend () -> Unit): Boolean = try { f(); true } catch (e: CancellationException) { throw e } catch (e: ApiException) {
    say(e.message ?: "That did not work.")
    false
}

// -- pictures ----------------------------------------------------------------------------------------------------------
/** Shown until, or instead of, the picture: the title on a colour of its own. */
@Composable
fun Picture(title: Title, urls: List<Any>, modifier: Modifier = Modifier, content: @Composable () -> Unit = {}) {
    var at by remember(urls) { mutableStateOf(0) }
    val hue = remember(title.key) { title.key.fold(7) { n, c -> (n * 31 + c.code) % 360 } }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Color.hsl(hue.toFloat(), 0.28f, 0.2f))) {
        Text(title.title, Modifier.align(Alignment.Center).padding(10.dp), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
            maxLines = 4, overflow = TextOverflow.Ellipsis, color = K.mut)
        urls.getOrNull(at)?.let { AsyncImage(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, onError = { at++ }) }
        content()
    }
}

@Composable
private fun Tag(text: String, modifier: Modifier) =
    Text(text, modifier.padding(6.dp).clip(CircleShape).background(Color(0xCC000000)).padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)

@Composable
fun Poster(t: Title, onClick: () -> Unit, modifier: Modifier = Modifier, named: Boolean = false, mark: Boolean = false, kinds: Boolean = false) {
    val c = client()
    val going = t.request?.takeIf { it.state != "failed" && it.state != "done" }
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Open", onClick = onClick).semantics(mergeDescendants = true) { contentDescription = t.title }) {
        Picture(t, remember(t.imdb, t.art_variant) { listOfNotNull(c?.art(t.imdb, "poster", t.art_variant)) }, Modifier.fillMaxWidth().aspectRatio(2 / 3f)) {
            Box(Modifier.fillMaxSize()) {
                when {
                    going != null -> Tag(badge(going), Modifier.align(Alignment.TopEnd))
                    mark && t.in_library -> Tag("In library", Modifier.align(Alignment.TopEnd))
                    t.seen -> Icon(Ico.check, "Watched", Modifier.align(Alignment.TopEnd).padding(6.dp).clip(CircleShape).background(Color(0xCC000000)).padding(4.dp).size(14.dp), tint = K.ok)
                }
                if (going != null) Bar(going.progress.toFloat(), Modifier.align(Alignment.BottomCenter).padding(8.dp))
            }
        }
        if (named) {
            Text(t.title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(t.year?.toString(), if (kinds) (if (t.isShow) "Show" else "Movie") else t.rating.takeIf { it.isNotEmpty() }?.let { "IMDb $it" }).joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall, color = K.mut, maxLines = 1)
        }
    }
}

fun badge(r: RequestBadge) = if (r.state == "downloading") "${(r.progress * 100).toInt()}%" else Say.state(r.state)

@Composable
fun Shelf(name: String, onAll: (() -> Unit)? = null, content: @Composable () -> Unit) = Column(Modifier.padding(top = 22.dp)) {
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        onAll?.let { Pill("See all", it, quiet = true, tint = K.mut) }
    }
    content()
}

@Composable
fun Posters(titles: List<Title>, open: (Title) -> Unit, mark: Boolean = false) {
    val width = if (wide()) 140.dp else 116.dp
    LazyRow(contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(titles.distinctBy { it.key }, key = { it.key }) { t -> Poster(t, { open(t) }, Modifier.width(width), mark = mark) }
    }
}

fun facts(t: Title): String {
    val seasons = t.episodes.map { it.season }.filter { it > 0 }.distinct().size
    return listOfNotNull(t.year?.toString(), if (t.isShow) (if (seasons > 0) Say.plural(seasons, "season") else null) else if (t.runtime > 0) Say.span(t.runtime * 60.0) else null,
        t.genres.take(2).joinToString(", ").ifEmpty { null }, t.rating.takeIf { it.isNotEmpty() }?.let { "IMDb $it" }).joinToString("  ·  ")
}

// -- the room: the picture's own dark tone colours the page ---------------------------------------------------------------
private suspend fun bitmap(context: android.content.Context, url: String, width: Int): Bitmap? {
    val r = SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(url).size(width, width).allowHardware(false).build())
    return (r as? SuccessResult)?.image?.toBitmap()
}
private val tones = LruCache<String, Color>(200)

@Composable
fun tone(url: String?): Color {
    val context = LocalContext.current
    return produceState(url?.let { tones[it] } ?: K.deep, url) {
        if (url == null || tones[url] != null) { value = url?.let { tones[it] } ?: K.deep; return@produceState }
        val b = bitmap(context, url, 200) ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val s = Bitmap.createScaledBitmap(b, 24, 14, true)
            val sum = DoubleArray(3)
            var n = 0.0
            for (y in 4 until 14) for (x in 0 until 14) {
                val p = s.getPixel(x, y)
                val c = intArrayOf(p shr 16 and 255, p shr 8 and 255, p and 255)
                val k = 1.0 + c.max() - c.min()                             // colourful spots count more
                n += k
                for (i in 0..2) sum[i] += c[i] * k
            }
            val rgb = sum.map { it / n }
            val f = min(1.0, 40 / max(rgb.max(), 1.0))
            Color((rgb[0] * f + 6).toInt(), (rgb[1] * f + 6).toInt(), (rgb[2] * f + 6).toInt())
        }.also { tones.put(url, it) }
    }.value
}

/** The title's own lettering, cut to the letters; black ones are made white. Without it, the name. */
@Composable
fun Logo(t: Title, modifier: Modifier = Modifier, big: Boolean = true) {
    val context = LocalContext.current
    val url = client()?.art(t.imdb, "logo", t.art_variant)
    val logo by produceState<Pair<ImageBitmap?, Boolean>>(null to false, url) {
        value = null to false
        value = (url?.let { bitmap(context, it, 800) }?.let { withContext(Dispatchers.Default) { letters(it) } }?.asImageBitmap()) to true
    }
    val b = logo.first
    if (b != null) {
        val ratio = b.width.toFloat() / b.height
        val w = min(300.0, sqrt(17000.0 * ratio)).dp                    // by area, so that long and square ones weigh the same
        Image(b, t.title, modifier.width(w).aspectRatio(ratio))
    } else if (logo.second) {
        Text(t.title, modifier, style = if (big && t.title.length < 27) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
    } else Spacer(modifier.height(56.dp))
}

private fun letters(b: Bitmap): Bitmap? {
    val w = b.width
    val h = b.height
    val d = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
    var l = w; var r = -1; var top = h; var bottom = -1; var n = 0; var bright = 0
    for (y in 0 until h) for (x in 0 until w) {
        val p = d[y * w + x]
        if (p ushr 24 < 40) continue
        if (x < l) l = x
        if (x > r) r = x
        if (y < top) top = y
        bottom = y
        n++
        if (maxOf(p shr 16 and 255, p shr 8 and 255, p and 255) > 95) bright++
    }
    if (r < l) return null
    val out = Bitmap.createBitmap(r - l + 1, bottom - top + 1, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { if (bright < n * 0.12) colorFilter = PorterDuffColorFilter(android.graphics.Color.WHITE, PorterDuff.Mode.SRC_IN) }
    Canvas(out).drawBitmap(b, -l.toFloat(), -top.toFloat(), paint)
    return out
}
