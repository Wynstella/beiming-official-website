package cn.beiming.exam;

import cn.beiming.admission.AdmissionTrustedActor;
import cn.beiming.admission.persistence.ExamPersistence;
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
import org.springframework.web.bind.annotation.PutMapping;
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
class ExamModule {
    @Bean
    ExamStore examStore(ExamTestControls testControls, ExamPersistence examPersistence,
                        org.springframework.beans.factory.ObjectProvider<cn.beiming.core.OnboardingDirectionResolver> onboardingDirectionResolver,
                        org.springframework.beans.factory.ObjectProvider<cn.beiming.core.OnboardingApplicantResolver> onboardingApplicantResolver,
                        org.springframework.beans.factory.ObjectProvider<cn.beiming.core.NotificationPublisher> notificationPublisher,
                        org.springframework.beans.factory.ObjectProvider<cn.beiming.core.StaffDirectory> staffDirectory) {
        ExamStore store = new ExamStore(testControls, examPersistence,
                onboardingDirectionResolver.getIfAvailable(),
                onboardingApplicantResolver.getIfAvailable());
        store.seed();
        // 交卷提醒（花蝉 2026-12-05）：玩家交卷后要主动叫有阅卷权限的人，
        // 不能等人想起来去开后台队列。用 core 契约 + ObjectProvider —— 只跑 exam 切片测试时拿到 null。
        store.wireNotifications(notificationPublisher.getIfAvailable(), staffDirectory.getIfAvailable());
        return store;
    }

    /**
     * 把「通用卷过了没」暴露给 onboarding：两轮制下必须通用卷先过才解锁「选方向」，
     * 而 onboarding 不许直接依赖 exam 包，所以走 core 契约。
     */
    @Bean
    cn.beiming.core.ExamGateResolver examGateResolver(
            org.springframework.beans.factory.ObjectProvider<ExamStore> examStoreProvider) {
        // 不能直接注入 ExamStore：examStore → onboardingDirectionResolver → onboardingStore
        // → examGateResolver → examStore 会成环。延迟取不给静态图减边，所以这里把实现装进
        // 静态持有者（ExamGateHolder），onboarding / whitelist 从那边取，图上一个依赖边都没有。
        cn.beiming.core.ExamGateResolver resolver = new cn.beiming.core.ExamGateResolver() {
            @Override
            public boolean generalExamPassed(String userId) {
                ExamStore store = examStoreProvider.getIfAvailable();
                return store != null && store.generalExamPassed(userId);
            }

            @Override
            public boolean directionExamPassed(String userId, String reviewDirection) {
                ExamStore store = examStoreProvider.getIfAvailable();
                return store != null && store.directionExamPassed(userId, reviewDirection);
            }
        };
        cn.beiming.core.ExamGateHolder.install(resolver);
        return resolver;
    }

    /**
     * 鉴权提供者。
     *
     * <p>硬编码 token 只在 {@code exam.auth.stub-tokens-enabled=true} 时可用，生产默认 false；
     * 否则真实登录拿到的 {@code ses_*} token 永远命中不到，本模块对真实用户不可用。
     */
    @Bean
    TestExamAuthProvider examAuthProvider(
            org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> sessionResolver,
            org.springframework.beans.factory.ObjectProvider<cn.beiming.core.MemberStatusLookup> memberStatusLookup,
            @org.springframework.beans.factory.annotation.Value("${exam.auth.stub-tokens-enabled:false}") boolean stubTokensEnabled) {
        return new TestExamAuthProvider(sessionResolver, memberStatusLookup, stubTokensEnabled);
    }

    @Bean
    ExamTestControls examTestControls(@Value("${exam.test-controls.enabled:false}") boolean enabled) {
        return new ExamTestControls(enabled);
    }

    @Bean
    @ConditionalOnMissingBean
    ExamFlowEvidenceRecorder examFlowEvidenceRecorder() {
        return new NoopExamFlowEvidenceRecorder();
    }
}

@RestController
@RequestMapping("/api/v1/exams")
class ExamController {
    private final ExamStore store;
    private final TestExamAuthProvider auth;
    private final ExamFlowEvidenceRecorder evidenceRecorder;

    ExamController(ExamStore store, TestExamAuthProvider auth, ExamFlowEvidenceRecorder evidenceRecorder) {
        this.store = store;
        this.auth = auth;
        this.evidenceRecorder = evidenceRecorder;
    }

    @PostMapping("/me/sessions")
    ResponseEntity<Map<String, Object>> createSession(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                      @RequestBody(required = false) Map<String, Object> body,
                                                      HttpServletRequest request) {
        ExamUser user = auth.requireUser(authorization, request);
        MutationResult result = store.createSession(user, bodyOrEmpty(body), request);
        int responseCode = result.created() ? HttpStatus.CREATED.value() : HttpStatus.OK.value();
        evidenceRecorder.recordSessionWrite(request, result.created() ? "EXAM_SESSION_CREATED" : "EXAM_SESSION_REPLAYED", result.value(), responseCode);
        return ResponseEntity.status(responseCode).body(okBody(result.value()));
    }

    @GetMapping("/me/sessions/current")
    Map<String, Object> currentSession(@RequestHeader(value = "Authorization", required = false) String authorization,
                                       HttpServletRequest request) {
        ExamUser user = auth.requireUser(authorization, request);
        return ok(store.currentSession(user, request));
    }

    @GetMapping("/me/sessions")
    Map<String, Object> mySessions(@RequestHeader(value = "Authorization", required = false) String authorization,
                                   @RequestParam Map<String, String> query,
                                   HttpServletRequest request) {
        ExamUser user = auth.requireUser(authorization, request);
        return ok(store.mySessions(user, query, request));
    }

    @GetMapping("/me/sessions/{sessionId}/paper")
    Map<String, Object> paper(@RequestHeader(value = "Authorization", required = false) String authorization,
                              @PathVariable String sessionId,
                              HttpServletRequest request) {
        ExamUser user = auth.requireUser(authorization, request);
        return ok(store.paper(user, sessionId, request));
    }

    @PutMapping("/me/sessions/{sessionId}/answers")
    Map<String, Object> saveAnswers(@RequestHeader(value = "Authorization", required = false) String authorization,
                                    @PathVariable String sessionId,
                                    @RequestBody(required = false) Map<String, Object> body,
                                    HttpServletRequest request) {
        ExamUser user = auth.requireUser(authorization, request);
        Map<String, Object> payload = store.saveAnswers(user, sessionId, bodyOrEmpty(body), request);
        evidenceRecorder.recordAnswerWrite(request, "EXAM_ANSWERS_SAVED", payload, HttpStatus.OK.value());
        return ok(payload);
    }

    @PostMapping("/me/sessions/{sessionId}/submit")
    Map<String, Object> submit(@RequestHeader(value = "Authorization", required = false) String authorization,
                               @PathVariable String sessionId,
                               @RequestBody(required = false) Map<String, Object> body,
                               HttpServletRequest request) {
        ExamUser user = auth.requireUser(authorization, request);
        Map<String, Object> payload = store.submit(user, sessionId, bodyOrEmpty(body), request);
        evidenceRecorder.recordSessionWrite(request, "EXAM_SESSION_SUBMITTED", payload, HttpStatus.OK.value());
        return ok(payload);
    }

    @PatchMapping("/me/sessions/{sessionId}/supplement")
    Map<String, Object> supplement(@RequestHeader(value = "Authorization", required = false) String authorization,
                                   @PathVariable String sessionId,
                                   @RequestBody(required = false) Map<String, Object> body,
                                   HttpServletRequest request) {
        ExamUser user = auth.requireUser(authorization, request);
        return ok(store.supplement(user, sessionId, bodyOrEmpty(body), request));
    }

    @GetMapping("/me/sessions/{sessionId}/result")
    Map<String, Object> result(@RequestHeader(value = "Authorization", required = false) String authorization,
                               @PathVariable String sessionId,
                               HttpServletRequest request) {
        ExamUser user = auth.requireUser(authorization, request);
        return ok(store.result(user, sessionId, request));
    }

