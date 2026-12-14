package cn.beiming.auth;

import cn.beiming.core.BusinessCoreServiceApplication;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 账号展示 ID（{@code 干支年-4位序号}）的契约测试。
 *
 * <p>口径来自花蝉 2026-12-02：「2026 年第一个注册的账号 = 丙午-0001，按注册顺序编号」。
 *
 * <p>这里刻意查库而不只看 HTTP：`public_id` 必须真的落在 `auth_users` 上，
 * 否则重启后 /me 会退回 `usr_<uuid>`——本项目已复发过多次的「写了但读不回」。
 */
@SpringBootTest(
        classes = BusinessCoreServiceApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "beiming.business-core.test-control-headers.enabled=true",
                "spring.autoconfigure.exclude=",
                "spring.flyway.enabled=true"
        }
)
@Testcontainers
class AuthPublicIdContractTest {
    static {
        System.setProperty("api.version", System.getProperty("api.version", "1.40"));
    }

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("beiming_public_id")
            .withUsername("beiming")
            .withPassword("beiming");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.enabled", () -> "true");
    }

    @LocalServerPort
    int port;

    @Autowired
    AuthStore store;

    /** nextPublicIdSeq 只实现在持久化层（AuthPostgresPersistence），AuthStore 上不暴露。 */
    @Autowired
    AuthPersistence persistence;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ObjectMapper mapper;

    /** 干支公式必须对得上真实年份：2024 甲辰、2025 乙巳、2026 丙午。 */
    @Test
    void ganzhiFollowsSixtyYearCycle() {
        assertThat(AuthStore.ganzhiYear(2024)).isEqualTo("甲辰");
        assertThat(AuthStore.ganzhiYear(2025)).isEqualTo("乙巳");
        assertThat(AuthStore.ganzhiYear(2026)).isEqualTo("丙午");
    }

    /** 同年内两个账号依次拿 0001 / 0002；格式必须是干支 + 4 位数字。 */
    @Test
    void sequentialNumbersInSameYear() {
        store.reset();
        store.seedUser("id-a", "Password12345", java.util.Set.of("USER"), java.util.Set.of(), "ACTIVE");
        store.seedUser("id-b", "Password12345", java.util.Set.of("USER"), java.util.Set.of(), "ACTIVE");

        List<String> ids = jdbc.queryForList(
                "SELECT public_id FROM auth_users WHERE username IN ('id-a','id-b') ORDER BY public_id",
                String.class);
        assertThat(ids).hasSize(2);
        assertThat(ids.get(0)).matches("^丙午-\\d{4}$").endsWith("-0001");
        assertThat(ids.get(1)).matches("^丙午-\\d{4}$").endsWith("-0002");
    }

    /**
     * 计数器分配到的号被占用时必须跳过，不能撞唯一索引。
     *
     * <p>2026-12-14 事故：V27 迁移把计数器主键写成裸干支「丙午」，运行时用的是「丙午-」，
     * 两边对不上 → 运行时新建一行从 1 起算 → 拿到 丙午-0001（huachan 已占）→
     * 撞 {@code uq_auth_users_public_id} → 被兜底处理器包成 50000。
     *
     * <p>这里直接模拟「计数器停在 1、但 0001 已被占」的现场，断言下一号跳到 0002。
     */
    @Test
    void skipsAlreadyTakenSequence() {
        store.reset();
        store.seedUser("taken-owner", "Password12345", java.util.Set.of("USER"), java.util.Set.of(), "ACTIVE");
        // 手工把 seed 号改成正式段里的 0001，制造「被占用」现场
        jdbc.update("UPDATE auth_users SET public_id = '丙午-0001' WHERE username = 'taken-owner'");
        // 计数器同时重置到 1 —— 下一个分配本来会拿到 0001
        jdbc.update("DELETE FROM auth_public_id_counters");
        jdbc.update("INSERT INTO auth_public_id_counters (prefix, last_seq) VALUES ('丙午-', 1)");

        int allocated = persistence.nextPublicIdSeq("丙午-");
        assertThat(allocated).as("0001 已被占用，分配器必须跳过它").isEqualTo(2);

        String second = jdbc.queryForObject(
                "SELECT public_id FROM auth_users WHERE username = 'taken-owner'", String.class);
        assertThat(second).isEqualTo("丙午-0001");
    }

    /** 迁移 V25 回填后不允许有 NULL，也不允许重号。 */
    @Test
    void migrationBackfillsEveryAccountWithoutDuplicates() {
        store.reset();
        store.seedUser("mig-a", "Password12345", java.util.Set.of("USER"), java.util.Set.of(), "ACTIVE");
        store.seedUser("mig-b", "Password12345", java.util.Set.of("USER"), java.util.Set.of(), "ACTIVE");

        Integer missing = jdbc.queryForObject(
                "SELECT COUNT(*) FROM auth_users WHERE public_id IS NULL", Integer.class);
        assertThat(missing).isZero();

        Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM auth_users", Integer.class);
        Integer distinct = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT public_id) FROM auth_users", Integer.class);
        assertThat(distinct).isEqualTo(total);
    }

    /** 登录后的 /me 必须带 publicId，且与库里一致（不是现编的）。 */
    @Test
    void meReturnsPersistedPublicId() throws Exception {
        store.reset();
        store.seedUser("show-id", "Password12345", java.util.Set.of("USER"), java.util.Set.of(), "ACTIVE");
        String expected = jdbc.queryForObject(
                "SELECT public_id FROM auth_users WHERE username = 'show-id'", String.class);
        assertThat(expected).isNotNull();

        TestRestTemplate rest = new TestRestTemplate();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        Map<String, String> login = new HashMap<>();
        login.put("username", "show-id");
        login.put("password", "Password12345");
        ResponseEntity<String> token = rest.exchange(
                url("/api/v1/auth/login"), HttpMethod.POST, new HttpEntity<>(login, headers), String.class);
        assertThat(token.getStatusCode().is2xxSuccessful())
                .as("login body: %s", token.getBody()).isTrue();
        String accessToken = mapper.readTree(token.getBody()).path("data").path("accessToken").asText();

        HttpHeaders auth = new HttpHeaders();
        auth.setBearerAuth(accessToken);
        ResponseEntity<String> me = rest.exchange(
                url("/api/v1/auth/me"), HttpMethod.GET, new HttpEntity<>(auth), String.class);
        assertThat(me.getStatusCode().is2xxSuccessful()).isTrue();
        JsonNode user = mapper.readTree(me.getBody()).path("data");
        assertThat(user.path("publicId").asText()).isEqualTo(expected);
        assertThat(user.path("id").asText()).startsWith("usr_");
    }

    /** 农历年以春节为界：2026 年 2 月 17 日是丙午年正月初一，前一天还属乙巳年。 */
    @Test
    void lunarYearFollowsSpringFestival() {
        assertThat(LunarYear.of(java.time.LocalDate.of(2026, 2, 16))).isEqualTo(2025);
        assertThat(LunarYear.ganzhi(LunarYear.of(java.time.LocalDate.of(2026, 2, 16)))).isEqualTo("乙巳");
        assertThat(LunarYear.of(java.time.LocalDate.of(2026, 2, 17))).isEqualTo(2026);
        assertThat(LunarYear.ganzhi(LunarYear.of(java.time.LocalDate.of(2026, 2, 17)))).isEqualTo("丙午");
        // 2025 春节是 1 月 29 日，同样前一天仍是上一年
        assertThat(LunarYear.of(java.time.LocalDate.of(2025, 1, 28))).isEqualTo(2024);
        assertThat(LunarYear.of(java.time.LocalDate.of(2025, 1, 29))).isEqualTo(2025);
    }

    /** 回填脚本可重跑，且真的按农历年算：春节前注册的账号应落进上一年。 */
    @Test
    void backfillScriptRecomputesByLunarYear() throws Exception {
        store.reset();
        store.seedUser("lunar-a", "Password12345", java.util.Set.of("USER"), java.util.Set.of(), "ACTIVE");
        jdbc.update("UPDATE auth_users SET created_at = TIMESTAMPTZ '2026-02-10T03:00:00Z' WHERE username = 'lunar-a'");

        try (var connection = jdbc.getDataSource().getConnection()) {
            org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(
                    connection, new org.springframework.core.io.FileSystemResource("../scripts/backfill-public-id.sql"));
        }

        String id = jdbc.queryForObject(
                "SELECT public_id FROM auth_users WHERE username = 'lunar-a'", String.class);
        assertThat(id).startsWith("乙巳-");
        assertThat(id).endsWith("-0001");
    }

    private String url(String path) {
        return "http://127.0.0.1:" + port + path;
    }
}
