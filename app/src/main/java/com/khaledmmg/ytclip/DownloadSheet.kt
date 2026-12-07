/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** The download sheet: the quality list, the trim tools, subtitles, presets, playlists and batches. */

/**
 * One row of the quality list.
 * A row without [fid] stands for a standard height (the best stream for it); a row with [fid] is one exact
 * stream of the video ([fidAudio]: that stream already carries sound).
 */
internal class QOpt(
    val key: String, val title: String, val desc: String, val size: Long, val audio: Boolean,
    val h: Int, val afmt: String, val abr: String, val section: String,
    val fid: String = "", val fidAudio: Boolean = false
)

/** The views of one quality row, so a tap only updates what changed. */
internal class QRow(val q: QOpt, val row: View, val rb: MaterialRadioButton, val size: TextView)

// =====================  DOWNLOAD SHEET  =====================

internal fun MainActivity.setupSheet() {
    ui.scrim.setOnClickListener { hideSheet() }
    ui.sheetClose.setOnClickListener { hideSheet() }
    ui.downloadBtn.setOnClickListener { enqueueFromSheet() }
    ui.audioBtn.setOnClickListener { enqueueFromSheet(audioOnly = true) }
    ui.qMode.check(if (prefs.getBoolean("allFormats", true)) R.id.qAll else R.id.qStd)
    ui.qMode.addOnButtonCheckedListener { _, id, checked ->
        if (!checked) return@addOnButtonCheckedListener
        prefs.edit().putBoolean("allFormats", id == R.id.qAll).apply()
        renderQuality()
    }
    ui.playlistBtn.setOnClickListener { hideSheet(); openPlaylist(link) }
    ui.range.values = listOf(0f, 100f)
    ui.range.isEnabled = false
    ui.range.stepSize = 0f
    ui.range.setLabelFormatter { fmt(it.toInt()) }
    ui.range.addOnChangeListener { s, _, _ ->
        selStart = s.values[0].toInt()
        selEnd = s.values[1].toInt()
        refreshTrimUi()
    }
    ui.trimSwitch.setOnCheckedChangeListener { _, on ->
        ui.trimBox.visibility = if (on) View.VISIBLE else View.GONE
        // length not known yet: typing times works immediately, the slider needs the length
        if (on && duration <= 1 && ui.modeGroup.checkedButtonId == R.id.modeSlider) ui.modeGroup.check(R.id.modeType)
        refreshTrimUi()
    }
    ui.modeGroup.addOnButtonCheckedListener { _, id, checked ->
        if (!checked) return@addOnButtonCheckedListener
        val typing = id == R.id.modeType
        if (typing) fillFields() else {
            readFields()
            if (duration > 1) applySel(selStart, if (selEnd > 0) selEnd else duration)
        }
        ui.typeBox.visibility = if (typing) View.VISIBLE else View.GONE
        ui.sliderBox.visibility = if (typing) View.GONE else View.VISIBLE
        refreshTrimUi()
    }
    ui.subsSwitch.setOnCheckedChangeListener { _, on -> ui.subsBox.visibility = if (on) View.VISIBLE else View.GONE }
    ui.sOther.setOnClickListener {
        val et = EditText(this).apply { setText(customSub); hint = getString(R.string.language_code_e_g); setPadding(dp(24), dp(16), dp(24), dp(16)) }
        MaterialAlertDialogBuilder(this).setTitle(getString(R.string.subtitle_language)).setView(et)
            .setPositiveButton(getString(R.string.ok)) { _, _ ->
                customSub = et.text.toString().trim().lowercase()
                ui.sOther.text = if (customSub.isEmpty()) getString(R.string.other) else getString(R.string.other_with_code, customSub)
            }.setNegativeButton(getString(R.string.cancel), null).show()
    }
}

/**
 * Instant preview (title + thumbnail + length) comes from YouTube's public pages in about a second,
 * while yt-dlp reads the formats in the background (shared with the prefetcher and the download).
 */
