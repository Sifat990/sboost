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
   pick `SBoostAI_Module_v0.1.5.zip`.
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

## Publishing an announcement (for Sifat)

There is no push server. To notify **all** SBoost AI users:

1. Edit `announcements.json` in this repo: add a new object at the
   **top** of the `announcements` list with a unique `id` (never
   reuse an old one), today's `date` (`yyyy-MM-dd`), `title`, `body`
   and an optional `url` (tap opens it).
2. Commit and push to `main`. (Or just tell Muse the text — Muse
   edits and pushes it.)
3. Purge the CDN cache so it is fresh immediately (Muse does this
   when publishing): open
   `https://purge.jsdelivr.net/gh/Sifat990/sboost@main/announcements.json`
4. Every app fetches the file on start and at most every 30 minutes
   while open (jsDelivr CDN, then raw GitHub), so users see the bell
   badge within that window — it is **not instant push**, and a user
   who never opens the app sees nothing until they do. The last good
   copy is cached on the phone, so announcements still show offline.

## Features (v0.3.9)
- **Notification bell + announcements** (v0.3.8, contact card v0.3.9) — bell icon in the
  header with a red unread badge; tap for the Notifications screen.
  Announcements from Sifat reach every user (see "Publishing an
  announcement" below). A stopped watcher shows a pinned fix card,
  and a new available version appears as a notification too.
- **Storage: all volumes** (v0.3.5) — internal ring plus SD card and
  USB pendrive (OTG) rows with live usage % bars; plug/unplug appears
  without restarting the app.
- **Flasher tab** (Redmi A4 5G / Poco C75 5G "warm" only): pick any
  .img file yourself - for any custom ROM - and flash it to a common
  partition (recovery / init_boot / boot / vendor_boot / dtbo /
  vbmeta / vbmeta_system / vbmeta_vendor) or expand "Show all
  partitions" to choose any other detected partition (red warning +
  type-the-name confirmation for dangerous ones). Automatic
  partition backup first (blocked if storage lacks backup space),
  live progress, sha256 read-back verify, restore-from-backup.
  **Device verification before every flash**: image header compared
  with the current partition + codename scan — VERIFIED / CANNOT
  VERIFY (extra confirmation; plain .img files often carry no device
  name) / BLOCKED on mismatch. ROM zips are device-assertion
  verified (wrong-device zips blocked) and installed in recovery -
  never faked from Android. Reboot to Recovery / Fastboot buttons
  with confirmation. On non-warm phones flashing/reboot are disabled
  for safety. Language section unchanged (12 languages).

- **CPU Frequency Control + Overclock max-lock** (v0.2.0): per-cluster min/max + governor, kernel-max ceiling, 45°C auto stock-restore, Restore stock.

- **System Apps tab** — system + user apps (icon/name/package/size/
  state, search, All/System/User/Disabled filters). **Export APK**
  to `Download/SBoost/`, **Disable/Enable**, **Uninstall** for this
  user (reversible, confirm dialogs). **Protected apps** (SystemUI,
  Settings, Phone, PackageInstaller, PermissionController, Play
  services core, KernelSU/Magisk, SBoost, your launcher and
  keyboard, core providers) show **no disable/uninstall button** —
  export only.
- **RAM Boost** — button in the RAM card frees background apps +
  caches and shows freed MB; **Automatic** mode every 5/10/15/30
  minutes (opt-in, default OFF; skipped while gaming or hot).
- **FPS Lock** (opt-in) — holds your chosen refresh rate +
  Performance to reduce FPS drops. Honest limit: it stabilises FPS,
  it cannot force a game to a fixed FPS.
- **Live network speed** (↓/↑) in the Network card, **ROM badge**
  in the header (auto-detected: MistOS/LineageOS/Evolution X/…),
  **animated section icons**, overlay auto-hides over SBoost itself.
- **Game Mode** — add your games (Dashboard → Game Mode; suggested
  games first). Entering a listed game forces Performance + peak
  refresh rate, **blocks heads-up notifications** so pop-ups never
  cover the game (your previous setting is restored exactly when you
  leave, at boot, and on uninstall), and auto-shows the overlay.
  Thermal guard still steps down when hot. Config: `game_mode=0|1`,
  `game_heads_up=0|1`, `game_overlay=0|1`, `game.<pkg>=1`.
- **Device info grid** — Battery, Network (Wi-Fi Mbps/signal or mobile
  type/signal), Thermal (CPU/GPU/battery), Display (GPU/resolution/Hz),
  RAM + Storage ring gauges, live on the dashboard.
- **Extreme UI** — animated gauges, FPS speedometer, live history
  graphs, glass cards, hero shine, entrance motion.
- **FPS monitor** — live foreground-app FPS on the dashboard and in the
  floating overlay (gfxinfo framestats; honest "—" when unavailable).
