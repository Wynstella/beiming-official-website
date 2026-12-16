package cn.beiming.core;

import java.util.Optional;
import java.util.Set;

/**
 * 账号快照的跨模块只读契约（2026-12-16）。
 *
 * <p>为什么需要：profile 在白名单通过后建档时要取「这个账号真实是谁」——
 * 显示名、auth 状态、角色和 Minecraft 绑定。此前 profile 的
 * {@code ProfileAuthContextProvider.targetUser} 只有内存测试桩，真实 userId 落到
 * {@code defaultTarget()}：用 userId 拼出 {@code Usr 9d755960-…} 当 displayName，
 * 再用 {@code UUID.nameUUIDFromBytes(userId)} 编一个 MC UUID。后果是每个真实玩家
 * 审核通过后，公开成员名录与个人档案都是占位名和假 MC 身份。
 *
 * <p>方向固定为 profile 读 auth（auth 不反向依赖 profile），按 core 的惯例只暴露
 * 只读快照：auth 实现、profile 消费。各模块源码边界扫描禁止跨模块包名。
 */
public interface AuthUserSnapshotLookup {

    /**
     * 账号快照。只带下游建档需要的字段，不暴露密码哈希、邮箱、会话等敏感信息。
     *
     * @param userId        auth 用户 ID
     * @param username      登录名
     * @param displayName   展示名（auth_users.display_name）
     * @param status        auth 账号状态（PENDING_PROFILE / ACTIVE / …）
     * @param roles         角色集合
     * @param minecraftId   已绑定的 Minecraft ID；未绑定为 {@code null}
     * @param minecraftUuid 已绑定的 Minecraft UUID；未绑定为 {@code null}
     * @param verifiedAt    MC 绑定验证时间（ISO-8601 字符串，可为 {@code null}）
     * @param bindingSource MC 绑定来源（MANUAL_VERIFICATION 等，可为 {@code null}）
     */
    record Snapshot(String userId, String username, String displayName, String status, Set<String> roles,
                    String minecraftId, String minecraftUuid, String verifiedAt, String bindingSource) {
    }

    /**
     * 按账号 ID 取快照。
     *
     * @return 账号存在时返回快照；不存在返回 {@link Optional#empty()}（不抛异常）
     */
    Optional<Snapshot> findByUserId(String userId);
}