internal fun MainActivity.openSheet(l: String) {
    if (l.isEmpty()) return
    if (!DL.ready) return say(getString(R.string.the_engine_is_still))
    if (Regex("""[?&]list=""").containsMatchIn(l) && !Regex("""[?&]v=|youtu\.be/""").containsMatchIn(l)) return openPlaylist(l)
    if (!prefs.getBoolean("ask", true)) return quickAdd(listOf(l))
    val g = ++gen
    link = l; duration = 0; infoFile = null; fullJob = null
    ui.titleView.text = getString(R.string.loading)
    ui.metaView.text = getString(R.string.reading_video_details)
    ui.thumb.setImageDrawable(null)
    ui.durBadge.visibility = View.GONE
    ui.trimSwitch.isChecked = false
    ui.subsSwitch.isChecked = false
    ui.extrasOnly.isChecked = false
    ui.sponsorCheck.isChecked = false
    ui.playlistBtn.visibility = if (Regex("""[?&]list=""").containsMatchIn(l)) View.VISIBLE else View.GONE
    selStart = 0; selEnd = 0
    ui.range.isEnabled = false
    selKey = ""; fullFile = null; ui.qualityNote.text = ""
    ui.fileName.setText("")
    ui.dupNote.visibility = if (Done.has(this, l)) View.VISIBLE else View.GONE // the duplicate check
    val site = if (prefs.getBoolean("siteDefaults", true)) Presets.site(prefs, siteOf(l)) else null
    wantKey = site?.quality ?: prefChoice().key
    buildQuality(null)
    if (site != null) applyPreset(site) else ui.precise.isChecked = prefs.getBoolean("precise", false)
    renderPresets()
    fillFields(); refreshTrimUi(); showSheet()

    val job = DL.info(l)
    infoJob = job
    metaReady = false
    loadFastMeta(l, g)
    val t0 = System.currentTimeMillis()
    lifecycleScope.launch {
        while (g == gen && infoFile == null && ui.sheet.visibility == View.VISIBLE) {
            delay(1000)
            if (infoFile == null) ui.metaView.text = (if (duration > 0) getString(R.string.length_x, fmt(duration)) + "  ·  " else "") +
                getString(R.string.reading_formats, ((System.currentTimeMillis() - t0) / 1000).toString())
        }
    }
    lifecycleScope.launch {
        val q = previews[l] ?: withContext(Dispatchers.IO) { quickPreview(l) }?.also { previews[l] = it }
        if (q != null && g == gen) {
            if (infoFile == null) ui.titleView.text = q.first
            q.second?.let { if (ui.thumb.drawable == null) ui.thumb.setImageBitmap(it) }
        }
    }
    lifecycleScope.launch {
        delay(1500) // the fast read usually answers first; only scrape the page for the length when it did not
        if (g != gen || duration > 1) return@launch
        val len = lens[l] ?: withContext(Dispatchers.IO) { lengthOf(l) }.also { if (it > 1) lens[l] = it }
        if (len > 1 && g == gen && duration == 0) { duration = len; onDurationKnown(); if (!metaReady && infoFile == null) buildQuality(null) }
    }
    lifecycleScope.launch {
        try {
            val f = job.await()
            if (g != gen) return@launch
            infoFile = f
            val j = withContext(Dispatchers.IO) { JSONObject(f.readText()) }
            val d = j.optInt("duration", 0)
            if (d > 1) { duration = d; onDurationKnown() }
            j.optString("title").takeIf { it.isNotEmpty() }?.let { ui.titleView.text = it }
            ui.metaView.text = if (duration > 0) getString(R.string.length_x, fmt(duration)) else getString(R.string.live_or_unknown_length)
            if (fullFile == null && !metaReady) buildQuality(j)
            val tu = j.optString("thumbnail")
            if (ui.thumb.drawable == null && tu.isNotEmpty()) {
                withContext(Dispatchers.IO) { bitmap(tu) }?.let { ui.thumb.setImageBitmap(it) }
            }
        } catch (e: Exception) {
            if (g == gen) ui.metaView.text = getString(R.string.couldn_t_read_details, msgOf(e, getString(R.string.err_unknown)))
        }
    }
}

internal fun MainActivity.quickPreview(l: String): Pair<String, Bitmap?>? = runCatching {
    val c = URL("https://www.youtube.com/oembed?format=json&url=" + Uri.encode(l)).openConnection() as HttpURLConnection
    c.connectTimeout = 4000
    c.readTimeout = 4000
    val j = JSONObject(c.inputStream.bufferedReader().readText())
    Pair(j.getString("title"), bitmap(j.optString("thumbnail_url")))
}.getOrNull()

