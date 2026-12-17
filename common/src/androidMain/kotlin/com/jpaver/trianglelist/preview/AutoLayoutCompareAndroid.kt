package com.jpaver.trianglelist.preview

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView

data class AndroidAutoLayoutPreview(
    val bitmaps: List<Bitmap>,
    val sheetCount: Int,
    val bandCount: Int,
    val scaleLabel: String,
    val defaultPageIndex: Int = 0,
)

fun createAutoLayoutCompareView(
    context: Context,
    freePreview: AndroidAutoLayoutPreview,
    passPreview: AndroidAutoLayoutPreview,
    strings: AutoLayoutCompareStrings,
    onPrimaryAction: (Boolean) -> Unit,
    onOpenFullEdition: () -> Unit,
    onOpenRecovery: () -> Unit,
): View {
    val freeData = AutoLayoutPreviewData(
        pages = freePreview.bitmaps.map { it.asImageBitmap() },
        sheetCount = freePreview.sheetCount,
        bandCount = freePreview.bandCount,
        scaleLabel = freePreview.scaleLabel,
        defaultPageIndex = freePreview.defaultPageIndex,
    )
    val passData = AutoLayoutPreviewData(
        pages = passPreview.bitmaps.map { it.asImageBitmap() },
        sheetCount = passPreview.sheetCount,
        bandCount = passPreview.bandCount,
        scaleLabel = passPreview.scaleLabel,
        defaultPageIndex = passPreview.defaultPageIndex,
    )

    return ComposeView(context).apply {
        setContent {
            val selectedPassMode = remember { mutableStateOf(false) }
            val freePageIndex = remember { mutableStateOf(freeData.defaultPageIndex) }
            val passPageIndex = remember { mutableStateOf(passData.defaultPageIndex) }
            val activePage = if (selectedPassMode.value) passPageIndex.value else freePageIndex.value

            AutoLayoutCompareContent(
                freePreview = freeData,
                passPreview = passData,
                selectedPassMode = selectedPassMode.value,
                pageIndex = activePage,
                strings = strings,
                onSelectPassMode = { selectedPassMode.value = it },
                onPageChange = { idx ->
                    if (selectedPassMode.value) passPageIndex.value = idx else freePageIndex.value = idx
                },
                onPrimaryAction = onPrimaryAction,
                onOpenFullEdition = onOpenFullEdition,
                onOpenRecovery = onOpenRecovery,
            )
        }
    }
}
