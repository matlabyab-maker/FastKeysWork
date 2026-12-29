package com.fastkeyswork

import android.inputmethodservice.InputMethodService
import android.app.AlertDialog
import android.graphics.Color
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputConnection
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.HorizontalScrollView
import android.widget.PopupWindow
import android.widget.SeekBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class FastKeysImeService : InputMethodService() {
    private var english = false
    private var shifted = false
    private var capsLocked = false
    private var selectionMode = false
    private var selectionAnchor: Int? = null
    private var page = PAGE_LETTERS
    private var selectedEmojiCategory = "faces"
    private var emojiSearchQuery = ""
    private val navy = Color.rgb(16, 43, 101)
    private val alphabetLightNavy = Color.rgb(65, 84, 132)
    private val cream = Color.rgb(255, 244, 185)
    private val brown = Color.rgb(183, 132, 79)
    private val blue = Color.rgb(157, 215, 255)
    private val red = Color.rgb(255, 145, 155)
    private val handler = Handler(Looper.getMainLooper())
    private var repeatTask: Runnable? = null
    private var suggestionsPopup: PopupWindow? = null
    private var hideMenuPopup: PopupWindow? = null
    private var addSuggestionMode = false
    private var suggestionDraft = StringBuilder()
    private val suggestionHighlightViews = mutableMapOf<String, TextView>()
    private val suggestionChipBaseTextSizes = mutableMapOf<String, Float>()
    private val suggestionChipLocations = mutableMapOf<String, Pair<HorizontalScrollView, TextView>>()
    private var lastSuggestionPrefix = ""
    private val suggestionMatchStates = mutableMapOf<String, Boolean>()
    private var dynamicSuggestionRow: LinearLayout? = null
    private var dynamicSuggestionScroll: HorizontalScrollView? = null
    private var suggestionScrollViews: List<HorizontalScrollView> = emptyList()
    private var masterSuggestionCache: List<String> = emptyList()
    private val suggestionHighlightUpdate = Runnable { updateMatchingSuggestionHighlights() }

    companion object {
        private const val PAGE_LETTERS = 0
        private const val PAGE_NUMBERS = 1
        private const val PAGE_SYMBOLS = 2
        private const val PAGE_EMOJI = 3
        private const val PAGE_ARABIC = 4
    }

    private fun prefs() = getSharedPreferences("keyboard_settings", MODE_PRIVATE)
    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    override fun onCreateInputView(): View = buildKeyboard()

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int,
        newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (!addSuggestionMode && suggestionHighlightViews.isNotEmpty()) {
            scheduleSuggestionUpdate()
        }
    }

    /** Coalesce rapid key events so suggestion work never runs once per keystroke. */
    private fun scheduleSuggestionUpdate() {
        handler.removeCallbacks(suggestionHighlightUpdate)
        handler.postDelayed(suggestionHighlightUpdate, 75L)
    }

    private fun updateMatchingSuggestionHighlights() {
        val before = currentInputConnection?.getTextBeforeCursor(100, 0)?.toString().orEmpty()
        // Split only on whitespace: punctuation is meaningful for symbol chips
        // such as (), «» and must remain available for prefix matching.
        val trimmedBefore = before.trimEnd()
        val separator = trimmedBefore.indexOfLast { it.isWhitespace() }
        val prefix = trimmedBefore.substring(separator + 1).lowercase()
        // Include the open-delimiter state in the update key: typing inside () must
        // continue to refresh the matching state even when the current word is unchanged.
        val lastOpenParen = trimmedBefore.lastIndexOf('(')
        val lastCloseParen = trimmedBefore.lastIndexOf(')')
        val insideParentheses = lastOpenParen > lastCloseParen
        val updateKey = "$prefix|$insideParentheses"
        if (updateKey == lastSuggestionPrefix) return
        lastSuggestionPrefix = updateKey
        refreshDynamicSuggestionRow(prefix)
        val matchingItems = mutableListOf<String>()
        suggestionHighlightViews.forEach { (phrase, chip) ->
            val normalizedPhrase = phrase.lowercase()
            val plainPhrase = normalizedPhrase
                .replace(Regex("[\\[\\]«»()]"), "")
                .trim()
            val ordinaryMatch = prefix.isNotEmpty() &&
                (normalizedPhrase.startsWith(prefix) || prefix.startsWith(normalizedPhrase) ||
                    (plainPhrase.isNotEmpty() &&
                        (plainPhrase.startsWith(prefix) || prefix.startsWith(plainPhrase))))
            val match = when (phrase) {
                "[قطعی]" -> ordinaryMatch ||
                    (prefix.isNotEmpty() && "قطعی".startsWith(prefix.removePrefix("[")))
                "()" -> prefix.contains('(') || prefix.contains(')') || insideParentheses
                else -> ordinaryMatch
            }
            if (match) matchingItems.add(phrase)
            // Avoid rebuilding drawable objects and starting infinite animations on
            // every input update. Only repaint chips whose match state changed.
            if (suggestionMatchStates[phrase] != match) {
                suggestionMatchStates[phrase] = match
                val fill = if (match) Color.argb(95, 70, 160, 255) else prefs().getInt("appearance_suggestions_bg", Color.WHITE)
                val stroke = if (match) Color.rgb(75, 155, 245) else Color.rgb(205, 211, 222)
                chip.background = GradientDrawable().apply {
                    setColor(fill)
                    cornerRadius = dp(5f).toFloat()
                    setStroke(dp(if (match) 2f else 1f), stroke)
                }
            }
        }
        // Keep a matching chip in view whenever one is already visible. Only when
        // every matching suggestion is hidden, scroll the first hidden match into view.
        if (matchingItems.isNotEmpty()) {
            val hasVisibleMatch = matchingItems.any { item ->
                val location = suggestionChipLocations[item] ?: return@any false
                val chipRect = android.graphics.Rect()
                val viewportRect = android.graphics.Rect()
                location.second.getGlobalVisibleRect(chipRect) &&
                    location.first.getGlobalVisibleRect(viewportRect) &&
                    android.graphics.Rect.intersects(chipRect, viewportRect)
            }
            if (!hasVisibleMatch) {
                val target = matchingItems.firstNotNullOfOrNull { suggestionChipLocations[it] }
                target?.let { (scroll, chip) ->
                    scroll.post { scroll.smoothScrollTo((chip.left - dp(5f)).coerceAtLeast(0), 0) }
                }
            }
        }
    }

    private fun buildKeyboard(): View {
        val scale = (prefs().getInt("keyboardScale", 100) / 100f).coerceIn(.10f, 1f)
        val textSize = prefs().getInt("textSize", 35).toFloat().coerceIn(10f, 60f)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2f), dp(1f), dp(2f), dp(1f))
            setBackgroundColor(Color.rgb(238, 239, 245))
        }
        fun row(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        // action is deliberately the LAST parameter: Kotlin trailing lambdas now run on a normal tap.
        fun key(
            parent: LinearLayout, label: String, weight: Float = 1f, bg: Int = cream,
            size: Float = textSize, longAction: (() -> Unit)? = null,
            variants: List<String> = emptyList(), textColor: Int = navy,
            cornerMark: String? = null, cornerMarkColor: Int = Color.YELLOW, cornerMarkSize: Float = 13f, action: (() -> Unit)? = null
        ): Button {
            val toolLabels = setOf("←", "→", "↑", "↓", "Undo", "Redo", "Copy", "Paste", "All", "Select", "Select✓", "😀", "#+=", "اعراب", "Setup", "Keyboard Size")
            val section = when {
                label in toolLabels -> "tools"
                bg == brown -> "numbers"
                page == PAGE_EMOJI -> "emoji"
                page == PAGE_SYMBOLS -> "symbols"
                else -> "letters"
            }
            val styledBg = prefs().getInt("appearance_${section}_bg", bg)
            val styledText = prefs().getInt("appearance_${section}_text", textColor)
            val styledHeight = prefs().getInt("appearance_${section}_height", 100).coerceIn(60, 150) / 100f
            val styledSize = prefs().getInt("appearance_${section}_textSize", size.toInt().coerceIn(8, 40)).toFloat().coerceIn(8f, 40f)
            val b = object : Button(this) {
                private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = cornerMarkColor
                    setTextSize(dp(cornerMarkSize).toFloat())
                    typeface = Typeface.DEFAULT_BOLD
                }
                private val largeBulletPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = styledText
                    style = Paint.Style.FILL
                }
                override fun onDraw(canvas: Canvas) {
                    super.onDraw(canvas)
                    // Draw the • key as a solid circle with roughly three times
                    // the normal bullet's visible diameter, without clipping the key.
                    if (label == "•") {
                        canvas.drawCircle(width / 2f, height / 2f, dp(6f).toFloat(), largeBulletPaint)
                    }
                    cornerMark?.let { mark ->
                        canvas.drawText(mark, dp(4f).toFloat(), dp(15f).toFloat(), markPaint)
                    }
                }
            }.apply {
                text = if (label == "•") "" else label
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_CENTER
                includeFontPadding = false
                setTextColor(styledText)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,
                    (styledSize * scale).coerceIn(5f, 64f))
                typeface = Typeface.DEFAULT_BOLD
                isAllCaps = false
                minHeight = 0; minimumHeight = 0; minWidth = 0; minimumWidth = 0
                setPadding(dp(1f), 0, dp(1f), 0)
                val keyDrawable = GradientDrawable().apply {
                    setColor(styledBg); cornerRadius = dp(8f).toFloat()
                    setStroke(dp(1f), Color.rgb(214, 196, 139))
                }
                background = keyDrawable
                setOnClickListener {
                    performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                    action?.invoke()
                }
                if (longAction != null || variants.isNotEmpty()) {
                    setOnLongClickListener {
                        if (variants.isNotEmpty()) showVariants(this, variants)
                        else longAction?.invoke()
                        true
                    }
                }
                // A soft yellow flash gives visible feedback on every key press.
                setOnTouchListener { _, event ->
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> {
                            keyDrawable.setColor(Color.rgb(255, 255, 150))
                            invalidate()
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            keyDrawable.setColor(styledBg)
                            invalidate()
                            if (label == "←" || label == "↑" || label == "↓" || label == "→" || label == "⌫") stopRepeat()
                        }
                    }
                    false
                }
            }
            val height = dp(50.4f * scale * styledHeight).coerceAtLeast(dp(10f))
            parent.addView(b, LinearLayout.LayoutParams(0, height, weight).apply {
                setMargins(dp(1f), dp(1f), dp(1f), dp(1f))
            })
            return b
        }
        fun addRow(items: List<Pair<String, () -> Unit>>) {
            val r = row()
            items.forEach { (label, act) -> key(r, label, action = act) }
            root.addView(r)
        }

        // Compact suggestion area: three original fixed-text rows plus the user-managed fourth row.
        suggestionHighlightViews.clear()
        suggestionMatchStates.clear()
        lastSuggestionPrefix = ""
        suggestionChipLocations.clear()
        suggestionChipBaseTextSizes.clear()
        lastSuggestionPrefix = "\u0000"
        val suggestionItems = readSuggestionItems()
        masterSuggestionCache = suggestionItems
        val suggestionBg = prefs().getInt("appearance_suggestions_bg", Color.WHITE)
        // Requested fixed deep-navy text for every suggestion chip.
        val suggestionText = Color.rgb(8, 24, 76)
        // The first three fixed suggestion rows share an adjustable height; row four is fixed at 28dp.
        val suggestionBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(suggestionBg)
        }
        // Four suggestion rows are created; the fourth is populated only by the user.
        val suggestionRows = listOf(row(), row(), row(), row()).onEach {
            it.layoutDirection = View.LAYOUT_DIRECTION_LTR
            it.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            it.isFocusable = false
            it.isFocusableInTouchMode = false
        }
        val suggestionScrolls = mutableListOf<HorizontalScrollView>()
        suggestionScrollViews = suggestionScrolls

        // Force all fixed suggestion strips to their physical left edge.
        // Re-apply after commit/layout because IME selection callbacks can trigger
        // child focus/scroll adjustments after a chip has been tapped.
        fun resetAllSuggestionRowsToStart() {
            suggestionScrolls.forEach { scroll ->
                scroll.isSmoothScrollingEnabled = false
                scroll.clearFocus()
                scroll.scrollTo(0, 0)
                scroll.getChildAt(0)?.clearFocus()
                scroll.post {
                    scroll.scrollTo(0, 0)
                    scroll.fullScroll(View.FOCUS_LEFT)
                    scroll.getChildAt(0)?.let { child ->
                        child.clearFocus()
                        scroll.scrollTo(0, 0)
                    }
                }
                scroll.postOnAnimation {
                    scroll.scrollTo(0, 0)
                    scroll.fullScroll(View.FOCUS_LEFT)
                }
                scroll.postDelayed({
                    scroll.scrollTo(0, 0)
                    scroll.fullScroll(View.FOCUS_LEFT)
                }, 50L)
                // Final correction after delayed editor/selection callbacks.
                scroll.postDelayed({
                    scroll.scrollTo(0, 0)
                    scroll.fullScroll(View.FOCUS_LEFT)
                }, 80L)
            }
        }

        val firstSuggestionLine = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val legacySuggestionHeight = prefs().getInt("suggestionRowsHeightDp", 25).coerceIn(13, 38)
        val initialSuggestionScale = prefs().getInt(
            "suggestionChipScalePercent",
            (legacySuggestionHeight * 100 / 25).coerceIn(50, 150)
        ).coerceIn(50, 150)
        val initialSuggestionRowHeight = (25f * initialSuggestionScale / 100f).toInt().coerceIn(13, 38)
        val resizeHandle = TextView(this).apply {
            text = "↕"
            gravity = Gravity.CENTER
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(Color.rgb(35, 65, 115))
            contentDescription = "تغییر اندازه متن و ارتفاع سه ردیف ثابت پیشنهاد"
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(Color.rgb(224, 232, 245))
                cornerRadius = dp(4f).toFloat()
                setStroke(dp(1f), Color.rgb(120, 145, 185))
            }
            setOnClickListener {
                val panel = LinearLayout(this@FastKeysImeService).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
                    background = GradientDrawable().apply {
                        setColor(Color.WHITE)
                        cornerRadius = dp(10f).toFloat()
                        setStroke(dp(1f), Color.rgb(120, 145, 185))
                    }
                }
                val valueLabel = TextView(this@FastKeysImeService).apply {
                    gravity = Gravity.CENTER
                    setTextColor(navy)
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
                }
                val slider = SeekBar(this@FastKeysImeService).apply {
                    max = 100
                    progress = (initialSuggestionScale - 50).coerceIn(0, 100)
                }
                fun applySuggestionScale(progress: Int) {
                    val scalePercent = (progress.coerceIn(0, 100) + 50).coerceIn(50, 150)
                    val scaleFactor = scalePercent / 100f
                    val heightDp = (25f * scaleFactor).toInt().coerceIn(13, 38)
                    valueLabel.text = "ارتفاع سه ردیف اول: ${heightDp}dp"
                    suggestionScrolls.take(3).forEach { scroll ->
                        scroll.layoutParams = scroll.layoutParams.apply { height = dp(heightDp.toFloat()) }
                    }
                    firstSuggestionLine.layoutParams = firstSuggestionLine.layoutParams.apply {
                        height = dp(heightDp.toFloat())
                    }
                    suggestionChipBaseTextSizes.forEach { (item, baseSize) ->
                        suggestionHighlightViews[item]?.setTextSize(
                            android.util.TypedValue.COMPLEX_UNIT_SP,
                            (baseSize * scaleFactor).coerceIn(5f, 48f)
                        )
                    }
                    suggestionBox.requestLayout()
                    prefs().edit()
                        .putInt("suggestionRowsHeightDp", heightDp)
                        .putInt("suggestionChipScalePercent", scalePercent)
                        .apply()
                }
                lateinit var resizePopup: PopupWindow
                slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        applySuggestionScale(progress)
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                    override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                })
                val close = Button(this@FastKeysImeService).apply {
                    text = "بستن"
                    isAllCaps = false
                    setOnClickListener { resizePopup.dismiss() }
                }
                panel.addView(valueLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(28f)))
                panel.addView(slider, LinearLayout.LayoutParams(dp(310f), dp(46f)))
                panel.addView(close, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38f)))
                resizePopup = PopupWindow(panel, dp(340f), ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
                    setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
                    elevation = dp(8f).toFloat()
                    isOutsideTouchable = true
                    showAtLocation(root, Gravity.CENTER, 0, 0)
                }
                applySuggestionScale(slider.progress)
            }
        }
        firstSuggestionLine.addView(resizeHandle, LinearLayout.LayoutParams(dp(40f), dp(initialSuggestionRowHeight.toFloat())))
        suggestionRows.forEachIndexed { index, contentRow ->
            val scroll = HorizontalScrollView(this).apply {
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                isHorizontalScrollBarEnabled = false
                isFillViewport = false
                addView(contentRow, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            suggestionScrolls.add(scroll)
            val rowHeightDp = if (index == 3) 28 else initialSuggestionRowHeight
            val rowParams = LinearLayout.LayoutParams(
                if (index == 0) 0 else ViewGroup.LayoutParams.MATCH_PARENT,
                dp(rowHeightDp.toFloat())
            )
            if (index == 0) {
                rowParams.weight = 1f
                firstSuggestionLine.addView(scroll, rowParams)
            } else {
                suggestionBox.addView(scroll, rowParams)
            }
        }
        suggestionBox.addView(firstSuggestionLine, 0, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(initialSuggestionRowHeight.toFloat())))
        val suggestionFontSize = prefs().getInt("suggestionTextSize", 12).toFloat().coerceIn(8f, 14f)
        // The original three fixed rows remain visible. Row four is managed by the user
        // through the plus button and contains only explicitly delimited phrases.
        dynamicSuggestionRow = suggestionRows[3]
        dynamicSuggestionScroll = suggestionScrolls[3]
        val suggestionRowsOrdered = listOf(
            leftPrioritySuggestionItems(),
            bottomRowSuggestionItems(),
            vocabularyRowSuggestionItems(),
            emptyList()
        )
        suggestionRowsOrdered.forEachIndexed { rowIndex, items ->
            items.forEachIndexed { suggestionIndex, item ->
            val chip = TextView(this).apply {
                text = item
                contentDescription = item
                // Center short/single-piece labels; keep longer phrases start-aligned.
                gravity = if (item == "«»" || item == "()" || !item.contains(' ') || item.length <= 10) {
                    Gravity.CENTER
                } else {
                    Gravity.CENTER_VERTICAL or Gravity.START
                }
                textAlignment = if (item == "«»" || item == "()") View.TEXT_ALIGNMENT_CENTER else View.TEXT_ALIGNMENT_GRAVITY
                textDirection = if (item == "«»" || item == "()") View.TEXT_DIRECTION_LTR else View.TEXT_DIRECTION_FIRST_STRONG
                maxLines = 1
                isFocusable = false
                isFocusableInTouchMode = false
                includeFontPadding = false
                // Keep all four fixed keyboard suggestion rows at their normal configured text color.
                // The requested faint predictive text belongs inside the target editor field,
                // not on these keyboard suggestion chips.
                // Short labels use more of the available chip space; long phrases
                // remain slightly smaller so they stay legible in the 24dp rows.
                val chipTextSize = when (item) {
                    "«»" -> 20f
                    "()" -> 17f
                    "تذکر :" -> 15f
                    else -> when {
                        item.length <= 8 -> 11.5f
                        item.length <= 18 -> 10.5f
                        else -> 9.5f
                    }
                }
                val scaledChipTextSize = chipTextSize *
                    (prefs().getInt("suggestionChipScalePercent", 100).coerceIn(50, 150) / 100f)
                this.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, scaledChipTextSize.coerceIn(5f, 48f))
                suggestionChipBaseTextSizes[item] = chipTextSize
                // Strong bold weight for every suggested text label.
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                if (item == "«»" || item == "()") setTextColor(Color.RED)
                else setTextColor(suggestionText)
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, 0, 0, 0)
                if (!item.contains(' ') || item.length <= 10) {
                    minWidth = dp(48f)
                }
                background = GradientDrawable().apply {
                    setColor(suggestionBg)
                    cornerRadius = dp(5f).toFloat()
                    setStroke(dp(1f), Color.rgb(205, 211, 222))
                }
                setPadding(dp(5f), 0, dp(5f), 0)
                // Every chip, in all four fixed rows, is at least as wide as
                // the visible label «تاریخچه» at this chip's own text size.
                val historyWidthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    setTextSize(11.5f * resources.displayMetrics.scaledDensity)
                    typeface = Typeface.DEFAULT_BOLD
                }
                minWidth = kotlin.math.ceil(historyWidthPaint.measureText("تاریخچه") + dp(10f)).toInt()
                suggestionHighlightViews[item] = this
                suggestionChipLocations[item] = suggestionScrolls[rowIndex] to this
                setOnClickListener {
                    // Reset before and after insertion. The delayed passes handle
                    // editor/IME layout callbacks that may run during commitText().
                    resetAllSuggestionRowsToStart()
                    commitSuggestion(item)
                    resetAllSuggestionRowsToStart()
                    // Final pass after selection/cursor callbacks have settled.
                    handler.postDelayed({ resetAllSuggestionRowsToStart() }, 260L)
                }
            }
            suggestionRows[rowIndex].addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT
            ))
            }
        }
        refreshDynamicSuggestionRow("")
        if (prefs().getBoolean("showSuggestionBar", true)) root.addView(suggestionBox)

        val tools = row()
        listOf("←", "→", "↑", "↓").forEach { arrow ->
            // Keep the vertical (up/down) arrows slightly narrower than left/right.
            val arrowKey = key(tools, arrow, if (arrow == "↑" || arrow == "↓") .82f else 1.0f, size = 29f,
                longAction = { repeatArrow(arrow) }, action = { moveCursor(arrow) })
        }
        // Requested left-to-right order: All, Select, Paste, Copy, Undo,
        // followed by four individual horizontal controls and Setup.
        key(tools, "All", .66f, size = 12f) { editAction(android.R.id.selectAll, android.view.KeyEvent.KEYCODE_A) }
        key(tools, if (selectionMode) "Select 1/2" else "Select", .62f, size = 10f) {
            val connection = currentInputConnection
            if (!selectionMode) {
                val extracted = connection?.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
                val anchor = extracted?.let { it.startOffset + it.selectionStart }
                    ?: connection?.getTextBeforeCursor(10000, 0)?.length
                    ?: 0
                selectionAnchor = anchor.coerceAtLeast(0)
                selectionMode = true
                Toast.makeText(this, "نقطه شروع انتخاب ثبت شد؛ با فلش‌ها حرکت کنید و دوباره Select را بزنید", Toast.LENGTH_SHORT).show()
            } else {
                val extracted = connection?.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)
                val end = extracted?.let { it.startOffset + it.selectionEnd }
                    ?: connection?.getTextBeforeCursor(10000, 0)?.length
                    ?: (selectionAnchor ?: 0)
                val anchor = selectionAnchor ?: end
                connection?.setSelection(anchor.coerceAtLeast(0), end.coerceAtLeast(0))
                selectionAnchor = null
                selectionMode = false
                Toast.makeText(this, "انتخاب متن پایان یافت", Toast.LENGTH_SHORT).show()
            }
            refreshKeyboard()
        }
        key(tools, "Paste", .76f, size = 12f) { editAction(android.R.id.paste, android.view.KeyEvent.KEYCODE_V) }
        key(tools, "Copy", .76f, size = 12f) { editAction(android.R.id.copy, android.view.KeyEvent.KEYCODE_C) }
        key(tools, "Undo", .76f, size = 12f) {
            sendShortcut(android.view.KeyEvent.KEYCODE_Z)
        }
        // These four controls are placed side by side in one horizontal row.
        if (prefs().getBoolean("showToolRedo", true))
            key(tools, "Redo", .55f, size = 9f) { sendShortcut(android.view.KeyEvent.KEYCODE_Y) }
        if (prefs().getBoolean("showToolEmoji", true))
            key(tools, "😀", .55f, size = 12f) {
                page = if (page == PAGE_EMOJI) PAGE_LETTERS else PAGE_EMOJI
                refreshKeyboard()
            }
        if (prefs().getBoolean("showToolSymbols", true))
            key(tools, "#+=", .55f, size = 9f) {
                page = if (page == PAGE_SYMBOLS) PAGE_LETTERS else PAGE_SYMBOLS
                refreshKeyboard()
            }
        if (prefs().getBoolean("showToolArabic", true))
            key(tools, "اعراب", .55f, size = 8f) {
                page = if (page == PAGE_ARABIC) PAGE_LETTERS else PAGE_ARABIC
                refreshKeyboard()
            }
        key(tools, "Setup", .82f, size = 12f) {
            startActivity(android.content.Intent(this, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        val keyboardSizeButton = key(tools, "Keyboard Size", .82f, size = 10f) {
            val current = prefs().getInt("keyboardScale", 100).coerceIn(10, 100)
            val panel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(12f).toFloat()
                    setStroke(dp(1f), Color.rgb(145, 165, 195))
                }
            }
            val heading = TextView(this).apply {
                text = "Keyboard Size"
                setTextColor(navy)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }
            val valueLabel = TextView(this).apply {
                text = "$current%"
                setTextColor(navy)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
                gravity = Gravity.CENTER
            }
            val slider = SeekBar(this).apply {
                max = 90
                progress = current - 10
            }
            val range = TextView(this).apply {
                text = "10%                                      100%"
                setTextColor(navy)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11f)
            }
            lateinit var keyboardSizePopup: PopupWindow
            val applyButton = Button(this).apply {
                text = "Apply"
                isAllCaps = false
                setTextColor(navy)
                setOnClickListener {
                    val selected = (slider.progress + 10).coerceIn(10, 100)
                    prefs().edit().putInt("keyboardScale", selected).apply()
                    keyboardSizePopup.dismiss()
                    refreshKeyboard()
                }
            }
            panel.addView(heading, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30f)))
            panel.addView(valueLabel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(26f)))
            panel.addView(slider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48f)))
            panel.addView(range, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(20f)))
            panel.addView(applyButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38f)))
            keyboardSizePopup = PopupWindow(panel, dp(280f), ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
                isOutsideTouchable = true
                setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })
                elevation = dp(8f).toFloat()
            }
            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    valueLabel.text = "${progress + 10}%"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
            keyboardSizePopup.showAtLocation(root, Gravity.BOTTOM, 0, dp(100f))
        }
        // Recalculate widths from the actual remaining weights; all four small controls
        // receive their own adjacent horizontal slots.
        val originalToolsWeight = (0 until tools.childCount).sumOf { (tools.getChildAt(it).layoutParams as LinearLayout.LayoutParams).weight.toDouble() }.toFloat()
        for (i in 0 until tools.childCount) {
            val child = tools.getChildAt(i)
            val params = child.layoutParams as LinearLayout.LayoutParams
            params.width = (resources.displayMetrics.widthPixels * params.weight / originalToolsWeight).toInt().coerceAtLeast(dp(24f))
            params.weight = 0f
            // Every direct tool key and paired column fills the exact tools-row height.
            // The one-dp vertical margins keep the rounded backgrounds from touching the row edges.
            params.height = ViewGroup.LayoutParams.MATCH_PARENT
            params.topMargin = dp(1f)
            params.bottomMargin = dp(1f)
            child.layoutParams = params
        }
        val toolsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            addView(tools, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        // Make labels in the first row above the number row more readable.
        for (i in 0 until tools.childCount) {
            val child = tools.getChildAt(i)
            if (child is Button) {
                child.setTextSize(
                    android.util.TypedValue.COMPLEX_UNIT_PX,
                    child.textSize * 1.20f
                )
            }
        }
        if (prefs().getBoolean("showCopyToolsRow", true)) {
            root.addView(toolsScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48f * scale).coerceAtLeast(dp(8f))).apply { topMargin = dp(4f) })
        }

        // Compact symbol row: calculator, paired marks and frequently used operators stay together at the left.
        val symbolStripRow = row().apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
        val symbolScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            addView(symbolStripRow, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val defaultSymbolOrder = listOf("«", "»", ",", "×", "÷", "-", "_", "=", "ً", "(", ")", "[", "]", "{", "}", "<", ">", "|", "✓", "!", "+", "°", "~", "/", "&", "؛", "٪", "•", "∆")
        val savedOrder = try {
            val raw = prefs().getString("mainSymbolOrder", null)
            if (raw.isNullOrBlank()) emptyList() else {
                val arr = org.json.JSONArray(raw)
                (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
            }
        } catch (_: Exception) { emptyList() }
        val symbolLayoutV2 = prefs().getBoolean("symbolLayoutV2", false)
        val symbolOrder = (if (symbolLayoutV2) (savedOrder + defaultSymbolOrder).distinct().filter { it in defaultSymbolOrder }
            else defaultSymbolOrder.also { prefs().edit().putBoolean("symbolLayoutV2", true).apply() })
            .let { order ->
                order.filterNot { it == "," }.toMutableList().apply {
                    add((indexOf("»") + 1).coerceAtLeast(0), ",")
                }
            }
        fun saveSymbolOrder() {
            val arr = org.json.JSONArray()
            for (i in 0 until symbolStripRow.childCount) arr.put((symbolStripRow.getChildAt(i) as? Button)?.text?.toString().orEmpty())
            prefs().edit().putString("mainSymbolOrder", arr.toString()).apply()
        }
        val symbolCornerNumbers = "۱۲۳۴۵۶۷۸۹۰"
        symbolOrder.forEachIndexed { index, symbol ->
            // Show numeric shortcuts only on the first ten fixed-symbol keys.
            val cornerNumber = symbolCornerNumbers.getOrNull(index)?.toString()
            val symbolKey = key(
                symbolStripRow, symbol, weight = 1f, size = 36f,
                longAction = { cornerNumber?.let { commit(it) } }, cornerMark = cornerNumber,
                cornerMarkColor = Color.rgb(20, 35, 90)
            ) { commit(symbol) }
            // Keep symbol glyphs red and their small corner shortcut numbers navy.
            symbolKey.setTextColor(Color.RED)
            // Symbol-row keys match the main key-row height and are slightly wider.
            symbolKey.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, (28.8f * scale.coerceAtLeast(.45f)).coerceIn(8f, 64f))
            symbolKey.layoutParams = (symbolKey.layoutParams as LinearLayout.LayoutParams).apply {
                width = dp(42f)
                height = dp(33.6f * scale * prefs().getInt("appearance_symbols_height", 100).coerceIn(60, 150) / 100f).coerceAtLeast(dp(10f))
                weight = 0f
            }
            symbolKey.setOnTouchListener { view, event ->
                val drawable = view.background as? GradientDrawable
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> drawable?.setColor(Color.rgb(255, 255, 150))
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> drawable?.setColor(prefs().getInt("appearance_symbols_bg", cream))
                }
                false
            }
        }
        if (prefs().getBoolean("showBracketSymbolsRow", true)) {
            root.addView(symbolScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36f * scale * prefs().getInt("appearance_symbols_height", 100).coerceIn(60, 150) / 100f).coerceAtLeast(dp(10f))))
        }

        // The number row sits directly above the alphabet and follows the active language.
        val numberRow = row()
        val digits = if (english) "1234567890" else "۱۲۳۴۵۶۷۸۹۰"
        val digitMarks = listOf("!", "@", "#", "-", "%", "_", "&", "*", "(", ")")
        digits.forEachIndexed { index, c ->
            val mark = digitMarks[index]
            key(
                numberRow, c.toString(), bg = brown, textColor = Color.YELLOW, size = 38f,
                longAction = { commit(mark) },
                cornerMark = mark,
                action = { commit(c.toString()) }
            )
        }
        if (prefs().getBoolean("showNumberRow", true)) root.addView(numberRow)

        when (page) {
            PAGE_LETTERS -> {
                val rows = if (english) listOf(
                    listOf("Q","W","E","R","T","Y","U","I","O","P"),
                    listOf("A","S","D","F","G","H","J","K","L"),
                    listOf("Z","X","C","V","B","N","M")
                ) else listOf(
                    listOf("ض","ص","ث","ق","ف","غ","ع","ه","خ","ح","ج","چ"),
                    listOf("ش","س","ی","ب","ل","ا","ت","ن","م","ک","گ"),
                    listOf("ظ","ط","ز","ر","ذ","د","و","پ","ژ")
                )
                // Alphabet rows are not controlled by Hide. Its two row switches refer
                // specifically to the Copy/tools row and the bracket/symbol row above.
                rows.forEachIndexed { index, chars ->
                    val r = row()
                    if (index == 1) {
                        key(
                            parent = r,
                            label = if (capsLocked) "⇧●" else "⇧",
                            weight = 1.12f,
                            bg = if (capsLocked) Color.rgb(255, 220, 120) else blue,
                            size = 23f,
                            longAction = {
                                // Long-press toggles Caps Lock: all following English letters stay uppercase.
                                capsLocked = !capsLocked
                                shifted = false
                                Toast.makeText(
                                    this,
                                    if (capsLocked) "حروف بزرگ ثابت فعال شد" else "حروف بزرگ ثابت غیرفعال شد",
                                    Toast.LENGTH_SHORT
                                ).show()
                                refreshKeyboard()
                            },
                            action = {
                                // A normal tap enables one uppercase letter; long-press enables Caps Lock.
                                shifted = !shifted
                                refreshKeyboard()
                            }
                        )
                    }
                    chars.forEach { raw ->
                        val upperMode = shifted || capsLocked
                        val ch = if (english && !upperMode) raw.lowercase() else raw
                        val variants = variantsFor(ch, english)
                        key(r, ch, textColor = alphabetLightNavy, action = {
                            commit(if (english && (shifted || capsLocked)) ch.uppercase() else ch)
                            if (english && shifted && !capsLocked) {
                                shifted = false
                                refreshKeyboard()
                            }
                        }, variants = variants)
                    }
                    if (index == 2) {
                        key(r, "⌫", 1.45f, red, 23f,
                            longAction = { repeatDelete() }, action = { deleteOne() })
                    }
                    root.addView(r)
                }
            }
            PAGE_NUMBERS -> {
                addRow(listOf("@","#","$","%","&","-","+","(",")","/").map { symbol -> symbol to { commit(symbol) } })
                addRow(listOf("*","\"", "'", ":", ";", "!", "?", "=", "_", "\\").map { symbol -> symbol to { commit(symbol) } })
            }
            PAGE_SYMBOLS -> {
                listOf("~ ` | • √ π ÷ × ¶ Δ", "£ ¢ € ¥ ^ ° = { } \\", "© ® ™ ✓ [ ] < > ! ?", "🔴 🟠 🟡 🟢 🔵 🟣 ⚫ ⚪ 🟤", "🟥 🟧 🟨 🟩 🟦 🟪 ⬛ ⬜ 🟫").forEach { line ->
                    val r = row()
                    line.split(" ").forEach { ch -> key(r, ch, size = 19f) {
                        commit(ch)
                        page = PAGE_LETTERS
                        refreshKeyboard()
                    } }
                    root.addView(r)
                }
            }
            PAGE_EMOJI -> {
                // Dedicated offline emoji browser: categories, search, recents and favorites.
                val emojiPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val categoryScroll = HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    isFillViewport = false
                }
                val categoryRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutDirection = View.LAYOUT_DIRECTION_LTR
                }
                val virtualCategories = listOf(
                    EmojiCatalog.Category("recent", "اخیر", "🕘", emptyList()),
                    EmojiCatalog.Category("favorites", "علاقه‌مندی", "⭐", emptyList())
                )
                (virtualCategories + EmojiCatalog.categories).forEach { category ->
                    val chip = TextView(this).apply {
                        text = "${category.icon} ${category.title}"
                        gravity = Gravity.CENTER
                        setTextColor(if (selectedEmojiCategory == category.id) Color.WHITE else navy)
                        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                        setPadding(dp(10f), dp(7f), dp(10f), dp(7f))
                        background = GradientDrawable().apply {
                            setColor(if (selectedEmojiCategory == category.id) navy else Color.WHITE)
                            cornerRadius = dp(9f).toFloat()
                            setStroke(dp(1f), Color.rgb(205, 211, 222))
                        }
                        setOnClickListener {
                            selectedEmojiCategory = category.id
                            refreshKeyboard()
                        }
                    }
                    categoryRow.addView(chip, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(38f)
                    ).apply { setMargins(dp(2f), dp(2f), dp(2f), dp(2f)) })
                }
                categoryScroll.addView(categoryRow, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
                emojiPanel.addView(categoryScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42f)))

                val searchBox = android.widget.EditText(this).apply {
                    hint = "جست‌وجوی ایموجی / Search emoji"
                    setSingleLine(true)
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTextColor(navy)
                    setPadding(dp(10f), 0, dp(10f), 0)
                    inputType = android.text.InputType.TYPE_CLASS_TEXT
                    setText(emojiSearchQuery)
                    background = GradientDrawable().apply {
                        setColor(Color.WHITE)
                        cornerRadius = dp(8f).toFloat()
                        setStroke(dp(1f), Color.rgb(205, 211, 222))
                    }
                }
                emojiPanel.addView(searchBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40f)).apply {
                    setMargins(dp(3f), dp(2f), dp(3f), dp(3f))
                })

                val emojiGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                val gridScroll = android.widget.ScrollView(this).apply {
                    isFillViewport = false
                    addView(emojiGrid, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                }
                emojiPanel.addView(gridScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

                fun renderEmojiGrid(query: String) {
                    emojiGrid.removeAllViews()
                    val baseItems = when {
                        query.isNotBlank() -> EmojiCatalog.allItems().map { it.value }
                        selectedEmojiCategory == "recent" -> readEmojiHistory("recentEmojis")
                        selectedEmojiCategory == "favorites" -> readEmojiHistory("favoriteEmojis")
                        else -> EmojiCatalog.categories.firstOrNull { it.id == selectedEmojiCategory }?.items?.map { it.value }.orEmpty()
                    }
                    val filtered = if (query.isBlank()) baseItems else baseItems.filter { emoji ->
                        emojiSearchMatches(emoji, query)
                    }
                    filtered.distinct().chunked(8).forEach { chunk ->
                        val r = row()
                        chunk.forEach { emoji ->
                            key(r, emoji, size = 20f, bg = Color.WHITE,
                                longAction = {
                                    toggleFavoriteEmoji(emoji)
                                    Toast.makeText(this, if (readEmojiHistory("favoriteEmojis").contains(emoji)) "به علاقه‌مندی‌ها اضافه شد" else "از علاقه‌مندی‌ها حذف شد", Toast.LENGTH_SHORT).show()
                                },
                                action = {
                                    rememberRecentEmoji(emoji)
                                    commitEmoji(emoji)
                                })
                        }
                        repeat(8 - chunk.size) { key(r, "", action = {}) }
                        emojiGrid.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    }
                    if (filtered.isEmpty()) {
                        emojiGrid.addView(TextView(this).apply {
                            text = if (query.isBlank()) "هنوز ایموجی‌ای وجود ندارد" else "موردی پیدا نشد / No results"
                            gravity = Gravity.CENTER
                            setTextColor(navy)
                            setPadding(dp(8f), dp(18f), dp(8f), dp(18f))
                        })
                    }
                }
                renderEmojiGrid(emojiSearchQuery)
                searchBox.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        emojiSearchQuery = s?.toString().orEmpty()
                        renderEmojiGrid(emojiSearchQuery)
                    }
                    override fun afterTextChanged(s: android.text.Editable?) = Unit
                })
                root.addView(emojiPanel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            }
            PAGE_ARABIC -> {
                val marks = "َ ِ ُ ّ ْ ً ٍ ٌ أ إ آ ؤ ئ ة"
                marks.split(" ").chunked(7).forEach { chunk ->
                    val r = row(); chunk.forEach { mark ->
                        val markKey = key(r, mark, size = 64f) {
                            commit(mark)
                            page = PAGE_LETTERS
                            refreshKeyboard()
                        }
                        markKey.layoutParams = (markKey.layoutParams as LinearLayout.LayoutParams).apply { height = dp(76f) }
                    }
                    root.addView(r)
                }
            }
        }

        val bottom = row()
        val languageKey = key(bottom, if (english) "EN" else "فا", .75f, blue, 13f) {
            english = !english; page = PAGE_LETTERS; refreshKeyboard()
        }
        var hideAnchor: View = languageKey
        hideAnchor = key(bottom, "Hide", .48f, Color.rgb(215, 225, 242), 11f) {
            showHideMenu(hideAnchor)
        }
        if (page != PAGE_LETTERS) key(bottom, "⌫", .82f, red, 21f, longAction = { repeatDelete() }) { deleteOne() }
        key(bottom, ":", .54f, cream, 19f, longAction = { commit(",") }, textColor = red, cornerMark = ",", cornerMarkColor = red, cornerMarkSize = 16f) { commit(":") }
        // The dedicated colon key sits immediately before the period key.
        key(bottom, ".", .66f, cream, 20f, variants = variantsFor(".", english), textColor = red) { commit(".") }
        key(bottom, "Space", 2.0f, cream, 14f) { commit(" ") }
        key(bottom, "،", .58f, cream, 19f, textColor = red) { commit("،") }
        key(bottom, if (english) "?" else "؟", .54f, cream, 20f, textColor = red) { commit(if (english) "?" else "؟") }
        key(bottom, "•", .52f, cream, 20f, textColor = red) { commit("•") }
        key(bottom, "Enter", 1.05f, blue, 16f) { sendEnter() }
        root.addView(bottom)
        return root
    }

    private fun showHideMenu(anchor: View) {
        // Dismiss only a previous instance. Position this popup relative to the
        // keyboard's own root window instead of using a large negative dropdown
        // offset, which can place it outside the IME window on some devices.
        hideMenuPopup?.dismiss()
        hideMenuPopup = null

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(12f).toFloat()
                setStroke(dp(1f), Color.LTGRAY)
            }
        }

        val options = listOf(
            "showSuggestionBar" to "نوار کلمات پیشنهادی",
            "showCopyToolsRow" to "ردیف اول (کلیدهای Copy و ابزارها)",
            "showBracketSymbolsRow" to "ردیف دوم (کلیدهای نمادها و ][)",
            "showNumberRow" to "ردیف شماره‌ها",
            "showToolRedo" to "کلید Redo",
            "showToolEmoji" to "کلید Emoji",
            "showToolSymbols" to "کلید #+=",
            "showToolArabic" to "کلید اعراب"
        )

        options.forEach { (preferenceKey, title) ->
            val item = TextView(this).apply {
                val visible = prefs().getBoolean(preferenceKey, true)
                text = (if (visible) "✓  " else "○  ") + title
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(navy)
                textSize = 15f
                setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                minHeight = dp(46f)
                background = GradientDrawable().apply {
                    setColor(if (visible) Color.rgb(235, 244, 255) else Color.rgb(248, 248, 248))
                    cornerRadius = dp(7f).toFloat()
                }
                setOnClickListener {
                    prefs().edit()
                        .putBoolean(preferenceKey, !prefs().getBoolean(preferenceKey, true))
                        .apply()
                    hideMenuPopup?.dismiss()
                    hideMenuPopup = null
                    refreshKeyboard()
                }
            }
            panel.addView(item, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48f)
            ).apply {
                setMargins(0, dp(2f), 0, dp(2f))
            })
        }

        val popupWidth = dp(260f)
        val scrollPanel = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(panel, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }

        val popup = PopupWindow(
            scrollPanel, popupWidth, ViewGroup.LayoutParams.WRAP_CONTENT, false
        ).apply {
            elevation = dp(12f).toFloat()
            // A focusable PopupWindow can steal focus from the IME window on
            // some Android builds, causing the Hide menu to dismiss immediately.
            // Keep it non-focusable while still accepting item taps and outside taps.
            isFocusable = false
            isTouchable = true
            isOutsideTouchable = true
            isClippingEnabled = true
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
            })
            setOnDismissListener {
                if (hideMenuPopup === this) hideMenuPopup = null
            }
        }

        panel.measure(
            View.MeasureSpec.makeMeasureSpec(popupWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val desiredPopupHeight = panel.measuredHeight.coerceAtLeast(dp(100f))

        val root = anchor.rootView
        val rootOnScreen = IntArray(2)
        val anchorOnScreen = IntArray(2)
        root.getLocationOnScreen(rootOnScreen)
        anchor.getLocationOnScreen(anchorOnScreen)

        val rootWidth = root.width.takeIf { it > 0 }
            ?: resources.displayMetrics.widthPixels
        val rootHeight = root.height.takeIf { it > 0 }
            ?: resources.displayMetrics.heightPixels
        val popupHeight = desiredPopupHeight.coerceAtMost(
            (rootHeight - dp(16f)).coerceAtLeast(dp(120f))
        )
        // Give the scroll container a bounded height so every Hide option remains
        // reachable even when other keyboard rows have been hidden.

        val anchorLeftInRoot = anchorOnScreen[0] - rootOnScreen[0]
        val anchorTopInRoot = anchorOnScreen[1] - rootOnScreen[1]
        val x = (anchorLeftInRoot + anchor.width - popupWidth)
            .coerceIn(dp(4f), (rootWidth - popupWidth - dp(4f)).coerceAtLeast(dp(4f)))

        val aboveY = anchorTopInRoot - popupHeight - dp(6f)
        val belowY = anchorTopInRoot + anchor.height + dp(6f)
        val y = when {
            aboveY >= dp(4f) -> aboveY
            belowY + popupHeight <= rootHeight - dp(4f) -> belowY
            else -> (rootHeight - popupHeight - dp(4f)).coerceAtLeast(dp(4f))
        }

        hideMenuPopup = popup
        popup.height = popupHeight
        popup.showAtLocation(root, Gravity.TOP or Gravity.START, x, y)
    }

    private fun repeatSymbol(symbol: String) {
        stopRepeat()
        val task = object : Runnable {
            override fun run() {
                commit(symbol)
                handler.postDelayed(this, 85L)
            }
        }
        repeatTask = task
        handler.postDelayed(task, 350L)
    }

    private fun readEmojiHistory(key: String): List<String> {
        val raw = prefs().getString(key, null) ?: return emptyList()
        return try {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optString(it).takeIf { value -> value.isNotBlank() } }
        } catch (_: Exception) { emptyList() }
    }

    private fun writeEmojiHistory(key: String, values: List<String>) {
        val array = org.json.JSONArray()
        values.distinct().take(100).forEach { array.put(it) }
        prefs().edit().putString(key, array.toString()).apply()
    }

    private fun rememberRecentEmoji(emoji: String) {
        writeEmojiHistory("recentEmojis", listOf(emoji) + readEmojiHistory("recentEmojis").filterNot { it == emoji })
    }

    private fun toggleFavoriteEmoji(emoji: String) {
        val current = readEmojiHistory("favoriteEmojis")
        writeEmojiHistory("favoriteEmojis", if (emoji in current) current.filterNot { it == emoji } else listOf(emoji) + current)
    }

    private fun emojiSearchMatches(emoji: String, rawQuery: String): Boolean {
        val query = rawQuery.trim().lowercase()
        if (query.isEmpty() || emoji.contains(query)) return true
        val terms = when (emoji) {
            "❤️", "🧡", "💛", "💚", "💙", "💜", "🤍", "🖤", "🤎", "🩷", "🩵", "🩶", "💕", "💞", "💓", "💗", "💖", "💘", "💝" -> "قلب عشق دوست love heart"
            "😀", "😃", "😄", "😁", "😆", "😂", "🤣", "😊", "🥰", "😍" -> "خنده شادی خوشحال لبخند smile happy laugh joy"
            "😢", "😭", "🥺", "😞", "🙁" -> "گریه ناراحت غمگین اشک sad cry"
            "😡", "😠", "🤬" -> "عصبانی خشم anger angry"
            "🐱", "😺", "😸", "😹", "😻" -> "گربه cat"
            "🐶", "🐕", "🐩" -> "سگ dog"
            "🌹", "🌷", "🌺", "🌸", "🌻", "💐" -> "گل flower rose"
            "🍎", "🍊", "🍕", "🍔", "🍰", "☕" -> "غذا خوراک نوشیدنی food drink"
            "🚗", "🚕", "🚌", "🚲", "✈️", "🚀" -> "ماشین خودرو سفر وسیله نقلیه car travel"
            "🇮🇷" -> "ایران پرچم iran flag"
            "🏳️‍🌈", "🏳️‍⚧️", "🏴‍☠️" -> "پرچم flag"
            else -> ""
        }
        return terms.contains(query)
    }

    private fun commitEmoji(emoji: String) {
        if (addSuggestionMode) {
            suggestionDraft.append(emoji)
            if (page == PAGE_EMOJI) page = PAGE_LETTERS
            refreshKeyboard()
            return
        }
        // Emoji are Unicode grapheme sequences (often multiple code points).
        // Send the complete string through the same InputConnection used by
        // ordinary keys; if the target editor declines commitText, fall back
        // to a composing-text commit without splitting surrogate pairs or VS16.
        val ic = currentInputConnection
        if (ic == null) {
            Toast.makeText(this, "اتصال به کادر نوشتن برقرار نیست؛ دوباره کادر متن را لمس کنید.", Toast.LENGTH_SHORT).show()
            return
        }
        // Some WebView/contenteditable editors behave better when composing text
        // is explicitly finalized. Keep the entire grapheme sequence intact.
        ic.beginBatchEdit()
        try {
            val accepted = ic.commitText(emoji, 1)
            if (!accepted) {
                ic.setComposingText(emoji, 1)
                ic.finishComposingText()
            } else {
                ic.finishComposingText()
            }
        } catch (_: Exception) {
            try {
                ic.setComposingText(emoji, 1)
                ic.finishComposingText()
            } catch (_: Exception) {
                Toast.makeText(this, "این کادر متن درج مستقیم ایموجی را نپذیرفت.", Toast.LENGTH_SHORT).show()
            }
        } finally {
            ic.endBatchEdit()
        }
        if (page == PAGE_EMOJI) {
            page = PAGE_LETTERS
            refreshKeyboard()
        }
    }

    private fun variantsFor(ch: String, isEnglish: Boolean): List<String> {
        if (ch == ".") return listOf(",", ":", ";", "…", "⋮", "۔", "｡", "。", "።", "׃")
        if (ch == "«") return listOf("»")
        if (!isEnglish) return when (ch) {
            "ی" -> listOf("ئ", "ى", "ي")
            "ا" -> listOf("اً", "آ", "أ", "إ", "ٱ")
            "ک" -> listOf("ك")
            "ه" -> listOf("ة", "ۀ")
            "و" -> listOf("ؤ")
            "ت" -> listOf("ة")
            "س" -> listOf("ص")
            "ز" -> listOf("ذ", "ض", "ظ")
            else -> emptyList()
        }
        return when (ch.lowercase()) {
            "a" -> listOf("á","à","â","ä","ã","å","æ","ā")
            "e" -> listOf("é","è","ê","ë","ē")
            "i" -> listOf("í","ì","î","ï","ī")
            "o" -> listOf("ó","ò","ô","ö","õ","ø","ō")
            "u" -> listOf("ú","ù","û","ü","ū")
            "n" -> listOf("ñ","ń")
            "c" -> listOf("ç","ć","č")
            "s" -> listOf("ß","ś","š")
            "y" -> listOf("ý","ÿ")
            else -> emptyList()
        }
    }

    private fun showVariants(anchor: View, variants: List<String>) {
        // Always close the previous variants window before opening another one.
        suggestionsPopup?.dismiss()
        suggestionsPopup = null

        var activePopup: PopupWindow? = null
        fun closeVariantsWindow() {
            activePopup?.dismiss()
            if (suggestionsPopup === activePopup) suggestionsPopup = null
            activePopup = null
        }

        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(10f).toFloat()
                setStroke(dp(1f), Color.LTGRAY)
            }
        }
        val popupDelete = TextView(this).apply {
            text = "⌫"; gravity = Gravity.CENTER; includeFontPadding = false
            setTextColor(Color.WHITE); setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 25f)
            background = GradientDrawable().apply { setColor(red); cornerRadius = dp(7f).toFloat() }
            setOnClickListener {
                closeVariantsWindow()
                deleteOne()
            }
        }
        strip.addView(popupDelete, LinearLayout.LayoutParams(dp(58f), dp(60f)).apply {
            setMargins(dp(2f), 0, dp(2f), 0)
        })
        variants.distinct().forEach { variant ->
            val button = TextView(this).apply {
                text = variant
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextColor(navy)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 25f)
                setPadding(dp(5f), dp(4f), dp(5f), dp(4f))
                minWidth = dp(54f)
                minHeight = dp(58f)
                isClickable = true
                isFocusable = false
                background = GradientDrawable().apply {
                    setColor(Color.rgb(255, 248, 218))
                    cornerRadius = dp(7f).toFloat()
                }
                setOnClickListener {
                    // Dismiss this exact popup synchronously before committing the variant.
                    closeVariantsWindow()
                    commit(variant)
                }
            }
            strip.addView(button, LinearLayout.LayoutParams(dp(58f), dp(60f)).apply {
                setMargins(dp(2f), 0, dp(2f), 0)
            })
        }
        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
            addView(strip, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val popupWidth = (resources.displayMetrics.widthPixels - dp(12f)).coerceAtLeast(dp(180f))
        val popup = PopupWindow(scroller, popupWidth, dp(70f), false).apply {
            elevation = dp(10f).toFloat()
            isFocusable = false
            isTouchable = true
            isOutsideTouchable = false
            isClippingEnabled = false
            setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })
            setOnDismissListener {
                if (suggestionsPopup === this) suggestionsPopup = null
                if (activePopup === this) activePopup = null
            }
        }
        activePopup = popup
        suggestionsPopup = popup
        popup.showAsDropDown(anchor, 0, -anchor.height - dp(74f))
    }

    /** Text repositories were intentionally removed; no bundled suggestion phrases are loaded. */
    private fun readSuggestionItems(): List<String> = emptyList()

    /** Current unfinished token used by the existing fixed-text highlight update flow. */
    private fun currentTypedSuggestionPrefix(): String {
        val before = currentInputConnection?.getTextBeforeCursor(120, 0)?.toString().orEmpty().trimEnd()
        val separator = before.indexOfLast { it.isWhitespace() }
        return before.substring(separator + 1).trim()
    }

    /** Row four contains user-created, guillemet-delimited phrases until replaced. */
    private fun resetSuggestionScrollPositions() {
        suggestionScrollViews.forEach { scroll ->
            scroll.scrollTo(0, 0)
            scroll.post { scroll.scrollTo(0, 0); scroll.fullScroll(View.FOCUS_LEFT) }
            scroll.postDelayed({ scroll.scrollTo(0, 0); scroll.fullScroll(View.FOCUS_LEFT) }, 80L)
        }
    }

    /** Extract every independent phrase enclosed in «...»; text outside delimiters is ignored. */
    private fun parseUserRowFourTexts(raw: String): List<String> =
        Regex("«(.*?)»", setOf(RegexOption.DOT_MATCHES_ALL))
            .findAll(raw)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { suggestionDedupKey(it) }
            .toList()

    private fun userRowFourTexts(): List<String> = try {
        val raw = prefs().getString("userRowFourTextsV1Json", "[]") ?: "[]"
        val array = org.json.JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            array.optString(index).trim().takeIf { it.isNotEmpty() }
        }
    } catch (_: Exception) { emptyList() }

    private fun saveUserRowFourTexts(items: List<String>) {
        val array = org.json.JSONArray()
        items.forEach { array.put(it) }
        prefs().edit().putString("userRowFourTextsV1Json", array.toString()).apply()
        refreshDynamicSuggestionRow("")
    }

    private fun showAddRowFourTextsDialog() {
        // Use a focusable PopupWindow anchored to the IME view instead of an
        // application AlertDialog. AlertDialog can briefly appear and then lose
        // its window token when launched from an InputMethodService.
        val input = EditText(this).apply {
            setText(userRowFourTexts().joinToString(" ") { "«$it»" })
            hint = "نمونه: «متن اول» «متن دوم»"
            minLines = 3
            maxLines = 8
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        }

        val title = TextView(this).apply {
            text = "متن‌های پیشنهادی ردیف چهارم"
            setTextColor(Color.rgb(16, 43, 101))
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
        }
        val help = TextView(this).apply {
            text = "هر متن مستقل را داخل « » قرار دهید؛ می‌توانید چند متن وارد کنید."
            setTextColor(Color.DKGRAY)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(7f), 0, dp(4f))
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(8f), dp(12f), dp(10f))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(12f).toFloat()
                setStroke(dp(1f), Color.rgb(130, 155, 195))
            }
            addView(title, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            addView(input, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            addView(help, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        panel.addView(buttons, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val popup = PopupWindow(
            panel,
            (resources.displayMetrics.widthPixels - dp(28f)).coerceAtLeast(dp(220f)),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            isOutsideTouchable = true
            isFocusable = true
            inputMethodMode = PopupWindow.INPUT_METHOD_NEEDED
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            setBackgroundDrawable(GradientDrawable().apply { setColor(Color.TRANSPARENT) })
            elevation = dp(8f).toFloat()
        }

        fun actionButton(label: String, color: Int, action: () -> Unit) {
            val button = Button(this).apply {
                text = label
                setTextColor(Color.WHITE)
                setBackgroundColor(color)
                setOnClickListener { action() }
                isAllCaps = false
            }
            buttons.addView(button, LinearLayout.LayoutParams(
                0, dp(44f), 1f
            ).apply { setMargins(dp(3f), dp(4f), dp(3f), 0) })
        }

        actionButton("انصراف", Color.GRAY) { popup.dismiss() }
        actionButton("پاک‌کردن همه", Color.rgb(170, 65, 65)) {
            try {
                saveUserRowFourTexts(emptyList())
                popup.dismiss()
            } catch (_: Exception) {
                Toast.makeText(this@FastKeysImeService, "پاک‌کردن متن‌ها انجام نشد.", Toast.LENGTH_LONG).show()
            }
        }
        actionButton("ثبت", Color.rgb(35, 115, 75)) {
            try {
                val raw = input.text?.toString().orEmpty()
                val parsed = parseUserRowFourTexts(raw)
                if (raw.isNotBlank() && parsed.isEmpty()) {
                    Toast.makeText(this@FastKeysImeService, "متن‌ها را داخل علامت‌های « » قرار دهید.", Toast.LENGTH_SHORT).show()
                } else {
                    saveUserRowFourTexts(parsed)
                    popup.dismiss()
                }
            } catch (_: Exception) {
                Toast.makeText(this@FastKeysImeService, "ثبت متن‌ها انجام نشد؛ دوباره تلاش کنید.", Toast.LENGTH_LONG).show()
            }
        }

        try {
            val anchor = dynamicSuggestionRow?.getChildAt(0)
            if (anchor != null && anchor.isAttachedToWindow) {
                popup.showAtLocation(anchor, Gravity.CENTER, 0, 0)
                input.requestFocus()
                input.post { input.requestFocus(); popup.update() }
            } else {
                Toast.makeText(this, "صفحه‌کلید هنوز آماده نیست؛ دوباره + را بزنید.", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            popup.dismiss()
            Toast.makeText(this, "پنجره افزودن متن باز نشد؛ دوباره تلاش کنید.", Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshDynamicSuggestionRow(prefix: String) {
        val row = dynamicSuggestionRow ?: return
        val scroll = dynamicSuggestionScroll ?: return
        row.removeAllViews()
        val oldDynamicKeys = suggestionChipLocations.filterValues { it.first === scroll }.keys.toSet()
        oldDynamicKeys.forEach { key ->
            suggestionHighlightViews.remove(key)
            suggestionChipLocations.remove(key)
            suggestionMatchStates.remove(key)
        }
        val bg = prefs().getInt("appearance_suggestions_bg", Color.WHITE)
        val addChip = TextView(this).apply {
            text = "+"
            contentDescription = "افزودن متن پیشنهادی به ردیف چهارم"
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_LTR
            includeFontPadding = false
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.rgb(8, 24, 76))
            background = GradientDrawable().apply {
                setColor(Color.rgb(232, 241, 255))
                cornerRadius = dp(5f).toFloat()
                setStroke(dp(1f), Color.rgb(130, 155, 195))
            }
            setOnClickListener { showAddRowFourTextsDialog() }
        }
        row.addView(addChip, LinearLayout.LayoutParams(dp(34f), ViewGroup.LayoutParams.MATCH_PARENT).apply {
            setMargins(dp(2f), 0, dp(3f), 0)
        })
        userRowFourTexts().take(80).forEach { item ->
            val chip = TextView(this).apply {
                text = item
                contentDescription = item
                gravity = Gravity.CENTER
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                maxLines = 1
                includeFontPadding = false
                isFocusable = false
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 9.5f)
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(Color.rgb(8, 24, 76))
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(5f), 0, dp(5f), 0)
                minWidth = dp(48f)
                background = GradientDrawable().apply {
                    setColor(bg)
                    cornerRadius = dp(5f).toFloat()
                    setStroke(dp(1f), Color.rgb(205, 211, 222))
                }
                setOnClickListener {
                    resetSuggestionScrollPositions()
                    commitSuggestion(item)
                }
            }
            row.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT
            ).apply { setMargins(dp(1f), 0, dp(1f), 0) })
        }
        scroll.scrollTo(0, 0)
    }

    /** Normalize Persian/Arabic spelling and whitespace for global duplicate checks. */
    private fun suggestionDedupKey(value: String): String = value
        .replace('\u200c', ' ')
        .replace('\u200d', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()
        .replace('ي', 'ی')
        .replace('ك', 'ک')
        .lowercase()

    /**
     * Read the single root-level fixed-text repository.
     * ROW1 through ROW4 are displayed; ALL preserves the complete master list in original order.
     */
    /** Fixed suggestion text lists were removed from the project. */
    /** The original left-side fixed texts are kept directly in code; no external text repository is used. */
    private fun readSuggestionSection(section: String): List<String> = when (section) {
        "ROW1" -> listOf(
            "پروژه این ساختار را بیار برای دانلود",
            "ادامه این پروژه اگر ممکنه لطفاً 🦾🌹",
            "موارد تازه برای پیگیری در این پروژه :"
        )
        "ROW2" -> listOf(
            "پاسخ Cloudflare :",
            "پاسخ کدنویس Chat 4",
            "لطفاً درستش کن",
            "خطاهای این ورژن :",
            "توضیح و کدخواهی کن",
            "قرار بده",
            "انجام بده",
            "ابزارت درست شد ؟"
        )
        "ROW3" -> listOf(
            "پروژه",
            "تذکر :",
            "[قطعی]",
            "پیشنهاد",
            "تغییر",
            "حذفش کن",
            "آیا",
            "کدخواهی",
            "افزایش بده",
            "کاهش بده",
            "«»",
            "()"
        )
        else -> emptyList()
    }

    private fun readBundledAdditionalSuggestionItems(): List<String> = emptyList()

    /** Legacy migration helper retained for compatibility with older preference data. */
    private fun appendedSuggestionItems(): List<String> = try {
        val raw = prefs().getString("suggestionAppendedWordsV1Json", "[]") ?: "[]"
        val array = org.json.JSONArray(raw)
        (0 until array.length()).mapNotNull { array.optString(it).trim().takeIf { value -> value.isNotEmpty() } }
            .distinctBy { suggestionDedupKey(it) }
    } catch (_: Exception) { emptyList() }

    private fun vocabularyRowSuggestionItems(): List<String> = readSuggestionSection("ROW3")

    private fun savedProjectRowSuggestionItems(): List<String> = readSuggestionSection("ROW4")

    private fun bottomRowSuggestionItems(): List<String> = readSuggestionSection("ROW2")

    private fun leftPrioritySuggestionItems(): List<String> = readSuggestionSection("ROW1")

    private fun prioritySuggestionItems(): List<String> = leftPrioritySuggestionItems()

    private fun defaultSuggestionItems(): List<String> =
        (leftPrioritySuggestionItems() + bottomRowSuggestionItems() + vocabularyRowSuggestionItems() + savedProjectRowSuggestionItems())
            .distinctBy { suggestionDedupKey(it) }

    private fun saveSuggestionItems(items: List<String>) {
        val cleaned = items.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { suggestionDedupKey(it) }
            .sortedByDescending { it.length }
        val array = org.json.JSONArray()
        cleaned.forEach { array.put(it) }
        prefs().edit().putString("suggestionItemsJson", array.toString()).apply()
        writeExternalSuggestionFile(cleaned)
    }

    private fun orderSuggestionItems(items: List<String>): List<String> {
        val priority = leftPrioritySuggestionItems().filter { it in items }
        val lower = bottomRowSuggestionItems().filter { it in items }
        val vocabulary = vocabularyRowSuggestionItems().filter { it in items }
        val saved = savedProjectRowSuggestionItems().filter { it in items }
        val upper = items.filterNot { it in priority || it in lower || it in vocabulary || it in saved }
        return priority + upper + lower + vocabulary + saved
    }

    private val suggestionFileName = "FastKeysWork_Suggested_Texts.txt"

    /** Returns null when the public Documents file does not exist or cannot be read. */
    private fun readExternalSuggestionFile(): List<String>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val collection = MediaStore.Files.getContentUri("external")
            val projection = arrayOf(MediaStore.MediaColumns._ID)
            val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
            contentResolver.query(collection, projection, selection, arrayOf(suggestionFileName, "Documents/"), null)?.use { cursor ->
                if (!cursor.moveToFirst()) return null
                val uri = Uri.withAppendedPath(collection, cursor.getLong(0).toString())
                contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                    reader.readLines().map { it.substringBefore("#").trim() }
                        .filter { it.isNotEmpty() }.distinctBy { suggestionDedupKey(it) }
                }
            }
        } catch (_: Exception) { null }
    }

    /** Creates/updates Documents/FastKeysWork_Suggested_Texts.txt without broad storage permission. */
    private fun writeExternalSuggestionFile(items: List<String>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            val collection = MediaStore.Files.getContentUri("external")
            val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
            var uri: Uri? = null
            contentResolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), selection,
                arrayOf(suggestionFileName, "Documents/"), null)?.use { cursor ->
                if (cursor.moveToFirst()) uri = Uri.withAppendedPath(collection, cursor.getLong(0).toString())
            }
            if (uri == null) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, suggestionFileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "Documents/")
                }
                uri = contentResolver.insert(collection, values)
            }
            uri?.let { target ->
                contentResolver.openOutputStream(target, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { writer ->
                    writer.write("# FastKeysWork suggested words and phrases\n")
                    writer.write("# Edit this file: one word or phrase per line. Lines starting with # are ignored.\n")
                    items.map { it.trim() }.filter { it.isNotEmpty() }
                        .distinctBy { suggestionDedupKey(it) }
                        .forEach { writer.write(it + "\n") }
                }
            }
        } catch (_: Exception) { /* Keep the keyboard usable if Documents is unavailable. */ }
    }

    private fun refreshKeyboard() { setInputView(buildKeyboard()) }

    /**
     * Contextual Recent suggestions: remembers which phrase was selected after the
     * preceding text, then offers that phrase again when the same preceding text returns.
     * All history stays on-device in keyboard preferences.
     */
    private fun currentSuggestionContext(): String {
        val before = currentInputConnection?.getTextBeforeCursor(256, 0)?.toString().orEmpty()
        return normalizeSuggestionContext(before)
    }

    private fun normalizeSuggestionContext(raw: String): String {
        val normalized = raw.replace(Regex("\\s+"), " ").trim()
        if (normalized.isEmpty()) return ""
        // Keep a bounded tail so the history remains compact and can match repeated phrases.
        return normalized.takeLast(64)
    }

    private fun recentSuggestionsForCurrentContext(): List<String> {
        val context = currentSuggestionContext()
        if (context.isBlank()) return emptyList()
        return try {
            val array = org.json.JSONArray(prefs().getString("suggestionRecentLinks", "[]") ?: "[]")
            val matches = mutableListOf<Pair<Long, String>>()
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                if (item.optString("context") == context) {
                    matches.add(item.optLong("usedAt", 0L) to item.optString("suggestion"))
                }
            }
            matches.sortedByDescending { it.first }.map { it.second }
                .filter { it.isNotBlank() }.distinct().take(5)
        } catch (_: Exception) { emptyList() }
    }

    private fun rememberRecentSuggestion(context: String, suggestion: String) {
        if (context.isBlank() || suggestion.isBlank()) return
        try {
            val key = normalizeSuggestionContext(context)
            val old = org.json.JSONArray(prefs().getString("suggestionRecentLinks", "[]") ?: "[]")
            val entries = mutableListOf<org.json.JSONObject>()
            for (index in 0 until old.length()) {
                val item = old.optJSONObject(index) ?: continue
                if (!(item.optString("context") == key && item.optString("suggestion") == suggestion)) {
                    entries.add(item)
                }
            }
            entries.add(org.json.JSONObject().put("context", key)
                .put("suggestion", suggestion).put("usedAt", System.currentTimeMillis()))
            val updated = org.json.JSONArray()
            entries.sortedByDescending { it.optLong("usedAt", 0L) }.take(100).forEach { updated.put(it) }
            prefs().edit().putString("suggestionRecentLinks", updated.toString()).apply()
        } catch (_: Exception) { /* Recent history must never interrupt typing. */ }
    }

    /** Replace the unfinished word immediately before the cursor with a saved suggestion. */
    private fun commitSuggestion(suggestion: String) {
        val connection = currentInputConnection ?: return
        connection.beginBatchEdit()
        try {
            val selected = connection.getSelectedText(0)
            if (selected.isNullOrEmpty()) {
                // Finish any composing region, then inspect the real text before the cursor.
                connection.finishComposingText()
                val before = connection.getTextBeforeCursor(512, 0)?.toString().orEmpty()
                var start = before.length
                while (start > 0) {
                    val cp = Character.codePointBefore(before, start)
                    val type = Character.getType(cp)
                    val isWordCharacter = Character.isLetterOrDigit(cp) ||
                        type == Character.NON_SPACING_MARK.toInt() ||
                        type == Character.COMBINING_SPACING_MARK.toInt() ||
                        type == Character.ENCLOSING_MARK.toInt() || cp == '_'.code || cp == 0x200c
                    if (!isWordCharacter) break
                    start -= Character.charCount(cp)
                }
                val unfinishedWordLength = before.length - start
                if (unfinishedWordLength > 0) {
                    connection.deleteSurroundingText(unfinishedWordLength, 0)
                }
            }
            // Normalize whitespace immediately after the cursor first. This makes
            // selection deterministic: every suggestion leaves exactly one separator.
            val following = connection.getTextAfterCursor(128, 0)?.toString().orEmpty()
            var whitespaceUnits = 0
            while (whitespaceUnits < following.length) {
                val cp = Character.codePointAt(following, whitespaceUnits)
                if (!Character.isWhitespace(cp) && cp != 0x00A0) break
                whitespaceUnits += Character.charCount(cp)
            }
            if (whitespaceUnits > 0) connection.deleteSurroundingText(0, whitespaceUnits)

            // Paired delimiters keep the cursor between their mates; the one
            // separator is placed after the closing delimiter.
            when (suggestion) {
                "«»" -> {
                    connection.commitText("«", 1)
                    connection.commitText("» ", 0)
                }
                "()" -> {
                    connection.commitText("(", 1)
                    connection.commitText(") ", 0)
                }
                else -> {
                    connection.commitText(suggestion.trimEnd() + " ", 1)
                }
            }
        } finally {
            connection.endBatchEdit()
        }
        scheduleSuggestionUpdate()
        // Avoid rebuilding the whole keyboard after each suggestion: this keeps
        // text entry responsive. Selection callbacks update the active highlight.
    }


    /**
     * A small private, on-device typing dictionary.
     * Words are learned only when the user finishes a word with whitespace or punctuation.
     * Password fields are explicitly excluded. No network access or external service is used.
     */
    private fun isSensitiveInputField(): Boolean {
        val type = currentInputEditorInfo?.inputType ?: return false
        val inputClass = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        if (inputClass == InputType.TYPE_CLASS_NUMBER &&
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) return true
        if (inputClass == InputType.TYPE_CLASS_TEXT &&
            variation in setOf(
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            )) return true
        return false
    }

    private fun isSuggestionWordCodePoint(cp: Int): Boolean {
        val category = Character.getType(cp)
        return Character.isLetterOrDigit(cp) ||
            category == Character.NON_SPACING_MARK.toInt() ||
            category == Character.COMBINING_SPACING_MARK.toInt() ||
            category == Character.ENCLOSING_MARK.toInt() ||
            cp == '_'.code || cp == 0x200c
    }

    private fun learnWordBeforeCursor() {
        if (isSensitiveInputField()) return
        val before = currentInputConnection?.getTextBeforeCursor(96, 0)?.toString().orEmpty()
        if (before.isEmpty()) return
        var start = before.length
        while (start > 0) {
            val cp = Character.codePointBefore(before, start)
            if (!isSuggestionWordCodePoint(cp)) break
            start -= Character.charCount(cp)
        }
        val word = before.substring(start).trim()
        if (word.length !in 2..32) return
        if (!word.any { Character.isLetter(it) }) return
        if (word.any { it.isWhitespace() }) return

        try {
            val key = suggestionDedupKey(word)
            val old = org.json.JSONArray(prefs().getString("learnedTypingWordsV1Json", "[]") ?: "[]")
            val entries = linkedMapOf<String, org.json.JSONObject>()
            for (i in 0 until old.length()) {
                val item = old.optJSONObject(i) ?: continue
                val value = item.optString("word").trim()
                if (value.isNotEmpty()) entries[suggestionDedupKey(value)] = item
            }
            val entry = entries[key] ?: org.json.JSONObject().put("word", word).put("count", 0)
            entry.put("word", word)
            entry.put("count", (entry.optInt("count", 0) + 1).coerceAtMost(10000))
            entry.put("usedAt", System.currentTimeMillis())
            entries[key] = entry

            val updated = org.json.JSONArray()
            entries.values
                .sortedWith(compareByDescending<org.json.JSONObject> { it.optInt("count", 0) }
                    .thenByDescending { it.optLong("usedAt", 0L) })
                .take(500)
                .forEach { updated.put(it) }
            prefs().edit().putString("learnedTypingWordsV1Json", updated.toString()).apply()
        } catch (_: Exception) {
            // Learning must never interrupt normal text entry.
        }
    }

    /** Returns a short, language-matched list of frequently/recently typed words. */
    private fun learnedTypingSuggestions(): List<String> {
        return try {
            val raw = org.json.JSONArray(prefs().getString("learnedTypingWordsV1Json", "[]") ?: "[]")
            val candidates = mutableListOf<Triple<Int, Long, String>>()
            for (i in 0 until raw.length()) {
                val item = raw.optJSONObject(i) ?: continue
                val word = item.optString("word").trim()
                if (word.length !in 2..32) continue
                val isLatin = word.any { it in 'A'..'Z' || it in 'a'..'z' }
                val isArabicScript = word.any { Character.UnicodeBlock.of(it) == Character.UnicodeBlock.ARABIC }
                if (english && !isLatin) continue
                if (!english && !isArabicScript) continue
                candidates.add(Triple(item.optInt("count", 0), item.optLong("usedAt", 0L), word))
            }
            candidates.sortedWith(compareByDescending<Triple<Int, Long, String>> { it.first }
                .thenByDescending { it.second })
                .map { it.third }
                .distinctBy { suggestionDedupKey(it) }
                .take(20)
        } catch (_: Exception) { emptyList() }
    }

    private fun isWordBoundaryInput(value: String): Boolean {
        if (value.isEmpty()) return false
        val cp = value.codePointAt(0)
        if (Character.isWhitespace(cp)) return true
        return when (Character.getType(cp)) {
            Character.CONNECTOR_PUNCTUATION.toInt(),
            Character.DASH_PUNCTUATION.toInt(),
            Character.START_PUNCTUATION.toInt(),
            Character.END_PUNCTUATION.toInt(),
            Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
            Character.FINAL_QUOTE_PUNCTUATION.toInt(),
            Character.OTHER_PUNCTUATION.toInt() -> true
            else -> false
        }
    }

    private fun commit(s: String) {
        if (addSuggestionMode) {
            suggestionDraft.append(s)
            refreshKeyboard()
            return
        }
        val connection = currentInputConnection ?: return
        // Local vocabulary learning is disabled: only the original fixed rows and saved-project suggestion repository are used.
        connection.beginBatchEdit()
        connection.commitText(s, 1)
        connection.endBatchEdit()
        scheduleSuggestionUpdate()
    }
    private fun deleteOne() {
        if (addSuggestionMode) {
            if (suggestionDraft.isNotEmpty()) suggestionDraft.deleteCharAt(suggestionDraft.length - 1)
            refreshKeyboard()
            return
        }
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) ic.commitText("", 1)
        else {
            val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
            val count = if (before.length >= 2 && Character.isLowSurrogate(before.last()) && Character.isHighSurrogate(before[before.length - 2])) 2 else 1
            ic.deleteSurroundingText(count, 0)
        }
        scheduleSuggestionUpdate()
    }
    private fun repeatDelete() {
        stopRepeat()
        // Long-press deletes one Unicode character at a time, never a whole word.
        deleteOne()
        val task = object : Runnable {
            override fun run() {
                deleteOne()
                handler.postDelayed(this, 85L)
            }
        }
        repeatTask = task
        handler.postDelayed(task, 300L)
    }

    private fun deleteWord() {
        if (addSuggestionMode) {
            suggestionDraft.clear(); refreshKeyboard(); return
        }
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) ic.commitText("", 1) else ic.deleteSurroundingText(30, 0)
    }

    private fun editAction(actionId: Int, fallbackKey: Int) {
        val ic = currentInputConnection ?: return
        if (!ic.performContextMenuAction(actionId)) sendShortcut(fallbackKey)
    }
    private fun sendShortcut(code: Int) {
        val ic = currentInputConnection ?: return
        val ctrl = android.view.KeyEvent.KEYCODE_CTRL_LEFT
        val meta = android.view.KeyEvent.META_CTRL_ON
        val eventTime = android.os.SystemClock.uptimeMillis()
        fun keyEvent(action: Int, keyCode: Int, metaState: Int) =
            android.view.KeyEvent(
                eventTime, eventTime, action, keyCode, 0, metaState,
                android.view.KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0,
                android.view.InputDevice.SOURCE_KEYBOARD
            )
        ic.sendKeyEvent(keyEvent(android.view.KeyEvent.ACTION_DOWN, ctrl, meta))
        ic.sendKeyEvent(keyEvent(android.view.KeyEvent.ACTION_DOWN, code, meta))
        ic.sendKeyEvent(keyEvent(android.view.KeyEvent.ACTION_UP, code, meta))
        ic.sendKeyEvent(keyEvent(android.view.KeyEvent.ACTION_UP, ctrl, 0))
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
        val meta = if (selectionMode) android.view.KeyEvent.META_SHIFT_ON else 0
        val downTime = android.os.SystemClock.uptimeMillis()
        ic.sendKeyEvent(android.view.KeyEvent(downTime, downTime, android.view.KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(android.view.KeyEvent(downTime, android.os.SystemClock.uptimeMillis(), android.view.KeyEvent.ACTION_UP, code, 0, meta))
    }
    private fun repeatArrow(direction: String) {
        stopRepeat()
        val task = object : Runnable {
            override fun run() { moveCursor(direction); handler.postDelayed(this, 90) }
        }
        repeatTask = task; handler.postDelayed(task, 250)
    }
    private fun stopRepeat() { repeatTask?.let { handler.removeCallbacks(it) }; repeatTask = null }

    override fun onFinishInputView(finishingInput: Boolean) {
        stopRepeat()
        suggestionsPopup?.dismiss()
        super.onFinishInputView(finishingInput)
    }
}