/** Video length (seconds) straight from the YouTube page, so the trim slider works at once. */
internal fun MainActivity.lengthOf(l: String): Int {
    val id = Regex("""(?:v=|youtu\.be/|shorts/)([\w-]{11})""").find(l)?.groupValues?.get(1) ?: return 0
    return runCatching {
        val c = URL("https://m.youtube.com/watch?v=$id").openConnection() as HttpURLConnection
        c.connectTimeout = 5000
        c.readTimeout = 5000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
        c.setRequestProperty("Cookie", "SOCS=CAI; CONSENT=PENDING+987")
        val re = Regex("\"lengthSeconds\":\"(\\d+)\"")
        val sb = StringBuilder()
        c.inputStream.bufferedReader().use { r ->
            val buf = CharArray(16384)
            while (sb.length < 1_200_000) {
                val n = r.read(buf)
                if (n < 0) break
                sb.append(buf, 0, n)
                re.find(sb)?.let { return@runCatching it.groupValues[1].toInt() }
            }
        }
        0
    }.getOrDefault(0)
}

internal fun MainActivity.bitmap(u: String): Bitmap? =
    runCatching { URL(u).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull()

internal fun MainActivity.subCode() = when (ui.subGroup.checkedChipId) {
    R.id.sEn -> "en"; R.id.sAr -> "ar"; R.id.sFr -> "fr"; R.id.sEs -> "es"
    R.id.sOther -> customSub.ifEmpty { "en" }
    else -> ".*-orig"
}

/** The offered quality closest to [key] ("v720", "a_mp3_128", …): the exact one, or the best video not above that height. */
internal fun MainActivity.qualityKeyFor(key: String): String {
    if (qOpts.any { it.key == key }) return key
    val h = if (key.startsWith("f")) fmtH[key] else key.removePrefix("v").toIntOrNull()
    if (h == null) return bestVideoKey()
    val hs = qOpts.filter { !it.audio && it.fid.isEmpty() }.map { it.h }
    return "v" + (hs.filter { it <= h }.maxOrNull() ?: hs.minOrNull() ?: 360)
}

/** The highest standard video quality on offer: what is selected when nothing else fits. */
internal fun MainActivity.bestVideoKey(): String =
    qOpts.lastOrNull { !it.audio && it.fid.isEmpty() }?.key ?: qOpts.firstOrNull()?.key.orEmpty()

/** The options currently chosen in the sheet. */
internal fun MainActivity.currentPreset(): Preset = Preset(
    "", selKey, ui.precise.isChecked, ui.subsSwitch.isChecked, subCode(),
    ui.embedSubs.isChecked, ui.extrasOnly.isChecked, ui.sponsorCheck.isChecked
)

/** Applies a saved preset (or the options last used on this site) to the open sheet. */
internal fun MainActivity.applyPreset(p: Preset) {
    wantKey = p.quality
    selKey = qualityKeyFor(wantKey)
    if (qOpts.none { it.key == selKey }) selKey = bestVideoKey()
    ui.precise.isChecked = p.precise
    ui.subsSwitch.isChecked = p.subs
    when (p.subLang) {
        "en" -> ui.subGroup.check(R.id.sEn)
        "ar" -> ui.subGroup.check(R.id.sAr)
        "fr" -> ui.subGroup.check(R.id.sFr)
        "es" -> ui.subGroup.check(R.id.sEs)
        ".*-orig", "" -> ui.subGroup.check(R.id.sOrig)
        else -> {
            customSub = p.subLang
            ui.sOther.text = getString(R.string.other_with_code, customSub)
            ui.subGroup.check(R.id.sOther)
        }
    }
    ui.embedSubs.isChecked = p.embedSubs
    ui.extrasOnly.isChecked = p.subsOnly
    ui.sponsorCheck.isChecked = p.sponsor
    renderQuality()
    refreshTrimUi()
}

/** One chip per saved preset (tap to apply, long-press to delete) and a chip that saves the current options. */
internal fun MainActivity.renderPresets() {
    ui.presetBox.removeAllViews()
    for (p in Presets.load(prefs)) {
        ui.presetBox.addView(Chip(this).apply {
            text = p.name
            isCheckable = false
            setOnClickListener { applyPreset(p); say(getString(R.string.preset_applied, p.name)) }
            setOnLongClickListener { deletePresetDialog(p); true }
        })
    }
    ui.presetBox.addView(Chip(this).apply {
        text = getString(R.string.save_preset)
        isCheckable = false
        setOnClickListener { savePresetDialog() }
    })
}

internal fun MainActivity.savePresetDialog() {
    val et = EditText(this).apply { hint = getString(R.string.preset_name); setPadding(dp(24), dp(16), dp(24), dp(16)) }
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.save_preset)).setView(et)
        .setPositiveButton(getString(R.string.save)) { _, _ ->
            val name = et.text.toString().trim().take(30)
            if (name.isNotEmpty()) {
                Presets.save(prefs, currentPreset().copy(name = name))
                renderPresets()
                say(getString(R.string.preset_saved, name))
            }
        }
        .setNegativeButton(getString(R.string.cancel), null).show()
}

