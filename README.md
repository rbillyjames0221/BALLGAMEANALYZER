# Ball Game Analyzer

An offline Android prototype for measuring a physical rotating prize wheel and a falling ball. It reads recordings or a rear-camera stream, estimates wheel phase and angular velocity, and projects the timing window for a chosen drop point. It **does not guarantee a jackpot**, control a machine, predict a random number generator, or prove that timing determines the outcome. Use only where permitted by the machine operator.

## Install

Download the signed debug APK from [GitHub Actions](../../actions) after a successful build. Android 8.0 (API 26) or newer is required. Enable installation from the source you use to open the APK if Android prompts you. Debug builds are for testing; not Play Store releases.

## Quick start

1. Record the wheel with a fixed camera. Prefer a well-lit, unobstructed view that shows the pressing hand, release, wheel contact and final outcome. At least 60 fps is preferable; actual presentation timestamps are used, not nominal FPS.
2. Import an H.264 MP4. The first decoded frame pauses. Tap **Calibrate**, select four physical cardinal points on the same outer hole-center ring (right, near, left, far), the fixed drop point, the center of the target hole, and a distinctive rotating detail such as the red jackpot rim. Choose two widely separated stationary cabinet details for approximate stabilization, or skip anchors if the camera is fixed. The target and drop must be on the same physical ring.
3. Tap **Play / track** and inspect RPM, match quality and fit residual. Pause or advance one decoded frame at a time. Mark **press**, optionally **release**, and **contact** on the frames showing those events. Repeat for at least three different trials; a larger independent sample is better. Mark an observed outcome after contact. The app estimates the mean and sample standard deviation of the press-to-contact duration. Rewind retains wheel calibration; importing a new recording requires calibration again. Trial durations are saved across sessions; clear them when switching machines.
4. Enter the hole half-angle in degrees and, optionally, measured reaction lead and additional camera/cue lag. Delay uncertainty should include frame quantization and observed variation. If the fit is stable the app reports an estimated timing offset, model uncertainty and window. The overlay marks the drop point (DROP), tracked jackpot (JP), and estimated cue alignment (CUE). These are **not** calibrated probabilities of success.
5. Optionally use **Track ball (beta)** on a frame with the ball visible. Select its center then edge. Resume tracking to view a short path and image-space speed in pixels/second. It is appearance-based and can lose the ball after rapid movement, bouncing or occlusion; it is not used to control a timing cue.
6. In **Live camera**, fix the device in place and recalibrate on the frozen image. Resume tracking. The cue is opt-in and is withheld when the fit is unstable, measured timing variance is too large, there are fewer than three saved press-to-contact intervals, the camera exposure clock cannot be compared to system time, or the projection is unreliable. Audio and vibration indicate the estimated timing window, not an assurance of success. Test against recorded observations before trying live mode.
7. Export the current session CSV for offline review. It contains source labels, wheel and experimental ball samples, manually marked events and outcomes; up to 50,000 sample rows per app session. The demo is synthetic, never evidence about an actual machine.

## Implementation

- Native Java Android application, no internet permission and no third-party runtime dependencies.
- Four-point projective wheel calibration, independent target and marker radii, marker-to-hole angular offset, and optional two-anchor camera stabilization.
- Rotating RGB patch search over 360 angular bins; ambiguity and appearance error lower match quality.
- Actual MediaCodec presentation timestamps from recordings; Camera2 exposure timestamps where the camera provides a comparable clock.
- Rolling phase-unwrapped least-squares angular velocity fit, residual and velocity-error estimates.
- Constant-velocity projection, observed press-to-contact delay, delay dispersion, reaction and frame age.
- Manual trial annotations and CSV export; optional live cue and separate experimental ball appearance tracker.
- Demo generator and standalone synthetic math tests.

