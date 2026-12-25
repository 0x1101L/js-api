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
WORK=$(mktemp -d "$PROJECT/build/tmp/js-api-hscan-read.XXXXXXXX")
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
"$HERE/build.sh" "$WORK/hscan-read.jar"
sh "$HERE/build-compile-only.sh" "$WORK/hscan-signatures.jar"
"$JDK_BIN/jar" tf "$WORK/hscan-read.jar" > "$WORK/jar-contents.txt"
if grep -q '^com/hkmc/' "$WORK/jar-contents.txt"; then
  echo 'OEM compile-only signatures must not be packaged in the public JAR.' >&2
  exit 1
elif [ $? -ne 1 ]; then
  echo 'Could not search the JAR contents.' >&2
  exit 1
fi
echo 'OEM compile-only signatures excluded from public JAR: passed'
mkdir -p "$WORK/consumer" "$WORK/host"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options \
  -bootclasspath "$SDK_JAR" -classpath "$WORK/hscan-read.jar:$WORK/hscan-signatures.jar" -d "$WORK/consumer" \
  "$HERE/src/test/consumer/HscanConsumerCompile.java"
if [ -d "$WORK/consumer/com/hkmc" ]; then
  echo 'OEM compile-only signatures leaked into consumer output.' >&2
  exit 1
fi
echo 'Packaged JAR consumer compile against API 17: passed'
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options \
  -classpath "$WORK/hscan-read.jar" -d "$WORK/host" \
  "$HERE/src/test/android/os/Looper.java" \
  "$HERE/src/test/android/os/Handler.java" \
  "$HERE/src/test/android/content/Context.java" \
  "$HERE/src/test/com/hkmc/telematics/hscan/tm_interface/RSSListener/HSRSSSignalStatus.java" \
  "$HERE/src/test/com/hkmc/telematics/hscan/tm_interface/milListener/HSMILStatus.java" \
  "$HERE/src/test/com/hkmc/telematics/hscan/tm_interface/milListener/HSMILListener.java" \
  "$HERE/src/test/com/hkmc/telematics/hscan/tm_interface/TM_HSCANAdapter.java" \
  "$HERE/src/test/org/jsapi/hscan/HscanReadClientTest.java"
"$JDK_BIN/java" -cp "$WORK/hscan-read.jar:$WORK/host" org.jsapi.hscan.HscanReadClientTest
