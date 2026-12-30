package io.github.revocx35.kopyo.player

import io.github.revocx35.kopyo.ui.Fold
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import io.github.revocx35.kopyo.ui.AdmStatus
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import io.github.revocx35.kopyo.data.CaptionStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.BackHandler
import io.github.revocx35.kopyo.core.Say
import io.github.revocx35.kopyo.ui.Choice
import io.github.revocx35.kopyo.ui.HEIGHTS
import io.github.revocx35.kopyo.ui.Ico
import io.github.revocx35.kopyo.ui.K
import io.github.revocx35.kopyo.ui.Pill
import io.github.revocx35.kopyo.ui.Round
import kotlinx.coroutines.delay

@Composable
fun PlayerScreen(m: PlayerModel, small: Boolean, bend: Fold?, leave: () -> Unit, shrink: () -> Unit, activity: String?) {
    val table = bend?.takeIf { it.table && !small }?.bounds             // half open on a table: picture above, controls below
    var lit by remember { mutableStateOf(true) }
    val awake = lit || table != null
    var touched by remember { mutableStateOf(0) }
    var menu by remember { mutableStateOf("") }
    var fill by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var flash by remember { mutableStateOf(0) }
    LaunchedEffect(touched, lit, m.playing, menu, dragging != null) { if (lit && m.playing && menu.isEmpty() && dragging == null) { delay(3200); lit = false } }
    LaunchedEffect(flash) { if (flash != 0) { delay(600); flash = 0 } }
    LaunchedEffect(m.note) { if (m.note.isNotEmpty()) { delay(2500); m.note = "" } }
    BackHandler(menu.isNotEmpty()) { menu = "" }
    val touch = { touched++; lit = true }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val density = LocalDensity.current
        val upper = if (table == null) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(with(density) { table.top.toDp() })
        val lower = if (table == null) Modifier.fillMaxSize() else Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(maxHeight - with(density) { table.bottom.toDp() }).background(K.deep)
        // a camera hole at the top is no matter for the lower half
        val safe = if (table == null) Modifier.displayCutoutPadding() else Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
        Stage(m, small, upper, if (table != null) 12.dp else if (awake) 104.dp else 28.dp, fill, flash, { flash = it }) { if (menu.isNotEmpty()) menu = "" else if (lit) lit = false else touch() }
        if (small) return@BoxWithConstraints

        Box(lower.testTag("controls")) {
            AnimatedVisibility(awake && m.error == null, Modifier.fillMaxSize(), fadeIn(), fadeOut()) {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().heightIn(min = if (table == null) 90.dp else 0.dp).background(SHADE_TOP))
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(min = 150.dp).background(SHADE_BOTTOM))
                    Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().then(safe).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Round(Ico.back, "Back", leave)
                        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                            Text(m.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(m.below + if (m.local != null) (if (m.below.isEmpty()) "" else "  ·  ") + "On this phone" else "", color = K.mut, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            AdmStatus(activity)
                        }
                        Round(Ico.cc, "Subtitles", { menu = "subs"; touch() })
                        if (m.audios.isNotEmpty() || (m.online && m.local == null && m.extras?.dubs_enabled == true)) Round(Ico.sound, "Sound track", { menu = "sound"; m.refreshDubs(); touch() })
                        if (m.local == null) Round(Ico.gear, "Quality", { menu = "quality"; touch() })
                        Round(Ico.fit, if (fill) "Show the whole picture" else "Fill the screen", { fill = !fill; touch() })
                        Round(Ico.pip, "Small window", shrink)
                    }
                    Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(36.dp), Alignment.CenterVertically) {
                        Round(Ico.b10, "Back 10 seconds", { m.jump(-10); touch() }, size = 34.dp)
                        if (m.loading) Box(Modifier.size(72.dp)) else Box(Modifier.size(72.dp).clip(CircleShape).background(Color(0x55000000)).clickable(role = Role.Button) { m.want(!m.playing); touch() }
                            .semantics { contentDescription = if (m.playing) "Pause" else "Play" }, Alignment.Center) { Icon(if (m.playing) Ico.pause else Ico.play, null, Modifier.size(38.dp)) }
                        Round(Ico.f10, "Forward 10 seconds", { m.jump(10); touch() }, size = 34.dp)
                    }
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(safe).padding(horizontal = 22.dp, vertical = 10.dp)) {
                        val shown = dragging?.toDouble() ?: m.position
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Text(Say.clock(shown), Modifier.testTag("clock"), style = MaterialTheme.typography.titleSmall)
                            Text(Say.clock(m.duration), style = MaterialTheme.typography.titleSmall, color = K.mut)
                        }
                        Box(contentAlignment = Alignment.CenterStart) {
                            Slider(shown.toFloat().coerceIn(0f, m.duration.toFloat().coerceAtLeast(1f)), { dragging = it }, Modifier.fillMaxWidth().semantics { stateDescription = Say.clock(shown) },
                                onValueChangeFinished = { dragging?.let { m.seek(it.toDouble()) }; dragging = null; touch() }, valueRange = 0f..m.duration.toFloat().coerceAtLeast(1f),
                                thumb = { Box(Modifier.size(16.dp).clip(CircleShape).background(Color.White)) },
                                track = { s -> Track(m, (s.value / s.valueRange.endInclusive)) }, colors = SliderDefaults.colors(thumbColor = Color.White))
                        }
                    }
                }
            }
            if (m.offer.isNotEmpty() && m.error == null) Pill(when (m.offer) { "next" -> "Next episode"; "intro" -> "Skip intro"; else -> "Skip credits" }, { m.takeOffer() },
                Modifier.align(Alignment.BottomEnd).then(safe).padding(end = 24.dp, bottom = if (awake) 100.dp else 32.dp).testTag("skip"), icon = Ico.next, primary = true)
            if (m.note.isNotEmpty()) Text(m.note, Modifier.align(Alignment.TopCenter).padding(top = 70.dp).background(Color(0xCC000000), CircleShape).padding(horizontal = 16.dp, vertical = 8.dp))
            if (menu.isNotEmpty()) Column(Modifier.align(Alignment.CenterEnd).fillMaxHeight().widthIn(max = 330.dp).fillMaxWidth().background(Color(0xF21B2123)).then(safe).verticalScroll(rememberScrollState()).padding(16.dp),
                Arrangement.spacedBy(2.dp)) { when (menu) { "subs" -> SubMenu(m); "sound" -> SoundMenu(m) { menu = "" }; else -> QualityMenu(m) { menu = "" } } }
        }
        m.error?.let {
            Column(Modifier.fillMaxSize().background(Color(0xCC000000)).padding(30.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Text("This does not play", style = MaterialTheme.typography.titleLarge)
                Text(it, color = K.mut, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Pill("Try again", { m.again() }, primary = true); Pill("Go back", leave) }
            }
        }
    }
}

