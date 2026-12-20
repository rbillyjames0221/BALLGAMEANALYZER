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
