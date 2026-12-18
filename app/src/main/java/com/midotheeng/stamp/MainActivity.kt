package com.midotheeng.stamp

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

val Paper = Color(0xFFF7F4EE)
val Ink = Color(0xFF2B2B2B)
val Soft = Color(0xFF6F6F6F)
val Lilac = Color(0xFF8E7CC3)
val Leaf = Color(0xFFD9662B)

sealed interface Screen {
    data object Home : Screen
    data class Notebook(val chapterId: String) : Screen
    /** rapid = came from the start page: after cutting, go straight to the next stamp */
    data class Camera(val chapterId: String, val slot: Int, val rapid: Boolean = false, val fromHome: Boolean = false) : Screen
    data class Crop(
        val chapterId: String, val slot: Int, val source: Uri,
        val rapid: Boolean = false, val fromCamera: Boolean = false, val queue: List<Uri> = emptyList(),
        val fromHome: Boolean = false,
    ) : Screen
}

class MainActivity : ComponentActivity() {
    // Sync only while the app is in use: when it comes up and when you leave it.
    override fun onStart() { super.onStart(); Holder.sync(this).now() }
    override fun onStop() { super.onStop(); Holder.sync(this).now() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val state = Holder.state(this)
        val sync = Holder.sync(this)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Lilac, secondary = Leaf, background = Paper,
                    surface = Paper, onSurface = Ink, onBackground = Ink,
                )
            ) { App(state, sync) }
        }
    }
}

@Composable
fun App(state: AppState, sync: Sync) {
    val ctx = LocalContext.current
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    // Where you were survives going to the camera and back.
    val homeList = remember { LazyListState() }
    val spreads = remember { mutableMapOf<String, MutableIntState>() }
    var pending by remember { mutableStateOf<Triple<String, Int, Boolean>?>(null) }
    var pendingHome by remember { mutableStateOf(false) }

    fun label(chId: String, slot: Int): String {
        val ch = state.chapter(chId) ?: return ""
        return "#${state.book.firstNumber(ch) + slot} · ${ch.words.getOrElse(slot) { "" }}"
    }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val t = pending
        if (uri != null && t != null) screen = Screen.Crop(t.first, t.second, uri)
    }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        val t = pending
        val ch = t?.let { state.chapter(it.first) }
        if (uris.isNotEmpty() && ch != null)
            screen = Screen.Crop(ch.id, state.nextEmpty(ch), uris.first(), rapid = true, queue = uris.drop(1), fromHome = pendingHome)
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val t = pending
        if (ok && t != null) screen = Screen.Camera(t.first, t.second, t.third, pendingHome)
        else if (!ok) Toast.makeText(ctx, "Camera permission is needed to take the photo", Toast.LENGTH_SHORT).show()
    }

    fun openGallery(chId: String, slot: Int) {
        pending = Triple(chId, slot, false)
        pendingHome = false
        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    fun openCamera(chId: String, slot: Int, rapid: Boolean = false, fromHome: Boolean = false) {
        pending = Triple(chId, slot, rapid)
        pendingHome = fromHome
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            screen = Screen.Camera(chId, slot, rapid, fromHome)
        else askCamera.launch(Manifest.permission.CAMERA)
    }

    fun quickGallery(chId: String, fromHome: Boolean = false) {
        pending = Triple(chId, 0, true)
        pendingHome = fromHome
        pickMany.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    val dark = screen is Screen.Camera || screen is Screen.Crop
    val bg by androidx.compose.animation.animateColorAsState(if (dark) Color.Black else Paper, tween(170), label = "bg")
    Box(
        Modifier
            .fillMaxSize()
            .background(bg)
            .systemBarsPadding()
    ) {
        AnimatedContent(
            targetState = screen,
            transitionSpec = { fadeIn(tween(170)) togetherWith fadeOut(tween(120)) },
            contentKey = { it::class.simpleName + ((it as? Screen.Notebook)?.chapterId ?: "") },
            label = "screen",
        ) { shown ->
            when (val s = shown) {
                Screen.Home -> HomeScreen(
                    state, sync, homeList,
                    open = { screen = Screen.Notebook(it.id) },
                    quickCamera = { ch -> openCamera(ch.id, state.nextEmpty(ch), rapid = true, fromHome = true) },
                    quickGallery = { ch -> quickGallery(ch.id, fromHome = true) },
                )

                is Screen.Notebook -> {
                    val ch = state.chapter(s.chapterId)
                    if (ch == null) {
                        LaunchedEffect(Unit) { screen = Screen.Home }
                    } else {
                        BackHandler { screen = Screen.Home }
                        BookScreen(
                            state, ch,
                            spreadState = spreads.getOrPut(ch.id) { mutableIntStateOf(0) },
                            back = { screen = Screen.Home },
                            camera = { openCamera(ch.id, it) },
                            gallery = { openGallery(ch.id, it) },
                        )
                    }
                }

                is Screen.Camera -> {
                    val exit = if (s.fromHome) Screen.Home else Screen.Notebook(s.chapterId)
                    BackHandler { screen = exit }
                    CameraScreen(
                        label = label(s.chapterId, s.slot),
                        onCaptured = { f ->
                            screen = Screen.Crop(s.chapterId, s.slot, Uri.fromFile(f), rapid = s.rapid,
                                fromCamera = true, fromHome = s.fromHome)
                        },
                        onGallery = { openGallery(s.chapterId, s.slot) },
                        onBack = { screen = exit },
                    )
                }

                is Screen.Crop -> {
                    val exit = if (s.fromHome) Screen.Home else Screen.Notebook(s.chapterId)
                    BackHandler { screen = exit }
                    val nextLabel = when {
                        s.queue.isNotEmpty() -> "Cut & next (${s.queue.size} left)"
                        s.rapid && s.fromCamera -> "Cut & next photo"
                        else -> null
                    }
                    key(s) {
                        CropScreen(
                            source = s.source,
                            label = label(s.chapterId, s.slot),
                            nextLabel = nextLabel,
                            onSaved = { bmp, frame, scale, tx, ty ->
                                val ch = state.chapter(s.chapterId)
                                if (ch != null) {
                                    val id = Store.newId()
                                    Images.cutStamp(bmp, frame, scale, tx, ty, Store.blob(ctx, id))
                                    kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.Main) {
                                        state.stampSaved(ch, s.slot, id)
                                    }
                                }
                            },
                            onDone = { next ->
                                val ch = state.chapter(s.chapterId)
                                screen = when {
                                    ch == null || !next -> exit
                                    s.queue.isNotEmpty() -> Screen.Crop(
                                        ch.id, state.nextEmpty(ch), s.queue.first(), rapid = true, queue = s.queue.drop(1),
                                        fromHome = s.fromHome,
                                    )
                                    else -> Screen.Camera(ch.id, state.nextEmpty(ch), rapid = true, fromHome = s.fromHome)
                                }
                            },
                            onBack = { screen = exit },
                        )
                    }
                }
            }
        }
    }
}
