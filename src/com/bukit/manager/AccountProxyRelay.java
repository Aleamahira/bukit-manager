package com.bukit.manager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import javax.net.ssl.SSLSocketFactory;

/**
 * Relay proxy loopback lokal untuk Account Proxy manual per slot
 * (1.3.2, pola muse-switcher): ProxyConfig AndroidX tidak mendukung
 * kredensial user/pass, jadi WebView slot menunjuk relay lokal ini
 * (127.0.0.1:portSlot) dan relay meneruskan ke proxy akun
 * HTTP/HTTPS/SOCKS5 dengan auth-nya. Berjalan di proses slot itu
 * sendiri; berhenti bersama prosesnya.
 */
public final class AccountProxyRelay {

    public static final class Spec {
        public String scheme = "";
        public String user = "";
        public String pass = "";
        public String host = "";
        public int port = 0;
        public boolean direct = false;
        public boolean hasAuth() { return !user.isEmpty(); }
    }

    /** Parse "direct" atau scheme://[user:pass@]host:port. Null bila tidak valid. */
    public static Spec parse(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        Spec spec = new Spec();
        if ("direct".equalsIgnoreCase(s)) {
            spec.direct = true;
            spec.scheme = "direct";
            return spec;
        }
        int p = s.indexOf("://");
        if (p <= 0) return null;
        spec.scheme = s.substring(0, p).toLowerCase(java.util.Locale.ROOT);
        if (!spec.scheme.equals("http") && !spec.scheme.equals("https")
                && !spec.scheme.equals("socks5")
                && !spec.scheme.equals("socks")) return null;
        String rest = s.substring(p + 3);
        int slash = rest.indexOf('/');
        if (slash >= 0) rest = rest.substring(0, slash);
        int at = rest.lastIndexOf('@');
        if (at >= 0) {
            String auth = rest.substring(0, at);
            rest = rest.substring(at + 1);
            int colon = auth.indexOf(':');
            try {
                if (colon >= 0) {
                    spec.user = java.net.URLDecoder.decode(
                            auth.substring(0, colon), "UTF-8");
                    spec.pass = java.net.URLDecoder.decode(
                            auth.substring(colon + 1), "UTF-8");
                } else {
                    spec.user = java.net.URLDecoder.decode(auth, "UTF-8");
                }
            } catch (Exception e) {
                return null;
            }
        }
        int colon = rest.lastIndexOf(':');
        if (colon <= 0) return null;
        spec.host = rest.substring(0, colon).trim();
        try {
            spec.port = Integer.parseInt(rest.substring(colon + 1).trim());
        } catch (NumberFormatException e) {
            return null;
        }
        if (spec.host.isEmpty() || spec.port < 1 || spec.port > 65535) {
            return null;
        }
        return spec;
    }

    /** Versi samaran untuk backup/UI: kredensial tidak ikut. */
    public static String masked(String raw) {
        Spec spec = parse(raw);
        if (spec == null) return "";
        if (spec.direct) return "direct";
        return spec.scheme + "://"
                + (spec.hasAuth() ? "***@" : "")
                + spec.host + ":" + spec.port;
    }

    private static ServerSocket server;
    private static String currentSpec = "";
    private static int currentPort = 0;

