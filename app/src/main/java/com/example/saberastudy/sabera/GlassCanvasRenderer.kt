package com.example.saberastudy.sabera

import app.jigglass.glass.CommandManager

/**
 * SABERA 自由配置キャンバス（576×360）の描画およびバイト上限（190バイト）対策を担当する。
 *
 * 要素 ID 割り当て:
 * - 0: タイマー / 状態バッジ (16, 16, 240, 48)
 * - 1: 進捗表示            (380, 16, 180, 48)
 * - 2: 問題文（メイン）     (24, 96, 528, 88)
 * - 3: 答え / 結果          (24, 196, 528, 88)
 * - 4: 操作ガイド          (24, 304, 528, 44)
 */
object GlassCanvasRenderer {

    private const val MAX_PACKET_PAYLOAD_BYTES = 180
    private const val CLEAR_CONTROL_TLV_BYTES = 5
    private const val ELEMENT_HEADER_BYTES = 12

    private const val ID_STATUS = 0
    private const val ID_PROGRESS = 1
    private const val ID_QUESTION = 2
    private const val ID_ANSWER = 3
    private const val ID_GUIDE = 4

    fun renderQuestion(
        commandManager: CommandManager,
        remainingSeconds: Int,
        currentNumber: Int,
        totalCount: Int,
        questionText: String,
        isPaused: Boolean,
    ) {
        val statusText = if (isPaused) "[ 一時停止 ]" else formatTimer(remainingSeconds)
        val elements = listOf(
            statusElement(statusText),
            progressElement("$currentNumber / $totalCount"),
            questionElement(questionText),
            guideElement(if (isPaused) "長押し: 再開" else "タップ: 今すぐ答えを見る"),
        )
        sendFullSafely(commandManager, elements)
    }

    fun updateTimerOnly(
        commandManager: CommandManager,
        remainingSeconds: Int,
        isPaused: Boolean,
    ) {
        val statusText = if (isPaused) "[ 一時停止 ]" else formatTimer(remainingSeconds)
        sendDeltaSafely(commandManager, listOf(statusElement(statusText)))
    }

    fun renderAnswer(
        commandManager: CommandManager,
        answerText: String,
        isPaused: Boolean,
    ) {
        val elements = listOf(
            statusElement(if (isPaused) "[ 一時停止 ]" else "[ 答え ]"),
            answerElement(answerText),
            guideElement("うなずき: OK   首振り: 苦手"),
        )
        sendDeltaSafely(commandManager, elements)
    }

    fun renderFullAnswerScreen(
        commandManager: CommandManager,
        currentNumber: Int,
        totalCount: Int,
        questionText: String,
        answerText: String,
        isPaused: Boolean,
    ) {
        val elements = listOf(
            statusElement(if (isPaused) "[ 一時停止 ]" else "[ 答え ]"),
            progressElement("$currentNumber / $totalCount"),
            questionElement(questionText),
            answerElement(answerText),
            guideElement("うなずき: OK   首振り: 苦手"),
        )
        sendFullSafely(commandManager, elements)
    }

    fun renderFinished(
        commandManager: CommandManager,
        knownCount: Int,
        totalCount: Int,
        weakCount: Int,
    ) {
        val summary = "覚えた: $knownCount / $totalCount"
        val sub = if (weakCount > 0) "苦手: ${weakCount}問（スマホで復習）" else "全問クリア！"
        val elements = listOf(
            statusElement("[ 完了 ]"),
            progressElement("$totalCount / $totalCount"),
            questionElement(summary),
            answerElement(sub),
            guideElement("お疲れさまでした！"),
        )
        sendFullSafely(commandManager, elements)
    }

    fun closeToHome(commandManager: CommandManager) {
        commandManager.closeCanvas()
        commandManager.enterHomePage()
    }

    private fun statusElement(text: String) = CommandManager.CanvasElement(
        id = ID_STATUS,
        x = 16,
        y = 16,
        width = 260,
        height = 48,
        text = truncateUtf8(text, 60),
    )

    private fun progressElement(text: String) = CommandManager.CanvasElement(
        id = ID_PROGRESS,
        x = 380,
        y = 16,
        width = 180,
        height = 48,
        text = truncateUtf8(text, 40),
    )

    private fun questionElement(text: String) = CommandManager.CanvasElement(
        id = ID_QUESTION,
        x = 24,
        y = 92,
        width = 528,
        height = 92,
        text = truncateUtf8(text, 150),
    )

    private fun answerElement(text: String) = CommandManager.CanvasElement(
        id = ID_ANSWER,
        x = 24,
        y = 196,
        width = 528,
        height = 92,
        text = truncateUtf8(text, 150),
    )

    private fun guideElement(text: String) = CommandManager.CanvasElement(
        id = ID_GUIDE,
        x = 24,
        y = 304,
        width = 528,
        height = 44,
        text = truncateUtf8(text, 90),
    )

    private fun formatTimer(seconds: Int): String = "[ ${seconds.coerceAtLeast(0).toString().padStart(2, '0')}s ]"

    private fun elementBytes(element: CommandManager.CanvasElement): Int =
        ELEMENT_HEADER_BYTES + element.text.toByteArray(Charsets.UTF_8).size

    /**
     * 画面を一度クリアして描画する。190バイト上限を超える場合は先頭バッチを sendCanvas()、
     * 残りを sendCanvasElements() へ自動分割送信する。
     */
    private fun sendFullSafely(
        commandManager: CommandManager,
        elements: List<CommandManager.CanvasElement>,
    ) {
        if (elements.isEmpty()) return

        val firstBatch = mutableListOf<CommandManager.CanvasElement>()
        val remaining = mutableListOf<CommandManager.CanvasElement>()
        var bytes = CLEAR_CONTROL_TLV_BYTES

        for (element in elements) {
            val size = elementBytes(element)
            if (firstBatch.isEmpty() || bytes + size <= MAX_PACKET_PAYLOAD_BYTES) {
                firstBatch.add(element)
                bytes += size
            } else {
                remaining.add(element)
            }
        }

        commandManager.sendCanvas(firstBatch)
        if (remaining.isNotEmpty()) {
            sendDeltaSafely(commandManager, remaining)
        }
    }

    private fun sendDeltaSafely(
        commandManager: CommandManager,
        elements: List<CommandManager.CanvasElement>,
    ) {
        var batch = mutableListOf<CommandManager.CanvasElement>()
        var bytes = 0

        for (element in elements) {
            val size = elementBytes(element)
            if (batch.isNotEmpty() && bytes + size > MAX_PACKET_PAYLOAD_BYTES) {
                commandManager.sendCanvasElements(batch)
                batch = mutableListOf()
                bytes = 0
            }
            batch.add(element)
            bytes += size
        }

        if (batch.isNotEmpty()) {
            commandManager.sendCanvasElements(batch)
        }
    }

    private fun truncateUtf8(text: String, maxBytes: Int): String {
        val raw = text.toByteArray(Charsets.UTF_8)
        if (raw.size <= maxBytes) return text
        val builder = StringBuilder()
        var total = 0
        for (ch in text) {
            val charBytes = ch.toString().toByteArray(Charsets.UTF_8).size
            if (total + charBytes > maxBytes) break
            builder.append(ch)
            total += charBytes
        }
        return builder.toString()
    }
}
