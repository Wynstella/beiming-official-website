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
