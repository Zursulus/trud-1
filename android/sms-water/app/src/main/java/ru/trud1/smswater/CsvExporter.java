package ru.trud1.smswater;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class CsvExporter {
    private CsvExporter() {}

    static String q(String s) {
        if (s == null) s = "";
        return '"' + s.replace("\"", "\"\"").replace("\r", " ").replace("\n", " ") + '"';
    }

    /** CSV с «;» и BOM UTF-8 — открывается в русском Excel без пляски кодировок. */
    public static String build(List<Reading> list) {
        SimpleDateFormat f = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US);
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("Дата SMS;Телефон;Участок;Показание;ХВС;ГВС;Распознавание;Отправка;Текст SMS\n");
        for (Reading r : list) {
            sb.append(q(f.format(new Date(r.smsTime)))).append(';')
              .append(q(r.sender)).append(';')
              .append(q(r.plot)).append(';')
              .append(q(r.value.replace('.', ','))).append(';')
              .append(q(r.cold.replace('.', ','))).append(';')
              .append(q(r.hot.replace('.', ','))).append(';')
              .append(q(r.parseLabel())).append(';')
              .append(q(r.syncLabel())).append(';')
              .append(q(r.rawText)).append('\n');
        }
        return sb.toString();
    }
}
