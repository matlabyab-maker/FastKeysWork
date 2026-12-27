package com.bte.editor

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.database.Cursor
import android.graphics.Color
import android.graphics.Typeface
import android.text.Spannable
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.SeekBar
import android.widget.CheckBox
import android.view.Gravity
import android.text.InputType
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

class MainActivity : Activity() {
    private lateinit var editor: EditText
    private lateinit var fileInfo: TextView
    private lateinit var statusText: TextView
    private lateinit var deleteButton: Button
    private lateinit var statsText: TextView
    private lateinit var lineNumbers: TextView
    private lateinit var scrollHandle: android.view.View
    private var draggingScrollHandle = false
    private var persianKeyboard = true
    private var shifted = false
    private lateinit var internalKeyboard: ViewGroup
    private var currentUri: Uri? = null
    private var deleteMode = false
    private val history = mutableListOf("")
    private var historyIndex = 0
    private var changingHistory = false
    private var lastQuery = ""
    private var selectionAnchor: Int? = null
    private val preferences by lazy { getSharedPreferences("bte_editor_settings", MODE_PRIVATE) }
    private var syntaxColorsEnabled = true
    private var projectTreeUri: Uri? = null
    private val projectFolderStack = mutableListOf<Uri>()
    private var currentZipUri: Uri? = null
    private var currentZipEntryName: String? = null
    private var currentZipDisplayName: String? = null
    private var zipEntryDirty = false

