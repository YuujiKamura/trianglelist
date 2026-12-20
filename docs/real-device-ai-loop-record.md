# TriangleList 実機駆動・操作性検証＆ライブ調整ループ記録

**リポジトリ**: `C:\Users\yuuji\tl-wt-cartridge`（ブランチ `feat/cartridge-layout`）  
**実機検証環境**: Android `SC-53E` (`R5CX71BJKSM`, `com.jpaver.myapplication.perf`, `:app:installPerfDebug`)

---

## 1. 方針と起点

1. **手触り・レスポンスが第一**: 静的テストだけで判断せず、実機を操作・計測しながら改善する。
2. **通常表示をレイアウト相当の可読性へ**: 通常表示の文字サイズ（紙面 `0.250m` の約 `2.52倍` = `0.630m`）でも、重なり回避とローカル編集レスポンス（`runAround ≈ 15ms`）を両立する。
3. **既存環境の保護**: 実機の正規版（`com.paver.myapplication`）はアンインストールせず、`perf` フレーバー（`com.jpaver.myapplication.perf`）を並存させて検証する。

---

## 2. これまでの改修フロー（時系列）

### Step 1: 編集中のレイアウト保持と塗り色再現 (`55e3d486`)
- `MainActivity.refreshPaperPlacementIfVisible()` により、編集・色変更後もレイアウト表示を維持。
- `MyView.kt` / `DxfFileWriter.kt` で `DrawPrim.Hatch` の塗り色を再現。
- 回帰テスト: `AutoLayoutPassFlowRobolectricTest.paperPlacementStaysVisibleAcrossEditsAndColorChange`

### Step 2: 画面縮尺向けクリアランス拡大 (`acade209`)
- **原因特定**: `AppScreenArrangeTest` で紙配置 (`0.250m`, 衝突0) を画面縮尺 (`0.630m`) で描くと衝突が `15件` 発生。
- **対策**: `LabelArrange.run` / `runAround` に `allowExtraClearance = true` を導入（[LabelArrangePolicy.kt](file:///C:/Users/yuuji/tl-wt-cartridge/common/src/commonMain/kotlin/com/jpaver/trianglelist/label/LabelArrangePolicy.kt), [TriangleList.kt](file:///C:/Users/yuuji/tl-wt-cartridge/common/src/commonMain/kotlin/com/jpaver/trianglelist/editmodel/TriangleList.kt), [DimensionPlacer.kt](file:///C:/Users/yuuji/tl-wt-cartridge/common/src/commonMain/kotlin/com/jpaver/trianglelist/label/DimensionPlacer.kt)）。
- **結果**: `samples/8.25_bad.csv` 画面縮尺衝突 `15 → 6`、`runAround = 15.2ms`。

### Step 3: インストール不要のライブ調整機構 (`acade209`)
- [SolverProfile.kt](file:///C:/Users/yuuji/tl-wt-cartridge/common/src/commonMain/kotlin/com/jpaver/trianglelist/label/SolverProfile.kt) に画面調整用パラメータ（`screenExtraLiftLevels`, `screenExtraSlideSteps`, `flagCost`, `liftPerStep`, `slidePerStep`, `neighborMargin`, `screenTextScaleRatio`）を追加し、部分JSON上書き (`fromJson(json, base)`) に対応。
- [MainActivity.kt](file:///C:/Users/yuuji/tl-wt-cartridge/app/src/main/java/com/jpaver/trianglelist/MainActivity.kt)（`BuildConfig.DEBUG` 限定）に `com.jpaver.trianglelist.TUNE_SOLVER` 受信口と `solver_profile.json` 永続化を実装。
- **ライブ切替コマンド**:
```powershell
$json = '{"screenExtraLiftLevels":[5,10],"screenExtraSlideSteps":[0],"flagCost":12.0}'
Set-Content "$env:TEMP\solver_profile.json" $json -Encoding UTF8
adb -s R5CX71BJKSM push "$env:TEMP\solver_profile.json" /sdcard/Android/data/com.jpaver.myapplication.perf/files/solver_profile.json
adb -s R5CX71BJKSM shell am broadcast -a com.jpaver.trianglelist.TUNE_SOLVER -p com.jpaver.myapplication.perf
```

### Step 4: 実機一から操作・お手本再現ハーネス (`62444daa`)
- [MainActivity.kt](file:///C:/Users/yuuji/tl-wt-cartridge/app/src/main/java/com/jpaver/trianglelist/MainActivity.kt) に `com.jpaver.trianglelist.DUMP_STATE`（`live_state.json` 出力：件数、総面積、選択番号、全三角形の辺長・接続・座標）を追加。
- [adb_app_driver.py](file:///C:/Users/yuuji/tl-wt-cartridge/scripts/adb_app_driver.py) を作成：`uiautomator` ベースで View ID 駆動の操作（`dump-ui`, `tap`, `set-text`, `dump-state`, `screenshot`, `compare`）を実現。
- **実証**: `新規作成` から [samples/fan_pizza.csv](file:///C:/Users/yuuji/tl-wt-cartridge/samples/fan_pizza.csv)（10個接続の扇形）をUI操作のみで構築し、`compare` で完全一致（`count=10, area=47.900`）。

### Step 5: レイアウト表示時のレスポンス・操作性修正 (`3c16359d`)
- [MyView.kt](file:///C:/Users/yuuji/tl-wt-cartridge/app/src/main/java/com/jpaver/trianglelist/MyView.kt):
  - `paperHatchPaths` を `showPaperPlacement()` で事前構築し、`onDraw()` 内の毎フレーム `Path()` 生成を撤廃。
  - レイアウト表示中はモデル座標系の `drawShadowTriangle()` / `drawBlinkLine()` を抑止し、`drawPaperPlacement()` 内で選択中番号の丸を黄色枠 (`3f`) で強調。
  - `showPaperPlacement(..., preserveRotation = true)` で編集後リフレッシュ時の回転角リセットを防止。
- [MainActivity.kt](file:///C:/Users/yuuji/tl-wt-cartridge/app/src/main/java/com/jpaver/trianglelist/MainActivity.kt):
  - レイアウト表示中に `paperNumberAt()` が外れた場合、ズレたモデル座標の `nearestEdge()` にフォールバックしないよう修正。

---

## 3. ワーカー（Claude / Codex）への検討・改善依頼観点
今後、別タブのワーカーにUX・操作性・レスポンスの改善案を出させる際の共通視点：
1. **UI入力の手数と発見性**: 例）1辺更新に `editLength*` + `fab_replace` が必須な点、`fab_setB` の自動補完の分かりやすさ。
2. **レイアウト表示中の操作性**: 辺選択・反転・控除・再レイアウト待ち時間（現在全体再計算 `2.7s〜4.3s`）の体感改善（部分更新・インジケータ・通常表示との行き来）。
3. **実機再現ハーネスの拡張**: `adb_app_driver.py` を用いた他サンプル（控除・二重断面・`8.25_bad.csv` 等）でのAI操作テストとUI改善フィードバックループ。
