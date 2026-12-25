#!/bin/sh
set -eu
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT=$(CDPATH= cd -- "$HERE/../.." && pwd)
TOOLS=${ANDROID_BUILD_TOOLS:-"$HOME/Library/Android/sdk/build-tools/35.0.0"}
DEXDUMP=${ANDROID_DEXDUMP:-"$TOOLS/dexdump"}
command -v rg >/dev/null || { echo 'ripgrep (rg) not found in PATH; cannot run the class checks.' >&2; exit 1; }
mkdir -p "$ROOT/build/tmp"
WORK=$(mktemp -d "$ROOT/build/tmp/js-api-integration-check.XXXXXXXX")
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
OUT="$WORK/tester.apk"
sh "$ROOT/apps/hscan-tester/build.sh" "$OUT" "$WORK/consumer.apk"
BADGING=$("$TOOLS/aapt" dump badging "$OUT")
case "$BADGING" in
  *"sdkVersion:'17'"*) ;;
  *) echo 'APK does not declare API 17 minimum SDK' >&2; exit 1 ;;
esac
DEX="$WORK/tester.dex.txt"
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
elif [ $? -ne 1 ]; then
  echo 'Could not search the APK for OEM classes' >&2
  exit 1
fi
sh "$HERE/build-sdk.sh" "$WORK/js-api-sdk-api17.jar"
sh "$HERE/build-sdk.sh" "$WORK/js-api-plugin-api17.jar" --plugin-only
echo 'Vehicle API integration APK compile, package, API 17 manifest, and signature checks passed.'
