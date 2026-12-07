/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.system.Os
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer

/** One download from start to finish: the retry steps, progress, the speed monitor and trimming. */

// =====================  one download  =====================

internal fun DL.expectedBytes(t: DL.Task): Long {
    val f = t.info?.takeIf { it.exists() } ?: return 0L
    val j = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return 0L
    val duration = t.duration.takeIf { it > 0 } ?: j.optDouble("duration", 0.0).toInt()
    val formats = j.optJSONArray("formats") ?: return 0L
    fun size(o: JSONObject): Long {
        val direct = maxOf(o.optLong("filesize", 0L), o.optLong("filesize_approx", 0L))
        return if (direct > 0) direct else (o.optDouble("tbr", 0.0) * 125.0 * duration).toLong()
    }
    val all = (0 until formats.length()).mapNotNull { formats.optJSONObject(it) }
    val audios = all.filter { it.optString("acodec") !in listOf("none", "null", "") && it.optString("vcodec") in listOf("none", "null", "") }
    val audio = audios.filter { it.optString("ext") == "m4a" }.ifEmpty { audios }.maxOfOrNull(::size) ?: 0L
    var total = if (t.o.audio) audio else if (t.o.fid.isNotEmpty()) {
        // one exact stream: its size, plus the audio stream when it carries none itself
        val f = all.firstOrNull { it.optString("format_id") == t.o.fid }
        if (f == null) 0L else size(f) + if (f.optString("acodec") in listOf("none", "null", "")) audio else 0L
    } else {
        val videos = all.filter {
            val vc = it.optString("vcodec")
            val h = minOf(it.optInt("width", 0), it.optInt("height", 0)).takeIf { x -> x > 0 } ?: it.optInt("height", 0)
            vc !in listOf("none", "null", "") && h in (t.o.h * 0.85).toInt()..(t.o.h * 1.15).toInt()
        }
        val preferred = if (t.o.h <= 1080) "avc1" else "vp09"
        val codecVideos = videos.filter { it.optString("vcodec").startsWith(preferred) }.ifEmpty { videos }
        val maxFps = codecVideos.maxOfOrNull { it.optInt("fps", 0) } ?: 0
        val picked = codecVideos.filter { it.optInt("fps", 0) == maxFps }
            .filter { size(it) > 0 }.minByOrNull(::size)
        if (picked == null) 0L else size(picked) + if (picked.optString("acodec") in listOf("none", "null", "")) audio else 0L
    }
    if (t.o.trim) {
        if (duration <= 0) return 0L
        val end = if (t.o.bEnd > 0) t.o.bEnd else duration
        val fraction = ((end - t.o.a).toDouble() / duration).coerceIn(0.0, 1.0)
        total = (total * fraction).toLong()
    }
    return total.coerceAtLeast(0L)
}

/** Bytes really written to disk (allocated blocks, so pre-allocated or sparse files do not fake speed). */
internal fun DL.directoryBytes(dir: File): Long = dir.listFiles().orEmpty().filter { it.isFile }.sumOf { f ->
    runCatching { Os.stat(f.path).st_blocks * 512L }.getOrDefault(f.length())
}

/**
 * Samples the file growth every 500 ms over a sliding 3-second window and smooths the result,
 * so the number moves steadily instead of jumping to zero between bursts.
 * A speed printed by yt-dlp / aria2c is preferred whenever it is fresh (under 4 seconds old).
 */
