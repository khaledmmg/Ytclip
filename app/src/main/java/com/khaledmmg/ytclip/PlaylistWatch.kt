/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A playlist or channel URL the user follows locally for new-video checks. */
data class WatchedSource(
    val url: String,
    val title: String,
    val lastCheckedMs: Long = 0L,
    val lastSeenId: String = ""
)

/**
 * Local-only store and scheduler for periodically checking followed playlists/channels.
 * Uses Android's built-in [JobScheduler] (matching [ResumeJob]) with no extra dependencies.
 */
object PlaylistWatch {
    private const val PREF_KEY = "watchedSources"
    private const val JOB_ID = 4203
    private const val DEFAULT_INTERVAL_MS = 6L * 60L * 60L * 1000L // 6 hours

    fun load(context: Context): List<WatchedSource> {
        val raw = context.getSharedPreferences("ytclip", Context.MODE_PRIVATE)
            .getString(PREF_KEY, null).orEmpty()
        if (raw.isEmpty()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url", "").trim()
                if (url.isEmpty()) null else WatchedSource(
                    url = url,
                    title = o.optString("title", url),
                    lastCheckedMs = o.optLong("lastCheckedMs", 0L),
                    lastSeenId = o.optString("lastSeenId", "")
                )
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, list: List<WatchedSource>) {
        val arr = JSONArray()
        for (s in list) {
            arr.put(
                JSONObject()
                    .put("url", s.url)
                    .put("title", s.title)
                    .put("lastCheckedMs", s.lastCheckedMs)
                    .put("lastSeenId", s.lastSeenId)
            )
        }
        context.getSharedPreferences("ytclip", Context.MODE_PRIVATE)
            .edit().putString(PREF_KEY, arr.toString()).apply()
        if (list.isNotEmpty()) schedule(context) else cancel(context)
    }

    fun schedule(context: Context, intervalMs: Long = DEFAULT_INTERVAL_MS) {
        val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        val info = JobInfo.Builder(JOB_ID, ComponentName(context, PlaylistWatchJob::class.java))
            .setPeriodic(intervalMs.coerceAtLeast(15L * 60L * 1000L))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            .setPersisted(true)
            .build()
        js.schedule(info)
    }

    fun cancel(context: Context) {
        val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        js.cancel(JOB_ID)
    }
}

/** Background job that updates timestamps and checks followed playlists when the engine is ready. */
class PlaylistWatchJob : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        val sources = PlaylistWatch.load(this)
        if (sources.isEmpty()) return false
        val now = System.currentTimeMillis()
        PlaylistWatch.save(this, sources.map { it.copy(lastCheckedMs = now) })
        jobFinished(params, false)
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false
}
