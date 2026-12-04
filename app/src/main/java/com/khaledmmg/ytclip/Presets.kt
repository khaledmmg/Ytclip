/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * A named set of download-sheet options: quality, subtitles and extras.
 * The trim range is specific to one video, so it is not part of a preset.
 */
data class Preset(
    val name: String, val quality: String, val precise: Boolean, val subs: Boolean, val subLang: String,
    val embedSubs: Boolean, val subsOnly: Boolean, val sponsor: Boolean
) {
    fun toJson(): String = JSONObject()
        .put("name", name).put("q", quality).put("precise", precise).put("subs", subs).put("lang", subLang)
        .put("embed", embedSubs).put("only", subsOnly).put("sponsor", sponsor)
        .toString()

    companion object {
        fun fromJson(s: String): Preset? = runCatching {
            val j = JSONObject(s)
            Preset(
                j.optString("name"), j.optString("q"), j.getBoolean("precise"), j.getBoolean("subs"),
                j.optString("lang", ".*-orig"), j.getBoolean("embed"), j.getBoolean("only"), j.getBoolean("sponsor")
            )
        }.getOrNull()
    }
}

/** Presets the user saved, and the last options used on each site. Both live in the normal settings. */
object Presets {
    private const val KEY = "presets"
    private const val SITE = "site_"

    fun load(prefs: SharedPreferences): List<Preset> = runCatching {
        val arr = JSONArray(prefs.getString(KEY, "[]") ?: "[]")
        (0 until arr.length()).mapNotNull { Preset.fromJson(arr.optString(it)) }
    }.getOrDefault(emptyList())

    private fun store(prefs: SharedPreferences, list: List<Preset>) {
        prefs.edit().putString(KEY, JSONArray(list.map { it.toJson() }).toString()).apply()
    }

    /** Saves [p] under its name; a preset with the same name is replaced. */
    fun save(prefs: SharedPreferences, p: Preset): List<Preset> {
        val list = load(prefs).filterNot { it.name.equals(p.name, ignoreCase = true) } + p
        store(prefs, list)
        return list
    }

    fun delete(prefs: SharedPreferences, name: String): List<Preset> {
        val list = load(prefs).filterNot { it.name.equals(name, ignoreCase = true) }
        store(prefs, list)
        return list
    }

    /** The options last used on [site] (see [siteOf]), or null. */
    fun site(prefs: SharedPreferences, site: String): Preset? =
        if (site.isEmpty()) null else prefs.getString(SITE + site, null)?.let { Preset.fromJson(it) }

    fun saveSite(prefs: SharedPreferences, site: String, p: Preset) {
        if (site.isNotEmpty()) prefs.edit().putString(SITE + site, p.toJson()).apply()
    }
}
