package android.database;

public interface Cursor {
    int FIELD_TYPE_BLOB = 4;
    String[] getColumnNames();
    boolean moveToNext();
    boolean isNull(int index);
    int getType(int index);
    String getString(int index);
    void close();
}
