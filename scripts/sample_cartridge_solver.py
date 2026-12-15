#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Sample external cartridge solver for trianglelist (stdin=PlacementScene JSON, stdout=PlacementResult JSON).
Edit this script to swap placement logic without rebuilding Kotlin.
"""

import json
import sys
import time


def boxes_overlap(a, b, pad=0.0):
    # Axis-aligned coarse check using bounding box of rotated box [cx, cy, w, h, rotDeg]
    ax, ay, aw, ah = a[0], a[1], a[2] + pad, a[3] + pad
    bx, by, bw, bh = b[0], b[1], b[2] + pad, b[3] + pad
    return abs(ax - bx) * 2.0 < (aw + bw) and abs(ay - by) * 2.0 < (ah + bh)


def main():
    t0 = time.time()
    scene = json.load(sys.stdin)
    obs_boxes = scene.get("obstacles", {}).get("boxes", [])
    items = scene.get("items", [])
    text_h = max(1.0, float(scene.get("textHeightMm", 10.0)))
    pad = text_h * 0.05

    placed_boxes = list(obs_boxes)
    choices = {}

    for item in items:
        cands = item.get("candidates", [])
        if not cands:
            continue
        best_idx = item.get("initial", 0)
        best_score = float("inf")
        for cand in cands:
            idx = cand["index"]
            pref = float(cand.get("preference", 0.0))
            hits = 0
            for b in cand.get("boxes", []):
                for ob in placed_boxes:
                    if boxes_overlap(b, ob, pad):
                        hits += 1
            score = hits * 100.0 + pref
            if score < best_score:
                best_score = score
                best_idx = idx
        choices[item["id"]] = best_idx
        for b in cands[best_idx].get("boxes", []):
            placed_boxes.append(b)

    elapsed_ms = int((time.time() - t0) * 1000)
    json.dump(
        {
            "cartridgeId": "python:greedy-sample-v1",
            "elapsedMs": elapsed_ms,
            "choices": choices,
        },
        sys.stdout,
    )


if __name__ == "__main__":
    main()
