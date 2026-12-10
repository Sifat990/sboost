#!/system/bin/sh
# SBoost AI - profile engine
# Usage: profiles.sh apply <performance|balanced|battery>
#        profiles.sh current
#
# Design notes:
#  - schedutil governor in ALL modes. The performance governor is never
#    locked (it cooks the phone and the kernel thermal control fights it).
#  - Frequencies are read from the device at runtime; nothing hardcoded.
#  - Every write is guarded; a missing node is skipped, never fatal.

MODDIR="${0%/*}"
# when called as sboost/profiles.sh, common.sh sits next to us;
# when sourced/called from module root, look one level down too
if [ -f "$MODDIR/common.sh" ]; then
    . "$MODDIR/common.sh"
elif [ -f "$MODDIR/sboost/common.sh" ]; then
    . "$MODDIR/sboost/common.sh"
fi

CPUFREQ_BASE="/sys/devices/system/cpu/cpufreq"

# pick the available frequency step closest to (but not above) a target
# $1=policy dir $2=target khz ; echoes chosen khz or empty
sb_pick_freq() {
    _avail=$(cat "$1/scaling_available_frequencies" 2>/dev/null)
    [ -n "$_avail" ] || return 0
    _best=""
    for _f in $_avail; do
        case "$_f" in ''|*[!0-9]*) continue ;; esac
        if [ "$_f" -le "$2" ]; then
            if [ -z "$_best" ] || [ "$_f" -gt "$_best" ]; then _best="$_f"; fi
        fi
    done
    # if every step is above target, use the lowest step
    if [ -z "$_best" ]; then
        for _f in $_avail; do
            case "$_f" in ''|*[!0-9]*) continue ;; esac
            if [ -z "$_best" ] || [ "$_f" -lt "$_best" ]; then _best="$_f"; fi
        done
    fi
    echo "$_best"
}

sb_set_governor() {
    # $1=policy dir ; only switch if schedutil is offered
    _avail=$(cat "$1/scaling_available_governors" 2>/dev/null)
    case " $_avail " in
        *" schedutil "*)
            sb_write_node "$1/scaling_governor" "schedutil" >/dev/null ;;
    esac
}

sb_apply_policy() {
    # $1=policy dir $2=profile
    _p="$1"; _profile="$2"
    _max=$(cat "$_p/cpuinfo_max_freq" 2>/dev/null)
    _min=$(cat "$_p/cpuinfo_min_freq" 2>/dev/null)
    case "$_max" in ''|*[!0-9]*) return 0 ;; esac
    case "$_min" in ''|*[!0-9]*) _min=300000 ;; esac

    sb_set_governor "$_p"

    case "$_profile" in
        performance)
            # fast ramp up, moderate floor (~40% of max), no ceiling
            sb_write_node "$_p/schedutil/up_rate_limit_us" "500" >/dev/null
            sb_write_node "$_p/schedutil/down_rate_limit_us" "20000" >/dev/null
            _floor=$(sb_pick_freq "$_p" $(( _max * 40 / 100 )))
            sb_write_node "$_p/scaling_max_freq" "$_max" >/dev/null
            case "$_floor" in ''|*[!0-9]*) _floor="" ;; esac
            if [ -n "$_floor" ] && [ "$_floor" -ge "$_min" ] && [ "$_floor" -le "$_max" ]; then
                sb_write_node "$_p/scaling_min_freq" "$_floor" >/dev/null
            fi
            ;;
        battery)
            # slow ramp up, stock floor, ceiling ~70% of max
            sb_write_node "$_p/schedutil/up_rate_limit_us" "4000" >/dev/null
            sb_write_node "$_p/schedutil/down_rate_limit_us" "1000" >/dev/null
            sb_write_node "$_p/scaling_min_freq" "$_min" >/dev/null
            _cap=$(sb_pick_freq "$_p" $(( _max * 70 / 100 )))
            case "$_cap" in ''|*[!0-9]*) _cap="" ;; esac
            if [ -n "$_cap" ] && [ "$_cap" -ge "$_min" ] && [ "$_cap" -le "$_max" ]; then
                sb_write_node "$_p/scaling_max_freq" "$_cap" >/dev/null
            fi
            ;;
        *) # balanced - stock-like
            sb_write_node "$_p/schedutil/up_rate_limit_us" "1000" >/dev/null
            sb_write_node "$_p/schedutil/down_rate_limit_us" "1000" >/dev/null
            sb_write_node "$_p/scaling_max_freq" "$_max" >/dev/null
            sb_write_node "$_p/scaling_min_freq" "$_min" >/dev/null
            ;;
    esac
}

sb_apply_uclamp() {
    # $1=profile ; top-app uclamp boost only in performance
    for _base in /dev/cpuctl /sys/fs/cgroup; do
        [ -d "$_base/top-app" ] || continue
        if [ "$1" = "performance" ]; then
            sb_write_node "$_base/top-app/cpu.uclamp.min" "50" >/dev/null
            sb_write_node "$_base/top-app/cpu.uclamp.latency_sensitive" "1" >/dev/null
        else
            sb_write_node "$_base/top-app/cpu.uclamp.min" "0" >/dev/null
            sb_write_node "$_base/top-app/cpu.uclamp.latency_sensitive" "0" >/dev/null
        fi
    done
}

sb_background_cleanup() {
    # OPT-IN ONLY since v0.1.2 (bg_cleanup=1, default off): kill-all
    # causes a relaunch storm on 4GB phones. Max once per 5 minutes,
    # and only when entering Performance (apply runs on change only).
    [ "$CFG_BG_CLEANUP" = "1" ] || return 0
    _stamp="$SBOOST_DATA/.last_cleanup"
    _now=$(date +%s 2>/dev/null || echo 0)
    _last=$(cat "$_stamp" 2>/dev/null || echo 0)
    case "$_last" in ''|*[!0-9]*) _last=0 ;; esac
    if [ $(( _now - _last )) -ge 300 ]; then
        echo "$_now" > "$_stamp" 2>/dev/null
        am kill-all >/dev/null 2>&1
        sb_log "background cleanup (am kill-all)"
    fi
}

sb_apply_profile() {
    sb_load_config
    _profile="$1"
    case "$_profile" in performance|balanced|battery) ;; *)
        sb_log "apply_profile: unknown profile '$_profile', ignoring"
        return 1 ;;
    esac

    for _p in "$CPUFREQ_BASE"/policy*; do
        [ -d "$_p" ] || continue
        sb_apply_policy "$_p" "$_profile"
    done
    sb_apply_uclamp "$_profile"

    case "$_profile" in
        performance)
            sb_background_cleanup
            ;;
        battery)
            # make sure doze is allowed to work; never force-idle
            dumpsys deviceidle enable >/dev/null 2>&1
            ;;
    esac

    echo "$_profile" > "$SBOOST_DATA/.current_profile" 2>/dev/null
    sb_log "profile applied: $_profile"
}

sb_current_profile() {
    _c=$(cat "$SBOOST_DATA/.current_profile" 2>/dev/null)
    case "$_c" in performance|balanced|battery) echo "$_c" ;; *) echo "balanced" ;; esac
}

# when executed directly (not sourced)
case "$0" in
    *profiles.sh)
        case "$1" in
            apply)   sb_apply_profile "$2" ;;
            current) sb_current_profile ;;
            *) echo "usage: profiles.sh apply <performance|balanced|battery> | current" ;;
        esac
        ;;
esac
