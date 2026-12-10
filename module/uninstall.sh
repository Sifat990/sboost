#!/system/bin/sh
# SBoost AI - uninstall cleanup
# Removes config/state/logs. Boot tunings are runtime-only (sysfs/proc),
# so a reboot after removal returns the phone fully to stock.

if [ -f /data/adb/sboost/watcher.pid ]; then
    _pid=$(cat /data/adb/sboost/watcher.pid 2>/dev/null)
    case "$_pid" in ''|*[!0-9]*) ;; *) kill "$_pid" 2>/dev/null ;; esac
fi
rm -rf /data/adb/sboost
