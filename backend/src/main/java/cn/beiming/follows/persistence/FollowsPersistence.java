package cn.beiming.follows.persistence;

import jakarta.servlet.http.HttpServletRequest;

import java.util.List;
import java.util.Map;

/**
 * 关注关系（follows）持久化接口：读回 + 写 + 幂等重放 + 审计/请求日志同事务。
 *
 * <p>表结构见 V52__create_follows_table.sql；公共表 app_audit_logs / app_idempotency_records /
 * app_request_logs 已在 V1 建立。写接口必须把 follows 行、审计、幂等记录和请求日志同事务提交。
 */
public interface FollowsPersistence {

    /** 读回全部关注关系。Noop 模式返回空集合，不能返回 null。 */
    List<FollowRecord> loadFollows();

    /**
     * 幂等重放：同一操作者、同一作用域、同一幂等键已有记录时返回首次响应的 data 部分；
     * 请求指纹不同抛 {@link FollowsIdempotencyConflict}（由调用方映射 409/49972）。
     */
    Map<String, Object> replayIdempotency(String actorUserId, String scope, String idempotencyKey, String fingerprint);

    /**
     * 写入一条关注关系；业务行、审计、请求日志和幂等记录（带幂等键时）必须同事务提交。
     * 任一写入失败都要回滚，不能留下「关系建了但没审计」的状态。
     */
    void insertFollow(HttpServletRequest request, FollowRecord follow, String actorRole, String scope, String action,
                      String reason, String idempotencyKey, String fingerprint, String auditReason,
                      Map<String, Object> responseData);

    /** 删除一条关注关系；业务行、审计、请求日志和幂等记录（带幂等键时）同事务提交。 */
    void deleteFollow(HttpServletRequest request, FollowRecord follow, String actorRole, String scope, String action,
                      String reason, String idempotencyKey, String fingerprint, String auditReason,
                      Map<String, Object> responseData);

    /** 测试/运维辅助：清空。 */
    void deleteAll();

}
