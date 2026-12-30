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

    /** Instance core per profil (1.3.0): id profil -> controller/port.
     *  Bukit tiap slot proses sendiri, jadi proxy per slot benar-benar
     *  bersamaan (muse-switcher satu proses: proxy berganti saat pindah
     *  akun). Batas wajar agar RAM/baterai tidak habis. */
    public static final int MAX_INSTANCES = 4;
    private static final java.util.Map<String, CoreController> controllers =
            new java.util.HashMap<>();
    private static final java.util.Map<String, Integer> ports =
            new java.util.HashMap<>();
    private static String sharedProfileId = "";
    /** Selama ini service tidak menghidupkan kembali profil lama
     *  sesudah markUnhealthy (1.3.6): pemulihan diambil alih
     *  reshuffle otomatis, revive profil yang sama akan balapan. */
    private static volatile long suppressReviveUntil = 0;

    public static boolean reviveSuppressed() {
        return System.currentTimeMillis() < suppressReviveUntil;
    }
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
        /** Keadaan per profil: id -> {phase,port,exitIp,heartbeatAt,
         *  profileName,lastError,museDiag,latencyMs}. */
        public JSONObject profiles = new JSONObject();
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
            JSONObject profs = o.optJSONObject("profiles");
            if (profs != null) s.profiles = profs;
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
            o.put("profiles", s.profiles == null ? new JSONObject() : s.profiles);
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
        return proxyPortOpen(XrayConfig.HTTP_PORT);
    }

    public static boolean proxyPortOpen(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 800);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Tunnel dianggap aktif bila file keadaan bilang terhubung DAN
     * heartbeat-nya segar (service menulis ulang tiap 10 detik selama
     * core hidup; jendela 90 detik sejak 1.3.5 agar jeda doze/MIUI
     * tidak membuat layar tahan muncul padahal tunnel diaktifkan). JANGAN memeriksa port dengan socket di sini:
     * isActive dipanggil dari thread UI, dan socket di thread UI
     * selalu gagal di Android (NetworkOnMainThreadException) —
     * itulah sebab status dulu selalu "Belum terhubung" dan layar
     * tahan Wajib VPS muncul walau tunnel sebenarnya jalan.
     */
    public static boolean isActive(Context ctx) {
        State s = readState(ctx);
        return s.running && "connected".equals(s.phase)
                && System.currentTimeMillis() - s.heartbeatAt < 90000;
    }

    public static boolean isConnecting(Context ctx) {
        State s = readState(ctx);
        return "connecting".equals(s.phase)
                && System.currentTimeMillis() - s.updatedAt < 120000;
    }

    public static boolean isProfileActive(Context ctx, String profileId) {
        if (profileId == null || profileId.isEmpty()) return isActive(ctx);
        State s = readState(ctx);
        if (profileId.equals(s.profileId) && isActive(ctx)) return true;
        JSONObject e = s.profiles.optJSONObject(profileId);
        return e != null && "connected".equals(e.optString("phase"))
                && System.currentTimeMillis() - e.optLong("heartbeatAt", 0) < 90000;
    }

    public static JSONObject profileState(Context ctx, String profileId) {
        return readState(ctx).profiles.optJSONObject(profileId);
    }

    public static int connectedInstanceCount(Context ctx) {
        State s = readState(ctx);
        int n = 0;
        java.util.Iterator<String> it = s.profiles.keys();
        while (it.hasNext()) {
            JSONObject e = s.profiles.optJSONObject(it.next());
            if (e != null && "connected".equals(e.optString("phase"))
                    && System.currentTimeMillis() - e.optLong("heartbeatAt", 0) < 90000) n++;
        }
        return n;
    }

    /** Port proxy untuk slot ini, 0 = tanpa proxy. Menghormati
     *  penetapan per slot; proxy hanya bila profilnya terbukti aktif. */
    public static int slotProxyPort(Context ctx, int slot) {
        if (slot <= 0) return isActive(ctx) ? XrayConfig.HTTP_PORT : 0;
        String a = Store.slotVpsAssignment(ctx, slot);
        if ("none".equals(a)) return 0;
        if (a.isEmpty()) return isActive(ctx) ? XrayConfig.HTTP_PORT : 0;
        if (!isProfileActive(ctx, a)) return 0;
        State s = readState(ctx);
        if (a.equals(s.profileId) && isActive(ctx)) return XrayConfig.HTTP_PORT;
        JSONObject e = s.profiles.optJSONObject(a);
        return e == null ? 0 : e.optInt("port", 0);
    }

    /**
     * Tunnel memang diharapkan aktif untuk slot ini (1.3.3): fase
     * keadaan terhubung/menghubungkan untuk tunnel bersama atau
     * profil khusus slot itu. Berbeda dari slotProxyPort()>0 yang
     * menuntut heartbeat segar — saat core mati heartbeat menjadi
     * basi dan port terbaca 0, padahal tunnel seharusnya aktif dan
     * ProxyController slot masih menunjuk port mati itu
     * (ERR_PROXY_CONNECTION_FAILED di HP Alea). Penetapan "none"
     * dan Account Proxy manual bukan urusan tunnel VPS.
     */
    public static boolean tunnelExpectedForSlot(Context ctx, int slot) {
        if (!Store.slotAccountProxy(ctx, slot).isEmpty()) return false;
        String a = Store.slotVpsAssignment(ctx, slot);
        if ("none".equals(a)) return false;
        State s = readState(ctx);
        if (a.isEmpty() || a.equals(s.profileId)) {
            return "connected".equals(s.phase)
                    || "connecting".equals(s.phase);
        }
        JSONObject e = s.profiles.optJSONObject(a);
        return e != null && ("connected".equals(e.optString("phase"))
                || "connecting".equals(e.optString("phase")));
    }

    /**
     * Tunnel diharapkan aktif tetapi heartbeat-nya basi/mati:
     * core kemungkinan dibunuh Android atau putus diam-diam.
     * ProxyController tidak boleh dibiarkan menunjuk port mati ini.
     */
    public static boolean tunnelStaleForSlot(Context ctx, int slot) {
        return tunnelExpectedForSlot(ctx, slot)
                && slotProxyPort(ctx, slot) <= 0
                && !isConnecting(ctx);
    }

    /**
     * Error muat utama yang berarti jalur proxy/koneksi gagal
     * (1.3.3): ERR_PROXY_CONNECTION_FAILED dan sejenisnya.
     * Kode WebViewClient: CONNECT=-6, PROXY_AUTHENTICATION=-5,
     * HOST_LOOKUP=-2, IO=-7, TIMEOUT=-8. Deskripsi Chromium
     * (net::ERR_PROXY_...) ikut diperiksa karena kode generiknya
     * bisa sama dengan kegagalan koneksi biasa.
     */
    static boolean isProxyLoadError(int errorCode, String description) {
        String d = description == null ? ""
                : description.toUpperCase(java.util.Locale.ROOT);
        if (d.contains("ERR_PROXY") || d.contains("ERR_TUNNEL")
                || d.contains("ERR_SOCKS")) return true;
        return errorCode == -6 || errorCode == -5;
    }

    /**
     * Domain sumber config + pemeriksaan Turnstile yang WAJIB lewat
     * jalur biasa, tidak lewat proxy tunnel (1.3.6). Jendela
     * pemeriksaan Serendib berjalan di WebView proses utama; proses
     * utama ikut memasang ProxyOverride saat tunnel terhubung,
     * sehingga vpnlk.online diarahkan ke proxy tunnel — bila tunnel
     * mati/lambat, halaman pemeriksaan gagal
     * ERR_PROXY_CONNECTION_FAILED sebelum config baru sempat
     * diambil (screenshot Alea 1.3.5). Aturan bypass ini dipasang di
     * SEMUA ProxyConfig (tunnel bersama, profil per slot, Account
     * Proxy manual), jadi mengambil config tidak pernah bergantung
     * pada tunnel yang sedang diperbaiki.
     */
    static final String[] CONFIG_BYPASS_RULES = {
            "vpnlk.online", "*.vpnlk.online",
            "raw.githubusercontent.com", "*.githubusercontent.com",
            "challenges.cloudflare.com"};

    /** Host ini sumber config/pemeriksaan yang harus bypass proxy? */
    static boolean isConfigSourceHost(String host) {
        if (host == null) return false;
        String h = host.trim().toLowerCase(java.util.Locale.ROOT);
        return h.equals("vpnlk.online") || h.endsWith(".vpnlk.online")
                || h.equals("raw.githubusercontent.com")
                || h.endsWith(".githubusercontent.com")
                || h.equals("challenges.cloudflare.com");
    }

    /** Builder ProxyConfig dengan bypass loopback + sumber config. */
    private static ProxyConfig.Builder proxyBuilder(String rule) {
        ProxyConfig.Builder b = new ProxyConfig.Builder()
                .addProxyRule(rule)
                .addBypassRule("127.0.0.1")
                .addBypassRule("localhost");
        for (String bypass : CONFIG_BYPASS_RULES) {
            b.addBypassRule(bypass);
        }
        return b;
    }

    /**
     * Pemeriksaan IP keluar lewat tunnel gagal padahal status
     * terhubung = tunnel tidak sehat (1.3.6). fetchExitIp sudah
     * mencoba ipapi/ipify/checkip, jadi null berarti jalur tunnel
     * benar-benar tidak menjawab, bukan satu situs IP yang down.
     */
    static boolean exitIpCheckUnhealthy(boolean viaTunnel, String ip) {
        return viaTunnel && (ip == null || ip.trim().isEmpty());
    }

    /**
     * Tandai tunnel bersama tidak sehat (1.3.6): core profil bersama
     * dimatikan agar heartbeat tidak menghidupkan status
     * "Terhubung" lagi, keadaan ditulis error + alasan jujur, proxy
     * slot dicabut lewat broadcast. Pemulihan/reshuffle dipicu
     * pemanggil (MainActivity) sesudah ini.
     */
    public static synchronized void markUnhealthy(Context ctx,
                                                  String reason) {
        suppressReviveUntil = System.currentTimeMillis() + 5 * 60 * 1000L;
        State s = readState(ctx);
        String profileId = s.profileId;
        String profileName = s.profileName;
        if (profileId != null && !profileId.isEmpty()) {
            stopProfileLocked(profileId);
            if (profileId.equals(sharedProfileId)) sharedProfileId = "";
            JSONObject e = s.profiles.optJSONObject(profileId);
            if (e != null) {
                try {
                    e.put("phase", "error");
                    e.put("exitIp", "");
                    e.put("lastError", reason);
                    e.put("heartbeatAt", 0);
                } catch (Exception ignored) {
                }
            }
        }
        s.running = false;
        s.phase = "error";
        s.exitIp = "";
        s.progress = "";
        s.lastError = reason;
        if (profileName != null && !profileName.isEmpty()) {
            s.profileName = profileName;
        }
        writeState(ctx, s);
        applyWebViewProxy(ctx);
    }

    /** Cabut ProxyController proses ini tanpa syarat (1.3.3). */
    public static void clearWebViewProxy(Context ctx, Runnable onDone) {
        Runnable done = onDone == null ? () -> { } : onDone;
        try {
            if (!WebViewFeature.isFeatureSupported(
                    WebViewFeature.PROXY_OVERRIDE)) {
                done.run();
                return;
            }
            ProxyController.getInstance()
                    .clearProxyOverride(MAIN_EXECUTOR, done);
        } catch (Throwable ignored) {
            done.run();
        }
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
        s.profiles = prev.profiles;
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

    /** Hubungkan sebagai tunnel bersama (semua slot ikut). */
    public static synchronized State connect(Context ctx, VpsProfile profile)
            throws Exception {
        return connectInternal(ctx, profile, true);
    }

    /** Hubungkan profil ini sebagai instance sendiri untuk slot yang
     *  menetapkannya (port lokal berbeda, IP sendiri). */
    public static synchronized State connectProfile(Context ctx, VpsProfile profile)
            throws Exception {
        return connectInternal(ctx, profile, false);
    }

    private static synchronized State connectInternal(Context ctx,
            VpsProfile profile, boolean shared) throws Exception {
        if (shared) {
            State connecting = readState(ctx);
            connecting.phase = "connecting";
            connecting.running = false;
            connecting.profileId = profile.id;
            connecting.profileName = profile.name;
            writeState(ctx, connecting);
        }
        try {
            return connectLocked(ctx, profile, shared);
        } catch (Exception e) {
            stopProfileLocked(profile.id);
            if (shared) {
                writeError(ctx, profile.name, e.getMessage());
            } else {
                writeProfileEntry(ctx, profile, "error", 0, "",
                        e.getMessage(), readState(ctx).museDiag, -1);
            }
            throw e;
        }
    }

    private static int allocatePortLocked(String profileId, boolean shared) {
        if (shared) return XrayConfig.HTTP_PORT;
        Integer existing = ports.get(profileId);
        if (existing != null) return existing;
        for (int p = 18100; p < 18100 + MAX_INSTANCES * 2; p += 2) {
            if (!ports.containsValue(p)) return p;
        }
        return 0;
    }

    private static void writeProfileEntry(Context ctx, VpsProfile profile,
            String phase, int port, String exitIp, String error,
            String museDiag, long latencyMs) {
        State s = readState(ctx);
        try {
            JSONObject e = new JSONObject();
            e.put("phase", phase);
            e.put("port", port);
            e.put("exitIp", exitIp == null ? "" : exitIp);
            e.put("profileName", profile.name);
            e.put("lastError", error == null ? "" : error);
            e.put("museDiag", museDiag == null ? "" : museDiag);
            e.put("latencyMs", latencyMs);
            e.put("heartbeatAt", "connected".equals(phase)
                    ? System.currentTimeMillis() : 0);
            s.profiles.put(profile.id, e);
        } catch (Exception ignored) {
        }
        writeState(ctx, s);
    }

    private static State connectLocked(Context ctx, VpsProfile profile,
            boolean shared) throws Exception {
        // Sudah jalan untuk profil ini: pakai lagi.
        CoreController existing = controllers.get(profile.id);
        if (existing != null && existing.getIsRunning()
                && ports.containsKey(profile.id)
                && proxyPortOpen(ports.get(profile.id))) {
            if (shared) sharedProfileId = profile.id;
            State cur = readState(ctx);
            if (shared && !profile.id.equals(cur.profileId)) {
                cur.running = true; cur.phase = "connected";
                cur.profileId = profile.id; cur.profileName = profile.name;
                JSONObject e = cur.profiles.optJSONObject(profile.id);
                cur.exitIp = e == null ? cur.exitIp : e.optString("exitIp", cur.exitIp);
                cur.heartbeatAt = System.currentTimeMillis();
                writeState(ctx, cur);
            }
            return readState(ctx);
        }
        if (!controllers.containsKey(profile.id)
                && controllers.size() >= MAX_INSTANCES) {
            throw new Exception("Batas " + MAX_INSTANCES
                    + " tunnel bersamaan tercapai. Putuskan profil lain "
                    + "dulu di tab VPS.");
        }
        if (shared && !sharedProfileId.isEmpty()
                && !sharedProfileId.equals(profile.id)) {
            stopProfileLocked(sharedProfileId);
        }
        stopProfileLocked(profile.id);
        ensureCoreEnv(ctx);
        int port = allocatePortLocked(profile.id, shared);
        if (port == 0) throw new Exception("Tidak ada port lokal bebas untuk profil ini.");
        String config = XrayConfig.build(profile, port, port + 1);
        CoreController controller = Libv2ray.newCoreController(new CoreCallbackHandler() {
            @Override public long startup() { return 0; }
            @Override public long shutdown() { return 0; }
            @Override public long onEmitStatus(long code, String message) { return 0; }
        });
        try {
            controller.startLoop(config, -1);
        } catch (Throwable t) {
            throw new Exception("Core Xray gagal start: " + rootMessage(t));
        }
        controllers.put(profile.id, controller);
        ports.put(profile.id, port);
        if (shared) sharedProfileId = profile.id;
        boolean open = false;
        for (int i = 0; i < 25 && !open; i++) {
            open = proxyPortOpen(port);
            if (!open) Thread.sleep(200);
        }
        if (!open) {
            throw new Exception("Proxy lokal core tidak terbuka di 127.0.0.1:"
                    + port + ". Coba hubungkan lagi.");
        }
        long t0 = System.currentTimeMillis();
        String exit = fetchExitIpViaProxy(port);
        long latency = System.currentTimeMillis() - t0;
        if (exit != null) {
            MuseTest museTest = testMuseDeepViaProxy(port);
            if (shared) {
                State diagState = readState(ctx);
                diagState.museDiag = museTest.detail;
                writeStateQuiet(ctx, diagState);
            }
            if (museTest.failure != null) {
                writeProfileEntry(ctx, profile, "error", port, exit,
                        museTest.failure, museTest.detail, latency);
                throw new Exception(MUSE_FAIL_PREFIX + "Server "
                        + profile.host + " terhubung (IP keluar " + exit
                        + "), tetapi Muse tidak terjangkau lewat server "
                        + "ini (" + museTest.failure + "). Server config gratis ini "
                        + "kemungkinan ditolak Muse; mencoba config "
                        + "lain lintas negara (Reshuffle otomatis).");
            }
            writeProfileEntry(ctx, profile, "connected", port, exit, "",
                    museTest.detail, latency);
        }
        if (exit == null) {
            throw new Exception("Core jalan, tetapi tes IP keluar lewat "
                    + "server " + profile.host + ":" + profile.port
                    + " gagal. Config mungkin mati/ditolak server; "
                    + "ambil config lain (ping terkecil) lalu coba lagi.");
        }
        suppressReviveUntil = 0;
        State s = readState(ctx);
        if (shared) {
            s.running = true;
            s.phase = "connected";
            s.profileId = profile.id;
            s.profileName = profile.name;
            s.exitIp = exit;
            s.heartbeatAt = System.currentTimeMillis();
            writeState(ctx, s);
        }
        applyWebViewProxy(ctx);
        return readState(ctx);
    }

    /** Putuskan semua tunnel (bersama + per slot). */
    public static synchronized void disconnect(Context ctx) {
        for (String id : new java.util.ArrayList<>(controllers.keySet())) {
            stopProfileLocked(id);
        }
        sharedProfileId = "";
        State s = readState(ctx);
        s.running = false;
        s.phase = "idle";
        s.profiles = new JSONObject();
        writeState(ctx, s);
        applyWebViewProxy(ctx);
    }

    public static synchronized void disconnectProfile(Context ctx, String profileId) {
        stopProfileLocked(profileId);
        State s = readState(ctx);
        s.profiles.remove(profileId);
        if (profileId.equals(s.profileId)) {
            s.running = false; s.phase = "idle"; sharedProfileId = "";
        }
        writeState(ctx, s);
        applyWebViewProxy(ctx);
    }

    private static void stopProfileLocked(String profileId) {
        CoreController c = controllers.remove(profileId);
        ports.remove(profileId);
        if (c != null) {
            try { c.stopLoop(); } catch (Throwable ignored) { }
        }
    }

    public static synchronized boolean coreRunning() {
        for (CoreController c : controllers.values()) {
            try { if (c.getIsRunning()) return true; } catch (Throwable ignored) { }
        }
        return false;
    }

    /** Segarkan heartbeat semua instance hidup; tandai yang mati.
     *  Return jumlah instance yang masih hidup. */
    public static synchronized int heartbeatProfiles(Context ctx) {
        State s = readState(ctx);
        int alive = 0;
        boolean changed = false;
        for (java.util.Map.Entry<String, CoreController> en
                : new java.util.HashMap<>(controllers).entrySet()) {
            boolean ok = false;
            try {
                ok = en.getValue().getIsRunning()
                        && proxyPortOpen(ports.getOrDefault(en.getKey(), 0));
            } catch (Throwable ignored) { }
            JSONObject e = s.profiles.optJSONObject(en.getKey());
            if (ok) {
                alive++;
                if (e != null) {
                    try { e.put("heartbeatAt", System.currentTimeMillis()); }
                    catch (Exception ignored) { }
                }
                if (en.getKey().equals(s.profileId)) {
                    s.heartbeatAt = System.currentTimeMillis();
                    s.running = true; s.phase = "connected";
                }
            } else {
                stopProfileLocked(en.getKey());
                if (e != null) {
                    try {
                        e.put("phase", "error");
                        e.put("lastError", "Tunnel berhenti sendiri (core mati).");
                    } catch (Exception ignored) { }
                }
                if (en.getKey().equals(s.profileId)) {
                    s.running = false; s.phase = "error";
                    s.lastError = "Tunnel berhenti sendiri (core mati). "
                            + "Proxy slot dicabut; hubungkan lagi atau acak config lain.";
                }
                changed = true;
            }
        }
        writeStateQuiet(ctx, s);
        if (changed) writeState(ctx, s);
        return alive;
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
        applyWebViewProxy(ctx, 0, onDone);
    }

    public static void applyWebViewProxy(Context ctx, int slot, Runnable onDone) {
        Runnable done = onDone == null ? () -> { } : onDone;
        try {
            if (!WebViewFeature.isFeatureSupported(
                    WebViewFeature.PROXY_OVERRIDE)) {
                done.run();
                return;
            }
            // Account Proxy manual per slot (1.3.2) didahulukan atas
            // penetapan VPS/tunnel bersama. "direct" = tanpa proxy.
            // Ber-auth/SOCKS5 lewat relay loopback lokal karena
            // ProxyConfig tidak mendukung kredensial.
            if (slot > 0) {
                String manual = Store.slotAccountProxy(ctx, slot);
                AccountProxyRelay.Spec spec =
                        AccountProxyRelay.parse(manual);
                if (spec != null) {
                    if (spec.direct) {
                        ProxyController.getInstance()
                                .clearProxyOverride(MAIN_EXECUTOR, done);
                        return;
                    }
                    String rule;
                    if (spec.hasAuth() || spec.scheme.startsWith("socks")) {
                        int relayPort = AccountProxyRelay
                                .ensureRunning(slot, manual);
                        if (relayPort <= 0) { done.run(); return; }
                        rule = "http://127.0.0.1:" + relayPort;
                    } else {
                        rule = spec.scheme + "://" + spec.host
                                + ":" + spec.port;
                    }
                    ProxyConfig manualConfig = proxyBuilder(rule).build();
                    ProxyController.getInstance().setProxyOverride(
                            manualConfig, MAIN_EXECUTOR, done);
                    return;
                }
            }
            // Proxy HANYA dipasang bila tunnel terbukti aktif
            // (terhubung + heartbeat segar). Keadaan lama/mati tidak
            // boleh menunjuk port mati — itu yang membuat slot putih.
            int proxyPort = slotProxyPort(ctx, slot);
            if (proxyPort > 0) {
                ProxyConfig config = proxyBuilder(
                        "http://127.0.0.1:" + proxyPort).build();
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
        return probeViaProxy(url, method, readBody, XrayConfig.HTTP_PORT);
    }

    private static Probe probeViaProxy(String url, String method,
                                       boolean readBody, int port) {
        Probe pr = new Probe();
        Proxy proxy = new Proxy(Proxy.Type.HTTP,
                new InetSocketAddress("127.0.0.1", port));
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
        return testMuseDeepViaProxy(XrayConfig.HTTP_PORT);
    }

    public static MuseTest testMuseDeepViaProxy(int port) {
        StringBuilder detail = new StringBuilder();
        Probe home = probeViaProxy("https://muse.ai/", "GET", true, port);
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
                    "GET", false, port);
            detail.append("; aset ").append(probeLabel(asset));
            if (asset.code < 200 || asset.code >= 400) {
                return new MuseTest("aset Muse " + probeLabel(asset),
                        detail.toString());
            }
        } else {
            detail.append("; aset tidak ditemukan di HTML");
        }
        Probe session = probeViaProxy("https://muse.ai/api/session",
                "GET", true, port);
        detail.append("; /api/session ").append(probeLabel(session));
        if (session.code == 403) detail.append(probeEvidence(session));
        if (!apiProbeReachable(session)) {
            return new MuseTest("/api/session " + probeLabel(session)
                    + probeEvidence(session), detail.toString());
        }
        Probe auth = probeViaProxy("https://muse.ai/api/auth/check",
                "POST", true, port);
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
                "GET", false, port);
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
        return fetchExitIpViaProxy(XrayConfig.HTTP_PORT);
    }

    public static String fetchExitIpViaProxy(int port) {
        Proxy proxy = new Proxy(Proxy.Type.HTTP,
                new InetSocketAddress("127.0.0.1", port));
        return fetchExitIp(proxy);
    }

    /** IP keluar jalur biasa (tanpa proxy). */
    public static String fetchExitIpDirect() {
        return fetchExitIp(null);
    }

    private static String fetchExitIp(Proxy proxy) {
        // Jalur biasa harus eksplisit NO_PROXY (1.3.6): jangan sampai
        // proxy sistem/tunnel ikut dipakai untuk pemeriksaan langsung.
        Proxy effective = proxy == null ? Proxy.NO_PROXY : proxy;
        try {
            HttpURLConnection conn = (HttpURLConnection)
                    new URL("https://ipapi.co/json/")
                            .openConnection(effective);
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
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(url).openConnection(effective);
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
