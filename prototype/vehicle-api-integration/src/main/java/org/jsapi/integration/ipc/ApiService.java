package org.jsapi.integration.ipc;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import org.jsapi.core.VehicleApi;

/** Base bound service for exporting a real or fake VehicleApi to app processes. */
public abstract class ApiService extends Service {
    private VehicleApi vehicleApi;
    private ApiServiceBinder binder;

    /** Return the implementation this service exports; use the same factory as in-process apps. */
    protected abstract VehicleApi createVehicleApi(Context context);

    public void onCreate() {
        super.onCreate();
        Context application = getApplicationContext();
        vehicleApi = createVehicleApi(application == null ? this : application);
        if (vehicleApi == null) throw new IllegalStateException("createVehicleApi returned null");
        binder = new ApiServiceBinder(vehicleApi);
    }

    public IBinder onBind(Intent intent) {
        if (binder == null) throw new IllegalStateException("API service is not initialized");
        return binder;
    }

    public void onDestroy() {
        try {
            if (binder != null) binder.shutdown();
        } finally {
            try {
                if (vehicleApi != null) vehicleApi.close();
            } finally {
                binder = null;
                vehicleApi = null;
                super.onDestroy();
            }
        }
    }
}
