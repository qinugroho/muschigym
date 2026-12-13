package com.muschimeister.gym

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import java.util.concurrent.Executors
import kotlinx.coroutines.delay

internal val Forest = Color(0xFF16261E)
internal val Panel = Color(0xFF21362B)
internal val Amber = Color(0xFFE07A16)
internal val Cream = Color(0xFFF3EDE0)

data class PoseFrame(val pose: Pose, val width: Int, val height: Int)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { GymScreen() }
    }
}

@Composable
private fun GymScreen() {
    val context = LocalContext.current
    val view = LocalView.current
    val engine = remember { RepCounterEngine() }
    var exercise by rememberSaveable { mutableStateOf(Exercise.PRESS) }
    var history by remember { mutableStateOf(WorkoutLog.load(context)) }
    var target by rememberSaveable { mutableIntStateOf(10) }
    var restSeconds by rememberSaveable { mutableIntStateOf(60) }
    var restUntil by remember { mutableStateOf(0L) }
    var restLeft by remember { mutableIntStateOf(0) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var rep by remember { mutableStateOf(engine.select(exercise)) }
    var frame by remember { mutableStateOf<PoseFrame?>(null) }

    fun cameraAllowed() = ContextCompat.checkSelfPermission(
        context, Manifest.permission.CAMERA
    ) == PackageManager.PERMISSION_GRANTED

    var granted by remember { mutableStateOf(cameraAllowed()) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        denied = !it
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = cameraAllowed() }

    val tone = remember {
        runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 90) }.getOrNull()
    }
    DisposableEffect(Unit) { onDispose { tone?.release() } }

    LaunchedEffect(restUntil) {
        if (restUntil == 0L) return@LaunchedEffect
        while (SystemClock.elapsedRealtime() < restUntil) {
            restLeft = ((restUntil - SystemClock.elapsedRealtime() + 999) / 1000).toInt()
            delay(200)
        }
        tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 600)
        restUntil = 0L
        rep = engine.reset()
    }

    fun finishSet() {
        if (rep.reps == 0) return
        history = WorkoutLog.add(context, exercise, rep.reps)
        rep = engine.reset()
        restLeft = restSeconds
        restUntil = SystemClock.elapsedRealtime() + restSeconds * 1000L
    }

    var gear by rememberSaveable { mutableStateOf<Gear?>(null) }

    fun choose(next: Exercise) {
        if (next != exercise) {
            exercise = next
            rep = engine.select(next)
        }
    }

    fun filter(day: Day, wanted: Gear?) {
        val inDay = Exercise.entries.filter { it.day == day }
        gear = wanted?.takeIf { g -> inDay.any { it.gear == g } }
        val list = inDay.filter { gear == null || it.gear == gear }
        if (exercise !in list) choose(list.first())
    }

    val cue = when {
        rep.angle == null -> "GET IN FRAME: ${exercise.hint}"
        rep.stage == Stage.READY -> "GO TO START POSITION"
        rep.stage == Stage.UP -> "GOOD! RETURN TO START"
        else -> "PUSH THROUGH"
    }

    Column(
        Modifier.fillMaxSize().background(Forest).safeDrawingPadding().padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Label("MUSCHIMEISTER ATHLETIC DIVISION", 10, Amber)
                Label("MUSCHI GYM", 26, Cream)
            }
            FlatButton(
                if (showHistory) "CLOSE" else "SETS ${WorkoutLog.todayCount(history)}",
                false, Modifier.width(96.dp)
            ) { showHistory = !showHistory }
        }

        val day = exercise.day
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Day.entries.forEach { item ->
                FlatButton(item.name, item == day, Modifier.weight(1f), 38) { filter(item, gear) }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FlatButton("ALL", gear == null, Modifier.weight(1f), 34) { filter(day, null) }
            Gear.entries.filter { g -> Exercise.entries.any { it.day == day && it.gear == g } }
                .forEach { g ->
                    FlatButton(g.label, gear == g, Modifier.weight(1f), 34) { filter(day, g) }
                }
        }

        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Exercise.entries.filter { it.day == day && (gear == null || it.gear == gear) }
                .forEach { item ->
                    FlatButton(item.label, item == exercise, Modifier.width(140.dp)) { choose(item) }
                }
        }

        // One block per goal rep.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(target) { i ->
                Box(Modifier.weight(1f).height(10.dp).background(if (i < rep.reps) Amber else Panel))
            }
        }

        Box(
            Modifier.fillMaxWidth().weight(1f).background(Panel)
                .border(2.dp, Cream, RectangleShape).padding(2.dp).clipToBounds(),
            contentAlignment = Alignment.Center
        ) {
            if (granted) {
                CameraFeed { next ->
                    frame = next
                    // Movement during rest is not counted.
                    if (restUntil == 0L) {
                        val state = engine.process(next.pose)
                        rep = state
                        if (state.repCompleted) {
                            tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            if (state.reps >= target) finishSet()
                        }
                    }
                }
                SkeletonOverlay(frame)
            } else {
                Column(
                    Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Label("CAMERA ACCESS NEEDED TO COUNT REPS", 14, Cream)
                    FlatButton("ALLOW CAMERA", true) {
                        permission.launch(Manifest.permission.CAMERA)
                    }
                    if (denied) {
                        FlatButton("OPEN SETTINGS", false) {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null)
                                )
                            )
                        }
                    }
                }
            }
            if (granted) {
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Forest).padding(8.dp),
                    contentAlignment = Alignment.Center) { Label(cue, 13, Cream) }
                Column(
                    Modifier.align(Alignment.BottomStart).background(Forest)
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Label(rep.reps.toString().padStart(2, '0'), 80, Cream)
                    Label("OF $target REPS", 12, Amber)
                }
                // Range-of-motion meter: fill it to the top to score.
                Box(
                    Modifier.align(Alignment.CenterEnd).padding(8.dp).width(18.dp).height(220.dp)
                        .background(Forest).border(2.dp, Cream, RectangleShape),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(rep.progress).background(Amber))
                }
            }
            if (restUntil != 0L) RestPanel(restLeft) {
                restUntil = 0L
                rep = engine.reset()
            }
            if (showHistory) HistoryPanel(history)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FlatButton("GOAL $target", false, Modifier.weight(1f)) {
                target = when (target) { 8 -> 10; 10 -> 12; 12 -> 15; else -> 8 }
            }
            FlatButton("REST ${restSeconds}S", false, Modifier.weight(1f)) {
                restSeconds = when (restSeconds) { 30 -> 60; 60 -> 90; else -> 30 }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FlatButton("FINISH SET", true, Modifier.weight(2f)) { finishSet() }
            FlatButton("RESET", false, Modifier.weight(1f)) { rep = engine.reset() }
        }
    }
}

