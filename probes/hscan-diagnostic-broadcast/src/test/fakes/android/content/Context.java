package android.content;
public abstract class Context {
    public Context getApplicationContext() { return this; }
    public abstract Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter);
    public abstract void unregisterReceiver(BroadcastReceiver receiver);
}
