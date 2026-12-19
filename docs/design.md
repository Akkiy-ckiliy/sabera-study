# SABERA Study（仮）設計書

参照要件定義書：[requirements.md](./requirements.md)

---

## 1. アーキテクチャ設計

4.5 時間の個人開発で迷わず実装・デバッグできるよう、単一モジュールのシンプルな **MVVM + Gateway 構成** を採用する。

```mermaid
flowchart LR
    UI["スマホ UI (Jetpack Compose)"] <--> VM["StudyViewModel (状態管理・タイマー)"]
    VM --> DR["DeckRepository (暗記デッキデータ)"]
    VM <--> SG["SaberaGateway (SDK接続・Canvas描画・イベント購読)"]
    SG --> IMU["ImuGestureDetector (うなずき・首振り判定)"]
    IMU --> VM
    VM <--> VA["VoiceAnswerEngine (P1: 音声回答・正誤判定)"]
    SG <-->|"BLE 5.3 (Sabera App SDK 1.2.0)"| GLASS["SABERA グラス"]
```

### 設計方針
- **単一ソース・オブ・トゥルース**：学習状態（現在の問題・残り秒数・結果）はすべて `StudyViewModel` の `StateFlow<StudyUiState>` で一元管理し、スマホ UI と SABERA グラスの描画を同期させる。
- **グラス未接続でも検証可能**：スマホ画面に現在のグラス表示プレビューと手動操作ボタン（答え表示 / 覚えた / 苦手）を置くことで、ロジックのデバッグやデモ時の保険を兼ねる。
- **SDK 依存の局所化**：Sabera App SDK 呼び出しは `SaberaGateway` に閉じ込め、ビジネスロジックから分離する。

---

## 2. パッケージ・ファイル構成案（当日実装時）

```text
app/src/main/java/com/example/saberastudy/
├── MainActivity.kt              # 権限要求、SdkActivityHost 設定、Compose 画面ホスト
├── model/
│   ├── StudyModels.kt           # FlashCard, StudyDeck, StudyMode, StudyPhase, StudyUiState
│   └── DeckRepository.kt        # プリセット暗記デッキ（英単語・歴史・IT用語）
├── sabera/
│   ├── SaberaGateway.kt         # GlassManager/CommandManager の接続・切断・イベント購読
│   ├── GlassCanvasRenderer.kt   # 576x360 自由配置キャンバス描画・差分更新
│   └── ImuGestureDetector.kt    # pitchDegrees / yawDegrees からのうなずき・首振り検知
├── voice/
│   └── VoiceAnswerEngine.kt     # (P1) 音声認識ラッパー＆表記ゆれ吸収・正誤判定
└── ui/
    ├── StudyViewModel.kt        # 学習ステートマシン、タイマー、苦手復習管理
    └── StudyScreen.kt           # スマホ側コントローラ UI（接続・設定・開始・結果）
```

---

## 3. データモデル設計

```kotlin
data class FlashCard(
    val id: String,
    val question: String,                 // グラス中央に表示する問題（短文）
    val answer: String,                   // グラスに表示する模範解答（短文）
    val acceptableAnswers: List<String> = listOf(answer), // (P1) 音声判定用の許容回答
)

data class StudyDeck(
    val id: String,
    val title: String,                    // 例: "英単語 (基礎)", "日本史 一問一答"
    val languageTag: String = "ja-JP",    // (P1) 音声認識用ロケール
    val cards: List<FlashCard>,
)

enum class StudyMode {
    AUTO_TIMER,                           // P0: タイマー自動めくり + うなずき/首振り
    VOICE_ANSWER,                         // P1: 音声回答 + 自動正誤判定
}

enum class StudyPhase {
    IDLE,                                 // 学習開始前
    QUESTION,                             // 問題表示＆カウントダウン中
    ANSWER_WAIT_JUDGE,                    // 答え表示＆うなずき/首振り待ち (AUTO_TIMER)
    VOICE_RESULT,                         // (P1) 音声正誤結果の一時表示
    FINISHED,                             // 全問終了・結果表示
}

data class StudyUiState(
    val isGlassConnected: Boolean = false,
    val decks: List<StudyDeck> = emptyList(),
    val selectedDeckId: String = "",
    val mode: StudyMode = StudyMode.AUTO_TIMER,
    val timerSeconds: Int = 5,            // 3 / 5 / 8 秒から選択
    val phase: StudyPhase = StudyPhase.IDLE,
    val queue: List<FlashCard> = emptyList(),
    val currentIndex: Int = 0,
    val remainingSeconds: Int = 5,
    val knownCount: Int = 0,
    val weakCardIds: Set<String> = emptySet(),
    val lastVoiceText: String = "",
    val lastVoiceCorrect: Boolean? = null,
    val latestPitch: Float = 0f,          // IMU 調整・デバッグ表示用
    val latestYaw: Float = 0f,
)
```

