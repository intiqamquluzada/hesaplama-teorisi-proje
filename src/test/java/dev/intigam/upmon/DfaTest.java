package dev.intigam.upmon;

import dev.intigam.upmon.automata.Dfa;
import dev.intigam.upmon.automata.Symbol;
import dev.intigam.upmon.automata.UploadProtocol;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DfaTest {

    private final Dfa dfa = UploadProtocol.dfa();

    private static List<Symbol> word(String text) {
        List<Symbol> symbols = new ArrayList<>();
        if (!text.isBlank()) {
            for (String token : text.trim().split("\\s+")) {
                symbols.add(Symbol.parse(token));
            }
        }
        return symbols;
    }

    @Test
    void acceptsValidTraces() {
        assertTrue(dfa.accepts(word("init abort")));
        assertTrue(dfa.accepts(word("init part complete")));
        assertTrue(dfa.accepts(word("init list part list part complete")));
        assertTrue(dfa.accepts(word("init part part abort")));
    }

    @Test
    void rejectsProtocolViolationsAndUnfinishedTraces() {
        assertFalse(dfa.accepts(word("")));
        assertFalse(dfa.accepts(word("init part")), "yarım kalan yükleme kelime değildir, yalnızca ön ektir");
        assertFalse(dfa.accepts(word("part")));
        assertFalse(dfa.accepts(word("init complete")));
        assertFalse(dfa.accepts(word("init abort part")));
        assertFalse(dfa.accepts(word("init part complete list")));
    }

    @Test
    void minimizationMergesTheTwoClosedStates() {
        Dfa minimal = dfa.minimize();
        assertEquals(6, dfa.size());
        assertEquals(5, minimal.size());
        assertTrue(minimal.states().contains("COMPLETED+ABORTED"));
    }

    @Test
    void minimalDfaRecognisesTheSameLanguage() {
        Dfa minimal = dfa.minimize();
        Symbol[] alphabet = Symbol.values();
        for (int length = 0; length <= 6; length++) {
            int total = (int) Math.pow(alphabet.length, length);
            for (int code = 0; code < total; code++) {
                List<Symbol> word = new ArrayList<>();
                int rest = code;
                for (int i = 0; i < length; i++) {
                    word.add(alphabet[rest % alphabet.length]);
                    rest /= alphabet.length;
                }
                assertEquals(dfa.accepts(word), minimal.accepts(word), word.toString());
            }
        }
    }
}
