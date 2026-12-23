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
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.khaledmmg.ytclip.databinding.ActivityMainBinding
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class MainActivity : AppCompatActivity() {

    internal lateinit var ui: ActivityMainBinding
    internal lateinit var tree: Renderer
    internal val W = ViewGroup.LayoutParams.WRAP_CONTENT
    internal var incognito = false              // browser incognito mode; never saved, so it is off at every start

    internal val vm by lazy { androidx.lifecycle.ViewModelProvider(this)[MainViewModel::class.java] }
    internal val sheetState get() = vm.sheet

    // download-sheet state (backed by MainViewModel so it survives configuration changes)
    internal var link get() = sheetState.link; set(v) { sheetState.link = v }
    internal var gen get() = sheetState.gen; set(v) { sheetState.gen = v }
    internal var duration get() = sheetState.duration; set(v) { sheetState.duration = v }
    internal var selStart get() = sheetState.selStart; set(v) { sheetState.selStart = v }
    internal var selEnd get() = sheetState.selEnd; set(v) { sheetState.selEnd = v }
    internal var infoFile get() = sheetState.infoFile; set(v) { sheetState.infoFile = v }
    internal var customSub get() = sheetState.customSub; set(v) { sheetState.customSub = v }
    private var night = false
    private var startTab = 0
    private var pasteRequest = false
    private var pasteAudio = false
    internal val suggestRun = Runnable { fetchSuggestions(ui.searchBox.text.toString().trim()) }
    internal val previews get() = vm.previews
    internal val lens get() = vm.lens
    internal val qualityRows get() = sheetState.qualityRows
    internal var fmtH get() = sheetState.fmtH; set(v) { sheetState.fmtH = v }
    internal var filling get() = sheetState.filling; set(v) { sheetState.filling = v }
    internal var qOpts get() = sheetState.qOpts; set(v) { sheetState.qOpts = v }
    internal var selKey get() = sheetState.selKey; set(v) { sheetState.selKey = v }
    internal var wantKey get() = sheetState.wantKey; set(v) { sheetState.wantKey = v }
    internal var infoJob get() = sheetState.infoJob; set(v) { sheetState.infoJob = v }
    internal var metaReady get() = sheetState.metaReady; set(v) { sheetState.metaReady = v }
    internal var infoFailed get() = sheetState.infoFailed; set(v) { sheetState.infoFailed = v }
    internal var listRank get() = sheetState.listRank; set(v) { sheetState.listRank = v }
    internal var listKnown get() = sheetState.listKnown; set(v) { sheetState.listKnown = v }
    internal var listSized get() = sheetState.listSized; set(v) { sheetState.listSized = v }
    internal var thumbUrl get() = sheetState.thumbUrl; set(v) { sheetState.thumbUrl = v }
    internal lateinit var typeFields: List<EditText>

    internal var browseUrl get() = vm.browseUrl; set(v) { vm.browseUrl = v }
    internal var pendingUrl get() = vm.pendingUrl; set(v) { vm.pendingUrl = v }
    internal var webReady = false                // the browser is set up the first time a site is opened
    private var sharedLinks = listOf<String>()
    private var lastClip = ""
    private var lastClipTs = -1L
    internal var sheetGen get() = sheetState.sheetGen; set(v) { sheetState.sheetGen = v }
    internal val urlThumbs get() = vm.urlThumbs

    /** Loads a thumbnail from the web off the main thread; [done] runs on the main thread (null when it failed). */
    internal fun loadThumb(url: String, done: (Bitmap?) -> Unit) {
        urlThumbs.get(url)?.let { done(it); return }
        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) { runCatching { bitmap(url, 256) }.getOrNull() }
            if (bmp != null) urlThumbs.put(url, bmp)
            done(bmp)
        }
    }
    internal val prefs by lazy { getSharedPreferences("ytclip", MODE_PRIVATE) }

    internal val defaultSites = listOf(
        "YouTube" to "https://m.youtube.com", "Facebook" to "https://m.facebook.com",
        "Instagram" to "https://www.instagram.com", "TikTok" to "https://www.tiktok.com", "X" to "https://x.com"
    )
    /** The tabs of the browser: the built-in sites followed by the ones the user added. */
    internal var sites = defaultSites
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
    private val warmed get() = vm.warmed
    /**
     * Reads what the sheet shows first, before it is opened: the title and the thumbnail from
     * YouTube's public pages, and the list with the real sizes from its player API. When that has
     * no answer, yt-dlp reads the video with one client (a few seconds), so the sheet opens with
     * its list ready. The complete read, which takes a minute, is left to the sheet, which starts
     * it only when the list is poor.
     */
    internal fun warm(l: String) {
        // the same video is read once, however often the page is opened or the link pasted again
        if (!DL.ready || !ytRe.containsMatchIn(l) || !warmed.add(l)) return
        Thread { runCatching { quickPreview(l) }.getOrNull()?.let { previews[l] = it } }.start()
        Thread {
            if (runCatching { FastMeta.get(l) }.getOrNull() == null) {
                runCatching { lengthOf(l) }.getOrNull()?.takeIf { it > 1 }?.let { lens[l] = it }
                runCatching { DL.quickInfo(l) }
            }
        }.start()
    }
    internal val prefetch = Runnable { warm(browseUrl) }

    // =====================  lifecycle  =====================

    override fun onCreate(savedInstanceState: Bundle?) {
        DL.attach(this)
        installCrashHandler()
        // The player client list lost its second entry (Android VR no longer works): keep what the user chose.
        if (!prefs.getBoolean("pclientV2", false)) {
            val pc = prefs.getInt("pclient", 0)
            prefs.edit().putBoolean("pclientV2", true).putInt("pclient", if (pc >= 2) pc - 1 else 0).apply()
        }
        // The language chosen in Settings. AppCompat applies it to this process; below Android 13 the system
        // does not keep it, so it is stored in the settings and applied again at every start.
        val wantLang = prefs.getString("lang", "").orEmpty()
        if (AppCompatDelegate.getApplicationLocales().toLanguageTags() != wantLang) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(wantLang))
        }
        night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        var bgIdx = prefs.getInt("bg", DEFAULT_MODE)
        if (bgIdx == 4) bgIdx = if (night) DEFAULT_BG else 3 // "Auto" follows the system; dark uses midnight blue
        val id = resources.getIdentifier("YtTheme_${bgIdx}_${prefs.getInt("accent", DEFAULT_ACCENT)}", "style", packageName)
        if (id != 0) setTheme(id)
        super.onCreate(savedInstanceState)
        ui = ActivityMainBinding.inflate(layoutInflater)
        setContentView(ui.root)
        handleShare(intent)
        sites = defaultSites + CustomSites.load()
        setupBrowse(); setupSheet(); buildTrimTools(); setupTree()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    tree.playerOpen -> tree.back() // the player lies over the screens: it closes first
                    ui.sheet.visibility == View.VISIBLE -> hideSheet()
                    tree.back() -> Unit // the core went back: the picked files, then the first tab
                    ui.web.visibility == View.VISIBLE && ui.web.canGoBack() -> ui.web.goBack()
                    ui.web.visibility == View.VISIBLE -> ui.tabs.getTabAt(0)?.select()
                    else -> finish()
                }
            }
        })
        DL.onChange = { tree.refreshSoon() } // a download moved on: the core draws the screens again
        DL.onSaved = { tree.filesNow() }     // a file was saved: the library is read again
        DL.onStatus = { say(it, false) }
        showLastCrash()
        ui.logo.text = SpannableString("YtClip").apply {
            setSpan(ForegroundColorSpan(MaterialColors.getColor(ui.root, androidx.appcompat.R.attr.colorPrimary)), 0, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        fadeIn(ui.homePane)
        if (startTab != 0) { tree.select(startTab); startTab = 0 }
        DL.boot(this) { err ->
            if (err != null) say(getString(R.string.startup_failed, err))
            else {
                say(getString(R.string.ready_paste_a_link), false)
                if (sharedLinks.isNotEmpty()) openShared()
                if (pasteRequest && hasWindowFocus()) doPaste()
                if (pasteAudio && hasWindowFocus()) doPasteAudio()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val n = (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        if (prefs.getInt("bg", DEFAULT_MODE) == 4 && n != night) recreate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
        if (DL.ready) {
            if (sharedLinks.isNotEmpty()) openShared()
            if (pasteRequest && hasWindowFocus()) doPaste()
            if (pasteAudio && hasWindowFocus()) doPasteAudio()
        }
        if (startTab != 0) { tree.select(startTab); startTab = 0 }
    }

    /** Links that came from Share or from opening a link with YtClip: one opens the sheet, several open the batch dialog. */
    private fun openShared() {
        val links = sharedLinks
        sharedLinks = emptyList()
        if (links.size > 1) batchDialog(links) else if (links.size == 1) openSheet(links[0])
    }

    private fun handleShare(i: Intent?) {
        when (i?.action) {
            Intent.ACTION_SEND -> {
                val text = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                sharedLinks = allUrls(text)
                if (sharedLinks.isEmpty() && text.isNotBlank()) say(getString(R.string.there_is_no_link))
            }
            Intent.ACTION_VIEW -> sharedLinks = listOfNotNull(i.dataString?.takeIf { it.isNotBlank() })
            "$packageName.OPEN_DOWNLOADS" -> startTab = R.id.nav_downloads
            "$packageName.PASTE" -> pasteRequest = true
            "$packageName.PASTE_AUDIO" -> pasteAudio = true
        }
    }

    override fun onResume() {
        super.onResume()
        // opening the app resets Android's foreground-service timer, so downloads stopped by the background limit continue
        if (DL.ready) DL.onAppForeground()
        tree.refresh() // rows such as the background permission may have changed while the app was away
        if (tree.playerOpen) tree.playerResume() // a file that was playing when the app left goes on
    }

    override fun onPause() {
        super.onPause()
        if (treeReady() && tree.playerOpen && !isInPictureInPictureMode) tree.playerPause()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (treeReady() && tree.playerOpen && prefs.getBoolean("pipAuto", false)) {
            enterPip()
        }
    }

    internal fun enterPip() {
        if (!treeReady() || !tree.playerOpen) return
        runCatching {
            val params = android.app.PictureInPictureParams.Builder().build()
            enterPictureInPictureMode(params)
        }
    }

    override fun onDestroy() {
        DL.onChange = null
        DL.onSaved = null
        DL.onStatus = null
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && pasteRequest && DL.ready) { doPaste(); return }
        if (hasFocus && pasteAudio && DL.ready) { doPasteAudio(); return }
        if (!hasFocus || !DL.ready || tree.tab() != R.id.nav_browse || ui.sheet.visibility == View.VISIBLE) return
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

    /** From the "Paste & download audio" launcher shortcut: the link in the clipboard is queued as audio. */
    private fun doPasteAudio() {
        pasteAudio = false
        val u = extractUrl(clipText())
        if (u.isNotEmpty()) quickAdd(listOf(u), audio = true) else say(getString(R.string.there_is_no_link))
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
    internal fun treeReady() = ::tree.isInitialized
    internal fun typeFieldsReady() = ::typeFields.isInitialized
}
