package cn.beiming.engagement.persistence;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Map;

public interface ChangelogPersistence {
    Map<String, Object> replay(String actorUserId, String scope, String idempotencyKey, String fingerprint);

    void persistWrite(HttpServletRequest request, String actorUserId, String actorRole, String scope, String action,
                      String targetType, String targetId, String riskLevel, String beforeStatus, String afterStatus,
                      String reason, String idempotencyKey, String fingerprint, Map<String, Object> snapshot,
                      Map<String, Object> responseBody, int responseCode);

    Map<String, Object> counts();

    /**
     * 启动时把已有版本读回内存。
     *
     * 写侧一直是通的（persistWrite → upsertRelease），但模块启动不读回来，
     * 结果就是「库里明明有，重启后接口一条都看不到」——
     * guide 当初也是这个病，靠 hydrate 治的。
     *
     * 默认返回空列表：Noop 实现（没有 JdbcTemplate 的环境）不需要实现它。
     */
    default java.util.List<Map<String, Object>> loadReleases() {
        return java.util.List.of();
    }
}