/** The picture with its subtitles, and the taps on it. */
@Composable
private fun Stage(m: PlayerModel, small: Boolean, modifier: Modifier, below: Dp, fill: Boolean, flash: Int, jumped: (Int) -> Unit, tap: () -> Unit) {
    val tapped by rememberUpdatedState(tap)
    BoxWithConstraints(modifier.clipToBounds(), Alignment.Center) {
        val wider = m.ratio > maxWidth / maxHeight
        val byWidth = wider != fill
        val w = if (byWidth) maxWidth else maxHeight * m.ratio
        val h = if (byWidth) maxWidth / m.ratio else maxHeight
        AndroidView({ SurfaceView(it).also { v -> m.player.setVideoSurfaceView(v) } }, Modifier.requiredSize(w, h))

        // Subtitles lie on the picture, above the controls when those are there.
        if (m.cue.isNotEmpty()) {
            val a = m.captions
            val place = when (a.position) {
                "Top" -> Modifier.align(Alignment.TopCenter).padding(top = if (small) 6.dp else if (below > 28.dp) 80.dp else 20.dp)
                "Middle" -> Modifier.align(Alignment.Center)
                else -> Modifier.align(Alignment.BottomCenter).padding(bottom = if (small) 6.dp else below)
            }
            Caption(m.cue, a, small, place.padding(horizontal = if (small) 8.dp else 24.dp))
        }
        if (small) return@BoxWithConstraints
        Box(Modifier.fillMaxSize().testTag("video").pointerInput(Unit) {
            detectTapGestures(onDoubleTap = {
                if (it.x < size.width * 0.35f) { m.jump(-10); jumped(-1) } else if (it.x > size.width * 0.65f) { m.jump(10); jumped(1) } else m.want(!m.playing)
            }) { tapped() }
        })
        if (flash != 0) Icon(if (flash < 0) Ico.b10 else Ico.f10, null, Modifier.align(if (flash < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 90.dp).size(46.dp))
        if (m.loading && m.error == null) CircularProgressIndicator(Modifier.size(52.dp), color = Color.White, strokeWidth = 3.dp)
    }
}

private val SHADE_TOP = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))
private val SHADE_BOTTOM = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))
private val colors = mapOf("White" to Color.White, "Black" to Color.Black, "Yellow" to Color.Yellow, "Cyan" to Color.Cyan,
    "Green" to Color.Green, "Red" to Color.Red, "Blue" to Color.Blue, "Pink" to Color(0xFFFFA8D9))
