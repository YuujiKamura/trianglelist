package com.jpaver.trianglelist

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import android.text.StaticLayout
import android.text.TextPaint
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.SketchText
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.preview.PhotoImportState
import com.jpaver.trianglelist.preview.PhotoImportStrings
import com.jpaver.trianglelist.preview.createPhotoImportView
import java.io.File
import kotlin.concurrent.thread

internal fun MainActivity.openPhotoImport(
    initialState: PhotoImportState = PhotoImportState(),
    photoUri: () -> Uri = ::cameraPhotoUri,
): AlertDialog {
    val state = initialState
    val strings = PhotoImportStrings(
        title = getString(R.string.photo_import_title),
        takePhoto = getString(R.string.photo_import_take_photo),
        pickPhoto = getString(R.string.photo_import_pick_image),
        howItWorks = getString(R.string.photo_import_how_it_works),
        afterSending = getString(R.string.photo_import_after_sending),
        anotherPhoto = getString(R.string.photo_import_another_photo),
        pasteAnswer = getString(R.string.photo_import_paste_answer),
        clipboardEmpty = getString(R.string.photo_import_clipboard_empty),
        notAnAnswer = getString(R.string.photo_import_not_an_answer),
        trapezoidCountLabel = getString(R.string.photo_import_trapezoid_count),
        triangleCountLabel = getString(R.string.photo_import_triangle_count),
        areaLabel = getString(R.string.photo_import_area),
        replace = getString(R.string.photo_import_replace),
        close = getString(R.string.photo_import_close),
    )
    val dialog = AlertDialog.Builder(this).create()
    val view = createPhotoImportView(
        context = this,
        state = state,
        strings = strings,
        onTakePhoto = {
            try {
                takePhotoForAiLauncher.launch(photoUri())
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.photo_import_no_camera, Toast.LENGTH_LONG).show()
            }
        },
        onPickPhoto = { pickImageForAiLauncher.launch("image/*") },
        onPasteAnswer = {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val text = cm.primaryClip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            state.applyPastedText(text, koujiname, rosenname, gyousyaname, zumennum)
        },
        onReplace = {
            val res = state.result ?: return@createPhotoImportView
            if (res.canReplace) {
                replaceDrawingFromSketch(res.csvText)
                dialog.dismiss()
            }
        },
        onClose = { dialog.dismiss() },
    )
    dialog.setView(view)
    // Compose は窓の根元 (decorView) から探すので、中の view に付けても見つからず落ちる
    dialog.window?.decorView?.let { decor ->
        decor.setViewTreeLifecycleOwner(this)
        decor.setViewTreeSavedStateRegistryOwner(this)
    }
    dialog.show()
    dialog.window?.setLayout(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    )
    photoImport = dialog to state
    return dialog
}

/** 撮った写真の置き場所。毎回同じなので、撮影中にアプリが閉じられても戻ってから渡せる。 */
internal fun MainActivity.cameraPhotoUri(): Uri =
    FileProvider.getUriForFile(this, "$packageName.fileprovider", File(filesDir, "photo_import_capture.jpg"))

/** 写真に指示文を書き込み、AI アプリを選ぶ画面を出す。 */
internal fun MainActivity.sharePhotoWithPrompt(photoUri: Uri) {
    thread(name = "photo-import") {
        val shared = runCatching {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", writePhotoWithPrompt(photoUri))
        }
            .onFailure { android.util.Log.w("PhotoImport", "could not prepare the photo", it) }
            .getOrNull()
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (shared == null) {
                Toast.makeText(this, R.string.photo_import_photo_unreadable, Toast.LENGTH_LONG).show()
            } else {
                waitForAnswer()
                startActivity(photoShareIntent(shared))
            }
        }
    }
}

/** 戻った時に「答えを貼り付け」が出ているようにする。撮影中に画面が作り直されていたら開き直す。 */
internal fun MainActivity.waitForAnswer() {
    val open = photoImport?.takeIf { it.first.isShowing }
    if (open == null) openPhotoImport(PhotoImportState(photoSent = true)) else open.second.photoSent = true
}

