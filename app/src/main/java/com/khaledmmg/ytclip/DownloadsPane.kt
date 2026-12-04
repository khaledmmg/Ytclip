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
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.khaledmmg.ytclip.databinding.ItemFileBinding
import com.khaledmmg.ytclip.databinding.ItemTaskBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Downloads tab: the queue list and the library list (RecyclerView with DiffUtil), the actions
 * on a download or a saved file, and the speed meter.
 */

internal data class Item(val uri: Uri, val name: String, val size: Long, val mime: String, val added: Long, val ms: Long)

internal data class TaskRow(
    val task: DL.Task, val id: Int, val title: String, val hasThumb: Boolean, val dur: String, val durShown: Boolean,
    val status: String, val pct: Int, val indeterminate: Boolean, val active: Boolean, val failed: Boolean, val waiting: Boolean
)

internal data class FileRow(val item: Item, val cc: Boolean)

// =====================  DOWNLOADS TAB  =====================

internal fun MainActivity.setupDownloads() {
    taskAdapter = TaskAdapter(this); fileAdapter = FileAdapter(this)
    ui.taskList.layoutManager = LinearLayoutManager(this)
    ui.taskList.adapter = taskAdapter
    ui.taskList.itemAnimator = null // progress rows refresh several times per second: no cross-fade
    ui.fileList.layoutManager = LinearLayoutManager(this)
    ui.fileList.adapter = fileAdapter
    ui.dlTabs.addOnButtonCheckedListener { _, id, checked ->
        if (checked) { showQueue = id == R.id.tabQueue; refreshTasks() }
    }
    ui.pauseAllBtn.setOnClickListener { if (DL.active()) DL.pauseAll() else DL.resumeAll() }
    ui.fileSearch.doAfterTextChanged { applyFilter() }
    ui.sortBtn.setOnClickListener {
        MaterialAlertDialogBuilder(this).setTitle(getString(R.string.sort_by))
            .setSingleChoiceItems(arrayOf(getString(R.string.newest), getString(R.string.oldest), getString(R.string.largest), getString(R.string.name)), prefs.getInt("sort", 0)) { d, i ->
                prefs.edit().putInt("sort", i).apply(); d.dismiss(); applyFilter()
            }.show()
    }
    ui.cancelAllBtn.setOnClickListener {
        MaterialAlertDialogBuilder(this).setTitle(getString(R.string.cancel_all_downloads))
            .setPositiveButton(getString(R.string.yes_cancel_all)) { _, _ -> DL.cancelAll() }
            .setNegativeButton(getString(R.string.no), null).show()
    }
}

internal fun MainActivity.taskRow(t: DL.Task): TaskRow {
    val end = if (t.o.bEnd > 0) t.o.bEnd else t.duration
    val shown = if (t.o.trim) (end - t.o.a).coerceAtLeast(0) else t.duration
    return TaskRow(
        task = t, id = t.id, title = t.title, hasThumb = t.thumb != null,
        dur = fmt(shown), durShown = shown > 0, status = statusText(t),
        pct = t.pct.coerceIn(0f, 100f).toInt(), indeterminate = t.st == DL.St.RUNNING && t.pct < 0,
        active = t.st == DL.St.RUNNING || t.st == DL.St.QUEUED, failed = t.st == DL.St.FAILED,
        waiting = t.waiting && (t.st == DL.St.RUNNING || t.st == DL.St.PAUSED)
    )
}

