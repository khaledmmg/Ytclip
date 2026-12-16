/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.content.DialogInterface
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.khaledmmg.ytclip.engine.EngineSelfTest
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Settings tab: every settings row and the dialogs behind them. */

/** One settings group: its header, its card and the rows inside it with their titles (for the search box). */
internal class SettingGroup(val header: View, val card: View, val rows: MutableList<Pair<View, String>>)

// =====================  SETTINGS (download settings only)  =====================

internal fun MainActivity.setupSettings() {
    settingGroups.clear()
    settingsTitle = TextView(this).apply {
        text = getString(R.string.download_settings); textSize = 26f; setTypeface(typeface, Typeface.BOLD)
        setPadding(dp(22), dp(24), dp(22), dp(2))
    }
    ui.settingsBox.addView(settingsTitle)
    addGroup(getString(R.string.appearance_amp_privacy))
    addRow(getString(R.string.app_language), { languageLabel() }, { languageDialog() })
    addRow(getString(R.string.theme), { getString(R.string.theme_sub) }, { themeDialog() })
    addRow(getString(R.string.incognito), { getString(if (incognito) R.string.incognito_on else R.string.incognito_off) }, {
        setIncognito(!incognito); refreshSettings()
    })
    addGroup(getString(R.string.quality_amp_format))
    choiceRow(getString(R.string.default_quality), "quality", listOf(getString(R.string.best_up_to_4k), getString(R.string.q_4k), getString(R.string.q_2k), getString(R.string.q_1080p), getString(R.string.q_720p), getString(R.string.q_480p), getString(R.string.q_360p), getString(R.string.audio_m4a), getString(R.string.audio_mp3_128k)), 0)
    switchRow(getString(R.string.embed_metadata_chapters_amp), "embed", true) { getString(R.string.titles_chapters_and_album) }
    choiceRow(getString(R.string.file_name), "fname", listOf(getString(R.string.title_quality), getString(R.string.title), getString(R.string.channel_title), getString(R.string.upload_date_title), getString(R.string.title_video_id)), 0)
    switchRow(getString(R.string.split_by_chapters), "split", false) { getString(R.string.saves_each_chapter_as) }
    switchRow(getString(R.string.safe_file_names), "restrict", false) { getString(R.string.removes_accents_emoji_and) }
    choiceRow(getString(R.string.subtitle_format), "subfmt", listOf(getString(R.string.srt), getString(R.string.vtt)), 0)
    switchRow(getString(R.string.save_automatic_subtitles), "autosub", true) { getString(R.string.use_auto_generated_captions) }
    choiceRow(getString(R.string.thumbnail_format), "thumbfmt", listOf(getString(R.string.jpg), getString(R.string.png)), 0)
    switchRow(getString(R.string.square_cover_art_for), "cropsq", false) { getString(R.string.center_crops_the_thumbnail) }
    addRow(getString(R.string.sponsorblock_categories), {
        prefs.getString("sbcats", DL.SB_DEFAULT).orEmpty().split(",").count { it.isNotBlank() }
            .let { if (it == 0) getString(R.string.sb_off) else getString(R.string.sb_n_categories, it.toString()) }
    }, { sbDialog() })
    addRow(getString(R.string.download_folder), { getString(R.string.folder_location, DL.folderName(), DL.folderName()) }, {
        val et = EditText(this).apply { setText(DL.folderName()); setPadding(dp(24), dp(16), dp(24), dp(16)) }
        MaterialAlertDialogBuilder(this).setTitle(getString(R.string.folder_name)).setView(et)
            .setPositiveButton(getString(R.string.save)) { _, _ -> prefs.edit().putString("folder", et.text.toString()).apply(); refreshSettings() }
            .setNegativeButton(getString(R.string.cancel), null).show()
    })
    addGroup(getString(R.string.speed))
    switchRow(getString(R.string.turbo_downloads_aria2c), "turbo", true) { getString(R.string.up_to_16_connections) }
    choiceRow(getString(R.string.simultaneous_downloads), "parallel", listOf("1", "2", "3"), 1)
    choiceRow(getString(R.string.connections_per_download), "threads", listOf("1", getString(R.string.q_4_faster), getString(R.string.q_8_fastest)), 2)
    choiceRow(getString(R.string.speed_limit), "speed", listOf(getString(R.string.unlimited), "1 MB/s", "2 MB/s", "5 MB/s"), 0)
    addGroup(getString(R.string.behaviour))
    switchRow(getString(R.string.ask_before_downloading), "ask", true) { getString(R.string.off_one_tap_starts) }
    switchRow(getString(R.string.wi_fi_only), "wifi", false) { getString(R.string.wait_for_wi_fi) }
    switchRow(getString(R.string.auto_retry), "retry", true) { getString(R.string.tries_again_twice_when) }
    switchRow(getString(R.string.precise_trimming_by_default), "precise", false) { getString(R.string.slower_but_cuts_exactly) }
    switchRow(getString(R.string.remember_site), "siteDefaults", true) { getString(R.string.remember_site_sub) }
    addRow(getString(R.string.background_run), {
        if (Background.exempt(this)) getString(R.string.background_allowed) else getString(R.string.background_tap_to_allow)
    }, {
        if (Background.exempt(this)) Background.openSettings(this) else Background.ask(this)
    })
    addGroup(getString(R.string.account_amp_engine))
    switchRow(getString(R.string.use_my_google_account), "use_account", true) {
        when {
            DL.imported() -> getString(R.string.account_imported)
            DL.signedIn() -> getString(R.string.account_signed_in)
            else -> getString(R.string.account_not_linked)
        }
    }
    addRow(getString(R.string.extra_yt_dlp_options), { prefs.getString("extra", "").orEmpty().ifBlank { getString(R.string.extra_args_none) } }, { editExtraArgs() })
    addRow(getString(R.string.proxy), { prefs.getString("proxy", "").orEmpty().ifBlank { getString(R.string.proxy_off) } }, { proxyDialog() })
    addRow(getString(R.string.download_engine_yt_dlp), { getString(R.string.engine_version, DL.version.ifEmpty { "…" }) }, {
        say(getString(R.string.updating_the_engine), false)
        lifecycleScope.launch {
            val v = withContext(Dispatchers.IO) { runCatching { DL.updateEngine() }.getOrDefault("") }
            say(if (v.isEmpty()) getString(R.string.update_failed) else getString(R.string.engine_updated, v))
            refreshSettings()
        }
    })
    choiceRow(getString(R.string.parallel_fragments), "frag", listOf("1", "2", "4", "8"), 2)
    addGroup(getString(R.string.optional_features))
    switchRow(getString(R.string.offer_to_download_copied), "clipwatch", true) { getString(R.string.shows_a_prompt_when) }
    switchRow(getString(R.string.update_yt_dlp_automatically), "autoupd", true) { getString(R.string.checks_once_a_day) }
    switchRow(getString(R.string.notify_when_a_download), "notify", true) { getString(R.string.shows_a_notification_with) }
    addGroup(getString(R.string.network))
    switchRow(getString(R.string.force_ipv4), "ipv4", false) { getString(R.string.use_ipv4_only_fixes) }
    switchRow(getString(R.string.skip_certificate_checks), "nocert", false,
        getString(R.string.nocert_confirm_title) to getString(R.string.nocert_confirm_message)
    ) {
        if (prefs.getBoolean("nocert", false)) getString(R.string.nocert_on) else getString(R.string.nocert_off)
    }
    switchRow(getString(R.string.pause_on_metered_networks), "metered", false) { getString(R.string.waits_while_the_connection) }
    addRow(getString(R.string.user_agent), { prefs.getString("ua", "").orEmpty().ifBlank { getString(R.string.default_label) } }, {
        textDialog(getString(R.string.user_agent), "ua", getString(R.string.hint_user_agent), false, getString(R.string.note_user_agent))
    })
    addRow(getString(R.string.custom_http_headers), {
        val n = prefs.getString("hdr", "").orEmpty().lines().count { it.contains(':') }
        if (n == 0) getString(R.string.none) else getString(R.string.header_count, n.toString())
    }, {
        textDialog(getString(R.string.custom_http_headers), "hdr", getString(R.string.hint_headers), true, getString(R.string.note_headers))
    })

    addGroup(getString(R.string.schedule))
    switchRow(getString(R.string.download_only_inside_a), "sched", false) { getString(R.string.downloads_wait_outside_the) }
    addRow(getString(R.string.window_start), { hhmm(prefs.getInt("sched_from", 0)) }, { timeDialog("sched_from", 0) })
    addRow(getString(R.string.window_end), { hhmm(prefs.getInt("sched_to", 360)) }, { timeDialog("sched_to", 360) })

    addGroup(getString(R.string.youtube_engine))
    choiceRow(getString(R.string.player_client), "pclient", listOf(getString(R.string.auto), getString(R.string.tv), getString(R.string.web_safari), getString(R.string.web), getString(R.string.mobile_web)), 0)
    addRow(getString(R.string.data_sync_id), { prefs.getString("dsid", "").orEmpty().ifBlank { getString(R.string.not_set) } }, {
        textDialog(getString(R.string.data_sync_id), "dsid", getString(R.string.hint_dsid), false, getString(R.string.note_dsid))
    })
    addRow(getString(R.string.extra_youtube_extractor_args), { prefs.getString("yea", "").orEmpty().ifBlank { getString(R.string.none) } }, {
        textDialog(getString(R.string.extra_youtube_extractor_args), "yea", getString(R.string.hint_yea), false,
            getString(R.string.note_yea))
    })
    choiceRow(getString(R.string.yt_dlp_update_channel), "chan", listOf(getString(R.string.stable), getString(R.string.nightly), getString(R.string.master)), 0)

    addGroup(getString(R.string.files_amp_playlists))
    switchRow(getString(R.string.no_partial_files), "nopart", false) { getString(R.string.writes_the_final_file) }
    switchRow(getString(R.string.read_playlists_in_full), "noflat", false) { getString(R.string.slower_to_open_big) }
    addRow(getString(R.string.import_links), { getString(R.string.import_links_sub) }, {
        pickLinks.launch(arrayOf("*/*"))
    })

    addGroup(getString(R.string.logs_amp_storage))
    switchRow(getString(R.string.log_downloads), "log", false) { getString(R.string.keeps_a_short_log) }
    addRow(getString(R.string.view_download_log), { getString(R.string.last_200_lines) }, { logDialog() })
    addRow(getString(R.string.clear_temporary_files), { getString(R.string.frees_space_running_downloads) }, {
        val freed = DL.clearTemp()
        say(getString(R.string.freed_space, (freed / 1048576).toString()))
        refreshSettings()
    })

    addGroup(getString(R.string.history))
    switchRow(getString(R.string.don_t_record_downloads), "nohist", false) { getString(R.string.finished_downloads_are_not) }
    addRow(getString(R.string.download_history), { getString(R.string.history_items, History.all(this).size.toString()) }, { historyDialog() })
    addRow(getString(R.string.statistics), { getString(R.string.statistics_sub) }, { statsDialog() })
    addRow(getString(R.string.export_history), { getString(R.string.export_history_sub) }, {
        if (History.all(this).isEmpty()) say(getString(R.string.no_history_to_export)) else saveHistory.launch("ytclip-history.csv")
    })
    addGroup(getString(R.string.backup))
    addRow(getString(R.string.save_settings_to_a), { getString(R.string.download_settings_only_never) }, {
        saveSettings.launch("ytclip-settings.json")
    })
    addRow(getString(R.string.restore_settings_from_a), { getString(R.string.loads_a_settings_file) }, {
        loadSettings.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
    })
    addGroup(getString(R.string.about))
    addRow(getString(R.string.rust_engine), { engineSelfTestLabel() }, { engineSelfTestDialog() })
    addRow(getString(R.string.what_s_new), { getString(R.string.app_version, appVersion()) }, { changelogDialog() })
    group = null
    // the search box hides every row whose title does not contain the typed text
    ui.settingsSearch.doAfterTextChanged { applySettingsFilter(it?.toString().orEmpty()) }
}

