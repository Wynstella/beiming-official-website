package cn.beiming.unifiedbackend;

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

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 网关管理接口在统一后端里必须认真实登录会话（2026-12-17）。
 *
 * <p>C 项：网关原本只认硬编码桩 token（owner-token 等）或 HTTP 回环到
 * {@code 127.0.0.1:8130/api/v1/auth/session/verify}；统一后端只有一个进程、8130 无人监听，
 * 所以带真实 {@code ses_*} token 访问 {@code /api/v1/gateway/admin/routes} 在容器里必得
 * {@code 502 / 46000 auth verification unavailable}。网关管理页整页打不开。
 *
 * <p>契约：本进程的 {@code AuthSessionResolver} 优先解析出会话主体，不再回环；
 * 无 token 仍然是 {@code 401/41000}，USER 会话是 {@code 403/42001}。
 */
@SpringBootTest(classes = UnifiedBackendServiceApplication.class)
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class GatewayAdminSessionAuthTest {

    private static final String PASSWORD = "Password12345";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Test
    @DisplayName("GATEWAY-AUTH-001 真实 ADMIN 会话可读 routes/upstreams，不是 502 回环")
    void adminRealSessionReadsGatewayAdminRoutes() throws Exception {
        String adminToken = login("admin");

        JsonNode routes = performJson(get("/api/v1/gateway/admin/routes")
                .param("pageSize", "100")
                .header("Authorization", bearer(adminToken)), 200);
        assertThat(routes.at("/code").asInt()).isEqualTo(0);
        assertThat(routes.at("/data/items").size()).isGreaterThanOrEqualTo(25);

        JsonNode upstreams = performJson(get("/api/v1/gateway/admin/upstreams")
                .param("pageSize", "100")
                .header("Authorization", bearer(adminToken)), 200);
        assertThat(upstreams.at("/code").asInt()).isEqualTo(0);
        assertThat(upstreams.at("/data/items").size()).isGreaterThanOrEqualTo(25);
    }

    @Test
    @DisplayName("GATEWAY-AUTH-002 OWNER 会话可读；USER 会话 403/42001；无 token 401/41000")
    void roleGateOnGatewayAdminRoutes() throws Exception {
        String ownerToken = login("owner");
        JsonNode owner = performJson(get("/api/v1/gateway/admin/ops/summary")
                .header("Authorization", bearer(ownerToken)), 200);
        assertThat(owner.at("/code").asInt()).isEqualTo(0);

        String userToken = login("user");
        JsonNode denied = performJson(get("/api/v1/gateway/admin/routes")
                .header("Authorization", bearer(userToken)), 403);
        assertThat(denied.at("/code").asInt()).isEqualTo(42001);

        performJson(get("/api/v1/gateway/admin/routes"), 401);
    }

    @Test
    @DisplayName("GATEWAY-AUTH-003 伪造 ses_ 会话回 401/41001，不是 502")
    void fakeSessionIsUnauthorized() throws Exception {
        JsonNode fake = performJson(get("/api/v1/gateway/admin/routes")
                .header("Authorization", "Bearer ses_not-a-real-session"), 401);
        assertThat(fake.at("/code").asInt()).isEqualTo(41001);
    }

    private String login(String username) throws Exception {
        JsonNode logged = performJson(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("username", username, "password", PASSWORD))), 200);
        return logged.at("/data/accessToken").asText();
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private JsonNode performJson(MockHttpServletRequestBuilder builder, int statusCode) throws Exception {
        MvcResult result = mvc.perform(builder.accept(MediaType.APPLICATION_JSON))
                .andExpect(status().is(statusCode))
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }
}
