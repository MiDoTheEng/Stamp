package com.midotheeng.stamp

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Page curl like a reading app. The page is hinged on its left edge (the spine).
 * [t] is where the lifted corner currently is; the fold is the perpendicular
 * bisector between that point and the corner's resting place.
 */
class CurlState(val current: MutableIntState) {
    var pages = 1
    var size by mutableStateOf(Size.Zero)
    var curl by mutableIntStateOf(0)            // 1 = turning forward, -1 = bringing the previous page back
    var t by mutableStateOf(Offset.Zero)
    var corner = Offset.Zero
    var animating = false
    private var start = Offset.Zero
    private var acc = Offset.Zero

    val canForward get() = current.intValue < pages - 1
    val canBack get() = current.intValue > 0

    /** The page can't stretch: the corner stays within one page-width of the spine. */
    private fun clamp(p: Offset): Offset {
        val a = Offset(0f, corner.y)
        val v = p - a
        val len = v.getDistance()
        val w = size.width
        return if (len > w) a + v * (w / len) else p
    }

    fun dragStart(p: Offset) { start = p; acc = Offset.Zero }

    fun drag(change: PointerInputChange, delta: Offset) {
        if (animating || size.width == 0f) return
        acc += delta
        val w = size.width
        val h = size.height
        if (curl == 0) {
            val y = if (start.y < h * 0.45f) 0f else h
            when {
                acc.x < -10f && canForward -> { curl = 1; corner = Offset(w, y) }
                acc.x > 10f && canBack -> { curl = -1; corner = Offset(w, y) }
                else -> return
            }
        }
        change.consume()
        t = if (curl == 1) clamp(Offset(w, corner.y) + Offset(acc.x * 1.15f, acc.y * 0.6f))
        else clamp(Offset(-w + acc.x * 2.1f, corner.y + acc.y * 0.6f))
    }

    suspend fun release() {
        if (curl == 0 || animating) return
        val w = size.width
        val done = if (curl == 1) t.x < w * 0.5f else t.x > -w * 0.4f
        val target = when {
            curl == 1 && done -> Offset(-w, corner.y)
            curl == 1 -> corner
            done -> corner
            else -> Offset(-w, corner.y)
        }
        animating = true
        Animatable(t, Offset.VectorConverter).animateTo(target, tween(340, easing = FastOutSlowInEasing)) {
            t = clamp(value)
        }
        if (done) current.intValue += curl
        curl = 0
        animating = false
    }

