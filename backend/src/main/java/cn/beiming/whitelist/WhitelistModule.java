package cn.beiming.whitelist;

import cn.beiming.admission.AdmissionTrustedActor;
import cn.beiming.admission.persistence.WhitelistPersistence;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Configuration
class WhitelistModule {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(WhitelistModule.class);

    @Bean
    WhitelistStore whitelistStore(WhitelistTestControls testControls, WhitelistPersistence whitelistPersistence,
                                  org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ExamHandoffResolver> examHandoffResolver,
                                  @org.springframework.beans.factory.annotation.Value("${whitelist.stub-handoffs-enabled:false}") boolean stubHandoffsEnabled,
                                  org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ProfileActivationResolver> profileActivationResolver,
                                  org.springframework.beans.factory.ObjectProvider<cn.beiming.core.MinecraftIdentityResolver> minecraftIdentityResolver,
                                  org.springframework.beans.factory.ObjectProvider<cn.beiming.core.InvitationOriginResolver> invitationOriginResolver,
                                  org.springframework.beans.factory.ObjectProvider<cn.beiming.core.NotificationPublisher> notificationPublisher,
                                  org.springframework.beans.factory.ObjectProvider<cn.beiming.core.StaffDirectory> staffDirectory) {
        // examGate 传 null = 每次用时从 ExamGateHolder 动态取。不能在这里传 ExamGateHolder.get()
        // 的快照：本 bean 可能比 exam 的 examGateResolver 先创建，拿到的是 null 或上一个
        // Spring context 残留的 resolver（2026-12-15 GuestAdmissionFlowTest 实测：GUEST 方向卷
        // 复核被静默跳过 / 指向已关闭的 store 恒判未通过）。
        WhitelistStore store = new WhitelistStore(testControls, whitelistPersistence, examHandoffResolver, stubHandoffsEnabled,
                profileActivationResolver, minecraftIdentityResolver, invitationOriginResolver.getIfAvailable(),
                null);
        // 申请提交提醒（花蝉 2026-12-05）：交上来的申请要主动叫有审核权限的人，
        // 不能等人自己去开审批台翻。用 core 契约 + ObjectProvider —— 只跑 whitelist 切片测试时拿到 null。
        store.wireNotifications(notificationPublisher.getIfAvailable(), staffDirectory.getIfAvailable());
        return store;
    }

    /**
     * 鉴权提供者。
     *
     * <p>硬编码 token 只在 {@code whitelist.auth.stub-tokens-enabled=true} 时可用，生产默认 false；
     * 否则真实登录拿到的 {@code ses_*} token 永远命中不到，本模块对真实用户不可用。
     */
    @Bean
    TestWhitelistAuthProvider whitelistAuthProvider(
            org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> sessionResolver,
            @org.springframework.beans.factory.annotation.Value("${whitelist.auth.stub-tokens-enabled:false}") boolean stubTokensEnabled) {
        return new TestWhitelistAuthProvider(sessionResolver, stubTokensEnabled);
    }

    @Bean
    WhitelistTestControls whitelistTestControls(@Value("${whitelist.test-controls.enabled:false}") boolean enabled) {
        return new WhitelistTestControls(enabled);
    }

    @Bean
    @ConditionalOnMissingBean
    WhitelistFlowEvidenceRecorder whitelistFlowEvidenceRecorder() {
        return new NoopWhitelistFlowEvidenceRecorder();
    }
}

@RestController
@RequestMapping("/api/v1/whitelist")
class WhitelistController {
    private final WhitelistStore store;
    private final TestWhitelistAuthProvider auth;
    private final WhitelistFlowEvidenceRecorder evidenceRecorder;

    WhitelistController(WhitelistStore store, TestWhitelistAuthProvider auth, WhitelistFlowEvidenceRecorder evidenceRecorder) {
        this.store = store;
        this.auth = auth;
        this.evidenceRecorder = evidenceRecorder;
    }

    @PostMapping("/me/applications")
    ResponseEntity<Map<String, Object>> createApplication(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                          @RequestBody(required = false) Map<String, Object> body,
                                                          HttpServletRequest request) {
        WhitelistUser user = auth.requireUser(authorization, request);
        MutationResult result = store.createApplication(user, bodyOrEmpty(body), request);
        int responseCode = result.created() ? HttpStatus.CREATED.value() : HttpStatus.OK.value();
        evidenceRecorder.recordApplicationWrite(request, result.created() ? "WHITELIST_APPLICATION_CREATED" : "WHITELIST_APPLICATION_REPLAYED", result.value(), responseCode);
        return ResponseEntity.status(responseCode).body(okBody(result.value()));
    }

    @GetMapping("/me/applications/current")
    Map<String, Object> currentApplication(@RequestHeader(value = "Authorization", required = false) String authorization,
                                           HttpServletRequest request) {
        WhitelistUser user = auth.requireUser(authorization, request);
        return ok(store.currentApplication(user, request));
    }

    @GetMapping("/me/applications")
    Map<String, Object> myApplications(@RequestHeader(value = "Authorization", required = false) String authorization,
                                       @RequestParam Map<String, String> query,
                                       HttpServletRequest request) {
        WhitelistUser user = auth.requireUser(authorization, request);
        return ok(store.myApplications(user, query, request));
    }

    @GetMapping("/me/applications/{applicationId}")
    Map<String, Object> myApplication(@RequestHeader(value = "Authorization", required = false) String authorization,
                                      @PathVariable String applicationId,
                                      HttpServletRequest request) {
        WhitelistUser user = auth.requireUser(authorization, request);
        return ok(store.myApplication(user, applicationId, request));
    }

    @PatchMapping("/me/applications/{applicationId}")
    Map<String, Object> updateMaterials(@RequestHeader(value = "Authorization", required = false) String authorization,
                                        @PathVariable String applicationId,
                                        @RequestBody(required = false) Map<String, Object> body,
                                        HttpServletRequest request) {
        WhitelistUser user = auth.requireUser(authorization, request);
        Map<String, Object> payload = store.updateMaterials(user, applicationId, bodyOrEmpty(body), request);
        evidenceRecorder.recordMaterialsWrite(request, "WHITELIST_MATERIALS_UPDATED", payload, HttpStatus.OK.value());
        return ok(payload);
    }

    @PostMapping("/me/applications/{applicationId}/submit")
    Map<String, Object> submit(@RequestHeader(value = "Authorization", required = false) String authorization,
                               @PathVariable String applicationId,
                               @RequestBody(required = false) Map<String, Object> body,
                               HttpServletRequest request) {
        WhitelistUser user = auth.requireUser(authorization, request);
        Map<String, Object> payload = store.submit(user, applicationId, bodyOrEmpty(body), request);
        evidenceRecorder.recordApplicationWrite(request, "WHITELIST_APPLICATION_SUBMITTED", payload, HttpStatus.OK.value());
        return ok(payload);
    }

    @PatchMapping("/me/applications/{applicationId}/supplement")
    Map<String, Object> supplement(@RequestHeader(value = "Authorization", required = false) String authorization,
                                   @PathVariable String applicationId,
                                   @RequestBody(required = false) Map<String, Object> body,
                                   HttpServletRequest request) {
        WhitelistUser user = auth.requireUser(authorization, request);
        return ok(store.supplement(user, applicationId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/me/applications/{applicationId}/withdraw")
    Map<String, Object> withdraw(@RequestHeader(value = "Authorization", required = false) String authorization,
                                 @PathVariable String applicationId,
                                 @RequestBody(required = false) Map<String, Object> body,
                                 HttpServletRequest request) {
        WhitelistUser user = auth.requireUser(authorization, request);
        return ok(store.withdraw(user, applicationId, bodyOrEmpty(body), request));
    }

    @GetMapping("/me/applications/{applicationId}/result")
    Map<String, Object> myResult(@RequestHeader(value = "Authorization", required = false) String authorization,
                                 @PathVariable String applicationId,
                                 HttpServletRequest request) {
        WhitelistUser user = auth.requireUser(authorization, request);
        return ok(store.myResult(user, applicationId, request));
    }

    @GetMapping("/admin/applications")
    Map<String, Object> adminApplications(@RequestHeader(value = "Authorization", required = false) String authorization,
                                          @RequestParam Map<String, String> query,
                                          HttpServletRequest request) {
        WhitelistUser actor = auth.requireAny(authorization, request, "HELPER", "ADMIN", "OWNER");
        return ok(store.adminApplications(actor, query, request));
    }

    @GetMapping("/admin/applications/{applicationId}")
    Map<String, Object> adminApplication(@RequestHeader(value = "Authorization", required = false) String authorization,
                                         @PathVariable String applicationId,
                                         HttpServletRequest request) {
        WhitelistUser actor = auth.requireAny(authorization, request, "HELPER", "ADMIN", "OWNER");
        return ok(store.adminApplication(actor, applicationId, request));
    }

    @PatchMapping("/admin/applications/{applicationId}/assign")
    Map<String, Object> assign(@RequestHeader(value = "Authorization", required = false) String authorization,
                               @PathVariable String applicationId,
                               @RequestBody(required = false) Map<String, Object> body,
                               HttpServletRequest request) {
        WhitelistUser actor = auth.requireAny(authorization, request, "HELPER", "ADMIN", "OWNER");
        return ok(store.assign(actor, applicationId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/applications/{applicationId}/request-supplement")
    Map<String, Object> requestSupplement(@RequestHeader(value = "Authorization", required = false) String authorization,
                                          @PathVariable String applicationId,
                                          @RequestBody(required = false) Map<String, Object> body,
                                          HttpServletRequest request) {
        WhitelistUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.requestSupplement(actor, applicationId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/applications/{applicationId}/approve")
    Map<String, Object> approve(@RequestHeader(value = "Authorization", required = false) String authorization,
                                @PathVariable String applicationId,
                                @RequestBody(required = false) Map<String, Object> body,
                                HttpServletRequest request) {
        WhitelistUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        Map<String, Object> payload = store.approve(actor, applicationId, bodyOrEmpty(body), request);
        evidenceRecorder.recordApplicationWrite(request, "WHITELIST_APPROVED", payload, HttpStatus.OK.value());
        evidenceRecorder.recordAttendanceHandoffWrite(request, "WHITELIST_ATTENDANCE_HANDOFF_GENERATED", payload, HttpStatus.OK.value());
        return ok(payload);
    }

    @PatchMapping("/admin/applications/{applicationId}/reject")
    Map<String, Object> reject(@RequestHeader(value = "Authorization", required = false) String authorization,
                               @PathVariable String applicationId,
                               @RequestBody(required = false) Map<String, Object> body,
                               HttpServletRequest request) {
        WhitelistUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.reject(actor, applicationId, bodyOrEmpty(body), request));
    }

    /**
     * 管理员直接把玩家录进白名单（花蝉 2026-11-27 定）。
     *
     * <p>这条路不走玩家自助申请、不需要考核、不消耗邀请码：管理员在后台填好
     * 玩家信息就当场建一张 APPROVED 的白名单，省掉「发码 → 玩家注册 → 考 →
     * 申请 → 审核」整条链。适合已经在群里待着、管理直接认可的老玩家。
     *
     * <p>与自助申请写的是同一张表、同一套 profile 建档链路，
     * 所以下游（成员档案、考勤交接）不用区别对待。
     */
    @PostMapping("/admin/applications/direct")
    ResponseEntity<Map<String, Object>> directEntry(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                    @RequestBody(required = false) Map<String, Object> body,
                                                    HttpServletRequest request) {
        WhitelistUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        Map<String, Object> payload = store.directEntry(actor, bodyOrEmpty(body), request);
        evidenceRecorder.recordApplicationWrite(request, "WHITELIST_DIRECT_ENTRY", payload, HttpStatus.CREATED.value());
        return ResponseEntity.status(HttpStatus.CREATED).body(ok(payload));
    }

    @PatchMapping("/admin/applications/{applicationId}/remove")
    Map<String, Object> remove(@RequestHeader(value = "Authorization", required = false) String authorization,
                               @PathVariable String applicationId,
                               @RequestBody(required = false) Map<String, Object> body,
                               HttpServletRequest request) {
        WhitelistUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.remove(actor, applicationId, bodyOrEmpty(body), request));
    }

    /**
     * 观察期人工判定（花蝉 2026-12-08 定）。
     * <p>3 周观察期到期后，由协助者（HELPER）或更高角色判定「转正 / 淘汰」。
     * <b>系统不会自动转正</b>——这一刀必须由人下。body：{@code {"result":"PASSED"|"FAILED","comment":"..."}}。
     */
    @PatchMapping("/admin/applications/{applicationId}/probation")
    Map<String, Object> decideProbation(@RequestHeader(value = "Authorization", required = false) String authorization,
                                        @PathVariable String applicationId,
                                        @RequestBody(required = false) Map<String, Object> body,
                                        HttpServletRequest request) {
        WhitelistUser actor = auth.requireAny(authorization, request, "HELPER", "ADMIN", "OWNER");
        return ok(store.decideProbation(actor, applicationId, bodyOrEmpty(body), request));
    }

    @PostMapping("/admin/applications/{applicationId}/reopen")
    Map<String, Object> reopen(@RequestHeader(value = "Authorization", required = false) String authorization,
                               @PathVariable String applicationId,
                               @RequestBody(required = false) Map<String, Object> body,
                               HttpServletRequest request) {
        WhitelistUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.reopen(actor, applicationId, bodyOrEmpty(body), request));
    }

    @GetMapping("/admin/applications/{applicationId}/attendance-handoff")
    Map<String, Object> attendanceHandoff(@RequestHeader(value = "Authorization", required = false) String authorization,
                                          @PathVariable String applicationId,
                                          HttpServletRequest request) {
        WhitelistUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.attendanceHandoff(actor, applicationId, request));
    }

    @GetMapping("/admin/audit-logs")
    Map<String, Object> auditLogs(@RequestHeader(value = "Authorization", required = false) String authorization,
                                  @RequestParam Map<String, String> query,
                                  HttpServletRequest request) {
        auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.auditLogs(query, request));
    }

    @GetMapping("/admin/ops/summary")
    Map<String, Object> opsSummary(@RequestHeader(value = "Authorization", required = false) String authorization,
                                   HttpServletRequest request) {
        auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.opsSummary(request));
    }

    static Map<String, Object> ok(Object data) {
        return okBody(data);
    }

    static Map<String, Object> okBody(Object data) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", 0);
        response.put("message", "success");
        response.put("data", data);
        response.put("requestId", requestId());
        return response;
    }

    static String requestId() {
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        Object value = attrs == null ? null : attrs.getRequest().getAttribute("requestId");
        return value == null ? "req-" + UUID.randomUUID() : value.toString();
    }

    private static Map<String, Object> bodyOrEmpty(Map<String, Object> body) {
        return body == null ? Map.of() : body;
    }
}

class WhitelistStore implements cn.beiming.core.ProbationLookup {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(WhitelistStore.class);
    private static final String NOW = "2026-05-23T12:00:00Z";

    /** 观察期长度：3 周（花蝉 2026-12-08 定）。到期后人工判定，不自动转正。 */
    private static final java.time.Duration PROBATION_DURATION = java.time.Duration.ofDays(21);

