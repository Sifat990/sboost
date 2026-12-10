#!/system/bin/sh
# SBoost AI - installer
# Runs inside KernelSU/Magisk module installation.

ui_print " "
ui_print "  ===================================="
ui_print "        S B o o s t   A I   v0.1"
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

ui_print " "
ui_print "  Install the SBoost AI companion app"
ui_print "  (SBoostAI.apk) to select apps and"
ui_print "  switch modes. Reboot to activate."
ui_print " "
