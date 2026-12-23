/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.data

import com.nasphoto.tv.data.model.MediaItem
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject

/**
 * 本轮诊断专用日志工具：只打印，不改业务分支或返回值。
 * 输出统一以 [NPT-DIAG] 开头，便于 logcat / 单测报告筛选。
 */
internal object NasDiag {
    private const val LOG_TAG = "NPT-DIAG"
    private const val PREFIX = "[NPT-DIAG]"
    private const val MAX_VALUE_CHARS = 320

    private val dumpedShapes = ConcurrentHashMap.newKeySet<String>()
    private val albumEntries = ConcurrentHashMap<String, AtomicInteger>()
    private val lastAlbumSnapshot = ConcurrentHashMap<String, List<DiagItem>>()

    private val sensitiveKey = Regex(
        "(?i)(token|secret|passw|cookie|authorization|auth|session|access[_-]?key|sign)",
    )
    private val sensitiveQuery = Regex(
        "(?i)([?&](?:token|access_token|accesstoken|password|secret|session|sign|authorization)=)([^&\"\\s]+)",
    )
    private val sensitiveInline = Regex(
        "(?i)((?:token|secret|password|session)\\s*[:=]\\s*)([^\\s,;\"'}&]+)",
    )

    /** 统一脱敏：URL 中 `token=` 等查询参数与 `accessToken=...` / `secret:...` 内联值全部替换为 `***`。 */
    internal fun redactSensitive(text: String): String =
        sensitiveQuery.replace(text) { match -> match.groupValues[1] + "***" }
            .let { masked -> sensitiveInline.replace(masked) { match -> match.groupValues[1] + "***" } }

    fun log(tag: String, message: String) {
        val text = "$PREFIX[$tag] ${redactSensitive(message)}"
        // Android 端走 logcat（tag=NPT-DIAG）；JVM 单测环境无 android.util.Log 实现时回退 stdout。
        val logged = runCatching { android.util.Log.i(LOG_TAG, text) }.isSuccess
        if (!logged) println(text)
    }

    fun nextAlbumEntry(albumId: String): Int =
        albumEntries.computeIfAbsent(albumId) { AtomicInteger(0) }.incrementAndGet()

    private data class DiagItem(val identity: String, val id: String, val title: String, val path: String)

    private fun identityOf(item: MediaItem): String = listOf(
        item.filePath,
        item.title,
        item.extension,
        item.sizeBytes.toString(),
        item.dateTaken.toString(),
    ).joinToString("|")

    /** 返回 true 表示这是首次见到该字段结构，已输出完整字段样例。 */
    fun dumpRawJsonOnce(json: JSONObject): Boolean {
        val shape = shapeOf(json)
        if (!dumpedShapes.add(shape)) {
            log("RAW_JSON", "same field structure already dumped earlier; skip duplicate full dump")
            return false
        }
        log("RAW_JSON", "BEGIN all fields (key = value sample; nested arrays show [0]; tokens/secrets redacted)")
        dumpObject(json, "", "RAW_JSON")
        log("RAW_JSON", "END all fields")
        return true
    }

    private fun shapeOf(value: Any?): String = when (value) {
        is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { key ->
            if (sensitiveKey.containsMatchIn(key)) "$key=***" else "$key=${shapeOf(value.opt(key))}"
        }
        is JSONArray -> {
            val first = if (value.length() > 0) value.opt(0) else null
            "[${if (first is JSONObject) shapeOf(first) else "primitive"}*${value.length()}]"
        }
        else -> "v"
    }

    private fun dumpObject(json: JSONObject, prefix: String, tag: String) {
        val keys = json.keys().asSequence().toList().sorted()
        for (key in keys) {
            val path = if (prefix.isEmpty()) key else "$prefix.$key"
            val value = json.opt(key)
            when (value) {
                null, JSONObject.NULL -> log(tag, "$path = null")
                is JSONObject -> {
                    val childKeys = value.keys().asSequence().toList().sorted()
                    log(tag, "$path = {object keys=${childKeys.joinToString(",", "[", "]")}}")
                    dumpObject(value, path, tag)
                }
                is JSONArray -> {
                    log(tag, "$path = [array size=${value.length()}]")
                    if (value.length() > 0) {
                        val first = value.opt(0)
                        if (first is JSONObject) dumpObject(first, "$path[0]", tag)
                        else log(tag, "$path[0] = ${format(key, first)}")
                    }
                }
                else -> log(tag, "$path = ${format(key, value)}")
            }
        }
    }

    private fun format(key: String, value: Any?): String {
        if (sensitiveKey.containsMatchIn(key)) return "***REDACTED***"
        val text = when (value) {
            null, JSONObject.NULL -> "null"
            is String -> value
            else -> value.toString()
        }
        val masked = redactSensitive(text)
        return if (masked.length > MAX_VALUE_CHARS) {
            masked.take(MAX_VALUE_CHARS) + "...(len=${masked.length})"
        } else {
            masked
        }
    }

    /** 同一相册连续加载时，按照片内容（路径/文件名/大小/日期）匹配并比较服务端 id。 */
    fun compareAlbumLoad(albumId: String, items: List<MediaItem>) {
        val current = items.map { DiagItem(identityOf(it), it.id, it.title, it.filePath) }
        val previous = lastAlbumSnapshot.put(albumId, current)
        val preview = "ids=${current.take(5).joinToString(",") { it.id }}${if (current.size > 5) ",..." else ""}"
        if (previous == null) {
            log("ID_STABILITY", "albumId=$albumId first observation: count=${current.size} $preview")
            return
        }
        val prevByIdentity = previous.groupBy({ it.identity }, { it })
        val curByIdentity = current.groupBy({ it.identity }, { it })
        val commonIdentities = prevByIdentity.keys intersect curByIdentity.keys
        var compared = 0
        var same = 0
        val mismatches = mutableListOf<String>()
        val samples = mutableListOf<String>()
        for (identity in commonIdentities) {
            val old = prevByIdentity.getValue(identity)
            val new = curByIdentity.getValue(identity)
            val pairs = minOf(old.size, new.size)
            for (i in 0 until pairs) {
                compared++
                if (old[i].id == new[i].id) same++ else {
                    mismatches += "item=${old[i].title} path=${old[i].path} oldId=${old[i].id} newId=${new[i].id}"
                }
                if (samples.size < 3) samples += "title=${new[i].title} id=${new[i].id}"
            }
        }
        val sequenceEqual = previous.map { it.id } == current.map { it.id }
        val conclusion = if (compared > 0 && mismatches.isEmpty()) "STABLE" else "UNSTABLE"
        log(
            "ID_STABILITY",
            "albumId=$albumId firstCount=${previous.size} secondCount=${current.size} " +
                "matchedPhotos=$compared sameId=$same differentId=${mismatches.size} " +
                "idSequenceEqual=$sequenceEqual sample=[${samples.joinToString("; ")}] " +
                "mismatchSample=[${mismatches.take(3).joinToString("; ")}]",
        )
        log("ID_STABILITY", "CONCLUSION: $conclusion (albumId=$albumId)")
    }
}
