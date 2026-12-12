package com.muschimeister.gym

import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseLandmark
import kotlin.math.abs
import kotlin.math.atan2

enum class Exercise(val label: String) {
    CURL("BICEP CURL"),
    SQUAT("SQUAT"),
    PRESS("OVERHEAD PRESS")
}

enum class Stage { READY, UP, DOWN }

data class RepState(
    val stage: Stage = Stage.READY,
    val angle: Int? = null,
    val reps: Int = 0,
    val repCompleted: Boolean = false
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

        var completed = false
        when (exercise) {
            Exercise.CURL -> {
                if (angle > 155) {
                    stage = Stage.DOWN
                } else if (angle < 55 && stage == Stage.DOWN) {
                    stage = Stage.UP
                    completed = true
                }
            }
            Exercise.SQUAT -> {
                if (angle > 160) {
                    completed = stage == Stage.DOWN
                    stage = Stage.UP
                } else if (angle < 100 && stage == Stage.UP) {
                    stage = Stage.DOWN
                }
            }
            Exercise.PRESS -> {
                // a = shoulder, b = elbow, c = wrist. Screen y grows downward.
                if (angle < 100 && c.position.y < b.position.y) {
                    stage = Stage.DOWN
                } else if (angle > 155 && c.position.y < a.position.y && stage == Stage.DOWN) {
                    stage = Stage.UP
                    completed = true
                }
            }
        }
        if (completed) reps++
        return RepState(stage, angle.toInt(), reps, completed)
    }

    private fun joints(pose: Pose, left: Boolean): Triple<PoseLandmark, PoseLandmark, PoseLandmark>? {
        val types = if (exercise == Exercise.SQUAT) {
            if (left) Triple(PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE)
            else Triple(PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE, PoseLandmark.RIGHT_ANKLE)
        } else {
            if (left) Triple(PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_WRIST)
            else Triple(PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_WRIST)
        }
        val a = pose.getPoseLandmark(types.first) ?: return null
        val b = pose.getPoseLandmark(types.second) ?: return null
        val c = pose.getPoseLandmark(types.third) ?: return null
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
