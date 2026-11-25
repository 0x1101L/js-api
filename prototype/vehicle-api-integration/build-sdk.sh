#!/bin/sh
set -eu
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT=$(CDPATH= cd -- "$HERE/../.." && pwd)
SDK_JAR=${ANDROID_17_JAR:-"$ROOT/../toolchains/android-sdk/platforms/android-17/android.jar"}
JDK=${JAVA_17_HOME:-"$ROOT/../toolchains/jdk-17.0.21+9/Contents/Home"}
OUT=${1:-"$ROOT/build/artifacts/js-api-sdk-api17.jar"}

[ -f "$SDK_JAR" ] || { echo "Android API 17 android.jar not found: $SDK_JAR" >&2; exit 1; }
[ -x "$JDK/bin/javac" ] && [ -x "$JDK/bin/jar" ] || {
  echo 'JDK 17 not found; set JAVA_17_HOME.' >&2
  exit 1
}
mkdir -p "$(dirname -- "$OUT")" "$ROOT/build/tmp"
WORK=$(mktemp -d "$ROOT/build/tmp/js-api-sdk.XXXXXXXX")
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
mkdir -p "$WORK/classes" "$WORK/stubs" "$WORK/consumer"

find "$ROOT/prototype/hscan-read/src/compileOnly/java" -name '*.java' -print > "$WORK/stubs.list"
find "$ROOT/prototype/micom-read/stubs" -name '*.java' -print >> "$WORK/stubs.list"
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -d "$WORK/stubs" @"$WORK/stubs.list"

: > "$WORK/sources.list"
for module in vehicle-api-core vehicle-api-integration hscan-read micom-read provider-read \
  provider-observe hscan-diagnostic-broadcast tappservice-read hscan-mux-read nmode-performance; do
  find "$ROOT/prototype/$module/src/main/java" -name '*.java' -print >> "$WORK/sources.list"
done
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -classpath "$WORK/stubs" -d "$WORK/classes" @"$WORK/sources.list"

"$JDK/bin/jar" cf "$WORK/sdk.jar" -C "$WORK/classes" .
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -classpath "$WORK/sdk.jar" -d "$WORK/consumer" \
  "$HERE/src/test/consumer/VehicleApiSdkConsumerCompile.java"

if "$JDK/bin/jar" tf "$WORK/sdk.jar" | rg -q '^(com/hkmc/|android/)'; then
  echo 'SDK JAR contains an OEM compile-only or Android framework class definition' >&2
  exit 1
fi
if ! "$JDK/bin/jar" tf "$WORK/sdk.jar" | rg -q '^org/jsapi/integration/ipc/VehicleApiClient.class$'; then
  echo 'SDK JAR is missing the public VehicleApiClient contract' >&2
  exit 1
fi

TMP_OUT="$OUT.tmp.$$"
trap 'rm -rf "$WORK"; rm -f "$TMP_OUT"' EXIT HUP INT TERM
cp "$WORK/sdk.jar" "$TMP_OUT"
mv -f "$TMP_OUT" "$OUT"
echo "Built external consumer SDK JAR: $OUT"