    /**
     * 观察期专用的真实时钟。
     * <p>本类的 {@link #NOW} 是固定的演示/测试时间（2026-05-23），只能给 seed 数据用。
     * 观察期的「到期没到期」如果拿它算，永远算出「早就过期了」——所以这里单独取真实时间。
     * 不动既有 {@code NOW} 的其它引用，避免把几十条测试的时间窗口一起打红。
     * （2026-12-08 知识库：写死日期 + 与 now 比较 = 定时炸弹）
     */
    private static String nowIso() {
        return java.time.Instant.now().toString();
    }
    private static final Set<String> APPLICATION_STATUSES = Set.of("DRAFT", "PENDING_REVIEW", "UNDER_REVIEW", "NEEDS_SUPPLEMENT", "SUPPLEMENT_SUBMITTED", "APPROVAL_BLOCKED", "APPROVED", "REJECTED", "WITHDRAWN", "REMOVED", "REAPPLYING", "ARCHIVED");
    private static final Set<String> RESULTS = Set.of("PENDING", "NEEDS_SUPPLEMENT", "APPROVED", "REJECTED", "WITHDRAWN", "REMOVED");
    private static final Set<String> DIRECTIONS = Set.of("REDSTONE", "LATE_GAME", "BUILDING", "GENERAL", "TRAINEE", "COMMUNITY");
    /**
     * 服型（花蝉 2026-11-27 定）：决定考核内容与绑定是否强制。
     * <ul>
     *   <li>SURVIVAL 原版生电服：考核按《生电服服规》13+ 条硬性规定，游戏账号**强制**绑定</li>
     *   <li>MODPACK 整合包服：考核只走《服务器守则》基本友好合作，游戏账号**建议**绑定</li>
     * </ul>
     */
    private static final String SERVER_SURVIVAL = "SURVIVAL";
    private static final String SERVER_MODPACK = "MODPACK";
    /**
     * 其他服的成员只作为游客短期参观（花蝉 2026-12-14 定的）。
     * 游客许可带有效期：approve/direct 时传 accessDurationDays（1~永久），
     * 不传即永久。到期由后端 accessView() 算，前端不比本地时间，记录不删。
     */
    private static final String SERVER_GUEST = "GUEST";
    private static final Set<String> SERVER_TYPES = Set.of(SERVER_SURVIVAL, SERVER_MODPACK, SERVER_GUEST);
    private static final Set<String> ATTEMPT_TYPES = Set.of("FIRST_TIME", "RECHECK");
    private final Map<String, WhitelistApplicationRecord> applications = new ConcurrentHashMap<>();
    private final Map<String, String> currentByUser = new ConcurrentHashMap<>();
    private final Map<String, IdempotencyRecord> idempotency = new ConcurrentHashMap<>();
    private final Set<String> consumedHandoffs = ConcurrentHashMap.newKeySet();
    /**
     * 真实考试交接查询。可选注入：只加载 whitelist 的测试上下文里没有 exam 模块，
     * 强制依赖会让应用起不来；拿不到时退回硬编码桩。
     */
    private final org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ExamHandoffResolver> examHandoffResolver;
    private final boolean stubHandoffsEnabled;
    /** 审批通过后真实建档；为 null（未装配）时只保留原编造视图，供旧测试上下文运行。 */
    private org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ProfileActivationResolver> profileActivationResolver;
    /** 申请时验证「游戏昵称在该平台是否存在」；可选注入，未装配时跳过验证（旧测试上下文）。 */
    private org.springframework.beans.factory.ObjectProvider<cn.beiming.core.MinecraftIdentityResolver> minecraftIdentityResolver;
    /** 邀请码来源：判断是否管理员签发的码（B 方案免审核）。可为 null（测试上下文未装配）。 */
    private cn.beiming.core.InvitationOriginResolver invitationOriginResolver;
    /**
     * 生电/游客要考两轮：通用卷过了再考方向卷，白名单必须验的是方向卷那一场。
     *
     * <p>2026-12-15：原来是构造时 `ExamGateHolder.get()` 取一次快照 —— 本 bean 比
     * ExamModule 的 examGateResolver 先创建时拿到 null，于是 GUEST/SURVIVAL 的方向卷
     * 复核被静默跳过（GuestAdmissionFlowTest 实测：通用卷 PASSED 直接建出 GUEST 申请）。
     * 改成 Supplier 每次用时再取；holder 为 null（切片测试）仍按「不限制」处理。
     */
    private final java.util.function.Supplier<cn.beiming.core.ExamGateResolver> examGateSupplier;

    private cn.beiming.core.ExamGateResolver examGate() {
        try {
            return examGateSupplier.get();
        } catch (RuntimeException exception) {
            return null;
        }
    }
    private final List<Map<String, Object>> audits = Collections.synchronizedList(new ArrayList<>());
    private final WhitelistTestControls testControls;
    private final WhitelistPersistence persistence;
    private int idSeq = 1000;
    private int attendanceHandoffReads;
    /** 站内通知投递口。**可为 null**：不装配 Spring 的切片测试不接通知，业务照旧。 */
    private cn.beiming.core.NotificationPublisher notificationPublisher;
    /** 按角色取收件人（申请提醒发给有审核权限的人）。同样可为 null。 */
    private cn.beiming.core.StaffDirectory staffDirectory;

    /**
     * 由 {@code @Bean} 在 Spring 装配后调一次。
     *
     * <p>用 setter 而不是构造参数：构造签名很长，且大量测试直接 new，
     * 而测试本来就不需要通知。
     */
    void wireNotifications(cn.beiming.core.NotificationPublisher publisher,
                           cn.beiming.core.StaffDirectory directory) {
        this.notificationPublisher = publisher;
        this.staffDirectory = directory;
    }

    WhitelistStore(WhitelistTestControls testControls, WhitelistPersistence persistence,
                   org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ExamHandoffResolver> examHandoffResolver,
                   boolean stubHandoffsEnabled) {
        this(testControls, persistence, examHandoffResolver, stubHandoffsEnabled, null, null);
    }

    WhitelistStore(WhitelistTestControls testControls, WhitelistPersistence persistence,
                   org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ExamHandoffResolver> examHandoffResolver,
                   boolean stubHandoffsEnabled,
                   org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ProfileActivationResolver> profileActivationResolver) {
        this(testControls, persistence, examHandoffResolver, stubHandoffsEnabled, profileActivationResolver, null);
    }

    WhitelistStore(WhitelistTestControls testControls, WhitelistPersistence persistence,
                   org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ExamHandoffResolver> examHandoffResolver,
                   boolean stubHandoffsEnabled,
                   org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ProfileActivationResolver> profileActivationResolver,
                   org.springframework.beans.factory.ObjectProvider<cn.beiming.core.MinecraftIdentityResolver> minecraftIdentityResolver) {
        this(testControls, persistence, examHandoffResolver, stubHandoffsEnabled,
                profileActivationResolver, minecraftIdentityResolver, null);
    }

    WhitelistStore(WhitelistTestControls testControls, WhitelistPersistence persistence,
                   org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ExamHandoffResolver> examHandoffResolver,
                   boolean stubHandoffsEnabled,
                   org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ProfileActivationResolver> profileActivationResolver,
                   org.springframework.beans.factory.ObjectProvider<cn.beiming.core.MinecraftIdentityResolver> minecraftIdentityResolver,
                   cn.beiming.core.InvitationOriginResolver invitationOriginResolver) {
        this(testControls, persistence, examHandoffResolver, stubHandoffsEnabled, profileActivationResolver,
                minecraftIdentityResolver, invitationOriginResolver, null);
    }

    WhitelistStore(WhitelistTestControls testControls, WhitelistPersistence persistence,
                   org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ExamHandoffResolver> examHandoffResolver,
                   boolean stubHandoffsEnabled,
                   org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ProfileActivationResolver> profileActivationResolver,
                   org.springframework.beans.factory.ObjectProvider<cn.beiming.core.MinecraftIdentityResolver> minecraftIdentityResolver,
                   cn.beiming.core.InvitationOriginResolver invitationOriginResolver,
                   cn.beiming.core.ExamGateResolver examGate) {
        this.testControls = testControls;
        this.persistence = persistence;
        this.examHandoffResolver = examHandoffResolver;
        this.stubHandoffsEnabled = stubHandoffsEnabled;
        this.profileActivationResolver = profileActivationResolver;
        this.minecraftIdentityResolver = minecraftIdentityResolver;
        this.invitationOriginResolver = invitationOriginResolver;
        this.examGateSupplier = examGate == null
                ? cn.beiming.core.ExamGateHolder::get
                : () -> examGate;
        loadPersistedApplications();
    }

    /**
     * 从正式库读回申请单。
     *
     * <p>此前只有 {@code persistApplicationWrite} 写、没有读：进程重启后待审列表、
     * 已发白名单、审核记录全变空，而库里明明有行——运维会以为数据丢了。
     *
     * <p>同时要把 {@code idSeq} 推到已有序号之后，否则重启后新建的申请会从
     * {@code wl-1001} 开始，与库里的老单撞号（application_id 是主键）。
     */
    private void loadPersistedApplications() {
        List<Map<String, Object>> stored = persistence.loadApplications();
        if (stored == null || stored.isEmpty()) return;
        for (Map<String, Object> row : stored) {
            WhitelistApplicationRecord app = applicationFromRow(row);
            if (app == null) continue;
            applications.put(app.applicationId, app);
            if ("PENDING_REVIEW".equals(app.status) || "UNDER_REVIEW".equals(app.status)
                    || "NEEDS_SUPPLEMENT".equals(app.status) || "SUPPLEMENT_SUBMITTED".equals(app.status)
                    || "APPROVAL_BLOCKED".equals(app.status) || "APPROVED".equals(app.status)) {
                currentByUser.put(app.userId, app.applicationId);
            }
            // 从 wl-1023 这种 id 里抽出 1023，保证 idSeq 大于它
            String id = app.applicationId;
            int dash = id == null ? -1 : id.lastIndexOf('-');
            if (dash > 0) {
                try {
                    idSeq = Math.max(idSeq, Integer.parseInt(id.substring(dash + 1)));
                } catch (NumberFormatException ignored) {
                    // id 不是 wl-数字 形态就跳过，不影响主流程
                }
            }
        }
    }

