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
WORK=$(mktemp -d "$PROJECT/build/tmp/js-api-micom-read.XXXXXXXX")
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
if [ "${MICOM_READ_JAR:-}" ]; then
  cp "$MICOM_READ_JAR" "$WORK/micom-read.jar"
else
  sh "$HERE/build.sh" "$WORK/micom-read.jar"
fi
sh "$PROJECT/probes/hscan-read/build.sh" "$WORK/hscan-read.jar"
sh "$PROJECT/probes/hscan-read/build-compile-only.sh" "$WORK/hscan-signatures.jar"
"$JDK_BIN/jar" tf "$WORK/micom-read.jar" > "$WORK/jar-contents.txt"
if grep -Eq '^(com/hkmc/|android/)' "$WORK/jar-contents.txt"; then
  echo 'OEM and Android classes must not be packaged in the client JAR.' >&2
  exit 1
elif [ $? -ne 1 ]; then
  echo 'Could not search the JAR contents.' >&2
  exit 1
fi
echo 'OEM and Android classes excluded from client JAR: passed'

mkdir -p "$WORK/consumer" "$WORK/host"
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
  -classpath "$WORK/micom-read.jar:$WORK/hscan-read.jar:$WORK/hscan-signatures.jar" -d "$WORK/consumer" \
  "$HERE/src/test/consumer/IgnitionConsumerCompile.java" \
  "$HERE/src/test/consumer/VehicleConsumerCompile.java" \
  "$HERE/src/test/consumer/VehicleSessionConsumerCompile.java"
echo 'Ignition and speed API consumer compile against API 17: passed'
"$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -classpath "$WORK/micom-read.jar:$WORK/hscan-read.jar:$WORK/hscan-signatures.jar:$WORK/consumer" -d "$WORK/host" \
  "$HERE/src/test/android/content/Context.java" \
  "$PROJECT/probes/hscan-read/src/test/android/os/Looper.java" \
  "$PROJECT/probes/hscan-read/src/test/android/os/Handler.java" \
  "$HERE/src/test/com/hkmc/VehicleInfoManager.java" \
  "$HERE/src/test/com/hkmc/bcm/BCMManager.java" \
  "$HERE/src/test/com/hkmc/bcm/BCMPowerListener.java" \
  "$HERE/src/test/com/hkmc/micom/VehicleInfoManager.java" \
  "$HERE/src/test/com/hkmc/micom/VehicleInfoListener.java" \
  "$PROJECT/probes/hscan-read/src/test/com/hkmc/telematics/hscan/tm_interface/TM_HSCANAdapter.java" \
  "$PROJECT/probes/hscan-read/src/test/com/hkmc/telematics/hscan/tm_interface/RSSListener/HSRSSSignalStatus.java" \
  "$PROJECT/probes/hscan-read/src/test/com/hkmc/telematics/hscan/tm_interface/milListener/HSMILStatus.java" \
  "$PROJECT/probes/hscan-read/src/test/com/hkmc/telematics/hscan/tm_interface/milListener/HSMILListener.java" \
  "$HERE/src/test/org/jsapi/micom/IgnitionObserverTest.java" \
  "$HERE/src/test/org/jsapi/micom/MicomSpeedLifecycleTest.java" \
  "$HERE/src/test/org/jsapi/micom/VehicleConsumerTest.java" \
  "$HERE/src/test/org/jsapi/micom/VehicleDataSessionTest.java"
"$JDK_BIN/java" -cp "$WORK/micom-read.jar:$WORK/hscan-read.jar:$WORK/consumer:$WORK/host:$WORK/hscan-signatures.jar" org.jsapi.micom.MicomSpeedLifecycleTest
"$JDK_BIN/java" -cp "$WORK/micom-read.jar:$WORK/hscan-read.jar:$WORK/consumer:$WORK/host:$WORK/hscan-signatures.jar" org.jsapi.micom.IgnitionObserverTest
"$JDK_BIN/java" -cp "$WORK/micom-read.jar:$WORK/hscan-read.jar:$WORK/consumer:$WORK/host:$WORK/hscan-signatures.jar" org.jsapi.micom.VehicleConsumerTest
"$JDK_BIN/java" -cp "$WORK/micom-read.jar:$WORK/hscan-read.jar:$WORK/consumer:$WORK/host:$WORK/hscan-signatures.jar" org.jsapi.micom.VehicleDataSessionTest

