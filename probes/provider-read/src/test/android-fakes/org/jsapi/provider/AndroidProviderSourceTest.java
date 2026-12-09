package org.jsapi.provider;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import java.util.Arrays;

public final class AndroidProviderSourceTest {
    private static final class FakeResolver extends ContentResolver {
        String uri;
        String[] projection;
        int calls;
        public Cursor query(Uri uri, String[] projection, String selection,
                String[] selectionArgs, String sortOrder) {
            calls++;
            this.uri = uri.toString();
            this.projection = projection;
            if (selection != null || selectionArgs != null || sortOrder != null)
                throw new AssertionError("unexpected query arguments");
            return null;
        }
    }

    public static void main(String[] args) throws Exception {
        FakeResolver resolver = new FakeResolver();
        AndroidProviderSource source = new AndroidProviderSource(resolver);
        if (resolver.calls != 0) throw new AssertionError("constructor queried");
        source.query(ProviderReader.VALET_STATS);
        if (resolver.calls != 1 || !ProviderReader.VALET_STATS.equals(resolver.uri))
            throw new AssertionError("incorrect query URI");
        if (!Arrays.equals(ProviderReader.projectionFor(ProviderReader.VALET_STATS), resolver.projection))
            throw new AssertionError("projection not passed to resolver");
        if (Arrays.asList(resolver.projection).contains("valet_password"))
            throw new AssertionError("password requested");
        source.query(ProviderReader.VEHICLE_INFO);
        if (resolver.projection != null) throw new AssertionError("legacy projection changed");
        try {
            source.query(ProviderReader.VALET_STATS + "/1");
            throw new AssertionError("unexpected URI accepted");
        } catch (IllegalArgumentException expected) { }
        if (resolver.calls != 2) throw new AssertionError("rejected URI reached resolver");
        System.out.println("Android adapter host fake projection checks: passed");
    }
}
