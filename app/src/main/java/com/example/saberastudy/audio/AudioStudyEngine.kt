package com.example.saberastudy.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * スマホ本体スピーカー / 接続中のイヤホン（STREAM_MUSIC）へ
 * 問題・答えの読み上げ（日英自動切替）および心地よい合成効果音を再生するエンジン。
 */
class AudioStudyEngine(context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val soundExecutor = Executors.newSingleThreadExecutor()
    private val pendingCallbacks = ConcurrentHashMap<String, () -> Unit>()

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var englishAvailable = false

    // プリ生成した高品質効果音 PCM（外部アセット不要・低遅延）
    private val sparkleCorrectPcm: ShortArray = synthesizeSparkleCorrect()
    private val softWeakPcm: ShortArray = synthesizeSoftWeak()

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.let { engine ->
                    engine.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    val usRes = engine.isLanguageAvailable(Locale.US)
                    englishAvailable =
                        usRes == TextToSpeech.LANG_AVAILABLE ||
                            usRes == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
                            usRes == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
                    engine.language = Locale.JAPANESE
                    engine.setSpeechRate(1.05f)
                    engine.setOnUtteranceProgressListener(
                        object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) = Unit

                            override fun onDone(utteranceId: String?) {
                                fireCallback(utteranceId)
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                fireCallback(utteranceId)
                            }

                            override fun onError(utteranceId: String?, errorCode: Int) {
                                fireCallback(utteranceId)
                            }
                        },
                    )
                    ttsReady = true
                    Log.d(TAG, "TTS initialized (englishAvailable=$englishAvailable)")
                }
            } else {
                Log.w(TAG, "TTS init failed: status=$status")
            }
        }
    }

    fun speakQuestion(text: String, preferEnglish: Boolean = false, onDone: (() -> Unit)? = null) {
        val cleaned = sanitizeForSpeech(text)
        val useEnglish = preferEnglish || looksLikeEnglishWord(cleaned)
        val locale = if (useEnglish && englishAvailable) Locale.US else Locale.JAPANESE
        speakInternal(cleaned, locale, onDone)
    }

    fun speakAnswer(text: String, onDone: (() -> Unit)? = null) {
        val cleaned = sanitizeForSpeech(text)
        speakInternal(cleaned, Locale.JAPANESE, onDone)
    }

    /**
     * うなずき・正解時の「キラン✨」とした澄んだ上昇チャイム。
     * 最後まで鳴り終わってから onDone をメインスレッドで呼ぶ。
     */
    fun playCorrectTone(onDone: (() -> Unit)? = null) {
        playPcmAndNotify(sparkleCorrectPcm, onDone)
    }

    /**
     * 首振り・苦手時の、きつすぎないソフトな下降トーン。
     * 最後まで鳴り終わってから onDone をメインスレッドで呼ぶ。
     */
    fun playWeakTone(onDone: (() -> Unit)? = null) {
        playPcmAndNotify(softWeakPcm, onDone)
    }

    fun stopSpeaking() {
        pendingCallbacks.clear()
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        pendingCallbacks.clear()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        ttsReady = false
        runCatching { soundExecutor.shutdownNow() }
    }

    private fun playPcmAndNotify(pcm: ShortArray, onDone: (() -> Unit)?) {
        soundExecutor.execute {
            val durationMs = (pcm.size * 1000L) / SAMPLE_RATE
            var track: AudioTrack? = null
            try {
                val byteLen = pcm.size * 2
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(byteLen)

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(pcm, 0, pcm.size)
                track.play()
                // 音の余韻まで綺麗に鳴り切るのを待ってから次へ進む
                Thread.sleep(durationMs + 40L)
            } catch (e: Throwable) {
                Log.w(TAG, "playPcm failed", e)
            } finally {
                runCatching {
                    track?.stop()
                    track?.release()
                }
                if (onDone != null) {
                    mainHandler.post(onDone)
                }
            }
        }
    }

    private fun speakInternal(text: String, locale: Locale, onDone: (() -> Unit)?) {
        val engine = tts
        if (!ttsReady || engine == null || text.isBlank()) {
            onDone?.let { cb -> mainHandler.post(cb) }
            return
        }

        pendingCallbacks.clear()
        val utteranceId = UUID.randomUUID().toString()
        if (onDone != null) {
            pendingCallbacks[utteranceId] = onDone
            val fallbackMs = (text.length * 220L + 1500L).coerceIn(2000L, 7000L)
            mainHandler.postDelayed({ fireCallback(utteranceId) }, fallbackMs)
        }

        runCatching {
            engine.language = locale
            val params = Bundle().apply {
                putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
            }
            val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                fireCallback(utteranceId)
            }
        }.onFailure { e ->
            Log.w(TAG, "speak failed", e)
            fireCallback(utteranceId)
        }
    }

    private fun fireCallback(utteranceId: String?) {
        if (utteranceId == null) return
        val callback = pendingCallbacks.remove(utteranceId) ?: return
        mainHandler.post(callback)
    }

    companion object {
        private const val TAG = "AudioStudyEngine"
        private const val SAMPLE_RATE = 44_100

        /**
         * 「キラン✨」な明るい 2 音上昇ベル（A5 880Hz → E6 1318.5Hz + 澄んだ倍音、約 380ms）
         */
        private fun synthesizeSparkleCorrect(): ShortArray {
            val totalMs = 380
            val totalSamples = (SAMPLE_RATE * totalMs) / 1000
            val out = ShortArray(totalSamples)
            val note2StartSec = 0.085

            for (i in 0 until totalSamples) {
                val t = i.toDouble() / SAMPLE_RATE
                // 1 音目: A5 (880Hz) + 倍音 (1760Hz)
                val attack1 = (t / 0.008).coerceIn(0.0, 1.0)
                val env1 = attack1 * exp(-t * 14.0)
                val s1 = (0.72 * sin(2.0 * PI * 880.0 * t) + 0.28 * sin(2.0 * PI * 1760.0 * t)) * env1

                // 2 音目: E6 (1318.5Hz) + キラキラ倍音 (2637Hz)
                val s2 = if (t >= note2StartSec) {
                    val dt = t - note2StartSec
                    val attack2 = (dt / 0.006).coerceIn(0.0, 1.0)
                    val env2 = attack2 * exp(-dt * 9.5)
                    (0.75 * sin(2.0 * PI * 1318.5 * dt) + 0.25 * sin(2.0 * PI * 2637.0 * dt)) * env2
                } else {
                    0.0
                }

                val mixed = ((s1 * 0.45 + s2 * 0.65) * 0.72).coerceIn(-1.0, 1.0)
                out[i] = (mixed * Short.MAX_VALUE).toInt().toShort()
            }
            return out
        }

        /**
         * ブーほどきつくない、優しい 2 音下降トーン（F4 349Hz → C4 261.6Hz、丸いサイン波、約 330ms）
         */
        private fun synthesizeSoftWeak(): ShortArray {
            val totalMs = 330
            val totalSamples = (SAMPLE_RATE * totalMs) / 1000
            val out = ShortArray(totalSamples)
            val note2StartSec = 0.115

            for (i in 0 until totalSamples) {
                val t = i.toDouble() / SAMPLE_RATE
                val s1 = if (t < 0.13) {
                    val attack = (t / 0.010).coerceIn(0.0, 1.0)
                    val env = attack * exp(-t * 16.0)
                    sin(2.0 * PI * 349.23 * t) * env
                } else {
                    0.0
                }

                val s2 = if (t >= note2StartSec) {
                    val dt = t - note2StartSec
                    val attack = (dt / 0.012).coerceIn(0.0, 1.0)
                    val env = attack * exp(-dt * 12.0)
                    (0.85 * sin(2.0 * PI * 261.63 * dt) + 0.15 * sin(2.0 * PI * 523.25 * dt)) * env
                } else {
                    0.0
                }

                val mixed = ((s1 * 0.50 + s2 * 0.65) * 0.65).coerceIn(-1.0, 1.0)
                out[i] = (mixed * Short.MAX_VALUE).toInt().toShort()
            }
            return out
        }

        private fun looksLikeEnglishWord(text: String): Boolean {
            if (text.isBlank()) return false
            val asciiLetters = text.count { it in 'a'..'z' || it in 'A'..'Z' }
            return asciiLetters >= 3 && asciiLetters >= text.length * 0.7
        }

        private fun sanitizeForSpeech(raw: String): String =
            raw.replace("→", " ")
                .replace("（", " ")
                .replace("）", " ")
                .replace("(", " ")
                .replace(")", " ")
                .replace("×", "かける")
                .replace("/", " ")
                .trim()
    }
}
