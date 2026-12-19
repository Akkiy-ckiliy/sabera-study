package com.example.saberastudy.ui

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.jigglass.glass.CommandManager
import app.jigglass.glass.GestureType
import com.example.saberastudy.audio.AudioStudyEngine
import com.example.saberastudy.model.DeckRepository
import com.example.saberastudy.model.FlashCard
import com.example.saberastudy.model.ImuSensitivity
import com.example.saberastudy.model.StudyMode
import com.example.saberastudy.model.StudyPhase
import com.example.saberastudy.model.StudyUiState
import com.example.saberastudy.sabera.GlassScreenshotHelper
import com.example.saberastudy.sabera.HeadGesture
import com.example.saberastudy.sabera.ImuGestureDetector
import com.example.saberastudy.sabera.MotionSafetyDetector
import com.example.saberastudy.sabera.SaberaGateway
import com.example.saberastudy.voice.VoiceAnswerEngine
import com.example.saberastudy.voice.VoiceMatchResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ScreenshotUiState(
    val isCapturing: Boolean = false,
    val preview: ImageBitmap? = null,
    val savedLocation: String? = null,
    val errorMessage: String? = null,
) {
    val showDialog: Boolean
        get() = preview != null || errorMessage != null
}

/**
 * 学習セッションの状態管理・オートタイマー・音声回答・IMU/タッチ操作・グラス描画同期を一元管理する。
 */
