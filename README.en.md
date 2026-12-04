# Skyfire

English · [简体中文](README.md)

A local performance assistant for Sky, written in Kotlin with Jetpack Compose. It is offline by default: no sign-in, no telemetry, and no network access unless the user enables the optional cloud library plugin.

> This is an independent third-party tool. It is not affiliated with, authorized by, endorsed by, or sponsored by the developers or publishers of Sky. Automated playing may violate the game's terms of service; use at your own risk.

## Features

- **Local sheet library**: scans `Sky音乐/曲库/` for `.txt`, `.json`, ABC text sheets, grid sheets and zip collections. Detects UTF-8 / UTF-16 / GB18030, and supports search, favorites and Chinese-first sorting.
- **Playback**: injects touches along the sheet's absolute timeline; simultaneous notes are merged into multiple strokes of one gesture. Supports start, pause, resume, stop and seeking.
- **Overlay panel**: a first-level sheet picker and a second-level playback controller for speed, sustain, favorites and progress. The panel can be dragged or collapsed into a floating ball.
- **Key calibration**: built-in 14 / 15 / 21-key presets, plus custom 1–32 key layouts in touch mode. Align the box with the keys and tap each key in order; coordinates scale with the display.
- **Import and share**: send sheets or plugin zips from a file manager or chat app to Skyfire to import them directly.
- **Volume keys**: map volume up/down to pause, resume, show/hide the overlay, speed changes and more. Backends include automatic, accessibility, Root and Shizuku.
- **Localization**: Settings → Interface → Language. Simplified Chinese and English are built in, and switching takes effect immediately without a restart. Language files live in `assets/i18n/`; adding a language does not require Kotlin changes.
- **Themes**: COUI and Miuix interface themes, with light/dark mode, font scaling, gradient or image backgrounds, dynamic color and preset palettes.
- **Foreground service and mis-touch protection**: keeps playback alive and pauses automatically when leaving the game, resuming when returning.

## Query specification

Cloud libraries use declarative plugins: a plugin provides only `cloud-plugin.json`, and the app never executes plugin code. All queries go through one generic engine in three stages:

1. **Index**: request the declared `indexPath`, read the array at `indexListPath`, and parse names and IDs with `indexNameField` / `indexIdField`. Supports pagination, suffix filtering, index-version caching and cloud favorites.
2. **Search**: with `searchPath` and `searchParam`, the search box queries the server; otherwise it filters the loaded index. Results use the same field rules as the index.
3. **Song fetch**: request via `{id}` in `songPath`, `songIdParam` or `songNameParam`, read the payload at `songField`, decode it with `scoreEncoding`, and validate `songNotes`.

Authentication is declared with `authTemplate` / `authAlgorithm` and supports md5, sha256 and hmac-sha256 over query parameters or headers. HTTPS is required by default; keys stay on the device and are never logged. See [`docs/CLOUD_PLUGIN_SPEC.md`](docs/CLOUD_PLUGIN_SPEC.md) for all fields, template variables and examples.

## Instrument plugin specification

An instrument plugin is a zip containing an optional `instrument.json` and fifteen samples named `0.wav` through `14.wav`, matching Sky's 15-key layout. A single zip may contain multiple instruments in subfolders. `instrument.json` currently exposes only a `name` field.

Samples should be PCM WAV, 16-bit, mono, 44.1 kHz, and 0.2–2 seconds long. Put plugin zips in `Sky音乐/乐器插件/` for batch import, or select a zip directly from the instrument page. The bundled piano is a minimal synthesized set provided only so the editor has something to preview; import your own packs for real instruments. See [`docs/INSTRUMENT_PLUGIN_SPEC.md`](docs/INSTRUMENT_PLUGIN_SPEC.md).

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

Release builds enable R8 and resource shrinking and read a local `keystore.properties`; the file is not committed, and the build falls back to debug signing when it is absent. After changing C sources under `app/src/main/jni/`, set `ANDROID_NDK_HOME` to the NDK directory and run `bash tools/build_native.sh` to rebuild `libskykbd.so`.

## Layout

```text
app/src/main/java/com/skyfire/piano/
├─ core/          sheet parsing, timeline, key layouts, volume actions
├─ data/          preferences, library index, plugin manifests, instrument samples
├─ service/       accessibility playback service, overlay panel
├─ inject/        Root / Shizuku injection daemon
├─ ui/            Compose UI and components
└─ i18n/          runtime language-file loader
 app/src/main/assets/i18n/     language files
 app/src/main/jni/            JNI sources
 docs/                        plugin specs and examples
```

## License

Released under the **GNU General Public License v3.0**. See [`LICENSE`](LICENSE). Copyright (C) 2026 Skyfire contributors. Third-party dependencies retain their own licenses; see each project and the in-app About page.
