# HARSH PDF (Oner PDF) – APK size audit

Everything below was checked directly in this repository and in the CI logs. Numbers that can only come from a built APK
are produced by the workflow (`scripts/apk_report.py`) and shown in every run's summary, and compared with the previous release.

## What was found

| Area | Finding | Evidence |
|---|---|---|
| Release build | R8 and resource shrinking were **off** (`isMinifyEnabled = false`). Compose, Glasmio, material3, AndroidX and PDFBox shipped with all their unused code. | `app/build.gradle.kts` (before) |
| Glasmio images | `glasmio-ui` carries six "tapback" reaction images: **2,158 KB** (laugh 724 KB, exclamation 360 KB, heart 328 KB, thumbs-up 282 KB, question 277 KB, thumbs-down 238 KB). HARSH PDF never uses that component. | `find glasmio -type f` |
| App images | Two oversized PNGs: `harsh_logo.png` 309 KB and `ic_launcher_foreground.png` 126 KB (435 KB total). The logo is shown at 42 dp. | `app/src/main/res` |
| Native code | Only one native library exists (Glasmio liquid-menu SDF, `liquid_menu_sdf.cpp`). It was built and packaged for **4 ABIs** (arm64-v8a, armeabi-v7a, x86, x86_64). | `glasmio-glass/build.gradle.kts`, CMake |
| SF Symbols | Already minimal: 166 names, 2 shards, 1,107,295 bytes (only symbols the app uses are packaged). | CI log "Packaged 166 SFCompose names" |
| Sample PDFs / fonts / animations / raw files | None in the repository. Nothing to remove. | `find` for pdf, ttf, otf, json, mp4, lottie |
| PDF engines | One engine for editing (PDFBox-Android) and the system `PdfRenderer` for display. No duplicate PDF or image-loading libraries. | dependency list |
| Library translations | Libraries ship string translations for 80+ languages; the app UI is English/Hindi. | AndroidX/material3 resources |

## Dependencies (direct) and why they stay

| Dependency | Purpose | Verdict |
|---|---|---|
| `glasmio-scaffold` (+ core, glass, ui, icons) | The Liquid Glass UI (everything on screen) | needed |
| `androidx.activity:activity-compose` | Activity + Compose host, launchers | needed |
| `kotlinx-coroutines-android` | Background work, Main dispatcher | needed |
| `com.tom-roush:pdfbox-android` | Merge, split, reorder, rotate, protect/unlock, watermark, page numbers, text search, annotation burn-in | needed, no lighter engine does all of this |

## Changes made

1. **R8 code shrinking + resource shrinking** on release, with `proguard-android-optimize.txt` and `app/proguard-rules.pro`
   (PDFBox encryption handlers kept because they are created by reflection; optional PDFBox back ends silenced; `Log.v/d/i` stripped).
2. **ABIs: arm64-v8a and armeabi-v7a only** (x86/x86_64 are emulators and Chromebooks). Applied to the app and to the native module, so CI also builds faster.
3. **Native libraries stored compressed** in the APK (`useLegacyPackaging`). Smaller download; the files are unpacked once at install.
4. **Locale filter en + hi** for library resources.
5. **Glasmio tapback and unused listening images discarded** (`res/raw/keep.xml`): about 2.1 MB less.
6. **PNG to WebP**: logo 309 KB to 36 KB (384 px), launcher foreground 126 KB to 26 KB. Same look.
7. Packaging excludes for license/metadata files that Android never reads.
8. **Safety net**: if the optimised build fails, CI rebuilds with the bundled Glasmio, and as a last resort without shrinking (`build.mode`).
9. **Size report in every CI run** (job summary + `apk-size-report` artifact + size in the release notes + `mapping.txt` for crash traces).

## Not done on purpose

* **PDFBox CMap/font resources** (several MB) were not stripped: they are needed for text search and font handling of many PDFs, and the task is to keep every feature working.
* **x86 ABIs** were removed (emulator only). If you test on an x86 emulator, set the ABIs back in `app/build.gradle.kts`.
* **Replacing PDFBox**: no smaller library offers merge + encryption + annotation burn-in + text extraction together.
* **Per-ABI split APKs**: not enabled, because the in-app updater downloads one APK and AGP does not allow `abiFilters` and `splits.abi` together. The single APK already contains only the two ARM ABIs.

## How to verify

Open any Actions run → Summary: "APK size report". It lists size per part of the APK, per CPU type, the 15 largest files,
code size per library, and the change against the previous release. If anything misbehaves at runtime, put `safe` in `build.mode`.
