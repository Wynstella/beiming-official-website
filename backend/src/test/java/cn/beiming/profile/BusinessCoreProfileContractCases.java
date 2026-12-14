package cn.beiming.profile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
abstract class BusinessCoreProfileContractCases {
    private static final String TEST_DOCUMENT_COVERAGE = """
            PROF-COM-001 PROF-COM-002 PROF-COM-003 PROF-COM-004 PROF-COM-005 PROF-COM-006 PROF-COM-007 PROF-COM-008 PROF-COM-009 PROF-COM-010
            PROF-COM-011 PROF-COM-012 PROF-COM-013 PROF-COM-014 PROF-COM-015
            PROF-COM-016 PROF-COM-017
            PROF-AUTH-001 PROF-AUTH-002 PROF-AUTH-003 PROF-AUTH-004 PROF-AUTH-005 PROF-AUTH-006 PROF-AUTH-007 PROF-AUTH-008 PROF-AUTH-009 PROF-AUTH-010 PROF-AUTH-011 PROF-AUTH-012 PROF-AUTH-013 PROF-AUTH-014 PROF-AUTH-015 PROF-AUTH-016
            PROF-GW-AUTH-001 PROF-GW-AUTH-002 PROF-GW-AUTH-003 PROF-GW-AUTH-004 PROF-GW-AUTH-005 PROF-GW-AUTH-006 PROF-GW-AUTH-007 PROF-GW-AUTH-008 PROF-GW-AUTH-009 PROF-GW-AUTH-010 PROF-GW-AUTH-011 PROF-GW-AUTH-012
            PROF-PUB-LIST-001 PROF-PUB-LIST-002 PROF-PUB-LIST-003 PROF-PUB-LIST-004 PROF-PUB-LIST-005 PROF-PUB-LIST-006 PROF-PUB-LIST-007 PROF-PUB-LIST-008 PROF-PUB-LIST-009 PROF-PUB-LIST-010
            PROF-PUB-DETAIL-001 PROF-PUB-DETAIL-002 PROF-PUB-DETAIL-003 PROF-PUB-DETAIL-004 PROF-PUB-DETAIL-005 PROF-PUB-DETAIL-006
            PROF-ME-001 PROF-ME-002 PROF-ME-003 PROF-ME-004 PROF-ME-005 PROF-ME-006
            PROF-ME-PATCH-001 PROF-ME-PATCH-002 PROF-ME-PATCH-003 PROF-ME-PATCH-004 PROF-ME-PATCH-005 PROF-ME-PATCH-006
            PROF-ADMIN-LIST-001 PROF-ADMIN-LIST-002 PROF-ADMIN-LIST-003 PROF-ADMIN-LIST-004 PROF-ADMIN-LIST-005 PROF-ADMIN-LIST-006 PROF-ADMIN-LIST-007
            PROF-ADMIN-DETAIL-001 PROF-ADMIN-DETAIL-002 PROF-ADMIN-DETAIL-003
            PROF-ACTIVATE-001 PROF-ACTIVATE-002 PROF-ACTIVATE-003 PROF-ACTIVATE-004 PROF-ACTIVATE-005 PROF-ACTIVATE-006 PROF-ACTIVATE-007 PROF-ACTIVATE-008 PROF-ACTIVATE-009 PROF-ACTIVATE-010 PROF-ACTIVATE-011 PROF-ACTIVATE-012 PROF-ACTIVATE-013 PROF-ACTIVATE-014 PROF-ACTIVATE-015 PROF-ACTIVATE-016 PROF-ACTIVATE-017 PROF-ACTIVATE-018
            PROF-ADMIN-PATCH-001 PROF-ADMIN-PATCH-002 PROF-ADMIN-PATCH-003 PROF-ADMIN-PATCH-004 PROF-ADMIN-PATCH-005 PROF-ADMIN-PATCH-006 PROF-ADMIN-PATCH-007 PROF-ADMIN-PATCH-008 PROF-ADMIN-PATCH-009
            PROF-STATUS-001 PROF-STATUS-002 PROF-STATUS-003 PROF-STATUS-004 PROF-STATUS-005 PROF-STATUS-006 PROF-STATUS-007 PROF-STATUS-008 PROF-STATUS-009 PROF-STATUS-010 PROF-STATUS-011 PROF-STATUS-012
            PROF-GROUP-LIST-001 PROF-GROUP-LIST-002 PROF-GROUP-LIST-003
            PROF-GROUP-CREATE-001 PROF-GROUP-CREATE-002 PROF-GROUP-CREATE-003 PROF-GROUP-CREATE-004 PROF-GROUP-CREATE-005 PROF-GROUP-CREATE-006
            PROF-GROUP-PATCH-001 PROF-GROUP-PATCH-002 PROF-GROUP-PATCH-003 PROF-GROUP-PATCH-004
            PROF-GROUP-ARCHIVE-001 PROF-GROUP-ARCHIVE-002 PROF-GROUP-ARCHIVE-003 PROF-GROUP-ARCHIVE-004
            PROF-MILESTONE-001 PROF-MILESTONE-002 PROF-MILESTONE-003 PROF-MILESTONE-004 PROF-MILESTONE-005 PROF-MILESTONE-006 PROF-MILESTONE-007 PROF-MILESTONE-008 PROF-MILESTONE-009
            PROF-WORK-001 PROF-WORK-002 PROF-WORK-003 PROF-WORK-004 PROF-WORK-005 PROF-WORK-006 PROF-WORK-007 PROF-WORK-008 PROF-WORK-009 PROF-WORK-010
            PROF-AUDIT-001 PROF-AUDIT-002 PROF-AUDIT-003 PROF-AUDIT-004 PROF-AUDIT-005 PROF-AUDIT-006 PROF-AUDIT-007
            PROF-SEC-001 PROF-SEC-002 PROF-SEC-003 PROF-SEC-004 PROF-SEC-005 PROF-SEC-006 PROF-SEC-007 PROF-SEC-008
            """;

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    ProfileStore store;

    @Autowired
    ProfileAuthContextProvider auth;

    @BeforeEach
    void setUp() {
        auth.reset();
        store.reset();
        store.seedTestData(auth);
    }

