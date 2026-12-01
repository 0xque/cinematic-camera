# camX

An offline Android camera built with CameraX and Jetpack Compose. Switch between Photo and Video at the shutter. Tap Pro for manual camera controls, looks, monitoring, and settings. The [Instrument design system](DESIGN.md) defines the app's visual language.

## Build and install

Use JDK 17 or 21, Android SDK Platform 36, and Android SDK Build Tools. Set `ANDROID_HOME` or use Android Studio to generate `local.properties`.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The package is `com.cinematic.camera`. The minimum OS is Android 8.0, API 26. Android 8–9 asks for shared-storage access when saving. The app uses CameraX 1.7.0, Compose Material 3, Camera2 interop, OpenGL ES 3, Media3 Transformer, and DataStore. The APK runs offline.

## Record and grade

1. Allow camera access to open the live viewfinder. Tap the record button and allow microphone access, or turn off **Record microphone** under **Pro → Audio**.
2. Open **Pro → Output** to select a camera-reported resolution and a fixed FPS candidate when available. **Pro → Guides & monitoring** shows the selected target. The clip library inspects the saved file and reports the measured FPS, codec, dimensions, and audio track. Manual ISO and shutter require a fixed frame rate and the Camera2 manual sensor capability.
3. Choose an output mode before recording. Direct uses unprocessed CameraX capture. Clean runs the grade on the preview and saves an ungraded clip with its look manifest. Baked passes graded frames to the encoder through CameraX. Look edits and output settings are locked while a take is active.
4. Open **Pro → Look Lab** for the live split, color controls, LUT strength, and film effects. Choose **Pro → Looks & presets → Import** for a Rec.709 3D `.cube` or a versioned Cinematic Camera JSON. The app accepts cube grids from 2 through 33 on each axis. Confirm the LUT's expected source in its documentation before importing.
5. Tap **Review last video** to open the most recent take, or browse all clips from **Pro → Media library**. Open a clip to play or share it, export the manifest or its cube, or delete the video with confirmation. Use **Render graded copy** on a clean clip to apply its look with Media3 Transformer. It publishes a separate MP4 and keeps the original.
6. **Pro → Settings & diagnostics → Export device report** saves the current camera's capabilities and last sensor readouts. Files land in MediaStore under **Movies/Cinematic Camera** on Android 10 and later.

## Auto Look (experimental)

In Video, open **Pro → Auto Look & colorist** and enable **Auto select a look** to request a recommendation from the live viewfinder. The app uses a small locally sampled SDR frame to estimate brightness, color balance, and scene colorfulness; no frames are uploaded and no model download is required. This is a creative recommendation, not calibrated automatic scene detection.

Auto Look activates Clean preview if Direct was selected. It waits for three consistent scene samples and holds a recommendation for at least six seconds before changing to another look. The selected look and its strength remain **fixed while recording**. In Clean mode, the source clip retains its original colors with a look manifest; choose Baked before recording if you want the look in the saved video. Selecting a look, preset, or entering Look Lab disables Auto Look.

The original Rec.709 look catalog now includes 29 looks. Import external .cube files only when you know their expected input color space. On slower phones, turn off Auto Look, enable Lite preview, or select Direct capture if preview or recorded FPS is unstable.

## Precision grading

Look Lab now provides five-knot master and individual red, green and blue curves with three adjustable interior points. Curves are evaluated by the same shader in preview, baked recording and graded export. Skin-tone protection is a warm-hue chroma mask, not a person detector; it preserves some color from before the creative LUT and curves and can affect similarly colored objects. Set it to zero for intentional monochrome or stylized skin. Existing saved looks load with identity curves and protection off.

## Still photography (experimental)

Select **Photo**, then **Pro → Photo format**. JPEG is the default. RAW/DNG is available when CameraX advertises it for the active camera. Photo mode saves the original through CameraX ImageCapture to **Pictures/Cinematic Camera**. The same settings panel offers exposure brackets when the active camera has enough compensation range and a separate JPEG copy when you select a manual film look.

After a single JPEG, tap the thumbnail next to the shutter to open **Photo Auto Look**. The app reads a small thumbnail of that JPEG and applies a suggested exposure trim and color look locally. Switch between **Original** and **Auto Look**, or use **Dismiss look** to clear the suggestion. Close returns to the shutter. The app keeps the latest recipe across restarts as long as that photo is still available. The next shutter attempt clears it, and RAW and bracket captures skip the automatic review. This review does not publish an edited JPEG. The original remains in the system gallery.

## Production and recovery

**Pro → Settings & diagnostics → Production & motion** stores project, reel, scene, take and notes in the next video manifest. The take number advances when recording starts. Optional gyroscope CSV records raw angular velocity on Android's monotonic sensor clock; it does not claim frame-level synchronization or direct Gyroflow compatibility. Export the CSV from clip details. Graded derivatives do not inherit a possibly misaligned gyro file.

Before video capture the app writes an atomic journal, including the exact selected cube. On startup or Retry recovery, it examines only journaled media names and restores manifests for inspectable MP4s. Incomplete or inaccessible MP4s are not automatically deleted. This is best-effort recovery, not MP4 repair.

## Verification

```sh
./gradlew :app:assembleDebugAndroidTest
./gradlew :app:connectedDebugAndroidTest
```

Run Android tests on a dedicated test device. The camera UI tests launch the main activity, exercise Photo, Video, and the Pro sheet, and check saved JPEG and MP4 review. The recording test verifies video and microphone samples and deletes its own clip. The color integration test compares the OpenGL LUT against a CPU reference at 0%, 40%, and 100% strength and checks look and preset serialization. See [the verification report](VERIFICATION.md) for executed checks and remaining device tests.

## Android references

- [CameraX release notes](https://developer.android.com/jetpack/androidx/releases/camera)
- [CameraX CameraEffect targets](https://developer.android.com/reference/androidx/camera/core/CameraEffect)
- [CameraX video capture](https://developer.android.com/media/camera/camerax/video-capture)
- [Camera2 capabilities](https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics)
- [Media3 Transformer](https://developer.android.com/media/media3/transformer/getting-started)
