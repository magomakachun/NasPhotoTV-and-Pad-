# NasPhotoTV 现状分析（只读核查结论）

> 核查范围：`app/src/main/java/com/nasphoto/tv/` 的 Android 主模块代码。
> 说明：未核查 `legacy/`、`apple/` 目录；涉及它们的结论一律不写或标「未确认」。
> 本轮只读，未修改任何源码文件。

---

## 1. 照片数据模型（MediaItem）

**已确认**：主模块的媒体数据模型定义在 `app/src/main/java/com/nasphoto/tv/data/model/Models.kt:21-51`，完整定义如下：

```kotlin
data class MediaItem(
    val id: String,
    val title: String,
    val type: MediaType,
    val url: String,
    /** 视频封面 / 图片缩略图 */
    val thumbnailUrl: String = url,
    /** 实况照片（Live Photo / Motion Photo）：静态图之外还有一段动态片段 */
    val isLive: Boolean = false,
    /** 实况照片的动态片段地址（fnOS：isLive=1 时取 additional.thumbnail.videoUrl） */
    val liveUrl: String = "",
    /** 拍摄/创建时间 */
    val dateTaken: LocalDate = LocalDate.now(),
    /** 视频时长（毫秒），图片为 0 */
    val durationMs: Long = 0L,
    /** 文件大小（字节），用于信息面板 */
    val sizeBytes: Long = 0L,
    /** 像素尺寸，例如 1920x1080 */
    val resolution: String = "",
    /** 所属相册/文件夹 id */
    val albumId: String = "",
    /** 星标收藏（用于屏保优先展示 / 收藏页） */
    val starred: Boolean = false,
    /** 扩展名，如 JPG / MP4 / HEIC */
    val extension: String = "",
    /** NAS 上的完整文件路径；文件夹卡片的封面可按目录前缀从这里兜底 */
    val filePath: String = "",
    val location: PhotoLocation? = null,
    /** NAS 未提供可靠的时分秒时保留空值。 */
    val captureTime: LocalTime? = null,
)
```

### 1.1 时间相关字段

**已确认**：
- `dateTaken: LocalDate`（默认 `LocalDate.now()`）：日期（拍摄/创建时间，见解析逻辑）。
- `captureTime: LocalTime?`（可为空）：时分秒，NAS 未提供可靠时分秒时为空。
- `durationMs: Long`：视频时长（毫秒），不是时间点。
- 其他非时间字段：`id / title / type / url / thumbnailUrl / isLive / liveUrl / sizeBytes / resolution / albumId / starred / extension / filePath / location`。
- 关联数据类 `PhotoLocation(countryCode, locality, region, latitude, longitude)`（`Models.kt:53-59`）无时间字段。

### 1.2 是否同时存在「拍摄时间」和「添加/入库时间」

**已确认（仅限主模块 `MediaItem` 与解析逻辑）**：
- **没有独立的「添加/入库时间」字段**。`MediaItem` 只有一个日期字段 `dateTaken` 和可选时间字段 `captureTime`，不存在 `addedAt` / `createTime` / `importTime` 之类的独立字段。
- 解析时（`app/src/main/java/com/nasphoto/tv/data/FnOsMediaRepository.kt:349-370`）把多个来源合并成一个字符串后再拆分：

```kotlin
val captured = firstNonBlank(json, "dateTime", "photoDateTime", "createTime", "mtime").trim()
...
dateTaken = parseDate(captured),
...
captureTime = parseCaptureTime(captured),
```

  也就是说 `dateTime > photoDateTime > createTime > mtime` 依次回退，最终都写入同一个 `dateTaken` / `captureTime`，并未把「拍摄时间」和「入库/修改时间」分开存储。

**未确认**：
- NAS 接口返回 JSON 中 `createTime` / `mtime` / `dateTime` 的语义差异与单位（秒/毫秒/字符串格式）未逐一核实；当前代码只把它们当同一回退链读取。
- `legacy/` 与 `apple/` 是否已有独立「添加时间」字段未核查。
- 其他解析入口（如 `FnOsPhotoLocation`、上传/导入路径）是否生成额外时间字段未逐一核实；已看到的主列表解析仅 `FnOsMediaRepository.parseMedia`。

---

## 2. 图库 / 文件夹 / 自建相册 三个列表

**已确认**：三个列表的照片/视频条目**共用 `MediaItem` 数据模型**，均由 `FnOsMediaRepository.parseMedia` 解析。集合卡片层另用 `Album`（文件夹条目由 `NasFolder` 经 `folderAlbum()` 投影成 `Album`）。

