/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.data

import com.nasphoto.tv.data.model.MediaItem
import org.json.JSONObject

/** 放映开始位置：从头开始，或从该相册/文件夹上次放映到的位置继续。 */
enum class SlideshowStartMode(val label: String) {
    START_OVER("从头开始"),
    RESUME_LAST("从上次位置继续");

    fun toggled(): SlideshowStartMode =
        if (this == RESUME_LAST) START_OVER else RESUME_LAST
}

/** 最后观看锚点来源：放映换张 / 网格点开。只用于诊断，读取时不区分来源。 */
enum class WatchAnchorSource {
    SLIDESHOW,
    GRID;

    companion object {
        internal fun fromStored(raw: String?): WatchAnchorSource =
            entries.firstOrNull { it.name == raw } ?: SLIDESHOW
    }
}

internal const val WATCH_ANCHOR_PREFIX = "watch_anchor/"
internal const val LEGACY_SLIDESHOW_POSITION_PREFIX = "slideshow_pos/"
internal const val LEGACY_ALBUM_SLIDESHOW_PREFIX = "album_slideshow/"

/** 账号归属 + 相册/集合 ID 组成的锚点 key（含账号维度，切账号不串用）。 */
internal fun watchAnchorKeyFor(ownerKey: String, collectionId: String): String =
    "$WATCH_ANCHOR_PREFIX$ownerKey/$collectionId"

/** 由旧版放映 key（album_slideshow/{owner}/{collectionId}）推导同一作用域的锚点 key。 */
internal fun anchorKeyFromSlideshowKey(slideshowKey: String?): String? =
    slideshowKey
        ?.takeIf { it.startsWith(LEGACY_ALBUM_SLIDESHOW_PREFIX) }
        ?.let { WATCH_ANCHOR_PREFIX + it.removePrefix(LEGACY_ALBUM_SLIDESHOW_PREFIX) }

/**
 * 锚点时间戳稳健性：写入统一使用设备当前毫秒；恢复时未来时间或非法值（<=0）按「最旧」处理，
 * 防止时钟异常导致劣质锚点永久占位、后续正常写入无法覆盖。
 */
internal fun sanitizeWatchAnchorAt(rawAt: Long, nowMs: Long = System.currentTimeMillis()): Long =
    if (rawAt <= 0L || rawAt > nowMs) 0L else rawAt

/**
 * 锚点写入裁决：读取永远以 at 最新者为准，与来源（SLIDESHOW/GRID）无关；
 * 更旧 at 的迟到写入返回 null（忽略）。返回 null 表示不需要更新。
 */
internal fun applyWatchAnchorWrite(
    current: WatchAnchor?,
    incoming: WatchAnchor,
): WatchAnchor? {
    if (incoming.itemId.isBlank() || incoming.at <= 0L) return null
    if (current != null && incoming.at < current.at) return null
    if (current == incoming) return null
    return incoming
}

/**
 * 旧存档迁移：仅有 slideshow_pos 且没有对应 anchor 时，用旧 itemId 初始化锚点
 * （source=SLIDESHOW，at=0 即「最旧」，随后任意新写入都会覆盖）。
 * [legacySlideshowPositions] 的 key 是旧放映 key：album_slideshow/{owner}/{collectionId}。
 */
internal fun migrateLegacyWatchAnchors(
    existing: Map<String, WatchAnchor>,
    legacySlideshowPositions: Map<String, SlideshowPosition>,
): Map<String, WatchAnchor> = legacySlideshowPositions.mapNotNull { (slideshowKey, position) ->
    val anchorKey = anchorKeyFromSlideshowKey(slideshowKey) ?: return@mapNotNull null
    if (anchorKey in existing || position.itemId.isBlank()) return@mapNotNull null
    anchorKey to WatchAnchor(position.itemId, WatchAnchorSource.SLIDESHOW, 0L)
}.toMap()

/** 账号 + 相册隔离的最后观看锚点（按 itemId 定位，以操作时间戳 at 最新者为准）。 */
data class WatchAnchor(
    val itemId: String,
    val source: WatchAnchorSource,
    val at: Long,
) {
    internal fun encode(): String = JSONObject()
        .put("itemId", itemId)
        .put("source", source.name)
        .put("at", at)
        .toString()

    companion object {
        internal fun decode(raw: String, nowMs: Long = System.currentTimeMillis()): WatchAnchor? = runCatching {
            val json = JSONObject(raw)
            val itemId = json.optString("itemId")
            if (itemId.isBlank()) null
            else WatchAnchor(
                itemId = itemId,
                source = WatchAnchorSource.fromStored(json.optString("source")),
                at = sanitizeWatchAnchorAt(json.optLong("at", 0L), nowMs),
            )
        }.getOrNull()
    }
}

/** 网格按锚点 itemId 定位的结果（纯函数，便于诊断与单测）。 */
data class WatchAnchorLookup(
    val index: Int,
    val hit: Boolean,
    val reason: String,
)

/** 在网格条目中按 itemId 查找锚点；找不到（条目已删）安全回退顶部索引 0。 */
fun resolveWatchAnchorIndex(
    items: List<MediaItem>,
    anchor: WatchAnchor?,
): WatchAnchorLookup = when {
    items.isEmpty() -> WatchAnchorLookup(0, false, "items_empty")
    anchor == null -> WatchAnchorLookup(0, false, "no_anchor")
    anchor.itemId.isBlank() -> WatchAnchorLookup(0, false, "blank_item_id")
    else -> {
        val found = items.indexOfFirst { it.id == anchor.itemId }
        if (found >= 0) {
            WatchAnchorLookup(found, true, "matched_item_id")
        } else {
            WatchAnchorLookup(0, false, "item_id_not_found")
        }
    }
}