internal fun MainActivity.statusText(t: DL.Task): String = when (t.st) {
    DL.St.QUEUED -> getString(R.string.status_waiting)
    DL.St.PAUSED -> if (t.err.isNotEmpty()) t.err else getString(R.string.status_paused) + if (t.pct >= 0) " " + getString(R.string.status_pct, t.pct.toInt().toString()) else ""
    DL.St.FAILED -> getString(R.string.status_failed, t.err)
    DL.St.RUNNING -> {
        val part = when {
            t.o.audio -> getString(R.string.part_audio); t.o.trim -> getString(R.string.part_clip)
            t.stage >= 2 -> getString(R.string.part_audio); else -> getString(R.string.part_video)
        }
        val progress = when {
            t.post -> t.phase.ifEmpty { getString(R.string.status_processing) }
            t.pct < 0 -> t.phase.ifEmpty { getString(R.string.status_starting) }
            t.pct >= 100f && (t.o.audio || t.o.trim || t.stage >= 2) -> t.phase.ifEmpty { getString(R.string.status_processing) }
            else -> getString(R.string.part_pct, part, t.pct.toInt().coerceAtMost(100).toString())
        }
        val metrics = if (t.post) emptyList() else listOfNotNull(t.speed.takeIf { it.isNotEmpty() }, if (t.eta >= 0) getString(R.string.eta_left, fmt(t.eta.toInt())) else null)
        val details = metrics.joinToString(" · ")
        if (details.isEmpty()) progress else getString(R.string.progress_details, progress, details)
    }
}

internal fun MainActivity.refreshTasks() {
    if (!adaptersReady()) return
    val n = DL.snapshot().size
    if (ui.downloadsPane.visibility == View.VISIBLE) { // nothing to redraw while the tab is hidden
        val rows = DL.snapshot().map { taskRow(it) }
        if (rows != taskRows) { taskRows = rows; taskAdapter.submitList(rows) }
    }
    ui.tabQueue.text = getString(R.string.downloading_count, n.toString())
    ui.taskList.visibility = if (showQueue) View.VISIBLE else View.GONE
    ui.fileList.visibility = if (showQueue) View.GONE else View.VISIBLE
    ui.queueBar.visibility = if (showQueue && n > 0) View.VISIBLE else View.GONE
    ui.fileTools.visibility = if (showQueue) View.GONE else View.VISIBLE
    ui.pauseAllBtn.text = if (DL.active()) getString(R.string.pause_all) else getString(R.string.resume_all)
    val empty = if (showQueue) n == 0 else items.isEmpty()
    ui.emptyView.visibility = if (empty) View.VISIBLE else View.GONE
    ui.emptyView.text = if (showQueue) getString(R.string.empty_queue) else getString(R.string.empty_files)
    if (n > 0) ui.nav.getOrCreateBadge(R.id.nav_downloads).number = n else ui.nav.removeBadge(R.id.nav_downloads)
}

internal fun MainActivity.loadFiles() {
    lifecycleScope.launch {
        allItems = withContext(Dispatchers.IO) { queryFiles() }
        applyFilter()
        refreshTasks()
    }
}

internal fun MainActivity.applyFilter() {
    val q = ui.fileSearch.text.toString().trim().lowercase()
    val base = if (q.isEmpty()) allItems else allItems.filter { it.name.lowercase().contains(q) }
    items = when (prefs.getInt("sort", 0)) {
        1 -> base.sortedBy { it.added }
        2 -> base.sortedByDescending { it.size }
        3 -> base.sortedBy { it.name.lowercase() }
        else -> base.sortedByDescending { it.added }
    }
    ui.fileStats.text = getString(R.string.files_stats, items.size.toString(), fmtSize(items.sumOf { it.size }))
    val cc = prefs.getStringSet("cc", emptySet()) ?: emptySet()
    fileAdapter.submitList(items.map { FileRow(it, cc.contains(it.name.substringBeforeLast('.'))) })
}

internal fun MainActivity.queryFiles(): List<Item> {
    val out = mutableListOf<Item>()
    val cols = arrayOf(
        MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE,
        MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.DURATION
    )
    for (coll in listOf(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)) {
        contentResolver.query(
            coll, cols, "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf("%${DL.folderName()}/"), null
        )?.use { c ->
            while (c.moveToNext()) {
                out += Item(
                    ContentUris.withAppendedId(coll, c.getLong(0)), c.getString(1) ?: "file", c.getLong(2),
                    c.getString(3) ?: "video/mp4", c.getLong(4), c.getLong(5)
                )
            }
        }
    }
    return out.sortedByDescending { it.added }
}

