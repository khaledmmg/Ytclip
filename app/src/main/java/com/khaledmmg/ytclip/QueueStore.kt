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
import java.io.File

/**
 * Saving the download queue to disk, restoring it when the app starts again, and removing folders
 * left behind by downloads that are no longer in the queue.
 */

internal fun DL.sizeOf(f: File): Long = if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length()

/**
 * Writes the queue to disk so it can be brought back after the app process is killed.
 * The file is tiny, so it is written synchronously; a temporary file keeps it valid if the process dies mid-write.
 */
internal fun DL.saveQueue() {
    if (!appReady()) return
    runCatching {
        val arr = JSONArray()
        for (t in snapshot()) {
            if (t.gone) continue
            val o = t.o
            arr.put(
                JSONObject()
                    .put("id", t.id).put("link", t.link).put("title", t.title).put("dir", t.dir.absolutePath)
                    .put("st", t.st.name).put("pct", t.pct.toDouble()).put("attempts", t.attempts)
                    .put("est", t.est).put("duration", t.duration).put("thumbUrl", t.thumbUrl)
                    .put("err", t.err).put("errFull", t.errFull).put("note", t.note).put("waiting", t.st == DL.St.PAUSED && t.waiting)
                    .put("o", JSONObject()
                        .put("audio", o.audio).put("h", o.h).put("trim", o.trim).put("a", o.a).put("bEnd", o.bEnd)
                        .put("accurate", o.accurate).put("subLang", o.subLang ?: JSONObject.NULL)
                        .put("embedSubs", o.embedSubs).put("thumb", o.thumb).put("skipVideo", o.skipVideo)
                        .put("sponsor", o.sponsor).put("afmt", o.afmt).put("abr", o.abr).put("name", o.name)
                        .put("fid", o.fid).put("fidAudio", o.fidAudio))
            )
        }
        val doc = JSONObject().put("nextId", nextId).put("tasks", arr)
        val tmp = File(app.filesDir, "queue.json.tmp")
        tmp.writeText(doc.toString())
        if (!tmp.renameTo(queueFile)) { queueFile.writeText(doc.toString()); tmp.delete() }
    }
}

/** Brings back the queue saved before the process was killed. Downloads that were running start again as queued. */
internal fun DL.restoreQueue() {
    val f = queueFile
    if (!f.exists()) return
    val doc = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return
    nextId = maxOf(nextId, doc.optInt("nextId", 1))
    val arr = doc.optJSONArray("tasks") ?: return
    val root = tasksRoot().absolutePath
    val used = HashSet<Int>()
    for (i in 0 until arr.length()) {
        val j = arr.optJSONObject(i) ?: continue
        val link = j.optString("link")
        val o = j.optJSONObject("o")
        if (link.isEmpty() || o == null) continue
        // only folders the app itself created for a download
        val dir = File(j.optString("dir"))
        if (dir.name.isEmpty() || dir.parentFile?.absolutePath != root) continue
        var id = j.optInt("id", 0)
        if (id <= 0 || !used.add(id)) id = nextId++
        nextId = maxOf(nextId, id + 1)
        val opts = DL.Opts(
            o.optBoolean("audio"), o.optInt("h"), o.optBoolean("trim"), o.optInt("a"), o.optInt("bEnd"),
            o.optBoolean("accurate"),
            if (o.isNull("subLang")) null else o.optString("subLang").takeIf { it.isNotEmpty() },
            o.optBoolean("embedSubs"), o.optBoolean("thumb", true), o.optBoolean("skipVideo"),
            o.optBoolean("sponsor"), o.optString("afmt", "m4a"), o.optString("abr"), o.optString("name"),
            o.optString("fid"), o.optBoolean("fidAudio")
        )
        val t = DL.Task(id, link, j.optString("title").ifEmpty { link }, null, opts, null, null, dir)
        val st = runCatching { DL.St.valueOf(j.optString("st", "QUEUED")) }.getOrDefault(DL.St.QUEUED)
        t.st = if (st == DL.St.RUNNING) DL.St.QUEUED else st
        t.attempts = 0 // a new process: the retry count starts again and the partly downloaded files are kept
        t.pct = j.optDouble("pct", -1.0).toFloat()
        t.est = j.optLong("est")
        t.duration = j.optInt("duration")
        t.thumbUrl = j.optString("thumbUrl")
        t.err = j.optString("err"); t.errFull = j.optString("errFull"); t.note = j.optString("note"); t.waiting = j.optBoolean("waiting")
        dir.mkdirs()
        tasks.add(t)
    }
}

/** Deletes work folders left behind by downloads that no longer exist (after a crash or a kill). Returns the bytes freed. */
internal fun DL.sweepOrphans(): Long {
    val keep = snapshot().map { it.dir.absolutePath }.toSet()
    var freed = 0L
    tasksRoot().listFiles()?.forEach { f ->
        if (f.absolutePath !in keep) { freed += DL.sizeOf(f); f.deleteRecursively() }
    }
    return freed
}