internal fun MainActivity.deletePresetDialog(p: Preset) {
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.delete_preset)).setMessage(p.name)
        .setPositiveButton(getString(R.string.delete)) { _, _ ->
            Presets.delete(prefs, p.name)
            renderPresets()
            say(getString(R.string.preset_deleted, p.name))
        }
        .setNegativeButton(getString(R.string.cancel), null).show()
}

internal fun MainActivity.enqueueFromSheet(force: Boolean = false, audioOnly: Boolean = false) {
    if (link.isEmpty()) return
    val trim = ui.trimSwitch.isChecked
    val (a, e) = trimRange()
    if (trim && e > 0 && e <= a) return say(getString(R.string.the_end_time_must))
    if (trim && duration > 0 && a >= duration) return say(getString(R.string.the_start_time_is))
    if (trim && duration > 0 && e > duration) return say(getString(R.string.the_end_time_is))
    val sub = if (ui.subsSwitch.isChecked) subCode() else null
    val picked = qOpts.firstOrNull { it.key == selKey } ?: prefChoice()
    // "Audio only": the audio format that is selected, otherwise M4A (or MP3 when Settings asks for MP3)
    val q = if (!audioOnly || picked.audio) picked else qOpts.firstOrNull { it.key == "a_m4a" } ?: audioChoice()
    val est = (q.size * clipFraction()).toLong()
    val free = runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes }.getOrDefault(Long.MAX_VALUE)
    if (!force && est > 0 && est * 1.1 > free) {
        MaterialAlertDialogBuilder(this).setTitle(getString(R.string.low_storage))
            .setMessage(getString(R.string.this_download_needs_about, fmtSize(est), fmtSize(free)))
            .setPositiveButton(getString(R.string.download_anyway)) { _, _ -> enqueueFromSheet(true) }
            .setNegativeButton(getString(R.string.cancel), null).show()
        return
    }
    val o = DL.Opts(q.audio, q.h, trim, a, e, ui.precise.isChecked, sub, ui.embedSubs.isChecked, true,
        (ui.extrasOnly.isChecked && sub != null), ui.sponsorCheck.isChecked, q.afmt, q.abr,
        name = cleanFileName(ui.fileName.text.toString()), fid = q.fid, fidAudio = q.fidAudio) // cover art is always embedded
    if (prefs.getBoolean("siteDefaults", true)) Presets.saveSite(prefs, siteOf(link), currentPreset())
    val dir = File(DL.tasksRoot(), UUID.randomUUID().toString()).apply { mkdirs() }
    val bmp = (ui.thumb.drawable as? BitmapDrawable)?.bitmap
    val useFull = fullFile?.takeIf { it.exists() }
    val quick = infoFile?.takeIf { it.exists() }
    // Reuse a finished read; otherwise wait for the read already running (the video is never read twice).
    // An exact stream needs the complete read: when it is still running, the download waits for it.
    val job = when {
        useFull != null -> null
        q.fid.isNotEmpty() -> fullJob ?: infoJob
        quick != null -> null
        else -> infoJob
    }
    val t = DL.Task(DL.nextId++, link, ui.titleView.text.toString(), bmp, o, job, useFull ?: quick, dir)
    t.duration = duration
    t.est = est
    if (Build.VERSION.SDK_INT >= 33 &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
    hideSheet()
    ui.root.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    DL.add(t)
    maybeAskBackground()
    Snackbar.make(ui.root, getString(R.string.added_to_downloads), Snackbar.LENGTH_LONG)
        .setAction(getString(R.string.view)) { ui.nav.selectedItemId = R.id.nav_downloads }.show()
}

internal fun MainActivity.vTitle(h: Int) = when (h) {
    144 -> getString(R.string.fast_144p) to getString(R.string.very_low_quality)
    240 -> getString(R.string.low_240p) to getString(R.string.small_size_low_quality)
    360 -> getString(R.string.normal_360p) to getString(R.string.normal_quality_small_file)
    480 -> getString(R.string.normal_480p) to getString(R.string.good_for_phones)
    720 -> getString(R.string.high_720p) to getString(R.string.clear_picture_fast_playback)
    1080 -> getString(R.string.high_1080p) to getString(R.string.full_hd_details)
    1440 -> getString(R.string.q_2k_1440p) to getString(R.string.sharp_on_big_screens)
    else -> getString(R.string.ultra_hd_2160p) to getString(R.string.ultra_hd_very_large)
}

