#!/bin/bash
# Unit tests for pure-Java helpers + shell zram math. No Android needed.
set -e
cd "$(dirname "$0")/.."
export PATH="$HOME/workspace/tools/jdk17/bin:$PATH"
OUT=$(mktemp -d); trap 'rm -rf "$OUT"' EXIT
# SBoostConfig uses android.util.Base64 only in saveBlocking; stub it:
mkdir -p "$OUT/stub/android/util"
cat > "$OUT/stub/android/util/Base64.java" <<'JAVA'
package android.util;
public class Base64 {
    public static final int NO_WRAP = 2;
    public static String encodeToString(byte[] in, int flags) {
        return java.util.Base64.getEncoder().encodeToString(in);
    }
}
JAVA
mkdir -p "$OUT/stub/com/sifat/sboost"
cat > "$OUT/stub/com/sifat/sboost/RomCatalog.java" <<'JAVA'
package com.sifat.sboost;
public final class RomCatalog {
    public static final String TARGET_DEVICE = "warm";
    static String safeFileName(String n) {
        if (n == null || n.contains("/") || n.contains("..")
                || n.contains("'") || n.contains(" ")) return "";
        return n;
    }
}
JAVA
javac -encoding UTF-8 -d "$OUT" "$OUT/stub/android/util/Base64.java" \
  "$OUT/stub/com/sifat/sboost/RomCatalog.java" \
  app/src/com/sifat/sboost/Flasher.java \
  app/src/com/sifat/sboost/RootShell.java \
  app/src/com/sifat/sboost/SBoostConfig.java \
  app/src/com/sifat/sboost/ZramMath.java \
  app/src/com/sifat/sboost/FpsMeter.java \
  app/src/com/sifat/sboost/DisplayModes.java \
  app/src/com/sifat/sboost/ProcList.java \
  app/src/com/sifat/sboost/ChargeMath.java \
  app/src/com/sifat/sboost/ChargeControl.java \
  app/src/com/sifat/sboost/DeviceInfo.java \
  app/src/com/sifat/sboost/StorageVolumes.java \
  app/src/com/sifat/sboost/GameMode.java \
  app/src/com/sifat/sboost/RomInfo.java \
  app/src/com/sifat/sboost/SystemApps.java \
  app/src/com/sifat/sboost/CpuControl.java \
  app/src/com/sifat/sboost/Announcements.java \
  tests/TestMain.java
java -cp "$OUT" TestMain

