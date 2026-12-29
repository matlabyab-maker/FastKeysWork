package com.fastkeyswork

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class RowFourTextsActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("keyboard_settings", MODE_PRIVATE) }
    private lateinit var editor: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Use a compact, non-fullscreen dialog window above the IME. This keeps
        // the keyboard visible and prevents the editor panel from covering it.
        window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.attributes = window.attributes.apply { dimAmount = 0.28f }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackground(
                android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.rgb(248, 250, 255))
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Color.rgb(145, 165, 200))
                }
            )
        }
        root.addView(TextView(this).apply {
            text = "متن‌های پیشنهادی ردیف چهارم"
            setTextColor(Color.rgb(16, 43, 101))
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(10))
        })
        root.addView(TextView(this).apply {
            text = "هر متن مستقل را داخل « » قرار دهید. می‌توانید چند متن را پشت سر هم وارد کنید."
            setTextColor(Color.DKGRAY)
            textSize = 14f
            setPadding(0, 0, 0, dp(8))
        })
        editor = EditText(this).apply {
            setText(readTexts().joinToString(" ") { "«$it»" })
            hint = "نمونه: «متن اول» «متن دوم»"
            minLines = 5
            maxLines = 12
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            textDirection = android.view.View.TEXT_DIRECTION_FIRST_STRONG
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(Color.WHITE)
        }
        root.addView(editor, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(168)
        ))
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun addButton(label: String, color: Int, action: () -> Unit) {
            buttons.addView(Button(this).apply {
                text = label
                isAllCaps = false
                setTextColor(Color.WHITE)
                setBackgroundColor(color)
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                setMargins(dp(3), dp(8), dp(3), 0)
            })
        }
        addButton("انصراف", Color.GRAY) { finish() }
        addButton("پاک‌کردن همه", Color.rgb(170, 65, 65)) {
            prefs.edit().putString("userRowFourTextsV1Json", "[]").apply()
            Toast.makeText(this, "متن‌های ردیف چهارم پاک شدند.", Toast.LENGTH_SHORT).show()
            finish()
        }
        addButton("ثبت", Color.rgb(35, 115, 75)) {
            val parsed = parseTexts(editor.text.toString())
            val raw = editor.text.toString()
            if (raw.isNotBlank() && parsed.isEmpty()) {
                Toast.makeText(this, "متن‌ها را داخل علامت‌های « » قرار دهید.", Toast.LENGTH_SHORT).show()
            } else {
                val array = org.json.JSONArray()
                parsed.forEach { array.put(it) }
                prefs.edit().putString("userRowFourTextsV1Json", array.toString()).apply()
                Toast.makeText(this, "متن‌ها ذخیره شدند.", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
        root.addView(buttons)
        setContentView(root)

        // Keep the panel at the top of the available screen area. The IME
        // remains below it instead of being hidden behind a full-screen panel.
        window.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        window.setLayout(
            (resources.displayMetrics.widthPixels - dp(24)).coerceAtLeast(dp(260)),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        editor.requestFocus()
        editor.postDelayed({
            editor.requestFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .showSoftInput(editor, android.view.inputmethod.InputMethodManager.SHOW_FORCED)
        }, 120)
    }

    private fun readTexts(): List<String> = try {
        val array = org.json.JSONArray(prefs.getString("userRowFourTextsV1Json", "[]") ?: "[]")
        (0 until array.length()).mapNotNull { array.optString(it).trim().takeIf(String::isNotEmpty) }
    } catch (_: Exception) { emptyList() }

    private fun parseTexts(raw: String): List<String> =
        Regex("«(.*?)»", setOf(RegexOption.DOT_MATCHES_ALL))
            .findAll(raw)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.replace(Regex("\\s+"), " ").trim().replace('ي', 'ی').replace('ك', 'ک').lowercase() }
            .toList()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
