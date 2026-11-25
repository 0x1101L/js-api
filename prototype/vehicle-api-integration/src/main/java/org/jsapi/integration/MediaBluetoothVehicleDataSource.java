package org.jsapi.integration;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SignalState;
import org.jsapi.core.SourceStatus;

/** Read-only BT phone, signal, and audio-widget broadcast observers. */
public final class MediaBluetoothVehicleDataSource extends BaseVehicleDataSource {
    public static final String PHONE_CONNECTION_ACTION =
            "com.broadcom.bt.hfdevice.profile.action.CONNECTION_STATE_CHANGED";
    public static final String PHONE_SIGNAL_ACTION =
            "com.broadcom.bt.hfdevice.profile.action.MOBIS_BT_SIGNAL_STRENGTH";
    public static final String AUDIO_WIDGET_ACTION = "com.hkmc.audio.btaudio.widgetupdate";

    public static final String PHONE_CONNECTION = VehicleSignalIds.BLUETOOTH_PHONE_CONNECTION;
    public static final String PHONE_SIGNAL = VehicleSignalIds.BLUETOOTH_PHONE_SIGNAL;
    public static final String AUDIO_WIDGET = VehicleSignalIds.BLUETOOTH_AUDIO_WIDGET;

    private static final int MAX_TEXT_CHARS = 512;
    private final Context context;
    private final BroadcastReceiver receiver;
    private boolean started;
    private boolean registered;
    private boolean phoneConnectionPermissionGranted;
    private volatile SignalReading<?> lastPhoneConnection;
    private volatile SignalReading<?> lastPhoneSignal;
    private volatile SignalReading<?> lastAudioWidget;

    public MediaBluetoothVehicleDataSource(Context context) {
        super("media-bluetooth", new String[] { PHONE_CONNECTION, PHONE_SIGNAL, AUDIO_WIDGET });
        if (context == null) throw new IllegalArgumentException("context is required");
        this.context = context;
        this.receiver = new BroadcastReceiver() {
            public void onReceive(Context ignored, Intent intent) {
                if (intent == null) return;
                String action = intent.getAction();
                long receivedAt = System.currentTimeMillis();
                if (PHONE_CONNECTION_ACTION.equals(action)) {
                    PhoneConnectionEvent event = new PhoneConnectionEvent(
                            integerExtra(intent, "android.bluetooth.profile.extra.STATE"),
                            integerExtra(intent, "android.bluetooth.profile.extra.PREVIOUS_STATE"),
                            integerExtra(intent, "android.bluetooth.device.extra.REASON"));
                    lastPhoneConnection = available(PHONE_CONNECTION, event, receivedAt);
                    publish(lastPhoneConnection);
                } else if (PHONE_SIGNAL_ACTION.equals(action)) {
                    TextExtra carrier = stringExtra(intent, "CARRIER");
                    PhoneSignalEvent event = new PhoneSignalEvent(
                            integerExtra(intent, "STRENGTH"), integerExtra(intent, "ROAMING"),
                            carrier.value, carrier.truncated);
                    lastPhoneSignal = available(PHONE_SIGNAL, event, receivedAt);
                    publish(lastPhoneSignal);
                } else if (AUDIO_WIDGET_ACTION.equals(action)) {
                    TextExtra filename = stringExtra(intent, "filename");
                    TextExtra artist = stringExtra(intent, "artist");
                    WidgetEvent event = new WidgetEvent(
                            filename.value, artist.value,
                            integerExtra(intent, "repeat"), integerExtra(intent, "shuffle"),
                            longExtra(intent, "audio_current_time"),
                            longExtra(intent, "audio_total_time"),
                            booleanExtra(intent, "invisible"), integerExtra(intent, "update_key"),
                            filename.truncated, artist.truncated);
                    lastAudioWidget = available(AUDIO_WIDGET, event, receivedAt);
                    publish(lastAudioWidget);
                }
            }
        };
    }

    public synchronized void start() {
        if (started || getStatus().getState() == SourceStatus.State.CLOSED) return;
        started = true;
        IntentFilter filter = new IntentFilter(PHONE_CONNECTION_ACTION);
        filter.addAction(PHONE_SIGNAL_ACTION);
        filter.addAction(AUDIO_WIDGET_ACTION);
        try {
            phoneConnectionPermissionGranted = context.checkCallingOrSelfPermission(
                    "android.permission.BLUETOOTH") == PackageManager.PERMISSION_GRANTED;
            context.registerReceiver(receiver, filter);
            registered = true;
            markReady(phoneConnectionPermissionGranted
                    ? "Read-only receivers registered. Signal and widget broadcasts remain unauthenticated."
                    : "Signal and widget receivers registered; phone connection delivery is denied without BLUETOOTH.");
        } catch (SecurityException e) {
            setStatus(SourceStatus.State.PERMISSION_DENIED, "PERMISSION_DENIED",
                    "Receiver registration was denied. The app must declare BLUETOOTH for the phone-connection action.");
        } catch (RuntimeException e) {
            setStatus(IntegrationErrors.sourceState(e), IntegrationErrors.code(e),
                    "Media and Bluetooth receiver registration failed.");
        } catch (LinkageError e) {
            setStatus(IntegrationErrors.sourceState(e), IntegrationErrors.code(e),
                    "Media and Bluetooth broadcast APIs are unavailable.");
        }
    }

