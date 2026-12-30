package io.github.revocx35.kopyo.player

import io.github.revocx35.kopyo.ui.fold
import io.github.revocx35.kopyo.ui.AdmBanner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import android.content.pm.ActivityInfo
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import io.github.revocx35.kopyo.KopyoApp
import io.github.revocx35.kopyo.ui.KopyoTheme

/** The player has a screen of its own, so that it can shrink into a small window while the app is used. */
class PlayerActivity : ComponentActivity() {
    private lateinit var model: PlayerModel
    private var small by mutableStateOf(false)
    private var halfOpen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        turn()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        model = PlayerModel(this, (application as KopyoApp).graph, lifecycleScope) { finish() }
        (application as KopyoApp).graph.stopPlayer = stop
        model.open(intent.getIntExtra(MEDIA, 0))
        setContent {
            KopyoTheme {
                LaunchedEffect(model.playing, model.error) {
                    if (model.playing && model.error == null) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                LaunchedEffect(model.ratio, model.playing) { if (Build.VERSION.SDK_INT >= 31) setPictureInPictureParams(shape()) }
                val bend = fold()
                LaunchedEffect(bend?.halfOpen) { halfOpen = bend?.halfOpen == true; turn() }
                Box(Modifier.fillMaxSize()) {
                    PlayerScreen(model, small, bend, { finish() }, { shrink() })
                    if (!small) AdmBanner((application as KopyoApp).graph, Modifier.align(Alignment.TopCenter).padding(top = 60.dp))
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        model.open(intent.getIntExtra(MEDIA, 0))
    }

    /** On its side on a phone. An opened folding phone is held as one likes, and one that stands half open on a table decides by how it stands. */
    private fun turn() {
        if (isInPictureInPictureMode) return
        val want = if (resources.configuration.smallestScreenWidthDp >= 600) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            else if (halfOpen) ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        if (requestedOrientation != want) requestedOrientation = want
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        turn()
    }

    private fun shape(): PictureInPictureParams = PictureInPictureParams.Builder()
        .setAspectRatio(Rational((model.ratio.coerceIn(0.45f, 2.35f) * 1000).toInt(), 1000))
        .apply { if (Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(model.playing) }.build()

    private fun shrink() { runCatching { enterPictureInPictureMode(shape()) } }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31 && model.playing) shrink()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        small = isInPictureInPictureMode
        // the small window was closed, not made large again
        if (!small && lifecycle.currentState == Lifecycle.State.CREATED) finish()
    }

    override fun onStart() {
        super.onStart()
        model.shown()
    }

    override fun onStop() {
        super.onStop()
        model.hidden()
    }

    /** Signed out, also while this is only a small window. */
    private val stop: () -> Unit = { model.halt(); finish() }

    override fun onDestroy() {
        (application as KopyoApp).graph.run { if (stopPlayer === stop) stopPlayer = null }
        model.release()
        super.onDestroy()
    }

    companion object {
        private const val MEDIA = "media"
        fun open(context: Context, mediaId: Int) = context.startActivity(Intent(context, PlayerActivity::class.java).putExtra(MEDIA, mediaId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
