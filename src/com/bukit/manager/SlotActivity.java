package com.bukit.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

/**
 * Layar satu slot akun. Subclass Slot1Activity..Slot200Activity (dihasilkan
 * gen_slots.py) masing-masing berjalan di proses ":slotN" dengan direktori
 * data WebView sendiri, jadi sesi login tiap slot terpisah total.
 */
public abstract class SlotActivity extends Activity {

    protected abstract int slotNumber();

    private static final String HOME_URL = "https://muse.ai";
    private static final int REQ_FILE_CHOOSER = 1001;

    private WebView webView;
    private ProgressBar progress;
    private ValueCallback<Uri[]> fileCallback;
    private boolean pageLoaded = false;
    private int broadcastRetries = 0;

    private final BroadcastReceiver broadcastReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Store.ACTION_BROADCAST.equals(intent.getAction())) {
                broadcastRetries = 0;
                tryDeliverBroadcast();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int slot = slotNumber();
        Store.Theme theme = Store.theme(this);
        getWindow().setStatusBarColor(theme.background);
        int flags = getWindow().getDecorView().getSystemUiVisibility();
        if (theme.dark) flags &= ~android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        else flags |= android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        getWindow().getDecorView().setSystemUiVisibility(flags);
        Store.markOpened(this, slot);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(theme.background);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);

        // Top bar ringkas.
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(theme.card);
        topBar.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));

        TextView avatar = new TextView(this);
        avatar.setGravity(Gravity.CENTER);
        avatar.setTextColor(Color.WHITE);
        avatar.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        avatar.setTextSize(13);
        String name = Store.slotName(this, slot);
        avatar.setText(Ui.initialOf(name, slot));
        avatar.setBackground(Ui.circle(Store.avatarColor(this, slot)));
        topBar.addView(avatar, new LinearLayout.LayoutParams(
                Ui.dp(this, 36), Ui.dp(this, 36)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(Ui.text(this, name, 15, theme.dark ? theme.text : theme.primary, true));
        titles.addView(Ui.text(this, "Slot " + slot + " dari " + Store.SLOT_COUNT,
                11, theme.textMuted, false));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = Ui.dp(this, 10);
        topBar.addView(titles, tp);

        Button reload = Ui.pillButton(this, "⟳", theme.sagePale, theme.dark ? theme.text : theme.primary);
        reload.setOnClickListener(v -> webView.reload());
        topBar.addView(reload);

        Button menu = Ui.pillButton(this, "⋮", theme.sagePale, theme.dark ? theme.text : theme.primary);
        menu.setOnClickListener(v -> showMenu());
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mp.leftMargin = Ui.dp(this, 6);
        topBar.addView(menu, mp);

        column.addView(topBar);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.getProgressDrawable().setColorFilter(theme.primary,
                android.graphics.PorterDuff.Mode.SRC_IN);
        column.addView(progress, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 3)));

        webView = new WebView(this);
        setupWebView();
        column.addView(webView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(column);

        // Floating dock kecil di kanan bawah.
        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.VERTICAL);
        dock.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 24, this));
        dock.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        dock.setElevation(Ui.dp(this, 5));

        Button dash = Ui.pillButton(this, "⌂ Dashboard", Color.TRANSPARENT, theme.text);
        dash.setOnClickListener(v -> goDashboard());
        dock.addView(dash);
        Button bc = Ui.pillButton(this, "Broadcast", theme.primary, theme.onPrimary);
        bc.setOnClickListener(v -> Ui.showBroadcastDialog(this, null));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.topMargin = Ui.dp(this, 6);
        dock.addView(bc, bp);
        Button rl = Ui.pillButton(this, "⟳ Muat Ulang", Color.TRANSPARENT, theme.text);
        rl.setOnClickListener(v -> webView.reload());
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = Ui.dp(this, 6);
        dock.addView(rl, rp);

        FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dockLp.gravity = Gravity.BOTTOM | Gravity.END;
        dockLp.rightMargin = Ui.dp(this, 14);
        dockLp.bottomMargin = Ui.dp(this, 18);
        root.addView(dock, dockLp);

        setContentView(root);

        // Terima broadcast saat slot ini sedang berjalan.
        IntentFilter filter = new IntentFilter(Store.ACTION_BROADCAST);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(broadcastReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(broadcastReceiver, filter);
        }

        if (savedInstanceState == null) {
            webView.loadUrl(HOME_URL);
        } else {
            webView.restoreState(savedInstanceState);
        }
    }

    private void setupWebView() {
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        // Samarkan penanda WebView agar halaman login tidak menolak.
        String ua = s.getUserAgentString();
        if (ua != null) s.setUserAgentString(ua.replace("; wv", ""));

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    return false; // tetap di dalam slot (termasuk halaman login)
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Exception ignored) {
                }
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pageLoaded = true;
                progress.setVisibility(ProgressBar.GONE);
                CookieManager.getInstance().flush();
                // Kirim broadcast pending untuk slot ini setelah halaman termuat.
                broadcastRetries = 0;
                view.postDelayed(SlotActivity.this::tryDeliverBroadcast, 1200);
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress >= 100
                        ? ProgressBar.GONE : ProgressBar.VISIBLE);
            }

            @Override
            public boolean onShowFileChooser(WebView view,
                                             ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent intent = params.createIntent();
                try {
                    startActivityForResult(intent, REQ_FILE_CHOOSER);
                } catch (Exception e) {
                    fileCallback = null;
                    Toast.makeText(SlotActivity.this,
                            "Tidak ada aplikasi pemilih file", Toast.LENGTH_SHORT).show();
                    return false;
                }
                return true;
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, length) -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception ignored) {
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FILE_CHOOSER && fileCallback != null) {
            Uri[] result = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int n = data.getClipData().getItemCount();
                    result = new Uri[n];
                    for (int i = 0; i < n; i++) {
                        result[i] = data.getClipData().getItemAt(i).getUri();
                    }
                } else if (data.getData() != null) {
                    result = new Uri[]{data.getData()};
                }
            }
            fileCallback.onReceiveValue(result);
            fileCallback = null;
        }
    }

    private void showMenu() {
        String[] items = {
                "Kembali ke Dashboard",
                "Muat ulang halaman",
                "Buka muse.ai (halaman awal)",
                "Edit nama & warna slot ini",
                "Hapus data slot ini (logout)",
        };
        Ui.dialogBuilder(this, Store.theme(this))
                .setTitle(Store.slotName(this, slotNumber()) + " — Slot " + slotNumber())
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: goDashboard(); break;
                        case 1: webView.reload(); break;
                        case 2: webView.loadUrl(HOME_URL); break;
                        case 3:
                            Ui.showEditSlotDialog(this, slotNumber(),
                                    () -> Toast.makeText(this,
                                            "Tersimpan. Nama baru tampil saat slot dibuka lagi.",
                                            Toast.LENGTH_SHORT).show());
                            break;
                        case 4: confirmClearData(); break;
                    }
                })
                .show();
    }

    private void confirmClearData() {
        Ui.dialogBuilder(this, Store.theme(this))
                .setTitle("Hapus data slot ini?")
                .setMessage("Cookie, cache, dan sesi login slot " + slotNumber()
                        + " akan dihapus (logout). Slot lain tidak terpengaruh.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Hapus", (d, w) -> {
                    CookieManager cm = CookieManager.getInstance();
                    cm.removeAllCookies(null);
                    cm.flush();
                    WebStorage.getInstance().deleteAllData();
                    webView.clearCache(true);
                    webView.clearHistory();
                    webView.clearFormData();
                    webView.loadUrl(HOME_URL);
                    Toast.makeText(this, "Data slot " + slotNumber() + " dihapus",
                            Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void goDashboard() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    // ---------------- Broadcast ----------------

    /**
     * Coba kirim broadcast pending ke halaman Muse di slot ini.
     * Best-effort: cari input chat, isi teks, klik tombol kirim.
     * Kalau input tidak ditemukan (mis. belum login / UI berubah),
     * pesan disalin ke clipboard agar user tinggal paste.
     */
    private void tryDeliverBroadcast() {
        if (!pageLoaded || webView == null) return;
        final int slot = slotNumber();
        final Store.Broadcast bc = Store.currentBroadcast(this);
        if (bc == null) return;
        if (!bc.isTarget(slot)) return; // bukan target broadcast ini
        if (Store.broadcastStatus(this, slot, bc.timestamp) != null) return; // sudah diproses

        String js = buildInjectScript(bc.message);
        webView.evaluateJavascript(js, value -> {
            String result = value == null ? "" : value.replace("\"", "");
            if ("scheduled".equals(result)) {
                // Skrip mengklik tombol kirim setelah jeda singkat; baca hasilnya.
                webView.postDelayed(() -> {
                    if (webView == null) return;
                    webView.evaluateJavascript(
                            "(window.__bukitBroadcast||'filled')",
                            v2 -> handleBroadcastResult(slot, bc,
                                    v2 == null ? "filled" : v2.replace("\"", "")));
                }, 900);
            } else {
                handleBroadcastResult(slot, bc, result);
            }
        });
    }

    private void handleBroadcastResult(int slot, Store.Broadcast bc, String result) {
            if ("ok".equals(result) || "filled".equals(result)) {
                Store.markBroadcastDone(this, slot, bc.timestamp, "ok");
                Toast.makeText(this, "Broadcast terkirim ke slot " + slot,
                        Toast.LENGTH_SHORT).show();
            } else if (broadcastRetries < 2) {
                // Halaman SPA mungkin belum siap; coba lagi sebentar lagi.
                broadcastRetries++;
                webView.postDelayed(this::tryDeliverBroadcast, 2500);
            } else {
                ClipboardManager cm = (ClipboardManager)
                        getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Broadcast Bukit Manager",
                            bc.message));
                }
                Store.markBroadcastDone(this, slot, bc.timestamp, "clip");
                Toast.makeText(this,
                        "Broadcast tersalin — tempel (paste) di kotak chat slot " + slot,
                        Toast.LENGTH_LONG).show();
            }
    }

    private String buildInjectScript(String message) {
        String quoted = JSONObject.quote(message);
        return "(function(){"
                + "var msg=" + quoted + ";"
                + "function visible(el){if(!el)return false;var r=el.getBoundingClientRect();"
                + "return r.width>0&&r.height>0;}"
                + "var input=null;"
                + "var tas=document.querySelectorAll('textarea');"
                + "for(var i=0;i<tas.length;i++){if(visible(tas[i])){input=tas[i];break;}}"
                + "if(!input){var ces=document.querySelectorAll('[contenteditable=\"true\"]');"
                + "for(var j=0;j<ces.length;j++){if(visible(ces[j])){input=ces[j];break;}}}"
                + "if(!input)return 'noinput';"
                + "input.focus();"
                + "if(input.tagName==='TEXTAREA'||input.tagName==='INPUT'){"
                + "var proto=input.tagName==='TEXTAREA'?window.HTMLTextAreaElement.prototype"
                + ":window.HTMLInputElement.prototype;"
                + "var setter=Object.getOwnPropertyDescriptor(proto,'value');"
                + "if(setter&&setter.set){setter.set.call(input,msg);}else{input.value=msg;}"
                + "}else{"
                + "document.execCommand('selectAll',false,null);"
                + "if(!document.execCommand('insertText',false,msg)){input.textContent=msg;}"
                + "}"
                + "input.dispatchEvent(new Event('input',{bubbles:true}));"
                + "input.dispatchEvent(new Event('change',{bubbles:true}));"
                + "function findSend(){"
                + "var btns=document.querySelectorAll('button');"
                + "for(var k=0;k<btns.length;k++){var b=btns[k];"
                + "var label=((b.getAttribute('aria-label')||'')+' '+(b.title||'')+' '"
                + "+(b.textContent||'')).toLowerCase();"
                + "if(visible(b)&&!b.disabled&&(label.indexOf('send')>=0"
                + "||label.indexOf('kirim')>=0))return b;}"
                + "var sub=document.querySelector('button[type=\"submit\"]');"
                + "if(sub&&visible(sub)&&!sub.disabled)return sub;"
                + "return null;}"
                + "window.__bukitBroadcast='pending';"
                + "setTimeout(function(){var b=findSend();"
                + "if(b){b.click();window.__bukitBroadcast='ok';}"
                + "else{window.__bukitBroadcast='filled';}},350);"
                + "return 'scheduled';"
                + "})()";
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) webView.saveState(outState);
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
        if (webView != null) webView.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Store.markOpened(this, slotNumber());
        if (webView != null) webView.onResume();
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(broadcastReceiver);
        } catch (Exception ignored) {
        }
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
