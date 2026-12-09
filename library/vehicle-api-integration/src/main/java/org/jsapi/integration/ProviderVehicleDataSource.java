package org.jsapi.integration;

import android.content.Context;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;
import org.jsapi.provider.AndroidProviderSource;
import org.jsapi.provider.ProviderReader;

/** Read-only, explicitly selected provider probes that never expose row contents. */
final class ProviderVehicleDataSource extends BaseVehicleDataSource {
    static final String VEHICLE_INFO = "provider.vehicle_info.summary";
    static final String CAN_IDS = "provider.can_id.summary";
    private final ProviderReader reader;

    ProviderVehicleDataSource(Context context) {
        super("provider-read", new String[] { VEHICLE_INFO, CAN_IDS });
        if (context == null) throw new IllegalArgumentException("context is required");
        reader = new ProviderReader(new AndroidProviderSource(context.getContentResolver()));
    }

    public void start() {
        if (getStatus().getState() != SourceStatus.State.CLOSED) {
            setStatus(SourceStatus.State.INITIALIZING, null,
                    "Provider queries run only when this source is explicitly scanned.");
        }
    }

    public SignalReading<?> readSignal(String signalId) {
        if (!supports(signalId)) return unsupported(signalId);
        String uri = VEHICLE_INFO.equals(signalId) ? ProviderReader.VEHICLE_INFO
                : ProviderReader.CAN_IDS;
        try {
            ProviderReader.Result result = reader.query(uri);
            if (result.status == ProviderReader.Status.DENIED) {
                setStatus(SourceStatus.State.PERMISSION_DENIED, "PERMISSION_DENIED",
                        "Provider denied the selected read-only query.");
                return state(signalId, SignalState.PERMISSION_DENIED, "PERMISSION_DENIED",
                        "Provider denied the selected read-only query.");
            }
            if (result.status == ProviderReader.Status.ERROR) {
                String code = result.cause == null ? "PROVIDER_ERROR"
                        : IntegrationErrors.code(result.cause);
                setStatus(SourceStatus.State.ERROR, code,
                        "Provider query failed; row contents are omitted from diagnostics.");
                return state(signalId, SignalState.ERROR, code,
                        "Provider query failed; row contents are omitted from diagnostics.");
            }
            if (result.status == ProviderReader.Status.NULL_CURSOR) {
                setStatus(SourceStatus.State.UNAVAILABLE, "NULL_CURSOR",
                        "Provider returned no cursor for the selected query.");
                return state(signalId, SignalState.NOT_RECEIVED, "NULL_CURSOR",
                        "Provider returned no cursor for the selected query.");
            }
            if (result.status == ProviderReader.Status.INVALID_URI) {
                setStatus(SourceStatus.State.ERROR, "INVALID_URI",
                        "Configured provider URI was rejected by the allow list.");
                return state(signalId, SignalState.UNSUPPORTED, "INVALID_URI",
                        "Configured provider URI was rejected by the allow list.");
            }
            int columns = result.rows.isEmpty() ? 0 : result.rows.get(0).size();
            PrototypeVehicleApiFactory.ProviderProbeSummary summary =
                    new PrototypeVehicleApiFactory.ProviderProbeSummary(result.status.name(),
                    result.rows.size(), columns, result.truncated);
            markReady("Provider query completed; row contents were discarded.");
            return SignalReading.available(signalId, summary, null,
                    "row/column counts only; row contents omitted", getSourceId(),
                    System.currentTimeMillis());
        } catch (SecurityException e) {
            setStatus(SourceStatus.State.PERMISSION_DENIED, "PERMISSION_DENIED",
                    "Provider denied the selected read-only query.");
            return state(signalId, SignalState.PERMISSION_DENIED, "PERMISSION_DENIED",
                    "Provider denied the selected read-only query.");
        } catch (RuntimeException e) {
            String code = IntegrationErrors.code(e);
            setStatus(IntegrationErrors.sourceState(e), code, "Provider query failed.");
            return state(signalId, IntegrationErrors.signalState(e), code,
                    "Provider query failed.");
        }
    }

    public void close() { setStatus(SourceStatus.State.CLOSED, null, null); }

}
