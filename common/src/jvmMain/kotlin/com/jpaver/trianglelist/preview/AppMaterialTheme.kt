package com.jpaver.trianglelist.preview

import androidx.compose.material.lightColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Ink = Color(0xFF333333)        // colorAccent
private val PaleGreen = Color(0xFFC9FFCE)  // colorTT (編集表の見出しと鉛筆ボタン)

/** アプリ本体の色 (白地・濃い灰・薄緑)。指定しない役割は Material の初期値の紫になるので、使う物は全部ここで決める。 */
internal val AppColorScheme = lightColorScheme(
    primary = Ink,
    onPrimary = Color.White,
    primaryContainer = PaleGreen,
    onPrimaryContainer = Color.Black,
    inversePrimary = PaleGreen,
    secondary = Ink,
    onSecondary = Color.White,
    secondaryContainer = PaleGreen,
    onSecondaryContainer = Color.Black,
    tertiary = Ink,
    onTertiary = Color.White,
    tertiaryContainer = PaleGreen,
    onTertiaryContainer = Color.Black,
    background = Color.White,
    onBackground = Color(0xFF1A1A1A),
    surface = Color.White,
    onSurface = Color(0xFF1A1A1A),
    surfaceVariant = Color(0xFFEEEEEE),
    onSurfaceVariant = Color(0xFF555555),
    surfaceTint = Ink,
    inverseSurface = Ink,
    inverseOnSurface = Color.White,
    outline = Color(0xFF777777),
    outlineVariant = Color(0xFFCCCCCC),
    surfaceBright = Color.White,
    surfaceDim = Color(0xFFDDDDDD),
    surfaceContainer = Color(0xFFF4F4F4),
    surfaceContainerHigh = Color(0xFFEFEFEF),
    surfaceContainerHighest = Color(0xFFE8E8E8),
    surfaceContainerLow = Color(0xFFF8F8F8),
    surfaceContainerLowest = Color.White,
)

/** 古い世代の部品 (androidx.compose.material) の画面用。同じ色。 */
internal val AppColors = lightColors(
    primary = Ink,
    primaryVariant = Color.Black,
    onPrimary = Color.White,
    secondary = Ink,
    secondaryVariant = Ink,
    onSecondary = Color.White,
)

/** 画面によって部品の世代が違うので、両方に同じ色を渡す。 */
@Composable
fun AppMaterialTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = AppColorScheme) {
    androidx.compose.material.MaterialTheme(colors = AppColors, content = content)
}
