package cn.beiming.activity;

import cn.beiming.engagement.EngagementCoreServiceApplication;
import cn.beiming.engagement.persistence.ActivityPersistence;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * activity 回读契约：写进去的活动/报名/结果/奖励/贡献候选，重建内存实例后必须读得回来。
 *
 * <p>锁的是那个不报错的 bug：{@code ActivityPersistence} 只有 replay/persistWrite/counts、
 * 一个 load 都没有，进程重启后 {@code ActivityStore} 的内存集合全空，活动、报名、结果、奖励
 * 静默消失，接口 200、库里有行、审计也写了，全程无异常无告警。与 auth、exam、whitelist、
 * attendance、community 是同一个「假持久化」形态。
 *
 * <p>activity 还有两处比 community 更隐蔽：{@code GET /admin/audit-logs} 读的是内存
 * {@code audits} 列表、写接口的幂等重放读的是内存 {@code idempotencyRecords}。这两处不回读，
 * 重启后审计列表空、幂等键重放会重新执行业务（响应照样 200/201，最难发现）。
 *
 * <p>必须在真实 PostgreSQL 上跑，且断言看**内存态**而不是接口——只看接口会被内存响应模型
 * 冒充成持久化，这正是假持久化能一直绿的原因。
 */
@SpringBootTest(
        classes = EngagementCoreServiceApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.autoconfigure.exclude=",
                "spring.flyway.enabled=true",
                "activity.test-controls.enabled=true"
        }
)
@Testcontainers
class ActivityReloadIntegrationTest {

    static {
        System.setProperty("api.version", System.getProperty("api.version", "1.40"));
    }

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("beiming_activity_reload_pg")
            .withUsername("beiming")
            .withPassword("beiming");