private val fonts = mapOf("Default" to FontFamily.Default, "Sans serif" to FontFamily.SansSerif,
    "Serif" to FontFamily.Serif, "Monospace" to FontFamily.Monospace, "Cursive" to FontFamily.Cursive)

@Composable
private fun Caption(text: String, a: CaptionStyle, small: Boolean, modifier: Modifier) {
    val size = ((if (small) 9 else 21) * a.size).sp
    val edge = with(LocalDensity.current) { size.toPx() * 0.07f }
    val style = TextStyle(fontSize = size, lineHeight = size * 1.3f, textAlign = TextAlign.Center,
        fontFamily = fonts[a.font], fontWeight = if (a.bold) FontWeight.Bold else FontWeight.Normal,
        fontStyle = if (a.italic) FontStyle.Italic else FontStyle.Normal,
        shadow = if (a.shadow) Shadow(Color.Black, Offset(edge, edge), edge * 2) else null)
    Box(modifier.background((colors[a.background] ?: Color.Black).copy(alpha = a.opacity / 100f), RoundedCornerShape(8.dp))
        .padding(horizontal = 10.dp, vertical = 3.dp), Alignment.Center) {
        if (a.outline) Text(text, Modifier.clearAndSetSemantics {}, color = Color.Black, style = style.copy(drawStyle = Stroke(edge * 2)))
        Text(text, Modifier.testTag("cue"), color = colors[a.text] ?: Color.White, style = style)
    }
}

@Composable
private fun Appearance(m: PlayerModel) {
    val a = m.captions
    @Composable fun choose(label: String, options: Set<String>, value: String, change: (String) -> CaptionStyle) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f))
            Choice(options.map { it to it }, value) { m.style(change(it)) }
        }
    }
    fun resize(by: Float) = m.style(a.copy(size = (a.size + by).coerceIn(0.5f, 2.5f)))
    fun fade(by: Int) = m.style(a.copy(opacity = (a.opacity + by).coerceIn(0, 100)))
    Step("Size", "${Math.round(a.size * 100)}%", { resize(-0.1f) }, { resize(0.1f) })
    choose("Font", fonts.keys, a.font) { a.copy(font = it) }
    choose("Text color", colors.keys, a.text) { a.copy(text = it) }
    choose("Background", colors.keys, a.background) { a.copy(background = it) }
    Step("Opacity", "${a.opacity}%", { fade(-10) }, { fade(10) })
    choose("Position", setOf("Bottom", "Middle", "Top"), a.position) { a.copy(position = it) }
    Option("Bold", "", a.bold) { m.style(a.copy(bold = !a.bold)) }
    Option("Italic", "", a.italic) { m.style(a.copy(italic = !a.italic)) }
    Option("Outline", "", a.outline) { m.style(a.copy(outline = !a.outline)) }
    Option("Shadow", "", a.shadow) { m.style(a.copy(shadow = !a.shadow)) }
    Pill("Reset appearance", { m.style(CaptionStyle()) }, quiet = true)
}

