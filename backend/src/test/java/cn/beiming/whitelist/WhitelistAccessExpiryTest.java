package cn.beiming.whitelist;

import cn.beiming.admission.AdmissionCoreServiceApplication;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 白名单有效期与游客服型（花蝉 2026-12-14 定）。
 *
 * <p>规则原文：「其他服的成员仅仅作为游客访问，申请时做一些基础的见习问卷，
 * 等待管理员审核之后给予 1 天-永久的白名单」。
 *
 * <p>本类锁住四件容易做错的事：
 * <ul>
 *   <li>{@code GUEST} 必须真的能进 {@code SERVER_TYPES}——白名单模块自己那份集合
 *       与 exam、onboarding 三处常量必须同名同值，漏一处就是 {@code 400 serverType}；</li>
 *   <li>「不传」必须等于「永久」，不能因为字段缺失就把人卡成 0 天；
 *       反过来「传 0」也按永久，避免手滑把游客锁死；</li>
 *   <li>负数、非数字、超过 10 年一律 400——时长是权限边界，不许猜；</li>
 *   <li>到期状态由后端算（{@code access} 块），前端不得用本地时间判定。</li>
 * </ul>
 */
@SpringBootTest(classes = AdmissionCoreServiceApplication.class, properties = {
        "server.port=8144",
        "whitelist.test-controls.enabled=true",
        "whitelist.auth.stub-tokens-enabled=true",
        "whitelist.stub-handoffs-enabled=true"
})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class WhitelistAccessExpiryTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper objectMapper;

    @Test
    @DisplayName("WL-ACCESS-001 GUEST 服型可录入，传 1 天时 access 块给出到期日且不是永久")
    void guestServerTypeAcceptsOneDayAccess() throws Exception {
        Map<String, Object> body = directBody("guest-one-day");
        body.put("serverType", "GUEST");
        body.put("accessDurationDays", 1);

        JsonNode created = performJson(post("/api/v1/whitelist/admin/applications/direct")
                .header("Authorization", bearer("admin-token")), body, 201);

        assertThat(created.at("/data/status").asText()).isEqualTo("APPROVED");
        assertThat(created.at("/data/serverType").asText()).isEqualTo("GUEST");
        assertThat(created.at("/data/access/durationDays").asInt()).isEqualTo(1);
        assertThat(created.at("/data/access/permanent").asBoolean()).isFalse();
        assertThat(created.at("/data/access/expired").asBoolean()).isFalse();
        assertThat(created.at("/data/access/expiresAt").isNull()).isFalse();
        assertThat(created.at("/data/access/remainingDays").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("WL-ACCESS-002 不传 accessDurationDays 按永久，不能因为字段缺失把人卡成 0 天")
    void missingDurationMeansPermanent() throws Exception {
        Map<String, Object> body = directBody("guest-permanent");
        body.put("serverType", "GUEST");

        JsonNode created = performJson(post("/api/v1/whitelist/admin/applications/direct")
                .header("Authorization", bearer("admin-token")), body, 201);

        assertThat(created.at("/data/access/permanent").asBoolean()).isTrue();
        assertThat(created.at("/data/access/expiresAt").isNull()).isTrue();
        assertThat(created.at("/data/access/durationDays").isNull()).isTrue();
        assertThat(created.at("/data/access/expired").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("WL-ACCESS-003 传 0 也按永久（与不传同义），避免手滑把游客锁死")
    void zeroDurationMeansPermanent() throws Exception {
        Map<String, Object> body = directBody("guest-zero");
        body.put("serverType", "GUEST");
        body.put("accessDurationDays", 0);

        JsonNode created = performJson(post("/api/v1/whitelist/admin/applications/direct")
                .header("Authorization", bearer("admin-token")), body, 201);

        assertThat(created.at("/data/access/permanent").asBoolean()).isTrue();
        assertThat(created.at("/data/access/expiresAt").isNull()).isTrue();
    }

    @Test
    @DisplayName("WL-ACCESS-004 30 天游客：到期日落在 29~31 天之间，remainingDays 跟着走")
    void thirtyDayGuestGetsMatchingExpiry() throws Exception {
        Map<String, Object> body = directBody("guest-thirty");
        body.put("serverType", "GUEST");
        body.put("accessDurationDays", 30);

        JsonNode created = performJson(post("/api/v1/whitelist/admin/applications/direct")
                .header("Authorization", bearer("admin-token")), body, 201);

        assertThat(created.at("/data/access/durationDays").asInt()).isEqualTo(30);
        assertThat(created.at("/data/access/permanent").asBoolean()).isFalse();
        assertThat(created.at("/data/access/remainingDays").asInt()).isBetween(29, 30);

        String expiresAt = created.at("/data/access/expiresAt").asText();
        java.time.Instant expiry = java.time.Instant.parse(expiresAt);
        long days = java.time.Duration.between(java.time.Instant.now(), expiry).toDays();
        assertThat(days).isBetween(29L, 30L);
    }

    @Test
    @DisplayName("WL-ACCESS-005 时长越界（负数 / 非数字 / 超 10 年）一律 400，不许猜成永久")
    void invalidDurationRejected() throws Exception {
        for (Object bad : new Object[]{-1, "abc", 3651, 999999}) {
            Map<String, Object> body = directBody("guest-bad-" + bad);
            body.put("serverType", "GUEST");
            body.put("accessDurationDays", bad);

            MvcResult result = mvc.perform(post("/api/v1/whitelist/admin/applications/direct")
                            .header("Authorization", bearer("admin-token"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(body)))
                    .andReturn();
            assertThat(result.getResponse().getStatus())
                    .as("accessDurationDays=%s 应当被拒", bad)
                    .isEqualTo(400);
            assertThat(result.getResponse().getContentAsString())
                    .as("错误码要能定位到时长字段")
                    .contains("44012");
        }
    }

    @Test
    @DisplayName("WL-ACCESS-006 人工审核通过同样认 accessDurationDays，与 direct 入口语义一致")
    void approveHonoursDuration() throws Exception {
        // 先造一条待审申请：走用户自助创建 + 提交。
        // examSessionId 用桩里认的 session-passed —— 白名单要求「考核已通过」的交接快照，
        // 自造的字符串会落 default 返回 47010（2026-12-14 踩过一次）。
        Map<String, Object> create = new LinkedHashMap<>();
        create.put("examSessionId", "session-passed");
        create.put("serverType", "GUEST");
        create.put("minecraftPlatform", "OFFLINE");
        create.put("minecraftName", "GuestApplicant");
        create.put("idempotencyKey", "guest-create-access");
        JsonNode applicant = performJson(post("/api/v1/whitelist/me/applications")
                .header("Authorization", bearer("user-token")), create, 201);
        String applicationId = applicant.at("/data/applicationId").asText();

        Map<String, Object> submit = new LinkedHashMap<>();
        submit.put("idempotencyKey", "guest-submit-access");
        performJson(post("/api/v1/whitelist/me/applications/" + applicationId + "/submit")
                .header("Authorization", bearer("user-token")), submit, 200);

        Map<String, Object> approve = new LinkedHashMap<>();
        approve.put("reviewComment", "游客，给 7 天");
        approve.put("accessDurationDays", 7);
        approve.put("reason", "guest visit approved");
        approve.put("idempotencyKey", "guest-approve-access");

        JsonNode approved = performJson(patch("/api/v1/whitelist/admin/applications/" + applicationId + "/approve")
                .header("Authorization", bearer("admin-token")), approve, 200);

        assertThat(approved.at("/data/status").asText()).isEqualTo("APPROVED");
        assertThat(approved.at("/data/access/durationDays").asInt()).isEqualTo(7);
        assertThat(approved.at("/data/access/permanent").asBoolean()).isFalse();
        assertThat(approved.at("/data/access/remainingDays").asInt()).isBetween(6, 7);
    }

    @Test
    @DisplayName("WL-ACCESS-007 非法服型仍然被拦：加了 GUEST 不等于放开 serverType")
    void unknownServerTypeStillRejected() throws Exception {
        Map<String, Object> body = directBody("bogus-server-type");
        body.put("serverType", "BOGUS");

        MvcResult result = mvc.perform(post("/api/v1/whitelist/admin/applications/direct")
                        .header("Authorization", bearer("admin-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
    }

    private Map<String, Object> directBody(String key) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("minecraftName", "GuestSteve");
        body.put("minecraftPlatform", "OFFLINE");
        body.put("reason", "guest visit");
        body.put("idempotencyKey", key);
        return body;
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
