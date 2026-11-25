#!/bin/sh
set -eu
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
PROJECT=$(CDPATH= cd -- "$HERE/../.." && pwd)
SDK_JAR=${ANDROID_17_JAR:-"$PROJECT/../toolchains/android-sdk/platforms/android-17/android.jar"}
JDK_BIN=${JAVA_17_HOME:-"$PROJECT/../toolchains/jdk-17.0.21+9/Contents/Home"}/bin

if [ ! -f "$SDK_JAR" ] || [ ! -x "$JDK_BIN/javac" ]; then
  echo 'API 17 android.jar or JDK 17 not found; set ANDROID_17_JAR and JAVA_17_HOME.' >&2
  exit 1
fi

mkdir -p "$PROJECT/build/tmp"
WORK=$(mktemp -d "$PROJECT/build/tmp/js-api-diag-broadcast.XXXXXXXX")
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
mkdir -p "$WORK/classes"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options \
  -bootclasspath "$SDK_JAR" -d "$WORK/classes" \
  "$HERE/src/main/java/org/jsapi/broadcast/BroadcastReadException.java" \
  "$HERE/src/main/java/org/jsapi/broadcast/HscanDiagnosticBroadcastReader.java" \
  "$HERE/src/main/java/org/jsapi/broadcast/EngineIdleBroadcastReader.java"
echo 'API 17 SDK Java 7 compilation: passed'

mkdir -p "$WORK/host"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -d "$WORK/host" \
  "$HERE/src/test/fakes/android/content/"*.java \
  "$HERE/src/test/fakes/android/os/"*.java \
  "$HERE/src/main/java/org/jsapi/broadcast/BroadcastReadException.java" \
  "$HERE/src/main/java/org/jsapi/broadcast/EngineIdleBroadcastReader.java" \
  "$HERE/src/test/java/org/jsapi/broadcast/EngineIdleBroadcastReaderTest.java"
"$JDK_BIN/java" -cp "$WORK/host" org.jsapi.broadcast.EngineIdleBroadcastReaderTest
