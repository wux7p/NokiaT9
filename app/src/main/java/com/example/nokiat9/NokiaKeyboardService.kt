package com.example.nokiat9

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class NokiaKeyboardService : InputMethodService() {

    private val ruKeyMap = mapOf(
        "1" to listOf("а", "б", "в", "г"),
        "2" to listOf("д", "е", "ё", "ж"),
        "3" to listOf("з", "и", "й", "к"),
        "4" to listOf("л", "м", "н", "о"),
        "5" to listOf("п", "р", "с", "т"),
        "6" to listOf("у", "ф", "х", "ц"),
        "7" to listOf("ч", "ш", "щ", "ъ"),
        "8" to listOf("ы", "ь", "э"),
        "9" to listOf("ю", "я"),
        "*" to listOf(".", ",", "?", "!", "-", ":", ";", "\"", "(", ")"),
        "0" to listOf(" ", "0", "\n"),
        "#" to listOf("+", "=", "/", "@", "%", "$", "&", "*", "#")
    )

    private val enKeyMap = mapOf(
        "1" to listOf("a", "b", "c"),
        "2" to listOf("d", "e", "f"),
        "3" to listOf("g", "h", "i"),
        "4" to listOf("j", "k", "l"),
        "5" to listOf("m", "n", "o"),
        "6" to listOf("p", "q", "r"),
        "7" to listOf("s", "t", "u"),
        "8" to listOf("v", "w", "x"),
        "9" to listOf("y", "z"),
        "*" to listOf(".", ",", "?", "!", "-", ":", ";", "\"", "(", ")"),
        "0" to listOf(" ", "0", "\n"),
        "#" to listOf("+", "=", "/", "@", "%", "$", "&", "*", "#")
    )

    private var isRussian = true
    private var caseMode = 0
    private var muted = false
    private var pendingKey: String? = null
    private var pendingIndex = 0

    private val handler = Handler(Looper.getMainLooper())
    private val commitRunnable = Runnable { commitPending() }

    private lateinit var statusView: TextView
    private lateinit var previewView: TextView
    private val digitButtons = mutableMapOf<String, Button>()
    private var toneGen: ToneGenerator? = null

    override fun onCreate() {
        super.onCreate()
        try {
            toneGen = ToneGenerator(AudioManager.STREAM_SYSTEM, 45)
        } catch (_: Exception) {}
    }

    override fun onCreateInputView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#232B3B"))
            setPadding(dp(10), dp(8), dp(10), dp(12))
        }

        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#9BBC0F"))
                cornerRadius = dp(8).toFloat()
                setStroke(dp(3), Color.parseColor("#5C6678"))
            }
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }

        statusView = TextView(this).apply {
            setTextColor(Color.parseColor("#0F380F"))
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }

        previewView = TextView(this).apply {
            setTextColor(Color.parseColor("#0F380F"))
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        screen.addView(statusView)
        screen.addView(previewView)
        root.addView(screen, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })

        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 5f
        }

        navRow.addView(createSysBtn("Регистр", "#4A6FA5", Color.WHITE) {
            commitPending()
            caseMode = (caseMode + 1) % 4
            updateStatus()
        })
        navRow.addView(createSysBtn("RU/EN", "#4A6FA5", Color.WHITE) {
            commitPending()
            isRussian = !isRussian
            updateKeyHints()
            updateStatus()
        })
        navRow.addView(createSysBtn("◄", "#D9DEE8", Color.parseColor("#18202C")) {
            commitPending()
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
        })
        navRow.addView(createSysBtn("►", "#D9DEE8", Color.parseColor("#18202C")) {
            if (pendingKey != null) commitPending()
            else sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT)
        })
        navRow.addView(createSysBtn("C", "#D9DEE8", Color.parseColor("#18202C"), onLong = {
            pendingKey = null
            handler.removeCallbacks(commitRunnable)
            currentInputConnection?.deleteSurroundingText(1000, 1000)
            previewView.text = ""
        }) {
            if (pendingKey != null) {
                pendingKey = null
                handler.removeCallbacks(commitRunnable)
                previewView.text = ""
            } else {
                currentInputConnection?.deleteSurroundingText(1, 0)
            }
        })

        root.addView(navRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(38)
        ).apply { bottomMargin = dp(8) })
