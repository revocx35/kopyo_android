package io.github.revocx35.kopyo.ui

import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import io.github.revocx35.kopyo.core.Download
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.revocx35.kopyo.core.ApiException
import io.github.revocx35.kopyo.core.ServerAddress
import io.github.revocx35.kopyo.data.AppGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private class Tab(val route: String, val name: String, val icon: ImageVector)
private val HomeControl = Color(0xBF10151B)
private val TABS = listOf(Tab("home", "Home", Ico.home), Tab("movies", "Movies", Ico.film), Tab("shows", "Shows", Ico.tv),
    Tab("discover", "Discover", Ico.compass), Tab("downloads", "Downloads", Ico.phone))

fun NavHostController.tab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun Root(graph: AppGraph, wantDownloads: MutableStateFlow<Boolean>) = KopyoTheme {
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    CompositionLocalProvider(LocalGraph provides graph, LocalSay provides { scope.launch { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(it) } }) {
        val me by graph.me.collectAsStateWithLifecycle()
        var onPhone by rememberSaveable { mutableStateOf(false) }           // signed out, but films are here
        Box(Modifier.fillMaxSize().background(K.deep)) {
            when {
                me != null -> { onPhone = false; Main(graph, wantDownloads) }
                onPhone -> Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    Row(Modifier.padding(6.dp)) { Pill("Sign in", { onPhone = false }, quiet = true, icon = Ico.back) }
                    DownloadsScreen(null)
                }
                else -> SignIn { onPhone = true }
            }
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 76.dp))
        }
    }
}

@Composable
private fun Main(graph: AppGraph, wantDownloads: MutableStateFlow<Boolean>) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: "home"
    val trouble by graph.trouble.collectAsStateWithLifecycle()
    val items by graph.downloads.items.collectAsStateWithLifecycle()
    var deep by remember { mutableStateOf(K.deep) }
    val room by animateColorAsState(deep, tween(700), label = "room")
    val scope = rememberCoroutineScope()

    val want by wantDownloads.collectAsStateWithLifecycle()
    LaunchedEffect(want) { if (want) { wantDownloads.value = false; nav.tab("downloads") } }
    // started without a connection: show what can be watched
    var looked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(trouble) {
        if (!looked && trouble?.offline == true && items.any { it.done }) nav.tab("downloads")
        if (trouble != null) looked = true
    }

    val open: (String) -> Unit = { nav.navigate("title/$it") }
    val side = wide()
    val activity = rememberAdmActivity(graph)
    val reserve = activity != null && (route != "home" || !side)          // beside the logo there is only room on wide screens
    // Tabs come and go beside the pages, which keep their place when the phone is opened or closed.
    Row(Modifier.fillMaxSize().background(room).windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal))) {
        if (side) Column(Modifier.width(84.dp).fillMaxHeight().background(Color(0x40000000)).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).testTag("side"),
            Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) { TABS.forEach { TabButton(it, route == it.route, items, Modifier.fillMaxWidth()) { nav.tab(it.route) } } }
        Column(Modifier.weight(1f).then(if (side) Modifier.navigationBarsPadding() else Modifier)
            .then(if (reserve) Modifier.statusBarsPadding() else Modifier)) {
            if (reserve) AdmStatus(activity, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp))
            Box(Modifier.weight(1f)) {
                NavHost(nav, "home", Modifier.fillMaxSize()) {
                    composable("home") { HomeScreen(open, { nav.tab(it) }) { deep = it } }
                    composable("movies") { deep = K.deep; WallScreen("movie", open) }
                    composable("shows") { deep = K.deep; WallScreen("show", open) }
                    composable("discover") { deep = K.deep; DiscoverScreen(open) }
                    composable("downloads") { deep = K.deep; Column(Modifier.statusBarsPadding()) { DownloadsScreen(open) } }
                    composable("title/{key}") { TitleScreen(it.arguments?.getString("key").orEmpty(), { nav.popBackStack() }, open, { nav.navigate("agents") }) { deep = it } }
                    composable("account") { deep = K.deep; AccountScreen({ nav.navigate("admin") }) { nav.popBackStack() } }
                    composable("admin") { deep = K.deep; AdminScreen(open, { nav.navigate("agents") }, { nav.navigate("account") }) { nav.popBackStack() } }
                    composable("agents") { deep = K.deep; AgentsScreen { nav.popBackStack() } }
                }
                if (route == "home") Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 18.dp, end = 10.dp, top = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("kopyo", Modifier.background(HomeControl, CircleShape).padding(horizontal = 14.dp, vertical = 4.dp), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    if (!reserve && activity != null) {
                        Box(Modifier.weight(1f).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.background(HomeControl, CircleShape).padding(horizontal = 12.dp, vertical = 8.dp)) {
                                AdmStatus(activity)
                            }
                        }
                    }
                    val me = graph.me.collectAsStateWithLifecycle().value
                    val name = me?.username.orEmpty()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (me?.admin == true) Round(Ico.gear, "Admin", { nav.navigate("admin") }, Modifier.background(HomeControl, CircleShape).testTag("admin_btn"))
                        Box(Modifier.size(48.dp).clip(CircleShape).background(HomeControl).clickable(role = Role.Button) { nav.navigate("account") }.semantics { contentDescription = "Your account" }, Alignment.Center) {
                            Text(name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
            trouble?.let { Trouble(graph, it) { scope.launch { graph.refresh() } } }
            if (!side) Row(Modifier.fillMaxWidth().background(Color(0x66000000)).navigationBarsPadding().padding(vertical = 6.dp)) {
                TABS.forEach { TabButton(it, route == it.route, items, Modifier.weight(1f)) { nav.tab(it.route) } }
            }
        }
    }
}

