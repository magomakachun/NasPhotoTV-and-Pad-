/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.data

import com.nasphoto.tv.data.model.Album
import com.nasphoto.tv.data.model.MediaItem

/** Only explicitly approved, currently existing albums contribute photos. Empty stays empty. */
fun displayPhotos(
    albums: List<Album>,
    mediaByAlbum: Map<String, List<MediaItem>>,
    approvedAlbumIds: Set<String>,
    sortOrder: SortOrder = SortOrder(),
): List<MediaItem> {
    val scoped = albums.asSequence()
        .filter { it.id in approvedAlbumIds }
        .flatMap { mediaByAlbum[it.id].orEmpty().asSequence() }
        .toList()
    // 屏保与幻灯片共用同一份「排序 → 过滤范围 → 扁平化成播放队列」构造函数。
    return buildPlaybackQueue(scoped, sortOrder, photosOnly = true)
}