internal fun DL.startSpeedMonitor(t: DL.Task, expected: Long): Thread = Thread({
    val window = ArrayDeque<Pair<Long, Long>>() // (nanoTime, bytes)
    var smooth = 0.0
    var prev = -1L
    var lastGrowth = System.nanoTime()
    var slowSince = 0L
    while (!Thread.currentThread().isInterrupted && t.st == DL.St.RUNNING) {
        try { Thread.sleep(500) } catch (e: InterruptedException) { break }
        val now = System.nanoTime()
        val bytes = DL.directoryBytes(t.dir)
        window.addLast(now to bytes)
        while (window.size > 2 && now - window.first().first > 3_000_000_000L) window.removeFirst()
        val (t0, b0) = window.first()
        val dt = (now - t0) / 1e9
        if (dt >= 1.0) {
            val rate = (bytes - b0).coerceAtLeast(0L) / dt
            smooth = if (smooth == 0.0) rate else smooth * 0.6 + rate * 0.4
        }
        if (prev >= 0L && bytes > prev) lastGrowth = now
        prev = bytes
        val fresh = System.currentTimeMillis() - t.parsedAt < 4000L
        if (t.post) {
            // cover art / merging write the file, not the network: no download speed is shown there
            t.bps = 0L; t.speed = ""; slowSince = 0L; lastGrowth = now
        } else if (!fresh) {
            val idle = (now - lastGrowth) / 1e9
            t.bps = if (idle > 5.0) 0L else smooth.toLong()
            t.speed = if (t.bps > 0L) fmtSpeed(t.bps) else ""
        }
        // stuck near 0 for 25 s while the connection is fast: restart once with the next player client
        if (!t.post && t.pct < 95f && t.clientIdx < CLIENTS.size - 1) {
            if (t.bps in 1L..150_000L) { if (slowSince == 0L) slowSince = now } else slowSince = 0L
            if (slowSince != 0L && now - slowSince > 25_000_000_000L) {
                slowSince = 0L
                t.clientIdx++
                t.phase = app.getString(R.string.phase_slow_connection)
                YoutubeDL.getInstance().destroyProcessById(t.pid) // the attempt loop starts the next method
            }
        }
        val total = if (t.est > 0L) t.est else expected
        t.eta = if (total > 0L && t.bps > 0L) (total - bytes).coerceAtLeast(0L) / t.bps else -1L
        postChange()
        DL.notifyProgress(t)
    }
}, "ytclip-speed-${t.id}").apply { isDaemon = true; start() }

internal fun DL.cleanAttemptFiles(t: DL.Task) {
    t.dir.listFiles().orEmpty().forEach { runCatching { it.deleteRecursively() } }
}

/** Last-resort stream-copy trim for compatible MP4/M4A media when yt-dlp's FFmpeg cut fails. */
internal fun DL.trimWithoutFfmpeg(t: DL.Task) {
    val requestedEnd = if (t.o.bEnd > 0) t.o.bEnd else t.duration
    val input = t.dir.listFiles().orEmpty().filter { file ->
        file.isFile && file.extension.lowercase() in setOf("mp4", "m4a", "mov", "mkv", "webm")
    }.maxByOrNull { it.length() } ?: error(app.getString(R.string.err_no_media_for_clip))
    val extension = if (t.o.audio) "m4a" else "mp4"
    val output = File(t.dir, "${input.nameWithoutExtension}.trimmed.$extension")
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    var started = false
    var success = false
    try {
        extractor.setDataSource(input.absolutePath)
        val mux = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer = mux
        val outputTracks = IntArray(extractor.trackCount) { -1 }
        var mediaTracks = 0
        var mediaDurationUs = 0L
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if (format.containsKey(MediaFormat.KEY_DURATION)) mediaDurationUs = maxOf(mediaDurationUs, format.getLong(MediaFormat.KEY_DURATION))
            if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                outputTracks[i] = mux.addTrack(format)
                extractor.selectTrack(i)
                mediaTracks++
            }
        }
        if (mediaTracks == 0) error(app.getString(R.string.err_no_tracks))
        val knownEnd = (mediaDurationUs / 1_000_000L).toInt()
        val end = when {
            requestedEnd > t.o.a && knownEnd > 0 -> minOf(requestedEnd, knownEnd)
            requestedEnd > t.o.a -> requestedEnd
            knownEnd > t.o.a -> knownEnd
            else -> error(app.getString(R.string.err_cannot_trim))
        }
        mux.start()
        started = true
        val startUs = t.o.a * 1_000_000L
        val endUs = end * 1_000_000L
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_NEXT_SYNC)
        var buffer = ByteBuffer.allocateDirect(1024 * 1024)
        val info = MediaCodec.BufferInfo()
        var written = 0
        while (true) {
            val sampleTime = extractor.sampleTime
            if (sampleTime < 0L || sampleTime >= endUs) break
            val sourceTrack = extractor.sampleTrackIndex
            if (sampleTime >= startUs && sourceTrack >= 0 && outputTracks[sourceTrack] >= 0) {
                val sampleSize = extractor.sampleSize
                if (sampleSize > Int.MAX_VALUE) error(app.getString(R.string.err_sample_too_large))
                if (sampleSize > buffer.capacity()) buffer = ByteBuffer.allocateDirect(sampleSize.toInt())
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size > 0) {
                    // MediaExtractor.SAMPLE_FLAG_SYNC has the same value as MediaCodec.BUFFER_FLAG_KEY_FRAME;
                    // the other sample flags (encrypted, partial frame) mean something else to the muxer.
                    val flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    info.set(0, size, sampleTime - startUs, flags)
                    mux.writeSampleData(outputTracks[sourceTrack], buffer, info)
                    written++
                }
            }
            if (!extractor.advance()) break
        }
        if (written == 0) error(app.getString(R.string.err_no_samples))
        mux.stop()
        started = false
        success = true
    } finally {
        if (started) runCatching { muxer?.stop() }
        runCatching { muxer?.release() }
        runCatching { extractor.release() }
        if (!success) output.delete()
    }
    input.delete()
}

