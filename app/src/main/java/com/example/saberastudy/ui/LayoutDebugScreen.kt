package com.example.saberastudy.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.jigglass.glass.CommandManager

// [TEMP] 後で削除予定: SDK サンプルから移植した分割レイアウト検証画面
private const val LAYOUT_TEXT_BUDGET_BYTES = 190

private val layoutRegionLabels = mapOf(
    CommandManager.LayoutMode.FULL to listOf("全画面"),
    CommandManager.LayoutMode.TOP_BOTTOM to listOf("上", "下"),
    CommandManager.LayoutMode.LEFT_RIGHT to listOf("左", "右"),
    CommandManager.LayoutMode.QUAD to listOf("左上", "右上", "左下", "右下"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayoutDebugScreen(
    isGlassConnected: Boolean,
    onSendLayout: (CommandManager.LayoutMode, Map<Int, String>) -> Result<Unit>,
    onSendLayoutTexts: (Map<Int, String>) -> Result<Unit>,
    onCloseLayout: () -> Result<Unit>,
    onBack: () -> Unit,
) {
    var mode by remember { mutableStateOf(CommandManager.LayoutMode.LEFT_RIGHT) }
    val texts = remember { mutableStateListOf("左", "右", "左下", "右下") }
    var error by remember { mutableStateOf<String?>(null) }

    val labels = layoutRegionLabels.getValue(mode)
    val used = labels.indices.sumOf { texts[it].encodeToByteArray().size + 4 }

    fun currentTexts(): Map<Int, String> = labels.indices.associateWith { texts[it] }

    fun runAction(result: Result<Unit>) {
        error = result.exceptionOrNull()?.message
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("分割レイアウト (検証用)") },
                actions = {
                    TextButton(
                        onClick = {
                            onCloseLayout()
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
        ) {
            Text(
                text = if (isGlassConnected) {
                    "接続済み：送るだけでグラスの分割レイアウト画面に切り替わります。"
                } else {
                    "未接続：先にメイン画面の「SABERA接続」から接続してください。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (isGlassConnected) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
            Spacer(Modifier.height(14.dp))

            Text("分割", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                CommandManager.LayoutMode.entries.forEach { entry ->
                    OutlinedButton(
                        onClick = { mode = entry },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (entry == mode) "●${entry.value}" else "${entry.value}")
                    }
                    Spacer(Modifier.width(4.dp))
                }
            }
            Text(
                layoutRegionLabels.getValue(mode).joinToString(" / "),
                style = MaterialTheme.typography.bodySmall,
            )

            HorizontalDivider(Modifier.padding(vertical = 14.dp))

            labels.forEachIndexed { region, label ->
                OutlinedTextField(
                    value = texts[region],
                    onValueChange = { texts[region] = it },
                    label = { Text("$label（region $region）") },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
            Text(
                "テキストは約 $used / $LAYOUT_TEXT_BUDGET_BYTES バイト。超えると送信時に弾かれる",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(14.dp))

            Button(
                onClick = { runAction(onSendLayout(mode, currentTexts())) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("分割ごと送る（全領域クリア）")
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { runAction(onSendLayoutTexts(currentTexts())) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("テキストだけ差し替える")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { runAction(onSendLayoutTexts(mapOf(0 to ""))) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("先頭の領域だけ消す")
            }

            Spacer(Modifier.height(20.dp))
            OutlinedButton(
                onClick = { runAction(onCloseLayout()) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("レイアウトを閉じる")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    onCloseLayout()
                    onBack()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("SABERA Study に戻る")
            }

            error?.let { message ->
                Spacer(Modifier.height(14.dp))
                Text(message, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { error = null }) {
                    Text("エラーを消す")
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
