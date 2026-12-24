package com.jpaver.trianglelist.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.Checkbox
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

val shareFileExtensions = listOf(".csv", ".xlsx", ".dxf", ".sfc", ".pdf")

@Composable
fun ShareFileTypes(
    selected: Set<String>,
    onSelectionChange: (Set<String>) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    AppMaterialTheme {
        Surface {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("Select File Types", style = MaterialTheme.typography.h6)
                shareFileExtensions.forEach { extension ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                            value = extension in selected,
                            role = Role.Checkbox,
                        ) { checked ->
                            onSelectionChange(if (checked) selected + extension else selected - extension)
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(extension in selected, onCheckedChange = null)
                        Text(extension, Modifier.padding(start = 12.dp))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onCancel) { Text("Cancel") }
                    TextButton(onClick = onConfirm) { Text("OK") }
                }
            }
        }
    }
}
