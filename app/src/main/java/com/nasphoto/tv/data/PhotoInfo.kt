/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.data

import com.nasphoto.tv.data.model.MediaItem
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** 信息面板用的「日期 + 可选时间」值；日期显示统一走 [formatDisplayDate]。 */
data class PhotoResolvedTime(
    val date: LocalDate,
    val time: LocalTime? = null,
)

/**
 * 拍摄时间取值优先级（只负责「取哪个值」，格式化统一走 [formatDisplayDate]）：
 * 1. EXIF 拍摄时间（[MediaItem.shotAtRaw]）
 * 2. 文件名内日期（如 20261207 → 2026-12-07）
 * 3. 文件修改时间（[MediaItem.modifyTimeRaw]）
 * 都没有返回 null，由调用方整项隐藏，禁止显示 null / 1970。
 */
fun resolvePhotoShotTime(item: MediaItem): PhotoResolvedTime? {
    parsePhotoDateTime(item.shotAtRaw)?.let { return it }
    val names = listOf(
        item.filePath.substringAfterLast('/').substringAfterLast('\\'),
        item.title,
    ).filter(String::isNotBlank)
    for (name in names.distinct()) {
        parseDateFromFileName(name)?.let { return PhotoResolvedTime(it) }
    }
    parsePhotoDateTime(item.modifyTimeRaw)?.let { return it }
    return null
}

/** 文件修改时间；解析失败或为 0/1970 时返回 null。 */
fun resolvePhotoModifiedTime(item: MediaItem): PhotoResolvedTime? =
    parsePhotoDateTime(item.modifyTimeRaw)

/** 组合显示文本：日期用全项目统一的 [formatDisplayDate]，有时间才追加时分秒。 */
fun formatResolvedPhotoTime(value: PhotoResolvedTime): String {
    val date = formatDisplayDate(value.date)
    val time = value.time ?: return date
    val pattern = if (time.second == 0) "HH:mm" else "HH:mm:ss"
    return "$date ${time.format(DateTimeFormatter.ofPattern(pattern, Locale.US))}"
}

fun parsePhotoDateTime(raw: String): PhotoResolvedTime? {
    val text = raw.trim().trim('"')
    if (text.isEmpty() || text.equals("null", ignoreCase = true)) return null
    if (text.all(Char::isDigit)) {
        return when (text.length) {
            8 -> parseBasicDate(text)?.let { PhotoResolvedTime(it) }
            14 -> parseBasicDateTime(text)
            10 -> epochToResolvedTime(text.toLongOrNull() ?: return null, millis = false)
            13 -> epochToResolvedTime(text.toLongOrNull() ?: return null, millis = true)
            else -> null
        }
    }
    val normalized = text.replace('/', '-')
    val dateCandidate = normalized.take(10).replace(':', '-')
    val date = runCatching { LocalDate.parse(dateCandidate) }.getOrNull() ?: return null
    if (date == LocalDate.of(1970, 1, 1)) return null
    val separator = normalized.getOrNull(10)
    val time = if (separator == ' ' || separator == 'T') {
        parseClockTime(normalized.drop(11))
    } else {
        null
    }
    return PhotoResolvedTime(date, time)
}

/** 从文件名（含或不含扩展名）提取日期，支持 20261207 / 2026-12-07 / 2026_12_07 / 2026.12.07。 */
fun parseDateFromFileName(name: String): LocalDate? {
    if (name.isBlank()) return null
    val separated = SeparatedFileNameDate.find(name)
    if (separated != null) {
        val date = runCatching {
            LocalDate.of(
                separated.groupValues[1].toInt(),
                separated.groupValues[2].toInt(),
                separated.groupValues[3].toInt(),
            )
        }.getOrNull()
        if (date != null && date != LocalDate.of(1970, 1, 1)) return date
    }
    val compact = CompactFileNameDate.find(name) ?: return null
    val date = runCatching {
        LocalDate.of(
            compact.groupValues[1].toInt(),
            compact.groupValues[2].toInt(),
            compact.groupValues[3].toInt(),
        )
    }.getOrNull() ?: return null
    return date.takeUnless { it == LocalDate.of(1970, 1, 1) }
}

