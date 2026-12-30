package com.bukit.manager;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Pencari proxy gratis untuk Account Proxy slot (1.3.3), seperti
 * pilihan proxy per akun di Muse Switcher.
 *
 * Sumber: API publik Geonode (proxylist.geonode.com) — daftar proxy
 * HTTP/HTTPS gratis dengan negara, latensi, dan uptime, terurut
 * terakhir diperiksa. Negara diutamakan India, Singapura, Jepang,
 * Belanda, Jerman (masuk akal untuk Muse, sama seperti urutan
 * reshuffle config VPS). Satu permintaan daftar per ketuk (daftar
 * di-cache 10 menit di memori), lalu kandidat diuji satu per satu
 * benar-benar menjangkau muse.ai lewat proxy itu; yang lolos
 * diisikan ke kolom Account Proxy. Tidak ada proxy karangan: hanya
 * baris yang terbaca dari API dan lolos uji yang dipakai.
 *
 * Peringatan jujur juga tampil di UI: proxy gratis pihak ketiga
 * bisa lambat/tidak stabil dan lalu lintas melewati server orang
 * lain. Config VPS Serendib tetap pilihan utama.
 */
public final class FreeProxyFinder {

    private FreeProxyFinder() { }

    public interface Callback {
        void onProgress(String message);
        void onFound(String proxyUrl, String detail);
        void onFailed(String message);
    }

    static final String[] COUNTRIES = {"IN", "SG", "JP", "NL", "DE"};
    static final String[] COUNTRY_NAMES = {
            "India", "Singapura", "Jepang", "Belanda", "Jerman"};
    private static final int MAX_TESTS = 12;
    private static final long CACHE_MS = 10 * 60 * 1000L;

    static final class Candidate {
        String ip;
        int port;
        String country;
        int latencyMs;
        double upTime;

        String url() {
            return "http://" + ip + ":" + port;
        }
    }

    // Cache daftar per negara agar ketuk berulang/reshuffle tidak
    // membebani API: satu permintaan per negara per 10 menit.
    private static final java.util.Map<String, List<Candidate>> CACHE =
            new java.util.HashMap<>();
    private static final java.util.Map<String, Long> CACHE_AT =
            new java.util.HashMap<>();
    private static int countryCursor = 0;

