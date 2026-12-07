# SolarWallpaper (Android Live Wallpaper – v1.2.0)

Akkuschonendes, 100 % offline arbeitendes Android-Live-Wallpaper in Kotlin + Jetpack Compose für dynamische Bilderserien nach Sonnenaufgang, Sonnenstand und Sonnenuntergang.

## Neu in v1.2.0
- **App-interner WebP-Cache für 40+ MB Bilder:** Große 5K/6K-PNGs (z. B. 6016×6016 macOS-Serien) werden beim Ordner-Import einmalig über Androids `ImageDecoder` speicherschonend in optimierte Display-WebPs (~500 KB) und winzige Vorschau-WebPs (~35 KB) umgewandelt. Der RAM-Cache arbeitet nun byte-basiert und hält alle Bilder sicher unterhalb des 4096-px-GPU-Limits.
- **Konfigurierbarer Bildausschnitt & Parallax:** Du kannst frei festlegen, welcher Bildausschnitt auf deinem Haupt-Homebildschirm liegt (Standard: **Bildmitte 50 %** – auch wenn der Homebildschirm ganz links liegt!) sowie die Parallax-Richtung (**Home links →**, **← Home mittig →**, **← Home rechts** oder **Aus**) und Bewegungsstärke inkl. direktem Seiten-Wisch-Test in der Vorschau.

## Update im GitHub-Repository
1. ZIP entpacken und im Ordner `SolarWallpaper` alle Dateien **außer `.github` und `.gitignore`** markieren.
2. Im GitHub-Repo auf **Add file → Upload files** klicken, per Drag & Drop reinziehen und **Commit changes** drücken.
3. Unter **Actions → Summary → Artifacts** die neue `SolarWallpaper-APK` (v1.2.0) laden und einfach über deine bisherige Version drüberinstallieren.