/** Shows only the settings rows whose title contains [query]; an empty query shows everything again. */
internal fun MainActivity.applySettingsFilter(query: String) {
    val needle = query.trim().lowercase()
    settingGroups.forEach { g ->
        var any = false
        g.rows.forEach { (row, title) ->
            val show = needle.isEmpty() || title.lowercase().contains(needle)
            row.visibility = if (show) View.VISIBLE else View.GONE
            if (show) any = true
        }
        g.header.visibility = if (any) View.VISIBLE else View.GONE
        g.card.visibility = if (any) View.VISIBLE else View.GONE
    }
    settingsTitle?.visibility = if (needle.isEmpty()) View.VISIBLE else View.GONE
}

/** The languages the app is translated into, most spoken first ("" = follow the system). */
internal val APP_LANGUAGES = listOf("", "en", "zh", "hi", "es", "ar", "fr", "bn", "pt", "ru", "ur")

/** The name of a language in that language itself, so it can be found whatever the phone is set to. */
internal fun MainActivity.languageName(tag: String): String = when (tag) {
    "en" -> getString(R.string.lang_english)
    "zh" -> getString(R.string.lang_chinese)
    "hi" -> getString(R.string.lang_hindi)
    "es" -> getString(R.string.lang_spanish)
    "ar" -> getString(R.string.lang_arabic)
    "fr" -> getString(R.string.lang_french)
    "bn" -> getString(R.string.lang_bengali)
    "pt" -> getString(R.string.lang_portuguese)
    "ru" -> getString(R.string.lang_russian)
    "ur" -> getString(R.string.lang_urdu)
    else -> getString(R.string.system_default)
}

