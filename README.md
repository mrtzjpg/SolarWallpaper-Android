# SolarWallpaper (Android Live Wallpaper)

Ein akkuschonendes, 100 % offline arbeitendes Android-Live-Wallpaper in Kotlin + Jetpack Compose, das deine eigenen Bilderserien (z. B. klassische macOS-Wallpaper wie *Mojave*, *Catalina* oder *Big Sur* oder eigene 4-Phasen-Fotos) exakt nach Sonnenaufgang, Sonnenstand und Sonnenuntergang mit sanftem Crossfade überblendet.

## Features
- **100 % Offline-Sonnenstandsberechnung (NOAA):** Berechnet Sonnenaufgang, Sonnenhöchststand, Sonnenuntergang, bürgerliche Dämmerung und Sonnenhöhenwinkel lokal aus Datum und Koordinaten – ganz ohne Internet oder API-Key.
- **Dynamische Jahreszeiten-Anpassung:** Dehnt und staucht die Bilderserie automatisch anhand der realen Tageslänge. Zwei Modi wählbar: *Ausgewogen (4 Anker)* und *Tageslicht-Fokus (ideal für 16er-macOS-Serien)*.
- **Ordner-Import ohne Speicher-Berechtigungen (SAF):** Wähle einfach einen beliebigen Ordner mit JPG-, PNG- oder WebP-Dateien. Natürliche Nummernsortierung stellt sicher, dass `bild_2.jpg` vor `bild_10.jpg` landet.
- **Sanftes Crossfade + Parallax:** Hermite-Smoothstep-Überblendung mit einstellbarer Übergangsbreite (0–100 %), Startbild-Offset und optionalem Homescreen-Parallax.
- **24h-Vorschau-Slider & Zeitraffer:** Teste den kompletten Tagesverlauf inklusive exakter Sonnenzeiten direkt in der App – inklusive integriertem prozeduralem Berg-/Himmel-Wallpaper als Fallback, falls noch kein Ordner gewählt wurde.
- **Akkuschonend:** Zeichnet im Hintergrund nicht permanent neu, sondern nur beim Einschalten/Entsperren, beim Homescreen-Scrollen (Parallax) und einmal pro Minute bei sichtbarem Startbildschirm.

## Fertige APK automatisch über GitHub Actions bauen (ohne Android Studio)
1. Entpacke dieses Projekt-ZIP.
2. Erstelle auf GitHub ein neues Repository (kann gerne **Private** sein) und lade alle Dateien hoch – wichtig ist, dass der Ordner `.github/workflows/build-apk.yml` mit hochgeladen wird.
3. Öffne im Repository den Reiter **Actions** → der Workflow **Android APK Build** startet automatisch (oder lässt sich über **Run workflow** manuell auslösen).
4. Nach ca. 2 Minuten findest du ganz unten im Workflow-Durchlauf unter **Artifacts** die Datei **`SolarWallpaper-APK`** (`SolarWallpaper-debug.apk`).
5. Lade die APK aufs Android-Handy herunter und installiere sie (ggf. „Installation aus unbekannten Quellen“ für den Browser/Dateimanager erlauben).

## Lokaler Build (optional mit Android Studio)
Projektordner in Android Studio (Ladybug oder neuer, JDK 17) öffnen → **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
