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

/**
 * 关注关系（follows）的真库链路：契约见 docs/api-reference.md「关注关系（/follows）」。
 *
 * <p>全部走真实 HTTP（RANDOM_PORT）+ Testcontainers PostgreSQL，不 MockMvc；
 * 每个成功写接口都用独立 SQL 核对业务表、审计、幂等和请求日志。
 */
@SpringBootTest(
        classes = BusinessCoreServiceApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.autoconfigure.exclude=",
                "spring.flyway.enabled=true"
        }
)
@Testcontainers
class FollowsDatabaseFlowIntegrationTest {

    static {
        System.setProperty("api.version", System.getProperty("api.version", "1.40"));
    }

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("beiming_follows_flow")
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
    void setUp() throws Exception {
        store.reset();
        store.seedOwner("owner", "Password12345");
        // 关注是成员之间的关系：owner 自己也要建档，否则 follower_member_id 为空
        activateOwner();
        // 同一 Testcontainers 库跨用例复用：每例开始前把 follows 相关行清掉
        try (Connection connection = openConnection()) {
            execute(connection, "DELETE FROM follows");
            execute(connection, "DELETE FROM app_audit_logs WHERE target_type = 'FOLLOW'");
            execute(connection, "DELETE FROM app_request_logs WHERE path LIKE '/api/v1/follows%'");
            execute(connection, "DELETE FROM app_idempotency_records WHERE scope LIKE 'follows.%'");
        }
    }

    @Test
    void followListAndUnfollowPersistToPostgres() throws Exception {
        MemberFixture peer = seedActiveMember("follow-flow");
        String ownerToken = login("owner");

        JsonNode followed = call(HttpMethod.POST, "/api/v1/follows/me/following/" + peer.memberId(), ownerToken,
                Map.of("idempotencyKey", "follow-key-0001"));
        assertThat(followed.at("/data/following").asBoolean()).isTrue();
        assertThat(followed.at("/data/memberId").asText()).isEqualTo(peer.memberId());
        assertThat(followed.at("/data/followersCount").asInt()).isEqualTo(1);
        assertThat(followed.at("/data/followedAt").asText()).isNotBlank();

        // 我关注的
        JsonNode following = call(HttpMethod.GET, "/api/v1/follows/me/following", ownerToken, null);
        assertThat(following.at("/data/total").asInt()).isEqualTo(1);
        assertThat(following.at("/data/items/0/memberId").asText()).isEqualTo(peer.memberId());
        assertThat(following.at("/data/items/0/displayName").asText()).isNotBlank();
        assertThat(following.at("/data/items/0/followedAt").asText()).isNotBlank();

        // 对方的粉丝列表里应该有 owner（用 owner 的 memberId 或至少不是我自己）
        JsonNode followers = call(HttpMethod.GET, "/api/v1/follows/me/followers", peer.token(), null);
        assertThat(followers.at("/data/total").asInt()).isEqualTo(1);
        assertThat(followers.at("/data/items/0/memberId").asText()).startsWith("mem_");

        // 公开摘要：登录者已关注 / 匿名不可见
        JsonNode summary = call(HttpMethod.GET, "/api/v1/follows/members/" + peer.memberId(), ownerToken, null);
        assertThat(summary.at("/data/following").asBoolean()).isTrue();
        assertThat(summary.at("/data/followersCount").asInt()).isEqualTo(1);
        assertThat(summary.at("/data/followingCount").asInt()).isZero();
        assertThat(summary.at("/data/displayName").asText()).isNotBlank();

        ResponseEntity<String> anonymous = rawCall(HttpMethod.GET, "/api/v1/follows/members/" + peer.memberId(), null, null);
        assertThat(anonymous.getStatusCode().value()).isEqualTo(200);
        assertThat(objectMapper.readTree(anonymous.getBody()).at("/data/following").asBoolean()).isFalse();

        try (Connection connection = openConnection()) {
            assertThat(count(connection, "SELECT COUNT(*) FROM follows WHERE followee_member_id = '" + peer.memberId() + "'"))
                    .isEqualTo(1L);
            assertThat(count(connection, "SELECT COUNT(*) FROM app_audit_logs WHERE action = 'FOLLOW_ADDED' AND target_id = '"
                    + peer.memberId() + "'")).isEqualTo(1L);
            assertThat(count(connection, "SELECT COUNT(*) FROM app_idempotency_records WHERE scope = 'follows.follow' AND idempotency_key = 'follow-key-0001'"))
                    .isEqualTo(1L);
            assertThat(count(connection, "SELECT COUNT(*) FROM app_request_logs WHERE path LIKE '/api/v1/follows%'")).isNotZero();
        }
        System.out.println("SQL evidence: follows + app_audit_logs(FOLLOW_ADDED) + app_idempotency_records + app_request_logs persisted for " + peer.memberId());

        // 取消关注
        JsonNode unfollowed = call(HttpMethod.DELETE, "/api/v1/follows/me/following/" + peer.memberId(), ownerToken, null);
        assertThat(unfollowed.at("/data/following").asBoolean()).isFalse();
        assertThat(unfollowed.at("/data/followersCount").asInt()).isZero();

        JsonNode followingAfter = call(HttpMethod.GET, "/api/v1/follows/me/following", ownerToken, null);
        assertThat(followingAfter.at("/data/total").asInt()).isZero();

        try (Connection connection = openConnection()) {
            assertThat(count(connection, "SELECT COUNT(*) FROM follows WHERE followee_member_id = '" + peer.memberId() + "'"))
                    .isZero();
            assertThat(count(connection, "SELECT COUNT(*) FROM app_audit_logs WHERE action = 'FOLLOW_REMOVED' AND target_id = '"
                    + peer.memberId() + "'")).isEqualTo(1L);
        }
        System.out.println("SQL evidence: unfollow removed follows row and wrote FOLLOW_REMOVED audit for " + peer.memberId());
    }

