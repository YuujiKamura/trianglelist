#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Human-rhythm external cartridge solver for trianglelist.

Reads PlacementScene JSON from stdin, writes PlacementResult JSON to stdout.
Design principles derived from historical manual placements:
1. Accurate OBB (SAT) overlap & leader-segment crossing checks.
2. Prefer staying close to own edge (flip/low-preference) over excessive lifts/flags.
3. Coordinate-descent refinement pass after initial greedy placement to resolve
   chain collisions without rebuilding Kotlin.
"""

import json
import math
import sys
import time


def obb_corners(box):
    cx, cy, w, h, rot_deg = box
    hw, hh = w * 0.5, h * 0.5
    rad = math.radians(rot_deg)
    c, s = math.cos(rad), math.sin(rad)
    local = ((-hw, -hh), (hw, -hh), (hw, hh), (-hw, hh))
    return [(cx + lx * c - ly * s, cy + lx * s + ly * c) for lx, ly in local]


def obb_radius(box):
    return math.hypot(box[2], box[3]) * 0.5


def sat_overlap_depth(a, b, pad=0.0):
    ar = obb_radius(a) + pad
    br = obb_radius(b) + pad
    if math.hypot(a[0] - b[0], a[1] - b[1]) > ar + br:
        return 0.0
    ca = obb_corners((a[0], a[1], a[2] + pad, a[3] + pad, a[4]))
    cb = obb_corners((b[0], b[1], b[2] + pad, b[3] + pad, b[4]))
    axes = []
    for pts in (ca, cb):
        for i in range(2):
            dx = pts[i + 1][0] - pts[i][0]
            dy = pts[i + 1][1] - pts[i][1]
            ln = math.hypot(dx, dy)
            if ln > 1e-9:
                axes.append((-dy / ln, dx / ln))
    min_ov = float("inf")
    for ax, ay in axes:
        pa = [p[0] * ax + p[1] * ay for p in ca]
        pb = [p[0] * ax + p[1] * ay for p in cb]
        ov = min(max(pa), max(pb)) - max(min(pa), min(pb))
        if ov <= 0.0:
            return 0.0
        if ov < min_ov:
            min_ov = ov
    return min_ov


def seg_cross(p1, p2, q1, q2):
    rx, ry = p2[0] - p1[0], p2[1] - p1[1]
    sx, sy = q2[0] - q1[0], q2[1] - q1[1]
    den = rx * sy - ry * sx
    if abs(den) < 1e-12:
        return False
    qpx, qpy = q1[0] - p1[0], q1[1] - p1[1]
    u = (qpx * sy - qpy * sx) / den
    v = (qpx * ry - qpy * rx) / den
    return 1e-6 < u < 1.0 - 1e-6 and 1e-6 < v < 1.0 - 1e-6


def seg_hits_box(seg, box):
    p1 = (seg[0], seg[1])
    p2 = (seg[2], seg[3])
    cx, cy, w, h, rot_deg = box
    rad = math.radians(-rot_deg)
    c, s = math.cos(rad), math.sin(rad)

    def to_local(pt):
        dx, dy = pt[0] - cx, pt[1] - cy
        return (dx * c - dy * s, dx * s + dy * c)

    a = to_local(p1)
    b = to_local(p2)
    hw, hh = w * 0.5, h * 0.5
    if max(a[0], b[0]) < -hw or min(a[0], b[0]) > hw:
        return False
    if max(a[1], b[1]) < -hh or min(a[1], b[1]) > hh:
        return False
    edges = [((-hw, -hh), (hw, -hh)), ((hw, -hh), (hw, hh)), ((hw, hh), (-hw, hh)), ((-hw, hh), (-hw, -hh))]
    return any(seg_cross(a, b, e1, e2) for e1, e2 in edges) or (-hw <= a[0] <= hw and -hh <= a[1] <= hh)


def seg_hits_circle(seg, circle):
    x1, y1, x2, y2 = seg
    cx, cy, r = circle
    dx, dy = x2 - x1, y2 - y1
    l2 = dx * dx + dy * dy
    if l2 < 1e-12:
        return math.hypot(cx - x1, cy - y1) < r
    t = max(0.0, min(1.0, ((cx - x1) * dx + (cy - y1) * dy) / l2))
    px, py = x1 + t * dx, y1 + t * dy
    return math.hypot(cx - px, cy - py) < r * 0.92


def point_seg_dist(px, py, x1, y1, x2, y2):
    dx, dy = x2 - x1, y2 - y1
    l2 = dx * dx + dy * dy
    if l2 < 1e-12:
        return math.hypot(px - x1, py - y1)
    u = max(0.0, min(1.0, ((px - x1) * dx + (py - y1) * dy) / l2))
    return math.hypot(px - (x1 + u * dx), py - (y1 + u * dy))


def point_in_triangle(px, py, verts):
    (x1, y1), (x2, y2), (x3, y3) = verts
    d1 = (px - x2) * (y1 - y2) - (x1 - x2) * (py - y2)
    d2 = (px - x3) * (y2 - y3) - (x2 - x3) * (py - y3)
    d3 = (px - x1) * (y3 - y1) - (x3 - x1) * (py - y1)
    has_neg = (d1 < 0) or (d2 < 0) or (d3 < 0)
    has_pos = (d1 > 0) or (d2 > 0) or (d3 > 0)
    return not (has_neg and has_pos)


def offset_toward(px, py, tx, ty, dist):
    dx, dy = tx - px, ty - py
    ln = math.hypot(dx, dy)
    if ln < 1e-9:
        return (px, py)
    return (px + dx / ln * dist, py + dy / ln * dist)


def synthesize_circle_candidates(items, triangles):
    tri_by_num = {int(t["num"]): t for t in triangles if "num" in t}
    synth_coords = {}
    for idx, it in enumerate(items):
        item_id = it.get("id", "")
        if not item_id.startswith("circle:"):
            continue
        try:
            num = int(item_id.split(":", 1)[1])
        except ValueError:
            continue
        tri = tri_by_num.get(num)
        if not tri or tri.get("circleMovedByUser"):
            continue
        verts = tri.get("vertices", [])
        if len(verts) != 3:
            continue
        edges = [(verts[0], verts[1]), (verts[1], verts[2]), (verts[2], verts[0])]
        shared = tri.get("sharedEdges", [False, False, False])
        free_indices = [ei for ei in range(3) if not (ei < len(shared) and shared[ei])]
        if not free_indices:
            free_indices = [0, 1, 2]
        pc = tri.get("center", [0.0, 0.0])
        r = float(tri.get("circleRadius", 1.0))
        cands = it.setdefault("candidates", [])
        for ei in free_indices:
            a, b = edges[ei]
            dx, dy = b[0] - a[0], b[1] - a[1]
            ln = math.hypot(dx, dy)
            if ln < 1e-9:
                continue
            nx, ny = -dy / ln, dx / ln
            mx, my = (a[0] + b[0]) * 0.5, (a[1] + b[1]) * 0.5
            if (mx - pc[0]) * nx + (my - pc[1]) * ny < 0.0:
                nx, ny = -nx, -ny
            for angle_deg in (0.0, 30.0, -30.0):
                rad = math.radians(angle_deg)
                ca, sa = math.cos(rad), math.sin(rad)
                rx, ry = nx * ca - ny * sa, nx * sa + ny * ca
                ang_pen = 0.0 if angle_deg == 0.0 else 0.25
                for u in (0.2, 0.5, 0.8):
                    bx, by = a[0] + dx * u, a[1] + dy * u
                    for reach in (1.4, 1.8, 2.2):
                        px, py = bx + rx * r * reach, by + ry * r * reach
                        leader_len = math.hypot(px - pc[0], py - pc[1])
                        if leader_len > r * 4.0:
                            continue
                        own_clr = min(point_seg_dist(px, py, e[0][0], e[0][1], e[1][0], e[1][1]) for e in edges) - r
                        own_pen = 108.0 if own_clr < -r * 0.04 else 0.0
                        in_other = any(
                            t2.get("num") != num and len(t2.get("vertices", [])) == 3 and point_in_triangle(px, py, t2["vertices"])
                            for t2 in triangles
                        )
                        pref = 2.2 + ang_pen + (0.3 if u == 0.5 else 0.0) + (reach - 1.4) * 1.0 + (leader_len / max(r, 1e-6)) * 0.5 + own_pen + (4.0 if in_other else 0.0)
                        tip_end = offset_toward(px, py, pc[0], pc[1], r)
                        ci = len(cands)
                        cands.append({
                            "index": ci,
                            "boxes": [[px, py, r * 2.0, r * 2.0, 0.0]],
                            "leaders": [[pc[0], pc[1], tip_end[0], tip_end[1]]],
                            "preference": pref,
                        })
                        synth_coords[(idx, ci)] = [px, py]
    return synth_coords


def main():
    t0 = time.time()
    scene = json.load(sys.stdin)
    items = scene.get("items", [])
    obs = scene.get("obstacles", {})
    obs_boxes = obs.get("boxes", [])
    obs_circles = obs.get("circles", [])
    obs_segs = obs.get("segments", [])
    triangles = scene.get("triangles", [])
    synth_circle_coords = synthesize_circle_candidates(items, triangles)
    weights = scene.get("weights", {})
    text_h = max(1e-3, float(scene.get("textHeightMm", 10.0)))
    touch_tol = text_h * float(weights.get("touchRatio", 0.02))
    per_hit = float(weights.get("perHit", 100.0))
    w_label = float(weights.get("labelOverlap", 20.0))
    w_edge = float(weights.get("edgeOverlap", 8.0))
    w_leader_box = float(weights.get("leaderThroughLabel", 20.0))
    w_leader_line = float(weights.get("leaderCrossesLeader", 12.0))

    # Precompute AABB bounds for fast coarse pruning
    obs_box_bounds = [
        (b[0], b[1], obb_radius(b), b) for b in obs_boxes
    ]
    obs_seg_bounds = [
        (min(sg[0], sg[2]), min(sg[1], sg[3]), max(sg[0], sg[2]), max(sg[1], sg[3]),
         (round(sg[0], 3), round(sg[1], 3), round(sg[2], 3), round(sg[3], 3)), sg)
        for sg in obs_segs
    ]

    n = len(items)
    chosen = [max(0, min(len(it.get("candidates", [])) - 1, int(it.get("initial", 0)))) for it in items]

    # Soft-reserve flag landing zones of short edges (edge_len < text_width) so circles don't squat there first.
    reserved_flag_boxes = []
    for it in items:
        if it.get("id", "").startswith("circle:"):
            continue
        segs = it.get("ownSegments", [])
        cands = it.get("candidates", [])
        if not segs or not cands:
            continue
        edge_len = math.hypot(segs[0][2] - segs[0][0], segs[0][3] - segs[0][1])
        first_boxes = cands[0].get("boxes", [])
        if not first_boxes:
            continue
        text_w = float(first_boxes[0][2])
        if edge_len < text_w * 0.95:
            for cand in cands:
                if cand.get("leaders"):
                    for b in cand.get("boxes", []):
                        reserved_flag_boxes.append((b[0], b[1], obb_radius(b), b))

    # Precompute per-candidate bounding circle (cx, cy, rad) for fast item-vs-item pruning
    cand_bounds = []
    for it in items:
        row = []
        for cand in it.get("candidates", []):
            pts_x, pts_y = [], []
            for b in cand.get("boxes", []):
                r = obb_radius(b)
                pts_x.extend((b[0] - r, b[0] + r))
                pts_y.extend((b[1] - r, b[1] + r))
            for ld in cand.get("leaders", []):
                pts_x.extend((ld[0], ld[2]))
                pts_y.extend((ld[1], ld[3]))
            if pts_x:
                minx, maxx = min(pts_x), max(pts_x)
                miny, maxy = min(pts_y), max(pts_y)
                row.append(((minx + maxx) * 0.5, (miny + maxy) * 0.5, math.hypot(maxx - minx, maxy - miny) * 0.5))
            else:
                row.append((0.0, 0.0, 0.0))
        cand_bounds.append(row)

    def cand_cost(i, c_idx, active_chosen):
        it = items[i]
        cands = it.get("candidates", [])
        if not cands:
            return 0.0
        cand = cands[c_idx]
        pref = float(cand.get("preference", 0.0))
        cost = pref
        boxes = cand.get("boxes", [])
        leaders = cand.get("leaders", [])
        own_segs = {(round(s[0], 3), round(s[1], 3), round(s[2], 3), round(s[3], 3)) for s in it.get("ownSegments", [])}

        # Check against fixed obstacles with coarse AABB/radius pruning
        for b in boxes:
            bx, by = b[0], b[1]
            br = obb_radius(b)
            for ox, oy, orad, ob in obs_box_bounds:
                if abs(bx - ox) > br + orad or abs(by - oy) > br + orad:
                    continue
                d = sat_overlap_depth(b, ob)
                if d > touch_tol:
                    cost += per_hit + w_label * (d / text_h)
            for oc in obs_circles:
                if abs(bx - oc[0]) > br + oc[2] or abs(by - oc[1]) > br + oc[2]:
                    continue
                d = sat_overlap_depth(b, [oc[0], oc[1], oc[2] * 2.0, oc[2] * 2.0, 0.0])
                if d > touch_tol:
                    cost += per_hit + w_label * (d / text_h)
            for sx0, sy0, sx1, sy1, skey, sg in obs_seg_bounds:
                if skey in own_segs:
                    continue
                if bx + br < sx0 or bx - br > sx1 or by + br < sy0 or by - br > sy1:
                    continue
                if seg_hits_box(sg, b):
                    cost += per_hit * 0.5 + w_edge

        # Check leaders against obstacle boxes
        for ld in leaders:
            lx0, lx1 = min(ld[0], ld[2]), max(ld[0], ld[2])
            ly0, ly1 = min(ld[1], ld[3]), max(ld[1], ld[3])
            for ox, oy, orad, ob in obs_box_bounds:
                if ox + orad < lx0 or ox - orad > lx1 or oy + orad < ly0 or oy - orad > ly1:
                    continue
                if seg_hits_box(ld, ob):
                    cost += per_hit + w_leader_box

        # Soft penalty if a circle squats in a short-edge dimension's reserved flag zone
        if it.get("id", "").startswith("circle:") and reserved_flag_boxes:
            for b in boxes:
                bx, by = b[0], b[1]
                br = obb_radius(b)
                for rx, ry, rrad, rb in reserved_flag_boxes:
                    if abs(bx - rx) > br + rrad or abs(by - ry) > br + rrad:
                        continue
                    if sat_overlap_depth(b, rb) > touch_tol:
                        cost += 12.0
                        break

        # Check against other items with bounding-circle pruning
        icx, icy, irad = cand_bounds[i][c_idx]
        for j in range(n):
            if j == i:
                continue
            jc = items[j].get("candidates", [])
            if not jc:
                continue
            j_idx = active_chosen[j]
            jcx, jcy, jrad = cand_bounds[j][j_idx]
            if abs(icx - jcx) > irad + jrad or abs(icy - jcy) > irad + jrad:
                continue
            other = jc[j_idx]
            for b in boxes:
                for ob in other.get("boxes", []):
                    d = sat_overlap_depth(b, ob)
                    if d > touch_tol:
                        cost += per_hit + w_label * (d / text_h)
                for old in other.get("leaders", []):
                    if seg_hits_box(old, b):
                        cost += per_hit + w_leader_box
            for ld in leaders:
                for ob in other.get("boxes", []):
                    if seg_hits_box(ld, ob):
                        cost += per_hit + w_leader_box
                for old in other.get("leaders", []):
                    if seg_cross((ld[0], ld[1]), (ld[2], ld[3]), (old[0], old[1]), (old[2], old[3])):
                        cost += per_hit + w_leader_line
        return cost

    def has_collision(i, c_idx, active_chosen):
        """Return True if candidate c_idx for item i collides with obstacles or other chosen items."""
        cand = items[i]["candidates"][c_idx]
        boxes = cand.get("boxes", [])
        leaders = cand.get("leaders", [])
        own_segs = set(tuple(round(v, 3) for v in s) for s in items[i].get("ownSegments", []))
        for b in boxes:
            bx, by = b[0], b[1]
            br = obb_radius(b)
            for ox, oy, orad, ob in obs_box_bounds:
                if abs(bx - ox) > br + orad or abs(by - oy) > br + orad:
                    continue
                if sat_overlap_depth(b, ob) > touch_tol:
                    return True
            for oc in obs_circles:
                if abs(bx - oc[0]) > br + oc[2] or abs(by - oc[1]) > br + oc[2]:
                    continue
                if sat_overlap_depth(b, [oc[0], oc[1], oc[2] * 2.0, oc[2] * 2.0, 0.0]) > touch_tol:
                    return True
            for sx0, sy0, sx1, sy1, skey, sg in obs_seg_bounds:
                if skey in own_segs:
                    continue
                if bx + br < sx0 or bx - br > sx1 or by + br < sy0 or by - br > sy1:
                    continue
                if seg_hits_box(sg, b):
                    return True
        icx, icy, irad = cand_bounds[i][c_idx]
        for j in range(n):
            if j == i:
                continue
            jc = items[j].get("candidates", [])
            if not jc:
                continue
            j_idx = active_chosen[j]
            jcx, jcy, jrad = cand_bounds[j][j_idx]
            if abs(icx - jcx) > irad + jrad or abs(icy - jcy) > irad + jrad:
                continue
            other = jc[j_idx]
            for b in boxes:
                for ob in other.get("boxes", []):
                    if sat_overlap_depth(b, ob) > touch_tol:
                        return True
                for old in other.get("leaders", []):
                    if seg_hits_box(old, b):
                        return True
            for ld in leaders:
                for ob in other.get("boxes", []):
                    if seg_hits_box(ld, ob):
                        return True
        return False

    # Stage 1: Circles first, then dimensions using ONLY in-place flip/slide (no flags)
    order = [i for i, it in enumerate(items) if it.get("id", "").startswith("circle:")] + [
        i for i, it in enumerate(items) if not it.get("id", "").startswith("circle:")
    ]
    for _pass in range(2):
        changed = False
        for i in order:
            cands = items[i].get("candidates", [])
            if len(cands) <= 1:
                continue
            is_dim = not items[i].get("id", "").startswith("circle:")
            best_c = chosen[i]
            best_val = cand_cost(i, best_c, chosen)
            for ci in range(len(cands)):
                if ci == chosen[i]:
                    continue
                if is_dim and cands[ci].get("leaders"):
                    continue
                val = cand_cost(i, ci, chosen)
                if val + 1e-6 < best_val:
                    best_val = val
                    best_c = ci
            if best_c != chosen[i]:
                chosen[i] = best_c
                changed = True
        if not changed:
            break

    # Stage 2: Allow outer flags for colliding dims AND re-evaluate circles jointly
    stage2_order = [i for i, it in enumerate(items) if not it.get("id", "").startswith("circle:")] + [
        i for i, it in enumerate(items) if it.get("id", "").startswith("circle:")
    ]
    for _pass in range(3):
        changed = False
        for i in stage2_order:
            cands = items[i].get("candidates", [])
            if len(cands) <= 1:
                continue
            is_dim = not items[i].get("id", "").startswith("circle:")
            if is_dim and not has_collision(i, chosen[i], chosen):
                continue
            best_c = chosen[i]
            best_val = cand_cost(i, best_c, chosen)
            for ci in range(len(cands)):
                if ci == chosen[i]:
                    continue
                val = cand_cost(i, ci, chosen)
                if val + 1e-6 < best_val:
                    best_val = val
                    best_c = ci
            if best_c != chosen[i]:
                chosen[i] = best_c
                changed = True
        if not changed:
            break

    choices = {}
    direct_moves = {}
    for i in range(n):
        item_id = items[i]["id"]
        c_idx = chosen[i]
        if (i, c_idx) in synth_circle_coords:
            choices[item_id] = 0
            direct_moves[item_id] = {
                "circle": synth_circle_coords[(i, c_idx)],
                "tip": None,
            }
        else:
            choices[item_id] = c_idx

    json.dump(
        {
            "cartridgeId": "python:human-rhythm-v2",
            "elapsedMs": int((time.time() - t0) * 1000),
            "choices": choices,
            "directMoves": direct_moves,
        },
        sys.stdout,
    )


if __name__ == "__main__":
    main()
