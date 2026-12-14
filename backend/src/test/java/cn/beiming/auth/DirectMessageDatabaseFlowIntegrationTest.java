package cn.beiming.auth;

import cn.beiming.auth.AuthStore;
import cn.beiming.core.BusinessCoreServiceApplication;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        classes = BusinessCoreServiceApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.autoconfigure.exclude=",
                "spring.flyway.enabled=true"
        }
)
@Testcontainers
class DirectMessageDatabaseFlowIntegrationTest {

    static {
        System.setProperty("api.version", System.getProperty("api.version", "1.40"));
    }

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("beiming_dm_flow")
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
    TestRestTemplate http;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    AuthStore store;

    @BeforeEach
    void setUp() {
        store.reset();
        store.seedOwner("owner", "Password12345");
    }

    @Test
    void membersExchangeMessagesCountUnreadAndPersistToPostgreSql() throws Exception {
        String peerName = "peer_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        store.seedUser(peerName, "Password12345", Set.of("USER"), Set.of(), "ACTIVE");

        String ownerToken = login("owner");
        String peerToken = login(peerName);
        String peerId = userId(peerToken);

        JsonNode opened = call(HttpMethod.POST, "/api/v1/messages/conversations", ownerToken, Map.of("targetUserId", peerId));
        String conversationId = opened.at("/data/conversationId").asText();
        assertThat(conversationId).startsWith("conv-");
        assertThat(opened.at("/data/created").asBoolean()).isTrue();

        JsonNode sent = call(HttpMethod.POST, "/api/v1/messages/conversations/" + conversationId + "/messages", ownerToken, Map.of("body", "你好，私信链路验证"));
        assertThat(sent.at("/data/body").asText()).isEqualTo("你好，私信链路验证");

        JsonNode peerList = call(HttpMethod.GET, "/api/v1/messages/conversations", peerToken, null);
        assertThat(peerList.at("/data/items").size()).isEqualTo(1);
        assertThat(peerList.at("/data/items/0/unreadCount").asInt()).isEqualTo(1);
        assertThat(peerList.at("/data/items/0/lastMessage/body").asText()).isEqualTo("你好，私信链路验证");
        // 2026-12-14：会话要把对方名字直接下发。公开成员名录禁止暴露 userId，
        // 前端翻不出 `usr_` 是谁，只能靠这里给，否则页面甩一串 usr_xxx。
        // 注意视角：这里用 peerToken 查列表，「对方」是 owner 不是 peer 本人，别拿 peerId 去比。
        assertThat(peerList.at("/data/items/0/peerUserId").asText()).isNotBlank();
        assertThat(peerList.at("/data/items/0/peerDisplayName").asText()).isNotBlank();

        JsonNode unreadBefore = call(HttpMethod.GET, "/api/v1/messages/unread-count", peerToken, null);
        assertThat(unreadBefore.at("/data/count").asInt()).isEqualTo(1);

        call(HttpMethod.POST, "/api/v1/messages/conversations/" + conversationId + "/read", peerToken, null);
        JsonNode unreadAfter = call(HttpMethod.GET, "/api/v1/messages/unread-count", peerToken, null);
        assertThat(unreadAfter.at("/data/count").asInt()).isZero();

        call(HttpMethod.POST, "/api/v1/messages/conversations/" + conversationId + "/messages", peerToken, Map.of("body", "收到"));
        JsonNode messages = call(HttpMethod.GET, "/api/v1/messages/conversations/" + conversationId + "/messages", ownerToken, null);
        assertThat(messages.at("/data/total").asInt()).isEqualTo(2);
        assertThat(messages.at("/data/items/1/body").asText()).isEqualTo("收到");

        try (Connection connection = openConnection()) {
            assertThat(count(connection, "SELECT COUNT(*) FROM dm_messages WHERE conversation_id = '" + conversationId + "'")).isEqualTo(2L);
            assertThat(count(connection, "SELECT COUNT(*) FROM dm_participants WHERE conversation_id = '" + conversationId + "'")).isEqualTo(2L);
        }
        System.out.println("SQL evidence: dm_conversations/dm_participants/dm_messages persisted 2 messages and 2 participants for conversation " + conversationId);
    }

