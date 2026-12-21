/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip.engine

import com.khaledmmg.ytclip.engine.ref.allUrls as refAllUrls
import com.khaledmmg.ytclip.engine.ref.aria2cLine as refAria2cLine
import com.khaledmmg.ytclip.engine.ref.blockedFlags as refBlockedFlags
import com.khaledmmg.ytclip.engine.ref.cleanFileName as refCleanFileName
import com.khaledmmg.ytclip.engine.ref.csvCell as refCsvCell
import com.khaledmmg.ytclip.engine.ref.etaSecs as refEtaSecs
import com.khaledmmg.ytclip.engine.ref.extraArgsProblem as refExtraArgsProblem
import com.khaledmmg.ytclip.engine.ref.extraOptions as refExtraOptions
import com.khaledmmg.ytclip.engine.ref.extractUrl as refExtractUrl
import com.khaledmmg.ytclip.engine.ref.ffmpegTime as refFfmpegTime
import com.khaledmmg.ytclip.engine.ref.fmt as refFmt
import com.khaledmmg.ytclip.engine.ref.fmtSize as refFmtSize
import com.khaledmmg.ytclip.engine.ref.fmtSpeed as refFmtSpeed
import com.khaledmmg.ytclip.engine.ref.metaConvert as refMetaConvert
import com.khaledmmg.ytclip.engine.ref.metaRich as refMetaRich
import com.khaledmmg.ytclip.engine.ref.metaVideoId as refMetaVideoId
import com.khaledmmg.ytclip.engine.ref.nameTemplate as refNameTemplate
import com.khaledmmg.ytclip.engine.ref.parseSpeed as refParseSpeed
import com.khaledmmg.ytclip.engine.ref.qAudioFormat as refQAudioFormat
import com.khaledmmg.ytclip.engine.ref.qAudioSize as refQAudioSize
import com.khaledmmg.ytclip.engine.ref.qBitrate as refQBitrate
import com.khaledmmg.ytclip.engine.ref.qCodecName as refQCodecName
import com.khaledmmg.ytclip.engine.ref.qHeights as refQHeights
import com.khaledmmg.ytclip.engine.ref.qOrderAudios as refQOrderAudios
import com.khaledmmg.ytclip.engine.ref.qOrderVideos as refQOrderVideos
import com.khaledmmg.ytclip.engine.ref.qPick as refQPick
import com.khaledmmg.ytclip.engine.ref.qResolution as refQResolution
import com.khaledmmg.ytclip.engine.ref.qStream as refQStream
import com.khaledmmg.ytclip.engine.ref.siteOf as refSiteOf
import com.khaledmmg.ytclip.engine.ref.splitArgs as refSplitArgs
import com.khaledmmg.ytclip.engine.ref.videoKey as refVideoKey
import com.khaledmmg.ytclip.engine.ref.ytDlpSpeed as refYtDlpSpeed
import java.util.concurrent.atomic.AtomicInteger

// ---- The bridge --------------------------------------------------------------------------------

internal object EngineNative {
    /** Calls that went back to Kotlin because the native library answered with an error or could not be read. */
    val failures = AtomicInteger()

    /** `call(name, json arguments)` of the native library, or null while it is not used. */
    @Volatile
    var transport: ((String, String) -> String)? = load()

    private fun load(): ((String, String) -> String)? {
        if (System.getProperty("ytclip.engine") == "kotlin") return null
        return try {
            // `call` is private in the generated bridge; nothing else is needed from it.
            val method = Class.forName("rustanything.YtclipEngineNative")
                .getDeclaredMethod("call", String::class.java, String::class.java)
            method.isAccessible = true
            val call: (String, String) -> String = { name, args -> method.invoke(null, name, args) as String }
            EngineJson.ok(call("blockedFlags", "[]")) // the library has to answer before it is used
            call
        } catch (e: Throwable) {
            null
        }
    }
}

/**
 * The engine of the app: the 32 functions of [com.khaledmmg.ytclip.engine.ref], answered by their
 * Rust port in `libytclip_engine.so` when that library is loaded, and by the Kotlin reference when
 * it is not (an APK without the library, a call the bridge cannot carry, an error on the way).
 *
 * The two answer the same for the same input; `EngineParityTest` checks that on the development
 * machine. The functions never throw: a caller gets an answer in every case.
 */
