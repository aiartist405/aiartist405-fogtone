# Fogtone – misty sepia home screen for Android

A home-screen (launcher) app styled after the foggy-forest look:

- **Big bold date** (e.g. `01`) with the **month in gold handwriting** overlapping it, and the **time** underneath. Updates live and follows your phone's language and 12/24-hour setting.
- **Any photo you choose** is colour-graded into the same misty sepia: warm parchment highlights, a light fog at the top, and a dark forest-floor fade at the bottom. A slider sets how strong the grade is.
- **Gold icons on dark rounded buttons**: a 4 × 2 dock in the bottom right, plus an app drawer where every icon is recoloured the same way.
- Until you pick a photo, a painted misty pine forest is used.

Needs Android 8.0 or newer. Android 13+ gives the cleanest gold icons, because it uses each app's "themed icon" layer.

---

## Getting the APK

### Option A: GitHub (no software to install)
1. Create a new repository on github.com and upload the contents of this folder (keep the `.github` folder).
2. Open the **Actions** tab. The **Build APK** workflow runs automatically (or press *Run workflow*).
3. When it finishes (about 3–5 min), open the run and download **Fogtone-apk** under *Artifacts*. Unzip it to get `app-release.apk`.

### Option B: Android Studio
1. Open this folder in Android Studio and let it sync.
2. *Build → Build App Bundle(s) / APK(s) → Build APK(s)*, or press ▶ with your phone plugged in.

## Installing on your phone
1. Copy the `.apk` to your phone and tap it. Allow "Install unknown apps" for your file manager or browser when asked.
2. Open **Fogtone** and tap **Set as home** (or go to *Settings → Apps → Default apps → Home app → Fogtone*).

## Three screens
- **Swipe right → News.** Today's headlines from BBC News. Tap **Topics** to choose subjects (UK, World, Politics, Business, Tech, Science, Health, Entertainment, Sport, Football) or **Add your own**: type any subject (e.g. "Arsenal") to follow it via Google News, or paste a site's RSS link. Topic chips at the top filter the list; ↻ refreshes (it also refreshes itself every 30 minutes when you look). Tap a story to read it.
- **Home** in the middle.
- **Swipe left → My apps.** Your apps in sections you name (Banking, Fitness, Social…). First time, it auto-sorts your apps; use **+ Section**, **Auto-sort**, the **⋯** menu on each section (add/remove apps, rename, move up/down, delete), and long-press an app to move or remove it.
- Each screen can have its own background photo (Customise → Wallpaper). The photos fade into each other as you swipe.
- Tapping empty space sends a gold ripple out from your finger with a light vibration; on Android 13+ the wallpaper ripples like water too. Turn these on/off in Customise → Layout.


## Web apps (Add to Home screen)
Fogtone accepts home-screen shortcuts from other apps. In Brave or Chrome, open a site and use **Add to Home screen** / **Install app** (in Brave you may need to switch it on first under ⋯ → *Customise menu*). The web app appears in your app list with a gold icon, and in a **Web apps** section on the My apps screen. Long-press it to add it to the dock or remove it.

## Customising
Long-press the clock (or long-press empty space → **Customise look**). A panel opens over the bottom half of the screen and every change shows live. Tap **⇅** to move the panel to the top so you can see the dock.

| Tab | What you can change |
|---|---|
| Presets | Misty sepia, Black & gold, Rose noir, Silver mist, Champagne |
| Date | Font (19 to choose from), boldness, size, colour (incl. metallic gold / rose / silver), leading zero |
| Month | Font, size, colour, tilt, position |
| Time | Font, boldness, size, colour, 12/24-hour, am/pm, gap below the date |
| Layout | Clock left/centre/right and height, show/hide and edit the bottom label |
| Dock | Left/centre/right, 4×2 / 2×4 / 4×1, raise it up the screen, button size, spacing |
| Icons | Metal finish (gold, rose gold, champagne, bronze, silver), button style, shape, icon size |
| Wallpaper | Photo, colour grade (sepia fog / black & gold / mono mist), strength, apply to lock screen |

**Reset** in the panel puts the look back to the defaults (your dock apps and photo are kept).

## Using it
| Do this | What happens |
|---|---|
| Swipe up, or tap the bottom-left label | All apps (with search) |
| Long-press empty space | Settings: wallpaper photo, tone strength, label, reset dock, default home |
| Tap a dock icon | Open the app |
| Long-press a dock icon | Replace or remove it |
| Tap an empty `+` slot | Choose an app for it |
| Long-press an app in the drawer | Add to dock / App info / Uninstall |
| Tap the date/time | Open your clock/alarms |
| Swipe down | Notifications |

**Apply look to lock screen & system wallpaper** (in settings) also sets the toned photo as your phone's normal and lock-screen wallpaper, so app transitions and the lock screen match. The lock screen shows the photo only, not the date design.

## Notes
- Bundled fonts are from Google Fonts under the SIL Open Font License (see `app/src/main/assets/fonts/licenses`). To add another, drop the `.ttf` in `assets/fonts/` and add a line to `Fonts.ALL` in `Look.kt`.
- Older apps without a themed or adaptive icon are recoloured as a whole, so they show as a gold-toned tile instead of a clean glyph.
- Your Fogtone settings are saved on the phone. Uninstalling Fogtone switches you back to your previous home screen.
