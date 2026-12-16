package cn.beiming.core;

import java.util.Optional;

/**
 * 账号 → 成员档案（编号 + 状态）的跨模块只读契约（2026-12-16）。
 *
 * <p>为什么不能复用 {@link MemberLookup}：后者只返回成员号，且注释约定「查得到成员号
 * 就意味着已完成建档激活」。但 onboarding / exam 需要知道的是**档案状态**
 * （ACTIVE / INACTIVE / REMOVED / PENDING_ACTIVATION…）：
 * <ul>
 *   <li>onboarding 的 {@code next()} 要靠 {@code ACTIVE}/{@code INACTIVE} 判 MEMBER_EXISTS，
 *       已通过白名单的人不能再被告知去考试或重新走准入流程；</li>
 *   <li>exam 要靠状态拦「成员已激活不能考试」（409/43911），并区分 REMOVED 重考；</li>
 *   <li>{@code profileSummary} 要用真实 {@code mem_*} 编号，不再是 {@code member-} + userId 拼接。</li>
 * </ul>
 *
 * <p>真实会话路径此前把 profileStatus 恒写 {@code null}（只有测试桩 token 才带值），
 * 于是这些分支在真实用户身上永远走不到。本契约由 profile 实现（{@code ProfileStore}），
 * 下游经 {@code ObjectProvider<MemberStatusLookup>} 可选消费：切片测试未装配 profile 时
 * 取不到实现，按「没有档案」处理，不影响既有桩 token 路径。
 */
public interface MemberStatusLookup {

    /**
     * 账号对应的成员档案状态。
     *
     * @param memberId 成员编号（mem_*）
     * @param status   档案状态（ACTIVE / INACTIVE / REMOVED / PENDING_ACTIVATION / ARCHIVED）
     */
    record MemberStatus(String memberId, String status) {
    }

    /**
     * 按账号 ID 查成员档案状态。
     *
     * @return 有档案时返回编号与状态；未建档返回 {@link Optional#empty()}（不抛异常）
     */
    Optional<MemberStatus> statusOf(String userId);
}