internal fun MainActivity.languageLabel(): String = languageName(prefs.getString("lang", "").orEmpty())

/** App language: follow the system or one of the ten most spoken languages. The activity is recreated with the new language. */
internal fun MainActivity.languageDialog() {
    val tags = APP_LANGUAGES
    val labels = tags.map { languageName(it) }.toTypedArray()
    val cur = prefs.getString("lang", "").orEmpty()
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.app_language))
        .setSingleChoiceItems(labels, tags.indexOf(cur).coerceAtLeast(0)) { d, i ->
            d.dismiss()
            if (tags[i] != cur) {
                prefs.edit().putString("lang", tags[i]).apply()
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tags[i]))
            }
        }
        .setNegativeButton(getString(R.string.cancel), null).show()
}

@Suppress("DEPRECATION")
internal fun MainActivity.appVersion(): String = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()

/** Short list of what changed, shown from Settings > About. */
internal fun MainActivity.changelogDialog() {
    val text = (resources.getStringArray(R.array.changelog_12_1) + resources.getStringArray(R.array.changelog_12_0) +
        resources.getStringArray(R.array.changelog_11_1) + resources.getStringArray(R.array.changelog_11_0)).joinToString("\n")
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.what_s_new)).setMessage(text)
        .setPositiveButton(getString(R.string.close), null).show()
}

