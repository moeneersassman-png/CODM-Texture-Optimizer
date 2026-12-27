# Nova Audio Boost

A standalone Android app with a footsteps EQ preset and adjustable volume gain.

- Package: `com.novaaudioboost`
- Minimum Android: 7.0 (API 24)
- Target SDK: 35
- Audio effects are owned by a foreground service while enabled.

**Important:** Android audio-effect support for global output session 0 varies by device and firmware. The app verifies whether Android reports the effect enabled, but cannot force EMUI to process every app's audio.
