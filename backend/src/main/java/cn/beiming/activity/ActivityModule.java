package cn.beiming.activity;

import cn.beiming.engagement.TrustedGatewayAuth;
import cn.beiming.engagement.persistence.ActivityPersistence;
import cn.beiming.engagement.persistence.IdempotencyFingerprintConflict;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

@Configuration
class ActivityEvidenceConfiguration {
    @Bean
    @ConditionalOnMissingBean
    ActivityFlowEvidenceRecorder activityFlowEvidenceRecorder(ActivityPersistence persistence, ActivityStore store) {
        return new PersistentActivityFlowEvidenceRecorder(persistence, store);
    }

    /**
     * 供 profile 的成员详情只读查询「这个账号参加过几次活动」。
     * 口径与活动结果统计一致：报名不含 CANCELED/REJECTED，按活动去重；到场看 CHECKED_IN；
     * 获奖按活动去重且排除已撤销。不写库、不返回活动明细。
     */
    @Bean
    @ConditionalOnMissingBean
    cn.beiming.core.ActivityParticipationLookup activityParticipationLookup(ActivityStore store) {
        return userId -> {
            if (userId == null || userId.isBlank()) {
                return cn.beiming.core.ActivityParticipationLookup.Participation.EMPTY;
            }
            java.util.Set<String> joined = new java.util.HashSet<>();
            int attended = 0;
            String last = null;
            for (ActivityRegistrationRecord registration : store.registrations.values()) {
                if (!userId.equals(registration.userId)) continue;
                if ("CANCELED".equals(registration.status) || "REJECTED".equals(registration.status)) continue;
                joined.add(registration.activityId);
                if ("CHECKED_IN".equals(registration.status) || registration.checkedInAt != null) {
                    attended++;
                }
                if (registration.createdAt != null && (last == null || registration.createdAt.compareTo(last) > 0)) {
                    last = registration.createdAt;
                }
            }
            java.util.Set<String> awarded = new java.util.HashSet<>();
            for (ActivityRewardRecord reward : store.rewards.values()) {
                if (!userId.equals(reward.userId) || reward.revokedAt != null) continue;
                awarded.add(reward.activityId);
            }
            return new cn.beiming.core.ActivityParticipationLookup.Participation(joined.size(), attended, awarded.size(), last);
        };
    }
}

@RestController
@RequestMapping("/api/v1/activity")
class ActivityController {
    private final ActivityStore store;
    private final ActivityAuth auth;
    private final ActivityProperties properties;
    private final ActivityFlowEvidenceRecorder evidenceRecorder;
    private final ActivityPersistence persistence;

    ActivityController(ActivityStore store, ActivityAuth auth, ActivityProperties properties,
                       ActivityFlowEvidenceRecorder evidenceRecorder, ActivityPersistence persistence) {
        this.store = store;
        this.auth = auth;
        this.properties = properties;
        this.evidenceRecorder = evidenceRecorder;
        this.persistence = persistence;
    }

    @GetMapping("/events")
    ResponseEntity<Map<String, Object>> publicEvents(HttpServletRequest request,
                                                     @RequestParam(defaultValue = "1") int page,
                                                     @RequestParam(defaultValue = "20") int pageSize,
                                                     @RequestParam(required = false) String keyword,
                                                     @RequestParam(required = false) String type,
                                                     @RequestParam(required = false) String sort) {
        validatePage(page, pageSize);
        validateSort(sort, "startAt_asc", "startAt_desc", "publishedAt_desc", "createdAt_desc");
        String eventType = validateEventType(type);
        List<Map<String, Object>> items = publicEventRecords()
                .filter(activity -> eventType == null || eventType.equals(activity.type))
                .filter(activity -> keyword == null || activity.title.contains(keyword) || activity.summary.contains(keyword))
                // 之前 validateSort 只校验不生效、固定按 createdAt 升序，sort=startAt_asc 传了等于没传。
                .sorted(publicEventOrder(sort))
                .map(ActivityRecord::publicView)
                .toList();
        return ok(request, page(items, page, pageSize));
    }

    @GetMapping("/events/{activityIdOrSlug}")
    ResponseEntity<Map<String, Object>> publicEvent(HttpServletRequest request, @PathVariable String activityIdOrSlug) {
        Optional<ActivityRecord> found = store.findActivity(activityIdOrSlug);
        ActivityRecord activity = found.filter(ActivityRecord::isPublicVisible)
                // 两种「看不了」分开：查无此活动 49600，存在但不在公开状态（下架/归档/删除/未发布）49623。
                .orElseThrow(() -> found.isPresent()
                        ? new ApiException(HttpStatus.NOT_FOUND, 49623, "activity is not published")
                        : new ApiException(HttpStatus.NOT_FOUND, 49600, "activity not found"));
        Map<String, Object> view = activity.publicView();
        // 相邻活动由后端按时间线算好：前端以前要再拉一页 100 条自己 findIndex，第 101 条之后就没法翻。
        List<ActivityRecord> timeline = publicEventRecords().sorted(startAtOrder()).toList();
        int index = -1;
        for (int i = 0; i < timeline.size(); i++) {
            if (timeline.get(i).activityId.equals(activity.activityId)) {
                index = i;
                break;
            }
        }
        view.put("prevEvent", index > 0 ? adjacentEventView(timeline.get(index - 1)) : null);
        view.put("nextEvent", index >= 0 && index + 1 < timeline.size() ? adjacentEventView(timeline.get(index + 1)) : null);
        return ok(request, view);
    }