    @Test
    void blockedPeerCannotSendAndSelfConversationIsRejected() throws Exception {
        String peerName = "peer_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        store.seedUser(peerName, "Password12345", Set.of("USER"), Set.of(), "ACTIVE");
        String ownerToken = login("owner");
        String peerToken = login(peerName);
        String peerId = userId(peerToken);

        String conversationId = call(HttpMethod.POST, "/api/v1/messages/conversations", ownerToken, Map.of("targetUserId", peerId))
                .at("/data/conversationId").asText();
        call(HttpMethod.POST, "/api/v1/messages/conversations/" + conversationId + "/block", peerToken, Map.of("blocked", true));

        ResponseEntity<String> blocked = rawCall(HttpMethod.POST, "/api/v1/messages/conversations/" + conversationId + "/messages", ownerToken, Map.of("body", "还能发吗"));
        assertThat(blocked.getStatusCode().value()).isEqualTo(409);
        assertThat(objectMapper.readTree(blocked.getBody()).at("/code").asInt()).isEqualTo(49502);

        ResponseEntity<String> self = rawCall(HttpMethod.POST, "/api/v1/messages/conversations", ownerToken, Map.of("targetUserId", userId(ownerToken)));
        assertThat(self.getStatusCode().value()).isEqualTo(400);
        assertThat(objectMapper.readTree(self.getBody()).at("/code").asInt()).isEqualTo(40001);

        ResponseEntity<String> anonymous = rawCall(HttpMethod.GET, "/api/v1/messages/conversations", null, null);
        assertThat(anonymous.getStatusCode().value()).isEqualTo(401);
        assertThat(objectMapper.readTree(anonymous.getBody()).at("/code").asInt()).isEqualTo(41001);
        System.out.println("SQL evidence: blocked peer send -> 409/49502, self conversation -> 400/40001, anonymous -> 401/41001.");
    }

    // ── helpers ──────────────────────────────────────────────────────────

    /**
     * 从成员主页发私信：前端手里只有 `memberId`（公开详情按隐私契约不下发 `userId`）。
     *
     * <p>测的是「这个入参真的能建出会话」+「假编号必须被拒」，不是「代码里有没有那个 if」：
     * 所以全程走真实入口 —— 登录、激活成员（生成 memberId）、再建会话、再回头查会话列表
     * 确认 `peerUserId` 是 `usr_` 开头。直插库造 memberId 会绕过 profile 的持有者安装，
     * 两个模块各自绿、合起来照样不通。
     *
     * <p>拆成三个方法而不是一条串下来：串在一起时第一个断言红了后面就都不执行，
     * 「究竟是哪条校验有效」看不出来。
     */
    @Test
    void memberIdOpensConversation() throws Exception {
        MemberFixture peer = seedActiveMember("dm-ok");
        String ownerToken = login("owner");

        ResponseEntity<String> opened = rawCall(HttpMethod.POST, "/api/v1/messages/conversations", ownerToken,
                Map.of("memberId", peer.memberId()));
        assertThat(opened.getStatusCode().value())
                .as("只给 memberId 必须能建会话；响应=" + opened.getBody())
                .isEqualTo(200);
        assertThat(objectMapper.readTree(opened.getBody()).at("/data/created").asBoolean()).isTrue();

        // 回头查对方的会话列表，确认落到的是真账号而不是那串 mem_
        JsonNode peerList = call(HttpMethod.GET, "/api/v1/messages/conversations", peer.token(), null);
        String peerPeerUserId = peerList.at("/data/items/0/peerUserId").asText();
        assertThat(peerPeerUserId)
                .as("会话里存的对方 id 必须是 usr_ 开头的账号主键；存成 mem_ 说明没有做换算")
                .startsWith("usr_");
    }

