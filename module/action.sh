#!/system/bin/sh
# SBoost AI - KernelSU action button: cycle master mode
# smart -> always_performance -> balanced -> battery -> smart ...

MODDIR="${0%/*}"
. "$MODDIR/sboost/common.sh"

sb_load_config
case "$CFG_MASTER_MODE" in
    smart)              _next="always_performance" ;;
    always_performance) _next="balanced" ;;
    balanced)           _next="battery" ;;
    *)                  _next="smart" ;;
esac

mkdir -p "$SBOOST_DATA" 2>/dev/null
sb_write_default_config
if grep -q '^master_mode=' "$SBOOST_CONFIG" 2>/dev/null; then
    sed -i "s/^master_mode=.*/master_mode=$_next/" "$SBOOST_CONFIG"
else
    echo "master_mode=$_next" >> "$SBOOST_CONFIG"
fi

echo "SBoost AI master mode: $_next"
case "$_next" in
    smart)              echo "Selected apps get their profile automatically." ;;
    always_performance) echo "Performance locked on (thermal/battery guards active)." ;;
    balanced)           echo "Fixed Balanced profile." ;;
    battery)            echo "Fixed Battery profile." ;;
esac
sb_log "action button: master_mode -> $_next"
