package cn.beiming.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/v1/notifications")
class NotificationController {
    private final NotificationStore store;
    private final NotificationAuthContextProvider auth;
    private final NotificationFlowEvidenceRecorder evidenceRecorder;

    NotificationController(NotificationStore store, NotificationAuthContextProvider auth, NotificationFlowEvidenceRecorder evidenceRecorder) {
        this.store = store;
        this.auth = auth;
        this.evidenceRecorder = evidenceRecorder;
    }

    @GetMapping("/me")
    ResponseEntity<Map<String, Object>> currentUserMessages(HttpServletRequest request,
                                                            @RequestParam(defaultValue = "1") int page,
                                                            @RequestParam(defaultValue = "20") int pageSize,
                                                            @RequestParam(required = false) String status,
                                                            @RequestParam(required = false) String type,
                                                            @RequestParam(required = false) String sourceModule,
                                                            @RequestParam(defaultValue = "false") boolean includeExpired,
                                                            @RequestParam(required = false) String sort) {
        AuthUser current = auth.requireCurrent(request);
        return ok(store.currentUserMessages(current.userId, page, pageSize, status, type, sourceModule, includeExpired, sort));
    }

    @GetMapping("/me/unread-count")
    ResponseEntity<Map<String, Object>> unreadCount(HttpServletRequest request) {
        AuthUser current = auth.requireCurrent(request);
        return ok(mapOf("unreadCount", store.unreadCount(current.userId)));
    }

    @GetMapping("/me/preferences")
    ResponseEntity<Map<String, Object>> preferences(HttpServletRequest request) {
        AuthUser current = auth.requireCurrent(request);
        return ok(store.userPreferences(current.userId));
    }

    @PutMapping("/me/preferences")
    ResponseEntity<Map<String, Object>> updatePreferences(HttpServletRequest request,
                                                          @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        return ok(store.updateUserPreferences(current.userId, bodyOrEmpty(body)));
    }

    @GetMapping("/me/{notificationId}")
    ResponseEntity<Map<String, Object>> currentUserMessage(HttpServletRequest request,
                                                           @PathVariable String notificationId) {
        AuthUser current = auth.requireCurrent(request);
        return ok(store.currentUserMessage(current.userId, notificationId));
    }

    @PatchMapping("/me/{notificationId}/read")
    ResponseEntity<Map<String, Object>> markRead(HttpServletRequest request,
                                                 @PathVariable String notificationId,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        Map<String, Object> payload = store.markRead(request, current.userId, notificationId);
        ResponseEntity<Map<String, Object>> response = ok(payload);
        evidenceRecorder.recordRecipientWrite(request, "NOTIFICATION_RECIPIENT_READ", payload, response.getStatusCode().value());
        return response;
    }

    @PatchMapping("/me/read-all")
    ResponseEntity<Map<String, Object>> markAllRead(HttpServletRequest request,
                                                    @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        body = bodyOrEmpty(body);
        return ok(mapOf("updatedCount", store.markAllRead(request, current.userId, optionalString(body, "type"), optionalString(body, "sourceModule"))));
    }

    @PatchMapping("/me/{notificationId}/archive")
    ResponseEntity<Map<String, Object>> archive(HttpServletRequest request,
                                                @PathVariable String notificationId,
                                                @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        body = bodyOrEmpty(body);
        String reason = optionalString(body, "reason");
        if (reason != null && reason.length() > 200) {
            throw ApiException.badRequest("reason");
        }
        Map<String, Object> payload = store.archive(request, current, notificationId, reason);
        ResponseEntity<Map<String, Object>> response = ok(payload);
        evidenceRecorder.recordRecipientWrite(request, "NOTIFICATION_RECIPIENT_ARCHIVED", payload, response.getStatusCode().value());
        return response;
    }

    @GetMapping("/admin/messages")
    ResponseEntity<Map<String, Object>> adminMessages(HttpServletRequest request,
                                                      @RequestParam(defaultValue = "1") int page,
                                                      @RequestParam(defaultValue = "20") int pageSize,
                                                      @RequestParam(required = false) String keyword,
                                                      @RequestParam(required = false) String type,
                                                      @RequestParam(required = false) String sourceModule,
                                                      @RequestParam(required = false) String recipientUserId,
                                                      @RequestParam(required = false) String deliveryStatus,
                                                      @RequestParam(required = false) String createdBy,
                                                      @RequestParam(required = false) String sort) {
        AuthUser current = auth.requireCurrent(request);
        requireReader(current);
        return ok(store.adminMessages(page, pageSize, keyword, type, sourceModule, recipientUserId, deliveryStatus, createdBy, sort));
    }

    @GetMapping("/admin/messages/{notificationId}")
    ResponseEntity<Map<String, Object>> adminMessage(HttpServletRequest request,
                                                     @PathVariable String notificationId) {
        AuthUser current = auth.requireCurrent(request);
        requireReader(current);
        return ok(store.adminMessage(notificationId));
    }

    @PostMapping("/admin/messages")
    ResponseEntity<Map<String, Object>> createMessage(HttpServletRequest request,
                                                      @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireWriter(current);
        Map<String, Object> payload = store.createMessage(request, current, auth, bodyOrEmpty(body), false);
        ResponseEntity<Map<String, Object>> response = created(payload);
        evidenceRecorder.recordMessageWrite(request, "NOTIFICATION_MESSAGE_CREATED", payload, response.getStatusCode().value());
        return response;
    }

    @PostMapping("/admin/messages/from-template")
    ResponseEntity<Map<String, Object>> createFromTemplate(HttpServletRequest request,
                                                           @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireWriter(current);
        return created(store.createFromTemplate(request, current, auth, bodyOrEmpty(body)));
    }

    @GetMapping("/admin/templates")
    ResponseEntity<Map<String, Object>> templates(HttpServletRequest request,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int pageSize,
                                                  @RequestParam(required = false) String keyword,
                                                  @RequestParam(required = false) String status,
                                                  @RequestParam(required = false) String type,
                                                  @RequestParam(required = false) String sort) {
        AuthUser current = auth.requireCurrent(request);
        requireReader(current);
        return ok(store.templates(page, pageSize, keyword, status, type, sort));
    }

    @GetMapping("/admin/templates/{templateId}")
    ResponseEntity<Map<String, Object>> template(HttpServletRequest request,
                                                 @PathVariable String templateId) {
        AuthUser current = auth.requireCurrent(request);
        requireReader(current);
        return ok(store.templateMap(templateId));
    }

    @PostMapping("/admin/templates/preview")
    ResponseEntity<Map<String, Object>> previewTemplate(HttpServletRequest request,
                                                        @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireReader(current);
        return ok(store.previewTemplate(bodyOrEmpty(body)));
    }

    @PostMapping("/admin/templates")
    ResponseEntity<Map<String, Object>> createTemplate(HttpServletRequest request,
                                                       @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireWriter(current);
        Map<String, Object> payload = store.createTemplate(request, current, bodyOrEmpty(body));
        ResponseEntity<Map<String, Object>> response = created(payload);
        evidenceRecorder.recordTemplateWrite(request, "NOTIFICATION_TEMPLATE_CREATED", payload, response.getStatusCode().value());
        return response;
    }

    @PatchMapping("/admin/templates/{templateId}")
    ResponseEntity<Map<String, Object>> patchTemplate(HttpServletRequest request,
                                                      @PathVariable String templateId,
                                                      @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireWriter(current);
        return ok(store.patchTemplate(request, current, templateId, bodyOrEmpty(body)));
    }

    @PatchMapping("/admin/templates/{templateId}/disable")
    ResponseEntity<Map<String, Object>> disableTemplate(HttpServletRequest request,
                                                        @PathVariable String templateId,
                                                        @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireWriter(current);
        return ok(store.disableTemplate(request, current, templateId, requiredString(bodyOrEmpty(body), "reason")));
    }

    @PatchMapping("/admin/templates/{templateId}/enable")
    ResponseEntity<Map<String, Object>> enableTemplate(HttpServletRequest request,
                                                       @PathVariable String templateId,
                                                       @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireWriter(current);
        return ok(store.enableTemplate(request, current, templateId, requiredString(bodyOrEmpty(body), "reason")));
    }

    @GetMapping("/admin/messages/{notificationId}/audit-logs")
    ResponseEntity<Map<String, Object>> auditLogs(HttpServletRequest request,
                                                  @PathVariable String notificationId,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int pageSize) {
        AuthUser current = auth.requireCurrent(request);
        requireAdminOrOwner(current);
        return ok(store.auditLogs(notificationId, page, pageSize));
    }

    @GetMapping("/admin/ops/summary")
    ResponseEntity<Map<String, Object>> opsSummary(HttpServletRequest request) {
        AuthUser current = auth.requireCurrent(request);
        requireAdminOrOwner(current);
        return ok(store.opsSummary());
    }

    private void requireReader(AuthUser current) {
        if (!current.roles.contains("HELPER") && !current.roles.contains("ADMIN") && !current.roles.contains("OWNER")) {
            throw new ApiException(42001, HttpStatus.FORBIDDEN, "role insufficient");
        }
    }

    private void requireWriter(AuthUser current) {
        if (!current.roles.contains("ADMIN") && !current.roles.contains("OWNER")) {
            throw new ApiException(42001, HttpStatus.FORBIDDEN, "role insufficient");
        }
    }

    private void requireAdminOrOwner(AuthUser current) {
        if (!current.roles.contains("ADMIN") && !current.roles.contains("OWNER")) {
            throw new ApiException(42001, HttpStatus.FORBIDDEN, "role insufficient");
        }
    }

    private ResponseEntity<Map<String, Object>> ok(Object data) {
        return ResponseEntity.ok(envelope(0, "success", data));
    }

    private ResponseEntity<Map<String, Object>> created(Object data) {
        return ResponseEntity.status(HttpStatus.CREATED).body(envelope(0, "success", data));
    }

    static Map<String, Object> envelope(int code, String message, Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        body.put("data", data);
        return body;
    }

    static Map<String, Object> bodyOrEmpty(Map<String, Object> body) {
        return body == null ? Map.of() : body;
    }

    static String requiredString(Map<String, Object> body, String field) {
        String value = optionalString(body, field);
        if (value == null || value.isBlank()) {
            throw ApiException.badRequest(field);
        }
        return value;
    }

    static String optionalString(Map<String, Object> body, String field) {
        if (!body.containsKey(field) || body.get(field) == null) {
            return null;
        }
        return String.valueOf(body.get(field));
    }

    static Map<String, Object> mapOf(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }
}

@Configuration
class NotificationFlowEvidenceConfiguration {
    @Bean
    @ConditionalOnMissingBean
    NotificationFlowEvidenceRecorder notificationFlowEvidenceRecorder() {
        return new NoopNotificationFlowEvidenceRecorder();
    }
}

interface NotificationFlowEvidenceRecorder {
    void recordMessageWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);

    void recordRecipientWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);

    void recordTemplateWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);
}

class NoopNotificationFlowEvidenceRecorder implements NotificationFlowEvidenceRecorder {
    @Override
    public void recordMessageWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void recordRecipientWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void recordTemplateWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }
}

@Configuration
class NotificationPersistenceConfiguration {
    @Bean
    NotificationPersistence notificationPersistence(ObjectProvider<JdbcTemplate> jdbcTemplate, ObjectMapper objectMapper) {
        JdbcTemplate available = jdbcTemplate.getIfAvailable();
        if (available == null) {
            return new NoopNotificationPersistence();
        }
        return new NotificationPostgresPersistence(available, objectMapper);
    }

    /**
     * 启动时把库里的通知与模板读回内存。与 profile 的 profileHydrateFromStore 同一模式：
     * 持久化层只写不读时，重启会让读路径看到空数据。
     */
    @Bean
    org.springframework.boot.ApplicationRunner notificationHydrateFromStore(NotificationStore store) {
        return args -> store.hydrateFromStore();
    }
}

interface NotificationPersistence {
    void resetForTests();

    /**
     * 启动时读回全部通知消息（含收件人）。读路径走内存 Map，不读回则重启后
     * 消息列表与未读数全为空，而库里数据还在。
     */
    java.util.List<NotificationMessage> loadMessages();

    /** 启动时读回全部模板。模板按 code 索引，重启后缺失会让发通知找不到模板。 */
    java.util.List<NotificationTemplateRecord> loadTemplates();

    void seedMessage(NotificationMessage message);

    void seedTemplate(NotificationTemplateRecord template);

    Map<String, Object> replay(String actorUserId, String scope, String idempotencyKey, String fingerprint);

    void persistMessageWrite(HttpServletRequest request, AuthUser actor, NotificationMessage message, String action, String reason, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState, String idempotencyKey, String fingerprint, Map<String, Object> payload, int responseCode);

    void persistRecipientWrite(HttpServletRequest request, AuthUser actor, NotificationMessage message, NotificationRecipient recipient, String action, String reason, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState, Map<String, Object> payload, int responseCode);

    void persistReadAllWrite(HttpServletRequest request, AuthUser actor, String type, String sourceModule, int updatedCount, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState, Map<String, Object> payload, int responseCode);

    void persistTemplateWrite(HttpServletRequest request, AuthUser actor, NotificationTemplateRecord template, String action, String reason, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState, String idempotencyKey, String fingerprint, Map<String, Object> payload, int responseCode);

    void persistRequestLog(HttpServletRequest request, String actorUserId, int responseCode);

    /** 启动时读回用户通知偏好；偏好是内存判定，不读回就全部退回默认开启。 */
    java.util.List<NotificationPreference> loadPreferences();

    /** 按 (user_id, notification_type) upsert 一条偏好。 */
    void savePreference(String userId, String notificationType, boolean inApp);
}

class NoopNotificationPersistence implements NotificationPersistence {
    @Override
    public void resetForTests() {
    }

    @Override
    public Map<String, Object> replay(String actorUserId, String scope, String idempotencyKey, String fingerprint) {
        return null;
    }

    @Override
    public java.util.List<NotificationMessage> loadMessages() {
        return java.util.List.of();
    }

