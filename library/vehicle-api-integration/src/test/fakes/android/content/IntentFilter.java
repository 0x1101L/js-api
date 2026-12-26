package android.content;
public class IntentFilter {
    final java.util.Set<String> actions = new java.util.HashSet<String>();
    public final void addAction(String action) { actions.add(action); }
}
