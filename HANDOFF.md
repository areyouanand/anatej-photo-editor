# Anatej Photo Editor — Handoff

**Version:** 0.5.0 (versionCode 5)
**Platform:** Android 10+ (minSdk 29), built against API 36
**Stack:** Kotlin 2.2.21, Jetpack Compose, AGP 8.13.2, Gradle 8.14.4, JDK 17,
TensorFlow Lite 2.17, ML Kit selfie segmentation
**State:** redesigned UI + full editing/feature pass, verified on device.

## Implemented in the latest pass

- Exit confirmation dialog for unsaved edits; Discard clears the persisted session.
- Session save/restore (photo URI + adjustments/look/light/crop/orientation/curve/HSL/
  LUT/square) with **Continue editing** on Home; restored orientation rebuilds masked/
  analyzed source and re-runs depth.
- Split before/after compare with draggable divider (COMPARE chip cycles off → full →
  split).
- Tone curve editor (5 draggable points) and 8-band HSL mixer; both bake into the preview
  base (1024 px when no LUT, 1280 px with LUT) and run in export before white balance/
  grade.
- White balance: Tint slider, Auto white balance from 64×64 average, face-aware subject
  placement (skin bounding box) in PhotoAnalyzer.
- Retouch: skin smoothing (masked blur, preview base + export) and selective background
  dim (masked overlay preview + export).
- Custom presets ("My Looks"): named recipes stored in `files/presets.json`.
- Export: JPEG/PNG, max dimension 1080/1600/2048/3000, optional watermark text.
- Library: Select mode + batch export with current recipe and progress banner.
- Undo/redo snackbars with action labels; Reset Light; extra crop aspects.
- Release build: R8 minify + resource shrinking + conditional `keystore.properties`
  signing. **Zipalign before signing** an unsigned release output:
  `zipalign -f -p 4 app-arm64-v8a-release-unsigned.apk aligned.apk` then
  `apksigner sign ...`. Verified release arm64 (debug-key test signature) launches,
  restores session, runs MiDaS depth (~248 ms); ~60 MB arm64 / ~54 MB armv7.

## Ultra HDR + AGSL additions

- Export format Ultra HDR (Android 14+): SDR JPEG base + quarter-res highlight gainmap
  (Gainmap API, ratioMax 2.6, gamma 1, displayRatioForFullHdr 2.6); falls back to JPEG
  below API 34; EXIF rewrite skipped to preserve MPF/XMP gainmap segments.
- AGSL GPU LUT preview (API 33+): 3D LUT packed to 2D atlas, trilinear RuntimeShader
  sampling + live colour matrix in one pass; CPU bake fallback for API < 33 or when
  curve/HSL/skinSmooth/portrait light is active. Export stays CPU.

## Key invariants

- Export order: **LUT → tone curve → HSL → white balance/grade → relight → background
  dim → vignette/grain → enhancements (sharpen/bloom/halation) → crop/straighten →
  square pad → watermark → encode**.
- Preview base `lutPreview` is baked whenever LUT, curve, HSL or skinSmooth is active;
  `PhotoRenderer.previewMatrix` handles tint/exposure/contrast/tone/saturation/fade/
  split. Relight overlay uses `lutPreview ?: source`.
- Orientation lives in `EditorViewModel.orientation`; untouched originals are
  `baseSource`/`baseMask`/`baseAnalysis`; snapshots include orientation, curve, HSL,
  square blur/style.
- `EditorUiState.unsavedChanges` drives the exit confirmation and is cleared on
  successful export.
- Session/presets JSON in `data/ProjectStore.kt`; no network permissions.

## Not implemented (external/platform limits)

RAW/DNG decode, 10-bit HEIC, AI blemish/eye/teeth retouch, new depth model weights,
Play signing/upload credentials.

## Build / test

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```
