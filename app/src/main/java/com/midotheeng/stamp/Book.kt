package com.midotheeng.stamp

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

const val PER_PAGE = 6          // 2 x 3 stamps on every paper page
private val PaperPage = Color(0xFFFBF8F1)
private val Board = Color(0xFF6B5A8E)   // the hard cover peeking out around the pages

/** Page 0 is the start page, then the stamp pages, then a last page to add more. Always even. */
fun pageCount(ch: Chapter): Int {
    val content = (ch.words.size + PER_PAGE - 1) / PER_PAGE
    var n = 1 + content + 1
    if (n % 2 == 1) n++
    return n
}

@Composable
fun BookScreen(
    state: AppState,
    ch: Chapter,
    spreadState: MutableIntState,
    back: () -> Unit,
    camera: (Int) -> Unit,
    gallery: (Int) -> Unit,
    quickCamera: () -> Unit,
    quickGallery: () -> Unit,
) {
    state.rev
    val first = state.book.firstNumber(ch)
    val pages = pageCount(ch)
    val spreads = pages / 2
    if (spreadState.intValue > spreads - 1) spreadState.intValue = spreads - 1
    val spread = spreadState.intValue

    var chosen by remember { mutableStateOf<Int?>(null) }
    var editWord by remember { mutableStateOf<Int?>(null) }
    var printing by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<Int?>(null) }   // long-pressed stamp waiting for its new place
    val rev = state.rev

    // Page turning: dir = 1 forward, -1 back; progress 0..1 is how far the sheet has turned.
    val progress = remember { Animatable(0f) }
    var dir by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    fun turn(d: Int) {
        if (dir != 0) return
        if (d == 1 && spread >= spreads - 1) return
        if (d == -1 && spread <= 0) return
        dir = d
        scope.launch {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(520))
            spreadState.intValue += d
            dir = 0
            progress.snapTo(0f)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Ink) }
            Column(Modifier.weight(1f)) {
                Text(ch.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Ink, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Text("${ch.stamps.size} of ${ch.words.size} collected", fontSize = 12.sp, color = Soft)
            }
            if (spread != 0) TextButton({ spreadState.intValue = 0 }) { Text("Start") }
            TextButton({ printing = true }) { Text("PDF") }
        }
        moving?.let { m ->
            Row(
                Modifier.fillMaxWidth().background(Lilac).padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Moving #${first + m} — tap its new frame (turn pages if needed)",
                    color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton({ moving = null }) { Text("Cancel", color = Color.White) }
            }
        }

        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            val bookW = maxWidth
            val pageW = bookW / 2
            val pageH = min(maxHeight, pageW * 2.05f)
            var drag by remember { mutableFloatStateOf(0f) }
            val dragSpan = with(androidx.compose.ui.platform.LocalDensity.current) { pageW.toPx() * 1.6f }

            Box(
                Modifier
                    .width(bookW)
                    .height(pageH)
                    .shadow(8.dp, RoundedCornerShape(6.dp))
                    .background(Board, RoundedCornerShape(6.dp))
                    .padding(horizontal = 3.dp, vertical = 4.dp)
                    .pointerInput(spread, spreads) {
                        detectHorizontalDragGestures(
                            onDragStart = { drag = 0f },
                            onHorizontalDrag = { change, dx ->
                                drag += dx
                                if (dir == 0) {
                                    if (drag < -10f && spread < spreads - 1) dir = 1
                                    else if (drag > 10f && spread > 0) dir = -1
                                }
                                if (dir != 0) {
                                    change.consume()
                                    val p = (abs(drag) / dragSpan).coerceIn(0f, 1f)
                                    scope.launch { progress.snapTo(p) }
                                }
                            },
                            onDragEnd = {
                                if (dir != 0) scope.launch {
                                    if (progress.value > 0.25f) {
                                        progress.animateTo(1f, tween(260))
                                        spreadState.intValue += dir
                                    } else progress.animateTo(0f, tween(200))
                                    dir = 0
                                    progress.snapTo(0f)
                                }
                            },
                            onDragCancel = {
                                if (dir != 0) scope.launch { progress.animateTo(0f); dir = 0 }
                            },
                        )
                    }
            ) {
                val innerW = pageW - 3.dp
                val page: @Composable (Int, Boolean) -> Unit = { idx, left ->
                    PaperPage(
                        state, ch, idx, left, pages, first, rev, moving,
                        onSlot = { slot ->
                            val m = moving
                            if (m != null) { state.moveStamp(ch, m, slot); moving = null } else chosen = slot
                        },
                        onLongSlot = { slot -> if (ch.stamps.containsKey(slot)) moving = slot },
                        quickCamera = quickCamera, quickGallery = quickGallery,
                    )
                }
                val p = progress.value
                val leftIdx = if (dir == -1) 2 * (spread - 1) else 2 * spread
                val rightIdx = if (dir == 1) 2 * (spread + 1) + 1 else 2 * spread + 1
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.width(innerW).fillMaxHeight()) { page(leftIdx, true) }
                    Box(Modifier.width(innerW).fillMaxHeight()) { page(rightIdx, false) }
                }
                // The sheet being turned, hinged on the spine.
                if (dir != 0) {
                    val forward = dir == 1
                    val firstHalf = p < 0.5f
                    val onRight = if (forward) firstHalf else !firstHalf
                    val idx = when {
                        forward && firstHalf -> 2 * spread + 1
                        forward -> 2 * (spread + 1)
                        firstHalf -> 2 * spread
                        else -> 2 * (spread - 1) + 1
                    }
                    val angle = if (firstHalf) 180f * p else 180f * (1 - p)
                    Box(
                        Modifier
                            .offset(x = if (onRight) innerW else 0.dp)
                            .width(innerW)
                            .fillMaxHeight()
                            .graphicsLayer {
                                cameraDistance = 14f * density
                                transformOrigin = TransformOrigin(if (onRight) 0f else 1f, 0.5f)
                                rotationY = if (onRight) -angle else angle
                            }
                    ) {
                        page(idx, !onRight)
                        Box(
                            Modifier.fillMaxSize()
                                .background(Color.Black.copy(alpha = (sin(p * PI).toFloat() * 0.22f)))
                        )
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton({ turn(-1) }, enabled = spread > 0) { Text("‹  Back", fontSize = 16.sp) }
            Text("${2 * spread + 1}–${2 * spread + 2} of $pages", color = Soft, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 12.dp))
            TextButton({ turn(1) }, enabled = spread < spreads - 1) { Text("Next  ›", fontSize = 16.sp) }
        }
    }

    chosen?.let { slot ->
        val has = ch.stamps.containsKey(slot)
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text("#${first + slot} · ${ch.words[slot]}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ chosen = null; camera(slot) }, Modifier.fillMaxWidth()) {
                        Text(if (has) "Retake with camera" else "Take a photo")
                    }
                    Button(
                        { chosen = null; gallery(slot) }, Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Leaf),
                    ) { Text("Choose from gallery") }
                    OutlinedButton({ chosen = null; editWord = slot }, Modifier.fillMaxWidth()) { Text("Change the word") }
                    if (has) OutlinedButton({ chosen = null; moving = slot }, Modifier.fillMaxWidth()) {
                        Text("Move to another frame")
                    }
                    if (has) OutlinedButton({ chosen = null; state.removeStamp(ch, slot) }, Modifier.fillMaxWidth()) {
                        Text("Remove stamp", color = Leaf)
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton({ chosen = null }) { Text("Close") } },
        )
    }
    editWord?.let { slot ->
        NameDialog("Word for #${first + slot}", ch.words[slot], { editWord = null }) {
            if (it.isNotBlank()) { ch.words[slot] = it.trim(); state.changed() }
        }
    }
    if (printing) PrintDialog(state, ch) { printing = false }
}

