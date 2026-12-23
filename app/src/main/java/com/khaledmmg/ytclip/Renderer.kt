/*
 * Copyright (C) 2026 khaledmmg
 *
 * This file is part of YtClip.
 * YtClip is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License version 3, as published by the Free Software Foundation.
 * YtClip is distributed WITHOUT ANY WARRANTY. See the LICENSE file for details.
 */

package com.khaledmmg.ytclip

import android.app.Dialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.MediaStore
import android.text.InputType
import android.text.TextUtils
import android.util.Log
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.khaledmmg.ytclip.engine.EngineSelfTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.TimeZone
import java.util.WeakHashMap

/**
 * Draws the screens the Rust core describes, and carries out what the core answers.
 *
 * The core sends a screen as a tree of elements (see `rust/ytclip-engine/src/core/screen/mod.rs`):
 * a kind (`col`, `row`, `text`, `switch`, `nav`, `list` …), its properties and its children. Every tap,
 * every change and every button of a dialog goes back to the core with the `ui` command; the answer is
 * the tree as it is now and the effects to carry out (a dialog, a file to pick, a text to show).
 *
 * Nothing here knows what a screen looks like. A view is made for a kind, and a view that is already
 * there for an element (the same id, or the same kind in the same place) is kept and updated, so the
 * scroll position, the focus and what is typed stay where they are.
 */
internal class Renderer(private val host: MainActivity) {

    /** The dialogs that are open, by the id the core gave them. */
    private val dialogs = mutableMapOf<String, Dialog>()

    /** What the request for a place to save to carried, by the id of the request. */
    private val requests = mutableMapOf<String, JSONObject>()

    /** The file pickers and the file creators, by the id of the request they answer. */
    private val openers = mutableMapOf<String, ActivityResultLauncher<Array<String>>>()
    private val creators = mutableMapOf<String, ActivityResultLauncher<String>>()

    /** The tree as it was applied to a view last, to leave alone what did not change. */
    private val seen = WeakHashMap<View, String>()

    /** The layout params a view was given when it was made, before the tree changed them. */
    private val defaults = WeakHashMap<View, ViewGroup.LayoutParams>()

    /** What a view answered by itself when it was made: a switch and a text field take a tap on their own. */
    private val own = WeakHashMap<View, Pair<Boolean, Boolean>>()

    /** The names of the ids, to tell the core which tab was tapped. */
    private val names: Map<Int, String> = Res.ids.entries.associate { it.value to it.key }

    /** The bar with the tabs, once the core described it. */
    private var nav: BottomNavigationView? = null

    /** What lies over the screens (the player), once the core asked for it. */
    private var overlay: FrameLayout? = null

    /** The panes change together, so an old hide animation cannot hide a pane that just opened. */
    private val panelWanted = WeakHashMap<View, Boolean>()
    private val panelRunning = WeakHashMap<View, Boolean>()
    private val panelGeneration = WeakHashMap<View, Int>()
    private var panelUpdate = false

    /** The bars that are being slid by the user: the tree must not put their value back meanwhile. */
    private val sliding = WeakHashMap<SeekBar, Boolean>()

    /** The picture each button shows, to change it only when the tree asks for another one. */
    private val icons = WeakHashMap<View, Int>()

    /** The pictures the rows of the lists show, by what they are a picture of (`file:<uri>` or `task:<id>`). */
    private val pictures = LruCache<String, Bitmap>(60)

    /** What each picture view waits for. */
    private val wanted = WeakHashMap<ImageView, String>()

    /** The rows each list was given last, to leave it alone when they are the same. */
    private val shownRows = WeakHashMap<RecyclerView, String>()

    /** The sample each graph was given last. */
    private val pushed = WeakHashMap<SpeedGraphView, Long>()

    /** A redraw was asked for while an answer is being drawn. */
    private var refreshPosted = false

    /** While a tree is applied, a view that changes does not send an event. */
    private var quiet = 0

    /** How often the player told the core where it is; every fourth time is written to the log. */
    private var told = 0

    /** What changed, newest first, as the changelog shows it. */
    private val changelog: JSONArray by lazy {
        JSONArray(
            listOf(
                R.array.changelog_13_7,
                R.array.changelog_13_6,
                R.array.changelog_12_1,
                R.array.changelog_12_0,
                R.array.changelog_11_1,
                R.array.changelog_11_0
            ).flatMap { host.resources.getStringArray(it).toList() }
        )
    }

    // =====================  what the host asks  =====================

    /** Asks the core for the screens as they are now and draws them. */
    fun refresh() {
        show(ask(JSONObject().put("op", "render")))
    }

    /** The back button: draw the screen the core answers with, and say whether it handled it. */
    fun back(): Boolean {
        val answer = ask(JSONObject().put("op", "back"))
        show(answer)
        return answer.optJSONObject("v")?.optBoolean("handled", false) == true
    }

    /** A tap on the element [id] of the screens, as if the user had tapped it (the old layout has buttons for some). */
    fun tap(id: String) {
        event(id, "tap")
    }

    /** Opens the tab with the resource id [id]. */
    fun select(id: Int) {
        nav?.selectedItemId = id
    }

    /** Opens a file in the player, over the screens. */
    fun play(uri: String, title: String, mime: String) {
        event("player", "open", JSONObject().put("uri", uri).put("title", title).put("mime", mime))
    }

    /** True while a file is being played over the screens. */
    val playerOpen: Boolean get() = overlay != null

    /** The app leaves the screen: a playing file pauses, and goes on when the app comes back. */
    fun playerPause() {
        event("player", "pause")
    }

    fun playerResume() {
        event("player", "resume")
    }

    /** The tab that is open, as a resource id; 0 when there is none. */
    fun tab(): Int = nav?.selectedItemId ?: 0

