package com.fastkeyswork

import android.inputmethodservice.InputMethodService
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputConnection
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class FastKeysImeService : InputMethodService() {
    private var english = false
    private var symbols = false
    private val navy = Color.rgb(16, 43, 101)
    private val cream = Color.rgb(255, 244, 185)
    private val brown = Color.rgb(183, 132, 79)
    private val blue = Color.rgb(157, 215, 255)
    private val red = Color.rgb(255, 160, 170)
    private val handler = Handler(Looper.getMainLooper())
    private var repeatTask: Runnable? = null

    override fun onCreateInputView(): View = buildKeyboard()

    private fun prefs() = getSharedPreferences("keyboard_settings", MODE_PRIVATE)
    private fun buildKeyboard(): View {
        val scale = prefs().getInt("keyboardScale", 100) / 100f
        val textSize = prefs().getInt("textSize", 18).toFloat()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(3, 3, 3, 3)
            setBackgroundColor(Color.rgb(238, 239, 245))
        }
        fun row(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun key(parent: LinearLayout, label: String, weight: Float = 1f, bg: Int = cream,
                size: Float = textSize, action: (() -> Unit)? = null, longAction: (() -> Unit)? = null) {
            val b = Button(this).apply {
                text = label
                setTextColor(if (bg == brown) Color.YELLOW else navy)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, (size * scale.coerceAtLeast(0.45f)).coerceIn(8f, 30f))
                typeface = Typeface.DEFAULT_BOLD
                isAllCaps = false
                minHeight = 0; minimumHeight = 0
                setPadding(1, 0, 1, 0)
                background = GradientDrawable().apply {
                    setColor(bg); cornerRadius = 12f
                    setStroke(1, Color.rgb(214, 196, 139))
                }
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    action?.invoke()
                }
                if (longAction != null) {
                    setOnLongClickListener { longAction(); true }
                    setOnTouchListener { _, event ->
                        if (event.action == android.view.MotionEvent.ACTION_UP ||
                            event.action == android.view.MotionEvent.ACTION_CANCEL) {
                            repeatTask?.let { handler.removeCallbacks(it) }
                            repeatTask = null
                        }
                        false
                    }
                }
            }
            val h = (42 * scale).toInt().coerceAtLeast(20)
            parent.addView(b, LinearLayout.LayoutParams(0, h, weight).apply {
                setMargins(2, 2, 2, 2)
            })
        }
        fun addRow(vararg items: Pair<String, () -> Unit>) {
            val r = row()
            items.forEach { (label, act) -> key(r, label, action = act) }
            root.addView(r)
        }
        val suggestions = row()
        key(suggestions, "FastKeysWork", 1.2f, size = 14f) {}
        key(suggestions, if (english) "English" else "فارسی", 1f, size = 14f) { english = !english; setInputView(buildKeyboard()) }
        key(suggestions, "⌄", .5f) { symbols = !symbols; setInputView(buildKeyboard()) }
        root.addView(suggestions)

        val tools = row()
        listOf("←", "↑", "↓", "→").forEach { arrow ->
            key(tools, arrow, .7f, action = { moveCursor(arrow) }, longAction = { repeatArrow(arrow) })
        }
        key(tools, "Undo", 1f, size = 13f) { sendShortcut(android.view.KeyEvent.KEYCODE_Z) }
        key(tools, "Redo", 1f, size = 13f) { sendShortcut(android.view.KeyEvent.KEYCODE_Y) }
        key(tools, "Copy", 1f, size = 13f) { menu(android.R.id.copy) }
        key(tools, "Paste", 1f, size = 13f) { menu(android.R.id.paste) }
        key(tools, "All", .8f, size = 13f) { menu(android.R.id.selectAll) }
        key(tools, "Setup", 1f, size = 13f) { startActivity(android.content.Intent(this, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        root.addView(tools)

        val nums = row()
        "1234567890".forEach { c -> key(nums, c.toString(), bg = brown, size = 20f) { commit(c.toString()) } }
        key(nums, "عربی", 1.2f, size = 12f) { showArabic() }
        key(nums, "😀", 1f, size = 18f) { showEmoji() }
        root.addView(nums)

        val persian = listOf("ض ص ث ق ف غ ع ه خ ح", "ش س ی ب ل ا ت ن م", "ظ ط ز ر ذ د ئ")
        val englishRows = listOf("Q W E R T Y U I O P", "A S D F G H J K L", "Z X C V B N M")
        val rows = if (english) englishRows else persian
        rows.forEachIndexed { index, line ->
            val r = row()
            line.split(" ").forEach { ch ->
                key(r, ch, action = { commit(ch) })
            }
            if (index == 2) key(r, "؟", .7f) { commit(if (english) "?" else "؟") }
            root.addView(r)
        }
        val bottom = row()
        key(bottom, "⇧", .8f) { symbols = !symbols; setInputView(buildKeyboard()) }
        key(bottom, "۱۲۳", .8f) { symbols = !symbols; setInputView(buildKeyboard()) }
        key(bottom, "«", .55f) { commit("«") }
        key(bottom, ":", .55f) { commit(":") }
        key(bottom, ".", .55f) { commit(".") }
        key(bottom, "[", .55f) { commit("[") }
        key(bottom, "فاصله", 2.6f) { commit(" ") }
        key(bottom, "⌫", 1.1f, red, action = { deleteOne() }, longAction = { deleteWord() })
        key(bottom, "Enter", 1.3f, blue) { currentInputConnection?.sendKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_ENTER)) }
        root.addView(bottom)
        return root
    }
    private fun commit(s: String) { currentInputConnection?.commitText(s, 1) }
    private fun deleteOne() { currentInputConnection?.deleteSurroundingText(1, 0) }
    private fun deleteWord() { currentInputConnection?.deleteSurroundingText(30, 0) }
    private fun menu(id: Int) { currentInputConnection?.performContextMenuAction(id) }
    private fun sendShortcut(code: Int) {
        val ic = currentInputConnection ?: return
        fun send(action: Int, keyCode: Int) {
            ic.sendKeyEvent(android.view.KeyEvent(action, keyCode))
        }

        // Send Ctrl and the requested letter as separate key events.
        send(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_CTRL_LEFT)
        send(android.view.KeyEvent.ACTION_DOWN, code)
        send(android.view.KeyEvent.ACTION_UP, code)
        send(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_CTRL_LEFT)
    }
    private fun moveCursor(a: String) {
        val key = when (a) { "←" -> android.view.KeyEvent.KEYCODE_DPAD_LEFT; "→" -> android.view.KeyEvent.KEYCODE_DPAD_RIGHT; "↑" -> android.view.KeyEvent.KEYCODE_DPAD_UP; else -> android.view.KeyEvent.KEYCODE_DPAD_DOWN }
        currentInputConnection?.sendKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, key))
    }
    private fun repeatArrow(a: String) {
        repeatTask?.let { handler.removeCallbacks(it) }
        val task = object : Runnable { override fun run() { moveCursor(a); handler.postDelayed(this, 90) } }
        repeatTask = task; handler.post(task)
    }
    private fun showArabic() {
        val marks = "َ ِ ُ ّ ْ ً ٍ ٌ أ إ آ ؤ ئ ة"
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setBackgroundColor(cream) }
        marks.split(" ").forEach { mark ->
            val b = Button(this).apply { text = mark; textSize = 17f; setOnClickListener { commit(mark) } }
            r.addView(b, LinearLayout.LayoutParams(0, 48, 1f))
        }
        setInputView(r)
    }
    private fun showEmoji() {
        val emojis = "😀 😃 😄 😁 😂 🥰 😍 😘 😊 😉 🙂 🙃 😎 🤔 😴 😭 😡 👍 👎 👏 🙏 💪 ❤️ 🧡 💛 💚 💙 💜 🤍 🖤 💔 💯 🔥 ⭐ 🌙 ☀️ 🌈 ☔ ⚽ 🏀 🎾 🎮 🎵 🎉 🎁 🚗 ✈️ 🚀 🏠 🐱 🐶 🐼 🦁 🐸 🐦 🐟 🌹 🌷 🌳 🍎 🍊 🍕 🍔 🍰 ☕ 🥛"
        val r = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(cream) }
        emojis.chunked(8).forEach { chunk ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { emoji ->
                val b = Button(this).apply { text = emoji.toString(); setTextSize(22f); setOnClickListener { commit(emoji.toString()) } }
                line.addView(b, LinearLayout.LayoutParams(0, 44, 1f))
            }
            r.addView(line)
        }
        setInputView(r)
    }
    override fun onFinishInputView(finishingInput: Boolean) {
        repeatTask?.let { handler.removeCallbacks(it) }
        super.onFinishInputView(finishingInput)
    }
}
