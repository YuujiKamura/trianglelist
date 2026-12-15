#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Live Canvas 2D + SSE preview server for trianglelist cartridge experiments.

Watches the external solver script (and input CSV), runs AutoLayoutDxf for both
builtin and external solvers, and serves an interactive Canvas 2D comparison UI
embeddable inside Ghostty via `deckpilot preview --url http://127.0.0.1:<port>/`.
"""

import argparse
import http.server
import json
import os
import queue
import socket
import socketserver
import subprocess
import sys
import threading
import time
from pathlib import Path

HTML_PAGE = r"""<!doctype html>
<html lang="ja">
<head>
<meta charset="utf-8" />
<title>TriangleList Cartridge Live Preview</title>
<style>
  * { box-sizing: border-box; }
  html, body { margin: 0; padding: 0; width: 100%; height: 100%; overflow: hidden; background: #14161a; color: #e6e9ef; font-family: system-ui, sans-serif; }
  #bar { min-height: 36px; display: flex; flex-wrap: wrap; align-items: center; gap: 6px; padding: 6px 8px; background: #1e222a; border-bottom: 1px solid #2f3542; font-size: 12px; }
  .btn { white-space: nowrap; background: #2b313d; color: #d8dee9; border: 1px solid #3e4656; border-radius: 4px; padding: 4px 8px; cursor: pointer; font-size: 12px; }
  .btn.active { background: #3b82f6; border-color: #60a5fa; color: #fff; font-weight: 600; }
  .badge { white-space: nowrap; background: #262b35; border: 1px solid #3b4252; border-radius: 4px; padding: 3px 7px; font-variant-numeric: tabular-nums; font-size: 11px; }
  .badge.ok { border-color: #22c55e; color: #86efac; }
  .badge.warn { border-color: #f59e0b; color: #fcd34d; }
  #status { margin-left: auto; color: #9aa5b1; font-size: 11px; max-width: 240px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  #wrap { position: relative; width: 100%; flex: 1; min-height: 0; }
  body { display: flex; flex-direction: column; }
  canvas { display: block; width: 100%; height: 100%; cursor: grab; }
  canvas:active { cursor: grabbing; }
</style>
</head>
<body>
<div id="bar">
  <button class="btn" data-mode="builtin">組込 (Builtin)</button>
  <button class="btn active" data-mode="external">外部 (External)</button>
  <button class="btn" data-mode="diff">重ね比較 (青=組込 / 赤=外部)</button>
  <button class="btn" id="fitBtn">全体表示</button>
  <button class="btn" id="aicadBtn" title="AICAD (CP 9876) へ現在の図面を送る">AICAD同期</button>
  <span class="badge" id="stats">loading...</span>
  <span id="status">connecting...</span>
</div>
<div id="wrap"><canvas id="cv"></canvas></div>
<script>
const cv = document.getElementById('cv');
const ctx = cv.getContext('2d');
const statsEl = document.getElementById('stats');
const statusEl = document.getElementById('status');

let mode = 'external';
let data = null;
let hasFitted = false;
let cam = { x: 0, y: 0, scale: 1 };
let dragging = false, lastX = 0, lastY = 0;

document.querySelectorAll('[data-mode]').forEach(btn => {
  btn.onclick = () => {
    mode = btn.dataset.mode;
    document.querySelectorAll('[data-mode]').forEach(b => b.classList.toggle('active', b === btn));
    draw();
    if (mode === 'builtin' || mode === 'external') {
      fetch('/api/aicad?target=' + mode, { method: 'POST' }).catch(() => {});
    }
  };
});
document.getElementById('fitBtn').onclick = () => { fitView(); draw(); };
document.getElementById('aicadBtn').onclick = async () => {
  const t = mode === 'builtin' ? 'builtin' : 'external';
  const r = await fetch('/api/aicad?target=' + t, { method: 'POST' });
  const j = await r.json();
  statusEl.textContent = j.ok ? `AICAD synced (${t})` : `AICAD: ${j.detail}`;
};

function resize() {
  const dpr = window.devicePixelRatio || 1;
  const r = cv.parentElement.getBoundingClientRect();
  cv.width = Math.max(1, Math.floor(r.width * dpr));
  cv.height = Math.max(1, Math.floor(r.height * dpr));
  draw();
}
window.addEventListener('resize', resize);

cv.addEventListener('mousedown', e => { dragging = true; lastX = e.clientX; lastY = e.clientY; });
window.addEventListener('mouseup', () => dragging = false);
window.addEventListener('mousemove', e => {
  if (!dragging) return;
  cam.x += e.clientX - lastX;
  cam.y += e.clientY - lastY;
  lastX = e.clientX; lastY = e.clientY;
  draw();
});
cv.addEventListener('wheel', e => {
  e.preventDefault();
  const rect = cv.getBoundingClientRect();
  const mx = e.clientX - rect.left;
  const my = e.clientY - rect.top;
  const factor = e.deltaY < 0 ? 1.15 : 1 / 1.15;
  cam.x = mx - (mx - cam.x) * factor;
  cam.y = my - (my - cam.y) * factor;
  cam.scale *= factor;
  draw();
}, { passive: false });

function fitView() {
  if (!data) return;
  const b = data.bounds;
  if (!b) return;
  const r = cv.parentElement.getBoundingClientRect();
  const dw = Math.max(1, b.maxX - b.minX);
  const dh = Math.max(1, b.maxY - b.minY);
  const s = Math.min((r.width - 40) / dw, (r.height - 40) / dh);
  cam.scale = s;
  cam.x = r.width / 2 - ((b.minX + b.maxX) / 2) * s;
  cam.y = r.height / 2 + ((b.minY + b.maxY) / 2) * s;
}

function drawLayer(doc, colorLine, colorText, alpha) {
  if (!doc) return;
  ctx.save();
  ctx.globalAlpha = alpha;
  const lw = 1.0 / Math.max(1e-6, cam.scale);

  ctx.strokeStyle = colorLine;
  ctx.lineWidth = lw;
  ctx.beginPath();
  for (const l of doc.lines) {
    ctx.moveTo(l[0], -l[1]);
    ctx.lineTo(l[2], -l[3]);
  }
  for (const pl of doc.polylines) {
    if (pl.length < 2) continue;
    ctx.moveTo(pl[0][0], -pl[0][1]);
    for (let i = 1; i < pl.length; i++) ctx.lineTo(pl[i][0], -pl[i][1]);
  }
  ctx.stroke();

  ctx.beginPath();
  for (const c of doc.circles) {
    ctx.moveTo(c[0] + c[2], -c[1]);
    ctx.arc(c[0], -c[1], c[2], 0, Math.PI * 2);
  }
  ctx.stroke();

  ctx.fillStyle = colorText;
  for (const t of doc.texts) {
    const [x, y, h, rotDeg, txt] = t;
    ctx.save();
    ctx.translate(x, -y);
    ctx.rotate(-rotDeg * Math.PI / 180);
    ctx.font = `${Math.max(0.5, h)}px "MS Gothic", monospace`;
    ctx.textBaseline = 'bottom';
    ctx.fillText(txt, 0, 0);
    ctx.restore();
  }
  ctx.restore();
}

function draw() {
  const dpr = window.devicePixelRatio || 1;
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.fillStyle = '#14161a';
  ctx.fillRect(0, 0, cv.width, cv.height);
  if (!data) return;

  ctx.setTransform(dpr * cam.scale, 0, 0, dpr * cam.scale, dpr * cam.x, dpr * cam.y);
  if (mode === 'builtin') {
    drawLayer(data.builtin, '#60a5fa', '#e2e8f0', 1.0);
  } else if (mode === 'external') {
    drawLayer(data.external, '#4ade80', '#f8fafc', 1.0);
  } else {
    drawLayer(data.builtin, '#3b82f6', '#60a5fa', 0.55);
    drawLayer(data.external, '#f43f5e', '#fda4af', 0.85);
  }
}

async function fetchData(autoFit) {
  const res = await fetch('/api/data');
  data = await res.json();
  const bi = data.builtin ? `${data.builtin.texts.length}txt` : '-';
  const ex = data.external ? `${data.external.texts.length}txt` : '-';
  statsEl.textContent = `${data.sample} | builtin:${bi} | ext:${ex} (${data.elapsedMs}ms)`;
  statsEl.className = 'badge ' + (data.error ? 'warn' : 'ok');
  statusEl.textContent = data.error ? `ERR: ${data.error}` : `updated ${data.updatedAt}`;
  statusEl.title = data.error || statusEl.textContent;
  if ((autoFit || !hasFitted) && data.bounds) {
    fitView();
    hasFitted = true;
  }
  draw();
}

const ev = new EventSource('/events');
ev.onmessage = e => {
  if (e.data === 'update') fetchData(false);
};
ev.onopen = () => { if (statusEl.textContent === 'connecting...') statusEl.textContent = 'live'; };

resize();
fetchData(true);
</script>
</body>
</html>
"""


def parse_dxf_for_canvas(dxf_path: Path) -> dict:
    lines_out = []
    polylines_out = []
    circles_out = []
    texts_out = []
    min_x = float("inf")
    min_y = float("inf")
    max_x = float("-inf")
    max_y = float("-inf")

    def upd(x, y):
        nonlocal min_x, min_y, max_x, max_y
        if x < min_x: min_x = x
        if y < min_y: min_y = y
        if x > max_x: max_x = x
        if y > max_y: max_y = y

    raw = dxf_path.read_text(encoding="cp932", errors="replace").splitlines()
    n = len(raw)
    i = 0
    in_entities = False
    cur_type = None
    cur = {}
    poly_pts = []

    def flush():
        nonlocal cur_type, cur, poly_pts
        if cur_type == "LINE":
            x1, y1 = float(cur.get(10, 0)), float(cur.get(20, 0))
            x2, y2 = float(cur.get(11, 0)), float(cur.get(21, 0))
            lines_out.append([x1, y1, x2, y2])
            upd(x1, y1); upd(x2, y2)
        elif cur_type == "LWPOLYLINE":
            if len(poly_pts) >= 2:
                if int(cur.get(70, 0)) & 1:
                    poly_pts.append(poly_pts[0])
                polylines_out.append(poly_pts)
                for px, py in poly_pts:
                    upd(px, py)
        elif cur_type == "CIRCLE":
            cx, cy, r = float(cur.get(10, 0)), float(cur.get(20, 0)), float(cur.get(40, 1))
            circles_out.append([cx, cy, r])
            upd(cx - r, cy - r); upd(cx + r, cy + r)
        elif cur_type in ("TEXT", "MTEXT"):
            x, y = float(cur.get(10, 0)), float(cur.get(20, 0))
            h = float(cur.get(40, 10))
            rot = float(cur.get(50, 0))
            txt = str(cur.get(1, "")).replace("\\P", " ")
            if txt:
                texts_out.append([x, y, h, rot, txt])
                upd(x, y)
        cur_type = None
        cur = {}
        poly_pts = []

    while i + 1 < n:
        code_s = raw[i].strip()
        val = raw[i + 1].strip()
        i += 2
        if not code_s.lstrip("-").isdigit():
            continue
        code = int(code_s)
        if code == 2 and val == "ENTITIES":
            in_entities = True
            continue
        if not in_entities:
            continue
        if code == 0:
            flush()
            if val == "ENDSEC":
                break
            cur_type = val
            continue
        if cur_type == "LWPOLYLINE" and code == 10:
            poly_pts.append([float(val), 0.0])
        elif cur_type == "LWPOLYLINE" and code == 20 and poly_pts:
            poly_pts[-1][1] = float(val)
        elif code in (10, 20, 11, 21, 40, 50, 70):
            try:
                cur[code] = float(val) if code != 70 else int(float(val))
            except ValueError:
                pass
        elif code == 1:
            cur[1] = cur.get(1, "") + val

    flush()
    if min_x == float("inf"):
        min_x = min_y = 0.0
        max_x = max_y = 100.0
    return {
        "lines": lines_out,
        "polylines": polylines_out,
        "circles": circles_out,
        "texts": texts_out,
        "bounds": {"minX": min_x, "minY": min_y, "maxX": max_x, "maxY": max_y},
    }


def sync_aicad_cp(dxf_path: Path, port: int = 9876) -> tuple[bool, str]:
    try:
        posix = dxf_path.resolve().as_posix()
        with socket.create_connection(("127.0.0.1", port), timeout=1.5) as s:
            s.settimeout(2.0)
            s.sendall(f"open {posix}\n".encode("utf-8"))
            resp1 = s.recv(1024).decode("utf-8", errors="replace").strip()
            s.sendall(b"fit\n")
            resp2 = s.recv(1024).decode("utf-8", errors="replace").strip()
        return True, f"{resp1} / {resp2}"
    except OSError as e:
        return False, f"offline ({e})"


def run_dxf(repo_root: Path, csv_path: Path, out_dxf: Path, solver_cmd: str | None):
    env = os.environ.copy()
    if solver_cmd:
        env["TRIANGLELIST_SOLVER_CMD"] = solver_cmd
    else:
        env.pop("TRIANGLELIST_SOLVER_CMD", None)

    gradlew = repo_root / ("gradlew.bat" if os.name == "nt" else "gradlew")
    args_str = f"{csv_path} {out_dxf}"
    cmd = [str(gradlew), ":desktop:autoLayoutDxf", f"--args={args_str}", "--console=plain"]
    res = subprocess.run(cmd, cwd=str(repo_root), env=env, capture_output=True, text=True)
    if res.returncode != 0:
        raise RuntimeError((res.stderr or res.stdout)[-600:])


class State:
    def __init__(self, repo_root: Path, csv_path: Path, solver_script: Path):
        self.repo_root = repo_root
        self.csv_path = csv_path
        self.solver_script = solver_script
        self.out_dir = repo_root / "build" / "cartridge-preview"
        self.out_dir.mkdir(parents=True, exist_ok=True)
        self.builtin_dxf = self.out_dir / "builtin.dxf"
        self.external_dxf = self.out_dir / "external.dxf"
        self.lock = threading.Lock()
        self.payload = {
            "sample": csv_path.name,
            "builtin": None,
            "external": None,
            "bounds": None,
            "elapsedMs": 0,
            "updatedAt": "-",
            "error": None,
        }
        self.clients: list[queue.Queue] = []

    def notify(self):
        with self.lock:
            for q in list(self.clients):
                try:
                    q.put_nowait("update")
                except queue.Full:
                    pass

    def rebuild(self, include_builtin: bool):
        t0 = time.time()
        err = None
        try:
            if include_builtin or not self.builtin_dxf.is_file():
                run_dxf(self.repo_root, self.csv_path, self.builtin_dxf, None)
            solver_cmd = f'"{sys.executable}" "{self.solver_script}"'
            run_dxf(self.repo_root, self.csv_path, self.external_dxf, solver_cmd)
            bi = parse_dxf_for_canvas(self.builtin_dxf)
            ex = parse_dxf_for_canvas(self.external_dxf)
            bounds = ex["bounds"] or bi["bounds"]
            with self.lock:
                self.payload = {
                    "sample": self.csv_path.name,
                    "builtin": bi,
                    "external": ex,
                    "bounds": bounds,
                    "elapsedMs": int((time.time() - t0) * 1000),
                    "updatedAt": time.strftime("%H:%M:%S"),
                    "error": None,
                }
            sync_aicad_cp(self.external_dxf)
        except Exception as e:
            err = str(e)
            with self.lock:
                self.payload["error"] = err
                self.payload["updatedAt"] = time.strftime("%H:%M:%S")
        self.notify()


def make_handler(state: State):
    class Handler(http.server.BaseHTTPRequestHandler):
        def log_message(self, fmt, *args):
            pass

        def do_POST(self):
            if self.path.startswith("/api/aicad"):
                target = "builtin" if "target=builtin" in self.path else "external"
                dxf_path = state.builtin_dxf if target == "builtin" else state.external_dxf
                ok, detail = sync_aicad_cp(dxf_path)
                body = json.dumps({"ok": ok, "target": target, "detail": detail}).encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "application/json; charset=utf-8")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
            else:
                self.send_error(404)

        def do_GET(self):
            if self.path == "/" or self.path.startswith("/?"):
                body = HTML_PAGE.encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
            elif self.path == "/api/data":
                with state.lock:
                    body = json.dumps(state.payload).encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "application/json; charset=utf-8")
                self.send_header("Cache-Control", "no-store")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
            elif self.path == "/events":
                self.send_response(200)
                self.send_header("Content-Type", "text/event-stream")
                self.send_header("Cache-Control", "no-cache")
                self.send_header("Connection", "keep-alive")
                self.end_headers()
                q: queue.Queue = queue.Queue(maxsize=16)
                with state.lock:
                    state.clients.append(q)
                try:
                    self.wfile.write(b"data: ping\n\n")
                    self.wfile.flush()
                    while True:
                        try:
                            msg = q.get(timeout=15)
                            self.wfile.write(f"data: {msg}\n\n".encode("utf-8"))
                            self.wfile.flush()
                        except queue.Empty:
                            self.wfile.write(b": keepalive\n\n")
                            self.wfile.flush()
                except (BrokenPipeError, ConnectionResetError, OSError):
                    pass
                finally:
                    with state.lock:
                        if q in state.clients:
                            state.clients.remove(q)
            else:
                self.send_error(404)

    return Handler


def watcher_loop(state: State):
    last_solver_mtime = state.solver_script.stat().st_mtime if state.solver_script.is_file() else 0
    last_csv_mtime = state.csv_path.stat().st_mtime if state.csv_path.is_file() else 0
    while True:
        time.sleep(0.5)
        try:
            sm = state.solver_script.stat().st_mtime if state.solver_script.is_file() else 0
            cm = state.csv_path.stat().st_mtime if state.csv_path.is_file() else 0
            if sm != last_solver_mtime or cm != last_csv_mtime:
                include_builtin = cm != last_csv_mtime
                last_solver_mtime = sm
                last_csv_mtime = cm
                state.rebuild(include_builtin=include_builtin)
        except Exception:
            pass


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--repo", default=str(Path(__file__).resolve().parent.parent))
    ap.add_argument("--csv", default=None)
    ap.add_argument("--solver", default=None)
    ap.add_argument("--port", type=int, default=18923)
    args = ap.parse_args()

    repo = Path(args.repo).resolve()
    csv_path = Path(args.csv).resolve() if args.csv else (repo / "samples" / "8.25_bad.csv")
    solver_path = Path(args.solver).resolve() if args.solver else (repo / "scripts" / "sample_cartridge_solver.py")

    state = State(repo, csv_path, solver_path)
    state.rebuild(include_builtin=True)

    threading.Thread(target=watcher_loop, args=(state,), daemon=True).start()

    class ReusableTCPServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
        allow_reuse_address = True
        daemon_threads = True

    srv = ReusableTCPServer(("127.0.0.1", args.port), make_handler(state))
    print(f"READY http://127.0.0.1:{args.port}/ (sample={csv_path.name}, solver={solver_path.name})", flush=True)
    srv.serve_forever()


if __name__ == "__main__":
    main()
