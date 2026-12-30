package com.bukit.manager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Sumber config gratis cadangan untuk tab VPS (1.3.4), selain
 * Serendib Nodes (sumber utama).
 *
 * Yang dipakai hanya daftar subscription publik yang memang
 * diterbitkan untuk diimpor klien V2Ray/Xray, diambil satu
 * permintaan per ketuk tombol:
 *  - iboxz/free-v2ray-collector: daftar VLESS/VMess terpisah,
 *    diperbarui berkala, remark berisi bendera + kode negara.
 *  - morpheusadam/v2ray-config: bundel "top" teruji berkala,
 *    remark berisi bendera negara.
 *
 * Tidak ada pemeriksaan situs yang dilewati: tautan config memang
 * terbuka di daftar itu. Kandidat disaring protokolnya, dicocokkan
 * negaranya dari remark, dan divalidasi parser profil kita sebelum
 * diisikan. Config gratis = server orang lain; peringatan yang sama
 * seperti Serendib berlaku.
 */
public final class ConfigSources {

    public static final String SOURCE_SERENDIB = "serendib";
    public static final String SOURCE_IBOXZ = "iboxz";
    public static final String SOURCE_MORPHEUS = "morpheus";

    public static final String[] SOURCE_IDS = {
            SOURCE_SERENDIB, SOURCE_IBOXZ, SOURCE_MORPHEUS};
    public static final String[] SOURCE_LABELS = {
            "Serendib Nodes (utama)", "iboxz collector",
            "morpheusadam top"};

    public static String sourceLabel(String id) {
        for (int i = 0; i < SOURCE_IDS.length; i++) {
            if (SOURCE_IDS[i].equals(id)) return SOURCE_LABELS[i];
        }
        return SOURCE_LABELS[0];
    }

    public static final class Pick {
        public final String link;
        public final String name;
        public final String sourceId;

        Pick(String link, String name, String sourceId) {
            this.link = link;
            this.name = name;
            this.sourceId = sourceId;
        }
    }

    private ConfigSources() {
    }

    private static String listUrl(String sourceId, String protocol) {
        if (SOURCE_IBOXZ.equals(sourceId)) {
            return "https://raw.githubusercontent.com/iboxz/"
                    + "free-v2ray-collector/main/main/"
                    + ("vless".equals(protocol) ? "vless" : "vmess")
                    + ".txt";
        }
        // morpheusadam: bundel top campuran, disaring protokolnya.
        return "https://raw.githubusercontent.com/morpheusadam/"
                + "v2ray-config/main/subs/bundles/top.txt";
    }

    /**
     * Ambil satu config dari sumber cadangan. country = kode negara
     * Serendib (in/sg/jp/...); dicocokkan dari remark config. Bila
     * allowAnyCountry dan tidak ada config negara itu, ambil negara
     * mana pun (untuk reshuffle otomatis lintas sumber).
     */
    public static Pick fetchPick(String sourceId, String protocol,
                                 String country, boolean allowAnyCountry,
                                 String excludeLink) throws Exception {
        String text = get(listUrl(sourceId, protocol));
        List<String> lines = parseLines(text, protocol);
        if (lines.isEmpty()) {
            throw new Exception("Daftar config " + sourceLabel(sourceId)
                    + " kosong/tidak terbaca. Coba sumber lain.");
        }
        List<String> pool = filterCountry(lines, country);
        if (pool.isEmpty() && allowAnyCountry) pool = lines;
        if (pool.isEmpty()) {
            throw new Exception("Belum ada config "
                    + SerendibFetcher.countryName(country) + " di "
                    + sourceLabel(sourceId)
                    + " saat ini. Pilih negara lain atau sumber lain.");
        }
        // Acak urutan, lalu ambil kandidat pertama yang valid dan
        // berbeda dari yang sedang dipakai.
        Random random = new Random();
        for (int i = pool.size() - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            String tmp = pool.get(i);
            pool.set(i, pool.get(j));
            pool.set(j, tmp);
        }
        Exception lastError = null;
        for (String link : pool) {
            if (excludeLink != null && excludeLink.equals(link)) continue;
            try {
                VpsProfile parsed = VpsProfile.parse(link);
                String name = ("vless".equals(protocol) ? "VLESS " : "VMess ")
                        + SerendibFetcher.countryName(country)
                        + " (" + sourceLabel(sourceId) + ")";
                if (!matchesCountry(link, country)) {
                    name = ("vless".equals(protocol) ? "VLESS " : "VMess ")
                            + "cadangan (" + sourceLabel(sourceId) + ")";
                }
                parsed.name = name;
                return new Pick(link, name, sourceId);
            } catch (Exception e) {
                lastError = e;
            }
        }
        throw new Exception("Tidak ada config valid yang berbeda di "
                + sourceLabel(sourceId)
                + (lastError == null ? "."
                        : " (" + lastError.getMessage() + ")."));
    }