- **Display** — supported refresh rates + current Hz; **peak
  refresh-rate lock** (default ON) keeps the display at its maximum
  rate for the smoothest scrolling (uses more battery; dashboard toggle).
- **Overlay** — FPS / RAM / temperature / mode pill, on/off from the
  dashboard or Settings, drag to move.
- **Background tab** — background user apps with runtime + RAM,
  force-stop with confirmation. **Background alert** (default ON)
  notifies when an app runs in the background over 30 minutes.
- **Charging** — live current / voltage / wattage, battery temperature,
  charge %, estimated time to full, charger type where readable.
  **Charging boost** (opt-in) cuts background drain while charging so
  more charger power goes into the battery. Honest limit: charging
  speed is set by your charger and phone hardware (**18W max on
  Redmi A4 5G**) — no module can safely exceed it, and SBoost never
  touches charging current limits or thermal charging protection.
- **Charging bypass + charge limit** (opt-in, default OFF / 100%) —
  while plugged in, charging can be **paused** (bypass) so the battery
  is not cycled or heated during use, and/or stopped at a **charge
  limit** (70/80/85/90%), resuming 5% below it. Works only if the
  kernel exposes a charge-control node (`input_suspend`,
  `charging_enabled`, `charge_control_limit`, qcom variants — detected
  automatically and shown in the app; otherwise an honest
  "not supported on this kernel" note). True hardware bypass needs
  charging-IC support; on some phones the battery may slowly drain
  while paused. **Safety**: charging is force-resumed at every boot,
  on unplug, toggle-off, below 20% battery, safe mode, watcher exit
  and uninstall — it can never stay disabled. Config:
  `charge_bypass=0|1`, `charge_limit=70|80|85|90|100`.
- **Premium UI** — gradient hero header with status chips, bottom
  navigation with icons, custom switches, refresh-rate chips.
- **Per-app charging priority** (opt-in, default OFF) — while charging,
  each app you assign is **Keep running** (untouched, the default),
  **Low priority** (reniced +10, restored on unplug) or **Blocked**
  (force-stopped and kept stopped until unplugged, never auto-launched
  after). Foreground and system apps are never blocked; blocking
  alarm/clock/phone/messaging can make you miss things — the app warns.
- **ZRAM size selector** — Stock / 2 / 3 / 4 / 6 GB with an auto
  **Recommended** size from your RAM (4GB → 3GB) and a warning above
  it. Applies after reboot, only when safe. ZRAM is compressed RAM,
  not real extra RAM.
- **About Author + Features** in Settings. SBoost AI is a **free
  module** by Sifat — update/feature requests via Telegram:
  [t.me/Sifat770](https://t.me/Sifat770) ·
  [Warm Hub channel](https://t.me/warmhub_a45g).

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

- **ZRAM: stock by default.** Pick a size in Dashboard → Advanced
  (Stock / 2 / 3 / 4 / 6 GB, auto-Recommended from your RAM) and it
  applies after the next reboot: lz4 if offered, only when swap in
  use is ≤64MB, `swapoff` under a 20s timeout, overflow-safe target
  math, and every failure path restores a working swap. Stock is the
  safe choice — boot-time swapoff was the prime suspect in the
  v0.1.1 freeze.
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
zram_resize=0|1        # legacy opt-in, default 0
zram_size_gb=0|2|3|4|6 # v0.1.4 selector, 0=stock, next reboot
bg_cleanup=0|1         # opt-in, default 0
peak_refresh=0|1       # default 1: lock display at peak Hz
peak_refresh_hz=N      # max rate detected by the app
bg_alert=0|1           # default 1: long-running background alert
charge_boost=0|1       # opt-in: drain reduction while charging
charge_priority=0|1    # opt-in master toggle, default 0
chargeapp.<package.name>=keep|low|block  # per-app charging tier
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

- **v0.1.5 is not yet proven on-device.** Install, reboot, and watch
  the first minutes; check the log (app → Settings → View log). If it
  freezes, disable the module + reboot and report the log.
- ZRAM resize (opt-in) depends on the kernel (algorithm list, swapoff
  behaviour). If it can't resize safely, it won't — stock stays.
- Always Performance uses more battery and the phone will still throttle
  itself under sustained heat during long renders. It maximises
  responsiveness; it cannot remove the chip/RAM limits of a 4GB
  entry-level phone. Render-time lag gets better (fewer kills, faster
  ramp), not zero.
- App translations (12 languages) are not yet native-speaker reviewed.
- FPS is measured from gfxinfo framestats (SurfaceFlinger fallback);
  on builds where neither returns useful data it shows "—". Peak
  refresh-rate lock depends on the ROM honouring the system settings.
  Charging wattage/time-to-full depend on what the kernel exposes in
  `/sys/class/power_supply` — missing nodes show "—".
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
