# ⚡ GameUpscaler

<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="96" alt="GameUpscaler Logo" />
</p>

<p align="center">
  <b>Tăng độ nét game (SSAA), Khóa tần số quét (Hz / FPS Cap) & Thanh đo thông số phần cứng thời gian thực qua Root (su) hoặc Shizuku</b><br />
  <i>Jetpack Compose (Material 3) • 100% Mã nguồn mở • Không quảng cáo • Không theo dõi dữ liệu</i>
</p>

<p align="center">
  <a href="https://github.com/hoanfnho7/GameUpscaler/releases/latest">
    <img src="https://img.shields.io/github/v/release/hoanfnho7/GameUpscaler?style=for-the-badge&color=00E676&label=Latest%20Release" alt="Latest Release" />
  </a>
  <a href="https://github.com/hoanfnho7/GameUpscaler/actions/workflows/build.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/hoanfnho7/GameUpscaler/build.yml?branch=main&style=for-the-badge&label=CI%20Build%20%26%20Tests" alt="CI Build & Tests" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%20%E2%80%93%2016-blue.svg?style=for-the-badge" alt="Android" />
  <img src="https://img.shields.io/badge/Mode-Root%20%7C%20Shizuku-success.svg?style=for-the-badge" alt="Root or Shizuku" />
  <img src="https://img.shields.io/badge/License-MIT-orange.svg?style=for-the-badge" alt="MIT License" />
</p>

---

## 📸 Ảnh chụp giao diện thực tế (Screenshots)

<div align="center">

| 📊 Trang chủ | ⚡ Kho game & SSAA | 🎛️ Cấu hình HUD | 📈 Biểu đồ Log |
| :---: | :---: | :---: | :---: |
| <img src="screenshots/trang-chu.jpg" width="195" alt="Trang chủ" /> | <img src="screenshots/kho-game-upscale.jpg" width="195" alt="Kho Game & SSAA" /> | <img src="screenshots/config-thanh-do.jpg" width="195" alt="Cấu hình HUD" /> | <img src="screenshots/luu-log.jpg" width="195" alt="Biểu đồ hiệu năng" /> |

| 🎮 Thanh đo HUD ingame | 📲 Phím tắt Control Center |
| :---: | :---: |
| <img src="screenshots/thanh-do.jpg" width="400" alt="Thanh đo thực tế" /> | <img src="screenshots/phim-tat.jpg" width="400" alt="Phím tắt Control Center" /> |

</div>

---

## 🇻🇳 Tiếng Việt

**GameUpscaler** là công cụ tối ưu hóa đồ họa và giám sát hiệu năng phần cứng mã nguồn mở cho Android, hỗ trợ linh hoạt cả **máy chưa Root (qua Shizuku)** lẫn **máy đã Root (`su` — Magisk / KernelSU / APatch)**.

### 🌟 Tính năng chính

- **Chạy song song Root (`su`) & Shizuku**:
  - Máy chưa Root: hoạt động đầy đủ SSAA, khóa Hz/FPS, đo FPS/Watt/nhiệt độ/CPU/RAM/VRAM qua **Shizuku**.
  - Máy đã Root (`su`): tự động phát hiện và mở khóa toàn bộ cảm biến bị SELinux hạn chế trên Android 14–16 như **% tải GPU**, **Xung nhịp GPU (MHz)** và **chuẩn bộ nhớ UFS**.
- **Tăng độ nét SSAA & Khóa tần số quét theo từng game**:
  - Nâng độ phân giải render ảo (`1.10x – 1.25x` hoặc tùy chỉnh), tự động khôi phục độ phân giải gốc & tần số quét ngay khi thoát game.
  - Khóa tần số quét màn hình (Hz) đọc động theo phần cứng màn hình thực tế (hỗ trợ cả cơ chế Vivo/iQOO OriginOS RMS Binder) và FPS Cap.
- **Thanh đo phần cứng nổi (Floating HUD — 17 thông số tùy chọn)**:
  - **Luồng nhanh (150ms – 300ms)**: FPS thực (`SurfaceFlinger --timestats` + DRM node), Frame-Time mượt hóa 8 mẫu (`ms`), Công suất điện tức thời (`W`, hỗ trợ hiệu chuẩn pin 2 cell `2x`), Mức tải GPU (`%`).
  - **Luồng độc lập 1s / 2s (chống đứng số)**: Tải CPU (`%` từ `/proc/stat`), Xung nhịp CPU (`GHz`), Xung nhịp GPU (`MHz`), VRAM (`MB`), **RAM Hệ thống (`GB`)** & **RAM App/Game (`MB/GB`)** tách riêng rõ ràng, Nhiệt độ **Pin, SoC, CPU, GPU, DDR, Camera, Vỏ máy (Skin)**.
  - Bố cục **Ngang**, **Cột dọc**, **Mini Dot**, kéo chỉnh tỷ lệ kích thước liên tục (`0.3x – 1.5x`), ẩn nhãn siêu gọn, hỗ trợ tràn viền Display Cutout, và **Thermal Guard** cảnh báo quá nhiệt / tự hạ SSAA.
- **Phím tắt Control Center (Quick Settings Tile)** & **Ghi log biểu đồ hiệu năng**:
  - Chạm trực tiếp vào thanh đo HUD để bắt đầu/dừng ghi (`● REC`), xem lại biểu đồ FPS, 1% Low FPS, Janks, Công suất (`W` / `mWh`), Nhiệt độ và xuất file CSV.
- **Tự động kiểm tra & cập nhật trong app (OTA)**:
  - Tự thông báo khi có bản phát hành mới trên GitHub, hiển thị danh sách thay đổi và tải cài đặt trực tiếp ngay trong ứng dụng.

---

### 🔐 Minh bạch Quyền & Bảo mật (Permissions & Privacy)

