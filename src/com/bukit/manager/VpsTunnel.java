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
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, Integer> ports =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile String sharedProfileId = "";
    // 1.3.11 (ANR screenshot Alea 19:11): dulu connect() memegang
    // kunci synchronized kelas selama uji IP keluar + endpoint Muse
    // (puluhan detik), sedangkan thread UI memanggil
    // cleanupDuplicateProfiles() yang synchronized pada kunci yang
    // sama setiap broadcast progres -> UI membeku -> ANR. Sekarang:
    // CONNECT_LOCK hanya menyerialkan percobaan hubungkan antar
    // thread service, CORE_LOCK hanya untuk operasi singkat
    // start/stop core, STATE_LOCK hanya baca/tulis file keadaan.
    // Tidak ada kunci yang dipegang UI selama kerja jaringan.
    private static final java.util.concurrent.locks.ReentrantLock
            CONNECT_LOCK = new java.util.concurrent.locks.ReentrantLock();
    private static final java.util.concurrent.locks.ReentrantLock
            CORE_LOCK = new java.util.concurrent.locks.ReentrantLock();
    private static final Object STATE_LOCK = new Object();
    /** Batas total satu percobaan hubungkan (core+IP+Muse). */
    static final long CONNECT_BUDGET_MS = 45000;
    public static final String CANCEL_PREFIX = "DIBATALKAN: ";
    private static volatile long connectGeneration = 0;
    private static volatile Thread connectingThread = null;
    private static final java.util.Set<HttpURLConnection> activeProbes =
            java.util.Collections.newSetFromMap(
                    new java.util.concurrent.ConcurrentHashMap<>());

    /** Batalkan percobaan hubungkan yang sedang berjalan (1.3.11). */
    public static void requestCancelConnect() {
        connectGeneration++;
        for (HttpURLConnection c : activeProbes) {
            try { c.disconnect(); } catch (Throwable ignored) { }
        }
        Thread t = connectingThread;
        if (t != null) t.interrupt();
    }

    static boolean connectCancelled(long generation) {
        return generation != connectGeneration;
    }

    /** Sisa anggaran ms; <=0 berarti habis. Murni, untuk unit test. */
    static long remainingMs(long deadline, long now) {
        return deadline - now;
    }

    /** Timeout satu langkah: dibatasi sisa anggaran total. */
    static int stepTimeoutMs(long deadline, long now, int capMs) {
        long rem = remainingMs(deadline, now);
        if (rem <= 0) return 0;
        return (int) Math.min(capMs, Math.max(1000, rem));
    }
    /** Selama ini service tidak menghidupkan kembali profil lama
     *  sesudah markUnhealthy (1.3.6): pemulihan diambil alih
     *  reshuffle otomatis, revive profil yang sama akan balapan. */
    private static volatile long suppressReviveUntil = 0;

    public static boolean reviveSuppressed() {
        return System.currentTimeMillis() < suppressReviveUntil;
    }
    private static volatile boolean coreEnvReady = false;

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
        synchronized (STATE_LOCK) { return readStateLocked(ctx); }
    }

    private static State readStateLocked(Context ctx) {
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
        synchronized (STATE_LOCK) { writeStateLocked(ctx, s, broadcast); }
    }

    private static void writeStateLocked(Context ctx, State s,
                                         boolean broadcast) {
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
     * Keadaan sehat satu entri tunnel (1.3.9): fase terhubung,
     * heartbeat segar (<90 detik; service menulis ulang tiap 10
     * detik selama core hidup, jendela lebar agar jeda doze/MIUI
     * tidak membuat layar tahan muncul padahal tunnel diaktifkan),
     * DAN IP keluar sudah terverifikasi lewat tunnel. Definisi ini
     * dipakai sama oleh kartu status, layar tahan Wajib VPS, dan
     * penjaga reshuffle, supaya ketiganya tidak bertabrakan lagi
     * (screenshot Alea: profil AKTIF Terhubung IP Mumbai, tetapi
     * layar tahan tetap muncul dan profil duplikat error memicu
     * pengacakan). JANGAN memeriksa port dengan socket di sini:
     * dipanggil dari thread UI, socket di thread UI selalu gagal.
     */
    static boolean isHealthyEntry(String phase, long heartbeatAt,
                                  String exitIp, long now) {
        return "connected".equals(phase)
                && heartbeatAt > 0 && now - heartbeatAt < 90000
                && exitIp != null && !exitIp.trim().isEmpty();
    }

    private static boolean entryHealthy(JSONObject e, long now) {
        return e != null && isHealthyEntry(e.optString("phase"),
                e.optLong("heartbeatAt", 0), e.optString("exitIp"), now);
    }

    private static boolean sharedHealthy(State s, long now) {
        if (!s.running) return false;
        String ip = s.exitIp;
        if (ip == null || ip.trim().isEmpty()) {
            JSONObject e = s.profiles.optJSONObject(s.profileId);
            ip = e == null ? "" : e.optString("exitIp");
        }
        return isHealthyEntry(s.phase, s.heartbeatAt, ip, now);
    }

    /** Tunnel bersama aktif sehat (kartu status + layar tahan). */
    public static boolean isActive(Context ctx) {
        return sharedHealthy(readState(ctx), System.currentTimeMillis());
    }

    public static boolean isConnecting(Context ctx) {
        State s = readState(ctx);
        return "connecting".equals(s.phase)
                && System.currentTimeMillis() - s.updatedAt < 120000;
    }

    /** Profil ini terhubung sehat (instance sendiri atau bersama). */
    public static boolean isProfileActive(Context ctx, String profileId) {
        if (profileId == null || profileId.isEmpty()) return isActive(ctx);
        State s = readState(ctx);
        long now = System.currentTimeMillis();
        if (profileId.equals(s.profileId) && sharedHealthy(s, now)) {
            return true;
        }
        return entryHealthy(s.profiles.optJSONObject(profileId), now);
    }

    /** Ada profil mana pun yang terhubung sehat saat ini? */
    public static boolean hasHealthyProfile(Context ctx) {
        return healthyProfileId(ctx, null) != null;
    }

    /** Profil AKTIF (pilihan user) terhubung sehat? */
    public static boolean hasActiveHealthyProfile(Context ctx) {
        try {
            String activeId = VpsProfile.load(ctx).activeId;
            return activeId != null && !activeId.isEmpty()
                    && isProfileActive(ctx, activeId);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Id profil sehat pertama (tunnel bersama didahulukan), selain
     * excludeId; null bila tidak ada. Dipakai menghentikan
     * reshuffle/status error profil lama begitu ada yang sehat.
     */
    public static String healthyProfileId(Context ctx, String excludeId) {
        State s = readState(ctx);
        long now = System.currentTimeMillis();
        if (sharedHealthy(s, now) && s.profileId != null
                && !s.profileId.isEmpty()
                && !s.profileId.equals(excludeId)) {
            return s.profileId;
        }
        java.util.Iterator<String> it = s.profiles.keys();
        while (it.hasNext()) {
            String id = it.next();
            if (id.equals(excludeId)) continue;
            if (entryHealthy(s.profiles.optJSONObject(id), now)) return id;
        }
        return null;
    }

    private static int entryPort(State s, String profileId) {
        JSONObject e = s.profiles.optJSONObject(profileId);
        int port = e == null ? 0 : e.optInt("port", 0);
        return port > 0 ? port : XrayConfig.HTTP_PORT;
    }

    /** Port proxy tunnel bersama sehat (instance sendiri bisa beda). */
    private static int sharedHealthyPort(State s, long now) {
        return sharedHealthy(s, now) ? entryPort(s, s.profileId) : 0;
    }

    /**
     * Slot ini sudah punya jalur tunnel sehat? Menghormati
     * penetapan per slot; penetapan duplikat server sama dengan
     * tunnel bersama yang sehat juga sehat (sebelum pembersihan
     * duplikat sempat jalan), dan penetapan basi yang profilnya
     * sudah hilang kembali ikut tunnel bersama/profil aktif.
     */
    public static boolean isHealthyForSlot(Context ctx, int slot) {
        String a = Store.slotVpsAssignment(ctx, slot);
        if ("none".equals(a)) return true;
        if (a.isEmpty()) {
            return isActive(ctx) || hasActiveHealthyProfile(ctx);
        }
        if (isProfileActive(ctx, a)) return true;
        State s = readState(ctx);
        if (!sharedHealthy(s, System.currentTimeMillis())) {
            return hasActiveHealthyProfile(ctx)
                    && a.equals(VpsProfile.load(ctx).activeId);
        }
        try {
            VpsProfile.StoreData data = VpsProfile.load(ctx);
            VpsProfile assigned = null;
            VpsProfile shared = null;
            for (VpsProfile pr : data.profiles) {
                if (pr.id.equals(a)) assigned = pr;
                if (pr.id.equals(s.profileId)) shared = pr;
            }
            if (assigned == null) return true; // penetapan basi
            return shared != null && assigned.sameServer(shared);
        } catch (Exception e) {
            return false;
        }
    }

    public static JSONObject profileState(Context ctx, String profileId) {
        return readState(ctx).profiles.optJSONObject(profileId);
    }

    public static int connectedInstanceCount(Context ctx) {
        State s = readState(ctx);
        long now = System.currentTimeMillis();
        int n = 0;
        java.util.Iterator<String> it = s.profiles.keys();
        while (it.hasNext()) {
            if (entryHealthy(s.profiles.optJSONObject(it.next()), now)) n++;
        }
        return n;
    }

    /** Port proxy untuk slot ini, 0 = tanpa proxy. Proxy hanya
     *  dipasang ke tunnel yang terbukti sehat. */
    public static int slotProxyPort(Context ctx, int slot) {
        State s = readState(ctx);
        long now = System.currentTimeMillis();
        int sharedPort = sharedHealthyPort(s, now);
        if (slot <= 0) return sharedPort;
        String a = Store.slotVpsAssignment(ctx, slot);
        if ("none".equals(a)) return 0;
        if (a.isEmpty()) {
            if (sharedPort > 0) return sharedPort;
            // Profil aktif sehat sebagai instance sendiri: slot
            // bersama memakainya, selaras kartu status/layar tahan.
            try {
                String activeId = VpsProfile.load(ctx).activeId;
                if (activeId != null && !activeId.isEmpty()
                        && entryHealthy(
                                s.profiles.optJSONObject(activeId), now)) {
                    return entryPort(s, activeId);
                }
            } catch (Exception ignored) {
            }
            return 0;
        }
        if (isProfileActive(ctx, a)) return entryPort(s, a);
        // Penetapan duplikat/basi: pakai tunnel bersama sehat
        // server yang sama, jangan arahkan ke port error duplikat.
        if (sharedPort > 0 && isHealthyForSlot(ctx, slot)) return sharedPort;
        return 0;
    }

    /**
     * Port mati fail-closed (1.3.15): slot yang butuh tunnel tetapi
     * tunnelnya belum sehat diarahkan ke port loopback ini yang
     * tidak ada pendengarnya, BUKAN dicabut proxynya. Mencabut
     * proxy = WebView jatuh ke koneksi langsung dan IP asli
     * bocor; port mati = halaman/subresource/websocket gagal
     * tertahan sampai tunnel sehat lagi.
     */
    public static final int BLOCK_PORT = 18099;

    /** Slot ini fail-closed (ikut bersama/profil khusus/video bersih)? */
    public static boolean failClosedForSlot(Context ctx, int slot) {
        return slot > 0 && FailClosed.requiresTunnel(
                Store.slotVpsAssignment(ctx, slot));
    }

    /** Tunnel slot ini sehat terbukti (port proxy + IP terverifikasi)? */
    public static boolean tunnelHealthyForSlot(Context ctx, int slot) {
        return slotProxyPort(ctx, slot) > 0;
    }

    /** Slot ini harus ditahan sekarang (fail-closed, belum sehat)? */
    public static boolean slotBlocked(Context ctx, int slot) {
        return slot > 0 && FailClosed.blocks(
                Store.slotVpsAssignment(ctx, slot),
                tunnelHealthyForSlot(ctx, slot));
    }

    /** Info tunnel slot untuk pill IP + dialog status (1.3.15). */
    public static final class SlotTunnelInfo {
        public String assignment = "";
        public boolean healthy = false;
        public int port = 0;
        public String exitIp = "";
        public String profileName = "";
        public String phase = "idle";
        public String lastError = "";
        public String progress = "";
    }

    public static SlotTunnelInfo slotTunnelInfo(Context ctx, int slot) {
        SlotTunnelInfo info = new SlotTunnelInfo();
        info.assignment = Store.slotVpsAssignment(ctx, slot);
        info.port = slotProxyPort(ctx, slot);
        info.healthy = info.port > 0;
        State s = readState(ctx);
        long now = System.currentTimeMillis();
        info.phase = s.phase;
        info.lastError = s.lastError;
        info.progress = s.progress;
        // IP/nama dari entri sehat yang portnya sama dengan yang
        // benar-benar dipakai halaman slot ini (jalur yang sama),
        // bukan sekadar IP tunnel bersama di file keadaan.
        if (info.healthy) {
            java.util.Iterator<String> it = s.profiles.keys();
            while (it.hasNext()) {
                String id = it.next();
                JSONObject e = s.profiles.optJSONObject(id);
                if (e != null && entryHealthy(e, now)
                        && entryPort(s, id) == info.port) {
                    info.exitIp = e.optString("exitIp");
                    info.profileName = e.optString("profileName");
                    info.phase = "connected";
                    break;
                }
            }
            if (info.exitIp.isEmpty() && sharedHealthy(s, now)) {
                info.exitIp = s.exitIp;
                info.profileName = s.profileName;
                info.phase = "connected";
            }
        }
        if (!info.assignment.isEmpty()
                && !"none".equals(info.assignment)) {
            JSONObject e = s.profiles.optJSONObject(info.assignment);
            if (e != null) {
                if (info.profileName.isEmpty()) {
                    info.profileName = e.optString("profileName");
                }
                if (!info.healthy) {
                    info.phase = e.optString("phase", info.phase);
                    String err = e.optString("lastError");
                    if (!err.isEmpty()) info.lastError = err;
                }
            }
        }
        if (info.profileName.isEmpty()) info.profileName = s.profileName;
        return info;
    }

    /**
     * Tunnel memang diharapkan aktif untuk slot ini (1.3.3): fase
     * keadaan terhubung/menghubungkan untuk tunnel bersama atau
     * profil khusus slot itu. Penetapan "none" dan Account Proxy
     * manual bukan urusan tunnel VPS.
     */
    public static boolean tunnelExpectedForSlot(Context ctx, int slot) {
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
     * Tunnel diharapkan aktif tetapi tidak sehat (heartbeat basi,
     * IP belum terverifikasi, atau core mati). Bila slot sudah
     * punya jalur sehat (termasuk tunnel bersama server sama),
     * ini BUKAN basi dan tidak boleh memicu reshuffle lagi.
     */
    public static boolean tunnelStaleForSlot(Context ctx, int slot) {
        return tunnelExpectedForSlot(ctx, slot)
                && !isHealthyForSlot(ctx, slot)
                && slotProxyPort(ctx, slot) <= 0
                && !isConnecting(ctx);
    }

    /**
     * Jadikan profil sehat yang ada sebagai tunnel bersama di file
     * keadaan (1.3.9), bila tunnel bersama sedang tidak sehat dan
     * tidak sedang menghubungkan profil lain. Dengan begitu kartu
     * status, layar tahan, dan proxy slot membaca keadaan yang
     * sama. Mengembalikan true bila ada profil sehat.
     */
    public static boolean promoteHealthyProfile(Context ctx) {
        State s = readState(ctx);
        long now = System.currentTimeMillis();
        if (sharedHealthy(s, now)) return true;
        if ("connecting".equals(s.phase)
                && now - s.updatedAt < 120000) {
            return hasHealthyProfile(ctx);
        }
        String healthyId = healthyProfileId(ctx, null);
        if (healthyId == null) return false;
        JSONObject e = s.profiles.optJSONObject(healthyId);
        if (e == null) return false;
        s.running = true;
        s.phase = "connected";
        s.profileId = healthyId;
        s.profileName = e.optString("profileName", s.profileName);
        s.exitIp = e.optString("exitIp");
        s.heartbeatAt = e.optLong("heartbeatAt", now);
        s.progress = "";
        s.lastError = "";
        writeState(ctx, s);
        try {
            VpsProfile.StoreData data = VpsProfile.load(ctx);
            if (!healthyId.equals(data.activeId)) {
                data.activeId = healthyId;
                VpsProfile.save(ctx, data);
            }
        } catch (Exception ignored) {
        }
        applyWebViewProxy(ctx);
        return true;
    }

    /**
     * Pembersihan duplikat profil server sama (1.3.9), idempoten:
     * aman dipanggil dari dashboard, slot (sebelum layar tahan),
     * dan service. Profil aktif/sehat dipertahankan, penetapan
     * slot diarahkan ke profil itu, entri keadaan duplikat error
     * dibuang, dan instance duplikat di proses ini dimatikan.
     */
    /**
     * Versi asinkron untuk thread UI (1.3.11): dekripsi profil +
     * baca/tulis file tidak boleh memblokir UI, apalagi mengantre
     * di belakang percobaan hubungkan. Bila bukan thread utama,
     * langsung jalan sinkron seperti biasa.
     */
    public static void cleanupDuplicateProfilesAsync(final Context ctx) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            final Context app = ctx.getApplicationContext();
            new Thread(() -> cleanupDuplicateProfiles(app),
                    "bukit-cleanup-profiles").start();
        } else {
            cleanupDuplicateProfiles(ctx);
        }
    }

    public static void cleanupDuplicateProfiles(Context ctx) {
        try {
            VpsProfile.StoreData data = VpsProfile.load(ctx);
            State s = readState(ctx);
            long now = System.currentTimeMillis();
            java.util.Map<String, Integer> score =
                    new java.util.HashMap<>();
            for (VpsProfile pr : data.profiles) {
                int sc = 0;
                JSONObject e = s.profiles.optJSONObject(pr.id);
                if (entryHealthy(e, now)) sc += 100;
                if (pr.id.equals(s.profileId)
                        && sharedHealthy(s, now)) sc += 50;
                if (pr.id.equals(data.activeId)) sc += 40;
                if (e != null && "connected".equals(
                        e.optString("phase"))) sc += 10;
                if (e != null && "error".equals(
                        e.optString("phase"))) sc -= 20;
                score.put(pr.id, sc);
            }
            java.util.Map<String, String> removed =
                    VpsProfile.dedupeByServer(data, score);
            java.util.Set<String> validIds = new java.util.HashSet<>();
            for (VpsProfile pr : data.profiles) validIds.add(pr.id);
            Store.remapVpsAssignments(ctx, removed, validIds);
            if (removed.isEmpty()) {
                promoteHealthyProfile(ctx);
                return;
            }
            VpsProfile.save(ctx, data);
            for (String removedId : removed.keySet()) {
                stopProfileLocked(removedId);
                s.profiles.remove(removedId);
            }
            String mappedShared = removed.get(s.profileId);
            if (mappedShared != null) {
                s.profileId = mappedShared;
                for (VpsProfile pr : data.profiles) {
                    if (pr.id.equals(mappedShared)) {
                        s.profileName = pr.name;
                    }
                }
                JSONObject e = s.profiles.optJSONObject(mappedShared);
                if (entryHealthy(e, now)) {
                    s.running = true;
                    s.phase = "connected";
                    s.exitIp = e.optString("exitIp");
                    s.heartbeatAt = e.optLong("heartbeatAt", now);
                    s.lastError = "";
                    s.progress = "";
                }
            }
            writeState(ctx, s);
            promoteHealthyProfile(ctx);
            applyWebViewProxy(ctx);
        } catch (Exception ignored) {
            // Pembersihan gagal tidak boleh menghalangi slot/dashboard.
        }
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
                || d.contains("ERR_SOCKS")
                // 1.3.13: relay ke proxy manual loopback mati /
                // tunnel putus di tengah menjawab kosong
                // (screenshot Alea: ERR_EMPTY_RESPONSE muse.ai).
                || d.contains("ERR_EMPTY_RESPONSE")) return true;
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
        return proxyBuilder(rule, false);
    }

    /**
     * strict=true untuk proses slot fail-closed (1.3.15): domain
     * sumber config TIDAK di-bypass di slot, semua lalu lintas
     * halaman lewat tunnel atau tertahan port mati. Bypass itu
     * hanya untuk proses dashboard (jendela pemeriksaan config
     * Serendib memang harus lewat jalur biasa, 1.3.6).
     */
    private static ProxyConfig.Builder proxyBuilder(String rule,
                                                    boolean strict) {
        ProxyConfig.Builder b = new ProxyConfig.Builder()
                .addProxyRule(rule)
                .addBypassRule("127.0.0.1")
                .addBypassRule("localhost");
        if (!strict) {
            for (String bypass : CONFIG_BYPASS_RULES) {
                b.addBypassRule(bypass);
            }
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
    /**
     * Mengembalikan true bila tunnel bersama benar-benar ditandai
     * tidak sehat (pemanggil boleh reshuffle). Bila profil lain
     * sudah terhubung sehat, profil itu dipromosikan dan false
     * dikembalikan: status error profil lama tidak boleh memicu
     * pengacakan lagi (1.3.9).
     */
    public static boolean markUnhealthy(Context ctx,
                                                  String reason) {
        State before = readState(ctx);
        if (healthyProfileId(ctx, before.profileId) != null) {
            // Matikan hanya instance bersama yang tidak sehat,
            // lalu pakai profil sehat yang sudah ada.
            if (before.profileId != null
                    && !before.profileId.isEmpty()) {
                stopProfileLocked(before.profileId);
                if (before.profileId.equals(sharedProfileId)) {
                    sharedProfileId = "";
                }
                JSONObject e = before.profiles.optJSONObject(
                        before.profileId);
                if (e != null) {
                    try {
                        e.put("phase", "error");
                        e.put("exitIp", "");
                        e.put("lastError", reason);
                        e.put("heartbeatAt", 0);
                    } catch (Exception ignored) {
                    }
                }
                before.running = false;
                before.phase = "error";
                before.exitIp = "";
                before.heartbeatAt = 0;
                writeStateQuiet(ctx, before);
            }
            promoteHealthyProfile(ctx);
            return false;
        }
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
        return true;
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

    /**
     * Pasang proxy port mati di proses ini (fail-closed 1.3.15):
     * semua lalu lintas WebView gagal tertahan, tidak ada yang
     * jatuh ke koneksi langsung selama tunnel belum sehat.
     * Dipakai slot sebelum reshuffle/pemulihan, menggantikan
     * pencabutan proxy yang dulu membuka jalur langsung.
     */
    public static void blockWebViewProxy(Context ctx, Runnable onDone) {
        Runnable done = onDone == null ? () -> { } : onDone;
        try {
            if (!WebViewFeature.isFeatureSupported(
                    WebViewFeature.PROXY_OVERRIDE)) {
                done.run();
                return;
            }
            ProxyConfig config = proxyBuilder(
                    "http://127.0.0.1:" + BLOCK_PORT, true).build();
            ProxyController.getInstance().setProxyOverride(
                    config, MAIN_EXECUTOR, done);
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
        // Error profil lama tidak menimpa tunnel yang sudah sehat
        // (1.3.9): promosikan profil sehat dan berhenti di sini.
        if (promoteHealthyProfile(ctx)) return;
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

    private static void ensureCoreEnv(Context ctx) {
        if (coreEnvReady) return;
        CORE_LOCK.lock();
        try {
            if (coreEnvReady) return;
            File dir = new File(ctx.getFilesDir(), "xray");
            if (!dir.exists()) dir.mkdirs();
            Libv2ray.initCoreEnv(dir.getAbsolutePath(), "");
            coreEnvReady = true;
        } finally { CORE_LOCK.unlock(); }
    }

    public static String coreVersion() {
        try {
            return Libv2ray.checkVersionX();
        } catch (Throwable t) {
            return "";
        }
    }

    /** Hubungkan sebagai tunnel bersama (semua slot ikut). */
    public static State connect(Context ctx, VpsProfile profile)
            throws Exception {
        CONNECT_LOCK.lock();
        try { return connectInternal(ctx, profile, true); }
        finally { CONNECT_LOCK.unlock(); }
    }

    /** Hubungkan profil ini sebagai instance sendiri untuk slot yang
     *  menetapkannya (port lokal berbeda, IP sendiri). */
    public static State connectProfile(Context ctx, VpsProfile profile)
            throws Exception {
        CONNECT_LOCK.lock();
        try { return connectInternal(ctx, profile, false); }
        finally { CONNECT_LOCK.unlock(); }
    }

    private static State connectInternal(Context ctx,
            VpsProfile profile, boolean shared) throws Exception {
        final long generation = connectGeneration;
        final long deadline = System.currentTimeMillis()
                + CONNECT_BUDGET_MS;
        connectingThread = Thread.currentThread();
        if (shared) {
            State connecting = readState(ctx);
            connecting.phase = "connecting";
            connecting.running = false;
            connecting.profileId = profile.id;
            connecting.profileName = profile.name;
            writeState(ctx, connecting);
        }
        try {
            return connectLocked(ctx, profile, shared, generation,
                    deadline);
        } catch (Exception e) {
            stopProfileLocked(profile.id);
            boolean cancelled = connectCancelled(generation)
                    || (e.getMessage() != null
                            && e.getMessage().startsWith(CANCEL_PREFIX));
            if (cancelled) {
                // Batal oleh user: keadaan idle jujur, bukan error,
                // dan rantai reshuffle tidak dilanjutkan service.
                if (shared) {
                    State idle = readState(ctx);
                    idle.running = false;
                    idle.phase = "idle";
                    idle.progress = "";
                    idle.lastError = "";
                    writeState(ctx, idle);
                    applyWebViewProxy(ctx);
                }
                throw new Exception(CANCEL_PREFIX
                        + "Menghubungkan dibatalkan.");
            }
            if (shared) {
                writeError(ctx, profile.name, e.getMessage());
            } else {
                writeProfileEntry(ctx, profile, "error", 0, "",
                        e.getMessage(), readState(ctx).museDiag, -1);
            }
            throw e;
        } finally {
            if (connectingThread == Thread.currentThread()) {
                connectingThread = null;
            }
            // Interrupt dari tombol Batalkan tidak boleh bocor ke
            // percobaan berikutnya di thread service yang sama.
            Thread.interrupted();
        }
    }

    private static void checkConnectAlive(long generation, long deadline)
            throws Exception {
        if (connectCancelled(generation)) {
            throw new Exception(CANCEL_PREFIX
                    + "Menghubungkan dibatalkan.");
        }
        if (remainingMs(deadline, System.currentTimeMillis()) <= 0) {
            throw new Exception("Menghubungkan melewati batas "
                    + (CONNECT_BUDGET_MS / 1000) + " detik; server "
                    + "terlalu lambat. Mencoba config lain.");
        }
    }

    private static void connectProgress(Context ctx, VpsProfile profile,
                                        boolean shared, String stage) {
        if (!shared) return;
        writeProgress(ctx, profile.name,
                profile.name + " \u2014 " + stage + "\u2026");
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
            boolean shared, long generation, long deadline)
            throws Exception {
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
        checkConnectAlive(generation, deadline);
        connectProgress(ctx, profile, shared, "menyalakan core Xray");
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
            String msg = rootMessage(t);
            // Config ditolak core (mis. allowInsecure config lama):
            // tandai dilewati agar reshuffle lanjut ke config
            // berikutnya, bukan berhenti gagal start berulang.
            if (msg != null && (msg.contains("config error")
                    || msg.contains("allowInsecure"))) {
                throw new Exception(XrayConfig.CONFIG_SKIP_PREFIX
                        + "Core Xray menolak config ini: " + msg
                        + " Config dilewati, reshuffle ke config "
                        + "berikutnya.");
            }
            throw new Exception("Core Xray gagal start: " + msg);
        }
        controllers.put(profile.id, controller);
        ports.put(profile.id, port);
        if (shared) sharedProfileId = profile.id;
        boolean open = false;
        for (int i = 0; i < 25 && !open; i++) {
            checkConnectAlive(generation, deadline);
            open = proxyPortOpen(port);
            if (!open) Thread.sleep(200);
        }
        if (!open) {
            throw new Exception("Proxy lokal core tidak terbuka di 127.0.0.1:"
                    + port + ". Coba hubungkan lagi.");
        }
        checkConnectAlive(generation, deadline);
        connectProgress(ctx, profile, shared, "menguji IP keluar");
        long t0 = System.currentTimeMillis();
        String exit = fetchExitIpViaProxy(port, deadline);
        long latency = System.currentTimeMillis() - t0;
        checkConnectAlive(generation, deadline);
        if (exit != null) {
            connectProgress(ctx, profile, shared,
                    "menguji Muse (halaman, aset, API, websocket)");
            MuseTest museTest = testMuseDeepViaProxy(port, deadline,
                    generation);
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
    public static void disconnect(Context ctx) {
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

    public static void disconnectProfile(Context ctx, String profileId) {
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
        CoreController c;
        CORE_LOCK.lock();
        try {
            c = controllers.remove(profileId);
            ports.remove(profileId);
        } finally { CORE_LOCK.unlock(); }
        if (c != null) {
            try { c.stopLoop(); } catch (Throwable ignored) { }
        }
    }

    public static boolean coreRunning() {
        for (CoreController c : controllers.values()) {
            try { if (c.getIsRunning()) return true; } catch (Throwable ignored) { }
        }
        return false;
    }

    /** Segarkan heartbeat semua instance hidup; tandai yang mati.
     *  Return jumlah instance yang masih hidup. */
    public static int heartbeatProfiles(Context ctx) {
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
            if (e != null && "error".equals(e.optString("phase"))) {
                // Instance sisa profil error/duplikat: matikan, jangan
                // hitung hidup (menghalangi revive/reshuffle sehat).
                ok = false;
            }
            if (ok) {
                alive++;
                if (e != null) {
                    try { e.put("heartbeatAt", System.currentTimeMillis()); }
                    catch (Exception ignored) { }
                }
                if (en.getKey().equals(s.profileId)
                        && e != null && "connected".equals(
                                e.optString("phase"))
                        && !e.optString("exitIp").trim().isEmpty()) {
                    s.heartbeatAt = System.currentTimeMillis();
                    s.running = true; s.phase = "connected";
                    if (s.exitIp == null || s.exitIp.trim().isEmpty()) {
                        s.exitIp = e.optString("exitIp");
                    }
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
            // Semua jalur koneksi hanya lewat tab VPS/tunnel
            // (1.3.13): Account Proxy manual per slot dihapus
            // total dari tampilan dan yang tersimpan dibersihkan
            // migrasi, jadi tidak ada lagi proxy loopback mati
            // (socks5://127.0.0.1:10808) yang membuat slot
            // ERR_EMPTY_RESPONSE. Proxy HANYA dipasang bila
            // tunnel terbukti aktif (terhubung + heartbeat
            // segar); keadaan lama/mati tidak boleh menunjuk
            // port mati — itu yang membuat slot putih.
            int proxyPort = slotProxyPort(ctx, slot);
            if (proxyPort > 0) {
                ProxyConfig config = proxyBuilder(
                        "http://127.0.0.1:" + proxyPort, slot > 0).build();
                ProxyController.getInstance().setProxyOverride(
                        config, MAIN_EXECUTOR, done);
            } else if (slotBlocked(ctx, slot)) {
                // Fail-closed (1.3.15): slot ikut tunnel bersama /
                // profil khusus / video bersih yang tunnelnya
                // belum sehat TIDAK dicabut proxynya (itu membuka
                // koneksi langsung + IP asli bocor), melainkan
                // diarahkan ke port mati sampai tunnel sehat.
                // Proses dashboard (slot 0) dan slot Tanpa tunnel
                // tetap dicabut seperti sebelumnya.
                ProxyConfig config = proxyBuilder(
                        "http://127.0.0.1:" + BLOCK_PORT, true).build();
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
        return probeViaProxy(url, method, readBody, port,
                System.currentTimeMillis() + 20000, -1);
    }

    private static Probe probeViaProxy(String url, String method,
                                       boolean readBody, int port,
                                       long deadline, long generation) {
        Probe pr = new Probe();
        if (generation >= 0 && connectCancelled(generation)) {
            pr.error = "dibatalkan";
            return pr;
        }
        Proxy proxy = new Proxy(Proxy.Type.HTTP,
                new InetSocketAddress("127.0.0.1", port));
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection(proxy);
            activeProbes.add(conn);
            long now = System.currentTimeMillis();
            conn.setConnectTimeout(stepTimeoutMs(deadline, now, 6000));
            conn.setReadTimeout(stepTimeoutMs(deadline, now, 8000));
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
            if (conn != null) {
                activeProbes.remove(conn);
                conn.disconnect();
            }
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
        return testMuseDeepViaProxy(port,
                System.currentTimeMillis() + 40000, -1);
    }

    public static MuseTest testMuseDeepViaProxy(int port, long deadline,
                                                long generation) {
        StringBuilder detail = new StringBuilder();
        Probe home = probeViaProxy("https://muse.ai/", "GET", true, port,
                deadline, generation);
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
                    "GET", false, port, deadline, generation);
            detail.append("; aset ").append(probeLabel(asset));
            if (asset.code < 200 || asset.code >= 400) {
                return new MuseTest("aset Muse " + probeLabel(asset),
                        detail.toString());
            }
        } else {
            detail.append("; aset tidak ditemukan di HTML");
        }
        Probe session = probeViaProxy("https://muse.ai/api/session",
                "GET", true, port, deadline, generation);
        detail.append("; /api/session ").append(probeLabel(session));
        if (session.code == 403) detail.append(probeEvidence(session));
        if (!apiProbeReachable(session)) {
            return new MuseTest("/api/session " + probeLabel(session)
                    + probeEvidence(session), detail.toString());
        }
        Probe auth = probeViaProxy("https://muse.ai/api/auth/check",
                "POST", true, port, deadline, generation);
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
                "GET", false, port, deadline, generation);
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
        return fetchExitIpViaProxy(port,
                System.currentTimeMillis() + 30000);
    }

    public static String fetchExitIpViaProxy(int port, long deadline) {
        Proxy proxy = new Proxy(Proxy.Type.HTTP,
                new InetSocketAddress("127.0.0.1", port));
        return fetchExitIp(proxy, deadline);
    }

    /** IP keluar jalur biasa (tanpa proxy). */
    public static String fetchExitIpDirect() {
        return fetchExitIp(null, System.currentTimeMillis() + 30000);
    }

    private static String fetchExitIp(Proxy proxy, long deadline) {
        // Jalur biasa harus eksplisit NO_PROXY (1.3.6): jangan sampai
        // proxy sistem/tunnel ikut dipakai untuk pemeriksaan langsung.
        Proxy effective = proxy == null ? Proxy.NO_PROXY : proxy;
        try {
            HttpURLConnection conn = (HttpURLConnection)
                    new URL("https://ipapi.co/json/")
                            .openConnection(effective);
            conn.setConnectTimeout(stepTimeoutMs(deadline,
                    System.currentTimeMillis(), 6000));
            conn.setReadTimeout(stepTimeoutMs(deadline,
                    System.currentTimeMillis(), 6000));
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
            if (remainingMs(deadline, System.currentTimeMillis()) <= 0) {
                return null;
            }
            try {
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(url).openConnection(effective);
                conn.setConnectTimeout(stepTimeoutMs(deadline,
                        System.currentTimeMillis(), 6000));
                conn.setReadTimeout(stepTimeoutMs(deadline,
                        System.currentTimeMillis(), 6000));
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
