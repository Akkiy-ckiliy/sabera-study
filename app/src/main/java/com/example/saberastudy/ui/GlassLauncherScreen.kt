package com.example.saberastudy.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.jigglass.glass.CommandManager
import app.jigglass.glass.GestureType
import com.example.saberastudy.model.StudyDeck
import com.example.saberastudy.model.StudyMode
import com.example.saberastudy.sabera.ImuGestureDetector
import com.example.saberastudy.sabera.LauncherIconBitmap
import com.example.saberastudy.sabera.LauncherIconRenderer
import com.example.saberastudy.sabera.LauncherIconType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt

// キャンバス 576x360 のうち見切れ防止のため y <= 292 を使用
private const val CANVAS_WIDTH = 576f
private const val CANVAS_HEIGHT = 296f
private const val TARGET_SIZE = 88

// 照準レティクル（ずっと [+] 固定）
private const val RETICLE_ELEMENT_ID = 1
private const val RETICLE_W = 56
private const val RETICLE_H = 32
private const val RETICLE_TEXT = "[+]"
private const val RETICLE_MOVE_THRESHOLD_PX = 6

// 初期照準位置（下段中央の空白スペース）
private const val CENTER_AIM_X = 288f
private const val CENTER_AIM_Y = 160f

// 頭の回転角度 → 画面移動量のスケール（端はクランプ）
private const val YAW_RANGE_DEG = 24f
private const val PITCH_RANGE_DEG = 15f
private const val AIM_MIN_X = 48f
private const val AIM_MAX_X = 528f
private const val AIM_MIN_Y = 34f
private const val AIM_MAX_Y = 196f

// ロックオン当たり判定（エイムアシスト付き）
private const val LOCK_ENTER_RADIUS_PX = 62f
private const val LOCK_KEEP_RADIUS_PX = 76f

// 下部 HUD テキスト
private const val HUD_TEXT_X = 32
private const val HUD_TEXT_Y = 224
private const val HUD_TEXT_W = 512
private const val HUD_TEXT_H = 68

private const val POLL_MS = 80L
private const val PROGRESS_STEPS = 6
private const val DECKS_PER_PAGE = 2

private const val DECK_DWELL_MS = 2500L
private const val PAGE_DWELL_MS = 2000L
private const val CONFIG_DWELL_MS = 2000L
private const val TIMER_OPEN_DWELL_MS = 2000L
private const val TIMER_PICK_DWELL_MS = 2000L

private val TIMER_OPTIONS = listOf(1, 3, 5, 8)

private enum class LauncherStage {
    SELECT_DECK,
    CONFIGURE_STUDY,
    PICK_TIMER,
}

private sealed interface TargetAction {
    data class PickDeck(val deckId: String) : TargetAction
    data object PrevPage : TargetAction
    data object NextPage : TargetAction
    data object CloseLauncher : TargetAction
    data object ToggleAudio : TargetAction
    data object ToggleMic : TargetAction
    data object OpenTimerPicker : TargetAction
    data class SelectTimerSeconds(val seconds: Int) : TargetAction
    data object BackToConfig : TargetAction
    data object BackToDecks : TargetAction
    data object StartStudy : TargetAction
}

