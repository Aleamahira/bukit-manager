package com.bukit.manager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pengambil daftar config gratis Serendib Nodes (vpnlk.online) untuk
 * tombol Tambahkan / Reshuffle di halaman VPS (1.2.5).
 *
 * Yang diambil dari sini hanya DAFTAR config India (id halaman config,
 * protokol, ping) dari halaman publik
 * https://vpnlk.online/country/in/vmess dan .../vless — satu
 * permintaan HTTP per ketuk tombol, timeout jelas, tanpa cookie.
 *
 * Tautan config-nya sendiri dilindungi pemeriksaan Turnstile di
 * halaman /config/<id> situs itu (POST /config/<id>/reveal butuh
 * token Turnstile), jadi aplikasi TIDAK melewati pemeriksaan itu:
 * halaman config dibuka di WebView dalam aplikasi, pemeriksaan
 * selesai secara normal di sana, lalu tautan yang tampil dibaca dan
 * diisikan otomatis ke kolom nama + tautan. Tidak ada config
 * karangan: hanya tautan yang benar-benar tampil dari situs.
 */
public final class SerendibFetcher {

    public static final class Entry {
        public final String id;        // id halaman /config/<id>
        public final String protocol;  // vmess | vless
        public final int pingMs;       // -1 bila tidak terbaca
        public final String country;   // kode negara Serendib: in/sg/jp/...

        Entry(String id, String protocol, int pingMs) {
            this(id, protocol, pingMs, "in");
        }

        Entry(String id, String protocol, int pingMs, String country) {
            this.id = id;
            this.protocol = protocol;
            this.pingMs = pingMs;
            this.country = country;
        }

        public String configUrl() {
            return "https://vpnlk.online/config/" + id;
        }

        public String suggestedName() {
            String base = ("vless".equals(protocol) ? "VLESS " : "VMess ")
                    + countryName(country);
            return pingMs > 0 ? base + " \u2022 " + pingMs + " ms" : base;
        }
    }

