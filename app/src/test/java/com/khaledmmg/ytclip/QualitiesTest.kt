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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QualitiesTest {

    private val formats = JSONArray(
        """
        [
          {"format_id":"sb0","ext":"mhtml","vcodec":"images","acodec":"none","width":160,"height":90,"protocol":"https"},
          {"format_id":"233","ext":"mp4","vcodec":"none","acodec":"none","protocol":"https"},
          {"format_id":"18","ext":"mp4","vcodec":"avc1.42001E","acodec":"mp4a.40.2","width":640,"height":360,"fps":30,"filesize":12000000,"tbr":500.0,"protocol":"https"},
          {"format_id":"137","ext":"mp4","vcodec":"avc1.640028","acodec":"none","width":1920,"height":1080,"fps":30,"filesize":50000000,"tbr":2500.0,"protocol":"https"},
          {"format_id":"299","ext":"mp4","vcodec":"avc1.64002A","acodec":"none","width":1920,"height":1080,"fps":60,"filesize":80000000,"tbr":4000.0,"protocol":"https"},
          {"format_id":"248","ext":"webm","vcodec":"vp09.00.40.08","acodec":"none","width":1920,"height":1080,"fps":30,"filesize":45000000,"tbr":2200.0,"protocol":"https"},
          {"format_id":"313","ext":"mp4","vcodec":"av01.0.09M.08","acodec":"none","width":3840,"height":2160,"fps":30,"filesize":120000000,"tbr":6000.0,"protocol":"https"},
          {"format_id":"96","ext":"mp4","vcodec":"avc1.640028","acodec":"mp4a.40.2","width":1920,"height":1080,"fps":30,"tbr":3000.0,"protocol":"m3u8"},
          {"format_id":"140","ext":"m4a","vcodec":"none","acodec":"mp4a.40.2","filesize":4000000,"tbr":128.0,"protocol":"https"},
          {"format_id":"251","ext":"webm","vcodec":"none","acodec":"opus","filesize":5000000,"tbr":160.0,"protocol":"https"}
        ]
        """.trimIndent()
    )

    private val streams = Qualities.streams(formats, 100)
    private val videos = streams.filter { it.hasVideo }
    private val audios = streams.filter { it.hasAudio && !it.hasVideo }

    @Test
    fun readsEveryStreamThatCanBeDownloaded() {
        // the storyboard and the entry without picture or sound are left out
        assertEquals(listOf("18", "137", "299", "248", "313", "96", "140", "251"), streams.map { it.id })
        assertEquals(true, streams.first { it.id == "18" }.hasAudio)
        assertEquals(false, streams.first { it.id == "137" }.hasAudio)
        assertEquals(true, streams.first { it.id == "96" }.hls)
        assertEquals(false, streams.first { it.id == "137" }.hls)
        assertEquals(0L, Qualities.streams(null, 100).size.toLong())
    }

    @Test
    fun estimatesAnUnknownSizeFromTheBitrate() {
        // 3000 kbit/s for 100 s
        assertEquals(37_500_000L, streams.first { it.id == "96" }.size)
        assertEquals(12_000_000L, streams.first { it.id == "18" }.size)
    }

    @Test
    fun standardHeightsAreTheOnesTheVideoHas() {
        assertEquals(listOf(360, 1080, 2160), Qualities.heights(videos))
        assertEquals(emptyList<Int>(), Qualities.heights(emptyList()))
    }

    @Test
    fun aStandardHeightStandsForThePreferredCodecThenTheFrameRate() {
        assertEquals("299", Qualities.pick(videos, 1080)?.id) // H.264 at 60 fps beats 30 fps
        assertEquals("18", Qualities.pick(videos, 360)?.id)
        assertEquals("313", Qualities.pick(videos, 2160)?.id) // no VP9 at 2160p: the only stream is taken
        assertNull(Qualities.pick(videos, 720))
    }

    @Test
    fun portraitVideosAreJudgedByTheirWidth() {
        val tall = Stream("x", 1080, 1920, 30, "avc1.640028", "none", "mp4", 1L, 1, "https", false)
        assertEquals(1080, tall.res)
        assertEquals(true, Qualities.matches(tall.res, 1080))
    }

    @Test
    fun theBestAudioIsTheLargestM4a() {
        assertEquals(4_000_000L, Qualities.audioSize(audios))
        assertEquals(5_000_000L, Qualities.audioSize(audios.filter { it.ext != "m4a" }))
        assertEquals(0L, Qualities.audioSize(emptyList()))
    }

    @Test
    fun streamsAreListedBestFirst() {
        assertEquals(listOf("313", "299", "96", "137", "248", "18"), Qualities.videosByQuality(videos).map { it.id })
        assertEquals(listOf("251", "140"), Qualities.audiosByQuality(audios).map { it.id })
    }

    @Test
    fun namesCodecsBitratesAndResolutions() {
        assertEquals("H.264", Qualities.codecName("avc1.640028"))
        assertEquals("VP9", Qualities.codecName("vp09.00.40.08"))
        assertEquals("AV1", Qualities.codecName("av01.0.09M.08"))
        assertEquals("AAC", Qualities.codecName("mp4a.40.2"))
        assertEquals("Opus", Qualities.codecName("opus"))
        assertEquals("", Qualities.codecName(""))
        assertEquals("2.6 Mbps", Qualities.bitrate(2600))
        assertEquals("128 kbps", Qualities.bitrate(128))
        assertEquals("1080p60", Qualities.resolution(streams.first { it.id == "299" }))
        assertEquals("1080p", Qualities.resolution(streams.first { it.id == "137" }))
    }

    @Test
    fun anAudioStreamKeepsItsOwnFormat() {
        assertEquals("m4a", Qualities.audioFormat(streams.first { it.id == "140" }))
        assertEquals("opus", Qualities.audioFormat(streams.first { it.id == "251" }))
        // a container yt-dlp has no name for is kept as it is
        val vorbis = Stream("171", 0, 0, 0, "", "vorbis", "webm", 1L, 1, "https", false)
        assertEquals("best", Qualities.audioFormat(vorbis))
    }
}
