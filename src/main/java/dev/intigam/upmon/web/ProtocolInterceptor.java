package dev.intigam.upmon.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.intigam.upmon.automata.Symbol;
import dev.intigam.upmon.monitor.Decision;
import dev.intigam.upmon.monitor.ProtocolMonitor;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

/**
 * Yükleme servisinin önünde duran izleyici. Her HTTP isteğini alfabedeki bir sembole çevirir,
 * ilgili uploadId'nin otomatını bir adım ilerletir. Protokol dışı çağrı controller'a hiç ulaşmaz.
 */
@Component
public class ProtocolInterceptor implements HandlerInterceptor {

    public static final String DECISION_ATTRIBUTE = "upmon.decision";

    /** "HTTP metodu + eşleşen yol kalıbı" -> sembol. Kalıplar UploadController'dakilerle aynıdır. */
    private static final Map<String, Symbol> SYMBOLS = Map.of(
            "POST " + UploadController.BASE, Symbol.INIT,
            "PUT " + UploadController.BASE + UploadController.PART, Symbol.PART,
            "POST " + UploadController.BASE + UploadController.COMPLETE, Symbol.COMPLETE,
            "DELETE " + UploadController.BASE + UploadController.ABORT, Symbol.ABORT,
            "GET " + UploadController.BASE + UploadController.LIST, Symbol.LIST);

    private final ProtocolMonitor monitor;
    private final ObjectMapper mapper;

    public ProtocolInterceptor(ProtocolMonitor monitor, ObjectMapper mapper) {
        this.monitor = monitor;
        this.mapper = mapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (!(handler instanceof HandlerMethod)) {
            return true;
        }
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        Symbol symbol = SYMBOLS.get(request.getMethod() + " " + pattern);
        if (symbol == null) {
            return true;
        }

        @SuppressWarnings("unchecked")
        Map<String, String> pathVariables =
                (Map<String, String>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        String uploadId = pathVariables == null ? null : pathVariables.get("uploadId");

        Decision decision;
        switch (symbol) {
            case INIT -> {
                String newId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
                decision = monitor.init(newId, request.getParameter("fileName"));
            }
            case PART -> {
                Integer partNumber = parseInt(pathVariables.get("partNumber"));
                if (partNumber == null) {
                    return true; // controller 400 döner
                }
                decision = monitor.event(uploadId, symbol, partNumber, null);
            }
            case COMPLETE -> {
                Integer expectedParts = parseInt(request.getParameter("expectedParts"));
                if (expectedParts == null) {
                    writeJson(response, 400, Map.of("message",
                            "complete isteği parça sayısını bildirmeli: ?expectedParts=N"));
                    return false;
                }
                decision = monitor.event(uploadId, symbol, null, expectedParts);
            }
            default -> decision = monitor.event(uploadId, symbol, null, null);
        }

        if (!decision.accepted()) {
            writeJson(response, decision.httpStatus(), decision);
            return false;
        }
        request.setAttribute(DECISION_ATTRIBUTE, decision);
        return true;
    }

    private void writeJson(HttpServletResponse response, int status, Object body) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        mapper.writeValue(response.getWriter(), body);
    }

    private static Integer parseInt(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
