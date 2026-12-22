package com.stvreader.app.lifecycle

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.stvreader.app.tts.TtsPlaybackService

/**
 * Service chạy ngầm nhẹ chuyên lắng nghe sự kiện onTaskRemoved().
 * - Khi người dùng chỉ bấm Home (chạy nền): onTaskRemoved KHÔNG chạy -> giữ nguyên cache & tiến trình đọc.
 * - Khi người dùng vuốt tắt hẳn ứng dụng khỏi đa nhiệm (Swipe-to-kill):
 *   onTaskRemoved chạy ngay -> dừng TTS, xóa sạch 100% cache/cookies/WebStorage/RAM,
 *   CHỈ giữ lại duy nhất URL cuối cùng trong SharedPreferences 'stv_last_url_only'.
 */
class AppLifecycleCleanupService : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopService(Intent(this, TtsPlaybackService::class.java))
        StorageWiper.wipeEverythingExceptLastUrl(applicationContext, webView = null)
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
