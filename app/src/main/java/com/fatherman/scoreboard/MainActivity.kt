package com.fatherman.scoreboard

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CARD = Color.parseColor("#101318")
private val RAISED = Color.parseColor("#1C222A")
private val FIELD = Color.parseColor("#000000")
private val EDGE = Color.parseColor("#2E3742")
private val TEXT = Color.parseColor("#E6EAEE")
private val DIM = Color.parseColor("#8C96A1")
private val YES = Color.parseColor("#2F5B43")

/** The colors a player can pick. */
private val COLORS = listOf("#8FA9C4", "#8DBB9A", "#D4A373", "#C98B8B", "#B19CC9", "#7FBDB8", "#CDBE78", "#A8B0BA")
    .map { Color.parseColor(it) }

private fun faint(color: Int) = (color and 0x00FFFFFF) or 0x40000000

class Player(
    var name: String, var total: Long = 0, var pending: Long = 0, var last: Long = 0,
    var color: Int = 0, var id: Long = 0
)

/** A kind of game, with its own log and target. A target of 0 means none. */
class GameType(var id: Long, var name: String, var target: Long = 0)

/** A player kept for later games. */
class Saved(var id: Long, var name: String, var color: Int)

class MainActivity : Activity() {
    private val players = mutableListOf<Player>()
    private lateinit var head: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var end: TextView
    private var endArmed = false
    private lateinit var clear: TextView
    private var clearArmed = false
    private val saved = mutableListOf<Saved>()
    private var history = JSONArray()
    /** Players taken out of this game, oldest first, with what they left with. */
    private var outs = mutableListOf<JSONObject>()
    private lateinit var back: TextView
    private val types = mutableListOf<GameType>()
    private var typeId = 1L
    private fun type() = types.firstOrNull { it.id == typeId } ?: types[0]
    private var target: Long
        get() = type().target
        set(value) { type().target = value }
    private var screenOn = false
    private val marks = mutableListOf<Pair<Player, TextView>>()
    private lateinit var targetField: EditText
    private lateinit var screenButton: TextView
    private lateinit var banner: TextView
    private lateinit var recent: LinearLayout

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        load()

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(10), dp(6), dp(10), dp(6))
        // Lets the screen take focus, so the keyboard does not open on its own.
        root.isFocusableInTouchMode = true

        head = LinearLayout(this)
        head.orientation = LinearLayout.VERTICAL
        root.addView(head)

        val options = LinearLayout(this)
        options.gravity = Gravity.CENTER_VERTICAL
        options.addView(words("Target", 15f, DIM))
        targetField = EditText(this)
        targetField.inputType = InputType.TYPE_CLASS_NUMBER
        targetField.filters = arrayOf(InputFilter.LengthFilter(6))
        targetField.imeOptions = EditorInfo.IME_ACTION_DONE
        targetField.setSelectAllOnFocus(true)
        targetField.gravity = Gravity.CENTER
        targetField.textSize = 16f
        targetField.setOnEditorActionListener { v, _, _ ->
            v.clearFocus()
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
            true
        }
        targetField.setTextColor(TEXT)
        targetField.background = box(FIELD)
        targetField.setPadding(0, 0, 0, 0)
        targetField.setText(target.toString())
        targetField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                target = s?.toString()?.toLongOrNull() ?: 0
                save()
                showWinner()
            }
        })
        options.addView(targetField, LinearLayout.LayoutParams(dp(64), dp(34)).also { it.marginStart = dp(8) })
        options.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        screenButton = button("")
        screenButton.setOnClickListener {
            screenOn = !screenOn
            save()
            applyScreen()
        }
        options.addView(screenButton, LinearLayout.LayoutParams(WRAP_CONTENT, dp(34)))
        root.addView(options, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { it.topMargin = dp(6) })

        recent = LinearLayout(this)
        recent.gravity = Gravity.CENTER
        recent.isBaselineAligned = false
        recent.background = box(CARD)
        recent.setPadding(dp(8), dp(5), dp(8), dp(5))
        root.addView(recent, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { it.topMargin = dp(6) })

        banner = words("", 16f, TEXT, true)
        banner.gravity = Gravity.CENTER
        banner.setPadding(dp(8), dp(5), dp(8), dp(5))
        root.addView(banner, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { it.topMargin = dp(6) })

        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(this)
        scroll.isVerticalFadingEdgeEnabled = true
        scroll.setFadingEdgeLength(dp(28))
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).also { it.topMargin = dp(6) })

        val add = button("+ Player")
        add.setOnClickListener { pickPlayer() }

        end = button("End game", 19f)
        end.setOnClickListener {
            if (!canEnd()) return@setOnClickListener
            if (!endArmed) {
                endArmed = true
                showEnd()
            } else {
                endGame()
            }
        }
        back = button("", 13f)
        root.addView(back, LinearLayout.LayoutParams(MATCH_PARENT, dp(30)).also { it.topMargin = dp(6) })

        val bottom = LinearLayout(this)
        bottom.isBaselineAligned = false
        bottom.addView(add, LinearLayout.LayoutParams(0, dp(54), 1f))
        clear = button("Clear all", 14f)
        clear.setOnClickListener {
            if (!canClear()) return@setOnClickListener
            if (!clearArmed) {
                clearArmed = true
                showClear()
            } else clearAll()
        }
        bottom.addView(clear, LinearLayout.LayoutParams(0, dp(54), 1f).also { it.marginStart = dp(8) })
        bottom.addView(end, LinearLayout.LayoutParams(0, dp(54), 1.6f).also { it.marginStart = dp(8) })
        root.addView(bottom, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { it.topMargin = dp(6) })

        setContentView(root)
        applyScreen()
        drawList()
    }

    override fun onResume() {
        super.onResume()
        drawHead()
        Version.check(this) { runOnUiThread { drawHead() } }
    }

    private fun canEnd() = players.any { it.total != 0L }

    /** Marks whoever has the most points right now. Nobody while everyone is level. */
    private fun showLeader() {
        val best = players.maxOfOrNull { it.total }
        val ahead = players.any { it.total != best }
        marks.forEach { (player, mark) ->
            mark.visibility = if (ahead && player.total == best) View.VISIBLE else View.GONE
        }
    }

    private fun showWinner() {
        showLeader()
        val reached = players.filter { target > 0 && it.total >= target }
        banner.visibility = if (reached.isEmpty()) View.GONE else View.VISIBLE
        val best = reached.maxOfOrNull { it.total } ?: return
        val first = reached.filter { it.total == best }
        banner.text = if (first.size == 1) "\u2605 ${first[0].name} wins with $best"
            else "\u2605 Tie at $best: ${first.joinToString { it.name }}"
        banner.background = box(faint(first[0].color))
    }

    private fun applyScreen() {
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (screenOn) window.addFlags(flag) else window.clearFlags(flag)
        // A calmer refresh rate while it stays on saves battery. Brightness is left alone.
        window.attributes = window.attributes.also { it.preferredRefreshRate = if (screenOn) 60f else 0f }
        screenButton.text = if (screenOn) "Screen stays on: On" else "Screen stays on: Off"
        screenButton.setTextColor(Color.parseColor(if (screenOn) "#8DBB9A" else "#C98B8B"))
    }

    private fun scoreChanges() = (0 until history.length()).map { history.getJSONObject(it) }.filter { !it.has("event") }

    /** "out", "in" (brought in) or "back". */
    private fun event(player: Player, what: String) {
        history.put(JSONObject().put("event", what).put("id", player.id).put("name", player.name)
            .put("total", player.total).put("color", player.color).put("time", System.currentTimeMillis()))
    }

    private fun takeOut(player: Player) {
        val at = players.indexOf(player)
        if (at < 0) return
        // Kept in the saved players, so they can be added back.
        if (saved.none { it.id == player.id }) saved.add(Saved(player.id, player.name, player.color))
        // Before anyone has scored, this is only setting up.
        if (history.length() > 0 || player.total != 0L) event(player, "out")
        outs.add(JSONObject().put("id", player.id).put("name", player.name).put("color", player.color)
            .put("total", player.total).put("last", player.last).put("at", at))
        players.removeAt(at)
        save()
        drawList()
    }

    /** Puts a player on the board. One taken out this game comes back with their score. */
    private fun join(player: Player, at: Int = players.size) {
        val left = outs.lastOrNull { it.getLong("id") == player.id }
        if (left != null) {
            player.total = left.getLong("total")
            player.last = left.getLong("last")
            outs.removeAll { it.getLong("id") == player.id }
        }
        players.add(at.coerceIn(0, players.size), player)
        if (history.length() > 0) event(player, if (left != null) "back" else "in")
        showRecent()
    }

    /** Offers to reverse the latest removal of someone who had a score. Two taps. */
    private fun showBack() {
        val left = outs.lastOrNull { it.getLong("total") != 0L }
        back.visibility = if (left == null) View.GONE else View.VISIBLE
        if (left == null) return
        val name = left.getString("name")
        var armed = false
        back.text = "Undo removal: $name (${left.getLong("total")})"
        back.background = press(RAISED)
        back.setOnClickListener {
            if (!armed) {
                armed = true
                back.text = "Confirm: bring back $name"
                back.background = press(YES)
            } else if (players.any { it.name.equals(name, true) }) {
                Toast.makeText(this, "$name is already in this game", Toast.LENGTH_SHORT).show()
            } else {
                join(Player(name, color = left.getInt("color"), id = left.getLong("id")), left.getInt("at"))
                save()
                drawList()
            }
        }
    }

    /** The last change. After a subtraction, the one before it too. Never more than two. */
    private fun showRecent() {
        recent.removeAllViews()
        val changes = scoreChanges()
        val count = changes.size
        recent.visibility = if (count == 0) View.GONE else View.VISIBLE
        if (count == 0) return
        val both = count > 1 && changes[count - 1].getLong("by") < 0
        for (n in 0 until if (both) 2 else 1) {
            val change = changes[count - 1 - n]
            val by = change.getLong("by")
            val amount = if (by > 0) "+$by" else "\u2212${-by}"
            val cell = LinearLayout(this)
            cell.gravity = Gravity.CENTER
            cell.addView(words(if (n == 0) "Last " else "Before ", 12f, DIM))
            cell.addView(dot(change.optInt("color", DIM)), LinearLayout.LayoutParams(dp(8), dp(8)).also { it.marginEnd = dp(5) })
            val name = words(change.getString("name"), 14f, TEXT)
            name.maxLines = 1
            name.ellipsize = TextUtils.TruncateAt.END
            name.maxWidth = dp(if (both) 72 else 200)
            cell.addView(name)
            cell.addView(words(" $amount", 17f, Color.parseColor(if (by > 0) "#8DBB9A" else "#C98B8B"), true))
            recent.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
    }

    private fun record(player: Player, by: Long, undo: Boolean) {
        history.put(JSONObject().put("id", player.id).put("name", player.name).put("by", by)
            .put("total", player.total).put("color", player.color).put("undo", undo)
            .put("time", System.currentTimeMillis()))
        save()
        showRecent()
    }

    /** Any change to the board takes the button back to its first tap. */
    private fun resetEnd() {
        endArmed = false
        showEnd()
        clearArmed = false
        showClear()
    }

    private fun canClear() = history.length() > 0 || outs.isNotEmpty() ||
        players.any { it.total != 0L || it.pending != 0L }

    private fun showClear() {
        clear.text = if (clearArmed) "Confirm clear" else "Clear all"
        clear.background = press(if (clearArmed) Color.parseColor("#6E2F2F") else RAISED)
        clear.alpha = if (canClear()) 1f else 0.45f
    }

    /** A new game without saving this one. The players stay. */
    private fun clearAll() {
        history = JSONArray()
        outs.clear()
        players.forEach {
            it.total = 0
            it.pending = 0
            it.last = 0
        }
        save()
        drawList()
    }

    private fun showEnd() {
        end.text = when {
            !endArmed -> "End game"
            players.any { it.pending != 0L } -> "Confirm (amounts not added are dropped)"
            else -> "Confirm end game"
        }
        end.textSize = if (endArmed) 14f else 19f
        end.background = press(if (endArmed) YES else RAISED)
        end.alpha = if (canEnd()) 1f else 0.45f
    }

    /** Every saved game of every type. */
    private fun everyGame(): List<JSONObject> {
        val all = JSONArray(prefs().getString("log", null) ?: "[]")
        return List(all.length()) { all.getJSONObject(it) }
    }

    // Games saved before there were types belong to the first one.
    private fun typeOf(game: JSONObject) = game.optLong("type", 1L)

    /** The games of the type now picked. */
    private fun savedLog() = JSONArray(everyGame().filter { typeOf(it) == type().id })

    /** Replaces the picked type's games and leaves the others alone. */
    private fun saveLog(log: JSONArray) {
        val all = JSONArray(everyGame().filter { typeOf(it) != type().id })
        for (i in 0 until log.length()) all.put(log.getJSONObject(i).put("type", type().id))
        prefs().edit().putString("log", all.toString()).apply()
    }

    private fun endGame() {
        val scores = JSONArray()
        players.forEach { scores.put(JSONObject().put("name", it.name).put("total", it.total).put("color", it.color)) }
        saveLog(savedLog().put(JSONObject().put("time", System.currentTimeMillis()).put("players", scores)
            .put("target", target).put("history", history)))
        history = JSONArray()
        outs.clear()
        players.forEach {
            it.total = 0
            it.pending = 0
            it.last = 0
        }
        targetField.clearFocus()
        save()
        drawList()
        Toast.makeText(this, "Game saved to log", Toast.LENGTH_SHORT).show()
    }

    private class Tally(
        var color: Int, var games: Int = 0, var wins: Int = 0, var points: Long = 0,
        var addPoints: Long = 0, var adds: Int = 0
    )

    /** The points added in a game, by name. Subtractions never count, and an undone addition is taken out. */
    private fun additions(history: JSONArray): Map<String, List<Long>> {
        val added = mutableMapOf<String, MutableList<Long>>()
        for (i in 0 until history.length()) {
            val change = history.getJSONObject(i)
            if (change.has("event")) continue
            val by = change.getLong("by")
            val mine = added.getOrPut(change.getString("name")) { mutableListOf() }
            if (change.optBoolean("undo")) {
                if (by < 0) mine.lastIndexOf(-by).takeIf { it >= 0 }?.let { mine.removeAt(it) }
            } else if (by > 0) mine.add(by)
        }
        return added
    }

    /** Everyone's record over the game log. A tie for first is a win for each. */
    private fun showStats() {
        val tallies = linkedMapOf<String, Tally>()
        val log = savedLog()
        for (i in 0 until log.length()) {
            val game = log.getJSONObject(i)
            val rows = rows(game)
            val history = game.optJSONArray("history") ?: JSONArray()
            val added = additions(history)
            val best = rows.maxOfOrNull { it.getLong("total") }
            rows.forEach {
                val tally = tallies.getOrPut(it.getString("name")) { Tally(DIM) }
                tally.color = it.optInt("color", DIM)
                tally.games++
                // A game saved without a history only has its final score to go on.
                val mine = added[it.getString("name")].orEmpty()
                tally.points += if (added.isEmpty()) it.getLong("total") else mine.sum()
                tally.addPoints += mine.sum()
                tally.adds += mine.size
                if (it.getLong("total") == best) tally.wins++
            }
        }

        val dialog = Dialog(this, R.style.App)
        val root = column()
        root.setPadding(dp(14), dp(12), dp(14), dp(12))
        root.addView(words("${type().name} stats", 24f, TEXT, true))
        val all = LinearLayout(this)
        all.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(this)
        scroll.isVerticalFadingEdgeEnabled = true
        scroll.setFadingEdgeLength(dp(28))
        scroll.addView(all)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).also { it.topMargin = dp(10) })
        if (tallies.isEmpty()) {
            val none = words("No finished games yet", 16f, DIM)
            none.gravity = Gravity.CENTER
            all.addView(none, spaced(dp(80)))
        }
        tallies.entries.sortedByDescending { it.value.wins }.forEach { (name, tally) ->
            val card = column()
            card.background = box(CARD).also { it.setStroke(dp(2), tally.color) }
            card.setPadding(dp(12), dp(8), dp(12), dp(10))
            card.addView(words(name, 19f, TEXT, true))
            fun decimal(n: Double) = String.format(Locale.US, "%.1f", n)
            fun line(vararg cells: Pair<String, String>) {
                val line = LinearLayout(this)
                line.isBaselineAligned = false
                cells.forEach { (label, value) ->
                    val cell = LinearLayout(this)
                    cell.orientation = LinearLayout.VERTICAL
                    cell.addView(words(value, 22f, tally.color, true).also { it.gravity = Gravity.CENTER },
                        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                    cell.addView(words(label, 12f, DIM).also { it.gravity = Gravity.CENTER },
                        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                    line.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                }
                card.addView(line, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { it.topMargin = dp(6) })
            }
            line(
                "Games" to "${tally.games}", "Wins" to "${tally.wins}", "Losses" to "${tally.games - tally.wins}",
                "Win rate" to "${Math.round(tally.wins * 100.0 / tally.games)}%"
            )
            line(
                "Average score" to decimal(tally.points.toDouble() / tally.games),
                "Average per add" to if (tally.adds == 0) "\u2013" else decimal(tally.addPoints.toDouble() / tally.adds)
            )
            all.addView(card, spaced(WRAP_CONTENT))
        }
        val close = button("Close")
        close.setOnClickListener { dialog.dismiss() }
        root.addView(close, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)).also { it.topMargin = dp(10) })
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.setLayout(MATCH_PARENT, MATCH_PARENT)
    }

    /** Every finished game, newest first. Picked names show only games all of them played. */
    private fun showLog() {
        val dialog = Dialog(this, R.style.App)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(14), dp(12), dp(14), dp(12))
        root.addView(words("${type().name} log", 24f, TEXT, true))
        val picked = mutableSetOf<String>()
        val open = mutableSetOf<Long>()
        var filterOpen = false
        val games = LinearLayout(this)
        games.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(this)
        scroll.isVerticalFadingEdgeEnabled = true
        scroll.setFadingEdgeLength(dp(28))
        scroll.addView(games)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).also { it.topMargin = dp(10) })
        val close = button("Close")
        close.setOnClickListener { dialog.dismiss() }
        root.addView(close, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)).also { it.topMargin = dp(10) })

        var gone: Pair<Int, JSONObject>? = null
        fun draw() {
            games.removeAllViews()
            val log = savedLog()
            val all = MutableList(log.length()) { log.getJSONObject(it) }

            val colors = linkedMapOf<String, Int>()
            all.forEach { game -> rows(game).forEach { colors[it.getString("name")] = it.optInt("color", DIM) } }
            picked.retainAll(colors.keys)
            if (colors.isNotEmpty()) {
                val arrow = if (filterOpen) "\u25BE" else "\u25B8"
                val title = button(if (picked.isEmpty()) "$arrow Filter by player" else "$arrow Filter: ${picked.joinToString()}")
                title.setPadding(dp(12), dp(10), dp(12), dp(10))
                title.setOnClickListener { filterOpen = !filterOpen; draw() }
                games.addView(title, spaced(WRAP_CONTENT))
            }
            if (filterOpen) {
                colors.keys.toList().chunked(3).forEach { three ->
                    val line = LinearLayout(this)
                    three.forEach { name ->
                        val on = name in picked
                        val chip = button(if (on) "\u2713 $name" else name)
                        chip.maxLines = 2
                        chip.background = press(if (on) faint(colors.getValue(name)) else RAISED)
                        chip.setOnClickListener {
                            if (!picked.remove(name)) picked.add(name)
                            draw()
                        }
                        line.addView(chip, LinearLayout.LayoutParams(0, dp(44), 1f).also { it.marginEnd = dp(6) })
                    }
                    repeat(3 - three.size) { line.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).also { it.marginEnd = dp(6) }) }
                    games.addView(line, spaced(WRAP_CONTENT))
                }
            }

            gone?.let { (at, game) ->
                val undo = button("Undo delete")
                undo.setOnClickListener {
                    all.add(at.coerceAtMost(all.size), game)
                    saveLog(JSONArray(all))
                    gone = null
                    draw()
                }
                games.addView(undo, spaced(dp(44)))
            }
            val shown = all.indices.reversed().filter { i -> rows(all[i]).map { it.getString("name") }.containsAll(picked) }
            if (shown.isEmpty()) {
                val none = words(if (all.isEmpty()) "No finished games yet" else "No game has all of them", 16f, DIM)
                none.gravity = Gravity.CENTER
                games.addView(none, spaced(dp(80)))
            }
            shown.forEach { i ->
                val time = all[i].getLong("time")
                games.addView(gameCard(all[i], time in open, {
                    if (!open.remove(time)) open.add(time)
                    draw()
                }) {
                    gone = i to all.removeAt(i)
                    saveLog(JSONArray(all))
                    draw()
                }, spaced(WRAP_CONTENT))
            }
        }
        draw()
        dialog.setContentView(root)
        dialog.show()
        dialog.window?.setLayout(MATCH_PARENT, MATCH_PARENT)
    }

    private fun rows(game: JSONObject): List<JSONObject> {
        val scores = game.getJSONArray("players")
        return List(scores.length()) { scores.getJSONObject(it) }
    }

    private fun gameCard(game: JSONObject, open: Boolean, toggle: () -> Unit, delete: () -> Unit): View {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.background = box(CARD)
        card.setPadding(dp(12), dp(8), dp(12), dp(10))

        val top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        val when_ = SimpleDateFormat("MMM d, yyyy, h:mm a", Locale.US).format(Date(game.getLong("time")))
        top.addView(words(when_, 14f, DIM), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val trash = trash("Delete game from $when_")
        confirmFirst(trash) { delete() }
        card.addView(top)

        if (game.optLong("target") > 0) card.addView(words("Target ${game.getLong("target")}", 13f, DIM))
        val rows = rows(game).sortedByDescending { it.getLong("total") }
        // A tie for the most points highlights everyone in it.
        val best = rows.firstOrNull()?.getLong("total")
        rows.forEach {
            val won = it.getLong("total") == best
            val row = LinearLayout(this)
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(10), dp(6), dp(10), dp(6))
            if (won) row.background = box(faint(it.optInt("color", DIM)))
            val name = if (won) "${it.getString("name")}  \u2605 Winner" else it.getString("name")
            row.addView(dot(it.optInt("color", DIM)), LinearLayout.LayoutParams(dp(10), dp(10)).also { p -> p.marginEnd = dp(8) })
            row.addView(words(name, 17f, TEXT, won), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            row.addView(words(it.getLong("total").toString(), 20f, TEXT, true))
            card.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { p -> p.topMargin = dp(4) })
        }

        val title = button(if (open) "\u25BE History" else "\u25B8 History")
        title.setOnClickListener { toggle() }
        card.addView(title, LinearLayout.LayoutParams(MATCH_PARENT, dp(40)).also { it.topMargin = dp(8) })
        if (open) {
            val inner = LinearLayout(this)
            inner.orientation = LinearLayout.VERTICAL
            inner.background = box(FIELD)
            inner.setPadding(dp(10), dp(6), dp(10), dp(6))
            val changes = game.optJSONArray("history") ?: JSONArray()
            if (changes.length() == 0) inner.addView(words("No history for this game", 14f, DIM))
            val clock = SimpleDateFormat("h:mm:ss a", Locale.US)
            for (i in 0 until changes.length()) {
                val change = changes.getJSONObject(i)
                if (change.has("event")) {
                    val what = when (change.getString("event")) {
                        "out" -> "removed (${change.getLong("total")})"
                        "back" -> "back in (${change.getLong("total")})"
                        else -> "brought in"
                    }
                    val line = LinearLayout(this)
                    line.gravity = Gravity.CENTER_VERTICAL
                    line.setPadding(0, dp(3), 0, dp(3))
                    line.addView(dot(change.optInt("color", DIM)), LinearLayout.LayoutParams(dp(8), dp(8)).also { it.marginEnd = dp(8) })
                    line.addView(words("${change.getString("name")} $what", 14f, DIM), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    line.addView(words(clock.format(Date(change.getLong("time"))), 12f, DIM).also { it.gravity = Gravity.END },
                        LinearLayout.LayoutParams(dp(84), WRAP_CONTENT))
                    inner.addView(line)
                    continue
                }
                val by = change.getLong("by")
                val amount = (if (by > 0) "+$by" else "\u2212${-by}") + if (change.optBoolean("undo")) " (undo)" else ""
                val line = LinearLayout(this)
                line.gravity = Gravity.CENTER_VERTICAL
                line.setPadding(0, dp(3), 0, dp(3))
                line.addView(dot(change.optInt("color", DIM)), LinearLayout.LayoutParams(dp(8), dp(8)).also { it.marginEnd = dp(8) })
                line.addView(words(change.getString("name"), 14f, TEXT), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                line.addView(words("$amount  \u2192  ${change.getLong("total")}", 14f, TEXT, true))
                line.addView(words(clock.format(Date(change.getLong("time"))), 12f, DIM).also { it.gravity = Gravity.END },
                    LinearLayout.LayoutParams(dp(84), WRAP_CONTENT))
                inner.addView(line)
            }
            card.addView(inner, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { it.topMargin = dp(4) })
        }
        return card
    }

    /** First tap turns the trash can into a red X, the second one does it. */
    private fun confirmFirst(trash: ImageView, delete: () -> Unit) {
        var armed = false
        trash.setOnClickListener {
            if (armed) delete()
            else {
                armed = true
                trash.setImageResource(R.drawable.ic_x)
                trash.contentDescription = "Confirm: ${trash.contentDescription}"
            }
        }
    }

    private fun trash(says: String) = ImageView(this).apply {
        setImageResource(R.drawable.ic_trash)
        scaleType = ImageView.ScaleType.CENTER
        background = press(RAISED)
        contentDescription = says
    }

    private fun drawHead() {
        head.removeAllViews()
        val title = LinearLayout(this)
        title.gravity = Gravity.CENTER_VERTICAL
        val pick = button("${type().name}  \u25BE", 18f)
        pick.maxLines = 1
        pick.ellipsize = TextUtils.TruncateAt.END
        pick.contentDescription = "Change game type"
        pick.setOnClickListener { pickType() }
        title.addView(pick, LinearLayout.LayoutParams(0, dp(36), 1f).also { it.marginEnd = dp(8) })
        val log = button("Game log")
        log.setOnClickListener { showLog() }
        val stats = button("Stats")
        stats.setOnClickListener { showStats() }
        title.addView(stats, LinearLayout.LayoutParams(WRAP_CONTENT, dp(36)).also { it.marginEnd = dp(8) })
        title.addView(log, LinearLayout.LayoutParams(WRAP_CONTENT, dp(36)))
        head.addView(title)
        val mine = Version.mine(this)
        val newest = Version.newest(this)
        head.addView(words(Version.label(mine, newest), 12f, DIM))
        if (!Version.old(mine, newest)) return

        val line = LinearLayout(this)
        val update = button("Update")
        update.setOnClickListener { open(Intent(Intent.ACTION_VIEW, Uri.parse(Version.download(newest)))) }
        val security = button("Security and privacy")
        security.setOnClickListener { open(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
        line.addView(update, LinearLayout.LayoutParams(WRAP_CONTENT, dp(34)))
        line.addView(security, LinearLayout.LayoutParams(WRAP_CONTENT, dp(34)).also { it.marginStart = dp(8) })
        head.addView(line, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).also { it.topMargin = dp(6) })
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Your phone could not open that", Toast.LENGTH_LONG).show()
        }
    }

    private fun drawList() {
        resetEnd()
        showWinner()
        showRecent()
        list.removeAllViews()
        marks.clear()
        if (players.isEmpty()) {
            val none = words("No players yet", 16f, DIM)
            none.gravity = Gravity.CENTER
            list.addView(none, spaced(dp(80)))
        }
        players.forEach { list.addView(card(it), spaced(WRAP_CONTENT).also { p -> p.bottomMargin = dp(6) }) }
        showLeader()
        showBack()
    }

    private fun card(player: Player): View {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.background = box(CARD).also { it.setStroke(dp(2), player.color) }
        card.setPadding(dp(8), dp(4), dp(8), dp(8))

        val top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        top.addView(dot(player.color), LinearLayout.LayoutParams(dp(12), dp(12)).also { it.marginEnd = dp(8) })
        val name = words(player.name, 16f, TEXT, true)
        name.maxLines = 1
        name.ellipsize = TextUtils.TruncateAt.END
        name.setOnClickListener { editPlayer(player) }
        val who = LinearLayout(this)
        who.orientation = LinearLayout.VERTICAL
        who.addView(name, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val mark = words("\u265B Leader", 11f, player.color, true)
        marks.add(player to mark)
        who.addView(mark)
        top.addView(who, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val total = words(player.total.toString(), 28f, player.color, true)
        top.addView(total, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).also { it.marginStart = dp(8) })
        val out = button("Out", 13f)
        out.setPadding(dp(10), 0, dp(10), 0)
        out.contentDescription = "Take ${player.name} out of the game"
        var outArmed = false
        out.setOnClickListener {
            if (!outArmed) {
                outArmed = true
                out.text = "Confirm"
                out.background = press(Color.parseColor("#6E2F2F"))
            } else takeOut(player)
        }
        top.addView(out, LinearLayout.LayoutParams(WRAP_CONTENT, dp(34)).also { it.marginStart = dp(8) })
        card.addView(top, LinearLayout.LayoutParams(MATCH_PARENT, dp(40)))

        val row = LinearLayout(this)
        // Baseline lining-up pushed the box and Add down, cutting off their bottom edge.
        row.isBaselineAligned = false
        val minus = button("\u2212", 20f)
        val plus = button("+", 20f)
        val field = EditText(this)
        field.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
        field.filters = arrayOf(InputFilter.LengthFilter(7))
        field.imeOptions = EditorInfo.IME_ACTION_DONE
        field.setText(player.pending.toString())
        field.setSelectAllOnFocus(true)
        field.gravity = Gravity.CENTER
        field.textSize = 17f
        field.includeFontPadding = false
        field.setTextColor(TEXT)
        field.background = box(FIELD)
        field.setPadding(0, 0, 0, 0)
        val add = button("Add")
        var armed = false
        // Takes back this player's last confirmed change. Also asks for a second tap.
        val undo = button("")
        var undoArmed = false
        fun showUndo() {
            undo.text = if (undoArmed) "Confirm" else "Undo ${if (player.last > 0) "+" else "\u2212"}${kotlin.math.abs(player.last)}"
            undo.background = press(if (undoArmed) YES else RAISED)
            undo.visibility = if (player.last == 0L) View.GONE else View.VISIBLE
        }
        undo.setOnClickListener {
            if (!undoArmed) {
                undoArmed = true
                showUndo()
            } else {
                val taken = -player.last
                player.total += taken
                player.last = 0
                undoArmed = false
                total.text = player.total.toString()
                record(player, taken, true)
                showUndo()
                showWinner()
                resetEnd()
            }
        }
        fun show() {
            add.text = if (armed) "Confirm" else "Add"
            add.background = press(if (armed) YES else RAISED)
            add.alpha = if (player.pending == 0L) 0.45f else 1f
        }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                player.pending = s?.toString()?.toLongOrNull() ?: 0
                armed = false   // a changed amount has to be confirmed again
                save()
                show()
                resetEnd()
            }
        })
        fun step(by: Int) {
            field.setText((player.pending + by).coerceIn(-999999L, 9999999L).toString())
            field.setSelection(field.text.length)
        }
        minus.setOnClickListener { step(-1) }
        plus.setOnClickListener { step(1) }
        add.setOnClickListener {
            if (player.pending == 0L) return@setOnClickListener
            if (!armed) {
                armed = true
                show()
            } else {
                player.total += player.pending
                player.last = player.pending
                record(player, player.pending, false)
                undoArmed = false
                showUndo()
                total.text = player.total.toString()
                showWinner()
                field.setText("0")
                field.clearFocus()
                resetEnd()
                (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .hideSoftInputFromWindow(field.windowToken, 0)
            }
        }
        show()
        showUndo()
        row.addView(minus, LinearLayout.LayoutParams(dp(56), dp(40)))
        row.addView(field, LinearLayout.LayoutParams(0, dp(40), 1f).also { it.marginStart = dp(6) })
        row.addView(plus, LinearLayout.LayoutParams(dp(56), dp(40)).also { it.marginStart = dp(6) })
        row.addView(add, LinearLayout.LayoutParams(dp(96), dp(40)).also { it.marginStart = dp(10) })
        card.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { it.topMargin = dp(4) })
        // Undo sits up top beside the score, so it takes no line of its own.
        undo.textSize = 12f
        undo.setPadding(dp(8), 0, dp(8), 0)
        top.addView(undo, 2, LinearLayout.LayoutParams(WRAP_CONTENT, dp(34)).also { it.marginEnd = dp(8) })
        return card
    }

    private fun dot(color: Int) = View(this).apply {
        background = GradientDrawable().also { it.shape = GradientDrawable.OVAL; it.setColor(color) }
    }

    private fun newId() = System.currentTimeMillis()

    private fun nextColor() = COLORS.firstOrNull { c -> players.none { it.color == c } } ?: COLORS[players.size % COLORS.size]

    private fun dialog(title: String, body: View) = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
        .setTitle(title)
        .setView(body)

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(10), dp(18), 0)
    }

    private fun useType(id: Long) {
        // Keep this board before loading the other one.
        save()
        typeId = id
        loadBoard()
        targetField.setText(target.toString())
        targetField.clearFocus()
        save()
        drawHead()
        drawList()
    }

    /** Switch, add, rename or delete game types. */
    private fun pickType() {
        val body = column()
        val rows = column()
        rows.setPadding(0, 0, 0, 0)
        val scroll = ScrollView(this)
        scroll.isVerticalFadingEdgeEnabled = true
        scroll.addView(rows)
        body.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val create = button("+ New game type")
        body.addView(create, LinearLayout.LayoutParams(MATCH_PARENT, dp(46)).also { it.topMargin = dp(8) })
        val box = dialog("Game type", body).setNegativeButton("Close", null).create()
        var deleted: Pair<Int, GameType>? = null
        fun draw() {
            rows.removeAllViews()
            // Its games stay stored, so undo brings the log back too.
            deleted?.let { (at, gone) ->
                val undo = button("Undo delete: ${gone.name}")
                undo.setOnClickListener {
                    types.add(at.coerceAtMost(types.size), gone)
                    deleted = null
                    save()
                    draw()
                }
                rows.addView(undo, spaced(dp(44)))
            }
            types.forEach { one ->
                val line = LinearLayout(this)
                line.isBaselineAligned = false
                val use = button(if (one.id == type().id) "\u2713 ${one.name}" else one.name, 17f)
                use.background = press(if (one.id == type().id) YES else RAISED)
                use.setOnClickListener {
                    useType(one.id)
                    box.dismiss()
                }
                line.addView(use, LinearLayout.LayoutParams(0, dp(46), 1f))
                val rename = button("Rename", 13f)
                rename.setOnClickListener {
                    box.dismiss()
                    nameType(one)
                }
                line.addView(rename, LinearLayout.LayoutParams(WRAP_CONTENT, dp(46)).also { it.marginStart = dp(8) })
                // There always has to be one.
                if (types.size > 1) {
                    val trash = trash("Delete ${one.name} and its game log")
                    confirmFirst(trash) {
                        val at = types.indexOf(one)
                        if (at >= 0) {
                            types.removeAt(at)
                            deleted = at to one
                            if (typeId == one.id) useType(types[0].id) else save()
                            draw()
                        }
                    }
                    line.addView(trash, LinearLayout.LayoutParams(dp(46), dp(46)).also { it.marginStart = dp(8) })
                }
                rows.addView(line, spaced(WRAP_CONTENT))
            }
        }
        create.setOnClickListener {
            box.dismiss()
            nameType(null)
        }
        draw()
        box.show()
    }

    private fun nameType(one: GameType?) {
        val field = EditText(this)
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        field.filters = arrayOf(InputFilter.LengthFilter(24))
        field.hint = "Title"
        field.setText(one?.name ?: "")
        field.setSelectAllOnFocus(true)
        val body = column()
        body.addView(field)
        val box = dialog(if (one == null) "New game type" else "Rename game type", body)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val name = field.text.toString().trim().ifEmpty { one?.name ?: "Game ${types.size + 1}" }
                if (one == null) {
                    val made = GameType(newId(), name)
                    types.add(made)
                    useType(made.id)
                } else {
                    one.name = name
                    save()
                    drawHead()
                }
            }
            .create()
        box.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        box.show()
        field.requestFocus()
    }

    /** Saved players not on the board yet, plus a way to make a new one. */
    private fun pickPlayer() {
        if (saved.isEmpty()) {
            editPlayer(null)
            return
        }
        val body = column()
        val rows = column()
        rows.setPadding(0, 0, 0, 0)
        val scroll = ScrollView(this)
        scroll.isVerticalFadingEdgeEnabled = true
        scroll.addView(rows)
        body.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val create = button("+ New player")
        body.addView(create, LinearLayout.LayoutParams(MATCH_PARENT, dp(46)).also { it.topMargin = dp(8) })
        val box = dialog("Add player", body).setNegativeButton("Close", null).create()
        var deleted: Pair<Int, Saved>? = null
        fun draw() {
            rows.removeAllViews()
            deleted?.let { (at, gone) ->
                val undo = button("Undo delete: ${gone.name}")
                undo.setOnClickListener {
                    saved.add(at.coerceAtMost(saved.size), gone)
                    deleted = null
                    save()
                    draw()
                }
                rows.addView(undo, spaced(dp(44)))
            }
            saved.forEach { one ->
                val here = players.any { it.id == one.id || it.name.equals(one.name, true) }
                val line = LinearLayout(this)
                val pick = button(if (here) "${one.name} (in game)" else one.name, 17f)
                pick.background = press(faint(one.color))
                pick.alpha = if (here) 0.45f else 1f
                pick.setOnClickListener {
                    if (!here) {
                        join(Player(one.name, color = one.color, id = one.id))
                        save()
                        drawList()
                        draw()
                    }
                }
                line.addView(pick, LinearLayout.LayoutParams(0, dp(46), 1f))
                val trash = trash("Delete saved player ${one.name}")
                confirmFirst(trash) {
                    val at = saved.indexOf(one)
                    if (at >= 0) {
                        saved.removeAt(at)
                        deleted = at to one
                        save()
                        draw()
                    }
                }
                line.addView(trash, LinearLayout.LayoutParams(dp(46), dp(46)).also { it.marginStart = dp(8) })
                rows.addView(line, spaced(WRAP_CONTENT))
            }
        }
        create.setOnClickListener {
            box.dismiss()
            editPlayer(null)
        }
        draw()
        box.show()
    }

    /** A new player when [player] is null, otherwise its name and color. */
    private fun editPlayer(player: Player?) {
        val body = column()
        val field = EditText(this)
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        field.filters = arrayOf(InputFilter.LengthFilter(30))
        field.hint = "Name"
        field.setText(player?.name ?: "")
        field.setSelectAllOnFocus(true)
        body.addView(field)
        var color = player?.color ?: nextColor()
        val grid = LinearLayout(this)
        grid.orientation = LinearLayout.VERTICAL
        fun swatches() {
            grid.removeAllViews()
            COLORS.chunked(4).forEach { four ->
                val line = LinearLayout(this)
                four.forEach { c ->
                    val swatch = button(if (c == color) "\u2713" else "", 20f)
                    swatch.setTextColor(Color.BLACK)
                    swatch.background = box(c).also { if (c == color) it.setStroke(dp(3), Color.WHITE) }
                    swatch.setOnClickListener { color = c; swatches() }
                    line.addView(swatch, LinearLayout.LayoutParams(0, dp(44), 1f).also { it.marginEnd = dp(6); it.topMargin = dp(6) })
                }
                grid.addView(line)
            }
        }
        swatches()
        body.addView(grid)
        val keep = CheckBox(this)
        keep.text = "Save player for later games"
        keep.isChecked = player == null || saved.any { it.id == player.id }
        body.addView(keep, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { it.topMargin = dp(10) })

        val box = dialog(if (player == null) "New player" else "Edit player", body)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()
        box.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        box.show()
        field.requestFocus()
        box.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = field.text.toString().trim().ifEmpty { player?.name ?: "Player ${players.size + 1}" }
            if (players.any { it !== player && it.name.equals(name, true) }) {
                field.error = "Already in this game"
                return@setOnClickListener
            }
            val id = player?.id ?: saved.firstOrNull { it.name.equals(name, true) }?.id ?: newId()
            if (player == null) {
                join(Player(name, color = color, id = id))
            } else {
                player.name = name
                player.color = color
                for (i in 0 until history.length()) {
                    val change = history.getJSONObject(i)
                    if (change.optLong("id") == id) change.put("name", name).put("color", color)
                }
            }
            val old = saved.firstOrNull { it.id == id }
            if (!keep.isChecked) saved.removeAll { it.id == id }
            else if (old == null) saved.add(Saved(id, name, color))
            else {
                old.name = name
                old.color = color
            }
            save()
            drawList()
            box.dismiss()
        }
    }

    private fun prefs() = getSharedPreferences("scores", Context.MODE_PRIVATE)

    private fun save() {
        val all = JSONArray()
        players.forEach {
            all.put(JSONObject().put("name", it.name).put("total", it.total).put("pending", it.pending)
                .put("last", it.last).put("color", it.color).put("id", it.id))
        }
        val kept = JSONArray()
        saved.forEach { kept.put(JSONObject().put("id", it.id).put("name", it.name).put("color", it.color)) }
        prefs().edit().putString("players_$typeId", all.toString()).putString("saved", kept.toString())
            .putString("history_$typeId", history.toString()).putString("outs_$typeId", JSONArray(outs).toString()).putString("types", JSONArray(types.map {
                JSONObject().put("id", it.id).put("name", it.name).put("target", it.target)
            }).toString()).putLong("type", typeId).putBoolean("screenOn", screenOn).apply()
    }

    private fun load() {
        val made = JSONArray(prefs().getString("types", null) ?: "[]")
        for (i in 0 until made.length()) {
            val t = made.getJSONObject(i)
            types.add(GameType(t.getLong("id"), t.getString("name"), t.getLong("target")))
        }
        if (types.isEmpty()) types.add(GameType(1L, "Game 1"))
        typeId = prefs().getLong("type", types[0].id)
        screenOn = prefs().getBoolean("screenOn", false)
        val kept = JSONArray(prefs().getString("saved", null) ?: "[]")
        for (i in 0 until kept.length()) {
            val p = kept.getJSONObject(i)
            saved.add(Saved(p.getLong("id"), p.getString("name"), p.getInt("color")))
        }
        loadBoard()
    }

    /** The picked type's players, history and removals. A new type starts empty. */
    private fun loadBoard() {
        // Before types had their own boards there was one, which goes to the type then picked.
        val old = !prefs().contains("players_$typeId") && prefs().contains("players")
        fun read(key: String) = prefs().getString(if (old) key else "${key}_$typeId", null) ?: "[]"
        history = JSONArray(read("history"))
        val left = JSONArray(read("outs"))
        outs = MutableList(left.length()) { left.getJSONObject(it) }
        players.clear()
        val all = JSONArray(read("players"))
        for (i in 0 until all.length()) {
            val p = all.getJSONObject(i)
            // Players from before colors get one, and an id, here.
            val player = Player(p.getString("name"), p.getLong("total"), p.getLong("pending"), p.optLong("last"),
                p.optInt("color", COLORS[i % COLORS.size]), p.optLong("id", i + 1L))
            // A rename or new color made under another type carries over.
            saved.firstOrNull { it.id == player.id }?.let { player.name = it.name; player.color = it.color }
            players.add(player)
        }
        if (old) {
            save()
            prefs().edit().remove("players").remove("history").apply()
        }
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun spaced(height: Int) = LinearLayout.LayoutParams(MATCH_PARENT, height).also { it.bottomMargin = dp(8) }

    private fun box(fill: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(8).toFloat()
        setStroke(dp(1), EDGE)
    }

    private fun press(fill: Int) = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), box(fill), null)

    private fun words(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun button(text: String, size: Float = 15f) = words(text, size, TEXT).apply {
        gravity = Gravity.CENTER
        setPadding(dp(12), 0, dp(12), 0)
        background = press(RAISED)
        isClickable = true
    }
}