/** 焦距：纯数字补 "mm"，已带单位原样返回。 */
fun formatExifFocal(raw: String): String? {
    val value = cleanExifToken(raw) ?: return null
    val withUnit = FocalWithUnit.matchEntire(value)
    if (withUnit != null) {
        val number = withUnit.groupValues[1].toDoubleOrNull() ?: return null
        return if (number > 0.0) value else null
    }
    val number = value.toDoubleOrNull() ?: return null
    if (number <= 0.0) return null
    return "$value mm"
}

/** 光圈：纯数字补 "f/"，已带 f/ 原样返回。 */
fun formatExifAperture(raw: String): String? {
    val value = cleanExifToken(raw) ?: return null
    val lower = value.lowercase(Locale.ROOT)
    val normalized = when {
        lower.startsWith("f/") -> value.drop(2)
        lower.startsWith("f") && lower.drop(1).toDoubleOrNull() != null -> value.drop(1)
        else -> value
    }.trim()
    val number = normalized.toDoubleOrNull() ?: return null
    if (number <= 0.0) return null
    return "f/$normalized"
}

/** 快门：秒数转 1/xxx 秒，字符串 "1/125" 原样补单位。 */
fun formatExifShutter(raw: String): String? {
    val value = cleanExifToken(raw) ?: return null
    if (value.contains('/')) {
        val parts = value.split('/')
        if (parts.size != 2) return null
        val numerator = parts[0].trim().toDoubleOrNull() ?: return null
        val denominatorText = parts[1].trim().trimEnd('s', 'S').removeSuffix("秒").trim()
        val denominator = denominatorText.toDoubleOrNull() ?: return null
        if (numerator <= 0.0 || denominator <= 0.0) return null
        return if (value.endsWith("s", ignoreCase = true) || value.endsWith("秒")) value else "$value 秒"
    }
    val seconds = value.toDoubleOrNull() ?: return null
    if (seconds <= 0.0) return null
    return if (seconds < 1.0) {
        val denominator = (1.0 / seconds).roundToInt().coerceAtLeast(1)
        "1/$denominator 秒"
    } else {
        String.format(Locale.US, "%.1f 秒", seconds)
    }
}

/** ISO：纯数字补 "ISO "。 */
fun formatExifIso(raw: String): String? {
    val value = cleanExifToken(raw) ?: return null
    val numberText = value.takeIf { !it.startsWith("ISO", ignoreCase = true) }
        ?: value.drop(3).trim()
    val number = numberText.toDoubleOrNull() ?: return null
    if (number <= 0.0) return null
    return "ISO $numberText"
}

/**
 * 机型显示去重（B1）：
 * - 只有 model 或只有 make 时显示存在的那个；
 * - model 已包含 make（忽略大小写/首尾空格；如 "Canon Canon EOS 5D Mark III" 的 model 本身是
 *   "Canon EOS 5D Mark III"）时只显示 model，避免重复品牌；
 * - 都不包含时显示 "make model"。
 */
fun formatCameraModel(make: String, model: String): String {
    val cleanMake = cleanExifToken(make).orEmpty()
    val cleanModel = cleanExifToken(model).orEmpty()
    return when {
        cleanModel.isBlank() -> cleanMake
        cleanMake.isBlank() -> cleanModel
        cleanModel.contains(cleanMake, ignoreCase = true) -> cleanModel
        else -> "$cleanMake $cleanModel"
    }
}

private val InfoDiagnosticCandidates = listOf(
    "拍摄时间", "机型", "镜头", "焦距", "光圈", "快门", "ISO", "分辨率", "像素", "文件大小",
    "完整路径", "所在 NAS", "文件夹", "文件类型", "修改时间", "位置", "地图入口",
)

