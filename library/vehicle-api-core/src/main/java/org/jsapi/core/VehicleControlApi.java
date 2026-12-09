package org.jsapi.core;

/** Separate request contract for command-capable implementations. */
public interface VehicleControlApi {
    CommandResult request(CommandRequest request);
}
