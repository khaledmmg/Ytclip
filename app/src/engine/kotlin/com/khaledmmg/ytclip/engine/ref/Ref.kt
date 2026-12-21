/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip.engine.ref

import java.util.Locale

/**
 * The engine's rules, in Kotlin: text and number helpers, the readers for progress lines, the check of
 * the extra yt-dlp options, the rules behind the quality list and the conversion of YouTube's player
 * formats. No Android classes, so the file also compiles on a development machine.
 *
 * This is the reference implementation. The app calls the Rust port of these functions through
 * `Engine` and falls back to this file when the native library is not loaded. The port in
 * `rust/ytclip-engine` is checked against a recording of these functions (see `rust/README.md`), so a
 * change here is a change of the engine's behaviour: re-record and re-check the port after it.
 *
 * Every function takes plain values (strings, numbers, lists) and returns plain values, and none of
 * them throws: a caller gets the same answer for the same input on every device and in every locale.
 */

// ---- Text and numbers -------------------------------------------------------------------------

/** "1:02" or "1:02:03". */
fun fmt(s: Int): String {
    val h = s / 3600
    val m = s % 3600 / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(Locale.ROOT, h, m, sec) else "%d:%02d".format(Locale.ROOT, m, sec)
}

/** "1.2 GB", "34.5 MB" or "512 KB". */
fun fmtSize(b: Long): String = when {
    b >= (1L shl 30) -> "%.1f GB".format(Locale.ROOT, b / 1073741824.0)
    b >= (1L shl 20) -> "%.1f MB".format(Locale.ROOT, b / 1048576.0)
    else -> "%d KB".format(Locale.ROOT, maxOf(1L, b / 1024))
}

/** "2.3 MB/s", "512.0 KB/s", "12 B/s" or "0 B/s". */
fun fmtSpeed(b: Long): String = when {
    b >= (1L shl 20) -> "%.1f MB/s".format(Locale.ROOT, b / 1048576.0)
    b >= (1L shl 10) -> "%.1f KB/s".format(Locale.ROOT, b / 1024.0)
    b > 0L -> "$b B/s"
    else -> "0 B/s"
}

/** "2.35MiB/s", "512KiB/s", "1.2MB/s" → bytes per second. */
fun parseSpeed(s: String): Long {
    val m = Regex("""([\d.]+)\s*([KMGT]?)i?B""", RegexOption.IGNORE_CASE).find(s) ?: return 0L
    val v = m.groupValues[1].toDoubleOrNull() ?: return 0L
    val mul = when (m.groupValues[2].uppercase(Locale.ROOT)) { "K" -> 1024.0; "M" -> 1048576.0; "G" -> 1073741824.0; "T" -> 1099511627776.0; else -> 1.0 }
    return (v * mul).toLong()
}

/** The first http(s) link in a text, or "" when it has none. */
fun extractUrl(t: String): String = Regex("""https?://\S+""").find(t)?.value ?: ""

/** Every http(s) link in a text, in the order they appear, without duplicates. */
fun allUrls(t: String): List<String> = Regex("""https?://\S+""").findAll(t).map { it.value }.distinct().toList()

/** The site a link belongs to ("youtube.com"), used to remember the last options per site. Empty when it cannot be told. */
fun siteOf(link: String): String = runCatching {
    val t = link.trim()
    java.net.URI(if (t.contains("://")) t else "https://$t").host?.lowercase(Locale.ROOT)?.removePrefix("www.")?.removePrefix("m.").orEmpty()
}.getOrDefault("")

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
fun cleanFileName(s: String): String {
    val cut = s.map { c ->
        if (c.isISOControl() || c in "/\\:*?\"<>|%") ' ' else c
    }.joinToString("").replace(Regex("\\s+"), " ").trim().take(120)
    // `take` counts UTF-16 units: a character cut in half at the end would leave half of it behind.
    val whole = if (cut.isNotEmpty() && cut.last().isHighSurrogate()) cut.dropLast(1) else cut
    return whole.trim()
}