### 2.1 图库（全部 / 时间线）
- 请求文件/函数：
  - `app/src/main/java/com/nasphoto/tv/data/FnOsMediaRepository.kt`: `loadTimeline(...)`、`getRecent(limit)`、`getRecentPreview(limit)`
  - `app/src/main/java/com/nasphoto/tv/data/FnOsGallery.kt`: `loadTimeline(...)`、`loadLibrary()`、`loadYear(...)`、`loadRange(...)`
  - 接口：`/p/api/v1/gallery/timeline`、`/p/api/v1/gallery/getList`（`FnOsGallery.kt:295-296`）
- 外壳调用与状态写入：`app/src/main/java/com/nasphoto/tv/ui/NasPhotoTvApp.kt:287-312`
- 组装：
  - `app/src/main/java/com/nasphoto/tv/ui/LibraryLoading.kt`: `LibraryState.withTimeline(...)`（合并进度/预览/已读年份）
  - `app/src/main/java/com/nasphoto/tv/ui/library/LibraryScreen.kt:175-181`: `allItems`（`allPhotos(state)` 或 `state.recent`）
  - `app/src/main/java/com/nasphoto/tv/ui/library/GalleryTimelineTab.kt`: `GalleryTimeline`（过滤音频、`distinctBy id`、排序、按日分组 `TimelineEntry`）与 `GalleryTimelineTab`

### 2.2 文件夹（含子文件夹层级）
- 请求文件/函数：
  - `app/src/main/java/com/nasphoto/tv/data/FnOsFolders.kt`: `getFolders()`（根 `/p/api/v1/photo/folder/list`、递归子目录 `/p/api/v1/folder_view/getFolderList`、批量封面 `/p/api/v1/folder_view/cover`）
  - 同文件 `getMedia(folderId, limit)`：当前目录媒体，接口 `/p/api/v1/folder_view/getFileList`
  - `app/src/main/java/com/nasphoto/tv/data/FnOsMediaRepository.kt`: `getFolders()`、`getFolderMedia(folderId, limit)`
- 外壳调用与状态：
  - 目录树：`NasPhotoTvApp.kt:336-344`（`repository.getFolders().map(::folderAlbum)` → `LibraryState.folders`）
  - 文件夹媒体：`NasPhotoTvApp.kt:677-683`（`albumId.startsWith("folder:")` 时调 `repository.getFolderMedia(albumId.removePrefix("folder:"))`）
- 组装/层级：
  - `app/src/main/java/com/nasphoto/tv/ui/library/LibraryData.kt`: `folderAlbum(...)`、`FolderHierarchy`（`childrenOf / breadcrumb / parentOf`）
  - `app/src/main/java/com/nasphoto/tv/ui/library/LibraryScreen.kt`: `FoldersTab(...)`（逐层渲染目录）与 `RemoteMediaDetailPane(...)`（当前目录媒体列表加载/展示）

### 2.3 用户自建相册
- 请求文件/函数：
  - `app/src/main/java/com/nasphoto/tv/data/FnOsAlbums.kt`: `loadAlbums(source, resume, onProgress)`（个人 `/p/api/v1/album/list`、共享 `/p/api/v1/album_grant/list_to_me`）；`loadMedia(albumId, fresh, resume, onProgress)`（`/p/api/v1/album/photos`）
  - `app/src/main/java/com/nasphoto/tv/data/FnOsMediaRepository.kt`: `getAlbums()`、`loadAlbums(...)`、`getMedia(albumId)`、`refreshAlbumMedia(albumId, ...)`
  - `app/src/main/java/com/nasphoto/tv/ui/LibraryLoading.kt`: `loadAlbumLists(...)`（并行加载个人 + 共享相册目录）
- 外壳调用：
  - 相册目录：`NasPhotoTvApp.kt:319-326`
  - 相册详情媒体：`NasPhotoTvApp.kt:639`（`onLoadAlbumPages` → `loadReadableAlbum` → `refreshAlbumMedia`）、`NasPhotoTvApp.kt:677-683`（`onLoadAlbumMedia` → `repository.getMedia(albumId)`）
- UI 组装：
  - `LibraryScreen.kt:716-740`（`AlbumGrid`，`orderedAlbums` 置顶重排）
  - `LibraryScreen.kt:1360-1624`（`AlbumDetailPane` → `RemoteMediaDetailPane`，`MediaGrid` 展示）
  - `LibraryData.kt`: `orderedAlbums(...)`、`albumItems(...)`、`albumCoverUrl(...)` 等辅助