    /** Tap on Next / Back: the corner sweeps across in a gentle arc. */
    suspend fun turn(d: Int) {
        if (curl != 0 || animating || size.width == 0f) return
        if (d == 1 && !canForward || d == -1 && !canBack) return
        val w = size.width
        val h = size.height
        corner = Offset(w, h)
        animating = true
        curl = d
        val a = Animatable(0f)
        t = if (d == 1) corner else Offset(-w, h)
        a.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) {
            val e = if (d == 1) value else 1f - value
            t = clamp(Offset(w - 2f * w * e, h - sin(PI * e).toFloat() * h * 0.22f))
        }
        current.intValue += d
        curl = 0
        animating = false
    }

    // ---------- geometry ----------

    private class Fold(val mid: Offset, val n: Offset)

    private fun fold(): Fold? {
        val d = t - corner
        val len = d.getDistance()
        if (len < 1f) return null
        return Fold((t + corner) / 2f, d / len)
    }

    private fun rect() = listOf(
        Offset(0f, 0f), Offset(size.width, 0f), Offset(size.width, size.height), Offset(0f, size.height),
    )

    private fun side(p: Offset, f: Fold) = (p.x - f.mid.x) * f.n.x + (p.y - f.mid.y) * f.n.y

    /** Sutherland–Hodgman: keep the part of [poly] on one side of the fold. */
    private fun cut(poly: List<Offset>, f: Fold, keepPositive: Boolean): List<Offset> {
        val out = mutableListOf<Offset>()
        fun inside(p: Offset) = if (keepPositive) side(p, f) >= 0f else side(p, f) <= 0f
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[(i + 1) % poly.size]
            val ia = inside(a)
            val ib = inside(b)
            if (ia) out.add(a)
            if (ia != ib) {
                val sa = side(a, f)
                val sb = side(b, f)
                val k = sa / (sa - sb)
                out.add(a + (b - a) * k)
            }
        }
        return out
    }

    private fun reflect(p: Offset, f: Fold): Offset {
        val s = side(p, f)
        return p - f.n * (2f * s)
    }

    private fun path(poly: List<Offset>) = Path().apply {
        if (poly.isEmpty()) return@apply
        moveTo(poly[0].x, poly[0].y)
        for (i in 1 until poly.size) lineTo(poly[i].x, poly[i].y)
        close()
    }

    /** What is still lying flat of the turning page. */
    fun flatShape(): Shape {
        val f = fold() ?: return RectangleShape
        val poly = cut(rect(), f, keepPositive = true)
        return GenericShape { _, _ -> if (poly.size >= 3) addPath(path(poly)) }
    }

    fun drawCurl(ds: DrawScope) = with(ds) {
        val f = fold() ?: return@with
        val lifted = cut(rect(), f, keepPositive = false)
        if (lifted.size < 3) return@with
        val dens = density

        // 1. shadow falling on the page underneath, along the fold
        val shadowLen = 34f * dens
        clipPath(path(lifted)) {
            drawRect(
                Brush.linearGradient(
                    0f to Color.Black.copy(alpha = 0.38f), 1f to Color.Transparent,
                    start = f.mid, end = f.mid - f.n * shadowLen,
                )
            )
        }

        // 2. the back of the paper, folded over
        val flap = lifted.map { reflect(it, f) }
        var width = 1f
        flap.forEach { width = max(width, side(it, f)) }
        clipRect(0f, 0f, size.width, size.height) {
            // soft shadow the flap throws on the flat page
            drawPath(
                path(flap.map { it + f.n * (6f * dens) }),
                Color.Black.copy(alpha = 0.10f),
            )
            drawPath(
                path(flap),
                Brush.linearGradient(
                    0f to Color(0xFFCFC6B3),
                    0.25f to Color(0xFFF1EADB),
                    0.7f to Color(0xFFFBF7EE),
                    1f to Color(0xFFE9E1D0),
                    start = f.mid, end = f.mid + f.n * width,
                ),
            )
            drawPath(path(flap), Color.Black.copy(alpha = 0.10f), style = Stroke(0.8f * dens))
        }
    }

    companion object {
        fun lengthOf(o: Offset) = sqrt(o.x * o.x + o.y * o.y)
    }
}

@Composable
fun CurlBook(st: CurlState, modifier: Modifier, page: @Composable (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    Box(
        modifier
            .onSizeChanged { st.size = it.toSize() }
            .pointerInput(st) {
                detectDragGestures(
                    onDragStart = { st.dragStart(it) },
                    onDrag = { change, delta -> st.drag(change, delta) },
                    onDragEnd = { scope.launch { st.release() } },
                    onDragCancel = { scope.launch { st.release() } },
                )
            }
    ) {
        val cur = st.current.intValue
        val curl = st.curl
        val top = if (curl == -1) cur - 1 else cur
        val under = when (curl) { 1 -> cur + 1; -1 -> cur; else -> -1 }
        if (under >= 0) Box(Modifier.fillMaxSize()) { page(under) }
        // While turning, the top page is cut along the fold; once settled, no layer at all.
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (curl != 0) Modifier.graphicsLayer { shape = st.flatShape(); clip = true }
                    else Modifier
                )
        ) { page(top) }
        if (curl != 0) Canvas(Modifier.fillMaxSize()) { st.drawCurl(this) }
    }
}
