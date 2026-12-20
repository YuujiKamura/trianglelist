package com.jpaver.trianglelist.preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.MaterialTheme
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Surface
import androidx.compose.material.Switch
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max

data class SummaryCardTri(
    val no: Int,
    val pts: List<Pair<Double, Double>>,
)

data class SummaryCardSpec(
    val title: String,
    val date: String,
    val areaSqm: Double,
    val count: Int,
    val tris: List<SummaryCardTri>,
)

class SummaryCardState(
    spec: SummaryCardSpec,
    anonymize: Boolean = true,
) {
    var spec by mutableStateOf(spec)
    var anonymize by mutableStateOf(anonymize)
}

@Composable
fun SummaryCardScreen(
    state: SummaryCardState,
    onShareImage: (anonymize: Boolean) -> Unit,
    onShareLink: (anonymize: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val spec = state.spec
    val displayTitle = if (state.anonymize || spec.title.isBlank()) "舗装・現場計測サマリー" else spec.title

    MaterialTheme {
        Surface {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text("SNS / LINE 共有カード", style = MaterialTheme.typography.h6)
                Spacer(Modifier.height(10.dp))

                // プレビューカード本体 (画面に確実に収まる高さに固定。出力PNGは 1080x1350)
                Surface(
                    modifier = Modifier.fillMaxWidth().height(340.dp),
                    shape = RoundedCornerShape(16.dp),
                    elevation = 4.dp,
                    color = Color.White,
                ) {
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF0D47A1), Color(0xFF1565C0), Color(0xFF00838F)),
                                    ),
                                )
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        ) {
                            Column {
                                Text(
                                    spec.date,
                                    color = Color(0xCCFFFFFF),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    displayTitle,
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        "%.1f".format(spec.areaSqm),
                                        color = Color.White,
                                        fontSize = 34.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        "㎡",
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(bottom = 5.dp),
                                    )
                                    Spacer(Modifier.weight(1f))
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(50.dp))
                                            .background(Color(0x33FFFFFF))
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            "${spec.count} 区画",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }

                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .background(Color(0xFFF7F9FC))
                                .padding(14.dp),
                        ) {
                            SummarySilhouetteCanvas(spec.tris, Modifier.fillMaxSize())
                        }

                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(Color(0xFFEEF3F8))
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "TriangleList で計測",
                                color = Color(0xFF334155),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                if (state.anonymize) "匿名共有モード" else "現場名表示",
                                color = Color(0xFF64748B),
                                fontSize = 11.sp,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("匿名モード（現場名・会社名を伏せる）", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("SNS投稿や同業共有時はONを推奨", fontSize = 11.sp, color = Color(0xFF64748B))
                    }
                    Switch(
                        checked = state.anonymize,
                        onCheckedChange = { state.anonymize = it },
                        modifier = Modifier.testTag("summary_card_anon_switch"),
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onShareLink(state.anonymize) },
                        modifier = Modifier.weight(1f).testTag("summary_card_share_link"),
                    ) {
                        Text("Webリンク共有")
                    }
                    Button(
                        onClick = { onShareImage(state.anonymize) },
                        modifier = Modifier.weight(1f).testTag("summary_card_share_image"),
                        colors = ButtonDefaults.buttonColors(
                            backgroundColor = Color(0xFF1565C0),
                            contentColor = Color.White,
                        ),
                    ) {
                        Text("画像カード共有")
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onClose, modifier = Modifier.testTag("summary_card_close")) {
                        Text("閉じる")
                    }
                }
            }
        }
    }
}

@Composable
private fun SummarySilhouetteCanvas(tris: List<SummaryCardTri>, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val allPts = tris.flatMap { it.pts }
        if (allPts.isEmpty()) return@Canvas
        val minX = allPts.minOf { it.first }
        val maxX = allPts.maxOf { it.first }
        val minY = allPts.minOf { it.second }
        val maxY = allPts.maxOf { it.second }
        val spanX = max(1e-6, maxX - minX)
        val spanY = max(1e-6, maxY - minY)
        val pad = 16f
        val availW = (size.width - pad * 2).coerceAtLeast(1f)
        val availH = (size.height - pad * 2).coerceAtLeast(1f)
        val scale = minOf(availW / spanX.toFloat(), availH / spanY.toFloat())
        val offsetX = (size.width - spanX.toFloat() * scale) / 2f
        val offsetY = (size.height - spanY.toFloat() * scale) / 2f

        fun mapPt(pt: Pair<Double, Double>): Offset {
            val sx = offsetX + (pt.first - minX).toFloat() * scale
            val sy = size.height - (offsetY + (pt.second - minY).toFloat() * scale)
            return Offset(sx, sy)
        }

        for (tri in tris) {
            if (tri.pts.size < 3) continue
            val p0 = mapPt(tri.pts[0])
            val p1 = mapPt(tri.pts[1])
            val p2 = mapPt(tri.pts[2])
            val path = Path().apply {
                moveTo(p0.x, p0.y)
                lineTo(p1.x, p1.y)
                lineTo(p2.x, p2.y)
                close()
            }
            drawPath(path, color = Color(0xFFDCEBFF))
            drawPath(path, color = Color(0xFF0B57D0), style = Stroke(width = 2.5f))
        }
    }
}
