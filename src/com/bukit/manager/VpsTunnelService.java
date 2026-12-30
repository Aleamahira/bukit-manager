package com.bukit.manager;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Service foreground proses utama yang menjaga core Xray tetap hidup
 * selama tunnel VPS terhubung, walau dashboard ditutup. Aksi:
 * CONNECT (extra profile_id), DISCONNECT. Hasil dilaporkan lewat
 * broadcast VpsTunnel.ACTION_TUNNEL_STATE + file keadaan bersama.
 */
public class VpsTunnelService extends Service {

    public static final String ACTION_CONNECT =
            "com.bukit.manager.VPS_CONNECT";
    public static final String ACTION_DISCONNECT =
            "com.bukit.manager.VPS_DISCONNECT";
    public static final String ACTION_CONNECT_PROFILE =
            "com.bukit.manager.VPS_CONNECT_PROFILE";
    public static final String ACTION_DISCONNECT_PROFILE =
            "com.bukit.manager.VPS_DISCONNECT_PROFILE";
    public static final String ACTION_CANCEL_CONNECT =
            "com.bukit.manager.VPS_CANCEL_CONNECT";
    public static final String EXTRA_PROFILE_ID = "profile_id";
    public static final String EXTRA_ERROR = "error";

    private static final String CHANNEL_ID = "bukit_vps_tunnel";
    private static final int NOTIF_ID = 1240;

