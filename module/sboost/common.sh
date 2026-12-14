#!/system/bin/sh
# SBoost AI - shared library (sourced by all module scripts)
# Safety rules baked in everywhere:
#  - every sysfs/proc write is guarded (node must exist, value verified)
#  - thermal protection is NEVER touched or disabled
#  - performance governor is NEVER locked; schedutil stays in charge

SBOOST_VERSION="v0.3.9"
SBOOST_DATA="${SBOOST_DATA_OVERRIDE:-/data/adb/sboost}"
SBOOST_CONFIG="$SBOOST_DATA/config.conf"
SBOOST_STATE="$SBOOST_DATA/state.conf"
SBOOST_LOG="$SBOOST_DATA/sboost.log"
SBOOST_PID="$SBOOST_DATA/watcher.pid"
SBOOST_SAFE_MODE="$SBOOST_DATA/safe_mode"
SBOOST_BOOT_PENDING="$SBOOST_DATA/boot_pending"
SBOOST_BOOT_OK="$SBOOST_DATA/boot_ok"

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
#   zram_resize=0|1        (legacy OPT-IN, default 0 - see boot_tune.sh)
#   zram_size_gb=0|2|3|4|6 (v0.1.4 selector, 0=stock, next reboot)
#   bg_cleanup=0|1         (OPT-IN, default 0 - am kill-all on boost)
#   peak_refresh=0|1       (v0.1.4, default 1: lock display at peak Hz)
#   peak_refresh_hz=N      (max rate detected by app; watcher re-applies)
#   bg_alert=0|1           (v0.1.4, app-side background alert)
#   charge_boost=0|1       (v0.1.4, opt-in drain reduction while charging)
#   charge_priority=0|1    (v0.1.5, opt-in master toggle, default 0)
#   charge_bypass=0|1      (v0.1.6, opt-in, default 0: pause charging while plugged)
#   charge_limit=70|80|85|90|100 (v0.1.6, default 100 = no limit)
#   chargeapp.<pkg>=keep|low|block (per-app charging tier)
#   game_mode=0|1          (v0.1.7, default 1; no effect until games added)
#   game_heads_up=0|1      (v0.1.7, default 1: block heads-up in games)
#   game_overlay=0|1       (v0.1.7, default 1: auto-show overlay in games)
#   game.<pkg>=1           (Game Mode game list)
#   ram_boost_auto=0|1     (v0.1.9, default 0: periodic RAM Boost)
#   ram_boost_interval_min=5|10|15|30 (v0.1.9, default 10)
#   fps_lock=0|1           (v0.1.9, default 0: refresh+perf held)
#   fps_lock_hz=N          (v0.1.9, chosen refresh rate)
#   cpu_control=0|1        (v0.2.0, default 0: per-cluster freq/gov)
#   cpu_overclock=0|1      (v0.2.0, default 0: max lock at kernel max)
#   cpu.<policy>.min_khz/max_khz=N, cpu.<policy>.governor=name
#   app.<package.name>=performance|balanced
CFG_MASTER_MODE="smart"
CFG_BASE_MODE="balanced"
CFG_PAUSE_SCREEN_OFF="1"
CFG_PAUSE_LOW_BATTERY="1"
CFG_ZRAM_RESIZE="0"
CFG_ZRAM_SIZE_GB="0"
CFG_BG_CLEANUP="0"
CFG_PEAK_REFRESH="1"
CFG_PEAK_REFRESH_HZ="0"
CFG_BG_ALERT="1"
CFG_CHARGE_BOOST="0"
CFG_CHARGE_PRIORITY="0"
CFG_CHARGE_BYPASS="0"
CFG_CHARGE_LIMIT="100"
CFG_GAME_MODE="1"
CFG_GAME_HEADS_UP="1"
CFG_GAME_OVERLAY="1"
CFG_RAM_BOOST_AUTO="0"
CFG_RAM_BOOST_INTERVAL_MIN="10"
CFG_FPS_LOCK="0"
CFG_FPS_LOCK_HZ="0"
CFG_CPU_CONTROL="0"
CFG_CPU_OVERCLOCK="0"

