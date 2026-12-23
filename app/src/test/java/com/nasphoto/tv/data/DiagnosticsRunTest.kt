/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.data

import com.nasphoto.tv.data.model.MediaItem
import com.nasphoto.tv.data.model.NasConnection
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 本轮诊断运行入口：只驱动真实解析/加载/续播代码并输出 [NPT-DIAG] 日志。
 * 原始 JSON 为按 fnOS album/photos 条目结构构造的本地样本（离线运行，未连接真实飞牛）。
 */
class DiagnosticsRunTest {

    @Test
    fun runDiagnosticsOnce() = runBlocking<Unit> {
        NasDiag.log(
            "RUN",
            "source=local fixture，不代表真机（offline fixture shaped like fnOS album/photos response; no live NAS connection）",
        )
        val repo = FnOsMediaRepository(NasConnection(host = "nas.example", port = 5667))
        val parseMethod = FnOsMediaRepository::class.java
            .getDeclaredMethod("parseMedia", JSONObject::class.java)
            .apply { isAccessible = true }
        fun parse(json: JSONObject): MediaItem? = parseMethod.invoke(repo, json) as MediaItem?

        val rawItems = listOf(
            rawItem(6491, "IMG_20261110_114839.jpg", "2026:11:10 11:48:39"),
            rawItem(6492, "IMG_20261110_115001.jpg", "2026:11:10 11:50:01"),
            rawItem(6493, "IMG_20261110_115102.jpg", "2026:11:10 11:51:02"),
        )
        var albumRequests = 0
        val albums = FnOsAlbums(
            getJson = { path, params ->
                assertEquals("/p/api/v1/album/photos", path)
                albumRequests++
                val offset = params.first { it.first == "offset" }.second.toInt()
                assertEquals("500", params.first { it.first == "limit" }.second)
                // 末页条数 < limit（500）即读完；无 total 字段。
                val page = if (offset == 0) rawItems else emptyList()
                JSONObject()
                    .put("list", JSONArray(page))
            },
            parseMedia = ::parse,
            absolute = { "https://nas.example$it" },
        )

        val first = albums.loadMedia("42", fresh = true)
        assertEquals(listOf("6491", "6492", "6493"), first.map { it.id })
        assertEquals(1, albumRequests)

        val second = albums.loadMedia("42", fresh = false, resume = true)
        assertEquals(first.map { it.id }, second.map { it.id })
        assertEquals(1, albumRequests)

        NasDiag.log("RESTORE", "CASE=hit_in_loaded_queue")
        assertEquals(
            1,
            resolveSlideshowStartIndex(
                first,
                SlideshowPosition(index = 1, itemId = "6492"),
                SlideshowStartMode.RESUME_LAST,
            ),
        )
        NasDiag.log("RESTORE", "CASE=miss_target_not_loaded_yet")
        assertEquals(
            0,
            resolveSlideshowStartIndex(
                first.take(2),
                SlideshowPosition(index = 2, itemId = "6493"),
                SlideshowStartMode.RESUME_LAST,
            ),
        )
        NasDiag.log("RESTORE", "CASE=miss_target_deleted")
        assertEquals(
            0,
            resolveSlideshowStartIndex(
                first,
                SlideshowPosition(index = 2, itemId = "999999"),
                SlideshowStartMode.RESUME_LAST,
            ),
        )
        NasDiag.log(
            "FINALLY",
            "firstIds=${first.map { it.id }} secondIds=${second.map { it.id }} " +
                "cacheHitRequests=0 fixture=local",
        )

        // 离线锚点写入 + 网格定位证据（source=local fixture，不代表真机）。
        val anchorKey = "watch_anchor/local-fixture/album:42"
        try {
            SettingsStore.setWatchAnchor(anchorKey, "6492", WatchAnchorSource.SLIDESHOW, at = 1_000L)
            val anchor = SettingsStore.watchAnchor(anchorKey)!!
            val lookup = resolveWatchAnchorIndex(first, anchor)
            assertEquals(1, lookup.index)
            assertEquals("matched_item_id", lookup.reason)
            logWatchAnchorUse(anchor, lookup.index, lookup.hit, lookup.reason)
            logWatchAnchorLocate(
                albumId = "42",
                itemId = anchor.itemId,
                index = lookup.index,
                elapsedMs = 0L,
                attempts = 1,
                hit = lookup.hit,
                reason = lookup.reason,
                loadedCount = first.size,
                complete = true,
            )
            assertEquals(
                lookup.index,
                resolveSlideshowStartIndex(first, anchor, SlideshowStartMode.RESUME_LAST),
            )
        } finally {
            SettingsStore.reset()
        }
    }

