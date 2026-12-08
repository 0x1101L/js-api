package com.hkmc.micom;

/** Compile-only callback declarations from the Dashboard source. */
public class NModeListener {
    public void onPowerTorqueTurboBoostReceived(byte[] payload) { }
    public void onGForceDataReceived(byte[] payload) { }
    public void onOilCoolantTemperature(byte[] payload) { }
    public void onSpeedTempUnitTempReceived(byte[] payload) { }
    public void onNAddInfoReceived(byte[] payload) { }
}
