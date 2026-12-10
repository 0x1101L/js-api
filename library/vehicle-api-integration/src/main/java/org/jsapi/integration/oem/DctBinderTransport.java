package org.jsapi.integration.oem;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import org.jsapi.integration.telemetry.DctTransport;

/** Dashboard-derived Binder transactions; current HMD5 permission and ABI are unverified. */
public final class DctBinderTransport implements DctTransport {
    private static final String SERVICE = "com.hkmc.micom.hscanmicomservice";
    private static final String SIFACE = "com.hkmc.hscan.IHscanMicomService";
    private static final String LIFACE = "com.hkmc.hscan.IHscanMicomListener";
    private IBinder service, token, binderListener;
    public void register(final Listener listener) throws Exception {
        IBinder candidate = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, SERVICE);
        if (candidate == null || !SIFACE.equals(candidate.getInterfaceDescriptor())) throw new IllegalStateException("DCT service unavailable");
        IBinder newToken = new Binder();
        IBinder callback = new Binder() {
            protected boolean onTransact(int code, Parcel data, Parcel out, int flags) throws RemoteException {
                if (code == INTERFACE_TRANSACTION) { if (out != null) out.writeString(LIFACE); return true; }
                if (code < 1 || code > 3) return super.onTransact(code, data, out, flags);
                data.enforceInterface(LIFACE);
                if (code == 3) {
                    int source = data.readByte() & 255; data.readByte(); int kind = data.readByte() & 255;
                    byte[] response = data.createByteArray();
                    if (source == 0xc7 && kind == 0xa6 && response != null && response.length >= 3
                            && ((response[0] == 0x62 && response[1] == 1 && (response[2] & 255) == 0xa4)
                            || ((response[0] & 255) == 0x7f && response[1] == 0x22 && (response[2] & 255) != 0x78))) listener.onReply(response);
                }
                if (out != null) out.writeNoException();
                return true;
            }
        };
        call(candidate, 1, callback, newToken);
        service = candidate; binderListener = callback; token = newToken;
    }
    public void request(byte[] header, byte[] payload) throws Exception {
        if (service == null || !service.isBinderAlive()) throw new RemoteException("DCT service disconnected");
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeInterfaceToken(SIFACE);
            for (byte b : header) in.writeByte(b);
            in.writeByteArray(payload);
            if (!service.transact(3, in, out, 0)) throw new RemoteException("DCT request rejected");
            out.readException();
        } finally { in.recycle(); out.recycle(); }
    }
    public void unregister() throws Exception {
        IBinder current = service, listener = binderListener, owner = token;
        service = null; binderListener = null; token = null;
        if (current != null) call(current, 2, listener, owner);
    }
    private static void call(IBinder service, int code, IBinder listener, IBinder token) throws RemoteException {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeInterfaceToken(SIFACE); in.writeStrongBinder(listener); in.writeStrongBinder(token);
            if (!service.transact(code, in, out, 0)) throw new RemoteException("DCT listener transaction rejected");
            out.readException();
        } finally { in.recycle(); out.recycle(); }
    }
}
