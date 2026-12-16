/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import org.json.JSONObject

/** The extra site tabs the user added to the browser (name to address). Stored in the normal settings; the core keeps them. */
object CustomSites {
    /** Most custom sites a user can add. */
    const val MAX = 12

    private fun pairs(rows: List<JSONObject>) = rows.map { it.optString("n") to it.optString("u") }

    fun load(): List<Pair<String, String>> = Core.orElse(emptyList()) { pairs(Core.rows("sites.load")) }

    /**
     * Adds a site (https is assumed when the address has no scheme). Returns the new list, or null when
     * the name or address is not usable, a site with that name already exists, or the list is full.
     */
    fun add(name: String, url: String): List<Pair<String, String>>? =
        Core.orElse<List<Pair<String, String>>?>(null) {
            // the new list, or nothing when the site was not taken
            pairs(Core.rows("sites.add", JSONObject().put("name", name).put("url", url))).takeIf { it.isNotEmpty() }
        }

    fun remove(name: String): List<Pair<String, String>> =
        Core.orElse(emptyList()) { pairs(Core.rows("sites.remove", JSONObject().put("name", name))) }
}
