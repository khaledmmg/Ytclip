/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.khaledmmg.ytclip.engine.EngineSelfTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone

/** Carries out one effect of the core. */
internal fun Renderer.perform(e: JSONObject) {
    when (e.optString("do", "")) {
        "hint" -> host.ui.hintView.text = e.optString("text", "")
        "toast" -> Toast.makeText(host, e.optString("text", ""), Toast.LENGTH_LONG).show()
        "dialog" -> {
            quiet++ // what a dialog shows must not look like what the user did
            try {
                dialog(e)
            } finally {
                quiet--
            }
        }
        "dismiss" -> dialogs.remove(e.optString("id", ""))?.dismiss()
        "recreate" -> host.recreate()
        "locale" -> AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(e.optString("tag", "")))
        "incognito" -> host.setIncognito(e.optBoolean("on", false))
        "background" -> if (e.optBoolean("ask", false)) Background.ask(host) else Background.openSettings(host)
        "engineUpdate" -> engineUpdate()
        "selfTest" -> selfTest()
        "pick" -> openers[e.optString("id", "")]?.launch(texts(e.optJSONArray("mimes")).map { it.toString() }.toTypedArray())
        "save" -> save(e)
        "write" -> write(e)
        "files" -> files(e)
        "batch" -> host.batchDialog(texts(e.optJSONArray("links")).map { it.toString() })
        "open" -> runCatching { host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(e.optString("link", "")))) }
        "share" -> share(e)
        "shareMany" -> shareMany(e)
        "shareText" -> host.shareText(e.optString("text", ""))
        "openUri" -> runCatching { host.openUri(Uri.parse(e.optString("uri", "")), e.optString("mime", "*/*")) }
        "copy" -> (host.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText(e.optString("label", ""), e.optString("text", "")))
        "queue" -> queue(e)
        "delete" -> delete(e)
        "rename" -> rename(e)
        "meta" -> meta(e)
        "fullscreen" -> fullscreen(e.optBoolean("on", false))
        "pip" -> host.enterPip()
    }
}

/** Hands a file to another app, which may share it or open it. */
private fun Renderer.share(e: JSONObject) {
    val uri = e.optString("uri", "")
    if (uri.isEmpty()) return
    val mime = e.optString("mime", "").ifEmpty { "video/*" }
    val send = Intent(Intent.ACTION_SEND)
        .setType(mime)
        .putExtra(Intent.EXTRA_STREAM, Uri.parse(uri))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { host.startActivity(Intent.createChooser(send, null)) }
}

/** Hands several files to another app. */
private fun Renderer.shareMany(e: JSONObject) {
    val uris = ArrayList(texts(e.optJSONArray("uris")).map { Uri.parse(it.toString()) })
    if (uris.isEmpty()) return
    val send = Intent(Intent.ACTION_SEND_MULTIPLE)
        .setType(e.optString("mime", "").ifEmpty { "video/*" })
        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { host.startActivity(Intent.createChooser(send, null)) }
}

/** What the user asked for with a download: [DL] keeps the queue and starts and stops what runs. */
private fun Renderer.queue(e: JSONObject) {
    val id = e.optInt("id", -1)
    val task = if (id >= 0) DL.snapshot().firstOrNull { it.id == id } else null
    when (e.optString("act", "")) {
        "pause" -> task?.let { DL.pause(it) }
        "resume" -> task?.let { DL.resume(it) }
        "cancel" -> task?.let { DL.cancel(it) }
        "runNext" -> task?.let { DL.runNext(it) }
        "startNow" -> task?.let { DL.startNow(it) }
        "pauseAll" -> DL.pauseAll()
        "resumeAll" -> DL.resumeAll()
        "cancelAll" -> DL.cancelAll()
        "retryFailed" -> DL.retryFailed()
        "clearFailed" -> DL.clearFailed()
    }
}

/** Deletes files of the library; the core is told how many went. */
private fun Renderer.delete(e: JSONObject) {
    host.lifecycleScope.launch {
        val uris = texts(e.optJSONArray("uris")).map { Uri.parse(it.toString()) }
        val n = withContext(Dispatchers.IO) {
            uris.count { runCatching { host.contentResolver.delete(it, null, null) }.getOrDefault(0) > 0 }
        }
        result(JSONObject().put("id", e.optString("id", "")).put("ok", n > 0).put("n", n))
    }
}

/** Gives a file of the library another name; the core is told whether it worked. */
private fun Renderer.rename(e: JSONObject) {
    host.lifecycleScope.launch {
        val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, e.optString("name", "")) }
        val ok = withContext(Dispatchers.IO) {
            runCatching { host.contentResolver.update(Uri.parse(e.optString("uri", "")), values, null, null) }.getOrDefault(0) > 0
        }
        result(JSONObject().put("id", e.optString("id", "rename")).put("ok", ok))
    }
}