internal fun MainActivity.photoShareIntent(uri: Uri): Intent {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, uri)
        // 受け取るアプリもあるので添える。Gemini は画像と一緒の文を捨てるので、これには頼らない
        putExtra(Intent.EXTRA_TEXT, SketchText.IMAGE_NOTE_JA)
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(send, getString(R.string.photo_import_send_to_ai))
}

/**
 * 写真の上に指示文を書き足した 1 枚の画像を作る。
 * Gemini アプリは共有された画像の EXTRA_TEXT を捨てる (2026-12-24 実機で確認) が、画像の中の文は読む。
 */
internal fun Context.writePhotoWithPrompt(photoUri: Uri): File {
    val photo = decodePhoto(photoUri)
    val margin = photo.width / 45
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textSize = photo.width / 60f
    }
    val text = SketchText.IMAGE_NOTE_JA + "\n\n" + SketchText.PROMPT_JA
    val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, photo.width - margin * 2)
        .setLineSpacing(0f, 1.2f)
        .build()
    val top = layout.height + margin * 2
    val page = Bitmap.createBitmap(photo.width, top + photo.height, Bitmap.Config.ARGB_8888)
    Canvas(page).apply {
        drawColor(Color.WHITE)
        drawBitmap(photo, 0f, top.toFloat(), null)
        translate(margin.toFloat(), margin.toFloat())
        layout.draw(this)
    }
    photo.recycle()
    val file = File(filesDir, "photo_import_share.jpg")
    file.outputStream().use { check(page.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
    page.recycle()
    return file
}

/** 撮影時の向きに起こし、長辺を [PHOTO_LONG_SIDE] まで縮めて読む。 */
private fun Context.decodePhoto(uri: Uri): Bitmap {
    val raw = contentResolver.openInputStream(uri).use { input ->
        val bytes = checkNotNull(input).readBytes()
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        val options = BitmapFactory.Options()
        while (maxOf(size.outWidth, size.outHeight) / (options.inSampleSize.coerceAtLeast(1) * 2) >= PHOTO_LONG_SIDE) {
            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        }
        val degrees = when (
            ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        ) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)) { "not an image" } to degrees
    }
    val (bitmap, degrees) = raw
    val scale = (PHOTO_LONG_SIDE.toFloat() / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
    if (scale == 1f && degrees == 0f) return bitmap
    val matrix = Matrix().apply { postScale(scale, scale); postRotate(degrees) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

private const val PHOTO_LONG_SIDE = 2400

internal fun MainActivity.replaceDrawingFromSketch(csvText: String): Boolean {
    val doc = CsvCodec.parse(csvText)
    val newList = CsvCodec.build(doc, applyRecoverState = false)
    if (newList.size() == 0 && MixedShapes.of(doc, newList).isEmpty) return false

    val undoBackup = trianglelist.clone()
    val docBackup = figureDoc()
    val deductions = myDeductionList
    val savedProject = koujiname
    val savedRoute = findViewById<android.widget.EditText>(R.id.rosenname).text.toString()
        .ifBlank { rosenname }
    val savedContractor = gyousyaname
    val savedNumber = zumennum

    koujiname = savedProject
    rosenname = savedRoute
    gyousyaname = savedContractor
    zumennum = savedNumber

    // 図形の行だけを入れ替える。文字の大きさなどの指定は今の図面のまま
    currentDoc = docBackup.copy(figureRows = doc.figureRows, listAngle = doc.listAngle, dedRows = emptyList())
    setEditLists(newList, DeductionList())
    trilistUndo = undoBackup
    docUndo = docBackup
    dedlistUndo = deductions
    if (docBackup.figureRows.isNotEmpty()) {
        bindingMain.fabTable.fabUndo.backgroundTintList = getColorStateList(R.color.colorAccent)
    }
    isCSVsavedToPrivate = false
    flushAutosave()
    setTitles()
    return true
}
