#!/bin/bash
# SBoost AI companion app build - manual pipeline, no Gradle, no AndroidX
# aapt2 -> javac -> d8 -> zipalign -> apksigner
set -e
cd "$(dirname "$0")"
SDK="$HOME/workspace/tools/android-sdk"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
export PATH="$HOME/workspace/tools/jdk17/bin:$PATH"

# keystore + password live OUTSIDE the git repo (never commit them)
KS="$HOME/workspace/your_files/sboost/sboost-release.keystore"
KS_INFO="$HOME/workspace/your_files/sboost/KEYSTORE_INFO.txt"
OUT="$HOME/workspace/your_files/sboost/SBoostAI.apk"
if [ ! -f "$KS" ] || [ ! -f "$KS_INFO" ]; then
    echo "ERROR: keystore or KEYSTORE_INFO.txt not found next to the project." >&2
    exit 1
fi
KS_PASS=$(grep -m1 '^Store password:' "$KS_INFO" | cut -d' ' -f3)

mkdir -p build/classes build/dex build/gen
rm -f build/compiled_res.zip build/unsigned.apk build/withdex.apk build/aligned.apk
rm -rf build/dex build/classes; mkdir -p build/dex build/classes

echo "[0/6] i18n string table (completeness-checked)"
python3 gen_strings.py

echo "[1/6] aapt2 compile+link"
"$BT/aapt2" compile --dir res -o build/compiled_res.zip
"$BT/aapt2" link -o build/unsigned.apk -I "$ANDROID_JAR" \
    --manifest AndroidManifest.xml -A assets --java build/gen build/compiled_res.zip

echo "[2/6] javac"
find src build/gen -name "*.java" > build/sources.txt
javac -encoding UTF-8 -cp "$ANDROID_JAR" -d build/classes @build/sources.txt

echo "[3/6] d8"
"$BT/d8" --lib "$ANDROID_JAR" --output build/dex $(find build/classes -name "*.class")

echo "[4/6] pack dex"
cp build/unsigned.apk build/withdex.apk
(cd build/dex && zip -q ../withdex.apk classes.dex)

echo "[5/6] zipalign"
"$BT/zipalign" -f -p 4 build/withdex.apk build/aligned.apk

echo "[6/6] sign"
"$BT/apksigner" sign --ks "$KS" --ks-key-alias sboost \
    --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
    --out "$OUT" build/aligned.apk
"$BT/apksigner" verify "$OUT" && echo "SIGNED OK -> $OUT"
