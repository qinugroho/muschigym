package com.muschimeister.gym

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import java.util.concurrent.Executors

val MuschiGreen = Color(0xFF16261E)
val MuschiPanel = Color(0xFF21362B)
val MuschiAmber = Color(0xFFE07A16)
val MuschiCream = Color(0xFFF3EDE0)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MuschiGymScreen()
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
fun MuschiGymScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted -> hasCameraPermission = granted }
    )

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) launcher.launch(Manifest.permission.CAMERA)
    }

    var selectedExercise by remember { mutableStateOf(ExerciseType.BICEP_CURL) }
    var reps by remember { mutableIntStateOf(0) }
    var stage by remember { mutableStateOf("READY") }
    var angle by remember { mutableIntStateOf(0) }
    var setsCompleted by remember { mutableIntStateOf(0) }

    val engine = remember { RepCounterEngine() }
    val toneGen = remember { ToneGenerator(AudioManager.STREAM_MUSIC, 100) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MuschiGreen)
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(2.dp, MuschiAmber, RectangleShape)
                .background(MuschiPanel)
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "DER MUSCHI GYM // v1.0",
                color = MuschiCream,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
            Text(
                text = "SETS: $setsCompleted",
                color = MuschiAmber,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ExerciseType.entries.forEach { ex ->
                val active = ex == selectedExercise
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .border(2.dp, if (active) MuschiAmber else MuschiCream.copy(alpha = 0.4f), RectangleShape)
                        .background(if (active) MuschiAmber else MuschiPanel)
                        .clickable {
                            selectedExercise = ex
                            engine.reset()
                            reps = 0
                            stage = "READY"
                        }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = ex.label,
                        color = if (active) MuschiGreen else MuschiCream,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 12.dp)
                .border(2.dp, MuschiCream, RectangleShape)
        ) {
            if (hasCameraPermission) {
                AndroidView(
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                        val options = PoseDetectorOptions.Builder()
                            .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
                            .build()
                        val poseDetector = PoseDetection.getClient(options)
                        val executor = Executors.newSingleThreadExecutor()

                        cameraProviderFuture.addListener({
                            val cameraProvider = cameraProviderFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.setSurfaceProvider(previewView.surfaceProvider)
                            }

                            val imageAnalyzer = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                                .also { analysis ->
                                    analysis.setAnalyzer(executor) { imageProxy ->
                                        val mediaImage = imageProxy.image
                                        if (mediaImage != null) {
                                            val image = InputImage.fromMediaImage(
                                                mediaImage,
                                                imageProxy.imageInfo.rotationDegrees
                                            )
                                            poseDetector.process(image)
                                                .addOnSuccessListener { pose ->
                                                    val completed = engine.processPose(pose, selectedExercise)
                                                    reps = engine.repCount
                                                    stage = engine.stage
                                                    angle = engine.currentAngle.toInt()
                                                    if (completed) {
                                                        toneGen.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
                                                    }
                                                }
                                                .addOnCompleteListener {
                                                    imageProxy.close()
                                                }
                                        } else {
                                            imageProxy.close()
                                        }
                                    }
                                }

                            cameraProvider.unbindAll()
                            cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_FRONT_CAMERA,
                                preview,
                                imageAnalyzer
                            )
                        }, ContextCompat.getMainExecutor(ctx))

                        previewView
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .background(MuschiGreen.copy(alpha = 0.85f))
                    .border(1.dp, MuschiAmber, RectangleShape)
                    .padding(8.dp)
            ) {
                Text("PHASE: $stage", color = MuschiAmber, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                Text("ANGLE: $angle°", color = MuschiCream, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(2.dp, MuschiCream, RectangleShape)
                .background(MuschiPanel)
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("REPS", color = MuschiAmber, fontFamily = FontFamily.Monospace, fontSize = 14.sp)
                Text(
                    text = reps.toString().padStart(2, '0'),
                    color = MuschiCream,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 56.sp
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .border(BorderStroke(2.dp, MuschiAmber), RectangleShape)
                        .background(MuschiAmber)
                        .clickable {
                            if (reps > 0) setsCompleted++
                            engine.reset()
                            reps = 0
                            stage = "READY"
                        }
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Text(
                        "FINISH SET",
                        color = MuschiGreen,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }

                Box(
                    modifier = Modifier
                        .border(BorderStroke(2.dp, MuschiCream), RectangleShape)
                        .clickable {
                            engine.reset()
                            reps = 0
                            stage = "READY"
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    Text(
                        "RESET",
                        color = MuschiCream,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
