package ru.trud1.smswater;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public class SettingsActivity extends Activity {
    private EditText url, token, keywords;
    private Switch autoSend, background, onlyReadings;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitle("Настройки");
        ScrollView sv = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        root.setPadding(p, p, p, p);
        sv.addView(root);

        root.addView(label("Адрес сервера"));
        url = edit(root, Prefs.url(this));
        url.setInputType(InputType.TYPE_TEXT_VARIATION_URI);

        root.addView(label("Ключ доступа (API token)"));
        token = edit(root, Prefs.token(this));

        root.addView(label("Слова-фильтр через запятую (необязательно)"));
        keywords = edit(root, Prefs.keywords(this));
        keywords.setHint("например: вода, показания, счётчик");

        onlyReadings = sw(root, "Фильтр «только про воду» всегда включён: личные SMS, банки, коды и доставки не загружаются", true);
        onlyReadings.setEnabled(false);
        autoSend = sw(root, "Автоматически отправлять новые SMS на сервер", Prefs.autoSend(this));
        background = sw(root, "Фоновый приём SMS", Prefs.background(this));

        TextView note = new TextView(this);
        note.setText("Показания отправляются в тестовую таблицу на trud-1.ru. Ключ доступа уже вписан; меняйте его, только если ключ на сервере поменяли. Если оставить поле ключа пустым, будет использован встроенный ключ.");
        note.setPadding(0, dp(12), 0, dp(12));
        root.addView(note);

        Button save = new Button(this);
        save.setText("Сохранить");
        save.setAllCaps(false);
        save.setOnClickListener(v -> save());
        root.addView(save, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
    }

    private void save() {
        SharedPreferences.Editor e = Prefs.p(this).edit();
        String u = url.getText().toString().trim();
        e.putString("url", u.isEmpty() ? Prefs.DEFAULT_URL : u);
        e.putString("token", token.getText().toString().trim());
        e.putString("keywords", keywords.getText().toString().trim());
        e.putBoolean("only_readings", onlyReadings.isChecked());
        e.putBoolean("auto_send", autoSend.isChecked());
        e.putBoolean("background", background.isChecked());
        e.apply();
        try {
            if (background.isChecked()) SmsSyncService.start(this); else SmsSyncService.stop(this);
        } catch (Exception ex) {
            Toast.makeText(this, "Фоновый режим не запустился: " + ex.getMessage(), Toast.LENGTH_LONG).show();
        }
        Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show();
        finish();
    }

    private TextView label(String t) { TextView v = new TextView(this); v.setText(t); v.setPadding(0, dp(10), 0, 0); return v; }
    private EditText edit(LinearLayout root, String val) { EditText e = new EditText(this); e.setText(val); e.setSingleLine(true); root.addView(e); return e; }
    private Switch sw(LinearLayout root, String t, boolean on) { Switch s = new Switch(this); s.setText(t); s.setChecked(on); s.setPadding(0, dp(12), 0, 0); root.addView(s); return s; }
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
