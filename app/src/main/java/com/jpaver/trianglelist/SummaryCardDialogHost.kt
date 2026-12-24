package com.jpaver.trianglelist

import android.app.Dialog
import android.content.Intent
import android.graphics.Bitmap
import android.view.ViewGroup
import android.view.Window
import androidx.core.content.FileProvider
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.jpaver.trianglelist.preview.PaperOutputState
import com.jpaver.trianglelist.preview.SummaryCardSpec
import com.jpaver.trianglelist.preview.SummaryCardState
import com.jpaver.trianglelist.preview.SummaryCardTri
import com.jpaver.trianglelist.preview.createSummaryCardView
import com.jpaver.trianglelist.preview.renderSummaryCardBitmap
import com.jpaver.trianglelist.share.ShareCardPayload
import com.jpaver.trianglelist.share.ShareCardTriangle
import com.jpaver.trianglelist.share.encodeFragment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val SHARE_WEB_BASE_URL = "https://yuujikamura.github.io/trianglelist/share/"

internal fun MainActivity.showSummaryCardDialog(paperState: PaperOutputState) {
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val title = listOf(paperState.form.project, paperState.form.route)
        .filter { it.isNotBlank() }
        .joinToString(" / ")

    val cardTris = mutableListOf<SummaryCardTri>()
    val payloadTris = mutableListOf<ShareCardTriangle>()
    trianglelist.forEach { t ->
        val p0 = t.point[0]
        val p1 = t.pointAB
        val p2 = t.pointBC
        val pts = listOf(p0.x to p0.y, p1.x to p1.y, p2.x to p2.y)
        cardTris.add(SummaryCardTri(t.mynumber, pts))
        payloadTris.add(
            ShareCardTriangle(
                no = t.mynumber,
                a = (t.length.getOrNull(0) ?: 0f).toDouble(),
                b = (t.length.getOrNull(1) ?: 0f).toDouble(),
                c = (t.length.getOrNull(2) ?: 0f).toDouble(),
                area = t.getArea().toDouble(),
                pts = listOf(
                    listOf(p0.x, p0.y),
                    listOf(p1.x, p1.y),
                    listOf(p2.x, p2.y),
                ),
            ),
        )
    }

    val mixed = mixedShapes()
    mixed.all.forEach { s -> cardTris.add(SummaryCardTri(s.mynumber, s.vertices().map { it.x to it.y })) }

    val totalArea = trianglelist.getArea().toDouble() + mixed.area()
    val count = trianglelist.size() + mixed.size
    val spec = SummaryCardSpec(
        title = title,
        date = today,
        areaSqm = totalArea,
        count = count,
        tris = cardTris,
    )
    val cardState = SummaryCardState(spec = spec, anonymize = true)

    val dialog = Dialog(this)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val view = createSummaryCardView(
        context = this,
        state = cardState,
        onShareImage = { anonymize ->
            val bmp = renderSummaryCardBitmap(spec, anonymize)
            val outFile = File(filesDir, "summary_card.png")
            outFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
            val uri = FileProvider.getUriForFile(this, "${BuildConfig.APPLICATION_ID}.fileprovider", outFile)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(
                    Intent.EXTRA_TEXT,
                    if (anonymize || title.isBlank()) "面積 %.1f㎡ (%d区画)".format(totalArea, count)
                    else "$title %.1f㎡ (%d区画)".format(totalArea, count),
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "SNS / LINE カードを共有"))
        },
        onShareLink = share@{ anonymize ->
            // 共有ページは三角形しか描けない。台形を抜いて送ると面積と図が食い違う
            if (!mixed.isEmpty) {
                showToast(getString(R.string.trapezoid_no_link))
                return@share
            }
            val payload = ShareCardPayload(
                v = 1,
                anon = anonymize,
                title = title,
                date = today,
                area = totalArea,
                count = count,
                tris = payloadTris,
            ).sanitized()
            val url = "$SHARE_WEB_BASE_URL#d=${encodeFragment(payload)}"
            val header = if (anonymize || title.isBlank()) "計測結果 %.1f㎡ (%d区画)".format(totalArea, count)
            else "$title %.1f㎡ (%d区画)".format(totalArea, count)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, "$header\n$url")
            }
            startActivity(Intent.createChooser(shareIntent, "プレビューURLを共有"))
        },
        onClose = { dialog.dismiss() },
    )
    dialog.setContentView(view)
    dialog.window?.decorView?.let { decor ->
        decor.setViewTreeLifecycleOwner(this)
        decor.setViewTreeSavedStateRegistryOwner(this)
    }
    dialog.show()
    dialog.window?.setLayout(
        (resources.displayMetrics.widthPixels * 0.94f).toInt(),
        ViewGroup.LayoutParams.WRAP_CONTENT,
    )
}