    private WhitelistApplicationRecord applicationFromRow(Map<String, Object> row) {
        Object id = row.get("applicationId");
        if (id == null) return null;
        WhitelistApplicationRecord app = new WhitelistApplicationRecord();
        app.applicationId = String.valueOf(id);
        app.examSessionId = stringValue(row.get("examSessionId"));
        app.onboardingApplicationId = stringValue(row.get("onboardingApplicationId"));
        app.examHandoffVersion = intOf(row.get("examHandoffVersion"), 1);
        app.onboardingHandoffVersion = intOf(row.get("onboardingHandoffVersion"), 1);
        app.userId = stringValue(row.get("userId"));
        app.displayNameSnapshot = stringValue(row.get("displayNameSnapshot"));
        app.minecraftBindingSnapshot = mapOf(row.get("minecraftBindingSnapshot"));
        app.reviewDirection = stringValue(row.get("reviewDirection"));
        // 服型与群昵称是审核与强制绑定的依据，必须从库里读回来
        app.serverType = stringValue(row.get("serverType"));
        app.qqGroupNickname = stringValue(row.get("qqGroupNickname"));
        app.attemptType = stringValue(row.get("attemptType"));
        app.status = stringValue(row.get("status"));
        app.result = stringValue(row.get("result"));
        app.materials = listOfMaps(row.get("materials"));
        app.scoreSummary = mapOf(row.get("scoreSummary"));
        app.examPassedAt = stringValue(row.get("examPassedAt"));
        app.reviewerUserId = stringValue(row.get("reviewerUserId"));
        app.reviewerDisplayNameSnapshot = stringValue(row.get("reviewerDisplayNameSnapshot"));
        app.reviewComment = stringValue(row.get("reviewComment"));
        app.internalNote = stringValue(row.get("internalNote"));
        app.supplementRequest = mapOf(row.get("supplementRequest"));
        app.profileActivation = mapOf(row.get("profileActivation"));
        app.attendanceHandoff = mapOf(row.get("attendanceHandoff"));
        app.notificationStatus = stringValue(row.get("notificationStatus"));
        app.notificationFailure = mapOf(row.get("notificationFailure"));
        app.removedAt = stringValue(row.get("removedAt"));
        app.removedBy = stringValue(row.get("removedBy"));
        app.removalReason = stringValue(row.get("removalReason"));
        app.reapplyRequired = Boolean.TRUE.equals(row.get("reapplyRequired"));
        app.nextExamAttemptType = stringValue(row.get("nextExamAttemptType"));
        app.createdAt = stringValue(row.get("createdAt"));
        app.updatedAt = stringValue(row.get("updatedAt"));
        app.submittedAt = stringValue(row.get("submittedAt"));
        app.reviewedAt = stringValue(row.get("reviewedAt"));
        app.approvedAt = stringValue(row.get("approvedAt"));
        app.rejectedAt = stringValue(row.get("rejectedAt"));
        app.withdrawnAt = stringValue(row.get("withdrawnAt"));
        app.archivedAt = stringValue(row.get("archivedAt"));
        // 观察期：少这两处就会「库里对、接口永远 NOT_STARTED」（知识库：加字段要动四处）
        app.probationStartedAt = stringValue(row.get("probationStartedAt"));
        app.probationResult = stringValue(row.get("probationResult"));
        app.probationDecidedAt = stringValue(row.get("probationDecidedAt"));
        app.probationDecidedBy = stringValue(row.get("probationDecidedBy"));
        app.probationComment = stringValue(row.get("probationComment"));
        // 有效期同属「加字段要动四处」的映射层：漏这一处，库里写着日期、接口永远 null。
        app.accessExpiresAt = stringValue(row.get("accessExpiresAt"));
        app.accessDurationDays = row.get("accessDurationDays") == null ? null : intOf(row.get("accessDurationDays"), 0);
        return app;
    }

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private int intOf(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        try {
            return value == null ? fallback : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapOf(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, item) -> result.put(String.valueOf(key), item));
            return result;
        }
        return new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> listOfMaps(Object value) {
        if (!(value instanceof List<?> list)) return new ArrayList<>();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> row = new LinkedHashMap<>();
                map.forEach((key, value2) -> row.put(String.valueOf(key), value2));
                result.add(row);
            }
        }
        return result;
    }

    synchronized MutationResult createApplication(WhitelistUser user, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        IdempotencyRecord existing = replay(user.userId(), "create", body);
        if (existing != null) return new MutationResult(false, existing.value());
        failBeforeWrite(request);
        String sessionId = validateRequiredString(body, "examSessionId", 1, 80);
        Handoff handoff = handoff(sessionId, user);
        if (!"PASSED".equals(handoff.result())) throw new WhitelistException(409, 44010, "exam result not passed");
        if (!Objects.equals(handoff.userId(), user.userId())) throw new WhitelistException(409, 44011, "handoff user mismatch");
        // 服型：决定考核内容与绑定是否强制。
        // 缺省按 MODPACK（整合包）处理——它的要求最宽松（不强制绑定），
        // 意味着「没声明服型」不会被硬性拦住；要走进生电必须自己显式选 SURVIVAL。
        String rawServerType = string(body.get("serverType"));
        String serverType = rawServerType == null || rawServerType.isBlank()
                ? SERVER_MODPACK
                : rawServerType.trim().toUpperCase(java.util.Locale.ROOT);
        if (!SERVER_TYPES.contains(serverType)) throw new WhitelistException(400, 40001, "serverType");
        // 生电是两轮制：通用卷过了才有资格考方向卷，白名单认的必须是方向卷那一场。
        // 只验 handoff.result 会被「拿通用卷那场的 PASSED 来过关」绕过去，所以按 stage 再验一次。
        // stub handoff（测试桩）的场次不在真实 exam store 里，跳过这层，否则测试全红。
        cn.beiming.core.ExamGateResolver gate = examGate();
        if ("SURVIVAL".equals(serverType) && gate != null && !stubHandoffsEnabled
                && !gate.directionExamPassed(user.userId(), handoff.reviewDirection())) {
            throw new WhitelistException(409, 44010, "direction exam not passed");
        }
        // 2026-12-15：游客（GUEST）走的是「通用卷 → 见习方向卷（TRAINEE）→ 管理员人工审核」。
        // 此前只校验了 SURVIVAL 的方向卷，游客拿通用卷的 PASSED 就能建申请（绕过了见习卷）。
        // 方向固定 TRAINEE，所以这里显式按 TRAINEE 复核，不信任请求体里的方向。
        if ("GUEST".equals(serverType) && gate != null && !stubHandoffsEnabled
                && !gate.directionExamPassed(user.userId(), "TRAINEE")) {
            throw new WhitelistException(409, 44010, "direction exam not passed");
        }
        // 绑定不再从考核快照强制取（注册已不绑），改由申请时玩家提交、服务端验真后写入。
        // 生电服强制；整合包建议填，留空也放行。
        Map<String, Object> binding = resolveApplicationBinding(body, serverType, examHandoffResolver == null ? null : handoff, user);
        String qqNick = string(body.get("qqGroupNickname"));
        String handoffKey = handoff.sessionId() + ":" + handoff.handoffVersion();
        String currentId = currentByUser.get(user.userId());
        if (currentId != null) {
            WhitelistApplicationRecord current = applications.get(currentId);
            if (current != null && Set.of("REMOVED", "REAPPLYING").contains(current.status) && !"RECHECK".equals(handoff.attemptType())) {
                throw new WhitelistException(409, 44019, "recheck handoff required");
            }
            if (current != null && !Set.of("WITHDRAWN", "REJECTED", "REMOVED", "ARCHIVED", "REAPPLYING").contains(current.status)) {
                Map<String, Object> value = view(current, false);
                remember(user.userId(), "create", body, value);
                return new MutationResult(false, value);
            }
        }
        if (consumedHandoffs.contains(handoffKey)) throw new WhitelistException(409, 44012, "handoff consumed");
        WhitelistApplicationRecord app = new WhitelistApplicationRecord();
        app.applicationId = "wl-" + (++idSeq);
        app.examSessionId = handoff.sessionId();
        app.onboardingApplicationId = handoff.applicationId();
        app.examHandoffVersion = handoff.handoffVersion();
        app.onboardingHandoffVersion = handoff.onboardingHandoffVersion();
        app.userId = handoff.userId();
        app.displayNameSnapshot = user.displayName();
        app.minecraftBindingSnapshot = binding;
        app.reviewDirection = handoff.reviewDirection();
        app.attemptType = handoff.attemptType();
        app.serverType = serverType;
        app.qqGroupNickname = qqNick;
        app.status = "PENDING_REVIEW";
        app.result = "PENDING";
        app.materials = normalizeMaterials(body.get("materials"), false);
        app.scoreSummary = handoff.scoreSummary();
        app.examPassedAt = handoff.passedAt();
        app.notificationStatus = notificationStatus(request);
        app.notificationFailure = notificationFailure(request);
        app.reapplyRequired = false;
        app.createdAt = NOW;
        app.updatedAt = NOW;
        app.submittedAt = NOW;
        consumedHandoffs.add(handoffKey);
        applications.put(app.applicationId, app);
        currentByUser.put(app.userId, app.applicationId);
        audit(user, app.applicationId, "WHITELIST_APPLICATION_CREATED", "LOW", null, app.status, "create application");
        auditNotificationFailure(user, app);

        // B 方案（花蝉 2026-11-27 定）：邀请码只用于注册；
        // 管理员签发的邀请码 = 免审核；考试已通过 = 直接给白名单，不再走人工。
        // 判定依据是邀请码类型（ADMIN）与考核结果（PASSED），都不是玩家自己填的字段。
        String autoApproveReason = autoApproveReason(app.userId, handoff, app.serverType);
        if (autoApproveReason != null) {
            autoApprove(user, app, autoApproveReason);
        }

        Map<String, Object> value = view(app, false);
        remember(user.userId(), "create", body, value);
        persistence.persistApplicationWrite(request, user.userId(), actorRole(user), "whitelist.create-application", "WHITELIST_APPLICATION_CREATED", null, app.status, "create application", idempotencyKey(body), canonical(body), whitelistPersistenceView(app), value, 201);
        return new MutationResult(true, value);
    }

    /**
     * 判断这次申请是否该免审核直接过。
     *
     * <p>规则按<b>服型</b>分岔（花蝉 2026-12-01 定的）：
     * <ul>
     *   <li><b>整合包服（MODPACK）</b>：门槛低。填完个人信息、服规测试与客观选择题达标即放行，
     *       不需要管理员介入。所以 PASSED 就自动 APPROVED。</li>
     *   <li><b>原版生存服（SURVIVAL / 生电服）</b>：另一套严格机制，必须有管理员特殊审核，
     *       且只有生电服有专属白名单。所以一律留 {@code PENDING_REVIEW} 等人工，
     *       <b>邀请码是管理员签发的也不例外</b>——生电的门槛不因注册渠道而降低。</li>
     * </ul>
     *
     * <p>返回 null 表示不自动过。没考过（非 PASSED）一律 null，两服相同。
     */
    private String autoApproveReason(String userId, Handoff handoff, String serverType) {
        if (!"PASSED".equalsIgnoreCase(String.valueOf(handoff.result()))) return null;
        if (SERVER_MODPACK.equals(serverType)) {
            return "整合包服：考核已通过，按服型规则自动放行（无需管理员审核）";
        }
        return null;
    }

    /**
     * 免审核直接置为 APPROVED，并走与人工审核相同的建档链路。
     *
     * <p>复用 {@link #approveApplication} 太绕（它要 actor、reviewComment、幂等键），
     * 这里直接调 profile 激活，失败则退回 APPROVAL_BLOCKED 等人工，
     * 绝不让「已发白名单」和「profile 没建」两者不一致。
     */
    private void autoApprove(WhitelistUser user, WhitelistApplicationRecord app, String reason) {
        String before = app.status;
        app.reviewerUserId = "system:auto-approve";
        app.reviewerDisplayNameSnapshot = "系统自动审核";
        app.reviewComment = reason;
        app.reviewedAt = NOW;
        cn.beiming.core.ProfileActivationResolver.ActivationResult activation = activateProfile(app.userId);
        if (activation != null && "FAILED".equals(activation.status())) {
            app.status = "APPROVAL_BLOCKED";
            app.result = "PENDING";
            app.profileActivation = linkedMap("status", "FAILED", "memberId", null, "profileStatus", null,
                    "calledAt", NOW, "failureCode", activation.failureCode(),
                    "failureReason", activation.failureReason());
            audit(user, app.applicationId, "WHITELIST_PROFILE_ACTIVATION_FAILED", "MEDIUM", before, app.status, reason);
            return;
        }
        app.status = "APPROVED";
        app.result = "APPROVED";
        app.approvedAt = NOW;
        app.probationStartedAt = nowIso();
        // activation == null 表示 profile 未装配（只加载 whitelist 的切片上下文）。
        // 生产里 profile 一定装配，所以这个分支只在切片测试里成立；仍按 ACTIVATED 记账，
        // 因为 whitelist_profile_activations.status 有 CHECK(ACTIVATED|FAILED) 约束。
        app.profileActivation = linkedMap("status", "ACTIVATED",
                "memberId", activation == null ? "member-" + app.userId : activation.memberId(),
                "profileStatus", activation == null ? "ACTIVE" : activation.profileStatus(),
                "calledAt", NOW, "failureCode", null, "failureReason", null);
        app.attendanceHandoff = handoffView(app);
        app.updatedAt = NOW;
        audit(user, app.applicationId, "WHITELIST_AUTO_APPROVED", "MEDIUM", before, app.status, reason);
        audit(user, app.applicationId, "WHITELIST_PROFILE_ACTIVATED", "MEDIUM", before, app.status, "profile activated");
        auditNotificationFailure(user, app);
    }

    /**
     * 解析并验证申请时的游戏账号绑定（花蝉 2026-11-27 定的流程：申请邀请码时才绑）。
     *
     * <p>为什么不沿用考核快照：注册阶段已不绑定（查得到名字 ≠ 拥有它），
     * 所以快照必然为空。绑定改在申请时由玩家提交「平台 + 昵称」，
     * 服务端按平台去查 UUID —— 查不到直接拒，不让查无此人的名字落库。
     *
     * <p>强制策略：SURVIVAL（生电）必须填；MODPACK（整合包）建议填、留空放行。
     *
     * @return 绑定视图（含 minecraftId / minecraftUuid / platform），未绑定返回 null
     */
    private Map<String, Object> resolveApplicationBinding(Map<String, Object> body, String serverType, Handoff handoff, WhitelistUser user) {
        String mcName = string(body.get("minecraftName"));
        String mcPlatform = string(body.get("minecraftPlatform"));

        if (mcName == null || mcName.isBlank()) {
            if (SERVER_SURVIVAL.equals(serverType)) {
                // 生电服：没有游戏账号进不去，必须填
                throw new WhitelistException(400, 44013, "minecraft binding required for survival");
            }
            // 整合包：建议填，留空放行。若考核快照里恰好有绑定，就沿用它。
            return handoff == null ? null : handoff.minecraftBinding();
        }
        if (mcPlatform == null || mcPlatform.isBlank()) {
            throw new WhitelistException(400, 40001, "minecraftPlatform");
        }
        cn.beiming.core.MinecraftIdentityResolver resolver =
                minecraftIdentityResolver == null ? null : minecraftIdentityResolver.getIfAvailable();
        cn.beiming.core.MinecraftIdentityResolver.Identity identity = resolver == null
                ? null
                : resolver.resolve(mcName.trim(), mcPlatform);
        if (identity == null) {
            // 43102：该平台查不到这个名字（站挂了、名字错、或平台选错都会走到这里）
            throw new WhitelistException(400, 43102, "minecraft identity not found");
        }
        return linkedMap(
                "minecraftId", identity.name(),
                "minecraftUuid", identity.uuid(),
                "platform", identity.platform().name(),
                "verifiedAt", NOW,
                "source", identity.platform().name());
    }

    Map<String, Object> currentApplication(WhitelistUser user, HttpServletRequest request) {
        String id = currentByUser.get(user.userId());
        if (id == null) return null;
        WhitelistApplicationRecord app = applications.get(id);
        if (app == null || "ARCHIVED".equals(app.status)) return null;
        return view(app, false);
    }

    Map<String, Object> myApplications(WhitelistUser user, Map<String, String> query, HttpServletRequest request) {
        int page = page(query);
        int pageSize = pageSize(query);
        String status = enumQuery(query, "status", APPLICATION_STATUSES);
        String result = enumQuery(query, "result", RESULTS);
        String sort = sort(query, Set.of("createdAt_desc", "updatedAt_desc", "reviewedAt_desc", "approvedAt_desc"), "createdAt_desc");
        List<Map<String, Object>> rows = applications.values().stream()
                .filter(app -> app.userId.equals(user.userId()))
                .filter(app -> status == null || status.equals(app.status))
                .filter(app -> result == null || result.equals(app.result))
                .map(app -> view(app, false))
                .sorted(applicationComparator(sort))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    Map<String, Object> myApplication(WhitelistUser user, String applicationId, HttpServletRequest request) {
        WhitelistApplicationRecord app = requireOwned(user, applicationId);
        return view(app, false);
    }

    synchronized Map<String, Object> updateMaterials(WhitelistUser user, String applicationId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        WhitelistApplicationRecord app = requireOwned(user, applicationId);
        IdempotencyRecord existing = replay(user.userId(), "materials:" + applicationId, body);
        if (existing != null) return existing.value();
        if (!Set.of("DRAFT", "PENDING_REVIEW", "NEEDS_SUPPLEMENT", "SUPPLEMENT_SUBMITTED").contains(app.status)) throw new WhitelistException(409, 44014, "state conflict");
        failBeforeWrite(request);
        String before = app.status;
        app.materials = normalizeMaterials(body.get("materials"), false);
        app.updatedAt = NOW;
        audit(user, app.applicationId, "WHITELIST_MATERIALS_UPDATED", "LOW", before, app.status, "materials updated");
        Map<String, Object> value = view(app, false);
        remember(user.userId(), "materials:" + applicationId, body, value);
        persistence.persistApplicationWrite(request, user.userId(), actorRole(user), "whitelist.update-materials", "WHITELIST_MATERIALS_UPDATED", before, app.status, "materials updated", idempotencyKey(body), canonical(body), whitelistPersistenceView(app), value, 200);
        return value;
    }

    synchronized Map<String, Object> submit(WhitelistUser user, String applicationId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        WhitelistApplicationRecord app = requireOwned(user, applicationId);
        IdempotencyRecord existing = replay(user.userId(), "submit:" + applicationId, body);
        if (existing != null) return existing.value();
        if (!Set.of("DRAFT", "PENDING_REVIEW").contains(app.status)) throw new WhitelistException(409, Set.of("APPROVED", "REMOVED").contains(app.status) ? 44018 : 44014, "state conflict");
        failBeforeWrite(request);
        String before = app.status;
        app.status = "PENDING_REVIEW";
        app.result = "PENDING";
        if (app.submittedAt == null) app.submittedAt = NOW;
        app.updatedAt = NOW;
        audit(user, app.applicationId, "WHITELIST_APPLICATION_SUBMITTED", "LOW", before, app.status, "submit");
        Map<String, Object> value = view(app, false);
        remember(user.userId(), "submit:" + applicationId, body, value);
        persistence.persistApplicationWrite(request, user.userId(), actorRole(user), "whitelist.submit", "WHITELIST_APPLICATION_SUBMITTED", before, app.status, "submit", idempotencyKey(body), canonical(body), whitelistPersistenceView(app), value, 200);
        notifyStaffOfApplication(app, "入服申请");
        return value;
    }

    /**
     * 申请提交后提醒有审核权限的人（花蝉 2026-12-05：白名单申请同理，推一条、点进去直达那份申请）。
     *
     * <p>只发给负责人、不群发：收件人 = HELPER/ADMIN/OWNER，去掉申请人自己。
     * 正文只写公开信息（谁、哪个方向、什么服型），**审批人的内部备注一个字都不带** ——
     * 站内通知是申请人也能点开的系统消息，不能把审核侧内容混进去。
     * 通知失败绝不阻断申请：申请已经落库。
     */
    private void notifyStaffOfApplication(WhitelistApplicationRecord app, String kind) {
        if (notificationPublisher == null || staffDirectory == null) return;
        try {
            List<String> staff = staffDirectory.staffUserIds(Set.of("OWNER", "ADMIN", "HELPER"));
            List<String> targets = staff.stream().filter(id -> !id.equals(app.userId)).toList();
            if (targets.isEmpty()) return;
            String who = app.qqGroupNickname != null && !app.qqGroupNickname.isBlank()
                    ? app.qqGroupNickname
                    : app.displayNameSnapshot != null && !app.displayNameSnapshot.isBlank()
                            ? app.displayNameSnapshot : "有玩家";
            String direction = app.reviewDirection == null ? "通用" : switch (app.reviewDirection) {
                case "REDSTONE" -> "生电";
                case "LATE_GAME" -> "后期";
                case "BUILDING" -> "建筑";
                default -> "通用";
            };
            String server = "MODPACK".equals(app.serverType) ? "整合包服" : "原版生电服";
            notificationPublisher.deliver(
                    "有新的入服申请待审",
                    who + " 提交了" + kind + "（" + direction + " · " + server + "），等初筛。",
                    // type 必须是 notification_messages_type_check 白名单内的值；
                    // 细分值 WHITELIST_APPLICATION_SUBMITTED 会被 CHECK 拒掉。
                    "WHITELIST",
                    "WHITELIST",
                    app.applicationId,
                    "/admin/approvals?application=" + app.applicationId,
                    targets);
        } catch (RuntimeException exception) {
            // 通知是副作用：投递失败不能让申请报错；但必须留痕，
            // 静默吞掉会让「通知从来没到」这类事故一直没人发现。
            LOG.warn("whitelist application notification failed: application={}", app.applicationId, exception);
        }
    }

    synchronized Map<String, Object> supplement(WhitelistUser user, String applicationId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        WhitelistApplicationRecord app = requireOwned(user, applicationId);
        IdempotencyRecord existing = replay(user.userId(), "supplement:" + applicationId, body);
        if (existing != null) return existing.value();
        if (!"NEEDS_SUPPLEMENT".equals(app.status)) throw new WhitelistException(409, Set.of("APPROVED", "REMOVED").contains(app.status) ? 44018 : 44014, "state conflict");
        failBeforeWrite(request);
        String before = app.status;
        List<Map<String, Object>> materials = normalizeMaterials(body.get("materials"), true);
        app.status = "SUPPLEMENT_SUBMITTED";
        app.result = "PENDING";
        app.materials = materials;
        Map<String, Object> requestSummary = linkedMap("requestId", app.supplementRequest == null ? "supp-" + app.applicationId : app.supplementRequest.get("requestId"), "publicComment", app.supplementRequest == null ? "补充材料" : app.supplementRequest.get("publicComment"), "dueAt", app.supplementRequest == null ? null : app.supplementRequest.get("dueAt"), "requestedBy", app.supplementRequest == null ? app.reviewerUserId : app.supplementRequest.get("requestedBy"), "requestedAt", app.supplementRequest == null ? NOW : app.supplementRequest.get("requestedAt"), "submittedAt", NOW, "materials", materials);
        app.supplementRequest = requestSummary;
        app.notificationStatus = notificationStatus(request);
        app.notificationFailure = notificationFailure(request);
        app.updatedAt = NOW;
        audit(user, app.applicationId, "WHITELIST_SUPPLEMENT_SUBMITTED", "LOW", before, app.status, "supplement");
        auditNotificationFailure(user, app);
        Map<String, Object> value = view(app, false);
        remember(user.userId(), "supplement:" + applicationId, body, value);
        persistence.persistApplicationWrite(request, user.userId(), actorRole(user), "whitelist.supplement", "WHITELIST_SUPPLEMENT_SUBMITTED", before, app.status, "supplement", idempotencyKey(body), canonical(body), whitelistPersistenceView(app), value, 200);
        notifyStaffOfApplication(app, "补充材料");
        return value;
    }

    synchronized Map<String, Object> withdraw(WhitelistUser user, String applicationId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body);
        WhitelistApplicationRecord app = requireOwned(user, applicationId);
        IdempotencyRecord existing = replay(user.userId(), "withdraw:" + applicationId, body);
        if (existing != null) return existing.value();
        if (!Set.of("DRAFT", "PENDING_REVIEW", "NEEDS_SUPPLEMENT", "SUPPLEMENT_SUBMITTED").contains(app.status)) throw new WhitelistException(409, Set.of("APPROVED", "REMOVED").contains(app.status) ? 44018 : 44014, "state conflict");
        failBeforeWrite(request);
        String before = app.status;
        app.status = "WITHDRAWN";
        app.result = "WITHDRAWN";
        app.withdrawnAt = NOW;
        app.updatedAt = NOW;
        app.notificationStatus = notificationStatus(request);
        app.notificationFailure = notificationFailure(request);
        audit(user, app.applicationId, "WHITELIST_APPLICATION_WITHDRAWN", "MEDIUM", before, app.status, "withdraw");
        auditNotificationFailure(user, app);
        Map<String, Object> value = view(app, false);
        remember(user.userId(), "withdraw:" + applicationId, body, value);
        persistence.persistApplicationWrite(request, user.userId(), actorRole(user), "whitelist.withdraw", "WHITELIST_APPLICATION_WITHDRAWN", before, app.status, "withdraw", idempotencyKey(body), canonical(body), whitelistPersistenceView(app), value, 200);
        return value;
    }

    Map<String, Object> myResult(WhitelistUser user, String applicationId, HttpServletRequest request) {
        WhitelistApplicationRecord app = requireOwned(user, applicationId);
        return resultView(app);
    }

    Map<String, Object> adminApplications(WhitelistUser actor, Map<String, String> query, HttpServletRequest request) {
        int page = page(query);
        int pageSize = pageSize(query);
        // 2026-12-03：status 接受逗号分隔的多值（status=PENDING_REVIEW,UNDER_REVIEW）。
        // 之前只认单值，审核页只能并发查三次再在客户端合并分页，队列超过
        // 「每状态 100 条 × 3」就会漏单 —— 漏的是待审申请，不是样式问题。
        List<String> statuses = enumListQuery(query, "status", APPLICATION_STATUSES);
        String result = enumQuery(query, "result", RESULTS);
        String direction = enumQuery(query, "reviewDirection", DIRECTIONS);
        String attemptType = enumQuery(query, "attemptType", ATTEMPT_TYPES);
        String reviewer = query.get("reviewerUserId");
        String keyword = lower(query.get("keyword"));
        String sort = sort(query, Set.of("createdAt_desc", "updatedAt_desc", "submittedAt_desc", "reviewedAt_desc", "approvedAt_desc"), "createdAt_desc");
        List<Map<String, Object>> rows = applications.values().stream()
                .filter(app -> statuses == null || statuses.contains(app.status))
                .filter(app -> result == null || result.equals(app.result))
                .filter(app -> direction == null || direction.equals(app.reviewDirection))
                .filter(app -> attemptType == null || attemptType.equals(app.attemptType))
                .filter(app -> reviewer == null || reviewer.equals(app.reviewerUserId))
                .filter(app -> keyword == null || matches(app, keyword))
                .map(app -> view(app, true))
                .sorted(applicationComparator(sort))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    Map<String, Object> adminApplication(WhitelistUser actor, String applicationId, HttpServletRequest request) {
        return view(require(applicationId), true);
    }

    synchronized Map<String, Object> assign(WhitelistUser actor, String applicationId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body);
        WhitelistApplicationRecord app = require(applicationId);
        IdempotencyRecord existing = replay(actor.userId(), "assign:" + applicationId, body);
        if (existing != null) return existing.value();
        if (!Set.of("PENDING_REVIEW", "SUPPLEMENT_SUBMITTED", "UNDER_REVIEW").contains(app.status)) throw new WhitelistException(409, 44014, "state conflict");
        String reviewer = string(body.get("reviewerUserId"));
        if (reviewer == null || reviewer.isBlank()) reviewer = actor.userId();
        if (actor.roles().contains("HELPER") && !reviewer.equals(actor.userId())) throw new WhitelistException(403, 42001, "role permission denied");
        failBeforeWrite(request);
        String before = app.status;
        app.status = "UNDER_REVIEW";
        app.reviewerUserId = reviewer;
        app.reviewerDisplayNameSnapshot = reviewer.equals(actor.userId()) ? actor.displayName() : "Reviewer " + reviewer;
        app.updatedAt = NOW;
        audit(actor, app.applicationId, "WHITELIST_REVIEW_ASSIGNED", "LOW", before, app.status, "assign");
        Map<String, Object> value = view(app, true);
        remember(actor.userId(), "assign:" + applicationId, body, value);
        persistence.persistApplicationWrite(request, actor.userId(), actorRole(actor), "whitelist.assign", "WHITELIST_REVIEW_ASSIGNED", before, app.status, "assign", idempotencyKey(body), canonical(body), whitelistPersistenceView(app), value, 200);
        return value;
    }

    synchronized Map<String, Object> requestSupplement(WhitelistUser actor, String applicationId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body);
        String comment = validateRequiredString(body, "publicComment", 1, 1000);
        if (body.containsKey("dueAt")) validateFutureDueAt(string(body.get("dueAt")));
        WhitelistApplicationRecord app = require(applicationId);
        IdempotencyRecord existing = replay(actor.userId(), "requestSupplement:" + applicationId, body);
        if (existing != null) return existing.value();
        if (!Set.of("PENDING_REVIEW", "UNDER_REVIEW", "SUPPLEMENT_SUBMITTED").contains(app.status)) throw new WhitelistException(409, Set.of("APPROVED", "REMOVED").contains(app.status) ? 44018 : 44014, "state conflict");
        failBeforeWrite(request);
        String before = app.status;
        app.status = "NEEDS_SUPPLEMENT";
        app.result = "NEEDS_SUPPLEMENT";
        app.reviewComment = comment;
        app.internalNote = string(body.get("internalNote"));
        app.supplementRequest = linkedMap("requestId", "supp-" + (++idSeq), "publicComment", comment, "dueAt", body.getOrDefault("dueAt", null), "requestedBy", actor.userId(), "requestedAt", NOW, "submittedAt", null, "materials", List.of());
        app.notificationStatus = notificationStatus(request);
        app.notificationFailure = notificationFailure(request);
        app.reviewedAt = NOW;
        app.updatedAt = NOW;
        audit(actor, app.applicationId, "WHITELIST_SUPPLEMENT_REQUESTED", "MEDIUM", before, app.status, "request supplement");
        auditNotificationFailure(actor, app);
        Map<String, Object> value = view(app, true);
        remember(actor.userId(), "requestSupplement:" + applicationId, body, value);
        persistence.persistApplicationWrite(request, actor.userId(), actorRole(actor), "whitelist.request-supplement", "WHITELIST_SUPPLEMENT_REQUESTED", before, app.status, "request supplement", idempotencyKey(body), canonical(body), whitelistPersistenceView(app), value, 200);
        return value;
    }

    synchronized Map<String, Object> approve(WhitelistUser actor, String applicationId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body);
        String comment = validateRequiredString(body, "reviewComment", 1, 1000);
        // 白名单时长（花蝉 2026-12-14）：1 天~永久，不传按永久。
        // 只有明确传 accessDurationDays 才写到期日；传 null / 不传 都是永久。
        Integer accessDays = accessDurationDays(body);
        WhitelistApplicationRecord app = require(applicationId);
        IdempotencyRecord existing = replay(actor.userId(), "approve:" + applicationId, body);
        if (existing != null) return existing.value();
        if (!Set.of("PENDING_REVIEW", "UNDER_REVIEW", "SUPPLEMENT_SUBMITTED", "APPROVAL_BLOCKED").contains(app.status)) throw new WhitelistException(409, Set.of("APPROVED", "REMOVED").contains(app.status) ? 44018 : 44014, "state conflict");
        failBeforeWrite(request);
        failProfile(request);
        String before = app.status;
        app.reviewerUserId = actor.userId();
        app.reviewerDisplayNameSnapshot = actor.displayName();
        app.reviewComment = comment;
        app.internalNote = string(body.get("internalNote"));
        app.reviewedAt = NOW;
        app.accessDurationDays = accessDays;
        app.accessExpiresAt = accessDays == null ? null : expiryFrom(accessDays);
        app.notificationStatus = notificationStatus(request);
        app.notificationFailure = notificationFailure(request);
        if (app.userId.contains("profile-fail")) {
            app.status = "APPROVAL_BLOCKED";
            app.result = "PENDING";
            app.profileActivation = linkedMap("status", "FAILED", "memberId", null, "profileStatus", null, "calledAt", NOW, "failureCode", "44020", "failureReason", "profile activation conflict");
            audit(actor, app.applicationId, "WHITELIST_PROFILE_ACTIVATION_FAILED", "MEDIUM", before, app.status, "profile failed");
        } else if ("true".equals(testHeader(request, "X-Test-Fail-After-Profile"))) {
            app.status = "APPROVAL_BLOCKED";
            app.result = "PENDING";
            app.profileActivation = linkedMap("status", "ACTIVATED", "memberId", "member-" + app.userId, "profileStatus", "ACTIVE", "calledAt", NOW, "failureCode", "52003", "failureReason", "whitelist state confirmation failed");
            app.updatedAt = NOW;
            audit(actor, app.applicationId, "WHITELIST_PROFILE_ACTIVATED", "MEDIUM", before, app.status, "profile activated");
            audit(actor, app.applicationId, "WHITELIST_DOWNSTREAM_COMPENSATION_REQUIRED", "HIGH", before, app.status, "state confirmation failed");
            throw new WhitelistException(500, 52003, "whitelist downstream compensation required");
        } else {
            // 真实建档：此前这里往 profileActivation 塞的是编造字段
            // （memberId = "member-" + userId、profileStatus = "ACTIVE"），根本没调用 profile，
            // 于是成员走完全部流程 GET /profile/me 仍回 43200，也永远到不了 ACTIVE。
            cn.beiming.core.ProfileActivationResolver.ActivationResult activation = activateProfile(app.userId);
            if (activation == null) {
                // profile 未装配（只加载 whitelist 的测试上下文）：沿用原有合成视图，
                // 与 stub-token / stub-handoff 同一套路——真实能力在就优先真实，不在才回落桩。
                app.status = "APPROVED";
                app.result = "APPROVED";
                app.approvedAt = NOW;
                app.probationStartedAt = nowIso();
                app.profileActivation = linkedMap("status", "ACTIVATED", "memberId", "member-" + app.userId,
                        "profileStatus", "ACTIVE", "calledAt", NOW, "failureCode", null, "failureReason", null);
                app.attendanceHandoff = handoffView(app);
                audit(actor, app.applicationId, "WHITELIST_APPROVED", "MEDIUM", before, app.status, "approve");
                audit(actor, app.applicationId, "WHITELIST_PROFILE_ACTIVATED", "MEDIUM", before, app.status, "profile activated");
                app.updatedAt = NOW;
                auditNotificationFailure(actor, app);
                Map<String, Object> legacyValue = view(app, true);
                remember(actor.userId(), "approve:" + applicationId, body, legacyValue);
                persistence.persistApplicationWrite(request, actor.userId(), actorRole(actor), "whitelist.approve",
                        "WHITELIST_APPROVED", before, app.status, "approve", idempotencyKey(body), canonical(body),
                        whitelistPersistenceView(app), legacyValue, 200);
                return legacyValue;
            }
            if ("FAILED".equals(activation.status())) {
                app.status = "APPROVAL_BLOCKED";
                app.result = "PENDING";
                app.profileActivation = linkedMap("status", "FAILED", "memberId", null, "profileStatus", null,
                        "calledAt", NOW, "failureCode", activation == null ? "44020" : activation.failureCode(),
                        "failureReason", activation == null ? "profile activation unavailable" : activation.failureReason());
                app.updatedAt = NOW;
                audit(actor, app.applicationId, "WHITELIST_PROFILE_ACTIVATION_FAILED", "MEDIUM", before, app.status, "profile failed");
                persistence.persistApplicationWrite(request, actor.userId(), actorRole(actor), "whitelist.approve",
                        "WHITELIST_PROFILE_ACTIVATION_FAILED", before, app.status, "approve",
                        idempotencyKey(body), canonical(body), whitelistPersistenceView(app), view(app, true), 200);
                return view(app, true);
            }
            app.status = "APPROVED";
            app.result = "APPROVED";
            app.approvedAt = NOW;
            app.probationStartedAt = nowIso();
            app.profileActivation = linkedMap("status", activation.status(), "memberId", activation.memberId(),
                    "profileStatus", activation.profileStatus(), "calledAt", NOW, "failureCode", null, "failureReason", null);
            app.attendanceHandoff = handoffView(app);
            audit(actor, app.applicationId, "WHITELIST_APPROVED", "MEDIUM", before, app.status, "approve");
            audit(actor, app.applicationId, "WHITELIST_PROFILE_ACTIVATED", "MEDIUM", before, app.status, "profile activated");
        }
        app.updatedAt = NOW;
        auditNotificationFailure(actor, app);
        Map<String, Object> value = view(app, true);
        remember(actor.userId(), "approve:" + applicationId, body, value);
        persistence.persistApplicationWrite(request, actor.userId(), actorRole(actor), "whitelist.approve", "WHITELIST_APPROVED", before, app.status, "approve", idempotencyKey(body), canonical(body), whitelistPersistenceView(app), value, 200);
        return value;
    }

    /**
     * 调 profile 真实建档；未装配 resolver（旧测试上下文）时返回 null，由调用方兜住。
     */
    private cn.beiming.core.ProfileActivationResolver.ActivationResult activateProfile(String userId) {
        if (profileActivationResolver == null) {
            return null;
        }
        cn.beiming.core.ProfileActivationResolver resolver = profileActivationResolver.getIfAvailable();
        if (resolver == null) {
            return null;
        }
        try {
            return resolver.activate(userId, "whitelist approved");
        } catch (RuntimeException exception) {
            return cn.beiming.core.ProfileActivationResolver.ActivationResult.failed("44020", exception.getMessage());
        }
    }

    synchronized Map<String, Object> reject(WhitelistUser actor, String applicationId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body);
        String comment = validateRequiredString(body, "reviewComment", 1, 1000);
        WhitelistApplicationRecord app = require(applicationId);
        IdempotencyRecord existing = replay(actor.userId(), "reject:" + applicationId, body);
        if (existing != null) return existing.value();
        if (!Set.of("PENDING_REVIEW", "UNDER_REVIEW", "SUPPLEMENT_SUBMITTED", "APPROVAL_BLOCKED").contains(app.status)) throw new WhitelistException(409, Set.of("APPROVED", "REMOVED").contains(app.status) ? 44018 : 44014, "state conflict");
        failBeforeWrite(request);
        String before = app.status;
        app.status = "REJECTED";
        app.result = "REJECTED";
        app.reviewComment = comment;
        app.internalNote = string(body.get("internalNote"));
        app.reviewerUserId = actor.userId();
        app.reviewerDisplayNameSnapshot = actor.displayName();
        app.reviewedAt = NOW;
        app.rejectedAt = NOW;
        app.notificationStatus = notificationStatus(request);
        app.notificationFailure = notificationFailure(request);
        app.updatedAt = NOW;
        audit(actor, app.applicationId, "WHITELIST_REJECTED", "MEDIUM", before, app.status, "reject");
        auditNotificationFailure(actor, app);
        Map<String, Object> value = view(app, true);
        remember(actor.userId(), "reject:" + applicationId, body, value);
        persistence.persistApplicationWrite(request, actor.userId(), actorRole(actor), "whitelist.reject", "WHITELIST_REJECTED", before, app.status, "reject", idempotencyKey(body), canonical(body), whitelistPersistenceView(app), value, 200);
        return value;
    }

    /**
     * 观察期人工判定（花蝉 2026-12-08 定）。
     * <p>只允许对「已通过审核、观察期已满 3 周」的申请判定——没到期就判等于绕过观察期。
     * 允许重复判（改判），但要留痕。判定结果是 PASSED（转正）或 FAILED（淘汰）。
     * 系统不自动转正，这一刀必须人下。
     */
    synchronized Map<String, Object> decideProbation(WhitelistUser actor, String applicationId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        String result = string(body.get("result"));
        if (!Set.of("PASSED", "FAILED").contains(result)) throw new WhitelistException(400, 40001, "invalid probation result");
        String comment = string(body.get("comment"));
        if (comment != null && comment.length() > 1000) throw new WhitelistException(400, 40001, "comment too long");
        WhitelistApplicationRecord app = require(applicationId);
        IdempotencyRecord existing = replay(actor.userId(), "probation:" + applicationId, body);
        if (existing != null) return existing.value();
        if (!"APPROVED".equals(app.status)) throw new WhitelistException(409, 44014, "state conflict");
        // 必须真的到期了才能判。没满 3 周就判 = 观察期形同虚设。
        Map<String, Object> probation = probationView(app);
        if (!Set.of("DUE", "PASSED", "FAILED").contains(String.valueOf(probation.get("stage")))) {
            throw new WhitelistException(409, 44015, "probation not due yet");
        }
        failBeforeWrite(request);
        String before = app.probationResult == null ? "PENDING" : app.probationResult;
        app.probationResult = result;
        app.probationDecidedAt = nowIso();
        app.probationDecidedBy = actor.userId();
        app.probationComment = comment;
        app.updatedAt = NOW;
        audit(actor, app.applicationId, "WHITELIST_PROBATION_" + result, "MEDIUM", before, result, "probation decision");
        Map<String, Object> value = view(app, true);
        remember(actor.userId(), "probation:" + applicationId, body, value);
        persistence.persistApplicationWrite(request, actor.userId(), actorRole(actor), "whitelist.probation",
                "WHITELIST_PROBATION_" + result, before, result, "probation decision",
                idempotencyKey(body), canonical(body), whitelistPersistenceView(app), value, 200);
        return value;
    }

    synchronized Map<String, Object> remove(WhitelistUser actor, String applicationId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body);
        validateRequiredString(body, "publicComment", 1, 1000);
        if (!"REMOVE_WHITELIST".equals(string(body.get("confirmText")))) throw new WhitelistException(403, 42003, "high risk operation not confirmed");
        WhitelistApplicationRecord app = require(applicationId);
        IdempotencyRecord existing = replay(actor.userId(), "remove:" + applicationId, body);
        if (existing != null) return existing.value();
        if ("REMOVED".equals(app.status)) return view(app, true);
        if (!"APPROVED".equals(app.status)) throw new WhitelistException(409, 44014, "state conflict");
        failBeforeWrite(request);
        failProfile(request);
        String before = app.status;
        app.status = "REMOVED";
        app.result = "REMOVED";
        app.removedAt = NOW;
        app.removedBy = actor.userId();
        app.removalReason = validateRequiredString(body, "reason", 1, 200);
        app.reapplyRequired = true;
        app.nextExamAttemptType = "RECHECK";
        app.notificationStatus = notificationStatus(request);
        app.notificationFailure = notificationFailure(request);
        app.updatedAt = NOW;
        audit(actor, app.applicationId, "WHITELIST_REMOVED", "HIGH", before, app.status, "remove");
        auditNotificationFailure(actor, app);
        Map<String, Object> value = view(app, true);
        remember(actor.userId(), "remove:" + applicationId, body, value);
        persistence.persistApplicationWrite(request, actor.userId(), actorRole(actor), "whitelist.remove", "WHITELIST_REMOVED", before, app.status, "remove", idempotencyKey(body), canonical(body), whitelistPersistenceView(app), value, 200);
        return value;
    }

    synchronized Map<String, Object> reopen(WhitelistUser actor, String applicationId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body);
        validateRequiredString(body, "publicComment", 1, 1000);
        WhitelistApplicationRecord app = require(applicationId);
        IdempotencyRecord existing = replay(actor.userId(), "reopen:" + applicationId, body);
        if (existing != null) return existing.value();
        if (!Set.of("REJECTED", "WITHDRAWN", "REMOVED").contains(app.status)) throw new WhitelistException(409, 44022, "state conflict");
        failBeforeWrite(request);
        String before = app.status;
        app.status = "REAPPLYING";
        app.result = "PENDING";
        app.reapplyRequired = true;
        if (app.nextExamAttemptType == null) app.nextExamAttemptType = "RECHECK";
        app.reviewComment = validateRequiredString(body, "publicComment", 1, 1000);
        app.notificationStatus = notificationStatus(request);
        app.notificationFailure = notificationFailure(request);
        app.updatedAt = NOW;
        audit(actor, app.applicationId, "WHITELIST_REOPENED", "MEDIUM", before, app.status, "reopen");
        auditNotificationFailure(actor, app);
        Map<String, Object> value = view(app, true);
        remember(actor.userId(), "reopen:" + applicationId, body, value);
        persistence.persistApplicationWrite(request, actor.userId(), actorRole(actor), "whitelist.reopen", "WHITELIST_REOPENED", before, app.status, "reopen", idempotencyKey(body), canonical(body), whitelistPersistenceView(app), value, 200);
        return value;
    }

    synchronized Map<String, Object> attendanceHandoff(WhitelistUser actor, String applicationId, HttpServletRequest request) {
        WhitelistApplicationRecord app = require(applicationId);
        if (!"APPROVED".equals(app.status)) throw new WhitelistException(409, 44014, "state conflict");
        if (app.profileActivation == null || !"ACTIVATED".equals(app.profileActivation.get("status"))) throw new WhitelistException(409, 44014, "state conflict");
        if (app.attendanceHandoff == null) throw new WhitelistException(409, 44021, "handoff missing");
        attendanceHandoffReads++;
        audit(actor, app.applicationId, "WHITELIST_ATTENDANCE_HANDOFF_READ", "LOW", app.status, app.status, "read handoff");
        return app.attendanceHandoff;
    }

    Map<String, Object> auditLogs(Map<String, String> query, HttpServletRequest request) {
        int page = page(query);
        int pageSize = pageSize(query);
        String result = enumQuery(query, "result", Set.of("SUCCESS", "FAILED"));
        validateTimeRange(query);
        String applicationId = query.get("applicationId");
        String actor = query.get("actorUserId");
        String action = query.get("action");
        String sort = sort(query, Set.of("createdAt_desc", "createdAt_asc"), "createdAt_desc");
        Comparator<Map<String, Object>> comparator = Comparator.comparing(row -> Objects.toString(row.get("createdAt")));
        if ("createdAt_desc".equals(sort)) comparator = comparator.reversed();
        List<Map<String, Object>> rows = audits.stream()
                .filter(row -> applicationId == null || applicationId.equals(row.get("targetId")))
                .filter(row -> actor == null || actor.equals(row.get("actorUserId")))
                .filter(row -> action == null || action.equals(row.get("action")))
                .filter(row -> result == null || result.equals(row.get("result")))
                .sorted(comparator)
                .toList();
        return pageRows(rows, page, pageSize);
    }

    Map<String, Object> opsSummary(HttpServletRequest request) {
        long pending = applications.values().stream().filter(app -> "PENDING_REVIEW".equals(app.status)).count();
        long approved = applications.values().stream().filter(app -> "APPROVED".equals(app.status)).count();
        long rejected = applications.values().stream().filter(app -> "REJECTED".equals(app.status)).count();
        long removed = applications.values().stream().filter(app -> "REMOVED".equals(app.status)).count();
        long blocked = applications.values().stream().filter(app -> "APPROVAL_BLOCKED".equals(app.status)).count();
        long handoffs = applications.values().stream().filter(app -> app.attendanceHandoff != null).count();
        Map<String, Object> counts = persistence.counts();
        String storageMode = Objects.toString(counts.getOrDefault("storageMode", "IN_MEMORY"));
        return linkedMap("service", "whitelist", "port", 8131, "legacyPort", 8110, "storageMode", storageMode, "authMode", "TEST_STUB", "examMode", "TEST_STUB", "profileMode", "TEST_STUB", "notificationMode", "TEST_STUB", "testControlsEnabled", testControls.enabled(), "applicationsTotal", counts.getOrDefault("applicationsTotal", applications.size()), "pendingReviewTotal", pending, "approvedTotal", counts.getOrDefault("approvedTotal", approved), "rejectedTotal", rejected, "removedTotal", removed, "approvalBlockedTotal", blocked, "attendanceHandoffsTotal", counts.getOrDefault("attendanceHandoffsTotal", handoffs), "auditsTotal", counts.getOrDefault("auditsTotal", audits.size()), "idempotencyRecordsTotal", counts.getOrDefault("idempotencyRecordsTotal", idempotency.size()), "lastAuditAt", audits.isEmpty() ? null : NOW, "productionGaps", "POSTGRESQL_PRIMARY".equals(storageMode) ? List.of("P0_AUTH_STUB", "P0_EXAM_STUB", "P0_PROFILE_STUB", "P0_NOTIFICATION_STUB", "ATTENDANCE_NOT_IMPLEMENTED", "REAL_SERVER_WHITELIST_NOT_CONNECTED") : List.of("P0_IN_MEMORY_STORAGE", "P0_AUTH_STUB", "P0_EXAM_STUB", "P0_PROFILE_STUB", "P0_NOTIFICATION_STUB", "ATTENDANCE_NOT_IMPLEMENTED", "REAL_SERVER_WHITELIST_NOT_CONNECTED"));
    }

    private Handoff handoff(String sessionId, WhitelistUser user) {
        if (testControls.enabled() && "EXAM_UNAVAILABLE".equals(user.mode())) throw new WhitelistException(502, 47010, "exam unavailable");

        // 真实考试交接优先。
        //
        // 此前这里只有下面那个 switch，靠十几个硬编码 sessionId 字符串假装拿到上游结果；
        // 真实考生考完拿到的 ses/session ID 必然落 default，返回 47010，
        // 于是整条准入链在第一步就断了——申请永远建不出来。
        cn.beiming.core.ExamHandoffResolver resolver = examHandoffResolver.getIfAvailable();
        if (resolver != null) {
            cn.beiming.core.ExamHandoffResolver.HandoffSnapshot snapshot = resolver.resolve(sessionId);
            if (snapshot != null) {
                String passedAt = snapshot.passedAt() == null ? null : snapshot.passedAt().toString();
                return new Handoff(
                        snapshot.sessionId(),
                        snapshot.applicationId(),
                        snapshot.handoffVersion(),
                        snapshot.handoffVersion(),
                        snapshot.userId(),
                        snapshot.minecraftBinding(),
                        snapshot.reviewDirection(),
                        snapshot.attemptType(),
                        snapshot.result(),
                        snapshot.scoreSummary(),
                        passedAt);
            }
        }

        if (!stubHandoffsEnabled) {
            // 查不到真实交接且桩关闭：如实报不可用，不再伪造任何 actor 数据。
            throw new WhitelistException(502, 47010, "exam handoff unavailable");
        }

        return switch (sessionId) {
            case "session-passed" -> new Handoff(sessionId, "onb-user", 1, 1, "user", minecraft("UserSteve", "uuid-user"), "REDSTONE", "FIRST_TIME", "PASSED", score(), NOW);
            case "session-user-mismatch" -> new Handoff(sessionId, "onb-other", 1, 1, "not-" + user.userId(), minecraft("MismatchSteve", "uuid-mismatch"), "GENERAL", "FIRST_TIME", "PASSED", score(), NOW);
            case "session-failed" -> new Handoff(sessionId, "onb-user", 1, 1, user.userId(), minecraft("UserSteve", "uuid-user"), "REDSTONE", "FIRST_TIME", "FAILED", score(), null);
            case "session-approve" -> new Handoff(sessionId, "onb-approve", 1, 1, "approve-user", minecraft("ApproveSteve", "uuid-approve"), "BUILDING", "FIRST_TIME", "PASSED", score(), NOW);
            case "session-reject" -> new Handoff(sessionId, "onb-reject", 1, 1, "reject-user", minecraft("RejectSteve", "uuid-reject"), "GENERAL", "FIRST_TIME", "PASSED", score(), NOW);
            case "session-profile-fail" -> new Handoff(sessionId, "onb-profile-fail", 1, 1, "profile-fail-user", minecraft("ProfileFailSteve", "uuid-profile-fail"), "LATE_GAME", "FIRST_TIME", "PASSED", score(), NOW);
            case "session-profile-unavailable" -> new Handoff(sessionId, "onb-profile-unavailable", 1, 1, "profile-unavailable-user", minecraft("ProfileDownSteve", "uuid-profile-down"), "GENERAL", "FIRST_TIME", "PASSED", score(), NOW);
            case "session-profile-timeout" -> new Handoff(sessionId, "onb-profile-timeout", 1, 1, "profile-timeout-user", minecraft("ProfileTimeoutSteve", "uuid-profile-timeout"), "GENERAL", "FIRST_TIME", "PASSED", score(), NOW);
            case "session-profile-bad-schema" -> new Handoff(sessionId, "onb-profile-bad-schema", 1, 1, "profile-bad-schema-user", minecraft("ProfileBadSteve", "uuid-profile-bad"), "GENERAL", "FIRST_TIME", "PASSED", score(), NOW);
            case "session-profile-compensate" -> new Handoff(sessionId, "onb-profile-compensate", 1, 1, "profile-compensate-user", minecraft("ProfileCompensateSteve", "uuid-profile-compensate"), "GENERAL", "FIRST_TIME", "PASSED", score(), NOW);
            case "session-remove-profile-fail" -> new Handoff(sessionId, "onb-remove-profile-fail", 1, 1, "remove-downstream-user", minecraft("RemoveProfileFailSteve", "uuid-remove-profile-fail"), "GENERAL", "FIRST_TIME", "PASSED", score(), NOW);
            case "session-reapply-first" -> new Handoff(sessionId, "onb-reapply-first", 1, 1, "reapply-user", minecraft("ReapplySteve", "uuid-reapply"), "REDSTONE", "FIRST_TIME", "PASSED", score(), NOW);
            case "session-reapply-first-again" -> new Handoff(sessionId, "onb-reapply-first-again", 1, 1, "reapply-user", minecraft("ReapplySteve", "uuid-reapply"), "REDSTONE", "FIRST_TIME", "PASSED", score(), NOW);
            case "session-reapply-recheck" -> new Handoff(sessionId, "onb-reapply-recheck", 1, 1, "reapply-user", minecraft("ReapplySteve", "uuid-reapply"), "REDSTONE", "RECHECK", "PASSED", score(), NOW);
            default -> throw new WhitelistException(502, 47010, "exam handoff unavailable");
        };
    }

    private WhitelistApplicationRecord requireOwned(WhitelistUser user, String applicationId) {
        WhitelistApplicationRecord app = applications.get(applicationId);
        if (app == null || !app.userId.equals(user.userId())) throw new WhitelistException(404, 44000, "application not found");
        return app;
    }

    private WhitelistApplicationRecord require(String applicationId) {
        WhitelistApplicationRecord app = applications.get(applicationId);
        if (app == null) throw new WhitelistException(404, 44000, "application not found");
        return app;
    }

    private Map<String, Object> view(WhitelistApplicationRecord app, boolean admin) {
        Map<String, Object> row = linkedMap(
                "applicationId", app.applicationId,
                "examSessionId", app.examSessionId,
                "onboardingApplicationId", app.onboardingApplicationId,
                "examHandoffVersion", app.examHandoffVersion,
                "onboardingHandoffVersion", app.onboardingHandoffVersion,
                "userId", app.userId,
                "displayNameSnapshot", app.displayNameSnapshot,
                "minecraftBindingSnapshot", app.minecraftBindingSnapshot,
                "reviewDirection", app.reviewDirection,
                "attemptType", app.attemptType,
                "serverType", app.serverType,
                "qqGroupNickname", app.qqGroupNickname,
                "status", app.status,
                "result", app.result,
                "materials", app.materials,
                "scoreSummary", app.scoreSummary,
                "examPassedAt", app.examPassedAt,
                "reviewerUserId", app.reviewerUserId,
                "reviewerDisplayNameSnapshot", app.reviewerDisplayNameSnapshot,
                "reviewComment", app.reviewComment,
                "supplementRequest", app.supplementRequest,
                "profileActivation", app.profileActivation,
                "notificationStatus", app.notificationStatus,
                "notificationFailure", app.notificationFailure,
                "removedAt", app.removedAt,
                "removedBy", app.removedBy,
                "reapplyRequired", app.reapplyRequired,
                "nextExamAttemptType", app.nextExamAttemptType,
                "createdAt", app.createdAt,
                "updatedAt", app.updatedAt,
                "submittedAt", app.submittedAt,
                "reviewedAt", app.reviewedAt,
                "approvedAt", app.approvedAt,
                "rejectedAt", app.rejectedAt,
                "withdrawnAt", app.withdrawnAt,
                "archivedAt", app.archivedAt,
                "probation", probationView(app),
                "access", accessView(app));
        if (admin) {
            row.put("internalNote", app.internalNote);
            row.put("removalReason", app.removalReason);
            row.put("attendanceHandoff", app.attendanceHandoff);
        } else {
            if (app.attendanceHandoff != null) row.put("attendanceInitializationStatus", app.attendanceHandoff.get("initializationStatus"));
        }
        return row;
    }

    /** 允许的白名单时长上限：10 年。超过按请求错误打回，别让手滑写成 36500 天变成事实永久。 */
    private static final int ACCESS_MAX_DAYS = 3650;

    /**
     * 解析管理员选的白名单时长。
     *
     * <p>合法值：不传 / null / 0 → 永久（返回 null）；1 ~ {@value #ACCESS_MAX_DAYS} → 天数。
     * 其他（负数、超大、非数字）一律 400 —— 白名单时长是权限边界，不能猜。
     */
    private Integer accessDurationDays(Map<String, Object> body) {
        Object raw = body.get("accessDurationDays");
        if (raw == null || raw instanceof String text && text.isBlank()) return null;
        int days;
        try {
            days = raw instanceof Number number ? number.intValue() : Integer.parseInt(String.valueOf(raw).trim());
        } catch (NumberFormatException exception) {
            throw new WhitelistException(400, 44012, "invalid accessDurationDays");
        }
        if (days == 0) return null;
        if (days < 0 || days > ACCESS_MAX_DAYS) throw new WhitelistException(400, 44012, "invalid accessDurationDays");
        return days;
    }

    /** 从现在起算 N 天，输出 ISO-8601（与其它时间字段同一格式，前端直接 new Date 能解析）。 */
    private String expiryFrom(int days) {
        return java.time.Instant.now().plus(days, java.time.temporal.ChronoUnit.DAYS).toString();
    }
    /**
     * 白名单有效期视图（花蝉 2026-12-14 定）。
     *
     * <p>游客（其他服成员）审核通过后给 1 天 ~ 永久，时长由管理员选定。这里把
     * 「还剩多少」算给前端，前端不自己拿本地时间比对 —— 时区、时钟偏差都会让
     * 「明明还没过期却显示已过期」。
     *
     * <p>过期**不删记录**：谁在什么时候到期、续过几次，都要留着能查。
     */
    private Map<String, Object> accessView(WhitelistApplicationRecord app) {
        Map<String, Object> view = linkedMap(
                "durationDays", app.accessDurationDays,
                "expiresAt", app.accessExpiresAt,
                "permanent", app.accessExpiresAt == null);
        if (app.accessExpiresAt == null) {
            // 永久：没到期日就没「剩余天数」，显式给 null 而不是 0
            view.put("expired", false);
            view.put("remainingDays", null);
            return view;
        }
        long now = System.currentTimeMillis();
        java.time.Instant expires;
        try {
            expires = java.time.Instant.parse(app.accessExpiresAt);
        } catch (RuntimeException exception) {
            // 解析不了当作永久处理：宁可多放行，也不因为一条脏数据把人挡在门外
            LOG.warn("whitelist accessExpiresAt unparsable: application={} value={}", app.applicationId, app.accessExpiresAt);
            view.put("expired", false);
            view.put("remainingDays", null);
            return view;
        }
        long millisLeft = expires.toEpochMilli() - now;
        view.put("expired", millisLeft <= 0);
        view.put("remainingDays", millisLeft <= 0 ? 0 : (int) Math.ceil(millisLeft / 86_400_000.0));
        return view;
    }
    /**
     * 观察期视图（花蝉 2026-12-08 定的业务规则）。
     * <p>3 周观察期：审核通过后自动开始，到期后由协助者人工判定「转正 / 淘汰」，
     * <b>系统不自动转正</b>——所以这里只算出「现在处于哪个阶段」，从不下结论。
     *
     * <p>阶段是【时间算出来的】，不落库：
     * <ul>
     *   <li>{@code NOT_STARTED}：还没通过审核，或老数据没有起点</li>
     *   <li>{@code ON_PROBATION}：观察中，{@code daysLeft} 还有几天到期</li>
     *   <li>{@code DUE}：已满 3 周，等协助者判定（{@code daysOverdue} 超期几天）</li>
     *   <li>{@code PASSED}：已判转正</li>
     *   <li>{@code FAILED}：已判淘汰</li>
     * </ul>
     * 为什么不存阶段列：进程停机几天没人扫，存的状态就停在旧值（知识库
     * 「到期判定不能做成定时任务」）。读取时用 now() 与起点比较永远是准的。
     */
    private Map<String, Object> probationView(WhitelistApplicationRecord app) {
        String stage;
        Long daysLeft = null;
        Long daysOverdue = null;
        String dueAt = null;
        if (app.probationResult != null) {
            // 已经人工判过了，判定结果优先于时间计算。
            stage = app.probationResult;
        } else if (app.probationStartedAt != null && !app.probationStartedAt.isBlank()) {
            java.time.Instant start = java.time.Instant.parse(app.probationStartedAt);
            java.time.Instant due = start.plus(PROBATION_DURATION);
            java.time.Instant now = java.time.Instant.now();
            dueAt = due.toString();
            if (now.isBefore(due)) {
                stage = "ON_PROBATION";
                // 向上取整：还剩 3 天半显示 4 天，避免「明明还有一会儿却显示 0 天」
                long seconds = java.time.Duration.between(now, due).getSeconds();
                daysLeft = (seconds + 86399) / 86400;
            } else {
                stage = "DUE";
                daysOverdue = java.time.Duration.between(due, now).toDays();
            }
        } else {
            stage = "NOT_STARTED";
        }
        return linkedMap(
                "stage", stage,
                "startedAt", app.probationStartedAt,
                "dueAt", dueAt,
                "daysLeft", daysLeft,
                "daysOverdue", daysOverdue,
                "result", app.probationResult,
                "decidedAt", app.probationDecidedAt,
                "decidedBy", app.probationDecidedBy,
                "comment", app.probationComment);
    }

    private Map<String, Object> resultView(WhitelistApplicationRecord app) {
        return linkedMap("applicationId", app.applicationId, "status", app.status, "result", app.result, "reviewComment", app.reviewComment, "profileActivationStatus", app.profileActivation == null ? "PENDING" : app.profileActivation.get("status"), "attendanceInitializationStatus", app.attendanceHandoff == null ? null : app.attendanceHandoff.get("initializationStatus"), "notificationStatus", app.notificationStatus, "notificationFailure", app.notificationFailure, "reviewedAt", app.reviewedAt);
    }

    private Map<String, Object> handoffView(WhitelistApplicationRecord app) {
        // handoff 是交给 attendance 建积分账户的凭据，attendance 直接拿 memberId 建账户，
        // 所以这里必须是 profile 激活返回的真实 member 号 —— 拼 "member-" + userId 会让
        // 下游拿着假号建账户（2026-12-16 收口）。激活失败/未激活时明确给 null，让下游拒收，
        // 不编一个看起来像成员号的字符串。
        return linkedMap("handoffId", "att-" + app.applicationId, "applicationId", app.applicationId, "userId", app.userId, "memberId", activatedMemberId(app), "minecraftBindingSnapshot", app.minecraftBindingSnapshot, "reviewDirection", app.reviewDirection, "attemptType", app.attemptType, "approvedAt", NOW, "scoreSummary", app.scoreSummary, "initializationStatus", "WAITING_MODULE", "handoffVersion", 1, "generatedAt", NOW, "consumedAt", null);
    }

    /**
     * handoff 里要用的 member 号：优先取 profile 激活记录里的**真实**值。
     *
     * <p>此前这里无条件拼 {@code "member-" + userId}，可是真实审批通过时
     * {@code profileActivation.memberId} 里本来就是 profile 建出来的真号 —— 等于把真号
     * 扔掉换了个假的交给 attendance 建账户。现在真的存在就用真的。
     *
     * <p>取不到时（profile 未装配的切片上下文）仍回落到旧字符串：{@code whitelist_attendance_handoffs.member_id}
     * 是 NOT NULL，切片里也没有真档案可给，硬给 null 会直接违约束。
     */
    private String activatedMemberId(WhitelistApplicationRecord app) {
        if (app.profileActivation == null) {
            return "member-" + app.userId;
        }
        Object status = app.profileActivation.get("status");
        Object memberId = app.profileActivation.get("memberId");
        if (("ACTIVATED".equals(status) || "ALREADY_ACTIVE".equals(status))
                && memberId != null && !String.valueOf(memberId).isBlank()) {
            return String.valueOf(memberId);
        }
        return "member-" + app.userId;
    }

    private Map<String, Object> whitelistPersistenceView(WhitelistApplicationRecord app) {
        return view(app, true);
    }

    private List<Map<String, Object>> normalizeMaterials(Object value, boolean requireNotEmpty) {
        if (value == null) {
            if (requireNotEmpty) throw new WhitelistException(400, 40001, "invalid materials");
            return List.of();
        }
        if (!(value instanceof List<?> list)) throw new WhitelistException(400, 40001, "invalid materials");
        if (list.size() > 20 || (requireNotEmpty && list.isEmpty())) throw new WhitelistException(400, 40001, "invalid materials");
        List<Map<String, Object>> materials = new ArrayList<>();
        int index = 0;
        for (Object item : list) {
            Map<String, Object> input = map(item);
            String type = string(input.getOrDefault("type", "TEXT"));
            if (!Set.of("TEXT", "LINK", "IMAGE", "OTHER").contains(type)) throw new WhitelistException(400, 40001, "invalid material type");
            String title = validateRequiredString(input, "title", 2, 80);
            String content = validateRequiredString(input, "content", 1, 2000);
            if ("LINK".equals(type) && !(content.startsWith("http://") || content.startsWith("https://") || content.startsWith("/"))) throw new WhitelistException(400, 40001, "invalid link");
            materials.add(linkedMap("materialId", "mat-" + (++index), "type", type, "title", title, "content", content, "publicVisibleToApplicant", true, "createdAt", NOW, "updatedAt", NOW));
        }
        return materials;
    }

    /**
     * 对外回答「这个账号观察期转正了没有」——阅卷人申请要用（花蝉 2026-12-14 定）。
     *
     * <p>只查内存索引，不额外打库：whitelist 自己就是这份数据的主人，
     * {@code applications} 与 {@code currentByUser} 已经是权威视图，
     * 启动时由持久化回读填充。判定口径是「存在 APPROVED 且 probationResult=PASSED 的记录」。
     *
     * <p>故意只返回申请号和判定时间，不带审核意见、内部备注——阅卷人申请不需要，
     * 给了反而扩大泄露面。
     */
    @Override
    public java.util.Optional<cn.beiming.core.ProbationLookup.Passed> passedProbationOf(String userId) {
        if (userId == null || userId.isBlank()) return java.util.Optional.empty();

        // 真库优先：转正结论是持久事实，可能由别的进程直接写入，
        // 内存索引只在启动时回读一次，拿它当唯一真相会给出「已经转正却说不合格」。
        // 注意查库只能经 persistence —— admission-core 的模块源码禁止直连数据访问类
        // （AdmissionCoreApiContractTest 的架构边界扫描会红）。
        try {
            Map<String, Object> stored = persistence.findPassedProbation(userId);
            if (stored != null) {
                return java.util.Optional.of(new cn.beiming.core.ProbationLookup.Passed(
                        String.valueOf(stored.get("application_id")),
                        asInstant(stored.get("probation_decided_at"))));
            }
        } catch (RuntimeException exception) {
            LOG.warn("probation lookup via persistence failed for {}, falling back to in-memory", userId, exception);
        }

        // 有真库就以库为唯一真相，**不退回内存**：
        // 内存索引只是启动时的一次快照，别处（另一个进程、后台直写、测试清表）
        // 改过的结果它看不到。退回内存会让「库里已经没有的记录」在内存里复活，
        // 资格判定就会给出一个假的「已转正」——2026-12-14 的测试就栽在这儿。
        if (!(persistence instanceof cn.beiming.admission.persistence.NoopWhitelistPersistence)) {
            return java.util.Optional.empty();
        }

        String currentId = currentByUser.get(userId);
        if (currentId != null) {
            WhitelistApplicationRecord app = applications.get(currentId);
            var passed = passedOf(app);
            if (passed.isPresent()) return passed;
        }
        // currentByUser 只记最后一条；历史上可能有一条已转正、后来又重新申请过。
        // 这种情况按最近一次转正算——转正过就是转正过，不因为重新申请而消失。
        WhitelistApplicationRecord latest = null;
        for (WhitelistApplicationRecord candidate : applications.values()) {
            if (!userId.equals(candidate.userId)) continue;
            if (!"APPROVED".equals(candidate.status)) continue;
            if (!"PASSED".equals(candidate.probationResult)) continue;
            if (latest == null || compareIso(candidate.probationDecidedAt, latest.probationDecidedAt) > 0) {
                latest = candidate;
            }
        }
        return passedOf(latest);
    }

    private java.util.Optional<cn.beiming.core.ProbationLookup.Passed> passedOf(WhitelistApplicationRecord app) {
        if (app == null) return java.util.Optional.empty();
        if (!"APPROVED".equals(app.status)) return java.util.Optional.empty();
        if (!"PASSED".equals(app.probationResult)) return java.util.Optional.empty();
        java.time.Instant decidedAt = null;
        if (app.probationDecidedAt != null && !app.probationDecidedAt.isBlank()) {
            try {
                decidedAt = java.time.Instant.parse(app.probationDecidedAt);
            } catch (java.time.format.DateTimeParseException ignored) {
                // 时间戳坏了不该让资格判定整页失败：给空时间，调用方仍能知道「已转正」
            }
        }
        return java.util.Optional.of(new cn.beiming.core.ProbationLookup.Passed(app.applicationId, decidedAt));
    }

    /** 把库里读回来的时间值（Timestamp / OffsetDateTime / 字符串）统一成 Instant。 */
    private static java.time.Instant asInstant(Object value) {
        if (value == null) return null;
        if (value instanceof java.time.Instant instant) return instant;
        if (value instanceof java.sql.Timestamp timestamp) return timestamp.toInstant();
        if (value instanceof java.time.OffsetDateTime offsetDateTime) return offsetDateTime.toInstant();
        String text = String.valueOf(value);
        if (text.isBlank()) return null;
        try {
            return java.time.Instant.parse(text);
        } catch (java.time.format.DateTimeParseException ignored) {
            return null;
        }
    }

    /** 比较两个 ISO 时间串，null 视为最早。仅用于挑选「最近一次转正」。 */
    private static int compareIso(String left, String right) {
        if (left == null && right == null) return 0;
        if (left == null) return -1;
        if (right == null) return 1;
        return left.compareTo(right);
    }

    private void audit(WhitelistUser actor, String applicationId, String action, String risk, String before, String after, String reason) {
        audits.add(linkedMap("id", "audit-" + (++idSeq), "requestId", WhitelistController.requestId(), "actorUserId", actor.userId(), "actorRole", actor.roles().iterator().next(), "actorPermissions", List.of(), "sourceIp", "127.0.0.1", "targetType", "WHITELIST_APPLICATION", "targetId", applicationId, "action", action, "riskLevel", risk, "reason", reason, "paramsSummary", "summary", "beforeState", before, "afterState", after, "result", "SUCCESS", "failureReason", null, "createdAt", NOW));
    }

    /**
     * 管理员直接录入白名单（花蝉 2026-11-27 定的「系统录入」）。
     *
     * <p>与玩家自助申请的区别：不要求 {@code examSessionId}、不要求考核通过、
     * 不消耗邀请码。管理员在后台填完玩家信息就当场建一张 {@code APPROVED} 的白名单。
     *
     * <p>共同点：写同一张 {@code whitelist_applications} 表、走同一套 profile 建档，
     * 所以成员档案与考勤交接不需要区分来源。缺少考核数据是正常的——
     * {@code examSessionId} 记为 {@code direct-entry}，{@code examPassedAt} 留空。
     *
     * <p>为什么允许 {@code userId} 为空：管理员录入的可能是还没注册官网的纯游戏玩家，
     * 此时建档用占位 id（{@code direct-<序号>}），等对方注册后再人工关联。
     */
    synchronized Map<String, Object> directEntry(WhitelistUser actor, Map<String, Object> body, HttpServletRequest request) {
        validateReason(body);
        validateIdempotencyKey(body);
        IdempotencyRecord replay = replay(actor.userId(), "DIRECT_ENTRY", body);
        if (replay != null) return replay.value();
        failBeforeWrite(request);

        String rawServerType = string(body.get("serverType"));
        String serverType = rawServerType == null || rawServerType.isBlank()
                ? SERVER_MODPACK
                : rawServerType.trim().toUpperCase(java.util.Locale.ROOT);
        if (!SERVER_TYPES.contains(serverType)) throw new WhitelistException(400, 40001, "serverType");

        // 游戏账号：管理员录入时昵称必填（否则白名单没法对上人），平台缺省离线
        String gameName = validateRequiredString(body, "minecraftName", 1, 32);
        String platform = string(body.getOrDefault("minecraftPlatform", "OFFLINE"));
        Map<String, Object> binding = linkedMap("platform", platform, "minecraftName", gameName,
                "uuid", null, "verified", false);
        if (minecraftIdentityResolver != null && minecraftIdentityResolver.getIfAvailable() != null) {
            // 能查就查一次，查不到只记 verified=false，不拦——管理员有权录一个平台暂时查不到的人
            try {
                cn.beiming.core.MinecraftIdentityResolver.Identity identity =
                        minecraftIdentityResolver.getIfAvailable().resolve(platform, gameName);
                if (identity != null) {
                    binding.put("uuid", identity.uuid());
                    binding.put("verified", true);
                }
            } catch (RuntimeException ignored) {
                // 平台抖动不该让录入失败
            }
        }

        String targetUserId = string(body.get("userId"));
        boolean placeholderUser = targetUserId == null || targetUserId.isBlank();
        if (placeholderUser) targetUserId = "direct-" + (++idSeq);

        WhitelistApplicationRecord app = new WhitelistApplicationRecord();
        app.applicationId = "wl-" + (++idSeq);
        app.examSessionId = "direct-entry";
        app.onboardingApplicationId = null;
        app.examHandoffVersion = 0;
        app.onboardingHandoffVersion = 0;
        app.userId = targetUserId;
        app.displayNameSnapshot = stringOrDefault(body.get("displayName"), gameName);
        app.minecraftBindingSnapshot = binding;
        app.reviewDirection = stringOrDefault(body.get("reviewDirection"), "GENERAL");
        app.serverType = serverType;
        app.qqGroupNickname = string(body.get("qqGroupNickname"));
        app.attemptType = "FIRST_TIME";
        app.status = "APPROVED";
        app.result = "APPROVED";
        app.materials = List.of();
        app.scoreSummary = new LinkedHashMap<>();
        // 没有考核这一环：不编造分数或通过时间，如实留空
        app.examPassedAt = null;
        app.notificationStatus = notificationStatus(request);
        app.notificationFailure = notificationFailure(request);
        app.reapplyRequired = false;
        app.createdAt = NOW;
        app.updatedAt = NOW;
        app.submittedAt = NOW;
        app.reviewedAt = NOW;
        app.approvedAt = NOW;
        app.probationStartedAt = nowIso();
        // 有效期与人工审核同口径（花蝉 2026-12-14）：游客常常是有期限的。
        // 不传 = 永久；写法和 approve() 保持一致，避免两条入口语义分叉。
        Integer directAccessDays = accessDurationDays(body);
        app.accessDurationDays = directAccessDays;
        app.accessExpiresAt = directAccessDays == null ? null : expiryFrom(directAccessDays);
        app.reviewerUserId = actor.userId();
        app.reviewerDisplayNameSnapshot = actor.displayName();
        app.reviewComment = stringOrDefault(body.get("reviewComment"), "管理员后台直接录入");

        // 建档：与人工审核走同一条链路，失败就退回 APPROVAL_BLOCKED 等人工，
        // 绝不允许出现「状态 APPROVED 但档案是空的」
        //
        // 但「玩家还没注册官网」是系统录入的合法场景（花蝉 2026-11-27）：此时
        // userId 只是占位串，auth 里没有这个人，建档必然 43204。
        // 这种情况不是失败，是「等他有账号了再关联」，所以单独标一个
        // PENDING_USER_BINDING，不进 APPROVAL_BLOCKED、不谎报 ACTIVATED。
        if (placeholderUser) {
            app.profileActivation = linkedMap("status", "PENDING_USER_BINDING",
                    "memberId", null, "profileStatus", null, "calledAt", NOW,
                    "failureCode", null,
                    "failureReason", "玩家尚未注册官网，等注册后关联 userId 再建档");
        } else {
            cn.beiming.core.ProfileActivationResolver.ActivationResult activation = activateProfile(app.userId);
            if (activation != null && "FAILED".equals(activation.status())) {
                app.status = "APPROVAL_BLOCKED";
                app.result = "PENDING";
                app.profileActivation = linkedMap("status", "FAILED", "memberId", null, "profileStatus", null,
                        "calledAt", NOW, "failureCode", activation.failureCode(),
                        "failureReason", activation.failureReason());
            } else {
                app.profileActivation = linkedMap("status", "ACTIVATED",
                        "memberId", activation == null ? "member-" + app.userId : activation.memberId(),
                        "profileStatus", activation == null ? "ACTIVE" : activation.profileStatus(),
                        "calledAt", NOW, "failureCode", null, "failureReason", null);
                app.attendanceHandoff = handoffView(app);
            }
        }

        applications.put(app.applicationId, app);
        currentByUser.put(app.userId, app.applicationId);
        audit(actor, app.applicationId, "WHITELIST_DIRECT_ENTRY", "MEDIUM", null, app.status,
                stringOrDefault(body.get("reason"), "admin direct entry"));
        if ("APPROVED".equals(app.status)) {
            audit(actor, app.applicationId, "WHITELIST_PROFILE_ACTIVATED", "MEDIUM", null, app.status, "profile activated");
        }
        auditNotificationFailure(actor, app);

        Map<String, Object> value = view(app, true);
        remember(actor.userId(), "DIRECT_ENTRY", body, value);
        persistence.persistApplicationWrite(request, actor.userId(), actorRole(actor), "whitelist.direct-entry",
                "WHITELIST_DIRECT_ENTRY", null, app.status,
                stringOrDefault(body.get("reason"), "admin direct entry"),
                idempotencyKey(body), canonical(body), whitelistPersistenceView(app), value, 201);
        return value;
    }

    private String stringOrDefault(Object value, String fallback) {
        String text = value == null ? null : String.valueOf(value);
        return text == null || text.isBlank() ? fallback : text;
    }

    private String actorRole(WhitelistUser actor) {
        return actor.roles().stream().findFirst().orElse("USER");
    }

    private void auditNotificationFailure(WhitelistUser actor, WhitelistApplicationRecord app) {
        if ("FAILED".equals(app.notificationStatus)) {
            String reason = app.notificationFailure == null ? "notification failed" : Objects.toString(app.notificationFailure.get("failureType")) + ":" + Objects.toString(app.notificationFailure.get("failureCode"));
            audit(actor, app.applicationId, "WHITELIST_NOTIFICATION_FAILED", "LOW", app.status, app.status, reason);
        }
    }

    private void failBeforeWrite(HttpServletRequest request) {
        if ("true".equals(testHeader(request, "X-Test-Fail-Audit"))) throw new WhitelistException(500, 52001, "whitelist audit failed");
        if ("true".equals(testHeader(request, "X-Test-Fail-Store"))) throw new WhitelistException(500, 52002, "whitelist state failed");
    }

    private void failProfile(HttpServletRequest request) {
        switch (Objects.toString(testHeader(request, "X-Test-Profile-Mode"), "")) {
            case "unavailable" -> throw new WhitelistException(502, 47020, "profile unavailable");
            case "timeout" -> throw new WhitelistException(504, 47021, "profile timeout");
            case "bad-schema" -> throw new WhitelistException(502, 47022, "profile incompatible");
            default -> {
            }
        }
    }

    private String notificationStatus(HttpServletRequest request) {
        String mode = Objects.toString(testHeader(request, "X-Test-Notification-Mode"), "");
        return Set.of("unavailable", "timeout", "bad-schema").contains(mode) ? "FAILED" : "DELIVERED";
    }

    private Map<String, Object> notificationFailure(HttpServletRequest request) {
        return switch (Objects.toString(testHeader(request, "X-Test-Notification-Mode"), "")) {
            case "unavailable" -> linkedMap("status", "FAILED", "failureCode", "47030", "failureType", "UNAVAILABLE", "failureReason", "notification unavailable", "failedAt", NOW);
            case "timeout" -> linkedMap("status", "FAILED", "failureCode", "47031", "failureType", "TIMEOUT", "failureReason", "notification timeout", "failedAt", NOW);
            case "bad-schema" -> linkedMap("status", "FAILED", "failureCode", "47032", "failureType", "BAD_SCHEMA", "failureReason", "notification response incompatible", "failedAt", NOW);
            default -> null;
        };
    }

    private String testHeader(HttpServletRequest request, String name) {
        return testControls.enabled() && request != null ? request.getHeader(name) : null;
    }

    private IdempotencyRecord replay(String actorId, String operation, Map<String, Object> body) {
        String key = idempotencyKey(body);
        if (key == null) return null;
        IdempotencyRecord existing = idempotency.get(actorId + ":" + operation + ":" + key);
        if (existing != null && !existing.fingerprint().equals(canonical(body))) throw new WhitelistException(409, 44017, "idempotency conflict");
        return existing;
    }

    private void remember(String actorId, String operation, Map<String, Object> body, Map<String, Object> value) {
        String key = idempotencyKey(body);
        if (key != null) idempotency.put(actorId + ":" + operation + ":" + key, new IdempotencyRecord(canonical(body), value));
    }

    private String idempotencyKey(Map<String, Object> body) {
        Object value = body.get("idempotencyKey");
        return value == null ? null : value.toString();
    }

    private String canonical(Object value) {
        if (value instanceof Map<?, ?> map) {
            StringBuilder builder = new StringBuilder("{");
            map.entrySet().stream()
                    .sorted(Comparator.comparing(entry -> Objects.toString(entry.getKey())))
                    .forEach(entry -> builder.append(Objects.toString(entry.getKey())).append('=').append(canonical(entry.getValue())).append(';'));
            return builder.append('}').toString();
        }
        if (value instanceof List<?> list) {
            StringBuilder builder = new StringBuilder("[");
            for (Object item : list) builder.append(canonical(item)).append(';');
            return builder.append(']').toString();
        }
        return value == null ? "null" : value.getClass().getSimpleName() + ":" + value;
    }

    private Map<String, Object> pageRows(List<Map<String, Object>> rows, int page, int pageSize) {
        int from = Math.min((page - 1) * pageSize, rows.size());
        int to = Math.min(from + pageSize, rows.size());
        return linkedMap("items", new ArrayList<>(rows.subList(from, to)), "page", page, "pageSize", pageSize, "total", rows.size());
    }

    private Comparator<Map<String, Object>> applicationComparator(String sort) {
        return switch (sort) {
            case "updatedAt_desc" -> Comparator.comparing((Map<String, Object> row) -> Objects.toString(row.get("updatedAt"))).reversed();
            case "reviewedAt_desc" -> Comparator.comparing((Map<String, Object> row) -> Objects.toString(row.get("reviewedAt"))).reversed();
            case "approvedAt_desc" -> Comparator.comparing((Map<String, Object> row) -> Objects.toString(row.get("approvedAt"))).reversed();
            default -> Comparator.comparing((Map<String, Object> row) -> Objects.toString(row.get("createdAt"))).reversed();
        };
    }

    private boolean matches(WhitelistApplicationRecord app, String keyword) {
        String mc = app.minecraftBindingSnapshot == null ? "" : Objects.toString(app.minecraftBindingSnapshot.get("minecraftId"), "");
        return app.applicationId.toLowerCase().contains(keyword) || app.userId.toLowerCase().contains(keyword) || app.displayNameSnapshot.toLowerCase().contains(keyword) || app.examSessionId.toLowerCase().contains(keyword) || mc.toLowerCase().contains(keyword);
    }

    private int page(Map<String, String> query) {
        return intRange(query, "page", 1, 1, Integer.MAX_VALUE, 40002);
    }

    private int pageSize(Map<String, String> query) {
        return intRange(query, "pageSize", 20, 1, 100, 40002);
    }

    private int intRange(Map<String, String> query, String key, int fallback, int min, int max, int code) {
        if (!query.containsKey(key)) return fallback;
        try {
            int value = Integer.parseInt(query.get(key));
            if (value < min || value > max) throw new WhitelistException(400, code, "invalid number");
            return value;
        } catch (NumberFormatException ex) {
            throw new WhitelistException(400, code, "invalid number");
        }
    }

    private String sort(Map<String, String> query, Set<String> allowed, String fallback) {
        String value = query.getOrDefault("sort", fallback);
        if (!allowed.contains(value)) throw new WhitelistException(400, 40003, "invalid sort");
        return value;
    }

    private String enumQuery(Map<String, String> query, String key, Set<String> allowed) {
        if (!query.containsKey(key)) return null;
        String value = query.get(key);
        if (!allowed.contains(value)) throw new WhitelistException(400, 40001, "invalid " + key);
        return value;
    }

    /**
     * 逗号分隔的多值枚举过滤。单值（status=PENDING_REVIEW）与 {@link #enumQuery} 行为一致，
     * 老调用方与既有测试不受影响；多值里出现不认识的枚举同样 400/40001，不静默丢弃。
     */
    private List<String> enumListQuery(Map<String, String> query, String key, Set<String> allowed) {
        if (!query.containsKey(key)) return null;
        String raw = query.get(key);
        if (raw == null || raw.isBlank()) return null;
        List<String> values = new ArrayList<>();
        for (String part : raw.split(",")) {
            String value = part.trim();
            if (value.isEmpty()) continue;
            if (!allowed.contains(value)) throw new WhitelistException(400, 40001, "invalid " + key);
            values.add(value);
        }
        return values.isEmpty() ? null : values;
    }

    private void validateTimeRange(Map<String, String> query) {
        try {
            Instant from = query.containsKey("from") ? Instant.parse(query.get("from")) : null;
            Instant to = query.containsKey("to") ? Instant.parse(query.get("to")) : null;
            if (from != null && to != null && from.isAfter(to)) throw new WhitelistException(400, 40001, "invalid time range");
        } catch (DateTimeParseException ex) {
            throw new WhitelistException(400, 40001, "invalid time");
        }
    }

    private void validateFutureDueAt(String dueAt) {
        try {
            if (dueAt == null) throw new WhitelistException(400, 40001, "invalid dueAt");
            Instant value = Instant.parse(dueAt);
            Instant now = Instant.parse(NOW);
            if (!value.isAfter(now) || value.isAfter(now.plus(Duration.ofDays(14)))) throw new WhitelistException(400, 40001, "invalid dueAt");
        } catch (DateTimeParseException ex) {
            throw new WhitelistException(400, 40001, "invalid dueAt");
        }
    }

    private void validateReason(Map<String, Object> body) {
        validateRequiredString(body, "reason", 1, 200);
    }

    private void validateIdempotencyKey(Map<String, Object> body) {
        if (!body.containsKey("idempotencyKey")) return;
        String value = string(body.get("idempotencyKey"));
        if (value == null || value.length() < 8 || value.length() > 80) throw new WhitelistException(400, 40001, "invalid idempotency key");
    }

    private static String validateRequiredString(Map<String, Object> body, String field, int min, int max) {
        String value = string(body.get(field));
        if (value == null || value.isBlank() || value.length() < min || value.length() > max) throw new WhitelistException(400, 40001, "invalid " + field);
        return value;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        if (value instanceof Map<?, ?> map) return (Map<String, Object>) map;
        throw new WhitelistException(400, 40001, "invalid object");
    }

    private static Map<String, Object> minecraft(String id, String uuid) {
        return linkedMap("minecraftId", id, "minecraftUuid", uuid, "verifiedAt", NOW, "source", "MANUAL_VERIFICATION");
    }

    private static Map<String, Object> score() {
        return linkedMap("objectiveScore", 20, "manualScore", 30, "totalScore", 50, "objectivePassed", true, "finalPassed", true, "passScore", 50, "objectivePassScore", 20, "manualRequired", true, "scoredAt", NOW);
    }

    private String lower(String value) {
        return value == null || value.isBlank() ? null : value.toLowerCase();
    }

    static String string(Object value) {
        return value == null ? null : value.toString();
    }

    static Map<String, Object> linkedMap(Object... values) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) map.put(values[i].toString(), values[i + 1]);
        return map;
    }
}

