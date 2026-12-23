/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.ui.viewer

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.nasphoto.tv.data.FavoritesStore
import com.nasphoto.tv.data.model.MediaItem
import com.nasphoto.tv.data.model.MediaType

/**
 * 放映计时唯一数据源：单张进度、自动换张（以及后续总进度）共用这一份状态。
 *
 * - 进度 = [elapsedMs] / [durationMs]，[fraction] 供进度条直接读取（lambda 形式延迟到绘制阶段）。
 * - 暂停：驱动循环停止推进，[elapsedMs] 保留；恢复：从保留值继续。
 * - 换张：[reset] 归零。
 */
@Stable
class SlideshowClock {
    var elapsedMs by mutableLongStateOf(0L)
        private set

    var durationMs by mutableLongStateOf(1L)
        private set

    val fraction: Float
        get() = if (durationMs <= 0L) 0f else (elapsedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    fun configure(durationMs: Long) {
        this.durationMs = durationMs.coerceAtLeast(1L)
        if (elapsedMs > this.durationMs) elapsedMs = this.durationMs
    }

    fun reset() {
        elapsedMs = 0L
    }

    /** 推进计时，返回是否已走满本张停留时长。 */
    fun advance(deltaMs: Long): Boolean {
        if (deltaMs > 0L) elapsedMs = (elapsedMs + deltaMs).coerceAtMost(durationMs)
        return elapsedMs >= durationMs
    }
}

/**
 * ================= 全屏图片浏览器的 UI 状态（viewer-dev 维护） =================
 *
 * 所有遥控器动作都收敛到这里，保证「KEY 事件」与「按钮点击」走同一条路径。
 * 焦点本身不放在这里：焦点交给 Compose 的焦点系统（DPAD 在按钮之间自由移动）。
 */
@Stable
class PhotoViewerState(
    items: List<MediaItem>,
    initialIndex: Int,
    /** 最近一次切换的方向：1=下一张，-1=上一张，0=直接跳转。用于决定滑动动画方向。 */
    initialDirection: Int = 0,
    startSlideshow: Boolean = false,
) {
    var items: List<MediaItem> by mutableStateOf(items)
        private set

    /** 当前索引（已 clamp 在 0..size-1） */
    var index by mutableStateOf(initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
        private set

    var direction by mutableStateOf(initialDirection)
        private set

    /** 控制栏（底部信息条 + 按钮行）是否显示 */
    var chromeVisible by mutableStateOf(false)

    /** 信息面板展开（标题/日期/分辨率/大小/扩展名） */
    var infoExpanded by mutableStateOf(false)

    /** 幻灯片自动播放 */
    var slideshowPlaying by mutableStateOf(startSlideshow && items.any { it.type == MediaType.PHOTO })
        private set

    /** 单张进度条是否显示（不随控制层显隐；暂停时保留进度）。 */
    var slideshowProgressVisible by mutableStateOf(slideshowPlaying)
        private set

    /** 放映计时唯一数据源（单张进度 / 自动换张 / 后续总进度共用）。 */
    val slideshowClock = SlideshowClock()

    /** 放大查看：全屏适应 <-> 2× 放大 */
    var zoomed by mutableStateOf(false)

    /** 放大后的平移偏移，单位为「相对一屏的比例」，范围 [-0.5, 0.5] */
    var panX by mutableStateOf(0f)
        private set
    var panY by mutableStateOf(0f)
        private set

    /** 全景横向偏移：0 = 最左，1 = 最右；非全景照片恒为 0 */
    var panoramaOffset by mutableStateOf(0f)
        private set

    /**
     * 实况照片「请求播放一次」的信号（递增计数）。
     * 点开照片默认是静态的；确认键触发一次播放，播完自动回静态，再按再播。
     */
    var livePlaybackRequest by mutableIntStateOf(0)
        private set

    /** 当前实况片段是否正在播放（由舞台回写，用于提示文案） */
    var livePlaying by mutableStateOf(false)

    /** 实况照片：请求播放一次动态片段 */
    fun playLiveOnce() {
        livePlaybackRequest++
    }

    val current: MediaItem? get() = items.getOrNull(index)
    val hasPrev: Boolean get() = index > 0
    val hasNext: Boolean get() = index < items.lastIndex
    val counterText: String get() = "${index + 1} / ${items.size}"

    /** 当前张/总张数（补零对齐，如 0007/0234），计数与拖动预览共用这一份。 */
    fun paddedCounter(targetIndex: Int = index): String = formatPaddedCounter(targetIndex, items.size)

    /** 刷新与恢复时重新绑定媒体；按 ID 保留当前照片，删除后安全退回相邻位置。 */
    fun updateItems(updated: List<MediaItem>) {
        if (items == updated) return
        val selectedId = current?.id
        items = updated
        index = updated.indexOfFirst { it.id == selectedId }.takeIf { it >= 0 }
            ?: index.coerceIn(0, updated.lastIndex.coerceAtLeast(0))
        if (updated.none { it.type == MediaType.PHOTO }) {
            slideshowPlaying = false
            slideshowProgressVisible = false
        }
    }

    /**
     * 收藏 = NAS 的 isCollect ∪ 本机星标。
     * fnOS 没有收藏写接口，本地部分由 [FavoritesStore] 持久化，退出/重启都不丢。
     */
    fun isStarred(item: MediaItem?): Boolean =
        item != null && (item.starred || FavoritesStore.isFavorite(item.id))

    /** 收藏总数（浮层展示），随本地切换实时变化 */
    val starredCount: Int
        get() = items.count { isStarred(it) }

    // ---------------- 切换 ----------------

    fun go(delta: Int) {
        val n = items.size
        if (n <= 0) return
        val next = index + delta
        // 到边界时循环（幻灯片无缝滚动、手动切换也不「卡住」）
        index = ((next % n) + n) % n
        direction = if (delta >= 0) 1 else -1
        slideshowClock.reset()
        resetPan()
    }

    fun goTo(target: Int, animateDirectional: Boolean = true) {
        val n = items.size
        if (n <= 0) return
        val clamped = target.coerceIn(0, n - 1)
        showPage(clamped, if (animateDirectional) (if (clamped > index) 1 else -1) else 0)
    }

    internal fun showPage(target: Int, direction: Int) {
        if (target !in items.indices || target == index) return
        this.direction = direction
        index = target
        slideshowClock.reset()
        resetPan()
    }

    /**
     * 总进度拖动/跳转：跳到目标张，把单张计时归零并从新位置继续放映。
     * 只复用既有 [index] 与 [slideshowClock]，不另存"当前第几张"。
     */
    fun jumpToPhoto(target: Int) {
        val n = items.size
        if (n <= 0) return
        val clamped = target.coerceIn(0, n - 1)
        if (clamped != index) {
            direction = if (clamped > index) 1 else -1
            index = clamped
            resetPan()
        }
        slideshowClock.reset()
        if (items.any { it.type == MediaType.PHOTO }) {
            slideshowPlaying = true
            slideshowProgressVisible = true
        }
    }

    // ---------------- 控制栏 ----------------

    fun showChrome() {
        chromeVisible = true
    }

    fun toggleChrome() {
        chromeVisible = !chromeVisible
    }

    /** 3 秒无操作后隐藏控制栏 */
    fun hideChromeIfIdle() {
        chromeVisible = false
    }

    /** 立刻收起全部浮层（确认选中某张图后回到纯全屏看图）。 */
    fun hideAllChrome() {
        chromeVisible = false
        infoExpanded = false
    }

    fun toggleInfo() {
        infoExpanded = !infoExpanded
        chromeVisible = true
    }

    fun toggleStar() {
        current?.let { FavoritesStore.toggle(it.id) }
    }

    fun toggleZoom() {
        zoomed = !zoomed
        if (!zoomed) resetPan()
    }

    // ---------------- 幻灯片 ----------------

    fun toggleSlideshow() {
        val next = !slideshowPlaying && items.any { it.type == MediaType.PHOTO }
        slideshowPlaying = next
        slideshowProgressVisible = next
        chromeVisible = true
    }

    fun pauseSlideshow(): Boolean {
        if (!slideshowPlaying) return false
        slideshowPlaying = false
        return true
    }

    /** 从指定位置向前找下一张照片，跳过视频并在末尾回到开头。 */
    internal fun nextPhotoIndex(after: Int = index): Int? {
        val count = items.size
        if (count == 0) return null
        return (1..count).firstNotNullOfOrNull { step ->
            ((after + step) % count).takeIf { items[it].type == MediaType.PHOTO }
        }
    }

    /** 查看下一张照片，保留当前索引。 */
    fun peekNextPhoto(): MediaItem? {
        return nextPhotoIndex()?.let(items::get)
    }

    /** 幻灯片 tick：自动下一张 */
    fun advanceSlideshow() {
        nextPhotoIndex()?.let { showPage(it, direction = 1) }
    }

    // ---------------- 放大平移 ----------------

    /** 方向键在放大模式下平移，步进 0.5 倍（0.5 表示半屏），返回是否消费 */
    fun panBy(dx: Float, dy: Float): Boolean {
        if (!zoomed) return false
        panX = (panX + dx).coerceIn(-0.5f, 0.5f)
        panY = (panY + dy).coerceIn(-0.5f, 0.5f)
        return true
    }

    fun resetPan() {
        panX = 0f
        panY = 0f
        panoramaOffset = 0f
    }

    /**
     * 全景平移：dx 是一屏的比例（0.33 = 一次一格）。
     * 返回 false 表示已经贴边，调用方可以顺势切到上一张/下一张，不把用户卡住。
     */
    fun panPanorama(dx: Float): Boolean {
        val next = (panoramaOffset + dx).coerceIn(0f, 1f)
        if (next == panoramaOffset) return false
        panoramaOffset = next
        return true
    }

    companion object {
        fun saver(items: List<MediaItem>): Saver<PhotoViewerState, Any> = Saver(
            save = { listOf(it.index, it.zoomed, it.infoExpanded, it.slideshowPlaying, it.chromeVisible) },
            restore = { saved ->
                @Suppress("UNCHECKED_CAST")
                val v = saved as List<Any>
                PhotoViewerState(items, (v[0] as? Int) ?: 0).apply {
                    zoomed = (v[1] as? Boolean) ?: false
                    infoExpanded = (v[2] as? Boolean) ?: false
                    slideshowPlaying = (v[3] as? Boolean) ?: false
                    slideshowProgressVisible = slideshowPlaying
                    chromeVisible = (v.getOrNull(4) as? Boolean) ?: false
                }
            },
        )
    }
}

/**
 * remember 一个 PhotoViewerState。
 * 注意：配置变更/进程恢复时 items 由外部重新传入，这里用 saver 只恢复轻量 UI 状态。
 */
@Composable
fun rememberPhotoViewerState(
    items: List<MediaItem>,
    initialIndex: Int,
    startSlideshow: Boolean = false,
): PhotoViewerState = rememberSaveable(
    saver = PhotoViewerState.saver(items),
    key = "viewerState",
) {
    PhotoViewerState(items = items, initialIndex = initialIndex, startSlideshow = startSlideshow)
}.also { state ->
    state.updateItems(items)
}

/** 文件大小格式化：1.2 MB / 856 KB ... */
@Composable
fun rememberFileSizeText(bytes: Long): String {
    val context = LocalContext.current
    return if (bytes <= 0L) "—" else Formatter.formatShortFileSize(context, bytes)
}

/** 视频时长 mm:ss */
fun formatDuration(ms: Long): String {
    if (ms <= 0L) return ""
    val totalSec = ms / 1000
    val m = totalSec / 60
    val s = totalSec % 60
    return "%d:%02d".format(m, s)
}

/** 图片是否为视频 */
fun MediaItem.isVideo(): Boolean = type == MediaType.VIDEO

/**
 * 放映张数文本：当前张（0-based 索引 + 1）/ 总张数。
 * 补零位数随总张数自适应（至少 4 位），例如 0007/0234；空列表返回 0000/0000。
 */
fun formatPaddedCounter(zeroBasedIndex: Int, total: Int): String {
    if (total <= 0) return "0000/0000"
    val width = total.toString().length.coerceAtLeast(4)
    val current = (zeroBasedIndex + 1).coerceIn(1, total)
    return current.toString().padStart(width, '0') + "/" + total.toString().padStart(width, '0')
}