/** The line of the slider, with what is loaded and where the intro and the credits are. */
@Composable
private fun Track(m: PlayerModel, part: Float) = BoxWithConstraints(Modifier.fillMaxWidth().clip(CircleShape).background(Color(0x44FFFFFF)).heightIn(min = 5.dp)) {
    val d = m.duration.coerceAtLeast(1.0)
    Box(Modifier.width(maxWidth * (m.buffered / d).toFloat().coerceIn(0f, 1f)).heightIn(min = 5.dp).background(Color(0x44FFFFFF)))
    m.markers.values.forEach { (a, b) -> Box(Modifier.padding(start = maxWidth * (a / d).toFloat().coerceIn(0f, 1f)).width(maxWidth * ((b - a) / d).toFloat().coerceIn(0f, 1f)).heightIn(min = 5.dp).background(Color(0x99FFD08A))) }
    Box(Modifier.width(maxWidth * part.coerceIn(0f, 1f)).heightIn(min = 5.dp).background(Color.White))
}

@Composable
private fun Head(text: String) = Text(text, Modifier.padding(start = 10.dp, top = 8.dp, bottom = 6.dp), style = MaterialTheme.typography.titleMedium)

@Composable
private fun Option(text: String, note: String, on: Boolean, pick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (on) K.surf2 else Color.Transparent).selectable(on, role = Role.RadioButton, onClick = pick).heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 8.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.size(20.dp)) { if (on) Icon(Ico.check, "Chosen", Modifier.size(20.dp)) }
        Column { Text(text); if (note.isNotEmpty()) Text(note, color = K.mut, style = MaterialTheme.typography.bodySmall) }
    }

@Composable
private fun Step(label: String, value: String, less: () -> Unit, more: () -> Unit) = Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f))
    @Composable fun b(i: ImageVector, l: String, f: () -> Unit) = Round(i, "$label: $l", f, size = 18.dp)
    b(Ico.minus, "less", less); Text(value, Modifier.width(56.dp), textAlign = TextAlign.Center); b(Ico.plus, "more", more)
}

@Composable
private fun SubMenu(m: PlayerModel) {
    Head("Subtitles")
    Option("Off", "", m.subtitle == null) { m.pick(null) }
    m.subtitles.forEach { s ->
        Option(listOfNotNull(Say.language(s.lang), "forced".takeIf { s.forced }, "for the hard of hearing".takeIf { s.hi }).joinToString(", "),
            s.title.ifEmpty { mapOf("net" to "Downloaded", "file" to "File", "video" to "In the video")[s.source].orEmpty() }, m.subtitle?.ref == s.ref) { m.pick(s) }
    }
    val x = m.extras
    val fetching = x != null && m.online && x.key.startsWith("tt") && x.names.isNotEmpty()
    if (m.subtitles.isEmpty()) Text(if (fetching) "There are none for this video yet." else "There are none for this video. You can get some on its page.", Modifier.padding(10.dp), color = K.mut)
    if (m.subtitle?.source == "net" && m.local == null) Pill("Wrong subtitles? Get others", { m.another() }, quiet = true)
    if (m.subtitle != null) {
        val d = m.delay
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Head("Delay") }
            Text((if (d.seconds > 0) "+" else "") + "${d.seconds} s".replace('-', '−'), Modifier.padding(end = 10.dp).testTag("delay"), maxLines = 1)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) { listOf(-5, -1, 1, 5).forEach { Nudge(m, it, Modifier.weight(1f)) } }
        if (x?.kind == "show") {
            Option("Only this episode", "", d.scope == "episode") { m.shift(d.seconds, "episode") }
            Option(if (x.season > 0) "All of season ${x.season}" else "All specials", "", d.scope == "season") { m.shift(d.seconds, "season") }
            Option("The whole show", "", d.scope == "show") { m.shift(d.seconds, "show") }
        }
        Head("Look")
        Appearance(m)
    }
    if (fetching) {
        Head("Download subtitles")
        Choice(x.names.toList().sortedBy { it.second }, m.wanted) { m.wanted = it }
        Pill(if (x.kind == "show") "Get for the whole show" else "Download", { m.fetch() }, Modifier.padding(top = 6.dp).fillMaxWidth(), icon = Ico.down, enabled = !m.asking)
    }
}

