package com.bukit.manager;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Profil VPS (gaya Gemuse): impor tautan vmess:// dan vless://,
 * parse + validasi, simpan terenkripsi AES-GCM dengan kunci Android
 * Keystore. Sejak 1.2.4 core Xray resmi ditanam di APK (lihat
 * VpsTunnel/XrayConfig), jadi profil terhubung langsung dari dalam
 * Bukit Manager tanpa aplikasi tunnel lain.
 */
public final class VpsProfile {

    public String id = UUID.randomUUID().toString();
    public String name = "";
    public String protocol = "";      // vmess | vless
    public String host = "";
    public int port = 0;
    public String uuid = "";
    public String transport = "tcp";  // tcp | ws | grpc | httpupgrade | xhttp
    public String security = "none";  // none | tls | reality
    public String path = "";
    public String hostHeader = "";
    public String sni = "";
    public String flow = "";
    public String publicKey = "";   // REALITY pbk
    public String shortId = "";     // REALITY sid
    public String spiderX = "";     // REALITY spx
    public String fingerprint = ""; // fp (tls/reality)
    public String alpn = "";
    public String encryption = "";  // vless encryption
    public String cipher = "";      // vmess scy
    public int alterId = 0;         // vmess aid
    public String headerType = "";  // tcp header type (http)
    public String mode = "";        // xhttp mode
    public boolean allowInsecure = false;
    public String pinnedPeerCertSha256 = ""; // pcs (pengganti allowInsecure)
    public String verifyPeerCertByName = ""; // vcn (pengganti allowInsecure)
    public String link = "";          // tautan asli (rahasia, terenkripsi saat disimpan)

