package com.bukit.manager;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.util.Base64;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.json.JSONArray;
import org.json.JSONObject;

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
    /** Broadcast internal: reset profil slot tertentu (extra "slot"). */
    public static final String ACTION_RESET_SLOT = "com.bukit.manager.RESET_SLOT";

    /** Palet warna avatar yang tenang (muted), berputar untuk 200 slot. */
    public static final int[] AVATAR_COLORS = {
            Color.parseColor("#A8BFA5"), // sage
            Color.parseColor("#0E4D3A"), // emerald
            Color.parseColor("#8FA8B8"), // biru debu
            Color.parseColor("#C4A484"), // pasir
            Color.parseColor("#B08D8D"), // mawar pudar
            Color.parseColor("#7D8C74"), // lumut
            Color.parseColor("#94A3B8"), // slate
            Color.parseColor("#C2B280"), // khaki lembut
            Color.parseColor("#6B8E7B"), // hijau teh
            Color.parseColor("#A79BB5"), // lavender pudar
    };

    public static final String[] AVATAR_COLOR_NAMES = {
            "Sage", "Emerald", "Biru Debu", "Pasir", "Mawar",
            "Lumut", "Slate", "Khaki", "Hijau Teh", "Lavender"
    };

    /** Palet warna label grup yang tenang. */
    public static final int[] GROUP_COLORS = {
            Color.parseColor("#0E4D3A"), // emerald
            Color.parseColor("#7D8C74"), // lumut
            Color.parseColor("#5B7A8C"), // biru debu tua
            Color.parseColor("#A9714B"), // tanah liat
            Color.parseColor("#8C5B6E"), // mawar tua
            Color.parseColor("#6E6E5A"), // zaitun
            Color.parseColor("#4F6172"), // slate tua
            Color.parseColor("#96762E"), // kuningan pudar
    };

    public static final String[] GROUP_COLOR_NAMES = {
            "Emerald", "Lumut", "Biru Debu", "Tanah Liat",
            "Mawar", "Zaitun", "Slate", "Kuningan"
    };

    /**
     * Tema warna tenang & profesional. Utama: "Ivory Emerald" terang
     * (latar ivory krem, teks emerald tua, aksen sage lembut).
     * primary/onPrimary: tombol utama; sage/sagePale: aksen lembut &
     * latar item aktif; searchBg: kolom pencarian; navBg: navigasi bawah;
     * dark: true bila tema gelap.
     */
    public static final class Theme {
        public final String name;
        public final int background;
        public final int card;
        public final int cardStroke;
        public final int text;
        public final int textMuted;
        public final int primary;
        public final int onPrimary;
        public final int sage;
        public final int sagePale;
        public final int searchBg;
        public final int navBg;
        public final boolean dark;

        Theme(String name, String background, String card, String cardStroke,
              String text, String textMuted, String primary, String onPrimary,
              String sage, String sagePale, String searchBg, String navBg,
              boolean dark) {
            this.name = name;
            this.background = Color.parseColor(background);
            this.card = Color.parseColor(card);
            this.cardStroke = Color.parseColor(cardStroke);
            this.text = Color.parseColor(text);
            this.textMuted = Color.parseColor(textMuted);
            this.primary = Color.parseColor(primary);
            this.onPrimary = Color.parseColor(onPrimary);
            this.sage = Color.parseColor(sage);
            this.sagePale = Color.parseColor(sagePale);
            this.searchBg = Color.parseColor(searchBg);
            this.navBg = Color.parseColor(navBg);
            this.dark = dark;
        }
    }

    public static final Theme[] THEMES = {
            // Ivory Emerald: terang ivory + emerald + sage (default).
            new Theme("Ivory Emerald", "#F7F4EC", "#FFFFFF", "#E4DECF",
                    "#14352A", "#7A8378", "#0E4D3A", "#FFFFFF",
                    "#A8BFA5", "#E6EDDE", "#EEF2E7", "#FFFFFF", false),
            // Charcoal Sage: gelap tenang, abu arang + sage.
            new Theme("Charcoal Sage", "#22262B", "#2B3036", "#3A4048",
                    "#F0EFE9", "#9AA0A3", "#A8BFA5", "#1E2A22",
                    "#A8BFA5", "#333B36", "#2B3036", "#262B31", true),
            // Sage Mist: terang kehijauan lembut.
            new Theme("Sage Mist", "#EEF2E8", "#FBFCF7", "#DCE4D2",
                    "#234033", "#71806F", "#2F6B4F", "#FFFFFF",
                    "#9DB89A", "#DDE7D2", "#E4EBDA", "#FBFCF7", false),
            // Bukit Pro (1.2.0, bawaan baru): gelap hijau tua + lime terang,
            // gaya dashboard referensi user. Ditambah di akhir agar indeks
            // tema lama (0/1/2) tidak bergeser untuk data lama.
            new Theme("Bukit Pro", "#0B120C", "#162016", "#2A3A28",
                    "#F2F5EC", "#9DB09A", "#A3E635", "#14210A",
                    "#A3E635", "#22331A", "#141E13", "#10180F", true),
    };

    /** Indeks tema Bukit Pro (bawaan sejak 1.2.0). */
    public static final int THEME_BUKIT_PRO = 3;

    // ---------- platform per slot (1.2.0) ----------

    public static final String[] PLATFORM_NAMES = {"Muse", "Claude", "Gemini", "ChatGPT"};
    public static final String[] PLATFORM_URLS = {
            "https://muse.ai", "https://claude.ai",
            "https://gemini.google.com", "https://chatgpt.com"};
    public static final String[] PLATFORM_GLYPHS = {"m", "\u2733", "\u2726", "\u25CE"};
    public static final int PLATFORM_MUSE = 0;

    /** Platform slot: 0 Muse (default data lama), 1 Claude, 2 Gemini, 3 ChatGPT. */
    public static int slotPlatform(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("platform_" + slot);
        if (v != null) {
            try {
                int i = Integer.parseInt(v);
                if (i >= 0 && i < PLATFORM_NAMES.length) return i;
            } catch (NumberFormatException ignored) {
            }
        }
        return PLATFORM_MUSE;
    }

    public static void setSlotPlatform(Context ctx, int slot, int platform) {
        if (platform != PLATFORM_MUSE && isCleanVideoSlot(ctx, slot)) return;
        Properties p = loadSettings(ctx);
        if (platform <= 0) p.remove("platform_" + slot);
        else p.setProperty("platform_" + slot, String.valueOf(platform));
        saveSettings(ctx, p);
    }

    public static int[] allPlatforms(Context ctx) {
        Properties p = loadSettings(ctx);
        int[] out = new int[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            String v = p.getProperty("platform_" + i);
            if (v != null) {
                try {
                    int x = Integer.parseInt(v);
                    if (x >= 0 && x < PLATFORM_NAMES.length) out[i] = x;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return out;
    }

    /** Tab platform terakhir dipilih di dashboard. */
    public static int dashboardPlatform(Context ctx) {
        String v = loadSettings(ctx).getProperty("dash_platform");
        if (v != null) {
            try {
                int i = Integer.parseInt(v);
                if (i >= 0 && i < PLATFORM_NAMES.length) return i;
            } catch (NumberFormatException ignored) {
            }
        }
        return PLATFORM_MUSE;
    }

    public static void setDashboardPlatform(Context ctx, int platform) {
        Properties p = loadSettings(ctx);
        p.setProperty("dash_platform", String.valueOf(platform));
        saveSettings(ctx, p);
    }

    // ---------- wajib lewat VPS ----------

    /** Saklar "Wajib lewat VPS": slot tidak dibuka tanpa tunnel aktif. */
    public static boolean wajibVps(Context ctx) {
        return "1".equals(loadSettings(ctx).getProperty("wajib_vps"));
    }

    /** Negara terpilih di tab VPS (kode Serendib, bawaan India). */
    public static String vpsCountry(Context ctx) {
        String v = loadSettings(ctx).getProperty("vps_country");
        return v == null || v.isEmpty() ? "in" : v;
    }

    public static void setVpsCountry(Context ctx, String country) {
        Properties p = loadSettings(ctx);
        if (country == null || country.isEmpty()) {
            p.remove("vps_country");
        } else {
            p.setProperty("vps_country", country);
        }
        saveSettings(ctx, p);
    }

    /** Sumber config terpilih di tab VPS (serendib/iboxz/morpheus). */
    public static String vpsSource(Context ctx) {
        String v = loadSettings(ctx).getProperty("vps_source");
        return v == null || v.isEmpty() ? "serendib" : v;
    }

    public static void setVpsSource(Context ctx, String source) {
        Properties p = loadSettings(ctx);
        if (source == null || source.isEmpty()
                || "serendib".equals(source)) {
            p.remove("vps_source");
        } else {
            p.setProperty("vps_source", source);
        }
        saveSettings(ctx, p);
    }

    public static void setWajibVps(Context ctx, boolean on) {
        Properties p = loadSettings(ctx);
        if (on) p.setProperty("wajib_vps", "1");
        else p.remove("wajib_vps");
        saveSettings(ctx, p);
    }

    // ---------- VPS per slot (1.3.0, ide proxy per akun muse-switcher) ----------
    /** Penetapan VPS slot: "" = ikut tunnel bersama, "none" = tanpa
     *  tunnel, selain itu = id profil VPS khusus slot ini. */
    public static String slotVpsAssignment(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("vps_" + slot);
        return v == null ? "" : v;
    }

    // ---------- pilihan akun ala Muse Switcher (1.3.2) ----------
    // Note, Lock Timezone, Account Proxy manual, Paste Cookies.
    public static final String[] TIMEZONE_LABELS = {
            "Ikuti sistem (bawaan)", "US West — Los Angeles",
            "US East — New York", "UK — London", "Germany — Berlin",
            "Singapore", "South Korea — Seoul", "Japan — Tokyo",
            "Hong Kong", "Taipei", "Shanghai",
            "Vietnam — Ho Chi Minh", "India — Kolkata", "UTC"};
    public static final String[] TIMEZONE_IDS = {
            "", "America/Los_Angeles", "America/New_York",
            "Europe/London", "Europe/Berlin", "Asia/Singapore",
            "Asia/Seoul", "Asia/Tokyo", "Asia/Hong_Kong",
            "Asia/Taipei", "Asia/Shanghai", "Asia/Ho_Chi_Minh",
            "Asia/Kolkata", "UTC"};

    public static String slotNote(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("note_" + slot);
        return v == null ? "" : v;
    }

    public static String[] allNotes(Context ctx) {
        Properties p = loadSettings(ctx);
        String[] out = new String[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            String v = p.getProperty("note_" + i);
            out[i] = v == null ? "" : v;
        }
        return out;
    }

    public static void setSlotNote(Context ctx, int slot, String note) {
        Properties p = loadSettings(ctx);
        String n = note == null ? "" : note.trim();
        if (n.length() > 200) n = n.substring(0, 200);
        if (n.isEmpty()) p.remove("note_" + slot);
        else p.setProperty("note_" + slot, n);
        saveSettings(ctx, p);
    }

    /** Zona waktu terkunci slot ini ("" = ikuti sistem). */
    public static String slotTimezone(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("tz_" + slot);
        return v == null ? "" : v;
    }

    public static void setSlotTimezone(Context ctx, int slot, String tz) {
        if (isCleanVideoSlot(ctx, slot)) return;
        Properties p = loadSettings(ctx);
        if (tz == null || tz.isEmpty()) p.remove("tz_" + slot);
        else p.setProperty("tz_" + slot, tz);
        saveSettings(ctx, p);
    }

    // ---------- preset wilayah mengikuti negara VPS (1.3.7) ----------
    /** Bahasa halaman slot ini ("" = ikuti sistem perangkat). */
    public static String slotLanguage(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("lang_" + slot);
        return v == null ? "" : v;
    }
    public static void setSlotLanguage(Context ctx, int slot, String lang) {
        if (isCleanVideoSlot(ctx, slot)) return;
        Properties p = loadSettings(ctx);
        if (lang == null || lang.isEmpty()) p.remove("lang_" + slot);
        else p.setProperty("lang_" + slot, lang);
        saveSettings(ctx, p);
    }
    /**
     * Migrasi 1.3.8 sekali jalan: kembalikan sinyal wilayah slot ke
     * perilaku 1.3.0. Preset wilayah/bahasa/kunci timezone yang
     * sempat dinyalakan di 1.3.2-1.3.7 dimatikan; user boleh
     * menyalakannya lagi manual (opt-in) di dialog Edit slot.
     */
    public static void migrateRegionSignals138(Context ctx) {
        Properties p = loadSettings(ctx);
        if ("1".equals(p.getProperty("region_reset_138"))) return;
        for (int i = 1; i <= SLOT_COUNT; i++) {
            p.remove("region_" + i);
            p.remove("lang_" + i);
            p.remove("tz_" + i);
        }
        p.setProperty("region_reset_138", "1");
        saveSettings(ctx, p);
    }
    /** Preset wilayah otomatis mengikuti negara VPS terpilih. */
    public static boolean slotRegionAuto(Context ctx, int slot) {
        return "1".equals(loadSettings(ctx).getProperty("region_" + slot));
    }
    public static void setSlotRegionAuto(Context ctx, int slot, boolean on) {
        if (isCleanVideoSlot(ctx, slot)) return;
        Properties p = loadSettings(ctx);
        if (on) p.setProperty("region_" + slot, "1");
        else p.remove("region_" + slot);
        saveSettings(ctx, p);
    }
    /** Preset {timezone, bahasa} untuk kode negara VPS. */
    public static String[] regionPreset(String country) {
        switch (country == null ? "" : country.toLowerCase()) {
            case "in": return new String[]{"Asia/Kolkata", "en-IN"};
            case "sg": return new String[]{"Asia/Singapore", "en-SG"};
            case "jp": return new String[]{"Asia/Tokyo", "ja-JP"};
            case "kr": return new String[]{"Asia/Seoul", "ko-KR"};
            case "hk": return new String[]{"Asia/Hong_Kong", "en-HK"};
            case "tw": return new String[]{"Asia/Taipei", "zh-TW"};
            case "th": return new String[]{"Asia/Bangkok", "th-TH"};
            case "vn": return new String[]{"Asia/Ho_Chi_Minh", "vi-VN"};
            case "my": return new String[]{"Asia/Kuala_Lumpur", "en-MY"};
            case "ae": return new String[]{"Asia/Dubai", "en-AE"};
            case "tr": return new String[]{"Europe/Istanbul", "tr-TR"};
            case "nl": return new String[]{"Europe/Amsterdam", "nl-NL"};
            case "de": return new String[]{"Europe/Berlin", "de-DE"};
            case "gb": return new String[]{"Europe/London", "en-GB"};
            case "fr": return new String[]{"Europe/Paris", "fr-FR"};
            case "it": return new String[]{"Europe/Rome", "it-IT"};
            case "es": return new String[]{"Europe/Madrid", "es-ES"};
            case "pl": return new String[]{"Europe/Warsaw", "pl-PL"};
            case "se": return new String[]{"Europe/Stockholm", "sv-SE"};
            case "ch": return new String[]{"Europe/Zurich", "de-CH"};
            case "at": return new String[]{"Europe/Vienna", "de-AT"};
            case "be": return new String[]{"Europe/Brussels", "nl-BE"};
            case "cz": return new String[]{"Europe/Prague", "cs-CZ"};
            case "dk": return new String[]{"Europe/Copenhagen", "da-DK"};
            case "fi": return new String[]{"Europe/Helsinki", "fi-FI"};
            case "ie": return new String[]{"Europe/Dublin", "en-IE"};
            case "no": return new String[]{"Europe/Oslo", "nb-NO"};
            case "pt": return new String[]{"Europe/Lisbon", "pt-PT"};
            case "ro": return new String[]{"Europe/Bucharest", "ro-RO"};
            case "ua": return new String[]{"Europe/Kyiv", "uk-UA"};
            case "za": return new String[]{"Africa/Johannesburg", "en-ZA"};
            case "us": return new String[]{"America/New_York", "en-US"};
            case "ca": return new String[]{"America/Toronto", "en-CA"};
            case "br": return new String[]{"America/Sao_Paulo", "pt-BR"};
            case "mx": return new String[]{"America/Mexico_City", "es-MX"};
            case "ar": return new String[]{"America/Argentina/Buenos_Aires", "es-AR"};
            case "cl": return new String[]{"America/Santiago", "es-CL"};
            case "co": return new String[]{"America/Bogota", "es-CO"};
            case "pe": return new String[]{"America/Lima", "es-PE"};
            case "au": return new String[]{"Australia/Sydney", "en-AU"};
            case "nz": return new String[]{"Pacific/Auckland", "en-NZ"};
            default: return new String[]{"Asia/Kolkata", "en-IN"};
        }
    }
    /** Timezone efektif: preset wilayah menang atas kunci manual. */
    public static String effectiveTimezone(Context ctx, int slot) {
        if (isCleanVideoSlot(ctx, slot)) return "";
        if (slotRegionAuto(ctx, slot)) return regionPreset(vpsCountry(ctx))[0];
        return slotTimezone(ctx, slot);
    }
    public static String effectiveLanguage(Context ctx, int slot) {
        if (isCleanVideoSlot(ctx, slot)) return "";
        if (slotRegionAuto(ctx, slot)) return regionPreset(vpsCountry(ctx))[1];
        return slotLanguage(ctx, slot);
    }


    // ---------- slot video bersih (1.3.12) ----------
    // Slot Muse yang disiapkan khusus untuk generate video: sesi
    // direset, ikut tunnel bersama negara terpilih, Wajib lewat VPS
    // menyala, preset wilayah/bahasa/timezone/proxy manual mati, dan
    // sesi pertamanya tanpa hook kuota/token scrape. Tujuannya akun
    // Muse yang belum pernah dibuka lewat jalur biasa berpeluang
    // tidak terkunci wilayah; ini bukan jaminan tembus.
    public static final String CLEAN_PREPARED = "prepared";
    public static final String CLEAN_OPENED = "opened";
    public static final String CLEAN_CONTAMINATED = "contaminated";

    /** Keadaan slot bersih: "" / prepared / opened / contaminated. */
    public static String cleanVideoState(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("cleanVideoState_" + slot);
        return v == null ? "" : v;
    }

    public static boolean isCleanVideoSlot(Context ctx, int slot) {
        String st = cleanVideoState(ctx, slot);
        return CLEAN_PREPARED.equals(st) || CLEAN_OPENED.equals(st);
    }

    /** Negara tunnel saat slot bersih disiapkan (kode Serendib). */
    public static String cleanVideoCountry(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("cleanVideo_" + slot);
        return v == null ? "" : v;
    }

    public static String[] allCleanVideoStates(Context ctx) {
        Properties p = loadSettings(ctx);
        String[] out = new String[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            String v = p.getProperty("cleanVideoState_" + i);
            out[i] = v == null ? "" : v;
        }
        return out;
    }

    public static String[] allCleanVideoCountries(Context ctx) {
        Properties p = loadSettings(ctx);
        String[] out = new String[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            String v = p.getProperty("cleanVideo_" + i);
            out[i] = v == null ? "" : v;
        }
        return out;
    }

    /**
     * Siapkan slot sebagai slot video bersih. Pemanggil WAJIB
     * me-reset slot dulu (resetSlotProfile + broadcast) agar sesi
     * lama dibersihkan proses slot; metode ini lalu menetapkan:
     * platform Muse, ikut tunnel bersama, tanpa proxy manual,
     * preset wilayah/bahasa/timezone mati, Wajib lewat VPS menyala.
     */
    public static void prepareCleanVideoSlot(Context ctx, int slot,
                                             String country) {
        Properties p = loadSettings(ctx);
        p.remove("platform_" + slot);
        p.remove("vps_" + slot);
        p.remove("proxy_" + slot);
        p.remove("tz_" + slot);
        p.remove("lang_" + slot);
        p.remove("region_" + slot);
        p.setProperty("cleanVideo_" + slot,
                country == null || country.isEmpty() ? vpsCountry(ctx) : country);
        p.setProperty("cleanVideoState_" + slot, CLEAN_PREPARED);
        p.setProperty("cleanVideoAt_" + slot,
                String.valueOf(System.currentTimeMillis()));
        p.setProperty("wajib_vps", "1");
        saveSettings(ctx, p);
        File cookies = pendingCookiesFile(ctx, slot);
        if (cookies.exists()) cookies.delete();
    }

    /**
     * Catat slot bersih benar-benar dibuka (halaman dimuat).
     * Dibuka saat tunnel bersama sehat = tetap bersih (opened);
     * dibuka tanpa tunnel sehat = tercemar (contaminated) dan
     * statusnya jujur ditampilkan, tidak bisa kembali bersih
     * kecuali disiapkan ulang dari reset.
     */
    public static String markCleanVideoOpened(Context ctx, int slot,
                                              boolean viaHealthyTunnel) {
        String st = cleanVideoState(ctx, slot);
        if (!CLEAN_PREPARED.equals(st) && !CLEAN_OPENED.equals(st)) return st;
        String next = viaHealthyTunnel ? CLEAN_OPENED : CLEAN_CONTAMINATED;
        Properties p = loadSettings(ctx);
        p.setProperty("cleanVideoState_" + slot, next);
        p.setProperty("cleanVideoAt_" + slot,
                String.valueOf(System.currentTimeMillis()));
        saveSettings(ctx, p);
        return next;
    }

    /** Logika kesiapan slot bersih (murni, untuk unit test). */
    static String cleanVideoReadiness(String state, boolean tunnelHealthy,
                                      boolean countryMatches) {
        if (CLEAN_CONTAMINATED.equals(state)) return "contaminated";
        if (!CLEAN_PREPARED.equals(state) && !CLEAN_OPENED.equals(state)) {
            return "not-prepared";
        }
        if (!tunnelHealthy) return "waiting-tunnel";
        if (!countryMatches) return "country-mismatch";
        return "ready";
    }

    /** Account Proxy manual slot ini ("" = ikut VPS/tunnel bersama). */
    public static String slotAccountProxy(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("proxy_" + slot);
        return v == null ? "" : v;
    }

    public static void setSlotAccountProxy(Context ctx, int slot,
                                           String proxy) {
        if (isCleanVideoSlot(ctx, slot)) return;
        Properties p = loadSettings(ctx);
        String v = proxy == null ? "" : proxy.trim();
        if (v.isEmpty()) p.remove("proxy_" + slot);
        else p.setProperty("proxy_" + slot, v);
        saveSettings(ctx, p);
    }

    public static boolean hasManualProxy(Context ctx, int slot) {
        return !slotAccountProxy(ctx, slot).isEmpty();
    }

    // Paste Cookies: disimpan sebagai file pending privat, diterapkan
    // proses slot ke CookieManager sesinya lalu file dihapus. Tidak
    // pernah ditampilkan lagi di UI dan tidak ikut backup.
    private static File pendingCookiesFile(Context ctx, int slot) {
        return new File(stateDir(ctx), "cookies_" + slot + ".txt");
    }

    public static void savePendingCookies(Context ctx, int slot,
                                          String cookies) {
        if (cookies == null || cookies.trim().isEmpty()) return;
        writeText(pendingCookiesFile(ctx, slot), cookies.trim());
    }

    public static String takePendingCookies(Context ctx, int slot) {
        File f = pendingCookiesFile(ctx, slot);
        if (!f.exists()) return null;
        String v = readText(f);
        f.delete();
        return v;
    }

    public static String[] allSlotVpsAssignments(Context ctx) {
        Properties p = loadSettings(ctx);
        String[] out = new String[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            String v = p.getProperty("vps_" + i);
            out[i] = v == null ? "" : v;
        }
        return out;
    }

    public static void setSlotVpsAssignment(Context ctx, int slot, String assignment) {
        if (isCleanVideoSlot(ctx, slot)
                && assignment != null && !assignment.isEmpty()) return;
        Properties p = loadSettings(ctx);
        if (assignment == null || assignment.isEmpty()) p.remove("vps_" + slot);
        else p.setProperty("vps_" + slot, assignment);
        saveSettings(ctx, p);
    }

    /**
     * Arahkan penetapan slot dari profil duplikat yang dibersihkan
     * (1.3.9) ke profil server sama yang dipertahankan, dan hapus
     * penetapan yang menunjuk profil yang sudah tidak ada (slot
     * kembali ikut tunnel bersama, bukan ditahan layar Wajib VPS
     * oleh id basi). Satu kali baca/tulis pengaturan.
     */
    public static void remapVpsAssignments(Context ctx,
            java.util.Map<String, String> removedToKept,
            java.util.Set<String> validProfileIds) {
        Properties p = loadSettings(ctx);
        boolean changed = false;
        for (int i = 1; i <= SLOT_COUNT; i++) {
            String a = p.getProperty("vps_" + i);
            if (a == null || a.isEmpty() || "none".equals(a)) continue;
            String mapped = removedToKept == null ? null
                    : removedToKept.get(a);
            if (mapped != null) {
                p.setProperty("vps_" + i, mapped);
                changed = true;
            } else if (validProfileIds != null
                    && !validProfileIds.contains(a)) {
                p.remove("vps_" + i);
                changed = true;
            }
        }
        if (changed) saveSettings(ctx, p);
    }

    /** Hapus penetapan slot yang menunjuk profil yang dihapus. */
    public static void clearVpsAssignmentsForProfile(Context ctx,
                                                     String profileId) {
        if (profileId == null || profileId.isEmpty()) return;
        Properties p = loadSettings(ctx);
        boolean changed = false;
        for (int i = 1; i <= SLOT_COUNT; i++) {
            if (profileId.equals(p.getProperty("vps_" + i))) {
                p.remove("vps_" + i);
                changed = true;
            }
        }
        if (changed) saveSettings(ctx, p);
    }

    /** Tunnel untuk slot ini aktif? Menghormati penetapan per slot:
     *  "none" bebas, profil khusus harus profil itu yang terhubung,
     *  bersama memakai tunnel bersama / VPN sistem. */
    public static boolean isTunnelActiveForSlot(Context ctx, int slot) {
        String manual = slotAccountProxy(ctx, slot);
        if (!manual.isEmpty()
                && !"direct".equalsIgnoreCase(manual.trim())) return true;
        String a = slotVpsAssignment(ctx, slot);
        if ("none".equals(a)) return true;
        // Keadaan sehat yang sama dengan kartu status (1.3.9):
        // terhubung + heartbeat segar + IP keluar terverifikasi,
        // untuk profil penetapan slot ini, profil aktif, atau
        // tunnel bersama server yang sama.
        if (!a.isEmpty()) {
            return VpsTunnel.isHealthyForSlot(ctx, slot) || isSystemVpn(ctx);
        }
        return isTunnelActive(ctx)
                || VpsTunnel.hasActiveHealthyProfile(ctx)
                || isSystemVpn(ctx);
    }

    static boolean isSystemVpn(Context ctx) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            for (android.net.Network n : cm.getAllNetworks()) {
                android.net.NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                if (caps != null && caps.hasTransport(
                        android.net.NetworkCapabilities.TRANSPORT_VPN)) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /**
     * True bila tunnel VPS bawaan Bukit aktif (core Xray jalan dan
     * port proxy lokal terbuka) atau perangkat memakai VPN sistem.
     */
    public static boolean isTunnelActive(Context ctx) {
        if (VpsTunnel.isActive(ctx)) return true;
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            for (android.net.Network n : cm.getAllNetworks()) {
                android.net.NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                if (caps != null && caps.hasTransport(
                        android.net.NetworkCapabilities.TRANSPORT_VPN)) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    // ---------- sisa token manual (1.2.0) ----------
    // Platform tidak menampilkan sisa token yang bisa dibaca andal dari web,
    // jadi nilai ini diisi user sendiri. Aplikasi TIDAK mengarang angka.

    /** Teks sisa token isian user (mis. "31B"), atau "" bila belum diisi. */
    public static String slotToken(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("token_" + slot);
        return v == null ? "" : v;
    }

    /** Persen sisa token 0-100 untuk progress bar, atau -1 bila tidak diketahui. */
    public static int slotTokenPercent(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("tokenPct_" + slot);
        if (v != null) {
            try {
                int i = Integer.parseInt(v);
                if (i >= 0 && i <= 100) return i;
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    public static void setSlotToken(Context ctx, int slot, String token, int percent) {
        Properties p = loadSettings(ctx);
        if (token == null || token.trim().isEmpty()) p.remove("token_" + slot);
        else p.setProperty("token_" + slot, token.trim());
        if (percent < 0 || percent > 100) p.remove("tokenPct_" + slot);
        else p.setProperty("tokenPct_" + slot, String.valueOf(percent));
        saveSettings(ctx, p);
    }

    public static String[] allTokens(Context ctx) {
        Properties p = loadSettings(ctx);
        String[] out = new String[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            String v = p.getProperty("token_" + i);
            out[i] = v == null ? "" : v;
        }
        return out;
    }

    public static int[] allTokenPercents(Context ctx) {
        Properties p = loadSettings(ctx);
        int[] out = new int[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            out[i] = -1;
            String v = p.getProperty("tokenPct_" + i);
            if (v != null) {
                try {
                    int x = Integer.parseInt(v);
                    if (x >= 0 && x <= 100) out[i] = x;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return out;
    }

    // ---------- foto profil slot (1.2.0) ----------
    // File state/avatar_N.img (JPEG/PNG hasil unduhan scrape atau pilihan
    // galeri user). Foto manual tidak ditimpa hasil scrape.

    public static File avatarFile(Context ctx, int slot) {
        return new File(stateDir(ctx), "avatar_" + slot + ".img");
    }

    public static boolean hasAvatar(Context ctx, int slot) {
        File f = avatarFile(ctx, slot);
        return f.exists() && f.length() > 0;
    }

    public static boolean isAvatarManual(Context ctx, int slot) {
        return "1".equals(loadSettings(ctx).getProperty("avatarManual_" + slot));
    }

    /** Simpan foto pilihan user dari galeri (ditandai manual). */
    public static boolean saveAvatarManual(Context ctx, int slot, byte[] bytes) {
        if (!writeBytes(avatarFile(ctx, slot), bytes)) return false;
        Properties p = loadSettings(ctx);
        p.setProperty("avatarManual_" + slot, "1");
        saveSettings(ctx, p);
        return true;
    }

    /** Simpan foto hasil scrape halaman platform; tidak menimpa foto manual. */
    public static boolean saveAvatarScraped(Context ctx, int slot, byte[] bytes) {
        if (isAvatarManual(ctx, slot)) return false;
        return writeBytes(avatarFile(ctx, slot), bytes);
    }

    public static void deleteAvatar(Context ctx, int slot) {
        File f = avatarFile(ctx, slot);
        if (f.exists()) f.delete();
        Properties p = loadSettings(ctx);
        p.remove("avatarManual_" + slot);
        saveSettings(ctx, p);
    }

    private static boolean writeBytes(File f, byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > 5_000_000) return false;
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(bytes);
            out.flush();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Nama profil hasil scrape halaman platform. Dipakai hanya bila slot
     * belum diberi nama manual; nama otomatis boleh diperbarui scrape
     * berikutnya, nama manual user tidak pernah ditimpa.
     */
    public static void setScrapedProfileName(Context ctx, int slot, String name) {
        if (name == null) return;
        String n = name.trim();
        if (n.isEmpty() || n.length() > 60) return;
        Properties p = loadSettings(ctx);
        boolean manual = p.getProperty("name_" + slot) != null
                && !"1".equals(p.getProperty("nameAuto_" + slot));
        if (manual) return;
        p.setProperty("name_" + slot, n);
        p.setProperty("nameAuto_" + slot, "1");
        saveSettings(ctx, p);
    }

    /** Info pemakaian terakhir terlihat di halaman slot (best-effort, berlabel waktu). */
    public static void setUsageInfo(Context ctx, int slot, String info) {
        if (info == null || info.trim().isEmpty() || info.length() > 80) return;
        Properties p = loadSettings(ctx);
        p.setProperty("usage_" + slot, info.trim());
        p.setProperty("usageAt_" + slot, String.valueOf(System.currentTimeMillis()));
        saveSettings(ctx, p);
    }

    public static String usageInfo(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("usage_" + slot);
        return v == null ? "" : v;
    }

    public static long usageInfoAt(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("usageAt_" + slot);
        if (v == null) return 0;
        try { return Long.parseLong(v); } catch (NumberFormatException e) { return 0; }
    }

    // Persen pemakaian hasil scrape teks yang benar-benar tampil di halaman
    // platform (1.2.2). usageRemain_=1 berarti persen SISA, 0 berarti persen
    // TERPAKAI. -1 = tidak ada data persen dari halaman.
    public static void setUsagePercent(Context ctx, int slot, int percent,
                                       boolean remaining, String info) {
        setUsagePercent(ctx, slot, percent, remaining, info, "halaman");
    }

    /** Sumber angka: "sesi" = respons kuota Muse sendiri (1.3.0),
     *  "halaman" = teks persen yang tampil di halaman. */
    public static void setUsagePercent(Context ctx, int slot, int percent,
                                       boolean remaining, String info,
                                       String source) {
        if (percent < 0 || percent > 100) return;
        Properties p = loadSettings(ctx);
        p.setProperty("usagePct_" + slot, String.valueOf(percent));
        p.setProperty("usageRemain_" + slot, remaining ? "1" : "0");
        if (info != null && !info.trim().isEmpty() && info.length() <= 80) {
            p.setProperty("usage_" + slot, info.trim());
        }
        p.setProperty("usageAt_" + slot, String.valueOf(System.currentTimeMillis()));
        p.setProperty("usageSource_" + slot, source == null ? "halaman" : source);
        saveSettings(ctx, p);
    }

    public static String usageSource(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("usageSource_" + slot);
        return v == null ? "" : v;
    }

    public static String[] allUsageSources(Context ctx) {
        Properties p = loadSettings(ctx);
        String[] out = new String[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            String v = p.getProperty("usageSource_" + i);
            out[i] = v == null ? "" : v;
        }
        return out;
    }

    public static int usagePercent(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("usagePct_" + slot);
        if (v != null) {
            try {
                int i = Integer.parseInt(v);
                if (i >= 0 && i <= 100) return i;
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    public static boolean usagePercentIsRemaining(Context ctx, int slot) {
        return "1".equals(loadSettings(ctx).getProperty("usageRemain_" + slot));
    }

    public static int[] allUsagePercents(Context ctx) {
        Properties p = loadSettings(ctx);
        int[] out = new int[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            out[i] = -1;
            String v = p.getProperty("usagePct_" + i);
            if (v != null) {
                try {
                    int x = Integer.parseInt(v);
                    if (x >= 0 && x <= 100) out[i] = x;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return out;
    }

    public static boolean[] allUsageRemaining(Context ctx) {
        Properties p = loadSettings(ctx);
        boolean[] out = new boolean[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            out[i] = "1".equals(p.getProperty("usageRemain_" + i));
        }
        return out;
    }

    // ---------- hapus / reset profil slot (1.2.1) ----------
    // Dashboard menghapus metadata slot + menulis penanda state/reset_N.txt.
    // Sesi login (cookie/localStorage) hanya bisa dibersihkan dari proses
    // slot itu sendiri (data directory suffix-nya sendiri), jadi:
    //  - bila proses slot sedang berjalan, broadcast ACTION_RESET_SLOT
    //    menyuruhnya membersihkan sesi saat itu juga lalu menutup diri;
    //  - bila tidak berjalan, penanda dibaca SlotActivity saat slot dibuka
    //    berikutnya dan sesi dibersihkan SEBELUM halaman dimuat.
    // Slot lain tidak tersentuh. Akun di platformnya sendiri tidak terhapus.

    private static File resetMarkerFile(Context ctx, int slot) {
        return new File(stateDir(ctx), "reset_" + slot + ".txt");
    }

    public static boolean isResetPending(Context ctx, int slot) {
        return resetMarkerFile(ctx, slot).exists();
    }

    public static void clearResetPending(Context ctx, int slot) {
        File f = resetMarkerFile(ctx, slot);
        if (f.exists()) f.delete();
    }

    /**
     * Reset profil slot jadi kosong seperti baru: nama, foto, grup,
     * favorit, sisa token, warna avatar, info pemakaian dihapus, platform
     * kembali ke Muse, status terakhir dibuka dihapus, dan penanda reset
     * ditulis agar sesi login dibersihkan proses slot itu sendiri.
     */
    public static void resetSlotProfile(Context ctx, int slot) {
        Properties p = loadSettings(ctx);
        String[] keys = {"name_", "nameAuto_", "color_", "fav_", "group_",
                "groupColor_", "platform_", "token_", "tokenPct_",
                "avatarManual_", "usage_", "usageAt_", "usagePct_", "usageRemain_", "usageSource_", "vps_",
                "note_", "tz_", "lang_", "region_", "proxy_",
                "cleanVideo_", "cleanVideoState_", "cleanVideoAt_"};
        for (String k : keys) p.remove(k + slot);
        saveSettings(ctx, p);
        File avatar = avatarFile(ctx, slot);
        if (avatar.exists()) avatar.delete();
        File last = new File(stateDir(ctx), "slot" + slot + "_last.txt");
        if (last.exists()) last.delete();
        File cookies = pendingCookiesFile(ctx, slot);
        if (cookies.exists()) cookies.delete();
        File bcast = new File(stateDir(ctx), "slot" + slot + "_bcast.txt");
        if (bcast.exists()) bcast.delete();
        writeText(resetMarkerFile(ctx, slot),
                String.valueOf(System.currentTimeMillis()));
    }

    /** Beri tahu proses slot (bila sedang berjalan) untuk membersihkan sesinya sekarang. */
    public static void sendResetBroadcast(Context ctx, int slot) {
        Intent intent = new Intent(ACTION_RESET_SLOT);
        intent.setPackage(ctx.getPackageName());
        intent.putExtra("slot", slot);
        ctx.sendBroadcast(intent);
    }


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

    // ---------- posisi tombol menu melayang di dalam slot ----------

    /** Geser vertikal (dp) tombol menu slot dari tengah layar; 0 = tengah. */
    public static int dockOffsetDp(Context ctx) {
        String v = readText(new File(stateDir(ctx), "dock_y.txt"));
        if (v != null) {
            try {
                return Integer.parseInt(v.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }

    public static void setDockOffsetDp(Context ctx, int offsetDp) {
        writeText(new File(stateDir(ctx), "dock_y.txt"), String.valueOf(offsetDp));
    }

    // ---------- nama & warna slot ----------

    public static String slotName(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("name_" + slot);
        return (v == null || v.trim().isEmpty()) ? "Akun " + slot : v;
    }

    public static void setSlotName(Context ctx, int slot, String name) {
        Properties p = loadSettings(ctx);
        if (name == null || name.trim().isEmpty()) {
            p.remove("name_" + slot);
            p.remove("nameAuto_" + slot);
        } else {
            p.setProperty("name_" + slot, name.trim());
            p.remove("nameAuto_" + slot); // nama manual: tidak ditimpa scrape
        }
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
        return AVATAR_COLORS[0];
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
        return 0;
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
            idx[i] = 0;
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
        return THEMES[themeIndex(ctx)];
    }

    public static int themeIndex(Context ctx) {
        String v = loadSettings(ctx).getProperty("theme");
        if (v == null) return THEME_BUKIT_PRO; // bawaan sejak 1.2.0
        int i = THEME_BUKIT_PRO;
        try { i = Integer.parseInt(v); } catch (NumberFormatException ignored) {}
        return (i < 0 || i >= THEMES.length) ? THEME_BUKIT_PRO : i;
    }

    /**
     * Migrasi sekali ke 1.2.0: jadikan Bukit Pro tema aktif agar tampilan
     * baru langsung terlihat. Setelah itu user bebas ganti tema lagi di
     * Pengaturan dan pilihannya tidak ditimpa migrasi.
     */
    public static void migrateTheme120(Context ctx) {
        Properties p = loadSettings(ctx);
        if ("1".equals(p.getProperty("theme_migrated_120"))) return;
        p.setProperty("theme", String.valueOf(THEME_BUKIT_PRO));
        p.setProperty("theme_migrated_120", "1");
        saveSettings(ctx, p);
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

    // ---------- favorit & grup ----------

    public static boolean isFavorite(Context ctx, int slot) {
        return "1".equals(loadSettings(ctx).getProperty("fav_" + slot));
    }

    public static void setFavorite(Context ctx, int slot, boolean fav) {
        Properties p = loadSettings(ctx);
        if (fav) p.setProperty("fav_" + slot, "1");
        else p.remove("fav_" + slot);
        saveSettings(ctx, p);
    }

    public static boolean[] allFavorites(Context ctx) {
        Properties p = loadSettings(ctx);
        boolean[] out = new boolean[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            out[i] = "1".equals(p.getProperty("fav_" + i));
        }
        return out;
    }

    /** Nama grup/label slot, atau "" bila tidak ada. */
    public static String slotGroup(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("group_" + slot);
        return v == null ? "" : v;
    }

    public static int groupColorIndex(Context ctx, int slot) {
        String v = loadSettings(ctx).getProperty("groupColor_" + slot);
        if (v != null) {
            try {
                int i = Integer.parseInt(v);
                if (i >= 0 && i < GROUP_COLORS.length) return i;
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }

    public static void setSlotGroup(Context ctx, int slot, String group, int colorIndex) {
        Properties p = loadSettings(ctx);
        if (group == null || group.trim().isEmpty()) {
            p.remove("group_" + slot);
            p.remove("groupColor_" + slot);
        } else {
            p.setProperty("group_" + slot, group.trim());
            p.setProperty("groupColor_" + slot, String.valueOf(colorIndex));
        }
        saveSettings(ctx, p);
    }

    public static String[] allGroups(Context ctx) {
        Properties p = loadSettings(ctx);
        String[] out = new String[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            String v = p.getProperty("group_" + i);
            out[i] = v == null ? "" : v;
        }
        return out;
    }

    public static int[] allGroupColorIndexes(Context ctx) {
        Properties p = loadSettings(ctx);
        int[] out = new int[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) {
            String v = p.getProperty("groupColor_" + i);
            if (v != null) {
                try {
                    int x = Integer.parseInt(v);
                    if (x >= 0 && x < GROUP_COLORS.length) out[i] = x;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return out;
    }

    /** Daftar nama grup unik yang sedang dipakai, terurut abjad. */
    public static List<String> groupNames(Context ctx) {
        List<String> out = new ArrayList<>();
        for (String g : allGroups(ctx)) {
            if (g != null && !g.isEmpty() && !out.contains(g)) out.add(g);
        }
        java.util.Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    // ---------- template broadcast ----------

    public static final class Template {
        public final String name;
        public final String message;
        Template(String n, String m) { name = n; message = m; }
    }

    public static List<Template> templates(Context ctx) {
        Properties p = loadSettings(ctx);
        List<Template> out = new ArrayList<>();
        int n = 0;
        try {
            n = Integer.parseInt(p.getProperty("template_count", "0"));
        } catch (NumberFormatException ignored) {
        }
        for (int i = 0; i < n; i++) {
            String name = p.getProperty("template_" + i + "_name");
            String msg = p.getProperty("template_" + i + "_msg");
            if (name != null && msg != null) out.add(new Template(name, msg));
        }
        return out;
    }

    private static void saveTemplates(Context ctx, List<Template> list) {
        Properties p = loadSettings(ctx);
        // Hapus template lama.
        List<String> remove = new ArrayList<>();
        for (String k : p.stringPropertyNames()) {
            if (k.startsWith("template_")) remove.add(k);
        }
        for (String k : remove) p.remove(k);
        p.setProperty("template_count", String.valueOf(list.size()));
        for (int i = 0; i < list.size(); i++) {
            p.setProperty("template_" + i + "_name", list.get(i).name);
            p.setProperty("template_" + i + "_msg", list.get(i).message);
        }
        saveSettings(ctx, p);
    }

    public static void addTemplate(Context ctx, String name, String message) {
        List<Template> list = templates(ctx);
        list.add(new Template(name.trim(), message));
        saveTemplates(ctx, list);
    }

    public static void removeTemplate(Context ctx, int index) {
        List<Template> list = templates(ctx);
        if (index >= 0 && index < list.size()) {
            list.remove(index);
            saveTemplates(ctx, list);
        }
    }

    // ---------- broadcast ----------

    public static final class Broadcast {
        public final long timestamp;
        public final String message;
        /** Label target untuk ditampilkan, mis. "Semua slot", "Favorit", "Grup Kerja". */
        public final String targetLabel;
        /** Slot yang menjadi target (snapshot saat broadcast dibuat). */
        public final boolean[] targets;
        public final int targetCount;

        Broadcast(long t, String m, String label, boolean[] targets) {
            timestamp = t;
            message = m;
            targetLabel = label;
            this.targets = targets;
            int c = 0;
            for (boolean b : targets) if (b) c++;
            targetCount = c;
        }

        public boolean isTarget(int slot) {
            return slot >= 1 && slot <= SLOT_COUNT && targets[slot];
        }
    }

    private static boolean[] allTargets() {
        boolean[] t = new boolean[SLOT_COUNT + 1];
        for (int i = 1; i <= SLOT_COUNT; i++) t[i] = true;
        return t;
    }

    /**
     * Simpan broadcast baru dengan daftar slot target (snapshot).
     * Format file: baris1 timestamp, baris2 pesan Base64,
     * baris3 label target Base64, baris4 daftar nomor slot target (CSV).
     * File lama 2 baris (versi 1.0.0) dibaca sebagai target semua slot.
     */
    public static long saveBroadcast(Context ctx, String message,
                                     List<Integer> targetSlots, String targetLabel) {
        long ts = System.currentTimeMillis();
        String b64 = Base64.encodeToString(message.getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP);
        String label64 = Base64.encodeToString(
                (targetLabel == null ? "Semua slot" : targetLabel)
                        .getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        StringBuilder csv = new StringBuilder();
        for (int slot : targetSlots) {
            if (csv.length() > 0) csv.append(',');
            csv.append(slot);
        }
        writeText(new File(ctx.getFilesDir(), "broadcast.txt"),
                ts + "\n" + b64 + "\n" + label64 + "\n" + csv);
        return ts;
    }

    public static Broadcast currentBroadcast(Context ctx) {
        String s = readText(new File(ctx.getFilesDir(), "broadcast.txt"));
        if (s == null) return null;
        String[] parts = s.split("\n", 4);
        if (parts.length < 2) return null;
        try {
            long ts = Long.parseLong(parts[0].trim());
            String msg = new String(Base64.decode(parts[1].trim(), Base64.DEFAULT),
                    StandardCharsets.UTF_8);
            if (parts.length < 4) {
                return new Broadcast(ts, msg, "Semua slot", allTargets());
            }
            String label = new String(Base64.decode(parts[2].trim(), Base64.DEFAULT),
                    StandardCharsets.UTF_8);
            boolean[] targets = new boolean[SLOT_COUNT + 1];
            for (String tok : parts[3].trim().split(",")) {
                if (tok.isEmpty()) continue;
                int slot = Integer.parseInt(tok.trim());
                if (slot >= 1 && slot <= SLOT_COUNT) targets[slot] = true;
            }
            return new Broadcast(ts, msg, label, targets);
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

    // ---------- backup pengaturan (JSON) ----------

    /** Ekspor pengaturan ke JSON. Sesi login TIDAK ikut (tetap di data WebView slot). */
    public static String exportSettingsJson(Context ctx) throws Exception {
        Properties p = loadSettings(ctx);
        JSONObject root = new JSONObject();
        root.put("app", "Bukit Manager");
        root.put("backupVersion", 2);
        root.put("exportedAt", System.currentTimeMillis());
        root.put("theme", themeIndex(ctx));
        JSONArray slots = new JSONArray();
        for (int i = 1; i <= SLOT_COUNT; i++) {
            JSONObject o = new JSONObject();
            o.put("slot", i);
            String name = p.getProperty("name_" + i);
            if (name != null) o.put("name", name);
            String color = p.getProperty("color_" + i);
            if (color != null) o.put("color", Integer.parseInt(color));
            if ("1".equals(p.getProperty("fav_" + i))) o.put("favorite", true);
            String group = p.getProperty("group_" + i);
            if (group != null && !group.isEmpty()) {
                o.put("group", group);
                o.put("groupColor", groupColorIndex(ctx, i));
            }
            int platform = slotPlatform(ctx, i);
            if (platform != PLATFORM_MUSE) o.put("platform", platform);
            String token = p.getProperty("token_" + i);
            if (token != null && !token.isEmpty()) o.put("token", token);
            int tokenPct = slotTokenPercent(ctx, i);
            if (tokenPct >= 0) o.put("tokenPercent", tokenPct);
            String vps = p.getProperty("vps_" + i);
            if (vps != null && !vps.isEmpty()) o.put("vps", vps);
            String note = p.getProperty("note_" + i);
            if (note != null && !note.isEmpty()) o.put("note", note);
            String tz = p.getProperty("tz_" + i);
            if (tz != null && !tz.isEmpty()) o.put("timezone", tz);
            String lang = p.getProperty("lang_" + i);
            if (lang != null && !lang.isEmpty()) o.put("language", lang);
            if ("1".equals(p.getProperty("region_" + i))) {
                o.put("regionAuto", true);
            }
            String proxy = p.getProperty("proxy_" + i);
            if (proxy != null && !proxy.isEmpty()) {
                // Kredensial proxy TIDAK ikut backup (disamarkan).
                o.put("accountProxy", AccountProxyRelay.masked(proxy));
            }
            if (o.length() > 1) slots.put(o);
        }
        root.put("slots", slots);
        JSONArray tpls = new JSONArray();
        for (Template t : templates(ctx)) {
            JSONObject o = new JSONObject();
            o.put("name", t.name);
            o.put("message", t.message);
            tpls.put(o);
        }
        root.put("templates", tpls);
        return root.toString(2);
    }

    /** Validasi ringan sebelum impor menimpa pengaturan. */
    public static boolean isValidBackup(String json) {
        try {
            JSONObject root = new JSONObject(json);
            return "Bukit Manager".equals(root.optString("app"))
                    && root.has("slots");
        } catch (Exception e) {
            return false;
        }
    }

    /** Impor pengaturan dari JSON backup (menimpa nama/warna/favorit/grup/template/tema). */
    public static void importSettingsJson(Context ctx, String json) throws Exception {
        JSONObject root = new JSONObject(json);
        if (!"Bukit Manager".equals(root.optString("app")) || !root.has("slots")) {
            throw new IllegalArgumentException("Format backup tidak dikenali");
        }
        Properties p = loadSettings(ctx);
        // Bersihkan kunci yang akan ditimpa.
        List<String> remove = new ArrayList<>();
        for (String k : p.stringPropertyNames()) {
            if (k.startsWith("name_") || k.startsWith("color_") || k.startsWith("fav_")
                    || k.startsWith("group_") || k.startsWith("groupColor_")
                    || k.startsWith("platform_") || k.startsWith("token_")
                    || k.startsWith("tokenPct_") || k.startsWith("vps_")
                    || k.startsWith("note_") || k.startsWith("tz_")
                    || k.startsWith("lang_") || k.startsWith("region_")
                    || k.startsWith("proxy_")
                    || k.startsWith("template_") || k.equals("theme")) {
                remove.add(k);
            }
        }
        for (String k : remove) p.remove(k);
        int theme = root.optInt("theme", THEME_BUKIT_PRO);
        if (theme >= 0 && theme < THEMES.length) {
            p.setProperty("theme", String.valueOf(theme));
            p.setProperty("theme_migrated_120", "1");
        }
        JSONArray slots = root.optJSONArray("slots");
        if (slots != null) {
            for (int i = 0; i < slots.length(); i++) {
                JSONObject o = slots.optJSONObject(i);
                if (o == null) continue;
                int slot = o.optInt("slot", 0);
                if (slot < 1 || slot > SLOT_COUNT) continue;
                String name = o.optString("name", "");
                if (!name.isEmpty()) p.setProperty("name_" + slot, name);
                if (o.has("color")) {
                    int c = o.optInt("color", 0);
                    if (c >= 0 && c < AVATAR_COLORS.length) {
                        p.setProperty("color_" + slot, String.valueOf(c));
                    }
                }
                if (o.optBoolean("favorite", false)) {
                    p.setProperty("fav_" + slot, "1");
                }
                String group = o.optString("group", "");
                if (!group.isEmpty()) {
                    p.setProperty("group_" + slot, group);
                    int gc = o.optInt("groupColor", 0);
                    if (gc >= 0 && gc < GROUP_COLORS.length) {
                        p.setProperty("groupColor_" + slot, String.valueOf(gc));
                    }
                }
                int platform = o.optInt("platform", 0);
                if (platform > 0 && platform < PLATFORM_NAMES.length) {
                    p.setProperty("platform_" + slot, String.valueOf(platform));
                }
                String token = o.optString("token", "");
                if (!token.isEmpty()) p.setProperty("token_" + slot, token);
                if (o.has("tokenPercent")) {
                    int pct = o.optInt("tokenPercent", -1);
                    if (pct >= 0 && pct <= 100) {
                        p.setProperty("tokenPct_" + slot, String.valueOf(pct));
                    }
                }
                String vps = o.optString("vps", "");
                if (!vps.isEmpty()) p.setProperty("vps_" + slot, vps);
                String note = o.optString("note", "");
                if (!note.isEmpty()) p.setProperty("note_" + slot, note);
                String tz = o.optString("timezone", "");
                if (!tz.isEmpty()) p.setProperty("tz_" + slot, tz);
                String lang = o.optString("language", "");
                if (!lang.isEmpty()) p.setProperty("lang_" + slot, lang);
                if (o.optBoolean("regionAuto", false)) {
                    p.setProperty("region_" + slot, "1");
                }
                String proxy = o.optString("accountProxy", "");
                // Proxy tersamar dari backup tidak dipulihkan sebagai
                // proxy aktif (kredensialnya memang tidak ikut).
                if (!proxy.isEmpty() && !proxy.contains("***")
                        && AccountProxyRelay.parse(proxy) != null) {
                    p.setProperty("proxy_" + slot, proxy);
                }
            }
        }
        JSONArray tpls = root.optJSONArray("templates");
        List<Template> list = new ArrayList<>();
        if (tpls != null) {
            for (int i = 0; i < tpls.length(); i++) {
                JSONObject o = tpls.optJSONObject(i);
                if (o == null) continue;
                String name = o.optString("name", "");
                String msg = o.optString("message", "");
                if (!name.isEmpty() && !msg.isEmpty()) list.add(new Template(name, msg));
            }
        }
        p.setProperty("template_count", String.valueOf(list.size()));
        for (int i = 0; i < list.size(); i++) {
            p.setProperty("template_" + i + "_name", list.get(i).name);
            p.setProperty("template_" + i + "_msg", list.get(i).message);
        }
        saveSettings(ctx, p);
    }

    // ---------- cek update ----------

    public static long lastUpdateCheck(Context ctx) {
        String v = loadSettings(ctx).getProperty("last_update_check");
        if (v == null) return 0;
        try { return Long.parseLong(v); } catch (NumberFormatException e) { return 0; }
    }

    public static void markUpdateCheck(Context ctx) {
        Properties p = loadSettings(ctx);
        p.setProperty("last_update_check", String.valueOf(System.currentTimeMillis()));
        saveSettings(ctx, p);
    }
}
