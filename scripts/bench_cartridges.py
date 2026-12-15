#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Benchmark Builtin vs External Cartridge Solvers across sample / historical CSVs."""

import math
import os
import subprocess
import sys
import time
from pathlib import Path


def count_dxf_text_overlaps(dxf_path: Path) -> tuple[int, int]:
    """Count total TEXT/MTEXT entities and approximate OBB overlap pairs in DXF."""
    raw = dxf_path.read_text(encoding="cp932", errors="replace").splitlines()
    texts = []
    i, n = 0, len(raw)
    in_ent = False
    cur_type = None
    cur = {}

    def flush():
        nonlocal cur_type, cur
        if cur_type in ("TEXT", "MTEXT") and cur.get(1):
            x, y = float(cur.get(10, 0)), float(cur.get(20, 0))
            h = float(cur.get(40, 10))
            rot = float(cur.get(50, 0))
            txt = str(cur.get(1, "")).replace("\\P", " ")
            w = max(h * 0.6, len(txt) * h * 0.65)
            rad = math.radians(rot)
            cx = x + (w * 0.5) * math.cos(rad) - (h * 0.5) * math.sin(rad)
            cy = y + (w * 0.5) * math.sin(rad) + (h * 0.5) * math.cos(rad)
            texts.append((cx, cy, w, h))
        cur_type = None
        cur = {}

    while i + 1 < n:
        cs, val = raw[i].strip(), raw[i + 1].strip()
        i += 2
        if not cs.lstrip("-").isdigit():
            continue
        code = int(cs)
        if code == 2 and val == "ENTITIES":
            in_ent = True
            continue
        if not in_ent:
            continue
        if code == 0:
            flush()
            if val == "ENDSEC":
                break
            cur_type = val
            continue
        if code in (10, 20, 40, 50):
            try:
                cur[code] = float(val)
            except ValueError:
                pass
        elif code == 1:
            cur[1] = cur.get(1, "") + val
    flush()

    pairs = 0
    for a_i in range(len(texts)):
        ax, ay, aw, ah = texts[a_i]
        ra = math.hypot(aw, ah) * 0.45
        for b_i in range(a_i + 1, len(texts)):
            bx, by, bw, bh = texts[b_i]
            rb = math.hypot(bw, bh) * 0.45
            if math.hypot(ax - bx, ay - by) < (ra + rb) * 0.65:
                pairs += 1
    return len(texts), pairs


def run_cli(repo: Path, csv_path: Path, out_dxf: Path, solver_cmd: str | None) -> float:
    env = os.environ.copy()
    if solver_cmd:
        env["TRIANGLELIST_SOLVER_CMD"] = solver_cmd
    else:
        env.pop("TRIANGLELIST_SOLVER_CMD", None)
    gradlew = repo / ("gradlew.bat" if os.name == "nt" else "gradlew")
    t0 = time.time()
    res = subprocess.run(
        [str(gradlew), ":desktop:autoLayoutDxf", f"--args={csv_path} {out_dxf}", "--console=plain"],
        cwd=str(repo),
        env=env,
        capture_output=True,
        text=True,
    )
    if res.returncode != 0:
        raise RuntimeError((res.stderr or res.stdout)[-400:])
    return time.time() - t0


def main():
    repo = Path(__file__).resolve().parent.parent
    out_dir = repo / "build" / "bench-cartridge"
    out_dir.mkdir(parents=True, exist_ok=True)
    solver = repo / "scripts" / "human_rhythm_solver.py"
    solver_cmd = f'"{sys.executable}" "{solver}"'

    targets = [
        repo / "samples" / "8.25_bad.csv",
        repo / "desktop" / "sample" / "sample_triangles.csv",
        Path(r"I:\マイドライブ\過去の現場_下請\路線4450内坪井町\0富合セブン前歩道.csv"),
        Path(r"I:\マイドライブ\過去の現場_下請\瀬田熊本線\3.17 歩道部1.csv"),
    ]

    print(f"{'Sample':<26} | {'Builtin (txt/ov/sec)':<22} | {'HumanRhythm (txt/ov/sec)':<24}")
    print("-" * 80)
    for csv_p in targets:
        if not csv_p.is_file():
            print(f"{csv_p.name:<26} | SKIP (not found)")
            continue
        safe_stem = csv_p.stem.replace(" ", "_").replace("　", "_")
        local_csv = out_dir / f"{safe_stem}.csv"
        local_csv.write_bytes(csv_p.read_bytes())
        b_dxf = out_dir / f"{safe_stem}_builtin.dxf"
        e_dxf = out_dir / f"{safe_stem}_human.dxf"
        bt = run_cli(repo, local_csv, b_dxf, None)
        et = run_cli(repo, local_csv, e_dxf, solver_cmd)
        b_cnt, b_ov = count_dxf_text_overlaps(b_dxf)
        e_cnt, e_ov = count_dxf_text_overlaps(e_dxf)
        print(f"{csv_p.name:<26} | {b_cnt:>4} / {b_ov:>3} / {bt:>5.1f}s    | {e_cnt:>4} / {e_ov:>3} / {et:>5.1f}s")


if __name__ == "__main__":
    main()
