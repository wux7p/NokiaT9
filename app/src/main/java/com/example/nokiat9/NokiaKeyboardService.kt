package com.example.nokiat9

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.sin

class NokiaKeyboardService : InputMethodService() {
class NokiaKeyboardService : InputMethodService() {

    private val keyMap = mapOf(
        "1" to listOf(".", ",", "?", "!", "1", "-", "@", ":", ";", "(", ")", "/"),
        "2" to listOf("а", "б", "в", "г", "2", "a", "b", "c"),
        "3" to listOf("д", "е", "ё", "ж", "з", "3", "d", "e", "f"),
        "4" to listOf("и", "й", "к", "л", "4", "g", "h", "i"),
        "5" to listOf("м", "н", "о", "п", "5", "j", "k", "l"),
        "6" to listOf("р", "с", "т", "у", "6", "m", "n", "o"),
        "7" to listOf("ф", "х", "ц", "ч", "7", "p", "q", "r", "s"),
        "8" to listOf("ш", "щ", "ъ", "ы", "8", "t", "u", "v"),
        "9" to listOf("ь", "э", "ю", "я", "9", "w", "x", "y", "z"),
        "*" to listOf("*", "+", "=", "<", ">", "%", "&", "$"),
        "0" to listOf(" ", "0", "\n"),
        "#" to listOf("#")
    )

    private var caseMode = 0
    private var muted = false
    private var pendingKey: String? = null
    private var pendingIndex = 0
    private val handler = Handler(Looper.getMainLooper())
    private val commitRunnable = Runnable { commitPending() }

    private lateinit var screenLayout: LinearLayout
    private lateinit var statusView: TextView
    private lateinit var previewView: TextView
    private var toneGen: ToneGenerator? = null
    private var alarmGen: ToneGenerator? = null

    private val limitMs = 10 * 1000L
    private var accumulatedActiveMs = 0L
    private var screenOnStartMs = 0L
    private var isScreenOn = false
    private var isAlarmActive = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> {
                    if (!isScreenOn) {
                        isScreenOn = true
                        screenOnStartMs = SystemClock.elapsedRealtime()
                    }
                }
                Intent.ACTION_SCREEN_OFF -> {
                    if (isScreenOn) {
                        accumulatedActiveMs += SystemClock.elapsedRealtime() - screenOnStartMs
                        isScreenOn = false
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        try {
            toneGen = ToneGenerator(AudioManager.STREAM_SYSTEM, 45)
            alarmGen = ToneGenerator(AudioManager.STREAM_ALARM, 100)
        } catch (e: Exception) {}

        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isScreenOn = pm?.isInteractive ?: true
        if (isScreenOn) screenOnStartMs = SystemClock.elapsedRealtime()

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(screenReceiver, filter)
    }

    private fun isTimeExceeded(): Boolean {
        val current = if (isScreenOn) (SystemClock.elapsedRealtime() - screenOnStartMs) else 0L
        return (accumulatedActiveMs + current) >= limitMs
    }

    override fun onCreateInputView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#232B3B"))
            setPadding(dp(12), dp(10), dp(12), dp(14))
        }

        screenLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = createScreenBg("#9BBC0F")
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

        statusView = TextView(this).apply {
            setTextColor(Color.parseColor("#0F380F"))
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            text = "NOKIA | Абв"
        }

        previewView = TextView(this).apply {
            setTextColor(Color.parseColor("#0F380F"))
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        screenLayout.addView(statusView)
        screenLayout.addView(previewView)
        root.addView(screenLayout, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 4f
        }

        navRow.addView(createSysBtn("Регистр", "#4A6FA5", Color.WHITE) {
            commitPending()
            caseMode = (caseMode + 1) % 4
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
            LinearLayout.LayoutParams.MATCH_PARENT, dp(40)
        ).apply { bottomMargin = dp(8) })

        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("*", "0", "#")
        )

