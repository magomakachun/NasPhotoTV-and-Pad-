/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.data

import com.nasphoto.tv.data.model.MediaItem

/**
 * 单次锚点定位的裁决结果（纯数据，便于在无设备环境单测）。
 * UI 只按字段打印日志/设置落点，不自行判断是否应该回退或等待。
 */
data class AnchorLocateDecision(
    val shouldRun: Boolean,
    val emitCheck: Boolean,
    val emitFinal: Boolean,
    val emitBeforeAfter: Boolean,
    val requestFocus: Boolean,
    val waitForMore: Boolean,
    val resolved: Boolean,
    val attempts: Int,
    val index: Int,
    val hit: Boolean,
    val reason: String,
    val loadedCount: Int,
    val complete: Boolean,
)

/**
 * 网格锚点定位状态机：
 * - 每次进入网格只允许产出一次最终 LOCATE（[finalEmits] 恒 <= 1）；
 * - 锚点非空且仍在分页、当前已加载条目未命中锚点时只发 CHECK 并等待；
 * - 数据读完仍找不到锚点（条目已删）时回退 index=0、reason=item_id_not_found，只尝试一次；
 * - 解析后再次调用（重组/新数据/焦点变化）直接返回 shouldRun=false，不产生任何副作用。
 */
class AnchorLocateOnce {
    var resolved: Boolean = false
        private set
    var checks: Int = 0
        private set
    var finalEmits: Int = 0
        private set

    fun next(
        items: List<MediaItem>,
        anchor: WatchAnchor?,
        loading: Boolean,
        error: Boolean = false,
    ): AnchorLocateDecision {
        val complete = !loading && !error
        if (resolved) {
            return AnchorLocateDecision(
                shouldRun = false,
                emitCheck = false,
                emitFinal = false,
                emitBeforeAfter = false,
                requestFocus = false,
                waitForMore = false,
                resolved = true,
                attempts = checks,
                index = 0,
                hit = false,
                reason = "already_resolved",
                loadedCount = items.size,
                complete = complete,
            )
        }
        if (items.isEmpty()) {
            if (loading) {
                return AnchorLocateDecision(
                    shouldRun = false,
                    emitCheck = false,
                    emitFinal = false,
                    emitBeforeAfter = false,
                    requestFocus = false,
                    waitForMore = true,
                    resolved = false,
                    attempts = checks,
                    index = 0,
                    hit = false,
                    reason = "items_empty_loading",
                    loadedCount = 0,
                    complete = false,
                )
            }
            resolved = true
            if (anchor == null) {
                return AnchorLocateDecision(
                    shouldRun = false,
                    emitCheck = false,
                    emitFinal = false,
                    emitBeforeAfter = false,
                    requestFocus = false,
                    waitForMore = false,
                    resolved = true,
                    attempts = 1,
                    index = 0,
                    hit = false,
                    reason = "no_anchor",
                    loadedCount = 0,
                    complete = complete,
                )
            }
            finalEmits += 1
            return AnchorLocateDecision(
                shouldRun = true,
                emitCheck = false,
                emitFinal = true,
                emitBeforeAfter = true,
                requestFocus = false,
                waitForMore = false,
                resolved = true,
                attempts = 1,
                index = 0,
                hit = false,
                reason = "item_id_not_found",
                loadedCount = 0,
                complete = complete,
            )
        }
        checks += 1
        val lookup = resolveWatchAnchorIndex(items, anchor)
        if (anchor != null && !lookup.hit && loading) {
            return AnchorLocateDecision(
                shouldRun = true,
                emitCheck = true,
                emitFinal = false,
                emitBeforeAfter = false,
                requestFocus = false,
                waitForMore = true,
                resolved = false,
                attempts = checks,
                index = lookup.index,
                hit = lookup.hit,
                reason = lookup.reason,
                loadedCount = items.size,
                complete = complete,
            )
        }
        resolved = true
        finalEmits += 1
        return AnchorLocateDecision(
            shouldRun = true,
            emitCheck = true,
            emitFinal = true,
            emitBeforeAfter = true,
            requestFocus = anchor != null,
            waitForMore = false,
            resolved = true,
            attempts = checks,
            index = lookup.index,
            hit = lookup.hit,
            reason = lookup.reason,
            loadedCount = items.size,
            complete = complete,
        )
    }
}

/**
 * 排序切换是否应把网格重置回顶部：进入/重入网格时 seenSort 与 currentSort 相同不会触发；
 * 锚点尚未完成定位时（anchorPending）让位给锚点定位，避免把落点抢回顶部。
 */
internal fun shouldResetGridToTopOnSortChange(
    seenSort: Any?,
    currentSort: Any?,
    anchorPending: Boolean,
): Boolean = seenSort != currentSort && !anchorPending
