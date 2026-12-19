package com.example.saberastudy.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import kotlin.math.roundToInt

// 下端が見切れないよう y <= 292 に収める丸型グリッド配置
private const val ICON_SIZE = 88
private const val ICON_GAP = 48
private const val ICON_ROW_GAP = 16
private const val ICON_TOP_Y = 16

private const val GRID_COLUMNS = 3
private const val GRID_ROWS = 2
private const val CANVAS_WIDTH = 576
private const val GRID_LEFT = (CANVAS_WIDTH - (GRID_COLUMNS * ICON_SIZE + (GRID_COLUMNS - 1) * ICON_GAP)) / 2

private const val TEXT_X = 40
private const val TEXT_Y = ICON_TOP_Y + GRID_ROWS * (ICON_SIZE + ICON_ROW_GAP) // 224
private const val TEXT_WIDTH = 496
private const val TEXT_HEIGHT = 68 // 下端 = 292

private const val STEP_DEGREES = 18f
private const val ROW_STEP_DEGREES = 14f
private const val COLUMN_HYSTERESIS = 0.25f
private const val ROW_HYSTERESIS_DEGREES = 6f

private const val POINTER_TEXT = "▼"
private const val POINTER_ELEMENT_ID = 1
private const val POINTER_SIZE = 28
private const val POINTER_MOVE_PX = 8

// 下段中央（index = 4）は何も置かない空白スペース
private const val DEFAULT_INDEX = (GRID_ROWS - 1) * GRID_COLUMNS + GRID_COLUMNS / 2
private const val CURSOR_POLL_MS = 100L
private const val PROGRESS_STEPS = 6

sealed interface LauncherAction {
    data class StartDeck(val deckId: String) : LauncherAction
    data object CloseLauncher : LauncherAction
}

private data class StudyLauncherItem(
    val iconType: LauncherIconType,
    val shortLabel: String,
    val label: String,
    val subtitle: String,
    val action: LauncherAction,
)

