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
exit $fail
'
echo "ALL TESTS PASS"
