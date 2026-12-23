/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.data

import com.nasphoto.tv.data.model.Album
import com.nasphoto.tv.data.model.MediaItem

/** 排序存档作用域：图库（全部照片）、文件夹、用户自建相册各自独立保存。 */
enum class SortScope(val storageKey: String) {
    GALLERY("gallery"),
    FOLDER("folder"),
    ALBUM("album"),
}

/** 排序项：拍摄时间（现有 MediaItem.dateTaken）/ 名称（自然排序）。 */
enum class SortKey(val label: String) {
    DATE_TAKEN("拍摄时间"),
    NAME("名称"),
}

/** 排序方向：升序 / 降序。 */
enum class SortDirection(val label: String) {
    ASC("升序"),
    DESC("降序"),
}

/**
 * 全局统一排序模型：图库（全部照片）、文件夹（含各层子文件夹）、用户自建相册共用。
 *
 * 默认 = 拍摄时间 + 降序（新照片在前）。
 * - 拍摄时间：升序 = 旧→新，降序 = 新→旧（同日按 captureTime 次级排序）。
 * - 名称：自然排序（数字段按数值比较、忽略大小写），升序 = A→Z / 1→10，降序反向。
 */
data class SortOrder(
    val key: SortKey = SortKey.DATE_TAKEN,
    val direction: SortDirection = SortDirection.DESC,
) {
    fun comparator(): Comparator<MediaItem> {
        val base: Comparator<MediaItem> = when (key) {
            SortKey.DATE_TAKEN -> compareBy<MediaItem> { it.dateTaken }
                .thenBy { it.captureTime }
            SortKey.NAME -> Comparator { a, b -> naturalCompare(displayName(a), displayName(b)) }
        }
        return when (direction) {
            SortDirection.ASC -> base
            SortDirection.DESC -> base.reversed()
        }
    }

    fun sorted(items: List<MediaItem>): List<MediaItem> = items.sortedWith(comparator())

    /** 名称字符串比较（自然排序 + 当前方向），供文件夹名等非 MediaItem 复用同一套规则。 */
    fun compareNames(a: String, b: String): Int {
        val base = naturalCompare(a, b)
        return if (direction == SortDirection.ASC) base else -base
    }

    private fun displayName(item: MediaItem): String =
        item.title.ifBlank { item.filePath.substringAfterLast('/') }.ifBlank { item.id }
}

/**
 * 文件夹放映时【文件夹之间】的顺序（独立于文件夹内照片的 [SortOrder]）。
 *
 * 三态：自定义（拖动/遥控排序页保存） / 名称升序【默认】 / 名称降序。
 * 名称比较复用自然排序（IMG_2 < IMG_10）；文件夹之间不再按照片日期排序。
 */
enum class FolderOrder(val label: String) {
    NAME_ASC("名称↑"),
    NAME_DESC("名称↓"),
    CUSTOM("自定义");

    val direction: SortDirection?
        get() = when (this) {
            NAME_ASC -> SortDirection.ASC
            NAME_DESC -> SortDirection.DESC
            CUSTOM -> null
        }

    fun compareNames(a: String, b: String): Int {
        val dir = direction ?: SortDirection.ASC
        return SortOrder(key = SortKey.NAME, direction = dir).compareNames(a, b)
    }

    /** 名称升序 → 名称降序 → 自定义 → 名称升序 */
    fun next(): FolderOrder = when (this) {
        NAME_ASC -> NAME_DESC
        NAME_DESC -> CUSTOM
        CUSTOM -> NAME_ASC
    }

    fun toggled(): FolderOrder = next()
}

/**
 * 对某一层的直接子文件夹排序：放映队列、文件夹网格、排序页共用同一套规则。
 *
 * - [FolderOrder.NAME_ASC] / [FolderOrder.NAME_DESC]：全部按名称自然排序（降序反转）。
 * - [FolderOrder.CUSTOM]：先按 [customOrderIds] 里保存的唯一 ID 顺序排列；
 *   未被用户排过序（不在 [customOrderIds] 中）的新文件夹自动追加到末尾，且彼此按名称升序。
 *   找不到的旧 ID 自动忽略，改名不影响顺序（只认 ID）。
 */
fun orderFolders(
    folders: List<Album>,
    folderOrder: FolderOrder,
    customOrderIds: List<String> = emptyList(),
): List<Album> {
    if (folders.size <= 1) return folders
    val nameAsc = Comparator<Album> { a, b ->
        val result = naturalCompare(a.name.ifBlank { a.id }, b.name.ifBlank { b.id })
        if (result != 0) result else a.id.compareTo(b.id)
    }
    return when (folderOrder) {
        FolderOrder.NAME_ASC -> folders.sortedWith(nameAsc)
        FolderOrder.NAME_DESC -> folders.sortedWith(Comparator { a, b ->
            val result = naturalCompare(b.name.ifBlank { b.id }, a.name.ifBlank { a.id })
            if (result != 0) result else a.id.compareTo(b.id)
        })
        FolderOrder.CUSTOM -> {
            if (customOrderIds.isEmpty()) {
                folders.sortedWith(nameAsc)
            } else {
                val rank = HashMap<String, Int>()
                customOrderIds.forEachIndexed { index, id ->
                    if (id !in rank) rank[id] = index
                }
                val ordered = folders.filter { it.id in rank }.sortedBy { rank.getValue(it.id) }
                val unsorted = folders.filter { it.id !in rank }.sortedWith(nameAsc)
                ordered + unsorted
            }
        }
    }
}

/**
 * 自然排序：非数字段忽略大小写比较，连续数字段按数值比较（去掉前导 0 后先比长度再比字典序，
 * 避免 Long 溢出），数值相同时前导 0 少的更靠前；例如 IMG_2 < IMG_10、1 < 2 < 10。
 */
internal fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    val n = a.length
    val m = b.length
    while (i < n && j < m) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isAsciiDigit() && cb.isAsciiDigit()) {
            var si = i
            var sj = j
            while (si < n && a[si] == '0') si++
            while (sj < m && b[sj] == '0') sj++
            var ei = si
            while (ei < n && a[ei].isAsciiDigit()) ei++
            var ej = sj
            while (ej < m && b[ej].isAsciiDigit()) ej++
            val la = ei - si
            val lb = ej - sj
            if (la != lb) return la.compareTo(lb)
            for (k in 0 until la) {
                val d = a[si + k].compareTo(b[sj + k])
                if (d != 0) return d
            }
            val rawA = ei - i
            val rawB = ej - j
            if (rawA != rawB) return rawA.compareTo(rawB)
            i = ei
            j = ej
        } else {
            val la = ca.lowercaseChar()
            val lb = cb.lowercaseChar()
            if (la != lb) return la.compareTo(lb)
            i++
            j++
        }
    }
    return (n - i).compareTo(m - j)
}

private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'
