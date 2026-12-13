package cn.beiming.core;

import java.util.Optional;

/**
 * 账号 → 显示名的跨模块只读契约（2026-12-14）。
 *
 * <p>问题背景：私信会话、工单消息里作者只带 {@code userId}（{@code usr_xxx}），
 * 前端要显示人名就得自己去翻成员名录；而公开成员名录**按契约禁止**下发 {@code userId}
 * （{@code BusinessCoreProfileContractCases.publicMemberListContract} 明确断言不得出现），
 * 两边永远对不上，页面只能甩一串 {@code usr_a763…}。
 *
 * <p>所以把「按 userId 查显示名」收成一个只读方法：由 profile 实现（它持有账号快照），
 * 供 dm / community 这类只拿到 userId 的模块查询。本接口不给成员号、不给状态、不给任何写入能力，
 * 只回答「这个人叫什么」。
 *
 * <p>与 {@link MemberLookup} / {@link MinecraftBindingLookup} 同理放在 core：
 * 各模块源码边界扫描禁止出现跨模块包名。
 */
public interface AccountDisplayNameLookup {

    /**
     * 按账号 ID 查显示名。
     *
     * @param userId auth 的用户 ID
     * @return 显示名；账号不存在或没有名字返回 {@link Optional#empty()}（不抛异常）
     */
    Optional<String> displayNameOf(String userId);
}
