package com.jpaver.trianglelist.preview

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class AutoLayoutPreviewData(
    val pages: List<ImageBitmap>,
    val sheetCount: Int,
    val bandCount: Int,
    val scaleLabel: String,
    val defaultPageIndex: Int = 0,
)

data class AutoLayoutCompareStrings(
    val dialogTitle: String = "出力プレビューの比較",
    val freeTabTitle: String = "フリー版",
    val freeTabSub: String = "無料・回数無制限",
    val passTabTitle: String = "30日間パス (¥3,000)",
    val passTabSub: String = "見やすく自動配置",
    val passActionLabel: String = "30日間パスで出力 (¥3,000)",
    val freeActionLabel: String = "フリー版のまま出力（無料）",
    val passNote: String = "30日間使い放題・自動更新なし（CAD手直し不要）",
    val freeNote: String = "自動配置をOFFにしてこのまま出力します",
    val fullEditionLink: String = "買い切り「フル版」ならずっと無制限 →",
    val recoveryLink: String = "購入済みの方：復元・パスコード入力",
)

private val PrimaryBlue = Color(0xFF0B57D0)
private val AccentBlue = Color(0xFF1A73E8)
private val CardBgSelected = Color(0xFFEDF2FA)
private val CardBorderNormal = Color(0xFFE0E3E7)
private val TextDark = Color(0xFF1A1C1E)
private val TextBody = Color(0xFF44474E)
private val TextMuted = Color(0xFF747775)
private val PreviewFrameBg = Color(0xFFF6F8FA)

@Composable
fun AutoLayoutCompareContent(
    freePreview: AutoLayoutPreviewData,
    passPreview: AutoLayoutPreviewData,
    selectedPassMode: Boolean,
    pageIndex: Int,
    strings: AutoLayoutCompareStrings = AutoLayoutCompareStrings(),
    onSelectPassMode: (Boolean) -> Unit,
    onPageChange: (Int) -> Unit,
    onPrimaryAction: (Boolean) -> Unit,
    onOpenFullEdition: () -> Unit,
    onOpenRecovery: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val current = if (selectedPassMode) passPreview else freePreview
    val safeIdx = pageIndex.coerceIn(0, (current.pages.lastIndex).coerceAtLeast(0))
    val metaText = if (current.sheetCount > 1) {
        "A3 全${current.sheetCount}枚 / ${current.scaleLabel}"
    } else {
        "A3 全1枚 / ${current.scaleLabel}"
    }

    AppMaterialTheme {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .background(Color.White)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.dialogTitle,
                    color = TextDark,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = metaText,
                    color = TextBody,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .border(1.dp, CardBorderNormal, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                EditionTabCard(
                    title = strings.freeTabTitle,
                    subtitle = strings.freeTabSub,
                    selected = !selectedPassMode,
                    onClick = { onSelectPassMode(false) },
                    modifier = Modifier.weight(1f).testTag("tab_free_edition"),
                )
                Spacer(Modifier.width(10.dp))
                EditionTabCard(
                    title = strings.passTabTitle,
                    subtitle = strings.passTabSub,
                    selected = selectedPassMode,
                    onClick = { onSelectPassMode(true) },
                    modifier = Modifier.weight(1f).testTag("tab_pass_edition"),
                )
            }

            Spacer(Modifier.height(12.dp))

            Surface(
                color = PreviewFrameBg,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, CardBorderNormal),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(8.dp),
                ) {
                    val bmp = current.pages.getOrNull(safeIdx)
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = metaText,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(420f / 297f),
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(420f / 297f),
                        ) {
                            Text("プレビューなし", color = TextMuted, fontSize = 12.sp)
                        }
                    }

                    if (current.pages.size > 1) {
                        Spacer(Modifier.height(6.dp))
                        val pageLabel = if (current.defaultPageIndex == 1 && safeIdx == 0) {
                            "割付図 (1/${current.pages.size})"
                        } else {
                            "${safeIdx + 1} / ${current.pages.size} 枚目"
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            TextButton(
                                enabled = safeIdx > 0,
                                onClick = { if (safeIdx > 0) onPageChange(safeIdx - 1) },
                                modifier = Modifier.alpha(if (safeIdx > 0) 1f else 0.35f),
                            ) {
                                Text("◀ 前へ", fontSize = 12.sp)
                            }
                            Text(pageLabel, color = TextBody, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            TextButton(
                                enabled = safeIdx < current.pages.lastIndex,
                                onClick = { if (safeIdx < current.pages.lastIndex) onPageChange(safeIdx + 1) },
                                modifier = Modifier.alpha(if (safeIdx < current.pages.lastIndex) 1f else 0.35f),
                            ) {
                                Text("次へ ▶", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            if (selectedPassMode) {
                Button(
                    onClick = { onPrimaryAction(true) },
                    colors = ButtonDefaults.buttonColors(backgroundColor = AccentBlue, contentColor = Color.White),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp).testTag("btn_primary_action"),
                ) {
                    Text(strings.passActionLabel, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                OutlinedButton(
                    onClick = { onPrimaryAction(false) },
                    border = BorderStroke(1.dp, AccentBlue),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp).testTag("btn_primary_action"),
                ) {
                    Text(strings.freeActionLabel, color = AccentBlue, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = if (selectedPassMode) strings.passNote else strings.freeNote,
                color = TextMuted,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = strings.fullEditionLink,
                    color = AccentBlue,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable(onClick = onOpenFullEdition).padding(vertical = 4.dp).testTag("btn_full_edition_link"),
                )
                Text(
                    text = strings.recoveryLink,
                    color = TextMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable(onClick = onOpenRecovery).padding(vertical = 4.dp).testTag("btn_pass_recovery"),
                )
            }
        }
    }
}

@Composable
private fun EditionTabCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) CardBgSelected else Color.White
    val borderColor = if (selected) PrimaryBlue else CardBorderNormal
    val titleColor = if (selected) PrimaryBlue else TextBody
    val subColor = if (selected) AccentBlue else TextMuted

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 6.dp),
    ) {
        Text(title, color = titleColor, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, color = subColor, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}
