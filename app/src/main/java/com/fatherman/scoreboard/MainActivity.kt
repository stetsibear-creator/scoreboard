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

private val BG = Color.parseColor("#12161B")
private val CARD = Color.parseColor("#1A2027")
private val RAISED = Color.parseColor("#252D37")
private val FIELD = Color.parseColor("#0C0F13")
private val EDGE = Color.parseColor("#3A4551")
private val TEXT = Color.parseColor("#E6EAEE")
private val DIM = Color.parseColor("#8C96A1")
private val YES = Color.parseColor("#2F5B43")

class Player(var name: String, var total: Long = 0, var pending: Long = 0, var last: Long = 0)

class MainActivity : Activity() {
    private val players = mutableListOf<Player>()
    private var removed: Pair<Int, Player>? = null
    private lateinit var head: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var end: TextView
    private var endArmed = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        load()

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(14), dp(12), dp(14), dp(12))
        // Lets the screen take focus, so the keyboard does not open on its own.
        root.isFocusableInTouchMode = true

        head = LinearLayout(this)
        head.orientation = LinearLayout.VERTICAL
        root.addView(head)

        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(this)
        scroll.isVerticalFadingEdgeEnabled = true
        scroll.setFadingEdgeLength(dp(28))
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).also { it.topMargin = dp(10) })

        val add = button("+ Add player")
        add.setOnClickListener { askName("New player", "") { players.add(Player(it)); save(); drawList() } }
        root.addView(add, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)).also { it.topMargin = dp(10) })

        end = button("End game", 20f)
        end.setOnClickListener {
            if (!canEnd()) return@setOnClickListener
            if (!endArmed) {
                endArmed = true
                showEnd()
            } else {
                endGame()
            }
        }
        root.addView(end, LinearLayout.LayoutParams(MATCH_PARENT, dp(68)).also { it.topMargin = dp(10) })

        setContentView(root)
        drawList()
    }

    override fun onResume() {
        super.onResume()
        drawHead()
        Version.check(this) { runOnUiThread { drawHead() } }
    }

    private fun canEnd() = players.any { it.total != 0L }

    /** Any change to the board takes the button back to its first tap. */
    private fun resetEnd() {
        endArmed = false
        showEnd()
    }

    private fun showEnd() {
        end.text = when {
            !endArmed -> "End game"
            players.any { it.pending != 0L } -> "Confirm (amounts not added are dropped)"
            else -> "Confirm end game"
        }
        end.textSize = if (endArmed) 17f else 20f
        end.background = press(if (endArmed) YES else RAISED)
        end.alpha = if (canEnd()) 1f else 0.45f
    }

    private fun savedLog() =
        JSONArray(getSharedPreferences("scores", Context.MODE_PRIVATE).getString("log", null) ?: "[]")

    private fun saveLog(log: JSONArray) =
        getSharedPreferences("scores", Context.MODE_PRIVATE).edit().putString("log", log.toString()).apply()

    private fun endGame() {
        val scores = JSONArray()
        players.forEach { scores.put(JSONObject().put("name", it.name).put("total", it.total)) }
        saveLog(savedLog().put(JSONObject().put("time", System.currentTimeMillis()).put("players", scores)))
        players.forEach {
            it.total = 0
            it.pending = 0
            it.last = 0
        }
        removed = null
        save()
        drawList()
        Toast.makeText(this, "Game saved to log", Toast.LENGTH_SHORT).show()
    }

    /** Every finished game, newest first. */
    private fun showLog() {
        val dialog = Dialog(this, R.style.App)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(14), dp(12), dp(14), dp(12))
        root.addView(words("Game log", 26f, TEXT, true))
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
            if (all.isEmpty()) {
                val none = words("No finished games yet", 16f, DIM)
                none.gravity = Gravity.CENTER
                games.addView(none, spaced(dp(80)))
            }
            for (i in all.indices.reversed()) {
                games.addView(gameCard(all[i]) {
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

    private fun gameCard(game: JSONObject, delete: () -> Unit): View {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.background = box(CARD)
        card.setPadding(dp(12), dp(8), dp(12), dp(10))

        val top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        val when_ = SimpleDateFormat("MMM d, yyyy, h:mm a", Locale.US).format(Date(game.getLong("time")))
        top.addView(words(when_, 14f, DIM), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val trash = trash("Delete game from $when_")
        trash.setOnClickListener { delete() }
        top.addView(trash, LinearLayout.LayoutParams(dp(38), dp(38)))
        card.addView(top)

        val scores = game.getJSONArray("players")
        val rows = List(scores.length()) { scores.getJSONObject(it) }.sortedByDescending { it.getLong("total") }
        // A tie for the most points highlights everyone in it.
        val best = rows.firstOrNull()?.getLong("total")
        rows.forEach {
            val won = it.getLong("total") == best
            val row = LinearLayout(this)
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(10), dp(6), dp(10), dp(6))
            if (won) row.background = box(YES)
            val name = if (won) "${it.getString("name")}  \u2605 Winner" else it.getString("name")
            row.addView(words(name, 17f, TEXT, won), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            row.addView(words(it.getLong("total").toString(), 20f, TEXT, true))
            card.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { p -> p.topMargin = dp(4) })
        }
        return card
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
        title.addView(words("Scoreboard", 26f, TEXT, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val log = button("Game log")
        log.setOnClickListener { showLog() }
        title.addView(log, LinearLayout.LayoutParams(WRAP_CONTENT, dp(40)))
        head.addView(title)
        val mine = Version.mine(this)
        val newest = Version.newest(this)
        head.addView(words(Version.label(mine, newest), 14f, DIM))
        if (!Version.old(mine, newest)) return

        val line = LinearLayout(this)
        val update = button("Update")
        update.setOnClickListener { open(Intent(Intent.ACTION_VIEW, Uri.parse(Version.download(newest)))) }
        val security = button("Security and privacy")
        security.setOnClickListener { open(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
        line.addView(update, LinearLayout.LayoutParams(WRAP_CONTENT, dp(40)))
        line.addView(security, LinearLayout.LayoutParams(WRAP_CONTENT, dp(40)).also { it.marginStart = dp(8) })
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
        list.removeAllViews()
        removed?.let { (at, player) ->
            val undo = button("Undo delete: ${player.name}")
            undo.setOnClickListener {
                players.add(at.coerceAtMost(players.size), player)
                removed = null
                save()
                drawList()
            }
            list.addView(undo, spaced(dp(44)))
        }
        if (players.isEmpty()) {
            val none = words("No players yet", 16f, DIM)
            none.gravity = Gravity.CENTER
            list.addView(none, spaced(dp(80)))
        }
        players.forEach { list.addView(card(it), spaced(WRAP_CONTENT)) }
    }

    private fun card(player: Player): View {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.background = box(CARD)
        card.setPadding(dp(12), dp(8), dp(12), dp(12))

        val top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        val name = words(player.name, 19f, TEXT, true)
        name.maxLines = 2
        name.ellipsize = TextUtils.TruncateAt.END
        name.setOnClickListener { askName("Rename player", player.name) { player.name = it; save(); drawList() } }
        top.addView(name, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val total = words(player.total.toString(), 34f, TEXT, true)
        top.addView(total, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).also { it.marginStart = dp(8) })
        val trash = trash("Delete ${player.name}")
        trash.setOnClickListener {
            val at = players.indexOf(player)
            if (at >= 0) {
                players.removeAt(at)
                removed = at to player
                save()
                drawList()
            }
        }
        top.addView(trash, LinearLayout.LayoutParams(dp(38), dp(38)).also { it.marginStart = dp(12) })
        card.addView(top)

        val row = LinearLayout(this)
        val minus = button("\u2212", 24f)
        val plus = button("+", 24f)
        val field = EditText(this)
        field.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
        field.filters = arrayOf(InputFilter.LengthFilter(7))
        field.imeOptions = EditorInfo.IME_ACTION_DONE
        field.setText(player.pending.toString())
        field.setSelectAllOnFocus(true)
        field.gravity = Gravity.CENTER
        field.textSize = 20f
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
                player.total -= player.last
                player.last = 0
                undoArmed = false
                total.text = player.total.toString()
                save()
                showUndo()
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
                undoArmed = false
                showUndo()
                total.text = player.total.toString()
                field.setText("0")
                field.clearFocus()
                resetEnd()
                (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .hideSoftInputFromWindow(field.windowToken, 0)
            }
        }
        show()
        showUndo()
        row.addView(minus, LinearLayout.LayoutParams(dp(56), dp(48)))
        row.addView(field, LinearLayout.LayoutParams(0, dp(48), 1f).also { it.marginStart = dp(6) })
        row.addView(plus, LinearLayout.LayoutParams(dp(56), dp(48)).also { it.marginStart = dp(6) })
        row.addView(add, LinearLayout.LayoutParams(dp(96), dp(48)).also { it.marginStart = dp(10) })
        card.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { it.topMargin = dp(8) })
        card.addView(undo, LinearLayout.LayoutParams(MATCH_PARENT, dp(40)).also { it.topMargin = dp(8) })
        return card
    }

    private fun askName(title: String, now: String, done: (String) -> Unit) {
        val field = EditText(this)
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        field.filters = arrayOf(InputFilter.LengthFilter(30))
        field.hint = "Name"
        field.setText(now)
        field.setSelectAllOnFocus(true)
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(title)
            .setView(field)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val name = field.text.toString().trim()
                done(name.ifEmpty { now.ifEmpty { "Player ${players.size + 1}" } })
            }
            .create()
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        field.requestFocus()
    }

    private fun save() {
        val all = JSONArray()
        players.forEach { all.put(JSONObject().put("name", it.name).put("total", it.total).put("pending", it.pending).put("last", it.last)) }
        getSharedPreferences("scores", Context.MODE_PRIVATE).edit().putString("players", all.toString()).apply()
    }

    private fun load() {
        val text = getSharedPreferences("scores", Context.MODE_PRIVATE).getString("players", null) ?: return
        val all = JSONArray(text)
        for (i in 0 until all.length()) {
            val p = all.getJSONObject(i)
            players.add(Player(p.getString("name"), p.getLong("total"), p.getLong("pending"), p.optLong("last")))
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
