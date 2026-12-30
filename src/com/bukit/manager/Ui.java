package com.bukit.manager;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Pembantu UI programatis (tanpa AndroidX): bentuk, tombol pill,
 * dialog broadcast (template + target) & edit slot (nama, favorit, grup).
 * Gaya: ivory emerald tenang — hairline border, sage lembut, whitespace.
 */
public final class Ui {

    private Ui() {}

    public static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable rounded(int color, float radiusDp, Context ctx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(ctx, (int) radiusDp));
        return d;
    }

    public static GradientDrawable roundedStroke(int color, int strokeColor, int strokeDp,
                                                float radiusDp, Context ctx) {
        GradientDrawable d = rounded(color, radiusDp, ctx);
        d.setStroke(Math.max(1, dp(ctx, strokeDp)), strokeColor);
        return d;
    }

    public static GradientDrawable circle(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    public static TextView text(Context ctx, String s, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** Judul serif elegan (wordmark & judul besar saja). */
    public static TextView serifText(Context ctx, String s, float sizeSp, int color) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        t.setTypeface(Typeface.SERIF);
        return t;
    }

    public static Button pillButton(Context ctx, String label, int bg, int fg) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setTextColor(fg);
        b.setTextSize(13);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(rounded(bg, 999, ctx));
        b.setPadding(dp(ctx, 18), dp(ctx, 8), dp(ctx, 18), dp(ctx, 8));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setIncludeFontPadding(false);
        b.setStateListAnimator(null);
        return b;
    }

    public static AlertDialog.Builder dialogBuilder(Context ctx, Store.Theme th) {
        return new AlertDialog.Builder(ctx, th.dark
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert);
    }

    /** Warna destruktif (hapus/reset) yang terbaca di tema terang & gelap. */
    public static int dangerColor(Store.Theme th) {
        return th.dark ? 0xFFFF8A80 : 0xFFB3261E;
    }

    /** Samakan latar dialog bawaan dengan tema aktif (kartu membulat). */
    public static void styleDialog(AlertDialog dialog, Store.Theme th) {
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    roundedStroke(th.card, th.cardStroke, 1, 24, dialog.getContext()));
        }
    }

    public interface MenuListener {
        void onItem(int which);
    }

    /**
     * Dialog menu mengikuti tema aktif (bukan putih polos bawaan): kartu
     * membulat warna tema, judul, pesan opsional, baris item yang bisa
     * diketuk; item destruktif berwarna merah.
     */
    public static void showThemedMenu(Context ctx, String title, String message,
                                      List<String> items, boolean[] destructive,
                                      MenuListener listener) {
        showThemedMenu(ctx, title, message, items, destructive, listener, null);
    }

    public static void showThemedMenu(Context ctx, String title, String message,
                                      List<String> items, boolean[] destructive,
                                      MenuListener listener, Runnable onCancel) {
        Store.Theme th = Store.theme(ctx);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundedStroke(th.card, th.cardStroke, 1, 24, ctx));
        box.setPadding(dp(ctx, 8), dp(ctx, 18), dp(ctx, 8), dp(ctx, 10));

        TextView titleView = text(ctx, title, 17, th.text, true);
        titleView.setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0);
        box.addView(titleView);
        if (message != null && !message.isEmpty()) {
            TextView msg = text(ctx, message, 13, th.textMuted, false);
            msg.setLineSpacing(0, 1.3f);
            msg.setPadding(dp(ctx, 14), dp(ctx, 8), dp(ctx, 14), 0);
            box.addView(msg);
        }

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(ctx, 10), 0, 0);
        scroll.addView(list);
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = dialogBuilder(ctx, th).setView(box).create();
        if (onCancel != null) dialog.setOnCancelListener(d -> onCancel.run());
        for (int i = 0; i < items.size(); i++) {
            final int idx = i;
            boolean danger = destructive != null && i < destructive.length && destructive[i];
            TextView row = text(ctx, items.get(i), 15,
                    danger ? dangerColor(th) : th.text, danger);
            row.setPadding(dp(ctx, 14), dp(ctx, 13), dp(ctx, 14), dp(ctx, 13));
            row.setBackground(rounded(th.sagePale, 14, ctx));
            row.setClickable(true);
            row.setFocusable(true);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            rp.bottomMargin = dp(ctx, 6);
            row.setLayoutParams(rp);
            row.setOnClickListener(v -> {
                dialog.dismiss();
                if (listener != null) listener.onItem(idx);
            });
            list.addView(row);
        }
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        }
    }

    /** Dialog konfirmasi mengikuti tema aktif; tombol positif bisa merah. */
    public static void showThemedConfirm(Context ctx, String title, String message,
                                         String positiveLabel, boolean destructive,
                                         Runnable onPositive) {
        Store.Theme th = Store.theme(ctx);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundedStroke(th.card, th.cardStroke, 1, 24, ctx));
        box.setPadding(dp(ctx, 22), dp(ctx, 20), dp(ctx, 22), dp(ctx, 18));
        box.addView(text(ctx, title, 17, th.text, true));
        TextView msg = text(ctx, message, 14, th.textMuted, false);
        msg.setLineSpacing(0, 1.35f);
        box.addView(msg, topMargin(ctx, 10));

        AlertDialog dialog = dialogBuilder(ctx, th).setView(box).create();
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        Button cancel = pillButton(ctx, "Batal", th.sagePale,
                th.dark ? th.text : th.primary);
        cancel.setOnClickListener(v -> dialog.dismiss());
        row.addView(cancel);
        Button positive = pillButton(ctx, positiveLabel,
                destructive ? dangerColor(th) : th.primary,
                destructive ? Color.WHITE : th.onPrimary);
        positive.setOnClickListener(v -> {
            dialog.dismiss();
            if (onPositive != null) onPositive.run();
        });
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pp.leftMargin = dp(ctx, 10);
        row.addView(positive, pp);
        box.addView(row, topMargin(ctx, 18));
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        }
    }

    /**
     * Konfirmasi + jalankan hapus/reset profil slot (semua platform).
     * Metadata dihapus sekarang; sesi login dibersihkan proses slot itu
     * sendiri (sekarang bila sedang berjalan, atau saat slot dibuka lagi).
     */
    public static void confirmResetSlot(Context ctx, int slot, Runnable afterReset) {
        String platformName = Store.PLATFORM_NAMES[Store.slotPlatform(ctx, slot)];
        showThemedConfirm(ctx,
                "Hapus profil slot " + slot + "?",
                "Profil \u201C" + Store.slotName(ctx, slot) + "\u201D (" + platformName
                        + ") di slot ini akan dihapus: nama, foto, grup, favorit, "
                        + "sisa token, dan sesi login (logout). Platform kembali ke "
                        + "Muse dan slot jadi kosong seperti baru.\n\n"
                        + "Akunmu di " + platformName + " sendiri tidak terhapus, hanya "
                        + "sesi di HP ini. Slot lain tidak terpengaruh. Bila slot ini "
                        + "sedang terbuka, sesinya dibersihkan sekarang; bila tidak, "
                        + "sesi dibersihkan saat slot dibuka sekali lagi.",
                "Hapus profil", true,
                () -> {
                    Store.resetSlotProfile(ctx, slot);
                    Store.sendResetBroadcast(ctx, slot);
                    Toast.makeText(ctx,
                            "Profil slot " + slot + " dihapus (reset)",
                            Toast.LENGTH_SHORT).show();
                    if (afterReset != null) afterReset.run();
                });
    }

    public static EditText input(Context ctx, Store.Theme th, String hint) {
        EditText e = new EditText(ctx);
        e.setHint(hint);
        e.setTextColor(th.text);
        e.setHintTextColor(th.textMuted);
        e.setTextSize(14);
        e.setBackground(roundedStroke(th.searchBg, th.cardStroke, 1, 14, ctx));
        e.setPadding(dp(ctx, 14), dp(ctx, 11), dp(ctx, 14), dp(ctx, 11));
        return e;
    }

    public static String initialOf(String name, int slot) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty() || n.equals("Akun " + slot)) return String.valueOf(slot);
        char c = n.charAt(0);
        if (Character.isLetter(c)) return String.valueOf(Character.toUpperCase(c));
        return String.valueOf(slot);
    }

    private static LinearLayout.LayoutParams topMargin(Context ctx, int dpVal) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(ctx, dpVal);
        return lp;
    }

    // ---------------- Broadcast: template + target ----------------

    /** Dialog broadcast: pilih target (semua/favorit/grup), template, kirim. */
    public static void showBroadcastDialog(Context ctx, Runnable afterSend) {
        Store.Theme th = Store.theme(ctx);
        boolean[] favs = Store.allFavorites(ctx);
        String[] groups = Store.allGroups(ctx);
        List<String> groupNames = Store.groupNames(ctx);

        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(ctx, 20), dp(ctx, 6), dp(ctx, 20), dp(ctx, 4));

        // Pilihan target.
        TextView targetLabel = text(ctx, "Kirim ke", 13, th.textMuted, true);
        box.addView(targetLabel);
        RadioGroup targets = new RadioGroup(ctx);
        targets.setOrientation(RadioGroup.VERTICAL);
        List<List<Integer>> targetSlots = new ArrayList<>();
        List<String> targetLabels = new ArrayList<>();

        List<Integer> all = new ArrayList<>();
        for (int i = 1; i <= Store.SLOT_COUNT; i++) all.add(i);
        addTargetOption(ctx, th, targets, targetSlots, targetLabels,
                "Semua slot (" + Store.SLOT_COUNT + ")", all, "Semua slot", true);

        List<Integer> favList = new ArrayList<>();
        for (int i = 1; i <= Store.SLOT_COUNT; i++) if (favs[i]) favList.add(i);
        if (!favList.isEmpty()) {
            addTargetOption(ctx, th, targets, targetSlots, targetLabels,
                    "Favorit saja (" + favList.size() + ")", favList, "Favorit", false);
        }
        int[] platforms = Store.allPlatforms(ctx);
        for (int pf = 0; pf < Store.PLATFORM_NAMES.length; pf++) {
            List<Integer> members = new ArrayList<>();
            for (int i = 1; i <= Store.SLOT_COUNT; i++) {
                if (platforms[i] == pf) members.add(i);
            }
            if (!members.isEmpty() && members.size() < Store.SLOT_COUNT) {
                addTargetOption(ctx, th, targets, targetSlots, targetLabels,
                        "Platform " + Store.PLATFORM_NAMES[pf] + " (" + members.size() + ")",
                        members, Store.PLATFORM_NAMES[pf], false);
            }
        }
        for (String g : groupNames) {
            List<Integer> members = new ArrayList<>();
            for (int i = 1; i <= Store.SLOT_COUNT; i++) {
                if (g.equals(groups[i])) members.add(i);
            }
            addTargetOption(ctx, th, targets, targetSlots, targetLabels,
                    "Grup " + g + " (" + members.size() + ")", members,
                    "Grup " + g, false);
        }
        box.addView(targets);

        TextView info = text(ctx,
                "Slot target yang sedang terbuka menerimanya sekarang; "
                        + "slot target lain menerimanya saat dibuka.",
                12, th.textMuted, false);
        box.addView(info, topMargin(ctx, 4));

        EditText input = input(ctx, th, "Tulis pesan untuk akun target…");
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMinLines(3);
        input.setGravity(Gravity.TOP);
        box.addView(input, topMargin(ctx, 12));

        // Baris template.
        LinearLayout tplRow = new LinearLayout(ctx);
        tplRow.setOrientation(LinearLayout.HORIZONTAL);
        Button useTpl = pillButton(ctx, "Template…", th.sagePale, th.text);
        useTpl.setOnClickListener(v -> showTemplatePicker(ctx, th, input));
        tplRow.addView(useTpl);
        Button saveTpl = pillButton(ctx, "Simpan sebagai template",
                Color.TRANSPARENT, th.primary);
        saveTpl.setOnClickListener(v -> {
            String msg = input.getText().toString().trim();
            if (msg.isEmpty()) {
                Toast.makeText(ctx, "Tulis pesannya dulu", Toast.LENGTH_SHORT).show();
                return;
            }
            showSaveTemplateDialog(ctx, th, msg);
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        sp.leftMargin = dp(ctx, 8);
        tplRow.addView(saveTpl, sp);
        box.addView(tplRow, topMargin(ctx, 10));

        ScrollView scroll = new ScrollView(ctx);
        scroll.addView(box);

        AlertDialog broadcastDialog = dialogBuilder(ctx, th)
                .setTitle("Broadcast")
                .setView(scroll)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Kirim", (d, w) -> {
                    String msg = input.getText().toString().trim();
                    if (msg.isEmpty()) {
                        Toast.makeText(ctx, "Pesan masih kosong",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    int checked = targets.getCheckedRadioButtonId();
                    int idx = checked >= 0 ? checked : 0;
                    List<Integer> slots = targetSlots.get(idx);
                    Store.saveBroadcast(ctx, msg, slots, targetLabels.get(idx));
                    Intent intent = new Intent(Store.ACTION_BROADCAST);
                    intent.setPackage(ctx.getPackageName());
                    ctx.sendBroadcast(intent);
                    Toast.makeText(ctx,
                            "Broadcast diantrekan ke " + slots.size() + " slot ("
                                    + targetLabels.get(idx) + ")",
                            Toast.LENGTH_LONG).show();
                    if (afterSend != null) afterSend.run();
                })
                .create();
        broadcastDialog.show();
        styleDialog(broadcastDialog, th);
    }

    private static void addTargetOption(Context ctx, Store.Theme th, RadioGroup group,
                                        List<List<Integer>> slotsList,
                                        List<String> labels, String label,
                                        List<Integer> slots, String shortLabel,
                                        boolean checked) {
        RadioButton rb = new RadioButton(ctx);
        rb.setId(slotsList.size());
        rb.setText(label);
        rb.setTextColor(th.text);
        rb.setTextSize(14);
        rb.setChecked(checked);
        group.addView(rb);
        slotsList.add(slots);
        labels.add(shortLabel);
    }

    private static void showTemplatePicker(Context ctx, Store.Theme th, EditText input) {
        List<Store.Template> templates = Store.templates(ctx);
        if (templates.isEmpty()) {
            Toast.makeText(ctx, "Belum ada template tersimpan",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> names = new ArrayList<>();
        for (Store.Template t : templates) names.add(t.name);
        names.add("Hapus template\u2026");
        boolean[] danger = new boolean[names.size()];
        danger[names.size() - 1] = true;
        showThemedMenu(ctx, "Pilih template", null, names, danger, which -> {
            if (which < templates.size()) {
                input.setText(templates.get(which).message);
                input.setSelection(input.getText().length());
            } else {
                showDeleteTemplateDialog(ctx, th);
            }
        });
    }

    private static void showDeleteTemplateDialog(Context ctx, Store.Theme th) {
        List<Store.Template> templates = Store.templates(ctx);
        List<String> names = new ArrayList<>();
        for (Store.Template t : templates) names.add(t.name);
        boolean[] danger = new boolean[names.size()];
        java.util.Arrays.fill(danger, true);
        showThemedMenu(ctx, "Hapus template", "Ketuk template yang mau dihapus:",
                names, danger, which -> {
                    Store.removeTemplate(ctx, which);
                    Toast.makeText(ctx, "Template dihapus", Toast.LENGTH_SHORT).show();
                });
    }

    private static void showSaveTemplateDialog(Context ctx, Store.Theme th, String message) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(ctx, 20), dp(ctx, 8), dp(ctx, 20), 0);
        EditText name = input(ctx, th, "Nama template (mis. Sapaan pagi)");
        name.setSingleLine(true);
        box.addView(name);
        dialogBuilder(ctx, th)
                .setTitle("Simpan template")
                .setView(box)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", (d, w) -> {
                    String n = name.getText().toString().trim();
                    if (n.isEmpty()) {
                        Toast.makeText(ctx, "Nama template masih kosong",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Store.addTemplate(ctx, n, message);
                    Toast.makeText(ctx, "Template \"" + n + "\" tersimpan",
                            Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    // ---------------- Edit slot: nama, favorit, grup, warna ----------------

    /** Pemilih foto galeri disediakan Activity pemanggil (SAF OpenDocument). */
    public interface PhotoPicker {
        void pickPhoto(int slot);
    }

    public static void showEditSlotDialog(Context ctx, int slot, Runnable afterSave) {
        showEditSlotDialog(ctx, slot, afterSave, null);
    }

    public static void showEditSlotDialog(Context ctx, int slot, Runnable afterSave,
                                          PhotoPicker photoPicker) {
        Store.Theme th = Store.theme(ctx);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(ctx, 20), dp(ctx, 6), dp(ctx, 20), dp(ctx, 4));

        TextView nameLabel = text(ctx, "Account Alias (nama akun)", 13, th.textMuted, true);
        box.addView(nameLabel);
        EditText nameInput = input(ctx, th, "Contoh: Muse 1 / Kerja 1");
        nameInput.setText(Store.slotName(ctx, slot));
        nameInput.setSelectAllOnFocus(true);
        nameInput.setSingleLine(true);
        box.addView(nameInput, topMargin(ctx, 6));

        // Note (opsional) ala Muse Switcher (1.3.2).
        TextView noteLabel = text(ctx, "Note (opsional)", 13,
                th.textMuted, true);
        box.addView(noteLabel, topMargin(ctx, 12));
        EditText noteInput = input(ctx, th,
                "Catatan bebas untuk akun ini");
        noteInput.setText(Store.slotNote(ctx, slot));
        noteInput.setSingleLine(true);
        box.addView(noteInput, topMargin(ctx, 6));

        // Lock Timezone (opsional) ala Muse Switcher (1.3.2).
        TextView tzLabel = text(ctx, "Lock Timezone (opsional)", 13,
                th.textMuted, true);
        box.addView(tzLabel, topMargin(ctx, 12));
        final String[] chosenTz = {Store.slotTimezone(ctx, slot)};
        Button tzBtn = pillButton(ctx, "", th.sagePale, th.text);
        tzBtn.setTextSize(12);
        Runnable refreshTz = () -> {
            String label = Store.TIMEZONE_LABELS[0];
            for (int i = 0; i < Store.TIMEZONE_IDS.length; i++) {
                if (Store.TIMEZONE_IDS[i].equals(chosenTz[0])) {
                    label = Store.TIMEZONE_LABELS[i];
                }
            }
            tzBtn.setText(label + "  \u25BE");
        };
        refreshTz.run();
        tzBtn.setOnClickListener(v -> showThemedMenu(ctx,
                "Lock Timezone", null,
                java.util.Arrays.asList(Store.TIMEZONE_LABELS), null,
                which -> {
                    chosenTz[0] = Store.TIMEZONE_IDS[which];
                    refreshTz.run();
                }));
        box.addView(tzBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 42)));

        // Bahasa halaman + preset wilayah mengikuti negara VPS (1.3.7).
        // Tanpa ini halaman membaca timezone + bahasa perangkat
        // (Asia/Jakarta + id-ID) walau IP keluar Mumbai.
        final String[] langIds = {"", "en-IN", "en-US", "en-SG", "ja-JP", "id-ID"};
        final String[] langLabels = {"Ikuti sistem (bawaan)",
                "English (India) en-IN", "English (US) en-US",
                "English (Singapore) en-SG", "Japanese ja-JP",
                "Bahasa Indonesia id-ID"};
        TextView langLabel = text(ctx, "Bahasa halaman (opsional)", 13,
                th.textMuted, true);
        box.addView(langLabel, topMargin(ctx, 12));
        final String[] chosenLang = {Store.slotLanguage(ctx, slot)};
        Button langBtn = pillButton(ctx, "", th.sagePale, th.text);
        langBtn.setTextSize(12);
        Runnable refreshLang = () -> {
            String label = langLabels[0];
            for (int i = 0; i < langIds.length; i++) {
                if (langIds[i].equals(chosenLang[0])) label = langLabels[i];
            }
            langBtn.setText(label + "  \u25BE");
        };
        refreshLang.run();
        langBtn.setOnClickListener(v -> showThemedMenu(ctx,
                "Bahasa halaman", null,
                java.util.Arrays.asList(langLabels), null,
                which -> {
                    chosenLang[0] = langIds[which];
                    refreshLang.run();
                }));
        box.addView(langBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 42)));
        CheckBox regionBox = new CheckBox(ctx);
        regionBox.setText("\uD83C\uDF0F  Preset wilayah mengikuti negara VPS");
        regionBox.setTextColor(th.text);
        regionBox.setTextSize(14);
        regionBox.setChecked(Store.slotRegionAuto(ctx, slot));
        box.addView(regionBox, topMargin(ctx, 10));
        String vpsCountry = Store.vpsCountry(ctx);
        String[] preset = Store.regionPreset(vpsCountry);
        Button regionBtn = pillButton(ctx,
                "\uD83C\uDF0F  Mode wilayah "
                        + SerendibFetcher.countryName(vpsCountry)
                        + " (" + preset[0] + " + " + preset[1] + ")",
                th.primary, th.onPrimary);
        regionBtn.setTextSize(12);
        regionBtn.setOnClickListener(v -> {
            regionBox.setChecked(true);
            chosenTz[0] = preset[0];
            chosenLang[0] = preset[1];
            refreshTz.run();
            refreshLang.run();
            Toast.makeText(ctx,
                    "Preset wilayah " + SerendibFetcher.countryName(vpsCountry)
                            + " aktif untuk slot ini. Ketuk Simpan, lalu "
                            + "buka ulang slotnya.",
                    Toast.LENGTH_LONG).show();
        });
        box.addView(regionBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 44)));
        box.addView(text(ctx,
                "Opsional (opt-in, bawaan mati seperti 1.3.0): preset "
                        + "wilayah mengunci timezone + bahasa halaman "
                        + "mengikuti negara VPS. Override ini bisa membuat "
                        + "sinyal halaman tidak wajar; nyalakan hanya bila "
                        + "perlu. Bukan jaminan fitur wilayah terbuka.",
                11, th.textMuted, false), topMargin(ctx, 6));

        CheckBox favBox = new CheckBox(ctx);
        favBox.setText("★  Tandai sebagai favorit");
        favBox.setTextColor(th.text);
        favBox.setTextSize(14);
        favBox.setChecked(Store.isFavorite(ctx, slot));
        box.addView(favBox, topMargin(ctx, 10));

        TextView groupLabel = text(ctx, "Grup / label (opsional)", 13, th.textMuted, true);
        box.addView(groupLabel, topMargin(ctx, 12));
        List<String> existing = Store.groupNames(ctx);
        String hint = existing.isEmpty()
                ? "Mis. Kerja, Pribadi, Klien A"
                : "Grup ada: " + String.join(", ", existing);
        EditText groupInput = input(ctx, th, hint);
        groupInput.setText(Store.slotGroup(ctx, slot));
        groupInput.setSingleLine(true);
        box.addView(groupInput, topMargin(ctx, 6));

        TextView groupColorLabel = text(ctx, "Warna label grup", 13, th.textMuted, true);
        box.addView(groupColorLabel, topMargin(ctx, 14));
        final int[] chosenGroupColor = {Store.groupColorIndex(ctx, slot)};
        box.addView(swatchRows(ctx, Store.GROUP_COLORS, chosenGroupColor), topMargin(ctx, 6));

        TextView avatarLabel = text(ctx, "Warna avatar", 13, th.textMuted, true);
        box.addView(avatarLabel, topMargin(ctx, 14));
        final int[] chosenAvatar = {Store.avatarColorIndex(ctx, slot)};
        box.addView(swatchRows(ctx, Store.AVATAR_COLORS, chosenAvatar), topMargin(ctx, 6));

        // Platform slot (Muse/Claude/Gemini/ChatGPT).
        TextView platformLabel = text(ctx, "Platform akun ini", 13, th.textMuted, true);
        box.addView(platformLabel, topMargin(ctx, 16));
        final int[] chosenPlatform = {Store.slotPlatform(ctx, slot)};
        LinearLayout platformRow = new LinearLayout(ctx);
        platformRow.setOrientation(LinearLayout.HORIZONTAL);
        Button[] platformBtns = new Button[Store.PLATFORM_NAMES.length];
        for (int i = 0; i < Store.PLATFORM_NAMES.length; i++) {
            final int pf = i;
            Button b = pillButton(ctx,
                    Store.PLATFORM_GLYPHS[i] + " " + Store.PLATFORM_NAMES[i],
                    th.sagePale, th.text);
            b.setTextSize(11);
            b.setPadding(dp(ctx, 6), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6));
            b.setOnClickListener(v -> {
                chosenPlatform[0] = pf;
                refreshPlatformButtons(th, platformBtns, chosenPlatform[0]);
            });
            platformBtns[i] = b;
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(0,
                    dp(ctx, 40), 1f);
            if (i > 0) pp.leftMargin = dp(ctx, 6);
            platformRow.addView(b, pp);
        }
        refreshPlatformButtons(th, platformBtns, chosenPlatform[0]);
        box.addView(platformRow, topMargin(ctx, 6));
        box.addView(text(ctx,
                "Slot membuka situs platform terpilih; sesi login tetap terpisah per slot. "
                        + "Ganti platform tidak menghapus sesi lama, tapi akun di slot ini "
                        + "sebaiknya satu platform saja.",
                11, th.textMuted, false), topMargin(ctx, 6));

        // Sisa token manual (platform tidak menampilkan angka yang bisa dibaca andal).
        TextView tokenLabel = text(ctx, "Sisa token (diisi manual)", 13, th.textMuted, true);
        box.addView(tokenLabel, topMargin(ctx, 16));
        LinearLayout tokenRow = new LinearLayout(ctx);
        tokenRow.setOrientation(LinearLayout.HORIZONTAL);
        EditText tokenInput = input(ctx, th, "Mis. 31B");
        tokenInput.setText(Store.slotToken(ctx, slot));
        tokenInput.setSingleLine(true);
        tokenRow.addView(tokenInput, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f));
        EditText pctInput = input(ctx, th, "% sisa");
        int curPct = Store.slotTokenPercent(ctx, slot);
        if (curPct >= 0) pctInput.setText(String.valueOf(curPct));
        pctInput.setSingleLine(true);
        pctInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams pctLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        pctLp.leftMargin = dp(ctx, 8);
        tokenRow.addView(pctInput, pctLp);
        box.addView(tokenRow, topMargin(ctx, 6));
        String usage = Store.usageInfo(ctx, slot);
        String tokenHelp = "Persen sisa ini tampil sebagai chip token di atas "
                + "percakapan slot dan progress bar di kartu dashboard. Bila "
                + "halaman platform menampilkan persen pemakaian, chip memakai "
                + "angka halaman itu; bila tidak ada, chip menampilkan perkiraan "
                + "token percakapan yang terlihat (bukan sisa kuota). Isi manual "
                + "di sini selalu didahulukan. Kosongkan bila tidak tahu.";
        if (Store.slotPlatform(ctx, slot) == Store.PLATFORM_MUSE
                && Store.usagePercent(ctx, slot) < 0) {
            tokenHelp += "\nKuota Muse belum terbaca untuk slot ini. "
                    + "Buka slotnya, tunggu halaman termuat, lalu buka "
                    + "menu profil/pengaturan/langganan di Muse agar "
                    + "halaman memuat data kuotanya; angka aslinya akan "
                    + "tampil di kartu dashboard dan chip slot.";
        }
        if (!usage.isEmpty()) {
            tokenHelp += "\nTerakhir terlihat di halaman slot: " + usage;
        }
        box.addView(text(ctx, tokenHelp, 11, th.textMuted, false), topMargin(ctx, 6));

        // Foto profil: otomatis dari halaman platform bila ditemukan, atau manual.
        TextView photoLabel = text(ctx, "Foto profil", 13, th.textMuted, true);
        box.addView(photoLabel, topMargin(ctx, 16));
        box.addView(text(ctx,
                Store.hasAvatar(ctx, slot)
                        ? (Store.isAvatarManual(ctx, slot)
                                ? "Foto saat ini: pilihanmu dari galeri."
                                : "Foto saat ini: diambil otomatis dari akun yang login di slot ini.")
                        : "Belum ada foto. Foto diambil otomatis dari akun yang login "
                                + "saat slot dibuka, atau pilih sendiri dari galeri.",
                11, th.textMuted, false), topMargin(ctx, 4));
        LinearLayout photoRow = new LinearLayout(ctx);
        photoRow.setOrientation(LinearLayout.HORIZONTAL);
        if (photoPicker != null) {
            Button pick = pillButton(ctx, "Pilih foto dari galeri", th.sagePale,
                    th.dark ? th.text : th.primary);
            pick.setTextSize(12);
            pick.setOnClickListener(v -> photoPicker.pickPhoto(slot));
            photoRow.addView(pick);
        }
        if (Store.hasAvatar(ctx, slot)) {
            Button del = pillButton(ctx, "Hapus foto", Color.TRANSPARENT, th.textMuted);
            del.setTextSize(12);
            del.setOnClickListener(v -> {
                Store.deleteAvatar(ctx, slot);
                Toast.makeText(ctx, "Foto profil dihapus", Toast.LENGTH_SHORT).show();
                if (afterSave != null) afterSave.run();
            });
            LinearLayout.LayoutParams dp2 = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            dp2.leftMargin = dp(ctx, 8);
            photoRow.addView(del, dp2);
        }
        if (photoRow.getChildCount() > 0) box.addView(photoRow, topMargin(ctx, 8));

        // VPS per slot (1.3.0): bersama / tanpa / profil khusus.
        TextView vpsLabel = text(ctx, "VPS slot ini", 13, th.textMuted, true);
        box.addView(vpsLabel, topMargin(ctx, 16));
        final String[] chosenVps = {Store.slotVpsAssignment(ctx, slot)};
        LinearLayout vpsBox = new LinearLayout(ctx);
        vpsBox.setOrientation(LinearLayout.VERTICAL);
        java.util.List<String[]> vpsOptions = new java.util.ArrayList<>();
        vpsOptions.add(new String[]{"", "Ikut tunnel bersama"});
        vpsOptions.add(new String[]{"none", "Tanpa tunnel"});
        try {
            for (VpsProfile p : VpsProfile.load(ctx).profiles) {
                vpsOptions.add(new String[]{p.id, "Profil: " + p.name});
            }
        } catch (Exception ignored) { }
        Button[] vpsBtns = new Button[vpsOptions.size()];
        for (int i = 0; i < vpsOptions.size(); i++) {
            final String val = vpsOptions.get(i)[0];
            Button b = pillButton(ctx, vpsOptions.get(i)[1], th.sagePale, th.text);
            b.setTextSize(12);
            b.setOnClickListener(v -> {
                chosenVps[0] = val;
                refreshVpsButtons(th, vpsBtns, vpsOptions, chosenVps[0]);
            });
            vpsBtns[i] = b;
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 40));
            if (i > 0) vlp.topMargin = dp(ctx, 6);
            vpsBox.addView(b, vlp);
        }
        refreshVpsButtons(th, vpsBtns, vpsOptions, chosenVps[0]);
        box.addView(vpsBox, topMargin(ctx, 6));
        box.addView(text(ctx,
                "Profil khusus berjalan sebagai tunnel sendiri (IP berbeda, "
                        + "maks. " + VpsTunnel.MAX_INSTANCES + " bersamaan) dan "
                        + "dihubungkan otomatis saat disimpan.",
                11, th.textMuted, false), topMargin(ctx, 6));

        // Account Proxy manual (opsional) ala Muse Switcher (1.3.2).
        TextView proxyLabel = text(ctx, "Account Proxy (opsional)", 13,
                th.textMuted, true);
        box.addView(proxyLabel, topMargin(ctx, 16));
        final String existingProxy = Store.slotAccountProxy(ctx, slot);
        final String maskedProxy = AccountProxyRelay.masked(existingProxy);
        EditText proxyInput = input(ctx, th,
                "http://user:pass@host:port / socks5://host:port");
        proxyInput.setText(maskedProxy);
        proxyInput.setSingleLine(true);
        box.addView(proxyInput, topMargin(ctx, 6));
        LinearLayout chipRow = new LinearLayout(ctx);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        String[][] chips = {{"Direct", "direct"},
                {"Clash 7890", "http://127.0.0.1:7890"},
                {"v2ray 10808", "socks5://127.0.0.1:10808"}};
        for (String[] chip : chips) {
            Button b = pillButton(ctx, chip[0], th.sagePale, th.text);
            b.setTextSize(11);
            b.setOnClickListener(v -> proxyInput.setText(chip[1]));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, dp(ctx, 38), 1f);
            clp.rightMargin = dp(ctx, 6);
            chipRow.addView(b, clp);
        }
        box.addView(chipRow, topMargin(ctx, 6));
        box.addView(text(ctx,
                "Proxy manual khusus slot ini (HTTP/HTTPS/SOCKS5, boleh "
                        + "ber-auth) didahulukan atas profil VPS/tunnel "
                        + "bersama. Kosongkan untuk ikut penetapan VPS. "
                        + "Kredensial tidak ikut backup (disamarkan).",
                11, th.textMuted, false), topMargin(ctx, 6));

        // Paste Cookies (opsional) ala Muse Switcher (1.3.2).
        TextView cookieLabel = text(ctx, "Paste Cookies (opsional)", 13,
                th.textMuted, true);
        box.addView(cookieLabel, topMargin(ctx, 16));
        EditText cookieInput = input(ctx, th,
                "Tempel cookie di sini (nama=nilai; ...)");
        cookieInput.setMinLines(2);
        cookieInput.setGravity(android.view.Gravity.TOP);
        box.addView(cookieInput, topMargin(ctx, 6));
        box.addView(text(ctx,
                "Hanya tempel cookie akunmu sendiri. Cookie diterapkan "
                        + "ke sesi slot ini saat slot dibuka, tidak "
                        + "ditampilkan lagi, dan tidak ikut backup.",
                11, th.textMuted, false), topMargin(ctx, 6));

        // Hapus / reset profil slot ini (semua platform).
        TextView resetLabel = text(ctx, "Hapus profil", 13, dangerColor(th), true);
        box.addView(resetLabel, topMargin(ctx, 20));
        box.addView(text(ctx,
                "Menghapus nama, foto, grup, favorit, sisa token, dan sesi login "
                        + "slot ini (logout); platform kembali ke Muse dan slot jadi "
                        + "kosong seperti baru. Akun di platformnya tidak terhapus.",
                11, th.textMuted, false), topMargin(ctx, 4));
        Button resetBtn = pillButton(ctx, "Hapus profil (reset slot)",
                Color.TRANSPARENT, dangerColor(th));
        resetBtn.setTextSize(13);
        resetBtn.setBackground(roundedStroke(Color.TRANSPARENT, dangerColor(th), 1, 999, ctx));
        final AlertDialog[] dialogHolder = new AlertDialog[1];
        resetBtn.setOnClickListener(v -> confirmResetSlot(ctx, slot, () -> {
            if (dialogHolder[0] != null) dialogHolder[0].dismiss();
            if (afterSave != null) afterSave.run();
        }));
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        resetLp.topMargin = dp(ctx, 10);
        box.addView(resetBtn, resetLp);

        ScrollView scroll = new ScrollView(ctx);
        scroll.addView(box);

        AlertDialog dialog = dialogBuilder(ctx, th)
                .setTitle("Edit Akun \u2014 Slot " + slot)
                .setView(scroll)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", (d, w) -> {
                    Store.setSlotName(ctx, slot, nameInput.getText().toString());
                    Store.setSlotNote(ctx, slot, noteInput.getText().toString());
                    Store.setSlotTimezone(ctx, slot, chosenTz[0]);
                    Store.setSlotLanguage(ctx, slot, chosenLang[0]);
                    Store.setSlotRegionAuto(ctx, slot, regionBox.isChecked());
                    String proxyText = proxyInput.getText().toString().trim();
                    if (proxyText.equals(maskedProxy)) {
                        // Tidak diubah: pertahankan proxy + kredensial lama.
                    } else if (proxyText.isEmpty()) {
                        Store.setSlotAccountProxy(ctx, slot, "");
                    } else if (AccountProxyRelay.parse(proxyText) != null) {
                        Store.setSlotAccountProxy(ctx, slot, proxyText);
                    } else {
                        Toast.makeText(ctx,
                                "Account Proxy tidak valid, tidak disimpan. "
                                        + "Format: http://user:pass@host:port",
                                Toast.LENGTH_LONG).show();
                    }
                    String cookieText = cookieInput.getText().toString();
                    if (!cookieText.trim().isEmpty()) {
                        Store.savePendingCookies(ctx, slot, cookieText);
                        Toast.makeText(ctx,
                                "Cookie akan diterapkan saat slot dibuka",
                                Toast.LENGTH_LONG).show();
                    }
                    Store.setFavorite(ctx, slot, favBox.isChecked());
                    Store.setSlotGroup(ctx, slot, groupInput.getText().toString(),
                            chosenGroupColor[0]);
                    Store.setAvatarColor(ctx, slot, chosenAvatar[0]);
                    Store.setSlotPlatform(ctx, slot, chosenPlatform[0]);
                    int pct = -1;
                    String pctText = pctInput.getText().toString().trim();
                    if (!pctText.isEmpty()) {
                        try {
                            pct = Math.max(0, Math.min(100, Integer.parseInt(pctText)));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    Store.setSlotToken(ctx, slot,
                            tokenInput.getText().toString(), pct);
                    Store.setSlotVpsAssignment(ctx, slot, chosenVps[0]);
                    if (!chosenVps[0].isEmpty() && !"none".equals(chosenVps[0])
                            && !VpsTunnel.isProfileActive(ctx, chosenVps[0])) {
                        VpsTunnelService.connectProfile(ctx, chosenVps[0]);
                    }
                    if (afterSave != null) afterSave.run();
                })
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        dialogHolder[0] = dialog;
        dialog.show();
        styleDialog(dialog, th);
        // Kolom nama langsung fokus, teks terpilih, keyboard muncul.
        nameInput.requestFocus();
        nameInput.selectAll();
    }

    private static void refreshVpsButtons(Store.Theme th, Button[] btns,
            java.util.List<String[]> options, String chosen) {
        for (int i = 0; i < btns.length; i++) {
            boolean sel = options.get(i)[0].equals(chosen);
            btns[i].setBackground(sel ? rounded(th.primary, 999, btns[i].getContext())
                    : roundedStroke(th.sagePale, th.cardStroke, 1, 999, btns[i].getContext()));
            btns[i].setTextColor(sel ? th.onPrimary : th.text);
        }
    }

    private static void refreshPlatformButtons(Store.Theme th, Button[] btns, int chosen) {
        for (int i = 0; i < btns.length; i++) {
            if (i == chosen) {
                btns[i].setBackground(rounded(th.primary, 999, btns[i].getContext()));
                btns[i].setTextColor(th.onPrimary);
            } else {
                btns[i].setBackground(roundedStroke(th.sagePale, th.cardStroke, 1, 999,
                        btns[i].getContext()));
                btns[i].setTextColor(th.text);
            }
        }
    }

    /** Dua baris lingkaran warna; chosen[0] diperbarui saat diklik. */
    private static LinearLayout swatchRows(Context ctx, int[] colors, int[] chosen) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        TextView[] swatches = new TextView[colors.length];
        LinearLayout row = null;
        for (int i = 0; i < colors.length; i++) {
            if (i % 5 == 0) {
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                wrap.addView(row);
            }
            final int idx = i;
            TextView sw = new TextView(ctx);
            sw.setGravity(Gravity.CENTER);
            sw.setTextColor(Color.WHITE);
            sw.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                    dp(ctx, 42), dp(ctx, 42));
            sp.rightMargin = dp(ctx, 8);
            sp.bottomMargin = dp(ctx, 8);
            sw.setLayoutParams(sp);
            sw.setOnClickListener(v -> {
                chosen[0] = idx;
                refreshSwatches(ctx, colors, swatches, chosen[0]);
            });
            swatches[i] = sw;
            row.addView(sw);
        }
        refreshSwatches(ctx, colors, swatches, chosen[0]);
        return wrap;
    }

    private static void refreshSwatches(Context ctx, int[] colors,
                                        TextView[] swatches, int chosen) {
        for (int i = 0; i < swatches.length; i++) {
            GradientDrawable d = circle(colors[i]);
            if (i == chosen) {
                d.setStroke(dp(ctx, 3), 0xFF14352A);
                swatches[i].setText("✓");
            } else {
                swatches[i].setText("");
            }
            swatches[i].setBackground(d);
        }
    }
}
