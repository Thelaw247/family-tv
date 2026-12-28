package io.github.maxhayim.webmote;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;

import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.FileReader;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Real button presses without the code: a tiny program the laptop starts on the TV over adb (4-INSTALL, START-FRESH),
 * which may press keys the way `input keyevent` does. It listens on the TV's own loopback address and answers only
 * this app, by its user id. It stops when the TV restarts; TvLink is there for that.
 */
public final class KeyHelper {
    static final int TYPE = -1, INSTALL = -2;
    static final int PORT = 27123;   // below the range that outgoing connections use

    private KeyHelper() {
    }

    public static void main(String[] args) throws Exception {
        int uid = Integer.parseInt(args[0]);
        Class<?> type = Class.forName("android.hardware.input.InputManager");
        Object input = type.getMethod("getInstance").invoke(null);
        Method inject = type.getMethod("injectInputEvent", InputEvent.class, int.class);
        try (ServerSocket server = new ServerSocket(PORT, 4, InetAddress.getByName("127.0.0.1"))) {
            while (true) {
                Socket s = server.accept();
                Thread t = new Thread(() -> serve(s, uid, input, inject));
                t.setDaemon(true);
                t.start();
            }
        }
    }

    private static void serve(Socket socket, int uid, Object input, Method inject) {
        try (Socket s = socket) {
            if (owner(s.getPort()) != uid) return;
            s.setTcpNoDelay(true);
            DataInputStream in = new DataInputStream(s.getInputStream());
            while (true) {
                int code = in.readInt();
                if (code == INSTALL) {
                    new java.io.DataOutputStream(s.getOutputStream()).writeUTF(install(in));
                    return;
                }
                // 0 asks whether anyone is there; -1 comes before words to type.
                boolean done = code == 0 || (code == TYPE ? type(input, inject, in.readUTF()) : press(input, inject, code));
                s.getOutputStream().write(done ? 1 : 0);
                s.getOutputStream().flush();
            }
        } catch (IOException | ReflectiveOperationException e) {
            // The app went away, or this TV won't have it.
        }
    }

    private static boolean press(Object input, Method inject, int code) throws ReflectiveOperationException {
        long now = SystemClock.uptimeMillis();
        boolean done = true;
        for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            KeyEvent e = new KeyEvent(now, now, action, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD);
            done &= (Boolean) inject.invoke(input, e, 0);
        }
        return done;
    }

    /** Letters as a keyboard would press them; false for ones no key makes (emoji). */
    private static boolean type(Object input, Method inject, String text) throws ReflectiveOperationException {
        KeyEvent[] events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(text.toCharArray());
        if (events == null) return false;
        boolean done = true;
        for (KeyEvent e : events) {
            e.setSource(InputDevice.SOURCE_KEYBOARD);
            done &= (Boolean) inject.invoke(input, KeyEvent.changeTimeRepeat(e, SystemClock.uptimeMillis(), 0), 0);
        }
        return done;
    }

    /** An update that Updater has checked, streamed to Android's package manager. */
    private static String install(DataInputStream in) throws IOException {
        long left = in.readLong();
        Process p = new ProcessBuilder("pm", "install", "-r", "-S", String.valueOf(left)).redirectErrorStream(true).start();
        try (java.io.OutputStream to = p.getOutputStream()) {
            byte[] buf = new byte[1 << 16];
            while (left > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                if (n < 0) throw new IOException("cut off");
                to.write(buf, 0, n);
                left -= n;
            }
        } catch (IOException e) {
            p.destroy();
            throw e;
        }
        try (BufferedReader r = new BufferedReader(new java.io.InputStreamReader(p.getInputStream()))) {
            StringBuilder said = new StringBuilder();
            for (String line; (line = r.readLine()) != null && said.length() < 2_000; ) said.append(line).append(' ');
            String all = said.toString().trim();
            if (all.startsWith("Success")) {
                Thread t = new Thread(KeyHelper::wakeRemote);
                t.setDaemon(true);
                t.start();
            }
            return all;
        }
    }

    private static final String REMOTE = "com.dewetluus.tvremote/io.github.maxhayim.webmote.RemoteService";
    /** Off the list of services and back on it: Android then starts one it had given up on. */
    private static final String AGAIN = "s=$(settings get secure enabled_accessibility_services); "
            + "case \":$s:\" in *:" + REMOTE + ":*) ;; *) exit;; esac; "   // someone switched it off on purpose
            + "r=$(echo \"$s\" | tr ':' '\\n' | grep -v '^" + REMOTE + "$' | tr '\\n' ':' | sed 's/:*$//'); "
            + "if [ -n \"$r\" ]; then settings put secure enabled_accessibility_services \"$r\"; "
            + "else settings delete secure enabled_accessibility_services; fi; sleep 2; "
            + "settings put secure enabled_accessibility_services \"" + REMOTE + "${r:+:$r}\"; "
            + "settings put secure accessibility_enabled 1";

    /**
     * Replacing the remote's app ends it, and Android sometimes leaves its service off afterwards: then nobody in the
     * house has a remote. This process outlives the update, so it looks whether the page came back.
     */
    private static void wakeRemote() {
        try {
            for (int tries = 0; tries < 4; tries++) {
                Thread.sleep(10_000);
                if (serving()) return;
                new ProcessBuilder("sh", "-c", AGAIN).redirectErrorStream(true).redirectOutput(new java.io.File("/dev/null")).start().waitFor();
            }
        } catch (IOException | InterruptedException e) {
            // Nothing more to try from here.
        }
    }

    private static boolean serving() throws IOException {
        for (String file : new String[]{"/proc/net/tcp6", "/proc/net/tcp"}) {
            try (BufferedReader r = new BufferedReader(new FileReader(file))) {
                if (serving(r)) return true;
            } catch (java.io.FileNotFoundException e) {
                // no IPv6 here
            }
        }
        return false;
    }

    /** Whether something listens (state 0A) on the page's port, 8080. */
    static boolean serving(BufferedReader table) throws IOException {
        for (String line; (line = table.readLine()) != null; ) {
            String[] f = line.trim().split("\\s+");
            if (f.length > 3 && f[1].endsWith(":1F90") && f[3].equals("0A")) return true;
        }
        return false;
    }

    /** The user id behind a loopback connection from {@code port}, or -1. */
    private static int owner(int port) throws IOException {
        for (String file : new String[]{"/proc/net/tcp", "/proc/net/tcp6"}) {
            try (BufferedReader r = new BufferedReader(new FileReader(file))) {
                int uid = owner(r, port);
                if (uid >= 0) return uid;
            } catch (java.io.FileNotFoundException e) {
                // no IPv6 here
            }
        }
        return -1;
    }

    static int owner(BufferedReader table, int port) throws IOException {
        String mine = String.format(":%04X", port), theirs = String.format(":%04X", PORT);
        table.readLine();
        for (String line; (line = table.readLine()) != null; ) {
            String[] f = line.trim().split("\\s+");
            if (f.length > 7 && f[1].endsWith(mine) && f[2].endsWith(theirs)) return Integer.parseInt(f[7]);
        }
        return -1;
    }
}