/** Settings > About > Rust engine: what the last self-test of the engine found on this device. */
internal fun MainActivity.engineSelfTestLabel(): String {
    val r = EngineSelfTest.result ?: return getString(R.string.engine_check_pending)
    return when {
        !r.native -> getString(R.string.engine_kotlin_only)
        r.mismatches == 0 -> getString(R.string.engine_matches, r.cases.toString(), r.cases.toString())
        else -> getString(R.string.engine_differs, r.mismatches.toString(), r.cases.toString())
    }
}

/** The same with the first differing answers, and a button that runs the self-test again. */
internal fun MainActivity.engineSelfTestDialog() {
    fun show() {
        val r = EngineSelfTest.result
        val text = buildString {
            append(getString(R.string.engine_self_test_about))
            append("\n\n")
            append(if (r == null) getString(R.string.engine_check_pending) else engineSelfTestLabel())
            r?.details?.forEach { append("\n\n").append(it) }
            append("\n\n").append(getString(R.string.engine_fallbacks, EngineSelfTest.fallbacks.toString()))
            DL.coreReport?.let { c ->
                append("\n\n").append(getString(R.string.core_self_test)).append(": ")
                append(
                    if (c.mismatches == 0) getString(R.string.core_self_test_ok, c.cases.toString())
                    else getString(R.string.core_self_test_bad, c.mismatches.toString(), c.cases.toString())
                )
                c.details.forEach { append("\n\n").append(it) }
            }
        }
        MaterialAlertDialogBuilder(this).setTitle(getString(R.string.rust_engine)).setMessage(text)
            .setPositiveButton(getString(R.string.run_again)) { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { runCatching { EngineSelfTest.run() } }
                    refreshSettings()
                    show()
                }
            }
            .setNegativeButton(getString(R.string.close), null).show()
    }
    show()
}

internal fun MainActivity.hhmm(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)

/** Time picker that stores the chosen time as minutes after midnight. */
internal fun MainActivity.timeDialog(key: String, default: Int) {
    val cur = prefs.getInt(key, default)
    android.app.TimePickerDialog(this, { _, h, m ->
        prefs.edit().putInt(key, h * 60 + m).apply()
        refreshSettings()
    }, cur / 60, cur % 60, true).show()
}

