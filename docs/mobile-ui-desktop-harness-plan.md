# スマホ UI 最速検証基盤計画（KMP `jvmMain` Compose 共有）

作成日: 2026-12-17
目的: Android エミュレータ／実機転送の分単位ループを排し、AI および人間が手元の JVM（Desktop）上でスマホ版 UI の画面構成・ダイアログ・タッチ操作を秒〜ミリ秒単位で検証できるようにする。

---

## 背景と現状

### Desktop プレビューの起動

`.\gradlew.bat :desktop:runMobilePreview` で共有 Compose の試作画面を起動する。画面のボタンとローカル操作の `toggle` は同じ切り替え処理を呼ぶ。起動時に出力されるポートへ TCP で一行送ると、`state` で状態確認、`title <text>` で表示文字変更、`capture` で PNG 保存ができる。接続先は `127.0.0.1`。PNG はタスクの作業ディレクトリにある `build/mobile-preview/screen.png` に保存される。

- `common/build.gradle.kts` ではすでに `org.jetbrains.compose` / `composeCompiler` が `androidJvm` と `jvm("desktop")` に限定して有効化されている（`wasmJs` へ Skiko を入れない設計）。
- 一方で UI 本体（`app/src/main/java/com/jpaver/trianglelist/MainActivity.kt` 158KB、`MyView.kt` 47KB）は Android 固有の View / Activity に残っており、`desktop/src/main/kotlin/Main.kt`（71KB）とは別系統になっている。
- 計算・DXF 出力・自動配置側は `commonMain` 切り出し済みのため `LiveModelCP` でリビルドなし・数十ミリ秒の検証が可能になった。次はスマホ UI 側にも同じ検証速度を持たせる。

---

## 段階計画（3フェーズ）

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
