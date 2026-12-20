#!/usr/bin/env python3
"""ADB + UIAutomator + DUMP_STATE driver for TriangleList real-device AI operation."""

import argparse
import csv
import json
import math
import os
import re
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from pathlib import Path

DEFAULT_ADB = r"F:/Cache/Android/Sdk/platform-tools/adb.exe"
DEFAULT_SERIAL = "R5CX71BJKSM"
DEFAULT_PKG = "com.jpaver.myapplication.perf"


def run_adb(adb: str, serial: str, *args: str, binary: bool = False) -> bytes | str:
    cmd = [adb, "-s", serial, *args]
    res = subprocess.run(cmd, capture_output=True, check=True)
    return res.stdout if binary else res.stdout.decode("utf-8", errors="replace")


def parse_bounds(bounds: str) -> tuple[int, int, int, int] | None:
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds or "")
    if not m:
        return None
    return int(m.group(1)), int(m.group(2)), int(m.group(3)), int(m.group(4))


def fetch_ui_nodes(adb: str, serial: str) -> list[dict]:
    run_adb(adb, serial, "shell", "uiautomator", "dump", "/sdcard/ui.xml")
    xml_text = run_adb(adb, serial, "shell", "cat", "/sdcard/ui.xml")
    root = ET.fromstring(xml_text)
    nodes = []
    for elem in root.iter("node"):
        rid = elem.attrib.get("resource-id", "")
        text = elem.attrib.get("text", "")
        desc = elem.attrib.get("content-desc", "")
        b = parse_bounds(elem.attrib.get("bounds", ""))
        if not b:
            continue
        x1, y1, x2, y2 = b
        short_id = rid.split(":id/")[-1] if ":id/" in rid else rid
        nodes.append(
            {
                "id": short_id,
                "full_id": rid,
                "text": text,
                "desc": desc,
                "clickable": elem.attrib.get("clickable") == "true",
                "bounds": b,
                "cx": (x1 + x2) // 2,
                "cy": (y1 + y2) // 2,
            }
        )
    return nodes


def find_node(nodes: list[dict], query: str) -> dict:
    for n in nodes:
        if n["id"] == query or n["full_id"] == query:
            return n
    for n in nodes:
        if n["text"] == query or n["desc"] == query:
            return n
    raise SystemExit(f"UI element not found: {query!r}")


def cmd_dump_ui(args: argparse.Namespace) -> None:
    nodes = fetch_ui_nodes(args.adb, args.serial)
    for n in nodes:
        if n["id"] or n["text"] or n["desc"]:
            print(f"{n['id'] or '-':<24} ({n['cx']:4d},{n['cy']:4d}) text={n['text']!r} click={n['clickable']}")


def cmd_tap(args: argparse.Namespace) -> None:
    nodes = fetch_ui_nodes(args.adb, args.serial)
    node = find_node(nodes, args.target)
    run_adb(args.adb, args.serial, "shell", "input", "tap", str(node["cx"]), str(node["cy"]))
    print(f"tapped {args.target} at ({node['cx']}, {node['cy']})")


def cmd_set_text(args: argparse.Namespace) -> None:
    nodes = fetch_ui_nodes(args.adb, args.serial)
    node = find_node(nodes, args.target)
    run_adb(args.adb, args.serial, "shell", "input", "tap", str(node["cx"]), str(node["cy"]))
    time.sleep(0.1)
    dels = ["67"] * max(len(node["text"]) + 2, 8)
    run_adb(args.adb, args.serial, "shell", "input", "keyevent", "123", *dels)
    run_adb(args.adb, args.serial, "shell", "input", "text", args.value)
    if args.enter:
        run_adb(args.adb, args.serial, "shell", "input", "keyevent", "KEYCODE_ENTER")
    print(f"set {args.target} = {args.value!r}")


def pull_live_state(adb: str, serial: str, pkg: str) -> dict:
    run_adb(adb, serial, "shell", "am", "broadcast", "-a", "com.jpaver.trianglelist.DUMP_STATE", "-p", pkg)
    time.sleep(0.25)
    remote = f"/sdcard/Android/data/{pkg}/files/live_state.json"
    with tempfile.NamedTemporaryFile(delete=False, suffix=".json") as tmp:
        tmp_path = tmp.name
    try:
        run_adb(adb, serial, "pull", remote, tmp_path)
        return json.loads(Path(tmp_path).read_text(encoding="utf-8"))
    finally:
        if os.path.exists(tmp_path):
            os.remove(tmp_path)


def cmd_dump_state(args: argparse.Namespace) -> None:
    state = pull_live_state(args.adb, args.serial, args.pkg)
    print(json.dumps(state, ensure_ascii=False, indent=2))


def cmd_wait_idle(args: argparse.Namespace) -> None:
    deadline = time.time() + args.timeout
    while time.time() < deadline:
        state = pull_live_state(args.adb, args.serial, args.pkg)
        if not state.get("relayoutBusy", False):
            print(f"idle view={state.get('view', 'unknown')} count={state.get('count')}")
            return
        time.sleep(0.25)
    raise SystemExit(f"Timed out waiting for relayoutBusy=false ({args.timeout}s)")


