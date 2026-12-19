package com.example.saberastudy.ui

import android.content.Context
import app.jigglass.glass.CommandManager
import app.jigglass.glass.GestureType
import com.example.saberastudy.model.DeckRepository
import com.example.saberastudy.model.FlashCard
import com.example.saberastudy.model.ImuSensitivity
import com.example.saberastudy.model.StudyPhase
import com.example.saberastudy.model.StudyUiState
import com.example.saberastudy.sabera.HeadGesture
import com.example.saberastudy.sabera.ImuGestureDetector
import com.example.saberastudy.sabera.SaberaGateway
import kotlinx.coroutines.CoroutineScope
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

/**
 * 学習セッションの状態管理・オートタイマー・IMU/タッチ操作・グラス描画同期を一元管理する。
 */
class StudyViewModel(
    private val gateway: SaberaGateway,
    private val scope: CoroutineScope,
    private val imuDetector: ImuGestureDetector = ImuGestureDetector(),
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

    private val _returnToLauncherEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val returnToLauncherEvents: SharedFlow<Unit> = _returnToLauncherEvents.asSharedFlow()

    private var startedFromLauncher: Boolean = false
    private var timerJob: Job? = null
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

                // 再接続時に学習画面が進行中ならグラス側を再描画する
                if (!wasConnected && conn.isConnected) {
                    resyncGlassDisplay()
                }
                wasConnected = conn.isConnected
            }
        }

        scope.launch {
            gateway.imuEvents.collect { data ->
                val state = _uiState.value
                val detectionEnabled =
                    state.phase == StudyPhase.ANSWER_WAIT_JUDGE && !state.isPaused

                val detected = imuDetector.onSample(
                    timestampMs = data.timestampMs,
                    pitchDeg = data.pitchDegrees,
                    yawDeg = data.yawDegrees,
                    detectionEnabled = detectionEnabled,
                )

                // UI の角度表示は負荷軽減のため約 10Hz で更新
                if (data.timestampMs - lastImuUiUpdateMs >= 100L || data.timestampMs < lastImuUiUpdateMs) {
                    lastImuUiUpdateMs = data.timestampMs
                    _uiState.update {
                        it.copy(
                            latestPitch = data.pitchDegrees,
                            latestYaw = data.yawDegrees,
                        )
                    }
                }

                when (detected) {
                    HeadGesture.NOD -> onJudgeKnown(sourceLabel = "IMU うなずき → 覚えた")
                    HeadGesture.SHAKE -> onJudgeWeak(sourceLabel = "IMU 首振り → 苦手")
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
                StudyPhase.QUESTION -> if (!state.isPaused) revealAnswer(sourceLabel = "タップ → 答え表示")
                StudyPhase.ANSWER_WAIT_JUDGE -> if (!state.isPaused) onJudgeKnown(sourceLabel = "タップ → 覚えた")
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

    fun startRandomMixDeck(count: Int = 8, fromLauncher: Boolean = false) {
        val allCards = _uiState.value.decks.flatMap { it.cards }
        if (allCards.isEmpty()) return
        startedFromLauncher = fromLauncher
        startSession(cards = allCards.shuffled().take(count), isReview = false)
    }

    private fun startSession(cards: List<FlashCard>, isReview: Boolean) {
        timerJob?.cancel()
        imuDetector.reset()
        val duration = _uiState.value.timerSeconds

        _uiState.update {
            it.copy(
                phase = StudyPhase.QUESTION,
                isPaused = false,
                isReviewRound = isReview,
                queue = cards,
                currentIndex = 0,
                remainingSeconds = duration,
                knownCount = 0,
                weakCardIds = emptySet(),
                lastGestureLabel = if (isReview) "苦手復習を開始" else "学習を開始",
            )
        }

        renderCurrentQuestionAndStartTimer()
    }

    fun revealAnswer(sourceLabel: String = "手動 → 答え表示") {
        val state = _uiState.value
        if (state.phase != StudyPhase.QUESTION) return
        val card = state.currentCard ?: return

        timerJob?.cancel()
        imuDetector.reset()

        _uiState.update {
            it.copy(
                phase = StudyPhase.ANSWER_WAIT_JUDGE,
                remainingSeconds = 0,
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
    }

    fun onJudgeKnown(sourceLabel: String = "手動 → 覚えた") {
        val state = _uiState.value
        if (state.phase != StudyPhase.ANSWER_WAIT_JUDGE) return
        advanceCard(isKnown = true, sourceLabel = sourceLabel)
    }

    fun onJudgeWeak(sourceLabel: String = "手動 → 苦手") {
        val state = _uiState.value
        if (state.phase != StudyPhase.ANSWER_WAIT_JUDGE) return
        advanceCard(isKnown = false, sourceLabel = sourceLabel)
    }

    private fun advanceCard(isKnown: Boolean, sourceLabel: String) {
        timerJob?.cancel()
        imuDetector.reset()

        val state = _uiState.value
        val currentCard = state.currentCard ?: return
        val nextKnownCount = if (isKnown) state.knownCount + 1 else state.knownCount
        val nextWeakIds = if (isKnown) state.weakCardIds else state.weakCardIds + currentCard.id
        val nextIndex = state.currentIndex + 1

        if (nextIndex >= state.queue.size) {
            _uiState.update {
                it.copy(
                    phase = StudyPhase.FINISHED,
                    isPaused = false,
                    knownCount = nextKnownCount,
                    weakCardIds = nextWeakIds,
                    lastGestureLabel = sourceLabel,
                )
            }
            gateway.showFinished(
                knownCount = nextKnownCount,
                totalCount = state.queue.size,
                weakCount = nextWeakIds.size,
            )
            return
        }

        val duration = state.timerSeconds
        _uiState.update {
            it.copy(
                phase = StudyPhase.QUESTION,
                isPaused = false,
                currentIndex = nextIndex,
                remainingSeconds = duration,
                knownCount = nextKnownCount,
                weakCardIds = nextWeakIds,
                lastGestureLabel = sourceLabel,
            )
        }
        renderCurrentQuestionAndStartTimer()
    }

    fun togglePause() {
        val state = _uiState.value
        if (state.phase != StudyPhase.QUESTION && state.phase != StudyPhase.ANSWER_WAIT_JUDGE) return
        val nextPaused = !state.isPaused
        imuDetector.reset()

        _uiState.update {
            it.copy(
                isPaused = nextPaused,
                lastGestureLabel = if (nextPaused) "一時停止" else "再開",
            )
        }

        if (state.phase == StudyPhase.QUESTION) {
            val card = state.currentCard ?: return
            if (nextPaused) {
                timerJob?.cancel()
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
        } else if (state.phase == StudyPhase.ANSWER_WAIT_JUDGE) {
            val card = state.currentCard ?: return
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
        imuDetector.reset()
        startedFromLauncher = false
        _uiState.update {
            it.copy(
                phase = StudyPhase.IDLE,
                isPaused = false,
                remainingSeconds = it.timerSeconds,
                lastGestureLabel = "待機中",
            )
        }
        gateway.closeToHome()
    }

    private fun stopSessionFromGlass() {
        val shouldReturnToLauncher = startedFromLauncher
        timerJob?.cancel()
        imuDetector.reset()
        startedFromLauncher = false
        _uiState.update {
            it.copy(
                phase = StudyPhase.IDLE,
                isPaused = false,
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

    private fun renderCurrentQuestionAndStartTimer() {
        val state = _uiState.value
        val card = state.currentCard ?: return
        gateway.showQuestion(
            remainingSeconds = state.remainingSeconds,
            currentNumber = state.currentIndex + 1,
            totalCount = state.queue.size,
            questionText = card.question,
            isPaused = state.isPaused,
        )
        startCountdownLoop()
    }

    private fun startCountdownLoop() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (true) {
                delay(1000L)
                val state = _uiState.value
                if (state.phase != StudyPhase.QUESTION || state.isPaused) return@launch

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
                gateway.showQuestion(
                    remainingSeconds = state.remainingSeconds,
                    currentNumber = state.currentIndex + 1,
                    totalCount = state.queue.size,
                    questionText = card.question,
                    isPaused = state.isPaused,
                )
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

    // [TEMP] 後で削除予定: 分割レイアウト検証用
    fun sendDebugLayout(mode: CommandManager.LayoutMode, texts: Map<Int, String>): Result<Unit> =
        gateway.sendLayout(mode, texts)

    fun sendDebugLayoutTexts(texts: Map<Int, String>): Result<Unit> =
        gateway.sendLayoutTexts(texts)

    fun closeDebugLayout(): Result<Unit> =
        gateway.closeLayout()

    fun onDestroy() {
        timerJob?.cancel()
        gateway.shutdown()
    }
}
