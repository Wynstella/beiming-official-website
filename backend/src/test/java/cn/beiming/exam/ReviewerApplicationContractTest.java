package cn.beiming.exam;

import cn.beiming.admission.AdmissionCoreServiceApplication;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 阅卷人申请（花蝉 2026-12-14 定）。
 *
 * <p>规则原文：「通过考核且观察期满 3 周转正的成员，可以在考核台申请成为阅卷人，
 * 审核通过自动获得 HELPER 角色」。
 *
 * <p>本类锁住的边界：
 * <ul>
 *   <li>资格门槛是硬条件——没转正不给申请，且必须回人话原因，不能只回一个 false；</li>
 *   <li>审核与授权分离：`ADMIN` 能批但不能发权限，`grant` 只有 `OWNER` 能点；</li>
 *   <li>同一用户同时只能有一份未终态申请，重复提交 409；</li>
 *   <li>未登录 401、非管理员访问后台列表 403——不能全落成 500。</li>
 * </ul>
 */
@SpringBootTest(classes = AdmissionCoreServiceApplication.class, properties = {
        "server.port=8145",
        "spring.autoconfigure.exclude=",
        "spring.flyway.enabled=true",
        "exam.reviewer.auth.stub-tokens-enabled=true",
        "whitelist.auth.stub-tokens-enabled=true",
        "whitelist.test-controls.enabled=true",
        "whitelist.stub-handoffs-enabled=true"
})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
@Testcontainers
class ReviewerApplicationContractTest {

    static {
        System.setProperty("api.version", System.getProperty("api.version", "1.40"));
    }

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("beiming_reviewer_pg")
            .withUsername("beiming")
            .withPassword("beiming");

    @DynamicPropertySource
    static void postgresqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper objectMapper;

