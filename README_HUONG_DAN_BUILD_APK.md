# Bóng Đá TV Box v2.0 (Android 9.0 trở lên - Đã vá triệt để lỗi Build GitHub)

Phiên bản v2.0 đã nâng cấu hình lên **Android 9.0 Pie (`minSdk = 28`)** trở lên và khắc phục toàn bộ lỗi biên dịch trên GitHub Actions:
- Sửa lỗi cú pháp chuỗi Regex Kotlin trong `MatchScraper.kt` & `MainActivity.kt`.
- Đồng bộ chuẩn phiên bản thư viện tương thích 100% với **Kotlin 1.9.24 + AGP 8.5.2 + JDK 17 + Android SDK 34**.
- Tự động cài đặt Android SDK & chấp nhận giấy phép (`sdkmanager --licenses`) trong GitHub Actions.
- Tích hợp **SmartDns (Cloudflare 1.1.1.1)** tự động vượt chặn tên miền `xoilacz.ca` và bắt luồng `.m3u8` phát thẳng qua **ExoPlayer** toàn màn hình không bình luận chữ.

## Cách xuất file `.apk` trên GitHub không bị lỗi

1. Giải nén file `BongDaTV-AndroidBox-v2.zip` ra một thư mục trên máy tính.
   *(Lưu ý trên Windows/Mac: thư mục `.github` có dấu chấm ở đầu đôi khi bị ẩn — hãy bật "Hidden items" trong File Explorer để chắc chắn kéo cả thư mục `.github` lên GitHub).*
2. Tạo một Repository mới trên GitHub -> chọn **uploading an existing file** -> kéo toàn bộ các file và thư mục bên trong (`app`, `.github`, `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`) thả vào -> bấm **Commit changes**.
3. Mở tab **Actions** trên GitHub -> bấm vào workflow **Build Android TV Box APK (Android 9+)** -> chờ khoảng 2–3 phút tới khi hiện tích xanh ✅.
4. Kéo xuống mục **Artifacts** ở cuối trang -> tải **`BongDaTV-Android9Plus-APK`** về máy tính, giải nén ra file **`BongDaTV-Android9Plus.apk`** để cài lên đầu Android TV Box!