@Composable
private fun PaperPage(
    state: AppState, ch: Chapter, idx: Int, left: Boolean, pages: Int, first: Int,
    rev: Int, moving: Int?,
    onSlot: (Int) -> Unit, onLongSlot: (Int) -> Unit, quickCamera: () -> Unit, quickGallery: () -> Unit,
) {
    rev // a change anywhere in the book redraws the page (new words, moved stamps)
    val ctx = LocalContext.current
    // shade towards the spine, like paper curving into the binding
    val spine = if (left)
        Brush.horizontalGradient(0.82f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.16f))
    else Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.16f), 0.18f to Color.Transparent)
    Box(
        Modifier
            .fillMaxSize()
            .clip(if (left) RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp)
                  else RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
            .background(PaperPage)
    ) {
        PassportBackground(idx)
        Box(Modifier.fillMaxSize().background(spine))
        // stacked page edges on the outer side
        Row(Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd).fillMaxHeight()) {
            repeat(3) {
                Box(Modifier.width(1.dp).fillMaxHeight().background(Color(0xFFE4DED2)))
                Spacer(Modifier.width(1.dp))
            }
        }
        val contentPages = (ch.words.size + PER_PAGE - 1) / PER_PAGE
        when {
            idx == 0 -> StartPage(state, ch, rev, quickCamera, quickGallery)
            idx in 1..contentPages -> {
                val start = (idx - 1) * PER_PAGE
                BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 12.dp)) {
                    val gap = 8.dp
                    val rowH = maxHeight / 3
                    val fw = min((maxWidth - gap) / 2, (rowH - 30.dp) * ASPECT)
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                        for (r in 0 until 3) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                for (c in 0 until 2) {
                                    val slot = start + r * 2 + c
                                    if (slot < ch.words.size) MiniSlot(
                                        fw = fw,
                                        number = first + slot,
                                        word = ch.words[slot],
                                        file = if (ch.stamps.containsKey(slot)) Store.stampFile(ctx, ch.id, slot) else null,
                                        version = ch.stamps[slot] ?: 0L,
                                        selected = moving == slot,
                                        onClick = { onSlot(slot) },
                                        onLongClick = { onLongSlot(slot) },
                                    ) else Spacer(Modifier.width(fw))
                                }
                            }
                        }
                    }
                }
            }
            idx == pages - 1 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("The end… for now", fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
                        color = Soft, fontSize = 14.sp)
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton({ state.addFrames(ch) }) { Text("+ 12 frames", fontSize = 12.sp) }
                }
            }
        }
        if (idx > 0) Text(
            idx.toString(), color = Soft, fontSize = 10.sp,
            modifier = Modifier
                .align(if (left) Alignment.BottomStart else Alignment.BottomEnd)
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun StartPage(state: AppState, ch: Chapter, rev: Int, quickCamera: () -> Unit, quickGallery: () -> Unit) {
    rev
    Column(
        Modifier.fillMaxSize().padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(ch.name, fontFamily = FontFamily.Serif, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            color = Ink, textAlign = TextAlign.Center)
        Text("${ch.stamps.size} stamps", color = Soft, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        EmptyFrame(Modifier.size(54.dp, 60.dp), stepDp = 5f)
        Spacer(Modifier.height(18.dp))
        Button(quickCamera, Modifier.fillMaxWidth()) { Text("Take photo", fontSize = 13.sp) }
        Spacer(Modifier.height(8.dp))
        Button(
            quickGallery, Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Leaf),
        ) { Text("From gallery", fontSize = 13.sp) }
        Spacer(Modifier.height(8.dp))
        Text(
            "Goes into the next empty frame. Pick many photos to add them all.",
            color = Soft, fontSize = 10.sp, textAlign = TextAlign.Center, lineHeight = 13.sp,
        )
    }
    state.rev
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MiniSlot(
    fw: Dp, number: Int, word: String, file: java.io.File?, version: Long, selected: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit,
) {
    Column(
        Modifier
            .width(fw)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .then(if (selected) Modifier.border(2.dp, Lilac, RoundedCornerShape(3.dp)) else Modifier)
    ) {
        Text(number.toString(), color = Ink, fontSize = 11.sp, modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.End)
        Box(Modifier.size(fw, fw / ASPECT)) {
            if (file != null) StampImage(file, version) else EmptyFrame(Modifier.fillMaxSize(), stepDp = 4.5f)
        }
        Text(word, color = Soft, fontSize = 9.sp, fontStyle = FontStyle.Italic, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
    }
}
