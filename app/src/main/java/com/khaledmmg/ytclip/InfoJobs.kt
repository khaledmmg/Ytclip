/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.json.JSONObject
import java.io.File

/**
 * Reading video details (cached and shared between the sheet and the download) and listing
 * playlists. The core gives the request and reads the answer; yt-dlp itself runs here.
 */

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

/**
 * Reads the details of a video (every quality yt-dlp can get) into a file of the cache folder.
 * [quick] asks one player client that needs no JavaScript and fetches nothing else: a few seconds.
 */
internal fun DL.extract(link: String, pid: String, quick: Boolean = false): File {
    val cookies = if (quick) null else cookiesArg()
    val plan = Core.obj("info.request", JSONObject().put("link", link).put("quick", quick).put("cookies", cookies ?: JSONObject.NULL))
        ?: error(app.getString(R.string.err_no_details))
    val out = YoutubeDL.getInstance().execute(DL.request(plan), pid) { _, _, _ -> }.out
    val path = Core.obj("info.parse", JSONObject().put("out", out))?.optString("path").orEmpty()
    if (path.isEmpty()) error(app.getString(R.string.err_no_details))
    return File(path)
}

// =====================  playlists  =====================

/** Lists a playlist quickly (titles only, no per-video reading). */
internal fun DL.playlist(link: String): Pair<String, List<DL.Entry>> {
    val plan = Core.obj("playlist.request", JSONObject().put("link", link).put("cookies", cookiesArg() ?: JSONObject.NULL))
        ?: error(app.getString(R.string.err_playlist))
    val out = YoutubeDL.getInstance().execute(DL.request(plan), "ytclip-playlist-${System.nanoTime()}") { _, _, _ -> }.out
    val j = Core.obj("playlist.parse", JSONObject().put("out", out)) ?: error(app.getString(R.string.err_playlist))
    val entries = j.optJSONArray("entries") ?: error(app.getString(R.string.err_not_a_playlist))
    val list = ArrayList<DL.Entry>()
    for (i in 0 until entries.length()) {
        val e = entries.optJSONObject(i) ?: continue
        list += DL.Entry(e.optString("url"), e.optString("title"))
    }
    return Pair(j.optString("title"), list)
}
