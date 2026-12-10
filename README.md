# SBoost AI

Smart performance module + companion app for 4GB RAM Android phones
(built and tuned first for the Redmi A4 5G "warm", MistOS / Android 17,
KernelSU Next — other rooted phones should work too).

Two ways to use it:

1. **Smart mode** — select apps in the companion app. When a selected app
   comes to the foreground, its profile (Performance or Balanced) applies
   automatically; when you leave it, the phone returns to the base mode.
   Performance only where you want it, battery saved everywhere else.
2. **Always Performance** — Performance profile locked on all the time for
   maximum responsiveness, with safety guards (below).

Plus fixed **Balanced** and **Battery Saver** modes.

## Install

1. KernelSU (or Magisk) app → **Modules** → **Install from storage** →
   pick `SBoostAI_Module_v0.1.3.zip`.
2. **Reboot.** The **SBoost AI companion app installs automatically**
   (it is bundled inside the module zip) — no separate APK install.
   Open it and grant **root** when asked.
3. Optional: Settings tab → turn on the floating overlay (grant
   "display over other apps" when asked).

Fallback: if the app does not appear after reboot (rare — the module
retries on up to 3 boots and logs to `/data/adb/sboost/sboost.log`),
install `SBoostAI.apk` from the GitHub release manually. Note: while
the module is active it keeps the companion app installed — uninstalling
the app alone will be undone on next boot; disable/remove the module
first if you want both gone. Module updates also auto-update the app
when the bundled copy is newer.

Updates: when a new version is published on GitHub, the KernelSU/Magisk
Modules tab shows an **Update** badge on SBoost AI — tap it to update.
The companion app also checks for updates itself (Settings → Check for
updates, plus a silent daily check).

## Languages

The companion app UI is available in **12 languages**: English (default),
বাংলা (Bengali), हिन्दी (Hindi), اردو (Urdu), العربية (Arabic),
Español (Spanish), Português (Portuguese), Русский (Russian),
Bahasa Indonesia (Indonesian), Türkçe (Turkish), Français (French) and
Deutsch (German).

Pick yours in the app: **Settings → Language**. The whole UI switches
immediately and the choice is remembered. First run is always English,
whatever the phone's system language is. Arabic and Urdu render
right-to-left. Log output stays English (it is diagnostics). Translations
are community-quality and not yet native-speaker reviewed — corrections
are welcome.

## How per-app select works

- App → **Apps** tab → tick the apps you want boosted (AntiGem is
  pre-selected) and pick PERF or BAL for each.
- Dashboard → master mode **Smart**. The watcher daemon checks the
  foreground app every ~3 seconds; entering a selected app applies its
  profile, leaving returns to the base mode.
- Optional background cleanup on entering Performance (`am kill-all`,
  at most once per 5 minutes) is **opt-in, default OFF** since v0.1.2
  (Dashboard → Advanced). It never kills the foreground app.
- KernelSU action button on the module cycles the master mode:
  Smart → Always Performance → Balanced → Battery.

## Safety guards (Always Performance)

- **Thermal guard**: battery ≥45°C or SoC ≥85°C steps down to Balanced
  until the phone cools ~5°C below the threshold, then Performance
  resumes. Thermal protection itself is **never** disabled or modified.
- **Pause when screen off** (default ON): Balanced while the screen is
  off, so Always Performance doesn't burn battery in your pocket.
- **Pause below 20% battery** (default ON, only when not charging).

## What the profiles do

