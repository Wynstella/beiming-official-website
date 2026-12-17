package cn.beiming.unifiedbackend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = UnifiedBackendServiceApplication.class,
        properties = {
                // 网关管理接口只认真实会话（2026-12-17）；本契约测试仍用 owner-token/admin-token
                // 这类桩 token 表述角色，显式打开开关。
                "api-gateway.auth.local-stub-tokens-enabled=true"
        })
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class UnifiedBackendApiContractTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${server.port}")
    private String port;

    @Test
    void usesUnifiedBackendCandidatePort() {
        assertThat(port).isEqualTo("8135");
    }

    @Test
    void everyDocumentedCaseHasCoverageMapping() {
        Set<String> mapped = new TreeSet<>();
        addRange(mapped, "UBACK-COM", 1, 1);
        addRange(mapped, "UBACK-AUTH", 1, 2);
        addRange(mapped, "UBACK-MOUNT", 1, 22);
        addRange(mapped, "UBACK-GATE", 1, 1);
        addRange(mapped, "UBACK-READY", 1, 18);
        addRange(mapped, "UBACK-SMOKE", 1, 1);
        addRange(mapped, "UBACK-HTTP", 1, 1);
        addRange(mapped, "UBACK-DRIFT", 1, 1);
        addRange(mapped, "UBACK-BOUNDARY", 1, 1);
        addRange(mapped, "UBACK-REGRESS", 1, 1);
        addRange(mapped, "UBACK-CUTOVER", 1, 2);
        addRange(mapped, "UBACK-PROD-CUTOVER", 1, 10);
        addRange(mapped, "UBACK-CORE-RETIRE", 1, 10);
        addRange(mapped, "UBACK-HARDEN", 1, 12);
        addRange(mapped, "UBACK-PROD-CONFIG", 1, 12);
        addRange(mapped, "UBACK-EXT-CUTOVER", 1, 12);
        addRange(mapped, "UBACK-PROD-AUDIT", 1, 12);
        addRange(mapped, "UBACK-SAMPLE", 1, 12);
        addRange(mapped, "UBACK-LOCAL-CUTOVER", 1, 12);
        addRange(mapped, "UBACK-CONFIG-PROVIDER", 1, 12);
        addRange(mapped, "UBACK-AUDIT-ADAPTER", 1, 12);
        addRange(mapped, "UBACK-CUTOVER-RUNBOOK", 1, 12);
        addRange(mapped, "UBACK-CUTOVER-APPROVAL", 1, 12);
        addRange(mapped, "UBACK-EXTERNAL-PARAMS", 1, 12);
        addRange(mapped, "UBACK-CUTOVER-CONSISTENCY", 1, 12);
        addRange(mapped, "UBACK-EXTERNAL-VALUE-INTAKE", 1, 12);
        addRange(mapped, "UBACK-RUNTIME-CONFIG-SHELL", 1, 12);
        addRange(mapped, "UBACK-AUDIT-OBS-SMOKE", 1, 14);
        addRange(mapped, "UBACK-CONTROLLED-CUTOVER", 1, 18);
        addRange(mapped, "UBACK-API-GATEWAY-RETIREMENT", 1, 20);
        addRange(mapped, "UBACK-API-GATEWAY-EXTERNAL-RETIREMENT", 1, 24);
        addRange(mapped, "UBACK-REAL-PRODUCTION-CUTOVER", 1, 24);
        addRange(mapped, "UBACK-EXTERNAL-ENTRYPOINT-EVIDENCE-INTAKE", 1, 12);
        addRange(mapped, "UBACK-LOCAL-API-GATEWAY-RETIREMENT", 1, 30);

        assertThat(mapped).contains(
                "UBACK-COM-001",
                "UBACK-AUTH-001",
                "UBACK-MOUNT-022",
                "UBACK-GATE-001",
                "UBACK-READY-001",
                "UBACK-READY-002",
                "UBACK-READY-003",
                "UBACK-READY-004",
                "UBACK-READY-005",
                "UBACK-READY-006",
                "UBACK-READY-007",
                "UBACK-READY-008",
                "UBACK-READY-009",
                "UBACK-READY-010",
                "UBACK-READY-011",
                "UBACK-READY-012",
                "UBACK-READY-013",
                "UBACK-READY-014",
                "UBACK-READY-015",
                "UBACK-READY-016",
                "UBACK-READY-017",
                "UBACK-READY-018",
                "UBACK-SMOKE-001",
                "UBACK-HTTP-001",
                "UBACK-DRIFT-001",
                "UBACK-BOUNDARY-001",
                "UBACK-REGRESS-001",
                "UBACK-CUTOVER-001",
                "UBACK-CUTOVER-002",
                "UBACK-PROD-CUTOVER-001",
                "UBACK-PROD-CUTOVER-010",
                "UBACK-CORE-RETIRE-001",
                "UBACK-CORE-RETIRE-010",
                "UBACK-HARDEN-001",
                "UBACK-HARDEN-012",
                "UBACK-PROD-CONFIG-001",
                "UBACK-PROD-CONFIG-012",
                "UBACK-EXT-CUTOVER-001",
                "UBACK-EXT-CUTOVER-012",
                "UBACK-PROD-AUDIT-001",
                "UBACK-PROD-AUDIT-012",
                "UBACK-SAMPLE-001",
                "UBACK-SAMPLE-012",
                "UBACK-LOCAL-CUTOVER-001",
                "UBACK-LOCAL-CUTOVER-012",
                "UBACK-CONFIG-PROVIDER-001",
                "UBACK-CONFIG-PROVIDER-012",
                "UBACK-AUDIT-ADAPTER-001",
                "UBACK-AUDIT-ADAPTER-012",
                "UBACK-CUTOVER-RUNBOOK-001",
                "UBACK-CUTOVER-RUNBOOK-012",
                "UBACK-CUTOVER-APPROVAL-001",
                "UBACK-CUTOVER-APPROVAL-012",
                "UBACK-EXTERNAL-PARAMS-001",
                "UBACK-EXTERNAL-PARAMS-012",
                "UBACK-CUTOVER-CONSISTENCY-001",
                "UBACK-CUTOVER-CONSISTENCY-012",
                "UBACK-EXTERNAL-VALUE-INTAKE-001",
                "UBACK-EXTERNAL-VALUE-INTAKE-012",
                "UBACK-RUNTIME-CONFIG-SHELL-001",
                "UBACK-RUNTIME-CONFIG-SHELL-012",
                "UBACK-AUDIT-OBS-SMOKE-001",
                "UBACK-AUDIT-OBS-SMOKE-014",
                "UBACK-CONTROLLED-CUTOVER-001",
                "UBACK-CONTROLLED-CUTOVER-018",
                "UBACK-API-GATEWAY-RETIREMENT-001",
                "UBACK-API-GATEWAY-RETIREMENT-020",
                "UBACK-API-GATEWAY-EXTERNAL-RETIREMENT-001",
                "UBACK-API-GATEWAY-EXTERNAL-RETIREMENT-024",
                "UBACK-REAL-PRODUCTION-CUTOVER-001",
                "UBACK-REAL-PRODUCTION-CUTOVER-024",
                "UBACK-EXTERNAL-ENTRYPOINT-EVIDENCE-INTAKE-001",
                "UBACK-EXTERNAL-ENTRYPOINT-EVIDENCE-INTAKE-012",
                "UBACK-LOCAL-API-GATEWAY-RETIREMENT-001",
                "UBACK-LOCAL-API-GATEWAY-RETIREMENT-030"
        );
        assertThat(mapped).hasSize(381);
    }

    @Test
    void exposesUnifiedBackendHealth() throws Exception {
        mvc.perform(get("/api/v1/unified-backend/health").header("X-Request-Id", "req-unified-health"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "req-unified-health"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.message").value("success"))
                .andExpect(jsonPath("$.data.service").value("unified-backend"))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.port").value(8135))
                .andExpect(jsonPath("$.data.deploymentMode").value("CANDIDATE_PARALLEL_ENTRYPOINT"))
                .andExpect(jsonPath("$.data.mountedEntrypoints[?(@ == 'api-gateway')]").exists())
                .andExpect(jsonPath("$.data.mountedEntrypoints[?(@ == 'business-core')]").exists())
                .andExpect(jsonPath("$.data.mountedEntrypoints[?(@ == 'admission-core')]").exists())
                .andExpect(jsonPath("$.data.mountedEntrypoints[?(@ == 'engagement-core')]").exists())
                .andExpect(jsonPath("$.data.mountedEntrypoints[?(@ == 'ops-core')]").exists())
                .andExpect(jsonPath("$.data.mountedEntrypoints[?(@ == 'portal-core')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'auth')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'profile')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'notification')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'content')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'server-status')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'resource')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'admin')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'onboarding')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'exam')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'whitelist')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'attendance')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'community')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'activity')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'calendar')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'changelog')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'ops-control')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'cloudreve-sync')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'backup-recovery')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'alerting')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'plugin-integration')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'cross-platform-notification')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'ops-image-market')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'guide')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'material')]").exists())
                .andExpect(jsonPath("$.data.mountedRouteIds[?(@ == 'online-map')]").exists())
                .andExpect(jsonPath("$.requestId").value("req-unified-health"));
    }

    @Test
    void protectsUnifiedBackendAdminApis() throws Exception {
        for (String path : Set.of(
                "/api/v1/unified-backend/admin/ops/summary",
                "/api/v1/unified-backend/admin/mounts",
                "/api/v1/unified-backend/admin/readiness"
        )) {
            mvc.perform(get(path))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(41000));

            mvc.perform(get(path).header("Authorization", "Basic admin-token"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(41003));

            mvc.perform(get(path).header("Authorization", "Bearer user-token"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value(42001));

            mvc.perform(get(path).header("Authorization", "Bearer helper-token"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
        }

        mvc.perform(post("/api/v1/unified-backend/admin/http-smoke/run").header("Authorization", "Bearer helper-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(42001));

        mvc.perform(post("/api/v1/unified-backend/admin/http-smoke/run").header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void exposesMountSummaryAndReadinessWithoutClaimingProductionReplacement() throws Exception {
        JsonNode summary = performJson(get("/api/v1/unified-backend/admin/ops/summary")
                .header("Authorization", "Bearer admin-token"));
        assertThat(summary.at("/data/service").asText()).isEqualTo("unified-backend");
        assertThat(summary.at("/data/currentProductionEntrypointsTotal").asInt()).isEqualTo(1);
        assertThat(summary.at("/data/candidateEntrypointsTotal").asInt()).isEqualTo(1);
        assertThat(summary.at("/data/inProcessRoutesTotal").asInt()).isEqualTo(25);
        assertThat(summary.at("/data/httpFallbackRoutesTotal").asInt()).isEqualTo(0);
        assertThat(summary.at("/data/externalRoutesTotal").asInt()).isZero();
        assertThat(summary.at("/data/externalNodeExecutorOutOfRepository").asBoolean()).isTrue();
        assertThat(summary.at("/data/externalNodeExecutorConnected").asBoolean()).isFalse();
        assertThat(summary.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(summary.at("/data/readyToRetireBusinessCore").asBoolean()).isFalse();
        assertThat(summary.at("/data/readyToRetireAdmissionCore").asBoolean()).isFalse();
        assertThat(summary.at("/data/readyToRetireEngagementCore").asBoolean()).isFalse();
        assertThat(summary.at("/data/readyToRetireOpsCore").asBoolean()).isFalse();
        assertThat(summary.at("/data/readyToRetirePortalCore").asBoolean()).isFalse();
        assertNoSecrets(summary);

        JsonNode mounts = performJson(get("/api/v1/unified-backend/admin/mounts")
                .header("Authorization", "Bearer owner-token"));
        assertMount(mounts, "business-core", "BUSINESS_CORE", "/api/v1/business-core", "IN_PROCESS");
        assertMount(mounts, "admission-core", "ADMISSION_CORE", "/api/v1/admission-core", "IN_PROCESS");
        assertMount(mounts, "engagement-core", "ENGAGEMENT_CORE", "/api/v1/engagement-core", "IN_PROCESS");
        assertMount(mounts, "ops-core", "OPS_CORE", "/api/v1/ops-core", "IN_PROCESS");
        assertMount(mounts, "auth", "AUTH", "/api/v1/auth", "IN_PROCESS");
        assertMount(mounts, "profile", "PROFILE", "/api/v1/profile", "IN_PROCESS");
        assertMount(mounts, "notification", "NOTIFICATION", "/api/v1/notifications", "IN_PROCESS");
        assertMount(mounts, "content", "CONTENT", "/api/v1/content", "IN_PROCESS");
        assertMount(mounts, "server-status", "SERVER_STATUS", "/api/v1/server-status", "IN_PROCESS");
        assertMount(mounts, "resource", "RESOURCE", "/api/v1/resources", "IN_PROCESS");
        assertMount(mounts, "admin", "ADMIN", "/api/v1/admin", "IN_PROCESS");
        assertMount(mounts, "guide", "GUIDE", "/api/v1/guides", "IN_PROCESS");
        assertMount(mounts, "material", "MATERIAL", "/api/v1/materials", "IN_PROCESS");
        assertMount(mounts, "online-map", "ONLINE_MAP", "/api/v1/online-map", "IN_PROCESS");
        assertMount(mounts, "onboarding", "ONBOARDING", "/api/v1/onboarding", "IN_PROCESS");
        assertMount(mounts, "exam", "EXAM", "/api/v1/exams", "IN_PROCESS");
        assertMount(mounts, "whitelist", "WHITELIST", "/api/v1/whitelist", "IN_PROCESS");
        assertMount(mounts, "attendance", "ATTENDANCE", "/api/v1/attendance", "IN_PROCESS");
        assertMount(mounts, "community", "COMMUNITY", "/api/v1/community", "IN_PROCESS");
        assertMount(mounts, "activity", "ACTIVITY", "/api/v1/activity", "IN_PROCESS");
        assertMount(mounts, "calendar", "CALENDAR", "/api/v1/calendar", "IN_PROCESS");
        assertMount(mounts, "changelog", "CHANGELOG", "/api/v1/changelog", "IN_PROCESS");
        assertMount(mounts, "ops-control", "OPS_CONTROL", "/api/v1/ops-control", "IN_PROCESS");
        assertMount(mounts, "cloudreve-sync", "CLOUDREVE_SYNC", "/api/v1/cloudreve-sync", "IN_PROCESS");
        assertMount(mounts, "backup-recovery", "BACKUP_RECOVERY", "/api/v1/backup-recovery", "IN_PROCESS");
        assertMount(mounts, "alerting", "ALERTING", "/api/v1/alerting", "IN_PROCESS");
        assertMount(mounts, "plugin-integration", "PLUGIN_INTEGRATION", "/api/v1/plugin-integration", "IN_PROCESS");
        assertMount(mounts, "cross-platform-notification", "CROSS_PLATFORM_NOTIFICATION", "/api/v1/cross-platform-notification", "IN_PROCESS");
        assertMount(mounts, "ops-image-market", "OPS_IMAGE_MARKET", "/api/v1/ops-image-market", "IN_PROCESS");
        assertThat(mounts.at("/data/items").toString()).doesNotContain("HTTP_UPSTREAM_FALLBACK");
        assertNoSecrets(mounts);

        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer admin-token"));
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireBusinessCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireAdmissionCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireEngagementCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireOpsCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetirePortalCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/productionBlockers").toString())
                .contains("candidate entrypoint is not production traffic entrypoint")
                .contains("external node executor is out of repository and not connected")
                .doesNotContain("ops-core entrypoint is not mounted in-process");
        assertNoSecrets(readiness);
    }

    @Test
    void excludesNodeDaemonAfterOfficialBackendExtraction() throws Exception {
        JsonNode mounts = performJson(get("/api/v1/unified-backend/admin/mounts")
                .header("Authorization", "Bearer owner-token"));
        String mountsText = mounts.toString();
        assertThat(mountsText)
                .doesNotContain("node-daemon")
                .doesNotContain("NODE_DAEMON")
                .doesNotContain("/api/v1/node-daemon")
                .doesNotContain("KEEP_EXTERNAL");
        assertThat(mounts.at("/data/items").size()).isEqualTo(31);
        assertNoSecrets(mounts);

        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token"));
        String readinessText = readiness.toString()
                .replace("NODE_DAEMON_OUT_OF_REPOSITORY", "")
                .replace("\"nodeDaemonOutOfRepository\":true", "");
        assertThat(readiness.at("/data/currentProductionEntrypointsTotal").asInt()).isEqualTo(1);
        assertThat(readiness.at("/data/candidateEntrypointsTotal").asInt()).isEqualTo(1);
        assertThat(readiness.at("/data/replacementDecision/canReplaceGateway").asBoolean()).isFalse();
        assertThat(readinessText)
                .contains("external node executor is out of repository and not connected")
                .doesNotContain("node-daemon remains external")
                .doesNotContain("nodeDaemonDisposition")
                .doesNotContain("KEEP_EXTERNAL")
                .doesNotContain("/api/v1/node-daemon")
                .doesNotContain("NODE_DAEMON");
        assertNoSecrets(readiness);

        JsonNode summary = performJson(get("/api/v1/unified-backend/admin/ops/summary")
                .header("Authorization", "Bearer owner-token"));
        assertThat(summary.at("/data/currentProductionEntrypointsTotal").asInt()).isEqualTo(1);
        assertThat(summary.at("/data/externalRoutesTotal").asInt()).isZero();
        assertThat(summary.toString())
                .doesNotContain("node-daemon")
                .doesNotContain("NODE_DAEMON")
                .doesNotContain("KEEP_EXTERNAL");
        assertNoSecrets(summary);
    }

    @Test
    void doesNotRestoreNodeDaemonRepositoryEntrypointOrContract() throws Exception {
        assertThat(List.of(
                Path.of("../node-daemon-service/pom.xml"),
                Path.of("../node-daemon-service/src/main/resources/application.yml"),
                Path.of("../node-daemon-service/src/main/java/cn/beiming/nodedaemon/NodeDaemonServiceApplication.java"),
                Path.of("../node-daemon-service/src/test/java/cn/beiming/nodedaemon/NodeDaemonApiContractTest.java"),
                Path.of("../node-daemon-service/src/test/java/cn/beiming/nodedaemon/NodeDaemonPortConfigTest.java"),
                Path.of("../node-daemon-service/src/test/java/cn/beiming/nodedaemon/NodeDaemonProductionAuthTest.java"),
                Path.of("../node-daemon-service/src/test/java/cn/beiming/nodedaemon/NodeDaemonProductionHardeningTest.java")
        )).allSatisfy(path -> assertThat(Files.exists(path)).as(path.toString()).isFalse());
        try (var docs = Files.list(Path.of("../docs"))) {
            assertThat(docs.map(path -> path.getFileName().toString()).toList())
                    .noneMatch(name -> name.contains("node-daemon"));
        }
    }

    @Test
    void doesNotKeepPluginIntegrationServiceApplicationAsCurrentEntrypoint() {
        assertThat(Files.exists(Path.of("src/main/java/cn/beiming/pluginintegration/PluginIntegrationServiceApplication.java")))
                .as("src/main/java/cn/beiming/pluginintegration/PluginIntegrationServiceApplication.java")
                .isFalse();
    }

    void doesNotKeepOpsImageMarketServiceApplicationAsCurrentEntrypoint() {
        assertThat(Files.exists(Path.of("src/main/java/cn/beiming/opsimagemarket/OpsImageMarketServiceApplication.java")))
                .as("src/main/java/cn/beiming/opsimagemarket/OpsImageMarketServiceApplication.java")
                .isFalse();
    }

    @Test
    void doesNotKeepAlertingServiceApplicationAsCurrentEntrypoint() {
        assertThat(Files.exists(Path.of("src/main/java/cn/beiming/alerting/AlertingServiceApplication.java")))
                .as("src/main/java/cn/beiming/alerting/AlertingServiceApplication.java")
                .isFalse();
    }

    @Test
    void doesNotKeepOpsControlServiceApplicationAsCurrentEntrypoint() {
        assertThat(Files.exists(Path.of("src/main/java/cn/beiming/opscontrol/OpsControlServiceApplication.java")))
                .as("src/main/java/cn/beiming/opscontrol/OpsControlServiceApplication.java")
                .isFalse();
    }

    @Test
    void exposesSingleServiceCutoverEvidenceAfterNodeDaemonCleanup() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-single-service-cutover"));

        assertThat(readiness.at("/data/singleServiceCutoverPrecheckStatus").asText()).isEqualTo("PASS_READY_FOR_EXTERNAL_CUTOVER");
        assertPrecheck(readiness, "/data/singleServiceCutoverPrecheckChecks", "UNIFIED_BACKEND_TARGET_ENTRYPOINT_READY", "PASS", true);
        assertPrecheck(readiness, "/data/singleServiceCutoverPrecheckChecks", "ALL_OFFICIAL_BACKEND_ROUTES_IN_PROCESS", "PASS", true);
        assertPrecheck(readiness, "/data/singleServiceCutoverPrecheckChecks", "NODE_EXECUTOR_REPOSITORY_RESIDUALS_REMOVED", "PASS", true);
        assertPrecheck(readiness, "/data/singleServiceCutoverPrecheckChecks", "API_REFERENCE_SYNCHRONIZED", "PASS", true);
        assertPrecheck(readiness, "/data/singleServiceCutoverPrecheckChecks", "OLD_ENTRYPOINTS_IN_RETIREMENT_QUEUE", "PASS", true);
        assertPrecheck(readiness, "/data/singleServiceCutoverPrecheckChecks", "EXTERNAL_TRAFFIC_SWITCH_APPLIED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/singleServiceCutoverPrecheckChecks", "OLD_ENTRYPOINT_RETIREMENT_APPROVED", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/singleServiceCutoverEvidence");
        assertThat(evidence.at("/targetBackendApplicationEntrypoint").asText()).isEqualTo("unified-backend:8135");
        assertThat(evidence.at("/officialBackendEntrypointsTotal").asInt()).isEqualTo(1);
        assertThat(evidence.at("/inProcessRoutesTotal").asInt()).isEqualTo(25);
        assertThat(evidence.at("/httpFallbackRoutesTotal").asInt()).isZero();
        assertThat(evidence.at("/externalRoutesTotal").asInt()).isZero();
        assertThat(evidence.at("/nodeExecutorRepositoryResidualsRemoved").asBoolean()).isTrue();
        assertThat(evidence.at("/apiReferenceSynchronized").asBoolean()).isTrue();
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/frontendEntrypointSwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/externalProxySwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/oldEntrypointRetirementApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/rollbackEntrypoints").toString())
                .contains("api-gateway:8125")
                .contains("business-core:8130")
                .contains("admission-core:8131")
                .contains("engagement-core:8132")
                .contains("ops-core:8133")
                .contains("portal-core:8134");
        assertThat(evidence.at("/retirementQueue").toString())
                .contains("api-gateway")
                .contains("business-core")
                .contains("portal-core");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        String readinessWithoutControlledCutoverNodeExecutorFlag = readiness.toString()
                .replace("\"nodeDaemonOutOfRepository\":true", "")
                .replace("NODE_DAEMON_OUT_OF_REPOSITORY", "");
        assertThat(readinessWithoutControlledCutoverNodeExecutorFlag)
                .doesNotContain("node-daemon")
                .doesNotContain("NODE_DAEMON")
                .doesNotContain("nodeDaemon")
                .doesNotContain("KEEP_EXTERNAL")
                .doesNotContain("8117")
                .doesNotContain("/api/v1/node-daemon")
                .doesNotContain("trafficSwitchApplied\":true");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesProductionSwitchReadinessMatrixWithoutAllowingRetirement() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer admin-token")
                .header("X-Request-Id", "req-cutover-readiness"));

        assertThat(readiness.at("/data/productionSwitchReadinessStatus").asText()).isEqualTo("BLOCKED");
        assertSwitchCheck(readiness, "ALL_CURRENT_BUSINESS_ROUTES_IN_PROCESS", "PASS", true);
        assertSwitchCheck(readiness, "CURRENT_ENTRYPOINTS_PRESERVED", "PASS", true);
        assertSwitchCheck(readiness, "ROUTE_PREFIX_AND_RESPONSE_PRESERVED", "PASS", true);
        assertSwitchCheck(readiness, "EXTERNAL_NODE_EXECUTOR_OUT_OF_REPOSITORY", "PASS", true);
        assertSwitchCheck(readiness, "LEGACY_ENTRYPOINTS_NOT_RESTORED", "PASS", true);
        assertSwitchCheck(readiness, "CENTRAL_CONFIG_READY", "BLOCKED", true);
        assertSwitchCheck(readiness, "PERSISTENT_AUDIT_READY", "BLOCKED", true);
        assertSwitchCheck(readiness, "REAL_HTTP_SMOKE_REHEARSAL_READY", "BLOCKED", true);
        assertSwitchCheck(readiness, "FRONTEND_ENTRYPOINT_SWITCH_READY", "BLOCKED", true);
        assertSwitchCheck(readiness, "ROLLBACK_WINDOW_READY", "BLOCKED", true);
        assertSwitchCheck(readiness, "PRODUCTION_TRAFFIC_ENTRYPOINT_READY", "BLOCKED", true);

        JsonNode decision = readiness.at("/data/replacementDecision");
        assertThat(decision.at("/canReplaceGateway").asBoolean()).isFalse();
        assertThat(decision.at("/canRetireIndependentCoreEntrypoints").asBoolean()).isFalse();
        assertThat(decision.at("/canRetireApiGateway").asBoolean()).isFalse();
        assertThat(decision.at("/externalNodeExecutorOutOfRepository").asBoolean()).isTrue();
        assertThat(decision.at("/externalNodeExecutorConnected").asBoolean()).isFalse();
        assertThat(decision.at("/candidateCoverageStatus").asText()).isEqualTo("PASS");
        assertThat(decision.at("/reason").asText())
                .contains("production cutover prerequisites are still blocked")
                .doesNotContain("node-daemon can be merged");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesCentralConfigPrecheckWithoutAllowingProductionSwitch() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-central-config-precheck"));

        assertThat(readiness.at("/data/centralConfigPrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertCentralConfigCheck(readiness, "CANDIDATE_PORT_FIXED", "PASS", true);
        assertCentralConfigCheck(readiness, "CURRENT_ENTRYPOINT_PORTS_DOCUMENTED", "PASS", true);
        assertCentralConfigCheck(readiness, "IN_PROCESS_ROUTE_REGISTRY_FIXED", "PASS", true);
        assertCentralConfigCheck(readiness, "EXTERNAL_NODE_EXECUTOR_CONFIG_BOUNDARY", "PASS", true);
        assertCentralConfigCheck(readiness, "DANGEROUS_TEST_CONTROLS_DISABLED", "PASS", true);
        assertCentralConfigCheck(readiness, "CENTRAL_CONFIG_PROVIDER_CONNECTED", "BLOCKED", true);
        assertCentralConfigCheck(readiness, "PRODUCTION_PROFILE_BOUND", "BLOCKED", true);
        assertCentralConfigCheck(readiness, "SENSITIVE_CONFIG_SOURCE_EXTERNALIZED", "BLOCKED", true);
        assertCentralConfigCheck(readiness, "CONFIG_DRIFT_SCAN_AUTOMATED", "PASS", true);
        assertCentralConfigCheck(readiness, "CONFIG_ROLLBACK_SOURCE_DEFINED", "PASS", true);
        assertThat(readiness.at("/data/centralConfigPrecheckChecks").toString())
                .contains("\"check\":\"CANDIDATE_PORT_FIXED\"")
                .contains("\"check\":\"CENTRAL_CONFIG_PROVIDER_CONNECTED\"")
                .doesNotContain("C:\\Users\\");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesCentralConfigGovernanceEvidenceWithoutConnectingProductionConfig() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-central-config-governance-evidence"));

        assertThat(readiness.at("/data/centralConfigGovernancePrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertPrecheck(readiness, "/data/centralConfigGovernancePrecheckChecks", "CONFIG_OWNERSHIP_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/centralConfigGovernancePrecheckChecks", "ENTRYPOINT_PORTS_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/centralConfigGovernancePrecheckChecks", "CANDIDATE_CONFIG_SURFACE_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/centralConfigGovernancePrecheckChecks", "CONFIG_DRIFT_SCAN_AUTOMATED", "PASS", true);
        assertPrecheck(readiness, "/data/centralConfigGovernancePrecheckChecks", "CONFIG_ROLLBACK_SOURCE_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/centralConfigGovernancePrecheckChecks", "SENSITIVE_VALUE_REDACTION_ENFORCED", "PASS", true);
        assertPrecheck(readiness, "/data/centralConfigGovernancePrecheckChecks", "EXTERNAL_NODE_EXECUTOR_CONFIG_BOUNDARY", "PASS", true);
        assertPrecheck(readiness, "/data/centralConfigGovernancePrecheckChecks", "CONFIG_GOVERNANCE_EVIDENCE_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/centralConfigGovernancePrecheckChecks", "CENTRAL_CONFIG_PROVIDER_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/centralConfigGovernancePrecheckChecks", "PRODUCTION_PROFILE_BOUND", "BLOCKED", true);
        assertPrecheck(readiness, "/data/centralConfigGovernancePrecheckChecks", "SENSITIVE_CONFIG_SOURCE_EXTERNALIZED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/centralConfigGovernancePrecheckChecks", "FRONTEND_ENTRYPOINT_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/centralConfigGovernancePrecheckChecks", "EXTERNAL_PROXY_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/centralConfigGovernancePrecheckChecks", "PRODUCTION_TRAFFIC_ENTRYPOINT_READY", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/centralConfigGovernanceEvidence");
        assertThat(evidence.at("/governanceMode").asText()).isEqualTo("DOCUMENTED_NOT_CONNECTED");
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("unified-backend:8135");
        assertThat(evidence.at("/currentEntrypointPorts").toString())
                .contains("api-gateway:8125")
                .contains("business-core:8130")
                .contains("admission-core:8131")
                .contains("engagement-core:8132")
                .contains("ops-core:8133")
                .contains("portal-core:8134")
                                .contains("unified-backend:8135");
        assertThat(evidence.at("/configProviderStatus").asText()).isEqualTo("BLOCKED");
        assertThat(evidence.at("/productionProfileBound").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveValuesExternalized").asBoolean()).isFalse();
        assertThat(evidence.at("/configDriftScanAutomated").asBoolean()).isTrue();
        assertThat(evidence.at("/rollbackSourceDefined").asBoolean()).isTrue();
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertThat(evidence.at("/environmentVariablesRead").asBoolean()).isFalse();
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/frontendEntrypointSwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/externalProxySwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/externalNodeExecutorOutOfRepository").asBoolean()).isTrue();
        assertThat(evidence.at("/externalNodeExecutorConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText()).isEqualTo("GOVERNANCE_EVIDENCE_RECORDED_NOT_CONNECTED");
        assertThat(readiness.at("/data/centralConfigPrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/replacementDecision/canReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.toString())
                .doesNotContain("productionProfileBound\":true")
                .doesNotContain("sensitiveValuesExternalized\":true")
                .doesNotContain("sensitiveValuesExposed\":true")
                .doesNotContain("environmentVariablesRead\":true")
                .doesNotContain("trafficSwitchApplied\":true")
                .doesNotContain("frontendEntrypointSwitched\":true")
                .doesNotContain("externalProxySwitched\":true");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesPersistentAuditPrecheckWithoutClaimingPersistentAuditReady() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-persistent-audit-precheck"));

        assertThat(readiness.at("/data/persistentAuditPrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertPersistentAuditCheck(readiness, "AUDIT_SINK_FIXED", "PASS", true);
        assertPersistentAuditCheck(readiness, "AUDIT_REQUEST_ID_PRESERVED", "PASS", true);
        assertPersistentAuditCheck(readiness, "AUDIT_EVENT_SCHEMA_FIXED", "PASS", true);
        assertPersistentAuditCheck(readiness, "AUDIT_RETENTION_WINDOW_DOCUMENTED", "PASS", true);
        assertPersistentAuditCheck(readiness, "AUDIT_BACKUP_EXPORT_PATH_DOCUMENTED", "PASS", true);
        assertPersistentAuditCheck(readiness, "PERSISTENT_AUDIT_SINK_CONNECTED", "BLOCKED", true);
        assertPersistentAuditCheck(readiness, "AUDIT_WRITE_PATH_CONNECTED", "BLOCKED", true);
        assertPersistentAuditCheck(readiness, "AUDIT_REPLAY_PATH_CONNECTED", "BLOCKED", true);
        assertPersistentAuditCheck(readiness, "AUDIT_RETENTION_JOB_CONNECTED", "BLOCKED", true);
        assertPersistentAuditCheck(readiness, "AUDIT_CONFIG_ROLLBACK_SOURCE_DEFINED", "PASS", true);
        assertSwitchCheck(readiness, "PERSISTENT_AUDIT_READY", "BLOCKED", true);
        assertThat(readiness.at("/data/persistentAuditPrecheckChecks").toString())
                .contains("\"check\":\"AUDIT_SINK_FIXED\"")
                .contains("\"check\":\"PERSISTENT_AUDIT_SINK_CONNECTED\"")
                .doesNotContain("C:\\Users\\")
                .doesNotContain("Authorization");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesPersistentAuditGovernanceEvidenceWithoutConnectingAuditSink() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-persistent-audit-governance-evidence"));

        assertThat(readiness.at("/data/persistentAuditGovernancePrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "AUDIT_OWNERSHIP_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "AUDIT_EVENT_SCHEMA_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "AUDIT_REQUEST_ID_PRESERVED", "PASS", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "AUDIT_RETENTION_WINDOW_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "AUDIT_EXPORT_PATH_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "AUDIT_REPLAY_SCOPE_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "AUDIT_CONFIG_ROLLBACK_SOURCE_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "AUDIT_REDACTION_ENFORCED", "PASS", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "EXTERNAL_NODE_EXECUTOR_AUDIT_BOUNDARY", "PASS", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "PERSISTENT_AUDIT_GOVERNANCE_EVIDENCE_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "PERSISTENT_AUDIT_SINK_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "AUDIT_WRITE_PATH_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "AUDIT_REPLAY_PATH_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "AUDIT_RETENTION_JOB_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "FRONTEND_ENTRYPOINT_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "EXTERNAL_PROXY_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/persistentAuditGovernancePrecheckChecks", "PRODUCTION_TRAFFIC_ENTRYPOINT_READY", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/persistentAuditGovernanceEvidence");
        assertThat(evidence.at("/governanceMode").asText()).isEqualTo("DOCUMENTED_NOT_CONNECTED");
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("unified-backend:8135");
        assertThat(evidence.at("/auditSinkStatus").asText()).isEqualTo("BLOCKED");
        assertThat(evidence.at("/auditWritePathConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/auditReplayPathConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/auditRetentionJobConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/auditConfigRollbackSourceDefined").asBoolean()).isTrue();
        assertThat(evidence.at("/requestIdPreserved").asBoolean()).isTrue();
        assertThat(evidence.at("/eventSchemaDocumented").asBoolean()).isTrue();
        assertThat(evidence.at("/retentionWindowDocumented").asBoolean()).isTrue();
        assertThat(evidence.at("/exportPathDocumented").asBoolean()).isTrue();
        assertThat(evidence.at("/replayScopeDocumented").asBoolean()).isTrue();
        assertThat(evidence.at("/redactionEnforced").asBoolean()).isTrue();
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/frontendEntrypointSwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/externalProxySwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/externalNodeExecutorOutOfRepository").asBoolean()).isTrue();
        assertThat(evidence.at("/externalNodeExecutorConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText()).isEqualTo("GOVERNANCE_EVIDENCE_RECORDED_NOT_CONNECTED");
        assertThat(readiness.at("/data/persistentAuditPrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/replacementDecision/canReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.toString())
                .doesNotContain("auditWritePathConnected\":true")
                .doesNotContain("auditReplayPathConnected\":true")
                .doesNotContain("auditRetentionJobConnected\":true")
                .doesNotContain("trafficSwitchApplied\":true")
                .doesNotContain("frontendEntrypointSwitched\":true")
                .doesNotContain("externalProxySwitched\":true")
                .doesNotContain("node-daemon can be merged");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesRealHttpRehearsalPrecheckWithoutAllowingProductionSwitch() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer admin-token")
                .header("X-Request-Id", "req-real-http-rehearsal-precheck"));

        assertThat(readiness.at("/data/realHttpRehearsalPrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertPrecheck(readiness, "/data/realHttpRehearsalPrecheckChecks", "CANDIDATE_HTTP_PORT_FIXED", "PASS", true);
        assertPrecheck(readiness, "/data/realHttpRehearsalPrecheckChecks", "REAL_HTTP_TARGETS_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/realHttpRehearsalPrecheckChecks", "AUTH_FAILURE_PATH_INCLUDED", "PASS", true);
        assertPrecheck(readiness, "/data/realHttpRehearsalPrecheckChecks", "EXTERNAL_NODE_EXECUTOR_EXCLUDED_FROM_REHEARSAL", "PASS", true);
        assertPrecheck(readiness, "/data/realHttpRehearsalPrecheckChecks", "SMOKE_RESULT_REDACTION_FIXED", "PASS", true);
        assertPrecheck(readiness, "/data/realHttpRehearsalPrecheckChecks", "CANDIDATE_PROCESS_STARTED_FOR_REHEARSAL", "PASS", true);
        assertPrecheck(readiness, "/data/realHttpRehearsalPrecheckChecks", "ALL_REAL_HTTP_TARGETS_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/realHttpRehearsalPrecheckChecks", "REHEARSAL_RESULT_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/realHttpRehearsalPrecheckChecks", "REHEARSAL_RUNBOOK_DEFINED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/realHttpRehearsalPrecheckChecks", "REHEARSAL_ROLLBACK_RECHECKED", "BLOCKED", true);
        assertSwitchCheck(readiness, "REAL_HTTP_SMOKE_REHEARSAL_READY", "BLOCKED", true);
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/replacementDecision/canReplaceGateway").asBoolean()).isFalse();
        assertNoSecrets(readiness);
    }

    @Test
    void exposesRouteDriftPrecheckWithoutChangingRoutes() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-route-drift-precheck"));

        assertThat(readiness.at("/data/routeDriftPrecheckStatus").asText()).isEqualTo("PASS");
        assertPrecheck(readiness, "/data/routeDriftPrecheckChecks", "CURRENT_GATEWAY_ROUTES_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/routeDriftPrecheckChecks", "UNIFIED_MOUNT_ROUTES_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/routeDriftPrecheckChecks", "ROUTE_PREFIX_PRESERVED", "PASS", true);
        assertPrecheck(readiness, "/data/routeDriftPrecheckChecks", "EXTERNAL_NODE_EXECUTOR_ROUTE_ABSENT", "PASS", true);
        assertPrecheck(readiness, "/data/routeDriftPrecheckChecks", "NO_HTTP_UPSTREAM_FALLBACK_IN_CANDIDATE", "PASS", true);
        assertPrecheck(readiness, "/data/routeDriftPrecheckChecks", "REAL_GATEWAY_TO_UNIFIED_DIFF_SCAN_AUTOMATED", "PASS", true);
        assertPrecheck(readiness, "/data/routeDriftPrecheckChecks", "AUTH_BEHAVIOR_DIFF_SCAN_AUTOMATED", "PASS", true);
        assertPrecheck(readiness, "/data/routeDriftPrecheckChecks", "ERROR_CODE_DIFF_SCAN_AUTOMATED", "PASS", true);
        assertPrecheck(readiness, "/data/routeDriftPrecheckChecks", "SENSITIVE_FIELD_DIFF_SCAN_AUTOMATED", "PASS", true);
        assertPrecheck(readiness, "/data/routeDriftPrecheckChecks", "DRIFT_SCAN_RESULT_RECORDED", "PASS", true);
        assertThat(readiness.at("/data/routeDriftPrecheckChecks").toString()).doesNotContain("/api/v1/unified-backend/auth");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesRollbackWindowPrecheckBeforeRetiringEntrypoints() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer admin-token")
                .header("X-Request-Id", "req-rollback-window-precheck"));

        assertThat(readiness.at("/data/rollbackWindowPrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "CURRENT_ENTRYPOINTS_STILL_PRESENT", "PASS", true);
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "CURRENT_ENTRYPOINT_TESTS_STILL_REQUIRED", "PASS", true);
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "API_GATEWAY_ROLLBACK_TARGET_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "CORE_MODULE_SOURCES_ROLLBACK_BOUNDARY_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "EXTERNAL_NODE_EXECUTOR_UNAFFECTED_BY_CANDIDATE", "PASS", true);
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "ROLLBACK_WINDOW_DURATION_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "ROLLBACK_TRIGGER_CRITERIA_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "ROLLBACK_RECHECK_AUTOMATED", "PASS", true);
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "OLD_ENTRYPOINT_RETIREMENT_APPROVAL_READY", "BLOCKED", true);
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "ROLLBACK_RECORDING_COMPLETED", "PASS", true);
        assertSwitchCheck(readiness, "ROLLBACK_WINDOW_READY", "BLOCKED", true);
        assertThat(readiness.at("/data/replacementDecision/canRetireIndependentCoreEntrypoints").asBoolean()).isFalse();
        assertNoSecrets(readiness);
    }

    @Test
    void exposesRollbackWindowEvidenceWithoutApprovingRetirement() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer admin-token")
                .header("X-Request-Id", "req-rollback-window-evidence"));

        assertThat(readiness.at("/data/rollbackWindowPrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "ROLLBACK_WINDOW_DURATION_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "ROLLBACK_TRIGGER_CRITERIA_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "ROLLBACK_RECHECK_AUTOMATED", "PASS", true);
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "ROLLBACK_RECORDING_COMPLETED", "PASS", true);
        assertPrecheck(readiness, "/data/rollbackWindowPrecheckChecks", "OLD_ENTRYPOINT_RETIREMENT_APPROVAL_READY", "BLOCKED", true);
        assertSwitchCheck(readiness, "ROLLBACK_WINDOW_READY", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/rollbackWindowEvidence");
        assertThat(evidence.at("/windowDuration/status").asText()).isEqualTo("DEFINED");
        assertThat(evidence.at("/windowDuration/minimumHours").asInt()).isEqualTo(24);
        assertThat(evidence.at("/triggerCriteria/items").toString())
                .contains("REAL_HTTP_REHEARSAL_FAILURE")
                .contains("ROUTE_DRIFT_DETECTED")
                .contains("AUTH_ERROR_CODE_DRIFT")
                .contains("CURRENT_ENTRYPOINT_REGRESSION_FAILURE")
                .contains("BOUNDARY_SCAN_MATCH")
                .contains("EXTERNAL_NODE_EXECUTOR_BOUNDARY_CHANGED");
        assertThat(evidence.at("/recheckAutomation/commands").toString())
                .contains("mvn -q -f backend/pom.xml test")
                                .contains("git diff --check")
                .contains("rg -n");
        assertThat(evidence.at("/rollbackTargets").toString())
                .contains("\"entrypoint\":\"api-gateway\"")
                .contains("\"port\":8125")
                .contains("\"entrypoint\":\"business-core\"")
                .contains("\"port\":8130")
                .contains("\"entrypoint\":\"admission-core\"")
                .contains("\"port\":8131")
                .contains("\"entrypoint\":\"engagement-core\"")
                .contains("\"port\":8132")
                .contains("\"entrypoint\":\"ops-core\"")
                .contains("\"port\":8133")
                .contains("\"entrypoint\":\"portal-core\"")
                .contains("\"port\":8134")
                .contains("\"entrypoint\":\"unified-backend\"")
                .contains("\"port\":8135")
                .doesNotContain("node-daemon")
                .doesNotContain("8117")
                .doesNotContain("KEEP_EXTERNAL");
        assertThat(evidence.at("/recordingStatus").asText()).isEqualTo("COMPLETED");
        assertThat(evidence.at("/retirementApprovalStatus").asText()).isEqualTo("BLOCKED");
        assertThat(readiness.at("/data/replacementDecision/canRetireIndependentCoreEntrypoints").asBoolean()).isFalse();
        assertNoSecrets(readiness);
    }

    @Test
    void exposesEntrypointSwitchPrecheckWithoutChangingFrontend() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-entrypoint-switch-precheck"));

        assertThat(readiness.at("/data/entrypointSwitchPrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "BUSINESS_PATHS_REMAIN_UNCHANGED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "CANDIDATE_BASE_URL_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "FRONTEND_NOT_MODIFIED_IN_THIS_ROUND", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "PROXY_SWITCH_SCOPE_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "SWITCH_REQUIRES_ROLLBACK_WINDOW", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "FRONTEND_ENTRYPOINT_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "EXTERNAL_PROXY_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "PRODUCTION_TRAFFIC_CANARY_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "ENTRYPOINT_SWITCH_TESTS_AUTOMATED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "SWITCH_AUDIT_RECORDING_READY", "PASS", true);
        assertSwitchCheck(readiness, "FRONTEND_ENTRYPOINT_SWITCH_READY", "BLOCKED", true);
        assertThat(readiness.at("/data/entrypointSwitchPrecheckChecks").toString()).doesNotContain("/api/v1/unified-backend/auth");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesEntrypointSwitchEvidenceWithoutSwitchingTraffic() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-entrypoint-switch-evidence"));

        assertThat(readiness.at("/data/entrypointSwitchPrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "ENTRYPOINT_SWITCH_TESTS_AUTOMATED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "SWITCH_AUDIT_RECORDING_READY", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "FRONTEND_ENTRYPOINT_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "EXTERNAL_PROXY_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "PRODUCTION_TRAFFIC_CANARY_DEFINED", "PASS", true);
        assertSwitchCheck(readiness, "FRONTEND_ENTRYPOINT_SWITCH_READY", "BLOCKED", true);
        assertSwitchCheck(readiness, "PRODUCTION_TRAFFIC_ENTRYPOINT_READY", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/entrypointSwitchEvidence");
        assertThat(evidence.at("/candidateBaseUrl").asText()).isEqualTo("http://127.0.0.1:8135");
        assertThat(evidence.at("/currentGatewayBaseUrl").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/businessPathsRemainUnchanged").asBoolean()).isTrue();
        assertThat(evidence.at("/switchMode").asText()).isEqualTo("ENTRYPOINT_TARGET_ONLY");
        assertThat(evidence.at("/forbiddenPathPrefix").asText()).isEqualTo("/api/v1/unified-backend/<module>");
        assertThat(evidence.at("/rollbackTarget").asText()).isEqualTo("api-gateway:8125");
        assertThat(evidence.at("/rehearsalStatus").asText()).isEqualTo("PASS");
        assertThat(evidence.at("/auditRecordingStatus").asText()).isEqualTo("READY_FOR_REHEARSAL");
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/replacementDecision/canReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.toString())
                .doesNotContain("/api/v1/unified-backend/auth")
                .doesNotContain("FRONTEND_ENTRYPOINT_SWITCH_READY\":\"PASS")
                .doesNotContain("PRODUCTION_TRAFFIC_ENTRYPOINT_READY\":\"PASS");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesProductionTrafficCanaryPlanWithoutSendingProductionTraffic() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-canary-plan"));

        assertThat(readiness.at("/data/entrypointSwitchPrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "PRODUCTION_TRAFFIC_CANARY_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "FRONTEND_ENTRYPOINT_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/entrypointSwitchPrecheckChecks", "EXTERNAL_PROXY_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertSwitchCheck(readiness, "PRODUCTION_TRAFFIC_ENTRYPOINT_READY", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/productionTrafficCanaryEvidence");
        assertThat(evidence.at("/strategy").asText()).isEqualTo("CANARY_WITH_PAUSE_AND_ROLLBACK");
        assertThat(evidence.at("/plannedWeights").toString()).isEqualTo("[0,5,25,50,100]");
        assertThat(evidence.at("/initialWeightPercent").asInt()).isEqualTo(0);
        assertThat(evidence.at("/currentProductionTrafficPercent").asInt()).isEqualTo(0);
        assertThat(evidence.at("/candidateProductionTrafficPercent").asInt()).isEqualTo(0);
        assertThat(evidence.at("/manualPromotionRequired").asBoolean()).isTrue();
        assertThat(evidence.at("/rollbackTarget").asText()).isEqualTo("api-gateway:8125");
        assertThat(evidence.at("/rollbackWindowMinimumHours").asInt()).isEqualTo(24);
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText()).isEqualTo("PLAN_DEFINED_NOT_APPLIED");
        assertThat(evidence.at("/gates").toString())
                .contains("REAL_HTTP_REHEARSAL_PASSED")
                .contains("ROUTE_DRIFT_SCAN_PASSED")
                .contains("ROLLBACK_WINDOW_EVIDENCE_COMPLETED")
                .contains("CURRENT_ENTRYPOINT_REGRESSION_PASSED")
                .contains("BOUNDARY_SCAN_CLEAR")
                .contains("FRONTEND_ENTRYPOINT_SWITCH_READY")
                .contains("EXTERNAL_PROXY_SWITCH_READY");
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/replacementDecision/canReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.toString())
                .doesNotContain("PRODUCTION_TRAFFIC_ENTRYPOINT_READY\":\"PASS")
                .doesNotContain("trafficSwitchApplied\":true")
                .doesNotContain("/api/v1/unified-backend/auth");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesBackendSingleServiceEvidenceWithoutSwitchingFrontend() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-backend-single-service-evidence"));

        assertThat(readiness.at("/data/backendSingleServicePrecheckStatus").asText()).isEqualTo("PASS");
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "UNIFIED_BACKEND_COVERS_BACKEND_ENTRYPOINT_APIS", "PASS", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "ALL_OFFICIAL_BACKEND_ROUTES_IN_PROCESS", "PASS", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "PATH_AUTH_ENVELOPE_AND_ERROR_CODES_PRESERVED", "PASS", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "REAL_HTTP_REHEARSAL_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "ROUTE_DRIFT_SCAN_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "SENSITIVE_FIELD_SCAN_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "ROLLBACK_WINDOW_EVIDENCE_COMPLETED", "PASS", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "CURRENT_ENTRYPOINTS_PRESERVED_AS_ROLLBACK", "PASS", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "CURRENT_ENTRYPOINT_REGRESSION_REQUIRED", "PASS", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "EXTERNAL_NODE_EXECUTOR_OUT_OF_REPOSITORY", "PASS", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "BACKEND_SINGLE_SERVICE_EVIDENCE_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "FRONTEND_ENTRYPOINT_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "EXTERNAL_PROXY_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "OLD_ENTRYPOINT_RETIREMENT_APPROVED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "CENTRAL_CONFIG_PROVIDER_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/backendSingleServicePrecheckChecks", "PERSISTENT_AUDIT_SINK_CONNECTED", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/backendSingleServiceEvidence");
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("unified-backend:8135");
        assertThat(evidence.at("/currentGatewayRollbackTarget").asText()).isEqualTo("api-gateway:8125");
        assertThat(evidence.at("/currentCoreRollbackTargets").toString())
                .contains("business-core:8130")
                .contains("admission-core:8131")
                .contains("engagement-core:8132")
                .contains("ops-core:8133")
                .contains("portal-core:8134");
        assertThat(evidence.at("/externalNodeExecutorOutOfRepository").asBoolean()).isTrue();
        assertThat(evidence.at("/externalNodeExecutorConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/businessPathsRemainUnchanged").asBoolean()).isTrue();
        assertThat(evidence.at("/inProcessRoutesTotal").asInt()).isEqualTo(25);
        assertThat(evidence.at("/httpFallbackRoutesTotal").asInt()).isEqualTo(0);
        assertThat(evidence.at("/currentProductionEntrypointsPreserved").asBoolean()).isTrue();
        assertThat(evidence.at("/frontendEntrypointSwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/externalProxySwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/oldEntrypointRetirementApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/backendSingleServiceCandidateReady").asBoolean()).isTrue();
        assertThat(evidence.at("/remainingBlockers").toString())
                .contains("FRONTEND_ENTRYPOINT_NOT_SWITCHED")
                .contains("EXTERNAL_PROXY_NOT_SWITCHED")
                .contains("PRODUCTION_TRAFFIC_NOT_SWITCHED")
                .contains("OLD_ENTRYPOINT_RETIREMENT_NOT_APPROVED")
                .contains("CENTRAL_CONFIG_NOT_CONNECTED")
                .contains("PERSISTENT_AUDIT_NOT_CONNECTED");
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/replacementDecision/canReplaceGateway").asBoolean()).isFalse();
        assertSwitchCheck(readiness, "FRONTEND_ENTRYPOINT_SWITCH_READY", "BLOCKED", true);
        assertSwitchCheck(readiness, "PRODUCTION_TRAFFIC_ENTRYPOINT_READY", "BLOCKED", true);
        assertThat(readiness.toString())
                .doesNotContain("frontendEntrypointSwitched\":true")
                .doesNotContain("externalProxySwitched\":true")
                .doesNotContain("trafficSwitchApplied\":true")
                .doesNotContain("oldEntrypointRetirementApproved\":true")
                .doesNotContain("/api/v1/unified-backend/auth");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesFinalBackendSingleServiceEvidenceWithoutSwitchingFrontendOrRetiringEntrypoints() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-final-backend-single-service-evidence"));

        assertThat(readiness.at("/data/finalBackendSingleServicePrecheckStatus").asText()).isEqualTo("PASS");
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "BACKEND_APPLICATION_ENTRYPOINT_COVERAGE", "PASS", true);
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "ALL_OFFICIAL_BACKEND_ROUTES_IN_PROCESS", "PASS", true);
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "REAL_HTTP_REHEARSAL_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "ROUTE_DRIFT_SCAN_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "LEGACY_ENTRYPOINT_REGRESSION_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "PRODUCTION_SOURCE_BOUNDARY_SCAN_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "LEGACY_ROLLBACK_ENTRYPOINTS_PROTECTED", "PASS", true);
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "EXTERNAL_NODE_EXECUTOR_OUT_OF_REPOSITORY", "PASS", true);
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "FINAL_BACKEND_SINGLE_SERVICE_EVIDENCE_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "FRONTEND_ENTRYPOINT_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "EXTERNAL_PROXY_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "TRAFFIC_SWITCH_APPLIED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "OLD_ENTRYPOINT_RETIREMENT_APPROVED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "CENTRAL_CONFIG_PROVIDER_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/finalBackendSingleServicePrecheckChecks", "PERSISTENT_AUDIT_SINK_CONNECTED", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/finalBackendSingleServiceEvidence");
        assertThat(evidence.at("/targetBackendApplicationEntrypoint").asText()).isEqualTo("unified-backend:8135");
        assertThat(evidence.at("/externalNodeExecutorProject").asText()).isEqualTo("separate-project");
        assertThat(evidence.at("/externalNodeExecutorConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/legacyRollbackEntrypoints").toString())
                .contains("api-gateway:8125")
                .contains("business-core:8130")
                .contains("admission-core:8131")
                .contains("engagement-core:8132")
                .contains("ops-core:8133")
                .contains("portal-core:8134")
                .doesNotContain("node-daemon:8117");
        assertThat(evidence.at("/backendApplicationEntrypointsRequiredForFutureRuntime").toString())
                .contains("unified-backend:8135")
                .doesNotContain("api-gateway:8125")
                .doesNotContain("business-core:8130")
                .doesNotContain("node-daemon:8117");
        assertThat(evidence.at("/externalNodeExecutorOutOfRepository").asBoolean()).isTrue();
        assertThat(evidence.at("/externalNodeExecutorConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/businessPathsRemainUnchanged").asBoolean()).isTrue();
        assertThat(evidence.at("/inProcessRoutesTotal").asInt()).isEqualTo(25);
        assertThat(evidence.at("/httpFallbackRoutesTotal").asInt()).isEqualTo(0);
        assertThat(evidence.at("/currentProductionEntrypointsPreserved").asBoolean()).isTrue();
        assertThat(evidence.at("/frontendEntrypointSwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/externalProxySwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/oldEntrypointRetirementApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/singleBackendApplicationReadyForCutoverRehearsal").asBoolean()).isTrue();
        assertThat(evidence.at("/remainingBlockers").toString())
                .contains("FRONTEND_ENTRYPOINT_NOT_SWITCHED")
                .contains("EXTERNAL_PROXY_NOT_SWITCHED")
                .contains("PRODUCTION_TRAFFIC_NOT_SWITCHED")
                .contains("OLD_ENTRYPOINT_RETIREMENT_NOT_APPROVED")
                .contains("CENTRAL_CONFIG_NOT_CONNECTED")
                .contains("PERSISTENT_AUDIT_NOT_CONNECTED");
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/replacementDecision/canReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.toString())
                .doesNotContain("frontendEntrypointSwitched\":true")
                .doesNotContain("externalProxySwitched\":true")
                .doesNotContain("trafficSwitchApplied\":true")
                .doesNotContain("oldEntrypointRetirementApproved\":true")
                .doesNotContain("/api/v1/unified-backend/auth");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesEntrypointCutoverAdapterEvidenceWithoutApplyingTraffic() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-entrypoint-cutover-adapter-evidence"));

        assertThat(readiness.at("/data/entrypointCutoverAdapterPrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertPrecheck(readiness, "/data/entrypointCutoverAdapterPrecheckChecks", "FRONTEND_API_BASE_URL_CONTRACT_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverAdapterPrecheckChecks", "BUSINESS_PATHS_REMAIN_UNCHANGED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverAdapterPrecheckChecks", "CANDIDATE_BASE_URL_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverAdapterPrecheckChecks", "ROLLBACK_TARGET_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverAdapterPrecheckChecks", "NO_FRONTEND_SOURCE_TO_MODIFY_IN_REPOSITORY", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverAdapterPrecheckChecks", "NO_PROXY_CONFIG_TO_MODIFY_IN_REPOSITORY", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverAdapterPrecheckChecks", "CUTOVER_REQUIRES_EXTERNAL_FRONTEND_OR_PROXY_CHANGE", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverAdapterPrecheckChecks", "CUTOVER_ADAPTER_EVIDENCE_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverAdapterPrecheckChecks", "FRONTEND_ENTRYPOINT_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/entrypointCutoverAdapterPrecheckChecks", "EXTERNAL_PROXY_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/entrypointCutoverAdapterPrecheckChecks", "PRODUCTION_TRAFFIC_ENTRYPOINT_READY", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/entrypointCutoverAdapterEvidence");
        assertThat(evidence.at("/currentGatewayBaseUrl").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/candidateBaseUrl").asText()).isEqualTo("http://127.0.0.1:8135");
        assertThat(evidence.at("/switchMode").asText()).isEqualTo("ENTRYPOINT_TARGET_ONLY");
        assertThat(evidence.at("/businessPathsRemainUnchanged").asBoolean()).isTrue();
        assertThat(evidence.at("/forbiddenPathPrefix").asText()).isEqualTo("/api/v1/unified-backend/<module>");
        assertThat(evidence.at("/frontendSourcePresent").asBoolean()).isFalse();
        assertThat(evidence.at("/proxyConfigPresent").asBoolean()).isFalse();
        assertThat(evidence.at("/repositoryCutoverConfigApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/requiredFrontendEnvVar").asText()).isEqualTo("VITE_API_BASE_URL");
        assertThat(evidence.at("/recommendedNextValue").asText()).isEqualTo("http://127.0.0.1:8135");
        assertThat(evidence.at("/rollbackTarget").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/frontendEntrypointSwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/externalProxySwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText()).isEqualTo("ADAPTER_EVIDENCE_RECORDED_NOT_APPLIED");
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/replacementDecision/canReplaceGateway").asBoolean()).isFalse();
        assertSwitchCheck(readiness, "FRONTEND_ENTRYPOINT_SWITCH_READY", "BLOCKED", true);
        assertSwitchCheck(readiness, "PRODUCTION_TRAFFIC_ENTRYPOINT_READY", "BLOCKED", true);
        assertThat(readiness.toString())
                .doesNotContain("repositoryCutoverConfigApplied\":true")
                .doesNotContain("frontendEntrypointSwitched\":true")
                .doesNotContain("externalProxySwitched\":true")
                .doesNotContain("trafficSwitchApplied\":true")
                .doesNotContain("/api/v1/unified-backend/auth");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesEntrypointCutoverExecutionEvidenceWithoutChangingBusinessPathsOrRetiringEntrypoints() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-entrypoint-cutover-execution-evidence"));

        assertThat(readiness.at("/data/entrypointCutoverExecutionPrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertPrecheck(readiness, "/data/entrypointCutoverExecutionPrecheckChecks", "BUSINESS_PATHS_REMAIN_UNCHANGED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverExecutionPrecheckChecks", "FORBIDDEN_UNIFIED_BUSINESS_PREFIX_ABSENT", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverExecutionPrecheckChecks", "REAL_HTTP_REHEARSAL_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverExecutionPrecheckChecks", "ROUTE_DRIFT_SCAN_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverExecutionPrecheckChecks", "LEGACY_ROLLBACK_ENTRYPOINTS_PROTECTED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverExecutionPrecheckChecks", "ROLLBACK_RECHECK_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverExecutionPrecheckChecks", "EXTERNAL_NODE_EXECUTOR_OUT_OF_REPOSITORY", "PASS", true);
        assertPrecheck(readiness, "/data/entrypointCutoverExecutionPrecheckChecks", "FRONTEND_OR_PROXY_CONFIG_PRESENT", "BLOCKED", true);
        assertPrecheck(readiness, "/data/entrypointCutoverExecutionPrecheckChecks", "FRONTEND_OR_PROXY_CONFIG_UPDATED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/entrypointCutoverExecutionPrecheckChecks", "TARGET_ENTRYPOINT_SET_TO_UNIFIED_BACKEND", "BLOCKED", true);
        assertPrecheck(readiness, "/data/entrypointCutoverExecutionPrecheckChecks", "PRODUCTION_TRAFFIC_SWITCH_APPLIED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/entrypointCutoverExecutionPrecheckChecks", "OLD_ENTRYPOINT_RETIREMENT_APPROVED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/entrypointCutoverExecutionPrecheckChecks", "CENTRAL_CONFIG_PROVIDER_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/entrypointCutoverExecutionPrecheckChecks", "PERSISTENT_AUDIT_SINK_CONNECTED", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/entrypointCutoverExecutionEvidence");
        assertThat(evidence.at("/currentGatewayBaseUrl").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/candidateBaseUrl").asText()).isEqualTo("http://127.0.0.1:8135");
        assertThat(evidence.at("/effectiveApiBaseUrl").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/switchMode").asText()).isEqualTo("ENTRYPOINT_TARGET_ONLY");
        assertThat(evidence.at("/businessPathsRemainUnchanged").asBoolean()).isTrue();
        assertThat(evidence.at("/forbiddenPathPrefix").asText()).isEqualTo("/api/v1/unified-backend/<module>");
        assertThat(evidence.at("/frontendConfigPresent").asBoolean()).isFalse();
        assertThat(evidence.at("/proxyConfigPresent").asBoolean()).isFalse();
        assertThat(evidence.at("/repositoryCutoverConfigApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/externalCutoverRequired").asBoolean()).isTrue();
        assertThat(evidence.at("/rollbackTarget").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/oldEntrypointRetirementApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/externalNodeExecutorOutOfRepository").asBoolean()).isTrue();
        assertThat(evidence.at("/externalNodeExecutorConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/readyForProduction").asBoolean()).isFalse();
        assertThat(evidence.at("/remainingBlockers").toString())
                .contains("FRONTEND_OR_PROXY_CONFIG_ABSENT")
                .contains("TARGET_ENTRYPOINT_NOT_SET_TO_UNIFIED_BACKEND")
                .contains("PRODUCTION_TRAFFIC_NOT_SWITCHED")
                .contains("OLD_ENTRYPOINT_RETIREMENT_NOT_APPROVED")
                .contains("CENTRAL_CONFIG_NOT_CONNECTED")
                .contains("PERSISTENT_AUDIT_NOT_CONNECTED");
        assertThat(evidence.at("/status").asText()).isEqualTo("CUTOVER_EXECUTION_BLOCKED_BY_EXTERNAL_ENTRYPOINT_CONFIG");
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/replacementDecision/canReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.toString())
                .doesNotContain("/api/v1/unified-backend/auth")
                .doesNotContain("/api/v1/unified-backend/content")
                .doesNotContain("/api/v1/unified-backend/ops-control")
                .doesNotContain("trafficSwitchApplied\":true")
                .doesNotContain("oldEntrypointRetirementApproved\":true");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesOldEntrypointRetirementApprovalEvidenceWithoutRetiringEntrypoints() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-old-entrypoint-retirement-evidence"));

        assertThat(readiness.at("/data/oldEntrypointRetirementPrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertPrecheck(readiness, "/data/oldEntrypointRetirementPrecheckChecks", "RETIREMENT_SCOPE_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/oldEntrypointRetirementPrecheckChecks", "SEQUENTIAL_ENTRYPOINT_RETIREMENT_REQUIRED", "PASS", true);
        assertPrecheck(readiness, "/data/oldEntrypointRetirementPrecheckChecks", "BULK_RETIREMENT_FORBIDDEN", "PASS", true);
        assertPrecheck(readiness, "/data/oldEntrypointRetirementPrecheckChecks", "CURRENT_ENTRYPOINT_REGRESSION_REQUIRED", "PASS", true);
        assertPrecheck(readiness, "/data/oldEntrypointRetirementPrecheckChecks", "ROLLBACK_TARGETS_STILL_PROTECTED", "PASS", true);
        assertPrecheck(readiness, "/data/oldEntrypointRetirementPrecheckChecks", "EXTERNAL_NODE_EXECUTOR_OUT_OF_REPOSITORY", "PASS", true);
        assertPrecheck(readiness, "/data/oldEntrypointRetirementPrecheckChecks", "RETIREMENT_APPROVAL_EVIDENCE_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/oldEntrypointRetirementPrecheckChecks", "FRONTEND_ENTRYPOINT_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/oldEntrypointRetirementPrecheckChecks", "EXTERNAL_PROXY_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/oldEntrypointRetirementPrecheckChecks", "PRODUCTION_TRAFFIC_ENTRYPOINT_READY", "BLOCKED", true);
        assertPrecheck(readiness, "/data/oldEntrypointRetirementPrecheckChecks", "API_GATEWAY_RETIREMENT_APPROVED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/oldEntrypointRetirementPrecheckChecks", "CORE_ENTRYPOINT_RETIREMENT_APPROVED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/oldEntrypointRetirementPrecheckChecks", "CENTRAL_CONFIG_PROVIDER_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/oldEntrypointRetirementPrecheckChecks", "PERSISTENT_AUDIT_SINK_CONNECTED", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/oldEntrypointRetirementEvidence");
        assertThat(evidence.at("/retirementMode").asText()).isEqualTo("SEQUENTIAL_APPROVAL_ONLY");
        assertThat(evidence.at("/bulkRetirementAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/directoryDeletionAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/mavenRegressionRequired").asBoolean()).isTrue();
        assertThat(evidence.at("/externalNodeExecutorOutOfRepository").asBoolean()).isTrue();
        assertThat(evidence.at("/externalNodeExecutorConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/retirementApprovalStatus").asText()).isEqualTo("BLOCKED");
        assertThat(evidence.at("/approvedEntrypoints").size()).isEqualTo(0);
        assertThat(evidence.at("/currentProductionEntrypoints").toString())
                .contains("api-gateway:8125")
                .contains("business-core:8130")
                .contains("admission-core:8131")
                .contains("engagement-core:8132")
                .contains("ops-core:8133")
                .contains("portal-core:8134")
                .doesNotContain("node-daemon:8117");
        assertThat(evidence.at("/protectedRollbackEntrypoints").toString())
                .contains("api-gateway:8125")
                .contains("business-core:8130")
                .contains("portal-core:8134")
                .doesNotContain("node-daemon:8117");
        assertThat(evidence.at("/blockedEntrypoints").toString())
                .contains("API_GATEWAY_RETIREMENT_APPROVAL_BLOCKED")
                .contains("CORE_ENTRYPOINT_RETIREMENT_APPROVAL_BLOCKED")
                .contains("PRODUCTION_TRAFFIC_ENTRYPOINT_BLOCKED");
        assertThat(evidence.at("/nextEligibleEntrypoint").asText()).isEqualTo("NONE_UNTIL_TRAFFIC_SWITCH");
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/frontendEntrypointSwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/externalProxySwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText()).isEqualTo("RETIREMENT_APPROVAL_NOT_GRANTED");
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/replacementDecision/canRetireApiGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/replacementDecision/canRetireIndependentCoreEntrypoints").asBoolean()).isFalse();
        assertThat(evidence.toString())
                .doesNotContain("retirementApprovalStatus\":\"APPROVED")
                .doesNotContain("bulkRetirementAllowed\":true")
                .doesNotContain("directoryDeletionAllowed\":true")
                .doesNotContain("trafficSwitchApplied\":true")
                .doesNotContain("node-daemon can be merged");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesProductionEntrypointCutoverGateWithoutFakingExternalSwitch() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-entrypoint-cutover"));

        assertThat(readiness.at("/data/productionEntrypointCutoverPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_MISSING_EXTERNAL_ENTRYPOINT_CONFIG");
        assertPrecheck(readiness, "/data/productionEntrypointCutoverPrecheckChecks", "UNIFIED_BACKEND_READY", "PASS", true);
        assertPrecheck(readiness, "/data/productionEntrypointCutoverPrecheckChecks", "BUSINESS_PATHS_PRESERVED", "PASS", true);
        assertPrecheck(readiness, "/data/productionEntrypointCutoverPrecheckChecks", "REAL_HTTP_REHEARSAL_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/productionEntrypointCutoverPrecheckChecks", "API_GATEWAY_ROLLBACK_TARGET_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/productionEntrypointCutoverPrecheckChecks", "EXTERNAL_ENTRYPOINT_CONFIG_PRESENT", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionEntrypointCutoverPrecheckChecks", "TRAFFIC_SWITCH_APPLIED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionEntrypointCutoverPrecheckChecks", "API_GATEWAY_RETIREMENT_APPROVED", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/productionEntrypointCutoverEvidence");
        assertThat(evidence.at("/targetEntrypoint").asText()).isEqualTo("unified-backend:8135");
        assertThat(evidence.at("/currentEntrypoint").asText()).isEqualTo("api-gateway:8125");
        assertThat(evidence.at("/businessPathsRemainUnchanged").asBoolean()).isTrue();
        assertThat(evidence.at("/externalEntrypointConfigPresent").asBoolean()).isFalse();
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/rollbackTarget").asText()).isEqualTo("api-gateway:8125");
        assertThat(evidence.at("/apiGatewayRetirementApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/readyForProduction").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText()).isEqualTo("BLOCKED_BY_MISSING_EXTERNAL_ENTRYPOINT_CONFIG");
        assertThat(readiness.toString())
                .doesNotContain("/api/v1/unified-backend/auth")
                .doesNotContain("trafficSwitchApplied\":true")
                .doesNotContain("apiGatewayRetirementApproved\":true");
        assertNoSecrets(readiness);
    }

    @Test
    void doesNotAllowApiGatewayDeletionBeforeCutoverApproval() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-api-gateway-retirement-blocked"));

        assertThat(readiness.at("/data/apiGatewayRetirementPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_TRAFFIC_NOT_SWITCHED");
        assertPrecheck(readiness, "/data/apiGatewayRetirementPrecheckChecks", "API_GATEWAY_ROLLBACK_ROLE_PROTECTED", "PASS", true);
        assertPrecheck(readiness, "/data/apiGatewayRetirementPrecheckChecks", "API_GATEWAY_SELF_APIS_MOUNTED_IN_UNIFIED", "PASS", true);
        assertPrecheck(readiness, "/data/apiGatewayRetirementPrecheckChecks", "PRODUCTION_ENTRYPOINT_SWITCH_APPLIED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/apiGatewayRetirementPrecheckChecks", "ROLLBACK_WINDOW_COMPLETED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/apiGatewayRetirementPrecheckChecks", "API_GATEWAY_TRAFFIC_ZERO_PROVEN", "BLOCKED", true);
        assertPrecheck(readiness, "/data/apiGatewayRetirementPrecheckChecks", "USER_RETIREMENT_APPROVAL_GRANTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/apiGatewayRetirementPrecheckChecks", "DELETE_LIST_CONFIRMED", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/apiGatewayRetirementEvidence");
        assertThat(evidence.at("/retirementApprovalStatus").asText()).isEqualTo("BLOCKED");
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/trafficSwitchProven").asBoolean()).isFalse();
        assertThat(evidence.at("/rollbackWindowCompleted").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayRetirementApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/protectedEntrypoint").asText()).isEqualTo("api-gateway:8125");
        assertThat(evidence.at("/nextAction").asText()).isEqualTo("WAIT_FOR_UNIFIED_ENTRYPOINT_TRAFFIC_SWITCH");
        assertThat(evidence.at("/deletionAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText()).isEqualTo("BLOCKED_BY_TRAFFIC_NOT_SWITCHED");
        assertThat(evidence.toString())
                .contains("api-gateway:8125")
                .doesNotContain("deletionAllowed\":true")
                .doesNotContain("retirementApprovalStatus\":\"APPROVED");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesCoreEntrypointRetirementReadinessWithoutDeletingRollbackEntrypoints() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-core-retirement-readiness"));

        assertThat(readiness.at("/data/coreEntrypointRetirementPrecheckStatus").asText())
                .isEqualTo("PASS_LOCAL_CORE_MAVEN_ENTRYPOINTS_RETIRED_UNIFIED_MODULES_PRESERVED");
        assertThat(readiness.at("/data/readyToRetireBusinessCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireAdmissionCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireEngagementCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireOpsCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetirePortalCore").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/coreEntrypointRetirementPrecheckChecks", "UNIFIED_BACKEND_IN_PROCESS_COVERAGE", "PASS", true);
        assertPrecheck(readiness, "/data/coreEntrypointRetirementPrecheckChecks", "CORE_SELF_APIS_MOUNTED", "PASS", true);
        assertPrecheck(readiness, "/data/coreEntrypointRetirementPrecheckChecks", "BUSINESS_PATHS_PRESERVED", "PASS", true);
        assertPrecheck(readiness, "/data/coreEntrypointRetirementPrecheckChecks", "REAL_HTTP_REHEARSAL_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/coreEntrypointRetirementPrecheckChecks", "ROUTE_DRIFT_SCAN_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/coreEntrypointRetirementPrecheckChecks", "INDEPENDENT_CORE_REGRESSION_REPLACED_BY_UNIFIED", "PASS", true);
        assertPrecheck(readiness, "/data/coreEntrypointRetirementPrecheckChecks", "API_GATEWAY_RETIREMENT_COMPLETED", "PASS", true);
        assertPrecheck(readiness, "/data/coreEntrypointRetirementPrecheckChecks", "EXTERNAL_ENTRYPOINT_TRAFFIC_SWITCHED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/coreEntrypointRetirementPrecheckChecks", "ROLLBACK_WINDOW_COMPLETED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/coreEntrypointRetirementPrecheckChecks", "USER_CORE_RETIREMENT_APPROVAL_GRANTED", "PASS", true);
        assertPrecheck(readiness, "/data/coreEntrypointRetirementPrecheckChecks", "CORE_DELETE_LIST_CONFIRMED", "PASS", true);

        JsonNode evidence = readiness.at("/data/coreEntrypointRetirementEvidence");
        assertThat(evidence.at("/retirementApprovalStatus").asText()).isEqualTo("APPROVED_LOCAL_MAVEN_ENTRYPOINT_ONLY");
        assertThat(evidence.at("/deletionAllowed").asBoolean()).isTrue();
        assertThat(evidence.at("/bulkRetirementAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayRetired").asBoolean()).isTrue();
        assertThat(evidence.at("/rollbackWindowCompleted").asBoolean()).isFalse();
                assertThat(evidence.at("/status").asText()).isEqualTo("PASS_LOCAL_CORE_MAVEN_ENTRYPOINTS_RETIRED_UNIFIED_MODULES_PRESERVED");

        String matrix = evidence.at("/coreEntrypointMatrix").toString();
        assertThat(matrix)
                .contains("business-core", "admission-core", "engagement-core", "ops-core", "portal-core")
                .contains("\"inProcessMountedInUnified\":true")
                .contains("\"selfApisMountedInUnified\":true")
                .contains("\"independentRegressionRequired\":false")
                .contains("\"unifiedRegressionRequired\":true")
                .contains("\"retirementStatus\":\"RETIRED_LOCAL_MAVEN_ENTRYPOINT\"")
                .contains("\"moduleSourcePreserved\":true")
                .contains("\"blockedBy\":\"NONE\"");
        assertThat(readiness.toString())
                .contains("business-core:8130")
                .contains("portal-core:8134")
                .doesNotContain("retirementStatus\":\"APPROVED")
                .doesNotContain("trafficSwitchApplied\":true");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesProductionHardeningPrerequisitesWithoutFakingCutover() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-hardening-precheck"));

        assertThat(readiness.at("/data/productionHardeningPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_EXTERNAL_PRODUCTION_PREREQUISITES");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "UNIFIED_BACKEND_CANDIDATE_READY", "PASS", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "BUSINESS_PATHS_PRESERVED", "PASS", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "REAL_HTTP_REHEARSAL_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "ROUTE_DRIFT_SCAN_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "LOCAL_CORE_ENTRYPOINTS_RETIRED", "PASS", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "CENTRAL_CONFIG_CONTRACT_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "AUDIT_TRAIL_CONTRACT_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "CUTOVER_RUNBOOK_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "ROLLBACK_RECHECK_COMMANDS_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "SMOKE_EVIDENCE_FORMAT_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "CENTRAL_CONFIG_PROVIDER_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "SENSITIVE_CONFIG_SOURCE_EXTERNALIZED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "PERSISTENT_AUDIT_SINK_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "AUDIT_WRITE_PATH_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "EXTERNAL_ENTRYPOINT_CONFIG_PRESENT", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "PRODUCTION_TRAFFIC_SWITCH_APPLIED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "ROLLBACK_WINDOW_COMPLETED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "API_GATEWAY_TRAFFIC_ZERO_PROVEN", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "USER_RETIREMENT_APPROVAL_GRANTED", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/productionHardeningEvidence");
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("unified-backend:8135");
        assertThat(evidence.at("/currentEntrypoint").asText()).isEqualTo("api-gateway:8125");
        assertThat(evidence.at("/rollbackEntrypoints").toString())
                .contains("api-gateway:8125")
                .contains("business-core:8130")
                .contains("portal-core:8134");
        assertThat(evidence.at("/businessPathsRemainUnchanged").asBoolean()).isTrue();
        assertThat(evidence.at("/centralConfigProviderConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveConfigExternalized").asBoolean()).isFalse();
        assertThat(evidence.at("/persistentAuditSinkConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/auditWritePathConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/externalEntrypointConfigPresent").asBoolean()).isFalse();
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/rollbackWindowCompleted").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayTrafficZeroProven").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayRetirementApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/coreRetirementApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/smokeEvidenceRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/runbookRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/deletionAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText()).isEqualTo("BLOCKED_BY_EXTERNAL_PRODUCTION_PREREQUISITES");
        assertThat(evidence.toString())
                .doesNotContain("trafficSwitchApplied\":true")
                .doesNotContain("deletionAllowed\":true")
                .doesNotContain("apiGatewayRetirementApproved\":true")
                .doesNotContain("coreRetirementApproved\":true");
        assertNoSecrets(readiness);
    }

    @Test
    void productionHardeningEvidenceDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-hardening-redaction"));

        String text = readiness.at("/data/productionHardeningEvidence").toString()
                + readiness.at("/data/productionHardeningPrecheckChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase())
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesProductionCentralConfigPrerequisitesWithoutConnectingProvider() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-central-config-precheck"));

        assertThat(readiness.at("/data/productionCentralConfigPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_PRODUCTION_CONFIG_PROVIDER_NOT_CONNECTED");
        assertThat(readiness.at("/data/centralConfigGovernancePrecheckStatus").asText()).isEqualTo("BLOCKED");
        assertThat(readiness.at("/data/productionHardeningPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_EXTERNAL_PRODUCTION_PREREQUISITES");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/productionCentralConfigPrecheckChecks", "CONFIG_OWNERSHIP_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigPrecheckChecks", "ENTRYPOINT_PORTS_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigPrecheckChecks", "CANDIDATE_CONFIG_SURFACE_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigPrecheckChecks", "CONFIG_DRIFT_SCAN_AUTOMATED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigPrecheckChecks", "CONFIG_ROLLBACK_SOURCE_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigPrecheckChecks", "SENSITIVE_VALUE_REDACTION_ENFORCED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigPrecheckChecks", "ROLLBACK_ENTRYPOINTS_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigPrecheckChecks", "CURRENT_GATEWAY_ENTRYPOINT_PRESERVED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigPrecheckChecks", "CENTRAL_CONFIG_PROVIDER_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCentralConfigPrecheckChecks", "PRODUCTION_PROFILE_BOUND", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCentralConfigPrecheckChecks", "SENSITIVE_CONFIG_SOURCE_EXTERNALIZED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCentralConfigPrecheckChecks", "FRONTEND_ENTRYPOINT_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCentralConfigPrecheckChecks", "EXTERNAL_PROXY_SWITCH_IMPLEMENTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCentralConfigPrecheckChecks", "PRODUCTION_TRAFFIC_ENTRYPOINT_READY", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/productionCentralConfigEvidence");
        assertThat(evidence.at("/readinessMode").asText()).isEqualTo("PRODUCTION_PREREQUISITES_RECORDED_NOT_CONNECTED");
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("unified-backend:8135");
        assertThat(evidence.at("/currentEntrypoint").asText()).isEqualTo("api-gateway:8125");
        assertThat(evidence.at("/rollbackEntrypoints").toString())
                .contains("api-gateway:8125")
                .contains("business-core:8130")
                .contains("portal-core:8134");
        assertThat(evidence.at("/configDomains").toString())
                .contains("entrypoint")
                .contains("security")
                .contains("audit")
                .contains("rollback");
        assertThat(evidence.at("/configProviderStatus").asText()).isEqualTo("BLOCKED");
        assertThat(evidence.at("/productionProfileBound").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveConfigExternalized").asBoolean()).isFalse();
        assertThat(evidence.at("/environmentVariablesRead").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertThat(evidence.at("/configDriftScanAutomated").asBoolean()).isTrue();
        assertThat(evidence.at("/rollbackSourceDefined").asBoolean()).isTrue();
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/frontendEntrypointSwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/externalProxySwitched").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficEntrypointReady").asBoolean()).isFalse();
        assertThat(evidence.at("/currentEntrypointPreserved").asBoolean()).isTrue();
        assertThat(evidence.at("/status").asText()).isEqualTo("BLOCKED_BY_PRODUCTION_CONFIG_PROVIDER_NOT_CONNECTED");
        assertThat(readiness.toString())
                .doesNotContain("productionProfileBound\":true")
                .doesNotContain("sensitiveConfigExternalized\":true")
                .doesNotContain("environmentVariablesRead\":true")
                .doesNotContain("trafficSwitchApplied\":true");
        assertNoSecrets(readiness);
    }

    @Test
    void productionCentralConfigEvidenceDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-central-config-redaction"));

        String text = readiness.at("/data/productionCentralConfigEvidence").toString()
                + readiness.at("/data/productionCentralConfigPrecheckChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase())
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesProductionCentralConfigProviderBridgeWithoutConnectingProductionProvider() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-central-config-provider"));

        assertThat(readiness.at("/data/productionCentralConfigProviderStatus").asText())
                .isEqualTo("PASS_LOCAL_FILE_PROVIDER_REHEARSAL_NOT_PRODUCTION");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/productionCentralConfigProviderChecks", "LOCAL_CONFIG_PROVIDER_ABSTRACTION_CREATED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigProviderChecks", "LOCAL_CONFIG_SAMPLE_PRESENT", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigProviderChecks", "LOCAL_CONFIG_SAMPLE_JSON_PARSABLE", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigProviderChecks", "CONFIG_DOMAINS_DECLARED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigProviderChecks", "ENTRYPOINT_CONFIG_MATCHES_CUTOVER_SAMPLE", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigProviderChecks", "ROLLBACK_CONFIG_PRESERVED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigProviderChecks", "BUSINESS_PATH_POLICY_PRESERVED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigProviderChecks", "CONFIG_REDACTION_RULES_ENFORCED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigProviderChecks", "CONFIG_DRIFT_SCAN_REUSES_PROVIDER_SNAPSHOT", "PASS", true);
        assertPrecheck(readiness, "/data/productionCentralConfigProviderChecks", "PRODUCTION_PROVIDER_NOT_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCentralConfigProviderChecks", "PRODUCTION_PROFILE_NOT_BOUND", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCentralConfigProviderChecks", "READY_FLAGS_REMAIN_FALSE", "PASS", true);

        JsonNode evidence = readiness.at("/data/productionCentralConfigProviderEvidence");
        assertThat(evidence.at("/readinessMode").asText())
                .isEqualTo("LOCAL_FILE_CONFIG_PROVIDER_REHEARSAL_NOT_PRODUCTION");
        assertThat(evidence.at("/providerType").asText()).isEqualTo("LOCAL_FILE_SAMPLE");
        assertThat(evidence.at("/providerConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/sampleConfigPath").asText())
                .isEqualTo("EXTERNAL_EVIDENCE_REF:CENTRAL_CONFIG_PROVIDER");
        assertThat(evidence.at("/sampleConfigPresent").asBoolean()).isTrue();
        assertThat(evidence.at("/sampleConfigParsed").asBoolean()).isTrue();
        assertThat(evidence.at("/configDomainsTotal").asInt()).isEqualTo(8);
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("http://127.0.0.1:8135");
        assertThat(evidence.at("/currentEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/rollbackEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/businessPathsRemainUnchanged").asBoolean()).isTrue();
        assertThat(evidence.at("/businessPathRewriteAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/productionProfileBound").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveConfigExternalized").asBoolean()).isFalse();
        assertThat(evidence.at("/environmentVariablesRead").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/readyForProduction").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/remainingProductionBlockers").toString())
                .contains("REAL_CENTRAL_CONFIG_PROVIDER_CONNECTED")
                .contains("PRODUCTION_PROFILE_BOUND")
                .contains("SENSITIVE_CONFIG_SOURCE_EXTERNALIZED")
                .contains("EXTERNAL_ENTRYPOINT_CONFIG_APPLIED")
                .contains("PERSISTENT_AUDIT_SINK_CONNECTED")
                .contains("PRODUCTION_TRAFFIC_SWITCH_APPLIED")
                .contains("API_GATEWAY_TRAFFIC_ZERO_PROVEN")
                .contains("ROLLBACK_WINDOW_COMPLETED")
                .contains("USER_RETIREMENT_APPROVAL_GRANTED");
        assertThat(evidence.at("/status").asText())
                .isEqualTo("PASS_LOCAL_FILE_PROVIDER_REHEARSAL_NOT_PRODUCTION");
        assertNoSecrets(readiness);
    }

    @Test
    void productionCentralConfigProviderEvidenceDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-central-config-provider-redaction"));

        assertThat(readiness.at("/data/productionCentralConfigProviderStatus").asText())
                .isEqualTo("PASS_LOCAL_FILE_PROVIDER_REHEARSAL_NOT_PRODUCTION");
        String text = readiness.at("/data/productionCentralConfigProviderEvidence").toString()
                + readiness.at("/data/productionCentralConfigProviderChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase())
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("dsn")
                .doesNotContain("bucket")
                .doesNotContain("topic");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesExternalEntrypointCutoverAdapterWithoutSwitchingTraffic() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-external-entrypoint-cutover-adapter"));

        assertThat(readiness.at("/data/externalEntrypointCutoverPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_EXTERNAL_ENTRYPOINT_CONFIG_NOT_PROVIDED");
        assertThat(readiness.at("/data/productionCentralConfigPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_PRODUCTION_CONFIG_PROVIDER_NOT_CONNECTED");
        assertThat(readiness.at("/data/productionHardeningPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_EXTERNAL_PRODUCTION_PREREQUISITES");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "UNIFIED_BACKEND_TARGET_READY", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "BUSINESS_PATHS_PRESERVED", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "REAL_HTTP_REHEARSAL_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "ROUTE_DRIFT_SCAN_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "ROLLBACK_TARGET_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "SMOKE_EVIDENCE_FORMAT_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "EXTERNAL_ENTRYPOINT_CONFIG_PROVIDED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "EXTERNAL_ENTRYPOINT_TARGETS_UNIFIED_BACKEND", "BLOCKED", true);
        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "CONTROLLED_CUTOVER_WINDOW_APPROVED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "PRODUCTION_TRAFFIC_OBSERVED_ON_UNIFIED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "API_GATEWAY_TRAFFIC_ZERO_PROVEN", "BLOCKED", true);
        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "ROLLBACK_WINDOW_COMPLETED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "CENTRAL_CONFIG_PROVIDER_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "PERSISTENT_AUDIT_SINK_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/externalEntrypointCutoverPrecheckChecks", "USER_RETIREMENT_APPROVAL_GRANTED", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/externalEntrypointCutoverEvidence");
        assertThat(evidence.at("/readinessMode").asText()).isEqualTo("EXTERNAL_CUTOVER_ADAPTER_RECORDED_NOT_SWITCHED");
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("unified-backend:8135");
        assertThat(evidence.at("/currentEntrypoint").asText()).isEqualTo("api-gateway:8125");
        assertThat(evidence.at("/effectiveEntrypoint").asText()).isEqualTo("api-gateway:8125");
        assertThat(evidence.at("/rollbackEntrypoint").asText()).isEqualTo("api-gateway:8125");
        assertThat(evidence.at("/businessPathsRemainUnchanged").asBoolean()).isTrue();
        assertThat(evidence.at("/externalEntrypointConfigProvided").asBoolean()).isFalse();
        assertThat(evidence.at("/externalEntrypointTargetsUnifiedBackend").asBoolean()).isFalse();
        assertThat(evidence.at("/repositoryCutoverConfigApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/controlledCutoverWindowApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficObservedOnUnified").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayTrafficZeroProven").asBoolean()).isFalse();
        assertThat(evidence.at("/rollbackWindowCompleted").asBoolean()).isFalse();
        assertThat(evidence.at("/centralConfigProviderConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/persistentAuditSinkConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayRetirementApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/coreRetirementApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/deletionAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/readyForProduction").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText()).isEqualTo("BLOCKED_BY_EXTERNAL_ENTRYPOINT_CONFIG_NOT_PROVIDED");
        assertThat(evidence.toString())
                .doesNotContain("/api/v1/unified-backend/auth")
                .doesNotContain("trafficSwitchApplied\":true")
                .doesNotContain("deletionAllowed\":true")
                .doesNotContain("externalEntrypointConfigProvided\":true")
                .doesNotContain("externalEntrypointTargetsUnifiedBackend\":true");
        assertNoSecrets(readiness);
    }

    @Test
    void externalEntrypointCutoverEvidenceDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-external-entrypoint-cutover-redaction"));

        assertThat(readiness.at("/data/externalEntrypointCutoverPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_EXTERNAL_ENTRYPOINT_CONFIG_NOT_PROVIDED");
        String text = readiness.at("/data/externalEntrypointCutoverEvidence").toString()
                + readiness.at("/data/externalEntrypointCutoverPrecheckChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase())
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesAuditSinkAdapterRehearsalWithoutConnectingProductionSink() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-audit-sink-adapter-rehearsal"));

        assertThat(readiness.at("/data/auditSinkAdapterRehearsalStatus").asText())
                .isEqualTo("PASS_LOCAL_AUDIT_SINK_REHEARSAL_NOT_PRODUCTION");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "LOCAL_AUDIT_SINK_ADAPTER_CREATED", "PASS", true);
        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "AUDIT_SAMPLE_JSONL_PRESENT", "PASS", true);
        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "AUDIT_SAMPLE_JSONL_PARSEABLE", "PASS", true);
        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "AUDIT_EVENT_SCHEMA_DECLARED", "PASS", true);
        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "AUDIT_EVENT_REQUIRED_FIELDS_PRESENT", "PASS", true);
        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "AUDIT_REQUEST_ID_PROPAGATED", "PASS", true);
        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "AUDIT_ACTOR_TARGET_ACTION_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "AUDIT_WRITE_SMOKE_REHEARSED", "PASS", true);
        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "AUDIT_REPLAY_REHEARSED", "PASS", true);
        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "AUDIT_EXPORT_SUMMARY_REHEARSED", "PASS", true);
        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "AUDIT_RETENTION_POLICY_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "AUDIT_REDACTION_RULES_ENFORCED", "PASS", true);
        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "PRODUCTION_AUDIT_SINK_NOT_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "PRODUCTION_AUDIT_TRAFFIC_NOT_OBSERVED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/auditSinkAdapterRehearsalChecks", "READY_FLAGS_REMAIN_FALSE", "PASS", true);

        JsonNode evidence = readiness.at("/data/auditSinkAdapterRehearsalEvidence");
        assertThat(evidence.at("/readinessMode").asText()).isEqualTo("LOCAL_AUDIT_SINK_ADAPTER_REHEARSAL_NOT_PRODUCTION");
        assertThat(evidence.at("/sinkType").asText()).isEqualTo("LOCAL_FILE_JSONL_SAMPLE");
        assertThat(evidence.at("/sinkConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/sampleEventPath").asText()).isEqualTo("EXTERNAL_EVIDENCE_REF:AUDIT_SINK_EVENTS");
        assertThat(evidence.at("/sampleSchemaPath").asText()).isEqualTo("EXTERNAL_EVIDENCE_REF:AUDIT_SINK_SCHEMA");
        assertThat(evidence.at("/sampleEventsPresent").asBoolean()).isTrue();
        assertThat(evidence.at("/sampleEventsParsed").asBoolean()).isTrue();
        assertThat(evidence.at("/sampleEventsTotal").asInt()).isEqualTo(4);
        assertThat(evidence.at("/writeSmokeRehearsed").asBoolean()).isTrue();
        assertThat(evidence.at("/replayRehearsed").asBoolean()).isTrue();
        assertThat(evidence.at("/exportSummaryRehearsed").asBoolean()).isTrue();
        assertThat(evidence.at("/retentionPolicyRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/auditEventSchemaVersion").asText()).isEqualTo("1.0");
        assertThat(evidence.at("/requiredFieldsTotal").asInt()).isGreaterThanOrEqualTo(17);
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("http://127.0.0.1:8135");
        assertThat(evidence.at("/currentEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/rollbackEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/environmentVariablesRead").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertThat(evidence.at("/productionAuditSinkConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/productionAuditTrafficObserved").asBoolean()).isFalse();
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/readyForProduction").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText()).isEqualTo("PASS_LOCAL_AUDIT_SINK_REHEARSAL_NOT_PRODUCTION");
        assertThat(evidence.at("/remainingProductionBlockers").toString())
                .contains("REAL_PERSISTENT_AUDIT_SINK_CONFIGURED")
                .contains("REAL_AUDIT_WRITE_PATH_CONNECTED")
                .contains("REAL_AUDIT_REPLAY_PATH_CONNECTED")
                .contains("REAL_AUDIT_EXPORT_PATH_CONNECTED")
                .contains("REAL_AUDIT_RETENTION_JOB_CONNECTED")
                .contains("REAL_CENTRAL_CONFIG_PROVIDER_CONNECTED")
                .contains("EXTERNAL_ENTRYPOINT_CONFIG_APPLIED")
                .contains("PRODUCTION_TRAFFIC_SWITCH_APPLIED")
                .contains("API_GATEWAY_TRAFFIC_ZERO_PROVEN")
                .contains("ROLLBACK_WINDOW_COMPLETED")
                .contains("USER_RETIREMENT_APPROVAL_GRANTED");
        assertNoSecrets(readiness);
    }

    @Test
    void auditSinkAdapterEvidenceDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-audit-sink-adapter-redaction"));

        assertThat(readiness.at("/data/auditSinkAdapterRehearsalStatus").asText())
                .isEqualTo("PASS_LOCAL_AUDIT_SINK_REHEARSAL_NOT_PRODUCTION");
        String text = readiness.at("/data/auditSinkAdapterRehearsalEvidence").toString()
                + readiness.at("/data/auditSinkAdapterRehearsalChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase())
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("dsn")
                .doesNotContain("bucket")
                .doesNotContain("topic");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesProductionCutoverRunbookWithoutSwitchingTraffic() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-cutover-runbook"));

        assertThat(readiness.at("/data/productionCutoverRunbookStatus").asText())
                .isEqualTo("PASS_LOCAL_CUTOVER_RUNBOOK_REHEARSAL_NOT_PRODUCTION");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "RUNBOOK_SAMPLE_PRESENT", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "RUNBOOK_SAMPLE_JSON_PARSABLE", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "UNIFIED_BACKEND_CANDIDATE_READY", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "BUSINESS_PATHS_PRESERVED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "ROUTE_DRIFT_SCAN_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "LOCAL_ENTRYPOINT_REHEARSAL_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "LOCAL_CONFIG_PROVIDER_REHEARSAL_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "LOCAL_AUDIT_SINK_REHEARSAL_PASSED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "SMOKE_TARGETS_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "ROLLBACK_COMMANDS_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "CANARY_PLAN_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "OBSERVATION_FIELDS_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "RETIREMENT_ORDER_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "NO_SENSITIVE_VALUES_IN_RUNBOOK", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "EXTERNAL_ENTRYPOINT_CONFIG_NOT_APPLIED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "PRODUCTION_TRAFFIC_NOT_SWITCHED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "API_GATEWAY_TRAFFIC_ZERO_NOT_PROVEN", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "ROLLBACK_WINDOW_NOT_STARTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "USER_RETIREMENT_APPROVAL_NOT_GRANTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverRunbookChecks", "READY_FLAGS_REMAIN_FALSE", "PASS", true);

        JsonNode evidence = readiness.at("/data/productionCutoverRunbookEvidence");
        assertThat(evidence.at("/readinessMode").asText())
                .isEqualTo("LOCAL_PRODUCTION_CUTOVER_RUNBOOK_REHEARSAL_NOT_PRODUCTION");
        assertThat(evidence.at("/sampleRunbookPath").asText())
                .isEqualTo("EXTERNAL_EVIDENCE_REF:PRODUCTION_CUTOVER_RUNBOOK");
        assertThat(evidence.at("/sampleRunbookPresent").asBoolean()).isTrue();
        assertThat(evidence.at("/sampleRunbookParsed").asBoolean()).isTrue();
        assertThat(evidence.at("/sampleRunbookApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/currentEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("http://127.0.0.1:8135");
        assertThat(evidence.at("/rollbackEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/businessPathsRemainUnchanged").asBoolean()).isTrue();
        assertThat(evidence.at("/smokeTargetsTotal").asInt()).isEqualTo(32);
        assertThat(evidence.at("/mavenEntrypointsTotal").asInt()).isEqualTo(1);
        assertThat(evidence.at("/rollbackCommandsRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/canaryPlanRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/observationFieldsRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/localConfigProviderRehearsalPassed").asBoolean()).isTrue();
        assertThat(evidence.at("/localAuditSinkRehearsalPassed").asBoolean()).isTrue();
        assertThat(evidence.at("/externalEntrypointConfigApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficObservedOnUnified").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayTrafficZeroProven").asBoolean()).isFalse();
        assertThat(evidence.at("/rollbackWindowStarted").asBoolean()).isFalse();
        assertThat(evidence.at("/rollbackWindowCompleted").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayRetirementApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/coreRetirementApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/deletionAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/bulkRetirementAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/environmentVariablesRead").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertThat(evidence.at("/readyForProduction").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText())
                .isEqualTo("PASS_LOCAL_CUTOVER_RUNBOOK_REHEARSAL_NOT_PRODUCTION");
        assertThat(evidence.at("/remainingProductionBlockers").toString())
                .contains("REAL_EXTERNAL_ENTRYPOINT_CONFIG_APPLIED")
                .contains("REAL_CENTRAL_CONFIG_PROVIDER_CONNECTED")
                .contains("REAL_PERSISTENT_AUDIT_SINK_CONNECTED")
                .contains("PRODUCTION_TRAFFIC_SWITCH_APPLIED")
                .contains("PRODUCTION_TRAFFIC_OBSERVED_ON_UNIFIED")
                .contains("API_GATEWAY_TRAFFIC_ZERO_PROVEN")
                .contains("ROLLBACK_WINDOW_COMPLETED")
                .contains("USER_RETIREMENT_APPROVAL_GRANTED");
        assertNoSecrets(readiness);
    }

    @Test
    void productionCutoverRunbookEvidenceDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-cutover-runbook-redaction"));

        assertThat(readiness.at("/data/productionCutoverRunbookStatus").asText())
                .isEqualTo("PASS_LOCAL_CUTOVER_RUNBOOK_REHEARSAL_NOT_PRODUCTION");
        String text = readiness.at("/data/productionCutoverRunbookEvidence").toString()
                + readiness.at("/data/productionCutoverRunbookChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase())
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("dsn")
                .doesNotContain("bucket")
                .doesNotContain("topic");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesProductionCutoverApprovalPackageWithoutApprovingTraffic() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-cutover-approval-package"));

        assertThat(readiness.at("/data/productionCutoverApprovalPackageStatus").asText())
                .isEqualTo("PASS_LOCAL_APPROVAL_PACKAGE_REHEARSAL_NOT_PRODUCTION");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "APPROVAL_PACKAGE_SAMPLE_PRESENT", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "APPROVAL_PACKAGE_JSON_PARSABLE", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "EXISTING_LOCAL_EVIDENCE_REFERENCED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "EXTERNAL_PARAMETER_CHECKLIST_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "APPROVAL_ROLES_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "GO_NO_GO_MATRIX_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "OBSERVATION_CHECKLIST_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "ROLLBACK_AUTHORITY_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "RETIREMENT_GATE_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "NO_SENSITIVE_VALUES_IN_APPROVAL_PACKAGE", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "REAL_EXTERNAL_ENTRYPOINT_VALUES_NOT_PROVIDED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "REAL_CENTRAL_CONFIG_PROVIDER_NOT_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "REAL_AUDIT_SINK_NOT_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "PRODUCTION_TRAFFIC_NOT_APPROVED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "ROLLBACK_OPERATOR_NOT_APPROVED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "RETIREMENT_APPROVER_NOT_GRANTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverApprovalPackageChecks", "READY_FLAGS_REMAIN_FALSE", "PASS", true);

        JsonNode evidence = readiness.at("/data/productionCutoverApprovalPackageEvidence");
        assertThat(evidence.at("/readinessMode").asText())
                .isEqualTo("LOCAL_PRODUCTION_CUTOVER_APPROVAL_PACKAGE_REHEARSAL_NOT_PRODUCTION");
        assertThat(evidence.at("/sampleApprovalPackagePath").asText())
                .isEqualTo("EXTERNAL_EVIDENCE_REF:PRODUCTION_CUTOVER_APPROVAL");
        assertThat(evidence.at("/sampleApprovalPackagePresent").asBoolean()).isTrue();
        assertThat(evidence.at("/sampleApprovalPackageParsed").asBoolean()).isTrue();
        assertThat(evidence.at("/approvalPackageApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/requiresUserApprovalBeforeApply").asBoolean()).isTrue();
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("http://127.0.0.1:8135");
        assertThat(evidence.at("/currentEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/rollbackEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/existingEvidenceReferencedTotal").asInt()).isGreaterThanOrEqualTo(7);
        assertThat(evidence.at("/externalParametersTotal").asInt()).isGreaterThanOrEqualTo(10);
        assertThat(evidence.at("/approvalRolesTotal").asInt()).isGreaterThanOrEqualTo(7);
        assertThat(evidence.at("/goNoGoItemsTotal").asInt()).isGreaterThanOrEqualTo(15);
        assertThat(evidence.at("/observationFieldsTotal").asInt()).isGreaterThanOrEqualTo(10);
        assertThat(evidence.at("/verificationCommandsTotal").asInt()).isEqualTo(1);
        assertThat(evidence.at("/externalEntrypointValuesProvided").asBoolean()).isFalse();
        assertThat(evidence.at("/centralConfigProviderConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/productionProfileBound").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveConfigExternalized").asBoolean()).isFalse();
        assertThat(evidence.at("/persistentAuditSinkConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/auditWriteSmokePassed").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/rollbackOperatorApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/retirementApproverGranted").asBoolean()).isFalse();
        assertThat(evidence.at("/deletionAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/bulkRetirementAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/environmentVariablesRead").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertThat(evidence.at("/readyForProduction").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText())
                .isEqualTo("PASS_LOCAL_APPROVAL_PACKAGE_REHEARSAL_NOT_PRODUCTION");
        assertThat(evidence.at("/remainingProductionBlockers").toString())
                .contains("REAL_EXTERNAL_ENTRYPOINT_CONFIG_APPLIED")
                .contains("REAL_CENTRAL_CONFIG_PROVIDER_CONNECTED")
                .contains("REAL_PERSISTENT_AUDIT_SINK_CONNECTED")
                .contains("PRODUCTION_TRAFFIC_SWITCH_APPROVED")
                .contains("PRODUCTION_TRAFFIC_SWITCH_APPLIED")
                .contains("PRODUCTION_TRAFFIC_OBSERVED_ON_UNIFIED")
                .contains("API_GATEWAY_TRAFFIC_ZERO_PROVEN")
                .contains("ROLLBACK_WINDOW_COMPLETED")
                .contains("USER_RETIREMENT_APPROVAL_GRANTED");
        assertNoSecrets(readiness);
    }

    @Test
    void productionCutoverApprovalPackageEvidenceDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-cutover-approval-package-redaction"));

        assertThat(readiness.at("/data/productionCutoverApprovalPackageStatus").asText())
                .isEqualTo("PASS_LOCAL_APPROVAL_PACKAGE_REHEARSAL_NOT_PRODUCTION");
        String text = readiness.at("/data/productionCutoverApprovalPackageEvidence").toString()
                + readiness.at("/data/productionCutoverApprovalPackageChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase())
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("dsn")
                .doesNotContain("bucket")
                .doesNotContain("topic");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesProductionCutoverExternalParameterManifestWithoutApplyingTraffic() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-cutover-external-parameter-manifest"));

        assertThat(readiness.at("/data/productionCutoverExternalParameterManifestStatus").asText())
                .isEqualTo("PASS_REDACTED_EXTERNAL_PARAMETER_MANIFEST_REHEARSAL_NOT_PRODUCTION");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "EXTERNAL_PARAMETER_MANIFEST_SAMPLE_PRESENT", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "EXTERNAL_PARAMETER_MANIFEST_JSON_PARSABLE", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "PARAMETER_GROUPS_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "FRONTEND_ENTRYPOINT_PARAMETER_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "PROXY_UPSTREAM_PARAMETER_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "DEPLOYMENT_ENTRYPOINT_PARAMETER_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "CENTRAL_CONFIG_PROVIDER_PARAMETER_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "PRODUCTION_PROFILE_PARAMETER_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "SENSITIVE_CONFIG_EXTERNALIZATION_PARAMETER_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "AUDIT_SINK_PARAMETER_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "OBSERVABILITY_PARAMETER_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "APPROVAL_REFERENCE_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "ROLLBACK_AUTHORITY_REFERENCE_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "RETIREMENT_APPROVAL_REFERENCE_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "NO_REAL_VALUES_IN_REPOSITORY", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "READY_FLAGS_REMAIN_FALSE", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "REAL_EXTERNAL_ENTRYPOINT_VALUES_NOT_PROVIDED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "REAL_CENTRAL_CONFIG_PROVIDER_NOT_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "REAL_AUDIT_SINK_NOT_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "PRODUCTION_TRAFFIC_NOT_SWITCHED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "API_GATEWAY_TRAFFIC_ZERO_NOT_PROVEN", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverExternalParameterManifestChecks", "RETIREMENT_NOT_APPROVED", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/productionCutoverExternalParameterManifestEvidence");
        assertThat(evidence.at("/readinessMode").asText())
                .isEqualTo("LOCAL_EXTERNAL_PARAMETER_MANIFEST_REHEARSAL_NOT_PRODUCTION");
        assertThat(evidence.at("/sampleManifestPath").asText())
                .isEqualTo("EXTERNAL_EVIDENCE_REF:PRODUCTION_CUTOVER_PARAMETERS");
        assertThat(evidence.at("/sampleManifestPresent").asBoolean()).isTrue();
        assertThat(evidence.at("/sampleManifestParsed").asBoolean()).isTrue();
        assertThat(evidence.at("/manifestApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/realValuesAllowedInRepository").asBoolean()).isFalse();
        assertThat(evidence.at("/requiresExternalSecretStore").asBoolean()).isTrue();
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("http://127.0.0.1:8135");
        assertThat(evidence.at("/currentEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/rollbackEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/parameterGroupsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/parametersTotal").asInt()).isGreaterThanOrEqualTo(20);
        assertThat(evidence.at("/requiredExternalParametersTotal").asInt()).isGreaterThanOrEqualTo(20);
        assertThat(evidence.at("/realValuesProvidedInRepository").asBoolean()).isFalse();
        assertThat(evidence.at("/redactedParametersTotal").asInt()).isGreaterThanOrEqualTo(20);
        assertThat(evidence.at("/approvalPackageReferenced").asBoolean()).isTrue();
        assertThat(evidence.at("/approvalPackageApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/centralConfigProviderConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/productionProfileBound").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveConfigExternalized").asBoolean()).isFalse();
        assertThat(evidence.at("/persistentAuditSinkConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/auditWriteSmokePassed").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficObservedOnUnified").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayTrafficZeroProven").asBoolean()).isFalse();
        assertThat(evidence.at("/rollbackWindowCompleted").asBoolean()).isFalse();
        assertThat(evidence.at("/retirementApproverGranted").asBoolean()).isFalse();
        assertThat(evidence.at("/deletionAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/bulkRetirementAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/environmentVariablesRead").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertThat(evidence.at("/readyForProduction").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText())
                .isEqualTo("PASS_REDACTED_EXTERNAL_PARAMETER_MANIFEST_REHEARSAL_NOT_PRODUCTION");
        assertThat(evidence.at("/remainingProductionBlockers").toString())
                .contains("REAL_EXTERNAL_ENTRYPOINT_CONFIG_VALUES_PROVIDED_OUTSIDE_REPOSITORY")
                .contains("REAL_EXTERNAL_ENTRYPOINT_CONFIG_APPLIED")
                .contains("REAL_CENTRAL_CONFIG_PROVIDER_CONNECTED")
                .contains("REAL_PERSISTENT_AUDIT_SINK_CONNECTED")
                .contains("PRODUCTION_TRAFFIC_SWITCH_APPLIED")
                .contains("API_GATEWAY_TRAFFIC_ZERO_PROVEN")
                .contains("ROLLBACK_WINDOW_COMPLETED")
                .contains("USER_RETIREMENT_APPROVAL_GRANTED");
        assertNoSecrets(readiness);
    }

    @Test
    void productionCutoverExternalParameterManifestEvidenceDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-cutover-external-parameter-manifest-redaction"));

        assertThat(readiness.at("/data/productionCutoverExternalParameterManifestStatus").asText())
                .isEqualTo("PASS_REDACTED_EXTERNAL_PARAMETER_MANIFEST_REHEARSAL_NOT_PRODUCTION");
        String text = readiness.at("/data/productionCutoverExternalParameterManifestEvidence").toString()
                + readiness.at("/data/productionCutoverExternalParameterManifestChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase().replace("requiresexternalsecretstore", ""))
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("dsn")
                .doesNotContain("bucket")
                .doesNotContain("topic");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesProductionCutoverEvidenceConsistencyAuditWithoutApplyingTraffic() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-cutover-evidence-consistency-audit"));

        assertThat(readiness.at("/data/productionCutoverEvidenceConsistencyAuditStatus").asText())
                .isEqualTo("PASS_LOCAL_CUTOVER_EVIDENCE_CONSISTENCY_AUDIT_NOT_PRODUCTION");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "CUTOVER_EVIDENCE_SAMPLES_PRESENT", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "CUTOVER_EVIDENCE_SAMPLES_PARSEABLE", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "CANDIDATE_ENTRYPOINT_CONSISTENT", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "CURRENT_ENTRYPOINT_CONSISTENT", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "ROLLBACK_ENTRYPOINT_CONSISTENT", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "MAVEN_REGRESSION_COMMANDS_CONSISTENT", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "EXTERNAL_PARAMETER_KEYS_REFERENCED_BY_APPROVAL_PACKAGE", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "RUNBOOK_REFERENCES_EXTERNAL_PARAMETER_MANIFEST", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "CENTRAL_CONFIG_KEYS_COVERED_BY_MANIFEST", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "AUDIT_SINK_KEYS_COVERED_BY_MANIFEST", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "OBSERVABILITY_KEYS_COVERED_BY_RUNBOOK_AND_MANIFEST", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "RETIREMENT_AND_ROLLBACK_GATES_CONSISTENT", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "NO_REAL_VALUES_IN_CUTOVER_EVIDENCE", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "READY_FLAGS_REMAIN_FALSE", "PASS", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "REAL_EXTERNAL_VALUES_NOT_IMPORTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "REAL_CENTRAL_CONFIG_PROVIDER_NOT_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "REAL_AUDIT_SINK_NOT_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "PRODUCTION_TRAFFIC_NOT_SWITCHED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "API_GATEWAY_TRAFFIC_ZERO_NOT_PROVEN", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionCutoverEvidenceConsistencyAuditChecks", "RETIREMENT_NOT_APPROVED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "CUTOVER_EVIDENCE_CONSISTENCY_AUDIT_RECORDED", "PASS", true);

        JsonNode evidence = readiness.at("/data/productionCutoverEvidenceConsistencyAuditEvidence");
        assertThat(evidence.at("/readinessMode").asText())
                .isEqualTo("LOCAL_CUTOVER_EVIDENCE_CONSISTENCY_AUDIT_NOT_PRODUCTION");
        assertThat(evidence.at("/auditedSamplePaths").size()).isEqualTo(7);
        assertThat(evidence.at("/auditedSamplePaths").toString())
                .contains("EXTERNAL_EVIDENCE_REF:DEPLOYMENT_ENTRYPOINT_CUTOVER")
                .contains("EXTERNAL_EVIDENCE_REF:CENTRAL_CONFIG_PROVIDER")
                .contains("EXTERNAL_EVIDENCE_REF:AUDIT_SINK_EVENTS")
                .contains("EXTERNAL_EVIDENCE_REF:AUDIT_SINK_SCHEMA")
                .contains("EXTERNAL_EVIDENCE_REF:PRODUCTION_CUTOVER_RUNBOOK")
                .contains("EXTERNAL_EVIDENCE_REF:PRODUCTION_CUTOVER_APPROVAL")
                .contains("EXTERNAL_EVIDENCE_REF:PRODUCTION_CUTOVER_PARAMETERS");
        assertThat(evidence.at("/samplesPresent").asBoolean()).isTrue();
        assertThat(evidence.at("/samplesParsed").asBoolean()).isTrue();
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("http://127.0.0.1:8135");
        assertThat(evidence.at("/currentEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/rollbackEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/externalParameterKeysTotal").asInt()).isGreaterThanOrEqualTo(30);
        assertThat(evidence.at("/approvalPackageExternalParametersTotal").asInt()).isGreaterThanOrEqualTo(10);
        assertThat(evidence.at("/runbookVerificationCommandsTotal").asInt()).isEqualTo(1);
        assertThat(evidence.at("/manifestVerificationCommandsTotal").asInt()).isEqualTo(1);
        assertThat(evidence.at("/missingApprovalParameterKeys")).isEmpty();
        assertThat(evidence.at("/missingManifestParameterKeys")).isEmpty();
        assertThat(evidence.at("/inconsistentEntrypointRefs")).isEmpty();
        assertThat(evidence.at("/inconsistentVerificationCommands")).isEmpty();
        assertThat(evidence.at("/inconsistentBlockers")).isEmpty();
        assertThat(evidence.at("/realValuesProvidedInRepository").asBoolean()).isFalse();
        assertThat(evidence.at("/environmentVariablesRead").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertThat(evidence.at("/readyForProduction").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/remainingProductionBlockers").toString())
                .contains("REAL_EXTERNAL_ENTRYPOINT_CONFIG_VALUES_PROVIDED_OUTSIDE_REPOSITORY")
                .contains("REAL_CENTRAL_CONFIG_PROVIDER_CONNECTED")
                .contains("REAL_PERSISTENT_AUDIT_SINK_CONNECTED")
                .contains("PRODUCTION_TRAFFIC_SWITCH_APPLIED")
                .contains("API_GATEWAY_TRAFFIC_ZERO_PROVEN")
                .contains("ROLLBACK_WINDOW_COMPLETED")
                .contains("USER_RETIREMENT_APPROVAL_GRANTED");
        assertThat(evidence.at("/status").asText())
                .isEqualTo("PASS_LOCAL_CUTOVER_EVIDENCE_CONSISTENCY_AUDIT_NOT_PRODUCTION");
        assertNoSecrets(readiness);
    }

    @Test
    void productionCutoverEvidenceConsistencyAuditDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-cutover-evidence-consistency-redaction"));

        assertThat(readiness.at("/data/productionCutoverEvidenceConsistencyAuditStatus").asText())
                .isEqualTo("PASS_LOCAL_CUTOVER_EVIDENCE_CONSISTENCY_AUDIT_NOT_PRODUCTION");
        String text = readiness.at("/data/productionCutoverEvidenceConsistencyAuditEvidence").toString()
                + readiness.at("/data/productionCutoverEvidenceConsistencyAuditChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase())
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("dsn")
                .doesNotContain("bucket")
                .doesNotContain("topic");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesProductionExternalValueIntakeRehearsalWithoutImportingValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-external-value-intake"));

        assertThat(readiness.at("/data/productionExternalValueIntakeRehearsalStatus").asText())
                .isEqualTo("PASS_EXTERNAL_VALUE_INTAKE_REHEARSAL_NOT_PRODUCTION");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "EXTERNAL_VALUE_INTAKE_SAMPLE_PRESENT", "PASS", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "EXTERNAL_VALUE_INTAKE_SAMPLE_JSON_PARSABLE", "PASS", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "VALUE_GROUPS_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "INTAKE_CHANNELS_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "INJECTION_TARGETS_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "VALIDATION_REFS_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "ROLLBACK_REFS_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "NO_REAL_VALUES_IN_REPOSITORY", "PASS", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "NO_SENSITIVE_VALUES_IN_INTAKE_SAMPLE", "PASS", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "READY_FLAGS_REMAIN_FALSE", "PASS", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "EXTERNAL_VALUE_INTAKE_REHEARSAL_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "REAL_EXTERNAL_VALUES_NOT_PROVIDED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "REAL_ENTRYPOINT_NOT_APPLIED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "REAL_CENTRAL_CONFIG_PROVIDER_NOT_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "REAL_AUDIT_SINK_NOT_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "PRODUCTION_TRAFFIC_NOT_SWITCHED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "API_GATEWAY_TRAFFIC_ZERO_NOT_PROVEN", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "ROLLBACK_WINDOW_NOT_COMPLETED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionExternalValueIntakeRehearsalChecks", "RETIREMENT_NOT_APPROVED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "EXTERNAL_VALUE_INTAKE_REHEARSAL_RECORDED", "PASS", true);

        JsonNode evidence = readiness.at("/data/productionExternalValueIntakeRehearsalEvidence");
        assertThat(evidence.at("/readinessMode").asText())
                .isEqualTo("LOCAL_EXTERNAL_VALUE_INTAKE_REHEARSAL_NOT_PRODUCTION");
        assertThat(evidence.at("/sampleIntakePath").asText())
                .isEqualTo("EXTERNAL_EVIDENCE_REF:PRODUCTION_EXTERNAL_VALUE_INTAKE");
        assertThat(evidence.at("/sampleIntakePresent").asBoolean()).isTrue();
        assertThat(evidence.at("/sampleIntakeParsed").asBoolean()).isTrue();
        assertThat(evidence.at("/intakeApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/realValuesAllowedInRepository").asBoolean()).isFalse();
        assertThat(evidence.at("/requiresExternalSecretStore").asBoolean()).isTrue();
        assertThat(evidence.at("/candidateEntrypointRef").asText()).isEqualTo("LOCAL_SAMPLE_REF:UNIFIED_BACKEND_8135");
        assertThat(evidence.at("/currentEntrypointRef").asText()).isEqualTo("LOCAL_SAMPLE_REF:API_GATEWAY_8125");
        assertThat(evidence.at("/rollbackEntrypointRef").asText()).isEqualTo("LOCAL_SAMPLE_REF:API_GATEWAY_8125");
        assertThat(evidence.at("/valueGroupsTotal").asInt()).isGreaterThanOrEqualTo(7);
        assertThat(evidence.at("/intakeChannelsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/valueItemsTotal").asInt()).isGreaterThanOrEqualTo(14);
        assertThat(evidence.at("/injectionTargetsTotal").asInt()).isGreaterThanOrEqualTo(14);
        assertThat(evidence.at("/validationRefsTotal").asInt()).isGreaterThanOrEqualTo(14);
        assertThat(evidence.at("/rollbackRefsTotal").asInt()).isGreaterThanOrEqualTo(14);
        assertThat(evidence.at("/realValuesProvidedInRepository").asBoolean()).isFalse();
        assertThat(evidence.at("/redactedValuesTotal").asInt()).isGreaterThanOrEqualTo(14);
        assertThat(evidence.at("/centralConfigProviderConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/productionProfileBound").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveConfigExternalized").asBoolean()).isFalse();
        assertThat(evidence.at("/persistentAuditSinkConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/auditWriteSmokePassed").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficObservedOnUnified").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayTrafficZeroProven").asBoolean()).isFalse();
        assertThat(evidence.at("/rollbackWindowCompleted").asBoolean()).isFalse();
        assertThat(evidence.at("/retirementApproverGranted").asBoolean()).isFalse();
        assertThat(evidence.at("/environmentVariablesRead").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertThat(evidence.at("/readyForProduction").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/remainingProductionBlockers").toString())
                .contains("REAL_EXTERNAL_VALUES_PROVIDED_OUTSIDE_REPOSITORY")
                .contains("REAL_CENTRAL_CONFIG_PROVIDER_CONNECTED")
                .contains("REAL_PERSISTENT_AUDIT_SINK_CONNECTED")
                .contains("PRODUCTION_TRAFFIC_SWITCH_APPLIED")
                .contains("API_GATEWAY_TRAFFIC_ZERO_PROVEN")
                .contains("ROLLBACK_WINDOW_COMPLETED")
                .contains("USER_RETIREMENT_APPROVAL_GRANTED");
        assertThat(evidence.at("/status").asText())
                .isEqualTo("PASS_EXTERNAL_VALUE_INTAKE_REHEARSAL_NOT_PRODUCTION");
        assertNoSecrets(readiness);
    }

    @Test
    void productionExternalValueIntakeRehearsalDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-external-value-intake-redaction"));

        assertThat(readiness.at("/data/productionExternalValueIntakeRehearsalStatus").asText())
                .isEqualTo("PASS_EXTERNAL_VALUE_INTAKE_REHEARSAL_NOT_PRODUCTION");
        String text = readiness.at("/data/productionExternalValueIntakeRehearsalEvidence").toString()
                + readiness.at("/data/productionExternalValueIntakeRehearsalChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("Cookie")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("mongodb://")
                .doesNotContain("redis://")
                .doesNotContain("AKIA")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase()
                .replace("requiresexternalsecretstore", "")
                .replace("sensitiveconfigexternalized", "")
                .replace("sensitivevaluesexposed", ""))
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("passwd")
                .doesNotContain("privatekey");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesProductionRuntimeConfigShellWithoutBindingRealRuntime() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-runtime-config-shell"));

        assertThat(readiness.at("/data/productionRuntimeConfigShellStatus").asText())
                .isEqualTo("PASS_PRODUCTION_RUNTIME_CONFIG_SHELL_REHEARSAL_NOT_PRODUCTION");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "PRODUCTION_RUNTIME_SHELL_SAMPLE_PRESENT", "PASS", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "PRODUCTION_RUNTIME_SHELL_SAMPLE_JSON_PARSABLE", "PASS", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "RUNTIME_PROFILE_SLOT_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "CENTRAL_CONFIG_PROVIDER_SLOT_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "SENSITIVE_CONFIG_EXTERNALIZATION_SLOT_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "DEPLOYMENT_ENTRYPOINT_SLOT_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "ROLLBACK_CONFIG_SLOT_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "EXTERNAL_VALUE_INTAKE_REHEARSAL_REFERENCED", "PASS", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "NO_REAL_VALUES_IN_REPOSITORY", "PASS", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "NO_SENSITIVE_VALUES_IN_RUNTIME_SHELL_SAMPLE", "PASS", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "READY_FLAGS_REMAIN_FALSE", "PASS", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "PRODUCTION_RUNTIME_CONFIG_SHELL_REHEARSAL_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "REAL_PRODUCTION_PROFILE_NOT_BOUND", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "REAL_CENTRAL_CONFIG_PROVIDER_NOT_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "REAL_SENSITIVE_CONFIG_NOT_EXTERNALIZED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "REAL_DEPLOYMENT_ENTRYPOINT_NOT_BOUND", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "REAL_ROLLBACK_CONFIG_NOT_BOUND", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "REAL_AUDIT_SINK_NOT_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "PRODUCTION_TRAFFIC_NOT_SWITCHED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "API_GATEWAY_TRAFFIC_ZERO_NOT_PROVEN", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "ROLLBACK_WINDOW_NOT_COMPLETED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionRuntimeConfigShellChecks", "RETIREMENT_NOT_APPROVED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "PRODUCTION_RUNTIME_CONFIG_SHELL_REHEARSAL_RECORDED", "PASS", true);

        JsonNode evidence = readiness.at("/data/productionRuntimeConfigShellEvidence");
        assertThat(evidence.at("/readinessMode").asText())
                .isEqualTo("LOCAL_PRODUCTION_RUNTIME_CONFIG_SHELL_REHEARSAL_NOT_PRODUCTION");
        assertThat(evidence.at("/sampleRuntimeShellPath").asText())
                .isEqualTo("EXTERNAL_EVIDENCE_REF:PRODUCTION_RUNTIME_SHELL");
        assertThat(evidence.at("/sampleRuntimeShellPresent").asBoolean()).isTrue();
        assertThat(evidence.at("/sampleRuntimeShellParsed").asBoolean()).isTrue();
        assertThat(evidence.at("/runtimeShellApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/realValuesAllowedInRepository").asBoolean()).isFalse();
        assertThat(evidence.at("/requiresExternalConfigProvider").asBoolean()).isTrue();
        assertThat(evidence.at("/requiresExternalSecretStore").asBoolean()).isTrue();
        assertThat(evidence.at("/candidateEntrypointRef").asText()).isEqualTo("LOCAL_SAMPLE_REF:UNIFIED_BACKEND_8135");
        assertThat(evidence.at("/currentEntrypointRef").asText()).isEqualTo("LOCAL_SAMPLE_REF:API_GATEWAY_8125");
        assertThat(evidence.at("/rollbackEntrypointRef").asText()).isEqualTo("LOCAL_SAMPLE_REF:API_GATEWAY_8125");
        assertThat(evidence.at("/runtimeProfilesTotal").asInt()).isGreaterThanOrEqualTo(3);
        assertThat(evidence.at("/configProviderBindingsTotal").asInt()).isGreaterThanOrEqualTo(5);
        assertThat(evidence.at("/sensitiveConfigBindingsTotal").asInt()).isGreaterThanOrEqualTo(5);
        assertThat(evidence.at("/deploymentEntrypointBindingsTotal").asInt()).isGreaterThanOrEqualTo(5);
        assertThat(evidence.at("/rollbackConfigBindingsTotal").asInt()).isGreaterThanOrEqualTo(5);
        assertThat(evidence.at("/validationCommandsTotal").asInt()).isEqualTo(1);
        assertThat(evidence.at("/productionProfileBound").asBoolean()).isFalse();
        assertThat(evidence.at("/centralConfigProviderConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveConfigExternalized").asBoolean()).isFalse();
        assertThat(evidence.at("/deploymentEntrypointBound").asBoolean()).isFalse();
        assertThat(evidence.at("/rollbackConfigBound").asBoolean()).isFalse();
        assertThat(evidence.at("/persistentAuditSinkConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/auditWriteSmokePassed").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficObservedOnUnified").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayTrafficZeroProven").asBoolean()).isFalse();
        assertThat(evidence.at("/rollbackWindowCompleted").asBoolean()).isFalse();
        assertThat(evidence.at("/retirementApproverGranted").asBoolean()).isFalse();
        assertThat(evidence.at("/environmentVariablesRead").asBoolean()).isFalse();
        assertThat(evidence.at("/realValuesProvidedInRepository").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertThat(evidence.at("/readyForProduction").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/remainingProductionBlockers").toString())
                .contains("REAL_PRODUCTION_PROFILE_BOUND_OUTSIDE_REPOSITORY")
                .contains("REAL_CENTRAL_CONFIG_PROVIDER_CONNECTED")
                .contains("REAL_SENSITIVE_CONFIG_SOURCE_EXTERNALIZED")
                .contains("REAL_DEPLOYMENT_ENTRYPOINT_BOUND")
                .contains("REAL_ROLLBACK_CONFIG_BOUND")
                .contains("REAL_PERSISTENT_AUDIT_SINK_CONNECTED")
                .contains("REAL_AUDIT_WRITE_SMOKE_PASSED")
                .contains("PRODUCTION_TRAFFIC_SWITCH_APPLIED")
                .contains("PRODUCTION_TRAFFIC_OBSERVED_ON_UNIFIED")
                .contains("API_GATEWAY_TRAFFIC_ZERO_PROVEN")
                .contains("ROLLBACK_WINDOW_COMPLETED")
                .contains("USER_RETIREMENT_APPROVAL_GRANTED");
        assertThat(evidence.at("/status").asText())
                .isEqualTo("PASS_PRODUCTION_RUNTIME_CONFIG_SHELL_REHEARSAL_NOT_PRODUCTION");
        assertNoSecrets(readiness);
    }

    @Test
    void productionRuntimeConfigShellDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-runtime-config-shell-redaction"));

        assertThat(readiness.at("/data/productionRuntimeConfigShellStatus").asText())
                .isEqualTo("PASS_PRODUCTION_RUNTIME_CONFIG_SHELL_REHEARSAL_NOT_PRODUCTION");
        String text = readiness.at("/data/productionRuntimeConfigShellEvidence").toString()
                + readiness.at("/data/productionRuntimeConfigShellChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("Cookie")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("mongodb://")
                .doesNotContain("redis://")
                .doesNotContain("AKIA")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase()
                .replace("requiresexternalconfigprovider", "")
                .replace("requiresexternalsecretstore", "")
                .replace("sensitiveconfigexternalized", "")
                .replace("sensitivevaluesexposed", ""))
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("passwd")
                .doesNotContain("privatekey");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesProductionAuditObservabilitySmokeWithoutConnectingProductionPlatforms() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-audit-observability-smoke"));

        assertThat(readiness.at("/data/productionAuditObservabilitySmokeStatus").asText())
                .isEqualTo("PASS_PRODUCTION_AUDIT_OBSERVABILITY_SMOKE_REHEARSAL_NOT_PRODUCTION");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        for (String check : List.of(
                "AUDIT_OBSERVABILITY_SMOKE_SAMPLE_PRESENT",
                "AUDIT_OBSERVABILITY_SMOKE_SAMPLE_JSON_PARSABLE",
                "RUNTIME_CONFIG_SHELL_REHEARSAL_REFERENCED",
                "AUDIT_SINK_BINDING_RECORDED",
                "AUDIT_EVENT_SCHEMA_RECORDED",
                "REQUEST_ID_PROPAGATION_RECORDED",
                "AUDIT_WRITE_SMOKE_REFERENCE_RECORDED",
                "AUDIT_REPLAY_EXPORT_RETENTION_RECORDED",
                "HTTP_SMOKE_OBSERVATION_RECORDED",
                "ERROR_RATE_OBSERVATION_RECORDED",
                "LATENCY_OBSERVATION_RECORDED",
                "BUSINESS_CODE_OBSERVATION_RECORDED",
                "TRACE_CORRELATION_RECORDED",
                "DASHBOARD_AND_ALERT_REFERENCES_RECORDED",
                "NO_SENSITIVE_VALUES_IN_AUDIT_OBSERVABILITY_SAMPLE",
                "READY_FLAGS_REMAIN_FALSE",
                "PRODUCTION_AUDIT_OBSERVABILITY_SMOKE_REHEARSAL_RECORDED")) {
            assertPrecheck(readiness, "/data/productionAuditObservabilitySmokeChecks", check, "PASS", true);
        }
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "PRODUCTION_AUDIT_OBSERVABILITY_SMOKE_REHEARSAL_RECORDED", "PASS", true);

        JsonNode evidence = readiness.at("/data/productionAuditObservabilitySmokeEvidence");
        assertThat(evidence.at("/readinessMode").asText())
                .isEqualTo("LOCAL_PRODUCTION_AUDIT_OBSERVABILITY_SMOKE_REHEARSAL_NOT_PRODUCTION");
        assertThat(evidence.at("/sampleAuditObservabilitySmokePath").asText())
                .isEqualTo("EXTERNAL_EVIDENCE_REF:PRODUCTION_AUDIT_OBSERVABILITY");
        assertThat(evidence.at("/sampleAuditObservabilitySmokePresent").asBoolean()).isTrue();
        assertThat(evidence.at("/sampleAuditObservabilitySmokeParsed").asBoolean()).isTrue();
        assertThat(evidence.at("/runtimeConfigShellSampleRef").asText())
                .isEqualTo("EXTERNAL_EVIDENCE_REF:PRODUCTION_RUNTIME_SHELL");
        assertThat(evidence.at("/runtimeConfigShellStatusRequired").asText())
                .isEqualTo("PASS_PRODUCTION_RUNTIME_CONFIG_SHELL_REHEARSAL_NOT_PRODUCTION");
        assertThat(evidence.at("/auditSinkBindingRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/auditEventSchemaRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/requestIdPropagationRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/auditWriteSmokeReferenceRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/auditReplayExportRetentionRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/httpSmokeObservationRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/errorRateObservationRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/latencyObservationRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/businessCodeObservationRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/traceCorrelationRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/dashboardReferencesRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/alertReferencesRecorded").asBoolean()).isTrue();
        assertThat(evidence.at("/sampleAuditSmokeTargetsTotal").asInt()).isGreaterThanOrEqualTo(10);
        assertThat(evidence.at("/sampleObservabilitySignalsTotal").asInt()).isGreaterThanOrEqualTo(12);
        assertThat(evidence.at("/sampleDashboardRefsTotal").asInt()).isGreaterThanOrEqualTo(8);
        assertThat(evidence.at("/sampleAlertRefsTotal").asInt()).isGreaterThanOrEqualTo(8);
        assertThat(evidence.at("/sampleRollbackRefsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/realValuesProvidedInRepository").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText())
                .isEqualTo("PASS_PRODUCTION_AUDIT_OBSERVABILITY_SMOKE_REHEARSAL_NOT_PRODUCTION");
        assertNoSecrets(readiness);
    }

    @Test
    void productionAuditObservabilitySmokeKeepsRealProductionBlockersBlocked() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-audit-observability-smoke-blockers"));

        for (String check : List.of(
                "REAL_PERSISTENT_AUDIT_SINK_NOT_CONNECTED",
                "REAL_AUDIT_WRITE_PATH_NOT_CONNECTED",
                "REAL_AUDIT_WRITE_SMOKE_NOT_PASSED",
                "REAL_AUDIT_REPLAY_EXPORT_RETENTION_NOT_CONNECTED",
                "REAL_OBSERVABILITY_PLATFORM_NOT_CONNECTED",
                "REAL_DASHBOARD_NOT_CONNECTED",
                "REAL_ALERTING_NOT_CONNECTED",
                "REAL_TRACE_PIPELINE_NOT_CONNECTED",
                "PRODUCTION_TRAFFIC_NOT_SWITCHED",
                "PRODUCTION_TRAFFIC_NOT_OBSERVED_ON_UNIFIED",
                "API_GATEWAY_TRAFFIC_ZERO_NOT_PROVEN",
                "ROLLBACK_WINDOW_NOT_COMPLETED",
                "RETIREMENT_NOT_APPROVED")) {
            assertPrecheck(readiness, "/data/productionAuditObservabilitySmokeChecks", check, "BLOCKED", true);
        }

        JsonNode evidence = readiness.at("/data/productionAuditObservabilitySmokeEvidence");
        for (String field : List.of(
                "persistentAuditSinkConnected",
                "auditWritePathConnected",
                "auditWriteSmokePassed",
                "auditReplayPathConnected",
                "auditExportPathConnected",
                "auditRetentionJobConnected",
                "observabilityPlatformConnected",
                "dashboardConnected",
                "alertingConnected",
                "tracePipelineConnected",
                "environmentVariablesRead",
                "productionTrafficObservedOnUnified",
                "apiGatewayTrafficZeroProven",
                "rollbackWindowCompleted",
                "retirementApproverGranted",
                "realValuesProvidedInRepository",
                "sensitiveValuesExposed",
                "readyForProduction",
                "readyToReplaceGateway")) {
            assertThat(evidence.at("/" + field).asBoolean()).as(field).isFalse();
        }
        assertThat(evidence.at("/remainingProductionBlockers").toString())
                .contains("REAL_PERSISTENT_AUDIT_SINK_CONNECTED")
                .contains("REAL_AUDIT_WRITE_PATH_CONNECTED")
                .contains("REAL_AUDIT_WRITE_SMOKE_PASSED")
                .contains("REAL_OBSERVABILITY_PLATFORM_CONNECTED")
                .contains("REAL_DASHBOARD_CONNECTED")
                .contains("REAL_ALERTING_CONNECTED")
                .contains("REAL_TRACE_PIPELINE_CONNECTED")
                .contains("PRODUCTION_TRAFFIC_SWITCH_APPLIED")
                .contains("API_GATEWAY_TRAFFIC_ZERO_PROVEN")
                .contains("ROLLBACK_WINDOW_COMPLETED")
                .contains("USER_RETIREMENT_APPROVAL_GRANTED");
    }

    @Test
    void productionAuditObservabilitySmokeDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-audit-observability-smoke-redaction"));

        String text = readiness.at("/data/productionAuditObservabilitySmokeEvidence").toString()
                + readiness.at("/data/productionAuditObservabilitySmokeChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("Cookie")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("mongodb://")
                .doesNotContain("redis://")
                .doesNotContain("AKIA")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase()
                .replace("auditobservabilitysmoke", "")
                .replace("sensitivevaluesexposed", ""))
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("passwd")
                .doesNotContain("pwd")
                .doesNotContain("privatekey")
                .doesNotContain("dsn")
                .doesNotContain("bucket")
                .doesNotContain("topic");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesControlledCutoverReceiptGateWithoutFakingProductionTraffic() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-controlled-cutover-receipt-gate"));

        assertThat(readiness.at("/data/productionControlledCutoverStatus").asText())
                .isEqualTo("BLOCKED_BY_REAL_CUTOVER_RECEIPT_NOT_PROVIDED");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        for (String check : List.of(
                "CONTROLLED_CUTOVER_RECEIPT_SAMPLE_PRESENT",
                "CONTROLLED_CUTOVER_RECEIPT_SAMPLE_JSON_PARSABLE",
                "RUNTIME_CONFIG_SHELL_REHEARSAL_REFERENCED",
                "AUDIT_OBSERVABILITY_SMOKE_REHEARSAL_REFERENCED",
                "EXTERNAL_VALUE_INTAKE_REHEARSAL_REFERENCED",
                "APPROVAL_REFS_RECORDED",
                "TRAFFIC_PLAN_RECORDED",
                "SMOKE_REFS_RECORDED",
                "AUDIT_REFS_RECORDED",
                "OBSERVABILITY_REFS_RECORDED",
                "ROLLBACK_WINDOW_REFS_RECORDED",
                "OLD_ENTRYPOINT_PROTECTION_RECORDED",
                "NO_REAL_VALUES_IN_REPOSITORY",
                "NO_SENSITIVE_VALUES_IN_CONTROLLED_CUTOVER_RECEIPT",
                "READY_FLAGS_REMAIN_FALSE",
                "CONTROLLED_CUTOVER_RECEIPT_GATE_RECORDED")) {
            assertPrecheck(readiness, "/data/productionControlledCutoverChecks", check, "PASS", true);
        }
        for (String check : List.of(
                "REAL_CUTOVER_RECEIPT_NOT_PROVIDED",
                "REAL_ENTRYPOINT_NOT_APPLIED",
                "PRODUCTION_TRAFFIC_NOT_OBSERVED_ON_UNIFIED",
                "REAL_AUDIT_WRITE_SMOKE_NOT_PASSED",
                "REAL_DASHBOARD_NOT_VERIFIED",
                "REAL_ALERTING_NOT_VERIFIED",
                "REAL_TRACE_PIPELINE_NOT_VERIFIED",
                "ROLLBACK_WINDOW_NOT_COMPLETED",
                "API_GATEWAY_TRAFFIC_ZERO_NOT_PROVEN",
                "RETIREMENT_NOT_APPROVED",
                "OLD_ENTRYPOINTS_NOT_IN_RETIREMENT_ROUND")) {
            assertPrecheck(readiness, "/data/productionControlledCutoverChecks", check, "BLOCKED", true);
        }
        assertPrecheck(readiness, "/data/productionHardeningPrecheckChecks", "CONTROLLED_CUTOVER_RECEIPT_GATE_RECORDED", "PASS", true);

        JsonNode evidence = readiness.at("/data/productionControlledCutoverEvidence");
        assertThat(evidence.at("/readinessMode").asText())
                .isEqualTo("LOCAL_CONTROLLED_CUTOVER_RECEIPT_GATE_NOT_PRODUCTION");
        assertThat(evidence.at("/receiptPath").asText())
                .isEqualTo("EXTERNAL_EVIDENCE_REF:PRODUCTION_CONTROLLED_CUTOVER_RECEIPT");
        assertThat(evidence.at("/receiptPresent").asBoolean()).isTrue();
        assertThat(evidence.at("/receiptParsed").asBoolean()).isTrue();
        assertThat(evidence.at("/receiptApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/realValuesAllowedInRepository").asBoolean()).isFalse();
        assertThat(evidence.at("/candidateEntrypointRef").asText()).isEqualTo("LOCAL_SAMPLE_REF:UNIFIED_BACKEND_8135");
        assertThat(evidence.at("/previousEntrypointRef").asText()).isEqualTo("LOCAL_SAMPLE_REF:API_GATEWAY_8125");
        assertThat(evidence.at("/rollbackEntrypointRef").asText()).isEqualTo("LOCAL_SAMPLE_REF:API_GATEWAY_8125");
        assertThat(evidence.at("/approvalRefsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/runtimePrerequisiteRefsTotal").asInt()).isGreaterThanOrEqualTo(7);
        assertThat(evidence.at("/trafficStagesTotal").asInt()).isGreaterThanOrEqualTo(5);
        assertThat(evidence.at("/smokeRefsTotal").asInt()).isGreaterThanOrEqualTo(14);
        assertThat(evidence.at("/auditRefsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/observabilityRefsTotal").asInt()).isGreaterThanOrEqualTo(10);
        assertThat(evidence.at("/rollbackWindowRefsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/apiGatewayTrafficRefsTotal").asInt()).isGreaterThanOrEqualTo(2);
        assertThat(evidence.at("/cutoverExecutionRefsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/finalTrafficWeightPercent").asInt()).isZero();
        for (String field : List.of(
                "productionTrafficObservedOnUnified",
                "apiGatewayTrafficZeroProven",
                "rollbackWindowCompleted",
                "persistentAuditSinkConnected",
                "auditWriteSmokePassed",
                "observabilityPlatformConnected",
                "dashboardConnected",
                "alertingConnected",
                "tracePipelineConnected",
                "environmentVariablesRead",
                "sensitiveValuesExposed",
                "readyForProduction",
                "readyToReplaceGateway",
                "readyToRetireOldEntrypoints")) {
            assertThat(evidence.at("/" + field).asBoolean()).as(field).isFalse();
        }
        assertThat(evidence.at("/oldEntrypointsPreserved").asBoolean()).isTrue();
        assertThat(evidence.at("/nodeDaemonOutOfRepository").asBoolean()).isTrue();
        assertThat(evidence.at("/remainingBlockers").toString())
                .contains("REAL_CUTOVER_RECEIPT_PROVIDED_OUTSIDE_REPOSITORY")
                .contains("PRODUCTION_TRAFFIC_OBSERVED_ON_UNIFIED")
                .contains("REAL_AUDIT_WRITE_SMOKE_PASSED")
                .contains("ROLLBACK_WINDOW_COMPLETED")
                .contains("USER_RETIREMENT_APPROVAL_GRANTED");
        assertThat(evidence.at("/status").asText())
                .isEqualTo("BLOCKED_BY_REAL_CUTOVER_RECEIPT_NOT_PROVIDED");
        assertNoSecrets(readiness);
    }

    @Test
    void controlledCutoverReceiptDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-controlled-cutover-redaction"));

        String text = readiness.at("/data/productionControlledCutoverEvidence").toString()
                + readiness.at("/data/productionControlledCutoverChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("Cookie")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("mongodb://")
                .doesNotContain("redis://")
                .doesNotContain("AKIA")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa")
                .doesNotContain("http://")
                .doesNotContain("https://");
        assertThat(text.toLowerCase()
                .replace("productioncontrolledcutover", "")
                .replace("controlledcutover", "")
                .replace("sensitivevaluesexposed", ""))
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("passwd")
                .doesNotContain("pwd")
                .doesNotContain("privatekey")
                .doesNotContain("dsn")
                .doesNotContain("bucket")
                .doesNotContain("topic");
        assertNoSecrets(readiness);
    }

    @Test
    void controlledCutoverKeepsOldEntrypointsProtected() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-controlled-cutover-old-entrypoints"));

        assertThat(readiness.at("/data/productionControlledCutoverEvidence/oldEntrypointsPreserved").asBoolean()).isTrue();
        assertThat(readiness.at("/data/productionControlledCutoverEvidence/readyToRetireOldEntrypoints").asBoolean()).isFalse();
        assertThat(readiness.at("/data/apiGatewayRetirementPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_TRAFFIC_NOT_SWITCHED");
        assertThat(readiness.at("/data/coreEntrypointRetirementPrecheckStatus").asText())
                .isEqualTo("PASS_LOCAL_CORE_MAVEN_ENTRYPOINTS_RETIRED_UNIFIED_MODULES_PRESERVED");
        assertThat(readiness.at("/data/readyToRetireBusinessCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireAdmissionCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireEngagementCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireOpsCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetirePortalCore").asBoolean()).isFalse();
        assertCoreModuleSourcesMovedIntoUnifiedBackend();
        assertThat(Files.exists(Path.of("../api-gateway-service/pom.xml"))).isFalse();
        assertThat(Files.exists(Path.of("../node-daemon-service"))).isFalse();
    }

    @Test
    void controlledCutoverCanRepresentAppliedExternalReceiptWithoutApprovingRetirement() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-controlled-cutover-applied-receipt-shape"));

        assertThat(readiness.at("/data/productionControlledCutoverEvidence/receiptPath").asText())
                .isEqualTo("EXTERNAL_EVIDENCE_REF:PRODUCTION_CONTROLLED_CUTOVER_RECEIPT");
        assertThat(readiness.at("/data/productionControlledCutoverStatus").asText())
                .isEqualTo("BLOCKED_BY_REAL_CUTOVER_RECEIPT_NOT_PROVIDED");
        assertThat(readiness.at("/data/productionControlledCutoverEvidence/readyToRetireOldEntrypoints").asBoolean()).isFalse();
        assertThat(readiness.at("/data/replacementDecision/canRetireApiGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/replacementDecision/canRetireIndependentCoreEntrypoints").asBoolean()).isFalse();
    }

    @Test
    void exposesApiGatewayControlledRetirementGateWithoutDeletingGateway() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-api-gateway-controlled-retirement"));

        assertThat(readiness.at("/data/apiGatewayControlledRetirementStatus").asText())
                .isEqualTo("BLOCKED_BY_API_GATEWAY_RETIREMENT_RECEIPT_NOT_PROVIDED");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/apiGatewayRetirementPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_TRAFFIC_NOT_SWITCHED");

        for (String check : List.of(
                "API_GATEWAY_RETIREMENT_RECEIPT_SAMPLE_PRESENT",
                "API_GATEWAY_RETIREMENT_RECEIPT_SAMPLE_JSON_PARSABLE",
                "CONTROLLED_CUTOVER_RECEIPT_REFERENCED",
                "GATEWAY_SELF_APIS_PRESERVED_IN_UNIFIED",
                "BUSINESS_PATHS_UNCHANGED",
                "CORE_MODULE_SOURCES_PRESERVED",
                "NODE_DAEMON_OUT_OF_REPOSITORY",
                "DELETE_LIST_RECORDED",
                "NO_REAL_VALUES_IN_API_GATEWAY_RETIREMENT_RECEIPT",
                "NO_SENSITIVE_VALUES_IN_API_GATEWAY_RETIREMENT_RECEIPT",
                "READY_FLAGS_REMAIN_FALSE")) {
            assertPrecheck(readiness, "/data/apiGatewayControlledRetirementChecks", check, "PASS", true);
        }
        for (String check : List.of(
                "RETIREMENT_RECEIPT_NOT_PROVIDED",
                "PRODUCTION_TRAFFIC_NOT_OBSERVED_ON_UNIFIED",
                "API_GATEWAY_TRAFFIC_ZERO_NOT_PROVEN",
                "ROLLBACK_WINDOW_NOT_COMPLETED",
                "REAL_AUDIT_WRITE_SMOKE_NOT_PASSED",
                "DASHBOARD_ALERT_TRACE_NOT_VERIFIED",
                "RETIREMENT_APPROVAL_NOT_GRANTED",
                "DELETE_LIST_NOT_APPROVED",
                "GATEWAY_SELF_API_PARITY_NOT_PROVEN_WITH_REAL_RECEIPT",
                "UNIFIED_BACKEND_FULL_REGRESSION_NOT_RECORDED",
                "CORE_ENTRYPOINT_REGRESSION_NOT_RECORDED",
                "ROLLBACK_PLAN_NOT_REVALIDATED",
                "BULK_DELETE_FORBIDDEN")) {
            assertPrecheck(readiness, "/data/apiGatewayControlledRetirementChecks", check, "BLOCKED", true);
        }

        JsonNode evidence = readiness.at("/data/apiGatewayControlledRetirementEvidence");
        assertThat(evidence.at("/readinessMode").asText())
                .isEqualTo("LOCAL_API_GATEWAY_RETIREMENT_RECEIPT_GATE_NOT_PRODUCTION");
        assertThat(evidence.at("/receiptPath").asText())
                .isEqualTo("EXTERNAL_EVIDENCE_REF:API_GATEWAY_RETIREMENT_RECEIPT");
        assertThat(evidence.at("/receiptPresent").asBoolean()).isTrue();
        assertThat(evidence.at("/receiptParsed").asBoolean()).isTrue();
        assertThat(evidence.at("/retirementApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/deleteListApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/realValuesAllowedInRepository").asBoolean()).isFalse();
        assertThat(evidence.at("/candidateEntrypointRef").asText()).isEqualTo("LOCAL_SAMPLE_REF:UNIFIED_BACKEND_8135");
        assertThat(evidence.at("/retiredEntrypointRef").asText()).isEqualTo("LOCAL_SAMPLE_REF:API_GATEWAY_8125");
        assertThat(evidence.at("/rollbackEntrypointRefs").toString())
                .contains("LOCAL_SAMPLE_REF:API_GATEWAY_8125")
                .contains("LOCAL_SAMPLE_REF:BUSINESS_CORE_8130")
                .contains("LOCAL_SAMPLE_REF:PORTAL_CORE_8134");
        assertThat(evidence.at("/controlledCutoverRefsTotal").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(evidence.at("/approvalRefsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/trafficZeroRefsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/observabilityRefsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/auditRefsTotal").asInt()).isGreaterThanOrEqualTo(4);
        assertThat(evidence.at("/rollbackWindowRefsTotal").asInt()).isGreaterThanOrEqualTo(4);
        assertThat(evidence.at("/gatewaySelfApiParityRefsTotal").asInt()).isGreaterThanOrEqualTo(10);
        assertThat(evidence.at("/deleteListItemsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/deletedFilesTotal").asInt()).isZero();
        assertPrecheck(readiness, "/data/apiGatewayControlledRetirementChecks", "UNIFIED_BACKEND_SELF_HOSTS_GATEWAY_SOURCE", "PASS", true);
        assertThat(evidence.at("/remainingGatewayPackageRefs").asInt()).isZero();
        assertThat(evidence.at("/unifiedBuildHelperStillReferencesApiGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayPomStillPresent").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayServiceDirectoryStillPresent").asBoolean()).isFalse();
        assertThat(evidence.at("/coreEntrypointsPreserved").asBoolean()).isTrue();
        for (String field : List.of(
                "readyToRetireBusinessCore",
                "readyToRetireAdmissionCore",
                "readyToRetireEngagementCore",
                "readyToRetireOpsCore",
                "readyToRetirePortalCore",
                "bulkDeleteAllowed",
                "environmentVariablesRead",
                "sensitiveValuesExposed")) {
            assertThat(evidence.at("/" + field).asBoolean()).as(field).isFalse();
        }
        assertThat(evidence.at("/remainingBlockers").toString())
                .contains("REAL_API_GATEWAY_RETIREMENT_RECEIPT_PROVIDED_OUTSIDE_REPOSITORY")
                .contains("API_GATEWAY_TRAFFIC_ZERO_PROVEN")
                .contains("DELETE_LIST_APPROVED_BY_USER")
                .contains("GATEWAY_SELF_API_PARITY_NOT_PROVEN_WITH_REAL_RECEIPT")
                .contains("UNIFIED_BACKEND_FULL_REGRESSION_NOT_RECORDED")
                .contains("CORE_ENTRYPOINT_REGRESSION_NOT_RECORDED")
                .contains("ROLLBACK_PLAN_NOT_REVALIDATED")
                .contains("BULK_DELETE_FORBIDDEN");
        assertThat(evidence.at("/remainingBlockers").toString())
                .doesNotContain("GATEWAY_SELF_API_PARITY_PROVEN_WITH_REAL_RECEIPT")
                .doesNotContain("UNIFIED_BACKEND_FULL_REGRESSION_RECORDED")
                .doesNotContain("CORE_ENTRYPOINT_REGRESSION_RECORDED")
                .doesNotContain("ROLLBACK_PLAN_REVALIDATED");
        assertThat(evidence.at("/status").asText())
                .isEqualTo("BLOCKED_BY_API_GATEWAY_RETIREMENT_RECEIPT_NOT_PROVIDED");
        assertNoSecrets(readiness);
    }

    @Test
    void apiGatewayRetirementDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-api-gateway-retirement-redaction"));

        String text = readiness.at("/data/apiGatewayControlledRetirementEvidence").toString()
                + readiness.at("/data/apiGatewayControlledRetirementChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("Cookie")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("mongodb://")
                .doesNotContain("redis://")
                .doesNotContain("AKIA")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa")
                .doesNotContain("http://")
                .doesNotContain("https://");
        assertThat(text.toLowerCase()
                .replace("apigatewaycontrolledretirement", "")
                .replace("controlledretirement", "")
                .replace("sensitivevaluesexposed", "")
                .replace("retirement", ""))
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("passwd")
                .doesNotContain("pwd")
                .doesNotContain("privatekey")
                .doesNotContain("dsn")
                .doesNotContain("bucket")
                .doesNotContain("topic");
        assertNoSecrets(readiness);
    }

    @Test
    void apiGatewayRetirementKeepsCoreEntrypointsProtected() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-api-gateway-retirement-core-protection"));

        JsonNode evidence = readiness.at("/data/apiGatewayControlledRetirementEvidence");
        assertThat(evidence.at("/coreEntrypointsPreserved").asBoolean()).isTrue();
        assertThat(evidence.at("/bulkDeleteAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetireBusinessCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetireAdmissionCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetireEngagementCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetireOpsCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetirePortalCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/coreEntrypointRetirementPrecheckStatus").asText())
                .isEqualTo("PASS_LOCAL_CORE_MAVEN_ENTRYPOINTS_RETIRED_UNIFIED_MODULES_PRESERVED");
        assertCoreModuleSourcesMovedIntoUnifiedBackend();
        assertThat(Files.exists(Path.of("../api-gateway-service/pom.xml"))).isFalse();
        assertThat(Files.exists(Path.of("../node-daemon-service"))).isFalse();
    }

    @Test
    void unifiedBackendPreservesGatewaySelfApisBeforeApiGatewayRetirement() throws Exception {
        assertThat(performJson(get("/api/v1/gateway/health")
                .header("X-Request-Id", "req-unified-gateway-health")).at("/data/service").asText())
                .isEqualTo("api-gateway");
        assertThat(performJson(get("/api/v1/gateway/admin/ops/summary")
                .header("Authorization", "Bearer owner-token")).at("/data/service").asText())
                .isEqualTo("api-gateway");
        JsonNode topology = performJson(get("/api/v1/gateway/admin/runtime-topology")
                .header("Authorization", "Bearer owner-token"));
        assertThat(topology.at("/data/deploymentMode").asText())
                .isEqualTo("LOCAL_API_GATEWAY_ENTRYPOINT_RETIRED");
        assertThat(topology.at("/data/currentEntrypoints").toString())
                .contains("unified-backend")
                .contains("UNIFIED_GATEWAY_ENTRYPOINT")
                .doesNotContain("backend/api-gateway-service");
        assertThat(performJson(get("/api/v1/gateway/admin/routes?pageSize=100")
                .header("Authorization", "Bearer owner-token")).at("/data/items").size())
                .isGreaterThanOrEqualTo(25);
        assertThat(performJson(get("/api/v1/gateway/admin/upstreams?pageSize=100")
                .header("Authorization", "Bearer owner-token")).at("/data/items").size())
                .isGreaterThanOrEqualTo(25);
        assertThat(performJson(get("/api/v1/gateway/admin/request-logs")
                .header("Authorization", "Bearer owner-token")).at("/data/items").isArray()).isTrue();
    }

    @Test
    void unifiedBackendSelfHostsGatewaySourceBeforeApiGatewayRetirement() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-api-gateway-retirement-build-helper"));
        String pom = Files.readString(Path.of("pom.xml"));

        assertThat(pom).doesNotContain("../api-gateway-service/src/main/java");
        assertThat(readiness.at("/data/apiGatewayControlledRetirementStatus").asText())
                .isEqualTo("BLOCKED_BY_API_GATEWAY_RETIREMENT_RECEIPT_NOT_PROVIDED");
        assertPrecheck(readiness, "/data/apiGatewayControlledRetirementChecks", "UNIFIED_BACKEND_SELF_HOSTS_GATEWAY_SOURCE", "PASS", true);
        assertThat(readiness.at("/data/apiGatewayControlledRetirementEvidence/unifiedBuildHelperStillReferencesApiGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/apiGatewayControlledRetirementEvidence/apiGatewayPomStillPresent").asBoolean()).isFalse();
        assertThat(readiness.at("/data/apiGatewayControlledRetirementEvidence/apiGatewayServiceDirectoryStillPresent").asBoolean()).isFalse();
        assertThat(readiness.at("/data/apiGatewayControlledRetirementEvidence/deletedFilesTotal").asInt()).isZero();
    }

    @Test
    void apiGatewayRetirementGateIsDocumentedAcrossOperationalHandbooks() throws Exception {
        Map<String, String> docs = Map.of(
                "contracts-overview", Files.readString(Path.of("../docs/api-reference.md")),
                "api-reference", Files.readString(Path.of("../docs/api-reference.md")),
                "frontend-api-handbook", Files.readString(Path.of("../docs/api-reference.md")),
                "frontend-development-guide", Files.readString(Path.of("../docs/system-design.md")),
                "system-design", Files.readString(Path.of("../docs/system-design.md"))
        );

        docs.forEach((name, text) -> assertThat(text)
                .as(name)
                .contains("apiGatewayControlledRetirementStatus")
                .contains("BLOCKED_BY_API_GATEWAY_RETIREMENT_RECEIPT_NOT_PROVIDED")
                .contains("EXTERNAL_EVIDENCE_REF:API_GATEWAY_RETIREMENT_RECEIPT")
                .contains("api-gateway-service")
                .contains("backend:8135"));

        assertThat(docs.get("api-reference")
                + docs.get("system-design")
                + docs.get("frontend-api-handbook")
                + docs.get("frontend-development-guide"))
                .contains("readyToRetireBusinessCore=false")
                .contains("readyToRetireAdmissionCore=false")
                .contains("readyToRetireEngagementCore=false")
                .contains("readyToRetireOpsCore=false")
                .contains("readyToRetirePortalCore=false");

        assertThat(docs.get("frontend-api-handbook"))
                .contains("VITE_API_BASE_URL")
                .contains("/api/v1/**")
                .contains("http://127.0.0.1:8135")
                .contains("api-gateway:8125")
                .contains("历史回滚引用");
        assertThat(docs.get("frontend-api-handbook"))
                .contains("VITE_API_BASE_URL")
                .contains("/api/v1/auth/login")
                .contains("apiGatewayControlledRetirementStatus");
        assertThat(Files.readString(Path.of("../AGENTS.md")))
                .contains("禁止批量删除文件或目录")
                .contains("docs/api-reference.md");
    }

    @Test
    void exposesApiGatewayExternalRetirementEvidenceGateWithoutDeletingGateway() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-api-gateway-external-retirement-evidence"));

        assertThat(readiness.at("/data/apiGatewayExternalRetirementEvidenceStatus").asText())
                .isEqualTo("BLOCKED_BY_EXTERNAL_API_GATEWAY_RETIREMENT_EVIDENCE_NOT_PROVIDED");
        assertThat(readiness.at("/data/apiGatewayControlledRetirementStatus").asText())
                .isEqualTo("BLOCKED_BY_API_GATEWAY_RETIREMENT_RECEIPT_NOT_PROVIDED");
        assertThat(readiness.at("/data/productionControlledCutoverStatus").asText())
                .isEqualTo("BLOCKED_BY_REAL_CUTOVER_RECEIPT_NOT_PROVIDED");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        for (String check : List.of(
                "EXTERNAL_RETIREMENT_EVIDENCE_SAMPLE_PRESENT",
                "EXTERNAL_RETIREMENT_EVIDENCE_SAMPLE_JSON_PARSABLE",
                "CONTROLLED_CUTOVER_RECEIPT_REFERENCED",
                "API_GATEWAY_RETIREMENT_RECEIPT_REFERENCED",
                "UNIFIED_BACKEND_SELF_HOSTS_GATEWAY_SOURCE",
                "GATEWAY_SELF_APIS_PRESERVED_IN_UNIFIED",
                "BUSINESS_PATHS_UNCHANGED",
                "CORE_MODULE_SOURCES_PRESERVED",
                "NODE_DAEMON_OUT_OF_REPOSITORY",
                "NO_REAL_VALUES_IN_EXTERNAL_RETIREMENT_EVIDENCE",
                "NO_SENSITIVE_VALUES_IN_EXTERNAL_RETIREMENT_EVIDENCE",
                "BULK_DELETE_FORBIDDEN",
                "READY_FLAGS_REMAIN_FALSE")) {
            assertPrecheck(readiness, "/data/apiGatewayExternalRetirementEvidenceChecks", check, "PASS", true);
        }
        for (String check : List.of(
                "REAL_EXTERNAL_RETIREMENT_EVIDENCE_NOT_PROVIDED",
                "REAL_ENTRYPOINT_NOT_APPLIED_TO_UNIFIED_BACKEND",
                "PRODUCTION_TRAFFIC_NOT_OBSERVED_ON_UNIFIED",
                "API_GATEWAY_TRAFFIC_ZERO_NOT_PROVEN",
                "REAL_AUDIT_WRITE_SMOKE_NOT_PASSED",
                "DASHBOARD_NOT_VERIFIED",
                "ALERTING_NOT_VERIFIED",
                "TRACE_PIPELINE_NOT_VERIFIED",
                "ROLLBACK_WINDOW_NOT_COMPLETED",
                "RETIREMENT_APPROVAL_NOT_GRANTED",
                "DELETE_LIST_NOT_APPROVED",
                "UNIFIED_BACKEND_FULL_REGRESSION_NOT_RECORDED",
                "API_GATEWAY_REGRESSION_NOT_RECORDED",
                "CORE_ENTRYPOINT_REGRESSION_NOT_RECORDED",
                "ROLLBACK_PLAN_NOT_REVALIDATED")) {
            assertPrecheck(readiness, "/data/apiGatewayExternalRetirementEvidenceChecks", check, "BLOCKED", true);
        }

        JsonNode evidence = readiness.at("/data/apiGatewayExternalRetirementEvidence");
        assertThat(evidence.at("/readinessMode").asText())
                .isEqualTo("LOCAL_API_GATEWAY_EXTERNAL_RETIREMENT_EVIDENCE_GATE_NOT_PRODUCTION");
        assertThat(evidence.at("/evidencePath").asText())
                .isEqualTo("EXTERNAL_EVIDENCE_REF:API_GATEWAY_EXTERNAL_RETIREMENT");
        assertThat(evidence.at("/evidencePresent").asBoolean()).isTrue();
        assertThat(evidence.at("/evidenceParsed").asBoolean()).isTrue();
        assertThat(evidence.at("/externalEvidenceApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/deleteListApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/realValuesAllowedInRepository").asBoolean()).isFalse();
        assertThat(evidence.at("/candidateEntrypointRef").asText()).isEqualTo("LOCAL_SAMPLE_REF:UNIFIED_BACKEND_8135");
        assertThat(evidence.at("/retiredEntrypointRef").asText()).isEqualTo("LOCAL_SAMPLE_REF:API_GATEWAY_8125");
        assertThat(evidence.at("/rollbackEntrypointRefs").toString())
                .contains("LOCAL_SAMPLE_REF:API_GATEWAY_8125")
                .contains("LOCAL_SAMPLE_REF:BUSINESS_CORE_8130")
                .contains("LOCAL_SAMPLE_REF:PORTAL_CORE_8134");
        assertThat(evidence.at("/controlledCutoverRefsTotal").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(evidence.at("/apiGatewayRetirementRefsTotal").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(evidence.at("/approvalRefsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/trafficObservationRefsTotal").asInt()).isGreaterThanOrEqualTo(4);
        assertThat(evidence.at("/trafficZeroRefsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/auditRefsTotal").asInt()).isGreaterThanOrEqualTo(3);
        assertThat(evidence.at("/observabilityRefsTotal").asInt()).isGreaterThanOrEqualTo(3);
        assertThat(evidence.at("/rollbackWindowRefsTotal").asInt()).isGreaterThanOrEqualTo(4);
        assertThat(evidence.at("/deleteListItemsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/deletedFilesTotal").asInt()).isZero();
        assertThat(evidence.at("/unifiedBuildHelperStillReferencesApiGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayPomStillPresent").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayServiceDirectoryStillPresent").asBoolean()).isFalse();
        assertThat(evidence.at("/coreEntrypointsPreserved").asBoolean()).isTrue();
        for (String field : List.of(
                "readyToRetireBusinessCore",
                "readyToRetireAdmissionCore",
                "readyToRetireEngagementCore",
                "readyToRetireOpsCore",
                "readyToRetirePortalCore",
                "bulkDeleteAllowed",
                "environmentVariablesRead",
                "sensitiveValuesExposed")) {
            assertThat(evidence.at("/" + field).asBoolean()).as(field).isFalse();
        }
        assertThat(evidence.at("/remainingBlockers").toString())
                .contains("REAL_EXTERNAL_RETIREMENT_EVIDENCE_PROVIDED_OUTSIDE_REPOSITORY")
                .contains("REAL_ENTRYPOINT_APPLIED_TO_UNIFIED_BACKEND")
                .contains("PRODUCTION_TRAFFIC_OBSERVED_ON_UNIFIED")
                .contains("API_GATEWAY_TRAFFIC_ZERO_PROVEN")
                .contains("REAL_AUDIT_WRITE_SMOKE_PASSED")
                .contains("REAL_DASHBOARD_VERIFIED")
                .contains("REAL_ALERTING_VERIFIED")
                .contains("REAL_TRACE_PIPELINE_VERIFIED")
                .contains("ROLLBACK_WINDOW_COMPLETED")
                .contains("RETIREMENT_APPROVAL_GRANTED")
                .contains("DELETE_LIST_APPROVED_BY_USER");
        assertThat(evidence.at("/status").asText())
                .isEqualTo("BLOCKED_BY_EXTERNAL_API_GATEWAY_RETIREMENT_EVIDENCE_NOT_PROVIDED");
        assertNoSecrets(readiness);
    }

    @Test
    void apiGatewayExternalRetirementEvidenceDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-api-gateway-external-retirement-redaction"));

        String text = readiness.at("/data/apiGatewayExternalRetirementEvidence").toString()
                + readiness.at("/data/apiGatewayExternalRetirementEvidenceChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("Cookie")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("mongodb://")
                .doesNotContain("redis://")
                .doesNotContain("AKIA")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa")
                .doesNotContain("http://")
                .doesNotContain("https://");
        assertThat(text.toLowerCase()
                .replace("apigatewayexternalretirementevidence", "")
                .replace("externalretirementevidence", "")
                .replace("sensitivevaluesexposed", ""))
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("passwd")
                .doesNotContain("pwd")
                .doesNotContain("privatekey")
                .doesNotContain("dsn")
                .doesNotContain("bucket")
                .doesNotContain("topic");
        assertNoSecrets(readiness);
    }

    @Test
    void apiGatewayExternalRetirementEvidenceBlocksDeletionWithoutUserApproval() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-api-gateway-external-retirement-delete-approval"));

        JsonNode evidence = readiness.at("/data/apiGatewayExternalRetirementEvidence");
        assertThat(evidence.at("/externalEvidenceApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/deleteListApproved").asBoolean()).isFalse();
        assertThat(evidence.at("/deletedFilesTotal").asInt()).isZero();
        assertThat(evidence.at("/apiGatewayPomStillPresent").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayServiceDirectoryStillPresent").asBoolean()).isFalse();
        assertThat(evidence.at("/bulkDeleteAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/remainingBlockers").toString())
                .contains("DELETE_LIST_APPROVED_BY_USER")
                .contains("RETIREMENT_APPROVAL_GRANTED");
        assertThat(Files.exists(Path.of("../api-gateway-service/pom.xml"))).isFalse();
    }

    @Test
    void apiGatewayExternalRetirementEvidenceKeepsCoreEntrypointsProtected() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-api-gateway-external-retirement-core-protection"));

        JsonNode evidence = readiness.at("/data/apiGatewayExternalRetirementEvidence");
        assertThat(evidence.at("/coreEntrypointsPreserved").asBoolean()).isTrue();
        assertThat(evidence.at("/readyToRetireBusinessCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetireAdmissionCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetireEngagementCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetireOpsCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetirePortalCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/coreEntrypointRetirementPrecheckStatus").asText())
                .isEqualTo("PASS_LOCAL_CORE_MAVEN_ENTRYPOINTS_RETIRED_UNIFIED_MODULES_PRESERVED");
        assertCoreModuleSourcesMovedIntoUnifiedBackend();
        assertThat(Files.exists(Path.of("../api-gateway-service/pom.xml"))).isFalse();
        assertThat(Files.exists(Path.of("../node-daemon-service"))).isFalse();
    }

    @Test
    void apiGatewayExternalRetirementEvidenceRequiresRealTrafficZeroAndRollbackWindow() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-api-gateway-external-retirement-real-blockers"));

        assertPrecheck(readiness, "/data/apiGatewayExternalRetirementEvidenceChecks", "REAL_ENTRYPOINT_NOT_APPLIED_TO_UNIFIED_BACKEND", "BLOCKED", true);
        assertPrecheck(readiness, "/data/apiGatewayExternalRetirementEvidenceChecks", "PRODUCTION_TRAFFIC_NOT_OBSERVED_ON_UNIFIED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/apiGatewayExternalRetirementEvidenceChecks", "API_GATEWAY_TRAFFIC_ZERO_NOT_PROVEN", "BLOCKED", true);
        assertPrecheck(readiness, "/data/apiGatewayExternalRetirementEvidenceChecks", "REAL_AUDIT_WRITE_SMOKE_NOT_PASSED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/apiGatewayExternalRetirementEvidenceChecks", "ROLLBACK_WINDOW_NOT_COMPLETED", "BLOCKED", true);
        assertThat(readiness.at("/data/apiGatewayExternalRetirementEvidence/remainingBlockers").toString())
                .contains("REAL_ENTRYPOINT_APPLIED_TO_UNIFIED_BACKEND")
                .contains("PRODUCTION_TRAFFIC_OBSERVED_ON_UNIFIED")
                .contains("API_GATEWAY_TRAFFIC_ZERO_PROVEN")
                .contains("REAL_AUDIT_WRITE_SMOKE_PASSED")
                .contains("ROLLBACK_WINDOW_COMPLETED");
    }

    @Test
    void exposesRealProductionEntrypointCutoverEvidenceGateWithoutRetiringApiGateway() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-real-production-entrypoint-cutover-evidence"));

        assertThat(readiness.at("/data/realProductionEntrypointCutoverStatus").asText())
                .isEqualTo("BLOCKED_BY_REAL_PRODUCTION_ENTRYPOINT_CUTOVER_EVIDENCE_NOT_PROVIDED");
        assertThat(readiness.at("/data/apiGatewayExternalRetirementEvidenceStatus").asText())
                .isEqualTo("BLOCKED_BY_EXTERNAL_API_GATEWAY_RETIREMENT_EVIDENCE_NOT_PROVIDED");
        assertThat(readiness.at("/data/apiGatewayControlledRetirementStatus").asText())
                .isEqualTo("BLOCKED_BY_API_GATEWAY_RETIREMENT_RECEIPT_NOT_PROVIDED");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        for (String check : List.of(
                "REAL_PRODUCTION_CUTOVER_EVIDENCE_SAMPLE_PRESENT",
                "REAL_PRODUCTION_CUTOVER_EVIDENCE_SAMPLE_JSON_PARSABLE",
                "CANDIDATE_ENTRYPOINT_TARGETS_UNIFIED_BACKEND_8135",
                "PREVIOUS_ENTRYPOINT_TARGETS_API_GATEWAY_8125",
                "UNIFIED_BACKEND_SELF_HOSTS_GATEWAY_SOURCE",
                "GATEWAY_SELF_APIS_PRESERVED_IN_UNIFIED",
                "CORE_MODULE_SOURCES_PRESERVED",
                "NODE_DAEMON_OUT_OF_REPOSITORY",
                "SINGLE_MAVEN_ENTRYPOINT_PRESENT",
                "NO_REAL_VALUES_IN_CUTOVER_EVIDENCE",
                "NO_SENSITIVE_VALUES_IN_CUTOVER_EVIDENCE",
                "OLD_API_GATEWAY_RETIREMENT_STILL_FORBIDDEN",
                "READY_FLAGS_REMAIN_FALSE")) {
            assertPrecheck(readiness, "/data/realProductionEntrypointCutoverChecks", check, "PASS", true);
        }
        for (String check : List.of(
                "REAL_PRODUCTION_CUTOVER_EVIDENCE_NOT_PROVIDED",
                "PRODUCTION_TRAFFIC_ALLOWED_NOT_DECLARED",
                "CUTOVER_WINDOW_REF_NOT_PROVIDED",
                "PRODUCTION_TRAFFIC_OBSERVATION_NOT_PROVIDED",
                "OLD_GATEWAY_TRAFFIC_ZERO_NOT_PROVIDED",
                "REAL_AUDIT_WRITE_SMOKE_NOT_PROVIDED",
                "DASHBOARD_REF_NOT_PROVIDED",
                "ALERT_REF_NOT_PROVIDED",
                "TRACE_REF_NOT_PROVIDED",
                "ROLLBACK_REF_NOT_PROVIDED",
                "APPROVAL_REF_NOT_PROVIDED")) {
            assertPrecheck(readiness, "/data/realProductionEntrypointCutoverChecks", check, "BLOCKED", true);
        }

        JsonNode evidence = readiness.at("/data/realProductionEntrypointCutoverEvidence");
        assertThat(evidence.at("/readinessMode").asText())
                .isEqualTo("LOCAL_REAL_PRODUCTION_ENTRYPOINT_CUTOVER_EVIDENCE_GATE_NOT_PRODUCTION");
        assertThat(evidence.at("/evidencePath").asText())
                .isEqualTo("EXTERNAL_EVIDENCE_REF:REAL_PRODUCTION_ENTRYPOINT_CUTOVER");
        assertThat(evidence.at("/evidencePresent").asBoolean()).isTrue();
        assertThat(evidence.at("/evidenceParsed").asBoolean()).isTrue();
        assertThat(evidence.at("/realProductionCutoverEvidenceApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/oldApiGatewayRetirementAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/realValuesAllowedInRepository").asBoolean()).isFalse();
        assertThat(evidence.at("/candidateEntrypointRef").asText())
                .isEqualTo("EXTERNAL_REF_REQUIRED:unified-backend-service-8135");
        assertThat(evidence.at("/previousEntrypointRef").asText())
                .isEqualTo("EXTERNAL_REF_REQUIRED:api-gateway-service-8125");
        assertThat(evidence.at("/trafficObservationRefsTotal").asInt()).isGreaterThanOrEqualTo(4);
        assertThat(evidence.at("/oldGatewayTrafficZeroRefsTotal").asInt()).isGreaterThanOrEqualTo(6);
        assertThat(evidence.at("/auditWriteSmokeRefsTotal").asInt()).isGreaterThanOrEqualTo(3);
        assertThat(evidence.at("/dashboardRefsTotal").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(evidence.at("/alertRefsTotal").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(evidence.at("/traceRefsTotal").asInt()).isGreaterThanOrEqualTo(1);
        assertThat(evidence.at("/rollbackRefsTotal").asInt()).isGreaterThanOrEqualTo(4);
        assertThat(evidence.at("/approvalRefsTotal").asInt()).isGreaterThanOrEqualTo(4);
        assertThat(evidence.at("/unifiedBuildHelperStillReferencesApiGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayPomStillPresent").asBoolean()).isFalse();
        assertThat(evidence.at("/mavenEntrypointsTotal").asInt()).isEqualTo(1);
        assertThat(evidence.at("/coreEntrypointsPreserved").asBoolean()).isTrue();
        assertThat(evidence.at("/deleteListPermitGenerated").asBoolean()).isFalse();
        for (String field : List.of(
                "readyToRetireBusinessCore",
                "readyToRetireAdmissionCore",
                "readyToRetireEngagementCore",
                "readyToRetireOpsCore",
                "readyToRetirePortalCore",
                "environmentVariablesRead",
                "sensitiveValuesExposed")) {
            assertThat(evidence.at("/" + field).asBoolean()).as(field).isFalse();
        }
        assertThat(evidence.at("/remainingBlockers").toString())
                .contains("REAL_PRODUCTION_CUTOVER_EVIDENCE_PROVIDED_OUTSIDE_REPOSITORY")
                .contains("PRODUCTION_TRAFFIC_OBSERVED_ON_UNIFIED")
                .contains("OLD_GATEWAY_TRAFFIC_ZERO_PROVEN")
                .contains("REAL_AUDIT_WRITE_SMOKE_PASSED")
                .contains("REAL_DASHBOARD_VERIFIED")
                .contains("REAL_ALERTING_VERIFIED")
                .contains("REAL_TRACE_PIPELINE_VERIFIED")
                .contains("ROLLBACK_PLAN_PROVIDED")
                .contains("PRODUCTION_ENTRYPOINT_OWNER_APPROVAL_GRANTED");
        assertThat(evidence.at("/status").asText())
                .isEqualTo("BLOCKED_BY_REAL_PRODUCTION_ENTRYPOINT_CUTOVER_EVIDENCE_NOT_PROVIDED");
        assertNoSecrets(readiness);
    }

    @Test
    void realProductionEntrypointCutoverEvidenceDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-real-production-entrypoint-cutover-redaction"));

        String text = readiness.at("/data/realProductionEntrypointCutoverEvidence").toString()
                + readiness.at("/data/realProductionEntrypointCutoverChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("Cookie")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("mongodb://")
                .doesNotContain("redis://")
                .doesNotContain("AKIA")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa")
                .doesNotContain("http://")
                .doesNotContain("https://");
        assertThat(text.toLowerCase()
                .replace("realproductionentrypointcutoverevidence", "")
                .replace("realproductioncutoverevidence", "")
                .replace("sensitivevaluesexposed", ""))
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("passwd")
                .doesNotContain("pwd")
                .doesNotContain("privatekey")
                .doesNotContain("dsn")
                .doesNotContain("bucket")
                .doesNotContain("topic");
        assertNoSecrets(readiness);
    }

    @Test
    void realProductionEntrypointCutoverEvidenceKeepsApiGatewayAndCoresProtected() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-real-production-entrypoint-cutover-core-protection"));

        JsonNode evidence = readiness.at("/data/realProductionEntrypointCutoverEvidence");
        assertThat(evidence.at("/oldApiGatewayRetirementAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayPomStillPresent").asBoolean()).isFalse();
        assertThat(evidence.at("/coreEntrypointsPreserved").asBoolean()).isTrue();
        assertThat(evidence.at("/deleteListPermitGenerated").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetireBusinessCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetireAdmissionCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetireEngagementCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetireOpsCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetirePortalCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/apiGatewayRetirementPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_TRAFFIC_NOT_SWITCHED");
        assertThat(readiness.at("/data/coreEntrypointRetirementPrecheckStatus").asText())
                .isEqualTo("PASS_LOCAL_CORE_MAVEN_ENTRYPOINTS_RETIRED_UNIFIED_MODULES_PRESERVED");
        assertCoreModuleSourcesMovedIntoUnifiedBackend();
        assertThat(Files.exists(Path.of("../api-gateway-service/pom.xml"))).isFalse();
        assertThat(Files.exists(Path.of("../node-daemon-service"))).isFalse();
    }

    @Test
    void exposesExternalEntrypointCutoverEvidenceIntakeGateWithoutSwitchingTraffic() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-external-entrypoint-evidence-intake"));

        assertThat(readiness.at("/data/externalEntrypointCutoverEvidenceIntakeStatus").asText())
                .isEqualTo("BLOCKED_BY_EXTERNAL_ENTRYPOINT_CUTOVER_EVIDENCE_NOT_PROVIDED");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        for (String check : List.of(
                "EXTERNAL_ENTRYPOINT_EVIDENCE_SAMPLE_PRESENT",
                "EXTERNAL_ENTRYPOINT_EVIDENCE_SAMPLE_JSON_PARSABLE",
                "FRONTEND_ENTRYPOINT_REF_RECORDED",
                "REVERSE_PROXY_UPSTREAM_REF_RECORDED",
                "DEPLOYMENT_ENTRYPOINT_REF_RECORDED",
                "ROLLBACK_ENTRYPOINT_REF_RECORDED",
                "CANARY_WEIGHT_REF_RECORDED",
                "OBSERVABILITY_REF_RECORDED",
                "APPROVAL_REF_RECORDED",
                "NO_REAL_VALUES_IN_EXTERNAL_ENTRYPOINT_EVIDENCE",
                "NO_SENSITIVE_VALUES_IN_EXTERNAL_ENTRYPOINT_EVIDENCE",
                "READY_FLAGS_REMAIN_FALSE")) {
            assertPrecheck(readiness, "/data/externalEntrypointCutoverEvidenceIntakeChecks", check, "PASS", true);
        }
        for (String check : List.of(
                "REAL_EXTERNAL_ENTRYPOINT_EVIDENCE_NOT_PROVIDED",
                "FRONTEND_ENTRYPOINT_NOT_APPLIED",
                "REVERSE_PROXY_UPSTREAM_NOT_APPLIED",
                "DEPLOYMENT_ENTRYPOINT_NOT_APPLIED",
                "ROLLBACK_ENTRYPOINT_NOT_VALIDATED",
                "CANARY_WEIGHT_NOT_APPLIED",
                "OBSERVABILITY_NOT_CONNECTED",
                "APPROVAL_NOT_GRANTED",
                "CENTRAL_CONFIG_PROVIDER_NOT_CONNECTED",
                "PERSISTENT_AUDIT_SINK_NOT_CONNECTED",
                "REAL_OBSERVABILITY_SMOKE_NOT_PASSED",
                "REAL_CUTOVER_NOT_EXECUTED")) {
            assertPrecheck(readiness, "/data/externalEntrypointCutoverEvidenceIntakeChecks", check, "BLOCKED", true);
        }

        JsonNode evidence = readiness.at("/data/externalEntrypointCutoverEvidenceIntakeEvidence");
        assertThat(evidence.at("/readinessMode").asText())
                .isEqualTo("LOCAL_EXTERNAL_ENTRYPOINT_CUTOVER_EVIDENCE_INTAKE_GATE_NOT_PRODUCTION");
        assertThat(evidence.at("/evidencePath").asText())
                .isEqualTo("EXTERNAL_EVIDENCE_REF:EXTERNAL_ENTRYPOINT_CUTOVER_INTAKE");
        assertThat(evidence.at("/evidencePresent").asBoolean()).isTrue();
        assertThat(evidence.at("/evidenceParsed").asBoolean()).isTrue();
        assertThat(evidence.at("/evidenceIntakeApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/realValuesAllowedInRepository").asBoolean()).isFalse();
        assertThat(evidence.at("/externalEvidenceProvided").asBoolean()).isFalse();
        assertThat(evidence.at("/frontendEntrypointRef").asText()).startsWith("EXTERNAL_REF_REQUIRED:");
        assertThat(evidence.at("/reverseProxyUpstreamRef").asText()).startsWith("EXTERNAL_REF_REQUIRED:");
        assertThat(evidence.at("/deploymentEntrypointRef").asText()).startsWith("EXTERNAL_REF_REQUIRED:");
        assertThat(evidence.at("/rollbackEntrypointRef").asText()).startsWith("EXTERNAL_REF_REQUIRED:");
        assertThat(evidence.at("/canaryWeightRef").asText()).startsWith("EXTERNAL_REF_REQUIRED:");
        assertThat(evidence.at("/observabilityRef").asText()).startsWith("EXTERNAL_REF_REQUIRED:");
        assertThat(evidence.at("/approvalRef").asText()).startsWith("APPROVAL_REF_REQUIRED:");
        assertThat(evidence.at("/evidenceRefsTotal").asInt()).isGreaterThanOrEqualTo(7);
        assertThat(evidence.at("/requiredEvidenceRefsTotal").asInt()).isGreaterThanOrEqualTo(7);
        for (String field : List.of(
                "frontendEntrypointApplied",
                "reverseProxyUpstreamApplied",
                "deploymentEntrypointApplied",
                "rollbackEntrypointApplied",
                "canaryWeightApplied",
                "observabilityConnected",
                "approvalGranted",
                "centralConfigProviderConnected",
                "persistentAuditSinkConnected",
                "realObservabilitySmokePassed",
                "realProductionCutoverExecuted",
                "readyForProduction",
                "readyToReplaceGateway",
                "oldApiGatewayRetirementAllowed",
                "environmentVariablesRead",
                "sensitiveValuesExposed")) {
            assertThat(evidence.at("/" + field).asBoolean()).as(field).isFalse();
        }
        assertThat(evidence.at("/nextRequiredGates").toString())
                .contains("PRODUCTION_CENTRAL_CONFIG_PROVIDER")
                .contains("PERSISTENT_AUDIT_SINK")
                .contains("REAL_OBSERVABILITY_SMOKE")
                .contains("CONTROLLED_CUTOVER_RUNBOOK")
                .contains("ROLLBACK_WINDOW")
                .contains("APPROVAL_EVIDENCE");
        assertThat(evidence.at("/remainingBlockers").toString())
                .contains("REAL_EXTERNAL_ENTRYPOINT_EVIDENCE_PROVIDED_OUTSIDE_REPOSITORY")
                .contains("FRONTEND_ENTRYPOINT_APPLIED")
                .contains("REVERSE_PROXY_UPSTREAM_APPLIED")
                .contains("DEPLOYMENT_ENTRYPOINT_APPLIED")
                .contains("ROLLBACK_ENTRYPOINT_VALIDATED")
                .contains("CANARY_WEIGHT_APPLIED")
                .contains("OBSERVABILITY_CONNECTED")
                .contains("APPROVAL_GRANTED")
                .contains("CENTRAL_CONFIG_PROVIDER_CONNECTED")
                .contains("PERSISTENT_AUDIT_SINK_CONNECTED");
        assertThat(evidence.at("/status").asText())
                .isEqualTo("BLOCKED_BY_EXTERNAL_ENTRYPOINT_CUTOVER_EVIDENCE_NOT_PROVIDED");
        assertNoSecrets(readiness);
    }

    @Test
    void realProductionEntrypointCutoverGateIsDocumentedAcrossOperationalHandbooks() throws Exception {
        Map<String, String> docs = Map.of(
                "contracts-overview", Files.readString(Path.of("../docs/api-reference.md")),
                "api-reference", Files.readString(Path.of("../docs/api-reference.md")),
                "frontend-api-handbook", Files.readString(Path.of("../docs/api-reference.md")),
                "frontend-development-guide", Files.readString(Path.of("../docs/system-design.md")),
                "system-design", Files.readString(Path.of("../docs/system-design.md"))
        );

        docs.forEach((name, text) -> assertThat(text)
                .as(name)
                .contains("realProductionEntrypointCutoverStatus")
                .contains("BLOCKED_BY_REAL_PRODUCTION_ENTRYPOINT_CUTOVER_EVIDENCE_NOT_PROVIDED")
                .contains("EXTERNAL_EVIDENCE_REF:REAL_PRODUCTION_ENTRYPOINT_CUTOVER")
                .contains("oldApiGatewayRetirementAllowed")
                .contains("api-gateway-service")
                .contains("backend:8135"));

        assertThat(docs.get("api-reference")
                + docs.get("system-design")
                + docs.get("frontend-api-handbook")
                + docs.get("frontend-development-guide"))
                .contains("readyToRetireBusinessCore=false")
                .contains("readyToRetireAdmissionCore=false")
                .contains("readyToRetireEngagementCore=false")
                .contains("readyToRetireOpsCore=false")
                .contains("readyToRetirePortalCore=false");

        assertThat(docs.get("frontend-api-handbook"))
                .contains("VITE_API_BASE_URL")
                .contains("/api/v1/**")
                .contains("http://127.0.0.1:8135")
                .contains("api-gateway:8125")
                .contains("历史回滚引用");
        assertThat(docs.get("frontend-api-handbook"))
                .contains("VITE_API_BASE_URL")
                .contains("/api/v1/auth/login")
                .contains("realProductionEntrypointCutoverStatus");
        assertThat(Files.readString(Path.of("../AGENTS.md")))
                .contains("禁止批量删除文件或目录")
                .contains("不得修改其他模块");
    }

    @Test
    void externalEntrypointCutoverEvidenceIntakeGateIsDocumentedAcrossOperationalHandbooks() throws Exception {
        Map<String, String> docs = Map.of(
                "contracts-overview", Files.readString(Path.of("../docs/api-reference.md")),
                "api-reference", Files.readString(Path.of("../docs/api-reference.md")),
                "frontend-api-handbook", Files.readString(Path.of("../docs/api-reference.md")),
                "frontend-development-guide", Files.readString(Path.of("../docs/system-design.md")),
                "system-design", Files.readString(Path.of("../docs/system-design.md"))
        );

        docs.forEach((name, text) -> assertThat(text)
                .as(name)
                .contains("externalEntrypointCutoverEvidenceIntakeStatus")
                .contains("BLOCKED_BY_EXTERNAL_ENTRYPOINT_CUTOVER_EVIDENCE_NOT_PROVIDED")
                .contains("EXTERNAL_EVIDENCE_REF:EXTERNAL_ENTRYPOINT_CUTOVER_INTAKE")
                .contains("readyForProduction=false")
                .contains("readyToReplaceGateway=false")
                .contains("oldApiGatewayRetirementAllowed=false")
                .contains("backend:8135"));

        assertThat(docs.get("api-reference"))
                .contains("frontendEntrypointRef")
                .contains("reverseProxyUpstreamRef")
                .contains("deploymentEntrypointRef")
                .contains("rollbackEntrypointRef")
                .contains("canaryWeightRef")
                .contains("observabilityRef")
                .contains("approvalRef");
        assertThat(docs.get("frontend-api-handbook"))
                .contains("VITE_API_BASE_URL")
                .contains("/api/v1/**")
                .contains("外部入口与切流证据接收门禁");
        assertThat(docs.get("frontend-api-handbook"))
                .contains("/api/v1/auth/login")
                .contains("不得展示成真实生产切流完成");
    }

    @Test
    void apiGatewayExternalRetirementEvidenceGateIsDocumentedAcrossOperationalHandbooks() throws Exception {
        Map<String, String> docs = Map.of(
                "frontend-development-guide", Files.readString(Path.of("../docs/system-design.md")),
                "system-design", Files.readString(Path.of("../docs/system-design.md"))
        );

        docs.forEach((name, text) -> assertThat(text)
                .as(name)
                .contains("apiGatewayExternalRetirementEvidenceStatus")
                .contains("BLOCKED_BY_EXTERNAL_API_GATEWAY_RETIREMENT_EVIDENCE_NOT_PROVIDED")
                .contains("EXTERNAL_EVIDENCE_REF:API_GATEWAY_EXTERNAL_RETIREMENT")
                .contains("api-gateway-service")
                .contains("backend:8135"));

        assertThat(docs.get("system-design")
                + docs.get("frontend-development-guide"))
                .contains("readyToRetireBusinessCore=false")
                .contains("readyToRetireAdmissionCore=false")
                .contains("readyToRetireEngagementCore=false")
                .contains("readyToRetireOpsCore=false")
                .contains("readyToRetirePortalCore=false");
    }

    @Test
    void localApiGatewayRetirementPrecheckDocumentsRetiredEntrypointAfterDelete() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-local-api-gateway-retirement-precheck"));

        assertThat(readiness.at("/data/localApiGatewayEntrypointRetirementStatus").asText())
                .isEqualTo("PASS_LOCAL_API_GATEWAY_ENTRYPOINT_RETIRED_UNIFIED_GATEWAY_APIS_PRESERVED");
        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "SINGLE_MAVEN_ENTRYPOINT_AFTER_LOCAL_RETIREMENT", "PASS", true);
        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "API_GATEWAY_POM_PRESENT_BEFORE_DELETE", "INFO", true);
        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "UNIFIED_BACKEND_SELF_HOSTS_GATEWAY_SOURCE", "PASS", true);
        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "UNIFIED_BUILD_HELPER_DOES_NOT_REFERENCE_API_GATEWAY", "PASS", true);

        JsonNode evidence = readiness.at("/data/localApiGatewayEntrypointRetirementEvidence");
        assertThat(evidence.at("/mode").asText()).isEqualTo("LOCAL_DEVELOPMENT_API_GATEWAY_ENTRYPOINT_RETIREMENT");
        assertThat(evidence.at("/preDeleteMavenEntrypointsTotal").asInt()).isEqualTo(7);
        assertThat(evidence.at("/postDeleteExpectedMavenEntrypointsTotal").asInt()).isEqualTo(1);
        assertThat(evidence.at("/apiGatewayPomStillPresent").asBoolean()).isFalse();
        assertThat(evidence.at("/localRetirementApplied").asBoolean()).isTrue();
        assertThat(evidence.at("/remainingBlockers")).isEmpty();
        assertNoSecrets(readiness);
    }

    @Test
    void localApiGatewayRetirementRejectsUnsafeDeleteList() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token"));

        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "DELETE_LIST_ONLY_EXPLICIT_FILES", "PASS", true);
        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "DELETE_LIST_REJECTS_DIRECTORIES", "PASS", true);
        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "DELETE_LIST_REJECTS_WILDCARDS", "PASS", true);
        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "DELETE_LIST_REJECTS_BULK_DELETE_COMMANDS", "PASS", true);
        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "DELETE_LIST_EXCLUDES_CORE_ENTRYPOINTS", "PASS", true);

        JsonNode evidence = readiness.at("/data/localApiGatewayEntrypointRetirementEvidence");
        assertThat(evidence.at("/deleteListItemsTotal").asInt()).isEqualTo(8);
        assertThat(evidence.at("/unsafeDeleteListItemsTotal").asInt()).isZero();
        assertThat(evidence.at("/bulkDeleteAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/deleteList").toString())
                .contains("backend/api-gateway-service/pom.xml")
                .doesNotContain("backend/business-core-service")
                .doesNotContain("*")
                .doesNotContain("Remove-Item -Recurse")
                .doesNotContain("rmdir /s")
                .doesNotContain("rm -rf");
        assertNoSecrets(readiness);
    }

    @Test
    void localApiGatewayRetirementKeepsCoreEntrypointsProtected() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token"));

        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "FIVE_CORE_MODULE_SOURCES_PRESERVED", "PASS", true);
        JsonNode evidence = readiness.at("/data/localApiGatewayEntrypointRetirementEvidence");
        assertThat(evidence.at("/coreEntrypointsPreserved").asBoolean()).isTrue();
        assertThat(evidence.at("/readyToRetireBusinessCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetireAdmissionCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetireEngagementCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetireOpsCore").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToRetirePortalCore").asBoolean()).isFalse();
        assertThat(evidence.at("/nextRetirementEntrypoint").asText()).isEqualTo("business-core-service");
        assertNoSecrets(readiness);
    }

    @Test
    void localApiGatewayRetirementPreservesUnifiedGatewaySelfApis() throws Exception {
        mvc.perform(get("/api/v1/gateway/health").header("X-Request-Id", "req-local-gateway-health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.service").value("api-gateway"));

        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token"));
        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "UNIFIED_GATEWAY_SELF_APIS_PRESERVED", "PASS", true);
        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "UNIFIED_MOUNTS_25_BUSINESS_ROUTES_IN_PROCESS", "PASS", true);
        assertThat(readiness.at("/data/localApiGatewayEntrypointRetirementEvidence/unifiedGatewaySelfApisPreserved").asBoolean()).isTrue();
        assertThat(readiness.at("/data/localApiGatewayEntrypointRetirementEvidence/inProcessRoutesTotal").asInt()).isEqualTo(25);
        assertThat(readiness.at("/data/localApiGatewayEntrypointRetirementEvidence/httpFallbackRoutesTotal").asInt()).isZero();
        assertNoSecrets(readiness);
    }

    @Test
    void localApiGatewayRetirementDocumentsSingleEntrypointPostDeleteState() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token"));

        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "POST_RETIREMENT_SINGLE_MAVEN_ENTRYPOINT_EXPECTED", "PASS", true);
        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "POST_DELETE_API_GATEWAY_POM_ABSENT_EXPECTED", "PASS", true);
        JsonNode evidence = readiness.at("/data/localApiGatewayEntrypointRetirementEvidence");
        assertThat(evidence.at("/postDeleteExpectedEntrypoints").toString())
                .contains("backend/pom.xml")
                .doesNotContain("business-core-service", "admission-core-service",
                        "engagement-core-service", "ops-core-service", "portal-core-service")
                .doesNotContain("api-gateway-service");
        assertThat(evidence.at("/productionCutoverRequired").asBoolean()).isFalse();
        assertThat(evidence.at("/productionRetirementClaimed").asBoolean()).isFalse();
        assertNoSecrets(readiness);
    }

    @Test
    void localApiGatewayRetirementDoesNotRequireProductionProxyEvidence() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token"));

        assertPrecheck(readiness, "/data/localApiGatewayEntrypointRetirementChecks", "PRODUCTION_PROXY_EVIDENCE_NOT_REQUIRED_FOR_LOCAL_RETIREMENT", "PASS", true);
        JsonNode evidence = readiness.at("/data/localApiGatewayEntrypointRetirementEvidence");
        assertThat(evidence.at("/requiresNginx").asBoolean()).isFalse();
        assertThat(evidence.at("/requiresCloudflare").asBoolean()).isFalse();
        assertThat(evidence.at("/requiresRealDomain").asBoolean()).isFalse();
        assertThat(evidence.at("/requiresProductionTrafficEvidence").asBoolean()).isFalse();
        assertThat(evidence.at("/environmentVariablesRead").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertNoSecrets(readiness);
    }

    @Test
    void localApiGatewayRetirementGateIsDocumentedAcrossOperationalHandbooks() throws Exception {
        String apiGatewayContract = Files.readString(Path.of("../docs/api-reference.md"));
        String overview = Files.readString(Path.of("../docs/api-reference.md"));
        String systemDesign = Files.readString(Path.of("../docs/system-design.md"));
        String governance = Files.readString(Path.of("../AGENTS.md"));
        String frontendHandbook = Files.readString(Path.of("../docs/api-reference.md"));
        String frontendGuide = Files.readString(Path.of("../docs/system-design.md"));

        assertThat(apiGatewayContract + overview + systemDesign + governance + frontendHandbook + frontendGuide)
                .contains("localApiGatewayEntrypointRetirementStatus")
                .contains("PASS_LOCAL_API_GATEWAY_ENTRYPOINT_RETIRED_UNIFIED_GATEWAY_APIS_PRESERVED");
        assertThat(apiGatewayContract)
                .contains("历史网关行为对照")
                .contains("http://127.0.0.1:8135");
        assertThat(overview + systemDesign + governance + frontendHandbook + frontendGuide)
                .contains("唯一后端 Maven 入口")
                .contains("backend/pom.xml")
                .contains("backend:8135")
                .contains("api-gateway-service");
    }

    @Test
    void exposesProductionAuditSinkPreflightWithoutConnectingSink() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-audit-sink-preflight"));

        assertThat(readiness.at("/data/productionAuditSinkPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_PERSISTENT_AUDIT_SINK_NOT_CONFIGURED");
        assertThat(readiness.at("/data/productionCentralConfigPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_PRODUCTION_CONFIG_PROVIDER_NOT_CONNECTED");
        assertThat(readiness.at("/data/externalEntrypointCutoverPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_EXTERNAL_ENTRYPOINT_CONFIG_NOT_PROVIDED");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_EVENT_SCHEMA_FIXED", "PASS", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_REQUEST_ID_PROPAGATED", "PASS", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_ACTOR_FIELDS_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_TARGET_FIELDS_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_RESULT_FIELDS_DOCUMENTED", "PASS", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_REDACTION_RULES_ENFORCED", "PASS", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_FAILURE_DEGRADATION_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_REPLAY_SCOPE_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_RETENTION_POLICY_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_ROLLBACK_SOURCE_DEFINED", "PASS", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "PERSISTENT_AUDIT_SINK_CONFIGURED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_WRITE_PATH_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_WRITE_SMOKE_PASSED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_REPLAY_PATH_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_RETENTION_JOB_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "AUDIT_EXPORT_PATH_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "CENTRAL_CONFIG_PROVIDER_CONNECTED", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "EXTERNAL_ENTRYPOINT_TARGETS_UNIFIED_BACKEND", "BLOCKED", true);
        assertPrecheck(readiness, "/data/productionAuditSinkPrecheckChecks", "PRODUCTION_AUDIT_TRAFFIC_OBSERVED", "BLOCKED", true);

        JsonNode evidence = readiness.at("/data/productionAuditSinkEvidence");
        assertThat(evidence.at("/readinessMode").asText()).isEqualTo("PRODUCTION_AUDIT_SINK_CONTRACT_RECORDED_NOT_CONNECTED");
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("unified-backend:8135");
        assertThat(evidence.at("/currentEntrypoint").asText()).isEqualTo("api-gateway:8125");
        assertThat(evidence.at("/auditSinkConfigured").asBoolean()).isFalse();
        assertThat(evidence.at("/auditWritePathConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/auditWriteSmokePassed").asBoolean()).isFalse();
        assertThat(evidence.at("/auditReplayPathConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/auditRetentionJobConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/auditExportPathConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/auditEventSchemaFixed").asBoolean()).isTrue();
        assertThat(evidence.at("/requestIdPropagated").asBoolean()).isTrue();
        assertThat(evidence.at("/actorFieldsDocumented").asBoolean()).isTrue();
        assertThat(evidence.at("/targetFieldsDocumented").asBoolean()).isTrue();
        assertThat(evidence.at("/resultFieldsDocumented").asBoolean()).isTrue();
        assertThat(evidence.at("/failureDegradationDefined").asBoolean()).isTrue();
        assertThat(evidence.at("/redactionRulesEnforced").asBoolean()).isTrue();
        assertThat(evidence.at("/replayScopeDefined").asBoolean()).isTrue();
        assertThat(evidence.at("/retentionPolicyDefined").asBoolean()).isTrue();
        assertThat(evidence.at("/rollbackSourceDefined").asBoolean()).isTrue();
        assertThat(evidence.at("/centralConfigProviderConnected").asBoolean()).isFalse();
        assertThat(evidence.at("/externalEntrypointTargetsUnifiedBackend").asBoolean()).isFalse();
        assertThat(evidence.at("/productionAuditTrafficObserved").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertThat(evidence.at("/environmentVariablesRead").asBoolean()).isFalse();
        assertThat(evidence.at("/trafficSwitchApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/readyForProduction").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText()).isEqualTo("BLOCKED_BY_PERSISTENT_AUDIT_SINK_NOT_CONFIGURED");
        assertNoSecrets(readiness);
    }

    @Test
    void productionAuditSinkEvidenceDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-production-audit-sink-redaction"));

        assertThat(readiness.at("/data/productionAuditSinkPrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_PERSISTENT_AUDIT_SINK_NOT_CONFIGURED");
        String text = readiness.at("/data/productionAuditSinkEvidence").toString()
                + readiness.at("/data/productionAuditSinkPrecheckChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("://")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase())
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("dsn")
                .doesNotContain("bucket")
                .doesNotContain("topic");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesExternalEntrypointConfigSampleWithoutApplyingTraffic() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-external-entrypoint-cutover-sample"));

        assertThat(readiness.at("/data/externalEntrypointConfigSamplePrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_CUTOVER_SAMPLE_NOT_APPLIED");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/externalEntrypointConfigSamplePrecheckChecks", "CUTOVER_SAMPLE_PRESENT", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointConfigSamplePrecheckChecks", "CUTOVER_SAMPLE_JSON_PARSABLE", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointConfigSamplePrecheckChecks", "CANDIDATE_ENTRYPOINT_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointConfigSamplePrecheckChecks", "CURRENT_ENTRYPOINT_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointConfigSamplePrecheckChecks", "ROLLBACK_ENTRYPOINT_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointConfigSamplePrecheckChecks", "BUSINESS_PATHS_PRESERVED", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointConfigSamplePrecheckChecks", "SMOKE_TARGETS_RECORDED", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointConfigSamplePrecheckChecks", "NO_SENSITIVE_VALUES_IN_SAMPLE", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointConfigSamplePrecheckChecks", "PRODUCTION_SWITCH_DEFAULT_FALSE", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointConfigSamplePrecheckChecks", "API_GATEWAY_ROLLBACK_PROTECTED", "PASS", true);

        JsonNode evidence = readiness.at("/data/externalEntrypointConfigSampleEvidence");
        assertThat(evidence.at("/sampleConfigPath").asText()).isEqualTo("EXTERNAL_EVIDENCE_REF:DEPLOYMENT_ENTRYPOINT_CUTOVER");
        assertThat(evidence.at("/sampleConfigPresent").asBoolean()).isTrue();
        assertThat(evidence.at("/sampleConfigApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/applyProductionTraffic").asBoolean()).isFalse();
        assertThat(evidence.at("/requiresUserApprovalBeforeApply").asBoolean()).isTrue();
        assertThat(evidence.at("/businessPathRewriteAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/smokeTargetsTotal").asInt()).isEqualTo(32);
        assertThat(evidence.at("/currentEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("http://127.0.0.1:8135");
        assertThat(evidence.at("/rollbackEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertThat(evidence.at("/readyForProduction").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText()).isEqualTo("BLOCKED_BY_CUTOVER_SAMPLE_NOT_APPLIED");
        assertNoSecrets(readiness);
    }

    @Test
    void externalEntrypointConfigSampleDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-external-entrypoint-cutover-sample-redaction"));

        assertThat(readiness.at("/data/externalEntrypointConfigSamplePrecheckStatus").asText())
                .isEqualTo("BLOCKED_BY_CUTOVER_SAMPLE_NOT_APPLIED");
        String text = readiness.at("/data/externalEntrypointConfigSampleEvidence").toString()
                + readiness.at("/data/externalEntrypointConfigSamplePrecheckChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase())
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("dsn")
                .doesNotContain("bucket")
                .doesNotContain("topic");
        assertNoSecrets(readiness);
    }

    @Test
    void exposesExternalEntrypointLocalCutoverRehearsalWithoutSwitchingProductionTraffic() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-external-entrypoint-local-cutover-rehearsal"));

        assertThat(readiness.at("/data/externalEntrypointLocalCutoverRehearsalStatus").asText())
                .isEqualTo("PASS_LOCAL_REHEARSAL_NOT_PRODUCTION");
        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();

        assertPrecheck(readiness, "/data/externalEntrypointLocalCutoverRehearsalChecks", "CUTOVER_SAMPLE_LOADED", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointLocalCutoverRehearsalChecks", "CUTOVER_SAMPLE_JSON_PARSABLE", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointLocalCutoverRehearsalChecks", "CANDIDATE_ENTRYPOINT_MATCHES_UNIFIED_BACKEND", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointLocalCutoverRehearsalChecks", "CURRENT_ENTRYPOINT_MATCHES_API_GATEWAY", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointLocalCutoverRehearsalChecks", "ROLLBACK_ENTRYPOINT_MATCHES_API_GATEWAY", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointLocalCutoverRehearsalChecks", "SMOKE_TARGETS_COMPLETE", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointLocalCutoverRehearsalChecks", "BUSINESS_PATHS_PRESERVED", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointLocalCutoverRehearsalChecks", "PRODUCTION_TRAFFIC_SWITCH_REMAINS_FALSE", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointLocalCutoverRehearsalChecks", "ROLLBACK_TARGET_PROTECTED", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointLocalCutoverRehearsalChecks", "LOCAL_REHEARSAL_EXECUTED", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointLocalCutoverRehearsalChecks", "NO_SENSITIVE_VALUES_IN_REHEARSAL", "PASS", true);
        assertPrecheck(readiness, "/data/externalEntrypointLocalCutoverRehearsalChecks", "READY_FLAGS_REMAIN_FALSE", "PASS", true);

        JsonNode evidence = readiness.at("/data/externalEntrypointLocalCutoverRehearsalEvidence");
        assertThat(evidence.at("/readinessMode").asText())
                .isEqualTo("LOCAL_EXTERNAL_ENTRYPOINT_CUTOVER_REHEARSAL_EXECUTED_NOT_PRODUCTION");
        assertThat(evidence.at("/sampleConfigPath").asText()).isEqualTo("EXTERNAL_EVIDENCE_REF:DEPLOYMENT_ENTRYPOINT_CUTOVER");
        assertThat(evidence.at("/sampleConfigApplied").asBoolean()).isFalse();
        assertThat(evidence.at("/localRehearsalExecuted").asBoolean()).isTrue();
        assertThat(evidence.at("/applyProductionTraffic").asBoolean()).isFalse();
        assertThat(evidence.at("/currentEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/candidateEntrypoint").asText()).isEqualTo("http://127.0.0.1:8135");
        assertThat(evidence.at("/rollbackEntrypoint").asText()).isEqualTo("http://127.0.0.1:8125");
        assertThat(evidence.at("/smokeTargetsTotal").asInt()).isEqualTo(32);
        assertThat(evidence.at("/businessPathsRemainUnchanged").asBoolean()).isTrue();
        assertThat(evidence.at("/businessPathRewriteAllowed").asBoolean()).isFalse();
        assertThat(evidence.at("/sensitiveValuesExposed").asBoolean()).isFalse();
        assertThat(evidence.at("/productionTrafficObserved").asBoolean()).isFalse();
        assertThat(evidence.at("/apiGatewayTrafficZeroProven").asBoolean()).isFalse();
        assertThat(evidence.at("/rollbackWindowCompleted").asBoolean()).isFalse();
        assertThat(evidence.at("/readyForProduction").asBoolean()).isFalse();
        assertThat(evidence.at("/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(evidence.at("/status").asText()).isEqualTo("PASS_LOCAL_REHEARSAL_NOT_PRODUCTION");
        assertThat(evidence.at("/remainingProductionBlockers").toString())
                .contains("PRODUCTION_TRAFFIC_SWITCH_APPLIED")
                .contains("EXTERNAL_PROXY_CONFIG_APPLIED")
                .contains("FRONTEND_ENTRYPOINT_SWITCH_APPLIED")
                .contains("API_GATEWAY_TRAFFIC_ZERO_PROVEN")
                .contains("ROLLBACK_WINDOW_COMPLETED")
                .contains("CENTRAL_CONFIG_PROVIDER_CONNECTED")
                .contains("PERSISTENT_AUDIT_SINK_CONNECTED")
                .contains("USER_RETIREMENT_APPROVAL_GRANTED");
        assertNoSecrets(readiness);
    }

    @Test
    void externalEntrypointLocalCutoverRehearsalDoesNotLeakSensitiveRuntimeValues() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-external-entrypoint-local-cutover-rehearsal-redaction"));

        assertThat(readiness.at("/data/externalEntrypointLocalCutoverRehearsalStatus").asText())
                .isEqualTo("PASS_LOCAL_REHEARSAL_NOT_PRODUCTION");
        String text = readiness.at("/data/externalEntrypointLocalCutoverRehearsalEvidence").toString()
                + readiness.at("/data/externalEntrypointLocalCutoverRehearsalChecks");
        assertThat(text)
                .doesNotContain("Authorization")
                .doesNotContain("X-Gateway-Internal-Signature")
                .doesNotContain("C:\\Users\\")
                .doesNotContain(".env")
                .doesNotContain("jdbc:")
                .doesNotContain("cmd.exe")
                .doesNotContain("powershell")
                .doesNotContain("kubectl")
                .doesNotContain("docker")
                .doesNotContain("id_rsa");
        assertThat(text.toLowerCase())
                .doesNotContain("token")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("password")
                .doesNotContain("dsn")
                .doesNotContain("bucket")
                .doesNotContain("topic");
        assertNoSecrets(readiness);
    }

    @Test
    void retiresIndependentCoreMavenEntrypointsWhileKeepingModuleSourcesMounted() {
        assertThat(List.of(
                Path.of("../business-core-service/pom.xml"),
                Path.of("../admission-core-service/pom.xml"),
                Path.of("../engagement-core-service/pom.xml"),
                Path.of("../ops-core-service/pom.xml"),
                Path.of("../portal-core-service/pom.xml")
        )).allSatisfy(path -> assertThat(Files.exists(path)).as(path.toString()).isFalse());
        assertCoreModuleSourcesMovedIntoUnifiedBackend();
        assertThat(Files.exists(Path.of("../api-gateway-service/pom.xml"))).isFalse();
    }

    @Test
    void unifiedBackendReadinessAndDocsDoNotReferenceRetiredIndependentMavenEntrypoints() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-retired-entrypoint-residue-scan"));
        JsonNode gatewayTopology = performJson(get("/api/v1/gateway/admin/runtime-topology")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-retired-entrypoint-gateway-topology"));

        String joinedEvidence = readiness.toString()
                + gatewayTopology.toString()
                + Files.readString(Path.of("../docs/api-reference.md"))
                + Files.readString(Path.of("../docs/api-reference.md"));

        assertThat(joinedEvidence)
                .doesNotContain("current six rollback entrypoints")
                .doesNotContain("current six rollback backend Maven entrypoints")
                .doesNotContain("api-gateway and five core entrypoints remain protected")
                .doesNotContain("api-gateway and five core rollback entrypoints")
                .doesNotContain("five core entrypoints remain protected")
                .doesNotContain("coreEntrypointRetirementPrecheckStatus=BLOCKED_BY_PROTECTED_ROLLBACK_ROLE")
                .doesNotContain("五个 core 删除确认必须继续标为 `BLOCKED`")
                .doesNotContain("mvn -q -f backend/api-gateway-service/pom.xml test")
                .doesNotContain("mvn -q -f backend/business-core-service/pom.xml test")
                .doesNotContain("mvn -q -f backend/admission-core-service/pom.xml test")
                .doesNotContain("mvn -q -f backend/engagement-core-service/pom.xml test")
                .doesNotContain("mvn -q -f backend/ops-core-service/pom.xml test")
                .doesNotContain("mvn -q -f backend/portal-core-service/pom.xml test")
                .contains("mvn -q -f backend/pom.xml test")
                .contains("five core module sources remain mounted");
    }

    @Test
    void unifiedBackendDocsRuntimeAndFrontendGuideUseSingleBackendEntrypoint() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-single-entrypoint-final-guard"));
        JsonNode gatewayTopology = performJson(get("/api/v1/gateway/admin/runtime-topology")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-single-entrypoint-topology-final-guard"));

        String docsAndRuntime = readiness.toString()
                + gatewayTopology.toString()
                + Files.readString(Path.of("../docs/api-reference.md"))
                + Files.readString(Path.of("../docs/system-design.md"))
                + Files.readString(Path.of("../docs/api-reference.md"))
                + Files.readString(Path.of("../docs/api-reference.md"))
                + Files.readString(Path.of("../docs/api-reference.md"))
                + Files.readString(Path.of("../docs/api-reference.md"))
                + Files.readString(Path.of("src/main/java/cn/beiming/unifiedbackend/UnifiedBackendModule.java"))
                + Files.readString(Path.of("src/main/java/cn/beiming/opscore/OpsCoreModule.java"))
                + Files.readString(Path.of("src/main/java/cn/beiming/portalcore/PortalCoreModule.java"));

        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireBusinessCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireAdmissionCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireEngagementCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireOpsCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetirePortalCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/currentProductionEntrypointsTotal").asInt()).isEqualTo(1);
        assertThat(readiness.at("/data/candidateEntrypointsTotal").asInt()).isEqualTo(1);

        assertThat(docsAndRuntime)
                .contains("http://127.0.0.1:8135")
                .contains("mvn -q -f backend/pom.xml test")
                .doesNotContain("本地联调当前仍可走网关回滚入口 `http://127.0.0.1:8125`")
                .doesNotContain("默认使用 `http://127.0.0.1:8125`")
                .doesNotContain("VITE_API_BASE_URL` 覆盖默认网关地址")
                .doesNotContain("当前 6 个官网后端回滚入口")
                .doesNotContain("当前 6 个生产后端回滚入口")
                .doesNotContain("当前网关自身 in-process 挂载仍未实现")
                .doesNotContain("in-process 挂载仍未实现")
                .doesNotContain("mvn -q -f backend/api-gateway-service/pom.xml test")
                .doesNotContain("mvn -q -f backend/business-core-service/pom.xml test")
                .doesNotContain("mvn -q -f backend/admission-core-service/pom.xml test")
                .doesNotContain("mvn -q -f backend/engagement-core-service/pom.xml test")
                .doesNotContain("mvn -q -f backend/ops-core-service/pom.xml test")
                .doesNotContain("mvn -q -f backend/portal-core-service/pom.xml test")
                .doesNotContain("mvn -f backend/api-gateway-service/pom.xml test")
                .doesNotContain("mvn -f backend/business-core-service/pom.xml test")
                .doesNotContain("mvn -f backend/admission-core-service/pom.xml test")
                .doesNotContain("mvn -f backend/engagement-core-service/pom.xml test")
                .doesNotContain("mvn -f backend/ops-core-service/pom.xml test")
                .doesNotContain("mvn -f backend/portal-core-service/pom.xml test")
                .doesNotContain("currentTestCommand\",\"mvn -q -f backend/ops-core-service/pom.xml test")
                .doesNotContain("currentTestCommand\",\"mvn -q -f backend/portal-core-service/pom.xml test")
                .doesNotContain("currentTestCommand\", \"mvn -q -f backend/ops-core-service/pom.xml test")
                .doesNotContain("currentTestCommand\", \"mvn -q -f backend/portal-core-service/pom.xml test")
                .doesNotContain("readyForProduction" + "=true")
                .doesNotContain("readyToReplaceGateway" + "=true")
                .doesNotContain("bulkRetirementAllowed" + "=true")
                .doesNotContain("oldApiGatewayRetirementAllowed" + "=true")
                .doesNotContain("productionTrafficSwitched" + "=true");
    }

    @Test
    void unifiedBackendDocsAndRuntimeDescribeBackendRootAfterPhysicalMonolith() throws Exception {
        JsonNode readiness = performJson(get("/api/v1/unified-backend/admin/readiness")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-backend-root-physical-monolith-docs"));
        JsonNode summary = performJson(get("/api/v1/unified-backend/admin/ops/summary")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-backend-root-physical-monolith-summary"));
        JsonNode gatewayTopology = performJson(get("/api/v1/gateway/admin/runtime-topology")
                .header("Authorization", "Bearer owner-token")
                .header("X-Request-Id", "req-backend-root-physical-monolith-topology"));

        String docsAndRuntime = Files.readString(Path.of("../README.md"))
                + Files.readString(Path.of("../docs/api-reference.md"))
                + Files.readString(Path.of("../docs/api-reference.md"))
                + Files.readString(Path.of("../docs/api-reference.md"))
                + Files.readString(Path.of("../docs/system-design.md"))
                + Files.readString(Path.of("../docs/system-design.md"))
                + Files.readString(Path.of("../AGENTS.md"))
                + Files.readString(Path.of("../docs/api-reference.md"))
                + Files.readString(Path.of("src/main/java/cn/beiming/unifiedbackend/UnifiedBackendModule.java"))
                + readiness
                + summary
                + gatewayTopology;

        assertThat(readiness.at("/data/readyForProduction").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToReplaceGateway").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireBusinessCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireAdmissionCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireEngagementCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetireOpsCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/readyToRetirePortalCore").asBoolean()).isFalse();
        assertThat(readiness.at("/data/currentProductionEntrypointsTotal").asInt()).isEqualTo(1);
        assertThat(readiness.at("/data/candidateEntrypointsTotal").asInt()).isEqualTo(1);

        assertThat(docsAndRuntime)
                .contains("当前唯一后端 Maven 入口是 `backend/pom.xml`")
                .contains("mvn -q -f backend/pom.xml test")
                .contains("当前本地后端服务端口是 `8135`")
                .contains("本地联调默认入口统一为 `http://127.0.0.1:8135`")
                .contains("业务路径保持 `/api/v1/**` 原样")
                .contains("五个 core 模块源码已经物理位于 `backend/src/main/java`")
                .contains("不再通过 build-helper")
                .doesNotContain("系统从零开始开发")
                .doesNotContain("仓库处于从零开发阶段")
                .doesNotContain("当前重点是明确开发边界")
                .doesNotContain("backend/unified-backend-service/pom.xml")
                .doesNotContain("backend\\unified-backend-service\\pom.xml")
                .doesNotContain("mvn -q -f backend/unified-backend-service/pom.xml test")
                .doesNotContain("mvn -f backend/unified-backend-service/pom.xml test")
                .doesNotContain("当前后端 Maven 启动入口只剩 `unified-backend-service:8135`")
                .doesNotContain("当前本地后端 Maven 入口和候选入口均为 `unified-backend-service:8135`")
                .doesNotContain("由 unified 的 build-helper 装配")
                .doesNotContain("unified 的 build-helper")
                .doesNotContain("继续由 `unified-backend-service` 装配")
                .doesNotContain("必须保留五个 core 的 `src/main/java` 模块源码，由 unified 的 build-helper 装配")
                .doesNotContain("readyForProduction" + "=true")
                .doesNotContain("readyToReplaceGateway" + "=true")
                .doesNotContain("oldApiGatewayRetirementAllowed" + "=true")
                .doesNotContain("productionTrafficSwitched" + "=true")
                .doesNotContain("trafficSwitchApplied" + "=true")
                .doesNotContain("rollbackWindowCompleted" + "=true");
    }

    @Test
    void officialDocsUseModularMonolithTerminologyAfterMicroserviceGovernanceRetirement() throws Exception {
        String primaryDocs = Files.readString(Path.of("../README.md"))
                + Files.readString(Path.of("../AGENTS.md"))
                + Files.readString(Path.of("../docs/system-design.md"))
                + Files.readString(Path.of("../docs/system-design.md"))
                + Files.readString(Path.of("../AGENTS.md"))
                + Files.readString(Path.of("../docs/api-reference.md"))
                + Files.readString(Path.of("../docs/api-reference.md"))
                + Files.readString(Path.of("../docs/api-reference.md"))
                + Files.readString(Path.of("../docs/system-design.md"));

        assertThat(primaryDocs)
                .contains("模块化单体")
                .contains("当前唯一后端 Maven 入口是 `backend/pom.xml`")
                .contains("本地联调默认入口统一为 `http://127.0.0.1:8135`")
                .contains("docs/api-reference.md")
                .contains("总 API 文档")
                .contains("本地模块开发指导文档")
                .doesNotContain("各微服务独立 API 契约")
                .doesNotContain("微服务开发指导文档")
                .doesNotContain("完整微服务")
                .doesNotContain("微服务开发规则")
                .doesNotContain("当前微服务")
                .doesNotContain("每个微服务")
                .doesNotContain("服务治理须知")
                .doesNotContain("统一后端候选入口")
                .doesNotContain("unified-backend-service:8135");
    }

    @Test
    void readmeIsFormalProjectOverviewWithoutProcessStatusNarrative() throws Exception {
        String readme = Files.readString(Path.of("../README.md"));

        assertThat(readme)
                .startsWith("# Beiming Official Website")
                .contains("北冥官网")
                .contains("模块化单体")
                .contains("backend/pom.xml")
                .contains("http://127.0.0.1:8135")
                .contains("docs/api-reference.md")
                .contains("mvn -q -f backend/pom.xml test")
                .doesNotContain("## 当前状态")
                .doesNotContain("当前状态")
                .doesNotContain("已经完成")
                .doesNotContain("仍未完成")
                .doesNotContain("当前仓库内的 readiness")
                .doesNotContain("readiness 和样板")
                .doesNotContain("样板只能证明")
                .doesNotContain("真实生产入口切流")
                .doesNotContain("真实集中配置")
                .doesNotContain("真实持久化审计")
                .doesNotContain("真实观测")
                .doesNotContain("回滚窗口")
                .doesNotContain("审批证据")
                .doesNotContain("门禁")
                .doesNotContain("轮")
                .doesNotContain("阻塞")
                .doesNotContain("不能证明")
                .doesNotContain("api-gateway:8125")
                .doesNotContain("8130")
                .doesNotContain("8134");
    }

    @Test
    void runsUnifiedBackendHttpSmokeWithoutHidingDegradedTargets() throws Exception {
        JsonNode smoke = performJson(post("/api/v1/unified-backend/admin/http-smoke/run")
                .header("Authorization", "Bearer admin-token")
                .header("X-Request-Id", "req-unified-smoke"));

        assertThat(smoke.at("/data/service").asText()).isEqualTo("unified-backend");
        assertThat(smoke.at("/data/httpSmokeStatus").asText()).isIn("PASS", "DEGRADED");
        assertThat(smoke.at("/data/results").size()).isEqualTo(32);
        assertThat(smoke.at("/data/results").toString())
                .contains("\"targetKey\":\"UNIFIED_HEALTH\"")
                .contains("\"targetKey\":\"GATEWAY_HEALTH\"")
                .contains("\"targetKey\":\"BUSINESS_CORE_HEALTH\"")
                .contains("\"targetKey\":\"ADMISSION_CORE_HEALTH\"")
                .contains("\"targetKey\":\"OPS_CORE_HEALTH\"")
                .contains("\"targetKey\":\"PORTAL_CORE_HEALTH\"")
                .contains("\"targetKey\":\"AUTH_SESSION_VERIFY\"")
                .contains("\"targetKey\":\"PROFILE_MEMBERS\"")
                .contains("\"targetKey\":\"NOTIFICATION_UNREAD_COUNT\"")
                .contains("\"targetKey\":\"CONTENT_HOME\"")
                .contains("\"targetKey\":\"SERVER_STATUS_OVERVIEW\"")
                .contains("\"targetKey\":\"RESOURCE_LIST\"")
                .contains("\"targetKey\":\"ADMIN_OVERVIEW\"")
                .contains("\"targetKey\":\"ONBOARDING_PROGRESS\"")
                .contains("\"targetKey\":\"EXAM_SESSIONS\"")
                .contains("\"targetKey\":\"WHITELIST_CURRENT_APPLICATION\"")
                .contains("\"targetKey\":\"ATTENDANCE_LEADERBOARD\"")
                .contains("\"targetKey\":\"ENGAGEMENT_CORE_HEALTH\"")
                .contains("\"targetKey\":\"COMMUNITY_BOARDS\"")
                .contains("\"targetKey\":\"ACTIVITY_EVENTS\"")
                .contains("\"targetKey\":\"CALENDAR_UPCOMING\"")
                .contains("\"targetKey\":\"CHANGELOG_LATEST_VERSION\"")
                .contains("\"targetKey\":\"OPS_CONTROL_OVERVIEW\"")
                .contains("\"targetKey\":\"CLOUDREVE_SYNC_HEALTH\"")
                .contains("\"targetKey\":\"BACKUP_RECOVERY_HEALTH\"")
                .contains("\"targetKey\":\"ALERTING_HEALTH\"")
                .contains("\"targetKey\":\"PLUGIN_INTEGRATION_HEALTH\"")
                .contains("\"targetKey\":\"CROSS_PLATFORM_NOTIFICATION_HEALTH\"")
                .contains("\"targetKey\":\"OPS_IMAGE_MARKET_HEALTH\"")
                .contains("\"targetKey\":\"GUIDE_CATEGORIES\"")
                .contains("\"targetKey\":\"MATERIAL_FEATURED\"")
                .contains("\"targetKey\":\"ONLINE_MAP_HEALTH\"");
        assertNoSecrets(smoke);
    }

    private JsonNode performJson(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        return objectMapper.readTree(mvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn()
                .getResponse()
                .getContentAsByteArray());
    }

    private void assertMount(JsonNode response, String routeId, String serviceKey, String pathPrefix, String disposition) {
        assertThat(response.at("/data/items").toString())
                .contains("\"routeId\":\"" + routeId + "\"")
                .contains("\"serviceKey\":\"" + serviceKey + "\"")
                .contains("\"pathPrefix\":\"" + pathPrefix + "\"")
                .contains("\"mountDisposition\":\"" + disposition + "\"");
    }

    private void assertSwitchCheck(JsonNode response, String check, String status, boolean requiredForReplacement) {
        String checks = response.at("/data/productionSwitchChecks").toString();
        assertThat(checks)
                .contains("\"check\":\"" + check + "\"")
                .contains("\"status\":\"" + status + "\"")
                .contains("\"requiredForReplacement\":" + requiredForReplacement);
    }

    private void assertCentralConfigCheck(JsonNode response, String check, String status, boolean requiredForReplacement) {
        String checks = response.at("/data/centralConfigPrecheckChecks").toString();
        assertThat(checks)
                .contains("\"check\":\"" + check + "\"")
                .contains("\"status\":\"" + status + "\"")
                .contains("\"requiredForReplacement\":" + requiredForReplacement);
    }

    private void assertPersistentAuditCheck(JsonNode response, String check, String status, boolean requiredForReplacement) {
        String checks = response.at("/data/persistentAuditPrecheckChecks").toString();
        assertThat(checks)
                .contains("\"check\":\"" + check + "\"")
                .contains("\"status\":\"" + status + "\"")
                .contains("\"requiredForReplacement\":" + requiredForReplacement);
    }

    private void assertPrecheck(JsonNode response, String path, String check, String status, boolean requiredForReplacement) {
        String checks = response.at(path).toString();
        assertThat(checks)
                .contains("\"check\":\"" + check + "\"")
                .contains("\"status\":\"" + status + "\"")
                .contains("\"requiredForReplacement\":" + requiredForReplacement);
    }

    private void assertCoreModuleSourcesMovedIntoUnifiedBackend() {
        assertThat(List.of(
                Path.of("pom.xml"),
                Path.of("src/main/java/cn/beiming/core/BusinessCoreModule.java"),
                Path.of("src/main/java/cn/beiming/admission/AdmissionCoreModule.java"),
                Path.of("src/main/java/cn/beiming/engagement/EngagementCoreModule.java"),
                Path.of("src/main/java/cn/beiming/opscore/OpsCoreModule.java"),
                Path.of("src/main/java/cn/beiming/portalcore/PortalCoreModule.java")
        )).allSatisfy(path -> assertThat(Files.exists(path)).as(path.toString()).isTrue());
        assertThat(List.of(
                Path.of("../business-core-service/src/main/java"),
                Path.of("../admission-core-service/src/main/java"),
                Path.of("../engagement-core-service/src/main/java"),
                Path.of("../ops-core-service/src/main/java"),
                Path.of("../portal-core-service/src/main/java")
        )).allSatisfy(path -> assertThat(containsJavaSource(path)).as(path.toString()).isFalse());
    }

    private boolean containsJavaSource(Path root) {
        if (!Files.exists(root)) {
            return false;
        }
        try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
            return paths.anyMatch(path -> path.toString().endsWith(".java"));
        } catch (java.io.IOException ex) {
            throw new IllegalStateException("Failed to scan " + root, ex);
        }
    }

    private void assertNoSecrets(JsonNode node) {
        String text = node.toString().toLowerCase()
                .replace("requiresexternalsecretstore", "");
        assertThat(text)
                .doesNotContain("authorization")
                .doesNotContain("cookie")
                .doesNotContain("secret")
                .doesNotContain("stacktrace")
                .doesNotContain("c:\\users\\");
    }

    private void addRange(Set<String> target, String prefix, int from, int to) {
        for (int i = from; i <= to; i++) {
            target.add(prefix + "-" + "%03d".formatted(i));
        }
    }
}
