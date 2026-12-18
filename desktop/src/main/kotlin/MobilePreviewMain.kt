import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.jpaver.trianglelist.preview.AutoLayoutCompareContent
import com.jpaver.trianglelist.preview.AutoLayoutCompareStrings
import com.jpaver.trianglelist.preview.AutoLayoutPreviewData
import com.jpaver.trianglelist.preview.ShareFileTypes
import com.jpaver.trianglelist.preview.shareFileExtensions
import java.awt.BasicStroke
import java.awt.Color
import java.awt.EventQueue
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Path
import javax.imageio.ImageIO
import javax.swing.JFrame
import javax.swing.WindowConstants
import kotlin.concurrent.thread

fun main() {
    System.setProperty("compose.swing.render.on.graphics", "true")
    EventQueue.invokeLater {
        val window = JFrame("TriangleList Mobile Preview")
        val composePanel = ComposePanel()
        val selectedPass = mutableStateOf(false)
        val freePage = mutableStateOf(0)
        val passPage = mutableStateOf(0)
        val lastAction = mutableStateOf("none")
        val showShare = mutableStateOf(false)
        val shareSelection = mutableStateOf(emptySet<String>())
        val savedShareSelection = mutableStateOf(emptySet<String>())
        fun confirmShare() {
            savedShareSelection.value = shareSelection.value
            lastAction.value = "share:" + shareFileExtensions.filter { it in shareSelection.value }.joinToString(",")
            showShare.value = false
        }

        val freePreview = AutoLayoutPreviewData(
            pages = listOf(
                sampleSheetBitmap("1/2 枚目 (1/150)", isPass = false, page = 1, total = 2),
                sampleSheetBitmap("2/2 枚目 (1/150)", isPass = false, page = 2, total = 2),
            ),
            sheetCount = 2,
            bandCount = 2,
            scaleLabel = "1/150",
            defaultPageIndex = 0,
        )
        val passPreview = AutoLayoutPreviewData(
            pages = listOf(
                sampleSheetBitmap("1/1 枚目 (1/100 自動配置)", isPass = true, page = 1, total = 1),
            ),
            sheetCount = 1,
            bandCount = 2,
            scaleLabel = "1/100",
            defaultPageIndex = 0,
        )
        val strings = AutoLayoutCompareStrings(
            freeTabSub = "無料・全${freePreview.sheetCount}枚",
            passTabSub = "${freePreview.sheetCount}枚→${passPreview.sheetCount}枚・自動配置",
        )

        window.defaultCloseOperation = WindowConstants.EXIT_ON_CLOSE
        window.setSize(412, 915)
        composePanel.setContent {
            if (showShare.value) {
                ShareFileTypes(
                    shareSelection.value,
                    { shareSelection.value = it },
                    ::confirmShare,
                    { showShare.value = false },
                )
                return@setContent
            }
            val activePage = if (selectedPass.value) passPage.value else freePage.value
            AutoLayoutCompareContent(
                freePreview = freePreview,
                passPreview = passPreview,
                selectedPassMode = selectedPass.value,
                pageIndex = activePage,
                strings = strings,
                onSelectPassMode = { selectedPass.value = it },
                onPageChange = { idx ->
                    if (selectedPass.value) passPage.value = idx else freePage.value = idx
                },
                onPrimaryAction = { isPass ->
                    lastAction.value = if (isPass) "purchase_30d" else "export_free"
                },
                onOpenFullEdition = { lastAction.value = "open_full_edition" },
                onOpenRecovery = { lastAction.value = "open_recovery" },
            )
        }
        window.contentPane = composePanel
        window.isVisible = true

        val outputDir = Path.of("build", "mobile-preview").toAbsolutePath()
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        println("Mobile UI control port: ${server.localPort}")
        System.out.flush()
        thread(name = "mobile-preview-control", isDaemon = false) {
            while (true) {
                val client = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                var shouldQuit = false
                client.use { sock ->
                    sock.soTimeout = 2000
                    val reply = runCatching {
                        val command = sock.getInputStream().bufferedReader().readLine().orEmpty().trim()
                        var response = ""
                        EventQueue.invokeAndWait {
                            val current = if (selectedPass.value) passPreview else freePreview
                            val curPage = if (selectedPass.value) passPage.value else freePage.value
                            response = when {
                                command == "state" ->
                                    "ok pass=${selectedPass.value} page=$curPage/${current.pages.size} action=${lastAction.value} share=${showShare.value} selected=${shareSelection.value.joinToString(",")}"
                                command == "screen share" || command == "screen compare" -> {
                                    if (command == "screen share" && !showShare.value) {
                                        shareSelection.value = savedShareSelection.value
                                    }
                                    showShare.value = command == "screen share"
                                    "ok"
                                }
                                command == "confirm" && showShare.value -> {
                                    confirmShare()
                                    "ok action=${lastAction.value}"
                                }
                                command.startsWith("select ") && showShare.value -> {
                                    val requested = command.removePrefix("select ").split(",").map { it.trim() }.toSet()
                                    if (requested.all { it in shareFileExtensions }) {
                                        shareSelection.value = requested
                                        "ok"
                                    } else "error unknown file extension"
                                }
                                command == "toggle" -> {
                                    selectedPass.value = !selectedPass.value
                                    "ok pass=${selectedPass.value}"
                                }
                                command == "tab free" -> {
                                    selectedPass.value = false
                                    "ok pass=false"
                                }
                                command == "tab pass" -> {
                                    selectedPass.value = true
                                    "ok pass=true"
                                }
                                command == "prev" -> {
                                    if (curPage > 0) {
                                        if (selectedPass.value) passPage.value = curPage - 1 else freePage.value = curPage - 1
                                    }
                                    "ok page=${if (selectedPass.value) passPage.value else freePage.value}"
                                }
                                command == "next" -> {
                                    if (curPage < current.pages.lastIndex) {
                                        if (selectedPass.value) passPage.value = curPage + 1 else freePage.value = curPage + 1
                                    }
                                    "ok page=${if (selectedPass.value) passPage.value else freePage.value}"
                                }
                                command == "capture" || command.startsWith("capture ") -> {
                                    val name = command.removePrefix("capture").trim()
                                        .ifEmpty { "screen.png" }
                                        .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                                    val panel = window.contentPane
                                    val image = BufferedImage(panel.width.coerceAtLeast(1), panel.height.coerceAtLeast(1), BufferedImage.TYPE_INT_RGB)
                                    val graphics = image.createGraphics()
                                    try {
                                        panel.printAll(graphics)
                                    } finally {
                                        graphics.dispose()
                                    }
                                    outputDir.toFile().mkdirs()
                                    val file = outputDir.resolve(name).toFile()
                                    check(ImageIO.write(image, "png", file))
                                    "ok ${file.absolutePath}"
                                }
                                command == "quit" -> {
                                    shouldQuit = true
                                    "ok bye"
                                }
                                else -> "error commands: state, screen share|compare, select <extensions>, confirm, toggle, tab free|pass, prev, next, capture [name], quit"
                            }
                        }
                        response
                    }.getOrElse { "error ${it.cause?.message ?: it.message}" }
                    runCatching { sock.getOutputStream().write((reply + "\n").toByteArray()) }
                }
                if (shouldQuit) {
                    runCatching { server.close() }
                    EventQueue.invokeLater {
                        window.dispose()
                        System.exit(0)
                    }
                    break
                }
            }
        }
    }
}