internal fun MainActivity.vq(h: Int) = QOpt("v$h", "", "", 0, false, h, "m4a", "", "")

/** The default quality chosen in Settings. */
internal fun MainActivity.prefChoice(): QOpt = when (prefs.getInt("quality", 0).coerceIn(0, 8)) {
    1 -> vq(2160); 2 -> vq(1440); 3 -> vq(1080); 4 -> vq(720); 5 -> vq(480); 6 -> vq(360)
    7 -> QOpt("a_m4a", "", "", 0, true, 0, "m4a", "", "")
    8 -> QOpt("a_mp3_128", "", "", 0, true, 0, "mp3", "128K", "")
    else -> vq(2160)
}

/** Builds the list from the streams the video really has (or a default list while loading). */
internal fun MainActivity.buildQuality(j: JSONObject?) {
    val all = Qualities.streams(j?.optJSONArray("formats"), duration)
    val videos = all.filter { it.hasVideo }
    val audios = all.filter { it.hasAudio && !it.hasVideo }
    // streaming (m3u8) and "Premium" variants are not what a standard row downloads: they are left out of its size
    val clean = videos.filter { !it.hls && !it.premium }.ifEmpty { videos }
    val audioSize = Qualities.audioSize(audios)
    val list = ArrayList<QOpt>()
    val hs = if (clean.isNotEmpty()) Qualities.heights(clean) else listOf(144, 240, 360, 480, 720, 1080)
    for (h in hs) {
        val best = Qualities.pick(clean, h)
        var size = if (best == null) 0L else best.size + if (best.hasAudio) 0L else audioSize
        if (size > 0 && duration > 0) size = minOf(size, duration * (capMbps[h] ?: 80) * 125_000L) // sanity cap
        val (t, d) = vTitle(h)
        list += QOpt("v$h", t, d, size, false, h, "m4a", "", getString(R.string.section_video))
    }
    list += QOpt("a_m4a", getString(R.string.q_audio_m4a), getString(R.string.q_audio_m4a_desc), audioSize, true, 0, "m4a", "", getString(R.string.section_audio))
    list += QOpt("a_mp3_128", getString(R.string.q_mp3_128), getString(R.string.q_mp3_128_desc), duration * 16000L, true, 0, "mp3", "128K", getString(R.string.section_audio))
    list += QOpt("a_mp3_320", getString(R.string.q_mp3_320), getString(R.string.q_mp3_320_desc), duration * 40000L, true, 0, "mp3", "320K", getString(R.string.section_audio))
    // every stream the video really has, so any quality can be chosen
    for (s in Qualities.videosByQuality(videos)) {
        val details = listOfNotNull(
            Qualities.codecName(s.vcodec),
            Qualities.codecName(s.acodec).takeIf { s.hasAudio },
            s.tbr.takeIf { it > 0 }?.let { Qualities.bitrate(it) },
            "HLS".takeIf { s.hls },
            "Premium".takeIf { s.premium },
            "#${s.id}"
        ).joinToString(" · ")
        list += QOpt(
            "f${s.id}", Qualities.resolution(s), details, s.size + if (s.hasAudio) 0L else audioSize,
            false, s.res, "m4a", "", getString(R.string.section_streams), s.id, s.hasAudio
        )
    }
    for (s in Qualities.audiosByQuality(audios)) {
        val details = listOfNotNull("HLS".takeIf { s.hls }, "Premium".takeIf { s.premium }, "#${s.id}").joinToString(" · ")
        list += QOpt(
            "f${s.id}", "${Qualities.codecName(s.acodec)} ${Qualities.bitrate(s.tbr)}", details, s.size,
            true, 0, Qualities.audioFormat(s), "", getString(R.string.section_streams), s.id, true
        )
    }
    qOpts = list
    fmtH = videos.associate { "f${it.id}" to it.res }
    if (qOpts.none { it.key == selKey }) { // keep the user's choice when more qualities arrive
        selKey = qualityKeyFor(wantKey)
        if (qOpts.none { it.key == selKey }) selKey = bestVideoKey()
    }
    renderQuality()
}

/**
 * Draws the quality list: the standard rows, and (when "All formats" is on) one row for every stream of the
 * video. A stream the user picked stays visible in the short list.
 */
