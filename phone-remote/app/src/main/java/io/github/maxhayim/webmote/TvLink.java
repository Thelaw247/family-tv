package io.github.maxhayim.webmote;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Presses real remote keys through the TV's own remote service (the one Google's phone remote uses), from inside the
 * TV: Android 12 and older give apps no other way to press the D-pad, and an accessibility service can't steer apps
 * that draw their own screens, like Netflix. The person allows it once, by typing the code the TV shows, exactly as
 * for a phone. It only ever talks to this same TV (the loopback address), so nothing goes over the network.
 *
 * <p>Android TV Remote protocol v2; the messages follow the androidtvremote2 project's definitions. Plain Java, so it
 * is tested on a computer.
 */
final class TvLink {
    /** Where the key pair is kept: SharedPreferences on the TV, a map in tests. */
    interface Store {
        String get(String key);

        void put(String key, String value);
    }

    private static final java.util.logging.Logger LOG = java.util.logging.Logger.getLogger("TvLink");
    static final int PAIR_PORT = 6467, REMOTE_PORT = 6466;
    private static final int PING = 1, KEY = 2, POWER = 32, VOLUME = 64, APP_LINK = 512;
    private static final int OK = 200, SHORT = 3;
    private static final int MAX_MESSAGE = 1 << 20;

    private final Store store;
    /** The TV's addresses, best first: loopback, then its own on the network for a service that skips loopback. */
    private final java.util.function.Supplier<String[]> hosts;
    private volatile long downSince;
    private final int pairPort, remotePort;
    private SSLContext tls;
    private X509Certificate mine;

    private SSLSocket pairing;
    private volatile boolean stopped = true;
    private volatile boolean ready;
    private volatile String problem = "";
    private volatile SSLSocket remote;
    private Thread worker;

    TvLink(Store store, java.util.function.Supplier<String[]> hosts, int pairPort, int remotePort) {
        this.store = store;
        this.hosts = hosts;
        this.pairPort = pairPort;
        this.remotePort = remotePort;
    }

    /** "ready", "connecting" (allowed before, not connected right now), "lost" (that for a while) or "off" (never allowed). */
    String state() {
        if (ready) return "ready";
        if (!allowed()) return "off";
        // Trying for a while without getting in: the TV may have forgotten the code, so offer it again.
        return downSince != 0 && System.nanoTime() - downSince > 15_000_000_000L ? "lost" : "connecting";
    }

    String problem() {
        return problem;
    }

    private boolean allowed() {
        return "yes".equals(store.get("link.allowed"));
    }

    // ---- staying connected ----------------------------------------------------------------------------------

    synchronized void start() {
        if (!stopped || !allowed()) return;
        stopped = false;
        worker = new Thread(this::run, "tv-link");
        worker.setDaemon(true);
        worker.start();
    }

    synchronized void stop() {
        stopped = true;
        ready = false;
        close(remote);
        close(pairing);
        pairing = null;
        if (worker != null) worker.interrupt();
        worker = null;
    }

