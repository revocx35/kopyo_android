package io.github.revocx35.kopyo.ui

import android.graphics.Rect
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlin.math.roundToInt

/** The bend of a folding screen, in pixels of the window. [upright]: it runs from top to bottom, like the back of a book. */
data class Fold(val bounds: Rect, val upright: Boolean, val halfOpen: Boolean) {
    /** Standing on a table like a small laptop. */
    val table get() = halfOpen && !upright
}

/** Null without a bend in this window, also on the outer screen of a folding phone. */
@Composable
fun fold(): Fold? {
    val activity = LocalActivity.current
    return produceState<Fold?>(null, activity) {
        if (activity != null) WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { info ->
            value = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()?.let {
                Fold(it.bounds, it.orientation == FoldingFeature.Orientation.VERTICAL, it.state == FoldingFeature.State.HALF_OPENED)
            }
        }
    }.value
}

/** An opened folding phone, a tablet, or a phone on its side: the tabs go to the side and pictures may be larger. */
@Composable fun wide() = LocalWindowInfo.current.containerDpSize.width >= 600.dp
/** Wide enough for two halves side by side. */
@Composable fun roomForTwo() = LocalWindowInfo.current.containerDpSize.width >= 720.dp

/** Two halves side by side. The gap lies on the bend, so that nothing has to be read across it. */
@Composable
fun TwoPanes(first: @Composable () -> Unit, second: @Composable () -> Unit) {
    val bend = fold()?.takeIf { it.upright }?.bounds
    var start by remember { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { start = it.positionInWindow().x.roundToInt() }) {
        val density = LocalDensity.current
        val whole = maxWidth
        val at = bend?.let { with(density) { (it.left - start).toDp() } }?.takeIf { it > 240.dp && it < whole - 240.dp }
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.width(at ?: (whole * 0.46f)).fillMaxHeight()) { first() }
            if (at != null) Spacer(Modifier.width(with(density) { bend.width().toDp() }))
            Box(Modifier.weight(1f).fillMaxHeight()) { second() }
        }
    }
}
