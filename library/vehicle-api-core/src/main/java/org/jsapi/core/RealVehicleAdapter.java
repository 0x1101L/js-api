package org.jsapi.core;

/** Registry for production domain adapters; registration order breaks duplicate-signal ties. */
public final class RealVehicleAdapter extends AbstractVehicleAdapter implements VehicleControlApi {
    public RealVehicleAdapter registerDomain(VehicleDataSource source) {
        registerSource(source);
        return this;
    }

    /**
     * Keeps the real adapter fail-closed until a vehicle-control ABI is verified in HMD5 evidence.
     * Dry-run validates the request without calling an OEM service.
     */
    public CommandResult request(CommandRequest request) {
        if (request == null) throw new IllegalArgumentException("request must not be null");
        if (!request.hasExplicitOptIn()) {
            return CommandResult.denied(request.getCommandId(), "OPT_IN_REQUIRED",
                    "Explicit opt-in is required for vehicle command requests.");
        }
        if (request.isDryRun()) return CommandResult.dryRun(request.getCommandId());
        return CommandResult.unsupported(request.getCommandId(), "API_MISMATCH",
                "No verified HMD5 vehicle-control ABI is available for this request.");
    }
}
