/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.util.TypedValue
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * The Browse tab: the built-in browser, search suggestions, recent searches, the theme picker,
 * custom sites, incognito mode, the link grabber and the Google account dialogs.
 */

// =====================  theme picker  =====================

internal fun MainActivity.themeDialog() {
    val onSurface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, 0)
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
    var dlg: androidx.appcompat.app.AlertDialog? = null
    fun choose(key: String, i: Int) { prefs.edit().putInt(key, i).apply(); dlg?.dismiss(); recreate() }
    fun label(t: String) = TextView(this).apply { text = t; alpha = 0.7f; setPadding(0, dp(14), 0, dp(6)) }
    fun dot(color: Int, selected: Boolean, tap: () -> Unit) = View(this).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(dp(if (selected) 3 else 1), if (selected) onSurface else 0x66888888)
        }
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) }
        setOnClickListener { tap() }
    }
    box.addView(label(getString(R.string.background_theme_label)))
    val bgRow = LinearLayout(this)
    bgPreview.forEachIndexed { i, c -> bgRow.addView(dot(c, prefs.getInt("bg", DEFAULT_MODE) == i) { choose("bg", i) }) }
    bgRow.addView(dot(0xFF8E8E93.toInt(), prefs.getInt("bg", DEFAULT_MODE) == 4) { choose("bg", 4) }.also { v ->
        (v.background as GradientDrawable).apply {
            orientation = GradientDrawable.Orientation.LEFT_RIGHT
            setColors(intArrayOf(0xFF0F0F10.toInt(), 0xFF0F0F10.toInt(), 0xFFF5F5F7.toInt(), 0xFFF5F5F7.toInt()), floatArrayOf(0f, 0.5f, 0.5f, 1f))
        }
    })
    box.addView(bgRow)
    box.addView(label(getString(R.string.accent_color)))
    for (r in 0..1) {
        val row = LinearLayout(this)
        for (k in 0..4) {
            val i = r * 5 + k
            row.addView(dot(accents[i], prefs.getInt("accent", DEFAULT_ACCENT) == i) { choose("accent", i) })
        }
        box.addView(row)
    }
    box.addView(MaterialSwitch(this).apply {
        text = getString(R.string.animations); isChecked = anim()
        setOnCheckedChangeListener { _, c -> prefs.edit().putBoolean("anim", c).apply() }
    })
    dlg = MaterialAlertDialogBuilder(this).setTitle(getString(R.string.theme)).setView(box).setPositiveButton(getString(R.string.done), null).show()
}

// =====================  BROWSE  =====================

internal fun MainActivity.setupBrowse() {
    ui.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
        override fun onTabSelected(tab: TabLayout.Tab?) { showSite(tab?.position ?: 0) }
        override fun onTabUnselected(tab: TabLayout.Tab?) {}
        override fun onTabReselected(tab: TabLayout.Tab?) { if ((tab?.position ?: 0) > 0) showSite(tab!!.position) }
    })
    renderSites()
    ui.searchGo.setOnClickListener { submitSearch() }
    ui.searchBox.doAfterTextChanged { ui.root.removeCallbacks(suggestRun); ui.root.postDelayed(suggestRun, 250) }
    ui.searchBox.setOnFocusChangeListener { _, f -> if (f) fetchSuggestions(ui.searchBox.text.toString().trim()) }
    ui.searchBox.setOnEditorActionListener { _, action, _ ->
        if (action == EditorInfo.IME_ACTION_SEARCH) { submitSearch(); true } else false
    }
    ui.pasteBtn.setOnClickListener {
        val t = clipText()
        if (t.isNotEmpty()) { ui.searchBox.setText(extractUrl(t).ifEmpty { t }); submitSearch() }
    }
    ui.dlFab.setOnClickListener { openSheet(browseUrl) }
    ui.grabFab.setOnClickListener { grabLinks() }
    ui.accountBtn.setOnClickListener { accountDialog() }
    ui.themeBtn.setOnClickListener { themeDialog() }
    ui.incognitoBtn.setOnClickListener { setIncognito(!incognito) }

    // reading the cookies starts the browser engine: do it after the first frame, not while the app opens
    ui.root.post { updateAccountIcon() }
}