    public static void connect(Context ctx, String profileId) {
        Intent intent = new Intent(ctx, VpsTunnelService.class);
        intent.setAction(ACTION_CONNECT);
        intent.putExtra(EXTRA_PROFILE_ID, profileId);
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent);
        else ctx.startService(intent);
    }

    public static void disconnect(Context ctx) {
        Intent intent = new Intent(ctx, VpsTunnelService.class);
        intent.setAction(ACTION_DISCONNECT);
        ctx.startService(intent);
    }

    /** Hubungkan profil sebagai instance sendiri untuk slot tertentu. */
    public static void connectProfile(Context ctx, String profileId) {
        Intent intent = new Intent(ctx, VpsTunnelService.class);
        intent.setAction(ACTION_CONNECT_PROFILE);
        intent.putExtra(EXTRA_PROFILE_ID, profileId);
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent);
        else ctx.startService(intent);
    }

    public static void disconnectProfile(Context ctx, String profileId) {
        Intent intent = new Intent(ctx, VpsTunnelService.class);
        intent.setAction(ACTION_DISCONNECT_PROFILE);
        intent.putExtra(EXTRA_PROFILE_ID, profileId);
        ctx.startService(intent);
    }

    /** Batalkan percobaan hubungkan yang sedang berjalan (1.3.11). */
    public static void cancelConnect(Context ctx) {
        // Langsung di proses ini juga: memutus probe jaringan yang
        // sedang menunggu, tanpa menunggu antrean service.
        VpsTunnel.requestCancelConnect();
        Intent intent = new Intent(ctx, VpsTunnelService.class);
        intent.setAction(ACTION_CANCEL_CONNECT);
        ctx.startService(intent);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? "" : intent.getAction();
        if (ACTION_CANCEL_CONNECT.equals(action)) {
            VpsTunnel.requestCancelConnect();
            return START_NOT_STICKY;
        }
        if (ACTION_DISCONNECT.equals(action)) {
            new Thread(() -> {
                VpsTunnel.disconnect(this);
                heartbeatOn = false;
                stopForeground(true);
                stopSelf();
            }).start();
            return START_NOT_STICKY;
        }
        if (ACTION_DISCONNECT_PROFILE.equals(action)) {
            String pid = intent.getStringExtra(EXTRA_PROFILE_ID);
            new Thread(() -> {
                VpsTunnel.disconnectProfile(this, pid == null ? "" : pid);
                if (!VpsTunnel.coreRunning()) {
                    heartbeatOn = false;
                    stopForeground(true);
                    stopSelf();
                }
            }).start();
            return START_NOT_STICKY;
        }
        boolean profileOnly = ACTION_CONNECT_PROFILE.equals(action);
        startForegroundWith("Menghubungkan tunnel VPS…");
        String profileId = intent == null ? ""
                : intent.getStringExtra(EXTRA_PROFILE_ID);
        new Thread(() -> {
            try {
                VpsTunnel.cleanupDuplicateProfiles(this);
                VpsProfile.StoreData data = VpsProfile.load(this);
                VpsProfile target = null;
                for (VpsProfile p : data.profiles) {
                    if (p.id.equals(profileId)) target = p;
                }
                if (target == null && !data.profiles.isEmpty()) {
                    for (VpsProfile p : data.profiles) {
                        if (p.id.equals(data.activeId)) target = p;
                    }
                    if (target == null) target = data.profiles.get(0);
                }
                if (target == null) {
                    throw new Exception("Belum ada profil VPS tersimpan.");
                }
                VpsTunnel.clearAttemptLog(this);
                // Urutan percobaan: profil pilihan dulu, lalu profil
                // tersimpan lain (maks. 6). Bila server jalan tetapi
                // Muse menolaknya, otomatis lanjut ke profil
                // berikutnya; profil yang lolos uji Muse yang dipakai
                // dan dijadikan aktif.
                // Target sudah sehat: pakai yang ada, jangan
                // hubungkan ulang / picu error-reshuffle (1.3.9).
                if (VpsTunnel.isProfileActive(this, target.id)) {
                    if (!target.id.equals(data.activeId)) {
                        data.activeId = target.id;
                        try { VpsProfile.save(this, data); }
                        catch (Exception ignored) { }
                    }
                    VpsTunnel.promoteHealthyProfile(this);
                    startForegroundWith("Terhubung: " + target.name);
                    startHeartbeat();
                    return;
                }
                java.util.List<VpsProfile> attempts =
                        new java.util.ArrayList<>();
                attempts.add(target);
                if (!profileOnly) {
                    for (VpsProfile p : data.profiles) {
                        if (attempts.size() >= 6) break;
                        boolean sameServer = false;
                        for (VpsProfile a : attempts) {
                            if (a.sameServer(p)) sameServer = true;
                        }
                        if (!sameServer) attempts.add(p);
                    }
                }
                VpsTunnel.State s = null;
                Exception lastFailure = null;
                for (int i = 0; i < attempts.size(); i++) {
                    VpsProfile attempt = attempts.get(i);
                    VpsTunnel.writeProgress(this, attempt.name,
                            "Percobaan " + (i + 1) + " dari "
                                    + attempts.size() + ": "
                                    + attempt.name
                                    + " — menguji IP keluar + Muse…");
                    startForegroundWith("Menghubungkan ("
                            + (i + 1) + "/" + attempts.size() + "): "
                            + attempt.name);
                    try {
                        s = profileOnly ? VpsTunnel.connectProfile(this, attempt)
                                : VpsTunnel.connect(this, attempt);
                        VpsTunnel.appendAttemptLog(this,
                                "\u2713 " + attempt.name + " lolos uji Muse ("
                                        + VpsTunnel.readState(this).museDiag
                                        + "), IP " + s.exitIp);
                        if (!attempt.id.equals(data.activeId)) {
                            data.activeId = attempt.id;
                            try {
                                VpsProfile.save(this, data);
                            } catch (Exception ignored) {
                            }
                        }
                        break;
                    } catch (Exception e) {
                        lastFailure = e;
                        VpsTunnel.appendAttemptLog(this,
                                "\u2717 " + attempt.name + ": "
                                        + (e.getMessage() == null
                                                ? "gagal" : e.getMessage()));
                        String msg = e.getMessage() == null
                                ? "" : e.getMessage();
                        if (msg.startsWith(VpsTunnel.CANCEL_PREFIX)) {
                            throw e;
                        }
                        boolean museFail = msg.startsWith(
                                VpsTunnel.MUSE_FAIL_PREFIX);
                        if (!museFail && i + 1 < attempts.size()) {
                            // Server mati total: tetap coba profil lain.
                            continue;
                        }
                        if (i + 1 >= attempts.size()) throw e;
                    }
                }
                if (s == null) {
                    throw lastFailure == null
                            ? new Exception("Gagal menghubungkan tunnel.")
                            : lastFailure;
                }
                startForegroundWith("Terhubung: "
                        + VpsTunnel.connectedInstanceCount(this)
                        + " tunnel aktif (maks. " + VpsTunnel.MAX_INSTANCES + ")");
                startHeartbeat();
            } catch (Exception e) {
                boolean cancelled = e.getMessage() != null
                        && e.getMessage().startsWith(
                                VpsTunnel.CANCEL_PREFIX);
                if (cancelled) {
                    startForegroundWith("Menghubungkan dibatalkan");
                    if (!VpsTunnel.coreRunning()) {
                        stopForeground(true);
                        stopSelf();
                    } else {
                        startHeartbeat();
                    }
                    return;
                }
                if (!profileOnly) VpsTunnel.writeError(this, "", e.getMessage());
                Intent err = new Intent(VpsTunnel.ACTION_TUNNEL_STATE);
                err.setPackage(getPackageName());
                // Profil lain sudah sehat: error lama ini tidak
                // boleh memicu reshuffle lagi (1.3.9).
                if (!VpsTunnel.hasHealthyProfile(this)) {
                    err.putExtra(EXTRA_ERROR, e.getMessage());
                }
                sendBroadcast(err);
                if (!VpsTunnel.coreRunning()) {
                    stopForeground(true);
                    stopSelf();
                } else {
                    startHeartbeat();
                }
            }
        }).start();
        return START_STICKY;
    }

    private void startForegroundWith(String text) {
        NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null
                && nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID, "Tunnel VPS Bukit",
                    NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        Notification notification = builder
                .setContentTitle("Bukit Manager — VPS")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentIntent(pending)
                .setOngoing(true)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIF_ID, notification);
            }
        } catch (Exception ignored) {
            // Tanpa foreground service pun core tetap dicoba jalan.
        }
    }

    private volatile boolean heartbeatOn = false;
    private int reviveAttempts = 0;

    /**
     * Selama core hidup: segarkan heartbeat file keadaan tiap 10
     * detik agar UI/slot tahu tunnel benar-benar aktif (tanpa socket
     * di thread UI). Bila core mati sendiri, tulis keadaan error,
     * cabut proxy semua slot, dan berhenti — tidak ada proxy yang
     * menunjuk port mati.
     */
    private void startHeartbeat() {
        if (heartbeatOn) return;
        heartbeatOn = true;
        new Thread(() -> {
            while (heartbeatOn) {
                try {
                    Thread.sleep(10000);
                } catch (InterruptedException e) {
                    break;
                }
                if (!heartbeatOn) break;
                int alive = VpsTunnel.heartbeatProfiles(this);
                if (alive > 0) reviveAttempts = 0;
                if (alive == 0 && !VpsTunnel.coreRunning()) {
                    // Core mati sendiri (dibunuh Android/MIUI atau
                    // putus diam-diam) padahal saklar Wajib VPS
                    // menyala (1.3.5): hidupkan kembali profil aktif
                    // otomatis, maks. 3 percobaan, status terlihat di
                    // notifikasi + file keadaan. Tanpa saklar, berhenti
                    // seperti sebelumnya.
                    if (Store.wajibVps(this) && reviveAttempts < 3
                            && !VpsTunnel.reviveSuppressed()) {
                        reviveAttempts++;
                        startForegroundWith("Tunnel terputus, "
                                + "menghidupkan kembali ("
                                + reviveAttempts + "/3)\u2026");
                        try {
                            VpsTunnel.cleanupDuplicateProfiles(this);
                            VpsProfile.StoreData data =
                                    VpsProfile.load(this);
                            VpsProfile target = null;
                            for (VpsProfile pr : data.profiles) {
                                if (pr.id.equals(data.activeId)) target = pr;
                            }
                            if (target == null && !data.profiles.isEmpty()) {
                                target = data.profiles.get(0);
                            }
                            if (target == null) throw new Exception(
                                    "Belum ada profil VPS tersimpan.");
                            VpsTunnel.connect(this, target);
                            reviveAttempts = 0;
                            startForegroundWith("Terhubung kembali: "
                                    + target.name);
                            continue;
                        } catch (Exception e) {
                            VpsTunnel.writeError(this, "",
                                    "Tunnel terputus dan gagal "
                                    + "dihidupkan kembali ("
                                    + reviveAttempts + "/3): "
                                    + e.getMessage());
                            if (reviveAttempts < 3) continue;
                        }
                    }
                    heartbeatOn = false;
                    stopForeground(true);
                    stopSelf();
                    break;
                }
            }
        }).start();
    }

    @Override
    public void onDestroy() {
        heartbeatOn = false;
        // Proses utama akan mati: tandai tunnel mati agar slot tidak
        // mengira proxy masih hidup.
        if (!VpsTunnel.coreRunning()) {
            VpsTunnel.State s = VpsTunnel.readState(this);
            if (s.running && !VpsTunnel.proxyPortOpen()) {
                s.running = false;
                VpsTunnel.writeState(this, s);
            }
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
