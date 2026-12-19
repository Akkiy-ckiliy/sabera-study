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
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.example.saberastudy.sabera.ImuGestureDetector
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

// キャンバス全体 576x360 のうち下端見切れ防止で y <= 292 を使用
private const val CANVAS_WIDTH = 576f
private const val CANVAS_HEIGHT = 296f

private const val TARGET_SIZE = 88

// 照準レティクル（FPS クロスヘア）の設定
private const val RETICLE_ELEMENT_ID = 1
private const val RETICLE_W = 64
private const val RETICLE_H = 36
private const val RETICLE_MOVE_THRESHOLD_PX = 6

// 初期照準位置（下段中央の空白スペースのど真ん中）
private const val CENTER_AIM_X = 288f
private const val CENTER_AIM_Y = 160f

// 頭の回転角度 → 画面移動量のスケール（端でピタッと止まる）
private const val YAW_RANGE_DEG = 24f    // 左右 ±24° で端のターゲットへ到達
private const val PITCH_RANGE_DEG = 15f  // 上下 ±15° で上段ターゲットへ到達
private const val AIM_MIN_X = 56f
private const val AIM_MAX_X = 520f
private const val AIM_MIN_Y = 34f
private const val AIM_MAX_Y = 196f

// ロックオン当たり判定（エイムアシスト付きヒステリシス）
private const val LOCK_ENTER_RADIUS_PX = 62f
private const val LOCK_KEEP_RADIUS_PX = 76f

// 下部 HUD テキスト（見切れ防止 y <= 292）
private const val HUD_TEXT_X = 36
private const val HUD_TEXT_Y = 224
private const val HUD_TEXT_W = 504
private const val HUD_TEXT_H = 68

private const val POLL_MS = 80L
private const val PROGRESS_STEPS = 6

sealed interface LauncherAction {
    data class StartDeck(val deckId: String) : LauncherAction
    data object CloseLauncher : LauncherAction
}

private data class AimTarget(
    val imageId: Int,
    val centerX: Float,
    val centerY: Float,
    val iconType: LauncherIconType,
    val shortLabel: String,
    val label: String,
    val subtitle: String,
    val action: LauncherAction,
) {
    val left: Int get() = (centerX - TARGET_SIZE / 2f).roundToInt()
    val top: Int get() = (centerY - TARGET_SIZE / 2f).roundToInt()
}

