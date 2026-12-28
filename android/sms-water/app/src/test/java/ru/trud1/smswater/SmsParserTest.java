package ru.trud1.smswater;

import static org.junit.Assert.*;
import org.junit.Test;

public class SmsParserTest {
    private SmsParser.Result p(String s) { return SmsParser.parse(s); }

    @Test public void t01_streetAndReading() {
        SmsParser.Result r = p("Лесная 7 показания 123");
        assertEquals("Лесная 7", r.plot); assertEquals("123", r.value); assertEquals(SmsParser.STATUS_OK, r.status);
    }
    @Test public void t02_uchastokDecimalComma() {
        SmsParser.Result r = p("уч 15 вода 456,7");
        assertEquals("15", r.plot); assertEquals("456.7", r.value);
        assertEquals(SmsParser.STATUS_CHECK, r.status); // без улицы
    }
    @Test public void t03_streetAbbrevDecimalDot() {
        SmsParser.Result r = p("ул. Лесная, 24А счетчик 100.5");
        assertEquals("Лесная 24А", r.plot); assertEquals("100.5", r.value); assertTrue(r.recognized());
    }
    @Test public void t04_dateIgnored() {
        SmsParser.Result r = p("28.12.2026 Морская 11 345");
        assertEquals("Морская 11", r.plot); assertEquals("345", r.value); assertTrue(r.recognized());
    }
    @Test public void t05_coldHot() {
        SmsParser.Result r = p("Морская 6 ХВС 120 ГВС 80");
        assertEquals("Морская 6", r.plot); assertEquals("120", r.cold); assertEquals("80", r.hot); assertEquals("120", r.value); assertTrue(r.recognized());
    }
    @Test public void t06_coldHotWords() {
        SmsParser.Result r = p("миндальная 17в холодная 12,3 горячая 4,5");
        assertEquals("Миндальная 17В", r.plot); assertEquals("12.3", r.cold); assertEquals("4.5", r.hot); assertTrue(r.recognized());
    }
    @Test public void t07_numberSign() {
        SmsParser.Result r = p("№23 890");
        assertEquals("23", r.plot); assertEquals("890", r.value); assertFalse(r.recognized());
    }
    @Test public void t08_phoneInTextIgnored() {
        SmsParser.Result r = p("Овражная 4 показания 1567, мой тел +7 978 123-45-67");
        assertEquals("Овражная 4", r.plot); assertEquals("1567", r.value); assertTrue(r.recognized());
    }
    @Test public void t09_phonePlainIgnored() {
        SmsParser.Result r = p("Горная 2 вода 88 89781234567");
        assertEquals("Горная 2", r.plot); assertEquals("88", r.value); assertTrue(r.recognized());
    }
    @Test public void t10_noPlot() {
        SmsParser.Result r = p("передаю показания воды 200");
        assertEquals("", r.plot); assertEquals("200", r.value); assertFalse(r.recognized());
    }
    @Test public void t11_leadingPlotNumber() {
        SmsParser.Result r = p("15 - 1234");
        assertEquals("15", r.plot); assertEquals("1234", r.value); assertFalse(r.recognized());
    }
    @Test public void t12_dom() {
        SmsParser.Result r = p("Лесная дом 10 счетчик 55");
        assertEquals("Лесная 10", r.plot); assertEquals("55", r.value); assertTrue(r.recognized());
    }
    @Test public void t13_cubes() {
        SmsParser.Result r = p("Морская 30А - 15 кубов");
        assertEquals("Морская 30А", r.plot); assertEquals("15", r.value); assertTrue(r.recognized());
    }
    @Test public void t14_yoAndCase() {
        SmsParser.Result r = p("ЛЕСНАЯ 43А, СЧЁТЧИК 00789");
        assertEquals("Лесная 43А", r.plot); assertEquals("789", r.value); assertTrue(r.recognized());
    }
    @Test public void t15_greetingAndName() {
        SmsParser.Result r = p("Здравствуйте! Лесная 24, показания счётчика воды 3456. Иванова");
        assertEquals("Лесная 24", r.plot); assertEquals("3456", r.value); assertTrue(r.recognized());
    }
    @Test public void t16_dateShortWithYearWords() {
        SmsParser.Result r = p("Показания на 28 декабря: Миндальная 20 = 512,4");
        assertEquals("Миндальная 20", r.plot); assertEquals("512.4", r.value); assertTrue(r.recognized());
    }
    @Test public void t17_timeIgnored() {
        SmsParser.Result r = p("Морская 15 в 18:30 показания 77");
        assertEquals("Морская 15", r.plot); assertEquals("77", r.value); assertTrue(r.recognized());
    }
    @Test public void t18_onlyNumber() {
        SmsParser.Result r = p("1234");
        assertEquals("1234", r.value); assertEquals("", r.plot); assertFalse(r.recognized());
    }
    @Test public void t19_streetNoSpace() {
        SmsParser.Result r = p("лесная7 321");
        assertEquals("Лесная 7", r.plot); assertEquals("321", r.value); assertTrue(r.recognized());
    }
    @Test public void t20_ambiguousNumbers() {
        SmsParser.Result r = p("Лесная 9 было 100 стало 120");
        assertEquals("Лесная 9", r.plot); assertEquals("120", r.value); assertTrue(r.recognized());
    }
    @Test public void t21_noReading() {
        SmsParser.Result r = p("Лесная 9 добрый день");
        assertEquals("Лесная 9", r.plot); assertEquals("", r.value); assertFalse(r.recognized());
    }
    @Test public void t22_kv() {
        SmsParser.Result r = p("кв 5 показание 10");
        assertEquals("5", r.plot); assertEquals("10", r.value);
    }
    @Test public void t23_isoDate() {
        SmsParser.Result r = p("2026-12-28 Овражная 2 64");
        assertEquals("Овражная 2", r.plot); assertEquals("64", r.value); assertTrue(r.recognized());
    }
    @Test public void t24_streetGenitive() {
        SmsParser.Result r = p("с лесной 33 показания 901");
        assertEquals("Лесная 33", r.plot); assertEquals("901", r.value); assertTrue(r.recognized());
    }
    @Test public void t25_empty() {
        SmsParser.Result r = p("");
        assertFalse(r.recognized());
    }
    @Test public void t26_looksLike() {
        assertTrue(SmsParser.looksLikeReading("Лесная 7 показания 123", ""));
        assertFalse(SmsParser.looksLikeReading("Привет, как дела?", ""));
        assertFalse(SmsParser.looksLikeReading("Код подтверждения 4567", "вода,показания"));
        assertTrue(SmsParser.looksLikeReading("вода 55", "вода,показания"));
    }
    @Test public void t27_decimalNotEatenAsDate() {
        SmsParser.Result r = p("Лесная 7 12.5");
        assertEquals("Лесная 7", r.plot); assertEquals("12.5", r.value); assertTrue(r.recognized());
    }
    @Test public void t28_phoneKey() {
        assertEquals("9781234567", SmsParser.phoneKey("+7 (978) 123-45-67"));
        assertEquals("9781234567", SmsParser.phoneKey("89781234567"));
    }