### 2.4 数据模型是否共用
**已确认**：三个列表的照片/视频条目都是 `MediaItem`；目录/相册集合卡片用 `Album`（`Models.kt:112-130`），文件夹节点原始模型为 `NasFolder`（`Models.kt:135-147`）。

---

## 3. 现有「默认按时间排序」

**已确认**：默认按 `dateTaken` 倒序；部分位置以 `captureTime` 倒序作为同日次级排序。**没有按添加/入库时间的排序**。关键位置：

| 位置 | 字段/内容 |
|---|---|
| `app/src/main/java/com/nasphoto/tv/data/FnOsGallery.kt:294` | `NEWEST_FIRST = compareByDescending<MediaItem> { it.dateTaken }.thenByDescending { it.captureTime }`；用于 `FnOsGallery.kt:96,193` |
| `app/src/main/java/com/nasphoto/tv/ui/LibraryLoading.kt:85-87` | `compareByDescending<MediaItem> { it.dateTaken }.thenByDescending { it.captureTime }` |
| `app/src/main/java/com/nasphoto/tv/ui/library/GalleryTimelineTab.kt:266-268` | `sortedWith(compareByDescending<MediaItem> { it.dateTaken }.thenByDescending { it.captureTime })` |
| `app/src/main/java/com/nasphoto/tv/ui/library/LibraryData.kt:120` | `allPhotos`：`merged.values.sortedByDescending { it.dateTaken }`（无 `captureTime` 次级排序） |
| `app/src/main/java/com/nasphoto/tv/ui/library/LibraryData.kt:200-201` | `buildMemories`：`dateTaken` 倒序 + `captureTime` 倒序 |
| `app/src/main/java/com/nasphoto/tv/ui/library/LibraryScreen.kt:1220-1223` | `RecentTab`：`dateTaken` 倒序 + `captureTime` 倒序，取前 120 |
| `app/src/main/java/com/nasphoto/tv/data/FnOsFolders.kt:169` | 文件夹媒体：`collected.values.sortedByDescending { it.dateTaken }.take(limit)`；请求参数 `desc=true, orderBy=0`（`:139-147`） |
| `app/src/main/java/com/nasphoto/tv/data/FnOsAlbums.kt:56-62, 89-96` | 自建相册目录与媒体：依赖服务端 `sort_by=date_time`（共享相册目录为 `share_mod_time`）、`sort_direction=desc`，本地不重排 |
| `app/src/main/java/com/nasphoto/tv/data/DisplayScope.kt:22` | `displayPhotos`：`sortedByDescending { it.dateTaken }` |
| `app/src/main/java/com/nasphoto/tv/data/FnOsMediaRepository.kt:209, 307` | 人物/屏保照片池：`sortedByDescending { it.dateTaken }` |
| `app/src/main/java/com/nasphoto/tv/data/FnOsMapPlaces.kt:71` | 地点媒体：`sortedByDescending { it.dateTaken }` |
| `app/src/main/java/com/nasphoto/tv/data/FnOsFolders.kt:208` | 目录树请求参数：`desc=false, orderBy=2` |

---

## 4. 幻灯片 / 屏保：列表构造、计时、控制层显隐变量

### 4.1 看图页幻灯片（PhotoViewerScreen）
**已确认**：
- 播放列表就是 `PhotoViewerState.items`（`app/src/main/java/com/nasphoto/tv/ui/viewer/ViewerState.kt:36-37`），由 `PhotoViewerScreen(items=..., initialIndex=...)` 传入（`NasPhotoTvApp.kt:553-570`）。
- 调用入口 `ViewerRequest.items` 在列表页构造：如 `LibraryScreen.kt:1599-1606`（`readyItems`）、`LibraryData.kt:340-351`（`openMedia`）、`LibraryScreen.kt:175-181`（`allItems`）/ `GalleryTimelineTab.kt:194` / `RecentTab` / `FavoritesTab` 等。
- 播放计时与推进：`app/src/main/java/com/nasphoto/tv/ui/viewer/PhotoViewerScreen.kt:349-363`（`LaunchedEffect(state.slideshowPlaying, slideshowIntervalMs)` 中 `delay(slideshowIntervalMs)` → `state.nextPhotoIndex(after = cursor)` → 预解码 → `showPage`）。
- 停留时长：`PhotoViewerScreen.kt:211-212`，优先 `slideshowProfile`（按相册保存的 `SlideshowProfile`），否则 `SlideshowProfile.from(SettingsStore.screensaver)`；字段 `slideshowIntervalSec`（默认 5，解码限制 3..30）。
- 下一张寻址：`ViewerState.kt:184-201`（`nextPhotoIndex`、`advanceSlideshow`，跳过视频并回绕）。
- 单张进度动画：`PhotoViewerScreen.kt:937-986`（`SlideshowIndicator` / `SlideshowProgressBar`），`SlideshowVisuals.kt:65-84`（`ShowcaseZoom` 按 `intervalMs` 动画）；当前与真实计时未状态同步（独立 Animatable）。

