package dev.intigam.upmon.automata;

/**
 * Parçalı yükleme protokolünün sıralama kurallarını tanıyan DFA.
 *
 * <pre>
 *   L = init list* ( abort | part (part | list)* (complete | abort) )
 * </pre>
 *
 * Kurallar: init ile başla; parça olmadan complete yapma; complete/abort sonrası hiçbir şey kabul etme.
 * "complete'te bildirilen parça sayısı = yüklenen parça sayısı" kuralı bu otomatta YOKTUR: düzgün
 * (regular) değildir ve {@code ProtocolMonitor} içinde bir sayaçla kontrol edilir.
 */
public final class UploadProtocol {

    public static final String START = "START";
    public static final String OPEN = "OPEN";
    public static final String UPLOADING = "UPLOADING";
    public static final String COMPLETED = "COMPLETED";
    public static final String ABORTED = "ABORTED";
    public static final String TRAP = "TRAP";

    public static final String REGEX = "init list* ( abort | part (part | list)* (complete | abort) )";

    private UploadProtocol() {
    }

    public static Dfa dfa() {
        return Dfa.builder()
                .states(START, OPEN, UPLOADING, COMPLETED, ABORTED, TRAP)
                .start(START)
                .accept(COMPLETED, ABORTED)
                .on(START, Symbol.INIT, OPEN)
                .on(OPEN, Symbol.LIST, OPEN)
                .on(OPEN, Symbol.PART, UPLOADING)
                .on(OPEN, Symbol.ABORT, ABORTED)
                .on(UPLOADING, Symbol.PART, UPLOADING)
                .on(UPLOADING, Symbol.LIST, UPLOADING)
                .on(UPLOADING, Symbol.COMPLETE, COMPLETED)
                .on(UPLOADING, Symbol.ABORT, ABORTED)
                .otherwise(TRAP)
                .build();
    }
}
