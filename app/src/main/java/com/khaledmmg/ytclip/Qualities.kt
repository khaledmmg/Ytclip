/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import org.json.JSONArray
import org.json.JSONObject

/** One stream a video offers, as read from yt-dlp's format list (or from the player API's list). */
internal data class Stream(
    val id: String, val w: Int, val h: Int, val fps: Int, val vcodec: String, val acodec: String, val ext: String,
    val size: Long, val tbr: Int, val protocol: String, val premium: Boolean
) {
    val hasVideo get() = vcodec.isNotEmpty()
    val hasAudio get() = acodec.isNotEmpty()

    /** Smallest side: a portrait video is judged by its width. */
    val res get() = if (w > 0 && h > 0) minOf(w, h) else h
    val hls get() = protocol.contains("m3u8")
}

/**
 * The rules behind the quality list: which streams a video has, which one a standard height stands for,
 * and how they are named. Pure data and functions, so they can be unit-tested.
 */
internal object Qualities {
    /** The heights the "Recommended" list offers when a video has them. */
    val STD = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160)

    private fun codec(raw: String): String = raw.takeUnless { it == "none" || it == "null" }.orEmpty()

    /**
     * Reads the format list. Entries that cannot be downloaded (storyboards, entries without an id, entries
     * that are neither video nor audio) are left out. Sizes that the source does not know are estimated
     * from the bitrate and the length.
     */
    fun streams(formats: JSONArray?, duration: Int): List<Stream> {
        if (formats == null) return emptyList()
        val out = ArrayList<Stream>()
        for (i in 0 until formats.length()) {
            val o = formats.optJSONObject(i) ?: continue
            val id = o.optString("format_id").ifEmpty { o.optString("itag") }
            if (id.isEmpty()) continue
            val ext = o.optString("ext")
            val vcodec = codec(o.optString("vcodec"))
            val acodec = codec(o.optString("acodec"))
            if (ext == "mhtml" || vcodec == "images") continue
            if (vcodec.isEmpty() && acodec.isEmpty()) continue
            var size = o.optLong("filesize", 0L)
            if (size <= 0) size = o.optLong("filesize_approx", 0L)
            val tbr = o.optDouble("tbr", 0.0)
            if (size <= 0 && tbr > 0 && duration > 0) size = (tbr * 125.0 * duration).toLong()
            out += Stream(
                id, o.optInt("width", 0), o.optInt("height", 0), o.optInt("fps", 0), vcodec, acodec, ext,
                size, tbr.toInt(), o.optString("protocol"), o.optString("format_note").contains("Premium", ignoreCase = true)
            )
        }
        return out
    }

    /** True when [res] is the height [h] (a 15 % window covers the odd sizes some videos use). */
    fun matches(res: Int, h: Int): Boolean = res >= h * 0.85 && res <= h * 1.15

    /** The standard heights the given video streams really have. */
    fun heights(videos: List<Stream>): List<Int> = STD.filter { h -> videos.any { matches(it.res, h) } }

    /**
     * The stream a standard height stands for: the preferred codec (H.264 up to 1080p, VP9 above), then the
     * highest frame rate, then the smallest file. This is the choice the downloader makes for that height.
     */
    fun pick(videos: List<Stream>, h: Int): Stream? {
        val cand = videos.filter { matches(it.res, h) }
        if (cand.isEmpty()) return null
        val pref = if (h <= 1080) "avc1" else "vp09"
        val byCodec = cand.filter { it.vcodec.startsWith(pref) }.ifEmpty { cand }
        val top = byCodec.maxOf { it.fps }
        val group = byCodec.filter { it.fps == top }
        return group.filter { it.size > 0 }.minByOrNull { it.size } ?: group.firstOrNull()
    }

    /** Size of the best audio stream: M4A when there is one, otherwise the largest. */
    fun audioSize(audios: List<Stream>): Long =
        (audios.filter { it.ext == "m4a" }.ifEmpty { audios }).maxOfOrNull { it.size } ?: 0L

    /** The video streams, best first. */
    fun videosByQuality(videos: List<Stream>): List<Stream> =
        videos.sortedWith(compareByDescending<Stream> { it.res }.thenByDescending { it.fps }.thenByDescending { it.tbr })

    /** The audio streams, highest bitrate first. */
    fun audiosByQuality(audios: List<Stream>): List<Stream> =
        audios.sortedWith(compareByDescending<Stream> { it.tbr }.thenByDescending { it.size })

    /** "H.264", "VP9", "AV1", "AAC", "Opus" … from a codec string such as "avc1.640028". */
    fun codecName(c: String): String = when {
        c.isEmpty() -> ""
        c.startsWith("avc1") || c.startsWith("h264") -> "H.264"
        c.startsWith("vp09") || c.startsWith("vp9") -> "VP9"
        c.startsWith("av01") -> "AV1"
        c.startsWith("hev1") || c.startsWith("hvc1") -> "H.265"
        c.startsWith("mp4a") || c.startsWith("aac") -> "AAC"
        c.startsWith("opus") -> "Opus"
        else -> c.substringBefore('.').uppercase()
    }

    /** "2.6 Mbps" or "128 kbps". */
    fun bitrate(kbps: Int): String =
        if (kbps >= 1000) "%.1f Mbps".format(kbps / 1000.0) else "$kbps kbps"

    /** "1080p" or "1080p60". */
    fun resolution(s: Stream): String = s.res.toString() + "p" + (if (s.fps > 30) s.fps.toString() else "")

    /**
     * The format an audio stream is saved in: one of the values yt-dlp's --audio-format accepts. A container it
     * does not know (WebM, Ogg) is kept as it is ("best"), never passed on as a name it would refuse.
     */
    fun audioFormat(s: Stream): String = when {
        s.ext == "m4a" -> "m4a"
        s.acodec.startsWith("opus") -> "opus"
        s.ext in setOf("aac", "alac", "flac", "mp3", "vorbis", "wav") -> s.ext
        else -> "best"
    }
}
