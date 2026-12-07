/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.app.job.JobParameters
import android.app.job.JobService
import android.os.Handler
import android.os.Looper

/**
 * Brings the download engine back when the app's process was killed while downloads were unfinished:
 * a few minutes later, and after the phone restarts (the job survives a restart).
 *
 * The engine then starts the foreground service again. When Android does not allow that, the downloads run
 * inside this job's time window and continue on its next run.
 */
class ResumeJob : JobService() {
    private val main = Handler(Looper.getMainLooper())
    private var params: JobParameters? = null
    private var watching = false

    private val poll = object : Runnable {
        override fun run() {
            if (DL.serviceAlive() || !DL.active()) {
                watching = false
                if (DL.serviceAlive() && DL.active()) DL.armWatchdog()
                jobFinished(params, false)
            } else {
                main.postDelayed(this, 15_000)
            }
        }
    }

    override fun onStartJob(p: JobParameters?): Boolean {
        params = p
        val ctx = applicationContext
        if (!DL.appReady()) DL.attach(ctx)
        if (DL.ready) return resume()
        Thread { DL.boot(ctx) { err -> if (err != null || !resume()) jobFinished(p, false) } }.start()
        return true
    }

    /** Lets the queue continue; true when this job must stay alive because no service keeps the process alive. */
    private fun resume(): Boolean {
        DL.release()
        if (DL.serviceAlive() || !DL.active()) {
            if (DL.serviceAlive() && DL.active()) DL.armWatchdog()
            return false
        }
        if (!watching) {
            watching = true
            main.postDelayed(poll, 15_000)
        }
        return true
    }

    override fun onStopJob(p: JobParameters?): Boolean {
        main.removeCallbacks(poll)
        watching = false
        if (DL.appReady() && DL.ready && DL.serviceAlive()) {
            DL.armWatchdog()
            return false // the service keeps the process alive: nothing to resume
        }
        if (DL.appReady() && DL.ready) DL.holdForJob()
        return true // run again: the downloads continue where they stopped
    }

    companion object {
        const val ID = 4711
    }
}
