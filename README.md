# SABERA Study

スマート眼鏡 **SABERA** 向けの完全ハンズフリー暗記学習アプリ（SABERA 1 DAY HACKATHON 2026）。

## 主な機能（P0 MVP）
- **SABERA BLE 接続管理**：アプリ内デバイス選択ダイアログから直接ペアリング・自動再接続
- **オートタイマー暗記モード**：設定秒数（3秒 / 5秒 / 8秒）のカウントダウン後に自動で答えをグラスへ表示
- **IMU ハンズフリー判定**：
  - **うなずき（Pitch）** →「覚えた」として次へ
  - **首振り（Yaw）** →「苦手（要復習）」として次へ（±180°折り返し補正・感度3段階切替付き）
- **タッチ補助＆スマホ保険操作**：シングルタップ（答え表示/覚えた）、ダブルタップ（苦手）、長押し（一時停止/再開）、スマホ側プレビュー＆手動ボタン
- **苦手だけ復習**：デッキ完了後に苦手カードだけを再出題
- **プリセット暗記デッキ**：SABERA・XR 豆知識 / 英単語 / 日本史一問一答 / IT・CS 基礎用語

## ビルド＆実機転送（WSL + `win-adb`）

```bash
./gradlew assembleDebug
win-adb install -r app/build/outputs/apk/debug/app-debug.apk
win-adb shell monkey -p com.example.saberastudy -c android.intent.category.LAUNCHER 1
```

## ドキュメント
- [要件定義書](docs/requirements.md)
- [設計書](docs/design.md)
