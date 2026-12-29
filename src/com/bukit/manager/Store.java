package com.bukit.manager;

import android.content.Context;
import android.graphics.Color;
import android.util.Base64;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Penyimpanan bersama antar-proses.
 *
 * Karena tiap slot adalah proses terpisah, SharedPreferences tidak aman
 * dipakai lintas proses. Semua data bersama disimpan sebagai file kecil
 * di filesDir:
 *   settings.properties        - nama slot, warna avatar, tema (ditulis proses utama)
 *   state/slotN_last.txt       - waktu terakhir slot dibuka (epoch ms)
 *   broadcast.txt              - broadcast terakhir: baris1 timestamp, baris2 pesan (Base64)
 *   state/slotN_bcast.txt      - status broadcast slot: "timestamp:ok" / "timestamp:clip"
 *
 * File per slot menghindari tabrakan tulis antar 200 proses.
 */
public final class Store {

    public static final int SLOT_COUNT = 200;
    public static final String ACTION_BROADCAST = "com.bukit.manager.BROADCAST";

    /** Palet warna avatar bertema bukit, berputar untuk 200 slot. */
    public static final int[] AVATAR_COLORS = {
            Color.parseColor("#1B7A4D"), // hijau bukit
            Color.parseColor("#E07840"), // oranye terakota
            Color.parseColor("#2E9E63"), // hijau muda
            Color.parseColor("#B8542E"), // terakota tua
            Color.parseColor("#0B3D2E"), // zamrud tua
            Color.parseColor("#D9A441"), // kuning pasir
            Color.parseColor("#4E7A5A"), // hijau kabut
            Color.parseColor("#C96F4A"), // tanah liat
            Color.parseColor("#35705A"), // hijau pinus
            Color.parseColor("#8A6D3B"), // cokelat tanah
    };

    public static final String[] AVATAR_COLOR_NAMES = {
            "Hijau Bukit", "Terakota", "Hijau Muda", "Terakota Tua", "Zamrud",
            "Pasir", "Hijau Kabut", "Tanah Liat", "Pinus", "Tanah"
    };

    /** Tema warna dashboard. */
    public static final class Theme {
        public final String name;
        public final int headerDark;
        public final int header;
        public final int hillMid;
        public final int hillLight;
        public final int accent;
        public final int background;
        public final int card;
        public final int text;
        public final int textMuted;

        Theme(String name, String headerDark, String header, String hillMid,
              String hillLight, String accent, String background, String card,
              String text, String textMuted) {
            this.name = name;
            this.headerDark = Color.parseColor(headerDark);
            this.header = Color.parseColor(header);
            this.hillMid = Color.parseColor(hillMid);
            this.hillLight = Color.parseColor(hillLight);
            this.accent = Color.parseColor(accent);
            this.background = Color.parseColor(background);
            this.card = Color.parseColor(card);
            this.text = Color.parseColor(text);
            this.textMuted = Color.parseColor(textMuted);
        }
    }

    public static final Theme[] THEMES = {
            new Theme("Zamrud", "#0B3D2E", "#14532D", "#1B7A4D", "#2E9E63",
                    "#E07840", "#F4E9D8", "#FFFDF7", "#1E2B23", "#6B7A6E"),
            new Theme("Senja Terakota", "#4A2413", "#7A3A1E", "#B8542E", "#E07840",
                    "#1B7A4D", "#F7E8D8", "#FFF9F1", "#33231B", "#8A6F5F"),
            new Theme("Kabut Pagi", "#2F4440", "#47665E", "#6E9186", "#A8C3B8",
                    "#E07840", "#EEF0E9", "#FFFFFF", "#24312C", "#71807A"),
    };

    private Store() {}

    // ---------- file helpers ----------

    private static File settingsFile(Context ctx) {
        return new File(ctx.getFilesDir(), "settings.properties");
    }

