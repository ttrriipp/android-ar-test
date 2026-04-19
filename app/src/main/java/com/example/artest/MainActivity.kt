package com.example.artest

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.PointF
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.artest.ui.theme.ARTestTheme
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.atan2
import kotlin.math.sqrt

class MainActivity : ComponentActivity() {
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ARTestTheme(dynamicColor = false) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    VirtualTryOnApp(analysisExecutor = analysisExecutor)
                }
            }
        }
    }

    override fun onDestroy() {
        analysisExecutor.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun VirtualTryOnApp(analysisExecutor: ExecutorService) {
    val context = LocalContext.current
    var hasPermission by rememberSaveable { mutableStateOf(context.hasCameraPermission()) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
    }

    LaunchedEffect(Unit) {
        hasPermission = context.hasCameraPermission()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color(0xFFF1E7D7)
    ) { innerPadding ->
        if (hasPermission) {
            TryOnScreen(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                analysisExecutor = analysisExecutor
            )
        } else {
            PermissionGate(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                onRequestPermission = {
                    permissionLauncher.launch(Manifest.permission.CAMERA)
                }
            )
        }
    }
}

@Composable
private fun PermissionGate(
    modifier: Modifier = Modifier,
    onRequestPermission: () -> Unit
) {
    Column(
        modifier = modifier
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF0E2A3A), Color(0xFF22536A), Color(0xFFF1E7D7))
                )
            )
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "AR Test",
            style = MaterialTheme.typography.headlineMedium,
            color = Color(0xFFF9F6EF),
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "This prototype uses the front camera to place eyeglass frames on the user’s face in real time.",
            style = MaterialTheme.typography.bodyLarge,
            color = Color(0xFFEAF3F6)
        )
        Spacer(modifier = Modifier.height(32.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFFF8F0E1)),
            shape = RoundedCornerShape(28.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "Camera access is required",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color(0xFF0F2530),
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Allow camera access to test virtual eyeglass try-on with the front camera.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF3A4A54)
                )
                Spacer(modifier = Modifier.height(18.dp))
                Button(onClick = onRequestPermission) {
                    Text(text = "Grant camera access")
                }
            }
        }
    }
}

@Composable
private fun TryOnScreen(
    analysisExecutor: ExecutorService,
    modifier: Modifier = Modifier
) {
    val frames = remember { demoFrames() }
    var selectedFrame by rememberSaveable { mutableStateOf(frames.first().id) }
    val activeFrame = frames.first { it.id == selectedFrame }
    var overlay by remember { mutableStateOf<GlassesOverlay?>(null) }

    Column(
        modifier = modifier
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFFCF7EC), Color(0xFFF3E6C6), Color(0xFFE4EEF1))
                )
            )
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = "Virtual Frame Try-On",
            style = MaterialTheme.typography.headlineSmall,
            color = Color(0xFF163646),
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Prototype spike for optical frame fitting on Android.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF49616F)
        )
        Spacer(modifier = Modifier.height(14.dp))
        CameraTryOnPreview(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(30.dp))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(30.dp)),
            analysisExecutor = analysisExecutor,
            overlay = overlay,
            frameStyle = activeFrame,
            onOverlayChanged = { next ->
                overlay = smoothOverlay(previous = overlay, next = next)
            }
        )
        Spacer(modifier = Modifier.height(14.dp))
        StatusCard(overlay = overlay, frameStyle = activeFrame)
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "Frames",
            style = MaterialTheme.typography.titleMedium,
            color = Color(0xFF163646),
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            frames.forEach { frame ->
                FrameChip(
                    frameStyle = frame,
                    selected = frame.id == selectedFrame,
                    onClick = { selectedFrame = frame.id }
                )
            }
        }
    }
}

@Composable
private fun CameraTryOnPreview(
    analysisExecutor: ExecutorService,
    overlay: GlassesOverlay?,
    frameStyle: FrameStyle,
    onOverlayChanged: (GlassesOverlay?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val faceDetector = remember {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .enableTracking()
                .build()
        )
    }
    val controller = remember(context) {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
            imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        }
    }

    DisposableEffect(lifecycleOwner, controller) {
        controller.bindToLifecycle(lifecycleOwner)
        onDispose {
            controller.clearImageAnalysisAnalyzer()
        }
    }

    DisposableEffect(controller, analysisExecutor, frameStyle, faceDetector) {
        controller.setImageAnalysisAnalyzer(
            analysisExecutor,
            MlKitAnalyzer(
                listOf(faceDetector),
                ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED,
                mainExecutor
            ) { result ->
                val faces = result.getValue(faceDetector).orEmpty()
                onOverlayChanged(buildOverlay(face = faces.firstOrNull(), frameStyle = frameStyle))
            }
        )

        onDispose {
            controller.clearImageAnalysisAnalyzer()
        }
    }

    DisposableEffect(faceDetector) {
        onDispose {
            faceDetector.close()
        }
    }

    Box(modifier = modifier.background(Color(0xFF102634))) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                PreviewView(viewContext).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    this.controller = controller
                }
            },
            update = { previewView ->
                previewView.controller = controller
            }
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            overlay?.let { drawGlasses(it) }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp)
                .background(Color(0xAA102634), RoundedCornerShape(18.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = if (overlay == null) "Point your face at the camera" else "Face tracking active",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Keep your face centered and about an arm’s length from the phone.",
                color = Color(0xFFD4E8F0),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun StatusCard(
    overlay: GlassesOverlay?,
    frameStyle: FrameStyle
) {
    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF143242))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(frameStyle.frameColor)
                    .border(2.dp, Color.White.copy(alpha = 0.4f), CircleShape)
            )
            Column {
                Text(
                    text = if (overlay == null) "Waiting for a face" else "Selected frame: ${frameStyle.label}",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFFF8F3EB),
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (overlay == null) {
                        "The overlay appears once ML Kit detects eye landmarks."
                    } else {
                        "Yaw ${overlay.yaw.toInt()}°, roll ${overlay.rotationDegrees.toInt()}°, width ${overlay.glassesWidth.toInt()} px"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFD1E2E8)
                )
            }
        }
    }
}

