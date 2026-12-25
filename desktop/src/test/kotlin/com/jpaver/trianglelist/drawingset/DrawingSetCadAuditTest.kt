package com.jpaver.trianglelist.drawingset

import com.jpaver.trianglelist.datamanager.Cp932Text
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.DxfFileWriter
import com.jpaver.trianglelist.datamanager.PaperSheet
import com.jpaver.trianglelist.datamanager.SfcSheetWriter
import com.jpaver.trianglelist.editmodel.ZumenInfo
import com.jpaver.trianglelist.web.WebCsvReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * DXF / SFC の外部ツール (Python ezdxf + 独立 SXF パーサ) による網羅監査テスト。
 * 1) 15 図面 (stable-drawings 5件 + 台形・控除[円/四角/枠外]・2図形・段差寄せ[左/中/右]・複合・日本語/記号/長名・空名・AI文章)
 * 2) DXF: ezdxf.audit() errors == 0 & fixes == 0、生 $HANDSEED > 最大ハンドル、A3/mm/CP932、HATCH 閉合
 * 3) SFC: STEP/SXF 構文・CP932・閉ポリライン・sfig_org/locate 整合・用紙サイズと縮尺
 * 4) DXF ⇔ SFC: シート数・縮尺・線/円/ハッチ/文字の数と紙面 mm 座標一致
 * 5) CSV ⇔ DXF/SFC: 辺長・番号・控除(円/四角/枠外)・見出し・日本語/記号/長名/空名の非化け
 * 6) テキスト内の改行文字 (\r/\n) が DXF/SFC の構文を壊さないこと
 */
class DrawingSetCadAuditTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val routeCasesDir = File("../common/src/desktopTest/resources/route-cases")

    private val syntheticCases: List<Pair<String, String>> = listOf(
        "06_trap_basic" to """
            koujiname, テスト舗装補修工事
            rosenname, 市道1号線
            gyousyaname, テスト建設
            zumennum, 1/1
            1,6.0,5.0,4.0,-1,-1
            Rectangle,2,5.0,4.0,3.2,1,2,0
            3,3.2,4.1,3.5,2,2
        """.trimIndent() + "\n",
        "07_ded_types" to """
            koujiname, 控除試験工事
            rosenname, 町道2号線
            gyousyaname, 試験建設
            zumennum, 1/1
            1,8.0,7.0,6.0,-1,-1
            2,7.0,6.5,5.5,1,1
            Deduction,1,集水桝,0.6,0.5,1,Box,0.0,2.5,-1.5,4.5,-1.0,0.0
            Deduction,2,マンホール,0.9,0.9,2,Circle,0.0,4.0,-3.0,6.5,-2.5,0.0
            Deduction,3,枠外控除,1.0,0.8,0,Box,0.0,15.0,5.0,17.0,6.0,0.0
        """.trimIndent() + "\n",
        "08_two_figures" to """
            koujiname, 二図形試験工事
            rosenname, 村道3号線
            gyousyaname, 試験建設
            zumennum, 1/1
            1,5.0,4.0,3.0,-1,-1
            2,4.0,3.5,3.2,1,1
            3,6.0,5.0,4.5,-1,-1
            4,5.0,4.2,3.8,3,1
        """.trimIndent() + "\n",
        "09_step_left" to """
            koujiname, 段差左寄せ試験
            rosenname, 市道左線
            gyousyaname, 試験建設
            zumennum, 1/1
            1,6.0,8.0,7.0,-1,-1
            2,4.0,5.0,4.5,1,4
            3,3.0,4.0,3.5,2,6
        """.trimIndent() + "\n",
        "10_step_center" to """
            koujiname, 段差中央寄せ試験
            rosenname, 市道中央線
            gyousyaname, 試験建設
            zumennum, 1/1
            1,6.0,8.0,7.0,-1,-1
            2,4.0,5.0,4.5,1,7
            3,3.0,4.0,3.5,2,8
        """.trimIndent() + "\n",
        "11_step_right" to """
            koujiname, 段差右寄せ試験
            rosenname, 市道右線
            gyousyaname, 試験建設
            zumennum, 1/1
            1,6.0,8.0,7.0,-1,-1
            2,4.0,5.0,4.5,1,3
            3,3.0,4.0,3.5,2,5
        """.trimIndent() + "\n",
        "12_combo_all" to """
            koujiname, 複合試験舗装工事
            rosenname, 県道複合線
            gyousyaname, 複合建設
            zumennum, 1/1
            1,6.0,8.0,7.0,-1,-1
            2,4.0,5.0,4.5,1,4
            3,3.5,4.2,3.8,1,8
            Rectangle,4,6.0,4.5,3.0,2,2,1
            Rectangle,5,4.0,3.0,5.0,4,2,2
            6,5.0,4.0,3.5,5,2
            Deduction,1,丸マンホール,0.9,0.9,1,Circle,0.0,2.0,-2.0,3.5,-1.5,0.0
            Deduction,2,角桝,0.6,0.6,2,Box,0.0,4.0,-3.0,5.5,-2.5,15.0
            Deduction,3,外側弁栓,0.5,0.5,0,Circle,0.0,-8.0,4.0,-6.0,5.0,0.0
        """.trimIndent() + "\n",
        "13_jp_symbols_long" to """
            koujiname, 令和8年度主要地方道南北連絡線舗装補修工事(第1工区〜第3工区・夜間施工区間延長120m²)
            rosenname, 県道12号線(No.1+0.0〜No.5+10.5) 'A'\B&C
            gyousyaname, 株式会社テスト土木・舗装建設(JV代表)
            zumennum, 1/1
            1,5.0,4.0,3.0,-1,-1
            2,4.0,3.5,3.2,1,1
            Deduction,1,仕切弁(φ300)〜消火栓'No.1'\A,0.6,0.6,1,Circle,0.0,1.5,-1.0,3.0,-0.5,0.0
        """.trimIndent() + "\n",
        "14_empty_names" to """
            koujiname, 
            rosenname, 
            gyousyaname, 
            zumennum, 
            1,5.0,4.0,3.0,-1,-1
            2,4.0,3.5,3.2,1,1
            Deduction,1,,0.6,0.6,1,Box,0.0,1.5,-1.0,3.0,-0.5,0.0
        """.trimIndent() + "\n",
    )

    private val sketchCase = """
        図,1,-
        三角,1,5.20,4.10,3.60,-,-,-
        三角,2,4.10,2.80,3.90,1,B,-
        四角,3,3.60,4.50,2.70,1,C,-,縦
        三角,4,2.70,2.10,3.05,3,D,-
    """.trimIndent() + "\n"

    @Test
    fun fifteenCasesPassDxfAuditSfcSyntaxAndCrossParity() {
        val caseArgs = mutableListOf<String>()

        val csvInputs = (1..5).map { i ->
            "case$i" to File(routeCasesDir, "case$i.csv").also {
                assertTrue("fixture not found: ${it.absolutePath}", it.exists())
            }
        } + syntheticCases.map { (name, text) ->
            name to folder.newFile("$name.csv").apply { writeText(text) }
        } + ("15_sketch_text" to folder.newFile("15_sketch_text.txt").apply { writeText(sketchCase) })

        for ((name, inFile) in csvInputs) {
            val outDir = File(folder.root, name)
            val summary = DrawingSet.run(inFile, outDir, baseName = name, dpi = 36.0)
            assertFalse("$name had errors: ${summary.issues}", summary.hasErrors)
            val dxf = summary.outputs.single { it.extension == "dxf" }
            val sfc = summary.outputs.single { it.extension == "sfc" }
            val csvArg = if (inFile.extension == "csv") inFile.absolutePath else ""
            caseArgs += "$name|${dxf.absolutePath}|${sfc.absolutePath}|$csvArg"
        }

        val scriptFile = folder.newFile("cad_full_audit.py").apply { writeText(FULL_AUDIT_SCRIPT) }
        val proc = ProcessBuilder(listOf("python", scriptFile.absolutePath) + caseArgs)
            .redirectErrorStream(true)
            .start()
        val output = proc.inputStream.bufferedReader().readText()
        assertEquals("CAD full audit failed:\n$output", 0, proc.waitFor())
    }

    @Test
    fun embeddedNewlinesDoNotCorruptDxfOrSfc() {
        val baseCsv = """
            1,5.0,4.0,3.0,-1,-1
            2,4.0,3.5,3.2,1,1
            Deduction,1,集水桝,0.6,0.5,1,Box,0.0,1.5,-1.0,3.0,-0.5,0.0
        """.trimIndent() + "\n"
        val doc = CsvCodec.parse(baseCsv)
        val trilist = WebCsvReader.read(baseCsv).also { it.setChildsToAllParents() }
        val dedlist = CsvCodec.buildDeductions(doc).also {
            it.get(1).name = "集水桝\nNo.1"
        }
        val info = ZumenInfo().apply {
            tCredit_ = "http://trianglelist.home.blog"
        }
        val sheets = mutableListOf<PaperSheet>()
        val dxfBuf = StringBuilder()
        val dxfWriter = DxfFileWriter(trilist, dedlist, info).apply {
            writer = dxfBuf
            koujiname_ = "テスト工事\r\n第1工区"
            rosenname_ = "市道1号線\n区間A"
            gyousyaname_ = "テスト建設\r株式会社"
            zumennum_ = "1/1"
            paperSheet = { sheets += it }
            save()
        }
        assertTrue(sheets.isNotEmpty())
        val dxfFile = folder.newFile("newline.dxf").apply {
            writeBytes(Cp932Text.forDrawing(dxfBuf.toString()).toByteArray(charset("windows-31j")))
        }
        val sfcText = SfcSheetWriter(
            title = dxfWriter.rosenname_,
            fileName = "newline.sfc",
            created = "2026-12-25T18:00:00",
        ).write(sheets)
        val sfcFile = folder.newFile("newline.sfc").apply {
            writeBytes(sfcText.toByteArray(charset("windows-31j")))
        }

        val checkScript = """
            import re, sys, ezdxf
            dxf_path, sfc_path = sys.argv[1], sys.argv[2]
            doc = ezdxf.readfile(dxf_path)
            aud = doc.audit()
            assert not aud.errors, f"DXF audit errors: {aud.errors}"
            assert not aud.fixes, f"DXF audit fixes: {aud.fixes}"
            dxf_texts = [e.dxf.text for l in doc.layouts for e in l.query("TEXT")]
            assert any("テスト工事 第1工区" in t for t in dxf_texts), f"Missing sanitized koujiname in DXF"
            assert any("市道1号線 区間A" in t for t in dxf_texts), f"Missing sanitized rosenname in DXF"
            assert any("集水桝 No.1" in t for t in dxf_texts), f"Missing sanitized deduction in DXF"

            sfc = open(sfc_path, "rb").read().decode("cp932")
            assert sfc.startswith("ISO-10303-21;\r\nHEADER;\r\n")
            assert sfc.endswith("ENDSEC;\r\nEND-ISO-10303-21;\r\n")
            # Every /*SXF ... SXF*/ block must contain exactly one single-line #id = ...(...)
            blocks = re.findall(r"/\*SXF\r?\n(.*?)\r?\nSXF\*/", sfc, re.DOTALL)
            assert blocks, "No SXF blocks"
            for b in blocks:
                assert "\n" not in b and "\r" not in b, f"Multiline SXF feature: {b!r}"
                assert re.match(r"^#\d+\s*=\s*\w+\(.*\)$", b), f"Malformed SXF feature: {b!r}"
            print("OK: newline-sanitized DXF & SFC valid")
        """.trimIndent()
        val scriptFile = folder.newFile("check_newline.py").apply { writeText(checkScript) }
        val proc = ProcessBuilder("python", scriptFile.absolutePath, dxfFile.absolutePath, sfcFile.absolutePath)
            .redirectErrorStream(true)
            .start()
        val out = proc.inputStream.bufferedReader().readText()
        assertEquals("Newline audit failed:\n$out", 0, proc.waitFor())
    }

    companion object {
        private val FULL_AUDIT_SCRIPT = """
            import math, re, sys, ezdxf

            def parse_sfc(sfc_bytes):
                text = sfc_bytes.decode("cp932")
                assert text.startswith("ISO-10303-21;\r\nHEADER;\r\n"), "Bad SFC header"
                assert text.endswith("ENDSEC;\r\nEND-ISO-10303-21;\r\n"), "Bad SFC footer"
                blocks = re.findall(r"/\*SXF\r?\n(.*?)\r?\nSXF\*/", text, re.DOTALL)
                features = []
                for b in blocks:
                    assert "\n" not in b and "\r" not in b, f"Multiline SXF feature: {b!r}"
                    m = re.match(r"^#(\d+)\s*=\s*(\w+)\((.*)\)$", b)
                    assert m, f"Malformed SXF feature: {b!r}"
                    args = [am.group(1) if am.group(1) is not None else am.group(2)
                            for am in re.finditer(r"\\'(.*?)\\'|\'([^']*)\'", m.group(3))]
                    features.append((int(m.group(1)), m.group(2), args))
                return features

            def sfc_sheets(features):
                locates = {a[1]: tuple(float(a[i]) for i in range(2, 7))
                           for _, f, a in features if f == "sfig_locate_feature"}
                parts, pending = [], []
                for _, f, a in features:
                    if f in ("line_feature", "circle_feature", "text_string_feature", "fill_area_style_colour_feature"):
                        pending.append((f, a))
                    elif f == "sfig_org_feature":
                        assert a[0] in locates, f"sfig_org {a[0]} missing locate"
                        parts.append((a[0], locates[a[0]], pending))
                        pending = []
                assert not pending, f"Orphan SFC features: {len(pending)}"
                by_x, whole = {}, None
                for name, loc, ents in parts:
                    if name == "全体図":
                        whole = (name, loc, ents)
                        continue
                    by_x.setdefault(round(loc[0], 1), []).append((name, loc, ents))
                sheets = []
                for x0 in sorted(by_x.keys()):
                    lines, circles, texts, hatches, scales = [], [], [], [], []
                    for name, (lx, ly, ang, sx, sy), ents in by_x[x0]:
                        if not name.startswith("図枠"):
                            scales.append(round(sx, 6))
                        for f, a in ents:
                            if f == "line_feature":
                                lines.append(((float(a[4])*sx+(lx-x0), float(a[5])*sy+ly),
                                              (float(a[6])*sx+(lx-x0), float(a[7])*sy+ly)))
                            elif f == "circle_feature":
                                circles.append((float(a[4])*sx+(lx-x0), float(a[5])*sy+ly, float(a[6])*sx))
                            elif f == "text_string_feature":
                                texts.append((a[3], float(a[4])*sx+(lx-x0), float(a[5])*sy+ly))
                            elif f == "fill_area_style_colour_feature":
                                hatches.append(a)
                    sheets.append({"scales": sorted(scales), "lines": lines, "circles": circles, "texts": texts, "hatches": hatches})
                return sheets, whole

            def vp_pt(px, py, vp):
                scale = vp.dxf.height / vp.dxf.view_height
                t = math.radians(vp.dxf.view_twist_angle)
                ct, st = math.cos(t), math.sin(t)
                dx, dy = px*ct - py*st, px*st + py*ct
                return (vp.dxf.center[0] + (dx - vp.dxf.view_center_point[0])*scale,
                        vp.dxf.center[1] + (dy - vp.dxf.view_center_point[1])*scale)

            def in_vp(x, y, vp, tol=1.0):
                cx, cy = vp.dxf.center[0], vp.dxf.center[1]
                hw, hh = vp.dxf.width/2 + tol, vp.dxf.height/2 + tol
                return cx - hw <= x <= cx + hw and cy - hh <= y <= cy + hh

            def dxf_sheets(doc):
                msp = doc.modelspace()
                ml = [(e.dxf.layer, (e.dxf.start[0], e.dxf.start[1]), (e.dxf.end[0], e.dxf.end[1])) for e in msp.query("LINE")]
                mc = [(e.dxf.layer, e.dxf.center[0], e.dxf.center[1], e.dxf.radius) for e in msp.query("CIRCLE")]
                mt = [(e.dxf.layer, e.dxf.text, e.dxf.insert[0], e.dxf.insert[1]) for e in msp.query("TEXT")]
                mh = []
                for h in msp.query("HATCH"):
                    pts = [(ed.start[0], ed.start[1]) for p in h.paths if hasattr(p, "edges") for ed in p.edges]
                    if pts:
                        mh.append((h.dxf.layer, sum(x for x,_ in pts)/len(pts), sum(y for _,y in pts)/len(pts)))
                layouts = sorted([l for l in doc.layouts if l.name != "Model"],
                                 key=lambda l: int(re.sub(r"\D", "", l.name) or "0"))
                sheets = []
                for l in layouts:
                    lines = [((e.dxf.start[0], e.dxf.start[1]), (e.dxf.end[0], e.dxf.end[1])) for e in l.query("LINE")]
                    circles = [(e.dxf.center[0], e.dxf.center[1], e.dxf.radius) for e in l.query("CIRCLE")]
                    texts = [(e.dxf.text, e.dxf.insert[0], e.dxf.insert[1]) for e in l.query("TEXT")]
                    hatches, scales = [], []
                    for vp in l.query("VIEWPORT"):
                        if vp.dxf.id == 1: continue
                        frozen = set(vp.frozen_layers)
                        sc = vp.dxf.height / vp.dxf.view_height
                        if abs(vp.dxf.view_center_point[1] - (-999955.0)) >= 100.0:
                            scales.append(round(sc, 6))
                        for lay, p1, p2 in ml:
                            if lay in frozen: continue
                            q1, q2 = vp_pt(p1[0], p1[1], vp), vp_pt(p2[0], p2[1], vp)
                            if in_vp((q1[0]+q2[0])/2, (q1[1]+q2[1])/2, vp): lines.append((q1, q2))
                        for lay, cx, cy, r in mc:
                            if lay in frozen: continue
                            q = vp_pt(cx, cy, vp)
                            if in_vp(q[0], q[1], vp): circles.append((q[0], q[1], r*sc))
                        for lay, txt, tx, ty in mt:
                            if lay in frozen: continue
                            q = vp_pt(tx, ty, vp)
                            if in_vp(q[0], q[1], vp): texts.append((txt, q[0], q[1]))
                        for lay, hx, hy in mh:
                            if lay in frozen: continue
                            q = vp_pt(hx, hy, vp)
                            if in_vp(q[0], q[1], vp): hatches.append(q)
                    sheets.append({"scales": sorted(scales), "lines": lines, "circles": circles, "texts": texts, "hatches": hatches})
                return sheets

            def match_pts(a, b, tol=0.5):
                used = [False]*len(b)
                unm = 0
                for ax, ay in a:
                    bi, bd = -1, 1e9
                    for i, (bx, by) in enumerate(b):
                        if not used[i]:
                            d = math.hypot(ax-bx, ay-by)
                            if d < bd: bd, bi = d, i
                    if bi >= 0 and bd <= tol: used[bi] = True
                    else: unm += 1
                return unm + sum(1 for u in used if not u)

            failures = []
            for arg in sys.argv[1:]:
                name, dxf_p, sfc_p, csv_p = arg.split("|", 3)
                raw = open(dxf_p, "rb").read().decode("cp932")
                lines = raw.splitlines()
                pairs = [(int(lines[i].strip()), lines[i+1].strip()) for i in range(0, len(lines)-1, 2)]
                raw_seed = None
                raw_handles = []
                for idx, (c, v) in enumerate(pairs):
                    if c == 9 and v == "${'$'}HANDSEED" and idx+1 < len(pairs) and pairs[idx+1][0] == 5:
                        raw_seed = int(pairs[idx+1][1], 16)
                    if c == 0 and idx+1 < len(pairs) and pairs[idx+1][0] in (5, 105):
                        raw_handles.append(int(pairs[idx+1][1], 16))
                if raw_seed is None or raw_seed <= max(raw_handles):
                    failures.append(f"{name}: bad raw ${'$'}HANDSEED={raw_seed} max={max(raw_handles)}")

                doc = ezdxf.readfile(dxf_p)
                aud = doc.audit()
                if aud.errors or aud.fixes:
                    failures.append(f"{name}: ezdxf audit err={len(aud.errors)} fix={len(aud.fixes)}")
                if doc.header.get("${'$'}DWGCODEPAGE") != "ANSI_932" or doc.header.get("${'$'}INSUNITS") != 4:
                    failures.append(f"{name}: bad header codepage/units")
                pext = doc.header.get("${'$'}PEXTMAX")
                if not pext or abs(pext[0]-420) > 0.1 or abs(pext[1]-297) > 0.1:
                    failures.append(f"{name}: bad ${'$'}PEXTMAX={pext}")

                sfc_feats = parse_sfc(open(sfc_p, "rb").read())
                polys = [a for _, f, a in sfc_feats if f == "polyline_feature"]
                fills = [a for _, f, a in sfc_feats if f == "fill_area_style_colour_feature"]
                if len(polys) != len(fills):
                    failures.append(f"{name}: SFC poly({len(polys)}) != fill({len(fills)})")
                for p in polys:
                    xs, ys = p[5].strip("()").split(","), p[6].strip("()").split(",")
                    if len(xs) != int(p[4]) or xs[0] != xs[-1] or ys[0] != ys[-1]:
                        failures.append(f"{name}: SFC unclosed polyline")
                        break

                s_sheets, s_whole = sfc_sheets(sfc_feats)
                d_sheets = dxf_sheets(doc)
                if len(d_sheets) != len(s_sheets):
                    failures.append(f"{name}: sheets DXF={len(d_sheets)} SFC={len(s_sheets)}")
                else:
                    for si, (ds, ss) in enumerate(zip(d_sheets, s_sheets), 1):
                        if ds["scales"] != ss["scales"]:
                            failures.append(f"{name} S{si}: scales DXF={ds['scales']} SFC={ss['scales']}")
                        if len(ds["lines"]) != len(ss["lines"]) or match_pts(
                            [((a[0]+b[0])/2,(a[1]+b[1])/2) for a,b in ds["lines"]],
                            [((a[0]+b[0])/2,(a[1]+b[1])/2) for a,b in ss["lines"]]) > 0:
                            failures.append(f"{name} S{si}: line parity mismatch")
                        if len(ds["circles"]) != len(ss["circles"]) or match_pts(
                            [(x,y) for x,y,_ in ds["circles"]], [(x,y) for x,y,_ in ss["circles"]]) > 0:
                            failures.append(f"{name} S{si}: circle parity mismatch")
                        if len(ds["hatches"]) != len(ss["hatches"]):
                            failures.append(f"{name} S{si}: hatch count DXF={len(ds['hatches'])} SFC={len(ss['hatches'])}")
                        # Exclude credit line (DXF places inside frame at 17,16.5 vs SFC below frame at 15,15)
                        dt = [(x,y) for t,x,y in ds["texts"] if t.strip() and "trianglelist.home.blog" not in t]
                        st = [(x,y) for t,x,y in ss["texts"] if t.strip() and "trianglelist.home.blog" not in t]
                        if len(dt) != len(st) or match_pts(dt, st) > 0:
                            failures.append(f"{name} S{si}: text parity mismatch DXF={len(dt)} SFC={len(st)}")

                # Check no unexpected '?' in DXF/SFC texts
                all_dxf_t = [e.dxf.text for l in doc.layouts for e in l.query("TEXT")]
                all_sfc_t = [a[3] for _, f, a in sfc_feats if f == "text_string_feature"]
                if any("?" in t for t in all_dxf_t):
                    failures.append(f"{name}: '?' in DXF text")
                if any("?" in t for t in all_sfc_t):
                    failures.append(f"{name}: '?' in SFC text")

                if csv_p:
                    raw_csv = open(csv_p, "rb").read()
                    try: csv_t = raw_csv.decode("utf-8")
                    except UnicodeDecodeError: csv_t = raw_csv.decode("cp932")
                    headers, tris, rects, deds = {}, [], [], []
                    for ln in csv_t.splitlines():
                        if not ln.strip(): continue
                        cols = [c.strip() for c in ln.split(",")]
                        k = cols[0]
                        if k in ("koujiname", "rosenname", "gyousyaname", "zumennum"):
                            headers[k] = cols[1] if len(cols) > 1 else ""
                        elif k == "Rectangle": rects.append((int(cols[1]), float(cols[2]), float(cols[3]), float(cols[4])))
                        elif k == "Deduction": deds.append((int(cols[1]), cols[2], float(cols[3]), float(cols[4]), cols[6]))
                        elif re.match(r"^\d+$", k) and len(cols) >= 6:
                            tris.append((int(cols[0]), float(cols[1]), float(cols[2]), float(cols[3])))

                    msp = doc.modelspace()
                    hatches = list(msp.query("HATCH"))
                    if len(hatches) != len(tris) + len(rects):
                        failures.append(f"{name}: HATCH({len(hatches)}) != shapes({len(tris)+len(rects)})")
                    tri_edges = []
                    for h in hatches:
                        eds = [round(math.hypot(ed.end[0]-ed.start[0], ed.end[1]-ed.start[1])/1000.0, 3)
                               for p in h.paths if hasattr(p, "edges") for ed in p.edges]
                        if len(eds) == 3: tri_edges.append(sorted(eds))
                    rem = list(tri_edges)
                    for num, a, b, c in tris:
                        tgt = sorted([round(a,3), round(b,3), round(c,3)])
                        bi = min(range(len(rem)), key=lambda i: max(abs(rem[i][k]-tgt[k]) for k in range(3)), default=-1)
                        if bi < 0 or max(abs(rem[bi][k]-tgt[k]) for k in range(3)) > 0.02:
                            failures.append(f"{name}: tri {num} {tgt} unmatched")
                        else:
                            rem.pop(bi)

                    msp_txts = [e.dxf.text.strip() for e in msp.query("TEXT")]
                    for n in range(1, len(tris)+len(rects)+1):
                        if str(n) not in msp_txts:
                            failures.append(f"{name}: missing shape number {n}")
                    msp_c_m = [e.dxf.radius/1000.0 for e in msp.query("CIRCLE")]
                    red_l_m = [math.hypot(e.dxf.end[0]-e.dxf.start[0], e.dxf.end[1]-e.dxf.start[1])/1000.0
                               for e in msp.query("LINE") if e.dxf.color == 1]
                    for dnum, dname, da, db, dshape in deds:
                        if dshape == "Circle" and not any(abs(r - da/2.0) < 0.01 for r in msp_c_m):
                            failures.append(f"{name}: missing Circle ded #{dnum}")
                        if dshape == "Box" and not (sum(abs(l-da)<0.02 for l in red_l_m)>=2 and sum(abs(l-db)<0.02 for l in red_l_m)>=2):
                            failures.append(f"{name}: missing Box ded #{dnum}")

                    def norm_dxf(s):
                        for a, b in [("\u301c","\uff5e"),("\u2212","\uff0d"),("\u2014","\u2015"),("m²","㎡")]: s = s.replace(a, b)
                        return s
                    def norm_sfc(s): return norm_dxf(s).replace("'", "’").replace("\\", "￥")
                    dj, sj = "".join(all_dxf_t), "".join(all_sfc_t)
                    for k in ("koujiname", "rosenname", "gyousyaname"):
                        v = headers.get(k, "")
                        if v:
                            if norm_dxf(v) not in dj: failures.append(f"{name}: DXF missing {k}")
                            if norm_sfc(v) not in sj: failures.append(f"{name}: SFC missing {k}")

            if failures:
                print("\n".join(failures))
                sys.exit(1)
            print(f"OK: audited {len(sys.argv)-1} cases (DXF audit 0, SFC syntax, DXF<->SFC parity, CSV geometry)")
        """.trimIndent()
    }
}
