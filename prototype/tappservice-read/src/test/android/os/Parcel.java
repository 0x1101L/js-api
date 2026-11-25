package android.os;

public final class Parcel {
    public static Parcel obtain() { return new Parcel(); }
    public void writeInterfaceToken(String descriptor) { }
    public void readException() throws RemoteException { }
    public int readInt() { return 0; }
    public String readString() { return null; }
    public void recycle() { }
}
