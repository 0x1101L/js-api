#!/bin/sh
set -eu
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT=$(CDPATH= cd -- "$HERE/../.." && pwd)
SDK_JAR=${ANDROID_17_JAR:-"$ROOT/../toolchains/android-sdk/platforms/android-17/android.jar"}
JDK=${JAVA_17_HOME:-"$ROOT/../toolchains/jdk-17.0.21+9/Contents/Home"}
TOOLS=${ANDROID_BUILD_TOOLS:-"$HOME/Library/Android/sdk/build-tools/35.0.0"}
OUT=${1:?Provide a new output APK path}
case "$OUT" in
  *.apk) CONSUMER_OUT=${2:-"${OUT%.apk}-consumer.apk"} ;;
  *) CONSUMER_OUT=${2:-"$OUT-consumer.apk"} ;;
esac
[ ! -e "$OUT" ] || { echo "Output already exists: $OUT" >&2; exit 1; }
[ ! -e "$CONSUMER_OUT" ] || { echo "Output already exists: $CONSUMER_OUT" >&2; exit 1; }
[ "$OUT" != "$CONSUMER_OUT" ] || { echo 'Tester and consumer outputs must differ' >&2; exit 1; }
mkdir -p "$ROOT/build/tmp"
WORK=$(mktemp -d "$ROOT/build/tmp/js-api-apk.XXXXXXXX")
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
mkdir -p "$WORK/classes" "$WORK/stubs" "$WORK/dex" "$WORK/consumer-classes" \
  "$WORK/consumer-dex" "$WORK/consumer-compile" "$WORK/testclasses"
mkdir -p "$WORK/assets"
TRACE_COMMIT=$(git -C "$ROOT" rev-parse HEAD 2>/dev/null || true)
if [ -n "$TRACE_COMMIT" ]; then
  # A failed status must stop the build, not label changed sources as clean.
  TRACE_STATUS=$(git -C "$ROOT" status --porcelain)
  [ -z "$TRACE_STATUS" ] || TRACE_COMMIT="${TRACE_COMMIT}-dirty"
fi
printf '%s\n' "$TRACE_COMMIT" > "$WORK/assets/trace-commit.txt"

find "$ROOT/probes/hscan-read/src/compileOnly/java" -name '*.java' -print > "$WORK/stubs.list"
find "$ROOT/probes/micom-read/src/compileOnly/java" -name '*.java' -print >> "$WORK/stubs.list"
find "$ROOT/library/vehicle-api-integration/src/compileOnly/java" -name '*.java' -print >> "$WORK/stubs.list"
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -d "$WORK/stubs" @"$WORK/stubs.list"
"$JDK/bin/jar" cf "$WORK/compile-only-stubs.jar" -C "$WORK/stubs" .

: > "$WORK/sources.list"
for module in library/vehicle-api-core library/vehicle-api-integration probes/hscan-read \
  probes/micom-read probes/provider-read probes/provider-observe probes/hscan-diagnostic-broadcast \
  probes/tappservice-read probes/hscan-mux-read probes/nmode-performance; do
  find "$ROOT/$module/src/main/java" -name '*.java' -print >> "$WORK/sources.list"
done
find "$HERE/src/main/java" -name '*.java' -print >> "$WORK/sources.list"
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -classpath "$WORK/stubs" -d "$WORK/classes" @"$WORK/sources.list"
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -classpath "$WORK/classes" -d "$WORK/consumer-compile" \
  "$ROOT/library/vehicle-api-integration/src/test/consumer/VehicleApiIntegrationConsumerCompile.java"
find "$ROOT/apps/hscan-tester-consumer/src/main/java" -name '*.java' -print > "$WORK/consumer-sources.list"
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -classpath "$WORK/classes" -d "$WORK/consumer-classes" @"$WORK/consumer-sources.list"
find "$ROOT/library/vehicle-api-integration/src/test/java" -name '*.java' -print > "$WORK/test-sources.list"
printf '%s\n' \
  "$ROOT/probes/hscan-read/src/test/android/content/Context.java" \
  "$ROOT/probes/hscan-read/src/test/android/os/Looper.java" \
  "$ROOT/probes/hscan-read/src/test/android/os/Handler.java" \
  "$ROOT/probes/hscan-read/src/test/com/hkmc/telematics/hscan/tm_interface/TM_HSCANAdapter.java" \
  "$ROOT/probes/hscan-read/src/test/com/hkmc/telematics/hscan/tm_interface/milListener/HSMILStatus.java" \
  "$ROOT/probes/hscan-read/src/test/com/hkmc/telematics/hscan/tm_interface/milListener/HSMILListener.java" \
  >> "$WORK/test-sources.list"
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -classpath "$WORK/classes:$WORK/stubs" -d "$WORK/testclasses" @"$WORK/test-sources.list"
"$JDK/bin/java" -classpath "$WORK/classes:$WORK/testclasses:$WORK/stubs:$SDK_JAR" \
  org.jsapi.integration.VehicleApiIntegrationHostTest
for test in HscanFrameDecoderTest HscanTelemetryTest PdJsTelemetryTest JsRetainedTelemetryTest \
    AdditionalTelemetryTest StandaloneTelemetryTest TelemetryInputReplayTest DerivedTelemetryTest; do
  "$JDK/bin/java" -classpath "$WORK/classes:$WORK/testclasses:$WORK/stubs:$SDK_JAR" \
    "org.jsapi.integration.telemetry.$test"
