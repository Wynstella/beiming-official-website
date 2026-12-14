package cn.beiming.exam;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 场次「规则型字段」真落库的契约测试（EXAM-PERSIST 系列）。
 *
 * <p>起因：2026-12-14 补 exam_sessions 假持久化时，拿 {@code ExamSessionRecord} 的字段名
 * 逐个对 {@code information_schema.columns}，发现 {@code server_type} /
 * {@code retake_authorized} / {@code qualification_revocation} 三个也不在表里。
 *
 * <p>它们不是展示字段，都在业务流程里被读：
 * <ul>
 *   <li>{@code retake_authorized} 最要命 —— {@code createSession} 的方向卷前检查靠它判
 *       「上一场没过的人有没有被管理员放行」。重启归 null 等于把已放行的重考重新锁死（43916）；</li>
 *   <li>{@code server_type} 决定「这卷按哪个服出」，还会写进白名单交接快照；</li>
 *   <li>{@code qualification_revocation} 是「这人为什么在重考」的唯一凭据。</li>
 * </ul>
 *
 * <p>这里**走 {@code loadSessions()}** 而不是直接查库：那正是进程启动时读回场次的那条路径，
 * 验的是「重启后读到什么」，跟「库里存了什么」是两件事 —— 只改 SELECT 不改映射时，
 * 库里对、读回来还是错。
 */
@SpringBootTest(
        classes = cn.beiming.admission.AdmissionCoreServiceApplication.class,
        properties = {
                "spring.autoconfigure.exclude=",
                "spring.flyway.enabled=true",
                "exam.test-controls.enabled=false",
                "exam.auth.stub-tokens-enabled=true"
        }
)
@Testcontainers
@AutoConfigureMockMvc
@DisplayName("场次规则型字段（服型/重考放行/撤销块）真落库")
class ExamSessionRuleFieldsPersistenceTest {

    // Docker 29 的 API 版本高于 Testcontainers 默认协商上限
    static {
        System.setProperty("api.version", System.getProperty("api.version", "1.40"));
    }

    @Container
    @SuppressWarnings("resource")
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @Autowired
    ApplicationContext context;

    @Autowired
    MockMvc mvc;

    private final ObjectMapper json = new ObjectMapper();

    /** 包级接口，按 bean 名取（不能当 @Autowired 类型声明用法以外的用途）。 */
    private cn.beiming.admission.persistence.ExamPersistence persistence() {
        return context.getBean("examPersistence", cn.beiming.admission.persistence.ExamPersistence.class);
    }