---

## 4. 状態遷移設計

```mermaid
stateDiagram-v2
    [*] --> IDLE
    IDLE --> QUESTION : 学習開始 (デッキ or 苦手復習)

    state QUESTION {
        [*] --> Counting : カウントダウン開始
    }

    QUESTION --> ANSWER_WAIT_JUDGE : [AUTO_TIMER] 残り0秒 / タップ
    QUESTION --> VOICE_RESULT : [VOICE_ANSWER] 音声認識完了 or タイムアウト

    ANSWER_WAIT_JUDGE --> QUESTION : うなずき(覚えた) / 首振り(苦手) / 次問題あり
    ANSWER_WAIT_JUDGE --> FINISHED : うなずき / 首振り / 最終問題

    VOICE_RESULT --> QUESTION : 2秒経過 / 次問題あり
    VOICE_RESULT --> FINISHED : 2秒経過 / 最終問題

    FINISHED --> QUESTION : 苦手だけ復習 / もう一度
    FINISHED --> IDLE : 終了 (closeCanvas / enterHomePage)
    QUESTION --> IDLE : 中断 (closeCanvas / enterHomePage)
    ANSWER_WAIT_JUDGE --> IDLE : 中断 (closeCanvas / enterHomePage)
```

---

## 5. SABERA グラス画面設計（自由配置キャンバス `576×360`）

公式 SDK `1.2.0` の **自由配置キャンバス（`sendCanvas` / `sendCanvasElements`）** を採用する。
キャンバスは 1 送信あたり **テキスト合計約 190 バイト上限** の制約があるため、要素 ID（`0..7`）を固定割り当てし、**部分更新（`sendCanvasElements`）** を基本とする。

### 5.1 要素 ID・座標割り当て

| Element ID | 用途 | 座標・サイズ (`x, y, w, h`) | 表示例 | 更新タイミング |
| --- | --- | --- | --- | --- |
| `0` | タイマー / 状態 | `(16, 16, 220, 48)` | `[ 05s ]` / `[ 答え ]` | **1秒ごとに差分更新** |
| `1` | 進捗 | `(380, 16, 180, 48)` | `3 / 10` | 問題切替時 |
| `2` | 問題文（メイン） | `(24, 96, 528, 88)` | `ephemeral` | 問題切替時 |
| `3` | 答え / 判定 | `(24, 196, 528, 88)` | `はかない、短命の` | 答え表示時（問題時は `""` で消去） |
| `4` | 操作ガイド | `(24, 304, 528, 44)` | `うなずき:OK  首振り:苦手` | フェーズ切替時 |

### 5.2 描画最適化・バイト数制約対策
- **問題切替時**：まず `sendCanvas()` で問題画面の要素（`id = 0, 1, 2, 4`）を送信（合計 150 バイト以内に収める。超える場合は `sendCanvasElements()` を 1 要素ずつ分割送信）。
- **カウントダウン中（1秒ごと）**：`sendCanvasElements(listOf(CanvasElement(id = 0, ...)))` のみを送る（画面のちらつき防止・BLE キュー詰まり防止）。
- **答え表示時**：`sendCanvasElements()` で `id = 0, 3, 4` だけ差し替える。
- **学習終了・中断時**：`closeCanvas()` および `enterHomePage()` を呼んで表示をクリアする。

---

## 6. IMU ジェスチャー検知設計（うなずき・首振り）

### 6.1 使用する SDK API
- 接続完了時（再接続時も含む）：`commandManager.startImuData()` を呼び出す（切断時にグラス側で止まるため再接続ごとに再実行必須）。
- `commandManager.imuData`（`SharedFlow<CommandManager.ImuData>`）を購読。
- 時間間隔の計算には受信時刻ではなく `data.timestampMs` を使用する（SDK 仕様準拠）。

