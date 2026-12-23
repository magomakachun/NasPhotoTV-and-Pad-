# 相对上游的个人 AI 辅助改动清单

> **声明**：本仓库是 [SMTM-PH/NasPhotoTV](https://github.com/SMTM-PH/NasPhotoTV) 的个人修改版（Fork），
> 遵守 Apache-2.0，原版权与 [NOTICE](../NOTICE) 全部保留。
> 修改者**没有软件开发经验**，以下改动**全部借助 AI 工具完成**，未逐行审查代码，
> 也未做专业安全审计或完整真机验收；仅供个人学习与自用，不提供任何担保，与原作者无关。
>
> 本清单用于履行 Apache-2.0 第 4(b) 条「对修改过的文件作显著说明」的要求。
> 基础提交为 `666a88b`（导入上游派生快照），下表覆盖 `666a88b..HEAD` 的改动；
> fork 到 GitHub 后如需与上游精确比对，可执行 `git diff --stat upstream/master HEAD` 生成完整文件差异。

## 改动概览

| 主题 | 内容 | 相关提交 |
| --- | --- | --- |
| 平板 / 触控适配 | 设置页触摸返回只退一层、确认点击才消费触摸以免吞掉列表滚动；排序 chip、滚动条、文件夹拖动排序支持手指操作 | `bc6e3c1`、`bd904a3`、`e8d84ff`、`62849cd` |
| 放映范围与进度 | 文件夹放映「包含子文件夹」开关、文件夹间顺序三态（名称升 / 降 / 自定义）；单张放映进度条与左上角总进度计数 / 拖动跳转 | `62849cd`、`af0d113` 等 |
| 排序与网格浏览 | 图库 / 文件夹 / 相册按入口独立保存排序（含旧 key 迁移）；进入页面或切换排序时网格回到顶部；右侧可拖动滚动条；从看图返回保留网格滚动与焦点；文件夹自定义播放顺序编辑器 | `f680e4a`、`8ede3c8`、`ae464e9`、`244bb85`、`3258358`、`62849cd` |
| 照片信息与日期 | 扩展照片信息面板（拍摄元数据、文件位置、GPS）；视频播放器共用详情组件；统一日期格式并新增「显示完整日期」设置；机型去重、隐藏缺失行、时间/位置解析加固；适配真实 fnOS 字段 | `f3397f4`、`8b2348d`、`d5810eb`、`6426442`、`e1a7df0` |
| 放映位置与锚点 | 按相册 / 文件夹记住放映位置，提供续播与从头开始选择；新播放队列按 itemId 续播；一次性网格定位护栏与时间戳加固；焦点与锚点单测 | `af0d113`、`40959e9`、`e6581c4`、`14e604d` |
| 相册缓存与交互修复 | 重进相册保留详情状态并命中完整缓存；NPT-DIAG 诊断埋点与脱敏；看图页系统返回键兜底；设置页触摸返回与列表滚动冲突修复 | `b0fb0ab`、`93dbe75`、`bb6be3c`、`7ddc72c`、`bc6e3c1`、`bd904a3`、`e8d84ff` |
| 验证与构建 | 新增 7 个 JVM 单测文件；整理 release 签名配置 | `bb6be3c`、`14e604d` 等 |

> 多项改动在 `项目约定.md` 中标注为「代码完成、真机待验」，请勿视为已通过全部设备验收。

## 改动文件清单（`666a88b..HEAD`）

### 构建配置

- `app/build.gradle.kts`

### 数据层 `app/src/main/java/com/nasphoto/tv/data/`

- `AnchorLocateOnce.kt`（新增）
- `DateFormats.kt`（新增）
- `FnOsAlbums.kt`
- `FnOsMediaRepository.kt`
- `FnOsPhotoLocation.kt`
- `NasDiag.kt`
- `PhotoInfo.kt`
- `PlaybackQueue.kt`
- `SettingsStore.kt`
- `SlideshowPosition.kt`
- `SortOrder.kt`
- `model/Models.kt`

### 界面层 `app/src/main/java/com/nasphoto/tv/ui/`

- `NasPhotoTvApp.kt`
- `TvContract.kt`
- `book/ArtAlbumScreen.kt`
- `library/FolderOrderEditor.kt`（新增）
- `library/GalleryTimelineTab.kt`
- `library/GridScrollbar.kt`（新增）
- `library/LibraryData.kt`
- `library/LibraryFocus.kt`
- `library/LibraryScreen.kt`
- `library/SortControls.kt`
- `screensaver/ScreensaverState.kt`
- `settings/SettingsFocusRow.kt`
- `settings/SettingsModel.kt`
- `settings/SettingsRow.kt`
- `settings/SettingsScreen.kt`
- `settings/SettingsScreensaverPanel.kt`
- `settings/SlideshowSettingsOverlay.kt`
- `video/VideoPlayerScreen.kt`
- `viewer/PhotoViewerScreen.kt`
- `viewer/ViewerInfoBar.kt`

### 测试 `app/src/test/java/com/nasphoto/tv/`

- `data/AnchorLocateOnceTest.kt`（新增）
- `data/DiagnosticsRunTest.kt`（新增）
- `data/FnOsAlbumsTest.kt`（新增）
- `data/NasDiagRedactionTest.kt`（新增）
- `data/PhotoInfoFormatTest.kt`（新增）
- `data/WatchAnchorTest.kt`（新增）
- `ui/library/LibraryFocusTest.kt`（新增）

### 项目文档

- `项目约定.md`（改造过程记录与验收清单）