/**
 * 信息页结构化诊断行（不含 `[NPT-DIAG][INFO]` 前缀，由 [NasDiag.log] 统一加并脱敏）：
 * 验收时读这一行即可判定「机型已去重 / 缺项整行隐藏 / 无坐标不显示地图入口」。
 */
internal fun buildInfoDiagnosticMessage(
    item: MediaItem,
    geo: String?,
    hasCoord: Boolean,
    visibleRows: Set<String>,
): String {
    fun value(raw: String, transform: (String) -> String? = { it }): String =
        transform(raw.trim()).orEmpty().ifBlank { "<none>" }
    val hiddenRows = InfoDiagnosticCandidates.filter { it !in visibleRows }
    return "make=${value(item.cameraMake)} model=${value(item.cameraModel)} " +
        "displayModel=${formatCameraModel(item.cameraMake, item.cameraModel).ifBlank { "<none>" }} " +
        "aperture=${value(item.aperture, ::formatExifAperture)} iso=${value(item.iso, ::formatExifIso)} " +
        "geo=${(geo ?: "").trim().ifBlank { "<none>" }} hasCoord=$hasCoord " +
        "hiddenRows=[${hiddenRows.joinToString(",")}]"
}

private val InvalidExifTokens = setOf(
    "", "null", "0", "0.0", "0.00", "-", "n/a", "na", "none", "undefined", "nan", "infinity",
)

private fun cleanExifToken(raw: String): String? {
    val value = raw.trim().trim('"')
    if (value.isEmpty() || value.lowercase(Locale.ROOT) in InvalidExifTokens) return null
    val numeric = value.toDoubleOrNull()
    if (numeric != null && numeric <= 0.0) return null
    return value
}

private val FocalWithUnit = Regex("""^([0-9]+(?:\.[0-9]+)?)\s*mm$""", RegexOption.IGNORE_CASE)

private val SeparatedFileNameDate = Regex("""(?<!\d)((?:19|20)\d{2})[-_.](\d{1,2})[-_.](\d{1,2})(?!\d)""")
private val CompactFileNameDate = Regex("""(?<!\d)((?:19|20)\d{2})(0[1-9]|1[0-2])(0[1-9]|[12]\d|3[01])(?!\d)""")

private fun parseBasicDate(text: String): LocalDate? {
    if (text.length != 8) return null
    val date = runCatching {
        LocalDate.of(text.substring(0, 4).toInt(), text.substring(4, 6).toInt(), text.substring(6, 8).toInt())
    }.getOrNull() ?: return null
    return date.takeUnless { it == LocalDate.of(1970, 1, 1) }
}

private fun parseBasicDateTime(text: String): PhotoResolvedTime? {
    val date = parseBasicDate(text.take(8)) ?: return null
    val time = runCatching {
        LocalTime.of(
            text.substring(8, 10).toInt(),
            text.substring(10, 12).toInt(),
            text.substring(12, 14).toInt(),
        )
    }.getOrNull()
    return PhotoResolvedTime(date, time)
}

private fun parseClockTime(text: String): LocalTime? {
    val timePart = text.trim().takeWhile { it.isDigit() || it == ':' || it == '.' }
    if (timePart.isBlank()) return null
    return runCatching { LocalTime.parse(timePart) }.getOrNull()
        ?: runCatching { LocalTime.parse(timePart.take(8)) }.getOrNull()
}

private fun epochToResolvedTime(epoch: Long, millis: Boolean): PhotoResolvedTime? {
    if (epoch <= 0L) return null
    val instant = if (millis) Instant.ofEpochMilli(epoch) else Instant.ofEpochSecond(epoch)
    val zoned = instant.atZone(ZoneId.systemDefault())
    val date = zoned.toLocalDate()
    if (date == LocalDate.of(1970, 1, 1)) return null
    return PhotoResolvedTime(date, zoned.toLocalTime().withNano(0))
}
