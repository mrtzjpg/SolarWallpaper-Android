# SolarWallpaper (Android Live Wallpaper – v1.1.0)

Ein akkuschonendes, offline arbeitendes Android-Live-Wallpaper in Kotlin + Jetpack Compose, das deine eigenen Bilderserien (z. B. macOS-Wallpaper wie *Mojave*, *Catalina*, *Big Sur* oder eigene 4-Phasen-Fotos) exakt nach Sonnenaufgang, Sonnenstand und Sonnenuntergang mit sanftem Crossfade überblendet – inklusive automatischer Standortanpassung auf Reisen.

## Features
- **100 % Offline-Sonnenstandsberechnung (NOAA):** Berechnet Sonnenaufgang, Sonnenhöchststand, Sonnenuntergang, bürgerliche Dämmerung und Sonnenhöhenwinkel lokal aus Datum und Koordinaten – ganz ohne Internet oder API-Key.
- **Vollautomatische Reise-Anpassung (NEU in v1.1.0):** Ein stromsparender `WorkManager`-Job prüft im gewählten Intervall (6 / 12 / 24 Stunden) sowie sofort bei einem Zeitzonenwechsel den groben Standort (Fused/Netzwerk-Provider) und aktualisiert die Koordinaten automatisch ab 20 km Ortsveränderung.
- **Dynamische Jahreszeiten-Anpassung:** Dehnt und staucht die Bilderserie automatisch anhand der realen Tageslänge (*Ausgewogen* oder *Tageslicht-Fokus für 16er-macOS-Serien*).
- **Ordner-Import ohne Speicher-Rechte (SAF):** Beliebiger Ordner mit JPG-, PNG- oder WebP-Dateien, natürliche Sortierung (`bild_2.jpg` vor `bild_10.jpg`) und EXIF-Drehung.
- **Sanftes Crossfade + Parallax + 24h-Vorschau-Slider:** Hermite-Smoothstep-Übergänge, Startbild-Offset und integrierte prozedurale Berglandschaft als Fallback.

## Fertige APK automatisch über GitHub Actions bauen
1. ZIP entpacken und den Inhalt des Ordners `SolarWallpaper/` ins GitHub-Repository hochladen (inkl. `.github/workflows/build-apk.yml`).
2. Im Tab **Actions** den Durchlauf **Android APK Build** abwarten (~2 Minuten).
3. In der **Summary** ganz unten unter **Artifacts** die Datei **`SolarWallpaper-APK`** herunterladen und installieren (ein Update über v1.0.0 funktioniert direkt ohne Deinstallation).

## Hinweis zur Reise-Automatik unter Android 11+
Wenn du in der App den Schalter **„Automatisch auf Reisen anpassen“** aktivierst, führt Android dich zweistufig durch die Standortfreigabe: zuerst grober Standort bei Nutzung, danach öffnet sich die Android-Einstellung für **„Immer zulassen“**. Danach läuft alles vollautomatisch im Hintergrund.
