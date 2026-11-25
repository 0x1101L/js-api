package org.jsapi.integration;

import android.content.Context;
import android.os.Parcel;
import android.os.Parcelable;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import org.jsapi.core.RealVehicleAdapter;
import org.jsapi.core.FakeVehicleAdapter;
import org.jsapi.core.SignalStateStore;
import org.jsapi.core.VehicleApi;
import org.jsapi.core.VehicleDataCoordinator;

/** Creates real and fake adapter registries for the shared domain signal catalog. */
public final class PrototypeVehicleApiFactory {
    private static final String[] SIGNAL_IDS = {
        HscanVehicleDataSource.SPEED, HscanVehicleDataSource.ODOMETER,
        HscanVehicleDataSource.FUEL_ECONOMY, HscanVehicleDataSource.FUEL_DISPLAY,
        HscanVehicleDataSource.DISTANCE_EMPTY, HscanVehicleDataSource.GEAR,
        HscanVehicleDataSource.ENGINE_TIME, HscanVehicleDataSource.LOW_FUEL_WARN,
        HscanVehicleDataSource.LOW_FUEL_MIL, HscanVehicleDataSource.ENGINE_MIL,
        MicomVehicleDataSource.SPEED, MicomVehicleDataSource.SPEED_EVENT,
        MicomVehicleDataSource.GEAR, MicomVehicleDataSource.PARKING,
        MicomVehicleDataSource.IGNITION,
        ProviderVehicleDataSource.VEHICLE_INFO, ProviderVehicleDataSource.CAN_IDS,
        ProviderObserveVehicleDataSource.VEHICLE_INFO_CHANGES,
        BroadcastVehicleDataSource.DIAGNOSTIC_EVENT, BroadcastVehicleDataSource.ENGINE_IDLE_EVENT,
        TAppServiceVehicleDataSource.SERVICE_STATUS, TAppServiceVehicleDataSource.GPS_TIME,
        HscanMuxVehicleDataSource.BYTES_RECEIVED,
        NModePerformanceVehicleDataSource.RPM, NModePerformanceVehicleDataSource.TQI,
        NModePerformanceVehicleDataSource.TQI_ACOR, NModePerformanceVehicleDataSource.AMP_CAN,
        NModePerformanceVehicleDataSource.BOOST_INPUT,
        NModePerformanceVehicleDataSource.MULTIPLIER,
        NModePerformanceVehicleDataSource.TORQUE_STANDARD,
        ClimateVehicleDataSource.DATC_STATUS,
        ClimateVehicleDataSource.TEMPERATURES_CHANGED,
        ClimateVehicleDataSource.DRIVER_TEMPERATURE,
        ClimateVehicleDataSource.OUTSIDE_TEMPERATURE,
        BodyVehicleDataSource.DOOR_CALLBACK,
        BodyVehicleDataSource.TRUNK_STATE,
        BodyVehicleDataSource.HOOD_STATE,
        BodyVehicleDataSource.AIRBAG_RAW,
        NModeAppSurfaceVehicleDataSource.POWER,
        NModeAppSurfaceVehicleDataSource.TORQUE,
        NModeAppSurfaceVehicleDataSource.TURBO,
        NModeAppSurfaceVehicleDataSource.G_FORCE,
        NModeAppSurfaceVehicleDataSource.OIL_COOLANT_TEMPERATURE,
        MediaBluetoothVehicleDataSource.PHONE_CONNECTION,
        MediaBluetoothVehicleDataSource.PHONE_SIGNAL,
        MediaBluetoothVehicleDataSource.AUDIO_WIDGET
    };

    private PrototypeVehicleApiFactory() { }

    /** Provider access summary; it intentionally contains no row values or column names. */
    public static final class ProviderProbeSummary implements Parcelable {
        public static final Parcelable.Creator<ProviderProbeSummary> CREATOR =
                new Parcelable.Creator<ProviderProbeSummary>() {
                    public ProviderProbeSummary createFromParcel(Parcel in) {
                        return new ProviderProbeSummary(
                                in.readString(), in.readInt(), in.readInt(),
                                in.readInt() != 0);
                    }
                    public ProviderProbeSummary[] newArray(int size) {
                        return new ProviderProbeSummary[size];
                    }
                };