    /**
     * Kunci server untuk dedupe (1.3.9): protokol + host + port.
     * Nama profil, host header/SNI, UUID, dan isi tautan TIDAK ikut,
     * karena config gratis server yang sama sering datang lagi
     * dengan nama/host header berbeda (mis. VMess India 63 ms dan
     * 68 ms sama-sama 152.67.8.205:80) dan dulu menumpuk jadi dua
     * profil yang statusnya bertabrakan.
     */
    public String serverKey() {
        String h = host == null ? "" : host.trim().toLowerCase(Locale.ROOT);
        while (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        String proto = protocol == null ? ""
                : protocol.trim().toLowerCase(Locale.ROOT);
        return proto + "://" + h + ":" + port;
    }

    public boolean sameServer(VpsProfile other) {
        return other != null && serverKey().equals(other.serverKey());
    }

    /** Profil tersimpan dengan server sama seperti kandidat, atau null. */
    public static VpsProfile findSameServer(StoreData data,
                                            VpsProfile candidate) {
        if (data == null || candidate == null) return null;
        for (VpsProfile p : data.profiles) {
            if (p.sameServer(candidate)) return p;
        }
        return null;
    }

    /**
     * Tambah profil hanya bila servernya belum ada; bila sudah ada,
     * pakai profil lama itu (impor/reshuffle tidak membuat duplikat).
     * Mengembalikan profil yang dipakai (lama atau baru).
     */
    public static VpsProfile addOrReuse(StoreData data,
                                        VpsProfile candidate) {
        VpsProfile existing = findSameServer(data, candidate);
        if (existing != null) return existing;
        data.profiles.add(candidate);
        return candidate;
    }

    /**
     * Bersihkan profil duplikat server sama (1.3.9). Satu profil
     * dipertahankan per server: skor tertinggi menang (pemanggil
     * memberi skor dari keadaan tunnel: sehat/aktif paling tinggi),
     * seri = yang lebih dulu tersimpan. activeId diarahkan ke
     * profil yang dipertahankan. Mengembalikan peta id terhapus ->
     * id yang dipertahankan, agar penetapan slot bisa diarahkan.
     */
    public static Map<String, String> dedupeByServer(
            StoreData data, Map<String, Integer> scoreById) {
        Map<String, String> removedToKept = new LinkedHashMap<>();
        if (data == null) return removedToKept;
        Map<String, VpsProfile> keptByKey = new LinkedHashMap<>();
        List<VpsProfile> kept = new ArrayList<>();
        for (VpsProfile p : data.profiles) {
            String key = p.serverKey();
            VpsProfile keptProfile = keptByKey.get(key);
            if (keptProfile == null) {
                keptByKey.put(key, p);
                kept.add(p);
                continue;
            }
            int scoreNew = scoreById == null ? 0
                    : scoreById.getOrDefault(p.id, 0);
            int scoreKept = scoreById == null ? 0
                    : scoreById.getOrDefault(keptProfile.id, 0);
            if (scoreNew > scoreKept) {
                removedToKept.put(keptProfile.id, p.id);
                kept.set(kept.indexOf(keptProfile), p);
                keptByKey.put(key, p);
            } else {
                removedToKept.put(p.id, keptProfile.id);
            }
        }
        if (!removedToKept.isEmpty()) {
            data.profiles.clear();
            data.profiles.addAll(kept);
            String mappedActive = removedToKept.get(data.activeId);
            if (mappedActive != null) data.activeId = mappedActive;
        }
        boolean activeExists = false;
        for (VpsProfile p : data.profiles) {
            if (p.id.equals(data.activeId)) activeExists = true;
        }
        if (!activeExists) {
            data.activeId = data.profiles.isEmpty()
                    ? "" : data.profiles.get(0).id;
        }
        return removedToKept;
    }

    public String summary() {
        StringBuilder sb = new StringBuilder();
        sb.append(protocol.toUpperCase()).append(" • ").append(host)
                .append(":").append(port)
                .append(" • ").append(transport.toUpperCase());
        if (!"none".equals(security)) sb.append(" + ").append(security.toUpperCase());
        if (!flow.isEmpty()) sb.append(" • ").append(flow);
        return sb.toString();
    }

    // ---------------- parse + validasi ----------------

    public static VpsProfile parse(String raw) throws Exception {
        if (raw == null) throw new Exception("Tautan kosong.");
        String link = raw.trim();
        // Ambil baris pertama yang tampak seperti tautan vmess/vless.
        for (String line : link.split("\\s+")) {
            String l = line.trim();
            if (l.startsWith("vmess://") || l.startsWith("vless://")) {
                link = l;
                break;
            }
        }
        if (link.startsWith("vless://")) return parseVless(link);
        if (link.startsWith("vmess://")) return parseVmess(link);
        throw new Exception("Tautan harus diawali vmess:// atau vless://.");
    }

    private static VpsProfile parseVless(String link) throws Exception {
        URI uri;
        try {
            uri = new URI(link);
        } catch (Exception e) {
            throw new Exception("Format tautan VLESS tidak valid.");
        }
        VpsProfile p = new VpsProfile();
        p.protocol = "vless";
        p.link = link;
        p.uuid = uri.getUserInfo() == null ? "" : uri.getUserInfo().trim();
        p.host = uri.getHost() == null ? "" : uri.getHost().trim();
        p.port = uri.getPort();
        Map<String, String> q = query(uri.getRawQuery());
        p.transport = normTransport(first(q, "type", "net"));
        p.security = normSecurity(q.get("security"));
        p.path = decode(first(q, "path", "servicename"));
        p.hostHeader = decode(q.get("host"));
        p.sni = decode(first(q, "sni", "peer"));
        p.flow = decode(q.get("flow"));
        p.publicKey = decode(q.get("pbk"));
        p.shortId = decode(q.get("sid"));
        p.spiderX = decode(q.get("spx"));
        p.fingerprint = decode(q.get("fp"));
        p.alpn = decode(q.get("alpn"));
        p.encryption = decode(q.get("encryption"));
        p.headerType = decode(q.get("headertype"));
        p.mode = decode(q.get("mode"));
        parseTlsVerify(p, q);
        p.name = decode(uri.getFragment());
        validate(p);
        if (p.name.isEmpty()) p.name = "VLESS " + p.host;
        return p;
    }

    private static VpsProfile parseVmess(String link) throws Exception {
        String body = link.substring("vmess://".length()).trim();
        VpsProfile p = new VpsProfile();
        p.protocol = "vmess";
        p.link = link;
        // Format baru: vmess://uuid@host:port?query#nama (seperti VLESS).
        if (body.contains("@")) {
            URI uri;
            try {
                uri = new URI(link);
            } catch (Exception e) {
                throw new Exception("Format tautan VMess tidak valid.");
            }
            p.uuid = uri.getUserInfo() == null ? "" : uri.getUserInfo().trim();
            p.host = uri.getHost() == null ? "" : uri.getHost().trim();
            p.port = uri.getPort();
            Map<String, String> q = query(uri.getRawQuery());
            p.transport = normTransport(first(q, "type", "net"));
            p.security = normSecurity(q.get("security"));
            p.path = decode(first(q, "path", "servicename"));
            p.hostHeader = decode(q.get("host"));
            p.sni = decode(first(q, "sni", "peer"));
            p.fingerprint = decode(q.get("fp"));
            p.alpn = decode(q.get("alpn"));
            p.cipher = decode(q.get("scy"));
            p.headerType = decode(q.get("headertype"));
            p.mode = decode(q.get("mode"));
            parseTlsVerify(p, q);
            try { p.alterId = Integer.parseInt(decode(q.get("aid"))); }
            catch (Exception ignored) { }
            p.name = decode(uri.getFragment());
        } else {
            // Format klasik: vmess:// + base64 JSON.
            String json;
            try {
                String b64 = body.replace('-', '+').replace('_', '/');
                while (b64.length() % 4 != 0) b64 += "=";
                json = new String(Base64.decode(b64, Base64.DEFAULT),
                        StandardCharsets.UTF_8);
            } catch (Exception e) {
                throw new Exception("Tautan VMess bukan base64 JSON yang valid.");
            }
            JSONObject o;
            try {
                o = new JSONObject(json);
            } catch (Exception e) {
                throw new Exception("Isi tautan VMess bukan JSON yang valid.");
            }
            p.name = o.optString("ps", "").trim();
            p.host = o.optString("add", "").trim();
            p.port = o.optInt("port", 0);
            if (p.port == 0) {
                try {
                    p.port = Integer.parseInt(o.optString("port", "0").trim());
                } catch (Exception ignored) {
                }
            }
            p.uuid = o.optString("id", "").trim();
            p.transport = normTransport(o.optString("net", "tcp"));
            String tls = o.optString("tls", "").trim().toLowerCase();
            p.security = normSecurity(tls.isEmpty() ? o.optString("security", "") : tls);
            p.path = o.optString("path", "").trim();
            p.hostHeader = o.optString("host", "").trim();
            p.sni = o.optString("sni", "").trim();
            if (p.sni.isEmpty() && "tls".equals(p.security)) p.sni = p.hostHeader;
            p.alterId = o.optInt("aid", 0);
            p.cipher = o.optString("scy", "").trim();
            p.headerType = o.optString("type", "").trim().toLowerCase();
            p.fingerprint = o.optString("fp", "").trim();
            p.alpn = o.optString("alpn", "").trim();
            p.allowInsecure = o.optBoolean("allowInsecure", false)
                    || o.optBoolean("insecure", false)
                    || "1".equals(o.optString("insecure", ""));
            p.pinnedPeerCertSha256 = o.optString("pcs",
                    o.optString("pinnedPeerCertSha256", "")).trim();
            p.verifyPeerCertByName = o.optString("vcn",
                    o.optString("verifyPeerCertByName", "")).trim();
        }
        validate(p);
        if (p.name.isEmpty()) p.name = "VMess " + p.host;
        return p;
    }

    private static boolean truthy(String v) {
        if (v == null) return false;
        v = decode(v);
        return "1".equals(v) || "true".equalsIgnoreCase(v);
    }

    /** Baca insecure/allowInsecure + pcs/vcn dari query tautan (1.3.14). */
    private static void parseTlsVerify(VpsProfile p, Map<String, String> q) {
        p.allowInsecure = truthy(q.get("allowinsecure"))
                || truthy(q.get("insecure"));
        p.pinnedPeerCertSha256 = decode(first(q, "pcs",
                "pinnedpeercertsha256"));
        p.verifyPeerCertByName = decode(first(q, "vcn",
                "verifypeercertbyname"));
    }

    private static void validate(VpsProfile p) throws Exception {
        if (p.host.isEmpty()) throw new Exception("Host server kosong di tautan.");
        if (p.port < 1 || p.port > 65535) {
            throw new Exception("Port server tidak valid: " + p.port + ".");
        }
        if (p.uuid.isEmpty()) throw new Exception("UUID kosong di tautan.");
        try {
            UUID.fromString(p.uuid);
        } catch (Exception e) {
            throw new Exception("UUID di tautan tidak berbentuk UUID yang valid.");
        }
        if ("reality".equals(p.security) && p.publicKey.isEmpty()) {
            throw new Exception("Tautan REALITY tanpa public key (pbk). "
                    + "Minta tautan lengkap dari penyedia.");
        }
        if ("vless".equals(p.protocol) && "none".equals(p.security)
                && "tcp".equals(p.transport)) {
            throw new Exception("VLESS TCP tanpa TLS/REALITY tidak aman dan "
                    + "ditolak. Minta tautan VLESS dengan security=tls atau reality.");
        }
    }

    private static String normTransport(String t) {
        if (t == null) return "tcp";
        t = t.trim().toLowerCase();
        if (t.isEmpty() || t.equals("tcp") || t.equals("raw")) return "tcp";
        if (t.equals("ws") || t.equals("websocket")) return "ws";
        if (t.equals("grpc")) return "grpc";
        if (t.equals("httpupgrade")) return "httpupgrade";
        if (t.equals("xhttp") || t.equals("splithttp")) return "xhttp";
        return t;
    }

    private static String normSecurity(String s) {
        if (s == null) return "none";
        s = s.trim().toLowerCase();
        if (s.equals("tls")) return "tls";
        if (s.equals("reality")) return "reality";
        return "none";
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) out.put(pair.substring(0, eq).toLowerCase(),
                    pair.substring(eq + 1));
            else if (!pair.isEmpty()) out.put(pair.toLowerCase(), "");
        }
        return out;
    }

    private static String first(Map<String, String> q, String a, String b) {
        String v = q.get(a);
        return v != null && !v.isEmpty() ? v : q.get(b);
    }

    private static String decode(String s) {
        if (s == null) return "";
        try {
            return URLDecoder.decode(s, "UTF-8").trim();
        } catch (Exception e) {
            return s.trim();
        }
    }

    // ---------------- penyimpanan terenkripsi ----------------

    private static final String KEY_ALIAS = "bukit_vps_profiles";
    private static final String FILE_NAME = "vps_profiles.enc";

    public static final class StoreData {
        public final List<VpsProfile> profiles = new ArrayList<>();
        public String activeId = "";
    }

    private static File file(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "state");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, FILE_NAME);
    }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(KEY_ALIAS, null))
                    .getSecretKey();
        }
        KeyGenerator gen = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return gen.generateKey();
    }

    public static StoreData load(Context ctx) {
        StoreData data = new StoreData();
        File f = file(ctx);
        if (!f.exists()) return data;
        try {
            byte[] all = readAll(f);
            if (all.length < 13) return data;
            byte[] iv = new byte[12];
            System.arraycopy(all, 0, iv, 0, 12);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            byte[] plain = cipher.doFinal(all, 12, all.length - 12);
            JSONObject root = new JSONObject(
                    new String(plain, StandardCharsets.UTF_8));
            data.activeId = root.optString("active", "");
            JSONArray arr = root.optJSONArray("profiles");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    VpsProfile p = new VpsProfile();
                    p.id = o.optString("id", p.id);
                    p.name = o.optString("name", "");
                    p.protocol = o.optString("protocol", "");
                    p.host = o.optString("host", "");
                    p.port = o.optInt("port", 0);
                    p.uuid = o.optString("uuid", "");
                    p.transport = o.optString("transport", "tcp");
                    p.security = o.optString("security", "none");
                    p.path = o.optString("path", "");
                    p.hostHeader = o.optString("hostHeader", "");
                    p.sni = o.optString("sni", "");
                    p.flow = o.optString("flow", "");
                    p.link = o.optString("link", "");
                    p.publicKey = o.optString("publicKey", "");
                    p.shortId = o.optString("shortId", "");
                    p.spiderX = o.optString("spiderX", "");
                    p.fingerprint = o.optString("fingerprint", "");
                    p.alpn = o.optString("alpn", "");
                    p.encryption = o.optString("encryption", "");
                    p.cipher = o.optString("cipher", "");
                    p.alterId = o.optInt("alterId", 0);
                    p.headerType = o.optString("headerType", "");
                    p.mode = o.optString("mode", "");
                    p.allowInsecure = o.optBoolean("allowInsecure", false);
                    p.pinnedPeerCertSha256 =
                            o.optString("pinnedPeerCertSha256", "");
                    p.verifyPeerCertByName =
                            o.optString("verifyPeerCertByName", "");
                    data.profiles.add(p);
                }
            }
        } catch (Exception ignored) {
            // File rusak/kunci hilang: mulai kosong, jangan crash.
            return new StoreData();
        }
        return data;
    }

    public static void save(Context ctx, StoreData data) throws Exception {
        JSONObject root = new JSONObject();
        root.put("active", data.activeId);
        JSONArray arr = new JSONArray();
        for (VpsProfile p : data.profiles) {
            JSONObject o = new JSONObject();
            o.put("id", p.id);
            o.put("name", p.name);
            o.put("protocol", p.protocol);
            o.put("host", p.host);
            o.put("port", p.port);
            o.put("uuid", p.uuid);
            o.put("transport", p.transport);
            o.put("security", p.security);
            o.put("path", p.path);
            o.put("hostHeader", p.hostHeader);
            o.put("sni", p.sni);
            o.put("flow", p.flow);
            o.put("link", p.link);
            o.put("publicKey", p.publicKey);
            o.put("shortId", p.shortId);
            o.put("spiderX", p.spiderX);
            o.put("fingerprint", p.fingerprint);
            o.put("alpn", p.alpn);
            o.put("encryption", p.encryption);
            o.put("cipher", p.cipher);
            o.put("alterId", p.alterId);
            o.put("headerType", p.headerType);
            o.put("mode", p.mode);
            o.put("allowInsecure", p.allowInsecure);
            o.put("pinnedPeerCertSha256", p.pinnedPeerCertSha256);
            o.put("verifyPeerCertByName", p.verifyPeerCertByName);
            arr.put(o);
        }
        root.put("profiles", arr);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = cipher.getIV();
        byte[] enc = cipher.doFinal(
                root.toString().getBytes(StandardCharsets.UTF_8));
        try (FileOutputStream out = new FileOutputStream(file(ctx))) {
            out.write(iv);
            out.write(enc);
        }
    }

    private static byte[] readAll(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int off = 0;
            int n;
            while (off < buf.length && (n = in.read(buf, off, buf.length - off)) > 0) {
                off += n;
            }
            return buf;
        }
    }
}