Constant-speed model: with signed angular velocity omega, marker phase theta, target phase alpha, projected contact occurs when theta + omega*(wait + press_to_contact + reaction + frame_age) equals alpha modulo 2*pi. Timing variance, marker ambiguity, perspective distortion, wheel acceleration, occlusion, hidden electronics, bouncing and camera latency may make the projection wrong. Motion that advances more than half a revolution between samples is not recoverable from phase unwrapping. The confidence indicator measures appearance separation/fit quality rather than probability of entering a slot. One real successful round has been inspected manually; see [reference trial](docs/reference-trial.md). Independent recordings and physical Android device validation remain required.

## Build

Android Studio: open the repository as a Gradle project (AGP 8.7.3, JDK 17, Android SDK 35). Use **Build > Build APK(s)**. A Gradle wrapper is not bundled, so use a compatible installed Gradle (8.9).

CLI, without Gradle or downloads at build time (requires JDK, zip, Android SDK platform 35 and build-tools 35.0.0):

```sh
sdkmanager "platforms;android-35" "build-tools;35.0.0"
bash scripts/test-motion.sh
bash scripts/build-apk.sh
```

The direct build creates and validates a locally signed debug APK at `build/outputs/BallGameAnalyzer-debug.apk`. Keep the same private debug keystore for upgrade compatibility; do not commit it. CI runs the same scripts and attaches the APK. APKs produced locally and by CI are signed with different debug keys unless explicitly configured.

## Validation

Synthetic tests cover forward/reverse phase wrapping, timing projection, camera and reaction latency, delay dispersion, marker ambiguity, tracking gaps, wheel basis, experimental ball tracking/disappearance and trial statistics. This is a prototype; compatibility with a particular physical Android camera, video decoder, or actual prize machine must be tested on-device.

## Version 0.2.0

Reference trial is available in-app. Perspective calibration and two-anchor similarity stabilization are experimental; automatic wheel recognition and general 3D camera pose estimation are not implemented. The target can be on an inner or outer ring, but only one target is tracked per calibration. Ball tracking remains appearance-based and independent of the timing estimate. Recalibrate after major camera motion. The original video is not published in this public repository.

## Version 0.3.0 — automatic video analysis

Open the app and choose **Analyze video**. No calibration taps are required for this mode. It is specialized for portrait recordings of the reference machine (bright prize platform in lower half, blue button at bottom, orange ball in central tube). It analyzes up to the first 30 seconds, offline, using actual decoder timestamps. The wheel crop is detected from bright neutral pixels and normalized each frame; repeated color/brightness signatures estimate period. Orange motion components form a descending track, and a preceding blue-button occlusion is reported as a possible press. A red marking near the last visible ball is only a candidate, not OCR or proof of a jackpot. Missing or ambiguous observations are withheld. The preview is an approximate video frame near the detected event. **Live scan** measures the same visible features during a 15-second camera session. Completed video and live reports are stored locally and can be cleared. Advanced settings retain the existing manual camera and video modes. Automatic live release cues, general object detection, OCR, trained YOLO, and full camera stabilization are not implemented in this version. No private video is included. The automatic detector must be tested on independent clips and physical Android hardware.

## Version 0.4.0 — reference-based live timing (experimental)

Use **Learn jackpot video**, choose a successful clip, and confirm the observed result. The app learns a full rotation of wheel-image signatures, aligns the observed ball arrival phase, and saves a private reference profile. **Start live timing** compares camera frames against this profile and estimates a countdown using current phase velocity, observed press-to-last-visible-ball delay, exposure age, and reaction lead. No calibration taps or OCR are required. It is machine/view specific, not general jackpot recognition. Camera angle changes, ambiguous texture, stale frames, or speed changes can suppress the countdown. One clip enables preview only; optional practice beep/vibration requires at least three distinct file fingerprints with consistent confirmed successful events, a five-tap visual reaction test, and stable tracking. File hashes prevent exact duplicates but cannot establish independent rounds or prevent edited duplicates. The 150 ms practice tolerance is not a measured hole acceptance window. The reaction test measures screen response, not physical button response. The original recording is not bundled. The live feature remains unvalidated on hardware and cannot guarantee a jackpot.