    // ---- Реальные SMS жителей со скриншота Ника ----
    @Test public void real01_lesnayaCommaNoConsumption() {
        SmsParser.Result r = p("Добрый вечер, Лесная, 23, потребления воды не было");
        assertEquals("Лесная 23", r.plot); assertEquals("0", r.value); assertTrue(r.recognized());
    }
    @Test public void real01b_noConsumptionVariants() {
        for (String s : new String[]{"Морская 5 расхода не было", "Морская 5 без потребления", "Морская 5 расход 0", "Морская 5 не пользовались"}) {
            SmsParser.Result r = p(s);
            assertEquals(s, "Морская 5", r.plot); assertEquals(s, "0", r.value); assertTrue(s, r.recognized());
        }
    }
    @Test public void real02_ulMorskayaCommaDot() {
        SmsParser.Result r = p("Гончарова ул.Морская, 16.Показание воды за ноябрь 123");
        assertEquals("Морская 16", r.plot); assertEquals("123", r.value); assertTrue(r.recognized());
    }
    @Test public void real03_dorozhnayaAndDate() {
        SmsParser.Result r = p("Показания водомера на 3.12.2026 г. ул. Дорожная, 5 120");
        assertEquals("Дорожная 5", r.plot); assertEquals("120", r.value); assertTrue(r.recognized());
    }
    @Test public void real03b_genericStreet() {
        SmsParser.Result r = p("Показания ул. Садовая, 8: 77");
        assertEquals("Садовая 8", r.plot); assertEquals("77", r.value); assertTrue(r.recognized());
    }
    @Test public void real04_noAddress() {
        SmsParser.Result r = p("Здравствуйте показания воды 86");
        assertEquals("", r.plot); assertEquals("86", r.value); assertEquals(SmsParser.STATUS_CHECK, r.status);
    }
    @Test public void real05_leadingZeros() {
        SmsParser.Result r = p("Морская 37 показание водомерка 00061");
        assertEquals("Морская 37", r.plot); assertEquals("61", r.value); assertTrue(r.recognized());
    }
    @Test public void real06_prevAndCurrent() {
        SmsParser.Result r = p("Лесная 59.вода за ноябрь.пред.241 тек.249");
        assertEquals("Лесная 59", r.plot); assertEquals("249", r.value); assertTrue(r.recognized());
    }
    @Test public void real07_letterOZeroAndOld() {
        SmsParser.Result r = p("Шубин в. А Лесная 4а вода за ноябрь оо730 старые д 700");
        assertEquals("Лесная 4А", r.plot); assertEquals("730", r.value); assertTrue(r.recognized());
    }
    @Test public void real07b_oldBeforeCurrent() {
        SmsParser.Result r = p("Морская 10 старые 100 новые 120");
        assertEquals("120", r.value);
    }