/** Sets the browser up the first time a site is opened, so the start of the app does not wait for it. */
internal fun MainActivity.ensureWeb() {
    if (webReady) return
    webReady = true
    val ua = WebSettings.getDefaultUserAgent(this).replace("; wv", "").replace(Regex("""Version/\d+\.\d+\s"""), "")
    ui.web.settings.apply { javaScriptEnabled = true; domStorageEnabled = true; userAgentString = ua }
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(ui.web, true)
    ui.web.webViewClient = object : WebViewClient() {
        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) { onBrowse(url) }
        // drop ad and tracker requests: pages load faster and cleaner
        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            val u = request?.url?.toString().orEmpty()
            val ad = listOf("doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.", "pagead2.", "/pagead/")
            return if (ad.any { it in u }) WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
            else super.shouldInterceptRequest(view, request)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            CookieManager.getInstance().flush()
            updateAccountIcon()
        }
    }
}

/** (Re)builds the site tabs and the chips on the home screen from [sites]. */
internal fun MainActivity.renderSites() {
    ui.tabs.removeAllTabs()
    ui.tabs.addTab(ui.tabs.newTab().setText(getString(R.string.home)))
    sites.forEach { ui.tabs.addTab(ui.tabs.newTab().setText(it.first)) }
    ui.siteChips.removeAllViews()
    val custom = CustomSites.load(prefs).map { it.first }
    sites.forEachIndexed { i, s ->
        ui.siteChips.addView(Chip(this).apply {
            text = s.first
            setOnClickListener { goWeb(i + 1, null) }
            if (s.first in custom) setOnLongClickListener { removeSiteDialog(s.first); true } // long-press removes an added site
        })
    }
    ui.siteChips.addView(Chip(this).apply {
        text = getString(R.string.add_site)
        setOnClickListener { addSiteDialog() }
    })
}

/** Adds a site tab to the browser. */
internal fun MainActivity.addSiteDialog() {
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val name = EditText(this).apply { hint = getString(R.string.site_name); setPadding(dp(24), dp(16), dp(24), dp(8)) }
    val url = EditText(this).apply { hint = getString(R.string.site_address); setPadding(dp(24), dp(8), dp(24), dp(16)) }
    box.addView(name); box.addView(url)
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.add_site)).setView(box)
        .setPositiveButton(getString(R.string.save)) { _, _ ->
            val added = CustomSites.add(prefs, name.text.toString(), url.text.toString())
            if (added == null) {
                say(getString(R.string.site_invalid))
            } else {
                sites = defaultSites + added
                renderSites()
                say(getString(R.string.site_added, name.text.toString().trim().take(20)))
            }
        }
        .setNegativeButton(getString(R.string.cancel), null).show()
}

internal fun MainActivity.removeSiteDialog(name: String) {
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.remove_site, name))
        .setPositiveButton(getString(R.string.delete)) { _, _ ->
            sites = defaultSites + CustomSites.remove(prefs, name)
            renderSites()
            say(getString(R.string.site_removed, name))
        }
        .setNegativeButton(getString(R.string.cancel), null).show()
}

internal fun MainActivity.showSite(pos: Int) {
    if (pos == 0) {
        ui.web.visibility = View.GONE
        ui.dlFab.hide()
        ui.grabFab.hide()
        fadeIn(ui.homePane)
    } else {
        ensureWeb()
        ui.homePane.visibility = View.GONE
        fadeIn(ui.web)
        ui.web.loadUrl(pendingUrl ?: sites[pos - 1].second)
        pendingUrl = null
    }
    // while a site is open the theme button makes room for the incognito button
    ui.incognitoBtn.visibility = if (pos != 0 || incognito) View.VISIBLE else View.GONE
    ui.themeBtn.visibility = if (pos != 0 || !incognito) View.VISIBLE else View.GONE
}

internal fun MainActivity.goWeb(tab: Int, url: String?) {
    pendingUrl = url
    ui.nav.selectedItemId = R.id.nav_browse
    if (ui.tabs.selectedTabPosition == tab) showSite(tab) else ui.tabs.getTabAt(tab)?.select()
}