All modes keep the **schedutil** governor — the performance governor is
never locked (it cooks the phone and fights the kernel's thermal control).

| | Performance | Balanced | Battery Saver |
|---|---|---|---|
| Ramp-up rate | fast (500µs) | stock-like (1000µs) | slow (4000µs) |
| Min freq floor | ~40% of max | stock min | stock min |
| Max freq cap | none | none | ~70% of max |
| top-app uclamp | min 50% + latency-sensitive | off | off |
| Extra | optional cleanup (opt-in) | — | doze enabled |

Frequencies are read from the device at runtime (per cpufreq policy) and
every sysfs write is guarded — a missing node is skipped, never fatal.

## Boot tunings (safe defaults since v0.1.2)

Nothing runs until **~60 seconds after boot completes**, so SBoost
never competes with the boot storm. v0.1.1 froze the test phone right
after boot, so every aggressive tuning became opt-in or was removed:

- **ZRAM resize: OFF by default.** Stock zram is left untouched.
  Opt-in only (`zram_resize=1` or Dashboard → Advanced toggle):
  resize toward 75% of RAM (max 3GB) with lz4 if offered, only when
  swap in use is ≤64MB, `swapoff` under a 20s timeout, and every
  failure path restores a working swap. Leave it off unless you know
  you need it — it is the prime suspect in the v0.1.1 freeze.
- **VM**: `vm.swappiness=60` (stock-like; 80 in Always Performance),
  `vm.page-cluster=0`.
- **LMKD / I/O scheduler**: untouched — stock vendor tuning wins.
- **Safe-mode watchdog**: if a boot never stabilises (e.g. freeze +
  force-reboot) or the watcher crash-loops, the next boot forces
  Balanced and skips boot tunings until you clear safe mode in the
  app (Dashboard → Advanced → Clear safe mode). Note: rebooting
  again within ~2 minutes of boot can also trip it — clear it in
  the app if the phone is actually fine.

## Config file

`/data/adb/sboost/config.conf` — edited by the app, safe to edit by hand:

```
master_mode=smart|always_performance|balanced|battery
base_mode=balanced|battery|performance
pause_screen_off=0|1
pause_low_battery=0|1
zram_resize=0|1        # opt-in, default 0
bg_cleanup=0|1         # opt-in, default 0
app.<package.name>=performance|balanced
```

State and logs: `/data/adb/sboost/state.conf`,
`/data/adb/sboost/sboost.log` (rotated, ~256KB).

## Revert / uninstall / recovery

**If the phone freezes or lags badly after boot:** disable the module
in KernelSU (Modules tab → SBoost AI → disable) and reboot — all
tunings are runtime-only (sysfs/proc), so the phone returns fully to
stock. That is exactly how the v0.1.1 freeze was recovered. Safe mode
(see Boot tunings) should also catch a bad boot automatically. Removing the module
also deletes `/data/adb/sboost`. The companion app can be uninstalled
normally.

## Honest limits

- **v0.1.2 is a hotfix for the v0.1.1 post-boot freeze and is not yet
  proven on-device.** Install, reboot, and watch the first minutes;
  check the log (app → Settings → View log). If it freezes again,
  disable the module + reboot and report the log.
- ZRAM resize (opt-in) depends on the kernel (algorithm list, swapoff
  behaviour). If it can't resize safely, it won't — stock stays.
- Always Performance uses more battery and the phone will still throttle
  itself under sustained heat during long renders. It maximises
  responsiveness; it cannot remove the chip/RAM limits of a 4GB
  entry-level phone. Render-time lag gets better (fewer kills, faster
  ramp), not zero.
- App translations (12 languages) are not yet native-speaker reviewed.
- Overlay FPS is best-effort via SurfaceFlinger latency parsing; on
  builds where that returns nothing useful, the overlay shows
  RAM/temperature/mode only.
- The vendor power/thermal HAL may override some frequency writes; the
  module re-applies profiles on every mode/app change but does not fight
  the HAL continuously.

## Release routine (for future versions)

1. Bump `version` + `versionCode` in `module/module.prop`,
   `update.json`, `version.json`, the app manifest
   (`app/AndroidManifest.xml`) and `Updater.java` constants.
2. Add a section to `CHANGELOG.md`.
3. Build: `bash build_module.sh` and `bash app/build.sh`.
4. Commit + push to `main`.
5. Create a GitHub release tagged `vX.Y` with assets
   `SBoostAI_Module_vX.Y.zip` and `SBoostAI.apk`
   (`gh release create vX.Y SBoostAI_Module_vX.Y.zip SBoostAI.apk`).
6. Users then see the **Update** badge in the KernelSU/Magisk Modules
   tab, and the companion app offers the new APK.

The signing keystore and its password live **outside** this repo and must
never be committed. App updates must be signed with the same key.

## Layout

```
module/            KernelSU/Magisk module source (zip root = this folder)
  module.prop      id/name/version + updateJson
  customize.sh     installer banner + default config
  post-fs-data.sh  no-op since v0.1.2 (stock LMKD)
  service.sh       boot: safe-mode check, 60s delay, tunings + watcher
  action.sh        KernelSU action button (cycle master mode)
  uninstall.sh     cleanup
  sboost/          common.sh, profiles.sh, boot_tune.sh,
                   watcher.sh, watcher_ctl.sh
app/               companion app source (manual aapt2/javac/d8 pipeline)
  i18n/            UI string tables, 12 languages (gen_strings.py builds
                   Strings.java and fails the build if a key is missing)
update.json        module update metadata (KernelSU/Magisk)
version.json       app update metadata
CHANGELOG.md
build_module.sh    packages the module zip
```
