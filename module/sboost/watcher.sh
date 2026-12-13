#!/system/bin/sh
# SBoost AI - per-app watcher daemon (root shell loop, battery-light)
#
# master_mode behaviour:
#   smart              -> selected foreground app gets its profile,
#                         anything else gets base_mode
#   always_performance -> Performance locked on; guards can pause it
#   balanced / battery -> fixed profile, watcher only watches config
#   safe mode (file)   -> Balanced forced, whatever the config says
#
# v0.1.2 safety: 3s poll, daemon niced to +10, dumpsys calls backed off
# and cached in common.sh (called without $(...) so caches persist),
# thermal scan throttled. The watcher must never be a load source.

MODDIR="${0%/*}"
if [ -f "$MODDIR/common.sh" ]; then
    . "$MODDIR/common.sh"
    . "$MODDIR/profiles.sh"
elif [ -f "$MODDIR/sboost/common.sh" ]; then
    . "$MODDIR/sboost/common.sh"
    . "$MODDIR/sboost/profiles.sh"
fi

# be a good citizen: lowest scheduling priority we can ask for politely
command -v renice >/dev/null 2>&1 && renice 10 $$ >/dev/null 2>&1

mkdir -p "$SBOOST_DATA" 2>/dev/null
echo $$ > "$SBOOST_PID" 2>/dev/null
sb_log "watcher: started (pid $$, $SBOOST_VERSION)"

# on exit, charging must be handed back enabled (bypass/limit safety)
trap 'sb_cpu_restore_stock; sb_game_exit "watcher exit"; sb_charge_restore "watcher exit"; sb_log "watcher: stopped"; rm -f "$SBOOST_PID" 2>/dev/null; exit 0' TERM INT

_applied=""
_cfg_mtime=""
_last_fg=""
_guard="none"
_loops=0
_boot_ok_marked=0
_was_charging=0
_last_ram_boost=0
_state_fg="__init__"

