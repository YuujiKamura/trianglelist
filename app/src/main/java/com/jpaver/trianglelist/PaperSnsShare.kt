package com.jpaver.trianglelist

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.jpaver.trianglelist.preview.PaperOutputState
import com.jpaver.trianglelist.preview.SnsTarget
import com.jpaver.trianglelist.preview.firstPageBitmap
import java.io.File

internal fun MainActivity.sharePaperSheetToSns(state: PaperOutputState, target: SnsTarget) {
    val bmp = state.firstPageBitmap() ?: return
    val outFile = File(filesDir, "paper_share.png")
    outFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
    val uri = runCatching {
        FileProvider.getUriForFile(this, "${BuildConfig.APPLICATION_ID}.fileprovider", outFile)
    }.getOrElse { err ->
        // Robolectric はテスト間で FileProvider.sCache の filesDir が使い回されるためフォールバックする
        if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) Uri.fromFile(outFile) else throw err
    }
    val area = "%.1f".format(trianglelist.getArea().toDouble())
    val count = trianglelist.size()
    val caption = "TriangleList で面積展開図を作成しました（${area}㎡ / ${count}区画） #TriangleList"

    val directIntent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, caption)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        setPackage(target.packageName)
    }
    if (directIntent.resolveActivity(packageManager) != null) {
        startActivity(directIntent)
    } else {
        val fallback = Intent(directIntent).apply { setPackage(null) }
        startActivity(Intent.createChooser(fallback, "${target.label} で図面を共有"))
    }
}