    @PostMapping("/admin/sessions/unified")
    Map<String, Object> createUnifiedSessions(@RequestHeader(value = "Authorization", required = false) String authorization,
                                             @RequestBody(required = false) Map<String, Object> body,
                                             HttpServletRequest request) {
        // 统一发卷是「管理处主动给一批人开卷」，不是协助性工作：HELPER 的权限止于批卷，
        // 发卷会决定谁进入考核流程，归 ADMIN/OWNER。
        ExamUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.createUnifiedSessions(actor, bodyOrEmpty(body), request));
    }

    @GetMapping("/admin/sessions")
    Map<String, Object> adminSessions(@RequestHeader(value = "Authorization", required = false) String authorization,
                                      @RequestParam Map<String, String> query,
                                      HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "HELPER", "ADMIN", "OWNER");
        return ok(store.adminSessions(actor, query, request));
    }

    @GetMapping("/admin/sessions/{sessionId}")
    Map<String, Object> adminSession(@RequestHeader(value = "Authorization", required = false) String authorization,
                                     @PathVariable String sessionId,
                                     HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "HELPER", "ADMIN", "OWNER");
        return ok(store.adminSession(actor, sessionId, request));
    }

    @PatchMapping("/admin/sessions/{sessionId}/manual-review")
    Map<String, Object> manualReview(@RequestHeader(value = "Authorization", required = false) String authorization,
                                     @PathVariable String sessionId,
                                     @RequestBody(required = false) Map<String, Object> body,
                                     HttpServletRequest request) {
        // 阅卷放行 HELPER：批卷是协助性质的工作，结果可被 ADMIN/OWNER 复核、可走 result-correction 纠正，
        // 出错代价有限。对比 whitelist 的 approve/reject/request-supplement 仍锁 ADMIN/OWNER——
        // 那几步等于放人进服，错了直接污染线上白名单，不能交给协助者。查询类端点本来就对 HELPER 开放。
        ExamUser actor = auth.requireAny(authorization, request, "HELPER", "ADMIN", "OWNER");
        return ok(store.manualReview(actor, sessionId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/sessions/{sessionId}/allow-retake")
    Map<String, Object> allowRetake(@RequestHeader(value = "Authorization", required = false) String authorization,
                                    @PathVariable String sessionId,
                                    @RequestBody(required = false) Map<String, Object> body,
                                    HttpServletRequest request) {
        // 放行重考等于决定谁能再考一次，跟白名单放人同级，只给 ADMIN/OWNER。
        ExamUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.allowRetake(actor, sessionId, bodyOrEmpty(body), request));
    }

    /** 剔除考核资格：只重置这一场的成绩，不动成员身份（与 profile 的 REMOVED 严格分开）。 */
    @PatchMapping("/admin/sessions/{sessionId}/revoke-qualification")
    Map<String, Object> revokeQualification(@RequestHeader(value = "Authorization", required = false) String authorization,
                                            @PathVariable String sessionId,
                                            @RequestBody(required = false) Map<String, Object> body,
                                            HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.revokeQualification(actor, sessionId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/sessions/{sessionId}/result-correction")
    Map<String, Object> resultCorrection(@RequestHeader(value = "Authorization", required = false) String authorization,
                                         @PathVariable String sessionId,
                                         @RequestBody(required = false) Map<String, Object> body,
                                         HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.resultCorrection(actor, sessionId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/sessions/{sessionId}/request-supplement")
    Map<String, Object> requestSupplement(@RequestHeader(value = "Authorization", required = false) String authorization,
                                          @PathVariable String sessionId,
                                          @RequestBody(required = false) Map<String, Object> body,
                                          HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.requestSupplement(actor, sessionId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/sessions/{sessionId}/cancel")
    Map<String, Object> cancel(@RequestHeader(value = "Authorization", required = false) String authorization,
                               @PathVariable String sessionId,
                               @RequestBody(required = false) Map<String, Object> body,
                               HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.cancel(actor, sessionId, bodyOrEmpty(body), request));
    }

    @GetMapping("/admin/sessions/{sessionId}/whitelist-handoff")
    Map<String, Object> whitelistHandoff(@RequestHeader(value = "Authorization", required = false) String authorization,
                                         @PathVariable String sessionId,
                                         HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.whitelistHandoff(actor, sessionId, request));
    }

    @GetMapping("/admin/question-bank/questions")
    Map<String, Object> questions(@RequestHeader(value = "Authorization", required = false) String authorization,
                                  @RequestParam Map<String, String> query,
                                  HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "HELPER", "ADMIN", "OWNER");
        return ok(store.questions(actor, query, request));
    }

    @GetMapping("/admin/question-bank/questions/{questionId}/versions")
    Map<String, Object> questionVersions(@RequestHeader(value = "Authorization", required = false) String authorization,
                                         @PathVariable String questionId,
                                         @RequestParam Map<String, String> query,
                                         HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "HELPER", "ADMIN", "OWNER");
        return ok(store.questionVersions(actor, questionId, query, request));
    }

    @PostMapping("/admin/question-bank/questions")
    ResponseEntity<Map<String, Object>> createQuestion(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                       @RequestBody(required = false) Map<String, Object> body,
                                                       HttpServletRequest request) {
        // 协助者也能出题：parseQuestion 里状态写死 DRAFT，建出来就是待审草稿，
        // 要进试卷池必须由 ADMIN/OWNER 后续 PATCH 成 ACTIVE。
        ExamUser actor = auth.requireAny(authorization, request, "HELPER", "ADMIN", "OWNER");
        Map<String, Object> payload = store.createQuestion(actor, bodyOrEmpty(body), request);
        evidenceRecorder.recordQuestionWrite(request, "EXAM_QUESTION_CREATED", payload, HttpStatus.CREATED.value());
        return ResponseEntity.status(HttpStatus.CREATED).body(okBody(payload));
    }

    @PatchMapping("/admin/question-bank/questions/{questionId}")
    Map<String, Object> updateQuestion(@RequestHeader(value = "Authorization", required = false) String authorization,
                                       @PathVariable String questionId,
                                       @RequestBody(required = false) Map<String, Object> body,
                                       HttpServletRequest request) {
        // 协助者可以改题干和分值，但 status 的审核闸在 store.updateQuestion 里，
        // 他改不了 ACTIVE——不能自己把草稿放行。
        ExamUser actor = auth.requireAny(authorization, request, "HELPER", "ADMIN", "OWNER");
        return ok(store.updateQuestion(actor, questionId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/question-bank/questions/{questionId}/archive")
    Map<String, Object> archiveQuestion(@RequestHeader(value = "Authorization", required = false) String authorization,
                                        @PathVariable String questionId,
                                        @RequestBody(required = false) Map<String, Object> body,
                                        HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.archiveQuestion(actor, questionId, bodyOrEmpty(body), request));
    }

    @GetMapping("/admin/paper-templates")
    Map<String, Object> templates(@RequestHeader(value = "Authorization", required = false) String authorization,
                                  @RequestParam Map<String, String> query,
                                  HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "HELPER", "ADMIN", "OWNER");
        return ok(store.templates(actor, query, request));
    }

    @PostMapping("/admin/paper-templates")
    ResponseEntity<Map<String, Object>> createTemplate(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                       @RequestBody(required = false) Map<String, Object> body,
                                                       HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ResponseEntity.status(HttpStatus.CREATED).body(okBody(store.createTemplate(actor, bodyOrEmpty(body), request)));
    }

    @PatchMapping("/admin/paper-templates/{templateId}")
    Map<String, Object> updateTemplate(@RequestHeader(value = "Authorization", required = false) String authorization,
                                       @PathVariable String templateId,
                                       @RequestBody(required = false) Map<String, Object> body,
                                       HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.updateTemplate(actor, templateId, bodyOrEmpty(body), request));
    }

    @GetMapping("/admin/paper-templates/{templateId}/publish-preview")
    Map<String, Object> publishPreview(@RequestHeader(value = "Authorization", required = false) String authorization,
                                       @PathVariable String templateId,
                                       HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "HELPER", "ADMIN", "OWNER");
        return ok(store.publishPreview(actor, templateId, request));
    }

    @PatchMapping("/admin/paper-templates/{templateId}/publish")
    Map<String, Object> publishTemplate(@RequestHeader(value = "Authorization", required = false) String authorization,
                                        @PathVariable String templateId,
                                        @RequestBody(required = false) Map<String, Object> body,
                                        HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.publishTemplate(actor, templateId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/paper-templates/{templateId}/archive")
    Map<String, Object> archiveTemplate(@RequestHeader(value = "Authorization", required = false) String authorization,
                                        @PathVariable String templateId,
                                        @RequestBody(required = false) Map<String, Object> body,
                                        HttpServletRequest request) {
        ExamUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        return ok(store.archiveTemplate(actor, templateId, bodyOrEmpty(body), request));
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

class ExamStore implements cn.beiming.core.ExamHandoffResolver {
    /** 交卷通知这类副作用失败必须留痕，否则「通知从没发出去」永远没人发现。 */
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(ExamStore.class);
    /** 运行时的真实时间戳（UTC 带 Z）。 */
    private static String nowIso() { return java.time.Instant.now().toString(); }
    private static final Set<String> DIRECTIONS = Set.of("REDSTONE", "LATE_GAME", "BUILDING", "GENERAL", "TRAINEE", "COMMUNITY");
    /**
     * 服型（花蝉 2026-11-27 定）：考核内容分岔的维度。
     * SURVIVAL 原版生电服按《生电服服规》出题（更新抑制/立项/假人/打印机等硬性条款），
     * MODPACK 整合包服只考《服务器守则》的基本友好合作。
     */
    private static final Set<String> SERVER_TYPES = Set.of("SURVIVAL", "MODPACK", "GUEST");
    private static final Set<String> TYPES = Set.of("SINGLE_CHOICE", "MULTIPLE_CHOICE", "TRUE_FALSE", "SHORT_TEXT");
    /** 题目状态。DRAFT 建出来后必须显式置 ACTIVE 才进试卷池（此前缺这一步，接口建的题永远选不中） */
    private static final Set<String> QUESTION_STATUSES = Set.of("DRAFT", "ACTIVE");
    private static final Set<String> DIFFICULTIES = Set.of("NORMAL", "RECHECK");
    private static final Set<String> SESSION_STATUSES = Set.of("IN_PROGRESS", "PENDING_MANUAL_REVIEW", "NEEDS_SUPPLEMENT", "SUPPLEMENT_SUBMITTED", "AUTO_PASSED", "AUTO_FAILED", "MANUAL_PASSED", "MANUAL_FAILED", "EXPIRED", "CANCELLED");
    private static final Set<String> RESULTS = Set.of("PENDING", "PASSED", "FAILED", "NEEDS_SUPPLEMENT", "EXPIRED", "CANCELLED");
    private final Map<String, ExamSessionRecord> sessions = new ConcurrentHashMap<>();
    private final Map<String, String> currentByUser = new ConcurrentHashMap<>();
    private final Map<String, ExamQuestionRecord> questions = new ConcurrentHashMap<>();
    private final Map<String, List<ExamQuestionRecord>> questionVersions = new ConcurrentHashMap<>();
    private final Map<String, PaperTemplateRecord> templates = new ConcurrentHashMap<>();
    private final Map<String, IdempotencyRecord> idempotency = new ConcurrentHashMap<>();
    private final Set<String> whitelistHandoffGenerated = ConcurrentHashMap.newKeySet();
    private final List<Map<String, Object>> audits = new ArrayList<>();
    private final ExamTestControls testControls;
    private final ExamPersistence persistence;
    /** 读 onboarding 登记的真实审核方向；为 null 时回落 applicationId 字面值判断（测试上下文）。 */
    private final cn.beiming.core.OnboardingDirectionResolver onboardingDirectionResolver;
    /** 按申请查考生快照（管理员统一发卷用）。切片测试不装配时为 null。 */
    private final cn.beiming.core.OnboardingApplicantResolver onboardingApplicantResolver;
    private int idSeq = 3000;
    /** 一次统一发卷最多带几个申请。再多基本是误操作，而且整批在一个 synchronized 里跑，太大会卡住其他发卷请求。 */
    private static final int MAX_UNIFIED_BATCH = 50;
    private int whitelistHandoffSnapshotsTotal;
    /** 站内通知投递口。**可为 null**：不装配 Spring 的切片测试不接通知，业务照旧。 */
    private cn.beiming.core.NotificationPublisher notificationPublisher;
    /** 按角色取收件人（交卷提醒发给有阅卷权限的人）。同样可为 null。 */
    private cn.beiming.core.StaffDirectory staffDirectory;

    /**
     * 由 {@code @Bean} 在 Spring 装配后调一次。
     *
     * <p>用 setter 而不是构造参数：{@code new ExamStore(testControls, persistence)} 在大量测试里被直接调用，
     * 改构造签名要同步改一遍，而测试本来就不需要通知。
     */
    void wireNotifications(cn.beiming.core.NotificationPublisher publisher,
                           cn.beiming.core.StaffDirectory directory) {
        this.notificationPublisher = publisher;
        this.staffDirectory = directory;
    }

    ExamStore(ExamTestControls testControls, ExamPersistence persistence) {
        this(testControls, persistence, null);
    }

    ExamStore(ExamTestControls testControls, ExamPersistence persistence,
              cn.beiming.core.OnboardingDirectionResolver onboardingDirectionResolver) {
        this(testControls, persistence, onboardingDirectionResolver, null);
    }

    ExamStore(ExamTestControls testControls, ExamPersistence persistence,
              cn.beiming.core.OnboardingDirectionResolver onboardingDirectionResolver,
              cn.beiming.core.OnboardingApplicantResolver onboardingApplicantResolver) {
        this.testControls = testControls;
        this.persistence = persistence;
        this.onboardingDirectionResolver = onboardingDirectionResolver;
        this.onboardingApplicantResolver = onboardingApplicantResolver;
    }

    void seed() {
        // 先读回正式库：库里已经有真实数据时绝不能再 seed —— ExamPostgresPersistence.seed()
        // 开头是一串 DELETE，无条件执行会让每次重启都清空考卷（2026-12-05 实测：重启后
        // exam_sessions 只剩刚刚新开的一场，历史记录和编号一起被顶掉）。
        loadPersistedBank();
        loadPersistedSessions();
        if (!questions.isEmpty() || !sessions.isEmpty()) {
            return;
        }
        addQuestion(question("q-redstone-single", "SINGLE_CHOICE", "REDSTONE", "NORMAL", "Run a test before enabling a shared machine.", options("A", "B"), List.of("A"), null, 10, List.of("redstone"), "ACTIVE"));
        addQuestion(question("q-redstone-multiple", "MULTIPLE_CHOICE", "REDSTONE", "NORMAL", "Pick safe redstone rollout steps.", options("A", "B", "C"), List.of("A", "C"), null, 10, List.of("redstone"), "ACTIVE"));
        addQuestion(question("q-redstone-short", "SHORT_TEXT", "REDSTONE", "NORMAL", "Explain how to keep a redstone build reproducible.", List.of(), List.of(), "Mention timing and rollback.", 30, List.of("redstone"), "ACTIVE"));
        addQuestion(question("q-general-single", "SINGLE_CHOICE", "GENERAL", "NORMAL", "What should a new player read first?", options("A", "B"), List.of("A"), null, 10, List.of("general"), "ACTIVE"));
        addQuestion(question("q-general-true", "TRUE_FALSE", "GENERAL", "NORMAL", "Rules apply before whitelist approval.", options("A", "B"), List.of("A"), null, 10, List.of("general"), "ACTIVE"));
        // passScore 50→40、objectivePassScore 20→10：红石卷客观题满分只有 20（单选10+多选10），
        // 问答题 30；此前两项阈值都顶到满分，等于「任何一题答错就永远过不了」，实测客观全对但
        // 问答只给 10 分就判 MANUAL_FAILED。调到 40/10 后：客观错一题仍可进人工阅卷，
        // 客观+问答合计 40 即通过，既保留门槛又留出容错。
        templates.put("tpl-redstone", template("tpl-redstone", "Redstone normal", "REDSTONE", "NORMAL", "PUBLISHED", 1, 45, 40, 10, List.of(
                rule("SINGLE_CHOICE", 1, 10, List.of("redstone")),
                rule("MULTIPLE_CHOICE", 1, 10, List.of("redstone")),
                rule("SHORT_TEXT", 1, 30, List.of("redstone"))
        )));
        templates.put("tpl-general", template("tpl-general", "General normal", "GENERAL", "NORMAL", "PUBLISHED", 1, 30, 20, 20, List.of(
                rule("SINGLE_CHOICE", 1, 10, List.of("general")),
                rule("TRUE_FALSE", 1, 10, List.of("general"))
        )));
        audits.add(auditRow("audit-seed-1", "admin", "EXAM", "seed", "EXAM_SEEDED", "SUCCESS", "LOW", null, null, null));
        persistence.seed(questions.values().stream().map(question -> questionView(question, true)).toList(), templates.values().stream().map(this::templateView).toList(), audits);
        loadPersistedBank();
        loadPersistedSessions();
    }

    /**
     * 从正式库读回题库与模板，覆盖 seed 的硬编码数据。
     *
     * <p>在此之前题库只有写、没有读：进程重启后内存里只剩上面 5 道硬编码种子题，
     * 管理员通过接口新建的题全部消失（库里明明有行，考生却永远考不到，且不报错）。
     *
     * <p>为什么用「覆盖」而不是「合并」：库里那份是运维的真实状态，包括人家把某些
     * 占位题归档成 ARCHIVED 的决定。合并会让已归档的题又冒出来。
     *
     * <p>读回为空（内存模式）就什么都不做，保留 seed 的数据，行为与从前一致。
     */
    private void loadPersistedBank() {
        List<Map<String, Object>> storedQuestions = persistence.loadQuestions();
        List<Map<String, Object>> storedTemplates = persistence.loadTemplates();
        if (storedQuestions == null || storedQuestions.isEmpty()) return;
        Map<String, ExamQuestionRecord> loadedQuestions = new LinkedHashMap<>();
        for (Map<String, Object> row : storedQuestions) {
            ExamQuestionRecord question = questionFromRow(row);
            if (question != null) loadedQuestions.put(question.questionId, question);
        }
        if (!loadedQuestions.isEmpty()) {
            questions.clear();
            questions.putAll(loadedQuestions);
        }
        if (storedTemplates == null || storedTemplates.isEmpty()) return;
        Map<String, PaperTemplateRecord> loadedTemplates = new LinkedHashMap<>();
        for (Map<String, Object> row : storedTemplates) {
            PaperTemplateRecord template = templateFromRow(row);
            if (template != null) loadedTemplates.put(template.templateId, template);
        }
        if (!loadedTemplates.isEmpty()) {
            templates.clear();
            templates.putAll(loadedTemplates);
        }
    }

    /**
     * 从正式库读回考试场次。
     *
     * <p>2026-12-05 实测：重启后内存一场不剩，而 {@code idSeq} 从 3000 重新计数，新开的卷
     * 直接拿 {@code exam-3001} 去 upsert，把历史考卷原地覆盖 —— 考生看不到旧记录，管理台
     * 也看不到，没有报错。所以读回之后必须把 {@code idSeq} 推到已有最大编号。
     */
    private void loadPersistedSessions() {
        List<Map<String, Object>> rows = persistence.loadSessions();
        if (rows == null || rows.isEmpty()) return;
        Map<String, ExamSessionRecord> loaded = new LinkedHashMap<>();
        int maxSeq = idSeq;
        for (Map<String, Object> row : rows) {
            ExamSessionRecord session = sessionFromRow(row);
            if (session == null) continue;
            loaded.put(session.sessionId, session);
            maxSeq = Math.max(maxSeq, seqOfSessionId(session.sessionId));
        }
        if (loaded.isEmpty()) return;
        sessions.clear();
        sessions.putAll(loaded);
        idSeq = maxSeq;
        // currentByUser 是「这人当前还没结束的那张卷」的内存索引，原来只在创建时写、从不重建。
        // 后果（2026-12-05 实测）：重启后这个 Map 是空的 —— /me/sessions/current 明明有卷却返回 null；
        // 更糟的是 createSession 里「同一申请号有未结束场次就直接返回旧卷」那道保护随之失效，
        // 同一个人会被发第二张卷（库里 seed-in-progress 真出现了两张 IN_PROGRESS）。
        // 按 createdAt 升序回填，后写覆盖前写，最后留下的就是最新的未结束场次。
        currentByUser.clear();
        List<ExamSessionRecord> byCreatedAt = new ArrayList<>(loaded.values());
        byCreatedAt.sort(java.util.Comparator.comparing(s -> s.createdAt == null ? "" : s.createdAt));
        for (ExamSessionRecord session : byCreatedAt) {
            if (session.userId != null && !ended(session.status)) {
                currentByUser.put(session.userId, session.sessionId);
            }
        }
    }

    private static int seqOfSessionId(String sessionId) {
        if (sessionId == null) return 0;
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(\\d+)$").matcher(sessionId);
        try {
            return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private ExamSessionRecord sessionFromRow(Map<String, Object> row) {
        Object idRaw = row.get("sessionId");
        if (idRaw == null) return null;
        ExamSessionRecord session = new ExamSessionRecord();
        session.sessionId = String.valueOf(idRaw);
        session.applicationId = nullableText(row.get("applicationId"));
        session.onboardingHandoffVersion = intOr(row.get("handoffVersion"), 1);
        session.userId = nullableText(row.get("userId"));
        session.displayName = nullableText(row.get("displayNameSnapshot"));
        session.minecraftBinding = mapOfObject(row.get("minecraftBindingSnapshot"));
        session.reviewDirection = stringOr(row.get("reviewDirection"), "GENERAL");
        // stage 必须回填：库里写对了但这里不读，hydrate 出来的每一场都是 DIRECTION，
        // 后台的「通用卷 / 方向卷」分段就会把通用卷全算进方向卷（2026-12-05 实测踩到）。
        session.stage = stringOr(row.get("stage"), "DIRECTION");
        // origin 三处缺一不可（迁移列 / SELECT / 这里）。少了这一句，库里存了 UNIFIED，
        // 重启后管理台按 origin 过滤出来的「统一考试」永远是空列表。
        session.origin = stringOr(row.get("origin"), "IMMEDIATE");
        session.attemptType = stringOr(row.get("attemptType"), "FIRST_TIME");
        session.difficulty = stringOr(row.get("difficulty"), "NORMAL");
        session.status = stringOr(row.get("status"), "IN_PROGRESS");
        session.result = stringOr(row.get("result"), "PENDING");
        session.templateId = nullableText(row.get("templateId"));
        session.templateVersion = intOr(row.get("templateVersion"), 1);
        session.paperId = nullableText(row.get("paperId"));
        Map<String, Object> paper = mapOfObject(row.get("paperSnapshot"));
        session.questions = listOfMaps(paper.get("questions")).stream()
                .map(this::questionFromRow)
                .filter(java.util.Objects::nonNull)
                .toList();
        Map<String, Object> score = mapOfObject(row.get("scoreSummary"));
        session.objectiveScore = intOr(score.get("objectiveScore"), 0);
        // 2026-12-14 修：这里原来只回填 objectiveScore，另外四个判分字段读丢了。
        // 症状：库里 score_summary 写着 {totalScore:30, finalPassed:true, objectivePassed:true}，
        // 重启后后台详情显示「未通过」（objectivePassed 回 boolean 默认值 false、
        // totalScore/finalPassed 回 null），而 result 仍是 PASSED —— 摘要与结论互相矛盾，
        // 阅卷人按摘要判断就会误判。判分结果只能有 score_summary 一个来源，全部回填。
        session.objectivePassed = Boolean.TRUE.equals(score.get("objectivePassed"));
        // totalScore / finalPassed 三态：null 表示「还没判出结果」（待人工阅卷、未交卷），
        // 不能拿 0 / false 顶替 —— 那会把「等人工」说成「零分未通过」。
        session.totalScore = score.get("totalScore") instanceof Number number ? number.intValue() : null;
        session.manualScore = score.get("manualScore") instanceof Number number ? number.intValue() : null;
        session.finalPassed = score.get("finalPassed") instanceof Boolean flag ? flag : null;
        // 判分阈值优先取独立列（V38）：它属于「这一场按什么标准判」，不是判分结果的副产品。
        // 改前只从 scoreSummary 取，而未交卷的场次根本没写过 scoreSummary，重启后阈值一律归零，
        // 判分 objective >= 0 恒真 —— 通用卷只拿 10 分也判 PASSED。存量行为 0 时回落快照里的值。
        int passFromColumn = intOr(row.get("passScore"), 0);
        int objectivePassFromColumn = intOr(row.get("objectivePassScore"), 0);
        session.passScore = passFromColumn > 0 ? passFromColumn : intOr(score.get("passScore"), 0);
        session.objectivePassScore = objectivePassFromColumn > 0 ? objectivePassFromColumn : intOr(score.get("objectivePassScore"), 0);
        // 限时也只认独立列：它决定 expiresAt 与前端倒计时，落库前一直是内存值，
        // 重启读回 0 会让前端显示「不限时」、过期判定一并失效。
        session.timeLimitMinutes = intOr(row.get("timeLimitMinutes"), 0);
        // 规则型字段（V50）：这三个也只在内存里活过，重启会一起丢。
        // retake_authorized 尤其要命 —— 它归 null 就把管理员已放行的重考重新锁死（43916）。
        session.serverType = nullableText(row.get("serverType"));
        session.retakeAuthorized = row.get("retakeAuthorized") instanceof Boolean flag ? flag : null;
        session.qualificationRevocation = mapOfObject(row.get("qualificationRevocation"));
        // 第二道保险：持久化层已在 map 里把空 jsonb 归一成 null，这里再兜一次
        // （切片测试里可能拿到别处拼的 map）。readJson 本身不改 —— 其他 jsonb 列靠它的
        // 空集合兜 NPE，改全局会把风险推到别处。
        if (session.qualificationRevocation != null && session.qualificationRevocation.isEmpty()) {
            session.qualificationRevocation = null;
        }
        session.manualRequired = Boolean.TRUE.equals(score.get("manualRequired"));
        // 2026-12-14 修：作答内容原来完全没回填（answer_snapshot 列在表里，写的时候却被
        // upsertSession 写死成空数组），于是已交的卷子在阅卷人眼里是空白的 —— 有问答题的卷子
        // 必须人工给分，看不到作答就无从判分。这里从 answer_snapshot 读回当前有效答案。
        session.answers = listOfMaps(row.get("answers"));
        session.manualReview = mapOfObject(row.get("manualReview"));
        session.supplementRequest = mapOfObject(row.get("supplementRequest"));
        // 补充作答的题号清单没有独立列，正式落点是 supplement_request.questionIds。
        // 不回填的症状很隐蔽：状态仍是 NEEDS_SUPPLEMENT、页面也提示补交，但考生一交就被
        // 409/43916「question not requested」顶回来 —— 补充功能整体死掉，且不影响启动。
        Object supplementIds = session.supplementRequest.get("questionIds");
        if (supplementIds instanceof List<?> ids) {
            session.supplementQuestionIds = ids.stream().map(String::valueOf).toList();
        }
        session.notificationStatus = nullableText(row.get("notificationStatus"));
        session.startedAt = nullableText(row.get("startedAt"));
        session.lastSavedAt = nullableText(row.get("lastSavedAt"));
        session.submittedAt = nullableText(row.get("submittedAt"));
        session.reviewedAt = nullableText(row.get("reviewedAt"));
        session.expiresAt = nullableText(row.get("expiresAt"));
        session.passedAt = nullableText(row.get("passedAt"));
        session.cancelledAt = nullableText(row.get("cancelledAt"));
        session.createdAt = nullableText(row.get("createdAt"));
        session.updatedAt = nullableText(row.get("updatedAt"));
        return session;
    }

    private static String nullableText(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static int intOr(Object value, int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mapOfObject(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listOfMaps(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) out.add((Map<String, Object>) map);
        }
        return out;
    }

    private ExamQuestionRecord questionFromRow(Map<String, Object> row) {
        Object id = row.get("questionId");
        if (id == null) return null;
        ExamQuestionRecord question = new ExamQuestionRecord();
        question.questionId = String.valueOf(id);
        question.type = stringOr(row.get("type"), "SINGLE_CHOICE");
        question.reviewDirection = stringOr(row.get("reviewDirection"), "GENERAL");
        question.difficulty = stringOr(row.get("difficulty"), "NORMAL");
        question.stem = stringOr(row.get("stem"), "");
        question.options = asOptionList(row.get("options"));
        question.correctOptionIds = asStringList(row.get("correctOptionIds"));
        question.referenceAnswer = row.get("referenceAnswer") == null ? null : String.valueOf(row.get("referenceAnswer"));
        question.score = row.get("score") instanceof Number number ? number.intValue() : 0;
        question.tags = asStringList(row.get("tags"));
        question.status = stringOr(row.get("status"), "DRAFT");
        // 服型：NULL 表示两服共用，别硬塞成 MODPACK，否则通用题就变成整合包专属了
        question.serverType = row.get("serverType") == null ? null : String.valueOf(row.get("serverType"));
        question.version = row.get("version") instanceof Number number ? number.intValue() : 1;
        question.createdAt = row.get("createdAt") == null ? nowIso() : String.valueOf(row.get("createdAt"));
        question.updatedAt = row.get("updatedAt") == null ? nowIso() : String.valueOf(row.get("updatedAt"));
        return question;
    }

    private PaperTemplateRecord templateFromRow(Map<String, Object> row) {
        Object id = row.get("templateId");
        if (id == null) return null;
        PaperTemplateRecord template = new PaperTemplateRecord();
        template.templateId = String.valueOf(id);
        template.name = stringOr(row.get("name"), "");
        template.reviewDirection = stringOr(row.get("reviewDirection"), "GENERAL");
        template.difficulty = stringOr(row.get("difficulty"), "NORMAL");
        template.status = stringOr(row.get("status"), "DRAFT");
        template.serverType = row.get("serverType") == null ? null : String.valueOf(row.get("serverType"));
        template.timeLimitMinutes = row.get("timeLimitMinutes") instanceof Number number ? number.intValue() : 0;
        template.passScore = row.get("passScore") instanceof Number number ? number.intValue() : 0;
        template.objectivePassScore = row.get("objectivePassScore") instanceof Number number ? number.intValue() : 0;
        template.contentRuleVersion = row.get("contentRuleVersion") == null ? null : String.valueOf(row.get("contentRuleVersion"));
        template.retakeCooldownHours = row.get("retakeCooldownHours") instanceof Number number ? number.intValue() : 0;
        template.version = row.get("version") instanceof Number number ? number.intValue() : 1;
        template.createdAt = row.get("createdAt") == null ? nowIso() : String.valueOf(row.get("createdAt"));
        template.updatedAt = row.get("updatedAt") == null ? nowIso() : String.valueOf(row.get("updatedAt"));
        template.publishedAt = row.get("publishedAt") == null ? null : String.valueOf(row.get("publishedAt"));
        template.questionRules = asRuleList(row.get("questionRules"));
        return template;
    }

    private String stringOr(Object value, String fallback) {
        return value == null || String.valueOf(value).isBlank() ? fallback : String.valueOf(value);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> asOptionList(Object raw) {
        if (!(raw instanceof List<?> list)) return new ArrayList<>();
        List<Map<String, Object>> options = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> option = new LinkedHashMap<>();
                map.forEach((key, value) -> option.put(String.valueOf(key), value));
                options.add(option);
            }
        }
        return options;
    }

    private List<String> asStringList(Object raw) {
        if (!(raw instanceof List<?> list)) return new ArrayList<>();
        List<String> values = new ArrayList<>();
        for (Object item : list) {
            if (item != null) values.add(String.valueOf(item));
        }
        return values;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> asRuleList(Object raw) {
        return asOptionList(raw);
    }

    /**
     * 管理员统一发卷（{@code origin=UNIFIED}）：一次给一批 onboarding 申请开卷。
     *
     * <p>出卷本身完全复用 {@link #createSession}，只有 origin 不同 —— 两条入口必须给出同样难度的卷子，
     * 否则同一个人换个入口就能拿到更好考的那份。
     *
     * <p>逐条独立处理：批量里某个人的申请状态不对（已经考过、没有可用模板）不该让整批发不出去。
     * 管理员需要看见具体是哪几个人没发成、什么原因，而不是一个笼统的失败。
     */
    synchronized Map<String, Object> createUnifiedSessions(ExamUser actor, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        String reason = string(body.get("reason"));
        if (reason == null || reason.isBlank()) {
            throw new ExamException(400, 40001, "reason is required");
        }
        if (onboardingApplicantResolver == null) {
            // 拿不到考生是谁就别发卷：宁可明确报错，也别用空的显示名把卷子发出去。
            throw new ExamException(503, 46931, "onboarding resolver unavailable");
        }
        String stage = "GENERAL".equalsIgnoreCase(string(body.get("stage"))) ? "GENERAL" : "DIRECTION";
        List<String> applicationIds = new ArrayList<>();
        for (String raw : asStringList(body.get("applications"))) {
            String id = raw == null ? null : raw.trim();
            // 去重：同一个人重复提交两次不该拿到两份卷子。
            if (id != null && !id.isBlank() && !applicationIds.contains(id)) {
                applicationIds.add(id);
            }
        }
        if (applicationIds.isEmpty()) {
            throw new ExamException(400, 40001, "applications is required");
        }
        if (applicationIds.size() > MAX_UNIFIED_BATCH) {
            throw new ExamException(400, 40001, "too many applications");
        }
        List<Map<String, Object>> issued = new ArrayList<>();
        List<Map<String, Object>> skipped = new ArrayList<>();
        for (String applicationId : applicationIds) {
            cn.beiming.core.OnboardingApplicantResolver.Applicant applicant =
                    onboardingApplicantResolver.resolve(applicationId);
            if (applicant == null || applicant.userId() == null || applicant.userId().isBlank()) {
                skipped.add(mapOf("applicationId", applicationId, "code", 43910, "message", "onboarding not ready"));
                continue;
            }
            // profileStatus 传 null：语义是「这个人还没有档案」，正是统一发卷要打的那批人。
            // 传申请状态会有副作用 —— 申请是 PENDING 而这个人档案早已 ACTIVE 时，
            // 下面 createSession 会按「已有成员档案」直接 409 把人挡掉。
            ExamUser candidate = new ExamUser(
                    applicant.userId(),
                    applicant.displayName() == null || applicant.displayName().isBlank()
                            ? applicant.userId() : applicant.displayName(),
                    Set.of("USER"), "PENDING", applicant.minecraftBinding(), null);
            // 幂等键必须带上「这一次点击」的批次 key，不能是固定的 unified:{申请号}:{stage}。
            // createSession 的幂等缓存按 userId + body 命中：键写死的话，管理员放行重考之后再统一
            // 发卷，body 一模一样，直接命中上一次的缓存返回那张旧卷，重考卷永远发不出来（2026-12-05 实测）。
            // 缓存本身已按 userId 隔离，所以键里不必再放申请号。
            String batchKey = string(body.get("idempotencyKey"));
            Map<String, Object> issueBody = mapOf(
                    "applicationId", applicationId,
                    "stage", stage,
                    "idempotencyKey", "unified:" + stage + ":" + batchKey);
            try {
                MutationResult result = createSession(candidate, issueBody, request, "UNIFIED");
                issued.add(result.value());
            } catch (ExamException ex) {
                // 单条失败不中断整批：管理员要看的是「谁没发出去」，不是一条错整个 4xx。
                skipped.add(mapOf("applicationId", applicationId, "code", ex.code, "message", ex.getMessage()));
            }
        }
        audit(actor, "EXAM_SESSION", "unified-batch", "EXAM_UNIFIED_ISSUED", "MEDIUM", null,
                issued.size() + " issued / " + skipped.size() + " skipped", reason);
        return mapOf("stage", stage,
                "issued", issued, "skipped", skipped,
                "issuedTotal", issued.size(), "skippedTotal", skipped.size());
    }

    synchronized MutationResult createSession(ExamUser user, Map<String, Object> body, HttpServletRequest request) {
        return createSession(user, body, request, "IMMEDIATE");
    }

    /**
     * 出卷主流程。
     *
     * @param origin {@code IMMEDIATE} = 玩家自己申请触发；{@code UNIFIED} = 管理员统一发卷。
     *               两者出卷逻辑必须完全一致，只有来源标记不同 —— 否则同一个人走两条入口
     *               会拿到两份难度不同的卷子。
     */
    synchronized MutationResult createSession(ExamUser user, Map<String, Object> body, HttpServletRequest request, String origin) {
        validateIdempotencyKey(body);
        // 2026-12-13：通用卷是「注册后第一件事」，不该被入服申请卡住（花蝉 2026-11-27 定：
        // 「开始考试……不需要有入服申请」）。此前这里对 applicationId 做 validateRequiredString，
        // 没有申请的玩家连通用测试都开不了 —— 前端只能显示一张开不出卷的按钮。
        // 方向卷仍然必须有申请：卷子要按申请里的方向与服型挑。
        String rawStageEarly = string(body.get("stage"));
        boolean generalRequest = "GENERAL".equalsIgnoreCase(rawStageEarly);
        String applicationId = nullableText(body.get("applicationId"));
        boolean hasApplication = applicationId != null && !applicationId.isBlank();
        if (!generalRequest && !hasApplication) {
            throw new ExamException(400, 40001, "invalid applicationId");
        }
        IdempotencyRecord replay = replay(user.userId(), "CREATE_SESSION", body);
        if (replay != null) return new MutationResult(false, replay.value());
        // 通用卷不看方向（两服共用一套题），没有申请时给一份不绑定申请的 handoff。
        Handoff handoff = generalRequest && !hasApplication
                ? new Handoff(null, user.userId(), "GENERAL", null)
                : handoff(user, applicationId, request);
        if ("ACTIVE".equals(user.profileStatus()) || "INACTIVE".equals(user.profileStatus())) {
            throw new ExamException(409, 43911, "member profile exists");
        }
        if (testControls.enabled() && "CONTENT_UNAVAILABLE".equals(user.profileStatus())) {
            throw new ExamException(502, 46930, "content unavailable");
        }
        String currentId = currentByUser.get(user.userId());
        if (currentId != null) {
            ExamSessionRecord current = sessions.get(currentId);
            if (current != null && hasApplication && applicationId.equals(current.applicationId) && !ended(current.status)) {
                Map<String, Object> view = sessionView(current, false);
                remember(user.userId(), "CREATE_SESSION", body, view);
                return new MutationResult(false, view);
            }
        }
        // 两轮制：GENERAL = 注册后所有人先考的通用守则卷（不看方向，两服共用同一套题）；
        // DIRECTION = 选完方向后的方向卷，只有生电要考。缺省 DIRECTION，兼容老客户端与老用例。
        // 闸门只对「显式声明了 stage」的请求生效：老客户端不带这个字段，行为保持原样。
        String rawStage = rawStageEarly;
        String stage = generalRequest ? "GENERAL" : "DIRECTION";
        boolean gated = rawStage != null && !rawStage.isBlank();
        // 没过的人不能自己重考，必须管理员放行（PATCH .../allow-retake）——
        // 只针对方向卷：通用卷全客观、系统自动判分，没过可以直接再来一次。
        if ("DIRECTION".equals(stage)) {
            ExamSessionRecord blocked = latestFinishedOfStage(user.userId(), "DIRECTION");
            if (blocked != null && "FAILED".equals(blocked.result) && !Boolean.TRUE.equals(blocked.retakeAuthorized)) {
                throw new ExamException(409, 43916, "retake requires approval");
            }
        }
        String difficulty = "REMOVED".equals(user.profileStatus()) ? "RECHECK" : "NORMAL";
        String attemptType = "REMOVED".equals(user.profileStatus()) ? "RECHECK" : "FIRST_TIME";
        if (gated && "GENERAL".equals(stage) && generalExamPassed(user.userId())) {
            throw new ExamException(409, 43918, "general exam already passed");
        }
        if (gated && "DIRECTION".equals(stage) && !generalExamPassed(user.userId())) {
            // 通用卷没过就出方向卷 = 让人跳过守则直接考生电，正是这一轮要堵的口子。
            throw new ExamException(409, 43917, "general exam not passed");
        }
        PaperTemplateRecord template = "GENERAL".equals(stage)
                ? latestTemplate("GENERAL", difficulty, null)
                : latestTemplate(handoff.reviewDirection(), difficulty, handoff.serverType());
        if (template == null) throw new ExamException(409, 43914, "no published template");
        if (requiresContent(user, template, request)) throw new ExamException(502, 46930, "content unavailable");
        // 编号先定、但不占位：洗牌种子就是它，同一场卷重放必得同一套题。
        // `idSeq` 只在真正落地时才自增（与原来一样），失败路径不会让编号跳号。
        String sessionId = "exam-" + (idSeq + 1);
        List<ExamQuestionRecord> selected = selectQuestions(template, sessionId);
        if (selected.isEmpty()) throw new ExamException(409, 43915, "question bank not enough");
        failBeforeWrite(request);
        idSeq++;
        ExamSessionRecord session = new ExamSessionRecord();
        session.sessionId = sessionId;
        session.applicationId = applicationId;
        session.onboardingHandoffVersion = 1;
        session.userId = user.userId();
        session.displayName = user.displayName();
        session.minecraftBinding = user.minecraftBinding();
        session.reviewDirection = handoff.reviewDirection();
        session.serverType = template.serverType != null ? template.serverType : handoff.serverType();
        session.origin = origin;
        session.stage = stage;
        session.attemptType = attemptType;
        session.difficulty = difficulty;
        session.status = "IN_PROGRESS";
        session.result = "PENDING";
        session.templateId = template.templateId;
        session.templateVersion = template.version;
        session.paperId = "paper-" + session.sessionId;
        session.questions = selected;
        session.timeLimitMinutes = template.timeLimitMinutes;
        session.passScore = template.passScore;
        session.objectivePassScore = template.objectivePassScore;
        session.startedAt = nowIso();
        // 2026-12-03：expiresAt 原来写死 "2026-05-30T12:00:00Z"，进入 12 月后
        // 每个新会话一创建就已经过期，提交直接 400（契约测试就是这样红的）。
        // 正确口径是「开始时间 + 模板限时」；不限时（timeLimitMinutes<=0）就给 null。
        session.expiresAt = session.timeLimitMinutes > 0
                ? java.time.Instant.parse(session.startedAt).plusSeconds(60L * session.timeLimitMinutes).toString()
                : null;
        session.createdAt = nowIso();
        session.updatedAt = nowIso();
        session.notificationStatus = notificationStatus(request);
        sessions.put(session.sessionId, session);
        currentByUser.put(user.userId(), session.sessionId);
        audit(user, "EXAM_SESSION", session.sessionId, "EXAM_SESSION_CREATED", "LOW", null, session.status, null);
        Map<String, Object> view = sessionView(session, false);
        remember(user.userId(), "CREATE_SESSION", body, view);
        persistence.persistSessionWrite(request, user.userId(), actorRole(user), "exam.create-session", "EXAM_SESSION_CREATED", "LOW", null, session.status, null, idempotencyKey(body), canonical(body), sessionPersistenceView(session), view, 201);
        return new MutationResult(true, view);
    }

    synchronized Object currentSession(ExamUser user, HttpServletRequest request) {
        String currentId = currentByUser.get(user.userId());
        if (currentId == null) return null;
        ExamSessionRecord session = sessions.get(currentId);
        if (session == null || ended(session.status)) return null;
        return sessionView(session, false);
    }

    synchronized Map<String, Object> mySessions(ExamUser user, Map<String, String> query, HttpServletRequest request) {
        int page = page(query);
        int pageSize = pageSize(query);
        String status = enumQuery(query, "status", SESSION_STATUSES);
        String result = enumQuery(query, "result", RESULTS);
        String sort = sort(query, Set.of("createdAt_desc", "createdAt_asc", "submittedAt_desc", "updatedAt_desc"), "createdAt_desc");
        List<Map<String, Object>> rows = sessions.values().stream()
                .filter(session -> user.userId().equals(session.userId))
                .filter(session -> status == null || status.equals(session.status))
                .filter(session -> result == null || result.equals(session.result))
                .map(session -> sessionView(session, false))
                .sorted(sessionComparator(sort))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    synchronized Map<String, Object> paper(ExamUser user, String sessionId, HttpServletRequest request) {
        ExamSessionRecord session = requireOwnedSession(user, sessionId);
        if (!"IN_PROGRESS".equals(session.status) && !"NEEDS_SUPPLEMENT".equals(session.status)) {
            throw new ExamException(409, 43913, "session status conflict");
        }
        return paperView(session, false);
    }

    synchronized Map<String, Object> saveAnswers(ExamUser user, String sessionId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        IdempotencyRecord replay = replay(user.userId(), "SAVE:" + sessionId, body);
        if (replay != null) return replay.value();
        ExamSessionRecord session = requireOwnedSession(user, sessionId);
        if (!"IN_PROGRESS".equals(session.status)) {
            throw new ExamException(409, Set.of("AUTO_PASSED", "AUTO_FAILED", "MANUAL_PASSED", "MANUAL_FAILED", "PENDING_MANUAL_REVIEW", "SUPPLEMENT_SUBMITTED").contains(session.status) ? 43918 : 43913, "cannot save answers");
        }
        // 存草稿同样挡超时：不然到期后还能偷偷改答案，再交给管理员人工复核。
        requireNotExpired(session, "cannot save answers");
        List<Map<String, Object>> answers = answerList(body);
        validateAnswers(session, answers, false, false);
        failStoreOnly(request);
        session.answers = copyList(answers);
        session.lastSavedAt = nowIso();
        session.updatedAt = nowIso();
        Map<String, Object> sheet = mapOf("sessionId", session.sessionId, "answers", session.answers, "draft", true, "savedAt", nowIso(), "submittedAt", null);
        remember(user.userId(), "SAVE:" + sessionId, body, sheet);
        // 2026-12-14 修：草稿原来只写 exam_answer_sheets 留痕，不更新 exam_sessions 那一行。
        // 后果：页面上「已自动保存」闪一下，进程重启后答案和 lastSavedAt 全丢，跟没存一样。
        // 读回的唯一来源是场次行 —— 所以 answerPersistenceView 带上完整场次字段，
        // persistAnswerWrite 里连同 upsertSession 一起写（不新增幂等 scope / 审计条数）。
        persistence.persistAnswerWrite(request, user.userId(), actorRole(user), "exam.save-answers", "EXAM_ANSWERS_SAVED", idempotencyKey(body), canonical(body), answerPersistenceView(session, sheet), sheet, 200);
        return sheet;
    }

    synchronized Map<String, Object> submit(ExamUser user, String sessionId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        IdempotencyRecord replay = replay(user.userId(), "SUBMIT:" + sessionId, body);
        if (replay != null) return replay.value();
        ExamSessionRecord session = requireOwnedSession(user, sessionId);
        if (!"IN_PROGRESS".equals(session.status)) {
            throw new ExamException(409, Set.of("PENDING_MANUAL_REVIEW", "AUTO_PASSED", "AUTO_FAILED", "MANUAL_PASSED", "MANUAL_FAILED").contains(session.status) ? 43918 : 43913, "cannot submit");
        }
        // 超时就不再收卷：倒计时到 0 之后还能交，等于「限时」只是页面上的装饰。
        // 2026-12-14 实测：把 expires_at 拨到 10 分钟前，submit 照样 200 判分。
        requireNotExpired(session, "cannot submit");
        List<Map<String, Object>> answers = answerList(body);
        validateAnswers(session, answers, true, false);
        failBeforeWrite(request);
        session.answers = copyList(answers);
        score(session, answers);
        session.submittedAt = nowIso();
        session.updatedAt = nowIso();
        session.notificationStatus = notificationStatus(request);
        audit(user, "EXAM_SESSION", session.sessionId, "EXAM_SUBMITTED", "MEDIUM", "IN_PROGRESS", session.status, null);
        Map<String, Object> view = sessionView(session, false);
        remember(user.userId(), "SUBMIT:" + sessionId, body, view);
        persistence.persistSessionWrite(request, user.userId(), actorRole(user), "exam.submit", "EXAM_SUBMITTED", "MEDIUM", "IN_PROGRESS", session.status, null, idempotencyKey(body), canonical(body), sessionPersistenceView(session), view, 200);
        // 只有「等人工阅卷」的卷子才叫人：自动通过的没人需要看，别拿提醒去刷协助者的通知列表。
        if ("PENDING_MANUAL_REVIEW".equals(session.status)) {
            notifyStaffOfSubmission(session);
        }
        return view;
    }

    /**
     * 交卷后提醒有阅卷权限的人（花蝉 2026-12-05：推一条「谁交了哪张卷」，点进去直达卷子）。
     *
     * <p>只发给负责人、不群发：收件人 = HELPER/ADMIN/OWNER，去掉考生自己。
     * 正文只写公开信息（谁、什么方向、哪一场），内部备注一个字都不带 —— 站内通知是
     * 系统消息，别把阅卷人才能看的东西混进去。通知失败绝不阻断交卷：卷子已经落库。
     */
    private void notifyStaffOfSubmission(ExamSessionRecord session) {
        if (notificationPublisher == null || staffDirectory == null) return;
        try {
            List<String> staff = staffDirectory.staffUserIds(Set.of("OWNER", "ADMIN", "HELPER"));
            List<String> targets = staff.stream().filter(id -> !id.equals(session.userId)).toList();
            if (targets.isEmpty()) return;
            String who = session.displayName == null || session.displayName.isBlank()
                    ? "有玩家" : session.displayName;
            notificationPublisher.deliver(
                    "有新的考核卷待阅",
                    who + " 交了" + directionLabel(session.reviewDirection) + "方向的考核卷，等人工阅卷。",
                    // type 必须落在 notification_messages_type_check 白名单里
                    // （SYSTEM/AUDIT/WHITELIST/EXAM/CONTENT/RESOURCE/ATTENDANCE/COMMUNITY/ACTIVITY/OPS）。
                    // 写 EXAM_SUBMISSION 这种细分值会被 CHECK 直接拒掉，异常又被下面的 catch 吞掉，
                    // 表现成「交卷很快、通知从来没到」。细分语义交给 sourceModule + sourceId 承载。
                    "EXAM",
                    "EXAM",
                    session.sessionId,
                    "/admin/exams?session=" + session.sessionId,
                    targets);
        } catch (RuntimeException exception) {
            // 通知是副作用：投递失败不能让交卷报错。但必须留痕 —— 静默吞掉会让
            // 「通知从来没发出去」这类事故一直没人发现（本轮就是靠它查出来的）。
            LOG.warn("exam submission notification failed: session={}", session.sessionId, exception);
        }
    }

    private static String directionLabel(String direction) {
        if (direction == null) return "通用";
        return switch (direction) {
            case "REDSTONE" -> "生电";
            case "LATE_GAME" -> "后期";
            case "BUILDING" -> "建筑";
            case "TRAINEE" -> "见习";
            case "COMMUNITY" -> "交流";
            case "GENERAL" -> "通用";
            default -> "通用";
        };
    }

    synchronized Map<String, Object> supplement(ExamUser user, String sessionId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        IdempotencyRecord replay = replay(user.userId(), "SUPPLEMENT:" + sessionId, body);
        if (replay != null) return replay.value();
        ExamSessionRecord session = requireOwnedSession(user, sessionId);
        if (!"NEEDS_SUPPLEMENT".equals(session.status)) throw new ExamException(409, 43913, "not supplementable");
        List<Map<String, Object>> answers = answerList(body);
        validateAnswers(session, answers, true, true);
        failBeforeWrite(request);
        session.answers = mergeSupplement(session, answers);
        String before = session.status;
        session.status = "SUPPLEMENT_SUBMITTED";
        session.result = "PENDING";
        session.updatedAt = nowIso();
        session.notificationStatus = notificationStatus(request);
        audit(user, "EXAM_SESSION", session.sessionId, "EXAM_SUPPLEMENT_SUBMITTED", "MEDIUM", before, session.status, null);
        Map<String, Object> view = sessionView(session, false);
        remember(user.userId(), "SUPPLEMENT:" + sessionId, body, view);
        persistence.persistSessionWrite(request, user.userId(), actorRole(user), "exam.supplement", "EXAM_SUPPLEMENT_SUBMITTED", "MEDIUM", before, session.status, null, idempotencyKey(body), canonical(body), sessionPersistenceView(session), view, 200);
        return view;
    }

    synchronized Map<String, Object> result(ExamUser user, String sessionId, HttpServletRequest request) {
        ExamSessionRecord session = requireOwnedSession(user, sessionId);
        if ("IN_PROGRESS".equals(session.status)) throw new ExamException(409, 43913, "not submitted");
        return sessionView(session, false);
    }

    synchronized Map<String, Object> adminSessions(ExamUser actor, Map<String, String> query, HttpServletRequest request) {
        int page = page(query);
        int pageSize = pageSize(query);
        // 2026-12-03：adminSessions 的 status 接受逗号分隔多值，与白名单审核队列一致。
        // 单值行为不变（前方用户侧 mySessions 仍走 enumQuery）。
        List<String> statuses = enumListQuery(query, "status", SESSION_STATUSES);
        String result = enumQuery(query, "result", RESULTS);
        String direction = enumQuery(query, "reviewDirection", DIRECTIONS);
        String attemptType = enumQuery(query, "attemptType", Set.of("FIRST_TIME", "RECHECK"));
        String origin = enumQuery(query, "origin", Set.of("IMMEDIATE", "UNIFIED"));
        Boolean needsManual = boolQuery(query, "needsManualReview");
        String keyword = lower(query.get("keyword"));
        String sort = sort(query, Set.of("createdAt_desc", "submittedAt_desc", "updatedAt_desc", "status_asc", "score_desc"), "updatedAt_desc");
        // adminSessions 原来对所有角色都传 false，导致管理员在列表里也看不到撤销块
        // （读回永远是 null，跟「没被撤销过」无法区分）。按角色给标志：
        // qualificationRevocation 是审计内容，只给能操作的人看。
        boolean isAdminActor = actor.roles().contains("ADMIN") || actor.roles().contains("OWNER");
        List<Map<String, Object>> rows = sessions.values().stream()
                .filter(session -> statuses == null || statuses.contains(session.status))
                .filter(session -> result == null || result.equals(session.result))
                .filter(session -> direction == null || direction.equals(session.reviewDirection))
                .filter(session -> attemptType == null || attemptType.equals(session.attemptType))
                .filter(session -> origin == null || origin.equals(session.origin == null ? "IMMEDIATE" : session.origin))
                .filter(session -> needsManual == null || !needsManual || Set.of("PENDING_MANUAL_REVIEW", "SUPPLEMENT_SUBMITTED").contains(session.status))
                .filter(session -> keyword == null || matchesSession(session, keyword))
                .map(session -> sessionView(session, isAdminActor))
                .sorted(sessionComparator(sort))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    synchronized Map<String, Object> adminSession(ExamUser actor, String sessionId, HttpServletRequest request) {
        ExamSessionRecord session = requireSession(sessionId);
        // 同一个 admin 标志要贯穿整个详情：sessionView 里它管 serverType 与撤销块，
        // paperView 里它管 correctOptionIds / referenceAnswer。原来 paper 那行硬编码 true，
        // HELPER 一打开详情就拿得到全部答案（2026-12-14 真机 15/15 题全泄），
        // 而 HELPER 有阅卷权、没有改卷权，答案不在他该看的范围里。
        boolean admin = actor.roles().contains("ADMIN") || actor.roles().contains("OWNER");
        Map<String, Object> view = sessionView(session, admin);
        view.put("paper", paperView(session, admin));
        view.put("answerSheet", mapOf("sessionId", session.sessionId, "answers", session.answers, "draft", false, "savedAt", session.lastSavedAt, "submittedAt", session.submittedAt));
        return view;
    }

    /** 该用户最近一场已经结束的考核；从没考过返回 null。 */
    private ExamSessionRecord latestFinished(String userId) {
        ExamSessionRecord latest = null;
        for (ExamSessionRecord session : sessions.values()) {
            if (!userId.equals(session.userId) || !ended(session.status)) continue;
            if (latest == null || session.createdAt.compareTo(latest.createdAt) > 0) latest = session;
        }
        return latest;
    }

    /** 通用守则卷是否已经考过（result=PASSED）。只有这一轮过了，才允许开方向卷。 */
    boolean generalExamPassed(String userId) {
        for (ExamSessionRecord session : sessions.values()) {
            if (!userId.equals(session.userId)) continue;
            if (!"GENERAL".equals(session.stage)) continue;
            if ("PASSED".equals(session.result)) return true;
        }
        return false;
    }

    /** 指定方向的方向卷是否已经通过。整合包不考这一轮，调用方自己按 serverType 判断。 */
    boolean directionExamPassed(String userId, String reviewDirection) {
        if (reviewDirection == null || reviewDirection.isBlank()) return false;
        for (ExamSessionRecord session : sessions.values()) {
            if (!userId.equals(session.userId)) continue;
            if (!"DIRECTION".equals(session.stage)) continue;
            if (!reviewDirection.equals(session.reviewDirection)) continue;
            if ("PASSED".equals(session.result)) return true;
        }
        return false;
    }

    /**
     * 按轮次取最近一场已结束的卷。通用卷全是客观题、系统自动判分，没过可以自己再考；
     * 只有方向卷（含主观题、要人工阅卷）没过才必须等管理员放行 —— 所以拦截要分轮次看，
     * 否则一次通用卷失手就把人锁死，还得管理员手动解。
     */
    private ExamSessionRecord latestFinishedOfStage(String userId, String stage) {
        ExamSessionRecord latest = null;
        for (ExamSessionRecord session : sessions.values()) {
            if (!userId.equals(session.userId) || !ended(session.status)) continue;
            if (stage != null && !stage.equals(session.stage)) continue;
            if (latest == null || session.createdAt.compareTo(latest.createdAt) > 0) latest = session;
        }
        return latest;
    }

    /**
     * 放行重考（2026-12-04 花蝉定：没过的人要等人放行）。
     *
     * <p>只标这一场：放行后再考、又没过，新记录仍是未放行，必须再放一次。
     * 不走 profile 的 REMOVED —— 那是「剔除成员、整套重审」，比补考重得多。
     */
    synchronized Map<String, Object> allowRetake(ExamUser actor, String sessionId, Map<String, Object> body, HttpServletRequest request) {
        validateReason(body);
        validateIdempotencyKey(body);
        IdempotencyRecord replay = replay(actor.userId(), "ALLOW_RETAKE:" + sessionId, body);
        if (replay != null) return replay.value();
        ExamSessionRecord session = requireSession(sessionId);
        if (!"FAILED".equals(session.result)) {
            throw new ExamException(409, 43917, "retake not applicable");
        }
        Map<String, Object> view = sessionView(session, true);
        if (Boolean.TRUE.equals(session.retakeAuthorized)) {
            remember(actor.userId(), "ALLOW_RETAKE:" + sessionId, body, view);
            return view;
        }
        String before = session.status;
        session.retakeAuthorized = true;
        session.updatedAt = nowIso();
        audit(actor, "EXAM_SESSION", session.sessionId, "EXAM_RETAKE_ALLOWED", "MEDIUM", before, session.status, string(body.get("reason")));
        view = sessionView(session, true);
        remember(actor.userId(), "ALLOW_RETAKE:" + sessionId, body, view);
        persistence.persistSessionWrite(request, actor.userId(), actorRole(actor), "exam.allow-retake", "EXAM_RETAKE_ALLOWED", "MEDIUM", before, session.status, string(body.get("reason")), idempotencyKey(body), canonical(body), sessionPersistenceView(session), view, 200);
        return view;
    }

    /**
     * 剔除考核资格（花蝉 2026-12-05 定：只重置考核，不改 profile 的 REMOVED）。
     *
     * <p>语义是「这一场的成绩不算」：判过的人要重新考一遍，但成员身份、白名单状态、
     * 入服申请一概不动。profile 的 REMOVED 是「踢出成员、整套重审」，比这个大得多。
     *
     * <p>实现：本场从 PASSED 改回 FAILED，同时 retakeAuthorized=true，撤完立刻能重考，
     * 不必管理员再点一次放行。已经生成白名单交接的不许撤——那时人已经进服，
     * 要处理走成员流程。
     */
    synchronized Map<String, Object> revokeQualification(ExamUser actor, String sessionId, Map<String, Object> body, HttpServletRequest request) {
        validateReason(body);
        validateIdempotencyKey(body);
        IdempotencyRecord replay = replay(actor.userId(), "REVOKE_QUALIFICATION:" + sessionId, body);
        if (replay != null) return replay.value();
        ExamSessionRecord session = requireSession(sessionId);
        if (!"PASSED".equals(session.result)) {
            throw new ExamException(409, 43926, "qualification not revocable");
        }
        if (whitelistHandoffGenerated.contains(sessionId)) {
            throw new ExamException(409, 43925, "handoff already generated");
        }
        failBeforeWrite(request);
        String before = session.status;
        session.result = "FAILED";
        session.finalPassed = false;
        session.passedAt = null;
        session.status = session.manualRequired ? "MANUAL_FAILED" : "AUTO_FAILED";
        session.retakeAuthorized = true;
        session.updatedAt = nowIso();
        session.qualificationRevocation = mapOf("revokedBy", actor.userId(), "revokedByDisplayName", actor.displayName(),
                "revokedAt", nowIso(), "reason", string(body.get("reason")), "revokedFromStatus", before);
        audit(actor, "EXAM_SESSION", session.sessionId, "EXAM_QUALIFICATION_REVOKED", "HIGH", before, session.status, string(body.get("reason")));
        Map<String, Object> view = sessionView(session, true);
        remember(actor.userId(), "REVOKE_QUALIFICATION:" + sessionId, body, view);
        persistence.persistReviewWrite(request, actor.userId(), actorRole(actor), "exam.revoke-qualification", "EXAM_QUALIFICATION_REVOKED", before, session.status, string(body.get("reason")), idempotencyKey(body), canonical(body), sessionPersistenceView(session), view, 200);
        return view;
    }

    synchronized Map<String, Object> manualReview(ExamUser actor, String sessionId, Map<String, Object> body, HttpServletRequest request) {
        validateReason(body);
        validateIdempotencyKey(body);
        IdempotencyRecord replay = replay(actor.userId(), "REVIEW:" + sessionId, body);
        if (replay != null) return replay.value();
        ExamSessionRecord session = requireSession(sessionId);
        if (!Set.of("PENDING_MANUAL_REVIEW", "SUPPLEMENT_SUBMITTED").contains(session.status)) {
            throw new ExamException(409, 43913, "not reviewable");
        }
        String result = validateEnum(body, "result", Set.of("PASSED", "FAILED"));
        String publicComment = validateRequiredString(body, "publicComment", 1, 1000);
        List<Map<String, Object>> scores = objectList(body, "manualScores");
        int manual = validateManualScores(session, scores);
        failBeforeWrite(request);
        String before = session.status;
        session.manualScore = manual;
        session.totalScore = session.objectiveScore + manual;
        boolean passed = "PASSED".equals(result) && session.totalScore >= session.passScore;
        session.status = passed ? "MANUAL_PASSED" : "MANUAL_FAILED";
        session.result = passed ? "PASSED" : "FAILED";
        session.finalPassed = passed;
        session.passedAt = passed ? nowIso() : null;
        session.reviewedAt = nowIso();
        session.notificationStatus = notificationStatus(request);
        session.manualReview = mapOf("reviewId", "review-" + (++idSeq), "reviewerUserId", actor.userId(), "reviewerDisplayNameSnapshot", actor.displayName(), "manualScores", scores, "publicComment", publicComment, "internalNote", string(body.get("internalNote")), "result", result, "reviewedAt", nowIso());
        audit(actor, "EXAM_SESSION", session.sessionId, passed ? "EXAM_MANUAL_PASSED" : "EXAM_MANUAL_FAILED", "MEDIUM", before, session.status, string(body.get("reason")));
        Map<String, Object> view = sessionView(session, true);
        remember(actor.userId(), "REVIEW:" + sessionId, body, view);
        persistence.persistReviewWrite(request, actor.userId(), actorRole(actor), "exam.manual-review", passed ? "EXAM_MANUAL_PASSED" : "EXAM_MANUAL_FAILED", before, session.status, string(body.get("reason")), idempotencyKey(body), canonical(body), sessionPersistenceView(session), view, 200);
        return view;
    }

    synchronized Map<String, Object> resultCorrection(ExamUser actor, String sessionId, Map<String, Object> body, HttpServletRequest request) {
        validateReason(body);
        validateIdempotencyKey(body);
        IdempotencyRecord replay = replay(actor.userId(), "CORRECTION:" + sessionId, body);
        if (replay != null) return replay.value();
        ExamSessionRecord session = requireSession(sessionId);
        if (!Set.of("AUTO_PASSED", "AUTO_FAILED", "MANUAL_PASSED", "MANUAL_FAILED").contains(session.status)) {
            throw new ExamException(409, 43913, "result not correctable");
        }
        if (whitelistHandoffGenerated.contains(sessionId)) throw new ExamException(409, 43925, "handoff already generated");
        String result = validateEnum(body, "result", Set.of("PASSED", "FAILED"));
        String publicComment = validateRequiredString(body, "publicComment", 1, 1000);
        List<Map<String, Object>> scores = body.get("manualScores") instanceof List<?> ? objectList(body, "manualScores") : List.of();
        int manual = scores.isEmpty() ? (session.manualScore == null ? 0 : session.manualScore) : validateManualScores(session, scores);
        int total = session.objectiveScore + manual;
        boolean passed = "PASSED".equals(result);
        if (passed && total < session.passScore) throw new ExamException(409, 43913, "corrected score below pass line");
        failBeforeWrite(request);
        String beforeStatus = session.status;
        String beforeResult = session.result;
        session.manualScore = session.manualRequired ? manual : null;
        session.totalScore = total;
        session.finalPassed = passed;
        session.status = passed ? (session.manualRequired ? "MANUAL_PASSED" : "AUTO_PASSED") : (session.manualRequired ? "MANUAL_FAILED" : "AUTO_FAILED");
        session.result = passed ? "PASSED" : "FAILED";
        session.passedAt = passed ? nowIso() : null;
        session.reviewedAt = nowIso();
        session.updatedAt = nowIso();
        session.notificationStatus = notificationStatus(request);
        session.manualReview = mapOf("reviewId", "review-" + (++idSeq), "reviewerUserId", actor.userId(), "reviewerDisplayNameSnapshot", actor.displayName(), "manualScores", scores, "publicComment", publicComment, "internalNote", string(body.get("internalNote")), "result", result, "reviewedAt", nowIso(), "correction", true, "correctedFromStatus", beforeStatus, "correctedFromResult", beforeResult);
        audit(actor, "EXAM_SESSION", session.sessionId, "EXAM_RESULT_CORRECTED", "MEDIUM", beforeStatus, session.status, string(body.get("reason")));
        Map<String, Object> view = sessionView(session, true);
        remember(actor.userId(), "CORRECTION:" + sessionId, body, view);
        persistence.persistReviewWrite(request, actor.userId(), actorRole(actor), "exam.result-correction", "EXAM_RESULT_CORRECTED", beforeStatus, session.status, string(body.get("reason")), idempotencyKey(body), canonical(body), sessionPersistenceView(session), view, 200);
        return view;
    }

    synchronized Map<String, Object> requestSupplement(ExamUser actor, String sessionId, Map<String, Object> body, HttpServletRequest request) {
        validateReason(body);
        validateIdempotencyKey(body);
        IdempotencyRecord replay = replay(actor.userId(), "REQ_SUPP:" + sessionId, body);
        if (replay != null) return replay.value();
        ExamSessionRecord session = requireSession(sessionId);
        if (!Set.of("PENDING_MANUAL_REVIEW", "SUPPLEMENT_SUBMITTED").contains(session.status)) throw new ExamException(409, 43913, "not supplementable");
        List<String> questionIds = stringList(body, "questionIds");
        if (questionIds.isEmpty()) throw new ExamException(400, 40001, "questionIds required");
        for (String id : questionIds) {
            ExamQuestionRecord question = questionInSession(session, id);
            if (!"SHORT_TEXT".equals(question.type)) throw new ExamException(409, 43916, "only short text can supplement");
        }
        validateRequiredString(body, "publicComment", 1, 1000);
        String dueAt = validateRequiredString(body, "supplementDueAt", 1, 80);
        try {
            // 2026-12-03：上限原来写死 "2026-06-06T12:00:00Z"，而校验同时要求 dueAt 晚于当前时间 ——
            // 过了 6 月 6 日就再也填不出合法的截止时间，补交功能整体不可用。
            // 正确口径是窗口长度：必须晚于现在、且不超过 30 天，与具体日期无关。
            Instant now = Instant.parse(nowIso());
            Instant due = Instant.parse(dueAt);
            if (!due.isAfter(now) || due.isAfter(now.plusSeconds(30L * 24 * 60 * 60))) {
                throw new ExamException(400, 40001, "invalid supplement due");
            }
        } catch (DateTimeParseException ex) {
            throw new ExamException(400, 40001, "invalid supplement due");
        }
        failBeforeWrite(request);
        String before = session.status;
        session.status = "NEEDS_SUPPLEMENT";
        session.result = "NEEDS_SUPPLEMENT";
        session.supplementQuestionIds = questionIds;
        session.supplementRequest = mapOf("questionIds", questionIds, "publicComment", string(body.get("publicComment")), "supplementDueAt", dueAt, "internalNote", string(body.get("internalNote")), "requestedAt", nowIso());
        session.notificationStatus = notificationStatus(request);
        session.updatedAt = nowIso();
        audit(actor, "EXAM_SESSION", session.sessionId, "EXAM_SUPPLEMENT_REQUESTED", "MEDIUM", before, session.status, string(body.get("reason")));
        Map<String, Object> view = sessionView(session, true);
        remember(actor.userId(), "REQ_SUPP:" + sessionId, body, view);
        persistence.persistSessionWrite(request, actor.userId(), actorRole(actor), "exam.request-supplement", "EXAM_SUPPLEMENT_REQUESTED", "MEDIUM", before, session.status, string(body.get("reason")), idempotencyKey(body), canonical(body), sessionPersistenceView(session), view, 200);
        return view;
    }

    synchronized Map<String, Object> cancel(ExamUser actor, String sessionId, Map<String, Object> body, HttpServletRequest request) {
        validateReason(body);
        validateIdempotencyKey(body);
        IdempotencyRecord replay = replay(actor.userId(), "CANCEL:" + sessionId, body);
        if (replay != null) return replay.value();
        ExamSessionRecord session = requireSession(sessionId);
        if (!Set.of("IN_PROGRESS", "PENDING_MANUAL_REVIEW", "NEEDS_SUPPLEMENT", "SUPPLEMENT_SUBMITTED").contains(session.status)) {
            throw new ExamException(409, 43913, "not cancellable");
        }
        failBeforeWrite(request);
        String before = session.status;
        session.status = "CANCELLED";
        session.result = "CANCELLED";
        session.cancelledAt = nowIso();
        session.updatedAt = nowIso();
        session.notificationStatus = notificationStatus(request);
        audit(actor, "EXAM_SESSION", session.sessionId, "EXAM_CANCELLED", "MEDIUM", before, session.status, string(body.get("reason")));
        Map<String, Object> view = sessionView(session, true);
        remember(actor.userId(), "CANCEL:" + sessionId, body, view);
        persistence.persistSessionWrite(request, actor.userId(), actorRole(actor), "exam.cancel", "EXAM_CANCELLED", "MEDIUM", before, session.status, string(body.get("reason")), idempotencyKey(body), canonical(body), sessionPersistenceView(session), view, 200);
        return view;
    }

    synchronized Map<String, Object> whitelistHandoff(ExamUser actor, String sessionId, HttpServletRequest request) {
        ExamSessionRecord session = requireSession(sessionId);
        if (!Set.of("AUTO_PASSED", "MANUAL_PASSED").contains(session.status)) throw new ExamException(409, 43924, "not passed");
        whitelistHandoffSnapshotsTotal++;
        whitelistHandoffGenerated.add(sessionId);
        Map<String, Object> snapshot = mapOf("sessionId", session.sessionId, "applicationId", session.applicationId, "handoffVersion", 1, "onboardingHandoffVersion", session.onboardingHandoffVersion, "userId", session.userId, "minecraftBindingSnapshot", session.minecraftBinding, "reviewDirection", session.reviewDirection, "serverType", session.serverType, "attemptType", session.attemptType, "result", "PASSED", "scoreSummary", scoreSummary(session), "passedAt", session.passedAt == null ? nowIso() : session.passedAt, "reviewerSnapshot", reviewerSnapshot(session), "generatedAt", nowIso());
        persistence.persistHandoff(request, actor.userId(), snapshot);
        return snapshot;
    }

    synchronized Map<String, Object> questions(ExamUser actor, Map<String, String> query, HttpServletRequest request) {
        int page = page(query);
        int pageSize = pageSize(query);
        String type = enumQuery(query, "type", TYPES);
        String direction = enumQuery(query, "reviewDirection", DIRECTIONS);
        String difficulty = enumQuery(query, "difficulty", DIFFICULTIES);
        String status = enumQuery(query, "status", Set.of("DRAFT", "ACTIVE", "ARCHIVED"));
        String tag = query.get("tag");
        String keyword = lower(query.get("keyword"));
        String sort = sort(query, Set.of("updatedAt_desc", "createdAt_desc", "score_desc", "type_asc"), "updatedAt_desc");
        List<Map<String, Object>> rows = questions.values().stream()
                .filter(question -> type == null || type.equals(question.type))
                .filter(question -> direction == null || direction.equals(question.reviewDirection))
                .filter(question -> difficulty == null || difficulty.equals(question.difficulty))
                .filter(question -> status == null || status.equals(question.status))
                .filter(question -> tag == null || question.tags.contains(tag))
                .filter(question -> keyword == null || question.stem.toLowerCase().contains(keyword) || question.tags.stream().anyMatch(t -> t.toLowerCase().contains(keyword)))
                .map(question -> questionView(question, true))
                .sorted(questionComparator(sort))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    synchronized Map<String, Object> questionVersions(ExamUser actor, String questionId, Map<String, String> query, HttpServletRequest request) {
        if (!questions.containsKey(questionId)) throw new ExamException(404, 43902, "question not found");
        int page = page(query);
        int pageSize = pageSize(query);
        String sort = sort(query, Set.of("version_desc", "version_asc"), "version_desc");
        List<Map<String, Object>> rows = questionVersions.getOrDefault(questionId, List.of()).stream()
                .sorted((left, right) -> "version_asc".equals(sort) ? Integer.compare(left.version, right.version) : Integer.compare(right.version, left.version))
                .map(question -> questionView(question, true))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    synchronized Map<String, Object> createQuestion(ExamUser actor, Map<String, Object> body, HttpServletRequest request) {
        validateReason(body);
        validateIdempotencyKey(body);
        IdempotencyRecord replay = replay(actor.userId(), "CREATE_QUESTION", body);
        if (replay != null) return replay.value();
        ExamQuestionRecord question = parseQuestion("q-" + (++idSeq), body, "DRAFT", 1);
        failBeforeWrite(request);
        addQuestion(question);
        audit(actor, "EXAM_QUESTION", question.questionId, "EXAM_QUESTION_CREATED", "MEDIUM", null, question.status, string(body.get("reason")));
        Map<String, Object> view = questionView(question, true);
        remember(actor.userId(), "CREATE_QUESTION", body, view);
        persistence.persistQuestionWrite(request, actor.userId(), actorRole(actor), "exam.create-question", "EXAM_QUESTION_CREATED", null, question.status, string(body.get("reason")), idempotencyKey(body), canonical(body), view, view, 201);
        return view;
    }

    synchronized Map<String, Object> updateQuestion(ExamUser actor, String questionId, Map<String, Object> body, HttpServletRequest request) {
        validateReason(body);
        validateIdempotencyKey(body);
        IdempotencyRecord replay = replay(actor.userId(), "UPDATE_QUESTION:" + questionId, body);
        if (replay != null) return replay.value();
        ExamQuestionRecord old = requireQuestion(questionId);
        if ("ARCHIVED".equals(old.status)) throw new ExamException(409, 43913, "question archived");
        failBeforeWrite(request);
        ExamQuestionRecord updated = copyQuestion(old);
        if (body.containsKey("stem")) updated.stem = validateRequiredString(body, "stem", 1, 2000);
        if (body.containsKey("score")) updated.score = intValue(body.get("score"), 1, 100, 40001);
        // 状态流转：DRAFT -> ACTIVE。少了这一段，接口创建的题永远停在 DRAFT，
        // 试卷选题只认 ACTIVE，于是「新建题目」这个功能在真实使用里是死的（只有种子数据能考）。
        if (body.containsKey("status")) {
            String next = validateEnum(body, "status", QUESTION_STATUSES);
            // 出题审核闸：协助者只能把题留在草稿态，能不能进试卷池由管理员决定。
            if (actor.roles().contains("HELPER") && !"DRAFT".equals(next)) {
                throw new ExamException(403, 42001, "role denied");
            }
            updated.status = next;
        }
        updated.version = old.version + 1;
        updated.updatedAt = nowIso();
        questions.put(questionId, updated);
        rememberQuestionVersion(updated);
        audit(actor, "EXAM_QUESTION", questionId, "EXAM_QUESTION_UPDATED", "MEDIUM", old.status, updated.status, string(body.get("reason")));
        Map<String, Object> view = questionView(updated, true);
        remember(actor.userId(), "UPDATE_QUESTION:" + questionId, body, view);
        persistence.persistQuestionWrite(request, actor.userId(), actorRole(actor), "exam.update-question", "EXAM_QUESTION_UPDATED", old.status, updated.status, string(body.get("reason")), idempotencyKey(body), canonical(body), view, view, 200);
        return view;
    }

    synchronized Map<String, Object> archiveQuestion(ExamUser actor, String questionId, Map<String, Object> body, HttpServletRequest request) {
        validateReason(body);
        validateIdempotencyKey(body);
        ExamQuestionRecord question = requireQuestion(questionId);
        IdempotencyRecord replay = replay(actor.userId(), "ARCHIVE_QUESTION:" + questionId, body);
        if (replay != null) return replay.value();
        failBeforeWrite(request);
        String before = question.status;
        question.status = "ARCHIVED";
        question.archivedAt = nowIso();
        question.updatedAt = nowIso();
        audit(actor, "EXAM_QUESTION", questionId, "EXAM_QUESTION_ARCHIVED", "MEDIUM", before, question.status, string(body.get("reason")));
        Map<String, Object> view = questionView(question, true);
        remember(actor.userId(), "ARCHIVE_QUESTION:" + questionId, body, view);
        persistence.persistQuestionWrite(request, actor.userId(), actorRole(actor), "exam.archive-question", "EXAM_QUESTION_ARCHIVED", before, question.status, string(body.get("reason")), idempotencyKey(body), canonical(body), view, view, 200);
        return view;
    }

    synchronized Map<String, Object> templates(ExamUser actor, Map<String, String> query, HttpServletRequest request) {
        int page = page(query);
        int pageSize = pageSize(query);
        String direction = enumQuery(query, "reviewDirection", DIRECTIONS);
        String difficulty = enumQuery(query, "difficulty", DIFFICULTIES);
        String status = enumQuery(query, "status", Set.of("DRAFT", "PUBLISHED", "ARCHIVED"));
        String sort = sort(query, Set.of("updatedAt_desc", "publishedAt_desc", "name_asc"), "updatedAt_desc");
        List<Map<String, Object>> rows = templates.values().stream()
                .filter(template -> direction == null || direction.equals(template.reviewDirection))
                .filter(template -> difficulty == null || difficulty.equals(template.difficulty))
                .filter(template -> status == null || status.equals(template.status))
                .map(this::templateView)
                .sorted(templateComparator(sort))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    synchronized Map<String, Object> createTemplate(ExamUser actor, Map<String, Object> body, HttpServletRequest request) {
        validateReason(body);
        validateIdempotencyKey(body);
        IdempotencyRecord replay = replay(actor.userId(), "CREATE_TEMPLATE", body);
        if (replay != null) return replay.value();
        PaperTemplateRecord template = parseTemplate("tpl-" + (++idSeq), body, "DRAFT", 1);
        failBeforeWrite(request);
        templates.put(template.templateId, template);
        audit(actor, "EXAM_TEMPLATE", template.templateId, "EXAM_TEMPLATE_CREATED", "MEDIUM", null, template.status, string(body.get("reason")));
        Map<String, Object> view = templateView(template);
        remember(actor.userId(), "CREATE_TEMPLATE", body, view);
        persistence.persistTemplateWrite(request, actor.userId(), actorRole(actor), "exam.create-template", "EXAM_TEMPLATE_CREATED", null, template.status, string(body.get("reason")), idempotencyKey(body), canonical(body), view, view, 201);
        return view;
    }

    synchronized Map<String, Object> updateTemplate(ExamUser actor, String templateId, Map<String, Object> body, HttpServletRequest request) {
        validateReason(body);
        validateIdempotencyKey(body);
        PaperTemplateRecord template = requireTemplate(templateId);
        IdempotencyRecord replay = replay(actor.userId(), "UPDATE_TEMPLATE:" + templateId, body);
        if (replay != null) return replay.value();
        if ("ARCHIVED".equals(template.status)) throw new ExamException(409, 43922, "template archived");
        failBeforeWrite(request);
        if (body.containsKey("name")) template.name = validateRequiredString(body, "name", 1, 80);
        // 此前这里**只认 name**，body 里其它字段全被静默丢掉：PATCH 返回 200、
        // 版本号还 +1，但 questionRules / passScore 一个都没变（2026-12-14 建方向卷时
        // 连改三次规则，预览数字一动不动，就是这么来的）。管理端能改的字段必须真改。
        if (body.containsKey("questionRules")) {
            List<Map<String, Object>> submitted = objectList(body, "questionRules");
            if (submitted.isEmpty()) throw new ExamException(400, 40001, "question rules required");
            int total = 0;
            for (Map<String, Object> rule : submitted) {
                validateEnum(rule, "type", TYPES);
                total += intValue(rule.get("count"), 1, 100, 40001) * intValue(rule.get("scoreEach"), 1, 100, 40001);
            }
            int nextPass = body.containsKey("passScore") ? intValue(body.get("passScore"), 1, 10000, 40001) : template.passScore;
            int nextObjective = body.containsKey("objectivePassScore") ? intValue(body.get("objectivePassScore"), 0, 10000, 40001) : template.objectivePassScore;
            if (nextPass > total || nextObjective > total) throw new ExamException(400, 40001, "score threshold invalid");
            template.questionRules = copyList(submitted);
        }
        if (body.containsKey("timeLimitMinutes")) template.timeLimitMinutes = intValue(body.get("timeLimitMinutes"), 15, 180, 40001);
        if (body.containsKey("passScore")) template.passScore = intValue(body.get("passScore"), 1, 10000, 40001);
        if (body.containsKey("objectivePassScore")) template.objectivePassScore = intValue(body.get("objectivePassScore"), 0, 10000, 40001);
        if (body.containsKey("retakeCooldownHours")) template.retakeCooldownHours = intValue(body.get("retakeCooldownHours"), 0, 720, 40001);
        if (body.containsKey("difficulty")) template.difficulty = validateEnum(body, "difficulty", DIFFICULTIES);
        if (body.containsKey("serverType")) {
            String serverType = string(body.get("serverType"));
            template.serverType = (serverType == null || serverType.isBlank())
                    ? null
                    : validateEnum(body, "serverType", SERVER_TYPES);
        }
        if (body.containsKey("reviewDirection")) template.reviewDirection = validateEnum(body, "reviewDirection", DIRECTIONS);
        if ("PUBLISHED".equals(template.status)) {
            template.version++;
            template.status = "DRAFT";
            template.publishedAt = null;
        }
        template.updatedAt = nowIso();
        audit(actor, "EXAM_TEMPLATE", templateId, "EXAM_TEMPLATE_UPDATED", "MEDIUM", null, template.status, string(body.get("reason")));
        Map<String, Object> view = templateView(template);
        remember(actor.userId(), "UPDATE_TEMPLATE:" + templateId, body, view);
        persistence.persistTemplateWrite(request, actor.userId(), actorRole(actor), "exam.update-template", "EXAM_TEMPLATE_UPDATED", null, template.status, string(body.get("reason")), idempotencyKey(body), canonical(body), view, view, 200);
        return view;
    }

    synchronized Map<String, Object> publishPreview(ExamUser actor, String templateId, HttpServletRequest request) {
        PaperTemplateRecord template = requireTemplate(templateId);
        if ("ARCHIVED".equals(template.status)) throw new ExamException(409, 43922, "template archived");
        return publishPreviewView(template, request);
    }

    synchronized Map<String, Object> publishTemplate(ExamUser actor, String templateId, Map<String, Object> body, HttpServletRequest request) {
        validateReason(body);
        validateIdempotencyKey(body);
        PaperTemplateRecord template = requireTemplate(templateId);
        IdempotencyRecord replay = replay(actor.userId(), "PUBLISH_TEMPLATE:" + templateId, body);
        if (replay != null) return replay.value();
        if ("ARCHIVED".equals(template.status)) throw new ExamException(409, 43922, "template archived");
        if ("CONTENT:UNAVAILABLE".equals(testHeader(request, "X-Test-Dependency-Mode"))) throw new ExamException(502, 46930, "content unavailable");
        // 这里只判「池子够不够」，不落卷，用固定 seed 即可。
        if (selectQuestions(template, "validate").isEmpty()) throw new ExamException(409, 43915, "question bank not enough");
        failBeforeWrite(request);
        String before = template.status;
        template.status = "PUBLISHED";
        template.publishedAt = nowIso();
        template.updatedAt = nowIso();
        audit(actor, "EXAM_TEMPLATE", templateId, "EXAM_TEMPLATE_PUBLISHED", "MEDIUM", before, template.status, string(body.get("reason")));
        Map<String, Object> view = templateView(template);
        remember(actor.userId(), "PUBLISH_TEMPLATE:" + templateId, body, view);
        persistence.persistTemplateWrite(request, actor.userId(), actorRole(actor), "exam.publish-template", "EXAM_TEMPLATE_PUBLISHED", before, template.status, string(body.get("reason")), idempotencyKey(body), canonical(body), view, view, 200);
        return view;
    }

    synchronized Map<String, Object> archiveTemplate(ExamUser actor, String templateId, Map<String, Object> body, HttpServletRequest request) {
        validateReason(body);
        validateIdempotencyKey(body);
        PaperTemplateRecord template = requireTemplate(templateId);
        IdempotencyRecord replay = replay(actor.userId(), "ARCHIVE_TEMPLATE:" + templateId, body);
        if (replay != null) return replay.value();
        failBeforeWrite(request);
        String before = template.status;
        template.status = "ARCHIVED";
        template.updatedAt = nowIso();
        audit(actor, "EXAM_TEMPLATE", templateId, "EXAM_TEMPLATE_ARCHIVED", "MEDIUM", before, template.status, string(body.get("reason")));
        Map<String, Object> view = templateView(template);
        remember(actor.userId(), "ARCHIVE_TEMPLATE:" + templateId, body, view);
        persistence.persistTemplateWrite(request, actor.userId(), actorRole(actor), "exam.archive-template", "EXAM_TEMPLATE_ARCHIVED", before, template.status, string(body.get("reason")), idempotencyKey(body), canonical(body), view, view, 200);
        return view;
    }

    synchronized Map<String, Object> auditLogs(Map<String, String> query, HttpServletRequest request) {
        int page = page(query);
        int pageSize = pageSize(query);
        validateTimeRange(query);
        String result = enumQuery(query, "result", Set.of("SUCCESS", "FAILED"));
        String action = query.get("action");
        String actorUserId = query.get("actorUserId");
        String sessionId = query.get("sessionId");
        String sort = sort(query, Set.of("createdAt_desc", "createdAt_asc"), "createdAt_desc");
        List<Map<String, Object>> rows = audits.stream()
                .filter(row -> result == null || result.equals(row.get("result")))
                .filter(row -> action == null || action.equals(row.get("action")))
                .filter(row -> actorUserId == null || actorUserId.equals(row.get("actorUserId")))
                .filter(row -> sessionId == null || sessionId.equals(row.get("targetId")))
                .sorted((a, b) -> "createdAt_asc".equals(sort) ? Objects.toString(a.get("createdAt")).compareTo(Objects.toString(b.get("createdAt"))) : Objects.toString(b.get("createdAt")).compareTo(Objects.toString(a.get("createdAt"))))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    /**
     * 跨模块交接查询：按 sessionId 给出下游（whitelist）判断所需的全部信息。
     *
     * <p>此前下游靠 {@code switch (sessionId)} 硬编码测试字符串，真实考生的 sessionId
     * 一律命中不了；这个方法是那条断链的正解。
     *
     * <p>返回 null 的几种情况要区分清楚：会话不存在（真错）、还没考完（调用时机错）、
     * 结果尚未定（还在人工复核）。这里统一返回 null，由调用方按自己的错误码语义表达。
     */
    @Override
    public cn.beiming.core.ExamHandoffResolver.HandoffSnapshot resolve(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return null;
        }
        ExamSessionRecord session = sessions.get(sessionId);
        if (session == null) {
            return null;
        }
        // 只有已经结束且结论明确的会话才可交接。IN_PROGRESS / PENDING_MANUAL_REVIEW
        // 等状态都不算，避免下游在考试还没判完时就把人放进来。
        if (!Set.of("AUTO_PASSED", "AUTO_FAILED", "MANUAL_PASSED", "MANUAL_FAILED").contains(session.status)) {
            return null;
        }
        if (session.result == null || session.result.isBlank()) {
            return null;
        }
        return new cn.beiming.core.ExamHandoffResolver.HandoffSnapshot(
                session.sessionId,
                session.applicationId,
                session.userId,
                session.displayName,
                session.reviewDirection,
                session.attemptType,
                session.result,
                scoreSummary(session),
                session.minecraftBinding,
                session.onboardingHandoffVersion,
                session.passedAt == null ? null : java.time.Instant.parse(session.passedAt));
    }

    synchronized Map<String, Object> opsSummary(HttpServletRequest request) {
        if (storeShouldFail(request)) throw new ExamException(500, 51900, "exam internal error");
        long pending = sessions.values().stream().filter(s -> Set.of("PENDING_MANUAL_REVIEW", "SUPPLEMENT_SUBMITTED").contains(s.status)).count();
        long passed = sessions.values().stream().filter(s -> "PASSED".equals(s.result)).count();
        long failed = sessions.values().stream().filter(s -> "FAILED".equals(s.result)).count();
        long published = templates.values().stream().filter(t -> "PUBLISHED".equals(t.status)).count();
        Map<String, Object> counts = persistence.counts();
        String storageMode = Objects.toString(counts.getOrDefault("storageMode", "IN_MEMORY"));
        return mapOf("service", "exam", "port", 8131, "legacyPort", 8109, "storageMode", storageMode, "authMode", "TEST_STUB", "onboardingMode", "TEST_STUB", "profileMode", "TEST_STUB", "contentMode", "TEST_STUB", "notificationMode", "TEST_STUB", "testControlsEnabled", testControls.enabled(), "sessionsTotal", counts.getOrDefault("sessionsTotal", sessions.size()), "pendingManualReviewTotal", (int) pending, "passedTotal", (int) passed, "failedTotal", (int) failed, "questionsTotal", counts.getOrDefault("questionsTotal", questions.size()), "publishedTemplatesTotal", counts.getOrDefault("publishedTemplatesTotal", (int) published), "whitelistHandoffSnapshotsTotal", counts.getOrDefault("whitelistHandoffSnapshotsTotal", whitelistHandoffSnapshotsTotal), "auditsTotal", counts.getOrDefault("auditsTotal", audits.size()), "idempotencyRecordsTotal", counts.getOrDefault("idempotencyRecordsTotal", idempotency.size()), "lastAuditAt", audits.isEmpty() ? null : audits.getLast().get("createdAt"), "productionGaps", "POSTGRESQL_PRIMARY".equals(storageMode) ? List.of("P0_AUTH_STUB", "P0_ONBOARDING_STUB", "P0_PROFILE_STUB", "P0_CONTENT_STUB", "P0_NOTIFICATION_STUB", "WHITELIST_NOT_IMPLEMENTED") : List.of("P0_IN_MEMORY_STORAGE", "P0_AUTH_STUB", "P0_ONBOARDING_STUB", "P0_PROFILE_STUB", "P0_CONTENT_STUB", "P0_NOTIFICATION_STUB", "WHITELIST_NOT_IMPLEMENTED"));
    }

    private Handoff handoff(ExamUser user, String applicationId, HttpServletRequest request) {
        if (applicationId.contains("blocked")) throw new ExamException(409, 43910, "onboarding handoff blocked");
        if ("ONBOARDING:UNAVAILABLE".equals(testHeader(request, "X-Test-Dependency-Mode"))) throw new ExamException(502, 46910, "onboarding unavailable");
        if (!applicationId.startsWith("app-")) throw new ExamException(409, 43910, "onboarding not ready");
        // 真实方向优先：从 onboarding 读考生实际选的方向。此前只有 switch(applicationId)
        // 的字面值判断，真实申请 ID（app-2001）全落到 default=REDSTONE，选了 GENERAL 的用户
        // 也拿到红石卷（含问答题，不人工阅卷永远过不了）。字面值兜底留给未装配 resolver 的测试。
        String direction = onboardingDirectionResolver == null
                ? null
                : onboardingDirectionResolver.resolveReviewDirection(applicationId);
        if (direction == null || direction.isBlank()) {
            direction = switch (applicationId) {
                case "app-general" -> "GENERAL";
                default -> "REDSTONE";
            };
        }
        String serverType = onboardingDirectionResolver == null
                ? null
                : onboardingDirectionResolver.resolveServerType(applicationId);
        return new Handoff(applicationId, user.userId(), direction, serverType);
    }

    private boolean requiresContent(ExamUser user, PaperTemplateRecord template, HttpServletRequest request) {
        return (testControls.enabled() && "CONTENT_UNAVAILABLE".equals(user.profileStatus())) || "CONTENT:UNAVAILABLE".equals(testHeader(request, "X-Test-Dependency-Mode"));
    }

    /**
     * 挑最新已发布模板。
     *
     * <p>服型优先精确匹配：生电考生电的卷、整合包考整合包的卷。
     * 找不到该服型的专属模板时退回「两服通用」（{@code serverType == null}），
     * 这样上线初期只有一套通用题也能正常考，不会因为缺模板把所有人卡在 43914。
     */
    private PaperTemplateRecord latestTemplate(String direction, String difficulty, String serverType) {
        String wanted = serverType == null ? null : serverType.trim().toUpperCase(java.util.Locale.ROOT);
        PaperTemplateRecord exact = latestTemplateWhere(direction, difficulty, t -> wanted != null && wanted.equals(t.serverType));
        if (exact != null) return exact;
        PaperTemplateRecord shared = latestTemplateWhere(direction, difficulty, t -> t.serverType == null);
        if (shared != null) return shared;
        // 2026-12-15：游客（GUEST）要考见习方向卷，但库里现有的 TRAINEE 模板只标了 SURVIVAL。
        // 没有 GUEST/通用模板时回退到「同方向同难度」的任意服型模板 —— 否则游客建见习卷
        // 一律 409/43914 no published template，整条游客准入链在发卷这一步断掉。
        // 只在精确匹配与两服通用都落空、且确实带了服型时才走这里，
        // 不影响未声明服型的老客户端（仍然拿不到模板报 43914）。
        return wanted == null ? null : latestTemplateWhere(direction, difficulty, t -> true);
    }

    private PaperTemplateRecord latestTemplateWhere(String direction, String difficulty,
                                                    java.util.function.Predicate<PaperTemplateRecord> extra) {
        return templates.values().stream()
                .filter(template -> "PUBLISHED".equals(template.status))
                .filter(template -> direction.equals(template.reviewDirection))
                .filter(template -> difficulty.equals(template.difficulty))
                .filter(extra)
                .max(Comparator.comparing(template -> template.publishedAt == null ? "" : template.publishedAt))
                .orElse(null);
    }

    /**
     * 抽题。**同一个 seed 必须出同一套卷**（重放、审计、幂等缓存都依赖这一点），
     * 所以洗牌用的是「seed 的 hashCode」而不是 ThreadLocalRandom。
     *
     * 2026-12-08 之前这里只有 `sorted(questionId).limit(count)`：池子刚好等于配额时
     * 每次都是一模一样的题、一模一样的顺序（组合数 C(n,n)=1）。现在先洗再截。
     */
    private List<ExamQuestionRecord> selectQuestions(PaperTemplateRecord template, String shuffleSeed) {
        List<ExamQuestionRecord> selected = new ArrayList<>();
        // 已抽到的题号：多条规则的 tag 池会重叠（例如「成员公约」是「成员公约+成员守则」的子集），
        // 不去重的话同一道题会在卷面上出现两次，考生会看到重复题、卷面分还照算。
        java.util.Set<String> taken = new java.util.HashSet<>();
        for (Map<String, Object> rule : template.questionRules) {
            String type = string(rule.get("type"));
            int count = intValue(rule.get("count"), 1, 100, 40001);
            @SuppressWarnings("unchecked")
            List<String> tags = rule.get("tags") instanceof List<?> list ? list.stream().map(Object::toString).toList() : List.of();
            List<ExamQuestionRecord> matches = new ArrayList<>(matchingQuestions(template, type, tags)
                    .filter(q -> !taken.contains(q.questionId))
                    .toList());
            // 洗牌种子要带上规则下标：同 type 的两条规则用同一个种子会洗出一模一样的顺序，
            // 前一条取完剩下的顺序也相同，等于没随机。
            if (matches.size() > count) {
                Collections.shuffle(matches, new java.util.Random((shuffleSeed + "|" + type + "|" + selected.size()).hashCode()));
            }
            if (matches.size() < count) return List.of();
            List<ExamQuestionRecord> picked = matches.subList(0, count);
            for (ExamQuestionRecord q : picked) taken.add(q.questionId);
            selected.addAll(picked);
        }
        return selected;
    }

    private java.util.stream.Stream<ExamQuestionRecord> matchingQuestions(PaperTemplateRecord template, String type, List<String> tags) {
        return questions.values().stream()
                .filter(q -> "ACTIVE".equals(q.status))
                .filter(q -> template.reviewDirection.equals(q.reviewDirection))
                .filter(q -> template.difficulty.equals(q.difficulty))
                // 服型：题目标了服型就必须一致；题目没标（serverType==null）＝两服通用，都收
                .filter(q -> q.serverType == null || q.serverType.equals(template.serverType))
                .filter(q -> type.equals(q.type))
                .filter(q -> tags.isEmpty() || q.tags.stream().anyMatch(tags::contains))
                .sorted(Comparator.comparing(q -> q.questionId));
    }

    private void validateAnswers(ExamSessionRecord session, List<Map<String, Object>> answers, boolean requireAll, boolean supplementOnly) {
        Set<String> seen = new LinkedHashSet<>();
        for (Map<String, Object> answer : answers) {
            String questionId = validateRequiredString(answer, "questionId", 1, 120);
            if (!seen.add(questionId)) throw new ExamException(409, 43916, "duplicated answer");
            ExamQuestionRecord question = questionInSession(session, questionId);
            if (supplementOnly && !session.supplementQuestionIds.contains(questionId)) throw new ExamException(409, 43916, "question not requested");
            if (supplementOnly && !"SHORT_TEXT".equals(question.type)) throw new ExamException(409, 43916, "cannot supplement objective");
            if ("SHORT_TEXT".equals(question.type)) {
                String text = string(answer.get("textAnswer"));
                if (requireAll && (text == null || text.isBlank())) throw new ExamException(409, 43916, "text answer missing");
                if (text != null && text.length() > 2000) throw new ExamException(400, 40001, "text answer too long");
            } else {
                List<String> selected = stringList(answer, "selectedOptionIds");
                if (selected.isEmpty()) throw new ExamException(409, 43916, "option missing");
                if (("SINGLE_CHOICE".equals(question.type) || "TRUE_FALSE".equals(question.type)) && selected.size() != 1) throw new ExamException(409, 43916, "single answer expected");
                for (String option : selected) {
                    if (question.options.stream().noneMatch(o -> option.equals(o.get("optionId")))) throw new ExamException(409, 43916, "invalid option");
                }
            }
        }
        if (requireAll && !supplementOnly) {
            for (ExamQuestionRecord question : session.questions) {
                if (!seen.contains(question.questionId)) throw new ExamException(409, 43916, "answer missing");
            }
        }
    }

    private void score(ExamSessionRecord session, List<Map<String, Object>> answers) {
        int objective = 0;
        boolean manualRequired = false;
        Map<String, Map<String, Object>> byQuestion = new LinkedHashMap<>();
        for (Map<String, Object> answer : answers) byQuestion.put(string(answer.get("questionId")), answer);
        for (ExamQuestionRecord question : session.questions) {
            Map<String, Object> answer = byQuestion.get(question.questionId);
            if ("SHORT_TEXT".equals(question.type)) {
                manualRequired = true;
                continue;
            }
            List<String> selected = stringList(answer, "selectedOptionIds");
            if (new LinkedHashSet<>(selected).equals(new LinkedHashSet<>(question.correctOptionIds))) {
                objective += question.score;
            }
        }
        session.objectiveScore = objective;
        session.manualRequired = manualRequired;
        session.objectivePassed = objective >= session.objectivePassScore;
        if (!session.objectivePassed) {
            session.status = "AUTO_FAILED";
            session.result = "FAILED";
            session.finalPassed = false;
            session.totalScore = objective;
            return;
        }
        if (manualRequired) {
            session.status = "PENDING_MANUAL_REVIEW";
            session.result = "PENDING";
            session.finalPassed = null;
            session.totalScore = null;
            return;
        }
        session.totalScore = objective;
        boolean passed = objective >= session.passScore;
        session.status = passed ? "AUTO_PASSED" : "AUTO_FAILED";
        session.result = passed ? "PASSED" : "FAILED";
        session.finalPassed = passed;
        session.passedAt = passed ? nowIso() : null;
    }

    private List<Map<String, Object>> mergeSupplement(ExamSessionRecord session, List<Map<String, Object>> supplement) {
        Map<String, Map<String, Object>> merged = new LinkedHashMap<>();
        for (Map<String, Object> answer : session.answers) merged.put(string(answer.get("questionId")), new LinkedHashMap<>(answer));
        for (Map<String, Object> answer : supplement) merged.put(string(answer.get("questionId")), new LinkedHashMap<>(answer));
        return new ArrayList<>(merged.values());
    }

    private int validateManualScores(ExamSessionRecord session, List<Map<String, Object>> scores) {
        if (scores.isEmpty()) throw new ExamException(400, 40001, "manual scores required");
        int total = 0;
        for (Map<String, Object> item : scores) {
            String questionId = validateRequiredString(item, "questionId", 1, 120);
            ExamQuestionRecord question = questionInSession(session, questionId);
            if (!"SHORT_TEXT".equals(question.type)) throw new ExamException(409, 43916, "manual score only for short text");
            int score = intValue(item.get("score"), 0, question.score, 43923);
            total += score;
        }
        return total;
    }

    private ExamSessionRecord requireOwnedSession(ExamUser user, String sessionId) {
        ExamSessionRecord session = requireSession(sessionId);
        if (!user.userId().equals(session.userId)) throw new ExamException(404, 43900, "session not found");
        return session;
    }

    private ExamSessionRecord requireSession(String sessionId) {
        ExamSessionRecord session = sessions.get(sessionId);
        if (session == null) throw new ExamException(404, 43900, "session not found");
        return session;
    }

    /**
     * 限时到点就不许再写答案，也不许交卷。
     *
     * <p>为什么要后端判而不是只靠页面倒计时：前端只负责把数字变红加一句提醒
     * （ExamTakePage 的 urgent 分支），刷新页面、直接调接口都能绕过；而「限时」
     * 是对考生的规则，规则的最后一关必须在服务端。
     *
     * <p>没有 expiresAt 的场次（`timeLimitMinutes<=0`，不限时卷）直接放行 ——
     * 这是有意开的洞，不是漏判。
     */
    private void requireNotExpired(ExamSessionRecord session, String message) {
        if (session.expiresAt == null || session.expiresAt.isBlank()) return;
        java.time.Instant deadline;
        try {
            deadline = java.time.Instant.parse(session.expiresAt);
        } catch (java.time.format.DateTimeParseException ignored) {
            // 时间串坏掉就当作不限时，别因为脏数据把考生整场锁死。
            return;
        }
        if (java.time.Instant.now().isAfter(deadline)) {
            throw new ExamException(409, 43927, "exam session expired: " + message);
        }
    }

    private ExamQuestionRecord requireQuestion(String questionId) {
        ExamQuestionRecord question = questions.get(questionId);
        if (question == null) throw new ExamException(404, 43902, "question not found");
        return question;
    }

    private PaperTemplateRecord requireTemplate(String templateId) {
        PaperTemplateRecord template = templates.get(templateId);
        if (template == null) throw new ExamException(404, 43903, "template not found");
        return template;
    }

    private ExamQuestionRecord questionInSession(ExamSessionRecord session, String questionId) {
        return session.questions.stream().filter(q -> questionId.equals(q.questionId)).findFirst().orElseThrow(() -> new ExamException(409, 43916, "question not in paper"));
    }

    private boolean ended(String status) {
        return Set.of("AUTO_PASSED", "AUTO_FAILED", "MANUAL_PASSED", "MANUAL_FAILED", "EXPIRED", "CANCELLED").contains(status);
    }

    private Map<String, Object> sessionView(ExamSessionRecord session, boolean admin) {
        Map<String, Object> view = mapOf("sessionId", session.sessionId, "applicationId", session.applicationId, "handoffVersion", session.onboardingHandoffVersion, "userId", session.userId, "displayNameSnapshot", session.displayName, "minecraftBindingSnapshot", session.minecraftBinding, "reviewDirection", session.reviewDirection, "origin", session.origin == null ? "IMMEDIATE" : session.origin, "stage", session.stage == null ? "DIRECTION" : session.stage, "attemptType", session.attemptType, "difficulty", session.difficulty, "status", session.status, "result", session.result, "templateId", session.templateId, "templateVersion", session.templateVersion, "paperId", session.paperId, // 服型与撤销块同一口径：能反推卷面构成，只给能操作的 ADMIN/OWNER。键保留、值 null，前端按「没有」处理。
                "serverType", admin ? session.serverType : null, "timeLimitMinutes", session.timeLimitMinutes, "passScore", session.passScore, "objectivePassScore", session.objectivePassScore, "scoreSummary", session.submittedAt == null ? null : scoreSummary(session), "manualReview", manualReviewView(session, admin), "supplementRequest", supplementView(session, admin), "notificationStatus", session.notificationStatus, "degraded", false, "degradeReasons", List.of(), "startedAt", session.startedAt, "lastSavedAt", session.lastSavedAt, "submittedAt", session.submittedAt, "reviewedAt", session.reviewedAt, "expiresAt", session.expiresAt, "passedAt", session.passedAt, "cancelledAt", session.cancelledAt, "retakeAuthorized", session.retakeAuthorized, "qualificationRevocation", admin ? session.qualificationRevocation : null, "createdAt", session.createdAt, "updatedAt", session.updatedAt);
        return view;
    }

    private Map<String, Object> scoreSummary(ExamSessionRecord session) {
        return mapOf("objectiveScore", session.objectiveScore, "manualScore", session.manualScore, "totalScore", session.totalScore, "objectivePassed", session.objectivePassed, "finalPassed", session.finalPassed, "passScore", session.passScore, "objectivePassScore", session.objectivePassScore, "manualRequired", session.manualRequired, "scoredAt", session.submittedAt == null ? nowIso() : session.submittedAt);
    }

    private Map<String, Object> manualReviewView(ExamSessionRecord session, boolean admin) {
        if (session.manualReview == null) return null;
        Map<String, Object> view = new LinkedHashMap<>(session.manualReview);
        if (!admin) view.remove("internalNote");
        return view;
    }

    private Map<String, Object> supplementView(ExamSessionRecord session, boolean admin) {
        if (session.supplementRequest == null) return null;
        Map<String, Object> view = new LinkedHashMap<>(session.supplementRequest);
        if (!admin) view.remove("internalNote");
        return view;
    }

    private Map<String, Object> paperView(ExamSessionRecord session, boolean admin) {
        int objective = session.questions.stream().filter(q -> !"SHORT_TEXT".equals(q.type)).mapToInt(q -> q.score).sum();
        int manual = session.questions.stream().filter(q -> "SHORT_TEXT".equals(q.type)).mapToInt(q -> q.score).sum();
        // reviewDirection 是「考生意向方向」（填报时选的），不等于「这张卷考什么方向」。
        // 通用卷的 reviewDirection 照样是 REDSTONE，直接拿去渲染卷头会把通用卷显示成「红石向」
        // （2026-12-14 真机走查发现：exam-3300 是 15 题通用卷，页面写着「红石向」）。
        // paperDirection 才是卷头的口径：通用卷恒为 GENERAL，方向卷才用意向方向。
        String paperDirection = "GENERAL".equals(session.stage) ? "GENERAL" : session.reviewDirection;
        // 前端作答页的倒计时读 expiresAt（ExamTakePage 的 useCountdown(data?.expiresAt)）；
        // 这里不带它，限时再正确页面也只会显示「不限时」。
        // startedAt 一并给出：前端要用它算「已经过了多久」，不必再单开一次场次查询。
        return mapOf("paperId", session.paperId, "sessionId", session.sessionId, "templateId", session.templateId, "templateVersion", session.templateVersion, "reviewDirection", session.reviewDirection, "paperDirection", paperDirection, "attemptType", session.attemptType, "timeLimitMinutes", session.timeLimitMinutes, "startedAt", session.startedAt, "expiresAt", session.expiresAt, "questions", session.questions.stream().map(q -> questionView(q, admin)).toList(), "totalScore", objective + manual, "objectiveTotalScore", objective, "manualTotalScore", manual, "generatedAt", session.createdAt, "answers", session.answers, "lastSavedAt", session.lastSavedAt);
    }

    private Map<String, Object> questionView(ExamQuestionRecord question, boolean admin) {
        Map<String, Object> view = mapOf("questionId", question.questionId, "version", question.version, "type", question.type, "reviewDirection", question.reviewDirection, "serverType", question.serverType, "difficulty", question.difficulty, "stem", question.stem, "options", question.options, "score", question.score, "tags", question.tags, "status", question.status, "createdAt", question.createdAt, "updatedAt", question.updatedAt, "archivedAt", question.archivedAt);
        if (admin) {
            view.put("correctOptionIds", question.correctOptionIds);
            view.put("referenceAnswer", question.referenceAnswer);
        }
        return view;
    }

    private Map<String, Object> templateView(PaperTemplateRecord template) {
        return mapOf("templateId", template.templateId, "version", template.version, "name", template.name, "reviewDirection", template.reviewDirection, "serverType", template.serverType, "difficulty", template.difficulty, "status", template.status, "timeLimitMinutes", template.timeLimitMinutes, "passScore", template.passScore, "objectivePassScore", template.objectivePassScore, "questionRules", template.questionRules, "contentRuleVersion", template.contentRuleVersion, "retakeCooldownHours", template.retakeCooldownHours, "createdAt", template.createdAt, "updatedAt", template.updatedAt, "publishedAt", template.publishedAt);
    }

    private Map<String, Object> sessionPersistenceView(ExamSessionRecord session) {
        Map<String, Object> view = sessionView(session, true);
        view.put("questions", session.questions.stream().map(question -> questionView(question, true)).toList());
        // answer_snapshot 的落库来源。sessionView 是对外的视图，刻意不含 answers（考生视图不该
        // 把作答原样回吐），所以这里单独补；不补的话 upsertSession 只能拿到 null，写进去就是空数组。
        view.put("answers", session.answers);
        return view;
    }

    private Map<String, Object> answerPersistenceView(ExamSessionRecord session, Map<String, Object> sheet) {
        // 2026-12-14 修：原来这里只从 sheet 拷一份、再补 status —— 没有场次行字段，
        // persistAnswerWrite 也就无从更新 exam_sessions。现在以整份场次视图为底，
        // 叠上草稿独有的 draft / savedAt / submittedAt，让同一事务里能把
        // answer_snapshot 和 last_saved_at 一起落库。
        Map<String, Object> view = sessionPersistenceView(session);
        view.put("draft", sheet.get("draft"));
        view.put("savedAt", sheet.get("savedAt"));
        view.put("submittedAt", sheet.get("submittedAt"));
        view.put("status", session.status);
        return view;
    }

    private Map<String, Object> publishPreviewView(PaperTemplateRecord template, HttpServletRequest request) {
        boolean contentUnavailable = template.contentRuleVersion != null && "CONTENT:UNAVAILABLE".equals(testHeader(request, "X-Test-Dependency-Mode"));
        List<String> warnings = new ArrayList<>();
        List<Map<String, Object>> rules = new ArrayList<>();
        // 预览必须和真卷走同一条抽题路径（selectQuestions 会按规则去重、洗牌）。
        // 以前这里自己拼 sample，两条重叠 tag 规则会把同一道题塞进去两次 ——
        // 预览显示 15 题但只有 11 个不重复题号，作者照着预览签的模板，真卷才是那个样子。
        List<ExamQuestionRecord> sample = new ArrayList<>(selectQuestions(template, "preview"));
        int totalScore = 0;
        int objectiveScore = 0;
        int manualScore = 0;
        boolean enough = true;
        for (Map<String, Object> rule : template.questionRules) {
            String type = string(rule.get("type"));
            int count = ((Number) rule.get("count")).intValue();
            int scoreEach = ((Number) rule.get("scoreEach")).intValue();
            List<String> tags = rule.get("tags") instanceof List<?> list ? list.stream().map(Object::toString).toList() : List.of();
            List<ExamQuestionRecord> matches = matchingQuestions(template, type, tags).toList();
            boolean ruleEnough = matches.size() >= count;
            if (!ruleEnough) {
                enough = false;
                warnings.add("QUESTION_BANK_NOT_ENOUGH:" + type);
            }
            totalScore += count * scoreEach;
            if ("SHORT_TEXT".equals(type)) manualScore += count * scoreEach;
            else objectiveScore += count * scoreEach;
            rules.add(mapOf("type", type, "count", count, "scoreEach", scoreEach, "tags", tags, "matchedQuestionCount", matches.size(), "enough", ruleEnough));
        }
        if (contentUnavailable) warnings.add("CONTENT_RULE_UNAVAILABLE");
        return mapOf("templateId", template.templateId, "templateVersion", template.version, "status", template.status, "readyToPublish", enough && !contentUnavailable, "totalScore", totalScore, "objectiveTotalScore", objectiveScore, "manualTotalScore", manualScore, "contentRuleStatus", contentUnavailable ? "UNAVAILABLE" : "VALID", "rules", rules, "samplePaper", mapOf("questions", sample.stream().map(q -> questionView(q, true)).toList()), "warnings", warnings);
    }

    private Map<String, Object> reviewerSnapshot(ExamSessionRecord session) {
        if (session.manualReview == null) return null;
        return mapOf("userId", session.manualReview.get("reviewerUserId"), "displayName", session.manualReview.get("reviewerDisplayNameSnapshot"));
    }

    private ExamQuestionRecord parseQuestion(String id, Map<String, Object> body, String status, int version) {
        String type = validateEnum(body, "type", TYPES);
        String direction = validateEnum(body, "reviewDirection", DIRECTIONS);
        String difficulty = validateEnum(body, "difficulty", DIFFICULTIES);
        String stem = validateRequiredString(body, "stem", 1, 2000);
        int score = intValue(body.get("score"), 1, 100, 40001);
        List<Map<String, Object>> options = body.get("options") instanceof List<?> list ? list.stream().map(this::map).toList() : List.of();
        List<String> correct = body.get("correctOptionIds") instanceof List<?> list ? list.stream().map(Object::toString).toList() : List.of();
        String reference = string(body.get("referenceAnswer"));
        if ("SHORT_TEXT".equals(type)) {
            if (!options.isEmpty() || reference == null || reference.isBlank()) throw new ExamException(400, 40001, "invalid short text question");
        } else {
            if (options.size() < 2 || correct.isEmpty()) throw new ExamException(400, 40001, "invalid objective question");
            if ("TRUE_FALSE".equals(type) && options.size() != 2) throw new ExamException(400, 40001, "invalid true false question");
        }
        List<String> tags = body.get("tags") instanceof List<?> list ? list.stream().map(Object::toString).limit(10).toList() : List.of();
        // 服型可选：不填 = 两服通用（基本友好合作守则这类题就该两服都考）
        String rawQServerType = string(body.get("serverType"));
        String qServerType = rawQServerType == null || rawQServerType.isBlank()
                ? null
                : validateEnum(body, "serverType", SERVER_TYPES);
        ExamQuestionRecord record = question(id, type, direction, difficulty, stem, options, correct, reference, score, tags, status, version);
        record.serverType = qServerType;
        return record;
    }

    private PaperTemplateRecord parseTemplate(String id, Map<String, Object> body, String status, int version) {
        String name = validateRequiredString(body, "name", 1, 80);
        String direction = validateEnum(body, "reviewDirection", DIRECTIONS);
        // 服型可选：不填 = 两服通用模板（老数据与上线初期的兜底口径）
        String rawServerType = string(body.get("serverType"));
        String serverType = rawServerType == null || rawServerType.isBlank()
                ? null
                : validateEnum(body, "serverType", SERVER_TYPES);
        String difficulty = validateEnum(body, "difficulty", DIFFICULTIES);
        int timeLimit = intValue(body.get("timeLimitMinutes"), 15, 180, 40001);
        int passScore = intValue(body.get("passScore"), 1, 10000, 40001);
        int objectivePassScore = intValue(body.get("objectivePassScore"), 0, 10000, 40001);
        List<Map<String, Object>> rules = objectList(body, "questionRules");
        if (rules.isEmpty()) throw new ExamException(400, 40001, "question rules required");
        int total = 0;
        for (Map<String, Object> rule : rules) {
            validateEnum(rule, "type", TYPES);
            int count = intValue(rule.get("count"), 1, 100, 40001);
            int scoreEach = intValue(rule.get("scoreEach"), 1, 100, 40001);
            total += count * scoreEach;
        }
        if (passScore > total || objectivePassScore > total) throw new ExamException(400, 40001, "score threshold invalid");
        int cooldown = intValue(body.get("retakeCooldownHours"), 0, 720, 40001);
        PaperTemplateRecord template = template(id, name, direction, difficulty, status, version, timeLimit, passScore, objectivePassScore, rules);
        template.serverType = serverType;
        template.contentRuleVersion = string(body.get("contentRuleVersion"));
        template.retakeCooldownHours = cooldown;
        return template;
    }

    private ExamQuestionRecord question(String id, String type, String direction, String difficulty, String stem, List<Map<String, Object>> options, List<String> correct, String reference, int score, List<String> tags, String status) {
        return question(id, type, direction, difficulty, stem, options, correct, reference, score, tags, status, 1);
    }

    private ExamQuestionRecord question(String id, String type, String direction, String difficulty, String stem, List<Map<String, Object>> options, List<String> correct, String reference, int score, List<String> tags, String status, int version) {
        ExamQuestionRecord question = new ExamQuestionRecord();
        question.questionId = id;
        question.version = version;
        question.type = type;
        question.reviewDirection = direction;
        question.difficulty = difficulty;
        question.stem = stem;
        question.options = copyList(options);
        question.correctOptionIds = new ArrayList<>(correct);
        question.referenceAnswer = reference;
        question.score = score;
        question.tags = new ArrayList<>(tags);
        question.status = status;
        question.createdAt = nowIso();
        question.updatedAt = nowIso();
        return question;
    }

    private ExamQuestionRecord copyQuestion(ExamQuestionRecord source) {
        ExamQuestionRecord copy = question(source.questionId, source.type, source.reviewDirection, source.difficulty, source.stem, source.options, source.correctOptionIds, source.referenceAnswer, source.score, source.tags, source.status, source.version);
        copy.archivedAt = source.archivedAt;
        // 服型必须一起复制：漏了这一步，任何一次 update（比如激活 DRAFT→ACTIVE）
        // 都会把 serverType 洗成 null，生电专属题悄悄变成两服通用题。
        copy.serverType = source.serverType;
        return copy;
    }

    private PaperTemplateRecord template(String id, String name, String direction, String difficulty, String status, int version, int timeLimit, int passScore, int objectivePassScore, List<Map<String, Object>> rules) {
        PaperTemplateRecord template = new PaperTemplateRecord();
        template.templateId = id;
        template.name = name;
        template.reviewDirection = direction;
        template.difficulty = difficulty;
        template.status = status;
        template.version = version;
        template.timeLimitMinutes = timeLimit;
        template.passScore = passScore;
        template.objectivePassScore = objectivePassScore;
        template.questionRules = copyList(rules);
        template.contentRuleVersion = "2026-05-22";
        template.retakeCooldownHours = 24;
        template.createdAt = nowIso();
        template.updatedAt = nowIso();
        template.publishedAt = "PUBLISHED".equals(status) ? nowIso() : null;
        return template;
    }

    private Map<String, Object> rule(String type, int count, int scoreEach, List<String> tags) {
        return mapOf("type", type, "count", count, "scoreEach", scoreEach, "tags", tags);
    }

    private List<Map<String, Object>> options(String... ids) {
        List<Map<String, Object>> options = new ArrayList<>();
        for (String id : ids) options.add(mapOf("optionId", id, "label", id, "text", "Option " + id));
        return options;
    }

    private void addQuestion(ExamQuestionRecord question) {
        questions.put(question.questionId, question);
        rememberQuestionVersion(question);
    }

    private void rememberQuestionVersion(ExamQuestionRecord question) {
        questionVersions.computeIfAbsent(question.questionId, ignored -> new ArrayList<>()).add(copyQuestion(question));
    }

    private void audit(ExamUser actor, String targetType, String targetId, String action, String risk, String before, String after, String reason) {
        audits.add(auditRow("audit-" + (++idSeq), actor.userId(), targetType, targetId, action, "SUCCESS", risk, before, after, reason));
    }

    private String actorRole(ExamUser actor) {
        return actor.roles().stream().findFirst().orElse("USER");
    }

    private Map<String, Object> auditRow(String id, String actorId, String targetType, String targetId, String action, String result, String risk, String before, String after, String reason) {
        return mapOf("id", id, "requestId", ExamController.requestId(), "actorUserId", actorId, "actorRole", "ADMIN", "actorPermissions", List.of(), "sourceIp", "127.0.0.1", "targetType", targetType, "targetId", targetId, "action", action, "riskLevel", risk, "reason", reason == null ? "contract" : reason, "paramsSummary", "summary", "beforeState", before, "afterState", after, "result", result, "failureReason", null, "createdAt", nowIso());
    }

    private void failBeforeWrite(HttpServletRequest request) {
        if (auditShouldFail(request)) throw new ExamException(500, 51901, "exam audit failed");
        if (storeShouldFail(request)) throw new ExamException(500, 51902, "exam state failed");
    }

    private void failStoreOnly(HttpServletRequest request) {
        if (storeShouldFail(request)) throw new ExamException(500, 51902, "exam state failed");
    }

    private boolean auditShouldFail(HttpServletRequest request) {
        return "true".equals(testHeader(request, "X-Test-Fail-Audit"));
    }

    private boolean storeShouldFail(HttpServletRequest request) {
        return "true".equals(testHeader(request, "X-Test-Fail-Store"));
    }

    private String notificationStatus(HttpServletRequest request) {
        String mode = testHeader(request, "X-Test-Notification-Mode");
        return "unavailable".equals(mode) || "timeout".equals(mode) ? "FAILED" : "DELIVERED";
    }

    private String testHeader(HttpServletRequest request, String name) {
        return testControls.enabled() && request != null ? request.getHeader(name) : null;
    }

    private IdempotencyRecord replay(String actorId, String operation, Map<String, Object> body) {
        String key = idempotencyKey(body);
        if (key == null) return null;
        IdempotencyRecord existing = idempotency.get(actorId + ":" + operation + ":" + key);
        if (existing != null && !existing.fingerprint().equals(canonical(body))) throw new ExamException(409, 43919, "idempotency conflict");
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
        return mapOf("items", new ArrayList<>(rows.subList(from, to)), "page", page, "pageSize", pageSize, "total", rows.size());
    }

    private Comparator<Map<String, Object>> sessionComparator(String sort) {
        return switch (sort) {
            case "createdAt_asc" -> Comparator.comparing(row -> Objects.toString(row.get("createdAt")));
            case "submittedAt_desc" -> Comparator.comparing((Map<String, Object> row) -> Objects.toString(row.get("submittedAt"))).reversed();
            case "status_asc" -> Comparator.comparing(row -> Objects.toString(row.get("status")));
            case "score_desc" -> Comparator.comparing((Map<String, Object> row) -> scoreForSort(row)).reversed();
            default -> Comparator.comparing((Map<String, Object> row) -> Objects.toString(row.get("updatedAt"))).reversed();
        };
    }

    private int scoreForSort(Map<String, Object> row) {
        Object summary = row.get("scoreSummary");
        if (summary instanceof Map<?, ?> map && map.get("totalScore") instanceof Number number) return number.intValue();
        return -1;
    }

    private Comparator<Map<String, Object>> questionComparator(String sort) {
        return switch (sort) {
            case "createdAt_desc" -> Comparator.comparing((Map<String, Object> row) -> Objects.toString(row.get("createdAt"))).reversed();
            case "score_desc" -> Comparator.comparing((Map<String, Object> row) -> ((Number) row.get("score")).intValue()).reversed();
            case "type_asc" -> Comparator.comparing(row -> Objects.toString(row.get("type")));
            default -> Comparator.comparing((Map<String, Object> row) -> Objects.toString(row.get("updatedAt"))).reversed();
        };
    }

    private Comparator<Map<String, Object>> templateComparator(String sort) {
        return switch (sort) {
            case "publishedAt_desc" -> Comparator.comparing((Map<String, Object> row) -> Objects.toString(row.get("publishedAt"))).reversed();
            case "name_asc" -> Comparator.comparing(row -> Objects.toString(row.get("name")));
            default -> Comparator.comparing((Map<String, Object> row) -> Objects.toString(row.get("updatedAt"))).reversed();
        };
    }

    private boolean matchesSession(ExamSessionRecord session, String keyword) {
        String mc = session.minecraftBinding == null ? "" : Objects.toString(session.minecraftBinding.get("minecraftId"), "");
        return session.sessionId.toLowerCase().contains(keyword) || session.applicationId.toLowerCase().contains(keyword) || session.userId.toLowerCase().contains(keyword) || session.displayName.toLowerCase().contains(keyword) || mc.toLowerCase().contains(keyword);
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
            if (value < min || value > max) throw new ExamException(400, code, "invalid number");
            return value;
        } catch (NumberFormatException ex) {
            throw new ExamException(400, code, "invalid number");
        }
    }

    private String sort(Map<String, String> query, Set<String> allowed, String fallback) {
        String value = query.getOrDefault("sort", fallback);
        if (!allowed.contains(value)) throw new ExamException(400, 40003, "invalid sort");
        return value;
    }

    private String enumQuery(Map<String, String> query, String key, Set<String> allowed) {
        if (!query.containsKey(key)) return null;
        String value = query.get(key);
        if (!allowed.contains(value)) throw new ExamException(400, 40001, "invalid " + key);
        return value;
    }

    /**
     * 逗号分隔的多值枚举过滤（status=PENDING_MANUAL_REVIEW,SUPPLEMENT_SUBMITTED）。
     * 单值行为与 enumQuery 一致；多值里出现不认识的枚举同样 400/40001，不静默丢弃。
     */
    private List<String> enumListQuery(Map<String, String> query, String key, Set<String> allowed) {
        if (!query.containsKey(key)) return null;
        String raw = query.get(key);
        if (raw == null || raw.isBlank()) return null;
        List<String> values = new ArrayList<>();
        for (String part : raw.split(",")) {
            String value = part.trim();
            if (value.isEmpty()) continue;
            if (!allowed.contains(value)) throw new ExamException(400, 40001, "invalid " + key);
            values.add(value);
        }
        return values.isEmpty() ? null : values;
    }

    private Boolean boolQuery(Map<String, String> query, String key) {
        if (!query.containsKey(key)) return null;
        if ("true".equals(query.get(key))) return true;
        if ("false".equals(query.get(key))) return false;
        throw new ExamException(400, 40001, "invalid boolean");
    }

    private void validateTimeRange(Map<String, String> query) {
        try {
            Instant from = query.containsKey("from") ? Instant.parse(query.get("from")) : null;
            Instant to = query.containsKey("to") ? Instant.parse(query.get("to")) : null;
            if (from != null && to != null && from.isAfter(to)) throw new ExamException(400, 40001, "invalid time range");
        } catch (DateTimeParseException ex) {
            throw new ExamException(400, 40001, "invalid time");
        }
    }

    private void validateReason(Map<String, Object> body) {
        validateRequiredString(body, "reason", 1, 200);
    }

    private void validateIdempotencyKey(Map<String, Object> body) {
        if (!body.containsKey("idempotencyKey")) return;
        String value = string(body.get("idempotencyKey"));
        if (value == null || value.length() < 8 || value.length() > 80) throw new ExamException(400, 40001, "invalid idempotency key");
    }

    private String validateEnum(Map<String, Object> body, String field, Set<String> allowed) {
        String value = validateRequiredString(body, field, 1, 120);
        if (!allowed.contains(value)) throw new ExamException(400, 40001, "invalid " + field);
        return value;
    }

    private String validateRequiredString(Map<String, Object> body, String field, int min, int max) {
        String value = string(body.get(field));
        if (value == null || value.isBlank() || value.length() < min || value.length() > max) throw new ExamException(400, 40001, "invalid " + field);
        return value;
    }

    private int intValue(Object value, int min, int max, int code) {
        if (!(value instanceof Number number)) throw new ExamException(code == 40001 ? 400 : 409, code, "invalid number");
        int integer = number.intValue();
        if (integer < min || integer > max) throw new ExamException(code == 40001 ? 400 : 409, code, "invalid number");
        return integer;
    }

    private List<Map<String, Object>> answerList(Map<String, Object> body) {
        return objectList(body, "answers");
    }

    private List<Map<String, Object>> objectList(Map<String, Object> body, String field) {
        if (!(body.get(field) instanceof List<?> list)) throw new ExamException(400, 40001, "invalid " + field);
        return list.stream().map(this::map).toList();
    }

    private List<String> stringList(Map<String, Object> body, String field) {
        if (!(body.get(field) instanceof List<?> list)) return List.of();
        return list.stream().map(Object::toString).toList();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        if (value instanceof Map<?, ?> map) return (Map<String, Object>) map;
        throw new ExamException(400, 40001, "invalid object");
    }

    private List<Map<String, Object>> copyList(List<Map<String, Object>> values) {
        return values.stream().map(LinkedHashMap::new).map(map -> (Map<String, Object>) map).toList();
    }

    private String lower(String value) {
        return value == null || value.isBlank() ? null : value.toLowerCase();
    }

    static String string(Object value) {
        return value == null ? null : value.toString();
    }

    @SafeVarargs
    static Map<String, Object> mapOf(Object... values) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) map.put(values[i].toString(), values[i + 1]);
        return map;
    }
}

class TestExamAuthProvider {
    private final org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> sessionResolver;
    /** 成员档案状态查询（2026-12-16 漏洞 B）。切片测试拿不到实现时为 null，真实会话的 profileStatus 保持 null。 */
    private final org.springframework.beans.factory.ObjectProvider<cn.beiming.core.MemberStatusLookup> memberStatusLookup;
    private final boolean stubTokensEnabled;

    TestExamAuthProvider(org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> sessionResolver,
                         org.springframework.beans.factory.ObjectProvider<cn.beiming.core.MemberStatusLookup> memberStatusLookup,
                         boolean stubTokensEnabled) {
        this.sessionResolver = sessionResolver;
        this.memberStatusLookup = memberStatusLookup;
        this.stubTokensEnabled = stubTokensEnabled;
    }

    /** 真实会话的档案状态：查不到 / 未装配 → null（语义是「还没建档」）。 */
    private String memberProfileStatus(String userId) {
        try {
            cn.beiming.core.MemberStatusLookup lookup = memberStatusLookup == null ? null : memberStatusLookup.getIfAvailable();
            if (lookup == null) {
                return null;
            }
            return lookup.statusOf(userId).map(cn.beiming.core.MemberStatusLookup.MemberStatus::status).orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }
    ExamUser requireUser(String authorization, HttpServletRequest request) {
        if (AdmissionTrustedActor.hasGatewayContext(request)) {
            return trustedActor(request);
        }
        return requireUser(authorization);
    }

    ExamUser requireUser(String authorization) {
        if (authorization == null || authorization.isBlank()) throw new ExamException(401, 41000, "not logged in");
        if (!authorization.startsWith("Bearer ")) throw new ExamException(401, 41003, "bad token format");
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
                String displayName = resolved.displayName() == null || resolved.displayName().isBlank()
                        ? resolved.username() : resolved.displayName();
                return new ExamUser(resolved.userId(), displayName, roles, "ACTIVE", resolved.minecraftBinding(),
                        memberProfileStatus(resolved.userId()));
            }
        }

        // 真实会话没解析出来，才考虑桩 token —— 且必须开关打开。
        if (!stubTokensEnabled) {
            throw new ExamException(401, 41001, "invalid session");
        }
        return switch (token) {
            case "auth-unavailable-token", "disabled-token", "banned-token", "deleted-token" -> throw new ExamException(502, 46900, "auth unavailable");
            case "auth-timeout-token" -> throw new ExamException(504, 46901, "auth timeout");
            case "auth-bad-token" -> throw new ExamException(502, 46902, "auth incompatible");
            case "owner-token" -> new ExamUser("owner", "Owner", Set.of("OWNER"), "ACTIVE", minecraft("OwnerMc", "uuid-owner"), null);
            case "admin-token" -> new ExamUser("admin", "Admin", Set.of("ADMIN"), "ACTIVE", minecraft("AdminMc", "uuid-admin"), null);
            case "helper-token" -> new ExamUser("helper", "Helper", Set.of("HELPER"), "ACTIVE", minecraft("HelperMc", "uuid-helper"), null);
            case "user-token" -> new ExamUser("user", "User", Set.of("USER"), "ACTIVE", minecraft("UserSteve", "uuid-user"), null);
            case "ready-token" -> new ExamUser("seed-ready", "Ready Player", Set.of("USER"), "ACTIVE", minecraft("ReadySteve", "uuid-ready"), null);
            case "active-member-token" -> new ExamUser("active-member", "Active Member", Set.of("USER"), "ACTIVE", minecraft("ActiveSteve", "uuid-active"), "ACTIVE");
            case "blocked-token" -> new ExamUser("seed-blocked", "Blocked Player", Set.of("USER"), "ACTIVE", minecraft("BlockedSteve", "uuid-blocked"), null);
            case "content-unavailable-token" -> new ExamUser("content-unavailable", "Content Down", Set.of("USER"), "ACTIVE", minecraft("ContentSteve", "uuid-content"), "CONTENT_UNAVAILABLE");
            case "general-token" -> new ExamUser("general-user", "General User", Set.of("USER"), "ACTIVE", minecraft("GeneralSteve", "uuid-general"), null);
            // 专供「放行重考」用例：这个人只在这个测试里考一次，状态不会被别的用例带偏
            case "retake-token" -> new ExamUser("seed-retake", "Retake Player", Set.of("USER"), "ACTIVE", minecraft("RetakeSteve", "uuid-retake"), null);
            case "supplement-token" -> new ExamUser("supplement-user", "Supplement User", Set.of("USER"), "ACTIVE", minecraft("SupplementSteve", "uuid-supplement"), null);
            case "cancel-token" -> new ExamUser("cancel-user", "Cancel User", Set.of("USER"), "ACTIVE", minecraft("CancelSteve", "uuid-cancel"), null);
            default -> throw new ExamException(401, 41001, "invalid session");
        };
    }

    ExamUser requireAny(String authorization, HttpServletRequest request, String... roles) {
        ExamUser user = requireUser(authorization, request);
        Set<String> allowed = new LinkedHashSet<>(List.of(roles));
        if (user.roles().stream().noneMatch(allowed::contains)) throw new ExamException(403, 42001, "role permission denied");
        return user;
    }

    ExamUser requireAny(String authorization, String... roles) {
        ExamUser user = requireUser(authorization);
        Set<String> allowed = new LinkedHashSet<>(List.of(roles));
        if (user.roles().stream().noneMatch(allowed::contains)) throw new ExamException(403, 42001, "role permission denied");
        return user;
    }

    private ExamUser trustedActor(HttpServletRequest request) {
        try {
            AdmissionTrustedActor.Actor actor = AdmissionTrustedActor.parse(request);
            return new ExamUser(actor.userId(), actor.displayName(), actor.roles(), "ACTIVE", actor.minecraftBinding(),
                    memberProfileStatus(actor.userId()));
        } catch (IllegalArgumentException exception) {
            throw new ExamException(502, 46902, "auth incompatible");
        }
    }

    private static Map<String, Object> minecraft(String id, String uuid) {
        return ExamStore.mapOf("minecraftId", id, "minecraftUuid", uuid, "verifiedAt", "2026-05-23T12:00:00Z", "source", "MANUAL_VERIFICATION");
    }
}

interface ExamFlowEvidenceRecorder {
    void recordSessionWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);

    void recordAnswerWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);

    void recordQuestionWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);
}

class NoopExamFlowEvidenceRecorder implements ExamFlowEvidenceRecorder {
    @Override
    public void recordSessionWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void recordAnswerWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void recordQuestionWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }
}

record ExamUser(String userId, String displayName, Set<String> roles, String status, Map<String, Object> minecraftBinding, String profileStatus) {
}

/**
 * exam 从 onboarding 拿到的交接。
 *
 * @param serverType 服型（SURVIVAL / MODPACK）。考核内容按它分岔：生电服考硬性服规，
 *                   整合包只考基本友好合作；为 null 时按 MODPACK 处理（宽松兜底，不误拦人）。
 */
record Handoff(String applicationId, String userId, String reviewDirection, String serverType) {
}

record IdempotencyRecord(String fingerprint, Map<String, Object> value) {
}

record MutationResult(boolean created, Map<String, Object> value) {
}

record ExamTestControls(boolean enabled) {
}

class ExamSessionRecord {
    String sessionId;
    String applicationId;
    int onboardingHandoffVersion;
    String userId;
    String displayName;
    Map<String, Object> minecraftBinding;
    String reviewDirection;
    /**
     * 这场卷子的来源：IMMEDIATE = 玩家自己申请入服后发卷；UNIFIED = 管理员统一发卷（批量场次）。
     * 目前只有 IMMEDIATE 一条产生路径，字段先落地，队列按它分组，统一发卷入口做出来直接接上。
     */
    String origin = "IMMEDIATE";
    /**
     * 这一场属于哪一轮考核：GENERAL = 所有人注册后先考的通用守则卷；DIRECTION = 选完方向后的方向卷（只有生电要考）。
     * 老记录没有这个字段，读回时按 DIRECTION 兜底 —— 当时唯一的形态就是「按方向出的一张卷」。
     */
    String stage = "DIRECTION";
    /** 本场考试按哪套服型出的卷；出卷时快照下来，事后考生换服型也不影响已考记录 */
    String serverType;
    String attemptType;
    String difficulty;
    String status;
    String result;
    String templateId;
    int templateVersion;
    String paperId;
    List<ExamQuestionRecord> questions = List.of();
    List<Map<String, Object>> answers = List.of();
    int timeLimitMinutes;
    int passScore;
    int objectivePassScore;
    int objectiveScore;
    Integer manualScore;
    Integer totalScore;
    boolean objectivePassed;
    Boolean finalPassed;
    boolean manualRequired;
    Map<String, Object> manualReview;
    Map<String, Object> supplementRequest;
    List<String> supplementQuestionIds = List.of();
    String notificationStatus;
    String startedAt;
    String lastSavedAt;
    String submittedAt;
    String reviewedAt;
    String expiresAt;
    String passedAt;
    String cancelledAt;
    /**
     * 管理员是否已经放行这一次重考（花蝉 2026-12-04：「等人放行」）。
     * 没过的人不能自己再开卷，必须有人把这条记录标成 true。
     */
    Boolean retakeAuthorized;
    /** 剔除考核资格的记录（2026-12-05）：谁撤的、什么时候、为什么。不碰成员身份。 */
    Map<String, Object> qualificationRevocation;
    String createdAt;
    String updatedAt;
}

class ExamQuestionRecord {
    String questionId;
    int version;
    String type;
    String reviewDirection;
    /** 该题适用的服型；null 表示两服通用（基本守则类题目） */
    String serverType;
    String difficulty;
    String stem;
    List<Map<String, Object>> options = List.of();
    List<String> correctOptionIds = List.of();
    String referenceAnswer;
    int score;
    List<String> tags = List.of();
    String status;
    String createdAt;
    String updatedAt;
    String archivedAt;
}

class PaperTemplateRecord {
    String templateId;
    int version;
    String name;
    String reviewDirection;
    /** 服型：SURVIVAL 生电 / MODPACK 整合包。同一方向 + 难度下，两套题的界就在这里 */
    String serverType;
    String difficulty;
    String status;
    int timeLimitMinutes;
    int passScore;
    int objectivePassScore;
    List<Map<String, Object>> questionRules = List.of();
    String contentRuleVersion;
    int retakeCooldownHours;
    String createdAt;
    String updatedAt;
    String publishedAt;
}

class ExamException extends RuntimeException {
    final int httpStatus;
    final int code;

    ExamException(int httpStatus, int code, String message) {
        super(message);
        this.httpStatus = httpStatus;
        this.code = code;
    }
}

@RestControllerAdvice(basePackages = "cn.beiming.exam")
class ExamExceptionHandler {
    /** 未捕获异常一律打堆栈：51900 以前是「哑巴 500」，日志里什么都看不到（2026-12-05 补）。 */
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(ExamExceptionHandler.class);

    @ExceptionHandler(ExamException.class)
    ResponseEntity<Map<String, Object>> handle(ExamException ex) {
        return ResponseEntity.status(ex.httpStatus).body(error(ex.code, ex.getMessage()));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<Map<String, Object>> handleNotFound(NoResourceFoundException ex) {
        return ResponseEntity.status(404).body(error(40400, "not found"));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex) {
        LOG.error("exam internal error", ex);
        return ResponseEntity.status(500).body(error(51900, "exam internal error"));
    }

    private Map<String, Object> error(int code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        body.put("data", null);
        body.put("errors", List.of());
        body.put("requestId", ExamController.requestId());
        return body;
    }
}

class ExamRequestIdFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String requestId = request.getHeader("X-Request-Id");
        if (requestId == null || requestId.isBlank()) {
            requestId = "req-" + UUID.randomUUID();
        }
        request.setAttribute("requestId", requestId);
        response.setCharacterEncoding("UTF-8");
        response.setHeader("X-Request-Id", requestId);
        filterChain.doFilter(request, response);
    }
}

@Configuration
class ExamRequestIdFilterConfig {
    @Bean
    ExamRequestIdFilter examRequestIdFilter() {
        return new ExamRequestIdFilter();
    }
}