// 5 つのターゲットを周囲に配置し、下段中央 (288, 160) を初期エイム位置として空ける
private val aimTargets = listOf(
    AimTarget(
        imageId = 0,
        centerX = 112f,
        centerY = 58f,
        iconType = LauncherIconType.GLASSES,
        shortLabel = "XR",
        label = "SABERA・XR 豆知識",
        subtitle = "体験会デモ向け（8問）",
        action = LauncherAction.StartDeck("sabera_demo"),
    ),
    AimTarget(
        imageId = 1,
        centerX = 288f,
        centerY = 58f,
        iconType = LauncherIconType.ENGLISH,
        shortLabel = "英単語",
        label = "英単語（大学・TOEIC）",
        subtitle = "スキマ時間暗記（10問）",
        action = LauncherAction.StartDeck("english_basic"),
    ),
    AimTarget(
        imageId = 2,
        centerX = 464f,
        centerY = 58f,
        iconType = LauncherIconType.TORII,
        shortLabel = "日本史",
        label = "日本史 一問一答",
        subtitle = "年号・歴史用語（10問）",
        action = LauncherAction.StartDeck("jp_history"),
    ),
    AimTarget(
        imageId = 3,
        centerX = 112f,
        centerY = 160f,
        iconType = LauncherIconType.CODE,
        shortLabel = "IT用語",
        label = "IT・CS 基礎用語",
        subtitle = "基本情報・開発用語（10問）",
        action = LauncherAction.StartDeck("it_terms"),
    ),
    AimTarget(
        imageId = 4,
        centerX = 464f,
        centerY = 160f,
        iconType = LauncherIconType.CLOSE,
        shortLabel = "閉じる",
        label = "ランチャーを閉じる",
        subtitle = "メイン画面へ戻る",
        action = LauncherAction.CloseLauncher,
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassLauncherScreen(
    viewModel: StudyViewModel,
    isGlassConnected: Boolean,
    onAction: (LauncherAction) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val imuFlow = remember { MutableStateFlow<CommandManager.ImuData?>(null) }

    val targetBitmaps = remember {
        aimTargets.map { target ->
            LauncherIconRenderer.render(target.iconType, target.shortLabel, focused = false, size = TARGET_SIZE) to
                LauncherIconRenderer.render(target.iconType, target.shortLabel, focused = true, size = TARGET_SIZE)
        }
    }

    var aimX by remember { mutableFloatStateOf(CENTER_AIM_X) }
    var aimY by remember { mutableFloatStateOf(CENTER_AIM_Y) }
    var lockedIndex by remember { mutableIntStateOf(-1) } // -1 = ロックなし（中央空きエリア等）
    var dwellTargetSeconds by remember { mutableIntStateOf(3) }
    var dwellElapsedMs by remember { mutableLongStateOf(0L) }
    var recenterRequested by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var triggered by remember { mutableStateOf(false) }

    fun triggerSelection(index: Int) {
        if (triggered) return
        val target = aimTargets.getOrNull(index) ?: return
        triggered = true
        viewModel.closeCanvas()
        onAction(target.action)
    }

    DisposableEffect(viewModel) {
        val imuJob = scope.launch {
            viewModel.imuEvents.collect { imuFlow.value = it }
        }
        val gestureJob = scope.launch {
            viewModel.gestureEvents.collect { gesture ->
                when (gesture) {
                    GestureType.SINGLE_TAP -> if (lockedIndex >= 0) triggerSelection(lockedIndex)
                    GestureType.HOLD -> {
                        recenterRequested = true
                        statusNotice = "長押し: 照準を正面リセット"
                    }
                    GestureType.DOUBLE_TAP -> Unit
                }
            }
        }
        onDispose {
            imuJob.cancel()
            gestureJob.cancel()
            if (!triggered) {
                viewModel.closeCanvas()
            }
        }
    }

    LaunchedEffect(isGlassConnected) {
        if (!isGlassConnected) return@LaunchedEffect

        var center = imuFlow.value
        var waitCount = 0
        while (center == null && waitCount < 20 && isActive) {
            delay(50L)
            center = imuFlow.value
            waitCount++
        }

        aimX = CENTER_AIM_X
        aimY = CENTER_AIM_Y
        lockedIndex = -1
        dwellElapsedMs = 0L

        var lastSentReticleX = aimX.roundToInt()
        var lastSentReticleY = aimY.roundToInt()
        var lastSentLocked = false
        var lastSentStep = -1

        // 初期描画: HUD テキスト + 中央クロスヘア + 5 ターゲット画像
        viewModel.sendCanvas(
            listOf(
                hudElement(target = null, elapsedMs = 0L, targetMs = dwellTargetSeconds * 1000L),
                reticleElement(aimX, aimY, locked = false),
            ),
        )
        aimTargets.forEachIndexed { idx, target ->
            viewModel.sendCanvasImage(
                id = target.imageId,
                x = target.left,
                y = target.top,
                width = TARGET_SIZE,
                height = TARGET_SIZE,
                grayscale = targetBitmaps[idx].first.pixels,
            )
        }

        while (isActive && !triggered) {
            delay(POLL_MS)
            val data = imuFlow.value
            if (center == null && data != null) {
                center = data
            }

            // 長押し or スマホボタンによる即時照準リセット
            if (recenterRequested) {
                recenterRequested = false
                if (data != null) center = data
                val prevLocked = lockedIndex
                lockedIndex = -1
                aimX = CENTER_AIM_X
                aimY = CENTER_AIM_Y
                dwellElapsedMs = 0L
                lastSentStep = -1
                lastSentReticleX = aimX.roundToInt()
                lastSentReticleY = aimY.roundToInt()
                lastSentLocked = false

                if (prevLocked >= 0) {
                    val prevTarget = aimTargets[prevLocked]
                    viewModel.sendCanvasImage(
                        id = prevTarget.imageId,
                        x = prevTarget.left,
                        y = prevTarget.top,
                        width = TARGET_SIZE,
                        height = TARGET_SIZE,
                        grayscale = targetBitmaps[prevLocked].first.pixels,
                    )
                }
                viewModel.sendCanvasElements(
                    listOf(
                        recenterHudElement(),
                        reticleElement(aimX, aimY, locked = false),
                    ),
                )
                continue
            }

            if (data != null && center != null) {
                // Yaw(左右) と Pitch(上下: 上向きが負) をそのまま 2D 照準座標へマッピング（端はクランプ）
                val yawDelta = ImuGestureDetector.normalizeDeltaDegrees(data.yawDegrees - center.yawDegrees)
                val pitchDelta = data.pitchDegrees - center.pitchDegrees

                val nextX = (CENTER_AIM_X - (yawDelta / YAW_RANGE_DEG) * 190f).coerceIn(AIM_MIN_X, AIM_MAX_X)
                val nextY = (CENTER_AIM_Y + (pitchDelta / PITCH_RANGE_DEG) * 110f).coerceIn(AIM_MIN_Y, AIM_MAX_Y)
                aimX = nextX
                aimY = nextY

                val nextLocked = findLockedTargetIndex(nextX, nextY, lockedIndex)
                val isLockedNow = nextLocked >= 0

                if (nextLocked != lockedIndex) {
                    val prev = lockedIndex
                    lockedIndex = nextLocked
                    dwellElapsedMs = 0L
                    lastSentStep = 0
                    statusNotice = null

                    if (prev >= 0) {
                        val prevTarget = aimTargets[prev]
                        viewModel.sendCanvasImage(
                            id = prevTarget.imageId,
                            x = prevTarget.left,
                            y = prevTarget.top,
                            width = TARGET_SIZE,
                            height = TARGET_SIZE,
                            grayscale = targetBitmaps[prev].first.pixels,
                        )
                    }
                    if (nextLocked >= 0) {
                        val newTarget = aimTargets[nextLocked]
                        viewModel.sendCanvasImage(
                            id = newTarget.imageId,
                            x = newTarget.left,
                            y = newTarget.top,
                            width = TARGET_SIZE,
                            height = TARGET_SIZE,
                            grayscale = targetBitmaps[nextLocked].second.pixels,
                        )
                    }

                    lastSentReticleX = nextX.roundToInt()
                    lastSentReticleY = nextY.roundToInt()
                    lastSentLocked = isLockedNow
                    viewModel.sendCanvasElements(
                        listOf(
                            hudElement(
                                target = aimTargets.getOrNull(nextLocked),
                                elapsedMs = 0L,
                                targetMs = dwellTargetSeconds * 1000L,
                            ),
                            reticleElement(nextX, nextY, locked = isLockedNow),
                        ),
                    )
                    continue
                } else {
                    val rx = nextX.roundToInt()
                    val ry = nextY.roundToInt()
                    val movedEnough =
                        abs(rx - lastSentReticleX) >= RETICLE_MOVE_THRESHOLD_PX ||
                            abs(ry - lastSentReticleY) >= RETICLE_MOVE_THRESHOLD_PX ||
                            isLockedNow != lastSentLocked
                    if (movedEnough) {
                        lastSentReticleX = rx
                        lastSentReticleY = ry
                        lastSentLocked = isLockedNow
                        viewModel.sendCanvasElements(listOf(reticleElement(nextX, nextY, locked = isLockedNow)))
                    }
                }
            }

            // ロックオン中のみ 3 秒カウント進行
            val targetMs = dwellTargetSeconds * 1000L
            val activeTarget = aimTargets.getOrNull(lockedIndex)
            if (activeTarget != null) {
                dwellElapsedMs = (dwellElapsedMs + POLL_MS).coerceAtMost(targetMs)
                val step = ((dwellElapsedMs * PROGRESS_STEPS) / targetMs).toInt().coerceIn(0, PROGRESS_STEPS)
                if (step != lastSentStep) {
                    lastSentStep = step
                    viewModel.sendCanvasElements(
                        listOf(hudElement(activeTarget, dwellElapsedMs, targetMs)),
                    )
                }
                if (dwellElapsedMs >= targetMs) {
                    triggerSelection(lockedIndex)
                    return@LaunchedEffect
                }
            } else if (dwellElapsedMs != 0L) {
                dwellElapsedMs = 0L
                lastSentStep = -1
            }
        }
    }

    val currentTarget = aimTargets.getOrNull(lockedIndex)
    val progress = (dwellElapsedMs.toFloat() / (dwellTargetSeconds * 1000f)).coerceIn(0f, 1f)
    val neonGreen = Color(0xFF69F0AE)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("FPS 照準ランチャー (${dwellTargetSeconds}秒決定)") },
                actions = {
                    TextButton(
                        onClick = {
                            viewModel.closeCanvas()
                            onBack()
                        },
                    ) {
                        Text("戻る")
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
                text = if (isGlassConnected) {
                    "首を上下左右に動かして照準 [+] をターゲットに合わせ、${dwellTargetSeconds} 秒ロックオンすると決定します（右つる長押し: 照準リセット）。"
                } else {
                    "未接続：プレビュー上のターゲットをタップして確認できます（SABERA 接続中は首の動きで照準が動きます）。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (isGlassConnected) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("ロックオン秒数:", style = MaterialTheme.typography.labelLarge)
                listOf(2, 3, 4).forEach { sec ->
                    FilterChip(
                        selected = dwellTargetSeconds == sec,
                        onClick = {
                            dwellTargetSeconds = sec
                            dwellElapsedMs = 0L
                        },
                        label = { Text("${sec}秒") },
                    )
                }
            }

            // グラス 2D 空間のリアルタイム FPS 照準プレビュー
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(CANVAS_WIDTH / CANVAS_HEIGHT)
                    .background(Color(0xFF070C0A), RoundedCornerShape(12.dp))
                    .border(1.dp, neonGreen.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
            ) {
                val scaleX = constraints.maxWidth / CANVAS_WIDTH
                val scaleY = constraints.maxHeight / CANVAS_HEIGHT

                // 5 つのターゲット配置
                aimTargets.forEachIndexed { idx, target ->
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
                                dwellElapsedMs = 0L
                            },
                    )
                }

                // 動く FPS クロスヘア照準
                Box(
                    modifier = Modifier.offset {
                        IntOffset(
                            x = ((aimX - 24f) * scaleX).roundToInt(),
                            y = ((aimY - 14f) * scaleY).roundToInt(),
                        )
                    },
                ) {
                    Text(
                        text = if (lockedIndex >= 0) "<+>" else "[+]",
                        color = if (lockedIndex >= 0) Color(0xFFFFEA00) else neonGreen,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                    )
                }

                // 下部 HUD テキストプレビュー
                Text(
                    text = if (currentTarget != null) {
                        "LOCK: ${currentTarget.label}"
                    } else {
                        "AIM: ターゲットに照準を合わせる"
                    },
                    color = neonGreen,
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
                    text = currentTarget?.let { "LOCK ON: ${it.label}" } ?: "照準をターゲットに合わせてください",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (currentTarget != null) {
                        val remainSec = ((dwellTargetSeconds * 1000L - dwellElapsedMs).coerceAtLeast(0L)) / 1000f
                        String.format(Locale.US, "%s  |  決定まで %.1f 秒", currentTarget.subtitle, remainSec)
                    } else {
                        "右つる長押し（または下のボタン）で照準を中央へリセット"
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
                    onClick = { triggerSelection(lockedIndex) },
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
                Text("メイン画面へ戻る")
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun findLockedTargetIndex(x: Float, y: Float, currentLocked: Int): Int {
    // エイムアシスト: 現在ロック中のターゲットは少し広い半径まで維持する
    if (currentLocked in aimTargets.indices) {
        val current = aimTargets[currentLocked]
        if (hypot(x - current.centerX, y - current.centerY) <= LOCK_KEEP_RADIUS_PX) {
            return currentLocked
        }
    }
    var bestIdx = -1
    var bestDist = LOCK_ENTER_RADIUS_PX
    aimTargets.forEachIndexed { idx, target ->
        val dist = hypot(x - target.centerX, y - target.centerY)
        if (dist <= bestDist) {
            bestDist = dist
            bestIdx = idx
        }
    }
    return bestIdx
}

private fun reticleElement(aimX: Float, aimY: Float, locked: Boolean): CommandManager.CanvasElement {
    val x = (aimX - RETICLE_W / 2f).roundToInt().coerceIn(0, (CANVAS_WIDTH - RETICLE_W).toInt())
    val y = (aimY - RETICLE_H / 2f).roundToInt().coerceIn(0, (HUD_TEXT_Y - RETICLE_H).coerceAtLeast(0))
    return CommandManager.CanvasElement(
        id = RETICLE_ELEMENT_ID,
        x = x,
        y = y,
        width = RETICLE_W,
        height = RETICLE_H,
        text = if (locked) "<+>" else "[+]",
    )
}

private fun hudElement(
    target: AimTarget?,
    elapsedMs: Long,
    targetMs: Long,
): CommandManager.CanvasElement {
    val text = if (target == null) {
        "AIM: 的に照準を合わせる\n(長押し: 照準リセット)"
    } else {
        val filled = ((elapsedMs * PROGRESS_STEPS) / targetMs).toInt().coerceIn(0, PROGRESS_STEPS)
        val bar = "■".repeat(filled) + "□".repeat(PROGRESS_STEPS - filled)
        val remainSec = ceil((targetMs - elapsedMs).coerceAtLeast(0L) / 1000.0).toInt()
        val line2 = if (remainSec <= 0) "LOCK COMPLETE!" else "[$bar] あと${remainSec}秒"
        "LOCK: ${target.label}\n$line2"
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
