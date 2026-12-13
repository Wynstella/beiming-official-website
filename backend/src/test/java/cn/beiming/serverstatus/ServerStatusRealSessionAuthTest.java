package cn.beiming.serverstatus;

import cn.beiming.core.AuthSessionResolver;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 2026-12-13：server-status 的鉴权桩原来只认 owner-token 这类测试令牌，
 * 真实登录拿到的 ses_* 全判 41001 invalid session —— 后台线路/采集源录不进去，
 * 状态页永远 lines: []。这里锁住三条：桩优先、真实会话能解出角色、认不出仍然 41001。
 */
class ServerStatusRealSessionAuthTest {

    private static TestAuthContextProvider provider(AuthSessionResolver resolver) {
        DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
        if (resolver != null) factory.registerSingleton("authSessionResolver", resolver);
        return new TestAuthContextProvider(factory.getBeanProvider(AuthSessionResolver.class));
    }

    @Test
    void stubTokenStillWinsSoExistingContractTestsKeepTheirRoles() {
        TestAuthContextProvider provider = provider(authorization -> null);
        provider.reset();

        assertThat(provider.current("Bearer owner-token").roles).containsExactly("OWNER");
        assertThat(provider.current("Bearer helper-token").roles).containsExactly("HELPER");
    }

    @Test
    void realSessionTokenResolvesRoleFromCoreResolver() {
        AuthSessionResolver resolver = authorization ->
                "Bearer ses_real".equals(authorization)
                        ? new AuthSessionResolver.ResolvedSession("usr_real", "real", "ADMIN", List.of(), Map.of(), "真管理员")
                        : null;

        TestAuthContextProvider provider = provider(resolver);
        provider.reset();

        AuthUser user = provider.requireAny("Bearer ses_real", "ADMIN", "OWNER");
        assertThat(user.userId).isEqualTo("usr_real");
        assertThat(user.roles).isEqualTo(Set.of("ADMIN"));
    }

    @Test
    void unknownTokenIsStillUnauthorized() {
        TestAuthContextProvider provider = provider(authorization -> null);
        provider.reset();

        assertThatThrownBy(() -> provider.current("Bearer ses_unknown"))
                .isInstanceOf(ServerStatusException.class)
                .extracting("code").isEqualTo(41001);
    }

    @Test
    void missingAuthorizationHeaderIsNotAuthenticated() {
        TestAuthContextProvider provider = provider(authorization -> null);
        provider.reset();

        assertThatThrownBy(() -> provider.current(null))
                .isInstanceOf(ServerStatusException.class)
                .extracting("code").isEqualTo(41000);
    }
}
