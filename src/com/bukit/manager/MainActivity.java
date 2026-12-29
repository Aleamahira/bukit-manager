package com.bukit.manager;

import android.app.Activity;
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
 * Dashboard Bukit Manager 1.2.2 — tampilan grid gaya referensi user
 * (tema Bukit Pro gelap hijau + lime, tema lain tetap tersedia).
 * Halaman Akun (ringkasan + tab platform Muse/Claude/Gemini/ChatGPT,
 * grid 2 kolom kartu akun: foto profil, status, sisa token manual,
 * menu ⋮ bertema dengan hapus/reset profil), Monitor, VPN (Ninja VPN
 * pilihan utama + Urban pilihan kedua + status VPN perangkat), Sesi,
 * Pengaturan.
 */
public class MainActivity extends Activity {

    private Store.Theme theme;
    private FrameLayout content;
    private LinearLayout navBar;
    private int tab = 0; // 0 Akun, 1 Monitor, 2 VPN, 3 Sesi, 4 Pengaturan
    private String query = "";
    private String filter = "all"; // all | fav | recent | unopened | group:<nama>
    private int platform = Store.PLATFORM_MUSE;
    private int pendingPhotoSlot = 0;

    private static final String[] TAB_LABELS = {"Akun", "Monitor", "VPN", "Sesi", "Pengaturan"};
    private static final String[] TAB_ICONS = {"\uD83D\uDC64", "\uD83D\uDCC8",
            "\uD83D\uDEE1", "\uD83D\uDDC2", "\u2699"};
    private static final int REQ_EXPORT = 2001;
    private static final int REQ_IMPORT = 2002;
    private static final int REQ_PHOTO = 2003;
    private static final String NINJA_VPN_PACKAGE = "app.ninjavpn.android";
    private static final String URBAN_VPN_PACKAGE = "com.urbanvpn.android";
    private static final String URBAN_VPN_PREMIUM_PACKAGE = "com.urbanvpn.premium.android";
    /** Halaman resmi Urban VPN Proxy Extension di Chrome Web Store. */
    private static final String URBAN_EXTENSION_URL =
            "https://chromewebstore.google.com/detail/urban-vpn-proxy/eppiocemhmnlbhjplcgkofciiegomcon";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Store.migrateTheme120(this);
        platform = Store.dashboardPlatform(this);
        buildUi();
        UpdateCheck.checkQuietly(this);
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
            case 2: page = buildVpnPage(); break;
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

    /** Adapter grid 2 kolom kartu akun platform terpilih. */
    private class SlotAdapter extends BaseAdapter {
        private final String[] names = Store.allNames(MainActivity.this);
        private final int[] colors = Store.allColorIndexes(MainActivity.this);
        private final long[] last = Store.allLastOpened(MainActivity.this);
        private final boolean[] favs = Store.allFavorites(MainActivity.this);
        private final String[] groups = Store.allGroups(MainActivity.this);
        private final int[] groupColors = Store.allGroupColorIndexes(MainActivity.this);
        private final int[] platforms = Store.allPlatforms(MainActivity.this);
        private final String[] tokens = Store.allTokens(MainActivity.this);
        private final int[] tokenPcts = Store.allTokenPercents(MainActivity.this);
        private final int[] usagePcts = Store.allUsagePercents(MainActivity.this);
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
            if (pct >= 0) {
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
            } else {
                h.token.setText("Sisa token \u2014");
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
            TextView avatar, name, status, slotLabel, chip, star, menu, token;
            ImageView avatarPhoto;
            FrameLayout tokenBar;
            View tokenFill;
        }
    }

    // ---------------- Halaman VPN ----------------

    private boolean isVpnActive() {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network[] networks = cm.getAllNetworks();
            for (Network n : networks) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private boolean isPackageInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private View buildVpnPage() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Ui.dp(this, 18), Ui.dp(this, 8), Ui.dp(this, 18), Ui.dp(this, 20));
        scroll.addView(page);

