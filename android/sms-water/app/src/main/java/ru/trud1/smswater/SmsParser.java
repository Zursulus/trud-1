package ru.trud1.smswater;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Разбор свободных SMS от жителей СНТ «Труд-1».
 * Участки в реестре записаны как «Улица Дом», например «Лесная 24А», «Миндальная 17В».
 * Чистый Java без Android-зависимостей, чтобы покрывать unit-тестами на JVM.
 */
public final class SmsParser {
    private SmsParser() {}

    public static final String STATUS_OK = "ok";        // Распознано
    public static final String STATUS_CHECK = "check";  // Проверить

    /** Улицы СНТ из реестра trud-1.ru (water_account.plot). */
    public static final String[] STREETS = {"Горная", "Лесная", "Миндальная", "Морская", "Овражная"};

    public static final class Result {
        public String plot = "";        // как написал человек, нормализовано: «Лесная 24А» или «24А»
        public String street = "";      // улица, если указана
        public String plotNumber = "";  // номер дома/участка
        public String value = "";       // основное показание (или ХВС)
        public String cold = "";        // ХВС
        public String hot = "";         // ГВС
        public String status = STATUS_CHECK;
        public final List<String> reasons = new ArrayList<>();
        public boolean recognized() { return STATUS_OK.equals(status); }
        public String statusLabel() { return recognized() ? "Распознано" : "Проверить"; }
        @Override public String toString() {
            return "plot=" + plot + " value=" + value + " cold=" + cold + " hot=" + hot
                    + " status=" + status + " reasons=" + reasons;
        }
    }

    private static final String NUM = "\\d{1,3}[абвгде]?+(?![а-яa-z\\d])";

    // Даты: 28.12.2026, 28.12.26, 28/12/2026, 2026-12-28, 28.12
    private static final Pattern DATE_FULL = Pattern.compile(
            "(?<!\\d)(?:\\d{1,2}[.\\/]\\d{1,2}[.\\/]\\d{2,4}|\\d{4}-\\d{1,2}-\\d{1,2})(?!\\d)");
    private static final Pattern DATE_SHORT = Pattern.compile("(?<!\\d)\\d{1,2}\\.\\d{1,2}(?!\\d)(?![.,]\\d)");
    private static final Pattern MONTH_WORD = Pattern.compile(
            "\\d{1,2}\\s*(?:январ|феврал|март|апрел|ма[йя]|июн|июл|август|сентябр|октябр|ноябр|декабр)[а-я]*");
    private static final Pattern TIME = Pattern.compile("(?<!\\d)\\d{1,2}:\\d{2}(?::\\d{2})?(?!\\d)");
    // Телефоны
    private static final Pattern PHONE = Pattern.compile(
            "(?<!\\d)(?:\\+?7|8)?[\\s\\-(]*\\d{3}[\\s\\-)]*\\d{3}[\\s\\-]*\\d{2}[\\s\\-]*\\d{2}(?!\\d)");
    private static final Pattern LONG_DIGITS = Pattern.compile("(?<!\\d)\\d{10,}(?!\\d)");

    private static final Pattern STREET = Pattern.compile(
            "(?:ул\\.?\\s*|улица\\s+)?(горн|лесн|миндальн|морск|овражн)[а-я]*\\.?\\s*,?\\s*(?:д\\.?\\s*|дом\\s*|уч\\.?\\s*)?(?:№\\s*)?(" + NUM + ")");

    private static final Pattern PLOT_MARK = Pattern.compile(
            "(?<![а-я])(?:участок|участке|участка|уч|у-к|№|номер|дом|д|кв|квартира)\\s*\\.?\\s*(?:№\\s*)?(" + NUM + ")");

    private static final Pattern COLD = Pattern.compile(
            "(?<![а-я])(?:хвс|х\\.?в\\.?с?\\.?|холодн[а-я]*|хол\\.?)\\s*(?:вода)?\\s*[:\\-=]?\\s*(\\d+(?:[.,]\\d+)?)");
    private static final Pattern HOT = Pattern.compile(
            "(?<![а-я])(?:гвс|г\\.?в\\.?с?\\.?|горяч[а-я]*|гор\\.?)\\s*(?:вода)?\\s*[:\\-=]?\\s*(\\d+(?:[.,]\\d+)?)");

