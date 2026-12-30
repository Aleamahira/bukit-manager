package com.bukit.manager;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Cek versi terbaru dari GitHub Releases repo Bukit Manager.
 * Tanpa tracking: hanya satu GET ke api.github.com saat diminta
 * (manual di Pengaturan, atau otomatis maksimal sekali per hari).
 */
public final class UpdateCheck {

    public static final String CURRENT_VERSION = "1.3.15";
    private static final String LATEST_URL =
            "https://api.github.com/repos/Aleamahira/bukit-manager/releases/latest";
    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    private UpdateCheck() {}

    /** Cek ringan saat dashboard dibuka: maksimal sekali per hari, diam bila gagal. */
    public static void checkQuietly(Activity activity) {
        long last = Store.lastUpdateCheck(activity);
        if (System.currentTimeMillis() - last < DAY_MS) return;
        Store.markUpdateCheck(activity);
        check(activity, false);
    }

    /** Cek manual dari Pengaturan: selalu memberi kabar hasil. */
    public static void checkManually(Activity activity) {
        Store.markUpdateCheck(activity);
        Toast.makeText(activity, "Mengecek versi terbaru…", Toast.LENGTH_SHORT).show();
        check(activity, true);
    }

    private static void check(Activity activity, boolean manual) {
        new Thread(() -> {
            String tag = null;
            String downloadUrl = null;
            String releaseUrl = null;
            boolean ok = false;
            try {
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(LATEST_URL).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "BukitManager/" + CURRENT_VERSION);
                if (conn.getResponseCode() == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(
                            conn.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = r.readLine()) != null) sb.append(line);
                    }
                    JSONObject root = new JSONObject(sb.toString());
                    tag = root.optString("tag_name", "");
                    releaseUrl = root.optString("html_url", "");
                    JSONArray assets = root.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.optJSONObject(i);
                            if (a != null && a.optString("name", "")
                                    .toLowerCase().endsWith(".apk")) {
                                downloadUrl = a.optString("browser_download_url", "");
                                break;
                            }
                        }
                    }
                    ok = !tag.isEmpty();
                }
                conn.disconnect();
            } catch (Exception ignored) {
                ok = false;
            }

            final boolean success = ok;
            final String fTag = tag;
            final String fUrl = (downloadUrl != null && !downloadUrl.isEmpty())
                    ? downloadUrl : releaseUrl;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (!success) {
                    if (manual) {
                        Toast.makeText(activity,
                                "Tidak bisa mengecek update (periksa koneksi)",
                                Toast.LENGTH_LONG).show();
                    }
                    return;
                }
                String latest = fTag.startsWith("v") ? fTag.substring(1) : fTag;
                if (isNewer(latest, CURRENT_VERSION)) {
                    Store.Theme th = Store.theme(activity);
                    android.app.AlertDialog updateDialog = Ui.dialogBuilder(activity, th)
                            .setTitle("Versi baru tersedia")
                            .setMessage("Bukit Manager " + latest + " sudah terbit "
                                    + "(kamu memakai " + CURRENT_VERSION + ").\n\n"
                                    + "Unduh lalu instal menimpa versi lama — "
                                    + "jangan uninstall, agar sesi akun tetap tersimpan.")
                            .setNegativeButton("Nanti", null)
                            .setPositiveButton("Unduh", (d, w) -> {
                                if (fUrl != null && !fUrl.isEmpty()) {
                                    try {
                                        activity.startActivity(new Intent(
                                                Intent.ACTION_VIEW, Uri.parse(fUrl)));
                                    } catch (Exception ignored) {
                                    }
                                }
                            })
                            .create();
                    updateDialog.show();
                    Ui.styleDialog(updateDialog, th);
                } else if (manual) {
                    Toast.makeText(activity,
                            "Sudah versi terbaru (" + CURRENT_VERSION + ")",
                            Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    /** Bandingkan versi semver sederhana "1.2.0" > "1.1.0". */
    static boolean isNewer(String latest, String current) {
        try {
            String[] a = latest.split("\\.");
            String[] b = current.split("\\.");
            int n = Math.max(a.length, b.length);
            for (int i = 0; i < n; i++) {
                int x = i < a.length ? Integer.parseInt(a[i].replaceAll("[^0-9]", "")) : 0;
                int y = i < b.length ? Integer.parseInt(b[i].replaceAll("[^0-9]", "")) : 0;
                if (x != y) return x > y;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }
}
