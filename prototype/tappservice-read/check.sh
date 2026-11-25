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
WORK=$(mktemp -d "$PROJECT/build/tmp/js-api-tappservice-check.XXXXXXXX")
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
mkdir -p "$WORK/classes"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -d "$WORK/classes" \
  "$HERE/src/main/java/org/jsapi/tappservice/TAppServiceReadClient.java"
echo 'API 17 SDK Java 7 compilation: passed'
mkdir -p "$WORK/host"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options \
  -d "$WORK/host" \
  "$HERE/src/test/android/content/ComponentName.java" \
  "$HERE/src/test/android/content/Context.java" \
  "$HERE/src/test/android/content/Intent.java" \
  "$HERE/src/test/android/content/ServiceConnection.java" \
  "$HERE/src/test/android/os/IBinder.java" \
  "$HERE/src/test/android/os/Parcel.java" \
  "$HERE/src/test/android/os/RemoteException.java" \
  "$HERE/src/main/java/org/jsapi/tappservice/TAppServiceReadClient.java" \
  "$HERE/src/test/java/org/jsapi/tappservice/TAppServiceReadClientTest.java"
"$JDK_BIN/java" -cp "$WORK/host" org.jsapi.tappservice.TAppServiceReadClientTest
echo 'TAppService binding lifecycle fakes: passed'