private data class LauncherTarget(
    val key: String,
    val imageId: Int,
    val centerX: Float,
    val centerY: Float,
    val iconType: LauncherIconType,
    val shortLabel: String,
    val label: String,
    val subtitle: String,
    val dwellMs: Long,
    val action: TargetAction,
) {
    val left: Int get() = (centerX - TARGET_SIZE / 2f).roundToInt()
    val top: Int get() = (centerY - TARGET_SIZE / 2f).roundToInt()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassLauncherScreen(
    viewModel: StudyViewModel,
    isGlassConnected: Boolean,
    onRequestAudioPermission: () -> Unit,
    onCaptureScreenshot: () -> Unit,
    isCapturingScreenshot: Boolean,
    onStartStudy: (deckId: String) -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val scope = rememberCoroutineScope()
    val imuFlow = remember { MutableStateFlow<CommandManager.ImuData?>(null) }

    var stage by remember { mutableStateOf(LauncherStage.SELECT_DECK) }
    var pageIndex by remember { mutableIntStateOf(0) }
    var pickedDeckId by remember { mutableStateOf(state.selectedDeckId) }

    var aimX by remember { mutableFloatStateOf(CENTER_AIM_X) }
    var aimY by remember { mutableFloatStateOf(CENTER_AIM_Y) }
    var lockedIndex by remember { mutableIntStateOf(-1) }
    var latchedKey by remember { mutableStateOf<String?>(null) }
    var dwellElapsedMs by remember { mutableLongStateOf(0L) }
    var recenterRequested by remember { mutableStateOf(false) }
    var isLauncherFrozen by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var startedStudy by remember { mutableStateOf(false) }

    val decks = state.decks
    val totalPages = ((decks.size + DECKS_PER_PAGE - 1) / DECKS_PER_PAGE).coerceAtLeast(1)
    val safePage = pageIndex.coerceIn(0, totalPages - 1)
    val pickedDeck: StudyDeck? = decks.firstOrNull { it.id == pickedDeckId } ?: decks.firstOrNull()

    // 現在のステージ・ページ・設定に応じたターゲット一覧を動的構築
    val targets: List<LauncherTarget> = remember(
        stage,
        safePage,
        decks,
        pickedDeckId,
        state.audioEnabled,
        state.mode,
        state.timerSeconds,
    ) {
        when (stage) {
            LauncherStage.SELECT_DECK -> buildDeckPageTargets(decks, safePage, totalPages)
            LauncherStage.CONFIGURE_STUDY -> buildConfigTargets(
                audioEnabled = state.audioEnabled,
                isVoiceMode = state.mode == StudyMode.VOICE_ANSWER,
                timerSeconds = state.timerSeconds,
            )
            LauncherStage.PICK_TIMER -> buildTimerPickerTargets(currentSeconds = state.timerSeconds)
        }
    }

    // アイコン画像をキャッシュ生成（設定トグル時に該当アイコンだけすぐ再描画）
    val targetBitmaps: List<Pair<LauncherIconBitmap, LauncherIconBitmap>> = remember(targets) {
        targets.map { target ->
            LauncherIconRenderer.render(target.iconType, target.shortLabel, focused = false, size = TARGET_SIZE) to
                LauncherIconRenderer.render(target.iconType, target.shortLabel, focused = true, size = TARGET_SIZE)
        }
    }

    val targetsRef = remember { MutableStateFlow(targets) }
    val bitmapsRef = remember { MutableStateFlow(targetBitmaps) }
    val capturingRef = remember { MutableStateFlow(isCapturingScreenshot) }
    val frozenRef = remember { MutableStateFlow(isLauncherFrozen) }
    targetsRef.value = targets
    bitmapsRef.value = targetBitmaps
    capturingRef.value = isCapturingScreenshot
    frozenRef.value = isLauncherFrozen

    // 正面基準（初回と長押しリセット時のみ更新し、選択・遷移で首の正面がズレないように維持）
    val centerImuRef = remember { MutableStateFlow<CommandManager.ImuData?>(null) }

    fun resetSelectionAfterAction(latchKey: String? = null) {
        lockedIndex = -1
        latchedKey = latchKey
        dwellElapsedMs = 0L
    }

    // 画面構成が変わったときにグラスキャンバスを再描画するキー
    val screenVersionKey = remember(stage, safePage, state.audioEnabled, state.mode, state.timerSeconds) {
        "$stage|$safePage|${state.audioEnabled}|${state.mode}|${state.timerSeconds}"
    }

    fun executeTargetAction(target: LauncherTarget) {
        if (startedStudy) return
        val latestUi = viewModel.uiState.value
        val curTotalPages = ((latestUi.decks.size + DECKS_PER_PAGE - 1) / DECKS_PER_PAGE).coerceAtLeast(1)
        val curPage = pageIndex.coerceIn(0, curTotalPages - 1)

        when (val action = target.action) {
            is TargetAction.PickDeck -> {
                pickedDeckId = action.deckId
                viewModel.selectDeck(action.deckId)
                stage = LauncherStage.CONFIGURE_STUDY
                // 遷移先に同じ座標のボタンがあるため、一度外すまで誤爆しないよう現在位置相当を保護
                resetSelectionAfterAction(latchKey = if (target.imageId == 0) "cfg_audio" else "cfg_mic")
                statusNotice = "${target.label} を選択 → 設定へ"
            }

            TargetAction.PrevPage -> {
                val nextPage = (curPage - 1 + curTotalPages) % curTotalPages
                pageIndex = nextPage
                resetSelectionAfterAction(latchKey = target.key)
                statusNotice = "ページ ${nextPage + 1}/$curTotalPages へ移動"
            }

            TargetAction.NextPage -> {
                val nextPage = (curPage + 1) % curTotalPages
                pageIndex = nextPage
                resetSelectionAfterAction(latchKey = target.key)
                statusNotice = "ページ ${nextPage + 1}/$curTotalPages へ移動"
            }

            TargetAction.CloseLauncher -> {
                startedStudy = true
                viewModel.closeCanvas()
                onBack()
            }

            TargetAction.ToggleAudio -> {
                val next = !latestUi.audioEnabled
                viewModel.setAudioEnabled(next)
                resetSelectionAfterAction(latchKey = target.key)
                statusNotice = if (next) "読み上げを ON にしました" else "読み上げを OFF にしました"
            }

            TargetAction.ToggleMic -> {
                val nextMode = if (latestUi.mode == StudyMode.VOICE_ANSWER) {
                    StudyMode.AUTO_TIMER
                } else {
                    onRequestAudioPermission()
                    StudyMode.VOICE_ANSWER
                }
                viewModel.selectMode(nextMode)
                resetSelectionAfterAction(latchKey = target.key)
                statusNotice = if (nextMode == StudyMode.VOICE_ANSWER) "マイク音声回答 ON" else "マイク OFF（タイマー）"
            }

            TargetAction.OpenTimerPicker -> {
                stage = LauncherStage.PICK_TIMER
                resetSelectionAfterAction(latchKey = "timer_back")
                statusNotice = "解答時間を 1 / 3 / 5 / 8 秒から選択してください"
            }

            is TargetAction.SelectTimerSeconds -> {
                viewModel.selectTimerSeconds(action.seconds)
                stage = LauncherStage.CONFIGURE_STUDY
                val sameSpotKey = when (action.seconds) {
                    1 -> "cfg_audio"
                    3 -> "cfg_mic"
                    5 -> "cfg_back"
                    8 -> "cfg_start"
                    else -> "cfg_timer"
                }
                resetSelectionAfterAction(latchKey = sameSpotKey)
                statusNotice = "解答時間を ${action.seconds}秒 に設定しました"
            }

            TargetAction.BackToConfig -> {
                stage = LauncherStage.CONFIGURE_STUDY
                resetSelectionAfterAction(latchKey = "cfg_timer")
                statusNotice = "学習設定へ戻りました"
            }

            TargetAction.BackToDecks -> {
                stage = LauncherStage.SELECT_DECK
                resetSelectionAfterAction(latchKey = "page_prev")
                statusNotice = "科目選択へ戻りました"
            }

            TargetAction.StartStudy -> {
                val deckId = latestUi.decks.firstOrNull { it.id == pickedDeckId }?.id
                    ?: latestUi.decks.firstOrNull()?.id
                    ?: return
                startedStudy = true
                if (latestUi.mode == StudyMode.VOICE_ANSWER) {
                    onRequestAudioPermission()
                }
                viewModel.closeCanvas()
                onStartStudy(deckId)
            }
        }
    }

    val latestExecuteAction by rememberUpdatedState(::executeTargetAction)

    DisposableEffect(viewModel) {
        val imuJob = scope.launch {
            viewModel.imuEvents.collect { imuFlow.value = it }
        }
        val gestureJob = scope.launch {
            viewModel.gestureEvents.collect { gesture ->
                when (gesture) {
                    GestureType.SINGLE_TAP -> {
                        if (!frozenRef.value) {
                            val currentTargets = targetsRef.value
                            val t = currentTargets.getOrNull(lockedIndex)
                            if (t != null) latestExecuteAction(t)
                        }
                    }

                    GestureType.HOLD -> {
                        if (!frozenRef.value) {
                            recenterRequested = true
                            statusNotice = "長押し: 照準を正面リセット"
                        }
                    }

                    GestureType.DOUBLE_TAP -> {
                        val nextFrozen = !frozenRef.value
                        isLauncherFrozen = nextFrozen
                        frozenRef.value = nextFrozen
                        dwellElapsedMs = 0L
                        statusNotice = if (nextFrozen) {
                            "2回押し: ランチャー一時停止（2回押しで再開）"
                        } else {
                            recenterRequested = true
                            "2回押し: ランチャー再開"
                        }
                        if (nextFrozen) {
                            viewModel.sendCanvasElements(
                                listOf(
                                    frozenHudElement(),
                                    reticleElement(aimX, aimY),
                                ),
                            )
                        }
                    }
                }
            }
        }
        onDispose {
            imuJob.cancel()
            gestureJob.cancel()
            if (!startedStudy) {
                viewModel.closeCanvas()
            }
        }
    }

    // ステージ・ページ・設定が変わるたびにグラスキャンバスを綺麗に再描画（正面基準は維持）
    LaunchedEffect(isGlassConnected, screenVersionKey) {
        if (!isGlassConnected || startedStudy) return@LaunchedEffect

        val curTargets = targetsRef.value
        val curBitmaps = bitmapsRef.value

        var center = centerImuRef.value ?: imuFlow.value
        var waitCount = 0
        while (center == null && waitCount < 15 && isActive) {
            delay(40L)
            center = imuFlow.value
            waitCount++
        }
        if (centerImuRef.value == null && center != null) {
            centerImuRef.value = center
        }

        val initialLocked = findLockedTargetIndex(curTargets, aimX, aimY, -1)
        lockedIndex = initialLocked
        dwellElapsedMs = 0L

        viewModel.sendCanvas(
            listOf(
                buildHudElement(
                    stage = stage,
                    pageNumber = safePage + 1,
                    totalPages = totalPages,
                    pickedDeck = pickedDeck,
                    audioEnabled = state.audioEnabled,
                    isVoiceMode = state.mode == StudyMode.VOICE_ANSWER,
                    timerSeconds = state.timerSeconds,
                    target = curTargets.getOrNull(initialLocked),
                    elapsedMs = 0L,
                    isLatched = curTargets.getOrNull(initialLocked)?.key == latchedKey,
                ),
                reticleElement(aimX, aimY),
            ),
        )
        curTargets.forEachIndexed { idx, target ->
            val bmp = if (idx == initialLocked) curBitmaps[idx].second else curBitmaps[idx].first
            viewModel.sendCanvasImage(
                id = target.imageId,
                x = target.left,
                y = target.top,
                width = TARGET_SIZE,
                height = TARGET_SIZE,
                grayscale = bmp.pixels,
            )
        }
    }

    // 連続 IMU 照準ループ＆2〜2.5秒ロックオン決定
    LaunchedEffect(isGlassConnected) {
        if (!isGlassConnected) return@LaunchedEffect

        var lastSentReticleX = aimX.roundToInt()
        var lastSentReticleY = aimY.roundToInt()
        var lastSentStep = -1

        while (isActive && !startedStudy) {
            delay(POLL_MS)
            // スクショ撮影中・一時停止中（2回押し）は照準追従とロックオンを止める
            if (capturingRef.value || frozenRef.value) continue

            val data = imuFlow.value
            val latestUi = viewModel.uiState.value
            val curTotalPages = ((latestUi.decks.size + DECKS_PER_PAGE - 1) / DECKS_PER_PAGE).coerceAtLeast(1)
            val curPageNumber = pageIndex.coerceIn(0, curTotalPages - 1) + 1
            val curPickedDeck = latestUi.decks.firstOrNull { it.id == pickedDeckId } ?: latestUi.decks.firstOrNull()
            var center = centerImuRef.value
            if (center == null && data != null) {
                center = data
                centerImuRef.value = data
            }

            val curTargets = targetsRef.value
            val curBitmaps = bitmapsRef.value

            if (recenterRequested) {
                recenterRequested = false
                if (data != null) {
                    center = data
                    centerImuRef.value = data
                }
                val prevLocked = lockedIndex
                lockedIndex = -1
                latchedKey = null
                aimX = CENTER_AIM_X
                aimY = CENTER_AIM_Y
                dwellElapsedMs = 0L
                lastSentStep = -1
                lastSentReticleX = aimX.roundToInt()
                lastSentReticleY = aimY.roundToInt()

                if (prevLocked in curTargets.indices) {
                    val prevTarget = curTargets[prevLocked]
                    viewModel.sendCanvasImage(
                        id = prevTarget.imageId,
                        x = prevTarget.left,
                        y = prevTarget.top,
                        width = TARGET_SIZE,
                        height = TARGET_SIZE,
                        grayscale = curBitmaps[prevLocked].first.pixels,
                    )
                }
                viewModel.sendCanvasElements(
                    listOf(
                        recenterHudElement(),
                        reticleElement(aimX, aimY),
                    ),
                )
                continue
            }

            if (data != null && center != null) {
                val yawDelta = ImuGestureDetector.normalizeDeltaDegrees(data.yawDegrees - center.yawDegrees)
                val pitchDelta = data.pitchDegrees - center.pitchDegrees

                val nextX = (CENTER_AIM_X - (yawDelta / YAW_RANGE_DEG) * 205f).coerceIn(AIM_MIN_X, AIM_MAX_X)
                val nextY = (CENTER_AIM_Y + (pitchDelta / PITCH_RANGE_DEG) * 110f).coerceIn(AIM_MIN_Y, AIM_MAX_Y)
                aimX = nextX
                aimY = nextY

                val nextLocked = findLockedTargetIndex(curTargets, nextX, nextY, lockedIndex)
                val nextTarget = curTargets.getOrNull(nextLocked)

                // 照準を別の場所へ外したらラッチ解除（連続トグル防止をリセット）
                if (latchedKey != null && nextTarget?.key != latchedKey) {
                    latchedKey = null
                }

                if (nextLocked != lockedIndex) {
                    val prev = lockedIndex
                    lockedIndex = nextLocked
                    dwellElapsedMs = 0L
                    lastSentStep = 0
                    statusNotice = null

                    if (prev in curTargets.indices) {
                        val prevTarget = curTargets[prev]
                        viewModel.sendCanvasImage(
                            id = prevTarget.imageId,
                            x = prevTarget.left,
                            y = prevTarget.top,
                            width = TARGET_SIZE,
                            height = TARGET_SIZE,
                            grayscale = curBitmaps[prev].first.pixels,
                        )
                    }
                    if (nextLocked in curTargets.indices) {
                        val newTarget = curTargets[nextLocked]
                        viewModel.sendCanvasImage(
                            id = newTarget.imageId,
                            x = newTarget.left,
                            y = newTarget.top,
                            width = TARGET_SIZE,
                            height = TARGET_SIZE,
                            grayscale = curBitmaps[nextLocked].second.pixels,
                        )
                    }

                    lastSentReticleX = nextX.roundToInt()
                    lastSentReticleY = nextY.roundToInt()
                    viewModel.sendCanvasElements(
                        listOf(
                            buildHudElement(
                                stage = stage,
                                pageNumber = curPageNumber,
                                totalPages = curTotalPages,
                                pickedDeck = curPickedDeck,
                                audioEnabled = latestUi.audioEnabled,
                                isVoiceMode = latestUi.mode == StudyMode.VOICE_ANSWER,
                                timerSeconds = latestUi.timerSeconds,
                                target = nextTarget,
                                elapsedMs = 0L,
                                isLatched = nextTarget?.key == latchedKey,
                            ),
                            reticleElement(nextX, nextY),
                        ),
                    )
                    continue
                } else {
                    val rx = nextX.roundToInt()
                    val ry = nextY.roundToInt()
                    val movedEnough =
                        abs(rx - lastSentReticleX) >= RETICLE_MOVE_THRESHOLD_PX ||
                            abs(ry - lastSentReticleY) >= RETICLE_MOVE_THRESHOLD_PX
                    if (movedEnough) {
                        lastSentReticleX = rx
                        lastSentReticleY = ry
                        viewModel.sendCanvasElements(listOf(reticleElement(nextX, nextY)))
                    }
                }
            }

            // ロックオン中の注視カウント進行（ラッチ済みターゲットは一度外すまで再発火しない）
            val activeTarget = curTargets.getOrNull(lockedIndex)
            if (activeTarget != null && activeTarget.key != latchedKey) {
                val targetMs = activeTarget.dwellMs
                dwellElapsedMs = (dwellElapsedMs + POLL_MS).coerceAtMost(targetMs)
                val step = ((dwellElapsedMs * PROGRESS_STEPS) / targetMs).toInt().coerceIn(0, PROGRESS_STEPS)
                if (step != lastSentStep) {
                    lastSentStep = step
                    viewModel.sendCanvasElements(
                        listOf(
                            buildHudElement(
                                stage = stage,
                                pageNumber = curPageNumber,
                                totalPages = curTotalPages,
                                pickedDeck = curPickedDeck,
                                audioEnabled = latestUi.audioEnabled,
                                isVoiceMode = latestUi.mode == StudyMode.VOICE_ANSWER,
                                timerSeconds = latestUi.timerSeconds,
                                target = activeTarget,
                                elapsedMs = dwellElapsedMs,
                                isLatched = false,
                            ),
                        ),
                    )
                }
                if (dwellElapsedMs >= targetMs) {
                    latestExecuteAction(activeTarget)
                    lastSentStep = -1
                }
            } else if (dwellElapsedMs != 0L) {
                dwellElapsedMs = 0L
                lastSentStep = -1
            }
        }
    }

    val currentTarget = targets.getOrNull(lockedIndex)
    val currentDwellLimit = currentTarget?.dwellMs ?: DECK_DWELL_MS
    val progress = (dwellElapsedMs.toFloat() / currentDwellLimit.toFloat()).coerceIn(0f, 1f)
    val neonGreen = Color(0xFF69F0AE)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (stage) {
                            LauncherStage.SELECT_DECK -> "科目ランチャー (PAGE ${safePage + 1}/$totalPages)"
                            LauncherStage.CONFIGURE_STUDY -> "学習設定: ${pickedDeck?.title?.take(10).orEmpty()}"
                            LauncherStage.PICK_TIMER -> "解答時間を選択（現在 ${state.timerSeconds}秒）"
                        },
                    )
                },
                actions = {
                    if (isGlassConnected) {
                        TextButton(
                            onClick = onCaptureScreenshot,
                            enabled = !isCapturingScreenshot,
                        ) {
                            Text(if (isCapturingScreenshot) "撮影中" else "スクショ")
                        }
                    }
                    TextButton(
                        onClick = {
                            when (stage) {
                                LauncherStage.PICK_TIMER -> {
                                    stage = LauncherStage.CONFIGURE_STUDY
                                    lockedIndex = -1
                                    latchedKey = null
                                    dwellElapsedMs = 0L
                                }

                                LauncherStage.CONFIGURE_STUDY -> {
                                    stage = LauncherStage.SELECT_DECK
                                    lockedIndex = -1
                                    latchedKey = null
                                    dwellElapsedMs = 0L
                                }

                                LauncherStage.SELECT_DECK -> {
                                    viewModel.closeCanvas()
                                    onBack()
                                }
                            }
                        },
                    ) {
                        Text(
                            when (stage) {
                                LauncherStage.PICK_TIMER -> "設定へ"
                                LauncherStage.CONFIGURE_STUDY -> "科目へ"
                                LauncherStage.SELECT_DECK -> "閉じる"
                            },
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = when (stage) {
                    LauncherStage.SELECT_DECK ->
                        "首を動かして照準 [+] で科目を選択（左右の < > に 2 秒合わせるとページ移動 / 長押し: 照準リセット）。"
                    LauncherStage.CONFIGURE_STUDY ->
                        "読み上げ・マイクを切替、タイマーに合わせると 1/3/5/8秒 の選択画面が開きます。右下の ▶ 開始 でスタート！"
                    LauncherStage.PICK_TIMER ->
                        "1秒・3秒・5秒・8秒 のいずれかに照準 [+] を 2 秒合わせて選択（タップでも即決定）。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // 現在の学習設定サマリー
            Text(
                text = "現在設定: 読上=${if (state.audioEnabled) "ON" else "OFF"} / マイク=${if (state.mode == StudyMode.VOICE_ANSWER) "ON" else "OFF"} / 解答時間=${state.timerSeconds}秒",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )

            // 2D FPS 照準プレビュー（スマホ上でもタップで即操作可）
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(CANVAS_WIDTH / CANVAS_HEIGHT)
                    .background(Color(0xFF070C0A), RoundedCornerShape(12.dp))
                    .border(1.dp, neonGreen.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
            ) {
                val scaleX = constraints.maxWidth / CANVAS_WIDTH
                val scaleY = constraints.maxHeight / CANVAS_HEIGHT

                targets.forEachIndexed { idx, target ->
                    val bmp = if (idx == lockedIndex) targetBitmaps[idx].second else targetBitmaps[idx].first
                    val sizeDp = (TARGET_SIZE * (maxWidth.value / CANVAS_WIDTH)).dp
                    Image(
                        bitmap = bmp.preview,
                        contentDescription = target.label,
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    x = (target.left * scaleX).roundToInt(),
                                    y = (target.top * scaleY).roundToInt(),
                                )
                            }
                            .size(sizeDp)
                            .clickable {
                                aimX = target.centerX
                                aimY = target.centerY
                                lockedIndex = idx
                                executeTargetAction(target)
                            },
                    )
                }

                // 動く [+] 照準（常時固定）
                Box(
                    modifier = Modifier.offset {
                        IntOffset(
                            x = ((aimX - 20f) * scaleX).roundToInt(),
                            y = ((aimY - 12f) * scaleY).roundToInt(),
                        )
                    },
                ) {
                    Text(
                        text = RETICLE_TEXT,
                        color = neonGreen,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                    )
                }

                Text(
                    text = when {
                        isLauncherFrozen -> "⏸ ランチャー一時停止中（2回押しで再開）"
                        currentTarget != null -> "LOCK: ${currentTarget.label}"
                        stage == LauncherStage.SELECT_DECK -> "PAGE ${safePage + 1}/$totalPages  |  的に [+] を合わせる"
                        stage == LauncherStage.PICK_TIMER -> "解答時間を選択: 1秒 / 3秒 / 5秒 / 8秒"
                        else -> "${pickedDeck?.title.orEmpty()}  |  設定して ▶開始"
                    },
                    color = if (isLauncherFrozen) Color(0xFFFFB74D) else neonGreen,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp),
                )
            }

            HorizontalDivider()

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = currentTarget?.label ?: when (stage) {
                        LauncherStage.SELECT_DECK -> "科目を選択してください（全${decks.size}科目）"
                        LauncherStage.PICK_TIMER -> "1秒 / 3秒 / 5秒 / 8秒 から選んでください"
                        LauncherStage.CONFIGURE_STUDY -> "設定を調整して「開始」を狙ってください"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (currentTarget != null && currentTarget.key != latchedKey) {
                        val remainSec = ((currentTarget.dwellMs - dwellElapsedMs).coerceAtLeast(0L)) / 1000f
                        String.format(Locale.US, "%s  |  あと %.1f 秒", currentTarget.subtitle, remainSec)
                    } else if (currentTarget != null) {
                        "切替済み（照準を一度外すと再切替できます）"
                    } else {
                        "スマホのアイコンをタップして即決定もできます"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                )
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { currentTarget?.let { executeTargetAction(it) } },
                    enabled = currentTarget != null,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("今すぐ決定")
                }
                OutlinedButton(
                    onClick = {
                        recenterRequested = true
                        statusNotice = "スマホ操作: 照準を正面リセット"
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("照準リセット")
                }
            }

            statusNotice?.let { notice ->
                Text(
                    text = notice,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
            }

            OutlinedButton(
                onClick = {
                    viewModel.closeCanvas()
                    onBack()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("コントローラ画面へ")
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun buildDeckPageTargets(
    decks: List<StudyDeck>,
    pageIndex: Int,
    totalPages: Int,
): List<LauncherTarget> {
    val result = mutableListOf<LauncherTarget>()
    val start = pageIndex * DECKS_PER_PAGE
    val pageDecks = decks.drop(start).take(DECKS_PER_PAGE)
    val topXs = listOf(112f, 288f)

    // 上段左・中: 科目 2 つ
    pageDecks.forEachIndexed { idx, deck ->
        result += LauncherTarget(
            key = "deck_${deck.id}",
            imageId = idx,
            centerX = topXs[idx],
            centerY = 58f,
            iconType = LauncherIconRenderer.iconTypeForDeck(deck.id),
            shortLabel = LauncherIconRenderer.shortLabelForDeck(deck.id, deck.title),
            label = deck.title,
            subtitle = deck.description,
            dwellMs = DECK_DWELL_MS,
            action = TargetAction.PickDeck(deck.id),
        )
    }

    // 上段右: 常設の「閉じる」
    result += LauncherTarget(
        key = "launcher_close",
        imageId = 2,
        centerX = 464f,
        centerY = 58f,
        iconType = LauncherIconType.CLOSE,
        shortLabel = "閉じる",
        label = "ランチャーを閉じる",
        subtitle = "2秒合わせでコントローラへ戻る",
        dwellMs = PAGE_DWELL_MS,
        action = TargetAction.CloseLauncher,
    )

    // 下段左右: 循環ページ送り (< / >)
    if (totalPages > 1) {
        val prevPageNum = ((pageIndex - 1 + totalPages) % totalPages) + 1
        val nextPageNum = ((pageIndex + 1) % totalPages) + 1

        result += LauncherTarget(
            key = "page_prev",
            imageId = 3,
            centerX = 88f,
            centerY = 160f,
            iconType = LauncherIconType.PREV_PAGE,
            shortLabel = "前へ",
            label = "前のページ ($prevPageNum/$totalPages)",
            subtitle = "2秒合わせで移動（端で循環）",
            dwellMs = PAGE_DWELL_MS,
            action = TargetAction.PrevPage,
        )

        result += LauncherTarget(
            key = "page_next",
            imageId = 4,
            centerX = 488f,
            centerY = 160f,
            iconType = LauncherIconType.NEXT_PAGE,
            shortLabel = "次へ",
            label = "次のページ ($nextPageNum/$totalPages)",
            subtitle = "2秒合わせで移動（端で循環）",
            dwellMs = PAGE_DWELL_MS,
            action = TargetAction.NextPage,
        )
    }

    return result
}

private fun buildConfigTargets(
    audioEnabled: Boolean,
    isVoiceMode: Boolean,
    timerSeconds: Int,
): List<LauncherTarget> = listOf(
    LauncherTarget(
        key = "cfg_audio",
        imageId = 0,
        centerX = 112f,
        centerY = 58f,
        iconType = if (audioEnabled) LauncherIconType.SPEAKER_ON else LauncherIconType.SPEAKER_OFF,
        shortLabel = if (audioEnabled) "読上ON" else "読上OFF",
        label = if (audioEnabled) "読み上げ: ON → OFF" else "読み上げ: OFF → ON",
        subtitle = "スマホ/イヤホン読み上げ切替",
        dwellMs = CONFIG_DWELL_MS,
        action = TargetAction.ToggleAudio,
    ),
    LauncherTarget(
        key = "cfg_mic",
        imageId = 1,
        centerX = 288f,
        centerY = 58f,
        iconType = if (isVoiceMode) LauncherIconType.MIC_ON else LauncherIconType.MIC_OFF,
        shortLabel = if (isVoiceMode) "マイクON" else "マイクOFF",
        label = if (isVoiceMode) "マイク回答: ON → OFF" else "マイク回答: OFF → ON",
        subtitle = "声で答えるモードを切替",
        dwellMs = CONFIG_DWELL_MS,
        action = TargetAction.ToggleMic,
    ),
    LauncherTarget(
        key = "cfg_timer",
        imageId = 2,
        centerX = 464f,
        centerY = 58f,
        iconType = LauncherIconType.TIMER,
        shortLabel = "${timerSeconds}秒▼",
        label = "解答時間: 現在 ${timerSeconds}秒（選択を開く）",
        subtitle = "1秒 / 3秒 / 5秒 / 8秒 の選択メニューを開く",
        dwellMs = TIMER_OPEN_DWELL_MS,
        action = TargetAction.OpenTimerPicker,
    ),
    LauncherTarget(
        key = "cfg_back",
        imageId = 3,
        centerX = 112f,
        centerY = 160f,
        iconType = LauncherIconType.BACK_ARROW,
        shortLabel = "科目へ",
        label = "科目選択へ戻る",
        subtitle = "別の科目を選び直す",
        dwellMs = CONFIG_DWELL_MS,
        action = TargetAction.BackToDecks,
    ),
    LauncherTarget(
        key = "cfg_start",
        imageId = 4,
        centerX = 464f,
        centerY = 160f,
        iconType = LauncherIconType.START_PLAY,
        shortLabel = "開始",
        label = "この設定で学習スタート！",
        subtitle = "2秒合わせで開始",
        dwellMs = CONFIG_DWELL_MS,
        action = TargetAction.StartStudy,
    ),
)

private fun buildTimerPickerTargets(currentSeconds: Int): List<LauncherTarget> {
    val coords = listOf(
        112f to 58f,   // 1秒（左上）
        288f to 58f,   // 3秒（中上）
        112f to 160f,  // 5秒（左下）
        464f to 160f,  // 8秒（右下）
    )
    val result = mutableListOf<LauncherTarget>()
    TIMER_OPTIONS.forEachIndexed { idx, sec ->
        val (cx, cy) = coords[idx]
        val isSelected = sec == currentSeconds
        result += LauncherTarget(
            key = "timer_$sec",
            imageId = idx,
            centerX = cx,
            centerY = cy,
            iconType = LauncherIconType.TIMER,
            shortLabel = if (isSelected) "${sec}秒★" else "${sec}秒",
            label = if (isSelected) "${sec}秒（現在選択中）" else "解答時間を ${sec}秒 にする",
            subtitle = "2秒合わせで決定して設定へ戻る",
            dwellMs = TIMER_PICK_DWELL_MS,
            action = TargetAction.SelectTimerSeconds(sec),
        )
    }
    // 元のタイマー位置（右上）を「戻る」にして開いた直後の誤爆を防止
    result += LauncherTarget(
        key = "timer_back",
        imageId = 4,
        centerX = 464f,
        centerY = 58f,
        iconType = LauncherIconType.BACK_ARROW,
        shortLabel = "戻る",
        label = "変更せず設定へ戻る",
        subtitle = "学習設定画面に戻る",
        dwellMs = TIMER_PICK_DWELL_MS,
        action = TargetAction.BackToConfig,
    )
    return result
}

private fun findLockedTargetIndex(
    targets: List<LauncherTarget>,
    x: Float,
    y: Float,
    currentLocked: Int,
): Int {
    if (currentLocked in targets.indices) {
        val current = targets[currentLocked]
        if (hypot(x - current.centerX, y - current.centerY) <= LOCK_KEEP_RADIUS_PX) {
            return currentLocked
        }
    }
    var bestIdx = -1
    var bestDist = LOCK_ENTER_RADIUS_PX
    targets.forEachIndexed { idx, target ->
        val dist = hypot(x - target.centerX, y - target.centerY)
        if (dist <= bestDist) {
            bestDist = dist
            bestIdx = idx
        }
    }
    return bestIdx
}

private fun reticleElement(aimX: Float, aimY: Float): CommandManager.CanvasElement {
    val x = (aimX - RETICLE_W / 2f).roundToInt().coerceIn(0, (CANVAS_WIDTH - RETICLE_W).toInt())
    val y = (aimY - RETICLE_H / 2f).roundToInt().coerceIn(0, (HUD_TEXT_Y - RETICLE_H).coerceAtLeast(0))
    return CommandManager.CanvasElement(
        id = RETICLE_ELEMENT_ID,
        x = x,
        y = y,
        width = RETICLE_W,
        height = RETICLE_H,
        text = RETICLE_TEXT,
    )
}

private fun buildHudElement(
    stage: LauncherStage,
    pageNumber: Int,
    totalPages: Int,
    pickedDeck: StudyDeck?,
    audioEnabled: Boolean,
    isVoiceMode: Boolean,
    timerSeconds: Int,
    target: LauncherTarget?,
    elapsedMs: Long,
    isLatched: Boolean,
): CommandManager.CanvasElement {
    val text = when {
        target != null && isLatched -> {
            "${target.label}\n切替完了！（照準を外して次へ）"
        }

        target != null -> {
            val filled = ((elapsedMs * PROGRESS_STEPS) / target.dwellMs).toInt().coerceIn(0, PROGRESS_STEPS)
            val bar = "■".repeat(filled) + "□".repeat(PROGRESS_STEPS - filled)
            val remainSec = ceil((target.dwellMs - elapsedMs).coerceAtLeast(0L) / 1000.0).toInt()
            val line2 = if (remainSec <= 0) "決定！" else "[$bar] あと${remainSec}秒"
            "${target.label}\n$line2"
        }

        stage == LauncherStage.SELECT_DECK -> {
            "科目を選択 (PAGE $pageNumber/$totalPages)\n左右の < > で移動 / 長押し:正面"
        }

        stage == LauncherStage.PICK_TIMER -> {
            "解答時間を選択 (現在 ${timerSeconds}秒)\n1秒 / 3秒 / 5秒 / 8秒 に [+] を合わせる"
        }

        else -> {
            val a = if (audioEnabled) "ON" else "OFF"
            val m = if (isVoiceMode) "ON" else "OFF"
            val title = pickedDeck?.title?.take(12).orEmpty()
            "$title | 読:$a ﾏｲｸ:$m ${timerSeconds}s\n設定して右下の「開始」へ"
        }
    }

    return CommandManager.CanvasElement(
        id = 0,
        x = HUD_TEXT_X,
        y = HUD_TEXT_Y,
        width = HUD_TEXT_W,
        height = HUD_TEXT_H,
        text = text,
    )
}

private fun recenterHudElement() = CommandManager.CanvasElement(
    id = 0,
    x = HUD_TEXT_X,
    y = HUD_TEXT_Y,
    width = HUD_TEXT_W,
    height = HUD_TEXT_H,
    text = "照準を正面にリセットしました\n的に [+] を合わせてください",
)

private fun frozenHudElement() = CommandManager.CanvasElement(
    id = 0,
    x = HUD_TEXT_X,
    y = HUD_TEXT_Y,
    width = HUD_TEXT_W,
    height = HUD_TEXT_H,
    text = "[ランチャー一時停止中]\n2回押しで再開します",
)
