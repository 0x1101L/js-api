package org.jsapi.micom;

import android.content.Context;
import com.hkmc.bcm.BCMManager;
import com.hkmc.telematics.hscan.tm_interface.TM_HSCANAdapter;
import org.jsapi.micom.consumer.VehicleConsumerCompile;

public final class VehicleConsumerTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        VehicleConsumerCompile consumer = new VehicleConsumerCompile();
        Context context = new Context();
        BCMManager bcm = new BCMManager();
        com.hkmc.VehicleInfoManager.service = bcm;
        final boolean[] ignition = {false};
        final int[] speed = {0};
        IgnitionObserver ignitionObserver = consumer.observeIgnition(context, new IgnitionObserver.Callback() {
            public void onIgnitionChanged(boolean value) { ignition[0] = value; }
        });
        MicomReadClient speedObserver = consumer.observeSpeed(context, new MicomReadClient.Callback() {
            public void onSpeedChanged(int value) { speed[0] = value; }
            public void onGearStatus(int value) { }
            public void onParkingStatus(boolean value) { }
        });
        check(ignitionObserver.getLastValue() == null && speedObserver.getLastSpeedRaw() == null,
                "observers begin without callback values");
        bcm.listener.onIgnitionChanged(true);
        com.hkmc.micom.VehicleInfoManager.instance.listener.onVehicleSpeedChanged(13);
        TM_HSCANAdapter.speedResult = Float.valueOf(42.0f);
        check(ignition[0] && speed[0] == 13 && consumer.readSpeed(context) == 42.0f,
                "independent sources reach the consumer");
        check(Boolean.TRUE.equals(ignitionObserver.getLastValue())
                && Integer.valueOf(13).equals(speedObserver.getLastSpeedRaw()), "last values retained");
        ignitionObserver.close();
        speedObserver.close();
        check(bcm.listener == null && com.hkmc.micom.VehicleInfoManager.instance.listener == null,
                "both subscriptions are released");
        System.out.println("Independent HSCAN and MICOM consumer host fake checks: passed");
    }
}