    /** Baris config satu protokol dari teks subscription. */
    public static List<String> parseLines(String text, String protocol) {
        List<String> out = new ArrayList<>();
        String prefix = protocol + "://";
        for (String raw : text.split("\\n")) {
            String line = raw.trim();
            if (line.startsWith(prefix) && !out.contains(line)) {
                out.add(line);
            }
        }
        return out;
    }

    public static List<String> filterCountry(List<String> lines,
                                             String country) {
        List<String> out = new ArrayList<>();
        for (String line : lines) {
            if (matchesCountry(line, country)) out.add(line);
        }
        return out;
    }

    /**
     * Cocokkan negara dari remark (#...) config: bendera emoji,
     * kode negara dua huruf, atau nama negara Inggris.
     */
    public static boolean matchesCountry(String link, String country) {
        if (country == null || country.isEmpty()) return true;
        String remark = remark(link);
        if (remark.contains(flagEmoji(country))) return true;
        String up = " " + remark.toUpperCase() + " ";
        String code = country.toUpperCase();
        if (up.contains(" " + code + " ") || up.contains(" " + code + "-")
                || up.contains(" " + code + "|")
                || up.contains("-" + code + " ")
                || up.contains("[" + code + "]")) {
            return true;
        }
        String en = englishName(country);
        return !en.isEmpty()
                && remark.toLowerCase().contains(en.toLowerCase());
    }

    public static String remark(String link) {
        int hash = link.indexOf('#');
        if (hash < 0 || hash == link.length() - 1) return "";
        try {
            return URLDecoder.decode(link.substring(hash + 1), "UTF-8");
        } catch (Exception e) {
            return link.substring(hash + 1);
        }
    }

    /** Bendera emoji dari kode negara dua huruf (regional indicator). */
    public static String flagEmoji(String country) {
        if (country == null || country.length() != 2) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 2; i++) {
            char c = Character.toUpperCase(country.charAt(i));
            if (c < 'A' || c > 'Z') return "";
            sb.append(Character.toChars(0x1F1E6 + (c - 'A')));
        }
        return sb.toString();
    }

    private static String englishName(String code) {
        switch (code == null ? "" : code) {
            case "in": return "India";
            case "sg": return "Singapore";
            case "jp": return "Japan";
            case "kr": return "Korea";
            case "hk": return "Hong Kong";
            case "tw": return "Taiwan";
            case "th": return "Thailand";
            case "vn": return "Vietnam";
            case "my": return "Malaysia";
            case "ae": return "Emirates";
            case "tr": return "Turkey";
            case "nl": return "Netherlands";
            case "de": return "Germany";
            case "gb": return "United Kingdom";
            case "fr": return "France";
            case "it": return "Italy";
            case "es": return "Spain";
            case "pl": return "Poland";
            case "se": return "Sweden";
            case "ch": return "Switzerland";
            case "at": return "Austria";
            case "be": return "Belgium";
            case "cz": return "Czech";
            case "dk": return "Denmark";
            case "fi": return "Finland";
            case "ie": return "Ireland";
            case "no": return "Norway";
            case "pt": return "Portugal";
            case "ro": return "Romania";
            case "ua": return "Ukraine";
            case "za": return "South Africa";
            case "us": return "United States";
            case "ca": return "Canada";
            case "br": return "Brazil";
            case "mx": return "Mexico";
            case "ar": return "Argentina";
            case "cl": return "Chile";
            case "co": return "Colombia";
            case "pe": return "Peru";
            case "au": return "Australia";
            case "nz": return "New Zealand";
            default: return "";
        }
    }

    private static String get(String url) throws Exception {
        // Daftar config selalu lewat jalur biasa (1.3.6).
        HttpURLConnection conn = (HttpURLConnection)
                new URL(url).openConnection(Proxy.NO_PROXY);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android) BukitManager/"
                        + UpdateCheck.CURRENT_VERSION);
        conn.setRequestProperty("Accept", "text/plain");
        int code = conn.getResponseCode();
        if (code != 200) {
            throw new Exception("Sumber config menjawab HTTP " + code
                    + ". Coba lagi nanti atau pilih sumber lain.");
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line).append('\n');
                if (sb.length() > 2_000_000) break;
            }
        } finally {
            conn.disconnect();
        }
        return sb.toString();
    }
}