    private static final Pattern CONFIG_LINK = Pattern.compile(
            "href=\"/config/([a-f0-9]{6,})\"[^>]*>(.*?)</a>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern PING = Pattern.compile("(\\d+)\\s*ms");

    private SerendibFetcher() {
    }

    /**
     * Negara yang daftar config-nya tersedia di Serendib Nodes
     * (diperiksa 30 Des 2026: halaman /country/<kode>/vless berisi
     * config untuk kode-kode ini). Urutan: yang paling relevan
     * untuk Muse dari Indonesia dulu.
     */
    public static final String[] COUNTRIES = {
            "in", "sg", "jp", "kr", "hk", "tw", "th", "vn", "my",
            "ae", "tr", "nl", "de", "gb", "fr", "it", "es", "pl",
            "se", "ch", "at", "be", "cz", "dk", "fi", "ie", "no",
            "pt", "ro", "ua", "za", "us", "ca", "br", "mx", "ar",
            "cl", "co", "pe", "au", "nz"};

    public static String countryName(String code) {
        switch (code == null ? "" : code) {
            case "in": return "India";
            case "sg": return "Singapura";
            case "jp": return "Jepang";
            case "kr": return "Korea Selatan";
            case "hk": return "Hong Kong";
            case "tw": return "Taiwan";
            case "th": return "Thailand";
            case "vn": return "Vietnam";
            case "my": return "Malaysia";
            case "ae": return "Uni Emirat Arab";
            case "tr": return "Turki";
            case "nl": return "Belanda";
            case "de": return "Jerman";
            case "gb": return "Inggris";
            case "fr": return "Prancis";
            case "it": return "Italia";
            case "es": return "Spanyol";
            case "pl": return "Polandia";
            case "se": return "Swedia";
            case "ch": return "Swiss";
            case "at": return "Austria";
            case "be": return "Belgia";
            case "cz": return "Ceko";
            case "dk": return "Denmark";
            case "fi": return "Finlandia";
            case "ie": return "Irlandia";
            case "no": return "Norwegia";
            case "pt": return "Portugal";
            case "ro": return "Rumania";
            case "ua": return "Ukraina";
            case "za": return "Afrika Selatan";
            case "us": return "Amerika Serikat";
            case "ca": return "Kanada";
            case "br": return "Brasil";
            case "mx": return "Meksiko";
            case "ar": return "Argentina";
            case "cl": return "Chile";
            case "co": return "Kolombia";
            case "pe": return "Peru";
            case "au": return "Australia";
            case "nz": return "Selandia Baru";
            default: return code == null ? "" : code.toUpperCase();
        }
    }

    /** Label pemilih negara: bendera + nama. */
    public static String countryLabel(String code) {
        String flag = ConfigSources.flagEmoji(code);
        return (flag.isEmpty() ? "" : flag + " ") + countryName(code);
    }

    /** Daftar config India untuk satu protokol, terurut ping terkecil. */
    public static List<Entry> fetchIndia(String protocol) throws Exception {
        return fetchCountry("in", protocol);
    }

    /** Daftar config satu negara untuk satu protokol, ping terkecil dulu. */
    public static List<Entry> fetchCountry(String country, String protocol)
            throws Exception {
        String url = "https://vpnlk.online/country/" + country + "/" + protocol;
        String html = get(url);
        List<Entry> out = parseList(html, protocol, country);
        if (out.isEmpty()) {
            throw new Exception("Daftar config " + countryName(country) + " "
                    + protocol.toUpperCase()
                    + " kosong/tidak terbaca dari Serendib Nodes "
                    + "(format situs mungkin berubah). Isi manual saja.");
        }
        return out;
    }

    /** Parse daftar dari HTML halaman negara; terurut ping terkecil. */
    public static List<Entry> parseList(String html, String protocol) {
        return parseList(html, protocol, "in");
    }

    public static List<Entry> parseList(String html, String protocol,
                                        String country) {
        List<Entry> out = new ArrayList<>();
        Matcher m = CONFIG_LINK.matcher(html);
        while (m.find()) {
            String id = m.group(1);
            String text = m.group(2).replaceAll("<[^>]+>", " ");
            int ping = -1;
            Matcher pm = PING.matcher(text);
            if (pm.find()) {
                try {
                    ping = Integer.parseInt(pm.group(1));
                } catch (NumberFormatException ignored) {
                }
            }
            boolean dup = false;
            for (Entry e : out) {
                if (e.id.equals(id)) {
                    dup = true;
                    break;
                }
            }
            if (!dup) out.add(new Entry(id, protocol, ping, country));
        }
        Collections.sort(out, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                int pa = a.pingMs < 0 ? Integer.MAX_VALUE : a.pingMs;
                int pb = b.pingMs < 0 ? Integer.MAX_VALUE : b.pingMs;
                return Integer.compare(pa, pb);
            }
        });
        return out;
    }

    /**
     * Pilih satu config acak yang berbeda dari excludeId (mode
     * reshuffle). Mengembalikan null bila daftar hanya berisi config
     * yang sedang dipakai.
     */
    public static Entry pickDifferent(List<Entry> list, String excludeId,
                                      Random random) {
        List<Entry> pool = new ArrayList<>();
        for (Entry e : list) {
            if (excludeId == null || !e.id.equals(excludeId)) pool.add(e);
        }
        if (pool.isEmpty()) return null;
        // Utamakan separuh ping terkecil agar reshuffle tetap dapat
        // server yang layak, bukan yang paling lambat.
        int keep = Math.max(1, (pool.size() + 1) / 2);
        return pool.get(random.nextInt(keep));
    }

    private static String get(String url) throws Exception {
        // Daftar config selalu lewat jalur biasa (1.3.6), tidak
        // pernah lewat proxy tunnel yang sedang diperbaiki.
        HttpURLConnection conn = (HttpURLConnection)
                new URL(url).openConnection(Proxy.NO_PROXY);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android) BukitManager/" + UpdateCheck.CURRENT_VERSION);
        conn.setRequestProperty("Accept", "text/html");
        int code = conn.getResponseCode();
        if (code != 200) {
            throw new Exception("Serendib Nodes menjawab HTTP " + code
                    + ". Coba lagi nanti atau isi manual.");
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
        } finally {
            conn.disconnect();
        }
        return sb.toString();
    }
}
