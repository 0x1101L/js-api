package org.jsapi.integration;

/** Stable public identifiers for the vehicle signal catalog consumed through VehicleApi. */
public final class VehicleSignalIds {
    public static final String CLIMATE_DATC_STATUS = "climate.datc_status";
    public static final String CLIMATE_TEMPERATURES_CHANGED = "climate.temperatures_changed";
    public static final String CLIMATE_DRIVER_TEMPERATURE = "climate.driver_temperature_display";
    public static final String CLIMATE_OUTSIDE_TEMPERATURE = "climate.outside_temperature_display";

    public static final String BODY_DOOR_CALLBACK = "body.door_state_callback";
    public static final String BODY_TRUNK_STATE = "body.trunk_state";
    public static final String BODY_HOOD_STATE = "body.hood_state";
    public static final String BODY_AIRBAG_RAW = "body.airbag_raw_status";

    public static final String NMODE_POWER = "nmode.display.power";
    public static final String NMODE_TORQUE = "nmode.display.torque";
    public static final String NMODE_TURBO = "nmode.display.turbo";
    public static final String NMODE_G_FORCE = "nmode.gforce.callback_input";
    public static final String NMODE_OIL_COOLANT_TEMPERATURE =
            "nmode.oil_coolant_temperature.callback_input";

    public static final String BLUETOOTH_PHONE_CONNECTION = "media.bluetooth.phone.connection";
    public static final String BLUETOOTH_PHONE_SIGNAL = "media.bluetooth.phone.signal";
    public static final String BLUETOOTH_AUDIO_WIDGET = "media.bluetooth.audio.widget";

    private VehicleSignalIds() { }
}
