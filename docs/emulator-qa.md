# Anatej emulator checks

Run from the repository root in PowerShell on Windows with the Android SDK and Java configured.

~~~powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
.\tools\Start-PhotoQA.ps1 -Install
~~~

The launcher uses the Android 15 Google APIs x86_64 image and a project-local copy of Android Emulator 35.6.11. The image supports ARM64 translation. The first run needs internet access if those packages are missing. The launcher verifies the emulator ZIP against the SHA-256 published in the [Android Emulator archive](https://developer.android.com/studio/emulator_archive). It leaves the global emulator executable and the normal Pixel AVD unchanged.

The test AVD is headless and uses port 5566. You can inspect it with ADB. End the session with `adb -s emulator-5566 emu kill`. The device and emulator binaries live in app/build. Stop the device before Gradle clean, which removes the test environment and its drafts.

## What to verify

Use a test image with a recognizable subject, distinct edges and a grayscale ramp. Keep a copy of the original to check that export leaves it untouched.

1. Open a photo from Library. Check the first row of Looks appears while the other previews load. Rotate to landscape and back. Verify the tool rail stays visible and no status message covers it.
2. In Adjust, long press Contrast while Exposure is selected. The star should change without selecting Contrast or changing the image. Open Favorites, remove it with another long press and verify the empty state. Repeat with a look, then tap the same look twice. It should stay selected. Restart the app and verify the saved state.
3. Tap a tool again to expand and collapse its panel. Switch tools while watching the labels. Check that the old text fades out before the new text appears. Test fullscreen, Original, Split and dragging the divider. Confirm that changing tools exits split mode.
4. Export a 1440 × 1800 image with a 1080 limit. Expect 864 × 1080. Enable Square fit and repeat at original size. Expect 1800 × 1800. Test JPEG, PNG and Ultra HDR. Inspect actual file dimensions, the Ultra HDR gain map and the location in Pictures/Anatej. With watermark enabled, verify blank input disables saving and a long caption fits. Open Share and cancel without sending.
5. Check the crash buffer and frame statistics after the test.

~~~powershell
adb -s emulator-5566 logcat -b crash -d
adb -s emulator-5566 shell dumpsys gfxinfo com.anatej.photo
adb -s emulator-5566 shell content query --uri content://media/external/images/media --projection _display_name:mime_type:width:height:is_pending
~~~

Frame timing on a software-rendered emulator is useful for spotting regressions. Measure physical-device performance and haptic feedback separately.
