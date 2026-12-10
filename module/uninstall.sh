#!/system/bin/sh
# SBoost AI - uninstall cleanup
# Removes config/state/logs. Boot tunings are runtime-only (sysfs/proc),
# so a reboot after removal returns the phone fully to stock.

# hand charging back enabled first (bypass/limit must not outlive us)
MODDIR="${0%/*}"
if [ -f "$MODDIR/sboost/common.sh" ]; then
    . "$MODDIR/sboost/common.sh"
    sb_game_restore_boot
    sb_charge_restore "uninstall"
fi

if [ -f /data/adb/sboost/watcher.pid ]; then
    _pid=$(cat /data/adb/sboost/watcher.pid 2>/dev/null)
    case "$_pid" in ''|*[!0-9]*) ;; *) kill "$_pid" 2>/dev/null ;; esac
fi
rm -rf /data/adb/sboost
