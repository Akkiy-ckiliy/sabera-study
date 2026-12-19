package com.example.saberastudy.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sqrt

private const val PCM_FULL_SCALE = 32_768f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MicTestScreen(
    viewModel: StudyViewModel,
    isGlassConnected: Boolean,
    onRequestAudioPermission: () -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val voiceEngine = viewModel.voiceAnswerEngine
    val speechAvailable = remember { voiceEngine.isAvailable() }

    // 1. 連続文字起こしモード（話した文字をそのままグラス＆スマホへ出力し続ける）
    var useGlassMicForCaption by remember { mutableStateOf(true) }
    var activeMicSourceLabel by remember { mutableStateOf("待機中") }
    var isContinuousActive by remember { mutableStateOf(false) }
    var isSpeechListening by remember { mutableStateOf(false) }
    var speechRms by remember { mutableFloatStateOf(0f) }
    var liveText by remember { mutableStateOf("まだ入力がありません") }
    var speechStatus by remember { mutableStateOf("「連続文字起こし開始」を押して話してみてください") }
    val history = remember { mutableStateListOf<String>() }
    var restartJob by remember { mutableStateOf<Job?>(null) }

    // 2. SABERA グラス内蔵マイク（PCM16 / 16kHz）
    var isGlassMicRunning by remember { mutableStateOf(false) }
    var glassMicLevel by remember { mutableFloatStateOf(0f) }
    var glassMicPeak by remember { mutableFloatStateOf(0f) }
    var glassMicBytes by remember { mutableLongStateOf(0L) }
    var glassMicChunks by remember { mutableIntStateOf(0) }
    var glassMicError by remember { mutableStateOf<String?>(null) }

    fun launchOneListeningRound() {
        if (!isContinuousActive) return
        speechRms = 0f
        val tryGlass = useGlassMicForCaption && isGlassConnected && com.example.saberastudy.voice.VoiceAnswerEngine.supportsExternalAudioSource()
        val glassStarted = if (tryGlass) viewModel.startGlassMic().isSuccess else false
        activeMicSourceLabel = if (glassStarted) "SABERA内蔵マイク" else "スマホマイク"
        voiceEngine.startListening(
            languageTag = "ja-JP",
            externalPcmFlow = if (glassStarted) viewModel.micAudioEvents else null,
            onExternalMicActive = { isGlass ->
                activeMicSourceLabel = if (isGlass) "SABERA内蔵マイク" else "スマホマイク（自動切替）"
            },
            onAudioPipeClosed = {
                if (glassStarted) viewModel.stopGlassMic()
            },
            onReady = {
                if (!isContinuousActive) return@startListening
                isSpeechListening = true
                speechStatus = "● MIC ON（$activeMicSourceLabel）：話した言葉をそのまま表示中..."
                viewModel.showMicTestOnGlass(
                    isMicOn = true,
                    headline = liveText,
                    detail = "$activeMicSourceLabel で認識中",
                )
            },
            onRmsChanged = { level ->
                speechRms = level
            },
            onPartial = { partial ->
                if (!isContinuousActive) return@startListening
                liveText = partial
                viewModel.showMicTestOnGlass(
                    isMicOn = true,
                    headline = partial,
                    detail = "リアルタイム文字起こし中...",
                )
            },
            onFinished = { candidates, errorMessage ->
                isSpeechListening = false
                speechRms = 0f
                val recognized = candidates.firstOrNull().orEmpty()
                if (recognized.isNotBlank()) {
                    liveText = recognized
                    history.add(0, recognized)
                    if (history.size > 10) history.removeAt(history.lastIndex)
                    speechStatus = "確定: 「$recognized」（自動で次の聴取を再開します）"
                    viewModel.showMicTestOnGlass(
                        isMicOn = false,
                        headline = recognized,
                        detail = "認識OK！続けて話せます",
                    )
                } else {
                    val err = errorMessage ?: "聞き取れませんでした"
                    speechStatus = "状態: $err（自動で再開します）"
                    viewModel.showMicTestOnGlass(
                        isMicOn = false,
                        headline = liveText,
                        detail = err,
                    )
                }

                // 連続文字起こし ON なら 0.45 秒後に自動で次のマイク聴取を再開
                if (isContinuousActive) {
                    restartJob?.cancel()
                    restartJob = scope.launch {
                        delay(450L)
                        if (isContinuousActive) {
                            launchOneListeningRound()
                        }
                    }
                }
            },
        )
    }

    fun startContinuousCaption() {
        onRequestAudioPermission()
        restartJob?.cancel()
        isContinuousActive = true
        speechStatus = "マイク起動中..."
        liveText = "話してください..."
        viewModel.showMicTestOnGlass(
            isMicOn = false,
            headline = "マイク起動中...",
            detail = "まもなく開始します",
        )
        launchOneListeningRound()
    }

    fun stopContinuousCaption() {
        isContinuousActive = false
        restartJob?.cancel()
        voiceEngine.stopListening()
        isSpeechListening = false
        speechRms = 0f
        speechStatus = "停止しました"
        viewModel.showMicTestOnGlass(
            isMicOn = false,
            headline = liveText,
            detail = "文字起こし停止中",
        )
    }

    DisposableEffect(viewModel) {
        val job = scope.launch {
            viewModel.micAudioEvents.collect { pcm ->
                glassMicBytes += pcm.size
                glassMicChunks += 1
                val rms = computePcm16Rms(pcm)
                glassMicLevel = rms
                if (rms > glassMicPeak) glassMicPeak = rms
            }
        }
        onDispose {
            job.cancel()
            isContinuousActive = false
            restartJob?.cancel()
            voiceEngine.stopListening()
            viewModel.stopGlassMic()
            viewModel.closeGlassToHome()
        }
    }

    val neonGreen = Color(0xFF69F0AE)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("文字起こし / マイクテスト") },
                actions = {
                    TextButton(
                        onClick = {
                            stopContinuousCaption()
                            viewModel.stopGlassMic()
                            viewModel.closeGlassToHome()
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // リアルタイム文字起こしプレビュー（グラスと同じ内容を大きく表示）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0A0F0D), RoundedCornerShape(12.dp))
                    .border(1.dp, neonGreen.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (isSpeechListening) "[MIC ON] グラスへそのまま出力中" else "[MIC OFF] 待機中",
                    color = if (isSpeechListening) Color(0xFFFF5252) else neonGreen.copy(alpha = 0.7f),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                )
                Text(
                    text = liveText,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            // 1. 連続文字起こしコントロール
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "1. マイク文字起こしモード（そのまま出力）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = if (isSpeechListening) Color(0xFFB71C1C) else Color(0xFF37474F),
                    ) {
                        Text(
                            text = if (isSpeechListening) "● MIC ON（聴取中）" else "○ MIC OFF",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }

                    Text(
                        text = "端末の音声認識: ${if (speechAvailable) "利用可能 (OK)" else "利用不可 (NG)"} / 入力: $activeMicSourceLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (speechAvailable) Color(0xFF1B5E20) else MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { useGlassMicForCaption = true },
                            enabled = !isContinuousActive && isGlassConnected,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (useGlassMicForCaption && isGlassConnected) "● グラスマイク" else "グラスマイク")
                        }
                        OutlinedButton(
                            onClick = { useGlassMicForCaption = false },
                            enabled = !isContinuousActive,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (!useGlassMicForCaption || !isGlassConnected) "● スマホマイク" else "スマホマイク")
                        }
                    }

                    Text("マイク音量レベル", style = MaterialTheme.typography.labelMedium)
                    LinearProgressIndicator(
                        progress = { speechRms },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp),
                    )

                    Text(text = speechStatus, style = MaterialTheme.typography.bodySmall)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { startContinuousCaption() },
                            enabled = !isContinuousActive,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("連続文字起こし開始")
                        }
                        OutlinedButton(
                            onClick = { stopContinuousCaption() },
                            enabled = isContinuousActive,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFC62828)),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("停止")
                        }
                    }

                    if (history.isNotEmpty()) {
                        HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("認識された履歴:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            TextButton(onClick = { history.clear() }) {
                                Text("クリア")
                            }
                        }
                        history.forEachIndexed { idx, item ->
                            Text(
                                text = "${idx + 1}. $item",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
            }

            // 2. SABERA グラス内蔵マイクテスト
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "2. SABERA グラス内蔵マイクテスト (PCM16)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )

                    Text(
                        text = if (isGlassConnected) {
                            if (isGlassMicRunning) "● グラスマイク受信中" else "○ グラスマイク停止中"
                        } else {
                            "未接続（先に SABERA と接続してください）"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isGlassConnected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )

                    LinearProgressIndicator(
                        progress = { (glassMicLevel * 3f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp),
                    )

                    Text(
                        text = "音量 ${(glassMicLevel * 100).toInt()}% / ピーク ${(glassMicPeak * 100).toInt()}%  |  受信 $glassMicBytes B ($glassMicChunks 回)",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )

                    glassMicError?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                glassMicBytes = 0L
                                glassMicChunks = 0
                                glassMicPeak = 0f
                                glassMicError = null
                                val res = viewModel.startGlassMic()
                                if (res.isSuccess) {
                                    isGlassMicRunning = true
                                } else {
                                    glassMicError = res.exceptionOrNull()?.message
                                }
                            },
                            enabled = isGlassConnected && !isGlassMicRunning,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("グラスマイク開始")
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.stopGlassMic()
                                isGlassMicRunning = false
                                glassMicLevel = 0f
                            },
                            enabled = isGlassMicRunning,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("停止")
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    stopContinuousCaption()
                    viewModel.stopGlassMic()
                    viewModel.closeGlassToHome()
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

private fun computePcm16Rms(pcm: ByteArray): Float {
    val samples = pcm.size / 2
    if (samples == 0) return 0f
    var sumSquares = 0.0
    var i = 0
    while (i + 1 < pcm.size) {
        val lo = pcm[i].toInt() and 0xFF
        val hi = pcm[i + 1].toInt()
        val sample = (hi shl 8) or lo
        val normalized = sample / PCM_FULL_SCALE
        sumSquares += normalized * normalized
        i += 2
    }
    return sqrt(sumSquares / samples).toFloat().coerceIn(0f, 1f)
}
