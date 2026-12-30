package com.bukit.manager;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Dashboard Bukit Manager 1.2.9 — tampilan grid gaya referensi user
 * (tema Bukit Pro gelap hijau + lime, tema lain tetap tersedia).
 * Halaman Akun (ringkasan + tab platform Muse/Claude/Gemini/ChatGPT,
 * grid 2 kolom kartu akun: foto profil, status, sisa token manual,
 * menu ⋮ bertema dengan hapus/reset profil), Monitor, VPS (profil
 * VMess/VLESS terenkripsi gaya Gemuse, menggantikan halaman VPN lama), Sesi,
 * Pengaturan.
 */
public class MainActivity extends Activity {

    private Store.Theme theme;
    private FrameLayout content;
    private LinearLayout navBar;
    private int tab = 0; // 0 Akun, 1 Monitor, 2 VPS, 3 Sesi, 4 Pengaturan
    private String query = "";
    private String filter = "all"; // all | fav | recent | unopened | group:<nama>
    private int platform = Store.PLATFORM_MUSE;
    private int pendingPhotoSlot = 0;
    private String lastSerendibId = "";   // config terakhir dari tombol Tambahkan/Reshuffle
    private String lastSerendibProtocol = "vmess";
    private String lastConfigLink = ""; // config terakhir sumber cadangan
    // Reshuffle otomatis bila Muse menolak server (maks. 8 config baru,
    // India dulu lalu Singapura/Jepang/Belanda/Jerman).
    private int autoReshuffleTries = 0;
    private String lastHandledTunnelError = "";
    private long lastHandledTunnelErrorAt = 0;
    private boolean autoReshuffleInFlight = false;
    // Reshuffle otomatis dipicu slot Muse (1.3.2): slot yang harus
    // dibuka lagi setelah tunnel baru lolos uji, dan profil yang
    // sedang ditunggu keberhasilannya.
    public static final String EXTRA_AUTO_RESHUFFLE_SLOT =
            "auto_reshuffle_slot";
    public static final String EXTRA_AUTO_RESHUFFLE_REASON =
            "auto_reshuffle_reason";
    private int autoReshuffleReturnSlot = 0;
    private String autoReshufflePendingProfileId = "";
    private String autoReshuffleReason = "";
    private long autoReshuffleChainStartedAt = 0;
    private long lastVpsRebuildAt = 0;
    private EditText vpsNameBox;
    private EditText vpsImportBox;
    private TextView vpsFetchStatus;