    @Test
    void duplicateFollowIsIdempotentAndDoesNotDuplicateRow() throws Exception {
        MemberFixture peer = seedActiveMember("follow-dup");
        String ownerToken = login("owner");

        // 不带幂等键的重复关注也必须收敛成一条关系
        JsonNode first = call(HttpMethod.POST, "/api/v1/follows/me/following/" + peer.memberId(), ownerToken, null);
        JsonNode second = call(HttpMethod.POST, "/api/v1/follows/me/following/" + peer.memberId(), ownerToken, null);
        assertThat(first.at("/data/following").asBoolean()).isTrue();
        assertThat(second.at("/data/following").asBoolean()).isTrue();
        assertThat(second.at("/data/followersCount").asInt()).isEqualTo(1);
        assertThat(second.at("/data/followedAt").asText()).isEqualTo(first.at("/data/followedAt").asText());

        try (Connection connection = openConnection()) {
            assertThat(count(connection, "SELECT COUNT(*) FROM follows WHERE followee_member_id = '" + peer.memberId() + "'"))
                    .isEqualTo(1L);
        }
    }

    @Test
    void rejectsUnknownAnonymousAndBadPagination() throws Exception {
        MemberFixture peer = seedActiveMember("follow-reject");
        String ownerToken = login("owner");

        ResponseEntity<String> unknown = rawCall(HttpMethod.POST, "/api/v1/follows/me/following/mem_does_not_exist", ownerToken, null);
        assertThat(unknown.getStatusCode().value()).isEqualTo(404);
        assertThat(objectMapper.readTree(unknown.getBody()).at("/code").asInt()).isEqualTo(49970);

        // 空 memberId 走不到路径（Spring 不走这个映射），用非法编号测 404 同一口径
        ResponseEntity<String> anonymous = rawCall(HttpMethod.GET, "/api/v1/follows/me/following", null, null);
        assertThat(anonymous.getStatusCode().value()).isEqualTo(401);
        assertThat(objectMapper.readTree(anonymous.getBody()).at("/code").asInt()).isEqualTo(41001);

        ResponseEntity<String> badPage = rawCall(HttpMethod.GET, "/api/v1/follows/me/following?page=0", ownerToken, null);
        assertThat(badPage.getStatusCode().value()).isEqualTo(400);
        assertThat(objectMapper.readTree(badPage.getBody()).at("/code").asInt()).isEqualTo(40002);

        ResponseEntity<String> bigPage = rawCall(HttpMethod.GET, "/api/v1/follows/me/followers?pageSize=1000", ownerToken, null);
        assertThat(bigPage.getStatusCode().value()).isEqualTo(400);
        assertThat(objectMapper.readTree(bigPage.getBody()).at("/code").asInt()).isEqualTo(40002);

        // 非法幂等键长度（8-80）→ 400/40001
        ResponseEntity<String> badKey = rawCall(HttpMethod.POST, "/api/v1/follows/me/following/" + peer.memberId(), ownerToken,
                Map.of("idempotencyKey", "short"));
        assertThat(badKey.getStatusCode().value()).isEqualTo(400);
        assertThat(objectMapper.readTree(badKey.getBody()).at("/code").asInt()).isEqualTo(40001);
    }

