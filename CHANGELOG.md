# SBoost AI Changelog

## v0.3.9 (2026-12-14) — Permanent contact card in Notifications
- Second permanently pinned card in the Notifications list, under
  the watcher guide: bilingual "Any problem? Contact the developer
  on Telegram @Sifat770" + channel @warmhub_a45g; tap opens
  https://t.me/Sifat770. Never removed by mark-all-read.
- NOT device-tested.

## v0.3.8 (2026-12-14) — Notification bell + announcements
- **Bell icon in the header**, always visible, with a red unread
  badge. Tap opens the Notifications screen (newest first, tap a
  card with a link to open it; opening marks everything read).
- Announcements are **pull-based** (no push server): Sifat publishes
  by editing `announcements.json` in this repo; every app fetches it
  on start and at most every 30 minutes while open (jsDelivr -> raw
  GitHub), caches the last good copy for offline.
- The bilingual **Watcher-stopped fix guide is permanently pinned**
  at the top of the Notifications list — always shown, never removed
  by mark-all-read, whatever the watcher state.
- **Dynamic Watcher-stopped alert**: when the module is installed but
  the watcher is not running, the bell badge counts it and a pinned
  "Watcher stopped — tap for fix" card shows the fix steps; it
  disappears by itself when the watcher runs again.
- A new available version also appears as a notification entry
  (tap goes to the update download).
- NOT device-tested.

## v0.3.7 (2026-12-14) — Flasher slot selection A / B / Both
- Flasher slot chips: **Current slot** (default), **Slot A**,
  **Slot B**, **Both A+B**. Partition chips now show the base name;
  the status line and confirmation dialog list the exact targets
  (e.g. recovery_a + recovery_b).
- Both-slots flow backs up EACH target first (separate backup per
  slot, total backup-space check), then flashes + SHA-256 verifies
  each with per-slot progress/log. A failure stops the flow and
  reports which slots succeeded/failed; backups stay for restore.
- Non-slotted partitions (userdata, metadata, ...) show
  "Single partition — no A/B slots" and the selector is disabled.
- Warning when flashing the inactive slot or both slots (phone
  boots from the current slot). Restore-from-backup targets the
  slot encoded in the backup file name.
- NOT device-tested.

## v0.3.6 (2026-12-14) — Flasher: simpler partition picker
- Flasher now shows ONLY common partitions (recovery, init_boot,
  boot, vendor_boot, dtbo, vbmeta, vbmeta_system, vbmeta_vendor).
- Other partitions are no longer a huge grid: type a name in
  "Other partition? Type name…" and at most 6 matching red chips
  appear. Empty search shows nothing.
- All safeguards unchanged: typed-name confirmation, mandatory
  backup, device-verification verdicts for advanced partitions.

## v0.3.5 (2026-12-14) — Storage: all volumes (SD + USB)
- Storage card now enumerates **all volumes** via StorageManager
  (fallback: external files dirs): internal storage ring as before,
  plus SD card and USB pendrive (OTG) rows with label, usage % bar,
  used/total/free. Unmounted volumes shown greyed.
- Live refresh in the dashboard loop: plug/unplug appears without
  restart. Fixed-height equal rows, smoothed %, rows rebuilt only
  when the volume set changes (no jitter).

## v0.3.4 (2026-12-14) — Flasher: all partitions + device verification
- Flasher now detects **all partitions** under /dev/block/by-name
  (slot-aware dedupe). Common partitions first (recovery, init_boot,
  boot, vendor_boot, dtbo, vbmeta, vbmeta_system, vbmeta_vendor);
  "Show all partitions" expands every other partition in red with a
  search box when the list is long.
- Advanced/dangerous partitions (super, userdata, modem, abl, ...)
  require typing the partition name exactly before flashing.
  Automatic backup still mandatory; flash is blocked with a clear
  message if storage lacks space for the backup.
