package com.bukit.manager;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Generator konfigurasi Xray-core dari profil VPS aktif (1.2.4).
 * Inbound lokal: HTTP proxy + SOCKS5 di 127.0.0.1. Outbound: VMess/VLESS
 * sesuai profil (TCP/WS/gRPC/HTTPUpgrade/XHTTP, TLS/REALITY, flow).
 */
public final class XrayConfig {

    public static final int HTTP_PORT = 18080;
    public static final int SOCKS_PORT = 18081;

    private XrayConfig() {
    }

    public static String build(VpsProfile p) throws Exception {
        JSONObject root = new JSONObject();
        JSONObject log = new JSONObject();
        log.put("loglevel", "warning");
        root.put("log", log);

        JSONObject dns = new JSONObject();
        JSONArray dnsServers = new JSONArray();
        // DNS lewat tunnel (detour proxy), bukan jalur langsung:
        // resolusi langsung bisa bocor/mengembalikan alamat yang
        // tidak cocok dengan wilayah server dan membuat halaman
        // Muse error walau IP keluar sudah terbaca negara server.
        for (String addr : new String[]{"1.1.1.1", "8.8.8.8"}) {
            JSONObject server = new JSONObject();
            server.put("address", addr);
            server.put("detour", "proxy");
            dnsServers.put(server);
        }
        dns.put("servers", dnsServers);
        dns.put("queryStrategy", "UseIPv4");
        root.put("dns", dns);

        JSONArray inbounds = new JSONArray();
        JSONObject http = new JSONObject();
        http.put("tag", "http-in");
        http.put("listen", "127.0.0.1");
        http.put("port", HTTP_PORT);
        http.put("protocol", "http");
        JSONObject httpSettings = new JSONObject();
        httpSettings.put("allowTransparent", false);
        http.put("settings", httpSettings);
        http.put("sniffing", sniffing());
        inbounds.put(http);

        JSONObject socks = new JSONObject();
        socks.put("tag", "socks-in");
        socks.put("listen", "127.0.0.1");
        socks.put("port", SOCKS_PORT);
        socks.put("protocol", "socks");
        JSONObject socksSettings = new JSONObject();
        socksSettings.put("auth", "noauth");
        socksSettings.put("udp", true);
        socks.put("settings", socksSettings);
        socks.put("sniffing", sniffing());
        inbounds.put(socks);
        root.put("inbounds", inbounds);

        JSONArray outbounds = new JSONArray();
        outbounds.put(outbound(p));
        JSONObject direct = new JSONObject();
        direct.put("tag", "direct");
        direct.put("protocol", "freedom");
        outbounds.put(direct);
        root.put("outbounds", outbounds);

        JSONObject routing = new JSONObject();
        routing.put("domainStrategy", "IPIfNonMatch");
        JSONArray rules = new JSONArray();
        JSONObject rule = new JSONObject();
        rule.put("type", "field");
        JSONArray inboundTags = new JSONArray();
        inboundTags.put("http-in");
        inboundTags.put("socks-in");
        rule.put("inboundTag", inboundTags);
        rule.put("outboundTag", "proxy");
        rules.put(rule);
        routing.put("rules", rules);
        root.put("routing", routing);

        return root.toString();
    }

    private static JSONObject sniffing() throws Exception {
        JSONObject sniffing = new JSONObject();
        sniffing.put("enabled", true);
        JSONArray dest = new JSONArray();
        dest.put("http");
        dest.put("tls");
        dest.put("quic");
        sniffing.put("destOverride", dest);
        sniffing.put("routeOnly", false);
        return sniffing;
    }

