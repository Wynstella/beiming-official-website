package cn.beiming.follows.persistence;

import jakarta.servlet.http.HttpServletRequest;

import java.util.List;
import java.util.Map;

public class NoopFollowsPersistence implements FollowsPersistence {

    @Override
    public List<FollowRecord> loadFollows() {
        return List.of();
    }

    @Override
    public Map<String, Object> replayIdempotency(String actorUserId, String scope, String idempotencyKey, String fingerprint) {
        return null;
    }

    @Override
    public void insertFollow(HttpServletRequest request, FollowRecord follow, String actorRole, String scope, String action,
                             String reason, String idempotencyKey, String fingerprint, String auditReason,
                             Map<String, Object> responseData) {
    }

    @Override
    public void deleteFollow(HttpServletRequest request, FollowRecord follow, String actorRole, String scope, String action,
                             String reason, String idempotencyKey, String fingerprint, String auditReason,
                             Map<String, Object> responseData) {
    }

    @Override
    public void deleteAll() {
    }
}