/** What a file itself says about it (picture size, bitrate, tags); the core writes the details. */
private fun Renderer.meta(e: JSONObject) {
    host.lifecycleScope.launch {
        val uri = Uri.parse(e.optString("uri", ""))
        val added = e.optLong("added", 0)
        val answer = withContext(Dispatchers.IO) {
            val m = host.fileMeta(uri)
            val whenAdded = if (added > 0) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(added * 1000)) else "—"
            JSONObject().put("id", e.optString("id", "details")).put("ok", true)
                .put("w", m.w).put("h", m.h).put("bitrate", m.bitrate).put("tag", m.tag).put("added", whenAdded)
        }
        result(answer)
    }
}

/**
 * Hides the bars of the window (a picture that fills the screen) or shows them again. The player
 * goes to landscape for it, as it did when it was a screen of its own.
 */
internal fun Renderer.fullscreen(on: Boolean) {
    val controller = WindowCompat.getInsetsController(host.window, host.window.decorView)
    WindowCompat.setDecorFitsSystemWindows(host.window, !on)
    if (on) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        host.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
        host.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}

/** The engine is updated off the main thread; the core is told what it found. */
private fun Renderer.engineUpdate() {
    host.lifecycleScope.launch {
        val v = withContext(Dispatchers.IO) { runCatching { DL.updateEngine() }.getOrDefault("") }
        result(JSONObject().put("id", "engineUpdate").put("ok", true).put("v", v))
    }
}

/** The self-test of the engine runs again off the main thread; the core shows what it found. */
private fun Renderer.selfTest() {
    host.lifecycleScope.launch {
        withContext(Dispatchers.IO) { runCatching { EngineSelfTest.run() } }
        result(JSONObject().put("id", "selfTest").put("ok", true))
    }
}

/** Asks for a file to read: links to import or a backup of the settings. */
internal fun Renderer.picked(id: String, uri: Uri?) {
    if (uri == null) return
    host.lifecycleScope.launch {
        val answer = withContext(Dispatchers.IO) {
            if (id == "links") {
                val size = runCatching { host.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: -1L
                // a huge file is certainly not a list of links
                val text = if (size > 5L * 1024 * 1024) "" else
                    runCatching { host.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull().orEmpty()
                JSONObject().put("id", id).put("ok", true).put("size", size).put("text", text)
            } else {
                runCatching {
                    val text = host.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                        ?: error(host.getString(R.string.err_open_file_read))
                    JSONObject().put("id", id).put("ok", true).put("text", text)
                }.getOrElse { JSONObject().put("id", id).put("ok", false).put("error", it.message.orEmpty()) }
            }
        }
        result(answer, commit = id == "restore") // written at once, so the screen is built again with the values
    }
}

/** Asks for a place to save to; what to write is decided when the place is known. */
private fun Renderer.save(e: JSONObject) {
    val id = e.optString("id", "")
    val launcher = creators[id] ?: return
    requests[id] = e
    launcher.launch(e.optString("name", ""))
}

internal fun Renderer.chosen(id: String, uri: Uri?) {
    val request = requests.remove(id) ?: return
    if (uri == null) return
    val args = JSONObject().put("id", id).put("ok", true).put("uri", uri.toString())
    val times = request.optJSONArray("times")
    if (times != null) { // the time zone of the device when each download finished
        val zone = TimeZone.getDefault()
        args.put("offs", JSONArray((0 until times.length()).map { zone.getOffset(times.getLong(it)) / 60_000 }))
    }
    result(args)
}

/** Writes the text of the core to the place that was chosen. */
private fun Renderer.write(e: JSONObject) {
    host.lifecycleScope.launch {
        val id = e.optString("id", "")
        val answer = withContext(Dispatchers.IO) {
            runCatching {
                val out = host.contentResolver.openOutputStream(Uri.parse(e.optString("uri", "")), "wt")
                    ?: error(host.getString(R.string.err_open_file))
                out.use { it.write(e.optString("text", "").toByteArray(Charsets.UTF_8)) }
                JSONObject().put("id", id).put("ok", true).put("n", e.optInt("n", 0))
            }.getOrElse { JSONObject().put("id", id).put("ok", false).put("error", it.message.orEmpty()) }
        }
        result(answer)
    }
}

/**
 * Reads the files of the library off the main thread. What the core needs is their number and their
 * size, or, when it asks for the whole list (`full`), everything the Downloads tab shows of a file.
 */
internal fun Renderer.files(e: JSONObject) {
    host.lifecycleScope.launch {
        val items = withContext(Dispatchers.IO) { host.queryFiles() }
        val rows = if (e.optBoolean("full", false)) {
            items.map {
                JSONObject().put("uri", it.uri.toString()).put("name", it.name).put("size", it.size).put("mime", it.mime)
                    .put("added", it.added).put("ms", it.ms).put("path", it.path)
            }
        } else {
            items.map { JSONObject().put("size", it.size) }
        }
        result(JSONObject().put("id", e.optString("id", "")).put("ok", true).put("items", JSONArray(rows)))
    }
}
