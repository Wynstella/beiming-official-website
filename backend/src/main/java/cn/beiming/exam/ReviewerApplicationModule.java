/*
 * 阅卷人（REVIEWER）申请 —— 花蝉 2026-12-14 定
 *
 * <p>规则原话：「考核通过且通过了 3 个周观察期转正的成员，可以在用户的考核台前台
 * 申请成为阅卷人帮助阅卷」。
 *
 * <p>这里只做**申请与审核**这一段，不碰角色：
 * <ul>
 *   <li>申请人必须已经转正（白名单应用的观察期判定为 PASSED）；</li>
 *   <li>审核（同意 / 驳回）由 ADMIN 及以上做；</li>
 *   <li>同意的结果落在 {@code APPROVED_PENDING_GRANT}，**不是直接给 HELPER** ——
 *       改角色只有服主能做（{@code PUT /auth/admin/users/{id}/roles}，requireOwner），
 *       所以真正授权那一步留了 {@code /grant}，且只在 OWNER 手里有资格调。</li>
 * </ul>
 *
 * <p>为什么不复用一个现成的表：白名单那条链路的状态机已经很长（补充材料、获批阻塞、
 * 观察期…），把「想不想当阅卷人」塞进去，两套状态机会互相污染，查询全靠魔法值猜。
 */
package cn.beiming.exam;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api/v1/reviewers")
class ReviewerApplicationController {

    private static final Logger LOG = LoggerFactory.getLogger(ReviewerApplicationController.class);

    /** 申请状态机。APPROVED_PENDING_GRANT 是关键分界：批准了，但角色还没给。 */
    private static final Set<String> STATUSES = Set.of(
            "DRAFT", "PENDING_REVIEW", "UNDER_REVIEW",
            "APPROVED_PENDING_GRANT", "ACTIVE", "REJECTED", "WITHDRAWN", "REVOKED");

    private final cn.beiming.admission.persistence.ExamPersistence persistence;
    private final ReviewerAuth auth;
    /**
     * 资格判定要看「观察期满 3 周已转正」，那份数据属于 whitelist。
     *
     * <p>这里**不直接读 whitelist 的表**（跨模块读别人的表会绕开对方的鉴权与状态机，
     * 也违反 AGENTS.md 的模块边界），改走 core 的只读契约
     * {@link cn.beiming.core.ProbationLookup}；whitelist 未装配时按「没转正」处理。
     */
    private final org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ProbationLookup> probationLookup;

    ReviewerApplicationController(cn.beiming.admission.persistence.ExamPersistence persistence,
                                  ReviewerAuth auth,
                                  org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ProbationLookup> probationLookup) {
        this.persistence = persistence;
        this.auth = auth;
        this.probationLookup = probationLookup;
    }

    @org.springframework.stereotype.Component
    static class ReviewerAuth {
        private final org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> resolver;
        /**
         * 桩 token 开关。命名跟模块走（{@code exam.reviewer.auth.stub-tokens-enabled}），
         * 不是全局开关——仓库里每个模块各有一份，这是既有约定。
         */
        private final boolean stubTokensEnabled;

        ReviewerAuth(org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> resolver,
                     @org.springframework.beans.factory.annotation.Value("${exam.reviewer.auth.stub-tokens-enabled:false}") boolean stubTokensEnabled) {
            this.resolver = resolver;
            this.stubTokensEnabled = stubTokensEnabled;
        }

        /**
         * 解析当前登录用户；未登录抛 401，跟其它模块同一口径。
         *
         * <p>{@code AuthSessionResolver} 只给 {@code role} 单值（最高优先级那个）和
         * {@code permissions} 列表，没有 roles() 集合 —— 所以这里当单值用，
         * 需要「是否 HELPER 及以上」时靠 role 判。
         */
        ReviewerUser requireUser(String authorization, HttpServletRequest request) {
            // 先走真实会话（生产路径），解析不出来再看桩开关。
            //
            // 顺序不能反：真实会话优先意味着装了 auth 的环境永远走真鉴权，
            // 桩只在「这个上下文里根本没装 auth 模块」或测试显式开开关时兜底。
            if (authorization != null && authorization.startsWith("Bearer ")) {
                cn.beiming.core.AuthSessionResolver sessionResolver = resolver.getIfAvailable();
                if (sessionResolver != null) {
                    var session = sessionResolver.resolve(authorization);
                    if (session != null && session.userId() != null) {
                        return new ReviewerUser(session.userId(),
                                session.displayName() == null ? session.username() : session.displayName(),
                                session.role());
                    }
                }
            }
            if (!stubTokensEnabled) {
                throw new ExamException(401, 43100, "unauthorized");
            }
            String token = authorization != null && authorization.startsWith("Bearer ")
                    ? authorization.substring("Bearer ".length()).trim()
                    : "";
            return switch (token) {
                case "owner-token" -> new ReviewerUser("owner", "Owner", "OWNER");
                case "admin-token" -> new ReviewerUser("admin", "Admin", "ADMIN");
                case "helper-token" -> new ReviewerUser("helper", "Helper", "HELPER");
                case "user-token" -> new ReviewerUser("user", "User", "USER");
                default -> throw new ExamException(401, 43100, "unauthorized");
            };
        }

