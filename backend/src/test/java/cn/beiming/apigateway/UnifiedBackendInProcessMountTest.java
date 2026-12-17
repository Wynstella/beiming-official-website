package cn.beiming.apigateway;

import cn.beiming.unifiedbackend.UnifiedBackendServiceApplication;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = {UnifiedBackendServiceApplication.class, UnifiedBackendInProcessMountTest.FailOnMountedProxyConfig.class},
        properties = {
                // 本用例验证「网关进程内挂载路由优先于 catch-all 代理」，路径能被命中即为通过。
                // 它用 owner-token 这类桩 token 换取主体；ops-control 接真实会话后桩 token 默认关闭，
                // 这里显式开启，否则 401 会被误读成「路由没挂载」。
                "ops-control.auth.stub-tokens-enabled=true",
                // 网关管理接口也收紧了：硬编码桩 token 默认关闭，这里显式打开才能继续用 helper-token。
                "api-gateway.auth.local-stub-tokens-enabled=true"
        })
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class UnifiedBackendInProcessMountTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private FailOnMountedProxyHttpClient client;

    @BeforeEach
    void reset() {
        client.reset();
    }

    @Test
    void servesGuideMaterialAndOnlineMapInProcessBeforeGatewayCatchAllProxy() throws Exception {
        mvc.perform(get("/api/v1/guides/categories").header("X-Request-Id", "req-guide-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/materials/featured").header("X-Request-Id", "req-material-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/online-map/health").header("X-Request-Id", "req-online-map-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        assertThat(client.calls()).doesNotContain("GUIDE", "MATERIAL", "ONLINE_MAP");
    }

    @Test
    void servesBusinessCoreRoutesInProcessBeforeGatewayCatchAllProxy() throws Exception {
        mvc.perform(get("/api/v1/business-core/health").header("X-Request-Id", "req-business-core-self"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.service").value("business-core"));

        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"user\",\"password\":\"Password12345\"}")
                        .header("X-Request-Id", "req-auth-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.accessToken").exists());

        mvc.perform(get("/api/v1/profile/members").header("X-Request-Id", "req-profile-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/notifications/me/unread-count")
                        .header("Authorization", "Bearer user-token")
                        .header("X-Request-Id", "req-notification-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/content/home").header("X-Request-Id", "req-content-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/server-status/overview").header("X-Request-Id", "req-status-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/resources").header("X-Request-Id", "req-resource-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/admin/overview")
                        .header("Authorization", "Bearer helper-token")
                        .header("X-Request-Id", "req-admin-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        assertThat(client.calls()).doesNotContain(
                "AUTH", "PROFILE", "NOTIFICATION", "CONTENT", "SERVER_STATUS", "RESOURCE", "ADMIN");
    }

    @Test
    void servesAdmissionCoreRoutesInProcessBeforeGatewayCatchAllProxy() throws Exception {
        mvc.perform(get("/api/v1/admission-core/health").header("X-Request-Id", "req-admission-core-self"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.service").value("admission-core"));

        mvc.perform(get("/api/v1/onboarding/me/progress").header("X-Request-Id", "req-onboarding-in-process"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(41000));

        mvc.perform(get("/api/v1/exams/me/sessions/current").header("X-Request-Id", "req-exam-in-process"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(41000));

        mvc.perform(get("/api/v1/whitelist/me/applications/current").header("X-Request-Id", "req-whitelist-in-process"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(41000));

        mvc.perform(get("/api/v1/attendance/leaderboard").header("X-Request-Id", "req-attendance-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        assertThat(client.calls()).doesNotContain("ONBOARDING", "EXAM", "WHITELIST", "ATTENDANCE");
    }

    @Test
    void servesEngagementCoreRoutesInProcessBeforeGatewayCatchAllProxy() throws Exception {
        mvc.perform(get("/api/v1/engagement-core/health").header("X-Request-Id", "req-engagement-core-self"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.service").value("engagement-core"));

        mvc.perform(get("/api/v1/community/boards").header("X-Request-Id", "req-community-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/activity/events").header("X-Request-Id", "req-activity-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/calendar/upcoming").header("X-Request-Id", "req-calendar-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/changelog/versions/latest").header("X-Request-Id", "req-changelog-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        assertThat(client.calls()).doesNotContain("COMMUNITY", "ACTIVITY", "CALENDAR", "CHANGELOG");
    }

    @Test
    void servesOpsCoreRoutesInProcessBeforeGatewayCatchAllProxy() throws Exception {
        mvc.perform(get("/api/v1/ops-core/health").header("X-Request-Id", "req-ops-core-self"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.service").value("ops-core"));

        mvc.perform(get("/api/v1/ops-control/overview")
                        .header("Authorization", "Bearer owner-token")
                        .header("X-Request-Id", "req-ops-control-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/cloudreve-sync/health").header("X-Request-Id", "req-cloudreve-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/backup-recovery/health").header("X-Request-Id", "req-backup-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/alerting/health").header("X-Request-Id", "req-alerting-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/plugin-integration/health").header("X-Request-Id", "req-plugin-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/cross-platform-notification/health").header("X-Request-Id", "req-cpn-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mvc.perform(get("/api/v1/ops-image-market/health").header("X-Request-Id", "req-image-market-in-process"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        assertThat(client.calls()).doesNotContain(
                "OPS_CONTROL", "CLOUDREVE_SYNC", "BACKUP_RECOVERY", "ALERTING",
                "PLUGIN_INTEGRATION", "CROSS_PLATFORM_NOTIFICATION", "OPS_IMAGE_MARKET");
    }

    @Test
    void stillServesGatewayCoreAndPortalCoreSelfApisThroughCandidateEntrypoint() throws Exception {
        mvc.perform(get("/api/v1/gateway/health").header("X-Request-Id", "req-gateway-self"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.service").value("api-gateway"));

        mvc.perform(get("/api/v1/business-core/health").header("X-Request-Id", "req-business-self"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.service").value("business-core"));

        mvc.perform(get("/api/v1/admission-core/health").header("X-Request-Id", "req-admission-self"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.service").value("admission-core"));

        mvc.perform(get("/api/v1/engagement-core/health").header("X-Request-Id", "req-engagement-self"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.service").value("engagement-core"));

        mvc.perform(get("/api/v1/ops-core/health").header("X-Request-Id", "req-ops-self"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.service").value("ops-core"));

        mvc.perform(get("/api/v1/portal-core/health").header("X-Request-Id", "req-portal-self"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.service").value("portal-core"));
    }

    @Test
    void gatewayUpstreamHealthRefreshRequiresStaffAnd404sUnknownUpstream() throws Exception {
        // 2026-12-12 补：这条端点此前零请求。无 token → 401/41000
        mvc.perform(post("/api/v1/gateway/admin/upstreams/no-such-upstream-20261212/health-refresh")
                        .header("X-Request-Id", "req-gateway-refresh-anon"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(41000));

        // staff 访问不存在的上游 → 404/43000（不是 500，也不是把空上游当成功）
        mvc.perform(post("/api/v1/gateway/admin/upstreams/no-such-upstream-20261212/health-refresh")
                        .header("Authorization", "Bearer helper-token")
                        .header("X-Request-Id", "req-gateway-refresh-helper"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(43000));
    }

    @TestConfiguration
    static class FailOnMountedProxyConfig {
        @Bean
        @Primary
        FailOnMountedProxyHttpClient failOnMountedProxyHttpClient() {
            return new FailOnMountedProxyHttpClient();
        }
    }

    static class FailOnMountedProxyHttpClient implements GatewayHttpClient {
        private final List<String> calls = new java.util.concurrent.CopyOnWriteArrayList<>();

        void reset() {
            calls.clear();
        }

        List<String> calls() {
            return List.copyOf(calls);
        }

        @Override
        public GatewayHttpResponse exchange(GatewayRoute route, GatewayHttpRequest request) {
            calls.add(route.serviceKey());
            if (List.of(
                    "AUTH", "PROFILE", "NOTIFICATION", "CONTENT", "SERVER_STATUS", "RESOURCE", "ADMIN",
                    "ONBOARDING", "EXAM", "WHITELIST", "ATTENDANCE",
                    "COMMUNITY", "ACTIVITY", "CALENDAR", "CHANGELOG",
                    "OPS_CONTROL", "CLOUDREVE_SYNC", "BACKUP_RECOVERY", "ALERTING",
                    "PLUGIN_INTEGRATION", "CROSS_PLATFORM_NOTIFICATION", "OPS_IMAGE_MARKET",
                    "GUIDE", "MATERIAL", "ONLINE_MAP"
            ).contains(route.serviceKey())) {
                throw new AssertionError(route.serviceKey() + " must be served in-process");
            }
            byte[] body = "{\"code\":0,\"message\":\"success\",\"data\":{\"service\":\"fallback\"}}".getBytes(StandardCharsets.UTF_8);
            return new GatewayHttpResponse(200, MediaType.APPLICATION_JSON_VALUE, body, new LinkedHashMap<>());
        }
    }
}
