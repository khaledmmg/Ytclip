/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * It is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.core.content.ContextCompat
import com.khaledmmg.ytclip.engine.EngineSelfTest
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.concurrent.CancellationException

/**
 * The download engine. It lives for the whole process, so rotating the phone, changing the theme
 * or closing the screen never loses a running download.
 */
object DL {
    enum class St { QUEUED, RUNNING, PAUSED, FAILED }

    /**
     * Player clients tried in turn when a download stays slow on one of them (index 0 = the default route).
     * "ios" was replaced by "tv": YouTube requires a PO token for iOS media URLs, so iOS formats are skipped
     * ("MISSING POT") and the retry fails. The TV client needs no PO token and accepts cookies.
     */
    internal val CLIENTS = listOf("", "tv", "web_safari")
    /** Parallel fragment choices for DASH and HLS downloads (Settings > Parallel fragments). */
    internal val FRAGS = listOf("1", "2", "4", "8")

    /** Default SponsorBlock categories removed from downloads (Settings > SponsorBlock categories). */
    val SB_DEFAULT = "sponsor,selfpromo,interaction,intro,outro"

    // The list of flags the "Extra yt-dlp options" box may not use, and the check of that text, live in ExtraArgs.

    /**
     * [name] is a file name typed by the user; empty means the pattern chosen in Settings.
     * [fid] is the id of one exact stream the user chose (empty = the best stream for [h]); [fidAudio] says
     * that this stream already carries sound.
     */
    class Opts(
        val audio: Boolean, val h: Int, val trim: Boolean, val a: Int, val bEnd: Int, val accurate: Boolean,
        val subLang: String?, val embedSubs: Boolean, val thumb: Boolean, val skipVideo: Boolean,
        val sponsor: Boolean, val afmt: String, val abr: String, val name: String = "",
        val fid: String = "", val fidAudio: Boolean = false
    )

    class Task(
        val id: Int, val link: String, var title: String, var thumb: Bitmap?, val o: Opts,
        val job: Deferred<File>?, var info: File?, val dir: File
    ) {
        @Volatile var st = St.QUEUED
        @Volatile var busy = false
        @Volatile var gone = false
        @Volatile var pct = -1f
        @Volatile var speed = ""
        @Volatile var eta = -1L
        @Volatile var stage = 0
        @Volatile var err = ""
        @Volatile var phase = ""
        @Volatile var errFull = ""
        @Volatile var attempts = 0
        @Volatile var bps = 0L
        @Volatile var post = false     // true while cover art / merging / cutting runs
        @Volatile var clientIdx = 0    // which player client this task uses (switched when slow)
        @Volatile var est = 0L        // expected bytes from the sheet (exact sizes), used for ETA
        @Volatile var parsedAt = 0L   // when yt-dlp / aria2c last printed a speed
        @Volatile var notBefore = 0L
        @Volatile var duration = 0
        @Volatile var note = ""
        @Volatile var startNow = false // true when the user asked to run this download now, ignoring schedule / Wi-Fi / metered waits
        @Volatile var waiting = false  // true while the download waits for the schedule window, Wi-Fi or an unmetered network
        @Volatile var thumbUrl = ""    // address of the thumbnail, shown in the queue when no picture was kept ([thumb])
        val pid get() = "ytclip-task-$id"
    }

    class Saved(val name: String, val uri: Uri?, val mime: String)
    class Entry(val url: String, val title: String)

    internal class InfoJob(val job: Deferred<File>, val ts: Long, val pid: String)

    lateinit var app: Application
    /** The queue, newest first. Changed on the main thread only; read it from other threads through [snapshot]. */
    val tasks: MutableList<Task> = Collections.synchronizedList(mutableListOf<Task>())
    var onChange: (() -> Unit)? = null
    var onSaved: (() -> Unit)? = null
    var nextId = 1
    @Volatile var ready = false
    @Volatile var turboOk = false
    @Volatile var ffmpegOk = false
    @Volatile var version = ""
    /** True while the browser is in incognito mode: downloads must not use the browser's cookies. */
    @Volatile var incognito = false

