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

/**
 * A named set of download-sheet options: quality, subtitles and extras.
 * The trim range is specific to one video, so it is not part of a preset.
 */
data class Preset(
    val name: String, val quality: String, val precise: Boolean, val subs: Boolean, val subLang: String,
    val embedSubs: Boolean, val subsOnly: Boolean, val sponsor: Boolean
) {
    /** The preset as the core reads it. */
    internal fun args(): JSONObject = JSONObject()
        .put("name", name).put("q", quality).put("precise", precise).put("subs", subs).put("lang", subLang)
        .put("embed", embedSubs).put("only", subsOnly).put("sponsor", sponsor)

    internal companion object {
        /** The preset as the core holds it. */
        fun of(j: JSONObject) = Preset(
            j.optString("name"), j.optString("q"), j.optBoolean("precise"), j.optBoolean("subs"),
            j.optString("lang", ".*-orig"), j.optBoolean("embed"), j.optBoolean("only"), j.optBoolean("sponsor")
        )
    }
}

/** Presets the user saved, and the last options used on each site. Both live in the normal settings; the core keeps them. */
object Presets {
    private fun list(rows: List<JSONObject>) = rows.map { Preset.of(it) }

    fun load(): List<Preset> = Core.orElse(emptyList()) { list(Core.rows("presets.load")) }

    /** Saves [p] under its name; a preset with the same name is replaced. */
    fun save(p: Preset): List<Preset> = Core.orElse(emptyList()) { list(Core.rows("presets.save", p.args())) }

    fun delete(name: String): List<Preset> =
        Core.orElse(emptyList()) { list(Core.rows("presets.delete", JSONObject().put("name", name))) }

    /** The options last used on [site] (see [siteOf]), or null. */
    fun site(site: String): Preset? =
        if (site.isEmpty()) null else Core.orElse<Preset?>(null) { Core.obj("presets.site", JSONObject().put("site", site))?.let { Preset.of(it) } }

    fun saveSite(site: String, p: Preset) {
        if (site.isNotEmpty()) runCatching { Core.call("presets.saveSite", p.args().put("site", site)) }
    }
}
