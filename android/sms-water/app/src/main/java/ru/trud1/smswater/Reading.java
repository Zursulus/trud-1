package ru.trud1.smswater;

public class Reading {
    public long id;
    public String sender = "";
    public long smsTime;
    public String rawText = "";
    public String plot = "";
    public String value = "";
    public String cold = "";
    public String hot = "";
    public String parseStatus = SmsParser.STATUS_CHECK;
    public String reasons = "";
    public String syncStatus = SYNC_PENDING;
    public String syncMessage = "";
    public boolean edited;

    public static final String SYNC_PENDING = "pending";
    public static final String SYNC_SENT = "sent";
    public static final String SYNC_ERROR = "error";

    public String syncLabel() {
        if (SYNC_SENT.equals(syncStatus)) return "Отправлено";
        if (SYNC_ERROR.equals(syncStatus)) return "Ошибка";
        return "Ожидает";
    }
    public String parseLabel() { return SmsParser.STATUS_OK.equals(parseStatus) ? "Распознано" : "Проверить"; }
}
