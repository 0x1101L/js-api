package org.jsapi.integration.ipc;

import android.os.Parcel;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;
import org.jsapi.integration.MediaBluetoothVehicleDataSource.PhoneConnectionEvent;
import org.jsapi.integration.MediaBluetoothVehicleDataSource.PhoneSignalEvent;
import org.jsapi.integration.MediaBluetoothVehicleDataSource.WidgetEvent;
import org.jsapi.integration.PrototypeVehicleApiFactory.DiagnosticBroadcastEvent;
import org.jsapi.integration.PrototypeVehicleApiFactory.ProviderProbeSummary;

/** API 17 Binder wire encoding for public signal and source state values. */
final class SignalReadingTransport {
    private static final int NULL = 0;
    private static final int STRING = 1;
    private static final int BOOLEAN = 2;
    private static final int BYTE = 3;
    private static final int SHORT = 4;
    private static final int CHARACTER = 5;
    private static final int INTEGER = 6;
    private static final int LONG = 7;
    private static final int FLOAT = 8;
    private static final int DOUBLE = 9;
    private static final int BYTE_ARRAY = 10;
    private static final int BOOLEAN_ARRAY = 11;
    private static final int CHAR_ARRAY = 12;
    private static final int INT_ARRAY = 13;
    private static final int LONG_ARRAY = 14;
    private static final int FLOAT_ARRAY = 15;
    private static final int DOUBLE_ARRAY = 16;
    private static final int STRING_ARRAY = 17;
    private static final int SHORT_ARRAY = 18;
    private static final int PROVIDER_SUMMARY = 19;
    private static final int DIAGNOSTIC_EVENT = 20;
    private static final int PHONE_CONNECTION_EVENT = 21;
    private static final int PHONE_SIGNAL_EVENT = 22;
    private static final int WIDGET_EVENT = 23;

    private SignalReadingTransport() { }

    static void write(Parcel parcel, SignalReading<?> reading) {
        int valueKind = kindOf(reading.getValue());
        int rawKind = kindOf(reading.getRawValue());
        SignalReading<?> wire = reading;
        if (valueKind < 0 || rawKind < 0) {
            wire = unsupported(reading);
            valueKind = NULL;
            rawKind = NULL;
        }
        parcel.writeString(wire.getSignalId());
        writeValue(parcel, valueKind, wire.getValue());
        writeValue(parcel, rawKind, wire.getRawValue());
        parcel.writeString(wire.getUnit());
        parcel.writeString(wire.getSourceId());
        parcel.writeLong(wire.getReceivedAtMillis());
        parcel.writeString(wire.getState().name());
        parcel.writeString(wire.getErrorCode());
        parcel.writeString(wire.getDetail());
    }

    static SignalReading<?> read(Parcel parcel) {
        String signalId = parcel.readString();
        Object value = readValue(parcel);
        Object rawValue = readValue(parcel);
        String unit = parcel.readString();
        String sourceId = parcel.readString();
        long receivedAt = parcel.readLong();
        SignalState state = SignalState.valueOf(parcel.readString());
        String errorCode = parcel.readString();
        String detail = parcel.readString();
        return SignalReading.state(signalId, value, rawValue, unit, sourceId,
                receivedAt, state, errorCode, detail);
    }

    static void writeSourceStatus(Parcel parcel, SourceStatus status) {
        parcel.writeString(status.getSourceId());
        parcel.writeString(status.getState().name());
        parcel.writeLong(status.getChangedAtMillis());
        parcel.writeString(status.getErrorCode());
        parcel.writeString(status.getDetail());
    }

    static SourceStatus readSourceStatus(Parcel parcel) {
        return new SourceStatus(parcel.readString(),
                SourceStatus.State.valueOf(parcel.readString()), parcel.readLong(),
                parcel.readString(), parcel.readString());
    }

    private static SignalReading<?> unsupported(SignalReading<?> reading) {
        return SignalReading.state(reading.getSignalId(), null, null, reading.getUnit(),
                reading.getSourceId(), reading.getReceivedAtMillis(), SignalState.ERROR,
                "IPC_VALUE_UNSUPPORTED",
                "The value type is not part of the API 17 Binder wire contract.");
    }

    private static int kindOf(Object value) {
        if (value == null) return NULL;
        if (value instanceof String) return STRING;
        if (value instanceof Boolean) return BOOLEAN;
        if (value instanceof Byte) return BYTE;
        if (value instanceof Short) return SHORT;
        if (value instanceof Character) return CHARACTER;
        if (value instanceof Integer) return INTEGER;
        if (value instanceof Long) return LONG;
        if (value instanceof Float) return FLOAT;
        if (value instanceof Double) return DOUBLE;
        if (value instanceof byte[]) return BYTE_ARRAY;
        if (value instanceof boolean[]) return BOOLEAN_ARRAY;
        if (value instanceof char[]) return CHAR_ARRAY;
        if (value instanceof int[]) return INT_ARRAY;
        if (value instanceof long[]) return LONG_ARRAY;
        if (value instanceof float[]) return FLOAT_ARRAY;
        if (value instanceof double[]) return DOUBLE_ARRAY;
        if (value instanceof String[]) return STRING_ARRAY;
        if (value instanceof short[]) return SHORT_ARRAY;
        if (value instanceof ProviderProbeSummary) return PROVIDER_SUMMARY;
        if (value instanceof DiagnosticBroadcastEvent) return DIAGNOSTIC_EVENT;
        if (value instanceof PhoneConnectionEvent) return PHONE_CONNECTION_EVENT;
        if (value instanceof PhoneSignalEvent) return PHONE_SIGNAL_EVENT;
        if (value instanceof WidgetEvent) return WIDGET_EVENT;
        return -1;
    }

