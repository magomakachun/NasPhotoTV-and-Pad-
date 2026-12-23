/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.data

import com.nasphoto.tv.data.model.MediaItem
import com.nasphoto.tv.data.model.MediaType
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhotoInfoFormatTest {

    @Test
    fun cameraModelDeduplicatesBrandPrefixAndContainment() {
        // 1) 典型 fnOS：make=Canon，model 已带品牌前缀 → 只显示 model，不再重复 Canon。
        assertEquals("Canon EOS 5D Mark III", formatCameraModel("Canon", "Canon EOS 5D Mark III"))
        // 2) 品牌名完全相同 → 只显示一次。
        assertEquals("Sony", formatCameraModel("Sony", "Sony"))
        // 3) model 不含 make → 拼接 make + model。
        assertEquals("Canon EOS R5", formatCameraModel("Canon", "EOS R5"))
        // 4) 空 make → 只显示 model。
        assertEquals("iPhone 15 Pro", formatCameraModel("   ", "iPhone 15 Pro"))
        // 5) 空 model → 只显示 make。
        assertEquals("Apple", formatCameraModel("Apple", ""))
        // 6) 大小写与首尾空格忽略 + model 中段包含 make。
        assertEquals("CANON EOS R5", formatCameraModel("  canon ", "  CANON EOS R5 "))
        assertEquals("My Canon EOS", formatCameraModel("Canon", "My Canon EOS"))
        // 7) 都缺失 → 空串，信息页整行隐藏。
        assertEquals("", formatCameraModel("", "  "))
        assertEquals("", formatCameraModel("null", "0"))
    }

    @Test
    fun missingOrPlaceholderExifValuesAreHidden() {
        val blankValues = listOf("", "  ", "null", "NULL", "0", "0.0", "-", "N/A")
        for (raw in blankValues) {
            assertNull("focal=$raw", formatExifFocal(raw))
            assertNull("aperture=$raw", formatExifAperture(raw))
            assertNull("shutter=$raw", formatExifShutter(raw))
            assertNull("iso=$raw", formatExifIso(raw))
        }
        assertNull(formatExifFocal("0 mm"))
        assertNull(formatExifAperture("f/0"))
        assertNull(formatExifShutter("1/0"))
        assertNull(formatExifShutter("0/125"))
        assertNull(formatExifIso("ISO 0"))
    }

    @Test
    fun validExifValuesKeepExpectedUnits() {
        assertEquals("23 mm", formatExifFocal("23"))
        assertEquals("6.765mm", formatExifFocal("6.765mm"))
        assertEquals("f/1.63", formatExifAperture("1.63"))
        assertEquals("f/1.8", formatExifAperture("f/1.8"))
        assertEquals("1/250 秒", formatExifShutter("1/250"))
        assertEquals("1/250s", formatExifShutter("1/250s"))
        assertEquals("ISO 50", formatExifIso("50"))
        assertEquals("ISO 64", formatExifIso("ISO 64"))
    }

    @Test
    fun illegalAndEpochShotTimesAreHidden() {
        val item = MediaItem(
            id = "1",
            title = "IMG_0001",
            type = MediaType.PHOTO,
            url = "",
            shotAtRaw = "1970-01-01 00:00:00",
            modifyTimeRaw = "1970:01:01 00:00:00",
        )
        assertNull(resolvePhotoShotTime(item))
        assertNull(resolvePhotoModifiedTime(item))
        assertNull(parsePhotoDateTime("null"))
        assertNull(parsePhotoDateTime(""))
    }

    @Test
    fun geoPlaceNameIsParsedWithoutCoordinatesAndHasNoMapTarget() {
        val location = parseFnOsPhotoLocation(
            JSONObject().put("geo", "中国,浙江省,舟山市,定海区,新桥路,城东街道"),
        )!!
        assertEquals("中国,浙江省,舟山市,定海区,新桥路,城东街道", location.locality)
        assertEquals("", location.region)
        assertNull(location.latitude)
        assertNull(location.longitude)
    }

    @Test
    fun infoDiagnosticLineExposesDedupeHiddenRowsAndCoordinateFlag() {
        val item = MediaItem(
            id = "1",
            title = "IMG_0001",
            type = MediaType.PHOTO,
            url = "",
            cameraMake = "Canon",
            cameraModel = "Canon EOS 5D Mark III",
            aperture = "",
            iso = "0",
        )
        val line = buildInfoDiagnosticMessage(
            item = item,
            geo = "舟山",
            hasCoord = false,
            visibleRows = setOf("机型", "完整路径", "位置"),
        )
        assertEquals(true, line.contains("make=Canon"))
        assertEquals(true, line.contains("model=Canon EOS 5D Mark III"))
        assertEquals(true, line.contains("displayModel=Canon EOS 5D Mark III"))
        assertEquals(true, line.contains("aperture=<none>"))
        assertEquals(true, line.contains("iso=<none>"))
        assertEquals(true, line.contains("geo=舟山"))
        assertEquals(true, line.contains("hasCoord=false"))
        assertEquals(true, line.contains("hiddenRows=["))
        assertEquals(true, line.contains("光圈"))
        assertEquals(true, line.contains("ISO"))
        assertEquals(true, line.contains("地图入口"))
        assertEquals(false, line.contains("|机型|"))
        assertEquals(false, line.split("hiddenRows=[")[1].startsWith("机型"))
    }
}
