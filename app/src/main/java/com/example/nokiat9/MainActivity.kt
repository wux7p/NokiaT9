package com.example.nokiat9

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 80, 48, 48)
        }
        layout.addView(TextView(this).apply {
            text = "Клавиатура Nokia 3310 T9\n\n1. Нажми кнопку ниже и включи Nokia 3310 T9.\n2. В Telegram нажми на значок клавиатуры внизу экрана."
            textSize = 16f
        })
        layout.addView(Button(this).apply {
            text = "Открыть настройки клавиатуры"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }
        })
        setContentView(layout)
    }
}
