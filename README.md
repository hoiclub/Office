# Office

Ứng dụng văn phòng Android ngoại tuyến (Word `.docx`/`.doc`, Excel `.xlsx`/`.xls`, PDF, Quét tài liệu Camera thành PDF, In LAN/Wi-Fi Direct có xem trước & chọn vùng in, Dịch ngoại tuyến & AI).

## Cài đặt & Cập nhật 1 chạm từ GitHub (Không cần giải nén)

Mỗi lần đẩy mã lên nhánh `main` (hoặc vào tab **Actions → Build & Publish Office APK → Run workflow**), GitHub sẽ **tự động tăng số phiên bản** và **ký bằng đúng khóa cũ** (`debug.keystore.base64`) để bạn cài đè trực tiếp như một bản cập nhật, **giữ nguyên toàn bộ tài liệu và cài đặt**.

### Cách tải & cập nhật
1. Vào mục **Releases** bên phải trang GitHub của dự án (hoặc đường dẫn cố định):
   `https://github.com/<tai-khoan>/<ten-repo>/releases/latest/download/Office-latest.apk`
2. Bấm tải **`Office-latest.apk`**.
3. Mở file vừa tải → bấm **Cập nhật (Update)**.

> Không cần giải nén file ZIP, không cần gỡ bản cũ.

### Build Release tùy chọn (nếu dùng khóa riêng)
Nếu muốn tạo thêm bản `Office-release-latest.apk` tối ưu R8/ProGuard bằng khóa riêng, thêm 3 Secret trong **Settings → Secrets and variables → Actions**: `KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`. Lưu ý: nếu bạn đã cài `Office-latest.apk`, hãy tiếp tục dùng `Office-latest.apk` để cài đè giữ dữ liệu.

## Build trên máy tính
```bash
chmod +x gradlew
base64 -d debug.keystore.base64 > debug.keystore
./gradlew :app:assembleDebug
```
