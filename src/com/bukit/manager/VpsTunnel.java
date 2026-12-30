package com.bukit.manager;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import androidx.webkit.ProxyConfig;
import androidx.webkit.ProxyController;
import androidx.webkit.WebViewFeature;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executor;

import libv2ray.CoreCallbackHandler;
import libv2ray.CoreController;
import libv2ray.Libv2ray;

/**
 * Tunnel VPS bawaan (1.2.4): core Xray resmi (AndroidLibXrayLite,
 * libgojni.so arm64-v8a + armeabi-v7a) ditanam di APK dan dijalankan
 * dari proses utama sebagai proxy lokal HTTP/SOCKS di 127.0.0.1.
 * Lalu lintas WebView tiap slot diarahkan ke proxy itu lewat
 * AndroidX WebKit ProxyController di proses slot masing-masing.
 * Tidak perlu aplikasi tunnel lain.
 *
 * Keadaan tunnel dibagikan antar-proses lewat file state/tunnel.json
 * (running, profil, IP keluar terverifikasi, waktu). Status
 * "terhubung" hanya ditulis setelah tes IP keluar lewat proxy
 * berhasil; bila gagal, core dimatikan dan status tetap mati.
 */
public final class VpsTunnel {

    public static final String ACTION_PROXY_CHANGED =
            "com.bukit.manager.PROXY_CHANGED";
    public static final String ACTION_TUNNEL_STATE =
            "com.bukit.manager.TUNNEL_STATE";

    private static CoreController controller;
    private static boolean coreEnvReady = false;

    private VpsTunnel() {
    }

    // ---------------- keadaan bersama antar-proses ----------------

    public static final class State {
        public boolean running = false;
        /** idle | connecting | connected | error */
        public String phase = "idle";
        public String profileId = "";
        public String profileName = "";
        public String exitIp = "";
        public String lastError = "";
        /** Progres percobaan hubungkan (ditampilkan di kartu status). */
        public String progress = "";
        /** Hasil uji Muse per endpoint (untuk diagnostik). */
        public String museDiag = "";
        /** Log percobaan hubungkan + alasan gagal tiap config. */
        public String attemptsLog = "";
        public long updatedAt = 0;
        /** Terakhir core terbukti hidup (heartbeat service / tes IP). */
        public long heartbeatAt = 0;
    }

