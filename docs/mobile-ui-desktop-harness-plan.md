# スマホ UI 最速検証基盤計画（KMP `jvmMain` Compose 共有）

作成日: 2026-12-17
目的: Android エミュレータ／実機転送の分単位ループを排し、AI および人間が手元の JVM（Desktop）上でスマホ版 UI の画面構成・ダイアログ・タッチ操作を秒〜ミリ秒単位で検証できるようにする。

---

## 背景と現状

### Android画面のライブ操作

PowerShellで `$env:TRIANGLELIST_LIVE_ACTIVITY='1'` を設定し、`.\gradlew.bat :app:testDevDebugUnitTest --tests '*interactiveAndroidWindow*'` を実行する。 `app/build/mobile-activity-journey/live-url.txt` に出力されたローカルURLを開くと、Android版の `MainActivity` がその場で描く画面をクリックできる。座標はAndroidのタップとして送られる。終了ボタンでテストランナーを終了できる。

Android版の画面と操作は、既存のRobolectricとRoborazziを使ってPCで確認できる。以下はアプリ本体の `MainActivity` を起動し、DXF出力比較と画面再生成、辺の選択と図形編集を実行する。

```powershell
.\gradlew.bat :app:testDevDebugUnitTest --tests '*MainActivityDesktopJourneyTest' --tests '*EdgeJourneyTest' '-Proborazzi.test.record=true'
```

出力比較と復元の画像は `app/build/mobile-activity-journey/`、図形編集の画像は `app/build/reports/edge-journey/` に出力される。CSV選択はシステムの戻り値をテストで渡す。自由なマウス操作を受けるウィンドウは別途必要。

### Desktop プレビューの起動

`.\gradlew.bat :desktop:runMobilePreview` で共有 Compose の試作画面を起動する。画面のボタンとローカル操作の `toggle` は同じ切り替え処理を呼ぶ。起動時に出力されるポートへ TCP で一行送ると、`state` で状態確認、`title <text>` で表示文字変更、`capture` で PNG 保存ができる。接続先は `127.0.0.1`。PNG はタスクの作業ディレクトリにある `build/mobile-preview/screen.png` に保存される。

- `common/build.gradle.kts` ではすでに `org.jetbrains.compose` / `composeCompiler` が `androidJvm` と `jvm("desktop")` に限定して有効化されている（`wasmJs` へ Skiko を入れない設計）。
- 一方で UI 本体（`app/src/main/java/com/jpaver/trianglelist/MainActivity.kt` 158KB、`MyView.kt` 47KB）は Android 固有の View / Activity に残っており、`desktop/src/main/kotlin/Main.kt`（71KB）とは別系統になっている。
- 計算・DXF 出力・自動配置側は `commonMain` 切り出し済みのため `LiveModelCP` でリビルドなし・数十ミリ秒の検証が可能になった。次はスマホ UI 側にも同じ検証速度を持たせる。

---

## 段階計画（3フェーズ）

共有ファイル形式を確認するには、Desktop プレビューの制御ポートへ `screen share` を送り、`select .csv,.dxf` で選択を変える。 `capture share.png` で表示を保存できる。 `confirm` は選択した形式を返し、比較画面へ戻る。Android では同じ画面から既存のメール送信・共有処理へ進む。

### Phase 1: `jvmMain` 共有開通 ＋ スマホ縦枠ランチャー（既存アプリ無変更）
1. `common/build.gradle.kts` に Android / Desktop 共有の `jvmMain` ソースセットを追加し、`compose` 依存を乗せる（`wasmJs` への影響なしをテストで確認）。
2. `desktop` にスマホ縦画面サイズ（`412×915 dp` 相当）で起動するランチャー（`MobilePreviewMain.kt`）を追加。
3. 外部（AI / CLI）から画面状態注入・タップ／クリック操作・PNG スクリーンショット保存を叩けるローカルソケット／CP 口を付ける。
- **完了条件**: `MainActivity` 無変更のまま、Desktop 上でスマホ縦枠 Compose 画面が起動し、操作→PNG 出力ができること。

### Phase 2: ダイアログ・メニュー・プレビューの `jvmMain` 移設
1. `MainActivity.kt` 内の修正頻度が高い UI（保存・共有メニュー、オートレイアウト比較ダイアログ、課金・復旧導線、DXF プレビュー切替）を `jvmMain` の `@Composable` ＋状態クラス（`MobileUiState`＋コールバック）へ切り出す。
2. `MainActivity` からは `ComposeView` でその `@Composable` を呼び、`MobilePreviewMain`（Desktop）からも同じ `@Composable` を呼ぶ。
- **完了条件**: スマホで表示されるダイアログ・メニュー・プレビュー切替を、`MobilePreviewMain` と `Robolectric` の双方で実機なし・数秒で確認できること。

### Phase 3: `MyView` キャンバス操作の Compose 化
1. `MyView.kt` の図形描画・パン／ズーム・タップ選択を `jvmMain` の Compose `Canvas` に移し、Android / Desktop 間で同じ入力・描画を共有する。
2. CSV 読込 → 図形タップ・手動配置調整 → 自動レイアウトプレビュー → 保存までの一連のインタラクションを Desktop ランチャー＋CP で自動実行可能にする。
- **完了条件**: 主要ユースケース一式をエミュレータ・実機なしで AI が数秒で操作・視覚検証できること。
