package com.example.saberastudy.sabera

import kotlin.math.abs
import kotlin.math.sqrt

data class MotionSafetyState(
    val isWalking: Boolean,
    val deviationMg: Float,
)

/**
 * 6DoF IMU の 3 軸加速度（milli-G）から歩行・走行による連続的な上下揺れを検知する。
 *
 * - 単発のうなずき・首振りで誤反応しないよう、「一定時間内に 2 歩以上の周期的ピーク」で歩行と判定する。
 * - 最後のステップピークから一定時間（約 1.8 秒）揺れが収まれば静止と判定して自動復帰する。
 */
class MotionSafetyDetector(
    private val stepPeakThresholdMg: Float = 200f,
    private val minStepIntervalMs: Long = 280L,
    private val maxStepIntervalMs: Long = 1000L,
    private val stepWindowMs: Long = 1800L,
    private val requiredStepsInWindow: Int = 2,
    private val stopHoldMs: Long = 1800L,
) {
    private val stepTimestamps = ArrayDeque<Long>()
    private var lastSampleTimestampMs: Long = Long.MIN_VALUE
    private var lastPeakTimestampMs: Long = Long.MIN_VALUE
    private var wasAboveThreshold: Boolean = false
    private var walking: Boolean = false

    fun reset() {
        stepTimestamps.clear()
        lastSampleTimestampMs = Long.MIN_VALUE
        lastPeakTimestampMs = Long.MIN_VALUE
        wasAboveThreshold = false
        walking = false
    }

    fun onSample(
        timestampMs: Long,
        accelXMilliG: Int,
        accelYMilliG: Int,
        accelZMilliG: Int,
    ): MotionSafetyState {
        if (lastSampleTimestampMs != Long.MIN_VALUE && timestampMs < lastSampleTimestampMs) {
            reset()
        }
        lastSampleTimestampMs = timestampMs

        val ax = accelXMilliG.toDouble()
        val ay = accelYMilliG.toDouble()
        val az = accelZMilliG.toDouble()
        val magnitudeMg = sqrt(ax * ax + ay * ay + az * az).toFloat()
        val deviationMg = abs(magnitudeMg - 1000f)

        val above = deviationMg >= stepPeakThresholdMg
        // 立ち上がりエッジを 1 歩のピークとして検出
        if (above && !wasAboveThreshold) {
            val sinceLast = if (lastPeakTimestampMs == Long.MIN_VALUE) {
                Long.MAX_VALUE
            } else {
                timestampMs - lastPeakTimestampMs
            }

            if (sinceLast >= minStepIntervalMs) {
                if (sinceLast <= maxStepIntervalMs) {
                    stepTimestamps.addLast(timestampMs)
                } else {
                    // 間隔が空きすぎた単発ショックは 1 歩目としてリセットカウント
                    stepTimestamps.clear()
                    stepTimestamps.addLast(timestampMs)
                }
                lastPeakTimestampMs = timestampMs
            }
        }
        wasAboveThreshold = above

        val cutoff = timestampMs - stepWindowMs
        while (stepTimestamps.isNotEmpty() && stepTimestamps.first() < cutoff) {
            stepTimestamps.removeFirst()
        }

        walking = if (stepTimestamps.size >= requiredStepsInWindow) {
            true
        } else if (walking && lastPeakTimestampMs != Long.MIN_VALUE && (timestampMs - lastPeakTimestampMs) <= stopHoldMs) {
            true
        } else {
            false
        }

        return MotionSafetyState(
            isWalking = walking,
            deviationMg = deviationMg,
        )
    }
}