object Engine {
    /**
     * [name] on the native library with [args] as its arguments, read with [read]; [fallback] when
     * the library is not used or does not deliver a usable answer.
     */
    private inline fun <T> through(name: String, args: List<Any?>, fallback: () -> T, read: (Any?) -> T): T {
        val transport = EngineNative.transport ?: return fallback()
        return try {
            val request = EngineJson.array(args) ?: return fallback()
            read(EngineJson.ok(transport(name, request)))
        } catch (e: Throwable) {
            EngineNative.failures.incrementAndGet()
            fallback()
        }
    }

    private val asText: (Any?) -> String = { it as String }
    private val asLong: (Any?) -> Long = { (it as Number).toLong() }
    private val asInt: (Any?) -> Int = { (it as Number).toInt() }
    private val asFlag: (Any?) -> Boolean = { it as Boolean }
    private val asTexts: (Any?) -> List<String> = { value -> (value as List<*>).map { it as String } }
    private val asInts: (Any?) -> List<Int> = { value -> (value as List<*>).map { (it as Number).toInt() } }

    // ---- Text and numbers ---------------------------------------------------------------------

    /** "1:02" or "1:02:03". */
    fun fmt(s: Int): String = through("fmt", listOf(s), { refFmt(s) }, asText)

    /** "1.2 GB", "34.5 MB" or "512 KB". */
    fun fmtSize(b: Long): String = through("fmtSize", listOf(b), { refFmtSize(b) }, asText)

    /** "2.3 MB/s", "512.0 KB/s", "12 B/s" or "0 B/s". */
    fun fmtSpeed(b: Long): String = through("fmtSpeed", listOf(b), { refFmtSpeed(b) }, asText)

    /** "2.35MiB/s", "512KiB/s", "1.2MB/s" → bytes per second. */
    fun parseSpeed(s: String): Long = through("parseSpeed", listOf(s), { refParseSpeed(s) }, asLong)

    /** The first http(s) link in a text, or "" when it has none. */
    fun extractUrl(t: String): String = through("extractUrl", listOf(t), { refExtractUrl(t) }, asText)

    /** Every http(s) link in a text, in the order they appear, without duplicates. */
    fun allUrls(t: String): List<String> = through("allUrls", listOf(t), { refAllUrls(t) }, asTexts)

    /** The site a link belongs to ("youtube.com"); empty when it cannot be told. */
    fun siteOf(link: String): String = through("siteOf", listOf(link), { refSiteOf(link) }, asText)

    /** Splits a command-line string into tokens: spaces separate, quotes keep spaces and are removed. */
    fun splitArgs(s: String): List<String> = through("splitArgs", listOf(s), { refSplitArgs(s) }, asTexts)

    /** A stable key for a video: its YouTube id when the link has one, otherwise the link itself. */
    fun videoKey(link: String): String = through("videoKey", listOf(link), { refVideoKey(link) }, asText)

    /** A file name typed by the user, safe to write and at most 120 characters. */
    fun cleanFileName(s: String): String = through("cleanFileName", listOf(s), { refCleanFileName(s) }, asText)

    /** One CSV field: the value is wrapped in quotes and inner quotes are doubled. */
    fun csvCell(s: String): String = through("csvCell", listOf(s), { refCsvCell(s) }, asText)

    // ---- Progress lines ---------------------------------------------------------------------------

    /** FFmpeg's "time=00:01:23.45" in seconds, or -1 when the line has no time. */
    fun ffmpegTime(line: String): Long = through("ffmpegTime", listOf(line), { refFfmpegTime(line) }, asLong)

    /** yt-dlp's "at  2.35MiB/s" → "2.35MiB/s". Empty when the line has no speed. */
    fun ytDlpSpeed(line: String): String = through("ytDlpSpeed", listOf(line), { refYtDlpSpeed(line) }, asText)

    /** aria2c's progress line → [percent, speed, eta]; empty when the line is not one. */
    fun aria2cLine(line: String): List<String> = through("aria2cLine", listOf(line), { refAria2cLine(line) }, asTexts)

    /** "1h2m3s" → 3723. Null, blank or text without a time → -1 (no ETA). */
    fun etaSecs(s: String?): Long = through("etaSecs", listOf(s), { refEtaSecs(s) }, asLong)

    // ---- Extra yt-dlp options ---------------------------------------------------------------------

    /** The flags of the "Extra yt-dlp options" box that the app sets itself. */
    fun blockedFlags(): List<String> = through("blockedFlags", emptyList(), { refBlockedFlags() }, asTexts)