    @Test
    fun parsesRealTopLevelExifGeoAndFallbackTimes() {
        val repo = FnOsMediaRepository(NasConnection(host = "nas.example", port = 5667))
        val parseMethod = FnOsMediaRepository::class.java
            .getDeclaredMethod("parseMedia", JSONObject::class.java)
            .apply { isAccessible = true }
        fun parse(json: JSONObject): MediaItem? = parseMethod.invoke(repo, json) as MediaItem?

        val real = JSONObject()
            .put("id", 7001L)
            .put("fileName", "IMG_7001.jpg")
            .put("category", "photo")
            .put("dateTime", "2026:12:01 08:30:00")
            .put("photoDateTime", "2026:11:30 08:30:00")
            .put("filePath", "/vol1/1000/Photos/IMG_7001.jpg")
            .put("path", "/wrong/path")
            .put("showFilePath", "wrong-show-path")
            .put("make", "Xiaomi")
            .put("model", "Xiaomi 15 Ultra")
            .put("focalLength", "23")
            .put("exposureTime", "1/250")
            .put("fumber", "1.63")
            .put("isoSpeedRatings", "50")
            .put("geo", "中国,浙江省,舟山市,定海区")
        val parsed = parse(real)!!
        assertEquals("Xiaomi", parsed.cameraMake)
        assertEquals("Xiaomi 15 Ultra", parsed.cameraModel)
        assertEquals("23", parsed.focalLength)
        assertEquals("1/250", parsed.shutterSpeed)
        assertEquals("1.63", parsed.aperture)
        assertEquals("50", parsed.iso)
        assertEquals("/vol1/1000/Photos/IMG_7001.jpg", parsed.filePath)
        assertEquals("2026:12:01 08:30:00", parsed.shotAtRaw)
        assertEquals("2026:12:01 08:30:00", parsed.modifyTimeRaw)
        val location = parsed.location!!
        assertEquals("中国,浙江省,舟山市,定海区", location.locality)
        assertNull(location.latitude)
        assertNull(location.longitude)

        // 嵌套 exif 兼容 + 无任何有效时间时修改时间为空（UI 隐藏该行）。
        val nested = JSONObject()
            .put("id", 7002L)
            .put("fileName", "IMG_7002.jpg")
            .put("category", "photo")
            .put("mtime", "1970-01-01 00:00:00")
            .put("exif", JSONObject().put("make", "Apple").put("model", "iPhone").put("fNumber", "1.8").put("isoSpeedRatings", "64"))
        val nestedParsed = parse(nested)!!
        assertEquals("Apple", nestedParsed.cameraMake)
        assertEquals("iPhone", nestedParsed.cameraModel)
        assertEquals("1.8", nestedParsed.aperture)
        assertEquals("64", nestedParsed.iso)
        assertEquals("", nestedParsed.modifyTimeRaw)
        assertNull(resolvePhotoModifiedTime(nestedParsed))
    }

    private fun rawItem(id: Long, fileName: String, dateTime: String): JSONObject {
        val dir = "/vol1/1000/Photos/2026/11/$fileName"
        val exif = JSONObject()
            .put("dateTimeOriginal", dateTime)
            .put("dateTimeDigitized", dateTime)
            .put("make", "Apple")
            .put("model", "iPhone 15 Pro")
            .put("lensModel", "iPhone 15 Pro back triple camera 6.765mm f/1.78")
            .put("focalLength", "6.765")
            .put("fNumber", "1.78")
            .put("exposureTime", "1/120")
            .put("iso", "64")
        val thumb = JSONObject()
            .put("mUrl", "https://nas.example/p/api/v1/stream/p/t/$id/m/uuid-$id?token=secret-thumb-$id")
            .put("sUrl", "https://nas.example/p/api/v1/stream/p/t/$id/s/uuid-$id")
            .put("xsUrl", "https://nas.example/p/api/v1/stream/p/t/$id/xs/uuid-$id")
            .put("xxsUrl", "https://nas.example/p/api/v1/stream/p/t/$id/xxs/uuid-$id")
            .put("originalUrl", "https://nas.example/p/api/v1/stream/p/t/$id/o/uuid-$id")
            .put("videoUrl", "")
        val location = JSONObject()
            .put("latitude", 31.2304)
            .put("longitude", 121.4737)
            .put("countryCode", "CN")
            .put("city", "上海")
            .put("province", "上海")
        val additional = JSONObject()
            .put("thumbnail", thumb)
            .put("location", location)
            .put("exif", JSONObject().put("dateTimeOriginal", dateTime))
        return JSONObject()
            .put("id", id)
            .put("photoUUID", "uuid-$id")
            .put("fileName", fileName)
            .put("name", fileName)
            .put("category", "photo")
            .put("fileType", "photo")
            .put("dateTime", dateTime)
            .put("photoDateTime", dateTime)
            .put("createTime", dateTime)
            .put("mtime", "2026:11:12 09:20:00")
            .put("filePath", dir)
            .put("path", dir)
            .put("showFilePath", "Photos/2026/11/$fileName")
            .put("width", 4032)
            .put("height", 3024)
            .put("fileSize", 3421000L + id)
            .put("isCollect", if (id == 6491L) 1 else 0)
            .put("isLive", 0)
            .put("rotation", 0)
            .put("mediaDuration", 0)
            .put("accessToken", "eyJhbGciOiJIUzI1NiJ9.DEMO.TOKEN")
            .put("thumbnailUrl", "https://nas.example/p/api/v1/stream/thumb?token=secret-top-$id&size=m")
            .put("exif", exif.toString())
            .put("exifInfo", JSONObject().put("make", "Apple").put("model", "iPhone 15 Pro"))
            .put("additional", additional)
            .put("location", location)
            .put("address", JSONObject().put("city", "上海").put("province", "上海"))
    }
}