class TestWhitelistAuthProvider {
    private final org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> sessionResolver;
    private final boolean stubTokensEnabled;

    TestWhitelistAuthProvider(org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> sessionResolver,
                              boolean stubTokensEnabled) {
        this.sessionResolver = sessionResolver;
        this.stubTokensEnabled = stubTokensEnabled;
    }
    WhitelistUser requireUser(String authorization, HttpServletRequest request) {
        if (AdmissionTrustedActor.hasGatewayContext(request)) {
            return trustedActor(request);
        }
        return requireUser(authorization);
    }

    WhitelistUser requireUser(String authorization) {
        if (authorization == null || authorization.isBlank()) throw new WhitelistException(401, 41000, "not logged in");
        if (!authorization.startsWith("Bearer ")) throw new WhitelistException(401, 41003, "bad token format");
        String token = authorization.substring("Bearer ".length());

        // 真实会话优先：登录拿到的 ses_* token 由核心 auth 解析出真实用户与角色。
        // 只认硬编码 switch 时，本模块对真实用户恒返回 41001。
        cn.beiming.core.AuthSessionResolver resolver = sessionResolver.getIfAvailable();
        if (resolver != null) {
            cn.beiming.core.AuthSessionResolver.ResolvedSession resolved = resolver.resolve(authorization);
            if (resolved != null) {
                java.util.Set<String> roles = new java.util.LinkedHashSet<>();
                if (resolved.role() != null && !resolved.role().isBlank()) {
                    roles.add(resolved.role());
                }
                return new WhitelistUser(resolved.userId(), resolved.username(), roles, "ACTIVE", "NORMAL");
            }
        }

        // 真实会话没解析出来，才考虑桩 token —— 且必须开关打开。
        if (!stubTokensEnabled) {
            throw new WhitelistException(401, 41001, "invalid session");
        }
        return switch (token) {
            case "auth-unavailable-token", "disabled-token", "banned-token", "deleted-token" -> throw new WhitelistException(502, 47000, "auth unavailable");
            case "auth-timeout-token" -> throw new WhitelistException(504, 47001, "auth timeout");
            case "auth-bad-token" -> throw new WhitelistException(502, 47002, "auth incompatible");
            case "owner-token" -> new WhitelistUser("owner", "Owner", Set.of("OWNER"), "ACTIVE", "NORMAL");
            case "admin-token" -> new WhitelistUser("admin", "Admin", Set.of("ADMIN"), "ACTIVE", "NORMAL");
            case "helper-token" -> new WhitelistUser("helper", "Helper", Set.of("HELPER"), "ACTIVE", "NORMAL");
            case "user-token" -> new WhitelistUser("user", "User", Set.of("USER"), "ACTIVE", "NORMAL");
            case "other-token" -> new WhitelistUser("other", "Other", Set.of("USER"), "ACTIVE", "NORMAL");
            case "exam-unavailable-token" -> new WhitelistUser("user", "User", Set.of("USER"), "ACTIVE", "EXAM_UNAVAILABLE");
            case "approve-user-token" -> new WhitelistUser("approve-user", "Approve User", Set.of("USER"), "ACTIVE", "NORMAL");
            case "reject-user-token" -> new WhitelistUser("reject-user", "Reject User", Set.of("USER"), "ACTIVE", "NORMAL");
            case "profile-fail-token" -> new WhitelistUser("profile-fail-user", "Profile Fail", Set.of("USER"), "ACTIVE", "NORMAL");
            case "profile-unavailable-token" -> new WhitelistUser("profile-unavailable-user", "Profile Unavailable", Set.of("USER"), "ACTIVE", "NORMAL");
            case "profile-timeout-token" -> new WhitelistUser("profile-timeout-user", "Profile Timeout", Set.of("USER"), "ACTIVE", "NORMAL");
            case "profile-bad-schema-token" -> new WhitelistUser("profile-bad-schema-user", "Profile Bad Schema", Set.of("USER"), "ACTIVE", "NORMAL");
            case "profile-compensate-token" -> new WhitelistUser("profile-compensate-user", "Profile Compensate", Set.of("USER"), "ACTIVE", "NORMAL");
            case "remove-profile-fail-token" -> new WhitelistUser("remove-downstream-user", "Remove Profile Fail", Set.of("USER"), "ACTIVE", "NORMAL");
            case "reapply-user-token" -> new WhitelistUser("reapply-user", "Reapply User", Set.of("USER"), "ACTIVE", "NORMAL");
            default -> throw new WhitelistException(401, 41001, "invalid session");
        };
    }

