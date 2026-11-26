#!/bin/sh
set -eu
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
ROOT=$(CDPATH= cd -- "$HERE/../.." && pwd)
JDK=${JAVA_17_HOME:-"$ROOT/../toolchains/jdk-17.0.21+9/Contents/Home"}
TOOLS=${ANDROID_BUILD_TOOLS:-"$HOME/Library/Android/sdk/build-tools/35.0.0"}
mkdir -p "$ROOT/build/tmp"
WORK=$(mktemp -d "$ROOT/build/tmp/hscan-tester-check.XXXXXXXX")
trap 'rm -rf "$WORK"' EXIT HUP INT TERM
TESTER_OUT="$WORK/tester.apk"
CONSUMER_OUT="$WORK/consumer.apk"

sh "$HERE/build.sh" "$TESTER_OUT" "$CONSUMER_OUT"
TESTER_CERT=$(JAVA_HOME="$JDK" "$TOOLS/apksigner" verify --print-certs \
  --min-sdk-version 17 "$TESTER_OUT" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')
CONSUMER_CERT=$(JAVA_HOME="$JDK" "$TOOLS/apksigner" verify --print-certs \
  --min-sdk-version 17 "$CONSUMER_OUT" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')
[ -n "$TESTER_CERT" ] && [ "$TESTER_CERT" = "$CONSUMER_CERT" ] || {
  echo 'Tester and external consumer do not share the same signer certificate' >&2
  exit 1
}
"$TOOLS/aapt" dump badging "$TESTER_OUT" | rg -q "^package: name='org.jsapi.tester'"
"$TOOLS/aapt" dump badging "$CONSUMER_OUT" | rg -q "^package: name='org.jsapi.tester.consumer'"

verify_manifest() {
  APK=$1
  KIND=$2
  MANIFEST=$("$TOOLS/aapt" dump xmltree "$APK" AndroidManifest.xml)
  printf '%s\n' "$MANIFEST" | python3 -c '
import re
import sys

kind = sys.argv[1]
lines = sys.stdin.read().splitlines()

def elements(tag):
    found = []
    for index, line in enumerate(lines):
        match = re.match(r"^( *)E: " + re.escape(tag) + r"(?:\s|$)", line)
        if not match:
            continue
        indent = len(match.group(1))
        end = index + 1
        while end < len(lines):
            child = re.match(r"^( *)E: ", lines[end])
            if child and len(child.group(1)) <= indent:
                break
            end += 1
        found.append(lines[index:end])
    return found

def attr(block, name):
    pattern = r"\bandroid:" + re.escape(name) + r"(?:\(0x[0-9a-fA-F]+\))?=(.*)$"
    for line in block:
        match = re.search(pattern, line)
        if match:
            value = match.group(1).strip()
            quoted = re.match(r"\"([^\"]*)\"", value)
            return quoted.group(1) if quoted else value
    return None

def require(condition, message):
    if not condition:
        raise SystemExit(message)

manifest = elements("manifest")
sdk = elements("uses-sdk")
require(len(manifest) == 1 and len(sdk) == 1,
        "APK manifest is missing its package or SDK declaration")
expected_package = "org.jsapi.tester" if kind == "tester" else "org.jsapi.tester.consumer"
package_lines = [line for line in manifest[0] if "A: package=" in line]
require(len(package_lines) == 1 and
        ("package=\"" + expected_package + "\"") in package_lines[0],
        "APK package name does not match the " + kind + " contract")
min_sdk = attr(sdk[0], "minSdkVersion") or ""
target_sdk = attr(sdk[0], "targetSdkVersion") or ""
require((min_sdk == "17" or re.search(r"\)0x11(?:\s|$)", min_sdk)) and
        (target_sdk == "17" or re.search(r"\)0x11(?:\s|$)", target_sdk)),
        "APK minSdkVersion and targetSdkVersion must both be 17")

if kind == "tester":
    first_test = [block for block in elements("activity")
                  if attr(block, "name") in
                  (".FirstTestActivity", "org.jsapi.tester.FirstTestActivity")]
    require(len(first_test) == 1, "APK is missing its first-test activity")
    exported = attr(first_test[0], "exported") or ""
    require(exported == "false" or re.search(r"\)0x0(?:\s|$)", exported),
            "First-test activity must be private to the tester")
    permission_name = "org.jsapi.tester.permission.BIND_VEHICLE_API"
    services = [block for block in elements("service")
                if attr(block, "name") in (".TesterApiService", "org.jsapi.tester.TesterApiService")]
    require(len(services) == 1, "APK does not contain exactly one TesterApiService")
    exported = attr(services[0], "exported") or ""
    require(exported == "true" or re.search(r"\)0xffffffff(?:\s|$)", exported),
            "TesterApiService must be exported")
    require(attr(services[0], "permission") == permission_name,
            "TesterApiService is missing its binding permission")
    declarations = [block for block in elements("permission")
                    if attr(block, "name") == permission_name]
    protection = attr(declarations[0], "protectionLevel") if len(declarations) == 1 else None
    require(protection is not None and
            (protection == "signature" or re.search(r"\)0x2(?:\s|$)", protection)),
            "Binding permission must be declared with signature protection")
else:
    requests = [block for block in elements("uses-permission")
                if attr(block, "name") == "org.jsapi.tester.permission.BIND_VEHICLE_API"]
    require(len(requests) == 1,
            "Consumer APK does not request the tester binding permission")
' "$KIND"
}

verify_manifest "$TESTER_OUT" tester
verify_manifest "$CONSUMER_OUT" consumer
echo 'API 17 tester and external consumer APKs build, verify, and share a signer.'
