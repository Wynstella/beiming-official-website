package cn.beiming.auth;

import cn.beiming.unifiedbackend.UnifiedBackendServiceApplication;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 真实注册账号走完整条入服链路（2026-12-16，漏洞 A/B 的端到端回归）。
 *
 * <p>与 {@code GuestAdmissionFlowTest} 的区别：那边靠 {@code user-token} 桩 token，
 * 走的是内存假身份；这里通过 {@code /api/v1/auth/register} 真注册一个账号，拿
 * {@code ses_*} 会话走 onboarding → 通用卷 → 选方向（MODPACK）→ advance →
 * 白名单自动放行 → profile 建档。
 *
 * <p>锁住两个真实会话下才暴露的漏洞：
 * <ol>
 *   <li><b>漏洞 A</b>：白名单放行后 profile 建档必须用 auth 真实数据——档案显示名
 *       是真 displayName（不是 {@code Usr <uuid>} 占位名），MC 绑定是真实绑定
 *       （不是按 userId 编的假 UUID）。</li>
 *   <li><b>漏洞 B</b>：建档后成为 ACTIVE 成员——onboarding 进度 nextAction 是
 *       {@code MEMBER_EXISTS} 且带真实 {@code mem_*} 编号、再 start 报 409/43812；
 *       exam 开考报 409/43911。此前真实会话 profileStatus 恒 null，这些分支永不触发。</li>
 * </ol>
 */
