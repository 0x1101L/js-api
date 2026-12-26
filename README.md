# js-api

[한국어](README_ko.md)

A library and test tooling that lets Android apps read vehicle data from Hyundai head units through **one common interface**. The first targets are the Veloster JS, PD and JSN head units (Android 4.2.2 / API 17, Java 7). The app picks a vehicle type when it opens a session; the library selects the matching decoder profile and delivers the same signal IDs, units and states for every vehicle.

> **Status: prototype.** Decoders and the session layer are verified on a host JVM against Android API 17 stubs and synthetic input. Access permissions and live signal delivery on a real head unit are **not yet verified**. Treat every signal as a candidate until the support table in the reference says otherwise.

## What it can do

| Capability | Details |
|---|---|
| Choose the vehicle at start | `JsApi.open(context, VehicleType.JS_KR \| PD_KR \| JSN_KR, settings)` |
| Read and subscribe to signals | `getSignal(id)` / `subscribeSignal(id, listener)` return `SignalReading<T>` with value, unit, source, receive time and state |
| Honest data states | Invalid data is `value = null` plus a state: `NOT_RECEIVED`, `STALE`, `UNSUPPORTED`, `PERMISSION_DENIED`, `ERROR`. A valid `0` or `false` is never confused with "no data" |
| Plugin status | One status API for all vehicles (`getStatus()`, `subscribeStatus()`); `LIMITED` mode when the device does not match the selected profile |
| Multiple sources per signal | An HSCAN reading wins when valid; otherwise the newest valid reading from another source is used, and HSCAN takes over again when it returns |
| Unit conversion | km/h↔mph, km↔mi, °C↔°F, psi/bar↔kPa, N·m↔kgf·m/lb·ft, PS↔hp/kW, km/L↔L/100km/mpg. The original receive time is kept when units change at runtime |
| Raw data for debugging | `getRawSnapshot()` returns the latest raw input per source and kind; `subscribeRaw()` streams raw events. The tester app can save the snapshot as JSON |
| Real and fake adapters | The same API runs against fake or replayed data on a host or in app development |

The plugin exposes a profile-specific candidate signal list. It includes additional environment, electrical, driver and chassis signals such as ambient temperature, battery state, accelerator pedal, steering and stability-system state, plus `drive.mode` on JS. The [API reference](docs/vehicle_plugin_reference.md#프로필별-신호-목록) lists each session capability by vehicle and separates it from the HSCAN decoder paths. These are library support declarations, not proof of current HMD5 permissions or live delivery; host replay checks do not establish Android runtime or vehicle behavior.

**Not in scope yet:** vehicle control commands, media (Bluetooth/AVRCP) in the plugin API, and shared use of one session by several apps. The Dashboard connects through its own adapter with this JAR inside the app; that adapter lives in the Dashboard project. JS DCT temperature requests (off by default), the transmission type, the trial fuel economy signal, the rear-camera screen signal (`vehicle.rear_view`) and the phone battery and cellular levels (`phone.*`) are implemented and checked on a host only; they are not verified on the vehicle.

## Quick look

```java
VehicleSession.Settings settings = VehicleSession.Settings.profileDefaults(false);
VehicleSession session = JsApi.open(context, VehicleType.JS_KR, settings);

Subscription speed = session.subscribeSignal("vehicle.speed", new VehicleSession.SignalListener() {
    public void onSignal(SignalReading<?> reading) {
        if (reading.isAvailable()) show(((Number) reading.getValue()).doubleValue());
        else showPlaceholder(reading.getState());
    }
});

speed.close();
session.close();
```

## Repository layout

```text
js-api/
├── docs/        Developer guides: integration, API reference, tester debugging
├── library/
│   ├── vehicle-api-core/          Common API, session, units, fake adapter
│   └── vehicle-api-integration/   Vehicle profiles, decoders, data-source wiring, SDK build
├── apps/
│   ├── hscan-tester/              Diagnostic app: source/signal status, raw snapshot export,
│   │                              frame trace recording
│   └── hscan-tester-consumer/     Sample app that binds to the tester's service
├── probes/      Research modules for individual data paths
│                (hscan-read, hscan-mux-read, micom-read, provider-read, provider-observe,
│                 hscan-diagnostic-broadcast, nmode-performance, tappservice-read)
├── scripts/     Host checks (checks.py), guided on-vehicle session (field_session.py),
│                and firmware analysis helpers
├── handoff/     Signed test APKs published for on-vehicle testing
└── settings.gradle   Module list (builds currently run through the shell scripts)
```

Every module uses the standard Android source layout: `src/main/java`, `src/test` where the module has tests, and `src/compileOnly` for OEM class stubs that are never packaged. Only modules that build an APK (`apps/*`, `probes/hscan-read`, `probes/micom-read`) have `src/main/AndroidManifest.xml`. Modules are checked by their own `check.sh` and built by `build.sh` where one exists; `hscan-tester-consumer` is built and checked by `apps/hscan-tester/build.sh`.

## Build and check

Requirements: JDK 17 (compiling with `-source 7 -target 7`), the Android API 17 `android.jar`, and Android build-tools for APK packaging. Point the scripts at them with `JAVA_17_HOME` and `ANDROID_17_JAR`.

```sh
# Plugin JAR for app developers (API 17 / Java 7)
sh library/vehicle-api-integration/build-sdk.sh build/artifacts/js-api-plugin-api17.jar --plugin-only

# All host checks: API 17 compile, decoder replay, session and fake tests, APK packaging/signing
python3 scripts/checks.py host --output build/results/host-check.json
```

Host checks cover compilation, decoders and session logic. They do not prove Android runtime behavior, OEM permissions or on-vehicle values.

## Documentation

- [App integration guide](docs/vehicle_plugin_integration.md) — build the JAR, open a session, subscribe, change units, close
- [API reference](docs/vehicle_plugin_reference.md) — types, methods, `null` and state semantics, threading
- [Tester debugging guide](docs/vehicle_plugin_debugging.md) — run the tester, export raw snapshots, read the JSON

The guides label what is part of the contract and what has been confirmed on a host, on Android, or on a vehicle.

## Safety

The library is read-only. It sends no vehicle control commands. On-vehicle testing is done by the user with their own device and ADB; nothing in this repository connects to a vehicle on its own.

## Third-party code

The telemetry decoders are ported from the MIT-licensed Dashboard project; see `library/vehicle-api-integration/src/main/java/org/jsapi/integration/telemetry/DASHBOARD_LICENSE.txt`. A license for this repository has not been declared yet.
