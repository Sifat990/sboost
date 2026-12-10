#!/bin/bash
# Build the flashable KernelSU/Magisk module zip from module/ source.
# Output: ../SBoostAI_Module_<version>.zip  (version read from module.prop)
set -e
cd "$(dirname "$0")"
VERSION=$(grep -m1 '^version=' module/module.prop | cut -d= -f2)
OUT="$HOME/workspace/your_files/sboost/SBoostAI_Module_${VERSION}.zip"

echo "Syntax-checking scripts..."
for f in module/customize.sh module/post-fs-data.sh module/service.sh \
         module/uninstall.sh module/action.sh module/sboost/*.sh; do
    sh -n "$f" || { echo "SYNTAX FAIL: $f" >&2; exit 1; }
done
echo "All scripts OK"

APK="$HOME/workspace/your_files/sboost/SBoostAI.apk"
if [ ! -f "$APK" ]; then
    echo "ERROR: companion APK not found: $APK (build the app first)" >&2
    exit 1
fi
rm -f "$OUT"
STAGE=$(mktemp -d)
trap 'rm -rf "$STAGE"' EXIT
cp -r module/module.prop module/customize.sh module/post-fs-data.sh \
    module/service.sh module/uninstall.sh module/action.sh module/sboost "$STAGE/"
cp "$APK" "$STAGE/SBoostAI.apk"
(cd "$STAGE" && zip -r -q "$OUT" module.prop customize.sh post-fs-data.sh \
    service.sh uninstall.sh action.sh sboost SBoostAI.apk)
echo "Module zip -> $OUT"
unzip -l "$OUT"
