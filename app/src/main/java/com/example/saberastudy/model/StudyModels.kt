package com.example.saberastudy.model

data class FlashCard(
    val id: String,
    val question: String,
    val answer: String,
    val acceptableAnswers: List<String> = listOf(answer),
)

data class StudyDeck(
    val id: String,
    val title: String,
    val description: String,
    val languageTag: String = "ja-JP",
    val cards: List<FlashCard>,
)

enum class StudyMode(val label: String) {
    AUTO_TIMER("オートタイマー"),
    VOICE_ANSWER("音声回答"),
}

enum class StudyPhase {
    IDLE,
    QUESTION,
    ANSWER_WAIT_JUDGE,
    VOICE_RESULT,
    FINISHED,
}

enum class ImuSensitivity(
    val label: String,
    val nodPitchThresholdDeg: Float,
    val shakeYawThresholdDeg: Float,
) {
    HIGH("強 (敏感)", nodPitchThresholdDeg = 10f, shakeYawThresholdDeg = 10f),
    NORMAL("標準", nodPitchThresholdDeg = 13f, shakeYawThresholdDeg = 13f),
    LOW("弱 (慎重)", nodPitchThresholdDeg = 18f, shakeYawThresholdDeg = 18f),
}

data class StudyUiState(
    val isGlassConnected: Boolean = false,
    val isConnecting: Boolean = false,
    val connectedDeviceName: String? = null,
    val connectionMessage: String? = null,
    val decks: List<StudyDeck> = emptyList(),
    val selectedDeckId: String = "",
    val mode: StudyMode = StudyMode.AUTO_TIMER,
    val timerSeconds: Int = 5,
    val phase: StudyPhase = StudyPhase.IDLE,
    val isPaused: Boolean = false,
    val isReviewRound: Boolean = false,
    val queue: List<FlashCard> = emptyList(),
    val currentIndex: Int = 0,
    val remainingSeconds: Int = 5,
    val knownCount: Int = 0,
    val weakCardIds: Set<String> = emptySet(),
    val isVoiceListening: Boolean = false,
    val partialVoiceText: String = "",
    val lastVoiceText: String = "",
    val lastVoiceCorrect: Boolean? = null,
    val voiceStatusMessage: String? = null,
    val imuSensitivity: ImuSensitivity = ImuSensitivity.NORMAL,
    val audioEnabled: Boolean = true,
    val isSpeakingQuestion: Boolean = false,
    val autoListenFlowEnabled: Boolean = false,
    val walkSafetyEnabled: Boolean = true,
    val isWalkingDetected: Boolean = false,
    val isSafetyPaused: Boolean = false,
    val latestAccelDeviationMg: Float = 0f,
    val latestPitch: Float = 0f,
    val latestYaw: Float = 0f,
    val lastGestureLabel: String = "待機中",
) {
    val currentCard: FlashCard?
        get() = queue.getOrNull(currentIndex)

    val selectedDeck: StudyDeck?
        get() = decks.firstOrNull { it.id == selectedDeckId } ?: decks.firstOrNull()

    val weakCards: List<FlashCard>
        get() = queue.filter { it.id in weakCardIds }
}
