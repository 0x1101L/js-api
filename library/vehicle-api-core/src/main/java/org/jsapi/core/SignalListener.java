package org.jsapi.core;

public interface SignalListener {
    void onSignal(SignalReading<?> reading);
}