/** One CSV field: the value is wrapped in quotes and inner quotes are doubled. */
fun csvCell(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""

// ---- Progress lines ---------------------------------------------------------------------------

/** FFmpeg's "time=00:01:23.45" in seconds, or -1 when the line has no time. */
fun ffmpegTime(line: String): Long {
    val m = Regex("""time=(\d+):(\d+):(\d+)""").find(line) ?: return -1L
    val (hh, mm, ss) = m.destructured
    return (hh.toLongOrNull() ?: 0L) * 3600 + (mm.toLongOrNull() ?: 0L) * 60 + (ss.toLongOrNull() ?: 0L)
}

/** yt-dlp's "at  2.35MiB/s" → "2.35MiB/s". Empty when the line has no speed. */
fun ytDlpSpeed(line: String): String = Regex("""at\s+([\d.]+\s?\w+/s)""").find(line)?.groupValues?.get(1) ?: ""

/**
 * aria2c's "[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]" → [percent, speed, eta]
 * (the eta is empty when the line has none). An empty list when the line is not an aria2c progress line.
 */
fun aria2cLine(line: String): List<String> {
    val m = Regex("""\[#\w+\s+[\d.]+\w+/[\d.]+\w+\((\d+)%\)\s+CN:\d+\s+DL:([\d.]+\w+)(?:\s+ETA:(\S+?))?\]""").find(line)
        ?: return emptyList()
    return listOf(m.groupValues[1], m.groupValues[2], m.groupValues[3])
}

/** "1h2m3s" → 3723. Null, blank or text without a time → -1 (no ETA). */
fun etaSecs(s: String?): Long {
    if (s.isNullOrEmpty()) return -1L
    var t = 0L
    var found = false
    Regex("""(\d+)([hms])""").findAll(s).forEach { m ->
        found = true
        val v = m.groupValues[1].toLongOrNull() ?: 0L
        t += when (m.groupValues[2]) { "h" -> v * 3600; "m" -> v * 60; else -> v }
    }
    return if (found) t else -1L
}

// ---- Extra yt-dlp options ---------------------------------------------------------------------

/**
 * yt-dlp flags the app sets itself. The "Extra yt-dlp options" box cannot override them.
 * Besides the output path, cookies, cache and downloader, this also covers everything that can run
 * code or read another file (--exec*, --postprocessor-args, --parse-metadata, config files).
 */
private val BLOCKED = setOf(
    "-o", "--output", "-P", "--paths", "--exec", "--exec-before-download", "--load-info-json",
    "--cache-dir", "--no-cache-dir", "-a", "--batch-file", "--config-locations", "--config-location",
    "--cookies", "--cookies-from-browser", "--downloader", "--downloader-args",
    "--external-downloader", "--external-downloader-args",
    "--postprocessor-args", "--ppa", "--use-postprocessor", "--parse-metadata",
    "--print", "--dump-json", "--dump-single-json"
)

/** The flags of [BLOCKED]. */
fun blockedFlags(): List<String> = BLOCKED.toList()

/**
 * What is wrong with the "Extra yt-dlp options" text. An empty list when it is usable, otherwise
 * ["blocked", flag, flag, …], ["needs-flag", token] or ["too-many", flag, token].
 * Each flag takes at most one value (a token after it), or use --flag=value.
 */
fun extraArgsProblem(text: String): List<String> {
    val tokens = splitArgs(text)
    val blocked = tokens.filter { it.startsWith("-") }.map { it.substringBefore('=') }.filter { it in BLOCKED }.distinct()
    if (blocked.isNotEmpty()) return listOf("blocked") + blocked
    var i = 0
    while (i < tokens.size) {
        val tok = tokens[i++]
        if (!tok.startsWith("-")) return listOf("needs-flag", tok)
        if (tok.startsWith("--") && tok.contains('=')) continue
        if (i < tokens.size && !tokens[i].startsWith("-")) {
            i++ // the flag's single value
            if (i < tokens.size && !tokens[i].startsWith("-")) return listOf("too-many", tok, tokens[i])
        }
    }
    return emptyList()
}

/**
 * The user's extra yt-dlp flags as [name, value, name, value, …]; a flag without a value has "" as
 * its value. A blocked flag is left out together with the value that follows it.
 */
fun extraOptions(text: String): List<String> {
    val tokens = splitArgs(text)
    val out = ArrayList<String>()
    var i = 0
    while (i < tokens.size) {
        val tok = tokens[i++]
        if (!tok.startsWith("-")) continue
        val eq = tok.indexOf('=')
        val longForm = tok.startsWith("--") && eq > 0
        val name = if (longForm) tok.substring(0, eq) else tok
        if (name in BLOCKED) continue
        when {
            longForm -> { out += name; out += tok.substring(eq + 1) }
            i < tokens.size && !tokens[i].startsWith("-") -> { out += name; out += tokens[i]; i++ }
            else -> { out += name; out += "" }
        }
    }
    return out
}

/** File name pattern chosen in Settings (the number stored in the settings). The quality tag is added by the caller. */
fun nameTemplate(kind: Int): String = when (kind) {
    1 -> "%(title).80s"
    2 -> "%(uploader).40s - %(title).80s"
    3 -> "%(upload_date).8s - %(title).80s"
    4 -> "%(title).80s [%(id)s]"
    else -> "%(title).80s"
}

// ---- The quality list -------------------------------------------------------------------------

/** The heights the "Recommended" list offers when a video has them. */
private val STD = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160)