@Composable
internal fun Label(text: String, size: Int, color: Color) {
    Text(
        text = text,
        color = color,
        textAlign = TextAlign.Center,
        style = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = size.sp,
            fontFeatureSettings = "tnum"
        )
    )
}

@Composable
internal fun FlatButton(
    text: String,
    filled: Boolean,
    modifier: Modifier = Modifier,
    height: Int = 52,
    onClick: () -> Unit
) {
    Box(
        modifier
            .height(height.dp)
            .background(if (filled) Amber else Panel, RectangleShape)
            .border(2.dp, Amber, RectangleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Label(text, 13, if (filled) Forest else Cream)
    }
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraFeed(onPose: (PoseFrame) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val currentOnPose by rememberUpdatedState(onPose)
    var error by remember { mutableStateOf<String?>(null) }
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(owner) {
        var disposed = false
        var provider: ProcessCameraProvider? = null
        val executor = Executors.newSingleThreadExecutor()
        val detector = PoseDetection.getClient(
            PoseDetectorOptions.Builder()
                .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
                .build()
        )
        val preview = Preview.Builder().build()
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()

        analysis.setAnalyzer(executor) { proxy ->
            val media = proxy.image
            if (media == null) {
                proxy.close()
            } else {
                val rotation = proxy.imageInfo.rotationDegrees
                val sideways = rotation == 90 || rotation == 270
                val width = if (sideways) proxy.height else proxy.width
                val height = if (sideways) proxy.width else proxy.height
                detector.process(InputImage.fromMediaImage(media, rotation))
                    .addOnSuccessListener { pose ->
                        if (!disposed) currentOnPose(PoseFrame(pose, width, height))
                    }
                    .addOnCompleteListener { proxy.close() }
            }
        }

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (!disposed) {
                runCatching {
                    val cameraProvider = future.get()
                    provider = cameraProvider
                    preview.setSurfaceProvider(previewView.surfaceProvider)
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        owner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis
                    )
                }.onFailure { error = "FRONT CAMERA UNAVAILABLE" }
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            disposed = true
            analysis.clearAnalyzer()
            provider?.unbind(preview, analysis)
            detector.close()
            executor.shutdown()
        }
    }

    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
    error?.let { Label(it, 14, Amber) }
}

private val Bones = listOf(
    PoseLandmark.LEFT_SHOULDER to PoseLandmark.RIGHT_SHOULDER,
    PoseLandmark.LEFT_SHOULDER to PoseLandmark.LEFT_ELBOW,
    PoseLandmark.LEFT_ELBOW to PoseLandmark.LEFT_WRIST,
    PoseLandmark.RIGHT_SHOULDER to PoseLandmark.RIGHT_ELBOW,
    PoseLandmark.RIGHT_ELBOW to PoseLandmark.RIGHT_WRIST,
    PoseLandmark.LEFT_SHOULDER to PoseLandmark.LEFT_HIP,
    PoseLandmark.RIGHT_SHOULDER to PoseLandmark.RIGHT_HIP,
    PoseLandmark.LEFT_HIP to PoseLandmark.RIGHT_HIP,
    PoseLandmark.LEFT_HIP to PoseLandmark.LEFT_KNEE,
    PoseLandmark.LEFT_KNEE to PoseLandmark.LEFT_ANKLE,
    PoseLandmark.RIGHT_HIP to PoseLandmark.RIGHT_KNEE,
    PoseLandmark.RIGHT_KNEE to PoseLandmark.RIGHT_ANKLE
)

@Composable
private fun SkeletonOverlay(frame: PoseFrame?) {
    Canvas(Modifier.fillMaxSize()) {
        if (frame == null) return@Canvas
        // Same center-crop as PreviewView, mirrored for the front camera.
        val scale = maxOf(size.width / frame.width, size.height / frame.height)
        val dx = (size.width - frame.width * scale) / 2f
        val dy = (size.height - frame.height * scale) / 2f

        fun point(type: Int): Offset? {
            val mark = frame.pose.getPoseLandmark(type) ?: return null
            if (mark.inFrameLikelihood < RepCounterEngine.MIN_LIKELIHOOD) return null
            return Offset(
                size.width - (mark.position.x * scale + dx),
                mark.position.y * scale + dy
            )
        }

        Bones.forEach { (from, to) ->
            val a = point(from)
            val b = point(to)
            if (a != null && b != null) drawLine(Amber, a, b, strokeWidth = 3.dp.toPx())
        }
        val dot = 8.dp.toPx()
        Bones.flatMap { listOf(it.first, it.second) }.distinct().forEach { type ->
            point(type)?.let {
                drawRect(Cream, Offset(it.x - dot / 2, it.y - dot / 2), Size(dot, dot))
            }
        }
    }
}
