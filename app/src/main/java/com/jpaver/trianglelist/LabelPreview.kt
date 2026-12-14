package com.jpaver.trianglelist

import android.content.SharedPreferences
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.jpaver.trianglelist.databinding.LabelPreviewBinding
import com.jpaver.trianglelist.editmodel.DimAligns
import com.jpaver.trianglelist.editmodel.TriangleList
import com.jpaver.trianglelist.label.LabelArrange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class LabelPreview(
    private val activity: MainActivity,
    private val view: MyView,
    private val prefs: SharedPreferences,
    private val model: () -> TriangleList,
    private val commit: (TriangleList, TriangleList) -> Unit
) {
    private val host = activity.findViewById<FrameLayout>(android.R.id.content)
    private val shield = View(activity).apply {
        isClickable = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val card = LabelPreviewBinding.inflate(activity.layoutInflater, host, false)
    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = dismiss()
    }
    private var original: TriangleList? = null
    private var adjusted: TriangleList? = null
    private var rendered: TriangleList? = null
    private var source: TriangleList? = null
    private var task: Job? = null
    private var moved = emptyMap<Int, Set<Int>>()
    private val reposition = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        positionControls()
    }

    private fun positionControls(insets: androidx.core.view.WindowInsetsCompat? = androidx.core.view.ViewCompat.getRootWindowInsets(host)) {
        val parent = IntArray(2)
        val canvas = IntArray(2)
        host.getLocationOnScreen(parent)
        view.getLocationOnScreen(canvas)
        val top = (canvas[1] - parent[1]).coerceAtLeast(0)
        if (shield.parent != null && shield.layoutParams.height != top) {
            shield.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, top)
        }
        val params = card.root.layoutParams as? FrameLayout.LayoutParams ?: return
        val landscape = host.width > host.height
        val gravity = android.view.Gravity.BOTTOM or
            (if (landscape) android.view.Gravity.END else android.view.Gravity.CENTER_HORIZONTAL)
        val dp = activity.resources.displayMetrics.density
        val bottom = insets?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or
            androidx.core.view.WindowInsetsCompat.Type.ime())?.bottom ?: 0
        val width = minOf(if (landscape) minOf((350 * dp).toInt(), host.width / 2) else (480 * dp).toInt(), host.width - params.leftMargin - params.rightMargin)
        val margin = bottom + (12 * dp).toInt()
        if (width > 0 && (params.gravity != gravity || params.width != width || params.bottomMargin != margin)) {
            params.gravity = gravity
            params.width = width
            params.bottomMargin = margin
            card.root.layoutParams = params
        }
    }

    private val seen = "label_preview_seen_v1"
    val active get() = original != null
    val isShowing get() = card.root.parent != null

    init {
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(card.root) { _, insets ->
            if (card.root.parent != null) positionControls(insets)
            insets
        }
        activity.onBackPressedDispatcher.addCallback(activity, back)
        card.previewCancel.setOnClickListener {
            prefs.edit().putBoolean(seen, true).apply()
            dismiss()
        }
        card.previewApply.setOnClickListener {
            if (!active) start()
            else adjusted?.let { result ->
                if (source === model()) {
                    val previous = checkNotNull(original)
                    close()
                    commit(result, previous)
                } else dismiss()
            }
        }
        card.previewBefore.setOnClickListener { display(false) }
        card.previewAfter.setOnClickListener { display(true) }
        card.previewKeep.setOnCheckedChangeListener { _, _ -> if (active) calculate() }
    }

    fun offer() {
        if (card.root.parent != null || active || model().size() < 2 || prefs.getBoolean(seen, false)) return
        // Ignore / leaving the app counts as having seen the offer; do not interrupt every launch.
        prefs.edit().putBoolean(seen, true).apply()
        show()
    }

    private fun show() {
        if (card.root.parent == null) {
            host.addView(card.root)
            host.addOnLayoutChangeListener(reposition)
            view.addOnLayoutChangeListener(reposition)
            positionControls()
        }
        back.isEnabled = true
    }

    fun start() {
        if (active) return
        if (model().size() == 0) {
            activity.showToast(activity.getString(R.string.preview_empty))
            return
        }
        prefs.edit().putBoolean(seen, true).apply()
        activity.currentFocus?.clearFocus()
        androidx.core.view.WindowCompat.getInsetsController(activity.window, view)
            .hide(androidx.core.view.WindowInsetsCompat.Type.ime())
        show()
        card.previewKeep.isChecked = true
        source = model()
        original = view.trianglelist
        host.addView(shield, host.indexOfChild(card.root), FrameLayout.LayoutParams(-1, 0))
        positionControls()
        view.previewActive = true
        activity.findViewById<View>(R.id.fab_table).visibility = View.INVISIBLE
        card.previewTitle.setText(R.string.preview_title)
        card.previewCancel.setText(R.string.preview_cancel)
        card.previewApply.setText(R.string.preview_apply)
        card.previewSwitch.isVisible = true
        card.previewKeep.isVisible = (1..model().size()).any { i ->
            val t = model()[i]
            t.pointNumber.flag.isMovedByUser || t.dim.flag.any { it.isMovedByUser }
        }
        calculate()
    }

    private fun calculate() {
        task?.cancel()
        adjusted = null
        rendered = null
        moved = emptyMap()
        display(false)
        card.previewHint.setText(R.string.preview_busy)
        val before = model().clone()
        val keep = card.previewKeep.isChecked
        val size = view.drawingTextScale()
        task = activity.lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.Default) { arrangePreview(before, size, keep) }
                if (source !== model()) return@launch dismiss()
                adjusted = result
                val screen = result.clone().attachToTheView(
                    scale = view.myScale, ts = view.paintTexS.textSize, isArrangePointNumbers = true
                )
                rendered = screen
                moved = changedLabels(checkNotNull(original), screen)
                card.previewHint.text = if (moved.isEmpty()) activity.getString(R.string.preview_same)
                    else activity.getString(R.string.preview_changed, moved.values.sumOf { it.size })
                display(true)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                android.util.Log.e("LabelPreview", "Layout calculation failed", error)
                adjusted = null
                display(false)
                card.previewHint.setText(R.string.preview_failed)
            }
        }
    }

    private fun display(after: Boolean) {
        val baseline = original ?: return
        if (after && adjusted == null) return
        view.trianglelist = if (after) checkNotNull(rendered) else baseline
        view.previewChanges = if (after) moved else emptyMap()
        view.invalidate()
        card.previewBefore.isSelected = !after
        card.previewAfter.isSelected = after
        card.previewAfter.isEnabled = adjusted != null
        card.previewApply.isEnabled = after && moved.isNotEmpty()
        for (button in listOf(card.previewAfter, card.previewApply)) {
            button.alpha = if (button.isEnabled) 1f else 0.45f
        }
    }

    fun dismiss() {
        if (card.root.parent == null) return
        if (source === model()) original?.let { view.trianglelist = it }
        close()
    }

    private fun close() {
        task?.cancel()
        if (active) activity.findViewById<View>(R.id.fab_table).visibility = View.VISIBLE
        view.previewActive = false
        view.previewChanges = emptyMap()
        view.invalidate()
        source = null
        rendered = null
        original = null
        adjusted = null
        back.isEnabled = false
        view.removeOnLayoutChangeListener(reposition)
        host.removeOnLayoutChangeListener(reposition)
        host.removeView(shield)
        host.removeView(card.root)
    }
}