- **Device verification before every flash** (best-effort): boot /
  vendor_boot / dtbo / vbmeta headers parsed and compared with the
  current partition header (type, header version, page size);
  codename scan in first 1MB. Verdicts: VERIFIED for warm /
  CANNOT VERIFY (plain .img files often carry no device name — extra
  confirmation) / BLOCKED on mismatch. ROM zip device-assertion
  check unchanged.
- NOT device-tested.

## v0.3.3 (2026-12-14) — Network card jitter fix
- Network info text used to vary between 1-4 lines as traffic
  changed (type / link speed / signal / live speed lines appeared
  and disappeared), so the card row kept growing/shrinking and
  pushing other cards around.
- Network text is now exactly 3 lines always (type / detail /
  live speed, speed shown even when idle at 0 B/s), live speed is
  EMA-smoothed, and all four info cards (battery, network,
  thermal, display) reserve a fixed 3 lines with ellipsize, so
  the grid never resizes.
- Module install opens the Telegram channel (A45G warm module,
  t.me/warmhub_a45g) to join - best effort during install, plus
  one-time on first boot via service.sh flag if blocked.
- NOT device-tested.

## v0.3.2 (2026-12-14) — Flasher only, catalog removed
- **ROM catalog list removed** (user correction: no list needed).
  The tab is now **Flasher**: pick any .img (recovery / init_boot /
  boot / vendor_boot / dtbo / vbmeta) or ROM .zip yourself - for any
  custom ROM for Redmi A4 5G / Poco C75 5G (warm) - and flash it.
- All v0.3.1 safety unchanged: safe partition list, warm-device gate,
  size/magic checks, battery warning, confirmation, automatic
  partition backup (abort on failure), live progress/log, sha256
  read-back verify, restore-from-backup, ROM zip device-assertion
  check, Reboot to Recovery/Fastboot.
- Remote roms.json fetching and catalog download buttons removed;
  in-app updater downloader untouched.
- NOT device-tested.

## v0.3.1 (2026-12-14) — Flasher engine inside ROM tab
- **Actual flashing** (ported + hardened from Sifat's standalone
  Flasher app): pick any .img from storage or tap **Flash** on a
  catalog recovery/init_boot file (downloads with live speed first,
  correct partition preselected). Safe partition list only -
  recovery, init_boot, boot, vendor_boot, dtbo, vbmeta, detected on
  device with slot handling; super/system/userdata/preloader/modem
  are never offered.
- **Safety chain**: warm-device check, image magic sanity (zip/HTML
  blocked), file-vs-partition size check, battery <40% warning,
  confirmation dialog naming file/partition/slot/size, **automatic
  backup of the current partition** to
  `Download/SBoost/Backup/<partition><slot>_<timestamp>.img` before
  writing (flash aborts if backup fails), chunked root dd with live
  progress/log, sync, sha256 read-back verify.
- **Restore from backup** list; restoring also backs up current
  partition first.
- **ROM zip verify**: reads device assertion (metadata pre-device,
  updater-script getprop asserts); wrong-device zips are BLOCKED with
  the device name shown. Valid warm zips: copy to SD/OTG + reboot to
  Recovery - ROM-zip installing still happens in recovery, never
  faked from running Android.
- i18n: 40 new keys x 12 languages (Bengali translated, others
  English). Language section untouched. Safety defaults unchanged.
- NOT device-tested: test backup/verify paths before a real flash.

## v0.3.0 (2026-12-14) — Custom ROM section (warm)
- **New ROM tab**: custom ROMs for Redmi A4 5G / Poco C75 5G (warm)
  inside SBoost - no separate Flasher app needed. Catalog: MistOS 5.2
  (Android 17, tested daily by Sifat), Evolution X 17.0 (unofficial
  initial build, NOT TESTED - red warning badge), TWRP 3.7.1 recovery
  (cannot decrypt Android 17 internal storage - flash from SD/OTG).