    @Test
    void unknownMemberIdIsRejected() throws Exception {
        String ownerToken = login("owner");
        long conversationsBefore;
        long participantsBefore;
        try (Connection connection = openConnection()) {
            conversationsBefore = count(connection, "SELECT COUNT(*) FROM dm_conversations");
            participantsBefore = count(connection, "SELECT COUNT(*) FROM dm_participants");
        }

        ResponseEntity<String> unknownMember = rawCall(HttpMethod.POST, "/api/v1/messages/conversations", ownerToken,
                Map.of("memberId", "mem_does_not_exist"));
        assertThat(unknownMember.getStatusCode().value())
                .as("假 memberId 必须 404，不能当 userId 用；响应=" + unknownMember.getBody())
                .isEqualTo(404);
        assertThat(objectMapper.readTree(unknownMember.getBody()).at("/code").asInt()).isEqualTo(49401);

        // 被拒的那次不该留下任何新会话行 —— 凭空造脏会话正是这条要挡的。
        // 比的是「前后差值」而不是「绝对为 0」：同一个 Postgres 容器跨测试复用，
        // 前面那条成功建的会话还在库里，断言绝对 0 会红在一个与被测行为无关的地方。
        try (Connection connection = openConnection()) {
            assertThat(count(connection, "SELECT COUNT(*) FROM dm_conversations")).isEqualTo(conversationsBefore);
            assertThat(count(connection, "SELECT COUNT(*) FROM dm_participants")).isEqualTo(participantsBefore);
        }
    }

    @Test
    void unknownUserIdIsRejected() throws Exception {
        String ownerToken = login("owner");
        long conversationsBefore;
        try (Connection connection = openConnection()) {
            conversationsBefore = count(connection, "SELECT COUNT(*) FROM dm_conversations");
        }

        ResponseEntity<String> unknownUser = rawCall(HttpMethod.POST, "/api/v1/messages/conversations", ownerToken,
                Map.of("targetUserId", "usr_does_not_exist"));
        assertThat(unknownUser.getStatusCode().value())
                .as("假 userId 必须 404，否则会造出双方都不存在的脏会话；响应=" + unknownUser.getBody())
                .isEqualTo(404);
        assertThat(objectMapper.readTree(unknownUser.getBody()).at("/code").asInt()).isEqualTo(49401);

        try (Connection connection = openConnection()) {
            assertThat(count(connection, "SELECT COUNT(*) FROM dm_conversations")).isEqualTo(conversationsBefore);
        }
    }

    /** 建一个 ACTIVE 账号并走管理台激活建档，返回 (memberId, token)。 */
    private MemberFixture seedActiveMember(String tag) throws Exception {
        String name = "peer_" + tag + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 6);
        store.seedUser(name, "Password12345", Set.of("USER"), Set.of(), "ACTIVE");
        String token = login(name);
        JsonNode activated = call(HttpMethod.POST, "/api/v1/profile/admin/members/activate", login("owner"),
                Map.of("userId", userId(token), "reason", "dm memberId contract"));
        String memberId = activated.at("/data/memberId").asText();
        assertThat(memberId).as("激活必须返回 memberId，否则这条测试验证不到真实入参").startsWith("mem_");
        return new MemberFixture(memberId, token);
    }

    private record MemberFixture(String memberId, String token) {
    }

    private String login(String username) throws Exception {
        ResponseEntity<String> response = rawCall(HttpMethod.POST, "/api/v1/auth/login", null,
                Map.of("username", username, "password", "Password12345"));
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        JsonNode json = objectMapper.readTree(response.getBody());
        String token = json.at("/data/accessToken").asText();
        assertThat(token).isNotBlank();
        return token;
    }

    private String userId(String token) throws Exception {
        JsonNode response = call(HttpMethod.GET, "/api/v1/auth/me", token, null);
        JsonNode data = response.at("/data");
        if (data.has("id")) return data.get("id").asText();
        return data.at("/userId").asText();
    }

    private JsonNode call(HttpMethod method, String path, String token, Object body) throws Exception {
        ResponseEntity<String> response = rawCall(method, path, token, body);
        assertThat(response.getStatusCode().value()).isBetween(200, 299);
        return objectMapper.readTree(response.getBody());
    }

    private ResponseEntity<String> rawCall(HttpMethod method, String path, String token, Object body) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) headers.setBearerAuth(token);
        String payload = body == null ? null : objectMapper.writeValueAsString(body);
        return http.exchange("http://127.0.0.1:" + port + path, method,
                new HttpEntity<>(payload, headers), String.class);
    }

    private Connection openConnection() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private long count(Connection connection, String sql) throws Exception {
        try (ResultSet resultSet = connection.createStatement().executeQuery(sql)) {
            resultSet.next();
            return resultSet.getLong(1);
        }
    }
}
