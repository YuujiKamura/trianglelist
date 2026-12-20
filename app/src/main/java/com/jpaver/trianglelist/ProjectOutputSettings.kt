package com.jpaver.trianglelist

import android.app.Dialog
import android.content.SharedPreferences
import android.view.ViewGroup
import android.view.Window
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.preference.PreferenceManager
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.jpaver.trianglelist.datamanager.PaperOutputForm
import com.jpaver.trianglelist.preview.PaperOutput
import com.jpaver.trianglelist.preview.PaperOutputState
import com.jpaver.trianglelist.preview.ProjectPresetItem
import com.jpaver.trianglelist.preview.ProjectSettingsState
import com.jpaver.trianglelist.preview.createProjectSettingsView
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

    fun toItem() = ProjectPresetItem(name, project, route, contractor, formats, filenamePrefix)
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
    val uiState = ProjectSettingsState(
        project = state.form.project,
        route = state.form.route,
        contractor = state.form.contractor,
        number = state.form.number,
        filenamePrefix = state.filenamePrefix,
        projectHistory = store.history("project"),
        routeHistory = store.history("route"),
        contractorHistory = store.history("contractor"),
        presets = store.presets().map { it.toItem() },
        allowPresets = BuildConfig.FLAVOR != "free",
    )
    val dialog = Dialog(this)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val view = createProjectSettingsView(
        context = this,
        state = uiState,
        onApplyPreset = { item ->
            applyPreset(
                ProjectOutputPreset(
                    item.name, item.project, item.route, item.contractor, item.formats, item.filenamePrefix,
                ),
            )
        },
        onSavePreset = { label, filePrefix ->
            val currentForm = state.form.copy(
                project = uiState.project.take(50),
                route = uiState.route.take(50),
                contractor = uiState.contractor.take(50),
                number = uiState.number.take(50),
            )
            state.form = currentForm
            val preset = ProjectOutputPreset(
                label, currentForm.project, currentForm.route, currentForm.contractor, state.formats, filePrefix,
            )
            store.save(preset)
            store.recordForm(currentForm)
            uiState.presets = store.presets().map { it.toItem() }
            uiState.projectHistory = store.history("project")
            uiState.routeHistory = store.history("route")
            uiState.contractorHistory = store.history("contractor")
            applyPreset(preset)
            null
        },
        onDeletePreset = { name ->
            store.delete(name)
            uiState.presets = store.presets().map { it.toItem() }
        },
        onConfirm = {
            val updated = state.form.copy(
                project = uiState.project.take(50),
                route = uiState.route.take(50),
                contractor = uiState.contractor.take(50),
                number = uiState.number.take(50),
            )
            state.form = updated
            store.recordForm(updated)
            dialog.dismiss()
            onTitleApplied()
        },
        onCancel = { dialog.dismiss() },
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
