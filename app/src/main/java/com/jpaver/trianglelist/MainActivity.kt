package com.jpaver.trianglelist

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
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
import android.text.InputFilter
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.CheckBox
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
import com.jpaver.trianglelist.preview.AndroidAutoLayoutPreview
import com.jpaver.trianglelist.preview.AutoLayoutCompareStrings
import com.jpaver.trianglelist.preview.createAutoLayoutCompareView
import com.jpaver.trianglelist.preview.createShareFileTypesView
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
import com.jpaver.trianglelist.datamanager.PdfWriter
import com.jpaver.trianglelist.datamanager.XlsxWriter
import com.jpaver.trianglelist.editmodel.ConnParam
import com.jpaver.trianglelist.editmodel.Deduction
import com.jpaver.trianglelist.editmodel.DeductionList
import com.jpaver.trianglelist.editmodel.EditList
import com.jpaver.trianglelist.editmodel.Triangle
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.editmodel.ZumenInfo
import com.jpaver.trianglelist.fragment.MyDialogFragment
import com.jpaver.trianglelist.scale.TextSizePolicy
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
import kotlin.math.roundToInt

@Suppress("DEPRECATED_IDENTITY_EQUALS")
class MainActivity : AppCompatActivity(),
        MyDialogFragment.NoticeDialogListener {

    //region viewbinding init
    private lateinit var prefSetting: SharedPreferences

    /** 寸法の自動配置 ON/OFF を覚える設定キー。既定 true。 */
    private val PREF_AUTO_ARRANGE = "auto_arrange_labels"
    private val PREF_DXF_TEXT_SIZE_MM = "dxf_dimension_text_size_mm"
    private val PREF_DXF_LAYOUT_SEEN = "dxf_multi_sheet_seen"

    private lateinit var bindingMain: ActivityMainBinding


    internal lateinit var autoLayoutPassStore: AutoLayoutPassStore
    internal lateinit var billingManager: BillingManager
    internal var launchPassPurchase: (String) -> Unit = { productId ->
        billingManager.launchPurchase(this, productId)
    }
    /** パスの購入を待っている関門の続き (購入が済んだら呼ぶ)。 */
    private var pendingExportAfterPurchase: (() -> Unit)? = null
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
    lateinit var fab_pdfview: FloatingActionButton
    lateinit var fab_dxfview: FloatingActionButton
    lateinit var fab_share: FloatingActionButton
    lateinit var fab_mail: FloatingActionButton
    lateinit var fab_numreverse: FloatingActionButton
    lateinit var fab_xlsx: FloatingActionButton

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
    private var myDeductionList: DeductionList
        get() = session.dedlist
        set(value) { session.dedlist = value }

    private var previewUndo: Pair<TriangleList, TriangleList>? = null
    private var trilistUndo: TriangleList = TriangleList()
        set(value) {
            previewUndo = null
            field = value
        }


    var deductionMode: Boolean = false
    private var mIsCreateNew: Boolean = false
    private val onetohandred = 11.9f
    private val experience = 4f
    private val viewscale = onetohandred*experience

    private var koujiname = ""
    private var rosenname = ""
    private var gyousyaname = ""
    private var zumennum = "1/1"

    // B07/B09: CsvDoc が唯一のファイル状態 SoT。parseCSV 時に更新、writeCSV 時に bake して更新。
    private var currentDoc: CsvCodec.CsvDoc = CsvCodec.CsvDoc(
        preLines = emptyList(),
        listAngle = 0f,
        postLines = emptyList(),
    )
    private var drawingStartNumber = 1
    private var isNumberReverse = false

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
    private lateinit var sendMailLauncher: ActivityResultLauncher<Intent>
    private lateinit var shareFilesLauncher: ActivityResultLauncher<Intent>
    private lateinit var loadContent: ActivityResultLauncher<Intent>

    var shareFiles: MutableList<String> = mutableListOf(strDateRosenname(".csv"), strDateRosenname(".xlsx"), strDateRosenname(".dxf"))
    val shareUris: MutableList<Uri> = mutableListOf()

    //endregion

    //region File ActivityResultLauncher
    private fun handleSendMailResult(result: ActivityResult) {
        if (result.resultCode == Activity.RESULT_OK) {
            // メールアプリが正常に終了した後の処理
            deletePrivateFile(strDateRosenname(".xlsx"))
            deletePrivateFile(strDateRosenname(".dxf"))
            // その他の必要な処理
        }
    }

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
        runCatching {
            assets.open("human_rhythm_profile.json").bufferedReader(Charsets.UTF_8).use {
                com.jpaver.trianglelist.label.SolverProfilePolicy.active =
                    com.jpaver.trianglelist.label.SolverProfile.fromJson(it.readText())
            }
        }

        super.onCreate(savedInstanceState)
        savedInstanceState?.let {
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

        // 共有インテントからのCSV受信を処理
        handleIncomingIntent(intent)
        Log.d("MainActivityLifeCycle", "setContentView")

        myview = findViewById(R.id.my_view)//bMyView.myView
        Log.d("myView", "Instance check in MainActivity: " + myview )

        sendMailLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult(), ::handleSendMailResult)

        shareFilesLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            // ラムダ式内で handleShareFilesResult を呼び出し、追加のパラメータを渡す
            handleShareFilesResult(result, shareFiles, shareUris )
        }

        loadContent =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult(), ::handleLoadContentResult)

        prefSetting = PreferenceManager.getDefaultSharedPreferences(this)
        // 寸法の自動配置 ON/OFF（既定ON、OFF時も従来の鋭角寄せは維持）。
        com.jpaver.trianglelist.label.LabelArrangePolicy.enabled =
            prefSetting.getBoolean(PREF_AUTO_ARRANGE, true)

        myDeductionList = DeductionList()

        fabController()
        autoLayoutPassStore = AutoLayoutPassStore(prefSetting)
        billingManager = BillingManager(
            context = this,
            passStore = autoLayoutPassStore,
            onPassGranted = { handlePassGranted() },
            onPurchaseError = { msg ->
                runOnUiThread {
                    pendingExportAfterPurchase = null
                    showToast(msg)
                }
            },
        ).also { it.startConnection() }

    }
    override fun onAttachedToWindow() {

        super.onAttachedToWindow()

        Log.d("MainActivityLifeCyce", "onAttachedToWindow")

        loadTitleParameters()

        resumeCSV()

        checkPermission()

        loadEditTable()
        colorMovementFabs()
        setEditNameAdapter(sNumberList)
        setEditorTableTextWatcher()

        isViewAttached = true
        Log.d("MainActivity", "OnAttachedToWindow Process Done.")

        val tArray = resources.getStringArray(R.array.ParentList)
        initSpinner(tArray)

        checkInitialAffordance()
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

    override fun onDestroy() {
        if (::billingManager.isInitialized) billingManager.endConnection()
        super.onDestroy()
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

    override fun onDialogPositiveClick(dialog: DialogFragment?) {
        Log.d("MainActivityLifeCycle", "onDialogPositiveClick")
        mIsCreateNew = true
        fileType = "CSV"
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
        i.type = "text/csv"
        i.putExtra(Intent.EXTRA_TITLE, strDateRosenname(".csv"))
        saveContent.launch( Pair( "text/csv", strDateRosenname(".csv") ) )
        setResult(RESULT_OK, i)

    }

    override fun onDialogNegativeClick(dialog: DialogFragment?) {
        editorResetBy(getList(deductionMode))
        createNew()
    }

    internal fun handlePassGranted() {
        runOnUiThread {
            showToast(getString(R.string.autolayout_pass_granted, autoLayoutPassStore.remainingDaysCeil()))
            val pending = pendingExportAfterPurchase
            pendingExportAfterPurchase = null
            if (pending != null && !isFinishing && !isDestroyed) pending()
        }
    }

    internal fun setAutoArrangeEnabled(enabled: Boolean) {
        com.jpaver.trianglelist.label.LabelArrangePolicy.enabled = enabled
        prefSetting.edit { putBoolean(PREF_AUTO_ARRANGE, enabled) }
        invalidateOptionsMenu()
        myview.setTriangleList(trianglelist, viewscale, moveCenter = false)
        myview.invalidate()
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
            paperLayouts.get(snap.paperKey) {
                com.jpaver.trianglelist.datamanager.PaperLayout.compute(snap.paperKey, snap.writer(DrawingFormat.DXF))
            }
        }

    private fun writeHeldDxf(layout: com.jpaver.trianglelist.datamanager.PaperLayout, out: OutputStream) {
        val buffer = out.bufferedWriter(charset("windows-31j"))
        buffer.write(layout.dxf)
        buffer.flush()
    }

    // 自動配置の設定は書き換えない (裏のスレッドから共有の設定を変えると画面側と競合する。DXF は常に配置する)
    private fun buildLayoutPreview(snap: DrawingSnapshot): DxfPreviewRenderer.PreviewResult? {
        return try {
            val layout = heldPaperLayout(snap)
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
    // 図面を紙面にする設定 (開始番号・逆順・文字サイズ) を 1 回だけ聞いて紙面レイアウトを作り、
    // パスが無ければここで比較 (課金の案内) を出し、そのあと形式を選ぶ。図面が変わらない間は
    // 形式を変えても関門で決めた設定と保持した紙面で書き出す (2026-12-18 ユーザー方針)。

    internal val paperGate = com.jpaver.trianglelist.datamanager.PaperGate()

    private fun drawingSnapshot(p: com.jpaver.trianglelist.datamanager.PaperGateParams) = DrawingSnapshot(
        trianglelist, myDeductionList, rStr, titleTriStr, titleDedStr,
        koujiname, rosenname, gyousyaname, zumennum, p.startNumber, p.reverse,
        filename, myview.drawingTextScale(), p.textSizeMm, myview.isDebug_, p.singleBandPerSheet,
    )

    /** 今の図面で関門を通っていればその設定。 */
    internal fun passedPaperGate(): com.jpaver.trianglelist.datamanager.PaperGateParams? =
        paperGate.current { drawingSnapshot(it).paperKey }

    /** 紙面出力の入口。[preferred] があれば関門のあとその形式で保存し、無ければ形式を選ばせる。 */
    internal fun openPaperGate(preferred: String? = null) {
        val edit = createNumberInputEditText()
        fun next(reverse: Boolean) {
            val start = edit.text.toString().toIntOrNull() ?: drawingStartNumber
            showDialogInputZumenTitles(getString(R.string.paper_gate_title)) {
                chooseDxfTextSize { mm ->
                    buildPaperGate(
                        com.jpaver.trianglelist.datamanager.PaperGateParams(
                            start, reverse, mm, singleBandPerSheet = !autoLayoutPassStore.hasActivePass(),
                        ),
                        preferred,
                    )
                }
            }
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.paper_gate_title)
            .setMessage(R.string.hintInputTriNumber)
            .setView(edit)
            .setPositiveButton("OK") { _, _ -> next(reverse = false) }
            .setNegativeButton("Cancel", null)
            .setNeutralButton("NumReverse") { _, _ -> next(reverse = true) }
            .show()
    }

    private fun buildPaperGate(asked: com.jpaver.trianglelist.datamanager.PaperGateParams, preferred: String?) {
        if (layoutPreviewInProgress) return
        // 紙面の文字サイズを mm で決めてしまう (このあと画面を紙面に合わせても紙面が変わらないように)
        val base = asked.copy(textSizeMm = drawingSnapshot(asked).paperTextMm)
        val hasPass = autoLayoutPassStore.hasActivePass()
        val free = base.copy(singleBandPerSheet = true)
        val pass = base.copy(singleBandPerSheet = false)
        val freeSnap = drawingSnapshot(free)
        val passSnap = drawingSnapshot(pass)
        layoutPreviewInProgress = true
        lifecycleScope.launch {
            val (freeRes, passRes) = try {
                withDrawingProgress(getString(R.string.drawing_preparing_preview)) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        // 鍵も裏で作っておく (図面全体を CSV にするので重い)
                        freeSnap.paperKey; passSnap.paperKey
                        (if (hasPass) null else buildLayoutPreview(freeSnap)) to buildLayoutPreview(passSnap)
                    }
                }
            } finally {
                layoutPreviewInProgress = false
            }
            if (isFinishing || isDestroyed) return@launch
            fun through(params: com.jpaver.trianglelist.datamanager.PaperGateParams, snap: DrawingSnapshot) {
                paperGate.pass(params, snap.paperKey)
                calibrateScreenToPaper(snap)
                if (preferred != null) saveThroughPaperGate(preferred) else showPaperFormatChooser()
            }
            when {
                hasPass -> showPaperPreview(passRes) { through(pass, passSnap) }
                freeRes == null || passRes == null ||
                    (passRes.sheetCount <= 1 && passRes.bandCount <= 1 && passRes.entitiesSignature == freeRes.entitiesSignature) ->
                    // パス版と変わらない図面は比較を出さない
                    through(free, freeSnap)
                else -> showAutoLayoutPassDialog(
                    freeRes, passRes,
                    onFree = { through(free, freeSnap) },
                    onPass = { through(pass, passSnap) },
                )
            }
        }
    }

    /**
     * 関門を通ったあと、編集画面の寸法・番号丸の配置と文字サイズを紙面と同じにする
     * (2026-12-18 ユーザー「一個のゲートを通したら、あとは自動配置やら文字サイズが紙面と同じに校正されて」)。
     * 配置は保持した紙面から写すだけで、置き直さない。以後の編集は変わった三角形の周りだけ置き直す。
     */
    internal fun calibrateScreenToPaper(snap: DrawingSnapshot) {
        // 紙面を作れない図面 (割り付けの上限など) は画面を変えず、書き出し側で失敗を知らせる
        val layout = try {
            heldPaperLayout(snap)
        } catch (e: Exception) {
            Log.w("PaperGate", "calibrate skipped: ${e.message}")
            return
        }
        layout.applyPlacements(trianglelist)
        myview.setDrawingTextScale(layout.screenTextSize)
        myview.setTriangleList(trianglelist, viewscale, moveCenter = false, restoreLabels = true)
        myview.invalidate()
        setTitles()
    }

    /** 関門を通った紙面 (確認用)。保持から返すので計算し直さない。 */
    internal fun paperLayoutOfGate(): com.jpaver.trianglelist.datamanager.PaperLayout? =
        passedPaperGate()?.let { heldPaperLayout(drawingSnapshot(it)) }

    internal fun screenTextScale(): Float = myview.drawingTextScale()

    /** パスのある人に紙面を見せる。図をタップするとページを送る。 */
    private fun showPaperPreview(preview: DxfPreviewRenderer.PreviewResult?, onOk: () -> Unit) {
        if (preview == null || preview.bitmaps.isEmpty()) { onOk(); return }
        var page = preview.defaultPageIndex.coerceIn(0, preview.bitmaps.lastIndex)
        val image = android.widget.ImageView(this).apply {
            adjustViewBounds = true
            setImageBitmap(preview.bitmaps[page])
        }
        val dialog = AlertDialog.Builder(this)
            // 縮尺はページごとに違うので題に出さない (各ページの表題欄に出る)
            .setTitle(getString(R.string.paper_gate_preview, preview.sheetCount))
            .setView(image)
            .setPositiveButton("OK") { _, _ -> onOk() }
            .setNegativeButton("Cancel", null)
            .create()
        image.setOnClickListener {
            page = (page + 1) % preview.bitmaps.size
            image.setImageBitmap(preview.bitmaps[page])
        }
        dialog.show()
    }

    private val paperFormats = listOf("DXF", "SFC", "PDF")

    private fun showPaperFormatChooser() {
        AlertDialog.Builder(this)
            .setTitle(R.string.paper_gate_choose_format)
            .setItems(paperFormats.toTypedArray()) { _, which -> saveThroughPaperGate(paperFormats[which]) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** 関門を通っていればその設定ですぐ保存先を選ばせ、通っていなければ関門を開く。 */
    internal fun saveThroughPaperGate(format: String) {
        val p = passedPaperGate() ?: return openPaperGate(format)
        drawingStartNumber = p.startNumber
        isNumberReverse = p.reverse
        pendingDxfTextSizeMm = p.textSizeMm
        if (format == "PDF") { launchIntentToSavePdf(); return }
        val ext = ".${format.lowercase()}"
        fileType = format
        filename = createFileName(ext)
        saveContent.launch(Pair("*/*", strDateRosenname(ext)))
    }
    // endregion

    private fun showAutoLayoutPassDialog(
        freePreview: DxfPreviewRenderer.PreviewResult,
        passPreview: DxfPreviewRenderer.PreviewResult,
        onFree: () -> Unit,
        onPass: () -> Unit,
    ) {
        val price30d = billingManager.formattedPrice(AutoLayoutPassStore.PRODUCT_30D, "¥3,000")
        val freeData = AndroidAutoLayoutPreview(
            bitmaps = freePreview.bitmaps,
            sheetCount = freePreview.sheetCount,
            bandCount = freePreview.bandCount,
            scaleLabel = freePreview.scaleLabel,
            defaultPageIndex = freePreview.defaultPageIndex,
        )
        val passData = AndroidAutoLayoutPreview(
            bitmaps = passPreview.bitmaps,
            sheetCount = passPreview.sheetCount,
            bandCount = passPreview.bandCount,
            scaleLabel = passPreview.scaleLabel,
            defaultPageIndex = passPreview.defaultPageIndex,
        )
        val uiStrings = AutoLayoutCompareStrings(
            dialogTitle = getString(R.string.autolayout_pass_title),
            freeTabTitle = getString(R.string.autolayout_tab_free),
            freeTabSub = if (freePreview.sheetCount > 1) {
                getString(R.string.autolayout_tab_free_sheets, freePreview.sheetCount)
            } else {
                getString(R.string.autolayout_tab_free_sub)
            },
            passTabTitle = getString(R.string.autolayout_tab_pass_price, price30d),
            passTabSub = if (freePreview.sheetCount > passPreview.sheetCount) {
                getString(R.string.autolayout_tab_pass_compact, freePreview.sheetCount, passPreview.sheetCount)
            } else {
                getString(R.string.autolayout_tab_pass_arrange)
            },
            passActionLabel = getString(R.string.autolayout_action_pass, price30d),
            freeActionLabel = getString(R.string.autolayout_action_free),
            passNote = getString(R.string.autolayout_pass_note_no_autorenew),
            freeNote = getString(R.string.autolayout_pass_note_free),
            fullEditionLink = getString(R.string.autolayout_pass_full_link),
            recoveryLink = getString(R.string.autolayout_pass_recovery_link),
        )

        var dialog: AlertDialog? = null
        val composeView = createAutoLayoutCompareView(
            context = this,
            freePreview = freeData,
            passPreview = passData,
            strings = uiStrings,
            onPrimaryAction = { isPass ->
                dialog?.dismiss()
                if (isPass) {
                    pendingExportAfterPurchase = onPass
                    launchPassPurchase(AutoLayoutPassStore.PRODUCT_30D)
                } else {
                    pendingExportAfterPurchase = null
                    onFree()
                }
            },
            onOpenFullEdition = {
                val pkg = "com.paver.myapplication"
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")))
                } catch (_: ActivityNotFoundException) {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg")))
                }
            },
            onOpenRecovery = {
                showPassRecoveryDialog {
                    pendingExportAfterPurchase = null
                    dialog?.dismiss()
                    onPass()
                }
            },
        )
        dialog = AlertDialog.Builder(this)
            .setView(composeView)
            .create()
        dialog.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
        }
        dialog.show()
    }

    private fun showPassRecoveryDialog(onRestored: () -> Unit) {
        val deviceId = PassRecoveryCode.deviceId(this)
        val dp = resources.displayMetrics.density
        val pad = (20 * dp).toInt()
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(pad, pad, pad, (8 * dp).toInt())
        }
        val msg = TextView(this).apply {
            setText(R.string.autolayout_pass_recovery_message)
            textSize = 13f
            setPadding(0, 0, 0, (12 * dp).toInt())
        }
        val idRow = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (12 * dp).toInt())
        }
        val idView = TextView(this).apply {
            text = getString(R.string.autolayout_pass_recovery_device_id, deviceId)
            textSize = 14f
            setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            layoutParams = android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val copyBtn = TextView(this).apply {
            setText(R.string.autolayout_pass_recovery_copy)
            setTextColor(android.graphics.Color.parseColor("#1A73E8"))
            textSize = 13f
            setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
            setOnClickListener {
                val cm = getSystemService(android.content.ClipboardManager::class.java)
                cm?.setPrimaryClip(android.content.ClipData.newPlainText("deviceId", deviceId))
                showToast(getString(R.string.autolayout_pass_recovery_copied))
            }
        }
        idRow.addView(idView)
        idRow.addView(copyBtn)

        val input = EditText(this).apply {
            setHint(R.string.autolayout_pass_recovery_hint)
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        }
        container.addView(msg)
        container.addView(idRow)
        container.addView(input)

        val recoveryDialog = AlertDialog.Builder(this)
            .setTitle(R.string.autolayout_pass_recovery_title)
            .setView(container)
            .setPositiveButton(R.string.autolayout_pass_recovery_apply, null)
            .setNeutralButton(R.string.autolayout_pass_recovery_restore, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        recoveryDialog.setOnShowListener {
            recoveryDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val verified = PassRecoveryCode.verify(input.text.toString(), deviceId)
                if (verified != null && autoLayoutPassStore.grantRecoveryPass(verified.days, verified.normalized)) {
                    showToast(getString(R.string.autolayout_pass_recovery_restored, autoLayoutPassStore.remainingDaysCeil()))
                    recoveryDialog.dismiss()
                    onRestored()
                } else {
                    showToast(getString(R.string.autolayout_pass_recovery_invalid))
                }
            }
            recoveryDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                billingManager.restorePurchases { restored ->
                    runOnUiThread {
                        if (restored || autoLayoutPassStore.hasActivePass()) {
                            showToast(getString(R.string.autolayout_pass_recovery_restored, autoLayoutPassStore.remainingDaysCeil()))
                            recoveryDialog.dismiss()
                            onRestored()
                        } else {
                            showToast(getString(R.string.autolayout_pass_recovery_none))
                        }
                    }
                }
            }
        }
        recoveryDialog.show()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        rosenname = findViewById<EditText>(R.id.rosenname).text.toString()

        when (item.itemId) {
            R.id.action_new -> {
                MyDialogFragment().show(supportFragmentManager, "dialog.basic")
            }
            R.id.action_text_size_mm -> {
                showDrawingTextSizeDialog()
                return true
            }
            R.id.action_auto_arrange -> {
                // OFF にすると自動配置だけ既定位置へ戻す。user が手で動かした配置は不可侵。
                val next = !com.jpaver.trianglelist.label.LabelArrangePolicy.enabled
                com.jpaver.trianglelist.label.LabelArrangePolicy.enabled = next
                item.isChecked = next
                prefSetting.edit { putBoolean(PREF_AUTO_ARRANGE, next) }
                myview.setTriangleList(trianglelist, viewscale, moveCenter = false)
                myview.invalidate()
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
                openDocumentPicker()  // CSVファイルの読み込み
            }
            R.id.action_paper_output -> {
                openPaperGate()
            }
            R.id.action_save_dxf -> {
                launchIntentBasedOnFileType("DXF", "*/*", ".dxf")
            }
            R.id.action_save_sfc -> {
                launchIntentBasedOnFileType("SFC", "*/*", ".sfc")
            }
            R.id.action_save_xlsx -> {
                launchIntentBasedOnFileType("XLSX", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", ".xlsx")
            }
            R.id.action_save_pdf -> {
                launchIntentBasedOnFileType("PDF", "", "")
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

    private fun showDialogInputZumenTitles( title: String, onComplete: () -> Unit ) {
        // 入力に関する情報をリストで管理
        val inputs = listOf(
            Pair(getString(R.string.inputcname), koujiname),
            Pair(getString(R.string.inputdname), rosenname),
            Pair(getString(R.string.inputaname), gyousyaname),
            Pair(getString(R.string.inputdnum), zumennum)
        )

        // 再帰的にダイアログを表示する関数
        fun showInputDialogRecursively(index: Int = 0) {
            if (index >= inputs.size) {
                onComplete() // 全ての入力が完了したらonCompleteを実行
                return
            }

            val (message, prefillText) = inputs[index]
            showInputDialog(
                title,
                message = message,
                prefillText = prefillText,
                onInputReceived = { input ->
                    if(input == "notuse"){
                        onComplete()
                        return@showInputDialog
                    }
                    // 入力された値を適切な変数に格納
                    when (index) {
                        0 -> koujiname = input
                        1 -> rosenname = input
                        2 -> gyousyaname = input
                        3 -> zumennum = input
                    }
                    // 次の入力ダイアログを表示
                    showInputDialogRecursively(index + 1)
                }
            )
        }

        // 最初のダイアログを表示
        showInputDialogRecursively()
    }

    private fun showInputDialog(title: String, message: String, prefillText: String?, onInputReceived: (String) -> Unit) {
        val inputForm = EditText(this).apply {
            hint = message
            filters = arrayOf(InputFilter.LengthFilter(50))
            setText(prefillText)
        }

        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setView(inputForm)
            .setPositiveButton("OK") { _, _ ->
                onInputReceived(inputForm.text.toString())
            }
            .setNegativeButton("Cancel", null)
            .setNeutralButton("NotUse"){ _, _ ->
                onInputReceived("notuse")
            }
            .show()
    }

    private fun launchIntentToSavePdf() {
        fileType =
            "PDF"
        Intent(
            Intent.ACTION_CREATE_DOCUMENT
        ).apply {
            addCategory(
                Intent.CATEGORY_OPENABLE
            )
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            type =
                "application/pdf"
            putExtra(
                Intent.EXTRA_TITLE,
                strDateRosenname(".pdf")
            )

        }
        saveContent.launch( Pair( "application/pdf", strDateRosenname(".pdf") ) )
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

    private fun setTitles(){
        val dedArea = myDeductionList.getArea()
        val triArea = trianglelist.getArea()
        val totalArea = roundByUnderTwo(triArea - dedArea).formattedString(2)
        // 紙面での寸法値の大きさをタイトルに畳んで出す。AppBar は 40dp 固定 (描画領域を
        // 稼ぐため activity_main.xml で意図的に低い) なので subtitle は切れる ── 1 行に収める
        title = rStr.menseki_ + ": $totalArea m^2" + drawingTextSizeLabel()
        rosenname = findViewById<EditText>(R.id.rosenname).text.toString()
    }

    /**
     * 図面 (紙) の上で寸法値が何 mm になるかを表示用に組む (2026-08-27 user
     * 「スマホアプリの画面内で、紙面の寸法値のミリ単位での現状表示をしたほうが良い」)。
     *
     * 画面の px ではなく**紙の mm** を出す ── 図面としての大きさはこれで決まるし、
     * JIS Z 8313 の寸法値 3.5mm に乗っているかを user がその場で判断できる。
     * A+/A- で文字サイズを変えると DXF に書かれる大きさも変わるので、その効果もここに出る。
     */
    private fun appDxfTextSizeMm(): Float? =
        prefSetting.getFloat(PREF_DXF_TEXT_SIZE_MM, 0f).takeIf { it.isFinite() && it >= 1.8f }

    private fun showDrawingTextSizeDialog() {
        val denominator = trianglelist.getPrintScale(1f) * 100f
        if (denominator <= 0f) return
        val ladder = TextSizePolicy.PAPER_MM_LADDER
        val current = TextSizePolicy.modelSizeToPaperMm(myview.drawingTextScale(), denominator)
        val labels = ladder.map { mm ->
            val jis = if (mm == TextSizePolicy.DIMENSION_PAPER_MM) " (JIS 標準)" else ""
            "%.1f mm%s".format(mm, jis)
        }.toTypedArray()
        val checked = ladder.indices.minByOrNull { kotlin.math.abs(ladder[it] - current) } ?: 0
        var screenChoice: Int? = null

        val initialDxfMm = currentDoc.textSizeMm ?: appDxfTextSizeMm()
        val dxfSizes = (listOf(1.8f) + ladder + listOfNotNull(initialDxfMm)).distinct().sorted()
        val initialDxfChoice = dxfSizes.indexOf(initialDxfMm ?: 2.5f)
        val specifyDxfSize = CheckBox(this).apply {
            setText(R.string.dxf_specify_text_size)
            isChecked = initialDxfMm != null
        }
        val dxfSize = Spinner(this).apply {
            contentDescription = getString(R.string.dxf_text_size)
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                dxfSizes.map { getString(R.string.dxf_text_size_mm, it) },
            )
            setSelection(initialDxfChoice)
            isEnabled = specifyDxfSize.isChecked
        }
        specifyDxfSize.setOnCheckedChangeListener { _, enabled -> dxfSize.isEnabled = enabled }
        val dxfControls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (24 * resources.displayMetrics.density).roundToInt()
            setPadding(padding, 0, padding, 0)
            addView(specifyDxfSize)
            addView(dxfSize)
        }

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("寸法の紙面サイズ (1:%d)".format(denominator.toInt()))
            .setSingleChoiceItems(labels, checked) { _, which -> screenChoice = which }
            .setView(dxfControls)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                screenChoice?.let {
                    myview.setDrawingTextScale(TextSizePolicy.paperMmToModelSize(ladder[it], denominator))
                    myview.setTriangleList(trianglelist, viewscale, moveCenter = false)
                    myview.invalidate()
                }
                val dxfChoice = dxfSize.selectedItemPosition
                if (specifyDxfSize.isChecked != (initialDxfMm != null) || dxfChoice != initialDxfChoice) {
                    val mm = dxfSizes.getOrNull(dxfChoice).takeIf { specifyDxfSize.isChecked }
                    currentDoc = currentDoc.copy(textSizeMm = mm)
                    prefSetting.edit {
                        if (mm == null) remove(PREF_DXF_TEXT_SIZE_MM) else putFloat(PREF_DXF_TEXT_SIZE_MM, mm)
                    }
                }
                setTitles()
                flushAutosave()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseDxfTextSize(onSelected: (Float?) -> Unit) {
        val csvMm = currentDoc.textSizeMm
        val appMm = appDxfTextSizeMm()
        if (csvMm == null || appMm == null) {
            onSelected(csvMm ?: appMm)
            return
        }

        val labels = arrayOf(
            getString(R.string.dxf_text_size_csv, csvMm),
            getString(R.string.dxf_text_size_app, appMm),
        )
        var selected = csvMm
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.dxf_text_size)
            .setSingleChoiceItems(labels, 0) { _, which -> selected = if (which == 0) csvMm else appMm }
            .setPositiveButton(android.R.string.ok) { _, _ -> onSelected(selected) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun drawingTextSizeLabel(): String {
        val denominator = trianglelist.getPrintScale(1f) * 100f
        if (denominator <= 0f) return ""
        val paperMm = com.jpaver.trianglelist.scale.TextSizePolicy
            .modelSizeToPaperMm(myview.drawingTextScale(), denominator)
        if (paperMm <= 0f) return ""
        val jis = com.jpaver.trianglelist.scale.TextSizePolicy.DIMENSION_PAPER_MM
        // JIS からの乖離は 5% を超えた時だけ 1 文字添える (タイトル 1 行に収めるため)
        val mark = when {
            paperMm < jis * 0.95f -> "小"
            paperMm > jis * 1.05f -> "大"
            else -> ""
        }
        return " | 寸法 %.1fmm%s".format(paperMm, mark)
    }

    private fun roundByUnderTwo(fp: Float) :Float {
        val ip: Int = ( fp * 100f ).roundToInt()
        return ip * 0.01f
    }

    private fun turnToBlankTrilistUndo(){
        trilistUndo = TriangleList() // reset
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
            val tArray = resources.getStringArray(R.array.ParentList)
            initSpinner(tArray)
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
            setHeaderTable(titleTri)
            findViewById<TableRow>(R.id.LL1).setBackgroundColor(Color.rgb(255, 165, 155))
        } else {
            setHeaderTable(titleDed)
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
        fab_pdfview =   bindingMain.fabTable.fabPdf
        fab_dxfview =   bindingMain.fabTable.fabDxfview
        fab_xlsx = bindingMain.fabTable.fabXlsx
        fab_share =     bindingMain.fabTable.fabShare
        fab_mail =      bindingMain.fabTable.fabMail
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
            BufferedWriter(OutputStreamWriter(openFileOutput(PrivateCSVFileName, MODE_PRIVATE), "windows-31j"))
                .use { it.write(text) }
            session.lastSavedCsv = text
            isCSVsavedToPrivate = true
            lastSavedCsvName = PrivateCSVFileName
            Log.d("CSVWrite", "flushAutosave: written (${text.length} chars)")
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private fun autosave() = requestAutosave()

    val BLINKSECOND = 1

    private fun setCommonFabListener(fab: FloatingActionButton, isSaveCSV: Boolean = true, action: () -> Unit) {
        fab.setOnClickListener {
            blinkFAB(fab, BLINKSECOND)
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
        if (listLength > 0) {
            trilistUndo = trianglelist.clone()

            var eraseNum = listLength
            if(!deductionMode) eraseNum = trianglelist.lastTapNumber

            CrashDiagnostics.log("performDelete: deductionMode=$deductionMode, size=$listLength, eraseNum=$eraseNum")

            getList(deductionMode).remove(eraseNum)

            myview.setDeductionList(myDeductionList, viewscale)
            myview.setTriangleList(trianglelist, viewscale)

            editorResetBy(getList(deductionMode))
        }
        deleteFlag = 0
        bindingMain.fabTable.fabMinus.backgroundTintList = getColorStateList(R.color.colorAccent)
    }

    fun finalizeUI(){
        colorMovementFabs()
        myview.resetViewToLastTapTriangle()
        setTitles()
    }

    private fun fabController(){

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
                trianglelist.rotateCurrentTriLCR()
                myview.setTriangleList(trianglelist, viewscale, false )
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
            if( trilistUndo.size() > 0 ){
                CrashDiagnostics.log("undo: restore previous state (size=${trilistUndo.size()})")
                val preview = previewUndo
                if (preview != null && preview.first === trilistUndo) {
                    trianglelist.copyLabelsFrom(trilistUndo)
                    myview.trianglelist = preview.second
                    myview.transOnce = false
                    myview.invalidate()
                } else {
                    trianglelist = trilistUndo.clone()
                    myview.setTriangleList(trilistUndo, viewscale)
                    myview.resetViewToLastTapTriangle()
                }
                previewUndo = null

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
            }
        }

        setCommonFabListener(fab_texplus) {
            myview.textSize += 5f
            myview.setAllTextSize(myview.textSize)
            myview.invalidate()
        }

        setCommonFabListener(fab_texminus) {
            myview.textSize -= 5f
            myview.setAllTextSize(myview.textSize)

            myview.invalidate()
        }

        setCommonFabListener(fab_rot_l) {
            fabRotate(5f, true )
        }

        setCommonFabListener(fab_rot_r) {
            fabRotate(-5f, true )
        }

        setCommonFabListener(fab_numreverse){
            trilistUndo = trianglelist.clone()
            mainViewModel.setMember( deductionMode, trianglelist, myDeductionList )

            whenTriDed({
                if( BuildConfig.DEBUG ){
                    trianglelist = mainViewModel.fabReverse() as TriangleList
                    setListAndResetView( { myview.toLastTapTriangle() } )
                }
            }, {
                myDeductionList = mainViewModel.fabReverse() as DeductionList
                setListAndResetView( { myview.invalidate() } )
            })
        }

        //ここからはビュー操作用とファイルシェア用のFAB、図形を書き換えないのでオートセーブの対象外
        setCommonFabListener(fab_setB,false) {
            myview.trianglelist.isDoubleTap = false
            autoConnection(1)
            findViewById<EditText>(R.id.editLengthB1).requestFocus()
        }

        setCommonFabListener(fab_setC,false) {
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
            myEditor.scroll(-1, getList(deductionMode), editorLine2, myELThird)

            if(!deductionMode) moveTrilist()
            else if( myDeductionList.size() > 0 ){
                myview.myDeductionList.current = myDeductionList.current
                myview.resetViewToCurrentDeduction()
            }
            colorMovementFabs()
            setTitles()
        }

        setCommonFabListener(fab_down,false) {
            myEditor.scroll(1, getList(deductionMode), editorLine2, myELThird)

            if(!deductionMode) moveTrilist()
            else if( myDeductionList.size() > 0 ){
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

        setCommonFabListener(fab_pdfview,false) {
            viewPdf()
        }


        setCommonFabListener(fab_dxfview,false) {
            viewDxf()
        }

        setCommonFabListener(fab_xlsx,false){
            viewXlsx()
        }

        setCommonFabListener(fab_share,false) {
            sendFiles()
        }

        setCommonFabListener(fab_mail,false) {
            sendMail()
        }
    }

    private fun whenTriDed(methodFalse:() -> Unit, methodTrue:() -> Unit ){
        when( deductionMode ){
            false -> methodFalse()
            true -> methodTrue()
        }
    }
    private fun setListByDedMode( moveCenter: Boolean = true ){
        whenTriDed({
            myview.setTriangleList( trianglelist, viewscale, moveCenter )
        },{
            myview.setDeductionList(myDeductionList, viewscale)
        })
    }
    private fun setListAndResetView(resetViewMethod:() -> Unit, moveCenter: Boolean = true ) {
        editorResetBy(getList(deductionMode))
        setListByDedMode( moveCenter )
        resetViewMethod()
    }

    fun setDeductionlist(){
        myview.setDeductionList(myDeductionList, viewscale)
    }

    fun setTrianglelist(){
        myview.setTriangleList(trianglelist, viewscale, false)
    }

    fun flagDeduction(){
        val deduction = myDeductionList.get(parameter.number)
        parameter.pointflag = myview.pressedInModel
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
            trianglelist.rotate(PointXY(0f, 0f), degrees, trianglelist.lastTapNumber, bSeparateFreeMode )
            myDeductionList.rotate(PointXY(0f, 0f), -degrees )
            myview.setTriangleList(trianglelist, viewscale, moveCenter = false, isArrange = !isGesture)
            myview.setDeductionList(myDeductionList, viewscale)
            myview.invalidate()//resetViewToLSTP()
        }
        // ded rotate
        else {
            if( !isRotateDedBoxShape ) return
            val current_deduction_number = myview.myDeductionList.lastTapIndex_+1
            val current_deduction = myDeductionList.get(current_deduction_number)
            current_deduction.rotateShape( current_deduction.point, (-degrees).toDouble() )
            myview.setDeductionList(myDeductionList, viewscale)
            myview.invalidate()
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
        trilistSaving(trianglelist)
        val editmode = deductionMode
        CrashDiagnostics.log("fabReplace: editmode=$editmode, triSize=${trianglelist.size()}, dedSize=${myDeductionList.size()}")

        val inputLines = preloadInputLines( forceParameter )

        // 使用するActivityまたはFragmentに適した参照を渡す
        val strAddLine = getStrAddLineFromActivity(this)  // この`this`はActivityのインスタンスを指す

        when(editmode){
            false -> processTriEditMode( strAddLine.b, strAddLine.c, inputLines.add, inputLines.edit )
            true  -> processDedEditMode( strAddLine.a, inputLines.add, inputLines.edit )
        }

        finalizeReplace()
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
        if (deductionMode) myview.setTriangleList(trianglelist, viewscale)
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
                resetTrianglesBy( inputLineEdit )
                showToast("Rewrite Triangle")
            }
            strAddLineC.isEmpty() -> return
            else -> {
                val wasInitial = trianglelist.size() == 1
                addTriangleBy( inputLineAdd )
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

    private fun processDedEditMode(strTopA: String, readedFirst: InputParameter, readedSecond: InputParameter ) {
        when {
            strTopA.isEmpty() -> {
                resetDeductionsBy(readedSecond)
                showToast("Rewrite Deduction")
                logDeductionPoint(readedSecond.number)
            }
            else -> {
                addDeductionBy(readedFirst)
                showToast("Add Deduction")
                logDeductionPoint(readedFirst.number)
            }
        }
        findViewById<EditText>(R.id.editName1).requestFocus()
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

        val listMax: Int = getList(deductionMode).size()
        val listMin = 1
        val current: Int = getList(deductionMode).retrieveCurrent()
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
        colorFab(fab_share, R.color.colorLime)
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

        // 所属する三角形の判定処理
        val ded = flagDeduction(params)
        if( ded == null ) return false
        myDeductionList.add( ded.clone() )

        myview.setDeductionList(myDeductionList, viewscale)
        myview.trianglelist.dedmapping(myDeductionList, -1)
        lastParams = params

        logFabController()
        return true

    }

    private fun flagDeduction(params: InputParameter): Deduction?{//Params {
        params.point = myview.pressedInModel
        if (params.point == PointXY(0f, 0f)) return null

        //形状の自動判定
        if( params.b > 0f ) params.type = "Box"
        else params.type = "Circle"

        // 所属する三角形の判定処理
        params.pn = myview.trianglelist.isCollide(
            params.point.scale(
                PointXY(
                    1f,
                    -1f
                )
            )
        )

        val ded = Deduction(params)

        if (params.pn != 0) {
            Log.d(
                "Deduction",
                "ptri dedcount" + myview.trianglelist.get(params.pn).dedcount
            )

            val trilistinview = myview.trianglelist
            val parent = trilistinview.get(params.pn)
            Log.d("Deduction", "parent:" + parent.toString() )
            Log.d("Deduction", "params.point:  " + params.point.x + ", " + params.point.y)
            Log.d("Deduction", "params.pointF: " + params.pointflag.x + ", " + params.pointflag.y)

            ded.flag(parent)

            //ビュー空間からモデル空間にする際にY軸を反転する。そこからビュー空間に戻すためにさらにもう一度Y軸反転をかけている。
            //これいらないのでは・・Deductionの管理をビュー空間ベースからモデル空間にすれば
/*                params.ptF = parent.pointUnconnectedSide(
                params.pt.scale(1f,-1f),
                1f,
                -1f,
                PointXY(0f, 0f),
                0.9f
            )*/
        }

        return ded
        //return params
    }

    private fun resetDeductionsBy(params: InputParameter): Boolean {
        if (!validDeduction(params)) {
            Log.d("Deduction", "invalid parameters")
            logParams(params, "reset Dedution")
            return false
        }

        val ded = flagDeduction(params)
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
            //params.numberを正しく管理します。
            val index = params.number

            // インデックスが範囲内であることを確認
            if (index >= 0 && index < myDeductionList.size()) {
                // リスト内の該当するインデックスを置換
                myDeductionList.replace(index, ded)
            } else {
                // indexが範囲外の場合、エラーログを記録して終了する
                Log.e("resetDeductionsBy", "Invalid index: $index for list of size ${myDeductionList.size()}")
                //リストの最後の要素を置き換える例
                myDeductionList.replace(myDeductionList.size() -1, ded)
                //return false
            }
        }
        myview.trianglelist.dedmapping(myDeductionList, -1)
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
        val newTri = createNewTriangle( params, triList.getBy(params.pn) )
        triList.add(newTri, true)
        triList.lastTapNumber = triList.size()
    }
    private fun setUI(){
        setFabColor( fab_undo, R.color.colorLime )
        findViewById<EditText>(R.id.editLengthA1).requestFocus()
    }

    private fun addTriangleBy(params: InputParameter) : Boolean {
        if ( isParamsValid( params ) ) {

            trilistSaving( trianglelist )
            trilistAdd( params, trianglelist )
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
        val hit = list.getTapNumber(point, TAPRANGE)
        if (hit == 0 || list.lastTapSide < 0) {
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
        if (getTriTapNumber(zoomsize) != 0) {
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


    // ActivityResultLauncher の定義
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (DrawingFormat.find(fileType) != null) {
            outState.putString("pendingDrawingFormat", fileType)
            outState.putString("exportFilename", filename)
            outState.putFloat("exportDxfTextSizeMm", pendingDxfTextSizeMm ?: 0f)
            outState.putInt("exportDxfStartNumber", drawingStartNumber)
            outState.putBoolean("exportDxfReverse", isNumberReverse)
        }
    }

    private val saveContent = registerForActivityResult(CreateDocumentWithType()) { uri: Uri? ->
        uri?.let {
            try {
                // 永続的なアクセス権を取得
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )

                // Uri 保存
                prefSetting.edit {
                    putString("uri", uri.toString())
                }

                val format = DrawingFormat.find(fileType)
                if (format != null) {
                    lifecycleScope.launch {
                        val saved = exportDrawing(
                            format, pendingDxfTextSizeMm,
                            open = { contentResolver.openOutputStream(uri) },
                            deleteOnFailure = {
                                if (!android.provider.DocumentsContract.deleteDocument(contentResolver, uri)) {
                                    Log.w("DrawingExport", "Provider declined to delete incomplete drawing")
                                }
                            },
                        )
                        if (saved) showToast(getString(R.string.drawing_saved, format.name))
                    }
                    return@let
                }

                // 保存処理
                contentResolver.openOutputStream(uri)?.use { outputStream ->
                    when (fileType) {
                        "CSV" -> writeCSV(BufferedWriter(OutputStreamWriter(outputStream, "windows-31j")))
                        "PDF" -> savePDF(outputStream)
                        "XLSX" -> {
                            val xlsxWriter = XlsxWriter()
                            xlsxWriter.write(outputStream, trianglelist, myDeductionList, rosenname)
                        }
                        else -> {}
                    }
                }
            } catch (e: IOException) {
                e.printStackTrace()
            } catch (e: SecurityException) {
                e.printStackTrace()
                // 権限取得失敗時の処理
            }
        }
        setTitles()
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
    private fun createNumberInputEditText(): EditText {
        return EditText(this).apply {
            hint = getString(R.string.hintInputTriNumber)
            filters = arrayOf(InputFilter.LengthFilter(3))
            setText(drawingStartNumber.toString())
        }
    }

    private fun createFileName(filePrefix: String): String {
        return "$rosenname ${LocalDate.now()} $filePrefix"
    }

    private fun strDateRosenname(fileprefix: String): String {
        return LocalDate.now().monthValue.toString() + "." + LocalDate.now().dayOfMonth.toString() + " " + rosenname + fileprefix
    }

    private fun viewPdf(){
        val PRIVATE_FILENAME_PDF = "privateTrilist.pdf"
        LocalFileViewer(this).view(::savePdfToPrivate, PRIVATE_FILENAME_PDF, ::getAppLocalFile,"application/pdf" )
    }

    private fun viewDxf() {
        chooseDxfTextSize { mm ->
            lifecycleScope.launch {
                val pages = mutableListOf<String>()
                // 保持した紙面レイアウトのページを書き出して開く (同じ図面なら計算し直さない)
                val ready = exportWith("DXF", mm, ::heldPaperLayout, { layout, out ->
                    for ((number, content) in layout.sheets) {
                        val name = "preview-paper-mm-$number.dxf"
                        openFileOutput(name, MODE_PRIVATE).bufferedWriter(charset("windows-31j")).use { it.write(content) }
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
            val ready = withDrawingProgress(getString(R.string.drawing_exporting, "XLSX")) {
                drawingExport.export(
                    snapshot = { Triple(trianglelist.clone(), myDeductionList.clone(), rosenname) },
                    createWriter = { it },
                    open = { openFileOutput(PRIVATE_FILENAME_XLSX, MODE_PRIVATE) },
                    write = { (triangles, deductions, route), out ->
                        XlsxWriter().write(out, triangles, deductions, route)
                    },
                    deleteOnFailure = { deleteFile(PRIVATE_FILENAME_XLSX) },
                    progress = {},
                )
            }
            if (checkDrawingExport(ready, "XLSX")) {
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

    private fun sendMail(){
        Log.d("SendMail", "begin" )

        showDialogInputZumenTitles("Send Mail", {
            showFileTypeSelectionDialog( {
                prepareAttachments(::launchMailChooser)
            } )
        } )
    }

    private fun launchMailChooser(uris: ArrayList<Uri>) {
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE)
        intent.putExtra(Intent.EXTRA_STREAM, uris)
        intent.type = "message/rfc822"
        try {
            sendMailLauncher.launch(Intent.createChooser(intent, "Choose an email app"))
        } catch (e: ActivityNotFoundException) {
            Log.d("SendMail", "No email app installed.")
            Toast.makeText(this, "No email app installed.", Toast.LENGTH_LONG).show()
        }
    }

    private fun getAppLocalFile(context: Context, filename: String) :Uri {
        val newFile = File(context.filesDir, filename)
        return if (newFile.exists())
            getUriForFile(context, BuildConfig.APPLICATION_ID + ".fileprovider", newFile)
        else Uri.EMPTY
    }


    val fileTypes = shareFileExtensions.toTypedArray()

    private fun showFileTypeSelectionDialog(onComplete: () -> Unit ) {
        val checkedItems = loadListFromFile()
        val initialSelection = fileTypes.filterIndexed { index, _ -> checkedItems.getOrNull(index) == true }.toSet()
        val dialog = AlertDialog.Builder(this).create()
        dialog.setView(createShareFileTypesView(
            context = this,
            initialSelection = initialSelection,
            onConfirm = { selected ->
                dialog.dismiss()
                handleSelectedFileTypes(fileTypes.filter { it in selected }, onComplete)
                saveListToFile(fileTypes.map { it in selected })
            },
            onCancel = { dialog.dismiss() },
        ))
        // ダイアログの窓は Activity の木の外にあるので、Compose が使う lifecycle を明示的に渡す。
        dialog.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
        }
        dialog.show()
    }

    private fun handleSelectedFileTypes(selectedFileTypes: List<String>, onComplete: () -> Unit ) {
        // 選択されたファイルタイプに対する処理をここに記述
        // 例: 選択されたファイルタイプをログに出力
        shareFiles.clear()
        var i = 0
        selectedFileTypes.forEach { fileType ->
            shareFiles.add( strDateRosenname(fileType) )
            Log.d("SelectedFileType", fileType)
            Log.d("SelectedFileType", shareFiles[i] )
            i++
        }
        // 必要に応じて他の処理を追加
        onComplete()
    }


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

    private fun sendFiles(){

        //先に路線名を決めてもらう（削除する為のファイル名が変わる）
        showDialogInputZumenTitles("Share Files", {
            showFileTypeSelectionDialog { prepareAttachments(::launchShareChooser) }
        } )

    }

    private fun prepareAttachments(launch: (ArrayList<Uri>) -> Unit) {
        val files = shareFiles.toList()
        if (files.any { it.endsWith(".dxf") }) {
            chooseDxfTextSize { withShareUris(files, it, launch) }
        } else {
            withShareUris(files, null, launch)
        }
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
        // ファイル名のリストをループして各ファイルのURIを取得
        for (fileName in fileNames) {
            val newFile = File(filesDir, fileName)
            // 常に現在のモデルから作り直す (古い中身を送らないため)。図面は withDrawingsReady が裏で書き出し済み
            if (DrawingFormat.find(fileName.substringAfterLast('.')) == null) saveToPrivate(fileName)
            if(newFile.exists())
            {
                val uri = getAppLocalFile(this, fileName)
                shareUris.add(uri)
                uris.add(uri)
                Log.d("ShareFiles", "$fileName saved and URI obtained.")
            }
            else
            {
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
                val format = DrawingFormat.find(file.substringAfterLast('.')) ?: continue
                val ready = exportDrawing(
                    format, textSizeMm,
                    open = { openFileOutput(file, Context.MODE_PRIVATE) },
                    // 内部ファイルは次回上書きし、失敗時は外部に渡さない。
                    deleteOnFailure = {},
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

    private suspend fun <W : com.jpaver.trianglelist.datamanager.DrawingFileWriter> exportDrawing(
        format: DrawingFormat<W>,
        textSizeMm: Float?,
        open: () -> OutputStream?,
        deleteOnFailure: () -> Unit,
    ): Boolean =
        // DXF は保持した紙面レイアウトから書く (同じ図面なら比較プレビューの計算をそのまま使う)
        if (format === DrawingFormat.DXF) exportWith(format.name, textSizeMm, ::heldPaperLayout, ::writeHeldDxf, open, deleteOnFailure)
        else exportWith(format.name, textSizeMm, { it.writer(format) }, format.write, open, deleteOnFailure)

    private suspend fun <T> exportWith(
        formatName: String,
        textSizeMm: Float?,
        createWriter: (DrawingSnapshot) -> T,
        write: (T, OutputStream) -> Unit,
        open: () -> OutputStream?,
        deleteOnFailure: () -> Unit,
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
            snapshot = {
                DrawingSnapshot(
                    trianglelist, myDeductionList, rStr, titleTriStr, titleDedStr,
                    koujiname, rosenname, gyousyaname, zumennum, drawingStartNumber, isNumberReverse,
                    filename, myview.drawingTextScale(), textSizeMm, myview.isDebug_,
                    singleBandPerSheet = passedPaperGate()?.singleBandPerSheet ?: !autoLayoutPassStore.hasActivePass(),
                )
            },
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
        )
        return checkDrawingExport(result, formatName)
    }

    private fun checkDrawingExport(result: ExportResult, format: String): Boolean {
        val error = when (result) {
            ExportResult.Success -> return true
            ExportResult.OutOfMemory -> getString(R.string.drawing_export_out_of_memory)
            is ExportResult.Failed -> {
                Log.e("DrawingExport", "Export failed", result.cause)
                result.cause.message ?: result.cause.javaClass.simpleName
            }
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setMessage(getString(R.string.drawing_export_failed, format, error))
            .setPositiveButton(android.R.string.ok, null)
            .show()
        return false
    }

    private fun savePDF(out: OutputStream){
        // 関門を通っていれば、保持した紙面のページをそのまま PDF にする (DXF と同じ割り付け・配置)。
        passedPaperGate()?.let { p ->
            val sheets = heldPaperLayout(drawingSnapshot(p)).sheets.values.toList()
            if (sheets.isNotEmpty()) {
                DxfPreviewRenderer.writePdf(sheets, out)
                return
            }
        }
        // 書き出す前にモデルの配置を確定させる (冪等)。画面 (MyView.setTriangleList) が
        // 既に確定させているのが通常だが、**画面を経由せずに書き出す経路があっても
        // 図面が崩れない**ようにここでも呼ぶ ── 配置が view 側の呼び出しに依存したままだと、
        // 画面更新のタイミング次第で書き出しの中身が変わる (2026-08-27)
        trianglelist.arrangeLabelsForDrawing(myview.drawingTextScale())
        val writer = PdfWriter(
                trianglelist.getPrintScale(1f),
                trianglelist
        )
        writer.out_ = out
        writer.deductionList_ = myDeductionList

        // 0.5 = 元 JIS 物理基準 0.4 (= paper 3.5mm 文字 / pt 換算) を目視 +25% 調整した値。 詳細は ADR 0001。
        writer.textscale_ = myview.textSize * 0.5f / writer.printScale_
        writer.initPaints()
        writer.titleTri_ = titleTriStr
        writer.titleDed_ = titleDedStr
        writer.zumeninfo = rStr
        writer.setNames(koujiname, rosenname, gyousyaname, zumennum)

        //my_view.isAreaOff_ = false
        writer.isRulerOff_ = true

        writer.startNewPage(
                writer.sizeX_.toInt(),
                writer.sizeY_.toInt(),
                writer.currentPageIndex_
        )
        writer.translateCenter()

        val viewPointer =
        myview.drawPDF(
                writer,
                writer.currentCanvas_,
                writer.paintTri_,
                writer.paintTexS_,
                writer.paintRed_,
                writer.textscale_,//my_view.myTriangleList.getPrintTextScale(my_view.myScale, "pdf"),
                experience
        )

        // translate back by view pointer
        writer.translate(writer.currentCanvas_, -viewPointer.x.toFloat(), -viewPointer.y.toFloat())
        writer.writeTitleFrame(writer.currentCanvas_)
        writer.closeCurrentPage()

        //writer.writeAllCalcSheets()

        writer.closeDocAndStream()
    }

    //endregion

    //region File Private Save and Load
    private fun createNew(){
        CrashDiagnostics.log("createNew: resetting to initial triangle")
        val tri = Triangle(5f, 5f, 5f,
            PointXY(0f, 0f), 0f)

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
        try {
            openFileOutput(filename, MODE_PRIVATE).use { savePDF(it) }
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    private fun saveXlsxToPrivate(filename: String = "privateTrilist.xlsx"){
        Log.d("FileSave", "saveXlsxToPrivate: filename=$filename")
        try {
            XlsxWriter().write( openFileOutput(filename, MODE_PRIVATE ), trianglelist, myDeductionList, rosenname )
        } catch (e: IOException) {
            e.printStackTrace()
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
            writer.write(bakeCsvText())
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
            CrashDiagnostics.checkInvariants(trianglelist)
            setTitles()
            BufferedWriter(OutputStreamWriter(openFileOutput(filename, MODE_PRIVATE), "windows-31j")).use { writer ->
                val isSaved = writeCSV(writer)
                if (isSaved) {
                    isCSVsavedToPrivate = true
                    lastSavedCsvName = filename
                }
                return isSaved
            }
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
        val text = try { reader.readText() } catch (e: Exception) { return false }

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
        if (restoring) {
            if (trilist.size() == 0) return false
            if (doc.figureRows.none { it.chunks.firstOrNull() == "Rectangle" } &&
                trilist.size() != doc.figureRows.size) return false
        }
        val dedlist = CsvCodec.buildDeductions(doc, viewscale)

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
    private fun setEditLists(trilist: TriangleList, dedlist: DeductionList){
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
        myview.setDeductionList(myDeductionList, viewscale)
        myview.setTriangleList(trianglelist, viewscale, restoreLabels = true)
        myview.resetViewToLastTapTriangle()

        Log.d( "FileLoader", "my_view.setTriangleList: " + myview.trianglelist.size() )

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
            bindListsToView()
            return
        }
        session.isRestored = true
        CrashDiagnostics.log("resumeCSV: restoring from $PrivateCSVFileName")

        val filepath = this.filesDir.absolutePath + "/" + PrivateCSVFileName
        val file = File(filepath)
        if( !file.exists() ) {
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
        session.protectOriginalCsv = !moved
        session.lastSavedCsv = null
        deductionMode = false
        turnToBlankTrilistUndo()
        createNew()
        if (moved) flushAutosave()
        Toast.makeText(this, if (moved) R.string.restore_recovered else R.string.restore_protected,
            Toast.LENGTH_LONG).show()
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
    private fun handleIncomingIntent(incoming: Intent?) {
        incoming ?: return
        when (incoming.action) {
            Intent.ACTION_SEND -> {
                val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    incoming.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                }
                uri?.let { processCsvUri(it) }
            }
            Intent.ACTION_VIEW -> {
                incoming.data?.let { processCsvUri(it) }
            }
        }
    }

    private fun processCsvUri(uri: Uri) {
        // CSV ファイル以外は無視
        val fileName = getFileName(uri)
        if (!fileName.endsWith(".csv", ignoreCase = true)) return
        try {
            loadFileWithEncoding(uri) { reader ->
                parseCSV(reader)
                setTitles()
            }
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }
    // ---------------------------------------------

} // end of class