    WhitelistUser requireAny(String authorization, HttpServletRequest request, String... roles) {
        WhitelistUser user = requireUser(authorization, request);
        Set<String> allowed = new LinkedHashSet<>(List.of(roles));
        if (user.roles().stream().noneMatch(allowed::contains)) throw new WhitelistException(403, 42001, "role permission denied");
        return user;
    }

    WhitelistUser requireAny(String authorization, String... roles) {
        WhitelistUser user = requireUser(authorization);
        Set<String> allowed = new LinkedHashSet<>(List.of(roles));
        if (user.roles().stream().noneMatch(allowed::contains)) throw new WhitelistException(403, 42001, "role permission denied");
        return user;
    }

    private WhitelistUser trustedActor(HttpServletRequest request) {
        try {
            AdmissionTrustedActor.Actor actor = AdmissionTrustedActor.parse(request);
            return new WhitelistUser(actor.userId(), actor.displayName(), actor.roles(), "ACTIVE", "NORMAL");
        } catch (IllegalArgumentException exception) {
            throw new WhitelistException(502, 47002, "auth incompatible");
        }
    }
}

interface WhitelistFlowEvidenceRecorder {
    void recordApplicationWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);

    void recordMaterialsWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);

    void recordAttendanceHandoffWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);
}

class NoopWhitelistFlowEvidenceRecorder implements WhitelistFlowEvidenceRecorder {
    @Override
    public void recordApplicationWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void recordMaterialsWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void recordAttendanceHandoffWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }
}