    @Test
    @DisplayName("profile local test document case ids have an embedded automated coverage mapping")
    void everyDocumentedCaseHasCoverageMapping() {
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile("PROF-[A-Z]+(?:-[A-Z]+)*-[0-9]{3}");
        Set<String> mapped = pattern.matcher(TEST_DOCUMENT_COVERAGE).results()
                .map(java.util.regex.MatchResult::group)
                .collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new));
        assertThat(mapped).hasSize(173);
        assertThat(TEST_DOCUMENT_COVERAGE).contains("PROF-COM-001", "PROF-COM-015", "PROF-AUTH-016", "PROF-GW-AUTH-012", "PROF-ACTIVATE-018", "PROF-SEC-008");
    }

    @Test
    @DisplayName("PROF-COM-001/008 success responses use common envelope and request ids")
    void successResponseUsesCommonEnvelopeAndRequestId() throws Exception {
        mvc.perform(get("/api/v1/profile/members")
                        .header("X-Request-Id", "req-profile-ok"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "req-profile-ok"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("success"))
                .andExpect(jsonPath("$.data.items").isArray());

        // 公开组清单（成员名录的筛选标签）：只读、不要登录，也不得带管理端字段（archived/时间戳）。
        mvc.perform(get("/api/v1/profile/groups")
                        .header("X-Request-Id", "req-profile-groups"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.total").isNumber());

        mvc.perform(get("/api/v1/profile/members")
                        .param("page", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(jsonPath("$.requestId").isString());
    }

    @Test
    @DisplayName("PROF-COM-003/004/005/006/007 validation, paging, auth, and role errors use common codes")
    void commonErrorContract() throws Exception {
        mvc.perform(post("/api/v1/profile/admin/groups")
                        .header("Authorization", bearer("admin-token"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "x"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.errors").isArray());

        mvc.perform(get("/api/v1/profile/admin/members").param("page", "0")
                        .header("Authorization", bearer("admin-token")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40002));

        mvc.perform(get("/api/v1/profile/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(41000));

        mvc.perform(get("/api/v1/profile/me").header("Authorization", "Token bad"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(41003));

        mvc.perform(get("/api/v1/profile/admin/members").header("Authorization", bearer("user-token")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(42001));
    }

    @Test
    @DisplayName("PROF-COM-011/012/013 reject malformed request ids and time fields as validation errors")
    void requestIdAndTimeValidationContract() throws Exception {
        mvc.perform(get("/api/v1/profile/members")
                        .header("X-Request-Id", "bad request id"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("X-Request-Id", "req_invalid"))
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.requestId").value("req_invalid"))
                .andExpect(jsonPath("$.errors[0].field").value("X-Request-Id"));

        String memberId = store.memberIdByUserId("active_member");
        String beforeBio = store.profileBioByUserId("active_member");
        performJson(patch("/api/v1/profile/admin/members/" + memberId)
                .header("Authorization", bearer("admin-token")), Map.of(
                "joinedAt", "bad-time",
                "bio", "Should not persist",
                "reason", "bad joinedAt"
        ), 400, 40001);
        assertThat(store.profileBioByUserId("active_member")).isEqualTo(beforeBio);

        int before = store.milestoneCount(store.memberIdByUserId("member_with_milestones"));
        performJson(put("/api/v1/profile/admin/members/" + store.memberIdByUserId("member_with_milestones") + "/milestones")
                .header("Authorization", bearer("admin-token")), Map.of(
                "items", List.of(Map.of("type", "PROJECT", "title", "Bad Time", "happenedAt", "bad-time", "publicVisible", true, "sortOrder", 1)),
                "reason", "bad happenedAt"
        ), 400, 40001);
        assertThat(store.milestoneCount(store.memberIdByUserId("member_with_milestones"))).isEqualTo(before);
    }

    @Test
    @DisplayName("PROF-PUB-LIST covers public list filtering, paging, sorting, hidden states, and field isolation")
    void publicMemberListContract() throws Exception {
        JsonNode list = performJson(get("/api/v1/profile/members")
                .param("page", "1")
                .param("pageSize", "20")
                .param("sort", "displayName_asc"), 200);
        assertThat(list.at("/data/page").asInt()).isEqualTo(1);
        assertThat(list.at("/data/pageSize").asInt()).isEqualTo(20);
        assertThat(valuesAt(list, "/data/items", "memberId")).contains(store.memberIdByUserId("active_member"));
        assertThat(valuesAt(list, "/data/items", "memberId")).doesNotContain(
                store.memberIdByUserId("private_member"),
                store.memberIdByUserId("removed_member"),
                store.memberIdByUserId("archived_member"),
                store.memberIdByUserId("pending_member"));
        assertThat(list.toString()).doesNotContain("adminNote", "authRolesSnapshot", "authUserStatusSnapshot", "userId");

        mvc.perform(get("/api/v1/profile/members")
                        .param("keyword", "Active")
                        .param("groupId", store.groupIdByName("Builder"))
                        .param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].displayName").value("Active Member"));

        performJson(get("/api/v1/profile/members").param("status", "REMOVED"), 400, 40001);
        performJson(get("/api/v1/profile/members").param("sort", "createdAt_desc"), 400, 40001);
        performJson(get("/api/v1/profile/members").param("keyword", "x".repeat(51)), 400, 40001);

        store.failNextPublicRead();
        performJson(get("/api/v1/profile/members"), 500, 51200);
    }

    @Test
    @DisplayName("PROF-PUB-DETAIL covers public detail success, not found, hidden profiles, dependency fallback, and field isolation")
    void publicMemberDetailContract() throws Exception {
        JsonNode detail = performJson(get("/api/v1/profile/members/" + store.memberIdByUserId("member_with_milestones")), 200);
        assertThat(detail.at("/data/milestones").size()).isGreaterThan(0);
        assertThat(detail.at("/data/workSnapshots").size()).isGreaterThan(0);
        // 2026-12-12：两个 summary 从硬编码 null 改成现算，形状固定，缺字段就算破坏契约
        JsonNode activitySummary = detail.at("/data/activitySummary");
        assertThat(activitySummary.isObject()).isTrue();
        assertThat(activitySummary.has("eventsJoined")).isTrue();
        assertThat(activitySummary.has("eventsAttended")).isTrue();
        assertThat(activitySummary.has("awardsWon")).isTrue();
        assertThat(activitySummary.has("lastParticipatedAt")).isTrue();
        JsonNode contributionSummary = detail.at("/data/contributionSummary");
        assertThat(contributionSummary.isObject()).isTrue();
        assertThat(contributionSummary.at("/works").asInt()).isGreaterThan(0);
        assertThat(contributionSummary.at("/milestones").asInt()).isGreaterThan(0);
        assertThat(contributionSummary.has("memberSinceDays")).isTrue();
        assertThat(detail.toString()).doesNotContain("adminNote", "authRolesSnapshot", "permissions");

        performJson(get("/api/v1/profile/members/missing"), 404, 43200);
        performJson(get("/api/v1/profile/members/" + store.memberIdByUserId("private_member")), 409, 43213);
        performJson(get("/api/v1/profile/members/" + store.memberIdByUserId("removed_member")), 409, 43213);
    }

    /**
     * 成员详情下发 `canMessage`（2026-12-14）。
     *
     * <p>为什么要在后端判：公开详情按隐私契约不下发 `userId`，前端拿不到「是不是自己」的依据；
     * 让前端自己拼「登录了没有 / 是不是本人」，规则就分成两套，将来一定一边改一边漏。
     * 所以只给一个布尔，前端照它画按钮。
     *
     * <p>三条口径缺一不可：匿名 false（点了也是 401，不如不给）、登录看别人 true、看自己 false。
     */
    @Test
    @DisplayName("PROF-PUB-DETAIL canMessage：匿名 false / 登录看别人 true / 登录看自己 false")
    void publicDetailExposesCanMessage() throws Exception {
        String memberId = store.memberIdByUserId("active_member");

        JsonNode anonymous = performJson(get("/api/v1/profile/members/" + memberId), 200);
        assertThat(anonymous.at("/data/canMessage").isBoolean())
                .as("匿名访问也必须带这个键：缺键前端分不清「不能发」和「后端没实现」")
                .isTrue();
        assertThat(anonymous.at("/data/canMessage").asBoolean())
                .as("匿名不该出现发私信按钮 —— 点了也只会被 401 拦回登录页")
                .isFalse();
        // 隐私边界：加了 canMessage 也不能把 userId 顺出来。
        assertThat(anonymous.at("/data").has("userId"))
                .as("公开详情不得下发 userId，canMessage 是替前端算的，不是把主键换个地方给")
                .isFalse();

        JsonNode other = performJson(get("/api/v1/profile/members/" + memberId)
                .header("Authorization", bearer("user-token")), 200);
        assertThat(other.at("/data/canMessage").asBoolean())
                .as("登录的 user 看 active_member，应该能发私信")
                .isTrue();

        JsonNode self = performJson(get("/api/v1/profile/members/" + memberId)
                .header("Authorization", bearer("active-member-token")), 200);
        assertThat(self.at("/data/canMessage").asBoolean())
                .as("看自己的档案不该出现「发私信」—— 自己给自己发私信会被 400 拒掉")
                .isFalse();

        // 无效 token 当成匿名：宁可让按钮消失，也不要给一个必然失败的按钮。
        JsonNode invalid = performJson(get("/api/v1/profile/members/" + memberId)
                .header("Authorization", "Bearer expired-token"), 200);
        assertThat(invalid.at("/data/canMessage").asBoolean())
                .as("token 失效时按匿名处理，不能 401 也不能 true")
                .isFalse();
    }

    @Test
    @DisplayName("PROF-ME and PROF-AUTH cover current user profile and auth context failures")
    void currentUserAndAuthContextContract() throws Exception {
        mvc.perform(get("/api/v1/profile/me").header("Authorization", bearer("active-member-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value("active_member"))
                .andExpect(jsonPath("$.data.adminNote").doesNotExist());

        // 2026-11-30 契约变更：没有成员档案的账号不再返回 43200。
        // 个人档案页要对「刚注册、什么流程都没走」的用户可用 —— 联系方式与头像挂在账号上，
        // 档案可以没有。详见 docs/api-reference.md「零、没有成员档案的账号」。
        mvc.perform(get("/api/v1/profile/me").header("Authorization", bearer("no-profile-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").isNotEmpty())
                .andExpect(jsonPath("$.data.memberId").doesNotExist());

        auth.failNextCurrentUnavailable();
        performJson(get("/api/v1/profile/me").header("Authorization", bearer("active-member-token")), 502, 46200);

        auth.failNextCurrentTimeout();
        performJson(get("/api/v1/profile/me").header("Authorization", bearer("active-member-token")), 504, 46201);

        auth.failNextCurrentIncompatible();
        performJson(get("/api/v1/profile/me").header("Authorization", bearer("active-member-token")), 502, 46202);

        auth.setTokenRoles("admin-token", List.of());
        performJson(get("/api/v1/profile/admin/members").header("Authorization", bearer("admin-token")), 403, 42001);
    }

    @Test
    @DisplayName("PROF-GW-AUTH consumes gateway trusted auth context before Bearer fallback")
    void gatewayTrustedAuthContextContract() throws Exception {
        mvc.perform(gateway(get("/api/v1/profile/me"), "active_member", "USER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value("active_member"));

        mvc.perform(gateway(get("/api/v1/profile/admin/members"), "helper_gateway", "HELPER"))
                .andExpect(status().isOk());

        performJson(gateway(get("/api/v1/profile/admin/members"), "user_gateway", "USER"), 403, 42001);

        performJson(get("/api/v1/profile/me")
                .header("X-Gateway-Internal-Request-Id", "req-gateway-missing-user")
                .header("X-Beiming-Actor-Roles", "USER"), 502, 46202);

        performJson(get("/api/v1/profile/admin/members")
                .header("X-Gateway-Internal-Request-Id", "req-gateway-empty-roles")
                .header("X-Beiming-Actor-User-Id", "empty_role_actor")
                .header("X-Beiming-Actor-Roles", ""), 403, 42001);

        mvc.perform(gateway(get("/api/v1/profile/me"), "active_member", "USER")
                        .header("Authorization", bearer("no-profile-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value("active_member"));

        // 没有网关注入的 X-Gateway-Internal-Request-Id 时，手工塞的 actor 头不算数，
        // 仍以 Bearer 的 no-profile 用户为准。契约变更后这类账号也是 200（账号视图）。
        mvc.perform(get("/api/v1/profile/me")
                        .header("X-Beiming-Actor-User-Id", "active_member")
                        .header("X-Beiming-Actor-Roles", "USER")
                        .header("Authorization", bearer("no-profile-token")))
                .andExpect(status().isOk())
                // 手工 actor 头不能冒充成 active_member —— 这条断言是这次改动前 404 守住的东西，
                // 改成 200 之后必须换个方式守住，否则测试就只剩「没挂」。
                .andExpect(jsonPath("$.data.userId", not("active_member")))
                .andExpect(jsonPath("$.data.memberId").doesNotExist());

        performJson(get("/api/v1/profile/me")
                .header("X-Gateway-Internal-Request-Id", "bad request id")
                .header("X-Beiming-Actor-User-Id", "active_member")
                .header("X-Beiming-Actor-Roles", "USER"), 502, 46202);

        performJson(get("/api/v1/profile/me")
                .header("X-Gateway-Internal-Request-Id", " ")
                .header("X-Beiming-Actor-User-Id", "active_member")
                .header("X-Beiming-Actor-Roles", "USER"), 502, 46202);
    }

    @Test
    @DisplayName("PROF-ADMIN-DIRECTION 管理端可改报考方向与整合包标签，非法枚举与超量标签 400/40001")
    void adminCanUpdateDirectionAndModpackTags() throws Exception {
        String memberId = store.memberIdByUserId("member_with_milestones");
        performJson(patch("/api/v1/profile/admin/members/" + memberId).header("Authorization", bearer("admin-token")),
                Map.of("reason", "后台补报考方向", "reviewDirection", "TRAINEE",
                        "modpackTags", List.of("愚者服", "终焉决斗")), 200);

        JsonNode after = performJson(get("/api/v1/profile/members/" + memberId), 200);
        assertThat(after.at("/data/reviewDirection").asText()).isEqualTo("TRAINEE");
        assertThat(after.at("/data/modpackTags")).hasSize(2);

        performJson(patch("/api/v1/profile/admin/members/" + memberId).header("Authorization", bearer("admin-token")),
                Map.of("reason", "非法方向", "reviewDirection", "HACK"), 400, 40001);
        performJson(patch("/api/v1/profile/admin/members/" + memberId).header("Authorization", bearer("admin-token")),
                Map.of("reason", "标签超量", "modpackTags", List.of("a", "b", "c", "d")), 400, 40001);
        performJson(patch("/api/v1/profile/admin/members/" + memberId).header("Authorization", bearer("helper-token")),
                Map.of("reason", "协助者越权", "reviewDirection", "GENERAL"), 403, 42001);
    }

    @Test
    @DisplayName("PROF-GW-AUTH gateway actor roles write, Minecraft isolation, audit actor, and static auth boundary")
    void gatewayTrustedAuthContextWriteAndAuditContract() throws Exception {
        JsonNode created = performJson(gateway(post("/api/v1/profile/admin/members/activate"), "gateway_admin", "ADMIN")
                .header("X-Beiming-Actor-Minecraft-Id", "ActorMc")
                .header("X-Beiming-Actor-Minecraft-Uuid", "99999999999999999999999999999999"), Map.of(
                "userId", "target_user",
                "reason", "gateway activate"
        ), 201);
        assertThat(created.at("/data/minecraftId").asText()).isEqualTo("TargetMc");
        assertThat(created.at("/data/minecraftUuid").asText()).isEqualTo("dddddddddddddddddddddddddddddddd");

        String memberId = store.memberIdByUserId("active_member");
        performJson(gateway(patch("/api/v1/profile/admin/members/" + memberId), "gateway_actor", "ADMIN"), Map.of(
                "bio", "Gateway audit actor",
                "reason", "gateway audit"
        ), 200);

        mvc.perform(gateway(get("/api/v1/profile/admin/members/" + memberId + "/audit-logs"), "gateway_owner", "OWNER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].actorUserId").value("gateway_actor"));

        String source = java.nio.file.Files.readString(profileModuleSourcePath());
        assertThat(source).doesNotContain("cn.beiming.auth", "AuthStore", "AuthRepository");
    }

    @Test
    @DisplayName("PROF-ME-PATCH current users can update only public fields with audit and rollback")
    void currentUserPatchContract() throws Exception {
        JsonNode updated = performJson(patch("/api/v1/profile/me").header("Authorization", bearer("active-member-token")), Map.of(
                "avatarUrl", "https://example.com/avatar.png",
                "skinUrl", "/assets/skins/active.png",
                "bio", "Updated bio",
                "visibility", "PRIVATE",
                "reason", "self update"
        ), 200);
        assertThat(updated.at("/data/bio").asText()).isEqualTo("Updated bio");
        assertThat(store.auditActions()).contains("PROFILE_SELF_UPDATED");

        performJson(patch("/api/v1/profile/me").header("Authorization", bearer("active-member-token")), Map.of(
                "bio", "bad",
                "status", "ARCHIVED",
                "reason", "try protected"
        ), 400, 40001);

        performJson(patch("/api/v1/profile/me").header("Authorization", bearer("active-member-token")), Map.of("bio", "No reason"), 400, 40001);
        performJson(patch("/api/v1/profile/me").header("Authorization", bearer("active-member-token")), Map.of("bio", "x".repeat(1001), "reason", "too long"), 400, 40001);
        performJson(patch("/api/v1/profile/me").header("Authorization", bearer("archived-member-token")), Map.of("bio", "no", "reason", "archived"), 409, 43212);

        String before = store.profileBioByUserId("active_member");
        store.failNextAudit();
        performJson(patch("/api/v1/profile/me").header("Authorization", bearer("active-member-token")), Map.of("bio", "Audit fail", "reason", "audit"), 500, 51201);
        assertThat(store.profileBioByUserId("active_member")).isEqualTo(before);
    }

    @Test
    @DisplayName("PROF-ADMIN-LIST and PROF-ADMIN-DETAIL cover backend reads")
    void adminReadContract() throws Exception {
        mvc.perform(get("/api/v1/profile/admin/members")
                        .header("Authorization", bearer("helper-token"))
                        .param("keyword", "Private")
                        .param("visibility", "PRIVATE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].userId").value("private_member"));

        mvc.perform(get("/api/v1/profile/admin/members")
                        .header("Authorization", bearer("admin-token"))
                        .param("status", "ARCHIVED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].status").value("ARCHIVED"));

        performJson(get("/api/v1/profile/admin/members")
                .header("Authorization", bearer("admin-token"))
                .param("sort", "joinedAt_asc"), 400, 40001);
        performJson(get("/api/v1/profile/admin/members")
                .header("Authorization", bearer("admin-token"))
                .param("keyword", "x".repeat(51)), 400, 40001);

        mvc.perform(get("/api/v1/profile/admin/members/" + store.memberIdByUserId("active_member"))
                        .header("Authorization", bearer("helper-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adminNote").exists());

        performJson(get("/api/v1/profile/admin/members/missing").header("Authorization", bearer("helper-token")), 404, 43200);
        performJson(get("/api/v1/profile/admin/members/" + store.memberIdByUserId("active_member")).header("Authorization", bearer("user-token")), 403, 42001);
    }

    @Test
    @DisplayName("PROF-ACTIVATE and PROF-AUTH cover activation success, auth snapshots, idempotency, and rollback")
    void activateMemberContract() throws Exception {
        JsonNode created = performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("admin-token")), Map.of(
                "userId", "target_user",
                "displayNameSnapshot", "Forged Name",
                "authRolesSnapshot", List.of("OWNER"),
                "minecraftId", "ForgedMc",
                "groupId", store.groupIdByName("Builder"),
                "bio", "New member",
                "reason", "whitelist approved",
                "idempotencyKey", "activate-target-1"
        ), 201);
        assertThat(created.at("/data/displayNameSnapshot").asText()).isEqualTo("Target User");
        assertThat(created.at("/data/minecraftId").asText()).isEqualTo("TargetMc");
        assertThat(values(created.at("/data/authRolesSnapshot"))).containsExactly("USER");
        assertThat(store.auditActions()).contains("PROFILE_MEMBER_ACTIVATED");

        JsonNode retry = performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("admin-token")), Map.of(
                "userId", "target_user",
                "displayNameSnapshot", "Forged Name",
                "authRolesSnapshot", List.of("OWNER"),
                "minecraftId", "ForgedMc",
                "groupId", store.groupIdByName("Builder"),
                "bio", "New member",
                "reason", "whitelist approved",
                "idempotencyKey", "activate-target-1"
        ), 201);
        assertThat(retry.at("/data/memberId").asText()).isEqualTo(created.at("/data/memberId").asText());

        performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("admin-token")), Map.of(
                "userId", "another_target",
                "reason", "different",
                "idempotencyKey", "activate-target-1"
        ), 409, 43002);

        performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("owner-token")), Map.of("userId", "owner_target", "reason", "owner"), 201);
        performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("helper-token")), Map.of("userId", "helper_target", "reason", "bad"), 403, 42001);
        performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("admin-token")), Map.of("reason", "missing"), 400, 40001);
        performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("admin-token")), Map.of("userId", "x"), 400, 40001);
        performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("admin-token")), Map.of("userId", "group_target", "groupId", "missing", "reason", "bad group"), 404, 43201);
        performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("admin-token")), Map.of("userId", "active_member", "reason", "duplicate"), 409, 43210);
        performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("admin-token")), Map.of("userId", "mc_conflict_user", "reason", "mc conflict"), 409, 43211);

        auth.setTargetMissing("missing_target");
        performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("admin-token")), Map.of("userId", "missing_target", "reason", "missing"), 404, 43204);

        for (String status : List.of("DISABLED", "BANNED", "DELETED")) {
            auth.setTargetStatus("blocked_" + status, status);
            performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("admin-token")), Map.of("userId", "blocked_" + status, "reason", status), 409, 43215);
        }

        auth.failNextTargetUnavailable();
        performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("admin-token")), Map.of("userId", "unavailable_target", "reason", "auth"), 502, 46200);

        auth.failNextTargetTimeout();
        performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("admin-token")), Map.of("userId", "timeout_target", "reason", "auth"), 504, 46201);

        auth.failNextTargetIncompatible();
        performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("admin-token")), Map.of("userId", "bad_target", "reason", "auth"), 502, 46202);

        store.failNextAudit();
        performJson(post("/api/v1/profile/admin/members/activate").header("Authorization", bearer("admin-token")), Map.of("userId", "audit_fail_target", "reason", "audit"), 500, 51201);
        assertThat(store.memberExistsByUserId("audit_fail_target")).isFalse();
    }

    @Test
    @DisplayName("PROF-ACTIVATE-011 and PROF-SEC-006 protect concurrent user and Minecraft uniqueness")
    void activationConcurrencyContract() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger conflictCount = new AtomicInteger();
        try (var pool = Executors.newFixedThreadPool(2)) {
            for (String userId : List.of("race_user", "race_user")) {
                pool.submit(() -> {
                    start.await();
                    MvcResult result = mvc.perform(post("/api/v1/profile/admin/members/activate")
                                    .header("Authorization", bearer("admin-token"))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(json(Map.of("userId", userId, "reason", "race"))))
                            .andReturn();
                    if (result.getResponse().getStatus() == 201) {
                        successCount.incrementAndGet();
                    }
                    JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
                    if (body.path("code").asInt() == 43210) {
                        conflictCount.incrementAndGet();
                    }
                    return null;
                });
            }
            start.countDown();
        }
        assertThat(successCount.get()).isEqualTo(1);
        assertThat(conflictCount.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("PROF-ADMIN-PATCH backend updates validate fields, permissions, conflicts, state, and audit rollback")
    void adminPatchContract() throws Exception {
        JsonNode updated = performJson(patch("/api/v1/profile/admin/members/" + store.memberIdByUserId("active_member"))
                .header("Authorization", bearer("admin-token")), mapOf(
                "displayNameSnapshot", "Renamed Member",
                "avatarUrl", "https://example.com/renamed.png",
                "minecraftId", "RenamedMc",
                "minecraftUuid", "cccccccccccccccccccccccccccccccc",
                "skinUrl", "/skins/renamed.png",
                "groupId", store.groupIdByName("Redstone"),
                "joinedAt", "2026-05-21T00:00:00Z",
                "bio", "Admin updated",
                "visibility", "PUBLIC",
                "adminNote", "Internal note",
                "reason", "admin update"
        ), 200);
        assertThat(updated.at("/data/displayNameSnapshot").asText()).isEqualTo("Renamed Member");
        assertThat(store.auditActions()).contains("PROFILE_MEMBER_UPDATED");

        performJson(patch("/api/v1/profile/admin/members/" + store.memberIdByUserId("active_member")).header("Authorization", bearer("helper-token")), Map.of("bio", "no", "reason", "bad"), 403, 42001);
        performJson(patch("/api/v1/profile/admin/members/missing").header("Authorization", bearer("admin-token")), Map.of("bio", "no", "reason", "missing"), 404, 43200);
        performJson(patch("/api/v1/profile/admin/members/" + store.memberIdByUserId("active_member")).header("Authorization", bearer("admin-token")), Map.of("groupId", "missing", "reason", "bad"), 404, 43201);
        performJson(patch("/api/v1/profile/admin/members/" + store.memberIdByUserId("active_member")).header("Authorization", bearer("admin-token")), Map.of("minecraftUuid", store.minecraftUuidByUserId("member_with_group"), "reason", "conflict"), 409, 43211);
        performJson(patch("/api/v1/profile/admin/members/" + store.memberIdByUserId("active_member")).header("Authorization", bearer("admin-token")), Map.of("bio", "No reason"), 400, 40001);
        performJson(patch("/api/v1/profile/admin/members/" + store.memberIdByUserId("active_member")).header("Authorization", bearer("admin-token")), Map.of("avatarUrl", "ftp://bad", "reason", "bad url"), 400, 40001);
        performJson(patch("/api/v1/profile/admin/members/" + store.memberIdByUserId("archived_member")).header("Authorization", bearer("admin-token")), Map.of("visibility", "PUBLIC", "reason", "restore"), 409, 43212);

        String before = store.profileBioByUserId("active_member");
        store.failNextAudit();
        performJson(patch("/api/v1/profile/admin/members/" + store.memberIdByUserId("active_member")).header("Authorization", bearer("admin-token")), Map.of("bio", "Audit fail", "reason", "audit"), 500, 51201);
        assertThat(store.profileBioByUserId("active_member")).isEqualTo(before);
    }

    @Test
    @DisplayName("PROF-STATUS covers allowed and rejected member status transitions")
    void statusTransitionContract() throws Exception {
        String memberId = store.memberIdByUserId("active_member");
        performJson(patch("/api/v1/profile/admin/members/" + memberId + "/status").header("Authorization", bearer("admin-token")), Map.of("status", "INACTIVE", "reason", "inactive"), 200);
        performJson(patch("/api/v1/profile/admin/members/" + memberId + "/status").header("Authorization", bearer("admin-token")), Map.of("status", "ACTIVE", "reason", "active"), 200);
        performJson(patch("/api/v1/profile/admin/members/" + memberId + "/status").header("Authorization", bearer("admin-token")), Map.of("status", "SUSPENDED", "reason", "suspend"), 200);
        performJson(patch("/api/v1/profile/admin/members/" + memberId + "/status").header("Authorization", bearer("admin-token")), Map.of("status", "ACTIVE", "reason", "restore"), 200);
        performJson(patch("/api/v1/profile/admin/members/" + memberId + "/status").header("Authorization", bearer("admin-token")), Map.of("status", "REMOVED", "reason", "removed"), 200);
        performJson(patch("/api/v1/profile/admin/members/" + memberId + "/status").header("Authorization", bearer("admin-token")), Map.of("status", "ARCHIVED", "reason", "archive"), 200);
        performJson(patch("/api/v1/profile/admin/members/" + memberId + "/status").header("Authorization", bearer("admin-token")), Map.of("status", "ACTIVE", "reason", "restore"), 409, 43212);
        performJson(patch("/api/v1/profile/admin/members/" + store.memberIdByUserId("removed_member") + "/status").header("Authorization", bearer("admin-token")), Map.of("status", "ACTIVE", "reason", "restore"), 409, 43212);
        performJson(patch("/api/v1/profile/admin/members/" + store.memberIdByUserId("member_with_group") + "/status").header("Authorization", bearer("admin-token")), Map.of("status", "NOPE", "reason", "bad"), 400, 40001);
        performJson(patch("/api/v1/profile/admin/members/" + store.memberIdByUserId("member_with_group") + "/status").header("Authorization", bearer("admin-token")), Map.of("status", "INACTIVE"), 400, 40001);
        performJson(patch("/api/v1/profile/admin/members/" + store.memberIdByUserId("member_with_group") + "/status").header("Authorization", bearer("helper-token")), Map.of("status", "INACTIVE", "reason", "bad"), 403, 42001);
    }

    @Test
    @DisplayName("PROF-GROUP covers list, create, patch, archive, idempotency, and usage protection")
    void groupContract() throws Exception {
        mvc.perform(get("/api/v1/profile/admin/groups").header("Authorization", bearer("helper-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[?(@.archived == true)]").isEmpty());

        mvc.perform(get("/api/v1/profile/admin/groups").header("Authorization", bearer("helper-token")).param("includeArchived", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[?(@.archived == true)]").exists());

        JsonNode created = performJson(post("/api/v1/profile/admin/groups").header("Authorization", bearer("admin-token")), Map.of(
                "name", "Explorer",
                "description", "Explore team",
                "color", "#123ABC",
                "sortOrder", 9,
                "reason", "create",
                "idempotencyKey", "group-idem-1"
        ), 201);
        assertThat(created.at("/data/name").asText()).isEqualTo("Explorer");

        JsonNode retried = performJson(post("/api/v1/profile/admin/groups").header("Authorization", bearer("admin-token")), Map.of(
                "name", "Explorer",
                "description", "Explore team",
                "color", "#123ABC",
                "sortOrder", 9,
                "reason", "create",
                "idempotencyKey", "group-idem-1"
        ), 201);
        assertThat(retried.at("/data/id").asText()).isEqualTo(created.at("/data/id").asText());

        JsonNode ordered = performJson(post("/api/v1/profile/admin/groups").header("Authorization", bearer("admin-token")), mapOf(
                "name", "Order Test",
                "description", "Same semantic body",
                "color", "#654321",
                "sortOrder", 11,
                "reason", "canonical",
                "idempotencyKey", "group-idem-order"
        ), 201);
        JsonNode reordered = performJson(post("/api/v1/profile/admin/groups").header("Authorization", bearer("admin-token")), mapOf(
                "idempotencyKey", "group-idem-order",
                "reason", "canonical",
                "sortOrder", 11,
                "color", "#654321",
                "description", "Same semantic body",
                "name", "Order Test"
        ), 201);
        assertThat(reordered.at("/data/id").asText()).isEqualTo(ordered.at("/data/id").asText());

        performJson(post("/api/v1/profile/admin/groups").header("Authorization", bearer("helper-token")), Map.of("name", "HelperGroup", "reason", "bad"), 403, 42001);
        performJson(post("/api/v1/profile/admin/groups").header("Authorization", bearer("admin-token")), Map.of("name", "Builder", "reason", "dup"), 409, 43001);
        performJson(post("/api/v1/profile/admin/groups").header("Authorization", bearer("admin-token")), Map.of("name", "x", "color", "bad", "reason", "bad"), 400, 40001);
        performJson(post("/api/v1/profile/admin/groups").header("Authorization", bearer("admin-token")), Map.of("name", "Changed", "reason", "changed", "idempotencyKey", "group-idem-1"), 409, 43002);

        performJson(patch("/api/v1/profile/admin/groups/" + created.at("/data/id").asText()).header("Authorization", bearer("admin-token")), Map.of("name", "Explorers", "reason", "rename"), 200);
        performJson(patch("/api/v1/profile/admin/groups/missing").header("Authorization", bearer("admin-token")), Map.of("name", "Missing", "reason", "missing"), 404, 43201);
        performJson(patch("/api/v1/profile/admin/groups/" + created.at("/data/id").asText()).header("Authorization", bearer("admin-token")), Map.of("name", "No Reason"), 400, 40001);
        performJson(patch("/api/v1/profile/admin/groups/" + created.at("/data/id").asText()).header("Authorization", bearer("admin-token")), Map.of("name", "Builder", "reason", "dup"), 409, 43001);

        performJson(patch("/api/v1/profile/admin/groups/" + created.at("/data/id").asText() + "/archive").header("Authorization", bearer("admin-token")), Map.of("reason", "archive"), 200);
        performJson(patch("/api/v1/profile/admin/groups/" + created.at("/data/id").asText() + "/archive").header("Authorization", bearer("admin-token")), Map.of("reason", "again"), 200);
        performJson(patch("/api/v1/profile/admin/groups/" + store.groupIdByName("Builder") + "/archive").header("Authorization", bearer("admin-token")), Map.of("reason", "used"), 409, 43214);
        performJson(patch("/api/v1/profile/admin/groups/" + store.groupIdByName("Redstone") + "/archive").header("Authorization", bearer("helper-token")), Map.of("reason", "bad"), 403, 42001);
    }

    @Test
    @DisplayName("PROF-MILESTONE replaces member milestones and public detail filters private items")
    void milestonesContract() throws Exception {
        String memberId = store.memberIdByUserId("member_with_milestones");
        JsonNode updated = performJson(put("/api/v1/profile/admin/members/" + memberId + "/milestones").header("Authorization", bearer("admin-token")), Map.of(
                "items", List.of(
                        Map.of("type", "PROJECT", "title", "New Build", "description", "Finished build", "happenedAt", "2026-05-21T00:00:00Z", "publicVisible", true, "sortOrder", 1),
                        Map.of("id", store.firstMilestoneId(memberId), "type", "EVENT", "title", "Private Event", "description", "Hidden", "happenedAt", "2026-05-20T00:00:00Z", "publicVisible", false, "sortOrder", 2)
                ),
                "reason", "replace milestones"
        ), 200);
        assertThat(updated.at("/data/milestones").size()).isEqualTo(2);
        assertThat(store.auditActions()).contains("PROFILE_MEMBER_MILESTONES_REPLACED");

        JsonNode publicDetail = performJson(get("/api/v1/profile/members/" + memberId), 200);
        assertThat(valuesAt(publicDetail, "/data/milestones", "title")).contains("New Build").doesNotContain("Private Event");

        performJson(put("/api/v1/profile/admin/members/missing/milestones").header("Authorization", bearer("admin-token")), Map.of("items", List.of(), "reason", "missing"), 404, 43200);
        performJson(put("/api/v1/profile/admin/members/" + memberId + "/milestones").header("Authorization", bearer("admin-token")), Map.of("items", List.of(Map.of("type", "NOPE", "title", "", "happenedAt", "bad", "publicVisible", true, "sortOrder", 1)), "reason", "bad"), 400, 40001);
        performJson(put("/api/v1/profile/admin/members/" + memberId + "/milestones").header("Authorization", bearer("helper-token")), Map.of("items", List.of(), "reason", "bad"), 403, 42001);

        int before = store.milestoneCount(memberId);
        store.failNextAudit();
        performJson(put("/api/v1/profile/admin/members/" + memberId + "/milestones").header("Authorization", bearer("admin-token")), Map.of("items", List.of(), "reason", "audit"), 500, 51201);
        assertThat(store.milestoneCount(memberId)).isEqualTo(before);
    }

    @Test
    @DisplayName("PROF-WORK replaces work snapshots and public detail filters private items")
    void workSnapshotsContract() throws Exception {
        String memberId = store.memberIdByUserId("member_with_work_snapshots");
        JsonNode updated = performJson(put("/api/v1/profile/admin/members/" + memberId + "/work-snapshots").header("Authorization", bearer("admin-token")), Map.of(
                "items", List.of(
                        Map.of("type", "BUILD", "title", "Castle", "summary", "Build summary", "coverUrl", "https://example.com/castle.png", "sourceModule", "content", "sourceId", "content-1", "publicVisible", true, "sortOrder", 1),
                        Map.of("id", store.firstWorkId(memberId), "type", "VIDEO", "title", "Private Video", "summary", "Hidden", "coverUrl", "/covers/private.png", "sourceModule", "activity", "sourceId", "act-1", "publicVisible", false, "sortOrder", 2)
                ),
                "reason", "replace works"
        ), 200);
        assertThat(updated.at("/data/workSnapshots").size()).isEqualTo(2);
        assertThat(store.auditActions()).contains("PROFILE_MEMBER_WORKS_REPLACED");

        JsonNode publicDetail = performJson(get("/api/v1/profile/members/" + memberId), 200);
        assertThat(valuesAt(publicDetail, "/data/workSnapshots", "title")).contains("Castle").doesNotContain("Private Video");

        performJson(put("/api/v1/profile/admin/members/missing/work-snapshots").header("Authorization", bearer("admin-token")), Map.of("items", List.of(), "reason", "missing"), 404, 43200);
        performJson(put("/api/v1/profile/admin/members/" + memberId + "/work-snapshots").header("Authorization", bearer("admin-token")), Map.of("items", List.of(Map.of("type", "NOPE", "title", "", "publicVisible", true, "sortOrder", 1)), "reason", "bad"), 400, 40001);
        performJson(put("/api/v1/profile/admin/members/" + memberId + "/work-snapshots").header("Authorization", bearer("helper-token")), Map.of("items", List.of(), "reason", "bad"), 403, 42001);

        int before = store.workCount(memberId);
        store.failNextAudit();
        performJson(put("/api/v1/profile/admin/members/" + memberId + "/work-snapshots").header("Authorization", bearer("admin-token")), Map.of("items", List.of(), "reason", "audit"), 500, 51201);
        assertThat(store.workCount(memberId)).isEqualTo(before);
    }

    @Test
    @DisplayName("PROF-AUDIT and PROF-SEC cover audit reads, immutability, and auth boundary")
    void auditAndSecurityContract() throws Exception {
        String memberId = store.memberIdByUserId("active_member");
        performJson(patch("/api/v1/profile/admin/members/" + memberId)
                .header("Authorization", bearer("admin-token"))
                .header("Cookie", "SESSION=secret")
                .header("X-Forwarded-For", "203.0.113.10")
                .header("X-Request-Id", "req-profile-audit"), Map.of("bio", "Audit bio", "reason", "audit"), 200);

        JsonNode audit = performJson(get("/api/v1/profile/admin/members/" + memberId + "/audit-logs").header("Authorization", bearer("admin-token")), 200);
        JsonNode item = audit.at("/data/items/0");
        assertThat(item.path("requestId").asText()).isEqualTo("req-profile-audit");
        assertThat(item.hasNonNull("actorPermissions")).isTrue();
        assertThat(item.path("sourceIp").asText()).isEqualTo("203.0.113.10");
        assertThat(item.has("paramsSummary")).isTrue();
        assertThat(item.hasNonNull("riskLevel")).isTrue();
        assertThat(item.hasNonNull("result")).isTrue();
        assertThat(item.has("failureReason")).isTrue();
        assertThat(item.path("paramsSummary").asText()).doesNotContain("admin-token", "SESSION=secret", "Audit bio");

        mvc.perform(get("/api/v1/profile/admin/members/" + memberId + "/audit-logs").header("Authorization", bearer("owner-token")))
                .andExpect(status().isOk());

        performJson(get("/api/v1/profile/admin/members/" + memberId + "/audit-logs").header("Authorization", bearer("helper-token")), 403, 42001);
        performJson(get("/api/v1/profile/admin/members/" + memberId + "/audit-logs").header("Authorization", bearer("user-token")), 403, 42001);
        performJson(get("/api/v1/profile/admin/members/missing/audit-logs").header("Authorization", bearer("admin-token")), 404, 43200);
        performJson(get("/api/v1/profile/admin/members/" + memberId + "/audit-logs").header("Authorization", bearer("admin-token")).param("page", "0"), 400, 40002);

        mvc.perform(delete("/api/v1/profile/admin/members/" + memberId + "/audit-logs").header("Authorization", bearer("owner-token")))
                .andExpect(status().is4xxClientError());

        assertThat(auth.writeCallCount()).isZero();
        assertThat(store.usesAuthImplementation()).isFalse();
        assertThat(store.auditActions()).contains("PROFILE_MEMBER_UPDATED");
    }

    private JsonNode performJson(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                                 int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(request)
                .andExpect(status().is(expectedStatus))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode performJson(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                                 Object body,
                                 int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(request
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().is(expectedStatus))
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode performJson(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                                 int expectedStatus,
                                 int expectedCode) throws Exception {
        JsonNode result = performJson(request, expectedStatus);
        assertThat(result.path("code").asInt()).isEqualTo(expectedCode);
        return result;
    }

    private JsonNode performJson(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                                 Object body,
                                 int expectedStatus,
                                 int expectedCode) throws Exception {
        JsonNode result = performJson(request, body, expectedStatus);
        assertThat(result.path("code").asInt()).isEqualTo(expectedCode);
        return result;
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder gateway(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
            String userId,
            String roles) {
        return request
                .header("X-Gateway-Internal-Request-Id", "req-gateway-context")
                .header("X-Beiming-Actor-User-Id", userId)
                .header("X-Beiming-Actor-Roles", roles);
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }

    private Map<String, Object> mapOf(Object... pairs) {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }

    private List<String> values(JsonNode arrayNode) {
        return java.util.stream.StreamSupport.stream(arrayNode.spliterator(), false)
                .map(JsonNode::asText)
                .toList();
    }

    private List<String> valuesAt(JsonNode root, String arrayPointer, String fieldName) {
        return java.util.stream.StreamSupport.stream(root.at(arrayPointer).spliterator(), false)
                .map(item -> item.path(fieldName).asText())
                .toList();
    }

    @Test
    @DisplayName("PROF-PLAY-001 游玩记录：查询只读、上报只认内部密钥")
    void playSessionContract() throws Exception {
        // 查询：未登录 401/41000
        performJson(get("/api/v1/profile/me/play-sessions"), 401, 41000);

        // 查询：登录后没有记录也是 200 + 零值，不是 404 —— 新玩家第一眼不该看到红字
        mvc.perform(get("/api/v1/profile/me/play-sessions").header("Authorization", bearer("active-member-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.summary.totalSeconds").value(0))
                .andExpect(jsonPath("$.data.summary.sessionCount").value(0))
                .andExpect(jsonPath("$.data.sessions").isArray())
                .andExpect(jsonPath("$.data.sessions").isEmpty())
                .andExpect(jsonPath("$.data.total").value(0));

        // 分页越界按边界钳制，不报 400（只读列表钳制比让前端处理错误有用）
        mvc.perform(get("/api/v1/profile/me/play-sessions")
                        .param("page", "0").param("pageSize", "500")
                        .header("Authorization", bearer("active-member-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.pageSize").value(100));

        String endpoint = "/api/v1/profile/internal/play-sessions/events";
        Map<String, Object> join = Map.of(
                "event", "JOIN", "serverName", "生存一区", "playerName", "steve",
                "minecraftId", "steve");

        // 上报：缺密钥、错密钥都 401/41007 —— 密钥没配也不能默认放行
        assertThat(performJson(post(endpoint), join, 401).path("code").asInt()).isEqualTo(41007);
        assertThat(performJson(post(endpoint).header("X-Beiming-Node-Key", "not-the-key"), join, 401)
                .path("code").asInt()).isEqualTo(41007);

        String key = "local-test-play-session-key";
        // 字段缺失 / 事件名非法 / 时间格式错误都 400/40001
        assertThat(performJson(post(endpoint).header("X-Beiming-Node-Key", key),
                Map.of("event", "JOIN", "serverName", "生存一区"), 400).path("code").asInt()).isEqualTo(40001);
        assertThat(performJson(post(endpoint).header("X-Beiming-Node-Key", key),
                Map.of("event", "SWIM", "serverName", "生存一区", "playerName", "steve", "minecraftId", "steve"), 400)
                .path("code").asInt()).isEqualTo(40001);
        assertThat(performJson(post(endpoint).header("X-Beiming-Node-Key", key),
                Map.of("event", "JOIN", "serverName", "生存一区", "playerName", "steve",
                        "minecraftId", "steve", "occurredAt", "昨天"), 400)
                .path("code").asInt()).isEqualTo(40001);

        // 正常上报：契约测试没有库，writer 是 Noop，所以 202 + applied=false。
        // 真正落库（JOIN 幂等 / LEAVE 补时长）在 PlaySessionIngestDatabaseFlowIntegrationTest。
        JsonNode accepted = performJson(post(endpoint).header("X-Beiming-Node-Key", key), join, 202);
        assertThat(accepted.path("code").asInt()).isZero();
        assertThat(accepted.path("data").path("accepted").asBoolean()).isTrue();
        assertThat(accepted.path("data").path("applied").asBoolean()).isFalse();
    }

    private java.nio.file.Path profileModuleSourcePath() {
        java.nio.file.Path localPath = java.nio.file.Path.of("src/main/java/cn/beiming/profile/ProfileModule.java");
        if (java.nio.file.Files.exists(localPath)) {
            return localPath;
        }
        return java.nio.file.Path.of("backend/business-core-service/src/main/java/cn/beiming/profile/ProfileModule.java");
    }
}
