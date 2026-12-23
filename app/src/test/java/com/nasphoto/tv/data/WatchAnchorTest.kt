/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.data

import com.nasphoto.tv.data.model.MediaItem
import com.nasphoto.tv.data.model.MediaType
import com.nasphoto.tv.data.model.NasAccount
import com.nasphoto.tv.data.model.NasConnection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WatchAnchorTest {

    private val connection = NasConnection(
        host = "anchor.unit.invalid",
        accounts = listOf(NasAccount("a", "one"), NasAccount("b", "two")),
        activeAccountId = "a",
    )

    @Before
    fun setUp() {
        SettingsStore.updateNas { connection }
    }

    @After
    fun tearDown() {
        SettingsStore.reset()
    }

    @Test
    fun latestAtAlwaysWinsRegardlessOfSource() {
        var stored: WatchAnchor? = null
        fun write(itemId: String, source: WatchAnchorSource, at: Long) {
            applyWatchAnchorWrite(stored, WatchAnchor(itemId, source, at))?.let { stored = it }
        }
        write("item-100", WatchAnchorSource.SLIDESHOW, 100L)
        assertEquals("item-100", stored?.itemId)

        write("item-200-grid", WatchAnchorSource.GRID, 200L)
        assertEquals("item-200-grid", stored?.itemId)
        assertEquals(WatchAnchorSource.GRID, stored?.source)

        // 迟到的旧 at（无论来源）不得覆盖更新锚点。
        write("item-150-stale", WatchAnchorSource.SLIDESHOW, 150L)
        assertEquals("item-200-grid", stored?.itemId)
        write("item-120-grid-stale", WatchAnchorSource.GRID, 120L)
        assertEquals("item-200-grid", stored?.itemId)

        // 任意来源只要 at 更新就覆盖。
        write("item-300-slideshow", WatchAnchorSource.SLIDESHOW, 300L)
        assertEquals("item-300-slideshow", stored?.itemId)
        assertEquals(WatchAnchorSource.SLIDESHOW, stored?.source)
        write("item-250-grid-stale", WatchAnchorSource.GRID, 250L)
        assertEquals("item-300-slideshow", stored?.itemId)

        // 相同 at 的后写覆盖（不依赖来源顺序）。
        write("item-300b-grid", WatchAnchorSource.GRID, 300L)
        assertEquals("item-300b-grid", stored?.itemId)
        assertEquals(WatchAnchorSource.GRID, stored?.source)

        // 空 itemId / 非正 at 忽略。
        assertNull(applyWatchAnchorWrite(stored, WatchAnchor("", WatchAnchorSource.GRID, 999L)))
        assertNull(applyWatchAnchorWrite(stored, WatchAnchor("bad", WatchAnchorSource.GRID, 0L)))
    }

    @Test
    fun legacySlideshowPositionMigratesAsOldestAndNewWriteOverrides() {
        val legacyKey = "album_slideshow/ownerA/album:1"
        val migrated = migrateLegacyWatchAnchors(
            existing = emptyMap(),
            legacySlideshowPositions = mapOf(legacyKey to SlideshowPosition(index = 7, itemId = "6492")),
        )
        val anchorKey = "watch_anchor/ownerA/album:1"
        val anchor = migrated[anchorKey]!!
        assertEquals("6492", anchor.itemId)
        assertEquals(WatchAnchorSource.SLIDESHOW, anchor.source)
        assertEquals(0L, anchor.at) // 最旧

        // 后续任意新写入覆盖迁移锚点。
        val newWrite = applyWatchAnchorWrite(anchor, WatchAnchor("7000", WatchAnchorSource.GRID, 1_000L))!!
        assertEquals("7000", newWrite.itemId)
        assertEquals(WatchAnchorSource.GRID, newWrite.source)
        assertEquals(1_000L, newWrite.at)

        // 已有 anchor 时迁移不得覆盖。
        val existing = mapOf(anchorKey to WatchAnchor("9999", WatchAnchorSource.GRID, 5_000L))
        assertTrue(
            migrateLegacyWatchAnchors(
                existing = existing,
                legacySlideshowPositions = mapOf(legacyKey to SlideshowPosition(7, "6492")),
            ).isEmpty(),
        )
    }

    @Test
    fun locateFindsIndexByItemIdAndMissingItemFallsBackToTop() {
        val items = listOf(item("6491"), item("6492"), item("6493"))

        val hit = resolveWatchAnchorIndex(items, WatchAnchor("6493", WatchAnchorSource.GRID, 10L))
        assertEquals(2, hit.index)
        assertTrue(hit.hit)
        assertEquals("matched_item_id", hit.reason)

        val deleted = resolveWatchAnchorIndex(items, WatchAnchor("999999", WatchAnchorSource.SLIDESHOW, 10L))
        assertEquals(0, deleted.index)
        assertFalse(deleted.hit)
        assertEquals("item_id_not_found", deleted.reason)

        val noAnchor = resolveWatchAnchorIndex(items, null)
        assertEquals(0, noAnchor.index)
        assertFalse(noAnchor.hit)
        assertEquals("no_anchor", noAnchor.reason)
    }

    @Test
    fun anchorsAreIsolatedByOwnerAndAlbum() {
        assertNotEquals(
            watchAnchorKeyFor("ownerA", "album:1"),
            watchAnchorKeyFor("ownerB", "album:1"),
        )
        assertNotEquals(
            watchAnchorKeyFor("ownerA", "album:1"),
            watchAnchorKeyFor("ownerA", "album:2"),
        )

        val keyA1 = SettingsStore.watchAnchorKey("album:1")
        val keyA2 = SettingsStore.watchAnchorKey("album:2")
        assertNotEquals(keyA1, keyA2)
        SettingsStore.setWatchAnchor(keyA1, "100", WatchAnchorSource.GRID, at = 1_000L)
        SettingsStore.setWatchAnchor(keyA2, "200", WatchAnchorSource.GRID, at = 1_000L)

        SettingsStore.switchAccount("b")
        val keyB1 = SettingsStore.watchAnchorKey("album:1")
        assertNotEquals(keyA1, keyB1)
        assertNull(SettingsStore.watchAnchor(keyB1))
        SettingsStore.setWatchAnchor(keyB1, "300", WatchAnchorSource.SLIDESHOW, at = 1_000L)

        assertEquals("100", SettingsStore.watchAnchor(keyA1)?.itemId)
        assertEquals("200", SettingsStore.watchAnchor(keyA2)?.itemId)
        assertEquals("300", SettingsStore.watchAnchor(keyB1)?.itemId)

        // 切回 A：更旧 at 的迟到写入不能覆盖。
        SettingsStore.switchAccount("a")
        SettingsStore.setWatchAnchor(keyA1, "999", WatchAnchorSource.SLIDESHOW, at = 500L)
        assertEquals("100", SettingsStore.watchAnchor(keyA1)?.itemId)
    }

    @Test
    fun futureOrIllegalAtIsTreatedAsOldestOnRestore() {
        val now = 1_700_000_000_000L
        assertEquals(0L, sanitizeWatchAnchorAt(now + 60_000L, now))
        assertEquals(0L, sanitizeWatchAnchorAt(0L, now))
        assertEquals(0L, sanitizeWatchAnchorAt(-1L, now))
        assertEquals(500L, sanitizeWatchAnchorAt(500L, now))
        assertEquals(now, sanitizeWatchAnchorAt(now, now))

        val futureRaw = WatchAnchor("6492", WatchAnchorSource.GRID, now + 999_000L).encode()
        assertEquals(0L, WatchAnchor.decode(futureRaw, now)?.at)
        val normalRaw = WatchAnchor("6492", WatchAnchorSource.SLIDESHOW, 500L).encode()
        val normal = WatchAnchor.decode(normalRaw, now)!!
        assertEquals(500L, normal.at)
        assertEquals(WatchAnchorSource.SLIDESHOW, normal.source)
        assertNull(WatchAnchor.decode("""{"itemId":""}""", now))

        // 未来时间被归零后，新写入（设备当前毫秒）可覆盖。
        val sanitized = WatchAnchor.decode(futureRaw, now)!!
        val replaced = applyWatchAnchorWrite(sanitized, WatchAnchor("7000", WatchAnchorSource.GRID, now))!!
        assertEquals("7000", replaced.itemId)
    }

    private fun item(id: String) = MediaItem(
        id = id,
        title = id,
        type = MediaType.PHOTO,
        url = "",
    )
}