        public final String queryStatus;
        public final int rowCount;
        public final int visibleColumnCount;
        public final boolean truncated;
        public ProviderProbeSummary(String queryStatus, int rowCount,
                int visibleColumnCount, boolean truncated) {
            this.queryStatus = queryStatus;
            this.rowCount = rowCount;
            this.visibleColumnCount = visibleColumnCount;
            this.truncated = truncated;
        }

        public int describeContents() { return 0; }

        public void writeToParcel(Parcel out, int flags) {
            out.writeString(queryStatus);
            out.writeInt(rowCount);
            out.writeInt(visibleColumnCount);
            out.writeInt(truncated ? 1 : 0);
        }
    }

    /** Raw broadcast extras, kept distinct from authenticated vehicle signal data. */
    public static final class DiagnosticBroadcastEvent implements Parcelable {
        public static final Parcelable.Creator<DiagnosticBroadcastEvent> CREATOR =
                new Parcelable.Creator<DiagnosticBroadcastEvent>() {
                    public DiagnosticBroadcastEvent createFromParcel(Parcel in) {
                        return new DiagnosticBroadcastEvent(
                                in.readInt(), in.readInt(), in.readInt());
                    }
                    public DiagnosticBroadcastEvent[] newArray(int size) {
                        return new DiagnosticBroadcastEvent[size];
                    }
                };

        public final int result;
        public final int type;
        public final int notificationId;
        public DiagnosticBroadcastEvent(int result, int type, int notificationId) {
            this.result = result;
            this.type = type;
            this.notificationId = notificationId;
        }

        public int describeContents() { return 0; }

        public void writeToParcel(Parcel out, int flags) {
            out.writeInt(result);
            out.writeInt(type);
            out.writeInt(notificationId);
        }
    }

    /** Scenario backend plus its VehicleApi facade for host, AVD, and app development. */
    public static final class FakeVehicleBackend {
        private final FakeVehicleAdapter adapter;
        private final VehicleApi api;

        private FakeVehicleBackend(FakeVehicleAdapter adapter, VehicleApi api) {
            this.adapter = adapter;
            this.api = api;
        }

        public FakeVehicleAdapter getAdapter() { return adapter; }
        public VehicleApi getApi() { return api; }
    }

    public static VehicleApi create(Context context) {
        if (context == null) throw new IllegalArgumentException("context is required");
        Context application = context.getApplicationContext();
        Context appContext = application == null ? context : application;
        RealVehicleAdapter adapter = new RealVehicleAdapter();
        adapter.registerDomain(new HscanVehicleDataSource(appContext));
        adapter.registerDomain(new MicomVehicleDataSource(appContext));
        adapter.registerDomain(new ProviderVehicleDataSource(appContext));
        adapter.registerDomain(new ProviderObserveVehicleDataSource(appContext));
        adapter.registerDomain(new BroadcastVehicleDataSource(appContext));
        adapter.registerDomain(new TAppServiceVehicleDataSource(appContext));
        adapter.registerDomain(new HscanMuxVehicleDataSource());
        adapter.registerDomain(new NModePerformanceVehicleDataSource());
        adapter.registerDomain(new ClimateVehicleDataSource(appContext));
        adapter.registerDomain(new BodyVehicleDataSource(appContext));
        adapter.registerDomain(new NModeAppSurfaceVehicleDataSource(appContext));
        adapter.registerDomain(new MediaBluetoothVehicleDataSource(appContext));
        return new VehicleDataCoordinator(adapter, new SignalStateStore());
    }