internal fun MainActivity.renderQuality() {
    ui.qualityBox.removeAllViews()
    qualityRows.clear()
    val showAll = prefs.getBoolean("allFormats", true)
    val rows = if (showAll) qOpts else qOpts.filter { it.fid.isEmpty() || it.key == selKey }
    val dim = MaterialColors.getColor(ui.qualityBox, com.google.android.material.R.attr.colorOnSurfaceVariant)
    var section = ""
    for (q in rows) {
        if (q.section != section) {
            section = q.section
            ui.qualityBox.addView(TextView(this).apply {
                text = section; textSize = 13f; setTextColor(dim); setPadding(dp(12), dp(12), dp(12), dp(2))
            })
        }
        val rb = MaterialRadioButton(this).apply { isClickable = false; isFocusable = false }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(this).apply {
            text = q.title; textSize = 15f; setTypeface(typeface, Typeface.BOLD)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        col.addView(TextView(this).apply {
            text = q.desc; textSize = 12f; setTextColor(dim)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        val sz = TextView(this).apply { textSize = 13f; setTextColor(dim) }
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setPadding(dp(8), dp(6), dp(12), dp(6))
            setOnClickListener { selectQuality(q.key) }
            addView(rb)
            addView(col, LinearLayout.LayoutParams(0, W, 1f).apply { marginStart = dp(4) })
            addView(sz)
        }
        qualityRows += QRow(q, row, rb, sz)
        ui.qualityBox.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, W))
    }
    updateQualitySelection()
    refreshSizes()
}

internal fun MainActivity.selectQuality(key: String) {
    selKey = key
    wantKey = key
    updateQualitySelection()
    refreshSizes()
}

/** Marks the selected row; nothing is rebuilt, so the list does not jump. */
private fun MainActivity.updateQualitySelection() {
    for (r in qualityRows) {
        val on = r.q.key == selKey
        r.rb.isChecked = on
        r.row.setBackgroundResource(if (on) R.drawable.bg_q_selected else R.drawable.bg_q_row)
    }
}

/** Share of the video that will be downloaded (1.0 = all of it). */
internal fun MainActivity.clipFraction(): Double {
    if (!ui.trimSwitch.isChecked || duration <= 1) return 1.0
    val end = if (selEnd > 0) selEnd else duration
    return ((end - selStart).coerceAtLeast(1)).toDouble() / duration
}

/** Sizes follow the trim: clip length / full length. */
internal fun MainActivity.refreshSizes() {
    if (!uiReady()) return
    val f = clipFraction()
    for (r in qualityRows) r.size.text = if (r.q.size > 0) (if (f < 0.999) "≈ " else "") + fmtSize((r.q.size * f).toLong()) else "—"
    val q = qOpts.firstOrNull { it.key == selKey }
    ui.sizeNote.text = when {
        q == null || q.size <= 0 -> ""
        f < 0.999 -> getString(R.string.clip_of_about, fmt(((if (selEnd > 0) selEnd else duration) - selStart).coerceAtLeast(1)), fmt(duration), fmtSize((q.size * f).toLong()))
        else -> getString(R.string.full_video_about, fmtSize(q.size))
    }
}

/** Fast path (about a second): YouTube's player API gives the length, title and every quality with exact sizes. */
internal fun MainActivity.loadFastMeta(l: String, g: Int) {
    lifecycleScope.launch {
        val m = withContext(Dispatchers.IO) { runCatching { FastMeta.get(l) }.getOrNull() }
        if (g != gen) return@launch
        if (m == null) { startFull(l, g); return@launch } // fallback: the slower yt-dlp read
        metaReady = true
        m.title.takeIf { it.isNotEmpty() }?.let { ui.titleView.text = it }
        if (m.duration > 1) { duration = m.duration; onDurationKnown() }
        ui.metaView.text = if (duration > 0) getString(R.string.length_x, fmt(duration)) else getString(R.string.live_or_unknown_length)
        buildQuality(JSONObject().put("formats", m.formats))
        // the quick list is on screen now; the complete list of streams follows in the background
        startFull(l, g)
        if (ui.thumb.drawable == null && m.thumb.isNotEmpty()) {
            withContext(Dispatchers.IO) { bitmap(m.thumb) }?.let { if (g == gen) ui.thumb.setImageBitmap(it) }
        }
    }
}

