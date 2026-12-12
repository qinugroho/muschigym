package com.muschimeister.gym

import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseLandmark
import kotlin.math.abs
import kotlin.math.atan2

enum class ExerciseType(val label: String, val downAngle: Double, val upAngle: Double) {
    BICEP_CURL("BICEP CURL", downAngle = 150.0, upAngle = 45.0),
    SQUAT("SQUAT", downAngle = 95.0, upAngle = 160.0),
    OVERHEAD_PRESS("OVERHEAD PRESS", downAngle = 85.0, upAngle = 165.0)
}

class RepCounterEngine {
    var repCount = 0
        private set
    var stage = "READY"
        private set
    var currentAngle = 0.0
        private set

    fun reset() {
        repCount = 0
        stage = "READY"
        currentAngle = 0.0
    }

    fun processPose(pose: Pose, exercise: ExerciseType): Boolean {
        val (first, mid, last) = when (exercise) {
            ExerciseType.BICEP_CURL, ExerciseType.OVERHEAD_PRESS -> Triple(
                pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER),
                pose.getPoseLandmark(PoseLandmark.LEFT_ELBOW),
                pose.getPoseLandmark(PoseLandmark.LEFT_WRIST)
            )
            ExerciseType.SQUAT -> Triple(
                pose.getPoseLandmark(PoseLandmark.LEFT_HIP),
                pose.getPoseLandmark(PoseLandmark.LEFT_KNEE),
                pose.getPoseLandmark(PoseLandmark.LEFT_ANKLE)
            )
        }

        if (first == null || mid == null || last == null) return false
        if (first.inFrameLikelihood < 0.7f || mid.inFrameLikelihood < 0.7f || last.inFrameLikelihood < 0.7f) {
            return false
        }

        currentAngle = calculateAngle(
            first.position.x, first.position.y,
            mid.position.x, mid.position.y,
            last.position.x, last.position.y
        )

        var repCompleted = false

        when (exercise) {
            ExerciseType.BICEP_CURL -> {
                if (currentAngle > exercise.downAngle) {
                    stage = "DOWN"
                }
                if (currentAngle < exercise.upAngle && stage == "DOWN") {
                    stage = "UP"
                    repCount++
                    repCompleted = true
                }
            }
            ExerciseType.SQUAT, ExerciseType.OVERHEAD_PRESS -> {
                if (currentAngle > exercise.upAngle) {
                    stage = "UP"
                }
                if (currentAngle < exercise.downAngle && stage == "UP") {
                    stage = "DOWN"
                    repCount++
                    repCompleted = true
                }
            }
        }
        return repCompleted
    }

    private fun calculateAngle(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float): Double {
        val radians = atan2((cy - by).toDouble(), (cx - bx).toDouble()) -
                      atan2((ay - by).toDouble(), (ax - bx).toDouble())
        var angle = abs(radians * 180.0 / Math.PI)
        if (angle > 180.0) angle = 360.0 - angle
        return angle
    }
}