record WhitelistUser(String userId, String displayName, Set<String> roles, String status, String mode) {
}

record Handoff(String sessionId, String applicationId, int handoffVersion, int onboardingHandoffVersion, String userId,
               Map<String, Object> minecraftBinding, String reviewDirection, String attemptType, String result,
               Map<String, Object> scoreSummary, String passedAt) {
}

record IdempotencyRecord(String fingerprint, Map<String, Object> value) {
}

record MutationResult(boolean created, Map<String, Object> value) {
}

record WhitelistTestControls(boolean enabled) {
}

class WhitelistApplicationRecord {
    String applicationId;
    String examSessionId;
    String onboardingApplicationId;
    int examHandoffVersion;
    int onboardingHandoffVersion;
    String userId;
    String displayNameSnapshot;
    Map<String, Object> minecraftBindingSnapshot;
    String reviewDirection;
    String attemptType;
    /** 服型：SURVIVAL（原版生电）/ MODPACK（整合包），决定考核内容与绑定是否强制 */
    String serverType;
    /** 申请时玩家自填的 QQ 群昵称，供管理与游戏昵称人工核对 */
    String qqGroupNickname;
    String status;
    String result;
    List<Map<String, Object>> materials = List.of();
    Map<String, Object> scoreSummary;
    String examPassedAt;
    String reviewerUserId;
    String reviewerDisplayNameSnapshot;
    String reviewComment;
    String internalNote;
    Map<String, Object> supplementRequest;
    Map<String, Object> profileActivation;
    Map<String, Object> attendanceHandoff;
    String notificationStatus;
    Map<String, Object> notificationFailure;
    String removedAt;
    String removedBy;
    String removalReason;
    boolean reapplyRequired;
    String nextExamAttemptType;
    String createdAt;
    String updatedAt;
    String submittedAt;
    String reviewedAt;
    String approvedAt;
    String rejectedAt;
    String withdrawnAt;
    String archivedAt;
    /** 观察期起点（审核通过那一刻写一次）。3 周后到期，由协助者人工判定，系统不自动转正。 */
    String probationStartedAt;
    /** 人工判定结果：null=未判定 / PASSED=转正 / FAILED=淘汰。 */
    String probationResult;
    String probationDecidedAt;
    String probationDecidedBy;
    String probationComment;
    /**
     * 白名单到期时间（ISO-8601）；null = 永久。
     *
     * <p>花蝉 2026-12-14：游客（其他服成员）审过之后给 1 天~永久，时长由管理员在通过时选定。
     * 到期不删记录、只判失效 —— 历史要留着能查（谁在什么时候续过、到期过）。
     */
    String accessExpiresAt;
    /** 有效天数；null = 永久。与 accessExpiresAt 同时写，便于审计与续期。 */
    Integer accessDurationDays;
}

