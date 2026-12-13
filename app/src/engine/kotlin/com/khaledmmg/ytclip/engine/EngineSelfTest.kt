/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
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

/**
 * The engine checks itself where it runs. At every start the app asks the native library and the
 * Kotlin reference the same questions, with the same inputs, and compares the answers; Settings >
 * About > Rust engine shows what it found. `EngineParityTest` does the same on the development
 * machine with ten times as many inputs.
 *
 * The library is called directly, not through [Engine], so that a wrong answer is not hidden by the
 * fallback. Nothing here throws: a call that fails counts as a difference.
 */
object EngineSelfTest {

    /** One call: the function, its arguments, and the answer of the Kotlin reference for them. */
    class Case(val fn: String, val args: List<Any?>, val want: () -> Any?)

    /**
     * What the last [run] found: whether the native library answered at all, how many cases it was
     * asked, and how many answers differ from the Kotlin reference ([details] describes the first few).
     */
    class Report(val native: Boolean, val cases: Int, val mismatches: Int, val details: List<String>)

    /** The result of the last [run], or null while it has not run in this process. */
    @Volatile
    var result: Report? = null
        private set

    /** Calls the app answered from Kotlin since the process started, because the library failed. */
    val fallbacks: Int get() = EngineNative.failures.get()

    /** The questions asked: everyday inputs and edge cases for every one of the 32 functions. */
    val cases: List<Case> by lazy { build() }

    /** Asks the native library every case and compares its answers with the Kotlin reference. */
    fun run(): Report {
        val transport = EngineNative.transport
        var mismatches = 0
        val details = ArrayList<String>()
        if (transport != null) {
            for (case in cases) {
                val problem = ask(transport, case)
                if (problem != null) {
                    mismatches++
                    if (details.size < 5) details += problem
                }
            }
        }
        val report = Report(transport != null, if (transport == null) 0 else cases.size, mismatches, details)
        result = report
        return report
    }

    /** What is wrong with the library's answer for [case], or null when it is the reference's answer. */
    private fun ask(transport: (String, String) -> String, case: Case): String? = try {
        val request = EngineJson.array(case.args)
        val want = case.want()
        val got = if (request == null) null else EngineJson.ok(transport(case.fn, request))
        if (request != null && same(got, want)) null else "${case.fn}${case.args}: Rust $got, Kotlin $want"
    } catch (e: Throwable) {
        "${case.fn}${case.args}: ${e.javaClass.simpleName}: ${e.message}"
    }

    /**
     * True when the library's answer means the same as the reference's. JSON has one kind of number,
     * so a whole number comes back as a Long whatever the Kotlin type of the answer is.
     */
    private fun same(got: Any?, want: Any?): Boolean = when (want) {
        is Int -> got is Number && got.toInt() == want
        is Long -> got is Number && got.toLong() == want
        is List<*> -> got is List<*> && got.size == want.size && want.indices.all { same(got[it], want[it]) }
        else -> got == want
    }

