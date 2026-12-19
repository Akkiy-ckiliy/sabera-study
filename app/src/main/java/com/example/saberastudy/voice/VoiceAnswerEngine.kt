package com.example.saberastudy.voice

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.example.saberastudy.model.FlashCard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import java.io.OutputStream
import java.text.Normalizer
import java.util.Locale
import kotlin.math.sqrt

data class VoiceMatchResult(
    val recognizedText: String,
    val isCorrect: Boolean,
    val errorMessage: String? = null,
)

/**
 * Android 標準 SpeechRecognizer を使った音声回答エンジン（APIキー不要・低遅延）。
 * 複数認識候補＋表記ゆれ正規化により、日本語/英語の回答を高精度に判定する。
 */
class VoiceAnswerEngine(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var recognizer: SpeechRecognizer? = null
    private var isListeningInternal = false
    private var audioPipeJob: Job? = null
    private var audioReadFd: ParcelFileDescriptor? = null
    private var audioWriteStream: OutputStream? = null
    private var audioPipeClosedCallback: (() -> Unit)? = null
    private var activeCancelFlag: (() -> Unit)? = null
    private var autoFinalizeRunnable: Runnable? = null
    private var silenceTimeoutRunnable: Runnable? = null

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(appContext)

    fun startListening(
        languageTag: String = "ja-JP",
        externalPcmFlow: SharedFlow<ByteArray>? = null,
        onExternalMicActive: (Boolean) -> Unit = {},
        onAudioPipeClosed: () -> Unit = {},
        onReady: () -> Unit,
        onRmsChanged: (Float) -> Unit = {},
        onPartial: (String) -> Unit,
        onFinished: (candidates: List<String>, errorMessage: String?) -> Unit,
    ) {
        runOnMain {
            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                onAudioPipeClosed()
                onFinished(emptyList(), "この端末で音声認識が利用できません")
                return@runOnMain
            }

            destroyInternal()

            val sr = SpeechRecognizer.createSpeechRecognizer(appContext)
            recognizer = sr
            var callbackDelivered = false
            var readyDelivered = false
            var lastPartialText = ""
            var eofSent = false
            val useExternalPipe = externalPcmFlow != null && supportsExternalAudioSource()

            activeCancelFlag = {
                callbackDelivered = true
                cancelTimers()
            }

            fun notifyReadyOnce() {
                if (readyDelivered || callbackDelivered) return
                readyDelivered = true
                isListeningInternal = true
                onReady()
            }

            fun deliverOnce(candidates: List<String>, errorMessage: String?) {
                if (callbackDelivered) return
                callbackDelivered = true
                isListeningInternal = false
                cancelTimers()
                closePipeInternal()
                onFinished(candidates, errorMessage)
            }

            // EXTRA_AUDIO_SOURCE パイプは EOF を送るまで onResults が確定しないため、
            // 発話が途切れたら書き込み側を閉じて即座に最終結果を確定させる
            fun finishExternalInputAndFinalize() {
                if (callbackDelivered || eofSent) return
                eofSent = true
                cancelTimers()
                Log.d(TAG, "Closing glass mic pipe to finalize (lastPartial='$lastPartialText')")
                audioPipeJob?.cancel()
                audioPipeJob = null
                runCatching { audioWriteStream?.close() }
                audioWriteStream = null
                runCatching { sr.stopListening() }

                // 万一 stopListening 後 1.2 秒以内に onResults が返らなければ lastPartial で確定
                val fallbackFinal = Runnable {
                    if (!callbackDelivered) {
                        if (lastPartialText.isNotBlank()) {
                            deliverOnce(listOf(lastPartialText), null)
                        } else {
                            deliverOnce(emptyList(), "聞き取れませんでした")
                        }
                    }
                }
                autoFinalizeRunnable = fallbackFinal
                mainHandler.postDelayed(fallbackFinal, 1200L)
            }

            fun scheduleAutoFinalizeAfterSpeech() {
                if (!useExternalPipe || callbackDelivered || eofSent) return
                autoFinalizeRunnable?.let { mainHandler.removeCallbacks(it) }
                silenceTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                val r = Runnable { finishExternalInputAndFinalize() }
                autoFinalizeRunnable = r
                mainHandler.postDelayed(r, 1100L)
            }

            fun scheduleInitialSilenceTimeout() {
                if (!useExternalPipe || callbackDelivered || eofSent) return
                silenceTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                val r = Runnable { finishExternalInputAndFinalize() }
                silenceTimeoutRunnable = r
                mainHandler.postDelayed(r, 7000L)
            }

            fun fallbackToPhoneMic(reason: String) {
                if (callbackDelivered) return
                Log.w(TAG, "Glass mic EXTRA_AUDIO_SOURCE failed ($reason) -> falling back to phone mic")
                callbackDelivered = true
                cancelTimers()
                closePipeInternal()
                onExternalMicActive(false)
                startListening(
                    languageTag = languageTag,
                    externalPcmFlow = null,
                    onExternalMicActive = onExternalMicActive,
                    onAudioPipeClosed = {},
                    onReady = onReady,
                    onRmsChanged = onRmsChanged,
                    onPartial = onPartial,
                    onFinished = onFinished,
                )
            }

            sr.setRecognitionListener(
                object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        notifyReadyOnce()
                    }

                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) {
                        if (!useExternalPipe) {
                            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                            onRmsChanged(normalized)
                        }
                    }
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() {
                        isListeningInternal = false
                    }

                    override fun onError(error: Int) {
                        if (callbackDelivered) return
                        Log.d(TAG, "SpeechRecognizer onError: $error (externalPipe=$useExternalPipe, lastPartial='$lastPartialText')")
                        if (useExternalPipe && lastPartialText.isNotBlank()) {
                            deliverOnce(listOf(lastPartialText), null)
                            return
                        }
                        if (useExternalPipe &&
                            !eofSent &&
                            error != SpeechRecognizer.ERROR_NO_MATCH &&
                            error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT &&
                            error != SpeechRecognizer.ERROR_NETWORK &&
                            error != SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                        ) {
                            fallbackToPhoneMic("error=$error")
                            return
                        }
                        val message = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH -> "聞き取れませんでした"
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "発話が検出されませんでした"
                            SpeechRecognizer.ERROR_AUDIO -> "マイク入力エラー"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "マイク権限が必要です"
                            SpeechRecognizer.ERROR_NETWORK,
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "音声認識ネットワークエラー"
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "音声認識がビジー状態です"
                            else -> "音声認識エラー ($error)"
                        }
                        deliverOnce(emptyList(), message)
                    }

                    override fun onResults(results: Bundle?) {
                        val matches = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.filter { it.isNotBlank() }
                            .orEmpty()
                        Log.d(TAG, "SpeechRecognizer onResults (externalPipe=$useExternalPipe): $matches")
                        val effective = if (matches.isNotEmpty()) {
                            matches
                        } else if (lastPartialText.isNotBlank()) {
                            listOf(lastPartialText)
                        } else {
                            emptyList()
                        }
                        deliverOnce(effective, if (effective.isEmpty()) "聞き取れませんでした" else null)
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        if (callbackDelivered) return
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            .orEmpty()
                        if (partial.isNotBlank()) {
                            lastPartialText = partial
                            onPartial(partial)
                            scheduleAutoFinalizeAfterSpeech()
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                },
            )

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            }

            if (useExternalPipe && externalPcmFlow != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val pipeSetup = runCatching {
                    val pipe = ParcelFileDescriptor.createPipe()
                    val readFd = pipe[0]
                    val writeStream = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
                    audioReadFd = readFd
                    audioWriteStream = writeStream
                    audioPipeClosedCallback = onAudioPipeClosed

                    intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readFd)
                    intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)

                    var firstChunkSeen = false
                    audioPipeJob = ioScope.launch {
                        try {
                            externalPcmFlow.collect { pcm ->
                                if (pcm.isEmpty()) return@collect
                                writeStream.write(pcm)
                                writeStream.flush()
                                val rms = computePcm16Rms(pcm)
                                if (!firstChunkSeen) {
                                    firstChunkSeen = true
                                    mainHandler.post { notifyReadyOnce() }
                                }
                                mainHandler.post { onRmsChanged(rms) }
                            }
                        } catch (e: Throwable) {
                            Log.d(TAG, "Glass mic pipe writer ended: ${e.message}")
                        }
                    }
                }
                if (pipeSetup.isFailure) {
                    fallbackToPhoneMic("pipeSetup=${pipeSetup.exceptionOrNull()?.message}")
                    return@runOnMain
                }
                onExternalMicActive(true)
                scheduleInitialSilenceTimeout()
            } else {
                onExternalMicActive(false)
            }

            runCatching {
                sr.startListening(intent)
            }.onFailure { e ->
                Log.w(TAG, "startListening failed", e)
                if (useExternalPipe) {
                    fallbackToPhoneMic("startListening=${e.message}")
                } else {
                    deliverOnce(emptyList(), "音声認識の開始に失敗: ${e.message}")
                }
            }
        }
    }

    fun stopListening() {
        runOnMain {
            isListeningInternal = false
            activeCancelFlag?.invoke()
            activeCancelFlag = null
            cancelTimers()
            closePipeInternal()
            runCatching { recognizer?.cancel() }
        }
    }

    fun destroy() {
        runOnMain {
            destroyInternal()
            ioScope.cancel()
        }
    }

    private fun cancelTimers() {
        autoFinalizeRunnable?.let { mainHandler.removeCallbacks(it) }
        autoFinalizeRunnable = null
        silenceTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        silenceTimeoutRunnable = null
    }

    private fun closePipeInternal() {
        audioPipeJob?.cancel()
        audioPipeJob = null
        runCatching { audioWriteStream?.close() }
        audioWriteStream = null
        runCatching { audioReadFd?.close() }
        audioReadFd = null
        val cb = audioPipeClosedCallback
        audioPipeClosedCallback = null
        cb?.invoke()
    }

    private fun destroyInternal() {
        isListeningInternal = false
        activeCancelFlag?.invoke()
        activeCancelFlag = null
        cancelTimers()
        closePipeInternal()
        runCatching {
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
    }

    private fun computePcm16Rms(pcm: ByteArray): Float {
        val sampleCount = pcm.size / 2
        if (sampleCount <= 0) return 0f
        var sumSq = 0.0
        var i = 0
        while (i + 1 < pcm.size) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val norm = sample / 32_768.0
            sumSq += norm * norm
            i += 2
        }
        return (sqrt(sumSq / sampleCount).toFloat() * 3.5f).coerceIn(0f, 1f)
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    companion object {
        private const val TAG = "VoiceAnswerEngine"

        private val SINGLE_DIGIT_ALIASES: Map<String, List<String>> = mapOf(
            "0" to listOf("ぜろ", "れい", "zero", "零"),
            "1" to listOf("いち", "一", "one", "わん", "位置", "市"),
            "2" to listOf("に", "二", "two", "つー", "にい", "荷", "似", "煮", "仁", "２"),
            "3" to listOf("さん", "三", "three", "産", "参"),
            "4" to listOf("よん", "し", "四", "four", "死", "市", "詩"),
            "5" to listOf("ご", "五", "five", "ごお", "語", "後", "碁"),
            "6" to listOf("ろく", "六", "six", "録"),
            "7" to listOf("なな", "しち", "七", "seven"),
            "8" to listOf("はち", "八", "eight", "蜂", "鉢"),
            "9" to listOf("きゅう", "く", "九", "nine", "急", "球", "区", "苦"),
        )

        fun supportsExternalAudioSource(): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

        /**
         * 認識候補リストとカードの許容回答を正規化して照合する。
         */
        fun evaluate(card: FlashCard, candidates: List<String>, errorMessage: String?): VoiceMatchResult {
            val primaryText = candidates.firstOrNull().orEmpty()
            if (candidates.isEmpty()) {
                return VoiceMatchResult(
                    recognizedText = "",
                    isCorrect = false,
                    errorMessage = errorMessage ?: "聞き取れませんでした",
                )
            }

            // 許容回答リストに加え、答えの「(...)」「（...）」「、」「/」分割パーツも自動で候補に含める
            val splitFromAnswer = card.answer
                .split(Regex("[()（）、,/／・]"))
                .map { it.trim() }
                .filter { it.length >= 2 }

            val baseTargets = (card.acceptableAnswers + card.answer + splitFromAnswer)
                .map { normalize(it) }
                .filter { it.isNotEmpty() }

            // 1文字の数字答え（2 等）にも読み（に/二/two）を自動展開
            val expandedTargets = buildList {
                addAll(baseTargets)
                baseTargets.forEach { t ->
                    SINGLE_DIGIT_ALIASES[t]?.let { addAll(it) }
                }
            }.distinct()

            for (candidate in candidates) {
                val normCand = normalize(candidate)
                if (normCand.isEmpty()) continue
                val looseCand = foldJapaneseLongVowels(normCand)
                // 「2です」「答えは2」等の短い発話にも対応
                val strippedCand = normCand
                    .removePrefix("こたえは")
                    .removePrefix("答えは")
                    .removeSuffix("です")
                    .removeSuffix("だよ")
                    .removeSuffix("つ")
                    .removeSuffix("番")
                    .removeSuffix("ばん")
                val matched = expandedTargets.any { target ->
                    val looseTarget = foldJapaneseLongVowels(target)
                    normCand == target ||
                        strippedCand == target ||
                        (target.length == 1 && normCand.length <= 4 && normCand.contains(target)) ||
                        (target.length >= 2 && normCand.contains(target)) ||
                        (normCand.length >= 2 && target.contains(normCand)) ||
                        (looseTarget.length >= 3 && (looseCand == looseTarget || looseCand.contains(looseTarget)))
                }
                if (matched) {
                    return VoiceMatchResult(
                        recognizedText = candidate,
                        isCorrect = true,
                    )
                }
            }

            return VoiceMatchResult(
                recognizedText = primaryText,
                isCorrect = false,
            )
        }

        fun normalize(raw: String): String {
            val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC)
            val cleaned = nfkc
                .lowercase(Locale.ROOT)
                .replace(Regex("[\\s　、。,.!！?？・/／()（）\\[\\]「」『』\\-ー_→:]"), "")
                .trim()
            return katakanaToHiragana(cleaned)
        }

        private fun katakanaToHiragana(text: String): String {
            val sb = StringBuilder(text.length)
            for (ch in text) {
                if (ch in '\u30A1'..'\u30F6') {
                    sb.append((ch.code - 0x60).toChar())
                } else {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        /**
         * 日本語の長音ゆれ（「とうきょう」⇔「とーきょー」「トウキョー」等）を吸収する。
         * お段・拗音直後の「う」や連続母音を圧縮して比較する。
         */
        private fun foldJapaneseLongVowels(hiragana: String): String {
            val sb = StringBuilder(hiragana.length)
            for (i in hiragana.indices) {
                val ch = hiragana[i]
                val prev = if (i > 0) hiragana[i - 1] else '\u0000'
                val isOColumnFollowedByU = ch == 'う' && prev in "おこそとのほもよろをごぞどぼぽょ"
                if (!isOColumnFollowedByU) {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }
    }
}
