package com.muschimeister.gym

import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseLandmark
import kotlin.math.abs
import kotlin.math.atan2

private val ARM = listOf(
    PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_WRIST
)
private val LEG = listOf(
    PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE
)
private val RAISE = listOf(
    PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW
)
private val JACK = listOf(
    PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_WRIST
)
private val TORSO = listOf(
    PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE
)

enum class Day { PUSH, PULL, LEGS, CORE }

enum class Gear(val label: String) {
    DUMBBELL("D-BELL"), CABLE("CABLE"), SMITH("SMITH"), BODY("BODY")
}

// countHigh: the rep counts at the large angle (after visiting the small one), else the reverse.
enum class Move(val joints: List<Int>, val low: Int, val high: Int, val countHigh: Boolean) {
    CURLING(ARM, 55, 155, false),
    OVERHEAD(ARM, 100, 155, true),
    BENCH(ARM, 90, 155, true),
    PUSHDOWN(ARM, 80, 155, true),
    ROWING(ARM, 85, 150, false),
    PULLDOWN(ARM, 80, 150, false),
    PUSHING_UP(ARM, 95, 155, true),
    SIDE_RAISE(RAISE, 30, 75, true),
    SQUATTING(LEG, 100, 160, true),
    LUNGING(LEG, 105, 155, true),
    HINGE(TORSO, 110, 160, true),
    BRIDGING(TORSO, 135, 160, true),
    CRUNCH(TORSO, 75, 115, false),
    JACKING(JACK, 40, 140, true)
}

enum class Exercise(val label: String, val day: Day, val gear: Gear, val move: Move) {
    PRESS("DB SHOULDER PRESS", Day.PUSH, Gear.DUMBBELL, Move.OVERHEAD),
    SMITH_PRESS("SMITH SHOULDER PRESS", Day.PUSH, Gear.SMITH, Move.OVERHEAD),
    DB_BENCH("DB BENCH PRESS", Day.PUSH, Gear.DUMBBELL, Move.BENCH),
    SMITH_BENCH("SMITH BENCH PRESS", Day.PUSH, Gear.SMITH, Move.BENCH),
    PUSHDOWN_C("TRICEP PUSHDOWN", Day.PUSH, Gear.CABLE, Move.PUSHDOWN),
    RAISE_SIDE("DB LATERAL RAISE", Day.PUSH, Gear.DUMBBELL, Move.SIDE_RAISE),
    CABLE_RAISE("CABLE LATERAL RAISE", Day.PUSH, Gear.CABLE, Move.SIDE_RAISE),
    PUSHUP("PUSH-UP", Day.PUSH, Gear.BODY, Move.PUSHING_UP),
    CURL("DB CURL", Day.PULL, Gear.DUMBBELL, Move.CURLING),
    CABLE_CURL("CABLE CURL", Day.PULL, Gear.CABLE, Move.CURLING),
    DB_ROW("DB ROW", Day.PULL, Gear.DUMBBELL, Move.ROWING),
    CABLE_ROW("SEATED CABLE ROW", Day.PULL, Gear.CABLE, Move.ROWING),
    SMITH_ROW("SMITH ROW", Day.PULL, Gear.SMITH, Move.ROWING),
    LAT_PULL("LAT PULLDOWN", Day.PULL, Gear.CABLE, Move.PULLDOWN),
    SMITH_SQUAT("SMITH SQUAT", Day.LEGS, Gear.SMITH, Move.SQUATTING),
    GOBLET("GOBLET SQUAT", Day.LEGS, Gear.DUMBBELL, Move.SQUATTING),
    SQUAT("AIR SQUAT", Day.LEGS, Gear.BODY, Move.SQUATTING),
    DB_LUNGE("DB LUNGE", Day.LEGS, Gear.DUMBBELL, Move.LUNGING),
    SMITH_LUNGE("SMITH LUNGE", Day.LEGS, Gear.SMITH, Move.LUNGING),
    LUNGE("LUNGE", Day.LEGS, Gear.BODY, Move.LUNGING),
    DB_RDL("DB ROMANIAN DEADLIFT", Day.LEGS, Gear.DUMBBELL, Move.HINGE),
    SMITH_RDL("SMITH ROMANIAN DEADLIFT", Day.LEGS, Gear.SMITH, Move.HINGE),
    PULL_THROUGH("CABLE PULL-THROUGH", Day.LEGS, Gear.CABLE, Move.HINGE),
    BRIDGE("GLUTE BRIDGE", Day.LEGS, Gear.BODY, Move.BRIDGING),
    SITUP("SIT-UP", Day.CORE, Gear.BODY, Move.CRUNCH),
    JACKS("JUMPING JACK", Day.CORE, Gear.BODY, Move.JACKING);

