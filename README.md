# SolarWallpaper

A lightweight, battery-friendly, 100% offline Live Wallpaper app for Android that blends your own image series—such as classic macOS dynamic wallpapers (*Mojave*, *Catalina*, *Big Sur*) or custom photo sets—based on the real position of the sun.

Instead of relying on fixed clock schedules, the app dynamically adapts to the actual length of the day throughout the year: bright daytime frames stay active longer in summer, while twilight and night set in earlier in winter.

*Note: This app was programmed with the help of Google Gemini.*

---

## Features

- **100% Offline Solar Calculation:** Computes sunrise, solar noon, sunset, civil twilight, and exact solar elevation locally using the NOAA solar algorithm from date and coordinates—no internet connection, API key, or tracking required.
- **Dynamic Seasonal Mapping:** Choose between two solar mapping modes:
  - *Balanced:* 4 evenly spaced anchors (sunrise, solar noon, sunset, solar midnight)—ideal for 4- or 8-image sets.
  - *Daylight-Focused (macOS):* Allocates more frames between dawn and dusk—tailored for 16-image macOS series.
  - Includes a **Start Frame Offset (-50% to +50%)** in case frame `#1` of your series starts at midnight rather than sunrise.
- **Folder Import (No Broad Storage Permission):** Select any folder containing JPG, PNG, WebP, or BMP files via Android's Storage Access Framework (SAF). Filenames are sorted naturally (`image_2.jpg` before `image_10.jpg`) and EXIF rotations are handled automatically.
- **Built-In WebP Cache for Large Files (40+ MB):** High-resolution 5K/6K PNGs are optimized once in the background with a progress bar into display-sized WebP files (~500–800 KB, safely below Android's GPU texture limit) plus lightweight preview thumbnails. A byte-based RAM cache keeps memory usage predictable and scrolling smooth.
- **Smooth Crossfade:** Transitions between adjacent frames using a smoothstep curve, adjustable from `0%` (hard cut) to `100%` (continuous blend).
- **Configurable Home Screen Framing & Parallax:**
  - 4 modes: *Home Left →* (default for most Android launchers), *← Home Center →*, *← Home Right*, or *Off (Fixed)*.
  - Freely choose the horizontal framing for your main home screen (default: `50%` center), adjust parallax intensity, and test page swiping directly in the preview.
- **24h Preview & Built-In Fallback:** Scrub through the entire 24-hour cycle via slider or timelapse mode. If no folder is selected yet, the app renders a procedural mountain and sky scene with sun, moon, and stars.
- **Automatic Location Updates While Traveling (Optional):** A low-power background `WorkManager` job checks your coarse location at your chosen interval (6, 12, or 24 hours) and immediately upon timezone changes, updating coordinates only after moving at least 20 km. Manual coordinates and one-time location fetches are also supported.
- **Minimal Battery Usage:** Renders only when the home screen is visible (once per minute, on unlock, and during parallax swiping).

---

## Download & Installation

**Requirement:** Android 8.0 (API 26) or newer.

1. Go to the [latest release](https://github.com/mrtzjpg/SolarWallpaper-Android/releases/latest) under **Releases**.
2. Download the `.apk` file from **Assets** to your Android device.
3. Open the file to install it (you may need to allow "Install unknown apps" for your browser or file manager once).

---

## Quick Setup

1. **Select an image folder (optional):** Place your numbered images (JPG, PNG, or WebP) in a folder on your device and select it in the app. The one-time WebP cache optimization runs automatically.
2. **Set your location:** Fetch your location once, enter latitude and longitude manually, or enable automatic travel updates in the background.
3. **Preview & activate:** Check the 24h lighting cycle and home screen crop in the live preview, then activate SolarWallpaper as your Live Wallpaper.

---

## Permissions & Privacy

SolarWallpaper runs entirely on-device, requires no internet access, and does not send any data to external servers.

- **Approximate Location (`ACCESS_COARSE_LOCATION`):** Optional; used for one-time location lookup to compute local solar times.
- **Background Location (`ACCESS_BACKGROUND_LOCATION`):** Only requested if you enable automatic travel updates. Uses coarse network/fused location at long intervals instead of continuous GPS.
- **Folder Access (Storage Access Framework):** Read-only access limited strictly to the folder you select.

---

## Building from Source

Written in **Kotlin** and **Jetpack Compose** (Gradle 8.9, JDK 17, `compileSdk = 35`), developed with Google Gemini.

- **Local (Android Studio):** Clone the repository, open it in Android Studio (Ladybug or newer), and run **Build → Build Bundle(s) / APK(s)**.
- **GitHub Actions:** The included workflow (`.github/workflows/build-apk.yml`) automatically runs all unit tests (`SolarCalculatorTest`) and builds an installable APK artifact on every push to `main`.
