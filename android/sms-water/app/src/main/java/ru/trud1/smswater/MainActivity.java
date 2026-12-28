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

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public class MainActivity extends Activity {
    private LinearLayout list, phonePanel, serverPanel;
    private TextView summary, serverSummary, monthLabel;
    private Button tabPhone, tabServer;
    private static final int REQ_PERMS = 10;
    private static final int REQ_CSV = 11;
    private static final int REQ_SERVER_CSV = 12;
    private static final int GREEN = 0xFF2E7D32;
    private static final int AMBER = 0xFFF9A825;
    private static final TimeZone MSK = TimeZone.getTimeZone("Europe/Moscow");

    private boolean serverTab = false;
    private final Calendar month = Calendar.getInstance(MSK);
    private byte[] pendingCsv;
    private byte[] serverCsv;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(12), dp(12), dp(8));
        root.setBackgroundColor(0xFFF6F8F6);

        LinearLayout head = row();
        TextView title = new TextView(this);
        title.setText("Труд-1 Счётчики");
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(0xFF1B5E20);
        head.addView(title, weight());
        head.addView(btn("Настройки", v -> startActivity(new Intent(this, SettingsActivity.class))));
        root.addView(head);

        LinearLayout tabs = row();
        tabPhone = btn("На телефоне", v -> showTab(false));
        tabServer = btn("За месяц (сайт)", v -> showTab(true));
        tabs.addView(tabPhone, weight());
        tabs.addView(tabServer, weight());
        root.addView(tabs);

        // ---- вкладка «На телефоне» ----
        phonePanel = new LinearLayout(this);
        phonePanel.setOrientation(LinearLayout.VERTICAL);
        summary = new TextView(this);
        summary.setTextSize(14);
        summary.setPadding(0, dp(4), 0, dp(6));
        phonePanel.addView(summary);
        LinearLayout row1 = row();
        row1.addView(btn("Загрузить из входящих", v -> askScan()), weight());
        row1.addView(btn("Экспорт CSV", v -> exportCsv()), weight());
        phonePanel.addView(row1);
        phonePanel.addView(btn("Отправить на сайт", v -> send()), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(phonePanel);

        // ---- вкладка «За месяц (сайт)» ----
        serverPanel = new LinearLayout(this);
        serverPanel.setOrientation(LinearLayout.VERTICAL);
        LinearLayout mrow = row();
        mrow.addView(btn("‹", v -> shiftMonth(-1)));
        monthLabel = new TextView(this);
        monthLabel.setTextSize(18);
        monthLabel.setTypeface(Typeface.DEFAULT_BOLD);
        monthLabel.setGravity(Gravity.CENTER);
        mrow.addView(monthLabel, weight());
        mrow.addView(btn("›", v -> shiftMonth(1)));
        mrow.addView(btn("Обновить", v -> loadServer()));
        serverPanel.addView(mrow);
        serverSummary = new TextView(this);
        serverSummary.setTextSize(14);
        serverSummary.setPadding(0, dp(4), 0, dp(6));
        serverPanel.addView(serverSummary);
        serverPanel.addView(btn("Выгрузить CSV за месяц", v -> exportServerCsv()), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(serverPanel);

        ScrollView sv = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        showTab(false);
        requestNeededPermissions();
    }

    @Override protected void onResume() {
        super.onResume();
        if (serverTab) loadServer(); else refresh();
        if (Prefs.background(this)) { try { SmsSyncService.start(this); } catch (Exception ignored) {} }
    }

    private void showTab(boolean server) {
        serverTab = server;
        phonePanel.setVisibility(server ? View.GONE : View.VISIBLE);
        serverPanel.setVisibility(server ? View.VISIBLE : View.GONE);
        tabPhone.setTypeface(server ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);
        tabServer.setTypeface(server ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        tabPhone.setTextColor(server ? 0xFF666666 : 0xFF1B5E20);
        tabServer.setTextColor(server ? 0xFF1B5E20 : 0xFF666666);
        if (server) loadServer(); else refresh();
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

    // ===================== «На телефоне» =====================

    private void refresh() {
        if (serverTab) return;
        List<Reading> all = ReadingDb.get(this).all();
        int check = 0, unsent = 0;
        for (Reading r : all) { if (!SmsParser.STATUS_OK.equals(r.parseStatus)) check++; if (!Reading.SYNC_SENT.equals(r.syncStatus)) unsent++; }
        String perm = checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED ? "" : "\n⚠ Нет доступа к SMS — разрешите в настройках телефона";
        summary.setText("Всего: " + all.size() + " · Проверить: " + check + " · Не отправлено: " + unsent + perm);
        list.removeAllViews();
        if (all.isEmpty()) {
            empty("Пока пусто.\nНажмите «Загрузить из входящих», чтобы собрать показания из уже полученных SMS, или просто ждите новые SMS.");
            return;
        }
        SimpleDateFormat f = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US);
        for (Reading r : all) list.addView(card(r, f));
    }

    private View card(Reading r, SimpleDateFormat f) {
        LinearLayout c = cardBox();
        boolean ok = SmsParser.STATUS_OK.equals(r.parseStatus);
        c.addView(topLine(r.plot, values(r.value, r.cold, r.hot), ok));
        c.addView(phoneLine(r.sender));

        TextView meta = small(f.format(new Date(r.smsTime)) + " · " + r.syncLabel()
                + (Reading.SYNC_ERROR.equals(r.syncStatus) && !r.syncMessage.isEmpty() ? " (" + r.syncMessage + ")" : ""));
        c.addView(meta);
        c.addView(rawLine(r.rawText));
        if (!ok && !r.reasons.isEmpty()) c.addView(reasonLine(r.reasons));
        c.setOnClickListener(v -> editDialog(r));
        return c;
    }

    private void editDialog(Reading r) {
        LinearLayout box = dialogBox();
        box.addView(phoneHeader(r.sender, r.plot));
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
        Toast.makeText(this, "Отправляю на сайт…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            Uploader.Outcome o = Uploader.sendUnsent(this);
            runOnUiThread(() -> { Toast.makeText(this, o.message, Toast.LENGTH_LONG).show(); refresh(); });
        }).start();
    }

    private void exportCsv() {
        if (ReadingDb.get(this).all().isEmpty()) { Toast.makeText(this, "Пока нечего выгружать", Toast.LENGTH_SHORT).show(); return; }
        pendingCsv = CsvExporter.build(ReadingDb.get(this).all()).getBytes(StandardCharsets.UTF_8);
        chooseCsvAction("trud1-pokazaniya-" + stamp() + ".csv", REQ_CSV);
    }

    // ===================== «За месяц (сайт)» =====================

    private String monthKey() {
        return new SimpleDateFormat("yyyy-MM", Locale.US) {{ setTimeZone(MSK); }}.format(month.getTime());
    }

    private void shiftMonth(int delta) {
        month.add(Calendar.MONTH, delta);
        loadServer();
    }

    private void loadServer() {
        if (!serverTab) return;
        final String m = monthKey();
        monthLabel.setText(m);
        serverSummary.setText("Загружаю с сайта…");
        list.removeAllViews();
        new Thread(() -> {
            ServerApi.MonthData d = ServerApi.loadMonth(this, m);
            runOnUiThread(() -> {
                if (!serverTab || !m.equals(monthKey())) return;
                renderServer(d);
            });
        }).start();
    }

    private void renderServer(ServerApi.MonthData d) {
        list.removeAllViews();
        if (!d.ok) {
            serverSummary.setText("⚠ " + d.message);
            empty("Не удалось загрузить данные с сайта.\nПроверьте интернет и нажмите «Обновить».");
            return;
        }
        String months = d.months.isEmpty() ? "" : "\nЕсть данные за: " + join(d.months);
        serverSummary.setText("За " + d.month + ": всего " + d.total + " · Распознано " + d.okCount + " · Проверить " + d.needsCheck + months);
        if (d.readings.isEmpty()) { empty("За этот месяц на сайте пока нет показаний."); return; }
        SimpleDateFormat f = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US);
        f.setTimeZone(MSK);
        for (ServerApi.ServerReading r : d.readings) list.addView(serverCard(r, f));
    }

    private View serverCard(ServerApi.ServerReading r, SimpleDateFormat f) {
        LinearLayout c = cardBox();
        boolean ok = "ok".equals(r.parseStatus);
        c.addView(topLine(r.plot, values(r.value, r.cold, r.hot), ok));
        c.addView(phoneLine(r.sender));
        String meta = f.format(new Date(r.smsTime));
        if (!r.plotHint.isEmpty() && !r.plotHint.equals(r.plot)) meta += " · по телефону в реестре: " + r.plotHint;
        c.addView(small(meta));
        c.addView(rawLine(r.rawText));
        if (!r.note.isEmpty()) c.addView(small("Примечание: " + r.note));
        c.setOnClickListener(v -> serverEditDialog(r));
        return c;
    }

    private void serverEditDialog(ServerApi.ServerReading r) {
        LinearLayout box = dialogBox();
        box.addView(phoneHeader(r.sender, r.plot));
        EditText plot = field(box, "Участок (например, Лесная 24А)", r.plot);
        EditText val = field(box, "Показание", r.value);
        EditText cold = field(box, "ХВС (если есть)", r.cold);
        EditText hot = field(box, "ГВС (если есть)", r.hot);
        EditText note = field(box, "Примечание", r.note);
        new AlertDialog.Builder(this)
                .setTitle("Исправить на сайте")
                .setView(box)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String p = plot.getText().toString().trim();
                    String vv = val.getText().toString().trim().replace(',', '.');
                    String c = cold.getText().toString().trim().replace(',', '.');
                    String h = hot.getText().toString().trim().replace(',', '.');
                    if (vv.isEmpty() && !c.isEmpty()) vv = c;
                    final String v = vv;
                    String st = !p.isEmpty() && !v.isEmpty() ? "ok" : "check";
                    String n = note.getText().toString().trim();
                    Toast.makeText(this, "Сохраняю на сайте…", Toast.LENGTH_SHORT).show();
                    new Thread(() -> {
                        String err = ServerApi.update(this, r.id, p, v, c, h, st, n);
                        runOnUiThread(() -> { Toast.makeText(this, err == null ? "Сохранено на сайте" : err, Toast.LENGTH_LONG).show(); loadServer(); });
                    }).start();
                })
                .setNeutralButton("Удалить", (d, w) -> new AlertDialog.Builder(this)
                        .setMessage("Удалить эту запись с сайта?")
                        .setPositiveButton("Удалить", (d2, w2) -> new Thread(() -> {
                            String err = ServerApi.delete(this, r.id);
                            runOnUiThread(() -> { Toast.makeText(this, err == null ? "Удалено" : err, Toast.LENGTH_LONG).show(); loadServer(); });
                        }).start())
                        .setNegativeButton("Отмена", null).show())
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void exportServerCsv() {
        final String m = monthKey();
        Toast.makeText(this, "Скачиваю CSV за " + m + "…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            ServerApi.Csv c = ServerApi.downloadCsv(this, m);
            runOnUiThread(() -> {
                if (c.data == null) { Toast.makeText(this, c.error, Toast.LENGTH_LONG).show(); return; }
                serverCsv = c.data;
                chooseCsvAction("trud1-sms-" + m + ".csv", REQ_SERVER_CSV);
            });
        }).start();
    }

    // ===================== CSV share/save =====================

    private String csvName = "trud1.csv";

    private void chooseCsvAction(String name, int req) {
        csvName = name;
        new AlertDialog.Builder(this)
                .setTitle("CSV: " + name)
                .setItems(new String[]{"Поделиться (Telegram, почта…)", "Сохранить в файл"}, (d, which) -> {
                    if (which == 0) shareCsv(req == REQ_SERVER_CSV ? serverCsv : pendingCsv, name);
                    else {
                        saveReq = req;
                        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                        i.addCategory(Intent.CATEGORY_OPENABLE);
                        i.setType("text/csv");
                        i.putExtra(Intent.EXTRA_TITLE, name);
                        startActivityForResult(i, req);
                    }
                }).show();
    }
    private int saveReq = REQ_CSV;

    private void shareCsv(byte[] data, String name) {
        try {
            File dir = new File(getCacheDir(), "export");
            dir.mkdirs();
            File f = new File(dir, name);
            try (OutputStream os = new FileOutputStream(f)) { os.write(data); }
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

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if ((req == REQ_CSV || req == REQ_SERVER_CSV) && res == RESULT_OK && data != null && data.getData() != null) {
            byte[] bytes = req == REQ_SERVER_CSV ? serverCsv : pendingCsv;
            if (bytes == null) return;
            try (OutputStream os = getContentResolver().openOutputStream(data.getData())) {
                os.write(bytes);
                Toast.makeText(this, "CSV сохранён", Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "Не удалось сохранить: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
    }

    // ===================== helpers =====================

    private LinearLayout cardBox() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(12), dp(8), dp(12), dp(8));
        c.setBackgroundColor(Color.WHITE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(4));
        c.setLayoutParams(lp);
        return c;
    }

    private View topLine(String plot, String vals, boolean ok) {
        LinearLayout top = row();
        TextView p = new TextView(this);
        p.setText((plot == null || plot.isEmpty() ? "Участок ?" : plot) + "   →   " + vals);
        p.setTextSize(17);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(p, weight());
        TextView st = new TextView(this);
        st.setText(ok ? "● Распознано" : "● Проверить");
        st.setTextColor(ok ? GREEN : AMBER);
        st.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(st);
        return top;
    }

    /** Номер, с которого пришли показания — сразу под адресом. */
    private TextView phoneLine(String sender) {
        TextView t = new TextView(this);
        t.setText("От: " + (sender == null || sender.isEmpty() ? "номер неизвестен" : sender));
        t.setTextSize(15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(0xFF0D47A1);
        return t;
    }

    private TextView phoneHeader(String sender, String plot) {
        TextView t = new TextView(this);
        t.setText("От: " + (sender == null || sender.isEmpty() ? "номер неизвестен" : sender)
                + "\nАдрес: " + (plot == null || plot.isEmpty() ? "не указан" : plot));
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(0xFF0D47A1);
        t.setPadding(0, dp(4), 0, dp(6));
        return t;
    }

    private TextView small(String s) { TextView t = new TextView(this); t.setText(s); t.setTextSize(12); t.setTextColor(0xFF666666); return t; }
    private TextView rawLine(String s) { TextView t = new TextView(this); t.setText("«" + s + "»"); t.setTextSize(13); return t; }
    private TextView reasonLine(String s) { TextView t = new TextView(this); t.setText(s); t.setTextSize(12); t.setTextColor(0xFFB26A00); return t; }

    private void empty(String s) {
        TextView e = new TextView(this);
        e.setText(s);
        e.setPadding(dp(8), dp(24), dp(8), dp(8));
        e.setGravity(Gravity.CENTER);
        list.addView(e);
    }

    private LinearLayout dialogBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        return box;
    }

    private EditText field(LinearLayout box, String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value == null ? "" : value);
        box.addView(e);
        return e;
    }

    private static String values(String value, String cold, String hot) {
        if ((cold != null && !cold.isEmpty()) || (hot != null && !hot.isEmpty())) {
            return (cold == null || cold.isEmpty() ? "" : "ХВС " + cold.replace('.', ',')) + (hot == null || hot.isEmpty() ? "" : "  ГВС " + hot.replace('.', ','));
        }
        return value == null || value.isEmpty() ? "?" : value.replace('.', ',');
    }

    private static String join(List<String> l) { StringBuilder sb = new StringBuilder(); for (String s : l) { if (sb.length() > 0) sb.append(", "); sb.append(s); } return sb.toString(); }
    private String stamp() { return new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date()); }
    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    private Button btn(String t, View.OnClickListener l) { Button b = new Button(this); b.setText(t); b.setAllCaps(false); b.setOnClickListener(l); return b; }
    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f); }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