        page.addView(sectionTitle("VPN"));
        boolean vpn = isVpnActive();
        boolean ninjaInstalled = isPackageInstalled(NINJA_VPN_PACKAGE);
        boolean urbanInstalled = isPackageInstalled(URBAN_VPN_PACKAGE);
        boolean urbanPremiumInstalled = isPackageInstalled(URBAN_VPN_PREMIUM_PACKAGE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 20, this));
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16));
        card.addView(Ui.text(this, vpn ? "\u25CF  VPN aktif" : "\u25CB  VPN tidak aktif",
                18, vpn ? theme.primary : theme.text, true));
        card.addView(Ui.text(this, vpn
                ? "Perangkat ini sedang memakai VPN. Semua slot Bukit Manager "
                        + "ikut memakai IP VPN tersebut."
                : "Belum ada VPN yang aktif di perangkat ini. Aktifkan VPN "
                        + "dulu sebelum membuka slot bila ingin IP berbeda.",
                13, theme.textMuted, false), marginTop(6));
        Button refresh = Ui.pillButton(this, "Periksa lagi", theme.sagePale,
                theme.dark ? theme.text : theme.primary);
        refresh.setOnClickListener(v -> showTab(2));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.topMargin = Ui.dp(this, 12);
        card.addView(refresh, rp);
        page.addView(card);

        // Pilihan utama: Ninja VPN. Aplikasi terpisah yang dipasang sekali;
        // sesudah itu cukup dibuka dari sini dan menekan Connect.
        page.addView(sectionTitle("Ninja VPN (pilihan utama)"));
        page.addView(bodyText(
                "Ninja VPN gratis dan tanpa daftar akun: pasang sekali saja, "
                        + "sesudah itu cukup ketuk tombol di bawah, tekan "
                        + "Connect di Ninja VPN, lalu kembali ke Bukit Manager. "
                        + "Status di atas akan terbaca \u201CVPN aktif\u201D dan "
                        + "semua slot ikut memakai IP VPN tersebut.\n\n"
                        + "Jujur soal batasnya: Ninja VPN adalah aplikasi "
                        + "terpisah, jadi tidak bisa diaktifkan dari dalam Bukit "
                        + "Manager tanpa memasangnya sekali, dan Bukit Manager "
                        + "tidak menyediakan server VPN sendiri."));
        Button ninjaBtn = Ui.pillButton(this,
                ninjaInstalled ? "Aktifkan Ninja VPN"
                        : "Pasang Ninja VPN (sekali saja)",
                theme.primary, theme.onPrimary);
        ninjaBtn.setTextSize(16);
        ninjaBtn.setOnClickListener(v -> openVpnApp(NINJA_VPN_PACKAGE, ninjaInstalled));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 54));
        np.topMargin = Ui.dp(this, 14);
        page.addView(ninjaBtn, np);

        page.addView(sectionTitle("Pilihan lain: Urban VPN Extension"));
        page.addView(bodyText(
                "Extension Urban VPN Proxy hanya untuk browser komputer "
                        + "(Chrome/Edge/Firefox); Android WebView dan Chrome "
                        + "Android tidak bisa menjalankan ekstensi Chrome, jadi "
                        + "extension tidak bisa aktif di dalam Bukit Manager. "
                        + "Tombol di bawah membuka halaman resminya di Chrome Web "
                        + "Store untuk browser yang mendukung ekstensi."));
        Button extBtn = Ui.pillButton(this, "Buka Urban VPN Proxy Extension",
                theme.primary, theme.onPrimary);
        extBtn.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse(URBAN_EXTENSION_URL)));
            } catch (Exception e) {
                Toast.makeText(this, "Tidak bisa membuka Chrome Web Store",
                        Toast.LENGTH_LONG).show();
            }
        });
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 44));
        ep.topMargin = Ui.dp(this, 14);
        page.addView(extBtn, ep);
        TextView warn = Ui.text(this,
                "\u26A0  Peringatan keamanan: extension Urban VPN pernah "
                        + "dilaporkan peneliti keamanan mengumpulkan percakapan AI "
                        + "(ChatGPT, Claude, Gemini, dan layanan AI lain) dari "
                        + "browser tempat extension terpasang. Untuk akun Muse/AI "
                        + "di aplikasi ini, lebih aman memakai aplikasi VPN resmi "
                        + "atau VPN lain yang tepercaya. Keputusan tetap di tanganmu; "
                        + "baca kebijakan privasinya sebelum memasang.",
                13, Ui.dangerColor(theme), false);
        warn.setLineSpacing(0, 1.3f);
        page.addView(warn, marginTop(14));

        page.addView(sectionTitle("Aplikasi Urban VPN"));
        page.addView(bodyText(
                "Atau pakai aplikasi Urban VPN resmi: buka, pilih negara, "
                        + "ketuk Connect, lalu kembali ke Bukit Manager. VPN "
                        + "Android berlaku untuk seluruh perangkat termasuk "
                        + "semua slot."));
        Button urbanBtn = Ui.pillButton(this,
                urbanInstalled || urbanPremiumInstalled
                        ? "Buka Urban VPN" : "Unduh Urban VPN di Play Store",
                theme.sagePale, theme.dark ? theme.text : theme.primary);
        urbanBtn.setOnClickListener(v -> openUrbanVpn(urbanInstalled, urbanPremiumInstalled));
        LinearLayout.LayoutParams up = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 44));
        up.topMargin = Ui.dp(this, 14);
        page.addView(urbanBtn, up);
        page.addView(bodyText(
                "Catatan: satu VPN aktif berarti semua slot berbagi IP yang sama. "
                        + "Untuk IP berbeda per akun, ganti negara/server di aplikasi "
                        + "VPN sebelum membuka slot berikutnya. Bukit Manager tidak "
                        + "pernah meminta kata sandi atau kredensial VPN-mu."));
        return scroll;
    }

    /** Buka aplikasi VPN bila terpasang; bila belum, Play Store (sekali pasang). */
    private void openVpnApp(String pkg, boolean installed) {
        if (installed) {
            Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null) {
                try {
                    startActivity(launch);
                    return;
                } catch (Exception ignored) {
                }
            }
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("market://details?id=" + pkg)));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                        "https://play.google.com/store/apps/details?id=" + pkg)));
            } catch (Exception ignored) {
                Toast.makeText(this, "Tidak bisa membuka Play Store",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void openUrbanVpn(boolean urbanInstalled, boolean urbanPremiumInstalled) {
        String pkg = urbanInstalled ? URBAN_VPN_PACKAGE
                : urbanPremiumInstalled ? URBAN_VPN_PREMIUM_PACKAGE : null;
        if (pkg != null) {
            Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null) {
                try {
                    startActivity(launch);
                    return;
                } catch (Exception ignored) {
                }
            }
        }
        // Belum terpasang: Play Store (market:// dengan fallback https).
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("market://details?id=" + URBAN_VPN_PACKAGE)));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                        "https://play.google.com/store/apps/details?id="
                                + URBAN_VPN_PACKAGE)));
            } catch (Exception ignored) {
                Toast.makeText(this, "Tidak bisa membuka Play Store",
                        Toast.LENGTH_LONG).show();
            }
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

        page.addView(sectionTitle("Ninja VPN & VPN Lainnya"));
        page.addView(bodyText(
                "Pilihan utama halaman VPN adalah Ninja VPN: gratis tanpa "
                        + "daftar akun, dipasang sekali saja, sesudah itu cukup "
                        + "dibuka dari Bukit Manager dan menekan Connect. Ninja "
                        + "adalah aplikasi terpisah, jadi tidak bisa diaktifkan "
                        + "dari dalam Bukit Manager tanpa memasangnya sekali. "
                        + "Extension Urban VPN Proxy hanya untuk browser komputer "
                        + "dan tidak bisa aktif di Android WebView; halaman VPN "
                        + "menyediakan tombol ke halaman resminya, peringatan "
                        + "keamanan soal laporan pengumpulan percakapan AI oleh "
                        + "extension itu, status VPN perangkat yang nyata, dan "
                        + "tombol aplikasi Urban VPN sebagai pilihan kedua. VPN "
                        + "berlaku untuk seluruh perangkat termasuk semua slot; "
                        + "Bukit Manager tidak menyediakan server VPN sendiri."));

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
                        + "akun terakhir aktif, VPN berisi Ninja VPN + status "
                        + "VPN perangkat. Chip token di atas percakapan slot "
                        + "menampilkan persen token akun itu.\n\n"
                        + "Catatan: 200 slot tersedia dan sesinya tersimpan terpisah, tetapi "
                        + "jumlah slot aktif bersamaan dibatasi RAM HP. Android dapat menutup "
                        + "proses slot di latar; membuka slot lagi memulihkan sesinya karena "
                        + "datanya tersimpan."));

        page.addView(sectionTitle("Tentang"));
        page.addView(bodyText("Bukit Manager versi " + UpdateCheck.CURRENT_VERSION + "\n"
                + Store.SLOT_COUNT + " slot multi-platform (Muse/Claude/Gemini/ChatGPT) "
                        + "\u2022 Grid akun \u2022 Foto profil \u2022 Chip token persen \u2022 "
                        + "Reset profil \u2022 Kamera di tombol + \u2022 Ninja VPN\n"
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
