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
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 社区真实会话的身份快照与处罚对象（2026-12-17）。
 *
 * <p>真实注册用户走 {@code /api/v1/auth/register} 拿 {@code ses_*} 会话，在统一后端上下文里
 * （profile / auth 都装配）验证三件事，锁住「真实路径上合成 id」这组假数据：
 * <ol>
 *   <li>没有成员档案的账号（{@code PENDING_PROFILE}）发帖被拦 {@code 409/49022}
 *       —— 此前真实会话的 status 恒写死 {@code ACTIVE}，这条门槛在真实用户身上永远不生效。</li>
 *   <li>建档成成员后发帖，作者快照的 {@code memberId} 是真实 {@code mem_*}、
 *       {@code memberStatusSnapshot} 是真实档案状态、{@code minecraftIdSnapshot} 是真实 MC 绑定；
 *       不再出现 {@code member-<userId>} / {@code <userId>_mc} 这种按账号拼出来的假值。</li>
 *   <li>处罚创建必须带 {@code targetMemberId}，且建档账号传了与真实档案不一致的编号要回
 *       {@code 400/40001}，不再由服务端用 {@code targetUserId} 拼一个替代。</li>
 * </ol>
 */
@SpringBootTest(classes = UnifiedBackendServiceApplication.class)
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CommunityRealSessionIdentityTest {

    private static final String PASSWORD = "Password12345";
    private static final String MC_ID = "CommRealMc";
    private static final String MC_UUID = "cccccccccccccccccccccccccccccccc";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    AuthStore authStore;

    @Test
    @DisplayName("COMM-IDENT：真实会话的社区作者快照取真实档案/绑定，处罚 targetMemberId 不再由服务端拼接")
    void realSessionSnapshotUsesRealProfileAndBinding() throws Exception {
        String run = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String username = "comm_" + run;
        String displayName = "社区真人" + run;
        String email = "1" + (Math.abs((long) username.hashCode()) % 1_000_000_000L) + "@qq.com";

        // 1) 真实注册（PENDING_PROFILE，没有成员档案）
        authStore.seedEmailCodeForTests(email, "123456");
        JsonNode registered = performJson(post("/api/v1/auth/register"), Map.of(
                "invitationCode", "PLAYER-CODE-1",
                "username", username,
                "password", PASSWORD,
                "displayName", displayName,
                "email", email,
                "emailCode", "123456",
                "idempotencyKey", "comm-register-" + run), 201);
        String token = registered.at("/data/accessToken").asText();
        String userId = registered.at("/data/user/id").asText();
        assertThat(token).startsWith("ses_");
        assertThat(userId).startsWith("usr_");

        // 2) 没档案的账号发帖：待激活档案限制生效（409/49022）
        performJson(post("/api/v1/community/me/posts").header("Authorization", bearer(token)),
                postBody("board-general", "comm-pending-post-" + run), 409, 49022);

        // 3) 绑定 MC，然后由 owner 真实建档
        performJson(put("/api/v1/auth/me/minecraft-binding").header("Authorization", bearer(token)),
                Map.of("minecraftId", MC_ID, "minecraftUuid", MC_UUID), 200);
        String ownerToken = login("owner");
        JsonNode activated = performJson(post("/api/v1/profile/admin/members/activate")
                .header("Authorization", bearer(ownerToken)),
                Map.of("userId", userId, "reason", "community identity test"), 201);
        String memberId = activated.at("/data/memberId").asText();
        assertThat(memberId).startsWith("mem_");

        // 3b) 档案建好了，但账号还停在 PENDING_PROFILE（ADMIN 建档接口不做 auth 状态提升，
        //     提升走的是白名单审批 / onboarding 的 ProfileActivationResolver 路径）。
        //     账号激活放行后，作者快照里的 memberStatusSnapshot 才应是档案的 ACTIVE。
        performJson(patch("/api/v1/auth/admin/users/" + userId)
                .header("Authorization", bearer(ownerToken)),
                Map.of("status", "ACTIVE", "reason", "社区身份快照测试：激活账号"), 200);

        // 4) 建档后发帖：作者快照就是真实档案与绑定
        JsonNode post = performJson(post("/api/v1/community/me/posts").header("Authorization", bearer(token)),
                postBody("board-general", "comm-member-post-" + run), 201);
        JsonNode author = post.at("/data/author");
        assertThat(author.path("memberId").isNull()).isFalse();
        assertThat(author.at("/memberId").asText()).isEqualTo(memberId);
        assertThat(author.at("/memberId").asText()).doesNotStartWith("member-");
        assertThat(author.at("/memberStatusSnapshot").asText()).isEqualTo("ACTIVE");
        assertThat(author.at("/minecraftIdSnapshot").asText()).isEqualTo(MC_ID);
        assertThat(author.toString()).doesNotContain(userId + "_mc");

        // 5) 处罚创建：缺 targetMemberId → 400/40001；与真实档案不一致 → 400/40001；正确值照录
        Map<String, Object> admin = loginAdmin();
        String adminToken = (String) admin.get("token");
        Map<String, Object> missing = penaltyBody(userId, null, "comm-penalty-missing-" + run);
        performJson(post("/api/v1/community/admin/penalties").header("Authorization", bearer(adminToken)),
                missing, 400, 40001);
        Map<String, Object> mismatch = penaltyBody(userId, "member-" + userId, "comm-penalty-mismatch-" + run);
        performJson(post("/api/v1/community/admin/penalties").header("Authorization", bearer(adminToken)),
                mismatch, 400, 40001);
        JsonNode penalty = performJson(post("/api/v1/community/admin/penalties")
                .header("Authorization", bearer(adminToken)),
                penaltyBody(userId, memberId, "comm-penalty-ok-" + run), 201);
        assertThat(penalty.at("/data/targetMemberId").asText()).isEqualTo(memberId);
        assertThat(penalty.at("/data/targetUserId").asText()).isEqualTo(userId);
    }

    private String login(String username) throws Exception {
        JsonNode logged = performJson(post("/api/v1/auth/login"),
                Map.of("username", username, "password", PASSWORD), 200);
        return logged.at("/data/accessToken").asText();
    }

    private Map<String, Object> loginAdmin() throws Exception {
        return Map.of("token", login("admin"));
    }

    private Map<String, Object> postBody(String boardId, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("boardId", boardId);
        body.put("type", "DISCUSSION");
        body.put("title", "真实会话身份快照测试帖");
        body.put("summary", "验证作者快照");
        body.put("body", "这条帖子的作者快照必须来自真实档案与真实绑定。");
        body.put("tags", java.util.List.of("general"));
        body.put("idempotencyKey", idempotencyKey);
        return body;
    }

    private Map<String, Object> penaltyBody(String targetUserId, String targetMemberId, String idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("targetUserId", targetUserId);
        if (targetMemberId != null) body.put("targetMemberId", targetMemberId);
        body.put("type", "WARNING");
        body.put("publicReason", "身份快照测试处罚");
        body.put("reason", "验证 targetMemberId 取真实成员编号");
        body.put("confirmText", "CREATE_COMMUNITY_PENALTY");
        body.put("idempotencyKey", idempotencyKey);
        return body;
    }

    private String bearer(String token) {
        return "Bearer " + token;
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
