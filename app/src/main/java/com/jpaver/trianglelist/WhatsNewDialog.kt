package com.jpaver.trianglelist

import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.edit
import androidx.preference.PreferenceManager

private const val PREF_WHATS_NEW_VERSION = "whats_new_seen_version"

internal fun MainActivity.showWhatsNewIfNeeded() {
    if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) return
    val prefs = PreferenceManager.getDefaultSharedPreferences(this)
    val seen = prefs.getInt(PREF_WHATS_NEW_VERSION, 0)
    if (seen >= BuildConfig.VERSION_CODE) return
    prefs.edit { putInt(PREF_WHATS_NEW_VERSION, BuildConfig.VERSION_CODE) }
    showWhatsNewDialog()
}

internal fun MainActivity.showWhatsNewDialog(): Dialog? {
    if (isFinishing || isDestroyed) return null
    val d = resources.displayMetrics.density
    fun dp(v: Int) = (v * d).toInt()

    val dialog = Dialog(this)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

    val card = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = 20f * d
        }
        clipToOutline = true
    }

    val header = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(18), dp(20), dp(18))
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF0D47A1.toInt(), 0xFF1976D2.toInt(), 0xFF00897B.toInt()),
        ).apply {
            cornerRadii = floatArrayOf(20f * d, 20f * d, 20f * d, 20f * d, 0f, 0f, 0f, 0f)
        }
    }
    val badge = TextView(this).apply {
        text = "NEW  v${BuildConfig.VERSION_NAME}"
        setTextColor(Color.WHITE)
        textSize = 11f
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(10), dp(3), dp(10), dp(3))
        background = GradientDrawable().apply {
            setColor(0x33FFFFFF)
            cornerRadius = 50f * d
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    val headline = TextView(this).apply {
        text = "図面の入力と出力が\nもっと速く、見やすくなりました"
        setTextColor(Color.WHITE)
        textSize = 19f
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(8), 0, 0)
    }
    header.addView(badge)
    header.addView(headline)
    card.addView(header)

    val list = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(6))
    }
    val items = listOf(
        Triple("📐", "通常表示の寸法ラベル自動配置", "画面の文字サイズでも重なりを抑えて見やすく配置"),
        Triple("⌨️", "Enter / 完了キーでそのまま確定", "辺長を入力して完了を押すだけで図形を追加・更新"),
        Triple("📄", "図面出力＆現場設定が1画面に整理", "文字サイズと形式を上に配置。工事名・路線名の履歴辞書つき"),
        Triple("🎨", "レイアウト表示のまま軽快に編集", "塗り色と選択ハイライトを保ってスムーズに追従"),
    )
    items.forEachIndexed { idx, (icon, title, detail) ->
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(0xFFF3F6FA.toInt())
                cornerRadius = 12f * d
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { if (idx > 0) topMargin = dp(8) }
        }
        val iconView = TextView(this).apply {
            text = icon
            textSize = 20f
            setPadding(0, 0, dp(10), 0)
        }
        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(TextView(this).apply {
            text = title
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF1A2332.toInt())
        })
        textCol.addView(TextView(this).apply {
            text = detail
            textSize = 12f
            setTextColor(0xFF526075.toInt())
        })
        row.addView(iconView)
        row.addView(textCol)
        list.addView(row)
    }
    card.addView(ScrollView(this).apply { addView(list) })

    val actions = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(8), dp(14), dp(12))
    }
    val guideBtn = Button(this, null, android.R.attr.borderlessButtonStyle).apply {
        text = "操作ガイド"
        contentDescription = "whats_new_guide"
        isAllCaps = false
        setTextColor(0xFF1565C0.toInt())
        setOnClickListener {
            dialog.dismiss()
            showQuickGuideDialog()
        }
    }
    val okBtn = Button(this).apply {
        text = "使ってみる"
        contentDescription = "whats_new_close"
        isAllCaps = false
        setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(18), dp(8), dp(18), dp(8))
        background = GradientDrawable().apply {
            setColor(0xFF1565C0.toInt())
            cornerRadius = 10f * d
        }
        setOnClickListener { dialog.dismiss() }
    }
    actions.addView(guideBtn)
    actions.addView(okBtn)
    card.addView(actions)

    dialog.setContentView(card)
    dialog.show()
    dialog.window?.setLayout(
        (resources.displayMetrics.widthPixels * 0.92f).toInt(),
        ViewGroup.LayoutParams.WRAP_CONTENT,
    )
    return dialog
}
