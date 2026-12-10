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
javac -encoding UTF-8 -d "$OUT" "$OUT/stub/android/util/Base64.java" \
  app/src/com/sifat/sboost/RootShell.java \
  app/src/com/sifat/sboost/SBoostConfig.java \
  app/src/com/sifat/sboost/ZramMath.java \
  app/src/com/sifat/sboost/FpsMeter.java \
  app/src/com/sifat/sboost/DisplayModes.java \
  app/src/com/sifat/sboost/ProcList.java \
  app/src/com/sifat/sboost/ChargeMath.java \
  app/src/com/sifat/sboost/ChargeControl.java \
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
exit $fail
'
echo "ALL TESTS PASS"