    /** Creates the same signal catalog over deterministic, explicitly seeded fake sources. */
    public static FakeVehicleBackend createFake() {
        FakeVehicleAdapter adapter = new FakeVehicleAdapter();
        adapter.addSource("hscan-read", Arrays.asList(HscanVehicleDataSource.SPEED,
                HscanVehicleDataSource.ODOMETER, HscanVehicleDataSource.FUEL_ECONOMY,
                HscanVehicleDataSource.FUEL_DISPLAY, HscanVehicleDataSource.DISTANCE_EMPTY,
                HscanVehicleDataSource.GEAR, HscanVehicleDataSource.ENGINE_TIME,
                HscanVehicleDataSource.LOW_FUEL_WARN, HscanVehicleDataSource.LOW_FUEL_MIL,
                HscanVehicleDataSource.ENGINE_MIL));
        adapter.addSource("micom-read", Arrays.asList(MicomVehicleDataSource.SPEED,
                MicomVehicleDataSource.SPEED_EVENT, MicomVehicleDataSource.GEAR,
                MicomVehicleDataSource.PARKING, MicomVehicleDataSource.IGNITION));
        adapter.addSource("provider-read", Arrays.asList(ProviderVehicleDataSource.VEHICLE_INFO,
                ProviderVehicleDataSource.CAN_IDS));
        adapter.addSource("provider-observe", Arrays.asList(
                ProviderObserveVehicleDataSource.VEHICLE_INFO_CHANGES));
        adapter.addSource("hscan-diagnostic-broadcast", Arrays.asList(
                BroadcastVehicleDataSource.DIAGNOSTIC_EVENT,
                BroadcastVehicleDataSource.ENGINE_IDLE_EVENT));
        adapter.addSource("tappservice-read", Arrays.asList(
                TAppServiceVehicleDataSource.SERVICE_STATUS, TAppServiceVehicleDataSource.GPS_TIME));
        adapter.addSource("hscan-mux-read", Arrays.asList(HscanMuxVehicleDataSource.BYTES_RECEIVED));
        adapter.addSource("nmode-performance", Arrays.asList(
                NModePerformanceVehicleDataSource.RPM, NModePerformanceVehicleDataSource.TQI,
                NModePerformanceVehicleDataSource.TQI_ACOR, NModePerformanceVehicleDataSource.AMP_CAN,
                NModePerformanceVehicleDataSource.BOOST_INPUT,
                NModePerformanceVehicleDataSource.MULTIPLIER,
                NModePerformanceVehicleDataSource.TORQUE_STANDARD));
        adapter.addSource("climate-datc", Arrays.asList(ClimateVehicleDataSource.DATC_STATUS,
                ClimateVehicleDataSource.TEMPERATURES_CHANGED,
                ClimateVehicleDataSource.DRIVER_TEMPERATURE,
                ClimateVehicleDataSource.OUTSIDE_TEMPERATURE));
        adapter.addSource("body-bcm", Arrays.asList(BodyVehicleDataSource.DOOR_CALLBACK,
                BodyVehicleDataSource.TRUNK_STATE, BodyVehicleDataSource.HOOD_STATE,
                BodyVehicleDataSource.AIRBAG_RAW));
        adapter.addSource("nmode-app-surface", Arrays.asList(
                NModeAppSurfaceVehicleDataSource.POWER, NModeAppSurfaceVehicleDataSource.TORQUE,
                NModeAppSurfaceVehicleDataSource.TURBO, NModeAppSurfaceVehicleDataSource.G_FORCE,
                NModeAppSurfaceVehicleDataSource.OIL_COOLANT_TEMPERATURE));
        adapter.addSource("media-bluetooth", Arrays.asList(
                MediaBluetoothVehicleDataSource.PHONE_CONNECTION,
                MediaBluetoothVehicleDataSource.PHONE_SIGNAL,
                MediaBluetoothVehicleDataSource.AUDIO_WIDGET));
        VehicleApi api = new VehicleDataCoordinator(adapter, new SignalStateStore());
        return new FakeVehicleBackend(adapter, api);
    }

    /** Signal list shown by the local tester; it contains identifiers, not vehicle values. */
    public static Collection<String> diagnosticSignalIds() {
        return Collections.unmodifiableList(Arrays.asList(SIGNAL_IDS.clone()));
    }
}