class StudyViewModel(
    private val gateway: SaberaGateway,
    private val voiceEngine: VoiceAnswerEngine,
    private val audioEngine: AudioStudyEngine,
    private val scope: CoroutineScope,
    private val imuDetector: ImuGestureDetector = ImuGestureDetector(),
    private val motionSafetyDetector: MotionSafetyDetector = MotionSafetyDetector(),
) {
    private val presetDecks = DeckRepository.getPresetDecks()

    private val _uiState = MutableStateFlow(
        StudyUiState(
            decks = presetDecks,
            selectedDeckId = presetDecks.firstOrNull()?.id.orEmpty(),
        ),
    )
    val uiState: StateFlow<StudyUiState> = _uiState.asStateFlow()
    val imuEvents = gateway.imuEvents
    val gestureEvents = gateway.gestureEvents
    val micAudioEvents = gateway.micAudioEvents
    val voiceAnswerEngine: VoiceAnswerEngine get() = voiceEngine

    private val _returnToLauncherEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val returnToLauncherEvents: SharedFlow<Unit> = _returnToLauncherEvents.asSharedFlow()

    private val _screenshotState = MutableStateFlow(ScreenshotUiState())
    val screenshotState: StateFlow<ScreenshotUiState> = _screenshotState.asStateFlow()

    private var startedFromLauncher: Boolean = false
    private var manualPausedBeforeSafety: Boolean = false
    private var isAdvancingCard: Boolean = false
    private var timerJob: Job? = null
    private var voiceAdvanceJob: Job? = null
    private var listenAdvanceJob: Job? = null
    private var safetyHideJob: Job? = null
    private var finishedAutoReturnJob: Job? = null
    private var lastImuUiUpdateMs: Long = 0L

    init {
        observeGateway()
    }

    private fun observeGateway() {
        scope.launch {
            var wasConnected = false
            gateway.connection.collect { conn ->
                _uiState.update { state ->
                    val shouldPauseOnDisconnect =
                        wasConnected && !conn.isConnected &&
                            (state.phase == StudyPhase.QUESTION || state.phase == StudyPhase.ANSWER_WAIT_JUDGE)
                    state.copy(
                        isGlassConnected = conn.isConnected,
                        isConnecting = conn.isConnecting,
                        connectedDeviceName = conn.deviceName,
                        connectionMessage = conn.message,
                        isPaused = if (shouldPauseOnDisconnect) true else state.isPaused,
                    )
                }

                if (!wasConnected && conn.isConnected) {
                    resyncGlassDisplay()
                }
                wasConnected = conn.isConnected
            }
        }

        scope.launch {
            gateway.imuEvents.collect { data ->
                val state = _uiState.value
                val motion = motionSafetyDetector.onSample(
                    timestampMs = data.timestampMs,
                    accelXMilliG = data.accelXMilliG,
                    accelYMilliG = data.accelYMilliG,
                    accelZMilliG = data.accelZMilliG,
                )

                if (state.walkSafetyEnabled) {
                    val isActiveStudy =
                        state.phase == StudyPhase.QUESTION || state.phase == StudyPhase.ANSWER_WAIT_JUDGE
                    if (motion.isWalking && isActiveStudy && !state.isSafetyPaused) {
                        enterSafetyPause()
                    } else if (!motion.isWalking && state.isSafetyPaused) {
                        exitSafetyPause()
                    }
                }

                val latestState = _uiState.value
                val detectionEnabled =
                    latestState.phase == StudyPhase.ANSWER_WAIT_JUDGE &&
                        !latestState.isPaused &&
                        !latestState.isSafetyPaused

                val detected = imuDetector.onSample(
                    timestampMs = data.timestampMs,
                    pitchDeg = data.pitchDegrees,
                    yawDeg = data.yawDegrees,
                    detectionEnabled = detectionEnabled,
                )

                if (data.timestampMs - lastImuUiUpdateMs >= 100L || data.timestampMs < lastImuUiUpdateMs) {
                    lastImuUiUpdateMs = data.timestampMs
                    _uiState.update {
                        it.copy(
                            latestPitch = data.pitchDegrees,
                            latestYaw = data.yawDegrees,
                            isWalkingDetected = motion.isWalking,
                            latestAccelDeviationMg = motion.deviationMg,
                        )
                    }
                }

                when (detected?.gesture) {
                    HeadGesture.NOD -> onJudgeKnown(
                        sourceLabel = "首 縦:OK (P=${detected.pitchDeltaDeg.toInt()}° Y=${detected.yawDeltaDeg.toInt()}°)",
                    )
                    HeadGesture.SHAKE -> onJudgeWeak(
                        sourceLabel = "首 横:苦手 (P=${detected.pitchDeltaDeg.toInt()}° Y=${detected.yawDeltaDeg.toInt()}°)",
                    )
                    null -> Unit
                }
            }
        }

        scope.launch {
            gateway.gestureEvents.collect { gesture ->
                handleTouchGesture(gesture)
            }
        }
    }

    private fun handleTouchGesture(gesture: GestureType) {
        val state = _uiState.value
        when (gesture) {
            GestureType.SINGLE_TAP -> when (state.phase) {
                StudyPhase.QUESTION -> if (!state.isPaused) {
                    if (state.mode == StudyMode.VOICE_ANSWER) {
                        skipVoiceToRevealAnswer()
                    } else {
                        revealAnswer(sourceLabel = "タップ → 答え表示")
                    }
                }

                StudyPhase.ANSWER_WAIT_JUDGE -> if (!state.isPaused) onJudgeKnown(sourceLabel = "タップ → 覚えた")
                StudyPhase.VOICE_RESULT -> advanceFromVoiceResultNow()
                StudyPhase.FINISHED -> stopSessionFromGlass()
                else -> Unit
            }

            GestureType.DOUBLE_TAP -> {
                if (state.phase == StudyPhase.ANSWER_WAIT_JUDGE && !state.isPaused) {
                    onJudgeWeak(sourceLabel = "ダブルタップ → 苦手")
                }
            }

            GestureType.HOLD -> {
                if (state.phase != StudyPhase.IDLE) {
                    stopSessionFromGlass()
                }
            }
        }
    }

    fun connectGlass(activityContext: Context) {
        gateway.requestConnect(activityContext)
    }

    fun disconnectGlass() {
        gateway.disconnect()
    }

    fun selectDeck(deckId: String) {
        _uiState.update { it.copy(selectedDeckId = deckId) }
    }

    fun selectMode(mode: StudyMode) {
        if (_uiState.value.mode == mode) return

        timerJob?.cancel()
        voiceAdvanceJob?.cancel()
        listenAdvanceJob?.cancel()
        voiceEngine.stopListening()
        audioEngine.stopSpeaking()
        imuDetector.reset()

        val state = _uiState.value
        _uiState.update {
            it.copy(
                mode = mode,
                isVoiceListening = false,
                isSpeakingQuestion = false,
                partialVoiceText = "",
                voiceStatusMessage = null,
                lastGestureLabel = "モード切替 → ${mode.label}",
            )
        }

        if (state.phase == StudyPhase.QUESTION ||
            state.phase == StudyPhase.ANSWER_WAIT_JUDGE ||
            state.phase == StudyPhase.VOICE_RESULT
        ) {
            val duration = _uiState.value.timerSeconds
            _uiState.update {
                it.copy(
                    phase = StudyPhase.QUESTION,
                    isPaused = false,
                    remainingSeconds = duration,
                    lastVoiceText = "",
                    lastVoiceCorrect = null,
                )
            }
            renderCurrentQuestionAndStartMode()
        }
    }

    fun selectTimerSeconds(seconds: Int) {
        _uiState.update { state ->
            state.copy(
                timerSeconds = seconds,
                remainingSeconds = if (state.phase == StudyPhase.IDLE) seconds else state.remainingSeconds,
            )
        }
    }

    fun selectImuSensitivity(sensitivity: ImuSensitivity) {
        imuDetector.sensitivity = sensitivity
        _uiState.update { it.copy(imuSensitivity = sensitivity) }
    }

    fun setWalkSafetyEnabled(enabled: Boolean) {
        _uiState.update { it.copy(walkSafetyEnabled = enabled) }
        if (!enabled && _uiState.value.isSafetyPaused) {
            exitSafetyPause()
        }
    }

    fun setAudioEnabled(enabled: Boolean) {
        val wasSpeaking = _uiState.value.isSpeakingQuestion
        if (!enabled) {
            audioEngine.stopSpeaking()
        }
        _uiState.update {
            it.copy(
                audioEnabled = enabled,
                isSpeakingQuestion = if (!enabled) false else it.isSpeakingQuestion,
                lastGestureLabel = if (enabled) "音声読み上げ ON" else "音声読み上げ OFF (ミュート)",
            )
        }
        // 問題読み上げ中にミュートされたら即カウントダウンへ移行
        val state = _uiState.value
        if (!enabled && wasSpeaking && state.phase == StudyPhase.QUESTION && !state.isPaused && state.mode == StudyMode.AUTO_TIMER) {
            val card = state.currentCard
            if (card != null) {
                gateway.updateTimer(
                    remainingSeconds = state.remainingSeconds,
                    currentNumber = state.currentIndex + 1,
                    totalCount = state.queue.size,
                    questionText = card.question,
                    isPaused = false,
                )
            }
            startCountdownLoop()
        }
    }

    fun setAutoListenFlowEnabled(enabled: Boolean) {
        listenAdvanceJob?.cancel()
        _uiState.update {
            it.copy(
                autoListenFlowEnabled = enabled,
                audioEnabled = if (enabled) true else it.audioEnabled,
                lastGestureLabel = if (enabled) "聞き流し自動送り ON" else "聞き流し自動送り OFF",
            )
        }
        val state = _uiState.value
        if (enabled && state.phase == StudyPhase.ANSWER_WAIT_JUDGE && !state.isPaused) {
            scheduleListenAutoAdvance()
        }
    }

    private fun enterSafetyPause() {
        val state = _uiState.value
        if (state.isSafetyPaused) return
        manualPausedBeforeSafety = state.isPaused
        timerJob?.cancel()
        voiceAdvanceJob?.cancel()
        listenAdvanceJob?.cancel()
        safetyHideJob?.cancel()
        finishedAutoReturnJob?.cancel()
        voiceEngine.stopListening()
        audioEngine.stopSpeaking()
        imuDetector.reset()

        _uiState.update {
            it.copy(
                isSafetyPaused = true,
                isPaused = true,
                isVoiceListening = false,
                isWalkingDetected = true,
                lastGestureLabel = "歩行検知 → 安全のため一時停止",
            )
        }

        // 1 秒だけ安全停止メッセージを出したあと視界を完全クリア（透過確保）
        gateway.showSafetyPausedNotice()
        safetyHideJob = scope.launch {
            delay(1000L)
            if (_uiState.value.isSafetyPaused) {
                gateway.closeLayout()
            }
        }
    }

    private fun exitSafetyPause() {
        safetyHideJob?.cancel()
        val state = _uiState.value
        if (!state.isSafetyPaused) return
        val resumeActive = !manualPausedBeforeSafety
        manualPausedBeforeSafety = false
        imuDetector.reset()

        _uiState.update {
            it.copy(
                isSafetyPaused = false,
                isPaused = !resumeActive,
                isWalkingDetected = false,
                lastGestureLabel = if (resumeActive) "静止検知 → 自動再開" else "静止検知（一時停止中）",
            )
        }

        if (state.phase == StudyPhase.QUESTION) {
            if (resumeActive) {
                renderCurrentQuestionAndStartMode()
            } else {
                resyncGlassDisplay()
            }
        } else if (state.phase == StudyPhase.ANSWER_WAIT_JUDGE) {
            resyncGlassDisplay()
        }
    }

    fun startSelectedDeck() {
        val deck = _uiState.value.selectedDeck ?: return
        if (deck.cards.isEmpty()) return
        startedFromLauncher = false
        startSession(cards = deck.cards, isReview = false)
    }

    fun startDeckById(deckId: String, fromLauncher: Boolean = false) {
        val deck = _uiState.value.decks.firstOrNull { it.id == deckId } ?: return
        if (deck.cards.isEmpty()) return
        startedFromLauncher = fromLauncher
        _uiState.update { it.copy(selectedDeckId = deckId) }
        startSession(cards = deck.cards, isReview = false)
    }

    fun startWeakReview(fromLauncher: Boolean = false) {
        val weakCards = _uiState.value.weakCards
        if (weakCards.isEmpty()) return
        startedFromLauncher = fromLauncher
        startSession(cards = weakCards, isReview = true)
    }

    private fun startSession(cards: List<FlashCard>, isReview: Boolean) {
        timerJob?.cancel()
        voiceAdvanceJob?.cancel()
        listenAdvanceJob?.cancel()
        safetyHideJob?.cancel()
        finishedAutoReturnJob?.cancel()
        voiceEngine.stopListening()
        audioEngine.stopSpeaking()
        imuDetector.reset()
        manualPausedBeforeSafety = false
        isAdvancingCard = false
        val duration = _uiState.value.timerSeconds

        _uiState.update {
            it.copy(
                phase = StudyPhase.QUESTION,
                isPaused = false,
                isSafetyPaused = false,
                isReviewRound = isReview,
                queue = cards,
                currentIndex = 0,
                remainingSeconds = duration,
                knownCount = 0,
                weakCardIds = emptySet(),
                isVoiceListening = false,
                isSpeakingQuestion = false,
                partialVoiceText = "",
                lastVoiceText = "",
                lastVoiceCorrect = null,
                voiceStatusMessage = null,
                lastGestureLabel = if (isReview) "苦手復習を開始" else "学習を開始",
            )
        }

        renderCurrentQuestionAndStartMode()
    }

    fun revealAnswer(sourceLabel: String = "手動 → 答え表示") {
        val state = _uiState.value
        if (state.phase != StudyPhase.QUESTION) return
        val card = state.currentCard ?: return

        timerJob?.cancel()
        voiceAdvanceJob?.cancel()
        listenAdvanceJob?.cancel()
        voiceEngine.stopListening()
        imuDetector.reset()

        _uiState.update {
            it.copy(
                phase = StudyPhase.ANSWER_WAIT_JUDGE,
                remainingSeconds = 0,
                isVoiceListening = false,
                isSpeakingQuestion = false,
                lastGestureLabel = sourceLabel,
            )
        }
        gateway.showAnswer(
            currentNumber = state.currentIndex + 1,
            totalCount = state.queue.size,
            questionText = card.question,
            answerText = card.answer,
            isPaused = _uiState.value.isPaused,
        )

        val current = _uiState.value
        if (current.audioEnabled) {
            audioEngine.speakAnswer(
                text = card.answer,
                onDone = {
                    if (_uiState.value.autoListenFlowEnabled &&
                        _uiState.value.phase == StudyPhase.ANSWER_WAIT_JUDGE &&
                        !_uiState.value.isPaused
                    ) {
                        scheduleListenAutoAdvance(delayMs = 1200L)
                    }
                },
            )
        } else if (current.autoListenFlowEnabled) {
            scheduleListenAutoAdvance(delayMs = 2400L)
        }
    }

    private fun scheduleListenAutoAdvance(delayMs: Long = 1400L) {
        listenAdvanceJob?.cancel()
        listenAdvanceJob = scope.launch {
            delay(delayMs)
            val cur = _uiState.value
            if (cur.autoListenFlowEnabled && cur.phase == StudyPhase.ANSWER_WAIT_JUDGE && !cur.isPaused) {
                advanceCard(isKnown = true, sourceLabel = "聞き流し → 次へ", playFeedbackTone = false)
            }
        }
    }

    fun retryVoiceListening() {
        val state = _uiState.value
        if (state.mode != StudyMode.VOICE_ANSWER || state.phase != StudyPhase.QUESTION || state.isPaused) return
        startVoiceListeningForCurrentCard()
    }

    fun skipVoiceToRevealAnswer() {
        val state = _uiState.value
        if (state.phase != StudyPhase.QUESTION) return
        voiceEngine.stopListening()
        showVoiceResultPhase(
            VoiceMatchResult(
                recognizedText = "",
                isCorrect = false,
                errorMessage = "スキップして答えを表示",
            ),
        )
    }

    fun onJudgeKnown(sourceLabel: String = "手動 → 覚えた") {
        val state = _uiState.value
        if (state.phase != StudyPhase.ANSWER_WAIT_JUDGE &&
            state.phase != StudyPhase.QUESTION &&
            state.phase != StudyPhase.VOICE_RESULT
        ) return
        if (state.phase == StudyPhase.QUESTION && state.mode != StudyMode.VOICE_ANSWER) return
        advanceCard(isKnown = true, sourceLabel = sourceLabel)
    }

    fun onJudgeWeak(sourceLabel: String = "手動 → 苦手") {
        val state = _uiState.value
        if (state.phase != StudyPhase.ANSWER_WAIT_JUDGE &&
            state.phase != StudyPhase.QUESTION &&
            state.phase != StudyPhase.VOICE_RESULT
        ) return
        if (state.phase == StudyPhase.QUESTION && state.mode != StudyMode.VOICE_ANSWER) return
        advanceCard(isKnown = false, sourceLabel = sourceLabel)
    }

    private fun advanceCard(
        isKnown: Boolean,
        sourceLabel: String,
        playFeedbackTone: Boolean = true,
    ) {
        if (isAdvancingCard) return
        val state = _uiState.value
        val currentCard = state.currentCard ?: return

        timerJob?.cancel()
        voiceAdvanceJob?.cancel()
        listenAdvanceJob?.cancel()
        voiceEngine.stopListening()
        audioEngine.stopSpeaking()
        imuDetector.reset()

        val performTransition = {
            isAdvancingCard = false
            val cur = _uiState.value
            if (cur.phase != StudyPhase.IDLE && cur.phase != StudyPhase.FINISHED) {
                val nextKnownCount = if (isKnown) cur.knownCount + 1 else cur.knownCount
                val nextWeakIds = if (isKnown) cur.weakCardIds else cur.weakCardIds + currentCard.id
                val nextIndex = cur.currentIndex + 1

                if (nextIndex >= cur.queue.size) {
                    _uiState.update {
                        it.copy(
                            phase = StudyPhase.FINISHED,
                            isPaused = false,
                            isVoiceListening = false,
                            isSpeakingQuestion = false,
                            partialVoiceText = "",
                            knownCount = nextKnownCount,
                            weakCardIds = nextWeakIds,
                            lastGestureLabel = sourceLabel,
                        )
                    }
                    gateway.showFinished(
                        knownCount = nextKnownCount,
                        totalCount = cur.queue.size,
                        weakCount = nextWeakIds.size,
                    )
                    // 完了画面を数秒表示したあと自動でホーム（またはランチャー）へ復帰する
                    finishedAutoReturnJob?.cancel()
                    finishedAutoReturnJob = scope.launch {
                        delay(4000L)
                        if (_uiState.value.phase == StudyPhase.FINISHED) {
                            stopSessionFromGlass()
                        }
                    }
                } else {
                    val duration = cur.timerSeconds
                    _uiState.update {
                        it.copy(
                            phase = StudyPhase.QUESTION,
                            isPaused = false,
                            isVoiceListening = false,
                            isSpeakingQuestion = false,
                            partialVoiceText = "",
                            lastVoiceText = "",
                            lastVoiceCorrect = null,
                            voiceStatusMessage = null,
                            currentIndex = nextIndex,
                            remainingSeconds = duration,
                            knownCount = nextKnownCount,
                            weakCardIds = nextWeakIds,
                            lastGestureLabel = sourceLabel,
                        )
                    }
                    renderCurrentQuestionAndStartMode()
                }
            }
        }

        if (playFeedbackTone && state.audioEnabled) {
            isAdvancingCard = true
            _uiState.update { it.copy(lastGestureLabel = sourceLabel) }
            if (isKnown) {
                audioEngine.playCorrectTone(onDone = performTransition)
            } else {
                audioEngine.playWeakTone(onDone = performTransition)
            }
        } else {
            performTransition()
        }
    }

    fun togglePause() {
        val state = _uiState.value
        if (state.phase != StudyPhase.QUESTION && state.phase != StudyPhase.ANSWER_WAIT_JUDGE) return
        val nextPaused = !state.isPaused
        imuDetector.reset()

        _uiState.update {
            it.copy(
                isPaused = nextPaused,
                isVoiceListening = if (nextPaused) false else it.isVoiceListening,
                lastGestureLabel = if (nextPaused) "一時停止" else "再開",
            )
        }

        if (state.phase == StudyPhase.QUESTION) {
            val card = state.currentCard ?: return
            if (state.mode == StudyMode.VOICE_ANSWER) {
                if (nextPaused) {
                    voiceEngine.stopListening()
                    audioEngine.stopSpeaking()
                    gateway.showVoiceQuestion(
                        currentNumber = state.currentIndex + 1,
                        totalCount = state.queue.size,
                        questionText = card.question,
                        isListening = false,
                        isPaused = true,
                    )
                } else {
                    renderCurrentQuestionAndStartMode()
                }
            } else {
                if (nextPaused) {
                    timerJob?.cancel()
                    audioEngine.stopSpeaking()
                    _uiState.update { it.copy(isSpeakingQuestion = false) }
                    gateway.updateTimer(
                        remainingSeconds = state.remainingSeconds,
                        currentNumber = state.currentIndex + 1,
                        totalCount = state.queue.size,
                        questionText = card.question,
                        isPaused = true,
                    )
                } else {
                    gateway.updateTimer(
                        remainingSeconds = state.remainingSeconds,
                        currentNumber = state.currentIndex + 1,
                        totalCount = state.queue.size,
                        questionText = card.question,
                        isPaused = false,
                    )
                    startCountdownLoop()
                }
            }
        } else if (state.phase == StudyPhase.ANSWER_WAIT_JUDGE) {
            val card = state.currentCard ?: return
            if (nextPaused) {
                listenAdvanceJob?.cancel()
                audioEngine.stopSpeaking()
            } else if (_uiState.value.autoListenFlowEnabled) {
                scheduleListenAutoAdvance(delayMs = 1500L)
            }
            gateway.showAnswer(
                currentNumber = state.currentIndex + 1,
                totalCount = state.queue.size,
                questionText = card.question,
                answerText = card.answer,
                isPaused = nextPaused,
            )
        }
    }

    fun stopSession() {
        timerJob?.cancel()
        voiceAdvanceJob?.cancel()
        listenAdvanceJob?.cancel()
        safetyHideJob?.cancel()
        finishedAutoReturnJob?.cancel()
        voiceEngine.stopListening()
        audioEngine.stopSpeaking()
        imuDetector.reset()
        startedFromLauncher = false
        manualPausedBeforeSafety = false
        isAdvancingCard = false
        _uiState.update {
            it.copy(
                phase = StudyPhase.IDLE,
                isPaused = false,
                isSafetyPaused = false,
                isVoiceListening = false,
                isSpeakingQuestion = false,
                partialVoiceText = "",
                voiceStatusMessage = null,
                remainingSeconds = it.timerSeconds,
                lastGestureLabel = "待機中",
            )
        }
        gateway.closeToHome()
    }

    private fun stopSessionFromGlass() {
        val shouldReturnToLauncher = startedFromLauncher
        timerJob?.cancel()
        voiceAdvanceJob?.cancel()
        listenAdvanceJob?.cancel()
        safetyHideJob?.cancel()
        finishedAutoReturnJob?.cancel()
        voiceEngine.stopListening()
        audioEngine.stopSpeaking()
        imuDetector.reset()
        startedFromLauncher = false
        manualPausedBeforeSafety = false
        isAdvancingCard = false
        _uiState.update {
            it.copy(
                phase = StudyPhase.IDLE,
                isPaused = false,
                isSafetyPaused = false,
                isVoiceListening = false,
                isSpeakingQuestion = false,
                partialVoiceText = "",
                voiceStatusMessage = null,
                remainingSeconds = it.timerSeconds,
                lastGestureLabel = if (shouldReturnToLauncher) "長押し → ランチャーへ戻る" else "長押し → 中断",
            )
        }
        if (shouldReturnToLauncher) {
            gateway.closeLayout()
            _returnToLauncherEvents.tryEmit(Unit)
        } else {
            gateway.closeToHome()
        }
    }

    private fun renderCurrentQuestionAndStartMode() {
        val state = _uiState.value
        val card = state.currentCard ?: return
        val preferEnglish = state.selectedDeckId == "english_basic"

        if (state.mode == StudyMode.VOICE_ANSWER) {
            val cardIndexAtStart = state.currentIndex
            if (state.audioEnabled) {
                gateway.showVoiceQuestion(
                    currentNumber = state.currentIndex + 1,
                    totalCount = state.queue.size,
                    questionText = card.question,
                    isListening = false,
                    isPaused = false,
                )
                _uiState.update { it.copy(voiceStatusMessage = "問題読み上げ中...") }
                audioEngine.speakQuestion(
                    text = card.question,
                    preferEnglish = preferEnglish,
                    onDone = {
                        val cur = _uiState.value
                        if (cur.phase == StudyPhase.QUESTION &&
                            cur.currentIndex == cardIndexAtStart &&
                            cur.mode == StudyMode.VOICE_ANSWER &&
                            !cur.isPaused
                        ) {
                            startVoiceListeningForCurrentCard()
                        }
                    },
                )
            } else {
                startVoiceListeningForCurrentCard()
            }
        } else {
            val cardIndexAtStart = state.currentIndex
            if (state.audioEnabled) {
                // 読み上げ ON 時は問題を最後まで読み終えてからカウントダウンを開始する
                _uiState.update { it.copy(isSpeakingQuestion = true) }
                gateway.showQuestion(
                    remainingSeconds = state.remainingSeconds,
                    currentNumber = state.currentIndex + 1,
                    totalCount = state.queue.size,
                    questionText = card.question,
                    isPaused = state.isPaused,
                    isSpeaking = true,
                )
                audioEngine.speakQuestion(
                    text = card.question,
                    preferEnglish = preferEnglish,
                    onDone = {
                        val cur = _uiState.value
                        if (cur.phase == StudyPhase.QUESTION &&
                            cur.currentIndex == cardIndexAtStart &&
                            cur.mode == StudyMode.AUTO_TIMER &&
                            !cur.isPaused
                        ) {
                            _uiState.update { it.copy(isSpeakingQuestion = false) }
                            gateway.updateTimer(
                                remainingSeconds = cur.remainingSeconds,
                                currentNumber = cur.currentIndex + 1,
                                totalCount = cur.queue.size,
                                questionText = card.question,
                                isPaused = false,
                            )
                            startCountdownLoop()
                        }
                    },
                )
            } else {
                _uiState.update { it.copy(isSpeakingQuestion = false) }
                gateway.showQuestion(
                    remainingSeconds = state.remainingSeconds,
                    currentNumber = state.currentIndex + 1,
                    totalCount = state.queue.size,
                    questionText = card.question,
                    isPaused = state.isPaused,
                    isSpeaking = false,
                )
                startCountdownLoop()
            }
        }
    }

    private fun startVoiceListeningForCurrentCard() {
        val state = _uiState.value
        val card = state.currentCard ?: return
        val cardIndexAtStart = state.currentIndex
        val languageTag = state.selectedDeck?.languageTag ?: "ja-JP"

        voiceEngine.stopListening()
        val tryGlassMic = state.isGlassConnected && VoiceAnswerEngine.supportsExternalAudioSource()
        val glassMicReady = if (tryGlassMic) gateway.startGlassMic().isSuccess else false
        var activeSourceLabel = if (glassMicReady) "グラス内蔵マイク" else "スマホマイク"

        _uiState.update {
            it.copy(
                isVoiceListening = false,
                isSpeakingQuestion = false,
                partialVoiceText = "",
                voiceStatusMessage = "${activeSourceLabel}起動中...",
            )
        }
        gateway.showVoiceQuestion(
            currentNumber = state.currentIndex + 1,
            totalCount = state.queue.size,
            questionText = card.question,
            isListening = false,
            isPaused = false,
        )

        voiceEngine.startListening(
            languageTag = languageTag,
            externalPcmFlow = if (glassMicReady) gateway.micAudioEvents else null,
            onExternalMicActive = { isGlass ->
                activeSourceLabel = if (isGlass) "グラス内蔵マイク" else "スマホマイク（自動切替）"
            },
            onAudioPipeClosed = {
                if (glassMicReady) gateway.stopGlassMic()
            },
            onReady = {
                val cur = _uiState.value
                if (cur.phase != StudyPhase.QUESTION || cur.currentIndex != cardIndexAtStart || cur.isPaused) {
                    return@startListening
                }
                _uiState.update {
                    it.copy(
                        isVoiceListening = true,
                        voiceStatusMessage = "声で答えてください（$activeSourceLabel）...",
                    )
                }
                gateway.showVoiceQuestion(
                    currentNumber = cur.currentIndex + 1,
                    totalCount = cur.queue.size,
                    questionText = card.question,
                    isListening = true,
                    isPaused = false,
                )
            },
            onPartial = { partial ->
                val cur = _uiState.value
                if (cur.phase != StudyPhase.QUESTION || cur.currentIndex != cardIndexAtStart || cur.isPaused) {
                    return@startListening
                }
                _uiState.update { it.copy(partialVoiceText = partial) }
                // 途中認識（partial）の段階で既に正解一致していれば即座に正解確定する（グラス内蔵マイク時の超高速応答）
                val instantResult = VoiceAnswerEngine.evaluate(card, listOf(partial), null)
                if (instantResult.isCorrect) {
                    voiceEngine.stopListening()
                    showVoiceResultPhase(instantResult)
                }
            },
            onFinished = { candidates, errorMessage ->
                val cur = _uiState.value
                if (cur.phase != StudyPhase.QUESTION || cur.currentIndex != cardIndexAtStart || cur.isPaused) {
                    return@startListening
                }
                val result = VoiceAnswerEngine.evaluate(card, candidates, errorMessage)
                showVoiceResultPhase(result)
            },
        )
    }

    private fun showVoiceResultPhase(result: VoiceMatchResult) {
        val state = _uiState.value
        val card = state.currentCard ?: return
        voiceAdvanceJob?.cancel()

        _uiState.update {
            it.copy(
                phase = StudyPhase.VOICE_RESULT,
                isVoiceListening = false,
                isSpeakingQuestion = false,
                partialVoiceText = "",
                lastVoiceText = result.recognizedText,
                lastVoiceCorrect = result.isCorrect,
                voiceStatusMessage = result.errorMessage,
                lastGestureLabel = if (result.isCorrect) {
                    "音声 ○「${result.recognizedText}」"
                } else {
                    "音声 ×「${result.recognizedText.ifBlank { result.errorMessage ?: "無音" }}」"
                },
            )
        }

        gateway.showVoiceResult(
            currentNumber = state.currentIndex + 1,
            totalCount = state.queue.size,
            questionText = card.question,
            answerText = card.answer,
            isCorrect = result.isCorrect,
            recognizedText = result.recognizedText,
            errorMessage = result.errorMessage,
        )

        if (state.audioEnabled) {
            val speakAfterTone = {
                if (_uiState.value.phase == StudyPhase.VOICE_RESULT) {
                    audioEngine.speakAnswer(
                        text = card.answer,
                        onDone = {
                            voiceAdvanceJob = scope.launch {
                                delay(900L)
                                if (_uiState.value.phase == StudyPhase.VOICE_RESULT) {
                                    advanceCard(
                                        isKnown = result.isCorrect,
                                        sourceLabel = if (result.isCorrect) "音声正解 → 次へ" else "音声不正解 → 次へ",
                                        playFeedbackTone = false,
                                    )
                                }
                            }
                        },
                    )
                }
            }
            if (result.isCorrect) {
                audioEngine.playCorrectTone(onDone = speakAfterTone)
            } else {
                audioEngine.playWeakTone(onDone = speakAfterTone)
            }
        } else {
            voiceAdvanceJob = scope.launch {
                delay(2200L)
                if (_uiState.value.phase == StudyPhase.VOICE_RESULT) {
                    advanceCard(
                        isKnown = result.isCorrect,
                        sourceLabel = if (result.isCorrect) "音声正解 → 次へ" else "音声不正解 → 次へ",
                        playFeedbackTone = false,
                    )
                }
            }
        }
    }

    fun advanceFromVoiceResultNow() {
        val state = _uiState.value
        if (state.phase != StudyPhase.VOICE_RESULT) return
        val isCorrect = state.lastVoiceCorrect == true
        advanceCard(
            isKnown = isCorrect,
            sourceLabel = if (isCorrect) "タップ → 音声正解で次へ" else "タップ → 苦手で次へ",
        )
    }

    private fun startCountdownLoop() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (true) {
                delay(1000L)
                if (_screenshotState.value.isCapturing) continue
                val state = _uiState.value
                if (state.phase != StudyPhase.QUESTION || state.isPaused || state.mode != StudyMode.AUTO_TIMER) {
                    return@launch
                }

                val nextSec = state.remainingSeconds - 1
                if (nextSec <= 0) {
                    revealAnswer(sourceLabel = "タイマー終了 → 答え表示")
                    return@launch
                } else {
                    val card = state.currentCard
                    _uiState.update { it.copy(remainingSeconds = nextSec) }
                    if (card != null) {
                        gateway.updateTimer(
                            remainingSeconds = nextSec,
                            currentNumber = state.currentIndex + 1,
                            totalCount = state.queue.size,
                            questionText = card.question,
                            isPaused = false,
                        )
                    }
                }
            }
        }
    }

    private fun resyncGlassDisplay() {
        val state = _uiState.value
        when (state.phase) {
            StudyPhase.IDLE -> Unit
            StudyPhase.QUESTION -> {
                val card = state.currentCard ?: return
                if (state.mode == StudyMode.VOICE_ANSWER) {
                    gateway.showVoiceQuestion(
                        currentNumber = state.currentIndex + 1,
                        totalCount = state.queue.size,
                        questionText = card.question,
                        isListening = state.isVoiceListening,
                        isPaused = state.isPaused,
                    )
                } else {
                    gateway.showQuestion(
                        remainingSeconds = state.remainingSeconds,
                        currentNumber = state.currentIndex + 1,
                        totalCount = state.queue.size,
                        questionText = card.question,
                        isPaused = state.isPaused,
                    )
                }
            }

            StudyPhase.ANSWER_WAIT_JUDGE -> {
                val card = state.currentCard ?: return
                gateway.showFullAnswerScreen(
                    currentNumber = state.currentIndex + 1,
                    totalCount = state.queue.size,
                    questionText = card.question,
                    answerText = card.answer,
                    isPaused = state.isPaused,
                )
            }

            StudyPhase.VOICE_RESULT -> {
                val card = state.currentCard ?: return
                gateway.showVoiceResult(
                    currentNumber = state.currentIndex + 1,
                    totalCount = state.queue.size,
                    questionText = card.question,
                    answerText = card.answer,
                    isCorrect = state.lastVoiceCorrect == true,
                    recognizedText = state.lastVoiceText,
                    errorMessage = state.voiceStatusMessage,
                    fullLayout = true,
                )
            }

            StudyPhase.FINISHED -> {
                gateway.showFinished(
                    knownCount = state.knownCount,
                    totalCount = state.queue.size,
                    weakCount = state.weakCardIds.size,
                )
            }
        }
    }

    fun sendCanvas(elements: List<CommandManager.CanvasElement>) = gateway.sendCanvas(elements)

    fun sendCanvasElements(elements: List<CommandManager.CanvasElement>) = gateway.sendCanvasElements(elements)

    fun sendCanvasImage(
        id: Int,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        grayscale: ByteArray,
    ) = gateway.sendCanvasImage(id, x, y, width, height, grayscale)

    fun closeCanvas() = gateway.closeCanvas()

    fun startGlassMic(): Result<Unit> = gateway.startGlassMic()

    fun stopGlassMic() = gateway.stopGlassMic()

    fun showMicTestOnGlass(isMicOn: Boolean, headline: String, detail: String) =
        gateway.showMicTestOnGlass(isMicOn, headline, detail)

    fun closeGlassToHome() = gateway.closeToHome()

    fun captureGlassScreenshot(context: Context) {
        if (_screenshotState.value.isCapturing) return
        val appContext = context.applicationContext
        _screenshotState.value = ScreenshotUiState(isCapturing = true)

        scope.launch {
            val captureResult = gateway.captureGlassScreenshot()
            if (captureResult.isFailure) {
                val err = captureResult.exceptionOrNull()
                _screenshotState.value = ScreenshotUiState(
                    isCapturing = false,
                    errorMessage = err?.message ?: "画面取得に失敗しました（開発ファームウェア対応かご確認ください）",
                )
                return@launch
            }

            val pixels = captureResult.getOrThrow()
            val savedResult = withContext(Dispatchers.IO) {
                runCatching {
                    val bitmap = GlassScreenshotHelper.decodeToBitmap(pixels)
                    GlassScreenshotHelper.savePngToGallery(appContext, bitmap)
                }
            }

            if (savedResult.isSuccess) {
                val saved = savedResult.getOrThrow()
                _screenshotState.value = ScreenshotUiState(
                    isCapturing = false,
                    preview = saved.bitmap.asImageBitmap(),
                    savedLocation = saved.savedLocation,
                )
            } else {
                _screenshotState.value = ScreenshotUiState(
                    isCapturing = false,
                    errorMessage = savedResult.exceptionOrNull()?.message ?: "PNG 保存に失敗しました",
                )
            }
        }
    }

    fun dismissScreenshotDialog() {
        _screenshotState.update { it.copy(preview = null, savedLocation = null, errorMessage = null) }
    }

    fun onDestroy() {
        timerJob?.cancel()
        voiceAdvanceJob?.cancel()
        listenAdvanceJob?.cancel()
        safetyHideJob?.cancel()
        finishedAutoReturnJob?.cancel()
        voiceEngine.destroy()
        audioEngine.shutdown()
        gateway.shutdown()
    }
}
