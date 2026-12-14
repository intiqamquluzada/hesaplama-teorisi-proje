package dev.intigam.upmon.monitor;

/** Üç değerli karar (Bauer, Leucker, Schallhart 2011): iz henüz bitmemişken de hüküm verilebilir. */
public enum Verdict {
    /** Oturum kabul durumunda kapandı. */
    VALID,
    /** Tuzak durumuna düştü; hiçbir devam bunu düzeltemez. */
    VIOLATION,
    /** İz, geçerli bir kelimenin ön eki; henüz belli değil. */
    INCONCLUSIVE
}
