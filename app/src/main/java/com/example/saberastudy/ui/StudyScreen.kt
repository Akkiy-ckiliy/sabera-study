package com.example.saberastudy.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.saberastudy.model.ImuSensitivity
import com.example.saberastudy.model.StudyDeck
import com.example.saberastudy.model.StudyMode
import com.example.saberastudy.model.StudyPhase
import com.example.saberastudy.model.StudyUiState
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyScreen(
    viewModel: StudyViewModel,
    onConnectClick: () -> Unit,
    onRequestAudioPermission: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val screenshotState by viewModel.screenshotState.collectAsState()
    val context = LocalContext.current
    // [TEMP] 後で削除予定: 分割レイアウト検証画面の切替フラグ
    var showLayoutDebug by remember { mutableStateOf(false) }
    var showGlassLauncher by remember { mutableStateOf(false) }
    var showMicTest by remember { mutableStateOf(false) }
    var hasAutoOpenedLauncher by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.returnToLauncherEvents.collect {
            showGlassLauncher = true
        }
    }

    // SABERA 接続直後に自動でランチャーを開き、完全ハンズフリー体験へ移行
    LaunchedEffect(state.isGlassConnected) {
        if (state.isGlassConnected && !hasAutoOpenedLauncher && state.phase == StudyPhase.IDLE) {
            hasAutoOpenedLauncher = true
            showGlassLauncher = true
        } else if (!state.isGlassConnected) {
            hasAutoOpenedLauncher = false
        }
    }

    if (showMicTest) {
        BackHandler {
            viewModel.stopGlassMic()
            viewModel.closeGlassToHome()
            showMicTest = false
        }
        MicTestScreen(
            viewModel = viewModel,
            isGlassConnected = state.isGlassConnected,
            onRequestAudioPermission = onRequestAudioPermission,
            onBack = { showMicTest = false },
        )
        return
    }

    if (showGlassLauncher) {
        BackHandler {
            viewModel.closeCanvas()
            showGlassLauncher = false
        }
        GlassLauncherScreen(
            viewModel = viewModel,
            isGlassConnected = state.isGlassConnected,
            onRequestAudioPermission = onRequestAudioPermission,
            onCaptureScreenshot = { viewModel.captureGlassScreenshot(context) },
            isCapturingScreenshot = screenshotState.isCapturing,
            onStartStudy = { deckId ->
                showGlassLauncher = false
                viewModel.startDeckById(deckId, fromLauncher = true)
            },
            onBack = { showGlassLauncher = false },
        )
        GlassScreenshotDialog(
            state = screenshotState,
            onRetry = { viewModel.captureGlassScreenshot(context) },
            onDismiss = viewModel::dismissScreenshotDialog,
        )
        return
    }

    if (showLayoutDebug) {
        BackHandler {
            viewModel.closeDebugLayout()
            showLayoutDebug = false
        }
        LayoutDebugScreen(
            isGlassConnected = state.isGlassConnected,
            onSendLayout = viewModel::sendDebugLayout,
            onSendLayoutTexts = viewModel::sendDebugLayoutTexts,
            onCloseLayout = viewModel::closeDebugLayout,
            onBack = { showLayoutDebug = false },
        )
        return
    }

    BackHandler(enabled = state.phase != StudyPhase.IDLE) {
        viewModel.stopSession()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("SABERA Study", fontWeight = FontWeight.Bold)
                        Text(
                            text = "完全ハンズフリー暗記グラス",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    if (state.isGlassConnected) {
                        TextButton(
                            onClick = { viewModel.captureGlassScreenshot(context) },
                            enabled = !screenshotState.isCapturing,
                        ) {
                            Text(if (screenshotState.isCapturing) "撮影中" else "スクショ")
                        }
                    }
                    if (state.phase != StudyPhase.IDLE) {
                        TextButton(onClick = { viewModel.stopSession() }) {
                            Text(
                                text = if (state.phase == StudyPhase.FINISHED) "戻る" else "中断",
                                color = Color(0xFFC62828),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    } else {
                        TextButton(onClick = { showMicTest = true }) {
                            Text("マイク")
                        }
                        // [TEMP] 後で削除予定
                        TextButton(onClick = { showLayoutDebug = true }) {
                            Text("分割")
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ConnectionCard(
                state = state,
                onConnectClick = onConnectClick,
                onDisconnectClick = { viewModel.disconnectGlass() },
            )

            MicStatusBanner(
                state = state,
                onToggleVoiceMode = {
                    val nextMode = if (state.mode == StudyMode.VOICE_ANSWER) {
                        StudyMode.AUTO_TIMER
                    } else {
                        onRequestAudioPermission()
                        StudyMode.VOICE_ANSWER
                    }
                    viewModel.selectMode(nextMode)
                },
            )

            if (state.isSafetyPaused) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFE65100),
                ) {
                    Text(
                        text = "⚠ 歩行検知：安全のため一時停止中（グラス消灯・立ち止まると自動再開）",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }

            GlassPreviewCard(state = state)

            when (state.phase) {
                StudyPhase.IDLE -> IdleSetupSection(
                    state = state,
                    onSelectMode = { mode ->
                        if (mode == StudyMode.VOICE_ANSWER) onRequestAudioPermission()
                        viewModel.selectMode(mode)
                    },
                    onToggleAudio = viewModel::setAudioEnabled,
                    onToggleAutoListen = viewModel::setAutoListenFlowEnabled,
                    onSelectDeck = viewModel::selectDeck,
                    onSelectSeconds = viewModel::selectTimerSeconds,
                    onStartClick = {
                        if (state.mode == StudyMode.VOICE_ANSWER) onRequestAudioPermission()
                        viewModel.startSelectedDeck()
                    },
                    onOpenLauncherClick = { showGlassLauncher = true },
                )

                StudyPhase.QUESTION, StudyPhase.ANSWER_WAIT_JUDGE, StudyPhase.VOICE_RESULT -> ActiveStudyControls(
                    state = state,
                    onSwitchMode = { mode ->
                        if (mode == StudyMode.VOICE_ANSWER) onRequestAudioPermission()
                        viewModel.selectMode(mode)
                    },
                    onToggleAudio = viewModel::setAudioEnabled,
                    onToggleAutoListen = viewModel::setAutoListenFlowEnabled,
                    onRevealAnswer = { viewModel.revealAnswer() },
                    onRetryVoice = {
                        onRequestAudioPermission()
                        viewModel.retryVoiceListening()
                    },
                    onSkipVoice = { viewModel.skipVoiceToRevealAnswer() },
                    onNextFromVoiceResult = { viewModel.advanceFromVoiceResultNow() },
                    onKnown = { viewModel.onJudgeKnown() },
                    onWeak = { viewModel.onJudgeWeak() },
                    onTogglePause = { viewModel.togglePause() },
                    onStop = { viewModel.stopSession() },
                )

                StudyPhase.FINISHED -> FinishedResultSection(
                    state = state,
                    onReviewWeak = { viewModel.startWeakReview() },
                    onRetryDeck = { viewModel.startSelectedDeck() },
                    onBackToHome = { viewModel.stopSession() },
                )
            }

            ImuDebugAndSensitivityCard(
                state = state,
                onSelectSensitivity = viewModel::selectImuSensitivity,
                onToggleWalkSafety = viewModel::setWalkSafetyEnabled,
            )

            Spacer(Modifier.height(16.dp))
        }
    }

    GlassScreenshotDialog(
        state = screenshotState,
        onRetry = { viewModel.captureGlassScreenshot(context) },
        onDismiss = viewModel::dismissScreenshotDialog,
    )
}

@Composable
fun GlassScreenshotDialog(
    state: ScreenshotUiState,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!state.showDialog) return

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (state.preview != null) "グラス画面スクショ保存完了" else "スクショ取得エラー",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                state.preview?.let { bmp ->
                    Image(
                        bitmap = bmp,
                        contentDescription = "SABERA グラス画面スクリーンショット",
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(640f / 480f)
                            .background(Color.Black, RoundedCornerShape(8.dp))
                            .border(1.dp, Color(0xFF69F0AE), RoundedCornerShape(8.dp)),
                    )
                }
                state.savedLocation?.let { path ->
                    Text(
                        text = "保存先: $path\n（ギャラリー / フォトから確認できます）",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                state.errorMessage?.let { err ->
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("閉じる")
            }
        },
        dismissButton = if (state.errorMessage != null) {
            {
                TextButton(
                    onClick = {
                        onDismiss()
                        onRetry()
                    },
                ) {
                    Text("再試行")
                }
            }
        } else {
            null
        },
    )
}

@Composable
private fun MicStatusBanner(
    state: StudyUiState,
    onToggleVoiceMode: () -> Unit,
) {
    val isVoiceMode = state.mode == StudyMode.VOICE_ANSWER
    val isOn = state.isVoiceListening
    val bgColor = when {
        isOn -> Color(0xFFB71C1C)
        isVoiceMode -> Color(0xFFE65100)
        else -> Color(0xFF37474F)
    }
    val label = when {
        isOn -> "● MIC ON（聴取中）"
        isVoiceMode -> "◎ MIC 待機（音声モード）"
        else -> "○ MIC OFF（タップで音声回答）"
    }
    val sub = when {
        isOn && state.partialVoiceText.isNotBlank() -> "「${state.partialVoiceText}」"
        isOn -> "話してください"
        isVoiceMode && state.phase == StudyPhase.IDLE -> "スタートで自動 ON"
        isVoiceMode -> state.voiceStatusMessage ?: "待機中"
        else -> "タイマー中"
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleVoiceMode),
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = sub,
                color = Color.White.copy(alpha = 0.9f),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ConnectionCard(
    state: StudyUiState,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit,
) {
    val statusColor = when {
        state.isGlassConnected -> Color(0xFF1B5E20)
        state.isConnecting -> Color(0xFFE65100)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusLabel = when {
        state.isGlassConnected -> "接続済み: ${state.connectedDeviceName ?: "SABERA"}"
        state.isConnecting -> "接続中..."
        else -> "未接続"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = statusColor,
                )
                state.connectionMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            if (state.isGlassConnected) {
                OutlinedButton(onClick = onDisconnectClick) {
                    Text("切断")
                }
            } else {
                Button(
                    onClick = onConnectClick,
                    enabled = !state.isConnecting,
                ) {
                    Text(if (state.isConnecting) "検索中" else "SABERA接続")
                }
            }
        }
    }
}

@Composable
private fun GlassPreviewCard(state: StudyUiState) {
    val topStatus = when (state.phase) {
        StudyPhase.IDLE -> "[READY]  ${state.selectedDeck?.cards?.size ?: 0}問"
        StudyPhase.QUESTION -> {
            val t = when {
                state.isPaused -> "[MIC OFF / 停止]"
                state.mode == StudyMode.VOICE_ANSWER -> if (state.isVoiceListening) "[MIC ON]" else "[MIC OFF]"
                state.isSpeakingQuestion -> "[読上中] [MIC OFF]"
                else -> "[${state.remainingSeconds.toString().padStart(2, '0')}s] [MIC OFF]"
            }
            "$t  ${state.currentIndex + 1}/${state.queue.size}"
        }
        StudyPhase.ANSWER_WAIT_JUDGE -> {
            val t = if (state.isPaused) "[一時停止]" else "[答え] [MIC OFF]"
            "$t  ${state.currentIndex + 1}/${state.queue.size}"
        }
        StudyPhase.VOICE_RESULT -> {
            val badge = if (state.lastVoiceCorrect == true) "[○ 正解!]" else "[× 不正解]"
            "$badge  ${state.currentIndex + 1}/${state.queue.size}"
        }
        StudyPhase.FINISHED -> "[完了]  ${state.queue.size}/${state.queue.size}"
    }
    val topBody = when (state.phase) {
        StudyPhase.IDLE -> state.selectedDeck?.title ?: "デッキを選択"
        StudyPhase.FINISHED -> "覚えた: ${state.knownCount} / ${state.queue.size}"
        else -> state.currentCard?.question.orEmpty()
    }
    val topAnswer = when (state.phase) {
        StudyPhase.ANSWER_WAIT_JUDGE, StudyPhase.VOICE_RESULT -> state.currentCard?.answer?.let { "→ $it" }.orEmpty()
        StudyPhase.FINISHED -> if (state.weakCardIds.isNotEmpty()) {
            "苦手: ${state.weakCardIds.size}問 (スマホで復習)"
        } else {
            "全問クリア！"
        }
        else -> ""
    }
    val bottomHelpLine1 = when (state.phase) {
        StudyPhase.IDLE -> "スタートでグラスへ表示"
        StudyPhase.QUESTION -> when {
            state.isPaused -> "一時停止中"
            state.mode == StudyMode.VOICE_ANSWER -> if (state.isVoiceListening) "話してください" else "マイク準備中..."
            else -> "タップ: 答えを見る"
        }
        StudyPhase.ANSWER_WAIT_JUDGE -> "縦に動かす:OK / 横に動かす:苦手"
        StudyPhase.VOICE_RESULT -> when {
            state.lastVoiceText.isNotBlank() -> "[MIC OFF] 認識:「${state.lastVoiceText}」"
            !state.voiceStatusMessage.isNullOrBlank() -> "[MIC OFF] ${state.voiceStatusMessage}"
            else -> "[MIC OFF] 聞き取れませんでした"
        }
        StudyPhase.FINISHED -> "タップ / 長押し: 戻る"
    }
    val bottomHelpLine2 = when (state.phase) {
        StudyPhase.IDLE -> if (state.mode == StudyMode.VOICE_ANSWER) "音声回答モード" else "オートタイマー ${state.timerSeconds}秒"
        StudyPhase.QUESTION, StudyPhase.ANSWER_WAIT_JUDGE -> "長押し: 中断"
        StudyPhase.VOICE_RESULT -> "タップ:次へ / 長押し:中断"
        StudyPhase.FINISHED -> ""
    }

    val neonGreen = Color(0xFF69F0AE)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0A0F0D), RoundedCornerShape(12.dp))
            .border(1.dp, neonGreen.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(14.dp),
    ) {
        Text(
            text = "SABERA グラス表示プレビュー (上: 問題・答え / 下: 操作ヘルプ)",
            color = neonGreen.copy(alpha = 0.65f),
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
        )
        Spacer(Modifier.height(8.dp))
        // 上領域（問題＋直下に答え）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = topStatus,
                color = neonGreen,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = topBody,
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            if (topAnswer.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = topAnswer,
                    color = neonGreen,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
            }
        }

        HorizontalDivider(color = neonGreen.copy(alpha = 0.3f))

        // 下領域（操作ヘルプのみ）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = bottomHelpLine1,
                color = neonGreen.copy(alpha = 0.9f),
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
            )
            if (bottomHelpLine2.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = bottomHelpLine2,
                    color = neonGreen.copy(alpha = 0.75f),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun IdleSetupSection(
    state: StudyUiState,
    onSelectMode: (StudyMode) -> Unit,
    onToggleAudio: (Boolean) -> Unit,
    onToggleAutoListen: (Boolean) -> Unit,
    onSelectDeck: (String) -> Unit,
    onSelectSeconds: (Int) -> Unit,
    onStartClick: () -> Unit,
    onOpenLauncherClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = onOpenLauncherClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
        ) {
            Text("グラス ランチャーを開く（科目選択 → 設定 → 開始）", fontWeight = FontWeight.Bold)
        }

        HorizontalDivider()

        Text(
            "スマホ側から手動で設定・開始（補助）",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Text("学習モード", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StudyMode.entries.forEach { mode ->
                FilterChip(
                    selected = state.mode == mode,
                    onClick = { onSelectMode(mode) },
                    label = { Text(mode.label) },
                )
            }
        }

        Text("リスニング・音声設定（スマホ / イヤホン出力）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.audioEnabled,
                onClick = { onToggleAudio(!state.audioEnabled) },
                label = { Text(if (state.audioEnabled) "読み上げ ON" else "読み上げ OFF") },
            )
            if (state.mode == StudyMode.AUTO_TIMER) {
                FilterChip(
                    selected = state.autoListenFlowEnabled,
                    onClick = { onToggleAutoListen(!state.autoListenFlowEnabled) },
                    label = { Text(if (state.autoListenFlowEnabled) "聞き流し自動送り ON" else "聞き流し自動送り OFF") },
                )
            }
        }
        Text(
            text = if (state.autoListenFlowEnabled && state.mode == StudyMode.AUTO_TIMER) {
                "問題→答えを自動読み上げし、うなずき不要で次々進みます（首振りで苦手登録可）"
            } else if (state.audioEnabled) {
                "英単語は英語発音・答えは日本語でスマホ/イヤホンから読み上げます"
            } else {
                "完全サイレント（電車内など音を出せない環境向け）"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (state.mode == StudyMode.AUTO_TIMER) {
            Text("考える時間（読み上げ終了後の秒数）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 3, 5, 8).forEach { sec ->
                    FilterChip(
                        selected = state.timerSeconds == sec,
                        onClick = { onSelectSeconds(sec) },
                        label = { Text("${sec}秒") },
                    )
                }
            }
        } else {
            Text(
                text = "声で答えると自動で ○/× 判定します（騒音下ではいつでもオートタイマーへ切替可）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Text("暗記デッキを選択", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        state.decks.forEach { deck ->
            DeckOptionCard(
                deck = deck,
                selected = deck.id == state.selectedDeck?.id,
                onClick = { onSelectDeck(deck.id) },
            )
        }

        Button(
            onClick = onStartClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Text("学習スタート", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun DeckOptionCard(
    deck: StudyDeck,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(deck.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                Text(
                    deck.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = if (selected) "選択中" else "${deck.cards.size}問",
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun ActiveStudyControls(
    state: StudyUiState,
    onSwitchMode: (StudyMode) -> Unit,
    onToggleAudio: (Boolean) -> Unit,
    onToggleAutoListen: (Boolean) -> Unit,
    onRevealAnswer: () -> Unit,
    onRetryVoice: () -> Unit,
    onSkipVoice: () -> Unit,
    onNextFromVoiceResult: () -> Unit,
    onKnown: () -> Unit,
    onWeak: () -> Unit,
    onTogglePause: () -> Unit,
    onStop: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 会場雑音対策: 学習中でもワンタップでオートタイマー ⇔ 音声回答を切替可能
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("モード:", style = MaterialTheme.typography.labelLarge)
            StudyMode.entries.forEach { mode ->
                FilterChip(
                    selected = state.mode == mode,
                    onClick = { onSwitchMode(mode) },
                    label = { Text(mode.label) },
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = state.audioEnabled,
                onClick = { onToggleAudio(!state.audioEnabled) },
                label = { Text(if (state.audioEnabled) "読み上げ ON" else "読み上げ OFF") },
            )
            if (state.mode == StudyMode.AUTO_TIMER) {
                FilterChip(
                    selected = state.autoListenFlowEnabled,
                    onClick = { onToggleAutoListen(!state.autoListenFlowEnabled) },
                    label = { Text(if (state.autoListenFlowEnabled) "聞き流し ON" else "聞き流し OFF") },
                )
            }
        }

        if (state.mode == StudyMode.VOICE_ANSWER) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val statusTitle = when {
                        state.phase == StudyPhase.VOICE_RESULT && state.lastVoiceCorrect == true -> "○ 正解！ (MIC OFF)"
                        state.phase == StudyPhase.VOICE_RESULT -> "× 不正解 / 要復習 (MIC OFF)"
                        state.isPaused -> "一時停止中 (MIC OFF)"
                        state.isVoiceListening -> "● MIC ON：聴取中… 声で答えてください"
                        else -> "○ MIC OFF：${state.voiceStatusMessage ?: "準備中..."}"
                    }
                    Text(statusTitle, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    if (state.partialVoiceText.isNotBlank()) {
                        Text(
                            text = "聞き取り中: 「${state.partialVoiceText}」",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    } else if (state.phase == StudyPhase.VOICE_RESULT) {
                        Text(
                            text = if (state.lastVoiceText.isNotBlank()) {
                                "認識結果: 「${state.lastVoiceText}」"
                            } else {
                                state.voiceStatusMessage ?: "聞き取れませんでした"
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            if (state.phase == StudyPhase.QUESTION) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onRetryVoice,
                        enabled = !state.isPaused,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("聞き直す")
                    }
                    OutlinedButton(
                        onClick = onSkipVoice,
                        enabled = !state.isPaused,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("答えを見る")
                    }
                }
            } else if (state.phase == StudyPhase.VOICE_RESULT) {
                Button(
                    onClick = onNextFromVoiceResult,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("すぐ次の問題へ", fontWeight = FontWeight.Bold)
                }
            }
        } else {
            Text(
                text = "手動操作（デモ保険・スマホ操作）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )

            if (state.phase == StudyPhase.QUESTION) {
                Button(
                    onClick = onRevealAnswer,
                    enabled = !state.isPaused,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Text("今すぐ答えを表示", fontWeight = FontWeight.Bold)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onKnown,
                        enabled = !state.isPaused,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                    ) {
                        Text("覚えた (縦に動かす)", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = onWeak,
                        enabled = !state.isPaused,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828)),
                    ) {
                        Text("苦手 (横に動かす)", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onTogglePause,
                enabled = state.phase != StudyPhase.VOICE_RESULT,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (state.isPaused) "再開する" else "一時停止")
            }
            OutlinedButton(
                onClick = onStop,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFC62828)),
                border = BorderStroke(1.dp, Color(0xFFC62828)),
            ) {
                Text("中断して戻る", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun FinishedResultSection(
    state: StudyUiState,
    onReviewWeak: () -> Unit,
    onRetryDeck: () -> Unit,
    onBackToHome: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("学習結果", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("覚えた: ${state.knownCount} / ${state.queue.size} 問")
                Text("要復習（苦手）: ${state.weakCardIds.size} 問")
            }
        }

        if (state.weakCards.isNotEmpty()) {
            Button(
                onClick = onReviewWeak,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Text("苦手だけもう一周 (${state.weakCards.size}問)", fontWeight = FontWeight.Bold)
            }

            Text("苦手ワード一覧", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            state.weakCards.forEach { card ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(card.question, fontWeight = FontWeight.Bold)
                        Text(card.answer, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(onClick = onRetryDeck, modifier = Modifier.weight(1f)) {
                Text("もう一度")
            }
            OutlinedButton(onClick = onBackToHome, modifier = Modifier.weight(1f)) {
                Text("デッキ選択へ")
            }
        }
    }
}

@Composable
private fun ImuDebugAndSensitivityCard(
    state: StudyUiState,
    onSelectSensitivity: (ImuSensitivity) -> Unit,
    onToggleWalkSafety: (Boolean) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("歩行時セーフティ停止", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = if (state.walkSafetyEnabled) {
                            val motionLabel = if (state.isWalkingDetected) "歩行検知中" else "静止中"
                            "歩くと自動で停止・消灯（現在: $motionLabel / 揺れ ${state.latestAccelDeviationMg.toInt()}mg）"
                        } else {
                            "オフ（歩きながらでも停止しません）"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.walkSafetyEnabled,
                    onCheckedChange = onToggleWalkSafety,
                )
            }

            HorizontalDivider()

            Text("IMU ジェスチャー設定・モニタ", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ImuSensitivity.entries.forEach { sensitivity ->
                    FilterChip(
                        selected = state.imuSensitivity == sensitivity,
                        onClick = { onSelectSensitivity(sensitivity) },
                        label = { Text(sensitivity.label) },
                    )
                }
            }
            Text(
                text = String.format(
                    Locale.US,
                    "Pitch: %+5.1f°   Yaw: %+6.1f°   直近: %s",
                    state.latestPitch,
                    state.latestYaw,
                    state.lastGestureLabel,
                ),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
            Text(
                text = "※ 縦に動かす（OK）/ 横に動かす（苦手）は「答え表示中」のみ反応します",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
