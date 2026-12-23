/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.data

import com.nasphoto.tv.data.fn.FnOsException
import com.nasphoto.tv.data.model.MediaItem
import com.nasphoto.tv.data.model.MediaType
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FnOsAlbumsTest {
    @Test
    fun personalAndSharedReachAlbum301DespiteShortPagesAndMissingCounts() = runBlocking<Unit> {
        val offsets = mutableMapOf<String, MutableList<Int>>()
        val albums = albums { path, offset ->
            offsets.getOrPut(path) { mutableListOf() }.add(offset)
            // 第 301 本同时出现在我的相册和分享给我中。
            val first = if (path == OWN) 1 else 301
            albumPage((offset until minOf(301, offset + 50)).map { first + it })
        }
        val own = albums.loadAlbums(AlbumSource.OWN)
        val shared = albums.loadAlbums(AlbumSource.SHARED)
        assertEquals(301, own.size)
        assertEquals(301, shared.size)
        assertEquals("301", own.last().id)
        assertEquals("601", shared.last().id)
        assertEquals(601, (own + shared).distinctBy { it.id }.size)
        val expected = listOf(0, 50, 100, 150, 200, 250, 300, 301)
        assertEquals(expected, offsets[OWN])
        assertEquals(expected, offsets[SHARED])
    }

    @Test
    fun sharedRetryContinuesAtFailedPageWhileOwnRemainsAvailable() = runBlocking<Unit> {
        val error = IOException("offline")
        val offsets = mutableListOf<Int>()
        var offline = true
        val albums = albums { path, offset ->
            if (path == OWN) return@albums albumPage(listOf(10)).put("total", 1)
            offsets += offset
            when (offset) {
                0 -> albumPage(listOf(1, 2)).put("total", 4)
                2 -> if (offline) throw error else albumPage(listOf(2, 3))
                4 -> albumPage(listOf(4))
                else -> error("offset $offset")
            }
        }
        var visible = emptyList<String>()
        assertSame(error, failure {
            albums.loadAlbums(AlbumSource.SHARED) { items -> visible = items.map { it.id } }
        })
        assertEquals(listOf("1", "2"), visible)
        assertEquals("10", albums.loadAlbums(AlbumSource.OWN).single().id)
        offline = false
        val resumed = albums.loadAlbums(AlbumSource.SHARED, resume = true)
        assertEquals(listOf("1", "2", "3", "4"), resumed.map { it.id })
        assertEquals(listOf(0, 2, 2, 4), offsets)
    }

    @Test
    fun mediaShortLastPageFinishesWithoutTotalAndIsCached() = runBlocking<Unit> {
        var requests = 0
        val albums = albums { path, offset ->
            if (path == OWN) {
                val row = JSONObject().put("albumId", 1).put("photoCount", 2)
                JSONObject().put("list", JSONArray().put(row)).put("total", 1)
            } else {
                requests++
                assertEquals(0, offset)
                mediaPage(listOf(1, 2))
            }
        }
        albums.loadAlbums(AlbumSource.OWN)
        val items = albums.loadMedia("1", fresh = false)
        assertEquals(listOf("1", "2"), items.map { it.id })
        assertEquals(1, requests)
        assertSame(items, albums.loadMedia("1", fresh = false, resume = true))
        assertEquals(1, requests)
    }

    @Test
    fun mediaFullPagesWithNullTotalFinishOnEmptyPage() = runBlocking<Unit> {
        val offsets = mutableListOf<Int>()
        val albums = albums { _, offset ->
            offsets += offset
            if (offset == 0) mediaPage((1..500).toList()) else mediaPage(emptyList())
        }
        val items = albums.loadMedia("1", fresh = true)
        assertEquals(500, items.size)
        assertEquals(listOf(0, 500), offsets)
    }

    @Test
    fun partialDirectoryStillGuardsAgainstTruncatedAlbums() = runBlocking<Unit> {
        var fixed = false
        val albums = albums { path, offset ->
            when {
                path == SHARED && offset == 0 -> {
                    val row = JSONObject().put("albumId", 1).put("photoCount", 2)
                    JSONObject().put("list", JSONArray().put(row)).put("total", 3)
                }
                path == SHARED -> throw IOException("offline")
                fixed -> mediaPage(listOf(1, 2)).put("total", 2)
                else -> JSONObject()
            }
        }
        var published = false
        assertTrue(failure {
            albums.loadAlbums(AlbumSource.SHARED) { published = it.single().itemCount == 2 }
        } is IOException)
        assertTrue(published)
        assertTrue(failure { albums.loadMedia("1", true) } is IllegalStateException)
        assertNull(albums.findMedia("1"))
        fixed = true
        assertEquals(2, albums.loadMedia("1", false).size)
    }

    @Test
    fun longAlbumContinuesToItem20001AndOnlyThenCachesTheCompleteResult() = runBlocking<Unit> {
        var pages = 0
        val albums = albums { path, offset ->
            assertEquals(MEDIA, path)
            pages++
            mediaPage((offset until minOf(20_001, offset + 500)).map { it + 1 }).put("total", "20001")
        }
        val progress = mutableListOf<Int>()
        val items = albums.loadMedia("9", fresh = false) {
            progress += it.size
            if (it.size < 20_001) assertNull(albums.findMedia("1"))
        }
        assertEquals(20_001, items.size)
        assertEquals("20001", items.last().id)
        assertEquals("9", items.last().albumId)
        assertEquals(500, progress.first())
        assertEquals(20_001, progress.last())
        assertSame(items, albums.loadMedia("9", fresh = false))
        assertEquals(41, pages)
    }

    @Test
    fun shortLastPageFinishesEvenIfTotalIsMissingOrDifferent() = runBlocking<Unit> {
        for (total in listOf(null, 4)) {
            val offsets = mutableListOf<Int>()
            val albums = albums { _, offset ->
                offsets += offset
                mediaPage(listOf(1, 2)).also { page -> if (total != null) page.put("total", total) }
            }
            val items = albums.loadMedia("10", fresh = true)
            assertEquals(listOf("1", "2"), items.map { it.id })
            assertEquals(listOf(0), offsets)
        }
    }

    @Test
    fun interruptedAlbumOnlyUsesItsCheckpointForExplicitRetry() = runBlocking<Unit> {
        var valid = false
        val offsets = mutableListOf<Int>()
        val albums = albums { _, offset ->
            offsets += offset
            when {
                valid -> mediaPage(listOf(5)).put("total", 1)
                offset == 0 -> mediaPage((1..500).toList())
                else -> throw IOException("offline")
            }
        }
        assertTrue(failure { albums.loadMedia("1", fresh = false) } is IOException)
        assertNull(albums.findMedia("1"))
        valid = true
        assertEquals("5", albums.loadMedia("1", fresh = false).single().id)
        assertEquals(listOf(0, 500, 0), offsets)
    }

    @Test
    fun accessChangesClearDisplayedItemsAndDropPreviousCheckpoints() = runBlocking<Unit> {
        var revoked = false
        val offsets = mutableListOf<Int>()
        val albums = albums { _, offset ->
            offsets += offset
            if (revoked) throw FnOsException("拒绝访问", httpStatus = 403)
            if (offset == 0) mediaPage((1..500).toList()) else throw IOException("offline")
        }
        val visible = mutableListOf<Int>()
        assertTrue(failure { albums.loadMedia("1", true) { visible += it.size } } is IOException)
        revoked = true
        assertTrue(failure { albums.loadMedia("1", true, resume = true) { visible += it.size } } is FnOsException)
        assertEquals(listOf(500, 0), visible)
        assertTrue(failure { albums.loadMedia("1", true, resume = true) } is FnOsException)
        assertEquals(listOf(0, 500, 500, 0), offsets)
    }

    @Test
    fun invalidatingDuringARefreshSuppressesLateProgressAndCacheWrites() = runBlocking<Unit> {
        val firstRequested = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        var first = true
        val albums = albums { _, _ ->
            if (first) {
                first = false
                firstRequested.complete(Unit)
                releaseFirst.await()
                mediaPage(listOf(1)).put("total", 1)
            } else mediaPage(listOf(2)).put("total", 1)
        }
        val late = async {
            failure { albums.loadMedia("1", true) { throw AssertionError("stale progress") } }
        }
        firstRequested.await()
        albums.invalidateMedia()
        assertEquals("2", albums.loadMedia("1", false).single().id)
        releaseFirst.complete(Unit)
        assertTrue(late.await() is IllegalStateException)
        assertNull(albums.findMedia("1"))
        assertEquals("2", albums.findMedia("2")?.id)
    }

    @Test
    fun invalidPagesAreNotEmptyAndCancellationIsNotSwallowed() = runBlocking<Unit> {
        val canceled = CancellationException("switched")
        assertSame(canceled, failure { albums { _, _ -> throw canceled }.loadAlbums(AlbumSource.OWN) })
        val broken = albums { _, _ -> JSONObject() }
        assertTrue(failure { broken.loadMedia("42", true) } is IllegalStateException)
        val empty = albums { _, _ -> JSONObject().put("total", 0) }
        assertTrue(empty.loadAlbums(AlbumSource.SHARED).isEmpty())
    }

    @Test
    fun unknownTotalFullPagesContinueUntilEmptyPage() = runBlocking<Unit> {
        var requests = 0
        val albums = albums { _, offset ->
            requests++
            check(requests < 100) { "pagination did not stop" }
            if (offset >= 1000) mediaPage(emptyList()) else mediaPage((offset until offset + 500).map { it + 1 })
        }
        val items = albums.loadMedia("42", fresh = true)
        assertEquals(1000, items.size)
        assertEquals("1000", items.last().id)
        assertEquals(3, requests)
    }

    @Test
    fun mediaCompletionRulesTreatShortPageEmptyPageAndAlwaysNullTotalAsDone() = runBlocking<Unit> {
        // 1) 末页条数 < 500：即使 total 缺失也直接判读完。
        run {
            val offsets = mutableListOf<Int>()
            val albums = albums { _, offset ->
                offsets += offset
                if (offset == 0) mediaPage((1..500).toList()) else mediaPage((501..623).toList())
            }
            val items = albums.loadMedia("short", fresh = true)
            assertEquals(623, items.size)
            assertEquals(listOf(0, 500), offsets)
        }

        // 2) 空页：满页后返回空页立即读完（total 缺失/null 不影响）。
        run {
            val offsets = mutableListOf<Int>()
            val albums = albums { _, offset ->
                offsets += offset
                if (offset == 0) {
                    mediaPage((1..500).toList()).put("total", JSONObject.NULL)
                } else {
                    mediaPage(emptyList()).put("total", JSONObject.NULL)
                }
            }
            val items = albums.loadMedia("empty", fresh = true)
            assertEquals(500, items.size)
            assertEquals(listOf(0, 500), offsets)
        }

        // 3) total 恒为 null：不得判「未读完」，按末页 <500 结束。
        run {
            val offsets = mutableListOf<Int>()
            val albums = albums { _, offset ->
                offsets += offset
                val ids = when (offset) {
                    0 -> (1..500).toList()
                    500 -> (501..1000).toList()
                    else -> (1001..1050).toList()
                }
                mediaPage(ids).put("total", JSONObject.NULL)
            }
            val items = albums.loadMedia("null-total", fresh = true)
            assertEquals(1050, items.size)
            assertEquals(listOf(0, 500, 1000), offsets)
        }
    }

    private fun albums(get: suspend (String, Int) -> JSONObject) = FnOsAlbums(
        getJson = { path, params -> get(path, params.toMap().getValue("offset").toInt()) },
        parseMedia = { json ->
            val id = json.getString("id")
            MediaItem(id = id, title = id, type = MediaType.PHOTO, url = "")
        },
        absolute = { it },
    )

    private fun albumPage(ids: List<Int>) =
        JSONObject().put("list", JSONArray(ids.map { JSONObject().put("albumId", it) }))

    private fun mediaPage(ids: List<Int>) =
        JSONObject().put("list", JSONArray(ids.map { JSONObject().put("id", it.toString()) }))

    private suspend fun failure(block: suspend () -> Unit): Exception {
        try {
            block()
        } catch (error: Exception) {
            return error
        }
        throw AssertionError("Expected failure")
    }

    private companion object {
        const val OWN = "/p/api/v1/album/list"
        const val SHARED = "/p/api/v1/album_grant/list_to_me"
        const val MEDIA = "/p/api/v1/album/photos"
    }
}
