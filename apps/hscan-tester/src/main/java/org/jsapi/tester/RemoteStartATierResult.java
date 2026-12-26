package org.jsapi.tester;

/**
 * Status-only evidence for one A/B probe step, matching the field plan's section 2.2
 * failure-classification table, plus {@code CALL_TIMEOUT} -- a local addition because
 * a synchronous read can block waiting on a MICOM reply, which the plan's own section
 * 2.1 thread rule anticipates (2-3 second cap) but its classification table does not
 * name separately from the B-grade callback wait.
 *
 * Fields here are limited to what the plan's section 2.1 allows to be recorded: method
 * name, transaction number, classification, a raw numeric/boolean value or exception
 * class name, and a descriptor string. VIN, GPS, phone number, address, full log text,
 * a key, or a token never belong on this class.
 */
final class RemoteStartATierResult {
    enum Classification {
        OK, SERVICE_NOT_FOUND, DESCRIPTOR_MISMATCH, SECURITY_EXCEPTION,
        REMOTE_EXCEPTION_DEAD_OBJECT, CALLBACK_TIMEOUT, APP_EXCEPTION, CALL_TIMEOUT
    }

    final String service;
    final String method;
    final int txn;
    final Classification classification;
    final String rawValue;
    final String exceptionClass;
    final String descriptor;
    final long atMillis;

    private RemoteStartATierResult(String service, String method, int txn,
            Classification classification, String rawValue, String exceptionClass, String descriptor) {
        this.service = service;
        this.method = method;
        this.txn = txn;
        this.classification = classification;
        this.rawValue = rawValue;
        this.exceptionClass = exceptionClass;
        this.descriptor = descriptor;
        this.atMillis = System.currentTimeMillis();
    }

    static RemoteStartATierResult serviceNotFound(String service) {
        return new RemoteStartATierResult(service, null, -1, Classification.SERVICE_NOT_FOUND, null, null, null);
    }

    static RemoteStartATierResult descriptorMismatch(String service, String actualDescriptor) {
        return new RemoteStartATierResult(service, "getInterfaceDescriptor", -1,
                Classification.DESCRIPTOR_MISMATCH, null, null, actualDescriptor);
    }

    static RemoteStartATierResult descriptorOk(String service, String descriptor) {
        return new RemoteStartATierResult(service, "getInterfaceDescriptor", -1,
                Classification.OK, null, null, descriptor);
    }

    static RemoteStartATierResult ok(String service, String method, int txn, Object rawValue) {
        return new RemoteStartATierResult(service, method, txn, Classification.OK,
                rawValue == null ? "void" : String.valueOf(rawValue), null, null);
    }

    static RemoteStartATierResult securityException(String service, String method, int txn, String exceptionClass) {
        return new RemoteStartATierResult(service, method, txn, Classification.SECURITY_EXCEPTION,
                null, exceptionClass, null);
    }

    static RemoteStartATierResult remoteExceptionDeadObject(String service, String method, int txn, String exceptionClass) {
        return new RemoteStartATierResult(service, method, txn, Classification.REMOTE_EXCEPTION_DEAD_OBJECT,
                null, exceptionClass, null);
    }

    static RemoteStartATierResult appException(String service, String method, int txn, String exceptionClass) {
        return new RemoteStartATierResult(service, method, txn, Classification.APP_EXCEPTION,
                null, exceptionClass, null);
    }

    static RemoteStartATierResult callTimeout(String service, String method, int txn) {
        return new RemoteStartATierResult(service, method, txn, Classification.CALL_TIMEOUT, null, null, null);
    }

    static RemoteStartATierResult callbackTimeout(String service, String method, int txn) {
        return new RemoteStartATierResult(service, method, txn, Classification.CALLBACK_TIMEOUT, null, null, null);
    }

    /** A B-grade callback arrived; its AIDL method name cannot be resolved (see RemoteStartATierProbe), so only the raw transaction code (and a leading int, if any) is kept. */
    static RemoteStartATierResult callbackReceived(String service, String callbackLabel) {
        return new RemoteStartATierResult(service, callbackLabel, -1, Classification.OK,
                "callback_observed", null, null);
    }

    /**
     * A B-grade callback arrived and was matched against the fixed IBCMListener decode
     * table (see {@link RemoteStartATierCallbackMap}): its AIDL method name is known and
     * {@code decodedArgs} holds the decoded int/boolean status arguments (e.g.
     * {@code [2]}). These are vehicle status codes, the same class of raw value the
     * A-grade reads already record.
     */
    static RemoteStartATierResult callbackDecoded(String service, String method, int txn, String decodedArgs) {
        return new RemoteStartATierResult(service, method, txn, Classification.OK,
                decodedArgs, null, null);
    }

    String toLine() {
        StringBuilder out = new StringBuilder();
        out.append(service).append(" | ").append(method == null ? "(service)" : method)
                .append(" | txn=").append(txn).append(" | ").append(classification.name());
        if (rawValue != null) out.append(" | value=").append(rawValue);
        if (exceptionClass != null) out.append(" | exception=").append(exceptionClass);
        if (descriptor != null) out.append(" | descriptor=").append(descriptor);
        return out.toString();
    }

    String toJsonFragment() {
        StringBuilder out = new StringBuilder();
        out.append("{\"service\":\"").append(escape(service)).append("\",\"method\":\"")
                .append(escape(method == null ? "" : method)).append("\",\"txn\":").append(txn)
                .append(",\"classification\":\"").append(classification.name()).append('"');
        if (rawValue != null) out.append(",\"value\":\"").append(escape(rawValue)).append('"');
        if (exceptionClass != null) out.append(",\"exception_class\":\"").append(escape(exceptionClass)).append('"');
        if (descriptor != null) out.append(",\"descriptor\":\"").append(escape(descriptor)).append('"');
        out.append(",\"at_ms\":").append(atMillis).append('}');
        return out.toString();
    }

    private static String escape(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"') out.append("\\\"");
            else if (c == '\\') out.append("\\\\");
            else if (c < 0x20) out.append('?');
            else out.append(c);
        }
        return out.toString();
    }
}