    private Map<String, Object> adjacentEventView(ActivityRecord activity) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("activityId", activity.activityId);
        view.put("slug", activity.slug);
        view.put("title", activity.title);
        view.put("startAt", activity.startAt);
        return view;
    }

    @GetMapping("/events/{activityId}/result")
    ResponseEntity<Map<String, Object>> publicResult(HttpServletRequest request, @PathVariable String activityId) {
        ActivityRecord activity = store.requireActivity(activityId);
        ActivityResultRecord result = store.results.get(activity.activityId);
        if (!"RESULT_PUBLISHED".equals(activity.status) || result == null || !"PUBLISHED".equals(result.status)) {
            throw new ApiException(HttpStatus.NOT_FOUND, 49602, "activity result not found");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("result", result.view(store.participantTotal(activity.activityId), store.winnerTotal(activity.activityId)));
        data.put("rewards", store.rewards.values().stream()
                .filter(reward -> reward.activityId.equals(activity.activityId))
                .map(ActivityRewardRecord::publicView)
                .toList());
        return ok(request, data);
    }

    @GetMapping("/calendar-summary")
    ResponseEntity<Map<String, Object>> calendarSummary(HttpServletRequest request,
                                                        @RequestParam(required = false) String sort) {
        validateSort(sort, "startAt_asc", "startAt_desc");
        List<Map<String, Object>> items = store.activities.values().stream()
                .filter(ActivityRecord::isPublicVisible)
                .map(ActivityRecord::calendarSummary)
                .toList();
        return ok(request, Map.of("items", items));
    }

    @GetMapping("/me/registrations")
    ResponseEntity<Map<String, Object>> myRegistrations(HttpServletRequest request,
                                                        @RequestParam(defaultValue = "1") int page,
                                                        @RequestParam(defaultValue = "20") int pageSize) {
        Actor actor = auth.current(request);
        validatePage(page, pageSize);
        List<Map<String, Object>> items = store.registrations.values().stream()
                .filter(registration -> registration.userId.equals(actor.userId))
                .map(registration -> {
                    Map<String, Object> view = new LinkedHashMap<>(registration.currentUserView());
                    /*
                     * 带上活动摘要（2026-12-13）。报名字段只有 activityId，
                     * 用户在「我的报名」里看到一串 ID 是没法用的 —— 他要知道
                     * 自己报的是哪一场、几点开始。这里直接补在响应里，
                     * 而不是让前端按 activityId 再逐条拉详情（N+1）。
                     * 活动已删除时四个摘要给 null，报名记录本身照常返回。
                     */
                    ActivityRecord activity = store.activities.get(registration.activityId);
                    view.put("activityTitle", activity == null ? null : activity.title);
                    view.put("activityStartAt", activity == null ? null : activity.startAt);
                    view.put("activityEndAt", activity == null ? null : activity.endAt);
                    view.put("activityLocationText", activity == null ? null : activity.locationText);
                    view.put("activityStatus", activity == null ? null : activity.status);
                    return view;
                })
                .toList();
        return ok(request, page(items, page, pageSize));
    }

    @GetMapping("/me/registrations/{registrationId}")
    ResponseEntity<Map<String, Object>> myRegistration(HttpServletRequest request, @PathVariable String registrationId) {
        Actor actor = auth.current(request);
        ActivityRegistrationRecord registration = store.requireRegistration(registrationId);
        if (!registration.userId.equals(actor.userId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, 49601, "registration not found");
        }
        return ok(request, registration.currentUserView());
    }

    @PostMapping("/me/events/{activityId}/registrations")
    ResponseEntity<Map<String, Object>> register(HttpServletRequest request,
                                                 @PathVariable String activityId,
                                                 @RequestBody Map<String, Object> body) {
        Actor actor = auth.current(request);
        return idempotent(request, actor, body, () -> {
            if (properties.enabled() && "unavailable".equals(request.getHeader("X-Test-Profile-Mode"))) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, 49410, "profile unavailable");
            }
            if (number(body.get("guestCount"), 0) != 0) {
                throw new ApiException(HttpStatus.BAD_REQUEST, 40001, "guestCount is not supported");
            }
            ActivityRecord activity = store.requireActivity(activityId);
            if (!activity.isRegistrationOpen(currentInstant(request))) {
                throw new ApiException(HttpStatus.CONFLICT, 49612, "registration is not open");
            }
            if (activity.requiresMember() && actor.memberId == null) {
                throw new ApiException(HttpStatus.FORBIDDEN, 49620, "activity eligibility denied");
            }
            Optional<ActivityRegistrationRecord> existing = store.registrations.values().stream()
                    .filter(registration -> registration.activityId.equals(activity.activityId))
                    .filter(registration -> registration.userId.equals(actor.userId))
                    .filter(registration -> !List.of("CANCELED", "REJECTED").contains(registration.status))
                    .findFirst();
            if (existing.isPresent()) {
                throw new ApiException(HttpStatus.CONFLICT, 49614, "duplicate registration");
            }
            ensureAuditWritable(request);
            ActivityRegistrationRecord registration = store.createRegistration(activity, actor, body);
            store.audit("ACTIVITY_REGISTERED", activity.activityId, registration.registrationId, actor.userId, "SUCCESS");
            Map<String, Object> payload = registration.currentUserView();
            evidenceRecorder.recordRegistrationWrite(request, "ACTIVITY_REGISTERED", payload, HttpStatus.CREATED.value());
            return created(request, payload);
        });
    }

    @PostMapping("/me/registrations/{registrationId}/cancel")
    ResponseEntity<Map<String, Object>> cancelMine(HttpServletRequest request,
                                                   @PathVariable String registrationId,
                                                   @RequestBody Map<String, Object> body) {
        Actor actor = auth.current(request);
        return idempotent(request, actor, body, () -> {
            ActivityRegistrationRecord registration = store.requireRegistration(registrationId);
            if (!registration.userId.equals(actor.userId)) {
                throw new ApiException(HttpStatus.NOT_FOUND, 49601, "registration not found");
            }
            ActivityRecord activity = store.requireActivity(registration.activityId);
            if (List.of("RUNNING", "COMPLETED", "RESULT_PUBLISHED").contains(activity.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49611, "registration cannot be canceled");
            }
            ensureAuditWritable(request);
            store.cancelRegistration(registration, actor.userId);
            store.audit("ACTIVITY_REGISTRATION_CANCELED", activity.activityId, registration.registrationId, actor.userId, "SUCCESS");
            Map<String, Object> payload = registration.currentUserView();
            evidenceRecorder.recordRegistrationWrite(request, "ACTIVITY_REGISTRATION_CANCELED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @GetMapping("/me/events/{activityId}/check-in")
    ResponseEntity<Map<String, Object>> myCheckIn(HttpServletRequest request, @PathVariable String activityId) {
        Actor actor = auth.current(request);
        return ok(request, store.registrations.values().stream()
                .filter(registration -> registration.activityId.equals(activityId))
                .filter(registration -> registration.userId.equals(actor.userId))
                .findFirst()
                .map(ActivityRegistrationRecord::currentUserView)
                .orElse(null));
    }

    @GetMapping("/me/rewards")
    ResponseEntity<Map<String, Object>> myRewards(HttpServletRequest request,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int pageSize) {
        Actor actor = auth.current(request);
        validatePage(page, pageSize);
        List<Map<String, Object>> items = store.rewards.values().stream()
                .filter(reward -> reward.userId.equals(actor.userId))
                .map(ActivityRewardRecord::currentUserView)
                .toList();
        return ok(request, page(items, page, pageSize));
    }

    @GetMapping("/admin/events")
    ResponseEntity<Map<String, Object>> adminEvents(HttpServletRequest request,
                                                    @RequestParam(defaultValue = "1") int page,
                                                    @RequestParam(defaultValue = "20") int pageSize,
                                                    @RequestParam(required = false) String sort) {
        auth.requireStaff(request);
        validatePage(page, pageSize);
        validateSort(sort, "createdAt_desc", "updatedAt_desc", "startAt_asc", "startAt_desc");
        List<Map<String, Object>> items = store.activities.values().stream().map(ActivityRecord::adminView).toList();
        return ok(request, page(items, page, pageSize));
    }

    @GetMapping("/admin/events/{activityId}")
    ResponseEntity<Map<String, Object>> adminEvent(HttpServletRequest request, @PathVariable String activityId) {
        auth.requireStaff(request);
        ActivityRecord activity = store.requireActivity(activityId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("activity", activity.adminView());
        data.put("registrationsTotal", store.countRegistrations(activity.activityId));
        data.put("result", Optional.ofNullable(store.results.get(activity.activityId))
                .map(result -> result.view(store.participantTotal(activity.activityId), store.winnerTotal(activity.activityId)))
                .orElse(null));
        data.put("rewardsTotal", store.countRewards(activity.activityId));
        data.put("contributionCandidatesTotal", store.countCandidates(activity.activityId));
        data.put("dependencySummary", Map.of("profile", "TEST_STUB", "notification", "TEST_STUB"));
        return ok(request, data);
    }

    @PostMapping("/admin/events")
    ResponseEntity<Map<String, Object>> createEvent(HttpServletRequest request, @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            if (properties.enabled() && body.containsKey("linkedContentId") && "unavailable".equals(request.getHeader("X-Test-Content-Mode"))) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, 49440, "content unavailable");
            }
            ensureAuditWritable(request);
            ActivityRecord activity = store.createActivity(body, actor);
            if (List.of("ADMIN", "OWNER").contains(actor.role)) {
                // 后台创建入口 ADMIN/OWNER 就有发布权：跳过审核段直接 APPROVED，发布仍走 publish 一步。
                activity.status = "APPROVED";
                activity.reviewedAt = now();
            }
            store.audit("ACTIVITY_CREATED", activity.activityId, activity.activityId, actor.userId, "SUCCESS");
            Map<String, Object> payload = activity.adminView();
            evidenceRecorder.recordEventWrite(request, "ACTIVITY_CREATED", payload, HttpStatus.CREATED.value());
            return created(request, payload);
        });
    }

    @PatchMapping("/admin/events/{activityId}")
    ResponseEntity<Map<String, Object>> updateEvent(HttpServletRequest request,
                                                    @PathVariable String activityId,
                                                    @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            ActivityRecord activity = store.requireActivity(activityId);
            if (!List.of("DRAFT", "NEEDS_CHANGES", "REJECTED", "APPROVED").contains(activity.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49610, "activity state conflict");
            }
            store.validateEditableFields(activity, body);
            ensureAuditWritable(request);
            store.applyEditableFields(activity, body);
            activity.updatedAt = now();
            store.audit("ACTIVITY_UPDATED", activity.activityId, activity.activityId, actor.userId, "SUCCESS");
            Map<String, Object> payload = activity.adminView();
            evidenceRecorder.recordEventWrite(request, "ACTIVITY_UPDATED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PostMapping("/admin/events/{activityId}/submit")
    ResponseEntity<Map<String, Object>> submitEvent(HttpServletRequest request,
                                                    @PathVariable String activityId,
                                                    @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            ActivityRecord activity = store.requireActivity(activityId);
            if (!List.of("DRAFT", "NEEDS_CHANGES", "REJECTED").contains(activity.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49610, "activity state conflict");
            }
            ensureAuditWritable(request);
            activity.status = "PENDING_REVIEW";
            activity.submittedAt = now();
            store.audit("ACTIVITY_SUBMITTED", activity.activityId, activity.activityId, actor.userId, "SUCCESS");
            Map<String, Object> payload = activity.adminView();
            evidenceRecorder.recordEventWrite(request, "ACTIVITY_SUBMITTED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PatchMapping("/admin/events/{activityId}/approve")
    ResponseEntity<Map<String, Object>> approveEvent(HttpServletRequest request,
                                                     @PathVariable String activityId,
                                                     @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            ActivityRecord activity = store.requireActivity(activityId);
            denySelfReview(actor, activity);
            if (!List.of("PENDING_REVIEW", "NEEDS_CHANGES").contains(activity.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49610, "activity state conflict");
            }
            ensureAuditWritable(request);
            activity.status = "APPROVED";
            activity.reviewedAt = now();
            activity.notificationFailure = notificationFailure(request);
            store.audit("ACTIVITY_APPROVED", activity.activityId, activity.activityId, actor.userId, "SUCCESS");
            Map<String, Object> payload = activity.adminView();
            evidenceRecorder.recordEventWrite(request, "ACTIVITY_APPROVED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PatchMapping("/admin/events/{activityId}/reject")
    ResponseEntity<Map<String, Object>> rejectEvent(HttpServletRequest request,
                                                    @PathVariable String activityId,
                                                    @RequestBody Map<String, Object> body) {
        return reviewEvent(request, activityId, body, "REJECTED", "ACTIVITY_REJECTED");
    }

    @PatchMapping("/admin/events/{activityId}/request-changes")
    ResponseEntity<Map<String, Object>> requestChanges(HttpServletRequest request,
                                                       @PathVariable String activityId,
                                                       @RequestBody Map<String, Object> body) {
        return reviewEvent(request, activityId, body, "NEEDS_CHANGES", "ACTIVITY_CHANGES_REQUESTED");
    }

    @PatchMapping("/admin/events/{activityId}/publish")
    ResponseEntity<Map<String, Object>> publishEvent(HttpServletRequest request,
                                                     @PathVariable String activityId,
                                                     @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireAdmin(request);
        return idempotent(request, actor, body, () -> {
            ActivityRecord activity = store.requireActivity(activityId);
            if (!"APPROVED".equals(activity.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49610, "activity state conflict");
            }
            ensureAuditWritable(request);
            activity.status = "REGISTRATION_OPEN";
            activity.publishedAt = now();
            store.audit("ACTIVITY_PUBLISHED", activity.activityId, activity.activityId, actor.userId, "SUCCESS");
            Map<String, Object> payload = activity.adminView();
            evidenceRecorder.recordEventWrite(request, "ACTIVITY_PUBLISHED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PatchMapping("/admin/events/{activityId}/open-registration")
    ResponseEntity<Map<String, Object>> openRegistration(HttpServletRequest request,
                                                         @PathVariable String activityId,
                                                         @RequestBody Map<String, Object> body) {
        return transitionStaff(request, activityId, body, List.of("PUBLISHED", "REGISTRATION_CLOSED"), "REGISTRATION_OPEN", "ACTIVITY_REGISTRATION_OPENED");
    }

    @PatchMapping("/admin/events/{activityId}/close-registration")
    ResponseEntity<Map<String, Object>> closeRegistration(HttpServletRequest request,
                                                          @PathVariable String activityId,
                                                          @RequestBody Map<String, Object> body) {
        return transitionStaff(request, activityId, body, List.of("REGISTRATION_OPEN"), "REGISTRATION_CLOSED", "ACTIVITY_REGISTRATION_CLOSED");
    }

    @PatchMapping("/admin/events/{activityId}/start")
    ResponseEntity<Map<String, Object>> startEvent(HttpServletRequest request,
                                                   @PathVariable String activityId,
                                                   @RequestBody Map<String, Object> body) {
        return transitionStaff(request, activityId, body, List.of("PUBLISHED", "REGISTRATION_OPEN", "REGISTRATION_CLOSED"), "RUNNING", "ACTIVITY_STARTED");
    }

    @PatchMapping("/admin/events/{activityId}/complete")
    ResponseEntity<Map<String, Object>> completeEvent(HttpServletRequest request,
                                                      @PathVariable String activityId,
                                                      @RequestBody Map<String, Object> body) {
        return transitionStaff(request, activityId, body, List.of("RUNNING"), "COMPLETED", "ACTIVITY_COMPLETED");
    }

    @PatchMapping("/admin/events/{activityId}/offline")
    ResponseEntity<Map<String, Object>> offlineEvent(HttpServletRequest request,
                                                     @PathVariable String activityId,
                                                     @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireAdmin(request);
        return idempotent(request, actor, body, () -> {
            ActivityRecord activity = store.requireActivity(activityId);
            ensureAuditWritable(request);
            activity.status = "OFFLINE";
            activity.offlineAt = now();
            store.audit("ACTIVITY_OFFLINED", activity.activityId, activity.activityId, actor.userId, "SUCCESS");
            Map<String, Object> payload = activity.adminView();
            evidenceRecorder.recordEventWrite(request, "ACTIVITY_OFFLINED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PatchMapping("/admin/events/{activityId}/archive")
    ResponseEntity<Map<String, Object>> archiveEvent(HttpServletRequest request,
                                                     @PathVariable String activityId,
                                                     @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireAdmin(request);
        return idempotent(request, actor, body, () -> {
            ActivityRecord activity = store.requireActivity(activityId);
            ensureAuditWritable(request);
            activity.status = "ARCHIVED";
            activity.archivedAt = now();
            store.audit("ACTIVITY_ARCHIVED", activity.activityId, activity.activityId, actor.userId, "SUCCESS");
            Map<String, Object> payload = activity.adminView();
            evidenceRecorder.recordEventWrite(request, "ACTIVITY_ARCHIVED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PatchMapping("/admin/events/{activityId}/delete")
    ResponseEntity<Map<String, Object>> deleteEvent(HttpServletRequest request,
                                                    @PathVariable String activityId,
                                                    @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireAdmin(request);
        return idempotent(request, actor, body, () -> {
            requireConfirm(body, "DELETE_ACTIVITY_EVENT");
            ActivityRecord activity = store.requireActivity(activityId);
            ensureAuditWritable(request);
            activity.status = "DELETED";
            activity.deletedAt = now();
            store.audit("ACTIVITY_DELETED", activity.activityId, activity.activityId, actor.userId, "SUCCESS");
            Map<String, Object> payload = activity.adminView();
            evidenceRecorder.recordEventWrite(request, "ACTIVITY_DELETED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @GetMapping("/admin/events/{activityId}/registrations")
    ResponseEntity<Map<String, Object>> adminRegistrations(HttpServletRequest request,
                                                           @PathVariable String activityId,
                                                           @RequestParam(defaultValue = "1") int page,
                                                           @RequestParam(defaultValue = "20") int pageSize) {
        auth.requireStaff(request);
        validatePage(page, pageSize);
        store.requireActivity(activityId);
        List<Map<String, Object>> items = store.registrations.values().stream()
                .filter(registration -> registration.activityId.equals(activityId))
                .map(ActivityRegistrationRecord::adminView)
                .toList();
        return ok(request, page(items, page, pageSize));
    }

    @PatchMapping("/admin/registrations/{registrationId}/confirm")
    ResponseEntity<Map<String, Object>> confirmRegistration(HttpServletRequest request,
                                                            @PathVariable String registrationId,
                                                            @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            ActivityRegistrationRecord registration = store.requireRegistration(registrationId);
            ActivityRecord activity = store.requireActivity(registration.activityId);
            if (!List.of("SUBMITTED", "WAITLISTED").contains(registration.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49611, "registration state conflict");
            }
            if (!activity.hasConfirmedSlot()) {
                throw new ApiException(HttpStatus.CONFLICT, 49613, "activity capacity is full");
            }
            ensureAuditWritable(request);
            registration.status = "CONFIRMED";
            activity.confirmedCount++;
            if (registration.waitlistRank != null) {
                activity.waitlistedCount = Math.max(0, activity.waitlistedCount - 1);
            }
            registration.updatedAt = now();
            registration.notificationFailure = notificationFailure(request);
            store.audit("ACTIVITY_REGISTRATION_CONFIRMED", activity.activityId, registration.registrationId, actor.userId, "SUCCESS");
            Map<String, Object> payload = registration.adminView();
            evidenceRecorder.recordRegistrationWrite(request, "ACTIVITY_REGISTRATION_CONFIRMED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PatchMapping("/admin/registrations/{registrationId}/reject")
    ResponseEntity<Map<String, Object>> rejectRegistration(HttpServletRequest request,
                                                           @PathVariable String registrationId,
                                                           @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            ActivityRegistrationRecord registration = store.requireRegistration(registrationId);
            ActivityRecord activity = store.requireActivity(registration.activityId);
            if (!List.of("SUBMITTED", "WAITLISTED").contains(registration.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49611, "registration state conflict");
            }
            ensureAuditWritable(request);
            registration.status = "REJECTED";
            registration.updatedAt = now();
            registration.notificationFailure = notificationFailure(request);
            store.audit("ACTIVITY_REGISTRATION_REJECTED", activity.activityId, registration.registrationId, actor.userId, "SUCCESS");
            Map<String, Object> payload = registration.adminView();
            evidenceRecorder.recordRegistrationWrite(request, "ACTIVITY_REGISTRATION_REJECTED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PatchMapping("/admin/registrations/{registrationId}/promote")
    ResponseEntity<Map<String, Object>> promoteRegistration(HttpServletRequest request,
                                                            @PathVariable String registrationId,
                                                            @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            ActivityRegistrationRecord registration = store.requireRegistration(registrationId);
            ActivityRecord activity = store.requireActivity(registration.activityId);
            if (!"WAITLISTED".equals(registration.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49615, "registration is not waitlisted");
            }
            if (!activity.hasConfirmedSlot()) {
                throw new ApiException(HttpStatus.CONFLICT, 49613, "activity capacity is full");
            }
            ensureAuditWritable(request);
            registration.status = "CONFIRMED";
            registration.updatedAt = now();
            activity.confirmedCount++;
            activity.waitlistedCount = Math.max(0, activity.waitlistedCount - 1);
            registration.notificationFailure = notificationFailure(request);
            store.audit("ACTIVITY_WAITLIST_PROMOTED", activity.activityId, registration.registrationId, actor.userId, "SUCCESS");
            Map<String, Object> payload = registration.adminView();
            evidenceRecorder.recordRegistrationWrite(request, "ACTIVITY_WAITLIST_PROMOTED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PatchMapping("/admin/registrations/{registrationId}/cancel")
    ResponseEntity<Map<String, Object>> cancelRegistration(HttpServletRequest request,
                                                           @PathVariable String registrationId,
                                                           @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            ActivityRegistrationRecord registration = store.requireRegistration(registrationId);
            ensureAuditWritable(request);
            store.cancelRegistration(registration, actor.userId);
            store.audit("ACTIVITY_REGISTRATION_ADMIN_CANCELED", registration.activityId, registration.registrationId, actor.userId, "SUCCESS");
            Map<String, Object> payload = registration.adminView();
            evidenceRecorder.recordRegistrationWrite(request, "ACTIVITY_REGISTRATION_ADMIN_CANCELED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PatchMapping("/admin/registrations/{registrationId}/check-in")
    ResponseEntity<Map<String, Object>> checkIn(HttpServletRequest request,
                                                @PathVariable String registrationId,
                                                @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            ActivityRegistrationRecord registration = store.requireRegistration(registrationId);
            ActivityRecord activity = store.requireActivity(registration.activityId);
            if (!"CONFIRMED".equals(registration.status) && !"CHECKED_IN".equals(registration.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49611, "registration state conflict");
            }
            Instant current = currentInstant(request);
            if (!activity.isCheckInWindowOpen(current)) {
                throw new ApiException(HttpStatus.CONFLICT, 49618, "activity check-in window is closed");
            }
            ensureAuditWritable(request);
            if (!"CHECKED_IN".equals(registration.status)) {
                registration.status = "CHECKED_IN";
                registration.checkedInAt = current.toString();
                activity.checkedInCount++;
            }
            registration.updatedAt = now();
            registration.notificationFailure = notificationFailure(request);
            store.audit("ACTIVITY_REGISTRATION_CHECKED_IN", activity.activityId, registration.registrationId, actor.userId, "SUCCESS");
            Map<String, Object> payload = registration.adminView();
            evidenceRecorder.recordRegistrationWrite(request, "ACTIVITY_REGISTRATION_CHECKED_IN", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PatchMapping("/admin/registrations/{registrationId}/no-show")
    ResponseEntity<Map<String, Object>> noShow(HttpServletRequest request,
                                               @PathVariable String registrationId,
                                               @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            ActivityRegistrationRecord registration = store.requireRegistration(registrationId);
            ActivityRecord activity = store.requireActivity(registration.activityId);
            if (!"CONFIRMED".equals(registration.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49611, "registration state conflict");
            }
            ensureAuditWritable(request);
            registration.status = "NO_SHOW";
            registration.noShowAt = now();
            registration.updatedAt = now();
            activity.noShowCount++;
            store.audit("ACTIVITY_REGISTRATION_NO_SHOW", activity.activityId, registration.registrationId, actor.userId, "SUCCESS");
            Map<String, Object> payload = registration.adminView();
            evidenceRecorder.recordRegistrationWrite(request, "ACTIVITY_REGISTRATION_NO_SHOW", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PutMapping("/admin/events/{activityId}/result")
    ResponseEntity<Map<String, Object>> upsertResult(HttpServletRequest request,
                                                     @PathVariable String activityId,
                                                     @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            ActivityRecord activity = store.requireActivity(activityId);
            if (!List.of("COMPLETED", "RESULT_PUBLISHED").contains(activity.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49610, "activity state conflict");
            }
            ensureAuditWritable(request);
            ActivityResultRecord result = store.results.computeIfAbsent(activity.activityId, id -> new ActivityResultRecord("res-" + store.resultSeq.incrementAndGet(), activity.activityId));
            result.title = text(body, "title", "活动结果");
            result.summary = text(body, "summary", "活动完成");
            result.details = text(body, "details", "");
            result.updatedAt = now();
            store.audit("ACTIVITY_RESULT_UPSERTED", activity.activityId, result.resultId, actor.userId, "SUCCESS");
            Map<String, Object> payload = result.view(store.participantTotal(activity.activityId), store.winnerTotal(activity.activityId));
            evidenceRecorder.recordResultWrite(request, "ACTIVITY_RESULT_UPSERTED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PatchMapping("/admin/events/{activityId}/result/publish")
    ResponseEntity<Map<String, Object>> publishResult(HttpServletRequest request,
                                                      @PathVariable String activityId,
                                                      @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireAdmin(request);
        return idempotent(request, actor, body, () -> {
            ActivityRecord activity = store.requireActivity(activityId);
            ActivityResultRecord result = store.results.get(activity.activityId);
            if (result == null) {
                throw new ApiException(HttpStatus.NOT_FOUND, 49602, "result not found");
            }
            ensureAuditWritable(request);
            result.status = "PUBLISHED";
            result.publishedAt = now();
            activity.status = "RESULT_PUBLISHED";
            activity.updatedAt = now();
            store.audit("ACTIVITY_RESULT_PUBLISHED", activity.activityId, result.resultId, actor.userId, "SUCCESS");
            Map<String, Object> payload = result.view(store.participantTotal(activity.activityId), store.winnerTotal(activity.activityId));
            evidenceRecorder.recordResultWrite(request, "ACTIVITY_RESULT_PUBLISHED", payload, HttpStatus.OK.value());
            // 这一步同时改了活动状态（RESULT_PUBLISHED），只落结果行的话重启后活动会退回 COMPLETED。
            Map<String, Object> activityPayload = activity.adminView();
            activityPayload.put("snapshotType", "EVENT");
            evidenceRecorder.recordEventWrite(request, "ACTIVITY_RESULT_PUBLISHED", activityPayload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PostMapping("/admin/events/{activityId}/rewards")
    ResponseEntity<Map<String, Object>> createReward(HttpServletRequest request,
                                                     @PathVariable String activityId,
                                                     @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            ActivityRecord activity = store.requireActivity(activityId);
            ActivityRegistrationRecord registration = store.requireRegistration(text(body, "registrationId", ""));
            if (!registration.activityId.equals(activity.activityId) || !"CHECKED_IN".equals(registration.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49616, "reward state conflict");
            }
            ensureAuditWritable(request);
            ActivityRewardRecord reward = store.createReward(activity, registration, body);
            store.audit("ACTIVITY_REWARD_CREATED", activity.activityId, reward.rewardId, actor.userId, "SUCCESS");
            Map<String, Object> payload = reward.adminView();
            evidenceRecorder.recordRewardWrite(request, "ACTIVITY_REWARD_CREATED", payload, HttpStatus.CREATED.value());
            return created(request, payload);
        });
    }

    @PatchMapping("/admin/rewards/{rewardId}/issue")
    ResponseEntity<Map<String, Object>> issueReward(HttpServletRequest request,
                                                    @PathVariable String rewardId,
                                                    @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            ActivityRewardRecord reward = store.requireReward(rewardId);
            if (!List.of("PENDING_ISSUE", "ISSUED").contains(reward.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49616, "reward state conflict");
            }
            ensureAuditWritable(request);
            reward.status = "ISSUED";
            reward.issuedAt = now();
            reward.notificationFailure = notificationFailure(request);
            store.audit("ACTIVITY_REWARD_ISSUED", reward.activityId, reward.rewardId, actor.userId, "SUCCESS");
            Map<String, Object> payload = reward.adminView();
            evidenceRecorder.recordRewardWrite(request, "ACTIVITY_REWARD_ISSUED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PatchMapping("/admin/rewards/{rewardId}/revoke")
    ResponseEntity<Map<String, Object>> revokeReward(HttpServletRequest request,
                                                     @PathVariable String rewardId,
                                                     @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireAdmin(request);
        return idempotent(request, actor, body, () -> {
            requireConfirm(body, "REVOKE_ACTIVITY_REWARD");
            ActivityRewardRecord reward = store.requireReward(rewardId);
            ensureAuditWritable(request);
            reward.status = "REVOKED";
            reward.revokedAt = now();
            store.audit("ACTIVITY_REWARD_REVOKED", reward.activityId, reward.rewardId, actor.userId, "SUCCESS");
            Map<String, Object> payload = reward.adminView();
            evidenceRecorder.recordRewardWrite(request, "ACTIVITY_REWARD_REVOKED", payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    @PostMapping("/admin/events/{activityId}/contribution-candidates")
    ResponseEntity<Map<String, Object>> contributionCandidates(HttpServletRequest request,
                                                               @PathVariable String activityId,
                                                               @RequestBody Map<String, Object> body) {
        Actor actor = auth.requireAdmin(request);
        return idempotent(request, actor, body, () -> {
            ActivityRecord activity = store.requireActivity(activityId);
            if (!"RESULT_PUBLISHED".equals(activity.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49622, "contribution candidate is not allowed");
            }
            ensureAuditWritable(request);
            List<Map<String, Object>> created = new ArrayList<>();
            for (ActivityRewardRecord reward : store.rewards.values()) {
                if (reward.activityId.equals(activity.activityId) && "ISSUED".equals(reward.status)) {
                    ActivityContributionRecord candidate = store.createCandidate(activity, reward);
                    created.add(candidate.view());
                }
            }
            store.audit("ACTIVITY_CONTRIBUTION_CANDIDATES_CREATED", activity.activityId, activity.activityId, actor.userId, "SUCCESS");
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("activityId", activity.activityId);
            payload.put("items", created);
            payload.put("total", created.size());
            evidenceRecorder.recordCandidateWrite(request, "ACTIVITY_CONTRIBUTION_CANDIDATES_CREATED", payload, HttpStatus.CREATED.value());
            return created(request, payload);
        });
    }

    @GetMapping("/admin/audit-logs")
    ResponseEntity<Map<String, Object>> auditLogs(HttpServletRequest request,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int pageSize) {
        auth.requireAdmin(request);
        validatePage(page, pageSize);
        List<Map<String, Object>> items = store.audits.stream().map(ActivityAuditRecord::view).toList();
        return ok(request, page(items, page, pageSize));
    }

    @GetMapping("/admin/ops/summary")
    ResponseEntity<Map<String, Object>> opsSummary(HttpServletRequest request) {
        Actor actor = auth.requireStaff(request);
        Map<String, Object> counts = persistence.counts();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("service", "activity");
        data.put("port", 8132);
        data.put("legacyPort", 8113);
        data.put("storageMode", counts.getOrDefault("storageMode", "IN_MEMORY"));
        data.put("authMode", actor.authMode);
        data.put("actorUserId", actor.userId);
        data.put("profileMode", "TEST_STUB");
        data.put("notificationMode", "TEST_STUB");
        data.put("attendanceMode", "SKIPPED");
        data.put("communityMode", "TEST_STUB");
        data.put("contentMode", "TEST_STUB");
        data.put("resourceMode", "TEST_STUB");
        data.put("testControlsEnabled", properties.enabled());
        data.put("activitiesTotal", counts.getOrDefault("activitiesTotal", store.activities.size()));
        data.put("publishedActivitiesTotal", counts.getOrDefault("publishedActivitiesTotal", store.activities.values().stream().filter(ActivityRecord::isPublicVisible).count()));
        data.put("openRegistrationsTotal", counts.getOrDefault("openRegistrationsTotal", store.registrations.size()));
        data.put("waitlistedRegistrationsTotal", counts.getOrDefault("waitlistedRegistrationsTotal", store.registrations.values().stream().filter(registration -> "WAITLISTED".equals(registration.status)).count()));
        data.put("checkedInRegistrationsTotal", counts.getOrDefault("checkedInRegistrationsTotal", store.registrations.values().stream().filter(registration -> "CHECKED_IN".equals(registration.status)).count()));
        data.put("resultsPublishedTotal", counts.getOrDefault("resultsPublishedTotal", store.results.values().stream().filter(result -> "PUBLISHED".equals(result.status)).count()));
        data.put("rewardsTotal", counts.getOrDefault("rewardsTotal", store.rewards.size()));
        data.put("contributionCandidatesTotal", counts.getOrDefault("contributionCandidatesTotal", store.candidates.size()));
        data.put("auditsTotal", counts.getOrDefault("auditsTotal", store.audits.size()));
        data.put("idempotencyRecordsTotal", counts.getOrDefault("idempotencyRecordsTotal", store.idempotencyRecords.size()));
        data.put("lastAuditAt", store.audits.isEmpty() ? null : store.audits.get(store.audits.size() - 1).createdAt);
        data.put("productionGaps", List.of(
                "P1_IN_MEMORY_STORAGE",
                "P1_AUTH_STUB",
                "P1_PROFILE_STUB",
                "P1_NOTIFICATION_STUB",
                "P1_COMMUNITY_STUB",
                "P1_CONTENT_STUB",
                "P1_RESOURCE_STUB",
                "ATTENDANCE_CONTRIBUTION_NOT_CONNECTED",
                "CALENDAR_NOT_CONNECTED",
                "TEST_CONTROLS_DISABLED_OUTSIDE_TEST"
        ));
        return ok(request, data);
    }

    // 审核段只服务投稿：HELPER 不能审自己创建的活动（否则「提交→自批」等于免审）。
    // ADMIN/OWNER 有发布权，创建时已直落 APPROVED，不走这条。
    private void denySelfReview(Actor actor, ActivityRecord activity) {
        if ("HELPER".equals(actor.role) && Objects.equals(activity.createdBy, actor.userId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, 42001, "role denied");
        }
    }

    private ResponseEntity<Map<String, Object>> reviewEvent(HttpServletRequest request, String activityId, Map<String, Object> body, String status, String action) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            ActivityRecord activity = store.requireActivity(activityId);
            denySelfReview(actor, activity);
            if (!"PENDING_REVIEW".equals(activity.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49610, "activity state conflict");
            }
            ensureAuditWritable(request);
            activity.status = status;
            activity.reviewedAt = now();
            store.audit(action, activity.activityId, activity.activityId, actor.userId, "SUCCESS");
            Map<String, Object> payload = activity.adminView();
            evidenceRecorder.recordEventWrite(request, action, payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    private ResponseEntity<Map<String, Object>> transitionStaff(HttpServletRequest request, String activityId, Map<String, Object> body,
                                                                List<String> from, String to, String action) {
        Actor actor = auth.requireStaff(request);
        return idempotent(request, actor, body, () -> {
            ActivityRecord activity = store.requireActivity(activityId);
            if (!from.contains(activity.status)) {
                throw new ApiException(HttpStatus.CONFLICT, 49610, "activity state conflict");
            }
            ensureAuditWritable(request);
            activity.status = to;
            activity.updatedAt = now();
            store.audit(action, activity.activityId, activity.activityId, actor.userId, "SUCCESS");
            Map<String, Object> payload = activity.adminView();
            evidenceRecorder.recordEventWrite(request, action, payload, HttpStatus.OK.value());
            return ok(request, payload);
        });
    }

    private Map<String, Object> notificationFailure(HttpServletRequest request) {
        if (properties.enabled() && "unavailable".equals(request.getHeader("X-Test-Notification-Mode"))) {
            return Map.of(
                    "status", "FAILED",
                    "failureCode", "49420",
                    "failureType", "UNAVAILABLE",
                    "failureReason", "notification unavailable",
                    "failedAt", now()
            );
        }
        return null;
    }

    private void validatePage(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, 40002, "invalid pagination");
        }
    }

    private void validateSort(String sort, String... allowed) {
        if (sort == null || sort.isBlank()) {
            return;
        }
        if (List.of(allowed).contains(sort)) {
            return;
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, 40003, "invalid sort");
    }

    /** 与 ActivityRecord 的 type 取值保持同一套；不认识的类型直接 400，别静默返回空列表。 */
    private String validateEventType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        String normalized = type.trim().toUpperCase(Locale.ROOT);
        if (!List.of("BUILD", "REDSTONE", "PVE", "PVP", "COMMUNITY", "MAINTENANCE", "OTHER").contains(normalized)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, 40001, "invalid type");
        }
        return normalized;
    }

    /** 公开可见的活动集合：列表、相邻活动两处必须同口径，抽出来免得哪天只改了一边。 */
    private java.util.stream.Stream<ActivityRecord> publicEventRecords() {
        return store.activities.values().stream().filter(ActivityRecord::isPublicVisible);
    }

    /** 时间线顺序：startAt 升序，同一时刻按 createdAt 升序兜底，保证顺序稳定可比。 */
    private Comparator<ActivityRecord> startAtOrder() {
        return Comparator.comparing((ActivityRecord activity) -> activity.startAt == null ? "" : activity.startAt)
                .thenComparing(activity -> activity.createdAt == null ? "" : activity.createdAt);
    }

    private Comparator<ActivityRecord> publicEventOrder(String sort) {
        String key = sort == null || sort.isBlank() ? "createdAt_desc" : sort;
        return switch (key) {
            case "startAt_asc" -> startAtOrder();
            case "startAt_desc" -> startAtOrder().reversed();
            case "publishedAt_desc" -> Comparator
                    .comparing((ActivityRecord activity) -> activity.publishedAt == null ? "" : activity.publishedAt,
                            Comparator.reverseOrder())
                    .thenComparing(activity -> activity.createdAt == null ? "" : activity.createdAt, Comparator.reverseOrder());
            default -> Comparator.comparing((ActivityRecord activity) -> activity.createdAt == null ? "" : activity.createdAt,
                    Comparator.reverseOrder());
        };
    }

    private void validateIdempotency(Map<String, Object> body) {
        Object key = body == null ? null : body.get("idempotencyKey");
        if (key != null && (key.toString().length() < 8 || key.toString().length() > 80)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, 40001, "invalid idempotencyKey");
        }
    }

    private void ensureAuditWritable(HttpServletRequest request) {
        if (properties.enabled() && "true".equals(request.getHeader("X-Test-Fail-Audit"))) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, 54601, "activity audit failed");
        }
    }

    private ResponseEntity<Map<String, Object>> idempotent(HttpServletRequest request,
                                                           Actor actor,
                                                           Map<String, Object> body,
                                                           Supplier<ResponseEntity<Map<String, Object>>> action) {
        validateIdempotency(body);
        String idempotencyKey = idempotencyKey(body);
        request.setAttribute("activity.actorUserId", actor.userId);
        request.setAttribute("activity.actorRole", actor.role);
        request.setAttribute("activity.idempotencyKey", idempotencyKey);
        request.setAttribute("activity.fingerprint", store.fingerprint(body));
        request.setAttribute("activity.reason", Objects.toString(body == null ? null : body.get("reason"), null));
        request.setAttribute("activity.scope", scopeFor(request));
        if (idempotencyKey == null) {
            return action.get();
        }
        String scope = request.getAttribute("activity.scope").toString();
        String storageKey = IdempotencyScope.memoryKey(actor.userId, scope, idempotencyKey);
        String fingerprint = request.getAttribute("activity.fingerprint").toString();
        synchronized (store) {
            ActivityIdempotencyRecord existing = store.idempotencyRecords.get(storageKey);
            // 重放/冲突一律先由库裁决：内存命中时两个进程可能已经各写一遍（ON CONFLICT DO NOTHING 会静默吞掉第二份），
            // 而库是唯一的事实来源。库里有记录就按库返回，指纹不一致则冲突。
            Map<String, Object> persisted;
            try {
                persisted = persistence.replay(actor.userId, scope, idempotencyKey, fingerprint);
            } catch (IdempotencyFingerprintConflict conflict) {
                throw new ApiException(HttpStatus.CONFLICT, 49617, "idempotency key conflict");
            }
            if (persisted != null) {
                existing = new ActivityIdempotencyRecord(fingerprint, 200, 0, "success", persisted);
                store.idempotencyRecords.put(storageKey, existing);
            }
            if (existing != null) {
                if (!Objects.equals(existing.fingerprint(), fingerprint)) {
                    throw new ApiException(HttpStatus.CONFLICT, 49617, "idempotency key conflict");
                }
                return response(request, HttpStatus.valueOf(existing.status()), existing.code(), existing.message(), existing.data());
            }
            ResponseEntity<Map<String, Object>> result = action.get();
            Map<String, Object> resultBody = Objects.requireNonNull(result.getBody());
            store.idempotencyRecords.put(storageKey, new ActivityIdempotencyRecord(
                    fingerprint,
                    result.getStatusCode().value(),
                    ((Number) resultBody.get("code")).intValue(),
                    resultBody.get("message").toString(),
                    resultBody.get("data")
            ));
            return result;
        }
    }

    private String idempotencyKey(Map<String, Object> body) {
        Object value = body == null ? null : body.get("idempotencyKey");
        if (value == null || value.toString().isBlank()) {
            return null;
        }
        return value.toString();
    }

    private void requireConfirm(Map<String, Object> body, String expected) {
        validateIdempotency(body);
        if (!expected.equals(text(body, "confirmText", ""))) {
            throw new ApiException(HttpStatus.FORBIDDEN, 42003, "confirmation required");
        }
    }

    private String scopeFor(HttpServletRequest request) {
        String method = request.getMethod();
        String path = request.getRequestURI();
        if ("POST".equals(method) && "/api/v1/activity/admin/events".equals(path)) return "activity.event.create";
        if ("PATCH".equals(method) && path.matches("/api/v1/activity/admin/events/[^/]+")) return "activity.event.update";
        if ("POST".equals(method) && path.matches("/api/v1/activity/admin/events/[^/]+/submit")) return "activity.event.submit";
        if ("PATCH".equals(method) && path.matches("/api/v1/activity/admin/events/[^/]+/(approve|reject|request-changes|publish|open-registration|close-registration|start|complete|offline|archive|delete)")) return "activity.event.transition";
        if ("POST".equals(method) && path.matches("/api/v1/activity/me/events/[^/]+/registrations")) return "activity.registration.create";
        if ("POST".equals(method) && path.matches("/api/v1/activity/me/registrations/[^/]+/cancel")) return "activity.registration.cancel";
        if ("PATCH".equals(method) && path.matches("/api/v1/activity/admin/registrations/[^/]+/(confirm|reject|promote|cancel|check-in|no-show)")) return "activity.registration.transition";
        if ("PUT".equals(method) && path.matches("/api/v1/activity/admin/events/[^/]+/result")) return "activity.result.upsert";
        if ("PATCH".equals(method) && path.matches("/api/v1/activity/admin/events/[^/]+/result/publish")) return "activity.result.publish";
        if ("POST".equals(method) && path.matches("/api/v1/activity/admin/events/[^/]+/rewards")) return "activity.reward.create";
        if ("PATCH".equals(method) && path.matches("/api/v1/activity/admin/rewards/[^/]+/(issue|revoke)")) return "activity.reward.transition";
        if ("POST".equals(method) && path.matches("/api/v1/activity/admin/events/[^/]+/contribution-candidates")) return "activity.contribution-candidates.create";
        return "activity.write";
    }

    private <T> Map<String, Object> page(List<T> items, int page, int pageSize) {
        int from = Math.min((page - 1) * pageSize, items.size());
        int to = Math.min(from + pageSize, items.size());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items.subList(from, to));
        data.put("page", page);
        data.put("pageSize", pageSize);
        data.put("total", items.size());
        return data;
    }

    private ResponseEntity<Map<String, Object>> ok(HttpServletRequest request, Object data) {
        return response(request, HttpStatus.OK, 0, "success", data);
    }

    private ResponseEntity<Map<String, Object>> created(HttpServletRequest request, Object data) {
        return response(request, HttpStatus.CREATED, 0, "success", data);
    }

    private ResponseEntity<Map<String, Object>> response(HttpServletRequest request, HttpStatus status, int code, String message, Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        body.put("data", data);
        body.put("requestId", request.getAttribute("requestId"));
        return ResponseEntity.status(status).body(body);
    }

    private String text(Map<String, Object> body, String key, String fallback) {
        Object value = body == null ? null : body.get(key);
        return value == null ? fallback : value.toString();
    }

    private int number(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return fallback;
        }
        return Integer.parseInt(value.toString());
    }

    private String now() {
        return Instant.now().toString();
    }

    private Instant currentInstant(HttpServletRequest request) {
        String testNow = request.getHeader("X-Test-Now");
        if (properties.enabled() && testNow != null && !testNow.isBlank()) {
            return Instant.parse(testNow);
        }
        return Instant.now();
    }
}

@Service
class ActivityStore {
    final Map<String, ActivityRecord> activities = new ConcurrentHashMap<>();
    final Map<String, ActivityRegistrationRecord> registrations = new ConcurrentHashMap<>();
    final Map<String, ActivityResultRecord> results = new ConcurrentHashMap<>();
    final Map<String, ActivityRewardRecord> rewards = new ConcurrentHashMap<>();
    final Map<String, ActivityContributionRecord> candidates = new ConcurrentHashMap<>();
    final List<ActivityAuditRecord> audits = new ArrayList<>();
    final Map<String, ActivityIdempotencyRecord> idempotencyRecords = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper = new ObjectMapper();
    final AtomicInteger activitySeq = new AtomicInteger();
    final AtomicInteger registrationSeq = new AtomicInteger();
    final AtomicInteger resultSeq = new AtomicInteger();
    final AtomicInteger rewardSeq = new AtomicInteger();
    final AtomicInteger candidateSeq = new AtomicInteger();
    final AtomicInteger auditSeq = new AtomicInteger();
    private final ActivityPersistence persistence;

    ActivityStore(ActivityPersistence persistence) {
        this.persistence = persistence;
    }

    /** sitemap 用：公开可见活动的稳定列表。 */
    java.util.List<cn.beiming.core.SiteEntry> siteEntries() {
        java.util.List<cn.beiming.core.SiteEntry> rows = new java.util.ArrayList<>();
        for (ActivityRecord activity : activities.values()) {
            if (!activity.isPublicVisible()) continue;
            String lastmod = activity.updatedAt == null ? activity.startAt : activity.updatedAt;
            rows.add(new cn.beiming.core.SiteEntry("/activities/" + activity.activityId, activity.title, activity.summary, lastmod, "activity"));
        }
        return rows;
    }

    /**
     * 站内搜索用：公开活动的可检索文档（2026-14 补）。
     * 过滤口径必须与 {@link #siteEntries()} 同源 —— 搜到的东西点进去 404 比搜不到更糟。
     * 正文用 description 进 extra，标题/summary 之外还能命中活动详情里的词。
     */
    java.util.List<java.util.Map<String, Object>> indexDocs() {
        java.util.List<java.util.Map<String, Object>> docs = new java.util.ArrayList<>();
        for (ActivityRecord activity : activities.values()) {
            if (!activity.isPublicVisible()) continue;
            java.util.LinkedHashMap<String, Object> doc = new java.util.LinkedHashMap<>();
            doc.put("id", activity.activityId);
            doc.put("kind", "activity");
            doc.put("title", activity.title);
            doc.put("slug", activity.slug);
            doc.put("summary", activity.summary);
            doc.put("body", activity.description);
            doc.put("type", activity.type);
            doc.put("status", activity.status);
            doc.put("updatedAt", activity.updatedAt == null ? activity.startAt : activity.updatedAt);
            docs.add(doc);
        }
        return docs;
    }

    @PostConstruct
    void postConstruct() {
        seed();
        hydrate();
    }

    void seed() {
        ActivityRecord seed = new ActivityRecord("act-seed-open", "seed-open", "北冥公开活动", "公开活动摘要", "公开活动描述");
        seed.status = "REGISTRATION_OPEN";
        seed.publishedAt = Instant.now().toString();
        activities.put(seed.activityId, seed);
    }

    Optional<ActivityRecord> findActivity(String idOrSlug) {
        ActivityRecord direct = activities.get(idOrSlug);
        if (direct != null) {
            return Optional.of(direct);
        }
        return activities.values().stream().filter(activity -> activity.slug.equals(idOrSlug)).findFirst();
    }

    ActivityRecord requireActivity(String activityId) {
        return findActivity(activityId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, 49600, "activity not found"));
    }

    /**
     * 有效参与人数：确认报名、已签到、未到都算真正占过名额的人；候补和已取消/被拒不算。
     * 之前结果里的 participantTotal 是写死的 1，跟报名表完全没关系。
     */
    int participantTotal(String activityId) {
        return (int) registrations.values().stream()
                .filter(registration -> registration.activityId.equals(activityId))
                .filter(registration -> List.of("CONFIRMED", "CHECKED_IN", "NO_SHOW").contains(registration.status))
                .count();
    }

    /** 获奖人数：未被撤销的奖励按用户去重。奖励还停在 PENDING_ISSUE 也算获奖，只是还没发。 */
    int winnerTotal(String activityId) {
        return (int) rewards.values().stream()
                .filter(reward -> reward.activityId.equals(activityId))
                .filter(reward -> !"REVOKED".equals(reward.status))
                .map(reward -> reward.userId)
                .distinct()
                .count();
    }

    ActivityRegistrationRecord requireRegistration(String registrationId) {
        ActivityRegistrationRecord registration = registrations.get(registrationId);
        if (registration == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, 49601, "registration not found");
        }
        return registration;
    }

    ActivityRewardRecord requireReward(String rewardId) {
        ActivityRewardRecord reward = rewards.get(rewardId);
        if (reward == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, 49603, "reward not found");
        }
        return reward;
    }

    ActivityRecord createActivity(Map<String, Object> body, Actor actor) {
        String slug = text(body, "slug", "activity-" + activitySeq.incrementAndGet());
        if (activities.values().stream().anyMatch(activity -> activity.slug.equals(slug))) {
            throw new ApiException(HttpStatus.CONFLICT, 49619, "activity slug exists");
        }
        // 没传时间时按「现在 +1h / +3h」兜底。写死 2026-06-01 会让新建活动一创建就是过去时，
        // 报名窗口、排序、状态机全跟着错。
        Instant defaultStart = Instant.now().plusSeconds(3600);
        Instant start = Instant.parse(text(body, "startAt", defaultStart.toString()));
        Instant end = Instant.parse(text(body, "endAt", defaultStart.plusSeconds(7200).toString()));
        if (!end.isAfter(start)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, 40001, "invalid activity time");
        }
        String registrationOpenAt = text(body, "registrationOpenAt", null);
        String registrationCloseAt = text(body, "registrationCloseAt", null);
        if (registrationCloseAt != null && Instant.parse(registrationCloseAt).isAfter(start)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, 40001, "invalid registration close time");
        }
        if (registrationOpenAt != null && registrationCloseAt != null && Instant.parse(registrationOpenAt).isAfter(Instant.parse(registrationCloseAt))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, 40001, "invalid registration open time");
        }
        int capacity = number(body.get("capacity"), 10);
        int waitlistCapacity = number(body.get("waitlistCapacity"), 0);
        if (capacity < 1 || waitlistCapacity < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, 40001, "invalid activity capacity");
        }
        String id = "act-" + activitySeq.incrementAndGet();
        ActivityRecord activity = new ActivityRecord(id, slug, text(body, "title", "北冥活动"), text(body, "summary", "活动摘要"), text(body, "description", "活动描述"));
        activity.type = text(body, "type", "BUILD");
        activity.visibility = text(body, "visibility", "PUBLIC");
        activity.registrationPolicy = text(body, "registrationPolicy", "OPEN");
        activity.startAt = start.toString();
        activity.endAt = end.toString();
        activity.registrationOpenAt = registrationOpenAt;
        activity.registrationCloseAt = registrationCloseAt;
        activity.capacity = capacity;
        activity.waitlistCapacity = waitlistCapacity;
        activity.locationText = text(body, "locationText", null);
        activity.coverImageUrl = text(body, "coverImageUrl", null);
        activity.createdBy = actor.userId;
        activities.put(id, activity);
        return activity;
    }

    void applyEditableFields(ActivityRecord activity, Map<String, Object> body) {
        if (body.containsKey("title")) activity.title = text(body, "title", activity.title);
        if (body.containsKey("summary")) activity.summary = text(body, "summary", activity.summary);
        if (body.containsKey("description")) activity.description = text(body, "description", activity.description);
        if (body.containsKey("startAt")) activity.startAt = text(body, "startAt", activity.startAt);
        if (body.containsKey("endAt")) activity.endAt = text(body, "endAt", activity.endAt);
        if (body.containsKey("registrationOpenAt")) activity.registrationOpenAt = text(body, "registrationOpenAt", activity.registrationOpenAt);
        if (body.containsKey("registrationCloseAt")) activity.registrationCloseAt = text(body, "registrationCloseAt", activity.registrationCloseAt);
        if (body.containsKey("capacity")) activity.capacity = number(body.get("capacity"), activity.capacity);
        if (body.containsKey("waitlistCapacity")) activity.waitlistCapacity = number(body.get("waitlistCapacity"), activity.waitlistCapacity);
    }

    void validateEditableFields(ActivityRecord activity, Map<String, Object> body) {
        String startAt = body.containsKey("startAt") ? text(body, "startAt", activity.startAt) : activity.startAt;
        String endAt = body.containsKey("endAt") ? text(body, "endAt", activity.endAt) : activity.endAt;
        String registrationOpenAt = body.containsKey("registrationOpenAt") ? text(body, "registrationOpenAt", activity.registrationOpenAt) : activity.registrationOpenAt;
        String registrationCloseAt = body.containsKey("registrationCloseAt") ? text(body, "registrationCloseAt", activity.registrationCloseAt) : activity.registrationCloseAt;
        int capacity = body.containsKey("capacity") ? number(body.get("capacity"), activity.capacity) : activity.capacity;
        int waitlistCapacity = body.containsKey("waitlistCapacity") ? number(body.get("waitlistCapacity"), activity.waitlistCapacity) : activity.waitlistCapacity;
        Instant start = Instant.parse(startAt);
        Instant end = Instant.parse(endAt);
        if (!end.isAfter(start)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, 40001, "invalid activity time");
        }
        if (registrationCloseAt != null && Instant.parse(registrationCloseAt).isAfter(start)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, 40001, "invalid registration close time");
        }
        if (registrationOpenAt != null && registrationCloseAt != null && Instant.parse(registrationOpenAt).isAfter(Instant.parse(registrationCloseAt))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, 40001, "invalid registration open time");
        }
        if (capacity < 1 || waitlistCapacity < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, 40001, "invalid activity capacity");
        }
    }

    ActivityRegistrationRecord createRegistration(ActivityRecord activity, Actor actor, Map<String, Object> body) {
        String id = "areg-" + registrationSeq.incrementAndGet();
        ActivityRegistrationRecord registration = new ActivityRegistrationRecord(id, activity.activityId, actor);
        if ("APPROVAL_REQUIRED".equals(activity.registrationPolicy)) {
            registration.status = "SUBMITTED";
        } else if (activity.hasConfirmedSlot()) {
            registration.status = "CONFIRMED";
            activity.confirmedCount++;
        } else if (activity.hasWaitlistSlot()) {
            registration.status = "WAITLISTED";
            registration.waitlistRank = activity.waitlistedCount + 1;
            activity.waitlistedCount++;
        } else {
            throw new ApiException(HttpStatus.CONFLICT, 49613, "activity capacity is full");
        }
        registrations.put(id, registration);
        return registration;
    }

    void cancelRegistration(ActivityRegistrationRecord registration, String actorUserId) {
        ActivityRecord activity = requireActivity(registration.activityId);
        if (!List.of("SUBMITTED", "CONFIRMED", "WAITLISTED").contains(registration.status)) {
            throw new ApiException(HttpStatus.CONFLICT, 49611, "registration state conflict");
        }
        if ("CONFIRMED".equals(registration.status)) {
            activity.confirmedCount = Math.max(0, activity.confirmedCount - 1);
        }
        if ("WAITLISTED".equals(registration.status)) {
            activity.waitlistedCount = Math.max(0, activity.waitlistedCount - 1);
        }
        registration.status = "CANCELED";
        registration.canceledAt = Instant.now().toString();
        registration.updatedAt = Instant.now().toString();
    }

    ActivityRewardRecord createReward(ActivityRecord activity, ActivityRegistrationRecord registration, Map<String, Object> body) {
        String id = "arwd-" + rewardSeq.incrementAndGet();
        ActivityRewardRecord reward = new ActivityRewardRecord(id, activity.activityId, registration, body);
        rewards.put(id, reward);
        return reward;
    }

    ActivityContributionRecord createCandidate(ActivityRecord activity, ActivityRewardRecord reward) {
        String id = "acand-" + candidateSeq.incrementAndGet();
        ActivityContributionRecord candidate = new ActivityContributionRecord(id, activity.activityId, reward);
        candidates.put(id, candidate);
        return candidate;
    }

    int countRegistrations(String activityId) {
        return (int) registrations.values().stream().filter(registration -> registration.activityId.equals(activityId)).count();
    }

    int countRewards(String activityId) {
        return (int) rewards.values().stream().filter(reward -> reward.activityId.equals(activityId)).count();
    }

    int countCandidates(String activityId) {
        return (int) candidates.values().stream().filter(candidate -> candidate.activityId.equals(activityId)).count();
    }

    void audit(String action, String activityId, String targetId, String actorUserId, String result) {
        ActivityAuditRecord record = new ActivityAuditRecord("aaud-" + auditSeq.incrementAndGet(), action, activityId,
                targetId, actorUserId, result);
        audits.add(record);
        // 让持久化层拿到这条审计的内存 ID 与活动归属：app_audit_logs 里没有这两列，
        // 不写进 params_summary 就永远读不回 aaud-<n>，重启后 auditSeq 会从 0 重新数。
        pendingAudit = record;
    }

    private ActivityAuditRecord pendingAudit;

    ActivityAuditRecord takePendingAudit() {
        ActivityAuditRecord record = pendingAudit;
        pendingAudit = null;
        return record;
    }

    /**
     * 从库覆盖式回读五张业务表 + 审计 + 幂等记录到内存，并推进各自主键序号。
     *
     * <p>覆盖式而非合并：库里有行就以库为准整体替换，否则已 ARCHIVED / DELETED 的记录会在重启后复活。
     * 读回为空（内存模式或空库）时保留原内存状态，种子活动因此只在全新库首次启动时存在。
     */
    synchronized void hydrate() {
        List<Map<String, Object>> storedActivities = persistence.loadActivities();
        if (storedActivities != null && !storedActivities.isEmpty()) {
            Map<String, ActivityRecord> loaded = new LinkedHashMap<>();
            for (Map<String, Object> row : storedActivities) {
                ActivityRecord activity = activityFromRow(row);
                if (activity != null) loaded.put(activity.activityId, activity);
            }
            if (!loaded.isEmpty()) {
                activities.clear();
                activities.putAll(loaded);
            }
        }

        List<Map<String, Object>> storedRegistrations = persistence.loadRegistrations();
        if (storedRegistrations != null && !storedRegistrations.isEmpty()) {
            Map<String, ActivityRegistrationRecord> loaded = new LinkedHashMap<>();
            for (Map<String, Object> row : storedRegistrations) {
                ActivityRegistrationRecord registration = registrationFromRow(row);
                if (registration != null) loaded.put(registration.registrationId, registration);
            }
            if (!loaded.isEmpty()) {
                registrations.clear();
                registrations.putAll(loaded);
            }
        }

        List<Map<String, Object>> storedResults = persistence.loadResults();
        if (storedResults != null && !storedResults.isEmpty()) {
            Map<String, ActivityResultRecord> loaded = new LinkedHashMap<>();
            for (Map<String, Object> row : storedResults) {
                ActivityResultRecord result = resultFromRow(row);
                if (result != null) loaded.put(result.activityId, result);
            }
            if (!loaded.isEmpty()) {
                results.clear();
                results.putAll(loaded);
            }
        }

        List<Map<String, Object>> storedRewards = persistence.loadRewards();
        if (storedRewards != null && !storedRewards.isEmpty()) {
            Map<String, ActivityRewardRecord> loaded = new LinkedHashMap<>();
            for (Map<String, Object> row : storedRewards) {
                ActivityRewardRecord reward = rewardFromRow(row);
                if (reward != null) loaded.put(reward.rewardId, reward);
            }
            if (!loaded.isEmpty()) {
                rewards.clear();
                rewards.putAll(loaded);
            }
        }

        List<Map<String, Object>> storedCandidates = persistence.loadCandidates();
        if (storedCandidates != null && !storedCandidates.isEmpty()) {
            Map<String, ActivityContributionRecord> loaded = new LinkedHashMap<>();
            for (Map<String, Object> row : storedCandidates) {
                ActivityContributionRecord candidate = candidateFromRow(row);
                if (candidate != null) loaded.put(candidate.candidateId, candidate);
            }
            if (!loaded.isEmpty()) {
                candidates.clear();
                candidates.putAll(loaded);
            }
        }

        // 审计：GET /admin/audit-logs 与 ops summary 直接读这个内存列表，不回读重启后就是空的。
        List<Map<String, Object>> storedAudits = persistence.loadAudits();
        if (storedAudits != null && !storedAudits.isEmpty()) {
            List<ActivityAuditRecord> loaded = new ArrayList<>();
            for (Map<String, Object> row : storedAudits) {
                ActivityAuditRecord audit = auditFromRow(row);
                if (audit != null) loaded.add(audit);
            }
            if (!loaded.isEmpty()) {
                audits.clear();
                audits.addAll(loaded);
                // 库里没有 activity_id 列，target_id 又是异构的（活动/报名/结果/奖励/候选都有），
                // 按 targetId 在已回读的四张表里反查归属，找不到才保持 null。
                for (ActivityAuditRecord audit : audits) {
                    if (audit.activityId != null || audit.targetId == null) continue;
                    String owner = activityIdOf(audit.targetId);
                    if (owner != null) audit.activityId = owner;
                }
            }
        }

        // 幂等：写接口的重放判定直接读这个内存 map，不回读重启后同键重放会重新执行业务。
        List<Map<String, Object>> storedIdempotency = persistence.loadIdempotencyRecords();
        if (storedIdempotency != null && !storedIdempotency.isEmpty()) {
            Map<String, ActivityIdempotencyRecord> loaded = new LinkedHashMap<>();
            for (Map<String, Object> row : storedIdempotency) {
                String actorUserId = text(row, "actorUserId", null);
                String scope = text(row, "scope", null);
                String key = text(row, "idempotencyKey", null);
                if (actorUserId == null || scope == null || key == null) continue;
                ActivityIdempotencyRecord record = idempotencyFromRow(row);
                if (record != null) loaded.put(IdempotencyScope.memoryKey(actorUserId, scope, key), record);
            }
            if (!loaded.isEmpty()) {
                idempotencyRecords.clear();
                idempotencyRecords.putAll(loaded);
            }
        }

        advanceSeqs();
    }

    /**
     * 把五个业务序号与审计序号抬到已读回记录的最大号之上。
     *
     * <p>不推进的话重启后新建的 {@code act-1} 会撞库里已有的同号主键
     * （whitelist、attendance、community 都踩过这个坑）。
     */
    private void advanceSeqs() {
        int maxActivity = activitySeq.get();
        for (String id : activities.keySet()) maxActivity = Math.max(maxActivity, numericSuffix(id));
        activitySeq.set(maxActivity);

        int maxRegistration = registrationSeq.get();
        for (String id : registrations.keySet()) maxRegistration = Math.max(maxRegistration, numericSuffix(id));
        registrationSeq.set(maxRegistration);

        int maxResult = resultSeq.get();
        for (String id : results.keySet()) maxResult = Math.max(maxResult, numericSuffix(id));
        resultSeq.set(maxResult);

        int maxReward = rewardSeq.get();
        for (String id : rewards.keySet()) maxReward = Math.max(maxReward, numericSuffix(id));
        rewardSeq.set(maxReward);

        int maxCandidate = candidateSeq.get();
        for (String id : candidates.keySet()) maxCandidate = Math.max(maxCandidate, numericSuffix(id));
        candidateSeq.set(maxCandidate);

        int maxAudit = auditSeq.get();
        for (ActivityAuditRecord audit : audits) maxAudit = Math.max(maxAudit, numericSuffix(audit.auditId));
        auditSeq.set(maxAudit);
    }

    /**
     * 审计归属反查：target_id 可能是活动 ID，也可能是报名/结果/奖励/候选 ID（app_audit_logs 只有 target_id）。
     * 先当活动查，再按四类子对象反查它们归属的活动；都查不到返回 null。
     */
    private String activityIdOf(String targetId) {
        if (activities.containsKey(targetId)) return targetId;
        ActivityRegistrationRecord registration = registrations.get(targetId);
        if (registration != null) return registration.activityId;
        ActivityRewardRecord reward = rewards.get(targetId);
        if (reward != null) return reward.activityId;
        ActivityContributionRecord candidate = candidates.get(targetId);
        if (candidate != null) return candidate.activityId;
        ActivityResultRecord result = results.get(targetId);
        if (result != null) return result.activityId;
        return null;
    }

    private int numericSuffix(String id) {
        if (id == null) return Integer.MIN_VALUE;
        int dash = id.lastIndexOf('-');
        if (dash < 0 || dash == id.length() - 1) return Integer.MIN_VALUE;
        try {
            return Integer.parseInt(id.substring(dash + 1));
        } catch (NumberFormatException exception) {
            return Integer.MIN_VALUE;
        }
    }

    // ---- 行 → 记录 ----

    private ActivityRecord activityFromRow(Map<String, Object> row) {
        String activityId = text(row, "activityId", null);
        if (activityId == null) return null;
        ActivityRecord activity = new ActivityRecord(activityId, text(row, "slug", ""), text(row, "title", ""),
                text(row, "summary", ""), text(row, "description", ""));
        activity.type = text(row, "type", activity.type);
        activity.visibility = text(row, "visibility", activity.visibility);
        activity.registrationPolicy = text(row, "registrationPolicy", activity.registrationPolicy);
        activity.status = text(row, "status", activity.status);
        activity.startAt = isoTime(row.get("startAt"), activity.startAt);
        activity.endAt = isoTime(row.get("endAt"), activity.endAt);
        activity.registrationOpenAt = isoTime(row.get("registrationOpenAt"), null);
        activity.registrationCloseAt = isoTime(row.get("registrationCloseAt"), null);
        activity.capacity = intValue(row.get("capacity"), activity.capacity);
        activity.waitlistCapacity = intValue(row.get("waitlistCapacity"), activity.waitlistCapacity);
        activity.confirmedCount = intValue(row.get("confirmedCount"), 0);
        activity.waitlistedCount = intValue(row.get("waitlistedCount"), 0);
        activity.checkedInCount = intValue(row.get("checkedInCount"), 0);
        activity.noShowCount = intValue(row.get("noShowCount"), 0);
        activity.locationText = text(row, "locationText", null);
        activity.coverImageUrl = text(row, "coverImageUrl", null);
        activity.createdBy = text(row, "createdBy", activity.createdBy);
        activity.submittedAt = isoTime(row.get("submittedAt"), null);
        activity.reviewedAt = isoTime(row.get("reviewedAt"), null);
        activity.publishedAt = isoTime(row.get("publishedAt"), null);
        activity.offlineAt = isoTime(row.get("offlineAt"), null);
        activity.archivedAt = isoTime(row.get("archivedAt"), null);
        activity.deletedAt = isoTime(row.get("deletedAt"), null);
        activity.notificationFailure = jsonMap(row.get("notificationFailure"), "notificationFailure");
        activity.createdAt = isoTime(row.get("createdAt"), activity.createdAt);
        activity.updatedAt = isoTime(row.get("updatedAt"), activity.updatedAt);
        return activity;
    }

    private ActivityRegistrationRecord registrationFromRow(Map<String, Object> row) {
        String registrationId = text(row, "registrationId", null);
        String activityId = text(row, "activityId", null);
        if (registrationId == null || activityId == null) return null;
        Map<String, Object> participant = jsonMap(row.get("participantSnapshot"), "participantSnapshot");
        String userId = text(row, "userId", Objects.toString(participant.get("userId"), ""));
        String memberId = text(row, "memberId", Objects.toString(participant.get("memberId"), null));
        String displayName = Objects.toString(participant.get("displayNameSnapshot"), userId);
        Actor actor = new Actor(userId, "USER", displayName, memberId, "RELOADED");
        ActivityRegistrationRecord registration = new ActivityRegistrationRecord(registrationId, activityId, actor);
        registration.displayName = displayName;
        registration.status = text(row, "status", registration.status);
        registration.waitlistRank = intNullableValue(row.get("waitlistRank"));
        registration.checkedInAt = isoTime(row.get("checkedInAt"), null);
        registration.noShowAt = isoTime(row.get("noShowAt"), null);
        registration.canceledAt = isoTime(row.get("canceledAt"), null);
        registration.notificationFailure = jsonMap(row.get("notificationFailure"), "notificationFailure");
        registration.createdAt = isoTime(row.get("createdAt"), registration.createdAt);
        registration.updatedAt = isoTime(row.get("updatedAt"), registration.updatedAt);
        return registration;
    }

    private ActivityResultRecord resultFromRow(Map<String, Object> row) {
        String resultId = text(row, "resultId", null);
        String activityId = text(row, "activityId", null);
        if (resultId == null || activityId == null) return null;
        ActivityResultRecord result = new ActivityResultRecord(resultId, activityId);
        result.status = text(row, "status", result.status);
        result.title = text(row, "title", result.title);
        result.summary = text(row, "summary", result.summary);
        result.details = text(row, "details", result.details);
        result.publishedAt = isoTime(row.get("publishedAt"), null);
        result.createdAt = isoTime(row.get("createdAt"), result.createdAt);
        result.updatedAt = isoTime(row.get("updatedAt"), result.updatedAt);
        return result;
    }

    private ActivityRewardRecord rewardFromRow(Map<String, Object> row) {
        String rewardId = text(row, "rewardId", null);
        String activityId = text(row, "activityId", null);
        String registrationId = text(row, "registrationId", null);
        if (rewardId == null || activityId == null || registrationId == null) return null;
        Map<String, Object> recipient = jsonMap(row.get("recipientSnapshot"), "recipientSnapshot");
        ActivityRewardRecord reward = new ActivityRewardRecord(rewardId, activityId, registrationId, recipient,
                text(row, "userId", null), text(row, "memberId", null));
        reward.type = text(row, "type", reward.type);
        reward.title = text(row, "title", reward.title);
        reward.description = text(row, "description", reward.description);
        reward.quantity = intValue(row.get("quantity"), reward.quantity);
        reward.candidateDelta = intValue(row.get("scoreCandidateDelta"), reward.candidateDelta);
        reward.status = text(row, "status", reward.status);
        reward.issuedAt = isoTime(row.get("issuedAt"), null);
        reward.revokedAt = isoTime(row.get("revokedAt"), null);
        reward.notificationFailure = jsonMap(row.get("notificationFailure"), "notificationFailure");
        reward.createdAt = isoTime(row.get("createdAt"), reward.createdAt);
        reward.updatedAt = isoTime(row.get("updatedAt"), reward.updatedAt);
        return reward;
    }

    private ActivityContributionRecord candidateFromRow(Map<String, Object> row) {
        String candidateId = text(row, "candidateId", null);
        String activityId = text(row, "activityId", null);
        String rewardId = text(row, "rewardId", null);
        if (candidateId == null || activityId == null || rewardId == null) return null;
        return new ActivityContributionRecord(candidateId, activityId, rewardId,
                text(row, "memberId", null), text(row, "userId", null),
                intValue(row.get("scoreDelta"), 0),
                isoTime(row.get("createdAt"), Instant.now().toString()));
    }

    private ActivityAuditRecord auditFromRow(Map<String, Object> row) {
        Map<String, Object> params = jsonMap(row.get("paramsSummary"), "paramsSummary");
        String auditId = Objects.toString(params.get("auditId"),
                "aaud-" + (auditSeq.incrementAndGet()));
        String action = text(row, "action", null);
        if (action == null) return null;
        return new ActivityAuditRecord(auditId, action,
                text(row, "activityId", text(row, "targetId", Objects.toString(params.get("activityId"), null))),
                text(row, "targetId", null),
                text(row, "actorUserId", null),
                text(row, "result", "SUCCESS"),
                isoTime(row.get("createdAt"), Instant.now().toString()));
    }

    private ActivityIdempotencyRecord idempotencyFromRow(Map<String, Object> row) {
        String responseBody = text(row, "responseBody", null);
        if (responseBody == null) return null;
        try {
            Map<String, Object> envelope = objectMapper.readValue(responseBody, new TypeReference<Map<String, Object>>() { });
            int code = ((Number) envelope.getOrDefault("code", 0)).intValue();
            String message = Objects.toString(envelope.get("message"), "success");
            Object data = envelope.get("data");
            return new ActivityIdempotencyRecord(
                    text(row, "fingerprint", null),
                    ((Number) row.getOrDefault("responseCode", 200)).intValue(),
                    code,
                    message,
                    data);
        } catch (Exception exception) {
            return null;
        }
    }

    private Map<String, Object> jsonMap(Object value, String field) {
        String raw = Objects.toString(value, null);
        if (raw == null || raw.isBlank() || "null".equals(raw)) return null;
        try {
            return objectMapper.readValue(raw, new TypeReference<Map<String, Object>>() { });
        } catch (Exception exception) {
            return null;
        }
    }

    private Integer intNullableValue(Object value) {
        if (value instanceof Number number) return number.intValue();
        if (value == null) return null;
        return Integer.parseInt(value.toString());
    }

    private int intValue(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        if (value == null) return fallback;
        return Integer.parseInt(value.toString());
    }

    /**
     * 时间列回读口径：一律转成 {@link Instant#toString()} 的 ISO-8601。
     *
     * <p>库里是 {@code timestamp with time zone}，JDBC 取回是 {@link java.sql.Timestamp}，
     * 直接 {@code toString()} 得到 {@code "2026-06-01 20:00:00.0"}——带空格、带时区偏移差异，
     * 后续 {@code Instant.parse} 会在下标 10 处直接抛 {@code DateTimeParseException}，
     * 表现是「活动读回后 PATCH 一下就是 500」。写路径存的本来就是 ISO-8601，
     * 回读也必须还原成同一种表示，内存里只能有一种时间格式。
     */
    private String isoTime(Object value, String fallback) {
        if (value == null) return fallback;
        if (value instanceof java.sql.Timestamp timestamp) return timestamp.toInstant().toString();
        if (value instanceof OffsetDateTime offsetDateTime) return offsetDateTime.toInstant().toString();
        if (value instanceof java.time.ZonedDateTime zonedDateTime) return zonedDateTime.toInstant().toString();
        return value.toString();
    }

    String fingerprint(Map<String, Object> body) {
        try {
            return objectMapper.writeValueAsString(canonical(body));
        } catch (Exception exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, 40001, "invalid json body");
        }
    }

    private Object canonical(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            map.forEach((key, nested) -> sorted.put(key.toString(), canonical(nested)));
            return sorted;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(this::canonical).toList();
        }
        return value;
    }

    private String text(Map<String, Object> body, String key, String fallback) {
        Object value = body == null ? null : body.get(key);
        return value == null ? fallback : value.toString();
    }

    private int number(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return fallback;
        }
        return Integer.parseInt(value.toString());
    }
}

/**
 * 内存幂等键的构造口径。<b>必须只依赖库里存的三个字段</b>
 * （actor_user_id / scope / idempotency_key），否则重启后 hydrate 重建的键和写路径算出来的键对不上，
 * 回读等于白做。早期版本用「METHOD + URI」做键，库里没有路径列，跨重启就永远匹配不上。
 */
final class IdempotencyScope {
    private IdempotencyScope() {
    }

    static String memoryKey(String actorUserId, String scope, String idempotencyKey) {
        return actorUserId + "|" + scope + "|" + idempotencyKey;
    }
}

/**
 * 存进内存的幂等结果。status 是 HTTP 状态码整数而不是 {@link HttpStatus} 枚举——
 * 枚举没法从库里读回来，而跨重启重放必须原样返回首次的状态码。
 */
record ActivityIdempotencyRecord(String fingerprint, int status, int code, String message, Object data) {
}

class ActivityRecord {
    final String activityId;
    final String slug;
    String title;
    String summary;
    String description;
    String type = "BUILD";
    String visibility = "PUBLIC";
    String registrationPolicy = "OPEN";
    String status = "DRAFT";
    // 默认值取实例创建时刻 +1h/+3h。原来写死 2026-06-01，种子之外任何走到默认值的活动
    // 一创建就是过去时（状态机、排序、报名窗口全错）。
    String startAt = java.time.Instant.now().plusSeconds(3600).toString();
    String endAt = java.time.Instant.now().plusSeconds(10800).toString();
    String registrationOpenAt;
    String registrationCloseAt;
    int capacity = 10;
    int waitlistCapacity = 5;
    int confirmedCount;
    int waitlistedCount;
    int checkedInCount;
    int noShowCount;
    String locationText;
    String coverImageUrl;
    String createdBy = "system";
    String submittedAt;
    String reviewedAt;
    String publishedAt;
    String offlineAt;
    String archivedAt;
    String deletedAt;
    Map<String, Object> notificationFailure;
    String createdAt = Instant.now().toString();
    String updatedAt = createdAt;

    ActivityRecord(String activityId, String slug, String title, String summary, String description) {
        this.activityId = activityId;
        this.slug = slug;
        this.title = title;
        this.summary = summary;
        this.description = description;
    }

    boolean isPublicVisible() {
        return List.of("PUBLISHED", "REGISTRATION_OPEN", "REGISTRATION_CLOSED", "RUNNING", "COMPLETED", "RESULT_PUBLISHED").contains(status);
    }

    boolean isRegistrationOpen(Instant current) {
        if (!"REGISTRATION_OPEN".equals(status)) {
            return false;
        }
        if (registrationOpenAt != null && current.isBefore(Instant.parse(registrationOpenAt))) {
            return false;
        }
        return registrationCloseAt == null || !current.isAfter(Instant.parse(registrationCloseAt));
    }

    boolean isCheckInWindowOpen(Instant current) {
        Instant start = Instant.parse(startAt).minusSeconds(3600);
        Instant end = Instant.parse(endAt).plusSeconds(86400);
        return !current.isBefore(start) && !current.isAfter(end);
    }

    boolean requiresMember() {
        return List.of("MEMBER_ONLY", "STAFF_ONLY", "INVITE_ONLY").contains(visibility);
    }

    boolean hasConfirmedSlot() {
        return capacity < 0 || confirmedCount < capacity;
    }

    boolean hasWaitlistSlot() {
        return waitlistCapacity > 0 && waitlistedCount < waitlistCapacity;
    }

    Map<String, Object> publicView() {
        Map<String, Object> view = baseView();
        view.put("description", description);
        return view;
    }

    Map<String, Object> adminView() {
        Map<String, Object> view = publicView();
        view.put("createdBy", createdBy);
        view.put("submittedAt", submittedAt);
        view.put("reviewedAt", reviewedAt);
        view.put("publishedAt", publishedAt);
        view.put("offlineAt", offlineAt);
        view.put("archivedAt", archivedAt);
        view.put("deletedAt", deletedAt);
        view.put("notificationFailure", notificationFailure);
        return view;
    }

    Map<String, Object> calendarSummary() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("activityId", activityId);
        view.put("slug", slug);
        view.put("title", title);
        view.put("type", type);
        view.put("visibility", visibility);
        view.put("status", status);
        view.put("startAt", startAt);
        view.put("endAt", endAt);
        view.put("registrationCloseAt", registrationCloseAt);
        view.put("summary", summary);
        return view;
    }

    private Map<String, Object> baseView() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("activityId", activityId);
        view.put("slug", slug);
        view.put("title", title);
        view.put("summary", summary);
        view.put("type", type);
        view.put("visibility", visibility);
        view.put("registrationPolicy", registrationPolicy);
        view.put("status", status);
        view.put("startAt", startAt);
        view.put("endAt", endAt);
        view.put("registrationOpenAt", registrationOpenAt);
        view.put("registrationCloseAt", registrationCloseAt);
        view.put("capacity", capacity);
        view.put("waitlistCapacity", waitlistCapacity);
        view.put("confirmedCount", confirmedCount);
        view.put("waitlistedCount", waitlistedCount);
        view.put("checkedInCount", checkedInCount);
        view.put("noShowCount", noShowCount);
        view.put("locationText", locationText);
        view.put("coverImageUrl", coverImageUrl);
        view.put("tags", List.of("activity"));
        view.put("profileSnapshotStale", false);
        view.put("createdAt", createdAt);
        view.put("updatedAt", updatedAt);
        return view;
    }
}

class ActivityRegistrationRecord {
    final String registrationId;
    final String activityId;
    final String userId;
    final String memberId;
    String displayName;
    String status = "SUBMITTED";
    Integer waitlistRank;
    String checkedInAt;
    String noShowAt;
    String canceledAt;
    Map<String, Object> notificationFailure;
    String createdAt = Instant.now().toString();
    String updatedAt = createdAt;

    ActivityRegistrationRecord(String registrationId, String activityId, Actor actor) {
        this.registrationId = registrationId;
        this.activityId = activityId;
        this.userId = actor.userId;
        this.memberId = actor.memberId;
        this.displayName = actor.displayName;
    }

    Map<String, Object> currentUserView() {
        Map<String, Object> view = baseView();
        view.put("notificationStatus", notificationFailure == null ? "DELIVERED" : "FAILED");
        return view;
    }

    Map<String, Object> adminView() {
        Map<String, Object> view = baseView();
        view.put("notificationFailure", notificationFailure);
        return view;
    }

    private Map<String, Object> baseView() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("registrationId", registrationId);
        view.put("activityId", activityId);
        view.put("participant", participant());
        view.put("status", status);
        view.put("answers", Map.of("note", "我会准时参加"));
        view.put("guestCount", 0);
        view.put("waitlistRank", waitlistRank);
        view.put("checkedInAt", checkedInAt);
        view.put("noShowAt", noShowAt);
        view.put("canceledAt", canceledAt);
        view.put("createdAt", createdAt);
        view.put("updatedAt", updatedAt);
        return view;
    }

    Map<String, Object> participant() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("userId", userId);
        view.put("memberId", memberId);
        view.put("displayNameSnapshot", displayName);
        view.put("avatarUrlSnapshot", null);
        view.put("memberGroupSnapshot", "default");
        view.put("memberStatusSnapshot", memberId == null ? null : "ACTIVE");
        // 成员号由 profile 在建档激活时分配，所以有成员号就说明档案是 ACTIVE；
        // 但 Minecraft 绑定不在这里，查不到就留 null，别拼 displayName+"MC" 这种编出来的值。
        view.put("minecraftIdSnapshot", null);
        view.put("profileSnapshotStale", false);
        return view;
    }
}

class ActivityResultRecord {
    final String resultId;
    final String activityId;
    String status = "DRAFT";
    String title = "活动结果";
    String summary = "活动完成";
    String details = "";
    String publishedAt;
    String createdAt = Instant.now().toString();
    String updatedAt = createdAt;

    ActivityResultRecord(String resultId, String activityId) {
        this.resultId = resultId;
        this.activityId = activityId;
    }

    /**
     * 结果视图。参与/获奖人数不再写死 1 —— 按活动真实报名与奖励算：
     * participantTotal = 该活动的有效报名数（CONFIRMED / CHECKED_IN / NO_SHOW，不含候补与已取消）；
     * winnerTotal = 该活动未被撤销的奖励按用户去重后的人数（PENDING_ISSUE 也算，奖励还没发不影响「谁获奖」）。
     */
    Map<String, Object> view(int participantTotal, int winnerTotal) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("resultId", resultId);
        view.put("activityId", activityId);
        view.put("status", status);
        view.put("title", title);
        view.put("summary", summary);
        view.put("details", details);
        view.put("participantTotal", participantTotal);
        view.put("winnerTotal", winnerTotal);
        view.put("publishedAt", publishedAt);
        view.put("createdAt", createdAt);
        view.put("updatedAt", updatedAt);
        return view;
    }
}

class ActivityRewardRecord {
    final String rewardId;
    final String activityId;
    final String registrationId;
    final String userId;
    final String memberId;
    final Map<String, Object> recipient;
    String type;
    String title;
    String description;
    int quantity;
    int candidateDelta;
    String status = "PENDING_ISSUE";
    String issuedAt;
    String revokedAt;
    Map<String, Object> notificationFailure;
    String createdAt = Instant.now().toString();
    String updatedAt = createdAt;

    /** 回读用：库里已有的奖励，参与者快照直接来自 recipient_snapshot。 */
    ActivityRewardRecord(String rewardId, String activityId, String registrationId, Map<String, Object> recipient,
                         String userId, String memberId) {
        this.rewardId = rewardId;
        this.activityId = activityId;
        this.registrationId = registrationId;
        this.recipient = recipient == null ? new LinkedHashMap<>() : recipient;
        this.userId = userId;
        this.memberId = memberId;
        this.type = "POINTS_CANDIDATE";
        this.title = "活动贡献奖励";
        this.description = "";
        this.quantity = 1;
        this.candidateDelta = 0;
    }

    ActivityRewardRecord(String rewardId, String activityId, ActivityRegistrationRecord registration, Map<String, Object> body) {
        this.rewardId = rewardId;
        this.activityId = activityId;
        this.registrationId = registration.registrationId;
        this.userId = registration.userId;
        this.memberId = registration.memberId;
        this.recipient = registration.participant();
        this.type = Objects.toString(body.get("type"), "POINTS_CANDIDATE");
        this.title = Objects.toString(body.get("title"), "活动贡献奖励");
        this.description = Objects.toString(body.get("description"), "");
        this.quantity = body.get("quantity") instanceof Number number ? number.intValue() : 1;
        this.candidateDelta = body.get("scoreCandidateDelta") instanceof Number number ? number.intValue() : 0;
    }

    Map<String, Object> publicView() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("rewardId", rewardId);
        view.put("activityId", activityId);
        view.put("recipient", recipient);
        view.put("type", type);
        view.put("title", title);
        view.put("quantity", quantity);
        view.put("status", status);
        return view;
    }

    Map<String, Object> currentUserView() {
        return publicView();
    }

    Map<String, Object> adminView() {
        Map<String, Object> view = publicView();
        view.put("registrationId", registrationId);
        view.put("description", description);
        view.put("scoreCandidateDelta", candidateDelta);
        view.put("issuedAt", issuedAt);
        view.put("revokedAt", revokedAt);
        view.put("notificationFailure", notificationFailure);
        view.put("createdAt", createdAt);
        view.put("updatedAt", updatedAt);
        return view;
    }
}

class ActivityContributionRecord {
    final String candidateId;
    final String activityId;
    final String rewardId;
    final String memberId;
    final String userId;
    final int delta;
    String createdAt = Instant.now().toString();

    /** 回读用：库里已有的候选。 */
    ActivityContributionRecord(String candidateId, String activityId, String rewardId,
                               String memberId, String userId, int delta, String createdAt) {
        this.candidateId = candidateId;
        this.activityId = activityId;
        this.rewardId = rewardId;
        this.memberId = memberId;
        this.userId = userId;
        this.delta = delta;
        this.createdAt = createdAt;
    }

    ActivityContributionRecord(String candidateId, String activityId, ActivityRewardRecord reward) {
        this.candidateId = candidateId;
        this.activityId = activityId;
        this.rewardId = reward.rewardId;
        this.memberId = reward.memberId;
        this.userId = reward.userId;
        this.delta = reward.candidateDelta;
    }

    Map<String, Object> view() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("candidateId", candidateId);
        view.put("activityId", activityId);
        view.put("rewardId", rewardId);
        view.put("memberId", memberId);
        view.put("userId", userId);
        view.put("title", "活动贡献候选");
        view.put("description", "等待 future attendance 正式入口接收");
        view.put("scoreDelta", delta);
        view.put("status", "PENDING");
        view.put("attendanceResponseSummary", null);
        view.put("createdAt", createdAt);
        view.put("updatedAt", createdAt);
        return view;
    }
}

class ActivityAuditRecord {
    final String auditId;
    final String action;
    /** 回读时按 target_id 反查归属后回填，所以不是 final。 */
    String activityId;
    final String targetId;
    final String actorUserId;
    final String result;
    String createdAt = Instant.now().toString();

    /** 回读用：保留库里真实的审计时间。 */
    ActivityAuditRecord(String auditId, String action, String activityId, String targetId, String actorUserId,
                        String result, String createdAt) {
        this.auditId = auditId;
        this.action = action;
        this.activityId = activityId;
        this.targetId = targetId;
        this.actorUserId = actorUserId;
        this.result = result;
        this.createdAt = createdAt;
    }

    ActivityAuditRecord(String auditId, String action, String activityId, String targetId, String actorUserId, String result) {
        this.auditId = auditId;
        this.action = action;
        this.activityId = activityId;
        this.targetId = targetId;
        this.actorUserId = actorUserId;
        this.result = result;
    }

    Map<String, Object> view() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", auditId);
        view.put("action", action);
        view.put("activityId", activityId);
        view.put("targetId", targetId);
        view.put("actorUserId", actorUserId);
        view.put("result", result);
        view.put("riskLevel", "LOW");
        view.put("createdAt", createdAt);
        return view;
    }
}

@Service
class ActivityAuth {
    private final org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> sessionResolver;
    private final org.springframework.beans.factory.ObjectProvider<cn.beiming.core.MemberLookup> memberLookup;

    ActivityAuth(org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> sessionResolver,
                 org.springframework.beans.factory.ObjectProvider<cn.beiming.core.MemberLookup> memberLookup) {
        this.sessionResolver = sessionResolver;
        this.memberLookup = memberLookup;
    }

    /**
     * 账号 → 成员号。查不到（没建档、或者压根没接 profile）就是 {@code null}，
     * 报名时的 {@code requiresMember} 判定据此回 49620。
     */
    private String memberIdOf(String userId) {
        if (memberLookup == null) {
            return null;
        }
        cn.beiming.core.MemberLookup lookup = memberLookup.getIfAvailable();
        if (lookup == null) {
            return null;
        }
        return lookup.memberIdOf(userId).orElse(null);
    }

    Actor current(HttpServletRequest request) {
        try {
            var trusted = TrustedGatewayAuth.from(request);
            if (trusted.isPresent()) {
                TrustedGatewayAuth.Actor actor = trusted.get();
                return new Actor(actor.userId(), actor.primaryRole(), actor.userId(),
                        memberIdOf(actor.userId()), actor.authMode());
            }
        } catch (TrustedGatewayAuth.MalformedContextException exception) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, 49402, "auth incompatible");
        }
        String header = request.getHeader("Authorization");
        if (header == null || header.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, 41000, "unauthenticated");
        }
        if (!header.startsWith("Bearer ")) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, 41003, "bad token");
        }
        String token = header.substring("Bearer ".length());
        return switch (token) {
            case "owner-token" -> local("owner-user", "OWNER", "Owner", "mem-owner");
            case "admin-token" -> local("admin-user", "ADMIN", "Admin", "mem-admin");
            case "helper-token" -> local("helper-user", "HELPER", "Helper", "mem-helper");
            case "user-token" -> local("plain-user", "USER", "PlainUser", null);
            case "member-user-1-token" -> local("member-user-1", "USER", "MemberOne", "mem-001");
            case "member-user-2-token" -> local("member-user-2", "USER", "MemberTwo", "mem-002");
            case "pending-profile-token" -> local("pending-user", "USER", "PendingUser", null);
            // 桩 token 都不认识时，才去问真实会话。
            default -> realSession(header);
        };
    }

    /**
     * 真实会话兜底。
     *
     * <p>2026-12-05：此前 default 一支直接抛 {@code 41003 bad token}，而活动模块是最后一个
     * 只认硬编码 token 的模块 —— 真实用户（包括刚登录的管理员）调活动接口、点公开页「立即报名」
     * 一律 41003，页面看起来像"按钮坏了"。content / community / guide / attendance / admin
     * 早在 12-03 就接过 {@code AuthSessionResolver}，这里补上同一套。
     *
     * <p>桩 token 仍优先命中，既有测试造角色的能力不受影响。
     *
     * <p>2026-12-06：成员号由 {@link cn.beiming.core.MemberLookup} 补上（profile 实现），
     * 所以真实会话下 {@code requiresMember} 的活动对已建档用户可正常报名，未建档用户仍是 49620。
     * {@code ResolvedSession} 与 auth 模块零改动。
     */
    private Actor realSession(String authorization) {
        if (sessionResolver != null) {
            cn.beiming.core.AuthSessionResolver resolver = sessionResolver.getIfAvailable();
            if (resolver != null) {
                var resolved = resolver.resolve(authorization);
                if (resolved != null) {
                    return new Actor(resolved.userId(), resolved.role(), resolved.username(),
                            memberIdOf(resolved.userId()), "REAL_SESSION");
                }
            }
        }
        throw new ApiException(HttpStatus.UNAUTHORIZED, 41003, "bad token");
    }

    Actor requireStaff(HttpServletRequest request) {
        Actor actor = current(request);
        if (!List.of("HELPER", "ADMIN", "OWNER").contains(actor.role)) {
            throw new ApiException(HttpStatus.FORBIDDEN, 42001, "role denied");
        }
        return actor;
    }

    Actor requireAdmin(HttpServletRequest request) {
        Actor actor = current(request);
        if (!List.of("ADMIN", "OWNER").contains(actor.role)) {
            throw new ApiException(HttpStatus.FORBIDDEN, 42001, "role denied");
        }
        return actor;
    }

    private Actor local(String userId, String role, String displayName, String memberId) {
        return new Actor(userId, role, displayName, memberId, "TEST_STUB");
    }
}

class Actor {
    final String userId;
    final String role;
    final String displayName;
    final String memberId;
    final String authMode;

    Actor(String userId, String role, String displayName, String memberId, String authMode) {
        this.userId = userId;
        this.role = role;
        this.displayName = displayName;
        this.memberId = memberId;
        this.authMode = authMode;
    }
}

interface ActivityFlowEvidenceRecorder {
    void recordEventWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);

    void recordRegistrationWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);

    void recordResultWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);

    void recordRewardWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);

    void recordCandidateWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);
}

class NoopActivityFlowEvidenceRecorder implements ActivityFlowEvidenceRecorder {
    @Override
    public void recordEventWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void recordRegistrationWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void recordResultWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void recordRewardWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void recordCandidateWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }
}

class PersistentActivityFlowEvidenceRecorder implements ActivityFlowEvidenceRecorder {
    private final ActivityPersistence persistence;
    private final ActivityStore store;

    PersistentActivityFlowEvidenceRecorder(ActivityPersistence persistence, ActivityStore store) {
        this.persistence = persistence;
        this.store = store;
    }

    @Override
    public void recordEventWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
        persist(request, action, payload, responseCode, "ACTIVITY_EVENT");
    }

    @Override
    public void recordRegistrationWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
        persist(request, action, payload, responseCode, "ACTIVITY_REGISTRATION");
    }

    @Override
    public void recordResultWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
        persist(request, action, payload, responseCode, "ACTIVITY_RESULT");
    }

    @Override
    public void recordRewardWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
        persist(request, action, payload, responseCode, "ACTIVITY_REWARD");
    }

    @Override
    public void recordCandidateWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
        persist(request, action, payload, responseCode, "ACTIVITY_CONTRIBUTION_CANDIDATE");
    }

    private void persist(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode, String targetType) {
        String actorUserId = Objects.toString(request.getAttribute("activity.actorUserId"), null);
        String actorRole = Objects.toString(request.getAttribute("activity.actorRole"), null);
        String scope = Objects.toString(request.getAttribute("activity.scope"), null);
        String idempotencyKey = Objects.toString(request.getAttribute("activity.idempotencyKey"), null);
        String fingerprint = Objects.toString(request.getAttribute("activity.fingerprint"), null);
        String reason = Objects.toString(request.getAttribute("activity.reason"), null);
        Map<String, Object> snapshot = snapshotFor(action, payload);
        // 把内存审计的 ID 与活动归属随 snapshot 一起落库：app_audit_logs 没有这两列，
        // 不带上就永远读不回 aaud-<n>，重启后 auditSeq 会从 0 重新数。
        ActivityAuditRecord audit = store == null ? null : store.takePendingAudit();
        if (audit != null) {
            snapshot.put("auditId", audit.auditId);
            snapshot.put("auditCreatedAt", audit.createdAt);
            snapshot.put("auditActivityId", audit.activityId);
        }
        persistence.persistWrite(request, actorUserId, actorRole, scope, action, targetType, targetId(action, payload), "LOW",
                beforeStatus(payload), afterStatus(payload), reason, idempotencyKey, fingerprint, snapshot, payload, responseCode);
    }

    private Map<String, Object> snapshotFor(String action, Map<String, Object> payload) {
        Map<String, Object> snapshot = new LinkedHashMap<>(payload);
        // 同一动作可能同时落两类快照（ACTIVITY_RESULT_PUBLISHED 既改结果也改活动状态），
        // 调用方在 payload 里给了 snapshotType 就尊重它。
        snapshot.putIfAbsent("snapshotType", switch (action) {
            case "ACTIVITY_CREATED", "ACTIVITY_UPDATED", "ACTIVITY_SUBMITTED", "ACTIVITY_APPROVED", "ACTIVITY_REJECTED",
                 "ACTIVITY_CHANGES_REQUESTED", "ACTIVITY_PUBLISHED", "ACTIVITY_REGISTRATION_OPENED", "ACTIVITY_REGISTRATION_CLOSED",
                 "ACTIVITY_STARTED", "ACTIVITY_COMPLETED", "ACTIVITY_OFFLINED", "ACTIVITY_ARCHIVED", "ACTIVITY_DELETED" -> "EVENT";
            case "ACTIVITY_REGISTERED", "ACTIVITY_REGISTRATION_CANCELED", "ACTIVITY_REGISTRATION_CONFIRMED",
                 "ACTIVITY_REGISTRATION_REJECTED", "ACTIVITY_WAITLIST_PROMOTED", "ACTIVITY_REGISTRATION_ADMIN_CANCELED",
                 "ACTIVITY_REGISTRATION_CHECKED_IN", "ACTIVITY_REGISTRATION_NO_SHOW" -> "REGISTRATION";
            case "ACTIVITY_RESULT_UPSERTED", "ACTIVITY_RESULT_PUBLISHED" -> "RESULT";
            case "ACTIVITY_REWARD_CREATED", "ACTIVITY_REWARD_ISSUED", "ACTIVITY_REWARD_REVOKED" -> "REWARD";
            case "ACTIVITY_CONTRIBUTION_CANDIDATES_CREATED" -> "CANDIDATES";
            default -> "EVENT";
        });
        return snapshot;
    }

    private String targetId(String action, Map<String, Object> payload) {
        if (payload.containsKey("registrationId")) {
            return Objects.toString(payload.get("registrationId"), null);
        }
        if (payload.containsKey("resultId")) {
            return Objects.toString(payload.get("resultId"), null);
        }
        if (payload.containsKey("rewardId")) {
            return Objects.toString(payload.get("rewardId"), null);
        }
        if (payload.containsKey("candidateId")) {
            return Objects.toString(payload.get("candidateId"), null);
        }
        if (payload.containsKey("activityId")) {
            return Objects.toString(payload.get("activityId"), null);
        }
        Object items = payload.get("items");
        if (items instanceof List<?> list && !list.isEmpty() && list.getFirst() instanceof Map<?, ?> first && first.containsKey("candidateId")) {
            return Objects.toString(first.get("candidateId"), null);
        }
        return null;
    }

    private String beforeStatus(Map<String, Object> payload) {
        return Objects.toString(payload.get("beforeStatus"), null);
    }

    private String afterStatus(Map<String, Object> payload) {
        Object status = payload.get("status");
        if (status != null) {
            return status.toString();
        }
        Object activity = payload.get("activity");
        if (activity instanceof Map<?, ?> activityMap && activityMap.get("status") != null) {
            return activityMap.get("status").toString();
        }
        return Objects.toString(payload.get("afterStatus"), null);
    }
}

