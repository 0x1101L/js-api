#!/bin/sh
set -eu
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT=$(CDPATH= cd -- "$HERE/../.." && pwd)
SDK_JAR=${ANDROID_17_JAR:-"$ROOT/../toolchains/android-sdk/platforms/android-17/android.jar"}
JDK=${JAVA_17_HOME:-"$ROOT/../toolchains/jdk-17.0.21+9/Contents/Home"}
OUT=${1:-"$ROOT/build/artifacts/js-api-sdk-api17.jar"}
FLAVOR=${2:-all}
case "$FLAVOR" in
  all|--plugin-only) ;;
  *) echo 'Usage: build-sdk.sh OUT [--plugin-only]' >&2; exit 1 ;;
esac

[ -f "$SDK_JAR" ] || { echo "Android API 17 android.jar not found: $SDK_JAR" >&2; exit 1; }
[ -x "$JDK/bin/javac" ] && [ -x "$JDK/bin/jar" ] || {
  echo 'JDK 17 not found; set JAVA_17_HOME.' >&2
  exit 1
}
command -v rg >/dev/null || { echo 'ripgrep (rg) not found in PATH; cannot run the class checks.' >&2; exit 1; }
mkdir -p "$(dirname -- "$OUT")" "$ROOT/build/tmp"
WORK=$(mktemp -d "$ROOT/build/tmp/js-api-sdk.XXXXXXXX")
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
mkdir -p "$WORK/classes" "$WORK/stubs" "$WORK/consumer"

find "$ROOT/probes/hscan-read/src/compileOnly/java" -name '*.java' -print > "$WORK/stubs.list"
find "$ROOT/probes/micom-read/src/compileOnly/java" -name '*.java' -print >> "$WORK/stubs.list"
find "$ROOT/library/vehicle-api-integration/src/compileOnly/java" -name '*.java' -print >> "$WORK/stubs.list"
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -d "$WORK/stubs" @"$WORK/stubs.list"

if [ "$FLAVOR" = --plugin-only ]; then
  CORE="$ROOT/library/vehicle-api-core/src/main/java/org/jsapi"
  MICOM="$ROOT/probes/micom-read/src/main/java/org/jsapi/micom"
  find "$CORE/plugin" "$HERE/src/main/java/org/jsapi/integration/plugin" \
    "$HERE/src/main/java/org/jsapi/integration/telemetry" \
    "$HERE/src/main/java/org/jsapi/integration/oem" \
    "$HERE/src/main/java/org/jsapi/integration/trace" \
    "$ROOT/probes/hscan-mux-read/src/main/java" -name '*.java' -print > "$WORK/sources.list"
  printf '%s\n' "$CORE/core/SignalReading.java" "$CORE/core/SignalState.java" \
    "$CORE/core/Subscription.java" "$MICOM/IgnitionObserver.java" "$MICOM/MicomReadClient.java" \
    "$MICOM/MicomReadException.java" >> "$WORK/sources.list"
else
  : > "$WORK/sources.list"
  for module in library/vehicle-api-core library/vehicle-api-integration probes/hscan-read \
    probes/micom-read probes/provider-read probes/provider-observe probes/hscan-diagnostic-broadcast \
    probes/tappservice-read probes/hscan-mux-read probes/nmode-performance; do
    find "$ROOT/$module/src/main/java" -name '*.java' -print >> "$WORK/sources.list"
  done
fi
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -classpath "$WORK/stubs" -d "$WORK/classes" @"$WORK/sources.list"

mkdir -p "$WORK/classes/META-INF"
cp "$HERE/src/main/java/org/jsapi/integration/telemetry/DASHBOARD_LICENSE.txt" \
  "$WORK/classes/META-INF/DASHBOARD_LICENSE.txt"
"$JDK/bin/jar" cf "$WORK/sdk.jar" -C "$WORK/classes" .
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -classpath "$WORK/sdk.jar" -d "$WORK/consumer" \
  "$HERE/src/test/consumer/VehiclePluginConsumerCompile.java"
if [ "$FLAVOR" = all ]; then
  "$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
    -classpath "$WORK/sdk.jar" -d "$WORK/consumer" \
    "$HERE/src/test/consumer/VehicleApiSdkConsumerCompile.java"
fi

"$JDK/bin/jar" tf "$WORK/sdk.jar" > "$WORK/sdk-contents.txt"
# Only exit status 1 means "searched and found nothing"; anything higher is a failed search.
if rg -q '^(com/hkmc/|android/)' "$WORK/sdk-contents.txt"; then
  echo 'SDK JAR contains an OEM compile-only or Android framework class definition' >&2
  exit 1
elif [ $? -ne 1 ]; then
  echo 'Could not search the SDK JAR for OEM classes' >&2
  exit 1
fi
if [ "$FLAVOR" = all ] && ! rg -q '^org/jsapi/integration/ipc/VehicleApiClient.class$' "$WORK/sdk-contents.txt"; then
  echo 'SDK JAR is missing the public VehicleApiClient contract' >&2
  exit 1
fi

TMP_OUT="$OUT.tmp.$$"
trap 'rm -rf "$WORK"; rm -f "$TMP_OUT"' EXIT HUP INT TERM
cp "$WORK/sdk.jar" "$TMP_OUT"
mv -f "$TMP_OUT" "$OUT"
echo "Built external consumer SDK JAR: $OUT"
