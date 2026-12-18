package com.midotheeng.stamp

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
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

// Fixed label styles, measured with exactly these so the four rows always fit the page
private val NumberStyle = TextStyle(fontSize = 10.sp, lineHeight = 12.sp)
private val WordStyle = TextStyle(fontSize = 8.sp, lineHeight = 10.sp, fontStyle = FontStyle.Italic)

const val PER_PAGE = 12         // 3 x 4 stamps on every paper page, like the printed book
private const val COLS = 3
private const val ROWS = 4
private val PaperPage = Color(0xFFFBF8F1)
private val Board = Color(0xFF6B5A8E)   // the hard cover peeking out around the pages

/** Stamp pages start on the left page, then a last page to add more. Always even. */
fun pageCount(ch: Chapter): Int {
    val content = (ch.words.size + PER_PAGE - 1) / PER_PAGE
    return content + 1
}

@Composable
fun BookScreen(
    state: AppState,
    ch: Chapter,
    spreadState: MutableIntState,
    back: () -> Unit,
    camera: (Int) -> Unit,
    gallery: (Int) -> Unit,
) {
    state.rev
    val first = state.book.firstNumber(ch)
    val pages = pageCount(ch)
    val spreads = pages            // one page on screen at a time
    if (spreadState.intValue > spreads - 1) spreadState.intValue = spreads - 1
    val spread = spreadState.intValue

    var chosen by remember { mutableStateOf<Int?>(null) }
    var editWord by remember { mutableStateOf<Int?>(null) }
    var printing by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<Int?>(null) }   // long-pressed stamp waiting for its new place
    var viewing by remember { mutableStateOf<Int?>(null) }  // stamp opened full screen
    val rev = state.rev

    val curl = remember(ch.id) { CurlState(spreadState) }
    // warm up the pictures of this page and the ones either side, so turning never pops in
    val ctxPre = LocalContext.current
    LaunchedEffect(spread, rev) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            for (pg in listOf(spread, spread + 1, spread - 1)) {
                if (pg < 0) continue
                for (slot in pg * PER_PAGE until minOf((pg + 1) * PER_PAGE, ch.words.size)) {
                    if (ch.stamps.containsKey(slot)) Thumbs.get(Store.stampFile(ctxPre, ch, slot), ch.version(slot))
                }
            }
        }
    }
    curl.pages = spreads
    val scope = rememberCoroutineScope()
    fun turn(d: Int) { scope.launch { curl.turn(d) } }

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
            val bookW = min(maxWidth, maxHeight / 1.42f)
            val pageW = bookW
            val pageH = min(maxHeight, bookW * 1.42f)

            Box(
                Modifier
                    .width(bookW)
                    .height(pageH)
                    .shadow(8.dp, RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp, topStart = 3.dp, bottomStart = 3.dp))
                    .background(Board, RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp, topStart = 3.dp, bottomStart = 3.dp))
                    .padding(start = 7.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            ) {
                CurlBook(curl, Modifier.fillMaxSize()) { idx ->
                    PaperPage(
                        state, ch, idx, false, pages, first, rev, moving,
                        onSlot = { slot ->
                            val m = moving
                            if (m != null) { state.moveStamp(ch, m, slot); moving = null } else chosen = slot
                        },
                        onLongSlot = { slot -> if (ch.stamps.containsKey(slot)) moving = slot },
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton({ turn(-1) }, enabled = spread > 0) { Text("‹  Back", fontSize = 16.sp) }
            Text("Page ${spread + 1} of $pages", color = Soft, fontSize = 13.sp,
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
                    if (has) Button(
                        { chosen = null; viewing = slot }, Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Ink),
                    ) { Text("Open") }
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
            state.setWord(ch, slot, it)
        }
    }
    if (printing) PrintDialog(state, ch) { printing = false }
    viewing?.let { slot ->
        StampViewer(
            file = Store.stampFile(LocalContext.current, ch, slot),
            version = ch.version(slot),
            title = "#${first + slot} · ${ch.words[slot]}",
        ) { viewing = null }
    }
}

/** Full-screen look at one stamp, at full resolution. Pinch to zoom, tap to close. */
@Composable
private fun StampViewer(file: java.io.File, version: Long, title: String, close: () -> Unit) {
    val img by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, file.path, version) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            Images.decodeFile(file, 1)?.asImageBitmap()
        }
    }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = close,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0xF2141018))
                .pointerInput(Unit) {
                    detectTransformGestures { _, p, z, _ ->
                        zoom = (zoom * z).coerceIn(1f, 5f)
                        pan = if (zoom == 1f) androidx.compose.ui.geometry.Offset.Zero else pan + p
                    }
                }
                .pointerInput(Unit) { detectTapGestures { close() } },
            contentAlignment = Alignment.Center,
        ) {
            img?.let {
                androidx.compose.foundation.Image(
                    it, title,
                    Modifier
                        .fillMaxWidth(0.88f)
                        .graphicsLayer {
                            scaleX = zoom; scaleY = zoom
                            translationX = pan.x; translationY = pan.y
                        },
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                )
            }
            Text(
                title, color = Color.White, fontSize = 15.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp),
            )
            Text(
                "Pinch to zoom · tap to close", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp),
            )
        }
    }
}

@Composable
private fun PaperPage(
    state: AppState, ch: Chapter, idx: Int, left: Boolean, pages: Int, first: Int,
    rev: Int, moving: Int?,
    onSlot: (Int) -> Unit, onLongSlot: (Int) -> Unit,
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
            idx < contentPages -> {
                val start = idx * PER_PAGE
                BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 12.dp)) {
                    val gap = 8.dp
                    val rowH = maxHeight / ROWS
                    // room for the number above and the word below, whatever the phone's font size
                    val tm = rememberTextMeasurer()
                    val labels = with(LocalDensity.current) {
                        val n = tm.measure("0", NumberStyle).size.height
                        val w = tm.measure("Ag", WordStyle).size.height
                        (n + w).toDp() + 1.dp + 8.dp
                    }
                    val fw = min((maxWidth - gap * (COLS - 1)) / COLS, (rowH - labels) * ASPECT)
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                        for (r in 0 until ROWS) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                for (c in 0 until COLS) {
                                    val slot = start + r * COLS + c
                                    if (slot < ch.words.size) MiniSlot(
                                        fw = fw,
                                        number = first + slot,
                                        word = ch.words[slot],
                                        file = if (ch.stamps.containsKey(slot)) Store.stampFile(ctx, ch, slot) else null,
                                        version = ch.version(slot),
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
        Text(
            (idx + 1).toString(), color = Soft, fontSize = 10.sp,
            modifier = Modifier
                .align(if (left) Alignment.BottomStart else Alignment.BottomEnd)
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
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
        Text(number.toString(), color = Ink, style = NumberStyle, maxLines = 1, modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.End)
        Box(Modifier.size(fw, fw / ASPECT)) {
            if (file != null) StampImage(file, version) else EmptyFrame(Modifier.fillMaxSize(), stepDp = 4.5f)
        }
        Text(word, color = Soft, style = WordStyle, fontStyle = FontStyle.Italic, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
    }
}
