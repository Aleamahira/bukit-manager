package com.bukit.manager;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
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
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Dashboard Bukit Manager: halaman Akun (200 slot, daftar beradapter +
 * pencarian), Monitor, dan Pengaturan, dengan navigasi bawah pill melayang.
 */
public class MainActivity extends Activity {

    private Store.Theme theme;
    private FrameLayout content;
    private LinearLayout navBar;
    private int tab = 0; // 0 Akun, 1 Monitor, 2 Pengaturan
    private String query = "";

    private static final String[] TAB_LABELS = {"Akun", "Monitor", "Pengaturan"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Segarkan status terakhir dibuka / nama setelah kembali dari slot.
        showTab(tab);
    }

    private void buildUi() {
        theme = Store.theme(this);
        getWindow().setStatusBarColor(theme.headerDark);
        getWindow().setNavigationBarColor(theme.background);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(theme.background);

        root.addView(buildHeader());

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Navigasi bawah pill melayang.
        FrameLayout navWrap = new FrameLayout(this);
        navWrap.setPadding(Ui.dp(this, 20), Ui.dp(this, 6),
                Ui.dp(this, 20), Ui.dp(this, 14));
        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackground(Ui.rounded(theme.headerDark, 999, this));
        navBar.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        navBar.setElevation(Ui.dp(this, 6));
        for (int i = 0; i < TAB_LABELS.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(TAB_LABELS[i]);
            b.setAllCaps(false);
            b.setTextSize(14);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setMinHeight(0);
            b.setMinimumHeight(0);
            b.setOnClickListener(v -> showTab(idx));
            navBar.addView(b, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        navWrap.addView(navBar);
        root.addView(navWrap);

        setContentView(root);
    }

    private View buildHeader() {
        FrameLayout header = new FrameLayout(this);
        header.addView(new HillsView(this, theme), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 168)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(Ui.dp(this, 20), Ui.dp(this, 22), Ui.dp(this, 20), 0);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.text(this, "BUKIT MANAGER", 24, Color.WHITE, true);
        title.setLetterSpacing(0.04f);
        titleRow.addView(title);
        TextView pill = Ui.text(this, "  " + Store.SLOT_COUNT + " SLOT  ", 11,
                Color.WHITE, true);
        pill.setBackground(Ui.rounded(theme.accent, 999, this));
        pill.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pp.leftMargin = Ui.dp(this, 10);
        titleRow.addView(pill, pp);
        texts.addView(titleRow);

        TextView sub = Ui.text(this,
                "Semua akun Muse dalam satu tempat, tiap slot sesi loginnya sendiri.",
                13, Color.argb(220, 255, 255, 255), false);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = Ui.dp(this, 6);
        texts.addView(sub, sp);

        Button broadcast = Ui.pillButton(this, "📣  Broadcast ke Semua Slot",
                theme.accent, Color.WHITE);
        broadcast.setOnClickListener(v -> Ui.showBroadcastDialog(this, () -> showTab(tab)));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.topMargin = Ui.dp(this, 14);
        texts.addView(broadcast, bp);

        header.addView(texts);
        return header;
    }

    private void showTab(int idx) {
        tab = idx;
        theme = Store.theme(this);
        // Perbarui gaya tombol navigasi.
        for (int i = 0; i < navBar.getChildCount(); i++) {
            Button b = (Button) navBar.getChildAt(i);
            if (i == tab) {
                b.setBackground(Ui.rounded(theme.accent, 999, this));
                b.setTextColor(Color.WHITE);
            } else {
                b.setBackgroundColor(Color.TRANSPARENT);
                b.setTextColor(Color.argb(200, 255, 255, 255));
            }
        }
        content.removeAllViews();
        View page = tab == 0 ? buildAccountsPage()
                : tab == 1 ? buildMonitorPage() : buildSettingsPage();
        content.addView(page);
    }

    // ---------------- Halaman Akun ----------------

    private View buildAccountsPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), 0);

        EditText search = new EditText(this);
        search.setHint("Cari slot: ketik nama atau nomor (mis. 150)…");
        search.setSingleLine(true);
        search.setTextSize(14);
        search.setBackground(Ui.roundedStroke(Color.WHITE, 0xFFD8CBB2, 1, 999, this));
        search.setPadding(Ui.dp(this, 18), Ui.dp(this, 10), Ui.dp(this, 18), Ui.dp(this, 10));
        if (!query.isEmpty()) search.setText(query);
        page.addView(search);

        TextView count = Ui.text(this, "", 12, theme.textMuted, false);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.topMargin = Ui.dp(this, 8);
        cp.bottomMargin = Ui.dp(this, 4);
        cp.leftMargin = Ui.dp(this, 6);
        page.addView(count, cp);