    /** Port relay lokal untuk slot ini; relay dinyalakan bila perlu. */
    public static synchronized int ensureRunning(int slot, String raw) {
        Spec spec = parse(raw);
        if (spec == null || spec.direct) return 0;
        int port = 20000 + slot;
        if (server != null && !server.isClosed()
                && raw.equals(currentSpec) && currentPort == port) {
            return port;
        }
        stopLocked();
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress("127.0.0.1", port));
        } catch (IOException e) {
            server = null;
            return 0;
        }
        currentSpec = raw;
        currentPort = port;
        final ServerSocket srv = server;
        Thread t = new Thread(() -> {
            while (!srv.isClosed()) {
                try {
                    Socket client = srv.accept();
                    new Thread(() -> handle(client, spec)).start();
                } catch (IOException e) {
                    break;
                }
            }
        });
        t.setDaemon(true);
        t.start();
        return port;
    }

    private static synchronized void stopLocked() {
        if (server != null) {
            try { server.close(); } catch (IOException ignored) { }
            server = null;
        }
        currentSpec = "";
        currentPort = 0;
    }

    private static void handle(Socket client, Spec spec) {
        Socket upstream = null;
        try {
            client.setSoTimeout(30000);
            InputStream cin = client.getInputStream();
            String head = readHead(cin);
            if (head == null) { client.close(); return; }
            String firstLine = head.split("\r\n")[0];
            String[] parts = firstLine.split(" ");
            if (parts.length < 2) { client.close(); return; }
            String method = parts[0];
            String target = parts[1];
            String host;
            int port;
            boolean connect = "CONNECT".equalsIgnoreCase(method);
            if (connect) {
                int c = target.lastIndexOf(':');
                host = target.substring(0, c);
                port = Integer.parseInt(target.substring(c + 1));
            } else {
                java.net.URI uri = new java.net.URI(target);
                host = uri.getHost();
                port = uri.getPort() > 0 ? uri.getPort() : 80;
                if (host == null) { client.close(); return; }
            }
            upstream = openUpstream(spec, host, port, connect, head);
            if (upstream == null) {
                OutputStream cout = client.getOutputStream();
                cout.write(("HTTP/1.1 502 Bad Gateway\r\n"
                        + "Content-Length: 0\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
                cout.flush();
                client.close();
                return;
            }
            if (connect) {
                OutputStream cout = client.getOutputStream();
                cout.write(("HTTP/1.1 200 Connection Established\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
                cout.flush();
            }
            pipeBoth(client, upstream);
        } catch (Exception e) {
            try { client.close(); } catch (Exception ignored) { }
            if (upstream != null) {
                try { upstream.close(); } catch (Exception ignored) { }
            }
        }
    }

    /** Buka jalur ke host:port lewat proxy akun. */
    private static Socket openUpstream(Spec spec, String host, int port,
                                       boolean connect, String head)
            throws Exception {
        if (spec.scheme.startsWith("socks")) {
            Socket s = new Socket();
            s.connect(new InetSocketAddress(spec.host, spec.port), 10000);
            s.setSoTimeout(30000);
            OutputStream out = s.getOutputStream();
            InputStream in = s.getInputStream();
            if (spec.hasAuth()) {
                out.write(new byte[]{5, 2, 0, 2});
            } else {
                out.write(new byte[]{5, 1, 0});
            }
            out.flush();
            byte[] resp = readN(in, 2);
            if (resp[0] != 5 || resp[1] == (byte) 0xFF) {
                s.close(); return null;
            }
            if (resp[1] == 2) {
                byte[] u = spec.user.getBytes(StandardCharsets.UTF_8);
                byte[] pw = spec.pass.getBytes(StandardCharsets.UTF_8);
                ByteArrayOutputStream auth = new ByteArrayOutputStream();
                auth.write(1); auth.write(u.length); auth.write(u);
                auth.write(pw.length); auth.write(pw);
                out.write(auth.toByteArray());
                out.flush();
                byte[] ar = readN(in, 2);
                if (ar[1] != 0) { s.close(); return null; }
            }
            byte[] hb = host.getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream req = new ByteArrayOutputStream();
            req.write(5); req.write(1); req.write(0); req.write(3);
            req.write(hb.length); req.write(hb);
            req.write((port >> 8) & 0xFF); req.write(port & 0xFF);
            out.write(req.toByteArray());
            out.flush();
            byte[] head4 = readN(in, 4);
            if (head4[1] != 0) { s.close(); return null; }
            int atyp = head4[3];
            if (atyp == 1) readN(in, 4);
            else if (atyp == 3) { int len = in.read(); readN(in, len); }
            else if (atyp == 4) readN(in, 16);
            readN(in, 2);
            if (!connect) {
                // Permintaan HTTP biasa: teruskan head aslinya.
                out.write(head.getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
            return s;
        }
        // HTTP/HTTPS proxy.
        Socket s;
        if ("https".equals(spec.scheme)) {
            s = SSLSocketFactory.getDefault().createSocket();
            s.connect(new InetSocketAddress(spec.host, spec.port), 10000);
            ((javax.net.ssl.SSLSocket) s).startHandshake();
        } else {
            s = new Socket();
            s.connect(new InetSocketAddress(spec.host, spec.port), 10000);
        }
        s.setSoTimeout(30000);
        OutputStream out = s.getOutputStream();
        InputStream in = s.getInputStream();
        String authHeader = "";
        if (spec.hasAuth()) {
            String token = Base64.getEncoder().encodeToString(
                    (spec.user + ":" + spec.pass)
                            .getBytes(StandardCharsets.UTF_8));
            authHeader = "Proxy-Authorization: Basic " + token + "\r\n";
        }
        if (connect) {
            String req = "CONNECT " + host + ":" + port + " HTTP/1.1\r\n"
                    + "Host: " + host + ":" + port + "\r\n"
                    + authHeader + "\r\n";
            out.write(req.getBytes(StandardCharsets.UTF_8));
            out.flush();
            String respHead = readHead(in);
            if (respHead == null || !respHead.contains(" 200")) {
                s.close(); return null;
            }
        } else {
            // Teruskan permintaan absolute-form + auth proxy.
            String[] lines = head.split("\r\n");
            StringBuilder sb = new StringBuilder();
            sb.append(lines[0]).append("\r\n");
            sb.append(authHeader);
            for (int i = 1; i < lines.length; i++) {
                if (lines[i].toLowerCase(java.util.Locale.ROOT)
                        .startsWith("proxy-")) continue;
                sb.append(lines[i]).append("\r\n");
            }
            sb.append("\r\n");
            out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
        return s;
    }

    private static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int matched = 0;
        int b;
        while ((b = in.read()) != -1) {
            buf.write(b);
            if (buf.size() > 65536) return null;
            if ((matched == 0 && b == '\r') || (matched == 1 && b == '\n')
                    || (matched == 2 && b == '\r')) {
                matched++;
            } else if (matched == 3 && b == '\n') {
                return buf.toString("UTF-8");
            } else {
                matched = b == '\r' ? 1 : 0;
            }
        }
        return buf.size() == 0 ? null : buf.toString("UTF-8");
    }

    private static byte[] readN(InputStream in, int n) throws IOException {
        byte[] buf = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(buf, off, n - off);
            if (r < 0) throw new IOException("eof");
            off += r;
        }
        return buf;
    }

    private static void pipeBoth(Socket a, Socket b) {
        Thread t = new Thread(() -> pipe(a, b));
        t.setDaemon(true);
        t.start();
        pipe(b, a);
    }

    private static void pipe(Socket from, Socket to) {
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (Exception ignored) {
        } finally {
            try { from.close(); } catch (Exception ignored) { }
            try { to.close(); } catch (Exception ignored) { }
        }
    }
}
