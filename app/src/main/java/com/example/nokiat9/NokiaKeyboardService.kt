package com.example.nokiat9

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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

    private val limitMs = 15 * 60 * 1000L
    private var accumulatedActiveMs = 0L
    private var screenOnStartMs = 0L
    private var isScreenOn = false

    @Volatile
    private var isSirenPlaying = false
    private var activeTrack: AudioTrack? = null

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
        } catch (e: Exception) {
        }

        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isScreenOn = pm?.isInteractive ?: true
        if (isScreenOn) {
            screenOnStartMs = SystemClock.elapsedRealtime()
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(screenReceiver, filter)
    }

    private fun isTimeExceeded(): Boolean {
        val currentSession = if (isScreenOn) (SystemClock.elapsedRealtime() - screenOnStartMs) else 0L
        return (accumulatedActiveMs + currentSession) >= limitMs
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
        root.addView(
            screenLayout,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        )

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

        root.addView(
            navRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(40)
            ).apply { bottomMargin = dp(8) }
        )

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
            for (k in rowKeys) {
                row.addView(createDigitKey(k))
            }
            root.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(48)
                ).apply { bottomMargin = dp(6) }
            )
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
        label: String,
        bgHex: String,
        textColor: Int,
        onLong: (() -> Unit)? = null,
        onClick: () -> Unit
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
OP_BEEP, 40)
} catch (e: Exception) {
}
}
}
private fun startAirRaidSiren() {
if (isSirenPlaying) return
isSirenPlaying = true
handler.post {
if (::screenLayout.isInitialized) {
screenLayout.background = createScreenBg("#D92626")
statusView.setTextColor(Color.WHITE)
statusView.text = "ТРЕВОГА!"
}
}
Thread {
val sampleRate = 22050
val durationSec = 10
val totalSamples = sampleRate * durationSec
val bufferSize = AudioTrack.getMinBufferSize(
sampleRate,
AudioFormat.CHANNEL_OUT_MONO,
AudioFormat.ENCODING_PCM_16BIT
).coerceAtLeast(4096)
try {
val track = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
AudioTrack.Builder()
.setAudioAttributes(
AudioAttributes.Builder()
.setUsage(AudioAttributes.USAGE_ALARM)
.setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
.build()
)
.setAudioFormat(
AudioFormat.Builder()
.setEncoding(AudioFormat.ENCODING_PCM_16BIT)
.setSampleRate(sampleRate)
.setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
.build()
)
.setBufferSizeInBytes(bufferSize)
.setTransferMode(AudioTrack.MODE_STREAM)
.build()
} else {
@Suppress("DEPRECATION")
AudioTrack(
AudioManager.STREAM_ALARM,
sampleRate,
AudioFormat.CHANNEL_OUT_MONO,
AudioFormat.ENCODING_PCM_16BIT,
bufferSize,
AudioTrack.MODE_STREAM
)
}
activeTrack = track
track.play()
val chunk = ShortArray(1024)
var phase = 0.0
var written = 0
while (written < totalSamples && isSirenPlaying) {
val count = minOf(chunk.size, totalSamples - written)
for (i in 0 until count) {
val t = (written + i).toDouble() / sampleRate
val lfo = 0.5 * (1.0 - cos(2.0 * PI * 0.3 * t))
val freq = 380.0 + 570.0 * lfo
phase += 2.0 * PI * freq / sampleRate
if (phase > 2.0 * PI) phase -= 2.0 * PI
val raw = 0.75 * sin(phase) + 0.25 * sin(2.0 * phase)
chunk[i] = (raw * Short.MAX_VALUE * 0.95).toInt().toShort()
}
track.write(chunk, 0, count)
written += count
}
track.stop()
track.release()
} catch (e: Exception) {
} finally {
activeTrack = null
isSirenPlaying = false
handler.post {
if (::screenLayout.isInitialized) {
screenLayout.background = createScreenBg("#9BBC0F")
statusView.setTextColor(Color.parseColor("#0F380F"))
updateStatus()
}
}
}
}.start()
}
private fun dp(value: Int): Int {
return TypedValue.applyDimension(
TypedValue.COMPLEX_UNIT_DIP,
value.toFloat(),
resources.displayMetrics
).toInt()
}
override fun onDestroy() {
isSirenPlaying = false
try {
activeTrack?.stop()
activeTrack?.release()
} catch (e: Exception) {
}
try {
unregisterReceiver(screenReceiver)
} catch (e: Exception) {
}
toneGen?.release()
super.onDestroy()
}
}
