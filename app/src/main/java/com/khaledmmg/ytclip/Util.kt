/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import com.khaledmmg.ytclip.engine.Engine
import java.text.DecimalFormatSymbols

/**
 * The text helpers of the app. The rules live in the engine ([Engine]: Rust, with the Kotlin
 * reference as fallback). What is left here is the naming and, for the numbers shown on screen,
 * the digits of the device's locale.
 */

/** "1:02" or "1:02:03". */
fun fmt(s: Int): String = Engine.fmt(s).inLocale()

/** "1.2 GB", "34.5 MB" or "512 KB". */
fun fmtSize(b: Long): String = Engine.fmtSize(b).inLocale()

/** The first http(s) link in a text, or "" when it has none. */
fun extractUrl(t: String): String = Engine.extractUrl(t)

/** The site a link belongs to ("youtube.com"), used to remember the last options per site. Empty when it cannot be told. */
fun siteOf(link: String): String = Engine.siteOf(link)

/** The most useful line of an exception message, or [fallback] when it has none (pass a localized string). */
fun msgOf(e: Throwable, fallback: String = ""): String {
    val ls = e.message?.lines().orEmpty().filter { it.isNotBlank() }
    return (ls.lastOrNull { "ERROR" in it } ?: ls.firstOrNull() ?: fallback).take(180)
}

/** "2.35MiB/s", "512KiB/s", "1.2MB/s" → bytes per second. */
fun parseSpeed(s: String): Long = Engine.parseSpeed(s)

/** "2.3 MB/s", "512.0 KB/s", "12 B/s" or "0 B/s". */
fun fmtSpeed(b: Long): String = Engine.fmtSpeed(b).let { if ('.' in it) it.inLocale() else it }

/**
 * Splits a command-line string into tokens. Spaces separate tokens; single or double quotes keep
 * spaces inside one token and are removed. No shell is involved, so nothing is expanded or executed.
 */
fun splitArgs(s: String): List<String> = Engine.splitArgs(s)

/** Every http(s) link in a text, in the order they appear, without duplicates. */
fun allUrls(t: String): List<String> = Engine.allUrls(t)

/**
 * A stable key for a video: the YouTube video id when the link has one, otherwise the link itself
 * (without its fragment and a trailing slash). Empty for a blank link.
 */
fun videoKey(link: String): String = Engine.videoKey(link)

/**
 * A file name typed by the user. Path separators, characters that file systems refuse and the percent
 * sign (yt-dlp reads it as the start of a template) become spaces. At most 120 characters.
 */
fun cleanFileName(s: String): String = Engine.cleanFileName(s)

/** One CSV field: the value is wrapped in quotes and inner quotes are doubled. */
fun csvCell(s: String): String = Engine.csvCell(s)

/** Background used for dark mode: midnight, with the blue accent (the YtTheme_2_1 style). */
const val DEFAULT_BG = 2
/** Accent colour: blue. */
const val DEFAULT_ACCENT = 1
/** Background mode by default: 4 = follow the system (dark when the phone is dark, light otherwise). */
const val DEFAULT_MODE = 4

/**
 * A number written by the engine (digits and a decimal point) in the digits and decimal separator
 * of the device's locale, the way `String.format` without a locale wrote it before the engine. A
 * minus sign stays as it is: no duration, size, speed or bitrate the app shows is ever negative.
 */
internal fun String.inLocale(): String {
    val symbols = DecimalFormatSymbols.getInstance()
    val zero = symbols.zeroDigit
    val point = symbols.decimalSeparator
    if (zero == '0' && point == '.') return this
    return buildString(length) {
        for (c in this@inLocale) {
            when (c) {
                in '0'..'9' -> append(zero + (c - '0'))
                '.' -> append(point)
                else -> append(c)
            }
        }
    }
}
