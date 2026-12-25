package com.jpaver.trianglelist.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class WhatsNewFeature(
    val icon: String,
    val title: String,
    val detail: String,
)

data class WhatsNewContent(
    val versionName: String,
    val headline: String = "手書きの展開図を撮って\n図面にできるようになりました",
    val features: List<WhatsNewFeature> = defaultFeatures,
    val guideLabel: String = "操作ガイド",
    val closeLabel: String = "閉じる",
) {
    companion object {
        val defaultFeatures = listOf(
            WhatsNewFeature("📷", "写真から作る（試験機能β）", "AIアプリが読んだ寸法を貼り付けて図面にします。最初から使えます"),
            WhatsNewFeature("🛣️", "台形で道を入力（試験機能β）", "幅と延長で入力。最初から使えます（メニューの「試作機能を使う」でオフにもできます）"),
            WhatsNewFeature("💬", "気づいたことを教えてください", "βの機能は調整中です。不具合や気づきがあれば、ぜひ教えてください"),
            WhatsNewFeature("🔧", "分岐編集・控除・Undoの修正", "枝分かれした図形の編集、控除の削除や逆順、接続スライドの戻すを直しました"),
            WhatsNewFeature("🌙", "ダークテーマ切替と出力の改善", "切替で入力中の値が消えないようにし、寸法の旗揚げやExcel・DXF/SFC出力を改善しました"),
        )
    }
}

@Composable
fun WhatsNewScreen(
    content: WhatsNewContent,
    onGuide: () -> Unit,
    onClose: () -> Unit,
) {
    AppMaterialTheme {
        Surface(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)),
            shape = RoundedCornerShape(20.dp),
            color = Color.White,
            elevation = 6.dp,
        ) {
            Column(Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF0D47A1), Color(0xFF1976D2), Color(0xFF00897B)),
                            ),
                        )
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                ) {
                    Column {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50.dp))
                                .background(Color(0x33FFFFFF))
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                        ) {
                            Text(
                                "NEW  v${content.versionName}",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            content.headline,
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 25.sp,
                        )
                    }
                }

                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (feature in content.features) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFFF3F6FA))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(feature.icon, fontSize = 20.sp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    feature.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1A2332),
                                )
                                Text(
                                    feature.detail,
                                    fontSize = 12.sp,
                                    color = Color(0xFF526075),
                                )
                            }
                        }
                    }
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onGuide,
                        modifier = Modifier.testTag("whats_new_guide"),
                    ) {
                        Text(content.guideLabel, color = Color(0xFF1565C0))
                    }
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = onClose,
                        modifier = Modifier.testTag("whats_new_close"),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            backgroundColor = Color(0xFF1565C0),
                            contentColor = Color.White,
                        ),
                    ) {
                        Text(content.closeLabel, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
