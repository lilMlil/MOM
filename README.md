# NovelReader

[Скачать NovelReader.apk для Android 10+](https://github.com/lilMlil/MOM/releases/latest/download/NovelReader.apk) · Тестовая сборка

A native Kotlin and Compose reader for full-screen visual novels on Android 10 or later (API 29). A floating panel shows a locally recognized copy of a selected dialogue area. The underlying game remains unchanged.

## Build and install

Use JDK 17, Android SDK Platform 35 and Build Tools 34.0.0. Set ANDROID_HOME or configure the SDK in Android Studio. The first build downloads Gradle and dependencies from Google, Maven Central, the plugin portal and JitPack.

```sh
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Alternatively, open this folder in Android Studio and run the app on a device. GitHub Actions runs the same tests and build on pushes and pull requests. Download **NovelReader-debug** from a successful run and extract the APK. Debug builds from different machines may have different signing keys.

## First reading

1. Open NovelReader from the launcher. Allow **Display over other apps**. Notifications provide a stop shortcut. If declined, use Stop in NovelReader or Android's screen sharing controls.
2. Grant optional **Usage Access** for automatic app identification. Android's MediaProjection API does not expose the selected game's package to this app. Without access, areas are temporary and shared across apps for the session. Pause before switching apps.
3. Choose the script and style. On Android 14+ with single-app sharing available, enable **Share one game only** and choose that full-screen game in Android's chooser. Leave the switch off for whole-screen sharing. Tap **Start** and approve each new session.
4. With dialogue visible, tap **Aa**. Auto-detect is on by default for new installs. It groups overlapping, vertically close ML Kit blocks in the bottom 60% of the screen and highlights the largest cluster. Drag to draw a new rectangle or resize using the four corners. **Confirm** saves the result. **Cancel** leaves saved areas intact.
5. The panel wraps and pads text, reduces the preferred font size to your **Minimum readable size**, then grows upward. If needed, tap **Next** on the bubble for more pages. Taps on the reading panel still go to the game. Tap **Ⅱ** to pause or **Aa** to resume.
6. Hold the bubble for **Select area manually** (replace current), **Auto-detect area**, **Add another area**, switching, individual deletion, reset of the current area, bubble size and settings. Each app and orientation has its own numbered areas. Existing boxes become Area 1. Drag the bubble to move it. Stop via the notification or **Stop** in settings to end capture.

## Troubleshooting

- **Missing or incorrect box** — Wait for visible dialogue, hold the bubble and choose **Auto-detect area** or **Select area manually**. Automatic detection retries after three changed crops return empty text. An unchanged blank scene counts only once. Disable auto-detection to suppress retries. Inspect detection decisions with `adb logcat -s NovelReader:D`. The app logs geometry and failure reasons without recognized text.
- **Wrong saved area** — Enable Usage Access, check the orientation, then hold the bubble and choose the desired area. Cancel the editor before opening the menu again.
- **Too many pages** — Turn off short pages, reduce line spacing or select a wider box. The minimum size takes precedence over a smaller preferred size.
- **Android rejects an update** — CI debug builds can have different signing keys. Uninstalling the previous build clears local settings and regions. Record them first if you need to reinstall.

## Privacy and platform limits

- All processing is on-device. Screenshots and recognized text are never written to disk or sent anywhere. The APK requests no Internet permission. Frames exist only in memory during capture. Preferences contain style settings, package names and normalized rectangles. The Russian model is unpacked into private storage. Whole-display sharing may include other apps and notifications. Stop before opening sensitive content.
- Android 12+ blocks touches through untrusted overlays above a device-specific opacity threshold, typically 80%. NovelReader caps opacity at that threshold. A completely opaque touch-through panel is therefore unavailable on those devices. On Android 10–11 the default is fully opaque. Some games block overlays or screen capture entirely.
- Whole-display projection captures the panel itself. NovelReader hides it for about 85 ms per sample while visible, which can cause flicker. Single-app capture avoids this when Android isolates the game. Choosing the entire screen while the single-app switch is on can cause OCR feedback. Stop and restart with the correct mode. Use full-screen games on the primary display. Letterboxing and multi-window layouts can misalign coordinates.
- App detection uses the most recent foreground activity event. It can lag during transitions. Animated scenes may trigger extra recognition. OCR may miss stylized or vertical text. Empty recognition hides the panel.

## Code and assets

ReaderService coordinates projection consent, notification, foreground app changes, rotation and worker lifetime. Capture samples quantized pixels from an ImageReader. ChangeGate waits 350 ms after a change with a 1.8 s deadline for animated scenes. Ocr runs on a single worker. Overlay manages the touchable bubble and picker, and a FLAG_NOT_TOUCHABLE reading window. MainActivity hosts the Compose controls and uses the same TextView styling as the panel.

Bundled ML Kit models cover Latin, Japanese, Chinese and Korean. Cyrillic uses Tesseract4Android with Russian tessdata_fast. Box detection for Cyrillic uses the Latin ML Kit model as a geometry heuristic and may need manual correction. Other Cyrillic languages may give inaccurate results.

Open Sans and Noto Sans are from Google Fonts. OpenDyslexic is by Abelardo Gonzalez. Their SIL Open Font Licenses and the Apache 2.0 license for Russian trained data are in app/src/main/assets. Roboto uses the Android system sans-serif default, which may vary by vendor.

## Device checks

After running the JVM tests, verify permission denial and retry, drag selection, idle and animated dialogue, empty scenes, page overflow, rotation, per-game reset, system capture revocation and stop from notification. Test tap-through on both sides of Android 12 and compare whole-screen with single-app capture on a supported device.
