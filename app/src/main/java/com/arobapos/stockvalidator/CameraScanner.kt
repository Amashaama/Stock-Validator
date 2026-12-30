package com.arobapos.stockvalidator

import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

/** Live camera preview + ML Kit barcode detection. A code is reported after it is read in 2 consecutive frames. */
@Composable
fun CameraScanner(
    modifier: Modifier,
    paused: Boolean,
    torch: Boolean,
    qrOnly: Boolean = false,
    onHasFlash: (Boolean) -> Unit = {},
    onBarcode: (String) -> Unit,
) {
    val owner = LocalLifecycleOwner.current
    val pausedNow by rememberUpdatedState(paused)
    val onCode by rememberUpdatedState(onBarcode)
    val onFlash by rememberUpdatedState(onHasFlash)
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember(qrOnly) {
        BarcodeScanning.getClient(
            // Product scanning reads shop barcodes only; the QR setting is read only on the setup screen
            (if (qrOnly) BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            else BarcodeScannerOptions.Builder().setBarcodeFormats(
                Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39, Barcode.FORMAT_CODE_93,
                Barcode.FORMAT_ITF, Barcode.FORMAT_CODABAR,
            )).build()
        )
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val boundUseCases = remember { mutableListOf<UseCase>() }
    var boundAnalysis by remember { mutableStateOf<ImageAnalysis?>(null) }
    val disposed = remember { booleanArrayOf(false) }
    val last = remember { arrayOf<Any?>(null, 0) }

    // Clear stale frame match whenever scanning is paused so resuming requires 2 fresh frames
    LaunchedEffect(paused) {
        if (paused) {
            last[0] = null
            last[1] = 0
        }
    }

    AndroidView(modifier = modifier, factory = { c ->
        PreviewView(c).also { pv ->
            val future = ProcessCameraProvider.getInstance(c)
            future.addListener({
                if (disposed[0]) return@addListener
                runCatching {
                    val p = future.get()
                    if (disposed[0]) return@runCatching
                    provider = p
                    val preview = Preview.Builder().build().also { it.surfaceProvider = pv.surfaceProvider }
                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(
                            ResolutionSelector.Builder().setResolutionStrategy(
                                ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                            ).build()
                        )
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(executor) { proxy ->
                        val img = proxy.image
                        if (img == null || pausedNow || disposed[0]) {
                            proxy.close()
                        } else {
                            try {
                                scanner.process(InputImage.fromMediaImage(img, proxy.imageInfo.rotationDegrees))
                                    .addOnSuccessListener { list ->
                                        if (pausedNow || disposed[0]) return@addOnSuccessListener
                                        val v = list.firstNotNullOfOrNull { it.rawValue?.takeIf(String::isNotBlank) }
                                        if (v == null) {
                                            last[0] = null
                                            last[1] = 0
                                            return@addOnSuccessListener
                                        }
                                        if (v == last[0]) last[1] = (last[1] as Int) + 1 else { last[0] = v; last[1] = 1 }
                                        if ((last[1] as Int) >= 2) {
                                            last[0] = null
                                            last[1] = 0
                                            onCode(v)
                                        }
                                    }
                                    .addOnCompleteListener { proxy.close() }
                            } catch (_: Exception) {
                                proxy.close()
                            }
                        }
                    }
                    p.unbindAll()
                    val cam = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                    boundUseCases.clear()
                    boundUseCases.add(preview)
                    boundUseCases.add(analysis)
                    boundAnalysis = analysis
                    camera = cam
                    onFlash(cam.cameraInfo.hasFlashUnit())
                }
            }, ContextCompat.getMainExecutor(c))
        }
    })

    val torchNow by rememberUpdatedState(torch)
    LaunchedEffect(camera, torch) {
        camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(torch)
    }
    // Re-sync physical torch after returning from background/lock screen
    DisposableEffect(owner, camera) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(torchNow)
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    DisposableEffect(scanner) {
        onDispose {
            disposed[0] = true
            boundAnalysis?.clearAnalyzer()
            boundAnalysis = null
            // Unbind only THIS composable's use cases (never unbindAll) so an entering camera is never killed
            if (boundUseCases.isNotEmpty()) {
                runCatching { provider?.unbind(*boundUseCases.toTypedArray()) }
                boundUseCases.clear()
            }
            camera = null
            provider = null
            runCatching {
                executor.execute { runCatching { scanner.close() } }
                executor.shutdown()
            }
        }
    }
}