    /**
     * 每个用例前清干净两张表。
     *
     * <p>容器是 {@code static} 的（一个 JVM 里只起一次 PG），但 {@code @DirtiesContext}
     * 每个方法都会重建 Spring 上下文——表里的行不会跟着掉。不清就会出现
     * 「上一条用例提交的申请把这一条顶成 409 already applied」这种假失败。
     */
    @BeforeEach
    void cleanTables() throws Exception {
        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             PreparedStatement ps = connection.prepareStatement(
                     "TRUNCATE reviewer_applications, whitelist_applications RESTART IDENTITY CASCADE")) {
            ps.executeUpdate();
        }
    }

    @Test
    @DisplayName("RVW-001 未登录访问资格接口返回 401，不能落成 500")
    void unauthenticatedGetsUnauthorized() throws Exception {
        assertThat(statusOf(get("/api/v1/reviewers/me/eligibility"))).isEqualTo(401);
    }

    @Test
    @DisplayName("RVW-002 未转正的账号不具备资格，reason 必须是人话说明")
    void ineligibleUserIsToldWhy() throws Exception {
        JsonNode data = getJson(get("/api/v1/reviewers/me/eligibility")
                .header("Authorization", bearer("user-token")), 200).path("data");

        assertThat(data.path("eligible").asBoolean()).isFalse();
        assertThat(data.path("alreadyReviewer").asBoolean()).isFalse();
        assertThat(data.path("probationPassed").asBoolean()).isFalse();
        assertThat(data.path("reason").asText())
                .as("资格不足必须解释原因，不能只回 false")
                .contains("观察期");
    }

    @Test
    @DisplayName("RVW-003 不具备资格时提交申请返回 409，不是 500")
    void ineligibleSubmitRejected() throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("motivation", "我想帮忙批卷");
        body.put("weeklyHours", 3);

        MvcResult result = mvc.perform(post("/api/v1/reviewers/me/application")
                        .header("Authorization", bearer("user-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    @DisplayName("RVW-004 已转正的用户具备资格，可提交申请；重复提交 409 幂等拦截")
    void eligibleUserCanApplyOnce() throws Exception {
        seedProbationPassed("user");

        JsonNode eligibility = getJson(get("/api/v1/reviewers/me/eligibility")
                .header("Authorization", bearer("user-token")), 200).path("data");
        assertThat(eligibility.path("eligible").asBoolean())
                .as("库里已有转正记录时资格必须为 true")
                .isTrue();
        assertThat(eligibility.path("probationPassed").asBoolean()).isTrue();
        assertThat(eligibility.path("whitelistApplicationId").asText()).isEqualTo("wl-rvw-user");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("motivation", "我熟悉服规，每周能拿出时间批卷");
        body.put("weeklyHours", 3);
        performJson(post("/api/v1/reviewers/me/application")
                .header("Authorization", bearer("user-token")), body, 200);

        MvcResult again = mvc.perform(post("/api/v1/reviewers/me/application")
                        .header("Authorization", bearer("user-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn();
        assertThat(again.getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    @DisplayName("RVW-005 非管理员访问后台列表返回 403，普通用户看不到别人的申请")
    void nonAdminCannotListApplications() throws Exception {
        assertThat(statusOf(get("/api/v1/reviewers/admin/applications")
                .header("Authorization", bearer("user-token")))).isEqualTo(403);
    }

    @Test
    @DisplayName("RVW-006 ADMIN 能审批但不能授权，grant 必须 OWNER")
    void adminCanReviewButNotGrant() throws Exception {
        String applicationId = seedEligibleApplication("rvw-admin-scope");

        Map<String, Object> approve = new LinkedHashMap<>();
        approve.put("decision", "APPROVE");
        approve.put("reviewComment", "同意");
        JsonNode approved = performJson(patch("/api/v1/reviewers/admin/applications/" + applicationId + "/review")
                .header("Authorization", bearer("admin-token")), approve, 200);
        assertThat(approved.at("/data/status").asText()).isEqualTo("APPROVED_PENDING_GRANT");

        Map<String, Object> grant = new LinkedHashMap<>();
        assertThat(statusOf(patch("/api/v1/reviewers/admin/applications/" + applicationId + "/grant")
                .header("Authorization", bearer("admin-token"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(grant)))).isEqualTo(403);
    }

    @Test
    @DisplayName("RVW-007 OWNER 授权后申请进 ACTIVE，用户侧能看到已生效")
    void ownerGrantActivates() throws Exception {
        String applicationId = seedEligibleApplication("rvw-owner-grant");

        Map<String, Object> approve = new LinkedHashMap<>();
        approve.put("decision", "APPROVE");
        approve.put("reviewComment", "同意");
        performJson(patch("/api/v1/reviewers/admin/applications/" + applicationId + "/review")
                .header("Authorization", bearer("admin-token")), approve, 200);

        Map<String, Object> grant = new LinkedHashMap<>();
        JsonNode granted = performJson(patch("/api/v1/reviewers/admin/applications/" + applicationId + "/grant")
                .header("Authorization", bearer("owner-token")), grant, 200);
        assertThat(granted.at("/data/status").asText()).isEqualTo("ACTIVE");

        JsonNode mine = getJson(get("/api/v1/reviewers/me/application")
                .header("Authorization", bearer("user-token")), 200);
        assertThat(mine.at("/data/application/status").asText()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("RVW-008 无申请记录时用户侧返回 200 + application:null，不是 404 也不是 500")
    void noApplicationReturnsNullNotError() throws Exception {
        JsonNode data = getJson(get("/api/v1/reviewers/me/application")
                .header("Authorization", bearer("helper-token")), 200);
        assertThat(data.at("/data/application").isNull()).isTrue();
    }

    // ── helpers ────────────────────────────────────────────────────────────

    /**
     * 造一条「已通过 + 已转正」的白名单记录。
     *
     * <p>走 SQL 直写而不是调接口：真实转正要等满 21 天，测试不可能挂在这儿等 3 周；
     * 但写的一定是正式表，验证的仍然是「资格判定读得到真库里的转正事实」这条链路。
     */
    private void seedProbationPassed(String userId) throws Exception {
        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            // whitelist_applications 的必填列按 V1 建表口径补齐
            try (PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO whitelist_applications
                        (id, application_id, exam_session_id, exam_handoff_version, onboarding_handoff_version,
                         user_id, display_name_snapshot, minecraft_binding_snapshot, review_direction,
                         server_type, attempt_type, status, result,
                         probation_result, probation_started_at, probation_decided_at, probation_decided_by,
                         created_at, updated_at)
                    VALUES (?, ?, 'seed', 1, 1,
                            ?, ?, '{}'::jsonb, 'REDSTONE',
                            'SURVIVAL', 'FIRST_TIME', 'APPROVED', 'APPROVED',
                            'PASSED', now() - interval '22 days', now() - interval '1 day', 'owner',
                            now() - interval '30 days', now())
                    ON CONFLICT (application_id) DO UPDATE
                       SET status = 'APPROVED', probation_result = 'PASSED'
                    """)) {
                ps.setObject(1, java.util.UUID.randomUUID());
                ps.setString(2, "wl-rvw-" + userId);
                ps.setString(3, userId);
                ps.setString(4, "u-" + userId);
                ps.executeUpdate();
            }
        }
    }

    private String seedEligibleApplication(String idempotencyKey) throws Exception {
        seedProbationPassed("user");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("motivation", "我熟悉服规，每周能拿出时间批卷");
        body.put("weeklyHours", 3);
        JsonNode created = performJson(post("/api/v1/reviewers/me/application")
                .header("Authorization", bearer("user-token")), body, 200);
        return created.at("/data/applicationId").asText();
    }

    private int statusOf(MockHttpServletRequestBuilder builder) throws Exception {
        return mvc.perform(builder.accept(MediaType.APPLICATION_JSON)).andReturn().getResponse().getStatus();
    }

    private JsonNode getJson(MockHttpServletRequestBuilder builder, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(builder.accept(MediaType.APPLICATION_JSON)).andReturn();
        int actual = result.getResponse().getStatus();
        String payload = result.getResponse().getContentAsString();
        if (actual != expectedStatus) {
            throw new AssertionError("expected status " + expectedStatus + " but was " + actual + ", body=" + payload);
        }
        return objectMapper.readTree(payload);
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private JsonNode performJson(MockHttpServletRequestBuilder builder, Map<String, Object> body, int status) throws Exception {
        MvcResult result = mvc.perform(builder
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn();
        int actual = result.getResponse().getStatus();
        String payload = result.getResponse().getContentAsString();
        if (actual != status) {
            throw new AssertionError("expected status " + status + " but was " + actual + ", body=" + payload);
        }
        return objectMapper.readTree(payload);
    }
}
