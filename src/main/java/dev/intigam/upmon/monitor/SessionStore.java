package dev.intigam.upmon.monitor;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/** uploadId -> otomat örneği. Bellek içi ve Redis olmak üzere iki gerçekleştirimi var. */
public interface SessionStore {

    void create(UploadSession session);

    Optional<UploadSession> find(String uploadId);

    List<UploadSession> findAll();

    /**
     * Oturumu atomik olarak günceller. Aynı uploadId'ye eş zamanlı gelen iki istek aynı durumdan
     * iki ayrı geçiş yapamaz. Fonksiyon birden fazla kez çağrılabilir, yan etkisiz olmalıdır.
     */
    Optional<UploadSession> update(String uploadId, UnaryOperator<UploadSession> change);

    void delete(String uploadId);

    void clear();

    /** "memory" ya da "redis"; arayüzde gösterilir. */
    String kind();
}
