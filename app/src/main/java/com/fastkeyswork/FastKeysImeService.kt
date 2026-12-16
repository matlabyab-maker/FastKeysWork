package com.fastkeyswork

import android.inputmethodservice.InputMethodService
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputConnection
import android.widget.Button
import android.widget.LinearLayout

class FastKeysImeService : InputMethodService() {
    private var english = false
    private var page = PAGE_LETTERS
    private val navy = Color.rgb(16, 43, 101)
    private val cream = Color.rgb(255, 244, 185)
    private val brown = Color.rgb(183, 132, 79)
    private val blue = Color.rgb(157, 215, 255)
    private val red = Color.rgb(255, 160, 170)
    private val handler = Handler(Looper.getMainLooper())
    private var repeatTask: Runnable? = null

    companion object {
        private const val PAGE_LETTERS = 0
        private const val PAGE_NUMBERS = 1
        private const val PAGE_SYMBOLS = 2
        private const val PAGE_EMOJI = 3
        private const val PAGE_ARABIC = 4
    }

    private fun prefs() = getSharedPreferences("keyboard_settings", MODE_PRIVATE)
    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreateInputView(): View = buildKeyboard()

    private fun buildKeyboard(): View {
        val scale = (prefs().getInt("keyboardScale", 100) / 100f).coerceIn(.10f, 1f)
        val textSize = prefs().getInt("textSize", 18).toFloat()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
            setBackgroundColor(Color.rgb(238, 239, 245))
        }
        fun row(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun key(parent: LinearLayout, label: String, weight: Float = 1f, bg: Int = cream,
                size: Float = textSize, action: (() -> Unit)? = null,
                longAction: (() -> Unit)? = null) {
            val b = Button(this).apply {
                text = label
                setTextColor(if (bg == brown) Color.YELLOW else navy)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,
                    (size * scale.coerceAtLeast(.45f)).coerceIn(8f, 30f))
                typeface = Typeface.DEFAULT_BOLD
                isAllCaps = false
                minHeight = 0
                minimumHeight = 0
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(1f), 0, dp(1f), 0)
                background = GradientDrawable().apply {
                    setColor(bg)
                    cornerRadius = dp(9f).toFloat()
                    setStroke(dp(1f), Color.rgb(214, 196, 139))
                }
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    action?.invoke()
                }
                if (longAction != null) {
                    setOnLongClickListener { longAction(); true }
                    setOnTouchListener { _, event ->
                        if (event.action == MotionEvent.ACTION_UP || event.action == MotionEvent.ACTION_CANCEL) {
                            stopRepeat()
                        }
                        false
                    }
                }
            }
            // 50.4dp is 20% taller than the previous 42dp key height.
            val height = dp(50.4f * scale).coerceAtLeast(dp(22f))
            parent.addView(b, LinearLayout.LayoutParams(0, height, weight).apply {
                setMargins(dp(2f), dp(2f), dp(2f), dp(2f))
            })
        }
        fun addRow(items: List<Triple<String, Float, () -> Unit>>) {
            val r = row()
            items.forEach { (label, weight, action) -> key(r, label, weight, action = action) }
            root.addView(r)
        }

        // Utility row: the former oversized title/language row has been removed.
        val tools = row()
        listOf("←", "↑", "↓", "→").forEach { arrow ->
            key(tools, arrow, .62f, size = 17f,
                action = { moveCursor(arrow) }, longAction = { repeatArrow(arrow) })
        }
        key(tools, "Undo", .82f, size = 11f) { sendShortcut(android.view.KeyEvent.KEYCODE_Z) }
        key(tools, "Redo", .82f, size = 11f) { sendShortcut(android.view.KeyEvent.KEYCODE_Y) }
        key(tools, "Copy", .82f, size = 11f) { editAction(android.R.id.copy, android.view.KeyEvent.KEYCODE_C) }
        key(tools, "Paste", .82f, size = 11f) { editAction(android.R.id.paste, android.view.KeyEvent.KEYCODE_V) }
        key(tools, "All", .72f, size = 11f) { editAction(android.R.id.selectAll, android.view.KeyEvent.KEYCODE_A) }
        key(tools, "Setup", .9f, size = 11f) {
            val intent = android.content.Intent(this, MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        }
        root.addView(tools)

        when (page) {
            PAGE_LETTERS -> {
                val rows = if (english) listOf(
                    "Q W E R T Y U I O P", "A S D F G H J K L", "Z X C V B N M"
                ) else listOf(
                    "ض ص ث ق ف غ ع ه خ ح", "ش س ی ب ل ا ت ن م", "ظ ط ز ر ذ د ئ"
                )
                rows.forEachIndexed { index, line ->
                    val r = row()
                    line.split(" ").forEach { ch -> key(r, ch, action = { commit(ch) }) }
                    if (index == 2) key(r, if (english) "?" else "؟", .7f) { commit(if (english) "?" else "؟") }
                    root.addView(r)
                }
            }
            PAGE_NUMBERS -> {
                addRow(listOf("1","2","3","4","5","6","7","8","9","0").map { Triple(it, 1f) { commit(it) } })
                addRow(listOf("@","#","$","%","&","-","+","(",")","/").map { Triple(it, 1f) { commit(it) } })
                addRow(listOf("*","\"", "'", ":", ";", "!", "?", "=", "_", "\\").map { Triple(it, 1f) { commit(it) } })
            }
            PAGE_SYMBOLS -> {
                val symbolRows = listOf(
                    "~ ` | • √ π ÷ × ¶ Δ", "£ ¢ € ¥ ^ ° = { } \\",
                    "© ® ™ ✓ [ ] < > ؟ !"
                )
                symbolRows.forEach { line ->
                    val r = row()
                    line.split(" ").forEach { ch -> key(r, ch, action = { commit(ch) }) }
                    root.addView(r)
                }
            }
            PAGE_EMOJI -> {
                val emojis = "😀 😃 😄 😁 😂 🥰 😍 😘 😊 😉 🙂 🙃 😎 🤔 😴 😭 😡 👍 👎 👏 🙏 💪 ❤️ 🧡 💛 💚 💙 💜 🤍 🖤 💔 💯 🔥 ⭐ 🌙 ☀️ 🌈 ☔ ⚽ 🏀 🎾 🎮 🎵 🎉 🎁 🚗 ✈️ 🚀 🏠 🐱 🐶 🐼 🦁 🐸 🐦 🐟 🌹 🌷 🌳 🍎 🍊 🍕 🍔 🍰 ☕ 🥛".split(" ")
                emojis.chunked(8).forEach { chunk ->
                    val r = row()
                    chunk.forEach { emoji -> key(r, emoji, size = 20f) { commit(emoji) } }
                    repeat(8 - chunk.size) { key(r, "", action = {}) }
                    root.addView(r)
                }
            }
            PAGE_ARABIC -> {
                val marks = "َ ِ ُ ّ ْ ً ٍ ٌ أ إ آ ؤ ئ ة"
                marks.split(" ").chunked(7).forEach { chunk ->
                    val r = row()
                    chunk.forEach { mark -> key(r, mark, size = 17f) { commit(mark) } }
                    root.addView(r)
                }
            }
        }

        val bottom = row()
        key(bottom, if (english) "EN" else "فا", .72f, blue, 13f) {
            english = !english
            page = PAGE_LETTERS
            refreshKeyboard()
        }
        key(bottom, "۱۲۳", .72f, brown, 13f) { page = if (page == PAGE_NUMBERS) PAGE_LETTERS else PAGE_NUMBERS; refreshKeyboard() }
        key(bottom, "#+=", .72f, brown, 12f) { page = if (page == PAGE_SYMBOLS) PAGE_LETTERS else PAGE_SYMBOLS; refreshKeyboard() }
        key(bottom, "😀", .72f, cream, 18f) { page = if (page == PAGE_EMOJI) PAGE_LETTERS else PAGE_EMOJI; refreshKeyboard() }
        key(bottom, "عربی", .72f, cream, 11f) { page = if (page == PAGE_ARABIC) PAGE_LETTERS else PAGE_ARABIC; refreshKeyboard() }
        key(bottom, "فاصله", 2.2f, cream, 13f) { commit(" ") }
        key(bottom, "⌫", .9f, red, 18f, action = { deleteOne() }, longAction = { deleteWord() })
        key(bottom, "Enter", 1.05f, blue, 12f) { sendEnter() }
        root.addView(bottom)
        return root
    }

    private fun refreshKeyboard() { setInputView(buildKeyboard()) }
    private fun commit(s: String) { currentInputConnection?.commitText(s, 1) }
    private fun deleteOne() { currentInputConnection?.deleteSurroundingText(1, 0) }
    private fun deleteWord() { currentInputConnection?.deleteSurroundingText(30, 0) }

    private fun editAction(actionId: Int, fallbackKey: Int) {
        val ic = currentInputConnection ?: return
        if (!ic.performContextMenuAction(actionId)) sendShortcut(fallbackKey)
    }

    private fun sendShortcut(code: Int) {
        val ic = currentInputConnection ?: return
        ic.sendKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_CTRL_LEFT))
        ic.sendKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
        ic.sendKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
        ic.sendKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_CTRL_LEFT))
    }

    private fun sendEnter() {
        val ic = currentInputConnection ?: return
        ic.sendKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_ENTER))
        ic.sendKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_ENTER))
    }

    private fun moveCursor(direction: String) {
        val code = when (direction) {
            "←" -> android.view.KeyEvent.KEYCODE_DPAD_LEFT
            "→" -> android.view.KeyEvent.KEYCODE_DPAD_RIGHT
            "↑" -> android.view.KeyEvent.KEYCODE_DPAD_UP
            else -> android.view.KeyEvent.KEYCODE_DPAD_DOWN
        }
        val ic = currentInputConnection ?: return
        ic.sendKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
        ic.sendKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
    }

    private fun repeatArrow(direction: String) {
        stopRepeat()
        val task = object : Runnable {
            override fun run() { moveCursor(direction); handler.postDelayed(this, 90) }
        }
        repeatTask = task
        handler.postDelayed(task, 250)
    }

    private fun stopRepeat() {
        repeatTask?.let { handler.removeCallbacks(it) }
        repeatTask = null
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        stopRepeat()
        super.onFinishInputView(finishingInput)
    }
}