### 4.2 屏保（ScreensaverScreen）
**已确认**：
- 照片池构造：`app/src/main/java/com/nasphoto/tv/ui/NasPhotoTvApp.kt:413-445`（`scopedSaverPhotos`、`photoPool`、`saverPhotos`，来源 `displayPhotos(...)`，而 `displayPhotos` 在 `DisplayScope.kt:13-23`）；传给 `ScreensaverScreen`（`NasPhotoTvApp.kt:788-799`）。
- 轮播列表：`app/src/main/java/com/nasphoto/tv/ui/screensaver/ScreensaverScreen.kt:88-90`：
  ```kotlin
  val pool = remember(photos, settings.photoSource) {
      if (settings.photoSource == ScreensaverSettings.PhotoSource.RANDOM) photos.shuffled() else photos
  }
  ```
- 推进与计时：`ScreensaverScreen.kt:96-104`（`photoIndex` 每 `settings.photoIntervalSec.coerceIn(3, 600) * 1000L` 毫秒递增并取模）。
- 交叉淡入/停留时长常量：`app/src/main/java/com/nasphoto/tv/ui/screensaver/ScreensaverBackground.kt:56-61`（`intervalMs`、`crossfadeMs`）。
- 照片墙仅按 `photoIndex` 渲染：`app/src/main/java/com/nasphoto/tv/ui/screensaver/ScreensaverPhotoWall.kt:35-92`。

### 4.3 放映界面控制层显示/隐藏状态变量
**已确认**：
- 底部控制栏（工具行 + 胶片条）+ 幻灯片指示：`PhotoViewerState.chromeVisible`（`app/src/main/java/com/nasphoto/tv/ui/viewer/ViewerState.kt:46-47`）；状态操作 `showChrome/toggleChrome/hideChromeIfIdle/hideAllChrome`（`ViewerState.kt:138-155`）。
  - 使用处：`PhotoViewerScreen.kt:491`（`if (state.chromeVisible) SlideshowIndicator(...)`）；`PhotoViewerScreen.kt:526-529`（`AnimatedVisibilityCompat(visible = state.chromeVisible, ...)`）。
- 左上角 HUD：页面局部状态 `hudVisible`（`PhotoViewerScreen.kt:332-346`），并受 `state.infoExpanded`（`ViewerState.kt:50`）影响；自动隐藏计时见 `ChromeAutoHideMs` / `HudAutoHideMs` 及 `controlsInteraction`（`PhotoViewerScreen.kt:252,372`）。
- 屏保页没有控制层。

---

## 5. 设置页位置与持久化