internal fun arrangePreview(before: TriangleList, size: Float, keep: Boolean): TriangleList {
    require(size > 0)
    val after = before.clone()
    check(after.size() == before.size())
    if (!keep) after.forEach { triangle ->
        triangle.dim.flag.forEach { it.isMovedByUser = false }
        if (triangle.pointNumber.flag.isMovedByUser) {
            triangle.pointNumber.flag.isMovedByUser = false
            triangle.pointNumber.flag.isEscaped = true
        }
    }
    after.arrangePointNumbers()
    LabelArrange.run(after, size, enabled = true)
    after.forEach { t ->
        val old = before[t.mynumber]
        if (keep) {
            // The solver treats a manual position as a preference. The preview promises a lock.
            fun preserve(value: DimAligns, previous: DimAligns) {
                if (old.dim.flag[0].isMovedByUser) value.a = previous.a
                if (old.dim.flag[1].isMovedByUser) value.b = previous.b
                if (old.dim.flag[2].isMovedByUser) value.c = previous.c
            }
            preserve(t.dimHorizontal, old.dimHorizontal)
            preserve(t.dimSlide, old.dimSlide)
            preserve(t.dimLift, old.dimLift)
        }
        t.setDimPath(size)
        t.setDimPoint()
    }
    return after
}

internal fun changedLabels(before: TriangleList, after: TriangleList): Map<Int, Set<Int>> = buildMap {
    after.forEach { t ->
        val old = before[t.mynumber]
        val changed = mutableSetOf<Int>()
        fun compare(x: DimAligns, y: DimAligns) {
            if (x.a != y.a) changed.add(0)
            if (x.b != y.b) changed.add(1)
            if (x.c != y.c) changed.add(2)
        }
        compare(t.dimHorizontal, old.dimHorizontal)
        compare(t.dimSlide, old.dimSlide)
        compare(t.dimLift, old.dimLift)
        if (t.pointnumber.lengthTo(old.pointnumber) > 0.5 ||
            !t.pointNumberLeaderTip.contentEquals(old.pointNumberLeaderTip)) changed.add(-1)
        if (t.mynumber != 1 && t.connectionSide <= 2 && t.cParam_.type == 0) changed.remove(0)
        if (changed.isNotEmpty()) put(t.mynumber, changed)
    }
}

internal fun TriangleList.copyLabelsFrom(other: TriangleList) {
    require(size() == other.size())
    forEach { t ->
        val src = other[t.mynumber]
        t.dim = src.dim.cloneFor(t)
        t.dimSlide = src.dimSlide.copy()
        t.dimLift = src.dimLift.copy()
        t.pointNumber = src.pointNumber.clone()
        t.pointnumber = src.pointnumber.clone()
        t.pointNumberLeaderTip = src.pointNumberLeaderTip?.copyOf()
        t.setDimPath(src.dimHeight)
        t.setDimPoint()
    }
}
