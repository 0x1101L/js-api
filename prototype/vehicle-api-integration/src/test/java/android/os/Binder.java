package android.os;

import java.io.FileDescriptor;

/** Host stand-in which forces generated-style callers through the Parcel proxy. */
public class Binder implements IBinder {
    private String descriptor;

    public void attachInterface(IInterface owner, String descriptor) { this.descriptor = descriptor; }
    public String getInterfaceDescriptor() { return descriptor; }
    public IInterface queryLocalInterface(String descriptor) { return null; }
    public boolean pingBinder() { return true; }
    public boolean isBinderAlive() { return true; }
    public void dump(FileDescriptor fd, String[] args) { }
    public void dumpAsync(FileDescriptor fd, String[] args) { }
    public void linkToDeath(DeathRecipient recipient, int flags) { }
    public boolean unlinkToDeath(DeathRecipient recipient, int flags) { return true; }

    public final boolean transact(int code, Parcel data, Parcel reply, int flags)
            throws RemoteException {
        data.setDataPosition(0);
        boolean handled = onTransact(code, data, reply, flags);
        if (reply != null) reply.setDataPosition(0);
        return handled;
    }

    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
            throws RemoteException {
        return false;
    }
}
