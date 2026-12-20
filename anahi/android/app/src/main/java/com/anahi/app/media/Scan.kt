package com.anahi.app.media

import android.content.Context
import android.net.Uri
import android.speech.RecognizerIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Vista de cámara que detecta códigos EAN/UPC con ML Kit (offline). */
@OptIn(ExperimentalGetImage::class)
@Composable
fun BarcodeScannerView(modifier: Modifier = Modifier, onCode: (String) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var reported by remember { mutableStateOf(false) }
    val scanner = remember {
        BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E).build())
    }
    DisposableEffect(Unit) { onDispose { scanner.close() } }
    val view = remember { PreviewView(ctx) }
    LaunchedEffect(Unit) {
        val provider = ProcessCameraProvider.awaitInstance(ctx)
        val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        analysis.setAnalyzer(ContextCompat.getMainExecutor(ctx)) { proxy ->
            val img = proxy.image
            if (img == null || reported) { proxy.close(); return@setAnalyzer }
            scanner.process(InputImage.fromMediaImage(img, proxy.imageInfo.rotationDegrees))
                .addOnSuccessListener { codes -> codes.firstOrNull { it.rawValue != null }?.rawValue?.let { if (!reported) { reported = true; onCode(it) } } }
                .addOnCompleteListener { proxy.close() }
        }
        runCatching { provider.unbindAll(); provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis) }
    }
    AndroidView(factory = { view }, modifier = modifier)
}

/** OCR (texto latino, offline) sobre una imagen. */
suspend fun recognizeText(ctx: Context, uri: Uri): String = suspendCancellableCoroutine { cont ->
    val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    rec.process(InputImage.fromFilePath(ctx, uri))
        .addOnSuccessListener { cont.resume(it.text); rec.close() }
        .addOnFailureListener { cont.resume(""); rec.close() }
}

fun speechIntent(prompt: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-419")
    putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
}
