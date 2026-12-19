package com.example.saberastudy.sabera

import android.content.Context
import android.util.Log
import app.jigglass.glass.CommandManager
import app.jigglass.glass.GestureType
import app.jigglass.glass.GlassClient
import app.jigglass.glass.GlassManager
import app.jigglass.glass.GlassScreenshotTimeoutException
import app.jigglass.glass.captureScreenshot
import com.example.saberastudy.SaberaStudyApplication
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ConnectionSnapshot(
    val isConnected: Boolean = false,
    val isConnecting: Boolean = false,
    val deviceName: String? = null,
    val message: String? = null,
)

/**
 * Sabera App SDK の呼び出しを集約し、接続管理・IMU 購読・タッチイベント購読・キャンバス描画を提供する。
 */
class SaberaGateway(
    private val manager: GlassManager,
    private val scope: CoroutineScope,
) {
    private val _connection = MutableStateFlow(ConnectionSnapshot())
    val connection: StateFlow<ConnectionSnapshot> = _connection.asStateFlow()

    private val _imuEvents = MutableSharedFlow<CommandManager.ImuData>(extraBufferCapacity = 64)
    val imuEvents: SharedFlow<CommandManager.ImuData> = _imuEvents.asSharedFlow()

    private val _gestureEvents = MutableSharedFlow<GestureType>(extraBufferCapacity = 16)
    val gestureEvents: SharedFlow<GestureType> = _gestureEvents.asSharedFlow()

    private val _micAudioEvents = MutableSharedFlow<ByteArray>(extraBufferCapacity = 64)
    val micAudioEvents: SharedFlow<ByteArray> = _micAudioEvents.asSharedFlow()

    private var activeClient: GlassClient? = null
    private var commandManager: CommandManager? = null
    private var sensorJobs: Job? = null

    @Volatile
    private var isCapturingScreenshot: Boolean = false

    init {
        scope.launch {
            manager.connectedDevice.collect { client ->
                handleClientChanged(client)
            }
        }
    }

    private fun handleClientChanged(client: GlassClient?) {
        sensorJobs?.cancel()
        sensorJobs = null

        if (client == null) {
            activeClient = null
            commandManager = null
            _connection.value = ConnectionSnapshot(
                isConnected = false,
                isConnecting = false,
                deviceName = null,
                message = "未接続（スマホ単体プレビューでも動作します）",
            )
            return
        }

        activeClient = client
        val cm = client.createCommandManager()
        commandManager = cm

        _connection.value = ConnectionSnapshot(
            isConnected = true,
            isConnecting = false,
            deviceName = client.deviceName ?: client.deviceIdentifier,
            message = "SABERA に接続しました",
        )

        sensorJobs = scope.launch {
            launch {
                cm.imuData.collect { data ->
                    _imuEvents.tryEmit(data)
                }
            }
            launch {
                cm.gestureEvents.collect { gesture ->
                    _gestureEvents.tryEmit(gesture)
                }
            }
            launch {
                cm.micAudio.collect { pcm ->
                    _micAudioEvents.tryEmit(pcm)
                }
            }
        }

        runCatching {
            cm.startImuData()
        }.onFailure { e ->
            Log.w(TAG, "startImuData failed", e)
        }
    }

    fun requestConnect(activityContext: Context) {
        scope.launch {
            _connection.value = _connection.value.copy(
                isConnecting = true,
                message = "SABERA を検索中...",
            )
            runCatching {
                manager.showAutomaticSelectionDialog(activityContext)
            }.onFailure { e ->
                Log.w(TAG, "showAutomaticSelectionDialog failed", e)
                _connection.value = _connection.value.copy(
                    isConnecting = false,
                    message = "接続エラー: ${e.message ?: "デバイス選択に失敗しました"}",
                )
            }
        }
    }

    fun disconnect() {
        val client = activeClient ?: return
        scope.launch {
            runCatching {
                commandManager?.let { cm ->
                    cm.stopImuData()
                    GlassCanvasRenderer.closeToHome(cm)
                }
                manager.disconnect(client)
            }.onFailure { e ->
                Log.w(TAG, "disconnect failed", e)
                _connection.value = _connection.value.copy(
                    message = "切断エラー: ${e.message}",
                )
            }
        }
    }

    fun showQuestion(
        remainingSeconds: Int,
        currentNumber: Int,
        totalCount: Int,
        questionText: String,
        isPaused: Boolean,
        isSpeaking: Boolean = false,
    ) {
        withCommandManager("renderQuestion") { cm ->
            GlassCanvasRenderer.renderQuestion(
                commandManager = cm,
                remainingSeconds = remainingSeconds,
                currentNumber = currentNumber,
                totalCount = totalCount,
                questionText = questionText,
                isPaused = isPaused,
                isSpeaking = isSpeaking,
            )
        }
    }

    fun updateTimer(
        remainingSeconds: Int,
        currentNumber: Int,
        totalCount: Int,
        questionText: String,
        isPaused: Boolean,
    ) {
        withCommandManager("updateTimerOnly") { cm ->
            GlassCanvasRenderer.updateTimerOnly(
                commandManager = cm,
                remainingSeconds = remainingSeconds,
                currentNumber = currentNumber,
                totalCount = totalCount,
                questionText = questionText,
                isPaused = isPaused,
            )
        }
    }

    fun showAnswer(
        currentNumber: Int,
        totalCount: Int,
        questionText: String,
        answerText: String,
        isPaused: Boolean,
    ) {
        withCommandManager("renderAnswer") { cm ->
            GlassCanvasRenderer.renderAnswer(
                commandManager = cm,
                currentNumber = currentNumber,
                totalCount = totalCount,
                questionText = questionText,
                answerText = answerText,
                isPaused = isPaused,
            )
        }
    }

    fun showFullAnswerScreen(
        currentNumber: Int,
        totalCount: Int,
        questionText: String,
        answerText: String,
        isPaused: Boolean,
    ) {
        withCommandManager("renderFullAnswerScreen") { cm ->
            GlassCanvasRenderer.renderFullAnswerScreen(
                commandManager = cm,
                currentNumber = currentNumber,
                totalCount = totalCount,
                questionText = questionText,
                answerText = answerText,
                isPaused = isPaused,
            )
        }
    }

    fun showVoiceQuestion(
        currentNumber: Int,
        totalCount: Int,
        questionText: String,
        isListening: Boolean,
        isPaused: Boolean,
    ) {
        withCommandManager("renderVoiceQuestion") { cm ->
            GlassCanvasRenderer.renderVoiceQuestion(
                commandManager = cm,
                currentNumber = currentNumber,
                totalCount = totalCount,
                questionText = questionText,
                isListening = isListening,
                isPaused = isPaused,
            )
        }
    }

    fun showVoiceResult(
        currentNumber: Int,
        totalCount: Int,
        questionText: String,
        answerText: String,
        isCorrect: Boolean,
        recognizedText: String,
        errorMessage: String?,
        fullLayout: Boolean = false,
    ) {
        withCommandManager("renderVoiceResult") { cm ->
            GlassCanvasRenderer.renderVoiceResult(
                commandManager = cm,
                currentNumber = currentNumber,
                totalCount = totalCount,
                questionText = questionText,
                answerText = answerText,
                isCorrect = isCorrect,
                recognizedText = recognizedText,
                errorMessage = errorMessage,
                fullLayout = fullLayout,
            )
        }
    }

    fun showFinished(knownCount: Int, totalCount: Int, weakCount: Int) {
        withCommandManager("renderFinished") { cm ->
            GlassCanvasRenderer.renderFinished(cm, knownCount, totalCount, weakCount)
        }
    }

    fun showSafetyPausedNotice() {
        withCommandManager("renderSafetyPaused") { cm ->
            GlassCanvasRenderer.renderSafetyPaused(cm)
        }
    }

    fun closeToHome() {
        withCommandManager("closeToHome") { cm ->
            GlassCanvasRenderer.closeToHome(cm)
        }
    }

    fun sendCanvas(elements: List<CommandManager.CanvasElement>) {
        withCommandManager("sendCanvas") { cm ->
            cm.sendCanvas(elements)
        }
    }

    fun sendCanvasElements(elements: List<CommandManager.CanvasElement>) {
        withCommandManager("sendCanvasElements") { cm ->
            cm.sendCanvasElements(elements)
        }
    }

    fun sendCanvasImage(
        id: Int,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        grayscale: ByteArray,
    ) {
        withCommandManager("sendCanvasImage") { cm ->
            cm.sendCanvasImage(
                id = id,
                x = x,
                y = y,
                width = width,
                height = height,
                grayscale = grayscale,
            )
        }
    }

    fun closeCanvas() {
        withCommandManager("closeCanvas") { cm ->
            cm.closeCanvas()
        }
    }

    fun startGlassMic(): Result<Unit> = runLayoutCommand("startMicStreaming") { cm ->
        cm.startMicStreaming()
    }

    fun stopGlassMic() {
        withCommandManager("stopMicStreaming") { cm ->
            cm.stopMicStreaming()
        }
    }

    /**
     * SDK 1.3.1: 接続中グラスの表示バッファ（640×480 緑輝度 307,200 バイト）を取得する。
     * BLE 帯域競合と画面変化による失敗を防ぐため、撮影中はすべての描画送信と IMU ストリームを一時停止し、
     * 静止状態で取得（画面不安定時は自動リトライ）する。
     */
    suspend fun captureGlassScreenshot(): Result<ByteArray> {
        val client = activeClient
            ?: return Result.failure(IllegalStateException("SABERA が未接続です。先に接続してください。"))
        if (!client.connected.value) {
            return Result.failure(IllegalStateException("SABERA との接続が切れています。"))
        }
        val cm = commandManager
        val startMs = System.currentTimeMillis()
        val wasAsleep = SaberaStudyApplication.isGlassDisplayAsleep
        Log.i(
            SCREENSHOT_TAG,
            "capture start: device=${client.deviceName ?: client.deviceIdentifier}, asleep=$wasAsleep, hasDeviceLog=${SaberaStudyApplication.hasReceivedAnyDeviceLog}",
        )

        isCapturingScreenshot = true
        return try {
            withContext(Dispatchers.IO) {
                runCatching { cm?.stopImuData() }
                // 進行中の BLE 描画・IMU 通知が完全に静まるまで待機
                delay(650L)

                var lastNullAttempt = false
                for (attempt in 1..2) {
                    val attemptStart = System.currentTimeMillis()
                    Log.i(SCREENSHOT_TAG, "attempt #$attempt calling client.captureScreenshot()")
                    val pixels = client.captureScreenshot()
                    val elapsed = System.currentTimeMillis() - attemptStart
                    if (pixels != null) {
                        Log.i(SCREENSHOT_TAG, "capture success on attempt #$attempt: ${pixels.size} bytes in ${elapsed}ms")
                        return@withContext Result.success(pixels)
                    }
                    lastNullAttempt = true
                    Log.w(SCREENSHOT_TAG, "attempt #$attempt returned null (display unstable) after ${elapsed}ms")
                    if (attempt < 2) {
                        delay(450L)
                    }
                }

                if (lastNullAttempt) {
                    Result.failure(
                        IllegalStateException(
                            "グラスの表示が更新中で安定しませんでした。画面が静止した状態で「再試行」を押してください。",
                        ),
                    )
                } else {
                    Result.failure(IllegalStateException("画面取得に失敗しました。"))
                }
            }
        } catch (e: GlassScreenshotTimeoutException) {
            val totalElapsed = System.currentTimeMillis() - startMs
            val recentLogs = SaberaStudyApplication.snapshotRecentLogs().takeLast(8).joinToString(" | ")
            Log.e(
                SCREENSHOT_TAG,
                "capture timeout after ${totalElapsed}ms (asleep=${SaberaStudyApplication.isGlassDisplayAsleep}, hasLog=${SaberaStudyApplication.hasReceivedAnyDeviceLog}): ${e.message}\nrecentLogs=$recentLogs",
                e,
            )
            val hint = when {
                SaberaStudyApplication.isGlassDisplayAsleep ->
                    "グラス画面が省電力消灯（スリープ）中の可能性があります。グラスを装着・点灯させた状態で再試行してください。"
                !SaberaStudyApplication.hasReceivedAnyDeviceLog ->
                    "開発ログ購読が開始されていない可能性があります。一度「切断」→再接続してからお試しください。"
                else ->
                    "8秒以内にグラスから画面データが返りませんでした。グラス画面が点灯しているか確認し、改善しない場合は一度「切断」→再接続するか、グラスが画面取得対応ファームウェア（CONFIG_APP_SCREEN_CAPTURE=y）かご確認ください。"
            }
            Result.failure(IllegalStateException("タイムアウト (${totalElapsed / 1000}秒): $hint", e))
        } catch (e: Throwable) {
            val totalElapsed = System.currentTimeMillis() - startMs
            Log.e(SCREENSHOT_TAG, "capture failed after ${totalElapsed}ms: ${e.javaClass.simpleName}: ${e.message}", e)
            Result.failure(e)
        } finally {
            isCapturingScreenshot = false
            delay(200L)
            runCatching { cm?.startImuData() }
        }
    }

    fun showMicTestOnGlass(isMicOn: Boolean, headline: String, detail: String) {
        withCommandManager("showMicTestOnGlass") { cm ->
            val badge = if (isMicOn) "[MIC TEST: ON]" else "[MIC TEST: OFF]"
            cm.sendLayout(
                mode = CommandManager.LayoutMode.TOP_BOTTOM,
                texts = mapOf(
                    0 to "$badge\n$headline",
                    1 to detail,
                ),
            )
        }
    }

    // [TEMP] 後で削除予定: 公式サンプル準拠の分割レイアウト検証用 API
    fun sendLayout(mode: CommandManager.LayoutMode, texts: Map<Int, String>): Result<Unit> =
        runLayoutCommand("sendLayout") { cm -> cm.sendLayout(mode = mode, texts = texts) }

    // [TEMP] 後で削除予定: 分割レイアウトのテキスト差分更新
    fun sendLayoutTexts(texts: Map<Int, String>): Result<Unit> =
        runLayoutCommand("sendLayoutTexts") { cm -> cm.sendLayoutTexts(texts) }

    // [TEMP] 後で削除予定: 分割レイアウトを閉じる
    fun closeLayout(): Result<Unit> =
        runLayoutCommand("closeLayout") { cm -> cm.closeLayout() }

    private inline fun runLayoutCommand(
        actionName: String,
        block: (CommandManager) -> Unit,
    ): Result<Unit> {
        val cm = commandManager
            ?: return Result.failure(IllegalStateException("SABERA が未接続です。先に接続してください。"))
        if (activeClient?.connected?.value == false) {
            return Result.failure(IllegalStateException("SABERA との接続が切れています。"))
        }
        return runCatching {
            block(cm)
        }.onFailure { e ->
            Log.w(TAG, "$actionName failed", e)
        }
    }

    fun shutdown() {
        sensorJobs?.cancel()
        sensorJobs = null
        commandManager?.let { cm ->
            runCatching {
                cm.stopImuData()
                GlassCanvasRenderer.closeToHome(cm)
            }
        }
    }

    private inline fun withCommandManager(actionName: String, block: (CommandManager) -> Unit) {
        if (isCapturingScreenshot) return
        val cm = commandManager ?: return
        if (activeClient?.connected?.value == false) return
        runCatching {
            block(cm)
        }.onFailure { e ->
            Log.w(TAG, "$actionName failed", e)
        }
    }

    private companion object {
        const val TAG = "SaberaGateway"
        const val SCREENSHOT_TAG = "SaberaScreenshot"
    }
}
