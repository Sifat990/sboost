#!/system/bin/sh
# SBoost AI - late boot service
# Waits for boot to complete, applies boot tunings in the background,
# then starts the per-app watcher daemon.

MODDIR="${0%/*}"

# wait for boot completed (max ~120s, then proceed anyway)
_i=0
while [ "$(getprop sys.boot_completed 2>/dev/null)" != "1" ] && [ $_i -lt 60 ]; do
    sleep 2
    _i=$(( _i + 1 ))
done
# small settle delay so vendor perf services finish their own setup
sleep 5

mkdir -p /data/adb/sboost 2>/dev/null

# companion app auto-install/update (background, capped retries, never blocks boot)
nohup sh "$MODDIR/sboost/app_install.sh" >/dev/null 2>&1 &

# boot tunings (ZRAM resize can take a few seconds - keep it background)
nohup sh "$MODDIR/sboost/boot_tune.sh" >/dev/null 2>&1 &

# per-app watcher
sh "$MODDIR/sboost/watcher_ctl.sh" start >/dev/null 2>&1
