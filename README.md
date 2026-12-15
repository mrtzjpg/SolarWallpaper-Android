# SolarWallpaper

A lightweight, battery-friendly, 100% offline Live Wallpaper app for Android that blends your own image series—such as WinDynamicDesktop `.ddw` themes, classic macOS dynamic wallpapers, or custom photo sets—based on the real position of the sun.

*Note: This app was programmed with the help of Google Gemini.*

---

## Features

- **100% Offline Solar Calculation:** Computes sunrise, solar noon, sunset, civil twilight, and exact solar elevation locally using the NOAA solar algorithm from date and coordinates—no internet connection, API key, or tracking required.
- **`.ddw` & `.zip` Theme Importer + Folder Import:** Directly import WinDynamicDesktop `.ddw` archives (automatically reading `theme.json` with exact sunrise/day/sunset/night phase lists and credits), plain `.zip` archives, or local folders (JPG, PNG, WebP, BMP, and single-frame HEIC on Android 9+). Includes a shortcut to browse community themes on `windd.info/themes/` in your browser.
- **5-Theme Switcher:** Store up to 5 imported themes in the internal WebP cache and switch between them (or the built-in procedural mountain sky) with a single tap.
- **Built-In WebP Cache for Large Files (40+ MB):** High-resolution 5K/6K PNGs are optimized once during import into fast display-sized WebP files (~500–800 KB, safely below GPU texture limits) and compact preview thumbnails, backed by a byte-bounded RAM cache.
- **Dynamic Material You Colors (Android 12+):** Optionally updates Android's Material You system color palette via `WallpaperColors` whenever the active frame or theme changes.
- **Configurable Home Screen Framing & Parallax:** Choose *Home Left →*, *← Home Center →*, *← Home Right*, or *Off (Fixed)*, set your exact home screen framing (default: `50%` center), adjust parallax intensity, and test page swiping right in the live preview.
- **10 Languages Included:** English, German, Chinese (Simplified), Hindi, Spanish, French, Arabic, Portuguese, Russian, and Japanese (with Android 13+ per-app language support).
- **Automatic Location Updates While Traveling (Optional):** Low-power `WorkManager` background check (6 / 12 / 24 h + timezone changes) updating coordinates after moving 20 km.

---

## Download & Installation

1. Open **Releases** and download the latest `.apk` from **Assets** *(Android 8.0 / API 26 or newer)*.
2. Install the APK on your Android device.
3. Import a `.ddw`/`.zip` theme or folder, check the 24h preview, and tap **Set as Live Wallpaper**.
