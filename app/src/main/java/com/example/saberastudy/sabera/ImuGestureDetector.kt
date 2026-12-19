package com.example.saberastudy.sabera

import android.util.Log
import com.example.saberastudy.model.ImuSensitivity
import kotlin.math.abs

enum class HeadGesture {
    NOD,   // うなずき（覚えた）
    SHAKE, // 首振り（苦手）
}

data class HeadGestureDetection(
    val gesture: HeadGesture,
    val pitchDeltaDeg: Float,
    val yawDeltaDeg: Float,
)

/**
 * 6DoF IMU の pitchDegrees / yawDegrees からうなずき・首振りを判定する。
 *
 * - 経過時間・ウィンドウ判定は受信時刻ではなく SDK の timestampMs を使用
 * - yawDegrees の ±180° 折り返し（ラップアラウンド）を正規化差分で吸収
 * - 首振り（横）に縦ブレが混ざってうなずき誤認しないよう、首振り優先＋比率ガードを設ける
 */
class ImuGestureDetector(
    private val windowMs: Long = 850L,
    private val cooldownMs: Long = 1200L,
    private val enableGraceMs: Long = 250L,
    private val nodDominanceRatio: Float = 1.5f,
    private val shakeDominanceRatio: Float = 1.15f,
) {
    private data class Sample(
        val timestampMs: Long,
        val pitchDeg: Float,
        val yawDeg: Float,
    )

    private val buffer = ArrayDeque<Sample>()
    private var lastTriggerTimestampMs: Long = Long.MIN_VALUE
    private var enabledStartTimestampMs: Long = Long.MIN_VALUE

    @Volatile
    var sensitivity: ImuSensitivity = ImuSensitivity.NORMAL

    fun reset() {
        buffer.clear()
        enabledStartTimestampMs = Long.MIN_VALUE
    }

    fun onSample(
        timestampMs: Long,
        pitchDeg: Float,
        yawDeg: Float,
        detectionEnabled: Boolean,
    ): HeadGestureDetection? {
        if (!detectionEnabled) {
            buffer.clear()
            enabledStartTimestampMs = Long.MIN_VALUE
            return null
        }

        if (enabledStartTimestampMs == Long.MIN_VALUE) {
            enabledStartTimestampMs = timestampMs
        }

        val lastSample = buffer.lastOrNull()
        if (lastSample != null && timestampMs < lastSample.timestampMs) {
            buffer.clear()
            lastTriggerTimestampMs = Long.MIN_VALUE
            enabledStartTimestampMs = timestampMs
        }

        buffer.addLast(Sample(timestampMs, pitchDeg, yawDeg))

        val cutoff = timestampMs - windowMs
        while (buffer.isNotEmpty() && buffer.first().timestampMs < cutoff) {
            buffer.removeFirst()
        }

        // 答え表示直後の持ち越しブレを防ぐ短いウォームアップ
        if (timestampMs - enabledStartTimestampMs < enableGraceMs) return null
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

        // 首振り（横）を先に評価し、横振り中の縦ブレでうなずきが誤発火するのを防ぐ
        val detected = when {
            yawDelta >= currentSensitivity.shakeYawThresholdDeg &&
                yawDelta >= pitchDelta * shakeDominanceRatio -> HeadGesture.SHAKE

            pitchDelta >= currentSensitivity.nodPitchThresholdDeg &&
                pitchDelta >= yawDelta * nodDominanceRatio -> HeadGesture.NOD

            else -> null
        }

        if (detected != null) {
            Log.d(
                TAG,
                "Detected $detected (pitchDelta=${"%.1f".format(pitchDelta)}°, yawDelta=${"%.1f".format(yawDelta)}°, sens=$currentSensitivity)",
            )
            lastTriggerTimestampMs = timestampMs
            buffer.clear()
            return HeadGestureDetection(
                gesture = detected,
                pitchDeltaDeg = pitchDelta,
                yawDeltaDeg = yawDelta,
            )
        }
        return null
    }

    companion object {
        private const val TAG = "ImuGesture"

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
