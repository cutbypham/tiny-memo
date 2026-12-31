<div align="center">
  <img src="docs/icon.svg" width="84" height="84" alt="tiny-memo icon" />
  <h1>tiny-memo</h1>
  <p><b>Ultra-tiny, pure OLED black Android voice memo recorder built for Syncthing &amp; AI note workflows.</b></p>
  <blockquote><b>36.66 KB.</b> Smaller than the audio file you just coughed into. #1 class offline voice memo recorder.</blockquote>
</div>

## Screenshot

<p align="center">
  <img src="assets/screenshot.jpg" alt="tiny-memo screenshot" width="260" />
</p>

## Why tiny-memo? (`v0.2.4`)

- **Zero external dependencies:** pure Java + Android framework APIs, R8 minified, pure `#000000` OLED black UI.
- **Screen-off recording:** Microphone Foreground Service + `PARTIAL_WAKE_LOCK` + notification with Pause/Resume & Stop.
  *(Now you can record your million-dollar shower ideas without unlocking the screen.)*
- **Studio-clean default audio:** `UNPROCESSED` mic with one-time speech auto-calibration (locked gain for zero dips/pumping) + soft-knee limiter, encoded at **48 kHz / 192 kbps** mono AAC-LC `.m4a` (~86 MB/hr, matches video timelines).
- **Syncthing-friendly storage:** saves to `Documents/tiny-memo/` with `.nomedia`.
- **Atomic writes:** records to `.tmp` and renames to `.m4a` on stop so Syncthing never grabs a half-baked file.
  *(We've all shipped a draft before it was ready. Not this app.)*
- **Quick triggers:**
  - `Quick Record` launcher shortcut / `QuickRecordActivity`
  - Quick Settings tile (`tiny-memo`)
  - Exported broadcast intent for `tiny-keys` / Key Mapper / Tasker / ADB:
    ```bash
    adb shell am broadcast -a com.cutbypham.tinymemo.ACTION_TOGGLE_RECORD -n com.cutbypham.tinymemo/.ToggleRecordReceiver
    ```
- **Offline & private:** no internet permission, no cloud, no ads, no analytics.

## Build

```bash
gradle assembleRelease
```

## License

MIT
