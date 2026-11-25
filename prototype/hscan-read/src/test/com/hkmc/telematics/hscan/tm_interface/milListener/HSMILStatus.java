package com.hkmc.telematics.hscan.tm_interface.milListener;

public class HSMILStatus {
    private final byte lowFuelStatus;
    private final byte engineMilStatus;
    public HSMILStatus(byte lowFuel, byte engineMil) {
        lowFuelStatus = lowFuel;
        engineMilStatus = engineMil;
    }
    public HSMILStatus(byte value) { this(value, value); }
    public byte getLowFuelStatus() { return lowFuelStatus; }
    public byte getEMSMILStatus() { return engineMilStatus; }
}
