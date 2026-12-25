"""品質の関所。全テストの結果 (JUnit XML) を読み、1 つでも欠けていれば止める。

  python scripts/quality_gate.py results     全モジュールが失敗 0 で、台帳の再現テストが全部走って通ったか
  python scripts/quality_gate.py fixes       不具合を直したコミットに、テストの変更があるか
"""
import glob
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MODULES = {
    "common": "common/build/test-results/desktopTest",
    "app": "app/build/test-results/testDevDebugUnitTest",
    "desktop": "desktop/build/test-results/test",
}
START = "12399a82"  # この仕組みを入れる前のコミットは見ない
FIX = re.compile(r"直す|直し|不具合|修正|^fix", re.I)
SOURCE = re.compile(r"src/(main|commonMain|jvmMain|androidMain)/.*\.kt$")
TEST = re.compile(r"src/\w*[tT]est/|^quality/")


def read_results(root):
    """(モジュール → 件数, 失敗, 通ったテスト {クラス, クラス.関数})"""
    counts, failed, passed, bad = {}, [], set(), set()
    for module, folder in MODULES.items():
        counts[module] = 0
        for path in glob.glob(str(root / folder / "*.xml")):
            for case in ET.parse(path).getroot().iter("testcase"):
                counts[module] += 1
                cls = case.get("classname", "").rsplit(".", 1)[-1]
                name = f"{cls}.{re.split(r'[\[(]', case.get('name', ''))[0]}"
                if case.find("failure") is not None or case.find("error") is not None:
                    failed.append(f"{module} {name}")
                    bad |= {cls, name}
                elif case.find("skipped") is None:
                    passed |= {cls, name}
    return counts, failed, passed - bad


def check_results(root=ROOT):
    counts, failed, passed = read_results(root)
    problems = [f"テストの結果が無い: {m}" for m, n in counts.items() if n == 0]
    problems += [f"失敗: {f}" for f in failed]
    rows = [r.split("\t") for r in (root / "quality/defects.tsv").read_text(encoding="utf-8").splitlines() if r and r[0] != "#"]
    for row in rows:
        tests = row[2].split() if len(row) == 3 else []
        if not tests:
            problems.append(f"再現テストが書かれていない: {row[0]}")
        problems += [f"再現テストが走っていないか通っていない: {t} ({row[0]})" for t in tests if t not in passed]
    print("件数", counts, "台帳", len(rows), "件")
    return problems


def check_fixes(start=START):
    git = lambda *a: subprocess.run(["git", *a], cwd=ROOT, capture_output=True, text=True, encoding="utf-8", check=True).stdout
    problems = []
    for line in git("log", "--no-merges", "--format=%h %s", f"{start}..HEAD").splitlines():
        sha, subject = line.split(" ", 1)
        files = git("show", "--name-only", "--format=", sha).split()
        if FIX.search(subject) and any(map(SOURCE.search, files)) and not any(map(TEST.search, files)):
            problems.append(f"直したのにテストが無い: {line}")
    return problems


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    found = {"results": check_results, "fixes": check_fixes}[sys.argv[1]]()
    print("\n".join(found) or "OK")
    sys.exit(bool(found))
