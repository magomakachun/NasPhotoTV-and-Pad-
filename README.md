# NAS Photo TV · 个人 AI 辅助改版

> **在电视 / 平板上看飞牛 fnOS NAS 里的照片与视频，并把屏幕变成会呼吸的电子相框。**

## 关于本仓库（来源与性质）

本仓库是 [SMTM-PH/NasPhotoTV](https://github.com/SMTM-PH/NasPhotoTV) 的**个人修改版（Fork）**，
沿用原项目的 [Apache License 2.0](LICENSE)，完整保留原版权声明、[NOTICE](NOTICE) 与源码中的
`Copyright 2026 SMTM-PH and NasPhotoTV contributors` 署名。

- **修改者背景**：本人没有软件开发经验。本仓库相对上游的全部改动均由 AI 工具辅助完成，
  本人未逐行审查代码，也未做专业的安全审计、兼容性测试或长期维护。
- **使用提示**：改动仅供个人学习与自用，可能包含错误、缺陷或安全风险；不提供技术支持与任何担保，
  遇到问题请以原版为准。
- **非官方声明**：本仓库与原作者、SMTM-PH 及飞牛（fnOS）官方均无关联，不代表其立场，也未获得其背书。
- **改动清单**：见 [docs/fork-changes.md](docs/fork-changes.md)。

## 本改版新增与调整（相对上游）

在 [SMTM-PH/NasPhotoTV](https://github.com/SMTM-PH/NasPhotoTV) 1.2.17 的基础上，主要补强了**平板 / 触控与大屏浏览体验**：

- **平板触控适配**：设置页触摸返回只退一层、不再直接退出应用；确认点击才消费触摸，避免列表滚动被吞；排序项、右侧滚动条、文件夹拖动排序均支持手指直接操作。
- **排序与文件夹顺序**：图库 / 相册 / 文件夹支持「拍摄时间 / 名称」自然排序与升降序，并按入口独立存档（自动迁移旧排序设置）；文件夹放映可开关「包含子文件夹」，文件夹间顺序支持名称升序、名称降序和自定义拖动排序（按层级保存）。
- **大屏网格浏览**：图库、相册、文件夹网格新增右侧可拖动滚动条；进入页面或切换排序时回到顶部；从看图返回保留原滚动位置与焦点。
- **看图与照片信息**：信息面板扩展到拍摄元数据、文件位置与 GPS，适配真实 fnOS 字段并去重机型、隐藏缺失项；统一日期显示带年份，新增「显示完整日期」开关；视频播放器共用详情视图。
- **放映与进度**：单张放映进度条 + 左上角「当前张 / 总张数」计数，点开可拖动跳转；按相册 / 文件夹记住放映位置，支持「从上次位置继续 / 从头开始」，新队列按图片 ID 续播。
- **稳定性与诊断**：重进相册保留详情状态并命中缓存；看图页系统返回键兜底；NPT-DIAG 诊断日志与脱敏；新增 7 个 JVM 单测。

> 以上改动多数在 `项目约定.md` 中标注为「代码完成、真机待验」，逐文件清单见 [docs/fork-changes.md](docs/fork-changes.md)。

## 下载与安装

| 版本 | 安装包 | 说明 |
| --- | --- | --- |
| 本改版（Android 6.0 及以上） | [下载主版 APK](https://github.com/magomakachun/NasPhotoTV-and-Pad-/releases/download/v1.2.17%2Bpad/NasPhotoTVandPad.apk) | 含本页列出的全部新增功能；沿用既有签名，可覆盖安装此前正式版 |

```bash
adb install -r NasPhotoTVandPad.apk
adb shell am start -n com.nasphoto.tv/.MainActivity
```

也可以用 U 盘 + 电视 / 平板文件管理器安装（需允许安装未知来源应用）。全部历史版本见 [本仓库 Releases](https://github.com/magomakachun/NasPhotoTV-and-Pad-/releases)。

> 应用内「在线更新」默认仍指向上游原版更新源；更新本改版请回到本页或 Releases 手动下载安装。
> Android 4.x / 5.x 兼容版与 tvOS 版本请到上游原版获取。

## 上游原版与完整文档

本仓库基于上游 1.2.17，原版功能（局域网自动发现、WSS 登录、时间线 / 相册 / 人物 / 地点、看图与放映、视频播放、屏保、手机传图、设置、遥控器操作、构建说明、已知限制等）与 tvOS 版本均沿用原项目，请前往原作者仓库查看：

- [SMTM-PH/NasPhotoTV 原版 README](https://github.com/SMTM-PH/NasPhotoTV#readme)
- [原版 Releases（含 Android 4 兼容版与校验值）](https://github.com/SMTM-PH/NasPhotoTV/releases)
- [原版设计规范 DESIGN.md](https://github.com/SMTM-PH/NasPhotoTV/blob/main/DESIGN.md) · [验收清单](https://github.com/SMTM-PH/NasPhotoTV/blob/main/docs/acceptance.md)

本仓库内仍保留 `AGENTS.md`、`CONTRACT.md`、`DESIGN.md`、`docs/`、`apple/` 等上游原始文件，它们不代表本改版的维护约定；本改版的逐项设计与真机验收清单见 [项目约定.md](项目约定.md)。

## 开源协议

本项目采用 [Apache License 2.0](LICENSE)，版权与第三方素材说明见 [NOTICE](NOTICE)。
示例照片、依赖库与工具各自遵循其原有许可。