/** One text value stored under [key]. Empty text clears the setting. */
internal fun MainActivity.textDialog(title: String, key: String, hint: String, multi: Boolean, note: String) {
    val et = EditText(this).apply {
        setText(prefs.getString(key, ""))
        this.hint = hint
        isSingleLine = !multi
        if (multi) minLines = 3
        setPadding(dp(24), dp(16), dp(24), dp(16))
    }
    MaterialAlertDialogBuilder(this).setTitle(title).setMessage(note).setView(et)
        .setPositiveButton(getString(R.string.save)) { _, _ ->
            prefs.edit().putString(key, et.text.toString().trim()).apply()
            refreshSettings()
        }
        .setNeutralButton(getString(R.string.clear)) { _, _ -> prefs.edit().remove(key).apply(); refreshSettings() }
        .setNegativeButton(getString(R.string.cancel), null).show()
}

/** Shows the last lines of the download log. */
internal fun MainActivity.logDialog() {
    val text = DownloadLog.read(this).ifBlank { getString(R.string.log_empty) }
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.download_log)).setMessage(text)
        .setPositiveButton(getString(R.string.close), null)
        .setNeutralButton(getString(R.string.clear)) { _, _ -> DownloadLog.clear(this); refreshSettings() }
        .show()
}

/** Which SponsorBlock segment types are cut out of downloads. */
internal fun MainActivity.sbDialog() {
    val keys = listOf(
        "sponsor" to getString(R.string.sponsors), "selfpromo" to getString(R.string.self_promos), "interaction" to getString(R.string.subscription_reminders),
        "intro" to getString(R.string.intro), "outro" to getString(R.string.outro), "preview" to getString(R.string.previews), "filler" to getString(R.string.fillers),
        "music_offtopic" to getString(R.string.non_music_and_off)
    )
    val current = prefs.getString("sbcats", DL.SB_DEFAULT).orEmpty().split(",").toSet()
    val checked = BooleanArray(keys.size) { keys[it].first in current }
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.sponsorblock_remove_these_parts))
        .setMultiChoiceItems(keys.map { it.second }.toTypedArray(), checked) { _, i, c -> checked[i] = c }
        .setPositiveButton(getString(R.string.save)) { _, _ ->
            val chosen = keys.filterIndexed { i, _ -> checked[i] }.map { it.first }
            prefs.edit().putString("sbcats", chosen.joinToString(",")).apply()
            refreshSettings()
        }
        .setNegativeButton(getString(R.string.cancel), null).show()
}

/** Optional proxy for all yt-dlp traffic, e.g. socks5://host:port. */
internal fun MainActivity.proxyDialog() {
    val et = EditText(this).apply {
        setText(prefs.getString("proxy", "")); hint = getString(R.string.hint_proxy)
        setPadding(dp(24), dp(16), dp(24), dp(16))
    }
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.proxy))
        .setMessage(getString(R.string.routes_downloads_through_a))
        .setView(et)
        .setPositiveButton(getString(R.string.save)) { _, _ ->
            prefs.edit().putString("proxy", et.text.toString().trim()).apply(); refreshSettings()
        }
        .setNeutralButton(getString(R.string.off)) { _, _ -> prefs.edit().remove("proxy").apply(); refreshSettings() }
        .setNegativeButton(getString(R.string.cancel), null).show()
}

/** Recent finished downloads. Tap one to open its link; Clear empties the list. */
internal fun MainActivity.historyDialog() {
    val items = History.all(this)
    if (items.isEmpty()) { say(getString(R.string.no_downloads_yet)); return }
    MaterialAlertDialogBuilder(this).setTitle(getString(R.string.download_history))
        .setItems(items.map { it.title.ifBlank { it.link } }.toTypedArray()) { _, i ->
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(items[i].link))) }
        }
        .setNeutralButton(getString(R.string.clear)) { _, _ -> History.clear(this); refreshSettings() }
        .setNegativeButton(getString(R.string.close), null).show()
}