- **Remote catalog**: `roms.json` in this repo (jsDelivr -> raw
  fallback, bundled assets copy offline) - new ROMs can be added
  without an app update.
- **In-app downloads** per file reusing the v0.2.1 downloader:
  progress bar, percentage, MB/GB, live speed, cancel, clear errors.
  Zip PK-header verified; HTML captcha pages (e.g. DevUploads) are
  rejected with a "download via Browser" message, never saved as a
  flashable file. Files land in `Download/SBoost/ROMs/`.
- **Flash guide** per ROM + Reboot to Recovery / Fastboot buttons
  (confirmation dialog, root). Honest boundary stated in-app: SBoost
  does not auto-flash from running Android.
- **Device safety**: non-warm phones see a warning and download/reboot
  actions are disabled.
- Language section unchanged; ROM tab text is in the same 12-language
  i18n system (Bengali translated, others English for now).
- Safety defaults unchanged: ZRAM opt-in, thermal untouched, no
  overcurrent, protected system apps have no disable button.

## v0.2.1 (2026-12-14) — In-app updater + live max-lock indicator
- **Real in-app update**: tapping Download now downloads the APK inside
  the app (redirects followed) with a progress bar, percentage,
  downloaded/total MB and live download speed, cancel + retry with a
  clear error on failure. After download the APK is verified (size +
  zip header) and installed via root (`pm install -r`); on failure the
  saved file path and installer output are shown. Previously the button
  only opened the browser.
- **Live max-lock indicator** directly under the Overclock toggle:
  per-cluster current MHz, scaling max vs kernel max and ACTIVE /
  not-locked state with a live bar, refreshed every second while the
  CPU section is visible, stopped when leaving it. Honest wording kept:
  max-lock at the kernel maximum, never above.
- Safety defaults unchanged: ZRAM opt-in, thermal untouched, no
  overcurrent, protected system apps have no disable button.

## v0.2.0 (2026-12-13) — CPU Frequency Control + Overclock max-lock
- **CPU Frequency Control** (new dashboard section): per-cluster
  min/max frequency selectors and governor selector, read live from
  `scaling_available_frequencies` / `scaling_available_governors`,
  applied via root, persisted in config, re-applied by the watcher
  (survives reboot/profile changes).
- **Overclock mode (max lock)**: locks every cluster at its kernel
  maximum frequency (performance governor if offered). Honest limit:
  a locked kernel cannot exceed stock maximum - this holds top speed.
- **Restore stock** button: cpuinfo min/max + schedutil.
- **Safety**: never above kernel max, values validated against the
  kernel lists, thermal protection never touched, auto stock-restore
  at battery >=45C / SoC >=85C (re-applies when cool), safe mode and
  watcher exit restore stock.

## v0.1.9 (2026-12-10) — FPS accuracy, System Apps, RAM Boost, FPS Lock
- **FPS accuracy**: dashboard gauge now measures SBoost's own frames
  via Choreographer while the dashboard is open, so it is always live
  (was "unavailable/0"). In games, SurfaceFlinger layer latency is
  tried first and implausible 0/1 readings are rejected source-by-
  source instead of shown (Clash of Clans showed 0 FPS); values are
  rolling-average smoothed. Gauge needle/labels redrawn (ticks,
  shorter needle, value clear of the needle).
- **Network card fixed + live speed**: all-networks scan with Wi-Fi /
  telephony fallbacks (was false "Offline" on MistOS) plus live
  download/upload speed (TrafficStats, 1s update).
- **Overlay** hides while SBoost itself is foreground; dashboard
  bottom padding so the last card clears the bottom navigation.
- **Animated icons + UI polish**: every device-info section icon is
  now canvas-animated (bolt pulse, network waves, thermal flame,
  display scan, RAM chip, storage layers), hero bolt animated,
  selected tab icon emphasised. Animations pause off-screen.