        SlotAdapter adapter = new SlotAdapter(count);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(Ui.dp(this, 10));
        list.setClipToPadding(false);
        list.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 16));
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) ->
                openSlot(adapter.slotAt(pos)));
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            Ui.showEditSlotDialog(this, adapter.slotAt(pos), () -> showTab(0));
            return true;
        });
        page.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString();
                adapter.applyFilter(query);
            }
        });
        adapter.applyFilter(query);
        return page;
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

    /** Adapter daftar slot dengan view recycling; aman untuk 200 slot. */
    private class SlotAdapter extends BaseAdapter {
        private final String[] names = Store.allNames(MainActivity.this);
        private final int[] colors = Store.allColorIndexes(MainActivity.this);
        private final long[] last = Store.allLastOpened(MainActivity.this);
        private final TextView countLabel;
        private List<Integer> visible = new ArrayList<>();

        SlotAdapter(TextView countLabel) {
            this.countLabel = countLabel;
        }

        void applyFilter(String q) {
            visible = new ArrayList<>();
            String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
            for (int i = 1; i <= Store.SLOT_COUNT; i++) {
                if (needle.isEmpty()
                        || names[i].toLowerCase(Locale.ROOT).contains(needle)
                        || String.valueOf(i).equals(needle)
                        || ("slot " + i).contains(needle)) {
                    visible.add(i);
                }
            }
            countLabel.setText("Menampilkan " + visible.size() + " dari "
                    + Store.SLOT_COUNT + " slot  •  tekan lama kartu untuk edit nama/warna");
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
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Ui.rounded(theme.card, 18, MainActivity.this));
                row.setPadding(Ui.dp(MainActivity.this, 14), Ui.dp(MainActivity.this, 12),
                        Ui.dp(MainActivity.this, 14), Ui.dp(MainActivity.this, 12));
                row.setElevation(Ui.dp(MainActivity.this, 2));

                h = new Holder();
                h.avatar = new TextView(MainActivity.this);
                h.avatar.setGravity(Gravity.CENTER);
                h.avatar.setTextColor(Color.WHITE);
                h.avatar.setTypeface(Typeface.DEFAULT_BOLD);
                h.avatar.setTextSize(15);
                row.addView(h.avatar, new LinearLayout.LayoutParams(
                        Ui.dp(MainActivity.this, 48), Ui.dp(MainActivity.this, 48)));

                LinearLayout texts = new LinearLayout(MainActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                h.name = Ui.text(MainActivity.this, "", 16, theme.text, true);
                h.status = Ui.text(MainActivity.this, "", 12, theme.textMuted, false);
                texts.addView(h.name);
                texts.addView(h.status);
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tp.leftMargin = Ui.dp(MainActivity.this, 14);
                row.addView(texts, tp);

                h.edit = Ui.pillButton(MainActivity.this, "✎",
                        Color.argb(28, 0, 0, 0), theme.text);
                h.open = Ui.pillButton(MainActivity.this, "Buka",
                        theme.hillMid, Color.WHITE);
                LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                op.leftMargin = Ui.dp(MainActivity.this, 8);
                row.addView(h.edit);
                row.addView(h.open, op);

                row.setTag(h);
                convertView = row;
            } else {
                h = (Holder) convertView.getTag();
            }

            int slot = visible.get(pos);
            h.avatar.setText(Ui.initialOf(names[slot], slot));
            h.avatar.setBackground(Ui.circle(Store.AVATAR_COLORS[colors[slot]]));
            h.name.setText(names[slot]);
            h.status.setText(last[slot] == 0
                    ? "Slot " + slot + "  •  Belum dibuka"
                    : "Slot " + slot + "  •  Terakhir dibuka " + formatTime(last[slot]));
            h.open.setOnClickListener(v -> openSlot(slot));
            h.edit.setOnClickListener(v ->
                    Ui.showEditSlotDialog(MainActivity.this, slot, () -> showTab(0)));
            return convertView;
        }

        private class Holder {
            TextView avatar, name, status;
            Button edit, open;
        }
    }

    // ---------------- Halaman Monitor ----------------

    private View buildMonitorPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), 0);

        Store.Broadcast bc = Store.currentBroadcast(this);
        int ok = 0, clip = 0, pending = 0, opened = 0;
        String[] bcStatus = new String[Store.SLOT_COUNT + 1];
        for (int i = 1; i <= Store.SLOT_COUNT; i++) {
            if (Store.lastOpened(this, i) > 0) opened++;
            if (bc != null) {
                bcStatus[i] = Store.broadcastStatus(this, i, bc.timestamp);
                if ("ok".equals(bcStatus[i])) ok++;
                else if ("clip".equals(bcStatus[i])) clip++;
                else pending++;
            }
        }

        LinearLayout summary = new LinearLayout(this);
        summary.setOrientation(LinearLayout.VERTICAL);
        summary.setBackground(Ui.rounded(theme.card, 18, this));
        summary.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        summary.setElevation(Ui.dp(this, 2));
        summary.addView(Ui.text(this, "Ringkasan", 16, theme.text, true));
        summary.addView(Ui.text(this,
                "Slot pernah dibuka: " + opened + "/" + Store.SLOT_COUNT, 13, theme.textMuted, false));
        if (bc == null) {
            summary.addView(Ui.text(this, "Belum ada broadcast yang dikirim.",
                    13, theme.textMuted, false));
        } else {
            summary.addView(Ui.text(this,
                    "Broadcast terakhir (" + formatTime(bc.timestamp) + "): "
                            + ok + "/" + Store.SLOT_COUNT + " terkirim, "
                            + clip + " tersalin (perlu paste), "
                            + pending + " pending (terkirim saat slot dibuka).",
                    13, theme.textMuted, false));
            String preview = bc.message.length() > 120
                    ? bc.message.substring(0, 120) + "…" : bc.message;
            TextView pv = Ui.text(this, "“" + preview + "”", 13, theme.text, false);
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pp.topMargin = Ui.dp(this, 6);
            summary.addView(pv, pp);
        }
        page.addView(summary);

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(Ui.dp(this, 8));
        list.setClipToPadding(false);
        list.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 16));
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
                row.setBackground(Ui.rounded(theme.card, 16, MainActivity.this));
                row.setPadding(Ui.dp(MainActivity.this, 14), Ui.dp(MainActivity.this, 10),
                        Ui.dp(MainActivity.this, 14), Ui.dp(MainActivity.this, 10));
                h = new Holder();
                h.avatar = new TextView(MainActivity.this);
                h.avatar.setGravity(Gravity.CENTER);
                h.avatar.setTextColor(Color.WHITE);
                h.avatar.setTypeface(Typeface.DEFAULT_BOLD);
                h.avatar.setTextSize(13);
                row.addView(h.avatar, new LinearLayout.LayoutParams(
                        Ui.dp(MainActivity.this, 40), Ui.dp(MainActivity.this, 40)));
                LinearLayout texts = new LinearLayout(MainActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                h.name = Ui.text(MainActivity.this, "", 15, theme.text, true);
                h.status = Ui.text(MainActivity.this, "", 12, theme.textMuted, false);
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
            h.name.setText(names[slot]);
            String openedText = last[slot] == 0 ? "Belum dibuka"
                    : "Terakhir dibuka " + formatTime(last[slot]);
            String bcText;
            if (bc == null) bcText = "Broadcast: belum ada";
            else if ("ok".equals(bcStatus[slot])) bcText = "Broadcast: terkirim ✓";
            else if ("clip".equals(bcStatus[slot])) bcText = "Broadcast: tersalin, perlu paste manual";
            else bcText = "Broadcast: pending, terkirim saat slot dibuka";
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
        page.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 20));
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
                    i == current ? theme.accent : 0xFFD8CBB2,
                    i == current ? 2 : 1, 16, this));
            card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
            int[] dots = {t.headerDark, t.hillMid, t.hillLight, t.accent};
            for (int c : dots) {
                View dot = new View(this);
                dot.setBackground(Ui.circle(c));
                LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(
                        Ui.dp(this, 22), Ui.dp(this, 22));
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
                showTab(2);
            });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.bottomMargin = Ui.dp(this, 10);
            page.addView(card, cp);
        }

        page.addView(sectionTitle("Slot Akun"));
        page.addView(bodyText(
                "Ada " + Store.SLOT_COUNT + " slot, masing-masing dengan sesi login Muse "
                        + "sendiri. Untuk mengganti nama atau warna avatar sebuah slot, "
                        + "tekan lama kartunya di halaman Akun (atau tombol ✎). "
                        + "Di dalam slot ada menu untuk menghapus data slot itu saja "
                        + "(logout) tanpa mengganggu slot lain."));

        page.addView(sectionTitle("Cara Pakai"));
        page.addView(bodyText(
                "1. Buka slot, login akun Muse di halaman yang muncul. Sesi tersimpan "
                        + "di slot itu.\n"
                        + "2. Ulangi untuk akun lain di slot berbeda.\n"
                        + "3. Tombol Broadcast mengirim satu pesan ke semua slot: slot yang "
                        + "sedang terbuka menerimanya sekarang, slot lain saat dibuka.\n"
                        + "4. Halaman Monitor menunjukkan status tiap slot dan broadcast terakhir.\n\n"
                        + "Catatan: 200 slot tersedia dan sesinya tersimpan terpisah, tetapi "
                        + "jumlah slot aktif bersamaan dibatasi RAM HP. Android dapat menutup "
                        + "proses slot di latar; membuka slot lagi memulihkan sesinya karena "
                        + "datanya tersimpan."));

        page.addView(sectionTitle("Tentang"));
        page.addView(bodyText("Bukit Manager versi 1.0.0\n"
                + Store.SLOT_COUNT + " slot akun Muse • Broadcast • Monitor\n"
                + "Untuk update, instal APK baru menimpa versi lama (jangan uninstall) "
                + "agar sesi akun tetap tersimpan."));

        return scroll;
    }

    private TextView sectionTitle(String s) {
        TextView t = Ui.text(this, s, 16, theme.text, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 18);
        lp.bottomMargin = Ui.dp(this, 10);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView bodyText(String s) {
        TextView t = Ui.text(this, s, 13, theme.textMuted, false);
        t.setLineSpacing(0, 1.25f);
        return t;
    }
}