        ReviewerUser requireAny(String authorization, HttpServletRequest request, String... roles) {
            ReviewerUser user = requireUser(authorization, request);
            if (!Set.of(roles).contains(user.role())) {
                throw new ExamException(403, 42001, "permission denied");
            }
            return user;
        }
    }

    // ── 申请人这一侧 ────────────────────────────────────────────────

    /** 我现在能不能申请？不能的话，原因是什么——直接给前端显示，别让用户猜。 */
    @GetMapping("/me/eligibility")
    Map<String, Object> eligibility(@RequestHeader(value = "Authorization", required = false) String authorization,
                                    HttpServletRequest request) {
        ReviewerUser user = auth.requireUser(authorization, request);
        return ok(eligibilityOf(user));
    }

    @GetMapping("/me/application")
    Map<String, Object> myApplication(@RequestHeader(value = "Authorization", required = false) String authorization,
                                      HttpServletRequest request) {
        ReviewerUser user = auth.requireUser(authorization, request);
        Map<String, Object> row = findLatestByUser(user.userId());
        // Map.of 不接受 null 值 —— 没申请时 application 就是 null，直接塞进去会 NPE 500。
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("application", row == null ? null : view(row, false));
        body.put("eligibility", eligibilityOf(user));
        return ok(body);
    }

    @PostMapping("/me/application")
    Map<String, Object> submit(@RequestHeader(value = "Authorization", required = false) String authorization,
                               @RequestBody(required = false) Map<String, Object> body,
                               HttpServletRequest request) {
        ReviewerUser user = auth.requireUser(authorization, request);
        Map<String, Object> eligibility = eligibilityOf(user);
        if (!Boolean.TRUE.equals(eligibility.get("eligible"))) {
            // 不符合条件的申请不收：白进一次待审队列只会浪费服主的时间
            throw new ExamException(409, 44901, String.valueOf(eligibility.get("reason")));
        }
        Map<String, Object> existing = findLatestByUser(user.userId());
        if (existing != null) {
            String status = string(existing.get("status"));
            if (Set.of("PENDING_REVIEW", "UNDER_REVIEW", "APPROVED_PENDING_GRANT", "ACTIVE").contains(status)) {
                throw new ExamException(409, 44902, "already applied");
            }
        }
        Map<String, Object> payload = body == null ? Map.of() : body;
        String motivation = trim(string(payload.get("motivation")));
        if (motivation == null || motivation.length() < 10) {
            throw new ExamException(400, 40001, "motivation too short");
        }
        Integer weeklyHours = intOrNull(payload.get("weeklyHours"));
        if (weeklyHours != null && (weeklyHours < 0 || weeklyHours > 168)) {
            throw new ExamException(400, 40001, "invalid weeklyHours");
        }
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("applicationId", "rvw-" + UUID.randomUUID());
        row.put("userId", user.userId());
        row.put("displayName", user.displayName());
        row.put("motivation", motivation);
        row.put("weeklyHours", weeklyHours);
        row.put("whitelistApplicationId", eligibility.get("whitelistApplicationId"));
        row.put("probationPassedAt", eligibility.get("probationPassedAt"));
        row.put("status", "PENDING_REVIEW");
        return ok(view(persistence.insertReviewerApplication(row), false));
    }

    @PatchMapping("/me/application/withdraw")
    Map<String, Object> withdraw(@RequestHeader(value = "Authorization", required = false) String authorization,
                                 HttpServletRequest request) {
        ReviewerUser user = auth.requireUser(authorization, request);
        Map<String, Object> row = findLatestByUser(user.userId());
        if (row == null) throw new ExamException(404, 44903, "application not found");
        String status = string(row.get("status"));
        if (!Set.of("PENDING_REVIEW", "UNDER_REVIEW").contains(status)) {
            throw new ExamException(409, 44904, "not withdrawable");
        }
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("status", "WITHDRAWN");
        return ok(view(persistence.updateReviewerApplication(string(row.get("application_id")), patch), false));
    }

    // ── 服主这一侧 ──────────────────────────────────────────────────