sb_load_config() {
    CFG_MASTER_MODE="smart"
    CFG_BASE_MODE="balanced"
    CFG_PAUSE_SCREEN_OFF="1"
    CFG_PAUSE_LOW_BATTERY="1"
    CFG_ZRAM_RESIZE="0"
    CFG_ZRAM_SIZE_GB="0"
    CFG_BG_CLEANUP="0"
    CFG_PEAK_REFRESH="1"
    CFG_PEAK_REFRESH_HZ="0"
    CFG_BG_ALERT="1"
    CFG_CHARGE_BOOST="0"
    CFG_CHARGE_PRIORITY="0"
    CFG_CHARGE_BYPASS="0"
    CFG_CHARGE_LIMIT="100"
    CFG_GAME_MODE="1"
    CFG_GAME_HEADS_UP="1"
    CFG_GAME_OVERLAY="1"
    CFG_RAM_BOOST_AUTO="0"
    CFG_RAM_BOOST_INTERVAL_MIN="10"
    CFG_FPS_LOCK="0"
    CFG_FPS_LOCK_HZ="0"
    CFG_CPU_CONTROL="0"
    CFG_CPU_OVERCLOCK="0"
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
            zram_resize)
                case "$_v" in 0|1) CFG_ZRAM_RESIZE="$_v" ;; esac ;;
            bg_cleanup)
                case "$_v" in 0|1) CFG_BG_CLEANUP="$_v" ;; esac ;;
            zram_size_gb)
                case "$_v" in 0|2|3|4|6) CFG_ZRAM_SIZE_GB="$_v" ;; esac ;;
            peak_refresh)
                case "$_v" in 0|1) CFG_PEAK_REFRESH="$_v" ;; esac ;;
            peak_refresh_hz)
                case "$_v" in ''|*[!0-9]*) ;;
                    *) if [ "$_v" -ge 24 ] && [ "$_v" -le 360 ]; then
                           CFG_PEAK_REFRESH_HZ="$_v"
                       fi ;;
                esac ;;
            bg_alert)
                case "$_v" in 0|1) CFG_BG_ALERT="$_v" ;; esac ;;
            charge_boost)
                case "$_v" in 0|1) CFG_CHARGE_BOOST="$_v" ;; esac ;;
            charge_priority)
                case "$_v" in 0|1) CFG_CHARGE_PRIORITY="$_v" ;; esac ;;
            charge_bypass)
                case "$_v" in 0|1) CFG_CHARGE_BYPASS="$_v" ;; esac ;;
            charge_limit)
                case "$_v" in 70|80|85|90|100) CFG_CHARGE_LIMIT="$_v" ;; esac ;;
            game_mode)
                case "$_v" in 0|1) CFG_GAME_MODE="$_v" ;; esac ;;
            game_heads_up)
                case "$_v" in 0|1) CFG_GAME_HEADS_UP="$_v" ;; esac ;;
            game_overlay)
                case "$_v" in 0|1) CFG_GAME_OVERLAY="$_v" ;; esac ;;
            ram_boost_auto)
                case "$_v" in 0|1) CFG_RAM_BOOST_AUTO="$_v" ;; esac ;;
            ram_boost_interval_min)
                case "$_v" in 5|10|15|30)
                    CFG_RAM_BOOST_INTERVAL_MIN="$_v" ;; esac ;;
            fps_lock)
                case "$_v" in 0|1) CFG_FPS_LOCK="$_v" ;; esac ;;
            fps_lock_hz)
                case "$_v" in ''|*[!0-9]*) ;;
                    *) if [ "$_v" -ge 24 ] && [ "$_v" -le 360 ]; then
                           CFG_FPS_LOCK_HZ="$_v"
                       fi ;;
                esac ;;
            cpu_control)
                case "$_v" in 0|1) CFG_CPU_CONTROL="$_v" ;; esac ;;
            cpu_overclock)
                case "$_v" in 0|1) CFG_CPU_OVERCLOCK="$_v" ;; esac ;;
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
zram_resize=0
zram_size_gb=0
bg_cleanup=0
peak_refresh=1
peak_refresh_hz=0
bg_alert=1
charge_boost=0
charge_priority=0
charge_bypass=0
charge_limit=100
game_mode=1
game_heads_up=1
game_overlay=1
ram_boost_auto=0
ram_boost_interval_min=10
fps_lock=0
fps_lock_hz=0
cpu_control=0
cpu_overclock=0
app.ai.antigem=performance
EOF
        chmod 644 "$SBOOST_CONFIG" 2>/dev/null
    fi
}

# ---------------------------------------------------------------- state
# state.conf: current_profile / master_mode / guard / foreground / updated
sb_write_state() {
    # $1=current_profile $2=master_mode $3=guard $4=foreground
    # $5=game_active(0|1) $6=game_pkg (v0.1.7, optional)
    mkdir -p "$SBOOST_DATA" 2>/dev/null
    {
        echo "current_profile=$1"
        echo "master_mode=$2"
        echo "guard=$3"
        echo "foreground=$4"
        echo "game_active=${5:-0}"
        echo "game_pkg=${6:-}"
        if [ -f "$SBOOST_SAFE_MODE" ]; then echo "safe_mode=1"; else echo "safe_mode=0"; fi
        echo "updated=$(date +%s 2>/dev/null || echo 0)"
    } > "$SBOOST_STATE.tmp" 2>/dev/null && mv -f "$SBOOST_STATE.tmp" "$SBOOST_STATE" 2>/dev/null
}

# ---------------------------------------------------------------- sysfs
# guarded write: node must exist and be writable; verify by reading back
sb_write_node() {
    _node="$1"; _val="$2"
    [ -f "$_node" ] && [ -w "$_node" ] || return 1
    _cur=$(cat "$_node" 2>/dev/null)
    [ "$_cur" = "$_val" ] && return 0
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
SB_THERMAL_RESULT="0"
_SB_THERMAL_LAST=0
sb_thermal_guard() {
    # scanning every thermal_zone is not free; at most once per 15s
    _now=$(date +%s 2>/dev/null || echo 0)
    case "$_now" in ''|*[!0-9]*) _now=0 ;; esac
    if [ "$_SB_THERMAL_LAST" -gt 0 ] && [ $(( _now - _SB_THERMAL_LAST )) -lt 15 ]; then
        echo "$SB_THERMAL_RESULT"
        return 0
    fi
    _SB_THERMAL_LAST="$_now"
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
        SB_THERMAL_RESULT="1"; echo 1; return 0
    fi
    if [ -f "$_flag" ]; then
        if [ "$_cool" = "1" ]; then
            rm -f "$_flag" 2>/dev/null
            sb_log "THERMAL GUARD OFF (battery=${_batt:-?}C soc=${_soc:-?}C) - performance restored"
            SB_THERMAL_RESULT="0"; echo 0; return 0
        fi
        SB_THERMAL_RESULT="1"; echo 1; return 0
    fi
    SB_THERMAL_RESULT="0"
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
# Result in SB_SCREEN_RESULT (also echoed). dumpsys is expensive and can
# jank system_server, so it runs at most once per 10s; the cached value
# is returned in between. Call WITHOUT $(...) or the cache is lost in
# the subshell.
SB_SCREEN_RESULT=""
_SB_SCREEN_LAST=0
sb_screen_on() {
    _now=$(date +%s 2>/dev/null || echo 0)
    case "$_now" in ''|*[!0-9]*) _now=0 ;; esac
    if [ $(( _now - _SB_SCREEN_LAST )) -lt 10 ] && [ "$_SB_SCREEN_LAST" -gt 0 ]; then
        echo "$SB_SCREEN_RESULT"
        return 0
    fi
    _SB_SCREEN_LAST="$_now"
    _w=$(dumpsys power 2>/dev/null | grep -m1 'mWakefulness=' | cut -d= -f2)
    case "$_w" in
        Awake) SB_SCREEN_RESULT="1" ;;
        Asleep|Dozing|Dreaming) SB_SCREEN_RESULT="0" ;;
        *) SB_SCREEN_RESULT="" ;;
    esac
    echo "$SB_SCREEN_RESULT"
}

