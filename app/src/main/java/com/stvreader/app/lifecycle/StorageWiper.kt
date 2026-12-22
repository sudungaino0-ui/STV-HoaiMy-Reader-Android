package com.stvreader.app.lifecycle

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import java.io.File

object StorageWiper {

    private const val PREFS_LAST_URL_ONLY = "stv_last_url_only"
    private const val KEY_LAST_URL = "last_url"
    private const val KEY_WAS_TERMINATED = "was_terminated"

    fun saveLastUrlOnly(context: Context, url: String) {
        if (url.isBlank()) return
        context.getSharedPreferences(PREFS_LAST_URL_ONLY, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_URL, url)
            .apply()
    }

    fun getLastSavedUrl(context: Context): String? {
        return context.getSharedPreferences(PREFS_LAST_URL_ONLY, Context.MODE_PRIVATE)
            .getString(KEY_LAST_URL, null)
    }

    fun markFreshReloadRequired(context: Context, required: Boolean) {
        context.getSharedPreferences(PREFS_LAST_URL_ONLY, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_WAS_TERMINATED, required)
            .apply()
    }

    fun consumeFreshReloadFlag(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_LAST_URL_ONLY, Context.MODE_PRIVATE)
        val required = prefs.getBoolean(KEY_WAS_TERMINATED, false)
        if (required) {
            prefs.edit().putBoolean(KEY_WAS_TERMINATED, false).apply()
        }
        return required
    }

    /**
     * Làm sạch tuyệt đối toàn bộ dữ liệu tạm, cache, cookie, WebStorage của WebView.
     * Chỉ giữ lại duy nhất file SharedPreferences 'stv_last_url_only' chứa đúng link chương cuối.
     */
    fun wipeEverythingExceptLastUrl(context: Context, webView: WebView? = null) {
        val preservedUrl = getLastSavedUrl(context)

        // 1. Dọn WebView trong bộ nhớ nếu còn tham chiếu
        webView?.apply {
            stopLoading()
            clearCache(true)
            clearHistory()
            clearFormData()
        }

        // 2. Xóa sạch Cookies
        val cookieManager = CookieManager.getInstance()
        cookieManager.removeAllCookies(null)
        cookieManager.flush()

        // 3. Xóa sạch LocalStorage / SessionStorage / IndexedDB (WebStorage)
        WebStorage.getInstance().deleteAllData()

        // 4. Xóa toàn bộ thư mục cache, codeCache, và dữ liệu app_webview trên đĩa
        deleteDirContents(context.cacheDir)
        deleteDirContents(context.codeCacheDir)
        context.externalCacheDir?.let { deleteDirContents(it) }

        val webViewDir = File(context.applicationInfo.dataDir, "app_webview")
        if (webViewDir.exists()) {
            webViewDir.deleteRecursively()
        }

        // 5. Khôi phục duy nhất last_url và bật cờ bắt buộc Fresh Reload cho lần mở sau
        if (!preservedUrl.isNullOrBlank()) {
            context.getSharedPreferences(PREFS_LAST_URL_ONLY, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .putString(KEY_LAST_URL, preservedUrl)
                .putBoolean(KEY_WAS_TERMINATED, true)
                .commit()
        }

        // 6. Gợi ý giải phóng RAM
        System.gc()
    }

    private fun deleteDirContents(dir: File?) {
        if (dir == null || !dir.exists()) return
        dir.listFiles()?.forEach { child ->
            child.deleteRecursively()
        }
    }
}