@Composable
private fun FrameChip(
    frameStyle: FrameStyle,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text = frameStyle.label) },
        leadingIcon = {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(frameStyle.frameColor)
            )
        }
    )
}

private fun buildOverlay(face: Face?, frameStyle: FrameStyle): GlassesOverlay? {
    face ?: return null

    val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
    val rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
    val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
    val box = face.boundingBox

    val eyeCenter = when {
        leftEye != null && rightEye != null -> midpoint(leftEye, rightEye)
        else -> Offset(box.centerX().toFloat(), box.centerY().toFloat())
    }

    val eyeDistance = when {
        leftEye != null && rightEye != null -> distance(leftEye, rightEye)
        else -> box.width() * 0.36f
    }.coerceAtLeast(120f)

    val glassesWidth = when {
        leftEye != null && rightEye != null -> eyeDistance * frameStyle.widthScale
        else -> box.width() * 0.96f
    }.coerceAtLeast(180f)

    val center = eyeCenter.copy(
        y = eyeCenter.y + (glassesWidth * frameStyle.verticalOffsetRatio)
    )
    val bridgeCenter = if (nose != null) {
        Offset(
            x = lerp(eyeCenter.x, nose.x, 0.28f),
            y = lerp(eyeCenter.y, nose.y, 0.32f) + (glassesWidth * frameStyle.bridgeOffsetRatio)
        )
    } else {
        center.copy(y = center.y + (glassesWidth * 0.02f))
    }
    val lensHeight = glassesWidth * frameStyle.lensHeightRatio
    val rotation = when {
        leftEye != null && rightEye != null -> Math.toDegrees(
            atan2(
                (rightEye.y - leftEye.y).toDouble(),
                (rightEye.x - leftEye.x).toDouble()
            )
        ).toFloat()
        else -> face.headEulerAngleZ
    }

    return GlassesOverlay(
        center = center,
        bridgeCenter = bridgeCenter,
        glassesWidth = glassesWidth,
        lensHeight = lensHeight,
        rotationDegrees = rotation,
        yaw = face.headEulerAngleY,
        frameStyle = frameStyle
    )
}

private fun smoothOverlay(previous: GlassesOverlay?, next: GlassesOverlay?): GlassesOverlay? {
    if (previous == null || next == null) {
        return next
    }

    val alpha = 0.22f
    return next.copy(
        center = lerp(previous.center, next.center, alpha),
        bridgeCenter = lerp(previous.bridgeCenter, next.bridgeCenter, alpha),
        glassesWidth = lerp(previous.glassesWidth, next.glassesWidth, alpha),
        lensHeight = lerp(previous.lensHeight, next.lensHeight, alpha),
        rotationDegrees = lerp(previous.rotationDegrees, next.rotationDegrees, alpha),
        yaw = lerp(previous.yaw, next.yaw, alpha)
    )
}