# foreground package name, cheapest reliable method first.
# Result in SB_FG_RESULT (also echoed). The dumpsys fallback is backed
# off to at most once per 10s with the last result cached - calling
# `dumpsys window windows` every poll was a prime jank suspect.
# Call WITHOUT $(...) or the cache is lost in the subshell.
SB_FG_RESULT=""
_SB_FG_CACHE=""
_SB_FG_LAST_DUMPSYS=0
# overridable for local tests
SB_TOPAPP_PROCS="${SB_TOPAPP_PROCS_OVERRIDE:-/dev/cpuctl/top-app/cgroup.procs /sys/fs/cgroup/top-app/cgroup.procs /dev/stune/top-app/cgroup.procs}"
sb_foreground_pkg() {
    SB_FG_RESULT=""
    # 1) top-app cgroup -> pid -> cmdline (very cheap)
    for _cg in $SB_TOPAPP_PROCS; do
        [ -f "$_cg" ] || continue
        _pid=$(head -n1 "$_cg" 2>/dev/null)
        case "$_pid" in ''|*[!0-9]*) continue ;; esac
        _cmd=$(tr '\0' ' ' < "/proc/$_pid/cmdline" 2>/dev/null | cut -d' ' -f1 | cut -d: -f1)
        case "$_cmd" in
            *.*) SB_FG_RESULT="$_cmd"; _SB_FG_CACHE="$_cmd"; echo "$SB_FG_RESULT"; return 0 ;;
        esac
    done
    # 2) fallback: window manager focus (heavy - max once per 10s)
    _now=$(date +%s 2>/dev/null || echo 0)
    case "$_now" in ''|*[!0-9]*) _now=0 ;; esac
    if [ "$_SB_FG_LAST_DUMPSYS" -gt 0 ] && [ $(( _now - _SB_FG_LAST_DUMPSYS )) -lt 10 ]; then
        SB_FG_RESULT="$_SB_FG_CACHE"
        echo "$SB_FG_RESULT"
        return 0
    fi
    _SB_FG_LAST_DUMPSYS="$_now"
    _f=$(dumpsys window windows 2>/dev/null | grep -m1 'mCurrentFocus' )
    _pkg=$(echo "$_f" | sed -n 's/.* \([a-zA-Z0-9_.]*\)\/.*/\1/p')
    _SB_FG_CACHE="$_pkg"
    SB_FG_RESULT="$_pkg"
    echo "$SB_FG_RESULT"
}

# ------------------------------------------------------------- safe mode
# Safe mode = forced Balanced + no heavy boot tunings. It turns ON when
# the previous boot never proved stable (boot_pending left behind with
# no boot_ok - e.g. the phone froze and was force-rebooted), or when the
# watcher crash-loops. It stays on until cleared in the app (or by
# deleting $SBOOST_SAFE_MODE) so a bad tuning can never loop forever.
sb_safe_mode_active() {
    [ -f "$SBOOST_SAFE_MODE" ]
}

# Called once per boot by service.sh after boot_completed.
# Returns 0 if safe mode is active for this boot.
sb_boot_safemode_check() {
    mkdir -p "$SBOOST_DATA" 2>/dev/null
    if [ -f "$SBOOST_BOOT_PENDING" ] && [ ! -f "$SBOOST_BOOT_OK" ]; then
        if [ ! -f "$SBOOST_SAFE_MODE" ]; then
            echo "previous boot never stabilised $(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)" > "$SBOOST_SAFE_MODE" 2>/dev/null
            sb_log "SAFE MODE ON: previous boot never reached stable state - forcing Balanced, heavy tunings off. Clear it in the SBoost AI app."
        fi
    fi
    rm -f "$SBOOST_BOOT_OK" 2>/dev/null
    touch "$SBOOST_BOOT_PENDING" 2>/dev/null
    sb_safe_mode_active
}

# Called by the watcher once it has run stably for a while.
sb_mark_boot_ok() {
    touch "$SBOOST_BOOT_OK" 2>/dev/null
    rm -f "$SBOOST_BOOT_PENDING" 2>/dev/null
}

# Record a watcher start; 5+ starts inside 10 minutes = crash loop ->
# safe mode. Called by watcher_ctl.sh on every start.
sb_record_watcher_start() {
    mkdir -p "$SBOOST_DATA" 2>/dev/null
    _f="$SBOOST_DATA/.watcher_starts"
    _now=$(date +%s 2>/dev/null || echo 0)
    case "$_now" in ''|*[!0-9]*) return 0 ;; esac
    _cut=$(( _now - 600 ))
    _kept=""
    _count=0
    if [ -f "$_f" ]; then
        while read -r _t; do
            case "$_t" in ''|*[!0-9]*) continue ;; esac
            if [ "$_t" -ge "$_cut" ]; then
                _kept="$_kept $_t"
                _count=$(( _count + 1 ))
            fi
        done < "$_f"
    fi
    _count=$(( _count + 1 ))
    # shellcheck disable=SC2086
    printf '%s\n' $_kept "$_now" > "$_f" 2>/dev/null
    if [ "$_count" -ge 5 ] && [ ! -f "$SBOOST_SAFE_MODE" ]; then
        echo "watcher crash loop $(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null)" > "$SBOOST_SAFE_MODE" 2>/dev/null
        sb_log "SAFE MODE ON: watcher started $_count times in 10 minutes (crash loop) - forcing Balanced. Clear it in the SBoost AI app."
    fi
}