    @DynamicPropertySource
    static void postgresqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
    }

    @LocalServerPort
    int port;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    ActivityPersistence persistence;

    @BeforeEach
    void cleanDatabase() throws Exception {
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM activity_contribution_candidates");
            statement.executeUpdate("DELETE FROM activity_rewards");
            statement.executeUpdate("DELETE FROM activity_results");
            statement.executeUpdate("DELETE FROM activity_registrations");
            statement.executeUpdate("DELETE FROM activity_events");
            statement.executeUpdate("DELETE FROM app_idempotency_records WHERE scope LIKE 'activity.%'");
            statement.executeUpdate("DELETE FROM app_audit_logs WHERE target_type LIKE 'ACTIVITY%'");
            statement.executeUpdate("DELETE FROM app_request_logs WHERE path LIKE '/api/v1/activity%'");
        }
    }

    @Test
    @DisplayName("ACT-RELOAD-001 活动/报名/结果/奖励/贡献候选/审计/幂等写库后，重建内存实例仍读得回")
    void writtenActivityStateSurvivesMemoryRebuild() throws Exception {
        Scenario scenario = buildFullScenario("reload-001");

        assertThat(count("SELECT COUNT(*) FROM activity_events WHERE activity_id = '" + scenario.activityId + "'"))
                .as("活动必须真的落库").isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM activity_registrations WHERE registration_id = '" + scenario.registrationId + "'"))
                .as("报名必须真的落库").isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM activity_results WHERE activity_id = '" + scenario.activityId + "'"))
                .as("结果必须真的落库").isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM activity_rewards WHERE reward_id = '" + scenario.rewardId + "'"))
                .as("奖励必须真的落库").isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM activity_contribution_candidates WHERE activity_id = '" + scenario.activityId + "'"))
                .as("贡献候选必须真的落库").isEqualTo(1);

        // ---- 重建内存实例：模拟进程重启，从空内存开始，只靠 hydrate() 回读 ----
        ActivityStore rebuilt = new ActivityStore(persistence);
        rebuilt.hydrate();

        ActivityRecord activity = rebuilt.activities.get(scenario.activityId);
        assertThat(activity).as("重启后活动必须读得回来，否则活动整批消失").isNotNull();
        assertThat(activity.status).as("已发布结果的活动重启后不能退回 DRAFT").isEqualTo("RESULT_PUBLISHED");
        assertThat(activity.slug).isEqualTo(scenario.slug);
        assertThat(activity.title).isEqualTo("回读探针活动");
        assertThat(activity.type).isEqualTo("BUILD");
        assertThat(activity.confirmedCount).as("报名计数要跟着活动读回").isEqualTo(1);
        assertThat(activity.publishedAt).as("发布时间要读回，不能刷成启动时刻").isNotNull();
        assertThat(activity.startAt).as("开始时间必须读成 ISO-8601，否则回读后 PATCH 直接 500")
                .isEqualTo("2026-06-01T12:00:00Z");
        assertThat(activity.endAt).isEqualTo("2026-06-01T14:00:00Z");

        ActivityRegistrationRecord registration = rebuilt.registrations.get(scenario.registrationId);
        assertThat(registration).as("重启后报名必须读得回来，否则报名名单全空").isNotNull();
        assertThat(registration.status).as("已签到的报名重启后不能退回 CONFIRMED").isEqualTo("CHECKED_IN");
        assertThat(registration.activityId).isEqualTo(scenario.activityId);
        assertThat(registration.userId).isEqualTo("member-user-1");
        assertThat(registration.displayName).as("参与者快照要读回，否则名单显示名全空").isEqualTo("MemberOne");
        assertThat(registration.checkedInAt).as("签到时间要读回").isNotNull();

        ActivityResultRecord result = rebuilt.results.get(scenario.activityId);
        assertThat(result).as("重启后结果必须读得回来").isNotNull();
        assertThat(result.status).isEqualTo("PUBLISHED");
        assertThat(result.title).isEqualTo("回读结果");

        ActivityRewardRecord reward = rebuilt.rewards.get(scenario.rewardId);
        assertThat(reward).as("重启后奖励必须读得回来，否则用户已中奖却查不到").isNotNull();
        assertThat(reward.status).as("已发放的奖励重启后不能退回 PENDING_ISSUE").isEqualTo("ISSUED");
        assertThat(reward.registrationId).isEqualTo(scenario.registrationId);
        assertThat(reward.quantity).isEqualTo(1);
        assertThat(reward.issuedAt).as("发放时间要读回").isNotNull();

        assertThat(rebuilt.candidates.values())
                .as("重启后贡献候选必须读得回来")
                .anySatisfy(candidate -> assertThat(candidate.activityId).isEqualTo(scenario.activityId));

        assertThat(rebuilt.audits)
                .as("审计必须随回读恢复，GET /admin/audit-logs 直接读这个内存列表")
                .isNotEmpty();
        assertThat(rebuilt.audits)
                .as("创建活动的审计动作要读回")
                .anySatisfy(audit -> assertThat(audit.action).isEqualTo("ACTIVITY_CREATED"));
        assertThat(rebuilt.audits)
                .as("审计的活动归属要读回：app_audit_logs 没有 activity_id 列，只能从 target_id / params_summary 还原，丢了下游按活动筛审计就全空")
                .anySatisfy(audit -> assertThat(audit.activityId).isEqualTo(scenario.activityId));

        assertThat(rebuilt.idempotencyRecords)
                .as("幂等记录必须回读，否则重启后同一幂等键会重新执行业务")
                .isNotEmpty();

        assertThat(rebuilt.activitySeq.get()).as("activitySeq 必须推进到已读回活动号之上")
                .isGreaterThanOrEqualTo(numericSuffix(scenario.activityId));
        assertThat(rebuilt.registrationSeq.get()).as("registrationSeq 必须推进")
                .isGreaterThanOrEqualTo(numericSuffix(scenario.registrationId));
        assertThat(rebuilt.rewardSeq.get()).as("rewardSeq 必须推进")
                .isGreaterThanOrEqualTo(numericSuffix(scenario.rewardId));

        // ---- 重建后继续写入：新活动 ID 不能撞老主键 ----
        ActivityStore rebuiltForWrite = new ActivityStore(persistence);
        rebuiltForWrite.hydrate();
        Actor admin = new Actor("admin-user", "ADMIN", "Admin", "mem-admin", "TEST_STUB");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("slug", "reload-001-after-" + UUID.randomUUID().toString().substring(0, 8));
        body.put("title", "重建后新建活动");
        body.put("summary", "重建后新建");
        body.put("description", "重建后新建");
        body.put("startAt", "2026-06-01T12:00:00Z");
        body.put("endAt", "2026-06-01T14:00:00Z");
        ActivityRecord fresh = rebuiltForWrite.createActivity(body, admin);
        assertThat(rebuiltForWrite.activities).as("重建后新建的活动不能覆盖旧活动").hasSize(2);
        assertThat(fresh.activityId).as("新活动 ID 必须避开库里已有的 act-<n>").isNotEqualTo(scenario.activityId);
        assertThat(numericSuffix(fresh.activityId)).isGreaterThan(numericSuffix(scenario.activityId));
        assertThat(fresh.startAt).as("新建活动的时间也必须能被 Instant.parse 吃掉").isEqualTo("2026-06-01T12:00:00Z");

        // ---- 回读后的报名时间必须是 ISO-8601：库里回来若是「2026-06-01 12:00:00.0」这种带空格格式，
        //      updateRegistrationState 这类比较/写库路径会直接 DateTimeParseException ----
        ActivityRegistrationRecord rebuiltRegistration = rebuilt.registrations.get(scenario.registrationId);
        assertThat(rebuiltRegistration.checkedInAt).as("签到时间要读回").isNotNull();
        assertThat(java.time.Instant.parse(rebuiltRegistration.checkedInAt))
                .as("回读后的签到时间必须能被 Instant.parse 吃掉").isNotNull();
        assertThat(rebuiltRegistration.createdAt).as("报名创建时间同样必须是 ISO-8601").isNotNull();
        assertThat(java.time.Instant.parse(rebuiltRegistration.createdAt)).isNotNull();

        System.out.println("SQL evidence: PostgreSQL activity reload reconstructed activity/registration/result/reward/candidate/audit/idempotency from activity_* and app_* tables.");
    }

    @Test
    @DisplayName("ACT-RELOAD-002 覆盖式回读：库里没有的数据不会被内存残留复活，序号推进到库中最大号之上")
    void hydrateOverwritesInsteadOfMerging() throws Exception {
        Scenario scenario = buildFullScenario("reload-002");

        ActivityStore rebuilt = new ActivityStore(persistence);
        ActivityRecord ghost = new ActivityRecord("act-999999", "ghost-slug", "幽灵活动", "ghost", "ghost");
        rebuilt.activities.put(ghost.activityId, ghost);
        rebuilt.audits.add(new ActivityAuditRecord("aaud-999999", "ACTIVITY_GHOST", null, null, "ghost", "SUCCESS"));

        rebuilt.hydrate();

        assertThat(rebuilt.activities.containsKey(scenario.activityId))
                .as("库里的活动要在").isTrue();
        assertThat(rebuilt.activities.containsKey("act-999999"))
                .as("覆盖式回读：库里没有的活动必须被清掉，合并会让已删除/已归档的活动复活").isFalse();
        assertThat(rebuilt.audits)
                .as("覆盖式回读：库里没有的审计残留必须被清掉")
                .noneSatisfy(audit -> assertThat(audit.auditId).isEqualTo("aaud-999999"));
        assertThat(rebuilt.activitySeq.get())
                .as("序号必须推进到库中最大号").isGreaterThanOrEqualTo(numericSuffix(scenario.activityId));

        // 空库语义：库里一条活动都没有时，保留 seed() 的种子活动，不能读成空站
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM activity_contribution_candidates");
            statement.executeUpdate("DELETE FROM activity_rewards");
            statement.executeUpdate("DELETE FROM activity_results");
            statement.executeUpdate("DELETE FROM activity_registrations");
            statement.executeUpdate("DELETE FROM activity_events");
        }
        ActivityStore fresh = new ActivityStore(persistence);
        fresh.seed();
        fresh.hydrate();
        assertThat(fresh.activities.keySet())
                .as("空库首次启动时必须保留 act-seed-open 种子活动")
                .contains("act-seed-open");

        System.out.println("SQL evidence: PostgreSQL activity hydrate overwrote in-memory ghosts instead of merging, and kept the seed on an empty database.");
    }

    @Test
    @DisplayName("ACT-RELOAD-003 幂等记录跨重启：同一幂等键重放返回首次响应，不重新执行业务")
    void idempotencyRecordsSurviveRebuild() throws Exception {
        String idempotencyKey = "reload-idem-" + UUID.randomUUID();
        String slug = "reload-idem-" + UUID.randomUUID().toString().substring(0, 8);
        JsonNode first = send(HttpMethod.POST, "/api/v1/activity/admin/events",
                eventBody(slug, idempotencyKey), "admin-token", 201);
        String activityId = first.at("/data/activityId").asText();
        assertThat(activityId).isNotBlank();

        ActivityStore rebuilt = new ActivityStore(persistence);
        rebuilt.hydrate();

        ActivityIdempotencyRecord replayed = rebuilt.idempotencyRecords.get("admin-user|activity.event.create|" + idempotencyKey);
        assertThat(replayed)
                .as("重启后同一幂等键必须能重放取到首次结果，取不到就会重新执行业务")
                .isNotNull();
        assertThat(replayed.code()).isZero();
        assertThat(replayed.data()).isNotNull();

        System.out.println("SQL evidence: PostgreSQL activity idempotency record hydrated back into memory for cross-restart replay.");
    }

    // ---------------- helpers ----------------

    private record Scenario(String activityId, String slug, String registrationId, String rewardId) {
    }

    /** 走真实 HTTP 建一条「发布 → 报名 → 确认 → 签到 → 完成 → 结果发布 → 奖励发放 → 贡献候选」的活动链。 */
    private Scenario buildFullScenario(String tag) throws Exception {
        String slug = tag + "-" + UUID.randomUUID().toString().substring(0, 8);
        JsonNode created = send(HttpMethod.POST, "/api/v1/activity/admin/events",
                eventBody(slug, tag + "-create"), "admin-token", 201);
        String activityId = created.at("/data/activityId").asText();
        assertThat(activityId).isNotBlank();

        // ADMIN 创建即 APPROVED（免审），直接发布。
        send(HttpMethod.PATCH, "/api/v1/activity/admin/events/" + activityId + "/publish",
                Map.of("reason", "发布活动", "idempotencyKey", tag + "-publish"), "admin-token", 200);

        Map<String, Object> registerBody = new LinkedHashMap<>();
        registerBody.put("answers", Map.of("note", "我会准时参加"));
        registerBody.put("guestCount", 0);
        registerBody.put("note", "reload probe");
        registerBody.put("idempotencyKey", tag + "-register");
        JsonNode registration = send(HttpMethod.POST, "/api/v1/activity/me/events/" + activityId + "/registrations",
                registerBody, "member-user-1-token", 201);
        String registrationId = registration.at("/data/registrationId").asText();
        assertThat(registrationId).isNotBlank();

        // OPEN 策略下报名直接是 CONFIRMED，不需要再确认一次（再确认会 409/49611 状态冲突）
        send(HttpMethod.PATCH, "/api/v1/activity/admin/registrations/" + registrationId + "/check-in",
                Map.of("method", "MANUAL", "reason", "签到", "idempotencyKey", tag + "-checkin"), "helper-token", 200, "2026-06-01T12:30:00Z");

        // RUNNING 才能 COMPLETED，先开跑
        send(HttpMethod.PATCH, "/api/v1/activity/admin/events/" + activityId + "/start",
                Map.of("reason", "活动开始", "idempotencyKey", tag + "-start"), "helper-token", 200);
        send(HttpMethod.PATCH, "/api/v1/activity/admin/events/" + activityId + "/complete",
                Map.of("reason", "活动完成", "idempotencyKey", tag + "-complete"), "helper-token", 200);
        send(HttpMethod.PUT, "/api/v1/activity/admin/events/" + activityId + "/result",
                Map.of("title", "回读结果", "summary", "完成", "details", "结果明细",
                        "reason", "录入结果", "idempotencyKey", tag + "-result"), "helper-token", 200);
        send(HttpMethod.PATCH, "/api/v1/activity/admin/events/" + activityId + "/result/publish",
                Map.of("reason", "发布结果", "idempotencyKey", tag + "-result-publish"), "admin-token", 200);

        JsonNode reward = send(HttpMethod.POST, "/api/v1/activity/admin/events/" + activityId + "/rewards",
                Map.of("registrationId", registrationId, "type", "POINTS_CANDIDATE", "title", "回读奖励",
                        "quantity", 1, "scoreCandidateDelta", 5, "reason", "发放奖励",
                        "idempotencyKey", tag + "-reward"), "helper-token", 201);
        String rewardId = reward.at("/data/rewardId").asText();
        assertThat(rewardId).isNotBlank();

        send(HttpMethod.PATCH, "/api/v1/activity/admin/rewards/" + rewardId + "/issue",
                Map.of("reason", "发放", "idempotencyKey", tag + "-issue"), "helper-token", 200);
        send(HttpMethod.POST, "/api/v1/activity/admin/events/" + activityId + "/contribution-candidates",
                Map.of("reason", "生成候选", "idempotencyKey", tag + "-candidates"), "admin-token", 201);

        return new Scenario(activityId, slug, registrationId, rewardId);
    }

    private Map<String, Object> eventBody(String slug, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("slug", slug);
        body.put("title", "回读探针活动");
        body.put("summary", "回读探针摘要");
        body.put("description", "回读探针描述");
        body.put("type", "BUILD");
        body.put("visibility", "PUBLIC");
        body.put("registrationPolicy", "OPEN");
        body.put("startAt", "2026-06-01T12:00:00Z");
        body.put("endAt", "2026-06-01T14:00:00Z");
        body.put("capacity", 10);
        body.put("waitlistCapacity", 2);
        body.put("locationText", "北冥主城");
        body.put("reason", "回读探针");
        body.put("idempotencyKey", idempotencyKey);
        return body;
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private int numericSuffix(String id) {
        int dash = id.lastIndexOf('-');
        return dash < 0 ? Integer.MIN_VALUE : Integer.parseInt(id.substring(dash + 1));
    }

    private JsonNode send(HttpMethod method, String path, Map<String, Object> body, String token, int expectedStatus) throws Exception {
        return send(method, path, body, token, expectedStatus, null);
    }

    /** testNow 非空时带 X-Test-Now，把服务器时钟钉在活动窗口内（签到窗口按真实时间判定）。 */
    private JsonNode send(HttpMethod method, String path, Map<String, Object> body, String token, int expectedStatus, String testNow) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .header("X-Request-Id", "reload-" + UUID.randomUUID());
        if (testNow != null) {
            builder.header("X-Test-Now", testNow);
        }
        if (body == null) {
            builder.method(method.name(), HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .method(method.name(), HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)));
        }
        HttpResponse<String> response = HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode())
                .as("%s %s 期望 %s，实际 %s，body=%s", method, path, expectedStatus, response.statusCode(), response.body())
                .isEqualTo(expectedStatus);
        return objectMapper.readTree(response.body());
    }

    private static Connection openConnection() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
