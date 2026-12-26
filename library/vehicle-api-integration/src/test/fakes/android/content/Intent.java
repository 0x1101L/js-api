package android.content;
import java.util.HashMap;
public class Intent {
    private final String action;
    private final HashMap<String, Object> extras = new HashMap<String, Object>();
    public Intent(String action) { this.action = action; }
    public String getAction() { return action; }
    public Intent putExtra(String name, int value) { extras.put(name, value); return this; }
    public Intent putExtra(String name, String value) { extras.put(name, value); return this; }
    public int getIntExtra(String name, int fallback) {
        Object value = extras.get(name); return value instanceof Integer ? (Integer) value : fallback;
    }
    public String getStringExtra(String name) {
        Object value = extras.get(name); return value instanceof String ? (String) value : null;
    }
}
