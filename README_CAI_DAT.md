# STV Audio — Ứng dụng Android Đọc & Nghe SangTacViet (Giọng Hoài My)

## Các tính năng kỹ thuật đã tích hợp đầy đủ
1. **Vượt chặn DNS-over-HTTPS (DoH)**: Sử dụng OkHttp3 `DnsOverHttps` với Google DNS (`https://dns.google/dns-query` — 8.8.8.8 / 8.8.4.4) và tự động dự phòng Cloudflare (`https://1.1.1.1/dns-query`).
2. **Giọng đọc độc lập Hoài My**: Chỉ tích hợp duy nhất giọng `vi-VN-HoaiMyNeural` qua Microsoft Edge Neural TTS WebSocket, phát qua `MediaPlayer` + `TtsPlaybackService` chạy nền, hoàn toàn không dùng trình đọc mặc định của web.
3. **Trích xuất DOM sạch**: `ChapterDomExtractor.kt` tiêm JS lọc bỏ menu, header/footer, quảng cáo, bình luận và nút đọc mặc định, chỉ lấy văn bản nội dung chính của chương truyện.
4. **Hẹn giờ tắt (Sleep Timer)**: Chọn nhanh 15 / 30 / 45 / 60 phút hoặc nhập số phút tùy ý, tự động dừng đọc khi hết giờ.
5. **Quản lý Cache & Làm sạch tuyệt đối khi vuốt tắt**:
   - Chạy nền bình thường (bấm Home): Giữ nguyên cache, trang đang mở và tiến trình đọc.
   - Vuốt tắt khỏi đa nhiệm (`AppLifecycleCleanupService.onTaskRemoved`): Lưu **duy nhất** `last_url` vào `SharedPreferences("stv_last_url_only")`, xóa sạch toàn bộ WebView Cache, Cookies, WebStorage/LocalStorage, thư mục tạm và giải phóng RAM. Lần mở sau tự động mở đúng link cuối cùng với cờ `LOAD_NO_CACHE` (fresh reload hoàn toàn từ máy chủ).

## Cách tạo file .APK cài lên điện thoại Android

### Cách 1: Không cần cài Android Studio (dùng GitHub Actions miễn phí)
1. Giải nén file `STV-HoaiMy-Reader-Android.zip`.
2. Tạo một repository mới trên GitHub và tải toàn bộ thư mục vừa giải nén lên.
3. Vào tab **Actions** → chọn **Build STV Hoai My APK** → bấm **Run workflow**.
4. Đợi ~3 phút rồi tải file `app-debug.apk` trong mục **Artifacts** về điện thoại Android để cài đặt.

### Cách 2: Biên dịch trực tiếp bằng Android Studio
1. Giải nén `STV-HoaiMy-Reader-Android.zip`.
2. Mở Android Studio → chọn **Open** → chọn thư mục vừa giải nén.
3. Đợi Gradle đồng bộ xong → chọn **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
