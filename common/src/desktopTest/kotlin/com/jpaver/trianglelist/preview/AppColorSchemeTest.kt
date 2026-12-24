package com.jpaver.trianglelist.preview

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals

class AppColorSchemeTest {
    /** Material の初期値の紫が残っていないこと。紫は青と赤が緑より強い。 */
    @Test
    fun noRoleKeepsTheDefaultPurple() {
        val purple = ColorScheme::class.java.methods
            .filter { it.name.startsWith("get") && it.parameterCount == 0 && it.returnType == Long::class.javaPrimitiveType }
            .filterNot { it.name.contains("Error") || it.name.contains("Fixed") }
            .also { check(it.size >= 25) { "色の役割を読めていない: ${it.size}" } }
            .filter { m ->
                val c = Color((m.invoke(AppColorScheme) as Long).toULong())
                c.blue - c.green > 0.02f && c.red - c.green > 0.005f
            }
            .map { it.name.substringBefore("-") }
        assertEquals(emptyList(), purple)
    }

    @Test
    fun theOlderComponentsUseTheSameColors() {
        val c = AppColors
        assertEquals(List(3) { AppColorScheme.primary }, listOf(c.primary, c.secondary, c.secondaryVariant))
        assertEquals(Color.Black, c.primaryVariant)
    }

    /** 画面が Material の初期値のまま出ないよう、根元は必ず AppMaterialTheme。 */
    @Test
    fun everyScreenStartsFromTheAppTheme() {
        val bare = java.io.File("src/jvmMain/kotlin/com/jpaver/trianglelist/preview").listFiles()!!
            .also { check(it.isNotEmpty()) }
            .filter { it.name != "AppMaterialTheme.kt" && Regex("""(?<!App)MaterialTheme\s*[({]""").containsMatchIn(it.readText()) }
            .map { it.name }
        assertEquals(emptyList(), bare)
    }
}