// index = 4（下段中央）は null で完全な空白にする
private val launcherSlots: List<StudyLauncherItem?> = listOf(
    StudyLauncherItem(
        LauncherIconType.GLASSES,
        "XR",
        "SABERA・XR 豆知識",
        "体験会デモ向け（8問）",
        LauncherAction.StartDeck("sabera_demo"),
    ),
    StudyLauncherItem(
        LauncherIconType.ENGLISH,
        "英単語",
        "英単語（大学・TOEIC）",
        "スキマ時間暗記（10問）",
        LauncherAction.StartDeck("english_basic"),
    ),
    StudyLauncherItem(
        LauncherIconType.TORII,
        "日本史",
        "日本史 一問一答",
        "年号・歴史用語（10問）",
        LauncherAction.StartDeck("jp_history"),
    ),
    StudyLauncherItem(
        LauncherIconType.CODE,
        "IT用語",
        "IT・CS 基礎用語",
        "基本情報・開発用語（10問）",
        LauncherAction.StartDeck("it_terms"),
    ),
    null, // 下段中央は空白
    StudyLauncherItem(
        LauncherIconType.CLOSE,
        "閉じる",
        "ランチャーを閉じる",
        "メイン画面へ戻る",
        LauncherAction.CloseLauncher,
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

    val icons = remember {
        launcherSlots.map { item ->
            item?.let {
                LauncherIconRenderer.render(it.iconType, it.shortLabel, focused = false, size = ICON_SIZE) to
                    LauncherIconRenderer.render(it.iconType, it.shortLabel, focused = true, size = ICON_SIZE)
            }
        }
    }

    var focused by remember { mutableIntStateOf(DEFAULT_INDEX) }
    var dwellTargetSeconds by remember { mutableIntStateOf(3) }
    var dwellElapsedMs by remember { mutableLongStateOf(0L) }
    var recenterRequested by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var triggered by remember { mutableStateOf(false) }

    fun triggerSelection(index: Int) {
        if (triggered) return
        val item = launcherSlots.getOrNull(index) ?: return
        triggered = true
        viewModel.closeCanvas()
        onAction(item.action)
    }

    DisposableEffect(viewModel) {
        val imuJob = scope.launch {
            viewModel.imuEvents.collect { imuFlow.value = it }
        }
        val gestureJob = scope.launch {
            viewModel.gestureEvents.collect { gesture ->
                when (gesture) {
                    GestureType.SINGLE_TAP -> triggerSelection(focused)
                    GestureType.HOLD -> {
                        recenterRequested = true
                        statusNotice = "長押し: 正面リセット"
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

        focused = DEFAULT_INDEX
        dwellElapsedMs = 0L
        var columnCell = GRID_COLUMNS / 2
        var pointerX = pointerX(columnCell.toFloat())
        var lastSentStep = -1

        viewModel.sendCanvas(
            listOf(
                descriptionElement(launcherSlots[focused], 0L, dwellTargetSeconds * 1000L),
                pointerElement(pointerX, focused / GRID_COLUMNS),
            ),
        )
        // アイコンがあるスロットだけ描画（空白スロットは送らない）
        launcherSlots.indices.forEach { index ->
            val pair = icons[index] ?: return@forEach
            val bmp = if (index == focused) pair.second else pair.first
            viewModel.sendCanvasImage(
                id = index,
                x = iconX(index),
                y = iconY(index),
                width = ICON_SIZE,
                height = ICON_SIZE,
                grayscale = bmp.pixels,
            )
        }

        while (isActive && !triggered) {
            delay(CURSOR_POLL_MS)
            val data = imuFlow.value
            if (center == null && data != null) {
                center = data
            }

            // 長押し or スマホボタンによる即時正面リセット
            if (recenterRequested) {
                recenterRequested = false
                if (data != null) {
                    center = data
                }
                val previous = focused
                focused = DEFAULT_INDEX
                columnCell = GRID_COLUMNS / 2
                pointerX = pointerX(columnCell.toFloat())
                dwellElapsedMs = 0L
                lastSentStep = -1

                if (previous != DEFAULT_INDEX) {
                    icons[previous]?.let { prevPair ->
                        viewModel.sendCanvasImage(
                            id = previous,
                            x = iconX(previous),
                            y = iconY(previous),
                            width = ICON_SIZE,
                            height = ICON_SIZE,
                            grayscale = prevPair.first.pixels,
                        )
                    }
                    icons[DEFAULT_INDEX]?.let { defPair ->
                        viewModel.sendCanvasImage(
                            id = DEFAULT_INDEX,
                            x = iconX(DEFAULT_INDEX),
                            y = iconY(DEFAULT_INDEX),
                            width = ICON_SIZE,
                            height = ICON_SIZE,
                            grayscale = defPair.second.pixels,
                        )
                    }
                }
                viewModel.sendCanvasElements(
                    listOf(
                        recenterNoticeElement(),
                        pointerElement(pointerX, DEFAULT_INDEX / GRID_COLUMNS),
                    ),
                )
                continue
            }

            if (data != null && center != null) {
                columnCell = columnCellFor(data, center, columnCell)
                val row = rowFor(data, center, focused / GRID_COLUMNS)
                val next = row * GRID_COLUMNS + columnCell.coerceIn(0, GRID_COLUMNS - 1)
                val nextPointerX = pointerX(columnPosition(data, center))

                if (next != focused) {
                    val previous = focused
                    focused = next
                    pointerX = nextPointerX
                    dwellElapsedMs = 0L
                    lastSentStep = 0
                    statusNotice = null

                    icons[previous]?.let { prevPair ->
                        viewModel.sendCanvasImage(
                            id = previous,
                            x = iconX(previous),
                            y = iconY(previous),
                            width = ICON_SIZE,
                            height = ICON_SIZE,
                            grayscale = prevPair.first.pixels,
                        )
                    }
                    icons[next]?.let { nextPair ->
                        viewModel.sendCanvasImage(
                            id = next,
                            x = iconX(next),
                            y = iconY(next),
                            width = ICON_SIZE,
                            height = ICON_SIZE,
                            grayscale = nextPair.second.pixels,
                        )
                    }
                    viewModel.sendCanvasElements(
                        listOf(
                            descriptionElement(launcherSlots[next], 0L, dwellTargetSeconds * 1000L),
                            pointerElement(pointerX, row),
                        ),
                    )
                    continue
                } else if (abs(nextPointerX - pointerX) >= POINTER_MOVE_PX) {
                    pointerX = nextPointerX
                    viewModel.sendCanvasElements(listOf(pointerElement(pointerX, row)))
                }
            }

            // アイコンがあるスロットに合わせている間だけ注視カウント進行
            val currentItem = launcherSlots[focused]
            val targetMs = dwellTargetSeconds * 1000L
            if (currentItem != null) {
                dwellElapsedMs = (dwellElapsedMs + CURSOR_POLL_MS).coerceAtMost(targetMs)
                val step = ((dwellElapsedMs * PROGRESS_STEPS) / targetMs).toInt().coerceIn(0, PROGRESS_STEPS)
                if (step != lastSentStep) {
                    lastSentStep = step
                    viewModel.sendCanvasElements(
                        listOf(descriptionElement(currentItem, dwellElapsedMs, targetMs)),
                    )
                }
                if (dwellElapsedMs >= targetMs) {
                    triggerSelection(focused)
                    return@LaunchedEffect
                }
            } else if (dwellElapsedMs != 0L) {
                dwellElapsedMs = 0L
                lastSentStep = -1
            }
        }
    }

    val currentItem = launcherSlots[focused]
    val progress = (dwellElapsedMs.toFloat() / (dwellTargetSeconds * 1000f)).coerceIn(0f, 1f)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("視線ランチャー (${dwellTargetSeconds}秒決定)") },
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
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (isGlassConnected) {
                    "丸アイコンに首を向けて ${dwellTargetSeconds} 秒あて続けると自動で決定します（右つる長押し: 正面リセット / タップ: 即決定）。"
                } else {
                    "未接続：スマホ上でアイコンをタップして確認できます（SABERA 接続中は首の動きで動きます）。"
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
                Text("決定までの秒数:", style = MaterialTheme.typography.labelLarge)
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

            // 丸型アイコン グリッドプレビュー（下段中央は空白）
            (0 until GRID_ROWS).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    (0 until GRID_COLUMNS).forEach { column ->
                        val index = row * GRID_COLUMNS + column
                        val item = launcherSlots[index]
                        val pair = icons[index]
                        if (item == null || pair == null) {
                            Box(modifier = Modifier.size(76.dp))
                        } else {
                            val bmp = if (index == focused) pair.second else pair.first
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable {
                                    focused = index
                                    dwellElapsedMs = 0L
                                },
                            ) {
                                Image(
                                    bitmap = bmp.preview,
                                    contentDescription = item.label,
                                    modifier = Modifier.size(76.dp),
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = item.shortLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (index == focused) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = currentItem?.label ?: "首を動かしてデッキを選択",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (currentItem != null) {
                        val remainSec = ((dwellTargetSeconds * 1000L - dwellElapsedMs).coerceAtLeast(0L)) / 1000f
                        String.format(Locale.US, "%s  |  決定まで %.1f 秒", currentItem.subtitle, remainSec)
                    } else {
                        "右つる長押しで正面リセット"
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
                    onClick = { triggerSelection(focused) },
                    enabled = currentItem != null,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("今すぐ決定")
                }
                OutlinedButton(
                    onClick = {
                        recenterRequested = true
                        statusNotice = "スマホ操作: 正面リセット"
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("正面リセット")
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

private fun descriptionElement(
    item: StudyLauncherItem?,
    elapsedMs: Long,
    targetMs: Long,
): CommandManager.CanvasElement {
    val text = if (item == null) {
        "首を動かしてデッキを選択\n(長押し: 正面リセット)"
    } else {
        val filled = ((elapsedMs * PROGRESS_STEPS) / targetMs).toInt().coerceIn(0, PROGRESS_STEPS)
        val bar = "■".repeat(filled) + "□".repeat(PROGRESS_STEPS - filled)
        val remainSec = ceil((targetMs - elapsedMs).coerceAtLeast(0L) / 1000.0).toInt()
        val line2 = if (remainSec <= 0) "決定！" else "[$bar] あと${remainSec}秒  (長押:正面)"
        "${item.label}\n$line2"
    }
    return CommandManager.CanvasElement(
        id = 0,
        x = TEXT_X,
        y = TEXT_Y,
        width = TEXT_WIDTH,
        height = TEXT_HEIGHT,
        text = text,
    )
}

private fun recenterNoticeElement() = CommandManager.CanvasElement(
    id = 0,
    x = TEXT_X,
    y = TEXT_Y,
    width = TEXT_WIDTH,
    height = TEXT_HEIGHT,
    text = "正面をリセットしました\n首を動かして選んでください",
)

private fun iconX(index: Int): Int = GRID_LEFT + (index % GRID_COLUMNS) * (ICON_SIZE + ICON_GAP)

private fun iconY(index: Int): Int =
    ICON_TOP_Y + (index / GRID_COLUMNS) * (ICON_SIZE + ICON_ROW_GAP)

/** 端で反対側に回り込まないよう 0 .. (GRID_COLUMNS - 1) にクランプする */
private fun columnPosition(current: CommandManager.ImuData, center: CommandManager.ImuData): Float {
    val raw = GRID_COLUMNS / 2f -
        ImuGestureDetector.normalizeDeltaDegrees(current.yawDegrees - center.yawDegrees) / STEP_DEGREES
    return raw.coerceIn(0f, (GRID_COLUMNS - 1).toFloat())
}

private fun columnCellFor(
    current: CommandManager.ImuData,
    center: CommandManager.ImuData,
    currentCell: Int,
): Int {
    val position = columnPosition(current, center)
    val clampedCurrent = currentCell.coerceIn(0, GRID_COLUMNS - 1)
    return if (abs(position - clampedCurrent) > 0.5f + COLUMN_HYSTERESIS) {
        position.roundToInt().coerceIn(0, GRID_COLUMNS - 1)
    } else {
        clampedCurrent
    }
}

private fun pointerX(position: Float): Int {
    val cell = position.coerceIn(0f, (GRID_COLUMNS - 1).toFloat())
    return (GRID_LEFT + cell * (ICON_SIZE + ICON_GAP) + (ICON_SIZE - POINTER_SIZE) / 2).roundToInt()
}

private fun pointerElement(x: Int, row: Int) = CommandManager.CanvasElement(
    id = POINTER_ELEMENT_ID,
    x = x,
    y = (ICON_TOP_Y + row * (ICON_SIZE + ICON_ROW_GAP) - 16).coerceAtLeast(0),
    width = POINTER_SIZE,
    height = POINTER_SIZE,
    text = POINTER_TEXT,
)

private fun rowFor(current: CommandManager.ImuData, center: CommandManager.ImuData, currentRow: Int): Int {
    val delta = current.pitchDegrees - center.pitchDegrees
    return when {
        delta < -ROW_STEP_DEGREES -> 0
        delta > -ROW_STEP_DEGREES + ROW_HYSTERESIS_DEGREES -> GRID_ROWS - 1
        else -> currentRow
    }
}
