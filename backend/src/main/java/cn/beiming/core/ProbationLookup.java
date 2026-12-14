package cn.beiming.core;

import java.time.Instant;
import java.util.Optional;

/**
 * 账号 → 观察期转正结果的跨模块只读契约（2026-12-14）。
 *
 * <p>「观察期满 3 周转正」这份数据属于 whitelist：状态机、判定接口、审计都在那边。
 * exam 的阅卷人申请需要知道「这个人转正了没有」，但**不能直接读
 * {@code whitelist_applications} 表**——跨模块读别人的表会绕开对方的鉴权与状态机，
 * 也让 exam 的测试上下文必须装配 whitelist 的表才能启动。
 *
 * <p>按 {@link MemberLookup} 的同一套做法收成一个只读方法：由 whitelist 实现，供其他模块查询。
 * 本接口不暴露写入能力，也不含审核意见、内部备注这类私有字段——查得到就说明已转正，
 * 查不到就是没转正（未通过、观察中、或从未申请）。
 */
public interface ProbationLookup {

    /**
     * 查询该账号是否已完成观察期转正。
     *
     * @param userId auth 的用户 ID
     * @return 已转正时返回转正时间和对应的白名单申请号；否则 {@link Optional#empty()}
     *         （不抛异常——没转正是正常状态，不是错误）
     */
    Optional<Passed> passedProbationOf(String userId);

    /** 转正事实：申请号 + 判定时间。只给这两个字段，不给审核意见。 */
    record Passed(String whitelistApplicationId, Instant decidedAt) {
    }
}
