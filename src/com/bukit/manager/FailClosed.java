package com.bukit.manager;

/**
 * Logika fail-closed per slot (1.3.15, ide disiplin koneksi
 * CloudMuse, ditulis sendiri untuk Bukit). Murni tanpa Android
 * agar bisa di-unit-test di JVM.
 *
 * Penetapan slot: "" = ikut tunnel bersama, "none" = Tanpa
 * tunnel, selain itu = id profil VPS khusus. Slot video bersih
 * penetapannya "" (tunnel bersama) jadi ikut fail-closed.
 *
 * Aturan: slot yang butuh tunnel dan tunnelnya belum sehat
 * (terhubung + heartbeat segar + IP keluar terverifikasi lewat
 * jalur yang sama) TIDAK BOLEH membuka halaman, subresource,
 * websocket, atau unduhan lewat jalur langsung. Satu kebocoran
 * IP asli bisa mengunci akun, jadi gagal = tertahan, bukan
 * diam-diam jatuh ke koneksi langsung.
 */
final class FailClosed {

    private FailClosed() {
    }

    /** Slot ini wajib lewat tunnel (bukan Tanpa tunnel)? */
    static boolean requiresTunnel(String assignment) {
        return !"none".equals(assignment == null ? "" : assignment);
    }

    /** Harus ditahan/diblokir sekarang? */
    static boolean blocks(String assignment, boolean tunnelHealthy) {
        return requiresTunnel(assignment) && !tunnelHealthy;
    }

    /** Keadaan pill IP: "green" sehat, "red" gagal, "grey" tanpa tunnel. */
    static String pillState(String assignment, boolean tunnelHealthy) {
        if (!requiresTunnel(assignment)) return "grey";
        return tunnelHealthy ? "green" : "red";
    }

    /**
     * Keputusan unduhan dari slot:
     * "direct" slot Tanpa tunnel (jalur biasa),
     * "via-tunnel" unduh lewat proxy tunnel sehat,
     * "reject" tunnel belum sehat, unduhan ditolak.
     */
    static String downloadDecision(String assignment,
                                   boolean tunnelHealthy) {
        if (!requiresTunnel(assignment)) return "direct";
        return tunnelHealthy ? "via-tunnel" : "reject";
    }

    /** Label penetapan untuk pill/dialog status. */
    static String assignmentLabel(String assignment) {
        if ("none".equals(assignment)) return "Tanpa tunnel";
        if (assignment == null || assignment.isEmpty()) {
            return "Ikut tunnel bersama";
        }
        return "Profil VPS khusus";
    }
}
