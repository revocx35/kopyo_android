package io.github.revocx35.kopyo

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import io.github.revocx35.kopyo.ui.Root
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Set when a notification asked for the downloads. */
    private val wanted = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        if (savedInstanceState == null) look(intent)
        setContent { Root((application as KopyoApp).graph, wanted) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        look(intent)
    }

    override fun onStart() {
        super.onStart()
        val graph = (application as KopyoApp).graph
        if (graph.me.value != null) lifecycleScope.launch { graph.refresh() }
    }

    private fun look(i: Intent?) { if (i?.getBooleanExtra(DOWNLOADS, false) == true) wanted.value = true }

    companion object {
        const val DOWNLOADS = "downloads"
    }
}
