package org.jsapi.hscan.consumer;

import android.content.Context;
import com.hkmc.telematics.hscan.tm_interface.RSSListener.HSRSSSignalStatus;
import com.hkmc.telematics.hscan.tm_interface.TM_HSCANAdapter;
import org.jsapi.hscan.HscanReadClient;
import org.jsapi.hscan.HscanReadException;
import org.jsapi.hscan.HscanMilStatusObserver;

/** Compile-only smoke test for an app consuming the packaged HSCAN JAR. */
public final class HscanConsumerCompile {
    public void readIndependently(HscanReadClient client, Context context) {
        try {
            float speed = client.readSpeed(context);
        } catch (HscanReadException e) {
            HscanReadException.Reason reason = e.getReason();
        }
        try {
            float distance = client.readOdometer(context);
        } catch (HscanReadException e) {
            HscanReadException.Reason reason = e.getReason();
        }
    }

    public float readEconomy(HscanReadClient client, Context context) throws HscanReadException {
        return client.readInstantFuelEconomy(
                context, HscanReadClient.FuelEconomyUnit.LITERS_PER_100_KM);
    }

    public int readFuelCode(HscanReadClient client, Context context) throws HscanReadException {
        return client.readFuelDisplayLevelRaw(context);
    }

    public int readDistanceEmpty(HscanReadClient client, Context context) throws HscanReadException {
        return client.readDistanceEmptyRaw(context);
    }

    public int readGearPosition(HscanReadClient client, Context context) throws HscanReadException {
        return client.readGearPositionRaw(context);
    }

    public long readEngineRunningTime(HscanReadClient client, Context context) throws HscanReadException {
        return client.readEngineRunningTimeRaw(context);
    }

    public byte readLowFuelWarn(HscanReadClient client, Context context) throws HscanReadException {
        return client.readLowFuelWarnRaw(context);
    }

    public boolean readAbsRssStatus(HscanReadClient client, HSRSSSignalStatus signalStatus)
            throws HscanReadException {
        return client.readRssAbsRaw(signalStatus);
    }

    public boolean readTcsRssStatus(HscanReadClient client, HSRSSSignalStatus signalStatus)
            throws HscanReadException {
        return client.readRssTcsRaw(signalStatus);
    }

    public boolean readEspRssStatus(HscanReadClient client, HSRSSSignalStatus signalStatus)
            throws HscanReadException {
        return client.readRssEspRaw(signalStatus);
    }

    public HscanMilStatusObserver observeLowFuelStatus(HscanReadClient client,
            TM_HSCANAdapter adapter, Context context, HscanMilStatusObserver.Callback callback) {
        return client.observeLowFuelStatusRaw(adapter, context, callback);
    }

    public HscanMilStatusObserver observeMilStatuses(HscanReadClient client,
            TM_HSCANAdapter adapter, Context context, HscanMilStatusObserver.Callback lowFuel,
            HscanMilStatusObserver.EngineMilCallback engineMil) {
        return client.observeMilStatusesRaw(adapter, context, lowFuel, engineMil);
    }

    public HscanReadClient.Snapshot readTogether(HscanReadClient client, Context context)
            throws HscanReadException {
        return client.read(context);
    }
}
