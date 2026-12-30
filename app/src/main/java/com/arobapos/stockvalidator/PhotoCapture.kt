package com.arobapos.stockvalidator

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Full-screen product photo taken inside the app: live camera with one big shutter button, then a preview with
 * Retake / Use photo. The picture is shrunk and rotated like before ([Photos.shrink]) and handed to [onUse].
 */
@Composable
fun PhotoCapture(slot: String, onUse: (File) -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var takenPath by rememberSaveable { mutableStateOf<String?>(null) }
    val taken = remember(takenPath) { takenPath?.let(::File) }
    var shown by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var torch by rememberSaveable { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val boundUseCases = remember { mutableListOf<UseCase>() }
    val disposed = remember { booleanArrayOf(false) }
    var committed by remember { mutableStateOf(false) }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    val hasTorch = camera?.cameraInfo?.hasFlashUnit() == true

    // Reload thumbnail if recreated after configuration change while reviewing a photo
    LaunchedEffect(takenPath) {
        val p = takenPath
        if (p != null && shown == null) {
            val f = File(p)
            val bmp = withContext(Dispatchers.IO) { Photos.thumbnail(f, 1280) }
            if (bmp != null) shown = bmp else { f.delete(); takenPath = null }
        }
    }

    LaunchedEffect(camera, torch, takenPath) {
        camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(torch && takenPath == null)
    }

    DisposableEffect(Unit) {
        onDispose {
            disposed[0] = true
            val changingConfig = (ctx as? android.app.Activity)?.isChangingConfigurations == true
            if (!committed && !changingConfig) takenPath?.let { File(it).delete() }
        }
    }

    fun retake() {
        taken?.delete()
        takenPath = null
        shown = null
    }

    fun cancel() {
        taken?.delete()
        takenPath = null
        onCancel()
    }

    BackHandler { if (taken != null) retake() else cancel() }

    fun shoot() {
        if (busy || camera == null) return
        busy = true
        val file = Photos.newFile(ctx, slot)
        capture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(ctx),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    if (disposed[0]) {
                        file.delete()
                        return
                    }
                    scope.launch {
                        try {
                            val bmp = withContext(Dispatchers.IO) {
                                runCatching { Photos.shrink(file) }
                                Photos.thumbnail(file, 1280)
                            }
                            if (disposed[0]) {
                                file.delete()
                            } else if (bmp == null) {
                                file.delete()
                                busy = false
                                Toast.makeText(ctx, "Could not read the photo. Try again.", Toast.LENGTH_LONG).show()
                            } else {
                                shown = bmp
                                takenPath = file.path
                                busy = false
                            }
                        } catch (ce: kotlinx.coroutines.CancellationException) {
                            file.delete()
                            throw ce
                        }
                    }
                }

                override fun onError(e: ImageCaptureException) {
                    file.delete()
                    if (disposed[0]) return
                    busy = false
                    Toast.makeText(ctx, "Could not take the photo. Try again.", Toast.LENGTH_LONG).show()
                }
            },
        )
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (taken == null) {
            val previewDisposed = remember { booleanArrayOf(false) }
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                PreviewView(c).also { pv ->
                    pv.scaleType = PreviewView.ScaleType.FIT_CENTER
                    val future = ProcessCameraProvider.getInstance(c)
                    future.addListener({
                        if (previewDisposed[0] || disposed[0]) return@addListener
                        runCatching {
                            val p = future.get()
                            if (previewDisposed[0] || disposed[0]) return@runCatching
                            provider = p
                            val preview = Preview.Builder().build().also { it.surfaceProvider = pv.surfaceProvider }
                            p.unbindAll()
                            val cam = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                            boundUseCases.clear()
                            boundUseCases.add(preview)
                            boundUseCases.add(capture)
                            camera = cam
                        }
                    }, ContextCompat.getMainExecutor(c))
                }
            })
            DisposableEffect(Unit) {
                onDispose {
                    previewDisposed[0] = true
                    if (boundUseCases.isNotEmpty()) {
                        runCatching { provider?.unbind(*boundUseCases.toTypedArray()) }
                        boundUseCases.clear()
                    }
                    // Reset camera so returning from Retake re-runs LaunchedEffect(camera, torch)
                    camera = null
                    provider = null
                }
            }

            // Translucent top bar so label & cancel are always legible over bright backgrounds
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color(0x99000000))
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = Color(0xCC19232C),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                ) {
                    Text(
                        text = if (slot == "front") "Front of Product" else "Back of Product",
                        color = AppColors.Ivory,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (hasTorch) {
                    Surface(
                        onClick = { torch = !torch },
                        color = if (torch) Color(0xE6362E22) else Color(0xCC19232C),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, if (torch) Color(0xFFFCD34D) else Color.White.copy(alpha = 0.16f)),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Icon(AppIcons.Torch, contentDescription = "Flashlight", tint = if (torch) Color(0xFFFCD34D) else AppColors.Ivory, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (torch) "Light ON" else "Light", color = if (torch) Color(0xFFFCD34D) else AppColors.Ivory, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Surface(
                    onClick = { cancel() },
                    color = Color(0xCC19232C),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                ) {
                    Text(
                        text = "Cancel",
                        color = AppColors.Ivory,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }

            // Shutter button (enabled once camera is bound)
            val ready = !busy && camera != null
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 28.dp)
                    .size(76.dp)
                    .clip(CircleShape)
                    .border(4.dp, Color.White, CircleShape)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(if (ready) Color.White else AppColors.TextSecondary)
                    .clickable(enabled = ready) { shoot() },
            )
        } else {
            shown?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = "Photo preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(bottom = 96.dp),
                )
            }
            Surface(
                color = Color(0xE619232C),
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            ) {
                Column {
                    HorizontalDivider(color = Color(0xFF3D5060))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = { retake() },
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, Color(0xFF3D5060)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Ivory),
                            modifier = Modifier.weight(1f).height(52.dp),
                        ) { Text("Retake", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                        CoastalGradientButton(
                            text = "Use Photo",
                            icon = AppIcons.Check,
                            brush = AppColors.HeroBrush,
                            contentColor = AppColors.Ivory,
                            heightDp = 52,
                            onClick = {
                                committed = true
                                taken.let(onUse)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}
