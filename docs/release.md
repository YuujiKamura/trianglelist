# 公開の手順と、安定版の見分け方

**安定版 = `v<版>` の tag が付いた版。** 下の関所を全部通った時だけ、公開の処理が付ける。有償版と無償版は、いつも同じ版を一緒に出す。
ただし `step=both` (既定) は内部テストから一般公開まで一度に出し、関所 6 を確かめずに tag `v<版>` を付ける。

| 順 | 関所 | 止める物 |
|---|---|---|
| 1 | 全モジュールのテストが失敗 0 | Android CI |
| 2 | 起きた不具合の再現テスト (`quality/defects.tsv`) が全部走って通る | Android CI |
| 3 | 不具合を直したコミットにテストがある | Android CI |
| 4 | 実際の図面 5 件が前の版と同じ形で開き、題名と計算書の面積が合い、開き直しても同じ (`StableDrawingTest`) | Android CI |
| 5 | 有償・無償とも内部テストへ出せる | Publish (`step=internal`) |
| 6 | 実機で下の表を通し、印 (`checked/<versionCode>`) を付ける | Publish (`step=production`) が印を確かめる |

## 不具合が起きたら
1. 直す前に、落ちる再現テストを書く。
2. 直して、`quality/defects.tsv` に 1 行足す。

## 出す
一度に出す場合 (実機の印は確かめない):
```
gh workflow run android-release.yml --ref main -f step=both
```

実機で確かめてから出す場合:
```
gh workflow run android-release.yml --ref main -f step=internal
# 実機で確かめたら、内部テストへ出したコミットに印を付ける。本文に確かめた内容と端末を書く
git tag -a checked/<versionCode> internal/<versionCode>^{commit} -m "SC-53E: 1〜6 を確認"
git push origin checked/<versionCode>
gh workflow run android-release.yml --ref main -f step=production
```

`step=production` は main から起動する。出すのは main の先頭ではなく、内部テストへ出した最新のコミット。
出した後、有償・無償とも載ったかを Play に直接聞き (`scripts/play_track.py`)、両方載っていた時だけ tag `v<版>` を付ける。

## 実機で通す表
1. 前の版の図面が残っている状態で更新し、開く。面積と形が同じ
2. 三角形を足す、直す、回す、戻す
3. 控除を円と四角で 2 つ以上置き、最後の 1 つを直す。ほかの控除は変わらない
4. 暗い表示に切り替える、閉じて開き直す。図形・控除・面積が同じ
5. 計算書 (XLSX) を開く。題名の面積と合計が同じ
6. DXF か PDF を保存し、開いて形と寸法を目で見る
