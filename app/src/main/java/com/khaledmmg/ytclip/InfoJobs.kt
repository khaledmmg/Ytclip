/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.json.JSONObject
import java.io.File

/** Reading video details (cached and shared between the sheet and the download) and listing playlists. */

internal fun DL.jobFor(map: LinkedHashMap<String, DL.InfoJob>, link: String, prefix: String, work: (String) -> File): Deferred<File> =
    synchronized(map) {
        val old = map[link]
        if (old != null && System.currentTimeMillis() - old.ts < 3 * 3600_000L) {
            old.job
        } else {
            while (map.size >= 4) {
                val k = map.keys.first()
                map.remove(k)?.let { if (!it.job.isCompleted) { destroy(it.pid); it.job.cancel() } }
            }
            val pid = "$prefix-${link.hashCode()}"
            val job = scope.async(Dispatchers.IO) {
                try {
                    work(pid)
                } catch (e: Exception) {
                    synchronized(map) { map.remove(link) }
                    throw e
                }
            }
            map[link] = DL.InfoJob(job, System.currentTimeMillis(), pid)
            job
        }
    }

internal fun DL.extract(link: String, pid: String, fast: Boolean): File {
    fun go(f: Boolean): String {
        val r = YoutubeDLRequest(link).apply {
            addOption("--dump-single-json")
            addOption("--no-playlist")
            addOption("--no-warnings")
            DL.common(this, f, true)
        }
        return YoutubeDL.getInstance().execute(r, pid) { _, _, _ -> }.out
    }
    val out = try {
        go(fast)
    } catch (e: Exception) {
        if (fast && pid !in killed) go(false) else throw e
    }
    val json = out.lines().lastOrNull { it.trimStart().startsWith("{") } ?: error(app.getString(R.string.err_no_details))
    return File(app.cacheDir, "info-${System.currentTimeMillis()}.json").apply { writeText(json) }
}

// =====================  playlists  =====================

/** Lists a playlist quickly (titles only, no per-video reading). */
internal fun DL.playlist(link: String): Pair<String, List<DL.Entry>> {
    val r = YoutubeDLRequest(link).apply {
        if (!prefs.getBoolean("noflat", false)) addOption("--flat-playlist")
        addOption("--dump-single-json")
        addOption("--no-warnings")
        addOption("--playlist-end", "200")
        DL.common(this, false)
    }
    val out = YoutubeDL.getInstance().execute(r, "ytclip-playlist-${System.nanoTime()}") { _, _, _ -> }.out
    val json = out.lines().lastOrNull { it.trimStart().startsWith("{") } ?: error(app.getString(R.string.err_playlist))
    val j = JSONObject(json)
    val arr = j.optJSONArray("entries") ?: error(app.getString(R.string.err_not_a_playlist))
    val list = ArrayList<DL.Entry>()
    for (i in 0 until arr.length()) {
        val e = arr.optJSONObject(i) ?: continue
        val id = e.optString("id")
        val u = e.optString("url").takeIf { it.startsWith("http") }
            ?: if (id.isNotEmpty()) "https://www.youtube.com/watch?v=$id" else continue
        list += DL.Entry(u, e.optString("title").ifEmpty { u })
    }
    return Pair(j.optString("title").ifEmpty { app.getString(R.string.playlist) }, list)
}
