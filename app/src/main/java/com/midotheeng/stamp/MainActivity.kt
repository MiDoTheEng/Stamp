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
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
    data class Camera(val chapterId: String, val slot: Int) : Screen
    data class Crop(val chapterId: String, val slot: Int, val source: Uri) : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val state = AppState(applicationContext)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Lilac, secondary = Leaf, background = Paper,
                    surface = Paper, onSurface = Ink, onBackground = Ink,
                )
            ) { App(state) }
        }
    }
}

@Composable
fun App(state: AppState) {
    val ctx = LocalContext.current
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    // Scroll positions survive going to the camera and back.
    val homeList = remember { LazyListState() }
    val grids = remember { mutableMapOf<String, LazyGridState>() }
    var pending by remember { mutableStateOf<Pair<String, Int>?>(null) }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val t = pending
        if (uri != null && t != null) screen = Screen.Crop(t.first, t.second, uri)
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val t = pending
        if (ok && t != null) screen = Screen.Camera(t.first, t.second)
        else if (!ok) Toast.makeText(ctx, "Camera permission is needed to take the photo", Toast.LENGTH_SHORT).show()
    }

    fun openGallery(chId: String, slot: Int) {
        pending = chId to slot
        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    fun openCamera(chId: String, slot: Int) {
        pending = chId to slot
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            screen = Screen.Camera(chId, slot)
        else askCamera.launch(Manifest.permission.CAMERA)
    }

    val dark = screen is Screen.Camera || screen is Screen.Crop
    Box(
        Modifier
            .fillMaxSize()
            .background(if (dark) Color.Black else Paper)
            .systemBarsPadding()
    ) {
        when (val s = screen) {
            Screen.Home -> HomeScreen(
                state, homeList,
                open = { screen = Screen.Notebook(it.id) },
            )

            is Screen.Notebook -> {
                val ch = state.chapter(s.chapterId)
                if (ch == null) {
                    LaunchedEffect(Unit) { screen = Screen.Home }
                } else {
                    BackHandler { screen = Screen.Home }
                    NotebookScreen(
                        state, ch,
                        grid = grids.getOrPut(ch.id) { LazyGridState() },
                        back = { screen = Screen.Home },
                        camera = { openCamera(ch.id, it) },
                        gallery = { openGallery(ch.id, it) },
                    )
                }
            }

            is Screen.Camera -> {
                BackHandler { screen = Screen.Notebook(s.chapterId) }
                CameraScreen(
                    onCaptured = { f -> screen = Screen.Crop(s.chapterId, s.slot, Uri.fromFile(f)) },
                    onGallery = { openGallery(s.chapterId, s.slot) },
                    onBack = { screen = Screen.Notebook(s.chapterId) },
                )
            }

            is Screen.Crop -> {
                BackHandler { screen = Screen.Notebook(s.chapterId) }
                CropScreen(
                    source = s.source,
                    onSaved = { bmp, frame, scale, tx, ty ->
                        val ch = state.chapter(s.chapterId)
                        if (ch != null) {
                            Images.cutStamp(bmp, frame, scale, tx, ty, Store.stampFile(ctx, ch.id, s.slot))
                            state.stampSaved(ch, s.slot)
                        }
                    },
                    onDone = { screen = Screen.Notebook(s.chapterId) },
                    onBack = { screen = Screen.Notebook(s.chapterId) },
                )
            }
        }
    }
}
