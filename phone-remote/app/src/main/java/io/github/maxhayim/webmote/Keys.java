package io.github.maxhayim.webmote;

import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

/** This app's end of KeyHelper: presses keys through it while it is running. */
final class Keys {
    private static final long RETRY_MS = 5_000;
    private final int port;
    private Socket socket;
    private long triedAt = -RETRY_MS;
    private volatile boolean up;

    Keys(int port) {
        this.port = port;
    }

    boolean ready() {
        if (!up) press(0);
        return up;
    }

    /** One key; false when the helper isn't there. */
    boolean press(int code) {
        return send(code, null);
    }

    /** Letters, as from a keyboard. */
    boolean type(String text) {
        return send(KeyHelper.TYPE, text);
    }

    private synchronized boolean send(int code, String text) {
        for (int go = 0; go < 2; go++) {
            boolean fresh = socket == null;
            try {
                if (fresh) {
                    long now = System.nanoTime() / 1_000_000;
                    if (now - triedAt < RETRY_MS) return false;
                    triedAt = now;
                    Socket s = new Socket();
                    s.connect(new InetSocketAddress("127.0.0.1", port), 300);
                    s.setTcpNoDelay(true);
                    s.setSoTimeout(1_500);
                    socket = s;
                }
                DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                out.writeInt(code);
                if (text != null) out.writeUTF(text);
                out.flush();
                int answer = socket.getInputStream().read();
                if (answer < 0) throw new IOException("closed");
                up = true;
                triedAt = -RETRY_MS;
                return answer == 1;
            } catch (IOException e) {
                close();
                if (fresh) return false;   // else it was an old connection: once more on a new one
            }
        }
        return false;
    }

    /** Hands an update to the helper to install; what Android answered, "Success" when it is in. */
    String install(java.io.File apk) throws IOException {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 1_000);
            s.setSoTimeout(180_000);
            DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(s.getOutputStream(), 1 << 16));
            out.writeInt(KeyHelper.INSTALL);
            out.writeLong(apk.length());
            try (java.io.InputStream in = new java.io.FileInputStream(apk)) {
                byte[] buf = new byte[1 << 16];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            }
            out.flush();
            return new java.io.DataInputStream(s.getInputStream()).readUTF();
        }
    }

    synchronized void close() {
        up = false;
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
            // Closing anyway.
        }
        socket = null;
    }

    /** Try again now. */
    synchronized void reset() {
        close();
        triedAt = -RETRY_MS;
    }
}
