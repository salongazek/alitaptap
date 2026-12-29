# Alitaptap

A small, text-first Android launcher that glows a little. Alitaptap is Tagalog for firefly.

![Home, charging, a notes page, the Projects widget, and the Paper theme](docs/screens.png)

- **Three Homes:** Readout, Stack, and Fireflies, where every waiting notification is a light.
- **Two themes:** Terminal and Paper. A new one is a single entry in `Theme.kt`.
- **All apps:** swipe up, then type or slide along the letters.
- **Pages:** swipe left. Each page holds widgets, or notes and checklists. After the last one there is always an empty page, unless you lock them in Settings.
- **Its own widgets:** To-do, Calendar, Money (with accounts and transfers) and Projects. Widgets from your other apps work too.
- **Its own top line** for signal, Wi-Fi and battery. Pull down from the top for Android's. While charging, Home shows a big battery made of dots.

Hold an app, a widget or a note for its menu. Hold an empty spot on Home for Settings.

## Privacy

No internet permission, no account, no ads, no tracking, no libraries. Notes and what the widgets hold stay on the phone. They are left out of Android's cloud backup and only move when you copy straight to a new phone, so losing the phone means losing them.

Notification access is optional. Only which app has something waiting is used, never what it says.

## Build

Android 8 or newer.

```
./gradlew assembleDebug
```

## License

GPLv3, see `LICENSE`. The Geist Mono font is under the SIL Open Font License, see `GEIST-FONT-LICENSE.txt`.