    @Test
    void selfFollowIsRejectedForAMemberAccount() throws Exception {
        MemberFixture peer = seedActiveMember("follow-self");
        ResponseEntity<String> self = rawCall(HttpMethod.POST, "/api/v1/follows/me/following/" + peer.memberId(), peer.token(), null);
        assertThat(self.getStatusCode().value()).isEqualTo(400);
        assertThat(objectMapper.readTree(self.getBody()).at("/code").asInt()).isEqualTo(40001);
        assertThat(self.getBody()).contains("cannot follow yourself");

        try (Connection connection = openConnection()) {
            assertThat(count(connection, "SELECT COUNT(*) FROM follows WHERE follower_member_id = '" + peer.memberId() + "'"))
                    .isZero();
        }
    }

    @Test
    void idempotencyReplayReturnsFirstResponseAndConflictRejects() throws Exception {
        MemberFixture first = seedActiveMember("follow-idem-a");
        MemberFixture second = seedActiveMember("follow-idem-b");
        String ownerToken = login("owner");

        String key = "idem-key-00000001";
        JsonNode a1 = call(HttpMethod.POST, "/api/v1/follows/me/following/" + first.memberId(), ownerToken,
                Map.of("idempotencyKey", key));
        JsonNode a2 = call(HttpMethod.POST, "/api/v1/follows/me/following/" + first.memberId(), ownerToken,
                Map.of("idempotencyKey", key));
        assertThat(a2.at("/data/followedAt").asText()).isEqualTo(a1.at("/data/followedAt").asText());

        // 同键不同成员（请求指纹不同）→ 409/49972
        ResponseEntity<String> conflict = rawCall(HttpMethod.POST, "/api/v1/follows/me/following/" + second.memberId(),
                ownerToken, Map.of("idempotencyKey", key));
        assertThat(conflict.getStatusCode().value()).isEqualTo(409);
        assertThat(objectMapper.readTree(conflict.getBody()).at("/code").asInt()).isEqualTo(49972);

        try (Connection connection = openConnection()) {
            assertThat(count(connection, "SELECT COUNT(*) FROM follows WHERE followee_member_id = '" + first.memberId() + "'"))
                    .isEqualTo(1L);
            assertThat(count(connection, "SELECT COUNT(*) FROM follows WHERE followee_member_id = '" + second.memberId() + "'"))
                    .isZero();
            assertThat(count(connection, "SELECT COUNT(*) FROM app_audit_logs WHERE action = 'FOLLOW_ADDED' AND target_id = '"
                    + first.memberId() + "'")).isEqualTo(1L);
        }
    }

    // ── helpers ──────────────────────────────────────────────────────────

    /** owner 建档，返回其 memberId。 */
    private String activateOwner() throws Exception {
        String ownerToken = login("owner");
        JsonNode activated = call(HttpMethod.POST, "/api/v1/profile/admin/members/activate", ownerToken,
                Map.of("userId", userId(ownerToken), "reason", "follows contract owner"));
        String memberId = activated.at("/data/memberId").asText();
        assertThat(memberId).as("owner 激活必须返回 memberId").startsWith("mem_");
        return memberId;
    }

    private MemberFixture seedActiveMember(String tag) throws Exception {
        String name = "peer_" + tag.replace("-", "") + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 6);
        store.seedUser(name, "Password12345", Set.of("USER"), Set.of(), "ACTIVE");
        String token = login(name);
        JsonNode activated = call(HttpMethod.POST, "/api/v1/profile/admin/members/activate", login("owner"),
                Map.of("userId", userId(token), "reason", "follows contract"));
        String memberId = activated.at("/data/memberId").asText();
        assertThat(memberId).as("激活必须返回 memberId").startsWith("mem_");
        return new MemberFixture(memberId, token);
    }

    private record MemberFixture(String memberId, String token) {
    }

    private String login(String username) throws Exception {
        ResponseEntity<String> response = rawCall(HttpMethod.POST, "/api/v1/auth/login", null,
                Map.of("username", username, "password", "Password12345"));
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        String token = objectMapper.readTree(response.getBody()).at("/data/accessToken").asText();
        assertThat(token).isNotBlank();
        return token;
    }

    private String userId(String token) throws Exception {
        JsonNode data = call(HttpMethod.GET, "/api/v1/auth/me", token, null).at("/data");
        if (data.has("id")) return data.get("id").asText();
        return data.at("/userId").asText();
    }

    private JsonNode call(HttpMethod method, String path, String token, Object body) throws Exception {
        ResponseEntity<String> response = rawCall(method, path, token, body);
        assertThat(response.getStatusCode().value())
                .as(method + " " + path + " 应成功；响应=" + response.getBody())
                .isBetween(200, 299);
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

    private void execute(Connection connection, String sql) throws Exception {
        try (var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private long count(Connection connection, String sql) throws Exception {
        try (ResultSet resultSet = connection.createStatement().executeQuery(sql)) {
            resultSet.next();
            return resultSet.getLong(1);
        }
    }
}