        for (rowKeys in rows) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                weightSum = 3f
            }
            for (k in rowKeys) row.addView(createDigitKey(k))
            root.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
            ).apply { bottomMargin = dp(6) })
        }

        updateStatus()
        return root
    }

    private fun createScreenBg(hexColor: String): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(hexColor))
            cornerRadius = dp(8).toFloat()
            setStroke(dp(3), Color.parseColor("#5C6678"))
        }
    }

    private fun createSysBtn(
        label: String, bgHex: String, textColor: Int,
        onLong: (() -> Unit)? = null, onClick: () -> Unit
    ): Button {
        return Button(this).apply {
            text = label
            setTextColor(textColor)
            setTypeface(null, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            isAllCaps = false
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                setMargins(dp(3), 0, dp(3), 0)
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
            text = key
            setTextColor(Color.parseColor("#18202C"))
            setTypeface(null, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6EBF2"))
                cornerRadius = dp(14).toFloat()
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

    private fun handleKeyPress(key: String) {
        if (key == "#") {
            commitPending()
            caseMode = (caseMode + 1) % 4
            updateStatus()
            return
        }
        if (caseMode == 3 && key in "0".."9") {
            currentInputConnection?.commitText(key, 1)
            return
        }
        val chars = keyMap[key] ?: return
handler.removeCallbacks(commitRunnable)
        if (pendingKey == key) {
            pendingIndex = (pendingIndex + 1) % chars.size
        } else {
            commitPending()
            pendingKey = key
            pendingIndex = 0
        }
        val formatted = formatChar(chars[pendingIndex])
        previewView.text = "[$formatted]"
        currentInputConnection?.setComposingText(formatted, 1)
        handler.postDelayed(commitRunnable, 850)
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
        val chars = keyMap[key] ?: return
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
        if (isAlarmActive) return
        val modeText = when (caseMode) {
            0 -> "Абв"
            1 -> "абв"
            2 -> "АБВ"
            else -> "123"
        }
        val muteText = if (muted) " | БЕЗ ЗВУКА" else ""
        statusView.text = "NOKIA | $modeText$muteText"
    }

    private fun feedback() {
        val vib = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib?.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vib?.vibrate(25)
        }
        if (isTimeExceeded()) {
            triggerAlarm()
            return
        }
        if (!muted) {
            try {
                toneGen?.startTone(ToneGenerator.TONE_PROP_BEEP, 40)
            } catch (e: Exception) {}
        }
    }

        private fun triggerAlarm() {
        if (isAlarmActive) return
        isAlarmActive = true
        if (::screenLayout.isInitialized) {
            screenLayout.background = createScreenBg("#D92626")
            statusView.setTextColor(Color.WHITE)
            statusView.text = "ТРЕВОГА!"
        }
        Thread {
            try {
                val sr = 16000
                val total = sr * 10
                val track = AudioTrack(
                    AudioManager.STREAM_ALARM, sr,
                    AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    4096, AudioTrack.MODE_STREAM
                )
                track.play()
                val buf = ShortArray(512)
                var phase = 0.0
                var i = 0
                while (i < total) {
                    val n = minOf(buf.size, total - i)
                    for (j in 0 until n) {
                        val t = (i + j).toDouble() / sr
                        val wave = 0.5 * (1.0 - kotlin.math.cos(2.0 * Math.PI * 0.3 * t))
                        val freq = 350.0 + 600.0 * wave
                        phase += 2.0 * Math.PI * freq / sr
                        buf[j] = (sin(phase) * 30000).toInt().toShort()
                    }
                    track.write(buf, 0, n)
                    i += n
                }
                track.stop()
                track.release()
            } catch (e: Exception) {}
            handler.post {
                isAlarmActive = false
                if (::screenLayout.isInitialized) {
                    screenLayout.background = createScreenBg("#9BBC0F")
                    statusView.setTextColor(Color.parseColor("#0F380F"))
                    updateStatus()
                }
            }
        }.start()
    }

            private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics
        ).toInt()
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(screenReceiver)
        } catch (e: Exception) {}
        toneGen?.release()
        alarmGen?.release()
        super.onDestroy()
    }
}
