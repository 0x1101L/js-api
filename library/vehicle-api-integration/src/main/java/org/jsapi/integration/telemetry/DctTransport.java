package org.jsapi.integration.telemetry;

/** Candidate OEM diagnostic transport. The caller owns the registration lifecycle. */
public interface DctTransport {
    interface Listener { void onReply(byte[] response); }
    void register(Listener listener) throws Exception;
    void request(byte[] header, byte[] payload) throws Exception;
    void unregister() throws Exception;
}
