package org.jsapi.tester;

import java.util.LinkedHashMap;
import java.util.Map;

/** Explicit projection prevents unapproved device identifiers entering a trace. */
final class TraceHeader {
    private static final String[] KEYS = {"build.product", "build.device", "build.model", "build.board",
        "build.brand", "build.manufacturer", "build.sdk_int", "build.release", "build.incremental",
        "build.display", "build.id", "build.type", "build.tags", "build.fingerprint", "app.package",
        "app.version_name", "app.version_code", "app.signing_sha256", "app.apk_sha256", "library.commit",
        "vehicle_note.transmission", "vehicle_note.market", "vehicle_note.nmode_present", "sources.hscan",
        "sources.nmode", "sources.micom", "sources.bcm", "sources.pgs", "sources.dct", "sources.regulation"};
    static Map<String, Object> allowed(Map<String, ?> input) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        for (String key : KEYS) if (input.containsKey(key)) result.put(key, input.get(key));
        return result;
    }
}
