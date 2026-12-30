package com.fastkeyswork

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class RowFourTextsActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("keyboard_settings", MODE_PRIVATE) }
    private lateinit var editor: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.attributes = window.attributes.apply { dimAmount = 0.22f }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(248, 250, 255))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.rgb(125, 150, 190))
            }
        }
        root.addView(TextView(this).apply {
            text = "مدیریت متن‌های ردیف چهارم"
            setTextColor(Color.rgb(16, 43, 101))
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, dp(7))
        })
        root.addView(TextView(this).apply {
            text = "هر متن را با یکی از دو جفت جداکننده وارد کنید:\nبگذار متن دیدن    یا    << متن >>"
            setTextColor(Color.DKGRAY)
            textSize = 13f
            setPadding(0, 0, 0, dp(7))
        })
        editor = EditText(this).apply {
            setText(readTexts().joinToString("\n") { "بگذار $it دیدن" })
            hint = "بگذار متن اول دیدن\n<< متن دوم >>"
            minLines = 4
            maxLines = 10
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            textDirection = android.view.View.TEXT_DIRECTION_FIRST_STRONG
            setPadding(dp(10), dp(9), dp(10), dp(9))
            setTextColor(Color.rgb(25, 35, 55))
            setBackground(android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(6).toFloat()
                setStroke(dp(1), Color.rgb(185, 195, 210))
            })
        }
        root.addView(editor, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(150)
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
            }, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                setMargins(dp(3), dp(7), dp(3), 0)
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
            if (editor.text.isNotBlank() && parsed.isEmpty()) {
                Toast.makeText(
                    this,
                    "متن‌ها را با «بگذار ... دیدن» یا «<< ... >>» مشخص کنید.",
                    Toast.LENGTH_LONG
                ).show()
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

        // Keep the editor panel compact at the top; the IME can resize the
        // available area instead of being covered by a full-screen window.
        window.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        window.setLayout(
            (resources.displayMetrics.widthPixels - dp(20)).coerceAtLeast(dp(260)),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        editor.requestFocus()
        editor.postDelayed({
            editor.requestFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .showSoftInput(editor, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }, 180)
    }

    private fun readTexts(): List<String> = try {
        val array = org.json.JSONArray(prefs.getString("userRowFourTextsV1Json", "[]") ?: "[]")
        (0 until array.length()).mapNotNull { array.optString(it).trim().takeIf(String::isNotEmpty) }
    } catch (_: Exception) { emptyList() }

    // Two supported delimiter pairs: «بگذار ... دیدن» and «<< ... >>».
    // Results from both formats are collected in the order they appear.
    private fun parseTexts(raw: String): List<String> {
        val pattern = Regex(
            "بگذار\\s*(.*?)\\s*دیدن|<<\\s*(.*?)\\s*>>",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )
        return pattern.findAll(raw)
            .mapNotNull { match ->
                (match.groups[1]?.value ?: match.groups[2]?.value)
                    ?.trim()?.takeIf { it.isNotEmpty() }
            }
            .distinctBy {
                it.replace(Regex("\\s+"), " ").trim()
                    .replace('ي', 'ی').replace('ك', 'ک').lowercase()
            }
            .toList()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