/**
 * Incognito mode: the browser sends and accepts no cookies (so nothing is signed in), the page history is
 * cleared and searches are not remembered. Downloads started meanwhile do not use the account either.
 */
internal fun MainActivity.setIncognito(on: Boolean) {
    incognito = on
    DL.incognito = on
    val cm = CookieManager.getInstance()
    cm.setAcceptCookie(!on)
    cm.setAcceptThirdPartyCookies(ui.web, !on)
    ui.web.clearHistory() // nothing typed or visited stays behind
    val attr = if (on) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorOnSurfaceVariant
    ui.incognitoBtn.imageTintList = ColorStateList.valueOf(MaterialColors.getColor(ui.root, attr))
    val pos = ui.tabs.selectedTabPosition
    ui.incognitoBtn.visibility = if (pos != 0 || on) View.VISIBLE else View.GONE
    ui.themeBtn.visibility = if (pos != 0 || !on) View.VISIBLE else View.GONE
    say(getString(if (on) R.string.incognito_on else R.string.incognito_off))
}

/** Collects every video link on the open page and offers them as a batch. */
internal fun MainActivity.grabLinks() {
    val re = if (ytRe.containsMatchIn(browseUrl)) """(youtube\.com\/(watch|shorts)|youtu\.be\/)"""
    else """(^|\/)(video|videos|watch|reel|reels|shorts|clip|clips|tv|status|posts)(\/|\?|$)|[?&]v="""
    val js = "(function(){var o=[],s={},re=/" + re + "/;var a=document.querySelectorAll('a[href]');" +
        "for(var i=0;i<a.length;i++){var h=a[i].href||'';if(re.test(h)&&!s[h]){s[h]=1;o.push(h)}}" +
        "return JSON.stringify(o.slice(0,200))})()"
    ui.web.evaluateJavascript(js) { res ->
        // the script returns a string, so the result is a JSON string that itself holds the array
        val urls = runCatching {
            val inner = JSONArray(res).getString(0)
            val arr = JSONArray(inner)
            (0 until arr.length()).map { arr.getString(it) }
        }.getOrDefault(emptyList())
        if (urls.isEmpty()) say(getString(R.string.no_links_on_page)) else batchDialog(urls)
    }
}