    @Test
    @DisplayName("EXAM-PERSIST-001 三个列都建出来了，默认值口径正确")
    void columnsExistWithDefaults() throws Exception {
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT column_name, is_nullable, column_default FROM information_schema.columns "
                             + "WHERE table_name='exam_sessions' "
                             + "AND column_name IN ('server_type','retake_authorized','qualification_revocation') "
                             + "ORDER BY column_name")) {
            try (var rs = ps.executeQuery()) {
                StringBuilder found = new StringBuilder();
                while (rs.next()) {
                    found.append(rs.getString("column_name"))
                         .append(" nullable=").append(rs.getString("is_nullable"))
                         .append(" default=").append(rs.getString("column_default"))
                         .append("; ");
                }
                String detail = found.toString();
                assertThat(detail)
                        .as("V50 必须建出这三个列；缺了它们，重启后重考放行位归 null（43916）")
                        .contains("server_type")
                        .contains("retake_authorized")
                        .contains("qualification_revocation");
                // retake_authorized 必须是 NOT NULL DEFAULT false：字段是 Boolean，
                // 业务流程只认 TRUE，可空会让「有没有放行」多出第三种状态。
                assertThat(detail).containsPattern("retake_authorized nullable=NO");
                assertThat(detail).containsPattern("retake_authorized .*false");
            }
        }
    }

    @Test
    @DisplayName("EXAM-PERSIST-002 库里写进去的值，loadSessions() 能原样读回来")
    void loadSessionsReadsRuleFields() throws Exception {
        String sessionId = "exam-rule-fields";
        seedSession(sessionId);

        Map<String, Object> row = findLoaded(sessionId);

        assertThat(row.get("serverType"))
                .as("server_type 落库后必须读回 SURVIVAL，否则白名单交接快照会丢掉服型依据")
                .isEqualTo("SURVIVAL");
        assertThat(row.get("retakeAuthorized"))
                .as("retake_authorized=true 必须读回 true：读成 null/false 就把管理员放行的重考锁回去了")
                .isEqualTo(Boolean.TRUE);
        Map<String, Object> revocation = castMap(row.get("qualificationRevocation"));
        assertThat(revocation).as("撤销块要能读回整个 jsonb").isNotNull();
        assertThat(revocation.get("reason")).isEqualTo("连续两次未达及格线");
        assertThat(revocation.get("revokedBy")).isEqualTo("usr_admin_seed");
    }

    @Test
    @DisplayName("EXAM-PERSIST-003 没被撤销过的场次读回空撤销块，不是报错")
    void plainSessionHasNoRevocation() throws Exception {
        String sessionId = "exam-rule-plain";
        seedSession(sessionId, false);

        Map<String, Object> row = findLoaded(sessionId);
        assertThat(row.get("retakeAuthorized")).isEqualTo(Boolean.FALSE);
        // 判据是 isNull 而不是「空集合也行」：readJson 对 NULL 给空 List、mapOfObject 再变成
        // Map.of()，sessionFromRow 里已把空集合归一成 null。若哪天有人去掉那个归一，
        // 「没撤销过」就会以空壳 map 混进 sessionView，这条会红。
        assertThat(row.get("qualificationRevocation"))
                .as("没被撤销过的场次是「没有这回事」，读回来应为 null，不是空 map 空壳")
                .isNull();
    }

    @Test
    @DisplayName("EXAM-PERSIST-004 两服通用的场次 server_type 读回 null（有意的空，不是漏填）")
    void genericSessionHasNullServerType() throws Exception {
        String sessionId = "exam-rule-generic";
        seedSession(sessionId, true, null);

        Map<String, Object> row = findLoaded(sessionId);
        assertThat(row.get("serverType"))
                .as("null = 两服通用模板，这是合法值，不能当成「没存进去」")
                .isNull();
    }

    @Test
    @DisplayName("EXAM-PERSIST-005 管理台列表要下发 serverType（库里对、接口不发 = 前端读不到）")
    void adminListExposesServerType() throws Exception {
        String sessionId = "exam-rule-view";
        seedSession(sessionId);
        refreshStore();

        JsonNode item = adminListItem(sessionId);
        assertThat(item.has("serverType"))
                .as("sessionView 必须带 serverType 这个键；缺了它前端和下游交接都拿不到服型")
                .isTrue();
        assertThat(item.get("serverType").asText())
                .as("server_type 库里是 SURVIVAL，接口也得是 SURVIVAL")
                .isEqualTo("SURVIVAL");
    }

    @Test
    @DisplayName("EXAM-PERSIST-006 撤销块对 ADMIN 可见 —— adminSessions 不能恒传 admin=false")
    void revocationVisibleToAdmin() throws Exception {
        String sessionId = "exam-rule-adminonly";
        seedSession(sessionId);
        refreshStore();

        JsonNode item = adminListItem(sessionId);
        // 曾经这里恒为 null：adminSessions 里 sessionView(session, false) 写死了 false，
        // 于是管理员在列表里看不到撤销块，跟「没被撤销过」完全无法区分（2026-12-14 真机走查）。
        assertThat(item.get("qualificationRevocation").isNull())
                .as("管理员必须看得到撤销块 —— 那是「这人为什么在重考」的唯一凭据")
                .isFalse();
        assertThat(item.get("qualificationRevocation").get("reason").asText())
                .isEqualTo("连续两次未达及格线");
    }

    @Test
    @DisplayName("EXAM-PERSIST-007 考生看自己的场次：serverType 恒为 null，只有键没有值")
    void studentViewHidesServerType() throws Exception {
        String sessionId = "exam-rule-student";
        // userId 用 "user"：stub token user-token 解析出的就是这个人，/me/sessions 才查得到这条。
        seedSession(sessionId, true, "SURVIVAL", "user");
        refreshStore();

        String body = mvc.perform(get("/api/v1/exams/me/sessions")
                        .header("Authorization", "Bearer user-token")
                        .param("pageSize", "100"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode item = null;
        for (JsonNode candidate : json.readTree(body).path("data").path("items")) {
            if (sessionId.equals(candidate.path("sessionId").asText())) item = candidate;
        }
        assertThat(item).as("考生列表里必须能拿到自己的场次；响应=" + body).isNotNull();
        // 花蝉 2026-12-14 定：serverType 与 qualificationRevocation 同一口径，只给 ADMIN/OWNER。
        // 键保留（前端类型里有这个字段，缺键会让结构校验报错），值必须为 null。
        assertThat(item.has("serverType")).as("键要留着，前端 ExamSessionView 声明了这个字段").isTrue();
        assertThat(item.get("serverType").isNull())
                .as("库里是 SURVIVAL，考生视图必须是 null —— 服型能反推卷面构成")
                .isTrue();
        assertThat(item.get("qualificationRevocation").isNull())
                .as("考生本来就看不到撤销块，这条是和 serverType 一起锁住的对照项")
                .isTrue();
    }

    @Test
    @DisplayName("EXAM-PERSIST-008 HELPER 能看场次列表，但看不到撤销块和服型")
    void helperSeesListButNotRevocation() throws Exception {
        String sessionId = "exam-rule-helper";
        seedSession(sessionId);
        refreshStore();

        String body = mvc.perform(get("/api/v1/exams/admin/sessions")
                        .header("Authorization", "Bearer helper-token")
                        .param("pageSize", "100"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode item = null;
        for (JsonNode candidate : json.readTree(body).path("data").path("items")) {
            if (sessionId.equals(candidate.path("sessionId").asText())) item = candidate;
        }
        assertThat(item).as("HELPER 有权看场次列表（requireAny 里含 HELPER）").isNotNull();
        // 判断依据：HELPER 能阅卷但不能放行重考/剔除资格（那两个只给 ADMIN/OWNER），
        // 撤销块回答的是「这人为什么在重考」，属于操作凭据，帮助者不该看到。
        assertThat(item.get("qualificationRevocation").isNull())
                .as("HELPER 不该看到撤销块 —— 花蝉 2026-12-14 确认的口径")
                .isTrue();
        assertThat(item.get("serverType").isNull())
                .as("serverType 跟着 admin 标志走，HELPER 也是 null")
                .isTrue();
    }

    @Test
    @DisplayName("EXAM-PERSIST-009 管理员详情视图仍能看到 serverType（屏蔽不能屏蔽过头）")
    void adminDetailStillSeesServerType() throws Exception {
        String sessionId = "exam-rule-admindetail";
        seedSession(sessionId);
        refreshStore();

        String body = mvc.perform(get("/api/v1/exams/admin/sessions/" + sessionId)
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode data = json.readTree(body).path("data");
        assertThat(data.get("serverType").asText())
                .as("管理员详情必须仍是真实服型；屏蔽只针对考生与 HELPER")
                .isEqualTo("SURVIVAL");
        assertThat(data.get("qualificationRevocation").isNull()).isFalse();
    }

    @Test
    @DisplayName("EXAM-PERSIST-010 重启后成绩摘要要读回 totalScore/finalPassed/objectivePassed，不能只回填 objectiveScore")
    void scoreSummaryFieldsSurviveReload() throws Exception {
        // 通用卷全客观题（tpl-general：单选 10 + 判断 10，passScore 20、objectivePassScore 20），
        // 两题都答对 → 客观 20 分 → 自动通过。这条路径没有人工分，字段最少，最不容易被别的逻辑掩盖。
        String sessionId = createGeneralSession("general-token");
        submitAnswers("general-token", sessionId, List.of(
                Map.of("questionId", "q-general-single", "selectedOptionIds", List.of("A")),
                Map.of("questionId", "q-general-true", "selectedOptionIds", List.of("A"))));

        // 关键一步：丢掉内存、从库重新加载。不清这一步，断言只能证明「刚才判分算对了」，
        // 证明不了「重启后还读得回来」—— 而后者才是这条要验的。
        refreshStore();

        String body = mvc.perform(get("/api/v1/exams/admin/sessions/" + sessionId)
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode summary = json.readTree(body).path("data").path("scoreSummary");

        assertThat(summary.path("objectiveScore").asInt())
                .as("客观分本来就在回填，作为对照项：它绿而下面几条红，说明问题只在漏掉的那几个字段")
                .isEqualTo(20);
        // 下面三条是 2026-12-14 实测到的假持久化：库里 score_summary 明明白白写着
        // {totalScore:20, finalPassed:true, objectivePassed:true}，重启后接口却回 null/false，
        // 于是 result=PASSED 的卷子在后台详情里显示「未通过」。
        assertThat(summary.path("objectivePassed").asBoolean())
                .as("库里 objectivePassed=true，重启后必须是 true —— 回成 false 等于判语直接反过来")
                .isTrue();
        assertThat(summary.path("totalScore").isNull())
                .as("库里 totalScore=20，重启后不该是 null")
                .isFalse();
        assertThat(summary.path("totalScore").asInt()).isEqualTo(20);
        assertThat(summary.path("finalPassed").isNull())
                .as("库里 finalPassed=true，重启后不该是 null —— 它和 result=PASSED 必须自洽")
                .isFalse();
        assertThat(summary.path("finalPassed").asBoolean()).isTrue();
        assertThat(json.readTree(body).path("data").path("result").asText())
                .as("result 与成绩摘要不能互相矛盾：这条绿的，上面几条红，就是最刺眼的那种不一致")
                .isEqualTo("PASSED");
    }

    @Test
    @DisplayName("EXAM-PERSIST-011 重启后管理台仍能读到考生作答（answer_snapshot 不能写死空数组）")
    void answersSurviveReload() throws Exception {
        passGeneralExam("cancel-token");
        String sessionId = createDirectionSession("cancel-token");
        List<Map<String, Object>> answers = List.of(
                Map.of("questionId", "q-redstone-single", "selectedOptionIds", List.of("A")),
                Map.of("questionId", "q-redstone-multiple", "selectedOptionIds", List.of("A", "C")),
                Map.of("questionId", "q-redstone-short", "textAnswer", "先测再生效，出错能回滚"));
        submitAnswers("cancel-token", sessionId, answers);

        refreshStore();

        String body = mvc.perform(get("/api/v1/exams/admin/sessions/" + sessionId)
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode sheet = json.readTree(body).path("data").path("answerSheet").path("answers");

        // 现状：upsertSession 把 answer_snapshot 写死成 json(List.of())，真答案只进了
        // exam_answer_sheets（那张表全仓没有 SELECT）。后果是已交的卷子在阅卷人眼里是空白的：
        // 有问答题的卷子必须人工给分，看不到作答就无从判分。
        assertThat(sheet.size())
                .as("提交了 3 条答案，重启后管理台必须读得到 3 条；0 条说明 answer_snapshot 没落真数据")
                .isEqualTo(3);
        boolean hasShortText = false;
        for (JsonNode answer : sheet) {
            if ("q-redstone-short".equals(answer.path("questionId").asText())) {
                hasShortText = "先测再生效，出错能回滚".equals(answer.path("textAnswer").asText());
            }
        }
        assertThat(hasShortText)
                .as("问答题的原文必须原样读回 —— 阅卷人按它给分，读丢了这条卷子就只能凭印象打")
                .isTrue();
    }

    @Test
    @DisplayName("EXAM-PERSIST-012 重启后补充作答的题号清单还在（否则补交一律被判「不在清单里」）")
    void supplementQuestionIdsSurviveReload() throws Exception {
        passGeneralExam("supplement-token");
        String sessionId = createDirectionSession("supplement-token");
        // 先交卷进 PENDING_MANUAL_REVIEW，才有资格被要求补充。
        submitAnswers("supplement-token", sessionId, List.of(
                Map.of("questionId", "q-redstone-single", "selectedOptionIds", List.of("A")),
                Map.of("questionId", "q-redstone-multiple", "selectedOptionIds", List.of("A", "C")),
                Map.of("questionId", "q-redstone-short", "textAnswer", "第一版")));

        mvc.perform(patch("/api/v1/exams/admin/sessions/" + sessionId + "/request-supplement")
                        .header("Authorization", "Bearer admin-token")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of(
                                "questionIds", List.of("q-redstone-short"),
                                "publicComment", "请把回滚方案写清楚",
                                "supplementDueAt", java.time.Instant.now().plusSeconds(7L * 24 * 3600).toString(),
                                "reason", "supplement request",
                                "idempotencyKey", "supp-" + UUID.randomUUID()))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());

        refreshStore();

        // supplementQuestionIds 没有独立列，正式落点是 supplement_request.questionIds。
        // 不回填的症状很隐蔽：场次状态仍是 NEEDS_SUPPLEMENT，页面也提示要补交，
        // 但考生一提交就被 409/43916「question not requested」顶回来 —— 补充功能整体死掉。
        mvc.perform(patch("/api/v1/exams/me/sessions/" + sessionId + "/supplement")
                        .header("Authorization", "Bearer supplement-token")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of(
                                "answers", List.of(Map.of("questionId", "q-redstone-short", "textAnswer", "先灰度再全量，随时可回滚")),
                                "idempotencyKey", "supp-submit-" + UUID.randomUUID()))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.status").value("SUPPLEMENT_SUBMITTED"));
    }

    @Test
    @DisplayName("EXAM-PERSIST-013 存草稿后重启，paper 仍能读回未交的作答与 lastSavedAt")
    void draftAnswersSurviveReload() throws Exception {
        String sessionId = createGeneralSession("cancel-token");
        List<Map<String, Object>> draft = List.of(
                Map.of("questionId", "q-general-single", "selectedOptionIds", List.of("A")));

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/v1/exams/me/sessions/" + sessionId + "/answers")
                        .header("Authorization", "Bearer cancel-token")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of(
                                "answers", draft,
                                "idempotencyKey", "save-" + UUID.randomUUID()))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());

        // 草稿的落库点在 exam_sessions.answer_snapshot + last_saved_at；exam_answer_sheets 只是留痕。
        // 只写留痕不写场次行时：页面上「已自动保存」闪一下，重启后一个字都读不回来，
        // lastSavedAt 也一直是 null —— 答题中途关标签照样全丢，跟没存一样。
        refreshStore();

        String body = mvc.perform(get("/api/v1/exams/me/sessions/" + sessionId + "/paper")
                        .header("Authorization", "Bearer cancel-token"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode data = json.readTree(body).path("data");

        assertThat(data.path("answers").isMissingNode())
                .as("paper 必须带 answers 让答题页恢复草稿；缺这个字段前端只能从空白开始")
                .isFalse();
        assertThat(data.path("answers").size())
                .as("存了 1 条草稿，重启后重新进卷面必须回填 1 条")
                .isEqualTo(1);
        assertThat(data.path("answers").get(0).path("questionId").asText()).isEqualTo("q-general-single");
        assertThat(data.path("lastSavedAt").isNull())
                .as("lastSavedAt 要跟着落库：null 等于「从没存过」，前端没法告诉考生草稿是否还在")
                .isFalse();
        assertThat(data.path("sessionId").asText()).isEqualTo(sessionId);
    }

    // ── 辅助 ──

    /** 开一张通用卷（不看申请、不用 applicationId），返回 sessionId。 */
    private String createGeneralSession(String token) throws Exception {
        String body = mvc.perform(post("/api/v1/exams/me/sessions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of(
                                "stage", "GENERAL",
                                "idempotencyKey", "create-general-" + UUID.randomUUID()))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).path("data").path("sessionId").asText();
    }

    /** 开一张方向卷（tpl-redstone：客观 20 + 问答 30）。 */
    private String createDirectionSession(String token) throws Exception {
        String body = mvc.perform(post("/api/v1/exams/me/sessions")
                        .header("Authorization", "Bearer " + token)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of(
                                "applicationId", "app-ready",
                                "stage", "DIRECTION",
                                "idempotencyKey", "create-direction-" + UUID.randomUUID()))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).path("data").path("sessionId").asText();
    }

    @Test
    @DisplayName("EXAM-PERSIST-014 HELPER 打开后台详情时不能拿到正确答案与参考答案")
    void helperDetailMustNotLeakAnswerKey() throws Exception {
        String sessionId = "exam-rule-keyleak";
        // 顺序要紧：先改库再 refreshStore。反过来的话内存里还是空题表，
        // 接口照旧返回 items:[]，红得跟「视图没带答案」毫无关系。
        seedSession(sessionId, false, "SURVIVAL", "usr_rule_keyleak");
        // 场次里塞一张带答案的卷子：阅卷（打分）不需要 correctOptionIds，
        // 但「能阅卷」被顺手写成了 paperView(..., true)，答案就跟着下发。
        seedPaperWithAnswerKey(sessionId);
        refreshStore();

        String body = mvc.perform(get("/api/v1/exams/admin/sessions/" + sessionId)
                        .header("Authorization", "Bearer helper-token"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode questions = json.readTree(body).path("data").path("paper").path("questions");
        assertThat(questions.isArray()).as("HELPER 仍应能打开详情、看到卷面题目").isTrue();
        assertThat(questions.size()).as("题面要照常给，屏蔽的只是答案").isGreaterThan(0);
        for (JsonNode question : questions) {
            assertThat(question.has("correctOptionIds"))
                    .as("HELPER 不该拿到正确答案：%s。他有阅卷权但没有改卷权，"
                            + "拿到答案就能抄给正在考的考生（2026-12-14 真机实测 15/15 题全泄）",
                            question.path("questionId").asText())
                    .isFalse();
            assertThat(question.has("referenceAnswer"))
                    .as("HELPER 不该拿到参考答案：%s", question.path("questionId").asText())
                    .isFalse();
            assertThat(question.path("stem").asText())
                    .as("题干必须保留，否则 HELPER 打不开卷面")
                    .isNotEmpty();
        }
    }

    @Test
    @DisplayName("EXAM-PERSIST-015 管理员详情仍要带正确答案（屏蔽不能屏蔽过头）")
    void adminDetailStillHasAnswerKey() throws Exception {
        String sessionId = "exam-rule-keyadmin";
        seedSession(sessionId, false, "SURVIVAL", "usr_rule_keyadmin");
        seedPaperWithAnswerKey(sessionId);
        refreshStore();

        String body = mvc.perform(get("/api/v1/exams/admin/sessions/" + sessionId)
                        .header("Authorization", "Bearer admin-token"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().getResponse().getContentAsString();

        JsonNode first = json.readTree(body).path("data").path("paper").path("questions").path(0);
        assertThat(first.path("correctOptionIds").isArray())
                .as("ADMIN 详情必须照常拿到正确答案")
                .isTrue();
        assertThat(first.path("correctOptionIds").path(0).asText()).isEqualTo("A");
    }

    /**
     * 给某个场次的 paper_snapshot 塞一道带正确答案的题。
     *
     * <p>必须在 {@code seedSession} 之后单独改：直插时 paper_snapshot 写的是空题表，
     * 只有题目在场次快照里，才能验「卷面下发时答案跟不跟着走」。
     */
    private void seedPaperWithAnswerKey(String sessionId) throws Exception {
        String paper = "{\"paperId\":\"paper-" + sessionId + "\",\"questions\":[{"
                + "\"questionId\":\"q-key-1\",\"version\":1,\"type\":\"SINGLE_CHOICE\","
                + "\"reviewDirection\":\"REDSTONE\",\"serverType\":\"SURVIVAL\",\"difficulty\":\"NORMAL\","
                + "\"stem\":\"红石中继器默认延时是多少刻？\","
                + "\"options\":[{\"optionId\":\"A\",\"text\":\"1刻\"},{\"optionId\":\"B\",\"text\":\"2刻\"}],"
                + "\"correctOptionIds\":[\"A\"],\"referenceAnswer\":\"中继器默认 1 刻\","
                + "\"score\":10,\"tags\":[],\"status\":\"ACTIVE\"}]}";
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE exam_sessions SET paper_snapshot = CAST(? AS jsonb) WHERE session_id = ?")) {
            ps.setString(1, paper);
            ps.setString(2, sessionId);
            ps.executeUpdate();
        }
    }

    private void submitAnswers(String token, String sessionId, List<Map<String, Object>> answers) throws Exception {
        mvc.perform(post("/api/v1/exams/me/sessions/" + sessionId + "/submit")
                        .header("Authorization", "Bearer " + token)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of(
                                "answers", answers,
                                "idempotencyKey", "submit-" + UUID.randomUUID()))))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }

    /**
     * 让这个人先通过通用卷 —— 方向卷的闸门要求 {@code generalExamPassed(userId)}。
     *
     * <p>不先做这一步，方向卷创建会被 409/43917「general exam not passed」顶回来。
     * 那是**闸门在正常工作**，不是被测的 bug；测试要验的是重启读回，不该被闸门挡住。
     */
    private void passGeneralExam(String token) throws Exception {
        String sessionId = createGeneralSession(token);
        submitAnswers(token, sessionId, List.of(
                Map.of("questionId", "q-general-single", "selectedOptionIds", List.of("A")),
                Map.of("questionId", "q-general-true", "selectedOptionIds", List.of("A"))));
    }


    /**
     * 走真实接口取管理台列表里的一条。
     *
     * <p>为什么不直接调 sessionView：这一轮两个 bug 都出在「视图拼装 / 调用方传参」这一层 ——
     * sessionView 没带 serverType、adminSessions 又恒传 admin=false。只测 record 或只测 map
     * 都发现不了，必须从接口出去看。
     */
    private JsonNode adminListItem(String sessionId) throws Exception {
        String body = mvc.perform(get("/api/v1/exams/admin/sessions")
                        .header("Authorization", "Bearer admin-token")
                        .param("status", "AUTO_FAILED")
                        .param("pageSize", "100"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andReturn().getResponse().getContentAsString();
        for (JsonNode item : json.readTree(body).path("data").path("items")) {
            if (sessionId.equals(item.path("sessionId").asText())) {
                return item;
            }
        }
        throw new AssertionError("管理台列表里找不到 " + sessionId + "；响应=" + body);
    }


    private Connection connect() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    /** 走持久化层的读回路径，这才是「重启后模块看到什么」。 */
    @SuppressWarnings("unchecked")
    private Map<String, Object> findLoaded(String sessionId) {
        List<Map<String, Object>> rows = persistence().loadSessions();
        for (Map<String, Object> row : rows) {
            if (sessionId.equals(row.get("sessionId"))) {
                return row;
            }
        }
        throw new AssertionError("loadSessions() 里找不到 " + sessionId + "；共 " + rows.size() + " 行");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : null;
    }

    /**
     * 让内存里的 sessions 跟上刚直插的库数据。
     *
     * <p>为什么必须这一步：{@code adminSessions} 读的是 {@code ExamStore.sessions} 这个内存 map，
     * 不是库。测试用 JDBC 直插一条，库里有、内存没有，接口就会返回 {@code items: []} ——
     * 那不是「视图没带字段」，是「压根没这条数据」，两种红看起来一样但修法完全不同。
     *
     * <p>{@code loadPersistedSessions()} 是启动时读库的那个方法，private 只能反射调。
     * 之所以不复用它上面的 {@code seed()}：那条路径在「库里已有真实数据」时会跳过 seed，
     * 走的不是我们想验的分支。
     */
    private void refreshStore() throws Exception {
        Object store = context.getBean("examStore");
        var method = store.getClass().getDeclaredMethod("loadPersistedSessions");
        method.setAccessible(true);
        method.invoke(store);
    }

    private void seedSession(String sessionId) throws Exception {
        seedSession(sessionId, true);
    }

    private void seedSession(String sessionId, boolean withRevocation) throws Exception {
        seedSession(sessionId, withRevocation, "SURVIVAL");
    }

    private void seedSession(String sessionId, boolean withRevocation, String serverType) throws Exception {
        seedSession(sessionId, withRevocation, serverType, "usr_rule_" + sessionId);
    }

    private void seedSession(String sessionId, boolean withRevocation, String serverType, String userId) throws Exception {
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO exam_sessions("
                             + "id, session_id, application_id, onboarding_handoff_version, user_id, display_name_snapshot,"
                             + " minecraft_binding_snapshot, review_direction, stage, origin, attempt_type, difficulty, status,"
                             + " result, template_id, template_version, paper_id, paper_snapshot, answer_snapshot,"
                             + " pass_score, objective_pass_score, time_limit_minutes, server_type,"
                             + " retake_authorized, qualification_revocation, expires_at, started_at, created_at, updated_at)"
                             + " VALUES (?,?,?,?,?,?,CAST(? AS jsonb),?,?,?,?,?,?,?,?,?,?,CAST(? AS jsonb),CAST(? AS jsonb),"
                             + "?,?,?,?,?,CAST(? AS jsonb),NULL,now(),now(),now())")) {
            ps.setObject(1, UUID.randomUUID());
            ps.setString(2, sessionId);
            ps.setString(3, "app-" + sessionId);
            ps.setInt(4, 1);
            ps.setString(5, userId);
            ps.setString(6, "规则字段走查");
            ps.setString(7, "{\"source\":\"MANUAL_VERIFICATION\",\"minecraftId\":\"RuleUser\"}");
            ps.setString(8, "REDSTONE");
            ps.setString(9, "DIRECTION");
            ps.setString(10, "IMMEDIATE");
            ps.setString(11, "FIRST_TIME");
            ps.setString(12, "NORMAL");
            ps.setString(13, "AUTO_FAILED");
            ps.setString(14, "FAILED");
            ps.setString(15, "tpl-redstone");
            ps.setInt(16, 1);
            ps.setString(17, "paper-" + sessionId);
            ps.setString(18, "{\"paperId\":\"paper-" + sessionId + "\",\"questions\":[]}");
            ps.setString(19, "[]");
            ps.setInt(20, 90);
            ps.setInt(21, 90);
            ps.setInt(22, 20);
            ps.setString(23, serverType);
            ps.setBoolean(24, withRevocation);
            if (withRevocation) {
                ps.setString(25, "{\"revokedBy\":\"usr_admin_seed\",\"revokedByDisplayName\":\"admin\","
                        + "\"reason\":\"连续两次未达及格线\",\"revokedFromStatus\":\"MANUAL_PASSED\"}");
            } else {
                ps.setString(25, null);
            }
            ps.executeUpdate();
        }
    }
}
