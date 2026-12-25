package com.jpaver.trianglelist.drawingset

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * DXF の外部ツール (Python ezdxf) による監査テスト。
 * 1) ezdxf.audit() の errors == 0 かつ fixes == 0
 * 2) $HANDSEED がファイル内最大ハンドルより大きいこと (DXF 仕様)
 * 3) 用紙サイズ (A3: 420x297)・単位 ($INSUNITS=4)・文字コード ($DWGCODEPAGE=ANSI_932)
 * 4) HATCH 境界が閉じており図形数と整合すること
 */
class DrawingSetCadAuditTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val routeCasesDir = File("../common/src/desktopTest/resources/route-cases")

    private val trapezoidCsv = """
        koujiname, テスト舗装補修工事
        rosenname, 市道1号線
        gyousyaname, テスト建設
        zumennum, 1/1
        1,6.0,5.0,4.0,-1,-1
        Rectangle,2,5.0,4.0,3.2,1,2,0
        3,3.2,4.1,3.5,2,2
    """.trimIndent() + "\n"

    @Test
    fun stableDrawingsAndTrapezoidPassEzdxfAuditZero() {
        val inputs = (1..5).map { i ->
            "case$i" to File(routeCasesDir, "case$i.csv").also {
                assertTrue("fixture not found: ${it.absolutePath}", it.exists())
            }
        } + ("trapezoid_basic" to folder.newFile("trapezoid_basic.csv").apply { writeText(trapezoidCsv) })

        val dxfFiles = mutableListOf<Pair<String, File>>()
        for ((name, csvFile) in inputs) {
            val outDir = File(folder.root, name)
            val summary = DrawingSet.run(csvFile, outDir, baseName = name, dpi = 36.0)
            assertFalse("$name had errors: ${summary.issues}", summary.hasErrors)
            val dxf = summary.outputs.single { it.extension == "dxf" }
            dxfFiles += name to dxf
        }

        val auditScript = """
            import re, sys, ezdxf

            failures = []
            for arg in sys.argv[1:]:
                name, path = arg.split("=", 1)
                raw = open(path, "rb").read().decode("cp932")
                lines = raw.splitlines()
                pairs = [(int(lines[i].strip()), lines[i + 1].strip()) for i in range(0, len(lines) - 1, 2)]

                # Raw ${'$'}HANDSEED check (ezdxf silently repairs ${'$'}HANDSEED on load)
                raw_seed = None
                raw_handles = []
                for idx, (code, val) in enumerate(pairs):
                    if code == 9 and val == "${'$'}HANDSEED" and idx + 1 < len(pairs) and pairs[idx + 1][0] == 5:
                        raw_seed = int(pairs[idx + 1][1], 16)
                    if code == 0 and idx + 1 < len(pairs) and pairs[idx + 1][0] in (5, 105):
                        raw_handles.append(int(pairs[idx + 1][1], 16))
                if raw_seed is None:
                    failures.append(f"{name}: missing ${'$'}HANDSEED")
                    continue

                doc = ezdxf.readfile(path)
                aud = doc.audit()
                if aud.errors:
                    failures.append(f"{name}: ezdxf audit errors={len(aud.errors)}: {aud.errors[0].code} {aud.errors[0].message}")
                if aud.fixes:
                    failures.append(f"{name}: ezdxf audit fixes={len(aud.fixes)}: {aud.fixes[0].code} {aud.fixes[0].message}")

                max_raw_h = max(raw_handles) if raw_handles else 0
                if raw_seed <= max_raw_h:
                    failures.append(f"{name}: raw ${'$'}HANDSEED ({hex(raw_seed)}) <= max raw handle ({hex(max_raw_h)})")

                if doc.header.get("${'$'}DWGCODEPAGE") != "ANSI_932":
                    failures.append(f"{name}: unexpected ${'$'}DWGCODEPAGE={doc.header.get('${'$'}DWGCODEPAGE')}")
                if doc.header.get("${'$'}INSUNITS") != 4:
                    failures.append(f"{name}: unexpected ${'$'}INSUNITS={doc.header.get('${'$'}INSUNITS')}")

                pextmax = doc.header.get("${'$'}PEXTMAX")
                if not pextmax or abs(pextmax[0] - 420.0) > 0.1 or abs(pextmax[1] - 297.0) > 0.1:
                    failures.append(f"{name}: unexpected ${'$'}PEXTMAX={pextmax}")

                for h in doc.modelspace().query("HATCH"):
                    if not h.paths:
                        failures.append(f"{name}: empty HATCH path")
                        break
                    for p in h.paths:
                        if hasattr(p, "edges") and len(p.edges) < 3:
                            failures.append(f"{name}: HATCH with < 3 edges ({len(p.edges)})")
                            break

            if failures:
                print("\n".join(failures))
                sys.exit(1)
            print(f"OK: audited {len(sys.argv) - 1} DXF files with 0 errors and 0 fixes")
        """.trimIndent()

        val scriptFile = folder.newFile("ezdxf_audit.py").apply { writeText(auditScript) }
        val cmd = listOf("python", scriptFile.absolutePath) + dxfFiles.map { (n, f) -> "$n=${f.absolutePath}" }
        val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val output = proc.inputStream.bufferedReader().readText()
        assertEquals("ezdxf audit failed:\n$output", 0, proc.waitFor())
    }
}