internal fun MainActivity.fileMenu(f: Item) {
    MaterialAlertDialogBuilder(this).setTitle(f.name)
        .setItems(arrayOf(getString(R.string.open), getString(R.string.share), getString(R.string.rename), getString(R.string.delete))) { _, which ->
            when (which) {
                0 -> openUri(f.uri, f.mime)
                1 -> shareUri(f.uri, f.mime)
                2 -> renameDialog(f)
                else -> {
                    val ok = runCatching { contentResolver.delete(f.uri, null, null) }.getOrDefault(0) > 0
                    if (!ok) say(getString(R.string.couldn_t_delete))
                    loadFiles()
                }
            }
        }.show()
}

internal fun MainActivity.openUri(u: Uri, mime: String) {
    runCatching {
        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}

internal fun MainActivity.shareUri(u: Uri, mime: String) {
    runCatching {
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, u)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null
            )
        )
    }
}

internal fun MainActivity.renameDialog(f: Item) {
    val base = f.name.substringBeforeLast('.')
    val ext = f.name.substringAfterLast('.', "")
    val et = EditText(this).apply { setText(base); setPadding(dp(24), dp(16), dp(24), dp(16)) }
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.rename)).setView(et)
        .setPositiveButton(getString(R.string.save)) { _, _ ->
            val nn = et.text.toString().trim().filter { c -> c.isLetterOrDigit() || c in " _-.()[]!&'" || c.code > 127 }
            if (nn.isNotEmpty()) {
                val cv = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, if (ext.isEmpty()) nn else "$nn.$ext") }
                val ok = runCatching { contentResolver.update(f.uri, cv, null, null) }.getOrDefault(0) > 0
                if (!ok) say(getString(R.string.couldn_t_rename))
                loadFiles()
            }
        }.setNegativeButton(getString(R.string.cancel), null).show()
}

// =====================  live speed meter  =====================

/** Every 500 ms: total speed of all running downloads, smoothed so the display moves steadily. */
internal fun MainActivity.startSpeedMeter() {
    lifecycleScope.launch {
        var shown = 0.0
        var tick = 0
        while (true) {
            delay(500)
            val running = DL.snapshot().count { it.st == DL.St.RUNNING }
            val total = DL.totalSpeed()
            shown = if (shown == 0.0) total.toDouble() else shown * 0.7 + total * 0.3
            if (running == 0) shown = 0.0
            if (++tick % 2 == 0) ui.speedGraph.push(shown.toLong())
            if (running > 0) { peakBps = maxOf(peakBps, total); sumBps += total; cntBps++ } else { peakBps = 0L; sumBps = 0L; cntBps = 0 }
            val show = showQueue && running > 0 && ui.downloadsPane.visibility == View.VISIBLE
            ui.speedCard.visibility = if (show) View.VISIBLE else View.GONE
            if (show) {
                ui.speedValue.text = fmtSpeed(shown.toLong())
                ui.speedSub.text = getString(R.string.speed_sub, running.toString(), fmtSpeed(peakBps), fmtSpeed(if (cntBps > 0) sumBps / cntBps else 0L))
            }
        }
    }
}

/** A download is waiting for the schedule window, a metered network or Wi-Fi: offer to run it right away. */
internal fun MainActivity.startNowDialog(t: DL.Task) {
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.download_now))
        .setMessage(getString(R.string.start_now_message, t.title, t.phase.ifEmpty { t.err }))
        .setPositiveButton(getString(R.string.download_now_button)) { _, _ -> DL.startNow(t) }
        .setNegativeButton(getString(R.string.keep_waiting), null).show()
}

internal fun MainActivity.errorDialog(t: DL.Task) {
    val text = getString(R.string.error_text, t.title, t.link, t.errFull.ifEmpty { t.err }).take(4000)
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.download_failed)).setMessage(text)
        .setPositiveButton(getString(R.string.copy)) { _, _ ->
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(getString(R.string.clip_label_error), text))
            say(getString(R.string.copied))
        }
        .setNeutralButton(getString(R.string.share)) { _, _ -> shareText(text) }
        .setNegativeButton(getString(R.string.close), null).show()
}