- **System Apps tab** (new): system + user apps with icon/name/
  package/size/enabled state, search + All/System/User/Disabled
  filters. Per app: **Export APK** to Download/SBoost/ (split-APK
  note), **Disable/Enable** (`pm disable-user`/`pm enable`),
  **Uninstall** for this user (`pm uninstall --user 0`, confirm
  dialogs). **Protected apps** (SystemUI, Settings, Phone/Telecom,
  PackageInstaller, PermissionController, Play services core,
  KernelSU/Magisk, SBoost itself, current launcher and keyboard,
  core providers) show **no disable/uninstall button at all** —
  export only — and actions re-check protection before running.
- **ROM badge** in the header: ROM auto-detected from system
  properties (MistOS, LineageOS, Evolution X, crDroid,
  PixelExperience, ArrowOS, DerpFest, RisingOS, AOSP; Android
  version fallback) with an initial-letter badge. Any phone/ROM.
- **RAM Boost**: button in the RAM card (kill background apps +
  drop caches, freed MB shown) plus **Automatic** mode
  (5/10/15/30 min, default OFF, watcher-enforced, skipped while
  gaming/hot/safe-mode). Config: `ram_boost_auto`,
  `ram_boost_interval_min`.
- **FPS Lock** (default OFF): holds the chosen refresh rate
  (tap a Hz chip) + Performance profile to reduce FPS drops;
  honest UI text — it stabilises, it cannot force a game to a
  fixed FPS. Integrates with Game Mode; thermal guard still wins.
  Config: `fps_lock`, `fps_lock_hz`.
- 39 new strings in all 12 languages (240 keys). App 0.1.9
  (versionCode 10). Safe defaults unchanged.

## v0.1.8 (2026-12-10) — HOTFIX: blank dashboard
- **Fixed**: on device, v0.1.7 showed only the hero header — everything
  below was blank and the bottom navigation was missing. Root cause:
  the hero shine overlay (`ShineView`, MATCH_PARENT inside a
  WRAP_CONTENT FrameLayout) measured itself at full parent size, so the
  hero frame inflated to screen height and pushed the scroll content
  and bottom nav off-screen. The shine now measures 0x0 (FrameLayout
  still stretches it over the hero at layout time).
- **Hardening**: tab content is visible by default; entrance animation
  is enhancement-only with guaranteed end state + 1s safety restore;
  tab building is guarded — a build failure logs and shows a fallback
  card instead of a blank screen. Regression checks added to tests.
- Everything else unchanged from v0.1.7. App 0.1.8 (versionCode 9).

## v0.1.7 (2026-12-10) — Game Mode + FPS fix + device info + extreme UI
- **Game Mode**: add games manually (suggested games first); entering a
  listed game forces Performance + peak refresh rate, blocks heads-up
  notifications (Game Turbo style, previous setting restored exactly
  on exit/boot/uninstall), auto-shows the overlay (stopped on exit only
  if Game Mode started it). Thermal guard still applies. Config:
  `game_mode`, `game_heads_up`, `game_overlay`, `game.<pkg>=1`.
- **FPS fix**: root cause found — in Always Performance the watcher
  never recorded the foreground package, so FPS queries targeted
  nothing. Watcher now always tracks foreground when Smart/Game Mode
  needs it and keeps state.conf fresh; the app also resolves the
  foreground package itself (cgroup → dumpsys activity/window) and
  logs per-source diagnostics (`fps: source=... fg=... framestats=...`)
  so any remaining device issue is pinpointable from the log. Overlay
  FPS now updates every 1s in-game. More sources: multiple
  SurfaceFlinger layers, DRM fps nodes.
- **Device info grid** on the dashboard: Battery (%/temp/state),
  Network (Wi-Fi Mbps + signal dBm/% or mobile 4G/5G + signal),
  Thermal (CPU/GPU/battery temps + cool/warm/hot), Display (GPU model,
  resolution, current Hz), RAM and Storage animated ring gauges.
