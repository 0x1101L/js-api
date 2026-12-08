#!/bin/sh
set -eu
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
PROJECT=$(CDPATH= cd -- "$HERE/../.." && pwd)
SDK_JAR=${ANDROID_17_JAR:-"$PROJECT/../toolchains/android-sdk/platforms/android-17/android.jar"}
JDK_BIN=${JAVA_17_HOME:-"$PROJECT/../toolchains/jdk-17.0.21+9/Contents/Home"}/bin

if [ ! -f "$SDK_JAR" ] || [ ! -x "$JDK_BIN/javac" ] || [ ! -x "$JDK_BIN/java" ] || [ ! -x "$JDK_BIN/jar" ]; then
  echo 'API 17 android.jar or JDK 17 not found; set ANDROID_17_JAR and JAVA_17_HOME.' >&2
  exit 1
fi

mkdir -p "$PROJECT/build/tmp"
WORK=$(mktemp -d "$PROJECT/build/tmp/js-api-core.XXXXXXXX")
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
mkdir -p "$WORK/main" "$WORK/tests" "$WORK/consumer"

find "$HERE/src/main/java" -name '*.java' -print > "$WORK/main-sources.txt"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -d "$WORK/main" @"$WORK/main-sources.txt"
"$JDK_BIN/jar" cf "$WORK/vehicle-api-core.jar" -C "$WORK/main" .
echo 'Vehicle API core compiles against Android API 17: passed'

"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -classpath "$WORK/vehicle-api-core.jar" -d "$WORK/consumer" \
  "$HERE/src/test/consumer/VehicleApiConsumerCompile.java"
echo 'Public consumer API compiles against Android API 17: passed'

find "$HERE/src/test/java" -name '*.java' -print > "$WORK/test-sources.txt"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options \
  -classpath "$WORK/vehicle-api-core.jar" -d "$WORK/tests" @"$WORK/test-sources.txt"
"$JDK_BIN/java" -cp "$WORK/vehicle-api-core.jar:$WORK/tests" org.jsapi.core.VehicleApiCoreTest
"$JDK_BIN/java" -cp "$WORK/vehicle-api-core.jar:$WORK/tests" org.jsapi.plugin.VehicleSessionTest