    /**
     * Cari satu proxy gratis yang lolos uji muse.ai.
     * excludeUrl = proxy yang sedang terisi (reshuffle harus
     * memberi yang berbeda). Berjalan di thread latar; callback
     * dipanggil di thread utama.
     */
    public static void find(String excludeUrl, Callback cb) {
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String lastError = "";
            // Coba negara berurutan mulai dari kursor, supaya
            // reshuffle berikutnya tidak selalu negara yang sama.
            for (int round = 0; round < COUNTRIES.length; round++) {
                int ci = (countryCursor + round) % COUNTRIES.length;
                String cc = COUNTRIES[ci];
                try {
                    main.post(() -> cb.onProgress(
                            "Mengambil daftar proxy gratis "
                                    + COUNTRY_NAMES[ci] + " (Geonode)\u2026"));
                    List<Candidate> list = fetchCountry(cc);
                    if (list.isEmpty()) {
                        lastError = "daftar " + COUNTRY_NAMES[ci]
                                + " kosong";
                        continue;
                    }
                    List<Candidate> order = shuffledTopHalf(list);
                    int tested = 0;
                    for (Candidate c : order) {
                        if (tested >= MAX_TESTS) break;
                        if (c.url().equals(excludeUrl)) continue;
                        tested++;
                        int n = tested;
                        main.post(() -> cb.onProgress(
                                "Menguji proxy " + COUNTRY_NAMES[ci]
                                        + " " + c.ip + ":" + c.port
                                        + " ke muse.ai ("
                                        + n + "/" + MAX_TESTS + ")\u2026"));
                        String result = testViaProxy(c);
                        if (result == null) {
                            countryCursor = ci;
                            String detail = COUNTRY_NAMES[ci]
                                    + " \u2022 latensi daftar "
                                    + c.latencyMs + " ms \u2022 lolos uji "
                                    + "muse.ai";
                            main.post(() -> cb.onFound(c.url(), detail));
                            return;
                        }
                        lastError = c.ip + ":" + c.port + " " + result;
                    }
                    lastError = MAX_TESTS + " proxy "
                            + COUNTRY_NAMES[ci]
                            + " gagal uji muse.ai (terakhir: "
                            + lastError + ")";
                } catch (Exception e) {
                    lastError = "daftar " + COUNTRY_NAMES[ci]
                            + " gagal diambil: " + e.getMessage();
                }
            }
            String msg = "Tidak ada proxy gratis yang lolos uji "
                    + "muse.ai saat ini. " + lastError
                    + ". Coba lagi nanti, atau pakai config VPS "
                    + "Serendib di tab VPS (pilihan utama).";
            main.post(() -> cb.onFailed(msg));
        }, "bukit-free-proxy").start();
    }

    /** Acak separuh latensi terkecil: cepat tapi reshuffle berbeda. */
    static List<Candidate> shuffledTopHalf(List<Candidate> list) {
        List<Candidate> sorted = new ArrayList<>(list);
        sorted.sort((a, b) -> Integer.compare(a.latencyMs, b.latencyMs));
        int half = Math.max(1, sorted.size() / 2);
        List<Candidate> top = new ArrayList<>(sorted.subList(0, half));
        Collections.shuffle(top, new Random());
        top.addAll(sorted.subList(half, sorted.size()));
        return top;
    }

    private static List<Candidate> fetchCountry(String cc) throws Exception {
        synchronized (CACHE) {
            List<Candidate> cached = CACHE.get(cc);
            Long at = CACHE_AT.get(cc);
            if (cached != null && at != null
                    && System.currentTimeMillis() - at < CACHE_MS) {
                return cached;
            }
        }
        String url = "https://proxylist.geonode.com/api/proxy-list"
                + "?limit=100&page=1&sort_by=lastChecked&sort_type=desc"
                + "&protocols=http%2Chttps&country=" + cc;
        HttpURLConnection conn = (HttpURLConnection)
                new URL(url).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        // API Geonode menolak permintaan tanpa User-Agent browser.
        conn.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 "
                        + "(KHTML, like Gecko) Chrome/120.0 Mobile "
                        + "Safari/537.36");
        int code = conn.getResponseCode();
        if (code != 200) {
            throw new Exception("HTTP " + code + " dari Geonode");
        }
        String body = readAll(conn.getInputStream());
        List<Candidate> out = parseGeonode(body, cc);
        synchronized (CACHE) {
            CACHE.put(cc, out);
            CACHE_AT.put(cc, System.currentTimeMillis());
        }
        return out;
    }

    /** Parse JSON Geonode; hanya baris ip/port valid yang diambil. */
    static List<Candidate> parseGeonode(String body, String cc)
            throws Exception {
        List<Candidate> out = new ArrayList<>();
        JSONArray data = new JSONObject(body).optJSONArray("data");
        if (data == null) return out;
        for (int i = 0; i < data.length(); i++) {
            JSONObject r = data.optJSONObject(i);
            if (r == null) continue;
            String ip = r.optString("ip", "").trim();
            int port;
            try {
                port = Integer.parseInt(r.optString("port", "0").trim());
            } catch (NumberFormatException e) {
                continue;
            }
            if (ip.isEmpty() || port <= 0 || port > 65535) continue;
            Candidate c = new Candidate();
            c.ip = ip;
            c.port = port;
            c.country = r.optString("country", cc);
            c.latencyMs = (int) Math.round(r.optDouble("latency", 9999));
            c.upTime = r.optDouble("upTime", 0);
            out.add(c);
        }
        return out;
    }

    /**
     * Uji kandidat: halaman muse.ai harus 200 lewat proxy dan
     * /api/session harus menjawab (200/401/403 JSON = terjangkau,
     * sama seperti kriteria uji tunnel). Null = lolos.
     */
    private static String testViaProxy(Candidate c) {
        Proxy proxy = new Proxy(Proxy.Type.HTTP,
                new InetSocketAddress(c.ip, c.port));
        try {
            int home = probe(proxy, "https://muse.ai/");
            if (home != 200) return "halaman Muse HTTP " + home;
            int session = probe(proxy, "https://muse.ai/api/session");
            if (session == 200 || session == 401 || session == 403) {
                return null;
            }
            return "/api/session HTTP " + session;
        } catch (Exception e) {
            String m = e.getMessage();
            return "gagal terhubung"
                    + (m == null ? "" : " (" + m + ")");
        }
    }

    private static int probe(Proxy proxy, String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection)
                new URL(url).openConnection(proxy);
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(8000);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 "
                        + "(KHTML, like Gecko) Chrome/120.0 Mobile "
                        + "Safari/537.36");
        int code = conn.getResponseCode();
        try {
            InputStream in = code >= 400
                    ? conn.getErrorStream() : conn.getInputStream();
            if (in != null) in.close();
        } catch (Exception ignored) {
        }
        conn.disconnect();
        return code;
    }

    private static String readAll(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }
}
