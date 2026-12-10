#!/system/bin/sh
# SBoost AI - shared library (sourced by all module scripts)
# Safety rules baked in everywhere:
#  - every sysfs/proc write is guarded (node must exist, value verified)
#  - thermal protection is NEVER touched or disabled
#  - performance governor is NEVER locked; schedutil stays in charge

SBOOST_VERSION="v0.1.1"
SBOOST_DATA="${SBOOST_DATA_OVERRIDE:-/data/adb/sboost}"
SBOOST_CONFIG="$SBOOST_DATA/config.conf"
SBOOST_STATE="$SBOOST_DATA/state.conf"
SBOOST_LOG="$SBOOST_DATA/sboost.log"
SBOOST_PID="$SBOOST_DATA/watcher.pid"

# ---------------------------------------------------------------- logging
sb_log() {
    # rotate at ~256KB, keep one old file
    if [ -f "$SBOOST_LOG" ]; then
        _sz=$(wc -c < "$SBOOST_LOG" 2>/dev/null || echo 0)
        case "$_sz" in ''|*[!0-9]*) _sz=0 ;; esac
        if [ "$_sz" -gt 262144 ]; then
            mv -f "$SBOOST_LOG" "$SBOOST_LOG.old" 2>/dev/null
        fi
    fi
    echo "$(date '+%Y-%m-%d %H:%M:%S') $*" >> "$SBOOST_LOG" 2>/dev/null
}

# ---------------------------------------------------------------- config
# config.conf format (shared with the companion app - keep in sync):
#   master_mode=smart|always_performance|balanced|battery
#   base_mode=balanced|battery|performance   (used in smart mode)
#   pause_screen_off=0|1
#   pause_low_battery=0|1
#   app.<package.name>=performance|balanced
CFG_MASTER_MODE="smart"
CFG_BASE_MODE="balanced"
CFG_PAUSE_SCREEN_OFF="1"
CFG_PAUSE_LOW_BATTERY="1"

sb_load_config() {
    CFG_MASTER_MODE="smart"
    CFG_BASE_MODE="balanced"
    CFG_PAUSE_SCREEN_OFF="1"
    CFG_PAUSE_LOW_BATTERY="1"
    [ -f "$SBOOST_CONFIG" ] || return 0
    while IFS='=' read -r _k _v; do
        case "$_k" in
            master_mode)
                case "$_v" in smart|always_performance|balanced|battery)
                    CFG_MASTER_MODE="$_v" ;; esac ;;
            base_mode)
                case "$_v" in balanced|battery|performance)
                    CFG_BASE_MODE="$_v" ;; esac ;;
            pause_screen_off)
                case "$_v" in 0|1) CFG_PAUSE_SCREEN_OFF="$_v" ;; esac ;;
            pause_low_battery)
                case "$_v" in 0|1) CFG_PAUSE_LOW_BATTERY="$_v" ;; esac ;;
        esac
    done < "$SBOOST_CONFIG"
}

# echo profile for a package, or empty if not selected
sb_app_profile() {
    [ -f "$SBOOST_CONFIG" ] || return 0
    _pkg="$1"
    # package names are validated by the app; still, only allow safe chars
    case "$_pkg" in *[!a-zA-Z0-9_.]*) return 0 ;; esac
    grep -m1 "^app\\.$_pkg=" "$SBOOST_CONFIG" 2>/dev/null | cut -d= -f2
}

sb_write_default_config() {
    mkdir -p "$SBOOST_DATA" 2>/dev/null
    if [ ! -f "$SBOOST_CONFIG" ]; then
        cat > "$SBOOST_CONFIG" <<'EOF'
# SBoost AI config - edited by the SBoost AI app, safe to edit by hand
master_mode=smart
base_mode=balanced
pause_screen_off=1
pause_low_battery=1
app.ai.antigem=performance
EOF
        chmod 644 "$SBOOST_CONFIG" 2>/dev/null
    fi
}

# ---------------------------------------------------------------- state
# state.conf: current_profile / master_mode / guard / foreground / updated
sb_write_state() {
    # $1=current_profile $2=master_mode $3=guard $4=foreground
    mkdir -p "$SBOOST_DATA" 2>/dev/null
    {
        echo "current_profile=$1"
        echo "master_mode=$2"
        echo "guard=$3"
        echo "foreground=$4"
        echo "updated=$(date +%s 2>/dev/null || echo 0)"
    } > "$SBOOST_STATE.tmp" 2>/dev/null && mv -f "$SBOOST_STATE.tmp" "$SBOOST_STATE" 2>/dev/null
}

# ---------------------------------------------------------------- sysfs
# guarded write: node must exist and be writable; verify by reading back
sb_write_node() {
    _node="$1"; _val="$2"
    [ -f "$_node" ] && [ -w "$_node" ] || return 1
    echo "$_val" > "$_node" 2>/dev/null || return 1
    _now=$(cat "$_node" 2>/dev/null)
    [ "$_now" = "$_val" ]
}

sb_read_node() {
    [ -f "$1" ] && cat "$1" 2>/dev/null
}

