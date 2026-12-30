package com.krish.phonefinder

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class SecurityVerificationActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val reason = intent.getStringExtra(AutomaticLostModeReceiver.EXTRA_REASON)
            ?: getSharedPreferences(AutomaticLostModeReceiver.PREFS, MODE_PRIVATE)
                .getString(AutomaticLostModeReceiver.KEY_REASON, "Security event")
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
            setPadding(0, 18, 0, 22)
        }
        val code = EditText(this).apply {
            hint = "Security Code"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9AA8BC.toInt())
        }
        val verify = Button(this).apply { text = "Verify Security Code" }
        root.addView(title)
        root.addView(detail)
        root.addView(code, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        root.addView(verify)
        setContentView(root)

        verify.setOnClickListener {
            val entered = code.text.toString()
            if (LocalSecurityCodeStore.verify(this, entered)) {
                AutomaticLostModeReceiver.cancelPending(this)
                Toast.makeText(this, "Verified. Automatic Lost Mode cancelled.", Toast.LENGTH_LONG).show()
                finish()
            } else {
                AutomaticLostModeReceiver.activateLostMode(this)
                Toast.makeText(this, "Incorrect code. Lost Mode activated.", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }
}
