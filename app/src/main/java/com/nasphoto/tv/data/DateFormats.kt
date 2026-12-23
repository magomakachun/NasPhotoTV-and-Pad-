/*
 * Copyright 2026 SMTM-PH and NasPhotoTV contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package com.nasphoto.tv.data

import java.time.LocalDate

/**
 * 全项目统一的日期显示入口。
 *
 * 默认（设置「显示完整日期」开启）显示含年份的完整日期：`2026年10月7日`；
 * 关闭后回退到旧短格式：`10月7日`。
 */
fun formatDisplayDate(date: LocalDate, full: Boolean = SettingsStore.showFullDate): String =
    if (full) "${date.year}年${date.monthValue}月${date.dayOfMonth}日"
    else "${date.monthValue}月${date.dayOfMonth}日"

/** 年月显示：`2026年10月` / `10月`（同样受「显示完整日期」开关控制）。 */
fun formatDisplayYearMonth(date: LocalDate, full: Boolean = SettingsStore.showFullDate): String =
    if (full) "${date.year}年${date.monthValue}月"
    else "${date.monthValue}月"
