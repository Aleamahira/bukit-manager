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
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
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

    // Tombol menu melayang kecil + panelnya (tidak tampil terus-menerus).
    private FrameLayout rootView;
    private Button dockFab;
    private LinearLayout dockPanel;
    private View dockScrim;
    private boolean dockOpen = false;
    private boolean keyboardVisible = false;
    private float dockOffsetPx = 0f;
    private int maxRootHeight = 0;
    private int lastRootWidth = 0;
    private final Handler dockHandler = new Handler(Looper.getMainLooper());
    private final Runnable dockAutoClose = this::closeDock;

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

        Button reload = iconButton(theme, "⟳", "Muat ulang");
        reload.setOnClickListener(v -> webView.reload());
        topBar.addView(reload, new LinearLayout.LayoutParams(
                Ui.dp(this, 40), Ui.dp(this, 40)));

        Button menu = iconButton(theme, "⋮", "Menu slot");
        menu.setOnClickListener(v -> showMenu());
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                Ui.dp(this, 40), Ui.dp(this, 40));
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

        rootView = root;
        buildDock(root, theme);
        watchKeyboard(root);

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


    /** Tombol ikon kompak persegi membulat untuk top bar. */
    private Button iconButton(Store.Theme theme, String glyph, String description) {
        Button b = new Button(this);
        b.setText(glyph);
        b.setTextColor(theme.dark ? theme.text : theme.primary);
        b.setTextSize(17);
        b.setAllCaps(false);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setStateListAnimator(null);
        b.setContentDescription(description);
        b.setBackground(Ui.roundedStroke(theme.sagePale, theme.cardStroke, 1, 12, this));
        return b;
    }

    /**
     * Menu slot yang tidak mengganggu: hanya tombol lingkaran kecil 48dp di
     * tepi kanan (bisa digeser vertikal, posisinya diingat). Panel
     * Dashboard/Broadcast/Muat Ulang hanya muncul saat tombol diketuk, lalu
     * tertutup lagi saat diketuk ulang, diketuk di luar panel, setelah aksi
     * dipilih, atau otomatis setelah 4 detik. Saat keyboard terbuka tombol
     * dan panel disembunyikan agar tidak menutupi kotak chat Muse.
     */
    private void buildDock(FrameLayout root, Store.Theme theme) {
        dockOffsetPx = Ui.dp(this, Store.dockOffsetDp(this));

        // Lapisan transparan penangkap ketukan di luar panel (hanya saat panel terbuka).
        dockScrim = new View(this);
        dockScrim.setVisibility(View.GONE);
        dockScrim.setOnClickListener(v -> closeDock());
        root.addView(dockScrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Panel aksi, awalnya tersembunyi.
        dockPanel = new LinearLayout(this);
        dockPanel.setOrientation(LinearLayout.VERTICAL);
        dockPanel.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 20, this));
        dockPanel.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        dockPanel.setElevation(Ui.dp(this, 6));
        dockPanel.setVisibility(View.GONE);

        Button dash = Ui.pillButton(this, "⌂  Dashboard", Color.TRANSPARENT, theme.text);
        dash.setGravity(Gravity.CENTER);
        dash.setOnClickListener(v -> { closeDock(); goDashboard(); });
        dockPanel.addView(dash, dockButtonParams(0));
        Button bc = Ui.pillButton(this, "Broadcast", theme.primary, theme.onPrimary);
        bc.setGravity(Gravity.CENTER);
        bc.setOnClickListener(v -> { closeDock(); Ui.showBroadcastDialog(this, null); });
        dockPanel.addView(bc, dockButtonParams(6));
        Button rl = Ui.pillButton(this, "⟳  Muat Ulang", Color.TRANSPARENT, theme.text);
        rl.setGravity(Gravity.CENTER);
        rl.setOnClickListener(v -> { closeDock(); webView.reload(); });
        dockPanel.addView(rl, dockButtonParams(6));

        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 176), ViewGroup.LayoutParams.WRAP_CONTENT);
        panelLp.gravity = Gravity.CENTER_VERTICAL | Gravity.END;
        panelLp.rightMargin = Ui.dp(this, 68);
        root.addView(dockPanel, panelLp);

        // Tombol melayang kecil, satu-satunya yang selalu terlihat.
        dockFab = new Button(this);
        dockFab.setText("⋯");
        dockFab.setTextColor(theme.onPrimary);
        dockFab.setTextSize(20);
        dockFab.setAllCaps(false);
        dockFab.setPadding(0, 0, 0, Ui.dp(this, 4));
        dockFab.setMinWidth(0);
        dockFab.setMinimumWidth(0);
        dockFab.setMinHeight(0);
        dockFab.setMinimumHeight(0);
        dockFab.setStateListAnimator(null);
        dockFab.setContentDescription("Menu slot: Dashboard, Broadcast, Muat Ulang");
        dockFab.setBackground(Ui.circle(theme.primary));
        dockFab.setAlpha(0.88f);
        dockFab.setElevation(Ui.dp(this, 6));

        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48));
        fabLp.gravity = Gravity.CENTER_VERTICAL | Gravity.END;
        fabLp.rightMargin = Ui.dp(this, 10);
        root.addView(dockFab, fabLp);

        // Ketuk = buka/tutup panel; geser vertikal = pindah posisi (diingat).
        final int touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        dockFab.setOnTouchListener(new View.OnTouchListener() {
            private float downY;
            private float startOffset;
            private boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downY = e.getRawY();
                        startOffset = dockOffsetPx;
                        dragging = false;
                        dockFab.setAlpha(1f);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dy = e.getRawY() - downY;
                        if (!dragging && Math.abs(dy) > touchSlop) dragging = true;
                        if (dragging) {
                            dockOffsetPx = clampDockOffset(startOffset + dy);
                            applyDockPosition();
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        dockFab.setAlpha(0.88f);
                        if (dragging) {
                            Store.setDockOffsetDp(SlotActivity.this,
                                    Math.round(dockOffsetPx
                                            / getResources().getDisplayMetrics().density));
                        } else {
                            toggleDock();
                        }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        dockFab.setAlpha(0.88f);
                        return true;
                    default:
                        return false;
                }
            }
        });

        root.post(this::applyDockPosition);
    }

    private LinearLayout.LayoutParams dockButtonParams(int topMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, topMarginDp);
        return lp;
    }

    /** Batasi geseran tombol agar tetap di dalam layar (jauh dari top bar & bawah). */
    private float clampDockOffset(float offset) {
        if (rootView == null || rootView.getHeight() == 0) return offset;
        float limit = Math.max(0, rootView.getHeight() / 2f - Ui.dp(this, 96));
        return Math.max(-limit, Math.min(limit, offset));
    }

    private void applyDockPosition() {
        dockOffsetPx = clampDockOffset(dockOffsetPx);
        if (dockFab != null) dockFab.setTranslationY(dockOffsetPx);
        if (dockPanel != null) {
            // Panel mengikuti tombol, tapi dijaga tidak keluar layar.
            float panelLimit = dockOffsetPx;
            if (rootView != null && rootView.getHeight() > 0) {
                float limit = Math.max(0, rootView.getHeight() / 2f - Ui.dp(this, 120));
                panelLimit = Math.max(-limit, Math.min(limit, dockOffsetPx));
            }
            dockPanel.setTranslationY(panelLimit);
        }
    }

    private void toggleDock() {
        if (dockOpen) closeDock(); else openDock();
    }

    private void openDock() {
        if (keyboardVisible) return;
        dockOpen = true;
        applyDockPosition();
        dockScrim.setVisibility(View.VISIBLE);
        dockPanel.setVisibility(View.VISIBLE);
        dockHandler.removeCallbacks(dockAutoClose);
        dockHandler.postDelayed(dockAutoClose, 4000);
    }

    private void closeDock() {
        dockOpen = false;
        dockHandler.removeCallbacks(dockAutoClose);
        if (dockPanel != null) dockPanel.setVisibility(View.GONE);
        if (dockScrim != null) dockScrim.setVisibility(View.GONE);
    }

    /**
     * Deteksi keyboard: manifest memakai adjustResize, jadi tinggi root
     * menyusut banyak saat keyboard terbuka. Bandingkan dengan tinggi
     * maksimum yang pernah terlihat (reset saat lebar berubah/rotasi).
     */
    private void watchKeyboard(FrameLayout root) {
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            int w = root.getWidth();
            int h = root.getHeight();
            if (w == 0 || h == 0) return;
            if (w != lastRootWidth) {
                lastRootWidth = w;
                maxRootHeight = h;
            }
            if (h > maxRootHeight) maxRootHeight = h;
            boolean kb = maxRootHeight - h > Ui.dp(this, 120)
                    && h < maxRootHeight * 0.85f;
            if (kb != keyboardVisible) {
                keyboardVisible = kb;
                if (kb) {
                    closeDock();
                    if (dockFab != null) dockFab.setVisibility(View.GONE);
                } else {
                    if (dockFab != null) dockFab.setVisibility(View.VISIBLE);
                    applyDockPosition();
                }
            }
        });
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
        if (dockOpen) {
            closeDock();
        } else if (webView != null && webView.canGoBack()) {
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
        closeDock();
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
        dockHandler.removeCallbacks(dockAutoClose);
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