    private var starting = false
    private var svcRunning = false
    private var fgsBlocked = false // true after Android refused or stopped the foreground service (background limits)
    private var held = false       // true while the watchdog job has stopped the downloads and waits for its next run
    /** Status texts from the background start-up (engine update); the open activity shows them. */
    var onStatus: ((String) -> Unit)? = null
    private var lastUi = 0L
    internal var lastNotif = 0L
    private val waiting = mutableListOf<(String?) -> Unit>()
    private val infos = LinkedHashMap<String, InfoJob>()
    internal val killed: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val main = Handler(Looper.getMainLooper())
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val prefs: SharedPreferences get() = app.getSharedPreferences("ytclip", Context.MODE_PRIVATE)
    val cookieFile: File get() = File(app.filesDir, "cookies.txt")

    // =====================  engine  =====================

    fun attach(ctx: Context) { app = ctx.applicationContext as Application }

    /**
     * Starts the engine and brings back the saved queue. Safe to call from the activity and from the
     * background service (after the system restarted it): [done] runs on the main thread with the error, or null.
     */
    fun boot(ctx: Context, done: (String?) -> Unit) {
        app = ctx.applicationContext as Application
        KeepAliveService.onCancel = { main.post { cancelAll() } }
        KeepAliveService.onTimeout = { onFgsTimeout() }
        KeepAliveService.onStopped = { onServiceStopped() }
        if (ready) { done(null); return }
        waiting += done
        if (starting) return
        starting = true
        scope.launch {
            var err: String? = null
            try {
                withContext(Dispatchers.IO) {
                    // The Rust engine checks itself against its Kotlin reference (Settings > About shows the
                    // result). That must never keep the downloader from starting.
                    runCatching { EngineSelfTest.run() }
                    YoutubeDL.getInstance().init(app)
                    ffmpegOk = runCatching { FFmpeg.getInstance().init(app); true }.getOrDefault(false)
                    turboOk = runCatching { Aria2c.getInstance().init(app) }.isSuccess
                    // reading the saved queue and cleaning old work folders touch the disk: not on the main thread
                    runCatching { DL.restoreQueue(); DL.sweepOrphans() }
                    // the first start after the duplicate check was added: take its list from the existing history
                    if (!prefs.getBoolean("done_seeded", false)) {
                        History.all(app).asReversed().forEach { Done.add(app, it.link) }
                        prefs.edit().putBoolean("done_seeded", true).apply()
                    }
                }
                ready = true
                change()
                pump()
                bgTasks()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // An Error must not take the app down with it: a class that failed to initialise, a library
                // that is not there. The start-up is reported as failed and the app stays usable.
                err = msgOf(e, msgOf(e.cause ?: e, app.getString(R.string.err_unknown)))
            }
            starting = false
            val cbs = waiting.toList()
            waiting.clear()
            cbs.forEach { it(err) }
        }
    }

    internal fun destroy(pid: String) {
        killed += pid
        YoutubeDL.getInstance().destroyProcessById(pid)
    }

    // =====================  queue persistence  =====================

    internal val queueFile: File get() = File(app.filesDir, "queue.json")

    /** Root of the per-download work folders (external storage, so big temporary files do not fill the phone). */
    fun tasksRoot(): File = File(app.getExternalFilesDir(null) ?: app.filesDir, "tasks")

    /** A copy of the queue that is safe to read from any thread. */
    fun snapshot(): List<Task> = synchronized(tasks) { tasks.toList() }

    /**
     * Android 15 stops a dataSync foreground service after 6 hours in 24 hours. The downloads are not stopped:
     * they keep running in this process, and the watchdog job keeps it alive until the app is opened again
     * (which resets Android's timer and lets the service start again).
     */
    fun onFgsTimeout() {
        if (!::app.isInitialized) return
        fgsBlocked = true
        svcRunning = false
        armWatchdog(0L)
        change()
        runCatching { DL.notifyDone(app.getString(R.string.notif_paused_by_android)) }
    }

