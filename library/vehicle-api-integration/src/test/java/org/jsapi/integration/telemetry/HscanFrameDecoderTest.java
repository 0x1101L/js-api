// Dashboard/js 78edc0b; MIT license in main telemetry/DASHBOARD_LICENSE.txt.
package org.jsapi.integration.telemetry;

/** Synthetic framing tests only; no private vehicle capture is required. */
public final class HscanFrameDecoderTest {
    static int checks;
    static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }
    static void checksum(byte[] b) {
        b[263] = 0;
        for (int i = 0; i < 263; i++) b[263] ^= b[i];
    }
    static byte[] frame(int function, byte[] value) {
        byte[] b = new byte[264];
        int[] header = {255, 11, 142, 1, 139, 199, 1, 0, 199, 1, 0};
        for (int i = 0; i < header.length; i++) b[i] = (byte) header[i];
        b[11] = (byte) function; b[12] = (byte) value.length;
        System.arraycopy(value, 0, b, 13, value.length); checksum(b); return b;
    }
    public static void main(String[] args) {
        check(org.jsapi.integration.plugin.JsApi.eligibilityReason(17, "pd_kr", org.jsapi.plugin.VehicleType.PD_KR) == null,
                "explicit PD compatible");
        check(org.jsapi.integration.plugin.JsApi.eligibilityReason(17, "js_kr", org.jsapi.plugin.VehicleType.PD_KR) != null,
                "mismatched profile limited");
        check(org.jsapi.integration.plugin.JsApi.eligibilityReason(17, null, org.jsapi.plugin.VehicleType.JS_KR) != null,
                "unknown product limited");
        final int[] count = {0}; final long[] timestamp = {0};
        HscanFrameDecoder decoder = new HscanFrameDecoder(new HscanFrameDecoder.Sink() {
            public void record(int function, byte[] data, long at) {
                count[0]++; timestamp[0] = at;
            }
        });
        byte[] good = frame(7, new byte[] {0, 0, 70, 64, 31, 0, 0, 0});
        for (int chunk : new int[] {1, 7, 263, 264}) {
            decoder.reset(); int before = count[0];
            for (int i = 0; i < good.length; i += chunk)
                decoder.accept(good, i, Math.min(chunk, good.length - i), 1000);
            check(count[0] == before + 1, "fragment size " + chunk);
        }
        int before = count[0];
        byte[] bad = good.clone(); bad[30] ^= 1;
        decoder.accept(bad, 0, 264, 1);
        check(count[0] == before, "bad checksum rejected");
        bad = good.clone(); bad[9] = 2; bad[21] = 0x23; bad[22] = 9; checksum(bad);
        decoder.accept(bad, 0, 264, 1);
        check(count[0] == before, "malformed second item rejects entire batch");
        bad = good.clone(); bad[200] = 1; checksum(bad);
        decoder.accept(bad, 0, 264, 1);
        check(count[0] == before, "nonzero padding rejected");
        bad = good.clone(); bad[9] = 85; checksum(bad);
        decoder.accept(bad, 0, 264, 1);
        check(count[0] == before, "oversized count rejected");
        bad = good.clone(); bad[8] = (byte) 200; checksum(bad);
        decoder.accept(bad, 0, 264, 1);
        check(count[0] == before, "wrong payload type rejected");
        decoder.accept(new byte[] {1, 2, (byte) 255, 11}, 0, 4, 1);
        decoder.accept(good, 0, 100, 1);
        check(count[0] == before, "partial frame withheld");
        decoder.accept(good, 100, 164, 123);
        check(count[0] == ++before && timestamp[0] == 123, "resync and completion timestamp");
        decoder.accept(good, 0, 100, 1); decoder.reset();
        decoder.accept(good, 100, 164, 1);
        check(count[0] == before, "reset cannot join old fragments");
        decoder.accept(good, 0, 264, 2);
        check(count[0] == ++before, "fresh frame after reset");
        decoder.accept(frame(0x68, new byte[8]), 0, 264, 2);
        decoder.accept(frame(7, new byte[5]), 0, 264, 2);
        check(count[0] == before, "unknown function and wrong known size ignored");
        for (int function : new int[] {0x23, 0x53, 0x5a, 0x6e}) {
            byte[] value = frame(function, new byte[function == 0x53 ? 5 : 8]);
            decoder.accept(value, 0, 264, 2);
            check(count[0] == ++before, "allowlisted function " + function);
        }
        final int[] pdCount={0},jsCount={0};
        HscanFrameDecoder pd=new HscanFrameDecoder(new HscanFrameDecoder.Sink(){public void record(int f,byte[] d,long at){pdCount[0]++;}},HscanProfile.Kind.PD);
        HscanFrameDecoder js=new HscanFrameDecoder(new HscanFrameDecoder.Sink(){public void record(int f,byte[] d,long at){jsCount[0]++;}},HscanProfile.Kind.JS);
        for(int function:new int[]{0,8,9,0x0a,0x0b,0x0d,0x13,0x14,0x1d,0x1e}){byte[] f=frame(function,new byte[8]);pd.accept(f,0,f.length,3);js.accept(f,0,f.length,3);}
        for(int[] item:new int[][]{{2,4},{0x19,5},{0x1c,4},{0x20,6}}){byte[] f=frame(item[0],new byte[item[1]]);pd.accept(f,0,f.length,3);js.accept(f,0,f.length,3);}
        check(pdCount[0]==14&&jsCount[0]==14,"PD and JS use the full shared PD signal table");
        js.accept(frame(0x5a,new byte[8]),0,264,4);js.accept(frame(0x6e,new byte[8]),0,264,4);
        check(jsCount[0]==14,"JS does not inherit JSN-only functions");
        byte[] mode=frame(0x04,new byte[]{0,0,0,0,0,0x30,0,0});
        js.accept(frame(0x04,new byte[7]),0,264,5);
        check(jsCount[0]==14,"wrong drive mode length rejected");
        js.accept(mode,0,264,6);pd.accept(mode,0,264,6);decoder.accept(mode,0,264,6);
        check(jsCount[0]==15&&pdCount[0]==14&&count[0]==before,"eight-byte drive mode frame is JS only");
        byte[] fuelTrial=frame(0x22,new byte[6]);
        js.accept(fuelTrial,0,264,7);pd.accept(fuelTrial,0,264,7);decoder.accept(fuelTrial,0,264,7);
        check(jsCount[0]==16&&pdCount[0]==14&&count[0]==before,"six-byte trial is JS only");
        js.accept(frame(0x01,new byte[8]),0,264,8);pd.accept(frame(0x01,new byte[8]),0,264,8);
        check(jsCount[0]==17&&pdCount[0]==14,"gateway switches are JS only");
        for(int[] item:new int[][]{{0x03,4},{0x1b,8}}){byte[] f=frame(item[0],new byte[item[1]]);js.accept(f,0,264,8);pd.accept(f,0,264,8);decoder.accept(f,0,264,8);}
        js.accept(frame(0x03,new byte[8]),0,264,8);
        check(jsCount[0]==19&&pdCount[0]==14&&count[0]==before,"odometer and brake records are JS only");
        js.accept(frame(0x21,new byte[8]),0,264,8);
        check(jsCount[0]==19,"old JS eight-byte candidate rejected");
        System.out.println("PASS " + checks + " synthetic HSCAN decoder checks");
    }
}
