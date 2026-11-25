package android.net;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.util.concurrent.CountDownLatch;
public class LocalSocket {
    public static volatile LocalSocket latest;
    public static volatile int mode;
    public static volatile CountDownLatch gate = new CountDownLatch(0);
    public static volatile CountDownLatch closeGate = new CountDownLatch(0);
    public static volatile CountDownLatch closeEntered = new CountDownLatch(1);
    public volatile boolean closed;
    public volatile int closeCount;
    public int timeout;
    private int index;
    public LocalSocket() { latest = this; }
    public void connect(LocalSocketAddress address) throws IOException {
        if (mode == 1) throw new IOException("connect failure");
        if (mode == 2) {
            try { gate.await(); } catch (InterruptedException e) { throw new IOException(e); }
        }
    }
    public InputStream getInputStream() throws IOException {
        if (mode == 3) throw new IOException("stream failure");
        return new InputStream() {
            public int read() throws IOException {
                if (closed) throw new IOException("closed");
                if (mode == 4) throw new SocketTimeoutException("read timeout");
                return index++ < 3 ? index : -1;
            }
        };
    }
    public void setSoTimeout(int value) throws IOException { if (closed) throw new IOException("closed"); timeout = value; }
    public synchronized void close() throws IOException {
        closeCount++; closeEntered.countDown();
        try { closeGate.await(); } catch (InterruptedException e) { throw new IOException(e); }
        closed = true;
    }
}