    public SignalReading<?> readSignal(String signalId) {
        if (PHONE_CONNECTION.equals(signalId)) return current(signalId, lastPhoneConnection);
        if (PHONE_SIGNAL.equals(signalId)) return current(signalId, lastPhoneSignal);
        if (AUDIO_WIDGET.equals(signalId)) return current(signalId, lastAudioWidget);
        return unsupported(signalId);
    }

    public synchronized void close() {
        if (getStatus().getState() == SourceStatus.State.CLOSED) return;
        if (registered) {
            try {
                context.unregisterReceiver(receiver);
                registered = false;
                setStatus(SourceStatus.State.CLOSED, null, null);
            } catch (RuntimeException e) {
                setStatus(IntegrationErrors.sourceState(e), "UNREGISTER_FAILED",
                        "Media and Bluetooth receiver removal failed.");
            }
        } else {
            setStatus(SourceStatus.State.CLOSED, null, null);
        }
    }

    private SignalReading<?> current(String signalId, SignalReading<?> last) {
        if (last != null) return last;
        if (getStatus().getState() == SourceStatus.State.CLOSED) {
            return state(signalId, SignalState.CLOSED, "SOURCE_CLOSED", "The source is closed.");
        }
        if (getStatus().getState() == SourceStatus.State.PERMISSION_DENIED) {
            return state(signalId, SignalState.PERMISSION_DENIED, "PERMISSION_DENIED",
                    "The app must declare BLUETOOTH to receive phone connection changes.");
        }
        if (PHONE_CONNECTION.equals(signalId) && registered
                && !phoneConnectionPermissionGranted) {
            return state(signalId, SignalState.PERMISSION_DENIED, "BLUETOOTH_REQUIRED",
                    "The app must declare BLUETOOTH to receive this protected phone connection action.");
        }
        if (getStatus().getState() == SourceStatus.State.ERROR) {
            return state(signalId, SignalState.ERROR, getStatus().getErrorCode(),
                    "Media and Bluetooth receiver registration failed.");
        }
        if (registered) {
            return state(signalId, SignalState.NOT_RECEIVED, "NO_BROADCAST",
                    "No matching broadcast has been observed.");
        }
        return state(signalId, SignalState.NOT_RECEIVED, "RECEIVER_NOT_REGISTERED",
                "Start the VehicleApi before waiting for this broadcast.");
    }

    private SignalReading<?> available(String signalId, Object event, long receivedAt) {
        return SignalReading.available(signalId, event, null, null, getSourceId(), receivedAt);
    }

