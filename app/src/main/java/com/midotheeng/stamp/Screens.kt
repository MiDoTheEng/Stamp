package com.midotheeng.stamp

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/* ---------------- Home: the book and its chapters ---------------- */

@Composable
fun HomeScreen(
    state: AppState, sync: Sync, list: LazyListState, open: (Chapter) -> Unit,
    quickCamera: (Chapter) -> Unit, quickGallery: (Chapter) -> Unit,
) {
    state.rev // redraw on changes
    val book = state.book
    var naming by remember { mutableStateOf<Chapter?>(null) }   // rename target
    var newChapter by remember { mutableStateOf(false) }
    var renameBook by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Chapter?>(null) }
    var printing by remember { mutableStateOf(false) }
    var setupSync by remember { mutableStateOf(false) }
    var targetId by remember { mutableStateOf<String?>(null) }
    var pickTarget by remember { mutableStateOf(false) }
    val target = book.chapters.firstOrNull { it.id == targetId } ?: book.chapters.lastOrNull()

    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(Modifier.padding(bottom = 8.dp)) {
                Text(
                    book.title, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Ink,
                    modifier = Modifier.clickable { renameBook = true },
                )
                Text(
                    "${book.totalStamps()} stamps · ${book.chapters.size} chapters",
                    color = Soft, fontSize = 14.sp,
                )
                // cloud sync status; tap to sync now or set it up
                Row(
                    Modifier
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (sync.ok) Color(0xFFECE6F7) else Color(0xFFFBE3D8))
                        .clickable { if (sync.configured) sync.now() else setupSync = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                        if (sync.busy) CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
                        else Text("☁", fontSize = 13.sp, color = if (sync.ok) Lilac else Leaf)
                    }
                    Text(
                        "  " + if (sync.configured) sync.status else "Set up sync between your devices",
                        fontSize = 13.sp, color = Ink,
                    )
                    if (sync.configured) Text(
                        "   ⚙", fontSize = 13.sp, color = Soft,
                        modifier = Modifier.clickable { setupSync = true },
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { printing = true }) { Text("Book PDF") }
                    OutlinedButton(onClick = { newChapter = true }) {
                        Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Text(" Chapter")
                    }
                }
            }
        }
        item {
            // Quick add: straight from the first page of the app
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White)
                    .padding(16.dp),
            ) {
                Text("Add stamps", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                Box {
                    TextButton({ pickTarget = true }, contentPadding = PaddingValues(0.dp)) {
                        Text("into: ${target?.name ?: "new chapter"}  ▾", fontSize = 14.sp)
                    }
                    DropdownMenu(pickTarget, { pickTarget = false }) {
                        book.chapters.forEach { c ->
                            DropdownMenuItem({ Text(c.name) }, { targetId = c.id; pickTarget = false })
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        { quickCamera(target ?: state.addChapter("")) },
                        Modifier.weight(1f).height(52.dp),
                    ) { Text("Take photo", fontSize = 15.sp) }
                    Button(
                        { quickGallery(target ?: state.addChapter("")) },
                        Modifier.weight(1f).height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Leaf),
                    ) { Text("From gallery", fontSize = 15.sp) }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Each one goes into the next empty frame. Pick many photos to add them all.",
                    fontSize = 12.sp, color = Soft,
                )
            }
        }
        item { Text("Chapters", fontSize = 13.sp, color = Soft, modifier = Modifier.padding(top = 6.dp)) }
        items(book.chapters, key = { it.id }) { ch ->
            ChapterCard(
                state, ch, book.firstNumber(ch), state.rev,
                onOpen = { open(ch) },
                onRename = { naming = ch },
                onDelete = { deleting = ch },
            )
        }
    }

    if (renameBook) NameDialog("Book title", book.title, { renameBook = false }) {
        state.setTitle(it)
    }
    if (newChapter) NameDialog("New chapter", "", { newChapter = false }) {
        val ch = state.addChapter(it); open(ch)
    }
    naming?.let { ch ->
        NameDialog("Rename chapter", ch.name, { naming = null }) { state.rename(ch, it) }
    }
    deleting?.let { ch ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"${ch.name}\"?") },
            text = { Text("Its ${ch.stamps.size} stamps will be removed from the app.") },
            confirmButton = { TextButton({ state.deleteChapter(ch); deleting = null }) { Text("Delete", color = Leaf) } },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } },
        )
    }
    if (printing) PrintDialog(state, null) { printing = false }
    if (setupSync) SyncDialog(sync) { setupSync = false }
}