### 6.2 判定アルゴリズム（シンプル・実機調整しやすい方式）
- 直近 `windowMs = 600ms` のサンプルをリングバッファに保持する。
- `ANSWER_WAIT_JUDGE` フェーズのみ判定を有効化する（問題を読んでいる最中の誤反応を防ぐ）。
- 前回判定から `cooldownMs = 1200ms` 以内は無視する。
- ウィンドウ内の最大値と最小値の差（振れ幅）を計算：
  - **うなずき（覚えた）**：`pitchDelta >= nodPitchThresholdDeg`（初期値 `18°`）かつ `pitchDelta > yawDelta * 1.3f`
  - **首振り（苦手）**：`yawDelta >= shakeYawThresholdDeg`（初期値 `22°`）かつ `yawDelta > pitchDelta * 1.3f`
- 実機装着時の個人差に対応するため、スマホ UI に閾値調整スライダー（または感度：弱 / 標準 / 強）を置けると当日調整が速い。

---

## 7. タッチ操作設計（補助・保険）

`commandManager.gestureEvents` を常時購読する：
- `GestureType.SINGLE_TAP`：
  - `QUESTION` 中 → カウントダウンを飛ばして即座に答え表示
  - `ANSWER_WAIT_JUDGE` 中 → 「覚えた」として次へ（IMU が反応しにくい場合の保険）
- `GestureType.DOUBLE_TAP`：
  - `ANSWER_WAIT_JUDGE` 中 → 「苦手」として次へ
- `GestureType.HOLD`：
  - 学習の一時停止／再開（または `VOICE_ANSWER` モード時の発話トリガー）

---

## 8. 音声回答モード設計（P1）

### 8.1 構成方針
4.5 時間で確実に動かすため、P1 の初期実装では **Android 標準の `SpeechRecognizer`**（API キー不要・低遅延・日本語/英語切替可）を `VoiceAnswerEngine` のデフォルト実装とする。
時間に余裕があり、かつ会場雑音下でグラスマイクの集音精度が十分であれば、Sabera SDK の `startMicStreaming()`（PCM16 / 16kHz）からの入力対応を追加検討する。

### 8.2 正誤判定ロジック
- 認識テキストと `card.acceptableAnswers` の双方を正規化（トリム、小文字化、全角→半角、句読点・記号除去）。
- いずれかの許容回答と完全一致または部分一致すれば **正解（覚えた）**、一致しない場合は **不正解（苦手）** とする。
- グラスに `○ 正解!` または `× 正解: ○○` を 2 秒間表示して次の問題へ自動遷移する。

---

## 9. Android 権限・SDK ライフサイクル設計

### 9.1 `AndroidManifest.xml`
- 必須権限：
  - `android.permission.BLUETOOTH_SCAN`
  - `android.permission.BLUETOOTH_CONNECT`
  - `android.permission.REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE`
  - `android.permission.RECORD_AUDIO`（P1 音声回答モード用）
- 必須サービス：
  - `app.jigglass.ble.BleCompanionDeviceService`（`BIND_COMPANION_DEVICE_SERVICE` / `CompanionDeviceService` intent-filter）

### 9.2 ライフサイクル管理
- `MainActivity.onCreate()` で `SdkActivityHost.showBleDeviceSelectionDialog` を設定し、`onDestroy()` で必ず `null` にクリアする（Activity リーク防止）。
- `manager.connectedDevice.collect` で接続クライアントを取得したら `createCommandManager()` を生成し、`startImuData()`・`gestureEvents` 購読を開始する。
- 切断時（`client == null`）はタイマーを一時停止し、スマホ画面に再接続案内を表示する。
- 学習終了時・画面破棄時は `stopImuData()` と `closeCanvas()` / `enterHomePage()` を呼ぶ。

---

## 10. テスト・検証計画（当日）

| ステップ | 検証内容 | 合格基準 |
| --- | --- | --- |
| 1. 実機接続テスト | 貸与 SABERA と Xperia を BLE 接続 | 選択ダイアログから接続でき、`connected == true` になる |
| 2. キャンバス描画テスト | 問題→タイマー更新→答え表示の 1 サイクル | 文字切れ・バイト超過がなく、右目単眼で快適に読める |
| 3. IMU 感度テスト | 実際にグラスをかけてうなずき・首振り各 5 回 | 誤検知なく 8 割以上意図通りに反応する（必要に応じ閾値微調整） |
| 4. 通しデモテスト | 5問デッキを完全ハンズフリーで完走→苦手復習 | 途中で止まらず終了後にホームへ正常復帰する |
| 5. (P1) 音声テスト | 音声回答モードで 3 問テスト | 会場環境で不安定ならオートタイマーモードをデモのメインにする |
