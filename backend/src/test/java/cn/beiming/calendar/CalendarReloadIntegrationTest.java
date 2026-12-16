package cn.beiming.calendar;

import cn.beiming.engagement.EngagementCoreServiceApplication;
import cn.beiming.engagement.persistence.CalendarPersistence;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * calendar 回读契约：写进去的日程 / 关注 / 同步 / 审计 / 幂等，重建内存实例后必须读得回来。
 *
 * <p>锁的是那个不报错的 bug：{@code CalendarPersistence} 只有 replay/persistWrite/counts、
 * 一个 load 都没有，进程重启后 {@code CalendarStore} 的内存集合全空，日程、关注、同步记录、
 * 审计、幂等记录静默消失，接口 200、库里有行、审计也写，全程无异常无告警。
 * 与 auth、exam、whitelist、attendance、community、activity 是同一个「假持久化」形态。
 *
 * <p>calendar 比 community 多两处隐蔽点：{@code GET /admin/audit-logs} 读的是内存
 * {@code audits} 列表、写接口的幂等重放读的是内存 {@code idempotency}。这两处不回读，
 * 重启后后台审计列表空、幂等键重放会重新执行业务。
 *
 * <p>必须在真实 PostgreSQL 上跑，且断言看 <b>内存态</b>而不是接口——只看接口会被内存响应模型
 * 冒充成持久化，这正是假持久化能一直绿的原因。
 */
@SpringBootTest(
        classes = EngagementCoreServiceApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.autoconfigure.exclude=",
                "spring.flyway.enabled=true",
                "calendar.test-controls.enabled=true"
        }
)
@Testcontainers
class CalendarReloadIntegrationTest {

    static {
        System.setProperty("api.version", System.getProperty("api.version", "1.40"));
    }

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("beiming_calendar_reload_pg")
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
    CalendarPersistence persistence;

