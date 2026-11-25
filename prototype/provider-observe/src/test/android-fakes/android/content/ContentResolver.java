package android.content;

import android.database.ContentObserver;
import android.net.Uri;

public abstract class ContentResolver {
    public abstract void registerContentObserver(Uri uri, boolean notifyForDescendants,
            ContentObserver observer);
    public abstract void unregisterContentObserver(ContentObserver observer);
}
