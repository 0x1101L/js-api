package android.content;
import android.os.Bundle;
public class Intent {
    private final String action; private Bundle extras;
    public Intent(String action) { this.action = action; }
    public String getAction() { return action; }
    public Bundle getExtras() { return extras; }
    public Intent setExtras(Bundle value) { extras = value; return this; }
}
