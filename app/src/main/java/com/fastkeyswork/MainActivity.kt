package com.fastkeyswork

import android.app.Activity
import android.os.Bundle
import android.content.Intent
import android.provider.Settings
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.*
import android.text.InputType

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("keyboard_settings", MODE_PRIVATE) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 24, 22, 24)
            setBackgroundColor(0xFFFFF8D9.toInt())
        }
        val title = TextView(this).apply {
            text = "FastKeysWork"
            textSize = 28f; setTextColor(0xFF102B65.toInt()); gravity = Gravity.CENTER
        }
        root.addView(title)
        val desc = TextView(this).apply {
            text = "کیبورد فارسی و انگلیسی"; textSize = 18f
            setTextColor(0xFF102B65.toInt()); gravity = Gravity.CENTER
        }
        root.addView(desc)
        root.addView(actionButton("فعال‌سازی کیبورد") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        root.addView(actionButton("انتخاب FastKeysWork") {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        })
        addSlider(root, "اندازه متن", "textSize", 10, 60, 35)
        addSlider(root, "اندازه کیبورد", "keyboardScale", 10, 100, 100)

        root.addView(TextView(this).apply {
            text = "تنظیمات روی همین دستگاه ذخیره می‌شوند."
            textSize = 14f; setTextColor(0xFF102B65.toInt()); setPadding(0, 18, 0, 0)
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }
    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label; setOnClickListener { action() }
    }
    private fun addSlider(root: LinearLayout, label: String, key: String, min: Int, max: Int, fallback: Int) {
        root.addView(TextView(this).apply {
            text = "$label: ${prefs.getInt(key, fallback)}"
            textSize = 17f; setTextColor(0xFF102B65.toInt()); setPadding(0, 18, 0, 4)
        })
        val value = root.getChildAt(root.childCount - 1) as TextView
        val seek = SeekBar(this).apply {
            this.max = max - min
            progress = (prefs.getInt(key, fallback) - min).coerceIn(0, max - min)
        }
        root.addView(seek)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = progress + min
                value.text = "$label: $v${if (key == "keyboardScale") "%" else "dp"}"
                prefs.edit().putInt(key, v).apply()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }
}