private fun codec(raw: String): String = raw.takeUnless { it == "none" || it == "null" }.orEmpty()

/** True when [res] is the height [h] (a 15 % window covers the odd sizes some videos use). */
private fun matches(res: Int, h: Int): Boolean = res >= h * 0.85 && res <= h * 1.15

/**
 * One entry of a format list, as read from yt-dlp's format list (or from the player API's list).
 * An empty list when the entry cannot be downloaded (a storyboard, an entry that is neither video nor
 * audio), otherwise [vcodec, acodec, size, premium]. [size] is what the source reports for the stream,
 * or 0 when it does not size it: a size is never guessed from the bitrate and the length.
 */
fun qStream(ext: String, vcodec: String, acodec: String, filesize: Long, note: String): List<String> {
    val v = codec(vcodec)
    val a = codec(acodec)
    if (ext == "mhtml" || v == "images" || (v.isEmpty() && a.isEmpty())) return emptyList()
    return listOf(v, a, maxOf(filesize, 0L).toString(), note.contains("Premium", ignoreCase = true).toString())
}

/** The standard heights the given video streams (their smallest sides) really have. */
fun qHeights(res: List<Int>): List<Int> = STD.filter { h -> res.any { matches(it, h) } }

/**
 * Index of the stream a standard height stands for: the preferred codec (H.264 up to 1080p, VP9 above),
 * then the highest frame rate, then the smallest file. This is the choice the downloader makes for that
 * height. -1 when the streams have no such height.
 */
fun qPick(res: List<Int>, fps: List<Int>, vcodec: List<String>, size: List<Long>, h: Int): Int {
    val n = minOf(res.size, fps.size, vcodec.size, size.size)
    val cand = (0 until n).filter { matches(res[it], h) }
    if (cand.isEmpty()) return -1
    val pref = if (h <= 1080) "avc1" else "vp09"
    val byCodec = cand.filter { vcodec[it].startsWith(pref) }.ifEmpty { cand }
    val top = byCodec.maxOf { fps[it] }
    val group = byCodec.filter { fps[it] == top }
    return group.filter { size[it] > 0 }.minByOrNull { size[it] } ?: group.firstOrNull() ?: -1
}

/**
 * Size of the audio stream a download takes: M4A when the video has one, otherwise any; the highest
 * bitrate, then the one that is not HLS, then the largest file. 0 when the source does not size that
 * stream, or when the largest of several streams with the same bitrate cannot be told because one of
 * them is not sized.
 */
fun qAudioSize(ext: List<String>, tbr: List<Int>, size: List<Long>, protocol: List<String>): Long {
    val idx = (0 until minOf(ext.size, tbr.size, size.size, protocol.size)).toList()
    val cand = idx.filter { ext[it] == "m4a" }.ifEmpty { idx }
    if (cand.isEmpty()) return 0L
    val top = cand.maxOf { tbr[it] }
    val tied = cand.filter { tbr[it] == top }
    val group = tied.filter { !protocol[it].contains("m3u8") }.ifEmpty { tied }
    if (group.any { size[it] <= 0 }) return 0L
    return group.maxOf { size[it] }
}

/** Indices of the video streams, best first. */
fun qOrderVideos(res: List<Int>, fps: List<Int>, tbr: List<Int>): List<Int> {
    val n = minOf(res.size, fps.size, tbr.size)
    return (0 until n).sortedWith(compareByDescending<Int> { res[it] }.thenByDescending { fps[it] }.thenByDescending { tbr[it] })
}

