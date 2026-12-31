# Office

Ứng dụng văn phòng Android ngoại tuyến (Word `.docx`/`.doc`, Excel `.xlsx`/`.xls`, PDF, Quét tài liệu Camera thành PDF, In LAN/Wi-Fi Direct, Dịch ngoại tuyến & Gemini AI).

## Đóng gói APK tự động trên GitHub

Kho mã đã được cấu hình sẵn **GitHub Actions** tại `.github/workflows/build-apk.yml`.

### Cách dùng nhanh (không cần cài Android Studio)
1. Đẩy toàn bộ dự án lên GitHub (nhánh `main` hoặc `master`).
2. Vào tab **Actions** trên GitHub → chọn workflow **Build Android APK** (tự động chạy khi push hoặc bấm **Run workflow**).
3. Chờ build hoàn tất → kéo xuống mục **Artifacts** → tải **`Office-debug-apk`** về giải nén để cài đặt trực tiếp lên điện thoại Android.

### Ký bản Release chính thức (tùy chọn)
Nếu muốn GitHub tự đóng gói thêm bản **`Office-release-apk`** đã tối ưu R8/ProGuard và ký bằng khóa riêng của bạn, hãy vào **Settings → Secrets and variables → Actions** và thêm 3 secret sau:

- `KEYSTORE_BASE64`: nội dung file `.jks` (với `alias = upload`) đã mã hóa Base64 (`base64 -w0 my-upload-key.jks`).
- `STORE_PASSWORD`: mật khẩu keystore.
- `KEY_PASSWORD`: mật khẩu key.

Không commit file `.jks`, `.keystore` hoặc `.env` lên GitHub (đã được chặn sẵn trong `.gitignore`).

## Build APK trên máy tính
Yêu cầu: **JDK 21** và **Android SDK (`android-36.1`)**.

```bash
chmod +x gradlew
base64 -d debug.keystore.base64 > debug.keystore
./gradlew :app:assembleDebug
```

File APK đầu ra nằm tại `app/build/outputs/apk/debug/app-debug.apk`.
