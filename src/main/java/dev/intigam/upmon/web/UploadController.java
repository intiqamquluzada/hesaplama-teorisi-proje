package dev.intigam.upmon.web;

import dev.intigam.upmon.monitor.Decision;
import dev.intigam.upmon.monitor.ProtocolMonitor;
import dev.intigam.upmon.monitor.UploadSession;
import dev.intigam.upmon.storage.PartStorage;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parçalı yükleme API'si (S3 multipart upload'ın sadeleştirilmiş hali).
 * Buraya ulaşan her istek ProtocolInterceptor'dan geçmiştir; yani sıra olarak geçerlidir.
 */
@RestController
@RequestMapping(UploadController.BASE)
public class UploadController {

    public static final String BASE = "/uploads";
    public static final String PART = "/{uploadId}/parts/{partNumber}";
    public static final String COMPLETE = "/{uploadId}/complete";
    public static final String ABORT = "/{uploadId}";
    public static final String LIST = "/{uploadId}/parts";

    private final PartStorage storage;
    private final ProtocolMonitor monitor;

    public UploadController(PartStorage storage, ProtocolMonitor monitor) {
        this.storage = storage;
        this.monitor = monitor;
    }

    /** init: POST /uploads?fileName=video.mp4 */
    @PostMapping
    public ResponseEntity<Decision> init(@RequestAttribute(ProtocolInterceptor.DECISION_ATTRIBUTE) Decision decision) {
        return ResponseEntity.status(HttpStatus.CREATED).body(decision);
    }

    /** part: PUT /uploads/{uploadId}/parts/{n}, gövde ham bayt */
    @PutMapping(PART)
    public Map<String, Object> part(@PathVariable("uploadId") String uploadId, @PathVariable("partNumber") int partNumber,
                                    HttpServletRequest request) throws IOException {
        long size = storage.savePart(uploadId, partNumber, request.getInputStream());
        UploadSession session = monitor.recordPartSize(uploadId, partNumber, size).orElse(null);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("uploadId", uploadId);
        body.put("partNumber", partNumber);
        body.put("size", size);
        body.put("session", session);
        return body;
    }

    /** complete: POST /uploads/{uploadId}/complete?expectedParts=N */
    @PostMapping(COMPLETE)
    public Map<String, Object> complete(@PathVariable("uploadId") String uploadId,
                                        @RequestAttribute(ProtocolInterceptor.DECISION_ATTRIBUTE) Decision decision)
            throws IOException {
        UploadSession session = decision.session();
        Path file = storage.assemble(uploadId, session.fileName(), session.parts().keySet());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("uploadId", uploadId);
        body.put("size", Files.size(file));
        body.put("location", file.toString());
        body.put("session", session);
        return body;
    }

    /** abort: DELETE /uploads/{uploadId} */
    @DeleteMapping(ABORT)
    public Decision abort(@PathVariable("uploadId") String uploadId,
                          @RequestAttribute(ProtocolInterceptor.DECISION_ATTRIBUTE) Decision decision) {
        storage.deleteParts(uploadId);
        return decision;
    }

    /** list: GET /uploads/{uploadId}/parts */
    @GetMapping(LIST)
    public Map<String, Object> list(@PathVariable("uploadId") String uploadId,
                                    @RequestAttribute(ProtocolInterceptor.DECISION_ATTRIBUTE) Decision decision) {
        List<Map<String, Object>> parts = new ArrayList<>();
        decision.session().parts().forEach((number, size) -> {
            Map<String, Object> part = new LinkedHashMap<>();
            part.put("partNumber", number);
            part.put("size", size);
            parts.add(part);
        });
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("uploadId", uploadId);
        body.put("parts", parts);
        return body;
    }
}