val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("*", "0", "#")
        )

        digitButtons.clear()
        for (rowKeys in rows) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 3f
            }
            for (k in rowKeys) {
                val btn = createDigitKey(k)
                digitButtons[k] = btn
                row.addView(btn)
            }
            root.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
            ).apply { bottomMargin = dp(6) })
        }

        updateKeyHints()
        updateStatus()
        return root
    }

    private fun createSysBtn(
        label: String, bgHex: String, textColor: Int,
        onLong: (() -> Unit)? = null, onClick: () -> Unit
    ): Button {
        return Button(this).apply {
            text = label
            setTextColor(textColor)
            setTypeface(null, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            isAllCaps = false
            setPadding(dp(2), 0, dp(2), 0)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(10).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                setMargins(dp(2), 0, dp(2), 0)
            }
            setOnClickListener {
                feedback()
                onClick()
            }
            if (onLong != null) {
                setOnLongClickListener {
                    feedback()
                    onLong()
                    true
                }
            }
        }
    }

    private fun createDigitKey(key: String): Button {
        return Button(this).apply {
            setTextColor(Color.parseColor("#18202C"))
            setTypeface(null, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isAllCaps = false
            setPadding(dp(2), dp(2), dp(2), dp(2))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6EBF2"))
                cornerRadius = dp(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                setMargins(dp(4), 0, dp(4), 0)
            }
            setOnClickListener {
                feedback()
                handleKeyPress(key)
            }
            setOnLongClickListener {
                feedback()
                handleLongPress(key)
                true
            }
        }
    }

    private fun updateKeyHints() {
        val currentMap = if (isRussian) ruKeyMap else enKeyMap
        for ((key, btn) in digitButtons) {
            val hint = when (key) {
                "0" -> "пробел"
                "*" -> ".,?!"
                "#" -> "+=@*"
                else -> currentMap[key]?.joinToString("")?.uppercase() ?: ""
            }
            btn.text = "$key\n$hint"
        }
    }

    private fun handleKeyPress(key: String) {
        if (caseMode == 3 && key in "0".."9") {
            currentInputConnection?.commitText(key, 1)
            return
        }

        val currentMap = if (isRussian) ruKeyMap else enKeyMap
        val chars = currentMap[key] ?: return
        handler.removeCallbacks(commitRunnable)

        if (pendingKey == key) {
            pendingIndex = (pendingIndex + 1) % chars.size
        } else {
            commitPending()
            pendingKey = key
            pendingIndex = 0
        }

        val rawChar = chars[pendingIndex]
        val formatted = formatChar(rawChar)
        previewView.text = "[$formatted]"
        currentInputConnection?.setComposingText(formatted, 1)
        handler.postDelayed(commitRunnable, 500)
    }

    private fun handleLongPress(key: String) {
        handler.removeCallbacks(commitRunnable)
        pendingKey = null
        previewView.text = ""
        currentInputConnection?.finishComposingText()

        if (key == "#") {
            muted = !muted
            updateStatus()
        } else {
            currentInputConnection?.commitText(key, 1)
        }
    }

    private fun commitPending() {
        val key = pendingKey ?: return
        val currentMap = if (isRussian) ruKeyMap else enKeyMap
        val chars = currentMap[key] ?: return
        val formatted = formatChar(chars[pendingIndex])
        currentInputConnection?.commitText(formatted, 1)
        pendingKey = null
        previewView.text = ""
        if (caseMode == 0 && formatted.any { it.isLetter() }) {
            caseMode = 1
            updateStatus()
        } else if (formatted in listOf(".", "!", "?")) {
            caseMode = 0
            updateStatus()
        }
    }

    private fun formatChar(ch: String): String {
        return when (caseMode) {
            0, 2 -> ch.uppercase()
            else -> ch.lowercase()
        }
    }

    private fun updateStatus() {
        val langText = if (isRussian) "RU" else "EN"
        val modeText = when (caseMode) {
            0 -> "Абв"
            1 -> "абв"
            2 -> "АБВ"
            else -> "123"
        }
        val muteText = if (muted) " | БЕЗ ЗВУКА" else ""
        statusView.text = "NOKIA | $langText | $modeText$muteText"
    }

    private fun feedback() {
        val vib = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib?.vibrate(VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vib?.vibrate(20)
        }
        if (!muted) {
            try {
                toneGen?.startTone(ToneGenerator.TONE_PROP_BEEP, 35)
            } catch (_: Exception) {}
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics
        ).toInt()
    }

    override fun onDestroy() {
        toneGen?.release()
        super.onDestroy()
    }
}