    /**
     * Something the core cannot see changed (a download moved on): the screens are drawn again, once the
     * answer at hand is drawn, so that an older answer never takes the place of a newer one.
     */
    fun refreshSoon() {
        if (refreshPosted || !host.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        refreshPosted = true
        host.window.decorView.post {
            refreshPosted = false
            refresh()
        }
    }

    /** A file was saved to the library: its list is read again when the Downloads tab is open. */
    fun filesNow() {
        if (tab() == R.id.nav_downloads && !playerOpen) files(JSONObject().put("id", "library").put("full", true))
    }

    /**
     * While a download runs, the core is told every half second: it keeps the speed its meter shows.
     * Nothing is sent while no download runs, while another tab is open and while the app is away.
     */
    fun startMeter() {
        host.lifecycleScope.launch {
            while (true) {
                val running = DL.snapshot().count { it.st == DL.St.RUNNING }
                delay(if (running > 0) 500 else 1500) // nothing is running: look less often
                if (running > 0 && tab() == R.id.nav_downloads && !playerOpen &&
                    host.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                ) event("meter", "tick")
            }
        }
    }

    /** Registers what the core may ask for: files to read and places to write to. */
    fun registerFiles() {
        for (id in listOf("links", "restore")) {
            openers[id] = host.registerForActivityResult(ActivityResultContracts.OpenDocument()) { picked(id, it) }
        }
        creators["backup"] = host.registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { chosen("backup", it) }
        creators["history"] = host.registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { chosen("history", it) }
    }

    // =====================  the core  =====================

    /**
     * Sends a command to the core, carries out the effects of its answer and returns the answer
     * (`v` is what it found, `fx` what it asked for). A core that cannot answer is told to the user.
     */
    private fun ask(args: JSONObject, commit: Boolean = false): JSONObject {
        return try {
            val answer = Core.call("ui", args.put("facts", facts()), commit = commit)
            val fx = answer.optJSONArray("fx")
            if (fx != null) for (i in 0 until fx.length()) {
                val e = fx.optJSONObject(i)
                if (e != null) perform(e)
            }
            answer
        } catch (e: Core.Failure) {
            Log.e("YtClip", "the core did not answer: ${e.reason}")
            if (args.optString("id", "") == "video") Log.i("YtClip", "player: the core did not answer: ${e.reason}")
            host.say(e.reason)
            JSONObject()
        }
    }

    /** What the core cannot find out itself: what the engine and the device report. */
    private fun facts(): JSONObject {
        val engine = EngineSelfTest.result
        val core = DL.coreReport
        return JSONObject()
            .put("ready", DL.ready)
            .put("exempt", Background.exempt(host))
            .put("imported", DL.imported())
            .put("signedIn", DL.signedIn())
            .put("version", DL.version)
            .put("fallbacks", EngineSelfTest.fallbacks)
            .put("appVersion", appVersion(host))
            .put("changelog", changelog)
            .put(
                "engine",
                engine?.let { JSONObject().put("native", it.native).put("cases", it.cases).put("mismatches", it.mismatches).put("details", JSONArray(it.details)) }
                    ?: JSONObject.NULL
            )
            .put(
                "core",
                core?.let { JSONObject().put("cases", it.cases).put("mismatches", it.mismatches).put("details", JSONArray(it.details)) }
                    ?: JSONObject.NULL
            )
    }

    /** Tells the core what the user did with the element [id]. */
    private fun event(id: String, ev: String, value: Any? = null) {
        if (quiet > 0) {
            if (id == "video") Log.i("YtClip", "player: said nothing ($ev): a screen is being drawn")
            return
        }
        val args = JSONObject().put("op", "event").put("id", id).put("ev", ev)
        if (value != null && value !== JSONObject.NULL) args.put("v", value)
        val answer = ask(args)
        if (id == "video" && told++ % 4 == 0) {
            // What the player says and what the core made of it, so that a place that does not move
            // can be told from a player that does not say where it is.
            val at = (value as? JSONObject)?.optLong("pos", -1) ?: -1
            val root = answer.optJSONObject("v")?.optJSONObject("root")
            Log.i("YtClip", "player: told the core $ev at $at ms; it says ${textIn(root, "playerPos") ?: "nothing"}")
        }
        show(answer)
    }

    /** The text of the element with the id [id] in a tree of the core; null when it is not there. */
    private fun textIn(node: JSONObject?, id: String): String? {
        if (node == null) return null
        if (node.optString("id", "") == id) return node.optString("text", "")
        textIn(node.optJSONObject("overlay"), id)?.let { return it }
        val kids = node.optJSONArray("kids") ?: return null
        for (i in 0 until kids.length()) {
            val found = textIn(kids.optJSONObject(i), id)
            if (found != null) return found
        }
        return null
    }

    /** Tells the core what was chosen in the dialog [id]: a button, an item, a box, the time. */
    private fun answer(id: String, which: String, extra: JSONObject) {
        if (quiet > 0) return
        val args = JSONObject().put("op", "dialog").put("id", id).put("which", which)
        for (key in extra.keys()) args.put(key, extra.get(key))
        show(ask(args))
    }

    /** Tells the core what an effect found out. */
    private fun result(args: JSONObject, commit: Boolean = false) {
        show(ask(args.put("op", "result"), commit))
    }

    // =====================  the tree  =====================

    /** Draws the window of an answer. */
    private fun show(answer: JSONObject) {
        val root = answer.optJSONObject("v")?.optJSONObject("root") ?: return
        quiet++
        try {
            if (root.optString("t", "") == "legacy") legacy(root) else draw(host.ui.root, root)
        } finally {
            quiet--
        }
    }

    /**
     * The old layout, while the screens move to the core: the panes of the layout are shown or
     * hidden as the core says, and the views the core describes take the place of the old ones
     * with the same id (the bar, the Downloads tab and the Settings tab). What the core puts over
     * everything (the player) is drawn above the layout.
     */
    private fun legacy(root: JSONObject) {
        val panes = root.optJSONObject("panes") ?: JSONObject()
        val replace = root.optJSONObject("replace") ?: JSONObject()
        // On the first answer the XML panes are replaced. After that they are renderer views, and
        // their visibility is changed as one transition rather than one view at a time.
        val animate = panelViews().any { it.tag is String }
        panelUpdate = animate
        try {
            for (name in replace.keys()) {
                val node = replace.optJSONObject(name)
                if (node != null) swap(name, node)
            }
        } finally {
            panelUpdate = false
        }
        if (animate) transitionPanels(panes, replace)
        else pane(host.ui.browsePane, panes.optBoolean("browsePane", false))
        over(root.optJSONObject("overlay"))
    }

    /** The three panes below the bar, including the old Browse pane. Look them up live: binding
     * keeps the XML pane that `swap` removed, not the renderer's replacement. */
    private fun panelViews(): List<View> {
        val root = host.ui.root as? ViewGroup ?: return emptyList()
        return listOfNotNull(
            root.findViewById<View>(R.id.browsePane),
            root.findViewById<View>(R.id.downloadsPane),
            root.findViewById<View>(R.id.settingsPane)
        )
    }

    /** The visibility a pane's node asks for; `keep` without `show` leaves it where it is. */
    private fun panelShow(node: JSONObject?, view: View): Boolean {
        if (node == null) return view.visibility == View.VISIBLE
        if (node.optBoolean("keep", false) && !node.has("show")) return view.visibility == View.VISIBLE
        return node.optBoolean("show", true)
    }

    /** Cross-fades the old and new panes, and cancels stale end actions on a quick tab change. */
    private fun transitionPanels(panes: JSONObject, replace: JSONObject) {
        val wanted = panelViews().associate { view ->
            val show = when (view.id) {
                R.id.browsePane -> panes.optBoolean("browsePane", view.visibility == View.VISIBLE)
                R.id.downloadsPane -> panelShow(replace.optJSONObject("downloadsPane"), view)
                R.id.settingsPane -> panelShow(replace.optJSONObject("settingsPane"), view)
                else -> view.visibility == View.VISIBLE
            }
            view to show
        }
        for ((view, show) in wanted) animatePanel(view, show)
    }

    private fun animatePanel(view: View, show: Boolean) {
        val previous = panelWanted[view]
        val running = panelRunning[view] == true
        panelWanted[view] = show
        // A playback report can redraw the same panes while their fade is running. Leave that fade
        // alone; only a new desired state (or a view changed outside this transition) starts one.
        if (host.anim() && previous == show && running) return
        // Increment before cancelling: an old end action must not finish the new animation.
        val generation = (panelGeneration[view] ?: 0) + 1
        panelGeneration[view] = generation
        view.animate().cancel()
        panelRunning[view] = false
        val visible = view.visibility == View.VISIBLE
        if (!host.anim() || visible == show) {
            view.visibility = if (show) View.VISIBLE else View.GONE
            view.alpha = 1f
            view.translationY = 0f
            return
        }
        if (show) {
            view.visibility = View.VISIBLE
            view.alpha = 0f
            view.translationY = host.dp(8).toFloat()
            panelRunning[view] = true
            view.animate().alpha(1f).translationY(0f).setDuration(180).withEndAction {
                if (panelGeneration[view] == generation) panelRunning[view] = false
            }.start()
        } else {
            panelRunning[view] = true
            view.animate().alpha(0f).translationY(-host.dp(8).toFloat()).setDuration(160).withEndAction {
                if (panelGeneration[view] == generation) {
                    panelRunning[view] = false
                    // A newer answer may already have asked for this pane to stay open.
                    if (panelWanted[view] == false) {
                        view.visibility = View.GONE
                        view.alpha = 1f
                        view.translationY = 0f
                    }
                }
            }.start()
        }
    }

    /** Draws what lies over the screens in a box above the layout, or takes the box away. */
    private fun over(node: JSONObject?) {
        val box = overlay
        if (node == null) {
            if (box != null) {
                overlay = null
                // a quiet fade-out, unless the user or the system prefers no motion
                if (host.anim()) {
                    box.animate().alpha(0f).setDuration(160).withEndAction {
                        (box.parent as? ViewGroup)?.removeView(box)
                    }.start()
                } else {
                    (box.parent as? ViewGroup)?.removeView(box)
                }
            }
            return
        }
        val target = box ?: FrameLayout(host).also {
            overlay = it
            // The box fills the window, also behind the bars of the system, and is black there. What
            // it shows keeps clear of the bars: the title, the button that closes the player and the
            // controls are not covered by them. With the bars hidden (fullscreen) there is no room
            // to keep clear of, and the picture fills the screen.
            it.setBackgroundColor(0xFF000000.toInt())
            ViewCompat.setOnApplyWindowInsetsListener(it) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
            host.findViewById<ViewGroup>(android.R.id.content).addView(
                it,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            ViewCompat.requestApplyInsets(it)
            // a window that is built again (the theme changed) comes back the way the player left it
            fullscreen(node.optBoolean("fullscreen", false))
            // the player eases in, unless motion is off
            if (host.anim()) {
                it.alpha = 0f
                it.scaleX = 0.98f
                it.scaleY = 0.98f
                it.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start()
            }
        }
        draw(target, node)
    }

    /**
     * Puts the view of [node] where the view with the id [name] is; the first time it replaces the old
     * one. The old view is replaced in the parent that holds it, which is not always the root of the
     * layout: the bar is a child of the root, the Settings pane a child of the frame above it. Added
     * to the root instead, the pane would sit under the bar, and every later answer of the core would
     * add another pane below it, where there is no room left.
     */
    private fun swap(name: String, node: JSONObject) {
        val id = Res.ids[name] ?: return
        val root = host.ui.root as? ViewGroup ?: return
        val current = root.findViewById<View>(id) ?: return
        if (current.tag is String) { // a view of the renderer is already there
            apply(current, node)
            return
        }
        val parent = current.parent as? ViewGroup ?: return
        val index = parent.indexOfChild(current)
        val params = current.layoutParams ?: return
        parent.removeView(current)
        val view = make(node, keyOf(node, 0))
        view.id = id
        parent.addView(view, index, params)
        defaults[view] = ViewGroup.LayoutParams(params)
        apply(view, node)
    }

    /** Shows or hides a pane of the old layout; a pane that opens fades in. */
    private fun pane(view: View, show: Boolean) {
        if (!show) {
            view.visibility = View.GONE
        } else if (view.visibility != View.VISIBLE) {
            host.fadeIn(view)
        }
    }

    /**
     * Draws the children of [node] in [parent]. A child that is already there (the view with the
     * same key) is kept and updated; any other is made. Views that are not needed any more go, and
     * the others are put in the order of the tree.
     */
    private fun draw(parent: ViewGroup, node: JSONObject) {
        val kids = node.optJSONArray("kids") ?: JSONArray()
        val old = ArrayList<View>(parent.childCount)
        for (i in 0 until parent.childCount) old.add(parent.getChildAt(i))
        val used = BooleanArray(old.size)
        val wanted = ArrayList<View>(kids.length())
        for (i in 0 until kids.length()) {
            val kid = kids.optJSONObject(i) ?: continue
            val key = keyOf(kid, i)
            var at = -1
            for (j in old.indices) {
                if (!used[j] && old[j].tag == key) {
                    at = j
                    break
                }
            }
            if (at < 0) {
                val view = make(kid, key)
                parent.addView(view) // the layout params its parent gives a child
                defaults[view] = ViewGroup.LayoutParams(view.layoutParams)
                apply(view, kid)
                wanted.add(view)
            } else {
                used[at] = true
                apply(old[at], kid)
                wanted.add(old[at])
            }
        }
        for (j in old.indices) if (!used[j]) parent.removeView(old[j])
        for (i in wanted.indices) {
            val view = wanted[i]
            if (parent.getChildAt(i) !== view) {
                parent.removeView(view)
                parent.addView(view, i)
            }
        }
    }

    /** What tells the view of a child from the view of another: its key or its id, or its kind and its place. */
    private fun keyOf(node: JSONObject, index: Int): String {
        val key = node.optString("key", "")
        val id = node.optString("id", "")
        val kind = node.optString("t", "")
        return when {
            key.isNotEmpty() -> "$key\u0000$kind"
            id.isEmpty() -> "$kind\u0000$index"
            else -> "$id\u0000$kind"
        }
    }

    /** A new view for [node], without its children. */
    private fun make(node: JSONObject, key: String): View {
        val view: View = when (node.optString("t", "")) {
            "col" -> LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
            "row" -> LinearLayout(host).apply { orientation = LinearLayout.HORIZONTAL }
            "frame" -> FrameLayout(host)
            "scroll" -> ScrollView(host)
            "hscroll" -> HorizontalScrollView(host)
            "card" -> MaterialCardView(host, null, cardStyle(node.optString("style", "")))
            "text" -> TextView(host)
            "input" -> EditText(host).apply {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                inputType = InputType.TYPE_CLASS_TEXT
                doAfterTextChanged { event(node.optString("id", ""), "change", it?.toString().orEmpty()) }
            }
            "switch" -> MaterialSwitch(host)
            "check" -> AppCompatCheckBox(host).apply {
                isFocusable = false
                isFocusableInTouchMode = false
            }
            "chip" -> Chip(host, null, com.google.android.material.R.style.Widget_Material3_Chip_Filter).apply { isCheckable = true }
            "bar" -> LinearProgressIndicator(host).apply {
                max = 100
                trackThickness = host.dp(4)
                trackCornerRadius = host.dp(2)
            }
            "image" -> ImageView(host).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                val behind = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceVariant, 0)
                // the picture is cut to the round corners of its background, which is the colour behind it
                background = GradientDrawable().apply { cornerRadius = host.dp(12).toFloat(); setColor(behind) }
                clipToOutline = true
            }
            "graph" -> SpeedGraphView(host)
            "list" -> RecyclerView(host).apply {
                layoutManager = LinearLayoutManager(host)
                itemAnimator = null // rows that change several times a second: no cross-fade
                adapter = Rows()
            }
            "nav" -> BottomNavigationView(host)
            "button" -> button(node)
            "seek" -> SeekBar(host).apply {
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                        if (fromUser) event(node.optString("id", ""), "change", value.toLong())
                    }

                    override fun onStartTrackingTouch(bar: SeekBar) {
                        sliding[bar] = true
                    }

                    override fun onStopTrackingTouch(bar: SeekBar) {
                        sliding.remove(bar)
                        event(node.optString("id", ""), "commit", bar.progress.toLong())
                    }
                })
            }
            "player" -> PlayerView(host) { id, ev, v -> event(id, ev, v) }
            else -> View(host) // a divider, a dot, or something the renderer does not know
        }
        view.tag = key
        val id = node.optString("id", "")
        if (id.isNotEmpty()) Res.ids[id]?.let { view.id = it }
        own[view] = view.isClickable to view.isLongClickable
        return view
    }

    /**
     * A new view for a button: a picture when it has no text, a button of the theme when it has.
     * A `button` without a `tap` is drawn but does nothing, so a bar that should not answer the
     * first time can be drawn with the buttons it will show.
     */
    private fun button(node: JSONObject): View {
        if (node.optString("text", "").isEmpty()) {
            return ImageButton(host).apply {
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                showButton(this, node)
            }
        }
        // The filled button of the theme, or one of its other kinds: without a background, with an outline, tonal.
        val style = when (node.optString("bg", "")) {
            "borderless" -> androidx.appcompat.R.attr.borderlessButtonStyle
            "outlined" -> com.google.android.material.R.attr.materialButtonOutlinedStyle
            "tonal" -> com.google.android.material.R.attr.materialButtonTonalStyle
            else -> 0
        }
        return MaterialButton(host, null, style).apply {
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            showButton(this, node)
        }
    }

    /**
     * Makes the button [view] show what [node] says: its text, its icon or both, and what it is
     * called. The icon is drawn in the colour of the text (`fg`), or in the colour of the theme when
     * the button has no text. The tree is applied again whenever the node changes, so a button
     * whose text or picture changes (the speed of the player, play and pause) follows the tree.
     */
    private fun showButton(view: View, node: JSONObject) {
        val label = node.optString("text", "")
        val icon = Res.drawables[node.optString("icon", "")] ?: 0
        val desc = node.optString("desc", "")
        val shown = icons[view] ?: 0
        if (view is ImageButton) {
            if (shown != icon) {
                view.setImageResource(icon)
                icons[view] = icon
            }
            view.contentDescription = if (desc.isEmpty()) null else desc
            if (node.has("fg")) view.imageTintList = ColorStateList.valueOf(color(view, node.get("fg")))
        } else if (view is MaterialButton) {
            if (view.text.toString() != label) view.text = label
            if (shown != icon) {
                if (icon == 0) view.setIcon(null) else view.setIconResource(icon)
                icons[view] = icon
            }
            if (desc.isNotEmpty()) view.contentDescription = desc
            if (node.has("size")) view.setTextSize(TypedValue.COMPLEX_UNIT_SP, node.getDouble("size").toFloat())
        }
    }

    /** Makes [view] show [node]: how it looks, what it does when it is tapped, and its children. */
    private fun apply(view: View, node: JSONObject) {
        val kind = node.optString("t", "")
        val id = node.optString("id", "")
        val signature = node.toString()
        // What the user changes keeps a state of its own: a switch that was switched while the core
        // asked a question has to be put back, although the tree says what it said before.
        if (kind != "switch" && kind != "check" && kind != "chip" && kind != "input" && kind != "nav" && kind != "seek" &&
            kind != "player" && seen[view] == signature
        ) return
        seen[view] = signature
        val shown = node.optBoolean("show", true)
        val panel = panelUpdate && (view.id == R.id.browsePane || view.id == R.id.downloadsPane || view.id == R.id.settingsPane)
        if (node.optBoolean("keep", false)) {
            // the core leaves the element as it is (a tab that is not open, a screen under the player)
            if (!panel) view.visibility = if (shown) View.VISIBLE else View.GONE
            return
        }
        val wasShown = view.visibility == View.VISIBLE
        if (!panel) {
            view.alpha = node.optDouble("alpha", 1.0).toFloat()
            view.visibility = if (shown) View.VISIBLE else View.GONE
            if (shown && !wasShown && node.optString("fx", "") == "fade") host.fadeIn(view)
        }
        if (node.has("pad")) {
            val p = node.getJSONArray("pad")
            view.setPaddingRelative(host.dp(p.getInt(0)), host.dp(p.getInt(1)), host.dp(p.getInt(2)), host.dp(p.getInt(3)))
        }
        layout(view, node)
        if (node.has("bg")) background(view, node.get("bg"))
        if (node.has("fg")) (view as? TextView)?.setTextColor(color(view, node.get("fg")))
        if (node.has("gravity")) {
            val g = gravity(node.getString("gravity"))
            if (view is LinearLayout) view.gravity = g
            if (view is TextView) view.gravity = g
        }
        touch(view, node, id)
        when (kind) {
            "button" -> showButton(view, node)
            "text" -> {
                if (id == "playerPos") {
                    val was = (view as TextView).text.toString()
                    val now = node.optString("text", "")
                    if (was != now) Log.i("YtClip", "player: the place on the screen goes from $was to $now")
                }
                text(view as TextView, node)
            }
            "input" -> input(view as EditText, node, id)
            "switch" -> switch(view as MaterialSwitch, node, id)
            "check" -> check(view as CheckBox, node, id)
            "chip" -> chip(view as Chip, node)
            "bar" -> progress(view as LinearProgressIndicator, node)
            "image" -> image(view as ImageView, node)
            "graph" -> graph(view as SpeedGraphView, node)
            "list" -> listRows(view as RecyclerView, node)
            "dot" -> dot(view, node)
            "nav" -> bar(view as BottomNavigationView, node)
            "seek" -> seek(view as SeekBar, node)
            "player" -> (view as PlayerView).apply(node)
        }
        if (view is ViewGroup && kind != "nav" && kind != "player" && kind != "list") draw(view, node)
    }

    /** The size and the margins of [view] as [node] says. */
    private fun layout(view: View, node: JSONObject) {
        val lp = view.layoutParams ?: return
        val base = defaults[view] ?: lp
        val width = if (node.has("w")) length(node.getInt("w")) else base.width
        val height = when {
            node.has("h") -> length(node.getInt("h"))
            node.optString("t", "") == "divider" -> 1
            else -> base.height
        }
        var changed = width != lp.width || height != lp.height
        lp.width = width
        lp.height = height
        if (lp is ViewGroup.MarginLayoutParams) {
            val mt = if (node.has("mt")) host.dp(node.getInt("mt")) else 0
            val mb = if (node.has("mb")) host.dp(node.getInt("mb")) else 0
            val ms = if (node.has("ms")) host.dp(node.getInt("ms")) else 0
            val me = if (node.has("me")) host.dp(node.getInt("me")) else 0
            if (mt != lp.topMargin || mb != lp.bottomMargin || ms != lp.marginStart || me != lp.marginEnd) changed = true
            lp.topMargin = mt
            lp.bottomMargin = mb
            lp.marginStart = ms
            lp.marginEnd = me
        }
        when (lp) {
            is LinearLayout.LayoutParams -> {
                val weight = node.optDouble("weight", 0.0).toFloat()
                val g = if (node.has("lg")) gravity(node.getString("lg")) else -1
                if (weight != lp.weight || g != lp.gravity) changed = true
                lp.weight = weight
                lp.gravity = g
            }
            is FrameLayout.LayoutParams -> {
                val g = if (node.has("lg")) gravity(node.getString("lg")) else -1
                if (g != lp.gravity) changed = true
                lp.gravity = g
            }
        }
        if (changed) view.requestLayout()
    }

    /** A size of the tree in dp: -1 as large as the parent, -2 as small as the content. */
    private fun length(value: Int): Int = when (value) {
        -1 -> ViewGroup.LayoutParams.MATCH_PARENT
        -2 -> ViewGroup.LayoutParams.WRAP_CONTENT
        else -> host.dp(value)
    }

    /** A gravity of the tree: `center`, `top`, `center_vertical` … or several of them with `|`. */
    private fun gravity(name: String): Int {
        var g = Gravity.NO_GRAVITY
        for (part in name.split('|')) {
            g = g or when (part) {
                "center" -> Gravity.CENTER
                "center_vertical" -> Gravity.CENTER_VERTICAL
                "center_horizontal" -> Gravity.CENTER_HORIZONTAL
                "start" -> Gravity.START
                "end" -> Gravity.END
                "top" -> Gravity.TOP
                "bottom" -> Gravity.BOTTOM
                "fill" -> Gravity.FILL
                else -> Gravity.NO_GRAVITY
            }
        }
        return g
    }

    /** A colour of the tree (0xAARRGGBB, or `primary` for the accent of the theme) as Android wants it. */
    private fun color(view: View, value: Any): Int = when (value) {
        is Number -> value.toLong().toInt()
        "primary" -> MaterialColors.getColor(view, androidx.appcompat.R.attr.colorPrimary, 0)
        else -> 0
    }

    /**
     * The background of [view]: a colour, `selectable` for the ripple of a row, `borderless` for an icon
     * button without one, `badge` for the dark rounded label over a picture, `none` for nothing at all.
     */
    private fun background(view: View, value: Any) {
        when (value) {
            is Number -> view.setBackgroundColor(color(view, value))
            "selectable" -> {
                val tv = TypedValue()
                host.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                view.setBackgroundResource(tv.resourceId)
            }
            "borderless" -> if (view is ImageButton) {
                val tv = TypedValue()
                host.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
                view.setBackgroundResource(tv.resourceId)
            }
            "badge" -> view.setBackgroundResource(R.drawable.bg_badge)
            "none" -> view.setBackgroundResource(0)
        }
    }

    /** A bar to slide: its range and its place. While the user slides it the tree does not move it back. */
    private fun seek(view: SeekBar, node: JSONObject) {
        val max = node.optLong("max", 100).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
        if (view.max != max) view.max = max
        if (sliding[view] != true) {
            val value = node.optLong("val", 0).coerceIn(0L, max.toLong()).toInt()
            if (view.progress != value) view.progress = value
        }
    }

    /**
     * What a tap and a long press on [view] do. A view that does nothing itself lets the tap through
     * to its parent: `setOnClickListener(null)` makes a view clickable, and a clickable view takes
     * the tap although it has nothing to do with it (the title of a row would swallow the tap on the row).
     */
    private fun touch(view: View, node: JSONObject, id: String) {
        val value = node.opt("val")
        val toggle = node.optString("toggle", "")
        val tap: View.OnClickListener? = when {
            toggle.isNotEmpty() -> View.OnClickListener { (find(view, toggle) as? MaterialSwitch)?.toggle() }
            node.optBoolean("tap", false) -> View.OnClickListener { event(id, "tap", value) }
            else -> null
        }
        val long = node.optBoolean("long", false)
        val was = own[view]
        view.setOnClickListener(tap)
        view.isClickable = tap != null || was?.first == true
        view.setOnLongClickListener(if (long) View.OnLongClickListener { event(id, "long", value); true } else null)
        view.isLongClickable = long || was?.second == true
    }

    /** The view of the element [id] inside [view], or null. */
    private fun find(view: View, id: String): View? {
        val tag = view.tag
        if (tag is String && tag.startsWith("$id\u0000")) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = find(view.getChildAt(i), id)
                if (found != null) return found
            }
        }
        return null
    }

    private fun text(view: TextView, node: JSONObject) {
        val raw = node.optString("text", "")
        val shown = if (node.optBoolean("upper", false)) raw.uppercase() else raw
        if (view.text.toString() != shown) view.text = shown
        if (node.has("size")) view.setTextSize(TypedValue.COMPLEX_UNIT_SP, node.getDouble("size").toFloat())
        view.setTypeface(view.typeface, if (node.optBoolean("bold", false)) Typeface.BOLD else Typeface.NORMAL)
        view.letterSpacing = node.optDouble("ls", 0.0).toFloat()
        // A text with `max` stays on that many lines, however long it is (the title of the player).
        if (node.has("max")) {
            val lines = node.getInt("max")
            if (view.maxLines != lines) view.maxLines = lines
            if (view.isSingleLine != (lines == 1)) view.isSingleLine = lines == 1
        }
        val ell = if (node.optBoolean("ell", false)) TextUtils.TruncateAt.END else null
        if (view.ellipsize != ell) view.ellipsize = ell
        if (node.optBoolean("shadow", false)) view.setShadowLayer(3f, 0f, 1f, 0xFF000000.toInt())
    }

    private fun input(view: EditText, node: JSONObject, id: String) {
        val text = node.optString("val", "")
        if (view.text.toString() != text) view.setText(text)
        val hint = node.optString("hint", "")
        if (view.hint != hint) view.hint = hint
        // only what differs: every change of the input type would start the keyboard again
        val multi = node.optBoolean("multi", false)
        if (view.isSingleLine == multi) view.isSingleLine = !multi
        val lines = if (multi) 3 else 1
        if (view.minLines != lines) view.minLines = lines
        val ime = if (node.optString("ime", "") == "search") EditorInfo.IME_ACTION_SEARCH else EditorInfo.IME_ACTION_DONE
        if (view.imeOptions != ime) view.imeOptions = ime
        view.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                event(id, "submit", view.text.toString())
                true
            } else {
                false
            }
        }
    }

    private fun switch(view: MaterialSwitch, node: JSONObject, id: String) {
        view.setOnCheckedChangeListener(null)
        val label = node.optString("text", "")
        if (view.text.toString() != label) view.text = label
        view.isChecked = node.optBoolean("on", false)
        view.setOnCheckedChangeListener { _, checked -> event(id, "change", checked) }
    }

    /** A box to tick: its state, and what it says when it is ticked or unticked. */
    private fun check(view: CheckBox, node: JSONObject, id: String) {
        view.setOnCheckedChangeListener(null)
        view.isChecked = node.optBoolean("on", false)
        view.setOnCheckedChangeListener { _, checked ->
            // the row it belongs to goes with the event: every row has a box with the same id
            event(id, "change", JSONObject().put("on", checked).put("val", node.optString("val", "")))
        }
    }

    /** A filter chip: its text and whether it is the one chosen. It switches itself when it is tapped. */
    private fun chip(view: Chip, node: JSONObject) {
        val label = node.optString("text", "")
        if (view.text.toString() != label) view.text = label
        view.isChecked = node.optBoolean("on", false)
    }

    /** A bar that fills up: how far it is, or that it does not know yet. */
    private fun progress(view: LinearProgressIndicator, node: JSONObject) {
        val indeterminate = node.optBoolean("indeterminate", false)
        if (view.isIndeterminate != indeterminate) view.isIndeterminate = indeterminate
        if (!indeterminate) view.setProgressCompat(node.optInt("val", 0).coerceIn(0, 100), false)
    }

    /**
     * The picture of a row: `src` says what it is a picture of (`file:<uri>` of the library, `task:<id>`
     * of the queue, with `url` to fetch it from when the download kept none). A picture that is not at
     * hand is fetched off the main thread; the view shows it when it arrives, unless it shows another
     * one by then. An `icon` is a drawable of the app instead.
     */
    private fun image(view: ImageView, node: JSONObject) {
        val icon = node.optString("icon", "")
        if (icon.isNotEmpty()) {
            view.setImageResource(Res.drawables[icon] ?: 0)
            return
        }
        val key = node.optString("src", "")
        wanted[view] = key
        view.contentDescription = node.optString("desc", "").takeIf { it.isNotEmpty() }
        if (key.isEmpty()) {
            view.setImageDrawable(null)
            return
        }
        pictures.get(key)?.let {
            view.setImageBitmap(it)
            return
        }
        view.setImageDrawable(null)
        val url = node.optString("url", "")
        val mime = node.optString("mime", "")
        val show = { bmp: Bitmap? ->
            if (bmp != null) {
                pictures.put(key, bmp)
                if (wanted[view] == key) view.setImageBitmap(bmp)
            }
        }
        if (key.startsWith("task:")) {
            val kept = key.removePrefix("task:").toIntOrNull()?.let { DL.task(it)?.thumb }
            if (kept != null) show(kept) else if (url.isNotEmpty()) host.loadThumb(url) { show(it) }
            return
        }
        host.lifecycleScope.launch {
            show(withContext(Dispatchers.IO) { host.fileThumb(Uri.parse(key.removePrefix("file:")), mime) })
        }
    }

    /** A graph of values: a new sample goes in when the tree brings one (`seq` tells the samples apart). */
    private fun graph(view: SpeedGraphView, node: JSONObject) {
        if (!node.has("seq")) return
        val seq = node.optLong("seq", 0)
        if (pushed[view] == seq) return
        pushed[view] = seq
        view.push(node.optLong("val", 0))
    }

    /**
     * The rows of a list. A tree that does not carry `rows` leaves the list alone (a tab that is not open
     * keeps what it showed); any other one replaces its rows, which is done without a flicker.
     */
    private fun listRows(view: RecyclerView, node: JSONObject) {
        val rows = node.optJSONArray("rows") ?: return
        val text = rows.toString()
        if (shownRows[view] == text) return
        shownRows[view] = text
        val list = ArrayList<JSONObject>(rows.length())
        for (i in 0 until rows.length()) rows.optJSONObject(i)?.let { list.add(it) }
        (view.adapter as Rows).submitList(list)
    }

    /**
     * The rows of a list, each an element of the tree with its children, drawn like any other element.
     * A row that is shown again for another file or download keeps its views: what they show changes.
     */
    private inner class Rows : ListAdapter<JSONObject, RowHolder>(RowDiff) {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowHolder {
            val box = FrameLayout(host)
            box.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            return RowHolder(box)
        }

        override fun onBindViewHolder(holder: RowHolder, position: Int) {
            val row = getItem(position)
            val key = keyOf(row, position)
            val box = holder.box
            val kind = row.optString("t", "")
            val current = if (box.childCount == 1) box.getChildAt(0) else null
            val view = if (current != null && current.tag is String && (current.tag as String).substringAfter('\u0000') == kind) {
                current.tag = key
                current
            } else {
                box.removeAllViews()
                val made = make(row, key)
                box.addView(made, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                defaults[made] = ViewGroup.LayoutParams(made.layoutParams)
                made
            }
            apply(view, row)
        }
    }

    /** A round swatch of a colour; `grad` makes it two colours side by side, `sel` puts a ring around it. */
    private fun dot(view: View, node: JSONObject) {
        val selected = node.optBoolean("sel", false)
        val onSurface = MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurface, 0)
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color(view, node.get("color")))
            setStroke(host.dp(if (selected) 3 else 1), if (selected) onSurface else 0x66888888)
            val grad = node.optJSONArray("grad")
            if (grad != null) {
                orientation = GradientDrawable.Orientation.LEFT_RIGHT
                setColors(IntArray(grad.length()) { color(view, grad.get(it)) }, floatArrayOf(0f, 0.5f, 0.5f, 1f))
            }
        }
    }

    /** The bar with the tabs: the tabs of the tree, the one that is open, the number on one of them. */
    private fun bar(view: BottomNavigationView, node: JSONObject) {
        // Changing the menu or the selected item is a redraw, not a user tap. Detach the listener
        // while doing it, or the first tap can be answered by an older selection and then lost.
        view.setOnItemSelectedListener(null)
        val items = node.optJSONArray("items") ?: JSONArray()
        var same = view.menu.size() == items.length()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            if (!same || view.menu.getItem(i).itemId != (Res.ids[item.optString("id", "")] ?: 0) ||
                view.menu.getItem(i).title.toString() != item.optString("title", "")
            ) {
                same = false
            }
        }
        if (!same) {
            view.menu.clear()
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val id = Res.ids[item.optString("id", "")] ?: continue
                view.menu.add(Menu.NONE, id, i, item.optString("title", "")).setIcon(Res.drawables[item.optString("icon", "")] ?: 0)
            }
        }
        // The core names tabs `browse`, `downloads`, `settings`; the resource ids have `nav_`.
        // Accept both forms, and never turn an unknown name into item 0 (which clears the selection).
        val onName = node.optString("on", "")
        val on = Res.ids[onName] ?: Res.ids["nav_$onName"]
        if (on != null && view.selectedItemId != on) view.selectedItemId = on
        for (i in 0 until view.menu.size()) view.removeBadge(view.menu.getItem(i).itemId)
        val badge = node.optJSONObject("badge")
        if (badge != null) Res.ids[badge.optString("id", "")]?.let { view.getOrCreateBadge(it).number = badge.optInt("n", 0) }
        view.setOnItemSelectedListener { item -> event("nav", "change", names[item.itemId] ?: ""); true }
        nav = view
    }

    /** A view of [node] and its children that belongs to nothing: what a dialog shows. */
    private fun detached(node: JSONObject): View {
        val made = make(node, keyOf(node, 0))
        val params = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        made.layoutParams = params
        defaults[made] = params
        apply(made, node)
        return made
    }

    private fun cardStyle(style: String): Int = when (style) {
        "filled" -> com.google.android.material.R.attr.materialCardViewFilledStyle
        "outlined" -> com.google.android.material.R.attr.materialCardViewOutlinedStyle
        else -> 0
    }

    // =====================  dialogs  =====================

    /** Shows the dialog [e] describes; every button and every item tells the core. */
    private fun dialog(e: JSONObject) {
        val id = e.optString("id", "")
        val kind = e.optString("kind", "")
        if (kind == "time") {
            val picked = TimePickerDialog.OnTimeSetListener { _, h, m -> answer(id, "ok", JSONObject().put("h", h).put("m", m)) }
            val timeDialog = TimePickerDialog(host, picked, e.optInt("hour", 0), e.optInt("minute", 0), true)
            timeDialog.window?.setWindowAnimations(R.style.DialogAnimation)
            timeDialog.show()
            return
        }
        val builder = MaterialAlertDialogBuilder(host).setTitle(e.optString("title", ""))
        var entry: EditText? = null
        when (kind) {
            "message" -> builder.setMessage(e.optString("message", ""))
            "text" -> {
                if (e.has("message")) builder.setMessage(e.optString("message", ""))
                val node = JSONObject().put("t", "input").put("val", e.optString("text", "")).put("hint", e.optString("hint", ""))
                    .put("multi", e.optBoolean("multi", false)).put("pad", JSONArray("[24,16,24,16]"))
                val made = detached(node) as EditText
                entry = made
                builder.setView(made)
            }
            "single" -> builder.setSingleChoiceItems(texts(e.optJSONArray("items")), e.optInt("sel", -1)) { d, i ->
                d.dismiss()
                answer(id, "item", JSONObject().put("i", i))
            }
            "list" -> builder.setItems(texts(e.optJSONArray("items"))) { _, i -> answer(id, "item", JSONObject().put("i", i)) }
            "multi" -> builder.setMultiChoiceItems(texts(e.optJSONArray("items")), checks(e.optJSONArray("checked"))) { _, i, checked ->
                answer(id, "check", JSONObject().put("i", i).put("v", checked))
            }
            "view" -> builder.setView(detached(e.optJSONObject("view") ?: JSONObject()))
        }
        // A dialog that holds keeps its buttons until the core closes it (it may refuse what was typed).
        val hold = e.optBoolean("hold", false)
        val buttons = e.optJSONArray("buttons") ?: JSONArray()
        val press = { b: JSONObject ->
            answer(id, b.optString("id", ""), if (entry != null) JSONObject().put("text", entry?.text?.toString().orEmpty()) else JSONObject())
        }
        for (i in 0 until buttons.length()) {
            val b = buttons.optJSONObject(i) ?: continue
            val label = b.optString("text", "")
            val click = DialogInterface.OnClickListener { _, _ -> press(b) }
            when (b.optString("role", "")) {
                "pos" -> builder.setPositiveButton(label, if (hold) null else click)
                "neg" -> builder.setNegativeButton(label, if (hold) null else click)
                "neu" -> builder.setNeutralButton(label, if (hold) null else click)
            }
        }
        val dialog = builder.create()
        dialog.window?.setWindowAnimations(R.style.DialogAnimation)
        dialog.show()
        if (hold) {
            for (i in 0 until buttons.length()) {
                val b = buttons.optJSONObject(i) ?: continue
                val which = when (b.optString("role", "")) {
                    "pos" -> DialogInterface.BUTTON_POSITIVE
                    "neg" -> DialogInterface.BUTTON_NEGATIVE
                    else -> DialogInterface.BUTTON_NEUTRAL
                }
                dialog.getButton(which)?.setOnClickListener { press(b) }
            }
        }
        dialogs[id] = dialog
        dialog.setOnDismissListener { if (dialogs[id] === dialog) dialogs.remove(id) }
    }

    private fun texts(array: JSONArray?): Array<CharSequence> {
        if (array == null) return emptyArray()
        return Array(array.length()) { array.optString(it) }
    }

    private fun checks(array: JSONArray?): BooleanArray {
        if (array == null) return BooleanArray(0)
        return BooleanArray(array.length()) { array.optBoolean(it, false) }
    }

    // =====================  effects  =====================

    /** Carries out one effect of the core. */
    private fun perform(e: JSONObject) {
        when (e.optString("do", "")) {
            "hint" -> host.ui.hintView.text = e.optString("text", "")
            "toast" -> Toast.makeText(host, e.optString("text", ""), Toast.LENGTH_LONG).show()
            "dialog" -> {
                quiet++ // what a dialog shows must not look like what the user did
                try {
                    dialog(e)
                } finally {
                    quiet--
                }
            }
            "dismiss" -> dialogs.remove(e.optString("id", ""))?.dismiss()
            "recreate" -> host.recreate()
            "locale" -> AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(e.optString("tag", "")))
            "incognito" -> host.setIncognito(e.optBoolean("on", false))
            "background" -> if (e.optBoolean("ask", false)) Background.ask(host) else Background.openSettings(host)
            "engineUpdate" -> engineUpdate()
            "selfTest" -> selfTest()
            "pick" -> openers[e.optString("id", "")]?.launch(texts(e.optJSONArray("mimes")).map { it.toString() }.toTypedArray())
            "save" -> save(e)
            "write" -> write(e)
            "files" -> files(e)
            "batch" -> host.batchDialog(texts(e.optJSONArray("links")).map { it.toString() })
            "open" -> runCatching { host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(e.optString("link", "")))) }
            "share" -> share(e)
            "shareMany" -> shareMany(e)
            "shareText" -> host.shareText(e.optString("text", ""))
            "openUri" -> runCatching { host.openUri(Uri.parse(e.optString("uri", "")), e.optString("mime", "*/*")) }
            "copy" -> (host.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText(e.optString("label", ""), e.optString("text", "")))
            "queue" -> queue(e)
            "delete" -> delete(e)
            "rename" -> rename(e)
            "meta" -> meta(e)
            "fullscreen" -> fullscreen(e.optBoolean("on", false))
        }
    }

    /** Hands a file to another app, which may share it or open it. */
    private fun share(e: JSONObject) {
        val uri = e.optString("uri", "")
        if (uri.isEmpty()) return
        val mime = e.optString("mime", "").ifEmpty { "video/*" }
        val send = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, Uri.parse(uri))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { host.startActivity(Intent.createChooser(send, null)) }
    }

    /** Hands several files to another app. */
    private fun shareMany(e: JSONObject) {
        val uris = ArrayList(texts(e.optJSONArray("uris")).map { Uri.parse(it.toString()) })
        if (uris.isEmpty()) return
        val send = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType(e.optString("mime", "").ifEmpty { "video/*" })
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { host.startActivity(Intent.createChooser(send, null)) }
    }

    /** What the user asked for with a download: [DL] keeps the queue and starts and stops what runs. */
    private fun queue(e: JSONObject) {
        val id = e.optInt("id", -1)
        val task = if (id >= 0) DL.snapshot().firstOrNull { it.id == id } else null
        when (e.optString("act", "")) {
            "pause" -> task?.let { DL.pause(it) }
            "resume" -> task?.let { DL.resume(it) }
            "cancel" -> task?.let { DL.cancel(it) }
            "runNext" -> task?.let { DL.runNext(it) }
            "startNow" -> task?.let { DL.startNow(it) }
            "pauseAll" -> DL.pauseAll()
            "resumeAll" -> DL.resumeAll()
            "cancelAll" -> DL.cancelAll()
            "retryFailed" -> DL.retryFailed()
            "clearFailed" -> DL.clearFailed()
        }
    }

    /** Deletes files of the library; the core is told how many went. */
    private fun delete(e: JSONObject) {
        host.lifecycleScope.launch {
            val uris = texts(e.optJSONArray("uris")).map { Uri.parse(it.toString()) }
            val n = withContext(Dispatchers.IO) {
                uris.count { runCatching { host.contentResolver.delete(it, null, null) }.getOrDefault(0) > 0 }
            }
            result(JSONObject().put("id", e.optString("id", "")).put("ok", n > 0).put("n", n))
        }
    }

    /** Gives a file of the library another name; the core is told whether it worked. */
    private fun rename(e: JSONObject) {
        host.lifecycleScope.launch {
            val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, e.optString("name", "")) }
            val ok = withContext(Dispatchers.IO) {
                runCatching { host.contentResolver.update(Uri.parse(e.optString("uri", "")), values, null, null) }.getOrDefault(0) > 0
            }
            result(JSONObject().put("id", e.optString("id", "rename")).put("ok", ok))
        }
    }

    /** What a file itself says about it (picture size, bitrate, tags); the core writes the details. */
    private fun meta(e: JSONObject) {
        host.lifecycleScope.launch {
            val uri = Uri.parse(e.optString("uri", ""))
            val added = e.optLong("added", 0)
            val answer = withContext(Dispatchers.IO) {
                val m = host.fileMeta(uri)
                val whenAdded = if (added > 0) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(added * 1000)) else "—"
                JSONObject().put("id", e.optString("id", "details")).put("ok", true)
                    .put("w", m.w).put("h", m.h).put("bitrate", m.bitrate).put("tag", m.tag).put("added", whenAdded)
            }
            result(answer)
        }
    }

    /**
     * Hides the bars of the window (a picture that fills the screen) or shows them again. The player
     * goes to landscape for it, as it did when it was a screen of its own.
     */
    private fun fullscreen(on: Boolean) {
        val controller = WindowCompat.getInsetsController(host.window, host.window.decorView)
        WindowCompat.setDecorFitsSystemWindows(host.window, !on)
        if (on) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            host.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            host.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    /** The engine is updated off the main thread; the core is told what it found. */
    private fun engineUpdate() {
        host.lifecycleScope.launch {
            val v = withContext(Dispatchers.IO) { runCatching { DL.updateEngine() }.getOrDefault("") }
            result(JSONObject().put("id", "engineUpdate").put("ok", true).put("v", v))
        }
    }

    /** The self-test of the engine runs again off the main thread; the core shows what it found. */
    private fun selfTest() {
        host.lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { EngineSelfTest.run() } }
            result(JSONObject().put("id", "selfTest").put("ok", true))
        }
    }

    /** Asks for a file to read: links to import or a backup of the settings. */
    private fun picked(id: String, uri: Uri?) {
        if (uri == null) return
        host.lifecycleScope.launch {
            val answer = withContext(Dispatchers.IO) {
                if (id == "links") {
                    val size = runCatching { host.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: -1L
                    // a huge file is certainly not a list of links
                    val text = if (size > 5L * 1024 * 1024) "" else
                        runCatching { host.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull().orEmpty()
                    JSONObject().put("id", id).put("ok", true).put("size", size).put("text", text)
                } else {
                    runCatching {
                        val text = host.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                            ?: error(host.getString(R.string.err_open_file_read))
                        JSONObject().put("id", id).put("ok", true).put("text", text)
                    }.getOrElse { JSONObject().put("id", id).put("ok", false).put("error", it.message.orEmpty()) }
                }
            }
            result(answer, commit = id == "restore") // written at once, so the screen is built again with the values
        }
    }

    /** Asks for a place to save to; what to write is decided when the place is known. */
    private fun save(e: JSONObject) {
        val id = e.optString("id", "")
        val launcher = creators[id] ?: return
        requests[id] = e
        launcher.launch(e.optString("name", ""))
    }

    private fun chosen(id: String, uri: Uri?) {
        val request = requests.remove(id) ?: return
        if (uri == null) return
        val args = JSONObject().put("id", id).put("ok", true).put("uri", uri.toString())
        val times = request.optJSONArray("times")
        if (times != null) { // the time zone of the device when each download finished
            val zone = TimeZone.getDefault()
            args.put("offs", JSONArray((0 until times.length()).map { zone.getOffset(times.getLong(it)) / 60_000 }))
        }
        result(args)
    }

    /** Writes the text of the core to the place that was chosen. */
    private fun write(e: JSONObject) {
        host.lifecycleScope.launch {
            val id = e.optString("id", "")
            val answer = withContext(Dispatchers.IO) {
                runCatching {
                    val out = host.contentResolver.openOutputStream(Uri.parse(e.optString("uri", "")), "wt")
                        ?: error(host.getString(R.string.err_open_file))
                    out.use { it.write(e.optString("text", "").toByteArray(Charsets.UTF_8)) }
                    JSONObject().put("id", id).put("ok", true).put("n", e.optInt("n", 0))
                }.getOrElse { JSONObject().put("id", id).put("ok", false).put("error", it.message.orEmpty()) }
            }
            result(answer)
        }
    }

    /**
     * Reads the files of the library off the main thread. What the core needs is their number and their
     * size, or, when it asks for the whole list (`full`), everything the Downloads tab shows of a file.
     */
    private fun files(e: JSONObject) {
        host.lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) { host.queryFiles() }
            val rows = if (e.optBoolean("full", false)) {
                items.map {
                    JSONObject().put("uri", it.uri.toString()).put("name", it.name).put("size", it.size).put("mime", it.mime)
                        .put("added", it.added).put("ms", it.ms).put("path", it.path)
                }
            } else {
                items.map { JSONObject().put("size", it.size) }
            }
            result(JSONObject().put("id", e.optString("id", "")).put("ok", true).put("items", JSONArray(rows)))
        }
    }
}

/** Tells two rows of a list apart (what they are about) and says whether they show the same. */
private object RowDiff : DiffUtil.ItemCallback<JSONObject>() {
    override fun areItemsTheSame(oldItem: JSONObject, newItem: JSONObject) = key(oldItem) == key(newItem)
    override fun areContentsTheSame(oldItem: JSONObject, newItem: JSONObject) = oldItem.toString() == newItem.toString()

    private fun key(node: JSONObject): String = node.optString("key", "").ifEmpty { node.optString("id", "") }
}

/** The box a row of a list is drawn in. */
private class RowHolder(val box: FrameLayout) : RecyclerView.ViewHolder(box)

/** Sets up the screens the core describes: the bar and the Settings tab take the place of the ones of the layout. */
internal fun MainActivity.setupTree() {
    tree = Renderer(this)
    tree.registerFiles()
    tree.refresh()
    tree.filesNow()
    tree.startMeter()
}

@Suppress("DEPRECATION")
private fun appVersion(host: MainActivity): String =
    runCatching { host.packageManager.getPackageInfo(host.packageName, 0).versionName }.getOrNull().orEmpty()