# ------------------------------------------------------------- zram math
# Target disksize in bytes for a GB option, computed with awk (double
# precision, exact far beyond our range) - NEVER shell integer math:
# the v0.1.1 freeze log showed target=-541880320 from overflowing
# 32-bit arithmetic (ram_kb * 1024 * 75). Echoes empty on invalid input.
sb_zram_target_bytes() {
    case "$1" in 2|3|4|6) ;; *) return 0 ;; esac
    awk -v gb="$1" 'BEGIN { b = gb * 1024 * 1048576;
        if (b > 0 && b <= 17179869184) printf "%.0f", b }' 2>/dev/null
}

# bytes -> whole MB (division first, cannot overflow)
sb_bytes_to_mb() {
    case "$1" in ''|*[!0-9]*) echo 0; return 0 ;; esac
    awk -v b="$1" 'BEGIN { printf "%d", b / 1048576 }' 2>/dev/null
}

# ------------------------------------------------------- peak refresh
# Re-apply the peak refresh-rate lock if the ROM reset it. Cheap:
# one settings read; writes only on mismatch. Called by the watcher
# about once a minute.
sb_apply_peak_refresh() {
    _hz="$CFG_PEAK_REFRESH_HZ"
    if [ "$CFG_FPS_LOCK" = "1" ]; then
        case "$CFG_FPS_LOCK_HZ" in ''|0|*[!0-9]*) ;;
            *) _hz="$CFG_FPS_LOCK_HZ" ;;
        esac
    elif [ "$CFG_PEAK_REFRESH" != "1" ]; then
        return 0
    fi
    case "$_hz" in ''|0|*[!0-9]*) return 0 ;; esac
    _cur=$(settings get system peak_refresh_rate 2>/dev/null)
    case "$_cur" in
        "$_hz"|"$_hz".0|"$_hz".00) return 0 ;;
    esac
    settings put system peak_refresh_rate "$_hz.0" 2>/dev/null
    settings put system min_refresh_rate "$_hz.0" 2>/dev/null
    sb_log "peak_refresh: locked display at ${_hz}Hz (was ${_cur:-unset})"
}


# ------------------------------------------------- CPU control (v0.2.0)
# Per-cluster min/max frequency + governor from the kernel's own
# available lists ONLY, clamped to cpuinfo_min/max_freq. Overclock
# mode = max-performance lock at kernel maximum (a locked kernel
# cannot exceed stock max; never attempted). Thermal protection is
# never touched: battery >=45C or SoC >=85C auto-restores stock,
# re-applies when cool (battery <40C and SoC <80C). Safe mode too.
SB_CPU_THERMAL_OFF="0"
sb_cpu_cfg() { # $1=policy $2=field -> value or empty
    grep -m1 "^cpu\.$1\.$2=" "$SBOOST_CONFIG" 2>/dev/null | cut -d= -f2
}
sb_cpu_freq_ok() { # $1=policy dir $2=khz -> 1 if in available list
    case "$2" in ''|*[!0-9]*) echo 0; return 0 ;; esac
    for _f in $(cat "$1/scaling_available_frequencies" 2>/dev/null); do
        [ "$_f" = "$2" ] && { echo 1; return 0; }
    done
    echo 0
}
sb_cpu_gov_ok() { # $1=policy dir $2=governor
    case "$2" in ''|*[!a-zA-Z0-9_-]*) echo 0; return 0 ;; esac
    for _g in $(cat "$1/scaling_available_governors" 2>/dev/null); do
        [ "$_g" = "$2" ] && { echo 1; return 0; }
    done
    echo 0
}
sb_cpu_restore_stock() {
    for _p in /sys/devices/system/cpu/cpufreq/policy*; do
        [ -d "$_p" ] || continue
        _max=$(cat "$_p/cpuinfo_max_freq" 2>/dev/null)
        _min=$(cat "$_p/cpuinfo_min_freq" 2>/dev/null)
        case "$_max" in ''|*[!0-9]*) continue ;; esac
        case "$_min" in ''|*[!0-9]*) _min="$_max" ;; esac
        sb_write_node "$_p/scaling_max_freq" "$_max" >/dev/null
        sb_write_node "$_p/scaling_min_freq" "$_min" >/dev/null
        if [ "$(sb_cpu_gov_ok "$_p" schedutil)" = "1" ]; then
            sb_write_node "$_p/scaling_governor" "schedutil" >/dev/null
        fi
    done
}
sb_cpu_apply() {
    if [ "$CFG_CPU_CONTROL" != "1" ] && [ "$CFG_CPU_OVERCLOCK" != "1" ]; then
        return 0
    fi
    if sb_safe_mode_active; then
        if [ "$SB_CPU_THERMAL_OFF" != "1" ]; then
            sb_cpu_restore_stock
            SB_CPU_THERMAL_OFF="1"
            sb_log "cpu_control: safe mode - stock restored"
        fi
        return 0
    fi
    _temps=$(sb_temps); _batt=$(echo "$_temps" | cut -d' ' -f1)
    _soc=$(echo "$_temps" | cut -d' ' -f2)
    _hot=0
    case "$_batt" in ''|*[!0-9-]*) ;; *) [ "$_batt" -ge 45 ] && _hot=1 ;; esac
    case "$_soc" in ''|*[!0-9-]*) ;; *) [ "$_soc" -ge 85 ] && _hot=1 ;; esac
    if [ "$_hot" = "1" ]; then
        if [ "$SB_CPU_THERMAL_OFF" != "1" ]; then
            sb_cpu_restore_stock
            SB_CPU_THERMAL_OFF="1"
            sb_log "cpu_control: THERMAL battery=${_batt:-?}C soc=${_soc:-?}C - stock restored"
        fi
        return 0
    fi
    if [ "$SB_CPU_THERMAL_OFF" = "1" ]; then
        _cool=1
        case "$_batt" in ''|*[!0-9-]*) ;; *) [ "$_batt" -ge 40 ] && _cool=0 ;; esac
        case "$_soc" in ''|*[!0-9-]*) ;; *) [ "$_soc" -ge 80 ] && _cool=0 ;; esac
        [ "$_cool" = "1" ] || return 0
        SB_CPU_THERMAL_OFF="0"
        sb_log "cpu_control: cooled battery=${_batt:-?}C soc=${_soc:-?}C - re-applying"
    fi
    for _p in /sys/devices/system/cpu/cpufreq/policy*; do
        [ -d "$_p" ] || continue
        _name="${_p##*/}"
        _cmax=$(cat "$_p/cpuinfo_max_freq" 2>/dev/null)
        _cmin=$(cat "$_p/cpuinfo_min_freq" 2>/dev/null)
        case "$_cmax" in ''|*[!0-9]*) continue ;; esac
        case "$_cmin" in ''|*[!0-9]*) _cmin="$_cmax" ;; esac
        if [ "$CFG_CPU_OVERCLOCK" = "1" ]; then
            _wmin="$_cmax"; _wmax="$_cmax"
            if [ "$(sb_cpu_gov_ok "$_p" performance)" = "1" ]; then
                _wgov="performance"
            elif [ "$(sb_cpu_gov_ok "$_p" schedutil)" = "1" ]; then
                _wgov="schedutil"
            else _wgov=""; fi
        else
            _wmin=$(sb_cpu_cfg "$_name" min_khz)
            _wmax=$(sb_cpu_cfg "$_name" max_khz)
            _wgov=$(sb_cpu_cfg "$_name" governor)
            [ "$(sb_cpu_freq_ok "$_p" "$_wmin")" = "1" ] || _wmin="$_cmin"
            [ "$(sb_cpu_freq_ok "$_p" "$_wmax")" = "1" ] || _wmax="$_cmax"
            [ "$_wmin" -gt "$_cmax" ] && _wmin="$_cmax"
            [ "$_wmax" -gt "$_cmax" ] && _wmax="$_cmax"
            [ "$_wmin" -gt "$_wmax" ] && _wmin="$_wmax"
            [ "$(sb_cpu_gov_ok "$_p" "$_wgov")" = "1" ] || _wgov=""
        fi
        # widen first, then narrow: min<=max always holds
        sb_write_node "$_p/scaling_max_freq" "$_cmax" >/dev/null
        sb_write_node "$_p/scaling_min_freq" "$_wmin" >/dev/null
        sb_write_node "$_p/scaling_max_freq" "$_wmax" >/dev/null
        [ -n "$_wgov" ] && sb_write_node "$_p/scaling_governor" "$_wgov" >/dev/null
    done
    sb_log "cpu_control: applied overclock=$CFG_CPU_OVERCLOCK"
}

