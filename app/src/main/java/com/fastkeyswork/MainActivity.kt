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
            text = "هوش مصنوعی مشترک Cloudflare"
            textSize = 20f; setTextColor(0xFF102B65.toInt()); setPadding(0, 24, 0, 6)
        })
        val endpointInput = EditText(this).apply {
            hint = "آدرس Worker (پس از Deploy وارد کنید)"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(prefs.getString("aiEndpoint", "") ?: "")
        }
        root.addView(endpointInput)
        root.addView(actionButton("ذخیره آدرس هوش مصنوعی") {
            val endpoint = endpointInput.text.toString().trim().trimEnd('/')
            if (endpoint.isNotBlank() && !endpoint.startsWith("https://")) {
                Toast.makeText(this, "آدرس باید با https:// شروع شود", Toast.LENGTH_LONG).show()
            } else {
                prefs.edit().putString("aiEndpoint", endpoint).apply()
                Toast.makeText(this, "آدرس ذخیره شد", Toast.LENGTH_SHORT).show()
            }
        })
        val aiEnabled = CheckBox(this).apply {
            text = "فعال‌کردن پیشنهادهای هوشمند آنلاین"
            setTextColor(0xFF102B65.toInt())
            isChecked = prefs.getBoolean("aiSuggestionsEnabled", false)
            setOnCheckedChangeListener { _, checked ->
                val endpoint = prefs.getString("aiEndpoint", "") ?: ""
                if (checked && endpoint.isBlank()) {
                    isChecked = false
                    Toast.makeText(this@MainActivity, "ابتدا آدرس Worker را ذخیره کنید", Toast.LENGTH_LONG).show()
                } else prefs.edit().putBoolean("aiSuggestionsEnabled", checked).apply()
            }
        }
        root.addView(aiEnabled)
        root.addView(actionButton("آزمایش اتصال هوش مصنوعی") {
            val endpoint = (prefs.getString("aiEndpoint", "") ?: "").trim()
            if (endpoint.isBlank()) {
                Toast.makeText(this, "ابتدا آدرس Worker را ذخیره کنید", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(this, "در حال آزمایش اتصال...", Toast.LENGTH_SHORT).show()
                FastKeysAiClient.requestSuggestions(endpoint, "لطفاً این پروژه را") { result ->
                    result.onSuccess { items ->
                        Toast.makeText(this, "اتصال موفق؛ ${items.size} پیشنهاد دریافت شد", Toast.LENGTH_LONG).show()
                    }.onFailure { error ->
                        Toast.makeText(this, "آزمایش ناموفق: ${error.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        })
        root.addView(TextView(this).apply {
            text = "این نسخه هیچ کلید محرمانه‌ای داخل APK ندارد. هنگام فعال‌بودن AI، حداکثر ۲۴۰ نویسه آخر متن جاری برای Cloudflare ارسال می‌شود؛ اطلاعات حساس تایپ نکنید. تا زمان ثبت آدرس Worker، هوش مصنوعی خاموش است و پیشنهادهای محلی کار می‌کنند. مصرف فقط از سهمیه رایگان حساب Cloudflare است؛ پلن پولی را فعال نکنید."
            textSize = 13f; setTextColor(0xFF102B65.toInt()); setPadding(0, 12, 0, 0)
        })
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
