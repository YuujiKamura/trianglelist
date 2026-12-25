package com.jpaver.trianglelist

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.app.Dialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.Editable
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TableRow
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.jpaver.trianglelist.preview.PaperOutput
import com.jpaver.trianglelist.preview.showPages
import com.jpaver.trianglelist.preview.shareFileExtensions
import androidx.core.content.FileProvider.getUriForFile
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.fragment.app.DialogFragment
import androidx.preference.PreferenceManager
import com.example.trilib.PointXY
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.jpaver.trianglelist.databinding.ActivityMainBinding
import com.jpaver.trianglelist.datamanager.CsvCodec
import com.jpaver.trianglelist.datamanager.HeaderValues
import com.jpaver.trianglelist.datamanager.MixedEdit
import com.jpaver.trianglelist.datamanager.MixedShapes
import com.jpaver.trianglelist.datamanager.XlsxWriter
import com.jpaver.trianglelist.editmodel.ConnParam
import com.jpaver.trianglelist.editmodel.CycleShape
import com.jpaver.trianglelist.editmodel.Deduction
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.EditList
import com.jpaver.trianglelist.editmodel.Rectangle
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.editmodel.ZumenInfo
import com.jpaver.trianglelist.editmodel.flagOn
import com.jpaver.trianglelist.editmodel.flagOutside
import com.jpaver.trianglelist.editmodel.placeInModel
import com.jpaver.trianglelist.editmodel.under
import com.jpaver.trianglelist.viewmodel.CustomTextWatcher
import com.jpaver.trianglelist.viewmodel.DeductionNameTextWatcher
import com.jpaver.trianglelist.viewmodel.EditTextViewLine
import com.jpaver.trianglelist.viewmodel.EditorTable
import com.jpaver.trianglelist.viewmodel.InputParameter
import com.jpaver.trianglelist.viewmodel.LocalFileViewer
import androidx.activity.viewModels
import com.jpaver.trianglelist.viewmodel.DrawingSessionViewModel
import com.jpaver.trianglelist.viewmodel.MainViewModel
import com.jpaver.trianglelist.viewmodel.TitleParamStr
import com.jpaver.trianglelist.viewmodel.TitleParams
import com.jpaver.trianglelist.viewmodel.formattedString
import com.jpaver.trianglelist.viewmodel.rules_triangle
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

@Suppress("DEPRECATED_IDENTITY_EQUALS")
class MainActivity : AppCompatActivity() {

    //region viewbinding init
    private lateinit var prefSetting: SharedPreferences

    /** 寸法の自動配置 ON/OFF を覚える設定キー。既定 true。 */
    private val PREF_AUTO_ARRANGE = "auto_arrange_labels"
    private val PREF_EXPERIMENTAL = "experimental_features"
    private val PREF_DXF_TEXT_SIZE_MM = "dxf_dimension_text_size_mm"
    private val PREF_DXF_SCALE_MIN_DEN = "dxf_scale_min_den"
    private val PREF_AREA_TABLE_PAGES = "area_table_pages"
    private val PREF_DXF_SCALE_MAX_DEN = "dxf_scale_max_den"
    private val PREF_DXF_LAYOUT_SEEN = "dxf_multi_sheet_seen"

    internal lateinit var bindingMain: ActivityMainBinding


    private lateinit var myview: MyView

    lateinit var fab_replace: FloatingActionButton
    lateinit var fab_flag: FloatingActionButton
    lateinit var fab_dimsidew: FloatingActionButton
    lateinit var fab_dimsideh: FloatingActionButton
    lateinit var fab_nijyuualign: FloatingActionButton
    lateinit var fab_minus: FloatingActionButton
    lateinit var fab_undo: FloatingActionButton
    lateinit var fab_fillcolor: FloatingActionButton
    lateinit var fab_texplus: FloatingActionButton
    lateinit var fab_texminus: FloatingActionButton
    lateinit var fab_setB: FloatingActionButton
    lateinit var fab_setC: FloatingActionButton
    lateinit var fab_rot_l: FloatingActionButton
    lateinit var fab_rot_r: FloatingActionButton
    lateinit var fab_deduction: FloatingActionButton
    lateinit var fab_resetView: FloatingActionButton
    lateinit var fab_up: FloatingActionButton
    lateinit var fab_down: FloatingActionButton
    lateinit var fab_debug: FloatingActionButton
    lateinit var fab_testbasic: FloatingActionButton
    lateinit var fab_output: FloatingActionButton
    lateinit var fab_numreverse: FloatingActionButton

    lateinit var ela1 : EditText
    lateinit var editorline1_lengthB : EditText
    lateinit var elc1 : EditText
    lateinit var ela2 : EditText
    lateinit var editorline2_lengthB : EditText
    lateinit var editorline2_lengthC : EditText
    lateinit var elsa1 : String
    lateinit var elsb1 : String
    lateinit var elsc1 : String
    lateinit var elsa2 : String
    lateinit var elsb2 : String
    lateinit var elsc2 : String
//endregion


//region Parameters
    val PRIVATE_FILENAME_DXF = "privateTrilist.dxf"

    var isViewAttached = false
    private var isWindowReady = false
    private var pendingIncomingIntent: Intent? = null

    var isCSVsavedToPrivate = false

    private lateinit var editorline1: EditTextViewLine
    private lateinit var editorLine2: EditTextViewLine
    private lateinit var myELThird: EditTextViewLine

    private val sNumberList = listOf(
            "No.0", "No.1", "No.2", "No.3", "No.4", "No.5", "No.6", "No.7", "No.8", "No.9",
            "No.10", "No.11", "No.12", "No.13", "No.14", "No.15", "No.16", "No.17", "No.18", "No.19",
            "No.20", "No.21", "No.22", "No.23", "No.24", "No.25", "No.26", "No.27", "No.28", "No.29"
    )
    private val dedNameListC = listOf(
            "仕切弁",
            "ソフト弁",
            "ドレーン",
            "汚水",
            "下水",
            "雨水枡",
            "電柱",
            "基準点",
            "空気弁",
            "消火栓",
            "NTT",
            "電気"
    )

    // val dedmap = MapOf(dedNameList to )

    private var myEditor: EditorTable = EditorTable()
    private var parameter: InputParameter = InputParameter("", "", 0, 0f, 0f, 0f, 0, 0,
        PointXY(0f, 0f)
    )
    private var lastParams: InputParameter = parameter

    // タイトルパラメータ、stringリソースから構成する

    private lateinit var rStr : ZumenInfo
    private lateinit var titleTri: TitleParams//
    private lateinit var titleDed: TitleParams
    private lateinit var titleTriStr : TitleParamStr
    private lateinit var titleDedStr : TitleParamStr

    // モデルの所有者は ViewModel (DrawingSessionViewModel)。Activity / View の
    // ライフサイクルでは死なず、プロセスと一緒に死ぬ = 「CSV から復元すべき唯一の瞬間」と一致する。
    // 既存の呼び出し (数百箇所) をそのまま生かすため、この 2 つは委譲プロパティにしてある。
    private val session: DrawingSessionViewModel by viewModels()
    internal var trianglelist: TriangleList
        get() = session.trilist
        set(value) { session.trilist = value }
    internal var myDeductionList: DeductionList
        get() = session.dedlist
        set(value) { session.dedlist = value }

    private var previewUndo: Pair<TriangleList, TriangleList>? = null
    /** 控除ごと置き換えた操作 (写真の取り込み) を取り消す時に戻す控除。それ以外の操作では null。 */
    internal var dedlistUndo: DeductionList?
        get() = session.dedlistUndo
        set(value) { session.dedlistUndo = value }
    /** 台形の行ごと置き換えた操作を取り消す時に戻す内容。それ以外の操作では null。 */
    internal var docUndo: CsvCodec.CsvDoc?
        get() = session.docUndo
        set(value) { session.docUndo = value }
    /** 路線名ごと置き換えた操作 (名前のある図の取り込み) を取り消す時に戻す路線名。 */
    internal var routeUndo: String? = null
    internal var trilistUndo: TriangleList
        get() = session.trilistUndo
        set(value) {
            previewUndo = null
            routeUndo = null
            dedlistUndo = null
            // 台形のある図面では、一覧と行を同じ時点に戻す
            docUndo = if (currentDoc.hasRectangles) currentDoc else null
            session.trilistUndo = value
        }


    var deductionMode: Boolean = false
    private val onetohandred = 11.9f
    private val experience = 4f
    private val viewscale = onetohandred*experience

    internal var koujiname = ""
    internal var rosenname = ""
    internal var gyousyaname = ""
    internal var zumennum = "1/1"
    internal lateinit var takePhotoForAiLauncher: androidx.activity.result.ActivityResultLauncher<Uri>
    /** ほかのアプリに渡せる置き場所。FileProvider は Windows のテストではパスを引けないので差し替えられるようにする。 */
    internal var shareableUri: (java.io.File) -> android.net.Uri =
        { getUriForFile(this, "$packageName.fileprovider", it) }

    /** 開いている「写真から作る」。AI アプリから戻った時に次の手順を出すために持つ。 */
    internal var photoImport: Pair<android.app.AlertDialog, com.jpaver.trianglelist.preview.PhotoImportState>? = null
    internal lateinit var pickImageForAiLauncher: androidx.activity.result.ActivityResultLauncher<String>

    // B07/B09: CsvDoc が唯一のファイル状態 SoT。parseCSV 時に更新、writeCSV 時に bake して更新。
    internal var currentDoc: CsvCodec.CsvDoc
        get() = session.doc
        set(value) { session.doc = value }

    /** 今の一覧を焼いた内容。台形の行は開いているファイルから引き継ぐ。 */
    internal fun figureDoc(): CsvCodec.CsvDoc = CsvCodec.bake(trianglelist, currentDoc)

    /** 台形と、台形から先の三角形。無ければ空。 */
    internal fun mixedShapes(): MixedShapes =
        if (!currentDoc.hasRectangles) MixedShapes.EMPTY else MixedShapes.of(figureDoc(), trianglelist)

    // 表と図で選んでいる、一覧の外の図形の番号。0 なら三角形の一覧の側を選んでいる。
    private var mixedNumber = 0

    /** 選んでいる台形 (またはその先の三角形)。一覧が空の図面では、選ぶ前は最後の図形。 */
    internal fun selectedMixed(mixed: MixedShapes = mixedShapes()): CycleShape? = when {
        deductionMode || mixed.isEmpty -> null
        else -> mixed.numbered(mixedNumber)
            ?: if (trianglelist.size() == 0) mixed.numbered(mixed.size) else null
    }

    /**
     * 試作機能 (台形の入力・編集と、写真から作る) を使うか。最初はオン。メニューからオフにできる。
     * オフでも、台形の入った図面を開く・見る・計算する・出力することはできる。
     */
    internal var experimental: Boolean
        get() = PreferenceManager.getDefaultSharedPreferences(this).getBoolean(PREF_EXPERIMENTAL, true)
        private set(value) {
            PreferenceManager.getDefaultSharedPreferences(this).edit { putBoolean(PREF_EXPERIMENTAL, value) }
            entryKind = null
            showExperimentalEntrances()
            showEntryHeader(selectedMixed())
            invalidateOptionsMenu()
        }

    private fun showExperimentalEntrances() {
        bindingMain.fabTable.fabCamera.visibility = if (experimental) View.VISIBLE else View.GONE
    }

    private fun toggleExperimental() {
        if (experimental) {
            experimental = false
            return showToast(getString(R.string.experimental_off))
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.action_experimental)
            .setMessage(R.string.experimental_message)
            .setPositiveButton(R.string.experimental_use) { _, _ -> experimental = true }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** 見出しを押して選んだ、次に足す図形の種類 (true = 台形)。null なら選んでいる図形と同じ。 */
    private var entryKind: Boolean? = null
    private fun entryIsTrapezoid(selected: CycleShape? = selectedMixed()) = entryKind ?: (selected is Rectangle)

    /** 見出しの「辺B ⇄ 延長」。次に足す図形を三角形と台形で切り替える。 */
    private fun flipEntryKind() {
        if (deductionMode || !experimental) return
        val shape = selectedMixed()
        entryKind = !entryIsTrapezoid(shape)
        showEntryHeader(shape)
        showToast(getString(if (entryIsTrapezoid(shape)) R.string.entry_trapezoid else R.string.entry_triangle))
    }

    private fun showEntryHeader(selected: CycleShape?) {
        val trapezoid = !deductionMode && entryIsTrapezoid(selected)
        fun head(id: Int, text: String) { findViewById<TextView>(id).text = text }
        head(R.id.TV_NUM, getString(if (trapezoid) R.string.editor_trapezoid else R.string.editor_number))
        // 見出しの「幅」を押すと、選んでいる台形の幅と延長が入れ替わる
        head(R.id.TV_A, getString(if (trapezoid) R.string.editor_width_start else R.string.editor_lA) +
            if (experimental && trapezoid && selected is Rectangle && selected.node.a != null) " ↻" else "")
        head(R.id.TV_B, getString(if (trapezoid) R.string.editor_extension else R.string.editor_lB) + if (deductionMode || !experimental) "" else " ⇄")
        head(R.id.TV_C, getString(if (trapezoid) R.string.editor_width_end else R.string.editor_lC))
    }

    /** 入力の行を、[shape] の辺 [side] に続ける形にする。打つのは残りの 2 つだけ。 */
    private fun startEntryOn(shape: CycleShape, side: Int, mixed: MixedShapes) {
        val edge = MixedEdit.edgeLength(shape, side) ?: return
        myEditor.lineRewrite(InputParameter(
            number = trianglelist.size() + mixed.size + 1, a = edge,
            pn = shape.mynumber, pl = if (side == 3) MixedEdit.CODE_D else side,
        ), editorline1)
    }

    /** 選んでいる台形の幅と延長を入れ替える (路線が変わる所)。形も場所も変わらない。 */
    private fun turnSelected() {
        val shape = selectedMixed()
        if (deductionMode || !experimental || shape !is Rectangle || !entryIsTrapezoid(shape)) return
        val done = MixedEdit.turn(figureDoc(), trianglelist, shape.mynumber)
        commitMixed(done, trianglelist, shape.mynumber)
        if (done.doc == null) return
        showToast(getString(R.string.entry_turned))
        requestAutosave()
    }

    private fun entryOnSelected(side: Int) {
        val mixed = mixedShapes()
        val shape = selectedMixed(mixed) ?: return
        startEntryOn(shape, side, mixed)
        editorline1_lengthB.requestFocus()
    }

    /** 新規作成のままの三角形 1 つだけの図面。台形から描き始める時は、これを台形に置き換える。 */
    private fun isUntouchedDrawing() = trianglelist.size() == 1 && mixedShapes().isEmpty &&
        trianglelist.getBy(1).let { it.name.isEmpty() && listOf(it.lengthA_, it.lengthB_, it.lengthC_).all { l -> l == 5f } }

    /** 台形を足す・台形とその先の図形を直す。受け持たない入力 (三角形の一覧の側) なら false。 */
    private fun replaceMixed(): Boolean {
        if (deductionMode) return false
        val shape = selectedMixed()
        val trapezoid = entryIsTrapezoid(shape)
        val typed = getStrAddLineFromActivity(this)
        val adding = typed.b.isNotEmpty()
        if (shape == null && !(adding && trapezoid)) return false
        if (!experimental) {
            showToast(getString(R.string.experimental_needed))
            return true
        }
        if (adding && typed.c.isEmpty()) {
            showToast(getString(R.string.entry_needs_last))
            return true
        }
        val input = InputParameter()
        myEditor.readLineTo(input, if (adding) editorline1 else editorLine2)
        val line = MixedEdit.Line(input.a, input.b, input.c, input.name, input.pn, input.pl)
        val doc = figureDoc()
        val number = shape?.mynumber ?: 0
        if (!adding) return commitMixed(MixedEdit.replace(doc, trianglelist, number, line), trianglelist, number)
        if (line.code == 0) {
            if (!trapezoid || !isUntouchedDrawing()) return commitMixed(MixedEdit.Outcome(MixedEdit.Error.SIDE), trianglelist, number)
            val empty = TriangleList()
            val blank = doc.copy(figureRows = emptyList())
            return commitMixed(MixedEdit.add(blank, empty, true, line), empty, 1)
        }
        commitMixed(MixedEdit.add(doc, trianglelist, trapezoid, line), trianglelist, trianglelist.size() + mixedShapes().size + 1)
        if ((selectedMixed() as? Rectangle)?.let { it.mynumber != number && it.ownSide != 0 } == true) showToast(getString(R.string.entry_guessed_turn))
        return true
    }

    private fun commitMixed(outcome: MixedEdit.Outcome, list: TriangleList, select: Int): Boolean {
        val doc = outcome.doc
        if (doc == null) {
            showToast(getString(when (outcome.error) {
                MixedEdit.Error.SIZE -> R.string.entry_bad_size
                MixedEdit.Error.TRIANGLE -> R.string.entry_bad_triangle
                MixedEdit.Error.PARENT -> R.string.entry_bad_parent
                MixedEdit.Error.TURN -> R.string.entry_cannot_turn
                MixedEdit.Error.HAS_CHILDREN -> R.string.entry_has_children
                else -> R.string.entry_bad_side
            }))
            return true
        }
        val before = currentDoc
        trilistUndo = trianglelist.clone()
        docUndo = before
        setFabColor(fab_undo, R.color.colorLime)
        trianglelist = list
        currentDoc = doc
        myview.setTriangleList(trianglelist, viewscale, preservePaperPlacement = myview.isPaperPlacementVisible)
        refreshPaperPlacementIfVisible()
        selectMixed(select)
        editorline1_lengthB.requestFocus()
        return true
    }

    private fun showMixedInTable() {
        val mixed = mixedShapes()
        val shape = selectedMixed(mixed)
        myview.mixedSelected = shape?.mynumber ?: 0
        showEntryHeader(shape)
        if (shape == null) return
        val number = shape.mynumber
        startEntryOn(shape, MixedEdit.nextSide(shape, mixed), mixed)
        myEditor.lineRewrite(myEditor.mixedRow(shape), editorLine2)
        val before = mixed.numbered(number - 1)
        myEditor.lineRewrite(when {
            before != null -> myEditor.mixedRow(before)
            number > 1 -> trianglelist.getBy(number - 1).getParams()
            else -> InputParameter()
        }, myELThird)
    }

    private fun selectMixed(number: Int) {
        mixedNumber = number
        entryKind = null
        editorResetBy(trianglelist)
        myview.resetViewToMixed(number)
        colorMovementFabs()
        setTitles()
    }

    /** 上下ボタン。三角形の一覧と台形を続きの番号として動く。 */
    private fun moveSelection(step: Int) {
        val mixed = mixedShapes()
        if (deductionMode || mixed.isEmpty) {
            myEditor.scroll(step, getList(deductionMode), editorLine2, myELThird)
            if (!deductionMode) moveTrilist()
            return
        }
        val from = selectedMixed(mixed)?.mynumber ?: trianglelist.retrieveCurrent()
        val to = (from + step).coerceIn(1, trianglelist.size() + mixed.size)
        if (to > trianglelist.size()) return selectMixed(to)
        if (mixedNumber != 0) entryKind = null
        mixedNumber = 0
        trianglelist.changeSelectedNumber(to)
        editorResetBy(trianglelist)
        moveTrilist()
    }

    /** 三角形に外れたタップ。台形 (紙面では番号) に当たれば選ぶ。 */
    private fun tapMixed() {
        val mixed = myview.mixedShapes
        if (mixed.isEmpty) return
        val point = getPressedInModel()
        val shape = if (myview.isPaperPlacementVisible) {
            myview.paperNumberAt(point)?.let { mixed.all.getOrNull(it - trianglelist.size() - 1) }
        } else {
            mixed.at(point.scale(PointXY(0f, 0f), 1.0 / viewscale, 1.0 / viewscale))
        } ?: return
        selectMixed(shape.mynumber)
        // 辺の近くを押したら、その辺に続ける
        if (myview.isPaperPlacementVisible) return
        val p = point.scale(PointXY(0f, 0f), 1.0 / viewscale, 1.0 / viewscale)
        val radius = 10.0 * resources.displayMetrics.density / myview.zoomSize / viewscale
        // 横腹でつながる台形は起点側の辺も空いている。そこに続ける時は進む向きを逆にする
        val first = if (experimental && shape is Rectangle && shape.ownSide != 0) 0 else 1
        val side = (first until shape.sideCount).minByOrNull { distanceToEdge(p, shape.getLine(it)) } ?: return
        if (distanceToEdge(p, shape.getLine(side)) > radius) return
        if (side == 0) {
            val reversed = MixedEdit.reverse(figureDoc(), trianglelist, shape.mynumber)
            if (reversed.doc == null) return showToast(getString(R.string.entry_bad_side))
            commitMixed(reversed, trianglelist, shape.mynumber)
            entryOnSelected(2)
        } else entryOnSelected(side)
    }

    private fun distanceToEdge(p: PointXY, edge: com.jpaver.trianglelist.editmodel.Line): Double {
        val along = edge.left.vectorTo(edge.right)
        val length2 = along.innerProduct(along)
        if (length2 == 0.0) return p.lengthTo(edge.left).toDouble()
        val t = (edge.left.vectorTo(p).innerProduct(along) / length2).coerceIn(0.0, 1.0)
        return edge.left.plus(along.scale(t)).lengthTo(p).toDouble()
    }

    internal val CsvCodec.CsvDoc.hasRectangles get() = figureRows.any { it.chunks.firstOrNull() == "Rectangle" }
    private var drawingStartNumber: Int
        get() = session.drawingStartNumber
        set(value) { session.drawingStartNumber = value }
    private var isNumberReverse: Boolean
        get() = session.isNumberReverse
        set(value) { session.isNumberReverse = value }

    private var colorindex = 4
    private val resColors = arrayOf(
            R.color.colorPink,   //0
            R.color.colorOrange, //1
            R.color.colorYellow, //2
            R.color.colorLime,   //3
            R.color.colorSky     //4
    )

    private var TAG = "MainActivity"

    private var fileType: String = "notyet"
    private var pendingDxfTextSizeMm: Float? = null
    private var filename = "notyet"
    private lateinit var shareFilesLauncher: ActivityResultLauncher<Intent>
    private lateinit var loadContent: ActivityResultLauncher<Intent>

    var shareFiles: MutableList<String> = mutableListOf(strDateRosenname(".csv"), strDateRosenname(".xlsx"), strDateRosenname(".dxf"))
    val shareUris: MutableList<Uri> = mutableListOf()

    //endregion

    //region File ActivityResultLauncher

    private fun handleShareFilesResult(result: ActivityResult, fileNamesToDelete: List<String>, fileUris: List<Uri>) {
        if (result.resultCode == Activity.RESULT_OK) {
            // 正常に終了した後、指定された内部ファイルを削除
            deletePrivateFiles(fileNamesToDelete)
            // 共有操作が成功した後、ファイルに対する永続的なアクセス権を取得
            fileUris.forEach { uri ->
                try {
                    // 永続的なアクセス権を付与
                    val takeFlags: Int = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    contentResolver.takePersistableUriPermission(uri, takeFlags)
                } catch (e: SecurityException) {
                    // アクセス権の付与に失敗した場合の処理
                    e.printStackTrace()
                }
            }
        }
    }

    private fun handleLoadContentResult(result: ActivityResult) {
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            result.data?.data?.let { uri ->
                // Check the file extension
                val fileName = getFileName(uri)
                if (!fileName.endsWith(".csv", ignoreCase = true)) {
                    Toast.makeText(this, "Selected file is not a CSV file.", Toast.LENGTH_LONG).show()
                    return  // Stop further processing
                }

                try {
                    loadFileWithEncoding(uri) { reader ->
                        // Use reader to perform file reading/parsing
                        parseCSV(reader)
                    }
                } catch (e: IOException) {
                    e.printStackTrace()
                }
                setTitles()
            }
        }
    }

