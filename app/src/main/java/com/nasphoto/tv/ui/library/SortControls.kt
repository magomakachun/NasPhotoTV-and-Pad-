/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nasphoto.tv.data.FolderOrder
import com.nasphoto.tv.data.SortDirection
import com.nasphoto.tv.data.SortKey
import com.nasphoto.tv.data.SortOrder
import com.nasphoto.tv.ui.theme.TvColor
import com.nasphoto.tv.ui.theme.TvDimen
import com.nasphoto.tv.ui.theme.TvType

/**
 * 统一排序控件：排序项（拍摄时间 / 名称）+ 独立的升/降序开关。
 * TV 遥控器可聚焦（TvFocusBox 描边+缩放），平板可直接点击（TvFocusBox 内置 clickable）。
 *
 * @param requesters 依次为 [拍摄时间, 名称, 降/升序] 三个焦点请求器，由调用方持有以串联上下/左右导航。
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SortOrderChips(
    sortOrder: SortOrder,
    requesters: List<FocusRequester>,
    onSelectKey: (SortKey) -> Unit,
    onToggleDirection: () -> Unit,
    modifier: Modifier = Modifier,
    onUp: (() -> Unit)? = null,
    onDown: (() -> Unit)? = null,
    leadingFocus: FocusRequester? = null,
    trailingFocus: FocusRequester? = null,
) {
    val dateReq = requesters.getOrNull(0)
    val nameReq = requesters.getOrNull(1)
    val dirReq = requesters.getOrNull(2)
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(TvDimen.SpaceXs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SortChip(
            label = SortKey.DATE_TAKEN.label,
            selected = sortOrder.key == SortKey.DATE_TAKEN,
            requester = dateReq,
            onClick = { onSelectKey(SortKey.DATE_TAKEN) },
            modifier = Modifier
                .focusProperties {
                    left = leadingFocus ?: FocusRequester.Cancel
                    right = nameReq ?: FocusRequester.Cancel
                }
                .verticalNav(onUp = onUp, onDown = onDown),
        )
        SortChip(
            label = SortKey.NAME.label,
            selected = sortOrder.key == SortKey.NAME,
            requester = nameReq,
            onClick = { onSelectKey(SortKey.NAME) },
            modifier = Modifier
                .focusProperties {
                    if (dateReq != null) left = dateReq
                    right = dirReq ?: trailingFocus ?: FocusRequester.Cancel
                }
                .verticalNav(onUp = onUp, onDown = onDown),
        )
        val descending = sortOrder.direction == SortDirection.DESC
        SortChip(
            label = if (descending) "降序 ↓" else "升序 ↑",
            selected = false,
            requester = dirReq,
            onClick = onToggleDirection,
            modifier = Modifier
                .focusProperties {
                    if (nameReq != null) left = nameReq
                    right = trailingFocus ?: FocusRequester.Cancel
                }
                .verticalNav(onUp = onUp, onDown = onDown),
        )
    }
}

/** 文件夹放映「包含子文件夹」开关 chip（与排序控件同一视觉/焦点体系）。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun IncludeSubfoldersChip(
    includeSubfolders: Boolean,
    requester: FocusRequester?,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    onUp: (() -> Unit)? = null,
    onDown: (() -> Unit)? = null,
    leadingFocus: FocusRequester? = null,
    trailingFocus: FocusRequester? = null,
) {
    val label = if (includeSubfolders) "包含子文件夹：开" else "包含子文件夹：关"
    SortChip(
        label = label,
        selected = includeSubfolders,
        requester = requester,
        onClick = onToggle,
        modifier = modifier
            .focusProperties {
                left = leadingFocus ?: FocusRequester.Cancel
                right = trailingFocus ?: FocusRequester.Cancel
            }
            .verticalNav(onUp = onUp, onDown = onDown),
    )
}

/** 文件夹放映「文件夹顺序」chip：名称↑ / 名称↓ / 自定义 三态循环（仅在包含子文件夹=开时显示）。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun FolderOrderChip(
    folderOrder: FolderOrder,
    requester: FocusRequester?,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    onUp: (() -> Unit)? = null,
    onDown: (() -> Unit)? = null,
    leadingFocus: FocusRequester? = null,
    trailingFocus: FocusRequester? = null,
) {
    val label = "文件夹顺序：${folderOrder.label}"
    SortChip(
        label = label,
        selected = folderOrder == FolderOrder.CUSTOM,
        requester = requester,
        onClick = onToggle,
        modifier = modifier
            .focusProperties {
                left = leadingFocus ?: FocusRequester.Cancel
                right = trailingFocus ?: FocusRequester.Cancel
            }
            .verticalNav(onUp = onUp, onDown = onDown),
    )
}

/** 打开文件夹排序页面的入口 chip（与「文件夹顺序」三态 chip 放在一起，遥控/触摸均可达）。 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun FolderOrderEditChip(
    requester: FocusRequester?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onUp: (() -> Unit)? = null,
    onDown: (() -> Unit)? = null,
    leadingFocus: FocusRequester? = null,
) {
    val label = "编辑顺序…"
    SortChip(
        label = label,
        selected = false,
        requester = requester,
        onClick = onClick,
        modifier = modifier
            .focusProperties {
                left = leadingFocus ?: FocusRequester.Cancel
                right = FocusRequester.Cancel
            }
            .verticalNav(onUp = onUp, onDown = onDown),
    )
}

@Composable
private fun SortChip(
    label: String,
    selected: Boolean,
    requester: FocusRequester?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container: Color = if (selected) TvColor.Accent.copy(alpha = 0.16f) else TvColor.Surface
    TvFocusBox(
        focusRequester = requester,
        cornerRadiusDp = 12,
        focusedScale = 1.04f,
        onConfirm = onClick,
        modifier = modifier
            .heightIn(min = TvDimen.CinemaHeaderHeight)
            .background(container, RoundedCornerShape(12.dp))
            .semantics {
                role = Role.Button
                this.selected = selected
            },
    ) { focused ->
        Text(
            text = label,
            color = when {
                selected -> TvColor.Accent
                focused -> TvColor.TextPrimary
                else -> TvColor.TextSecondary
            },
            fontSize = TvType.Caption,
            fontWeight = if (selected) FontWeight.SemiBold else null,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = TvDimen.SpaceM, vertical = TvDimen.SpaceXs)
                .semantics { contentDescription = label },
        )
    }
}