private fun DrawScope.drawGlasses(overlay: GlassesOverlay) {
    val style = overlay.frameStyle
    val totalWidth = overlay.glassesWidth
    val lensHeight = overlay.lensHeight
    val bridgeWidth = totalWidth * style.bridgeWidthRatio
    val lensWidth = (totalWidth - bridgeWidth) / 2f
    val strokeWidth = (totalWidth * 0.032f).coerceIn(6f, 18f)
    val leftLensTopLeft = Offset(
        x = overlay.center.x - (bridgeWidth / 2f) - lensWidth,
        y = overlay.bridgeCenter.y - (lensHeight / 2f)
    )
    val rightLensTopLeft = Offset(
        x = overlay.center.x + (bridgeWidth / 2f),
        y = overlay.bridgeCenter.y - (lensHeight / 2f)
    )

    rotate(degrees = overlay.rotationDegrees, pivot = overlay.center) {
        drawRoundRect(
            color = style.lensColor,
            topLeft = leftLensTopLeft,
            size = Size(lensWidth, lensHeight),
            cornerRadius = CornerRadius(style.cornerRadius, style.cornerRadius)
        )
        drawRoundRect(
            color = style.lensColor,
            topLeft = rightLensTopLeft,
            size = Size(lensWidth, lensHeight),
            cornerRadius = CornerRadius(style.cornerRadius, style.cornerRadius)
        )
        drawRoundRect(
            color = style.frameColor,
            topLeft = leftLensTopLeft,
            size = Size(lensWidth, lensHeight),
            cornerRadius = CornerRadius(style.cornerRadius, style.cornerRadius),
            style = Stroke(width = strokeWidth)
        )
        drawRoundRect(
            color = style.frameColor,
            topLeft = rightLensTopLeft,
            size = Size(lensWidth, lensHeight),
            cornerRadius = CornerRadius(style.cornerRadius, style.cornerRadius),
            style = Stroke(width = strokeWidth)
        )

        val bridgeStart = Offset(
            x = overlay.center.x - bridgeWidth / 2f,
            y = overlay.bridgeCenter.y - lensHeight * 0.04f
        )
        val bridgeEnd = Offset(
            x = overlay.center.x + bridgeWidth / 2f,
            y = overlay.bridgeCenter.y - lensHeight * 0.04f
        )
        drawLine(
            color = style.frameColor,
            start = bridgeStart,
            end = bridgeEnd,
            strokeWidth = strokeWidth * 0.9f
        )

        val templeInset = strokeWidth * 0.25f
        val leftTempleStart = Offset(
            x = leftLensTopLeft.x + templeInset,
            y = overlay.bridgeCenter.y - lensHeight * 0.1f
        )
        val rightTempleStart = Offset(
            x = rightLensTopLeft.x + lensWidth - templeInset,
            y = overlay.bridgeCenter.y - lensHeight * 0.1f
        )
        val templeLength = totalWidth * (0.26f + (overlay.yaw.absoluteValue() * 0.003f))
        drawLine(
            color = style.frameColor,
            start = leftTempleStart,
            end = Offset(leftTempleStart.x - templeLength, leftTempleStart.y + lensHeight * 0.22f),
            strokeWidth = strokeWidth * 0.8f
        )
        drawLine(
            color = style.frameColor,
            start = rightTempleStart,
            end = Offset(rightTempleStart.x + templeLength, rightTempleStart.y + lensHeight * 0.22f),
            strokeWidth = strokeWidth * 0.8f
        )
    }
}

private fun demoFrames(): List<FrameStyle> = listOf(
    FrameStyle(
        id = "classic",
        label = "Classic Black",
        frameColor = Color(0xFF121417),
        lensColor = Color(0x334FC3F7),
        widthScale = 1.88f,
        lensHeightRatio = 0.34f,
        bridgeWidthRatio = 0.14f,
        cornerRadius = 30f,
        verticalOffsetRatio = 0.04f,
        bridgeOffsetRatio = 0.02f
    ),
    FrameStyle(
        id = "amber",
        label = "Amber Round",
        frameColor = Color(0xFFA45A33),
        lensColor = Color(0x33FFD28A),
        widthScale = 1.8f,
        lensHeightRatio = 0.4f,
        bridgeWidthRatio = 0.17f,
        cornerRadius = 54f,
        verticalOffsetRatio = 0.05f,
        bridgeOffsetRatio = 0.03f
    ),
    FrameStyle(
        id = "steel",
        label = "Steel Navigator",
        frameColor = Color(0xFFC2D6DE),
        lensColor = Color(0x2277B6C8),
        widthScale = 1.96f,
        lensHeightRatio = 0.31f,
        bridgeWidthRatio = 0.16f,
        cornerRadius = 20f,
        verticalOffsetRatio = 0.03f,
        bridgeOffsetRatio = 0.015f
    )
)

private fun midpoint(first: PointF, second: PointF): Offset = Offset(
    x = (first.x + second.x) / 2f,
    y = (first.y + second.y) / 2f
)

private fun distance(first: PointF, second: PointF): Float = sqrt(
    ((second.x - first.x) * (second.x - first.x)) +
        ((second.y - first.y) * (second.y - first.y))
)

private fun lerp(start: Offset, end: Offset, fraction: Float): Offset = Offset(
    x = lerp(start.x, end.x, fraction),
    y = lerp(start.y, end.y, fraction)
)

private fun lerp(start: Float, end: Float, fraction: Float): Float = start + ((end - start) * fraction)

private fun Float.absoluteValue(): Float = if (this < 0f) -this else this

private fun Context.hasCameraPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private data class FrameStyle(
    val id: String,
    val label: String,
    val frameColor: Color,
    val lensColor: Color,
    val widthScale: Float,
    val lensHeightRatio: Float,
    val bridgeWidthRatio: Float,
    val cornerRadius: Float,
    val verticalOffsetRatio: Float,
    val bridgeOffsetRatio: Float
)

private data class GlassesOverlay(
    val center: Offset,
    val bridgeCenter: Offset,
    val glassesWidth: Float,
    val lensHeight: Float,
    val rotationDegrees: Float,
    val yaw: Float,
    val frameStyle: FrameStyle
)
