package com.example.saberastudy.sabera

import com.example.saberastudy.model.ImuSensitivity
import kotlin.math.abs

enum class HeadGesture {
    NOD,   // うなずき（覚えた）
    SHAKE, // 首振り（苦手）
}

/**
 * 6DoF IMU の pitchDegrees / yawDegrees からうなずき・首振りを判定する。
 *
 * - 経過時間・ウィンドウ判定は受信時刻ではなく SDK の timestampMs を使用
 * - yawDegrees の ±180° 折り返し（ラップアラウンド）を正規化差分で吸収
 */
class ImuGestureDetector(
    private val windowMs: Long = 600L,
    private val cooldownMs: Long = 1200L,
    private val axisDominanceRatio: Float = 1.3f,
) {
    private data class Sample(
        val timestampMs: Long,
        val pitchDeg: Float,
        val yawDeg: Float,
    )

    private val buffer = ArrayDeque<Sample>()
    private var lastTriggerTimestampMs: Long = Long.MIN_VALUE

    @Volatile
    var sensitivity: ImuSensitivity = ImuSensitivity.NORMAL

    fun reset() {
        buffer.clear()
    }

    fun onSample(
        timestampMs: Long,
        pitchDeg: Float,
        yawDeg: Float,
        detectionEnabled: Boolean,
    ): HeadGesture? {
        if (!detectionEnabled) {
            buffer.clear()
            return null
        }

        // タイムスタンプが逆転・リセットされた場合はバッファをクリア
        val lastSample = buffer.lastOrNull()
        if (lastSample != null && timestampMs < lastSample.timestampMs) {
            buffer.clear()
            lastTriggerTimestampMs = Long.MIN_VALUE
        }

        buffer.addLast(Sample(timestampMs, pitchDeg, yawDeg))

        val cutoff = timestampMs - windowMs
        while (buffer.isNotEmpty() && buffer.first().timestampMs < cutoff) {
            buffer.removeFirst()
        }

        if (buffer.size < 3) return null

        if (lastTriggerTimestampMs != Long.MIN_VALUE && (timestampMs - lastTriggerTimestampMs) < cooldownMs) {
            return null
        }

        val base = buffer.first()
        var minRelPitch = 0f
        var maxRelPitch = 0f
        var minRelYaw = 0f
        var maxRelYaw = 0f

        for (sample in buffer) {
            val relPitch = sample.pitchDeg - base.pitchDeg
            val relYaw = normalizeDeltaDegrees(sample.yawDeg - base.yawDeg)
            if (relPitch < minRelPitch) minRelPitch = relPitch
            if (relPitch > maxRelPitch) maxRelPitch = relPitch
            if (relYaw < minRelYaw) minRelYaw = relYaw
            if (relYaw > maxRelYaw) maxRelYaw = relYaw
        }

        val pitchDelta = abs(maxRelPitch - minRelPitch)
        val yawDelta = abs(maxRelYaw - minRelYaw)
        val currentSensitivity = sensitivity

        val detected = when {
            pitchDelta >= currentSensitivity.nodPitchThresholdDeg &&
                pitchDelta > yawDelta * axisDominanceRatio -> HeadGesture.NOD

            yawDelta >= currentSensitivity.shakeYawThresholdDeg &&
                yawDelta > pitchDelta * axisDominanceRatio -> HeadGesture.SHAKE

            else -> null
        }

        if (detected != null) {
            lastTriggerTimestampMs = timestampMs
            buffer.clear()
        }
        return detected
    }

    companion object {
        /**
         * 角度差を [-180, 180) に正規化して ±180° 境界のジャンプを防ぐ。
         */
        fun normalizeDeltaDegrees(rawDelta: Float): Float {
            var d = rawDelta % 360f
            if (d >= 180f) d -= 360f
            if (d < -180f) d += 360f
            return d
        }
    }
}
