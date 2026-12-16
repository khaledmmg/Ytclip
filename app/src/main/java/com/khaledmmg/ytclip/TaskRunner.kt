/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException

/**
 * One download from start to finish. The core says what to do next (wait, read the details, run
 * yt-dlp, trim, save) and keeps every rule; what is here carries the step out and tells the result.
 */

// =====================  one download  =====================

internal suspend fun DL.runTask(id: Int) {
    killed.remove("ytclip-task-$id") // a new run of this download: having been stopped before does not count any more
    var retryAfter = 0L
    try {
        withContext(Dispatchers.IO) { DL.steps(id) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // a dropped connection is retried by itself, anything else leaves the download failed
        val r = runCatching {
            Core.obj("task.fail", JSONObject().put("id", id).put("message", e.message ?: JSONObject.NULL).put("text", e.toString()))
        }.getOrNull()
        if (r?.optString("step") == "retry") retryAfter = r.optLong("afterMs")
    } finally {
        runCatching { Core.call("task.finished", JSONObject().put("id", id), settings = false) }
        runCatching { sync() }
        change()
        if (retryAfter > 0L) later(retryAfter) { pump() }
        pump()
    }
}

/** The steps of a download, one after the other, until the core has nothing more to do. */
private suspend fun DL.steps(id: Int) {
    loop@ while (true) {
        val s = Core.obj(
            "task.next",
            JSONObject().put("id", id).put("onWifi", onWifi()).put("metered", metered()).put("ns", System.nanoTime())
        ) ?: break
        sync()
        when (s.optString("step")) {
            "wait" -> {
                change()
                delay(s.optLong("afterMs", 2_000L))
            }
            "info" -> {
                change()
                val job = task(id)?.job
                val f = if (s.optBoolean("needInfo") && job != null) runCatching { job.await() }.getOrNull() else null
                Core.call("task.info", JSONObject().put("id", id).put("path", f?.absolutePath ?: JSONObject.NULL))
                sync()
            }
            "exec" -> {
                postChange()
                if (attempt(id, s.optString("pid")) != "attempt") break@loop
            }
            else -> break@loop // nothing more to do
        }
    }
}

/**
 * One attempt of a download: yt-dlp runs, then the last-resort trim or the saving of the files.
 * "attempt" when another attempt follows; an exception when none is left.
 */
private fun DL.attempt(id: Int, pid: String): String {
    val monitor = DL.monitor(id)
    try {
        val r = Core.obj("task.request", JSONObject().put("id", id).put("cookies", cookiesArg() ?: JSONObject.NULL))
            ?: return "end"
        YoutubeDL.getInstance().execute(DL.request(r), pid) { pct, eta, line -> DL.onLine(id, pct, eta, line) }
        val done = Core.obj("task.executed", JSONObject().put("id", id))
        sync()
        postChange()
        return when (done?.optString("step")) {
            "trim" -> { DL.trim(id); DL.saveToLibrary(id); "end" }
            "save" -> { DL.saveToLibrary(id); "end" }
            else -> "end"
        }
    } catch (e: Exception) {
        val t = runCatching { sync(); task(id) }.getOrNull()
        val wasKilled = t == null || t.gone || t.st != DL.St.RUNNING || pid in DL.killed
        val r = runCatching {
            Core.obj(
                "task.attemptFailed",
                JSONObject().put("id", id).put("killed", wasKilled).put("message", e.message ?: JSONObject.NULL).put("text", e.toString())
            )
        }.getOrNull()
        runCatching { sync() }
        val step = r?.optString("step") ?: ""
        if (step == "fail") {
            val message = r?.optString("message", "") ?: ""
            if (message.isNotEmpty()) throw IllegalStateException(message)
        }
        return if (step == "attempt") "attempt" else "end"
    } finally {
        monitor.interrupt()
        runCatching { monitor.join(1200) }
    }
}

/** One progress line of yt-dlp or aria2c. */
private fun DL.onLine(id: Int, pct: Float, eta: Long, line: String) {
    runCatching {
        val args = JSONObject().put("id", id).put("eta", eta).put("line", line)
        args.put("pct", if (pct.isFinite()) pct.toDouble() else -1.0)
        Core.call("task.line", args, settings = false)
        DL.sync()
        DL.postChange()
        DL.task(id)?.let { DL.notifyProgress(it) }
    }
}

/**
 * Samples the growth of the files every 500 ms while an attempt runs; the core keeps the window,
 * smooths the speed and says when the download stayed too slow for too long (then the process is
 * stopped and the next attempt uses the next player client).
 */
private fun DL.monitor(id: Int): Thread = Thread({
    while (!Thread.currentThread().isInterrupted) {
        try { Thread.sleep(500) } catch (e: InterruptedException) { break }
        val r = runCatching {
            Core.obj("task.monitor", JSONObject().put("id", id).put("ns", System.nanoTime()), settings = false)
        }.getOrNull() ?: break
        if (r.optBoolean("stop")) break
        if (!r.isNull("kill")) YoutubeDL.getInstance().destroyProcessById(r.getString("kill"))
        DL.sync()
        DL.postChange()
        DL.task(id)?.let { DL.notifyProgress(it) }
    }
}, "ytclip-speed-$id").apply { isDaemon = true; start() }

/** Last-resort stream-copy trim for compatible MP4/M4A media when yt-dlp's FFmpeg cut fails. */
private fun DL.trim(id: Int) {
    val plan = Core.obj("task.trimPlan", JSONObject().put("id", id)) ?: return
    val input = File(plan.getString("input"))
    val output = File(plan.getString("output"))
    val startUs = plan.getLong("startUs")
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
        val end = Core.obj("task.trimEnd", JSONObject().put("id", id).put("knownEnd", (mediaDurationUs / 1_000_000L).toInt())) ?: return
        val endUs = end.getLong("endUs")
        mux.start()
        started = true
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
    // the source file is not needed any more: the core deletes it, and the files are saved next
    Core.call("task.trimmed", JSONObject().put("id", id).put("input", input.absolutePath))
}
