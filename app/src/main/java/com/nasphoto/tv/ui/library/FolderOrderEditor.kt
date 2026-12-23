/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nasphoto.tv.data.SettingsStore
import com.nasphoto.tv.data.model.Album
import com.nasphoto.tv.data.model.AlbumType
import com.nasphoto.tv.data.orderFolders
import com.nasphoto.tv.ui.common.ScreenIdleGuard
import com.nasphoto.tv.ui.settings.SettingsDialog
import com.nasphoto.tv.ui.theme.NasPhotoTvTheme
import com.nasphoto.tv.ui.theme.TvColor
import com.nasphoto.tv.ui.theme.TvDimen
import com.nasphoto.tv.ui.theme.TvType
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

private val RowHeight: Dp = 64.dp
private val RowSpacing: Dp = TvDimen.SpaceXs

/**
 * 文件夹顺序排序页面（第8项）：列出当前层的直接子文件夹（名称 + 照片数）。
 *
 * - 平板：手指长按条目后上下拖动排序；
 * - 电视：方向键移动焦点，确认键「选中」条目，再用 ↑/↓ 移动条目，再按确认「放下」；
 * - 顶部提供「重置为名称升序 / 名称降序」入口；每次变化立即保存并切到自定义顺序，
 *   放映队列与文件夹网格读取同一份数据，保存后立即生效。
 */
