# trianglelist カートリッジ式自動配置 設計仕様（3役割討論まとめ）

- **作成日**: 2026-12-15
- **執筆**: Gemini CLI（KMPアーキテクチャ役 / 土木図面・CAD品質役 / チューニングUX役の3役割による2ラウンド設計討論の統合）
- **関連DB**: `I:\マイドライブ\工事書類台帳\展開図データベース\tenkaizu.sqlite`

---

## 1. 解決したい課題
1. 寸法値（`DimensionPlacer`）、番号丸（`LabelPlacer`）、継ぎ目サイン（`RouteSeamSigns`）、控除旗（`RouteDeductionFlags`）などが別系統の配置ロジックに分かれており、統一的な干渉解決がしづらい。
2. 配置アルゴリズムや重み調整のたびにリビルドが必要で、実図面に対する試行錯誤のサイクルが重い。

---

## 2. 合意された設計方針

### 2-1. リビルドなし差し替え方式：`(A + C)` ハイブリッド
- **`(B)` 組み込みスクリプト/DSL は不採用**: `wasmJs` バンドル肥大、ホットループ性能劣化、独自DSL保守コスト・文字実寸乖離リスクが大きいため却下。
- **実験・チューニング時（Desktop / CLI）＝ `(A)` 外部プロセス型カートリッジ**:
  - `jvmMain` から `stdin = PlacementScene JSON` / `stdout = PlacementResult JSON` で外部コマンド（Python / JS / Rust 等）を呼び出す。
  - パラメータだけでなく**探索アルゴリズム自体をリビルドゼロで差し替え可能**。
- **本番・Android・`wasmJs` ＝ `(C)` 内蔵 `CartridgeRegistry`**:
  - `tenkaizu.sqlite` の提出コーパスで検証・合格したロジックのみを `commonMain` の純粋 Kotlin 戦略として昇格させる。

### 2-2. 処理パイプライン（「紙面縮尺」起点 ＋ 品質防波堤）
1. **紙面・縮尺確定**: 用紙サイズ・縮尺 `scaleDen`・帯回転（`angle`, `viewRight`）・基準文字高 `textHeight` を確定。
2. **固定規約レイヤ（合法候補生成）**:
   - `DimensionPlacer`・`RouteDeductionFlags`・`RouteSeamSigns` 等が、図面規約（`OUTER`/`INNER`、`verticalDxf`、番号丸の自三角形内 `TIPS` 保証、継ぎ目サインの延長線拘束、`isMovedByUser` 手動配置保護）と実寸BBox（`TextFit`/`CapHeight`）を計算し、`PlacementScene` を構築。
   - **アンチパターン回避**: 候補評価のために `Triangle` 本体を一時ミューテーションする手法や、`LabelArrangePolicy.enabled` のようなグローバル可変 `object` は廃止する。
3. **カートリッジ実行（`PlacementSolver`）**:
   - カートリッジが返せるのは**合法候補インデックスの選択（`choices: { itemId -> candidateIndex }`）のみ**。
   - 自由座標移動や `verticalDxf` 改変を禁止することで、外部ロジックへ差し替えても DXF 整合と図面規約が壊れない防波堤とする。
4. **検証・同一経路出力**:
   - 共通バリデータが未知インデックスや `lockedByUser` 違反を即拒否した上で適用し、Desktop ビューワ（CP）と本番 DXF 出力（`WebDrawingExport.buildDxfText`）の設定解決を `common` 側に1本化する。

---

## 3. JSON 境界仕様（骨子）

### `PlacementScene`（固定規約レイヤ → カートリッジ）
```json
{
  "schemaVersion": 1,
  "sheet": { "paper": "A3", "scaleDen": 50, "textHeight": 3.5, "viewRight": 1.0 },
  "obstacles": {
    "segments": [],
    "circles": [],
    "boxes": []
  },
  "items": [
    {
      "id": "tri12:dimA",
      "kind": "dim",
      "lockedByUser": false,
      "initialIndex": 0,
      "candidates": [
        { "index": 0, "boxes": [], "leaders": [], "preference": 0.0 }
      ]
    }
  ]
}
```

### `PlacementResult`（カートリッジ → 固定規約レイヤ）
```json
{
  "cartridgeId": "external-python-v1",
  "elapsedMs": 42,
  "choices": {
    "tri12:dimA": 2
  }
}
```

---

## 4. 最小実装ロードマップ（3ステップ）
1. **Step 1（`commonMain` 純粋境界化）**: `PlacementScene` / `PlacementResult` / `PlacementSolver` IF を定義し、評価時の `Triangle` 一時書き換えとグローバル `LabelArrangePolicy` を廃止。
2. **Step 2（`jvmMain` 外部実行口＋CP/CLI接続）**: `Main.kt` CP（`solver cmd` / `arrange`）と `AutoLayoutDxfMain` CLI（`--solver-cmd`）へ接続し、既存の `boxes on` / `overlaps` / `capture` で即比較可能にする。
3. **Step 3（`tenkaizu.sqlite` ベンチ＆昇格）**: `tenkaizu.sqlite` の提出相当データ群に対して組込 vs 外部ソルバーを一括採点（`DxfOverlapAnalyzer` / `PlacementStats`）し、勝ったロジックのみ `commonMain` へ昇格させる。
