<p align="center">
  <img src="docs/assets/readme-banner.png" alt="SolarWallpaper — Dynamic Live Wallpaper for Android" width="100%" />
</p>

<p align="center">
  <a href="https://github.com/mrtzjpg/SolarWallpaper-Android/releases">
    <img src="https://img.shields.io/badge/release-v1.3.0-FFD580?style=flat-square&labelColor=11131A" alt="Release v1.3.0" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-3DDC84?style=flat-square&labelColor=11131A&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-7F52FF?style=flat-square&labelColor=11131A&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/100%25%20Offline-NOAA%20Solar%20Math-F5A94C?style=flat-square&labelColor=11131A" alt="100% Offline" />
  <img src="https://img.shields.io/badge/Languages-10-BAC6EA?style=flat-square&labelColor=11131A" alt="10 Languages" />
</p>

<p align="center">
  <strong>A lightweight, battery-friendly, 100% offline Live Wallpaper app for Android.</strong><br/>
  Seamlessly blends WinDynamicDesktop <code>.ddw</code> themes, macOS dynamic wallpaper series,<br/>
  or your own photo collections to the exact real-world position of the sun.
</p>

<p align="center">
  <a href="#features">Features</a> &nbsp;·&nbsp;
  <a href="#screenshots">Screenshots</a> &nbsp;·&nbsp;
  <a href="#solar-phases">Solar Phases</a> &nbsp;·&nbsp;
  <a href="#compatibility">Compatibility</a> &nbsp;·&nbsp;
  <a href="#download--installation">Download</a> &nbsp;·&nbsp;
  <a href="#build-from-source">Build</a>
</p>

---

## Screenshots

<p align="center">
  <em>Showcased on Google Pixel 10 Pro</em>
</p>

<table align="center">
  <tr>
    <td align="center"><img src="docs/assets/play-store/01-hero.png" alt="Synced to the sun" width="240" /></td>
    <td align="center"><img src="docs/assets/play-store/02-solar-math.png" alt="Offline solar math & 24h preview" width="240" /></td>
    <td align="center"><img src="docs/assets/play-store/03-themes.png" alt="5-theme switcher & .ddw import" width="240" /></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/play-store/04-parallax.png" alt="Home screen framing & parallax" width="240" /></td>
    <td align="center"><img src="docs/assets/play-store/05-material-you.png" alt="Dynamic Material You colors" width="240" /></td>
    <td align="center"><img src="docs/assets/play-store/06-closer.png" alt="Feature overview" width="240" /></td>
  </tr>
</table>

<p align="center">
  <img src="docs/assets/play-store/feature-graphic.png" alt="SolarWallpaper Google Play Feature Graphic" width="740" />
</p>

---

## Features