    companion object {
        private const val REQUEST_OPEN = 1001
        private const val REQUEST_SAVE_AS = 1002
        private const val REQUEST_PROJECT_TREE = 1003
        private const val MAX_HISTORY = 100
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        // The editor must never summon Android's IME while BTE's own keyboard is enabled.
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        editor = findViewById(R.id.editor)
        fileInfo = findViewById(R.id.fileInfo)
        statusText = findViewById(R.id.statusText)
        deleteButton = findViewById(R.id.deleteLineButton)
        statsText = findViewById(R.id.statsText)
        lineNumbers = findViewById(R.id.lineNumbers)
        scrollHandle = findViewById(R.id.scrollHandle)
        internalKeyboard = findViewById(R.id.internalKeyboard)
        persianKeyboard = preferences.getBoolean("keyboard_persian", true)
        setupInternalKeyboard()
        internalKeyboard.visibility = if (preferences.getBoolean("internal_keyboard", true)) android.view.View.VISIBLE else android.view.View.GONE
        if (internalKeyboard.visibility == android.view.View.VISIBLE) suppressSystemKeyboard()
        handleIncomingIntent(intent)

        findViewById<Button>(R.id.projectButton).setOnClickListener { showProjectMenu() }
        projectTreeUri = preferences.getString("project_tree_uri", null)?.let { Uri.parse(it) }
        findViewById<Button>(R.id.saveButton).setOnClickListener { saveCurrentOrCreate() }
        findViewById<Button>(R.id.undoButton).setOnClickListener { undo() }
        findViewById<Button>(R.id.redoButton).setOnClickListener { redo() }
        findViewById<Button>(R.id.findButton).setOnClickListener { showFindDialog() }
        findViewById<Button>(R.id.replaceButton).setOnClickListener { showReplaceDialog() }
        findViewById<Button>(R.id.goToLineButton).setOnClickListener { showGoToLineDialog() }
        findViewById<Button>(R.id.settingsButton).setOnClickListener { showSettingsDialog() }
        findViewById<Button>(R.id.textSizeButton).setOnClickListener { showTextSizeDialog() }
        syntaxColorsEnabled = preferences.getBoolean("syntax_colors", true)
        applySavedEditorSettings()

        editor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (changingHistory) return
                val value = s?.toString() ?: return
                if (history.getOrNull(historyIndex) == value) return
                while (history.lastIndex > historyIndex) history.removeAt(history.lastIndex)
                history.add(value)
                if (history.size > MAX_HISTORY) history.removeAt(0)
                historyIndex = history.lastIndex
                statusText.text = if (currentZipUri != null) "ZIP entry modified — Save writes changes into the archive" else "Modified"
                if (currentZipUri != null) zipEntryDirty = true
                if (syntaxColorsEnabled) applySyntaxColors()
                updateStatistics()
                updateLineNumbers()
            }
        })

        deleteButton.setOnClickListener {
            deleteMode = !deleteMode
            updateDeleteButton()
            statusText.text = if (deleteMode) "Delete mode ON — touch a line to delete it" else "Ready"
        }
        editor.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            lineNumbers.scrollTo(0, scrollY)
            updateScrollHandle()
        }
        scrollHandle.setOnTouchListener { view, event ->
            val frame = findViewById<android.view.View>(R.id.editorFrame)
            val maxScroll = ((editor.layout?.height ?: 0) - editor.height).coerceAtLeast(1)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { draggingScrollHandle = true; true }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    val range = (frame.height - view.height).coerceAtLeast(1)
                    val location = IntArray(2)
                    frame.getLocationOnScreen(location)
                    val top = (event.rawY - location[1] - view.height / 2f).coerceIn(0f, range.toFloat())
                    editor.scrollTo(0, ((top / range) * maxScroll).toInt())
                    view.translationY = top
                    if (event.actionMasked == MotionEvent.ACTION_UP) draggingScrollHandle = false
                    true
                }
                MotionEvent.ACTION_CANCEL -> { draggingScrollHandle = false; true }
                else -> true
            }
        }
        editor.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && internalKeyboard.visibility == android.view.View.VISIBLE) suppressSystemKeyboard()
        }
        editor.setOnTouchListener { _, event ->
            if (internalKeyboard.visibility == android.view.View.VISIBLE) suppressSystemKeyboard()
            if (event.actionMasked == MotionEvent.ACTION_UP) editor.post { updateStatistics(); updateLineNumbers() }
            if (deleteMode && event.action == MotionEvent.ACTION_UP) {
                val textLayout = editor.layout
                if (textLayout != null && editor.text.isNotEmpty()) {
                    val y = (event.y + editor.scrollY - editor.totalPaddingTop).toInt().coerceIn(0, textLayout.height.coerceAtLeast(0))
                    deleteLine(textLayout.getLineForVertical(y))
                }
                true
            } else false
        }
        updateStatistics()
        updateLineNumbers()
    }

    private fun suppressSystemKeyboard() {
        try {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.hideSoftInputFromWindow(editor.windowToken, 0)
            editor.showSoftInputOnFocus = false
        } catch (_: Exception) { }
    }

    private fun updateScrollHandle() {
        if (!::editor.isInitialized || !::scrollHandle.isInitialized || draggingScrollHandle) return
        val layout = editor.layout ?: return
        val frame = findViewById<android.view.View>(R.id.editorFrame)
        val content = layout.height.coerceAtLeast(1)
        val viewport = editor.height.coerceAtLeast(1)
        val track = frame.height.coerceAtLeast(1)
        val thumb = (track.toFloat() * viewport / content).toInt().coerceIn((48 * resources.displayMetrics.density).toInt(), track)
        val lp = scrollHandle.layoutParams
        if (lp.height != thumb) { lp.height = thumb; scrollHandle.layoutParams = lp }
        val maxScroll = (content - viewport).coerceAtLeast(1)
        val top = ((track - thumb).toFloat() * editor.scrollY / maxScroll).coerceIn(0f, (track - thumb).toFloat())
        scrollHandle.translationY = top
        scrollHandle.visibility = if (content > viewport) android.view.View.VISIBLE else android.view.View.GONE
    }

    private fun updateLineNumbers() {
        if (!::editor.isInitialized || !::lineNumbers.isInitialized) return
        val count = editor.lineCount.coerceAtLeast(1)
        lineNumbers.text = (1..count).joinToString("\n")
        lineNumbers.textSize = editor.textSize / resources.displayMetrics.scaledDensity
        lineNumbers.typeface = editor.typeface
        lineNumbers.setLineSpacing(0f, 1f)
        lineNumbers.scrollTo(0, editor.scrollY)
        editor.post { updateScrollHandle() }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(incoming: Intent) {
        try {
            when (incoming.action) {
                Intent.ACTION_SEND -> {
                    val shared = incoming.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                    val uri: Uri? = if (android.os.Build.VERSION.SDK_INT >= 33) incoming.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else incoming.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                    if (uri != null) readDocument(uri) else if (shared != null) {
                        currentUri = null; currentZipUri = null; currentZipEntryName = null; currentZipDisplayName = null; zipEntryDirty = false
                        editor.setText(shared); fileInfo.text = "متن دریافتی"; resetHistory(shared)
                    }
                }
                Intent.ACTION_SEND_MULTIPLE -> {
                    val uris: ArrayList<Uri>? = if (android.os.Build.VERSION.SDK_INT >= 33) incoming.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else incoming.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                    val first = uris?.firstOrNull()
                    if (first != null) readDocument(first)
                }
                Intent.ACTION_VIEW -> incoming.data?.let { uri ->
                    try { contentResolver.takePersistableUriPermission(uri, incoming.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)) } catch (_: Exception) { }
                    readDocument(uri)
                }
            }
        } catch (e: Exception) { Toast.makeText(this, "بازکردن محتوای دریافتی ناموفق بود: ${e.message}", Toast.LENGTH_LONG).show() }
    }

    private fun setupInternalKeyboard() {
        editor.showSoftInputOnFocus = false
        val latin = mapOf('Q' to "q", 'W' to "w", 'E' to "e", 'R' to "r", 'T' to "t", 'Y' to "y", 'U' to "u", 'I' to "i", 'O' to "o", 'P' to "p", 'A' to "a", 'S' to "s", 'D' to "d", 'F' to "f", 'G' to "g", 'H' to "h", 'J' to "j", 'K' to "k", 'L' to "l", 'Z' to "z", 'X' to "x", 'C' to "c", 'V' to "v", 'B' to "b", 'N' to "n", 'M' to "m")
        val persian = listOf("ض","ص","ث","ق","ف","غ","ع","ه","خ","ح","ش","س","ی","ب","ل","ا","ت","ن","م","ظ","ط","ز","ر","ذ","د","ئ")
        val keys = "QWERTYUIOPASDFGHJKLZXCVBNM"
        fun bindLetters() {
            keys.forEachIndexed { index, ch ->
                val id = resources.getIdentifier("key$ch", "id", packageName)
                val button = findViewById<Button>(id)
                val value = if (persianKeyboard) persian[index] else latin[ch] ?: ch.toString().lowercase()
                // Keep the active character prominent and show the physical key name beneath it.
                button.text = if (persianKeyboard) "$value\n$ch" else if (shifted) ch.toString() else value
                button.contentDescription = if (persianKeyboard) "$value، کلید $ch" else "کلید $ch، $value"
                button.setOnClickListener { insertAtCursor(if (!persianKeyboard && shifted) value.uppercase() else value) }
            }
        }
        bindLetters()
        findViewById<Button>(R.id.keyLang).apply {
            text = if (persianKeyboard) "FA" else "EN"
            contentDescription = "تغییر زبان فارسی و انگلیسی"
            setOnClickListener {
                persianKeyboard = !persianKeyboard
                preferences.edit().putBoolean("keyboard_persian", persianKeyboard).apply()
                shifted = false
                bindLetters()
                text = if (persianKeyboard) "FA" else "EN"
                statusText.text = if (persianKeyboard) "کیبورد فارسی" else "کیبورد انگلیسی"
            }
        }
        findViewById<Button>(R.id.keyShift).setOnClickListener {
            shifted = !shifted
            bindLetters()
            statusText.text = if (shifted) "Shift روشن" else "Shift خاموش"
        }
        listOf(R.id.keyNum1,R.id.keyNum2,R.id.keyNum3,R.id.keyNum4,R.id.keyNum5,R.id.keyNum6,R.id.keyNum7,R.id.keyNum8,R.id.keyNum9,R.id.keyNum0).forEachIndexed { i, id ->
            findViewById<Button>(id).setOnClickListener { insertAtCursor(listOf("۱","۲","۳","۴","۵","۶","۷","۸","۹","۰")[i]) }
        }
        listOf(R.id.keySym1,R.id.keySym2,R.id.keySym3,R.id.keySym4).forEachIndexed { i, id ->
            findViewById<Button>(id).setOnClickListener { insertAtCursor(listOf("!","؟","@","#")[i]) }
        }
        findViewById<Button>(R.id.keySpace).setOnClickListener { insertAtCursor(" ") }
        findViewById<Button>(R.id.keyComma).setOnClickListener { insertAtCursor("،") }
        findViewById<Button>(R.id.keyPeriod).setOnClickListener { insertAtCursor(".") }
        findViewById<Button>(R.id.keyBackspace).setOnClickListener {
            val a = editor.selectionStart.coerceAtLeast(0); val b = editor.selectionEnd.coerceAtLeast(0)
            if (a != b) editor.text.delete(minOf(a,b), maxOf(a,b)) else if (a > 0) editor.text.delete(a-1,a)
        }
        findViewById<Button>(R.id.keyEnter).setOnClickListener { insertAtCursor("\n") }
        findViewById<Button>(R.id.shareButton).setOnClickListener { shareDocumentText() }
        findViewById<Button>(R.id.calculatorButton).setOnClickListener { showCalculator() }
        findViewById<Button>(R.id.keySelect).setOnClickListener {
            val anchor = selectionAnchor
            if (anchor == null) { selectionAnchor = editor.selectionStart.coerceAtLeast(0); statusText.text = "نقطه شروع انتخاب ثبت شد" }
            else { val e = editor.selectionEnd.coerceAtLeast(0); editor.setSelection(anchor.coerceIn(0, editor.text.length), e.coerceIn(0, editor.text.length)); selectionAnchor = null; updateStatistics() }
        }
    }

    private fun insertAtCursor(value: String) {
        val a = editor.selectionStart.coerceAtLeast(0); val b = editor.selectionEnd.coerceAtLeast(0)
        editor.text.replace(minOf(a,b), maxOf(a,b), value)
        editor.setSelection((minOf(a,b) + value.length).coerceIn(0, editor.text.length))
        editor.requestFocus()
    }

    private fun updateStatistics() {
        if (!::editor.isInitialized || !::statsText.isInitialized) return
        val text = editor.text.toString(); val a = editor.selectionStart.coerceAtLeast(0); val b = editor.selectionEnd.coerceAtLeast(0)
        val selected = text.substring(minOf(a,b).coerceAtMost(text.length), maxOf(a,b).coerceAtMost(text.length))
        val words = text.trim().split(Regex("\\s+")).count { it.isNotBlank() }
        val selectedWords = selected.trim().split(Regex("\\s+")).count { it.isNotBlank() }
        val unselected = text.removeRange(minOf(a,b).coerceAtMost(text.length), maxOf(a,b).coerceAtMost(text.length))
        val unselectedWords = unselected.trim().split(Regex("\\s+")).count { it.isNotBlank() }
        statsText.text = "کل $words کلمه، ${text.length} حرف | انتخاب $selectedWords"
    }

    private fun shareDocumentText() {
        val uri = currentUri
        val send = if (uri != null) Intent(Intent.ACTION_SEND).apply {
            type = contentResolver.getType(uri) ?: "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, editor.text.toString()) }
        startActivity(Intent.createChooser(send, "اشتراک‌گذاری فایل یا متن"))
    }

    private fun showCalculator() {
        val input = EditText(this).apply { hint = "مثلاً 12*(3+4)"; inputType = InputType.TYPE_CLASS_TEXT; setSingleLine(true) }
        AlertDialog.Builder(this).setTitle("ماشین‌حساب ساده").setView(input)
            .setPositiveButton("محاسبه") { _, _ ->
                try { val result = evaluateExpression(input.text.toString()); AlertDialog.Builder(this).setMessage("نتیجه: $result").setPositiveButton("درج در متن") { _, _ -> insertAtCursor(result.toString()) }.setNegativeButton("بستن", null).show() }
                catch (_: Exception) { Toast.makeText(this, "عبارت ریاضی معتبر نیست", Toast.LENGTH_SHORT).show() }
            }.setNegativeButton("لغو", null).show()
    }

    private fun evaluateExpression(expression: String): Double {
        val tokens = Regex("\\d+(?:\\.\\d+)?|[()+*/-]").findAll(expression.replace(" ", "")).map { it.value }.toList()
        require(tokens.joinToString("") == expression.replace(" ", ""))
        val parser = object { var i=0; fun f():Double { val t=tokens.getOrNull(i++)?:error("end"); return when(t){"+"->f();"-"->-f();"("->{val x=e(); require(tokens.getOrNull(i++)==")");x};else->t.toDouble()} }; fun t():Double {var x=f(); while(tokens.getOrNull(i)=="*"||tokens.getOrNull(i)=="/"){val op=tokens[i++];val y=f();x=if(op=="*")x*y else x/y};return x}; fun e():Double {var x=t();while(tokens.getOrNull(i)=="+"||tokens.getOrNull(i)=="-"){val op=tokens[i++];val y=t();x=if(op=="+")x+y else x-y};return x} }
        val value = parser.e(); require(parser.i == tokens.size); return value
    }

    private fun showRowSizeSettings() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24,12,24,4) }
        val seek = SeekBar(this).apply { max = 60; progress = (preferences.getInt("row_height_dp",48)-30).coerceIn(0,60) }
        val label = TextView(this).apply { text = "ارتفاع ردیف‌ها: ${seek.progress+30}dp" }
        seek.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb:SeekBar?, p:Int, from:Boolean) { label.text="ارتفاع ردیف‌ها: ${p+30}dp" }
            override fun onStartTrackingTouch(sb:SeekBar?) {} ; override fun onStopTrackingTouch(sb:SeekBar?) {}
        })
        box.addView(label); box.addView(seek)
        AlertDialog.Builder(this).setTitle("اندازه ردیف‌ها و دکمه‌ها").setView(box)
            .setPositiveButton("ذخیره") { _, _ -> val h=seek.progress+30; preferences.edit().putInt("row_height_dp",h).apply(); listOf(R.id.actionRow1,R.id.actionRow2).forEach { findViewById<android.view.View>(it).layoutParams.height=(h*resources.displayMetrics.density).toInt() } }
            .setNegativeButton("لغو",null).show()
    }

    private fun applySavedEditorSettings() {
        val level = preferences.getInt("text_size_level", 22)
        val size = preferences.getFloat("text_size_sp", 8f + level * 0.32f)
        editor.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        when (preferences.getString("font_family", "monospace")) {
            "sans" -> editor.typeface = Typeface.SANS_SERIF
            "serif" -> editor.typeface = Typeface.SERIF
            else -> editor.typeface = Typeface.MONOSPACE
        }
        findViewById<Button>(R.id.textSizeButton).text = "A↕"
        val rowHeight = (preferences.getInt("row_height_dp", 48) * resources.displayMetrics.density).toInt()
        listOf(R.id.actionRow1, R.id.actionRow2).forEach { findViewById<android.view.View>(it).layoutParams.height = rowHeight }
        if (syntaxColorsEnabled) editor.post { applySyntaxColors() }
    }

    private fun showTextSizeDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24,12,24,4) }
        val current = preferences.getInt("text_size_level", 35)
        val label = TextView(this).apply { text = "اندازه متن: $current / 100" }
        val seek = SeekBar(this).apply { max = 100; progress = current }
        seek.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb:SeekBar?, p:Int, from:Boolean) { label.text="اندازه متن: $p / 100" }
            override fun onStartTrackingTouch(sb:SeekBar?) {} ; override fun onStopTrackingTouch(sb:SeekBar?) {}
        })
        box.addView(label); box.addView(seek)
        AlertDialog.Builder(this).setTitle("اندازه متن").setView(box)
            .setPositiveButton("اعمال") { _, _ -> val level=seek.progress; val size=8f+(level/100f)*32f; preferences.edit().putInt("text_size_level",level).putFloat("text_size_sp",size).apply(); editor.setTextSize(TypedValue.COMPLEX_UNIT_SP,size); statusText.text="اندازه متن: $level/100" }
            .setNegativeButton("لغو",null).show()
    }

    private fun showSettingsDialog() {
        val font = preferences.getString("font_family", "monospace")
        val colorLabel = if (syntaxColorsEnabled) "Syntax colors: ON" else "Syntax colors: OFF"
        val fontLabel = when (font) {
            "sans" -> "Font: Sans serif"
            "serif" -> "Font: Serif"
            else -> "Font: Monospace"
        }
        val options = arrayOf(colorLabel, fontLabel, if (preferences.getBoolean("internal_keyboard", false)) "کیبورد داخلی: روشن" else "کیبورد داخلی: خاموش", "اندازه ردیف‌ها و دکمه‌ها", "ماشین‌حساب", "Reset editor settings")
        AlertDialog.Builder(this)
            .setTitle("Editor settings")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        syntaxColorsEnabled = !syntaxColorsEnabled
                        preferences.edit().putBoolean("syntax_colors", syntaxColorsEnabled).apply()
                        if (syntaxColorsEnabled) applySyntaxColors() else clearSyntaxColors()
                        statusText.text = if (syntaxColorsEnabled) "Syntax colors enabled" else "Syntax colors disabled"
                    }
                    1 -> showFontDialog()
                    2 -> { val show = !preferences.getBoolean("internal_keyboard", true); preferences.edit().putBoolean("internal_keyboard", show).apply(); internalKeyboard.visibility = if (show) android.view.View.VISIBLE else android.view.View.GONE; if (show) suppressSystemKeyboard() }
                    3 -> showRowSizeSettings()
                    4 -> showCalculator()
                    5 -> { preferences.edit().clear().apply(); syntaxColorsEnabled = true; applySavedEditorSettings(); internalKeyboard.visibility = android.view.View.GONE; applySyntaxColors(); statusText.text = "Editor settings reset" }
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showFontDialog() {
        val names = arrayOf("Monospace", "Sans serif", "Serif")
        val keys = arrayOf("monospace", "sans", "serif")
        val current = keys.indexOf(preferences.getString("font_family", "monospace")).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Editor font")
            .setSingleChoiceItems(names, current) { dialog, which ->
                preferences.edit().putString("font_family", keys[which]).apply()
                editor.typeface = when (which) {
                    1 -> Typeface.SANS_SERIF
                    2 -> Typeface.SERIF
                    else -> Typeface.MONOSPACE
                }
                statusText.text = "Font: ${names[which]}"
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun clearSyntaxColors() {
        val editable = editor.text
        editable.getSpans(0, editable.length, ForegroundColorSpan::class.java).forEach {
            editable.removeSpan(it)
        }
    }

    private fun applySyntaxColors() {
        if (!::editor.isInitialized || !syntaxColorsEnabled) return
        val editable = editor.text
        if (editable.isEmpty()) return
        editable.getSpans(0, editable.length, ForegroundColorSpan::class.java).forEach {
            editable.removeSpan(it)
        }
        val source = editable.toString()
        fun paint(pattern: String, color: Int, options: Set<RegexOption> = emptySet()) {
            Regex(pattern, options).findAll(source).forEach { match ->
                if (match.range.first >= 0 && match.range.last < editable.length) {
                    editable.setSpan(ForegroundColorSpan(color), match.range.first, match.range.last + 1,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
        // Apply broad token colors first and comments/strings last so inner words keep their token color.
        paint("\\b(class|object|fun|val|var|if|else|when|for|while|return|import|package|public|private|protected|static|void|int|float|double|boolean|new|const|let|function|def|from|as|try|catch|throw|true|false|null|None|async|await)\\b", Color.rgb(112, 72, 190), setOf(RegexOption.IGNORE_CASE))
        paint("\\b\\d+(?:\\.\\d+)?\\b", Color.rgb(25, 130, 150))
        paint("</?[A-Za-z][^>]*>", Color.rgb(35, 135, 95))
        paint("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'", Color.rgb(190, 90, 35))
        paint("(?i)\\b(proxy|پروکسی)\\b", Color.rgb(220, 70, 70))
        paint("(?i)https?://[^\\s<>\"]+", Color.rgb(20, 125, 190))
        paint("(?i)\\.(txt|pdf|zip|apk|html?|xml|json|kt|java|py|js|css|mhtml|md)\\b", Color.rgb(135, 90, 185))
        paint("(?i)\\b(format|فرمت|قالب|template)\\b", Color.rgb(20, 145, 105))
        paint("(?m)//.*$|(?s)/\\*.*?\\*/|(?m)^\\s*#.*$", Color.rgb(110, 125, 110))
        paint("(?m)^\\s*#{1,6}.*$", Color.rgb(30, 105, 170))
    }


    // Project workspace: Android's Storage Access Framework is used so the user chooses
    // the folder explicitly and BTE does not need broad storage permissions.
    private fun showProjectMenu() {
        val options = if (projectTreeUri == null) {
            arrayOf("Choose project folder", "Open a single file")
        } else {
            arrayOf("Browse current project", "Change project folder", "Open a single file")
        }
        AlertDialog.Builder(this)
            .setTitle("Project workspace")
            .setItems(options) { _, which ->
                when (options[which]) {
                    "Choose project folder", "Change project folder" -> chooseProjectFolder()
                    "Browse current project" -> {
                        val tree = projectTreeUri
                        if (tree != null) {
                            if (projectFolderStack.isEmpty()) projectFolderStack.add(rootDocumentUri(tree))
                            showProjectExplorer(projectFolderStack.last())
                        }
                    }
                    "Expandable project tree" -> projectTreeUri?.let { showExpandableProjectTree(rootDocumentUri(it)) }
                    "Open a single file" -> openDocumentPicker()
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun chooseProjectFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        startActivityForResult(intent, REQUEST_PROJECT_TREE)
    }

    private fun rootDocumentUri(tree: Uri): Uri {
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        return DocumentsContract.buildDocumentUriUsingTree(tree, rootId)
    }

    private data class ProjectEntry(val name: String, val uri: Uri, val isDirectory: Boolean, val mime: String)

    private fun queryProjectEntries(folderUri: Uri): List<ProjectEntry> {
        val tree = projectTreeUri ?: return emptyList()
        val documentId = DocumentsContract.getDocumentId(folderUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
        val result = mutableListOf<ProjectEntry>()
        var cursor: Cursor? = null
        try {
            cursor = contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE),
                null, null, null
            )
            cursor?.use { c ->
                val idIndex = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIndex = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIndex = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (c.moveToNext()) {
                    val id = c.getString(idIndex)
                    val name = c.getString(nameIndex) ?: "Unnamed"
                    val mime = c.getString(mimeIndex) ?: "application/octet-stream"
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    result.add(ProjectEntry(name, childUri, mime == DocumentsContract.Document.MIME_TYPE_DIR, mime))
                }
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Could not read folder: ${e.message}", Toast.LENGTH_LONG).show()
        }
        return result.sortedWith(compareByDescending<ProjectEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    private fun showProjectExplorer(folderUri: Uri) {
        val tree = projectTreeUri ?: return
        val entries = queryProjectEntries(folderUri)
        val folderName = queryDisplayName(folderUri) ?: "Project"
        val labels = entries.map { (if (it.isDirectory) "📁  " else "📄  ") + it.name }
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Project: $folderName")
            .setAdapter(adapter) { _, which ->
                val entry = entries[which]
                if (entry.isDirectory) {
                    projectFolderStack.add(entry.uri)
                    showProjectExplorer(entry.uri)
                } else if (entry.name.substringAfterLast('.', "").equals("zip", true)) {
                    showZipContents(entry.uri, entry.name)
                } else {
                    readDocument(entry.uri)
                }
            }
            .setPositiveButton("New file", null)
            .setNegativeButton(if (projectFolderStack.size > 1) "Up" else "Close", null)
            .setNeutralButton("New folder", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                promptCreateProjectItem(folderUri, false)
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                if (projectFolderStack.size > 1) {
                    projectFolderStack.removeAt(projectFolderStack.lastIndex)
                    showProjectExplorer(projectFolderStack.last())
                }
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                promptCreateProjectItem(folderUri, true)
                dialog.dismiss()
            }
            dialog.listView.setOnItemLongClickListener { _, _, position, _ ->
                dialog.dismiss()
                showProjectEntryActions(entries[position], folderUri)
                true
            }
        }
        dialog.show()
        statusText.text = "${entries.size} project item(s)"
    }

    private data class TreeRow(val entry: ProjectEntry, val depth: Int, val parentUri: Uri?, var expanded: Boolean = false)

    private fun showExpandableProjectTree(rootUri: Uri) {
        val rows = mutableListOf<TreeRow>()
        val rootName = queryDisplayName(rootUri) ?: "Project"
        val rootEntry = ProjectEntry(rootName, rootUri, true, DocumentsContract.Document.MIME_TYPE_DIR)
        rows.add(TreeRow(rootEntry, 0, null, true))
        rows.addAll(queryProjectEntries(rootUri).map { TreeRow(it, 1, rootUri) })
        val labels = mutableListOf<String>()
        fun rebuildLabels() {
            labels.clear()
            rows.forEach { row ->
                val indent = "  ".repeat(row.depth)
                val marker = if (row.entry.isDirectory) if (row.expanded) "▾" else "▸" else "·"
                labels.add("$indent$marker  ${row.entry.name}")
            }
        }
        rebuildLabels()
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Project tree — $rootName")
            .setAdapter(adapter, null)
            .setPositiveButton("Refresh", null)
            .setNegativeButton("Close", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                rows.clear(); rows.add(TreeRow(rootEntry, 0, null, true))
                rows.addAll(queryProjectEntries(rootUri).map { TreeRow(it, 1, rootUri) })
                rebuildLabels(); adapter.notifyDataSetChanged()
            }
            dialog.listView.setOnItemClickListener { _, _, position, _ ->
                val row = rows.getOrNull(position) ?: return@setOnItemClickListener
                if (row.entry.isDirectory) {
                    if (row.expanded) {
                        var i = position + 1
                        while (i < rows.size && rows[i].depth > row.depth) rows.removeAt(i)
                        row.expanded = false
                    } else {
                        val children = queryProjectEntries(row.entry.uri).map { TreeRow(it, row.depth + 1, row.entry.uri) }
                        rows.addAll(position + 1, children)
                        row.expanded = true
                    }
                    rebuildLabels(); adapter.notifyDataSetChanged()
                } else {
                    dialog.dismiss()
                    if (row.entry.name.substringAfterLast('.', "").equals("zip", true)) showZipContents(row.entry.uri, row.entry.name)
                    else readDocument(row.entry.uri)
                }
            }
            dialog.listView.setOnItemLongClickListener { _, _, position, _ ->
                val row = rows.getOrNull(position) ?: return@setOnItemLongClickListener true
                if (row.depth > 0) {
                    dialog.dismiss()
                    showProjectEntryActions(row.entry, row.parentUri ?: rootUri)
                }
                true
            }
        }
        dialog.show()
        statusText.text = "Expandable project tree"
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        } catch (_: Exception) { null }
    }

    private fun promptCreateProjectItem(parent: Uri, directory: Boolean) {
        val input = EditText(this).apply {
            hint = if (directory) "Folder name" else "File name (for example Main.kt)"
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle(if (directory) "Create folder" else "Create file")
            .setView(input)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank() || name.contains('/')) {
                    statusText.text = "Enter a valid name"
                } else try {
                    val mime = if (directory) DocumentsContract.Document.MIME_TYPE_DIR else mimeForName(name)
                    val created = DocumentsContract.createDocument(contentResolver, parent, mime, name)
                    statusText.text = if (created != null) "Created $name" else "Could not create item"
                    showProjectExplorer(parent)
                } catch (e: Exception) {
                    Toast.makeText(this, "Create failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun mimeForName(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "txt", "md", "log", "csv", "json", "xml", "html", "htm", "kt", "java", "js", "css", "gradle", "properties", "yml", "yaml", "sh", "py", "c", "cpp", "h" -> "text/plain"
        else -> "application/octet-stream"
    }

    private fun showProjectEntryActions(entry: ProjectEntry, parent: Uri) {
        AlertDialog.Builder(this)
            .setTitle(entry.name)
            .setItems(arrayOf("Rename", "Delete")) { _, which ->
                if (which == 0) promptRenameProjectEntry(entry, parent) else {
                    AlertDialog.Builder(this)
                        .setMessage("Delete ${entry.name}?")
                        .setPositiveButton("Delete") { _, _ ->
                            try {
                                DocumentsContract.deleteDocument(contentResolver, entry.uri)
                                statusText.text = "Deleted ${entry.name}"
                                showProjectExplorer(parent)
                            } catch (e: Exception) {
                                Toast.makeText(this, "Delete failed: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
            .setNegativeButton("Back") { _, _ -> showProjectExplorer(parent) }
            .show()
    }

    private fun promptRenameProjectEntry(entry: ProjectEntry, parent: Uri) {
        val input = EditText(this).apply { setText(entry.name); setSelection(text.length); setSingleLine(true) }
        AlertDialog.Builder(this)
            .setTitle("Rename item")
            .setView(input)
            .setPositiveButton("Rename") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotBlank() && !name.contains('/')) try {
                    DocumentsContract.renameDocument(contentResolver, entry.uri, name)
                    statusText.text = "Renamed to $name"
                    showProjectExplorer(parent)
                } catch (e: Exception) {
                    Toast.makeText(this, "Rename failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Back") { _, _ -> showProjectExplorer(parent) }
            .show()
    }

    private fun showZipContents(uri: Uri, zipName: String) {
        try {
            val names = mutableListOf<String>()
            contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(raw).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null && names.size < 500) {
                        if (!entry.isDirectory) names.add(entry.name)
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            } ?: error("Cannot read ZIP")
            if (names.isEmpty()) {
                statusText.text = "ZIP has no files"
                return
            }
            AlertDialog.Builder(this)
                .setTitle("$zipName (${names.size} files)")
                .setItems(names.toTypedArray()) { _, which ->
                    readZipTextEntry(uri, zipName, names[which])
                }
                .setNegativeButton("Close", null)
                .show()
            statusText.text = "ZIP archive opened — text entries can be edited and saved back"
        } catch (e: Exception) {
            Toast.makeText(this, "Could not browse ZIP: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun readZipTextEntry(zipUri: Uri, zipName: String, entryName: String) {
        val extension = entryName.substringAfterLast('.', "").lowercase()
        val textExtensions = setOf("txt", "md", "log", "csv", "json", "xml", "html", "htm", "kt", "java", "js", "css", "gradle", "kts", "properties", "yml", "yaml", "py", "sh", "c", "cpp", "h")
        if (extension !in textExtensions) {
            statusText.text = "Preview supports text/code files only"
            return
        }
        try {
            var content: String? = null
            contentResolver.openInputStream(zipUri)?.use { raw ->
                ZipInputStream(raw).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        if (entry.name == entryName) {
                            val output = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            var total = 0
                            while (true) {
                                val count = zip.read(buffer)
                                if (count <= 0) break
                                total += count
                                if (total > 2 * 1024 * 1024) error("Entry is larger than 2 MB")
                                output.write(buffer, 0, count)
                            }
                            content = output.toString("UTF-8")
                            break
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            }
            val loadedContent = content ?: error("Entry not found")
            currentUri = null
            currentZipUri = null
            currentZipEntryName = null
            currentZipDisplayName = null
            zipEntryDirty = false
            editor.setText(loadedContent)
            currentZipUri = zipUri
            currentZipEntryName = entryName
            currentZipDisplayName = zipName
            zipEntryDirty = false
            fileInfo.text = "$zipName!/$entryName"
            statusText.text = "ZIP entry opened — edit then Save to update the archive"
            resetHistory(loadedContent)
            if (syntaxColorsEnabled) applySyntaxColors()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open ZIP entry: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun saveEditedZipEntry() {
        val archiveUri = currentZipUri ?: return
        val targetName = currentZipEntryName ?: return
        try {
            val archiveBytes = contentResolver.openInputStream(archiveUri)?.use { stream ->
                val buffer = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = stream.read(chunk)
                    if (count < 0) break
                    total += count
                    if (total > 64 * 1024 * 1024) error("ZIP is larger than the 64 MB safe editing limit")
                    buffer.write(chunk, 0, count)
                }
                buffer.toByteArray()
            } ?: error("Cannot read source ZIP")
            val replacement = editor.text.toString().toByteArray(Charsets.UTF_8)
            if (replacement.size > 16 * 1024 * 1024) error("Edited entry is larger than the 16 MB safe limit")
            val output = java.io.ByteArrayOutputStream()
            var replaced = false
            ZipInputStream(java.io.ByteArrayInputStream(archiveBytes)).use { input ->
                ZipOutputStream(output).use { zipOut ->
                    var expandedTotal = 0L
                    var entry = input.nextEntry
                    while (entry != null) {
                        if (entry.name != targetName) {
                            val copy = ZipEntry(entry.name).apply {
                                time = entry.time
                                comment = entry.comment
                            }
                            zipOut.putNextEntry(copy)
                            if (!entry.isDirectory) {
                                val buffer = ByteArray(8192)
                                var total = 0
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    expandedTotal += count
                                    if (total > 64 * 1024 * 1024 || expandedTotal > 128L * 1024 * 1024) error("Archive expands beyond the safe editing limit")
                                    zipOut.write(buffer, 0, count)
                                }
                            }
                            zipOut.closeEntry()
                        } else {
                            val edited = ZipEntry(entry.name).apply { time = entry.time }
                            zipOut.putNextEntry(edited)
                            zipOut.write(replacement)
                            zipOut.closeEntry()
                            replaced = true
                        }
                        input.closeEntry()
                        entry = input.nextEntry
                    }
                }
            }
            if (!replaced) error("The selected ZIP entry no longer exists")
            if (output.size() > 64 * 1024 * 1024) error("Updated ZIP exceeds the 64 MB safe size limit")
            contentResolver.openOutputStream(archiveUri, "wt")?.use { it.write(output.toByteArray()) }
                ?: error("This document provider does not allow rewriting the ZIP archive")
            zipEntryDirty = false
            statusText.text = "Saved changes inside ${currentZipDisplayName ?: "ZIP"}"
            Toast.makeText(this, "ZIP entry updated successfully", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            statusText.text = "ZIP save failed"
            Toast.makeText(this, "Could not update ZIP: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun openDocumentPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, REQUEST_OPEN)
    }

    private fun saveCurrentOrCreate() {
        if (currentZipUri != null && currentZipEntryName != null) {
            if (zipEntryDirty) saveEditedZipEntry() else statusText.text = "ZIP entry has no unsaved changes"
            return
        }
        val uri = currentUri
        if (uri == null) {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/plain"
                putExtra(Intent.EXTRA_TITLE, "BTE-document.txt")
            }
            startActivityForResult(intent, REQUEST_SAVE_AS)
        } else writeDocument(uri)
    }

    @Deprecated("Deprecated Android API retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQUEST_OPEN -> {
                try {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Exception) { }
                readDocument(uri)
            }
            REQUEST_SAVE_AS -> writeDocument(uri)
            REQUEST_PROJECT_TREE -> {
                val flags = data?.flags ?: 0
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    )
                } catch (_: Exception) { }
                projectTreeUri = uri
                preferences.edit().putString("project_tree_uri", uri.toString()).apply()
                projectFolderStack.clear()
                projectFolderStack.add(rootDocumentUri(uri))
                statusText.text = "Project folder selected"
                showProjectExplorer(projectFolderStack.last())
            }
        }
    }

    private fun resetHistory(value: String) {
        changingHistory = true
        history.clear()
        history.add(value)
        historyIndex = 0
        changingHistory = false
    }

    private fun applyHistory(index: Int, label: String) {
        if (index !in history.indices) return
        historyIndex = index
        changingHistory = true
        editor.setText(history[index])
        editor.setSelection(editor.text.length)
        changingHistory = false
        updateStatistics()
        statusText.text = label
    }

    private fun undo() {
        if (historyIndex > 0) applyHistory(historyIndex - 1, "Undo")
        else statusText.text = "Nothing to undo"
    }

    private fun redo() {
        if (historyIndex < history.lastIndex) applyHistory(historyIndex + 1, "Redo")
        else statusText.text = "Nothing to redo"
    }

    private fun showFindDialog() {
        val input = EditText(this).apply {
            hint = "Text to find"
            setSingleLine(true)
            setText(lastQuery)
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("Find")
            .setView(input)
            .setPositiveButton("Find next") { _, _ ->
                val query = input.text.toString()
                lastQuery = query
                findNext(query)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun findNext(query: String) {
        if (query.isEmpty()) {
            statusText.text = "Enter text to find"
            return
        }
        val content = editor.text.toString()
        val startAt = editor.selectionEnd.coerceAtLeast(0).coerceAtMost(content.length)
        var found = content.indexOf(query, startAt, ignoreCase = true)
        if (found < 0 && startAt > 0) found = content.indexOf(query, 0, ignoreCase = true)
        if (found >= 0) {
            editor.requestFocus()
            editor.setSelection(found, found + query.length)
            statusText.text = "Found"
        } else statusText.text = "Not found"
    }

    private fun showGoToLineDialog() {
        val lineCount = editor.text.toString().count { it == '\n' } + 1
        val input = EditText(this).apply {
            hint = "Line number (1–$lineCount)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Go to line")
            .setMessage("Document has $lineCount lines")
            .setView(input)
            .setPositiveButton("Go") { _, _ ->
                val requestedLine = input.text.toString().toIntOrNull()
                if (requestedLine == null || requestedLine !in 1..lineCount) {
                    statusText.text = "Enter a line from 1 to $lineCount"
                } else {
                    val content = editor.text.toString()
                    var offset = 0
                    repeat(requestedLine - 1) {
                        val nextBreak = content.indexOf('\n', offset)
                        if (nextBreak >= 0) offset = nextBreak + 1
                    }
                    editor.requestFocus()
                    editor.setSelection(offset.coerceIn(0, editor.text.length))
                    editor.post {
                        val textLayout = editor.layout
                        if (textLayout != null) {
                            val visualLine = textLayout.getLineForOffset(offset.coerceIn(0, editor.text.length))
                            val targetY = (textLayout.getLineTop(visualLine) - editor.height / 3).coerceAtLeast(0)
                            editor.scrollTo(0, targetY)
                        }
                    }
                    statusText.text = "Line $requestedLine of $lineCount"
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showReplaceDialog() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
        }
        val findInput = EditText(this).apply { hint = "Find"; setSingleLine(true); setText(lastQuery) }
        val replaceInput = EditText(this).apply { hint = "Replace with"; setSingleLine(true) }
        panel.addView(findInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        panel.addView(replaceInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        AlertDialog.Builder(this)
            .setTitle("Replace all")
            .setView(panel)
            .setPositiveButton("Replace all") { _, _ ->
                val query = findInput.text.toString()
                val replacement = replaceInput.text.toString()
                lastQuery = query
                if (query.isEmpty()) {
                    statusText.text = "Enter text to find"
                } else {
                    val original = editor.text.toString()
                    val updated = original.replace(query, replacement, ignoreCase = true)
                    if (updated == original) statusText.text = "No matches"
                    else {
                        editor.setText(updated)
                        editor.setSelection(editor.text.length)
                        statusText.text = "Replaced all matches"
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun updateDeleteButton() {
        deleteButton.text = if (deleteMode) "Delete ✓" else "Delete line"
        deleteButton.setBackgroundColor(if (deleteMode) 0xFFB3261E.toInt() else 0xFF17324D.toInt())
        deleteButton.setTextColor(0xFFFFFFFF.toInt())
    }

    private fun deleteLine(lineIndex: Int) {
        val textLayout = editor.layout ?: return
        if (lineIndex !in 0 until textLayout.lineCount) return
        val original = editor.text.toString()
        val start = textLayout.getLineStart(lineIndex).coerceIn(0, original.length)
        val end = if (lineIndex < textLayout.lineCount - 1) {
            textLayout.getLineStart(lineIndex + 1).coerceIn(start, original.length)
        } else original.length
        editor.text.delete(start, end)
        editor.setSelection(start.coerceIn(0, editor.text.length))
        statusText.text = "Line deleted — Delete mode remains ON"
    }

    private fun readDocument(uri: Uri) {
        try {
            val content = contentResolver.openInputStream(uri)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            currentZipUri = null
            currentZipEntryName = null
            currentZipDisplayName = null
            zipEntryDirty = false
            editor.setText(content)
            currentUri = uri
            fileInfo.text = uri.lastPathSegment ?: "Opened file"
            statusText.text = "Opened"
            resetHistory(content)
            updateStatistics()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open file: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun writeDocument(uri: Uri) {
        try {
            contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use {
                it.write(editor.text.toString())
            } ?: error("Unable to write file")
            currentUri = uri
            fileInfo.text = uri.lastPathSegment ?: "Saved file"
            statusText.text = "Saved"
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not save file: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