    private static void writeValue(Parcel out, int kind, Object value) {
        out.writeInt(kind);
        switch (kind) {
            case NULL: return;
            case STRING: out.writeString((String) value); return;
            case BOOLEAN: out.writeInt(((Boolean) value).booleanValue() ? 1 : 0); return;
            case BYTE: out.writeByte((Byte) value); return;
            case SHORT: out.writeInt(((Short) value).shortValue()); return;
            case CHARACTER: out.writeInt(((Character) value).charValue()); return;
            case INTEGER: out.writeInt((Integer) value); return;
            case LONG: out.writeLong((Long) value); return;
            case FLOAT: out.writeFloat((Float) value); return;
            case DOUBLE: out.writeDouble((Double) value); return;
            case BYTE_ARRAY: out.writeByteArray((byte[]) value); return;
            case BOOLEAN_ARRAY: out.writeBooleanArray((boolean[]) value); return;
            case CHAR_ARRAY: out.writeCharArray((char[]) value); return;
            case INT_ARRAY: out.writeIntArray((int[]) value); return;
            case LONG_ARRAY: out.writeLongArray((long[]) value); return;
            case FLOAT_ARRAY: out.writeFloatArray((float[]) value); return;
            case DOUBLE_ARRAY: out.writeDoubleArray((double[]) value); return;
            case STRING_ARRAY: out.writeStringArray((String[]) value); return;
            case SHORT_ARRAY: writeShortArray(out, (short[]) value); return;
            case PROVIDER_SUMMARY: ((ProviderProbeSummary) value).writeToParcel(out, 0); return;
            case DIAGNOSTIC_EVENT: ((DiagnosticBroadcastEvent) value).writeToParcel(out, 0); return;
            case PHONE_CONNECTION_EVENT: ((PhoneConnectionEvent) value).writeToParcel(out, 0); return;
            case PHONE_SIGNAL_EVENT: ((PhoneSignalEvent) value).writeToParcel(out, 0); return;
            case WIDGET_EVENT: ((WidgetEvent) value).writeToParcel(out, 0); return;
            default: throw new IllegalArgumentException("Invalid signal value kind: " + kind);
        }
    }

    private static Object readValue(Parcel in) {
        int kind = in.readInt();
        switch (kind) {
            case NULL: return null;
            case STRING: return in.readString();
            case BOOLEAN: return in.readInt() != 0;
            case BYTE: return in.readByte();
            case SHORT: return (short) in.readInt();
            case CHARACTER: return (char) in.readInt();
            case INTEGER: return in.readInt();
            case LONG: return in.readLong();
            case FLOAT: return in.readFloat();
            case DOUBLE: return in.readDouble();
            case BYTE_ARRAY: return in.createByteArray();
            case BOOLEAN_ARRAY: return in.createBooleanArray();
            case CHAR_ARRAY: return in.createCharArray();
            case INT_ARRAY: return in.createIntArray();
            case LONG_ARRAY: return in.createLongArray();
            case FLOAT_ARRAY: return in.createFloatArray();
            case DOUBLE_ARRAY: return in.createDoubleArray();
            case STRING_ARRAY: return in.createStringArray();
            case SHORT_ARRAY: return readShortArray(in);
            case PROVIDER_SUMMARY: return ProviderProbeSummary.CREATOR.createFromParcel(in);
            case DIAGNOSTIC_EVENT: return DiagnosticBroadcastEvent.CREATOR.createFromParcel(in);
            case PHONE_CONNECTION_EVENT: return PhoneConnectionEvent.CREATOR.createFromParcel(in);
            case PHONE_SIGNAL_EVENT: return PhoneSignalEvent.CREATOR.createFromParcel(in);
            case WIDGET_EVENT: return WidgetEvent.CREATOR.createFromParcel(in);
            default: throw new IllegalArgumentException("Invalid signal value kind: " + kind);
        }
    }

    private static void writeShortArray(Parcel out, short[] values) {
        int[] encoded = new int[values.length];
        for (int i = 0; i < values.length; i++) encoded[i] = values[i];
        out.writeIntArray(encoded);
    }

    private static short[] readShortArray(Parcel in) {
        int[] encoded = in.createIntArray();
        short[] values = new short[encoded.length];
        for (int i = 0; i < encoded.length; i++) values[i] = (short) encoded[i];
        return values;
    }
}