    /** The app came to the foreground: Android resets the foreground-service timer, so downloads may continue. */
    fun onAppForeground() {
        fgsBlocked = false
        held = false
        pump()
    }

    /** True while the foreground service keeps this process alive. */
    fun serviceAlive() = svcRunning

    /** The service ended by itself (no download left, or Android stopped it). */
    fun onServiceStopped() {
        svcRunning = false
    }

    /** Android refused to show the service in the foreground: do not try again until the app is opened. */
    fun onServiceFailed() {
        if (!appReady()) return
        svcRunning = false
        fgsBlocked = true
        armWatchdog(0L)
        runCatching { DL.notifyDone(app.getString(R.string.notif_waiting_open_app)) }
    }

    /** The service is in the foreground: it keeps this process alive, and the watchdog brings it back if it is killed. */
    fun onServiceStarted() {
        if (!appReady()) return
        svcRunning = true
        if (active()) armWatchdog()
    }

    /**
     * Schedules the system job that brings the engine back when this process is killed while downloads are
     * unfinished (after [delayMs], and after a restart of the phone). While downloads run, every run of the job
     * schedules the next one, so the engine always comes back.
     */
    fun armWatchdog(delayMs: Long = 120_000L) {
        if (!appReady()) return
        runCatching {
            val js = app.getSystemService(JobScheduler::class.java) ?: return
            val job = JobInfo.Builder(ResumeJob.ID, ComponentName(app, ResumeJob::class.java))
                .setPersisted(true)
                .setMinimumLatency(delayMs)
                .setOverrideDeadline(delayMs + 10 * 60_000L)
                .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_LINEAR)
                .build()
            js.schedule(job)
        }
    }

    /** The watchdog job was stopped by the system: stop the running downloads so its next run continues them. */
    fun holdForJob() {
        held = true
        snapshot().forEach { t ->
            if (t.st == St.RUNNING) {
                t.st = St.QUEUED
                t.bps = 0L; t.speed = ""; t.eta = -1L; t.phase = ""; t.waiting = false
                destroy(t.pid)
            }
        }
        DL.saveQueue()
        change()
    }

    /** The watchdog job runs again, or the app is open: the queue may continue. */
    fun release() {
        if (!held) return
        held = false
        pump()
    }

    /** The user wants a waiting download to run now, ignoring the schedule window, Wi-Fi-only and metered pauses (this run only). */
    fun startNow(t: Task) {
        t.startNow = true
        if (t.st == St.PAUSED) resume(t) else change()
    }

    // =====================  engine version / warm-up  =====================

    private fun readVersion(): String {
        val r = YoutubeDLRequest(emptyList<String>()).apply { addOption("--version") }
        return YoutubeDL.getInstance().execute(r, "ytclip-ver-${System.nanoTime()}") { _, _, _ -> }.out.trim().lines().lastOrNull().orEmpty()
    }

    fun updateEngine(): String {
        YoutubeDL.getInstance().updateYoutubeDL(app, updateChannel())
        prefs.edit().putLong("upd", System.currentTimeMillis()).apply()
        version = readVersion()
        return version
    }

    /**
     * Work that must not delay the first download: reading the engine version, updating yt-dlp (at most once a
     * day) and pre-processing YouTube's current player once, so the first real video is quick. The update and
     * the warm-up wait until no download is running, so they never compete with one.
     */
    private fun bgTasks() {
        scope.launch(Dispatchers.IO) {
            version = runCatching { readVersion() }.getOrDefault("")
            main.post { change() }
            var waited = 0
            while (active() && waited < 60) {
                kotlinx.coroutines.delay(5_000)
                waited++
            }
            if (active()) return@launch // downloads keep running: try again the next time the app starts
            val due = prefs.getBoolean("autoupd", true) && System.currentTimeMillis() - prefs.getLong("upd", 0L) > 24 * 3600 * 1000L
            if (due) {
                main.post { onStatus?.invoke(app.getString(R.string.updating_engine)) }
                runCatching { YoutubeDL.getInstance().updateYoutubeDL(app, updateChannel()) }
                    .onSuccess { prefs.edit().putLong("upd", System.currentTimeMillis()).apply() }
            }
            if (System.currentTimeMillis() - prefs.getLong("warm", 0L) > 12 * 3600_000L) {
                runCatching { DL.extract("https://www.youtube.com/watch?v=jNQXAC9IVRw", "ytclip-warm") }
                    .onSuccess { it.delete(); prefs.edit().putLong("warm", System.currentTimeMillis()).apply() }
            }
        }
    }

    // =====================  Google account  =====================

    fun signedIn() = CookieManager.getInstance().getCookie("https://www.youtube.com")
        ?.let { "SAPISID" in it || "__Secure-3PSID" in it } == true

    fun imported() = prefs.getBoolean("cookies_imported", false) && cookieFile.exists()
    fun linked() = signedIn() || imported()

    /** Copies the cookies.txt file the user picked. Returns false when it is not a Netscape cookie file. */
    fun importCookies(uri: Uri): Boolean {
        val text = app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return false
        val looksRight = text.lineSequence().any { line ->
            !line.startsWith("#") && line.isNotBlank() && line.split('\t').size >= 7
        }
        if (!looksRight) return false
        cookieFile.writeText(text)
        prefs.edit().putBoolean("cookies_imported", true).apply()
        return true
    }

    fun signOut() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        cookieFile.delete()
        prefs.edit().putBoolean("cookies_imported", false).apply()
    }

    // =====================  reading video details (cached, prefetched)  =====================

    /** Reads a video's details once (cached, shared by the sheet and the download): every quality yt-dlp can get. */
    fun info(link: String): Deferred<File> = DL.jobFor(infos, link, "ytclip-info") { pid -> DL.extract(link, pid) }

    /** The library adds --no-cache-dir unless we give a folder: without a cache YouTube's player is re-processed every time (minutes). */
    internal val ytCache: String get() = File(app.filesDir, "ytdlp-cache").apply { mkdirs() }.absolutePath

    // =====================  queue  =====================

    fun add(t: Task) { tasks.add(0, t); DL.saveQueue(); change(); pump() }
    fun active() = tasks.any { it.st == St.RUNNING || it.st == St.QUEUED }
    fun totalSpeed(): Long = snapshot().filter { it.st == St.RUNNING }.sumOf { it.bps }
    fun change() { runCatching { onChange?.invoke() } }

    internal fun postChange() {
        val n = System.currentTimeMillis()
        if (n - lastUi < 250) return
        lastUi = n
        main.post { change() }
    }

    fun pump() {
        if (!ready) return // the engine is still starting: queued downloads wait for it
        if (held) return   // the watchdog job stopped the downloads: they continue on its next run
        val max = prefs.getInt("parallel", 1) + 1
        var running = tasks.count { it.st == St.RUNNING }
        for (t in tasks.reversed()) { // oldest first
            if (running >= max) break
            if (t.st == St.QUEUED && !t.busy && System.currentTimeMillis() >= t.notBefore) { running++; begin(t) }
        }
        val svc = Intent(app, KeepAliveService::class.java)
        if (active() && !fgsBlocked) {
            if (!svcRunning) {
                val started = runCatching { ContextCompat.startForegroundService(app, svc) }.isSuccess
                if (started) {
                    svcRunning = true
                    armWatchdog()
                } else {
                    // Android does not allow a foreground service from the background (for example the 6 h dataSync limit is used up).
                    // The downloads still run in this process; the watchdog job keeps it alive in short windows.
                    fgsBlocked = true
                    armWatchdog(0L)
                    runCatching { DL.notifyDone(app.getString(R.string.notif_waiting_open_app)) }
                }
            }
        } else if (svcRunning && !active()) {
            runCatching { app.stopService(svc) }
            svcRunning = false
        }
    }

    private fun begin(t: Task) {
        t.st = St.RUNNING; t.busy = true; t.err = ""; t.phase = ""; t.waiting = false
        t.bps = 0L; t.speed = ""; t.eta = -1L; t.pct = -1f; t.note = ""
        killed.remove(t.pid)
        scope.launch {
            try {
                if (!t.startNow && prefs.getBoolean("wifi", false) && !onWifi()) {
                    t.st = St.PAUSED; t.waiting = true; t.err = app.getString(R.string.waiting_for_wifi)
                    return@launch
                }
                var why = waitReason(t)
                while (why != null) {
                    t.waiting = true
                    t.phase = why; change()
                    kotlinx.coroutines.delay(2_000)
                    if (t.st != St.RUNNING) return@launch // paused or removed while waiting
                    why = waitReason(t)
                }
                t.waiting = false
                t.startNow = false // the one-time "download now" override is used up
                t.phase = ""
                if (t.info == null && t.o.subLang == null) {
                    t.phase = app.getString(R.string.reading_video_details); change()
                    t.info = runCatching { t.job?.await() }.getOrNull()
                }
                val s = withContext(Dispatchers.IO) { DL.runTask(t) }
                tasks.remove(t)
                t.dir.deleteRecursively()
                DL.notifyDone(app.getString(R.string.notif_saved, s.name) + (if (t.note.isEmpty()) "" else " · ${t.note}"), s.uri, s.mime)
                if (!prefs.getBoolean("nohist", false)) runCatching {
                    History.add(app, History.Item(t.title.ifBlank { t.link }, t.link, s.name, t.o.audio, System.currentTimeMillis()))
                    Done.add(app, t.link)
                }
                if (prefs.getBoolean("log", false)) DownloadLog.add(app, "OK  ${t.title.ifBlank { t.link }} -> ${s.name}")
                runCatching { onSaved?.invoke() }
            } catch (e: Exception) {
                when {
                    t.gone -> tasks.remove(t)
                    t.st != St.RUNNING -> {} // paused by the user
                    else -> {
                        val net = Regex("(?i)timed out|connection|network|unreachable|reset|EOF|temporar|HTTP Error 5|name resolution")
                            .containsMatchIn(e.message ?: "")
                        if (net && t.attempts < 2 && prefs.getBoolean("retry", true)) {
                            t.attempts++ // the connection dropped: wait a little and try again by itself
                            t.st = St.QUEUED; t.err = ""; t.phase = app.getString(R.string.connection_lost_retrying, t.attempts.toString())
                            t.bps = 0L; t.speed = ""; t.eta = -1L; t.pct = -1f
                            t.notBefore = System.currentTimeMillis() + 4000L * t.attempts
                            main.postDelayed({ pump() }, 4000L * t.attempts + 200)
                        } else {
                            t.st = St.FAILED; t.err = msgOf(e, app.getString(R.string.err_unknown)); t.errFull = (e.message ?: e.toString()).takeLast(6000)
                            if (prefs.getBoolean("log", false)) DownloadLog.add(app, "FAIL ${t.title.ifBlank { t.link }}: ${msgOf(e, app.getString(R.string.err_unknown))}")
                        }
                    }
                }
            } finally {
                t.busy = false
                if (t.gone) t.dir.deleteRecursively()
                DL.saveQueue()
                change(); pump()
            }
        }
    }

    fun pause(t: Task) {
        if (t.st != St.RUNNING && t.st != St.QUEUED) return
        t.st = St.PAUSED; t.err = ""; t.waiting = false; t.bps = 0L; t.speed = ""; t.eta = -1L
        destroy(t.pid)
        DL.saveQueue()
        change(); pump()
    }

    fun resume(t: Task) {
        if (t.st == St.FAILED) {
            DL.cleanAttemptFiles(t)
            t.attempts = 0
        }
        t.st = St.QUEUED; t.err = ""; t.waiting = false; DL.saveQueue(); change(); pump()
    }

    fun cancel(t: Task) {
        t.gone = true
        destroy(t.pid)
        if (!t.busy) { tasks.remove(t); t.dir.deleteRecursively() }
        DL.saveQueue()
        change(); pump()
    }

    fun cancelAll() { tasks.toList().forEach { cancel(it) } }
    fun pauseAll() { tasks.toList().forEach { pause(it) } }
    fun resumeAll() { tasks.toList().forEach { if (it.st == St.PAUSED || it.st == St.FAILED) resume(it) } }

    /** Moves a waiting download to the front of the line: it starts before the other queued downloads. */
    fun runNext(t: Task) {
        if (t.st == St.RUNNING || !tasks.remove(t)) return
        tasks.add(t) // the queue is newest first and starts the oldest, so the last entry runs next
        DL.saveQueue()
        change(); pump()
    }

    fun retryFailed() { tasks.toList().filter { it.st == St.FAILED }.forEach { resume(it) } }
    fun clearFailed() { tasks.toList().filter { it.st == St.FAILED }.forEach { cancel(it) } }
    fun failedCount() = tasks.count { it.st == St.FAILED }

    /** Bytes still expected for the downloads that are queued or running (0 when their sizes are not known). */
    fun remainingBytes(): Long = snapshot().filter { it.st == St.RUNNING || it.st == St.QUEUED }.sumOf { t ->
        if (t.est <= 0L) 0L else (t.est * (1.0 - t.pct.coerceIn(0f, 100f) / 100.0)).toLong()
    }

    /** Seconds until the running downloads are done at the current total speed, or -1 when that cannot be told. */
    fun etaSeconds(): Long {
        val sp = totalSpeed()
        val left = remainingBytes()
        return if (sp > 0L && left > 0L) left / sp else -1L
    }

    /** Why the download must wait now (outside the schedule window, or metered network), or null to run. */
    private fun waitReason(t: Task): String? {
        if (t.startNow) return null // the user asked for this download to run now
        if (prefs.getBoolean("sched", false)) {
            val cal = java.util.Calendar.getInstance()
            val now = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
            val from = prefs.getInt("sched_from", 0)
            val to = prefs.getInt("sched_to", 360)
            val inside = when {
                from == to -> true
                from < to -> now in from until to
                else -> now >= from || now < to // window crosses midnight
            }
            if (!inside) return app.getString(R.string.waiting_schedule)
        }
        if (prefs.getBoolean("metered", false)) {
            val cm = app.getSystemService(ConnectivityManager::class.java) ?: return null
            if (cm.isActiveNetworkMetered) return app.getString(R.string.waiting_metered)
        }
        return null
    }

    /** yt-dlp update channel chosen in Settings. */
    fun updateChannel(): YoutubeDL.UpdateChannel = when (prefs.getInt("chan", 0)) {
        1 -> YoutubeDL.UpdateChannel.NIGHTLY
        2 -> YoutubeDL.UpdateChannel.MASTER
        else -> YoutubeDL.UpdateChannel.STABLE
    }

    /**
     * Deletes temporary files the app does not need: the yt-dlp cache and leftover files in the cache folder.
     * Files that running downloads still use are kept. Returns the number of bytes freed.
     */
    fun clearTemp(): Long {
        val keep = snapshot().flatMap { listOfNotNull(it.dir.absolutePath, it.info?.absolutePath) }.toSet()
        var freed = 0L
        app.cacheDir.listFiles()?.forEach { f ->
            if (f.absolutePath !in keep) { freed += DL.sizeOf(f); f.deleteRecursively() }
        }
        val ytDlpCache = File(app.filesDir, "ytdlp-cache")
        if (ytDlpCache.exists()) { freed += DL.sizeOf(ytDlpCache); ytDlpCache.deleteRecursively() }
        if (ready) freed += DL.sweepOrphans() // work folders of downloads that no longer exist
        return freed
    }

    private fun onWifi(): Boolean {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return false
        val c = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    fun folderName(): String = (prefs.getString("folder", "YtClip") ?: "YtClip")
        .replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "YtClip" }

    // =====================  notifications  =====================

    internal var doneId = 100

    /** True once [attach] has stored the application context (only the object may look at the backing field). */
    internal fun appReady() = ::app.isInitialized
}
