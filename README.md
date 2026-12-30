# Drakmod Player (Drake Mod Player)

A modern Android player for tracker music files — MOD, XM, IT, S3M, and dozens more. Built with Jetpack Compose, Media3, and Oboe for low-latency native audio playback.

A spiritual successor to [cmatsuoka/xmp-android](https://github.com/cmatsuoka/xmp-android), rebuilt with a modern Android look.

### Build Status (CI builds)
[![Build Signed Release APK](https://github.com/LossyDragon/DragonModPlayer/actions/workflows/release-build.yml/badge.svg?branch=master)](https://github.com/LossyDragon/DragonModPlayer/actions/workflows/release-build.yml)

*Pre-release builds with the latest changes may be available on the [Releases](https://github.com/LossyDragon/DrakmodPlayer/releases) page.*

---
## Screenshots

<p align="center">
  <img src="docs/images/Home.png" width="24%" alt="File browser" />
  <img src="docs/images/PlayerChannel.png" width="24%" alt="Player, channel view" />
  <img src="docs/images/PlayerPattern.png" width="24%" alt="Player, pattern view" />
  <img src="docs/images/PlayerSearch.png" width="24%" alt="Search" />
</p>

*Light theme is still a work in progress; the dark theme is the primary target.*

---
## Features

### Playback
- **Supports 90+ tracker formats** via [libxmp](https://github.com/libxmp/libxmp) and [libopenmpt](https://github.com/OpenMPT/openmpt/) (MOD, XM, IT, S3M, MTM, STM, OKT, FAR, and more)
- **Selectable rendering backend** — switch between libxmp and libopenmpt
- **Low-latency audio** via Google's [Oboe](https://github.com/google/oboe) library
- **Gapless track transitions**
- **Background playback** with Media3 foreground service
- **Configurable audio settings**: sample rate, buffer size, amplification, stereo mixing, pan separation, interpolation, lowpass filter, and per-format player flags
- **Repeat modes and Shuffle**
- **Seek, queue navigation, and sub-song playback** for modules with multiple sequences

### Library
- **File browser** — browse your module folders, filter by name, and sort by name, type, or size
- **Playlists** — create, reorder, and edit playlists, with JSON import and export
- **Mod Archive downloads** — search [The Mod Archive](https://modarchive.org/), view module details, and download straight into your library, with a history of viewed modules
- **Public catalogues** — search [Modland](https://modland.com/) and [Scene.org](https://files.scene.org/) without an API key; download original tracker files into source-specific library folders.

### Composition (early preview)
- **Create tab** — landscape tracker editor with 4–32 channels (S3M: up to 16),
  virtual piano, MIDI, step grid, piano roll, pattern blocks and an order editor.
- **Projects** — automatic local draft, undo/redo, JSON, native MOD/XM/S3M/IT
  import/export for the supported editable subset, plus WAV rendering.
- **Native editing** — variable-length XM/IT patterns, independent volume and FX
  in advanced formats, PCM 8/16-bit samples, stereo PCM in S3M/IT, XM envelopes
  and sample keymaps. Imports that cannot be preserved are rejected.
- Preview through the existing player, including compatible live MOD note edits.
  See [OBJECTIVES.md](OBJECTIVES.md) for current limitations and the roadmap.

### Interface
- **Material 3 Expressive** UI with dynamic theming
- **Custom seed color picker** — recolor the entire app on the fly
- **AMOLED mode** — pure black backgrounds
- **Module info, instrument list, and song messages** viewable per track

### Integration
- **Android Auto support** — browse files and playlists, search, and play from your car
- **Voice playback** — in Android Auto, ask the assistant for a playlist or track by name; a bare "play music" resumes your queue or shuffles the library
- **Media session integration** — lock screen, watch, and notification controls

*Note: voice playback only works in Android Auto. Gemini on your phone won't hand requests to Drakmod Player, because Google only does that for apps published on the Play Store. Other assistants may work.*

### In Progress
*The app is in a usable state, but these are still being worked on:*
- **Playback view** — module pattern view and channel visualization
- **Queue persistence** — your playback state survives app restarts, with optional auto-resume
- **System playback resumption** — not working yet
- **Android Auto** — usable, still being polished

---

## Requirements
- Android 8.0 (API 26) or higher
- Architectures: arm64-v8a, armeabi-v7a

---

## Tech Stack
- Made in **Kotlin** with **Jetpack Compose**
- **Koin** for dependency injection
- **DataStore** for preferences
- **Room** for playlists
- **Navigation 3** for screen routing
- **Native C++ JNI bridge** to libxmp and libopenmpt

---

## Building
- Clone with submodules: `git clone --recursive …` (or `git submodule update --init --recursive`).
- The libopenmpt submodule is patched at CMake configure time with
  `renderer/src/main/cpp/patches/openmpt-waveform-api.patch` (adds channel/sample state and
  per-channel mute to the C API). After the first build `git status` will therefore show the
  submodule as modified — that is expected; don't commit or reset it.
- The Mod Archive search needs an API key: set `modArchiveApiKey=your-key` (optional quotes
  are also accepted) in `~/.gradle/gradle.properties`, or
  `ORG_GRADLE_PROJECT_modArchiveApiKey` in the environment. Without one the app builds
  fine; only Mod Archive search and random discovery require the key (a key entered in the
  Downloads section of Preferences always takes precedence over the compiled-in one).
  To obtain your own authorized key, see the [official request instructions](https://modarchive.org/forums/index.php?topic=1950.0).
  Modland and Scene.org remain available without a key. The first Modland search downloads
  a compressed catalogue, cached for seven days; Scene.org uses its public JSON search.
  These integrations were inspired by Authentic_Hell’s Aura Player.
- GitHub Actions runs the debug APK, Kotlin style, unit tests and Android lint on pushes.
  Signed pre-releases and releases are manual only. They require the fork's own
  `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` secrets;
  missing signing configuration skips signed builds and publication (no failure).
  `MOD_ARCHIVE_API_KEY` is optional and is not a signing credential.
  For Demozoo, enter the API key in Downloads settings (device-encrypted).
  Local builds also accept `demozooApiKey`/ `ORG_GRADLE_PROJECT_demozooApiKey`;
  the signed workflow consumes `DEMOZOO_API_KEY` only on a private repository.
  APKs with compiled credentials must never be shared publicly.

---

## Featured Acknowledgements
- [libxmp](https://github.com/libxmp/libxmp) and [libopenmpt](https://github.com/OpenMPT/openmpt/) — the hearts of this player
- [cmatsuoka/xmp-android](https://github.com/cmatsuoka/xmp-android) — the original inspiration
- [Oboe](https://github.com/google/oboe) — Google's low-latency Android audio library
- [Material 3](https://m3.material.io/) and [MaterialKolor](https://github.com/jordond/MaterialKolor) for theming

---
## Credits

- [zeo](https://github.com/zeozeozeo) for libopenmpt support integration
---

## License
This project is licensed under the [MIT License](LICENSE).

Third-party library notices are listed in [NOTICE](NOTICE).