- **Extreme UI**: animated ring gauges, FPS speedometer arc gauge with
  color zones, live scrolling history graphs (FPS/CPU temp/RAM,
  gradient fill, capped points), glassmorphism cards, hero shine sweep,
  tab/card entrance motion, pulsing status chips, gradient big
  numbers, animated battery wave bar, mode-card selected glow,
  overlay pill pulse. Animations only while visible; light on 4GB RAM.
  App 0.1.7 (versionCode 8). **Not yet device-tested.**

## v0.1.6 (2026-12-10) — charging bypass/limit + premium UI redesign
- **Charging bypass** (opt-in, default OFF): while plugged in, charging
  is paused via the kernel charge-control node (input_suspend /
  charging_enabled / charge_control_limit / qcom variants, auto-detected
  and logged) so the battery is not cycled or heated during use.
  Honest limit: true hardware bypass needs charging-IC support; on
  some phones the battery may slowly drain while paused.
- **Charge limit** 70/80/85/90/100% (default 100 = off): charging
  stops at the limit, resumes 5% below (hysteresis). Bypass takes
  precedence. Config: `charge_bypass`, `charge_limit`.
- **Safety restores**: charging is force-resumed at every boot (before
  boot_completed), on unplug, toggle-off, below 20% battery, safe
  mode, watcher exit and module uninstall. Unsupported kernels show
  an honest "not supported" note; thermal charging protection is
  never touched.
- **FPS monitor**: more sources (framestats alternate columns, gfxinfo
  total-frames delta, SurfaceFlinger per-layer latency); the working
  source is logged once for diagnosability.
- **Charger type** now shows the active type only (e.g. "PD (USB Power
  Delivery)") instead of the raw kernel list.
- **Premium UI redesign**: gradient hero header with status chips,
  bottom navigation with vector icons, custom gold switches, gradient
  cards, refresh-rate chips, battery level bar, redesigned overlay
  pill. All features, 12 languages and RTL kept.
  App 0.1.6 (versionCode 7). **Not yet device-tested.**

## v0.1.5 (2026-12-10) — per-app charging priority
- **Charging priority** (Dashboard → Charging, opt-in master toggle,
  default OFF): assign each user app a tier while charging —
  **Keep running** (default, untouched), **Low priority** (renice +10
  while charging, restored on unplug), **Blocked** (force-stopped when
  charging and kept stopped until unplugged; allowed to run again
  after, never auto-launched). Foreground/system/SBoost apps are never
  blocked; UI warns about alarm/clock/phone/messaging. Works together
  with the charging-boost drain reduction. Config: `charge_priority`
  + `chargeapp.<pkg>=keep|low|block`. App 0.1.5 (versionCode 6).
  **Not yet device-tested.**

## v0.1.4 (2026-12-10) — FPS, display, background, charging, ZRAM selector
- **FPS monitor**: live foreground-app FPS on the dashboard and in the
  floating overlay (gfxinfo framestats, SurfaceFlinger fallback, honest
  "—" when unavailable).
- **Display info + peak refresh-rate lock** (default ON): supported
  rates and current Hz on the dashboard; display locked at its maximum
  rate via system settings, watcher re-applies if the ROM resets it.
  Uses more battery — toggle on the dashboard.
- **Background tab**: running background user apps with runtime + RAM,
  tap to force-stop (confirm dialog, never system apps).
- **Background alert** (default ON): notification when a user app runs
  in the background over 30 minutes (boost-selected apps exempt).
- **Charging section**: live current/voltage/wattage, battery temp,
  charge %, estimated time to full, charger type where readable.
  **Charging boost** (opt-in) cuts background drain while charging so
  more charger power reaches the battery. Honest limit: charging speed
  is set by charger + hardware (18W max on Redmi A4 5G); no module can
  safely exceed it. Charging current limits and thermal charging
  protection are never touched.