@Composable
internal fun FolderOrderEditorOverlay(
    folderTitle: String,
    parentFolderId: String,
    folders: List<Album>,
    onClose: () -> Unit,
) {
    SettingsDialog(onClose) {
        FolderOrderEditorPanel(
            folderTitle = folderTitle,
            parentFolderId = parentFolderId,
            folders = folders,
            onClose = onClose,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FolderOrderEditorPanel(
    folderTitle: String,
    parentFolderId: String,
    folders: List<Album>,
    onClose: () -> Unit,
) {
    val store = SettingsStore
    val childFolders = remember(folders, parentFolderId) {
        if (parentFolderId.isBlank()) folders.filter { it.parentId.isBlank() }
        else folders.filter { it.parentId == parentFolderId }
    }
    val folderOrder = store.folderOrder
    val customIds = store.customFolderOrder(parentFolderId)
    val effective = remember(childFolders, folderOrder, customIds) {
        orderFolders(childFolders, folderOrder, customIds)
    }
    var items by remember(parentFolderId) { mutableStateOf(effective) }
    LaunchedEffect(effective) {
        if (items.map { it.id } != effective.map { it.id }) items = effective
    }
    var pickedId by remember { mutableStateOf<String?>(null) }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var focusedId by remember { mutableStateOf<String?>(null) }

    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requesterFor(id: String): FocusRequester = requesters.getOrPut(id) { FocusRequester() }
    val resetAscRequester = remember { FocusRequester() }
    val resetDescRequester = remember { FocusRequester() }
    val doneRequester = remember { FocusRequester() }
    val bringIntoView = remember { BringIntoViewRequester() }
    val rowPitchPx = with(LocalDensity.current) { (RowHeight + RowSpacing).toPx() }

    fun commit(list: List<Album>) {
        store.saveFolderCustomOrder(parentFolderId, list.map { it.id })
    }

    fun moveItem(id: String, delta: Int) {
        val index = items.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = (index + delta).coerceIn(0, items.lastIndex)
        if (target == index) return
        val next = items.toMutableList()
        val moved = next.removeAt(index)
        next.add(target, moved)
        items = next
        commit(next)
    }

    fun focusRow(index: Int) {
        val id = items.getOrNull(index)?.id ?: return
        focusedId = id
        runCatching { requesterFor(id).requestFocus() }
    }

    LaunchedEffect(Unit) {
        while (isActive) {
            ScreenIdleGuard.hold()
            delay(10_000)
        }
    }
    LaunchedEffect(parentFolderId) {
        withFrameMillis { }
        val firstId = items.firstOrNull()?.id
        runCatching {
            if (firstId != null) requesterFor(firstId).requestFocus() else resetAscRequester.requestFocus()
        }
    }
    LaunchedEffect(focusedId) {
        if (focusedId != null) {
            withFrameMillis { }
            runCatching { bringIntoView.bringIntoView() }
        }
    }

    val shape = RoundedCornerShape(TvDimen.RadiusL)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = TvDimen.ScreenPadding, vertical = TvDimen.SpaceM),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .background(TvColor.BgElevated, shape)
                .border(1.dp, TvColor.Divider, shape)
                .padding(TvDimen.SpaceM),
            verticalArrangement = Arrangement.spacedBy(TvDimen.SpaceXs),
        ) {
            Text("文件夹顺序", fontSize = TvType.Section, fontWeight = FontWeight.SemiBold, color = TvColor.TextPrimary)
            Text(
                "$folderTitle · ${items.size} 个子文件夹",
                fontSize = TvType.Caption,
                color = TvColor.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "长按拖动排序；遥控器按确认键选中条目，再用 ↑ ↓ 移动，再按确认放下",
                fontSize = TvType.Caption,
                color = TvColor.TextTertiary,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = TvDimen.SpaceXs),
                horizontalArrangement = Arrangement.spacedBy(TvDimen.SpaceS),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DetailAction(
                    label = "名称升序",
                    focusRequester = resetAscRequester,
                    onClick = {
                        pickedId = null
                        store.resetFolderOrderToName(ascending = true)
                    },
                )
                DetailAction(
                    label = "名称降序",
                    focusRequester = resetDescRequester,
                    onClick = {
                        pickedId = null
                        store.resetFolderOrderToName(ascending = false)
                    },
                )
                Spacer(Modifier.weight(1f))
                DetailAction(
                    label = "完成",
                    focusRequester = doneRequester,
                    onClick = onClose,
                )
            }
            if (items.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        "这个文件夹没有子文件夹，无需排序",
                        fontSize = TvType.Body,
                        color = TvColor.TextSecondary,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(RowSpacing),
                ) {
                    items.forEachIndexed { index, item ->
                        key(item.id) {
                            val requester = requesterFor(item.id)
                            val dragging = draggingId == item.id
                            val picked = pickedId == item.id
                            val isFocused = focusedId == item.id
                            val rowModifier = Modifier
                                .fillMaxWidth()
                                .bringIntoViewRequester(bringIntoView)
                                .graphicsLayer {
                                    translationY = if (dragging) dragOffsetY else 0f
                                    alpha = if (dragging) 0.92f else 1f
                                    scaleX = if (dragging) 1.01f else 1f
                                    scaleY = if (dragging) 1.01f else 1f
                                }
                                .pointerInput(item.id) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            pickedId = null
                                            draggingId = item.id
                                            dragOffsetY = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            val currentId = draggingId
                                            if (currentId != null) {
                                                dragOffsetY += dragAmount.y
                                                val from = items.indexOfFirst { it.id == currentId }
                                                if (from in items.indices) {
                                                    val shift = if (rowPitchPx > 0f) {
                                                        (dragOffsetY / rowPitchPx).roundToInt()
                                                    } else {
                                                        0
                                                    }
                                                    val to = (from + shift).coerceIn(0, items.lastIndex)
                                                    if (to != from) {
                                                        val next = items.toMutableList()
                                                        val moved = next.removeAt(from)
                                                        next.add(to, moved)
                                                        items = next
                                                        dragOffsetY -= (to - from) * rowPitchPx
                                                    }
                                                }
                                            }
                                        },
                                        onDragEnd = {
                                            draggingId = null
                                            dragOffsetY = 0f
                                            commit(items)
                                        },
                                        onDragCancel = {
                                            draggingId = null
                                            dragOffsetY = 0f
                                        },
                                    )
                                }
                            FolderOrderRow(
                                item = item,
                                index = index,
                                total = items.size,
                                picked = picked,
                                focused = isFocused,
                                requester = requester,
                                modifier = rowModifier,
                                onFocusChanged = { focused ->
                                    if (focused) focusedId = item.id
                                },
                                onConfirm = {
                                    if (pickedId == item.id) pickedId = null else pickedId = item.id
                                },
                                onUp = {
                                    if (pickedId != null) {
                                        moveItem(pickedId!!, -1)
                                        runCatching { requesterFor(pickedId!!).requestFocus() }
                                    } else if (index > 0) {
                                        focusRow(index - 1)
                                    } else {
                                        focusedId = null
                                        runCatching { resetAscRequester.requestFocus() }
                                    }
                                },
                                onDown = {
                                    if (pickedId != null) {
                                        moveItem(pickedId!!, 1)
                                        runCatching { requesterFor(pickedId!!).requestFocus() }
                                    } else if (index < items.lastIndex) {
                                        focusRow(index + 1)
                                    } else {
                                        focusedId = null
                                        runCatching { doneRequester.requestFocus() }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderOrderRow(
    item: Album,
    index: Int,
    @Suppress("UNUSED_PARAMETER") total: Int,
    picked: Boolean,
    focused: Boolean,
    requester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = when {
        picked -> TvColor.Accent.copy(alpha = 0.20f)
        focused -> TvColor.SurfaceHigh
        else -> TvColor.Surface
    }
    Box(modifier) {
        TvFocusBox(
            modifier = Modifier.fillMaxWidth().height(RowHeight),
            focusRequester = requester,
            cornerRadiusDp = 14,
            focusedScale = 1.01f,
            onFocusChanged = onFocusChanged,
            onConfirm = onConfirm,
            onUp = onUp,
            onDown = onDown,
        ) { rowFocused ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(container, RoundedCornerShape(14.dp))
                    .padding(horizontal = TvDimen.SpaceM),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${index + 1}",
                    fontSize = TvType.Caption,
                    color = TvColor.TextTertiary,
                    modifier = Modifier.width(28.dp),
                )
                Text(
                    text = "⋮⋮",
                    fontSize = TvType.Body,
                    color = if (picked) TvColor.Accent else TvColor.TextTertiary,
                    modifier = Modifier.padding(end = TvDimen.SpaceS),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.name.ifBlank { item.id },
                        fontSize = TvType.Body,
                        fontWeight = if (picked) FontWeight.SemiBold else null,
                        color = if (picked || rowFocused) TvColor.TextPrimary else TvColor.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${item.itemCount} 张照片",
                        fontSize = TvType.Tiny,
                        color = TvColor.TextTertiary,
                        maxLines = 1,
                    )
                }
                if (picked) {
                    Text(
                        text = "↑↓ 移动 · 确认放下",
                        fontSize = TvType.Caption,
                        color = TvColor.Accent,
                        maxLines = 1,
                    )
                } else if (rowFocused) {
                    Text(
                        text = "确认选中 / 长按拖动",
                        fontSize = TvType.Caption,
                        color = TvColor.TextSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Preview(widthDp = 1920, heightDp = 1080)
@Composable
private fun FolderOrderEditorPreview() {
    NasPhotoTvTheme {
        val previewParent = "folder:path:/photo"
        val folders = listOf(
            Album("folder:path:/photo/b", "旅行合集", "", 128, AlbumType.FOLDER, parentId = previewParent),
            Album("folder:path:/photo/a", "家庭聚会", "", 64, AlbumType.FOLDER, parentId = previewParent),
            Album("folder:path:/photo/10", "2026", "", 30, AlbumType.FOLDER, parentId = previewParent),
        )
        Box(Modifier.fillMaxSize().background(TvColor.Bg)) {
            FolderOrderEditorPanel(
                folderTitle = "照片",
                parentFolderId = previewParent,
                folders = folders,
                onClose = {},
            )
        }
    }
}
