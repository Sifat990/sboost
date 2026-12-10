# SBoost AI Changelog

## v0.1 (2026-12-10)
First release.

- **Smart mode**: select apps in the companion app; when a selected app
  comes to the foreground its profile (Performance/Balanced) applies
  automatically, and leaving it returns to the base mode.
  AntiGem (`ai.antigem`) is pre-selected.
- **Always Performance mode**: Performance profile locked on, with safety
  guards — thermal step-down (battery ≥45°C / SoC ≥85°C, resumes ~5°C
  cooler), optional pause when screen is off, optional pause below 20%
  battery.
- **Balanced / Battery Saver** fixed modes.
- **Boot tunings** (all guarded, best-effort): ZRAM resize toward 4GB with
  lz4 when the kernel offers it, `vm.swappiness=100`, `vm.page-cluster=0`,
  conservative LMKD props to reduce aggressive app killing, I/O scheduler
  set to mq-deadline/none when available.
- **Companion app** (`com.sifat.sboost`): dashboard with live RAM/temp/
  battery, master-mode selector, searchable per-app selector, floating
  overlay (RAM/temp/mode; FPS best-effort), watcher control, log viewer,
  in-app update check.
- KernelSU/Magisk update support via `updateJson` (this repo).
- Safety: thermal protection is never disabled, the performance governor
  is never locked, and disabling the module + reboot returns fully to
  stock.