echo "--- shell zram math ---"
SBOOST_DATA_OVERRIDE="$OUT" sh -c '
. ./module/sboost/common.sh
fail=0
chk() { if [ "$2" = "$3" ]; then echo "ok $1"; else echo "FAIL $1: got=$2 want=$3"; fail=1; fi; }
chk "3GB bytes" "$(sb_zram_target_bytes 3)" "3221225472"
chk "6GB bytes" "$(sb_zram_target_bytes 6)" "6442450944"
chk "2GB bytes" "$(sb_zram_target_bytes 2)" "2147483648"
chk "0 invalid" "$(sb_zram_target_bytes 0)" ""
chk "5 invalid" "$(sb_zram_target_bytes 5)" ""
chk "neg invalid" "$(sb_zram_target_bytes -3)" ""
chk "bytes->mb 3GB" "$(sb_bytes_to_mb 3221225472)" "3072"
chk "bytes->mb junk" "$(sb_bytes_to_mb abc)" "0"
# config parse of new keys
mkdir -p "$SBOOST_DATA"
printf "zram_size_gb=4\npeak_refresh=0\npeak_refresh_hz=120\ncharge_boost=1\n" > "$SBOOST_CONFIG"
sb_load_config
chk "cfg zram gb" "$CFG_ZRAM_SIZE_GB" "4"
chk "cfg peak off" "$CFG_PEAK_REFRESH" "0"
chk "cfg peak hz" "$CFG_PEAK_REFRESH_HZ" "120"
chk "cfg charge boost" "$CFG_CHARGE_BOOST" "1"
printf "zram_size_gb=99\npeak_refresh_hz=9999\n" > "$SBOOST_CONFIG"
sb_load_config
chk "cfg bad zram" "$CFG_ZRAM_SIZE_GB" "0"
chk "cfg bad hz" "$CFG_PEAK_REFRESH_HZ" "0"
chk "cfg peak default on" "$CFG_PEAK_REFRESH" "1"
# ---- charging bypass/limit state machine (shell mirror) ----
chk "decide unplug" "$(sb_charge_decide 0 1 80 90 1)" "resume"
chk "decide bypass" "$(sb_charge_decide 1 1 100 55 0)" "stop"
chk "decide floor" "$(sb_charge_decide 1 1 100 19 1)" "resume"
chk "decide limit stop" "$(sb_charge_decide 1 0 80 80 0)" "stop"
chk "decide limit hold" "$(sb_charge_decide 1 0 80 77 1)" "hold"
chk "decide limit resume" "$(sb_charge_decide 1 0 80 75 1)" "resume"
chk "decide limit off" "$(sb_charge_decide 1 0 100 99 0)" "resume"
printf "charge_bypass=1\ncharge_limit=85\n" > "$SBOOST_CONFIG"
sb_load_config
chk "cfg bypass" "$CFG_CHARGE_BYPASS" "1"
chk "cfg limit" "$CFG_CHARGE_LIMIT" "85"
printf "charge_limit=75\n" > "$SBOOST_CONFIG"
sb_load_config
chk "cfg bad limit" "$CFG_CHARGE_LIMIT" "100"
chk "cfg bypass default" "$CFG_CHARGE_BYPASS" "0"
# node detection + stop/resume writes against a fake node
mkdir -p "$OUT/fakeps"
echo 0 > "$OUT/fakeps/input_suspend"
SB_CHARGE_CANDIDATES="$OUT/fakeps/input_suspend:suspend"
_SB_CHARGE_DETECTED=0; SB_CHARGE_NODE=""; SB_CHARGE_KIND=""
sb_charge_detect
chk "node detected" "$SB_CHARGE_NODE" "$OUT/fakeps/input_suspend"
chk "node kind" "$SB_CHARGE_KIND" "suspend"
CFG_CHARGE_BYPASS=1; CFG_CHARGE_LIMIT=100
SB_PLUGGED_OVERRIDE=1
# capacity reads real /sys in this harness; force via decide-level checks
# above, here just verify write semantics:
_sb_charge_write stop; chk "suspend stop=1" "$(cat $OUT/fakeps/input_suspend)" "1"
sb_charge_restore "test"; chk "suspend resume=0" "$(cat $OUT/fakeps/input_suspend)" "0"
chk "state after restore" "$SB_CHARGE_STATE" "off"
# enabled-kind semantics
echo 1 > "$OUT/fakeps/charging_enabled"
SB_CHARGE_CANDIDATES="$OUT/fakeps/charging_enabled:enabled"
_SB_CHARGE_DETECTED=0
sb_charge_detect
_sb_charge_write stop; chk "enabled stop=0" "$(cat $OUT/fakeps/charging_enabled)" "0"
sb_charge_restore "test"; chk "enabled resume=1" "$(cat $OUT/fakeps/charging_enabled)" "1"
# unsupported kernel: no candidates exist
SB_CHARGE_CANDIDATES="$OUT/fakeps/nope:suspend"
_SB_CHARGE_DETECTED=0
if sb_charge_detect; then chk "unsupported detect" "found" "none"; else chk "unsupported detect" "none" "none"; fi
# ---- game mode decide (shell mirror) ----
chk "game enter" "$(sb_game_decide 1 0 1 "" com.game.x)" "enter"
chk "game stay" "$(sb_game_decide 1 0 1 com.game.x com.game.x)" "stay"
chk "game switch" "$(sb_game_decide 1 0 1 com.game.x com.game.y)" "enter"
chk "game exit leave" "$(sb_game_decide 1 0 0 com.game.x com.other)" "exit"
chk "game exit disabled" "$(sb_game_decide 0 0 1 com.game.x com.game.x)" "exit"
chk "game exit safe" "$(sb_game_decide 1 1 1 com.game.x com.game.x)" "exit"
chk "game none" "$(sb_game_decide 1 0 0 "" com.other)" "none"
printf "game_mode=0\ngame_heads_up=0\ngame.com.game.x=1\n" > "$SBOOST_CONFIG"
sb_load_config
chk "cfg game mode off" "$CFG_GAME_MODE" "0"
chk "cfg game headsup off" "$CFG_GAME_HEADS_UP" "0"
chk "cfg game overlay default" "$CFG_GAME_OVERLAY" "1"
if sb_is_game com.game.x; then chk "is_game yes" "yes" "yes"; else chk "is_game yes" "no" "yes"; fi
if sb_is_game com.other.app; then chk "is_game no" "yes" "no"; else chk "is_game no" "no" "no"; fi
if sb_has_games; then chk "has_games" "yes" "yes"; else chk "has_games" "no" "yes"; fi
# heads-up restore at boot from saved previous value (settings is a
# no-op stub here via PATH? just verify file cleanup + state reset)
echo 1 > "$SBOOST_DATA/.game_prev_heads_up"
touch "$SBOOST_DATA/.game_overlay_started"
SB_GAME_ACTIVE=1; SB_GAME_PKG=com.game.x
sb_game_restore_boot
chk "boot restore clears prev" "$([ -f "$SBOOST_DATA/.game_prev_heads_up" ] && echo present || echo gone)" "gone"
chk "boot restore clears overlay flag" "$([ -f "$SBOOST_DATA/.game_overlay_started" ] && echo present || echo gone)" "gone"
chk "boot restore inactive" "$SB_GAME_ACTIVE" "0"