/** Edits the extra yt-dlp flags. Reserved flags are refused so the app's own behaviour cannot break. */
internal fun MainActivity.editExtraArgs() {
    val et = EditText(this).apply {
        setText(prefs.getString("extra", "")); hint = "--sleep-interval 2 --no-mtime"
        setPadding(dp(24), dp(16), dp(24), dp(16))
    }
    val dlg = MaterialAlertDialogBuilder(this).setTitle(getString(R.string.extra_yt_dlp_options))
        .setMessage(getString(R.string.advanced_add_yt_dlp))
        .setView(et)
        .setPositiveButton(getString(R.string.save), null)
        .setNeutralButton(getString(R.string.clear)) { _, _ -> prefs.edit().remove("extra").apply(); refreshSettings() }
        .setNegativeButton(getString(R.string.cancel), null)
        .show()
    dlg.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
        val text = et.text.toString().trim()
        val problem = ExtraArgs.problem(text)
        if (problem != null) {
            say(
                when (problem) {
                    is ExtraArgs.Problem.Blocked -> getString(R.string.extra_args_blocked, problem.flags.joinToString(", "))
                    is ExtraArgs.Problem.NeedsFlag -> getString(R.string.extra_args_needs_flag, problem.token)
                    is ExtraArgs.Problem.TooManyValues -> getString(R.string.extra_args_too_many, problem.token, problem.flag)
                }
            )
        } else {
            prefs.edit().putString("extra", text).apply()
            refreshSettings()
            dlg.dismiss()
        }
    }
}

/** iOS-style inset group: a small header and a rounded card that holds the rows. */
internal fun MainActivity.addGroup(title: String) {
    val header = TextView(this).apply {
        text = title.uppercase(); textSize = 12f; alpha = 0.6f; letterSpacing = 0.06f
        setPadding(dp(22), dp(20), dp(22), dp(6))
    }
    ui.settingsBox.addView(header)
    val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val card = com.google.android.material.card.MaterialCardView(this, null, com.google.android.material.R.attr.materialCardViewFilledStyle)
    card.addView(inner, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, W))
    ui.settingsBox.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, W).apply { setMargins(dp(12), 0, dp(12), 0) })
    group = inner
    groupRows = mutableListOf()
    settingGroups += SettingGroup(header, card, groupRows)
}

internal fun MainActivity.addRow(title: String, sub: () -> String, tap: () -> Unit, sw: MaterialSwitch? = null) {
    val tv = TypedValue()
    theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
    val row = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        setBackgroundResource(tv.resourceId)
        setOnClickListener { tap() }
    }
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val s = TextView(this).apply { text = sub(); textSize = 13f; alpha = 0.7f }
    col.addView(TextView(this).apply { text = title; textSize = 16f })
    col.addView(s)
    row.addView(col, LinearLayout.LayoutParams(0, W, 1f))
    sw?.let { row.addView(it) }
    val g = group
    if (g != null) {
        if (g.childCount > 0) g.addView(View(this).apply { setBackgroundColor(0x22808080) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { marginStart = dp(16) })
        g.addView(row)
    } else ui.settingsBox.addView(row)
    groupRows += row to title
    refreshers += { s.text = sub() }
}

internal fun MainActivity.choiceRow(title: String, key: String, labels: List<String>, def: Int) {
    addRow(title, { labels[prefs.getInt(key, def).coerceIn(labels.indices)] }, {
        MaterialAlertDialogBuilder(this).setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), prefs.getInt(key, def)) { d, i ->
                prefs.edit().putInt(key, i).apply(); d.dismiss(); refreshSettings()
            }.show()
    })
}

/** A settings row with a switch. [confirmOn] (title, message) asks for confirmation before the switch is turned on. */
internal fun MainActivity.switchRow(title: String, key: String, def: Boolean, confirmOn: Pair<String, String>? = null, sub: () -> String) {
    val warnTitle = confirmOn?.first
    val warnText = confirmOn?.second
    var allowed = false
    val sw = MaterialSwitch(this).apply {
        isChecked = prefs.getBoolean(key, def)
        setOnCheckedChangeListener { _, c ->
            if (c && warnTitle != null && warnText != null && !allowed) {
                // switching this on needs an explicit confirmation: put the switch back and ask
                isChecked = false
                MaterialAlertDialogBuilder(this@switchRow).setTitle(warnTitle).setMessage(warnText)
                    .setPositiveButton(getString(R.string.turn_on_anyway)) { _, _ ->
                        prefs.edit().putBoolean(key, true).apply()
                        allowed = true; isChecked = true; allowed = false
                        refreshSettings()
                    }
                    .setNegativeButton(getString(R.string.cancel), null).show()
            } else prefs.edit().putBoolean(key, c).apply()
        }
    }
    addRow(title, sub, { sw.toggle() }, sw)
}