# ---------------------------------------------------------------- thermal
# echo "batteryC socC" as integers (empty fields if unreadable)
sb_temps() {
    _batt=""
    _soc=""
    if [ -f /sys/class/power_supply/battery/temp ]; then
        _t=$(cat /sys/class/power_supply/battery/temp 2>/dev/null)
        case "$_t" in ''|*[!0-9-]*) ;; *)
            # battery temp is reported in tenths of a degree C
            if [ "$_t" -gt 200 ] || [ "$_t" -lt -200 ]; then
                _batt=$(( _t / 10 ))
            else
                _batt="$_t"
            fi ;;
        esac
    fi
    for _z in /sys/class/thermal/thermal_zone*; do
        [ -f "$_z/type" ] && [ -f "$_z/temp" ] || continue
        _type=$(cat "$_z/type" 2>/dev/null)
        case "$_type" in
            *cpu*|*CPU*|*soc*|*SOC*|*tsens*|*ap*|*AP*|*cluster*|*big*|*little*|*gold*|*silver*)
                _t=$(cat "$_z/temp" 2>/dev/null)
                case "$_t" in ''|*[!0-9-]*) continue ;; esac
                if [ "$_t" -gt 1000 ]; then _t=$(( _t / 1000 )); fi
                # sanity range for a phone SoC sensor
                if [ "$_t" -ge 0 ] && [ "$_t" -le 130 ]; then
                    if [ -z "$_soc" ] || [ "$_t" -gt "$_soc" ]; then _soc="$_t"; fi
                fi
                ;;
        esac
    done
    echo "$_batt $_soc"
}

# thermal guard state file keeps hysteresis across watcher restarts
# echoes 1 if guard should be ACTIVE (too hot), 0 otherwise
# trip: battery >=45C or SoC >=85C ; release: 5C below both trip points
sb_thermal_guard() {
    set -- $(sb_temps)
    _batt="$1"; _soc="$2"
    _hot=0
    [ -n "$_batt" ] && [ "$_batt" -ge 45 ] && _hot=1
    [ -n "$_soc" ] && [ "$_soc" -ge 85 ] && _hot=1
    _cool=1
    [ -n "$_batt" ] && [ "$_batt" -ge 40 ] && _cool=0
    [ -n "$_soc" ] && [ "$_soc" -ge 80 ] && _cool=0
    _flag="$SBOOST_DATA/.thermal_guard"
    if [ "$_hot" = "1" ]; then
        if [ ! -f "$_flag" ]; then
            touch "$_flag" 2>/dev/null
            sb_log "THERMAL GUARD ON (battery=${_batt:-?}C soc=${_soc:-?}C) - stepping down to Balanced"
        fi
        echo 1; return 0
    fi
    if [ -f "$_flag" ]; then
        if [ "$_cool" = "1" ]; then
            rm -f "$_flag" 2>/dev/null
            sb_log "THERMAL GUARD OFF (battery=${_batt:-?}C soc=${_soc:-?}C) - performance restored"
            echo 0; return 0
        fi
        echo 1; return 0
    fi
    echo 0
}

# ---------------------------------------------------------------- device
sb_battery_level() {
    _l=$(cat /sys/class/power_supply/battery/capacity 2>/dev/null)
    case "$_l" in ''|*[!0-9]*) echo 100 ;; *) echo "$_l" ;; esac
}

sb_battery_charging() {
    _s=$(cat /sys/class/power_supply/battery/status 2>/dev/null)
    case "$_s" in Charging|Full) echo 1 ;; *) echo 0 ;; esac
}

# 1 = screen on, 0 = screen off, empty = unknown
sb_screen_on() {
    _w=$(dumpsys power 2>/dev/null | grep -m1 'mWakefulness=' | cut -d= -f2)
    case "$_w" in
        Awake) echo 1 ;;
        Asleep|Dozing|Dreaming) echo 0 ;;
        *) echo "" ;;
    esac
}

# foreground package name, cheapest reliable method first
sb_foreground_pkg() {
    # 1) top-app cgroup -> pid -> cmdline (very cheap)
    for _cg in /dev/cpuctl/top-app/cgroup.procs \
               /sys/fs/cgroup/top-app/cgroup.procs \
               /dev/stune/top-app/cgroup.procs; do
        [ -f "$_cg" ] || continue
        _pid=$(head -n1 "$_cg" 2>/dev/null)
        case "$_pid" in ''|*[!0-9]*) continue ;; esac
        _cmd=$(tr '\0' ' ' < "/proc/$_pid/cmdline" 2>/dev/null | cut -d' ' -f1 | cut -d: -f1)
        case "$_cmd" in
            *.*) echo "$_cmd"; return 0 ;;
        esac
    done
    # 2) fallback: window manager focus (heavier, still fine every 2s)
    _f=$(dumpsys window windows 2>/dev/null | grep -m1 'mCurrentFocus' )
    _pkg=$(echo "$_f" | sed -n 's/.* \([a-zA-Z0-9_.]*\)\/.*/\1/p')
    [ -n "$_pkg" ] && echo "$_pkg"
}
