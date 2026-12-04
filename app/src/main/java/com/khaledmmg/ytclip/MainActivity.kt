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
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.khaledmmg.ytclip.databinding.ActivityMainBinding
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : AppCompatActivity() {

    internal lateinit var ui: ActivityMainBinding
    internal val W = ViewGroup.LayoutParams.WRAP_CONTENT
    internal var items = listOf<Item>()
    internal var showQueue = true

    // download-sheet state
    internal var link = ""
    internal var gen = 0
    internal var duration = 0
    internal var selStart = 0
    internal var selEnd = 0 // 0 = until the end of the video
    internal var infoFile: File? = null
    internal var customSub = ""
    private var night = false
    internal var peakBps = 0L
    internal var sumBps = 0L
    internal var cntBps = 0
    private var startTab = 0
    private var pasteRequest = false
    internal var group: LinearLayout? = null
    internal val suggestRun = Runnable { fetchSuggestions(ui.searchBox.text.toString().trim()) }
    internal val previews = HashMap<String, Pair<String, Bitmap?>>()
    internal val lens = HashMap<String, Int>()
    internal var allItems = listOf<Item>()
    internal val sizeViews = ArrayList<Pair<QOpt, TextView>>()
    internal var filling = false
    internal val capMbps = mapOf(144 to 1, 240 to 2, 360 to 3, 480 to 5, 720 to 10, 1080 to 20, 1440 to 40, 2160 to 80)
    internal var qOpts = listOf<QOpt>()
    internal var selKey = ""
    internal var wantKey = "" // the quality the user (or a preset) asked for; the closest offered one is selected
    internal var fullFile: File? = null
    internal var infoJob: Deferred<File>? = null
    internal var metaReady = false
    internal lateinit var typeFields: List<EditText>

    internal var browseUrl = ""
    internal var pendingUrl: String? = null
    private var sharedLink = ""
    private var lastClip = ""
    private var lastClipTs = -1L
    internal var sheetGen = 0
    internal val refreshers = mutableListOf<() -> Unit>()
    internal val thumbCache = LruCache<Uri, Bitmap>(60)
    internal lateinit var taskAdapter: TaskAdapter
    internal lateinit var fileAdapter: FileAdapter
    internal var taskRows = listOf<TaskRow>()
    internal val prefs by lazy { getSharedPreferences("ytclip", MODE_PRIVATE) }

    internal val sites = listOf(
        "YouTube" to "https://m.youtube.com", "Facebook" to "https://m.facebook.com",
        "Instagram" to "https://www.instagram.com", "TikTok" to "https://www.tiktok.com", "X" to "https://x.com"
    )
    internal val bgPreview = listOf(0xFF0F0F10, 0xFF000000, 0xFF080C1C, 0xFFF5F5F7).map { it.toInt() }
    internal val accents = listOf(
        0xFFFFD60A, 0xFF2F80FF, 0xFF00E676, 0xFFFF3B3B, 0xFF8B5CFF,
        0xFFFF7A00, 0xFFFF2E88, 0xFF00D9FF, 0xFFB6FF00, 0xFFE040FB
    ).map { it.toInt() }
    internal val ytRe = Regex("""(youtube\.com/(watch|shorts)|youtu\.be/)""")

    internal val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    internal val pickCookies = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { DL.importCookies(uri) }
                .onSuccess { ok ->
                    if (ok) { updateAccountIcon(); refreshSettings(); say(getString(R.string.cookies_imported)) }
                    else say(getString(R.string.not_a_cookies_file))
                }
                .onFailure { say(getString(R.string.couldn_t_import, it.message)) }
        }
    }
    internal val saveSettings = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching { SettingsBackup.write(this, uri) }
            .onSuccess { say(getString(R.string.saved_settings, it.toString())) }
            .onFailure { say(getString(R.string.couldn_t_save, msgOf(it, getString(R.string.err_unknown)))) }
    }
    internal val loadSettings = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching { SettingsBackup.read(this, uri) }
            .onSuccess { say(getString(R.string.restored_settings, it.toString())); recreate() }
            .onFailure { say(getString(R.string.couldn_t_restore, msgOf(it, getString(R.string.err_unknown)))) }
    }
    internal val prefetch = Runnable {
        if (DL.ready && ytRe.containsMatchIn(browseUrl)) {
            DL.info(browseUrl)
            Thread { runCatching { FastMeta.get(browseUrl) } }.start()
        }
    }

    // =====================  lifecycle  =====================

    override fun onCreate(savedInstanceState: Bundle?) {
        DL.attach(this)
        installCrashHandler()
        night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        var bgIdx = prefs.getInt("bg", DEFAULT_MODE)
        if (bgIdx == 4) bgIdx = if (night) DEFAULT_BG else 3 // "Auto" follows the system; dark uses midnight blue
        val id = resources.getIdentifier("YtTheme_${bgIdx}_${prefs.getInt("accent", DEFAULT_ACCENT)}", "style", packageName)
        if (id != 0) setTheme(id)
        super.onCreate(savedInstanceState)
        ui = ActivityMainBinding.inflate(layoutInflater)
        setContentView(ui.root)
        handleShare(intent)
        setupBrowse(); setupSheet(); buildTrimTools(); setupDownloads(); setupSettings()

        ui.nav.setOnItemSelectedListener { item ->
            val target = when (item.itemId) {
                R.id.nav_downloads -> ui.downloadsPane
                R.id.nav_settings -> ui.settingsPane
                else -> ui.browsePane
            }
            listOf(ui.browsePane, ui.downloadsPane, ui.settingsPane).forEach { if (it !== target) it.visibility = View.GONE }
            if (target.visibility != View.VISIBLE) fadeIn(target)
            if (item.itemId == R.id.nav_downloads) { refreshTasks(); loadFiles() }
            if (item.itemId == R.id.nav_settings) refreshSettings()
            true
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    ui.sheet.visibility == View.VISIBLE -> hideSheet()
                    ui.nav.selectedItemId != R.id.nav_browse -> ui.nav.selectedItemId = R.id.nav_browse
                    ui.web.visibility == View.VISIBLE && ui.web.canGoBack() -> ui.web.goBack()
                    ui.web.visibility == View.VISIBLE -> ui.tabs.getTabAt(0)?.select()
                    else -> finish()
                }
            }
        })
        DL.onChange = { refreshTasks() }
        DL.onSaved = { loadFiles() }
        showLastCrash()
        ui.logo.text = SpannableString("YtClip").apply {
            setSpan(ForegroundColorSpan(MaterialColors.getColor(ui.root, com.google.android.material.R.attr.colorPrimary)), 0, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        fadeIn(ui.homePane)
        if (startTab != 0) { ui.nav.selectedItemId = startTab; startTab = 0 }
        startSpeedMeter()
        DL.boot(this, { say(it, false) }) { err ->
            if (err != null) say(getString(R.string.startup_failed, err))
            else {
                say(getString(R.string.ready_paste_a_link), false)
                if (sharedLink.isNotEmpty()) openSheet(sharedLink)
                if (pasteRequest && hasWindowFocus()) doPaste()
            }
        }
        refreshTasks()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val n = (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        if (prefs.getInt("bg", DEFAULT_MODE) == 4 && n != night) recreate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
        if (sharedLink.isNotEmpty() && DL.ready) openSheet(sharedLink)
        if (startTab != 0) { ui.nav.selectedItemId = startTab; startTab = 0 }
    }

    private fun handleShare(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) sharedLink = extractUrl(i.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
        else if (i?.action == Intent.ACTION_VIEW) sharedLink = i.dataString.orEmpty()
        else if (i?.action == "$packageName.OPEN_DOWNLOADS") startTab = R.id.nav_downloads
        else if (i?.action == "$packageName.PASTE") pasteRequest = true
    }

    override fun onResume() {
        super.onResume()
        // opening the app resets Android's foreground-service timer, so downloads parked by the background limit continue
        if (DL.ready) DL.onAppForeground()
    }

    override fun onDestroy() {
        DL.onChange = null
        DL.onSaved = null
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && pasteRequest && DL.ready) { doPaste(); return }
        if (!hasFocus || !DL.ready || ui.nav.selectedItemId != R.id.nav_browse || ui.sheet.visibility == View.VISIBLE) return
        if (!prefs.getBoolean("clipwatch", true)) return // optional: Settings > Optional features
        // Read the clipboard only when its content changed since the last look (Android shows a toast on every read).
        val desc = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClipDescription ?: return
        val ts = desc.timestamp
        if (ts > 0L && ts == lastClipTs) return
        lastClipTs = ts
        val u = extractUrl(clipText())
        if (u.isNotEmpty() && u != lastClip && u != link &&
            Regex("""youtu|facebook|fb\.watch|instagram|tiktok|twitter|x\.com""").containsMatchIn(u)
        ) {
            lastClip = u
            Snackbar.make(ui.root, getString(R.string.link_copied_download_it), Snackbar.LENGTH_LONG).setAction(getString(R.string.open)) { openSheet(u) }.show()
        }
    }

    /** From the "Paste & download" launcher shortcut. */
    private fun doPaste() {
        pasteRequest = false
        val u = extractUrl(clipText())
        if (u.isNotEmpty()) openSheet(u) else say(getString(R.string.there_is_no_link))
    }

    // =====================  notifications, crash report  =====================

    internal fun askNotif() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** If the app ever crashes, the next launch shows the error so it can be shared and fixed. */
    private fun installCrashHandler() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { th, e ->
            runCatching {
                File(filesDir, "crash.txt").writeText("${Build.MODEL} · Android ${Build.VERSION.RELEASE}\n" + e.stackTraceToString().take(6000))
            }
            prev?.uncaughtException(th, e)
        }
    }

    private fun showLastCrash() {
        val f = File(filesDir, "crash.txt")
        if (!f.exists()) return
        val text = runCatching { f.readText() }.getOrDefault("")
        f.delete()
        if (text.isEmpty()) return
        MaterialAlertDialogBuilder(this).setTitle(getString(R.string.crash_title))
            .setMessage(text.take(2500))
            .setPositiveButton(getString(R.string.share_report)) { _, _ -> shareText(text) }
            .setNegativeButton(getString(R.string.dismiss), null).show()
    }

    // =====================  shared state checks  =====================

    internal fun uiReady() = ::ui.isInitialized
    internal fun typeFieldsReady() = ::typeFields.isInitialized
    internal fun adaptersReady() = ::taskAdapter.isInitialized
}