internal fun DL.runTask(t: DL.Task): DL.Saved {
    if (t.st != DL.St.RUNNING) error("stopped")
    if (t.attempts > 0) DL.cleanAttemptFiles(t)
    val o = t.o
    val infoOk = o.subLang == null // the quick details contain no caption list
    var fidHls = false
    t.info?.takeIf { infoOk }?.let { f ->
        runCatching {
            val j = JSONObject(f.readText())
            j.optString("title").takeIf { it.isNotEmpty() }?.let { t.title = it }
            if (t.duration == 0) t.duration = j.optInt("duration", 0)
            // HLS streams are downloaded by yt-dlp itself: the turbo downloader cannot read them
            if (o.fid.isNotEmpty()) {
                val fs = j.optJSONArray("formats")
                for (i in 0 until (fs?.length() ?: 0)) {
                    val x = fs?.optJSONObject(i) ?: continue
                    if (x.optString("format_id") == o.fid) { fidHls = x.optString("protocol").contains("m3u8"); break }
                }
            }
        }
    }
    val conn = listOf(1, 4, 8)[prefs.getInt("threads", 2).coerceIn(0, 2)]
    val rate = listOf("", "1M", "2M", "5M")[prefs.getInt("speed", 0).coerceIn(0, 3)]
    val codec = if (o.h <= 1080) "h264" else "vp9"
    val embed = prefs.getBoolean("embed", true)
    val fast = prefs.getBoolean("fast", true) && infoOk && DL.cookiesArg() == null
    val turbo = turboOk && prefs.getBoolean("turbo", true)

    // rich = first attempt (quick client, turbo downloader, tags); the retry is plain and safe
    fun build(withInfo: Boolean, rich: Boolean, simple: Boolean = false): YoutubeDLRequest {
        val f = if (simple) null else t.info?.takeIf { withInfo && infoOk && it.exists() }
        // one file per chapter; not used with trimming, video-less downloads, or the compatibility retry
        val split = !simple && !o.trim && !o.skipVideo && prefs.getBoolean("split", false)
        return (if (f != null) YoutubeDLRequest(emptyList<String>()) else YoutubeDLRequest(t.link)).apply {
            if (f != null) addOption("--load-info-json", f.absolutePath)
            addOption("--no-playlist")
            addOption("-N", conn.toString())
            if (rate.isNotEmpty()) addOption("--limit-rate", rate)
            DL.common(this, rich && fast && f == null && !simple && t.clientIdx == 0, client = CLIENTS.getOrNull(t.clientIdx))
            if (rich && turbo && !o.trim && !o.skipVideo && !fidHls) {
                addOption("--downloader", "libaria2c.so") // up to 16 connections per file
                addOption("--downloader-args", "aria2c:--file-allocation=none") // no fake full-size files: real bytes only
            }
            val tag = if (o.audio || o.skipVideo) "" else " (%(height)sP)"
            // a name typed by the user is used as it is; otherwise the pattern chosen in Settings
            val outName = if (o.name.isNotEmpty()) "${o.name}.%(ext)s" else "${DL.nameTemplate()}$tag.%(ext)s"
            addOption("-o", "${t.dir.absolutePath}/$outName")
            if (prefs.getBoolean("restrict", false)) addOption("--restrict-filenames")
            if (prefs.getBoolean("nopart", false)) addOption("--no-part")
            if (!simple) addOption("--concurrent-fragments", FRAGS[prefs.getInt("frag", 2).coerceIn(0, 3)])
            if (split) addOption("--split-chapters")
            if (o.skipVideo) {
                addOption("--skip-download")
            } else if (o.audio) {
                addOption("-f", if (simple) "ba[ext=m4a]/ba/b" else if (o.fid.isNotEmpty()) "${o.fid}/ba/b" else if (o.afmt == "m4a") "ba[ext=m4a]/ba/b" else "ba/b")
                if (!simple) {
                    addOption("-x")
                    addOption("--audio-format", o.afmt)
                    // an exact stream is kept as it is (same codec: only the container is set); otherwise the bitrate asked for
                    if (o.abr.isNotEmpty() && o.fid.isEmpty()) addOption("--audio-quality", o.abr) // e.g. 128K / 320K
                }
            } else {
                if (simple) {
                    addOption("-f", "b[ext=mp4][height<=${o.h}]/b[height<=${o.h}]/b")
                } else if (o.fid.isNotEmpty()) {
                    // the exact stream the user chose; the fallbacks keep the download alive when it is gone
                    addOption("-f", if (o.fidAudio) "${o.fid}/bv*+ba/b" else "${o.fid}+ba[ext=m4a]/${o.fid}+ba/${o.fid}/bv*+ba/b")
                    if (!o.fidAudio) addOption("--merge-output-format", "mp4")
                } else {
                    addOption("-f", "bv*+ba[ext=m4a]/bv*+ba/b")
                    addOption("-S", "res:${o.h},vcodec:$codec,acodec:aac") // res = smallest side (portrait-safe)
                    addOption("--merge-output-format", "mp4")
                }
            }
            if (o.trim && !o.skipVideo && !simple) {
                addOption("--download-sections", "*${o.a}-${if (o.bEnd > 0) o.bEnd.toString() else "inf"}")
                if (o.accurate) addOption("--force-keyframes-at-cuts")
            }
            if (o.subLang != null && !simple) {
                val subExt = if (prefs.getInt("subfmt", 0) == 1) "vtt" else "srt"
                addOption("--write-subs")
                if (prefs.getBoolean("autosub", true)) addOption("--write-auto-subs")
                addOption("--sub-langs", o.subLang)
                addOption("--sub-format", "$subExt/best")
                addOption("--convert-subs", subExt)
                if (o.embedSubs && !o.skipVideo && !o.audio) addOption("--embed-subs")
            }
            if (rich && ffmpegOk && o.thumb && !o.skipVideo) { // cover art goes inside the file; no separate image
                addOption("--embed-thumbnail")
                addOption("--convert-thumbnails", if (prefs.getInt("thumbfmt", 0) == 1) "png" else "jpg")
                // square crop for audio covers: centered, uses the thumbnail's height as the width
                if (o.audio && prefs.getBoolean("cropsq", false))
                    addOption("--postprocessor-args", "ThumbnailsConvertor+ffmpeg_o:-vf crop=ih:ih:(iw-ih)/2:0")
            }
            if (rich && ffmpegOk && embed && !o.skipVideo) {
                addOption("--embed-metadata")
                if (!o.trim && !split) addOption("--embed-chapters")
            }
            val sbCats = prefs.getString("sbcats", SB_DEFAULT).orEmpty()
            if (rich && o.sponsor && !o.trim && !o.skipVideo && sbCats.isNotBlank()) {
                addOption("--sponsorblock-remove", sbCats)
            }
            if (!simple) DL.applyExtraOptions(this) // last, so the user's flags win over the defaults above
        }
    }

    val clipLen = if (!o.trim) 0 else (if (o.bEnd > 0) o.bEnd else t.duration) - o.a
    val onLine: (Float, Long, String) -> Unit = { pct, eta, line ->
        if (line.contains("Destination:")) t.stage++
        val l = line.trimStart()
        // post-processing steps write the file locally, so there is no network speed to show (t.post)
        val step = when {
            l.startsWith("[Merger]") || l.startsWith("[Fixup") -> app.getString(R.string.phase_merging) to true
            l.startsWith("[ExtractAudio]") -> app.getString(R.string.phase_converting_audio) to true
            l.startsWith("[EmbedSubtitle]") || l.startsWith("[SubtitlesConvertor]") -> app.getString(R.string.phase_subtitles) to true
            l.startsWith("[ThumbnailsConvertor]") || l.startsWith("[EmbedThumbnail]") -> app.getString(R.string.phase_cover_art) to true
            l.startsWith("[Metadata]") || l.startsWith("[ModifyChapters]") || l.startsWith("[SponsorBlock]") -> app.getString(R.string.phase_tags) to true
            l.startsWith("[youtube]") -> app.getString(R.string.reading_video_details) to false
            l.startsWith("[info]") -> app.getString(R.string.phase_starting) to false
            else -> t.phase to t.post
        }
        t.phase = step.first
        t.post = step.second
        val tm = ProgressParse.timeRe.find(line)
        val ar = ProgressParse.ariaRe.find(line)
        val frac: Float? = when {
            o.trim && tm != null && clipLen > 0 -> {
                val (hh, mm, ss) = tm.destructured
                (hh.toInt() * 3600 + mm.toInt() * 60 + ss.toInt()) * 100f / clipLen
            }
            ar != null -> ar.groupValues[1].toFloat()
            pct >= 0f -> pct
            else -> null
        }
        if (frac != null) t.pct = frac.coerceIn(0f, 100f)
        t.eta = if (ar != null) ProgressParse.etaSecs(ar.groupValues[3]) else eta
        val sp = if (ar != null) ar.groupValues[2] + "/s" else ProgressParse.speedRe.find(line)?.groupValues?.get(1)
        if (sp != null) { t.speed = sp; t.bps = parseSpeed(sp); t.parsedAt = System.currentTimeMillis() }
        postChange()
        DL.notifyProgress(t)
    }

    val errors = ArrayList<String>()
    val modes = if (o.skipVideo) 2 else 3
    var succeeded = false
    for (attempt in 0 until modes) {
        if (t.st != DL.St.RUNNING) error("stopped")
        if (attempt > 0) DL.cleanAttemptFiles(t)
        t.stage = 0
        t.pct = -1f
        t.bps = 0L
        t.speed = ""
        t.eta = -1L
        t.post = false
        t.phase = when (attempt) {
            0 -> app.getString(R.string.phase_starting)
            1 -> app.getString(R.string.phase_retrying)
            else -> app.getString(R.string.phase_compatibility)
        }
        postChange()
        val monitor = DL.startSpeedMonitor(t, DL.expectedBytes(t))
        try {
            YoutubeDL.getInstance().execute(build(attempt == 0, attempt == 0, simple = attempt >= 2), t.pid, onLine)
            if (attempt >= 2 && o.trim && !o.skipVideo) {
                t.phase = app.getString(R.string.phase_cutting)
                t.pct = 100f
                postChange()
                DL.trimWithoutFfmpeg(t)
            }
            if (attempt >= 2 && o.subLang != null && !o.skipVideo) t.note = app.getString(R.string.note_no_subtitles)
            if (attempt >= 2 && o.audio && o.afmt != "m4a") t.note = app.getString(R.string.note_source_audio)
            succeeded = true
            break
        } catch (e: Exception) {
            if (t.gone || t.st != DL.St.RUNNING || t.pid in killed) throw e
            errors += app.getString(R.string.err_attempt, (attempt + 1).toString(), (e.message ?: e.toString()).takeLast(2200))
        } finally {
            monitor.interrupt()
            runCatching { monitor.join(1200) }
        }
    }
    if (!succeeded) throw IllegalStateException(errors.joinToString("\n\n").takeLast(6000))
    return DL.save(t)
}
