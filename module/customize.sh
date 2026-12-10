#!/system/bin/sh
# SBoost AI - installer
# Runs inside KernelSU/Magisk module installation.

ui_print " "
ui_print "  ===================================="
ui_print "        S B o o s t   A I   v0.1.1"
ui_print "     Smart performance for 4GB RAM"
ui_print "  ===================================="
ui_print " "
ui_print "  - Per-app boost: select apps, get"
ui_print "    Performance only where you want it"
ui_print "  - Always Performance mode with"
ui_print "    thermal + battery safety guards"
ui_print "  - ZRAM / LMKD / I-O boot tunings"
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
app.ai.antigem=performance
EOF
    ui_print "  Default config created (AntiGem pre-selected)."
else
    ui_print "  Existing config kept."
fi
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
