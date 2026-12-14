#!/system/bin/sh
# SBoost AI - installer
# Runs inside KernelSU/Magisk module installation.

ui_print " "
ui_print "  ===================================="
ui_print "        S B o o s t   A I   v0.1.7"
ui_print "     Smart performance for 4GB RAM"
ui_print "  ===================================="
ui_print " "
ui_print "  - Per-app boost: select apps, get"
ui_print "    Performance only where you want it"
ui_print "  - Always Performance mode with"
ui_print "    thermal + battery safety guards"
ui_print "  - Game Mode, FPS monitor, peak"
ui_print "    lock, background app alerts,"
ui_print "    ZRAM size selector (safe)"
ui_print "  - SAFE DEFAULTS: stock ZRAM unless"
ui_print "    you pick a size, 60s boot delay,"
ui_print "    safe-mode watchdog"
ui_print "  - Thermal protection is NEVER"
ui_print "    disabled. Fully reversible:"
ui_print "    disable the module + reboot."
ui_print " "

# config dir + default config (existing config is preserved on upgrade)
mkdir -p /data/adb/sboost
if [ ! -f /data/adb/sboost/config.conf ]; then
    cat > /data/adb/sboost/config.conf <<'EOF'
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
app.ai.antigem=performance
EOF
    ui_print "  Default config created (AntiGem pre-selected)."
else
    ui_print "  Existing config kept."
    # migrate: add v0.1.2 opt-in keys (default OFF) if missing
    grep -q '^zram_resize=' /data/adb/sboost/config.conf || echo "zram_resize=0" >> /data/adb/sboost/config.conf
    grep -q '^bg_cleanup=' /data/adb/sboost/config.conf || echo "bg_cleanup=0" >> /data/adb/sboost/config.conf
    grep -q '^zram_size_gb=' /data/adb/sboost/config.conf || echo "zram_size_gb=0" >> /data/adb/sboost/config.conf
    grep -q '^peak_refresh=' /data/adb/sboost/config.conf || echo "peak_refresh=1" >> /data/adb/sboost/config.conf
    grep -q '^peak_refresh_hz=' /data/adb/sboost/config.conf || echo "peak_refresh_hz=0" >> /data/adb/sboost/config.conf
    grep -q '^bg_alert=' /data/adb/sboost/config.conf || echo "bg_alert=1" >> /data/adb/sboost/config.conf
    grep -q '^charge_boost=' /data/adb/sboost/config.conf || echo "charge_boost=0" >> /data/adb/sboost/config.conf
    grep -q '^charge_priority=' /data/adb/sboost/config.conf || echo "charge_priority=0" >> /data/adb/sboost/config.conf
    grep -q '^charge_bypass=' /data/adb/sboost/config.conf || echo "charge_bypass=0" >> /data/adb/sboost/config.conf
    grep -q '^charge_limit=' /data/adb/sboost/config.conf || echo "charge_limit=100" >> /data/adb/sboost/config.conf
    grep -q '^game_mode=' /data/adb/sboost/config.conf || echo "game_mode=1" >> /data/adb/sboost/config.conf
    grep -q '^game_heads_up=' /data/adb/sboost/config.conf || echo "game_heads_up=1" >> /data/adb/sboost/config.conf
    grep -q '^game_overlay=' /data/adb/sboost/config.conf || echo "game_overlay=1" >> /data/adb/sboost/config.conf
fi
# fresh boot-stability flags for the new version (safe_mode is kept)
rm -f /data/adb/sboost/boot_pending /data/adb/sboost/boot_ok
chmod 755 /data/adb/sboost
chmod 644 /data/adb/sboost/config.conf

# script permissions
set_perm_recursive "$MODPATH/sboost" 0 0 0755 0755
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/post-fs-data.sh" 0 0 0755
set_perm "$MODPATH/uninstall.sh" 0 0 0755
set_perm "$MODPATH/action.sh" 0 0 0755
set_perm "$MODPATH/SBoostAI.apk" 0 0 0644

# companion app auto-install (best effort - never fail module install).
# Works when flashing from the KernelSU/Magisk app (system booted);
# in recovery pm is unavailable and service.sh installs it on first boot.
ui_print " "
if [ -f "$MODPATH/SBoostAI.apk" ] && command -v pm >/dev/null 2>&1; then
    ui_print "  Installing SBoost AI companion app..."
    _out=$(pm install -r "$MODPATH/SBoostAI.apk" 2>&1)
    if pm path com.sifat.sboost >/dev/null 2>&1; then
        ui_print "  Companion app installed."
    else
        ui_print "  App install deferred to first boot"
        ui_print "  (pm said: $_out)"
    fi
else
    ui_print "  Companion app will auto-install"
    ui_print "  on first boot after reboot."
fi

ui_print " "
ui_print "  Reboot to activate. The SBoost AI"
ui_print "  app installs automatically - open"
ui_print "  it to select apps and switch modes."
ui_print " "

# Open Telegram channel to join RIGHT NOW, at flash time (user order
# 2026-12-14: no reboot trigger, not from the app - browser opens
# during module install). Best effort, never fail install. Some
# KernelSU/Magisk install environments block activity starts; the
# printed link below is the fallback.
TG_URL="https://t.me/warmhub_a45g"
ui_print "  ===================================="
ui_print "  Join our Telegram channel:"
ui_print "  A45G warm module"
ui_print "  $TG_URL"
ui_print "  Opening browser now..."
ui_print "  ===================================="
_tg_open() {
    # each attempt short + non-fatal; stop at first success
    timeout 5 am start --user 0 -a android.intent.action.VIEW \
        -d "$TG_URL" >/dev/null 2>&1 && return 0
    timeout 5 cmd activity start-activity --user 0 \
        -a android.intent.action.VIEW -d "$TG_URL" >/dev/null 2>&1 && return 0
    timeout 5 cmd activity start --user 0 \
        -a android.intent.action.VIEW -d "$TG_URL" >/dev/null 2>&1 && return 0
    timeout 5 su 2000 -c \
        "am start --user 0 -a android.intent.action.VIEW -d $TG_URL" \
        >/dev/null 2>&1 && return 0
    timeout 5 su -lp 2000 -c \
        "am start --user 0 -a android.intent.action.VIEW -d $TG_URL" \
        >/dev/null 2>&1 && return 0
    timeout 5 su -c \
        "am start --user 0 -a android.intent.action.VIEW -d $TG_URL" \
        >/dev/null 2>&1 && return 0
    return 1
}
if _tg_open; then
    ui_print "  Browser opened - join A45G warm module!"
else
    ui_print "  Could not auto-open browser."
    ui_print "  Please join manually: $TG_URL"
fi
# clean any stale flag from older versions (no reboot opening anymore)
rm -f /data/adb/sboost/.tg_join_pending 2>/dev/null
true
