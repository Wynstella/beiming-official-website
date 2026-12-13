package cn.beiming.auth;

import cn.beiming.core.AccountAvatarStore;
import cn.beiming.core.AccountDisplayNameLookup;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 账号级头像的存储实现（auth 侧，写 {@code auth_users.avatar_url}）。
 *
 * <p>为什么放在 auth：{@code auth_users} 这张表归 auth 所有，profile 模块不能碰；
 * 而个人档案页的头像属于账号，注册用户（{@code PENDING_PROFILE}、没有成员档案）
 * 也要能设置，所以由 auth 提供实现、profile 通过 {@link AccountAvatarStore} 契约使用。
 *
 * <p>无数据库（内存模式）时不做持久化：这类环境重启后不留状态，头像地址会丢，
 * 但不会有「库里有地址、磁盘没文件」的永久图裂。
 */
@Configuration
class AuthAccountAvatarConfig {

    @Bean
    @ConditionalOnMissingBean(AccountAvatarStore.class)
    AccountAvatarStore accountAvatarStore(ObjectProvider<JdbcTemplate> jdbcProvider) {
        return new JdbcAccountAvatarStore(jdbcProvider.getIfAvailable());
    }
}

class JdbcAccountAvatarStore implements AccountAvatarStore {

    private final JdbcTemplate jdbc;

    JdbcAccountAvatarStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String avatarUrlOf(String userId) {
        if (jdbc == null || userId == null) {
            return null;
        }
        List<String> rows = jdbc.queryForList(
                "SELECT avatar_url FROM auth_users WHERE user_id = ?", String.class, userId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    @Override
    public void saveAvatarUrl(String userId, String url) {
        if (jdbc == null || userId == null) {
            return;
        }
        jdbc.update(
                "UPDATE auth_users SET avatar_url = ?, updated_at = ? WHERE user_id = ?",
                url, OffsetDateTime.now(ZoneOffset.UTC), userId);
    }
}

/**
 * 账号显示名的兜底实现（auth 侧读 {@code auth_users.display_name}）。
 *
 * <p>为什么必须有兜底：私信会话里的对方常常是<b>没建成员档案</b>的账号
 * （管理员、刚注册的人），profile 那边查不到快照名，就会回落成 {@code null}，
 * 页面只能甩一串 {@code usr_a763}。{@code auth_users.display_name} 是每个账号都有的人名，
 * 拿它兜底，最差也能显示「admin」而不是一串主键。
 *
 * <p>装配顺序按 Spring 的 {@code @Bean} 声明顺序：本类在 profile 之前装，
 * profile 那个更精确（用档案快照名）的实现随后覆盖掉它。谁最后装谁生效。
 */
@Configuration
class AuthAccountDisplayNameConfig {

    @Bean
    AccountDisplayNameLookup accountDisplayNameLookupFromAuth(ObjectProvider<JdbcTemplate> jdbcProvider) {
        JdbcTemplate jdbc = jdbcProvider.getIfAvailable();
        AccountDisplayNameLookup impl = userId -> {
            if (userId == null || jdbc == null) return java.util.Optional.empty();
            java.util.List<String> names = jdbc.queryForList(
                    "SELECT display_name FROM auth_users WHERE user_id = ?", String.class, userId);
            if (names.isEmpty()) return java.util.Optional.empty();
            String name = names.get(0);
            return java.util.Optional.ofNullable(name).filter(v -> !v.isBlank());
        };
        cn.beiming.core.AccountDisplayNameHolder.install(
                userId -> impl.displayNameOf(userId).orElse(null));
        return impl;
    }
}
