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
import android.os.Handler
import android.os.Looper
import android.text.StaticLayout
import android.text.TextPaint
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.preference.PreferenceManager
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.jpaver.trianglelist.datamanager.CombineDirection
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.PaperLayout
import com.jpaver.trianglelist.datamanager.SketchText
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.preview.PhotoFigure
import com.jpaver.trianglelist.preview.PhotoImportState
import com.jpaver.trianglelist.preview.PhotoImportStrings
import com.jpaver.trianglelist.preview.createPhotoImportView
import com.jpaver.trianglelist.preview.showPages
import com.jpaver.trianglelist.preview.showSavedPhotos
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun MainActivity.openPhotoImport(initialState: PhotoImportState = remainingPhotoFigures()): AlertDialog {
    photoImport?.first?.takeIf { it.isShowing }?.dismiss()
    val state = initialState
    val strings = PhotoImportStrings(
        title = getString(R.string.photo_import_title),
        takePhoto = getString(R.string.photo_import_take_photo),
        pickPhoto = getString(R.string.photo_import_pick_image),
        steps = resources.getStringArray(R.array.photo_import_steps).toList(),
        photoTip = getString(R.string.photo_import_tip),
        anotherPhoto = getString(R.string.photo_import_another_photo),
        pasteAnswer = getString(R.string.photo_import_paste_answer),
        clipboardEmpty = getString(R.string.photo_import_clipboard_empty),
        notAnAnswer = getString(R.string.photo_import_not_an_answer),
        trapezoidCountLabel = getString(R.string.photo_import_trapezoid_count),
        triangleCountLabel = getString(R.string.photo_import_triangle_count),
        areaLabel = getString(R.string.photo_import_area),
        replace = getString(R.string.photo_import_replace),
        close = getString(R.string.photo_import_close),
        figureLabel = { i, n -> getString(R.string.photo_import_figure, i, n) },
        figureApplied = getString(R.string.photo_import_figure_applied),
        discard = getString(R.string.photo_import_discard),
        rotateFigure = { deg -> getString(R.string.photo_import_rotate_figure, deg) },
        combineAll = { n -> getString(R.string.photo_import_combine_all, n) },
        directionLabel = { dir ->
            when (dir) {
                CombineDirection.LEFT_TO_RIGHT -> getString(R.string.photo_import_dir_lr)
                CombineDirection.RIGHT_TO_LEFT -> getString(R.string.photo_import_dir_rl)
                CombineDirection.TOP_TO_BOTTOM -> getString(R.string.photo_import_dir_tb)
                CombineDirection.BOTTOM_TO_TOP -> getString(R.string.photo_import_dir_bt)
            }
        },
        pageLabel = { i, n ->
            if (n == 1) getString(R.string.paper_output_single_page) else getString(R.string.paper_output_page, i, n)
        },
        zoomLabel = { getString(R.string.paper_output_zoom, it) },
        savedPhotosTitle = { n -> getString(R.string.photo_import_saved_title, n) },
        savedPhotosHint = getString(R.string.photo_import_saved_hint),
        savedPhotoDelete = getString(R.string.photo_import_saved_delete),
    )
    refreshSavedPhotos(state)
    val dialog = AlertDialog.Builder(this).create()
    val view = createPhotoImportView(
        context = this,
        state = state,
        strings = strings,
        onTakePhoto = {
            try {
                takePhotoForAiLauncher.launch(cameraPhotoUri())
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
            keepPhotoFigures(state)
        },
        onReplace = {
            val figure = state.figure ?: return@createPhotoImportView
            if (figure.result.canReplace) replaceAfterAskingToSave(MainActivity.REPLACE_WITH_FIGURE + figure.no)
        },
        onClose = { dialog.dismiss() },
        onStartOver = {
            val left = state.figures.count { !it.applied }
            val startOver = {
                state.startOver()
                keepPhotoFigures(state)
                refreshSavedPhotos(state)
            }
            if (left < 2) startOver() else confirmDiscard(getString(R.string.photo_import_discard_all, left), startOver)
        },
        onDiscard = {
            val figure = state.figure
            val discard = {
                state.discardShown()
                keepPhotoFigures(state)
            }
            if (figure?.applied == true) discard() else confirmDiscard(getString(R.string.photo_import_discard_one), discard)
        },
        onPreview = { figure ->
            lifecycleScope.launch {
                val pages = photoFigurePages(figure, state.csvFor(figure))
                if (dialog.isShowing) state.showPages(figure, pages)
            }
        },
        onCombineAll = {
            if (state.figures.count { it.result.canReplace } >= 2) {
                replaceAfterAskingToSave(MainActivity.REPLACE_WITH_ALL_FIGURES)
            }
        },
        onSelectSavedPhoto = { saved ->
            if (state.isPreparingPhoto) return@createPhotoImportView
            val file = PhotoImportLibrary.fileFor(this, saved.id)
            if (file == null) {
                Toast.makeText(this, R.string.photo_import_photo_unreadable, Toast.LENGTH_LONG).show()
                removeSavedPhotoFromState(state, saved.id)
            } else {
                shareSavedPhotoWithPrompt(file)
            }
        },
        onDeleteSavedPhoto = { saved ->
            if (state.isPreparingPhoto) return@createPhotoImportView
            confirmDeleteSavedPhoto(saved.label) {
                PhotoImportLibrary.delete(this, saved.id)
                removeSavedPhotoFromState(state, saved.id)
            }
        },
    )
    dialog.setView(view)
    // Compose は窓の根元 (decorView) から探すので、中の view に付けても見つからず落ちる
    dialog.window?.decorView?.let { decor ->
        decor.setViewTreeLifecycleOwner(this)
        decor.setViewTreeSavedStateRegistryOwner(this)
    }
    dialog.show()
    // 図を切り替えて高さが変わっても、送りのボタンが動かないように上にそろえる
    dialog.window?.setGravity(android.view.Gravity.TOP)
    dialog.window?.setLayout(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    )
    dialog.setOnDismissListener {
        savedPhotoLoadGen.incrementAndGet()
        state.releaseBitmaps()
    }
    photoImport = dialog to state
    return dialog
}

private fun MainActivity.confirmDiscard(message: String, discard: () -> Unit) {
    AlertDialog.Builder(this).setMessage(message)
        .setPositiveButton(R.string.photo_import_discard_yes) { _, _ -> discard() }
        .setNegativeButton(R.string.replace_unsaved_cancel, null)
        .show()
}

private fun MainActivity.confirmDeleteSavedPhoto(label: String, delete: () -> Unit) {
    AlertDialog.Builder(this)
        .setMessage(getString(R.string.photo_import_saved_delete_confirm, label))
        .setPositiveButton(R.string.photo_import_saved_delete) { _, _ -> delete() }
        .setNegativeButton(R.string.replace_unsaved_cancel, null)
        .show()
}

private val savedPhotoLoadGen = AtomicLong(0)

internal fun MainActivity.refreshSavedPhotos(state: PhotoImportState) {
    val gen = savedPhotoLoadGen.incrementAndGet()
    lifecycleScope.launch {
        val entries = withContext(Dispatchers.IO) {
            PhotoImportLibrary.loadSavedEntries(this@refreshSavedPhotos)
        }
        if (isFinishing || isDestroyed) return@launch
        if (savedPhotoLoadGen.get() != gen) return@launch
        val active = photoImport
        if (active != null && active.second === state && !active.first.isShowing) return@launch
        state.showSavedPhotos(entries.map { Triple(it.id, it.label, it.thumbnail) })
    }
}

private fun removeSavedPhotoFromState(state: PhotoImportState, id: String) {
    savedPhotoLoadGen.incrementAndGet()
    state.savedPhotos = state.savedPhotos.filterNot { it.id == id }
}

private const val PREF_ANSWER = "photo_answer"
private const val PREF_ROUTE = "photo_answer_route"
private const val PREF_KEPT = "photo_figures_kept"
private const val PREF_APPLIED = "photo_figures_applied"

/** まだ画面に出していない図があれば、答えごと残す。無ければ消す。 */
internal fun MainActivity.keepPhotoFigures(state: PhotoImportState) {
    val left = state.left > 0
    PreferenceManager.getDefaultSharedPreferences(this).edit {
        if (left) {
            putString(PREF_ANSWER, state.answer)
            putString(PREF_ROUTE, state.route)
            putStringSet(PREF_KEPT, state.figures.map { "${it.no}" }.toSet())
            putStringSet(PREF_APPLIED, state.figures.filter { it.applied }.map { "${it.no}" }.toSet())
        } else {
            listOf(PREF_ANSWER, PREF_ROUTE, PREF_KEPT, PREF_APPLIED).forEach(::remove)
        }
    }
}

/** 残してある図。無ければ、写真を選ぶ所から。 */
internal fun MainActivity.remainingPhotoFigures(): PhotoImportState = PhotoImportState().apply {
    val prefs = PreferenceManager.getDefaultSharedPreferences(this@remainingPhotoFigures)
    val answer = prefs.getString(PREF_ANSWER, null) ?: return@apply
    fun numbers(key: String) = prefs.getStringSet(key, null).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()
    restore(answer, numbers(PREF_KEPT), numbers(PREF_APPLIED), prefs.getString(PREF_ROUTE, null) ?: rosenname)
}

/** 残してある図の 1 つを画面に出す。 */
internal fun MainActivity.showPhotoFigure(no: Int) {
    val openState = photoImport?.second
    val state = remainingPhotoFigures()
    val figure = state.figures.firstOrNull { it.no == no } ?: return
    val rot = openState?.rotationOf(no) ?: 0
    val csv = if (rot == 0) figure.result.csvText
    else CsvCodec.serialize(SketchText.applyFigureRotation(CsvCodec.parse(figure.result.csvText), rot))
    if (!replaceDrawingFromSketch(csv, figure.source.routeName)) return
    state.markApplied(no)
    keepPhotoFigures(state)
    photoImport?.first?.dismiss()
    if (state.left > 0) Toast.makeText(this, getString(R.string.photo_import_figures_left, state.left), Toast.LENGTH_LONG).show()
}

/** 使える図をすべて重ならないように整列配置し、1 つの図面として画面に出す。 */
internal fun MainActivity.showAllPhotoFigures() {
    val openState = photoImport?.second
    val state = remainingPhotoFigures()
    val usable = state.figures.filter { it.result.canReplace }
    if (usable.size < 2) return
    val direction = openState?.combineDirection ?: CombineDirection.LEFT_TO_RIGHT
    val rotations = openState?.rotationSnapshot().orEmpty()
    val combined = SketchText.combineFigures(
        figures = usable.map { it.source },
        projectName = koujiname,
        routeName = state.route.ifEmpty { rosenname },
        contractor = gyousyaname,
        drawingNumber = zumennum,
        direction = direction,
        rotations = rotations,
    )
    if (!combined.canReplace) return
    if (!replaceDrawingFromSketch(combined.csvText, state.route)) return
    usable.forEach { state.markApplied(it.no) }
    keepPhotoFigures(state)
    photoImport?.first?.dismiss()
}

/** 図面出力と同じ紙面。まだ画面に出していない図なので、今の図面の紙面 (保持している 1 枚) には触らない。 */
private suspend fun MainActivity.photoFigurePages(figure: PhotoFigure, csvText: String = figure.result.csvText): List<Bitmap> {
    val params = currentPaperOutputForm().params(singleBandPerSheet = false)?.copy(areaTable = false) ?: return emptyList()
    val doc = CsvCodec.parse(csvText)
    val list = CsvCodec.build(doc)
    if (list.size() == 0 && MixedShapes.of(doc, list).isEmpty) return emptyList()
    val snap = drawingSnapshot(params, list, DeductionList(), figure.source.routeName.ifEmpty { rosenname }, doc.takeIf { it.hasRectangles })
    return withContext(Dispatchers.Default) {
        runCatching { renderLayout(PaperLayout.compute(snap.paperKey, snap.writer(DrawingFormat.DXF)))?.bitmaps }
            .onFailure { android.util.Log.w("PhotoImport", "could not draw the paper", it) }
            .getOrNull().orEmpty()
    }
}

/** 撮った写真の置き場所。毎回同じなので、撮影中にアプリが閉じられても戻ってから渡せる。 */
private fun MainActivity.cameraPhotoFile(): File = File(filesDir, "photo_import_capture.jpg")

internal fun MainActivity.cameraPhotoUri(): Uri =
    shareableUri(cameraPhotoFile())

private val photoShareInFlight = AtomicBoolean(false)
private val shareFileLock = Any()
private val shareFileSeq = AtomicLong(0)
private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

/** 写真に指示文を書き込み、AI アプリを選ぶ画面を出す。[register] が true ならアプリ内にも登録する。 */
internal fun MainActivity.sharePhotoWithPrompt(photoUri: Uri, register: Boolean = true) {
    if (!photoShareInFlight.compareAndSet(false, true)) return
    val isCameraCapture = photoUri == cameraPhotoUri()
    photoImport?.second?.isPreparingPhoto = true
    thread(name = "photo-import") {
        var savedOk = false
        val prepared = runCatching {
            val photo = decodePhoto(photoUri)
            try {
                if (register) {
                    savedOk = runCatching { PhotoImportLibrary.registerBitmap(this, photo) }
                        .onFailure { android.util.Log.w("PhotoImport", "could not save the photo", it) }
                        .isSuccess
                    if (savedOk && isCameraCapture) cameraPhotoFile().delete()
                }
                shareableUri(renderPhotoWithPrompt(photo))
            } finally {
                photo.recycle()
            }
        }
            .onFailure { android.util.Log.w("PhotoImport", "could not prepare the photo", it) }
            .getOrNull()
        mainHandler.post {
            try {
                photoImport?.second?.isPreparingPhoto = false
                // 用意している間に画面を閉じたら、やめたということ
                if (isFinishing || isDestroyed || photoImport?.first?.isShowing == false) return@post
                if (savedOk) photoImport?.second?.let { refreshSavedPhotos(it) }
                if (prepared == null) {
                    Toast.makeText(this, R.string.photo_import_photo_unreadable, Toast.LENGTH_LONG).show()
                } else {
                    waitForAnswer()
                    startActivity(photoShareIntent(prepared))
                }
            } finally {
                photoShareInFlight.set(false)
            }
        }
    }
}

/** 登録済み写真（向き補正・縮小済み）を再撮影・再Exif解析なしでそのまま AI へ渡す。 */
internal fun MainActivity.shareSavedPhotoWithPrompt(savedFile: File) {
    if (!photoShareInFlight.compareAndSet(false, true)) return
    photoImport?.second?.isPreparingPhoto = true
    thread(name = "photo-import") {
        val prepared = runCatching {
            val photo = PhotoImportLibrary.decodeFullBitmap(savedFile)
            try {
                shareableUri(renderPhotoWithPrompt(photo))
            } finally {
                photo.recycle()
            }
        }
            .onFailure { android.util.Log.w("PhotoImport", "could not prepare the saved photo", it) }
            .getOrNull()
        mainHandler.post {
            try {
                photoImport?.second?.isPreparingPhoto = false
                if (isFinishing || isDestroyed || photoImport?.first?.isShowing == false) return@post
                if (prepared == null) {
                    Toast.makeText(this, R.string.photo_import_photo_unreadable, Toast.LENGTH_LONG).show()
                } else {
                    waitForAnswer()
                    startActivity(photoShareIntent(prepared))
                }
            } finally {
                photoShareInFlight.set(false)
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
    return try {
        renderPhotoWithPrompt(photo)
    } finally {
        photo.recycle()
    }
}

private fun Context.renderPhotoWithPrompt(photo: Bitmap): File {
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
    // 名前を毎回変える。同じ名前だと AI アプリが前の写真の見本を出し、違う写真を送ったように見える
    val file = synchronized(shareFileLock) {
        val outFile = File(filesDir, "$SHARED_PHOTO-${System.currentTimeMillis()}-${shareFileSeq.incrementAndGet()}.jpg")
        outFile.outputStream().use { check(page.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        filesDir.listFiles { f -> f.name.startsWith(SHARED_PHOTO) && f.name != outFile.name }?.forEach { it.delete() }
        outFile
    }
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
    val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    if (transformed !== bitmap) bitmap.recycle()
    return transformed
}

private const val PHOTO_LONG_SIDE = 2400
internal const val SHARED_PHOTO = "photo_import_share"

internal fun MainActivity.replaceDrawingFromSketch(csvText: String, route: String = ""): Boolean {
    val doc = CsvCodec.parse(csvText)
    val newList = CsvCodec.build(doc, applyRecoverState = false)
    if (newList.size() == 0 && MixedShapes.of(doc, newList).isEmpty) return false

    backUpCurrentDrawing()

    val undoBackup = trianglelist.clone()
    val docBackup = figureDoc()
    val deductions = myDeductionList
    val savedProject = koujiname
    val savedRoute = findViewById<android.widget.EditText>(R.id.rosenname).text.toString()
        .ifBlank { rosenname }
    val savedContractor = gyousyaname
    val savedNumber = zumennum
    val routeBackup = findViewById<android.widget.EditText>(R.id.rosenname).text.toString()

    koujiname = savedProject
    rosenname = savedRoute
    gyousyaname = savedContractor
    zumennum = savedNumber

    // 図形の行だけを入れ替える。文字の大きさなどの指定は今の図面のまま
    currentDoc = docBackup.copy(figureRows = doc.figureRows, listAngle = doc.listAngle, dedRows = emptyList(), groupTitles = doc.groupTitles)
    setEditLists(newList, DeductionList())
    trilistUndo = undoBackup
    docUndo = docBackup
    dedlistUndo = deductions
    if (route.isNotEmpty()) {
        // 図に名前が書いてあった時は、その名前の図面にする
        rosenname = route
        findViewById<android.widget.EditText>(R.id.rosenname).setText(route)
        routeUndo = routeBackup
    }
    if (docBackup.figureRows.isNotEmpty()) {
        bindingMain.fabTable.fabUndo.backgroundTintList = getColorStateList(R.color.colorAccent)
    }
    isCSVsavedToPrivate = false
    flushAutosave()
    setTitles()
    return true
}
