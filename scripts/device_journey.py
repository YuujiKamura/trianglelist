"""Exercise an installed TriangleList build via adb. Use a dedicated test device."""
import argparse
import io
import json
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from datetime import datetime
from pathlib import Path

from PIL import Image, ImageChops


def adb(*args, binary=False):
    data = subprocess.check_output(["adb", "-s", cfg.serial, *args], timeout=35)
    return data if binary else data.decode("utf8", errors="replace")


def frames():
    data = adb("shell","dumpsys","gfxinfo",cfg.package,"framestats")
    samples = {}
    header = []
    for line in data.splitlines():
        if line.startswith("Flags,"):
            header = line.split(",")
        elif header and line.startswith("0,"):
            row = dict(zip(header,line.split(",")))
            if "FrameCompleted" not in row:
                continue
            start = int(row["IntendedVsync"])
            end = int(row["FrameCompleted"])
            if start < end < 2**62:
                samples[(start,end)] = round((end-start)/1e6,2)
    return samples


def focus(allow_menu=False):
    current = next((s for s in adb("shell", "dumpsys", "window").splitlines()
                    if "mCurrentFocus=" in s), "")
    if allow_menu and "PopupWindow:" in current and any(find(nodes(),"寸法の紙面サイズ") is not None for _ in range(2)):
        return
    if cfg.package + "/" not in current:
        raise RuntimeError("TriangleList not focused. Check screen lock or permission prompt.")


def bounds(node):
    values=tuple(map(int,re.findall(r"-?\d+",node.get("bounds",""))))
    if len(values)!=4 or values[0]>=values[2] or values[1]>=values[3]:
        raise RuntimeError("Invalid UI bounds")
    return values


def screen():
    data = adb("exec-out", "screencap", "-p", binary=True)
    Image.open(io.BytesIO(data)).verify()
    return Image.open(io.BytesIO(data)).convert("RGB")


def nodes():
    data = adb("exec-out", "uiautomator", "dump", "/dev/tty")
    if "</hierarchy>" not in data:
        raise RuntimeError("No UI hierarchy")
    return list(ET.fromstring(data[data.index("<?xml"):data.index("</hierarchy>")+12]).iter("node"))


def find(tree, key):
    return next((n for n in tree if n.get("package")==cfg.package and (
        n.get("resource-id").endswith("/"+key) or n.get("text")==key or
        (key=="overflow" and n.get("content-desc") in ("More options","その他のオプション","その他")))), None)


def step(name, target, expected, selected=None):
    global tree
    previous = frames()
    focus(target == "寸法の紙面サイズ")
    if target:
        node = find(tree, target)
        if node is None or node.get("enabled")!="true":
            raise RuntimeError("Missing or disabled "+target)
        x,y,r,b = bounds(node)
        start = time.monotonic()
        adb("shell","input","tap",str((x+r)//2),str((y+b)//2))
    else:
        start = time.monotonic()
    deadline = start+30
    while True:
        tree = nodes()
        result = find(tree,expected)
        if result is not None and result.get("enabled")=="true" and (
                selected is None or result.get("selected")==selected):
            break
        if time.monotonic()>deadline:
            raise RuntimeError("Missing state "+expected)
    elapsed = round(1000*(time.monotonic()-start))
    focus(name == "09-menu")
    now = frames()
    durations = [now[k] for k in now.keys()-previous.keys()]
    img = screen()
    img.save(out/(name+".png"))
    report["steps"].append(dict(screen=name, observed_ms=elapsed, frames=len(durations),
                                max_frame_ms=max(durations,default=None),
                                frames_over_100ms=sum(d>100 for d in durations)))
    print(name,elapsed,flush=True)
    return img


def delta(a,b,area):
    diff=ImageChops.difference(a.crop(area),b.crop(area))
    return sum(diff.convert("L").histogram()[16:])


def run():
    report["model"]=adb("shell","getprop","ro.product.model").strip()
    report["version"]=next(s.strip() for s in adb("shell","dumpsys","package",cfg.package).splitlines()
                           if "versionName=" in s)
    adb("shell","am","start","-W","-n",cfg.package+"/com.jpaver.trianglelist.MainActivity")
    initial=step("01-editor",None,"action_label_preview")
    step("02-preview","action_label_preview","preview_after","true")
    before=step("03-before","preview_before","preview_before","true")
    if find(tree,"preview_apply").get("enabled")!="false":
        raise RuntimeError("Apply enabled before adjustment")
    x,y,r,b=bounds(find(tree,"my_view"))
    bottom=bounds(find(tree,"preview_title"))[1]
    area=(x,y,r,min(b,bottom)-int(initial.width*.08))
    after=step("04-after","preview_after","preview_after","true")
    changed=delta(before,after,area)
    report["preview_pixels"]=changed
    if not changed or find(tree,"preview_apply").get("enabled")!="true":
        raise RuntimeError("No visible change. Use a test drawing that needs adjustment.")
    cancelled=step("05-cancel","preview_cancel","fab_undo")
    report["cancel_pixels"]=delta(initial,cancelled,area)
    if cfg.exercise_undo:
        step("06-reopen","action_label_preview","preview_after","true")
        applied=step("07-apply","preview_apply","fab_undo")
        restored=step("08-undo","fab_undo","fab_undo")
        report["apply_pixels"]=delta(cancelled,applied,area)
        report["undo_pixels"]=delta(cancelled,restored,area)
        if not report["apply_pixels"] or report["undo_pixels"]:
            raise RuntimeError("Apply or undo pixel mismatch")
    if report["cancel_pixels"]:
        raise RuntimeError("Cancel pixel mismatch")
    step("09-menu","overflow","寸法の紙面サイズ")
    step("10-size","寸法の紙面サイズ","button2")
    step("11-return","button2","fab_undo")


def summary(out, report):
    from PIL import ImageDraw
    steps=report["steps"]
    if not steps:
        return
    sheet=Image.new("RGB",(880,460*((len(steps)+3)//4)),"#202124")
    draw=ImageDraw.Draw(sheet)
    for i,step_info in enumerate(steps):
        name=step_info["screen"]
        x,y=220*(i%4),460*(i//4)
        with Image.open(out/(name+".png")) as image:
            image.thumbnail((210,430))
            sheet.paste(image,(x,y+25))
        draw.text((x+4,y+4),name,fill="white")
    sheet.save(out/"overview.png")
    Image.open(out/"overview.png").verify()
    report["slow_steps"]=[s["screen"] for s in steps if s["frames_over_100ms"]]
    report["missing_frame_data"]=[s["screen"] for s in steps if not s["frames"]]


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--out", required=True,type=Path)
    parser.add_argument("--package",choices=["com.jpaver.myapplication","com.paver.myapplication"],
                        default="com.jpaver.myapplication")
    parser.add_argument("--exercise-undo",action="store_true",help="Apply and undo on disposable test data only")
    cfg=parser.parse_args()
    out=cfg.out/datetime.now().strftime("%Y%m%d-%H%M%S-%f")
    out.mkdir(parents=True)
    print(out,flush=True)
    report=dict(steps=[],passed=False,exercise_undo=cfg.exercise_undo)
    try:
        run()
        report["passed"]=True
    except Exception as error:
        report["error"]=str(error)
        try:
            focus()
            screen().save(out/"failure.png")
        except Exception as capture_error:
            report["capture_error"]=str(capture_error)
        raise
    finally:
        summary(out,report)
        (out/"report.json").write_text(json.dumps(report,indent=2,ensure_ascii=False),encoding="utf8")