**已确认**：
- 设置页入口：`app/src/main/java/com/nasphoto/tv/ui/settings/SettingsScreen.kt`。
- 分组/行枚举：`app/src/main/java/com/nasphoto/tv/ui/settings/SettingsModel.kt:32-100`（`SettingsGroup`: APPEARANCE / SCREENSAVER / SLIDESHOW / PLAYBACK / NAS / ACCOUNTS / ABOUT；`SettingsKey` 全量枚举）。
- 写操作集中：`SettingsActions`（`SettingsModel.kt:125-356`），只走 `SettingsStore.updateXxx { it.copy(...) }`。
- 右栏面板分发：`SettingsScreen.kt:322-342` → `SettingsAppearancePanel`、`SettingsScreensaverPanel`、`SettingsSlideshowPanel`（定义在 `app/src/main/java/com/nasphoto/tv/ui/settings/SettingsMotionPreview.kt:48`）、`SettingsPlaybackPanel`（`SettingsPlaybackPanel.kt`）、`SettingsNasPanel`、`SettingsAccountPanel`、`SettingsAboutPanel`。
- 相册详情里的幻灯片设置浮层：`app/src/main/java/com/nasphoto/tv/ui/settings/SlideshowSettingsOverlay.kt`（调用方 `LibraryScreen.kt:1610-1623`），每相册配置存 `SlideshowProfile`。
- 持久化方式：**SharedPreferences**，不是 DataStore（主模块代码中未见 DataStore 引用）。
  - `app/src/main/java/com/nasphoto/tv/data/SettingsStore.kt:383-442`：`persist()`，文件名 `nas_photo_tv_settings`。
  - `SettingsStore.kt:445-531`：`restore()`。
  - 冷启动恢复：`app/src/main/java/com/nasphoto/tv/MainActivity.kt:37`。
  - 变化自动落盘：`NasPhotoTvApp.kt:448-451`（`LaunchedEffect(screensaverSettings, playbackSettings, updateSettings, nas, appearance) { SettingsStore.persist() }`）。
  - 相册级放映设置 key：`album_slideshow/{owner}/{collectionId}`（`SettingsStore.kt:96-109`）；置顶相册 key：`pinned_albums/{owner}`（`SettingsStore.kt:47,84-94`）；列数 key：`gallery_columns`（`SettingsStore.kt:46,158-161`）。

### 5.1 是否存在「排序方式」「播放范围」设置
**已确认**：`SettingsKey` 枚举中不存在「排序方式」「播放范围」设置项；`PlaybackSettings` 仅有 `autoPlayNext / loopMode / portraitFit / rotation`（`Models.kt:431-440`）。屏保侧有 `photoSource`（人物/最近/随机/相册）、`albumId`、`displayAlbumIds`（`Models.kt:335-368`），非通用播放范围设置。

---

## 6. 改动点地图

### 6.1 排序
**已确认需要关注的文件**（基于当前已核查代码）：
- `app/src/main/java/com/nasphoto/tv/data/model/Models.kt`（`MediaItem` 若要新增字段）
- `app/src/main/java/com/nasphoto/tv/data/FnOsMediaRepository.kt`（`parseMedia` 若需分别解析拍摄/添加时间）
- `app/src/main/java/com/nasphoto/tv/data/FnOsGallery.kt`
- `app/src/main/java/com/nasphoto/tv/data/FnOsFolders.kt`
- `app/src/main/java/com/nasphoto/tv/data/FnOsAlbums.kt`（服务端排序参数）
- `app/src/main/java/com/nasphoto/tv/ui/LibraryLoading.kt`
- `app/src/main/java/com/nasphoto/tv/ui/library/GalleryTimelineTab.kt`
- `app/src/main/java/com/nasphoto/tv/ui/library/LibraryData.kt`
- `app/src/main/java/com/nasphoto/tv/ui/library/LibraryScreen.kt`
- `app/src/main/java/com/nasphoto/tv/data/SettingsStore.kt`
- `app/src/main/java/com/nasphoto/tv/ui/settings/SettingsModel.kt`、`SettingsScreen.kt`、对应面板（`SettingsScreensaverPanel.kt` / `SettingsMotionPreview.kt` / `SettingsPlaybackPanel.kt` 等）、`SettingsRow.kt`
- `app/src/main/java/com/nasphoto/tv/data/DisplayScope.kt`、`FnOsMapPlaces.kt`、`FnOsMediaRepository.kt`（其他排序点，若需统一）

**未确认**：NAS 侧按添加时间排序的接口参数名/字段（`orderBy` / `sort_by` 支持哪些值）未核实；新增排序设置的具体 UI 面板归属未确定。

### 6.2 进度（单张进度 / 总进度拖动）
**已确认需要关注的文件**：
- `app/src/main/java/com/nasphoto/tv/ui/viewer/PhotoViewerScreen.kt`（计时循环、`SlideshowIndicator`/`SlideshowProgressBar`、`LaunchedEffect` 解码队列）
- `app/src/main/java/com/nasphoto/tv/ui/viewer/ViewerState.kt`（`slideshowPlaying`、`goTo`、`showPage`、`index` 等状态与动作）
- `app/src/main/java/com/nasphoto/tv/ui/viewer/SlideshowVisuals.kt`（`ShowcaseZoom` 等）
- `app/src/main/java/com/nasphoto/tv/ui/viewer/ViewerInfoBar.kt`（`FilmStrip` / `ThumbCell`，若做进度轴/总进度 UI）
- `app/src/main/java/com/nasphoto/tv/ui/screensaver/ScreensaverScreen.kt`
- `app/src/main/java/com/nasphoto/tv/ui/screensaver/ScreensaverBackground.kt`
- `app/src/main/java/com/nasphoto/tv/ui/settings/SettingsMotionPreview.kt`（仅预览模拟计时）