- **ZRAM size selector**: Stock / 2 / 3 / 4 / 6 GB with an auto
  **Recommended** badge from device RAM (4GB → 3GB), warning above
  recommended, applies after reboot only when swap in use is tiny.
  Target math is overflow-safe (the v0.1.1 negative-target bug class
  is unit-tested). ZRAM is compressed RAM, not real extra RAM.
- **About Author** (Settings): free module, Telegram links
  (t.me/Sifat770, t.me/warmhub_a45g) + full **Features** list.
- All new strings in 12 languages (149 keys). Module safe defaults
  from v0.1.2 unchanged. App 0.1.4 (versionCode 5).
  **Not yet device-tested — Sifat's phone decides.**

## v0.1.3 (2026-12-10) — language selector, 12 languages
- **Settings → Language**: the whole companion-app UI now switches
  between 12 languages — English (default), বাংলা, हिन्दी, اردو,
  العربية, Español, Português, Русский, Bahasa Indonesia, Türkçe,
  Français, Deutsch. Applies immediately, persists across restarts;
  first run is English regardless of device locale. Arabic/Urdu use
  RTL layout direction. Log output stays English.
- All UI strings extracted to `app/i18n/*.json` (96 keys);
  `app/gen_strings.py` generates the string table at build time and
  fails the build if any language is missing a key or placeholder.
- Module behavior unchanged: all v0.1.2 safe defaults (ZRAM resize and
  background cleanup opt-in/default off, 60s boot delay, safe-mode
  watchdog) are exactly as before. App 0.1.3 (versionCode 4).

## v0.1.2 (2026-12-10) — freeze hotfix, safe defaults
v0.1.1 froze/lagged the test phone (Redmi A4 5G, 4GB) severely right
after boot; disabling the module recovered it. This release removes
every aggressive default. **Not yet proven on-device — test carefully.**

- **ZRAM resize OFF by default** (opt-in `zram_resize=1` / app toggle).
  `swapoff` just after boot forcing compressed pages back into RAM is
  the prime freeze suspect. Stock zram is now left untouched. If opted
  in: only when swap in use ≤64MB, 20s swapoff timeout, target capped
  at 75% RAM / 3GB, every failure path restores working swap.
- **60s boot delay**: nothing runs until ~60s after boot_completed.
- **Watcher lightened**: 3s poll (was 2s), daemon niced +10, `dumpsys`
  foreground/screen fallbacks backed off to max once per 10s with
  cached results, thermal-zone scan throttled to 15s.
- **`vm.swappiness=60`** stock-like (was 100); 80 only in Always
  Performance.
- **`am kill-all` removed from default profiles** — opt-in
  `bg_cleanup=1` / app toggle, max once per 5 minutes.
- **LMKD props and I/O scheduler changes removed** — stock vendor
  tuning stays in charge.
- **Safe-mode watchdog**: if a boot never stabilises (freeze +
  force-reboot) or the watcher crash-loops (5 starts/10min), the next
  boot forces Balanced and skips heavy tunings until cleared in the
  app (Dashboard → Advanced → Clear safe mode).
- CPU freq writes are idempotent (skip if already set) and
  range-validated; max is raised before the min floor.
- App: Advanced opt-in toggles (ZRAM resize, background cleanup),
  safe-mode banner + clear button. App 0.1.2 (versionCode 3).
- Recovery unchanged: disable the module in KernelSU + reboot returns
  fully to stock.

## v0.1.1 (2026-12-10)
- **Companion app auto-install**: `SBoostAI.apk` is now bundled inside
  the module zip. Flashing the module installs the app right away when
  flashing from the KernelSU/Magisk app; otherwise it installs
  automatically on first boot after reboot (retried on up to 3 boots,
  logged, never blocks boot). No separate APK install step.
- Module updates auto-update the companion app when the bundled copy is
  newer than the installed one.
- App version bumped to 0.1.1 (versionCode 2) to match.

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