    // ---- v1.3: строгий фильтр «только про воду» ----
    @Test public void filter_rejectsPersonalSms() {
        String[] bad = {
            "Заказ № 45, сумма 1200",
            "Дом 5, жду тебя в 18",
            "Квартира 12, код домофона 345",
            "15 - 20 минут и я буду",
            "Сбербанк: перевод 5000 р. Баланс 12400",
            "Код подтверждения 482910. Никому не сообщайте.",
            "Озон: заказ № 123 доставлен в пункт выдачи ул. Центральная 15",
            "Привет, как дела? Купи хлеба 2 батона",
            "ул. Пушкина 10, доставка в 14",
            "Квартира 12, код 345",
            "Дом 5, жду в 18",
        };
        for (String s : bad) assertFalse(s, SmsParser.looksLikeReading(s, ""));
    }
    @Test public void filter_acceptsRealResidentSms() {
        String[] good = {
            "Добрый вечер, Лесная, 23, потребления воды не было",
            "Гончарова ул.Морская, 16.Показание воды за ноябрь 120",
            "Показания водомера на 3.12.2026 г. ул. Дорожная, 5 123",
            "Здравствуйте показания воды 86",
            "Морская 37 показание водомерка 00061",
            "Лесная 59.вода за ноябрь.пред.241 тек.249",
            "Шубин в. А Лесная 4а вода за ноябрь оо730 старые д 700",
            "Морская 37 61",
        };
        for (String s : good) assertTrue(s, SmsParser.looksLikeReading(s, ""));
    }
    @Test public void filter_customKeywordsOnlyNarrow() {
        assertFalse(SmsParser.looksLikeReading("Заказ № 45, сумма 1200", "заказ"));
        assertTrue(SmsParser.looksLikeReading("Лесная 7 показания 123", "показания"));
        assertFalse(SmsParser.looksLikeReading("Лесная 7 показания 123", "оплата"));
    }
}
