package com.example.a13assistant

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var messages: LinearLayout
    private lateinit var input: EditText
    private lateinit var status: TextView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val requestAudioCode = 41
    private val speechCode = 42
    private val prefs by lazy { getSharedPreferences("ai_amir_chat", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildInterface()
        restoreHistory()
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            val r = tts?.setLanguage(Locale("fa", "IR"))
            ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(14), dp(12), dp(14), dp(10))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val title = TextView(this).apply {
            text = "AI Amir"
            textSize = 23f
            gravity = Gravity.CENTER_VERTICAL
        }
        val clear = Button(this).apply {
            text = "گفت‌وگوی جدید"
            isAllCaps = false
            setOnClickListener { newChat() }
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(52), 1f))
        header.addView(clear, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))

        val scroll = ScrollView(this).apply { isFillViewport = true }
        messages = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(2), dp(8), dp(2), dp(8))
        }
        scroll.addView(messages)

        status = TextView(this).apply {
            text = "آماده‌ام؛ پیام بده یا فرمان صوتی را بزن."
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(5))
        }
        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
        }
        input = EditText(this).apply {
            hint = "پیامت را بنویس…"
            textSize = 16f
            setSingleLine(true)
            gravity = Gravity.CENTER_VERTICAL or Gravity.RIGHT
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEND) { sendMessage(); true } else false
            }
        }
        val voice = Button(this).apply {
            text = "صدا"
            isAllCaps = false
            setOnClickListener { startVoiceInput() }
        }
        val send = Button(this).apply {
            text = "ارسال"
            isAllCaps = false
            setOnClickListener { sendMessage() }
        }
        composer.addView(input, LinearLayout.LayoutParams(0, dp(54), 1f))
        composer.addView(voice, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52)))
        composer.addView(send, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(52)))
        root.addView(header, matchWrap())
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(status, matchWrap())
        root.addView(composer, matchWrap())
        setContentView(root)
    }

    private fun sendMessage() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText("")
        addMessage("شما", text)
        handleMessage(text)
    }

    private fun handleMessage(text: String) {
        val c = normalize(text)
        val reply = when {
            has(c, "وای فای", "وایفای", "wifi") -> openSettings(Settings.ACTION_WIFI_SETTINGS, "صفحه تنظیمات وای‌فای را باز کردم.")
            has(c, "بلوتوث", "bluetooth") -> openSettings(Settings.ACTION_BLUETOOTH_SETTINGS, "صفحه تنظیمات بلوتوث را باز کردم.")
            has(c, "تنظیمات", "ستینگ", "settings") -> openSettings(Settings.ACTION_SETTINGS, "تنظیمات گوشی را باز کردم.")
            has(c, "دسترسی کمکی", "accessibility") -> openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS, "تنظیمات دسترسی کمکی را باز کردم.")
            has(c, "صفحه اصلی", "برو خانه", "هوم") -> try {
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); "به صفحه اصلی رفتی."
            } catch (_: Exception) { "نتوانستم صفحه اصلی را باز کنم." }
            has(c, "کمک", "چه کار", "دستورها") ->
                "فعلاً می‌توانم تنظیمات گوشی، وای‌فای، بلوتوث، صفحه اصلی و بازکردن برنامه‌های نصب‌شده را انجام بدهم. برای فرمان صوتی دکمه صدا را بزن."
            has(c, "باز کن", "اجرا کن") -> launchApp(c)
            else -> "پیامت را دریافت کردم. پاسخ‌گویی آزاد با مدل هوش مصنوعی هنوز به سرور متصل نشده است؛ اما فرمان‌های پشتیبانی‌شده گوشی را اجرا می‌کنم."
        }
        addMessage("امیر", reply)
        speak(reply)
    }

    private fun openSettings(action: String, success: String): String = try {
        startActivity(Intent(action)); success
    } catch (_: Exception) { "این صفحه تنظیمات در این نسخه اندروید در دسترس نیست." }

    private fun launchApp(command: String): String {
        val name = command.replace("لطفا", "").replace("لطفاً", "")
            .replace("برنامه", "").replace("باز کن", "").replace("اجرا کن", "").trim()
        if (name.isBlank()) return "نام برنامه را هم بگو؛ مثلاً دوربین را باز کن."
        return try {
            val launcher = packageManager.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL
            )
            val match = launcher.firstOrNull {
                val label = normalize(it.loadLabel(packageManager).toString())
                label.contains(name) || name.contains(label)
            }
            if (match == null) "برنامه‌ای با این نام پیدا نکردم."
            else {
                val launch = packageManager.getLaunchIntentForPackage(match.activityInfo.packageName)
                if (launch == null) "امکان اجرای این برنامه وجود ندارد."
                else { startActivity(launch); "برنامه را باز کردم." }
            }
        } catch (_: Exception) { "نتوانستم آن برنامه را اجرا کنم." }
    }

    private fun addMessage(who: String, body: String, save: Boolean = true) {
        val bubble = TextView(this).apply {
            text = "$who\n$body"
            textSize = 15f
            gravity = Gravity.RIGHT
            setTextColor(0xFF202124.toInt())
            setPadding(dp(13), dp(10), dp(13), dp(10))
            setBackgroundColor(if (who == "شما") 0xFFE8F0FE.toInt() else 0xFFF1F3F4.toInt())
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(8)
        messages.addView(bubble, lp)
        if (save) {
            val old = prefs.getString("history", "").orEmpty()
            val line = android.util.Base64.encodeToString("$who\t$body".toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
            prefs.edit().putString("history", if (old.isEmpty()) line else "$old\n$line").apply()
        }
        messages.post { (messages.parent as? ScrollView)?.fullScroll(View.FOCUS_DOWN) }
    }

    private fun restoreHistory() {
        val history = prefs.getString("history", "").orEmpty()
        if (history.isBlank()) {
            addMessage("امیر", "سلام! من AI Amir هستم. پیام بنویس یا یکی از فرمان‌های پشتیبانی‌شده را بگو.", false)
            return
        }
        history.split('\n').takeLast(150).forEach { line ->
            try {
                val decoded = String(android.util.Base64.decode(line, android.util.Base64.DEFAULT), Charsets.UTF_8)
                val pair = decoded.split('\t', limit = 2)
                if (pair.size == 2) addMessage(pair[0], pair[1], false)
            } catch (_: Exception) { }
        }
    }

    private fun newChat() {
        messages.removeAllViews()
        prefs.edit().remove("history").apply()
        addMessage("امیر", "گفت‌وگوی تازه شروع شد. چه کاری انجام بدهم؟", false)
    }

    private fun startVoiceInput() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), requestAudioCode)
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "پیام یا فرمان خود را بگویید")
        }
        try { startActivityForResult(intent, speechCode) }
        catch (_: ActivityNotFoundException) { showStatus("سرویس تشخیص گفتار روی گوشی در دسترس نیست.") }
    }

    @Deprecated("Handled for compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == speechCode && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) { addMessage("شما", spoken); handleMessage(spoken) }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == requestAudioCode) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startVoiceInput()
            else showStatus("برای فرمان صوتی باید اجازه میکروفون بدهی.")
        }
    }

    private fun speak(text: String) { if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ai-amir-reply") }
    private fun has(text: String, vararg words: String) = words.any { text.contains(it) }
    private fun normalize(s: String) = s.lowercase(Locale.ROOT).replace('ي', 'ی').replace('ك', 'ک')
        .replace("‌", " ").replace(Regex("\\s+"), " ").trim()
    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun showStatus(s: String) { status.text = s; Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}