package com.example.saberastudy.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * スマホ本体スピーカー / 接続中のイヤホン（STREAM_MUSIC）へ
 * 問題・答えの読み上げ（日英自動切替）および軽快な効果音を再生するエンジン。
 */
class AudioStudyEngine(context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingCallbacks = ConcurrentHashMap<String, () -> Unit>()
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var englishAvailable = false
    private var toneGenerator: ToneGenerator? = null

    init {
        runCatching {
            toneGenerator = ToneGenerator(AudioManager.STREAM_MUSIC, 65)
        }.onFailure { e ->
            Log.w(TAG, "ToneGenerator init failed", e)
        }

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

    fun playRevealTone() {
        runCatching {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 70)
        }
    }

    fun playCorrectTone() {
        runCatching {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_ACK, 160)
        }
    }

    fun playWeakTone() {
        runCatching {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_NACK, 180)
        }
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
        runCatching { toneGenerator?.release() }
        toneGenerator = null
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
            // 万一 TTS コールバックが返らない端末でも処理が止まらないよう保険タイマーを設置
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