**未确认**：总进度拖动是否同时覆盖屏保页、是否要跨视频/照片的统一时间轴；现有 `showPage` 同索引直接 return 的改动边界。

### 6.3 触控
**已确认现有触控点**：
- `app/src/main/java/com/nasphoto/tv/ui/viewer/ViewerToolBar.kt:150`（`ToolChip` 的 `pointerInput(Unit) { detectTapGestures(...) }`）
- `app/src/main/java/com/nasphoto/tv/ui/viewer/PhotoViewerScreen.kt:1017-1025`（`BackChevron` 的 `clickable`）
- `app/src/main/java/com/nasphoto/tv/ui/settings/TextEntryOverlay.kt:548-549`（`detectTapGestures`）
- `app/src/main/java/com/nasphoto/tv/ui/library/LibraryFocus.kt:444-447`（`blockPointer()`：空 `pointerInput`，有意不处理）

**已确认需要改动的可能文件**（看图为触控主要对象时）：
- `app/src/main/java/com/nasphoto/tv/ui/viewer/PhotoViewerScreen.kt`（主舞台目前仅 `onPreviewKeyEvent`，无滑动手势/拖动进度手势）
- `app/src/main/java/com/nasphoto/tv/ui/viewer/ViewerState.kt`
- `app/src/main/java/com/nasphoto/tv/ui/viewer/ViewerInfoBar.kt`（胶片条）
- `app/src/main/java/com/nasphoto/tv/ui/viewer/ViewerToolBar.kt`
- `app/src/main/java/com/nasphoto/tv/ui/library/LibraryFocus.kt`（若列表/网格也要求触控）
- `app/src/main/java/com/nasphoto/tv/ui/settings/*`（若设置行要求触控）

**未确认**：项目是否已有统一触控入口约定；`legacy/`、`apple/` 触控实现未核查。

---

## 7. 尚未确认 / 明确标注的开放项

**已确认**：
- 主模块 `MediaItem` 没有独立的「添加/入库时间」字段；`createTime` / `mtime` 目前只作为 `dateTaken/captureTime` 的解析回退来源。
- 主模块持久化是 SharedPreferences（`nas_photo_tv_settings`），无 DataStore。
- 主模块当前无「排序方式」「播放范围」设置项。

**未确认**：
1. 主模块之外（`legacy/`、`apple/`）是否存在「添加时间」模型字段或排序方式设置——未核对。
2. NAS 接口 `createTime` / `mtime` 的实际语义、精度、时区与单位——未核对。
3. 上传/导入路径（`FnOsPhonePhotoUpload` / `FnOsPhotoImportUncertain` / 手机传图备份等）是否涉及独立时间字段或入库时间——未逐一核对。
4. 「总进度拖动」是否需要覆盖视频播放器（`ui/video/VideoPlayerScreen.kt`）与屏保；本分析仅确认看图/屏保现有计时位置，视频播放器进度条未查。
5. 触控的具体交互需求（单击显隐、双击、滑动切图、拖动进度、边界冲突）与现有远程焦点/按键优先级约定未确认，需在实现前明确。
6. 仓库协作所有权（`AGENTS.md` / `CONTRACT.md`）：`Models.kt`、`MediaRepository.kt`、`TvContract.kt`、`NasPhotoTvApp.kt` 等公共文件改动需先与 Lead 协调，实施前需确认。

---

## 8. 数据模型结论（已确认）

- 照片模型 = `app/src/main/java/com/nasphoto/tv/data/model/Models.kt` 中的 `MediaItem`（21-51 行）
- 时间相关字段：只有 `dateTaken`（`LocalDate`，默认 now）与 `captureTime`（`LocalTime?`）；`durationMs` 是视频时长不是时间点
- 【本地模型中不存在】独立的"添加/入库时间"字段（无 `addedAt` / `createTime` / `importTime` / `mtime`）
- 同文件其它数据类（`PhotoLocation` / `Album` / `NasFolder` 等）也无添加时间字段
- 待确认：飞牛接口原始返回中是否存在添加时间字段、只是未被解析

### 对功能①的影响

- 可行排序：拍摄时间（默认）、名称（自然排序）—— 确定可做
- "按添加时间"：取决于下面"动作B"的核查结果
