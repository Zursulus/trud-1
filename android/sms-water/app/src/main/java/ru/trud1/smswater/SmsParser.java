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
    public static final String[] STREETS = {"Горная", "Лесная", "Миндальная", "Морская", "Овражная", "Дорожная"};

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
            "(?:ул\\.?\\s*|улица\\s+)?(горн|лесн|миндальн|морск|овражн|дорожн)[а-я]*\\.?\\s*,?\\s*(?:д\\.?\\s*|дом\\s*|уч\\.?\\s*)?(?:№\\s*)?(" + NUM + ")");

    // Любая другая улица, если перед ней стоит «ул.» / «улица».
    private static final Pattern GENERIC_STREET = Pattern.compile(
            "(?:ул\\.?\\s*|улица\\s+)([а-я][а-я\\-]{2,})\\.?\\s*,?\\s*(?:д\\.?\\s*|дом\\s*|уч\\.?\\s*)?(?:№\\s*)?(" + NUM + ")");
    // Буква «о»/«o» вместо нуля перед цифрами: «оо730» -> «00730».
    private static final Pattern LETTER_O_ZERO = Pattern.compile("(?<![а-яa-z\\d])[оo]+(?=\\d)");
    private static final Pattern NO_CONSUMPTION = Pattern.compile(
            "потреблени[а-я]*\\s+(?:воды\\s+)?не\\s+было|расход[а-я]*\\s+не\\s+было|без\\s+(?:потребления|расхода)|расход[а-я]*\\s*[:\\-=]?\\s*0(?![\\d.,])|не\\s+пользовались|не\\s+пользовался|не\\s+пользовалась|воды\\s+не\\s+было|не\\s+было\\s+(?:потребления|расхода)");
    private static final Pattern PREV_LABEL = Pattern.compile("(?<![а-я])(?:пред|предыдущ[а-я]*|стар[а-я]*|было|прошл[а-я]*|ранее)\\.?");
    private static final Pattern CUR_LABEL = Pattern.compile("(?<![а-я])(?:тек|текущ[а-я]*|нов[а-я]*|стало|сейчас)\\.?");
    private static final Pattern PLOT_MARK = Pattern.compile(
            "(?<![а-я])(?:участок|участке|участка|уч|у-к|№|номер|дом|д|кв|квартира)\\s*\\.?\\s*(?:№\\s*)?(" + NUM + ")");

    private static final Pattern COLD = Pattern.compile(
            "(?<![а-я])(?:хвс|х\\.?в\\.?с?\\.?|холодн[а-я]*|хол\\.?)\\s*(?:вода)?\\s*[:\\-=]?\\s*(\\d+(?:[.,]\\d+)?)");
    private static final Pattern HOT = Pattern.compile(
            "(?<![а-я])(?:гвс|г\\.?в\\.?с?\\.?|горяч[а-я]*|гор\\.?)\\s*(?:вода)?\\s*[:\\-=]?\\s*(\\d+(?:[.,]\\d+)?)");

    // Число может идти сразу после точки («пред.241», «тек.249»), но не после цифры.
    private static final Pattern NUMBER = Pattern.compile("(?<![\\d,а-яa-z])(?<![\\d]\\.)(\\d+(?:[.,]\\d+)?)(?![\\d]|[.,]\\d)");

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
        String v = n.replaceAll("\\s+", "").toUpperCase(Locale.ROOT).replace(',', '.');
        // «00061» -> «61», «00730» -> «730», «0» остаётся «0».
        if (v.matches("0\\d+(?:\\.\\d+)?")) {
            v = v.replaceFirst("^0+(?=\\d)", "");
        }
        return v;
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
            case "дорожн": return "Дорожная";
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
        // «оо730» — буквы «о» вместо нулей.
        {
            Matcher mo = LETTER_O_ZERO.matcher(t);
            StringBuffer sb = new StringBuffer();
            while (mo.find()) {
                StringBuilder z = new StringBuilder();
                for (int i = 0; i < mo.group().length(); i++) z.append('0');
                mo.appendReplacement(sb, z.toString());
            }
            mo.appendTail(sb);
            t = sb.toString();
        }
        boolean noConsumption = NO_CONSUMPTION.matcher(t).find();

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
        if (!plotFound) {
            Matcher mg = GENERIC_STREET.matcher(t);
            if (mg.find()) {
                r.street = cap(mg.group(1));
                r.plotNumber = cleanNum(mg.group(2));
                r.plot = r.street + " " + r.plotNumber;
                t = blank(t, mg.start(), mg.end());
                plotFound = true;
            }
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
        } else if (nums.size() > 1 && pickByLabel(t, spans, nums, r)) {
            // Текущее показание выбрано по подписи «тек.» / «пред.» / «старые».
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

        if (r.value.isEmpty() && r.cold.isEmpty() && r.hot.isEmpty() && noConsumption) {
            r.value = "0";
            r.reasons.add("Без расхода: потребления не было, записан 0");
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

    /** Подпись прямо перед числом: -1 предыдущее, +1 текущее, 0 нет подписи. */
    private static int labelBefore(String t, int start) {
        int a = Math.max(0, start - 14);
        String before = t.substring(a, start);
        int prev = -1, cur = -1;
        Matcher m = PREV_LABEL.matcher(before);
        while (m.find()) prev = m.end();
        m = CUR_LABEL.matcher(before);
        while (m.find()) cur = m.end();
        if (prev < 0 && cur < 0) return 0;
        int last = Math.max(prev, cur);
        if (!before.substring(last).matches("[\\s.:\\-=№]*(?:[а-я]{1,12}[\\s.:\\-=№]*)?")) return 0;
        return cur > prev ? 1 : -1;
    }

    private static boolean pickByLabel(String t, List<int[]> spans, List<String> nums, Result r) {
        int cur = -1, unlabeled = -1, prevCount = 0, unlabeledCount = 0;
        for (int i = 0; i < nums.size(); i++) {
            int lab = labelBefore(t, spans.get(i)[0]);
            if (lab > 0 && cur < 0) cur = i;
            else if (lab < 0) prevCount++;
            else { unlabeledCount++; unlabeled = i; }
        }
        if (cur >= 0) {
            r.value = cleanNum(nums.get(cur));
            r.reasons.add("Взято текущее показание " + r.value);
            return true;
        }
        if (prevCount > 0 && unlabeledCount == 1) {
            r.value = cleanNum(nums.get(unlabeled));
            r.reasons.add("Старое показание пропущено, взято " + r.value);
            return true;
        }
        return false;
    }

    /** Слова, по которым SMS похожа на передачу показаний воды. */
    private static final Pattern WATER_KEYWORDS = Pattern.compile(
            "(?<![а-я])(?:вод[ауыео]|водомер[а-я]*|показани[а-я]*|показ\\.?|счетчик[а-я]*|хвс|гвс|куб[а-я]*|м3|м³|потреблени[а-я]*|расход[а-я]*)");
    /** Явные слова про воду/счётчик: такое SMS берём, даже если рядом есть «код» или «оплата». */
    private static final Pattern STRONG_WATER = Pattern.compile(
            "(?<![а-я])(?:водомер[а-я]*|показани[а-я]*|хвс|гвс|воды|вода|воду|счетчик[а-я]*)");
    /** Личные, банковские, доставочные SMS и коды — не про воду. */
    private static final Pattern NON_WATER_NOISE = Pattern.compile(
            "код\\s*(?:подтверждения|доступа|авторизации|для\\s+входа|из\\s+смс)?\\s*[:\\-]?\\s*\\d|код\\s*(?:подтверждения|доступа|авторизации|для\\s+входа)|пароль|списан[а-я]*|зачислен[а-я]*|баланс|перевод|карт[аыуе]\\s*\\*?\\d|оплат[аыуе]|покупк[аи]|\\bчек\\b|\\bзаказ\\b|доставк[аи]|посылк[аи]|домофон|госуслуг|сбер|тинькофф|т-банк|\\bвтб\\b|альфа-?банк|ozon|озон|wildberries|вайлдберриз|яндекс|такси");
    private static final Pattern TRUD_STREET = Pattern.compile(
            "(?<![а-я])(?:ул\\.?\\s*|улица\\s+)?(?:горн|лесн|миндальн|морск|овражн|дорожн)[а-я]*\\.?\\s*,?\\s*(?:д\\.?\\s*|дом\\s*)?(?:№\\s*)?\\d{1,3}");

    /**
     * Строгий фильтр «только про воду»: личные SMS, банки, коды и доставки в базу не попадают.
     * Свой список слов из настроек может только сузить отбор, но не отключить фильтр.
     */
    public static boolean looksLikeReading(String raw, String keywordFilter) {
        String t = normalize(raw);
        if (t.trim().isEmpty()) return false;
        boolean strong = STRONG_WATER.matcher(t).find();
        boolean noise = NON_WATER_NOISE.matcher(t).find();
        if (noise && !strong) return false;

        Result r = parse(raw);
        boolean hasValue = !r.value.isEmpty() || !r.cold.isEmpty() || !r.hot.isEmpty();
        boolean noConsumption = NO_CONSUMPTION.matcher(t).find();
        boolean digit = Pattern.compile("\\d").matcher(t).find();

        boolean a = WATER_KEYWORDS.matcher(t).find() && (hasValue || digit || noConsumption);
        boolean b = TRUD_STREET.matcher(t).find() && !r.street.isEmpty() && (hasValue || noConsumption);
        if (!(a || b)) return false;

        if (keywordFilter != null && !keywordFilter.trim().isEmpty()) {
            for (String k : keywordFilter.split("[,;\\n]")) {
                String kk = normalize(k).trim();
                if (!kk.isEmpty() && t.contains(kk)) return true;
            }
            return false;
        }
        return true;
    }

    /** Нормализация телефона для сравнения: последние 10 цифр. */
    public static String phoneKey(String phone) {
        if (phone == null) return "";
        String d = phone.replaceAll("\\D", "");
        return d.length() > 10 ? d.substring(d.length() - 10) : d;
    }
}