while true; do
    _loops=$(( _loops + 1 ))
    # ~60s of stable running (20 x 3s) proves this boot is healthy;
    # service.sh uses the absence of this flag to trip safe mode.
    if [ "$_boot_ok_marked" = "0" ] && [ "$_loops" -ge 20 ]; then
        sb_mark_boot_ok
        _boot_ok_marked=1
        sb_log "watcher: boot marked stable (boot_ok)"
    fi

    _mt=$(stat -c %Y "$SBOOST_CONFIG" 2>/dev/null || echo 0)
    if [ "$_mt" != "$_cfg_mtime" ]; then
        _cfg_mtime="$_mt"
        sb_load_config
        sb_log "watcher: config loaded master_mode=$CFG_MASTER_MODE base_mode=$CFG_BASE_MODE zram_size_gb=$CFG_ZRAM_SIZE_GB bg_cleanup=$CFG_BG_CLEANUP peak_refresh=$CFG_PEAK_REFRESH/${CFG_PEAK_REFRESH_HZ}Hz game_mode=$CFG_GAME_MODE"
        _applied=""
        # config changed: enforce bypass/limit immediately (toggle
        # off must resume charging without waiting for the cycle)
        sb_charge_apply
        sb_cpu_apply
    fi

    _desired=""
    _guard="none"
    _fg=""
    _game_action="none"
    _safe=0
    sb_safe_mode_active && _safe=1
    # foreground is needed for Smart mode AND Game Mode (v0.1.7).
    # Previously Always Performance never recorded it, which broke
    # the app FPS meter (queries targeted nothing).
    if [ "$CFG_MASTER_MODE" = "smart" ] || { [ "$CFG_GAME_MODE" = "1" ] && sb_has_games; }; then
        sb_foreground_pkg >/dev/null
        _fg="$SB_FG_RESULT"
        if [ "$_fg" != "$_last_fg" ]; then
            _last_fg="$_fg"
            [ -n "$_fg" ] && sb_log "watcher: foreground=$_fg"
        fi
    fi
    _is_game=0
    [ -n "$_fg" ] && sb_is_game "$_fg" && _is_game=1
    _game_action=$(sb_game_decide "$CFG_GAME_MODE" "$_safe" "$_is_game" "$SB_GAME_PKG" "$_fg")
    case "$_game_action" in
        enter) sb_game_enter "$_fg" ;;
        exit)  sb_game_exit "left game" ;;
    esac

    if sb_safe_mode_active; then
        _desired="balanced"
        _guard="safe_mode"
    else
        case "$CFG_MASTER_MODE" in
            always_performance)
                _desired="performance"
                if [ "$CFG_PAUSE_SCREEN_OFF" = "1" ]; then
                    sb_screen_on >/dev/null
                    if [ "$SB_SCREEN_RESULT" = "0" ]; then
                        _desired="balanced"; _guard="screen_off"
                    fi
                fi
                if [ "$_desired" = "performance" ] && [ "$CFG_PAUSE_LOW_BATTERY" = "1" ]; then
                    _lvl=$(sb_battery_level)
                    if [ "$_lvl" -lt 20 ] && [ "$(sb_battery_charging)" = "0" ]; then
                        _desired="balanced"; _guard="low_battery"
                    fi
                fi
                ;;
            balanced) _desired="balanced" ;;
            battery)  _desired="battery" ;;
            *) # smart (foreground already detected above)
                _prof=""
                [ -n "$_fg" ] && _prof=$(sb_app_profile "$_fg")
                case "$_prof" in
                    performance|balanced) _desired="$_prof" ;;
                    *) _desired="$CFG_BASE_MODE" ;;
                esac
                ;;
        esac

        # charging boost (opt-in): while charging, cut background
        # drain with the Battery profile so more charger power goes
        # into the battery. Drain reduction only - charging current
        # limits and thermal charging protection are never touched.
        if [ "$CFG_CHARGE_BOOST" = "1" ] && [ "$(sb_is_charging)" = "1" ]; then
            _desired="battery"
            _guard="charging_boost"
        fi

        # FPS Lock (v0.1.9): hold Performance + chosen refresh
        # rate to stabilise FPS (thermal guard below still wins)
        if [ "$CFG_FPS_LOCK" = "1" ]; then
            _desired="performance"
            _guard="fps_lock"
        fi

        # Game Mode: peak performance while in a listed game
        # (thermal guard below can still step it down when hot)
        if [ "$SB_GAME_ACTIVE" = "1" ]; then
            _desired="performance"
            _guard="game_mode"
        fi

        if [ "$_desired" = "performance" ]; then
            sb_thermal_guard >/dev/null
            if [ "$SB_THERMAL_RESULT" = "1" ]; then
                _desired="balanced"
                _guard="thermal"
            fi
        fi
    fi

    if [ "$_desired" != "$_applied" ] || [ "$_game_action" = "enter" ] || [ "$_game_action" = "exit" ]; then
        sb_log "watcher: mode=$CFG_MASTER_MODE fg=${_fg:-none} guard=$_guard -> $_desired"
        sb_apply_profile "$_desired"
        sb_cpu_apply
        _applied="$_desired"
        _state_fg="$_fg"
        sb_write_state "$_desired" "$CFG_MASTER_MODE" "$_guard" "$_fg" "$SB_GAME_ACTIVE" "$SB_GAME_PKG"
    elif [ "$_fg" != "$_state_fg" ]; then
        # foreground changed, profile same: keep state.conf fresh so
        # the app FPS meter targets the real foreground app
        _state_fg="$_fg"
        sb_write_state "$_desired" "$CFG_MASTER_MODE" "$_guard" "$_fg" "$SB_GAME_ACTIVE" "$SB_GAME_PKG"
    fi

    # charging priority tiers: apply while charging (checked every
    # ~30s so blocked apps stay stopped), restore on unplug
    if [ $(( _loops % 10 )) -eq 0 ] && ! sb_safe_mode_active; then
        _charging=$(sb_is_charging)
        if [ "$_charging" = "1" ]; then
            sb_apply_charge_tiers
            _was_charging=1
        elif [ "$_was_charging" = "1" ]; then
            sb_restore_charge_tiers
            _was_charging=0
_state_fg="__init__"
        fi
    fi

    # charging bypass / charge limit: enforce every ~15s (plug and
    # unplug are caught here; config changes apply instantly above)
    if [ $(( _loops % 5 )) -eq 0 ]; then
        sb_charge_apply
    fi

    # automatic RAM Boost (v0.1.9, opt-in): periodic, skipped
    # while gaming, in safe mode, or when hot
    if [ "$CFG_RAM_BOOST_AUTO" = "1" ]; then
        _now=$(date +%s 2>/dev/null || echo 0)
        _temps=$(sb_temps)
        _batt_c=$(echo "$_temps" | cut -d' ' -f1)
        _soc_c=$(echo "$_temps" | cut -d' ' -f2)
        _safe_now=0
        sb_safe_mode_active && _safe_now=1
        if [ "$(sb_ram_boost_due "$CFG_RAM_BOOST_AUTO" "$_safe_now" \
                "$SB_GAME_ACTIVE" "$_soc_c" "$_batt_c" \
                "$_last_ram_boost" "$_now" \
                "$CFG_RAM_BOOST_INTERVAL_MIN")" = "1" ]; then
            _last_ram_boost="$_now"
            sb_ram_boost auto >/dev/null
        fi
    fi

    # CPU control: re-apply + thermal guard about every 15s
    if [ $(( _loops % 5 )) -eq 0 ]; then
        sb_cpu_apply
    fi

    # peak refresh-rate lock: re-apply about once a minute in case
    # the ROM reset it (cheap settings read, writes only on mismatch)
    if [ $(( _loops % 20 )) -eq 0 ] && ! sb_safe_mode_active; then
        sb_apply_peak_refresh
    fi

    sleep 3
done
