/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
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
import android.util.Log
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Collections
import java.util.concurrent.CancellationException

/**
 * The download engine. It lives for the whole process, so rotating the phone, changing the theme
 * or closing the screen never loses a running download.
 *
 * The queue and every rule about it live in the Rust core ([Core]). What is left here is what only
 * Android can do (start the service, ask the network, run yt-dlp) and the list of tasks the screens
 * read, which [sync] keeps in step with the core.
 */
object DL {
    enum class St { QUEUED, RUNNING, PAUSED, FAILED }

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
    ) {
        /** The options as the core reads them. */
        internal fun args(): JSONObject = JSONObject()
            .put("audio", audio).put("h", h).put("trim", trim).put("a", a).put("bEnd", bEnd)
            .put("accurate", accurate).put("subLang", subLang ?: JSONObject.NULL)
            .put("embedSubs", embedSubs).put("thumb", thumb).put("skipVideo", skipVideo)
            .put("sponsor", sponsor).put("afmt", afmt).put("abr", abr).put("name", name)
            .put("fid", fid).put("fidAudio", fidAudio)

        internal companion object {
            /** The options of a download as the core holds them. */
            fun of(o: JSONObject?): Opts = Opts(
                o?.optBoolean("audio") == true, o?.optInt("h") ?: 0, o?.optBoolean("trim") == true,
                o?.optInt("a") ?: 0, o?.optInt("bEnd") ?: 0, o?.optBoolean("accurate") == true,
                if (o == null || o.isNull("subLang")) null else o.optString("subLang").takeIf { it.isNotEmpty() },
                o?.optBoolean("embedSubs") == true, o?.optBoolean("thumb", true) != false,
                o?.optBoolean("skipVideo") == true, o?.optBoolean("sponsor") == true,
                o?.optString("afmt", "m4a") ?: "m4a", o?.optString("abr") ?: "", o?.optString("name") ?: "",
                o?.optString("fid") ?: "", o?.optBoolean("fidAudio") == true
            )
        }
    }

    class Task(
        val id: Int, val link: String, var title: String, var thumb: Bitmap?, val o: Opts,
        job: Deferred<File>?, var info: File?, val dir: File
    ) {
        /** The read of the video's details this download waits for, when one was started for it. */
        var job: Deferred<File>? = job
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

    class Entry(val url: String, val title: String)

    internal class InfoJob(val job: Deferred<File>, val ts: Long, val pid: String)

    /** What the self-test of the core found when the engine last started. */
    class Report(val cases: Int, val mismatches: Int, val details: List<String>)

    lateinit var app: Application
    /** The queue as the screens read it, newest first. The core holds the queue; [sync] copies it here. */
    private val tasks: MutableList<Task> = Collections.synchronizedList(mutableListOf<Task>())
    var onChange: (() -> Unit)? = null
    var onSaved: (() -> Unit)? = null
    /** The id the next download gets; the core keeps it. */
    var nextId: Int
        get() = Core.orElse(1) { Core.num("queue.nextId", settings = false) }
        set(v) { runCatching { Core.call("queue.setNextId", JSONObject().put("nextId", v), settings = false) } }
    @Volatile var ready = false
    @Volatile var turboOk = false
    @Volatile var ffmpegOk = false
    @Volatile var version = ""
    /** True while the browser is in incognito mode: downloads must not use the browser's cookies. */
    @Volatile private var incognitoOn = false
    var incognito: Boolean
        get() = incognitoOn
        set(v) {
            incognitoOn = v
            runCatching { Core.call("engine.incognito", JSONObject().put("on", v), settings = false) }
        }
    /** The result of the self-test of the core at the last start; Settings shows it. */
    @Volatile var coreReport: Report? = null
        private set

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
    private val quickInfos = LinkedHashMap<String, InfoJob>()
    internal val killed: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val main = Handler(Looper.getMainLooper())
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val prefs: SharedPreferences get() = app.getSharedPreferences("ytclip", Context.MODE_PRIVATE)
    val cookieFile: File get() = File(app.filesDir, "cookies.txt")

    // =====================  engine  =====================

    fun attach(ctx: Context) {
        app = ctx.applicationContext as Application
        Core.attach(app)
    }

    /**
     * Starts the engine and brings back the saved queue. Safe to call from the activity and from the
     * background service (after the system restarted it): [done] runs on the main thread with the error, or null.
     */
    fun boot(ctx: Context, done: (String?) -> Unit) {
        app = ctx.applicationContext as Application
        Core.attach(app)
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
                    // The core checks itself too: a handful of questions with known answers, asked of a core of its own.
                    runCatching { Core.obj("selftest", settings = false) }.getOrNull()?.let { r ->
                        val details = r.optJSONArray("details") ?: JSONArray()
                        val cases = r.optInt("cases")
                        val mismatches = r.optInt("mismatches")
                        coreReport = Report(cases, mismatches, (0 until details.length()).mapNotNull { details.opt(it) as? String })
                        Log.i("YtClip", "core self-test: $cases cases, $mismatches mismatches")
                    }
                    YoutubeDL.getInstance().init(app)
                    ffmpegOk = runCatching { FFmpeg.getInstance().init(app); true }.getOrDefault(false)
                    turboOk = runCatching { Aria2c.getInstance().init(app) }.isSuccess
                    // reading the saved queue and cleaning old work folders touch the disk: not on the main thread
                    runCatching { DL.restoreQueue(); DL.sweepOrphans() }
                    // the first start after the duplicate check was added: take its list from the existing history
                    runCatching { Core.call("done.seed") }
                }
                // from here on the core starts the queued downloads; without it the start-up has failed
                Core.call("engine.ready", JSONObject().put("turboOk", turboOk).put("ffmpegOk", ffmpegOk), settings = false)
                ready = true
                Log.i("YtClip", "engine ready") // the install test waits for this line
                change()
                pump()
                bgTasks()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // An Error must not take the app down with it: a class that failed to initialise, a library
                // that is not there. The start-up is reported as failed and the app stays usable.
                err = msgOf(e, msgOf(e.cause ?: e, app.getString(R.string.err_unknown)))
                runCatching { Log.e("YtClip", "engine start failed", e) }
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

    // =====================  the queue as the screens read it  =====================

    /** Root of the per-download work folders (external storage, so big temporary files do not fill the phone). */
    fun tasksRoot(): File = Core.tasksRoot(app)

    /** Brings the list the screens read in step with the queue of the core. */
    internal fun sync() {
        val rows = Core.rows("queue.view", settings = false)
        synchronized(tasks) {
            val old = tasks.associateBy { it.id }
            val same = rows.size == tasks.size && rows.indices.all { rows[it].optInt("id") == tasks[it].id }
            val list = ArrayList<Task>(rows.size)
            for (r in rows) {
                val id = r.optInt("id")
                val t = old[id] ?: Task(
                    id, r.optString("link"), r.optString("title"), null,
                    Opts.of(r.optJSONObject("o")), null, null, File(r.optString("dir"))
                )
                t.title = r.optString("title")
                t.info = if (r.isNull("info")) null else r.optString("info").takeIf { it.isNotEmpty() }?.let { File(it) }
                t.st = runCatching { St.valueOf(r.optString("st", "QUEUED")) }.getOrDefault(St.QUEUED)
                t.busy = r.optBoolean("busy")
                t.gone = r.optBoolean("gone")
                t.pct = r.optDouble("pct", -1.0).toFloat()
                t.speed = r.optString("speed")
                t.eta = r.optLong("eta", -1L)
                t.stage = r.optInt("stage")
                t.err = r.optString("err")
                t.phase = r.optString("phase")
                t.errFull = r.optString("errFull")
                t.attempts = r.optInt("attempts")
                t.bps = r.optLong("bps")
                t.post = r.optBoolean("post")
                t.clientIdx = r.optInt("clientIdx")
                t.est = r.optLong("est")
                t.parsedAt = r.optLong("parsedAt")
                t.notBefore = r.optLong("notBefore")
                t.duration = r.optInt("duration")
                t.note = r.optString("note")
                t.startNow = r.optBoolean("startNow")
                t.waiting = r.optBoolean("waiting")
                t.thumbUrl = r.optString("thumbUrl")
                list.add(t)
            }
            if (!same) {
                tasks.clear()
                tasks.addAll(list)
            }
        }
    }

    /** A copy of the queue that is safe to read from any thread. */
    fun snapshot(): List<Task> = Core.orElse(emptyList<Task>()) { sync(); synchronized(tasks) { tasks.toList() } }

    /** The task with [id] as the list the screens read has it ([sync] brings that list up to date first). */
    internal fun task(id: Int): Task? = synchronized(tasks) { tasks.firstOrNull { it.id == id } }

    fun change() {
        if (Looper.myLooper() == Looper.getMainLooper()) runCatching { onChange?.invoke() }
        else main.post { runCatching { onChange?.invoke() } }
    }

    internal fun postChange() {
        val n = System.currentTimeMillis()
        if (n - lastUi < 250) return
        lastUi = n
        main.post { change() }
    }

    /** A download was saved to the library: the open screen reloads its list of files. */
    internal fun saved() { main.post { runCatching { onSaved?.invoke() } } }

    /** Runs [block] on the main thread after [delayMs]. */
    internal fun later(delayMs: Long, block: () -> Unit) { main.postDelayed(block, delayMs) }

    /**
     * Android 15 stops a dataSync foreground service after 6 hours in 24 hours. The downloads are not stopped:
     * they keep running in this process, and the watchdog job keeps it alive until the app is opened again
     * (which resets Android's timer and lets the service start again).
     */
    fun onFgsTimeout() {
        if (!appReady()) return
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
        runCatching { Core.call("queue.release", settings = false) }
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
        if (!Core.available) return
        runCatching { Core.texts("queue.hold", settings = false) }.getOrDefault(emptyList()).forEach { destroy(it) }
        sync()
        DL.saveQueue()
        change()
    }

    /** The watchdog job runs again, or the app is open: the queue may continue. */
    fun release() {
        if (!held) return
        held = false
        runCatching { Core.call("queue.release", settings = false) }
        pump()
    }

    /** The user wants a waiting download to run now, ignoring the schedule window, Wi-Fi-only and metered pauses (this run only). */
    fun startNow(t: Task) {
        if (!Core.available) return
        val paused = t.st == St.PAUSED
        runCatching { Core.call("queue.startNow", JSONObject().put("id", t.id), settings = false) }
        sync()
        if (paused) { DL.saveQueue(); change(); pump() } else change()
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

    /**
     * Reads a video's details with one player client that needs no JavaScript and fetches nothing
     * else: a few seconds instead of a minute. Cached and shared like [info].
     */
    fun quickInfo(link: String): Deferred<File> = DL.jobFor(quickInfos, link, "ytclip-quick") { pid -> DL.extract(link, pid, quick = true) }

    // =====================  queue  =====================

    fun add(t: Task) {
        if (!Core.available) return
        val view = runCatching {
            Core.obj(
                "queue.add",
                JSONObject()
                    .put("id", t.id).put("link", t.link).put("title", t.title).put("dir", t.dir.absolutePath)
                    .put("o", t.o.args()).put("needInfo", t.job != null)
                    .put("info", t.info?.absolutePath ?: JSONObject.NULL)
                    .put("thumbUrl", t.thumbUrl).put("duration", t.duration).put("est", t.est)
            )
        }.getOrNull() ?: return
        sync()
        // what only this process has: the picture and the read of the details the sheet started
        task(view.optInt("id", t.id))?.let { v -> v.thumb = t.thumb; v.job = t.job }
        DL.saveQueue()
        change()
        pump()
    }

    /** What the screens show above the list and what the service needs to know. */
    private fun summary(): JSONObject = Core.obj("queue.summary", settings = false) ?: JSONObject()

    fun active() = Core.orElse(false) { summary().optBoolean("active") }
    fun totalSpeed(): Long = Core.orElse(0L) { summary().optLong("totalSpeed") }

    fun pump() {
        if (!ready) return // the engine is still starting: queued downloads wait for it
        if (held) return   // the watchdog job stopped the downloads: they continue on its next run
        if (!Core.available) return
        // the settings go along: how many downloads may run at once is read here
        val begun = Core.orElse(emptyList<Int>()) { Core.ints("queue.pump") }
        sync()
        begun.forEach { id -> scope.launch { DL.runTask(id) } }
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

    fun pause(t: Task) {
        if (!Core.available) return
        val r = runCatching { Core.obj("queue.pause", JSONObject().put("id", t.id), settings = false) }.getOrNull() ?: return
        r.optString("kill", "").takeIf { it.isNotEmpty() }?.let { destroy(it) }
        sync()
        DL.saveQueue()
        change(); pump()
    }

    fun resume(t: Task) {
        if (!Core.available) return
        runCatching { Core.call("queue.resume", JSONObject().put("id", t.id), settings = false) }
        sync()
        DL.saveQueue()
        change(); pump()
    }

    fun cancel(t: Task) {
        if (!Core.available) return
        val r = runCatching { Core.obj("queue.cancel", JSONObject().put("id", t.id), settings = false) }.getOrNull() ?: return
        r.optString("kill", "").takeIf { it.isNotEmpty() }?.let { destroy(it) }
        sync()
        DL.saveQueue()
        change(); pump()
    }

    fun cancelAll() {
        if (!Core.available) return
        runCatching { Core.texts("queue.cancelAll", settings = false) }.getOrDefault(emptyList()).forEach { destroy(it) }
        sync()
        DL.saveQueue()
        change(); pump()
    }

    fun pauseAll() {
        if (!Core.available) return
        runCatching { Core.texts("queue.pauseAll", settings = false) }.getOrDefault(emptyList()).forEach { destroy(it) }
        sync()
        DL.saveQueue()
        change(); pump()
    }

    fun resumeAll() {
        if (!Core.available) return
        runCatching { Core.call("queue.resumeAll", settings = false) }
        sync()
        DL.saveQueue()
        change(); pump()
    }

    /** Moves a waiting download to the front of the line: it starts before the other queued downloads. */
    fun runNext(t: Task) {
        if (!Core.available || t.st == St.RUNNING) return
        runCatching { Core.call("queue.runNext", JSONObject().put("id", t.id), settings = false) }
        sync()
        DL.saveQueue()
        change(); pump()
    }

    fun retryFailed() {
        if (!Core.available) return
        runCatching { Core.call("queue.retryFailed", settings = false) }
        sync()
        DL.saveQueue()
        change(); pump()
    }

    fun clearFailed() {
        if (!Core.available) return
        runCatching { Core.texts("queue.clearFailed", settings = false) }.getOrDefault(emptyList()).forEach { destroy(it) }
        sync()
        DL.saveQueue()
        change(); pump()
    }

    fun failedCount() = Core.orElse(0) { summary().optInt("failed") }

    /** Bytes still expected for the downloads that are queued or running (0 when their sizes are not known). */
    fun remainingBytes(): Long = Core.orElse(0L) { summary().optLong("remainingBytes") }

    /** Seconds until the running downloads are done at the current total speed, or -1 when that cannot be told. */
    fun etaSeconds(): Long = Core.orElse(-1L) { summary().optLong("etaSeconds", -1L) }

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
    fun clearTemp(): Long = Core.orElse(0L) { Core.long("queue.clearTemp", settings = false) }

    internal fun onWifi(): Boolean {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return false
        val c = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    /** True while the active network counts as metered (unknown: it does not, so a download is not held back). */
    internal fun metered(): Boolean = app.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true

    fun folderName(): String = Core.orElse("YtClip") { Core.text("folder.name") }

    // =====================  notifications  =====================

    internal var doneId = 100

    /** True once [attach] has stored the application context (only the object may look at the backing field). */
    internal fun appReady() = ::app.isInitialized
}
