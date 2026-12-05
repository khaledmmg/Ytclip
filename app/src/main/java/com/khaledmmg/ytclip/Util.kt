/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

fun fmt(s: Int): String {
    val h = s / 3600
    val m = s % 3600 / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

fun fmtSize(b: Long): String = when {
    b >= (1L shl 30) -> "%.1f GB".format(b / 1073741824.0)
    b >= (1L shl 20) -> "%.1f MB".format(b / 1048576.0)
    else -> "%d KB".format(maxOf(1L, b / 1024))
}

fun extractUrl(t: String): String = Regex("""https?://\S+""").find(t)?.value ?: ""

/** The site a link belongs to ("youtube.com"), used to remember the last options per site. Empty when it cannot be told. */
fun siteOf(link: String): String = runCatching {
    val t = link.trim()
    java.net.URI(if (t.contains("://")) t else "https://$t").host?.lowercase()?.removePrefix("www.")?.removePrefix("m.").orEmpty()
}.getOrDefault("")

/** The most useful line of an exception message, or [fallback] when it has none (pass a localized string). */
fun msgOf(e: Throwable, fallback: String = ""): String {
    val ls = e.message?.lines().orEmpty().filter { it.isNotBlank() }
    return (ls.lastOrNull { "ERROR" in it } ?: ls.firstOrNull() ?: fallback).take(180)
}

/** "2.35MiB/s", "512KiB/s", "1.2MB/s" → bytes per second. */
fun parseSpeed(s: String): Long {
    val m = Regex("""([\d.]+)\s*([KMGT]?)i?B""", RegexOption.IGNORE_CASE).find(s) ?: return 0L
    val v = m.groupValues[1].toDoubleOrNull() ?: return 0L
    val mul = when (m.groupValues[2].uppercase()) { "K" -> 1024.0; "M" -> 1048576.0; "G" -> 1073741824.0; "T" -> 1099511627776.0; else -> 1.0 }
    return (v * mul).toLong()
}

fun fmtSpeed(b: Long): String = when {
    b >= (1L shl 20) -> "%.1f MB/s".format(b / 1048576.0)
    b >= (1L shl 10) -> "%.1f KB/s".format(b / 1024.0)
    b > 0L -> "$b B/s"
    else -> "0 B/s"
}


/**
 * Splits a command-line string into tokens. Spaces separate tokens; single or double quotes keep
 * spaces inside one token and are removed. No shell is involved, so nothing is expanded or executed.
 */
fun splitArgs(s: String): List<String> {
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    var quote: Char? = null
    var inToken = false
    for (c in s) {
        when {
            quote != null -> if (c == quote) quote = null else cur.append(c)
            c == '"' || c == '\'' -> { quote = c; inToken = true }
            c.isWhitespace() -> if (inToken) { out += cur.toString(); cur.clear(); inToken = false }
            else -> { cur.append(c); inToken = true }
        }
    }
    if (inToken) out += cur.toString()
    return out
}

/** Every http(s) link in a text, in the order they appear, without duplicates. */
fun allUrls(t: String): List<String> = Regex("""https?://\S+""").findAll(t).map { it.value }.distinct().toList()

/**
 * A stable key for a video: the YouTube video id when the link has one, otherwise the link itself
 * (without its fragment and a trailing slash). Empty for a blank link.
 */
fun videoKey(link: String): String {
    val t = link.trim()
    if (t.isEmpty()) return ""
    val id = Regex("""(?:v=|youtu\.be/|shorts/|embed/|live/)([\w-]{11})""").find(t)?.groupValues?.get(1)
    return id ?: t.substringBefore('#').trimEnd('/')
}

/**
 * A file name typed by the user. Path separators, characters that file systems refuse and the percent
 * sign (yt-dlp reads it as the start of a template) become spaces. At most 120 characters.
 */
fun cleanFileName(s: String): String = s.map { c ->
    if (c.isISOControl() || c in "/\\:*?\"<>|%") ' ' else c
}.joinToString("").replace(Regex("\\s+"), " ").trim().take(120).trim()

/** One CSV field: the value is wrapped in quotes and inner quotes are doubled. */
fun csvCell(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""

/** Background used for dark mode: midnight, with the blue accent (the YtTheme_2_1 style). */
const val DEFAULT_BG = 2
/** Accent colour: blue. */
const val DEFAULT_ACCENT = 1
/** Background mode by default: 4 = follow the system (dark when the phone is dark, light otherwise). */
const val DEFAULT_MODE = 4