@SpringBootTest(classes = UnifiedBackendServiceApplication.class)
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RealUserAdmissionFlowTest {

    private static final String PASSWORD = "Password12345";
    private static final String MC_ID = "RealFlowMc";
    private static final String MC_UUID = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    AuthStore authStore;

    @Test
    @DisplayName("REAL-FLOW：真实注册 → 通用卷 → 整合包自动放行 → 档案是真名真绑定；成为成员后不能重走准入/开考")
    void realRegisteredUserFlowEndToEnd() throws Exception {
        String run = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String username = "real_" + run;
        String displayName = "真人玩家" + run;
        String email = "1" + (Math.abs((long) username.hashCode()) % 1_000_000_000L) + "@qq.com";
        authStore.seedEmailCodeForTests(email, "123456");

        // 1) 真实注册（PLAYER 邀请码）
        Map<String, Object> registerBody = new LinkedHashMap<>();
        registerBody.put("invitationCode", "PLAYER-CODE-1");
        registerBody.put("username", username);
        registerBody.put("password", PASSWORD);
        registerBody.put("displayName", displayName);
        registerBody.put("email", email);
        registerBody.put("emailCode", "123456");
        registerBody.put("idempotencyKey", "real-flow-register-" + run);
        JsonNode registered = performJson(post("/api/v1/auth/register"), registerBody, 201);
        String token = registered.at("/data/accessToken").asText();
        String userId = registered.at("/data/user/id").asText();
        assertThat(token).startsWith("ses_");
        assertThat(userId).startsWith("usr_");
        assertThat(registered.at("/data/user/status").asText()).isEqualTo("PENDING_PROFILE");

        // 2) 绑定 Minecraft（管理员手工写入路径，mock 解析器不在 unified 上下文里）
        performJson(put("/api/v1/auth/me/minecraft-binding").header("Authorization", bearer(token)),
                Map.of("minecraftId", MC_ID, "minecraftUuid", MC_UUID), 200);

        // 3) 登记 + 确认资料 + 确认守则
        JsonNode started = performJson(post("/api/v1/onboarding/me/start").header("Authorization", bearer(token)),
                Map.of("idempotencyKey", "real-flow-start-" + run), 201);
        String applicationId = started.at("/data/applicationId").asText();
        assertThat(applicationId).startsWith("app-");
        assertThat(started.at("/data/displayNameSnapshot").asText()).isEqualTo(displayName);
        performJson(patch("/api/v1/onboarding/me/profile-confirmation").header("Authorization", bearer(token)),
                Map.of("confirmed", true, "idempotencyKey", "real-flow-profile-" + run), 200);
        performJson(patch("/api/v1/onboarding/me/rules-confirmation").header("Authorization", bearer(token)),
                rulesBody("real-flow-rules-" + run), 200);

        // 4) 通用卷 PASSED
        JsonNode general = performJson(post("/api/v1/exams/me/sessions").header("Authorization", bearer(token)),
                Map.of("stage", "GENERAL", "applicationId", applicationId,
                        "idempotencyKey", "real-flow-general-create-" + run), 201);
        String generalSessionId = general.at("/data/sessionId").asText();
        JsonNode submitted = performJson(post("/api/v1/exams/me/sessions/" + generalSessionId + "/submit")
                        .header("Authorization", bearer(token)),
                Map.of("idempotencyKey", "real-flow-general-submit-" + run, "answers", List.of(
                        Map.of("questionId", "q-general-single", "selectedOptionIds", List.of("A")),
                        Map.of("questionId", "q-general-true", "selectedOptionIds", List.of("A")))), 200);
        assertThat(submitted.at("/data/result").asText()).isEqualTo("PASSED");

        // 5) 选方向（MODPACK）→ advance → READY_FOR_WHITELIST
        performJson(patch("/api/v1/onboarding/me/direction").header("Authorization", bearer(token)),
                Map.of("reviewDirection", "GENERAL", "serverType", "MODPACK",
                        "idempotencyKey", "real-flow-direction-" + run), 200);
        JsonNode advanced = performJson(post("/api/v1/onboarding/me/advance").header("Authorization", bearer(token)),
                Map.of("idempotencyKey", "real-flow-advance-" + run), 200);
        assertThat(advanced.at("/data/status").asText()).isEqualTo("READY_FOR_WHITELIST");

        // 6) 白名单申请：MODPACK + PASSED → 自动放行，并真实建档
        Map<String, Object> wlBody = new LinkedHashMap<>();
        wlBody.put("examSessionId", generalSessionId);
        wlBody.put("serverType", "MODPACK");
        wlBody.put("idempotencyKey", "real-flow-wl-create-" + run);
        wlBody.put("materials", List.of(Map.of("type", "TEXT", "title", "说明", "content", "整合包申请说明")));
        JsonNode wl = performJson(post("/api/v1/whitelist/me/applications").header("Authorization", bearer(token)),
                wlBody, 201);
        assertThat(wl.at("/data/status").asText()).isEqualTo("APPROVED");
        assertThat(wl.at("/data/profileActivation/status").asText()).isEqualTo("ACTIVATED");
        String memberId = wl.at("/data/profileActivation/memberId").asText();
        assertThat(memberId).startsWith("mem_");

        // 7) 漏洞 A：档案里是真名、真 MC 绑定（不是占位名和假 UUID）
        JsonNode profile = performJson(get("/api/v1/profile/me").header("Authorization", bearer(token)), 200);
        assertThat(profile.at("/data/memberId").asText()).isEqualTo(memberId);
        assertThat(profile.at("/data/displayNameSnapshot").asText()).isEqualTo(displayName);
        assertThat(profile.at("/data/minecraftId").asText()).isEqualTo(MC_ID);
        assertThat(profile.at("/data/minecraftUuid").asText()).isEqualTo(MC_UUID);
        assertThat(profile.at("/data/status").asText()).isEqualTo("ACTIVE");
        assertThat(profile.at("/data/displayNameSnapshot").asText()).doesNotContain("Usr ");

        // auth 状态也被提升为 ACTIVE
        JsonNode me = performJson(get("/api/v1/auth/me").header("Authorization", bearer(token)), 200);
        assertThat(me.at("/data/status").asText()).isEqualTo("ACTIVE");

        // 8) 漏洞 B：已是成员不能再走准入、不能再开考
        JsonNode progress = performJson(get("/api/v1/onboarding/me/progress")
                .header("Authorization", bearer(token)), 200);
        assertThat(progress.at("/data/nextAction/step").asText()).isEqualTo("MEMBER_EXISTS");
        assertThat(progress.at("/data/profileSummary/memberId").asText()).isEqualTo(memberId);
        assertThat(progress.at("/data/profileSummary/status").asText()).isEqualTo("ACTIVE");
        performJson(post("/api/v1/onboarding/me/start").header("Authorization", bearer(token)),
                Map.of("idempotencyKey", "real-flow-restart-" + run), 409, 43812);
        performJson(patch("/api/v1/onboarding/me/direction").header("Authorization", bearer(token)),
                Map.of("reviewDirection", "GENERAL", "serverType", "MODPACK",
                        "idempotencyKey", "real-flow-dir-again-" + run), 409, 43812);
        performJson(post("/api/v1/exams/me/sessions").header("Authorization", bearer(token)),
                Map.of("stage", "GENERAL", "applicationId", applicationId,
                        "idempotencyKey", "real-flow-exam-again-" + run), 409, 43911);
    }

    private Map<String, Object> rulesBody(String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("confirmed", true);
        body.put("ruleContentId", "rule-current");
        body.put("ruleVersion", "2026-05-22");
        body.put("idempotencyKey", idempotencyKey);
        return body;
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private JsonNode performJson(MockHttpServletRequestBuilder builder, int status) throws Exception {
        MvcResult result = mvc.perform(builder.accept(MediaType.APPLICATION_JSON))
                .andExpect(status().is(status))
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode performJson(MockHttpServletRequestBuilder builder, Object body, int status) throws Exception {
        MvcResult result = mvc.perform(builder
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(body))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().is(status))
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode performJson(MockHttpServletRequestBuilder builder, Object body, int status, int code) throws Exception {
        JsonNode node = performJson(builder, body, status);
        assertThat(node.at("/code").asInt()).isEqualTo(code);
        return node;
    }
}
