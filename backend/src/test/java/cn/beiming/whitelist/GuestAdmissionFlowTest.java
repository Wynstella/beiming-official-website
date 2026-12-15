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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 游客（GUEST）准入全链路（2026-12-15 方案 A 落地）。
 *
 * <p>走真实 handoff（stub-handoffs-enabled=false），跨 onboarding / exam / whitelist 三个模块，
 * 锁住这条正常流程：
 * <pre>
 *   登记 → 确认资料 → 确认守则 → 通用卷 PASSED → 选 GUEST（方向固定 TRAINEE）→ advance
 *   → 见习方向卷 PASSED → 提交白名单申请（PENDING_REVIEW，不自动放行）
 * </pre>
 *
 * <p>同时锁住三处 2026-12-15 修的漏洞：
 * <ol>
 *   <li>游客只能选 TRAINEE，选红石等方向 400/40001；</li>
 *   <li>通用卷的 PASSED 不能拿来申请 GUEST（409/44010）；</li>
 *   <li>库里只有 SURVIVAL 的 TRAINEE 模板时，游客出见习方向卷不能卡 43914
 *       （latestTemplate 需要回退到同方向同难度的其它服型模板）。</li>
 * </ol>
 */
@SpringBootTest(classes = AdmissionCoreServiceApplication.class, properties = {
        "server.port=8131",
        "onboarding.auth.stub-tokens-enabled=true",
        "exam.auth.stub-tokens-enabled=true",
        "whitelist.auth.stub-tokens-enabled=true",
        "whitelist.stub-handoffs-enabled=false"
})
@AutoConfigureMockMvc
class GuestAdmissionFlowTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Test
    @DisplayName("GUEST-FLOW：通用卷 → 见习方向卷 → 白名单申请（人工审核），通用卷 PASSED 不能冒充方向卷")
    void guestFlowEndToEnd() throws Exception {
        // 1) 登记
        JsonNode started = performJson(post("/api/v1/onboarding/me/start")
                .header("Authorization", bearer("user-token")),
                Map.of("idempotencyKey", "guest-flow-start-1"), 201);
        String applicationId = started.at("/data/applicationId").asText();
        assertThat(applicationId).startsWith("app-");

        // 2) 确认资料 + 守则
        performJson(patch("/api/v1/onboarding/me/profile-confirmation")
                .header("Authorization", bearer("user-token")),
                Map.of("confirmed", true, "idempotencyKey", "guest-flow-profile-1"), 200);
        performJson(patch("/api/v1/onboarding/me/rules-confirmation")
                .header("Authorization", bearer("user-token")),
                rulesBody("guest-flow-rules-1"), 200);

        // 3) 通用卷 PASSED
        JsonNode general = performJson(post("/api/v1/exams/me/sessions")
                        .header("Authorization", bearer("user-token")),
                Map.of("stage", "GENERAL", "applicationId", applicationId,
                        "idempotencyKey", "guest-flow-general-create"), 201);
        String generalSessionId = general.at("/data/sessionId").asText();
        JsonNode generalSubmitted = performJson(post("/api/v1/exams/me/sessions/" + generalSessionId + "/submit")
                        .header("Authorization", bearer("user-token")),
                Map.of("idempotencyKey", "guest-flow-general-submit", "answers", generalAnswers()), 200);
        assertThat(generalSubmitted.at("/data/result").asText()).isEqualTo("PASSED");

        // 3.5) 只有通用卷 PASSED 时拿它申请 GUEST：必须 409/44010（还没考见习方向卷）
        performJson(post("/api/v1/whitelist/me/applications")
                        .header("Authorization", bearer("user-token")),
                guestCreateBody(generalSessionId, "guest-flow-wl-too-early"), 409, 44010);

        // 4) 选服型：GUEST + 非 TRAINEE → 400/40001；GUEST + TRAINEE → 200
        performJson(patch("/api/v1/onboarding/me/direction")
                        .header("Authorization", bearer("user-token")),
                Map.of("reviewDirection", "REDSTONE", "serverType", "GUEST",
                        "idempotencyKey", "guest-flow-dir-bad"), 400, 40001);
        JsonNode direction = performJson(patch("/api/v1/onboarding/me/direction")
                        .header("Authorization", bearer("user-token")),
                Map.of("reviewDirection", "TRAINEE", "serverType", "GUEST",
                        "idempotencyKey", "guest-flow-dir-ok"), 200);
        assertThat(direction.at("/data/serverType").asText()).isEqualTo("GUEST");
        assertThat(direction.at("/data/reviewDirection").asText()).isEqualTo("TRAINEE");

        // 5) advance → READY_FOR_EXAM（GUEST 不是整合包，不能直接进白名单）
        JsonNode advanced = performJson(post("/api/v1/onboarding/me/advance")
                        .header("Authorization", bearer("user-token")),
                Map.of("idempotencyKey", "guest-flow-advance-1"), 200);
        assertThat(advanced.at("/data/status").asText()).isEqualTo("READY_FOR_EXAM");

        // 6) 库里只有 SURVIVAL 的 TRAINEE 模板（与线上现状一致）：游客也必须能开出见习方向卷
        seedTraineeTemplate("SURVIVAL");
        JsonNode dir = performJson(post("/api/v1/exams/me/sessions")
                        .header("Authorization", bearer("user-token")),
                Map.of("stage", "DIRECTION", "applicationId", applicationId,
                        "idempotencyKey", "guest-flow-dir-create"), 201);
        String dirSessionId = dir.at("/data/sessionId").asText();
        JsonNode paper = performJson(get("/api/v1/exams/me/sessions/" + dirSessionId + "/paper")
                .header("Authorization", bearer("user-token")), 200);
        JsonNode questions = paper.at("/data/questions");
        assertThat(questions.size()).isEqualTo(2);
        List<Map<String, Object>> answers = new java.util.ArrayList<>();
        for (JsonNode q : questions) {
            answers.add(Map.of("questionId", q.path("questionId").asText(),
                    "selectedOptionIds", List.of("A")));
        }
        JsonNode submitted = performJson(post("/api/v1/exams/me/sessions/" + dirSessionId + "/submit")
                        .header("Authorization", bearer("user-token")),
                Map.of("idempotencyKey", "guest-flow-dir-submit", "answers", answers), 200);
        assertThat(submitted.at("/data/result").asText()).isEqualTo("PASSED");

        // 7) 提交白名单申请：GUEST 认方向卷 PASSED；游客仍要人工审核（PENDING_REVIEW），不自动放行
        JsonNode wl = performJson(post("/api/v1/whitelist/me/applications")
                        .header("Authorization", bearer("user-token")),
                guestCreateBody(dirSessionId, "guest-flow-wl-create"), 201);
        assertThat(wl.at("/data/status").asText()).isEqualTo("PENDING_REVIEW");
        assertThat(wl.at("/data/result").asText()).isEqualTo("PENDING");
        assertThat(wl.at("/data/serverType").asText()).isEqualTo("GUEST");
        assertThat(wl.at("/data/reviewDirection").asText()).isEqualTo("TRAINEE");
    }

    private void seedTraineeTemplate(String serverType) throws Exception {
        String run = java.util.UUID.randomUUID().toString().substring(0, 8);
        for (String suffix : List.of("a", "b")) {
            JsonNode q = performJson(post("/api/v1/exams/admin/question-bank/questions")
                            .header("Authorization", bearer("admin-token")),
                    questionBody(run + suffix, serverType), 201);
            String qid = q.at("/data/questionId").asText();
            performJson(patch("/api/v1/exams/admin/question-bank/questions/" + qid)
                            .header("Authorization", bearer("admin-token")),
                    Map.of("status", "ACTIVE", "reason", "activate guest flow question",
                            "idempotencyKey", "guest-q-activate-" + run + suffix), 200);
        }
        Map<String, Object> tplBody = new LinkedHashMap<>();
        tplBody.put("name", "见习方向卷（游客流程测试）");
        tplBody.put("reviewDirection", "TRAINEE");
        tplBody.put("serverType", serverType);
        tplBody.put("difficulty", "NORMAL");
        tplBody.put("timeLimitMinutes", 20);
        tplBody.put("passScore", 20);
        tplBody.put("objectivePassScore", 20);
        tplBody.put("questionRules", List.of(Map.of("type", "SINGLE_CHOICE", "count", 2,
                "scoreEach", 10, "tags", List.of("见习"))));
        tplBody.put("retakeCooldownHours", 0);
        tplBody.put("reason", "guest flow trainee template");
        tplBody.put("idempotencyKey", "guest-tpl-create-" + run);
        JsonNode created = performJson(post("/api/v1/exams/admin/paper-templates")
                .header("Authorization", bearer("admin-token")), tplBody, 201);
        String templateId = created.at("/data/templateId").asText();
        performJson(patch("/api/v1/exams/admin/paper-templates/" + templateId + "/publish")
                        .header("Authorization", bearer("admin-token")),
                Map.of("reason", "publish guest trainee template",
                        "idempotencyKey", "guest-tpl-publish-" + run), 200);
    }

    private Map<String, Object> questionBody(String suffix, String serverType) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "SINGLE_CHOICE");
        body.put("reviewDirection", "TRAINEE");
        body.put("serverType", serverType);
        body.put("difficulty", "NORMAL");
        body.put("stem", "游客见习题 " + suffix + "：进服后第一件事应该做什么？");
        body.put("options", List.of(
                Map.of("optionId", "A", "label", "A", "text", "先读服规并问清楚规矩"),
                Map.of("optionId", "B", "label", "B", "text", "直接拿别人的东西")));
        body.put("correctOptionIds", List.of("A"));
        body.put("score", 10);
        body.put("tags", List.of("见习"));
        body.put("reason", "guest flow trainee question " + suffix);
        body.put("idempotencyKey", "guest-q-create-" + suffix);
        return body;
    }

    private Map<String, Object> guestCreateBody(String sessionId, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("examSessionId", sessionId);
        body.put("serverType", "GUEST");
        body.put("idempotencyKey", idempotencyKey);
        body.put("materials", List.of(Map.of("type", "TEXT", "title", "说明", "content", "游客申请说明")));
        return body;
    }

    private Map<String, Object> rulesBody(String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("confirmed", true);
        body.put("ruleContentId", "rule-current");
        body.put("ruleVersion", "2026-05-22");
        body.put("idempotencyKey", idempotencyKey);
        return body;
    }

    private List<Map<String, Object>> generalAnswers() {
        return List.of(
                Map.of("questionId", "q-general-single", "selectedOptionIds", List.of("A")),
                Map.of("questionId", "q-general-true", "selectedOptionIds", List.of("A")));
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