private fun sampleSheetBitmap(label: String, isPass: Boolean, page: Int, total: Int): ImageBitmap {
    val w = 840
    val h = 594
    val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    val g = img.createGraphics()
    try {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color.WHITE
        g.fillRect(0, 0, w, h)
        g.color = Color(0x22, 0x22, 0x22)
        g.stroke = BasicStroke(2f)
        g.drawRect(24, 24, w - 48, h - 48)
        g.drawRect(w - 220, h - 130, 196, 106)
        g.font = Font("SansSerif", Font.BOLD, 22)
        g.drawString("面積展開図  $label", 48, 66)

        // サンプル路線図形
        g.color = Color(0xE8, 0xF3, 0xFF)
        g.fillPolygon(intArrayOf(110, 480, 460, 130), intArrayOf(180, 150, 250, 270), 4)
        g.color = Color(0x0B, 0x57, 0xD0)
        g.stroke = BasicStroke(2f)
        g.drawPolygon(intArrayOf(110, 480, 460, 130), intArrayOf(180, 150, 250, 270), 4)
        if (isPass) {
            g.fillPolygon(intArrayOf(130, 520, 500, 150), intArrayOf(320, 290, 390, 410), 4)
            g.drawPolygon(intArrayOf(130, 520, 500, 150), intArrayOf(320, 290, 390, 410), 4)
        }
        g.color = Color(0x44, 0x47, 0x4E)
        g.font = Font("SansSerif", Font.PLAIN, 16)
        g.drawString("図面番号 $page/$total", w - 195, h - 55)
    } finally {
        g.dispose()
    }
    return img.toComposeImageBitmap()
}