# ------------------------------------------------- RAM Boost (v0.1.9)
# Kill background apps (am kill-all never touches the foreground
# app) + drop page caches. Logs freed MB from MemAvailable delta.
sb_mem_available_kb() {
    awk '/^MemAvailable:/ {print $2}' /proc/meminfo 2>/dev/null
}

sb_ram_boost() {
    _before=$(sb_mem_available_kb)
    am kill-all >/dev/null 2>&1
    sync 2>/dev/null
    echo 3 > /proc/sys/vm/drop_caches 2>/dev/null
    _after=$(sb_mem_available_kb)
    case "$_before" in ''|*[!0-9]*) _before=0 ;; esac
    case "$_after" in ''|*[!0-9]*) _after=0 ;; esac
    _freed=$(( (_after - _before) / 1024 ))
    [ "$_freed" -lt 0 ] && _freed=0
    sb_log "ram_boost: ${1:-auto} freed~${_freed}MB"
    echo "$_freed"
}

# Pure decision: sb_ram_boost_due auto safe gaming socC battC
#   last_epoch now_epoch interval_min -> 1 (run) / 0 (skip)
sb_ram_boost_due() {
    [ "$1" = "1" ] || { echo 0; return 0; }
    [ "$2" = "1" ] && { echo 0; return 0; }
    [ "$3" = "1" ] && { echo 0; return 0; }
    case "$4" in ''|*[!0-9-]*) ;; *) [ "$4" -ge 75 ] && { echo 0; return 0; } ;; esac
    case "$5" in ''|*[!0-9-]*) ;; *) [ "$5" -ge 45 ] && { echo 0; return 0; } ;; esac
    _last="$6"; _now="$7"; _mins="$8"
    case "$_last" in ''|*[!0-9]*) _last=0 ;; esac
    case "$_now" in ''|*[!0-9]*) echo 0; return 0 ;; esac
    case "$_mins" in 5|10|15|30) ;; *) _mins=10 ;; esac
    if [ $(( _now - _last )) -ge $(( _mins * 60 )) ]; then
        echo 1
    else
        echo 0
    fi
}

# 1 if battery status is Charging (read-only; thermal charging
# controls and current limits are NEVER touched by SBoost)
sb_is_charging() {
    _s=$(cat /sys/class/power_supply/battery/status 2>/dev/null)
    [ "$_s" = "Charging" ] && echo 1 || echo 0
}

# ------------------------------------------------- charging priority
# Per-app tiers while charging (v0.1.5, opt-in master toggle):
#   keep  = untouched (default for unassigned apps)
#   low   = renice +10 while charging, restored on unplug
#   block = force-stopped while charging (kept stopped), allowed to
#           run again after unplug (never auto-launched)
# Never touches: foreground app, SBoost itself, system packages
# (only user-assigned packages from the app UI are ever listed).
sb_pkg_pids() {
    case "$1" in *[!a-zA-Z0-9_.]*) return 0 ;; esac
    for _d in /proc/[0-9]*; do
        _c=$(tr '\0' ' ' < "$_d/cmdline" 2>/dev/null | cut -d' ' -f1 | cut -d: -f1)
        [ "$_c" = "$1" ] && echo "${_d#/proc/}"
    done
}

