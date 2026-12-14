package dev.intigam.upmon.monitor;

/** İzleyicinin tek bir olay için verdiği karar. Reddedilen isteklerde HTTP yanıt gövdesi olarak da döner. */
public record Decision(
        boolean accepted,
        int httpStatus,
        String uploadId,
        String symbol,
        String from,
        String to,
        Verdict verdict,
        String rule,
        String message,
        UploadSession session) {

    /** Kural, otomatın geçiş fonksiyonundan geliyor (düzgün dil). */
    public static final String RULE_DFA = "DFA";
    /** Kural sayma gerektiriyor; otomatın yanındaki sayaçla kontrol ediliyor. */
    public static final String RULE_COUNTER = "COUNTER";
}