# This temporary package checks build integration without creating an installable test app.
BUILD_TOOLS=${ANDROID_BUILD_TOOLS:-"$HOME/Library/Android/sdk/build-tools/35.0.0"}
if [ -x "$BUILD_TOOLS/d8" ] && [ -x "$BUILD_TOOLS/aapt" ] && [ -x "$BUILD_TOOLS/dexdump" ]; then
  mkdir -p "$WORK/signatures" "$WORK/dex"
  "$JDK_BIN/javac" -source 7 -target 7 -Xlint:-options -bootclasspath "$SDK_JAR" \
    -d "$WORK/signatures" \
    "$HERE/src/compileOnly/java/com/hkmc/micom/VehicleInfoListener.java" \
    "$HERE/src/compileOnly/java/com/hkmc/micom/VehicleInfoManager.java" \
    "$HERE/src/compileOnly/java/com/hkmc/VehicleInfoManager.java" \
    "$HERE/src/compileOnly/java/com/hkmc/bcm/BCMManager.java" \
    "$HERE/src/compileOnly/java/com/hkmc/bcm/BCMPowerListener.java" \
    "$PROJECT/probes/hscan-read/src/compileOnly/java/com/hkmc/telematics/hscan/tm_interface/RSSListener/HSRSSSignalStatus.java" \
    "$PROJECT/probes/hscan-read/src/compileOnly/java/com/hkmc/telematics/hscan/tm_interface/TM_HSCANAdapter.java" \
    "$PROJECT/probes/hscan-read/src/compileOnly/java/com/hkmc/telematics/hscan/tm_interface/milListener/HSMILStatus.java" \
    "$PROJECT/probes/hscan-read/src/compileOnly/java/com/hkmc/telematics/hscan/tm_interface/milListener/HSMILListener.java"
  "$JDK_BIN/jar" cf "$WORK/signatures.jar" -C "$WORK/signatures" .
  "$JDK_BIN/jar" cf "$WORK/consumer.jar" -C "$WORK/consumer" .
  JAVA_HOME="${JAVA_17_HOME:-"$PROJECT/../toolchains/jdk-17.0.21+9/Contents/Home"}" \
    "$BUILD_TOOLS/d8" --min-api 17 --lib "$SDK_JAR" --classpath "$WORK/signatures.jar" \
    --output "$WORK/dex" "$WORK/micom-read.jar" "$WORK/hscan-read.jar" "$WORK/consumer.jar"
  "$BUILD_TOOLS/aapt" package -M "$HERE/src/test/consumer/AndroidManifest.xml" \
    -I "$SDK_JAR" -F "$WORK/consumer.apk"
  (cd "$WORK/dex" && "$BUILD_TOOLS/aapt" add "$WORK/consumer.apk" classes.dex >/dev/null)
  "$BUILD_TOOLS/dexdump" "$WORK/dex/classes.dex" > "$WORK/dexdump.txt"
  "$BUILD_TOOLS/aapt" dump xmltree "$WORK/consumer.apk" AndroidManifest.xml > "$WORK/manifest.txt"
  python3 - "$WORK/dex/classes.dex" "$WORK/dexdump.txt" "$WORK/manifest.txt" \
    "$WORK/consumer.apk" "$HERE/src/test/consumer/AndroidManifest.xml" \
    "$HERE/src/main/AndroidManifest.xml" "$PROJECT/probes/hscan-read/src/main/AndroidManifest.xml" <<'PY'
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET
import zipfile

dex = Path(sys.argv[1]).read_bytes()
dump = Path(sys.argv[2]).read_text()
manifest = Path(sys.argv[3]).read_text()
if dex[:8] != b'dex\n035\0':
    raise SystemExit('Expected API 17-compatible DEX 035 header')
with zipfile.ZipFile(sys.argv[4]) as apk:
    if apk.read('classes.dex') != dex:
        raise SystemExit('APK does not contain the checked DEX')
for name in ('org/jsapi/micom/consumer/VehicleConsumerCompile',
             'org/jsapi/micom/IgnitionObserver', 'org/jsapi/micom/MicomReadClient',
             'org/jsapi/hscan/HscanReadClient'):
    if "Class descriptor  : 'L" + name + ";'" not in dump:
        raise SystemExit('Missing DEX class ' + name)
if re.search(r"Class descriptor\s*:\s*'L(?:com/hkmc|android)/", dump):
    raise SystemExit('OEM or Android class packaged in DEX')
for text in ('automotive', 'com.hkmc.ext.hcan', 'com.hkmc.permission.AUTOMOTIVE_STATE'):
    if '"' + text + '"' not in manifest:
        raise SystemExit('Missing packaged manifest entry ' + text)
if not re.search(r'minSdkVersion.*0x11', manifest):
    raise SystemExit('Missing API 17 minimum in packaged manifest')
android = '{http://schemas.android.com/apk/res/android}'
fixture = ET.parse(sys.argv[5]).getroot()
fixture_libraries = {node.get(android + 'name'): node.get(android + 'required')
                     for node in fixture.findall('./application/uses-library')}
fixture_permissions = {node.get(android + 'name') for node in fixture.findall('./uses-permission')}
for source in sys.argv[6:]:
    root = ET.parse(source).getroot()
    for library in root.findall('./application/uses-library'):
        name = library.get(android + 'name')
        if fixture_libraries.get(name) != library.get(android + 'required'):
            raise SystemExit('Fixture library declaration differs from source: ' + str(name))
    for permission in root.findall('./uses-permission'):
        if permission.get(android + 'name') not in fixture_permissions:
            raise SystemExit('Fixture missing source permission')
library_blocks = re.findall(r'E: uses-library\b[^\n]*\n((?:\s+A:.*\n)+)', manifest)
for name in fixture_libraries:
    matches = [block for block in library_blocks if '"' + name + '"' in block]
    if len(matches) != 1 or not re.search(r'required.*0x(?:ffffffff|1)\b', matches[0]):
        raise SystemExit('Packaged library must occur once and be required: ' + name)
print('API 17 DEX and temporary APK manifest checks: passed')
PY
else
  echo "Android build tools not found: $BUILD_TOOLS; set ANDROID_BUILD_TOOLS." >&2
  exit 1
fi
