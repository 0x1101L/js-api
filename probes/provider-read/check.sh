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
WORK=$(mktemp -d "$PROJECT/build/tmp/js-api-provider-check.XXXXXXXX")
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
mkdir -p "$WORK/android" "$WORK/host"
sh "$HERE/build.sh" "$WORK/provider.jar"
"$JDK_BIN/jar" tf "$WORK/provider.jar" > "$WORK/jar-contents.txt"
if grep -q '^android/' "$WORK/jar-contents.txt"; then
  echo 'Android classes must not be packaged in the provider JAR.' >&2
  exit 1
elif [ $? -ne 1 ]; then
  echo 'Could not search the JAR contents.' >&2
  exit 1
fi
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -classpath "$WORK/provider.jar" -d "$WORK/android" \
  "$HERE/src/test/consumer/ProviderConsumerCompile.java"
echo 'Packaged provider JAR consumer compile against API 17: passed'
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" -d "$WORK/android" \
  "$HERE/src/main/java/org/jsapi/provider/ProviderReader.java" \
  "$HERE/src/main/java/org/jsapi/provider/AndroidProviderSource.java"
echo 'API 17 SDK Java 7 compilation: passed'
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -d "$WORK/host" \
  "$HERE/src/main/java/org/jsapi/provider/ProviderReader.java" \
  "$HERE/src/test/java/org/jsapi/provider/ProviderReaderTest.java"
"$JDK_BIN/java" -cp "$WORK/host" org.jsapi.provider.ProviderReaderTest
mkdir -p "$WORK/adapter"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -classpath "$WORK/provider.jar" -d "$WORK/adapter" \
  "$HERE/src/test/android-fakes/android/net/Uri.java" \
  "$HERE/src/test/android-fakes/android/database/Cursor.java" \
  "$HERE/src/test/android-fakes/android/content/ContentResolver.java" \
  "$HERE/src/test/android-fakes/org/jsapi/provider/AndroidProviderSourceTest.java"
"$JDK_BIN/java" -cp "$WORK/provider.jar:$WORK/adapter" org.jsapi.provider.AndroidProviderSourceTest
mkdir -p "$WORK/observer-adapter"
OBSERVER="$PROJECT/probes/provider-observe"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -classpath "$WORK/provider.jar" -d "$WORK/observer-adapter" \
  "$OBSERVER/src/test/android-fakes/android/net/Uri.java" \
  "$OBSERVER/src/test/android-fakes/android/os/Handler.java" \
  "$OBSERVER/src/test/android-fakes/android/database/ContentObserver.java" \
  "$OBSERVER/src/test/android-fakes/android/content/ContentResolver.java" \
  "$OBSERVER/src/test/android-fakes/org/jsapi/provider/observe/AndroidContentObserverSourceTest.java"
"$JDK_BIN/java" -cp "$WORK/provider.jar:$WORK/observer-adapter" org.jsapi.provider.observe.AndroidContentObserverSourceTest
