#!/bin/sh
set -eu
if [ "$#" -ne 1 ]; then
  echo "Usage: $0 OUTPUT.jar" >&2
  exit 2
fi
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
PROJECT=$(CDPATH= cd -- "$HERE/../.." && pwd)
SDK_JAR=${ANDROID_17_JAR:-"$PROJECT/../toolchains/android-sdk/platforms/android-17/android.jar"}
JDK_BIN=${JAVA_17_HOME:-"$PROJECT/../toolchains/jdk-17.0.21+9/Contents/Home"}/bin
OUT=$1
if [ ! -f "$SDK_JAR" ] || [ ! -x "$JDK_BIN/javac" ] || [ ! -x "$JDK_BIN/jar" ]; then
  echo 'API 17 android.jar or JDK 17 not found; set ANDROID_17_JAR and JAVA_17_HOME.' >&2
  exit 1
fi
if [ -e "$OUT" ]; then
  echo "Refusing to overwrite existing output: $OUT" >&2
  exit 1
fi
mkdir -p "$PROJECT/build/tmp"
WORK=$(mktemp -d "$PROJECT/build/tmp/js-api-hscan-read-build.XXXXXXXX")
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
mkdir -p "$WORK/classes"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options \
  -bootclasspath "$SDK_JAR" -d "$WORK/classes" \
  "$HERE/src/compileOnly/java/com/hkmc/telematics/hscan/tm_interface/RSSListener/HSRSSSignalStatus.java" \
  "$HERE/src/compileOnly/java/com/hkmc/telematics/hscan/tm_interface/TM_HSCANAdapter.java" \
  "$HERE/src/compileOnly/java/com/hkmc/telematics/hscan/tm_interface/milListener/HSMILStatus.java" \
  "$HERE/src/compileOnly/java/com/hkmc/telematics/hscan/tm_interface/milListener/HSMILListener.java" \
  "$HERE/src/main/java/org/jsapi/hscan/HscanReadException.java" \
  "$HERE/src/main/java/org/jsapi/hscan/HscanReadClient.java" \
  "$HERE/src/main/java/org/jsapi/hscan/HscanMilStatusObserver.java"
"$JDK_BIN/jar" cf "$OUT" -C "$WORK/classes" org/jsapi/hscan
printf 'Built API 17 HSCAN client JAR: %s\n' "$OUT"
