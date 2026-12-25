package io.github.revocx35.kopyo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.revocx35.kopyo.core.ApiException
import io.github.revocx35.kopyo.core.Say
import io.github.revocx35.kopyo.core.Title
import kotlinx.coroutines.delay
import java.text.Normalizer

@Composable
private fun SearchBox(hint: String, value: String, change: (String) -> Unit) {
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().clip(CircleShape).background(K.surf2).padding(start = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Icon(Ico.search, null, Modifier.size(20.dp), tint = K.mut)
        BasicTextField(value, change, Modifier.weight(1f).padding(vertical = 13.dp).testTag("search"), singleLine = true, cursorBrush = SolidColor(Color.White),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = K.ink), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            decorationBox = { inner -> Box { if (value.isEmpty()) Text(hint, color = K.mut, style = MaterialTheme.typography.bodyLarge, maxLines = 1); inner() } })
        if (value.isNotEmpty()) Round(Ico.close, "Clear the search", { change("") }, size = 18.dp) else Box(Modifier.size(48.dp))
    }
}

/** A chip that opens a list. */
@Composable
fun <T> Choice(options: List<Pair<T, String>>, value: T, on: Boolean = false, pick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Chip(options.firstOrNull { it.first == value }?.second ?: options.firstOrNull()?.second.orEmpty(), on, { open = true }, Ico.chevron)
        DropdownMenu(open, { open = false }, containerColor = Color(0xFF2A3235)) {
            options.forEach { (k, text) -> DropdownMenuItem({ Text(text) }, { open = false; pick(k) }, trailingIcon = { if (k == value) Icon(Ico.check, null, Modifier.size(18.dp)) }) }
        }
    }
}

@Composable private fun cells() = GridCells.Adaptive(if (wide()) 128.dp else 104.dp)
private fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKD).replace(Regex("\\p{M}"), "").lowercase()

@Composable
fun WallScreen(kind: String, open: (String) -> Unit) {
    val name = if (kind == "show") "Shows" else "Movies"
    val l = load("library") { it.library() }
    var q by rememberSaveable { mutableStateOf("") }
    var genre by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf("name") }
    Show(l, Modifier.statusBarsPadding()) { lib ->
        val all = remember(lib) { lib.titles.filter { it.kind == kind }.distinctBy { it.key } }
        val list = remember(all, q, genre, sort) {
            all.filter { plain(q.trim()) in plain(it.title) && (genre.isEmpty() || genre in it.shelves) }.let { x ->
                when (sort) {
                    "new" -> x.sortedByDescending { it.newest }
                    "rating" -> x.sortedByDescending { it.rating.toDoubleOrNull() ?: 0.0 }
                    "year" -> x.sortedByDescending { it.year ?: 0 }
                    else -> x
                }
            }
        }
        LazyVerticalGrid(cells(), Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(18.dp, 8.dp, 18.dp, 28.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item("head", { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                        Text(name, style = MaterialTheme.typography.headlineLarge)
                        Text(if (list.size == all.size) Say.plural(all.size, kind) else "${list.size} of ${all.size}", color = K.mut)
                    }
                    if (all.isNotEmpty()) {
                        SearchBox("Search your ${name.lowercase()}", q) { q = it }
                        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                            Choice(listOf("" to "All genres") + lib.shelves.filterKeys { k -> all.any { k in it.shelves } }.toList(), genre, genre.isNotEmpty()) { genre = it }
                            Choice(listOf("name" to "By name", "new" to "Newest first", "rating" to "Best rated", "year" to "By year"), sort) { sort = it }
                        }
                    }
                }
            }
            items(list, { it.key }) { Poster(it, { open(it.key) }, named = true) }
            if (list.isEmpty()) item("none", { GridItemSpan(maxLineSpan) }) {
                if (all.isEmpty()) Nothing("No ${name.lowercase()} yet", "What you add to the library appears here when it is ready.") else Nothing("Nothing found", "Try another word or genre.")
            }
        }
    }
}

@Composable
fun DiscoverScreen(open: (String) -> Unit) {
    val graph = LocalGraph.current
    var typed by rememberSaveable { mutableStateOf("") }
    var q by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("movie") }
    var sort by rememberSaveable { mutableStateOf("popular") }
    var genre by rememberSaveable { mutableStateOf("") }
    var genres by rememberSaveable { mutableStateOf(listOf<String>()) }
    val wave = listOf(q, kind, sort, genre)
    val list = remember(wave) { mutableStateListOf<Title>() }
    var next by remember(wave) { mutableStateOf<Int?>(0) }
    var error by remember(wave) { mutableStateOf<String?>(null) }
    val grid = rememberLazyGridState()
    LaunchedEffect(typed) { if (typed.trim() != q) { delay(400); q = typed.trim() } }
    val near by remember { derivedStateOf { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) > grid.layoutInfo.totalItemsCount - 18 } }
    LaunchedEffect(wave, near, next, error) {
        val at = next ?: return@LaunchedEffect
        if (error != null || (!near && list.isNotEmpty())) return@LaunchedEffect
        val c = graph.client.value ?: return@LaunchedEffect
        try {
            val d = if (q.isEmpty()) c.discover(kind, sort, genre, at) else c.search(q)
            if (d.genres.isNotEmpty()) genres = d.genres
            val have = list.map { it.key }.toSet()
            list += d.titles.filter { it.key !in have }.distinctBy { it.key }
            next = if (q.isEmpty()) d.next else null
        } catch (e: ApiException) { error = e.message; graph.heard(e) }
    }
    LazyVerticalGrid(cells(), Modifier.fillMaxSize().statusBarsPadding(), grid, PaddingValues(18.dp, 8.dp, 18.dp, 28.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item("head", { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Discover", style = MaterialTheme.typography.headlineLarge)
                SearchBox("Search movies and shows", typed) { typed = it }
                if (q.isEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    Chip("Movies", kind == "movie", { kind = "movie" })
                    Chip("Shows", kind == "show", { kind = "show" })
                    Choice(listOf("popular" to "Popular", "rating" to "Top rated", "new" to "New this year"), sort) { sort = it }
                    Choice(listOf("" to "All genres") + genres.map { it to it }, genre, genre.isNotEmpty()) { genre = it }
                } else Text("Results for “$q”", color = K.mut)
            }
        }
        items(list, { it.key }) { Poster(it, { open(it.key) }, named = true, mark = true, kinds = q.isNotEmpty()) }
        item("end", { GridItemSpan(maxLineSpan) }) {
            val e = error
            if (e != null) Nothing("This did not load", e) { Pill("Try again", { error = null }, primary = true) }
            else if (next != null) Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp) }
            else if (list.isEmpty()) Nothing(if (q.isEmpty()) "Nothing here" else "Nothing found for “$q”", if (q.isEmpty()) "Try another genre or order." else "Check the spelling, or try the original title.")
        }
    }
}