internal fun MainActivity.startFull(l: String, g: Int) {
    if (!DL.fastMode()) return
    ui.qualityNote.text = getString(R.string.loading_all_qualities)
    val t0 = System.currentTimeMillis()
    val fj = DL.infoFull(l)
    fullJob = fj
    lifecycleScope.launch {
        while (g == gen && !fj.isCompleted && ui.sheet.visibility == View.VISIBLE) {
            delay(1000)
            if (!fj.isCompleted) ui.qualityNote.text = getString(R.string.loading_all_qualities_s, ((System.currentTimeMillis() - t0) / 1000).toString())
        }
    }
    lifecycleScope.launch {
        try {
            val f = fj.await()
            if (g != gen) return@launch
            fullFile = f
            val j2 = withContext(Dispatchers.IO) { JSONObject(f.readText()) }
            val d = j2.optInt("duration", 0)
            if (d > 1 && duration <= 1) { duration = d; onDurationKnown() }
            buildQuality(j2)
            ui.qualityNote.text = ""
        } catch (e: Exception) {
            if (g == gen) ui.qualityNote.text = getString(R.string.only_the_quick_qualities)
        }
    }
}

internal fun MainActivity.onDurationKnown() {
    if (duration < 2) return
    ui.durBadge.text = fmt(duration)
    ui.durBadge.visibility = View.VISIBLE
    ui.range.valueFrom = 0f
    ui.range.valueTo = duration.toFloat()
    ui.range.stepSize = 0f
    ui.range.isEnabled = true
    selStart = selStart.coerceIn(0, duration - 1)
    if (selEnd <= selStart || selEnd > duration) selEnd = duration
    ui.range.values = listOf(selStart.toFloat(), selEnd.toFloat())
    if (typeFieldsReady() && ui.modeGroup.checkedButtonId == R.id.modeType) fillFields()
    refreshTrimUi()
}

internal fun MainActivity.applySel(a: Int, e: Int) {
    if (duration < 2) return
    selStart = a.coerceIn(0, duration - 1)
    selEnd = e.coerceIn(selStart + 1, duration)
    ui.range.values = listOf(selStart.toFloat(), selEnd.toFloat())
    refreshTrimUi()
}

internal fun MainActivity.refreshTrimUi() {
    val endText = if (selEnd > 0) fmt(selEnd) else getString(R.string.end_of_video)
    val clipText = if (selEnd > selStart) fmt(selEnd - selStart) else "—"
    val summary = getString(R.string.trim_summary, fmt(selStart), endText, clipText)
    ui.trimLabel.text = when {
        duration <= 1 && ui.modeGroup.checkedButtonId != R.id.modeType -> getString(R.string.loading_video_length)
        ui.modeGroup.checkedButtonId == R.id.modeType -> getString(R.string.trim_type_hint, summary)
        else -> summary
    }
    refreshSizes()
}

/** (startSeconds, endSeconds); end <= 0 means "until the end of the video". */
internal fun MainActivity.trimRange(): Pair<Int, Int> {
    if (ui.modeGroup.checkedButtonId == R.id.modeType) readFields()
    return Pair(selStart, selEnd)
}

internal fun MainActivity.buildTrimTools() {
    val startName = getString(R.string.start)
    val endName = getString(R.string.end)
    typeFields = timeRow(startName) + timeRow(endName)
    for ((name, isStart) in listOf(startName to true, endName to false)) {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(TextView(this).apply { text = name }, LinearLayout.LayoutParams(dp(52), W))
        for (d in listOf(-10, -1, 1, 10)) {
            val label = if (d > 0) getString(R.string.nudge_plus, d.toString()) else getString(R.string.nudge_minus, (-d).toString())
            row.addView(smallBtn(label) {
                if (isStart) applySel(selStart + d, selEnd) else applySel(selStart, selEnd + d)
            }, LinearLayout.LayoutParams(0, W, 1f).apply { marginStart = dp(4) })
        }
        ui.nudgeBox.addView(row)
    }
    val presets = LinearLayout(this)
    listOf<Pair<String, () -> Unit>>(
        getString(R.string.trim_reset) to { applySel(0, duration) }, getString(R.string.trim_first_30) to { applySel(0, 30) },
        getString(R.string.trim_first_60) to { applySel(0, 60) }, getString(R.string.trim_last_30) to { applySel(duration - 30, duration) }
    ).forEach { (t, action) ->
        presets.addView(smallBtn(t, action), LinearLayout.LayoutParams(0, W, 1f).apply { marginEnd = dp(4) })
    }
    ui.nudgeBox.addView(presets)
    typeFields.forEach { f ->
        f.doAfterTextChanged {
            if (!filling && ui.modeGroup.checkedButtonId == R.id.modeType) { readFields(); refreshTrimUi() }
        }
    }
}

internal fun MainActivity.smallBtn(t: String, onClick: () -> Unit) =
    MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        text = t; textSize = 12f; minWidth = 0; minimumWidth = 0; insetTop = 0; insetBottom = 0
        setPadding(0, 0, 0, 0)
        setOnClickListener { onClick() }
    }

