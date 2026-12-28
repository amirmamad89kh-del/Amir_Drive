package com.example.a13assistant

import android.Manifest
import android.app.Activity
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.app.AlertDialog
import android.app.role.RoleManager
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.Telephony
import android.database.Cursor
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
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var messages: LinearLayout
    private lateinit var input: EditText
    private lateinit var status: TextView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val requestAudioCode = 41
    private val requestCameraCode = 44
    private val requestSmsReadCode = 45
    private var requestedTorchState: Boolean? = null
    private val speechCode = 42
    private val imagePickCode = 51
    private val filePickCode = 52
    private val managerCode = "Amir1405"
    private val prefs by lazy { getSharedPreferences("ai_amir_chat", MODE_PRIVATE) }
    private var activeChatId: String = "default"
    private var pendingBluetoothAction: String = ""
    private val aiExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var aiModelLoaded = false
    private val modelFileName = "amir-qwen2.5-3b-q4km.gguf"
    private val modelUrl = "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf"
    private val downloadPrefs by lazy { getSharedPreferences("amir_ai_engine", MODE_PRIVATE) }
    private val modelDownloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id != downloadPrefs.getLong("model_download_id", -1L)) return
            val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val cursor = manager.query(DownloadManager.Query().setFilterById(id))
            cursor?.use {
                if (it.moveToFirst()) {
                    val result = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    downloadPrefs.edit().putLong("model_download_id", 0L).apply()
                    if (result == DownloadManager.STATUS_SUCCESSFUL) showStatus("مدل Amir AI دانلود شد؛ حالا دوباره سؤالت را بفرست.")
                    else showStatus("دانلود مدل کامل نشد. اینترنت و فضای خالی را بررسی کن.")
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        val downloadFilter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(modelDownloadReceiver, downloadFilter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(modelDownloadReceiver, downloadFilter)
        migrateChatStorage()
        showEntryScreen()
        if (intent?.action == Intent.ACTION_ASSIST) window.decorView.post { startVoiceInput() }
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            val r = tts?.setLanguage(Locale("fa", "IR"))
            ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    private fun showEntryScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(26), dp(20), dp(26), dp(24))
            setBackgroundColor(android.graphics.Color.rgb(13, 17, 25))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val brand = TextView(this).apply {
            text = "AI Amir"
            textSize = 25f
            setTextColor(android.graphics.Color.WHITE)
        }
        val spacer = View(this)
        val more = Button(this).apply {
            text = "⋮"
            textSize = 25f
            isAllCaps = false
            setTextColor(android.graphics.Color.WHITE)
            background = roundedBackground(android.graphics.Color.rgb(38, 45, 59), 24)
            setOnClickListener { showEntrySettings(this) }
            contentDescription = "Settings"
        }
        top.addView(brand, LinearLayout.LayoutParams(0, dp(52), 1f))
        top.addView(spacer, LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(more, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)))

        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val heading = TextView(this).apply {
            text = "Welcome to AI Amir"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.WHITE)
        }
        val caption = TextView(this).apply {
            text = "Create an account to get started"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.LTGRAY)
        }
        val register = Button(this).apply {
            text = "Register"
            textSize = 17f
            isAllCaps = false
            setTextColor(android.graphics.Color.WHITE)
            background = roundedBackground(android.graphics.Color.rgb(65, 105, 225), 32)
            setOnClickListener {
                val userId = prefs.getString("amir_user_id", null) ?: java.util.UUID.randomUUID().toString().also {
                    prefs.edit().putString("amir_user_id", it).apply()
                }
                prefs.edit().putString("amir_account_type", "individual").apply()
                buildChatInterface()
                restoreHistory()
            }
        }
        center.addView(heading, matchWrap())
        center.addView(caption, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))
        center.addView(register, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)).apply {
            topMargin = dp(24)
            leftMargin = dp(12)
            rightMargin = dp(12)
        })
        root.addView(center, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun showEntrySettings(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add("Settings").setOnMenuItemClickListener {
                showManagerCodeDialog()
                true
            }
        }.show()
    }

    private fun showManagerCodeDialog() {
        val codeInput = EditText(this).apply {
            hint = "Manager access code"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            textDirection = View.TEXT_DIRECTION_LTR
        }
        AlertDialog.Builder(this)
            .setTitle("Manager access")
            .setMessage("Enter your private manager code.")
            .setView(codeInput)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ ->
                if (codeInput.text.toString().trim() == managerCode) {
                    showManagerDashboard()
                } else {
                    Toast.makeText(this, "Incorrect manager code.", Toast.LENGTH_SHORT).show()
                }
            }.show()
    }

    private fun showManagerDashboard() {
        val options = arrayOf(
            "تنظیم اتصال هوش مصنوعی",
            "وضعیت موتور هوش مصنوعی",
            "اطلاعات خرید اشتراک",
            "درباره پنل مدیریت"
        )
        AlertDialog.Builder(this)
            .setTitle("پنل مدیریت AI Amir")
            .setMessage("دسترسی مدیر تأیید شد. یک بخش را انتخاب کن:")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showGeminiSettings()
                    1 -> showAiEngineInfo()
                    2 -> showSubscriptionInfo()
                    3 -> AlertDialog.Builder(this)
                        .setTitle("امکانات پنل مدیریت")
                        .setMessage("در این نسخه، تنظیم اتصال هوش مصنوعی و بررسی وضعیت موتور در دسترس است. مدیریت کاربران و تمدید اشتراک پس از راه‌اندازی سرور مدیریت فعال می‌شود.")
                        .setPositiveButton("باشه", null)
                        .show()
                }
            }
            .setNegativeButton("بستن", null)
            .show()
    }

    private fun roundedBackground(color: Int, radiusDp: Int): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun buildChatInterface() {
        val bg = android.graphics.Color.rgb(33, 33, 33)
        val panel = android.graphics.Color.rgb(48, 48, 48)
        val textColor = android.graphics.Color.rgb(236, 236, 236)
        val muted = android.graphics.Color.rgb(170, 170, 170)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(14), dp(8), dp(14), dp(10))
            setBackgroundColor(bg)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(2), 0, dp(2), dp(4))
        }
        val title = TextView(this).apply {
            text = "AI Amir"
            textSize = 20f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(textColor)
        }
        val newChat = TextView(this).apply {
            text = "＋"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(textColor)
            background = roundedBackground(panel, 24)
            contentDescription = "گفت‌وگوی جدید"
            setOnClickListener { newChat() }
        }
        val menu = TextView(this).apply {
            text = "⋮"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(textColor)
            background = roundedBackground(panel, 24)
            contentDescription = "منوی بیشتر"
            setOnClickListener { showMainMenu(this) }
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(48), 1f))
        header.addView(newChat, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(8) })
        header.addView(menu, LinearLayout.LayoutParams(dp(42), dp(42)))
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(8))
        }
        messages = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(2), dp(8), dp(2), dp(8))
        }
        scroll.addView(messages)
        status = TextView(this).apply {
            text = "آماده‌ام؛ پیام خود را بنویس."
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(muted)
            setPadding(dp(4), dp(5), dp(4), dp(7))
        }
        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(5), dp(7), dp(5))
            background = roundedBackground(panel, 28)
        }
        val attach = TextView(this).apply {
            text = "+"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(textColor)
            contentDescription = "افزودن عکس یا فایل"
            setOnClickListener { showAttachmentMenu(this) }
        }
        input = EditText(this).apply {
            hint = "پیامی برای AI Amir بنویس"
            textSize = 15f
            setTextColor(textColor)
            setHintTextColor(muted)
            setSingleLine(true)
            gravity = Gravity.CENTER_VERTICAL or Gravity.RIGHT
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = null
            setPadding(dp(8), 0, dp(8), 0)
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEND) { sendMessage(); true } else false
            }
        }
        val voice = TextView(this).apply {
            text = "🎙"
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(textColor)
            contentDescription = "ورودی صوتی"
            setOnClickListener { startVoiceInput() }
        }
        val send = TextView(this).apply {
            text = "↑"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.WHITE)
            background = roundedBackground(android.graphics.Color.rgb(16, 163, 127), 24)
            contentDescription = "ارسال پیام"
            setOnClickListener { sendMessage() }
        }
        composer.addView(attach, LinearLayout.LayoutParams(dp(42), dp(44)))
        composer.addView(input, LinearLayout.LayoutParams(0, dp(44), 1f))
        composer.addView(voice, LinearLayout.LayoutParams(dp(40), dp(44)))
        composer.addView(send, LinearLayout.LayoutParams(dp(40), dp(40)))
        root.addView(header, matchWrap())
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(status, matchWrap())
        root.addView(composer, matchWrap())
        setContentView(root)
    }

    private fun requestAssistantRole() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
            showStatus("انتخاب دستیار پیش‌فرض به نسخه جدیدتر اندروید نیاز دارد.")
            return
        }
        try {
            val manager = getSystemService(RoleManager::class.java)
            if (manager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
                startActivityForResult(manager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT), 47)
            } else {
                showStatus("این نسخه اندروید نقش دستیار پیش‌فرض را ارائه نمی‌کند.")
            }
        } catch (_: Exception) {
            showStatus("بازکردن تنظیم انتخاب دستیار ممکن نشد.")
        }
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
            has(c, "چراغ قوه روشن", "فلش روشن") -> setTorch(true)
            has(c, "چراغ قوه خاموش", "فلش خاموش") -> setTorch(false)
            has(c, "خواندن پیامک", "پیامک های اخیر", "پیامک‌های اخیر") -> readRecentSms()
            has(c, "تماس با", "زنگ بزن به") -> prepareCall(c)
            has(c, "پیامک به", "پیام بده به", "ارسال پیامک به") -> prepareSms(c)
            has(c, "بلوتوث", "bluetooth") && has(c, "روشن", "فعال", "on") -> requestBluetoothEnable()
            has(c, "بلوتوث", "bluetooth") && has(c, "خاموش", "غیرفعال", "off") -> openBluetoothPanelForDisable()
            has(c, "بلوتوث", "bluetooth") -> bluetoothStatus()
            has(c, "وای فای", "وایفای", "wifi") -> openSettings(Settings.ACTION_WIFI_SETTINGS, "صفحه تنظیمات وای‌فای را باز کردم. در اندروید ۱۴ تغییر مستقیم وای‌فای برای برنامه‌های عادی محدود است.")
            has(c, "تنظیمات", "ستینگ", "settings") -> openSettings(Settings.ACTION_SETTINGS, "تنظیمات گوشی را باز کردم.")
            has(c, "دسترسی کمکی", "accessibility") -> openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS, "تنظیمات دسترسی کمکی را باز کردم.")
            has(c, "صفحه اصلی", "برو خانه", "هوم") -> try {
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); "به صفحه اصلی رفتی."
            } catch (_: Exception) { "نتوانستم صفحه اصلی را باز کنم." }
            has(c, "کمک", "چه کار", "دستورها") ->
                "فعلاً می‌توانم تنظیمات گوشی، وای‌فای، بلوتوث، صفحه اصلی و بازکردن برنامه‌های نصب‌شده را انجام بدهم. برای فرمان صوتی دکمه صدا را بزن."
            has(c, "باز کن", "اجرا کن") -> launchApp(c)
            else -> { askLocalAi(); return }
        }
        addMessage("امیر", reply)
        speak(reply)
    }


    private fun modelFile(): File = File(getExternalFilesDir(null) ?: filesDir, modelFileName)

    // The GGUF model is packaged inside the APK and copied locally on first use.
    private fun installBundledModel(): Boolean {
        val target = modelFile()
        if (target.exists() && target.length() > 300_000_000L) return true
        return try {
            assets.open(modelFileName).use { input ->
                target.parentFile?.mkdirs()
                target.outputStream().buffered().use { output -> input.copyTo(output) }
            }
            target.exists() && target.length() > 300_000_000L
        } catch (_: Exception) {
            false
        }
    }

    private fun showAiEngineInfo() {
        val file = modelFile()
        val ready = file.exists() && file.length() > 300_000_000L
        val message = if (ready) {
            "مدل هوش مصنوعی روی گوشی آماده است. پاسخ‌ها به‌صورت محلی تولید می‌شوند."
        } else {
            "مدل Qwen 2.5 همراه خود برنامه نصب شده است. با زدن دکمه زیر، مدل از داخل برنامه و بدون اینترنت در حافظه گوشی کپی می‌شود. برای این کار به بیش از ۵۰۰ مگابایت فضای خالی نیاز است."
        }
        AlertDialog.Builder(this).setTitle("Amir AI Engine").setMessage(message)
            .setNegativeButton("بستن", null)
            .setPositiveButton(if (ready) "بررسی" else "آماده‌سازی مدل") { _, _ ->
                if (ready) {
                    showStatus("مدل آماده است؛ یک پیام معمولی برای آزمایش بفرست.")
                } else {
                    showStatus("در حال کپی مدل داخلی برنامه…")
                    aiExecutor.execute {
                        val installed = installBundledModel()
                        runOnUiThread {
                            if (installed) showStatus("مدل با موفقیت آماده شد؛ حالا پیام بفرست.")
                            else showStatus("کپی مدل داخلی ناموفق بود؛ فضای خالی گوشی را بررسی کن.")
                        }
                    }
                }
            }.show()
    }

    private fun startModelDownload() {
        val file = modelFile()
        if (file.exists() && file.length() > 300_000_000L) {
            showStatus("مدل هوش مصنوعی از قبل دانلود شده است.")
            return
        }
        val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val oldId = downloadPrefs.getLong("model_download_id", -1L)
        if (oldId > 0L) {
            val cursor = manager.query(DownloadManager.Query().setFilterById(oldId))
            cursor?.use {
                if (it.moveToFirst()) {
                    val state = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    if (state == DownloadManager.STATUS_PENDING || state == DownloadManager.STATUS_RUNNING || state == DownloadManager.STATUS_PAUSED) {
                        showStatus("دانلود مدل در پس‌زمینه در حال انجام است.")
                        return
                    }
                }
            }
        }
        try {
            file.delete()
            val request = DownloadManager.Request(Uri.parse(modelUrl))
                .setTitle("دانلود موتور Amir AI")
                .setDescription("دانلود مدل زبانی Qwen 2.5 — حدود ۴۹۱ مگابایت")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalFilesDir(this, null, modelFileName)
            val id = manager.enqueue(request)
            downloadPrefs.edit().putLong("model_download_id", id).apply()
            showStatus("دانلود مدل شروع شد؛ پیشرفت را از اعلان‌های گوشی ببین.")
        } catch (_: Exception) {
            showStatus("شروع دانلود ممکن نشد. فضای خالی و اینترنت را بررسی کن.")
        }
    }

    private fun buildAiPrompt(): String {
        val history = prefs.getString("history_$activeChatId", "").orEmpty()
        val rows = history.split('\n').takeLast(12)
        val prompt = StringBuilder()
        prompt.append("<|im_start|>system\n")
        prompt.append(
            "تو دستیار فارسی‌زبان AI Amir هستی. فقط به آخرین پیام کاربر پاسخ بده و از تاریخچه فقط برای فهم زمینه استفاده کن. " +
            "پاسخ را مستقیم، دقیق و طبیعی بنویس. اگر سؤال مبهم است یک سؤال کوتاه برای روشن‌شدن آن بپرس. " +
            "اطلاعات، منبع، قابلیت یا کاری را که واقعاً نمی‌دانی یا انجام نداده‌ای، جعل نکن. " +
            "از تکرار سؤال، تکرار جمله‌ها، مقدمه‌های بی‌ربط و خروجی انگلیسی خودداری کن؛ مگر کاربر انگلیسی بخواهد. " +
            "برای درخواست ساده پاسخ کوتاه بده و برای درخواست آموزشی مرحله‌به‌مرحله توضیح بده.\n<|im_end|>\n"
        )
        for (line in rows) {
            try {
                val decoded = String(android.util.Base64.decode(line, android.util.Base64.DEFAULT), Charsets.UTF_8)
                val pair = decoded.split('\t', limit = 2)
                if (pair.size == 2) {
                    val role = if (pair[0] == "شما") "user" else if (pair[0] == "امیر") "assistant" else continue
                    val content = pair[1].trim().takeLast(1800)
                    if (content.isNotBlank()) {
                        prompt.append("<|im_start|>").append(role).append('\n')
                            .append(content).append("<|im_end|>\n")
                    }
                }
            } catch (_: Exception) { }
        }
        prompt.append("<|im_start|>assistant\n")
        return prompt.toString()
    }

    private fun showGeminiSettings() {
        val current = GeminiGateway.load(this)
        val endpoint = EditText(this).apply {
            hint = "آدرس Worker با https://"
            setSingleLine(true)
            textDirection = View.TEXT_DIRECTION_LTR
            setText(current?.endpoint.orEmpty())
        }
        val token = EditText(this).apply {
            hint = "کلید دسترسی برنامه"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            textDirection = View.TEXT_DIRECTION_LTR
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
            addView(endpoint, matchWrap())
            addView(token, matchWrap())
        }
        AlertDialog.Builder(this).setTitle("اتصال امن Gemini")
            .setMessage("آدرس Worker و کلید دسترسی را از مدیر سرور بگیر. کلید Google API را اینجا وارد نکن.")
            .setView(box)
            .setNegativeButton("بستن", null)
            .setPositiveButton("ذخیره") { _, _ ->
                try {
                    GeminiGateway.save(this, endpoint.text.toString(), token.text.toString())
                    showStatus("تنظیم اتصال Gemini به‌صورت رمزگذاری‌شده ذخیره شد.")
                } catch (e: Exception) {
                    Toast.makeText(this, e.message ?: "تنظیمات ذخیره نشد.", Toast.LENGTH_LONG).show()
                }
            }.show()
    }

    private fun currentGeminiHistory(): List<Pair<String, String>> {
        val rows = prefs.getString("history_$activeChatId", "").orEmpty().split('\n').takeLast(12)
        return rows.mapNotNull { line ->
            try {
                val decoded = String(android.util.Base64.decode(line, android.util.Base64.DEFAULT), Charsets.UTF_8)
                val pair = decoded.split('\t', limit = 2)
                if (pair.size == 2 && (pair[0] == "شما" || pair[0] == "امیر")) Pair(pair[0], pair[1]) else null
            } catch (_: Exception) { null }
        }
    }

    private fun askLocalAi() {
        if (GeminiGateway.load(this) != null) {
            showStatus("در حال اتصال امن به Gemini…")
            val history = currentGeminiHistory()
            aiExecutor.execute {
                try {
                    val answer = GeminiGateway.chat(this, history)
                    runOnUiThread {
                        addMessage("امیر", answer)
                        speak(answer)
                        showStatus("پاسخ Gemini آماده شد.")
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        addMessage("امیر", "اتصال Gemini ناموفق بود: " + (e.message ?: "خطای نامشخص"))
                        showStatus("خطا در اتصال Gemini")
                    }
                }
            }
            return
        }
        val file = modelFile()
        if (!file.exists() || file.length() < 300_000_000L) {
            showStatus("در حال آماده‌سازی موتور هوش مصنوعی همراه برنامه…")
            aiExecutor.execute {
                val installed = installBundledModel()
                runOnUiThread {
                    if (installed) {
                        showStatus("موتور هوش مصنوعی آماده شد؛ در حال پردازش پیام…")
                        askLocalAi()
                    } else {
                        addMessage("امیر", "فایل مدل همراه برنامه پیدا نشد یا کپی آن کامل نشد. این نسخه باید با مدل داخلی ساخته شود.")
                        showStatus("آماده‌سازی مدل ناموفق بود.")
                    }
                }
            }
            return
        }
        val prompt = buildAiPrompt()
        showStatus("Amir AI در حال فکرکردن است…")
        aiExecutor.execute {
            try {
                if (!aiModelLoaded) {
                    val loaded = AmirAiEngine.nativeLoadModel(file.absolutePath)
                    if (!loaded) throw IllegalStateException("بارگذاری مدل ناموفق بود.")
                    aiModelLoaded = true
                }
                val answer = AmirAiEngine.nativeGenerate(prompt, 220).trim()
                runOnUiThread {
                    val finalAnswer = answer.ifBlank { "این بار پاسخی تولید نشد؛ دوباره امتحان کن." }
                    addMessage("امیر", finalAnswer)
                    speak(finalAnswer)
                    showStatus("پاسخ آماده شد.")
                }
            } catch (e: UnsatisfiedLinkError) {
                runOnUiThread {
                    addMessage("امیر", "کتابخانه موتور هوش مصنوعی در این APK وجود ندارد؛ باید نسخه جدید ساخته شود.")
                    showStatus("موتور اجرایی پیدا نشد.")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    addMessage("امیر", "اجرای مدل ناموفق بود. ممکن است حافظه آزاد گوشی کافی نباشد. " + (e.message ?: ""))
                    showStatus("اجرای موتور هوش مصنوعی ناموفق بود.")
                }
            }
        }
    }

    private fun setTorch(enabled: Boolean): String {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestedTorchState = enabled
            requestPermissions(arrayOf(Manifest.permission.CAMERA), requestCameraCode)
            return "برای کنترل چراغ‌قوه اجازه دوربین لازم است؛ پس از تأیید دوباره فرمان را اجرا کن."
        }
        return try {
            val manager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = manager.cameraIdList.firstOrNull {
                manager.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "چراغ‌قوه پیدا نشد."
            manager.setTorchMode(id, enabled)
            if (enabled) "چراغ‌قوه روشن شد." else "چراغ‌قوه خاموش شد."
        } catch (_: Exception) { "تغییر وضعیت چراغ‌قوه ممکن نشد." }
    }

    private fun phoneNumber(text: String): String? {
        val raw = Regex("""(?:\+?\d[\d\s()-]{5,}\d)""").find(text)?.value ?: return null
        val clean = raw.replace(Regex("""[^+\d]"""), "")
        return clean.takeIf { it.count { c -> c.isDigit() } >= 7 }
    }

    private fun prepareCall(text: String): String {
        val number = phoneNumber(text) ?: return "شماره را هم بگو؛ مثلاً تماس با ۰۹۱۲۱۲۳۴۵۶۷."
        AlertDialog.Builder(this).setTitle("تأیید تماس").setMessage("شماره‌گیر برای $number باز شود؟ تماس نهایی را خودت برقرار می‌کنی.")
            .setNegativeButton("لغو", null).setPositiveButton("بازکردن شماره‌گیر") { _, _ ->
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
            }.show()
        return "در انتظار تأیید بازکردن شماره‌گیر."
    }

    private fun prepareSms(text: String): String {
        val number = phoneNumber(text) ?: return "شماره گیرنده را هم بگو."
        AlertDialog.Builder(this).setTitle("تأیید پیامک").setMessage("برنامه پیامک برای $number باز شود؟ ارسال نهایی با خودت است.")
            .setNegativeButton("لغو", null).setPositiveButton("بازکردن پیامک") { _, _ ->
                startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$number")))
            }.show()
        return "در انتظار تأیید بازکردن برنامه پیامک."
    }

    private fun readRecentSms(): String {
        if (checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.READ_SMS), requestSmsReadCode)
            return "برای خواندن پیامک‌ها باید مجوز خواندن پیامک را تأیید کنی."
        }
        return try {
            val lines = mutableListOf<String>()
            val c: Cursor? = contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY), null, null, Telephony.Sms.DATE + " DESC")
            c?.use { while (it.moveToNext() && lines.size < 5) lines.add("از " + (it.getString(0) ?: "ناشناس") + ": " + (it.getString(1) ?: "")) }
            if (lines.isEmpty()) "پیامکی در صندوق ورودی پیدا نشد." else "پنج پیامک اخیر:\n" + lines.joinToString("\n")
        } catch (_: Exception) { "خواندن پیامک‌ها ممکن نشد یا مجوز کافی نیست." }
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
        val isUser = who == "شما"
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = if (isUser) Gravity.START else Gravity.END
            setPadding(dp(2), dp(3), dp(2), dp(3))
        }
        val bubble = TextView(this).apply {
            text = body
            textSize = 15f
            gravity = Gravity.RIGHT
            setTextColor(if (isUser) 0xFFF2F2F2.toInt() else 0xFFE6E6E6.toInt())
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = roundedBackground(
                if (isUser) 0xFF424242.toInt() else 0xFF303030.toInt(),
                20
            )
        }
        val lp = LinearLayout.LayoutParams(
            if (isUser) dp(300).coerceAtMost(resources.displayMetrics.widthPixels - dp(56))
            else ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        row.addView(bubble, lp)
        messages.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(7)
        })
        if (save) {
            val key = "history_$activeChatId"
            val old = prefs.getString(key, "").orEmpty()
            val line = android.util.Base64.encodeToString("$who\t$body".toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
            prefs.edit().putString(key, if (old.isEmpty()) line else "$old\n$line").apply()
        }
        messages.post { (messages.parent as? ScrollView)?.fullScroll(View.FOCUS_DOWN) }
    }

    private fun restoreHistory() {
        val history = prefs.getString("history_$activeChatId", "").orEmpty()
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

    private fun migrateChatStorage() {
        val ids = prefs.getString("chat_ids", null)
        if (ids == null) {
            val old = prefs.getString("history", "").orEmpty()
            activeChatId = "chat_" + System.currentTimeMillis()
            val edit = prefs.edit().putString("chat_ids", activeChatId).putString("active_chat", activeChatId)
            if (old.isNotBlank()) edit.putString("history_$activeChatId", old)
            edit.remove("history").apply()
        } else activeChatId = prefs.getString("active_chat", null) ?: ids.split("|").firstOrNull().orEmpty().ifBlank { "default" }
    }

    private fun showMainMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add("تنظیم اتصال Gemini").setOnMenuItemClickListener { showGeminiSettings(); true }
            menu.add("گفت‌وگوی جدید").setOnMenuItemClickListener { newChat(); true }
            menu.add("گفتگوهای قبلی").setOnMenuItemClickListener { showChatHistory(); true }
            menu.add("انتخاب دستیار پیش‌فرض").setOnMenuItemClickListener { requestAssistantRole(); true }
            menu.add("دانلود / وضعیت موتور هوش مصنوعی").setOnMenuItemClickListener { showAiEngineInfo(); true }
            menu.add("خرید اشتراک").setOnMenuItemClickListener { showSubscriptionInfo(); true }
            menu.add("وارد کردن کد اشتراک").setOnMenuItemClickListener {
                AlertDialog.Builder(this@MainActivity).setTitle("کد اشتراک")
                    .setMessage("بخش فعال‌سازی کد پس از راه‌اندازی سرور اشتراک فعال می‌شود.")
                    .setPositiveButton("باشه", null).show()
                true
            }
        }.show()
    }

    private fun showSubscriptionInfo() {
        val message = "برای خرید اشتراک به آیدی زیر پیام دهید:\n\n@Beneli_gold\n\nبا انتخاب دکمه زیر، صفحه تلگرام باز می‌شود."
        AlertDialog.Builder(this).setTitle("خرید اشتراک")
            .setMessage(message)
            .setNegativeButton("بستن", null)
            .setPositiveButton("پیام در تلگرام") { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Beneli_gold")))
                } catch (_: Exception) {
                    showStatus("بازکردن تلگرام ممکن نشد.")
                }
            }.show()
    }

    private fun showChatHistory() {
        val ids = prefs.getString("chat_ids", "").orEmpty().split("|").filter { it.isNotBlank() }.reversed()
        if (ids.isEmpty()) {
            AlertDialog.Builder(this).setMessage("گفتگوی قبلی وجود ندارد.").setPositiveButton("باشه", null).show()
            return
        }
        val labels = ids.mapIndexed { index, id ->
            val first = prefs.getString("history_$id", "").orEmpty().lineSequence().firstOrNull().orEmpty()
            val preview = try {
                String(android.util.Base64.decode(first, android.util.Base64.DEFAULT), Charsets.UTF_8).split('\t', limit = 2).getOrNull(1).orEmpty()
            } catch (_: Exception) { "" }
            "گفتگو " + (ids.size - index) + " • " + preview.take(32).ifBlank { "بدون پیام" }
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("گفتگوهای قبلی").setItems(labels) { _, which -> openChat(ids[which]) }
            .setNegativeButton("بستن", null).show()
    }

    private fun openChat(id: String) {
        activeChatId = id
        prefs.edit().putString("active_chat", id).apply()
        messages.removeAllViews()
        restoreHistory()
        showStatus("گفتگوی قبلی باز شد.")
    }

    private fun newChat() {
        activeChatId = "chat_" + System.currentTimeMillis()
        val ids = prefs.getString("chat_ids", "").orEmpty().split("|").filter { it.isNotBlank() }.toMutableList()
        ids.add(activeChatId)
        prefs.edit().putString("chat_ids", ids.takeLast(30).joinToString("|")).putString("active_chat", activeChatId).apply()
        messages.removeAllViews()
        addMessage("امیر", "گفت‌وگوی تازه شروع شد. چه کاری انجام بدهم؟", false)
    }

    private fun requestBluetoothEnable(): String {
        if (android.os.Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            pendingBluetoothAction = "enable"
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 49)
            return "برای کنترل بلوتوث، اجازه دستگاه‌های نزدیک را تأیید کن."
        }
        return try {
            val adapter = BluetoothAdapter.getDefaultAdapter() ?: return "این گوشی از بلوتوث پشتیبانی نمی‌کند."
            if (adapter.isEnabled) return "بلوتوث همین حالا روشن است."
            startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), 48)
            "درخواست روشن‌کردن بلوتوث نمایش داده شد؛ در پنجره اندروید تأیید کن."
        } catch (_: Exception) {
            "اندروید اجازه روشن‌کردن مستقیم بلوتوث را نداد. پنل تنظیمات بلوتوث را باز می‌کنم."
        }
    }

    private fun openBluetoothPanelForDisable(): String = try {
        startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        "پنل بلوتوث باز شد؛ برای خاموش‌کردن، کلید بلوتوث را بزن. اندروید ۱۴ خاموش‌کردن بی‌اجازه را برای برنامه‌های عادی مسدود می‌کند."
    } catch (_: Exception) {
        openSettings(Settings.ACTION_BLUETOOTH_SETTINGS, "تنظیمات بلوتوث باز شد؛ کلید آن را خاموش کن.")
    }

    private fun bluetoothStatus(): String {
        if (android.os.Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            pendingBluetoothAction = "status"
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 49)
            return "برای بررسی وضعیت بلوتوث، اجازه دستگاه‌های نزدیک را تأیید کن."
        }
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return "این گوشی بلوتوث ندارد."
        return try { if (adapter.isEnabled) "بلوتوث روشن است." else "بلوتوث خاموش است." }
        catch (_: Exception) { "دسترسی به وضعیت بلوتوث ممکن نشد." }
    }

    private fun showAttachmentMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add("ارسال عکس").setOnMenuItemClickListener {
                pickAttachment("image/*", imagePickCode); true
            }
            menu.add("ارسال فایل").setOnMenuItemClickListener {
                pickAttachment("*/*", filePickCode); true
            }
        }.show()
    }

    private fun pickAttachment(type: String, requestCode: Int) {
        try {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                this.type = type
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            startActivityForResult(Intent.createChooser(intent, "انتخاب پیوست"), requestCode)
        } catch (_: Exception) {
            showStatus("بازکردن انتخاب‌گر فایل ممکن نشد.")
        }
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
        if ((requestCode == imagePickCode || requestCode == filePickCode) && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri != null) {
                val kind = if (requestCode == imagePickCode) "عکس" else "فایل"
                addMessage("شما", "پیوست انتخاب شد: $kind\n$uri")
                showStatus("پیوست انتخاب شد؛ ارسال محتوای عکس و فایل به هوش مصنوعی هنوز به اتصال سرورِ چندرسانه‌ای نیاز دارد.")
            }
        } else if (requestCode == speechCode && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) { addMessage("شما", spoken); handleMessage(spoken) }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == requestAudioCode) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startVoiceInput()
            else showStatus("برای فرمان صوتی باید اجازه میکروفون بدهی.")
        } else if (requestCode == requestCameraCode) {
            val wanted = requestedTorchState; requestedTorchState = null
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && wanted != null) showStatus(setTorch(wanted))
            else showStatus("مجوز دوربین برای چراغ‌قوه داده نشد.")
        } else if (requestCode == requestSmsReadCode) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                val result = readRecentSms(); addMessage("امیر", result); speak(result)
            } else showStatus("مجوز خواندن پیامک داده نشد.")
        } else if (requestCode == 49) {
            val action = pendingBluetoothAction
            pendingBluetoothAction = ""
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                val result = if (action == "enable") requestBluetoothEnable() else bluetoothStatus()
                showStatus(result)
            } else showStatus("اجازه دستگاه‌های نزدیک داده نشد؛ فرمان بلوتوث اجرا نشد.")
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
        try { unregisterReceiver(modelDownloadReceiver) } catch (_: Exception) { }
        aiExecutor.shutdown()
        super.onDestroy()
    }
}