#!/system/bin/sh
# SBoost AI - watcher control: start | stop | restart | status
# Used by service.sh and by the companion app (via su).

MODDIR="${0%/*}"
if [ -f "$MODDIR/common.sh" ]; then
    . "$MODDIR/common.sh"
    WATCHER="$MODDIR/watcher.sh"
elif [ -f "$MODDIR/sboost/common.sh" ]; then
    . "$MODDIR/sboost/common.sh"
    WATCHER="$MODDIR/sboost/watcher.sh"
fi

sb_watcher_pid() {
    _pid=$(cat "$SBOOST_PID" 2>/dev/null)
    case "$_pid" in ''|*[!0-9]*) return 1 ;; esac
    if kill -0 "$_pid" 2>/dev/null; then
        echo "$_pid"
        return 0
    fi
    return 1
}

case "$1" in
    start)
        if _pid=$(sb_watcher_pid); then
            echo "already running (pid $_pid)"
            exit 0
        fi
        mkdir -p "$SBOOST_DATA" 2>/dev/null
        sb_record_watcher_start
        nohup sh "$WATCHER" >/dev/null 2>&1 &
        sleep 1
        if _pid=$(sb_watcher_pid); then
            echo "started (pid $_pid)"
        else
            echo "failed to start"
            exit 1
        fi
        ;;
    stop)
        if _pid=$(sb_watcher_pid); then
            kill "$_pid" 2>/dev/null
            sleep 1
            kill -9 "$_pid" 2>/dev/null
            echo "stopped"
        else
            echo "not running"
        fi
        rm -f "$SBOOST_PID" 2>/dev/null
        ;;
    restart)
        "$0" stop
        sleep 1
        "$0" start
        ;;
    status)
        if _pid=$(sb_watcher_pid); then
            echo "running $_pid"
        else
            echo "stopped"
        fi
        ;;
    *)
        echo "usage: watcher_ctl.sh start|stop|restart|status"
        exit 1
        ;;
esac
