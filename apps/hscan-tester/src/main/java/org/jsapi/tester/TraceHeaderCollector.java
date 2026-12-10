package org.jsapi.tester;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

final class TraceHeaderCollector {
    static Map<String, Object> collect(Context context, String transmission, String market, Boolean nmode)
            throws Exception {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("build.product", Build.PRODUCT); m.put("build.device", Build.DEVICE);
        m.put("build.model", Build.MODEL); m.put("build.board", Build.BOARD);
        m.put("build.brand", Build.BRAND); m.put("build.manufacturer", Build.MANUFACTURER);
        m.put("build.sdk_int", Integer.valueOf(Build.VERSION.SDK_INT));
        m.put("build.release", Build.VERSION.RELEASE); m.put("build.incremental", Build.VERSION.INCREMENTAL);
        m.put("build.display", Build.DISPLAY); m.put("build.id", Build.ID);
        m.put("build.type", Build.TYPE); m.put("build.tags", Build.TAGS); m.put("build.fingerprint", Build.FINGERPRINT);
        PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNATURES);
        m.put("app.package", context.getPackageName()); m.put("app.version_name", info.versionName);
        m.put("app.version_code", Integer.valueOf(info.versionCode));
        if (info.signatures != null && info.signatures.length == 1)
            m.put("app.signing_sha256", hex(MessageDigest.getInstance("SHA-256").digest(info.signatures[0].toByteArray())));
        InputStream input = new FileInputStream(context.getApplicationInfo().sourceDir);
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192]; int n;
            while ((n = input.read(buffer)) != -1) hash.update(buffer, 0, n);
            m.put("app.apk_sha256", hex(hash.digest()));
        } finally { input.close(); }
        String commit = null;
        try {
            input = context.getAssets().open("trace-commit.txt");
            try {
                byte[] data = new byte[64]; int n = input.read(data);
                if (n > 0) { String s = new String(data, 0, n, "UTF-8").trim();
                    if (s.matches("[0-9a-f]{7,40}(-dirty)?")) commit = s; }
            } finally { input.close(); }
        } catch (java.io.IOException ignored) { }
        m.put("library.commit", commit);
        m.put("vehicle_note.transmission", transmission); m.put("vehicle_note.market", market);
        m.put("vehicle_note.nmode_present", nmode);
        return TraceHeader.allowed(m);
    }
    private static String hex(byte[] bytes) {
        char[] chars = "0123456789abcdef".toCharArray(), out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) { out[i * 2] = chars[(bytes[i] & 255) >>> 4]; out[i * 2 + 1] = chars[bytes[i] & 15]; }
        return new String(out);
    }
}
