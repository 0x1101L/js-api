package org.jsapi.provider;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;

/** Android adapter; query occurs only through an explicit ProviderReader.query call. */
public final class AndroidProviderSource implements ProviderReader.Source {
    private final ContentResolver resolver;
    public AndroidProviderSource(ContentResolver resolver) {
        if (resolver == null) throw new IllegalArgumentException("resolver is required");
        this.resolver = resolver;
    }
    public ProviderReader.Rows query(String uri) {
        if (!ProviderReader.isAllowed(uri)) throw new IllegalArgumentException("URI not allowed");
        final Cursor cursor = resolver.query(Uri.parse(uri), ProviderReader.projectionFor(uri), null, null, null);
        if (cursor == null) return null;
        return new ProviderReader.Rows() {
            public String[] columns() { return cursor.getColumnNames(); }
            public boolean next() { return cursor.moveToNext(); }
            public String value(int index) {
                if (cursor.isNull(index)) return null;
                if (cursor.getType(index) == Cursor.FIELD_TYPE_BLOB) return "[binary]";
                return cursor.getString(index);
            }
            public void close() { cursor.close(); }
        };
    }
}
