# tiny-memo

Ultra-tiny, pure OLED black Android voice memo recorder built for Syncthing & AI note workflows.

## Features (v0.1.0)
- **Zero external dependencies** (pure Java + Android framework APIs, R8 minified)
- **Pure OLED black UI** (`#000000` background)
- **Screen-off recording:** Microphone Foreground Service + `PARTIAL_WAKE_LOCK` + notification with Pause/Resume & Stop
- **Syncthing-friendly storage:** Saves AAC-LC `.m4a` (mono, 16 kHz / 48 kbps, ~21 MB/hr) to `Documents/tiny-memo/` with `.nomedia`
- **Atomic writes:** Records to `.tmp` and renames to `.m4a` on stop so Syncthing never grabs a partial file
- **Quick triggers:**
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