done
"$JDK/bin/java" -classpath "$WORK/classes:$WORK/testclasses:$WORK/stubs:$SDK_JAR" \
  org.jsapi.integration.trace.TraceReplayTest
"$JDK/bin/java" -classpath "$WORK/classes:$WORK/testclasses:$WORK/stubs:$SDK_JAR" \
  org.jsapi.integration.plugin.JsApiLifecycleTest "$WORK/trace-test"
mkdir -p "$WORK/phone-test"
find "$ROOT/library/vehicle-api-integration/src/test/fakes" -name '*.java' -print > "$WORK/phone-test.list"
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -classpath "$WORK/classes" -d "$WORK/phone-test" @"$WORK/phone-test.list"
"$JDK/bin/java" -classpath "$WORK/phone-test:$WORK/classes" org.jsapi.integration.oem.PhoneInputHostTest
FAKES="$ROOT/probes/hscan-diagnostic-broadcast/src/test/fakes"
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -classpath "$WORK/classes" -d "$WORK/testclasses" \
  "$FAKES/android/content/Intent.java" "$FAKES/android/os/Bundle.java" \
  "$HERE/src/test/java/org/jsapi/tester/FirstTestEvidenceHostTest.java"
"$JDK/bin/java" -classpath "$WORK/classes:$WORK/testclasses" \
  org.jsapi.tester.FirstTestEvidenceHostTest
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -classpath "$WORK/classes" -d "$WORK/testclasses" \
  "$HERE/src/test/java/org/jsapi/tester/TraceHeaderHostTest.java" \
  "$HERE/src/test/java/org/jsapi/tester/FieldRecordHostTest.java" \
  "$HERE/src/test/java/org/jsapi/tester/PhoneStatusRecordHostTest.java"
"$JDK/bin/java" -classpath "$WORK/classes:$WORK/testclasses" org.jsapi.tester.TraceHeaderHostTest
"$JDK/bin/java" -classpath "$WORK/classes:$WORK/testclasses" org.jsapi.tester.FieldRecordHostTest
"$JDK/bin/java" -classpath "$WORK/classes:$WORK/testclasses" org.jsapi.tester.PhoneStatusRecordHostTest
"$JDK/bin/javac" -source 7 -target 7 -Xlint:-options -classpath "$WORK/classes" -d "$WORK/testclasses" \
  "$HERE/src/test/java/org/jsapi/tester/RemoteStartATierWhitelistHostTest.java" \
  "$HERE/src/test/java/org/jsapi/tester/RemoteStartATierCallbackMapHostTest.java"
"$JDK/bin/java" -classpath "$WORK/classes:$WORK/testclasses" org.jsapi.tester.RemoteStartATierWhitelistHostTest
"$JDK/bin/java" -classpath "$WORK/classes:$WORK/testclasses" org.jsapi.tester.RemoteStartATierCallbackMapHostTest
"$JDK/bin/jar" cf "$WORK/classes.jar" -C "$WORK/classes" .
JAVA_HOME="$JDK" "$TOOLS/d8" --min-api 17 --lib "$SDK_JAR" --lib "$WORK/compile-only-stubs.jar" \
  --output "$WORK/dex" "$WORK/classes.jar"
"$TOOLS/aapt" package -f -M "$HERE/src/main/AndroidManifest.xml" -A "$WORK/assets" -I "$SDK_JAR" -F "$WORK/unsigned.apk"
(cd "$WORK/dex" && "$TOOLS/aapt" add "$WORK/unsigned.apk" classes.dex)
"$TOOLS/zipalign" -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"
"$JDK/bin/jar" cf "$WORK/consumer-classes.jar" -C "$WORK/consumer-classes" .
JAVA_HOME="$JDK" "$TOOLS/d8" --min-api 17 --lib "$SDK_JAR" \
  --lib "$WORK/compile-only-stubs.jar" --output "$WORK/consumer-dex" \
  "$WORK/classes.jar" "$WORK/consumer-classes.jar"
"$TOOLS/aapt" package -f -M "$ROOT/apps/hscan-tester-consumer/src/main/AndroidManifest.xml" -I "$SDK_JAR" \
  -F "$WORK/consumer-unsigned.apk"
(cd "$WORK/consumer-dex" && "$TOOLS/aapt" add "$WORK/consumer-unsigned.apk" classes.dex)
"$TOOLS/zipalign" -f 4 "$WORK/consumer-unsigned.apk" "$WORK/consumer-aligned.apk"
"$JDK/bin/keytool" -genkeypair -keystore "$WORK/test.jks" -storepass android -keypass android \
  -alias test -keyalg RSA -keysize 2048 -validity 3650 -dname 'CN=JS API local test' >/dev/null 2>&1
JAVA_HOME="$JDK" "$TOOLS/apksigner" sign --ks "$WORK/test.jks" --ks-pass pass:android \
  --key-pass pass:android --out "$OUT" "$WORK/aligned.apk"
JAVA_HOME="$JDK" "$TOOLS/apksigner" sign --ks "$WORK/test.jks" --ks-pass pass:android \
  --key-pass pass:android --out "$CONSUMER_OUT" "$WORK/consumer-aligned.apk"
JAVA_HOME="$JDK" "$TOOLS/apksigner" verify --verbose --min-sdk-version 17 "$OUT"
JAVA_HOME="$JDK" "$TOOLS/apksigner" verify --verbose --min-sdk-version 17 "$CONSUMER_OUT"
echo "Built API 17 integration tester and external consumer with the same disposable test key:"
echo "  tester: $OUT"
echo "  consumer: $CONSUMER_OUT"
