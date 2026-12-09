package android.os;

import java.util.ArrayList;
import java.util.List;

/** Ordered, typed Parcel stand-in for host wire-contract checks. */
public final class Parcel {
    private final List<Object> fields = new ArrayList<Object>();
    private int position;

    private Parcel() { }

    public static Parcel obtain() { return new Parcel(); }
    public void recycle() { fields.clear(); }
    public void setDataPosition(int position) { this.position = position; }

    public void writeInterfaceToken(String descriptor) { writeString(descriptor); }
    public void enforceInterface(String descriptor) {
        if (!descriptor.equals(readString())) throw new SecurityException("Wrong interface token");
    }

    public void writeNoException() { writeInt(0); }
    public void readException() {
        if (readInt() != 0) throw new IllegalStateException("Binder reply reports an exception");
    }

    public void writeStrongBinder(IBinder value) { put(value); }
    public IBinder readStrongBinder() { return (IBinder) next(); }

    public void writeInt(int value) { put(value); }
    public int readInt() { return (Integer) next(); }

    public void writeLong(long value) { put(value); }
    public long readLong() { return (Long) next(); }

    public void writeFloat(float value) { put(value); }
    public float readFloat() { return (Float) next(); }

    public void writeDouble(double value) { put(value); }
    public double readDouble() { return (Double) next(); }

    public void writeByte(byte value) { put(value); }
    public byte readByte() { return (Byte) next(); }

    public void writeString(String value) { put(value); }
    public String readString() { return (String) next(); }

    public void writeByteArray(byte[] value) { put(value.clone()); }
    public byte[] createByteArray() { return ((byte[]) next()).clone(); }

    public void writeBooleanArray(boolean[] value) { put(value.clone()); }
    public boolean[] createBooleanArray() { return ((boolean[]) next()).clone(); }

    public void writeCharArray(char[] value) { put(value.clone()); }
    public char[] createCharArray() { return ((char[]) next()).clone(); }

    public void writeIntArray(int[] value) { put(value.clone()); }
    public int[] createIntArray() { return ((int[]) next()).clone(); }

    public void writeLongArray(long[] value) { put(value.clone()); }
    public long[] createLongArray() { return ((long[]) next()).clone(); }

    public void writeFloatArray(float[] value) { put(value.clone()); }
    public float[] createFloatArray() { return ((float[]) next()).clone(); }

    public void writeDoubleArray(double[] value) { put(value.clone()); }
    public double[] createDoubleArray() { return ((double[]) next()).clone(); }

    public void writeStringArray(String[] value) { put(value.clone()); }
    public String[] createStringArray() { return ((String[]) next()).clone(); }

    private void put(Object value) {
        if (position == fields.size()) fields.add(value);
        else fields.set(position, value);
        position++;
    }

    private Object next() { return fields.get(position++); }
}
