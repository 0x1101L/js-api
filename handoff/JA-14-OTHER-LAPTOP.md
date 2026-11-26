# JA-14 handoff for another laptop

> **Archived handoff — not an active procedure.** Every checklist and command below is preserved from the old handoff for historical context only. Do not follow it, build or install its APK, or treat its JS V119 label as the current target or as HMD5 evidence. The sole current static reference is [the HMD5 image record](../10_specification/current_hmd5_baseline_2026-11-26.md). Any later runtime work needs a separate approved scope and separately attributed evidence. JA-24 does not create an APK or perform ADB/device work.

Archived original instruction (retired): “Use this checkout and the included Tester APK to perform the user-run JA-14 check on the JS V119 head unit.”

## Historical Tester APK reference

- `js-api-vehicle-tester-20261125-ja11.apk`
- SHA-256: `3e5a4bc5d1e7e3b42747b6cafa8a0811e290d0f3f904448e0a0a0e1371d4e37a`
- API 17 / minSdk 17 / targetSdk 17; signature verification passed.
- The separate consumer APK is unnecessary for JA-14.

## Retired user checklist (preserved, not executable)

1. Confirm that the target is the JS V119 head unit. Record the visible firmware/build identifier and test time separately; the diagnostic JSON does not identify the vehicle.
2. Record actual test conditions, including parked state and ignition state. Do not include VIN, ADB serial, or account data in the report.
3. On the laptop connected to the vehicle, use the repository's `adb-preflight` procedure in `README.md` with the explicitly confirmed ADB serial. Review its output before sharing because build properties can identify the device.
4. Verify the APK SHA-256, install it, launch Tester, and wait for API service connection.
5. While parked, tap **전체 차량 API 경로 진단 및 JSON 저장** once. Wait for the saved-file message. The scan starts the sources, checks available paths, then allows up to 2.5 seconds for asynchronous status updates.
6. If later callback states arrive, tap **현재 상태 JSON 다시 저장** and record the newer filename.
7. Run `python3 scripts/checks.py adb-collect` as documented in the root README. Include the sanitized result JSON, the separately recorded JS V119 build identifier, test conditions, test time, and APK SHA-256 in the analysis handoff.

## Historical analysis request (not active)

Compare `climate-datc`, `body-bcm`, and `nmode-app-surface` with the JA-11 evidence. Classify observed service binding, permission, and ABI states. Treat a service bind or discovered method descriptor as access-surface evidence only; it does not prove getter behavior, callback delivery, or vehicle signal meaning. Do not request signal values or raw payloads, and do not issue vehicle controls, CAN writes, or setting changes.

The diagnostic JSON includes source/signal states, source IDs, receive times, error codes, and available unit/value-type metadata. It excludes signal values and raw payloads. Its `device_identity` field is a fixed “not independently verified” value, so provide the build identifier and conditions separately.

## Historical repository-scope note

The original handoff stated that its transfer repository excluded original OEM firmware APK/ODEX files, evidence captures, local `@memory`, generated build output, and older APK/JAR artifacts, and that the verified JA-14 Tester APK was included under `handoff/`. This archived statement does not assert the current checkout contains that APK.
