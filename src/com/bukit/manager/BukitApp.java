package com.bukit.manager;

import android.app.Application;
import android.webkit.WebView;

/**
 * Titik masuk aplikasi.
 *
 * Isolasi akun: setiap slot berjalan di prosesnya sendiri (":slotN" di
 * AndroidManifest). Sebelum WebView apa pun dibuat, proses slot memasang
 * suffix direktori data WebView yang unik, sehingga cookie, localStorage,
 * dan sesi login tiap slot benar-benar terpisah. Dengan begitu sampai
 * 200 akun Muse bisa login bersamaan, masing-masing di slotnya.
 * Proses utama (dashboard) tidak memakai suffix.
 */
public class BukitApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        String process = getProcessName();
        if (process != null) {
            int idx = process.lastIndexOf(":slot");
            if (idx >= 0) {
                String num = process.substring(idx + 5);
                try {
                    int n = Integer.parseInt(num);
                    if (n >= 1 && n <= Store.SLOT_COUNT) {
                        WebView.setDataDirectorySuffix("slot" + n);
                    }
                } catch (NumberFormatException ignored) {
                    // Bukan proses slot; abaikan.
                }
            }
        }
        Store.migrateRegionSignals138(this);
        Store.migrateRegionSignals1313(this);
        // Tunnel VPS bawaan (1.2.4): arahkan WebView proses ini ke
        // proxy lokal core Xray bila tunnel sedang terhubung.
        VpsTunnel.applyWebViewProxy(this);
    }
}