| Feature | Description |
| :--- | :--- |
| **100% Offline Solar Math** | Computes sunrise, solar noon, sunset, civil twilight, and exact solar elevation locally using the NOAA solar algorithm from date and coordinates — no internet connection, API key, or tracking required. |
| **`.ddw` / `.zip` & Folder Importer** | Directly import WinDynamicDesktop `.ddw` archives (reading `theme.json` for exact sunrise/day/sunset/night phase lists and credits), plain `.zip` archives, or local folders. Includes a built-in shortcut to browse community themes on [`windd.info/themes/`](https://windd.info/themes/). |
| **5-Theme Switcher** | Store up to 5 imported themes inside the internal WebP cache and switch between them — or the built-in procedural mountain sky — with a single tap. |
| **Built-In WebP Cache** | High-resolution 5K/6K PNGs (40+ MB) are optimized once during import into fast display-sized WebP files (~500–800 KB, safely under GPU texture limits) and compact thumbnails, backed by a byte-bounded RAM cache. |
| **Dynamic Material You (Android 12+)** | Optionally updates Android's system-wide Material You palette via `WallpaperColors` whenever the active frame or theme changes. |
| **Home Screen Framing & Parallax** | Choose *Home Left →*, *← Home Center →*, *← Home Right*, or *Off (Fixed)*, set your exact framing anchor (`50%` center by default), tune parallax intensity, and test page swiping right inside the live preview. |
| **24h Interactive Preview** | Scrub through the entire 24-hour cycle with live sun elevation, frame crossfade percentage, and one-tap timelapse playback. |
| **Travel Location Sync (Optional)** | Low-power `WorkManager` background check (6 / 12 / 24 h + timezone changes) updates coordinates automatically after moving 20 km. |
| **10 Built-In Languages** | English, German, Chinese (Simplified), Hindi, Spanish, French, Arabic, Portuguese, Russian, and Japanese — with Android 13+ per-app language support. |

---

## Solar Phases

The built-in procedural mountain landscape smoothly interpolates sky gradients, star visibility, sun disc glow, and parallax mountain silhouettes across five exact solar elevation keyframes:

| Solar Elevation | Phase | Sky & Lighting |
| :---: | :--- | :--- |
| **`-18°`** | Deep Night | Dark midnight zenith (`#070B1A` → `#1A2748`), full starfield |
| **`-6°`** | Civil Twilight / Blue Hour | Indigo-plum transition (`#121D42` → `#8C5375`), fading stars |
| **`0°`** | Sunrise & Sunset (Golden Hour) | Slate blue to warm apricot horizon (`#2B4170` → `#F39C6B`), low sun glow |
| **`+8°`** | Morning / Late Afternoon | Crisp blue fading into warm amber mist (`#2E6BA8` → `#F7CE8B`) |
| **`+35°`** | Solar Noon | Bright daylight sky (`#1D64B5` → `#BDE0F7`), high sun |

For imported image series, choose between **Balanced** (4 evenly spaced anchors for 4- or 8-image sets), **Daylight Focus (macOS)** (more frames between dawn and dusk for 16-image sets like *Mojave* or *Catalina*), or exact **`.ddw` phase timings** parsed automatically from `theme.json`.

---

## Compatibility

| Category | Supported |
| :--- | :--- |
| **Android Version** | Android 8.0 Oreo (API 26) or newer |
| **Material You Dynamic Colors** | Android 12+ (API 31+) |
| **Per-App Language Picker** | Android 13+ (API 33+) |
| **Theme Archives** | WinDynamicDesktop `.ddw`, plain `.zip` |
| **Image Formats** | JPG, PNG, WebP, BMP, single-frame HEIC (Android 9+) |
| **Permissions** | Location (optional, for sunrise/sunset math); Background Location (optional, for travel auto-updates) |
| **Network Usage** | None (100% offline; optional browser shortcut for `windd.info/themes/`) |

---

## Download & Installation

1. Open [**Releases**](https://github.com/mrtzjpg/SolarWallpaper-Android/releases) and download the latest `.apk` from **Assets** *(Android 8.0 / API 26 or newer)*.
2. Install the APK on your Android device.
3. Import a `.ddw`/`.zip` theme or photo folder, verify your 24h preview, and tap **Set as Live Wallpaper**.

---

## Build from Source

```bash
git clone https://github.com/mrtzjpg/SolarWallpaper-Android.git
cd SolarWallpaper-Android

# Build debug APK
./gradlew assembleDebug

# Run solar calculator unit tests
./gradlew testDebugUnitTest
```

Requires **JDK 17** and **Android SDK 35**.

---

## Project Assets

- Vector app logo: [`docs/assets/logo.svg`](docs/assets/logo.svg) · [`docs/assets/logo.png`](docs/assets/logo.png)
- README hero banner: [`docs/assets/readme-banner.png`](docs/assets/readme-banner.png)
- Google Play Store screenshots (`1080×1920`) & Feature Graphic (`1024×500`): [`docs/assets/play-store/`](docs/assets/play-store/)
- Interactive screenshot editor project: [`store-screenshots/`](store-screenshots/)

---

## Credits

- *Note: This app was programmed with the help of Google Gemini.*
- Community `.ddw` dynamic desktop themes format by [WinDynamicDesktop](https://windd.info/themes/).
- Solar position calculations based on the NOAA Solar Calculator algorithms.

<p align="center">
  <img src="docs/assets/logo.png" alt="SolarWallpaper Logo" width="56" />
</p>
