/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.data

import com.nasphoto.tv.data.model.Album
import com.nasphoto.tv.data.model.MediaItem
import com.nasphoto.tv.data.model.MediaType

/** 文件夹放映「包含子文件夹」开关的文案与范围提示。 */
fun folderPlaybackScopeLabel(folderName: String, includeSubfolders: Boolean): String =
    "文件夹 $folderName" + if (includeSubfolders) " (含子文件夹)" else ""

/**
 * 唯一的播放队列构造函数（排序 → 过滤范围 → 扁平化成播放队列）。
 *
 * 幻灯片（相册/文件夹放映）与电子相框屏保共用这一份，避免预览与播放列表不一致。
 * 调用方必须先把分页数据拉全，再交给本函数整体排序/过滤。
 *
 * @param items 原始（已拉全全部页）媒体列表
 * @param sortOrder 当前入口的排序（来自 [SettingsStore.sortOrder]，按图库/文件夹/相册作用域独立）
 * @param photosOnly 放映/屏保只播照片时为 true，过滤掉视频
 */
fun buildPlaybackQueue(
    items: List<MediaItem>,
    sortOrder: SortOrder,
    photosOnly: Boolean = true,
): List<MediaItem> {
    val unique = items.distinctBy { it.id }
    val ordered = sortOrder.sorted(unique)
    return if (photosOnly) ordered.filter { it.type == MediaType.PHOTO } else ordered
}

private const val MAX_FOLDER_PLAYBACK_DEPTH = 128

/**
 * 文件夹放映的播放队列（同样走 [buildPlaybackQueue] 排序/过滤后再扁平化）。
 *
 * - includeSubfolders = false：只返回所选文件夹【直接所属】的照片，按 [sortOrder] 排序。
 * - includeSubfolders = true：严格深度优先、先本层后子层：
 *   1. 所选文件夹自身照片，按 [sortOrder] 排序；
 *   2. 各子文件夹之间按 [folderOrder] 排序（名称自然升序/降序；CUSTOM 时按
 *      [customFolderOrders] 里该层父文件夹 ID 对应的子文件夹唯一 ID 顺序，
 *      未排序的新文件夹追加到末尾且彼此按名称升序；不再用照片日期决定先后）；
 *   3. 依次进入每个子文件夹，内部照片同样按 [sortOrder] 排序，再递归其子文件夹
 *      （每层各自维护自己的自定义顺序，规则相同）。
 *
 * @param rootFolderId 所选文件夹的 album id（与 [folders] 的 [Album.id] 同一口径）
 * @param folders 完整目录树（[Album.parentId] 表达父子关系）
 * @param mediaByFolder 每个目录各自的完整媒体列表，key 为 [Album.id]
 * @param sortOrder 文件夹内照片排序（拍摄时间/名称 + 升降序）
 * @param folderOrder 文件夹之间的排序（名称升序默认 / 名称降序 / 自定义）
 * @param customFolderOrders 每层自定义子文件夹顺序：key 为父文件夹 [Album.id]，value 为该层直接子文件夹的 ID 顺序
 */
fun buildFolderPlaybackQueue(
    rootFolderId: String,
    folders: List<Album>,
    mediaByFolder: Map<String, List<MediaItem>>,
    sortOrder: SortOrder,
    folderOrder: FolderOrder = FolderOrder.NAME_ASC,
    includeSubfolders: Boolean,
    photosOnly: Boolean = true,
    customFolderOrders: Map<String, List<String>> = emptyMap(),
): List<MediaItem> {
    val childrenByParent = folders.filter { it.parentId.isNotBlank() }.groupBy { it.parentId }

    val out = ArrayList<MediaItem>()
    val visited = HashSet<String>()
    fun visit(folderId: String, depth: Int) {
        if (depth > MAX_FOLDER_PLAYBACK_DEPTH || !visited.add(folderId)) return
        out.addAll(buildPlaybackQueue(mediaByFolder[folderId].orEmpty(), sortOrder, photosOnly))
        if (!includeSubfolders) return
        val children = orderFolders(
            folders = childrenByParent[folderId].orEmpty(),
            folderOrder = folderOrder,
            customOrderIds = customFolderOrders[folderId].orEmpty(),
        )
        for (child in children) visit(child.id, depth + 1)
    }
    visit(rootFolderId, 0)
    return out.distinctBy { it.id }
}
