package cn.beiming.follows.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public class PostgresFollowsPersistence implements FollowsPersistence {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public PostgresFollowsPersistence(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<FollowRecord> loadFollows() {
        return jdbc.query("""
                SELECT follow_id, follower_user_id, follower_member_id, followee_user_id, followee_member_id, created_at
                FROM follows
                ORDER BY created_at DESC
                """, (rs, index) -> new FollowRecord(
                rs.getString("follow_id"),
                rs.getString("follower_user_id"),
                rs.getString("follower_member_id"),
                rs.getString("followee_user_id"),
                rs.getString("followee_member_id"),
                rs.getTimestamp("created_at") == null ? null : rs.getTimestamp("created_at").toInstant()));
    }

    @Override
    public Map<String, Object> replayIdempotency(String actorUserId, String scope, String idempotencyKey, String fingerprint) {
        if (idempotencyKey == null) {
            return null;
        }
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT request_fingerprint, response_body::text AS response_body
                FROM app_idempotency_records
                WHERE actor_user_id = ? AND scope = ? AND idempotency_key = ?
                """, actorUserId, scope, idempotencyKey);
        if (rows.isEmpty()) {
            return null;
        }
        String storedFingerprint = Objects.toString(rows.getFirst().get("request_fingerprint"), null);
        if (!Objects.equals(storedFingerprint, fingerprint)) {
            throw new FollowsIdempotencyConflict("idempotency conflict");
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> envelope = objectMapper.readValue(Objects.toString(rows.getFirst().get("response_body")), Map.class);
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) envelope.get("data");
            return data;
        } catch (Exception exception) {
            throw new IllegalStateException("failed to parse follows idempotency response", exception);
        }
    }

    @Override
    @Transactional
    public void insertFollow(HttpServletRequest request, FollowRecord follow, String actorRole, String scope, String action,
                             String reason, String idempotencyKey, String fingerprint, String auditReason,
                             Map<String, Object> responseData) {
        jdbc.update("""
                INSERT INTO follows (follow_id, follower_user_id, follower_member_id, followee_user_id, followee_member_id, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (follower_user_id, followee_user_id) DO NOTHING
                """, follow.followId, follow.followerUserId, follow.followerMemberId, follow.followeeUserId,
                follow.followeeMemberId, Timestamp.from(follow.createdAt));
        // 幂等行和业务行同事务：写入失败时整笔回滚，不留「关系建了但没有幂等记录」。
        if (idempotencyKey != null) {
            insertIdempotency(follow.followerUserId, scope, idempotencyKey, fingerprint, 200, responseData);
        }
        insertAudit(request, follow.followerUserId, actorRole, follow.followeeMemberId, action,
                null, "ACTIVE", follow.followeeUserId, reason, auditReason);
        insertRequestLog(request, follow.followerUserId, 200);
    }

    @Override
    @Transactional
    public void deleteFollow(HttpServletRequest request, FollowRecord follow, String actorRole, String scope, String action,
                             String reason, String idempotencyKey, String fingerprint, String auditReason,
                             Map<String, Object> responseData) {
        jdbc.update("DELETE FROM follows WHERE follower_user_id = ? AND followee_user_id = ?",
                follow.followerUserId, follow.followeeUserId);
        if (idempotencyKey != null) {
            insertIdempotency(follow.followerUserId, scope, idempotencyKey, fingerprint, 200, responseData);
        }
        insertAudit(request, follow.followerUserId, actorRole, follow.followeeMemberId, action,
                "ACTIVE", "CANCELED", follow.followeeUserId, reason, auditReason);
        insertRequestLog(request, follow.followerUserId, 200);
    }

    /** 幂等行；与业务写同事务（调用方已 @Transactional）。 */
    private void insertIdempotency(String actorUserId, String scope, String idempotencyKey, String fingerprint,
                                   int responseCode, Map<String, Object> responseData) {
        try {
            String envelope = objectMapper.writeValueAsString(Map.of("code", 0, "message", "ok", "data", responseData));
            jdbc.update("""
                    INSERT INTO app_idempotency_records (id, actor_user_id, scope, idempotency_key, request_fingerprint, response_code, response_body, created_at, expires_at)
                    VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), now(), now() + interval '24 hours')
                    ON CONFLICT (actor_user_id, scope, idempotency_key) DO NOTHING
                    """, UUID.randomUUID(), actorUserId, scope, idempotencyKey,
                    fingerprint == null ? "" : fingerprint, responseCode, envelope);
        } catch (Exception exception) {
            throw new IllegalStateException("failed to write follows idempotency record", exception);
        }
    }

    @Override
    public void deleteAll() {
        jdbc.update("DELETE FROM follows");
    }

    private void insertAudit(HttpServletRequest request, String actorUserId, String actorRole, String targetId,
                             String action, String beforeStatus, String afterStatus, String targetOwner,
                             String reason, String auditReason) {
        try {
            String summary = objectMapper.writeValueAsString(Map.of(
                    "action", action,
                    "followerUserId", actorUserId,
                    "followeeUserId", targetOwner == null ? "" : targetOwner,
                    "reason", reason == null ? "" : reason));
            String before = beforeStatus == null ? null : objectMapper.writeValueAsString(Map.of("status", beforeStatus));
            String after = objectMapper.writeValueAsString(Map.of("status", afterStatus));
            jdbc.update("""
                    INSERT INTO app_audit_logs (id, request_id, actor_user_id, actor_role, actor_permissions, source_ip,
                        target_type, target_id, action, risk_level, reason, params_summary, before_state, after_state,
                        result, failure_reason, created_at)
                    VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?, 'FOLLOW', ?, ?, 'LOW', ?, CAST(? AS jsonb),
                        CAST(? AS jsonb), CAST(? AS jsonb), 'SUCCESS', NULL, now())
                    """, UUID.randomUUID(), requestId(request), actorUserId,
                    actorRole == null ? "USER" : actorRole, "[]", sourceIp(request),
                    targetId, action, auditReason == null ? reason : auditReason,
                    summary, before, after);
        } catch (Exception exception) {
            throw new IllegalStateException("failed to write follows audit", exception);
        }
    }

    private void insertRequestLog(HttpServletRequest request, String actorUserId, int responseCode) {
        jdbc.update("""
                INSERT INTO app_request_logs (id, request_id, method, path, actor_user_id, source_ip, response_code, result, failure_reason, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'SUCCESS', NULL, now())
                ON CONFLICT (request_id) DO NOTHING
                """, UUID.randomUUID(), requestId(request), request.getMethod(), request.getRequestURI(),
                actorUserId, sourceIp(request), responseCode);
    }

    private String requestId(HttpServletRequest request) {
        Object value = request.getAttribute("requestId");
        return value == null || value.toString().isBlank()
                ? Objects.toString(request.getHeader("X-Request-Id"), "req-" + UUID.randomUUID())
                : value.toString();
    }

    private String sourceIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
