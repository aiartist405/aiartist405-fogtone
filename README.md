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
- The month uses Android's built-in handwriting font (`cursive`). To use your own script font, put a `.ttf` in `app/src/main/res/font/` and load it on `monthText` in `HomeActivity.kt`.
- Older apps without a themed or adaptive icon are recoloured as a whole, so they show as a gold-toned tile instead of a clean glyph.
- Your Fogtone settings are saved on the phone. Uninstalling Fogtone switches you back to your previous home screen.