    @GetMapping("/admin/applications")
    Map<String, Object> list(@RequestHeader(value = "Authorization", required = false) String authorization,
                             @RequestParam Map<String, String> query,
                             HttpServletRequest request) {
        auth.requireAny(authorization, request, "ADMIN", "OWNER");
        String status = trim(query.get("status"));
        int page = Math.max(1, intOr(query.get("page"), 1));
        int pageSize = Math.min(100, Math.max(1, intOr(query.get("pageSize"), 20)));
        long total = persistence.countReviewerApplications(status);
        List<Map<String, Object>> rows = persistence.listReviewerApplications(
                status, trim(query.get("keyword")), (page - 1) * pageSize, pageSize);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("items", rows.stream().map(r -> view(r, true)).toList());
        body.put("total", total);
        body.put("page", page);
        body.put("pageSize", pageSize);
        return ok(body);
    }

    /** 同意 / 驳回。同意只是「服主点头」，角色要另走 /grant。 */
    @PatchMapping("/admin/applications/{applicationId}/review")
    Map<String, Object> review(@RequestHeader(value = "Authorization", required = false) String authorization,
                               @PathVariable String applicationId,
                               @RequestBody(required = false) Map<String, Object> body,
                               HttpServletRequest request) {
        ReviewerUser actor = auth.requireAny(authorization, request, "ADMIN", "OWNER");
        Map<String, Object> payload = body == null ? Map.of() : body;
        String decision = requiredEnum(payload, "decision", Set.of("APPROVE", "REJECT"));
        String comment = trim(string(payload.get("reviewComment")));
        if (comment == null) throw new ExamException(400, 40001, "reviewComment required");

        Map<String, Object> row = findByApplicationId(applicationId);
        if (row == null) throw new ExamException(404, 44903, "application not found");
        String status = string(row.get("status"));
        if (!Set.of("PENDING_REVIEW", "UNDER_REVIEW").contains(status)) {
            throw new ExamException(409, 44904, "not reviewable");
        }
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("status", "APPROVE".equals(decision) ? "APPROVED_PENDING_GRANT" : "REJECTED");
        patch.put("reviewerUserId", actor.userId());
        patch.put("reviewerDisplayName", actor.displayName());
        patch.put("reviewComment", comment);
        patch.put("reviewedAt", Instant.now().toString());
        return ok(view(persistence.updateReviewerApplication(applicationId, patch), true));
    }

    /**
     * 真正授予阅卷权限 —— 只有服主能调。
     *
     * <p>为什么不在 /review 里顺手把角色写掉：改角色是 auth 模块的能力，
     * 门槛是 requireOwner（连 ADMIN 都不行，见 2026-12-04 那轮定的两档写权限）。
     * 阅卷人申请模块不该绕过那条边界，所以这里**只回填授权凭证**，
     * 真正的 roles 变更仍由服主在用户管理页执行。
     */
    @PatchMapping("/admin/applications/{applicationId}/grant")
    Map<String, Object> grant(@RequestHeader(value = "Authorization", required = false) String authorization,
                              @PathVariable String applicationId,
                              @RequestBody(required = false) Map<String, Object> body,
                              HttpServletRequest request) {
        auth.requireAny(authorization, request, "OWNER");
        Map<String, Object> row = findByApplicationId(applicationId);
        if (row == null) throw new ExamException(404, 44903, "application not found");
        if (!"APPROVED_PENDING_GRANT".equals(string(row.get("status")))) {
            throw new ExamException(409, 44904, "not grantable");
        }
        String note = trim(string((body == null ? Map.of() : body).get("reviewComment")));
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("status", "ACTIVE");
        patch.put("grantedAt", Instant.now().toString());
        if (note != null) patch.put("reviewComment", note);
        return ok(view(persistence.updateReviewerApplication(applicationId, patch), true));
    }

    @PatchMapping("/admin/applications/{applicationId}/revoke")
    Map<String, Object> revoke(@RequestHeader(value = "Authorization", required = false) String authorization,
                               @PathVariable String applicationId,
                               @RequestBody(required = false) Map<String, Object> body,
                               HttpServletRequest request) {
        auth.requireAny(authorization, request, "OWNER");
        Map<String, Object> row = findByApplicationId(applicationId);
        if (row == null) throw new ExamException(404, 44903, "application not found");
        if (!"ACTIVE".equals(string(row.get("status")))) {
            throw new ExamException(409, 44904, "not revocable");
        }
        String reason = trim(string((body == null ? Map.of() : body).get("reason")));
        if (reason == null) throw new ExamException(400, 40001, "reason required");
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("status", "REVOKED");
        patch.put("revokedAt", Instant.now().toString());
        patch.put("revokeReason", reason);
        return ok(view(persistence.updateReviewerApplication(applicationId, patch), true));
    }

    // ── 资格判定 ────────────────────────────────────────────────────