    private static Integer integerExtra(Intent intent, String name) {
        if (!intent.hasExtra(name)) return null;
        try {
            Bundle extras = intent.getExtras();
            if (extras == null) return null;
            Object value = extras.get(name);
            return value instanceof Integer ? (Integer) value : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Long longExtra(Intent intent, String name) {
        if (!intent.hasExtra(name)) return null;
        try {
            Bundle extras = intent.getExtras();
            if (extras == null) return null;
            Object value = extras.get(name);
            return value instanceof Long ? (Long) value : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Boolean booleanExtra(Intent intent, String name) {
        if (!intent.hasExtra(name)) return null;
        try {
            Bundle extras = intent.getExtras();
            if (extras == null) return null;
            Object value = extras.get(name);
            return value instanceof Boolean ? (Boolean) value : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static TextExtra stringExtra(Intent intent, String name) {
        if (!intent.hasExtra(name)) return new TextExtra(null, false);
        try {
            Bundle extras = intent.getExtras();
            if (extras == null) return new TextExtra(null, false);
            Object value = extras.get(name);
            if (!(value instanceof String)) return new TextExtra(null, false);
            String text = (String) value;
            boolean truncated = text.length() > MAX_TEXT_CHARS;
            return new TextExtra(truncated ? text.substring(0, MAX_TEXT_CHARS) : text, truncated);
        } catch (RuntimeException e) {
            return new TextExtra(null, false);
        }
    }

    private static final class TextExtra {
        final String value;
        final boolean truncated;
        TextExtra(String value, boolean truncated) {
            this.value = value;
            this.truncated = truncated;
        }
    }

    public static final class PhoneConnectionEvent implements Parcelable {
        public static final Parcelable.Creator<PhoneConnectionEvent> CREATOR =
                new Parcelable.Creator<PhoneConnectionEvent>() {
                    public PhoneConnectionEvent createFromParcel(Parcel in) {
                        return new PhoneConnectionEvent(
                                readNullableInt(in), readNullableInt(in), readNullableInt(in));
                    }
                    public PhoneConnectionEvent[] newArray(int size) {
                        return new PhoneConnectionEvent[size];
                    }
                };

        public final Integer state;
        public final Integer previousState;
        public final Integer reason;
        public PhoneConnectionEvent(Integer state, Integer previousState, Integer reason) {
            this.state = state;
            this.previousState = previousState;
            this.reason = reason;
        }

        public int describeContents() { return 0; }

        public void writeToParcel(Parcel out, int flags) {
            writeNullableInt(out, state);
            writeNullableInt(out, previousState);
            writeNullableInt(out, reason);
        }
    }

    public static final class PhoneSignalEvent implements Parcelable {
        public static final Parcelable.Creator<PhoneSignalEvent> CREATOR =
                new Parcelable.Creator<PhoneSignalEvent>() {
                    public PhoneSignalEvent createFromParcel(Parcel in) {
                        return new PhoneSignalEvent(
                                readNullableInt(in), readNullableInt(in), in.readString(),
                                in.readInt() != 0);
                    }
                    public PhoneSignalEvent[] newArray(int size) {
                        return new PhoneSignalEvent[size];
                    }
                };

        public final Integer strength;
        public final Integer roaming;
        public final String carrier;
        public final boolean carrierTruncated;
        public PhoneSignalEvent(Integer strength, Integer roaming, String carrier,
                boolean carrierTruncated) {
            this.strength = strength;
            this.roaming = roaming;
            this.carrier = carrier;
            this.carrierTruncated = carrierTruncated;
        }

        public int describeContents() { return 0; }

        public void writeToParcel(Parcel out, int flags) {
            writeNullableInt(out, strength);
            writeNullableInt(out, roaming);
            out.writeString(carrier);
            out.writeInt(carrierTruncated ? 1 : 0);
        }
    }

    public static final class WidgetEvent implements Parcelable {
        public static final Parcelable.Creator<WidgetEvent> CREATOR =
                new Parcelable.Creator<WidgetEvent>() {
                    public WidgetEvent createFromParcel(Parcel in) {
                        return new WidgetEvent(
                                in.readString(), in.readString(), readNullableInt(in),
                                readNullableInt(in), readNullableLong(in), readNullableLong(in),
                                readNullableBoolean(in), readNullableInt(in), in.readInt() != 0,
                                in.readInt() != 0);
                    }
                    public WidgetEvent[] newArray(int size) {
                        return new WidgetEvent[size];
                    }
                };

        public final String filename;
        public final String artist;
        public final Integer repeat;
        public final Integer shuffle;
        public final Long currentTime;
        public final Long totalTime;
        public final Boolean invisible;
        public final Integer updateKey;
        public final boolean filenameTruncated;
        public final boolean artistTruncated;
        public WidgetEvent(String filename, String artist, Integer repeat, Integer shuffle,
                Long currentTime, Long totalTime, Boolean invisible, Integer updateKey,
                boolean filenameTruncated, boolean artistTruncated) {
            this.filename = filename;
            this.artist = artist;
            this.repeat = repeat;
            this.shuffle = shuffle;
            this.currentTime = currentTime;
            this.totalTime = totalTime;
            this.invisible = invisible;
            this.updateKey = updateKey;
            this.filenameTruncated = filenameTruncated;
            this.artistTruncated = artistTruncated;
        }

        public int describeContents() { return 0; }

        public void writeToParcel(Parcel out, int flags) {
            out.writeString(filename);
            out.writeString(artist);
            writeNullableInt(out, repeat);
            writeNullableInt(out, shuffle);
            writeNullableLong(out, currentTime);
            writeNullableLong(out, totalTime);
            writeNullableBoolean(out, invisible);
            writeNullableInt(out, updateKey);
            out.writeInt(filenameTruncated ? 1 : 0);
            out.writeInt(artistTruncated ? 1 : 0);
        }
    }

    private static void writeNullableInt(Parcel out, Integer value) {
        out.writeInt(value == null ? 0 : 1);
        if (value != null) out.writeInt(value.intValue());
    }

    private static Integer readNullableInt(Parcel in) {
        return in.readInt() == 0 ? null : Integer.valueOf(in.readInt());
    }

    private static void writeNullableLong(Parcel out, Long value) {
        out.writeInt(value == null ? 0 : 1);
        if (value != null) out.writeLong(value.longValue());
    }

    private static Long readNullableLong(Parcel in) {
        return in.readInt() == 0 ? null : Long.valueOf(in.readLong());
    }

    private static void writeNullableBoolean(Parcel out, Boolean value) {
        out.writeInt(value == null ? 0 : 1);
        if (value != null) out.writeInt(value.booleanValue() ? 1 : 0);
    }

    private static Boolean readNullableBoolean(Parcel in) {
        return in.readInt() == 0 ? null : Boolean.valueOf(in.readInt() != 0);
    }
}
