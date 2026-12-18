/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.util.Log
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

    private class Client(val name: String, val id: String, val version: String, val body: String, val ua: String)

    /**
     * One request to the player API. [cancel] closes the connection, so a request nobody waits for
     * any more ends at once instead of holding a thread until its timeout.
     */
    private class Call(val id: String, val c: Client) : Callable<JSONObject?> {
        @Volatile private var conn: HttpURLConnection? = null
        @Volatile private var stopped = false

        fun cancel() {
            stopped = true
            runCatching { conn?.disconnect() }
        }

        override fun call(): JSONObject? {
            val t0 = System.currentTimeMillis()
            return try {
                val body = Core.text("meta.body", JSONObject().put("client", c.body).put("videoId", id), settings = false)
                val cn = URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection() as HttpURLConnection
                conn = cn
                if (stopped) {
                    cn.disconnect()
                    null
                } else {
                    cn.requestMethod = "POST"
                    cn.doOutput = true
                    cn.connectTimeout = 5000
                    cn.readTimeout = 8000
                    cn.setRequestProperty("Content-Type", "application/json")
                    cn.setRequestProperty("Origin", "https://www.youtube.com")
                    cn.setRequestProperty("User-Agent", c.ua)
                    cn.setRequestProperty("X-YouTube-Client-Name", c.id)
                    cn.setRequestProperty("X-YouTube-Client-Version", c.version)
                    cn.outputStream.use { it.write(body.toByteArray()) }
                    val code = cn.responseCode
                    val text = (if (code < 400) cn.inputStream else cn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val j = JSONObject(text)
                    val ps = j.optJSONObject("playabilityStatus")
                    val status = ps?.optString("status").orEmpty()
                    val reason = ps?.optString("reason").orEmpty()
                    val sd = j.optJSONObject("streamingData")
                    val n = (sd?.optJSONArray("adaptiveFormats")?.length() ?: 0) + (sd?.optJSONArray("formats")?.length() ?: 0)
                    Log.i(
                        "YtClip",
                        "meta: ${c.name} answered in ${System.currentTimeMillis() - t0} ms: HTTP $code, ${text.length} chars, " +
                            "status=$status${if (reason.isEmpty()) "" else " ($reason)"}, $n formats"
                    )
                    j.takeIf { sd != null }
                }
            } catch (e: Exception) {
                Log.i("YtClip", "meta: ${c.name} failed after ${System.currentTimeMillis() - t0} ms: ${e.javaClass.simpleName}: ${e.message}")
                null
            } finally {
                runCatching { conn?.disconnect() }
                conn = null
            }
        }
    }

    // A request that hangs must not keep the next video waiting: every call gets a thread of its own.
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "ytclip-meta").apply { isDaemon = true } }

    fun videoId(link: String): String? = Engine.metaVideoId(link).takeIf { it.isNotEmpty() }

    /**
     * Cached for 20 minutes. Returns null when no client gave usable formats.
     * All clients are asked at once; [onFirst] is called on this thread with the list of the first
     * answer that has one, so the sheet shows it at once. The answers are then merged until one
     * lists several heights, or three seconds after the first answer, or after nine seconds at the
     * latest; the merged list is what is returned and cached.
     */
    fun get(link: String, onFirst: ((Meta) -> Unit)? = null): Meta? {
        val id = videoId(link) ?: return null
        Core.obj("meta.cached", JSONObject().put("id", id), settings = false)?.let { return metaOf(it) }
        val clients = Core.rows("meta.clients", settings = false)
            .map { Client(it.getString("name"), it.getString("id"), it.getString("version"), it.getString("body"), it.getString("ua")) }
        val calls = clients.map { Call(id, it) }
        val ecs: CompletionService<JSONObject?> = ExecutorCompletionService(pool)
        val futures = calls.map { ecs.submit(it) }
        val results = ArrayList<JSONObject>()
        val start = System.currentTimeMillis()
        var soft = Long.MAX_VALUE // once an answer is in, the others get three more seconds
        var pending = calls.size
        var meta: JSONObject? = null
        var shown = false
        while (pending > 0) {
            val left = minOf(start + 9000, soft) - System.currentTimeMillis()
            if (left <= 0) break
            val f = ecs.poll(left, TimeUnit.MILLISECONDS) ?: break
            pending--
            val r = runCatching { f.get() }.getOrNull() ?: continue
            results += r
            meta = Core.obj("meta.merge", JSONObject().put("id", id).put("results", JSONArray(results)), settings = false)
            if (meta == null) continue
            if (!shown) {
                shown = true
                onFirst?.invoke(metaOf(meta))
            }
            if (meta.optBoolean("rich")) break
            if (soft == Long.MAX_VALUE) soft = System.currentTimeMillis() + 3000
        }
        calls.forEach { it.cancel() }
        futures.forEach { it.cancel(true) }
        val ms = System.currentTimeMillis() - start
        if (meta == null) {
            Log.i("YtClip", "meta: no client answered in $ms ms")
            return null
        }
        Log.i(
            "YtClip",
            "meta: ${results.size} answer(s) merged in $ms ms: ${meta.optJSONArray("formats")?.length() ?: 0} formats, rich=${meta.optBoolean("rich")}"
        )
        Core.call("meta.cached", JSONObject().put("id", id).put("meta", meta), settings = false)
        return metaOf(meta)
    }

    private fun metaOf(j: JSONObject) = Meta(
        j.optString("videoId"), j.optString("title"), j.optString("thumb"), j.optInt("duration"),
        j.optJSONArray("formats") ?: JSONArray(), j.optBoolean("rich")
    )
}