    /**
     * 「能不能申请」由数据回答，不由前端猜。
     *
     * <p>三个条件，缺哪个就把哪个写进 reason：
     * <ol>
     *   <li>已经是 HELPER 及以上 —— 已经是了就不必再申请；</li>
     *   <li>白名单申请已 APPROVED 且观察期判定 PASSED（转正）；</li>
     *   <li>还没有在审 / 已生效的申请。</li>
     * </ol>
     */
    private Map<String, Object> eligibilityOf(ReviewerUser user) {
        boolean alreadyReviewer = Set.of("HELPER", "ADMIN", "OWNER").contains(user.role());

        cn.beiming.core.ProbationLookup.Passed passed = null;
        var lookup = probationLookup.getIfAvailable();
        if (lookup != null) {
            try {
                passed = lookup.passedProbationOf(user.userId()).orElse(null);
            } catch (RuntimeException exception) {
                // whitelist 侧抖动不该让「申请阅卷人」整页 500：按未转正处理并留日志，
                // 用户可以稍后刷新重试，而不是看到一个不知所以的内部错误。
                LOG.warn("reviewer eligibility: probation lookup failed for {}", user.userId(), exception);
            }
        }

        String reason;
        boolean eligible;
        if (alreadyReviewer) {
            eligible = false;
            reason = "你已经是阅卷人或更高权限，不需要再申请。";
        } else if (passed == null) {
            eligible = false;
            reason = "需要先通过考核并完成 3 周观察期转正，才可以申请成为阅卷人。";
        } else {
            eligible = true;
            reason = null;
        }

        Map<String, Object> view = new LinkedHashMap<>();
        view.put("eligible", eligible);
        view.put("reason", reason);
        view.put("alreadyReviewer", alreadyReviewer);
        view.put("probationPassed", passed != null);
        view.put("probationPassedAt", passed == null || passed.decidedAt() == null ? null : passed.decidedAt().toString());
        view.put("whitelistApplicationId", passed == null ? null : passed.whitelistApplicationId());
        return view;
    }

    // ── 持久化小工具 ────────────────────────────────────────────────

    private Map<String, Object> findLatestByUser(String userId) {
        return persistence.findReviewerApplicationByUser(userId);
    }

    private Map<String, Object> findByApplicationId(String applicationId) {
        return persistence.findReviewerApplicationById(applicationId);
    }

    private Map<String, Object> view(Map<String, Object> row, boolean admin) {
        if (row == null) return null;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("applicationId", row.get("application_id"));
        out.put("userId", admin ? row.get("user_id") : null);
        out.put("displayName", row.get("display_name_snapshot"));
        out.put("motivation", row.get("motivation"));
        out.put("weeklyHours", row.get("weekly_hours"));
        out.put("status", row.get("status"));
        out.put("statusLabel", statusLabel(string(row.get("status"))));
        out.put("reviewComment", row.get("review_comment"));
        out.put("createdAt", row.get("created_at"));
        out.put("submittedAt", row.get("submitted_at"));
        out.put("reviewedAt", row.get("reviewed_at"));
        out.put("grantedAt", row.get("granted_at"));
        if (admin) {
            out.put("reviewerUserId", row.get("reviewer_user_id"));
            out.put("reviewerDisplayName", row.get("reviewer_display_name_snapshot"));
        }
        // 批准了但没授权时，让前端能明确显示「等服主授权」
        out.put("needsOwnerGrant", "APPROVED_PENDING_GRANT".equals(string(row.get("status"))));
        return out;
    }

    private String statusLabel(String status) {
        if (status == null) return "—";
        return switch (status) {
            case "DRAFT" -> "草稿";
            case "PENDING_REVIEW" -> "待审核";
            case "UNDER_REVIEW" -> "审核中";
            case "APPROVED_PENDING_GRANT" -> "已通过，待服主授权";
            case "ACTIVE" -> "已生效";
            case "REJECTED" -> "已驳回";
            case "WITHDRAWN" -> "已撤回";
            case "REVOKED" -> "已撤销";
            default -> status;
        };
    }

    private String requiredEnum(Map<String, Object> body, String key, Set<String> allowed) {
        String value = trim(string(body.get(key)));
        if (value == null || !allowed.contains(value)) {
            throw new ExamException(400, 40001, "invalid " + key);
        }
        return value;
    }

    private String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private Integer intOrNull(Object value) {
        if (value == null) return null;
        if (value instanceof Number number) return number.intValue();
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException exception) {
            throw new ExamException(400, 40001, "invalid number");
        }
    }

    private int intOr(String value, int fallback) {
        if (value == null || value.isBlank()) return fallback;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private Map<String, Object> ok(Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", 0);
        body.put("message", "success");
        body.put("data", data);
        return body;
    }
}

record ReviewerUser(String userId, String displayName, String role) {}
