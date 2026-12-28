package ru.trud1.smswater;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private LinearLayout list;
    private TextView summary;
    private static final int REQ_PERMS = 10;
    private static final int REQ_CSV = 11;
    private static final int GREEN = 0xFF2E7D32;
    private static final int AMBER = 0xFFF9A825;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(12), dp(12), dp(8));
        root.setBackgroundColor(0xFFF6F8F6);

        TextView title = new TextView(this);
        title.setText("Труд-1 Счётчики");
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(0xFF1B5E20);
        root.addView(title);

        summary = new TextView(this);
        summary.setTextSize(14);
        summary.setPadding(0, dp(4), 0, dp(6));
        root.addView(summary);

        LinearLayout row1 = row();
        row1.addView(btn("Загрузить из входящих", v -> askScan()), weight());
        row1.addView(btn("Настройки", v -> startActivity(new Intent(this, SettingsActivity.class))), weight());
        root.addView(row1);

        LinearLayout row2 = row();
        row2.addView(btn("Отправить на trud-1.ru", v -> send()), weight());
        row2.addView(btn("Экспорт CSV", v -> exportCsv()), weight());
        root.addView(row2);

        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        requestNeededPermissions();
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
        if (Prefs.background(this)) { try { SmsSyncService.start(this); } catch (Exception ignored) {} }
    }

    private void requestNeededPermissions() {
        List<String> need = new ArrayList<>();
        for (String p : new String[]{Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS}) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), REQ_PERMS);
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        if (req == REQ_PERMS) {
            boolean sms = checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
            if (!sms) Toast.makeText(this, "Без доступа к SMS приложение не сможет читать показания", Toast.LENGTH_LONG).show();
            refresh();
        }
    }

    private void refresh() {
        List<Reading> all = ReadingDb.get(this).all();
        int check = 0, unsent = 0;
        for (Reading r : all) { if (!SmsParser.STATUS_OK.equals(r.parseStatus)) check++; if (!Reading.SYNC_SENT.equals(r.syncStatus)) unsent++; }
        String perm = checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED ? "" : "\n⚠ Нет доступа к SMS — разрешите в настройках телефона";
        summary.setText("Всего: " + all.size() + " · Проверить: " + check + " · Не отправлено: " + unsent + perm);
        list.removeAllViews();
        if (all.isEmpty()) {
            TextView e = new TextView(this);
            e.setText("Пока пусто.\nНажмите «Загрузить из входящих», чтобы собрать показания из уже полученных SMS, или просто ждите новые SMS.");
            e.setPadding(dp(8), dp(24), dp(8), dp(8));
            e.setGravity(Gravity.CENTER);
            list.addView(e);
            return;
        }
        SimpleDateFormat f = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US);
        for (Reading r : all) list.addView(card(r, f));
    }

    private View card(Reading r, SimpleDateFormat f) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(12), dp(8), dp(12), dp(8));
        c.setBackgroundColor(Color.WHITE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        c.setLayoutParams(lp);

        LinearLayout top = row();
        TextView plot = new TextView(this);
        String vals = r.value.isEmpty() ? "?" : r.value.replace('.', ',');
        if (!r.cold.isEmpty() || !r.hot.isEmpty()) {
            vals = (r.cold.isEmpty() ? "" : "ХВС " + r.cold.replace('.', ',')) + (r.hot.isEmpty() ? "" : "  ГВС " + r.hot.replace('.', ','));
        }
        plot.setText((r.plot.isEmpty() ? "Участок ?" : r.plot) + "   →   " + vals);
        plot.setTextSize(17);
        plot.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(plot, weight());
        TextView st = new TextView(this);
        boolean ok = SmsParser.STATUS_OK.equals(r.parseStatus);
        st.setText(ok ? "● Распознано" : "● Проверить");
        st.setTextColor(ok ? GREEN : AMBER);
        st.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(st);
        c.addView(top);

        TextView meta = new TextView(this);
        String sync = r.syncLabel() + (Reading.SYNC_ERROR.equals(r.syncStatus) && !r.syncMessage.isEmpty() ? " (" + r.syncMessage + ")" : "");
        meta.setText(r.sender + " · " + f.format(new Date(r.smsTime)) + " · " + sync);
        meta.setTextSize(12);
        meta.setTextColor(0xFF666666);
        c.addView(meta);

        TextView raw = new TextView(this);
        raw.setText("«" + r.rawText + "»");
        raw.setTextSize(13);
        c.addView(raw);

        if (!ok && !r.reasons.isEmpty()) {
            TextView why = new TextView(this);
            why.setText(r.reasons);
            why.setTextSize(12);
            why.setTextColor(0xFFB26A00);
            c.addView(why);
        }
        c.setOnClickListener(v -> editDialog(r));
        return c;
    }

    private void editDialog(Reading r) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        EditText plot = field(box, "Участок (например, Лесная 24А)", r.plot);
        EditText val = field(box, "Показание", r.value);
        EditText cold = field(box, "ХВС (если есть)", r.cold);
        EditText hot = field(box, "ГВС (если есть)", r.hot);
        new AlertDialog.Builder(this)
                .setTitle("Исправить показание")
                .setView(box)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String v = val.getText().toString().trim().replace(',', '.');
                    String c = cold.getText().toString().trim().replace(',', '.');
                    String h = hot.getText().toString().trim().replace(',', '.');
                    if (v.isEmpty() && !c.isEmpty()) v = c;
                    ReadingDb.get(this).updateManual(r.id, plot.getText().toString().trim(), v, c, h);
                    refresh();
                })
                .setNeutralButton("Удалить", (d, w) -> { ReadingDb.get(this).delete(r.id); refresh(); })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private EditText field(LinearLayout box, String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        box.addView(e);
        return e;
    }

    private void askScan() {
        if (checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            requestNeededPermissions();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Загрузить из входящих")
                .setItems(new String[]{"За последние 7 дней", "За последние 30 дней", "За последние 90 дней"}, (d, which) -> {
                    int days = which == 0 ? 7 : which == 1 ? 30 : 90;
                    scan(days);
                })
                .show();
    }

    private void scan(int days) {
        Toast.makeText(this, "Читаю входящие…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            InboxScanner.Stats s;
            try { s = InboxScanner.scan(this, days); } catch (Exception e) { s = null; }
            final InboxScanner.Stats fs = s;
            runOnUiThread(() -> {
                if (fs == null) Toast.makeText(this, "Не удалось прочитать SMS", Toast.LENGTH_LONG).show();
                else Toast.makeText(this, "Просмотрено SMS: " + fs.scanned + ", добавлено: " + fs.added + ", пропущено не про показания: " + fs.skipped, Toast.LENGTH_LONG).show();
                refresh();
            });
        }).start();
    }

    private void send() {
        Toast.makeText(this, "Отправляю…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            Uploader.Outcome o = Uploader.sendUnsent(this);
            runOnUiThread(() -> { Toast.makeText(this, o.message, Toast.LENGTH_LONG).show(); refresh(); });
        }).start();
    }

    private void exportCsv() {
        if (ReadingDb.get(this).all().isEmpty()) { Toast.makeText(this, "Пока нечего выгружать", Toast.LENGTH_SHORT).show(); return; }
        new AlertDialog.Builder(this)
                .setTitle("Экспорт CSV")
                .setItems(new String[]{"Поделиться (Telegram, почта…)", "Сохранить в файл"}, (d, which) -> {
                    if (which == 0) shareCsv(); else saveCsv();
                }).show();
    }

    private String csvName() {
        return "trud1-pokazaniya-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date()) + ".csv";
    }

    private void shareCsv() {
        try {
            java.io.File dir = new java.io.File(getCacheDir(), "export");
            dir.mkdirs();
            java.io.File f = new java.io.File(dir, csvName());
            try (OutputStream os = new java.io.FileOutputStream(f)) {
                os.write(CsvExporter.build(ReadingDb.get(this).all()).getBytes(StandardCharsets.UTF_8));
            }
            Uri uri = Uri.parse("content://ru.trud1.smswater.files/" + f.getName());
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/csv");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Отправить CSV"));
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка экспорта: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void saveCsv() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/csv");
        i.putExtra(Intent.EXTRA_TITLE, csvName());
        startActivityForResult(i, REQ_CSV);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_CSV && res == RESULT_OK && data != null && data.getData() != null) {
            try (OutputStream os = getContentResolver().openOutputStream(data.getData())) {
                os.write(CsvExporter.build(ReadingDb.get(this).all()).getBytes(StandardCharsets.UTF_8));
                Toast.makeText(this, "CSV сохранён", Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "Не удалось сохранить: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
    }

    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); return l; }
    private Button btn(String t, View.OnClickListener l) { Button b = new Button(this); b.setText(t); b.setAllCaps(false); b.setOnClickListener(l); return b; }
    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f); }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
