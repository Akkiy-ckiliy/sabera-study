package com.example.saberastudy.ui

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

    // 1. スマホ音声認識テスト（SpeechRecognizer）の状態
    var isSpeechListening by remember { mutableStateOf(false) }
    var speechRms by remember { mutableFloatStateOf(0f) }
    var speechPartial by remember { mutableStateOf("") }
    var speechCandidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var speechStatus by remember { mutableStateOf("待機中（「テスト開始」を押して話してください）") }

    // 2. SABERA グラス内蔵マイク（PCM16 / 16kHz）の状態
    var isGlassMicRunning by remember { mutableStateOf(false) }
    var glassMicLevel by remember { mutableFloatStateOf(0f) }
    var glassMicPeak by remember { mutableFloatStateOf(0f) }
    var glassMicBytes by remember { mutableLongStateOf(0L) }
    var glassMicChunks by remember { mutableIntStateOf(0) }
    var glassMicError by remember { mutableStateOf<String?>(null) }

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
            voiceEngine.stopListening()
            viewModel.stopGlassMic()
            viewModel.closeGlassToHome()
        }
    }

    fun startSpeechTest() {
        onRequestAudioPermission()
        speechPartial = ""
        speechCandidates = emptyList()
        speechRms = 0f
        speechStatus = "マイク起動中..."
        viewModel.showMicTestOnGlass(
            isMicOn = false,
            headline = "マイク準備中...",
            detail = "まもなく開始します",
        )
        voiceEngine.startListening(
            languageTag = "ja-JP",
            onReady = {
                isSpeechListening = true
                speechStatus = "聴取中！何か話してください"
                viewModel.showMicTestOnGlass(
                    isMicOn = true,
                    headline = "話してください...",
                    detail = "音声をテスト中",
                )
            },
            onRmsChanged = { level ->
                speechRms = level
            },
            onPartial = { partial ->
                speechPartial = partial
                viewModel.showMicTestOnGlass(
                    isMicOn = true,
                    headline = "「$partial」",
                    detail = "認識中...",
                )
            },
            onFinished = { candidates, errorMessage ->
                isSpeechListening = false
                speechRms = 0f
                speechCandidates = candidates
                speechStatus = if (candidates.isNotEmpty()) {
                    "認識完了: 「${candidates.first()}」"
                } else {
                    errorMessage ?: "聞き取れませんでした"
                }
                val topText = candidates.firstOrNull()?.let { "認識: 「$it」" }
                    ?: (errorMessage ?: "聞き取れませんでした")
                viewModel.showMicTestOnGlass(
                    isMicOn = false,
                    headline = topText,
                    detail = "スマホで再テスト可",
                )
            },
        )
    }

    fun stopSpeechTest() {
        voiceEngine.stopListening()
        isSpeechListening = false
        speechRms = 0f
        speechStatus = "停止しました"
        viewModel.showMicTestOnGlass(
            isMicOn = false,
            headline = "テスト停止",
            detail = "スマホで操作してください",
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("マイクテスト") },
                actions = {
                    TextButton(
                        onClick = {
                            voiceEngine.stopListening()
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
            // 1. スマホ音声認識テスト
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "1. 音声認識テスト (SpeechRecognizer)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = if (isSpeechListening) Color(0xFFB71C1C) else Color(0xFF37474F),
                    ) {
                        Text(
                            text = if (isSpeechListening) "● MIC ON（聴取中）" else "○ MIC OFF（待機中）",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }

                    Text(
                        text = "端末の音声認識サービス: ${if (speechAvailable) "利用可能 (OK)" else "利用不可 (NG)"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (speechAvailable) Color(0xFF1B5E20) else MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )

                    Text("音量レベル", style = MaterialTheme.typography.labelMedium)
                    LinearProgressIndicator(
                        progress = { speechRms },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp),
                    )

                    Text(
                        text = speechStatus,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )

                    if (speechPartial.isNotBlank()) {
                        Text(
                            text = "リアルタイム: 「$speechPartial」",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                        )
                    }

                    if (speechCandidates.isNotEmpty()) {
                        HorizontalDivider()
                        Text("認識候補（上位）:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        speechCandidates.forEachIndexed { idx, candidate ->
                            Text(
                                text = "${idx + 1}. $candidate",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { startSpeechTest() },
                            enabled = !isSpeechListening,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("テスト開始")
                        }
                        OutlinedButton(
                            onClick = { stopSpeechTest() },
                            enabled = isSpeechListening,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("停止")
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
                    voiceEngine.stopListening()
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
