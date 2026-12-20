package com.jpaver.trianglelist

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.widget.EditText
import android.widget.LinearLayout
import android.app.AlertDialog
import androidx.preference.PreferenceManager
import com.jpaver.trianglelist.datamanager.PaperOutputForm
import com.jpaver.trianglelist.preview.PaperOutput
import com.jpaver.trianglelist.preview.PaperOutputState
import org.json.JSONArray
import org.json.JSONObject

internal data class ProjectOutputPreset(
    val name: String,
    val project: String,
    val route: String,
    val contractor: String,
    val formats: Set<String>,
    val filenamePrefix: String,
) {
    fun applyTo(form: PaperOutputForm) =
        form.copy(project = project, route = route, contractor = contractor)
}

internal class ProjectOutputSettings(private val prefs: SharedPreferences) {
    fun presets(): List<ProjectOutputPreset> = runCatching {
        val items = JSONArray(prefs.getString(KEY, "[]") ?: "[]")
        (0 until items.length()).map { index ->
            val item = items.getJSONObject(index)
            val formats = item.getJSONArray("formats")
            ProjectOutputPreset(
                item.getString("name"), item.getString("project"), item.getString("route"),
                item.getString("contractor"),
                (0 until formats.length()).map(formats::getString).toSet().intersect(PaperOutput.formats.toSet()),
                item.getString("prefix"),
            )
        }
    }.getOrDefault(emptyList())

    fun save(preset: ProjectOutputPreset) {
        write(presets().filterNot { it.name == preset.name } + preset)
    }

    fun delete(name: String) {
        write(presets().filterNot { it.name == name })
    }

    fun history(fieldKey: String): List<String> = runCatching {
        val arr = JSONArray(prefs.getString("$HISTORY_PREFIX$fieldKey", "[]") ?: "[]")
        (0 until arr.length()).map { arr.getString(it) }.filter { it.isNotBlank() }
    }.getOrDefault(emptyList())

    fun recordForm(form: PaperOutputForm) {
        recordField("project", form.project)
        recordField("route", form.route)
        recordField("contractor", form.contractor)
    }

    private fun recordField(fieldKey: String, value: String) {
        val v = value.trim()
        if (v.isEmpty()) return
        val next = (listOf(v) + history(fieldKey).filterNot { it == v }).take(MAX_HISTORY)
        prefs.edit().putString("$HISTORY_PREFIX$fieldKey", JSONArray(next).toString()).apply()
    }

    private fun write(presets: List<ProjectOutputPreset>) {
        val items = JSONArray()
        for (preset in presets.sortedBy { it.name }) {
            items.put(JSONObject().apply {
                put("name", preset.name)
                put("project", preset.project)
                put("route", preset.route)
                put("contractor", preset.contractor)
                put("formats", JSONArray(preset.formats.toList()))
                put("prefix", preset.filenamePrefix)
            })
        }
        prefs.edit().putString(KEY, items.toString()).apply()
    }

    companion object {
        private const val KEY = "project_output_settings"
        private const val HISTORY_PREFIX = "project_output_history_"
        private const val MAX_HISTORY = 15
    }
}

