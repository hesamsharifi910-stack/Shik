@file:androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)

package com.shik.app.connection

import androidx.activity.compose.BackHandler
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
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

    val (prereqState, refreshPrereqs) = rememberConnectionPrerequisites()
    val prereqsReady = prereqState.allSatisfied(requireCamera = true)

    var error by remember { mutableStateOf<String?>(null) }
    var nonShikHint by remember { mutableStateOf(false) }
    var isCodeClaimed by remember { mutableStateOf(false) }
    var isCameraActive by remember { mutableStateOf(false) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var torchEnabled by remember { mutableStateOf(false) }
    var barcodeScanner by remember { mutableStateOf<BarcodeScanner?>(null) }
    var analysisUseCase by remember { mutableStateOf<ImageAnalysis?>(null) }
    var previewUseCase by remember { mutableStateOf<Preview?>(null) }
    var analyzerExecutor by remember { mutableStateOf<ExecutorService?>(null) }
    val disposed = remember { AtomicBoolean(false) }
    val claimed = remember { AtomicBoolean(false) }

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
            isCameraActive = false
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
            if (prereqsReady && boundCamera?.cameraInfo?.hasFlashUnit() == true) {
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

        if (!prereqsReady) {
            ConnectionPrerequisitePrompt(
                state = prereqState,
                requireCamera = true,
                onRefreshState = refreshPrereqs,
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
        } else {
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
                                                    isCodeClaimed = true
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
                                val cameraSelector = when {
                                    provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                                    provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                                    else -> throw IllegalStateException(
                                        if (isPersian) "دوربینی روی این دستگاه در دسترس نیست."
                                        else "No usable camera found on this device."
                                    )
                                }
                                val camera = provider.bindToLifecycle(
                                    lifecycleOwner,
                                    cameraSelector,
                                    preview,
                                    analysis
                                )
                                boundCamera = camera
                                cameraProvider = provider
                                previewUseCase = preview
                                analysisUseCase = analysis
                                isCameraActive = true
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

                ScannerReticleOverlay(
                    isScanningActive = prereqsReady && isCameraActive && !isCodeClaimed && error == null,
                    isCodeDetected = isCodeClaimed,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("scanner_reticle_overlay")
                )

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
        }

        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ScannerReticleOverlay(
    isScanningActive: Boolean,
    isCodeDetected: Boolean,
    modifier: Modifier = Modifier
) {
    val cycleProgress: Float
    val pulseAlpha: Float
    if (isScanningActive) {
        val transition = rememberInfiniteTransition(label = "scanner_laser_transition")
        val animatedCycle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 2f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "scanner_laser_cycle"
        )
        val animatedPulse by transition.animateFloat(
            initialValue = 0.72f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 950, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "scanner_corner_pulse"
        )
        cycleProgress = animatedCycle
        pulseAlpha = animatedPulse
    } else {
        cycleProgress = 0.5f
        pulseAlpha = 0.9f
    }

    val bracketColor by animateColorAsState(
        targetValue = when {
            isCodeDetected -> Color(0xFF34D399)
            isScanningActive -> ShikColors.Cyan
            else -> ShikColors.White.copy(alpha = 0.75f)
        },
        animationSpec = tween(durationMillis = 220),
        label = "scanner_bracket_color"
    )

    Canvas(modifier = modifier) {
        val frameSize = minOf(size.width, size.height) * 0.68f
        val left = (size.width - frameSize) / 2f
        val top = (size.height - frameSize) / 2f
        val right = left + frameSize
        val bottom = top + frameSize
        val frameRadius = 26.dp.toPx()

        val windowPath = Path().apply {
            addRoundRect(
                RoundRect(
                    left = left,
                    top = top,
                    right = right,
                    bottom = bottom,
                    cornerRadius = CornerRadius(frameRadius, frameRadius)
                )
            )
        }

        // Darkened outer viewfinder scrim with smooth rounded cutout
        clipPath(path = windowPath, clipOp = ClipOp.Difference) {
            drawRect(color = Color.Black.copy(alpha = 0.52f))
        }

        // Animated laser sweep clipped neatly inside the rounded scanning frame
        if (isScanningActive) {
            val movingDown = cycleProgress <= 1f
            val linearT = if (movingDown) cycleProgress else (2f - cycleProgress)
            val easedT = (0.5f - 0.5f * kotlin.math.cos(linearT * Math.PI)).toFloat()
            val verticalInset = 18.dp.toPx()
            val travelSpan = (frameSize - verticalInset * 2f).coerceAtLeast(1f)
            val lineY = top + verticalInset + travelSpan * easedT
            val trailHeight = 58.dp.toPx()
            val beamHorizontalInset = 10.dp.toPx()
            val beamLeft = left + beamHorizontalInset
            val beamRight = right - beamHorizontalInset
            val beamWidth = (beamRight - beamLeft).coerceAtLeast(1f)

            clipPath(path = windowPath) {
                val trailTop = if (movingDown) lineY - trailHeight else lineY
                val trailColors = if (movingDown) {
                    listOf(
                        Color.Transparent,
                        ShikColors.Cyan.copy(alpha = 0.08f),
                        ShikColors.Cyan.copy(alpha = 0.28f)
                    )
                } else {
                    listOf(
                        ShikColors.Cyan.copy(alpha = 0.28f),
                        ShikColors.Cyan.copy(alpha = 0.08f),
                        Color.Transparent
                    )
                }
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = trailColors,
                        startY = trailTop,
                        endY = trailTop + trailHeight
                    ),
                    topLeft = Offset(left, trailTop),
                    size = Size(frameSize, trailHeight)
                )

                // Soft bloom halo behind the active laser beam
                val haloHalfHeight = 6.dp.toPx()
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            ShikColors.Cyan.copy(alpha = 0.45f),
                            ShikColors.Cyan.copy(alpha = 0.55f),
                            ShikColors.Cyan.copy(alpha = 0.45f),
                            Color.Transparent
                        ),
                        startX = beamLeft,
                        endX = beamRight
                    ),
                    topLeft = Offset(beamLeft, lineY - haloHalfHeight),
                    size = Size(beamWidth, haloHalfHeight * 2f)
                )

                // Crisp high-contrast laser beam core
                drawLine(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            ShikColors.Cyan,
                            ShikColors.White,
                            ShikColors.Cyan,
                            Color.Transparent
                        ),
                        startX = beamLeft,
                        endX = beamRight
                    ),
                    start = Offset(beamLeft, lineY),
                    end = Offset(beamRight, lineY),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        // Rounded glowing corner reticles (without a closed rectangular box)
        val cornerLen = frameSize * 0.14f
        val arcDiameter = frameRadius * 2f
        val cornerStroke = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
        val activeCornerColor = bracketColor.copy(alpha = pulseAlpha)

        val cornerPath = Path().apply {
            // Top-left
            moveTo(left, top + frameRadius + cornerLen)
            lineTo(left, top + frameRadius)
            arcTo(
                rect = androidx.compose.ui.geometry.Rect(left, top, left + arcDiameter, top + arcDiameter),
                startAngleDegrees = 180f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false
            )
            lineTo(left + frameRadius + cornerLen, top)

            // Top-right
            moveTo(right - frameRadius - cornerLen, top)
            lineTo(right - frameRadius, top)
            arcTo(
                rect = androidx.compose.ui.geometry.Rect(right - arcDiameter, top, right, top + arcDiameter),
                startAngleDegrees = 270f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false
            )
            lineTo(right, top + frameRadius + cornerLen)

            // Bottom-right
            moveTo(right, bottom - frameRadius - cornerLen)
            lineTo(right, bottom - frameRadius)
            arcTo(
                rect = androidx.compose.ui.geometry.Rect(right - arcDiameter, bottom - arcDiameter, right, bottom),
                startAngleDegrees = 0f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false
            )
            lineTo(right - frameRadius - cornerLen, bottom)

            // Bottom-left
            moveTo(left + frameRadius + cornerLen, bottom)
            lineTo(left + frameRadius, bottom)
            arcTo(
                rect = androidx.compose.ui.geometry.Rect(left, bottom - arcDiameter, left + arcDiameter, bottom),
                startAngleDegrees = 90f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false
            )
            lineTo(left, bottom - frameRadius - cornerLen)
        }
        drawPath(path = cornerPath, color = activeCornerColor, style = cornerStroke)
    }
}
