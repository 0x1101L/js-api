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
WORK=$(mktemp -d "$PROJECT/build/tmp/js-api-provider-observe-check.XXXXXXXX")
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
mkdir -p "$WORK/android" "$WORK/host"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" -d "$WORK/android" \
  "$PROJECT/prototype/provider-read/src/main/java/org/jsapi/provider/ProviderReader.java" \
  "$HERE/src/main/java/org/jsapi/provider/observe/ProviderObserver.java" \
  "$HERE/src/main/java/org/jsapi/provider/observe/AndroidContentObserverSource.java"
echo 'API 17 SDK Java 7 compilation: passed'
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -d "$WORK/host" \
  "$PROJECT/prototype/provider-read/src/main/java/org/jsapi/provider/ProviderReader.java" \
  "$HERE/src/main/java/org/jsapi/provider/observe/ProviderObserver.java" \
  "$HERE/src/test/java/org/jsapi/provider/observe/ProviderObserverTest.java"
"$JDK_BIN/java" -cp "$WORK/host" org.jsapi.provider.observe.ProviderObserverTest
mkdir -p "$WORK/adapter"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -d "$WORK/adapter" \
  "$PROJECT/prototype/provider-read/src/main/java/org/jsapi/provider/ProviderReader.java" \
  "$HERE/src/test/android-fakes/android/net/Uri.java" \
  "$HERE/src/test/android-fakes/android/os/Handler.java" \
  "$HERE/src/test/android-fakes/android/database/ContentObserver.java" \
  "$HERE/src/test/android-fakes/android/content/ContentResolver.java" \
  "$HERE/src/main/java/org/jsapi/provider/observe/ProviderObserver.java" \
  "$HERE/src/main/java/org/jsapi/provider/observe/AndroidContentObserverSource.java" \
  "$HERE/src/test/android-fakes/org/jsapi/provider/observe/AndroidContentObserverSourceTest.java"
"$JDK_BIN/java" -cp "$WORK/adapter" org.jsapi.provider.observe.AndroidContentObserverSourceTest
