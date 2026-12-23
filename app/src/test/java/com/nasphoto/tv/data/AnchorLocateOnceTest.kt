/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.data

import com.nasphoto.tv.data.model.MediaItem
import com.nasphoto.tv.data.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnchorLocateOnceTest {

    private fun item(id: String) = MediaItem(
        id = id,
        title = "IMG_$id",
        type = MediaType.PHOTO,
        url = "https://nas.invalid/preview/$id",
    )

    private val items = listOf(item("6491"), item("6492"), item("6493"))
    private val anchor = WatchAnchor("6492", WatchAnchorSource.SLIDESHOW, 1000L)

    @Test
    fun anchorLocateEmitsFinalAndRequestsFocusOnlyOnceAcrossRecompositions() {
        val once = AnchorLocateOnce()
        var finalEmitCount = 0
        var requestFocusCount = 0

        val first = once.next(items, anchor, loading = false)
        if (first.emitFinal) finalEmitCount++
        if (first.requestFocus) requestFocusCount++

        assertEquals(1, finalEmitCount)
        assertEquals(1, requestFocusCount)
        assertTrue(first.emitFinal)
        assertTrue(first.requestFocus)
        assertTrue(first.hit)
        assertEquals(1, first.index)
        assertEquals("matched_item_id", first.reason)
        assertEquals(1, first.attempts)
        assertEquals(1, once.finalEmits)

        // 连续多次“重组”/新数据/焦点变化：不再产出最终 LOCATE，也不再请求焦点。
        repeat(6) { round ->
            val next = once.next(
                items = if (round % 2 == 0) items else items + item("6494"),
                anchor = anchor,
                loading = round % 2 == 0,
            )
            assertFalse(next.shouldRun)
            assertFalse(next.emitFinal)
            assertFalse(next.requestFocus)
            assertTrue(next.resolved)
            if (next.emitFinal) finalEmitCount++
            if (next.requestFocus) requestFocusCount++
        }
        assertEquals(1, finalEmitCount)
        assertEquals(1, requestFocusCount)
        assertEquals(1, once.finalEmits)
    }

    @Test
    fun incompletePagesDoNotEmitFinalLocateUntilAnchorIndexIsCovered() {
        val once = AnchorLocateOnce()
        val anchorOnLaterPage = WatchAnchor("6493", WatchAnchorSource.GRID, 2000L)

        val page1 = listOf(item("6491"), item("6492"))
        val first = once.next(page1, anchorOnLaterPage, loading = true)
        assertTrue(first.emitCheck)
        assertFalse(first.emitFinal)
        assertTrue(first.waitForMore)
        assertFalse(first.resolved)
        assertEquals(0, once.finalEmits)

        // 同一批数据再次重组：仍只等待，不得出结论。
        val second = once.next(page1, anchorOnLaterPage, loading = true)
        assertTrue(second.emitCheck)
        assertFalse(second.emitFinal)
        assertTrue(second.waitForMore)
        assertEquals(0, once.finalEmits)

        // 后续页覆盖锚点索引：发出且仅一条最终 LOCATE。
        val third = once.next(page1 + item("6493"), anchorOnLaterPage, loading = true)
        assertTrue(third.emitCheck)
        assertTrue(third.emitFinal)
        assertTrue(third.hit)
        assertEquals(2, third.index)
        assertTrue(third.requestFocus)
        assertEquals(1, once.finalEmits)

        // 之后分页继续完成/触发重组：不再产出最终 LOCATE。
        repeat(4) {
            val later = once.next(page1 + listOf(item("6493"), item("6494")), anchorOnLaterPage, loading = false)
            assertFalse(later.shouldRun)
            assertFalse(later.emitFinal)
        }
        assertEquals(1, once.finalEmits)
    }

    @Test
    fun missingAnchorFallsBackToTopOnceWithoutRetry() {
        val deleted = WatchAnchor("999999", WatchAnchorSource.SLIDESHOW, 3000L)
        val once = AnchorLocateOnce()

        val decision = once.next(items, deleted, loading = false)
        assertTrue(decision.shouldRun)
        assertTrue(decision.emitFinal)
        assertEquals(0, decision.index)
        assertFalse(decision.hit)
        assertEquals("item_id_not_found", decision.reason)
        assertEquals(1, once.finalEmits)

        // 无重试：后续调用不再发最终 LOCATE，也不会崩溃。
        repeat(5) {
            val next = once.next(items, deleted, loading = false)
            assertFalse(next.emitFinal)
            assertFalse(next.shouldRun)
        }
        assertEquals(1, once.finalEmits)

        // 空相册 + 锚点：一次 LOCATE item_id_not_found 后 resolved。
        val emptyOnce = AnchorLocateOnce()
        val empty = emptyOnce.next(emptyList(), deleted, loading = false, error = false)
        assertTrue(empty.emitFinal)
        assertEquals(0, empty.index)
        assertEquals("item_id_not_found", empty.reason)
        assertEquals(1, empty.attempts)
        assertTrue(empty.resolved)
        assertFalse(emptyOnce.next(emptyList(), deleted, loading = false).emitFinal)
        assertEquals(1, emptyOnce.finalEmits)
    }

    @Test
    fun sortChangeNeverScrollsToTopWhileAnchorLocateIsPending() {
        // 进入/重入网格：seenSort 与 currentSort 相同，无论是否有锚点都不回顶。
        assertFalse(shouldResetGridToTopOnSortChange(seenSort = 1, currentSort = 1, anchorPending = true))
        assertFalse(shouldResetGridToTopOnSortChange(seenSort = 1, currentSort = 1, anchorPending = false))

        // 锚点尚未完成定位时，即使排序值发生变化也让位给锚点定位，不把落点抢回顶部。
        assertFalse(shouldResetGridToTopOnSortChange(seenSort = 1, currentSort = 2, anchorPending = true))

        // 锚点定位完成后，用户主动切换排序仍然回顶。
        assertTrue(shouldResetGridToTopOnSortChange(seenSort = 1, currentSort = 2, anchorPending = false))
        // 无锚点直接切排序回顶。
        assertTrue(shouldResetGridToTopOnSortChange(seenSort = null, currentSort = 2, anchorPending = false))
    }
}
