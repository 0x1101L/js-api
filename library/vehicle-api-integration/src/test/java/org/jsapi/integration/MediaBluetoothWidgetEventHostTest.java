package org.jsapi.integration;

import android.os.Parcel;

/** Host checks for a preserved widget-event fixture, not an HMD5 sender contract. */
public final class MediaBluetoothWidgetEventHostTest {
    private MediaBluetoothWidgetEventHostTest() { }

    public static void main(String[] args) {
        System.out.println("Media Bluetooth widget event checks: " + run() + " passed");
    }

    public static int run() {
        int checks = 0;
        MediaBluetoothVehicleDataSource.WidgetEvent input =
                new MediaBluetoothVehicleDataSource.WidgetEvent(
                        "title", "artist", 1, 0, Long.valueOf(0x100000002L),
                        Long.valueOf(0x200000003L), Boolean.FALSE, 4, false, false);
        MediaBluetoothVehicleDataSource.WidgetEvent output = roundTrip(input);
        equal(input.currentTime, output.currentTime, "64-bit current position is preserved");
        checks++;
        equal(input.totalTime, output.totalTime, "64-bit total duration is preserved");
        checks++;
        equal(Boolean.FALSE, output.invisible, "false invisible extra is preserved");
        checks++;

        MediaBluetoothVehicleDataSource.WidgetEvent partialInput =
                new MediaBluetoothVehicleDataSource.WidgetEvent(
                        null, "artist", null, null, null, null, null, null, false, false);
        MediaBluetoothVehicleDataSource.WidgetEvent partialOutput = roundTrip(partialInput);
        equal(null, partialOutput.currentTime, "missing current position remains absent");
        checks++;
        equal(null, partialOutput.totalTime, "missing total duration remains absent");
        checks++;
        equal(null, partialOutput.invisible, "missing invisible extra remains absent");
        checks++;
        return checks;
    }

    private static MediaBluetoothVehicleDataSource.WidgetEvent roundTrip(
            MediaBluetoothVehicleDataSource.WidgetEvent input) {
        Parcel parcel = Parcel.obtain();
        input.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        return MediaBluetoothVehicleDataSource.WidgetEvent.CREATOR.createFromParcel(parcel);
    }

    private static void equal(Object expected, Object actual, String message) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(message + ": expected " + expected + ", got " + actual);
        }
    }
}
