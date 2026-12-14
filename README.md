# EPD Clock M3 (Android Companion App)

Ứng dụng Android Jetpack Compose Material 3 điều khiển đồng hồ E-Ink **DA14585 (`DLG-CLOCK`)** và **nRF52**.

- **Firmware DA14585 đi kèm**: [chiraitori/epd-clock-fw](https://github.com/chiraitori/epd-clock-fw)

## Tính năng chính
- **Giao diện Material 3 tiếng Việt**: Dashboard trạng thái trực quan (điện áp pin, kích thước màn hình, nhiệt độ IC), lưới chọn nhanh **15 mặt đồng hồ** có icon.
- **Tự động đồng bộ giờ**: Tự sync ngày giờ ngay khi kết nối lần đầu hoặc khi đồng hồ lệch giờ.
- **Ảnh tĩnh & Cắt ghép trực tiếp**: Xem trước trên khung mô phỏng E-Ink, chạm kéo/chụm 2 ngón để crop, xoay 90°, chỉnh tương phản và chọn thuật toán Atkinson / Floyd-Steinberg / Threshold.
- **Stream Video (MP4/WebM/MKV) & GIF dài 3+ phút**: Giải mã phần cứng qua `MediaCodec`, phát trực tiếp lên đồng hồ theo nhịp ~4 FPS không cần đợi giải mã trước.
- **Cập nhật Firmware OTA từ GitHub Releases**: Tự kiểm tra và tải `hmclock.img` mới nhất từ [chiraitori/epd-clock-fw](https://github.com/chiraitori/epd-clock-fw/releases), kèm tùy chọn nạp bản tích hợp sẵn hoặc chọn file thủ công.

## Build cục bộ

```bash
./gradlew testDebugUnitTest assembleDebug
```

File APK xuất ra tại `app/build/outputs/apk/debug/app-debug.apk`. Push tag `v*` để GitHub Actions tự chạy unit test, build APK và phát hành trên GitHub Releases.