    private fun build(): List<Case> {
        val out = ArrayList<Case>()
        fun add(fn: String, args: List<Any?>, want: () -> Any?) { out += Case(fn, args, want) }

        // ---- Text and numbers ---------------------------------------------------------------------
        for (v in listOf(0, 1, 9, 59, 60, 61, 62, 3599, 3600, 3661, 86399, 86400, 359999, -1, -61, Int.MAX_VALUE, Int.MIN_VALUE)) {
            add("fmt", listOf(v)) { refFmt(v) }
        }
        for (b in listOf(
            0L, 1L, 512L, 1023L, 1024L, 1048575L, 1048576L, 52428800L, 1073741823L, 1073741824L, 1288490188L,
            1099511627776L, 999999999999L, 1L shl 53, -1L, -1048576L, Long.MAX_VALUE, Long.MIN_VALUE
        )) {
            add("fmtSize", listOf(b)) { refFmtSize(b) }
        }
        for (b in listOf(0L, 1L, 12L, 1023L, 1024L, 1536L, 1048575L, 1048576L, 2411724L, -1L, Long.MAX_VALUE, Long.MIN_VALUE)) {
            add("fmtSpeed", listOf(b)) { refFmtSpeed(b) }
        }
        for (s in listOf(
            "", "2.35MiB/s", "512KiB/s", "1.2MB/s", "12B/s", "1.5 GiB/s", "at  2.35MiB/s", "0B/s", "1,024KiB/s", "abc",
            "1.2.3MiB", "  3.5mb/s  ", "999999999999999999999TiB/s", "1e3KiB/s", "5K", "1TiB", "0.5GiB"
        )) {
            add("parseSpeed", listOf(s)) { refParseSpeed(s) }
        }
        for (t in listOf(
            "", "no link here", "https://youtu.be/dQw4w9WgXcQ", "watch this http://example.com/a?b=c now", "ftp://example.com",
            "text https://a.com/x\nhttps://b.com/y", "https://example.com/\u0645\u0644\u0641", "HTTPS://EXAMPLE.COM",
            "ahttps://x.com", "https://\u4F8B\u3048.jp/\u89C6\u9891", "  https://example.com  "
        )) {
            add("extractUrl", listOf(t)) { refExtractUrl(t) }
            add("allUrls", listOf(t)) { refAllUrls(t) }
        }
        for (t in listOf(
            "https://a.com https://b.com", "https://a.com https://a.com https://b.com", "x https://a.com,https://b.com",
            "http://a.com\nhttp://b.com\t http://a.com", "https://a.com/a\u00A0https://b.com"
        )) {
            add("allUrls", listOf(t)) { refAllUrls(t) }
        }
        for (link in listOf(
            "https://www.youtube.com/watch?v=x", "m.youtube.com", "youtu.be/dQw4w9WgXcQ", "https://wwwx", "https://m.x",
            "example.co.uk", "1.2.3.4", "https://a..b", "", "not a url", "https://user:pw@host.com:8080/p",
            "HTTPS://WWW.YouTube.COM/", "https://[::1]:8080/", "https://\u4F8B\u3048.jp", " https://www.youtube.com/ ",
            "https://a.b-", "https://-a.b", "https://a_b", "https://a%20b"
        )) {
            add("siteOf", listOf(link)) { refSiteOf(link) }
        }
        for (s in listOf(
            "", "  --a b  c  ", "--a \"b c\" d", "--a 'b c' d", "\"unterminated", "'", "a\tb\nc", "--x=\"a b\"", "  ",
            "\u00A0a", "--a \"\" b", "a  \"b\"  'c'  d"
        )) {
            add("splitArgs", listOf(s)) { refSplitArgs(s) }
        }
        for (link in listOf(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "https://youtu.be/dQw4w9WgXcQ", "https://www.youtube.com/shorts/dQw4w9WgXcQ",
            "https://www.youtube.com/embed/dQw4w9WgXcQ", "https://www.youtube.com/live/dQw4w9WgXcQ", "https://example.com/a#frag",
            "https://example.com/a/", "  ", "dQw4w9WgXcQ", "https://www.youtube.com/watch?v=short",
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=1", "https://www.youtube.com/watch?v=dQw4w9WgXcQ#t=1"
        )) {
            add("videoKey", listOf(link)) { refVideoKey(link) }
        }
        for (s in listOf(
            "", "a/b\\c:d*e?f\"g<h>i|j%k", "  many   spaces  ", "name\twith\ncontrol\u0000chars", "\u0645\u0644\u0641 \u0641\u064A\u062F\u064A\u0648",
            "trailing spaces   ", "emoji \uD83D\uDE00\uD83D\uDE00", "%(title)s", "a".repeat(120) + " ", "a".repeat(130),
            "x".repeat(119) + "\uD83D\uDE00", "x".repeat(118) + "\uD83D\uDE00", "x".repeat(119) + "\uD83D\uDE00y", "\uD83D\uDE00 " + "y".repeat(119),
            "a".repeat(119) + "\uD83D\uDE00".repeat(3), " \u2003x\u3000"
        )) {
            add("cleanFileName", listOf(s)) { refCleanFileName(s) }
        }
        for (s in listOf("", "\"", "a\"b", "\"\"", "a", "\u00E9\"", "\uD83D\uDE00\"", "\"\"\"", "\u0000\"", "\u0645\u0644\u0641")) {
            add("csvCell", listOf(s)) { refCsvCell(s) }
        }

        // ---- Progress lines -----------------------------------------------------------------------
        for (line in listOf(
            "frame=  100 fps=25 q=28.0 size=  512kB time=00:01:23.45 bitrate= 251.4kbits/s speed=1.02x", "time=00:00:00.00",
            "time=1:2:3", "no time", "time=99:59:59", "time=00:00:00", "time=abc", "time= 00:01:00", "xtime=00:01:00x",
            "time=00:00:00:00", "time=99999999999999999999:00:00"
        )) {
            add("ffmpegTime", listOf(line)) { refFfmpegTime(line) }
        }
        for (line in listOf(
            "[download]  45.2% of 10.00MiB at  2.35MiB/s ETA 00:02", "at 512KiB/s", "at 1.2 MB/s", "at 12B/s", "no speed",
            "at  2.35MiB/s ETA", "at 1.2MB/s", "AT 1.2MB/s", "at 100KiB/s\r", "at 5.5MiB/s", "at  0.00B/s"
        )) {
            add("ytDlpSpeed", listOf(line)) { refYtDlpSpeed(line) }
        }
        for (line in listOf(
            "[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB ETA:4s]", "[#a1b2c3 4.5MiB/10MiB(45%) CN:4 DL:1.2MiB]", "not aria",
            "[#x 0B/0B(0%) CN:1 DL:0B ETA:0s]", "[#x 1.0GiB/2.0GiB(50%) CN:16 DL:20.5MiB ETA:1m30s]",
            "[#x 1B/2B(50%) CN:1 DL:1B ETA:4s] trailing", "[#x 1B/2B(50%) CN:1 DL:1B ETA:4 s]", "[#x 1B/2B(50%) CN:1 DL:1B ETA:]"
        )) {
            add("aria2cLine", listOf(line)) { refAria2cLine(line) }
        }
        add("etaSecs", listOf(null)) { refEtaSecs(null) }
        for (s in listOf("", "1h2m3s", "45s", "2m", "00:03:20", "ETA 1h", "  ", "1h 30m", "abc", "99999999999999999999h", "1H2M", "3s3s")) {
            add("etaSecs", listOf(s)) { refEtaSecs(s) }
        }

        // ---- Extra yt-dlp options -----------------------------------------------------------------
        add("blockedFlags", emptyList()) { refBlockedFlags() }
        for (text in listOf(
            "", "--sleep-interval 2", "-o out.mp4", "--output=out.mp4", "-o a --exec b", "value", "--a b c", "--a=b c", "--a",
            "-f best", "--print x", "--a \"b c\" d", "  --x  ", "--cookies-from-browser chrome", "--x y --y z", "-o", "--a -o b"
        )) {
            add("extraArgsProblem", listOf(text)) { refExtraArgsProblem(text) }
            add("extraOptions", listOf(text)) { refExtraOptions(text) }
        }
        for (text in listOf("--x=y", "--x", "value --x", "--a --b", "--exec x --y", "-f best -x", "--a \"b c\"", "--dump-json")) {
            add("extraOptions", listOf(text)) { refExtraOptions(text) }
        }
        for (k in listOf(-1, 0, 1, 2, 3, 4, 5, 99, Int.MAX_VALUE, Int.MIN_VALUE)) {
            add("nameTemplate", listOf(k)) { refNameTemplate(k) }
        }

        // ---- The quality list ---------------------------------------------------------------------
        fun qStream(ext: String, v: String, a: String, size: Long, approx: Long, tbr: Double, duration: Int, note: String) =
            add("qStream", listOf(ext, v, a, size, approx, tbr, duration, note)) { refQStream(ext, v, a, size, approx, tbr, duration, note) }
        qStream("mp4", "avc1.640028", "mp4a.40.2", 12345678L, 0L, 0.0, 0, "")
        qStream("mp4", "avc1.640028", "none", 0L, 0L, 128.0, 60, "")
        qStream("mp4", "none", "mp4a.40.2", -1L, 5000L, 0.0, 0, "")
        qStream("mhtml", "images", "none", 1L, 1L, 1.0, 1, "")
        qStream("mp4", "images", "none", 1L, 1L, 1.0, 1, "")
        qStream("mp4", "none", "none", 1L, 1L, 1.0, 1, "")
        qStream("webm", "vp09.00.40.08", "opus", 0L, 0L, 0.0, 0, "Premium")
        qStream("mp4", "avc1", "null", 10L, 20L, 0.0, 0, "premium")
        qStream("mp4", "avc1", "mp4a", 0L, 0L, Double.NaN, 60, "")
        qStream("mp4", "avc1", "mp4a", 0L, 0L, 1e10, 86400, "")
        qStream("mp4", "avc1", "mp4a", 0L, 0L, Double.POSITIVE_INFINITY, 60, "")
        qStream("mp4", "avc1", "mp4a", 0L, 0L, -1.0, 60, "")
        qStream("mp4", "avc1", "mp4a", Long.MAX_VALUE, 0L, 0.0, 0, "")
        qStream("", "avc1", "mp4a", 1L, 1L, 1.0, 1, "")
        qStream("mp4", "avc1", "mp4a", 0L, 0L, 128.5, 3600, "Premium 1080p")
        for (res in listOf(
            emptyList(), listOf(1080), listOf(1080, 720, 360), listOf(1000), listOf(900), listOf(144, 240, 480, 720, 1080, 1440, 2160),
            listOf(0, -1), listOf(2161), listOf(2160), listOf(1242, 918), listOf(123, 244)
        )) {
            add("qHeights", listOf(res)) { refQHeights(res) }
        }
        fun qPick(res: List<Int>, fps: List<Int>, vcodec: List<String>, size: List<Long>, h: Int) =
            add("qPick", listOf(res, fps, vcodec, size, h)) { refQPick(res, fps, vcodec, size, h) }
        qPick(listOf(1080, 1080), listOf(30, 60), listOf("avc1", "avc1"), listOf(100L, 50L), 1080)
        qPick(listOf(1080, 1080), listOf(60, 60), listOf("avc1", "vp09"), listOf(100L, 50L), 1080)
        qPick(listOf(1080, 1080), listOf(60, 60), listOf("vp09", "avc1"), listOf(100L, 50L), 1080)
        qPick(listOf(2160, 2160), listOf(30, 60), listOf("avc1", "vp09"), listOf(100L, 50L), 2160)
        qPick(listOf(1080), listOf(30), listOf("avc1"), listOf(0L), 1080)
        qPick(emptyList(), emptyList(), emptyList(), emptyList(), 1080)
        qPick(listOf(720), listOf(30), listOf("avc1"), listOf(1L), 1080)
        qPick(listOf(1080, 1080, 1080), listOf(60, 60, 30), listOf("vp09", "avc1", "avc1"), listOf(100L, 100L, 50L), 1080)
        qPick(listOf(1000, 1100), listOf(30, 30), listOf("avc1", "avc1"), listOf(10L, 5L), 1080)
        qPick(listOf(1080, 1080), listOf(30, 60), listOf("avc1", "avc1"), listOf(0L, 0L), 1080)
        qPick(listOf(1080, 720), listOf(30), listOf("avc1", "avc1"), listOf(10L, 5L), 1080)
        for (ext in listOf(emptyList(), listOf("m4a"), listOf("webm"), listOf("webm", "m4a"), listOf("m4a", "webm"), listOf("webm", "ogg"), listOf("m4a", "m4a"))) {
            for (size in listOf(emptyList(), listOf(10L), listOf(20L, 10L), listOf(10L, 20L))) {
                add("qAudioSize", listOf(ext, size)) { refQAudioSize(ext, size) }
            }
        }
        add("qAudioSize", listOf(listOf("webm", "ogg"), listOf(20L, 30L))) { refQAudioSize(listOf("webm", "ogg"), listOf(20L, 30L)) }
        add("qAudioSize", listOf(listOf("m4a", "m4a"), listOf(10L, 25L))) { refQAudioSize(listOf("m4a", "m4a"), listOf(10L, 25L)) }
        add("qAudioSize", listOf(listOf("m4a"), listOf(0L))) { refQAudioSize(listOf("m4a"), listOf(0L)) }
        add("qAudioSize", listOf(listOf("m4a", "webm"), listOf(5L))) { refQAudioSize(listOf("m4a", "webm"), listOf(5L)) }
        for (res in listOf(listOf(1080, 720), listOf(720, 1080), listOf(1080, 1080), listOf(360, 1080, 720), listOf(0, -1))) {
            for (fps in listOf(listOf(30, 60), listOf(60, 30), listOf(30, 30))) {
                for (tbr in listOf(listOf(100, 200), listOf(200, 100), listOf(100, 100))) {
                    add("qOrderVideos", listOf(res, fps, tbr)) { refQOrderVideos(res, fps, tbr) }
                }
            }
        }
        add("qOrderVideos", listOf(emptyList<Int>(), emptyList<Int>(), emptyList<Int>())) { refQOrderVideos(emptyList(), emptyList(), emptyList()) }
        add("qOrderVideos", listOf(listOf(1080, 720), listOf(30), listOf(100))) { refQOrderVideos(listOf(1080, 720), listOf(30), listOf(100)) }
        add("qOrderVideos", listOf(listOf(1080, 720, 480), listOf(30, 60), listOf(100, 200, 300))) { refQOrderVideos(listOf(1080, 720, 480), listOf(30, 60), listOf(100, 200, 300)) }
        for (tbr in listOf(listOf(128, 160), listOf(160, 160), listOf(160, 128), listOf(128), listOf(128, 160, 96))) {
            for (size in listOf(listOf(10L, 20L), listOf(20L, 10L), listOf(5L), listOf(1L, 2L, 3L))) {
                add("qOrderAudios", listOf(tbr, size)) { refQOrderAudios(tbr, size) }
            }
        }
        add("qOrderAudios", listOf(emptyList<Int>(), emptyList<Long>())) { refQOrderAudios(emptyList(), emptyList()) }
        add("qOrderAudios", listOf(listOf(160, 128), listOf(0L, 0L))) { refQOrderAudios(listOf(160, 128), listOf(0L, 0L)) }
        for (c in listOf(
            "", "avc1.640028", "h264", "vp09.00.40.08", "vp9", "av01.0.05M.08", "hev1.1.6.L93", "hvc1", "mp4a.40.2", "aac", "opus",
            "none", "unknown.thing", "AVC1", "theora", "vorbis", ".", "vP9"
        )) {
            add("qCodecName", listOf(c)) { refQCodecName(c) }
        }
        for (k in listOf(0, 1, 128, 999, 1000, 1234, 2600, 999999, -1, Int.MAX_VALUE, Int.MIN_VALUE)) {
            add("qBitrate", listOf(k)) { refQBitrate(k) }
        }
        for (res in listOf(0, 720, 1080, 2160, -1, Int.MAX_VALUE, Int.MIN_VALUE)) {
            for (fps in listOf(0, 30, 31, 60, -1)) {
                add("qResolution", listOf(res, fps)) { refQResolution(res, fps) }
            }
        }
        for (ext in listOf("m4a", "webm", "aac", "mp3", "flac", "wav", "ogg", "alac", "", "WEBM")) {
            for (acodec in listOf("mp4a.40.2", "opus", "vp9", "")) {
                add("qAudioFormat", listOf(ext, acodec)) { refQAudioFormat(ext, acodec) }
            }
        }
        for (pair in listOf("ogg" to "vorbis", "WEBM" to "OPUS", "alac" to "alac", "wav" to "", "aac" to "aac", "flac" to "flac", "webm" to "vorbis")) {
            add("qAudioFormat", listOf(pair.first, pair.second)) { refQAudioFormat(pair.first, pair.second) }
        }

        // ---- YouTube's player API -----------------------------------------------------------------
        for (link in listOf(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "https://youtu.be/dQw4w9WgXcQ?t=1", "https://www.youtube.com/shorts/dQw4w9WgXcQ",
            "https://www.youtube.com/embed/dQw4w9WgXcQ", "https://www.youtube.com/live/dQw4w9WgXcQ", "https://example.com", "",
            "v=dQw4w9WgXcQ", "v=short", "https://m.youtube.com/watch?v=dQw4w9WgXcQ&list=PL1"
        )) {
            add("metaVideoId", listOf(link)) { refMetaVideoId(link) }
        }
        fun metaRich(mime: List<String>, width: List<Int>, height: List<Int>) =
            add("metaRich", listOf(mime, width, height)) { refMetaRich(mime, width, height) }
        metaRich(listOf("video/mp4", "video/webm", "audio/mp4"), listOf(1920, 1280, 0), listOf(1080, 720, 0))
        metaRich(listOf("video/mp4", "video/webm", "video/mp4", "audio/mp4"), listOf(1920, 1280, 640, 0), listOf(1080, 720, 360, 0))
        metaRich(listOf("video/mp4", "video/webm", "video/mp4"), listOf(1920, 1280, 640), listOf(1080, 720, 360))
        metaRich(listOf("audio/mp4"), listOf(0), listOf(0))
        metaRich(emptyList(), emptyList(), emptyList())
        metaRich(listOf("video/mp4; codecs=\"avc1\"", "video/webm", "video/mp4", "audio/mp4"), listOf(1920, 1280, 640, 0), listOf(1080, 720, 360, 0))
        metaRich(listOf("video/mp4", "video/webm", "video/mp4", "audio/mp4"), listOf(0, 0, 0, 0), listOf(1080, 720, 360, 0))
        metaRich(listOf("video/mp4", "video/webm", "video/mp4", "audio/mp4"), listOf(1920, 1280), listOf(1080, 720))
        metaRich(listOf("video/mp4", "video/mp4", "video/mp4", "audio/mp4"), listOf(1920, 1920, 1920, 0), listOf(1080, 1080, 1080, 0))
        metaRich(listOf("video/mp4", "video/webm", "video/mp4", "audio/mp4"), listOf(1080, 720, 360, 0), listOf(1920, 1280, 640, 0))
        metaRich(listOf("video/mp4", "video/webm", "video/mp4", "audio/mp4"), listOf(-1, -1, -1, 0), listOf(1080, 720, 360, 0))
        fun metaConvert(mime: String, itag: String, width: Int, height: Int, fps: Int, length: String) =
            add("metaConvert", listOf(mime, itag, width, height, fps, length)) { refMetaConvert(mime, itag, width, height, fps, length) }
        metaConvert("video/mp4; codecs=\"avc1.640028, mp4a.40.2\"", "18", 640, 360, 30, "12345")
        metaConvert("audio/mp4; codecs=\"mp4a.40.2\"", "140", 0, 0, 0, "987654")
        metaConvert("audio/webm; codecs=\"opus\"", "251", 0, 0, 0, "")
        metaConvert("video/webm; codecs=\"vp09.00.40.08\"", "247", 1280, 720, 60, "abc")
        metaConvert("video/mp4", "22", 1280, 720, 30, "100")
        metaConvert("audio/mp4", "140", 0, 0, 0, "5")
        metaConvert("text/vtt", "1", 0, 0, 0, "")
        metaConvert("", "1", 0, 0, 0, "")
        metaConvert("video/mp4; codecs=\"avc1.640028, mp4a.40.2\"", "18", -1, -2, -3, "-5")
        metaConvert("video/mp4; codecs=\"avc1, vp9\"", "1", 1, 2, 3, "4")
        metaConvert("video/mp4; codecs=\"\"", "1", 1, 2, 3, "4")
        metaConvert(" video/mp4 ; codecs=\"avc1\" ", "1", 1, 2, 3, "4")
        metaConvert("audio/mp4; codecs=\"mp4a.40.2\"", "140", 0, 0, 0, "99999999999999999999")
        return out
    }
}
