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

        root.addView(TextView(this).apply {
            text = "🎨 ظاهر و اندازه بخش‌ها"; textSize = 22f; gravity = Gravity.CENTER
            setTextColor(0xFF102B65.toInt()); setPadding(0, 26, 0, 10)
        })
        root.addView(TextView(this).apply {
            text = "برای هر بخش، رنگ کلیدها، رنگ نوشته و ارتفاع را جداگانه تنظیم کنید. تغییرات پس از بازسازی کیبورد اعمال می‌شوند."
            textSize = 14f; setTextColor(0xFF102B65.toInt())
        })
        sections.forEach { (title, id) ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(12, 10, 12, 10)
                setBackgroundColor(Color.WHITE)
            }
            card.addView(TextView(this).apply { text = title; textSize = 18f; setTextColor(0xFF102B65.toInt()) })
            card.addView(actionButton("انتخاب رنگ کلیدها") { chooseColor(id, "bg") })
            card.addView(actionButton("انتخاب رنگ نوشته‌ها") { chooseColor(id, "text") })
            addSlider(card, "ارتفاع کلیدها", "appearance_${id}_height", 60, 150, 100, "%")
            addSlider(card, "اندازه نوشته‌ها", "appearance_${id}_textSize", 8, 40, 20, "sp")
            card.addView(actionButton("بازگردانی رنگ و اندازه این بخش") {
                prefs.edit().remove("appearance_${id}_bg").remove("appearance_${id}_text")
                    .remove("appearance_${id}_height").remove("appearance_${id}_textSize").apply()
                Toast.makeText(this, "تنظیمات این بخش بازنشانی شد", Toast.LENGTH_SHORT).show()
            })
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(0, 10, 0, 10); root.addView(card, lp)
        }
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
}
