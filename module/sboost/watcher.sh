#!/system/bin/sh
# SBoost AI - per-app watcher daemon (root shell loop, battery-light)
#
# master_mode behaviour:
#   smart              -> selected foreground app gets its profile,
#                         anything else gets base_mode
#   always_performance -> Performance locked on; guards can pause it
#   balanced / battery -> fixed profile, watcher only watches config
#
# Guards (never disable hardware thermal protection):
#   thermal     -> battery >=45C or SoC >=85C steps down to Balanced
#                  until ~5C cooler (applies whenever Performance wanted)
#   screen_off  -> optional pause for always_performance (default on)
#   low_battery -> optional pause below 20% for always_performance

MODDIR="${0%/*}"
if [ -f "$MODDIR/common.sh" ]; then
    . "$MODDIR/common.sh"
    . "$MODDIR/profiles.sh"
elif [ -f "$MODDIR/sboost/common.sh" ]; then
    . "$MODDIR/sboost/common.sh"
    . "$MODDIR/sboost/profiles.sh"
fi

mkdir -p "$SBOOST_DATA" 2>/dev/null
echo $$ > "$SBOOST_PID" 2>/dev/null
sb_log "watcher: started (pid $$, $SBOOST_VERSION)"

# clean shutdown on TERM/INT so restart never leaves two watchers
trap 'sb_log "watcher: stopped"; rm -f "$SBOOST_PID" 2>/dev/null; exit 0' TERM INT

_applied=""
_cfg_mtime=""
_last_fg=""
_guard="none"

while true; do
    # ---- reload config only when it changed (cheap stat, no busy read)
    _mt=$(stat -c %Y "$SBOOST_CONFIG" 2>/dev/null || echo 0)
    if [ "$_mt" != "$_cfg_mtime" ]; then
        _cfg_mtime="$_mt"
        sb_load_config
        sb_log "watcher: config loaded master_mode=$CFG_MASTER_MODE base_mode=$CFG_BASE_MODE"
        _applied=""   # force re-apply after config change
    fi

    _desired=""
    _guard="none"
    _fg=""

    case "$CFG_MASTER_MODE" in
        always_performance)
            _desired="performance"
            if [ "$CFG_PAUSE_SCREEN_OFF" = "1" ]; then
                if [ "$(sb_screen_on)" = "0" ]; then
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
        *) # smart
            _fg=$(sb_foreground_pkg)
            if [ "$_fg" != "$_last_fg" ]; then
                _last_fg="$_fg"
                [ -n "$_fg" ] && sb_log "watcher: foreground=$_fg"
            fi
            _prof=""
            [ -n "$_fg" ] && _prof=$(sb_app_profile "$_fg")
            case "$_prof" in
                performance|balanced) _desired="$_prof" ;;
                *) _desired="$CFG_BASE_MODE" ;;
            esac
            ;;
    esac

    # ---- thermal guard overrides any Performance desire
    if [ "$_desired" = "performance" ]; then
        if [ "$(sb_thermal_guard)" = "1" ]; then
            _desired="balanced"
            _guard="thermal"
        fi
    fi

    # ---- apply only on change
    if [ "$_desired" != "$_applied" ]; then
        sb_log "watcher: mode=$CFG_MASTER_MODE fg=${_fg:-none} guard=$_guard -> $_desired"
        sb_apply_profile "$_desired"
        _applied="$_desired"
        sb_write_state "$_desired" "$CFG_MASTER_MODE" "$_guard" "$_fg"
    fi

    sleep 2
done