Ứng dụng **không chứa quảng cáo, không SDK theo dõi, không gửi bất kỳ dữ liệu cá nhân nào ra máy chủ bên ngoài**. Toàn bộ mã nguồn được biên dịch tự động trên GitHub Actions kèm mã kiểm tra **SHA-256**.

| Quyền / Cơ chế | Mục đích sử dụng duy nhất |
| :--- | :--- |
| **Root (`su`) / Shizuku** | Chỉnh độ phân giải `wm size/density`, khóa Hz/FPS, đọc `SurfaceFlinger`, `dumpsys gpu`, `/proc/stat`, cảm biến nhiệt độ `/sys/class/thermal`. |
| `SYSTEM_ALERT_WINDOW` | Vẽ thanh đo thông số phần cứng nổi trên màn hình game. |
| `QUERY_ALL_PACKAGES` | Liệt kê danh sách ứng dụng/game đã cài để người dùng chọn cấu hình riêng cho từng game. |
| `INTERNET` | **Chỉ** gọi `api.github.com/repos/hoanfnho7/GameUpscaler/releases/latest` để kiểm tra bản cập nhật mới và tải APK từ GitHub Releases khi người dùng bấm đồng ý. |
| `REQUEST_INSTALL_PACKAGES` | Mở trình cài đặt hệ thống Android sau khi người dùng tải xong bản cập nhật APK trong app. |
| `FOREGROUND_SERVICE` | Giữ thanh đo HUD hoạt động ổn định, không bị hệ thống đóng ngầm khi đang chơi game. |

---

### 🚀 Cài đặt & Sử dụng

1. Tải file `.apk` mới nhất tại **[GitHub Releases](https://github.com/hoanfnho7/GameUpscaler/releases/latest)** (có thể đối chiếu mã `SHA-256` kèm theo).
2. **Nếu máy đã Root (Magisk / KernelSU / APatch)**: Mở **GameUpscaler** → cấp quyền Superuser ở **Bước 1** (không cần cài Shizuku).
3. **Nếu máy chưa Root**: Cài và kích hoạt **[Shizuku](https://shizuku.rikka.app)** qua Gỡ lỗi không dây (Wireless Debugging) hoặc ADB → cấp quyền cho **GameUpscaler**.
   > 💡 *Lưu ý cho Vivo/iQOO (OriginOS), Xiaomi (HyperOS), Oppo/Realme:* Bật thêm mục **Gỡ lỗi USB (Cài đặt bảo mật)** / **Disable permission monitoring** trong Tùy chọn nhà phát triển để chỉnh kích thước màn hình.
4. Cấp quyền **Hiển thị trên ứng dụng khác (Overlay)** và tắt tối ưu hóa pin cho app.

---

## 🇺🇸 English

**GameUpscaler** is an open-source Android graphics upscaler (SSAA), per-game refresh-rate/FPS manager, and real-time hardware telemetry HUD built with **Jetpack Compose (Material 3)**. It works seamlessly with **Root (`su`)** or **non-root Shizuku**.

### ✨ Key Features

- **Dual Privilege Engine (Root `su` & Shizuku)**:
  - Works without root via **Shizuku** (`wm size/density`, SurfaceFlinger FPS, thermal sensors, RAM/VRAM).
  - Automatically unlocks SELinux-restricted hardware counters (**GPU Load %**, **GPU Clock MHz**, **UFS spec version**, direct kernel battery sensor) when running on a **Rooted** device (Magisk / KernelSU / APatch).
- **Per-Game SSAA, Refresh Rate Lock & FPS Cap**:
  - Render games at `1.10x – 1.25x` (or custom scale) with automatic restore to native resolution & refresh rate when exiting the game.
  - Dynamic display refresh-rate detection (`DisplayManager.supportedModes`) + Vivo/iQOO OriginOS RMS Binder refresh-rate lock support.
- **17-Metric Floating Telemetry HUD**:
  - **Fast Loop (150ms – 300ms)**: Precise 0.1 FPS (`SurfaceFlinger --timestats` + DRM fallback), 8-frame rolling Frame-Time (`ms`), instant Wattage (`W`, with Dual-Cell `2x` calibration), GPU Load (`%`).
  - **Dedicated 1s/2s Stats Loop**: CPU Load (`%`), CPU Clock (`GHz`), GPU Clock (`MHz`), VRAM (`MB`), separated **System RAM (`GB`)** & **App/Game RAM (`MB/GB`)**, and live **Battery, SoC, CPU, GPU, DDR, Camera, Skin** temperatures.
  - Horizontal / Vertical / Mini Dot presets, continuous `0.3x – 1.5x` scaling, concise mode, Display Cutout support, Quick Settings Tile, and **Thermal Guard**.
- **Session Recording & Analytics**: Tap HUD to record (`● REC`) FPS, 1% Low FPS, janky frames, Wattage/mWh, and temperatures with interactive charts & CSV export.
- **In-App OTA Updater**: Automatically checks GitHub Releases, previews release notes, and downloads/installs updates directly inside the app.

### 🔐 Privacy & Permissions

Zero ads, zero analytics, zero third-party servers. `INTERNET` is strictly used to query GitHub Releases API (`hoanfnho7/GameUpscaler`) and download official APKs when requested by the user. Every official release APK is signed via GitHub Actions Secrets and ships with a `.sha256` checksum.

### 🛠️ Build from Source

Anyone can audit and build the APK directly from source:

```bash
git clone https://github.com/hoanfnho7/GameUpscaler.git
cd GameUpscaler
./gradlew testReleaseUnitTest assembleRelease
```

*(Release builds without a local `keystore.properties` automatically fall back to Android's debug signing key for local verification.)*

---

## 📜 License

Distributed under the [MIT License](LICENSE).