    private static final Pattern NUMBER = Pattern.compile("(?<![\\d.,а-яa-z])(\\d+(?:[.,]\\d+)?)(?![\\d]|[.,]\\d)");

    private static final Pattern KEYWORDS = Pattern.compile(
            "(?<![а-я])(?:показани[а-я]*|показ\\.?|счетчик[а-я]*|счётчик[а-я]*|вода|воды|воду|водомер|куб[а-я]*|м3|м³|передаю|показания)");

    private static final Set<String> UNIT_AFTER = new HashSet<>(Arrays.asList("куб", "м3", "м³", "кубов", "куба"));

    public static String normalize(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replace('ё', 'е').replace('\u00a0', ' ');
    }

    private static String blank(String src, int a, int b) {
        StringBuilder sb = new StringBuilder(src);
        for (int i = a; i < b; i++) sb.setCharAt(i, ' ');
        return sb.toString();
    }

    private static String blankAll(String src, Pattern p) {
        Matcher m = p.matcher(src);
        String out = src;
        while (m.find()) out = blank(out, m.start(), m.end());
        return out;
    }

    private static String cleanNum(String n) {
        return n.replaceAll("\\s+", "").toUpperCase(Locale.ROOT).replace(',', '.');
    }

    private static String cap(String s) {
        return s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
    }

    private static String streetFull(String stem) {
        switch (stem) {
            case "горн": return "Горная";
            case "лесн": return "Лесная";
            case "миндальн": return "Миндальная";
            case "морск": return "Морская";
            case "овражн": return "Овражная";
        }
        return cap(stem);
    }

