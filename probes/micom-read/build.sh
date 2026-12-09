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
if [ ! -f "$SDK_JAR" ] || [ ! -x "$JDK_BIN/javac" ] || [ ! -x "$JDK_BIN/jar" ]; then
  echo 'API 17 android.jar or JDK 17 not found; set ANDROID_17_JAR and JAVA_17_HOME.' >&2
  exit 1
fi
if [ -e "$1" ]; then
  echo "Refusing to overwrite existing output: $1" >&2
  exit 1
fi
mkdir -p "$PROJECT/build/tmp"
WORK=$(mktemp -d "$PROJECT/build/tmp/js-api-micom-build.XXXXXXXX")
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
mkdir -p "$WORK/stubs" "$WORK/classes"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -d "$WORK/stubs" \
  "$HERE/src/compileOnly/java/com/hkmc/micom/VehicleInfoListener.java" \
  "$HERE/src/compileOnly/java/com/hkmc/micom/VehicleInfoManager.java" \
  "$HERE/src/compileOnly/java/com/hkmc/VehicleInfoManager.java" \
  "$HERE/src/compileOnly/java/com/hkmc/bcm/BCMManager.java" \
  "$HERE/src/compileOnly/java/com/hkmc/bcm/BCMPowerListener.java"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -classpath "$WORK/stubs" -d "$WORK/classes" \
  "$HERE/src/main/java/org/jsapi/micom/MicomReadException.java" \
  "$HERE/src/main/java/org/jsapi/micom/MicomReadClient.java" \
  "$HERE/src/main/java/org/jsapi/micom/IgnitionObserver.java" \
  "$HERE/src/main/java/org/jsapi/micom/VehicleDataSession.java"
"$JDK_BIN/jar" cf "$1" -C "$WORK/classes" org/jsapi/micom
printf 'Built API 17 MICOM client JAR: %s\n' "$1"
