# Anatej Photo Editor

An offline Android photo editor by [@areyouanand](https://github.com/areyouanand). Import a photo, build a film recipe, adjust light and color, then export a separate copy. Editing, depth estimation and subject masking run on the device.

[Download the latest release](https://github.com/areyouanand/anatej-photo-editor/releases/latest) · [Editing guide](docs/editor-guide.md) · [Emulator checks](docs/emulator-qa.md)

## Installation

Requires Android 10 or newer. Choose one APK from the release.

| APK suffix | Device |
| --- | --- |
| arm64-v8a | Most Android phones and tablets |
| armeabi-v7a | 32-bit ARM devices |
| x86_64 | Compatible Chromebooks and emulators |
| universal | All three supported architectures |

Install over the previous GitHub release to retain app data. The SHA256SUMS.txt attachment lists the hashes of all four APKs.

## Editor

- **Looks** previews film stocks and imported 3D LUTs on your photo. Long press a thumbnail to add or remove a favorite without applying it. Save your own recipes under My Looks.
- **Adjust** includes exposure, color, white balance, curves, the eight-band color mixer, film effects, skin smoothing and background dimming. Long press an adjustment name to pin it. Enter exact values or double tap the slider to reset.
- **Relight** uses a bundled MiDaS depth model and ML Kit subject segmentation. Choose whether dragging moves the light or pans the photo.
- **Frame** combines interactive crop, straighten, rotation, flip and square fit. Use blurred, black or white padding to keep the whole image.

Tap a tool again to expand it. Hold the photo to compare or drag the Split divider. The three-dot menu contains history, named versions, selective edit transfer, histogram and clipping warnings, color wheels, brush, gradient, lens correction and borders.

Back saves the draft locally. Keep the original image accessible so its draft can reopen. Export creates a separate image in Pictures/Anatej. Choose JPEG, PNG or Ultra HDR, set the long edge or keep the original size, and optionally add a watermark. Batch export recalculates subject and lighting data per photo.

## Limits

- RAW decoding depends on Android and the device. A supported embedded preview is labeled when used.
- Full-size rendering can require considerable memory. Choose a smaller output if the original cannot be processed.
- Project thumbnails show the source image. Open the project to see the edited version.

## Permissions

| Permission | Why |
| --- | --- |
| `READ_MEDIA_IMAGES` (Android 13+) / `READ_EXTERNAL_STORAGE` (≤12) | Only for the optional in-app library grid. SAF and the photo picker need no permission. |
| `READ_MEDIA_VISUAL_USER_SELECTED` (Android 14+) | Supports Android's "selected photos only" mode. |
| `INTERNET` / `ACCESS_NETWORK_STATE` | **Not in the merged manifest.** ML Kit declares these transitively; Anatej removes both with `tools:node="remove"`. No network code exists. |

If library access is denied, use the system photo picker or Files from the Open sheet.

## Build and test

Use JDK 17 or later and Android SDK Platform 37.1. Set ANDROID_HOME or configure sdk.dir in local.properties. The app targets API 37 and supports API 29 and newer.

~~~sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
~~~

On Windows, use gradlew.bat and the [isolated emulator launcher](tools/Start-PhotoQA.ps1). For a release, configure storeFile, storePassword, keyAlias and keyPassword in the ignored keystore.properties file. Keep the keystore outside the repository.

~~~sh
./gradlew :app:lintRelease :app:assembleRelease
~~~

Release builds use R8 and resource shrinking. See [third-party notices](THIRD_PARTY_NOTICES.md) and the [MiDaS license](app/src/main/assets/MIDAS_LICENSE.txt).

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
When Studio effects, curves, HSL, skin smoothing or portrait light are active (or on API < 33), the CPU
bake path is used so preview and export stay aligned. Export remains CPU-rendered.
