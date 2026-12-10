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
   pick `SBoostAI_Module_v0.1.1.zip`.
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

## How per-app select works

- App → **Apps** tab → tick the apps you want boosted (AntiGem is
  pre-selected) and pick PERF or BAL for each.
- Dashboard → master mode **Smart**. The watcher daemon checks the
  foreground app every ~2 seconds; entering a selected app applies its
  profile, leaving returns to the base mode.
- Entering Performance also runs a throttled background cleanup
  (`am kill-all`, at most once a minute) to free RAM for the boosted app.
  It never kills the foreground app or system-critical processes.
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
| Extra | background cleanup | — | doze enabled |

Frequencies are read from the device at runtime (per cpufreq policy) and
every sysfs write is guarded — a missing node is skipped, never fatal.

## Boot tunings (once per boot, all best-effort)

- **ZRAM**: resized toward 4GB (or total RAM if smaller) with **lz4** if
  the kernel lists it. Only attempted right after boot while zram is
  nearly empty; if any step fails, stock zram is left untouched and the
  reason is logged. This is the single biggest help on 4GB RAM: fewer
  app kills when a heavy app (e.g. an on-phone IDE rendering video)
  fills memory.
- **VM**: `vm.swappiness=100`, `vm.page-cluster=0`,
  `vm.vfs_cache_pressure=100` (zram-friendly, conservative).
- **LMKD**: conservative `ro.lmk.*` props (set early in post-fs-data) so
  the low-memory killer is a bit more patient before killing apps.
  Whether they take effect depends on the vendor lmkd reading them.
- **I/O scheduler**: `mq-deadline` (or `none`) when available.

## Config file

`/data/adb/sboost/config.conf` — edited by the app, safe to edit by hand:

```
master_mode=smart|always_performance|balanced|battery
base_mode=balanced|battery|performance
pause_screen_off=0|1
pause_low_battery=0|1
app.<package.name>=performance|balanced
```

State and logs: `/data/adb/sboost/state.conf`,
`/data/adb/sboost/sboost.log` (rotated, ~256KB).

## Revert / uninstall

Disable the module in KernelSU and reboot — all tunings are runtime-only
(sysfs/proc), so the phone returns fully to stock. Removing the module
also deletes `/data/adb/sboost`. The companion app can be uninstalled
normally.

## Honest limits

- **Compile-verified, not yet device-tested** at v0.1 release time. First
  install should be watched: check the log (app → Settings → View log)
  after the first reboot, especially the `zram:` lines.
- ZRAM resize depends on the kernel (algorithm list, swapoff behaviour).
  If it can't resize safely, it won't — stock stays.
- Always Performance uses more battery and the phone will still throttle
  itself under sustained heat during long renders. It maximises
  responsiveness; it cannot remove the chip/RAM limits of a 4GB
  entry-level phone. Render-time lag gets better (fewer kills, faster
  ramp), not zero.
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
  post-fs-data.sh  early LMKD props
  service.sh       boot: tunings + watcher start
  action.sh        KernelSU action button (cycle master mode)
  uninstall.sh     cleanup
  sboost/          common.sh, profiles.sh, boot_tune.sh,
                   watcher.sh, watcher_ctl.sh
app/               companion app source (manual aapt2/javac/d8 pipeline)
update.json        module update metadata (KernelSU/Magisk)
version.json       app update metadata
CHANGELOG.md
build_module.sh    packages the module zip
```
