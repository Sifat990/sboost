#!/system/bin/sh
# SBoost AI - late boot service
# v0.1.2: nothing touches the system until ~60s after boot_completed,
# so we never compete with the boot storm. Safe-mode check first.

MODDIR="${0%/*}"
. "$MODDIR/sboost/common.sh"

# SAFETY FIRST (v0.1.6): if a previous session paused charging
# (bypass/limit) and died, hand charging back enabled immediately -
# before boot_completed, before the settle delay, before everything.
mkdir -p /data/adb/sboost 2>/dev/null
sb_charge_restore "boot"
sb_game_restore_boot

_i=0
while [ "$(getprop sys.boot_completed 2>/dev/null)" != "1" ] && [ $_i -lt 60 ]; do
    sleep 2
    _i=$(( _i + 1 ))
done

mkdir -p /data/adb/sboost 2>/dev/null
sb_write_default_config

# if the previous boot never stabilised, this boot runs in safe mode
if sb_boot_safemode_check; then
    sb_log "service: SAFE MODE active this boot (Balanced forced, heavy tunings off)"
fi

# settle delay: let vendor perf services + app autostart finish first
sleep 60

nohup sh "$MODDIR/sboost/app_install.sh" >/dev/null 2>&1 &
nohup sh "$MODDIR/sboost/boot_tune.sh" >/dev/null 2>&1 &
sh "$MODDIR/sboost/watcher_ctl.sh" start >/dev/null 2>&1

# One-time: open Telegram channel after module install (flag set by
# customize.sh; install-time am start is often blocked, this is the
# reliable path). Runs once, then flag is removed forever.
if [ -f /data/adb/sboost/.tg_join_pending ]; then
    rm -f /data/adb/sboost/.tg_join_pending 2>/dev/null
    am start -a android.intent.action.VIEW \
        -d "https://t.me/warmhub_a45g" >/dev/null 2>&1 \
      || cmd activity start -a android.intent.action.VIEW \
        -d "https://t.me/warmhub_a45g" >/dev/null 2>&1 \
      || su 2000 -c 'am start -a android.intent.action.VIEW -d https://t.me/warmhub_a45g' >/dev/null 2>&1
    sb_log "service: opened Telegram channel join link (one-time)"
fi