def cmd_screenshot(args: argparse.Namespace) -> None:
    data = run_adb(args.adb, args.serial, "exec-out", "screencap", "-p", binary=True)
    Path(args.out).write_bytes(data)
    print(f"saved {args.out} ({len(data)} bytes)")


def heron_area(a: float, b: float, c: float) -> float:
    s = (a + b + c) / 2.0
    v = s * (s - a) * (s - b) * (s - c)
    return math.sqrt(v) if v > 0 else 0.0


def load_ref_triangles(csv_path: str, limit: int | None) -> list[dict]:
    rows = []
    raw = Path(csv_path).read_bytes()
    text = None
    for enc in ("utf-8-sig", "cp932"):
        try:
            text = raw.decode(enc)
            break
        except UnicodeDecodeError:
            continue
    if text is None:
        text = raw.decode("utf-8", errors="replace")
    for row in csv.reader(text.splitlines()):
        if not row or not row[0].strip().isdigit():
            continue
        num = int(row[0].strip())
        try:
            a, b, c = float(row[1]), float(row[2]), float(row[3])
            p_idx, s_idx = 4, 5
        except ValueError:
            a, b, c = float(row[2]), float(row[3]), float(row[4])
            p_idx, s_idx = 5, 6
        parent = int(row[p_idx]) if len(row) > p_idx and row[p_idx].strip().lstrip("-").isdigit() else 0
        side = int(row[s_idx]) if len(row) > s_idx and row[s_idx].strip().lstrip("-").isdigit() else 0
        rows.append({"num": num, "a": a, "b": b, "c": c, "parent": parent, "side": side, "area": heron_area(a, b, c)})
    return rows[:limit] if limit else rows


def cmd_compare(args: argparse.Namespace) -> None:
    ref = load_ref_triangles(args.ref_csv, args.limit)
    state = pull_live_state(args.adb, args.serial, args.pkg)
    cur = state.get("triangles", [])
    ref_area = sum(r["area"] for r in ref)
    cur_area = state.get("area", 0.0)
    print(f"count: cur={len(cur)} ref={len(ref)} | area: cur={cur_area:.3f} ref={ref_area:.3f} diff={cur_area - ref_area:+.3f}")
    mismatches = 0
    for i in range(max(len(cur), len(ref))):
        c = cur[i] if i < len(cur) else None
        r = ref[i] if i < len(ref) else None
        if c is None or r is None:
            print(f"  [#{i+1}] MISSING cur={c is not None} ref={r is not None}")
            mismatches += 1
            continue
        da = abs(c["a"] - r["a"])
        db = abs(c["b"] - r["b"])
        dc = abs(c["c"] - r["c"])
        same_conn = (c["parent"] <= 0 and r["parent"] <= 0) or (c["parent"] == r["parent"] and c["side"] == r["side"])
        if max(da, db, dc) > 0.015 or not same_conn:
            print(
                f"  [#{r['num']}] DIFF cur=(a={c['a']},b={c['b']},c={c['c']},p={c['parent']},s={c['side']}) "
                f"ref=(a={r['a']},b={r['b']},c={r['c']},p={r['parent']},s={r['side']})"
            )
            mismatches += 1
    if mismatches == 0:
        print("MATCH: all triangles match reference!")
    else:
        sys.exit(1)


def main() -> None:
    p = argparse.ArgumentParser(description="ADB driver for TriangleList real-device AI operation")
    p.add_argument("--adb", default=DEFAULT_ADB)
    p.add_argument("--serial", default=DEFAULT_SERIAL)
    p.add_argument("--pkg", default=DEFAULT_PKG)
    sub = p.add_subparsers(dest="cmd", required=True)

    sub.add_parser("dump-ui").set_defaults(func=cmd_dump_ui)
    s_tap = sub.add_parser("tap")
    s_tap.add_argument("target")
    s_tap.set_defaults(func=cmd_tap)

    s_txt = sub.add_parser("set-text")
    s_txt.add_argument("target")
    s_txt.add_argument("value")
    s_txt.add_argument("--no-enter", dest="enter", action="store_false")
    s_txt.set_defaults(func=cmd_set_text, enter=True)

    sub.add_parser("dump-state").set_defaults(func=cmd_dump_state)

    s_wait = sub.add_parser("wait-idle")
    s_wait.add_argument("--timeout", type=float, default=10.0)
    s_wait.set_defaults(func=cmd_wait_idle)

    s_shot = sub.add_parser("screenshot")
    s_shot.add_argument("out")
    s_shot.set_defaults(func=cmd_screenshot)

    s_cmp = sub.add_parser("compare")
    s_cmp.add_argument("ref_csv")
    s_cmp.add_argument("--limit", type=int, default=None)
    s_cmp.set_defaults(func=cmd_compare)

    args = p.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
