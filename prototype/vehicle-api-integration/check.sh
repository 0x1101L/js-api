#!/bin/sh
set -eu
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT=$(CDPATH= cd -- "$HERE/../.." && pwd)
TOOLS=${ANDROID_BUILD_TOOLS:-"$HOME/Library/Android/sdk/build-tools/35.0.0"}
DEXDUMP=${ANDROID_DEXDUMP:-"$TOOLS/dexdump"}
mkdir -p "$ROOT/build/tmp"
OUT="$ROOT/build/tmp/js-api-integration-check-$$.apk"
trap 'rm -f "$OUT"' EXIT HUP INT TERM
sh "$ROOT/prototype/hscan-tester/build.sh" "$OUT"
BADGING=$("$TOOLS/aapt" dump badging "$OUT")
case "$BADGING" in
  *"sdkVersion:'17'"*) ;;
  *) echo 'APK does not declare API 17 minimum SDK' >&2; exit 1 ;;
esac
DEX="$ROOT/build/tmp/js-api-integration-check-$$.dex.txt"
trap 'rm -f "$OUT" "$DEX"' EXIT HUP INT TERM
"$DEXDUMP" -l plain -f "$OUT" > "$DEX"
SOURCE_COUNT=$(rg -c "^  Class descriptor  : 'Lorg/jsapi/integration/(Hscan|Micom|Provider|ProviderObserve|Broadcast|TAppService|HscanMux|NModePerformance)VehicleDataSource;'" "$DEX" || true)
NEW_SOURCE_COUNT=$(rg -c "^  Class descriptor  : 'Lorg/jsapi/integration/(Climate|Body|NModeAppSurface|MediaBluetooth)VehicleDataSource;'" "$DEX" || true)
[ "$SOURCE_COUNT" = 8 ] && [ "$NEW_SOURCE_COUNT" = 4 ] || {
  echo "Expected 8 existing and 4 new integrated VehicleDataSource classes, found $SOURCE_COUNT and $NEW_SOURCE_COUNT" >&2
  exit 1
}
PERMISSIONS=$("$TOOLS/aapt" dump permissions "$OUT")
case "$PERMISSIONS" in
  *"android.permission.BLUETOOTH"*) ;;
  *) echo 'Integrated tester APK does not declare BLUETOOTH for protected phone-state broadcasts' >&2; exit 1 ;;
esac
if rg -q "^  Class descriptor  : 'Lcom/hkmc/" "$DEX"; then
  echo 'APK contains an OEM compile-only stub class definition' >&2
  exit 1
fi
sh "$HERE/build-sdk.sh" "$ROOT/build/artifacts/js-api-sdk-api17.jar"
echo 'Vehicle API integration APK compile, package, API 17 manifest, and signature checks passed.'
