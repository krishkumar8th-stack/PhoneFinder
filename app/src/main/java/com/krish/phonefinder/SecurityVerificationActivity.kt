package com.krish.phonefinder

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class SecurityVerificationActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var expired = false
    private lateinit var countdown: TextView
    private lateinit var verify: Button

    private val countdownTask = object : Runnable {
        override fun run() {
            if (isFinishing) return
            val prefs = getSharedPreferences(AutomaticLostModeReceiver.PREFS, MODE_PRIVATE)
            val deadline = prefs.getLong(AutomaticLostModeReceiver.KEY_DEADLINE, 0L)
            val remaining = deadline - System.currentTimeMillis()

            if (deadline == 0L || remaining <= 0L) {
                expireAndActivate()
                return
            }

            countdown.text = "Time remaining: ${(remaining + 999L) / 1000L}s"
            verify.isEnabled = true
            handler.postDelayed(this, 250L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences(AutomaticLostModeReceiver.PREFS, MODE_PRIVATE)
        if (!prefs.getBoolean(AutomaticLostModeReceiver.KEY_PENDING, false)) {
            finish()
            return
        }

        val reason = intent.getStringExtra(AutomaticLostModeReceiver.EXTRA_REASON)
            ?: prefs.getString(AutomaticLostModeReceiver.KEY_REASON, "Security event")
            ?: "Security event"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 36, 32, 36)
            setBackgroundColor(0xFF0B1220.toInt())
        }
        val title = TextView(this).apply {
            text = "Verify it's you"
            textSize = 25f
            setTextColor(0xFFFFFFFF.toInt())
        }
        val detail = TextView(this).apply {
            text = "$reason detected. Enter your Security Code within 60 seconds to cancel Lost Mode."
            textSize = 16f
            setTextColor(0xFFD5DEEA.toInt())
            setPadding(0, 18, 0, 12)
        }
        countdown = TextView(this).apply {
            textSize = 17f
            setTextColor(0xFFFFC857.toInt())
            setPadding(0, 0, 0, 18)
        }
        val code = EditText(this).apply {
            hint = "Security Code"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9AA8BC.toInt())
        }
        verify = Button(this).apply { text = "Verify Security Code" }

        root.addView(title)
        root.addView(detail)
        root.addView(countdown)
        root.addView(code, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        root.addView(verify)
        setContentView(root)

        verify.setOnClickListener {
            val deadline = prefs.getLong(AutomaticLostModeReceiver.KEY_DEADLINE, 0L)
            if (expired || deadline == 0L || System.currentTimeMillis() >= deadline) {
                expireAndActivate()
                return@setOnClickListener
            }

            if (LocalSecurityCodeStore.verify(this, code.text.toString())) {
                AutomaticLostModeReceiver.cancelPending(this)
                Toast.makeText(this, "Verified. Automatic Lost Mode cancelled.", Toast.LENGTH_LONG).show()
                finish()
            } else {
                AutomaticLostModeReceiver.activateLostMode(this)
                Toast.makeText(this, "Incorrect code. Lost Mode activated.", Toast.LENGTH_LONG).show()
                finish()
            }
        }

        handler.post(countdownTask)
    }

    private fun expireAndActivate() {
        if (expired) return
        expired = true
        verify.isEnabled = false
        AutomaticLostModeReceiver.activateLostMode(this)
        Toast.makeText(this, "Time expired. Lost Mode activated.", Toast.LENGTH_LONG).show()
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacks(countdownTask)
        super.onDestroy()
    }
}
