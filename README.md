# InkReader (E-Ink Edition for iFLYTEK AINOTE Air 2) — v0.1.0

Phiên bản kế thừa từ **FoldReader v0.8.0**, được tinh gọn tối đa dung lượng và thiết kế chuyên biệt cho **iFLYTEK AINOTE Air 2 (`XF-DX-B282E`, 8.2" Carta 1200 E-Ink 1440×1920, Android 11, 32 GB bộ nhớ)** với trọng tâm **đọc sách E-Ink mượt 0ms animation** và **kết nối Google Drive trực tiếp không cần Google Play Services**.

## Điểm nổi bật dành riêng cho iFLYTEK AINOTE Air 2
1. **Siêu gọn nhẹ (bỏ bloat & `material-icons-extended`)**:
   - Loại bỏ các thư viện cồng kềnh (`androidx.window`, `material-icons-extended`, WebView, TTS nặng, hiệu ứng 3D).
   - Dung lượng cài đặt cực nhỏ cho máy 32 GB đang còn ít trống, khởi động nhanh trên CPU RK3566 4 GB RAM.
2. **Kết nối Google Drive trực tiếp (không cần Play Services certification)**:
   - **Link Thư mục / Tệp chia sẻ (Zero-setup)**: dán URL thư mục hoặc tệp Drive (`Anyone with the link`), tự liệt kê EPUB/PDF/AZW3/MOBI, ghim kho sách Drive và chọn tải hàng loạt thẳng về máy.
   - **Tài khoản Google Drive cá nhân (OAuth 2.0 PKCE + Loopback / Token)**: duyệt `My Drive`, tìm kiếm sách trên Drive, tải sách đọc offline và đồng bộ/khôi phục file sao lưu JSON (`InkReader Backup`).
   - **Trình chọn hệ thống Android (SAF)**: hỗ trợ chọn nhiều file cùng lúc từ bộ nhớ máy hoặc Drive DocumentProvider.
   - **Tiết kiệm bộ nhớ 32 GB thông minh**: hỗ trợ **Gỡ tệp khỏi máy (giữ nguyên tiến độ, ghi chú & dấu trang)** cho sách đã tải từ Drive và **Tải lại 1 chạm** đọc đúng trang cũ khi cần.
3. **Ưu tiên màn hình E-Ink Carta 1200**:
   - **0ms Transition / Zero-Ghosting**: bỏ hoàn toàn hiệu ứng fade, trượt, shadow đổ bóng hay ripple làm nhòe mực E-Ink.
   - **3 nền tương phản cao**: `Trắng E-Ink (#FFFFFF)`, `Giấy E-Ink ấm (#F8F4EA)`, `Chế độ Đêm E-Ink (#000000)`.
   - **Làm mới màn hình E-Ink (Anti-Ghosting Flash)**: nút làm mới tức thì trên thanh đọc hoặc tự động mỗi `1 / 5 / 10 / 20 trang`.
   - **Tăng độ đậm nét chữ E-Ink** (`W400` / `W500` / `W600`), **chuyển xám & tăng tương phản PDF (`1.0x – 2.2x`)**, tự cắt lề trắng PDF, thanh chân trang hiển thị **Chương · Trang · % · Giờ · Pin %**, và nhận thao tác chạm/bút cảm ứng highlight gạch dưới rõ nét.
   - Tương thích khôi phục dữ liệu sao lưu JSON v1/v2/v3 từ **FoldReader**.

## Cài đặt lên iFLYTEK AINOTE Air 2
```bash
adb install -r InkReader-0.1.0-eink-release.apk
```
Hoặc chép trực tiếp file APK vào máy và mở để cài đặt.
