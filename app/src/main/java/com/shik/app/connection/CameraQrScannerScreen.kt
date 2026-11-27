@file:androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)

package com.shik.app.connection

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

@Composable
fun CameraQrScannerScreen(onCodeScanned: (String) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)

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
    var nonShikHint by remember { mutableStateOf(false) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var torchEnabled by remember { mutableStateOf(false) }
    var barcodeScanner by remember { mutableStateOf<BarcodeScanner?>(null) }
    var analysisUseCase by remember { mutableStateOf<ImageAnalysis?>(null) }
    var previewUseCase by remember { mutableStateOf<Preview?>(null) }
    var analyzerExecutor by remember { mutableStateOf<ExecutorService?>(null) }
    val disposed = remember { AtomicBoolean(false) }
    val claimed = remember { AtomicBoolean(false) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        if (!it) {
            error = if (isPersian) "برای اسکن QR باید اجازه دوربین داده شود." else "Camera permission is required to scan QR codes."
        } else {
            error = null
        }
    }

    LaunchedEffect(Unit) {
        if (!granted) permission.launch(Manifest.permission.CAMERA)
    }

    DisposableEffect(lifecycleOwner) {
        disposed.set(false)
        onDispose {
            disposed.set(true)
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            runCatching { cameraProvider?.unbindAll() }
            runCatching { barcodeScanner?.close() }
            analyzerExecutor?.shutdownNow()
            boundCamera = null
            cameraProvider = null
            barcodeScanner = null
            previewUseCase = null
            analysisUseCase = null
            analyzerExecutor = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ShikColors.IceBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp).testTag("scanner_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = shikString("بازگشت", "Back"),
                    tint = ShikColors.DeepBlue
                )
            }
            Text(
                text = shikString("اسکن QR شیک", "Scan Shik QR"),
                style = MaterialTheme.typography.titleLarge,
                color = ShikColors.DeepBlue,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (granted && boundCamera?.cameraInfo?.hasFlashUnit() == true) {
                IconButton(
                    onClick = {
                        val next = !torchEnabled
                        torchEnabled = next
                        runCatching { boundCamera?.cameraControl?.enableTorch(next) }
                    },
                    modifier = Modifier.size(48.dp).testTag("scanner_torch_button")
                ) {
                    Icon(
                        imageVector = if (torchEnabled) Icons.Outlined.FlashlightOn else Icons.Outlined.FlashlightOff,
                        contentDescription = shikString("چراغ قوه", "Flashlight"),
                        tint = if (torchEnabled) ShikColors.RoyalBlue else ShikColors.TextSecondary
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        if (granted) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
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
                                provider.unbindAll()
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
                                                var sawOtherQr = false
                                                val raw = barcodes.firstOrNull { barcode ->
                                                    val value = barcode.rawValue
                                                    if (value != null) {
                                                        val isShik = runCatching {
                                                            val qrJson = JSONObject(value)
                                                            qrJson.optString("magic") == "SHIK" && qrJson.optInt("version") == 1
                                                        }.getOrDefault(false)
                                                        if (!isShik) sawOtherQr = true
                                                        isShik
                                                    } else false
                                                }?.rawValue
                                                if (raw != null && claimed.compareAndSet(false, true) && !disposed.get()) {
                                                    nonShikHint = false
                                                    latestOnCodeScanned(raw)
                                                } else if (raw == null && sawOtherQr && !disposed.get()) {
                                                    nonShikHint = true
                                                }
                                            }
                                            .addOnFailureListener(mainExecutor) { failure ->
                                                if (!disposed.get()) {
                                                    error = failure.localizedMessage ?: if (isPersian) "خطا در خواندن QR" else "Could not read the QR code."
                                                }
                                            }
                                            .addOnCompleteListener(mainExecutor) { proxy.close() }
                                    } catch (failure: Throwable) {
                                        proxy.close()
                                        mainExecutor.execute {
                                            if (!disposed.get()) {
                                                error = failure.localizedMessage ?: if (isPersian) "پردازش تصویر ناموفق بود" else "Image processing failed."
                                            }
                                        }
                                    }
                                }
                                val camera = provider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    analysis
                                )
                                boundCamera = camera
                                cameraProvider = provider
                                previewUseCase = preview
                                analysisUseCase = analysis
                            }.onFailure { failure ->
                                runCatching { barcodeScanner?.close() }
                                barcodeScanner = null
                                if (!disposed.get()) {
                                    error = failure.localizedMessage ?: if (isPersian) "راه‌اندازی دوربین ناموفق بود" else "Could not start the camera."
                                }
                            }
                        }, mainExecutor)
                        previewView
                    },
                    modifier = Modifier.fillMaxSize()
                )

                ScannerReticleOverlay(modifier = Modifier.fillMaxSize())

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (nonShikHint) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xD9B3261E)
                        ) {
                            Text(
                                text = shikString("این کد QR متعلق به Shik نیست", "This QR code is not from Shik"),
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Black.copy(alpha = 0.58f)
                    ) {
                        Text(
                            text = shikString("کد QR دستگاه گیرنده را داخل کادر قرار بده", "Place the receiver's QR code inside the frame"),
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.CameraAlt,
                    contentDescription = null,
                    tint = ShikColors.RoyalBlue,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = shikString("برای اسکن کد QR، دسترسی دوربین لازم است.", "Camera access is required to scan the QR code."),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                    color = ShikColors.TextPrimary
                )
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = { permission.launch(Manifest.permission.CAMERA) },
                    modifier = Modifier.height(48.dp).testTag("allow_camera_button")
                ) {
                    Text(shikString("اجازه دسترسی دوربین", "Allow camera access"))
                }
            }
        }

        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ScannerReticleOverlay(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "scanner_line")
    val scanLineFraction by transition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scan_line_y"
    )

    Canvas(modifier = modifier) {
        val frameSize = minOf(size.width, size.height) * 0.66f
        val left = (size.width - frameSize) / 2f
        val top = (size.height - frameSize) / 2f
        val right = left + frameSize
        val bottom = top + frameSize
        val scrim = Color.Black.copy(alpha = 0.48f)

        // Four outer scrim rectangles around the viewfinder
        drawRect(scrim, topLeft = Offset.Zero, size = Size(size.width, top))
        drawRect(scrim, topLeft = Offset(0f, bottom), size = Size(size.width, size.height - bottom))
        drawRect(scrim, topLeft = Offset(0f, top), size = Size(left, frameSize))
        drawRect(scrim, topLeft = Offset(right, top), size = Size(size.width - right, frameSize))

        drawRoundRect(
            color = Color.White.copy(alpha = 0.32f),
            topLeft = Offset(left, top),
            size = Size(frameSize, frameSize),
            cornerRadius = CornerRadius(24f, 24f),
            style = Stroke(width = 2.5f)
        )

        val cornerLen = frameSize * 0.14f
        val stroke = 7f
        val accent = Color(0xFF48DFFF)

        // Top-left
        drawLine(accent, Offset(left, top + cornerLen), Offset(left, top), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(accent, Offset(left, top), Offset(left + cornerLen, top), strokeWidth = stroke, cap = StrokeCap.Round)
        // Top-right
        drawLine(accent, Offset(right - cornerLen, top), Offset(right, top), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(accent, Offset(right, top), Offset(right, top + cornerLen), strokeWidth = stroke, cap = StrokeCap.Round)
        // Bottom-left
        drawLine(accent, Offset(left, bottom - cornerLen), Offset(left, bottom), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(accent, Offset(left, bottom), Offset(left + cornerLen, bottom), strokeWidth = stroke, cap = StrokeCap.Round)
        // Bottom-right
        drawLine(accent, Offset(right - cornerLen, bottom), Offset(right, bottom), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(accent, Offset(right, bottom), Offset(right, bottom - cornerLen), strokeWidth = stroke, cap = StrokeCap.Round)

        // Animated scan beam
        val lineY = top + frameSize * scanLineFraction
        drawLine(
            color = accent.copy(alpha = 0.85f),
            start = Offset(left + 16f, lineY),
            end = Offset(right - 16f, lineY),
            strokeWidth = 3.5f,
            cap = StrokeCap.Round
        )
    }
}