@Component
class ActivityProperties {
    private final boolean enabled;

    ActivityProperties(@Value("${activity.test-controls.enabled:false}") boolean enabled) {
        this.enabled = enabled;
    }

    boolean enabled() {
        return enabled;
    }
}

@Component
class ActivityRequestIdFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String requestId = Optional.ofNullable(request.getHeader("X-Request-Id"))
                .filter(value -> !value.isBlank())
                .orElse("req_" + UUID.randomUUID());
        request.setAttribute("requestId", requestId);
        response.setHeader("X-Request-Id", requestId);
        filterChain.doFilter(request, response);
    }
}

@RestControllerAdvice(basePackageClasses = ActivityController.class)
class ActivityExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ActivityExceptionHandler.class);
    private final ObjectMapper objectMapper;

    ActivityExceptionHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Map<String, Object>> api(ApiException exception, HttpServletRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", exception.code);
        body.put("message", exception.getMessage());
        body.put("data", null);
        body.put("requestId", request.getAttribute("requestId"));
        return ResponseEntity.status(exception.status).body(body);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, Object>> fallback(Exception exception, HttpServletRequest request) {
        // 兜底 500 必须打日志：只 return 500 的话线上一条线索都没有，只能靠猜。
        LOG.error("activity internal error requestId={} {} {}",
                request.getAttribute("requestId"), request.getMethod(), request.getRequestURI(), exception);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", 54600);
        body.put("message", "activity internal error");
        body.put("data", null);
        body.put("requestId", request.getAttribute("requestId"));
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }
}

class ApiException extends RuntimeException {
    final HttpStatus status;
    final int code;

    ApiException(HttpStatus status, int code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
}