sb_apply_charge_tiers() {
    [ "$CFG_CHARGE_PRIORITY" = "1" ] || return 0
    [ -f "$SBOOST_CONFIG" ] || return 0
    sb_foreground_pkg >/dev/null
    _fg="$SB_FG_RESULT"
    grep '^chargeapp\.' "$SBOOST_CONFIG" 2>/dev/null | while IFS='=' read -r _k _tier; do
        _pkg="${_k#chargeapp.}"
        case "$_pkg" in *[!a-zA-Z0-9_.]*|com.sifat.sboost) continue ;; esac
        [ "$_pkg" = "$_fg" ] && continue
        case "$_tier" in
            low)
                for _pid in $(sb_pkg_pids "$_pkg"); do
                    renice 10 "$_pid" >/dev/null 2>&1
                done
                ;;
            block)
                if [ -n "$(sb_pkg_pids "$_pkg")" ]; then
                    am force-stop "$_pkg" >/dev/null 2>&1
                    sb_log "charge_priority: blocked $_pkg while charging"
                fi
                ;;
        esac
    done
}

sb_restore_charge_tiers() {
    [ -f "$SBOOST_CONFIG" ] || return 0
    grep '^chargeapp\.' "$SBOOST_CONFIG" 2>/dev/null | while IFS='=' read -r _k _tier; do
        _pkg="${_k#chargeapp.}"
        case "$_pkg" in *[!a-zA-Z0-9_.]*|com.sifat.sboost) continue ;; esac
        if [ "$_tier" = "low" ]; then
            for _pid in $(sb_pkg_pids "$_pkg"); do
                renice 0 "$_pid" >/dev/null 2>&1
            done
        fi
        # block tier: simply allowed to run again, never auto-launched
    done
    sb_log "charge_priority: charger disconnected, tiers restored"
}

# ------------------------------------------- charging bypass / limit
# v0.1.6. True hardware bypass needs charging-IC support; what a module
# CAN do on kernels exposing a charge-control node is pause charging
# while plugged in (battery not cycled/heated during use) and/or stop
# at a charge limit. Thermal charging protection is never touched and
# charging current limits are never raised.
#
# Node kinds and stop/resume values:
#   suspend  (input_suspend)                stop=1  resume=0
#   enabled  (charging_enabled etc.)        stop=0  resume=1
#   limit    (charge_control_limit/threshold) stop=<pct> resume=100
# SAFETY: charging is force-resumed at every boot (service.sh, before
# anything else), on unplug, on toggle-off, below 20% battery, in safe
# mode, and when the watcher exits. It must never stay disabled.
SB_CHARGE_NODE=""
SB_CHARGE_KIND=""
SB_CHARGE_STOPPED="0"
SB_CHARGE_STATE="off"
_SB_CHARGE_DETECTED="0"
# overridable for local tests: space-separated path:kind entries
SB_CHARGE_CANDIDATES="${SB_CHARGE_CANDIDATES_OVERRIDE:-/sys/class/power_supply/battery/input_suspend:suspend /sys/class/power_supply/battery/charging_enabled:enabled /sys/class/power_supply/battery/battery_charging_enabled:enabled /sys/class/power_supply/usb/input_suspend:suspend /sys/class/power_supply/battery/charge_control_limit:limit /sys/class/power_supply/battery/charge_control_end_threshold:limit /sys/class/qcom-battery/input_suspend:suspend /sys/class/qcom-battery/charging_enabled:enabled}"

sb_charge_detect() {
    [ "$_SB_CHARGE_DETECTED" = "1" ] && return 0
    _SB_CHARGE_DETECTED="1"
    for _e in $SB_CHARGE_CANDIDATES; do
        _path="${_e%:*}"; _kind="${_e##*:}"
        if [ -f "$_path" ] && [ -w "$_path" ]; then
            SB_CHARGE_NODE="$_path"
            SB_CHARGE_KIND="$_kind"
            sb_log "charge_control: node=$_path kind=$_kind"
            return 0
        fi
    done
    SB_CHARGE_NODE=""; SB_CHARGE_KIND=""
    sb_log "charge_control: no writable charge-control node found (bypass/limit unsupported on this kernel)"
    return 1
}

