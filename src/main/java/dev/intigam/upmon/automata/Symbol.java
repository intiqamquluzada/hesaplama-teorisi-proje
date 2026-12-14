package dev.intigam.upmon.automata;

import java.util.Locale;

/** Alfabe: Σ = {init, part, complete, abort, list}. Her HTTP isteği bir sembole karşılık gelir. */
public enum Symbol {
    INIT, PART, COMPLETE, ABORT, LIST;

    /** Küçük harfli gösterim. Locale.ROOT şart: Türkçe yerelde "INIT" -> "ınıt" olurdu. */
    public String token() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Symbol parse(String token) {
        return valueOf(token.trim().toUpperCase(Locale.ROOT));
    }
}
