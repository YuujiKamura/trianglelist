package com.jpaver.trianglelist

import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jpaver.trianglelist.Paid798Screen.see
import com.jpaver.trianglelist.Paid798Screen.start
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "ja-rJP-w384dp-h832dp-notround-450dpi")
class DarkThemeUncommittedInputRobolectricTest {

    @Test
    fun switchingDarkThemeKeepsUncommittedTableInputsAndFocus() {
        start("1, 6.0, 5.0, 4.0, -1, -1\n")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.see { act ->
                act.findViewById<EditText>(R.id.editName2).setText("No.99")
                act.findViewById<EditText>(R.id.editLengthA2).setText("56")
                act.findViewById<EditText>(R.id.editLengthC2).setText("7")
                act.findViewById<EditText>(R.id.editLengthB1).setText("5.678")
                val editLengthC1 = act.findViewById<EditText>(R.id.editLengthC1)
                editLengthC1.setText("9.876")
                editLengthC1.requestFocus()
                assertEquals(
                    "前提: 切替前のフォーカスが editLengthC1 であること",
                    R.id.editLengthC1,
                    act.window.decorView.findFocus()?.id
                )
            }

            RuntimeEnvironment.setQualifiers("+night")

            scenario.see { act ->
                assertEquals("測点名(editName2)の未確定入力が保持されること", "No.99", act.findViewById<EditText>(R.id.editName2).text.toString())
                assertEquals("辺A(editLengthA2)の未確定入力が保持されること", "56", act.findViewById<EditText>(R.id.editLengthA2).text.toString())
                assertEquals("辺C(editLengthC2)の未確定入力が保持されること", "7", act.findViewById<EditText>(R.id.editLengthC2).text.toString())
                assertEquals("辺B(editLengthB1)の未確定入力が保持されること", "5.678", act.findViewById<EditText>(R.id.editLengthB1).text.toString())
                assertEquals("辺C(editLengthC1)の未確定入力が保持されること", "9.876", act.findViewById<EditText>(R.id.editLengthC1).text.toString())
                assertEquals("ダークテーマ切替後もフォーカスが editLengthC1 に留まること", R.id.editLengthC1, act.window.decorView.findFocus()?.id)
            }
        }
    }
}
