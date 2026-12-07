# Skyfire

English · [简体中文](README.md)

Skyfire is a local performance assistant for Sky. It reads sheets on the device, delivers notes to the game along a timeline, and lets you control playback from an overlay. It is written in Kotlin with Jetpack Compose and is offline by default: no sign-in, no telemetry, and no network access unless you enable the optional cloud-library plugin.

Download the APK from [Releases](https://github.com/sky-skyfire/skyfire/releases/latest). Read the disclaimer at the end before installing.

## Features

- **Local sheet library**: scans `Sky音乐/曲库/` for `.txt`, `.json`, ABC text sheets, grid sheets and zip collections. Detects UTF-8 / UTF-16 / GB18030, with search, favorites and Chinese-first sorting.
- **Cloud library and favorite write-back**: when a plugin declares `favoritesSync`, newly added favorites or the full favorite list can be written back to the server; plugins without it stay read-only. The cloud-library page provides an Upload favorites action that sends the plugin's full favorite list manually. The plugin self-check reports the favorites interface and write-back mode.
- **Playback and overlay**: injects touches along the absolute timeline and merges simultaneous notes into one gesture. Supports start, pause, resume, stop, seeking, speed and sustain. A sheet picker and a playback controller are available from the overlay; leaving the game can pause, stop or do nothing, and paused playback resumes when you return.
- **Game detection and channel builds**: remembers the Sky client in the foreground during playback. Settings → General → Game app lets you pick a channel build or renamed client manually, or switch back to automatic. Known packages include the Chinese, international, Bilibili, 9game, vivo, OPPO and Yingyongbao builds; other `com.netease.sky.*` packages are treated as Sky as well.
- **Score preview**: grid, piano-roll, staff and numbered-notation views. The staff view is a grand staff with treble and bass staves; numbered notation supports two voices and spreads simultaneous numbers horizontally. The score scrolls vertically, follows the current measure during playback, and can jump back to the current beat when paused.
- **Keys and volume buttons**: built-in 14 / 15 / 21-key presets, plus custom 1–32 key layouts in touch mode. Volume up/down can be mapped to pause, resume, show/hide the overlay, speed changes and more, using automatic, accessibility, Root or Shizuku backends.
- **Backend status**: Settings → Injection shows the active Shizuku implementation (Shizuku / Stellr) or root implementation (KernelSU / Magisk / APatch). Root is preferred when available to avoid repeated Shizuku permission requests.
- **Import, localization and themes**: import sheets or plugin zips from a file manager or chat app; Simplified Chinese and English are built in; COUI and Miuix themes support light/dark mode, font scaling, backgrounds and theme colors.
- **Foreground service and mis-touch protection**: keeps playback alive, can pause, stop or do nothing when leaving the game (paused playback resumes on return), and ignores system windows and the app's own overlay changes. The overlay picker switches between local and cloud libraries with a horizontal swipe.

## Plugins

Plugins are local zip files and are never executed as code. Run the in-app self-check before installing. Invalid fields, network failures and unsupported sheet formats are reported, and no partial file is written.

This repository provides the plugin format and specifications only; it does not ship ready-to-use cloud-library or instrument plugins. Write your own or obtain them from third parties.

### Cloud library

The cloud library is optional and disabled by default. A plugin contains `cloud-plugin.json` (and an optional `tls/` certificate directory) and declares the server address, index, search, song, favorites, authentication and score-decoding settings. All queries use one generic engine:

- **Index**: request `indexPath`, read the array at `indexListPath`, and parse names and IDs with `indexNameField` / `indexIdField`. Supports pagination, suffix filtering, version caching and cloud favorites.
- **Search**: with `searchPath` and `searchParam`, the search box queries the server; otherwise it filters the loaded index.
- **Song fetch**: use `{id}` in `songPath`, `songIdParam` or `songNameParam`, read the payload at `songField`, decode it with `scoreEncoding`, and validate `songNotes`.

HTTPS is required by default, and keys stay on the device. See the [cloud-plugin specification](docs/CLOUD_PLUGIN_SPEC.md) for all fields, template variables, AES options and the release checklist. A [JSON Schema](docs/cloud-plugin.schema.json) and a [minimal example](docs/examples/cloud-plugin.example.json) are included.

### Instruments

An instrument plugin is a zip containing an optional `instrument.json` and fifteen samples named `0.wav` through `14.wav`, matching Sky's 15-key layout. A single zip may contain several instruments in subfolders. Samples should be PCM WAV, 16-bit, mono, 44.1 kHz and 0.2–2 seconds long.

Put the zip in `Sky音乐/乐器插件/` for batch import, or select it directly from the instrument page. A piano sample set is bundled. See the [instrument-plugin specification](docs/INSTRUMENT_PLUGIN_SPEC.md) for the complete format.

## Building

Requires JDK 21+, Android SDK 37 (compileSdk 37) and Gradle 9.6. Create `local.properties` in the project root before the first build:

```properties
sdk.dir=/path/to/Android/Sdk
```

Then run:

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Release builds enable R8 and resource shrinking and read a local `keystore.properties`; the file is not committed, and the build falls back to debug signing when it is absent. After changing C sources under `app/src/main/jni/`, set `ANDROID_NDK_HOME` and run `bash tools/build_native.sh` to rebuild `libskykbd.so`.

## Compatibility

Android 12 (API 31) or later, primarily arm64-v8a; x86_64 is intended for emulators. Vendor background limits, accessibility implementations and input-device permissions can affect the experience. Accessibility is the baseline backend; Root / Shizuku are optional and only needed for more stable injection or the volume-key backend.

## Acknowledgements

Thanks to the following projects and communities. The in-app About page lists the complete set of components, versions and licenses.

**Used:**

- [Kotlin](https://github.com/JetBrains/kotlin) (Apache-2.0) and [Jetpack Compose](https://github.com/JetBrains/compose-multiplatform) (Apache-2.0): language, coroutines and UI framework.
- [Miuix UI](https://github.com/compose-miuix-ui/miuix) (Apache-2.0): cards, navigation bars, dialogs, base controls and liquid-glass effects.
- [COUI-Kit](https://github.com/ItosEO/COUI-Kit) (MPL-2.0): ColorOS 17-style components and the floating navigation bar.
- [material-color-utilities](https://github.com/jordond/materialkolor) (Apache-2.0): HCT palettes and dynamic color.
- [Shizuku API](https://github.com/RikkaApps/Shizuku-API) (Apache-2.0): user-authorized shell-level calls.
- [Apache Commons Compress](https://github.com/apache/commons-compress) (Apache-2.0): tar / gzip / bzip2 / zip sheet archives.

**Referenced:**

- [InstallerX-Revived](https://github.com/wxxsfxyzm/InstallerX-Revived): interaction references for predictive back, theme dialogs and secondary-page transitions.
- [SukiSU Ultra](https://github.com/SukiSU-Ultra/SukiSU-Ultra) and [KernelSU](https://github.com/tiann/KernelSU): interaction references for status cards, floating navigation bars and multi-engine layouts.

Thanks also to the authors of cloud-library and instrument plugins. Third-party components remain under their respective licenses; see each project and the in-app About page.

## Disclaimer

This is an independent third-party project. It has no employment, partnership, authorization, endorsement or sponsorship relationship with the developers, publishers or affiliates of Sky. The project name, UI and documentation do not represent an official position.

Automated playing may violate the game's terms of service or user agreement and may lead to account restrictions, bans or other penalties. Whether and how to use it, and the consequences, are the user's own responsibility.

The app uses accessibility, overlay, Root or Shizuku capabilities. These can affect device stability, battery life or other apps. Grant them only after understanding the risks, and avoid trying them first on important devices or accounts.

Cloud-library plugins are provided by third parties. The app does not review their content, legality, security or availability; the servers, sheet copyright and downloads are the responsibility of the plugin authors and users.

The software is provided under GPL-3.0 "as is", without any express or implied warranty. Back up your library, key layouts and settings; the authors and contributors are not liable for loss caused by using or being unable to use the software.

## License

Released under the **GNU General Public License v3.0**. See [`LICENSE`](LICENSE). Copyright (C) 2026 Skyfire contributors. Third-party dependencies and referenced projects retain their own licenses; the in-app About page provides the corresponding links.
