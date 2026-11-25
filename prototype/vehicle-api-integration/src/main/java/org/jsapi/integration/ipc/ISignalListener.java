package org.jsapi.integration.ipc;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;
import org.jsapi.core.SignalReading;

/** Hand-written API 17 callback contract for signal subscriptions. */
public interface ISignalListener extends IInterface {
    void onSignal(SignalReading<?> reading) throws RemoteException;

    abstract class Stub extends Binder implements ISignalListener {
        private static final String DESCRIPTOR = "org.jsapi.integration.ipc.ISignalListener";
        private static final int TRANSACTION_ON_SIGNAL = IBinder.FIRST_CALL_TRANSACTION;

        public Stub() { attachInterface(this, DESCRIPTOR); }

        public static ISignalListener asInterface(IBinder binder) {
            if (binder == null) return null;
            IInterface local = binder.queryLocalInterface(DESCRIPTOR);
            if (local instanceof ISignalListener) return (ISignalListener) local;
            return new Proxy(binder);
        }

        public IBinder asBinder() { return this; }

        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(DESCRIPTOR);
                return true;
            }
            if (code == TRANSACTION_ON_SIGNAL) {
                data.enforceInterface(DESCRIPTOR);
                onSignal(SignalReadingTransport.read(data));
                if (reply != null) reply.writeNoException();
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }

        private static final class Proxy implements ISignalListener {
            private final IBinder remote;
            Proxy(IBinder remote) { this.remote = remote; }
            public IBinder asBinder() { return remote; }
            public void onSignal(SignalReading<?> reading) throws RemoteException {
                Parcel data = Parcel.obtain();
                try {
                    data.writeInterfaceToken(DESCRIPTOR);
                    SignalReadingTransport.write(data, reading);
                    if (!remote.transact(TRANSACTION_ON_SIGNAL, data, null, IBinder.FLAG_ONEWAY)) {
                        throw new RemoteException("Vehicle API callback was not handled");
                    }
                } finally {
                    data.recycle();
                }
            }
        }
    }
}
