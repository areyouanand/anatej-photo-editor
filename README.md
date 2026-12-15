# Anatej Photo Editor

**Developed by [@areyouanand](https://github.com/areyouanand) · [github.com/areyouanand/anatej-photo-editor](https://github.com/areyouanand/anatej-photo-editor)**

**Anatej Photo Editor** is an offline portrait and film studio for Android. Scanning,
segmentation, relighting, grading, LUTs and export all run on the phone. The manifest
declares **no INTERNET permission**.

Kotlin + Jetpack Compose, with one cohesive darkroom interface (deep charcoal surfaces,
warm amber accent, monospace labels) that adapts to phones and wide screens.

## Editor

Six tools live in a bottom rail beside a live, adaptive preview:

- **Auto** — histogram and subject scan, auto-rescue strength, one-tap rescue.
- **Light** — portrait relight powered by bundled MiDaS-small depth and ML Kit subject
  masking. Simple *Brighten face* slider with auto placement, plus advanced tools: six key
  presets, direction pad, softbox / flashlight style, radius, softness, fill, warmth,
  spill and mask view.
- **Adjust** — grouped Light / Color / Finish sliders: exposure, contrast,
  highlights/shadows/whites/blacks, saturation, warmth, split-toning, fade, vignette,
  grain, sharpness, bloom and halation. Every slider resets on double tap and claims
  horizontal drags only, so panels scroll safely.
- **Looks** — 31 parameterised film stocks across Cinema, Fujifilm, Kodak, Basic,
  Nikon/Leica and Hasselblad with live per-photo thumbnails, strength and tap-to-disable
  toggle. Favourites section. Dedicated **3D LUT** section with 45 bundled `.cube` LUTs
  (plus user import, multi-select, persistent active LUT and progressive graded
  thumbnails).
- **Crop** — interactive corner/edge handles with 34 dp hit radius, inside-box drag,
  7 aspect locks, straighten ±45° with inscribed zoom, rotate 90°, flip and reset. The
  crop box previews the exact exported result, including straighten.
- **Square** — Square Pic with blurred/black/white bars and a blur-strength control.

The top bar holds back, undo, redo, share and Save. Hold the preview to compare with the
original, or tap the BEFORE / AFTER chip for a persistent compare. Pinch to zoom 1–6×,
drag to pan or move the key light. On wide screens the tool panel docks to the right.

## Fixes and reliability work in this rewrite

- Rotate and flip are non-destructive orientation state: they participate in undo/redo,
  reset cleanly, transform crop and light positions, and re-derive the mask and analysis.
- Crop aspect changes preserve straighten; crop-tab preview matches the export transform.
- Square Pic preview uses a real blurred cover background driven by the blur slider.
- Relight overlays respect active LUTs and the live colour grade.
- Pixel pipeline remains **LUT → grade → relight → crop/straighten → square → film
  enhancements → JPEG encode**, with safe EXIF copied on export (GPS never read).

## Screenshots

| Home | Editor (wide) | Portrait light |
| --- | --- | --- |
| ![](docs/screenshots/home.png) | ![](docs/screenshots/editor.png) | ![](docs/screenshots/portrait-light.png) |

| Looks & LUTs | Crop & straighten | Square Pic |
| --- | --- | --- |
| ![](docs/screenshots/lut.png) | ![](docs/screenshots/crop.png) | ![](docs/screenshots/square.png) |

## Permissions

| Permission | Why |
| --- | --- |
| `READ_MEDIA_IMAGES` (Android 13+) / `READ_EXTERNAL_STORAGE` (≤12) | Only for the optional in-app library grid. SAF and the photo picker need no permission. |
| `READ_MEDIA_VISUAL_USER_SELECTED` (Android 14+) | Supports Android's "selected photos only" mode. |
| `INTERNET` / `ACCESS_NETWORK_STATE` | **Not in the merged manifest.** ML Kit declares these transitively; Anatej removes both with `tools:node="remove"`. No network code exists. |

If library access is denied, use the system photo picker or Files from the Open sheet.

## Build

Requirements: JDK 17, Android SDK Platform 36, platform-tools.

```bash
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew :app:assembleDebug
# ABI splits: install the slice that matches the device (arm64 covers modern phones)
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

Tests: `./gradlew :app:testDebugUnitTest`. Lint: `./gradlew :app:lintDebug`.

The build produces per-ABI APKs because it bundles the 32 MB MiDaS-small model plus ML Kit
and TensorFlow Lite native libraries:

| APK | Size |
| --- | --- |
| `app-arm64-v8a-debug.apk` | ~87 MB |
| `app-armeabi-v7a-debug.apk` | ~80 MB |
| `app-universal-debug.apk` | ~104 MB |

`x86`/`x86_64` are excluded. Model attribution is in `THIRD_PARTY_NOTICES.md` and
`app/src/main/assets/MIDAS_LICENSE.txt`.

## Project map

```
app/src/main/java/com/anatej/photo/
├── MainActivity.kt              edge-to-edge host + VIEW/SEND image intents
├── AnatejApp.kt                 navigation, persisted settings, source sheet
├── data/
│   ├── SettingsStore.kt         local preferences
│   └── PhotoLibrary.kt          MediaStore query + permission helpers
├── model/
│   ├── EditorModels.kt          adjustments, light, looks, crop, UI state
│   └── Lut3D.kt                 trilinear 3D LUT sampling
├── engine/
│   ├── PhotoAnalyzer.kt         histogram + skin/saliency subject detection
│   ├── PhotoRenderer.kt         CPU export + LUT + depth relight + preview matrix
│   ├── CubeLutParser.kt         strict 3D .cube parser
│   ├── DepthEstimator.kt        bundled MiDaS-small TFLite depth
│   ├── RelightMap.kt            normals, light/shadow layers, blurred backgrounds
│   └── SubjectSegmenter.kt      bundled ML Kit selfie segmentation
└── ui/
    ├── theme/Design.kt          single darkroom theme + tokens
    ├── components/              controls, backdrop, aperture mark, source sheet
    ├── home/HomeScreen.kt
    ├── editor/                  EditorScreen, EditorCanvas, EditorViewModel
    ├── library/LibraryScreen.kt
    └── settings/SettingsScreen.kt
```

## Known constraints

- MiDaS-small outputs relative depth at 256×256; the normal map is 384 px on the long
  edge, so sub-pixel facial detail is limited. Extremely flat lighting gives a subtle
  effect.
- LUT strength still rebakes the 1280 px preview base (~90 ms); tone and look sliders are
  immediate.
- Source decode caps at 2560 px; straighten rotates at export resolution.
- Debug builds only; R8/shrinking and a signed release config are still open.
- No RAW decode, batch export, or session persistence across process death.

## New in the latest pass

- **Exit confirmation.** Leaving the editor with unsaved edits asks **Discard changes?**
  (Discard clears the local session; Keep editing stays).
- **Session persistence.** The active photo URI and full edit recipe are saved locally
  after every change, so process death / relaunch offers **Continue editing** on Home.
- **Split before/after.** The COMPARE chip cycles Compare → Split view → Off; split view
  shows original on the left and graded photo on the right with a draggable divider.
- **Curves & HSL.** Five-point luminance tone curve editor and an 8-band HSL color mixer
  (Hue / Saturation / Luminance per color range), baked through the same preview/export
  path as LUTs.
- **White balance.** Temperature/Tint sliders plus Auto white balance from image average.
- **Retouch & masking.** Skin smoothing and selective Background dim using the subject
  matte (in preview and export), plus face-aware subject placement from the scan.
- **Custom presets ("My Looks").** Save the current adjustments + look + light + curve +
  HSL as a named local preset, apply or delete it, persisted in local JSON.
- **Export controls.** JPEG/PNG, max resolution presets (1080/1600/2048/3000), optional
  bottom-right watermark, quality and EXIF settings.
- **Batch export.** Photo library Select mode exports multiple photos with the current
  recipe and shows progress.
- **Undo labels & feedback.** Undo/redo snackbars name the action (e.g. "Undid Crop Drag").
- **Crop extras.** 2:3 and 4:3 aspect chips, Reset light, more slider polish.
- **Release build config.** Release uses R8 + resource shrinking and optional local
  signing from `keystore.properties`. After signing an unsigned release APK, zipalign
  before signing (`zipalign -p 4 in.apk aligned.apk` then `apksigner sign`); the debug
  arm64 slice is ~88 MB, the R8 arm64 release APK is ~60 MB (~54 MB armv7).

Not included because they require external native libraries, model assets or vendor
APIs: RAW/DNG decoding, 10-bit HEIC, blemish/teeth AI retouch, and Play Store upload
signing.

## Ultra HDR JPEG export

On Android 14+ (API 34+), export format **Ultra HDR** writes the standard SDR JPEG plus a
quarter-resolution highlight gainmap using Android's Gainmap API, so HDR displays can
expand highlights up to 2.6x while SDR viewers see the normal rendering. On older
versions it falls back to a normal JPEG. EXIF rewriting is skipped for Ultra HDR so the
gainmap container stays intact.

## AGSL GPU LUT pipeline

On Android 13+ (API 33+), the 3D LUT is packed into an atlas and sampled trilinearly in an
AGSL RuntimeShader, combined with the live colour matrix in the same GPU pass. LUT
strength and tone sliders update immediately without re-baking the 1280 px preview base.
When curves, HSL, skin smoothing or portrait light are active (or on API < 33), the CPU
bake path is used so preview and export stay aligned. Export remains CPU-rendered.
