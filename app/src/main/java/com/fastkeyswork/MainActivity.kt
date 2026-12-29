package com.fastkeyswork

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.content.Intent
import android.provider.Settings
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.graphics.Color
import android.widget.*

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("keyboard_settings", MODE_PRIVATE) }
    private val sections = linkedMapOf(
        "حروف فارسی و انگلیسی" to "letters",
        "اعداد" to "numbers",
        "علائم و نشانه‌ها" to "symbols",
        "ایموجی‌ها" to "emoji",
        "نوار ابزار" to "tools",
        "پیشنهاد کلمات" to "suggestions"
    )
    private val palette = intArrayOf(
        Color.rgb(255,244,185), Color.rgb(157,215,255), Color.rgb(183,132,79),
        Color.rgb(255,145,155), Color.rgb(220,210,255), Color.rgb(210,240,210),
        Color.WHITE, Color.LTGRAY, Color.DKGRAY, Color.BLACK
    )
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 24, 22, 24)
            setBackgroundColor(0xFFFFF8D9.toInt())
        }
        root.addView(TextView(this).apply {
            text = "FastKeysWork"; textSize = 28f; setTextColor(0xFF102B65.toInt()); gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "کیبورد فارسی و انگلیسی"; textSize = 18f
            setTextColor(0xFF102B65.toInt()); gravity = Gravity.CENTER
        })
        root.addView(actionButton("فعال‌سازی کیبورد") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        root.addView(actionButton("انتخاب FastKeysWork") {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        })
        addSlider(root, "اندازه متن", "textSize", 10, 60, 35, "dp")
        addSlider(root, "اندازه کیبورد", "keyboardScale", 10, 100, 100, "%")
        root.addView(actionButton("ماشین حساب ساده") { showCalculator() })

        val appearanceContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = android.view.View.GONE
        }
        val appearanceToggle = toggleButton("⚙ تنظیمات نوارها و بخش‌ها  ▾") { button ->
            val opening = appearanceContainer.visibility != android.view.View.VISIBLE
            appearanceContainer.visibility = if (opening) android.view.View.VISIBLE else android.view.View.GONE
            button.text = if (opening) "⚙ تنظیمات نوارها و بخش‌ها  ▴" else "⚙ تنظیمات نوارها و بخش‌ها  ▾"
        }
        root.addView(appearanceToggle)
        appearanceContainer.addView(TextView(this).apply {
            text = "🎨 ظاهر و اندازه بخش‌ها"; textSize = 22f; gravity = Gravity.CENTER
            setTextColor(0xFF102B65.toInt()); setPadding(0, 18, 0, 8)
        })
        appearanceContainer.addView(TextView(this).apply {
            text = "برای مشاهده یا تغییر تنظیمات هر بخش، عنوان همان بخش را باز کنید. تغییرات پس از بازسازی کیبورد اعمال می‌شوند."
            textSize = 14f; setTextColor(0xFF102B65.toInt())
        })
        sections.forEach { (title, id) ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(10, 8, 10, 8)
                setBackgroundColor(Color.WHITE)
            }
            val controls = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = android.view.View.GONE
            }
            val sectionToggle = toggleButton("＋  $title") { button ->
                val opening = controls.visibility != android.view.View.VISIBLE
                controls.visibility = if (opening) android.view.View.VISIBLE else android.view.View.GONE
                button.text = if (opening) "−  $title" else "＋  $title"
            }
            card.addView(sectionToggle)
            controls.addView(actionButton("انتخاب رنگ کلیدها") { chooseColor(id, "bg") })
            controls.addView(actionButton("انتخاب رنگ نوشته‌ها") { chooseColor(id, "text") })
            addSlider(controls, "ارتفاع کلیدها", "appearance_${id}_height", 60, 150, 100, "%")
            addSlider(controls, "اندازه نوشته‌ها", "appearance_${id}_textSize", 8, 40, 20, "sp")
            controls.addView(actionButton("بازنشانی تنظیمات $title") {
                prefs.edit().remove("appearance_${id}_bg").remove("appearance_${id}_text")
                    .remove("appearance_${id}_height").remove("appearance_${id}_textSize").apply()
                Toast.makeText(this, "تنظیمات $title بازنشانی شد", Toast.LENGTH_SHORT).show()
            })
            card.addView(controls)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(0, 6, 0, 6); appearanceContainer.addView(card, lp)
        }
        root.addView(appearanceContainer)
        root.addView(actionButton("بازسازی کیبورد") {
            Toast.makeText(this, "تنظیمات ذخیره شد؛ کیبورد را یک‌بار ببندید و دوباره باز کنید.", Toast.LENGTH_LONG).show()
        })
        root.addView(TextView(this).apply {
            text = "تنظیمات روی همین دستگاه ذخیره می‌شوند."; textSize = 14f
            setTextColor(0xFF102B65.toInt()); setPadding(0, 18, 0, 0)
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }
    private fun chooseColor(section: String, type: String) {
        val labels = arrayOf("کرم", "آبی", "قهوه‌ای", "صورتی", "بنفش", "سبز", "سفید", "خاکستری روشن", "خاکستری تیره", "مشکی")
        AlertDialog.Builder(this).setTitle("انتخاب رنگ")
            .setItems(labels) { _, which ->
                prefs.edit().putInt("appearance_${section}_${type}", palette[which]).apply()
                Toast.makeText(this, "رنگ ذخیره شد", Toast.LENGTH_SHORT).show()
            }.setNegativeButton("انصراف", null).show()
    }
    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label; setOnClickListener { action() }
    }
    private fun toggleButton(label: String, action: (Button) -> Unit) = Button(this).apply {
        text = label; setOnClickListener { action(this) }
    }
    private fun addSlider(root: LinearLayout, label: String, key: String, min: Int, max: Int, fallback: Int, unit: String) {
        val value = TextView(this).apply {
            text = "$label: ${prefs.getInt(key, fallback)}$unit"; textSize = 16f
            setTextColor(0xFF102B65.toInt()); setPadding(0, 12, 0, 2)
        }
        root.addView(value)
        val seek = SeekBar(this).apply {
            this.max = max - min
            progress = (prefs.getInt(key, fallback) - min).coerceIn(0, max - min)
        }
        root.addView(seek)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = progress + min
                value.text = "$label: $v$unit"
                prefs.edit().putInt(key, v).apply()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }
    private fun showCalculator() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 12, 16, 12) }
        val display = EditText(this).apply {
            textSize = 26f; gravity = Gravity.END or Gravity.CENTER_VERTICAL; setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT; hint = "مثلاً 125 + 35 × 2"; isFocusable = false
        }
        panel.addView(display, LinearLayout.LayoutParams(-1, dpCalc(64)))
        val rows = listOf(listOf("7", "8", "9", "÷"), listOf("4", "5", "6", "×"), listOf("1", "2", "3", "−"), listOf("0", ".", "⌫", "+"), listOf("C", "="))
        rows.forEach { row ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.forEach { key ->
                val button = Button(this).apply {
                    text = key; textSize = 19f
                    setOnClickListener {
                        when (key) {
                            "C" -> display.setText("")
                            "⌫" -> if (display.text.isNotEmpty()) display.setText(display.text.dropLast(1))
                            "=" -> try {
                                val result = CalculatorParser(display.text.toString()).evaluate()
                                display.setText(if (result.isFinite()) result.toString().removeSuffix(".0") else "خطا")
                            } catch (_: Exception) { display.setText("خطا") }
                            else -> if (display.text.toString() != "خطا") display.append(key)
                        }
                    }
                }
                line.addView(button, LinearLayout.LayoutParams(0, dpCalc(54), 1f).apply { setMargins(2, 2, 2, 2) })
            }
            panel.addView(line)
        }
        AlertDialog.Builder(this).setTitle("ماشین حساب ساده").setView(panel).setNegativeButton("بستن", null).show()
    }

    private fun dpCalc(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private class CalculatorParser(private val source: String) {
        private val input = source.replace("×", "*").replace("÷", "/").replace("−", "-").replace(" ", "")
        private var pos = 0
        fun evaluate(): Double {
            require(input.isNotEmpty())
            val value = expression()
            require(pos == input.length)
            return value
        }
        private fun expression(): Double {
            var value = term()
            while (pos < input.length && (input[pos] == '+' || input[pos] == '-')) {
                val op = input[pos++]; val rhs = term()
                value = if (op == '+') value + rhs else value - rhs
            }
            return value
        }
        private fun term(): Double {
            var value = factor()
            while (pos < input.length && (input[pos] == '*' || input[pos] == '/')) {
                val op = input[pos++]; val rhs = factor()
                if (op == '/') require(rhs != 0.0)
                value = if (op == '*') value * rhs else value / rhs
            }
            return value
        }
        private fun factor(): Double {
            if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) {
                val negative = input[pos++] == '-'; val value = factor()
                return if (negative) -value else value
            }
            if (pos < input.length && input[pos] == '(') {
                pos++; val value = expression()
                require(pos < input.length && input[pos] == ')'); pos++
                return value
            }
            val start = pos
            while (pos < input.length && (input[pos].isDigit() || input[pos] == '.')) pos++
            require(pos > start)
            return input.substring(start, pos).toDouble()
        }
    }

}
