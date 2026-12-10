package org.jsapi.tester;
import java.util.LinkedHashMap;
import java.util.Map;
public final class TraceHeaderHostTest {
    public static void main(String[] args) {
        Map<String, Object> input = new LinkedHashMap<String, Object>();
        input.put("build.product", "test"); input.put("build.serial", "forbidden");
        input.put("android_id", "forbidden"); input.put("library.commit", null);
        Map<String, Object> result = TraceHeader.allowed(input);
        if (result.size() != 2 || !"test".equals(result.get("build.product")) || !result.containsKey("library.commit"))
            throw new AssertionError("header projection");
        System.out.println("TraceHeaderHostTest: 1 passed");
    }
}
