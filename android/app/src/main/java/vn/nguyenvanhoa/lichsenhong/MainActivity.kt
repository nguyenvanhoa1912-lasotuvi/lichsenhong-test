package vn.nguyenvanhoa.lichsenhong

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.speech.tts.TextToSpeech
import android.os.Bundle
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.FrameLayout
import android.speech.RecognizerIntent
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.common.InputImage
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private lateinit var web: WebView
    private var voiceLang = "vi-VN"

    private val voiceLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: ""
        js("window.__nativeVoice&&window.__nativeVoice(${JSONObject.quote(text)})")
    }
    private val imageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) { js("window.__nativeScan&&window.__nativeScan(null,'cancel')"); return@registerForActivityResult }
        try {
            val img = InputImage.fromFilePath(this, uri)
            BarcodeScanning.getClient().process(img)
                .addOnSuccessListener { list ->
                    val raw = list.firstOrNull()?.rawValue
                    if (raw != null) js("window.__nativeScan(${JSONObject.quote(raw)})")
                    else js("window.__nativeScan(null,'notfound')")
                }
                .addOnFailureListener { js("window.__nativeScan(null,'error')") }
        } catch (e: Exception) { js("window.__nativeScan(null,'error')") }
    }
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private var askedNotif = false
    private val calPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) Reminders.scheduleAll(this)
        val rationale = shouldShowRequestPermissionRationale(Manifest.permission.READ_CALENDAR)
        js("window.__calPerm&&window.__calPerm(${if (ok) "'ok'" else if (rationale) "'denied'" else "'blocked'"})")
    }

    private val calHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val calRefresh = Runnable { js("window.__calResume&&window.__calResume()") }
    private val calObs = object : android.database.ContentObserver(calHandler) {
        override fun onChange(selfChange: Boolean) {
            calHandler.removeCallbacks(calRefresh); calHandler.postDelayed(calRefresh, 1200)
        }
    }
    private var calObsOn = false
    override fun onPause() {
        super.onPause()
        if (calObsOn) { try { contentResolver.unregisterContentObserver(calObs) } catch (_: Exception) {}; calObsOn = false }
    }

    override fun onResume() {
        super.onResume()
        if (::web.isInitialized) {
            if (PhoneCalendar.enabled(this)) Thread { try { Reminders.scheduleAll(applicationContext) } catch (_: Exception) {} }.start()
            js("window.__calResume&&window.__calResume()")
            if (PhoneCalendar.enabled(this) && !calObsOn) {
                try { contentResolver.registerContentObserver(android.provider.CalendarContract.CONTENT_URI, true, calObs); calObsOn = true } catch (_: Exception) {}
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Gắn khung nội dung trước rồi mới tạo WebView (tránh lỗi "Window couldn't find content container view")
        root = FrameLayout(this)
        setContentView(root)
        window.decorView
        try {
            web = WebView(this)
        } catch (e: Throwable) {
            showWebViewError(); return
        }
        root.addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        WindowCompat.setDecorFitsSystemWindows(window, false)
        paintBars("#FFEFF4", "#FFFFFF", true, true)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, maxOf(b.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            textZoom = 100
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(request.url)
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (u.host == "appassets.androidplatform.net") return false
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
        web.setBackgroundColor(Color.TRANSPARENT)
        web.addJavascriptInterface(Bridge(), "LSHNative")
        if (savedInstanceState == null) web.loadUrl("https://appassets.androidplatform.net/assets/index.html")
        else web.restoreState(savedInstanceState)
        // Hỏi đồng ý quảng cáo (UMP) – chỉ hiện ở nơi luật yêu cầu (EU/UK…); xong mới khởi động quảng cáo
        try {
            val ci = com.google.android.ump.UserMessagingPlatform.getConsentInformation(this)
            ci.requestConsentInfoUpdate(this, com.google.android.ump.ConsentRequestParameters.Builder().build(), {
                com.google.android.ump.UserMessagingPlatform.loadAndShowConsentFormIfRequired(this) { _ ->
                    if (ci.canRequestAds()) Gallery.initAds(applicationContext)
                }
            }, { _ -> Gallery.initAds(applicationContext) })
            if (ci.canRequestAds()) Gallery.initAds(applicationContext)
        } catch (_: Throwable) { Gallery.initAds(applicationContext) }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("window.__back?window.__back():false") { r ->
                    if (r != "true") finish()
                }
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); if (::web.isInitialized) web.saveState(outState) }

    /** Máy thiếu hoặc đang cập nhật Android System WebView: hiện hướng dẫn thay vì dừng app. */
    private fun showWebViewError() {
        val vi = java.util.Locale.getDefault().language == "vi"
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER
            setPadding(64, 64, 64, 64); setBackgroundColor(Color.parseColor("#FFEFF4"))
        }
        box.addView(android.widget.TextView(this).apply {
            text = if (vi) "Lịch Sen Hồng cần Android System WebView để hiển thị.\nHãy cập nhật hoặc bật ứng dụng này trên Google Play rồi mở lại app."
                   else "Lotus Calendar needs Android System WebView.\nPlease update or enable it on Google Play, then reopen the app."
            textSize = 17f; setTextColor(Color.parseColor("#333333")); gravity = android.view.Gravity.CENTER
        })
        box.addView(android.widget.Button(this).apply {
            text = if (vi) "Mở Google Play" else "Open Google Play"
            setOnClickListener {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.webview"))) }
                catch (_: Exception) { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.webview"))) } catch (_: Exception) {} }
            }
        })
        root.addView(box, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    private lateinit var root: FrameLayout
    private fun paintBars(top: String, bottom: String, lightTop: Boolean, lightBottom: Boolean) {
        val t = Color.parseColor(top); val b = Color.parseColor(bottom)
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(t, t, b, b))
        val c = WindowInsetsControllerCompat(window, root)
        c.isAppearanceLightStatusBars = lightTop
        c.isAppearanceLightNavigationBars = lightBottom
        @Suppress("DEPRECATION") if (Build.VERSION.SDK_INT < 35) { window.statusBarColor = Color.TRANSPARENT; window.navigationBarColor = Color.TRANSPARENT }
    }

    private fun js(code: String) = runOnUiThread { if (::web.isInitialized) web.evaluateJavascript(code, null) }

    inner class Bridge {
        @JavascriptInterface fun voice(lang: String?) = runOnUiThread {
            voiceLang = lang ?: "vi-VN"
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, voiceLang)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, voiceLang)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Nói ngày giỗ, sinh nhật hoặc việc cần làm…")
            }
            try { voiceLauncher.launch(i) } catch (e: Exception) { js("window.__nativeVoice('')") }
        }
        @JavascriptInterface fun scan() = runOnUiThread {
            GmsBarcodeScanning.getClient(this@MainActivity).startScan()
                .addOnSuccessListener { b -> js("window.__nativeScan(${JSONObject.quote(b.rawValue ?: "")})") }
                .addOnCanceledListener { js("window.__nativeScan(null,'cancel')") }
                .addOnFailureListener { js("window.__nativeScan(null,'error')") }
        }
        @JavascriptInterface fun scanImage() = runOnUiThread { imageLauncher.launch("image/*") }
        @JavascriptInterface fun setReminders(json: String) {
            Reminders.save(this@MainActivity, json)
            Reminders.scheduleAll(this@MainActivity)
            if (!askedNotif && json.length > 4 && Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                askedNotif = true
                runOnUiThread { notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
        }
        @JavascriptInterface fun setBars(top: String, bottom: String, lightTop: Boolean, lightBottom: Boolean) = runOnUiThread {
            try { paintBars(top, bottom, lightTop, lightBottom) } catch (_: Exception) {}
        }
        @JavascriptInterface fun testNotify(title: String, body: String): String {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                runOnUiThread { notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) }; return "noperm"
            }
            if (!androidx.core.app.NotificationManagerCompat.from(this@MainActivity).areNotificationsEnabled()) return "off"
            ReminderReceiver.show(this@MainActivity, Intent().putExtra("title", title).putExtra("body", body)); return "ok"
        }
        @JavascriptInterface fun openNotifSettings() = runOnUiThread {
            val i = if (Build.VERSION.SDK_INT >= 26) Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName).putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, Reminders.CHANNEL)
                else Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            Reminders.ensureChannel(this@MainActivity)
            try { startActivity(i) } catch (_: Exception) {}
        }
        @JavascriptInterface fun fetchText(url: String, cb: String) {
            Thread {
                val r = try { JSONObject().put("ok", true).put("text", Gallery.fetchText(url)) } catch (e: Exception) { JSONObject().put("ok", false).put("text", e.toString()) }
                js("window.__lshCb&&window.__lshCb(${JSONObject.quote(cb)},$r)")
            }.start()
        }
        @JavascriptInterface fun saveImage(url: String, name: String, cb: String) {
            Thread {
                val r = try { Gallery.saveImage(applicationContext, url, name) } catch (e: Exception) { "error" }
                js("window.__lshCb&&window.__lshCb(${JSONObject.quote(cb)},${JSONObject.quote(r)})")
            }.start()
        }
        @JavascriptInterface fun showRewarded(cb: String) = runOnUiThread {
            Gallery.showRewarded(this@MainActivity) { r -> js("window.__lshCb&&window.__lshCb(${JSONObject.quote(cb)},${JSONObject.quote(r)})") }
        }
        @JavascriptInterface fun getSpeak(): Boolean = Speaker.enabled(this@MainActivity)
        @JavascriptInterface fun setSpeak(on: Boolean) = Speaker.setEnabled(this@MainActivity, on)
        @JavascriptInterface fun testSpeak(text: String, lang: String) = runOnUiThread {
            Speaker.speak(applicationContext, text, lang, 300, force = true) { r -> js("window.__speakResult&&window.__speakResult(${JSONObject.quote(r)})") }
        }
        @JavascriptInterface fun openTtsSettings() = runOnUiThread {
            val i = Intent("com.android.settings.TTS_SETTINGS")
            try { startActivity(i) } catch (_: Exception) {
                try { startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) } catch (_: Exception) {}
            }
        }
        @JavascriptInterface fun calHasPerm(): Boolean = PhoneCalendar.hasPerm(this@MainActivity)
        @JavascriptInterface fun calRequestPerm() = runOnUiThread {
            if (PhoneCalendar.hasPerm(this@MainActivity)) js("window.__calPerm&&window.__calPerm('ok')")
            else calPerm.launch(Manifest.permission.READ_CALENDAR)
        }
        @JavascriptInterface fun calOpenAppSettings() = runOnUiThread {
            try { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
        }
        @JavascriptInterface fun calList(): String = PhoneCalendar.listCalendars(this@MainActivity)
        @JavascriptInterface fun calGetConfig(): String = PhoneCalendar.getConfig(this@MainActivity)
        @JavascriptInterface fun calSetConfig(json: String) {
            PhoneCalendar.setConfig(this@MainActivity, json)
            Thread { try { Reminders.scheduleAll(applicationContext) } catch (_: Exception) {} }.start()
        }
        @JavascriptInterface fun calEvents(from: Double, to: Double): String =
            if (PhoneCalendar.enabled(this@MainActivity)) PhoneCalendar.eventsJson(this@MainActivity, from.toLong(), to.toLong()) else "[]"
        @JavascriptInterface fun platform(): String = "android"
    }
}