    private static JSONObject outbound(VpsProfile p) throws Exception {
        JSONObject out = new JSONObject();
        out.put("tag", "proxy");
        out.put("protocol", p.protocol);

        // Xray-core 26: settings datar (vnext sudah dihapus).
        JSONObject settings = new JSONObject();
        settings.put("address", p.host);
        settings.put("port", p.port);
        settings.put("id", p.uuid);
        if ("vmess".equals(p.protocol)) {
            settings.put("alterId", p.alterId);
            settings.put("security", p.cipher.isEmpty() ? "auto" : p.cipher);
        } else {
            settings.put("encryption",
                    p.encryption.isEmpty() ? "none" : p.encryption);
            if (!p.flow.isEmpty()) settings.put("flow", p.flow);
        }
        out.put("settings", settings);

        JSONObject stream = new JSONObject();
        String network = p.transport;
        // Nama jaringan di Xray-core terbaru: tcp->raw, ws, grpc,
        // httpupgrade, xhttp. "tcp" masih diterima sebagai alias.
        stream.put("network", network);
        stream.put("security", p.security);

        if ("tls".equals(p.security)) {
            JSONObject tls = new JSONObject();
            String serverName = !p.sni.isEmpty() ? p.sni
                    : (!p.hostHeader.isEmpty() ? p.hostHeader : p.host);
            tls.put("serverName", serverName);
            tls.put("allowInsecure", p.allowInsecure);
            if (!p.fingerprint.isEmpty()) tls.put("fingerprint", p.fingerprint);
            if (!p.alpn.isEmpty()) {
                JSONArray alpn = new JSONArray();
                for (String a : p.alpn.split(",")) {
                    String v = a.trim();
                    if (!v.isEmpty()) alpn.put(v);
                }
                if (alpn.length() > 0) tls.put("alpn", alpn);
            }
            stream.put("tlsSettings", tls);
        } else if ("reality".equals(p.security)) {
            JSONObject reality = new JSONObject();
            reality.put("serverName", !p.sni.isEmpty() ? p.sni : p.host);
            reality.put("fingerprint",
                    p.fingerprint.isEmpty() ? "chrome" : p.fingerprint);
            reality.put("publicKey", p.publicKey);
            if (!p.shortId.isEmpty()) reality.put("shortId", p.shortId);
            if (!p.spiderX.isEmpty()) reality.put("spiderX", p.spiderX);
            stream.put("realitySettings", reality);
        }

        if ("ws".equals(network)) {
            JSONObject ws = new JSONObject();
            ws.put("path", p.path.isEmpty() ? "/" : p.path);
            if (!p.hostHeader.isEmpty()) {
                JSONObject headers = new JSONObject();
                headers.put("Host", p.hostHeader);
                ws.put("headers", headers);
            }
            stream.put("wsSettings", ws);
        } else if ("grpc".equals(network)) {
            JSONObject grpc = new JSONObject();
            grpc.put("serviceName", p.path);
            grpc.put("multiMode", false);
            stream.put("grpcSettings", grpc);
        } else if ("httpupgrade".equals(network)) {
            JSONObject hu = new JSONObject();
            hu.put("path", p.path.isEmpty() ? "/" : p.path);
            if (!p.hostHeader.isEmpty()) hu.put("host", p.hostHeader);
            stream.put("httpupgradeSettings", hu);
        } else if ("xhttp".equals(network)) {
            JSONObject xh = new JSONObject();
            xh.put("path", p.path.isEmpty() ? "/" : p.path);
            if (!p.hostHeader.isEmpty()) xh.put("host", p.hostHeader);
            if (!p.mode.isEmpty()) xh.put("mode", p.mode);
            stream.put("xhttpSettings", xh);
        } else if ("tcp".equals(network) && "http".equals(p.headerType)) {
            JSONObject tcp = new JSONObject();
            JSONObject header = new JSONObject();
            header.put("type", "http");
            JSONObject request = new JSONObject();
            request.put("version", "1.1");
            request.put("method", "GET");
            JSONArray paths = new JSONArray();
            paths.put(p.path.isEmpty() ? "/" : p.path);
            request.put("path", paths);
            if (!p.hostHeader.isEmpty()) {
                JSONObject headers = new JSONObject();
                JSONArray hosts = new JSONArray();
                hosts.put(p.hostHeader);
                headers.put("Host", hosts);
                request.put("headers", headers);
            }
            header.put("request", request);
            tcp.put("header", header);
            stream.put("tcpSettings", tcp);
        }

        out.put("streamSettings", stream);
        // Mux dimatikan eksplisit: tidak kompatibel dengan flow
        // xtls-rprx-vision dan bisa membuat koneksi panjang
        // (websocket Muse) putus di server gratis.
        JSONObject mux = new JSONObject();
        mux.put("enabled", false);
        out.put("mux", mux);
        return out;
    }
}
