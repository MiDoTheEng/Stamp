package com.midotheeng.stamp

import android.graphics.Bitmap
import android.graphics.RectF
import android.net.Uri
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** Darkens everything outside the stamp window and outlines the perforated edge. */
@Composable
fun StampOverlay() {
    Canvas(Modifier.fillMaxSize()) {
        val f = Perf.frame(size.width, size.height)
        val stamp = Perf.path(f.left, f.top, f.width(), f.height())
        val outside = android.graphics.Path().apply {
            addRect(0f, 0f, size.width, size.height, android.graphics.Path.Direction.CW)
            op(stamp, android.graphics.Path.Op.DIFFERENCE)
        }
        drawPath(outside.asComposePath(), Color.Black.copy(alpha = 0.6f))
        drawPath(stamp.asComposePath(), Color.White, style = Stroke(2.dp.toPx()))
    }
}

@Composable
fun CameraScreen(label: String, onCaptured: (File) -> Unit, onGallery: () -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }
    val capture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    }
    var flash by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    // The camera only runs while this screen is open (saves battery).
    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(ctx)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            try {
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                p.unbindAll()
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
            } catch (e: Exception) {
                Toast.makeText(ctx, "Camera error: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose { provider?.unbindAll() }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ previewView }, Modifier.fillMaxSize())
        StampOverlay()
        IconButton(onBack, Modifier.align(Alignment.TopStart).padding(6.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
        }
        Text(
            "$label\nFit it inside the stamp", textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            color = Color.White, fontSize = 15.sp,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp),
        )
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 28.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onGallery) { Text("Gallery", color = Color.White) }
            Box(
                Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .border(4.dp, Color.White, CircleShape)
                    .padding(8.dp)
                    .clip(CircleShape)
                    .background(if (busy) Color.Gray else Color.White)
                    .clickable(enabled = !busy) {
                        busy = true
                        capture.flashMode = if (flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
                        val f = File(ctx.cacheDir, "capture.jpg")
                        capture.takePicture(
                            ImageCapture.OutputFileOptions.Builder(f).build(),
                            ContextCompat.getMainExecutor(ctx),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(r: ImageCapture.OutputFileResults) { onCaptured(f) }
                                override fun onError(e: ImageCaptureException) {
                                    busy = false
                                    Toast.makeText(ctx, "Couldn't take the photo", Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    }
            )
            TextButton({ flash = !flash }) { Text(if (flash) "Flash on" else "Flash off", color = Color.White) }
        }
    }
}

/** Move / zoom the photo under the stamp window, then cut it. */
@Composable
fun CropScreen(
    source: Uri,
    label: String,
    nextLabel: String?,
    onSaved: (Bitmap, RectF, Float, Float, Float) -> Unit,
    onDone: (next: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf(IntSize.Zero) }
    var scale by remember { mutableFloatStateOf(0f) }
    var tx by remember { mutableFloatStateOf(0f) }
    var ty by remember { mutableFloatStateOf(0f) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(source) {
        val b = withContext(Dispatchers.IO) { Images.load(ctx, source) }
        if (b == null) failed = true else bmp = b
    }
    DisposableEffect(Unit) { onDispose { bmp?.recycle() } }

    // Start like the camera preview: photo fills the screen, centred.
    fun fit(b: Bitmap) {
        if (view.width == 0) return
        scale = max(view.width.toFloat() / b.width, view.height.toFloat() / b.height)
        tx = (view.width - b.width * scale) / 2
        ty = (view.height - b.height * scale) / 2
    }
    LaunchedEffect(bmp, view) { bmp?.let { fit(it) } }

    val image = remember(bmp) { bmp?.asImageBitmap() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { view = it }
            .pointerInput(bmp) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val b = bmp ?: return@detectTransformGestures
                    val min = 0.2f * max(size.width.toFloat() / b.width, size.height.toFloat() / b.height)
                    val ns = (scale * zoom).coerceIn(min, min * 40)
                    val z = ns / scale
                    tx = centroid.x - (centroid.x - tx) * z + pan.x
                    ty = centroid.y - (centroid.y - ty) * z + pan.y
                    scale = ns
                }
            }
    ) {
        if (image != null && scale > 0f) {
            Canvas(Modifier.fillMaxSize()) {
                drawImage(
                    image,
                    dstOffset = IntOffset(tx.roundToInt(), ty.roundToInt()),
                    dstSize = IntSize((image.width * scale).roundToInt(), (image.height * scale).roundToInt()),
                    filterQuality = FilterQuality.Medium,
                )
            }
        }
        StampOverlay()
        if (bmp == null) {
            if (failed) Text("Couldn't open this photo", color = Color.White, modifier = Modifier.align(Alignment.Center))
            else CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
        IconButton(onBack, Modifier.align(Alignment.TopStart).padding(6.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
        }
        Text(
            "$label\nPinch and drag to place it", textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            color = Color.White, fontSize = 15.sp,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp),
        )
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 28.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton({
                val b = bmp ?: return@TextButton
                val r = Images.rotate(b, 90f)
                bmp = r
                fit(r)
            }) { Text("Rotate", color = Color.White) }
            fun cut(next: Boolean) {
                val b = bmp ?: return
                saving = true
                val frame = Perf.frame(view.width.toFloat(), view.height.toFloat())
                val s = scale; val x = tx; val y = ty
                scope.launch {
                    withContext(Dispatchers.IO) { onSaved(b, frame, s, x, y) }
                    File(ctx.cacheDir, "capture.jpg").delete()
                    onDone(next)
                }
            }
            if (nextLabel != null) {
                TextButton({ cut(false) }, enabled = bmp != null && !saving) { Text("Cut & done", color = Color.White) }
                Button({ cut(true) }, enabled = bmp != null && !saving) { Text(if (saving) "Cutting…" else nextLabel) }
            } else {
                Button({ cut(false) }, enabled = bmp != null && !saving) { Text(if (saving) "Cutting…" else "Cut stamp") }
            }
        }
    }
}