    private static final String[] TAB_LABELS = {"Akun", "Monitor", "VPS", "Sesi", "Pengaturan"};
    private static final String[] TAB_ICONS = {"\uD83D\uDC64", "\uD83D\uDCC8",
            "\uD83D\uDDA5", "\uD83D\uDDC2", "\u2699"};
    private static final int REQ_EXPORT = 2001;
    private static final int REQ_IMPORT = 2002;
    private static final int REQ_PHOTO = 2003;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Store.migrateTheme120(this);
        platform = Store.dashboardPlatform(this);
        android.content.IntentFilter tunnelFilter =
                new android.content.IntentFilter(VpsTunnel.ACTION_TUNNEL_STATE);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(tunnelReceiver, tunnelFilter,
                    android.content.Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(tunnelReceiver, tunnelFilter);
        }
        // Bersihkan profil duplikat server sama (1.3.9) sebelum
        // status/proxy dibaca, agar profil aktif sehat yang dipakai.
        VpsTunnel.cleanupDuplicateProfilesAsync(this);
        VpsTunnel.applyWebViewProxy(this);
        buildUi();
        UpdateCheck.checkQuietly(this);
        handleAutoReshuffleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleAutoReshuffleIntent(intent);
    }

    /**
     * Slot Muse melaporkan halaman error asli / cangkang chat kosong
     * saat tunnel aktif (1.3.2): mulai rantai reshuffle otomatis di
     * sini (jendela pemeriksaan Serendib butuh activity depan), lalu
     * kembali ke slot itu sendiri setelah tunnel baru lolos uji.
     * Rantai yang sama dibatasi maks. 8 percobaan; pemicu baru hanya
     * mereset hitungan bila rantai lama sudah lama selesai/berhenti.
     */
    private void handleAutoReshuffleIntent(Intent intent) {
        if (intent == null) return;
        int slot = intent.getIntExtra(EXTRA_AUTO_RESHUFFLE_SLOT, 0);
        if (slot <= 0) return;
        intent.removeExtra(EXTRA_AUTO_RESHUFFLE_SLOT);
        String reason = intent.getStringExtra(EXTRA_AUTO_RESHUFFLE_REASON);
        autoReshuffleReturnSlot = slot;
        autoReshuffleReason = reason == null ? "" : reason;
        VpsTunnel.cleanupDuplicateProfilesAsync(this);
        // Slot sudah punya jalur sehat dan pemicunya hanya status
        // basi/layar tahan: jangan reshuffle, langsung kembali.
        // Halaman Muse error sungguhan tetap boleh reshuffle ke
        // server lain walau tunnel sehat.
        if (VpsTunnel.isHealthyForSlot(this, slot)
                && !autoReshuffleReason.contains("Ada masalah")
                && !autoReshuffleReason.contains(
                        "isi percakapan Muse")) {
            autoReshuffleReturnSlot = 0;
            autoReshufflePendingProfileId = "";
            autoReshuffleTries = 0;
            autoReshuffleInFlight = false;
            Toast.makeText(this,
                    "Tunnel sudah terhubung sehat. Kembali ke slot "
                            + slot + "\u2026", Toast.LENGTH_LONG).show();
            new android.os.Handler(android.os.Looper.getMainLooper())
                    .postDelayed(() -> openSlot(slot), 500);
            return;
        }
        long now = System.currentTimeMillis();
        if (!autoReshuffleInFlight
                && now - autoReshuffleChainStartedAt > 10 * 60 * 1000L) {
            autoReshuffleTries = 0;
            autoReshuffleChainStartedAt = now;
        }
        showTab(2);
        if (vpsFetchStatus != null) {
            vpsFetchStatus.setText("Slot " + slot + ": "
                    + (reason == null ? "Muse gagal lewat server ini"
                            : reason)
                    + ". Mengacak config lain otomatis\u2026");
        }
        if (!autoReshuffleInFlight) startAutoReshuffle();
    }

    @Override
    protected void onResume() {
        super.onResume();
        showTab(tab);
    }

    private void buildUi() {
        theme = Store.theme(this);
        getWindow().setStatusBarColor(theme.background);
        getWindow().setNavigationBarColor(theme.background);
        int flags = getWindow().getDecorView().getSystemUiVisibility();
        if (theme.dark) {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        } else {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(theme.background);

        root.addView(buildHeader());

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Navigasi bawah pill putih hairline, item aktif sage pucat.
        FrameLayout navWrap = new FrameLayout(this);
        navWrap.setPadding(Ui.dp(this, 16), Ui.dp(this, 4),
                Ui.dp(this, 16), Ui.dp(this, 8));
        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackground(Ui.roundedStroke(theme.navBg, theme.cardStroke, 1, 999, this));
        navBar.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        navBar.setElevation(Ui.dp(this, 3));
        for (int i = 0; i < TAB_LABELS.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(TAB_ICONS[i] + "\n" + TAB_LABELS[i]);
            b.setAllCaps(false);
            b.setTextSize(10);
            b.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
            b.setMinHeight(0);
            b.setMinimumHeight(0);
            b.setStateListAnimator(null);
            b.setOnClickListener(v -> showTab(idx));
            navBar.addView(b, new LinearLayout.LayoutParams(0,
                    Ui.dp(this, 46), 1f));
        }
        navWrap.addView(navBar);
        root.addView(navWrap);

        setContentView(root);
    }

    private View buildHeader() {
        // Header satu baris gaya referensi: BUKIT (terang) MANAGER (aksen)
        // + tombol lonceng untuk cek update. Tetap ringkas.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(this, 16), Ui.dp(this, 10),
                Ui.dp(this, 16), Ui.dp(this, 2));

        TextView bukit = Ui.text(this, "BUKIT ", 19, theme.text, true);
        bukit.setLetterSpacing(0.04f);
        header.addView(bukit);
        TextView manager = Ui.text(this, "MANAGER", 19,
                theme.dark ? theme.primary : theme.primary, true);
        manager.setLetterSpacing(0.04f);
        header.addView(manager, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button bell = new Button(this);
        bell.setText("\uD83D\uDD14");
        bell.setTextSize(15);
        bell.setAllCaps(false);
        bell.setPadding(0, 0, 0, 0);
        bell.setMinWidth(0);
        bell.setMinimumWidth(0);
        bell.setMinHeight(0);
        bell.setMinimumHeight(0);
        bell.setStateListAnimator(null);
        bell.setContentDescription("Cek update");
        bell.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 999, this));
        bell.setOnClickListener(v -> UpdateCheck.checkManually(this));
        header.addView(bell, new LinearLayout.LayoutParams(
                Ui.dp(this, 40), Ui.dp(this, 40)));
        return header;
    }

    private void showTab(int idx) {
        if (navBar == null || content == null) return;
        tab = idx;
        theme = Store.theme(this);
        for (int i = 0; i < navBar.getChildCount(); i++) {
            Button b = (Button) navBar.getChildAt(i);
            if (i == tab) {
                b.setBackground(Ui.rounded(theme.primary, 999, this));
                b.setTextColor(theme.onPrimary);
                b.setTypeface(Typeface.DEFAULT_BOLD);
            } else {
                b.setBackgroundColor(Color.TRANSPARENT);
                b.setTextColor(theme.textMuted);
                b.setTypeface(Typeface.DEFAULT);
            }
        }
        content.removeAllViews();
        View page;
        switch (tab) {
            case 1: page = buildMonitorPage(); break;
            case 2: page = buildVpsPage(); break;
            case 3: page = buildSessionsPage(); break;
            case 4: page = buildSettingsPage(); break;
            default: page = buildAccountsPage(); break;
        }
        content.addView(page);
    }

    // ---------------- Halaman Akun ----------------

    private View buildAccountsPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 14), 0);

        long[] last = Store.allLastOpened(this);
        int[] platforms = Store.allPlatforms(this);
        int usedPlatform = 0, usedTotal = 0, assignedPlatform = 0;
        for (int i = 1; i <= Store.SLOT_COUNT; i++) {
            if (last[i] > 0) {
                usedTotal++;
                if (platforms[i] == platform) usedPlatform++;
            }
            if (platforms[i] == platform) assignedPlatform++;
        }

        // Kartu ringkasan + tab platform (ringkas, gaya referensi).
        page.addView(buildSummaryCard(usedPlatform, usedTotal, assignedPlatform));

        // Dua tombol sejajar: Broadcast + Bukit Talk.
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button broadcast = Ui.pillButton(this, "\u25B6  Broadcast", theme.card, theme.text);
        broadcast.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 16, this));
        broadcast.setTextSize(13);
        broadcast.setOnClickListener(v ->
                Ui.showBroadcastDialog(this, () -> showTab(0)));
        actions.addView(broadcast, new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1f));
        Button talk = Ui.pillButton(this, "\uD83D\uDCAC  Bukit Talk", theme.card, theme.text);
        talk.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 16, this));
        talk.setTextSize(13);
        talk.setOnClickListener(v -> showBukitTalk());
        LinearLayout.LayoutParams talkLp = new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1f);
        talkLp.leftMargin = Ui.dp(this, 10);
        actions.addView(talk, talkLp);
        Button cleanVideo = Ui.pillButton(this,
                "\uD83C\uDFAC  Video bersih", theme.card, theme.text);
        cleanVideo.setBackground(Ui.roundedStroke(theme.card,
                theme.cardStroke, 1, 16, this));
        cleanVideo.setTextSize(13);
        cleanVideo.setOnClickListener(v -> showCleanVideoFlow());
        LinearLayout.LayoutParams cleanLp = new LinearLayout.LayoutParams(
                0, Ui.dp(this, 42), 1f);
        cleanLp.leftMargin = Ui.dp(this, 10);
        actions.addView(cleanVideo, cleanLp);
        page.addView(actions, marginTop(10));

        // Pencarian ramping.
        EditText search = Ui.input(this, theme, "Cari akun " + Store.PLATFORM_NAMES[platform] + "\u2026");
        search.setSingleLine(true);
        search.setBackground(Ui.roundedStroke(theme.searchBg, theme.cardStroke, 1, 999, this));
        search.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 16), Ui.dp(this, 6));
        if (!query.isEmpty()) search.setText(query);
        page.addView(search, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 40)));
        // margin atas pencarian
        ((LinearLayout.LayoutParams) search.getLayoutParams()).topMargin = Ui.dp(this, 10);

        // Judul + jumlah terhubung.
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView listTitle = Ui.text(this, "Akun " + Store.PLATFORM_NAMES[platform],
                17, theme.text, true);
        titleRow.addView(listTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView count = Ui.text(this, usedPlatform + " terhubung", 11, theme.textMuted, false);
        count.setGravity(Gravity.END);
        titleRow.addView(count);
        page.addView(titleRow, marginTop(10));

        // Chip filter ramping.
        page.addView(buildFilterChips(), marginTop(4));

        // Keadaan kosong platform (mis. belum ada slot Claude).
        LinearLayout emptyBox = new LinearLayout(this);
        emptyBox.setOrientation(LinearLayout.VERTICAL);
        emptyBox.setGravity(Gravity.CENTER_HORIZONTAL);
        emptyBox.setPadding(Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18));
        emptyBox.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 18, this));
        TextView emptyText = Ui.text(this,
                "Belum ada slot " + Store.PLATFORM_NAMES[platform] + " yang cocok.\n"
                        + "Jadikan slot kosong berikutnya akun "
                        + Store.PLATFORM_NAMES[platform] + ", atau ubah platform slot "
                        + "lewat menu \u22EE \u2192 Edit pada kartu akun.",
                13, theme.textMuted, false);
        emptyText.setGravity(Gravity.CENTER);
        emptyBox.addView(emptyText);
        Button assign = Ui.pillButton(this,
                "Buat slot " + Store.PLATFORM_NAMES[platform] + " & buka",
                theme.primary, theme.onPrimary);
        assign.setOnClickListener(v -> assignNextEmptySlot());
        LinearLayout.LayoutParams assignLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 42));
        assignLp.topMargin = Ui.dp(this, 12);
        emptyBox.addView(assign, assignLp);
        emptyBox.setVisibility(View.GONE);
        page.addView(emptyBox, marginTop(8));

        SlotAdapter adapter = new SlotAdapter(count, emptyBox, usedPlatform);
        GridView grid = new GridView(this);
        grid.setNumColumns(2);
        grid.setHorizontalSpacing(Ui.dp(this, 8));
        grid.setVerticalSpacing(Ui.dp(this, 8));
        grid.setClipToPadding(false);
        grid.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 10));
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, pos, id) ->
                openSlot(adapter.slotAt(pos)));
        grid.setOnItemLongClickListener((parent, view, pos, id) -> {
            editSlot(adapter.slotAt(pos));
            return true;
        });
        page.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString();
                adapter.applyFilter();
            }
        });
        adapter.applyFilter();
        return page;
    }

    /** Jadikan slot kosong pertama platform terpilih lalu buka. */
    private void assignNextEmptySlot() {
        long[] last = Store.allLastOpened(this);
        int[] platforms = Store.allPlatforms(this);
        for (int i = 1; i <= Store.SLOT_COUNT; i++) {
            if (last[i] == 0 && platforms[i] == Store.PLATFORM_MUSE) {
                Store.setSlotPlatform(this, i, platform);
                Toast.makeText(this, "Slot " + i + " jadi akun "
                        + Store.PLATFORM_NAMES[platform], Toast.LENGTH_SHORT).show();
                openSlot(i);
                return;
            }
        }
        Toast.makeText(this, "Tidak ada slot kosong tersisa", Toast.LENGTH_LONG).show();
    }

    private void editSlot(int slot) {
        Ui.showEditSlotDialog(this, slot, () -> showTab(tab), this::startPhotoPicker);
    }

    /** Pilih foto profil dari galeri (SAF), disalin ke penyimpanan internal. */
    private void startPhotoPicker(int slot) {
        pendingPhotoSlot = slot;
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

    /**
     * Bukit Talk: jalan pintas jujur — tidak ada chat antar-akun sungguhan,
     * jadi isinya broadcast cepat + akun aktif terakhir untuk dibuka.
     */
    private void showBukitTalk() {
        long[] last = Store.allLastOpened(this);
        String[] names = Store.allNames(this);
        int[] platforms = Store.allPlatforms(this);
        List<Integer> recent = new ArrayList<>();
        for (int i = 1; i <= Store.SLOT_COUNT; i++) if (last[i] > 0) recent.add(i);
        Collections.sort(recent, (a, b) -> Long.compare(last[b], last[a]));
        if (recent.size() > 8) recent = recent.subList(0, 8);

        List<String> items = new ArrayList<>();
        items.add("\uD83D\uDCE3  Broadcast ke banyak akun\u2026");
        for (int slot : recent) {
            items.add(Store.PLATFORM_GLYPHS[platforms[slot]] + "  " + names[slot]
                    + "  \u2022  " + Store.PLATFORM_NAMES[platforms[slot]]
                    + "  \u2022  " + relativeDay(last[slot]));
        }
        if (recent.isEmpty()) items.add("Belum ada akun yang pernah dibuka");
        final List<Integer> recentFinal = recent;
        Ui.showThemedMenu(this, "Bukit Talk",
                "Kirim satu pesan ke banyak akun lewat Broadcast, "
                        + "atau buka cepat akun yang terakhir aktif:",
                items, null, which -> {
                    if (which == 0) {
                        Ui.showBroadcastDialog(this, () -> showTab(tab));
                    } else if (which - 1 < recentFinal.size()) {
                        openSlot(recentFinal.get(which - 1));
                    }
                });
    }

    private LinearLayout.LayoutParams marginTop(int dpVal) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, dpVal);
        return lp;
    }

    private View buildSummaryCard(int usedPlatform, int usedTotal, int assignedPlatform) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                        new int[]{theme.card, theme.sagePale});
        bg.setCornerRadius(Ui.dp(this, 22));
        bg.setStroke(Math.max(1, Ui.dp(this, 1)), theme.cardStroke);
        card.setBackground(bg);
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));

        card.addView(Ui.text(this, "RINGKASAN AKUN", 10, theme.textMuted, true));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        RingView ring = new RingView(this, theme,
                usedPlatform, assignedPlatform, Store.PLATFORM_GLYPHS[platform]);
        row.addView(ring, new LinearLayout.LayoutParams(Ui.dp(this, 66), Ui.dp(this, 66)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(Ui.text(this, Store.PLATFORM_NAMES[platform], 19, theme.text, true));
        texts.addView(Ui.text(this, usedPlatform + " akun siap dipakai", 13,
                theme.dark ? theme.primary : theme.primary, true));
        texts.addView(Ui.text(this,
                "Sesi tiap akun terpisah, pilih platform untuk berpindah. "
                        + "Total terpakai " + usedTotal + "/" + Store.SLOT_COUNT + " slot.",
                11, theme.textMuted, false));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = Ui.dp(this, 12);
        row.addView(texts, tp);
        LinearLayout.LayoutParams rowLp = marginTop(6);
        card.addView(row, rowLp);

        // Tab platform ringkas di dalam kartu.
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBackground(Ui.rounded(theme.searchBg, 16, this));
        tabs.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        for (int i = 0; i < Store.PLATFORM_NAMES.length; i++) {
            final int pf = i;
            Button b = new Button(this);
            b.setText(Store.PLATFORM_GLYPHS[i] + "\n" + Store.PLATFORM_NAMES[i]);
            b.setAllCaps(false);
            b.setTextSize(10);
            b.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
            b.setMinHeight(0);
            b.setMinimumHeight(0);
            b.setStateListAnimator(null);
            if (pf == platform) {
                b.setBackground(Ui.roundedStroke(theme.sagePale, theme.primary, 1, 12, this));
                b.setTextColor(theme.text);
                b.setTypeface(Typeface.DEFAULT_BOLD);
            } else {
                b.setBackgroundColor(Color.TRANSPARENT);
                b.setTextColor(theme.textMuted);
            }
            b.setOnClickListener(v -> {
                platform = pf;
                Store.setDashboardPlatform(this, pf);
                showTab(0);
            });
            tabs.addView(b, new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1f));
        }
        card.addView(tabs, marginTop(10));
        return card;
    }

    /** Ring progres kecil: slot terpakai platform / slot platform itu. */
    private static class RingView extends View {
        private final Store.Theme theme;
        private final int used;
        private final int total;
        private final String glyph;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        RingView(android.content.Context ctx, Store.Theme theme,
                 int used, int total, String glyph) {
            super(ctx);
            this.theme = theme;
            this.used = used;
            this.total = total;
            this.glyph = glyph;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float stroke = Ui.dp(getContext(), 6);
            RectF rect = new RectF(stroke, stroke, getWidth() - stroke, getHeight() - stroke);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(theme.cardStroke);
            canvas.drawArc(rect, 0, 360, false, paint);
            float frac = total <= 0 ? 0f : Math.min(1f, used / (float) total);
            if (frac > 0) {
                paint.setColor(theme.primary);
                canvas.drawArc(rect, -90, 360 * frac, false, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setColor(theme.primary);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(Ui.dp(getContext(), 15));
            canvas.drawText(glyph, getWidth() / 2f, getHeight() / 2f - Ui.dp(getContext(), 4), paint);
            paint.setColor(theme.text);
            paint.setTextSize(Ui.dp(getContext(), 12));
            canvas.drawText(used + "/" + total, getWidth() / 2f,
                    getHeight() / 2f + Ui.dp(getContext(), 13), paint);
            paint.setColor(theme.textMuted);
            paint.setTypeface(Typeface.DEFAULT);
            paint.setTextSize(Ui.dp(getContext(), 8));
            canvas.drawText("akun", getWidth() / 2f,
                    getHeight() / 2f + Ui.dp(getContext(), 23), paint);
        }
    }

    private View buildFilterChips() {
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        List<String[]> chips = new ArrayList<>();
        chips.add(new String[]{"all", "Semua"});
        chips.add(new String[]{"fav", "★ Favorit"});
        chips.add(new String[]{"recent", "Terakhir dibuka"});
        chips.add(new String[]{"unopened", "Belum dibuka"});
        for (String g : Store.groupNames(this)) {
            chips.add(new String[]{"group:" + g, g});
        }
        for (String[] chip : chips) {
            boolean active = filter.equals(chip[0]);
            Button b = Ui.pillButton(this, chip[1],
                    active ? theme.primary : theme.card,
                    active ? theme.onPrimary : theme.textMuted);
            if (!active) {
                b.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 999, this));
            }
            b.setTextSize(11);
            b.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4));
            b.setOnClickListener(v -> {
                filter = chip[0];
                showTab(0);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 32));
            lp.rightMargin = Ui.dp(this, 6);
            row.addView(b, lp);
        }
        scroll.addView(row);
        return scroll;
    }

    private void openSlot(int slot) {
        Intent intent = new Intent();
        intent.setClassName(getPackageName(),
                "com.bukit.manager.Slot" + slot + "Activity");
        startActivity(intent);
    }

    private static String formatTime(long epochMs) {
        return new SimpleDateFormat("d MMM yyyy, HH:mm", new Locale("id", "ID"))
                .format(new Date(epochMs));
    }

    private static String relativeDay(long epochMs) {
        long now = System.currentTimeMillis();
        long dayMs = 24L * 60 * 60 * 1000;
        long startToday = now - (now % dayMs);
        if (epochMs >= startToday) return "hari ini";
        if (epochMs >= startToday - dayMs) return "kemarin";
        long days = (startToday - epochMs) / dayMs + 1;
        return days + " hari lalu";
    }

    /** Menu kartu akun (tombol ⋮), dialog mengikuti tema aktif. */
    private void showSlotMenu(int slot) {
        boolean fav = Store.isFavorite(this, slot);
        List<String> items = new ArrayList<>();
        List<String> actions = new ArrayList<>();
        items.add("Buka akun"); actions.add("open");
        items.add("\u270E  Edit (nama, platform, token, foto)"); actions.add("edit");
        items.add(fav ? "\u2606  Hapus dari favorit" : "\u2605  Tandai favorit");
        actions.add("fav");
        items.add("Ganti platform\u2026"); actions.add("platform");
        items.add("VPS slot ini\u2026"); actions.add("vps");
        if (Store.lastOpened(this, slot) == 0
                || !Store.cleanVideoState(this, slot).isEmpty()) {
            items.add("\uD83C\uDFAC  Slot video bersih\u2026");
            actions.add("cleanvideo");
        }
        items.add("Pilih foto dari galeri"); actions.add("photo");
        if (Store.hasAvatar(this, slot)) {
            items.add("Hapus foto profil"); actions.add("delphoto");
        }
        items.add("Hapus profil (reset slot)"); actions.add("reset");
        boolean[] danger = new boolean[items.size()];
        danger[items.size() - 1] = true;
        if (actions.contains("delphoto")) {
            danger[actions.indexOf("delphoto")] = true;
        }
        Ui.showThemedMenu(this,
                Store.slotName(this, slot) + " \u2014 Slot " + slot
                        + " \u2022 " + Store.PLATFORM_NAMES[Store.slotPlatform(this, slot)],
                null, items, danger, which -> {
                    switch (actions.get(which)) {
                        case "open": openSlot(slot); break;
                        case "edit": editSlot(slot); break;
                        case "fav":
                            Store.setFavorite(this, slot, !fav);
                            showTab(tab);
                            break;
                        case "platform": showPlatformPicker(slot); break;
                        case "vps": showSlotVpsPicker(slot); break;
                        case "cleanvideo": showCleanVideoDialog(slot); break;
                        case "photo": startPhotoPicker(slot); break;
                        case "delphoto":
                            Store.deleteAvatar(this, slot);
                            showTab(tab);
                            break;
                        case "reset":
                            Ui.confirmResetSlot(this, slot, () -> showTab(0));
                            break;
                    }
                });
    }


    /**
     * Alur "Slot video bersih" (1.3.12): slot Muse bersih yang
     * berpeluang tembus generate video. Dari dashboard: pakai slot
     * bersih yang sudah disiapkan bila ada, selain itu slot kosong
     * pertama. Tetap memakai Muse sendiri, bukan generator lain.
     */
    private void showCleanVideoFlow() {
        String[] states = Store.allCleanVideoStates(this);
        for (int i = 1; i <= Store.SLOT_COUNT; i++) {
            if (Store.CLEAN_PREPARED.equals(states[i])
                    || Store.CLEAN_OPENED.equals(states[i])) {
                showCleanVideoDialog(i);
                return;
            }
        }
        long[] last = Store.allLastOpened(this);
        int[] platforms = Store.allPlatforms(this);
        for (int i = 1; i <= Store.SLOT_COUNT; i++) {
            if (last[i] == 0 && platforms[i] == Store.PLATFORM_MUSE) {
                showCleanVideoDialog(i);
                return;
            }
        }
        Toast.makeText(this, "Tidak ada slot kosong; reset satu slot "
                + "dulu lewat menu \u22EE kartu akun", Toast.LENGTH_LONG).show();
    }

    /** Status kesiapan + langkah slot video bersih untuk satu slot. */
    private void showCleanVideoDialog(int slot) {
        String state = Store.cleanVideoState(this, slot);
        String country = Store.vpsCountry(this);
        String preparedCountry = Store.cleanVideoCountry(this, slot);
        String shownCountry = preparedCountry.isEmpty()
                ? country : preparedCountry;
        VpsTunnel.State ts = VpsTunnel.readState(this);
        boolean healthy = VpsTunnel.isActive(this);
        boolean countryMatches = preparedCountry.isEmpty()
                || preparedCountry.equals(country);
        String readiness = Store.cleanVideoReadiness(state, healthy,
                countryMatches);
        StringBuilder msg = new StringBuilder();
        msg.append("Status slot ").append(slot).append(": ");
        if (Store.CLEAN_CONTAMINATED.equals(state)) {
            msg.append("\u26A0\uFE0F TERCEMAR \u2014 slot ini sudah pernah "
                    + "dibuka tanpa tunnel sehat. Siapkan ulang dari "
                    + "reset dan pakai akun Muse lain yang belum "
                    + "pernah dibuka lewat jalur biasa.\n");
        } else if (Store.CLEAN_PREPARED.equals(state)) {
            msg.append("\u2713 bersih, belum pernah dibuka.\n");
        } else if (Store.CLEAN_OPENED.equals(state)) {
            msg.append("\u2713 bersih, sudah dibuka lewat tunnel.\n");
        } else {
            msg.append("belum disiapkan sebagai slot video bersih.\n");
        }
        msg.append("Negara tunnel terpilih: ")
                .append(SerendibFetcher.countryLabel(shownCountry))
                .append("\nTunnel bersama: ");
        if (healthy) {
            msg.append("terhubung sehat");
            if (!ts.profileName.isEmpty()) {
                msg.append(" (").append(ts.profileName).append(")");
            }
            msg.append("\nIP keluar terverifikasi: ")
                    .append(ts.exitIp == null || ts.exitIp.isEmpty()
                            ? "(belum terbaca)" : ts.exitIp);
        } else {
            msg.append("belum terhubung sehat \u2014 slot tidak akan "
                    + "terbuka sebelum tunnel sehat.");
        }
        if ("country-mismatch".equals(readiness)) {
            msg.append("\n\u26A0\uFE0F Negara tab VPS sekarang ")
                    .append(SerendibFetcher.countryName(country))
                    .append(", beda dari negara saat slot disiapkan (")
                    .append(SerendibFetcher.countryName(preparedCountry))
                    .append("). Samakan dulu di tab VPS.");
        }
        msg.append("\n\nLangkahnya:\n"
                + "1. Ketuk Siapkan slot bersih (slot direset, ikut "
                + "tunnel bersama, Wajib lewat VPS menyala, preset "
                + "wilayah/hook sinyal mati).\n"
                + "2. Di tab VPS hubungkan tunnel negara terpilih "
                + "sampai IP keluarnya terverifikasi.\n"
                + "3. Baru buka slot ini dan login akun Muse yang "
                + "belum pernah dibuka lewat jalur biasa.\n"
                + "4. Buat obrolan baru, lalu minta videonya.\n\n"
                + "Sesi pertama slot bersih tanpa hook kuota/token "
                + "scrape dan sinyal halaman bawaan seperti 1.3.0. "
                + "Ini memberi peluang tembus, bukan jaminan: kunci "
                + "bisa juga melekat pada akunnya.");
        List<String> items = new ArrayList<>();
        List<String> actions = new ArrayList<>();
        items.add("\uD83C\uDFAC  Siapkan slot bersih (reset slot "
                + slot + ")"); actions.add("prepare");
        items.add("Hubungkan tunnel di tab VPS"); actions.add("vps");
        items.add("Buka slot video bersih"); actions.add("open");
        Ui.showThemedMenu(this, "Slot video bersih \u2014 Slot " + slot,
                msg.toString(), items, null, which -> {
                    switch (actions.get(which)) {
                        case "prepare":
                            Ui.showThemedConfirm(this,
                                    "Siapkan slot video bersih?",
                                    "Slot " + slot + " direset jadi "
                                            + "kosong (sesi login di HP "
                                            + "ini dibersihkan), ikut "
                                            + "tunnel bersama negara "
                                            + SerendibFetcher.countryName(country)
                                            + ", Wajib lewat VPS "
                                            + "menyala, preset wilayah/"
                                            + "bahasa/timezone/proxy "
                                            + "manual dimatikan. Akun "
                                            + "Muse-nya sendiri tidak "
                                            + "terhapus.",
                                    "Siapkan", true, () -> {
                                        Store.resetSlotProfile(this, slot);
                                        Store.sendResetBroadcast(this, slot);
                                        Store.prepareCleanVideoSlot(
                                                this, slot, country);
                                        Toast.makeText(this,
                                                "Slot " + slot + " siap "
                                                        + "sebagai slot "
                                                        + "video bersih "
                                                        + SerendibFetcher.countryName(country),
                                                Toast.LENGTH_LONG).show();
                                        showCleanVideoDialog(slot);
                                    });
                            break;
                        case "vps":
                            showTab(2);
                            break;
                        case "open":
                            String st = Store.cleanVideoState(this, slot);
                            if (!Store.CLEAN_PREPARED.equals(st)
                                    && !Store.CLEAN_OPENED.equals(st)) {
                                Toast.makeText(this, "Siapkan slot "
                                        + "bersihnya dulu", Toast.LENGTH_LONG).show();
                                showCleanVideoDialog(slot);
                            } else if (!VpsTunnel.isActive(this)) {
                                Toast.makeText(this, "Tunnel belum "
                                        + "sehat; hubungkan dulu di tab "
                                        + "VPS sampai IP keluar "
                                        + "terverifikasi",
                                        Toast.LENGTH_LONG).show();
                                showTab(2);
                            } else {
                                openSlot(slot);
                            }
                            break;
                    }
                });
    }

    /** Penetapan VPS per slot (1.3.0): bersama / tanpa / profil khusus. */
    private void showSlotVpsPicker(int slot) {
        String current = Store.slotVpsAssignment(this, slot);
        VpsProfile.StoreData data = VpsProfile.load(this);
        List<String> items = new ArrayList<>();
        List<String> values = new ArrayList<>();
        items.add("Ikut tunnel bersama" + (current.isEmpty() ? "  \u2713" : ""));
        values.add("");
        items.add("Tanpa tunnel" + ("none".equals(current) ? "  \u2713" : ""));
        values.add("none");
        for (VpsProfile p : data.profiles) {
            boolean on = VpsTunnel.isProfileActive(this, p.id);
            items.add((on ? "\u25CF " : "\u25CB ") + p.name
                    + (p.id.equals(current) ? "  \u2713" : ""));
            values.add(p.id);
        }
        if (data.profiles.isEmpty()) {
            items.add("(belum ada profil \u2014 tambah di tab VPS)");
            values.add("__none__");
        }
        Ui.showThemedMenu(this, "VPS slot " + slot, null, items, null, which -> {
            String v = values.get(which);
            if ("__none__".equals(v)) { showTab(2); return; }
            Store.setSlotVpsAssignment(this, slot, v);
            if (!v.isEmpty() && !"none".equals(v)
                    && !VpsTunnel.isProfileActive(this, v)) {
                Toast.makeText(this, "Menghubungkan profil untuk slot "
                        + slot + "\u2026 menguji IP + Muse.",
                        Toast.LENGTH_LONG).show();
                VpsTunnelService.connectProfile(this, v);
            } else {
                Toast.makeText(this, v.isEmpty()
                        ? "Slot " + slot + " ikut tunnel bersama."
                        : "Slot " + slot + " tanpa tunnel.",
                        Toast.LENGTH_SHORT).show();
            }
            showTab(tab);
        });
    }

    private void showPlatformPicker(int slot) {
        int current = Store.slotPlatform(this, slot);
        List<String> items = new ArrayList<>();
        for (int i = 0; i < Store.PLATFORM_NAMES.length; i++) {
            items.add(Store.PLATFORM_GLYPHS[i] + "  " + Store.PLATFORM_NAMES[i]
                    + (i == current ? "  \u2713" : ""));
        }
        Ui.showThemedMenu(this, "Platform slot " + slot, null, items, null, which -> {
            Store.setSlotPlatform(this, slot, which);
            platform = which;
            Store.setDashboardPlatform(this, which);
            showTab(0);
        });
    }

    /** Muat foto profil slot sebagai bitmap lingkaran kecil (cache per adapter). */
    private Bitmap loadAvatarBitmap(int slot, Bitmap[] cache) {
        if (cache[slot] != null) return cache[slot];
        java.io.File f = Store.avatarFile(this, slot);
        if (!f.exists() || f.length() == 0) return null;
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 4;
            Bitmap raw = BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
            if (raw == null) return null;
            int size = Math.min(raw.getWidth(), raw.getHeight());
            Bitmap square = Bitmap.createBitmap(raw,
                    (raw.getWidth() - size) / 2, (raw.getHeight() - size) / 2, size, size);
            Bitmap scaled = Bitmap.createScaledBitmap(square, 112, 112, true);
            Bitmap circle = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(circle);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            canvas.drawCircle(56, 56, 56, paint);
            paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
            canvas.drawBitmap(scaled, 0, 0, paint);
            cache[slot] = circle;
            return circle;
        } catch (Exception e) {
            return null;
        }
    }

    private java.util.Map<String, String> loadVpsNames() {
        java.util.Map<String, String> m = new java.util.HashMap<>();
        try {
            for (VpsProfile p : VpsProfile.load(this).profiles) m.put(p.id, p.name);
        } catch (Exception ignored) { }
        return m;
    }

    /** Adapter grid 2 kolom kartu akun platform terpilih. */
    private class SlotAdapter extends BaseAdapter {
        private final String[] names = Store.allNames(MainActivity.this);
        private final int[] colors = Store.allColorIndexes(MainActivity.this);
        private final long[] last = Store.allLastOpened(MainActivity.this);
        private final boolean[] favs = Store.allFavorites(MainActivity.this);
        private final String[] groups = Store.allGroups(MainActivity.this);
        private final String[] notes = Store.allNotes(MainActivity.this);
        private final String[] cleanStates =
                Store.allCleanVideoStates(MainActivity.this);
        private final String[] cleanCountries =
                Store.allCleanVideoCountries(MainActivity.this);
        private final String[] vpsAssign = Store.allSlotVpsAssignments(MainActivity.this);
        private final java.util.Map<String, String> vpsNames = loadVpsNames();
        private final int[] groupColors = Store.allGroupColorIndexes(MainActivity.this);
        private final int[] platforms = Store.allPlatforms(MainActivity.this);
        private final String[] tokens = Store.allTokens(MainActivity.this);
        private final int[] tokenPcts = Store.allTokenPercents(MainActivity.this);
        private final int[] usagePcts = Store.allUsagePercents(MainActivity.this);
        private final String[] usageSources = Store.allUsageSources(MainActivity.this);
        private final boolean[] usageRemaining =
                Store.allUsageRemaining(MainActivity.this);
        private final Bitmap[] avatarCache = new Bitmap[Store.SLOT_COUNT + 1];
        private final TextView countLabel;
        private final View emptyBox;
        private final int usedPlatform;
        private List<Integer> visible = new ArrayList<>();

        SlotAdapter(TextView countLabel, View emptyBox, int usedPlatform) {
            this.countLabel = countLabel;
            this.emptyBox = emptyBox;
            this.usedPlatform = usedPlatform;
        }

        void applyFilter() {
            visible = new ArrayList<>();
            String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
            for (int i = 1; i <= Store.SLOT_COUNT; i++) {
                if (platforms[i] != platform) continue;
                if ("fav".equals(filter) && !favs[i]) continue;
                if ("recent".equals(filter) && last[i] == 0) continue;
                if ("unopened".equals(filter) && last[i] > 0) continue;
                if (filter.startsWith("group:")
                        && !filter.substring(6).equals(groups[i])) continue;
                if (!needle.isEmpty()
                        && !names[i].toLowerCase(Locale.ROOT).contains(needle)
                        && !groups[i].toLowerCase(Locale.ROOT).contains(needle)
                        && !String.valueOf(i).equals(needle)
                        && !("slot " + i).contains(needle)) {
                    continue;
                }
                visible.add(i);
            }
            if ("recent".equals(filter)) {
                Collections.sort(visible, (a, b) -> Long.compare(last[b], last[a]));
            }
            countLabel.setText(usedPlatform + " terhubung \u2022 " + visible.size() + " tampil");
            emptyBox.setVisibility(visible.isEmpty() ? View.VISIBLE : View.GONE);
            notifyDataSetChanged();
        }

        int slotAt(int pos) { return visible.get(pos); }

        @Override public int getCount() { return visible.size(); }
        @Override public Object getItem(int pos) { return visible.get(pos); }
        @Override public long getItemId(int pos) { return visible.get(pos); }

        @Override
        public View getView(int pos, View convertView, ViewGroup parent) {
            Holder h;
            if (convertView == null) {
                LinearLayout card = new LinearLayout(MainActivity.this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 18,
                        MainActivity.this));
                card.setPadding(Ui.dp(MainActivity.this, 10), Ui.dp(MainActivity.this, 10),
                        Ui.dp(MainActivity.this, 8), Ui.dp(MainActivity.this, 10));

                LinearLayout top = new LinearLayout(MainActivity.this);
                top.setOrientation(LinearLayout.HORIZONTAL);
                top.setGravity(Gravity.CENTER_VERTICAL);

                FrameLayout avatarWrap = new FrameLayout(MainActivity.this);
                h = new Holder();
                h.avatarPhoto = new ImageView(MainActivity.this);
                h.avatarPhoto.setScaleType(ImageView.ScaleType.CENTER_CROP);
                avatarWrap.addView(h.avatarPhoto, new FrameLayout.LayoutParams(
                        Ui.dp(MainActivity.this, 42), Ui.dp(MainActivity.this, 42)));
                h.avatar = new TextView(MainActivity.this);
                h.avatar.setGravity(Gravity.CENTER);
                h.avatar.setTextColor(Color.WHITE);
                h.avatar.setTypeface(Typeface.DEFAULT_BOLD);
                h.avatar.setTextSize(15);
                avatarWrap.addView(h.avatar, new FrameLayout.LayoutParams(
                        Ui.dp(MainActivity.this, 42), Ui.dp(MainActivity.this, 42)));
                top.addView(avatarWrap, new LinearLayout.LayoutParams(
                        Ui.dp(MainActivity.this, 42), Ui.dp(MainActivity.this, 42)));

                LinearLayout texts = new LinearLayout(MainActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                h.name = Ui.text(MainActivity.this, "", 14, theme.text, true);
                h.name.setSingleLine(true);
                h.name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                texts.addView(h.name);
                h.status = Ui.text(MainActivity.this, "", 10, theme.textMuted, false);
                h.status.setMaxLines(2);
                texts.addView(h.status);
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tp.leftMargin = Ui.dp(MainActivity.this, 8);
                top.addView(texts, tp);

                h.menu = new TextView(MainActivity.this);
                h.menu.setText("\u22EE");
                h.menu.setTextSize(17);
                h.menu.setGravity(Gravity.CENTER);
                h.menu.setTextColor(theme.textMuted);
                h.menu.setContentDescription("Menu akun");
                top.addView(h.menu, new LinearLayout.LayoutParams(
                        Ui.dp(MainActivity.this, 30), Ui.dp(MainActivity.this, 40)));
                card.addView(top);

                // Baris chip grup + bintang + label slot/platform.
                LinearLayout meta = new LinearLayout(MainActivity.this);
                meta.setOrientation(LinearLayout.HORIZONTAL);
                meta.setGravity(Gravity.CENTER_VERTICAL);
                h.chip = Ui.text(MainActivity.this, "", 9, Color.WHITE, true);
                h.chip.setPadding(Ui.dp(MainActivity.this, 7), Ui.dp(MainActivity.this, 1),
                        Ui.dp(MainActivity.this, 7), Ui.dp(MainActivity.this, 1));
                h.chip.setSingleLine(true);
                meta.addView(h.chip);
                h.slotLabel = Ui.text(MainActivity.this, "", 9, theme.textMuted, false);
                LinearLayout.LayoutParams slLp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                slLp.leftMargin = Ui.dp(MainActivity.this, 6);
                meta.addView(h.slotLabel, slLp);
                h.star = new TextView(MainActivity.this);
                h.star.setTextSize(15);
                h.star.setGravity(Gravity.CENTER);
                h.star.setContentDescription("Tandai favorit");
                meta.addView(h.star, new LinearLayout.LayoutParams(
                        Ui.dp(MainActivity.this, 30), Ui.dp(MainActivity.this, 28)));
                LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                metaLp.topMargin = Ui.dp(MainActivity.this, 4);
                card.addView(meta, metaLp);

                // Sisa token manual + progress bar.
                h.token = Ui.text(MainActivity.this, "", 11, theme.textMuted, false);
                LinearLayout.LayoutParams tokLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                tokLp.topMargin = Ui.dp(MainActivity.this, 2);
                card.addView(h.token, tokLp);
                FrameLayout bar = new FrameLayout(MainActivity.this);
                bar.setBackground(Ui.rounded(theme.sagePale, 999, MainActivity.this));
                h.tokenFill = new View(MainActivity.this);
                h.tokenFill.setBackground(Ui.rounded(theme.primary, 999, MainActivity.this));
                bar.addView(h.tokenFill, new FrameLayout.LayoutParams(0, Ui.dp(MainActivity.this, 5)));
                h.tokenBar = bar;
                LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(MainActivity.this, 5));
                barLp.topMargin = Ui.dp(MainActivity.this, 4);
                card.addView(bar, barLp);
                h.note = Ui.text(MainActivity.this, "", 10, theme.textMuted, false);
                h.note.setSingleLine(true);
                h.note.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                noteLp.topMargin = Ui.dp(MainActivity.this, 2);
                card.addView(h.note, noteLp);
                h.vps = Ui.text(MainActivity.this, "", 11, theme.textMuted, false);
                LinearLayout.LayoutParams vpsLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                vpsLp.topMargin = Ui.dp(MainActivity.this, 4);
                card.addView(h.vps, vpsLp);

                card.setTag(h);
                convertView = card;
            } else {
                h = (Holder) convertView.getTag();
            }

            int slot = visible.get(pos);
            Bitmap photo = loadAvatarBitmap(slot, avatarCache);
            if (photo != null) {
                h.avatarPhoto.setImageBitmap(photo);
                h.avatarPhoto.setVisibility(View.VISIBLE);
                h.avatar.setVisibility(View.GONE);
            } else {
                h.avatarPhoto.setVisibility(View.GONE);
                h.avatar.setVisibility(View.VISIBLE);
                h.avatar.setText(Ui.initialOf(names[slot], slot));
                h.avatar.setBackground(Ui.circle(Store.AVATAR_COLORS[colors[slot]]));
            }
            h.name.setText(names[slot]);
            long now = System.currentTimeMillis();
            if (last[slot] == 0) {
                h.status.setText("\u25CB Belum dibuka");
                h.status.setTextColor(theme.textMuted);
            } else if (now - last[slot] < 30L * 60 * 1000) {
                h.status.setText("\u25CF Aktif");
                h.status.setTextColor(theme.dark ? theme.primary : theme.primary);
            } else {
                h.status.setText("\u25CF Terakhir aktif\n" + formatTime(last[slot]));
                h.status.setTextColor(theme.textMuted);
            }
            if (groups[slot] != null && !groups[slot].isEmpty()) {
                h.chip.setVisibility(View.VISIBLE);
                h.chip.setText(groups[slot]);
                h.chip.setBackground(Ui.rounded(
                        Store.GROUP_COLORS[groupColors[slot]], 999, MainActivity.this));
            } else {
                h.chip.setVisibility(View.GONE);
            }
            h.slotLabel.setText(Store.PLATFORM_NAMES[platforms[slot]].toUpperCase(Locale.ROOT)
                    + " \u2022 #" + String.format(Locale.ROOT, "%03d", slot));
            h.star.setText(favs[slot] ? "\u2605" : "\u2606");
            h.star.setTextColor(favs[slot] ? theme.primary : theme.textMuted);
            h.star.setOnClickListener(v -> {
                Store.setFavorite(MainActivity.this, slot, !favs[slot]);
                showTab(0);
            });
            h.menu.setOnClickListener(v -> showSlotMenu(slot));

            String token = tokens[slot];
            int pct = tokenPcts[slot];
            int pagePct = usagePcts[slot];
            // Sinkron dengan chip token di dalam slot: manual didahulukan,
            // lalu persen yang tampil di halaman platform (berlabel).
            if (pagePct >= 0 && usageRemaining[slot]
                    && "sesi".equals(usageSources[slot])) {
                h.token.setText("Kuota Muse sisa " + pagePct + "%");
                pct = pagePct;
            } else if (pct >= 0) {
                h.token.setText("Sisa token " + pct + "%"
                        + (token == null || token.isEmpty() ? "" : " \u2022 " + token));
            } else if (token != null && !token.isEmpty()) {
                h.token.setText("Sisa token " + token);
            } else if (pagePct >= 0 && usageRemaining[slot]) {
                h.token.setText("Sisa token " + pagePct + "% (halaman)");
                pct = pagePct;
            } else if (pagePct >= 0) {
                h.token.setText("Token terpakai " + pagePct + "% (halaman)");
                pct = pagePct;
            } else if (platforms[slot] == Store.PLATFORM_MUSE
                    && last[slot] > 0) {
                // Kuota belum pernah terbaca dari sesi slot ini:
                // beri petunjuk cara memicunya, bukan sekadar strip.
                h.token.setText("Kuota belum terbaca \u2022 buka slot");
            } else {
                h.token.setText("Sisa token \u2014");
            }
            if (notes[slot] != null && !notes[slot].isEmpty()) {
                h.note.setVisibility(View.VISIBLE);
                h.note.setText("\uD83D\uDCDD " + notes[slot]);
            } else {
                h.note.setVisibility(View.GONE);
            }
            String va = vpsAssign[slot];
            String cleanState = cleanStates[slot];
            if (cleanState != null && !cleanState.isEmpty()) {
                h.vps.setVisibility(View.VISIBLE);
                if (Store.CLEAN_CONTAMINATED.equals(cleanState)) {
                    h.vps.setText("\u26A0\uFE0F Video bersih tercemar");
                    h.vps.setTextColor(theme.textMuted);
                } else {
                    h.vps.setText("\uD83C\uDFAC Video bersih \u2022 "
                            + SerendibFetcher.countryName(
                                    cleanCountries[slot])
                            + (Store.CLEAN_OPENED.equals(cleanState)
                                    ? " \u2022 sudah dibuka" : " \u2022 belum dibuka"));
                    h.vps.setTextColor(theme.primary);
                }
            } else if (va == null || va.isEmpty()) {
                h.vps.setVisibility(View.GONE);
            } else if ("none".equals(va)) {
                h.vps.setVisibility(View.VISIBLE);
                h.vps.setText("\u25CB Tanpa tunnel");
            } else {
                h.vps.setVisibility(View.VISIBLE);
                boolean on = VpsTunnel.isProfileActive(MainActivity.this, va);
                h.vps.setText((on ? "\u25CF VPS: " : "\u25CB VPS: ")
                        + vpsNames.getOrDefault(va, "profil khusus"));
                h.vps.setTextColor(on ? theme.primary : theme.textMuted);
            }
            final int fillPct = pct;
            h.tokenBar.post(() -> {
                int w = h.tokenBar.getWidth();
                ViewGroup.LayoutParams lp = h.tokenFill.getLayoutParams();
                lp.width = fillPct < 0 ? 0 : Math.max(Ui.dp(MainActivity.this, 6),
                        (int) (w * fillPct / 100f));
                h.tokenFill.setLayoutParams(lp);
            });
            return convertView;
        }

        private class Holder {
            TextView avatar, name, status, slotLabel, chip, star, menu, token, vps, note;
            ImageView avatarPhoto;
            FrameLayout tokenBar;
            View tokenFill;
        }
    }

    // ---------------- Halaman VPS (gaya Gemuse) ----------------
    // Menggantikan halaman VPN lama (Ninja/Urban dihapus). Profil
    // VMess/VLESS diimpor, divalidasi, disimpan terenkripsi Keystore.
    // Sejak 1.2.4 core Xray resmi ditanam di APK: tombol Hubungkan
    // menjalankan tunnel langsung dari dalam Bukit Manager (proxy
    // lokal + ProxyController WebView tiap slot), tanpa memasang
    // aplikasi tunnel lain. Status terhubung hanya tampil setelah
    // tes IP keluar lewat proxy berhasil.

    private boolean isVpnActive() {
        return VpsTunnel.isActive(this);
    }

    private final android.content.BroadcastReceiver tunnelReceiver =
            new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(android.content.Context context,
                                      Intent intent) {
                    String error = intent.getStringExtra(
                            VpsTunnelService.EXTRA_ERROR);
                    if (error != null && !error.isEmpty()) {
                        Toast.makeText(MainActivity.this, error,
                                Toast.LENGTH_LONG).show();
                    }
                    boolean museFail = error != null
                            && (error.startsWith(VpsTunnel.MUSE_FAIL_PREFIX)
                            || error.startsWith(
                                    XrayConfig.CONFIG_SKIP_PREFIX));
                    // 1.3.11: broadcast progres menghubungkan tiba
                    // berkali-kali; membangun ulang halaman VPS tiap
                    // broadcast membebani UI. Gabungkan rebuild
                    // selama fase connecting (maks. ~1x/700ms),
                    // hasil akhir/error tetap langsung.
                    if (tab == 2 || museFail) {
                        boolean connectingNow = error == null
                                && VpsTunnel.isConnecting(
                                        MainActivity.this);
                        if (connectingNow) {
                            long nowMs = System.currentTimeMillis();
                            if (nowMs - lastVpsRebuildAt >= 700) {
                                lastVpsRebuildAt = nowMs;
                                showTab(2);
                            }
                        } else {
                            lastVpsRebuildAt =
                                    System.currentTimeMillis();
                            showTab(2);
                        }
                    }
                    // Muse menolak server ini: reshuffle otomatis ke
                    // config lain (maks. 8 kali: India, lalu Singapura,
                    // Jepang, Belanda, Jerman), impor + hubungkan
                    // sendiri. Pemeriksaan situs tetap diselesaikan user
                    // di jendela yang muncul bila diminta.
                    // Perbaikan 1.2.9: jangan berhenti setelah 1
                    // percobaan. Penyebab lama: syarat vpsNameBox != null
                    // (null bila halaman VPS belum dibangun ulang),
                    // dedupe pesan error persis sama (server sama =
                    // pesan sama = percobaan berikutnya dibuang), dan
                    // kegagalan ambil config/dialog tidak melanjutkan
                    // rantai. Sekarang halaman VPS dibangun dulu,
                    // dedupe hanya untuk broadcast ganda <5 detik, dan
                    // setiap kegagalan rantai memanggil percobaan
                    // berikutnya sampai batas 8.
                    // Tunnel baru lolos uji setelah reshuffle dari slot:
                    // kembali ke slot itu sendiri, slot memuat ulang
                    // lewat proxy baru (broadcast PROXY_CHANGED).
                    String returnAssign = autoReshuffleReturnSlot > 0
                            ? Store.slotVpsAssignment(MainActivity.this,
                                    autoReshuffleReturnSlot) : "";
                    boolean returnReady = autoReshuffleReturnSlot > 0
                            && !autoReshuffleInFlight
                            && !autoReshufflePendingProfileId.isEmpty()
                            && (!returnAssign.isEmpty()
                                    && !"none".equals(returnAssign)
                                    ? VpsTunnel.isProfileActive(
                                            MainActivity.this,
                                            autoReshufflePendingProfileId)
                                    : VpsTunnel.isActive(
                                            MainActivity.this));
                    if (returnReady) {
                        int slot = autoReshuffleReturnSlot;
                        autoReshuffleReturnSlot = 0;
                        autoReshufflePendingProfileId = "";
                        autoReshuffleTries = 0;
                        Toast.makeText(MainActivity.this,
                                "Tunnel baru terhubung. Kembali ke slot "
                                        + slot + "\u2026",
                                Toast.LENGTH_LONG).show();
                        new android.os.Handler(
                                android.os.Looper.getMainLooper())
                                .postDelayed(() -> openSlot(slot), 800);
                    }
                    long now = System.currentTimeMillis();
                    boolean duplicateBroadcast = museFail
                            && error.equals(lastHandledTunnelError)
                            && now - lastHandledTunnelErrorAt < 5000;
                    if (museFail && !duplicateBroadcast
                            && !autoReshuffleInFlight
                            && !stopAutoReshuffleIfHealthy()) {
                        lastHandledTunnelError = error;
                        lastHandledTunnelErrorAt = now;
                        startAutoReshuffle();
                    }
                }
            };

    /**
     * Satu langkah reshuffle otomatis lintas negara. Dipanggil dari
     * broadcast kegagalan Muse dan dari setiap kegagalan rantai
     * (ambil daftar gagal, dialog pemeriksaan dibatalkan/timeout,
     * tautan tidak valid) sampai batas 8 percobaan, dengan progres
     * terlihat di status + toast.
     */
    /**
     * Berhenti reshuffle begitu ada profil terhubung sehat (1.3.9),
     * kecuali pemicunya halaman Muse error sungguhan dari slot
     * (server sehat untuk IP/endpoint tetapi ditolak Muse: tetap
     * cari server LAIN, bukan server sama lagi).
     */
    private boolean stopAutoReshuffleIfHealthy() {
        VpsTunnel.cleanupDuplicateProfilesAsync(this);
        boolean pageError = autoReshuffleReason.contains("Ada masalah")
                || autoReshuffleReason.contains("isi percakapan Muse");
        boolean healthy = autoReshuffleReturnSlot > 0
                ? VpsTunnel.isHealthyForSlot(this,
                        autoReshuffleReturnSlot)
                : VpsTunnel.hasHealthyProfile(this);
        if (!healthy || pageError) return false;
        autoReshuffleInFlight = false;
        autoReshuffleTries = 0;
        autoReshufflePendingProfileId = "";
        int slot = autoReshuffleReturnSlot;
        autoReshuffleReturnSlot = 0;
        String msg = "Tunnel sudah terhubung sehat; reshuffle "
                + "otomatis berhenti.";
        if (vpsFetchStatus != null) vpsFetchStatus.setText(msg);
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        if (slot > 0) {
            new android.os.Handler(android.os.Looper.getMainLooper())
                    .postDelayed(() -> openSlot(slot), 600);
        }
        return true;
    }

    private void startAutoReshuffle() {
        if (stopAutoReshuffleIfHealthy()) return;
        if (autoReshuffleTries >= 8) {
            autoReshuffleInFlight = false;
            autoReshuffleReturnSlot = 0;
            autoReshufflePendingProfileId = "";
            String stop = "Reshuffle otomatis berhenti: "
                    + "8 config sudah dicoba dan Muse belum lolos. "
                    + "Ketuk Acak / Reshuffle untuk mencoba lagi, "
                    + "atau salin diagnostik.";
            if (vpsFetchStatus != null) vpsFetchStatus.setText(stop);
            Toast.makeText(this, stop, Toast.LENGTH_LONG).show();
            return;
        }
        if (vpsNameBox == null || vpsImportBox == null
                || vpsFetchStatus == null) {
            showTab(2);
        }
        if (vpsNameBox == null) return;
        autoReshuffleInFlight = true;
        autoReshuffleTries++;
        // Negara terpilih dulu (2x), lalu negara cadangan, lalu
        // lintas sumber config (iboxz, morpheusadam).
        String chosen = Store.vpsCountry(this);
        String chosenSource = Store.vpsSource(this);
        java.util.List<String> seqList = new java.util.ArrayList<>();
        seqList.add(chosen);
        seqList.add(chosen);
        for (String b : new String[]{"sg", "jp", "nl", "de"}) {
            if (!b.equals(chosen)) seqList.add(b);
        }
        while (seqList.size() < 8) seqList.add(chosen);
        String country = seqList.get(Math.min(autoReshuffleTries - 1,
                seqList.size() - 1));
        String source = chosenSource;
        if (autoReshuffleTries == 7) {
            source = ConfigSources.SOURCE_IBOXZ;
            country = chosen;
        } else if (autoReshuffleTries >= 8) {
            source = ConfigSources.SOURCE_MORPHEUS;
            country = chosen;
        }
        String proto = autoReshuffleTries % 2 == 0
                ? ("vmess".equals(lastSerendibProtocol)
                        ? "vless" : "vmess")
                : lastSerendibProtocol;
        String msg = "Muse menolak server itu. Mengacak config "
                + SerendibFetcher.countryName(country)
                + " otomatis (percobaan " + autoReshuffleTries
                + " dari 8)…";
        vpsFetchStatus.setText(msg);
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        fetchConfig(source, country, proto, true, vpsNameBox,
                vpsImportBox, vpsFetchStatus, true);
    }

    /** Lanjutkan rantai reshuffle setelah satu langkah gagal. */
    private void continueAutoReshuffle(String why) {
        autoReshuffleInFlight = false;
        if (stopAutoReshuffleIfHealthy()) return;
        if (vpsFetchStatus != null && why != null && !why.isEmpty()) {
            vpsFetchStatus.setText(why + " Melanjutkan reshuffle "
                    + "otomatis…");
        }
        new android.os.Handler(android.os.Looper.getMainLooper())
                .postDelayed(this::startAutoReshuffle, 800);
    }

    /** Diagnostik aman dibagikan: tanpa UUID/tautan profil. */
    private String buildDiagnostics() {
        VpsTunnel.State st = VpsTunnel.readState(this);
        StringBuilder sb = new StringBuilder();
        sb.append("Diagnostik Bukit Manager ")
                .append(UpdateCheck.CURRENT_VERSION).append("\n");
        sb.append("Core Xray: ").append(VpsTunnel.coreVersion()).append("\n");
        sb.append("Proxy WebView didukung: ")
                .append(VpsTunnel.proxyOverrideSupported()).append("\n");
        sb.append("Fase tunnel: ").append(st.phase)
                .append(" (aktif=").append(VpsTunnel.isActive(this))
                .append(")\n");
        sb.append("Profil aktif: ").append(st.profileName).append("\n");
        try {
            VpsProfile.StoreData data = VpsProfile.load(this);
            for (VpsProfile pr : data.profiles) {
                if (pr.id.equals(data.activeId)) {
                    sb.append("Detail profil: ").append(pr.summary())
                            .append(" transport=").append(pr.transport)
                            .append(" security=").append(pr.security)
                            .append("\n");
                }
            }
            sb.append("Jumlah profil tersimpan: ")
                    .append(data.profiles.size()).append("\n");
        } catch (Exception ignored) {
        }
        sb.append("IP keluar terverifikasi: ").append(st.exitIp).append("\n");
        sb.append("Uji Muse per endpoint: ").append(st.museDiag).append("\n");
        sb.append("Error terakhir: ").append(st.lastError).append("\n");
        sb.append("Riwayat percobaan:\n").append(st.attemptsLog);
        return sb.toString();
    }

    private View buildVpsPage() {
        // Daftar profil + kartu status membaca keadaan bersih yang
        // sama: duplikat server sama dibersihkan, profil aktif
        // sehat dipertahankan (1.3.9).
        VpsTunnel.cleanupDuplicateProfilesAsync(this);
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Ui.dp(this, 18), Ui.dp(this, 8), Ui.dp(this, 18), Ui.dp(this, 20));
        scroll.addView(page);

        page.addView(sectionTitle("VPS"));
        page.addView(bodyText(
                "Profil koneksi VPS untuk akun-akunmu: impor tautan VMess "
                        + "atau VLESS dari penyedia VPS, simpan terenkripsi di "
                        + "perangkat ini, lalu ketuk Hubungkan \u2014 tunnel "
                        + "berjalan langsung dari dalam Bukit Manager (core "
                        + "Xray bawaan), tanpa memasang aplikasi lain. Slot ikut tunnel bersama, "
                        + "atau tetapkan profil sendiri per slot lewat menu "
                        + "\u22EE kartu akun \u2192 \u201CVPS slot ini\u201D "
                        + "(maks. " + VpsTunnel.MAX_INSTANCES
                        + " tunnel bersamaan, IP berbeda per profil)."));

        // --- kartu status koneksi + IP keluar ---
        boolean tunnel = isVpnActive();
        boolean connecting = !tunnel && VpsTunnel.isConnecting(this);
        VpsTunnel.State tunnelState = VpsTunnel.readState(this);
        LinearLayout status = new LinearLayout(this);
        status.setOrientation(LinearLayout.VERTICAL);
        status.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 20, this));
        status.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16));
        status.addView(Ui.text(this,
                tunnel ? "\u25CF  Terhubung: " + tunnelState.profileName
                        : connecting
                                ? "\u25D0  Menghubungkan: "
                                        + tunnelState.profileName + "\u2026"
                                : "\u25CB  Belum terhubung",
                18, tunnel ? theme.primary : theme.text, true));
        if (!tunnel && !connecting
                && tunnelState.lastError != null
                && !tunnelState.lastError.isEmpty()) {
            status.addView(Ui.text(this,
                    "Terakhir gagal: " + tunnelState.lastError,
                    13, Ui.dangerColor(theme), false), marginTop(6));
        }
        if (connecting && tunnelState.progress != null
                && !tunnelState.progress.isEmpty()) {
            status.addView(Ui.text(this, tunnelState.progress, 13,
                    theme.textMuted, false), marginTop(6));
        }
        TextView exitIp = Ui.text(this, tunnel
                        && !tunnelState.exitIp.isEmpty()
                        ? "IP keluar (terverifikasi lewat tunnel): "
                                + tunnelState.exitIp
                        : tunnel
                                ? "IP keluar: belum terverifikasi "
                                        + "\u2014 ketuk Periksa IP keluar"
                                : "IP keluar: belum diperiksa", 13,
                theme.textMuted, false);
        status.addView(exitIp, marginTop(6));
        status.addView(Ui.text(this, tunnel
                ? "Lalu lintas WebView semua slot diarahkan lewat server "
                        + "VPS ini. IP di atas adalah IP yang dilihat "
                        + "situs tujuan."
                : "Ketuk Hubungkan pada profil di bawah untuk menyalakan "
                        + "tunnel bawaan Bukit Manager.",
                12, theme.textMuted, false), marginTop(4));
        LinearLayout statusBtns = new LinearLayout(this);
        statusBtns.setOrientation(LinearLayout.HORIZONTAL);
        Button checkIp = Ui.pillButton(this, "Periksa IP keluar", theme.primary,
                theme.onPrimary);
        checkIp.setOnClickListener(v -> {
            exitIp.setText("IP keluar: memeriksa\u2026");
            new Thread(() -> {
                boolean viaTunnel = isVpnActive();
                String ip = viaTunnel
                        ? VpsTunnel.fetchExitIpViaProxy()
                        : VpsTunnel.fetchExitIpDirect();
                runOnUiThread(() -> {
                    if (VpsTunnel.exitIpCheckUnhealthy(viaTunnel, ip)) {
                        // Status bilang Terhubung tetapi IP keluar
                        // lewat tunnel gagal diperiksa (screenshot
                        // Alea 1.3.5): tunnel tidak sehat. Jangan
                        // tetap menulis Terhubung \u2014 tandai error,
                        // cabut proxy slot, lalu reshuffle otomatis
                        // ke config berikutnya (1.3.6).
                        String reason = "Tunnel tidak sehat: status "
                                + "terhubung, tetapi IP keluar lewat "
                                + "tunnel gagal diperiksa. Mengacak "
                                + "config lain otomatis\u2026";
                        // 1.3.11: markUnhealthy (file + stop core)
                        // di thread latar, hasilnya kembali ke UI;
                        // UI tidak pernah menunggu (ANR 19:11).
                        new Thread(() -> {
                            boolean marked = VpsTunnel.markUnhealthy(
                                    MainActivity.this, reason);
                            runOnUiThread(() -> {
                        if (!marked) {
                            // Profil lain sudah sehat: pakai itu,
                            // jangan reshuffle lagi (1.3.9).
                            exitIp.setText("Profil VPS lain sudah "
                                    + "terhubung sehat dan dipakai; "
                                    + "reshuffle tidak diperlukan.");
                            showTab(2);
                            return;
                        }
                        exitIp.setText("IP keluar: gagal diperiksa "
                                + "lewat tunnel \u2014 tunnel ditandai "
                                + "tidak sehat, reshuffle otomatis "
                                + "dimulai.");
                        Toast.makeText(this, reason,
                                Toast.LENGTH_LONG).show();
                        if (!autoReshuffleInFlight) {
                            autoReshuffleTries = 0;
                            autoReshuffleChainStartedAt =
                                    System.currentTimeMillis();
                            startAutoReshuffle();
                        }
                            });
                        }).start();
                        return;
                    }
                    exitIp.setText(ip == null
                            ? "IP keluar: gagal diperiksa (jaringan?)"
                            : viaTunnel
                                    ? "IP keluar lewat tunnel VPS: " + ip
                                    : "IP keluar langsung perangkat "
                                            + "(tanpa tunnel): " + ip);
                });
            }).start();
        });
        statusBtns.addView(checkIp, new LinearLayout.LayoutParams(0,
                Ui.dp(this, 44), 1f));
        Button refresh = Ui.pillButton(this, "Muat ulang", theme.sagePale,
                theme.dark ? theme.text : theme.primary);
        refresh.setOnClickListener(v -> showTab(2));
        LinearLayout.LayoutParams refreshLp = new LinearLayout.LayoutParams(0,
                Ui.dp(this, 44), 1f);
        refreshLp.leftMargin = Ui.dp(this, 10);
        statusBtns.addView(refresh, refreshLp);
        status.addView(statusBtns, marginTop(12));
        if (connecting) {
            Button cancelConnect = Ui.pillButton(this,
                    "\u25A0  Batalkan menghubungkan",
                    Color.TRANSPARENT, Ui.dangerColor(theme));
            cancelConnect.setOnClickListener(v -> {
                VpsTunnelService.cancelConnect(this);
                Toast.makeText(this,
                        "Menghubungkan dibatalkan.",
                        Toast.LENGTH_SHORT).show();
                new android.os.Handler(android.os.Looper.getMainLooper())
                        .postDelayed(() -> showTab(2), 800);
            });
            status.addView(cancelConnect, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 46)));
        }
        if (tunnel) {
            Button disconnect = Ui.pillButton(this, "\u25A0  Putuskan tunnel",
                    Color.TRANSPARENT, Ui.dangerColor(theme));
            disconnect.setOnClickListener(v -> {
                VpsTunnelService.disconnect(this);
                Toast.makeText(this, "Tunnel diputuskan.",
                        Toast.LENGTH_SHORT).show();
                new android.os.Handler(android.os.Looper.getMainLooper())
                        .postDelayed(() -> showTab(2), 600);
            });
            status.addView(disconnect, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 46)));
        }
        if (tunnelState.attemptsLog != null
                && !tunnelState.attemptsLog.isEmpty()) {
            status.addView(Ui.text(this, "Riwayat percobaan:\n"
                    + tunnelState.attemptsLog, 12, theme.textMuted, false),
                    marginTop(8));
        }
        if (tunnelState.museDiag != null
                && !tunnelState.museDiag.isEmpty()) {
            status.addView(Ui.text(this, "Uji Muse terakhir: "
                    + tunnelState.museDiag, 12, theme.textMuted, false),
                    marginTop(6));
        }
        Button copyDiag = Ui.pillButton(this, "Salin diagnostik",
                theme.sagePale, theme.dark ? theme.text : theme.primary);
        copyDiag.setOnClickListener(v -> {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager)
                            getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText(
                        "diagnostik-bukit", buildDiagnostics()));
                Toast.makeText(this,
                        "Diagnostik tersalin. Tempel ke chat untuk "
                                + "dilaporkan (tanpa UUID/tautan rahasia).",
                        Toast.LENGTH_LONG).show();
            }
        });
        LinearLayout.LayoutParams diagLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44));
        diagLp.topMargin = Ui.dp(this, 10);
        status.addView(copyDiag, diagLp);
        page.addView(status, marginTop(12));

        // --- panduan singkat (tanpa tutorial video) ---
        page.addView(sectionTitle("Panduan Cepat"));
        page.addView(bodyText(
                "1. Pilih negara dan sumber config di bawah, lalu ketuk "
                        + "\u201C+ VMess\u201D (atau \u201C+ VLESS\u201D) "
                        + "\u2014 aplikasi mengambil config gratis negara "
                        + "terpilih dan mengisi kolom nama + tautan "
                        + "otomatis. Bila situs Serendib meminta "
                        + "pemeriksaan singkat, selesaikan di jendela "
                        + "yang muncul.\n"
                        + "2. Tidak cocok? Ketuk \u201C\uD83D\uDD00 Acak / "
                        + "Reshuffle\u201D untuk config lain dari negara "
                        + "dan sumber yang sama secara acak.\n"
                        + "3. Ketuk \u201CImpor & Simpan Profil\u201D, nyalakan "
                        + "saklar \u201CWajib lewat VPS\u201D, lalu ketuk "
                        + "\u201CHubungkan\u201D pada profil \u2014 tunnel "
                        + "langsung jalan dari dalam Bukit Manager, tanpa "
                        + "memasang aplikasi lain.\n"
                        + "4. Ketuk \u201CPeriksa IP keluar\u201D \u2014 "
                        + "pastikan terbaca kota/negara server terpilih, "
                        + "lalu buka slot Muse.\n\n"
                        + "Soal Urban VPN: Urban tidak menyediakan config/"
                        + "endpoint terbuka untuk ditanam di aplikasi lain "
                        + "\u2014 servernya hanya bisa dipakai lewat aplikasi/"
                        + "ekstensi Urban sendiri, dan Android WebView tidak "
                        + "bisa menjalankan ekstensi Chrome. Karena itu "
                        + "Bukit Manager memakai config gratis Serendib "
                        + "Nodes (utama) plus daftar publik iboxz dan "
                        + "morpheusadam sebagai cadangan: pengalaman "
                        + "pakainya sama \u2014 pilih negara, ketuk "
                        + "Tambahkan, terhubung, tanpa install aplikasi "
                        + "lain.\n\n"
                        + "Peringatan jujur: config gratis berarti server orang "
                        + "lain; lalu lintasmu melewati server itu. Pakai untuk "
                        + "kebutuhan region, jangan untuk perbankan/sandi penting, "
                        + "dan acak/ganti config bila servernya mati."));
        Button serendib = Ui.pillButton(this, "Buka Serendib Nodes (manual)",
                theme.sagePale, theme.dark ? theme.text : theme.primary);
        serendib.setOnClickListener(v -> openUrl(
                "https://vpnlk.online/country/" + Store.vpsCountry(this) + "/vmess", "Serendib Nodes"));
        page.addView(serendib, marginTop(12));

        // --- saklar wajib lewat VPS ---
        LinearLayout wajibCard = new LinearLayout(this);
        wajibCard.setOrientation(LinearLayout.HORIZONTAL);
        wajibCard.setGravity(Gravity.CENTER_VERTICAL);
        wajibCard.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke,
                1, 20, this));
        wajibCard.setPadding(Ui.dp(this, 16), Ui.dp(this, 12),
                Ui.dp(this, 16), Ui.dp(this, 12));
        LinearLayout wajibTexts = new LinearLayout(this);
        wajibTexts.setOrientation(LinearLayout.VERTICAL);
        wajibTexts.addView(Ui.text(this, "Wajib lewat VPS", 16, theme.text, true));
        wajibTexts.addView(Ui.text(this,
                "Slot tidak dibuka bila tunnel belum aktif, agar akun tidak "
                        + "terbuka lewat jalur biasa.",
                12, theme.textMuted, false), marginTop(3));
        wajibCard.addView(wajibTexts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.Switch wajibSwitch = new android.widget.Switch(this);
        wajibSwitch.setChecked(Store.wajibVps(this));
        wajibSwitch.setOnCheckedChangeListener((btn, checked) -> {
            Store.setWajibVps(this, checked);
            Toast.makeText(this, checked
                    ? "Wajib lewat VPS menyala: slot ditahan bila tunnel mati."
                    : "Wajib lewat VPS mati: slot bisa dibuka tanpa tunnel.",
                    Toast.LENGTH_LONG).show();
        });
        wajibCard.addView(wajibSwitch);
        page.addView(wajibCard, marginTop(14));

        // --- impor tautan ---
        page.addView(sectionTitle("Tambah Profil"));
        page.addView(bodyText(
                "Pilih negara dan sumber config gratisnya. Serendib "
                        + "Nodes sumber utama; iboxz dan morpheusadam "
                        + "daftar subscription publik sebagai cadangan "
                        + "bila Serendib kosong/gagal."));
        HorizontalScrollView sourceScroll = new HorizontalScrollView(this);
        sourceScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout sourceRow = new LinearLayout(this);
        sourceRow.setOrientation(LinearLayout.HORIZONTAL);
        String currentSource = Store.vpsSource(this);
        for (int i = 0; i < ConfigSources.SOURCE_IDS.length; i++) {
            final String sid = ConfigSources.SOURCE_IDS[i];
            boolean activeSrc = sid.equals(currentSource);
            Button b = Ui.pillButton(this, ConfigSources.SOURCE_LABELS[i],
                    activeSrc ? theme.primary : theme.sagePale,
                    activeSrc ? theme.onPrimary
                            : (theme.dark ? theme.text : theme.primary));
            b.setTextSize(12);
            b.setOnClickListener(v -> {
                Store.setVpsSource(this, sid);
                showTab(2);
            });
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 40));
            if (i > 0) slp.leftMargin = Ui.dp(this, 8);
            sourceRow.addView(b, slp);
        }
        sourceScroll.addView(sourceRow);
        page.addView(sourceScroll, marginTop(8));
        HorizontalScrollView countryScroll = new HorizontalScrollView(this);
        countryScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout countryRow = new LinearLayout(this);
        countryRow.setOrientation(LinearLayout.HORIZONTAL);
        String currentCountry = Store.vpsCountry(this);
        for (String code : SerendibFetcher.COUNTRIES) {
            final String cc = code;
            boolean activeCc = cc.equals(currentCountry);
            Button b = Ui.pillButton(this,
                    SerendibFetcher.countryLabel(cc),
                    activeCc ? theme.primary : theme.sagePale,
                    activeCc ? theme.onPrimary
                            : (theme.dark ? theme.text : theme.primary));
            b.setTextSize(12);
            b.setOnClickListener(v -> {
                Store.setVpsCountry(this, cc);
                showTab(2);
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 40));
            clp.rightMargin = Ui.dp(this, 8);
            countryRow.addView(b, clp);
        }
        countryScroll.addView(countryRow);
        page.addView(countryScroll, marginTop(8));
        EditText nameBox = Ui.input(this, theme,
                "Nama profil (mis. VMess " + SerendibFetcher.countryName(Store.vpsCountry(this)) + ") \u2014 opsional");
        nameBox.setSingleLine(true);
        EditText importBox = Ui.input(this, theme,
                "Tempel tautan vmess:// atau vless:// di sini");
        TextView fetchStatus = Ui.text(this, "", 12, theme.textMuted, false);
        vpsNameBox = nameBox;
        vpsImportBox = importBox;
        vpsFetchStatus = fetchStatus;
        LinearLayout addRow = new LinearLayout(this);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        String[][] addKinds = {{"+ Profil baru", "vmess"},
                {"+ VLESS", "vless"}, {"+ VMess", "vmess"}};
        for (int i = 0; i < addKinds.length; i++) {
            final String proto = addKinds[i][1];
            Button addBtn = Ui.pillButton(this, addKinds[i][0],
                    i == 2 ? theme.primary : theme.sagePale,
                    i == 2 ? theme.onPrimary
                            : (theme.dark ? theme.text : theme.primary));
            addBtn.setOnClickListener(v -> fetchConfig(
                    Store.vpsSource(this), Store.vpsCountry(this), proto,
                    false, nameBox, importBox, fetchStatus, false));
            LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(0,
                    Ui.dp(this, 44), 1f);
            if (i > 0) addLp.leftMargin = Ui.dp(this, 8);
            addRow.addView(addBtn, addLp);
        }
        page.addView(addRow, marginTop(8));
        Button reshuffle = Ui.pillButton(this,
                "\uD83D\uDD00  Acak / Reshuffle config "
                        + SerendibFetcher.countryName(Store.vpsCountry(this)),
                theme.sagePale, theme.dark ? theme.text : theme.primary);
        reshuffle.setOnClickListener(v -> fetchConfig(
                Store.vpsSource(this), Store.vpsCountry(this),
                lastSerendibProtocol, true, nameBox, importBox,
                fetchStatus, false));
        LinearLayout.LayoutParams reshuffleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 46));
        reshuffleLp.topMargin = Ui.dp(this, 8);
        page.addView(reshuffle, reshuffleLp);
        page.addView(fetchStatus, marginTop(6));
        page.addView(nameBox, marginTop(10));
        importBox.setMinLines(2);
        importBox.setGravity(Gravity.TOP);
        page.addView(importBox, marginTop(8));
        Button importBtn = Ui.pillButton(this, "Impor & Simpan Profil",
                theme.primary, theme.onPrimary);
        importBtn.setTextSize(15);
        importBtn.setOnClickListener(v -> {
            String raw = importBox.getText().toString();
            try {
                VpsProfile profile = VpsProfile.parse(raw);
                String customName = nameBox.getText().toString().trim();
                if (!customName.isEmpty()) profile.name = customName;
                VpsTunnel.cleanupDuplicateProfilesAsync(this);
                VpsProfile.StoreData data = VpsProfile.load(this);
                VpsProfile existing = VpsProfile.findSameServer(
                        data, profile);
                if (existing != null) {
                    data.activeId = existing.id;
                    VpsProfile.save(this, data);
                    Toast.makeText(this,
                            "Server ini sudah tersimpan sebagai \u201C"
                                    + existing.name
                                    + "\u201D; profil itu yang dipakai, "
                                    + "tidak dibuat duplikat.",
                            Toast.LENGTH_LONG).show();
                    showTab(2);
                    return;
                }
                data.profiles.add(profile);
                if (data.activeId.isEmpty()) data.activeId = profile.id;
                VpsProfile.save(this, data);
                Toast.makeText(this, "Profil tersimpan terenkripsi: "
                        + profile.name, Toast.LENGTH_LONG).show();
                showTab(2);
            } catch (Exception e) {
                Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
        page.addView(importBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 50)));
        page.addView(bodyText(
                "Didukung: VMess (base64 JSON dan format uuid@host) dan VLESS "
                        + "dengan transport TCP, WebSocket, gRPC, HTTPUpgrade, "
                        + "XHTTP, keamanan TLS/REALITY, dan flow xtls-rprx-vision. "
                        + "Tautan disimpan terenkripsi AES-GCM dengan kunci Android "
                        + "Keystore; tidak ikut backup pengaturan."));

        // --- daftar profil ---
        VpsProfile.StoreData data = VpsProfile.load(this);
        page.addView(sectionTitle("Profil Tersimpan (" + data.profiles.size() + ")"));
        if (data.profiles.isEmpty()) {
            page.addView(bodyText(
                    "Belum ada profil. Impor tautan VMess/VLESS dari penyedia "
                            + "VPS-mu di atas untuk mulai."));
        }
        for (VpsProfile profile : data.profiles) {
            page.addView(buildVpsProfileCard(profile, data), marginTop(10));
        }

        // --- tunnel bawaan ---
        page.addView(sectionTitle("Tunnel Bawaan Bukit Manager"));
        page.addView(bodyText(
                "Core Xray resmi (AndroidLibXrayLite) ditanam di dalam APK "
                        + "ini dan berjalan sebagai proxy lokal di perangkat; "
                        + "WebView tiap slot diarahkan ke proxy itu, jadi "
                        + "tidak perlu memasang v2rayNG/aplikasi tunnel lain. "
                        + "Status \u201Cterhubung\u201D hanya tampil setelah "
                        + "tes IP keluar lewat server berhasil.\n\n"
                        + "Catatan: slot tanpa penetapan khusus ikut tunnel "
                        + "bersama (satu IP). Slot dengan profil sendiri "
                        + "memakai instance + port lokalnya sendiri, jadi IP-nya "
                        + "berbeda dan berjalan bersamaan (maks. "
                        + VpsTunnel.MAX_INSTANCES + "). Tautan VMess/VLESS berisi "
                        + "UUID rahasia \u2014 jangan bagikan ke orang lain."));
        return scroll;
    }

    private View buildVpsProfileCard(VpsProfile profile, VpsProfile.StoreData data) {
        boolean active = profile.id.equals(data.activeId);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.roundedStroke(theme.card,
                active ? theme.primary : theme.cardStroke, active ? 2 : 1, 20, this));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Ui.text(this, profile.name, 16, theme.text, true),
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (active) {
            TextView badge = Ui.text(this, " AKTIF ", 10, theme.onPrimary, true);
            badge.setBackground(Ui.rounded(theme.primary, 999, this));
            badge.setPadding(Ui.dp(this, 8), Ui.dp(this, 3),
                    Ui.dp(this, 8), Ui.dp(this, 3));
            titleRow.addView(badge);
        }
        card.addView(titleRow);
        card.addView(Ui.text(this, profile.summary(), 13, theme.textMuted, false),
                marginTop(4));
        StringBuilder detail = new StringBuilder();
        if (!profile.path.isEmpty()) detail.append("Path: ").append(profile.path);
        if (!profile.hostHeader.isEmpty()) {
            if (detail.length() > 0) detail.append("  •  ");
            detail.append("Host: ").append(profile.hostHeader);
        }
        if (!profile.sni.isEmpty()) {
            if (detail.length() > 0) detail.append("  •  ");
            detail.append("SNI: ").append(profile.sni);
        }
        if (detail.length() > 0) {
            card.addView(Ui.text(this, detail.toString(), 12, theme.textMuted, false),
                    marginTop(2));
        }
        TextView testResult = Ui.text(this, "", 12, theme.textMuted, false);
        card.addView(testResult, marginTop(6));
        org.json.JSONObject pst = VpsTunnel.profileState(this, profile.id);
        if (pst != null && !pst.optString("phase").isEmpty()) {
            boolean on = VpsTunnel.isProfileActive(this, profile.id);
            long lat = pst.optLong("latencyMs", -1);
            card.addView(Ui.text(this,
                    (on ? "\u25CF Terhubung" : "\u25CB " + pst.optString("phase"))
                            + (pst.optString("exitIp").isEmpty() ? ""
                                    : " \u2022 IP " + pst.optString("exitIp"))
                            + (lat >= 0 ? " \u2022 latensi tes " + lat + " ms" : "")
                            + (pst.optInt("port", 0) > 0
                                    ? " \u2022 port lokal " + pst.optInt("port") : "")
                            + (!on && !pst.optString("lastError").isEmpty()
                                    ? "\n" + pst.optString("lastError") : ""),
                    12, on ? theme.primary : theme.textMuted, false), marginTop(4));
        }

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        Button select = Ui.pillButton(this, active ? "Profil aktif" : "Jadikan aktif",
                active ? theme.sagePale : theme.primary,
                active ? theme.textMuted : theme.onPrimary);
        select.setEnabled(!active);
        select.setOnClickListener(v -> {
            try {
                VpsProfile.StoreData fresh = VpsProfile.load(this);
                fresh.activeId = profile.id;
                VpsProfile.save(this, fresh);
                showTab(2);
            } catch (Exception e) {
                Toast.makeText(this, "Gagal menyimpan: " + e.getMessage(),
                        Toast.LENGTH_LONG).show();
            }
        });
        row1.setGravity(Gravity.CENTER_VERTICAL);
        row1.addView(select, new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1f));
        Button test = Ui.pillButton(this, "Tes server", theme.sagePale,
                theme.dark ? theme.text : theme.primary);
        test.setOnClickListener(v -> {
            testResult.setText("Menghubungi " + profile.host + ":"
                    + profile.port + "\u2026");
            new Thread(() -> {
                String result = testReachability(profile);
                runOnUiThread(() -> testResult.setText(result));
            }).start();
        });
        LinearLayout.LayoutParams testLp = new LinearLayout.LayoutParams(0,
                Ui.dp(this, 46), 1f);
        testLp.leftMargin = Ui.dp(this, 8);
        row1.addView(test, testLp);
        LinearLayout.LayoutParams row1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 46));
        row1Lp.topMargin = Ui.dp(this, 12);
        card.addView(row1, row1Lp);

        boolean connectedHere = VpsTunnel.isProfileActive(this, profile.id);
        Button connect = Ui.pillButton(this,
                connectedHere ? "\u25A0  Putuskan"
                        : "\u25B6  Hubungkan",
                connectedHere ? Color.TRANSPARENT : theme.primary,
                connectedHere ? Ui.dangerColor(theme) : theme.onPrimary);
        connect.setOnClickListener(v -> {
            if (connectedHere) {
                VpsTunnelService.disconnectProfile(this, profile.id);
                Toast.makeText(this, "Tunnel diputuskan.",
                        Toast.LENGTH_SHORT).show();
                new android.os.Handler(android.os.Looper.getMainLooper())
                        .postDelayed(() -> showTab(2), 600);
            } else {
                try {
                    VpsProfile.StoreData fresh = VpsProfile.load(this);
                    fresh.activeId = profile.id;
                    VpsProfile.save(this, fresh);
                } catch (Exception ignored) {
                }
                autoReshuffleTries = 0;
                lastHandledTunnelError = "";
                lastHandledTunnelErrorAt = 0;
                autoReshuffleInFlight = false;
                autoReshuffleReturnSlot = 0;
                autoReshufflePendingProfileId = "";
                Toast.makeText(this, "Menghubungkan \u201C" + profile.name
                        + "\u201D\u2026 menguji IP keluar + Muse.",
                        Toast.LENGTH_LONG).show();
                VpsTunnelService.connect(this, profile.id);
            }
        });
        LinearLayout.LayoutParams connectLp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        Ui.dp(this, 48));
        connectLp.topMargin = Ui.dp(this, 10);
        card.addView(connect, connectLp);
        if (!connectedHere) {
            Button connectOwn = Ui.pillButton(this,
                    "\u25B6  Hubungkan untuk slot tertentu saja",
                    theme.sagePale, theme.dark ? theme.text : theme.primary);
            connectOwn.setOnClickListener(v -> {
                Toast.makeText(this, "Menghubungkan \u201C" + profile.name
                        + "\u201D sebagai instance sendiri\u2026",
                        Toast.LENGTH_LONG).show();
                VpsTunnelService.connectProfile(this, profile.id);
                new android.os.Handler(android.os.Looper.getMainLooper())
                        .postDelayed(() -> showTab(2), 1500);
            });
            LinearLayout.LayoutParams ownLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44));
            ownLp.topMargin = Ui.dp(this, 8);
            card.addView(connectOwn, ownLp);
        }

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        Button copy = Ui.pillButton(this, "Salin tautan", theme.sagePale,
                theme.dark ? theme.text : theme.primary);
        copy.setOnClickListener(v -> {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager)
                            getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText(
                        "profil-vps", profile.link));
                Toast.makeText(this, "Tautan tersalin.",
                        Toast.LENGTH_LONG).show();
            }
        });
        row2.addView(copy, new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1f));
        Button delete = Ui.pillButton(this, "Hapus", Color.TRANSPARENT,
                Ui.dangerColor(theme));
        delete.setOnClickListener(v -> Ui.showThemedConfirm(this,
                "Hapus profil VPS?",
                "Profil \"" + profile.name + "\" (" + profile.summary()
                        + ") akan dihapus dari perangkat ini. Server VPS-nya "
                        + "sendiri tidak terpengaruh.",
                "Hapus", true, () -> {
                    try {
                        VpsTunnelService.disconnectProfile(
                                this, profile.id);
                        VpsProfile.StoreData fresh = VpsProfile.load(this);
                        fresh.profiles.removeIf(p -> p.id.equals(profile.id));
                        if (profile.id.equals(fresh.activeId)) {
                            fresh.activeId = fresh.profiles.isEmpty()
                                    ? "" : fresh.profiles.get(0).id;
                        }
                        VpsProfile.save(this, fresh);
                        Store.clearVpsAssignmentsForProfile(
                                this, profile.id);
                        showTab(2);
                    } catch (Exception e) {
                        Toast.makeText(this, "Gagal menghapus: " + e.getMessage(),
                                Toast.LENGTH_LONG).show();
                    }
                }));
        LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(0,
                Ui.dp(this, 46), 1f);
        delLp.leftMargin = Ui.dp(this, 8);
        row2.addView(delete, delLp);
        LinearLayout.LayoutParams row2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 46));
        row2Lp.topMargin = Ui.dp(this, 10);
        card.addView(row2, row2Lp);
        return card;
    }

    /** Tes jangkauan TCP host:port profil; hasil jujur apa adanya. */
    private String testReachability(VpsProfile profile) {
        long start = System.currentTimeMillis();
        try (java.net.Socket socket = new java.net.Socket()) {
            socket.connect(new java.net.InetSocketAddress(profile.host, profile.port),
                    6000);
            long ms = System.currentTimeMillis() - start;
            return "\u2713 Server terjangkau (" + ms + " ms). Ketuk "
                    + "Hubungkan untuk menyalakan tunnel-nya.";
        } catch (Exception e) {
            return "\u2717 Server tidak terjangkau: "
                    + (e.getMessage() == null ? e.getClass().getSimpleName()
                            : e.getMessage());
        }
    }



    /**
     * Kandidat reshuffle otomatis (1.3.9): server sama dengan profil
     * tersimpan TIDAK dibuat duplikat. Profil lama sehat = reshuffle
     * berhenti dan kembali ke slot; profil lama tidak sehat (atau
     * halaman Muse menolak server sehat itu) = lanjut mencari
     * server lain. Server baru disimpan, dijadikan aktif, lalu
     * dihubungkan + diuji seperti sebelumnya.
     */
    private void autoConnectCandidate(VpsProfile parsed,
                                      TextView status) throws Exception {
        VpsTunnel.cleanupDuplicateProfilesAsync(this);
        VpsProfile.StoreData data = VpsProfile.load(this);
        VpsProfile existing = VpsProfile.findSameServer(data, parsed);
        if (existing != null) {
            data.activeId = existing.id;
            VpsProfile.save(this, data);
            boolean pageError = autoReshuffleReason.contains("Ada masalah")
                    || autoReshuffleReason.contains(
                            "isi percakapan Muse");
            if (VpsTunnel.isProfileActive(this, existing.id)
                    && !pageError) {
                autoReshuffleInFlight = false;
                autoReshuffleTries = 0;
                autoReshufflePendingProfileId = "";
                int slot = autoReshuffleReturnSlot;
                autoReshuffleReturnSlot = 0;
                status.setText("Server ini sudah tersimpan sebagai \u201C"
                        + existing.name + "\u201D dan terhubung sehat; "
                        + "reshuffle berhenti, tidak dibuat duplikat.");
                if (slot > 0) {
                    new android.os.Handler(
                            android.os.Looper.getMainLooper())
                            .postDelayed(() -> openSlot(slot), 600);
                }
                return;
            }
            continueAutoReshuffle("Config terpilih servernya sama "
                    + "dengan profil tersimpan \u201C" + existing.name
                    + "\u201D; mencari server lain.");
            return;
        }
        data.profiles.add(parsed);
        data.activeId = parsed.id;
        VpsProfile.save(this, data);
        status.setText("Menghubungkan otomatis: " + parsed.name
                + " \u2014 menguji Muse\u2026");
        autoReshuffleInFlight = false;
        autoReshufflePendingProfileId = parsed.id;
        String assign = autoReshuffleReturnSlot > 0
                ? Store.slotVpsAssignment(this, autoReshuffleReturnSlot)
                : "";
        if (!assign.isEmpty() && !"none".equals(assign)) {
            Store.setSlotVpsAssignment(this, autoReshuffleReturnSlot,
                    parsed.id);
            VpsTunnelService.connectProfile(this, parsed.id);
        } else {
            VpsTunnelService.connect(this, parsed.id);
        }
    }

    /**
     * Ambil config dari sumber terpilih (1.3.4): Serendib Nodes
     * (utama, lewat jendela pemeriksaan situs) atau daftar
     * subscription publik cadangan iboxz/morpheusadam (tautan
     * terbuka, langsung terisi). Negara mengikuti pemilih negara.
     */
    private void fetchConfig(String source, String country,
                             String protocol, boolean reshuffle,
                             EditText nameBox, EditText importBox,
                             TextView status, boolean autoConnect) {
        fetchConfigChain(source, country, protocol, reshuffle,
                nameBox, importBox, status, autoConnect, 0, "");
    }

    /**
     * Rantai fallback config (1.3.10): daftar protokol terpilih bisa
     * kosong untuk negara itu (mis. Serendib India VMess 0 server,
     * VLESS ada). Urutan coba: sumber+protokol terpilih -> protokol
     * satunya dari sumber sama -> iboxz -> morpheusadam, negara sama.
     * User diberi tahu jalur yang akhirnya dipakai; pesan gagal
     * manual hanya bila semua jalur kosong.
     */
    private void fetchConfigChain(String source, String country,
                                  String protocol, boolean reshuffle,
                                  EditText nameBox, EditText importBox,
                                  TextView status, boolean autoConnect,
                                  int stage, String note) {
        String other = "vmess".equals(protocol) ? "vless" : "vmess";
        String[][] chain = {
                {source, protocol},
                {source, other},
                {ConfigSources.SOURCE_IBOXZ, protocol},
                {ConfigSources.SOURCE_IBOXZ, other},
                {ConfigSources.SOURCE_MORPHEUS, protocol},
                {ConfigSources.SOURCE_MORPHEUS, other},
        };
        java.util.List<String[]> steps = new java.util.ArrayList<>();
        for (String[] step : chain) {
            boolean dup = false;
            for (String[] kept : steps) {
                if (kept[0].equals(step[0]) && kept[1].equals(step[1])) {
                    dup = true;
                }
            }
            if (!dup) steps.add(step);
        }
        if (stage >= steps.size()) {
            String why = "Semua jalur config "
                    + SerendibFetcher.countryName(country)
                    + " kosong saat ini (" + note
                    + "). Kolom tetap bisa diisi manual.";
            status.setText(why);
            if (autoConnect) {
                continueAutoReshuffle(why);
            } else {
                Toast.makeText(this, why, Toast.LENGTH_LONG).show();
            }
            return;
        }
        String stepSource = steps.get(stage)[0];
        String stepProtocol = steps.get(stage)[1];
        String stepNote = stage == 0 ? ""
                : "Jalur dipakai: " + ConfigSources.sourceLabel(stepSource)
                        + " " + stepProtocol.toUpperCase()
                        + " (jalur sebelumnya kosong). ";
        Runnable onFail = () -> fetchConfigChain(source, country,
                protocol, reshuffle, nameBox, importBox, status,
                autoConnect, stage + 1,
                ConfigSources.sourceLabel(stepSource) + " "
                        + stepProtocol.toUpperCase() + " kosong");
        if (ConfigSources.SOURCE_SERENDIB.equals(stepSource)) {
            fetchSerendib(country, stepProtocol, reshuffle, nameBox,
                    importBox, status, autoConnect, onFail, stepNote);
        } else {
            fetchBackupSource(stepSource, country, stepProtocol,
                    reshuffle, nameBox, importBox, status, autoConnect,
                    onFail, stepNote);
        }
    }

    private void fetchBackupSource(String source, String country,
                                   String protocol, boolean reshuffle,
                                   EditText nameBox, EditText importBox,
                                   TextView status, boolean autoConnect,
                                   Runnable onFail, String note) {
        String label = ConfigSources.sourceLabel(source);
        String countryLabel = SerendibFetcher.countryName(country);
        status.setText((reshuffle ? "Mengacak" : "Mengambil")
                + " config " + countryLabel + " dari " + label + "\u2026");
        new Thread(() -> {
            try {
                ConfigSources.Pick pick = ConfigSources.fetchPick(
                        source, protocol, country, autoConnect,
                        reshuffle ? lastConfigLink : null);
                runOnUiThread(() -> {
                    lastConfigLink = pick.link;
                    lastSerendibProtocol = protocol;
                    nameBox.setText(pick.name);
                    importBox.setText(pick.link);
                    status.setText(note + "Terisi otomatis: " + pick.name
                            + ". Ketuk Impor & Simpan Profil, lalu "
                            + "Hubungkan. Tidak cocok? Ketuk Acak / "
                            + "Reshuffle.");
                    Toast.makeText(this, "Config terisi otomatis: "
                            + pick.name, Toast.LENGTH_LONG).show();
                    if (autoConnect) {
                        try {
                            VpsProfile parsed = VpsProfile.parse(pick.link);
                            parsed.name = pick.name;
                            autoConnectCandidate(parsed, status);
                        } catch (Exception e) {
                            continueAutoReshuffle("Gagal menyimpan/"
                                    + "menghubungkan config cadangan: "
                                    + e.getMessage() + ".");
                        }
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    status.setText("Config " + countryLabel + " "
                            + protocol.toUpperCase() + " kosong di "
                            + label + "; mencoba jalur lain\u2026");
                    onFail.run();
                });
            }
        }).start();
    }

    /**
     * Tombol Tambahkan / Reshuffle (1.2.5): ambil daftar config India
     * dari Serendib Nodes, pilih ping terkecil (Tambahkan) atau acak
     * berbeda dari sebelumnya (Reshuffle), lalu buka halaman config-nya
     * di WebView dalam aplikasi. Tautan config situs itu dilindungi
     * pemeriksaan Turnstile; pemeriksaan selesai normal di WebView,
     * lalu tautan yang tampil dibaca dan diisikan ke kolom nama +
     * tautan otomatis. Kolom tetap bisa diisi manual kapan pun.
     */
    private void fetchSerendib(String protocol, boolean reshuffle,
                               EditText nameBox, EditText importBox,
                               TextView status) {
        fetchSerendib(protocol, reshuffle, nameBox, importBox, status,
                false);
    }

    private void fetchSerendib(String protocol, boolean reshuffle,
                               EditText nameBox, EditText importBox,
                               TextView status, boolean autoConnect) {
        fetchSerendib("in", protocol, reshuffle, nameBox, importBox,
                status, autoConnect, null, "");
    }

    private void fetchSerendib(String country, String protocol,
                               boolean reshuffle,
                               EditText nameBox, EditText importBox,
                               TextView status, boolean autoConnect,
                               Runnable onFail, String note) {
        String countryLabel = SerendibFetcher.countryName(country);
        status.setText(reshuffle
                ? "Mengacak config " + countryLabel
                        + " lain dari Serendib Nodes\u2026"
                : "Mengambil config " + countryLabel
                        + " ping terkecil dari Serendib Nodes\u2026");
        new Thread(() -> {
            try {
                java.util.List<SerendibFetcher.Entry> list =
                        SerendibFetcher.fetchCountry(country, protocol);
                SerendibFetcher.Entry pick;
                if (reshuffle) {
                    pick = SerendibFetcher.pickDifferent(list,
                            lastSerendibId, new java.util.Random());
                    if (pick == null) {
                        // Daftar protokol ini cuma satu: acak dari protokol lain.
                        String other = "vmess".equals(protocol) ? "vless" : "vmess";
                        list = SerendibFetcher.fetchCountry(country, other);
                        pick = SerendibFetcher.pickDifferent(list,
                                lastSerendibId, new java.util.Random());
                    }
                    if (pick == null) throw new Exception(
                            "Belum ada config " + countryLabel
                                    + " lain untuk diacak saat ini.");
                } else {
                    pick = list.get(0);
                }
                final SerendibFetcher.Entry chosen = pick;
                runOnUiThread(() -> openSerendibConfig(chosen, nameBox,
                        importBox, status, autoConnect, note));
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (onFail != null) {
                        status.setText("Config " + countryLabel + " "
                                + protocol.toUpperCase()
                                + " kosong di Serendib Nodes; "
                                + "mencoba jalur lain\u2026");
                        onFail.run();
                    } else {
                        String why = "Gagal mengambil config: "
                                + (e.getMessage() == null ? "jaringan?"
                                        : e.getMessage());
                        status.setText(why);
                        if (autoConnect) {
                            continueAutoReshuffle(why + ".");
                        } else {
                            Toast.makeText(this, why,
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }).start();
    }

    private void openSerendibConfig(SerendibFetcher.Entry entry,
                                    EditText nameBox, EditText importBox,
                                    TextView status, boolean autoConnect,
                                    String note) {
        lastSerendibId = entry.id;
        lastSerendibProtocol = entry.protocol;
        nameBox.setText(entry.suggestedName());
        status.setText(note + "Config terpilih: " + entry.suggestedName()
                + ". Membuka halaman config-nya\u2026");
        Dialog dialog = new Dialog(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(theme.background);
        box.setPadding(Ui.dp(this, 14), Ui.dp(this, 12),
                Ui.dp(this, 14), Ui.dp(this, 12));
        box.addView(Ui.text(this, entry.suggestedName(), 16, theme.text, true));
        TextView hint = Ui.text(this,
                "Selesaikan pemeriksaan singkat di bawah bila diminta \u2014 "
                        + "tautan config akan terisi otomatis ke kolom nama + "
                        + "tautan. Tutup jendela ini untuk batal.",
                12, theme.textMuted, false);
        box.addView(hint, marginTop(4));
        WebView web = new WebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setUserAgentString("Mozilla/5.0 (Linux; Android 13) "
                + "AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/120.0 Mobile Safari/537.36");
        final boolean[] done = {false};
        final android.os.Handler handler =
                new android.os.Handler(android.os.Looper.getMainLooper());
        final Runnable[] poll = new Runnable[1];
        poll[0] = () -> {
            if (done[0]) return;
            web.evaluateJavascript(
                    "(function(){var e=document.getElementById('config-text');"
                            + "return e&&!e.hidden?e.textContent.trim():'';})()",
                    value -> {
                        String uri = value == null ? ""
                                : value.replaceAll("^\"|\"$", "")
                                        .replace("\\/", "/").trim();
                        if (uri.startsWith("vmess://")
                                || uri.startsWith("vless://")) {
                            done[0] = true;
                            try {
                                VpsProfile parsed = VpsProfile.parse(uri);
                                importBox.setText(uri);
                                nameBox.setText(entry.suggestedName());
                                status.setText(note + "Terisi otomatis: "
                                        + entry.suggestedName()
                                        + ". Ketuk Impor & Simpan Profil, "
                                        + "lalu Hubungkan. Tidak cocok? "
                                        + "Ketuk Acak / Reshuffle.");
                                Toast.makeText(this, "Config terisi otomatis: "
                                        + entry.suggestedName(),
                                        Toast.LENGTH_LONG).show();
                                if (autoConnect) {
                                    // Reshuffle otomatis: simpan profil
                                    // ini, jadikan aktif, langsung
                                    // hubungkan + uji Muse lagi.
                                    try {
                                        parsed.name = entry.suggestedName();
                                        autoConnectCandidate(parsed, status);
                                    } catch (Exception e) {
                                        status.setText("Gagal menyimpan/"
                                                + "menghubungkan config "
                                                + "baru: " + e.getMessage());
                                    }
                                }
                            } catch (Exception e) {
                                status.setText("Tautan dari situs tidak valid: "
                                        + e.getMessage());
                                if (autoConnect) {
                                    continueAutoReshuffle("Tautan config "
                                            + "tidak valid.");
                                }
                            }
                            dialog.dismiss();
                        }
                    });
            if (!done[0]) handler.postDelayed(poll[0], 1000);
        };
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                handler.postDelayed(poll[0], 800);
            }
        });
        LinearLayout.LayoutParams webLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        webLp.topMargin = Ui.dp(this, 10);
        box.addView(web, webLp);
        Button cancel = Ui.pillButton(this, "Batal",
                theme.sagePale, theme.dark ? theme.text : theme.primary);
        cancel.setOnClickListener(v -> {
            dialog.dismiss();
            if (autoConnect && !done[0]) {
                continueAutoReshuffle("Pemeriksaan config dibatalkan.");
            }
        });
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 46));
        cancelLp.topMargin = Ui.dp(this, 10);
        box.addView(cancel, cancelLp);
        dialog.setContentView(box);
        dialog.setOnDismissListener(d -> {
            done[0] = true;
            handler.removeCallbacks(poll[0]);
            web.destroy();
            // Pulihkan ProxyOverride proses utama mengikuti keadaan
            // tunnel (1.3.6). Slot berjalan di prosesnya sendiri
            // dengan override-nya sendiri, jadi proxy slot tidak
            // terganggu selama jendela pemeriksaan terbuka.
            VpsTunnel.applyWebViewProxy(this);
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
        }
        // Jendela pemeriksaan Serendib WAJIB lewat jalur biasa
        // (1.3.6): proses utama ikut memasang ProxyOverride saat
        // tunnel terhubung, sehingga halaman pemeriksaan diarahkan
        // ke proxy tunnel \u2014 bila tunnel mati/lambat, halaman
        // gagal ERR_PROXY_CONNECTION_FAILED (screenshot Alea
        // 1.3.5). Cabut override proses utama dulu, muat halaman
        // hanya setelah pencabutan selesai. Domain sumber config
        // juga sudah jadi bypass rule di semua ProxyConfig.
        status.setText("Membuka pemeriksaan config lewat jalur "
                + "biasa (tanpa tunnel)\u2026");
        VpsTunnel.clearWebViewProxy(this, () -> {
            if (!done[0] && dialog.isShowing()) {
                web.loadUrl(entry.configUrl());
            }
        });
        // Batas tunggu pemeriksaan: 2 menit, sesudah itu beri tahu user.
        handler.postDelayed(() -> {
            if (!done[0] && dialog.isShowing()) {
                if (autoConnect) {
                    // Jendela pemeriksaan tampil jelas selama 2 menit;
                    // bila belum selesai, tutup dan lanjut config
                    // berikutnya sendiri agar rantai tidak berhenti.
                    dialog.dismiss();
                    continueAutoReshuffle("Pemeriksaan config "
                            + entry.suggestedName() + " belum selesai "
                            + "dalam 2 menit.");
                } else {
                    hint.setText("Pemeriksaan belum selesai. Selesaikan "
                            + "pemeriksaannya, atau tutup jendela ini lalu "
                            + "ketuk Acak / Reshuffle untuk config lain.");
                }
            }
        }, 120000);
    }

    private void openUrl(String url, String label) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, "Tidak bisa membuka " + label,
                    Toast.LENGTH_LONG).show();
        }
    }

    // ---------------- Halaman Sesi ----------------

    private View buildSessionsPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Ui.dp(this, 18), Ui.dp(this, 8), Ui.dp(this, 18), 0);

        long[] last = Store.allLastOpened(this);
        String[] names = Store.allNames(this);
        int[] platforms = Store.allPlatforms(this);
        List<Integer> sessions = new ArrayList<>();
        for (int i = 1; i <= Store.SLOT_COUNT; i++) if (last[i] > 0) sessions.add(i);
        Collections.sort(sessions, (a, b) -> Long.compare(last[b], last[a]));

        page.addView(sectionTitle("Sesi Akun"));
        page.addView(bodyText(
                sessions.size() + " slot pernah dibuka. Sesi login tiap slot tersimpan "
                        + "terpisah di perangkat ini, jadi membuka slot lagi langsung "
                        + "masuk ke akunnya tanpa login ulang (selama sesi belum kedaluwarsa "
                        + "atau dihapus dari menu slot)."));
        if (sessions.isEmpty()) {
            page.addView(bodyText("Belum ada sesi. Buka akun dari halaman Akun untuk mulai."));
            return page;
        }

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 16));
        Bitmap[] cache = new Bitmap[Store.SLOT_COUNT + 1];
        for (int slot : sessions) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 18, this));
            row.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));

            FrameLayout avatarWrap = new FrameLayout(this);
            Bitmap photo = loadAvatarBitmap(slot, cache);
            if (photo != null) {
                ImageView iv = new ImageView(this);
                iv.setImageBitmap(photo);
                avatarWrap.addView(iv, new FrameLayout.LayoutParams(
                        Ui.dp(this, 42), Ui.dp(this, 42)));
            } else {
                TextView av = new TextView(this);
                av.setGravity(Gravity.CENTER);
                av.setTextColor(Color.WHITE);
                av.setTypeface(Typeface.DEFAULT_BOLD);
                av.setText(Ui.initialOf(names[slot], slot));
                av.setBackground(Ui.circle(Store.AVATAR_COLORS[
                        Store.avatarColorIndex(this, slot)]));
                avatarWrap.addView(av, new FrameLayout.LayoutParams(
                        Ui.dp(this, 42), Ui.dp(this, 42)));
            }
            row.addView(avatarWrap, new LinearLayout.LayoutParams(
                    Ui.dp(this, 42), Ui.dp(this, 42)));

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(Ui.text(this, names[slot], 15, theme.text, true));
            texts.addView(Ui.text(this,
                    Store.PLATFORM_NAMES[platforms[slot]] + " \u2022 Slot " + slot
                            + " \u2022 Terakhir aktif " + formatTime(last[slot]),
                    11, theme.textMuted, false));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tp.leftMargin = Ui.dp(this, 10);
            row.addView(texts, tp);

            Button open = Ui.pillButton(this, "Buka", theme.primary, theme.onPrimary);
            open.setOnClickListener(v -> openSlot(slot));
            row.addView(open, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 40)));
            row.setOnClickListener(v -> openSlot(slot));

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = Ui.dp(this, 8);
            list.addView(row, rowLp);
        }
        scroll.addView(list);
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return page;
    }

    // ---------------- Halaman Monitor ----------------

    private View buildMonitorPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Ui.dp(this, 18), Ui.dp(this, 8), Ui.dp(this, 18), 0);

        Store.Broadcast bc = Store.currentBroadcast(this);
        int ok = 0, clip = 0, pending = 0, opened = 0, favCount = 0;
        String[] bcStatus = new String[Store.SLOT_COUNT + 1];
        boolean[] favs = Store.allFavorites(this);
        for (int i = 1; i <= Store.SLOT_COUNT; i++) {
            if (Store.lastOpened(this, i) > 0) opened++;
            if (favs[i]) favCount++;
            if (bc != null && bc.isTarget(i)) {
                bcStatus[i] = Store.broadcastStatus(this, i, bc.timestamp);
                if ("ok".equals(bcStatus[i])) ok++;
                else if ("clip".equals(bcStatus[i])) clip++;
                else pending++;
            }
        }

        LinearLayout summary = new LinearLayout(this);
        summary.setOrientation(LinearLayout.VERTICAL);
        summary.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 20, this));
        summary.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16));
        summary.setElevation(Ui.dp(this, 1));
        summary.addView(Ui.serifText(this, "Ringkasan", 19,
                theme.dark ? theme.text : theme.primary));
        summary.addView(Ui.text(this,
                "Slot pernah dibuka: " + opened + "/" + Store.SLOT_COUNT
                        + "   •   Favorit: " + favCount,
                13, theme.textMuted, false), marginTop(6));
        if (bc == null) {
            summary.addView(Ui.text(this, "Belum ada broadcast yang dikirim.",
                    13, theme.textMuted, false), marginTop(4));
        } else {
            summary.addView(Ui.text(this,
                    "Broadcast terakhir ke " + bc.targetLabel + " ("
                            + formatTime(bc.timestamp) + "): "
                            + ok + "/" + bc.targetCount + " terkirim, "
                            + clip + " tersalin (perlu paste), "
                            + pending + " pending (terkirim saat slot dibuka).",
                    13, theme.textMuted, false), marginTop(4));
            String preview = bc.message.length() > 120
                    ? bc.message.substring(0, 120) + "…" : bc.message;
            summary.addView(Ui.text(this, "“" + preview + "”", 13, theme.text, false),
                    marginTop(6));
        }
        Button broadcast = Ui.pillButton(this, "Broadcast Baru",
                theme.primary, theme.onPrimary);
        broadcast.setOnClickListener(v ->
                Ui.showBroadcastDialog(this, () -> showTab(1)));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.topMargin = Ui.dp(this, 12);
        summary.addView(broadcast, bp);
        page.addView(summary);

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(Ui.dp(this, 10));
        list.setClipToPadding(false);
        list.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 16));
        list.setAdapter(new MonitorAdapter(bc, bcStatus));
        list.setOnItemClickListener((parent, view, pos, id) -> openSlot(pos + 1));
        page.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return page;
    }

    private class MonitorAdapter extends BaseAdapter {
        private final String[] names = Store.allNames(MainActivity.this);
        private final int[] colors = Store.allColorIndexes(MainActivity.this);
        private final long[] last = Store.allLastOpened(MainActivity.this);
        private final boolean[] favs = Store.allFavorites(MainActivity.this);
        private final String[] groups = Store.allGroups(MainActivity.this);
        private final Store.Broadcast bc;
        private final String[] bcStatus;

        MonitorAdapter(Store.Broadcast bc, String[] bcStatus) {
            this.bc = bc;
            this.bcStatus = bcStatus;
        }

        @Override public int getCount() { return Store.SLOT_COUNT; }
        @Override public Object getItem(int pos) { return pos + 1; }
        @Override public long getItemId(int pos) { return pos + 1; }

        @Override
        public View getView(int pos, View convertView, ViewGroup parent) {
            Holder h;
            if (convertView == null) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 18,
                        MainActivity.this));
                row.setPadding(Ui.dp(MainActivity.this, 14), Ui.dp(MainActivity.this, 11),
                        Ui.dp(MainActivity.this, 14), Ui.dp(MainActivity.this, 11));
                h = new Holder();
                h.avatar = new TextView(MainActivity.this);
                h.avatar.setGravity(Gravity.CENTER);
                h.avatar.setTextColor(Color.WHITE);
                h.avatar.setTypeface(Typeface.DEFAULT_BOLD);
                h.avatar.setTextSize(13);
                row.addView(h.avatar, new LinearLayout.LayoutParams(
                        Ui.dp(MainActivity.this, 42), Ui.dp(MainActivity.this, 42)));
                LinearLayout texts = new LinearLayout(MainActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                h.name = Ui.text(MainActivity.this, "", 15,
                        theme.dark ? theme.text : theme.primary, true);
                h.status = Ui.text(MainActivity.this, "", 11, theme.textMuted, false);
                texts.addView(h.name);
                texts.addView(h.status);
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tp.leftMargin = Ui.dp(MainActivity.this, 12);
                row.addView(texts, tp);
                row.setTag(h);
                convertView = row;
            } else {
                h = (Holder) convertView.getTag();
            }

            int slot = pos + 1;
            h.avatar.setText(Ui.initialOf(names[slot], slot));
            h.avatar.setBackground(Ui.circle(Store.AVATAR_COLORS[colors[slot]]));
            String title = names[slot] + (favs[slot] ? "  ★" : "")
                    + "  •  " + Store.PLATFORM_NAMES[Store.slotPlatform(MainActivity.this, slot)];
            if (!groups[slot].isEmpty()) title += "  •  " + groups[slot];
            h.name.setText(title);
            String openedText = last[slot] == 0 ? "Belum dibuka"
                    : "Terakhir dibuka " + formatTime(last[slot]);
            String bcText;
            if (bc == null) bcText = "Broadcast: belum ada";
            else if (!bc.isTarget(slot)) bcText = "Broadcast: bukan target terakhir";
            else if ("ok".equals(bcStatus[slot])) bcText = "Broadcast: terkirim ✓";
            else if ("clip".equals(bcStatus[slot])) {
                bcText = "Broadcast: tersalin, perlu paste manual";
            } else bcText = "Broadcast: pending, terkirim saat slot dibuka";
            h.status.setText(openedText + "\n" + bcText);
            return convertView;
        }

        private class Holder {
            TextView avatar, name, status;
        }
    }

    // ---------------- Halaman Pengaturan ----------------

    private View buildSettingsPage() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Ui.dp(this, 18), Ui.dp(this, 8), Ui.dp(this, 18), Ui.dp(this, 20));
        scroll.addView(page);

        page.addView(sectionTitle("Tema Warna"));
        int current = Store.themeIndex(this);
        for (int i = 0; i < Store.THEMES.length; i++) {
            final int idx = i;
            Store.Theme t = Store.THEMES[i];
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(Ui.roundedStroke(theme.card,
                    i == current ? theme.primary : theme.cardStroke,
                    i == current ? 2 : 1, 18, this));
            card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
            int[] dots = {t.background, t.sage, t.primary};
            for (int c : dots) {
                View dot = new View(this);
                dot.setBackground(Ui.roundedStroke(c, theme.cardStroke, 1, 999, this));
                LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(
                        Ui.dp(this, 24), Ui.dp(this, 24));
                dp.rightMargin = Ui.dp(this, 6);
                card.addView(dot, dp);
            }
            TextView label = Ui.text(this,
                    t.name + (i == current ? "  ✓ dipakai" : ""), 15, theme.text, true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = Ui.dp(this, 8);
            card.addView(label, lp);
            card.setOnClickListener(v -> {
                Store.setTheme(this, idx);
                buildUi();
                showTab(4);
            });
            LinearLayout.LayoutParams cp = marginTop(0);
            cp.bottomMargin = Ui.dp(this, 10);
            page.addView(card, cp);
        }

        page.addView(sectionTitle("Backup Pengaturan"));
        page.addView(bodyText(
                "Ekspor nama slot, warna avatar, favorit, grup, platform, sisa token "
                        + "manual, template broadcast, dan tema ke file JSON. Sesi login "
                        + "dan file foto profil TIDAK ikut terbackup — sesi tetap "
                        + "tersimpan aman di data tiap slot di HP ini, dan foto bisa "
                        + "diambil lagi otomatis saat slot dibuka."));
        LinearLayout backupRow = new LinearLayout(this);
        backupRow.setOrientation(LinearLayout.HORIZONTAL);
        Button exportBtn = Ui.pillButton(this, "Ekspor Backup",
                theme.primary, theme.onPrimary);
        exportBtn.setOnClickListener(v -> startExport());
        backupRow.addView(exportBtn);
        Button importBtn = Ui.pillButton(this, "Impor Backup",
                theme.sagePale, theme.dark ? theme.text : theme.primary);
        importBtn.setOnClickListener(v -> startImport());
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ip.leftMargin = Ui.dp(this, 10);
        backupRow.addView(importBtn, ip);
        page.addView(backupRow, marginTop(12));

        page.addView(sectionTitle("Pembaruan"));
        page.addView(bodyText("Versi saat ini: " + UpdateCheck.CURRENT_VERSION
                + ". Aplikasi mengecek versi terbaru di GitHub maksimal sekali "
                + "sehari, atau kapan saja lewat tombol ini."));
        Button updateBtn = Ui.pillButton(this, "Cek Update",
                theme.sagePale, theme.dark ? theme.text : theme.primary);
        updateBtn.setOnClickListener(v -> UpdateCheck.checkManually(this));
        LinearLayout.LayoutParams up = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        up.topMargin = Ui.dp(this, 12);
        page.addView(updateBtn, up);

        page.addView(sectionTitle("Platform, Foto & Sisa Token"));
        page.addView(bodyText(
                "Tiap slot punya platform: Muse, Claude, Gemini, atau ChatGPT. Tab "
                        + "platform di kartu ringkasan menyaring akun platform itu; platform "
                        + "slot diganti lewat menu \u22EE \u2192 Edit, atau tombol buat slot "
                        + "pada tab platform yang masih kosong.\n\n"
                        + "Foto profil diambil otomatis dari akun yang login saat slot "
                        + "dibuka, bila halaman platform menampilkannya. Bila tidak "
                        + "ditemukan, kartu menampilkan inisial/nomor, dan kamu bisa "
                        + "memilih foto sendiri dari galeri lewat menu \u22EE \u2192 Edit. "
                        + "Foto pilihanmu tidak ditimpa foto otomatis.\n\n"
                        + "Chip token di atas percakapan slot menampilkan persen "
                        + "token akun itu. Sumbernya berurutan: persen sisa isian "
                        + "manualmu di dialog Edit (mis. 31B + persen, selalu "
                        + "didahulukan), persen pemakaian yang benar-benar tampil "
                        + "di halaman platform (berlabel \u201Chalaman\u201D), atau "
                        + "perkiraan token teks percakapan yang terlihat "
                        + "(\u22484 karakter per token, berlabel perkiraan dan "
                        + "bukan sisa kuota). Ketuk chip untuk mengisi manual. "
                        + "Aplikasi tidak mengarang sisa kuota."));

        page.addView(sectionTitle("VPS (VMess / VLESS)"));
        page.addView(bodyText(
                "Halaman VPN lama (Ninja/Urban) dihapus sejak 1.2.3 dan "
                        + "diganti halaman VPS gaya Gemuse: impor tautan "
                        + "vmess:// atau vless://, profil tersimpan terenkripsi "
                        + "AES-GCM dengan kunci Android Keystore, ada tes "
                        + "jangkauan server dan pemeriksaan IP keluar. Sejak "
                        + "1.2.4 core Xray resmi ditanam di APK, jadi tunnel "
                        + "terhubung langsung dari dalam Bukit Manager tanpa "
                        + "memasang aplikasi lain; WebView semua slot "
                        + "diarahkan lewat proxy lokal core itu selama "
                        + "terhubung."));

        page.addView(sectionTitle("Slot, Favorit & Grup"));
        page.addView(bodyText(
                "Ada " + Store.SLOT_COUNT + " slot, masing-masing dengan sesi login "
                        + "sendiri. Ketuk kartu untuk membuka akun, bintang untuk favorit, "
                        + "dan menu \u22EE untuk Edit (nama, platform, sisa token, foto, "
                        + "grup/label mis. Kerja, Pribadi, Klien A), ganti platform, atau "
                        + "pilih foto, hapus foto, atau Hapus profil (reset slot) "
                        + "untuk mengosongkan slot itu seperti baru (nama, foto, "
                        + "grup, favorit, sisa token, dan sesi login dihapus; "
                        + "platform kembali ke Muse) tanpa mengganggu slot lain. "
                        + "Tekan lama kartu juga membuka Edit. Filter di halaman "
                        + "Akun menyaring Semua, Favorit, Terakhir dibuka, Belum dibuka, "
                        + "atau grup tertentu. Di dalam slot, ketuk tombol kecil \u22EF di tepi "
                        + "kanan untuk menu Dashboard/Broadcast/Muat Ulang (bisa digeser "
                        + "vertikal), menu \u22EE di atas juga berisi Hapus profil, "
                        + "dan tombol + di percakapan bisa mengambil foto/video "
                        + "langsung dari kamera atau memilih dari galeri/file."));

        page.addView(sectionTitle("Cara Pakai"));
        page.addView(bodyText(
                "1. Pilih tab platform (Muse/Claude/Gemini/ChatGPT), buka slot, "
                        + "login akun di halaman yang muncul. Sesi tersimpan di slot itu.\n"
                        + "2. Ulangi untuk akun lain di slot berbeda.\n"
                        + "3. Broadcast mengirim satu pesan ke semua slot, favorit, "
                        + "platform, atau grup tertentu. Simpan pesan yang sering dipakai "
                        + "sebagai template. Slot target yang sedang terbuka menerimanya "
                        + "sekarang, slot target lain saat dibuka.\n"
                        + "4. Monitor menunjukkan status slot & broadcast, Sesi daftar "
                        + "akun terakhir aktif, VPS berisi profil VMess/VLESS "
                        + "terenkripsi + status tunnel & IP keluar. Chip token di atas percakapan slot "
                        + "menampilkan persen token akun itu.\n\n"
                        + "Catatan: 200 slot tersedia dan sesinya tersimpan terpisah, tetapi "
                        + "jumlah slot aktif bersamaan dibatasi RAM HP. Android dapat menutup "
                        + "proses slot di latar; membuka slot lagi memulihkan sesinya karena "
                        + "datanya tersimpan."));

        page.addView(sectionTitle("Tentang"));
        page.addView(bodyText("Bukit Manager versi " + UpdateCheck.CURRENT_VERSION + "\n"
                + Store.SLOT_COUNT + " slot multi-platform (Muse/Claude/Gemini/ChatGPT) "
                        + "\u2022 Grid akun \u2022 Foto profil \u2022 Chip token persen \u2022 "
                        + "Reset profil \u2022 Kamera di tombol + \u2022 VPS VMess/VLESS\n"
                + "Untuk update, instal APK baru menimpa versi lama (jangan uninstall) "
                + "agar sesi akun tetap tersimpan."));

        return scroll;
    }

    private TextView sectionTitle(String s) {
        TextView t = Ui.serifText(this, s, 18,
                theme.dark ? theme.text : theme.primary);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 22);
        lp.bottomMargin = Ui.dp(this, 10);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView bodyText(String s) {
        TextView t = Ui.text(this, s, 13, theme.textMuted, false);
        t.setLineSpacing(0, 1.3f);
        return t;
    }

    // ---------------- Backup via Storage Access Framework ----------------

    private void startExport() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "bukit-manager-backup.json");
        try {
            startActivityForResult(intent, REQ_EXPORT);
        } catch (Exception e) {
            Toast.makeText(this, "Tidak ada aplikasi penyimpanan file",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void startImport() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/json", "text/plain"});
        try {
            startActivityForResult(intent, REQ_IMPORT);
        } catch (Exception e) {
            Toast.makeText(this, "Tidak ada aplikasi pemilih file",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_PHOTO && pendingPhotoSlot >= 1) {
            final int slot = pendingPhotoSlot;
            pendingPhotoSlot = 0;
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
                runOnUiThread(() -> {
                    Toast.makeText(this, success
                                    ? "Foto profil slot " + slot + " tersimpan"
                                    : "Gagal menyimpan foto (maks 5 MB)",
                            Toast.LENGTH_LONG).show();
                    showTab(tab);
                });
            }).start();
        } else if (requestCode == REQ_EXPORT) {
            new Thread(() -> {
                boolean ok = false;
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out != null) {
                        out.write(Store.exportSettingsJson(this)
                                .getBytes(StandardCharsets.UTF_8));
                        ok = true;
                    }
                } catch (Exception ignored) {
                }
                final boolean success = ok;
                runOnUiThread(() -> Toast.makeText(this,
                        success ? "Backup pengaturan tersimpan"
                                : "Gagal menyimpan backup",
                        Toast.LENGTH_LONG).show());
            }).start();
        } else if (requestCode == REQ_IMPORT) {
            new Thread(() -> {
                String json = null;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in != null) {
                        StringBuilder sb = new StringBuilder();
                        BufferedReader r = new BufferedReader(
                                new InputStreamReader(in, StandardCharsets.UTF_8));
                        String line;
                        while ((line = r.readLine()) != null) sb.append(line).append('\n');
                        json = sb.toString();
                    }
                } catch (Exception ignored) {
                }
                final String content = json;
                runOnUiThread(() -> confirmImport(content));
            }).start();
        }
    }

    private void confirmImport(String json) {
        if (json == null || !Store.isValidBackup(json)) {
            Toast.makeText(this,
                    "File bukan backup Bukit Manager yang valid",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Ui.showThemedConfirm(this, "Impor backup?",
                "Pengaturan saat ini (nama slot, warna, favorit, grup, "
                        + "platform, sisa token, template, tema) akan ditimpa isi backup. "
                        + "Sesi login dan foto profil tidak terpengaruh.",
                "Impor", false, () -> {
                    try {
                        Store.importSettingsJson(this, json);
                        buildUi();
                        showTab(4);
                        Toast.makeText(this, "Backup berhasil diimpor",
                                Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "Gagal mengimpor backup",
                                Toast.LENGTH_LONG).show();
                    }
                });
    }
}
