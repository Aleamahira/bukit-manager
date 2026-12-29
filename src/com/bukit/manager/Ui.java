package com.bukit.manager;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Pembantu UI programatis (tanpa AndroidX): bentuk, tombol pill, dialog broadcast & edit slot. */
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
        d.setStroke(dp(ctx, strokeDp), strokeColor);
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

    public static Button pillButton(Context ctx, String label, int bg, int fg) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setTextColor(fg);
        b.setTextSize(13);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(rounded(bg, 999, ctx));
        b.setPadding(dp(ctx, 16), dp(ctx, 6), dp(ctx, 16), dp(ctx, 6));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        return b;
    }

    public static String initialOf(String name, int slot) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty() || n.equals("Akun " + slot)) return String.valueOf(slot);
        // Ambil huruf pertama kata pertama; kalau nama diawali angka, pakai nomor slot.
        char c = n.charAt(0);
        if (Character.isLetter(c)) return String.valueOf(Character.toUpperCase(c));
        return String.valueOf(slot);
    }

    /** Dialog broadcast: tulis pesan, simpan antrean, bangunkan slot yang sedang jalan. */
    public static void showBroadcastDialog(Context ctx, Runnable afterSend) {
        Store.Theme th = Store.theme(ctx);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(ctx, 20), dp(ctx, 8), dp(ctx, 20), 0);

        TextView info = text(ctx,
                "Pesan dikirim ke " + Store.SLOT_COUNT + " slot. Slot yang sedang terbuka "
                        + "menerimanya sekarang; slot lain menerimanya saat dibuka.",
                13, th.textMuted, false);
        box.addView(info);

        EditText input = new EditText(ctx);
        input.setHint("Tulis pesan untuk semua akun…");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMinLines(3);
        input.setGravity(Gravity.TOP);
        input.setBackground(roundedStroke(Color.WHITE, 0xFFD8CBB2, 1, 12, ctx));
        input.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(ctx, 12);
        box.addView(input, lp);

        new AlertDialog.Builder(ctx)
                .setTitle("Broadcast ke Semua Slot")
                .setView(box)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Kirim", (d, w) -> {
                    String msg = input.getText().toString().trim();
                    if (msg.isEmpty()) {
                        Toast.makeText(ctx, "Pesan masih kosong", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Store.saveBroadcast(ctx, msg);
                    Intent intent = new Intent(Store.ACTION_BROADCAST);
                    intent.setPackage(ctx.getPackageName());
                    ctx.sendBroadcast(intent);
                    Toast.makeText(ctx,
                            "Broadcast diantrekan ke " + Store.SLOT_COUNT + " slot",
                            Toast.LENGTH_LONG).show();
                    if (afterSend != null) afterSend.run();
                })
                .show();
    }

    /** Dialog edit satu slot: nama + warna avatar. */
    public static void showEditSlotDialog(Context ctx, int slot, Runnable afterSave) {
        Store.Theme th = Store.theme(ctx);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(ctx, 20), dp(ctx, 8), dp(ctx, 20), 0);

        EditText input = new EditText(ctx);
        input.setHint("Nama slot (mis. nama akun)");
        input.setText(Store.slotName(ctx, slot));
        input.setSelectAllOnFocus(true);
        input.setSingleLine(true);
        input.setBackground(roundedStroke(Color.WHITE, 0xFFD8CBB2, 1, 12, ctx));
        input.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10));
        box.addView(input);

        TextView label = text(ctx, "Warna avatar", 13, th.textMuted, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(ctx, 16);
        lp.bottomMargin = dp(ctx, 8);
        box.addView(label, lp);

        final int[] chosen = {Store.avatarColorIndex(ctx, slot)};
        LinearLayout row1 = new LinearLayout(ctx);
        LinearLayout row2 = new LinearLayout(ctx);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        TextView[] swatches = new TextView[Store.AVATAR_COLORS.length];
        for (int i = 0; i < Store.AVATAR_COLORS.length; i++) {
            final int idx = i;
            TextView sw = new TextView(ctx);
            sw.setGravity(Gravity.CENTER);
            sw.setTextColor(Color.WHITE);
            sw.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 44));
            sp.rightMargin = dp(ctx, 8);
            sp.bottomMargin = dp(ctx, 8);
            sw.setLayoutParams(sp);
            sw.setOnClickListener(v -> {
                chosen[0] = idx;
                refreshSwatches(ctx, swatches, chosen[0]);
            });
            swatches[i] = sw;
            (i < 5 ? row1 : row2).addView(sw);
        }
        refreshSwatches(ctx, swatches, chosen[0]);
        box.addView(row1);
        box.addView(row2);

        new AlertDialog.Builder(ctx)
                .setTitle("Edit Slot " + slot)
                .setView(box)
                .setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", (d, w) -> {
                    Store.setSlotName(ctx, slot, input.getText().toString());
                    Store.setAvatarColor(ctx, slot, chosen[0]);
                    if (afterSave != null) afterSave.run();
                })
                .show();
    }

    private static void refreshSwatches(Context ctx, TextView[] swatches, int chosen) {
        for (int i = 0; i < swatches.length; i++) {
            GradientDrawable d = circle(Store.AVATAR_COLORS[i]);
            if (i == chosen) {
                d.setStroke(dp(ctx, 3), 0xFF1E2B23);
                swatches[i].setText("✓");
            } else {
                swatches[i].setText("");
            }
            swatches[i].setBackground(d);
        }
    }
}
