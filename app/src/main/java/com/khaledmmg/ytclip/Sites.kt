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
import java.net.URI

/** The extra site tabs the user added to the browser (name to address). Stored in the normal settings. */
object CustomSites {
    private const val KEY = "sites_custom"

    /** Most custom sites a user can add. */
    const val MAX = 12

    fun load(prefs: SharedPreferences): List<Pair<String, String>> = runCatching {
        val arr = JSONArray(prefs.getString(KEY, "[]") ?: "[]")
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("n")
            val url = o.optString("u")
            if (name.isEmpty() || url.isEmpty()) null else name to url
        }
    }.getOrDefault(emptyList())

    private fun store(prefs: SharedPreferences, list: List<Pair<String, String>>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("n", it.first).put("u", it.second)) }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    /**
     * Adds a site (https is assumed when the address has no scheme). Returns the new list, or null when
     * the name or address is not usable, a site with that name already exists, or the list is full.
     */
    fun add(prefs: SharedPreferences, name: String, url: String): List<Pair<String, String>>? {
        val n = name.trim().take(20)
        var u = url.trim()
        if (n.isEmpty() || u.isEmpty()) return null
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
        val host = runCatching { URI(u).host }.getOrNull()
        if (host.isNullOrBlank() || !host.contains('.')) return null
        val list = load(prefs)
        if (list.size >= MAX || list.any { it.first.equals(n, ignoreCase = true) }) return null
        val out = list + (n to u)
        store(prefs, out)
        return out
    }

    fun remove(prefs: SharedPreferences, name: String): List<Pair<String, String>> {
        val out = load(prefs).filterNot { it.first.equals(name, ignoreCase = true) }
        store(prefs, out)
        return out
    }
}