# ---- v0.1.9 config + ram boost decision ----
printf "ram_boost_auto=1\nram_boost_interval_min=15\nfps_lock=1\nfps_lock_hz=90\n" > "$SBOOST_CONFIG"
sb_load_config
chk "cfg ram auto" "$CFG_RAM_BOOST_AUTO" "1"
chk "cfg ram interval" "$CFG_RAM_BOOST_INTERVAL_MIN" "15"
chk "cfg fps lock" "$CFG_FPS_LOCK" "1"
chk "cfg fps lock hz" "$CFG_FPS_LOCK_HZ" "90"
printf "ram_boost_interval_min=7\nfps_lock_hz=9999\n" > "$SBOOST_CONFIG"
sb_load_config
chk "cfg bad interval" "$CFG_RAM_BOOST_INTERVAL_MIN" "10"
chk "cfg bad fps hz" "$CFG_FPS_LOCK_HZ" "0"
chk "cfg ram auto default" "$CFG_RAM_BOOST_AUTO" "0"
chk "ram due yes" "$(sb_ram_boost_due 1 0 0 55 35 0 10000 10)" "1"
chk "ram due not yet" "$(sb_ram_boost_due 1 0 0 55 35 9900 10000 10)" "0"
chk "ram due gaming skip" "$(sb_ram_boost_due 1 0 1 55 35 0 10000 10)" "0"
chk "ram due hot skip" "$(sb_ram_boost_due 1 0 0 80 35 0 10000 10)" "0"
chk "ram due batt hot skip" "$(sb_ram_boost_due 1 0 0 55 46 0 10000 10)" "0"
chk "ram due safe skip" "$(sb_ram_boost_due 1 1 0 55 35 0 10000 10)" "0"
chk "ram due off" "$(sb_ram_boost_due 0 0 0 55 35 0 10000 10)" "0"
exit $fail
' 
echo "--- blank-dashboard regression (v0.1.8 hotfix) ---"
# Root cause was ShineView (MATCH_PARENT in a WRAP_CONTENT FrameLayout)
# measuring full-screen and pushing content+nav off-screen. It must
# keep its 0x0 onMeasure, and showTab must keep its visibility safety.
grep -A2 "class ShineView" app/src/com/sifat/sboost/FxViews.java >/dev/null
awk '/class ShineView/,/^    }$/' app/src/com/sifat/sboost/FxViews.java \
  | grep -q "setMeasuredDimension(0, 0)" \
  || { echo "FAIL ShineView must measure 0x0 (blank dashboard regression)"; exit 1; }
echo "ok ShineView measures 0x0"
grep -q "forceContentVisible" app/src/com/sifat/sboost/MainActivity.java \
  || { echo "FAIL showTab visibility safety missing"; exit 1; }
echo "ok tab visibility safety present"
grep -q "tab build failed" app/src/com/sifat/sboost/MainActivity.java \
  || { echo "FAIL tab build fallback missing"; exit 1; }
echo "ok tab build fallback present"
echo "ALL TESTS PASS"
