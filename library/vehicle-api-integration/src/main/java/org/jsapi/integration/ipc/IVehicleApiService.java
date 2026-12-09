package org.jsapi.integration.ipc;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.jsapi.core.SignalReading;
import org.jsapi.core.SourceStatus;

/** Hand-written Binder contract so API 17 consumers need no generated AIDL code. */
public interface IVehicleApiService extends IInterface {
    void start() throws RemoteException;
    SignalReading<?> readSignal(String signalId) throws RemoteException;
    SignalReading<?> getLatestSignal(String signalId) throws RemoteException;
    Collection<SourceStatus> getSourceStatuses() throws RemoteException;
    SourceStatus getSourceStatus(String sourceId) throws RemoteException;
    int subscribe(String signalId, ISignalListener listener) throws RemoteException;
    void unsubscribe(int subscriptionId) throws RemoteException;

    abstract class Stub extends Binder implements IVehicleApiService {
        private static final String DESCRIPTOR = "org.jsapi.integration.ipc.IVehicleApiService";
        private static final int TRANSACTION_START = IBinder.FIRST_CALL_TRANSACTION;
        private static final int TRANSACTION_READ = IBinder.FIRST_CALL_TRANSACTION + 1;
        private static final int TRANSACTION_LATEST = IBinder.FIRST_CALL_TRANSACTION + 2;
        private static final int TRANSACTION_SOURCE_STATUSES = IBinder.FIRST_CALL_TRANSACTION + 3;
        private static final int TRANSACTION_SOURCE_STATUS = IBinder.FIRST_CALL_TRANSACTION + 4;
        private static final int TRANSACTION_SUBSCRIBE = IBinder.FIRST_CALL_TRANSACTION + 5;
        private static final int TRANSACTION_UNSUBSCRIBE = IBinder.FIRST_CALL_TRANSACTION + 6;

        public Stub() { attachInterface(this, DESCRIPTOR); }

        public static IVehicleApiService asInterface(IBinder binder) {
            if (binder == null) return null;
            IInterface local = binder.queryLocalInterface(DESCRIPTOR);
            if (local instanceof IVehicleApiService) return (IVehicleApiService) local;
            return new Proxy(binder);
        }

        public IBinder asBinder() { return this; }

        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(DESCRIPTOR);
                return true;
            }
            switch (code) {
                case TRANSACTION_START:
                    data.enforceInterface(DESCRIPTOR);
                    start();
                    reply.writeNoException();
                    return true;
                case TRANSACTION_READ:
                    data.enforceInterface(DESCRIPTOR);
                    SignalReading<?> reading = readSignal(data.readString());
                    reply.writeNoException();
                    SignalReadingTransport.write(reply, reading);
                    return true;
                case TRANSACTION_LATEST:
                    data.enforceInterface(DESCRIPTOR);
                    SignalReading<?> latest = getLatestSignal(data.readString());
                    reply.writeNoException();
                    SignalReadingTransport.write(reply, latest);
                    return true;
                case TRANSACTION_SOURCE_STATUSES:
                    data.enforceInterface(DESCRIPTOR);
                    Collection<SourceStatus> statuses = getSourceStatuses();
                    int statusCount = statuses == null ? 0 : statuses.size();
                    reply.writeNoException();
                    reply.writeInt(statusCount);
                    if (statuses != null) {
                        for (SourceStatus status : statuses) {
                            SignalReadingTransport.writeSourceStatus(reply, status);
                        }
                    }
                    return true;
                case TRANSACTION_SOURCE_STATUS:
                    data.enforceInterface(DESCRIPTOR);
                    SourceStatus status = getSourceStatus(data.readString());
                    reply.writeNoException();
                    reply.writeInt(status == null ? 0 : 1);
                    if (status != null) SignalReadingTransport.writeSourceStatus(reply, status);
                    return true;
                case TRANSACTION_SUBSCRIBE:
                    data.enforceInterface(DESCRIPTOR);
                    String signalId = data.readString();
                    ISignalListener listener = ISignalListener.Stub.asInterface(data.readStrongBinder());
                    int subscriptionId = subscribe(signalId, listener);
                    reply.writeNoException();
                    reply.writeInt(subscriptionId);
                    return true;
                case TRANSACTION_UNSUBSCRIBE:
                    data.enforceInterface(DESCRIPTOR);
                    unsubscribe(data.readInt());
                    reply.writeNoException();
                    return true;
                default:
                    return super.onTransact(code, data, reply, flags);
            }
        }

        private static final class Proxy implements IVehicleApiService {
            private final IBinder remote;
            Proxy(IBinder remote) { this.remote = remote; }
            public IBinder asBinder() { return remote; }

            public void start() throws RemoteException {
                Parcel data = request();
                Parcel reply = Parcel.obtain();
                try {
                    transact(TRANSACTION_START, data, reply);
                } finally { reply.recycle(); data.recycle(); }
            }

            public SignalReading<?> readSignal(String signalId) throws RemoteException {
                return reading(TRANSACTION_READ, signalId);
            }

            public SignalReading<?> getLatestSignal(String signalId) throws RemoteException {
                return reading(TRANSACTION_LATEST, signalId);
            }

            private SignalReading<?> reading(int transaction, String signalId) throws RemoteException {
                Parcel data = request();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeString(signalId);
                    transact(transaction, data, reply);
                    return SignalReadingTransport.read(reply);
                } finally { reply.recycle(); data.recycle(); }
            }

            public Collection<SourceStatus> getSourceStatuses() throws RemoteException {
                Parcel data = request();
                Parcel reply = Parcel.obtain();
                try {
                    transact(TRANSACTION_SOURCE_STATUSES, data, reply);
                    int count = checkedCount(reply.readInt());
                    List<SourceStatus> statuses = new ArrayList<SourceStatus>(count);
                    for (int i = 0; i < count; i++) {
                        statuses.add(SignalReadingTransport.readSourceStatus(reply));
                    }
                    return statuses;
                } finally { reply.recycle(); data.recycle(); }
            }

            public SourceStatus getSourceStatus(String sourceId) throws RemoteException {
                Parcel data = request();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeString(sourceId);
                    transact(TRANSACTION_SOURCE_STATUS, data, reply);
                    return reply.readInt() == 0 ? null
                            : SignalReadingTransport.readSourceStatus(reply);
                } finally { reply.recycle(); data.recycle(); }
            }

            public int subscribe(String signalId, ISignalListener listener) throws RemoteException {
                Parcel data = request();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeString(signalId);
                    data.writeStrongBinder(listener == null ? null : listener.asBinder());
                    transact(TRANSACTION_SUBSCRIBE, data, reply);
                    return reply.readInt();
                } finally { reply.recycle(); data.recycle(); }
            }

            public void unsubscribe(int subscriptionId) throws RemoteException {
                Parcel data = request();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInt(subscriptionId);
                    transact(TRANSACTION_UNSUBSCRIBE, data, reply);
                } finally { reply.recycle(); data.recycle(); }
            }

            private Parcel request() {
                Parcel data = Parcel.obtain();
                data.writeInterfaceToken(DESCRIPTOR);
                return data;
            }

            private void transact(int code, Parcel data, Parcel reply) throws RemoteException {
                if (!remote.transact(code, data, reply, 0)) {
                    throw new RemoteException("Vehicle API transaction was not handled: " + code);
                }
                reply.readException();
            }

            private static int checkedCount(int count) throws RemoteException {
                if (count < 0 || count > 4096) throw new RemoteException("Invalid source status count");
                return count;
            }
        }
    }
}