/** Indices of the audio streams, highest bitrate first. */
fun qOrderAudios(tbr: List<Int>, size: List<Long>): List<Int> {
    val n = minOf(tbr.size, size.size)
    return (0 until n).sortedWith(compareByDescending<Int> { tbr[it] }.thenByDescending { size[it] })
}

/** "H.264", "VP9", "AV1", "AAC", "Opus" … from a codec string such as "avc1.640028". */
fun qCodecName(c: String): String = when {
    c.isEmpty() -> ""
    c.startsWith("avc1") || c.startsWith("h264") -> "H.264"
    c.startsWith("vp09") || c.startsWith("vp9") -> "VP9"
    c.startsWith("av01") -> "AV1"
    c.startsWith("hev1") || c.startsWith("hvc1") -> "H.265"
    c.startsWith("mp4a") || c.startsWith("aac") -> "AAC"
    c.startsWith("opus") -> "Opus"
    else -> c.substringBefore('.').uppercase(Locale.ROOT)
}

/** "2.6 Mbps" or "128 kbps". */
fun qBitrate(kbps: Int): String =
    if (kbps >= 1000) "%.1f Mbps".format(Locale.ROOT, kbps / 1000.0) else "$kbps kbps"

/** "1080p" or "1080p60". */
fun qResolution(res: Int, fps: Int): String = res.toString() + "p" + (if (fps > 30) fps.toString() else "")

/**
 * The format an audio stream is saved in: one of the values yt-dlp's --audio-format accepts. A container it
 * does not know (WebM, Ogg) is kept as it is ("best"), never passed on as a name it would refuse.
 */
fun qAudioFormat(ext: String, acodec: String): String = when {
    ext == "m4a" -> "m4a"
    acodec.startsWith("opus") -> "opus"
    ext in setOf("aac", "alac", "flac", "mp3", "vorbis", "wav") -> ext
    else -> "best"
}

// ---- YouTube's player API ---------------------------------------------------------------------

/** The YouTube video id in a link, or "" when it has none. */
fun metaVideoId(link: String): String =
    Regex("""(?:v=|youtu\.be/|shorts/|embed/)([\w-]{11})""").find(link)?.groupValues?.get(1) ?: ""

/**
 * True when the formats list several video heights and at least one audio-only stream: the list is
 * complete enough to show. [mime], [width] and [height] are the formats' values, in the same order.
 */
fun metaRich(mime: List<String>, width: List<Int>, height: List<Int>): Boolean {
    val heights = HashSet<Int>()
    var audio = false
    for (i in 0 until minOf(mime.size, width.size, height.size)) {
        val type = mime[i].substringBefore(';')
        if (type.startsWith("video/")) {
            val w = width[i]
            val h = height[i]
            heights += if (w > 0 && h > 0) minOf(w, h) else h
        } else if (type.startsWith("audio/")) audio = true
    }
    return audio && heights.size >= 3
}

/**
 * One YouTube player format in the shape the quality list understands (yt-dlp-like keys). An empty list
 * when the format is neither video nor audio, otherwise
 * [width, height, fps, filesize, vcodec, acodec, ext, protocol, itag].
 */
fun metaConvert(mime: String, itag: String, width: Int, height: Int, fps: Int, contentLength: String): List<String> {
    val type = mime.substringBefore(';').trim()
    val isVideo = type.startsWith("video/")
    val isAudio = type.startsWith("audio/")
    if (!isVideo && !isAudio) return emptyList()
    val codecs = mime.substringAfter("codecs=\"", "").substringBefore('"').split(",").map { it.trim() }
    val v = if (isVideo) codecs.firstOrNull().orEmpty().ifEmpty { "avc1" } else "none"
    val a = if (isAudio) codecs.firstOrNull().orEmpty().ifEmpty { "mp4a" } else if (codecs.size > 1) codecs[1] else "none"
    val ext = if (type == "audio/mp4") "m4a" else type.substringAfter('/')
    return listOf(
        width.toString(), height.toString(), fps.toString(), (contentLength.toLongOrNull() ?: 0L).toString(),
        v, a, ext, "https", itag
    )
}