internal fun MainActivity.submitSearch() {
    val t = ui.searchBox.text.toString().trim()
    if (t.isEmpty()) return
    (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(ui.searchBox.windowToken, 0)
    val u = extractUrl(t)
    ui.searchBox.clearFocus()
    ui.suggestBox.visibility = View.GONE
    if (u.isEmpty()) addRecent(t)
    val urls = Regex("""https?://\S+""").findAll(t).map { it.value }.toList()
    if (urls.size > 1) batchDialog(urls)
    else if (u.isNotEmpty()) openSheet(u)
    else goWeb(1, "https://m.youtube.com/results?search_query=" + Uri.encode(t))
}

internal fun MainActivity.onBrowse(u: String?) {
    browseUrl = u.orEmpty()
    val yt = ytRe.containsMatchIn(browseUrl)
    val other = !browseUrl.contains("youtube.com") && !browseUrl.contains("google.") &&
        Regex("""https?://[^/]+/.+""").containsMatchIn(browseUrl)
    val browsing = ui.web.visibility == View.VISIBLE
    if (browsing && (yt || other)) ui.dlFab.show() else ui.dlFab.hide()
    if (browsing) ui.grabFab.show() else ui.grabFab.hide()
    // start reading the video's details while the user is still watching, so Download is instant
    ui.root.removeCallbacks(prefetch)
    ui.root.removeCallbacks(prefetchFull)
    if (yt) { ui.root.postDelayed(prefetch, 1500); ui.root.postDelayed(prefetchFull, 6000) }
}

internal fun MainActivity.clipText(): String {
    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
}

// =====================  GOOGLE ACCOUNT  =====================

internal fun MainActivity.updateAccountIcon() {
    // never pass null here: it would strip the icon's own tint and leave a black icon on a dark bar
    val attr = if (DL.linked()) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorOnSurfaceVariant
    ui.accountBtn.imageTintList = ColorStateList.valueOf(MaterialColors.getColor(ui.root, attr))
}

internal fun MainActivity.accountDialog() {
    if (DL.linked()) {
        MaterialAlertDialogBuilder(this).setTitle(getString(R.string.google_account_linked))
            .setMessage(getString(R.string.downloads_can_use_your))
            .setPositiveButton(getString(R.string.close), null)
            .setNegativeButton(getString(R.string.sign_out)) { _, _ -> DL.signOut(); updateAccountIcon(); refreshSettings(); say(getString(R.string.signed_out)) }.show()
    } else {
        MaterialAlertDialogBuilder(this).setTitle(getString(R.string.link_your_google_account))
            .setMessage(getString(R.string.sign_in_to_youtube))
            .setPositiveButton(getString(R.string.sign_in)) { _, _ ->
                goWeb(1, "https://accounts.google.com/ServiceLogin?service=youtube&hl=en&continue=" + Uri.encode("https://m.youtube.com/"))
            }
            .setNeutralButton(getString(R.string.import_cookies_txt)) { _, _ -> pickCookies.launch(arrayOf("*/*")) }
            .setNegativeButton(getString(R.string.cancel), null).show()
    }
}

// =====================  search suggestions, recent searches, rename, paste  =====================

internal fun MainActivity.recents(): List<String> = (prefs.getString("recents", "") ?: "").split("\n").filter { it.isNotBlank() }

internal fun MainActivity.addRecent(t: String) {
    if (incognito) return // nothing is remembered in incognito mode
    val l = (listOf(t) + recents().filter { !it.equals(t, ignoreCase = true) }).take(8)
    prefs.edit().putString("recents", l.joinToString("\n")).apply()
}

internal fun MainActivity.rowView(text: String, dim: Boolean = false, onTap: () -> Unit): TextView {
    val tv = TypedValue()
    theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
    return TextView(this).apply {
        this.text = text; textSize = 15f; alpha = if (dim) 0.55f else 0.95f; maxLines = 1
        setPadding(dp(18), dp(12), dp(18), dp(12)); setBackgroundResource(tv.resourceId)
        setOnClickListener { onTap() }
    }
}

internal fun MainActivity.showRows(rows: List<String>, clearable: Boolean = false) {
    ui.suggestBox.removeAllViews()
    rows.forEach { item -> ui.suggestBox.addView(rowView(item) { ui.searchBox.setText(item); ui.searchBox.setSelection(item.length); submitSearch() }) }
    if (clearable && rows.isNotEmpty()) {
        ui.suggestBox.addView(rowView(getString(R.string.clear_history), dim = true) { prefs.edit().remove("recents").apply(); showRows(emptyList()) })
    }
    ui.suggestBox.visibility = if (ui.suggestBox.childCount > 0) View.VISIBLE else View.GONE
}

/** Live suggestions from YouTube while typing; recent searches when the box is empty. */
internal fun MainActivity.fetchSuggestions(q: String) {
    if (!ui.searchBox.hasFocus() || ui.homePane.visibility != View.VISIBLE) { ui.suggestBox.visibility = View.GONE; return }
    if (q.startsWith("http")) { // a link is being pasted/typed: start reading it now so the sheet opens instantly
        val l = extractUrl(q)
        if (DL.ready && ytRe.containsMatchIn(l)) {
            DL.info(l)
            if (prefs.getBoolean("allFormats", true)) DL.infoFull(l)
            Thread { runCatching { FastMeta.get(l) } }.start()
        }
        showRows(emptyList()); return
    }
    if (q.isEmpty()) { showRows(if (incognito) emptyList() else recents(), true); return }
    lifecycleScope.launch {
        val list = withContext(Dispatchers.IO) {
            runCatching {
                val c = URL("https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&q=" + Uri.encode(q)).openConnection() as HttpURLConnection
                c.connectTimeout = 3000
                c.readTimeout = 3000
                val arr = JSONArray(c.inputStream.bufferedReader().readText()).getJSONArray(1)
                (0 until minOf(arr.length(), 6)).map { arr.getString(it) }
            }.getOrDefault(emptyList())
        }
        if (ui.searchBox.text.toString().trim() == q && ui.searchBox.hasFocus()) showRows(list)
    }
}
