package com.fastkeyswork

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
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

        // Use a normal, full-screen Activity rather than a floating Dialog.
        // Dialog windows can remain above the IME and intercept touches intended
        // for the editor, making its EditText appear unresponsive on some devices.
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        window.setBackgroundDrawableResource(android.R.color.white)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.rgb(248, 250, 255))
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.rgb(248, 250, 255))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.rgb(125, 150, 190))
            }
        }
        card.addView(TextView(this).apply {
            text = "مدیریت متن‌های ردیف چهارم"
            setTextColor(Color.rgb(16, 43, 101))
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, dp(7))
        })
        card.addView(TextView(this).apply {
            text = "هر متن مستقل را بین دو علامت « » قرار دهید.\nبرای چند متن، هرکدام را جداگانه بنویسید؛ مانند: «متن اول» «متن دوم»"
            setTextColor(Color.DKGRAY)
            textSize = 13f
            setPadding(0, 0, 0, dp(7))
        })

        editor = EditText(this).apply {
            setText(readTexts().joinToString("\n") { "«$it»" })
            hint = "«متن اول»\n«متن دوم»"
            minLines = 4
            maxLines = 10
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            isLongClickable = true
            setPadding(dp(10), dp(9), dp(10), dp(9))
            setTextColor(Color.rgb(25, 35, 55))
            setBackground(android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(6).toFloat()
                setStroke(dp(1), Color.rgb(105, 135, 185))
            })
        }
        card.addView(editor, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(160)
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
                    "هر متن را بین دو علامت « » قرار دهید؛ مانند «متن نمونه».",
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
        card.addView(buttons)
        page.addView(card, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        // ScrollView lets the form remain usable on short screens while the
        // system resizes the Activity above the visible keyboard.
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = true
            addView(page, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        setContentView(scroll)
        window.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

        editor.requestFocus()
        editor.post {
            editor.requestFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .showSoftInput(editor, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun readTexts(): List<String> = try {
        val array = org.json.JSONArray(prefs.getString("userRowFourTextsV1Json", "[]") ?: "[]")
        (0 until array.length()).mapNotNull { array.optString(it).trim().takeIf(String::isNotEmpty) }
    } catch (_: Exception) { emptyList() }

    // Each phrase enclosed in Persian guillemets «...» becomes one
    // independent suggestion chip in row four. Legacy delimiters remain
    // supported so previously entered data is not lost.
    private fun parseTexts(raw: String): List<String> {
        val pattern = Regex(
            "«\\s*(.*?)\\s*»|بگذار\\s*(.*?)\\s*دیدن|<<\\s*(.*?)\\s*>>",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )
        return pattern.findAll(raw)
            .mapNotNull { match ->
                (match.groups[1]?.value
                    ?: match.groups[2]?.value
                    ?: match.groups[3]?.value)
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
