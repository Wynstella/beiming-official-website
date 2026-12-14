package cn.beiming.core;

import java.util.Optional;

/**
 * 成员号 → 账号 ID 的只读查询，静态持有者形态（2026-12-14）。
 *
 * <p>为什么不是 bean 注入：这是**后序模块（dm）查前序模块（profile）**的典型形状。
 * 2026-12-14 01:30 给私信补对方显示名时，`core.AccountDisplayNameLookup` 用
 * {@code ObjectProvider<...>} 参数注入并在构造器里 {@code getIfAvailable()}，
 * 容器启动直接成环、连挂四轮。同一个坑不踩第二次，所以这里从一开始就走持有者：
 * {@code dm} 的构造器**不声明任何与 profile 相关的参数**，只读 {@link #get()}。
 *
 * <p>写入方：{@code ProfileModule} 的 {@code @Bean} 里 {@code install(...)}，
 * 与 {@link AccountDisplayNameHolder} 保持同一形状。
 *
 * <p>用法约束不变：调用方必须先把 {@code memberId} 翻成 {@code userId}，
 * 翻不到就 404 拒绝。**绝不把未知字符串当 userId 直接建会话**——那会凭空造出
 * 一条双方都不存在的脏会话（2026-12-14 实测复现过，已清理）。
 */
public final class MemberAccountHolder {

    /** 成员号 → 账号 ID。未安装时返回空，不抛异常。 */
    @FunctionalInterface
    public interface Lookup {
        Optional<String> userIdOfMember(String memberId);
    }

    private static volatile Lookup lookup;

    private MemberAccountHolder() {
    }

    /** 由 profile 模块在启动时安装。重复安装以最后一次为准（测试里换桩用得上）。 */
    public static void install(Lookup instance) {
        lookup = instance;
    }

    /**
     * 按成员编号查账号 ID。
     *
     * @return 账号 ID；没有该成员档案、或持有者尚未安装时返回 {@link Optional#empty()}
     */
    public static Optional<String> userIdOfMember(String memberId) {
        Lookup current = lookup;
        if (current == null || memberId == null || memberId.isBlank()) {
            return Optional.empty();
        }
        return current.userIdOfMember(memberId);
    }
}
