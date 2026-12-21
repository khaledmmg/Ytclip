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
import org.json.JSONArray

/**
 * One stream a video offers, as read from yt-dlp's format list (or from the player API's list).
 * [size] is what the source reports for the stream, or 0 when it does not size it.
 */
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
 * how large a download is and how the streams are named. The rules live in the engine ([Engine]); what is
 * left here is carrying the lists of streams over to it and back.
 *
 * A size is exact or unknown. Nothing here estimates one: a stream the source does not size has size 0,
 * and so has every download made of it.
 */
internal object Qualities {

    /**
     * Reads the format list. Entries that cannot be downloaded (storyboards, entries without an id, entries
     * that are neither video nor audio) are left out.
     */
    fun streams(formats: JSONArray?): List<Stream> {
        if (formats == null) return emptyList()
        val out = ArrayList<Stream>()
        for (i in 0 until formats.length()) {
            val o = formats.optJSONObject(i) ?: continue
            val id = o.optString("format_id").ifEmpty { o.optString("itag") }
            if (id.isEmpty()) continue
            val ext = o.optString("ext")
            val tbr = o.optDouble("tbr", 0.0)
            val row = Engine.qStream(ext, o.optString("vcodec"), o.optString("acodec"), o.optLong("filesize", 0L), o.optString("format_note"))
            if (row.isEmpty()) continue
            out += Stream(
                id, o.optInt("width", 0), o.optInt("height", 0), o.optInt("fps", 0), row[0], row[1], ext,
                row[2].toLong(), tbr.toInt(), o.optString("protocol"), row[3].toBoolean()
            )
        }
        return out
    }

    /** True when [res] is the height [h] (a 15 % window covers the odd sizes some videos use). */
    fun matches(res: Int, h: Int): Boolean = res >= h * 0.85 && res <= h * 1.15

    /** The standard heights the given video streams really have. */
    fun heights(videos: List<Stream>): List<Int> = Engine.qHeights(videos.map { it.res })

    /**
     * The stream a standard height stands for: the preferred codec (H.264 up to 1080p, VP9 above), then the
     * highest frame rate, then the smallest file. This is the choice the downloader makes for that height.
     */
    fun pick(videos: List<Stream>, h: Int): Stream? {
        val i = Engine.qPick(videos.map { it.res }, videos.map { it.fps }, videos.map { it.vcodec }, videos.map { it.size }, h)
        return videos.getOrNull(i)
    }

    /** Size of the audio stream a download takes: M4A when there is one, otherwise the highest bitrate; 0 when the source does not size it. */
    fun audioSize(audios: List<Stream>): Long =
        Engine.qAudioSize(audios.map { it.ext }, audios.map { it.tbr }, audios.map { it.size }, audios.map { it.protocol })

    /**
     * The size of the M4A file: the M4A stream as it is. A video without an M4A stream has its sound converted
     * while downloading: the size of the file is not known before that.
     */
    fun m4aSize(audios: List<Stream>): Long = if (audios.any { it.ext == "m4a" }) audioSize(audios) else 0L

    /**
     * The size of a download made of [video] and, when it carries no sound of its own, the best audio stream
     * ([audio] bytes): exact, or 0 when the source does not size one of the two.
     */
    fun downloadSize(video: Stream?, audio: Long): Long = when {
        video == null || video.size <= 0 -> 0L
        video.hasAudio -> video.size
        audio > 0 -> video.size + audio
        else -> 0L
    }

    /**
     * How much a list of streams can be trusted: 0 nothing read yet, 1 a list with too little in it,
     * 2 several heights and sound.
     */
    fun rankOf(all: List<Stream>): Int {
        if (all.isEmpty()) return 0
        val videos = all.filter { it.hasVideo }
        val audios = all.filter { it.hasAudio && !it.hasVideo }
        return if (audios.isNotEmpty() && videos.map { it.res }.distinct().size >= 3) 2 else 1
    }

    /**
     * Whether a list that was just read replaces the one on screen ([shownRank], with [shownKnown] rows
     * sized): it holds more of the video, or as much with more sizes known. A list that is not better is
     * left alone, so a late answer never takes the sheet back to an emptier list, and never replaces
     * sizes with "?"; while nothing is read yet every list is shown.
     */
    fun takesOver(rank: Int, known: Int, shownRank: Int, shownKnown: Int): Boolean =
        rank > shownRank || (rank == shownRank && (rank == 0 || known > shownKnown))

    /** The video streams, best first. */
    fun videosByQuality(videos: List<Stream>): List<Stream> =
        Engine.qOrderVideos(videos.map { it.res }, videos.map { it.fps }, videos.map { it.tbr }).map { videos[it] }

    /** The audio streams, highest bitrate first. */
    fun audiosByQuality(audios: List<Stream>): List<Stream> =
        Engine.qOrderAudios(audios.map { it.tbr }, audios.map { it.size }).map { audios[it] }

    /** "H.264", "VP9", "AV1", "AAC", "Opus" … from a codec string such as "avc1.640028". */
    fun codecName(c: String): String = Engine.qCodecName(c)

    /** "2.6 Mbps" or "128 kbps". */
    fun bitrate(kbps: Int): String = Engine.qBitrate(kbps).let { if ('.' in it) it.inLocale() else it }

    /** "1080p" or "1080p60". */
    fun resolution(s: Stream): String = Engine.qResolution(s.res, s.fps)

    /**
     * The format an audio stream is saved in: one of the values yt-dlp's --audio-format accepts. A container it
     * does not know (WebM, Ogg) is kept as it is ("best"), never passed on as a name it would refuse.
     */
    fun audioFormat(s: Stream): String = Engine.qAudioFormat(s.ext, s.acodec)
}
