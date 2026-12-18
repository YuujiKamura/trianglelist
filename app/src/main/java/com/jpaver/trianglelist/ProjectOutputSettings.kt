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
    }
}

internal fun MainActivity.showProjectOutputSettings(
    state: PaperOutputState,
    applyPreset: (ProjectOutputPreset) -> Unit,
) {
    if (BuildConfig.FLAVOR == "free") {
        AlertDialog.Builder(this)
            .setTitle(R.string.project_output_settings)
            .setMessage(R.string.project_output_full_message)
            .setPositiveButton(R.string.project_output_open_full) { _, _ ->
                val pkg = "com.paver.myapplication"
                val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
                val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))
                try {
                    startActivity(market)
                } catch (_: ActivityNotFoundException) {
                    if (runCatching { startActivity(web) }.isFailure) {
                        android.widget.Toast.makeText(this, R.string.project_output_store_unavailable, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        return
    }

    val store = ProjectOutputSettings(PreferenceManager.getDefaultSharedPreferences(this))
    val presets = store.presets()
    fun saveCurrent() {
        val name = EditText(this).apply {
            setSingleLine()
            setHint(R.string.project_output_name)
            setText(state.form.project)
        }
        val prefix = EditText(this).apply {
            setSingleLine()
            setHint(R.string.project_output_prefix)
            setText(state.filenamePrefix)
        }
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val margin = (24 * resources.displayMetrics.density).toInt()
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
            val f = state.form
            val preset = ProjectOutputPreset(label, f.project, f.route, f.contractor, state.formats, filePrefix)
            fun save() {
                store.save(preset)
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

    val selector = AlertDialog.Builder(this)
        .setTitle(R.string.project_output_settings)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.project_output_save_current) { _, _ -> saveCurrent() }
    if (presets.isEmpty()) {
        selector.setMessage(R.string.project_output_empty)
    } else {
        val names = presets.map { it.name }.toTypedArray()
        selector.setItems(names) { _, index -> applyPreset(presets[index]) }
        selector.setNeutralButton(R.string.project_output_delete) { _, _ ->
            AlertDialog.Builder(this)
                .setTitle(R.string.project_output_delete)
                .setItems(names) { _, index ->
                    AlertDialog.Builder(this)
                        .setMessage(getString(R.string.project_output_delete_confirm, names[index]))
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok) { _, _ -> store.delete(names[index]) }
                        .show()
                }
                .show()
        }
    }
    selector.show()
}