/** [tenths] of a second later, or earlier below zero. */
@Composable
private fun Nudge(m: PlayerModel, tenths: Int, modifier: Modifier) {
    val by = kotlin.math.abs(tenths) / 10.0
    Box(modifier.height(48.dp).clip(RoundedCornerShape(12.dp)).background(K.surf2).clickable(role = Role.Button) { m.shift(m.delay.seconds + tenths / 10.0) }
        .semantics { contentDescription = "Show subtitles $by seconds ${if (tenths < 0) "earlier" else "later"}" }, Alignment.Center) { Text((if (tenths < 0) "−" else "+") + by, maxLines = 1) }
}

@Composable
private fun SoundMenu(m: PlayerModel, close: () -> Unit) {
    Head("Sound")
    val srcLabel = mapOf("video" to "In the video", "file" to "File", "adm" to "Dub")
    m.audios.forEach { a ->
        val label = if (a.lang.isEmpty()) (if (a.index < 0) "Dub" else "Track ${a.index + 1}") else Say.language(a.lang)
        val note = listOf(a.title, Say.channels(a.channels), srcLabel[a.source].orEmpty()).filter { it.isNotEmpty() }.joinToString(", ")
        Option(label, note, a.index == m.audio) { m.audio(a.index); close() }
    }
    if (m.audios.isEmpty()) Text("No sound track", Modifier.padding(10.dp), color = K.mut)
    m.dubsActive.forEach { j ->
        Text(j.note.ifEmpty { "Looking for ${Say.language(j.lang)} dub" }, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = K.mut, style = MaterialTheme.typography.bodySmall)
    }
    val x = m.extras
    if (x != null && m.online && m.local == null && x.dubs_enabled && x.names.isNotEmpty()) {
        Head("Get dub")
        Choice(x.names.toList().sortedBy { it.second }, m.wantedDub) { m.pickDubLang(it) }
        Pill(if (x.kind == "show") "Get for the whole show" else "Get dub", { m.fetchDub(); close() }, Modifier.padding(top = 6.dp).fillMaxWidth(), icon = Ico.down, enabled = !m.askingDub)
    }
}

@Composable
private fun QualityMenu(m: PlayerModel, close: () -> Unit) {
    val s = m.stream
    val top = s?.source_height ?: 1080
    Head("Quality")
    Option("Best", "Up to ${top}p", m.quality == 0) { m.quality(0); close() }
    HEIGHTS.filter { it < top }.forEach { h -> Option("${h}p", mapOf(1080 to "8 Mbit/s", 720 to "4 Mbit/s", 480 to "1.8 Mbit/s", 360 to "0.9 Mbit/s")[h].orEmpty(), m.quality == h) { m.quality(h); close() } }
    if (s != null) Text("Now: " + (if (s.mode == "transcode") "${s.height}p, converted on ${if (s.on == "CPU") "the processor" else "the GPU"}" else "${s.height}p original") +
        if (s.reason.isNotEmpty()) ". Converted because: ${s.reason}" else "", Modifier.padding(10.dp), color = K.mut, style = MaterialTheme.typography.bodySmall)
}
