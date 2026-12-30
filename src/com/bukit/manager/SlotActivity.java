package com.bukit.manager;

import android.app.Activity;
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
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Layar satu slot akun. Subclass Slot1Activity..Slot200Activity (dihasilkan
 * gen_slots.py) masing-masing berjalan di proses ":slotN" dengan direktori
 * data WebView sendiri, jadi sesi login tiap slot terpisah total.
 */
public abstract class SlotActivity extends Activity {

    protected abstract int slotNumber();

    private static final int REQ_FILE_CHOOSER = 1001;
    private static final int REQ_PHOTO = 1002;

    /** URL awal sesuai platform slot ini (Muse/Claude/Gemini/ChatGPT). */
    private String homeUrl() {
        return Store.PLATFORM_URLS[Store.slotPlatform(this, slotNumber())];
    }

    private WebView webView;
    private ProgressBar progress;
    private ValueCallback<Uri[]> fileCallback;
    private boolean pageLoaded = false;
    private int broadcastRetries = 0;
    /** File hasil kamera yang sedang ditunggu untuk tombol + percakapan. */
    private File pendingCameraFile;
    private Uri pendingCameraUri;
    /** True sekali setelah reset dibersihkan: jangan catat "terakhir dibuka". */
    private boolean skipMarkOpenedOnce = false;
    private boolean leavingAfterReset = false;
    /** Tanda tangan keadaan proxy terakhir yang sudah diterapkan+reload. */
    private String lastProxySignature = "";
    private boolean museErrorHintShown = false;
    /** Slot video bersih (1.3.12): sesi pertama tanpa hook/scrape. */
    private boolean cleanFirstSession = false;
    // Reshuffle otomatis dari slot (1.3.2): halaman error Muse asli
    // atau cangkang chat kosong berkepanjangan saat tunnel aktif
    // memicu reshuffle config berikutnya di dashboard, tanpa user
    // harus ke tab VPS manual. Cooldown + batas rantai di dashboard
    // (maks. 8 percobaan) mencegah loop.
    private static long lastAutoReshuffleTriggerAt = 0;
    private static final long AUTO_RESHUFFLE_COOLDOWN_MS = 45000;
    private int emptyShellChecks = 0;
    private final Handler healthHandler = new Handler(Looper.getMainLooper());

    private String proxySignature() {
        return Store.slotVpsAssignment(this, slotNumber()) + "|"
                + VpsTunnel.slotProxyPort(this, slotNumber()) + "|"
                + Store.effectiveTimezone(this, slotNumber());
    }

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

    // Chip token di top bar (1.2.2): persen manual / persen dari halaman /
    // perkiraan token percakapan terlihat. Ketuk = Edit token slot ini.
    private Store.Theme slotTheme;
    /** Pill IP terverifikasi di top bar slot (1.3.15). */
    private TextView ipPill;
    private boolean blockedRecreateDone = false;
    private LinearLayout tokenChip;
    private TextView tokenChipText;
    private FrameLayout tokenChipBar;
    private View tokenChipFill;
    private long estimatedChatTokens = -1;
    private final Handler tokenHandler = new Handler(Looper.getMainLooper());
    private final Runnable tokenScrapeLoop = new Runnable() {
        @Override public void run() {
            scrapeTokenInfo();
            tokenHandler.postDelayed(this, 7000);
        }
    };