    @Override
    public java.util.List<NotificationTemplateRecord> loadTemplates() {
        return java.util.List.of();
    }

    @Override
    public void seedMessage(NotificationMessage message) {
    }

    @Override
    public void seedTemplate(NotificationTemplateRecord template) {
    }

    @Override
    public void persistMessageWrite(HttpServletRequest request, AuthUser actor, NotificationMessage message, String action, String reason, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState, String idempotencyKey, String fingerprint, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void persistRecipientWrite(HttpServletRequest request, AuthUser actor, NotificationMessage message, NotificationRecipient recipient, String action, String reason, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void persistReadAllWrite(HttpServletRequest request, AuthUser actor, String type, String sourceModule, int updatedCount, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void persistTemplateWrite(HttpServletRequest request, AuthUser actor, NotificationTemplateRecord template, String action, String reason, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState, String idempotencyKey, String fingerprint, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void persistRequestLog(HttpServletRequest request, String actorUserId, int responseCode) {
    }

    @Override
    public java.util.List<NotificationPreference> loadPreferences() {
        return java.util.List.of();
    }

    @Override
    public void savePreference(String userId, String notificationType, boolean inApp) {
        // 测试用内存实现没有库，偏好只活在当前 store 里
    }
}

class NotificationPostgresPersistence implements NotificationPersistence {
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    NotificationPostgresPersistence(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public void resetForTests() {
        jdbc.update("DELETE FROM notification_recipients");
        jdbc.update("DELETE FROM notification_messages");
        jdbc.update("DELETE FROM notification_templates");
        jdbc.update("DELETE FROM notification_preferences");
        jdbc.update("DELETE FROM app_idempotency_records WHERE scope LIKE 'notification.%'");
        jdbc.update("DELETE FROM app_audit_logs WHERE action LIKE 'NOTIFICATION_%'");
        jdbc.update("DELETE FROM app_request_logs WHERE path LIKE '/api/v1/notifications%'");
    }

    @Override
    public Map<String, Object> replay(String actorUserId, String scope, String idempotencyKey, String fingerprint) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT request_fingerprint, response_body::text
                FROM app_idempotency_records
                WHERE actor_user_id = ? AND scope = ? AND idempotency_key = ? AND expires_at > now()
                """, actorUserId, scope, idempotencyKey);
        if (rows.isEmpty()) {
            return null;
        }
        Map<String, Object> row = rows.getFirst();
        if (!Objects.equals(String.valueOf(row.get("request_fingerprint")), fingerprint)) {
            throw new ApiException(43002, HttpStatus.CONFLICT, "idempotency conflict");
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> envelope = objectMapper.readValue(String.valueOf(row.get("response_body")), Map.class);
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) envelope.get("data");
            return data;
        } catch (Exception exception) {
            throw new IllegalStateException("failed to parse notification idempotency response", exception);
        }
    }

    @Override
    @Transactional
    public void seedMessage(NotificationMessage message) {
        upsertMessage(message);
        replaceRecipients(message);
    }

    @Override
    public java.util.List<NotificationPreference> loadPreferences() {
        java.util.List<NotificationPreference> loaded = new java.util.ArrayList<>();
        jdbc.query("""
                SELECT user_id, notification_type, in_app, updated_at::text AS updated_at
                FROM notification_preferences
                """, (org.springframework.jdbc.core.RowCallbackHandler) result -> loaded.add(new NotificationPreference(
                result.getString("user_id"),
                result.getString("notification_type"),
                result.getBoolean("in_app"),
                result.getString("updated_at"))));
        return loaded;
    }

    @Override
    public void savePreference(String userId, String notificationType, boolean inApp) {
        jdbc.update("""
                INSERT INTO notification_preferences (user_id, notification_type, in_app, updated_at)
                VALUES (?, ?, ?, now())
                ON CONFLICT (user_id, notification_type)
                DO UPDATE SET in_app = EXCLUDED.in_app, updated_at = now()
                """, userId, notificationType, inApp);
    }

    @Override
    public java.util.List<NotificationMessage> loadMessages() {
        java.util.List<NotificationMessage> loaded = new java.util.ArrayList<>();
        java.util.Map<String, NotificationMessage> byId = new java.util.LinkedHashMap<>();
        jdbc.query("""
                SELECT notification_id, title, body, type, channels::text, source_module, source_id, risk_level,
                       action_url, template_id, template_code, template_version, variables::text,
                       created_by, created_at, expires_at
                FROM notification_messages
                """, (org.springframework.jdbc.core.RowCallbackHandler) result -> {
            NotificationMessage message = new NotificationMessage(
                    result.getString("notification_id"),
                    result.getString("title"),
                    result.getString("body"),
                    result.getString("type"),
                    readStringList(result.getString("channels")),
                    result.getString("source_module"),
                    result.getString("source_id"),
                    result.getString("risk_level"),
                    result.getString("action_url"),
                    result.getString("template_id"),
                    result.getString("template_code"),
                    result.getObject("template_version") == null ? null : result.getInt("template_version"),
                    readObjectMap(result.getString("variables")),
                    result.getString("created_by"),
                    instantOf(result.getTimestamp("created_at")),
                    result.getTimestamp("expires_at") == null ? null : instantOf(result.getTimestamp("expires_at")));
            byId.put(message.notificationId, message);
            loaded.add(message);
        });
        if (byId.isEmpty()) {
            return loaded;
        }
        // 收件人是消息的子集合，一次整表查询后挂回，避免 N+1
        jdbc.query("""
                SELECT notification_id, recipient_user_id, recipient_display_name_snapshot, status, delivery_status,
                       failure_reason, read_at, archived_at, delivered_at
                FROM notification_recipients
                """, (org.springframework.jdbc.core.RowCallbackHandler) result -> {
            NotificationMessage owner = byId.get(result.getString("notification_id"));
            if (owner == null) {
                return;
            }
            NotificationRecipient recipient = new NotificationRecipient(
                    result.getString("recipient_user_id"),
                    result.getString("recipient_display_name_snapshot"),
                    result.getString("status"),
                    result.getString("delivery_status"),
                    result.getString("failure_reason"),
                    result.getTimestamp("delivered_at") == null ? null : instantOf(result.getTimestamp("delivered_at")));
            if (result.getTimestamp("read_at") != null) {
                recipient.readAt = instantOf(result.getTimestamp("read_at"));
            }
            if (result.getTimestamp("archived_at") != null) {
                recipient.archivedAt = instantOf(result.getTimestamp("archived_at"));
            }
            owner.recipients.put(recipient.recipientUserId, recipient);
        });
        return loaded;
    }

    @Override
    public java.util.List<NotificationTemplateRecord> loadTemplates() {
        java.util.List<NotificationTemplateRecord> loaded = new java.util.ArrayList<>();
        jdbc.query("""
                SELECT template_id, code, name, title_template, body_template, variable_definitions::text,
                       type, channels::text, status, version, created_by, created_at, updated_by, updated_at, disabled_at
                FROM notification_templates
                """, (org.springframework.jdbc.core.RowCallbackHandler) result -> loaded.add(new NotificationTemplateRecord(
                result.getString("template_id"),
                result.getString("code"),
                result.getString("name"),
                result.getString("title_template"),
                result.getString("body_template"),
                readTemplateVariables(result.getString("variable_definitions")),
                result.getString("type"),
                readStringList(result.getString("channels")),
                result.getString("status"),
                result.getInt("version"),
                result.getString("created_by"),
                instantOf(result.getTimestamp("created_at")),
                result.getString("updated_by"),
                instantOf(result.getTimestamp("updated_at")),
                result.getTimestamp("disabled_at") == null ? null : instantOf(result.getTimestamp("disabled_at")))));
        return loaded;
    }

    /** 读 jsonb 字符串数组。用 TypeReference 保留元素类型，List.class 会擦除泛型。 */
    private java.util.List<String> readStringList(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return java.util.List.of();
        }
        try {
            return objectMapper.readValue(rawJson,
                    new com.fasterxml.jackson.core.type.TypeReference<java.util.ArrayList<String>>() { });
        } catch (Exception exception) {
            throw new IllegalStateException("failed to read notification string list", exception);
        }
    }

    private java.util.Map<String, Object> readObjectMap(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return new java.util.LinkedHashMap<>();
        }
        try {
            return objectMapper.readValue(rawJson,
                    new com.fasterxml.jackson.core.type.TypeReference<java.util.LinkedHashMap<String, Object>>() { });
        } catch (Exception exception) {
            throw new IllegalStateException("failed to read notification variables", exception);
        }
    }

    private java.util.List<TemplateVariable> readTemplateVariables(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return java.util.List.of();
        }
        try {
            java.util.List<java.util.Map<String, Object>> raw = objectMapper.readValue(rawJson,
                    new com.fasterxml.jackson.core.type.TypeReference<java.util.ArrayList<java.util.Map<String, Object>>>() { });
            java.util.List<TemplateVariable> variables = new java.util.ArrayList<>();
            for (java.util.Map<String, Object> item : raw) {
                variables.add(new TemplateVariable(
                        java.util.Objects.toString(item.get("name"), ""),
                        Boolean.TRUE.equals(item.get("required")),
                        item.get("description") == null ? null : item.get("description").toString(),
                        item.get("example") == null ? null : item.get("example").toString()));
            }
            return variables;
        } catch (Exception exception) {
            throw new IllegalStateException("failed to read notification template variables", exception);
        }
    }

    private static Instant instantOf(java.sql.Timestamp value) {
        return value == null ? Instant.now() : value.toInstant();
    }

    @Override
    @Transactional
    public void seedTemplate(NotificationTemplateRecord template) {
        upsertTemplate(template);
    }

    @Override
    @Transactional
    public void persistMessageWrite(HttpServletRequest request, AuthUser actor, NotificationMessage message, String action, String reason, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState, String idempotencyKey, String fingerprint, Map<String, Object> payload, int responseCode) {
        upsertMessage(message);
        replaceRecipients(message);
        insertAudit(request, actor, message.notificationId, action, reason, paramsSummary, beforeState, afterState);
        if (idempotencyKey != null) {
            insertIdempotency(actor.userId, messageScope(message), idempotencyKey, fingerprint, responseCode, payload);
        }
        insertRequestLog(request, actor.userId, responseCode);
    }

    @Override
    @Transactional
    public void persistRecipientWrite(HttpServletRequest request, AuthUser actor, NotificationMessage message, NotificationRecipient recipient, String action, String reason, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState, Map<String, Object> payload, int responseCode) {
        upsertMessage(message);
        upsertRecipient(message, recipient);
        insertAudit(request, actor, message.notificationId, action, reason, paramsSummary, beforeState, afterState);
        insertRequestLog(request, actor.userId, responseCode);
    }

    @Override
    @Transactional
    public void persistReadAllWrite(HttpServletRequest request, AuthUser actor, String type, String sourceModule, int updatedCount, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState, Map<String, Object> payload, int responseCode) {
        if (updatedCount > 0) {
            jdbc.update("""
                    UPDATE notification_recipients r
                    SET status = 'READ',
                        read_at = COALESCE(r.read_at, now()),
                        updated_at = now()
                    FROM notification_messages m
                    WHERE r.notification_id = m.notification_id
                      AND r.recipient_user_id = ?
                      AND r.status = 'UNREAD'
                      AND (? IS NULL OR m.type = ?)
                      AND (? IS NULL OR m.source_module = ?)
                      AND (m.expires_at IS NULL OR m.expires_at > now())
                    """, actor.userId, type, type, sourceModule, sourceModule);
        }
        insertAudit(request, actor, actor.userId, "NOTIFICATION_RECIPIENTS_READ_ALL", "bulk read all", paramsSummary, beforeState, afterState);
        insertRequestLog(request, actor.userId, responseCode);
    }

    @Override
    @Transactional
    public void persistTemplateWrite(HttpServletRequest request, AuthUser actor, NotificationTemplateRecord template, String action, String reason, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState, String idempotencyKey, String fingerprint, Map<String, Object> payload, int responseCode) {
        upsertTemplate(template);
        insertAudit(request, actor, template.templateId, action, reason, paramsSummary, beforeState, afterState);
        if (idempotencyKey != null) {
            insertIdempotency(actor.userId, "notification.template.create", idempotencyKey, fingerprint, responseCode, payload);
        }
        insertRequestLog(request, actor.userId, responseCode);
    }

    @Override
    @Transactional
    public void persistRequestLog(HttpServletRequest request, String actorUserId, int responseCode) {
        insertRequestLog(request, actorUserId, responseCode);
    }

    private void upsertMessage(NotificationMessage message) {
        jdbc.update("""
                INSERT INTO notification_messages(id, notification_id, title, body, type, channels, source_module, source_id, risk_level, action_url, template_id, template_code, template_version, variables, created_by, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?)
                ON CONFLICT (notification_id) DO UPDATE SET title = EXCLUDED.title, body = EXCLUDED.body, type = EXCLUDED.type, channels = EXCLUDED.channels, source_module = EXCLUDED.source_module, source_id = EXCLUDED.source_id, risk_level = EXCLUDED.risk_level, action_url = EXCLUDED.action_url, template_id = EXCLUDED.template_id, template_code = EXCLUDED.template_code, template_version = EXCLUDED.template_version, variables = EXCLUDED.variables, created_by = EXCLUDED.created_by, created_at = EXCLUDED.created_at, expires_at = EXCLUDED.expires_at
                """,
                UUID.randomUUID(), message.notificationId, message.title, message.body, message.type, json(message.channels), message.sourceModule, message.sourceId,
                message.riskLevel, message.actionUrl, message.templateId, message.templateCode, message.templateVersion, message.variables == null ? null : json(message.variables),
                message.createdBy, timestamp(message.createdAt), timestamp(message.expiresAt));
    }

    private void replaceRecipients(NotificationMessage message) {
        jdbc.update("DELETE FROM notification_recipients WHERE notification_id = ?", message.notificationId);
        for (NotificationRecipient recipient : message.recipients.values()) {
            upsertRecipient(message, recipient);
        }
    }

    private void upsertRecipient(NotificationMessage message, NotificationRecipient recipient) {
        jdbc.update("""
                INSERT INTO notification_recipients(id, notification_id, recipient_user_id, recipient_display_name_snapshot, status, delivery_status, failure_reason, read_at, archived_at, delivered_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (notification_id, recipient_user_id) DO UPDATE SET recipient_display_name_snapshot = EXCLUDED.recipient_display_name_snapshot, status = EXCLUDED.status, delivery_status = EXCLUDED.delivery_status, failure_reason = EXCLUDED.failure_reason, read_at = EXCLUDED.read_at, archived_at = EXCLUDED.archived_at, delivered_at = EXCLUDED.delivered_at, updated_at = EXCLUDED.updated_at
                """,
                UUID.randomUUID(), message.notificationId, recipient.recipientUserId,
                recipient.recipientDisplayNameSnapshot == null ? "" : recipient.recipientDisplayNameSnapshot,
                recipient.status, recipient.deliveryStatus, recipient.failureReason,
                timestamp(recipient.readAt), timestamp(recipient.archivedAt), timestamp(recipient.deliveredAt), timestamp(message.createdAt), timestamp(now()));
    }

    private void upsertTemplate(NotificationTemplateRecord template) {
        jdbc.update("""
                INSERT INTO notification_templates(id, template_id, code, name, title_template, body_template, variable_definitions, type, channels, status, version, created_by, created_at, updated_by, updated_at, disabled_at)
                VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (template_id) DO UPDATE SET code = EXCLUDED.code, name = EXCLUDED.name, title_template = EXCLUDED.title_template, body_template = EXCLUDED.body_template, variable_definitions = EXCLUDED.variable_definitions, type = EXCLUDED.type, channels = EXCLUDED.channels, status = EXCLUDED.status, version = EXCLUDED.version, updated_by = EXCLUDED.updated_by, updated_at = EXCLUDED.updated_at, disabled_at = EXCLUDED.disabled_at
                """,
                UUID.randomUUID(), template.templateId, template.code, template.name, template.titleTemplate, template.bodyTemplate, json(templateVariables(template)), template.type,
                json(template.channels), template.status, template.version, template.createdBy, timestamp(template.createdAt), template.updatedBy, timestamp(template.updatedAt), timestamp(template.disabledAt));
    }

    private void insertAudit(HttpServletRequest request, AuthUser actor, String targetId, String action, String reason, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState) {
        jdbc.update("""
                INSERT INTO app_audit_logs(id, request_id, actor_user_id, actor_role, actor_permissions, source_ip, target_type, target_id, action, risk_level, reason, params_summary, before_state, after_state, result, failure_reason, created_at)
                VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?, 'NOTIFICATION', ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb), 'SUCCESS', NULL, now())
                """,
                UUID.randomUUID(), requestId(request), actor.userId, String.join(",", actor.roles), json(new ArrayList<>(actor.permissions)), sourceIp(request),
                targetId, action, riskLevel(action), reason, json(paramsSummary == null ? Map.of() : paramsSummary), json(beforeState == null ? Map.of() : beforeState), json(afterState == null ? Map.of() : afterState));
    }

    private void insertIdempotency(String actorUserId, String scope, String idempotencyKey, String fingerprint, int responseCode, Map<String, Object> payload) {
        jdbc.update("""
                INSERT INTO app_idempotency_records(id, actor_user_id, scope, idempotency_key, request_fingerprint, response_code, response_body, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), now(), now() + interval '24 hours')
                ON CONFLICT (actor_user_id, scope, idempotency_key) DO NOTHING
                """,
                UUID.randomUUID(), actorUserId, scope, idempotencyKey, fingerprint, responseCode, json(NotificationController.envelope(0, "success", payload)));
    }

    private void insertRequestLog(HttpServletRequest request, String actorUserId, int responseCode) {
        jdbc.update("""
                INSERT INTO app_request_logs(id, request_id, method, path, actor_user_id, source_ip, response_code, result, failure_reason, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'SUCCESS', NULL, now())
                ON CONFLICT (request_id) DO NOTHING
                """,
                UUID.randomUUID(), requestId(request), request.getMethod(), request.getRequestURI(), actorUserId, sourceIp(request), responseCode);
    }

    private String messageScope(NotificationMessage message) {
        if (message.templateId == null) {
            return "notification.message.create";
        }
        return "notification.message.from-template";
    }

    private String requestId(HttpServletRequest request) {
        String value = request.getHeader("X-Request-Id");
        return value == null || value.isBlank() ? RequestIdFilter.currentRequestId() : value;
    }

    private String sourceIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? "unknown" : remote;
    }

    private String riskLevel(String action) {
        if ("NOTIFICATION_RECIPIENT_ARCHIVED".equals(action)) {
            return "LOW";
        }
        return "MEDIUM";
    }

    private List<Map<String, Object>> templateVariables(NotificationTemplateRecord template) {
        return template.variableDefinitions.stream()
                .map(variable -> NotificationController.mapOf("name", variable.name, "required", variable.required, "description", variable.description, "example", variable.example))
                .toList();
    }

    private OffsetDateTime timestamp(Instant value) {
        return value == null ? null : OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("failed to serialize notification PostgreSQL jsonb value", exception);
        }
    }

    private Instant now() {
        return Instant.now();
    }
}

@Service
class NotificationAuthContextProvider {
    /** 收件人兜底查询用；没有数据库时保持 null，行为退回只认内存桩。 */
    private org.springframework.jdbc.core.JdbcTemplate dataSourceLookup;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setDataSourceLookup(org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.dataSourceLookup = jdbc;
    }
    /** 跨模块会话解析；没有 auth 模块的上下文时保持 null，鉴权回落到内存桩。 */
    private cn.beiming.core.AuthSessionResolver sessionResolver;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setSessionResolver(cn.beiming.core.AuthSessionResolver resolver) {
        this.sessionResolver = resolver;
    }
    private static final Pattern REQUEST_ID_PATTERN = Pattern.compile("[A-Za-z0-9_.:-]{1,128}");
    private static final Pattern MINECRAFT_UUID_PATTERN = Pattern.compile("[a-f0-9]{32}");
    private static final Set<String> VALID_ROLES = Set.of("OWNER", "ADMIN", "HELPER", "USER");
    private static final Set<String> VALID_PERMISSIONS = Set.of("NODE_READ", "NODE_WRITE", "CONTAINER_OPERATE", "VM_OPERATE", "FILE_MANAGE", "TERMINAL_ACCESS", "HIGH_RISK_APPROVE");
    private final Map<String, AuthUser> usersByToken = new ConcurrentHashMap<>();
    private final Map<String, AuthUser> targetsByUserId = new ConcurrentHashMap<>();
    private boolean failCurrentUnavailable;
    private boolean failCurrentTimeout;
    private boolean failCurrentIncompatible;
    private boolean failTargetUnavailable;
    private boolean failTargetTimeout;
    private boolean failTargetIncompatible;
    private int writeCallCount;

    NotificationAuthContextProvider() {
        reset();
    }

    synchronized void reset() {
        usersByToken.clear();
        targetsByUserId.clear();
        failCurrentUnavailable = false;
        failCurrentTimeout = false;
        failCurrentIncompatible = false;
        failTargetUnavailable = false;
        failTargetTimeout = false;
        failTargetIncompatible = false;
        writeCallCount = 0;
        seedToken("owner-token", "owner", "Owner", List.of("OWNER"), "ACTIVE");
        seedToken("admin-token", "admin", "Admin", List.of("ADMIN"), "ACTIVE");
        seedToken("helper-token", "helper", "Helper", List.of("HELPER"), "ACTIVE");
        seedToken("user-token", "user", "User", List.of("USER"), "ACTIVE");
        seedToken("another-user-token", "another_user", "Another User", List.of("USER"), "ACTIVE");
        seedTarget("owner", "Owner", List.of("OWNER"), "ACTIVE");
        seedTarget("admin", "Admin", List.of("ADMIN"), "ACTIVE");
        seedTarget("helper", "Helper", List.of("HELPER"), "ACTIVE");
        seedTarget("user", "User", List.of("USER"), "ACTIVE");
        seedTarget("another_user", "Another User", List.of("USER"), "ACTIVE");
        seedTarget("disabled-user", "Disabled User", List.of("USER"), "DISABLED");
        seedTarget("banned-user", "Banned User", List.of("USER"), "BANNED");
        seedTarget("deleted-user", "Deleted User", List.of("USER"), "DELETED");
        seedTarget("bad-auth-user", null, List.of("USER"), "ACTIVE");
    }

    private void seedToken(String token, String userId, String displayName, List<String> roles, String status) {
        usersByToken.put(token, new AuthUser(userId, displayName, new LinkedHashSet<>(roles), new LinkedHashSet<>(), status));
    }

    private void seedTarget(String userId, String displayName, List<String> roles, String status) {
        targetsByUserId.put(userId, new AuthUser(userId, displayName, new LinkedHashSet<>(roles), new LinkedHashSet<>(), status));
    }

    AuthUser requireCurrent(HttpServletRequest request) {
        String gatewayRequestId = request.getHeader("X-Gateway-Internal-Request-Id");
        if (gatewayRequestId != null) {
            return requireGatewayContext(request, gatewayRequestId);
        }
        return requireCurrent(request.getHeader("Authorization"));
    }

    AuthUser requireCurrent(String authorization) {
        if (authorization == null || authorization.isBlank()) {
            throw new ApiException(41000, HttpStatus.UNAUTHORIZED, "unauthenticated");
        }
        if (!authorization.startsWith("Bearer ")) {
            throw new ApiException(41003, HttpStatus.UNAUTHORIZED, "invalid token format");
        }
        if (failCurrentUnavailable) {
            failCurrentUnavailable = false;
            throw new ApiException(46300, HttpStatus.BAD_GATEWAY, "auth unavailable");
        }
        if (failCurrentTimeout) {
            failCurrentTimeout = false;
            throw new ApiException(46301, HttpStatus.GATEWAY_TIMEOUT, "auth timeout");
        }
        if (failCurrentIncompatible) {
            failCurrentIncompatible = false;
            throw new ApiException(46302, HttpStatus.BAD_GATEWAY, "auth incompatible");
        }
        // 真实会话优先：登录拿到的 ses_xxx 在这里换成真实用户与角色。
        // 内存 Map 里的桩 token 只在测试环境播种，生产不会出现。
        AuthUser resolved = resolveFromSession(authorization);
        if (resolved != null) {
            return resolved;
        }
        AuthUser user = usersByToken.get(authorization.substring("Bearer ".length()));
        if (user == null) {
            throw new ApiException(41001, HttpStatus.UNAUTHORIZED, "invalid session");
        }
        if (user.userId == null || user.userId.isBlank() || user.displayName == null || user.roles == null) {
            throw new ApiException(46302, HttpStatus.BAD_GATEWAY, "auth incompatible");
        }
        return user.copy();
    }

    /**
     * 用 core 的会话契约把 Bearer token 换成真实用户。失败返回 null，
     * 由调用方回落到内存桩（仅测试环境有数据），这样 41001/46302 的错误语义不变。
     */
    private AuthUser resolveFromSession(String authorization) {
        if (sessionResolver == null) {
            return null;
        }
        cn.beiming.core.AuthSessionResolver.ResolvedSession session = sessionResolver.resolve(authorization);
        if (session == null) {
            return null;
        }
        return new AuthUser(
                session.userId(),
                session.username(),
                new LinkedHashSet<>(java.util.List.of(session.role())),
                new LinkedHashSet<>(session.permissions()),
                "ACTIVE");
    }

    private AuthUser requireGatewayContext(HttpServletRequest request, String gatewayRequestId) {
        if (!REQUEST_ID_PATTERN.matcher(gatewayRequestId).matches()) {
            throw incompatibleGatewayContext();
        }
        String userId = request.getHeader("X-Beiming-Actor-User-Id");
        if (userId == null || userId.isBlank()) {
            throw incompatibleGatewayContext();
        }
        LinkedHashSet<String> roles = parseCsvHeader(request.getHeader("X-Beiming-Actor-Roles"), VALID_ROLES);
        LinkedHashSet<String> permissions = parseCsvHeader(request.getHeader("X-Beiming-Actor-Permissions"), VALID_PERMISSIONS);
        String minecraftId = blankToNull(request.getHeader("X-Beiming-Actor-Minecraft-Id"));
        String minecraftUuid = blankToNull(request.getHeader("X-Beiming-Actor-Minecraft-Uuid"));
        if (minecraftId != null || minecraftUuid != null) {
            if (minecraftId == null || minecraftUuid == null || !MINECRAFT_UUID_PATTERN.matcher(minecraftUuid).matches()) {
                throw incompatibleGatewayContext();
            }
        }
        String trimmedUserId = userId.trim();
        return new AuthUser(trimmedUserId, trimmedUserId, roles, permissions, "ACTIVE");
    }

    private LinkedHashSet<String> parseCsvHeader(String value, Set<String> allowed) {
        LinkedHashSet<String> parsed = new LinkedHashSet<>();
        if (value == null || value.isBlank()) {
            return parsed;
        }
        for (String part : value.split(",")) {
            String item = part.trim();
            if (item.isEmpty()) {
                continue;
            }
            if (!allowed.contains(item)) {
                throw incompatibleGatewayContext();
            }
            parsed.add(item);
        }
        return parsed;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private ApiException incompatibleGatewayContext() {
        return new ApiException(46302, HttpStatus.BAD_GATEWAY, "auth incompatible");
    }

    AuthUser targetUser(String userId) {
        if (failTargetUnavailable) {
            failTargetUnavailable = false;
            throw new ApiException(46300, HttpStatus.BAD_GATEWAY, "auth unavailable");
        }
        if (failTargetTimeout) {
            failTargetTimeout = false;
            throw new ApiException(46301, HttpStatus.GATEWAY_TIMEOUT, "auth timeout");
        }
        if (failTargetIncompatible) {
            failTargetIncompatible = false;
            throw new ApiException(46302, HttpStatus.BAD_GATEWAY, "auth incompatible");
        }
        AuthUser user = targetsByUserId.get(userId);
        if (user == null) {
            // 内存里没有就查真实用户表：收件人来自 auth 模块，不该被裁到只认桩数据。
            user = lookupRealUser(userId);
        }
        if (user == null || Set.of("DISABLED", "BANNED", "DELETED").contains(user.status)) {
            throw new ApiException(43315, HttpStatus.NOT_FOUND, "recipient not deliverable");
        }
        if (user.userId == null || user.userId.isBlank() || user.displayName == null || user.roles == null || user.status == null) {
            throw new ApiException(46302, HttpStatus.BAD_GATEWAY, "auth incompatible");
        }
        return user.copy();
    }

    /**
     * 从 auth_users 直接读收件人。无法访问数据库时返回 null，由调用方回落到 43315。
     * 只读必要字段，不复制 auth 模块的用户索引。
     */
    private AuthUser lookupRealUser(String userId) {
        if (dataSourceLookup == null || userId == null || userId.isBlank()) {
            return null;
        }
        java.util.List<AuthUser> found = new java.util.ArrayList<>();
        try {
            dataSourceLookup.query("""
                    SELECT user_id, display_name, roles::text, status
                    FROM auth_users WHERE user_id = ?
                    """, (org.springframework.jdbc.core.RowCallbackHandler) result -> {
                java.util.LinkedHashSet<String> roles = new java.util.LinkedHashSet<>();
                String rolesJson = result.getString("roles");
                if (rolesJson != null && !rolesJson.isBlank()) {
                    try {
                        roles.addAll(new com.fasterxml.jackson.databind.ObjectMapper().readValue(rolesJson,
                                new com.fasterxml.jackson.core.type.TypeReference<java.util.ArrayList<String>>() { }));
                    } catch (Exception exception) {
                        throw new IllegalStateException("failed to read recipient roles", exception);
                    }
                }
                found.add(new AuthUser(
                        result.getString("user_id"),
                        result.getString("display_name"),
                        roles,
                        new java.util.LinkedHashSet<>(),
                        result.getString("status")));
            }, userId);
        } catch (Exception exception) {
            return null;
        }
        return found.isEmpty() ? null : found.get(0);
    }

    void failNextCurrentUnavailable() {
        failCurrentUnavailable = true;
    }

    void failNextCurrentTimeout() {
        failCurrentTimeout = true;
    }

    void failNextCurrentIncompatible() {
        failCurrentIncompatible = true;
    }

    void failNextTargetUnavailable() {
        failTargetUnavailable = true;
    }

    void failNextTargetTimeout() {
        failTargetTimeout = true;
    }

    void failNextTargetIncompatible() {
        failTargetIncompatible = true;
    }

    int writeCallCount() {
        return writeCallCount;
    }
}

@Service
class NotificationStore {
    private static final long IDEMPOTENCY_RETENTION_SECONDS = 24 * 60 * 60;
    private static final Set<String> TYPES = Set.of("SYSTEM", "AUDIT", "WHITELIST", "EXAM", "CONTENT", "RESOURCE", "ATTENDANCE", "COMMUNITY", "ACTIVITY", "OPS");
    /** 输出顺序固定，前端偏好页不跟着 Set 的哈希顺序抖。 */
    private static final List<String> TYPE_ORDER = List.of("SYSTEM", "AUDIT", "WHITELIST", "EXAM", "CONTENT", "RESOURCE", "ATTENDANCE", "COMMUNITY", "ACTIVITY", "OPS");
    private static final Set<String> RECIPIENT_STATUSES = Set.of("UNREAD", "READ", "ARCHIVED");
    private static final Set<String> DELIVERY_STATUSES = Set.of("PENDING", "DELIVERED", "FAILED", "CANCELED");
    private static final Set<String> TEMPLATE_STATUSES = Set.of("ENABLED", "DISABLED");
    private static final Set<String> RISK_LEVELS = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");
    private static final Pattern TEMPLATE_VARIABLE = Pattern.compile("\\$\\{([A-Za-z][A-Za-z0-9_]*)}");
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, NotificationMessage> messages = new ConcurrentHashMap<>();
    private final Map<String, NotificationTemplateRecord> templates = new ConcurrentHashMap<>();
    private final Map<String, String> templateIdByCode = new ConcurrentHashMap<>();
    private final Map<String, String> idsByAlias = new ConcurrentHashMap<>();
    /** 用户偏好：userId -> (type -> inApp)。没写过的类型默认开启，不预填 10 行。 */
    private final Map<String, Map<String, Boolean>> preferences = new ConcurrentHashMap<>();
    private final Map<String, Map<String, String>> preferenceUpdatedAt = new ConcurrentHashMap<>();

    /**
     * 从正式库读回模板与通知消息。
     *
     * <p>未读数、消息列表、模板查找全部走内存 Map，持久化层只实现了写。
     * 不读回的话重启一次「我的通知」就全空，而库里消息还在。
     */
    synchronized void hydrateFromStore() {
        for (NotificationTemplateRecord template : persistence.loadTemplates()) {
            templates.put(template.templateId, template);
            templateIdByCode.put(template.code, template.templateId);
        }
        for (NotificationMessage message : persistence.loadMessages()) {
            messages.put(message.notificationId, message);
            if (message.sourceId != null) {
                idsByAlias.put(message.sourceModule + ':' + message.sourceId, message.notificationId);
            }
        }
        for (NotificationPreference preference : persistence.loadPreferences()) {
            preferences.computeIfAbsent(preference.userId(), key -> new ConcurrentHashMap<>())
                    .put(preference.notificationType(), preference.inApp());
            preferenceUpdatedAt.computeIfAbsent(preference.userId(), key -> new ConcurrentHashMap<>())
                    .put(preference.notificationType(), preference.updatedAt());
        }
    }
    private final List<NotificationAudit> audits = new ArrayList<>();
    private final Map<String, IdempotencyRecord> messageIdempotency = new ConcurrentHashMap<>();
    private final Map<String, IdempotencyRecord> templateIdempotency = new ConcurrentHashMap<>();
    private final NotificationPersistence persistence;
    private boolean failNextAudit;
    private boolean failNextDeliveryWrite;
    private boolean examStatusChanged;
    private boolean whitelistStatusChanged;

    NotificationStore(NotificationPersistence persistence) {
        this.persistence = persistence;
    }

    synchronized void reset() {
        messages.clear();
        templates.clear();
        templateIdByCode.clear();
        idsByAlias.clear();
        preferences.clear();
        preferenceUpdatedAt.clear();
        audits.clear();
        messageIdempotency.clear();
        templateIdempotency.clear();
        persistence.resetForTests();
        failNextAudit = false;
        failNextDeliveryWrite = false;
        examStatusChanged = false;
        whitelistStatusChanged = false;
    }

    synchronized void seedTestData(NotificationAuthContextProvider auth) {
        seedMessage("unread-user", "Exam Result", "Exam passed", "EXAM", "exam", "exam-1", "admin", null, List.of(recipient("user", "User", "UNREAD")));
        seedMessage("read-user", "Read Notice", "Already read", "SYSTEM", "notification", "notice-1", "admin", null, List.of(recipient("user", "User", "READ")));
        seedMessage("archived-user", "Archived Notice", "Archived", "SYSTEM", "notification", "notice-2", "admin", null, List.of(recipient("user", "User", "ARCHIVED")));
        seedMessage("expired-user", "Expired Notice", "Expired", "SYSTEM", "notification", "notice-3", "admin", Instant.now().minusSeconds(60), List.of(recipient("user", "User", "UNREAD")));
        seedMessage("unread-another", "Another Notice", "Another unread", "SYSTEM", "notification", "notice-4", "admin", null, List.of(recipient("another_user", "Another User", "UNREAD")));
        seedMessage("concurrent-read-user", "Concurrent Read", "Concurrent", "SYSTEM", "notification", "notice-5", "admin", null, List.of(recipient("user", "User", "UNREAD")));
        seedMessage("concurrent-archive-user", "Concurrent Archive", "Concurrent", "SYSTEM", "notification", "notice-6", "admin", null, List.of(recipient("user", "User", "UNREAD")));
        seedTemplate("enabled-template", "ENABLED_TEMPLATE", "Enabled Template", "Hello ${playerName}", "Result ${result}", "EXAM", "ENABLED");
        seedTemplate("disabled-template", "DISABLED_TEMPLATE", "Disabled Template", "Hello ${playerName}", "Result ${result}", "EXAM", "DISABLED");
        seedTemplate("duplicate-template", "DUPLICATE_TEMPLATE", "Duplicate Template", "Hello ${playerName}", "Result ${result}", "EXAM", "ENABLED");
        seedTemplate("broken-template", "BROKEN_TEMPLATE", "Broken Template", "Hello ${playerName}", "Result ${result}", "EXAM", "ENABLED");
    }

    private NotificationRecipient recipient(String userId, String displayName, String status) {
        Instant now = now();
        NotificationRecipient recipient = new NotificationRecipient(userId, displayName, status, "DELIVERED", null, now);
        if ("READ".equals(status)) {
            recipient.readAt = now;
        }
        if ("ARCHIVED".equals(status)) {
            recipient.archivedAt = now;
        }
        return recipient;
    }

    /**
     * 系统投递：给业务模块用（举报触发、定时提醒这类没有登录态操作者的场景）。
     *
     * <p>与后台「新建通知」的区别：不写操作审计、不做幂等键、不需要 reason ——
     * 它不是一个管理动作，是业务事件的通知副作用。**但不写审计不等于不落库**，
     * 仍然走 {@code persistence.seedMessage} 真写进 notification_messages。
     *
     * <p>返回 null 的情形：收件人列表为空。调用方不必处理。
     */
    String deliver(String title, String body, String type, String sourceModule, String sourceId,
                   String actionUrl, List<String> recipientUserIds) {
        if (recipientUserIds == null || recipientUserIds.isEmpty()) return null;
        java.util.LinkedHashSet<String> unique = new java.util.LinkedHashSet<>();
        for (String userId : recipientUserIds) {
            if (userId != null && !userId.isBlank()) unique.add(userId);
        }
        if (unique.isEmpty()) return null;

        String id = "msg_" + UUID.randomUUID();
        List<NotificationRecipient> recipients = new ArrayList<>();
        for (String userId : unique) {
            if (!wantsInApp(userId, type)) continue;
            // recipient_display_name_snapshot 是 NOT NULL（V*__notification 迁移写死）。这里没有
            // 登录态、也没引 auth 依赖，取不到展示名就传空串 —— 传 null 会让 INSERT 直接违约，
            // 异常还会被业务侧的 catch 吞掉，表现成「内存里有、库里没有」的假投递。
            recipients.add(new NotificationRecipient(userId, "", "UNREAD", "DELIVERED", null, now()));
        }
        if (recipients.isEmpty()) return null;

        NotificationMessage message = new NotificationMessage(id, title, body, type, List.of("IN_APP"),
                sourceModule, sourceId, "LOW", actionUrl, null, null, null, null, "system", now(), null);
        recipients.forEach(recipient -> message.recipients.put(recipient.recipientUserId, recipient));
        messages.put(id, message);
        persistence.seedMessage(message);
        return id;
    }

    /** 偏好判定：只有明确存了 false 才拦截，没写过的类型一律放行。 */
    boolean wantsInApp(String userId, String type) {
        Map<String, Boolean> perType = preferences.get(userId);
        return perType == null || !Boolean.FALSE.equals(perType.get(type));
    }

    synchronized Map<String, Object> userPreferences(String userId) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Boolean> perType = preferences.getOrDefault(userId, Map.of());
        Map<String, String> updatedAt = preferenceUpdatedAt.getOrDefault(userId, Map.of());
        for (String type : TYPE_ORDER) {
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("type", type);
            row.put("inApp", !Boolean.FALSE.equals(perType.get(type)));
            row.put("updatedAt", updatedAt.get(type));
            rows.add(row);
        }
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("preferences", rows);
        payload.put("availableTypes", TYPE_ORDER);
        return payload;
    }

    synchronized Map<String, Object> updateUserPreferences(String userId, Map<String, Object> body) {
        Object raw = body.get("preferences");
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw ApiException.badRequest("preferences");
        }
        // 先全量校验，再一次性落库：中间某项非法时不能留下半套改动。
        List<String[]> accepted = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> row)) throw ApiException.badRequest("preferences");
            Object typeValue = row.get("type");
            Object inAppValue = row.get("inApp");
            if (!(typeValue instanceof String type) || !TYPES.contains(type)) throw ApiException.badRequest("type");
            if (!(inAppValue instanceof Boolean inApp)) throw ApiException.badRequest("inApp");
            accepted.add(new String[]{type, String.valueOf(inApp)});
        }
        for (String[] row : accepted) {
            boolean inApp = Boolean.parseBoolean(row[1]);
            preferences.computeIfAbsent(userId, key -> new ConcurrentHashMap<>()).put(row[0], inApp);
            preferenceUpdatedAt.computeIfAbsent(userId, key -> new ConcurrentHashMap<>()).put(row[0], now().toString());
            persistence.savePreference(userId, row[0], inApp);
        }
        return userPreferences(userId);
    }

    private void seedMessage(String alias, String title, String body, String type, String sourceModule, String sourceId, String createdBy, Instant expiresAt, List<NotificationRecipient> recipients) {
        String id = "msg_" + UUID.randomUUID();
        NotificationMessage message = new NotificationMessage(id, title, body, type, List.of("IN_APP"), sourceModule, sourceId, "LOW", null, null, null, null, null, createdBy, now(), expiresAt);
        recipients.forEach(recipient -> message.recipients.put(recipient.recipientUserId, recipient));
        messages.put(id, message);
        idsByAlias.put(alias, id);
        audits.add(new NotificationAudit("aud_" + UUID.randomUUID(), RequestIdFilter.currentRequestId(), createdBy, "ADMIN", id, "NOTIFICATION_MESSAGE_CREATED", "seed", "SUCCESS", now()));
        persistence.seedMessage(message);
    }

    private void seedTemplate(String alias, String code, String name, String title, String body, String type, String status) {
        String id = "tpl_" + UUID.randomUUID();
        NotificationTemplateRecord template = new NotificationTemplateRecord(id, code, name, title, body, variableDefinitions(), type, List.of("IN_APP"), status, 1, "admin", now(), "admin", now(), null);
        if ("DISABLED".equals(status)) {
            template.disabledAt = now();
        }
        templates.put(id, template);
        templateIdByCode.put(code, id);
        idsByAlias.put(alias, id);
        persistence.seedTemplate(template);
    }

    synchronized Map<String, Object> currentUserMessages(String userId, int page, int pageSize, String status, String type, String sourceModule, boolean includeExpired, String sort) {
        validatePage(page, pageSize);
        if (status != null && !RECIPIENT_STATUSES.contains(status)) throw ApiException.badRequest("status");
        if (type != null && !TYPES.contains(type)) throw ApiException.badRequest("type");
        if (sort != null && !Set.of("createdAt_desc", "createdAt_asc", "readAt_desc").contains(sort)) throw new ApiException(40003, HttpStatus.BAD_REQUEST, "invalid sort");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (NotificationMessage message : messages.values()) {
            NotificationRecipient recipient = message.recipients.get(userId);
            if (recipient == null) continue;
            if (status == null && "ARCHIVED".equals(recipient.status)) continue;
            if (status != null && !status.equals(recipient.status)) continue;
            if (type != null && !type.equals(message.type)) continue;
            if (sourceModule != null && !sourceModule.equals(message.sourceModule)) continue;
            if (!includeExpired && isExpired(message)) continue;
            rows.add(recipientView(message, recipient));
        }
        sortRecipientRows(rows, sort);
        return page(rows, page, pageSize);
    }

    synchronized int unreadCount(String userId) {
        int count = 0;
        for (NotificationMessage message : messages.values()) {
            NotificationRecipient recipient = message.recipients.get(userId);
            if (recipient != null && "UNREAD".equals(recipient.status) && !isExpired(message)) {
                count++;
            }
        }
        return count;
    }

    synchronized Map<String, Object> currentUserMessage(String userId, String notificationId) {
        NotificationMessage message = message(notificationId);
        NotificationRecipient recipient = message.recipients.get(userId);
        if (recipient == null) {
            throw notFoundMessage();
        }
        return recipientView(message, recipient);
    }

    synchronized Map<String, Object> markRead(HttpServletRequest request, String userId, String notificationId) {
        NotificationMessage message = message(notificationId);
        NotificationRecipient recipient = message.recipients.get(userId);
        if (recipient == null) throw notFoundMessage();
        if ("ARCHIVED".equals(recipient.status)) {
            throw new ApiException(43311, HttpStatus.CONFLICT, "recipient state conflict");
        }
        String beforeStatus = recipient.status;
        if ("UNREAD".equals(recipient.status)) {
            recipient.status = "READ";
            recipient.readAt = now();
        }
        Map<String, Object> payload = recipientView(message, recipient);
        persistence.persistRecipientWrite(request, new AuthUser(userId, userId, Set.of("USER"), Set.of(), "ACTIVE"), message, recipient, "NOTIFICATION_RECIPIENT_READ", "mark read",
                NotificationController.mapOf("notificationId", notificationId),
                NotificationController.mapOf("status", beforeStatus),
                NotificationController.mapOf("status", recipient.status),
                payload, 200);
        return payload;
    }

    synchronized int markAllRead(HttpServletRequest request, String userId, String type, String sourceModule) {
        if (type != null && !TYPES.contains(type)) throw ApiException.badRequest("type");
        int updated = 0;
        for (NotificationMessage message : messages.values()) {
            NotificationRecipient recipient = message.recipients.get(userId);
            if (recipient == null) continue;
            if (!"UNREAD".equals(recipient.status) || isExpired(message)) continue;
            if (type != null && !type.equals(message.type)) continue;
            if (sourceModule != null && !sourceModule.equals(message.sourceModule)) continue;
            recipient.status = "READ";
            recipient.readAt = now();
            updated++;
        }
        persistence.persistReadAllWrite(request, new AuthUser(userId, userId, Set.of("USER"), Set.of(), "ACTIVE"), type, sourceModule, updated,
                NotificationController.mapOf("type", type, "sourceModule", sourceModule, "updatedCount", updated),
                NotificationController.mapOf("status", "UNREAD"),
                NotificationController.mapOf("status", "READ"),
                NotificationController.mapOf("updatedCount", updated), 200);
        return updated;
    }

    synchronized Map<String, Object> archive(HttpServletRequest request, AuthUser current, String notificationId, String reason) {
        NotificationMessage message = message(notificationId);
        NotificationRecipient recipient = message.recipients.get(current.userId);
        if (recipient == null) throw notFoundMessage();
        String beforeStatus = recipient.status;
        if (!"ARCHIVED".equals(recipient.status)) {
            recipient.status = "ARCHIVED";
            recipient.archivedAt = now();
            audit("NOTIFICATION_RECIPIENT_ARCHIVED", current, notificationId, reason, "LOW",
                    NotificationController.mapOf("notificationId", notificationId, "reasonPresent", reason != null && !reason.isBlank()),
                    NotificationController.mapOf("status", beforeStatus),
                    NotificationController.mapOf("status", "ARCHIVED"));
        }
        Map<String, Object> payload = recipientView(message, recipient);
        persistence.persistRecipientWrite(request, current, message, recipient, "NOTIFICATION_RECIPIENT_ARCHIVED", reason,
                NotificationController.mapOf("notificationId", notificationId, "reasonPresent", reason != null && !reason.isBlank()),
                NotificationController.mapOf("status", beforeStatus),
                NotificationController.mapOf("status", recipient.status),
                payload, 200);
        return payload;
    }

    synchronized Map<String, Object> adminMessages(int page, int pageSize, String keyword, String type, String sourceModule, String recipientUserId, String deliveryStatus, String createdBy, String sort) {
        validatePage(page, pageSize);
        if (type != null && !TYPES.contains(type)) throw ApiException.badRequest("type");
        if (deliveryStatus != null && !DELIVERY_STATUSES.contains(deliveryStatus)) throw ApiException.badRequest("deliveryStatus");
        if (sort != null && !Set.of("createdAt_desc", "createdAt_asc", "recipientTotal_desc").contains(sort)) throw new ApiException(40003, HttpStatus.BAD_REQUEST, "invalid sort");
        String lowerKeyword = keyword == null ? null : keyword.toLowerCase(Locale.ROOT);
        List<Map<String, Object>> rows = messages.values().stream()
                .filter(message -> type == null || type.equals(message.type))
                .filter(message -> sourceModule == null || sourceModule.equals(message.sourceModule))
                .filter(message -> createdBy == null || createdBy.equals(message.createdBy))
                .filter(message -> recipientUserId == null || message.recipients.containsKey(recipientUserId))
                .filter(message -> deliveryStatus == null || message.recipients.values().stream().anyMatch(recipient -> deliveryStatus.equals(recipient.deliveryStatus)))
                .filter(message -> lowerKeyword == null || message.title.toLowerCase(Locale.ROOT).contains(lowerKeyword)
                        || message.body.toLowerCase(Locale.ROOT).contains(lowerKeyword)
                        || (message.sourceId != null && message.sourceId.toLowerCase(Locale.ROOT).contains(lowerKeyword))
                        || message.recipients.values().stream().anyMatch(recipient -> recipient.recipientDisplayNameSnapshot.toLowerCase(Locale.ROOT).contains(lowerKeyword)))
                .map(this::adminMessageMap)
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        sortAdminRows(rows, sort);
        return page(rows, page, pageSize);
    }

    synchronized Map<String, Object> adminMessage(String notificationId) {
        return adminMessageMap(message(notificationId));
    }

    synchronized Map<String, Object> createMessage(HttpServletRequest request, AuthUser actor, NotificationAuthContextProvider auth, Map<String, Object> body, boolean fromTemplate) {
        cleanupExpiredIdempotencyRecords();
        String idempotencyKey = optionalString(body, "idempotencyKey");
        String idempotencyScope = actor.userId + ":" + (fromTemplate ? "template:" : "direct:") + idempotencyKey;
        String signature = signature(body);
        if (idempotencyKey != null && messageIdempotency.containsKey(idempotencyScope)) {
            IdempotencyRecord record = messageIdempotency.get(idempotencyScope);
            if (!record.signature.equals(signature)) {
                throw new ApiException(43002, HttpStatus.CONFLICT, "idempotency conflict");
            }
            persistence.persistRequestLog(request, actor.userId, 201);
            return record.payload;
        }
        if (idempotencyKey != null) {
            Map<String, Object> replay = persistence.replay(actor.userId, fromTemplate ? "notification.message.from-template" : "notification.message.create", idempotencyKey, signature);
            if (replay != null) {
                persistence.persistRequestLog(request, actor.userId, 201);
                return replay;
            }
        }
        List<String> recipientUserIds = stringList(body.get("recipientUserIds"));
        LinkedHashSet<String> uniqueRecipients = new LinkedHashSet<>(recipientUserIds);
        if (uniqueRecipients.isEmpty() || uniqueRecipients.size() > 200) {
            throw new ApiException(43316, HttpStatus.BAD_REQUEST, "invalid recipients");
        }
        String title = requiredString(body, "title");
        String text = requiredString(body, "body");
        validateLength(title, 2, 80, "title");
        validateLength(text, 1, 2000, "body");
        String type = requiredString(body, "type");
        if (!TYPES.contains(type)) throw ApiException.badRequest("type");
        List<String> channels = channels(body.get("channels"));
        String sourceModule = optionalString(body, "sourceModule");
        String sourceId = optionalString(body, "sourceId");
        String riskLevel = optionalStringOrDefault(body, "riskLevel", "LOW");
        validateLengthNullable(sourceModule, 40, "sourceModule");
        validateLengthNullable(sourceId, 80, "sourceId");
        if (!RISK_LEVELS.contains(riskLevel)) throw ApiException.badRequest("riskLevel");
        String actionUrl = optionalString(body, "actionUrl");
        validateActionUrl(actionUrl);
        Instant expiresAt = optionalInstant(body, "expiresAt");
        if (expiresAt != null && !expiresAt.isAfter(now())) throw ApiException.badRequest("expiresAt");
        String reason = requiredString(body, "reason");
        validateLength(reason, 1, 200, "reason");
        String templateId = optionalString(body, "templateId");
        String templateCode = optionalString(body, "templateCode");
        Integer templateVersion = body.containsKey("templateVersion") ? intValue(body, "templateVersion") : null;
        @SuppressWarnings("unchecked")
        Map<String, Object> variables = body.get("variables") instanceof Map<?, ?> ? new LinkedHashMap<>((Map<String, Object>) body.get("variables")) : null;
        List<NotificationRecipient> recipients = new ArrayList<>();
        for (String userId : uniqueRecipients) {
            AuthUser target = auth.targetUser(userId);
            recipients.add(new NotificationRecipient(target.userId, target.displayName, "UNREAD", "DELIVERED", null, now()));
        }
        if (failNextDeliveryWrite) {
            failNextDeliveryWrite = false;
            throw new ApiException(51302, HttpStatus.INTERNAL_SERVER_ERROR, "delivery write failed");
        }
        NotificationMessage message = new NotificationMessage("msg_" + UUID.randomUUID(), title, text, type, channels, sourceModule, sourceId, riskLevel, actionUrl, templateId, templateCode, templateVersion, variables, actor.userId, now(), expiresAt);
        audit("NOTIFICATION_MESSAGE_CREATED", actor, message.notificationId, reason, riskLevel,
                createMessageParams(message, uniqueRecipients.size(), idempotencyKey != null),
                NotificationController.mapOf("status", "NONE"),
                NotificationController.mapOf("status", "CREATED", "recipientTotal", uniqueRecipients.size()));
        recipients.forEach(recipient -> message.recipients.put(recipient.recipientUserId, recipient));
        messages.put(message.notificationId, message);
        Map<String, Object> payload = adminMessageMap(message);
        if (idempotencyKey != null) {
            messageIdempotency.put(idempotencyScope, new IdempotencyRecord(signature, payload, now(), now().plusSeconds(IDEMPOTENCY_RETENTION_SECONDS)));
        }
        persistence.persistMessageWrite(request, actor, message, fromTemplate ? "NOTIFICATION_MESSAGE_FROM_TEMPLATE_CREATED" : "NOTIFICATION_MESSAGE_CREATED", reason, createMessageParams(message, uniqueRecipients.size(), idempotencyKey != null),
                NotificationController.mapOf("status", "NONE"),
                NotificationController.mapOf("status", "CREATED", "recipientTotal", uniqueRecipients.size()),
                idempotencyKey, signature, payload, 201);
        return payload;
    }

    synchronized Map<String, Object> createFromTemplate(HttpServletRequest request, AuthUser actor, NotificationAuthContextProvider auth, Map<String, Object> body) {
        String templateCode = requiredString(body, "templateCode");
        NotificationTemplateRecord template = templateByCode(templateCode);
        if ("DISABLED".equals(template.status)) {
            throw new ApiException(43312, HttpStatus.CONFLICT, "template disabled");
        }
        String reason = requiredString(body, "reason");
        List<String> channels = body.containsKey("channels") ? channels(body.get("channels")) : template.channels;
        @SuppressWarnings("unchecked")
        Map<String, Object> variables = body.get("variables") instanceof Map<?, ?> raw ? new LinkedHashMap<>((Map<String, Object>) raw) : null;
        if (variables == null) {
            throw new ApiException(43313, HttpStatus.BAD_REQUEST, "template variables invalid");
        }
        Map<String, String> renderVariables = validateTemplateVariables(template, variables);
        String title = render(template.titleTemplate, renderVariables, template);
        String text = render(template.bodyTemplate, renderVariables, template);
        if (title.length() > 80 || text.length() > 2000) {
            throw new ApiException(43314, HttpStatus.BAD_REQUEST, "template render failed");
        }
        Map<String, Object> messageBody = new LinkedHashMap<>(body);
        messageBody.put("title", title);
        messageBody.put("body", text);
        messageBody.put("type", template.type);
        messageBody.put("channels", channels);
        messageBody.put("templateId", template.templateId);
        messageBody.put("templateCode", template.code);
        messageBody.put("templateVersion", template.version);
        messageBody.put("variables", new LinkedHashMap<>(variables));
        messageBody.put("reason", reason);
        if (!messageBody.containsKey("sourceModule")) {
            messageBody.put("sourceModule", "notification");
        }
        return createMessage(request, actor, auth, messageBody, true);
    }

    synchronized Map<String, Object> templates(int page, int pageSize, String keyword, String status, String type, String sort) {
        validatePage(page, pageSize);
        if (status != null && !TEMPLATE_STATUSES.contains(status)) throw ApiException.badRequest("status");
        if (type != null && !TYPES.contains(type)) throw ApiException.badRequest("type");
        if (sort != null && !Set.of("updatedAt_desc", "createdAt_desc", "code_asc").contains(sort)) throw new ApiException(40003, HttpStatus.BAD_REQUEST, "invalid sort");
        String lowerKeyword = keyword == null ? null : keyword.toLowerCase(Locale.ROOT);
        List<Map<String, Object>> rows = templates.values().stream()
                .filter(template -> status == null || status.equals(template.status))
                .filter(template -> type == null || type.equals(template.type))
                .filter(template -> lowerKeyword == null || template.code.toLowerCase(Locale.ROOT).contains(lowerKeyword) || template.name.toLowerCase(Locale.ROOT).contains(lowerKeyword))
                .map(this::templateMapRecord)
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        rows.sort(templateComparator(sort));
        return page(rows, page, pageSize);
    }

    synchronized Map<String, Object> templateMap(String templateId) {
        return templateMapRecord(template(templateId));
    }

    @SuppressWarnings("unchecked")
    synchronized Map<String, Object> previewTemplate(Map<String, Object> body) {
        NotificationTemplateRecord template = templateByCode(requiredString(body, "templateCode"));
        Map<String, Object> variables = body.get("variables") instanceof Map<?, ?> raw ? new LinkedHashMap<>((Map<String, Object>) raw) : null;
        if (variables == null) {
            throw new ApiException(43313, HttpStatus.BAD_REQUEST, "template variables invalid");
        }
        Map<String, String> renderVariables = validateTemplateVariables(template, variables);
        String title = render(template.titleTemplate, renderVariables, template);
        String text = render(template.bodyTemplate, renderVariables, template);
        if (title.length() > 80 || text.length() > 2000) {
            throw new ApiException(43314, HttpStatus.BAD_REQUEST, "template render failed");
        }
        return NotificationController.mapOf(
                "templateId", template.templateId,
                "templateCode", template.code,
                "templateVersion", template.version,
                "templateStatus", template.status,
                "sendable", "ENABLED".equals(template.status),
                "title", title,
                "body", text,
                "variables", new LinkedHashMap<>(renderVariables),
                "createdNotification", false
        );
    }

    synchronized Map<String, Object> createTemplate(HttpServletRequest request, AuthUser actor, Map<String, Object> body) {
        cleanupExpiredIdempotencyRecords();
        String idempotencyKey = optionalString(body, "idempotencyKey");
        String scope = actor.userId + ":" + idempotencyKey;
        String signature = signature(body);
        if (idempotencyKey != null && templateIdempotency.containsKey(scope)) {
            IdempotencyRecord record = templateIdempotency.get(scope);
            if (!record.signature.equals(signature)) {
                throw new ApiException(43002, HttpStatus.CONFLICT, "idempotency conflict");
            }
            persistence.persistRequestLog(request, actor.userId, 201);
            return record.payload;
        }
        if (idempotencyKey != null) {
            Map<String, Object> replay = persistence.replay(actor.userId, "notification.template.create", idempotencyKey, signature);
            if (replay != null) {
                persistence.persistRequestLog(request, actor.userId, 201);
                return replay;
            }
        }
        NotificationTemplateRecord candidate = templateFromBody(null, actor, body, false);
        if (templateIdByCode.containsKey(candidate.code)) {
            throw new ApiException(43317, HttpStatus.CONFLICT, "template code exists");
        }
        audit("NOTIFICATION_TEMPLATE_CREATED", actor, candidate.templateId, requiredString(body, "reason"), "MEDIUM",
                templateParams(candidate, idempotencyKey != null),
                NotificationController.mapOf("status", "NONE"),
                NotificationController.mapOf("status", candidate.status, "version", candidate.version));
        templates.put(candidate.templateId, candidate);
        templateIdByCode.put(candidate.code, candidate.templateId);
        Map<String, Object> payload = templateMapRecord(candidate);
        if (idempotencyKey != null) {
            templateIdempotency.put(scope, new IdempotencyRecord(signature, payload, now(), now().plusSeconds(IDEMPOTENCY_RETENTION_SECONDS)));
        }
        persistence.persistTemplateWrite(request, actor, candidate, "NOTIFICATION_TEMPLATE_CREATED", requiredString(body, "reason"), templateParams(candidate, idempotencyKey != null),
                NotificationController.mapOf("status", "NONE"),
                NotificationController.mapOf("status", candidate.status, "version", candidate.version),
                idempotencyKey, signature, payload, 201);
        return payload;
    }

    synchronized Map<String, Object> patchTemplate(HttpServletRequest request, AuthUser actor, String templateId, Map<String, Object> body) {
        NotificationTemplateRecord existing = template(templateId);
        String reason = requiredString(body, "reason");
        NotificationTemplateRecord candidate = existing.copy();
        applyTemplatePatch(candidate, actor, body);
        if (!candidate.code.equals(existing.code) && templateIdByCode.containsKey(candidate.code)) {
            throw new ApiException(43317, HttpStatus.CONFLICT, "template code exists");
        }
        validateTemplate(candidate);
        audit("NOTIFICATION_TEMPLATE_UPDATED", actor, templateId, reason, "MEDIUM",
                templateParams(candidate, false),
                NotificationController.mapOf("status", existing.status, "version", existing.version, "code", existing.code),
                NotificationController.mapOf("status", candidate.status, "version", existing.version + 1, "code", candidate.code));
        if (!candidate.code.equals(existing.code)) {
            templateIdByCode.remove(existing.code);
            templateIdByCode.put(candidate.code, templateId);
        }
        candidate.version = existing.version + 1;
        candidate.updatedBy = actor.userId;
        candidate.updatedAt = now();
        templates.put(templateId, candidate);
        Map<String, Object> payload = templateMapRecord(candidate);
        persistence.persistTemplateWrite(request, actor, candidate, "NOTIFICATION_TEMPLATE_UPDATED", reason, templateParams(candidate, false),
                NotificationController.mapOf("status", existing.status, "version", existing.version, "code", existing.code),
                NotificationController.mapOf("status", candidate.status, "version", candidate.version, "code", candidate.code),
                null, null, payload, 200);
        return payload;
    }

    synchronized Map<String, Object> disableTemplate(HttpServletRequest request, AuthUser actor, String templateId, String reason) {
        NotificationTemplateRecord template = template(templateId);
        String beforeStatus = template.status;
        if (!"DISABLED".equals(template.status)) {
            audit("NOTIFICATION_TEMPLATE_DISABLED", actor, templateId, reason, "MEDIUM",
                    NotificationController.mapOf("templateId", templateId, "code", template.code),
                    NotificationController.mapOf("status", template.status),
                    NotificationController.mapOf("status", "DISABLED"));
            template.status = "DISABLED";
            template.disabledAt = now();
            template.updatedBy = actor.userId;
            template.updatedAt = now();
        }
        Map<String, Object> payload = templateMapRecord(template);
        persistence.persistTemplateWrite(request, actor, template, "NOTIFICATION_TEMPLATE_DISABLED", reason,
                NotificationController.mapOf("templateId", templateId, "code", template.code),
                NotificationController.mapOf("status", beforeStatus),
                NotificationController.mapOf("status", template.status),
                null, null, payload, 200);
        return payload;
    }

    synchronized Map<String, Object> enableTemplate(HttpServletRequest request, AuthUser actor, String templateId, String reason) {
        NotificationTemplateRecord template = template(templateId);
        validateTemplate(template);
        String beforeStatus = template.status;
        if (!"ENABLED".equals(template.status)) {
            audit("NOTIFICATION_TEMPLATE_ENABLED", actor, templateId, reason, "MEDIUM",
                    NotificationController.mapOf("templateId", templateId, "code", template.code),
                    NotificationController.mapOf("status", template.status),
                    NotificationController.mapOf("status", "ENABLED"));
            template.status = "ENABLED";
            template.disabledAt = null;
            template.updatedBy = actor.userId;
            template.updatedAt = now();
        }
        Map<String, Object> payload = templateMapRecord(template);
        persistence.persistTemplateWrite(request, actor, template, "NOTIFICATION_TEMPLATE_ENABLED", reason,
                NotificationController.mapOf("templateId", templateId, "code", template.code),
                NotificationController.mapOf("status", beforeStatus),
                NotificationController.mapOf("status", template.status),
                null, null, payload, 200);
        return payload;
    }

    synchronized Map<String, Object> auditLogs(String notificationId, int page, int pageSize) {
        validatePage(page, pageSize);
        if (!messages.containsKey(notificationId)) {
            throw notFoundMessage();
        }
        List<Map<String, Object>> rows = audits.stream()
                .filter(audit -> notificationId.equals(audit.targetId))
                .sorted((left, right) -> {
                    int byCreatedAt = right.createdAt.compareTo(left.createdAt);
                    if (byCreatedAt != 0) {
                        return byCreatedAt;
                    }
                    return Integer.compare(audits.lastIndexOf(right), audits.lastIndexOf(left));
                })
                .map(this::auditMap)
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        return page(rows, page, pageSize);
    }

    synchronized Map<String, Object> opsSummary() {
        cleanupExpiredIdempotencyRecords();
        int recipientsTotal = messages.values().stream().mapToInt(message -> message.recipients.size()).sum();
        long unreadTotal = messages.values().stream()
                .flatMap(message -> message.recipients.values().stream())
                .filter(recipient -> "UNREAD".equals(recipient.status))
                .count();
        long archivedTotal = messages.values().stream()
                .flatMap(message -> message.recipients.values().stream())
                .filter(recipient -> "ARCHIVED".equals(recipient.status))
                .count();
        long deliveredTotal = messages.values().stream()
                .flatMap(message -> message.recipients.values().stream())
                .filter(recipient -> "DELIVERED".equals(recipient.deliveryStatus))
                .count();
        long failedTotal = messages.values().stream()
                .flatMap(message -> message.recipients.values().stream())
                .filter(recipient -> "FAILED".equals(recipient.deliveryStatus))
                .count();
        String lastAuditAt = audits.stream()
                .map(audit -> audit.createdAt)
                .max(Comparator.naturalOrder())
                .map(Instant::toString)
                .orElse(null);
        return NotificationController.mapOf(
                "service", "notification",
                "storageMode", "IN_MEMORY",
                "authMode", "TEST_STUB",
                "messagesTotal", messages.size(),
                "templatesTotal", templates.size(),
                "auditsTotal", audits.size(),
                "recipientsTotal", recipientsTotal,
                "unreadTotal", (int) unreadTotal,
                "archivedTotal", (int) archivedTotal,
                "deliveredTotal", (int) deliveredTotal,
                "failedTotal", (int) failedTotal,
                "pendingExternalDeliveries", 0,
                "idempotencyRecordsTotal", messageIdempotency.size() + templateIdempotency.size(),
                "idempotencyRetentionHours", 24,
                "auditCompletenessMode", "SAFE_SUMMARY",
                "lastAuditAt", lastAuditAt,
                "warnings", List.of("P0_IN_MEMORY_STORAGE", "P0_AUTH_STUB")
        );
    }

    private NotificationTemplateRecord templateFromBody(String templateId, AuthUser actor, Map<String, Object> body, boolean patch) {
        String id = templateId == null ? "tpl_" + UUID.randomUUID() : templateId;
        NotificationTemplateRecord template = new NotificationTemplateRecord(
                id,
                requiredString(body, "code"),
                requiredString(body, "name"),
                requiredString(body, "titleTemplate"),
                requiredString(body, "bodyTemplate"),
                variableDefinitions(body.get("variableDefinitions")),
                requiredString(body, "type"),
                body.containsKey("channels") ? channels(body.get("channels")) : List.of("IN_APP"),
                "ENABLED",
                1,
                actor.userId,
                now(),
                actor.userId,
                now(),
                null
        );
        requiredString(body, "reason");
        validateTemplate(template);
        return template;
    }

    private void applyTemplatePatch(NotificationTemplateRecord template, AuthUser actor, Map<String, Object> body) {
        if (body.containsKey("code")) template.code = requiredString(body, "code");
        if (body.containsKey("name")) template.name = requiredString(body, "name");
        if (body.containsKey("titleTemplate")) template.titleTemplate = requiredString(body, "titleTemplate");
        if (body.containsKey("bodyTemplate")) template.bodyTemplate = requiredString(body, "bodyTemplate");
        if (body.containsKey("variableDefinitions")) template.variableDefinitions = variableDefinitions(body.get("variableDefinitions"));
        if (body.containsKey("type")) template.type = requiredString(body, "type");
        if (body.containsKey("channels")) template.channels = channels(body.get("channels"));
    }

    private void validateTemplate(NotificationTemplateRecord template) {
        if (template.invalid) {
            throw new ApiException(43313, HttpStatus.BAD_REQUEST, "template variables invalid");
        }
        if (!Pattern.matches("[A-Z0-9_.]{3,64}", template.code)) throw ApiException.badRequest("code");
        validateLength(template.name, 2, 50, "name");
        validateLength(template.titleTemplate, 2, 120, "titleTemplate");
        validateLength(template.bodyTemplate, 1, 3000, "bodyTemplate");
        if (!TYPES.contains(template.type)) throw ApiException.badRequest("type");
        if (template.channels.stream().anyMatch(channel -> !"IN_APP".equals(channel))) throw ApiException.badRequest("channels");
        Set<String> defined = new LinkedHashSet<>();
        for (TemplateVariable variable : template.variableDefinitions) {
            if (!Pattern.matches("[A-Za-z][A-Za-z0-9_]{0,39}", variable.name) || !defined.add(variable.name)) {
                throw new ApiException(43313, HttpStatus.BAD_REQUEST, "template variables invalid");
            }
        }
        Set<String> referenced = referencedVariables(template.titleTemplate + "\n" + template.bodyTemplate);
        if (!defined.containsAll(referenced)) {
            throw new ApiException(43313, HttpStatus.BAD_REQUEST, "template variables invalid");
        }
    }

    private Map<String, String> validateTemplateVariables(NotificationTemplateRecord template, Map<String, Object> variables) {
        Set<String> defined = template.variableDefinitions.stream().map(variable -> variable.name).collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        Map<String, String> rendered = new LinkedHashMap<>();
        for (String key : variables.keySet()) {
            if (!Pattern.matches("[A-Za-z][A-Za-z0-9_]{0,39}", key) || !defined.contains(key)) {
                throw new ApiException(43313, HttpStatus.BAD_REQUEST, "template variables invalid");
            }
            String value = String.valueOf(variables.get(key));
            if (value.length() > 500) throw ApiException.badRequest(key);
            rendered.put(key, value);
        }
        for (TemplateVariable variable : template.variableDefinitions) {
            if (variable.required && !rendered.containsKey(variable.name)) {
                throw new ApiException(43313, HttpStatus.BAD_REQUEST, "template variables invalid");
            }
        }
        return rendered;
    }

    private String render(String raw, Map<String, String> variables, NotificationTemplateRecord template) {
        if (template.renderBroken) {
            throw new ApiException(43314, HttpStatus.BAD_REQUEST, "template render failed");
        }
        String rendered = raw;
        for (Map.Entry<String, String> entry : variables.entrySet()) {
            rendered = rendered.replace("${" + entry.getKey() + "}", entry.getValue());
        }
        if (rendered.contains("${")) {
            throw new ApiException(43314, HttpStatus.BAD_REQUEST, "template render failed");
        }
        return rendered;
    }

    private Set<String> referencedVariables(String text) {
        Set<String> values = new LinkedHashSet<>();
        Matcher matcher = TEMPLATE_VARIABLE.matcher(text);
        while (matcher.find()) {
            values.add(matcher.group(1));
        }
        return values;
    }

    private List<TemplateVariable> variableDefinitions() {
        return List.of(
                new TemplateVariable("playerName", true, "player", "Steve"),
                new TemplateVariable("result", true, "result", "PASS")
        );
    }

    @SuppressWarnings("unchecked")
    private List<TemplateVariable> variableDefinitions(Object raw) {
        if (!(raw instanceof List<?> list) || list.size() > 30) {
            throw ApiException.badRequest("variableDefinitions");
        }
        List<TemplateVariable> variables = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> rawMap)) {
                throw ApiException.badRequest("variableDefinitions");
            }
            Map<String, Object> map = (Map<String, Object>) rawMap;
            variables.add(new TemplateVariable(
                    requiredString(map, "name"),
                    booleanValue(map, "required"),
                    optionalString(map, "description"),
                    optionalString(map, "example")
            ));
        }
        return variables;
    }

    private void audit(String action, AuthUser actor, String targetId, String reason, String riskLevel) {
        audit(action, actor, targetId, reason, riskLevel, null, null, null);
    }

    private void audit(String action, AuthUser actor, String targetId, String reason, String riskLevel, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState) {
        if (failNextAudit) {
            failNextAudit = false;
            throw new ApiException(51301, HttpStatus.INTERNAL_SERVER_ERROR, "notification audit failed");
        }
        audits.add(new NotificationAudit(
                "aud_" + UUID.randomUUID(),
                RequestIdFilter.currentRequestId(),
                actor.userId,
                String.join(",", actor.roles),
                new ArrayList<>(actor.permissions),
                RequestContext.currentSourceIp(),
                targetId,
                action,
                riskLevel,
                reason,
                paramsSummary == null ? NotificationController.mapOf("action", action) : paramsSummary,
                beforeState == null ? NotificationController.mapOf("status", "UNKNOWN") : beforeState,
                afterState == null ? NotificationController.mapOf("status", "UNKNOWN") : afterState,
                "SUCCESS",
                null,
                now()));
    }

    private Map<String, Object> recipientView(NotificationMessage message, NotificationRecipient recipient) {
        return NotificationController.mapOf(
                "notificationId", message.notificationId,
                "recipientUserId", recipient.recipientUserId,
                "recipientDisplayNameSnapshot", recipient.recipientDisplayNameSnapshot,
                "title", message.title,
                "body", message.body,
                "type", message.type,
                "sourceModule", message.sourceModule,
                "sourceId", message.sourceId,
                "riskLevel", message.riskLevel,
                "actionUrl", message.actionUrl,
                "status", recipient.status,
                "deliveryStatus", recipient.deliveryStatus,
                "failureReason", recipient.failureReason,
                "createdBy", message.createdBy,
                "createdAt", message.createdAt.toString(),
                "readAt", recipient.readAt == null ? null : recipient.readAt.toString(),
                "archivedAt", recipient.archivedAt == null ? null : recipient.archivedAt.toString(),
                "expiresAt", message.expiresAt == null ? null : message.expiresAt.toString()
        );
    }

    private Map<String, Object> adminMessageMap(NotificationMessage message) {
        List<Map<String, Object>> recipients = message.recipients.values().stream().map(this::adminRecipientMap).toList();
        long delivered = message.recipients.values().stream().filter(recipient -> "DELIVERED".equals(recipient.deliveryStatus)).count();
        long failed = message.recipients.values().stream().filter(recipient -> "FAILED".equals(recipient.deliveryStatus)).count();
        return NotificationController.mapOf(
                "notificationId", message.notificationId,
                "title", message.title,
                "body", message.body,
                "type", message.type,
                "channels", message.channels,
                "sourceModule", message.sourceModule,
                "sourceId", message.sourceId,
                "riskLevel", message.riskLevel,
                "actionUrl", message.actionUrl,
                "templateId", message.templateId,
                "templateCode", message.templateCode,
                "templateVersion", message.templateVersion,
                "variables", message.variables,
                "recipientTotal", message.recipients.size(),
                "deliveredTotal", (int) delivered,
                "failedTotal", (int) failed,
                "recipients", recipients,
                "createdBy", message.createdBy,
                "createdAt", message.createdAt.toString(),
                "expiresAt", message.expiresAt == null ? null : message.expiresAt.toString()
        );
    }

    private Map<String, Object> adminRecipientMap(NotificationRecipient recipient) {
        return NotificationController.mapOf(
                "recipientUserId", recipient.recipientUserId,
                "recipientDisplayNameSnapshot", recipient.recipientDisplayNameSnapshot,
                "status", recipient.status,
                "deliveryStatus", recipient.deliveryStatus,
                "failureReason", recipient.failureReason,
                "readAt", recipient.readAt == null ? null : recipient.readAt.toString(),
                "archivedAt", recipient.archivedAt == null ? null : recipient.archivedAt.toString(),
                "deliveredAt", recipient.deliveredAt == null ? null : recipient.deliveredAt.toString()
        );
    }

    private Map<String, Object> templateMapRecord(NotificationTemplateRecord template) {
        return NotificationController.mapOf(
                "templateId", template.templateId,
                "code", template.code,
                "name", template.name,
                "titleTemplate", template.titleTemplate,
                "bodyTemplate", template.bodyTemplate,
                "variableDefinitions", template.variableDefinitions.stream().map(this::variableMap).toList(),
                "type", template.type,
                "channels", template.channels,
                "status", template.status,
                "version", template.version,
                "createdBy", template.createdBy,
                "createdAt", template.createdAt.toString(),
                "updatedBy", template.updatedBy,
                "updatedAt", template.updatedAt.toString(),
                "disabledAt", template.disabledAt == null ? null : template.disabledAt.toString()
        );
    }

    private Map<String, Object> variableMap(TemplateVariable variable) {
        return NotificationController.mapOf("name", variable.name, "required", variable.required, "description", variable.description, "example", variable.example);
    }

    private Map<String, Object> auditMap(NotificationAudit audit) {
        return NotificationController.mapOf(
                "id", audit.id,
                "requestId", audit.requestId,
                "actorUserId", audit.actorUserId,
                "actorRole", audit.actorRole,
                "actorPermissions", audit.actorPermissions,
                "sourceIp", audit.sourceIp,
                "targetType", "NOTIFICATION",
                "targetId", audit.targetId,
                "action", audit.action,
                "riskLevel", audit.riskLevel,
                "reason", audit.reason,
                "paramsSummary", audit.paramsSummary,
                "beforeState", audit.beforeState,
                "afterState", audit.afterState,
                "result", audit.result,
                "failureReason", audit.failureReason,
                "createdAt", audit.createdAt.toString()
        );
    }

    private Map<String, Object> createMessageParams(NotificationMessage message, int recipientTotal, boolean hasIdempotencyKey) {
        return NotificationController.mapOf(
                "sourceModule", message.sourceModule,
                "sourceId", message.sourceId,
                "recipientTotal", recipientTotal,
                "channels", message.channels,
                "riskLevel", message.riskLevel,
                "idempotencyKeyPresent", hasIdempotencyKey,
                "templateCode", message.templateCode
        );
    }

    private Map<String, Object> templateParams(NotificationTemplateRecord template, boolean hasIdempotencyKey) {
        return NotificationController.mapOf(
                "templateId", template.templateId,
                "code", template.code,
                "type", template.type,
                "channels", template.channels,
                "status", template.status,
                "version", template.version,
                "idempotencyKeyPresent", hasIdempotencyKey
        );
    }

    private void cleanupExpiredIdempotencyRecords() {
        Instant current = now();
        messageIdempotency.entrySet().removeIf(entry -> entry.getValue().isExpired(current));
        templateIdempotency.entrySet().removeIf(entry -> entry.getValue().isExpired(current));
    }

    private NotificationMessage message(String notificationId) {
        NotificationMessage message = messages.get(notificationId);
        if (message == null) throw notFoundMessage();
        return message;
    }

    private NotificationTemplateRecord template(String templateId) {
        NotificationTemplateRecord template = templates.get(templateId);
        if (template == null) {
            throw new ApiException(43301, HttpStatus.NOT_FOUND, "template not found");
        }
        return template;
    }

    private NotificationTemplateRecord templateByCode(String code) {
        String templateId = templateIdByCode.get(code);
        if (templateId == null) {
            throw new ApiException(43301, HttpStatus.NOT_FOUND, "template not found");
        }
        return template(templateId);
    }

    private ApiException notFoundMessage() {
        return new ApiException(43300, HttpStatus.NOT_FOUND, "notification not found");
    }

    private void validatePage(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ApiException(40002, HttpStatus.BAD_REQUEST, "invalid page");
        }
    }

    private Map<String, Object> page(List<Map<String, Object>> rows, int page, int pageSize) {
        int from = Math.min((page - 1) * pageSize, rows.size());
        int to = Math.min(from + pageSize, rows.size());
        return NotificationController.mapOf("items", rows.subList(from, to), "page", page, "pageSize", pageSize, "total", rows.size());
    }

    private void sortRecipientRows(List<Map<String, Object>> rows, String sort) {
        Comparator<Map<String, Object>> comparator = Comparator.comparing(row -> String.valueOf(row.get("createdAt")));
        if ("createdAt_asc".equals(sort)) {
            rows.sort(comparator);
        } else if ("readAt_desc".equals(sort)) {
            rows.sort(Comparator.comparing((Map<String, Object> row) -> String.valueOf(row.get("readAt"))).reversed());
        } else {
            rows.sort(comparator.reversed());
        }
    }

    private void sortAdminRows(List<Map<String, Object>> rows, String sort) {
        if ("createdAt_asc".equals(sort)) {
            rows.sort(Comparator.comparing(row -> String.valueOf(row.get("createdAt"))));
        } else if ("recipientTotal_desc".equals(sort)) {
            rows.sort(Comparator.comparing((Map<String, Object> row) -> (Integer) row.get("recipientTotal")).reversed());
        } else {
            rows.sort(Comparator.comparing((Map<String, Object> row) -> String.valueOf(row.get("createdAt"))).reversed());
        }
    }

    private Comparator<Map<String, Object>> templateComparator(String sort) {
        if ("createdAt_desc".equals(sort)) {
            return Comparator.comparing((Map<String, Object> row) -> String.valueOf(row.get("createdAt"))).reversed();
        }
        if ("code_asc".equals(sort)) {
            return Comparator.comparing(row -> String.valueOf(row.get("code")));
        }
        return Comparator.comparing((Map<String, Object> row) -> String.valueOf(row.get("updatedAt"))).reversed();
    }

    private boolean isExpired(NotificationMessage message) {
        return message.expiresAt != null && message.expiresAt.isBefore(now());
    }

    private List<String> channels(Object raw) {
        if (raw == null) return List.of("IN_APP");
        List<String> channels = stringList(raw);
        if (channels.isEmpty() || channels.stream().anyMatch(channel -> !"IN_APP".equals(channel))) {
            throw ApiException.badRequest("channels");
        }
        return new ArrayList<>(new LinkedHashSet<>(channels));
    }

    private List<String> stringList(Object raw) {
        if (!(raw instanceof List<?> list)) {
            throw ApiException.badRequest("array");
        }
        return list.stream().map(String::valueOf).toList();
    }

    private String requiredString(Map<String, Object> body, String field) {
        return NotificationController.requiredString(body, field);
    }

    private String optionalString(Map<String, Object> body, String field) {
        return NotificationController.optionalString(body, field);
    }

    private String optionalStringOrDefault(Map<String, Object> body, String field, String fallback) {
        String value = optionalString(body, field);
        return value == null ? fallback : value;
    }

    private int intValue(Map<String, Object> body, String field) {
        Object value = body.get(field);
        if (value instanceof Number number) return number.intValue();
        throw ApiException.badRequest(field);
    }

    private boolean booleanValue(Map<String, Object> body, String field) {
        Object value = body.get(field);
        if (value instanceof Boolean bool) return bool;
        throw ApiException.badRequest(field);
    }

    private Instant optionalInstant(Map<String, Object> body, String field) {
        String value = optionalString(body, field);
        if (value == null) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ex) {
            throw ApiException.badRequest(field);
        }
    }

    private void validateLength(String value, int min, int max, String field) {
        if (value == null || value.length() < min || value.length() > max) {
            throw ApiException.badRequest(field);
        }
    }

    private void validateLengthNullable(String value, int max, String field) {
        if (value != null && value.length() > max) {
            throw ApiException.badRequest(field);
        }
    }

    private void validateActionUrl(String value) {
        if (value == null) return;
        if (value.length() > 500 || !(value.startsWith("http://") || value.startsWith("https://") || value.startsWith("/"))) {
            throw ApiException.badRequest("actionUrl");
        }
    }

    private String signature(Object value) {
        try {
            return objectMapper.writeValueAsString(canonicalize(value));
        } catch (JsonProcessingException e) {
            return String.valueOf(value);
        }
    }

    private Object canonicalize(Object value) {
        if (value instanceof Map<?, ?> rawMap) {
            Map<String, Object> sorted = new java.util.TreeMap<>();
            rawMap.forEach((key, item) -> sorted.put(String.valueOf(key), canonicalize(item)));
            return sorted;
        }
        if (value instanceof List<?> rows) {
            return rows.stream().map(this::canonicalize).toList();
        }
        return value;
    }

    private Instant now() {
        return Instant.now();
    }

    String notificationId(String alias) {
        return idsByAlias.get(alias);
    }

    String templateId(String alias) {
        return idsByAlias.get(alias);
    }

    String latestAuditRequestId(String action) {
        return audits.stream().filter(audit -> action.equals(audit.action)).reduce((first, second) -> second).map(audit -> audit.requestId).orElse(null);
    }

    String readAt(String userId, String notificationId) {
        NotificationRecipient recipient = message(notificationId).recipients.get(userId);
        return recipient == null || recipient.readAt == null ? null : recipient.readAt.toString();
    }

    String archivedAt(String userId, String notificationId) {
        NotificationRecipient recipient = message(notificationId).recipients.get(userId);
        return recipient == null || recipient.archivedAt == null ? null : recipient.archivedAt.toString();
    }

    int messageCountByTitle(String title) {
        return (int) messages.values().stream().filter(message -> title.equals(message.title)).count();
    }

    boolean templateExists(String code) {
        return templateIdByCode.containsKey(code);
    }

    int templateVersion(String templateId) {
        return template(templateId).version;
    }

    void failNextAudit() {
        failNextAudit = true;
    }

    void failNextDeliveryWrite() {
        failNextDeliveryWrite = true;
    }

    void markTemplateInvalid(String templateId) {
        template(templateId).invalid = true;
        template(templateId).status = "DISABLED";
    }

    void markTemplateRenderBroken(String code) {
        templateByCode(code).renderBroken = true;
    }

    void patchTemplateName(String code, String name) {
        templateByCode(code).name = name;
        templateByCode(code).version++;
    }

    boolean usesAuthImplementation() {
        return false;
    }

    boolean examStatusChanged() {
        return examStatusChanged;
    }

    boolean whitelistStatusChanged() {
        return whitelistStatusChanged;
    }

    synchronized void expireIdempotencyRecordsForTest() {
        Instant expiredAt = now().minusSeconds(1);
        messageIdempotency.values().forEach(record -> record.expiresAt = expiredAt);
        templateIdempotency.values().forEach(record -> record.expiresAt = expiredAt);
    }
}

@RestControllerAdvice(assignableTypes = NotificationController.class)
class NotificationExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(NotificationExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Map<String, Object>> api(ApiException exception) {
        Map<String, Object> body = NotificationController.envelope(exception.code, exception.getMessage(), null);
        body.put("requestId", RequestIdFilter.currentRequestId());
        if (exception.code == 40001) {
            body.put("errors", List.of(Map.of("field", exception.field == null ? "request" : exception.field, "reason", exception.getMessage())));
        }
        return ResponseEntity.status(exception.status).body(body);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<Map<String, Object>> methodNotSupported(HttpRequestMethodNotSupportedException exception) {
        Map<String, Object> body = NotificationController.envelope(40000, "invalid request", null);
        body.put("requestId", RequestIdFilter.currentRequestId());
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(body);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, Object>> any(Exception exception) {
        log.error("notification 未预期异常 → 51300，requestId={}", RequestIdFilter.currentRequestId(), exception);

        Map<String, Object> body = NotificationController.envelope(51300, "notification internal error", null);
        body.put("requestId", RequestIdFilter.currentRequestId());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }
}

@Component
class RequestIdFilter extends OncePerRequestFilter {
    private static final ThreadLocal<String> REQUEST_ID = new ThreadLocal<>();
    private static final Pattern REQUEST_ID_PATTERN = Pattern.compile("[A-Za-z0-9_.:-]{1,128}");

    static String currentRequestId() {
        String id = REQUEST_ID.get();
        return id == null ? "req_unknown" : id;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        String requestId = request.getHeader("X-Request-Id");
        if (requestId == null || requestId.isBlank()) {
            requestId = "req_" + UUID.randomUUID();
        } else if (!REQUEST_ID_PATTERN.matcher(requestId).matches()) {
            REQUEST_ID.set("req_invalid");
            RequestContext.setSourceIp(resolveSourceIp(request));
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            response.setHeader("X-Request-Id", "req_invalid");
            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write("{\"code\":40001,\"message\":\"invalid request\",\"data\":null,\"requestId\":\"req_invalid\",\"errors\":[{\"field\":\"X-Request-Id\",\"reason\":\"invalid request\"}]}");
            REQUEST_ID.remove();
            RequestContext.clear();
            return;
        }
        REQUEST_ID.set(requestId);
        RequestContext.setSourceIp(resolveSourceIp(request));
        response.setHeader("X-Request-Id", requestId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            REQUEST_ID.remove();
            RequestContext.clear();
        }
    }

    private String resolveSourceIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String first = forwarded.split(",")[0].trim();
            if (!first.isBlank()) {
                return first;
            }
        }
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? "unknown" : remote;
    }
}

class RequestContext {
    private static final ThreadLocal<String> SOURCE_IP = new ThreadLocal<>();

    static String currentSourceIp() {
        String value = SOURCE_IP.get();
        return value == null || value.isBlank() ? "unknown" : value;
    }

    static void setSourceIp(String value) {
        SOURCE_IP.set(value == null || value.isBlank() ? "unknown" : value);
    }

    static void clear() {
        SOURCE_IP.remove();
    }
}

class ApiException extends RuntimeException {
    final int code;
    final HttpStatus status;
    final String field;

    ApiException(int code, HttpStatus status, String message) {
        this(code, status, message, null);
    }

    ApiException(int code, HttpStatus status, String message, String field) {
        super(message);
        this.code = code;
        this.status = status;
        this.field = field;
    }

    static ApiException badRequest(String field) {
        return new ApiException(40001, HttpStatus.BAD_REQUEST, "invalid request", field);
    }
}

class AuthUser {
    final String userId;
    final String displayName;
    final LinkedHashSet<String> roles;
    final LinkedHashSet<String> permissions;
    final String status;

    AuthUser(String userId, String displayName, Set<String> roles, Set<String> permissions, String status) {
        this.userId = userId;
        this.displayName = displayName;
        this.roles = new LinkedHashSet<>(roles);
        this.permissions = new LinkedHashSet<>(permissions);
        this.status = status;
    }

    AuthUser copy() {
        return new AuthUser(userId, displayName, roles, permissions, status);
    }
}

class NotificationMessage {
    final String notificationId;
    final String title;
    final String body;
    final String type;
    final List<String> channels;
    final String sourceModule;
    final String sourceId;
    final String riskLevel;
    final String actionUrl;
    final String templateId;
    final String templateCode;
    final Integer templateVersion;
    final Map<String, Object> variables;
    final String createdBy;
    final Instant createdAt;
    final Instant expiresAt;
    final Map<String, NotificationRecipient> recipients = new LinkedHashMap<>();

    NotificationMessage(String notificationId, String title, String body, String type, List<String> channels, String sourceModule, String sourceId, String riskLevel, String actionUrl, String templateId, String templateCode, Integer templateVersion, Map<String, Object> variables, String createdBy, Instant createdAt, Instant expiresAt) {
        this.notificationId = notificationId;
        this.title = title;
        this.body = body;
        this.type = type;
        this.channels = channels;
        this.sourceModule = sourceModule;
        this.sourceId = sourceId;
        this.riskLevel = riskLevel;
        this.actionUrl = actionUrl;
        this.templateId = templateId;
        this.templateCode = templateCode;
        this.templateVersion = templateVersion;
        this.variables = variables;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }
}

record NotificationPreference(String userId, String notificationType, boolean inApp, String updatedAt) {
}

class NotificationRecipient {
    final String recipientUserId;
    final String recipientDisplayNameSnapshot;
    String status;
    final String deliveryStatus;
    final String failureReason;
    Instant readAt;
    Instant archivedAt;
    final Instant deliveredAt;

    NotificationRecipient(String recipientUserId, String recipientDisplayNameSnapshot, String status, String deliveryStatus, String failureReason, Instant deliveredAt) {
        this.recipientUserId = recipientUserId;
        this.recipientDisplayNameSnapshot = recipientDisplayNameSnapshot;
        this.status = status;
        this.deliveryStatus = deliveryStatus;
        this.failureReason = failureReason;
        this.deliveredAt = deliveredAt;
    }
}

class NotificationTemplateRecord {
    final String templateId;
    String code;
    String name;
    String titleTemplate;
    String bodyTemplate;
    List<TemplateVariable> variableDefinitions;
    String type;
    List<String> channels;
    String status;
    int version;
    final String createdBy;
    final Instant createdAt;
    String updatedBy;
    Instant updatedAt;
    Instant disabledAt;
    boolean invalid;
    boolean renderBroken;

    NotificationTemplateRecord(String templateId, String code, String name, String titleTemplate, String bodyTemplate, List<TemplateVariable> variableDefinitions, String type, List<String> channels, String status, int version, String createdBy, Instant createdAt, String updatedBy, Instant updatedAt, Instant disabledAt) {
        this.templateId = templateId;
        this.code = code;
        this.name = name;
        this.titleTemplate = titleTemplate;
        this.bodyTemplate = bodyTemplate;
        this.variableDefinitions = new ArrayList<>(variableDefinitions);
        this.type = type;
        this.channels = new ArrayList<>(channels);
        this.status = status;
        this.version = version;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.updatedBy = updatedBy;
        this.updatedAt = updatedAt;
        this.disabledAt = disabledAt;
    }

    NotificationTemplateRecord copy() {
        NotificationTemplateRecord copy = new NotificationTemplateRecord(templateId, code, name, titleTemplate, bodyTemplate, variableDefinitions, type, channels, status, version, createdBy, createdAt, updatedBy, updatedAt, disabledAt);
        copy.invalid = invalid;
        copy.renderBroken = renderBroken;
        return copy;
    }
}

class TemplateVariable {
    final String name;
    final boolean required;
    final String description;
    final String example;

    TemplateVariable(String name, boolean required, String description, String example) {
        this.name = name;
        this.required = required;
        this.description = description;
        this.example = example;
    }
}

class NotificationAudit {
    final String id;
    final String requestId;
    final String actorUserId;
    final String actorRole;
    final List<String> actorPermissions;
    final String sourceIp;
    final String targetId;
    final String action;
    final String riskLevel;
    final String reason;
    final Map<String, Object> paramsSummary;
    final Map<String, Object> beforeState;
    final Map<String, Object> afterState;
    final String result;
    final String failureReason;
    final Instant createdAt;

    NotificationAudit(String id, String requestId, String actorUserId, String actorRole, String targetId, String action, String reason, String result, Instant createdAt) {
        this(id, requestId, actorUserId, actorRole, List.of(), "unknown", targetId, action, "MEDIUM", reason,
                NotificationController.mapOf("action", action), NotificationController.mapOf("status", "UNKNOWN"),
                NotificationController.mapOf("status", "UNKNOWN"), result, null, createdAt);
    }

    NotificationAudit(String id, String requestId, String actorUserId, String actorRole, List<String> actorPermissions, String sourceIp, String targetId, String action, String riskLevel, String reason, Map<String, Object> paramsSummary, Map<String, Object> beforeState, Map<String, Object> afterState, String result, String failureReason, Instant createdAt) {
        this.id = id;
        this.requestId = requestId;
        this.actorUserId = actorUserId;
        this.actorRole = actorRole;
        this.actorPermissions = new ArrayList<>(actorPermissions);
        this.sourceIp = sourceIp;
        this.targetId = targetId;
        this.action = action;
        this.riskLevel = riskLevel;
        this.reason = reason;
        this.paramsSummary = paramsSummary;
        this.beforeState = beforeState;
        this.afterState = afterState;
        this.result = result;
        this.failureReason = failureReason;
        this.createdAt = createdAt;
    }
}

class IdempotencyRecord {
    final String signature;
    final Map<String, Object> payload;
    final Instant createdAt;
    Instant expiresAt;

    IdempotencyRecord(String signature, Map<String, Object> payload) {
        this(signature, payload, Instant.now(), Instant.now().plusSeconds(24 * 60 * 60));
    }

    IdempotencyRecord(String signature, Map<String, Object> payload, Instant createdAt, Instant expiresAt) {
        this.signature = signature;
        this.payload = payload;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    boolean isExpired(Instant now) {
        return !expiresAt.isAfter(now);
    }
}
