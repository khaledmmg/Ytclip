/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.content.Context
import org.json.JSONObject

/**
 * Remembers which videos were downloaded, so the download sheet can warn before a video is fetched again.
 * The keys (see [videoKey]) are kept newest first in the normal settings, under "done_ids"; the core keeps them.
 */
object Done {
    /** True when [link] (same video, any link form) was downloaded before. */
    fun has(ctx: Context, link: String): Boolean {
        Core.ensure(ctx)
        return Core.orElse(false) { Core.flag("done.has", JSONObject().put("link", link)) }
    }
}