    private static File stateFile(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "state");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, "tunnel.json");
    }

    public static State readState(Context ctx) {
        State s = new State();
        try {
            File f = stateFile(ctx);
            if (!f.exists()) return s;
            byte[] buf = new byte[(int) f.length()];
            try (FileInputStream in = new FileInputStream(f)) {
                int off = 0, n;
                while (off < buf.length
                        && (n = in.read(buf, off, buf.length - off)) > 0) {
                    off += n;
                }
            }
            JSONObject o = new JSONObject(new String(buf, StandardCharsets.UTF_8));
            s.running = o.optBoolean("running", false);
            s.phase = o.optString("phase", s.running ? "connected" : "idle");
            s.profileId = o.optString("profileId", "");
            s.profileName = o.optString("profileName", "");
            s.exitIp = o.optString("exitIp", "");
            s.lastError = o.optString("lastError", "");
            s.progress = o.optString("progress", "");
            s.museDiag = o.optString("museDiag", "");
            s.attemptsLog = o.optString("attemptsLog", "");
            s.updatedAt = o.optLong("updatedAt", 0);
            s.heartbeatAt = o.optLong("heartbeatAt", s.updatedAt);
        } catch (Exception ignored) {
        }
        return s;
    }

    static void writeState(Context ctx, State s) {
        writeState(ctx, s, true);
    }

    /** Heartbeat: tulis file saja, tanpa broadcast ke slot. */
    static void writeStateQuiet(Context ctx, State s) {
        writeState(ctx, s, false);
    }

    private static void writeState(Context ctx, State s, boolean broadcast) {
        try {
            JSONObject o = new JSONObject();
            o.put("running", s.running);
            o.put("phase", s.phase);
            o.put("profileId", s.profileId);
            o.put("profileName", s.profileName);
            o.put("exitIp", s.exitIp);
            o.put("lastError", s.lastError);
            o.put("progress", s.progress);
            o.put("museDiag", s.museDiag);
            o.put("attemptsLog", s.attemptsLog);
            o.put("updatedAt", System.currentTimeMillis());
            o.put("heartbeatAt", s.heartbeatAt);
            try (FileOutputStream out = new FileOutputStream(stateFile(ctx))) {
                out.write(o.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
        if (!broadcast) return;
        Intent intent = new Intent(ACTION_PROXY_CHANGED);
        intent.setPackage(ctx.getPackageName());
        ctx.sendBroadcast(intent);
        Intent stateIntent = new Intent(ACTION_TUNNEL_STATE);
        stateIntent.setPackage(ctx.getPackageName());
        ctx.sendBroadcast(stateIntent);
    }

    /** Port proxy lokal benar-benar menerima koneksi? */
    public static boolean proxyPortOpen() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1",
                    XrayConfig.HTTP_PORT), 800);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Tunnel dianggap aktif bila file keadaan bilang terhubung DAN
     * heartbeat-nya segar (service menulis ulang tiap 10 detik selama
     * core hidup). JANGAN memeriksa port dengan socket di sini:
     * isActive dipanggil dari thread UI, dan socket di thread UI
     * selalu gagal di Android (NetworkOnMainThreadException) —
     * itulah sebab status dulu selalu "Belum terhubung" dan layar
     * tahan Wajib VPS muncul walau tunnel sebenarnya jalan.
     */
    public static boolean isActive(Context ctx) {
        State s = readState(ctx);
        return s.running && "connected".equals(s.phase)
                && System.currentTimeMillis() - s.heartbeatAt < 45000;
    }

    public static boolean isConnecting(Context ctx) {
        State s = readState(ctx);
        return "connecting".equals(s.phase)
                && System.currentTimeMillis() - s.updatedAt < 120000;
    }

    /** Penanda kegagalan khusus: server jalan tapi Muse menolak/gagal. */
    public static final String MUSE_FAIL_PREFIX = "MUSE_GAGAL: ";

    public static void writeProgress(Context ctx, String profileName,
                                     String progress) {
        State s = readState(ctx);
        s.phase = "connecting";
        s.running = false;
        s.profileName = profileName == null ? s.profileName : profileName;
        s.progress = progress == null ? "" : progress;
        writeState(ctx, s);
    }

    /** Catat satu percobaan hubungkan + hasilnya (untuk kartu status/diagnostik). */
    public static void appendAttemptLog(Context ctx, String line) {
        State s = readState(ctx);
        String log = s.attemptsLog == null ? "" : s.attemptsLog;
        log = log.isEmpty() ? line : log + "\n" + line;
        String[] lines = log.split("\n");
        if (lines.length > 12) {
            StringBuilder sb = new StringBuilder();
            for (int i = lines.length - 12; i < lines.length; i++) {
                if (sb.length() > 0) sb.append("\n");
                sb.append(lines[i]);
            }
            log = sb.toString();
        }
        s.attemptsLog = log;
        writeState(ctx, s);
    }

    public static void clearAttemptLog(Context ctx) {
        State s = readState(ctx);
        s.attemptsLog = "";
        s.museDiag = "";
        writeStateQuiet(ctx, s);
    }

    /** Tulis keadaan gagal: status konsisten + alasan tampil di UI. */
    public static void writeError(Context ctx, String profileName,
                                  String message) {
        State prev = readState(ctx);
        State s = new State();
        s.museDiag = prev.museDiag;
        s.attemptsLog = prev.attemptsLog;
        s.running = false;
        s.phase = "error";
        s.profileName = profileName == null ? "" : profileName;
        s.lastError = message == null ? "Gagal menghubungkan tunnel."
                : message;
        writeState(ctx, s);
        applyWebViewProxy(ctx);
    }

    // ---------------- core Xray (proses utama) ----------------

    private static synchronized void ensureCoreEnv(Context ctx) {
        if (coreEnvReady) return;
        File dir = new File(ctx.getFilesDir(), "xray");
        if (!dir.exists()) dir.mkdirs();
        Libv2ray.initCoreEnv(dir.getAbsolutePath(), "");
        coreEnvReady = true;
    }

    public static String coreVersion() {
        try {
            return Libv2ray.checkVersionX();
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * Nyalakan core dengan profil ini, lalu buktikan dengan tes IP
     * keluar lewat proxy lokal. Bila tes gagal, core dimatikan dan
     * exception dilempar dengan pesan jujur. Panggil dari thread latar.
     */
    public static synchronized State connect(Context ctx, VpsProfile profile)
            throws Exception {
        State connecting = new State();
        connecting.phase = "connecting";
        connecting.profileId = profile.id;
        connecting.profileName = profile.name;
        writeState(ctx, connecting);
        try {
            return connectLocked(ctx, profile);
        } catch (Exception e) {
            stopCoreLocked();
            writeError(ctx, profile.name, e.getMessage());
            throw e;
        }
    }

    private static State connectLocked(Context ctx, VpsProfile profile)
            throws Exception {
        stopCoreLocked();
        ensureCoreEnv(ctx);
        String config = XrayConfig.build(profile);
        controller = Libv2ray.newCoreController(new CoreCallbackHandler() {
            @Override public long startup() { return 0; }
            @Override public long shutdown() { return 0; }
            @Override public long onEmitStatus(long code, String message) {
                return 0;
            }
        });
        try {
            controller.startLoop(config, -1);
        } catch (Throwable t) {
            stopCoreLocked();
            throw new Exception("Core Xray gagal start: " + rootMessage(t));
        }
        // Tunggu inbound lokal siap (maks ±5 detik).
        boolean open = false;
        for (int i = 0; i < 25 && !open; i++) {
            open = proxyPortOpen();
            if (!open) Thread.sleep(200);
        }
        if (!open) {
            stopCoreLocked();
            throw new Exception("Proxy lokal core tidak terbuka di 127.0.0.1:"
                    + XrayConfig.HTTP_PORT + ". Coba hubungkan lagi.");
        }
        String exit = fetchExitIpViaProxy();
        if (exit != null) {
            // IP keluar saja belum cukup: server gratis bisa saja
            // memblokir/ditolak Muse ("Ada masalah"). Buktikan
            // https://muse.ai benar-benar terjangkau lewat tunnel
            // sebelum menyatakan terhubung.
            MuseTest museTest = testMuseDeepViaProxy();
            State diagState = readState(ctx);
            diagState.museDiag = museTest.detail;
            writeStateQuiet(ctx, diagState);
            String muse = museTest.failure;
            if (muse != null) {
                stopCoreLocked();
                throw new Exception(MUSE_FAIL_PREFIX + "Server "
                        + profile.host + " terhubung (IP keluar " + exit
                        + "), tetapi Muse tidak terjangkau lewat server "
                        + "ini (" + muse + "). Server config gratis ini "
                        + "kemungkinan ditolak Muse; mencoba config "
                        + "lain lintas negara (Reshuffle otomatis).");
            }
        }
        if (exit == null) {
            stopCoreLocked();
            throw new Exception("Core jalan, tetapi tes IP keluar lewat "
                    + "server " + profile.host + ":" + profile.port
                    + " gagal. Config mungkin mati/ditolak server; "
                    + "ambil config lain (ping terkecil) lalu coba lagi.");
        }
        State s = new State();
        s.running = true;
        s.phase = "connected";
        s.profileId = profile.id;
        s.profileName = profile.name;
        s.exitIp = exit;
        s.museDiag = readState(ctx).museDiag;
        s.attemptsLog = readState(ctx).attemptsLog;
        s.heartbeatAt = System.currentTimeMillis();
        writeState(ctx, s);
        applyWebViewProxy(ctx);
        return s;
    }

    public static synchronized void disconnect(Context ctx) {
        stopCoreLocked();
        State s = new State();
        s.running = false;
        s.phase = "idle";
        writeState(ctx, s);
        applyWebViewProxy(ctx);
    }

    private static void stopCoreLocked() {
        if (controller != null) {
            try {
                controller.stopLoop();
            } catch (Throwable ignored) {
            }
            controller = null;
        }
    }

    public static synchronized boolean coreRunning() {
        try {
            return controller != null && controller.getIsRunning();
        } catch (Throwable t) {
            return false;
        }
    }

    private static String rootMessage(Throwable t) {
        Throwable cur = t;
        while (cur.getCause() != null) cur = cur.getCause();
        String m = cur.getMessage();
        return m == null || m.isEmpty()
                ? cur.getClass().getSimpleName() : m;
    }

    // ---------------- proxy WebView (semua proses) ----------------

    private static final Executor MAIN_EXECUTOR = command ->
            new Handler(Looper.getMainLooper()).post(command);

    /**
     * Terapkan/cabut proxy override WebView di proses ini mengikuti
     * keadaan tunnel. Dipanggil di proses dashboard dan tiap slot
     * sebelum halaman dimuat, dan lagi saat broadcast perubahan tiba.
     */
    public static void applyWebViewProxy(Context ctx) {
        applyWebViewProxy(ctx, null);
    }

    /**
     * Sama seperti applyWebViewProxy, tetapi onDone dipanggil SETELAH
     * ProxyController benar-benar selesai memasang/mencabut proxy.
     * Reload slot WAJIB menunggu callback ini: reload yang balapan
     * dengan pemasangan/pencabutan proxy membuat halaman error /
     * "tidak tersedia" sampai user refresh manual (laporan 1.2.6).
     */
    public static void applyWebViewProxy(Context ctx, Runnable onDone) {
        Runnable done = onDone == null ? () -> { } : onDone;
        try {
            if (!WebViewFeature.isFeatureSupported(
                    WebViewFeature.PROXY_OVERRIDE)) {
                done.run();
                return;
            }
            // Proxy HANYA dipasang bila tunnel terbukti aktif
            // (terhubung + heartbeat segar). Keadaan lama/mati tidak
            // boleh menunjuk port mati — itu yang membuat slot putih.
            if (isActive(ctx)) {
                ProxyConfig config = new ProxyConfig.Builder()
                        .addProxyRule("http://127.0.0.1:"
                                + XrayConfig.HTTP_PORT)
                        .addBypassRule("127.0.0.1")
                        .addBypassRule("localhost")
                        .build();
                ProxyController.getInstance().setProxyOverride(
                        config, MAIN_EXECUTOR, done);
            } else {
                ProxyController.getInstance().clearProxyOverride(
                        MAIN_EXECUTOR, done);
            }
        } catch (Throwable ignored) {
            // WebView lama tanpa ProxyController: slot tetap jalan
            // tanpa proxy; saklar Wajib VPS menahan slot bila perlu.
            done.run();
        }
    }

    /** Hasil uji dalam Muse lewat proxy: failure null = lolos. */
    public static final class MuseTest {
        public final String failure;
        public final String detail;
        MuseTest(String failure, String detail) {
            this.failure = failure;
            this.detail = detail;
        }
    }

    private static final String TEST_UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0 Mobile "
                    + "Safari/537.36";

    static final class Probe {
        int code = -1;
        String error = "";
        String body = "";
        String contentType = "";
        String server = "";
    }

    /**
     * 403 pada endpoint API tanpa cookie sesi BUKAN otomatis penolakan
     * server/WAF: /api/auth/check memang bisa menjawab 403 JSON untuk
     * permintaan tanpa sesi yang sah. Bukti dari HP Alea (1.2.8):
     * halaman 200, aset 200, /api/session 401, /api/auth/check 403 —
     * Muse jelas terjangkau, tetapi uji lama menyatakan gagal.
     * 403 hanya dianggap penolakan bila buktinya mengarah ke
     * WAF/region: body HTML/tantangan, atau teks blocked/region/
     * cloudflare/captcha. 403 JSON aplikasi = endpoint menjawab.
     */
    static boolean api403IsWafBlock(Probe pr) {
        if (pr.code != 403) return false;
        String ct = pr.contentType == null ? ""
                : pr.contentType.toLowerCase(java.util.Locale.ROOT);
        String body = pr.body == null ? ""
                : pr.body.toLowerCase(java.util.Locale.ROOT);
        if (body.contains("cloudflare") || body.contains("captcha")
                || body.contains("attention required")
                || body.contains("not available in your region")
                || body.contains("region") && body.contains("blocked")
                || body.contains("access denied")
                || body.contains("just a moment")) {
            return true;
        }
        if (ct.contains("application/json")) return false;
        String trimmed = body.trim();
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) return false;
        // 403 HTML tanpa penanda JSON aplikasi: perlakukan sebagai
        // blokir perantara/WAF sampai terbukti sebaliknya.
        return ct.contains("text/html") || trimmed.startsWith("<");
    }

    static boolean apiProbeReachable(Probe pr) {
        if (pr.code < 0 || pr.code >= 500) return false;
        if (pr.code == 403) return !api403IsWafBlock(pr);
        return true;
    }

    private static String probeEvidence(Probe pr) {
        String ct = pr.contentType == null || pr.contentType.isEmpty()
                ? "-" : pr.contentType;
        String body = pr.body == null ? "" : pr.body.replaceAll("\\s+", " ").trim();
        if (body.length() > 90) body = body.substring(0, 90) + "…";
        return " [content-type=" + ct
                + (pr.server == null || pr.server.isEmpty()
                        ? "" : ", server=" + pr.server)
                + (body.isEmpty() ? "" : ", body=" + body) + "]";
    }

    private static Probe probeViaProxy(String url, String method,
                                       boolean readBody) {
        Probe pr = new Probe();
        Proxy proxy = new Proxy(Proxy.Type.HTTP,
                new InetSocketAddress("127.0.0.1", XrayConfig.HTTP_PORT));
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection(proxy);
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(12000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestMethod(method);
            conn.setRequestProperty("User-Agent", TEST_UA);
            if ("POST".equals(method)) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.getOutputStream().write("{}".getBytes(StandardCharsets.UTF_8));
            }
            pr.code = conn.getResponseCode();
            pr.contentType = conn.getContentType() == null
                    ? "" : conn.getContentType();
            pr.server = conn.getHeaderField("Server") == null
                    ? "" : conn.getHeaderField("Server");
            if (readBody) {
                java.io.InputStream in = pr.code >= 400
                        ? conn.getErrorStream() : conn.getInputStream();
                if (in != null) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader r = new BufferedReader(
                            new InputStreamReader(in, StandardCharsets.UTF_8))) {
                        char[] buf = new char[8192];
                        int n;
                        while ((n = r.read(buf)) > 0 && sb.length() < 262144) {
                            sb.append(buf, 0, n);
                        }
                    }
                    pr.body = sb.toString();
                }
            }
        } catch (Exception e) {
            String m = e.getMessage();
            pr.error = m == null || m.isEmpty()
                    ? e.getClass().getSimpleName() : m;
        } finally {
            if (conn != null) conn.disconnect();
        }
        return pr;
    }

    private static String probeLabel(Probe pr) {
        return pr.code > 0 ? "HTTP " + pr.code : "error: " + pr.error;
    }

    /**
     * Uji DALAM Muse lewat proxy lokal (1.2.9). Halaman depan
     * muse.ai bisa 200 walau API/websocket ditolak server config
     * gratis — itulah sebab slot menampilkan "Ada masalah" walau
     * status terhubung. Uji endpoint yang benar-benar dipakai
     * aplikasi Muse web: halaman, aset statis, /api/session,
     * /api/auth/check, dan host websocket hatch.metaaivm.com.
     * Tanpa cookie sesi: 401/400 API berarti terjangkau, dan 403
     * JSON aplikasi pada /api/auth/check juga terjangkau (bukti HP
     * Alea 1.2.8). Hanya 403 berbukti WAF/region, 5xx, atau timeout
     * yang berarti ditolak/gagal lewat server ini.
     */
    public static MuseTest testMuseDeepViaProxy() {
        StringBuilder detail = new StringBuilder();
        Probe home = probeViaProxy("https://muse.ai/", "GET", true);
        detail.append("muse.ai/ ").append(probeLabel(home));
        if (home.code < 200 || home.code >= 400) {
            return new MuseTest("halaman Muse " + probeLabel(home),
                    detail.toString());
        }
        // Satu aset statis dari HTML halaman (CDN/aset harus ikut lolos).
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(/_next/static/[^\"']+\\.(?:js|css))")
                .matcher(home.body);
        if (m.find()) {
            Probe asset = probeViaProxy("https://muse.ai" + m.group(1),
                    "GET", false);
            detail.append("; aset ").append(probeLabel(asset));
            if (asset.code < 200 || asset.code >= 400) {
                return new MuseTest("aset Muse " + probeLabel(asset),
                        detail.toString());
            }
        } else {
            detail.append("; aset tidak ditemukan di HTML");
        }
        Probe session = probeViaProxy("https://muse.ai/api/session",
                "GET", true);
        detail.append("; /api/session ").append(probeLabel(session));
        if (session.code == 403) detail.append(probeEvidence(session));
        if (!apiProbeReachable(session)) {
            return new MuseTest("/api/session " + probeLabel(session)
                    + probeEvidence(session), detail.toString());
        }
        Probe auth = probeViaProxy("https://muse.ai/api/auth/check",
                "POST", true);
        detail.append("; /api/auth/check ").append(probeLabel(auth));
        if (auth.code == 403) {
            detail.append(probeEvidence(auth));
            if (!api403IsWafBlock(auth)) {
                detail.append(" (403 auth tanpa sesi = terjangkau)");
            }
        }
        if (!apiProbeReachable(auth)) {
            return new MuseTest("/api/auth/check " + probeLabel(auth)
                    + probeEvidence(auth), detail.toString());
        }
        // Host websocket chat Muse: harus terjangkau lewat tunnel
        // (respons HTTP apa pun selain 5xx = host menjawab).
        Probe ws = probeViaProxy("https://hatch.metaaivm.com/v1/noise",
                "GET", false);
        detail.append("; hatch.metaaivm.com ").append(probeLabel(ws));
        if (ws.code >= 500 || ws.code < 0) {
            return new MuseTest("websocket Muse " + probeLabel(ws),
                    detail.toString());
        }
        return new MuseTest(null, detail.toString());
    }

    public static boolean proxyOverrideSupported() {
        try {
            return WebViewFeature.isFeatureSupported(
                    WebViewFeature.PROXY_OVERRIDE);
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------- IP keluar ----------------

    /** IP keluar + kota/negara LEWAT proxy lokal (bukti tunnel jalan). */
    public static String fetchExitIpViaProxy() {
        Proxy proxy = new Proxy(Proxy.Type.HTTP,
                new InetSocketAddress("127.0.0.1", XrayConfig.HTTP_PORT));
        return fetchExitIp(proxy);
    }

    /** IP keluar jalur biasa (tanpa proxy). */
    public static String fetchExitIpDirect() {
        return fetchExitIp(null);
    }

    private static String fetchExitIp(Proxy proxy) {
        try {
            HttpURLConnection conn = (HttpURLConnection) (proxy == null
                    ? new URL("https://ipapi.co/json/").openConnection()
                    : new URL("https://ipapi.co/json/").openConnection(proxy));
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent", "BukitManager/1.2.4");
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(),
                            StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
            }
            JSONObject o = new JSONObject(sb.toString());
            String ip = o.optString("ip", "").trim();
            String city = o.optString("city", "").trim();
            String country = o.optString("country_name", "").trim();
            if (!ip.isEmpty()) {
                StringBuilder out = new StringBuilder(ip);
                if (!city.isEmpty() || !country.isEmpty()) {
                    out.append(" (");
                    if (!city.isEmpty()) out.append(city);
                    if (!city.isEmpty() && !country.isEmpty()) out.append(", ");
                    out.append(country).append(")");
                }
                return out.toString();
            }
        } catch (Exception ignored) {
        }
        String[] urls = {"https://api.ipify.org",
                "https://checkip.amazonaws.com"};
        for (String url : urls) {
            try {
                HttpURLConnection conn = (HttpURLConnection) (proxy == null
                        ? new URL(url).openConnection()
                        : new URL(url).openConnection(proxy));
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(),
                                StandardCharsets.UTF_8))) {
                    String line = reader.readLine();
                    if (line != null && !line.trim().isEmpty()) {
                        return line.trim();
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }
}
