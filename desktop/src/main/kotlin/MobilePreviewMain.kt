import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.awt.ComposeWindow
import com.jpaver.trianglelist.preview.MobilePreviewScreen
import java.awt.EventQueue
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Path
import javax.swing.WindowConstants
import org.jetbrains.skia.EncodedImageFormat
import kotlin.concurrent.thread

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    EventQueue.invokeLater {
        val window = ComposeWindow()
        val title = mutableStateOf("TriangleList UI Preview")
        val enabled = mutableStateOf(false)
        val toggle = { enabled.value = !enabled.value }
        window.title = "TriangleList Mobile Preview"
        window.defaultCloseOperation = WindowConstants.EXIT_ON_CLOSE
        window.setSize(412, 915)
        window.setContent { MobilePreviewScreen(title.value, enabled.value, toggle) }
        window.isVisible = true

        val outputDir = Path.of("build", "mobile-preview").toAbsolutePath()
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        println("Mobile UI control port: ${server.localPort}")
        thread(name = "mobile-preview-control", isDaemon = true) {
            while (true) {
                server.accept().use { client ->
                    client.soTimeout = 2000
                    val reply = runCatching {
                        val command = client.getInputStream().bufferedReader().readLine().orEmpty()
                        var response = ""
                        EventQueue.invokeAndWait {
                            response = when {
                                command == "state" -> "ok layout=${enabled.value}"
                                command == "toggle" -> {
                                    toggle()
                                    "ok layout=${enabled.value}"
                                }
                                command.startsWith("title ") -> {
                                    title.value = command.removePrefix("title ").take(120)
                                    "ok"
                                }
                                command == "capture" -> {
                                    val scene = ImageComposeScene(412, 915) {
                                        MobilePreviewScreen(title.value, enabled.value, toggle)
                                    }
                                    val png = try {
                                        scene.render().use { image ->
                                            checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).use { it.bytes }
                                        }
                                    } finally {
                                        scene.close()
                                    }
                                    outputDir.toFile().mkdirs()
                                    val file = outputDir.resolve("screen.png").toFile()
                                    file.writeBytes(png)
                                    "ok ${file.absolutePath}"
                                }
                                else -> "error commands: state, toggle, title <text>, capture"
                            }
                        }
                        response
                    }.getOrElse { "error ${it.cause?.message ?: it.message}" }
                    runCatching { client.getOutputStream().write((reply + "\n").toByteArray()) }
                }
            }
        }
    }
}
