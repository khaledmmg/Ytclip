/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import com.khaledmmg.ytclip.engine.Engine
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.CompletionService
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Reads a video's title, length and every quality (with exact sizes) straight from YouTube's
 * player API, in about a second. It needs no JavaScript solving, so it is far faster than yt-dlp's
 * extraction. It only feeds the sheet's quality list; the download itself still goes through yt-dlp.
 *
 * The HTTP calls are made here; which clients are asked, what is sent, whether the answers so far
 * are rich enough to stop waiting, how they are merged into one list and the short-lived cache of
 * the result live in the core.
 */
object FastMeta {
    /** [rich] is true when the list holds several heights (and not just the 360p that every video has). */
    class Meta(val videoId: String, val title: String, val thumb: String, val duration: Int, val formats: JSONArray, val rich: Boolean)

    private class Client(val id: String, val version: String, val body: String, val ua: String)

    private val pool = Executors.newFixedThreadPool(4) { r -> Thread(r, "ytclip-meta").apply { isDaemon = true } }

    fun videoId(link: String): String? = Engine.metaVideoId(link).takeIf { it.isNotEmpty() }

    /**
     * Cached for 20 minutes. Returns null when no client gave usable formats.
     * All clients are asked at once; the first answer that lists several heights ends the wait, so a
     * complete list is on screen after about a second instead of after the slowest client.
     */
    fun get(link: String): Meta? {
        val id = videoId(link) ?: return null
        Core.obj("meta.cached", JSONObject().put("id", id), settings = false)?.let { return metaOf(it) }
        val clients = Core.rows("meta.clients", settings = false)
            .map { Client(it.getString("id"), it.getString("version"), it.getString("body"), it.getString("ua")) }
        val ecs: CompletionService<JSONObject?> = ExecutorCompletionService(pool)
        val futures = clients.map { c -> ecs.submit(Callable { request(id, c) }) }
        val results = ArrayList<JSONObject>()
        val start = System.currentTimeMillis()
        var soft = Long.MAX_VALUE // once an answer is in, the others get three more seconds
        while (results.size < clients.size) {
            val left = minOf(start + 9000, soft) - System.currentTimeMillis()
            if (left <= 0) break
            val f = ecs.poll(left, TimeUnit.MILLISECONDS) ?: break
            val r = runCatching { f.get() }.getOrNull()
            if (r != null) {
                results += r
                if (rich(results)) break
                if (soft == Long.MAX_VALUE) soft = System.currentTimeMillis() + 3000
            }
        }
        futures.forEach { it.cancel(true) }
        val meta = Core.obj("meta.merge", JSONObject().put("id", id).put("results", JSONArray(results)), settings = false) ?: return null
        Core.call("meta.cached", JSONObject().put("id", id).put("meta", meta), settings = false)
        return metaOf(meta)
    }

    private fun metaOf(j: JSONObject) = Meta(
        j.optString("videoId"), j.optString("title"), j.optString("thumb"), j.optInt("duration"),
        j.optJSONArray("formats") ?: JSONArray(), j.optBoolean("rich")
    )

    private fun request(id: String, c: Client): JSONObject? = runCatching {
        val body = Core.text("meta.body", JSONObject().put("client", c.body).put("videoId", id), settings = false)
        val conn = URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = 4000
        conn.readTimeout = 6000
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Origin", "https://www.youtube.com")
        conn.setRequestProperty("User-Agent", c.ua)
        conn.setRequestProperty("X-YouTube-Client-Name", c.id)
        conn.setRequestProperty("X-YouTube-Client-Version", c.version)
        conn.outputStream.use { it.write(body.toByteArray()) }
        val j = JSONObject(conn.inputStream.bufferedReader().readText())
        j.takeIf { it.has("streamingData") }
    }.getOrNull()

    /** True when the answers so far list several video heights and at least one audio-only stream. */
    private fun rich(results: List<JSONObject>): Boolean =
        Core.flag("meta.rich", JSONObject().put("results", JSONArray(results)), settings = false)
}
