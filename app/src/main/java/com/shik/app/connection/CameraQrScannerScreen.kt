package com.shik.app.connection

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.common.Barcode
import org.json.JSONObject
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import com.shik.app.ui.locale.shikString

@Composable
fun CameraQrScannerScreen(onCodeScanned: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val isPersian = shikString("fa", "en") == "fa"
    val latestOnCodeScanned by rememberUpdatedState(onCodeScanned)
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var error by remember { mutableStateOf<String?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var barcodeScanner by remember { mutableStateOf<BarcodeScanner?>(null) }
    var analysisUseCase by remember { mutableStateOf<ImageAnalysis?>(null) }
    var previewUseCase by remember { mutableStateOf<Preview?>(null) }
    var analyzerExecutor by remember { mutableStateOf<ExecutorService?>(null) }
    val disposed = remember { AtomicBoolean(false) }
    val claimed = remember { AtomicBoolean(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        if (!it) error = if (isPersian) "برای اسکن QR باید اجازه دوربین داده شود." else "Camera permission is required to scan QR codes."
    }

    LaunchedEffect(Unit) {
        if (!granted) permission.launch(Manifest.permission.CAMERA)
    }

    DisposableEffect(lifecycleOwner) {
        disposed.set(false)
        onDispose {
            disposed.set(true)
            runCatching {
                val useCases = listOfNotNull(previewUseCase, analysisUseCase).toTypedArray()
                if (useCases.isNotEmpty()) cameraProvider?.unbind(*useCases)
            }
            runCatching { barcodeScanner?.close() }
            analyzerExecutor?.shutdownNow()
            cameraProvider = null
            barcodeScanner = null
            previewUseCase = null
            analysisUseCase = null
            analyzerExecutor = null
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFFF2F8FF)).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(shikString("بازگشت", "Back")) }
            Spacer(Modifier.weight(1f))
            Text(shikString("اسکن QR شیک", "Scan Shik QR"), style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(18.dp))
        if (granted) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                AndroidView(
                    factory = { ctx ->
                        val previewView = PreviewView(ctx).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        }
                        val providerFuture = ProcessCameraProvider.getInstance(ctx)
                        val executor = Executors.newSingleThreadExecutor()
                        analyzerExecutor = executor
                        providerFuture.addListener({
                            if (disposed.get()) {
                                executor.shutdownNow()
                                return@addListener
                            }
                            runCatching {
                                val provider = providerFuture.get()
                                val preview = Preview.Builder().build().also {
                                    it.setSurfaceProvider(previewView.surfaceProvider)
                                }
                                val scannerOptions = BarcodeScannerOptions.Builder()
                                    .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                                    .build()
                                val scanner = BarcodeScanning.getClient(scannerOptions)
                                barcodeScanner = scanner
                                val analysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                analysis.setAnalyzer(executor) { proxy ->
                                    val mediaImage = proxy.image
                                    if (mediaImage == null || claimed.get() || disposed.get()) {
                                        proxy.close()
                                        return@setAnalyzer
                                    }
                                    try {
                                        val input = InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
                                        scanner.process(input)
                                            .addOnSuccessListener(mainExecutor) { barcodes ->
                                                val raw = barcodes.firstOrNull { barcode ->
                                                    barcode.rawValue?.let { raw ->
                                                        runCatching {
                                                            val qrJson = JSONObject(raw)
                                                            qrJson.optString("magic") == "SHIK" && qrJson.optInt("version") == 1
                                                        }.getOrDefault(false)
                                                    } == true
                                                }?.rawValue
                                                if (raw != null && claimed.compareAndSet(false, true) && !disposed.get()) {
                                                    latestOnCodeScanned(raw)
                                                }
                                            }
                                            .addOnFailureListener(mainExecutor) { failure ->
                                                if (!disposed.get()) error = failure.localizedMessage ?: if (isPersian) "خطا در خواندن QR" else "Could not read the QR code."
                                            }
                                            .addOnCompleteListener(mainExecutor) { proxy.close() }
                                    } catch (failure: Throwable) {
                                        proxy.close()
                                        mainExecutor.execute {
                                            if (!disposed.get()) error = failure.localizedMessage ?: if (isPersian) "پردازش تصویر ناموفق بود" else "Image processing failed."
                                        }
                                    }
                                }
                                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                                cameraProvider = provider
                                previewUseCase = preview
                                analysisUseCase = analysis
                            }.onFailure { failure ->
                                runCatching { barcodeScanner?.close() }
                                barcodeScanner = null
                                if (!disposed.get()) error = failure.localizedMessage ?: if (isPersian) "راه‌اندازی دوربین ناموفق بود" else "Could not start the camera."
                            }
                        }, mainExecutor)
                        previewView
                    },
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    Modifier.fillMaxWidth(0.78f).height(260.dp).background(Color.Transparent, RoundedCornerShape(24.dp)),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Text(
                        shikString("کد QR دستگاه گیرنده را داخل کادر قرار بده", "Place the receiver's QR code inside the frame"),
                        color = Color.White,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        } else {
            Text(shikString("برای اسکن کد، دسترسی دوربین لازم است.", "Camera access is required to scan the code."))
            Button(onClick = { permission.launch(Manifest.permission.CAMERA) }) {
                Text(shikString("اجازه دسترسی دوربین", "Allow camera access"))
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