    /** What is wrong with the "Extra yt-dlp options" text; an empty list when it is usable. */
    fun extraArgsProblem(text: String): List<String> =
        through("extraArgsProblem", listOf(text), { refExtraArgsProblem(text) }, asTexts)

    /** The user's extra yt-dlp flags as [name, value, name, value, …]. */
    fun extraOptions(text: String): List<String> =
        through("extraOptions", listOf(text), { refExtraOptions(text) }, asTexts)

    /** File name pattern chosen in Settings. */
    fun nameTemplate(kind: Int): String = through("nameTemplate", listOf(kind), { refNameTemplate(kind) }, asText)

    // ---- The quality list -------------------------------------------------------------------------

    /** One entry of a format list → [vcodec, acodec, size, premium]; empty when it cannot be downloaded. */
    fun qStream(
        ext: String, vcodec: String, acodec: String, filesize: Long, note: String
    ): List<String> = through(
        "qStream", listOf(ext, vcodec, acodec, filesize, note),
        { refQStream(ext, vcodec, acodec, filesize, note) }, asTexts
    )

    /** The standard heights the given video streams really have. */
    fun qHeights(res: List<Int>): List<Int> = through("qHeights", listOf(res), { refQHeights(res) }, asInts)

    /** Index of the stream a standard height stands for; -1 when the streams have no such height. */
    fun qPick(res: List<Int>, fps: List<Int>, vcodec: List<String>, size: List<Long>, h: Int): Int = through(
        "qPick", listOf(res, fps, vcodec, size, h), { refQPick(res, fps, vcodec, size, h) }, asInt
    )

    /** Size of the audio stream a download takes: M4A when there is one, otherwise the highest bitrate; 0 when the source does not size it. */
    fun qAudioSize(ext: List<String>, tbr: List<Int>, size: List<Long>, protocol: List<String>): Long =
        through("qAudioSize", listOf(ext, tbr, size, protocol), { refQAudioSize(ext, tbr, size, protocol) }, asLong)

    /** Indices of the video streams, best first. */
    fun qOrderVideos(res: List<Int>, fps: List<Int>, tbr: List<Int>): List<Int> =
        through("qOrderVideos", listOf(res, fps, tbr), { refQOrderVideos(res, fps, tbr) }, asInts)

    /** Indices of the audio streams, highest bitrate first. */
    fun qOrderAudios(tbr: List<Int>, size: List<Long>): List<Int> =
        through("qOrderAudios", listOf(tbr, size), { refQOrderAudios(tbr, size) }, asInts)

    /** "H.264", "VP9", "AV1", "AAC", "Opus" … from a codec string such as "avc1.640028". */
    fun qCodecName(c: String): String = through("qCodecName", listOf(c), { refQCodecName(c) }, asText)

    /** "2.6 Mbps" or "128 kbps". */
    fun qBitrate(kbps: Int): String = through("qBitrate", listOf(kbps), { refQBitrate(kbps) }, asText)

    /** "1080p" or "1080p60". */
    fun qResolution(res: Int, fps: Int): String =
        through("qResolution", listOf(res, fps), { refQResolution(res, fps) }, asText)

    /** The format an audio stream is saved in: one of the values yt-dlp's --audio-format accepts. */
    fun qAudioFormat(ext: String, acodec: String): String =
        through("qAudioFormat", listOf(ext, acodec), { refQAudioFormat(ext, acodec) }, asText)

    // ---- YouTube's player API ---------------------------------------------------------------------

    /** The YouTube video id in a link, or "" when it has none. */
    fun metaVideoId(link: String): String = through("metaVideoId", listOf(link), { refMetaVideoId(link) }, asText)

    /** True when the formats list several video heights and at least one audio-only stream. */
    fun metaRich(mime: List<String>, width: List<Int>, height: List<Int>): Boolean =
        through("metaRich", listOf(mime, width, height), { refMetaRich(mime, width, height) }, asFlag)

    /** One YouTube player format in the shape the quality list understands; empty when it is neither video nor audio. */
    fun metaConvert(mime: String, itag: String, width: Int, height: Int, fps: Int, contentLength: String): List<String> = through(
        "metaConvert", listOf(mime, itag, width, height, fps, contentLength),
        { refMetaConvert(mime, itag, width, height, fps, contentLength) }, asTexts
    )
}