internal fun MainActivity.showProjectOutputSettings(
    state: PaperOutputState,
    applyPreset: (ProjectOutputPreset) -> Unit,
    onTitleApplied: () -> Unit = {},
) {
    val store = ProjectOutputSettings(PreferenceManager.getDefaultSharedPreferences(this))
    val presets = store.presets()
    val projectHistory = store.history("project")
    val routeHistory = store.history("route")
    val contractorHistory = store.history("contractor")

    val density = resources.displayMetrics.density
    val pad = (16 * density).toInt()
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, (8 * density).toInt(), pad, 0)
    }

    fun addHistoryRow(labelText: String, initial: String, desc: String, history: List<String>): EditText {
        val label = android.widget.TextView(this).apply {
            text = labelText
            textSize = 12f
        }
        val edit = EditText(this).apply {
            setSingleLine()
            setText(initial)
            contentDescription = desc
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val dropBtn = android.widget.Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = "▼(${history.size})"
            isAllCaps = false
            setOnClickListener { anchor ->
                if (history.isEmpty()) {
                    android.widget.Toast.makeText(this@showProjectOutputSettings, "履歴がまだありません", android.widget.Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val popup = android.widget.PopupMenu(this@showProjectOutputSettings, anchor)
                history.forEachIndexed { idx, item -> popup.menu.add(0, idx, idx, item) }
                popup.setOnMenuItemClickListener { menuItem ->
                    edit.setText(history[menuItem.itemId])
                    true
                }
                popup.show()
            }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(edit)
            addView(dropBtn)
        }
        root.addView(label)
        root.addView(row)
        return edit
    }

    val projectEdit = addHistoryRow("工事名", state.form.project, "project_input", projectHistory)
    val routeEdit = addHistoryRow("路線名", state.form.route, "route_input", routeHistory)
    val contractorEdit = addHistoryRow("施工者名", state.form.contractor, "contractor_input", contractorHistory)

    val numberLabel = android.widget.TextView(this).apply {
        text = "図面番号"
        textSize = 12f
    }
    val numberEdit = EditText(this).apply {
        setSingleLine()
        setText(state.form.number)
        contentDescription = "number_input"
    }
    root.addView(numberLabel)
    root.addView(numberEdit)

    fun saveCurrent() {
        val currentForm = state.form.copy(
            project = projectEdit.text.toString().take(50),
            route = routeEdit.text.toString().take(50),
            contractor = contractorEdit.text.toString().take(50),
            number = numberEdit.text.toString().take(50),
        )
        state.form = currentForm
        val name = EditText(this).apply {
            setSingleLine()
            setHint(R.string.project_output_name)
            setText(currentForm.project)
        }
        val prefix = EditText(this).apply {
            setSingleLine()
            setHint(R.string.project_output_prefix)
            setText(state.filenamePrefix)
        }
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val margin = (24 * density).toInt()
            setPadding(margin, 0, margin, 0)
            addView(name)
            addView(prefix)
        }
        val editor = AlertDialog.Builder(this)
            .setTitle(R.string.project_output_save_current)
            .setView(fields)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .show()
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val label = name.text.toString().trim()
            val filePrefix = prefix.text.toString().trim()
            if (label.isEmpty() || label.length > 50) {
                name.error = getString(R.string.project_output_name_error)
                return@setOnClickListener
            }
            if (filePrefix.length > 24 || filePrefix.any { it.isISOControl() || it in "/\\:*?\"<>|" } ||
                (filePrefix.isNotEmpty() && filePrefix.all { it == '.' })
            ) {
                prefix.error = getString(R.string.project_output_prefix_error)
                return@setOnClickListener
            }
            val preset = ProjectOutputPreset(label, currentForm.project, currentForm.route, currentForm.contractor, state.formats, filePrefix)
            fun save() {
                store.save(preset)
                store.recordForm(currentForm)
                applyPreset(preset)
                editor.dismiss()
            }
            if (presets.any { it.name == label }) {
                AlertDialog.Builder(this)
                    .setMessage(getString(R.string.project_output_replace, label))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ -> save() }
                    .show()
            } else save()
        }
    }

    if (BuildConfig.FLAVOR != "free") {
        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (8 * density).toInt(), 0, 0)
        }
        val loadBtn = android.widget.Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = "プリセット(${presets.size}) ▼"
            contentDescription = "preset_load_btn"
            isAllCaps = false
            setOnClickListener { anchor ->
                if (presets.isEmpty()) {
                    android.widget.Toast.makeText(this@showProjectOutputSettings, R.string.project_output_empty, android.widget.Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val popup = android.widget.PopupMenu(this@showProjectOutputSettings, anchor)
                presets.forEachIndexed { idx, p -> popup.menu.add(0, idx, idx, p.name) }
                popup.setOnMenuItemClickListener { menuItem ->
                    val picked = presets[menuItem.itemId]
                    projectEdit.setText(picked.project)
                    routeEdit.setText(picked.route)
                    contractorEdit.setText(picked.contractor)
                    applyPreset(picked)
                    true
                }
                popup.show()
            }
        }
        val saveBtn = android.widget.Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = "辞書保存"
            isAllCaps = false
            setOnClickListener { saveCurrent() }
        }
        val delBtn = android.widget.Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = "削除"
            isAllCaps = false
            isEnabled = presets.isNotEmpty()
            setOnClickListener {
                val names = presets.map { it.name }.toTypedArray()
                AlertDialog.Builder(this@showProjectOutputSettings)
                    .setTitle(R.string.project_output_delete)
                    .setItems(names) { _, index ->
                        AlertDialog.Builder(this@showProjectOutputSettings)
                            .setMessage(getString(R.string.project_output_delete_confirm, names[index]))
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(android.R.string.ok) { _, _ -> store.delete(names[index]) }
                            .show()
                    }
                    .show()
            }
        }
        presetRow.addView(loadBtn)
        presetRow.addView(saveBtn)
        presetRow.addView(delBtn)
        root.addView(presetRow)
    }

    val scroll = android.widget.ScrollView(this).apply { addView(root) }
    AlertDialog.Builder(this)
        .setTitle(R.string.project_output_settings)
        .setView(scroll)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(android.R.string.ok) { _, _ ->
            val updated = state.form.copy(
                project = projectEdit.text.toString().take(50),
                route = routeEdit.text.toString().take(50),
                contractor = contractorEdit.text.toString().take(50),
                number = numberEdit.text.toString().take(50),
            )
            state.form = updated
            store.recordForm(updated)
            onTitleApplied()
        }
        .show()
}