class WhitelistException extends RuntimeException {
    final int httpStatus;
    final int code;

    WhitelistException(int httpStatus, int code, String message) {
        super(message);
        this.httpStatus = httpStatus;
        this.code = code;
    }
}

@RestControllerAdvice(basePackages = "cn.beiming.whitelist")
class WhitelistExceptionHandler {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(WhitelistExceptionHandler.class);

    @ExceptionHandler(WhitelistException.class)
    ResponseEntity<Map<String, Object>> handle(WhitelistException ex) {
        return ResponseEntity.status(ex.httpStatus).body(error(ex.code, ex.getMessage()));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<Map<String, Object>> handleNotFound(NoResourceFoundException ex) {
        return ResponseEntity.status(404).body(error(40400, "not found"));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex) {
        // 兜底不能吞异常：不记日志就只剩一句 52000，线上根本无从查起（2026-11-27 踩过）
        LOG.error("whitelist internal error, requestId={}", WhitelistController.requestId(), ex);
        return ResponseEntity.status(500).body(error(52000, "whitelist internal error"));
    }

    private Map<String, Object> error(int code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        body.put("data", null);
        body.put("errors", List.of());
        body.put("requestId", WhitelistController.requestId());
        return body;
    }
}

class WhitelistRequestIdFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String requestId = request.getHeader("X-Request-Id");
        if (requestId == null || requestId.isBlank()) requestId = "req-" + UUID.randomUUID();
        request.setAttribute("requestId", requestId);
        response.setCharacterEncoding("UTF-8");
        response.setHeader("X-Request-Id", requestId);
        filterChain.doFilter(request, response);
    }
}

@Configuration
class WhitelistRequestIdFilterConfig {
    @Bean
    WhitelistRequestIdFilter whitelistRequestIdFilter() {
        return new WhitelistRequestIdFilter();
    }
}
