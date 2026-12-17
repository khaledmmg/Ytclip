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
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.InputType
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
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
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.khaledmmg.ytclip.engine.EngineSelfTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone
import java.util.WeakHashMap

/**
 * Draws the screens the Rust core describes, and carries out what the core answers.
 *
 * The core sends a screen as a tree of elements (see `rust/ytclip-engine/src/core/screen/mod.rs`):
 * a kind (`col`, `row`, `text`, `switch`, `nav` …), its properties and its children. Every tap, every
 * change and every button of a dialog goes back to the core with the `ui` command; the answer is the
 * tree as it is now and the effects to carry out (a dialog, a file to pick, a text to show).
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

    /** The bars that are being slid by the user: the tree must not put their value back meanwhile. */
    private val sliding = WeakHashMap<SeekBar, Boolean>()

    /** The picture each button shows, to change it only when the tree asks for another one. */
    private val icons = WeakHashMap<View, Int>()

    /** The tab the old layout shows, to do what that tab needs when it opens. */
    private var legacyTab = ""

    /** The number on the Downloads tab, as the bar shows it. */
    private var badgeShown = -1

    /** While a tree is applied, a view that changes does not send an event. */
    private var quiet = 0

    /** How often the player told the core where it is; every fourth time is written to the log. */
    private var told = 0

    /** What changed, newest first, as the changelog shows it. */
    private val changelog: JSONArray by lazy {
        JSONArray(
            listOf(R.array.changelog_12_1, R.array.changelog_12_0, R.array.changelog_11_1, R.array.changelog_11_0)
                .flatMap { host.resources.getStringArray(it).toList() }
        )
    }

    // =====================  what the host asks  =====================

    /** Asks the core for the screens as they are now and draws them. */
    fun refresh() {
        show(ask(JSONObject().put("op", "render")))
    }

    /** The back button: true when the core handled it. */
    fun back(): Boolean = ask(JSONObject().put("op", "back")).optJSONObject("v")?.optBoolean("handled", false) == true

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

    /** Puts the number of what is left to download on the Downloads tab. */
    fun badge(n: Int) {
        if (n == badgeShown) return
        badgeShown = n
        show(ask(JSONObject().put("op", "event").put("id", "nav").put("ev", "badge").put("v", n)))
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
     * with the same id (the bar and the Settings tab). What the core puts over everything (the
     * player) is drawn above the layout.
     */
    private fun legacy(root: JSONObject) {
        val panes = root.optJSONObject("panes") ?: JSONObject()
        val replace = root.optJSONObject("replace") ?: JSONObject()
        for (name in replace.keys()) {
            val node = replace.optJSONObject(name)
            if (node != null) swap(name, node)
        }
        pane(host.ui.browsePane, panes.optBoolean("browsePane", false))
        pane(host.ui.downloadsPane, panes.optBoolean("downloadsPane", false))
        val tab = replace.optJSONObject("nav")?.optString("on", "") ?: ""
        val opened = tab != legacyTab
        legacyTab = tab
        if (opened && tab == "downloads") { // what the old Downloads tab did when it opened
            host.refreshTasks()
            host.loadFiles()
        }
        over(root.optJSONObject("overlay"))
    }

    /** Draws what lies over the screens in a box above the layout, or takes the box away. */
    private fun over(node: JSONObject?) {
        val box = overlay
        if (node == null) {
            if (box != null) {
                (box.parent as? ViewGroup)?.removeView(box)
                overlay = null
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

    /** What tells the view of a child from the view of another: its id, or its kind and its place. */
    private fun keyOf(node: JSONObject, index: Int): String {
        val id = node.optString("id", "")
        val kind = node.optString("t", "")
        return if (id.isEmpty()) "$kind\u0000$index" else "$id\u0000$kind"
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
        // The text button of the theme (no background) or the filled button of the theme.
        val style = if (node.optString("bg", "") == "borderless") androidx.appcompat.R.attr.borderlessButtonStyle else 0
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
            if (node.has("fg")) view.imageTintList = ColorStateList.valueOf(color(node.get("fg")))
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
        if (kind != "switch" && kind != "input" && kind != "nav" && kind != "seek" && kind != "player" && seen[view] == signature) return
        seen[view] = signature
        val shown = node.optBoolean("show", true)
        val wasShown = view.visibility == View.VISIBLE
        view.alpha = node.optDouble("alpha", 1.0).toFloat()
        view.visibility = if (shown) View.VISIBLE else View.GONE
        if (shown && !wasShown && node.optString("fx", "") == "fade") host.fadeIn(view)
        if (node.has("pad")) {
            val p = node.getJSONArray("pad")
            view.setPaddingRelative(host.dp(p.getInt(0)), host.dp(p.getInt(1)), host.dp(p.getInt(2)), host.dp(p.getInt(3)))
        }
        layout(view, node)
        if (node.has("bg")) background(view, node.get("bg"))
        if (node.has("fg")) (view as? TextView)?.setTextColor(color(node.get("fg")))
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
            "dot" -> dot(view, node)
            "nav" -> bar(view as BottomNavigationView, node)
            "seek" -> seek(view as SeekBar, node)
            "player" -> (view as PlayerView).apply(node)
        }
        if (view is ViewGroup && kind != "nav" && kind != "player") draw(view, node)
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

    /** A colour of the tree (0xAARRGGBB) as Android wants it. */
    private fun color(value: Any): Int = (value as Number).toLong().toInt()

    /** The background of [view]: a colour, `selectable` for the ripple of a row, `borderless` for an icon button without one. */
    private fun background(view: View, value: Any) {
        when (value) {
            is Number -> view.setBackgroundColor(color(value))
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

    /** A round swatch of a colour; `grad` makes it two colours side by side, `sel` puts a ring around it. */
    private fun dot(view: View, node: JSONObject) {
        val selected = node.optBoolean("sel", false)
        val onSurface = MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurface, 0)
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color(node.get("color")))
            setStroke(host.dp(if (selected) 3 else 1), if (selected) onSurface else 0x66888888)
            val grad = node.optJSONArray("grad")
            if (grad != null) {
                orientation = GradientDrawable.Orientation.LEFT_RIGHT
                setColors(IntArray(grad.length()) { color(grad.get(it)) }, floatArrayOf(0f, 0.5f, 0.5f, 1f))
            }
        }
    }

    /** The bar with the tabs: the tabs of the tree, the one that is open, the number on one of them. */
    private fun bar(view: BottomNavigationView, node: JSONObject) {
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
        val on = Res.ids[node.optString("on", "")] ?: 0
        if (view.selectedItemId != on) view.selectedItemId = on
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
            TimePickerDialog(host, picked, e.optInt("hour", 0), e.optInt("minute", 0), true).show()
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
        val dialog = builder.show()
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

    /** Reads the files of the library off the main thread (their number and their size are all the core needs). */
    private fun files(e: JSONObject) {
        host.lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) { host.queryFiles() }
            result(JSONObject().put("id", e.optString("id", "")).put("ok", true).put("items", JSONArray(items.map { JSONObject().put("size", it.size) })))
        }
    }
}

/** Sets up the screens the core describes: the bar and the Settings tab take the place of the ones of the layout. */
internal fun MainActivity.setupTree() {
    tree = Renderer(this)
    tree.registerFiles()
    tree.refresh()
}

@Suppress("DEPRECATION")
private fun appVersion(host: MainActivity): String =
    runCatching { host.packageManager.getPackageInfo(host.packageName, 0).versionName }.getOrNull().orEmpty()
