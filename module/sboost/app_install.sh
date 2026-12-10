#!/system/bin/sh
# SBoost AI - companion app auto-install / auto-update (run from service.sh)
#
# The module zip bundles SBoostAI.apk at the module root. On every boot
# (after boot_completed) this script makes sure the companion app is
# installed and at least as new as the bundled copy:
#   - app missing            -> install it
#   - app older than bundled -> update it (pm install -r)
#   - app current or newer   -> do nothing
# Failed attempts are capped at 3 per module version (tracked in
# /data/adb/sboost/app_install.conf) so a broken install can never loop
# on every boot. A newer module version resets the counter.
# This script must NEVER block or fail boot: every path exits 0.

MODDIR="${SBOOST_MODDIR:-${0%/*}/..}"
PKG="com.sifat.sboost"
APK="$MODDIR/SBoostAI.apk"
DATA="${SBOOST_DATA_OVERRIDE:-/data/adb/sboost}"
FLAG="$DATA/app_install.conf"
LOG="$DATA/sboost.log"
MAX_ATTEMPTS=3

log() {
    mkdir -p "$DATA" 2>/dev/null
    echo "$(date '+%Y-%m-%d %H:%M:%S' 2>/dev/null) app_install: $*" >> "$LOG" 2>/dev/null
}

# numeric-only sanitizer: echoes the number or empty
num() {
    case "$1" in ''|*[!0-9]*) echo "" ;; *) echo "$1" ;; esac
}

# bundled versionCode = module versionCode (kept in sync by design)
BUNDLED_VC=""
if [ -f "$MODDIR/module.prop" ]; then
    BUNDLED_VC=$(num "$(grep -m1 '^versionCode=' "$MODDIR/module.prop" 2>/dev/null | cut -d= -f2)")
fi
[ -n "$BUNDLED_VC" ] || BUNDLED_VC=0

if [ ! -f "$APK" ]; then
    log "bundled APK not found at $APK - skipping"
    exit 0
fi
if ! command -v pm >/dev/null 2>&1; then
    log "pm not available - skipping"
    exit 0
fi

# read flag file: attempts / done_version
ATTEMPTS=0
DONE_VERSION=""
if [ -f "$FLAG" ]; then
    while IFS='=' read -r _k _v; do
        case "$_k" in
            attempts) ATTEMPTS=$(num "$_v"); [ -n "$ATTEMPTS" ] || ATTEMPTS=0 ;;
            done_version) DONE_VERSION=$(num "$_v") ;;
        esac
    done < "$FLAG"
fi
# a newer module version gets a fresh set of attempts
if [ -n "$DONE_VERSION" ] && [ "$BUNDLED_VC" -gt "$DONE_VERSION" ]; then
    ATTEMPTS=0
fi

write_flag() {
    mkdir -p "$DATA" 2>/dev/null
    {
        echo "attempts=$ATTEMPTS"
        echo "done_version=$DONE_VERSION"
    } > "$FLAG.tmp" 2>/dev/null && mv -f "$FLAG.tmp" "$FLAG" 2>/dev/null
}

# installed versionCode (empty if the app is not installed)
INSTALLED_VC=""
if pm path "$PKG" >/dev/null 2>&1; then
    INSTALLED_VC=$(num "$(dumpsys package "$PKG" 2>/dev/null \
        | grep -m1 'versionCode=' \
        | sed -n 's/.*versionCode=\([0-9][0-9]*\).*/\1/p')")
    # installed but version unreadable: treat as current, never reinstall blind
    [ -n "$INSTALLED_VC" ] || INSTALLED_VC="$BUNDLED_VC"
fi

if [ -n "$INSTALLED_VC" ] && [ "$INSTALLED_VC" -ge "$BUNDLED_VC" ]; then
    if [ "$DONE_VERSION" != "$BUNDLED_VC" ] || [ "$ATTEMPTS" != "0" ]; then
        DONE_VERSION="$BUNDLED_VC"
        ATTEMPTS=0
        write_flag
    fi
    log "companion app up to date (installed v$INSTALLED_VC, bundled v$BUNDLED_VC)"
    exit 0
fi

if [ "$DONE_VERSION" = "$BUNDLED_VC" ] && [ "$ATTEMPTS" -ge "$MAX_ATTEMPTS" ]; then
    log "giving up after $ATTEMPTS failed attempts for module v$BUNDLED_VC (install SBoostAI.apk manually)"
    exit 0
fi

if [ -n "$INSTALLED_VC" ]; then
    log "updating companion app v$INSTALLED_VC -> v$BUNDLED_VC (attempt $(( ATTEMPTS + 1 ))/$MAX_ATTEMPTS)"
else
    log "installing companion app v$BUNDLED_VC (attempt $(( ATTEMPTS + 1 ))/$MAX_ATTEMPTS)"
fi

OUT=$(pm install -r "$APK" 2>&1)
RC=$?
ATTEMPTS=$(( ATTEMPTS + 1 ))
DONE_VERSION="$BUNDLED_VC"

if [ "$RC" = "0" ] && pm path "$PKG" >/dev/null 2>&1; then
    ATTEMPTS=0
    write_flag
    log "companion app install OK: $OUT"
else
    write_flag
    log "companion app install FAILED (rc=$RC): $OUT"
fi
exit 0
