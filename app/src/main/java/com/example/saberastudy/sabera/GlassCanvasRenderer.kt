package com.example.saberastudy.sabera

import app.jigglass.glass.CommandManager

/**
 * SABERA の上下分割レイアウト（LayoutMode.TOP_BOTTOM）を使って学習画面を描画する。
 *
 * - region 0（上・メイン）: タイマー/状態 + 進捗 + 問題文 + (答え表示時は直下に答え)
 * - region 1（下・ヘルプ）: 操作ガイドのみ
 *
 * 1 パケット上限（190 バイト）を絶対に超えないよう UTF-8 バイト数を自動制御する。
 */
object GlassCanvasRenderer {

    // モード TLV (5B) + 各領域ヘッダ (4B × 2) + 安全マージンを除いたテキスト予算
    private const val MAX_TOTAL_TEXT_BYTES = 168
    private const val MIN_HELP_BYTES = 36

    private const val REGION_TOP = 0
    private const val REGION_BOTTOM = 1

    fun renderQuestion(
        commandManager: CommandManager,
        remainingSeconds: Int,
        currentNumber: Int,
        totalCount: Int,
        questionText: String,
        isPaused: Boolean,
        isSpeaking: Boolean = false,
    ) {
        val status = when {
            isPaused -> "[一時停止]"
            isSpeaking -> "[読上中] [MIC OFF]"
            else -> "${formatTimer(remainingSeconds)} [MIC OFF]"
        }
        val topRaw = "$status  $currentNumber/$totalCount\n$questionText"
        val bottomRaw = if (isPaused) {
            "一時停止中\n長押し: 中断"
        } else {
            "タップ: 答えを見る\n長押し: 中断"
        }
        val (top, bottom) = fitTwoRegions(topRaw, bottomRaw)

        commandManager.sendLayout(
            mode = CommandManager.LayoutMode.TOP_BOTTOM,
            texts = mapOf(
                REGION_TOP to top,
                REGION_BOTTOM to bottom,
            ),
        )
    }

    fun updateTimerOnly(
        commandManager: CommandManager,
        remainingSeconds: Int,
        currentNumber: Int,
        totalCount: Int,
        questionText: String,
        isPaused: Boolean,
    ) {
        val status = if (isPaused) "[一時停止]" else "${formatTimer(remainingSeconds)} [MIC OFF]"
        val top = truncateUtf8("$status  $currentNumber/$totalCount\n$questionText", MAX_TOTAL_TEXT_BYTES)
        commandManager.sendLayoutTexts(mapOf(REGION_TOP to top))
    }

    fun renderAnswer(
        commandManager: CommandManager,
        currentNumber: Int,
        totalCount: Int,
        questionText: String,
        answerText: String,
        isPaused: Boolean,
    ) {
        val status = if (isPaused) "[一時停止]" else "[答え] [MIC OFF]"
        val topRaw = "$status  $currentNumber/$totalCount\n$questionText\n→ $answerText"
        val bottomRaw = "縦に動かす:OK / 横に動かす:苦手\n長押し: 中断"
        val (top, bottom) = fitTwoRegions(topRaw, bottomRaw)

        commandManager.sendLayoutTexts(
            mapOf(
                REGION_TOP to top,
                REGION_BOTTOM to bottom,
            ),
        )
    }

    fun renderFullAnswerScreen(
        commandManager: CommandManager,
        currentNumber: Int,
        totalCount: Int,
        questionText: String,
        answerText: String,
        isPaused: Boolean,
    ) {
        val status = if (isPaused) "[一時停止]" else "[答え] [MIC OFF]"
        val topRaw = "$status  $currentNumber/$totalCount\n$questionText\n→ $answerText"
        val bottomRaw = "縦に動かす:OK / 横に動かす:苦手\n長押し: 中断"
        val (top, bottom) = fitTwoRegions(topRaw, bottomRaw)

        commandManager.sendLayout(
            mode = CommandManager.LayoutMode.TOP_BOTTOM,
            texts = mapOf(
                REGION_TOP to top,
                REGION_BOTTOM to bottom,
            ),
        )
    }

