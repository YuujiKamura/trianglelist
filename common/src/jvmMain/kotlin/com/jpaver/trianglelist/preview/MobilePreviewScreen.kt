package com.jpaver.trianglelist.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Button
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun MobilePreviewScreen(title: String, layoutEnabled: Boolean, onToggleLayout: () -> Unit) {
    AppMaterialTheme {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colors.background).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MaterialTheme.typography.h5)
            Text(if (layoutEnabled) "自動レイアウト ON" else "自動レイアウト OFF")
            Button(onClick = onToggleLayout) { Text("切り替え") }
        }
    }
}