    private void run() {
        Thread me = Thread.currentThread();
        long wait = 1_000;
        boolean everReady = false;
        downSince = System.nanoTime();
        while (!stopped && worker == me) {
            long began = System.nanoTime();
            try (SSLSocket s = connect(remotePort)) {
                remote = s;
                // The TV pings every five seconds; silence much longer than that is a dead connection.
                s.setSoTimeout(20_000);
                InputStream in = s.getInputStream();
                while (!stopped) answer(read(in), s);
            } catch (IOException | GeneralSecurityException | RuntimeException e) {
                problem = String.valueOf(e.getMessage());
                LOG.info("keys: " + e.getClass().getSimpleName() + " " + problem);
            } finally {
                if (ready) {
                    downSince = System.nanoTime();
                    everReady = true;
                }
                ready = false;
                remote = null;
            }
            if (System.nanoTime() - began > 30_000_000_000L) wait = 1_000;
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                return;
            }
            // A TV that has never let it in this time round won't in half a minute either.
            wait = Math.min(wait * 2, everReady ? 30_000 : 600_000);
        }
    }

    private void answer(Msg m, SSLSocket s) throws IOException {
        if (m.has(1)) {
            int can = (int) m.message(1).number(1);
            int use = can & (PING | KEY | POWER | VOLUME | APP_LINK);
            Out device = new Out().number(3, 1).text(4, "1").text(5, "atvremote").text(6, "1.0.0");
            send(s, new Out().message(1, new Out().number(1, use).message(2, device)));
            active = use;
        } else if (m.has(2)) {
            send(s, new Out().message(2, new Out().number(1, active)));
            up();
        } else if (m.has(8)) {
            send(s, new Out().message(9, new Out().number(1, m.message(8).number(1))));
        } else if (m.has(40)) {
            up();
        }
    }

    private void up() {
        if (!ready) LOG.info("keys: ready");
        problem = "";
        ready = true;
    }

    private int active;

    /** One key press; false when there is no connection to send it on. */
    boolean press(int keyCode) {
        SSLSocket s = remote;
        if (!ready || s == null) return false;
        try {
            send(s, new Out().message(10, new Out().number(1, keyCode).number(2, SHORT)));
            return true;
        } catch (IOException e) {
            close(s);
            return false;
        }
    }

    // ---- being allowed, once --------------------------------------------------------------------------------

    /** Asks the TV to show its code. Returns "" when it is on screen, else what went wrong. */
    synchronized String ask(String name) {
        close(pairing);
        pairing = null;
        try {
            SSLSocket s = connect(pairPort);
            s.setSoTimeout(10_000);
            try {
                send(s, outer().message(10, new Out().text(1, "atvremote").text(2, name)));
                expect(s, 11);
                Out hex = new Out().number(1, 3).number(2, 6);
                send(s, outer().message(20, new Out().message(1, hex).number(3, 1)));
                expect(s, 20);
                send(s, outer().message(30, new Out().message(1, hex).number(2, 1)));
                expect(s, 31);
            } catch (IOException e) {
                close(s);
                throw e;
            }
            pairing = s;
            return "";
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            LOG.info("code: " + e.getClass().getSimpleName() + " " + e.getMessage());
            return "The TV didn't show a code (" + e.getMessage() + ").";
        }
    }

    /** The code from the TV's screen. Returns "" when the TV accepted it, else what to tell the person. */
    synchronized String finish(String code) {
        SSLSocket s = pairing;
        if (s == null) return "That code has expired. Ask for a new one.";
        String c = code == null ? "" : code.trim().toUpperCase(java.util.Locale.ROOT);
        if (!c.matches("[0-9A-F]{6}")) return "The code is 6 characters, using 0-9 and A-F.";
        byte[] typed = new byte[3];
        for (int i = 0; i < 3; i++) typed[i] = (byte) Integer.parseInt(c.substring(2 * i, 2 * i + 2), 16);
        try {
            RSAPublicKey a = (RSAPublicKey) mine.getPublicKey();
            RSAPublicKey b = (RSAPublicKey) s.getSession().getPeerCertificates()[0].getPublicKey();
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            d.update(unsigned(a.getModulus()));
            d.update(unsigned(a.getPublicExponent()));
            d.update(unsigned(b.getModulus()));
            d.update(unsigned(b.getPublicExponent()));
            d.update(typed, 1, 2);
            byte[] secret = d.digest();
            // The code's first byte is a check on the rest, so a typing slip is caught without ending the pairing.
            if (secret[0] != typed[0]) return "That's not the code on the TV. Check it and try again.";
            send(s, outer().message(40, new Out().bytes(1, secret)));
            expect(s, 41);
            store.put("link.allowed", "yes");
            LOG.info("code: accepted");
            stop();
            start();
            return "";
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            close(s);
            pairing = null;
            return "The TV didn't accept it. Ask for a new code.";
        }
    }

    private static Out outer() {
        return new Out().number(1, 2).number(2, OK);
    }

    private static void expect(SSLSocket s, int field) throws IOException {
        Msg m = read(s.getInputStream());
        if (m.number(2) != OK) throw new IOException("status " + m.number(2));
        if (!m.has(field)) throw new IOException("unexpected answer");
    }

    // ---- TLS with our own certificate -----------------------------------------------------------------------

    private SSLSocket connect(int port) throws IOException, GeneralSecurityException {
        IOException last = null;
        for (String host : hosts.get()) {
            if (host == null) continue;
            try {
                return connect(host, port);
            } catch (java.net.ConnectException | java.net.SocketTimeoutException e) {
                last = e;   // nothing answers there
                LOG.info(host + ":" + port + " " + e.getMessage());
            }
        }
        throw last != null ? last : new IOException("no address");
    }

    private SSLSocket connect(String host, int port) throws IOException, GeneralSecurityException {
        SSLSocket s = (SSLSocket) context().getSocketFactory().createSocket();
        try {
            s.connect(new InetSocketAddress(host, port), 5_000);
            s.setTcpNoDelay(true);
            s.setSoTimeout(10_000);
            s.startHandshake();
            return s;
        } catch (IOException | RuntimeException e) {
            close(s);
            throw e;
        }
    }

    private synchronized SSLContext context() throws GeneralSecurityException, IOException {
        if (tls != null) return tls;
        String key = store.get("link.key"), cert = store.get("link.cert");
        PrivateKey secret;
        if (key == null || cert == null) {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            KeyPair pair = g.generateKeyPair();
            byte[] der = selfSigned(pair, "tv-remote");
            store.put("link.key", Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()));
            store.put("link.cert", Base64.getEncoder().encodeToString(der));
            secret = pair.getPrivate();
            mine = parse(der);
        } else {
            secret = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(key)));
            mine = parse(Base64.getDecoder().decode(cert));
        }
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        ks.setKeyEntry("me", secret, new char[0], new Certificate[]{mine});
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(ks, new char[0]);
        SSLContext c = SSLContext.getInstance("TLS");
        c.init(keys.getKeyManagers(), new TrustManager[]{SAME_TV}, null);
        tls = c;
        return c;
    }

    /**
     * The TV's remote service signs its own certificate, so there is no authority to check it against. The connection
     * never leaves this TV (see the class comment), and the code on screen proves both ends to each other.
     */
    private static final X509TrustManager SAME_TV = new X509TrustManager() {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String type) {
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String type) {
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    };

    private static X509Certificate parse(byte[] der) throws GeneralSecurityException {
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
    }

    /** A self-signed certificate, written out by hand: Android has no public class that makes one from a plain key. */
    static byte[] selfSigned(KeyPair pair, String name) throws GeneralSecurityException {
        byte[] sha256Rsa = der(0x30, hex("06092a864886f70d01010b"), hex("0500"));
        byte[] who = der(0x30, der(0x31, der(0x30, hex("0603550403"), der(0x0c, name.getBytes(StandardCharsets.UTF_8)))));
        byte[] valid = der(0x30, der(0x17, ascii("200101000000Z")), der(0x17, ascii("491231235959Z")));
        byte[] isCa = der(0x30, hex("0603551d13"), der(0x04, der(0x30, hex("0101ff"))));
        byte[] tbs = der(0x30, der(0xa0, hex("020102")), hex("020203e8"), sha256Rsa, who, valid, who,
                pair.getPublic().getEncoded(), der(0xa3, der(0x30, isCa)));
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(pair.getPrivate());
        s.update(tbs);
        return der(0x30, tbs, sha256Rsa, der(0x03, new byte[]{0}, s.sign()));
    }

    private static byte[] der(int tag, byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(tag);
        if (n < 128) {
            b.write(n);
        } else {
            byte[] len = unsigned(BigInteger.valueOf(n));
            b.write(0x80 | len.length);
            b.write(len, 0, len.length);
        }
        for (byte[] p : parts) b.write(p, 0, p.length);
        return b.toByteArray();
    }

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    /** Big-endian, with no sign byte in front. */
    private static byte[] unsigned(BigInteger n) {
        byte[] b = n.toByteArray();
        return b.length > 1 && b[0] == 0 ? Arrays.copyOfRange(b, 1, b.length) : b;
    }

    private static void close(SSLSocket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (IOException | RuntimeException ignored) {
            // Closing anyway.
        }
    }

    // ---- the messages: just enough protocol buffers ---------------------------------------------------------

    private final Object writing = new Object();

    private void send(SSLSocket s, Out m) throws IOException {
        byte[] body = m.b.toByteArray();
        ByteArrayOutputStream framed = new ByteArrayOutputStream();
        varint(framed, body.length);
        framed.write(body, 0, body.length);
        synchronized (writing) {
            OutputStream out = s.getOutputStream();
            out.write(framed.toByteArray());
            out.flush();
        }
    }

    private static Msg read(InputStream in) throws IOException {
        long n = 0;
        for (int shift = 0; ; shift += 7) {
            int x = in.read();
            if (x < 0) throw new EOFException("the TV closed the connection");
            n |= (long) (x & 0x7f) << shift;
            if ((x & 0x80) == 0) break;
            if (shift > 28) throw new IOException("bad length");
        }
        if (n > MAX_MESSAGE) throw new IOException("bad length");
        byte[] b = new byte[(int) n];
        for (int at = 0; at < b.length; ) {
            int got = in.read(b, at, b.length - at);
            if (got < 0) throw new EOFException("the TV closed the connection");
            at += got;
        }
        return new Msg(b);
    }

    private static void varint(ByteArrayOutputStream b, long v) {
        while ((v & ~0x7fL) != 0) {
            b.write((int) (v & 0x7f) | 0x80);
            v >>>= 7;
        }
        b.write((int) v);
    }

    static final class Out {
        final ByteArrayOutputStream b = new ByteArrayOutputStream();

        Out number(int field, long v) {
            varint(b, (long) field << 3);
            varint(b, v);
            return this;
        }

        Out bytes(int field, byte[] v) {
            varint(b, (long) field << 3 | 2);
            varint(b, v.length);
            b.write(v, 0, v.length);
            return this;
        }

        Out text(int field, String v) {
            return bytes(field, v.getBytes(StandardCharsets.UTF_8));
        }

        Out message(int field, Out m) {
            return bytes(field, m.b.toByteArray());
        }
    }

    /** One received message: looks a field up each time, which is plenty for messages this small. */
    static final class Msg {
        private final byte[] b;
        private int at;

        Msg(byte[] b) {
            this.b = b;
        }

        boolean has(int field) throws IOException {
            return find(field) != null;
        }

        long number(int field) throws IOException {
            long[] f = find(field);
            return f == null ? 0 : f[0];
        }

        Msg message(int field) throws IOException {
            long[] f = find(field);
            return new Msg(f == null || f.length < 3 ? new byte[0] : Arrays.copyOfRange(b, (int) f[1], (int) f[2]));
        }

        private long[] find(int field) throws IOException {
            at = 0;
            while (at < b.length) {
                long tag = next();
                long[] value;
                switch ((int) (tag & 7)) {
                    case 0: value = new long[]{next()}; break;
                    case 1: value = new long[]{0}; at += 8; break;
                    case 2: {
                        long n = next();
                        if (n < 0 || n > b.length - at) throw new IOException("bad message");
                        value = new long[]{n, at, at + n};
                        at += (int) n;
                        break;
                    }
                    case 5: value = new long[]{0}; at += 4; break;
                    default: throw new IOException("bad message");
                }
                if (tag >>> 3 == field) return value;
            }
            return null;
        }

        private long next() throws IOException {
            long v = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                if (at >= b.length) throw new IOException("bad message");
                byte x = b[at++];
                v |= (long) (x & 0x7f) << shift;
                if ((x & 0x80) == 0) return v;
            }
            throw new IOException("bad message");
        }
    }
}
