package cn.beiming.core;

import java.util.function.Function;

/**
 * {@link AccountDisplayNameLookup} 的静态持有者（2026-12-14）。
 *
 * <p>为什么不直接注入：跨模块只读契约一旦进 {@code @Bean} 方法参数，Spring 就会在
 * **bean 定义图**上记一条边，`ObjectProvider` / `Supplier` / `ApplicationContext` 参数都救不了——
 * 环上只要有一跳是构造器注入，容器启动就报
 * {@code The dependencies of some of the beans ... form a cycle}。
 * 静态持有者不参与 bean 图，写入端在实现模块的 {@code @Bean} 里 {@code install}，读端只拿 {@code get}。
 */
public final class AccountDisplayNameHolder {

    private static volatile Function<String, String> lookup;

    private AccountDisplayNameHolder() {
    }

    /** 由 profile 在装配时写入。可重复调用，后者覆盖前者。 */
    public static void install(Function<String, String> resolver) {
        lookup = resolver;
    }

    /** 读端用：没装配时返回 null，调用方自己决定怎么显示。 */
    public static String displayNameOf(String userId) {
        Function<String, String> resolver = lookup;
        return resolver == null || userId == null ? null : resolver.apply(userId);
    }
}
