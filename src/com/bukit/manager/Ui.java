package com.bukit.manager;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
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
        b.setStateListAnimator(null);
        return b;
    }

    public static AlertDialog.Builder dialogBuilder(Context ctx, Store.Theme th) {
        return new AlertDialog.Builder(ctx, th.dark
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert);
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

        dialogBuilder(ctx, th)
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
                .show();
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
        String[] names = new String[templates.size() + 1];
        for (int i = 0; i < templates.size(); i++) names[i] = templates.get(i).name;
        names[templates.size()] = "Hapus template…";
        dialogBuilder(ctx, th)
                .setTitle("Pilih template")
                .setItems(names, (d, which) -> {
                    if (which < templates.size()) {
                        input.setText(templates.get(which).message);
                        input.setSelection(input.getText().length());
                    } else {
                        showDeleteTemplateDialog(ctx, th);
                    }
                })
                .show();
    }

    private static void showDeleteTemplateDialog(Context ctx, Store.Theme th) {
        List<Store.Template> templates = Store.templates(ctx);
        String[] names = new String[templates.size()];
        for (int i = 0; i < templates.size(); i++) names[i] = templates.get(i).name;
        dialogBuilder(ctx, th)
                .setTitle("Hapus template")
                .setItems(names, (d, which) -> {
                    Store.removeTemplate(ctx, which);
                    Toast.makeText(ctx, "Template dihapus", Toast.LENGTH_SHORT).show();
                })
                .show();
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

        TextView nameLabel = text(ctx, "Nama akun", 13, th.textMuted, true);
        box.addView(nameLabel);
        EditText nameInput = input(ctx, th, "Contoh: Muse 1 / Kerja 1");
        nameInput.setText(Store.slotName(ctx, slot));
        nameInput.setSelectAllOnFocus(true);
        nameInput.setSingleLine(true);
        box.addView(nameInput, topMargin(ctx, 6));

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
        String tokenHelp = "Muse dan platform lain tidak menampilkan sisa token yang bisa "
                + "dibaca otomatis dari web, jadi isi sendiri dari halaman akunmu; "
                + "persen mengisi progress bar di kartu. Kosongkan bila tidak tahu.";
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

        ScrollView scroll = new ScrollView(ctx);
        scroll.addView(box);

        AlertDialog dialog = dialogBuilder(ctx, th)
                .setTitle("Edit Akun \u2014 Slot " + slot)
                .setView(scroll)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", (d, w) -> {
                    Store.setSlotName(ctx, slot, nameInput.getText().toString());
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
                    if (afterSave != null) afterSave.run();
                })
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        dialog.show();
        // Kolom nama langsung fokus, teks terpilih, keyboard muncul.
        nameInput.requestFocus();
        nameInput.selectAll();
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
