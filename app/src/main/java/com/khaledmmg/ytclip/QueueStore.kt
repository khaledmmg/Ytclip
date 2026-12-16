/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

/**
 * Saving the download queue to disk, restoring it when the app starts again, and removing folders
 * left behind by downloads that are no longer in the queue. The core does all three.
 */

/**
 * Writes the queue to disk so it can be brought back after the app process is killed.
 * The file is tiny, so it is written synchronously; a temporary file keeps it valid if the process dies mid-write.
 */
internal fun DL.saveQueue() {
    if (!appReady()) return
    runCatching { Core.call("queue.save", settings = false) }
}

/** Brings back the queue saved before the process was killed. Downloads that were running start again as queued. */
internal fun DL.restoreQueue() {
    runCatching { Core.call("queue.restore", settings = false) }
    sync()
}

/** Deletes work folders left behind by downloads that no longer exist (after a crash or a kill). Returns the bytes freed. */
internal fun DL.sweepOrphans(): Long = Core.orElse(0L) { Core.long("queue.sweep", settings = false) }