/** 统一锚点读取日志：验证"位置是否恢复"的一行硬证据。 */
internal fun logWatchAnchorUse(anchor: WatchAnchor?, index: Int, hit: Boolean, reason: String) {
    NasDiag.log(
        "ANCHOR",
        "USE source=${anchor?.source?.name ?: "NONE"} itemId=${anchor?.itemId ?: "<null>"} " +
            "index=$index at=${anchor?.at ?: 0} hit=$hit reason=$reason",
    )
}

/** 网格锚点定位耗时日志：attempts=1 表示本次进入网格只定位一次；>500ms 追加 LOCATE_SLOW。 */
internal fun logWatchAnchorLocate(
    albumId: String,
    itemId: String?,
    index: Int,
    elapsedMs: Long,
    attempts: Int,
    hit: Boolean,
    reason: String,
    loadedCount: Int,
    complete: Boolean,
) {
    val itemText = itemId ?: "<null>"
    NasDiag.log(
        "ANCHOR",
        "LOCATE albumId=$albumId itemId=$itemText index=$index elapsedMs=$elapsedMs attempts=$attempts " +
            "hit=$hit reason=$reason loadedCount=$loadedCount complete=$complete",
    )
    if (elapsedMs > 500L) {
        NasDiag.log(
            "ANCHOR",
            "LOCATE_SLOW albumId=$albumId itemId=$itemText index=$index elapsedMs=$elapsedMs " +
                "attempts=$attempts loadedCount=$loadedCount complete=$complete",
        )
    }
}

/** 某相册/文件夹上次放映到的位置（0-based 索引 + 条目 ID 用于校验）。旧存档格式。 */
data class SlideshowPosition(
    val index: Int,
    val itemId: String,
) {
    internal fun encode(): String = JSONObject()
        .put("index", index)
        .put("itemId", itemId)
        .toString()

    companion object {
        internal fun decode(raw: String): SlideshowPosition? = runCatching {
            val json = JSONObject(raw)
            SlideshowPosition(
                index = json.getInt("index"),
                itemId = json.optString("itemId"),
            )
        }.getOrNull()?.takeIf { it.index >= 0 }
    }
}

/**
 * 根据当前播放队列计算安全起始索引：
 * - 从头开始 / 无记录 / 队列为空 → 第 1 张（索引 0）；
 * - 优先用上次记录的 itemId 在新队列中查找新位置并续播那张（排序变化、前后增删后仍跟住同一张）；
 * - 仅当该条目已不存在（被删 / 不在当前放映范围）时才回退到第 1 张（索引 0）。
 */
fun resolveSlideshowStartIndex(
    queue: List<MediaItem>,
    anchor: WatchAnchor?,
    mode: SlideshowStartMode,
): Int = resolveSlideshowStartIndexInternal(
    queue = queue,
    targetItemId = anchor?.itemId,
    savedIndex = -1,
    source = anchor?.source,
    at = anchor?.at ?: 0L,
    mode = mode,
)

/** 兼容旧调用/旧单测的入口：按旧 SlideshowPosition 解析，行为与之前一致。 */
fun resolveSlideshowStartIndex(
    queue: List<MediaItem>,
    saved: SlideshowPosition?,
    mode: SlideshowStartMode,
): Int = resolveSlideshowStartIndexInternal(
    queue = queue,
    targetItemId = saved?.itemId,
    savedIndex = saved?.index ?: -1,
    source = saved?.let { WatchAnchorSource.SLIDESHOW },
    at = 0L,
    mode = mode,
)

private fun resolveSlideshowStartIndexInternal(
    queue: List<MediaItem>,
    targetItemId: String?,
    savedIndex: Int,
    source: WatchAnchorSource?,
    at: Long,
    mode: SlideshowStartMode,
): Int {
    val loadedCount = queue.size
    val result: Int
    val reason: String
    when {
        queue.isEmpty() -> {
            result = 0
            reason = "queue_empty"
        }
        mode == SlideshowStartMode.START_OVER -> {
            result = 0
            reason = "mode_start_over"
        }
        targetItemId == null -> {
            result = 0
            reason = "no_saved_position"
        }
        targetItemId.isBlank() -> {
            result = 0
            reason = "blank_item_id"
        }
        else -> {
            val found = queue.indexOfFirst { it.id == targetItemId }
            if (found >= 0) {
                result = found
                reason = "matched_item_id"
            } else {
                result = 0
                reason = "item_id_not_in_queue"
            }
        }
    }
    val hit = reason == "matched_item_id"
    NasDiag.log(
        "RESTORE",
        "targetItemId=${targetItemId ?: "<null>"} loadedCount=$loadedCount mode=${mode.name} " +
            "hit=$hit resultIndex=$result savedIndex=$savedIndex reason=$reason",
    )
    logWatchAnchorUse(
        anchor = if (targetItemId != null && source != null) {
            WatchAnchor(targetItemId, source, at)
        } else null,
        index = result,
        hit = hit,
        reason = reason,
    )
    return result
}
