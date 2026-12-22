package com.stvreader.app

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.stvreader.app.lifecycle.AppLifecycleCleanupService
import com.stvreader.app.lifecycle.StorageWiper
import com.stvreader.app.network.DoHClient
import com.stvreader.app.network.DohProvider
import com.stvreader.app.timer.SleepTimerManager
import com.stvreader.app.tts.HoaiMyTtsEngine
import com.stvreader.app.tts.TtsPlaybackService
import com.stvreader.app.webview.ChapterDomExtractor

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var etUrl: EditText
    private lateinit var btnPlayPause: Button
    private lateinit var btnSleepTimer: Button
    private lateinit var btnDohToggle: Button
    private lateinit var btnReloadFresh: Button

    private val dohClient = DoHClient()
    private lateinit var ttsEngine: HoaiMyTtsEngine
    private lateinit var sleepTimer: SleepTimerManager

    @Volatile
    private var forceNoCacheNextLoad: Boolean = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Khởi động Service lắng nghe Swipe-to-kill (onTaskRemoved)
        startService(Intent(this, AppLifecycleCleanupService::class.java))

        webView = findViewById(R.id.webView)
        etUrl = findViewById(R.id.etUrl)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnSleepTimer = findViewById(R.id.btnSleepTimer)
        btnDohToggle = findViewById(R.id.btnDohToggle)
        btnReloadFresh = findViewById(R.id.btnReloadFresh)

        ttsEngine = HoaiMyTtsEngine(this, dohClient.httpClient) { playing, _ ->
            runOnUiThread {
                btnPlayPause.text = if (playing) getString(R.string.btn_pause) else getString(R.string.btn_read)
                if (!playing) {
                    stopService(Intent(this, TtsPlaybackService::class.java))
                }
            }
        }

        sleepTimer = SleepTimerManager(
            onTickFormatted = { formatted ->
                runOnUiThread { btnSleepTimer.text = "Tắt sau $formatted" }
            },
            onExpired = {
                runOnUiThread {
                    ttsEngine.pause()
                    btnSleepTimer.text = getString(R.string.btn_timer)
                    Toast.makeText(this, "Hết giờ hẹn — Đã tự động dừng đọc", Toast.LENGTH_SHORT).show()
                }
            }
        )

        setupWebView()
        setupControls()

        // Kiểm tra cờ làm sạch sau khi vuốt tắt lần trước
        val mustFreshReload = StorageWiper.consumeFreshReloadFlag(this)
        val startUrl = StorageWiper.getLastSavedUrl(this) ?: "https://sangtacviet.com/truyen/qidian/1/1039402/1/"
        loadUrlWithPolicy(startUrl, forceFresh = mustFreshReload)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/130.0.0.0 Mobile Safari/537.36"
        }

        webView.addJavascriptInterface(
            ChapterDomExtractor.StvJsBridge(
                onExtracted = { payload ->
                    runOnUiThread {
                        if (payload.paragraphs.isEmpty()) {
                            Toast.makeText(this, "Không tìm thấy nội dung chương truyện", Toast.LENGTH_SHORT).show()
                            return@runOnUiThread
                        }
                        val serviceIntent = Intent(this, TtsPlaybackService::class.java)
                            .putExtra("chapter_title", payload.title)
                        startForegroundService(serviceIntent)
                        ttsEngine.startReading(payload.paragraphs)
                    }
                },
                onError = { msg ->
                    runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() }
                }
            ),
            ChapterDomExtractor.BRIDGE_NAME
        )

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest
            ): WebResourceResponse? {
                return dohClient.interceptWebViewRequest(request, forceNoCacheNextLoad)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                forceNoCacheNextLoad = false
                webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
                if (!url.isNullOrBlank()) {
                    etUrl.setText(url)
                    StorageWiper.saveLastUrlOnly(this@MainActivity, url)
                }
            }
        }
    }

    private fun setupControls() {
        etUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                val input = etUrl.text.toString().trim()
                if (input.isNotEmpty()) loadUrlWithPolicy(input, forceFresh = false)
                true
            } else false
        }

        btnDohToggle.setOnClickListener {
            val next = if (dohClient.activeProvider == DohProvider.GOOGLE) {
                DohProvider.CLOUDFLARE
            } else {
                DohProvider.GOOGLE
            }
            dohClient.switchProvider(next)
            btnDohToggle.text = if (next == DohProvider.GOOGLE) "DoH 8.8.8.8" else "DoH 1.1.1.1"
            Toast.makeText(this, "Đang dùng ${next.label}", Toast.LENGTH_SHORT).show()
        }

        btnReloadFresh.setOnClickListener {
            val current = webView.url ?: etUrl.text.toString()
            loadUrlWithPolicy(current, forceFresh = true)
        }

        btnPlayPause.setOnClickListener {
            if (ttsEngine.isPlaying) {
                ttsEngine.pause()
            } else {
                ChapterDomExtractor.extractFromWebView(webView)
            }
        }

        btnSleepTimer.setOnClickListener { showSleepTimerDialog() }
    }

    private fun loadUrlWithPolicy(rawUrl: String, forceFresh: Boolean) {
        val normalized = if (rawUrl.startsWith("http")) rawUrl else "https://$rawUrl"
        etUrl.setText(normalized)
        StorageWiper.saveLastUrlOnly(this, normalized)

        if (forceFresh) {
            forceNoCacheNextLoad = true
            webView.clearCache(true)
            webView.settings.cacheMode = WebSettings.LOAD_NO_CACHE
            val headers = mapOf(
                "Cache-Control" to "no-cache, no-store, must-revalidate",
                "Pragma" to "no-cache"
            )
            webView.loadUrl(normalized, headers)
        } else {
            forceNoCacheNextLoad = false
            webView.settings.cacheMode = WebSettings.LOAD_DEFAULT
            webView.loadUrl(normalized)
        }
    }

    private fun showSleepTimerDialog() {
        val options = arrayOf("15 phút", "30 phút", "45 phút", "60 phút", "Nhập số phút tùy ý...", "Hủy hẹn giờ")
        AlertDialog.Builder(this)
            .setTitle("Hẹn giờ tắt đọc truyện")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> sleepTimer.startMinutes(15)
                    1 -> sleepTimer.startMinutes(30)
                    2 -> sleepTimer.startMinutes(45)
                    3 -> sleepTimer.startMinutes(60)
                    4 -> showCustomMinutesDialog()
                    5 -> {
                        sleepTimer.cancel()
                        btnSleepTimer.text = getString(R.string.btn_timer)
                    }
                }
            }
            .show()
    }

    private fun showCustomMinutesDialog() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "Ví dụ: 25"
        }
        AlertDialog.Builder(this)
            .setTitle("Nhập số phút hẹn giờ")
            .setView(input)
            .setPositiveButton("Bắt đầu") { _, _ ->
                val minutes = input.text.toString().toIntOrNull()
                if (minutes != null && minutes in 1..480) {
                    sleepTimer.startMinutes(minutes)
                } else {
                    Toast.makeText(this, "Vui lòng nhập từ 1 đến 480 phút", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }
}
