package com.bukit.manager;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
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
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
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
 * Dashboard Bukit Manager — desain terang ivory emerald yang tenang.
 * Halaman Akun (200 slot, pencarian, filter favorit/grup, ringkasan),
 * Monitor, dan Pengaturan (tema, backup, cek update).
 */
public class MainActivity extends Activity {

    private Store.Theme theme;
    private FrameLayout content;
    private LinearLayout navBar;
    private int tab = 0; // 0 Akun, 1 Monitor, 2 Pengaturan
    private String query = "";
    private String filter = "all"; // all | fav | recent | unopened | group:<nama>

    private static final String[] TAB_LABELS = {"Akun", "Monitor", "Pengaturan"};
    private static final int REQ_EXPORT = 2001;
    private static final int REQ_IMPORT = 2002;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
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
        navWrap.setPadding(Ui.dp(this, 20), Ui.dp(this, 6),
                Ui.dp(this, 20), Ui.dp(this, 14));
        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackground(Ui.roundedStroke(theme.navBg, theme.cardStroke, 1, 999, this));
        navBar.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        navBar.setElevation(Ui.dp(this, 3));
        for (int i = 0; i < TAB_LABELS.length; i++) {
            final int idx = i;
            Button b = new Button(this);
            b.setText(TAB_LABELS[i]);
            b.setAllCaps(false);
            b.setTextSize(14);
            b.setMinHeight(0);
            b.setMinimumHeight(0);
            b.setStateListAnimator(null);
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
        HillsView hills = new HillsView(this, theme);
        FrameLayout.LayoutParams hillsLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 92));
        hillsLp.gravity = Gravity.BOTTOM;
        header.addView(hills, hillsLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setGravity(Gravity.CENTER_HORIZONTAL);
        texts.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 20), Ui.dp(this, 10));

        ImageView logo = new ImageView(this);
        int logoRes = getResources().getIdentifier(
                "logo_header", "drawable", getPackageName());
        if (logoRes != 0) logo.setImageResource(logoRes);
        logo.setContentDescription("Logo Bukit Manager");
        texts.addView(logo, new LinearLayout.LayoutParams(
                Ui.dp(this, 84), Ui.dp(this, 84)));

        TextView title = Ui.serifText(this, "BUKIT MANAGER", 25,
                theme.dark ? theme.text : theme.primary);
        title.setLetterSpacing(0.14f);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.topMargin = Ui.dp(this, 2);
        texts.addView(title, tp);

        TextView sub = Ui.text(this, Store.SLOT_COUNT + " slot akun Muse",
                13, theme.textMuted, false);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = Ui.dp(this, 3);
        texts.addView(sub, sp);

        header.addView(texts);
        return header;
    }

    private void showTab(int idx) {
        if (navBar == null || content == null) return;
        tab = idx;
        theme = Store.theme(this);
        for (int i = 0; i < navBar.getChildCount(); i++) {
            Button b = (Button) navBar.getChildAt(i);
            if (i == tab) {
                b.setBackground(Ui.rounded(theme.sagePale, 999, this));
                b.setTextColor(theme.dark ? theme.text : theme.primary);
                b.setTypeface(Typeface.DEFAULT_BOLD);
            } else {
                b.setBackgroundColor(Color.TRANSPARENT);
                b.setTextColor(theme.textMuted);
                b.setTypeface(Typeface.DEFAULT);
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
        page.setPadding(Ui.dp(this, 18), Ui.dp(this, 8), Ui.dp(this, 18), 0);

        // Pencarian pill sage pucat.
        EditText search = Ui.input(this, theme, "Cari slot akun…");
        search.setSingleLine(true);
        search.setBackground(Ui.roundedStroke(theme.searchBg, theme.cardStroke, 1, 999, this));
        search.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 12));
        if (!query.isEmpty()) search.setText(query);
        page.addView(search);

        // Kartu ringkasan slot terpakai.
        long[] last = Store.allLastOpened(this);
        int used = 0;
        for (int i = 1; i <= Store.SLOT_COUNT; i++) if (last[i] > 0) used++;
        page.addView(buildSummaryCard(used), marginTop(14));

        // Judul + tombol broadcast.
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView listTitle = Ui.serifText(this, "Daftar Akun", 20,
                theme.dark ? theme.text : theme.primary);
        titleRow.addView(listTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button broadcast = Ui.pillButton(this, "Broadcast", theme.sagePale,
                theme.dark ? theme.text : theme.primary);
        broadcast.setOnClickListener(v ->
                Ui.showBroadcastDialog(this, () -> showTab(tab)));
        titleRow.addView(broadcast);
        page.addView(titleRow, marginTop(16));

        // Chip filter: Semua / Favorit / Terakhir dibuka / Belum dibuka / grup.
        page.addView(buildFilterChips(), marginTop(10));

        TextView count = Ui.text(this, "", 12, theme.textMuted, false);
        LinearLayout.LayoutParams cp = marginTop(8);
        cp.leftMargin = Ui.dp(this, 4);
        page.addView(count, cp);

        SlotAdapter adapter = new SlotAdapter(count);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(Ui.dp(this, 12));
        list.setClipToPadding(false);
        list.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 16));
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
                adapter.applyFilter();
            }
        });
        adapter.applyFilter();
        return page;
    }

    private LinearLayout.LayoutParams marginTop(int dpVal) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, dpVal);
        return lp;
    }

    private View buildSummaryCard(int used) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 20, this));
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 14), Ui.dp(this, 18), Ui.dp(this, 14));
        card.setElevation(Ui.dp(this, 1));

        TextView label = Ui.text(this, "SLOT TERPAKAI", 11, theme.textMuted, true);
        label.setLetterSpacing(0.12f);
        card.addView(label);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView big = Ui.serifText(this, String.valueOf(used), 30,
                theme.dark ? theme.text : theme.primary);
        row.addView(big);
        TextView of = Ui.text(this, "  / " + Store.SLOT_COUNT, 16, theme.textMuted, false);
        row.addView(of);
        TextView avail = Ui.text(this,
                (Store.SLOT_COUNT - used) + " slot tersedia", 13, theme.textMuted, false);
        avail.setGravity(Gravity.END);
        row.addView(avail, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row, marginTop(2));

        // Progress bar tipis.
        FrameLayout bar = new FrameLayout(this);
        bar.setBackground(Ui.rounded(theme.sagePale, 999, this));
        View fill = new View(this);
        fill.setBackground(Ui.rounded(theme.primary, 999, this));
        FrameLayout.LayoutParams fillLp = new FrameLayout.LayoutParams(
                0, Ui.dp(this, 5));
        bar.addView(fill, fillLp);
        bar.post(() -> {
            int w = bar.getWidth();
            fillLp.width = Math.max(Ui.dp(this, 6),
                    (int) (w * (used / (float) Store.SLOT_COUNT)));
            fill.setLayoutParams(fillLp);
        });
        LinearLayout.LayoutParams barLp = marginTop(8);
        barLp.height = Ui.dp(this, 5);
        card.addView(bar, barLp);

        TextView note = Ui.text(this, "Kelola slot akun Muse Anda dengan rapi.",
                12, theme.textMuted, false);
        card.addView(note, marginTop(8));
        return card;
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
            b.setTextSize(12);
            b.setOnClickListener(v -> {
                filter = chip[0];
                showTab(0);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 8);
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

    /** Adapter daftar slot dengan view recycling; aman untuk 200 slot. */
    private class SlotAdapter extends BaseAdapter {
        private final String[] names = Store.allNames(MainActivity.this);
        private final int[] colors = Store.allColorIndexes(MainActivity.this);
        private final long[] last = Store.allLastOpened(MainActivity.this);
        private final boolean[] favs = Store.allFavorites(MainActivity.this);
        private final String[] groups = Store.allGroups(MainActivity.this);
        private final int[] groupColors = Store.allGroupColorIndexes(MainActivity.this);
        private final TextView countLabel;
        private List<Integer> visible = new ArrayList<>();

        SlotAdapter(TextView countLabel) {
            this.countLabel = countLabel;
        }

        void applyFilter() {
            visible = new ArrayList<>();
            String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
            for (int i = 1; i <= Store.SLOT_COUNT; i++) {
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
            countLabel.setText("Menampilkan " + visible.size() + " dari "
                    + Store.SLOT_COUNT + " slot  •  ketuk \u270E untuk edit nama");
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
                row.setBackground(Ui.roundedStroke(theme.card, theme.cardStroke, 1, 20,
                        MainActivity.this));
                row.setPadding(Ui.dp(MainActivity.this, 16), Ui.dp(MainActivity.this, 14),
                        Ui.dp(MainActivity.this, 16), Ui.dp(MainActivity.this, 14));
                row.setElevation(Ui.dp(MainActivity.this, 1));

                h = new Holder();
                h.avatar = new TextView(MainActivity.this);
                h.avatar.setGravity(Gravity.CENTER);
                h.avatar.setTextColor(Color.WHITE);
                h.avatar.setTypeface(Typeface.DEFAULT_BOLD);
                h.avatar.setTextSize(17);
                row.addView(h.avatar, new LinearLayout.LayoutParams(
                        Ui.dp(MainActivity.this, 52), Ui.dp(MainActivity.this, 52)));

                LinearLayout texts = new LinearLayout(MainActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                LinearLayout nameRow = new LinearLayout(MainActivity.this);
                nameRow.setOrientation(LinearLayout.HORIZONTAL);
                nameRow.setGravity(Gravity.CENTER_VERTICAL);
                h.name = Ui.text(MainActivity.this, "", 16,
                        theme.dark ? theme.text : theme.primary, true);
                nameRow.addView(h.name);
                h.chip = Ui.text(MainActivity.this, "", 10, Color.WHITE, true);
                h.chip.setPadding(Ui.dp(MainActivity.this, 8), Ui.dp(MainActivity.this, 2),
                        Ui.dp(MainActivity.this, 8), Ui.dp(MainActivity.this, 2));
                LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                chipLp.leftMargin = Ui.dp(MainActivity.this, 8);
                nameRow.addView(h.chip, chipLp);
                texts.addView(nameRow);
                h.status = Ui.text(MainActivity.this, "", 12, theme.textMuted, false);
                LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                stLp.topMargin = Ui.dp(MainActivity.this, 3);
                texts.addView(h.status, stLp);
                h.slotLabel = Ui.text(MainActivity.this, "", 11, theme.textMuted, false);
                h.slotLabel.setLetterSpacing(0.06f);
                texts.addView(h.slotLabel, stLp);
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tp.leftMargin = Ui.dp(MainActivity.this, 14);
                row.addView(texts, tp);

                LinearLayout actions = new LinearLayout(MainActivity.this);
                actions.setOrientation(LinearLayout.VERTICAL);
                actions.setGravity(Gravity.END);
                // Baris aksi atas: bintang favorit + tombol edit yang terlihat,
                // agar edit nama mudah ditemukan (tidak hanya tekan lama).
                LinearLayout topActions = new LinearLayout(MainActivity.this);
                topActions.setOrientation(LinearLayout.HORIZONTAL);
                topActions.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
                h.star = new TextView(MainActivity.this);
                h.star.setTextSize(18);
                h.star.setGravity(Gravity.CENTER);
                h.star.setContentDescription("Tandai favorit");
                topActions.addView(h.star, new LinearLayout.LayoutParams(
                        Ui.dp(MainActivity.this, 40), Ui.dp(MainActivity.this, 40)));
                h.edit = Ui.pillButton(MainActivity.this, "\u270E Edit",
                        theme.sagePale,
                        theme.dark ? theme.text : theme.primary);
                h.edit.setTextSize(12);
                h.edit.setContentDescription("Edit nama Muse");
                h.edit.setPadding(Ui.dp(MainActivity.this, 12), Ui.dp(MainActivity.this, 6),
                        Ui.dp(MainActivity.this, 12), Ui.dp(MainActivity.this, 6));
                topActions.addView(h.edit, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(MainActivity.this, 40)));
                actions.addView(topActions);
                h.open = Ui.pillButton(MainActivity.this, "Buka",
                        theme.primary, theme.onPrimary);
                LinearLayout.LayoutParams openLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                openLp.topMargin = Ui.dp(MainActivity.this, 4);
                actions.addView(h.open, openLp);
                row.addView(actions);

                row.setTag(h);
                convertView = row;
            } else {
                h = (Holder) convertView.getTag();
            }

            int slot = visible.get(pos);
            h.avatar.setText(Ui.initialOf(names[slot], slot));
            h.avatar.setBackground(Ui.circle(Store.AVATAR_COLORS[colors[slot]]));
            h.name.setText(names[slot]);
            if (groups[slot] != null && !groups[slot].isEmpty()) {
                h.chip.setVisibility(View.VISIBLE);
                h.chip.setText(groups[slot]);
                h.chip.setBackground(Ui.rounded(
                        Store.GROUP_COLORS[groupColors[slot]], 999, MainActivity.this));
            } else {
                h.chip.setVisibility(View.GONE);
            }
            h.status.setText(last[slot] == 0
                    ? "○  Belum dibuka"
                    : "●  Terakhir dibuka " + relativeDay(last[slot]));
            h.slotLabel.setText("MUSE  •  SLOT #"
                    + String.format(Locale.ROOT, "%03d", slot));
            h.star.setText(favs[slot] ? "★" : "☆");
            h.star.setTextColor(favs[slot] ? theme.primary : theme.textMuted);
            h.star.setOnClickListener(v -> {
                Store.setFavorite(MainActivity.this, slot, !favs[slot]);
                showTab(0);
            });
            h.open.setOnClickListener(v -> openSlot(slot));
            View.OnClickListener editListener = v ->
                    Ui.showEditSlotDialog(MainActivity.this, slot, () -> showTab(0));
            h.edit.setOnClickListener(editListener);
            // Ketuk nama/avatar juga membuka edit (intuitif), bukan membuka slot.
            h.name.setOnClickListener(editListener);
            h.avatar.setOnClickListener(editListener);
            return convertView;
        }

        private class Holder {
            TextView avatar, name, status, slotLabel, chip, star;
            Button open, edit;
        }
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
            String title = names[slot] + (favs[slot] ? "  ★" : "");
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
                showTab(2);
            });
            LinearLayout.LayoutParams cp = marginTop(0);
            cp.bottomMargin = Ui.dp(this, 10);
            page.addView(card, cp);
        }

        page.addView(sectionTitle("Backup Pengaturan"));
        page.addView(bodyText(
                "Ekspor nama slot, warna avatar, favorit, grup, template broadcast, "
                        + "dan tema ke file JSON. Sesi login TIDAK ikut terbackup — "
                        + "sesi tetap tersimpan aman di data tiap slot di HP ini."));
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

        page.addView(sectionTitle("Slot, Favorit & Grup"));
        page.addView(bodyText(
                "Ada " + Store.SLOT_COUNT + " slot, masing-masing dengan sesi login Muse "
                        + "sendiri. Ketuk bintang di kartu untuk menandai favorit. "
                        + "Ketuk tombol \u270E Edit (atau nama/avatar slot) untuk "
                        + "mengganti nama Muse, warna avatar, favorit, "
                        + "dan grup/label (mis. Kerja, Pribadi, Klien A). Filter di halaman "
                        + "Akun bisa menyaring Semua, Favorit, Terakhir dibuka, Belum dibuka, "
                        + "atau grup tertentu. Di dalam slot, ketuk tombol kecil \u22EF di tepi "
                        + "kanan untuk menu Dashboard/Broadcast/Muat Ulang (bisa digeser "
                        + "vertikal), dan menu \u22EE di atas untuk menghapus data "
                        + "slot itu saja (logout) tanpa mengganggu slot lain."));

        page.addView(sectionTitle("Cara Pakai"));
        page.addView(bodyText(
                "1. Buka slot, login akun Muse di halaman yang muncul. Sesi tersimpan "
                        + "di slot itu.\n"
                        + "2. Ulangi untuk akun lain di slot berbeda.\n"
                        + "3. Broadcast mengirim satu pesan ke semua slot, favorit saja, "
                        + "atau grup tertentu. Simpan pesan yang sering dipakai sebagai "
                        + "template. Slot target yang sedang terbuka menerimanya sekarang, "
                        + "slot target lain saat dibuka.\n"
                        + "4. Halaman Monitor menunjukkan status tiap slot dan broadcast "
                        + "terakhir.\n\n"
                        + "Catatan: 200 slot tersedia dan sesinya tersimpan terpisah, tetapi "
                        + "jumlah slot aktif bersamaan dibatasi RAM HP. Android dapat menutup "
                        + "proses slot di latar; membuka slot lagi memulihkan sesinya karena "
                        + "datanya tersimpan."));

        page.addView(sectionTitle("Tentang"));
        page.addView(bodyText("Bukit Manager versi " + UpdateCheck.CURRENT_VERSION + "\n"
                + Store.SLOT_COUNT + " slot akun Muse • Favorit & Grup • Broadcast • Monitor\n"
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
        if (requestCode == REQ_EXPORT) {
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
        Ui.dialogBuilder(this, theme)
                .setTitle("Impor backup?")
                .setMessage("Pengaturan saat ini (nama slot, warna, favorit, grup, "
                        + "template, tema) akan ditimpa isi backup. "
                        + "Sesi login tidak terpengaruh.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Impor", (d, w) -> {
                    try {
                        Store.importSettingsJson(this, json);
                        buildUi();
                        showTab(2);
                        Toast.makeText(this, "Backup berhasil diimpor",
                                Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        Toast.makeText(this, "Gagal mengimpor backup",
                                Toast.LENGTH_LONG).show();
                    }
                })
                .show();
    }
}
