# Reference recording: successful jackpot trial

User-provided petal_20261220_172840.mp4 (not committed). 1080 × 1920, 30 fps, 255 frames, 8.500 s. Frame numbers are zero-based. Observations are manual visual inspection of decoded frames, not Android tracker output.

| Frame | Time (s) | Observation |
|---:|---:|---|
| 197 | 6.567 | Finger above button |
| 198 | 6.600 | Finger visibly contacts button |
| 202 | 6.733 | Finger still on button |
| 203 | 6.767 | Finger lifts |
| 213 | 7.100 | Clearly descending orange ball in upper tube |
| 224 | 7.467 | Ball below tube region |
| 225 | 7.500 | Ball above red JACKPOT hole |
| 226 | 7.533 | Jackpot region illuminated; ball no longer visible above hole |

Visual press-to-illumination interval approximately 0.933 s (28 frame intervals), not a calibrated electrical press-to-contact delay. Frame resolution 33.3 ms; exact switch actuation and contact may occur between frames. Wheel period visually approximately 7.4 s (~8 RPM), not a calibrated angular velocity measurement. One success cannot establish repeatability, win probability, or whether hidden controls affect the result.

Machine has two concentric prize rings, fixed drop path near far outer ring, red jackpot marking, glass reflections and handheld camera movement. New calibration addresses these properties. Do not treat reference values as multi-trial statistics. Independent trials and device testing remain required.

## Preliminary angular-speed fit

Twelve manually selected jackpot centers from 1.0–7.5 s (excluding the near-side occlusion) were fitted to a constant-angular-speed projective orbit. Estimated period: 7.48 s; speed: 8.02 RPM. The fit has about 2.4 pixels per coordinate RMS on the reduced contact sheet. These are approximate manual measurements; handheld motion, annotation error and model assumptions limit accuracy. They are not an independent validation of the Android tracker.

## Automatic vision prototype results

A desktop OpenCV/Python prototype of the v0.3 detector was run on the private original recording, with no manual points or hardcoded event timestamps. The bright platform was located throughout the clip; normalized wheel-image recurrence gave a period of 7.40 s (8.11 RPM), blue-button occlusion gave a candidate press at 6.600 s, and a descending orange-motion chain of 14 frames ran from 7.067 s to 7.500 s. A red marking was detected near the last visible ball. The candidate press-to-last-visible-ball interval was 900 ms, distinct from the manually observed 933 ms press-to-illumination interval. The Android Java port uses the same approach but has not been run against the private video on a physical device. No video frames or raw recording are committed.