    private fun getFileName(uri: Uri): String {
        return if (uri.scheme == "content") {
            getFileNameFromContentUri(uri)
        } else {
            getFileNameFromFilePath(uri)
        }
    }

    private fun getFileNameFromContentUri(uri: Uri): String {
        val cursor = contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                return it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
            }
        }
        return ""
    }

    private fun getFileNameFromFilePath(uri: Uri): String {
        return uri.path?.substringAfterLast('/') ?: ""
    }

    private fun loadFileWithEncoding(uri: Uri, encoding: String = "windows-31j", onFileLoaded: (BufferedReader) -> Unit) {
        try {
            contentResolver.openInputStream(uri)?.use { inputStream ->
                val reader = BufferedReader(InputStreamReader(inputStream, encoding))
                onFileLoaded(reader)  // Execute the passed function with the loaded file
            }
        } catch (e: IOException) {
            e.printStackTrace()
            // Error handling
        }
    }

    // endregion


    //region ActivityLifeCycle

    override fun onCreate(savedInstanceState: Bundle?) {
        Log.d("MainActivityLifeCycle", "onCreate")

        // クラッシュ診断情報収集の初期化 (2026-10-01)
        CrashDiagnostics.install(applicationContext)
        CrashDiagnostics.setStateProvider {
            val tri = trianglelist.dumpState()
            val ded = if (myDeductionList.size() > 0) "Deduction(size=${myDeductionList.size()})" else "Deduction(empty)"
            val autoArrange = com.jpaver.trianglelist.label.LabelArrangePolicy.enabled
            "Mode: deductionMode=$deductionMode, autoArrange=$autoArrange\n$tri\n$ded"
        }
        CrashDiagnostics.log("onCreate")
        loadSolverProfile()
        if (BuildConfig.DEBUG) registerSolverTuneReceiver()

        super.onCreate(savedInstanceState)
        savedInstanceState?.let {
            pendingReplacement = it.getString("pendingReplacement")
            questionToRepeat = it.getString("replaceQuestion")
            // 画面だけが作り直された時は図面を読み直さないので、表題もここで戻す
            it.getStringArray("header")?.let { (project, route, contractor, number) ->
                koujiname = project; rosenname = route; gyousyaname = contractor; zumennum = number
            }
            if (it.containsKey("pendingDrawingFormat")) {
                fileType = checkNotNull(it.getString("pendingDrawingFormat"))
                filename = checkNotNull(it.getString("exportFilename"))
                pendingDxfTextSizeMm = it.getFloat("exportDxfTextSizeMm", 0f).takeIf { mm -> mm > 0f }
                drawingStartNumber = it.getInt("exportDxfStartNumber", 1)
                isNumberReverse = it.getBoolean("exportDxfReverse")
            }
        }
        setTheme(R.style.AppTheme_NoActionBar) //Note that this should be called before any views are instantiated in the Context (for example before calling Activity.setContentView(View) or LayoutInflater.inflate(int, ViewGroup)).

        bindingMain = ActivityMainBinding.inflate(layoutInflater)
        initFabs()

        val view = bindingMain.root

        setSupportActionBar(bindingMain.toolbar)
        bindingMain.toolbar.setOnClickListener { showWhatsNewDialog() }
        setContentView(view)

        // Android 15 edge-to-edge: ステータスバーアイコンを暗色に設定
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            )
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
                android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }

        // 新規起動時の共有インテントからのCSV受信は、View・タイトル・スピナー初期化後の onAttachedToWindow で処理する。
        // 画面再生成 (savedInstanceState != null) や履歴からの再起動では同じ intent が再配達されるため無視する。
        if (savedInstanceState == null &&
            (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0 &&
            extractIncomingCsvUri(intent) != null
        ) {
            pendingIncomingIntent = intent
        }
        Log.d("MainActivityLifeCycle", "setContentView")

        myview = findViewById(R.id.my_view)//bMyView.myView
        myview.mixedSource = ::mixedShapes
        Log.d("myView", "Instance check in MainActivity: " + myview )


        shareFilesLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            // ラムダ式内で handleShareFilesResult を呼び出し、追加のパラメータを渡す
            handleShareFilesResult(result, shareFiles, shareUris )
        }

        loadContent =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult(), ::handleLoadContentResult)

        takePhotoForAiLauncher =
            registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
                if (ok) sharePhotoWithPrompt(cameraPhotoUri())
            }

        pickImageForAiLauncher =
            registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                if (uri != null) sharePhotoWithPrompt(uri)
            }

        prefSetting = PreferenceManager.getDefaultSharedPreferences(this)
        // 寸法の自動配置 ON/OFF（既定ON、OFF時も従来の鋭角寄せは維持）。
        com.jpaver.trianglelist.label.LabelArrangePolicy.enabled =
            prefSetting.getBoolean(PREF_AUTO_ARRANGE, true)

        fabController()

    }
    override fun onAttachedToWindow() {

        super.onAttachedToWindow()

        Log.d("MainActivityLifeCyce", "onAttachedToWindow")

        loadTitleParameters()

        initSpinner(connectionChoices()) // 選択肢を入れ直すと選択が消えるので、図面を読む前に
        resumeCSV()
        setTitles()

        pendingSaveAfterRestore?.let { (uri, format) ->
            pendingSaveAfterRestore = null
            saveToUri(uri, format)
        }

        checkPermission()

        loadEditTable()
        colorMovementFabs()
        setEditNameAdapter(sNumberList)
        setEditorTableTextWatcher()

        isWindowReady = true
        isViewAttached = true
        Log.d("MainActivity", "OnAttachedToWindow Process Done.")

        checkInitialAffordance()

        // ほかのアプリから渡された CSV は、前の図面を戻してから、置き換えてよいか尋ねる
        val question = questionToRepeat
        questionToRepeat = null
        val incoming = pendingIncomingIntent
        pendingIncomingIntent = null
        if (!handleIncomingIntent(incoming)) question?.let(::replaceAfterAskingToSave)

        // 受け取った CSV の問いには案内を重ねない (次の通常起動で出す)
        if (question == null && extractIncomingCsvUri(intent) == null) showWhatsNewIfUpdated()
    }

    /** 初回状態では、操作通知を重ねず、辺のパルス表示で接続先を示す。 */
    private fun checkInitialAffordance() {
        val hasAddedFirst = prefSetting.getBoolean("has_added_first_triangle", false)
        if (trianglelist.size() == 1 && !hasAddedFirst) {
            myview.startEdgePulse()
        } else {
            myview.stopEdgePulse()
        }
    }

    /** かんたん操作ガイドダイアログ（外部ブラウザに飛ばずアプリ内で3ステップがわかる） */
    fun showQuickGuideDialog() {
        if (isFinishing || isDestroyed) return
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.quick_guide_title)
            .setMessage(R.string.quick_guide_message)
            .setPositiveButton(R.string.quick_guide_start, null)
            .setNeutralButton(R.string.action_usage) { _, _ ->
                launchViewIntent("https://trianglelist.home.blog".toUri())
            }
            .show()
    }

    fun loadTitleParameters(){
        rStr = ZumenInfo(
            getString(R.string.tenkai_title),
            getString(R.string.rosen1),
            getString(R.string.tenkai_koujimei),
            getString(
                R.string.tenkai_zumenmei
            ),
            getString(R.string.tenkai_rosenmei),
            getString(R.string.tenkai_syukusyaku),
            getString(R.string.tenkai_zuban),
            getString(
                R.string.tenkai_sakuseibi
            ),
            getString(R.string.tenkai_nengappi),
            getString(R.string.tenkai_sekousya),
            getString(R.string.menseki),
            getString(
                R.string.menseki_title
            ),
            getString(R.string.menseki_koujimei),
            getString(R.string.menseki_syoukei),
            getString(R.string.menseki_goukei),
            getString(
                R.string.credit
            )
        )
        titleTri = TitleParams(
            R.string.menseki,
            R.string.editor_number,
            R.string.editor_sokuten,
            R.string.editor_lA,
            R.string.editor_lB,
            R.string.editor_lC,
            R.string.editor_parent,
            R.string.editor_setuzoku
        )
        titleDed = TitleParams(
            R.string.menseki,
            R.string.editor_number,
            R.string.editor_name,
            R.string.editor_lA,
            R.string.editor_lB,
            R.string.editor_lC,
            R.string.editor_syozoku,
            R.string.editor_form
        )
        titleTriStr = TitleParamStr(
            getString(titleTri.type), getString(titleTri.n), getString(
                titleTri.name
            ), getString(titleTri.a), getString(titleTri.b), getString(titleTri.c), getString(
                titleTri.pn
            ), getString(titleTri.pl)
        )
        titleDedStr = TitleParamStr(
            getString(titleDed.type), getString(titleDed.n), getString(
                titleDed.name
            ), getString(titleDed.a), getString(titleDed.b), getString(titleDed.c), getString(
                titleDed.pn
            ), getString(titleDed.pl)
        )

        myview.resetView(myview.toLastTapTriangle())
    }

    fun setEditorTableTextWatcher(){
        ela1 = findViewById<EditText>(R.id.editLengthA1)
        editorline1_lengthB = findViewById<EditText>(R.id.editLengthB1)
        elc1 = findViewById<EditText>(R.id.editLengthC1)
        ela2 = findViewById<EditText>(R.id.editLengthA2)
        editorline2_lengthB = findViewById<EditText>(R.id.editLengthB2)
        editorline2_lengthC = findViewById<EditText>(R.id.editLengthC2)

        // EditTextの入力値の変化を追跡するリスナーを登録
        editorline1_lengthB.addTextChangedListener(object : CustomTextWatcher {
            override fun onTextChanged(p0: CharSequence?, p1: Int, p2: Int, p3: Int) {
                myview.watchedB1_ = p0.toString()
                myview.invalidate()
            }
            override fun afterTextChanged(p0: Editable?) {
                myview.watchedB1_ = p0.toString()
                myview.invalidate()
            }
        })

        elc1.addTextChangedListener(object : CustomTextWatcher {
            override fun onTextChanged(p0: CharSequence?, p1: Int, p2: Int, p3: Int) {
                myview.watchedC1_ = p0.toString()
                myview.invalidate()
            }
            override fun afterTextChanged(p0: Editable?) {
                myview.watchedC1_ = p0.toString()
                myview.invalidate()
            }
        })

        ela2.addTextChangedListener(object : CustomTextWatcher {
            override fun afterTextChanged(p0: Editable?) {
                myview.watchedA2_ = p0.toString()
                myview.invalidate()
            }
        })

        editorline2_lengthB.addTextChangedListener(object : CustomTextWatcher {
            override fun afterTextChanged(p0: Editable?) {
                myview.watchedB2_ = p0.toString()
                myview.invalidate()
            }
        })

        editorline2_lengthC.addTextChangedListener(object : CustomTextWatcher {
            override fun afterTextChanged(p0: Editable?) {
                myview.watchedC2_ = p0.toString()
                myview.invalidate()
            }
        })

        bindEnterToCommit(elc1, editorline2_lengthC)
        bindNextToCommit(ela1, editorline1_lengthB, ela2, editorline2_lengthB)
    }

    private fun bindNextToCommit(vararg fields: EditText) {
        for (field in fields) {
            field.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
        }
    }

    private fun bindEnterToCommit(vararg fields: EditText) {
        val imeActions = setOf(
            android.view.inputmethod.EditorInfo.IME_ACTION_DONE,
            android.view.inputmethod.EditorInfo.IME_ACTION_GO,
            android.view.inputmethod.EditorInfo.IME_ACTION_SEND,
        )
        for (field in fields) {
            field.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            field.setOnEditorActionListener { _, actionId, event ->
                val isEnterKey = event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER &&
                    event.action == android.view.KeyEvent.ACTION_UP
                if (actionId in imeActions || isEnterKey) {
                    fabReplace(); requestAutosave()
                    true
                } else false
            }
            field.setOnKeyListener { _, keyCode, event ->
                if (keyCode == android.view.KeyEvent.KEYCODE_ENTER &&
                    event.action == android.view.KeyEvent.ACTION_UP
                ) {
                    fabReplace(); requestAutosave()
                    true
                } else false
            }
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        isViewAttached = false
    }

    override fun onPause(){
        super.onPause()
    }

    override fun onStop(){
        // 「この後プロセスが殺されうる」ことが保証された唯一の点。保存はここに置く。
        // 操作ごとの配線 (setCommonFabListener の autosave) はラッパを通らない操作
        // (MyView のピンチ回転など) が漏れるので、最後の砦としてここで 1 回保存する。
        // デバウンス待ちが残っていても取りこぼさないよう flush する。
        flushAutosave()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        isViewAttached = true
        Log.d("MainActivityLifeCycle", "OnResume")

        // ここで CSV から復元してはいけない。onResume は共有チューザーやファイルピッカー
        // 等の別 Activity から戻るたびに走るので、生きているモデル (= 正) を
        // ディスクの内容で毎回上書きすることになり、未保存の操作 (ピンチ回転など) が
        // 巻き戻る。復元が要るのは「メモリにモデルが無いとき」= プロセス再生成のときだけで、
        // それは onAttachedToWindow の resumeCSV() が担当する。
        // (2025-04-22 7f204c15 がここに復元をコピーしたのが原因。2026-08-27 実機報告で発覚)

        loadEditTable()
        colorMovementFabs()
        setEditNameAdapter(sNumberList)
        setEditorTableTextWatcher()

        //my_view.setScreenSize() //スクリーンサイズの更新
    }


    override fun onTouchEvent(event: MotionEvent?): Boolean {
        return super.onTouchEvent(event)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        Log.d("MainActivityLifeCycle", "onCreateOptionsMenu")
        // 上部のOptionsMenuの表示　Inflate the menu; this adds items to the action bar if it is present.
        menuInflater.inflate(R.menu.menu_main, menu)
        menu.findItem(R.id.action_auto_arrange)?.isChecked =
            com.jpaver.trianglelist.label.LabelArrangePolicy.enabled
        menu.findItem(R.id.action_experimental)?.isChecked = experimental
        menu.findItem(R.id.action_photo_import)?.isVisible = experimental
        return true
    }

    fun isTablet(context: Context): Boolean {
        return context.resources.configuration.smallestScreenWidthDp >= 600
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Log.d("ConfigChange", "onConfigurationChangedが呼ばれました")
        Log.d("ConfigChange", "画面の向き: ${newConfig.orientation}")
        Log.d("ConfigChange", "最小画面幅 (dp): ${newConfig.smallestScreenWidthDp}")
        Log.d("ConfigChange", "現在の画面幅 (dp): ${newConfig.screenWidthDp}")
        Log.d("ConfigChange", "現在の画面高さ (dp): ${newConfig.screenHeightDp}")
        Log.d("ConfigChange", "画面レイアウト: ${newConfig.screenLayout}")

        if( isTablet(this) ) {
            Log.d("ConfigChange", "タブレットと判定されました")
            return
        }

        // 現在の画面の向きをチェック
        if (newConfig.orientation === Configuration.ORIENTATION_LANDSCAPE) {
            // 画面が横向きの場合、ツールバーを非表示にする
            bindingMain.editorTable.rosenname.setVisibility(View.GONE)
            //bindingMain.editorTable.LL2.setVisibility(View.GONE)
            bindingMain.toolbarLayout.setVisibility(View.GONE)
        } else if (newConfig.orientation === Configuration.ORIENTATION_PORTRAIT) {
            // 画面が縦向きの場合、ツールバーを表示する
            bindingMain.editorTable.rosenname.setVisibility(View.VISIBLE)
            //bindingMain.editorTable.LL2.setVisibility(View.VISIBLE)
            bindingMain.toolbarLayout.setVisibility(View.VISIBLE)
        }
    }
    //endregion ActivityLifeCycle

    //region File Intent
    fun launchViewIntent(file: Uri) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            data = file
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "対応するアプリが見つかりません。", Toast.LENGTH_SHORT).show()
        }
    }

    // 手動の「評価する」導線は Google 公式ガイダンス通り launchReviewFlow を直接叩かない
    // (quota で無言無視される可能性があるため)。Play ストアの商品ページへ直接飛ばす。
    private fun openPlayStoreListing() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, "market://details?id=$packageName".toUri()))
        } catch (e: ActivityNotFoundException) {
            launchViewIntent("https://play.google.com/store/apps/details?id=$packageName".toUri())
        }
    }

    private fun openContactMail() {
        val report = CrashDiagnostics.buildReport(this)
        val body = buildString {
            appendLine("【お問い合わせ・不具合報告】")
            appendLine()
            appendLine("※ 不具合の場合は、お気づきの点や発生した状況（直前に行った操作など）をお書き添えください。")
            appendLine()
            appendLine("----------------------------------------")
            appendLine("■ アプリ診断情報（調査用・削除しても送信可能です）")
            append(report)
            appendLine("----------------------------------------")
        }
        val intent = Intent(Intent.ACTION_SENDTO, "mailto:".toUri()).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf("yuujikamura@gmail.com"))
            putExtra(Intent.EXTRA_SUBJECT, "【問い合わせ】ヘロンの面積展開図：TriangleList")
            putExtra(Intent.EXTRA_TEXT, body)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("TriangleList Diagnostics", body))
            Toast.makeText(this, "メールアプリが見つかりません。診断情報をクリップボードにコピーしました。", Toast.LENGTH_LONG).show()
        }
    }

    // 自動レビュー打診 (カスタム Snackbar + 3 回別名図面出力 + 30 日隔での再打診) は設計討議中
    // (2026-08-15)。Google 純正 In-App Review API は結果が一切分からない不透明仕様のため
    // 不採用と決定済み、自前 UI に置き換える方針のみ確定・実装はまだ。TODO: 実装する。

    /** 保存の後に行う、今の図面の置き換え。保存先を選ぶ間に画面が作り直されても続けられるよう文字で持つ。 */
    internal var pendingReplacement: String? = null

    /** 答え待ちの問い。画面が作り直されたら、同じ問いを出し直す。 */
    private var replaceQuestion: Pair<String, androidx.appcompat.app.AlertDialog>? = null
    private var questionToRepeat: String? = null

    /** 表示中の新機能案内。自動表示とツールバータップで二重に開かないために持つ。 */
    internal var whatsNewDialog: Dialog? = null

    /** 保存している最中の置き換え。書き終わる前に画面が作り直されたら実行せず、問いからやり直す。 */
    internal var replacementBeingSaved: String? = null

    private fun csvFileBytes() = com.jpaver.trianglelist.datamanager.Cp932Text.forCsv(bakeCsvText()).toByteArray(charset("windows-31j"))

    /** 今の図面を別の図面に置き換える入り口。保存済みかどうかは推測せず、いつも尋ねる。 */
    internal fun replaceAfterAskingToSave(replacement: String) {
        replaceQuestion?.second?.dismiss() // 答える前に次のファイルが届いたら、新しい方だけを尋ねる
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.savecurrent)
            .setMessage(R.string.replace_unsaved_message)
            .setPositiveButton(R.string.replace_unsaved_save) { _, _ ->
                pendingReplacement = replacement
                rosenname = findViewById<EditText>(R.id.rosenname).text.toString()
                launchCreateDocumentIntent("CSV", "text/csv", ".csv")
            }
            .setNegativeButton(R.string.replace_unsaved_discard) { _, _ -> replaceDrawing(replacement) }
            .setNeutralButton(R.string.replace_unsaved_cancel, null)
            .show()
        replaceQuestion = replacement to dialog
        dialog.setOnDismissListener { if (replaceQuestion?.second === dialog) replaceQuestion = null }
    }

    internal fun replaceDrawing(replacement: String) {
        when (replacement) {
            REPLACE_WITH_NEW -> {
                editorResetBy(getList(deductionMode))
                backUpCurrentDrawing()
                createNew()
            }
            REPLACE_WITH_FILE -> openDocumentPicker()
            else -> if (replacement.startsWith(REPLACE_WITH_FIGURE)) {
                showPhotoFigure(replacement.removePrefix(REPLACE_WITH_FIGURE).toInt())
            } else {
                openReceivedCsv(replacement.removePrefix(REPLACE_WITH_RECEIVED).toUri())
            }
        }
    }

    internal fun setAutoArrangeEnabled(enabled: Boolean) {
        com.jpaver.trianglelist.label.LabelArrangePolicy.enabled = enabled
        prefSetting.edit { putBoolean(PREF_AUTO_ARRANGE, enabled) }
        invalidateOptionsMenu()
        myview.setTriangleList(trianglelist, viewscale, moveCenter = false, preservePaperPlacement = myview.isPaperPlacementVisible)
        refreshPaperPlacementIfVisible()
        myview.invalidate()
    }

    private fun loadSolverProfile() {
        val base = runCatching {
            assets.open("human_rhythm_profile.json").bufferedReader(Charsets.UTF_8).use {
                com.jpaver.trianglelist.label.SolverProfile.fromJson(it.readText())
            }
        }.getOrDefault(com.jpaver.trianglelist.label.SolverProfile())
        val overrideFile = if (BuildConfig.DEBUG) java.io.File(getExternalFilesDir(null), "solver_profile.json") else null
        com.jpaver.trianglelist.label.SolverProfilePolicy.active = if (overrideFile != null && overrideFile.isFile) {
            runCatching {
                com.jpaver.trianglelist.label.SolverProfile.fromJson(overrideFile.readText(Charsets.UTF_8), base)
            }.getOrDefault(base)
        } else {
            base
        }
    }

    private fun registerSolverTuneReceiver() {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
                val i = intent ?: return
                if (i.action == "com.jpaver.trianglelist.DUMP_STATE") {
                    val outFile = java.io.File(getExternalFilesDir(null), "live_state.json")
                    val relayoutBusy = (paperEditRefreshJob?.isActive == true) ||
                        (paperTextRefreshJob?.isActive == true) ||
                        layoutPreviewInProgress
                    val json = buildString {
                        append('{')
                        append("\"view\":\"").append(if (myview.isPaperPlacementVisible) "layout" else "normal").append("\",")
                        append("\"relayoutBusy\":").append(relayoutBusy).append(',')
                        append("\"count\":").append(trianglelist.size()).append(',')
                        append("\"area\":").append(trianglelist.getArea()).append(',')
                        append("\"selected\":").append(trianglelist.selectedNumber).append(',')
                        append("\"triangles\":[")
                        var firstTri = true
                        trianglelist.forEach { t ->
                            if (!firstTri) append(',')
                            firstTri = false
                            append('{')
                            append("\"num\":").append(t.mynumber).append(',')
                            append("\"name\":\"").append(t.name.replace("\"", "\\\"")).append("\",")
                            append("\"a\":").append(t.length.getOrNull(0) ?: 0f).append(',')
                            append("\"b\":").append(t.length.getOrNull(1) ?: 0f).append(',')
                            append("\"c\":").append(t.length.getOrNull(2) ?: 0f).append(',')
                            append("\"parent\":").append(t.parentnumber).append(',')
                            append("\"side\":").append(t.connectionSide).append(',')
                            append("\"type\":").append(t.connectionType_).append(',')
                            append("\"area\":").append(t.getArea()).append(',')
                            append("\"p0\":[").append(t.point[0].x).append(',').append(t.point[0].y).append("],")
                            append("\"p1\":[").append(t.pointAB.x).append(',').append(t.pointAB.y).append("],")
                            append("\"p2\":[").append(t.pointBC.x).append(',').append(t.pointBC.y).append(']')
                            append('}')
                        }
                        append("]}")
                    }
                    outFile.writeText(json, Charsets.UTF_8)
                    Log.i("SolverTune", "dumped count=${trianglelist.size()} area=${trianglelist.getArea()} to ${outFile.absolutePath}")
                    return
                }
                val overrideFile = java.io.File(getExternalFilesDir(null), "solver_profile.json")
                if (i.getBooleanExtra("reset", false)) {
                    overrideFile.delete()
                    loadSolverProfile()
                } else {
                    val json = i.getStringExtra("json")
                    if (!json.isNullOrBlank()) {
                        runCatching {
                            val next = com.jpaver.trianglelist.label.SolverProfile.fromJson(
                                json,
                                com.jpaver.trianglelist.label.SolverProfilePolicy.active,
                            )
                            com.jpaver.trianglelist.label.SolverProfilePolicy.active = next
                            overrideFile.writeText(next.toJson(), Charsets.UTF_8)
                        }.onFailure { e ->
                            Log.w("SolverTune", "Failed to parse json: ${e.message}")
                            return
                        }
                    } else {
                        loadSolverProfile()
                    }
                }
                val t0 = System.nanoTime()
                if (com.jpaver.trianglelist.label.LabelArrangePolicy.enabled) {
                    trianglelist.arrangeLabelsForDrawing(myview.drawingTextScale())
                }
                val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
                myview.setTriangleList(trianglelist, viewscale, moveCenter = false, preservePaperPlacement = myview.isPaperPlacementVisible)
                refreshPaperPlacementIfVisible()
                myview.invalidate()
                Log.i("SolverTune", "ms=%.1f profile=%s".format(elapsedMs, com.jpaver.trianglelist.label.SolverProfilePolicy.active.toJson()))
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            receiver,
            android.content.IntentFilter("com.jpaver.trianglelist.TUNE_SOLVER").apply {
                addAction("com.jpaver.trianglelist.DUMP_STATE")
            },
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
        )
        lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                runCatching { unregisterReceiver(receiver) }
            }
        })
    }

    internal fun launchIntentBasedOnFileType(fileType: String, mimeType: String, fileExtension: String) {
        when (fileType) {
            "CSV", "XLSX" -> {
                launchCreateDocumentIntent(fileType, mimeType, fileExtension)
            }
            "DXF", "SFC" -> saveThroughPaperGate(fileType)
            "PDF" -> saveThroughPaperGate("PDF")
            // 他のファイルタイプに関する処理を追加する場合は、ここに記述
        }
    }

    /** 紙面レイアウトの保持。比較プレビュー・保存・共有・閲覧が同じ結果を使い、図面が変わった時だけ作り直す。 */
    internal val paperLayouts = com.jpaver.trianglelist.datamanager.PaperLayoutStore()

    private fun heldPaperLayout(snap: DrawingSnapshot): com.jpaver.trianglelist.datamanager.PaperLayout =
        synchronized(paperLayouts) {
            paperLayouts.get(snap.paperKey, snap.titles) {
                com.jpaver.trianglelist.datamanager.PaperLayout.compute(snap.paperKey, snap.writer(DrawingFormat.DXF))
            }
        }

    private fun writeHeldDxf(layout: com.jpaver.trianglelist.datamanager.PaperLayout, out: OutputStream) {
        val buffer = out.bufferedWriter(charset("windows-31j"))
        buffer.write(com.jpaver.trianglelist.datamanager.Cp932Text.forDrawing(layout.dxf))
        buffer.flush()
    }

    // 自動配置の設定は書き換えない (裏のスレッドから共有の設定を変えると画面側と競合する。DXF は常に配置する)
    private fun buildLayoutPreview(snap: DrawingSnapshot): DxfPreviewRenderer.PreviewResult? =
        runCatching { heldPaperLayout(snap) }.getOrNull()?.let(::renderLayout)

    internal fun renderLayout(layout: com.jpaver.trianglelist.datamanager.PaperLayout): DxfPreviewRenderer.PreviewResult? {
        return try {
            val sheetMap = layout.sheets
            if (sheetMap.isEmpty()) return null
            val sheets = layout.plan?.sheets.orEmpty()
            val bandCount = sheets.sumOf { it.bands.size }
            val hasOverviewFirst = sheets.firstOrNull()?.bands?.isEmpty() == true && sheetMap.size > 1
            val defaultIdx = if (hasOverviewFirst) 1 else 0
            val den = layout.scaleDen?.toInt()
            val scaleStr = if (den != null && den > 0) "1:$den" else "自動"
            DxfPreviewRenderer.renderSheets(
                sheetDxfs = sheetMap.values.toList(),
                bandCount = bandCount,
                scaleLabel = scaleStr,
                defaultPageIndex = defaultIdx,
            )
        } catch (_: Exception) {
            null
        }
    }

    private var layoutPreviewInProgress = false

    // region 紙面出力の関門
    // 図面出力ダイアログ 1 枚で 開始番号・逆順・図面名・寸法文字・形式 を決め、閲覧・共有・保存を押した時に
    // その値で関門を通す。パスが無ければ最初に押した時に比較 (課金の案内) を出す。図面と値が変わらない間は
    // 保持した紙面で書き出す (2026-12-18 ユーザー方針「インプットフォーム群も、一覧にまとめたい」)。

    internal val paperGate = com.jpaver.trianglelist.datamanager.PaperGate()

    internal fun drawingSnapshot(
        p: com.jpaver.trianglelist.datamanager.PaperGateParams,
        list: TriangleList = trianglelist,
        deductions: DeductionList = myDeductionList,
        route: String = rosenname,
        doc: CsvCodec.CsvDoc? = exportDoc(),
    ) = DrawingSnapshot(
        list, deductions, rStr, titleTriStr, titleDedStr,
        koujiname, route, gyousyaname, zumennum, p.startNumber, p.reverse,
        filename, myview.drawingTextScale(), p.textSizeMm, myview.isDebug_, p.singleBandPerSheet, p.autoDetailText,
        p.scaleMinDen, p.scaleMaxDen, p.areaTable, doc,
    )

    private fun exportDoc() = if (currentDoc.hasRectangles) figureDoc() else null

    /** 今の図面で関門を通っていればその設定。 */
    internal fun passedPaperGate(): com.jpaver.trianglelist.datamanager.PaperGateParams? =
        paperGate.current { drawingSnapshot(it).paperKey }

    /** 今の図面と値で出すフォーム。寸法文字は指定 (CSV、なければ端末設定) があればそれ、無ければ自動。 */
    internal fun currentPaperOutputForm(): com.jpaver.trianglelist.datamanager.PaperOutputForm {
        val gate = passedPaperGate()
        rosenname = findViewById<EditText>(R.id.rosenname).text.toString()
        return com.jpaver.trianglelist.datamanager.PaperOutputForm(
            startNumber = (gate?.startNumber ?: drawingStartNumber).toString(),
            reverse = gate?.reverse ?: isNumberReverse,
            project = koujiname, route = rosenname, contractor = gyousyaname, number = zumennum,
            textSizeMm = currentDoc.textSizeMm ?: appDxfTextSizeMm(),
            scaleMinDen = gate?.scaleMinDen ?: appDxfScaleMinDen(),
            scaleMaxDen = gate?.scaleMaxDen ?: appDxfScaleDen(PREF_DXF_SCALE_MAX_DEN),
            areaTable = gate?.areaTable ?: appAreaTablePages(),
        )
    }

    /** 図面出力の「面積計算表のページ」。最後に選んだ方を覚える。 */
    private fun appAreaTablePages() = prefSetting.getBoolean(PREF_AREA_TABLE_PAGES, true)

    private fun appDxfScaleMinDen(): Double? =
        if (!prefSetting.contains(PREF_DXF_SCALE_MIN_DEN)) 100.0 else appDxfScaleDen(PREF_DXF_SCALE_MIN_DEN)

    private fun appDxfScaleDen(key: String): Double? =
        prefSetting.getFloat(key, 0f).toDouble().takeIf { it.isFinite() && it > 0.0 }

    /** フォームの図面名と寸法文字の指定を図面に写す (表題欄・ファイル名・CSV に出る)。 */
    internal fun applyPaperOutputForm(f: com.jpaver.trianglelist.datamanager.PaperOutputForm) {
        koujiname = f.project
        gyousyaname = f.contractor
        zumennum = f.number
        if (rosenname != f.route) {
            rosenname = f.route
            findViewById<EditText>(R.id.rosenname).setText(f.route)
        }
        prefSetting.edit {
            val mm = f.textSizeMm
            if (currentDoc.textSizeMm != mm) {
                currentDoc = currentDoc.copy(textSizeMm = mm)
                if (mm == null) remove(PREF_DXF_TEXT_SIZE_MM) else putFloat(PREF_DXF_TEXT_SIZE_MM, mm)
            }
            putBoolean(PREF_AREA_TABLE_PAGES, f.areaTable)
            putFloat(PREF_DXF_SCALE_MIN_DEN, f.scaleMinDen?.toFloat() ?: 0f)
            f.scaleMaxDen?.let { putFloat(PREF_DXF_SCALE_MAX_DEN, it.toFloat()) } ?: remove(PREF_DXF_SCALE_MAX_DEN)
        }
        ProjectOutputSettings(androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)).recordForm(f)
    }

    /**
     * フォームの値から紙面の設定を作る。寸法文字は mm で決めてしまう (このあと画面を紙面に合わせても紙面が変わらないように)。
     * 自動の時は前に関門で決めた mm を使う (画面は紙面に合わせ済みなので、画面から求め直すと縮尺の違う路線で値が変わる)。
     */
    private fun resolvePaperParams(
        f: com.jpaver.trianglelist.datamanager.PaperOutputForm,
    ): com.jpaver.trianglelist.datamanager.PaperGateParams? {
        val asked = f.params(singleBandPerSheet = false) ?: return null
        val withFallback = asked.copy(textSizeMm = asked.textSizeMm ?: paperGate.decidedTextSizeMm)
        return withFallback.copy(textSizeMm = drawingSnapshot(withFallback).paperTextMm)
    }

    /**
     * フォームの値で関門を通してから [then] を呼ぶ。同じ値で通っていればすぐ呼ぶ。
     */
    private fun passPaperGateWith(f: com.jpaver.trianglelist.datamanager.PaperOutputForm, then: () -> Unit) {
        if (layoutPreviewInProgress) return
        applyPaperOutputForm(f)
        val params = resolvePaperParams(f) ?: return
        if (passedPaperGate()?.sameLayout(params) == true) {
            paperGate.renumber(params.startNumber)
            then()
            return
        }
        val snap = drawingSnapshot(params)
        layoutPreviewInProgress = true
        lifecycleScope.launch {
            val layout = try {
                withDrawingProgress(getString(R.string.drawing_preparing_preview)) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        snap.paperKey
                        runCatching { heldPaperLayout(snap) }.getOrNull()
                    }
                }
            } finally {
                layoutPreviewInProgress = false
            }
            if (isFinishing || isDestroyed) return@launch
            paperGate.pass(params, snap.paperKey)
            layout?.let(::calibrateScreenToPaper)
            then()
        }
    }

    /**
     * 関門を通ったあと、編集画面の寸法・番号丸の配置と文字サイズを紙面と同じにする
     * (2026-12-18 ユーザー「一個のゲートを通したら、あとは自動配置やら文字サイズが紙面と同じに校正されて」)。
     * 配置は保持した紙面から写すだけで、置き直さない。以後の編集は変わった三角形の周りだけ置き直す。
     */
    internal fun calibrateScreenToPaper(layout: com.jpaver.trianglelist.datamanager.PaperLayout) {
        layout.applyPlacements(trianglelist)
        myview.setDrawingTextScale(layout.screenTextSize)
        myview.setTriangleList(trianglelist, viewscale, moveCenter = false, restoreLabels = true)
        myview.invalidate()
        setTitles()
    }

    private var paperTextRefreshJob: kotlinx.coroutines.Job? = null
    private var paperTextChangedAt = 0L

    /**
     * 編集画面の A+/A-。紙面の文字の大きさを CAD 製図基準の段で 1 つ動かし、この図面の指定として持つ
     * (指定にしないと、三角形を足して縮尺の段が変わった時に基準の値から外れる)。
     */
    private fun stepEditorTextSize(increase: Boolean) {
        val current = currentPaperTextSize().mm.takeIf { it > 0f } ?: return
        val next = com.jpaver.trianglelist.datamanager.PaperOutputForm.stepTextSizeMm(current, increase) ?: return
        currentDoc = currentDoc.copy(textSizeMm = next)
        myview.setDrawingTextScale(
            com.jpaver.trianglelist.scale.TextSizePolicy
                .paperMmToModelSize(next, drawingScaleDenominator(trianglelist, mixedShapes())),
        )
        setTitles()
    }

    /** 今の寸法文字の紙面 mm。図面出力 (currentPaperOutputForm → resolvePaperParams) と同じ順で決める。 */
    private fun currentPaperTextSize(): PaperTextSizeInfo = resolvePaperTextSize(
        myview.paperTextSizeMm ?: currentDoc.textSizeMm ?: appDxfTextSizeMm() ?: paperGate.decidedTextSizeMm,
        myview.drawingTextScale(),
        trianglelist,
        mixedShapes(),
    )

    private fun stepPaperTextSize(increase: Boolean) {
        val form = currentPaperOutputForm()
        val fallback = if (myview.paperTextSizeMm == null && form.textSizeMm == null) resolvePaperParams(form) else null
        val current = myview.paperTextSizeMm ?: form.textSizeMm ?: fallback?.textSizeMm ?: return
        val next = com.jpaver.trianglelist.datamanager.PaperOutputForm
            .stepTextSizeMm(current, increase) ?: return
        applyPaperOutputForm(form.copy(textSizeMm = next))
        setTitles()
        myview.previewPaperTextSize(current, next)
        paperTextChangedAt = android.os.SystemClock.uptimeMillis()
        if (paperTextRefreshJob?.isActive == true) return
        paperTextRefreshJob = lifecycleScope.launch {
            while (myview.isPaperPlacementVisible) {
                // 連打の間は描画だけ更新し、落ち着いた値で紙面を作る。
                var remaining = paperTextChangedAt + 250 - android.os.SystemClock.uptimeMillis()
                while (remaining > 0L) {
                    kotlinx.coroutines.delay(remaining)
                    remaining = paperTextChangedAt + 250 - android.os.SystemClock.uptimeMillis()
                }
                if (!myview.isPaperPlacementVisible) break
                val requested = myview.paperTextSizeMm ?: break
                val params = resolvePaperParams(currentPaperOutputForm()) ?: break
                val revision = myview.paperDrawingRevision
                val started = System.nanoTime()
                val ink = loadEditorPaperInk(drawingSnapshot(params))
                if (isFinishing || isDestroyed || !myview.isPaperPlacementVisible) break
                if (myview.paperDrawingRevision != revision || myview.paperTextSizeMm != requested) continue
                if (ink.isNotEmpty()) {
                    myview.showPaperPlacement(ink, requested)
                    Log.d("PaperEditor", "text layout mm=$requested ms=${(System.nanoTime() - started) / 1e6}")
                }
                break
            }
        }
    }

    private suspend fun loadEditorPaperInk(snapshot: DrawingSnapshot) =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { heldPaperLayout(snapshot).editorPaperPrimitives }.getOrNull().orEmpty()
        }

    private var paperEditRefreshJob: kotlinx.coroutines.Job? = null

    /** レイアウト表示中の編集操作では通常表示へ戻さず、新しいモデル状態から紙面を非同期で再計算して差し替える。 */
    private fun refreshPaperPlacementIfVisible() {
        if (!myview.isPaperPlacementVisible) return
        val params = resolvePaperParams(currentPaperOutputForm()) ?: return
        val revision = myview.paperDrawingRevision
        val textMm = myview.paperTextSizeMm ?: params.textSizeMm
        paperTextRefreshJob?.cancel()
        paperEditRefreshJob?.cancel()
        paperEditRefreshJob = lifecycleScope.launch {
            val ink = loadEditorPaperInk(drawingSnapshot(params))
            if (isFinishing || isDestroyed || !myview.isPaperPlacementVisible) return@launch
            if (myview.paperDrawingRevision != revision) return@launch
            myview.showPaperPlacement(ink, textMm, preserveRotation = true)
        }
    }

    private fun showPaperPlacementInEditor() {
        if (layoutPreviewInProgress) return
        val params = resolvePaperParams(currentPaperOutputForm()) ?: return
        val snapshot = drawingSnapshot(params)
        val revision = myview.paperDrawingRevision
        val before = paperLayouts.computed
        val started = System.nanoTime()
        layoutPreviewInProgress = true
        lifecycleScope.launch {
            val ink = try {
                withDrawingProgress(getString(R.string.drawing_preparing_preview)) { loadEditorPaperInk(snapshot) }
            } finally {
                layoutPreviewInProgress = false
            }
            if (myview.paperDrawingRevision != revision || isFinishing || isDestroyed) return@launch
            val layoutMs = (System.nanoTime() - started) / 1e6
            if (ink.isEmpty()) {
                showToast("表示できる路線の紙面配置がありません")
                return@launch
            }
            val applyStarted = System.nanoTime()
            myview.showPaperPlacement(ink, params.textSizeMm)
            Log.d("PaperEditor", "layout ms=$layoutMs computed=${paperLayouts.computed - before} apply ms=${(System.nanoTime() - applyStarted) / 1e6}")
        }
    }

    /** 関門を通った紙面 (確認用)。保持から返すので計算し直さない。 */
    internal fun paperLayoutOfGate(): com.jpaver.trianglelist.datamanager.PaperLayout? =
        passedPaperGate()?.let { heldPaperLayout(drawingSnapshot(it)) }

    internal fun screenTextScale(): Float = myview.drawingTextScale()

    private fun applyPaperGate(p: com.jpaver.trianglelist.datamanager.PaperGateParams) {
        drawingStartNumber = p.startNumber
        isNumberReverse = p.reverse
        pendingDxfTextSizeMm = p.textSizeMm
    }

    /** 保存を続けて行う形式 (保存先の選択を 1 つずつ開く)。 */
    private val pendingSaves get() = session.pendingSaves

    /** 開いている図面出力ダイアログ (テスト用)。 */
    internal var paperOutputState: com.jpaver.trianglelist.preview.PaperOutputState? = null
        private set

    /**
     * 図面出力の入口 (メニューと画面の出力ボタン)。今の値ですぐダイアログを開き、紙面のページは裏で作る。
     * [preferred] は最初に選んでおく形式 (メニューの SFC 出力など)。
     */
    internal fun openPaperOutput(preferred: String? = null) {
        val checked = loadListFromFile()
        val remembered = fileTypes.filterIndexed { i, _ -> checked.getOrNull(i) == true }
            .map { it.removePrefix(".").uppercase() }.toSet()
        val initial = preferred?.let { setOf(it) } ?: remembered.ifEmpty { setOf("DXF") }
        val state = com.jpaver.trianglelist.preview.PaperOutputState(currentPaperOutputForm(), initial)
        val strings = com.jpaver.trianglelist.preview.PaperOutputStrings(
            title = getString(R.string.paper_gate_title),
            preparing = getString(R.string.drawing_preparing_preview),
            pageLabel = { i, n ->
                if (n == 1) getString(R.string.paper_output_single_page)
                else getString(R.string.paper_output_page, i, n)
            },
            zoomLabel = { getString(R.string.paper_output_zoom, it) },
            startNumber = getString(R.string.paper_output_start),
            reverse = getString(R.string.paper_output_reverse_label),
            project = getString(R.string.paper_output_project),
            route = getString(R.string.paper_output_route),
            contractor = getString(R.string.paper_output_contractor),
            number = getString(R.string.paper_output_number),
            textSize = getString(R.string.paper_output_text_size),
            textSizeAuto = getString(R.string.paper_output_text_auto),
            scaleRange = getString(R.string.paper_output_scale_range),
            startNumberError = getString(R.string.paper_output_start_error),
            areaTable = getString(R.string.paper_output_area_table),
            formatsLabel = getString(R.string.paper_output_formats),
            view = getString(R.string.paper_output_view),
            share = getString(R.string.paper_output_share),
            save = getString(R.string.paper_output_save),
            cancel = getString(R.string.paper_output_close),
        )
        val dialog = AlertDialog.Builder(this).create()
        var previewJob: kotlinx.coroutines.Job? = null
        // 値を変えたら少し待ってから紙面を作り直す (打っている途中の 1 文字ごとには作らない)
        fun refreshPages(delayMs: Long) {
            previewJob?.cancel()
            val f = state.form
            previewJob = lifecycleScope.launch {
                kotlinx.coroutines.delay(delayMs)
                // 打った図面名は紙面の表題欄に出るので、作り直す前に図面へ写す
                applyPaperOutputForm(f)
                val params = resolvePaperParams(f) ?: return@launch
                val snap = drawingSnapshot(params)
                state.showPages(null)
                val started = android.os.SystemClock.elapsedRealtime()
                val (preview, paperMm) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    // 紙面に実際に出る文字 mm (書き出しは下限 1.8 mm で揃えるので、決めた値そのままとは限らない)
                    val mm = runCatching { heldPaperLayout(snap) }.getOrNull()?.let { layout ->
                        layout.scaleDen?.takeIf { it > 0 }?.let { (layout.textSize * 1000.0 / it).toFloat() }
                    }
                    buildLayoutPreview(snap) to (mm ?: params.textSizeMm)
                }
                if (state.form != f) return@launch
                Log.d("PaperOutput", "pages ${preview?.sheetCount} in ${android.os.SystemClock.elapsedRealtime() - started} ms")
                state.showPages(preview?.bitmaps.orEmpty())
                state.summary = getString(R.string.paper_output_summary, preview?.sheetCount ?: 1, paperMm ?: 0f)
            }
        }
        fun remember(selected: Set<String>) =
            saveListToFile(fileTypes.map { it.removePrefix(".").uppercase() in selected })
        fun act(selected: Set<String>, action: (com.jpaver.trianglelist.datamanager.PaperGateParams) -> Unit) {
            remember(selected)
            passPaperGateWith(state.form) {
                val p = passedPaperGate() ?: return@passPaperGateWith
                dialog.dismiss()
                applyPaperGate(p)
                action(p)
            }
        }
        dialog.setView(com.jpaver.trianglelist.preview.createPaperOutputView(
            context = this,
            state = state,
            strings = strings,
            onFormChange = { refreshPages(delayMs = 500) },
            onView = { format ->
                if (format == "XLSX") {
                    remember(setOf(format))
                    dialog.dismiss()
                    viewXlsx()
                } else {
                    act(setOf(format)) { p ->
                        when (format) {
                            "DXF" -> viewDxfPages(p.textSizeMm)
                            "PDF" -> viewPdf()
                        }
                    }
                }
            },
            onShare = { selected ->
                act(selected) { p ->
                    val files = PaperOutput.formats.filter { it in selected }.map { outputFilename(".${it.lowercase()}", state.filenamePrefix) }
                    shareFiles.clear(); shareFiles.addAll(files)
                    withShareUris(files, p.textSizeMm, ::launchShareChooser)
                }
            },
            onSave = { selected ->
                act(selected) {
                    pendingSaves.clear()
                    pendingSaves.addAll(PaperOutput.formats.filter { it in selected }.map { it to state.filenamePrefix })
                    val (format, prefix) = pendingSaves.removeFirst()
                    saveThroughPaperGate(format, prefix)
                }
            },
            onCancel = { dialog.dismiss() },
            onProjectSettings = {
                showProjectOutputSettings(
                    state,
                    applyPreset = { preset ->
                        state.form = preset.applyTo(state.form)
                        state.formats = preset.formats
                        state.filenamePrefix = preset.filenamePrefix
                        refreshPages(delayMs = 0)
                    },
                    onTitleApplied = { refreshPages(delayMs = 0) },
                )
            },
            onShareSns = { target -> sharePaperSheetToSns(state, target) },
        ))
        // ダイアログの窓は Activity の木の外にあるので、Compose が使う lifecycle を明示的に渡す。
        dialog.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
        }
        dialog.setOnDismissListener {
            previewJob?.cancel()
            // 閉じる時も図面名は残す (打った工事名を捨てない)
            applyPaperOutputForm(state.form)
            if (paperOutputState === state) paperOutputState = null
            setTitles()
        }
        paperOutputState = state
        dialog.show()
        refreshPages(delayMs = 0)
    }

    /** 関門を通っていればその設定ですぐ保存先を選ばせ、通っていなければ図面出力ダイアログを開く。 */
    internal fun saveThroughPaperGate(format: String, prefix: String = "") {
        val p = passedPaperGate() ?: return openPaperOutput(format)
        applyPaperGate(p)
        if (format == "PDF") { launchIntentToSavePdf(prefix); return }
        val ext = ".${format.lowercase()}"
        fileType = format
        filename = createFileName(ext)
        val mime = when (format) {
            "CSV" -> "text/csv"
            "XLSX" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            else -> "*/*"
        }
        saveContent.launch(Pair(mime, outputFilename(ext, prefix)))
    }
    // endregion

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        rosenname = findViewById<EditText>(R.id.rosenname).text.toString()

        when (item.itemId) {
            R.id.action_new -> {
                replaceAfterAskingToSave(REPLACE_WITH_NEW)
            }
            R.id.action_auto_arrange -> {
                // OFF にすると自動配置だけ既定位置へ戻す。user が手で動かした配置は不可侵。
                val next = !com.jpaver.trianglelist.label.LabelArrangePolicy.enabled
                com.jpaver.trianglelist.label.LabelArrangePolicy.enabled = next
                item.isChecked = next
                prefSetting.edit { putBoolean(PREF_AUTO_ARRANGE, next) }
                myview.setTriangleList(trianglelist, viewscale, moveCenter = false, preservePaperPlacement = myview.isPaperPlacementVisible)
                refreshPaperPlacementIfVisible()
                myview.invalidate()
                return true
            }
            R.id.action_experimental -> {
                toggleExperimental()
                return true
            }
            R.id.action_quick_guide -> {
                showQuickGuideDialog()
                return true
            }
            R.id.action_save_csv -> {
                launchIntentBasedOnFileType("CSV", "text/csv", ".csv")
            }
            R.id.action_load_csv -> {
                replaceAfterAskingToSave(REPLACE_WITH_FILE)
            }
            R.id.action_photo_import -> {
                openPhotoImport()
            }
            R.id.action_paper_output -> {
                openPaperOutput()
            }
            R.id.action_usage, R.id.action_privacy -> {
                val url = if (item.itemId == R.id.action_usage) "https://trianglelist.home.blog" else "https://trianglelist.home.blog/2023/06/28/%e3%83%97%e3%83%a9%e3%82%a4%e3%83%90%e3%82%b7%e3%83%bc%e3%83%9d%e3%83%aa%e3%82%b7%e3%83%bc%e3%81%ab%e3%81%a4%e3%81%84%e3%81%a6/"
                launchViewIntent(url.toUri())
            }
            R.id.action_rate_app -> {
                openPlayStoreListing()
            }
            R.id.action_contact -> {
                openContactMail()
            }
            else -> return super.onOptionsItemSelected(item)
        }

        isCSVsavedToPrivate = false
        isCSVsavedToPrivate = saveCSVtoPrivate()

        return true
    }

    private fun launchCreateDocumentIntent(fileType: String, mimeType: String, fileExtension: String) {
        this.fileType = fileType
        saveContent.launch(Pair(mimeType, strDateRosenname(fileExtension)))
    }



    private fun launchIntentToSavePdf(prefix: String = "") {
        fileType = "PDF"
        saveContent.launch(Pair("application/pdf", outputFilename(".pdf", prefix)))
    }

    //endregion File Intent

    //region editorTable Controll

    private fun setEditNameAdapter(namelist: List<String>){
        val textView =
            findViewById<View>(R.id.editName1) as AutoCompleteTextView
        val textView2 =
            findViewById<View>(R.id.editName2) as AutoCompleteTextView
        val textView3 =
            findViewById<View>(R.id.editName3) as AutoCompleteTextView

        val adapter: ArrayAdapter<String> =
            ArrayAdapter<String>(this, android.R.layout.simple_dropdown_item_1line, namelist)
        textView.setAdapter(adapter)
        textView2.setAdapter(adapter)
        textView3.setAdapter(adapter)
        textView.threshold = 1
        textView2.threshold = 1
        textView3.threshold = 1
        textView.addTextChangedListener(DeductionNameTextWatcher(editorline1, lastParams))
    }

    internal fun setTitles(){
        val dedArea = myDeductionList.getArea()
        val triArea = trianglelist.getArea() + mixedShapes().area()
        val totalArea = roundByUnderTwo(triArea - dedArea).formattedString(2)
        val areaPart = "${rStr.menseki_}: $totalArea m^2"
        title = formatAreaAndTextTitle(areaPart, currentPaperTextSize())
        rosenname = findViewById<EditText>(R.id.rosenname).text.toString()
    }

    private fun formatAreaAndTextTitle(areaPart: String, info: PaperTextSizeInfo): CharSequence {
        if (info.mm <= 0f) return areaPart
        val textPart = getString(R.string.title_text_size_mm, info.mm)
        val scalePart = info.assumedScaleDenominator?.let { " (1/$it)" } ?: ""
        val maxWidth = availableToolbarTitleWidth()
        val showText: Boolean
        val showScale: Boolean
        if (maxWidth > 0f) {
            val fullWidth = measureTitleWidth(areaPart, "  $textPart$scalePart")
            if (fullWidth <= maxWidth) {
                showText = true
                showScale = scalePart.isNotEmpty()
            } else {
                showScale = false
                showText = measureTitleWidth(areaPart, "  $textPart") <= maxWidth
            }
        } else {
            showText = true
            showScale = scalePart.isNotEmpty()
        }
        if (!showText) return areaPart
        val suffix = if (showScale) "  $textPart$scalePart" else "  $textPart"
        return android.text.SpannableStringBuilder(areaPart).apply {
            val start = length
            append(suffix)
            setSpan(
                android.text.style.RelativeSizeSpan(0.75f),
                start,
                length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            setSpan(
                android.text.style.ForegroundColorSpan(android.graphics.Color.argb(180, 255, 255, 255)),
                start,
                length,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
    }

    private fun availableToolbarTitleWidth(): Float {
        val toolbar = bindingMain.toolbar
        if (toolbar.width <= 0) return 0f
        val contentWidth = (toolbar.width - toolbar.paddingStart - toolbar.paddingEnd).toFloat()
        val otherChildrenWidth = (0 until toolbar.childCount)
            .map { toolbar.getChildAt(it) }
            .filter { it !is android.widget.TextView && it.visibility != android.view.View.GONE }
            .sumOf { it.width }
            .toFloat()
        val titleMargin = 16f * resources.displayMetrics.density
        val reservePx = if (otherChildrenWidth > 0f) {
            otherChildrenWidth + titleMargin
        } else {
            72f * resources.displayMetrics.density
        }
        return (contentWidth - reservePx).coerceAtLeast(0f)
    }

    private fun measureTitleWidth(areaPart: String, suffix: String): Float {
        val toolbar = bindingMain.toolbar
        val titleView = (0 until toolbar.childCount)
            .map { toolbar.getChildAt(it) }
            .filterIsInstance<android.widget.TextView>()
            .firstOrNull()
        val basePaint = titleView?.paint ?: android.graphics.Paint().apply {
            textSize = 18f * resources.displayMetrics.scaledDensity
        }
        val areaWidth = basePaint.measureText(areaPart)
        val suffixPaint = android.graphics.Paint(basePaint).apply {
            textSize = basePaint.textSize * 0.75f
        }
        return areaWidth + suffixPaint.measureText(suffix)
    }

    private fun appDxfTextSizeMm(): Float? =
        prefSetting.getFloat(PREF_DXF_TEXT_SIZE_MM, 0f).takeIf { it.isFinite() && it >= 1.8f }

    private fun roundByUnderTwo(fp: Float) :Float {
        val ip: Int = ( fp * 100f ).roundToInt()
        return ip * 0.01f
    }

    private fun turnToBlankTrilistUndo(){
        trilistUndo = TriangleList() // reset
        docUndo = null
        bindingMain.fabTable.fabUndo.backgroundTintList = getColorStateList(R.color.colorPrimary)
    }

    private fun typeToInt(type: String) :Int{
        var pl = 0
        if(type == "Box") pl = 1
        if(type == "Circle") pl = 2
        return pl
    }

    private fun parentBCtoCParam(pbc: Int, lenA: Float, cp: ConnParam) : ConnParam {
        when(pbc){
            1 -> return ConnParam(1, 0, 2, 0f)//B
            2 -> return ConnParam(2, 0, 2, 0f)//C
            3 -> return ConnParam(1, 1, 2, lenA)//BR
            4 -> return ConnParam(1, 1, 0, lenA)//BL
            5 -> return ConnParam(2, 1, 2, lenA)//CR
            6 -> return ConnParam(2, 1, 0, lenA)//CL
            7 -> return ConnParam(1, 1, 1, lenA)//BC
            8 -> return ConnParam(2, 1, 1, lenA)//CC
            9 -> return ConnParam(1, 2, cp.lcr, lenA)//BF
            10 -> return ConnParam(2, 2, cp.lcr, lenA)//CF
        }

        return ConnParam(0, 0, 0, 0f)
    }

    /** 三角形の接続に、台形の右脚 D を足したもの (並びは ConnCode と MixedEdit.CODE_D)。 */
    private fun connectionChoices(): Array<String> = resources.getStringArray(R.array.ParentList).copyOf(MixedEdit.CODE_D)
        .map { it ?: "" }.toTypedArray() + "D"

    private fun initSpinner(tArray: Array<out String>) {
        //val spinnerItemBinding = SpinnerItemBinding.inflate(layoutInflater)

        val R = android.R.layout.simple_spinner_item
        //val R2 = spinnerItemBinding.hashCode()

        val spinnerArrayAdapter: ArrayAdapter<String> = ArrayAdapter<String>(
            this, R, tArray
        )
        setSpinnerAdapter(spinnerArrayAdapter)
    }

    private fun setSpinnerAdapter(spinnerArrayAdapter: ArrayAdapter<String>) {
        findViewById<Spinner>(R.id.editParentConnect1).adapter = spinnerArrayAdapter
        findViewById<Spinner>(R.id.editParentConnect2).adapter = spinnerArrayAdapter
        findViewById<Spinner>(R.id.editParentConnect3).adapter = spinnerArrayAdapter
    }

    fun setHeaderTable(titleParams: TitleParams){
        // 入力テーブルの見かけの変更、タイトル行の文字列とカラー
        myEditor.setHeaderTable(
            findViewById(R.id.TV_NUM),
            findViewById(R.id.TV_Name),
            findViewById(R.id.TV_A),
            findViewById(R.id.TV_B),
            findViewById(R.id.TV_C),
            findViewById(R.id.TV_PN),
            findViewById(R.id.TV_PL),
            titleParams
        )
    }

    private fun flipDeductionMode() {
        changeDeductionMode()
        setDeductionList()
        updateFabAppearance()
        updateTableAppearance()
        updateAutoComplete()
        setEditor()
    }

    private fun updateAutoComplete() {
        if (deductionMode) {
            // 領域削減モードの場合の処理
            val dArray = resources.getStringArray(R.array.DeductionFormList)
            initSpinner(dArray)
            setEditNameAdapter(dedNameListC)
        } else {
            // 三角形モードの場合の処理
            initSpinner(connectionChoices())
            setEditNameAdapter(sNumberList)
        }
    }

    private fun setEditor() {
        val inputMethodManager: InputMethodManager =
            getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

        if (deductionMode) {
            // 領域削減モードの場合の処理
            findViewById<EditText>(R.id.editName1).requestFocus()
            inputMethodManager.showSoftInput(findViewById(R.id.editName1), 0)
        } else {
            // 三角形モードの場合の処理
            findViewById<EditText>(R.id.editLengthA2).requestFocus()
        }
        editorResetBy(getList(deductionMode))
    }

    private fun changeDeductionMode() {
        deductionMode = !deductionMode
        myview.deductionMode = deductionMode
    }

    private fun setDeductionList(){
        myDeductionList.current = myDeductionList.size()
        trianglelist.changeSelectedNumber(trianglelist.size())
        myview.trianglelist.changeSelectedNumber(trianglelist.size())
    }

    private fun updateFabAppearance() {
        if (deductionMode) {
            setDeductionFab()
        } else {
            setTriangleFab()
        }
        colorMovementFabs()
    }

    private fun setDeductionFab(){
        //　fab群の見かけの変更
        fab_replace.backgroundTintList = getColorStateList(R.color.colorTT2)
        fab_resetView.backgroundTintList = getColorStateList(R.color.colorTT2)
        fab_up.backgroundTintList = getColorStateList(R.color.colorTT2)
        fab_down.backgroundTintList = getColorStateList(R.color.colorTT2)
        fab_numreverse.backgroundTintList = getColorStateList(R.color.colorTT2)
        fab_deduction.backgroundTintList = getColorStateList(R.color.colorWhite)
        fab_flag.backgroundTintList = getColorStateList(R.color.colorWhite)
        val iconB: Icon = Icon.createWithResource(this, R.drawable.box)
        val iconC: Icon = Icon.createWithResource(this, R.drawable.circle)
        val iconF: Icon = Icon.createWithResource(this, R.drawable.flag)
        val iconRL: Icon = Icon.createWithResource(this, R.drawable.rot_dl)
        val iconRR: Icon = Icon.createWithResource(this, R.drawable.rot_dr)
        fab_setB.setImageIcon(iconB)
        fab_setC.setImageIcon(iconC)
        fab_flag.setImageIcon(iconF)
        fab_rot_l.setImageIcon(iconRL)
        fab_rot_r.setImageIcon(iconRR)
    }

    private fun setTriangleFab(){
        //　fab群の見かけの変更
        fab_replace.backgroundTintList = getColorStateList(R.color.colorLime)
        fab_resetView.backgroundTintList = getColorStateList(R.color.colorSky)
        fab_up.backgroundTintList = getColorStateList(R.color.colorSky)
        fab_down.backgroundTintList = getColorStateList(R.color.colorSky)
        fab_numreverse.backgroundTintList = getColorStateList(R.color.colorAccent)
        fab_deduction.backgroundTintList = getColorStateList(R.color.colorAccent)
        fab_flag.backgroundTintList = getColorStateList(R.color.colorAccent)
        val iconB: Icon = Icon.createWithResource(this, R.drawable.set_b)
        val iconC: Icon = Icon.createWithResource(this, R.drawable.set_c)
        val iconF: Icon = Icon.createWithResource(this, R.drawable.flag_b)
        val iconRL: Icon = Icon.createWithResource(this, R.drawable.rot_l)
        val iconRR: Icon = Icon.createWithResource(this, R.drawable.rot_r)
        fab_setB.setImageIcon(iconB)
        fab_setC.setImageIcon(iconC)
        fab_flag.setImageIcon(iconF)
        fab_rot_l.setImageIcon(iconRL)
        fab_rot_r.setImageIcon(iconRR)
    }

    private fun updateTableAppearance() {
        if (deductionMode) {
            setHeaderTable(titleDed)
            findViewById<TableRow>(R.id.LL1).setBackgroundColor(Color.rgb(255, 165, 155))
        } else {
            setHeaderTable(titleTri)
            findViewById<TableRow>(R.id.LL1).setBackgroundColor(Color.rgb(185, 255, 185))
        }
    }

    private fun editorResetBy(elist: EditList<*>){
        val currentNum = elist.retrieveCurrent()
        val eo = elist.get(currentNum)
        val eob = elist.get(currentNum - 1)

        loadEditTable()
        myEditor.lineRewrite(
                InputParameter(
                        "",
                        "",
                        elist.size() + 1,
                        0f,
                        0f,
                        0f,
                        elist.size(),
                        0,
                    PointXY(0f, 0f)
                ), editorline1
        )
        myEditor.lineRewrite(eo.getParams(), editorLine2)
        if(currentNum > 1) myEditor.lineRewrite(eob.getParams(), myELThird)
        if(currentNum == 1) myEditor.lineRewrite(
                InputParameter(
                        "",
                        "",
                        0,
                        0f,
                        0f,
                        0f,
                        0,
                        0,
                    PointXY(0f, 0f)
                ), myELThird
        )
        showMixedInTable()
    }

    private fun loadEditTable(){
        editorline1 =
            EditTextViewLine(
                    findViewById(R.id.editNumber1),
                    findViewById(R.id.editName1),
                    findViewById(R.id.editLengthA1),
                    findViewById(R.id.editLengthB1),
                    findViewById(R.id.editLengthC1),
                    findViewById(R.id.editParentNumber1),
                    findViewById(R.id.editParentConnect1)
            )

        editorLine2 =
            EditTextViewLine(
                    findViewById(R.id.editNumber2),
                    findViewById(R.id.editName2),
                    findViewById(R.id.editLengthA2),
                    findViewById(R.id.editLengthB2),
                    findViewById(R.id.editLengthC2),
                    findViewById(R.id.editParentNumber2),
                    findViewById(R.id.editParentConnect2)
            )

        myELThird =
            EditTextViewLine(
                    findViewById(R.id.editNumber3),
                    findViewById(R.id.editName3),
                    findViewById(R.id.editLengthA3),
                    findViewById(R.id.editLengthB3),
                    findViewById(R.id.editLengthC3),
                    findViewById(R.id.editParentNumber3),
                    findViewById(R.id.editParentConnect3)
            )
        Log.d("EditorTable", "Load Success.")
    }

    private fun getList(dMode: Boolean) : EditList<*> {
        return if(dMode) myDeductionList
        else trianglelist
    }

    fun toString( editText: EditText ) : String{
        return editText.text.toString()
    }

    private fun updateElStrings(){
        elsa1 = toString( ela1 )
        elsb1 = toString( editorline1_lengthB )
        elsc1 = toString( elc1 )
        elsa2 = toString( ela2 )
        elsb2 = toString( editorline2_lengthB )
        elsc2 = toString( editorline2_lengthC )
    }
    //endregion editor table control

    //region validation
    private fun isParamsValid(params: InputParameter): Boolean {
        val rules = rules_triangle

        for (rule in rules) {
            if(!rule.isValid(params,::showToast)) return false
        }
        return true
    }

    private fun validDeduction(dp: InputParameter): Boolean {
        return isValidName(dp.name) && isValidDimensions(dp)
    }

    private fun isValidName(name: String): Boolean {
        return name.isNotEmpty()
    }

    private fun isValidDimensions(dp: InputParameter): Boolean {
        if (dp.a < 0.1f) return false
        if (dp.type == "Box" && dp.b < 0.1f) return false
        return true
    }
    //endregion validation

    //region FabController
    private fun initFabs(){
        fab_replace =   bindingMain.fabTable.fabReplace
        fab_flag =      bindingMain.fabTable.fabFlag
        fab_dimsidew =  bindingMain.fabTable.fabDimsidew
        fab_dimsideh =  bindingMain.fabTable.fabDimsideh
        fab_nijyuualign = bindingMain.fabTable.fabNijyuualign
        fab_minus =     bindingMain.fabTable.fabMinus
        fab_undo =      bindingMain.fabTable.fabUndo
        fab_fillcolor = bindingMain.fabTable.fabFillcolor
        fab_texplus =   bindingMain.fabTable.fabTexplus
        fab_texminus =  bindingMain.fabTable.fabTexminus
        fab_setB =      bindingMain.fabTable.fabSetB
        fab_setC =      bindingMain.fabTable.fabSetC
        fab_rot_l =     bindingMain.fabTable.fabRotL
        fab_rot_r =     bindingMain.fabTable.fabRotR
        fab_deduction = bindingMain.fabTable.fabDeduction
        fab_resetView = bindingMain.fabTable.fabResetView
        fab_up =        bindingMain.fabTable.fabUp
        fab_down =      bindingMain.fabTable.fabDown
        fab_debug =     bindingMain.fabTable.fabDebug
        fab_testbasic = bindingMain.fabTable.fabTestbasic
        fab_output =    bindingMain.fabTable.fabOutput
        fab_numreverse = bindingMain.fabTable.fabNumreverse
    }

    // ---- 自動保存 (変更駆動 + デバウンス) ----------------------------------
    //
    // 以前は「どの操作が保存を要するか」を setCommonFabListener の isSaveCSV 引数で
    // 操作ごとに人間が判断していた。全ての変更経路を正しく数え続ける前提の仕組みで、
    // 実際 MyView のピンチ回転 (fabRotate 直呼び) が漏れて、共有チューザー往復で
    // 巻き戻る事故になった (2026-08-27)。
    //
    // 今は「変更したかもしれない」タイミングで requestAutosave() を投げるだけにして、
    // 実際に書くかどうかは **焼いた本文が前回と違うか** で決める。呼び過ぎても
    // デバウンスが束ね、内容が同じなら書かないので、投げる側は正確さを要求されない。
    private val autosaveHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val autosaveRunnable = Runnable { flushAutosave() }

    /** 連続操作 (ピンチ等) を 1 回の書き込みに束ねる待ち時間 */
    private val AUTOSAVE_DEBOUNCE_MS = 700L

    /** モデルが変わったかもしれない時に呼ぶ。多めに呼んで構わない */
    fun requestAutosave() {
        autosaveHandler.removeCallbacks(autosaveRunnable)
        autosaveHandler.postDelayed(autosaveRunnable, AUTOSAVE_DEBOUNCE_MS)
    }

    /** 待ちを打ち切って即座に保存する。内容が前回と同じなら書かない */
    fun flushAutosave(): Boolean {
        autosaveHandler.removeCallbacks(autosaveRunnable)
        // 復元の可否が決まる前に書くと、空のモデルで既存ファイルを潰しうる。
        // isViewAttached は onAttachedToWindow の末尾で立つため、起動直後の
        // 正当な保存 (読み込み直後の基準確定・createNew の永続化) まで弾いてしまう。
        if (!session.isRestored || session.protectOriginalCsv) return false
        return try {
            val text = bakeCsvText()
            if (text == session.lastSavedCsv) {
                Log.d("CSVWrite", "flushAutosave: unchanged, skip")
                return true
            }
            writePrivateCsvFile(PrivateCSVFileName, text)
            Log.d("CSVWrite", "flushAutosave: written (${text.length} chars)")
            true
        } catch (e: Exception) {
            e.printStackTrace()
            showToast(getString(R.string.drawing_export_failed, "CSV", exportFailureReason(e)))
            false
        }
    }

    private fun autosave() = requestAutosave()

    val BLINKSECOND = 1

    private val triangleOnlyFabs by lazy {
        setOf(fab_flag, fab_dimsidew, fab_dimsideh, fab_nijyuualign, fab_fillcolor)
    }

    private fun setCommonFabListener(fab: FloatingActionButton, isSaveCSV: Boolean = true, action: () -> Unit) {
        fab.setOnClickListener {
            blinkFAB(fab, BLINKSECOND)
            if (fab in triangleOnlyFabs && selectedMixed() != null) {
                // 三角形の一覧にだけ効く操作。表に出ていない三角形を書き換えない
                showToast(getString(R.string.trapezoid_not_editable))
                return@setOnClickListener
            }
            // contentDescriptionからToastメッセージを取得し表示
            fab.contentDescription?.let {
                showToast(fab.contentDescription.toString())
                //Toast.makeText(fab.context, it, Toast.LENGTH_SHORT).show()
            }

            action()

            // isSaveCSV の真偽に関わらず投げる。実際に書くかは内容比較が決めるので、
            // 「この FAB はモデルを変えるか」を人間が判断する必要はもう無い。
            // (引数は呼び出し側の互換のために残してあるが、保存判断には使わない)
            requestAutosave()
        }
    }


    fun blinkFAB(fab: FloatingActionButton, totalDurationSeconds: Int) {
        val singleAnimationDuration = 500 // 1回のアニメーション持続時間（ミリ秒）

        // 全体の持続時間をミリ秒に変換し、1回のアニメーション持続時間で割ることで繰り返し回数を計算
        val repeatCount = (totalDurationSeconds * 1000 / singleAnimationDuration) - 1

        val animator = ObjectAnimator.ofFloat(fab, "alpha", 1f, 0.1f, 1f).apply {
            duration = singleAnimationDuration.toLong()
            this.repeatCount = repeatCount
            repeatMode = ValueAnimator.RESTART
        }
        animator.start()
    }


    var deleteFlag = 0
    fun performDelete(){
        val listLength = getList(deductionMode).size()
        val shape = selectedMixed()
        if (shape != null && !experimental) {
            showToast(getString(R.string.experimental_needed))
        } else if (shape != null) {
            commitMixed(MixedEdit.remove(figureDoc(), trianglelist, shape.mynumber), trianglelist, shape.mynumber - 1)
        } else if (!deductionMode && listLength > 0 &&
            mixedShapes().isAttachedTo(trianglelist.getBy(trianglelist.lastTapNumber))) {
            // 消すと台形がつなぎ先を失って原点へ飛ぶ
            showToast(getString(R.string.trapezoid_parent_not_deletable))
        } else if (listLength > 0) {
            trilistUndo = trianglelist.clone()
            if (deductionMode) dedlistUndo = myDeductionList.clone()

            val eraseNum = if (!deductionMode) trianglelist.lastTapNumber
                else myDeductionList.current.takeIf { it in 1..listLength } ?: listLength // 表に出ている控除

            CrashDiagnostics.log("performDelete: deductionMode=$deductionMode, size=$listLength, eraseNum=$eraseNum")

            getList(deductionMode).remove(eraseNum)
            if (deductionMode) myview.myDeductionList.lastTapIndex_ = -1 // 触った控除はもう無い

            val keepPaper = myview.isPaperPlacementVisible
            myview.setDeductionList(myDeductionList, viewscale, preservePaperPlacement = keepPaper)
            myview.setTriangleList(trianglelist, viewscale, preservePaperPlacement = keepPaper)
            refreshPaperPlacementIfVisible()

            editorResetBy(getList(deductionMode))
        }
        deleteFlag = 0
        bindingMain.fabTable.fabMinus.backgroundTintList = getColorStateList(R.color.colorAccent)
    }

    fun finalizeUI(){
        colorMovementFabs()
        if (selectedMixed() == null) myview.resetViewToLastTapTriangle()
        setTitles()
    }

    private fun fabController(){
        findViewById<TextView>(R.id.TV_B).setOnClickListener { flipEntryKind() }
        findViewById<TextView>(R.id.TV_A).setOnClickListener { turnSelected() }

        val mainViewModel = MainViewModel()

        setCommonFabListener(fab_replace) {
            fabReplace()
        }

        setCommonFabListener(fab_flag) {
            fabFlag()
        }

        setCommonFabListener(fab_dimsidew) {
            mainViewModel.setMember( deductionMode, trianglelist, myDeductionList )
            mainViewModel.fabDimArrange("W", { setListAndResetView( { myview.invalidate() }, false ) } )
        }

        setCommonFabListener(fab_dimsideh) {
            mainViewModel.setMember( deductionMode, trianglelist, myDeductionList )
            mainViewModel.fabDimArrange("H", { setListAndResetView( { myview.invalidate() }, false ) }  )
        }

        setCommonFabListener(fab_nijyuualign) {
            if(!deductionMode && trianglelist.lastTapNumber > 1 ){
                val before = trianglelist.clone()
                if (trianglelist.rotateCurrentTriLCR() != null) {
                    trilistUndo = before
                    setFabColor(fab_undo, R.color.colorLime)
                }
                myview.setTriangleList(trianglelist, viewscale, false, preservePaperPlacement = myview.isPaperPlacementVisible)
                refreshPaperPlacementIfVisible()
                myview.resetView(myview.toLastTapTriangle())
                editorResetBy(getList(deductionMode))
            }
        }

        setCommonFabListener(fab_minus) {
            val handler = Handler(Looper.getMainLooper())
            val runnable = Runnable {
                deleteFlag = 0
                bindingMain.fabTable.fabMinus.backgroundTintList = getColorStateList(R.color.colorAccent)
            }

            if (deleteFlag == 0) {
                deleteFlag = 1
                // 3秒後にdeleteFlagをリセット
                handler.postDelayed(runnable, 3000)
                bindingMain.fabTable.fabMinus.backgroundTintList = getColorStateList(R.color.colorTT2)
            } else {
                // リストから削除のロジックをここに実装
                handler.removeCallbacks(runnable) // タイマーをキャンセル
                deleteFlag = 0
                performDelete()
            }
            finalizeUI()
        }

        setCommonFabListener(fab_undo){
            if( trilistUndo.size() > 0 || docUndo != null ){
                CrashDiagnostics.log("undo: restore previous state (size=${trilistUndo.size()})")
                val preview = previewUndo
                if (preview != null && preview.first === trilistUndo) {
                    trianglelist.copyLabelsFrom(trilistUndo)
                    myview.trianglelist = preview.second
                    myview.transOnce = false
                    myview.invalidate()
                } else {
                    if (dedlistUndo == null) turnDeductionsBackTo(trilistUndo)
                    trianglelist = trilistUndo.clone()
                    docUndo?.let { currentDoc = it }
                    dedlistUndo?.let {
                        myDeductionList = it
                    }
                    myview.setDeductionList(myDeductionList, viewscale, preservePaperPlacement = myview.isPaperPlacementVisible)
                    myview.setTriangleList(trilistUndo, viewscale, preservePaperPlacement = myview.isPaperPlacementVisible)
                    myview.resetViewToLastTapTriangle()
                }
                routeUndo?.let {
                    rosenname = it
                    findViewById<EditText>(R.id.rosenname).setText(it)
                }
                routeUndo = null
                refreshPaperPlacementIfVisible()
                previewUndo = null
                dedlistUndo = null
                docUndo = null

                trilistUndo.trilist.clear()

                bindingMain.fabTable.fabUndo.backgroundTintList = getColorStateList(R.color.colorPrimary)
                editorResetBy(getList(deductionMode))
                setTitles()
            }
        }

        setCommonFabListener(fab_fillcolor) {
            if(!deductionMode){
                trianglelist.get(myview.trianglelist.selectedNumber)

                colorindex ++
                if(colorindex == resColors.size) colorindex = 0
                bindingMain.fabTable.fabFillcolor.backgroundTintList = getColorStateList(resColors[colorindex])

                trianglelist.get(myview.trianglelist.selectedNumber).mycolor = colorindex

                myview.setFillColor(colorindex, trianglelist.selectedNumber)
                refreshPaperPlacementIfVisible()
            }
        }

        setCommonFabListener(fab_texplus) {
            if (myview.isPaperPlacementVisible) stepPaperTextSize(increase = true)
            else stepEditorTextSize(increase = true)
        }

        setCommonFabListener(fab_texminus) {
            if (myview.isPaperPlacementVisible) stepPaperTextSize(increase = false)
            else stepEditorTextSize(increase = false)
        }

        setCommonFabListener(fab_rot_l) {
            fabRotate(5f, true )
        }

        setCommonFabListener(fab_rot_r) {
            fabRotate(-5f, true )
        }

        setCommonFabListener(fab_numreverse){
            trilistUndo = trianglelist.clone()
            if (deductionMode) dedlistUndo = myDeductionList.clone()
            mainViewModel.setMember( deductionMode, trianglelist, myDeductionList )

            whenTriDed({
                if( BuildConfig.DEBUG ){
                    trianglelist = mainViewModel.fabReverse() as TriangleList
                    setFabColor(fab_undo, R.color.colorLime)
                    setListAndResetView( { myview.toLastTapTriangle() } )
                }
            }, {
                myDeductionList = mainViewModel.fabReverse() as DeductionList
                setFabColor(fab_undo, R.color.colorLime)
                setListAndResetView( { myview.invalidate() } )
            })
        }

        //ここからはビュー操作用とファイルシェア用のFAB、図形を書き換えないのでオートセーブの対象外
        setCommonFabListener(fab_setB,false) {
            if (selectedMixed() != null) return@setCommonFabListener entryOnSelected(1)
            myview.trianglelist.isDoubleTap = false
            autoConnection(1)
            findViewById<EditText>(R.id.editLengthB1).requestFocus()
        }

        setCommonFabListener(fab_setC,false) {
            if (selectedMixed() != null) return@setCommonFabListener entryOnSelected(2)
            myview.trianglelist.isDoubleTap = false
            autoConnection(2)
            findViewById<EditText>(R.id.editLengthB1).requestFocus()
        }

        setCommonFabListener(fab_deduction,false) {
            deleteFlag = 0
            fab_minus.backgroundTintList = getColorStateList(R.color.colorAccent)
            flipDeductionMode()
            colorMovementFabs()
        }

        setCommonFabListener(fab_resetView,false) {
            try{
                if(!deductionMode) myview.resetViewToLastTapTriangle()
                else if( myDeductionList.size() > 0 )  myview.resetViewToCurrentDeduction()

            } catch ( e: NullPointerException ){
                Toast.makeText(this, "List is NUll.", Toast.LENGTH_LONG).show()
            }
        }

        setCommonFabListener(fab_up,false) {
            moveSelection(-1)
            if( deductionMode && myDeductionList.size() > 0 ){
                myview.myDeductionList.current = myDeductionList.current
                myview.resetViewToCurrentDeduction()
            }
            colorMovementFabs()
            setTitles()
        }

        setCommonFabListener(fab_down,false) {
            moveSelection(1)
            if( deductionMode && myDeductionList.size() > 0 ){
                myview.myDeductionList.current = myDeductionList.current
                myview.resetViewToCurrentDeduction()
            }
            colorMovementFabs()
            setTitles()
        }

        setCommonFabListener(fab_debug,false) {
            if(!myview.isAreaOff_){
                myview.isAreaOff_ = true
                myview.isDebug_ = false
                fab_debug.backgroundTintList = getColorStateList(R.color.colorAccent)
            }
            else{
                myview.isAreaOff_ = false
                myview.isDebug_ = true
                fab_debug.backgroundTintList = getColorStateList(R.color.colorLime)
            }

            myview.invalidate()
        }

        setCommonFabListener(fab_testbasic,false) {
            findViewById<TextView>(R.id.editLengthB1).text = "" // reset
            fabReplace(InputParameter("", "", 1, 7f, 7f, 7f, 0, 0) )
            findViewById<TextView>(R.id.editLengthB1).text = 0.6f.toString()//"6f" // add
            fabReplace(InputParameter("", "", 2, 7f, 6f, 6f, 1, 2) )

            findViewById<TextView>(R.id.editLengthA1).text = 0.23f.toString()//"0.23f" // add
            deductionMode = true
            fabReplace(
                InputParameter(
                    "仕切弁", "Circle", 1, 0.23f, 0f, 0f, 1, 0,
                    PointXY(1f, 0f),
                    PointXY(
                        0f,
                        0f
                    )
                )
            )
            deductionMode = false

            Toast.makeText(this, "Basic Senario Test Done.", Toast.LENGTH_SHORT).show()
        }

        setCommonFabListener(fab_output,false) {
            openPaperOutput()
        }
        if (BuildConfig.DEBUG) fab_output.setOnLongClickListener {
            showPaperPlacementInEditor()
            true
        }
        bindingMain.fabTable.fabXlsx.setOnClickListener { viewXlsx() }
        bindingMain.fabTable.fabCamera.setOnClickListener { openPhotoImport() }
        showExperimentalEntrances()
    }

    private fun whenTriDed(methodFalse:() -> Unit, methodTrue:() -> Unit ){
        when( deductionMode ){
            false -> methodFalse()
            true -> methodTrue()
        }
    }
    private fun setListByDedMode( moveCenter: Boolean = true ){
        val keepPaper = myview.isPaperPlacementVisible
        whenTriDed({
            myview.setTriangleList( trianglelist, viewscale, moveCenter, preservePaperPlacement = keepPaper )
        },{
            myview.setDeductionList(myDeductionList, viewscale, preservePaperPlacement = keepPaper)
        })
        refreshPaperPlacementIfVisible()
    }
    private fun setListAndResetView(resetViewMethod:() -> Unit, moveCenter: Boolean = true ) {
        editorResetBy(getList(deductionMode))
        setListByDedMode( moveCenter )
        resetViewMethod()
    }

    fun setDeductionlist(){
        myview.setDeductionList(myDeductionList, viewscale, preservePaperPlacement = myview.isPaperPlacementVisible)
        refreshPaperPlacementIfVisible()
    }

    fun setTrianglelist(){
        myview.setTriangleList(trianglelist, viewscale, false, preservePaperPlacement = myview.isPaperPlacementVisible)
        refreshPaperPlacementIfVisible()
    }

    fun flagDeduction(){
        val deduction = myDeductionList.get(parameter.number)
        parameter.pointflag = myview.pressedInModel.clone()
        parameter.point = deduction.point
        if(validDeduction(parameter)) {// あまり遠い時はスルー
            myDeductionList.replace(parameter)
            setDeductionlist()
        }
    }

    fun flagTriangle(){
        val triangle = trianglelist.get(parameter.number)
        val tappoint = myview.pressedInModel.scale(PointXY(0f, 0f), 1.0 / viewscale, -1.0 / viewscale)
        triangle.setPointNumber( tappoint, true )
        setTrianglelist()
    }

    fun fabFlag(){
        parameter = myEditor.readLineTo(parameter, editorLine2)

        if(deductionMode) flagDeduction()
        else flagTriangle()

        myview.invalidate()
    }

    /** 検証用: 共有ファイルの生成経路を androidTest から叩く (makeShareUris は private) */
    @androidx.annotation.VisibleForTesting
    fun makeShareUrisForTest(fileNames: List<String>) {
        withShareUris(fileNames, currentDoc.textSizeMm ?: appDxfTextSizeMm()) {}
    }

    /** 計測用: 現在のリスト回転角。androidTest から読む (モデルは private のため) */
    @androidx.annotation.VisibleForTesting
    fun currentListAngleForTest(): Float = trianglelist.angle

    /**
     * 回転。FAB からも MyView のピンチ (MyView.kt:227) からも呼ばれる。
     * ピンチは setCommonFabListener を通らないので、保存要求はここで出す。
     */
    fun fabRotate(degrees: Float, bSeparateFreeMode: Boolean, isRotateDedBoxShape: Boolean = true, isGesture: Boolean = false ){
        requestAutosave()
        if(!deductionMode) {
            val previousAngle = trianglelist.angle
            val previous = if (bSeparateFreeMode) trianglelist.trilist.map { it to it.angle } else emptyList()
            val seats = if (bSeparateFreeMode) trianglesUnderDeductions() else emptyList()
            trianglelist.rotate(PointXY(0f, 0f), degrees, trianglelist.lastTapNumber, bSeparateFreeMode )
            if (!bSeparateFreeMode || trianglelist.angle != previousAngle) myDeductionList.rotate(PointXY(0f, 0f), -degrees )
            else {
                // 離した図形だけを回した時は、回った図形に乗っている控除だけを一緒に回す
                val turned = previous.filter { (triangle, angle) -> triangle.angle != angle }.map { it.first }
                for ((deduction, triangle) in seats) if (turned.any { it === triangle }) deduction.rotate(PointXY(0f, 0f), -degrees.toDouble())
            }
            val preservePaper = !bSeparateFreeMode || trianglelist.angle != previousAngle
            if (preservePaper) myview.rotatePaperPlacement(degrees)
            myview.setTriangleList(
                trianglelist, viewscale, moveCenter = false, isArrange = !isGesture,
                preservePaperPlacement = preservePaper,
            )
            myview.setDeductionList(myDeductionList, viewscale, preservePaperPlacement = preservePaper)
            myview.invalidate()//resetViewToLSTP()
        }
        // ded rotate
        else {
            if( !isRotateDedBoxShape ) return
            val current_deduction_number = myview.myDeductionList.lastTapIndex_+1
            val current_deduction = myDeductionList.get(current_deduction_number)
            current_deduction.rotateShape( current_deduction.point, (-degrees).toDouble() )
            myview.setDeductionList(myDeductionList, viewscale, preservePaperPlacement = myview.isPaperPlacementVisible)
            refreshPaperPlacementIfVisible()
            myview.invalidate()
        }
    }

    /** 控除ごとの、乗っている三角形。台形やその先に乗っていれば、つながる元の一覧の三角形。無ければ null。 */
    private fun trianglesUnderDeductions(): List<Pair<Deduction, Triangle?>> {
        val figures = trianglelist.trilist + mixedShapes().all
        return myDeductionList.dedlist_.map { deduction ->
            var shape = figures.under(deduction.placeInModel(viewscale))
            while (shape != null && trianglelist.trilist.none { it === shape }) shape = shape.node.a
            deduction to shape as? Triangle
        }
    }

    /** 三角形を足す・直す。動いた図形に乗っている控除も、辺 A からの場所と向きを保って一緒に動かす。 */
    private fun carryingDeductions(edit: () -> Boolean): Boolean {
        fun figures() = trianglelist.trilist + mixedShapes().all
        fun frame(shape: CycleShape) = shape.getLine(0).let { it.left.clone() to it.left.calcAngleWithXAxis(it.right) }
        val before = figures()
        val frames = before.map(::frame)
        val seats = myDeductionList.dedlist_.map { d -> before.indexOfFirst { it.containsPoint(d.placeInModel(viewscale)) } }
        val listed = trianglelist.size()
        if (!edit()) return false
        if (seats.all { it < 0 }) return true
        val now = figures()
        val mixedShift = trianglelist.size() - listed
        val kept = myDeductionList.clone()
        var moved = false
        for ((deduction, seat) in myDeductionList.dedlist_.zip(seats)) {
            if (seat < 0) continue
            val (from, angle) = frames[seat]
            // 一覧の外の図形は毎回組み直すので、並びで対応を取る
            val shape = if (seat < listed) before[seat] else now[seat + mixedShift]
            val (to, newAngle) = frame(shape)
            if (from.lengthTo(to) < 1e-4 && abs(newAngle - angle) < 1e-3) continue
            fun view(p: PointXY) = PointXY(p.x * viewscale, -p.y * viewscale)
            deduction.rotate(view(from), angle - newAngle)
            deduction.move(view(to) - view(from))
            moved = true
        }
        if (moved) {
            dedlistUndo = kept
            setDeductionlist()
        }
        return true
    }

    /** 回転は控えを取らない。[target] へ戻る時に、向きが違う分だけ控除も一緒に戻す (離した図形は自分の分だけ)。 */
    private fun turnDeductionsBackTo(target: TriangleList) {
        val whole = trianglelist.angle - target.angle
        for ((deduction, now) in trianglesUnderDeductions()) {
            val before = now?.let { target.trilist.getOrNull(trianglelist.trilist.indexOf(it)) }
            val own = if (now != null && before != null) now.angleInLocal_ - before.angleInLocal_ else whole
            deduction.rotate(PointXY(0f, 0f), own.toDouble())
        }
    }

    data class InputLines(val add:InputParameter, val edit:InputParameter)
    data class StrAddLine( val a:String, val b:String, val c:String )

    fun getStrAddLineFromActivity(activity: Activity): StrAddLine {
        return StrAddLine(
            a = activity.findViewById<TextView>(R.id.editLengthA1).text.toString(),
            b = activity.findViewById<TextView>(R.id.editLengthB1).text.toString(),
            c = activity.findViewById<TextView>(R.id.editLengthC1).text.toString()
        )
    }

    fun fabReplace(forceParameter: InputParameter? = null ){
        if (forceParameter == null && replaceMixed()) return
        trilistSaving(trianglelist)
        val editmode = deductionMode
        if (!editmode && forceParameter == null) {
            val typed = getStrAddLineFromActivity(this).b.isNotEmpty()
            val side = findViewById<Spinner>(if (typed) R.id.editParentConnect1 else R.id.editParentConnect2).selectedItemPosition
            if (side == MixedEdit.CODE_D) return showToast(getString(R.string.entry_bad_side)) // 三角形に D 辺は無い
        }
        CrashDiagnostics.log("fabReplace: editmode=$editmode, triSize=${trianglelist.size()}, dedSize=${myDeductionList.size()}")

        val inputLines = preloadInputLines( forceParameter )

        // 使用するActivityまたはFragmentに適した参照を渡す
        val strAddLine = getStrAddLineFromActivity(this)  // この`this`はActivityのインスタンスを指す

        val shouldFinalize = when(editmode){
            false -> {
                processTriEditMode( strAddLine.b, strAddLine.c, inputLines.add, inputLines.edit )
                true
            }
            true  -> processDedEditMode( strAddLine.a, inputLines.add, inputLines.edit )
        }

        if (shouldFinalize) finalizeReplace()
    }

    fun preloadInputLines( forceParameter: InputParameter? = null ):InputLines {
        if(forceParameter != null) return InputLines( forceParameter, forceParameter)

        val inputLineAdd  = InputParameter()
        val inputLineEdit = InputParameter()
        myEditor.readLineTo(inputLineAdd, editorline1)
        myEditor.readLineTo(inputLineEdit, editorLine2)

        return InputLines( inputLineAdd, inputLineEdit )
    }

    fun finalizeReplace(){
        // 三角形モードでは setListAndResetView が配置する。
        if (deductionMode) myview.setTriangleList(trianglelist, viewscale, preservePaperPlacement = myview.isPaperPlacementVisible)
        setListAndResetView( { whenTriDed( {myview.resetView(myview.toLastTapTriangle())}, {myview.invalidate()} ) } )
        setTitles()

        myview.trianglelist.isDoubleTap = false
        myview.trianglelist.lastTapSide = 0
        logFabController()
    }

    private fun processTriEditMode(strAddLineB: String, strAddLineC: String, inputLineAdd: InputParameter, inputLineEdit: InputParameter) {
        when {
            strAddLineB.isEmpty() -> { // Edit attempt
                if (trianglelist.size() == 0) {
                    showToast("Cannot edit: The list is empty. Add a triangle first.")
                    return // Exit early
                }
                val done = carryingDeductions {
                    resetTrianglesBy(inputLineEdit).also {
                        if (it && currentDoc.hasRectangles) currentDoc = MixedEdit.followParents(figureDoc(), trianglelist)
                    }
                }
                if (!done) return
                showToast("Rewrite Triangle")
            }
            strAddLineC.isEmpty() -> return
            else -> {
                val wasInitial = trianglelist.size() == 1
                if (!carryingDeductions { addTriangleBy(inputLineAdd) }) return
                if (wasInitial) {
                    myview.stopEdgePulse()
                    showToast(getString(R.string.triangle_added))
                    prefSetting.edit { putBoolean("has_added_first_triangle", true) }
                } else {
                    showToast(getString(R.string.triangle_added))
                }
            }
        }
    }

    private fun processDedEditMode(strTopA: String, readedFirst: InputParameter, readedSecond: InputParameter ): Boolean {
        val succeeded = when {
            strTopA.isEmpty() -> {
                val updated = resetDeductionsBy(readedSecond)
                if (updated) {
                    showToast("Rewrite Deduction")
                    logDeductionPoint(readedSecond.number)
                }
                updated
            }
            else -> {
                if (validDeduction(readedFirst) && myview.pressedInModel == PointXY(0f, 0f)) {
                    showToast(getString(R.string.deduction_tap_position_first))
                    false
                } else {
                    val added = addDeductionBy(readedFirst)
                    if (added) {
                        showToast("Add Deduction")
                        logDeductionPoint(readedFirst.number)
                    }
                    added
                }
            }
        }
        if (succeeded) {
            findViewById<EditText>(R.id.editName1).requestFocus()
        }
        return succeeded
    }

    private fun logDeductionPoint(number: Int) {
        val point = myview.myDeductionList[number].point
        println("Deduction point: $point")  // ここで何らかのログ出力や処理を行う
    }

    private fun moveTrilist(){
        myview.getTriangleList().changeSelectedNumber(trianglelist.retrieveCurrent())
        myview.trianglelist.lastTapNumber = trianglelist.retrieveCurrent()
        trianglelist.lastTapNumber = trianglelist.retrieveCurrent()
        myview.resetViewToLastTapTriangle()
    }

    private fun colorMovementFabs() : Int{

        colorFabs()

        val mixed = if (deductionMode) MixedShapes.EMPTY else mixedShapes()
        val listMax: Int = getList(deductionMode).size() + mixed.size
        val listMin = 1
        val current: Int = selectedMixed(mixed)?.mynumber ?: getList(deductionMode).retrieveCurrent()
        var counter = 0

        if(listMax > current) {
            colorFab( fab_down, R.color.colorSky )
            counter++
        }
        else colorFab( fab_down, R.color.colorAccent)

        if(listMin < current){
            colorFab( fab_up, R.color.colorSky )
            counter += 2
        }
        else colorFab( fab_up, R.color.colorAccent)

        return counter
    }

    fun colorFabs(){
        colorFab(fab_replace, R.color.colorLime)
        colorFab(fab_resetView, R.color.colorSky)
        colorFab(fab_fillcolor, resColors[colorindex])
        colorFab(fab_output, R.color.colorLime)
    }

    fun colorFab( fab:FloatingActionButton, color:Int ){
        fab.backgroundTintList = getColorStateList(color)
    }

    // Params インスタンスの中身をログに出力する関数
    private fun logParams(params: InputParameter, tag: String = "ParamsLog") {
        val paramsContents = with(params) {
            """
        |name: $name
        |type: $type
        |n: $number
        |a: $a
        |b: $b
        |c: $c
        |pn: $pn
        |pl: $pl
        |pt: (${point.x}, ${point.y})
        |pts: (${pointflag.x}, ${pointflag.y})
        """.trimMargin()
        }
        Log.d(tag, paramsContents)
    }

    private fun addDeductionBy(params: InputParameter) : Boolean {
        if (!validDeduction(params)) {
            Log.d( "Deduction", "invalid parameters" )
            logParams(params, "add Dedution")
            return false
        }

        val ded = flagDeduction(params)
        if( ded == null ) return false
        myDeductionList.add( ded.clone() )

        myview.setDeductionList(myDeductionList, viewscale, preservePaperPlacement = myview.isPaperPlacementVisible)
        refreshPaperPlacementIfVisible()
        lastParams = params

        logFabController()
        return true

    }

    private fun flagDeduction(params: InputParameter, at: PointXY = myview.pressedInModel): Deduction?{//Params {
        params.point = at.clone()
        if (params.point == PointXY(0f, 0f)) return null

        //形状の自動判定
        if( params.b > 0f ) params.type = "Box"
        else params.type = "Circle"

        // 乗っている図形。台形と、台形から先の三角形も見る
        val parent = (trianglelist.trilist + mixedShapes().all).under(Deduction(params).placeInModel(viewscale))
        params.pn = parent?.mynumber ?: 0

        val ded = Deduction(params)
        if (parent != null) ded.flagOn(parent, viewscale) else ded.flagOutside(viewscale)

        return ded
        //return params
    }

    private fun resetDeductionsBy(params: InputParameter): Boolean {
        if (!validDeduction(params)) {
            Log.d("Deduction", "invalid parameters")
            logParams(params, "reset Dedution")
            return false
        }

        if (myDeductionList.size() > 0 && params.number !in 1..myDeductionList.size()) return false // 番号は 1 から
        val now = myDeductionList.dedlist_.getOrNull(params.number - 1)
        val tap = myview.pressedInModel
        // 図面を触っていない時と、選ぶために旗を触った時は、場所を変えない
        val stays = now != null && (tap == PointXY(0f, 0f) ||
            (tap.nearBy(now.pointFlag, 0.5 * viewscale) && !tap.nearBy(now.point, now.lengthX * viewscale.toDouble())))
        val ded = flagDeduction(params, if (stays) now!!.point else tap)
        //flagDeductionでnullが返ってくる可能性を考慮
        if (ded == null) {
            Log.w("resetDeductionsBy", "flagDeduction returned null. Cannot proceed.")
            return false
        }

        // リストが空の場合、新しい要素を追加する
        if (myDeductionList.dedlist_.isEmpty()) {
            Log.d("resetDeductionsBy", "myDeductionList is empty. Adding new deduction.")
            myDeductionList.add(ded)
        } else {
            if (stays) {
                ded.pointFlag = now!!.pointFlag.clone()
                ded.shapeAngle = now.shapeAngle
            }
            myDeductionList.replace(params.number, ded)
        }
        return true
    }

    private fun setFabColor(fab: FloatingActionButton, colorIndex: Int ){
        fab.backgroundTintList = getColorStateList( colorIndex )
    }

    private fun trilistSaving( from: TriangleList){
        trilistUndo = from.clone()
    }
    private fun createNewTriangle(params: InputParameter, parentTri: Triangle): Triangle {
        val newTri = Triangle(
            parentTri,
            params
        )
        newTri.mynumber = params.number
        return newTri
    }

    private fun trilistAdd(params: InputParameter, triList: TriangleList){
        val parent = triList.getBy(params.pn)
        val newTri = createNewTriangle( params, parent )
        newTri.angleInLocal_ = parent.angleInLocal_ // 離して置く図形は自分の値で向きを読み直す
        triList.add(newTri, true)
        triList.lastTapNumber = triList.size()
    }
    private fun setUI(){
        setFabColor( fab_undo, R.color.colorLime )
        findViewById<EditText>(R.id.editLengthA1).requestFocus()
    }

    private fun addTriangleBy(params: InputParameter) : Boolean {
        val addParams = params.copy(number = trianglelist.size() + 1)
        if ( isParamsValid( addParams ) ) {

            trilistSaving( trianglelist )
            trilistAdd( addParams, trianglelist )
            setUI()

            return true
        }
        return false
    }

    private fun resetTrianglesBy(params: InputParameter) : Boolean {

        if (trianglelist.size() == 0) {
            showToast("Cannot edit: The list is empty. Add a triangle first.")
            return false
        }
        if (params.number <= 0 || params.number > trianglelist.size()) {
            showToast("Cannot edit: Invalid triangle number ${params.number}.")
            return false
        }
        return if (isParamsValid(params)){
            trilistUndo = trianglelist.clone()
            fab_undo.backgroundTintList = getColorStateList(R.color.colorLime)

            //if( dParams.n == 1 ) myTriangleList.resetTriangle( dParams.n, Triangle( dParams, myTriangleList.myAngle ) )
            //else
            trianglelist.resetFromParam(params)
        } // if valid triangle
        else false
    }

    //endregion

    //region TapEvent

    fun getTriangleParameter(sideindex: Int): InputParameter{
        val triangle: Triangle = trianglelist.get(parameter.pn)
        return InputParameter(
            parameter.name,
            "",
            trianglelist.size() + 1,
            triangle.getLengthByIndex(sideindex),
            parameter.b,
            parameter.c,
            triangle.mynumber,
            sideindex,
            PointXY(0f, 0f),
            PointXY(0f, 0f)
        )
    }

    fun isDoubleTap(): Boolean{
        return myview.trianglelist.isDoubleTap
    }

    fun connectTriangle(sideindex: Int ){
        myview.stopEdgePulse()
        var focusTo = editorline1_lengthB

        if( isDoubleTap() ){
            if(sideindex == 1) focusTo = editorline2_lengthB
            if(sideindex == 2) focusTo = editorline2_lengthC
        }

        myEditor.lineRewrite( getTriangleParameter(sideindex), editorline1 )

        if(myview.trianglelist.lastTapSide != -1){
            val numToLetterMap = mapOf(
                1 to "B",
                2 to "C"
                // 他の数値と文字の対応を追加可能
            )
            val targetLetter = numToLetterMap[sideindex] ?: ""
            if (isDoubleTap()) {
                showToast("Edit - length $targetLetter")
            }
            myview.trianglelist.isDoubleTap = true

            focusTo.requestFocus()
            focusTo.setSelection(focusTo.text.length)
            val inputMethodManager: InputMethodManager =
                getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            inputMethodManager.showSoftInput(focusTo, 0)

        }
        myview.resetViewToLastTapTriangle()
    }

    fun connectDeduction(sideindex: Int){
        setFabSetBC(sideindex)
        myEditor.lineRewrite( setupDedParameter(sideindex), editorline1 )
    }

    fun setupDedParameter(sideindex: Int): InputParameter{
        return InputParameter(
            parameter.name,
            "",
            myDeductionList.size() + 1,
            parameter.a,
            parameter.b,
            parameter.c,
            parameter.pn,
            sideindex,
            PointXY(
                0f,
                0f
            )
        )
    }

    fun setTriListNumber(){
        if( myview.trianglelist.lastTapNumber < 1 ) myview.trianglelist.lastTapNumber = myview.trianglelist.size()
    }

    private fun autoConnection(sideindex: Int){
        setTriListNumber()
        myview.trianglelist.lastTapSide = sideindex
        parameter = myEditor.readLineTo(parameter, editorline1) //keep them

        if(!deductionMode)
            connectTriangle(sideindex)
        else
            connectDeduction(sideindex)
    }

    private fun setFabSetBC(i: Int){
        if(i == 1) {
            fab_setB.backgroundTintList = getColorStateList(R.color.colorAccent)

        }
    }

    fun getDedTapIndex():Int {
        myview.myDeductionList.setScale(myview.myScale)
        return myview.myDeductionList.getTapIndex(myview.pressedInModel)
    }

    fun targetInDedmode(zoomsize: Float){
        val trilistV = myview.trianglelist

        if ( getDedTapIndex() > -1 ) {
            val tapNumber = myview.myDeductionList.lastTapIndex_+1

            myEditor.scroll(
                tapNumber - myDeductionList.current,
                getList(deductionMode), editorLine2, myELThird
            )
        }

        if (myview.isPaperPlacementVisible) return

        // 三角形番号が押されたときはセンタリング
        val RANGE = 0.4f / zoomsize
        trilistV.getTapNumber(getPressedInModel(), RANGE )
        if ( trilistV.lastTapNumber != 0 ){
            handleTriangleTap(trilistV, myEditor, trianglelist)
            if( trilistV.lastTapSide == 3 ) myview.resetViewToLastTapTriangle()
        }
    }

    fun getShadowTap(pressedpoint: PointXY, range: Float):Int { return myview.shadowTri_.getTapLength(pressedpoint, range ) }
    fun getPressedInModel(): PointXY { return myview.pressedInModel.scale(
        PointXY(
            0f,
            0f
        ), 1.0, -1.0) }

    fun shadowTapMode(zoomsize: Float): Boolean {
        val list = myview.trianglelist
        if (!list.isDoubleTap || list.lastTapNumber < 1 || list.lastTapSide !in 1..2) return false
        val RANGE = 0.8f / zoomsize
        val shadowTapside = getShadowTap(getPressedInModel(), RANGE)

        when (shadowTapside) {
            1 -> {
                findViewById<EditText>(R.id.editLengthB1).requestFocus() // EditTextB1にフォーカスを設定
                return true // trueを返して関数から抜ける
            }
            2 -> {
                findViewById<EditText>(R.id.editLengthC1).requestFocus() // EditTextC1にフォーカスを設定
                return true // trueを返して関数から抜ける
            }
        }

        return false // 何もアクションが起こらなかった場合はfalseを返す
    }

    private var previousTapMissed = false

    // 寸法・番号の既存判定を優先し、外れたときだけ画面上で最も近い辺を探す。
    private fun nearestEdge(p: PointXY): Pair<Int, Int>? {
        val list = myview.trianglelist
        val radius = 10.0 * resources.displayMetrics.density / myview.zoomSize
        var best = radius * radius
        var result: Pair<Int, Int>? = null
        fun consider(number: Int, side: Int, a: PointXY, b: PointXY) {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val length2 = dx * dx + dy * dy
            if (length2 == 0.0) return
            val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / length2).coerceIn(0.0, 1.0)
            val x = p.x - a.x - t * dx
            val y = p.y - a.y - t * dy
            val distance2 = x * x + y * y
            if (distance2 < best) {
                best = distance2
                result = number to side
            }
        }
        for (number in 1..list.size()) {
            val tri = list.get(number)
            consider(number, 0, tri.pointCA, tri.pointAB)
            consider(number, 1, tri.pointAB, tri.pointBC)
            consider(number, 2, tri.pointBC, tri.pointCA)
        }
        return result
    }

    fun getTriTapNumber(zoomsize: Float):Int {
        val TAPRANGE= myview.textSize / zoomsize * 0.02f
        val list = myview.trianglelist
        val previousNumber = list.lastTapNumber
        val previousSide = list.lastTapSide
        val point = getPressedInModel()
        val paperHit = myview.paperNumberAt(point)
        val hit = if (paperHit != null && paperHit > list.size() && !myview.mixedShapes.isEmpty) {
            previousTapMissed = true
            return 0
        } else if (paperHit != null) {
            list.lastTapSide = 3
            list.lastTapNumber = paperHit
            paperHit
        } else if (myview.isPaperPlacementVisible) {
            0
        } else list.getTapNumber(point, TAPRANGE)
        if (!myview.isPaperPlacementVisible && (hit == 0 || list.lastTapSide < 0)) {
            list.lastTapSide = -1
            nearestEdge(point)?.let { (number, side) ->
                list.lastTapNumber = number
                list.lastTapSide = side
            }
        }
        if (list.lastTapNumber > 0 && list.lastTapSide >= 0) {
            list.isDoubleTap = !previousTapMissed && previousNumber == list.lastTapNumber &&
                previousSide == list.lastTapSide
            previousTapMissed = false
            return list.lastTapNumber
        }

        // 空振りでは編集対象が変わらない。ズーム終了時のモデル再読込まで
        // 画面だけ選択が消えるのを防ぎ、タップ処理自体はここで打ち切る。
        list.lastTapNumber = previousNumber
        list.lastTapSide = previousSide
        list.isDoubleTap = false
        previousTapMissed = true
        return 0
    }

    fun targetInTriMode(zoomsize: Float){
        if(shadowTapMode(zoomsize)) return

        val trilistV = myview.trianglelist

        val inputMethodManager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        updateElStrings()
        myview.setWatchedStrings(elsa1,elsb1,elsc1,elsa2,elsb2,elsc2)

        // タップされた三角形がある場合の処理を行う
        if (getTriTapNumber(zoomsize) == 0) {
            tapMixed()
        } else {
            if (mixedNumber != 0) {
                mixedNumber = 0
                entryKind = null
                editorResetBy(trianglelist)
            }
            handleTriangleTap(trilistV, myEditor, trianglelist, true ) // タップされた三角形の基本処理を行う
            setTriangleDetails(trianglelist) // タップされた三角形の詳細設定を行う
            setEditTextContent(trianglelist) // EditTextに三角形情報をセットする

            // タップされた辺に応じた処理を行う
            when (myview.trianglelist.lastTapSide) {
                0 -> handleSideZero(inputMethodManager) // 辺0がタップされたときの処理
                1, 2 -> autoConnection(myview.trianglelist.lastTapSide) // 辺1または2がタップされたときの自動接続処理
                3 -> myview.resetViewToLastTapTriangle() // 辺3がタップされたときのビューをリセットする処理
            }
        }
    }

    fun setTargetEditText(zoomsize: Float)
    {
        if(deductionMode)targetInDedmode(zoomsize)
        else targetInTriMode(zoomsize)

        Log.d("SetTarget", "Tap Triangle is : " + myview.trianglelist.lastTapNumber + ", side is :" + myview.trianglelist.lastTapSide )
        logListCurrent()
    }

    // タップされた三角形に関連する基本処理を行う関数
    fun handleTriangleTap(trilistV: TriangleList, myEditor: EditorTable, myTriangleList: TriangleList, isEditorScroll: Boolean = false ) {
        if( isEditorScroll ) myEditor.scroll(trilistV.lastTapNumber - trilistV.selectedNumber, myTriangleList, editorLine2, myELThird) // スクロールしてタップされた三角形を表示
        trilistV.selectedNumber = trilistV.lastTapNumber // 現在の三角形を更新
        myTriangleList.changeSelectedNumber(myview.trianglelist.lastTapNumber) // myTriangleListの現在の三角形を更新
        myTriangleList.lastTapNumber = myview.trianglelist.lastTapNumber // 最後にタップされた三角形の番号を更新
        myTriangleList.lastTapSide = myview.trianglelist.lastTapSide // 最後にタップされた三角形の辺を更新
    }

    // タップされた三角形の詳細設定を行う関数
    fun setTriangleDetails(myTriangleList: TriangleList) {
        colorindex = myTriangleList.get(myTriangleList.lastTapNumber).mycolor // タップされた三角形の色を取得
        colorMovementFabs() // 色の設定を更新
        setTitles() // タイトルを設定
    }

    // EditTextに三角形情報をセットする関数
    fun setEditTextContent(myTriangleList: TriangleList) {
        findViewById<EditText>(R.id.editParentNumber1).setText(myTriangleList.lastTapNumber.toString()) // 最後にタップされた三角形の番号を設定
        findViewById<EditText>(R.id.editNumber1).setText(myTriangleList.size().toString()) // 三角形リストのサイズを設定
    }

    // 辺0がタップされたときの処理を行う関数
    fun handleSideZero(inputMethodManager: InputMethodManager) {
        val editLengthA2 = findViewById<EditText>(R.id.editLengthA2) // 辺Aの長さを編集するEditTextを取得
        editLengthA2.requestFocus() // フォーカスを設定
        editLengthA2.setSelection(editLengthA2.text.length) // EditTextのテキストを選択状態にする
        inputMethodManager.showSoftInput(editLengthA2, 0) // ソフトキーボードを表示
        myview.resetViewToLastTapTriangle()
    }
//endregion





    //region File Saving
    class CreateDocumentWithType : ActivityResultContract<Pair<String, String>, Uri?>() {
        override fun createIntent(context: Context, input: Pair<String, String>): Intent {
            // input ペアから MIME タイプとファイル名を取得
            val (mimeType, fileName) = input
            return Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = mimeType  // 動的に指定された MIME タイプを設定
                putExtra(Intent.EXTRA_TITLE, fileName)  // ファイル名を設定
            }
        }

        override fun parseResult(resultCode: Int, intent: Intent?): Uri? {
            if (resultCode == Activity.RESULT_OK) {
                return intent?.data
            }
            return null
        }
    }


    private var pendingSaveAfterRestore: Pair<Uri, String>? = null

    // ActivityResultLauncher の定義
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        session.textSize = myview.textSize
        outState.putString("pendingReplacement", pendingReplacement)
        outState.putString("replaceQuestion", replaceQuestion?.first ?: questionToRepeat ?: replacementBeingSaved)
        outState.putStringArray("header", arrayOf(koujiname, rosenname, gyousyaname, zumennum))
        if (fileType != "notyet") {
            outState.putString("pendingDrawingFormat", fileType)
            outState.putString("exportFilename", filename)
            outState.putFloat("exportDxfTextSizeMm", pendingDxfTextSizeMm ?: 0f)
            outState.putInt("exportDxfStartNumber", drawingStartNumber)
            outState.putBoolean("exportDxfReverse", isNumberReverse)
        }
    }

    private val saveContent = registerForActivityResult(CreateDocumentWithType()) { uri: Uri? ->
        if (uri == null) {
            pendingSaves.clear()
            pendingReplacement = null
            setTitles()
            return@registerForActivityResult
        }
        val format = fileType
        if (!session.isRestored) {
            pendingSaveAfterRestore = uri to format
            return@registerForActivityResult
        }
        saveToUri(uri, format)
    }

    private fun openUriForWrite(uri: Uri): OutputStream? =
        if (uri.scheme == "file") java.io.FileOutputStream(File(requireNotNull(uri.path)))
        else contentResolver.openOutputStream(uri, "wt")

    private fun readUriBytes(uri: Uri): ByteArray? = try {
        if (uri.scheme == "file") File(requireNotNull(uri.path)).takeIf { it.isFile && it.length() > 0L }?.readBytes()
        else contentResolver.openInputStream(uri)?.use { it.readBytes() }
    } catch (_: Exception) {
        null
    }

    private fun deleteUri(uri: Uri) {
        if (uri.scheme == "file") {
            File(requireNotNull(uri.path)).delete()
        } else if (!android.provider.DocumentsContract.deleteDocument(contentResolver, uri)) {
            Log.w("DrawingExport", "Provider declined to delete incomplete file")
        }
    }

    private fun saveToUri(uri: Uri, format: String) {
        // 永続権限を渡さない提供元もあるため、取得できなくても一時権限で保存を続行する。
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        prefSetting.edit {
            putString("uri", uri.toString())
        }

        val textSizeMm = pendingDxfTextSizeMm ?: currentDoc.textSizeMm ?: appDxfTextSizeMm()
        val csv = if (format == "CSV") csvFileBytes() else null
        // 置き換えはこの保存だけに付ける。残しておくと、後の別の保存で図面が入れ替わる
        val replacement = pendingReplacement
        pendingReplacement = null
        replacementBeingSaved = replacement
        lifecycleScope.launch {
            val written = exportFormat(
                format = format,
                textSizeMm = textSizeMm,
                open = { openUriForWrite(uri) },
                deleteOnFailure = { deleteUri(uri) },
                readExisting = { readUriBytes(uri) },
                restore = { backup ->
                    val out = openUriForWrite(uri) ?: throw IOException("openOutputStream returned null")
                    out.use {
                        it.write(backup)
                        it.flush()
                    }
                },
            )
            // 図面の原本は、エラーが出なくても書けたとは限らないので読み返して確かめる
            val saved = written && (csv == null ||
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { readUriBytes(uri) }.contentEquals(csv))
            if (saved) showToast(getString(R.string.drawing_saved, format))
            else if (written) androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                .setMessage(R.string.drawing_save_unconfirmed)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            // 保存できなかった時は、今の図面を残す
            replacementBeingSaved = null
            if (saved) replacement?.let(::replaceDrawing)
            setTitles()
            // 図面出力で複数の形式を選んだ時は次の保存先を開く
            pendingSaves.removeFirstOrNull()?.let { (next, prefix) -> saveThroughPaperGate(next, prefix) }
        }
    }

    //endregion




    //region File Permission
    companion object {
        private val PERMISSIONS = arrayOf(
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
            Manifest.permission.READ_EXTERNAL_STORAGE,
            //Manifest.permission.MANAGE_DOCUMENTS,
            Manifest.permission.INTERNET
        )
        private const val REQUESTPERMISSION = 1000
        internal const val REPLACE_WITH_NEW = "new"
        internal const val REPLACE_WITH_FILE = "file"
        private const val REPLACE_WITH_RECEIVED = "received:"
        internal const val REPLACE_WITH_FIGURE = "figure:"
    }

    private fun checkPermission() {
        if (!isGranted()) {
            requestPermissions(PERMISSIONS, REQUESTPERMISSION)
        }
    }

    private fun isGranted(): Boolean {
        for (i in PERMISSIONS.indices) {
            //初回はPERMISSION_DENIEDが返る
            if (checkSelfPermission(PERMISSIONS[i]) != PackageManager.PERMISSION_GRANTED) {
                //一度リクエストが拒絶された場合にtrueを返す．初回，または「今後表示しない」が選択された場合，falseを返す．
                if (shouldShowRequestPermissionRationale(PERMISSIONS[i])) {
                    Toast.makeText(this, "アプリを実行するためには許可が必要です", Toast.LENGTH_LONG).show()
                }
                return false
            }
        }
        return true
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {

        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUESTPERMISSION) {
            //checkPermission()
        }
        Log.d("MainActivityLifeCycle", "onRequestPermissionsResult")
    }

    //endregion




    //region File Share

    private fun createFileName(filePrefix: String): String {
        return "$rosenname ${LocalDate.now()} $filePrefix"
    }

    private fun outputFilename(extension: String, prefix: String): String =
        if (prefix.isEmpty()) strDateRosenname(extension) else "${prefix}_${strDateRosenname(extension)}"

    private fun strDateRosenname(fileprefix: String): String {
        return LocalDate.now().monthValue.toString() + "." + LocalDate.now().dayOfMonth.toString() + " " + rosenname + fileprefix
    }

    private fun viewPdf(){
        val PRIVATE_FILENAME_PDF = "privateTrilist.pdf"
        lifecycleScope.launch {
            val ready = exportFormat(
                format = "PDF",
                textSizeMm = currentDoc.textSizeMm ?: appDxfTextSizeMm(),
                open = { openFileOutput(PRIVATE_FILENAME_PDF, MODE_PRIVATE) },
                deleteOnFailure = { deletePrivateFile(PRIVATE_FILENAME_PDF) },
            )
            if (ready) {
                LocalFileViewer(this@MainActivity).viewPrepared(PRIVATE_FILENAME_PDF, ::getAppLocalFile, "application/pdf")
            }
        }
    }

    private fun viewDxfPages(mm: Float?) {
        run {
            lifecycleScope.launch {
                val pages = mutableListOf<String>()
                // 保持した紙面レイアウトのページを書き出して開く (同じ図面なら計算し直さない)
                val ready = exportWith("DXF", mm, ::heldPaperLayout, { layout, out ->
                    for ((number, content) in layout.sheets) {
                        val name = "preview-paper-mm-$number.dxf"
                        openFileOutput(name, MODE_PRIVATE).bufferedWriter(charset("windows-31j")).use { it.write(com.jpaver.trianglelist.datamanager.Cp932Text.forDrawing(content)) }
                        pages.add(name)
                    }
                    writeHeldDxf(layout, out)
                }, { openFileOutput(PRIVATE_FILENAME_DXF, MODE_PRIVATE) }, {})
                if (!ready) return@launch
                fun open(name: String) {
                    LocalFileViewer(this@MainActivity).viewPrepared(name, ::getAppLocalFile, "application/dxf")
                }
                if (pages.size == 1) open(pages.single())
                else {
                    val labels = pages.indices.map { "${it + 1} / ${pages.size}" } + getString(R.string.dxf_full_model)
                    androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle(if (pages.size > 1 && !prefSetting.getBoolean(PREF_DXF_LAYOUT_SEEN, false)) {
                            prefSetting.edit { putBoolean(PREF_DXF_LAYOUT_SEEN, true) }
                            getString(R.string.dxf_auto_layout_notice, pages.size)
                        } else getString(R.string.dxf_preview_page))
                        .setItems(labels.toTypedArray()) { _, index -> open(pages.getOrElse(index) { PRIVATE_FILENAME_DXF }) }
                        .show()
                }
            }
        }
    }

    private fun viewXlsx(){
        val PRIVATE_FILENAME_XLSX = "privateTrilist.xlsx"
        lifecycleScope.launch {
            val ready = exportFormat(
                format = "XLSX",
                textSizeMm = null,
                open = { openFileOutput(PRIVATE_FILENAME_XLSX, MODE_PRIVATE) },
                deleteOnFailure = { deletePrivateFile(PRIVATE_FILENAME_XLSX) },
            )
            if (ready) {
                LocalFileViewer(this@MainActivity).viewPrepared(PRIVATE_FILENAME_XLSX, ::getAppLocalFile,
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
            }
        }
    }

    private fun deletePrivateFile(fileName: String) {

        try {
            // 内部ストレージのアプリプライベート領域(filesDir)からファイルを取得
            val file = File(filesDir, fileName)

            // ファイルが存在する場合は削除
            if (file.exists()) {
                if (file.delete()) {
                    Log.d("deletePrivateFile", "$fileName was successfully deleted.")
                } else {
                    Log.d("deletePrivateFile", "Failed to delete $fileName.")
                }
            } else {
                Log.d("deletePrivateFile", "$fileName does not exist.")
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun deletePrivateFiles(fileNames: List<String>) {
        fileNames.forEach { fileName ->
            if ( fileName == PrivateCSVFileName ) return@forEach //CSV skip
            deletePrivateFile(fileName)
        }
    }



    private fun getAppLocalFile(context: Context, filename: String) :Uri {
        val newFile = File(context.filesDir, filename)
        return if (newFile.exists())
            getUriForFile(context, BuildConfig.APPLICATION_ID + ".fileprovider", newFile)
        else Uri.EMPTY
    }


    val fileTypes = shareFileExtensions.toTypedArray()




    // ファイルにリストを保存する関数
    val SHAREFILENAME = "shareFiles.txt"
    private fun saveListToFile(booleans: List<Boolean>, fileName: String = SHAREFILENAME) {
        try {
            val file = File(filesDir, fileName)
            file.writeText(booleans.joinToString("\n"))
        } catch (e: IOException) {
            // エラーハンドリング: ログ記録やユーザーへの通知など
            e.printStackTrace()
        }
    }

    // ファイルからリストを読み込む関数
    private fun loadListFromFile(fileName: String = SHAREFILENAME): List<Boolean> {
        val file = File(filesDir, fileName)
        if (!file.exists()) return List(fileTypes.size) { false } // fileTypesSize の長さの、false のみを含むリストを返す

        return file.readLines().map { it.toBoolean() }
    }



    private fun withShareUris(files: List<String>, textSizeMm: Float?, launch: (ArrayList<Uri>) -> Unit) {
        withDrawingsReady(files, textSizeMm) { launch(makeShareUris(files)) }
    }

    private fun launchShareChooser(uris: ArrayList<Uri>) {
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*" // MIMEタイプを指定（汎用）
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris) // 添付ファイルのURIリストを追加
        }

        // ユーザーにアプリを選択させる
        val chooser = Intent.createChooser(intent, "Choose an app to share")

        try {
            shareFilesLauncher.launch(chooser)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No suitable app installed.", Toast.LENGTH_LONG).show()
        }

        Log.d("ShareFiles", "process done.")
    }

    /**
     * 共有するファイルを**毎回生成し直して**から URI を返す。
     *
     * 以前は `if(!newFile.exists()) saveToPrivate(...)` で「無いときだけ」生成していた。
     * ファイル名は strDateRosenname() = 日付 + 路線名なので同じ日は同じ名前になり、
     * 2 回目以降の共有では 1 回目の中身がそのまま相手に届いていた (2026-08-27 発見)。
     * 共有後の削除 (handleShareFilesResult) は RESULT_OK のときだけで、
     * 共有アプリの多くは成功しても CANCELED を返すため、ファイルは実際に残る。
     *
     * 共有は「今の図面を渡す」操作なので、存在チェックによる省略はしない。
     */
    private fun makeShareUris(fileNames: List<String>): ArrayList<Uri> {
        // URIのリストを作成
        val uris = ArrayList<Uri>()

        shareUris.clear()
        // 全形式とも withDrawingsReady が裏で最新のモデルから書き出し済み
        for (fileName in fileNames) {
            val newFile = File(filesDir, fileName)
            if (newFile.isFile) {
                val uri = getAppLocalFile(this, fileName)
                shareUris.add(uri)
                uris.add(uri)
                Log.d("ShareFiles", "$fileName saved and URI obtained.")
            } else {
                Log.d("ShareFiles", "$fileName save failed")
            }
        }
        return uris
    }

    //endregion

    //region File saving
    private val drawingExport = DrawingExportCoordinator()

    private fun withDrawingsReady(files: List<String>, textSizeMm: Float?, then: () -> Unit) {
        lifecycleScope.launch {
            for (file in files) {
                val format = file.substringAfterLast('.', "").uppercase()
                if (format !in setOf("DXF", "SFC", "PDF", "XLSX", "CSV")) continue
                // 古い共有ファイルが残っていると失敗時に前回分を渡してしまうため、先に除いておく。
                if (file != PrivateCSVFileName) {
                    val existing = File(filesDir, file)
                    if (existing.isFile) existing.delete()
                }
                val ready = exportFormat(
                    format = format,
                    textSizeMm = textSizeMm,
                    open = { openFileOutput(file, Context.MODE_PRIVATE) },
                    deleteOnFailure = { deletePrivateFile(file) },
                )
                if (!ready) return@launch
            }
            then()
        }
    }

    private suspend fun <T> withDrawingProgress(message: String, work: suspend () -> T): T {
        val content = android.widget.FrameLayout(this).apply {
            val inset = (24 * resources.displayMetrics.density).toInt()
            setPadding(inset, inset, inset, inset)
            addView(android.widget.ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                isIndeterminate = true
            }, android.widget.FrameLayout.LayoutParams(-1, -2))
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setMessage(message)
            .setView(content)
            .setCancelable(false)
            .create()
        val closeOnDestroy = object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                if (dialog.isShowing) dialog.dismiss()
            }
        }
        lifecycle.addObserver(closeOnDestroy)
        return try {
            dialog.show()
            work()
        } finally {
            lifecycle.removeObserver(closeOnDestroy)
            if (dialog.isShowing && !isDestroyed) dialog.dismiss()
        }
    }

    private suspend fun exportFormat(
        format: String,
        textSizeMm: Float?,
        open: () -> OutputStream?,
        deleteOnFailure: () -> Unit,
        readExisting: (() -> ByteArray?)? = null,
        restore: ((ByteArray) -> Unit)? = null,
    ): Boolean = when (format.uppercase()) {
        // DXF と SFC は保持した紙面レイアウトから書く (同じ図面なら比較プレビューの計算をそのまま使う)
        "DXF", "SFC" -> {
            val name = filename.substringBeforeLast('.').trim() + ".sfc"
            var unwritable = ""
            val saved = exportWith(format.uppercase(), textSizeMm, ::heldPaperLayout, { layout, out ->
                if (format.uppercase() == "DXF") writeHeldDxf(layout, out) else writeSfc(layout, name, out)
                unwritable = com.jpaver.trianglelist.datamanager.Cp932Text.unwritable(layout.dxf)
            }, open, deleteOnFailure, readExisting, restore)
            if (saved && unwritable.isNotEmpty()) {
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setMessage(getString(R.string.drawing_unwritable_characters, format.uppercase(), unwritable))
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
            saved
        }
        "PDF" -> exportWithProgress(
            formatName = "PDF",
            snapshot = ::pdfDrawingSnapshot,
            createWriter = { snap ->
                heldPaperLayout(snap).sheets.values.toList().also {
                    check(it.isNotEmpty()) { "PDF用レイアウトが空のため出力できません" }
                }
            },
            open = open,
            write = { sheets, out -> DxfPreviewRenderer.writePdf(sheets, out) },
            deleteOnFailure = deleteOnFailure,
            readExisting = readExisting,
            restore = restore,
        )
        "XLSX" -> exportWithProgress(
            formatName = "XLSX",
            snapshot = {
                val route = findViewById<EditText>(R.id.rosenname).text.toString()
                val triangles = trianglelist.clone()
                val mixed = if (currentDoc.hasRectangles) MixedShapes.of(figureDoc(), triangles) else MixedShapes.EMPTY
                Triple(triangles, myDeductionList.clone(), route) to mixed
            },
            createWriter = { it },
            open = open,
            write = { (drawing, mixed), out ->
                val (triangles, deductions, route) = drawing
                XlsxWriter().write(out, triangles, deductions, route, mixed)
            },
            deleteOnFailure = deleteOnFailure,
            readExisting = readExisting,
            restore = restore,
        )
        "CSV" -> exportWithProgress(
            formatName = "CSV",
            snapshot = ::csvFileBytes,
            createWriter = { it },
            open = open,
            write = { bytes, out -> out.write(bytes); out.flush() },
            deleteOnFailure = deleteOnFailure,
            readExisting = readExisting,
            restore = restore,
        )
        else -> false
    }

    private suspend fun <T> exportWith(
        formatName: String,
        textSizeMm: Float?,
        createWriter: (DrawingSnapshot) -> T,
        write: (T, OutputStream) -> Unit,
        open: () -> OutputStream?,
        deleteOnFailure: () -> Unit,
        readExisting: (() -> ByteArray?)? = null,
        restore: ((ByteArray) -> Unit)? = null,
    ): Boolean {
        val gate = passedPaperGate()
        return exportWithProgress(
            formatName = formatName,
            snapshot = {
                DrawingSnapshot(
                    trianglelist, myDeductionList, rStr, titleTriStr, titleDedStr,
                    koujiname, rosenname, gyousyaname, zumennum, drawingStartNumber, isNumberReverse,
                    filename, myview.drawingTextScale(), textSizeMm, myview.isDebug_,
                    singleBandPerSheet = false,
                    autoDetailText = gate?.takeIf { it.textSizeMm == textSizeMm }
                        ?.autoDetailText ?: (textSizeMm == null),
                    scaleMinDen = gate?.scaleMinDen ?: appDxfScaleMinDen(),
                    scaleMaxDen = gate?.scaleMaxDen ?: appDxfScaleDen(PREF_DXF_SCALE_MAX_DEN),
                    areaTable = gate?.areaTable ?: appAreaTablePages(),
                    doc = exportDoc(),
                )
            },
            createWriter = createWriter,
            open = open,
            write = write,
            deleteOnFailure = deleteOnFailure,
            readExisting = readExisting,
            restore = restore,
        )
    }

    private suspend fun <S, W> exportWithProgress(
        formatName: String,
        snapshot: () -> S,
        createWriter: (S) -> W,
        open: () -> OutputStream?,
        write: (W, OutputStream) -> Unit,
        deleteOnFailure: () -> Unit,
        readExisting: (() -> ByteArray?)? = null,
        restore: ((ByteArray) -> Unit)? = null,
    ): Boolean {
        val progress = androidx.appcompat.app.AlertDialog.Builder(this)
            .setMessage(getString(R.string.drawing_exporting, formatName))
            .setView(android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                isIndeterminate = true
                setPadding(32, 32, 32, 32)
            })
            .setCancelable(false)
            .create()
        // 書き出し中に画面が作り直されたら (ダークモード切替など)、窓が外される前に閉じる。
        val closeOnDestroy = object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                if (progress.isShowing) progress.dismiss()
            }
        }
        val result = drawingExport.export(
            snapshot = snapshot,
            createWriter = createWriter,
            open = open,
            write = write,
            deleteOnFailure = deleteOnFailure,
            progress = { showing ->
                if (showing) {
                    lifecycle.addObserver(closeOnDestroy)
                    progress.show()
                } else {
                    lifecycle.removeObserver(closeOnDestroy)
                    // 破棄後の窓は WindowManager から外れていて、dismiss は例外を投げる。
                    if (progress.isShowing && !isDestroyed) progress.dismiss()
                }
            },
            readExisting = readExisting,
            restore = restore,
        )
        return checkDrawingExport(result, formatName)
    }

    /** 画面に出す失敗の理由。例外の文は英語の内部情報なのでログにだけ残す。 */
    private fun exportFailureReason(e: Exception): String = getString(when (e) {
        is com.jpaver.trianglelist.datamanager.DxfLayoutException -> R.string.drawing_layout_failed
        is IOException -> R.string.drawing_write_failed
        else -> R.string.drawing_unexpected_failure
    })

    private fun checkDrawingExport(result: ExportResult, format: String): Boolean {
        val error = when (result) {
            ExportResult.Success -> return true
            ExportResult.OutOfMemory -> getString(R.string.drawing_export_out_of_memory)
            is ExportResult.Failed -> {
                Log.e("DrawingExport", "Export failed", result.cause)
                exportFailureReason(result.cause)
            }
        }
        val base = getString(R.string.drawing_export_failed, format, error)
        val message = if (result is ExportResult.Failed && result.originalDamaged) {
            "$base\n${getString(R.string.drawing_original_damaged)}"
        } else base
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
        return false
    }

    private fun pdfDrawingSnapshot(): DrawingSnapshot {
        // 関門を通っていなくても図面出力と同じ紙面レイアウト (A3図枠・自動配置・表題欄) で PDF を生成する。
        val params = passedPaperGate() ?: com.jpaver.trianglelist.datamanager.PaperGateParams(
            startNumber = drawingStartNumber,
            reverse = isNumberReverse,
            textSizeMm = currentDoc.textSizeMm ?: appDxfTextSizeMm(),
            singleBandPerSheet = false,
            scaleMinDen = appDxfScaleMinDen(),
            scaleMaxDen = appDxfScaleDen(PREF_DXF_SCALE_MAX_DEN),
            areaTable = appAreaTablePages(),
        )
        return drawingSnapshot(params)
    }

    private fun savePDF(out: OutputStream){
        val sheets = heldPaperLayout(pdfDrawingSnapshot()).sheets.values.toList()
        check(sheets.isNotEmpty()) { "PDF用レイアウトが空のため出力できません" }
        DxfPreviewRenderer.writePdf(sheets, out)
    }

    //endregion

    //region File Private Save and Load
    /** 今の図面を、待っている編集も含めて控えに入れる。図面を入れ替える処理は、必ず直前にこれを呼ぶ。 */
    internal fun backUpCurrentDrawing() {
        flushAutosave()
        CsvBackupStore(filesDir).snapshotExisting(File(filesDir, PrivateCSVFileName))
    }

    /** 初期の三角形にする。起動時に図面が無かった時も使うので、控えは置き換える側が取る。 */
    private fun createNew(){
        CrashDiagnostics.log("createNew: resetting to initial triangle")
        turnToBlankTrilistUndo()
        val tri = Triangle(5f, 5f, 5f,
            PointXY(0f, 0f), 0f)

        // 個別の向きは、読み直した図面と同じ「一覧の角度 - 180」。0 のままだと、開き直した時に図形だけ半回転して控除が外れる
        tri.angleInLocal_ = -180f
        val trilist = TriangleList(tri)
        trianglelist = trilist
        myDeductionList.clear()
        currentDoc = CsvCodec.CsvDoc(
            preLines = emptyList(),
            listAngle = 0f,
            postLines = emptyList(),
            textSize = myview.textSize,
        )

        // メニューバーのタイトル
        koujiname = ""
        rosenname = "新規路線"//rStr.eRName_
        gyousyaname =""
        findViewById<EditText>(R.id.rosenname).setText(rosenname)
        setTitles()

        myview.setTriangleList(trilist, viewscale)
        myview.setDeductionList(myDeductionList, viewscale)
        myview.trianglelist.lastTapNumber = myview.trianglelist.size()
        myview.resetViewToLastTapTriangle()

        Log.d("FileLoader", "createNew: " + myview.trianglelist.size() )

        fab_fillcolor.backgroundTintList = getColorStateList(resColors[colorindex])

        editorResetBy(getList(deductionMode))

        checkInitialAffordance()
    }

    private fun savePdfToPrivate(filename: String = "privateTrilist.pdf"){
        Log.d("FileSave", "savePdfToPrivate: filename=$filename")
        var opened = false
        try {
            // 割り付けに失敗した時に 0 バイトの PDF を残さないよう、開く前に紙面を確定する。
            val sheets = heldPaperLayout(pdfDrawingSnapshot()).sheets.values.toList()
            check(sheets.isNotEmpty()) { "PDF用レイアウトが空のため出力できません" }
            openFileOutput(filename, MODE_PRIVATE).use { out ->
                opened = true
                DxfPreviewRenderer.writePdf(sheets, out)
            }
        } catch (e: Exception) {
            if (opened) deletePrivateFile(filename)
            Log.e("FileSave", "savePdfToPrivate failed", e)
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setMessage(getString(R.string.drawing_export_failed, "PDF", exportFailureReason(e)))
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    private fun saveXlsxToPrivate(filename: String = "privateTrilist.xlsx"){
        Log.d("FileSave", "saveXlsxToPrivate: filename=$filename")
        var opened = false
        try {
            openFileOutput(filename, MODE_PRIVATE).use { out ->
                opened = true
                XlsxWriter().write(out, trianglelist, myDeductionList, rosenname, mixedShapes())
            }
        } catch (e: IOException) {
            if (opened) deletePrivateFile(filename)
            Log.e("FileSave", "saveXlsxToPrivate failed", e)
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setMessage(getString(R.string.drawing_export_failed, "XLSX", e.message ?: e.javaClass.simpleName))
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    private fun saveToPrivate(filename: String) {
        Log.d("FileSave", "saveToPrivate: filename=$filename")
        // ファイル名から拡張子を取得
        val extension = filename.substringAfterLast('.', "")

        when (extension) {
            "xlsx" -> {
                Log.d("FileSave", "saveToPrivate: saving as xlsx")
                saveXlsxToPrivate(filename)
            }
            "pdf" -> {
                Log.d("FileSave", "saveToPrivate: saving as pdf")
                savePdfToPrivate(filename)
            }
            "csv" -> {
                Log.d("FileSave", "saveToPrivate: saving as csv")
                //CSVのみファイル名がずれてしまうので修正
                //拡張子を付与する
                val file = File(filesDir,filename)
                if(!filename.endsWith(".csv"))
                {
                    val fileRename = File(filesDir, filename+".csv")
                    file.renameTo(fileRename)
                }
                saveCSVtoPrivate(filename)
            }
            // その他のファイル形式に対応する処理を追加
            else -> {
                Log.e("FileSave", "saveToPrivate: Unsupported file format: $extension")
                throw IllegalArgumentException("Unsupported file format: $extension")
            }
        }
    }

    //endregion

    //region File CSV Save and Load

    private fun writeCSV(writer: Writer): Boolean {
        return try {
            writer.write(com.jpaver.trianglelist.datamanager.Cp932Text.forCsv(bakeCsvText()))
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } finally {
            try {
                writer.close()
            } catch (e: IOException) {
                e.printStackTrace()
            }
        }
    }

    /** 現在のモデルから CSV 本文を焼く。currentDoc (SoT) もここで更新する */
    private fun bakeCsvText(): String {
        rosenname = findViewById<EditText>(R.id.rosenname).text.toString()
        setTitles()
        val updatedDoc = CsvCodec.bake(
            trilist = trianglelist,
            dedlist = myDeductionList,
            header = HeaderValues(koujiname, rosenname, gyousyaname, zumennum),
            original = currentDoc,
            viewscale = viewscale,
        )
        this.currentDoc = updatedDoc  // SoT 更新
        return CsvCodec.serialize(updatedDoc)
    }

    val PrivateCSVFileName = "privateTrilist.csv"
    private var lastSavedCsvName: String = ""

    private fun writePrivateCsvFile(filename: String, text: String) {
        val bytes = com.jpaver.trianglelist.datamanager.Cp932Text.forCsv(text).toByteArray(charset("windows-31j"))
        val store = CsvBackupStore(filesDir)
        store.writeAtomic(File(filesDir, filename), bytes)
        if (filename == PrivateCSVFileName) {
            runCatching { store.recordGeneration(bytes) }
            session.lastSavedCsv = text
        }
        isCSVsavedToPrivate = true
        lastSavedCsvName = filename
    }

    private fun saveCSVtoPrivate(filename: String = PrivateCSVFileName): Boolean {
        if (filename == PrivateCSVFileName && session.protectOriginalCsv) return false
        Log.d("CSVWrite", "saveCSVtoPrivate: filename=$filename")

        // 「同じ名前で連続保存ならスキップ」する最適化がここにあったが、削除した (2026-08-27)。
        // スキップの可否を isCSVsavedToPrivate という 1 個のフラグで判定していて、
        // そのフラグを倒すのは setCommonFabListener 経由の autosave だけだった。
        // ラッパを通らない編集 (MyView のピンチ回転など) の後に共有すると
        // 「保存済み」と誤判定して書き直さず、古い中身のまま相手に渡っていた。
        // 数 KB の書き込みを惜しんで内容の正しさを失う取引なので、常に書く。

        try {
            if (trianglelist.size() > 0 || !currentDoc.hasRectangles) CrashDiagnostics.checkInvariants(trianglelist)
            setTitles()
            val text = bakeCsvText()
            writePrivateCsvFile(filename, text)
            return true
        } catch (e: IOException) {
            e.printStackTrace()
            showToast("saveCSVToPrivate: IOException")
            return false
        }
    }

    private fun openDocumentPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            /**
             * It's possible to limit the types of files by mime-type. Since this
             * app displays pages from a PDF file, we'll specify `application/pdf`
             * in `type`.
             * See [Intent.setType] for more details.
             */
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            type = "text/*"

            /**
             * Because we'll want to use [ContentResolver.openFileDescriptor] to read
             * the data of whatever file is picked, we set [Intent.CATEGORY_OPENABLE]
             * to ensure this will succeed.
             */
            addCategory(Intent.CATEGORY_OPENABLE)
        }

        loadContent.launch( intent )
    }

    fun openFileAsBufferedReader( fileName: String, encoding: String = "windows-31j", context: Context = this ): BufferedReader? {
        return try {
            val inputStream = context.openFileInput(fileName)  // 'context'は現在のContextオブジェクト
            BufferedReader(InputStreamReader(inputStream, encoding))
        } catch (e: IOException) {
            e.printStackTrace()
            null
        }
    }

    private fun parseCSV(reader: BufferedReader, restoring: Boolean = false): Boolean {
        val text = try { com.jpaver.trianglelist.datamanager.Cp932Text.fromCsv(reader.readText()) } catch (e: Exception) { return false }

        // BOM / 空白を吸収してから先頭チャンクで形式ガード
        val firstChunk = text.lineSequence().firstOrNull()
            ?.split(",")?.firstOrNull()?.trim()
        if (firstChunk != "koujiname") {
            if (!restoring) showToast("It's not supported file.")
            return false
        }

        val doc = CsvCodec.parse(text)
        // applyRecoverState=false: setEditLists 内で recoverState を呼ぶため二重にしない
        val trilist = CsvCodec.build(doc, applyRecoverState = false)
        // 台形だけの図面は一覧が空になる。空と判断するのは、台形も無い時だけ
        if (trilist.size() == 0 && (!doc.hasRectangles || MixedShapes.of(doc, trilist).isEmpty)) {
            if (!restoring) showToast(getString(R.string.csv_no_shapes))
            return false
        }
        val dedlist = CsvCodec.buildDeductions(doc, viewscale)

        if (!restoring) backUpCurrentDrawing()

        this.currentDoc = doc

        val headerValues = CsvCodec.extractHeader(doc)
        parseHeaderValues(headerValues)
        CsvCodec.applyListParams(doc, trilist) { setAllTextSize(it) }

        Log.d("CSVParser", "parseCSV: figureRows=${doc.figureRows.size}")

        setEditLists(trilist, dedlist)
        if (restoring) {
            session.lastSavedCsv = text
            return true
        }
        // 読み込み直後に 1 回書いて基準 (lastSavedCsv) を確定させる。
        // これが無いと最初の requestAutosave で必ず「変わった」と判定される。
        session.isRestored = true
        session.protectOriginalCsv = false
        isCSVsavedToPrivate = false
        flushAutosave()
        return true
    }

    private fun parseHeaderValues( headerValues: HeaderValues){
        koujiname = headerValues.koujiname
        rosenname = headerValues.rosenname
        gyousyaname = headerValues.gyousyaname
        zumennum = headerValues.zumennum
        findViewById<EditText>(R.id.rosenname).setText(rosenname)
    }

    /**
     * CSV から読み込んだリストを採用する。recoverState (リスト回転の復元) を含むので
     * **読み込み直後にだけ**呼ぶこと。既にメモリにあるモデルへ呼ぶと二重回転になる。
     */
    internal fun setEditLists(trilist: TriangleList, dedlist: DeductionList){
        trianglelist = trilist
        myDeductionList = dedlist
        turnToBlankTrilistUndo()

        trilist.recoverState(PointXY(0f, 0f))

        bindListsToView()
    }

    /**
     * 保持しているモデルを View と編集テーブルへ流し込むだけ。モデルは一切変更しない。
     * View が作り直された時 (端末回転など) はこちらだけを呼ぶ ── 復元も recoverState も不要で、
     * 何回呼んでも同じ結果になる (冪等)。
     */
    private fun bindListsToView(){
        mixedNumber = 0
        myview.setDeductionList(myDeductionList, viewscale)
        myview.setTriangleList(trianglelist, viewscale, restoreLabels = true)
        myview.resetViewToLastTapTriangle()

        Log.d( "FileLoader", "my_view.setTriangleList: " + myview.trianglelist.size() )

        entryKind = null
        deductionMode = true
        editorResetBy(trianglelist)
        flipDeductionMode()
    }

    private fun setAllTextSize(textsize:Float){
        myview.setAllTextSize(textsize)
    }

    /**
     * private CSV からの復元。**1 プロセスにつき 1 回だけ**走る。
     *
     * 2 回目以降 (端末回転で Activity が作り直された等) は ViewModel が保持している
     * モデルが正なので、読み直さず View へのバインドだけ行う。ディスクの内容で
     * 生きたモデルを上書きしないことがこの関数の一番大事な性質。
     */
    private fun resumeCSV() {
        if (session.isRestored) {
            Log.d("CSVLoad", "resumeCSV: skip (already restored in this process)")
            session.textSize?.let(::setAllTextSize)
            if (trilistUndo.size() > 0) setFabColor(fab_undo, R.color.colorLime)
            bindListsToView()
            return
        }
        session.isRestored = true
        CrashDiagnostics.log("resumeCSV: restoring from $PrivateCSVFileName")

        val filepath = this.filesDir.absolutePath + "/" + PrivateCSVFileName
        val file = File(filepath)
        val backupStore = CsvBackupStore(filesDir)
        if (!file.exists() || file.length() == 0L) {
            if (tryRestoreFromBackup(backupStore)) return
            createNew()
            // 新規図面もその場で永続化する。ここで書かないと次回起動時にまた
            // 「ファイルが無い」で作り直しになり、初回に触った内容が残らない。
            flushAutosave()
            showToast("The PrivateCSV file does not exist.")
            return
        }

        // 復元完了までは、自動保存で元の図面を上書きしない。
        session.protectOriginalCsv = true
        val restored = try {
            file.bufferedReader(charset("windows-31j")).use { parseCSV(it, restoring = true) }
        } catch (e: Exception) {
            Log.e("CSVLoad", "Restore failed: ${e.javaClass.simpleName}")
            false
        } catch (_: StackOverflowError) {
            Log.e("CSVLoad", "Restore exceeded drawing traversal depth")
            false
        }
        if (restored) {
            session.protectOriginalCsv = false
            return
        }

        val backup = File(filesDir, "recovery-${java.util.UUID.randomUUID()}.csv")
        val moved = file.renameTo(backup)
        if (tryRestoreFromBackup(backupStore)) {
            session.protectOriginalCsv = false
            return
        }
        session.protectOriginalCsv = !moved
        session.lastSavedCsv = null
        deductionMode = false
        turnToBlankTrilistUndo()
        createNew()
        if (moved) flushAutosave()
        Toast.makeText(this, if (moved) R.string.restore_recovered else R.string.restore_protected,
            Toast.LENGTH_LONG).show()
    }

    private fun tryRestoreFromBackup(store: CsvBackupStore): Boolean {
        for (candidate in store.backups()) {
            val ok = try {
                candidate.bufferedReader(charset("windows-31j")).use { parseCSV(it, restoring = true) }
            } catch (_: Exception) {
                false
            } catch (_: StackOverflowError) {
                false
            }
            if (ok) {
                CrashDiagnostics.log("resumeCSV: recovered from ${candidate.name}")
                showToast("直前の自動保存データから復旧しました")
                return true
            }
        }
        return false
    }

    //endregion

    // region logs and Toast
    var currentToast: Toast? = null
    fun showToast(message: String, isOverwrite:Boolean=true ) {
        if(isOverwrite){
            currentToast?.cancel() // 現在表示されているToastがあればキャンセル
            currentToast = Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).apply { show() }
        }
        else Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).apply { show() }
    }

    fun Context.logFilePreview(filePath: String, callerMethodName: String = "UnknownCaller") {
        val file = File(this.filesDir, filePath)
        if (!file.exists() || !BuildConfig.DEBUG ) {
            Log.d("FileLoader", "$callerMethodName: File not found: $filePath")
            return
        }

        file.bufferedReader( charset("windows-31j") ).useLines { lines -> // CP932
            val logContent = lines.take(10).joinToString(separator = "\n")
            Log.d("FileLoader", "$callerMethodName: Preview of $filePath:\n$logContent")
        }
    }

    private fun logListCurrent(tag: String="ui", callerName: String = "unknown"){
        Log.d(tag,callerName+" my_view.trilist.current:"+myview.trianglelist.selectedNumber)
        Log.d(tag,callerName+" my_view.trilist.lastTapNumber:"+myview.trianglelist.lastTapNumber)
        Log.d(tag,callerName+" mainActivity.trilist.current:"+trianglelist.selectedNumber)
        Log.d(tag,callerName+" mainActivity.trilist.lastTapNumber:"+trianglelist.lastTapNumber)
        Log.d(tag,callerName+" mainActivity.dedlist.current:"+myDeductionList.current)
        Log.d(tag,callerName+" mainActivity.dedlist.lastTapIndex_:"+myDeductionList.lastTapIndex_)
    }

    private fun logFabController(tag: String = "ui fab"){
        val info1 = "trilist in mainActivity \n${trianglelist.toStrings()}"
        val info2 = "trilist in myview \n${myview.trianglelist.toStrings()}"
        Log.d(tag,info1)
        Log.d(tag,info2)
    }

    //endregion

    // ---------------------------------------------
    // Share / View インテントで渡された CSV の読み込み処理
    private fun extractIncomingCsvUri(incoming: Intent?): Uri? {
        incoming ?: return null
        return when (incoming.action) {
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                incoming.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            }
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> incoming.data
            else -> null
        }
    }

    private fun handleIncomingIntent(incoming: Intent?): Boolean {
        val uri = extractIncomingCsvUri(incoming) ?: return false
        // CSV ファイル以外は無視
        if (!getFileName(uri).endsWith(".csv", ignoreCase = true)) return false
        replaceAfterAskingToSave(REPLACE_WITH_RECEIVED + uri)
        return true
    }

    private fun openReceivedCsv(uri: Uri) {
        // 答えるまでの間に、渡した側がファイルを消したり閲覧の許可を取り消したりしていることがある
        val bytes = readUriBytes(uri)
        if (bytes == null) {
            Toast.makeText(this, R.string.received_file_unreadable, Toast.LENGTH_LONG).show()
            return
        }
        if (parseCSV(bytes.inputStream().bufferedReader(charset("windows-31j")))) setTitles()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (isWindowReady) {
            handleIncomingIntent(intent)
        } else if (extractIncomingCsvUri(intent) != null) {
            pendingIncomingIntent = intent
        }
    }
    // ---------------------------------------------

} // end of class