    private static File stateDir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "state");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static String readText(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), 1_000_000)];
            int off = 0, r;
            while (off < buf.length && (r = in.read(buf, off, buf.length - off)) > 0) off += r;
            return new String(buf, 0, off, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static void writeText(File f, String s) {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(s.getBytes(StandardCharsets.UTF_8));
            out.flush();
        } catch (Exception ignored) {
        }
    }

    private static Properties loadSettings(Context ctx) {
        Properties p = new Properties();
        File f = settingsFile(ctx);
        if (f.exists()) {
            try (FileInputStream in = new FileInputStream(f)) {
                p.load(in);
            } catch (Exception ignored) {
            }
        }
        return p;
    }

    private static void saveSettings(Context ctx, Properties p) {
        try (FileOutputStream out = new FileOutputStream(settingsFile(ctx))) {
            p.store(out, "Bukit Manager");
        } catch (Exception ignored) {
        }
    }

    // ---------- nama & warna slot ----------

    public static String slotName(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("name_" + slot);
        return (v == null || v.trim().isEmpty()) ? "Akun " + slot : v;
    }

    public static void setSlotName(Context ctx, int slot, String name) {
        Properties p = loadSettings(ctx);
        if (name == null || name.trim().isEmpty()) p.remove("name_" + slot);
        else p.setProperty("name_" + slot, name.trim());
        saveSettings(ctx, p);
    }

    public static int avatarColor(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("color_" + slot);
        if (v != null) {
            try {
                int i = Integer.parseInt(v);
                if (i >= 0 && i < AVATAR_COLORS.length) return AVATAR_COLORS[i];
            } catch (NumberFormatException ignored) {
            }
        }
        return AVATAR_COLORS[(slot - 1) % AVATAR_COLORS.length];
    }

    public static int avatarColorIndex(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("color_" + slot);
        if (v != null) {
            try {
                int i = Integer.parseInt(v);
                if (i >= 0 && i < AVATAR_COLORS.length) return i;
            } catch (NumberFormatException ignored) {
            }
        }
        return (slot - 1) % AVATAR_COLORS.length;
    }

    public static void setAvatarColor(Context ctx, int slot, int index) {
        Properties p = loadSettings(ctx);
        p.setProperty("color_" + slot, String.valueOf(index));
        saveSettings(ctx, p);
    }

    /** Muat semua nama sekaligus (untuk adapter 200 slot agar tidak baca file berulang). */
    public static String[] allNames(Context ctx) {
        Properties p = loadSettings(ctx);
        String[] names = new String[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            String v = p.getProperty("name_" + i);
            names[i] = (v == null || v.trim().isEmpty()) ? "Akun " + i : v;
        }
        return names;
    }

    public static int[] allColorIndexes(Context ctx) {
        Properties p = loadSettings(ctx);
        int[] idx = new int[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            idx[i] = (i - 1) % AVATAR_COLORS.length;
            String v = p.getProperty("color_" + i);
            if (v != null) {
                try {
                    int x = Integer.parseInt(v);
                    if (x >= 0 && x < AVATAR_COLORS.length) idx[i] = x;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return idx;
    }

    // ---------- tema ----------

    public static Theme theme(Context ctx) {
        String v = loadSettings(ctx).getProperty("theme");
        int i = 0;
        if (v != null) {
            try { i = Integer.parseInt(v); } catch (NumberFormatException ignored) {}
        }
        if (i < 0 || i >= THEMES.length) i = 0;
        return THEMES[i];
    }

    public static int themeIndex(Context ctx) {
        String v = loadSettings(ctx).getProperty("theme");
        int i = 0;
        if (v != null) {
            try { i = Integer.parseInt(v); } catch (NumberFormatException ignored) {}
        }
        return (i < 0 || i >= THEMES.length) ? 0 : i;
    }

    public static void setTheme(Context ctx, int index) {
        Properties p = loadSettings(ctx);
        p.setProperty("theme", String.valueOf(index));
        saveSettings(ctx, p);
    }

    // ---------- waktu terakhir dibuka ----------

    public static void markOpened(Context ctx, int slot) {
        writeText(new File(stateDir(ctx), "slot" + slot + "_last.txt"),
                String.valueOf(System.currentTimeMillis()));
    }

    /** Epoch ms terakhir dibuka, atau 0 kalau belum pernah. */
    public static long lastOpened(Context ctx, int slot) {
        String s = readText(new File(stateDir(ctx), "slot" + slot + "_last.txt"));
        if (s == null) return 0;
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return 0; }
    }

    public static long[] allLastOpened(Context ctx) {
        long[] out = new long[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) out[i] = lastOpened(ctx, i);
        return out;
    }

    // ---------- broadcast ----------

    public static final class Broadcast {
        public final long timestamp;
        public final String message;
        Broadcast(long t, String m) { timestamp = t; message = m; }
    }

    /** Simpan broadcast baru; mengembalikan timestamp-nya. */
    public static long saveBroadcast(Context ctx, String message) {
        long ts = System.currentTimeMillis();
        String b64 = Base64.encodeToString(message.getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP);
        writeText(new File(ctx.getFilesDir(), "broadcast.txt"), ts + "\n" + b64);
        return ts;
    }

    public static Broadcast currentBroadcast(Context ctx) {
        String s = readText(new File(ctx.getFilesDir(), "broadcast.txt"));
        if (s == null) return null;
        String[] parts = s.split("\n", 2);
        if (parts.length < 2) return null;
        try {
            long ts = Long.parseLong(parts[0].trim());
            String msg = new String(Base64.decode(parts[1].trim(), Base64.DEFAULT),
                    StandardCharsets.UTF_8);
            return new Broadcast(ts, msg);
        } catch (Exception e) {
            return null;
        }
    }

    /** status: "ok" terkirim ke halaman, "clip" disalin ke clipboard (perlu paste manual). */
    public static void markBroadcastDone(Context ctx, int slot, long ts, String status) {
        writeText(new File(stateDir(ctx), "slot" + slot + "_bcast.txt"), ts + ":" + status);
    }

    /** "ok", "clip", atau null kalau broadcast ts belum diproses slot ini. */
    public static String broadcastStatus(Context ctx, int slot, long ts) {
        String s = readText(new File(stateDir(ctx), "slot" + slot + "_bcast.txt"));
        if (s == null) return null;
        String[] parts = s.trim().split(":", 2);
        if (parts.length < 2) return null;
        try {
            if (Long.parseLong(parts[0]) == ts) return parts[1];
        } catch (NumberFormatException ignored) {
        }
        return null;
    }
}
