package cn.beiming.export;

import cn.beiming.core.AuthSessionResolver;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** 个人数据导出入口，挂在 /api/v1/me 下，与账号中心共用会话。 */
@RestController
@RequestMapping("/api/v1/me")
public class UserDataExportController {

    private final AuthSessionResolver resolver;
    private final UserDataExportService service;

    public UserDataExportController(AuthSessionResolver resolver, UserDataExportService service) {
        this.resolver = resolver;
        this.service = service;
    }

    @GetMapping("/data-export")
    public ResponseEntity<Map<String, Object>> export(@RequestHeader(value = "Authorization", required = false) String authorization) {
        AuthSessionResolver.ResolvedSession session = resolver.resolve(authorization);
        if (session == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(envelope(41001, "unauthenticated", null));
        }
        return ResponseEntity.ok(envelope(0, "ok", service.export(session.userId())));
    }

    private Map<String, Object> envelope(int code, String message, Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        body.put("data", data);
        return body;
    }
}
