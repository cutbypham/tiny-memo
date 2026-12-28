# tiny-memo

Ultra-tiny, pure OLED black Android voice memo recorder built for Syncthing & AI note workflows.

## Features (v0.1.6)
- **Zero external dependencies** (pure Java + Android framework APIs, R8 minified)
- **Pure OLED black UI** (`#000000` background)
- **Screen-off recording:** Microphone Foreground Service + `PARTIAL_WAKE_LOCK` + notification with Pause/Resume & Stop
- **Studio-clean default audio:** `UNPROCESSED` mic with one-time speech auto-calibration (locked gain for zero dips/pumping) + soft-knee limiter, encoded at **48 kHz / 192 kbps** mono AAC-LC `.m4a` (~86 MB/hr — matches video timelines)
- **Syncthing-friendly storage:** Saves to `Documents/tiny-memo/` with `.nomedia`
- **Atomic writes:** Records to `.tmp` and renames to `.m4a` on stop so Syncthing never grabs a partial file
- **Quick triggers:**
  - **Built-in Volume Up long-press (0.5s)** (opt-in `VolumeKeyService`, zero volume bump, zero screen reading — enable in *Settings → Accessibility → Downloaded apps → tiny-memo*; short tap still raises volume, leaves Volume Down untouched)
  - `Quick Record` launcher shortcut / `QuickRecordActivity`
  - Quick Settings tile (`tiny-memo`)
  - Exported broadcast intent for Key Mapper / Tasker / ADB:
    ```bash
    adb shell am broadcast -a com.cutbypham.tinymemo.ACTION_TOGGLE_RECORD -n com.cutbypham.tinymemo/.ToggleRecordReceiver
    ```
- **Offline & private:** No internet permission, no cloud, no ads, no analytics.

## Build
```bash
gradle assembleRelease
```

## License
MIT