internal object TaskDiff : DiffUtil.ItemCallback<TaskRow>() {
    override fun areItemsTheSame(oldItem: TaskRow, newItem: TaskRow) = oldItem.id == newItem.id
    override fun areContentsTheSame(oldItem: TaskRow, newItem: TaskRow) = oldItem == newItem
}

internal class TaskAdapter(private val act: MainActivity) : ListAdapter<TaskRow, TaskAdapter.Holder>(TaskDiff) {
    class Holder(val r: ItemTaskBinding) : RecyclerView.ViewHolder(r.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemTaskBinding.inflate(act.layoutInflater, parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = getItem(position)
        val t = row.task
        val r = holder.r
        r.title.text = row.title
        r.thumb.setImageBitmap(t.thumb)
        r.dur.visibility = if (row.durShown) View.VISIBLE else View.GONE
        r.dur.text = row.dur
        r.status.text = row.status
        if (row.indeterminate) {
            if (!r.bar.isIndeterminate) r.bar.isIndeterminate = true
        } else {
            if (r.bar.isIndeterminate) r.bar.isIndeterminate = false
            r.bar.setProgressCompat(row.pct, false)
        }
        r.pauseBtn.setImageResource(if (row.active) R.drawable.ic_pause else R.drawable.ic_play)
        r.pauseBtn.setOnClickListener { if (row.active) DL.pause(t) else DL.resume(t) }
        r.cancelBtn.setOnClickListener { DL.cancel(t) }
        r.root.setOnClickListener {
            when {
                row.failed -> act.errorDialog(t) // tap a failed download for the full log
                row.waiting -> act.startNowDialog(t) // tap a waiting download to start it now
            }
        }
    }
}

internal object FileDiff : DiffUtil.ItemCallback<FileRow>() {
    override fun areItemsTheSame(oldItem: FileRow, newItem: FileRow) = oldItem.item.uri == newItem.item.uri
    override fun areContentsTheSame(oldItem: FileRow, newItem: FileRow) = oldItem == newItem
}

internal class FileAdapter(private val act: MainActivity) : ListAdapter<FileRow, FileAdapter.Holder>(FileDiff) {
    class Holder(val r: ItemFileBinding) : RecyclerView.ViewHolder(r.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemFileBinding.inflate(act.layoutInflater, parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = getItem(position)
        val f = row.item
        val r = holder.r
        val base = f.name.substringBeforeLast('.')
        r.title.text = base
        r.dur.visibility = if (f.ms > 0) View.VISIBLE else View.GONE
        r.dur.text = fmt((f.ms / 1000).toInt())
        val res = Regex("""\((\d+)P\)""").find(f.name)?.groupValues?.get(1)?.let { "${it}P" }
        val parts = listOfNotNull(res, if (f.ms > 0) fmt((f.ms / 1000).toInt()) else null).joinToString(" | ")
        r.meta.text = if (parts.isEmpty()) fmtSize(f.size) else act.getString(R.string.meta_size, parts, fmtSize(f.size))
        r.cc.visibility = if (row.cc) View.VISIBLE else View.GONE
        r.root.tag = f.uri
        val cached = act.thumbCache.get(f.uri)
        if (cached != null) r.thumb.setImageBitmap(cached) else {
            r.thumb.setImageDrawable(null)
            act.lifecycleScope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    runCatching { act.contentResolver.loadThumbnail(f.uri, Size(192, 108), null) }.getOrNull()
                }
                if (bmp != null) { act.thumbCache.put(f.uri, bmp); if (r.root.tag == f.uri) r.thumb.setImageBitmap(bmp) }
            }
        }
        r.moreBtn.setOnClickListener { act.fileMenu(f) }
        r.root.setOnClickListener { act.openUri(f.uri, f.mime) }
        r.root.setOnLongClickListener { act.fileMenu(f); true }
    }
}