    public static Result parse(String raw) {
        Result r = new Result();
        String t = normalize(raw);
        if (t.trim().isEmpty()) { r.reasons.add("Пустое сообщение"); return r; }

        // 1. Убрать даты, время, телефоны, чтобы их цифры не путались с показаниями.
        t = blankAll(t, DATE_FULL);
        t = blankAll(t, TIME);
        t = blankAll(t, PHONE);
        t = blankAll(t, LONG_DIGITS);
        t = blankAll(t, MONTH_WORD);

        // 2. Улица + дом.
        Matcher ms = STREET.matcher(t);
        boolean plotFound = false;
        if (ms.find()) {
            r.street = streetFull(ms.group(1));
            r.plotNumber = cleanNum(ms.group(2));
            r.plot = r.street + " " + r.plotNumber;
            t = blank(t, ms.start(), ms.end());
            plotFound = true;
            if (ms.find()) r.reasons.add("В SMS несколько адресов");
        }
        // 3. Участок/дом/№ с маркером.
        if (!plotFound) {
            Matcher mp = PLOT_MARK.matcher(t);
            if (mp.find()) {
                r.plotNumber = cleanNum(mp.group(1));
                r.plot = r.plotNumber;
                t = blank(t, mp.start(), mp.end());
                plotFound = true;
            }
        }

        // 4. ХВС / ГВС.
        Matcher mc = COLD.matcher(t);
        if (mc.find()) { r.cold = cleanNum(mc.group(1)); t = blank(t, mc.start(), mc.end()); }
        Matcher mh = HOT.matcher(t);
        if (mh.find()) { r.hot = cleanNum(mh.group(1)); t = blank(t, mh.start(), mh.end()); }

        // 5. Оставшиеся числа.
        List<int[]> spans = new ArrayList<>();
        List<String> nums = new ArrayList<>();
        Matcher mn = NUMBER.matcher(t);
        while (mn.find()) { nums.add(mn.group(1)); spans.add(new int[]{mn.start(1), mn.end(1)}); }

        boolean leadingPlot = false;
        if (!plotFound && !nums.isEmpty()) {
            // Ведущее число в начале SMS часто номер участка: «24 лесная 123» уже поймали улицей; «15 - 1234»
            String before = t.substring(0, spans.get(0)[0]).trim();
            boolean atStart = before.isEmpty() || before.matches("[\\-–—(]*");
            if (atStart && nums.size() >= 2 && !nums.get(0).matches(".*[.,].*")) {
                r.plotNumber = cleanNum(nums.get(0));
                r.plot = r.plotNumber;
                plotFound = true;
                leadingPlot = true;
                nums.remove(0); spans.remove(0);
            } else if (atStart && nums.size() == 1 && t.trim().matches("\\d{1,3}\\s?[а-я]?")) {
                // Только номер участка без показаний
                r.plotNumber = cleanNum(nums.get(0));
                r.plot = r.plotNumber;
                plotFound = true;
                nums.clear(); spans.clear();
            }
        }

        if (!r.cold.isEmpty() || !r.hot.isEmpty()) {
            r.value = !r.cold.isEmpty() ? r.cold : r.hot;
            if (!nums.isEmpty()) r.reasons.add("Кроме ХВС/ГВС есть лишние числа");
        } else if (nums.size() == 1) {
            r.value = cleanNum(nums.get(0));
        } else if (nums.size() > 1) {
            // Если одно из чисел с единицей «куб», берём его.
            int pick = -1;
            for (int i = 0; i < nums.size(); i++) {
                String after = t.substring(spans.get(i)[1]).trim();
                String w = after.split("[\\s.,]+")[0];
                if (UNIT_AFTER.contains(w) || w.startsWith("куб")) { pick = i; break; }
            }
            if (pick >= 0) {
                r.value = cleanNum(nums.get(pick));
                if (nums.size() > 2) r.reasons.add("Несколько чисел в SMS");
            } else {
                r.value = cleanNum(nums.get(nums.size() - 1));
                r.reasons.add("Несколько чисел, выбрано последнее: " + String.join(", ", nums));
            }
        }

        // 6. Оценка уверенности.
        boolean ok = true;
        if (!plotFound) { ok = false; r.reasons.add("Не найден участок"); }
        if (r.value.isEmpty()) { ok = false; r.reasons.add("Не найдено показание"); }
        if (!r.street.isEmpty() && plotFound) {
            // улица указана — хорошо
        } else if (plotFound && !leadingPlot) {
            // номер с маркером «уч./дом/№», но без улицы: в СНТ номер дома без улицы неоднозначен
            ok = false; r.reasons.add("Улица не указана, только номер " + r.plotNumber);
        } else if (leadingPlot) {
            ok = false; r.reasons.add("Улица не указана, только номер " + r.plotNumber);
        }
        for (String reason : r.reasons) {
            if (reason.startsWith("Несколько") || reason.startsWith("Кроме") || reason.startsWith("В SMS")) ok = false;
        }
        if (!r.value.isEmpty()) {
            try {
                double v = Double.parseDouble(r.value);
                if (v > 999999) { ok = false; r.reasons.add("Слишком большое показание"); }
            } catch (NumberFormatException e) { ok = false; }
        }
        r.status = ok ? STATUS_OK : STATUS_CHECK;
        return r;
    }

    /** Похоже ли SMS на передачу показаний (для необязательного фильтра по словам). */
    public static boolean looksLikeReading(String raw, String keywordFilter) {
        String t = normalize(raw);
        if (keywordFilter != null && !keywordFilter.trim().isEmpty()) {
            for (String k : keywordFilter.split("[,;\\n]")) {
                String kk = normalize(k).trim();
                if (!kk.isEmpty() && t.contains(kk)) return true;
            }
            return false;
        }
        Result r = parse(raw);
        if (!r.value.isEmpty() && (!r.plot.isEmpty() || KEYWORDS.matcher(t).find())) return true;
        return KEYWORDS.matcher(t).find() && Pattern.compile("\\d").matcher(t).find();
    }

    /** Нормализация телефона для сравнения: последние 10 цифр. */
    public static String phoneKey(String phone) {
        if (phone == null) return "";
        String d = phone.replaceAll("\\D", "");
        return d.length() > 10 ? d.substring(d.length() - 10) : d;
    }
}
