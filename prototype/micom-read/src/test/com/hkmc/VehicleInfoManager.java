package com.hkmc;

import android.content.Context;
import com.hkmc.bcm.BCMManager;

public class VehicleInfoManager {
    public static String BCM_SERVICE = "bcm";
    public static Object service = new BCMManager();
    public static VehicleInfoManager getInstance(Context context) { return new VehicleInfoManager(); }
    public Object getService(String name) { return service; }
}