    fun renderVoiceQuestion(
        commandManager: CommandManager,
        currentNumber: Int,
        totalCount: Int,
        questionText: String,
        isListening: Boolean,
        isPaused: Boolean,
    ) {
        val status = when {
            isPaused -> "[MIC OFF / 停止]"
            isListening -> "[MIC ON]"
            else -> "[MIC OFF]"
        }
        val topRaw = "$status  $currentNumber/$totalCount\n$questionText"
        val bottomRaw = when {
            isPaused -> "一時停止中\n長押し: 中断"
            isListening -> "話してください\nタップ:答え / 長押し:中断"
            else -> "マイク準備中...\nタップ:答え / 長押し:中断"
        }
        val (top, bottom) = fitTwoRegions(topRaw, bottomRaw)

        commandManager.sendLayout(
            mode = CommandManager.LayoutMode.TOP_BOTTOM,
            texts = mapOf(
                REGION_TOP to top,
                REGION_BOTTOM to bottom,
            ),
        )
    }

    fun renderVoiceResult(
        commandManager: CommandManager,
        currentNumber: Int,
        totalCount: Int,
        questionText: String,
        answerText: String,
        isCorrect: Boolean,
        recognizedText: String,
        errorMessage: String?,
        fullLayout: Boolean = false,
    ) {
        val badge = if (isCorrect) "[○ 正解!]" else "[× 不正解]"
        val topRaw = "$badge  $currentNumber/$totalCount\n$questionText\n→ $answerText"
        val recogLine = when {
            recognizedText.isNotBlank() -> "[MIC OFF] 認識:「$recognizedText」"
            !errorMessage.isNullOrBlank() -> "[MIC OFF] $errorMessage"
            else -> "[MIC OFF] 聞き取れませんでした"
        }
        val bottomRaw = "$recogLine\nタップ:次へ / 長押し:中断"
        val (top, bottom) = fitTwoRegions(topRaw, bottomRaw)

        val texts = mapOf(
            REGION_TOP to top,
            REGION_BOTTOM to bottom,
        )
        if (fullLayout) {
            commandManager.sendLayout(mode = CommandManager.LayoutMode.TOP_BOTTOM, texts = texts)
        } else {
            commandManager.sendLayoutTexts(texts)
        }
    }

    fun renderFinished(
        commandManager: CommandManager,
        knownCount: Int,
        totalCount: Int,
        weakCount: Int,
    ) {
        val weakLine = if (weakCount > 0) "苦手: ${weakCount}問" else "全問クリア！"
        val topRaw = "[完了]  $totalCount/$totalCount\n覚えた: $knownCount / $totalCount\n$weakLine"
        val bottomRaw = "4秒後に自動で戻ります\nタップ: 今すぐ戻る"
        val (top, bottom) = fitTwoRegions(topRaw, bottomRaw)

        commandManager.sendLayout(
            mode = CommandManager.LayoutMode.TOP_BOTTOM,
            texts = mapOf(
                REGION_TOP to top,
                REGION_BOTTOM to bottom,
            ),
        )
    }

    fun renderSafetyPaused(commandManager: CommandManager) {
        commandManager.sendLayout(
            mode = CommandManager.LayoutMode.TOP_BOTTOM,
            texts = mapOf(
                REGION_TOP to "[歩行検知] 安全のため停止",
                REGION_BOTTOM to "立ち止まると自動再開します",
            ),
        )
    }

    fun closeToHome(commandManager: CommandManager) {
        commandManager.closeLayout()
        commandManager.enterHomePage()
    }

    private fun formatTimer(seconds: Int): String =
        "[${seconds.coerceAtLeast(0).toString().padStart(2, '0')}s]"

    /**
     * 問題＋答えが入る上領域を優先して予算配分し、操作ヘルプ（下領域）と合わせて上限内に収める。
     */
    private fun fitTwoRegions(topRaw: String, bottomRaw: String): Pair<String, String> {
        val topBytes = topRaw.toByteArray(Charsets.UTF_8).size
        val bottomBytes = bottomRaw.toByteArray(Charsets.UTF_8).size
        if (topBytes + bottomBytes <= MAX_TOTAL_TEXT_BYTES) {
            return topRaw to bottomRaw
        }
        val topBudget = (MAX_TOTAL_TEXT_BYTES - bottomBytes.coerceAtMost(MIN_HELP_BYTES)).coerceAtLeast(80)
        val top = truncateUtf8(topRaw, topBudget)
        val remainingBudget = (MAX_TOTAL_TEXT_BYTES - top.toByteArray(Charsets.UTF_8).size).coerceAtLeast(16)
        val bottom = truncateUtf8(bottomRaw, remainingBudget)
        return top to bottom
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