@Composable
fun SyncDialog(sync: Sync, dismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var repo by remember { mutableStateOf(sync.repo) }
    var token by remember { mutableStateOf(sync.token) }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!checking) dismiss() },
        title = { Text("Sync with GitHub") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Do this once, then paste the same two things on your other device:\n\n" +
                        "1. On GitHub make a new repository named stamp-book and set it to Private.\n" +
                        "2. Settings → Developer settings → Personal access tokens → Fine-grained tokens → " +
                        "Generate new token. Repository access: Only select repositories → stamp-book. " +
                        "Permissions → Repository → Contents: Read and write. Set expiration to the longest.\n" +
                        "3. Copy the token and paste it here.",
                    fontSize = 13.sp, color = Soft, lineHeight = 18.sp,
                )
                OutlinedTextField(repo, { repo = it }, label = { Text("Repository") }, singleLine = true)
                OutlinedTextField(
                    token, { token = it }, label = { Text("Token") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                )
                error?.let { Text(it, color = Leaf, fontSize = 13.sp) }
                if (checking) Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp)); Text("  Checking…")
                }
            }
        },
        confirmButton = {
            TextButton({
                checking = true; error = null
                sync.repo = repo; sync.token = token
                scope.launch {
                    val problem = sync.test()
                    checking = false
                    if (problem != null) error = problem
                    else { dismiss(); sync.now() }
                }
            }, enabled = !checking && token.isNotBlank() && repo.contains("/")) { Text("Save & sync") }
        },
        dismissButton = {
            Row {
                if (sync.configured) TextButton({ sync.turnOff(); dismiss() }) { Text("Turn off", color = Leaf) }
                TextButton({ dismiss() }, enabled = !checking) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun ChapterCard(
    state: AppState, ch: Chapter, firstNo: Int, rev: Int,
    onOpen: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit,
) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val coverSlot = ch.stamps.keys.minOrNull()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .clickable(onClick = onOpen)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(54.dp).aspectRatio(ASPECT)) {
            if (coverSlot != null) {
                StampImage(Store.stampFile(ctx, ch, coverSlot), ch.version(coverSlot))
            } else EmptyFrame(Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(ch.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Ink)
            Text(
                "${ch.stamps.size} / ${ch.words.size} stamps · #$firstNo–${firstNo + ch.words.size - 1}",
                fontSize = 13.sp, color = Soft,
            )
        }
        Box {
            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More", tint = Soft) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Rename") }, { menu = false; onRename() })
                DropdownMenuItem({ Text("Delete") }, { menu = false; onDelete() })
            }
        }
    }
    state.rev
}

@Composable
fun StampImage(file: File, version: Long) {
    val key = Thumbs.key(file, version)
    // keep showing the last picture until the new one is ready, so nothing blinks
    var img by remember { mutableStateOf(Thumbs.cache.get(key)) }
    var shownKey by remember { mutableStateOf(if (img != null) key else "") }
    val alpha = remember { androidx.compose.animation.core.Animatable(if (img != null) 1f else 0f) }
    val exists = file.exists()
    LaunchedEffect(key, exists) {
        if (shownKey == key && img != null) return@LaunchedEffect
        val b = Thumbs.cache.get(key) ?: withContext(Dispatchers.IO) { Thumbs.get(file, version) }
        if (b != null) {
            img = b
            shownKey = key
            if (alpha.value < 1f) alpha.animateTo(1f, androidx.compose.animation.core.tween(180))
        }
    }
    img?.let {
        Image(
            it, null,
            Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value },
            contentScale = ContentScale.FillBounds,
        )
    }
}

/** The dotted outline like the paper notebook. */
@Composable
fun EmptyFrame(modifier: Modifier, stepDp: Float = 6f) {
    Box(modifier.drawBehind {
        val step = stepDp.dp.toPx()
        val r = (stepDp * 0.18f).dp.toPx()
        val c = Color(0xFF9A9A9A)
        val nx = (size.width / step).roundToInt().coerceAtLeast(2)
        val ny = (size.height / step).roundToInt().coerceAtLeast(2)
        for (i in 0..nx) {
            val x = size.width * i / nx
            drawCircle(c, r, Offset(x, r)); drawCircle(c, r, Offset(x, size.height - r))
        }
        for (j in 1 until ny) {
            val y = size.height * j / ny
            drawCircle(c, r, Offset(r, y)); drawCircle(c, r, Offset(size.width - r, y))
        }
    })
}

/* ---------------- Dialogs ---------------- */

@Composable
fun NameDialog(title: String, initial: String, dismiss: () -> Unit, ok: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true) },
        confirmButton = { TextButton({ ok(text); dismiss() }) { Text("OK") } },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
    )
}

@Composable
fun PrintDialog(state: AppState, only: Chapter?, dismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val name = only?.name ?: state.book.title
    // 0 = save PDF, 1 = share PDF, 2 = print
    fun go(action: Int) {
        busy = true
        scope.launch {
            val pdf = try {
                withContext(Dispatchers.IO) { PrintBook.make(ctx, state.book, only) }
            } catch (e: Exception) {
                Toast.makeText(ctx, "Couldn't make the book: ${e.message}", Toast.LENGTH_LONG).show(); null
            }
            if (pdf != null) when (action) {
                0 -> {
                    val uri = try {
                        withContext(Dispatchers.IO) { PrintBook.saveToDownloads(ctx, pdf, name) }
                    } catch (_: Exception) { null }
                    if (uri != null) {
                        Toast.makeText(ctx, "Saved to Downloads/Stamp", Toast.LENGTH_LONG).show()
                        PrintBook.open(ctx, uri)
                    } else PrintBook.share(ctx, pdf)   // very old Android: let the user pick where
                }
                1 -> PrintBook.share(ctx, pdf)
                else -> PrintBook.print(ctx, pdf, name)
            }
            busy = false
            dismiss()
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        title = { Text(if (only != null) "This chapter as a book" else "Your stamp book") },
        text = {
            if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp)); Text("   Making the pages…")
            } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "A4 PDF with a cover, 12 stamps a page at real size (45 × 50 mm). " +
                        "Empty frames stay dotted so you can still glue real stamps in."
                )
                Button({ go(0) }, Modifier.fillMaxWidth()) { Text("Save PDF") }
                OutlinedButton({ go(1) }, Modifier.fillMaxWidth()) { Text("Share PDF") }
                OutlinedButton({ go(2) }, Modifier.fillMaxWidth()) { Text("Print") }
            }
        },
        confirmButton = {},
        dismissButton = { if (!busy) TextButton(dismiss) { Text("Close") } },
    )
}
