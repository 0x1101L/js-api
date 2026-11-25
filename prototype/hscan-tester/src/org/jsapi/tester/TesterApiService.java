package org.jsapi.tester;

import android.content.Context;
import org.jsapi.core.VehicleApi;
import org.jsapi.integration.PrototypeVehicleApiFactory;
import org.jsapi.integration.ipc.ApiService;

/** Bound-service host that exports the same prototype API used by the tester activity. */
public final class TesterApiService extends ApiService {
    @Override protected VehicleApi createVehicleApi(Context context) {
        return PrototypeVehicleApiFactory.create(context);
    }
}