# 1 = charger plugged in (any external power), 0 = on battery.
# NOTE: battery/status alone is not enough - with charging paused it
# reads "Not charging"/"Discharging" while still plugged in.
SB_PLUGGED_OVERRIDE="${SB_PLUGGED_OVERRIDE:-}"
sb_plugged_in() {
    if [ -n "$SB_PLUGGED_OVERRIDE" ]; then echo "$SB_PLUGGED_OVERRIDE"; return 0; fi
    for _ps in /sys/class/power_supply/*; do
        _type=$(cat "$_ps/type" 2>/dev/null)
        case "$_type" in
            USB|Mains|Wireless)
                _on=$(cat "$_ps/online" 2>/dev/null)
                [ "$_on" = "1" ] && { echo 1; return 0; }
                ;;
        esac
    done
    # fallback: battery status says charging/full
    _s=$(cat /sys/class/power_supply/battery/status 2>/dev/null)
    case "$_s" in Charging|Full) echo 1 ;; *) echo 0 ;; esac
}

# Pure decision: sb_charge_decide plugged bypass limit capacity stopped
# echoes stop|resume|hold. Unit-tested via tests/run_tests.sh.
sb_charge_decide() {
    _plugged="$1"; _bypass="$2"; _limit="$3"; _cap="$4"; _stopped="$5"
    [ "$_plugged" = "1" ] || { echo resume; return 0; }
    case "$_cap" in ''|*[!0-9]*) _cap=100 ;; esac
    # floor: never keep charging paused on a low battery
    [ "$_cap" -lt 20 ] && { echo resume; return 0; }
    # bypass takes precedence over the limit
    [ "$_bypass" = "1" ] && { echo stop; return 0; }
    case "$_limit" in 70|80|85|90)
        [ "$_cap" -ge "$_limit" ] && { echo stop; return 0; }
        [ "$_cap" -le $(( _limit - 5 )) ] && { echo resume; return 0; }
        echo hold; return 0 ;;
    esac
    echo resume
}

_sb_charge_write() {
    # $1 = stop|resume ; writes the node value for the detected kind
    [ -n "$SB_CHARGE_NODE" ] || return 1
    _cap=$(sb_battery_level)
    case "$SB_CHARGE_KIND" in
        suspend) [ "$1" = "stop" ] && _v=1 || _v=0 ;;
        enabled) [ "$1" = "stop" ] && _v=0 || _v=1 ;;
        limit)
            if [ "$1" = "stop" ]; then
                # bypass: hold at current level; limit: the limit itself
                if [ "$CFG_CHARGE_BYPASS" = "1" ]; then _v="$_cap"; else _v="$CFG_CHARGE_LIMIT"; fi
            else
                _v=100
            fi ;;
        *) return 1 ;;
    esac
    sb_write_node "$SB_CHARGE_NODE" "$_v"
}

sb_charge_write_state() {
    mkdir -p "$SBOOST_DATA" 2>/dev/null
    {
        echo "charge_state=$SB_CHARGE_STATE"
        echo "charge_node=$SB_CHARGE_NODE"
        echo "charge_kind=$SB_CHARGE_KIND"
        echo "updated=$(date +%s 2>/dev/null || echo 0)"
    } > "$SBOOST_DATA/charge_state.conf.tmp" 2>/dev/null && \
        mv -f "$SBOOST_DATA/charge_state.conf.tmp" "$SBOOST_DATA/charge_state.conf" 2>/dev/null
}

# Force charging back ON. Called at boot, on unplug, toggle-off,
# safe mode and watcher exit - charging must never stay disabled.
sb_charge_restore() {
    sb_charge_detect >/dev/null 2>&1
    if [ -n "$SB_CHARGE_NODE" ]; then
        if _sb_charge_write resume; then
            [ "$SB_CHARGE_STOPPED" = "1" ] && \
                sb_log "charge_control: charging resumed (${1:-restore})"
        else
            sb_log "charge_control: WARNING resume write failed on $SB_CHARGE_NODE"
        fi
    fi
    SB_CHARGE_STOPPED="0"
    SB_CHARGE_STATE="off"
    sb_charge_write_state
}

# Watcher entry point: enforce bypass/limit per config. Safe mode and
# unsupported kernels always leave charging enabled.
sb_charge_apply() {
    if sb_safe_mode_active; then
        [ "$SB_CHARGE_STOPPED" = "1" ] && sb_charge_restore "safe mode"
        return 0
    fi
    if [ "$CFG_CHARGE_BYPASS" != "1" ] && [ "$CFG_CHARGE_LIMIT" = "100" ]; then
        [ "$SB_CHARGE_STOPPED" = "1" ] && sb_charge_restore "feature off"
        SB_CHARGE_STATE="off"
        sb_charge_write_state
        return 0
    fi
    if ! sb_charge_detect; then
        SB_CHARGE_STATE="unsupported"
        sb_charge_write_state
        return 0
    fi
    _plugged=$(sb_plugged_in)
    _cap=$(sb_battery_level)
    _act=$(sb_charge_decide "$_plugged" "$CFG_CHARGE_BYPASS" \
        "$CFG_CHARGE_LIMIT" "$_cap" "$SB_CHARGE_STOPPED")
    case "$_act" in
        stop)
            if [ "$SB_CHARGE_STOPPED" != "1" ]; then
                if _sb_charge_write stop; then
                    SB_CHARGE_STOPPED="1"
                    if [ "$CFG_CHARGE_BYPASS" = "1" ]; then
                        sb_log "charge_control: BYPASS active - charging paused at ${_cap}% (node=$SB_CHARGE_NODE)"
                    else
                        sb_log "charge_control: charge limit ${CFG_CHARGE_LIMIT}% reached at ${_cap}% - charging paused"
                    fi
                else
                    sb_log "charge_control: WARNING stop write failed on $SB_CHARGE_NODE"
                fi
            fi
            ;;
        resume)
            if [ "$SB_CHARGE_STOPPED" = "1" ]; then
                _why="limit hysteresis"
                [ "$_plugged" != "1" ] && _why="unplugged"
                [ "$_cap" -lt 20 ] && _why="battery below 20%"
                sb_charge_restore "$_why"
            fi
            ;;
        hold) ;;
    esac
    if [ "$SB_CHARGE_STOPPED" = "1" ]; then
        [ "$CFG_CHARGE_BYPASS" = "1" ] && SB_CHARGE_STATE="bypass" || SB_CHARGE_STATE="limit"
    elif [ "$_plugged" = "1" ]; then
        SB_CHARGE_STATE="charging"
    else
        SB_CHARGE_STATE="off"
    fi
    sb_charge_write_state
}

# ------------------------------------------------------------- game mode
# v0.1.7 Game Turbo style: entering a listed game forces Performance
# + peak refresh, blocks heads-up notifications, auto-shows overlay.
# Everything is restored exactly on exit (previous heads-up value,
# previous refresh setting, overlay only if WE started it). Thermal
# guard still applies on top (watcher order). Safe mode disables it.
SB_GAME_ACTIVE="0"
SB_GAME_PKG=""
_SB_GAME_PREV_HEADSUP_FILE="$SBOOST_DATA/.game_prev_heads_up"
_SB_GAME_OVERLAY_STARTED_FILE="$SBOOST_DATA/.game_overlay_started"

sb_has_games() {
    [ -f "$SBOOST_CONFIG" ] && grep -q '^game\.' "$SBOOST_CONFIG" 2>/dev/null
}

sb_is_game() {
    [ -n "$1" ] || return 1
    case "$1" in *[!a-zA-Z0-9_.]*) return 1 ;; esac
    [ -f "$SBOOST_CONFIG" ] || return 1
    grep -q "^game\\.$1=1" "$SBOOST_CONFIG" 2>/dev/null
}

# Pure decision (mirror of GameMode.decide, unit-tested):
# sb_game_decide enabled safe fg_is_game active_pkg fg_pkg
sb_game_decide() {
    _en="$1"; _safe="$2"; _isgame="$3"; _active="$4"; _fg="$5"
    if [ "$_en" != "1" ] || [ "$_safe" = "1" ] || [ "$_isgame" != "1" ]; then
        [ -n "$_active" ] && { echo exit; return 0; }
        echo none; return 0
    fi
    [ -z "$_active" ] && { echo enter; return 0; }
    [ "$_active" = "$_fg" ] && { echo stay; return 0; }
    echo enter
}

sb_game_enter() {
    _pkg="$1"
    # switching games: restore first, then re-apply cleanly
    [ "$SB_GAME_ACTIVE" = "1" ] && sb_game_exit "switch game"
    SB_GAME_ACTIVE="1"
    SB_GAME_PKG="$_pkg"
    sb_log "game_mode: ON fg=$_pkg (peak performance, heads-up=$CFG_GAME_HEADS_UP overlay=$CFG_GAME_OVERLAY)"
    if [ "$CFG_GAME_HEADS_UP" = "1" ]; then
        _prev=$(settings get global heads_up_notifications_enabled 2>/dev/null)
        case "$_prev" in 0|1) echo "$_prev" > "$_SB_GAME_PREV_HEADSUP_FILE" ;;
            *) echo "null" > "$_SB_GAME_PREV_HEADSUP_FILE" ;; esac
        settings put global heads_up_notifications_enabled 0 2>/dev/null
        sb_log "game_mode: heads-up notifications blocked (was ${_prev:-null})"
    fi
    # force peak refresh while gaming even if the general lock is off
    case "$CFG_PEAK_REFRESH_HZ" in ''|0|*[!0-9]*) ;;
        *)
            settings put system peak_refresh_rate "$CFG_PEAK_REFRESH_HZ.0" 2>/dev/null
            settings put system min_refresh_rate "$CFG_PEAK_REFRESH_HZ.0" 2>/dev/null
            ;;
    esac
    if [ "$CFG_GAME_OVERLAY" = "1" ]; then
        if dumpsys activity services com.sifat.sboost 2>/dev/null | grep -q OverlayService; then
            rm -f "$_SB_GAME_OVERLAY_STARTED_FILE" 2>/dev/null
        else
            if am start-foreground-service -n com.sifat.sboost/.OverlayService >/dev/null 2>&1; then
                touch "$_SB_GAME_OVERLAY_STARTED_FILE" 2>/dev/null
                sb_log "game_mode: overlay auto-shown"
            else
                sb_log "game_mode: overlay auto-show failed (permission?)"
            fi
        fi
    fi
    # background cleanup only if the user opted in (bg_cleanup=1);
    # profile apply to Performance also honours that opt-in throttle
}

sb_game_exit() {
    [ "$SB_GAME_ACTIVE" = "1" ] || return 0
    _reason="${1:-exit}"
    sb_log "game_mode: OFF ($_reason) fg=$SB_GAME_PKG - restoring"
    # restore heads-up exactly as it was
    if [ -f "$_SB_GAME_PREV_HEADSUP_FILE" ]; then
        _prev=$(cat "$_SB_GAME_PREV_HEADSUP_FILE" 2>/dev/null)
        case "$_prev" in
            0|1) settings put global heads_up_notifications_enabled "$_prev" 2>/dev/null ;;
            *) settings delete global heads_up_notifications_enabled 2>/dev/null ;;
        esac
        rm -f "$_SB_GAME_PREV_HEADSUP_FILE" 2>/dev/null
        sb_log "game_mode: heads-up notifications restored (was ${_prev:-null})"
    fi
    # refresh: back to the user's general setting
    if [ "$CFG_PEAK_REFRESH" = "1" ]; then
        sb_apply_peak_refresh
    else
        settings delete system peak_refresh_rate 2>/dev/null
        settings delete system min_refresh_rate 2>/dev/null
    fi
    # overlay: stop only if Game Mode started it
    if [ -f "$_SB_GAME_OVERLAY_STARTED_FILE" ]; then
        am stopservice -n com.sifat.sboost/.OverlayService >/dev/null 2>&1
        rm -f "$_SB_GAME_OVERLAY_STARTED_FILE" 2>/dev/null
    fi
    SB_GAME_ACTIVE="0"
    SB_GAME_PKG=""
}

# Boot/uninstall safety: if a previous session died inside Game Mode
# (heads-up blocked), restore the saved value. Never leave the user's
# notifications silenced.
sb_game_restore_boot() {
    if [ -f "$_SB_GAME_PREV_HEADSUP_FILE" ]; then
        _prev=$(cat "$_SB_GAME_PREV_HEADSUP_FILE" 2>/dev/null)
        case "$_prev" in
            0|1) settings put global heads_up_notifications_enabled "$_prev" 2>/dev/null ;;
            *) settings delete global heads_up_notifications_enabled 2>/dev/null ;;
        esac
        rm -f "$_SB_GAME_PREV_HEADSUP_FILE" 2>/dev/null
        sb_log "game_mode: heads-up restored at boot (was ${_prev:-null})"
    fi
    rm -f "$_SB_GAME_OVERLAY_STARTED_FILE" 2>/dev/null
    SB_GAME_ACTIVE="0"; SB_GAME_PKG=""
}
