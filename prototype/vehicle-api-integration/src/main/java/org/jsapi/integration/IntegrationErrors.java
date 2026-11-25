package org.jsapi.integration;

import java.lang.reflect.InvocationTargetException;
import java.util.Locale;

import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;

/** Redacted error classification shared by diagnostics; exception messages are never logged. */
final class IntegrationErrors {
    private IntegrationErrors() { }

    static Throwable root(Throwable failure) {
        Throwable value = failure;
        while (value instanceof InvocationTargetException
                && ((InvocationTargetException) value).getCause() != null) {
            value = ((InvocationTargetException) value).getCause();
        }
        return value;
    }

    static SignalState signalState(Throwable failure) {
        Throwable value = root(failure);
        return value instanceof SecurityException
                ? SignalState.PERMISSION_DENIED : SignalState.ERROR;
    }

    static SourceStatus.State sourceState(Throwable failure) {
        Throwable value = root(failure);
        return value instanceof SecurityException
                ? SourceStatus.State.PERMISSION_DENIED : SourceStatus.State.ERROR;
    }

    static String code(Throwable failure) {
        Throwable value = root(failure);
        if (value instanceof SecurityException) return "PERMISSION_DENIED";
        String name = value == null ? "UNKNOWN" : value.getClass().getSimpleName();
        if (name.length() == 0) name = "UNKNOWN";
        return name.replaceAll("([a-z])([A-Z])", "$1_$2").toUpperCase(Locale.US);
    }
}