internal fun MainActivity.timeRow(name: String): List<EditText> {
    val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    row.addView(TextView(this).apply { text = name }, LinearLayout.LayoutParams(dp(52), W))
    val fields = listOf("hh", "mm", "ss").mapIndexed { i, u ->
        if (i > 0) row.addView(TextView(this).apply { text = " : " })
        EditText(this).apply {
            hint = u
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(2))
            gravity = Gravity.CENTER
        }.also { row.addView(it, LinearLayout.LayoutParams(0, W, 1f)) }
    }
    ui.typeBox.addView(row)
    return fields
}

internal fun MainActivity.secs(i: Int): Int {
    val p = (0..2).map { typeFields[i + it].text.toString().toIntOrNull() ?: 0 }
    return p[0] * 3600 + p[1] * 60 + p[2]
}

internal fun MainActivity.readFields() {
    selStart = secs(0)
    val e = secs(3)
    selEnd = if (e > 0) e else duration
}

internal fun MainActivity.fillFields() {
    fun put(i: Int, t: Int) {
        val parts = if (t <= 0) listOf("", "", "") else listOf(t / 3600, t % 3600 / 60, t % 60).map { it.toString() }
        for (k in 0..2) typeFields[i + k].setText(parts[k])
    }
    filling = true
    put(0, selStart)
    put(3, selEnd)
    filling = false
}

internal fun MainActivity.openPlaylist(l: String) {
    if (!DL.ready) return say(getString(R.string.the_engine_is_still))
    say(getString(R.string.reading_the_playlist))
    lifecycleScope.launch {
        try {
            val (name, list) = withContext(Dispatchers.IO) { DL.playlist(l) }
            if (list.isEmpty()) { say(getString(R.string.the_playlist_is_empty)); return@launch }
            val checked = BooleanArray(list.size) { true }
            MaterialAlertDialogBuilder(this@openPlaylist).setTitle(getString(R.string.playlist_title, name, list.size.toString()))
                .setMultiChoiceItems(list.map { it.title }.toTypedArray(), checked) { _, i, c -> checked[i] = c }
                .setPositiveButton(getString(R.string.download_selected)) { _, _ ->
                    val sel = list.filterIndexed { i, _ -> checked[i] }
                    if (sel.isNotEmpty()) quickAdd(sel.map { it.url }, sel.map { it.title })
                }
                .setNegativeButton(getString(R.string.cancel), null).show()
        } catch (e: Exception) {
            say(getString(R.string.couldn_t_read_playlist, msgOf(e, getString(R.string.err_unknown))))
        }
    }
}

/** The audio format for one-tap audio downloads: MP3 when Settings asks for MP3, otherwise M4A. */
internal fun MainActivity.audioChoice(): QOpt =
    if (prefs.getInt("quality", 0) == 8) QOpt("a_mp3_128", "", "", 0, true, 0, "mp3", "128K", "")
    else QOpt("a_m4a", "", "", 0, true, 0, "m4a", "", "")

/** Adds links straight to the queue with the default quality (no sheet). */
internal fun MainActivity.quickAdd(urls: List<String>, titles: List<String> = emptyList(), audio: Boolean = false) {
    val q = if (audio) audioChoice() else prefChoice()
    urls.forEachIndexed { i, u ->
        val dir = File(DL.tasksRoot(), UUID.randomUUID().toString()).apply { mkdirs() }
        val o = DL.Opts(q.audio, q.h, false, 0, 0, prefs.getBoolean("precise", false), null, false, true, false, false, q.afmt, q.abr)
        DL.add(DL.Task(DL.nextId++, u, titles.getOrNull(i) ?: u, null, o, null, null, dir))
    }
    askNotif()
    maybeAskBackground()
    ui.root.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    Snackbar.make(ui.root, if (urls.size == 1) getString(R.string.added_to_downloads) else getString(R.string.added_n_downloads, urls.size.toString()), Snackbar.LENGTH_LONG)
        .setAction(getString(R.string.view)) { ui.nav.selectedItemId = R.id.nav_downloads }.show()
}

internal fun MainActivity.batchDialog(urls: List<String>) {
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.download_n_links, urls.size.toString()))
        .setMessage(getString(R.string.they_will_use_your))
        .setPositiveButton(getString(R.string.download_all)) { _, _ -> quickAdd(urls) }
        .setNeutralButton(getString(R.string.audio_only_btn)) { _, _ -> quickAdd(urls, audio = true) }
        .setNegativeButton(getString(R.string.cancel), null).show()
}