    val joints get() = move.joints
    val low get() = move.low
    val high get() = move.high
    val countHigh get() = move.countHigh
    val hint get() = when (move) {
        Move.OVERHEAD, Move.SIDE_RAISE, Move.JACKING -> "FACE CAMERA"
        else -> "SIDE VIEW"
    }
}

enum class Stage { READY, UP, DOWN }

data class RepState(
    val stage: Stage = Stage.READY,
    val angle: Int? = null,
    val reps: Int = 0,
    val repCompleted: Boolean = false,
    val progress: Float = 0f
)

class RepCounterEngine {
    private var exercise = Exercise.CURL
    private var stage = Stage.READY
    private var reps = 0
    private var smoothed: Double? = null
    private var useLeft = true
    private var lostFrames = 0

    fun select(next: Exercise): RepState {
        exercise = next
        return reset()
    }

    fun reset(): RepState {
        stage = Stage.READY
        reps = 0
        smoothed = null
        lostFrames = 0
        return RepState()
    }

    fun process(pose: Pose): RepState {
        val left = joints(pose, true)
        val right = joints(pose, false)
        val leftScore = score(left)
        val rightScore = score(right)

        // Stay on one side unless it drops out, to avoid jumping between limbs.
        val currentScore = if (useLeft) leftScore else rightScore
        if (currentScore < MIN_LIKELIHOOD) {
            val nextLeft = leftScore >= rightScore
            if (nextLeft != useLeft) smoothed = null
            useLeft = nextLeft
        }

        val points = if (useLeft) left else right
        if (points == null || score(points) < MIN_LIKELIHOOD) {
            smoothed = null
            if (++lostFrames > 15) stage = Stage.READY
            return RepState(stage, null, reps)
        }
        lostFrames = 0

        val (a, b, c) = points
        val raw = jointAngle(a, b, c)
        val angle = smoothed?.let { it + (raw - it) * 0.5 } ?: raw
        smoothed = angle

        // Screen y grows downward.
        var formOk = true
        if (exercise == Exercise.PUSHUP) {
            val hip = pose.getPoseLandmark(if (useLeft) PoseLandmark.LEFT_HIP else PoseLandmark.RIGHT_HIP)
            formOk = hip != null &&
                abs(hip.position.x - a.position.x) > abs(hip.position.y - a.position.y)
        }
        val atLow = angle < exercise.low
        val atHigh = angle > exercise.high
        var atStart = if (exercise.countHigh) atLow else atHigh
        var atFinish = if (exercise.countHigh) atHigh else atLow
        if (exercise.move == Move.OVERHEAD) {
            atStart = atStart && c.position.y < b.position.y
            atFinish = atFinish && c.position.y < a.position.y
        }

        var completed = false
        if (formOk && atStart) {
            stage = Stage.DOWN
        } else if (formOk && atFinish && stage == Stage.DOWN) {
            stage = Stage.UP
            completed = true
        }
        if (completed) reps++

        val range = (exercise.high - exercise.low).toDouble()
        val moved = if (exercise.countHigh) angle - exercise.low else exercise.high - angle
        val progress = (moved / range).coerceIn(0.0, 1.0).toFloat()
        return RepState(stage, angle.toInt(), reps, completed, progress)
    }

    private fun joints(pose: Pose, left: Boolean): Triple<PoseLandmark, PoseLandmark, PoseLandmark>? {
        // ML Kit numbers each right-side landmark one above its left twin.
        val (a, b, c) = exercise.joints.map {
            pose.getPoseLandmark(if (left) it else it + 1) ?: return null
        }
        return Triple(a, b, c)
    }

    private fun score(points: Triple<PoseLandmark, PoseLandmark, PoseLandmark>?): Float =
        points?.let {
            minOf(it.first.inFrameLikelihood, it.second.inFrameLikelihood, it.third.inFrameLikelihood)
        } ?: 0f

    private fun jointAngle(a: PoseLandmark, b: PoseLandmark, c: PoseLandmark): Double {
        val radians = atan2(c.position.y - b.position.y, c.position.x - b.position.x) -
            atan2(a.position.y - b.position.y, a.position.x - b.position.x)
        val degrees = abs(Math.toDegrees(radians.toDouble()))
        return if (degrees > 180) 360 - degrees else degrees
    }

    companion object {
        const val MIN_LIKELIHOOD = 0.6f
    }
}