    @BeforeEach
    void cleanDatabase() throws Exception {
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM calendar_activity_sync_runs");
            statement.executeUpdate("DELETE FROM calendar_watches");
            statement.executeUpdate("DELETE FROM calendar_events");
            statement.executeUpdate("DELETE FROM app_idempotency_records WHERE scope LIKE 'calendar.%'");
            statement.executeUpdate("DELETE FROM app_audit_logs WHERE target_type LIKE 'CALENDAR%'");
            statement.executeUpdate("DELETE FROM app_request_logs WHERE path LIKE '/api/v1/calendar%'");
        }
    }

    @Test
    @DisplayName("CAL-RELOAD-001 日程/关注/同步/审计/幂等写库后，重建内存实例仍读得回")
    void writtenCalendarStateSurvivesMemoryRebuild() throws Exception {
        Scenario scenario = buildFullScenario("reload-001");

        assertThat(count("SELECT COUNT(*) FROM calendar_events WHERE event_id = '" + scenario.eventId + "'"))
                .as("日程必须真的落库").isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM calendar_watches WHERE watch_id = '" + scenario.watchId + "'"))
                .as("关注必须真的落库").isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM calendar_activity_sync_runs"))
                .as("同步记录必须真的落库").isEqualTo(1);

        // ---- 重建内存实例：模拟进程重启，从空内存开始，只靠 hydrate() 回读 ----
        CalendarStore rebuilt = new CalendarStore(persistence);
        rebuilt.hydrate();

        CalendarEventRecord event = rebuilt.events.get(scenario.eventId);
        assertThat(event).as("重启后日程必须读得回来，否则日程整批消失").isNotNull();
        assertThat(event.status).as("已发布的日程重启后不能退回 DRAFT").isEqualTo("PUBLISHED");
        assertThat(event.title).isEqualTo("回读探针日程");
        assertThat(event.type).isEqualTo("MAINTENANCE");
        assertThat(event.watchCount).as("关注计数要跟着日程读回").isEqualTo(1);
        assertThat(event.publishedAt).as("发布时间要读回，不能刷成启动时刻").isNotNull();
        assertThat(event.startAt).as("开始时间必须读成 ISO-8601，否则回读后 PATCH 直接 500/54800")
                .isEqualTo("2026-06-01T12:00:00Z");
        assertThat(event.endAt).isEqualTo("2026-06-01T14:00:00Z");
        assertThat(java.time.Instant.parse(event.publishedAt))
                .as("回读后的发布时间必须能被 Instant.parse 吃掉").isNotNull();
        assertThat(java.time.Instant.parse(event.createdAt))
                .as("回读后的创建时间必须能被 Instant.parse 吃掉，且不能刷成启动时刻").isNotNull();
        assertThat(event.createdBy).isEqualTo("admin-user");

        CalendarWatchRecord watch = rebuilt.watches.get(scenario.watchId);
        assertThat(watch).as("重启后关注必须读得回来，否则用户关注列表全空").isNotNull();
        assertThat(watch.eventId).isEqualTo(scenario.eventId);
        assertThat(watch.userId).isEqualTo("member-user-1");
        assertThat(watch.displayName).as("关注人快照要读回").isEqualTo("MemberOne");
        assertThat(watch.status).isEqualTo("ACTIVE");
        assertThat(java.time.Instant.parse(watch.createdAt))
                .as("回读后的关注创建时间必须能被 Instant.parse 吃掉").isNotNull();

        assertThat(rebuilt.lastActivitySyncAt)
                .as("activity 同步时间要读回，否则 ops summary 的 lastActivitySyncAt 重启即空").isNotNull();
        assertThat(java.time.Instant.parse(rebuilt.lastActivitySyncAt))
                .as("同步时间同样必须是 ISO-8601").isNotNull();

        assertThat(rebuilt.audits)
                .as("审计必须随回读恢复，GET /admin/audit-logs 直接读这个内存列表")
                .isNotEmpty();
        assertThat(rebuilt.audits)
                .as("创建日程的审计动作要读回")
                .anySatisfy(audit -> assertThat(audit.action).isEqualTo("CALENDAR_EVENT_CREATED"));
        assertThat(rebuilt.audits)
                .as("审计的事件归属要读回：app_audit_logs 没有 event 归属列，只能从 params_summary / target_id / watchId 反查，丢了下游按 eventId 筛审计就全空")
                .anySatisfy(audit -> assertThat(audit.eventId).isEqualTo(scenario.eventId));
        assertThat(rebuilt.audits)
                .as("关注审计的归属也要反查回来：那条 target_id 存的是 watchId，不是 eventId")
                .filteredOn(audit -> "CALENDAR_EVENT_WATCHED".equals(audit.action))
                .anySatisfy(audit -> assertThat(audit.eventId).isEqualTo(scenario.eventId));
        assertThat(rebuilt.audits.stream().map(audit -> audit.auditId).toList())
                .as("审计 ID 必须唯一，不能按列表下标算——回读后长度与库里不一致就重号")
                .doesNotHaveDuplicates();
        assertThat(rebuilt.audits)
                .as("审计 ID 必须是从库里读回的 caud-<n> 形态，不能每次启动重新从 1 数")
                .allSatisfy(audit -> assertThat(audit.auditId).matches("caud-\\d+"));

        assertThat(rebuilt.idempotency)
                .as("幂等记录必须回读，否则重启后同一幂等键会重新执行业务")
                .isNotEmpty();
        assertThat(rebuilt.idempotency)
                .as("幂等键必须由 actor:scope:key 构造，含 METHOD/URI 的键在回读后永远失配")
                .containsKey("admin-user:calendar.event.create:" + scenario.createKey);

        assertThat(rebuilt.eventSeq.get()).as("eventSeq 必须推进到已读回日程号之上")
                .isGreaterThanOrEqualTo(numericSuffix(scenario.eventId));
        assertThat(rebuilt.watchSeq.get()).as("watchSeq 必须推进")
                .isGreaterThanOrEqualTo(numericSuffix(scenario.watchId));

        // ---- 重建后继续写入：新日程 ID 不能撞老主键 ----
        CalendarStore rebuiltForWrite = new CalendarStore(persistence);
        rebuiltForWrite.hydrate();
        Actor admin = new Actor("admin-user", "ADMIN", "Admin", "TEST_STUB");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", "重建后新建日程");
        body.put("summary", "重建后新建");
        body.put("type", "MAINTENANCE");
        body.put("visibility", "PUBLIC");
        body.put("startAt", "2026-07-01T12:00:00Z");
        body.put("endAt", "2026-07-01T14:00:00Z");
        CalendarEventRecord fresh = rebuiltForWrite.createEvent(body, admin);
        assertThat(fresh.eventId).as("新日程 ID 必须避开库里已有的 cal-<n>").isNotEqualTo(scenario.eventId);
        assertThat(numericSuffix(fresh.eventId)).isGreaterThan(numericSuffix(scenario.eventId));

        System.out.println("SQL evidence: PostgreSQL calendar reload reconstructed event/watch/sync/audit/idempotency from calendar_* and app_* tables.");
    }

    @Test
    @DisplayName("CAL-RELOAD-002 覆盖式回读：库里没有的数据不会被内存残留复活，空库保留种子，序号推进")
    void hydrateOverwritesInsteadOfMerging() throws Exception {
        Scenario scenario = buildFullScenario("reload-002");

        CalendarStore rebuilt = new CalendarStore(persistence);
        CalendarEventRecord ghost = new CalendarEventRecord("cal-999999", "MANUAL", null, "幽灵日程", "ghost", "MAINTENANCE");
        rebuilt.events.put(ghost.eventId, ghost);
        rebuilt.watches.put("cwatch-999999", new CalendarWatchRecord("cwatch-999999", scenario.eventId,
                new Actor("ghost", "USER", "Ghost", "TEST_STUB"), Map.of()));
        rebuilt.audits.add(new CalendarAuditRecord("caud-999999", "CALENDAR_GHOST", null, null, "ghost", "SUCCESS"));

        rebuilt.hydrate();

        assertThat(rebuilt.events.containsKey(scenario.eventId))
                .as("库里的日程要在").isTrue();
        assertThat(rebuilt.events.containsKey("cal-999999"))
                .as("覆盖式回读：库里没有的日程必须被清掉，合并会让已下架/已删除的日程复活").isFalse();
        assertThat(rebuilt.watches.containsKey("cwatch-999999"))
                .as("覆盖式回读：库里没有的关注必须被清掉").isFalse();
        assertThat(rebuilt.audits)
                .as("覆盖式回读：库里没有的审计残留必须被清掉")
                .noneSatisfy(audit -> assertThat(audit.auditId).isEqualTo("caud-999999"));
        assertThat(rebuilt.eventSeq.get())
                .as("序号必须推进到库中最大号").isGreaterThanOrEqualTo(numericSuffix(scenario.eventId));

        // 空库语义：库里一条日程都没有时，保留 seed() 的种子日程，不能读成空站
        try (Connection connection = openConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM calendar_activity_sync_runs");
            statement.executeUpdate("DELETE FROM calendar_watches");
            statement.executeUpdate("DELETE FROM calendar_events");
        }
        CalendarStore fresh = new CalendarStore(persistence);
        fresh.seed();
        fresh.hydrate();
        assertThat(fresh.events.keySet())
                .as("空库首次启动时必须保留 cal-seed-public 种子日程")
                .contains("cal-seed-public");

        System.out.println("SQL evidence: PostgreSQL calendar hydrate overwrote in-memory ghosts instead of merging, and kept the seed on an empty database.");
    }

    @Test
    @DisplayName("CAL-RELOAD-003 幂等记录跨重启：同一幂等键重放返回首次响应，不重新执行业务")
    void idempotencyRecordsSurviveRebuild() throws Exception {
        String idempotencyKey = "reload-idem-" + UUID.randomUUID();
        JsonNode first = send(HttpMethod.POST, "/api/v1/calendar/admin/events",
                eventBody(idempotencyKey), "admin-token", 201);
        String eventId = first.at("/data/eventId").asText();
        assertThat(eventId).isNotBlank();

        CalendarStore rebuilt = new CalendarStore(persistence);
        rebuilt.hydrate();

        CalendarIdempotencyRecord replayed = rebuilt.idempotency.get("admin-user:calendar.event.create:" + idempotencyKey);
        assertThat(replayed)
                .as("重启后同一幂等键必须能重放取到首次结果，取不到就会重新执行业务")
                .isNotNull();
        assertThat(replayed.data()).isNotNull();

        // 同键重放：重建后的实例再走一次同一请求，仍应是原响应、库里不多一条日程
        JsonNode again = send(HttpMethod.POST, "/api/v1/calendar/admin/events",
                eventBody(idempotencyKey), "admin-token", 201);
        assertThat(again.at("/data/eventId").asText())
                .as("同幂等键重放必须回首次的 eventId").isEqualTo(eventId);
        assertThat(count("SELECT COUNT(*) FROM calendar_events WHERE source_type = 'MANUAL' AND deleted_at IS NULL"))
                .as("同幂等键重放不能凭空多写一条日程").isEqualTo(1);

        System.out.println("SQL evidence: PostgreSQL calendar idempotency record hydrated back into memory for cross-restart replay.");
    }

    // ---------------- helpers ----------------

    private record Scenario(String eventId, String watchId, String createKey) {
    }

    /** 走真实 HTTP 建一条「创建 → 提交 → 审核 → 发布 → 关注 → activity 同步」的日程链。 */
    private Scenario buildFullScenario(String tag) throws Exception {
        String createKey = tag + "-create";
        JsonNode created = send(HttpMethod.POST, "/api/v1/calendar/admin/events",
                eventBody(createKey), "admin-token", 201);
        String eventId = created.at("/data/eventId").asText();
        assertThat(eventId).isNotBlank();

        // ADMIN 创建即 APPROVED（免审），直接发布。
        send(HttpMethod.PATCH, "/api/v1/calendar/admin/events/" + eventId + "/publish",
                Map.of("reason", "发布日程", "idempotencyKey", tag + "-publish"), "admin-token", 200);

        JsonNode watched = send(HttpMethod.POST, "/api/v1/calendar/me/events/" + eventId + "/watch",
                Map.of("reminderEnabled", true, "reminderOffsets", List.of(60), "idempotencyKey", tag + "-watch"),
                "member-user-1-token", 201);
        String watchId = watched.at("/data/watch/watchId").asText();
        assertThat(watchId).isNotBlank();

        send(HttpMethod.POST, "/api/v1/calendar/admin/sync/activity",
                Map.of("from", "2026-05-25T00:00:00Z", "to", "2026-06-30T00:00:00Z",
                        "mode", "UPSERT_SNAPSHOT", "reason", "同步 activity 日历摘要",
                        "idempotencyKey", tag + "-sync"), "admin-token", 200);

        return new Scenario(eventId, watchId, createKey);
    }

    private Map<String, Object> eventBody(String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", "回读探针日程");
        body.put("summary", "回读探针摘要");
        body.put("description", "回读探针描述");
        body.put("type", "MAINTENANCE");
        body.put("visibility", "PUBLIC");
        body.put("startAt", "2026-06-01T12:00:00Z");
        body.put("endAt", "2026-06-01T14:00:00Z");
        body.put("timezone", "Asia/Shanghai");
        body.put("allDay", false);
        body.put("location", "北冥服务器");
        body.put("relatedUrl", "/calendar/reload");
        body.put("labels", List.of("calendar", "reload"));
        body.put("priority", 50);
        body.put("sourceType", "MANUAL");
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
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .header("X-Request-Id", "reload-" + UUID.randomUUID());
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