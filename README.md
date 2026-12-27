# InkReader (E-Ink Edition for iFLYTEK AINOTE Air 2) — v0.2.0

Ứng dụng đọc sách Android siêu nhẹ tối ưu chuyên sâu ở tầng phần mềm & dựng hình cho **iFLYTEK AINOTE Air 2 (`XF-DX-B282E`, 8.2" Carta 1200 E-Ink 1440×1920, bút EMR có tẩy & nút hông, Android 11, 32 GB bộ nhớ)** — **không dùng WebView**, **không cần Google Play Services**.

## Mới ở v0.2.0 — Tối ưu chuyên sâu iFLYTEK AINOTE Air 2
1. **Theme E-Ink 0ms tuyệt đối & Chống chạm nhầm Quick Bar:**
   - Tắt hoàn toàn hiệu ứng chuyển Activity (`overridePendingTransition(0, 0)`), tắt triệt để ripple (`LocalRippleConfiguration = null`, `NoRippleIndication`, `selectableItemBackground = @null`) và tắt hiệu ứng kéo giãn overscroll (`LocalOverscrollConfiguration = null`, `overScrollMode = never`).
   - Bổ sung **Vùng an toàn đáy Quick Bar (`32dp` mặc định, tùy chỉnh `0 / 24 / 32 / 40dp`)** trên trình đọc, thư viện và trình duyệt Drive để không bao giờ kích hoạt nhầm cử chỉ Quick Bar hệ thống của AINOTE Air 2.
2. **Động cơ dựng trang Bitmap nạp trước `X-1 / X / X+1` (0ms page swap):**
   - `EInkPageBitmapEngine` phân trang bằng Android `StaticLayout` + `TextPaint` trên luồng nền (`Dispatchers.Default`), dựng sẵn trang `X-1`, `X`, `X+1` thành bộ đệm `Bitmap` `RGB_565` (tiết kiệm 50% RAM cho máy 4 GB) kèm **Paint Stroke Embolden (`0.0–1.2px`)** bù độ mảnh nét chữ E-Ink.
   - `EInkBitmapPageView` hoán đổi `Bitmap` trực tiếp lên `Canvas` với 0ms reflow và xử lý **Vùng chạm lật trang `ACTION_UP` tức thì** (3 chế độ: Chuẩn Trái/Phải, 1 tay phải, Trên/Dưới) không chờ trễ double-tap.
   - `PdfPageRenderer` nạp trước trang PDF `X+1` & `X-1` trong RAM và mặc định **PDF Auto-Crop Fit-to-Width** lấp đầy chiều rộng 8.2".
3. **Tích hợp bút EMR Stylus nguyên bản (`EmrStylusOverlayView`):**
   - **Chống tỳ tay (Palm Rejection):** phân biệt chặt `MotionEvent.getToolType`: `TOOL_TYPE_STYLUS` vẽ/đánh dấu trực tiếp, bỏ qua `TOOL_TYPE_FINGER` khi đầu bút đang lơ lửng (`onHoverEvent`), đang viết hoặc trong 350ms sau nét bút.
   - **Tẩy đuôi bút tự động (`TOOL_TYPE_ERASER`):** lật ngược bút EMR để tẩy nét giao cắt tức thì.
   - **Nút hông bút (`BUTTON_STYLUS_PRIMARY`):** bấm nút hông để chuyển nhanh giữa **Bút viết** và **Bút đánh dấu**.
   - **Vẽ độ trễ thấp `invalidate(dirtyRect)`:** chỉ làm mới vùng chữ nhật bao nét bút vừa vẽ trên lớp phủ trong suốt, không bao giờ dựng lại bitmap trang sách bên dưới. Lưu nét bút bền vững vào Room (`page_ink_annotations`).
4. **Tìm kiếm toàn văn offline SQLite FTS4 (Room v2 `MIGRATION_1_2`):**
   - Bảng ảo `@Fts4` (`book_text_fts`) tự động đánh chỉ mục nội dung chương sách tiếng Việt/tiếng Anh để tìm kiếm trong sách tức thì ngoại tuyến.
5. **Đồng bộ nền & Tải sách lớn Google Drive bằng AndroidX `WorkManager`:**
   - `DriveBackupSyncWorker` đồng bộ định kỳ tiến độ/ghi chú/dấu trang lên `InkReader Backup/inkreader_backup.json` kèm tự động làm mới OAuth token thầm lặng.
   - `DriveBookDownloadWorker` xếp hàng tải nền tệp EPUB/PDF/AZW3 lớn an toàn ngay cả khi màn E-Ink ngủ hoặc bật tiết kiệm pin mạnh.

## Các tính năng nền tảng từ v0.1.0
- Hỗ trợ **EPUB, PDF, AZW3/MOBI (không DRM, cả PalmDOC lẫn HUFF/CDIC)**.
- Kết nối Google Drive không cần Play Services (Link công khai Zero-setup, OAuth 2.0 PKCE Loopback, API Key, giải phóng bộ nhớ 32 GB giữ nguyên tiến độ).
- 3 chủ đề E-Ink tương phản cao (`Trắng E-Ink #FFFFFF`, `Giấy ấm`, `Đêm E-Ink`), làm mới chống bóng ma thủ công & tự động (`1/5/10/20 trang`), tương thích sao lưu JSON v4 với **FoldReader** và **InkReader-iOS**.

## Cài đặt lên iFLYTEK AINOTE Air 2
```bash
adb install -r InkReader-0.2.0-eink-release.apk
```
Hoặc biên dịch từ mã nguồn: `./gradlew testDebugUnitTest assembleRelease`.
