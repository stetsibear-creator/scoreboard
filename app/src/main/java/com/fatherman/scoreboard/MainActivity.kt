package com.fatherman.scoreboard

import android.app.Activity
import android.app.AlertDialog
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

        setContentView(root)
        drawList()
    }

    override fun onResume() {
        super.onResume()
        drawHead()
        Version.check(this) { runOnUiThread { drawHead() } }
    }

    private fun drawHead() {
        head.removeAllViews()
        head.addView(words("Scoreboard", 26f, TEXT, true))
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
        val trash = ImageView(this)
        trash.setImageResource(R.drawable.ic_trash)
        trash.scaleType = ImageView.ScaleType.CENTER
        trash.background = press(RAISED)
        trash.contentDescription = "Delete ${player.name}"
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
