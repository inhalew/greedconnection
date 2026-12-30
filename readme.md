# Greed Connection

[![Unofficial Port](https://img.shields.io/badge/port-unofficial-3A364E?style=flat-square)](https://store.steampowered.com/app/3054820/)
[![Devil Connection on Steam](https://img.shields.io/badge/Steam-Devil%20Connection-1B2838?style=flat-square&logo=steam&logoColor=white)](https://store.steampowered.com/app/3054820/)
[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](#requirements)

Unofficial native Android launcher and runtime layer for **Devil Connection** (`でびるコネクショん`).
Requires a Steam account that legally owns the game on [Steam](https://store.steampowered.com/app/3054820/). No game assets are distributed in this repository!1!!

Contact: brandslovetelemetry@gmail.com (mail), [@barpyfartz](t.me/barpyfartz) (telegram)

## Screenshots

| Sign in | Launcher | Settings |
| :---: | :---: | :---: |
| <img src="docs/login.png" width="260" alt="Sign in"> | <img src="docs/launcher.png" width="260" alt="Launcher"> | <img src="docs/settings.png" width="260" alt="Settings"> |

![In-game](docs/game.png)

![Steam In-Game status from phone](docs/steamstatus.jpg)
*Steam shows live In-Game status and tracks playtime even when playing on Android.*

## Supported

- **Steam authentication** via password + Steam Guard (mobile approval, TOTP, email) or QR code, with encrypted token storage (`AndroidKeyStore`)
- **Ownership verification** directly through Steam licenses (`AppID 3054820`)
- **Direct Steam CDN download** in the background with notification progress, pause/resume, Wi-Fi-only mode, and delta chunk updates
- **Zero-unpack runtime** streaming `app.asar` directly over a local loopback server (`Adreno`, `Mali`, `Xclipse`, `PowerVR`)
- **Full Steam integration**: live playtime tracking, achievement unlocking, Steam Cloud save sync compatible with PC saves, offline sync queue etc.
- **Display and performance controls**: aspect ratio (`4:3 Fit`, `Fill`, `Stretch`), render resolution (`1280×960`, `960×720`, `640×480`), orientation, viewport scale, cutout toggle, memory saver
- **Interface languages**: English, Japanese, Korean (auto-detected from system locale)

## Touch controls

- **Tap** - advance / interact
- **Long press** - right click (hide UI / cancel)
- **Two-finger hold** - fast skip
- **Two-finger swipe up** - backlog
- **Back gesture** - exit confirmation dialog

## Requirements

- Android 8.0 (API 26) or newer
- ~7 GB free storage for `app.asar`
- Steam account owning [Devil Connection](https://store.steampowered.com/app/3054820/)
- Disable battery optimization of the app if you have Samsung / Xiaomi device

## Build

```bash
./gradlew assembleRelease
```

APK output: `app/build/outputs/apk/release/app-release.apk`.

## Disclaimer

This is an unofficial, fan-made compatibility layer and is not affiliated with or endorsed by the game's developer or Valve. Buy the original game on [Steam](https://store.steampowered.com/app/3054820/). If you still didn't because you're broke af patch source code to use pirated ver wtv (DO NOT INSTALL PIRATED VER FROM SKETCHY WEBSITES!! If you r broke ass bitch use rutracker.org. If you have the money js buy the game lol its 10 euros)