@Composable
private fun TabButton(t: Tab, on: Boolean, items: List<Download>, modifier: Modifier, go: () -> Unit) =
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Tab, onClick = go).semantics { selected = on }.padding(vertical = 6.dp),
        Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
        val n = if (t.route == "downloads") items.count { it.active } else 0
        BadgedBox({ if (n > 0) Badge(containerColor = Color.White, contentColor = Color.Black) { Text("$n") } }) {
            Icon(t.icon, null, Modifier.size(23.dp), tint = if (on) K.ink else K.mut)
        }
        Text(t.name, style = MaterialTheme.typography.labelSmall, color = if (on) K.ink else K.mut, maxLines = 1)
    }

/** One line above the tabs when the server can't be used: why, and what helps. */
@Composable
private fun Trouble(graph: AppGraph, e: ApiException, again: () -> Unit) {
    var signIn by remember { mutableStateOf(false) }
    val needs = e.code == ApiException.AUTHENTIK || e.code == ApiException.CERTIFICATE
    Row(Modifier.fillMaxWidth().background(Color(0xFF3A2F1C)).clickable(role = Role.Button) { if (needs) signIn = true else again() }.padding(horizontal = 18.dp, vertical = 10.dp),
        Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(when (e.code) {
            ApiException.AUTHENTIK -> "Your authentik sign-in has ended"
            ApiException.CERTIFICATE -> "The server's certificate changed"
            ApiException.UNREACHABLE -> "No connection to Kopyo"
            else -> e.message ?: "Kopyo does not work right now"
        }, Modifier.weight(1f), color = K.warn, style = MaterialTheme.typography.bodyMedium)
        Text(if (e.code == ApiException.AUTHENTIK) "Sign in" else if (needs) "Look at it" else "Try again", style = MaterialTheme.typography.labelLarge)
    }
    if (signIn) client()?.let { c ->
        Door(ServerAddress.show(c.server), e, { signIn = false }) { signIn = false; again() }
    }
}

@Composable
fun rememberAdmActivity(graph: AppGraph): String? {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val client by graph.client.collectAsStateWithLifecycle()
    val user by graph.me.collectAsStateWithLifecycle()
    var status by remember(client, user) {
        mutableStateOf(graph.admNotices.active(client?.server.toString(), user?.id ?: -1))
    }
    LaunchedEffect(lifecycle, client, user) {
        val api = client ?: return@LaunchedEffect
        val viewer = user ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val updates = runCatching { api.admActivity() }.getOrNull()
                if (updates != null && graph.client.value === api && graph.me.value == viewer) {
                    status = graph.admNotices.next(api.server.toString(), viewer.id, updates)
                }
                delay(6000)
            }
        }
    }
    return status
}

@Composable
fun AdmStatus(text: String?, modifier: Modifier = Modifier) {
    if (text == null) return
    Row(modifier.testTag("adm_status").semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(5.dp).background(K.ok, CircleShape))
        Text(text, color = K.ink.copy(alpha = .88f), style = MaterialTheme.typography.bodySmall,
            fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