    private final BroadcastReceiver broadcastReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Store.ACTION_BROADCAST.equals(intent.getAction())) {
                broadcastRetries = 0;
                tryDeliverBroadcast();
            } else if (VpsTunnel.ACTION_PROXY_CHANGED.equals(intent.getAction())) {
                // Fail-closed (1.3.15): slot ikut tunnel bersama /
                // profil khusus / video bersih yang tunnelnya belum
                // sehat ditahan di layar tahan dengan proxy port
                // mati. Proxy TIDAK dicabut (itu membuka koneksi
                // langsung) dan halaman tidak dimuat ulang jalur
                // biasa. Slot Tanpa tunnel bebas seperti sebelumnya.
                updateIpPill();
                if (VpsTunnel.slotBlocked(SlotActivity.this, slotNumber())) {
                    if (webView != null) webView.stopLoading();
                    if (!blockedRecreateDone) {
                        blockedRecreateDone = true;
                        VpsTunnel.applyWebViewProxy(SlotActivity.this,
                                slotNumber(), () -> recreate());
                    }
                    return;
                }
                blockedRecreateDone = false;
                // Reload SEKALI, dan hanya setelah ProxyController
                // selesai memasang/mencabut proxy (callback). Reload
                // yang balapan membuat halaman "tidak tersedia"
                // sampai user refresh manual. Tanda tangan keadaan
                // mencegah reload berulang untuk broadcast yang sama.
                String signature = proxySignature();
                if (signature.equals(lastProxySignature)) return;
                lastProxySignature = signature;
                museErrorHintShown = false;
                emptyShellChecks = 0;
                VpsTunnel.applyWebViewProxy(SlotActivity.this, slotNumber(), () -> {
                    if (webView != null) webView.reload();
                });
            } else if (Store.ACTION_RESET_SLOT.equals(intent.getAction())
                    && intent.getIntExtra("slot", 0) == slotNumber()) {
                // Profil slot ini di-reset dari dashboard/dialog Edit saat
                // proses slot sedang berjalan: bersihkan sesi sekarang juga.
                handleResetNow();
            }
        }
    };

    /**
     * Bersihkan sesi login slot ini saja (cookie, localStorage/WebStorage,
     * cache, riwayat, data formulir). Direktori data WebView slot ini
     * terpisah per proses, jadi slot lain tidak tersentuh.
     */
    private void clearSessionData() {
        CookieManager cm = CookieManager.getInstance();
        cm.removeAllCookies(null);
        cm.flush();
        WebStorage.getInstance().deleteAllData();
        if (webView != null) {
            webView.clearCache(true);
            webView.clearHistory();
            webView.clearFormData();
            webView.clearSslPreferences();
        }
    }

    /** Reset profil diterima saat slot berjalan: bersihkan sesi lalu tutup slot. */
    private void handleResetNow() {
        if (leavingAfterReset) return;
        leavingAfterReset = true;
        Store.clearResetPending(this, slotNumber());
        clearSessionData();
        Toast.makeText(this, "Profil slot " + slotNumber()
                + " dihapus, sesi dibersihkan", Toast.LENGTH_SHORT).show();
        goDashboard();
    }

    /** Layar tahan saat "Wajib lewat VPS" menyala tapi tunnel mati. */
    private void showVpsBlocked(Store.Theme theme) {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER);
        page.setBackgroundColor(theme.background);
        page.setPadding(Ui.dp(this, 28), Ui.dp(this, 28),
                Ui.dp(this, 28), Ui.dp(this, 28));
        TextView title = Ui.text(this, "\uD83D\uDDA5  Tunnel belum sehat",
                20, theme.text, true);
        title.setGravity(Gravity.CENTER);
        page.addView(title);
        boolean cleanSlot = Store.isCleanVideoSlot(this, slotNumber());
        TextView msg = Ui.text(this,
                (cleanSlot
                        ? "\uD83C\uDFAC Slot video bersih "
                                + SerendibFetcher.countryName(
                                        Store.cleanVideoCountry(this, slotNumber()))
                                + ": slot ini sengaja tidak dibuka "
                                + "sebelum tunnel bersama sehat dan IP "
                                + "keluar terverifikasi, agar akunnya "
                                + "tidak tercemar jalur biasa. "
                        : "")
                        + "Slot ini fail-closed ("
                        + FailClosed.assignmentLabel(
                                Store.slotVpsAssignment(this, slotNumber()))
                        + "): halaman, subresource, websocket, dan "
                        + "unduhan tidak dibuka lewat jalur langsung "
                        + "selama tunnel belum sehat dan IP keluar "
                        + "belum terverifikasi, agar IP asli tidak "
                        + "bocor. Ketuk Hubungkan sekarang untuk "
                        + "menghubungkan profil aktif (atau mengacak "
                        + "config lain bila gagal) langsung dari "
                        + "layar ini; slot terbuka otomatis setelah "
                        + "tunnel lolos uji. Slot Tanpa tunnel tetap "
                        + "bebas dibuka.",
                14, theme.textMuted, false);
        msg.setGravity(Gravity.CENTER);
        msg.setLineSpacing(0, 1.35f);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        msgLp.topMargin = Ui.dp(this, 12);
        page.addView(msg, msgLp);
        Button connectNow = Ui.pillButton(this, "Hubungkan sekarang",
                theme.primary, theme.onPrimary);
        connectNow.setOnClickListener(v -> {
            connectNow.setEnabled(false);
            connectNow.setText("Menghubungkan\u2026");
            if (!triggerAutoReshuffle("hubungkan dari layar tahan", true)) {
                connectNow.setEnabled(true);
                connectNow.setText("Hubungkan sekarang");
                Toast.makeText(this, "Tidak bisa memulai koneksi dari sini; "
                        + "periksa profil di tab VPS", Toast.LENGTH_LONG).show();
            }
        });
        LinearLayout.LayoutParams connectLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 50));
        connectLp.topMargin = Ui.dp(this, 20);
        page.addView(connectNow, connectLp);
        Button retry = Ui.pillButton(this, "Periksa lagi", theme.sagePale,
                theme.dark ? theme.text : theme.primary);
        retry.setOnClickListener(v -> recreate());
        LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 50));
        retryLp.topMargin = Ui.dp(this, 10);
        page.addView(retry, retryLp);
        Button back = Ui.pillButton(this, "Kembali ke Dashboard",
                theme.sagePale, theme.dark ? theme.text : theme.primary);
        back.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 50));
        backLp.topMargin = Ui.dp(this, 10);
        page.addView(back, backLp);
        setContentView(page);
        // Sinkronisasi layar tahan (1.3.5): periksa berkala; begitu
        // tunnel terbukti aktif (mis. selesai menghubungkan di latar),
        // slot dibuka otomatis tanpa user menekan Periksa lagi.
        android.os.Handler poll = new android.os.Handler(
                android.os.Looper.getMainLooper());
        poll.postDelayed(new Runnable() {
            @Override public void run() {
                if (isFinishing() || isDestroyed()) return;
                if (!VpsTunnel.slotBlocked(SlotActivity.this,
                        slotNumber())) {
                    recreate();
                    return;
                }
                poll.postDelayed(this, 3000);
            }
        }, 3000);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int slot = slotNumber();
        Store.Theme theme = Store.theme(this);
        slotTheme = theme;
        getWindow().setStatusBarColor(theme.background);
        int flags = getWindow().getDecorView().getSystemUiVisibility();
        if (theme.dark) flags &= ~android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        else flags |= android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        getWindow().getDecorView().setSystemUiVisibility(flags);
        // Bersihkan duplikat profil server sama (1.3.9) SEBELUM
        // pemeriksaan basi/layar tahan, agar penetapan slot menunjuk
        // profil aktif sehat, bukan duplikat error-nya.
        VpsTunnel.cleanupDuplicateProfilesAsync(this);
        // Penanda reset dari dashboard: sesi dibersihkan sebelum halaman
        // dimuat (di bawah, setelah WebView dibuat) dan slot tetap tampil
        // "Belum dibuka" sampai dibuka lagi sebagai slot kosong.
        // Wajib lewat VPS: Muse/akun tidak dibuka lewat jalur
        // biasa. Bila saklar menyala dan tunnel belum aktif, slot
        // ditahan di layar peringatan dan halaman tidak dimuat.
        // Tunnel diharapkan aktif tetapi heartbeat basi/core mati
        // (1.3.3): jangan muat slot dengan ProxyController menunjuk
        // port mati (ERR_PROXY_CONNECTION_FAILED), dan jangan diam
        // di layar tahan — cabut proxy lalu hidupkan kembali lewat
        // reshuffle otomatis. Cooldown pemicu mencegah loop; bila
        // sedang cooldown, layar tahan (Wajib VPS) atau muat biasa
        // setelah proxy dicabut oleh applyWebViewProxy di bawah.
        if (VpsTunnel.tunnelStaleForSlot(this, slot)
                && triggerAutoReshuffle(
                        "tunnel terputus (heartbeat basi)")) {
            TextView wait = Ui.text(this,
                    "Tunnel terputus. Mengacak config lain "
                            + "otomatis\u2026", 15, theme.textMuted, false);
            wait.setGravity(Gravity.CENTER);
            wait.setPadding(Ui.dp(this, 28), Ui.dp(this, 28),
                    Ui.dp(this, 28), Ui.dp(this, 28));
            setContentView(wait);
            return;
        }
        cleanFirstSession = Store.CLEAN_PREPARED.equals(
                Store.cleanVideoState(this, slot));
        if (VpsTunnel.slotBlocked(this, slot)) {
            // Fail-closed (1.3.15): slot ikut tunnel bersama,
            // profil khusus, dan slot video bersih tidak dibuka
            // sebelum tunnelnya sehat + IP keluar terverifikasi
            // lewat jalur yang sama. VPN sistem tidak dihitung
            // sebagai IP terverifikasi. Slot Tanpa tunnel bebas.
            // Proxy port mati dipasang dulu agar tidak ada
            // WebView proses ini yang sempat jalur langsung.
            VpsTunnel.applyWebViewProxy(this, slot, () -> { });
            showVpsBlocked(theme);
            return;
        }
        boolean resetPending = Store.isResetPending(this, slot);
        if (resetPending) {
            Store.clearResetPending(this, slot);
            skipMarkOpenedOnce = true;
        } else {
            Store.markOpened(this, slot);
        }
        if (Store.isCleanVideoSlot(this, slot)) {
            String next = Store.markCleanVideoOpened(this, slot,
                    VpsTunnel.isActive(this));
            if (Store.CLEAN_CONTAMINATED.equals(next)) {
                Toast.makeText(this, "\u26A0\uFE0F Slot video bersih "
                        + "tercemar: dibuka tanpa tunnel sehat. "
                        + "Siapkan ulang dari reset.",
                        Toast.LENGTH_LONG).show();
            }
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(theme.background);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);

        // Top bar ringkas dua baris (1.3.15): baris 1 avatar +
        // nama + muat ulang/menu, baris 2 pill IP terverifikasi +
        // chip token. Pill tidak menutupi kotak chat.
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.VERTICAL);
        topBar.setBackgroundColor(theme.card);
        topBar.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topBar.addView(topRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = Ui.dp(this, 6);
        topBar.addView(statusRow, statusLp);

        String name = Store.slotName(this, slot);
        FrameLayout avatarWrap = new FrameLayout(this);
        java.io.File avatarFile = Store.avatarFile(this, slot);
        if (avatarFile.exists() && avatarFile.length() > 0) {
            ImageView photo = new ImageView(this);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory
                    .decodeFile(avatarFile.getAbsolutePath());
            if (bmp != null) {
                int size = Math.min(bmp.getWidth(), bmp.getHeight());
                android.graphics.Bitmap square = android.graphics.Bitmap.createBitmap(
                        bmp, (bmp.getWidth() - size) / 2, (bmp.getHeight() - size) / 2,
                        size, size);
                android.graphics.Bitmap scaled = android.graphics.Bitmap
                        .createScaledBitmap(square, 96, 96, true);
                android.graphics.Bitmap circle = android.graphics.Bitmap.createBitmap(
                        96, 96, android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Canvas canvas = new android.graphics.Canvas(circle);
                android.graphics.Paint paint = new android.graphics.Paint(
                        android.graphics.Paint.ANTI_ALIAS_FLAG);
                canvas.drawCircle(48, 48, 48, paint);
                paint.setXfermode(new android.graphics.PorterDuffXfermode(
                        android.graphics.PorterDuff.Mode.SRC_IN));
                canvas.drawBitmap(scaled, 0, 0, paint);
                photo.setImageBitmap(circle);
            }
            avatarWrap.addView(photo, new FrameLayout.LayoutParams(
                    Ui.dp(this, 36), Ui.dp(this, 36)));
        } else {
            TextView avatar = new TextView(this);
            avatar.setGravity(Gravity.CENTER);
            avatar.setTextColor(Color.WHITE);
            avatar.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            avatar.setTextSize(13);
            avatar.setText(Ui.initialOf(name, slot));
            avatar.setBackground(Ui.circle(Store.avatarColor(this, slot)));
            avatarWrap.addView(avatar, new FrameLayout.LayoutParams(
                    Ui.dp(this, 36), Ui.dp(this, 36)));
        }
        topRow.addView(avatarWrap, new LinearLayout.LayoutParams(
                Ui.dp(this, 36), Ui.dp(this, 36)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(Ui.text(this, name, 15, theme.dark ? theme.text : theme.primary, true));
        titles.addView(Ui.text(this,
                Store.PLATFORM_NAMES[Store.slotPlatform(this, slot)]
                        + " \u2022 Slot " + slot + " dari " + Store.SLOT_COUNT,
                11, theme.textMuted, false));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = Ui.dp(this, 10);
        topRow.addView(titles, tp);

        // Pill IP terverifikasi (1.3.15): hijau tunnel sehat + IP
        // keluar/negara, merah tunnel gagal/belum terverifikasi,
        // abu-abu slot Tanpa tunnel. Ketuk = detail status.
        ipPill = Ui.text(this, "\u25CF IP \u2014", 11, theme.text, true);
        ipPill.setSingleLine(true);
        ipPill.setEllipsize(android.text.TextUtils.TruncateAt.END);
        ipPill.setGravity(Gravity.CENTER_VERTICAL);
        ipPill.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        ipPill.setContentDescription("Status IP tunnel slot ini. "
                + "Ketuk untuk detail.");
        ipPill.setOnClickListener(v -> showIpPillDetail());
        statusRow.addView(ipPill, new LinearLayout.LayoutParams(0,
                Ui.dp(this, 34), 1f));

        // Chip token persen, kecil di top bar agar tidak menutupi kotak chat.
        tokenChip = new LinearLayout(this);
        tokenChip.setOrientation(LinearLayout.VERTICAL);
        tokenChip.setGravity(Gravity.CENTER);
        tokenChip.setPadding(Ui.dp(this, 8), Ui.dp(this, 4),
                Ui.dp(this, 8), Ui.dp(this, 5));
        tokenChip.setBackground(Ui.roundedStroke(theme.sagePale,
                theme.cardStroke, 1, 12, this));
        tokenChip.setContentDescription("Token akun ini. Ketuk untuk mengisi "
                + "sisa token dan persennya.");
        tokenChipText = Ui.text(this, "Token \u2014", 10,
                theme.dark ? theme.text : theme.primary, true);
        tokenChipText.setSingleLine(true);
        tokenChipText.setGravity(Gravity.CENTER);
        tokenChip.addView(tokenChipText);
        tokenChipBar = new FrameLayout(this);
        tokenChipBar.setBackground(Ui.rounded(theme.cardStroke, 999, this));
        tokenChipFill = new View(this);
        tokenChipFill.setBackground(Ui.rounded(theme.primary, 999, this));
        tokenChipBar.addView(tokenChipFill,
                new FrameLayout.LayoutParams(0, Ui.dp(this, 4)));
        LinearLayout.LayoutParams chipBarLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 4));
        chipBarLp.topMargin = Ui.dp(this, 3);
        tokenChip.addView(tokenChipBar, chipBarLp);
        if (cleanFirstSession) {
            tokenChipText.setText("\uD83C\uDFAC Video bersih");
        }
        tokenChip.setOnClickListener(v -> Ui.showEditSlotDialog(this, slot,
                this::updateTokenChip, s -> startPhotoPicker()));
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                Ui.dp(this, 118), Ui.dp(this, 34));
        chipLp.leftMargin = Ui.dp(this, 8);
        statusRow.addView(tokenChip, chipLp);
        updateTokenChip();
        updateIpPill();

        Button reload = iconButton(theme, "⟳", "Muat ulang");
        reload.setOnClickListener(v -> reloadSlotPage());
        topRow.addView(reload, new LinearLayout.LayoutParams(
                Ui.dp(this, 40), Ui.dp(this, 40)));

        Button menu = iconButton(theme, "⋮", "Menu slot");
        menu.setOnClickListener(v -> showMenu());
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                Ui.dp(this, 40), Ui.dp(this, 40));
        mp.leftMargin = Ui.dp(this, 4);
        topRow.addView(menu, mp);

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

        // Terima broadcast + perintah reset saat slot ini sedang berjalan.
        IntentFilter filter = new IntentFilter(Store.ACTION_BROADCAST);
        filter.addAction(Store.ACTION_RESET_SLOT);
        filter.addAction(VpsTunnel.ACTION_PROXY_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(broadcastReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(broadcastReceiver, filter);
        }

        // Pasang/cabut proxy DULU, muat halaman setelah callback-nya
        // selesai, agar muatan pertama tidak balapan dengan proxy.
        applyPendingCookies();
        lastProxySignature = proxySignature();
        VpsTunnel.applyWebViewProxy(this, slot, () -> {
            if (webView == null) return;
            if (VpsTunnel.slotBlocked(this, slot)) {
                recreate();
                return;
            }
            if (resetPending) {
                // Bersihkan cookie/localStorage/cache slot ini SEBELUM
                // memuat halaman platform, jangan pulihkan state lama.
                clearSessionData();
                webView.loadUrl(homeUrl());
            } else if (savedInstanceState == null) {
                webView.loadUrl(homeUrl());
            } else {
                webView.restoreState(savedInstanceState);
            }
        });
        scheduleTunnelWatchdog();
    }


    /**
     * Pill IP terverifikasi (1.3.15). Hijau hanya bila tunnel
     * slot ini sehat dan IP keluar terbukti lewat jalur yang
     * sama dengan halaman; merah bila butuh tunnel tetapi belum
     * sehat; abu-abu untuk slot Tanpa tunnel.
     */
    private void updateIpPill() {
        if (ipPill == null || slotTheme == null) return;
        VpsTunnel.SlotTunnelInfo info =
                VpsTunnel.slotTunnelInfo(this, slotNumber());
        String state = FailClosed.pillState(info.assignment, info.healthy);
        int bg;
        int fg;
        String label;
        if ("green".equals(state)) {
            bg = 0xFFD9F2D0;
            fg = 0xFF14532D;
            label = "\u25CF IP " + (info.exitIp.isEmpty()
                    ? "terverifikasi" : info.exitIp);
        } else if ("red".equals(state)) {
            bg = 0xFFF8D7DA;
            fg = 0xFF7F1D1D;
            label = "\u25CF IP belum terverifikasi \u00B7 tunnel "
                    + ("connecting".equals(info.phase)
                            ? "menghubungkan\u2026" : "belum sehat");
        } else {
            bg = slotTheme.sagePale;
            fg = slotTheme.textMuted;
            label = "\u25CF Tanpa tunnel \u00B7 jalur langsung";
        }
        if (slotTheme.dark && "grey".equals(state)) fg = slotTheme.text;
        ipPill.setText(label);
        ipPill.setTextColor(fg);
        ipPill.setBackground(Ui.roundedStroke(bg,
                slotTheme.cardStroke, 1, 999, this));
    }

    /** Detail status tunnel slot ini saat pill IP diketuk. */
    private void showIpPillDetail() {
        VpsTunnel.SlotTunnelInfo info =
                VpsTunnel.slotTunnelInfo(this, slotNumber());
        StringBuilder msg = new StringBuilder();
        msg.append("Penetapan: ")
                .append(FailClosed.assignmentLabel(info.assignment));
        if (Store.isCleanVideoSlot(this, slotNumber())) {
            msg.append(" (slot video bersih)");
        }
        msg.append("\nStatus: ");
        if (!FailClosed.requiresTunnel(info.assignment)) {
            msg.append("Tanpa tunnel, halaman lewat jalur langsung.");
        } else if (info.healthy) {
            msg.append("Tunnel sehat, IP keluar terverifikasi lewat "
                    + "jalur yang sama dengan halaman.");
        } else {
            msg.append("Tunnel belum sehat. Slot ini fail-closed: "
                    + "halaman dan unduhan ditahan, tidak dibuka "
                    + "lewat jalur langsung.");
        }
        if (!info.profileName.isEmpty()) {
            msg.append("\nProfil: ").append(info.profileName);
        }
        if (!info.exitIp.isEmpty()) {
            msg.append("\nIP keluar: ").append(info.exitIp);
        }
        msg.append("\nFase: ").append(info.phase);
        if (!info.progress.isEmpty()) {
            msg.append("\nProgres: ").append(info.progress);
        }
        if (!info.lastError.isEmpty()) {
            msg.append("\nTerakhir gagal: ").append(info.lastError);
        }
        android.app.AlertDialog dialog = Ui.dialogBuilder(this, slotTheme)
                .setTitle("Status tunnel slot " + slotNumber())
                .setMessage(msg.toString())
                .setPositiveButton("Tutup", null)
                .create();
        dialog.show();
        Ui.styleDialog(dialog, slotTheme);
    }

    /**
     * Muat ulang halaman slot dengan penjaga fail-closed: slot
     * yang tunnelnya belum sehat kembali ke layar tahan, bukan
     * reload jalur langsung.
     */
    private void reloadSlotPage() {
        if (webView == null) return;
        if (VpsTunnel.slotBlocked(this, slotNumber())) {
            webView.stopLoading();
            VpsTunnel.applyWebViewProxy(this, slotNumber(),
                    () -> recreate());
            return;
        }
        updateIpPill();
        webView.reload();
    }

    /** Buka halaman awal dengan penjaga fail-closed yang sama. */
    private void loadHomeGuarded() {
        if (webView == null) return;
        if (VpsTunnel.slotBlocked(this, slotNumber())) {
            webView.stopLoading();
            VpsTunnel.applyWebViewProxy(this, slotNumber(),
                    () -> recreate());
            return;
        }
        webView.loadUrl(homeUrl());
    }

    /**
     * Penjaga heartbeat tunnel selama slot terbuka (1.3.3): core
     * bisa dibunuh Android di tengah sesi; tanpa penjaga ini
     * ProxyController tetap menunjuk port mati sampai user memuat
     * ulang dan kena ERR_PROXY_CONNECTION_FAILED. Dicek tiap 15
     * detik; basi = cabut proxy + reshuffle otomatis (cooldown
     * pemicu dan batas rantai dashboard tetap berlaku).
     */
    private void scheduleTunnelWatchdog() {
        healthHandler.postDelayed(() -> {
            if (webView == null || isFinishing()) return;
            updateIpPill();
            if (VpsTunnel.slotBlocked(this, slotNumber())) {
                // Tunnel mati di tengah sesi: hentikan muatan,
                // pasang proxy port mati, picu pemulihan, lalu
                // layar tahan. Halaman yang sudah termuat tidak
                // boleh lanjut meminta subresource/websocket
                // lewat jalur langsung.
                webView.stopLoading();
                triggerAutoReshuffle(
                        "tunnel terputus (heartbeat basi)");
                if (!blockedRecreateDone) {
                    blockedRecreateDone = true;
                    VpsTunnel.applyWebViewProxy(this, slotNumber(),
                            () -> recreate());
                }
                return;
            }
            scheduleTunnelWatchdog();
        }, 5000);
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
        rl.setOnClickListener(v -> { closeDock(); reloadSlotPage(); });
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

        // Sinyal wilayah seperti 1.3.0 (1.3.8): TIDAK ada hook
        // document-start dan tidak ada override timezone/bahasa
        // secara bawaan. Hook kuota dipasang belakangan dari
        // scrapeTokenInfo setelah halaman termuat, seperti 1.3.0,
        // agar tidak mengubah sinyal halaman sejak awal. Override
        // timezone/bahasa hanya bila user menyalakannya manual
        // (opt-in) di dialog Edit slot, diterapkan di onPageStarted.

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    if (VpsTunnel.slotBlocked(SlotActivity.this,
                            slotNumber())) {
                        // Fail-closed: navigasi ditahan, tidak
                        // diteruskan ke jalur langsung/browser luar.
                        view.stopLoading();
                        Toast.makeText(SlotActivity.this,
                                "Tunnel belum sehat, halaman ditahan "
                                        + "(fail-closed).",
                                Toast.LENGTH_LONG).show();
                        return true;
                    }
                    return false; // tetap di dalam slot (termasuk halaman login)
                }
                if (VpsTunnel.slotBlocked(SlotActivity.this,
                        slotNumber())) {
                    return true;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Exception ignored) {
                }
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(
                    WebView view, WebResourceRequest request) {
                // Fail-closed untuk subresource/fetch/websocket
                // HTTP(S) yang melewati WebView: selama tunnel
                // slot ini belum sehat, permintaan diblokir di
                // sini juga (selain proxy port mati), tidak ada
                // yang lolos ke koneksi langsung.
                if (request != null && request.getUrl() != null) {
                    String scheme = request.getUrl().getScheme();
                    if (("http".equals(scheme) || "https".equals(scheme)
                            || "ws".equals(scheme) || "wss".equals(scheme))
                            && VpsTunnel.slotBlocked(SlotActivity.this,
                                    slotNumber())) {
                        return new WebResourceResponse("text/plain",
                                "UTF-8", 403, "Tunnel belum sehat",
                                null, new java.io.ByteArrayInputStream(
                                        new byte[0]));
                    }
                }
                return null;
            }

            @Override
            public void onPageStarted(WebView view, String url,
                                      android.graphics.Bitmap favicon) {
                pageLoaded = false;
                String tz = Store.effectiveTimezone(SlotActivity.this,
                        slotNumber());
                if (!tz.isEmpty()) {
                    view.evaluateJavascript(timezoneJs(tz), null);
                }
                String lang = Store.effectiveLanguage(SlotActivity.this,
                        slotNumber());
                if (!lang.isEmpty()) {
                    view.evaluateJavascript(languageJs(lang), null);
                }
                // Penjaga halaman putih: bila 25 detik halaman belum
                // selesai dan tunnel ternyata mati, cabut proxy dan
                // muat ulang jalur biasa (atau layar tahan bila
                // Wajib VPS). Bila tunnel hidup, beri tahu user.
                view.postDelayed(() -> {
                    if (pageLoaded || webView == null) return;
                    if (VpsTunnel.slotBlocked(SlotActivity.this,
                            slotNumber())) {
                        // Fail-closed: halaman putih karena tunnel
                        // mati TIDAK dimuat ulang tanpa proxy;
                        // slot kembali ke layar tahan + pemulihan.
                        triggerAutoReshuffle(
                                "halaman tidak termuat, tunnel mati");
                        VpsTunnel.applyWebViewProxy(
                                SlotActivity.this, slotNumber(),
                                () -> recreate());
                    } else {
                        Toast.makeText(SlotActivity.this,
                                "Halaman lambat lewat server VPS ini. "
                                        + "Coba Reshuffle config lain di "
                                        + "tab VPS bila tetap kosong.",
                                Toast.LENGTH_LONG).show();
                    }
                }, 25000);
            }

            @Override
            public void onReceivedError(WebView view,
                    android.webkit.WebResourceRequest request,
                    android.webkit.WebResourceError error) {
                if (request == null || !request.isForMainFrame()) return;
                progress.setVisibility(ProgressBar.GONE);
                int code = error == null ? 0 : error.getErrorCode();
                String desc = error == null || error.getDescription() == null
                        ? "" : error.getDescription().toString();
                // Error proxy/koneksi frame utama saat tunnel
                // seharusnya aktif (1.3.3, laporan Alea:
                // ERR_PROXY_CONNECTION_FAILED) memicu pemulihan yang
                // sama seperti halaman error Muse: cabut proxy mati,
                // reshuffle config berikutnya otomatis, kembali ke
                // slot setelah lolos uji. Syaratnya tunnel MEMANG
                // diharapkan aktif (fase terhubung/menghubungkan atau
                // Wajib VPS) — bukan slotProxyPort()>0, karena saat
                // core mati heartbeat basi dan port terbaca 0.
                if (VpsTunnel.isProxyLoadError(code, desc)
                        && triggerAutoReshuffle(
                                "koneksi proxy gagal (" + desc + ")")) {
                    return;
                }
                Toast.makeText(SlotActivity.this,
                        "Halaman gagal dimuat"
                                + (VpsTunnel.slotProxyPort(SlotActivity.this, slotNumber()) > 0
                                        ? " lewat server VPS ini. Coba "
                                                + "Reshuffle config lain "
                                                + "di tab VPS."
                                        : ". Periksa koneksi lalu "
                                                + "muat ulang."),
                        Toast.LENGTH_LONG).show();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pageLoaded = true;
                // Halaman error Muse ("Ada masalah") saat tunnel aktif
                // biasanya berarti server config gratis ditolak Muse:
                // beri petunjuk sekali, tanpa menutupi kotak chat.
                if (!cleanFirstSession && !museErrorHintShown
                        && VpsTunnel.tunnelExpectedForSlot(
                                SlotActivity.this, slotNumber())) {
                    // Deteksi halaman error Muse yang ketat (1.3.1):
                    // frasa "Ada masalah" saja TIDAK cukup karena frasa
                    // itu bisa muncul di isi percakapan yang termuat
                    // normal (toast palsu di 1.3.0). Halaman error asli
                    // itu pendek, memuat tombol "Coba lagi", dan TIDAK
                    // memuat kotak chat/sidebar obrolan.
                    view.postDelayed(() -> view.evaluateJavascript(
                            "(function(){var t=document.body?"
                                    + "document.body.innerText:'';"
                                    + "var chat=!!document.querySelector("
                                    + "'textarea,[contenteditable=true]');"
                                    + "var side=t.indexOf('Obrolan utama')>=0"
                                    + "||t.indexOf('Obrolan selingan')>=0;"
                                    + "return (t.length<800"
                                    + "&&t.indexOf('Ada masalah')>=0"
                                    + "&&t.indexOf('Coba lagi')>=0"
                                    + "&&!chat&&!side)?'error':'ok';})()",
                            value -> {
                                if (value != null
                                        && value.contains("error")
                                        && !museErrorHintShown) {
                                    museErrorHintShown = true;
                                    triggerAutoReshuffle(
                                            "halaman Muse menampilkan "
                                                    + "\u201CAda masalah\u201D");
                                }
                            }), 2500);
                }
                progress.setVisibility(ProgressBar.GONE);
                CookieManager.getInstance().flush();
                if (cleanFirstSession) {
                    // Sesi pertama slot video bersih (1.3.12): TANPA
                    // hook kuota, token scrape, scrape profil, cek
                    // cangkang kosong, atau broadcast injection.
                    // Sinyal halaman persis bawaan seperti 1.3.0.
                    return;
                }
                scheduleEmptyShellCheck(view);
                // Kirim broadcast pending untuk slot ini setelah halaman termuat.
                broadcastRetries = 0;
                view.postDelayed(SlotActivity.this::tryDeliverBroadcast, 1200);
                // Ambil foto/nama profil akun yang login (best-effort).
                view.postDelayed(SlotActivity.this::scrapeProfile, 2800);
                // Persen token dari halaman + perkiraan token percakapan.
                view.postDelayed(SlotActivity.this::scrapeTokenInfo, 1400);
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
                // Batalkan callback lama agar input lama tidak macet.
                deliverFileResult(null);
                fileCallback = callback;
                showAttachmentChooser(params);
                return true;
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition, mimeType, length) -> {
            String decision = FailClosed.downloadDecision(
                    Store.slotVpsAssignment(this, slotNumber()),
                    VpsTunnel.tunnelHealthyForSlot(this, slotNumber()));
            if ("reject".equals(decision)) {
                Toast.makeText(this,
                        "Unduhan ditolak: tunnel slot ini belum sehat "
                                + "(fail-closed).",
                        Toast.LENGTH_LONG).show();
                return;
            }
            if ("via-tunnel".equals(decision)) {
                // Unduh lewat proxy tunnel yang sama, bukan
                // dilempar ke browser luar jalur langsung.
                downloadViaTunnel(url, userAgent, contentDisposition,
                        mimeType);
                return;
            }
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception ignored) {
            }
        });
    }


    /**
     * Unduhan slot fail-closed lewat proxy tunnel sehat (1.3.15).
     * Hanya http/https; blob/data ditolak jujur karena tidak bisa
     * diunduh lewat proxy dari sini. Hasil disimpan ke folder
     * unduhan aplikasi dan diberitahukan ke user.
     */
    private void downloadViaTunnel(String url, String userAgent,
                                   String contentDisposition,
                                   String mimeType) {
        if (url == null || !(url.startsWith("https://")
                || url.startsWith("http://"))) {
            Toast.makeText(this,
                    "Unduhan jenis ini tidak bisa lewat tunnel dari "
                            + "sini, ditolak agar IP tidak bocor.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        int port = VpsTunnel.slotProxyPort(this, slotNumber());
        if (port <= 0) {
            Toast.makeText(this,
                    "Unduhan ditolak: tunnel slot ini belum sehat "
                            + "(fail-closed).",
                    Toast.LENGTH_LONG).show();
            return;
        }
        String name = "bukit-unduhan";
        try {
            String guessed = android.webkit.URLUtil.guessFileName(
                    url, contentDisposition, mimeType);
            if (guessed != null && !guessed.trim().isEmpty()) {
                name = guessed.replaceAll("[^A-Za-z0-9._-]", "_");
            }
        } catch (Exception ignored) {
        }
        final String fileName = name;
        Toast.makeText(this, "Mengunduh lewat tunnel\u2026",
                Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String result;
            try {
                Proxy proxy = new Proxy(Proxy.Type.HTTP,
                        new InetSocketAddress("127.0.0.1", port));
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(url).openConnection(proxy);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(60000);
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null && !cookie.isEmpty()) {
                    conn.setRequestProperty("Cookie", cookie);
                }
                if (userAgent != null && !userAgent.isEmpty()) {
                    conn.setRequestProperty("User-Agent", userAgent);
                }
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new java.io.IOException("HTTP " + code);
                }
                java.io.File dir = getExternalFilesDir(
                        android.os.Environment.DIRECTORY_DOWNLOADS);
                if (dir == null) dir = getFilesDir();
                if (!dir.exists()) dir.mkdirs();
                java.io.File out = new java.io.File(dir, fileName);
                try (InputStream in = conn.getInputStream();
                     OutputStream os = new FileOutputStream(out)) {
                    byte[] buf = new byte[16384];
                    int r;
                    while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
                }
                result = "Unduhan selesai lewat tunnel: " + out.getName();
            } catch (Exception e) {
                result = "Unduhan lewat tunnel gagal: " + e.getMessage();
            }
            final String msg = result;
            runOnUiThread(() -> Toast.makeText(this, msg,
                    Toast.LENGTH_LONG).show());
        }).start();
    }

    /**
     * Cangkang chat kosong berkepanjangan (1.3.2): kotak "Kirim pesan"
     * ada tetapi isi percakapan tidak pernah termuat saat tunnel aktif
     * = server config tidak stabil untuk sesi Muse sungguhan.
     * Dicek dua kali berjarak 12 detik; keduanya harus kosong sebelum
     * memicu reshuffle. Percakapan baru yang sehat menampilkan sapaan
     * + saran (teks jauh lebih panjang) dan riwayat termuat memuat
     * sidebar/pesan, jadi tidak ikut terpicu.
     */
    private void scheduleEmptyShellCheck(WebView view) {
        if (Store.slotPlatform(this, slotNumber()) != Store.PLATFORM_MUSE
                || !VpsTunnel.tunnelExpectedForSlot(this, slotNumber())) return;
        healthHandler.postDelayed(() -> checkEmptyShell(view), 12000);
    }

    private void checkEmptyShell(WebView view) {
        if (webView == null || view != webView || isFinishing()) return;
        if (!VpsTunnel.tunnelExpectedForSlot(this, slotNumber())) return;
        view.evaluateJavascript(
                "(function(){var t=document.body?"
                        + "document.body.innerText.trim():'';"
                        + "var chat=!!document.querySelector("
                        + "'textarea,[contenteditable=true]');"
                        + "var side=t.indexOf('Obrolan utama')>=0"
                        + "||t.indexOf('Obrolan selingan')>=0;"
                        + "var err=t.indexOf('Ada masalah')>=0"
                        + "&&t.indexOf('Coba lagi')>=0;"
                        + "return (chat&&!side&&!err&&t.length<160)"
                        + "?'empty':'ok';})()",
                value -> {
                    if (value != null && value.contains("empty")) {
                        emptyShellChecks++;
                        if (emptyShellChecks >= 2) {
                            emptyShellChecks = 0;
                            triggerAutoReshuffle(
                                    "isi percakapan Muse tidak "
                                            + "termuat lewat server ini");
                        } else {
                            healthHandler.postDelayed(
                                    () -> checkEmptyShell(view), 12000);
                        }
                    } else {
                        emptyShellChecks = 0;
                    }
                });
    }

    /**
     * Minta dashboard melakukan reshuffle config berikutnya otomatis
     * dan kembali ke slot ini setelah tunnel baru lolos uji. Cooldown
     * 45 detik antar pemicu dari slot; batas total percobaan dijaga
     * rantai reshuffle di dashboard (maks. 8, lalu berhenti dengan
     * pesan jelas).
     */
    private boolean triggerAutoReshuffle(String reason) {
        return triggerAutoReshuffle(reason, false);
    }

    private boolean triggerAutoReshuffle(String reason, boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - lastAutoReshuffleTriggerAt
                < AUTO_RESHUFFLE_COOLDOWN_MS) return false;
        // Fail-closed (1.3.15): semua slot selain Tanpa tunnel
        // boleh memicu pemulihan saat tunnelnya belum sehat,
        // tanpa menunggu saklar Wajib VPS. Slot Tanpa tunnel
        // tidak ikut reshuffle.
        if (!VpsTunnel.failClosedForSlot(this, slotNumber())) {
            return false;
        }
        // Sudah sehat dan pemicunya bukan halaman Muse error:
        // jangan reshuffle (status error profil lama/duplikat
        // tidak boleh mengacak lagi, 1.3.9).
        boolean pageError = reason.contains("Ada masalah")
                || reason.contains("isi percakapan Muse");
        if (!pageError && VpsTunnel.isHealthyForSlot(
                this, slotNumber())) return false;
        lastAutoReshuffleTriggerAt = now;
        Toast.makeText(this,
                "Server VPS ini tidak stabil (" + reason
                        + "). Mengacak config lain otomatis\u2026",
                Toast.LENGTH_LONG).show();
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_AUTO_RESHUFFLE_SLOT,
                slotNumber());
        intent.putExtra(MainActivity.EXTRA_AUTO_RESHUFFLE_REASON, reason);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        // Pasang proxy port mati DULU (fail-closed): selama
        // reshuffle berjalan slot ini tertahan total, tidak ada
        // permintaan yang jatuh ke koneksi langsung. Tunnel baru
        // memasang proxy sehatnya lagi lewat broadcast perubahan.
        if (webView != null) webView.stopLoading();
        VpsTunnel.blockWebViewProxy(this, () -> {
            if (!isFinishing()) startActivity(intent);
        });
        return true;
    }

    /**
     * Lock Timezone slot (1.3.2): override zona waktu yang dilihat
     * halaman (Intl.DateTimeFormat + Date.getTimezoneOffset) sejak
     * halaman mulai dimuat, sesuai pilihan slot ini.
     */
    private String timezoneJs(String tz) {
        return "(function(){try{var TZ='" + tz + "';"
                + "if(window.__bukitTz===TZ)return;window.__bukitTz=TZ;"
                + "var ODTF=Intl.DateTimeFormat;"
                + "function NDTF(l,o){o=o||{};if(!o.timeZone)o.timeZone=TZ;"
                + "return new ODTF(l,o);}"
                + "NDTF.prototype=ODTF.prototype;"
                + "NDTF.supportedLocalesOf=ODTF.supportedLocalesOf;"
                + "Intl.DateTimeFormat=NDTF;"
                + "var fmt=new ODTF('en-US',{timeZone:TZ,hour12:false,"
                + "year:'numeric',month:'2-digit',day:'2-digit',"
                + "hour:'2-digit',minute:'2-digit',second:'2-digit'});"
                + "Date.prototype.getTimezoneOffset=function(){try{"
                + "var parts={};fmt.formatToParts(this).forEach(function(p){"
                + "parts[p.type]=p.value;});"
                + "var asUTC=Date.UTC(+parts.year,+parts.month-1,+parts.day,"
                + "(+parts.hour)%24,+parts.minute,+parts.second);"
                + "return Math.round((this.getTime()-asUTC)/60000);"
                + "}catch(e){return 0;}};"
                + "}catch(e){}})()";
    }

    /**
     * Bahasa halaman slot (1.3.7): override navigator.language/
     * languages sejak document-start agar sinyal bahasa halaman
     * mengikuti preset wilayah, bukan bahasa perangkat. Header
     * Accept-Language WebView tidak punya API per slot, jadi yang
     * diubah sinyal yang dibaca halaman lewat JavaScript.
     */
    private String languageJs(String lang) {
        String base = lang.contains("-")
                ? lang.substring(0, lang.indexOf('-')) : lang;
        return "(function(){try{var L='" + lang + "';"
                + "if(window.__bukitLang===L)return;window.__bukitLang=L;"
                + "Object.defineProperty(navigator,'language',"
                + "{get:function(){return L;},configurable:true});"
                + "Object.defineProperty(navigator,'languages',"
                + "{get:function(){return [L,'" + base + "','en'];},"
                + "configurable:true});"
                + "}catch(e){}})()";
    }

    /**
     * Paste Cookies (1.3.2): cookie pending dari dialog Edit
     * diterapkan ke CookieManager sesi slot ini untuk domain
     * platformnya, lalu file pending dihapus. Format diterima:
     * header "nama=nilai; nama2=nilai2", baris Netscape, atau JSON
     * array [{name,value,domain}]. Cookie tidak pernah ditampilkan
     * lagi di UI dan tidak ikut backup.
     */
    private boolean applyPendingCookies() {
        if (Store.isCleanVideoSlot(this, slotNumber())) {
            Store.takePendingCookies(this, slotNumber());
            return false;
        }
        String raw = Store.takePendingCookies(this, slotNumber());
        if (raw == null || raw.trim().isEmpty()) return false;
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        String home = homeUrl();
        int applied = 0;
        try {
            String trimmed = raw.trim();
            if (trimmed.startsWith("[")) {
                org.json.JSONArray arr = new org.json.JSONArray(trimmed);
                for (int i = 0; i < arr.length(); i++) {
                    org.json.JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String name = o.optString("name", "");
                    String value = o.optString("value", "");
                    String domain = o.optString("domain", "");
                    if (name.isEmpty()) continue;
                    String url = domain.isEmpty() ? home
                            : "https://" + domain.replaceFirst("^\\.", "");
                    cm.setCookie(url, name + "=" + value
                            + "; Path=/; Secure");
                    applied++;
                }
            } else if (trimmed.contains("\t")) {
                for (String line : trimmed.split("\n")) {
                    String[] f = line.trim().split("\t");
                    if (f.length >= 7 && !f[5].isEmpty()) {
                        String url = "https://"
                                + f[0].replaceFirst("^\\.", "");
                        cm.setCookie(url, f[5] + "=" + f[6]
                                + "; Path=" + (f[2].isEmpty() ? "/" : f[2])
                                + "; Secure");
                        applied++;
                    }
                }
            } else {
                for (String pair : trimmed.split(";")) {
                    String kv = pair.trim();
                    int eq = kv.indexOf('=');
                    if (eq <= 0) continue;
                    String name = kv.substring(0, eq).trim();
                    String low = name.toLowerCase(Locale.ROOT);
                    if (low.equals("path") || low.equals("domain")
                            || low.equals("expires")
                            || low.equals("max-age")
                            || low.equals("samesite")) continue;
                    cm.setCookie(home, kv + "; Path=/; Secure");
                    applied++;
                }
            }
        } catch (Exception ignored) {
        }
        cm.flush();
        if (applied > 0) {
            Toast.makeText(this, applied
                    + " cookie diterapkan ke sesi slot ini",
                    Toast.LENGTH_LONG).show();
        }
        return applied > 0;
    }

    /** Kirim hasil file chooser tepat sekali (null = batal). */
    private void deliverFileResult(Uri[] result) {
        if (fileCallback != null) {
            ValueCallback<Uri[]> cb = fileCallback;
            fileCallback = null;
            cb.onReceiveValue(result);
        }
    }

    private boolean acceptMatches(String[] acceptTypes, String kind) {
        if (acceptTypes == null || acceptTypes.length == 0) return true;
        for (String t : acceptTypes) {
            if (t == null) continue;
            String type = t.trim().toLowerCase(Locale.ROOT);
            if (type.isEmpty() || "*/*".equals(type)) return true;
            if (type.startsWith(kind + "/")) return true;
            if ("image".equals(kind) && (type.endsWith(".jpg") || type.endsWith(".jpeg")
                    || type.endsWith(".png") || type.endsWith(".gif")
                    || type.endsWith(".webp") || type.endsWith(".heic"))) return true;
            if ("video".equals(kind) && (type.endsWith(".mp4") || type.endsWith(".mov")
                    || type.endsWith(".webm") || type.endsWith(".mkv"))) return true;
        }
        return false;
    }

    /**
     * Tombol + / lampiran di percakapan (Muse, Claude, Gemini, ChatGPT):
     * tawarkan kamera DAN galeri/file, menghormati accept types halaman
     * (gambar/video/dokumen) dan mode multiple dari createIntent().
     */
    private void showAttachmentChooser(WebChromeClient.FileChooserParams params) {
        String[] accept = params.getAcceptTypes();
        boolean wantImage = acceptMatches(accept, "image");
        boolean wantVideo = acceptMatches(accept, "video");
        List<String> items = new ArrayList<>();
        List<String> actions = new ArrayList<>();
        if (wantImage) {
            items.add("\uD83D\uDCF7  Ambil foto (kamera)");
            actions.add("camera_photo");
        }
        if (wantVideo) {
            items.add("\uD83C\uDFA5  Rekam video (kamera)");
            actions.add("camera_video");
        }
        items.add(wantImage || wantVideo
                ? "\uD83D\uDDBC  Pilih dari galeri/file"
                : "\uD83D\uDCC1  Pilih file");
        actions.add("gallery");
        if (items.size() == 1) {
            launchGalleryChooser(params);
            return;
        }
        // Ketuk di luar dialog / Back = batal: callback dikirim null agar
        // input lampiran di halaman tidak macet.
        Ui.showThemedMenu(this, "Lampirkan", null, items, null, which -> {
            switch (actions.get(which)) {
                case "camera_photo": launchCamera(false, params); break;
                case "camera_video": launchCamera(true, params); break;
                default: launchGalleryChooser(params); break;
            }
        }, () -> deliverFileResult(null));
    }

    private void launchGalleryChooser(WebChromeClient.FileChooserParams params) {
        Intent intent = params.createIntent();
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_FILE_CHOOSER);
        } catch (Exception e) {
            deliverFileResult(null);
            Toast.makeText(this, "Tidak ada aplikasi pemilih file",
                    Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Kamera lewat delegasi ACTION_IMAGE_CAPTURE / ACTION_VIDEO_CAPTURE:
     * aplikasi kamera yang mengambil gambar, Bukit Manager tidak meminta
     * izin CAMERA. Hasil ditulis ke URI FileProvider sendiri.
     */
    private void launchCamera(boolean video,
                              WebChromeClient.FileChooserParams params) {
        String stamp = new java.text.SimpleDateFormat("yyyyMMdd_HHmmss",
                Locale.ROOT).format(new java.util.Date());
        pendingCameraFile = new File(FileProvider.cameraDir(this),
                (video ? "VID_" : "IMG_") + stamp + (video ? ".mp4" : ".jpg"));
        pendingCameraUri = FileProvider.uriForFile(this, pendingCameraFile);
        Intent intent = new Intent(video
                ? MediaStore.ACTION_VIDEO_CAPTURE
                : MediaStore.ACTION_IMAGE_CAPTURE);
        intent.putExtra(MediaStore.EXTRA_OUTPUT, pendingCameraUri);
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri("hasil kamera", pendingCameraUri));
        // Beri izin tulis/baca ke aplikasi kamera yang akan menangani intent.
        List<android.content.pm.ResolveInfo> handlers = getPackageManager()
                .queryIntentActivities(intent,
                        android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
        for (android.content.pm.ResolveInfo info : handlers) {
            grantUriPermission(info.activityInfo.packageName, pendingCameraUri,
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                            | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        try {
            startActivityForResult(intent, REQ_FILE_CHOOSER);
        } catch (Exception e) {
            pendingCameraFile = null;
            pendingCameraUri = null;
            // Kamera tidak tersedia: tawarkan galeri sebagai jalan keluar.
            Toast.makeText(this, "Kamera tidak tersedia, pilih dari galeri",
                    Toast.LENGTH_SHORT).show();
            launchGalleryChooser(params);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PHOTO) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                handlePhotoResult(data.getData());
            }
            return;
        }
        if (requestCode == REQ_FILE_CHOOSER && fileCallback != null) {
            Uri[] result = null;
            if (pendingCameraUri != null) {
                // Hasil kamera: file ditulis aplikasi kamera ke URI kita.
                if (resultCode == RESULT_OK && pendingCameraFile != null
                        && pendingCameraFile.exists()
                        && pendingCameraFile.length() > 0) {
                    result = new Uri[]{pendingCameraUri};
                } else if (pendingCameraFile != null && pendingCameraFile.exists()) {
                    pendingCameraFile.delete(); // batal/gagal: bersihkan file kosong
                }
                pendingCameraFile = null;
                pendingCameraUri = null;
            } else if (resultCode == RESULT_OK && data != null) {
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
            deliverFileResult(result);
        }
    }

    private void startPhotoPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {
            startActivityForResult(intent, REQ_PHOTO);
        } catch (Exception e) {
            Toast.makeText(this, "Tidak ada aplikasi pemilih foto",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void handlePhotoResult(Uri uri) {
        final int slot = slotNumber();
        new Thread(() -> {
            boolean ok = false;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in != null) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        bos.write(buf, 0, r);
                        if (bos.size() > 5_000_000) break;
                    }
                    ok = Store.saveAvatarManual(this, slot, bos.toByteArray());
                }
            } catch (Exception ignored) {
            }
            final boolean success = ok;
            runOnUiThread(() -> Toast.makeText(this, success
                            ? "Foto profil tersimpan"
                            : "Gagal menyimpan foto (maks 5 MB)",
                    Toast.LENGTH_LONG).show());
        }).start();
    }

    /**
     * Perbarui chip token di top bar. Prioritas sumber angka (selalu
     * berlabel jujur): 1) persen sisa isian manual user, 2) persen yang
     * benar-benar tampil di halaman platform, 3) perkiraan token dari teks
     * percakapan yang terlihat (~4 karakter/token, BUKAN sisa kuota).
     */
    private void updateTokenChip() {
        if (tokenChipText == null) return;
        int slot = slotNumber();
        int manualPct = Store.slotTokenPercent(this, slot);
        String manualToken = Store.slotToken(this, slot);
        int pagePct = Store.usagePercent(this, slot);
        boolean pageRemaining = Store.usagePercentIsRemaining(this, slot);
        String label;
        int fillPct = -1;
        boolean realQuota = pagePct >= 0
                && "sesi".equals(Store.usageSource(this, slot));
        if (realQuota && pageRemaining) {
            label = "Kuota Muse sisa " + pagePct + "%";
            fillPct = pagePct;
        } else if (manualPct >= 0) {
            label = "Sisa token " + manualPct + "%"
                    + (manualToken.isEmpty() ? "" : " \u2022 " + manualToken);
            fillPct = manualPct;
        } else if (!manualToken.isEmpty()) {
            label = "Sisa token " + manualToken;
        } else if (pagePct >= 0 && pageRemaining) {
            label = "Sisa token " + pagePct + "% (halaman)";
            fillPct = pagePct;
        } else if (pagePct >= 0) {
            label = "Token terpakai " + pagePct + "% (halaman)";
            fillPct = pagePct;
        } else if (estimatedChatTokens >= 0) {
            label = "\u2248" + formatTokenCount(estimatedChatTokens)
                    + " token chat (perkiraan)";
        } else {
            label = "Token \u2014 ketuk isi";
        }
        tokenChipText.setText(label);
        final int fp = fillPct;
        tokenChipBar.post(() -> {
            int w = tokenChipBar.getWidth();
            ViewGroup.LayoutParams lp = tokenChipFill.getLayoutParams();
            lp.width = fp < 0 ? 0 : Math.max(Ui.dp(this, 5), (int) (w * fp / 100f));
            tokenChipFill.setLayoutParams(lp);
        });
    }

    private static String formatTokenCount(long tokens) {
        if (tokens >= 1000) {
            double rb = tokens / 1000.0;
            return (rb >= 100 ? String.valueOf(Math.round(rb))
                    : String.format(Locale.ROOT, "%.1f", rb).replace('.', ','))
                    + "rb";
        }
        return String.valueOf(tokens);
    }

    /**
     * Baca persen pemakaian yang tampil di halaman (bila ada) dan hitung
     * perkiraan token teks percakapan yang termuat. Ringan: hanya membaca
     * innerText area utama, dijalankan berkala 7 detik saat slot tampil.
     */

    /**
     * Sinkron kuota asli Muse (1.3.0, pola muse-switcher MIT): pasang
     * hook fetch/XHR di halaman Muse slot ini; respons JSON yang
     * halamannya sendiri minta ke endpoint usage/quota/plan dibaca
     * field persennya (percent_used/percent_remaining/dll.) dan
     * disimpan ke window.__bukitQuota. Juga baca cache kuota yang
     * Muse simpan di localStorage sesi ini. Tidak ada permintaan
     * tambahan ke server dan tidak ada angka karangan: bila halaman
     * tidak pernah memuat data kuota, tidak ada yang dilaporkan.
     */
    /**
     * JS hook kuota. Muse memuat data langganan/kuota lewat server
     * action subscription + WebSocket (pola yang sama yang dibaca
     * muse-switcher), bukan selalu fetch JSON berfield percent_*.
     * Karena itu scan mencakup: fetch/XHR (semua /api/ + keyword),
     * pesan WebSocket, dan cache local/sessionStorage sesi ini.
     * Field yang dikenali: persen terpakai/sisa berbagai nama,
     * fraksi 0-1, dan pasangan used/total atau remaining/total
     * berkonteks kuota. Tanpa permintaan tambahan, tanpa karangan.
     */
    private String quotaHookJs() {
        return "(function(){"
                + "if(window.__bukitQuotaHook)return;window.__bukitQuotaHook=1;"
                + "function setQ(used,rem){used=Math.max(0,Math.min(100,Math.round(used)));"
                + "rem=Math.max(0,Math.min(100,Math.round(rem)));"
                + "window.__bukitQuota={used:used,remaining:rem,at:Date.now()};}"
                + "function num(re,txt){var m=txt.match(re);"
                + "return m?parseFloat(m[1]):null;}"
                + "function scan(txt){try{if(!txt||typeof txt!=='string'"
                + "||txt.length>600000)return;"
                + "var um=num(/\"[a-z_]*(?:percent_used|used_percent|usage_percent|percentUsed|usedPercent|usagePercent|planUsedPercent|quota_used_percent|used_percentage|percentage_used|weekly_usage_percent|base_usage_percent)\"\\s*:\\s*(\\d+(?:\\.\\d+)?)/i,txt);"
                + "var rm=num(/\"[a-z_]*(?:percent_remaining|remaining_percent|percentRemaining|remainingPercent|planRemainingPercent|quota_remaining_percent|remaining_percentage|percentage_remaining)\"\\s*:\\s*(\\d+(?:\\.\\d+)?)/i,txt);"
                + "if(um!==null||rm!==null){var u=um!==null?um:100-rm;"
                + "var r=rm!==null?rm:100-u;setQ(u,r);return;}"
                + "var uf=num(/\"[a-z_]*(?:used_fraction|usage_fraction|usedFraction|usageFraction)\"\\s*:\\s*(0(?:\\.\\d+)?|1(?:\\.0+)?)/i,txt);"
                + "var rf=num(/\"[a-z_]*(?:remaining_fraction|remainingFraction)\"\\s*:\\s*(0(?:\\.\\d+)?|1(?:\\.0+)?)/i,txt);"
                + "if(uf!==null||rf!==null){var u2=uf!==null?uf*100:100-rf*100;"
                + "setQ(u2,100-u2);return;}"
                + "if(/quota|usage|subscription|plan|limit/i.test(txt)){"
                + "var used=num(/\"(?:quota_used|used_quota|usage_used|used)\"\\s*:\\s*(\\d+(?:\\.\\d+)?)/i,txt);"
                + "var rem2=num(/\"(?:quota_remaining|remaining_quota|usage_remaining|remaining)\"\\s*:\\s*(\\d+(?:\\.\\d+)?)/i,txt);"
                + "var tot=num(/\"(?:quota_total|total_quota|usage_total|quota_limit|limit|total)\"\\s*:\\s*(\\d+(?:\\.\\d+)?)/i,txt);"
                + "if(tot&&tot>0&&used!==null&&used<=tot){setQ(used/tot*100,100-used/tot*100);return;}"
                + "if(tot&&tot>0&&rem2!==null&&rem2<=tot){setQ(100-rem2/tot*100,rem2/tot*100);return;}"
                + "}}catch(e){}}"
                + "window.__bukitScanQuotaCache=function(){try{"
                + "var stores=[];try{stores.push(localStorage);}catch(e){}"
                + "try{stores.push(sessionStorage);}catch(e){}"
                + "for(var s=0;s<stores.length;s++){var st=stores[s];"
                + "for(var i=0;i<st.length;i++){var k=st.key(i);"
                + "var v=k?st.getItem(k):null;"
                + "if(v&&(v.indexOf('percent')>=0||v.indexOf('quota')>=0"
                + "||v.indexOf('usage')>=0||/quota|usage|plan|limit|billing|subscription/i.test(k)))scan(v);}}"
                + "}catch(e){}};"
                + "try{window.__bukitScanQuotaCache();}catch(e){}"
                + "var of=window.fetch;"
                + "if(of){window.fetch=function(){var p=of.apply(this,arguments);"
                + "try{var u=typeof arguments[0]==='string'?arguments[0]:(arguments[0]&&arguments[0].url)||'';"
                + "if(/usage|quota|limit|billing|plan|subscription|\\/api\\//i.test(u)){"
                + "p.then(function(r){try{if(r&&r.ok){"
                + "r.clone().text().then(scan).catch(function(){});}}catch(e){}})"
                + ".catch(function(){});}}catch(e){}return p;};}"
                + "var oo=XMLHttpRequest.prototype.open,os=XMLHttpRequest.prototype.send;"
                + "XMLHttpRequest.prototype.open=function(m,u){this.__bukitUrl=u;return oo.apply(this,arguments);};"
                + "XMLHttpRequest.prototype.send=function(){var x=this;"
                + "if(/usage|quota|limit|billing|plan|subscription|\\/api\\//i.test(x.__bukitUrl||'')){"
                + "x.addEventListener('load',function(){try{scan(x.responseText||'');}catch(e){}});}"
                + "return os.apply(this,arguments);};"
                // Data kuota Muse juga datang lewat WebSocket sesi.
                + "var OW=window.WebSocket;"
                + "if(OW&&!OW.__bukitHooked){var NW=function(u,p){"
                + "var ws=p!==undefined?new OW(u,p):new OW(u);"
                + "try{ws.addEventListener('message',function(ev){try{"
                + "if(typeof ev.data==='string')scan(ev.data);"
                + "else if(ev.data&&ev.data.text)ev.data.text().then(scan).catch(function(){});"
                + "}catch(e){}});}catch(e){}return ws;};"
                + "NW.prototype=OW.prototype;NW.__bukitHooked=1;"
                + "NW.CONNECTING=OW.CONNECTING;NW.OPEN=OW.OPEN;"
                + "NW.CLOSING=OW.CLOSING;NW.CLOSED=OW.CLOSED;"
                + "window.WebSocket=NW;}"
                + "})()";
    }

    private void installQuotaHook() {
        if (cleanFirstSession) return;
        if (webView == null
                || Store.slotPlatform(this, slotNumber()) != Store.PLATFORM_MUSE) return;
        webView.evaluateJavascript(quotaHookJs(), null);
    }

    private void scrapeTokenInfo() {
        if (cleanFirstSession) return;
        if (webView == null || !pageLoaded) return;
        installQuotaHook();
        String js = "(function(){"
                + "var out={pct:-1,kind:'',usage:'',chars:0,quotaUsed:-1,quotaRem:-1};"
                + "try{if(window.__bukitScanQuotaCache)window.__bukitScanQuotaCache();}catch(e){}"
                + "try{if(window.__bukitQuota){out.quotaUsed=window.__bukitQuota.used;"
                + "out.quotaRem=window.__bukitQuota.remaining;}}catch(e){}"
                + "try{"
                + "var main=document.querySelector('main,[role=main],article')"
                + "||document.body;"
                + "var raw=main?main.innerText||'':'';"
                + "out.chars=raw.length;"
                + "var text=raw.replace(/\\s+/g,' ');"
                + "var m=null;"
                + "var rem=[/(\\d{1,3}(?:[.,]\\d+)?)\\s*%\\s*(remaining|left|tersisa|sisa)/i,"
                + "/(remaining|tersisa|sisa)[^0-9%]{0,30}(\\d{1,3}(?:[.,]\\d+)?)\\s*%/i];"
                + "var used=[/(\\d{1,3}(?:[.,]\\d+)?)\\s*%\\s*(used|terpakai)/i,"
                + "/(used|terpakai|usage|pemakaian)[^0-9%]{0,30}(\\d{1,3}(?:[.,]\\d+)?)\\s*%/i,"
                + "/(\\d{1,3}(?:[.,]\\d+)?)\\s*%\\s*of your[^.]{0,40}(limit|usage|quota|kuota)/i];"
                + "for(var i=0;i<rem.length&&!m;i++){m=text.match(rem[i]);"
                + "if(m)out.kind='remaining';}"
                + "for(var j=0;j<used.length&&!m;j++){m=text.match(used[j]);"
                + "if(m)out.kind='used';}"
                + "if(m){var num=null;"
                + "for(var k=1;k<m.length;k++){if(m[k]&&/^[0-9]/.test(m[k])){num=m[k];break;}}"
                + "if(num){out.pct=Math.round(parseFloat(num.replace(',','.')));"
                + "out.usage=m[0].slice(0,60);}}"
                + "}catch(e){}"
                + "return JSON.stringify(out);"
                + "})()";
        webView.evaluateJavascript(js, value -> {
            if (value == null || "null".equals(value)) return;
            try {
                String json = new JSONObject("{\"v\":" + value + "}").optString("v", "");
                JSONObject o = new JSONObject(json);
                int pct = o.optInt("pct", -1);
                String kind = o.optString("kind", "");
                String usage = o.optString("usage", "");
                long chars = o.optLong("chars", 0);
                int quotaRem = o.optInt("quotaRem", -1);
                int quotaUsed = o.optInt("quotaUsed", -1);
                if (quotaRem >= 0 && quotaRem <= 100) {
                    // Angka asli dari respons kuota sesi Muse slot ini.
                    Store.setUsagePercent(this, slotNumber(), quotaRem, true,
                            "Kuota Muse terpakai " + quotaUsed + "%", "sesi");
                } else if (pct >= 0 && pct <= 100 && !kind.isEmpty()) {
                    Store.setUsagePercent(this, slotNumber(), pct,
                            "remaining".equals(kind), usage);
                }
                if (chars > 0) estimatedChatTokens = Math.round(chars / 4.0);
                updateTokenChip();
            } catch (Exception ignored) {
            }
        });
    }

    /**
     * Best-effort mengambil foto & nama profil dari halaman platform yang
     * sudah login, plus teks pemakaian bila jelas terlihat. Bila tidak
     * ditemukan, tidak ada yang diubah (kartu memakai inisial/nomor dan
     * sisa token manual). Foto manual user tidak ditimpa.
     */
    private void scrapeProfile() {
        if (cleanFirstSession) return;
        if (webView == null) return;
        String js = "(function(){"
                + "var out={img:'',name:'',usage:''};"
                + "function clean(t){return (t||'').replace(/\\s+/g,' ').trim();}"
                + "var imgs=document.querySelectorAll('img');"
                + "var best=null,bestScore=-1;"
                + "for(var i=0;i<imgs.length;i++){var im=imgs[i];"
                + "var src=im.currentSrc||im.src||'';"
                + "if(!src||src.indexOf('data:')===0)continue;"
                + "var r=im.getBoundingClientRect();"
                + "if(r.width<16||r.width>96||r.height<16||r.height>96)continue;"
                + "var meta=clean((im.alt||'')+' '+(im.getAttribute('aria-label')||'')+' '+src).toLowerCase();"
                + "var score=0;"
                + "if(meta.indexOf('avatar')>=0)score+=4;"
                + "if(meta.indexOf('profile')>=0||meta.indexOf('profil')>=0)score+=4;"
                + "if(meta.indexOf('account')>=0||meta.indexOf('akun')>=0)score+=3;"
                + "if(src.indexOf('googleusercontent')>=0)score+=4;"
                + "if(src.indexOf('gravatar')>=0)score+=3;"
                + "if(Math.abs(r.width-r.height)<8)score+=1;"
                + "if(meta.indexOf('logo')>=0)score-=6;"
                + "if(score>bestScore){bestScore=score;best=im;}}"
                + "if(best&&bestScore>=3){out.img=best.currentSrc||best.src||'';"
                + "var alt=clean(best.alt||'');"
                + "var low=alt.toLowerCase();"
                + "if(alt.length>=2&&alt.length<=40&&low.indexOf('avatar')<0"
                + "&&low.indexOf('profile')<0&&low.indexOf('profil')<0"
                + "&&low.indexOf('logo')<0&&low.indexOf('image')<0)out.name=alt;}"
                + "if(!out.name){var btns=document.querySelectorAll('button,[role=button]');"
                + "for(var j=0;j<btns.length;j++){var b=btns[j];"
                + "var label=clean(b.getAttribute('aria-label')||'');"
                + "var ll=label.toLowerCase();"
                + "if((ll.indexOf('profile')>=0||ll.indexOf('account')>=0)"
                + "&&label.length>8&&label.length<=60){out.name=label;break;}}}"
                + "try{var text=clean(document.body?document.body.innerText:'');"
                + "var m=text.match(/(\\d{1,3})\\s*%\\s*(used|terpakai|usage|of your)/i)"
                + "||text.match(/(usage|pemakaian)[^0-9]{0,30}(\\d{1,3})\\s*%/i);"
                + "if(m)out.usage=m[0].slice(0,60);"
                + "else{var t=text.match(/([0-9][0-9.,]*\\s*[BMK]?)\\s*(tokens?\\s*(left|remaining)|sisa\\s*token)/i);"
                + "if(t)out.usage=t[0].slice(0,60);}}catch(e){}"
                + "return JSON.stringify(out);"
                + "})()";
        webView.evaluateJavascript(js, value -> {
            if (value == null || "null".equals(value)) return;
            try {
                String json = new JSONObject("{\"v\":" + value + "}").optString("v", "");
                JSONObject o = new JSONObject(json);
                String img = o.optString("img", "");
                String name = o.optString("name", "");
                String usage = o.optString("usage", "");
                int slot = slotNumber();
                if (!name.isEmpty()) Store.setScrapedProfileName(this, slot, name);
                if (!usage.isEmpty()) Store.setUsageInfo(this, slot, usage);
                if (!img.isEmpty() && img.startsWith("https://")
                        && !Store.isAvatarManual(this, slot)) {
                    downloadAvatar(slot, img);
                }
            } catch (Exception ignored) {
            }
        });
    }

    private void downloadAvatar(int slot, String url) {
        // Fail-closed: avatar tidak diunduh jalur langsung dari
        // slot bertunnel; lewat proxy tunnel sehat atau dilewati.
        final int proxyPort = VpsTunnel.slotProxyPort(this, slot);
        if (VpsTunnel.failClosedForSlot(this, slot) && proxyPort <= 0) {
            return;
        }
        new Thread(() -> {
            try {
                HttpURLConnection conn = proxyPort > 0
                        ? (HttpURLConnection) new URL(url).openConnection(
                                new Proxy(Proxy.Type.HTTP,
                                        new InetSocketAddress(
                                                "127.0.0.1", proxyPort)))
                        : (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null && !cookie.isEmpty()) {
                    conn.setRequestProperty("Cookie", cookie);
                }
                String ua = webView != null ? webView.getSettings().getUserAgentString() : null;
                if (ua != null) conn.setRequestProperty("User-Agent", ua);
                if (conn.getResponseCode() != 200) return;
                String type = conn.getContentType();
                if (type != null && !type.startsWith("image/")) return;
                try (InputStream in = conn.getInputStream()) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        bos.write(buf, 0, r);
                        if (bos.size() > 2_000_000) return;
                    }
                    if (bos.size() > 0) {
                        Store.saveAvatarScraped(this, slot, bos.toByteArray());
                    }
                }
            } catch (Exception ignored) {
            }
        }).start();
    }

    private void showMenu() {
        String platformName = Store.PLATFORM_NAMES[Store.slotPlatform(this, slotNumber())];
        List<String> items = new ArrayList<>();
        List<String> actions = new ArrayList<>();
        items.add("Kembali ke Dashboard"); actions.add("dashboard");
        items.add("Muat ulang halaman"); actions.add("reload");
        items.add("Buka " + platformName + " (halaman awal)"); actions.add("home");
        items.add("\u270E  Edit akun ini (nama, platform, token, foto)");
        actions.add("edit");
        items.add("Pilih foto profil dari galeri"); actions.add("photo");
        if (Store.hasAvatar(this, slotNumber())) {
            items.add("Hapus foto profil"); actions.add("delphoto");
        }
        items.add("Hapus profil (reset slot)"); actions.add("reset");
        boolean[] danger = new boolean[items.size()];
        danger[items.size() - 1] = true;
        if (actions.contains("delphoto")) {
            danger[actions.indexOf("delphoto")] = true;
        }
        Ui.showThemedMenu(this,
                Store.slotName(this, slotNumber()) + " \u2014 Slot " + slotNumber()
                        + " \u2022 " + platformName,
                null, items, danger, which -> {
                    switch (actions.get(which)) {
                        case "dashboard": goDashboard(); break;
                        case "reload": reloadSlotPage(); break;
                        case "home": loadHomeGuarded(); break;
                        case "edit":
                            Ui.showEditSlotDialog(this, slotNumber(),
                                    () -> {
                                        updateTokenChip();
                                        Toast.makeText(this,
                                                "Tersimpan. Perubahan tampil saat slot dibuka lagi.",
                                                Toast.LENGTH_SHORT).show();
                                    },
                                    slot -> startPhotoPicker());
                            break;
                        case "photo": startPhotoPicker(); break;
                        case "delphoto":
                            Store.deleteAvatar(this, slotNumber());
                            Toast.makeText(this, "Foto profil dihapus",
                                    Toast.LENGTH_SHORT).show();
                            break;
                        case "reset":
                            // confirmResetSlot menulis penanda + broadcast;
                            // receiver slot ini membersihkan sesi dan menutup
                            // slot. Callback ini jaga-jaga bila broadcast
                            // terlewat.
                            Ui.confirmResetSlot(this, slotNumber(), this::handleResetNow);
                            break;
                    }
                });
    }

    private void goDashboard() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    // ---------------- Broadcast ----------------

    /**
     * Coba kirim broadcast pending ke halaman platform di slot ini.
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
        tokenHandler.removeCallbacks(tokenScrapeLoop);
        closeDock();
        super.onPause();
        CookieManager.getInstance().flush();
        if (webView != null) webView.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Store.isResetPending(this, slotNumber()) && !leavingAfterReset) {
            // Reset diminta saat slot di latar dan broadcast terlewat:
            // bersihkan sesi sekarang dan muat halaman awal platform Muse.
            Store.clearResetPending(this, slotNumber());
            skipMarkOpenedOnce = true;
            clearSessionData();
            loadHomeGuarded();
        }
        if (skipMarkOpenedOnce) {
            skipMarkOpenedOnce = false;
        } else {
            Store.markOpened(this, slotNumber());
        }
        if (webView != null) webView.onResume();
        if (applyPendingCookies()) reloadSlotPage();
        updateIpPill();
        if (!cleanFirstSession) updateTokenChip();
        tokenHandler.removeCallbacks(tokenScrapeLoop);
        if (!cleanFirstSession) {
            tokenHandler.postDelayed(tokenScrapeLoop, 3000);
        }
    }

    @Override
    protected void onDestroy() {
        tokenHandler.removeCallbacks(tokenScrapeLoop);
        healthHandler.removeCallbacksAndMessages(null);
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
