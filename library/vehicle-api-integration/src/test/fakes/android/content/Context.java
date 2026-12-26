package android.content;
import java.util.ArrayList;
import java.util.List;
/** Delivers to one receiver, only for actions in its filter. */
public class Context {
    public boolean bluetooth = true, refuseSend;
    public final List<String> sent = new ArrayList<String>();
    public BroadcastReceiver receiver;
    private IntentFilter filter;
    public int checkCallingOrSelfPermission(String name) {
        return bluetooth && "android.permission.BLUETOOTH".equals(name) ? 0 : -1;
    }
    public Intent registerReceiver(BroadcastReceiver value, IntentFilter wanted) { receiver = value; filter = wanted; return null; }
    public void unregisterReceiver(BroadcastReceiver value) {
        if (value != receiver) throw new IllegalArgumentException("not registered");
        receiver = null;
    }
    public void sendBroadcast(Intent intent) {
        if (refuseSend) throw new IllegalStateException("refused");
        sent.add(intent.getAction());
    }
    public void deliver(Intent intent) {
        if (receiver != null && filter.actions.contains(intent.getAction())) receiver.onReceive(this, intent);
    }
}
