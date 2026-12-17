package cn.beiming.profile;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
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
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.HttpRequestMethodNotSupportedException;

import java.io.IOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.boot.ApplicationRunner;

@RestController
@RequestMapping("/api/v1/profile")
class ProfileController {
    private final ProfileStore store;
    private final ProfileAuthContextProvider auth;
    private final ProfileFlowEvidenceRecorder evidenceRecorder;
    private final AvatarStorage avatarStorage;
    /** 账号级头像：没有成员档案（PENDING_PROFILE）的账号也要能设置头像。 */
    private final cn.beiming.core.AccountAvatarStore accountAvatars;
    /** 游玩记录只读查询：数据由游戏服插件上报到 play_sessions，官网这边不生产，只展示。 */
    private final PlaySessionReader playSessions;
    /** 游玩记录写入口：只给游戏服插件用，走内部密钥，不暴露给前台。 */
    private final PlaySessionWriter playSessionWriter;
    /** 插件上报密钥。空串 = 未配置，此时上报接口一律拒绝（不能默认放行）。 */
    @org.springframework.beans.factory.annotation.Value("${beiming.internal.play-session-key:}")
    private String playSessionKey;

    ProfileController(ProfileStore store, ProfileAuthContextProvider auth, ProfileFlowEvidenceRecorder evidenceRecorder, AvatarStorage avatarStorage, cn.beiming.core.AccountAvatarStore accountAvatars, PlaySessionReader playSessions, PlaySessionWriter playSessionWriter) {
        this.store = store;
        this.auth = auth;
        this.evidenceRecorder = evidenceRecorder;
        this.avatarStorage = avatarStorage;
        this.accountAvatars = accountAvatars;
        this.playSessions = playSessions;
        this.playSessionWriter = playSessionWriter;
    }

    @GetMapping("/members")
    ResponseEntity<Map<String, Object>> publicMembers(@RequestParam(defaultValue = "1") int page,
                                                       @RequestParam(defaultValue = "20") int pageSize,
                                                       @RequestParam(required = false) String keyword,
                                                       @RequestParam(required = false) String groupId,
                                                       @RequestParam(required = false) String status,
                                                       @RequestParam(required = false) String sort) {
        return ok(store.publicMembers(page, pageSize, keyword, groupId, status, sort));
    }

    /**
     * 公开的成员分组清单（只读）。成员名录页要按组筛选，`GET /members?groupId=` 早就支持，
     * 缺的一直是这份组清单本身。只暴露筛选标签需要的字段：id/name/description/color/sortOrder/人数；
     * 管理端那套 archived、createdAt/updatedAt 不进公开契约。
     */
    @GetMapping("/groups")
    ResponseEntity<Map<String, Object>> publicGroups() {
        return ok(store.publicGroups());
    }

    @GetMapping("/members/{memberId}")
    ResponseEntity<Map<String, Object>> publicMember(@PathVariable String memberId,
                                                     @RequestHeader(value = "Authorization", required = false) String authorization) {
        Map<String, Object> detail = store.publicMember(memberId);
        // 2026-12-09 花蝉：正在玩哪个服也对别人可见，用来找人。
        // 只查这一张档案，不扩大成列表查询 —— 列表翻 20 个人不能变成 20 条 SQL。
        String userId = store.userIdOf(memberId);
        if (userId != null) {
            Map<String, Object> playView = playSessions.view(userId, 1, 1);
            detail.put("playingNow", ((Map<?, ?>) playView.get("summary")).get("playingNow"));
        }
        // 「能不能给这个人发私信」由服务端定，前端只管按这个布尔画按钮（2026-12-14）。
        // 判定条件集中在这里一处：已登录 && 目标确实有账号 && 不是自己。
        // 前端不做这一步的理由：规则分散到两端就一定漏 —— 今天下午的 500 就是同一个病
        // （错误在最外层兜底被吞掉、日志一片干净），不允许再出现「规则只活在某一个视图里」。
        detail.put("canMessage", viewerCanMessage(authorization, userId));
        return ok(detail);
    }

    /**
     * 成员主页要不要显示「发私信」（2026-12-14）。
     *
     * <p>三个条件缺一不可：访问者带着有效会话、这名成员确实有账号（{@code userId != null}）、
     * 且不是访问者自己。匿名的公开访问一律 {@code false} —— 按钮点了也是 401，
     * 与其让前端弹错误不如一开始就不给。
     *
     * <p>刻意**不**在这里判断目标是否 {@code PENDING_PROFILE}：那种账号虽然没有公开主页，
     * 但真实存在、能收私信（管理员联络新注册用户要走这条路），拦掉反而制造死角。
     */
    private boolean viewerCanMessage(String authorization, String targetUserId) {
        if (targetUserId == null) {
            return false;
        }
        return auth.optionalCurrentUser(authorization)
                .map(viewer -> !viewer.userId.equals(targetUserId))
                .orElse(false);
    }

    /**
     * 我的档案。没有成员档案的账号也必须能读：注册用户是 PENDING_PROFILE，
     * 档案要等考核通过才建，历史上这里直接 43200，导致个人档案页整页失败、
     * 连联系方式保存都被连带报成失败。现在退化成账号视图。
     */
    @GetMapping("/me")
    ResponseEntity<Map<String, Object>> me(HttpServletRequest request) {
        AuthUser current = auth.requireCurrent(request);
        String accountAvatar = accountAvatars.avatarUrlOf(current.userId);
        Map<String, Object> memberView = store.memberProfileOrNull(current.userId, accountAvatar);
        Map<String, Object> view = new java.util.LinkedHashMap<>(
                memberView == null ? accountView(current.userId, accountAvatar) : memberView);
        // 2026-12-09：自己页面那个「在线」也只表示在官网在线，和公开详情同一口径。
        // 游戏里在不在玩由 /me/play-sessions 的 playingNow 单独说，不用 here 混着讲。
        view.put("onlineNow", cn.beiming.core.OnlinePresence.isOnline(current.userId));
        return ok(view);
    }

    /**
     * 我的游玩记录（2026-12-01 新增）。
     *
     * <p>数据由游戏服插件上报，官网只读。没有记录时返回空列表 + 零值汇总，
     * 不返回 404——新玩家第一眼看到「还没有记录」比看到红字报错合理。
     */
    @GetMapping("/me/play-sessions")
    ResponseEntity<Map<String, Object>> myPlaySessions(HttpServletRequest request,
                                                       @RequestParam(defaultValue = "1") int page,
                                                       @RequestParam(defaultValue = "20") int pageSize) {
        AuthUser current = auth.requireCurrent(request);
        // 钳制放在 controller：无库时的 Noop 也是同一份契约，别让测试环境和生产回出两种分页。
        int safePage = Math.max(1, page);
        int safeSize = Math.min(100, Math.max(1, pageSize));
        return ok(playSessions.view(current.userId, safePage, safeSize));
    }

    /**
     * 插件上报游玩事件（2026-12-02 新增）。
     *
     * <p>只给游戏服插件用：先校验 `X-Beiming-Node-Key`，再按 minecraftId 找绑定账号，
     * 最后写 play_sessions。前台没有任何接口能写这张表 —— 用户没法给自己伪造时长。
     *
     * <p>查不到绑定、重复 JOIN、没有对应 LEAVE 一律 202 静默忽略。回 4xx 只会让插件
     * 反复重试并刷告警，而这几种情况重试都不会变好。
     */
    @PostMapping("/internal/play-sessions/events")
    ResponseEntity<Map<String, Object>> ingestPlaySession(
            @RequestHeader(value = "X-Beiming-Node-Key", required = false) String nodeKey,
            @RequestBody(required = false) Map<String, Object> body) {
        if (playSessionKey == null || playSessionKey.isBlank() || !playSessionKey.equals(nodeKey)) {
            throw new ApiException(41007, HttpStatus.UNAUTHORIZED, "invalid internal key");
        }
        String event = field(body, "event").toUpperCase(Locale.ROOT);
        String serverName = field(body, "serverName");
        String playerName = field(body, "playerName");
        String minecraftId = field(body, "minecraftId");
        if (!"JOIN".equals(event) && !"LEAVE".equals(event)) {
            throw new ApiException(40001, HttpStatus.BAD_REQUEST, "event must be JOIN or LEAVE");
        }
        if (serverName.isBlank() || playerName.isBlank() || minecraftId.isBlank()) {
            throw new ApiException(40001, HttpStatus.BAD_REQUEST, "serverName/playerName/minecraftId required");
        }
        java.time.OffsetDateTime occurredAt;
        String rawOccurredAt = field(body, "occurredAt");
        try {
            occurredAt = rawOccurredAt.isBlank()
                    ? java.time.OffsetDateTime.now()
                    : java.time.OffsetDateTime.parse(rawOccurredAt);
        } catch (java.time.format.DateTimeParseException exception) {
            throw new ApiException(40001, HttpStatus.BAD_REQUEST, "occurredAt must be ISO-8601");
        }
        boolean applied = playSessionWriter.record(event, serverName, playerName, minecraftId, occurredAt);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("accepted", true);
        result.put("applied", applied);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(envelope(0, "accepted", result));
    }

    /** 上报接口的宽松取值：字符串原样、数字转字符串、null 当空串。 */
    private static String field(Map<String, Object> body, String key) {
        if (body == null) {
            return "";
        }
        Object value = body.get(key);
        return value == null ? "" : String.valueOf(value).trim();
    }

    /** 账号视图：形状与成员档案视图对齐，成员相关字段留空，前端无需分支。 */
    private Map<String, Object> accountView(String userId, String avatarUrl) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("memberId", null);
        map.put("userId", userId);
        map.put("displayNameSnapshot", null);
        map.put("authUserStatusSnapshot", "PENDING_PROFILE");
        map.put("authRolesSnapshot", List.of());
        map.put("avatarUrl", avatarUrl);
        map.put("minecraftId", null);
        map.put("minecraftUuid", null);
        map.put("skinUrl", null);
        map.put("group", null);
        map.put("status", "PENDING_PROFILE");
        map.put("visibility", "PRIVATE");
        map.put("joinedAt", null);
        map.put("bio", null);
        map.put("milestones", List.of());
        map.put("workSnapshots", List.of());
        map.put("createdAt", null);
        map.put("updatedAt", null);
        return map;
    }

    /**
     * 账号级头像上传：没有成员档案时走这里。
     * 只按魔术字节判型；先落盘再写库，写库失败删掉刚写的文件。
     */
    private Map<String, Object> uploadAccountAvatar(AuthUser current, byte[] bytes) throws java.io.IOException {
        if (bytes.length > AvatarStorage.MAX_BYTES) {
            throw ApiException.badRequest("file");
        }
        String extension = AvatarStorage.detectExtension(bytes);
        if (extension == null) {
            throw ApiException.badRequest("file");
        }
        String fileName = avatarStorage.store(current.userId, bytes, extension);
        String url = AvatarStorage.urlOf(fileName);
        try {
            accountAvatars.saveAvatarUrl(current.userId, url);
        } catch (RuntimeException e) {
            avatarStorage.delete(fileName);
            throw e;
        }
        return accountView(current.userId, url);
    }

    /** 账号级头像清除：只置空地址，磁盘文件保留。 */
    private Map<String, Object> removeAccountAvatar(AuthUser current) {
        String currentUrl = accountAvatars.avatarUrlOf(current.userId);
        if (currentUrl == null || currentUrl.isBlank()) {
            throw new ApiException(43216, HttpStatus.NOT_FOUND, "avatar not set");
        }
        accountAvatars.saveAvatarUrl(current.userId, null);
        return accountView(current.userId, null);
    }

    @PatchMapping("/me")
    ResponseEntity<Map<String, Object>> patchMe(HttpServletRequest request,
                                                @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        Map<String, Object> payload = store.updateSelf(current, request, bodyOrEmpty(body));
        ResponseEntity<Map<String, Object>> response = ok(payload);
        evidenceRecorder.recordMemberWrite(request, "PROFILE_SELF_UPDATED", payload, response.getStatusCode().value());
        return response;
    }

    /** 上传头像：只按魔术字节放行 png/jpg/gif/webp，2 MB 以内。 */
    @PostMapping("/me/avatar")
    ResponseEntity<Map<String, Object>> uploadAvatar(HttpServletRequest request,
                                                     @RequestParam(value = "file", required = false) org.springframework.web.multipart.MultipartFile file,
                                                     @RequestParam(value = "reason", required = false) String reason) throws java.io.IOException {
        AuthUser current = auth.requireCurrent(request);
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("file");
        }
        Map<String, Object> payload = store.hasProfile(current.userId)
                ? store.uploadAvatar(current, request, file.getBytes(), reason)
                : uploadAccountAvatar(current, file.getBytes());
        ResponseEntity<Map<String, Object>> response = ok(payload);
        evidenceRecorder.recordMemberWrite(request, "PROFILE_AVATAR_UPLOADED", payload, response.getStatusCode().value());
        return response;
    }

    /** 清除头像：只置空地址，磁盘旧文件保留。 */
    @DeleteMapping("/me/avatar")
    ResponseEntity<Map<String, Object>> deleteAvatar(HttpServletRequest request,
                                                     @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        Object rawReason = bodyOrEmpty(body).get("reason");
        String reason = rawReason == null ? null : String.valueOf(rawReason);
        String effectiveReason = reason == null || reason.isBlank() ? "用户清除头像" : reason;
        Map<String, Object> payload = store.hasProfile(current.userId)
                ? store.removeAvatar(current, request, effectiveReason)
                : removeAccountAvatar(current);
        ResponseEntity<Map<String, Object>> response = ok(payload);
        evidenceRecorder.recordMemberWrite(request, "PROFILE_AVATAR_REMOVED", payload, response.getStatusCode().value());
        return response;
    }

    /**
     * 读取头像文件。**免鉴权**：{@code <img src>} 带不上 Authorization 头。
     * 文件名走白名单，防路径穿越。
     */
    @GetMapping("/avatars/{fileName}")
    ResponseEntity<byte[]> avatar(@PathVariable String fileName) throws java.io.IOException {
        java.nio.file.Path path = avatarStorage.resolve(fileName)
                .orElseThrow(() -> new ApiException(43217, HttpStatus.NOT_FOUND, "avatar not found"));
        return ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(AvatarStorage.contentType(fileName)))
                .header("Cache-Control", "public, max-age=31536000, immutable")
                .body(java.nio.file.Files.readAllBytes(path));
    }

    @GetMapping("/admin/members")
    ResponseEntity<Map<String, Object>> adminMembers(HttpServletRequest request,
                                                     @RequestParam(defaultValue = "1") int page,
                                                     @RequestParam(defaultValue = "20") int pageSize,
                                                     @RequestParam(required = false) String keyword,
                                                     @RequestParam(required = false) String groupId,
                                                     @RequestParam(required = false) String status,
                                                     @RequestParam(required = false) String visibility,
                                                     @RequestParam(required = false) String sort) {
        AuthUser current = auth.requireCurrent(request);
        requireReader(current);
        return ok(store.adminMembers(page, pageSize, keyword, groupId, status, visibility, sort));
    }

    @GetMapping("/admin/members/{memberId}")
    ResponseEntity<Map<String, Object>> adminMember(HttpServletRequest request,
                                                    @PathVariable String memberId) {
        AuthUser current = auth.requireCurrent(request);
        requireReader(current);
        return ok(store.adminMember(memberId));
    }

    @PostMapping("/admin/members/activate")
    ResponseEntity<Map<String, Object>> activateMember(HttpServletRequest request,
                                                       @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireWriter(current);
        return created(store.activateMember(current, auth, request, bodyOrEmpty(body)));
    }

    @PatchMapping("/admin/members/{memberId}")
    ResponseEntity<Map<String, Object>> updateMember(HttpServletRequest request,
                                                     @PathVariable String memberId,
                                                     @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireWriter(current);
        return ok(store.updateMember(current, request, memberId, bodyOrEmpty(body)));
    }

    @PatchMapping("/admin/members/{memberId}/status")
    ResponseEntity<Map<String, Object>> updateStatus(HttpServletRequest request,
                                                     @PathVariable String memberId,
                                                     @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireWriter(current);
        Map<String, Object> payload = store.updateStatus(current, request, memberId, bodyOrEmpty(body));
        ResponseEntity<Map<String, Object>> response = ok(payload);
        evidenceRecorder.recordMemberWrite(request, "PROFILE_MEMBER_STATUS_CHANGED", payload, response.getStatusCode().value());
        return response;
    }

    @GetMapping("/admin/groups")
    ResponseEntity<Map<String, Object>> groups(HttpServletRequest request,
                                               @RequestParam(defaultValue = "false") boolean includeArchived) {
        AuthUser current = auth.requireCurrent(request);
        requireReader(current);
        return ok(mapOf("items", store.groups(includeArchived)));
    }

    @PostMapping("/admin/groups")
    ResponseEntity<Map<String, Object>> createGroup(HttpServletRequest request,
                                                    @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireWriter(current);
        Map<String, Object> payload = store.createGroup(current, request, bodyOrEmpty(body));
        ResponseEntity<Map<String, Object>> response = created(payload);
        evidenceRecorder.recordGroupWrite(request, "PROFILE_GROUP_CREATED", payload, response.getStatusCode().value());
        return response;
    }

    @PatchMapping("/admin/groups/{groupId}")
    ResponseEntity<Map<String, Object>> updateGroup(HttpServletRequest request,
                                                    @PathVariable String groupId,
                                                    @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireWriter(current);
        return ok(store.updateGroup(current, request, groupId, bodyOrEmpty(body)));
    }

    @PatchMapping("/admin/groups/{groupId}/archive")
    ResponseEntity<Map<String, Object>> archiveGroup(HttpServletRequest request,
                                                     @PathVariable String groupId,
                                                     @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireWriter(current);
        return ok(store.archiveGroup(current, request, groupId, bodyOrEmpty(body)));
    }

    @PutMapping("/admin/members/{memberId}/milestones")
    ResponseEntity<Map<String, Object>> replaceMilestones(HttpServletRequest request,
                                                          @PathVariable String memberId,
                                                          @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireWriter(current);
        return ok(store.replaceMilestones(current, request, memberId, bodyOrEmpty(body)));
    }

    @PutMapping("/admin/members/{memberId}/work-snapshots")
    ResponseEntity<Map<String, Object>> replaceWorks(HttpServletRequest request,
                                                     @PathVariable String memberId,
                                                     @RequestBody(required = false) Map<String, Object> body) {
        AuthUser current = auth.requireCurrent(request);
        requireWriter(current);
        return ok(store.replaceWorks(current, request, memberId, bodyOrEmpty(body)));
    }

    @GetMapping("/admin/members/{memberId}/audit-logs")
    ResponseEntity<Map<String, Object>> auditLogs(HttpServletRequest request,
                                                  @PathVariable String memberId,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int pageSize) {
        AuthUser current = auth.requireCurrent(request);
        if (!current.roles.contains("ADMIN") && !current.roles.contains("OWNER")) {
            throw new ApiException(42001, HttpStatus.FORBIDDEN, "role insufficient");
        }
        return ok(store.auditLogs(memberId, page, pageSize));
    }

    private void requireReader(AuthUser current) {
        if (!current.roles.contains("HELPER") && !current.roles.contains("ADMIN") && !current.roles.contains("OWNER")) {
            throw new ApiException(42001, HttpStatus.FORBIDDEN, "role insufficient");
        }
    }

    private void requireWriter(AuthUser current) {
        if (!current.roles.contains("ADMIN") && !current.roles.contains("OWNER")) {
            throw new ApiException(42001, HttpStatus.FORBIDDEN, "role insufficient");
        }
    }

    private ResponseEntity<Map<String, Object>> ok(Object data) {
        return ResponseEntity.ok(envelope(0, "success", data));
    }

    private ResponseEntity<Map<String, Object>> created(Object data) {
        return ResponseEntity.status(HttpStatus.CREATED).body(envelope(0, "success", data));
    }

    static Map<String, Object> envelope(int code, String message, Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        body.put("data", data);
        return body;
    }

    static Map<String, Object> bodyOrEmpty(Map<String, Object> body) {
        return body == null ? Map.of() : body;
    }

    static Map<String, Object> mapOf(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }
}

@Configuration
class ProfileEvidenceConfig {
    @Bean
    @ConditionalOnMissingBean
    ProfileFlowEvidenceRecorder profileFlowEvidenceRecorder() {
        return new NoopProfileFlowEvidenceRecorder();
    }

    @Bean
    ProfilePersistence profilePersistence(ObjectProvider<JdbcTemplate> jdbcTemplate, ObjectMapper objectMapper) {
        JdbcTemplate available = jdbcTemplate.getIfAvailable();
        if (available == null) {
            return new NoopProfilePersistence();
        }
        return new ProfilePostgresPersistence(available, objectMapper);
    }

    /**
     * 启动时把库里的成员与分组读回内存。
     *
     * <p>成员列表、成员详情、分组筛选这些读路径都走 {@code ProfileStore} 的内存 Map，
     * 而持久化层只实现了写。不读回的话，服务重启一次列表就变空——库里的数据还在，
     * 接口却查不到，表现为「数据莫名其妙消失了」。
     */
    /**
     * 给下游（whitelist 审批）提供真实的建档 + 激活能力。
     *
     * <p>此前 whitelist 审批只往 {@code profileActivation} 塞了一串编造字段
     * （{@code memberId = "member-" + userId}、{@code profileStatus = "ACTIVE"}），
     * 实际既没建档也没升级 auth 状态。真实用户走完全部准入流程后
     * {@code GET /profile/me} 仍回 43200、{@code GET /auth/me} 仍是 PENDING_PROFILE。
     *
     * <p>这里把「建档」与「auth 状态提升为 ACTIVE」绑成一个幂等操作交出去。
     */
    @Bean
    cn.beiming.core.ProfileActivationResolver profileActivationResolver(
            ProfileStore store,
            ProfileAuthContextProvider auth,
            org.springframework.beans.factory.ObjectProvider<cn.beiming.core.UserActivationResolver> userActivationResolver) {
        return (userId, reason) -> store.activateFromWhitelist(userId, auth, reason,
                userActivationResolver.getIfAvailable());
    }

    /**
     * 改昵称后把档案快照跟上（2026-12-10）。
     *
     * <p>{@code profile_members.display_name_snapshot} 是建档那一刻从 {@code auth_users} 抄下来的，
     * 此后没人同步：用户在自己档案页改昵称，公开名录、帖子/评论作者名永远停在旧名。
     * 存量行更差——注册早期写进去的是 {@code Usr<uuid>} 占位串。
     *
     * <p>只改快照这一列，不碰 bio / 头像 / 分组：那些是用户在档案页自己维护的，不能被一次改名覆盖。
     */
    @Bean
    cn.beiming.core.ProfileDisplayNameSync profileDisplayNameSync(ProfileStore store, ObjectProvider<JdbcTemplate> jdbcTemplate) {
        JdbcTemplate jdbc = jdbcTemplate.getIfAvailable();
        return (userId, displayName, reason) -> {
            String memberId = store.memberIdOfUser(userId);
            if (memberId == null) {
                // 账号还没考核通过、没有档案：改名本身是成功的，快照无从同步，跳过。
                return cn.beiming.core.ProfileDisplayNameSync.Result.skipped();
            }
            String next = displayName == null ? "" : displayName.trim();
            if (next.isEmpty() || store.displayNameSnapshotOf(memberId).equals(next)) {
                return cn.beiming.core.ProfileDisplayNameSync.Result.unchanged(memberId);
            }
            try {
                store.replaceDisplayNameSnapshot(memberId, next);
                if (jdbc != null) {
                    jdbc.update("UPDATE profile_members SET display_name_snapshot = ?, updated_at = now() WHERE member_id = ?",
                            next, memberId);
                }
            } catch (RuntimeException failure) {
                // 改名已经落库成功，快照同步失败不该把它整体回滚——调用方只记一条日志。
                return cn.beiming.core.ProfileDisplayNameSync.Result.failed(failure.getMessage());
            }
            return cn.beiming.core.ProfileDisplayNameSync.Result.updated(memberId);
        };
    }

    /**
     * 成员号只读查询（2026-12-06）。
     *
     * <p>activity 的 {@code requiresMember} 报名资格需要知道账号有没有建档，但
     * {@code ResolvedSession} 里没有成员号。这里按 core 的只读契约交出去，
     * 不额外暴露 profile 的写能力，也不让 activity 直接摸 profile 的表。
     */
    @Bean
    cn.beiming.core.MemberLookup memberLookup(ProfileStore store) {
        return userId -> java.util.Optional.ofNullable(store.memberIdByUserId(userId));
    }

    /**
     * 账号 → 档案状态只读查询（2026-12-16）。
     *
     * <p>onboarding / exam 通过 core 契约可选消费：切片测试未装配 profile 时拿不到实现，
     * 它们照旧只看桩 token 自带的 profileStatus。真实运行时由本 bean 提供真实档案状态，
     * 「已是成员不能重走准入 / 不能开考」的分支才会生效。
     */
    @Bean
    cn.beiming.core.MemberStatusLookup memberStatusLookup(ProfileStore store) {
        return store::memberStatusOf;
    }

    /**
     * 成员号 → 账号 id 的只读查询（2026-12-14）。
     *
     * <p>给 DM 的「从成员主页发私信」用：公开详情不下发 {@code userId}，
     * 前端只有 {@code memberId}，而建会话只认 {@code usr_}。翻不到就是没有这个成员档案，
     * 由调用方返回 404，不能把陌生字符串当账号用。
     *
     * <p>走静态持有者而不是 bean：这是后序模块查前序模块，与显示名那边同一个形状，
     * 理由见 {@link cn.beiming.core.MemberAccountHolder}。
     */
    @Bean
    Object memberAccountInstaller(ProfileStore store) {
        cn.beiming.core.MemberAccountHolder.install(
                memberId -> java.util.Optional.ofNullable(store.userIdOf(memberId)));
        return new Object();
    }


    @Bean
    ApplicationRunner profileHydrateFromStore(ProfileStore store) {
        return args -> store.hydrateFromStore();
    }

    /** 游玩记录查询：有库就用库，没库（测试）返回空视图。 */
    @Bean
    PlaySessionReader playSessionReader(ObjectProvider<JdbcTemplate> jdbcTemplate) {
        JdbcTemplate available = jdbcTemplate.getIfAvailable();
        return available == null ? new NoopPlaySessionReader() : new PostgresPlaySessionReader(available);
    }

    /**
     * 游玩记录写入（插件上报）。
     *
     * <p>缺库或缺 auth 侧的绑定查询时退化成 Noop：这种情况下上报一律 applied=false，
     * 插件回 202 安静过去，不影响游戏服本身。
     */
    @Bean
    PlaySessionWriter playSessionWriter(ObjectProvider<JdbcTemplate> jdbcTemplate,
                                        ObjectProvider<cn.beiming.core.MinecraftBindingLookup> bindings) {
        JdbcTemplate available = jdbcTemplate.getIfAvailable();
        cn.beiming.core.MinecraftBindingLookup lookup = bindings.getIfAvailable();
        if (available == null || lookup == null) {
            return new NoopPlaySessionWriter();
        }
        return new PostgresPlaySessionWriter(available, lookup);
    }
}

/**
 * 游玩记录只读查询（2026-12-01）。
 *
 * <p>数据由游戏服插件写进 {@code play_sessions}，官网这边一条也不生产。
 * 所以这里刻意只开读：官网没有任何接口能伪造一条「我今天玩了 8 小时」。
 */
interface PlaySessionReader {
    Map<String, Object> view(String userId, int page, int pageSize);
}

/**
 * 游玩记录写入口（2026-12-02）。
 *
 * <p>只有一个调用方：`POST /internal/play-sessions/events`（游戏服插件）。
 * 前台没有任何接口能写这张表 —— 用户没法给自己伪造时长。
 *
 * <p>两种事件都做成幂等的：
 * <ul>
 *   <li>JOIN：同一账号同一台服已经有一条 {@code left_at IS NULL} 的记录就不再新建。
 *       插件重连、热重载会重复上报 join，没有这道约束页面上会冒出好几条「在线中」。
 *       并发下靠部分唯一索引 {@code ux_play_sessions_open} 兜底，撞约束按「已在线」处理。</li>
 *   <li>LEAVE：取最新一条未结束记录补 {@code left_at} 与 {@code duration_seconds}；
 *       没有未结束记录就是空操作（插件重启后可能先收到 quit）。</li>
 * </ul>
 */
interface PlaySessionWriter {
    /**
     * @return 这次事件是否真的改了库（false = 幂等忽略 / 玩家没绑定账号 / 无库）
     */
    boolean record(String event, String serverName, String playerName, String minecraftId,
                   java.time.OffsetDateTime occurredAt);
}

/** 无数据库（单元测试 / 内存模式）时什么都不写。 */
class NoopPlaySessionWriter implements PlaySessionWriter {
    @Override
    public boolean record(String event, String serverName, String playerName, String minecraftId,
                          java.time.OffsetDateTime occurredAt) {
        return false;
    }
}

class PostgresPlaySessionWriter implements PlaySessionWriter {
    private final JdbcTemplate jdbc;
    private final cn.beiming.core.MinecraftBindingLookup bindings;

    PostgresPlaySessionWriter(JdbcTemplate jdbc, cn.beiming.core.MinecraftBindingLookup bindings) {
        this.jdbc = jdbc;
        this.bindings = bindings;
    }

    @Override
    public boolean record(String event, String serverName, String playerName, String minecraftId,
                          java.time.OffsetDateTime occurredAt) {
        // 未绑定账号的玩家：记了也没人看，还白占库。返回 false 让接口回 202 applied=false。
        String userId = bindings.userIdOfMinecraftId(minecraftId).orElse(null);
        if (userId == null) {
            return false;
        }
        java.sql.Timestamp at = java.sql.Timestamp.from(occurredAt.toInstant());
        if ("JOIN".equals(event)) {
            try {
                int inserted = jdbc.update("""
                        INSERT INTO play_sessions (session_id, user_id, server_name, player_name, joined_at, source, created_at)
                        SELECT ?, ?, ?, ?, ?, 'PLUGIN', now()
                        WHERE NOT EXISTS (
                            SELECT 1 FROM play_sessions
                             WHERE user_id = ? AND server_name = ? AND left_at IS NULL
                        )
                        """,
                        java.util.UUID.randomUUID(), userId, serverName, playerName, at,
                        userId, serverName);
                return inserted > 0;
            } catch (org.springframework.dao.DuplicateKeyException alreadyOpen) {
                // 并发两次 join：唯一索引挡住第二条，语义上就是「已经在线」，不算失败。
                return false;
            }
        }
        int updated = jdbc.update("""
                UPDATE play_sessions
                   SET left_at = ?,
                       duration_seconds = GREATEST(0, EXTRACT(EPOCH FROM (? - joined_at))::int)
                 WHERE session_id = (
                       SELECT session_id FROM play_sessions
                        WHERE user_id = ? AND server_name = ? AND left_at IS NULL
                        ORDER BY joined_at DESC
                        LIMIT 1)
                """, at, at, userId, serverName);
        return updated > 0;
    }
}

/** 无数据库时（单元测试）的退化实现：形状与真实返回一致，前端无需分支。 */
class NoopPlaySessionReader implements PlaySessionReader {
    @Override
    public Map<String, Object> view(String userId, int page, int pageSize) {
        return emptyView(page, pageSize);
    }

    static Map<String, Object> emptyView(int page, int pageSize) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalSeconds", 0L);
        summary.put("sessionCount", 0);
        summary.put("playingNow", null);
        summary.put("lastPlayedAt", null);
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("summary", summary);
        map.put("sessions", List.of());
        map.put("page", page);
        map.put("pageSize", pageSize);
        map.put("total", 0);
        return map;
    }
}

class PostgresPlaySessionReader implements PlaySessionReader {
    private final JdbcTemplate jdbc;

    PostgresPlaySessionReader(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<String, Object> view(String userId, int page, int pageSize) {
        int requestedPage = Math.max(1, page);
        int size = Math.min(100, Math.max(1, pageSize));
        int offset = (requestedPage - 1) * size;

        Map<String, Object> summary = new LinkedHashMap<>();
        jdbc.query("SELECT COALESCE(SUM(duration_seconds), 0) AS total_seconds, COUNT(*) AS session_count, MAX(joined_at) AS last_played FROM play_sessions WHERE user_id = ?",
                rs -> {
                    if (rs.next()) {
                        summary.put("totalSeconds", rs.getLong("total_seconds"));
                        summary.put("sessionCount", rs.getInt("session_count"));
                        java.sql.Timestamp lastPlayed = rs.getTimestamp("last_played");
                        summary.put("lastPlayedAt", lastPlayed == null ? null : lastPlayed.toInstant().toString());
                    }
                    return null;
                }, userId);
        summary.putIfAbsent("totalSeconds", 0L);
        summary.putIfAbsent("sessionCount", 0);
        summary.putIfAbsent("lastPlayedAt", null);

        // 在线中：left_at 为空即未下线。唯一索引保证同一台服最多一条。
        List<Map<String, Object>> playing = jdbc.query(
                "SELECT server_name, player_name, joined_at FROM play_sessions WHERE user_id = ? AND left_at IS NULL ORDER BY joined_at DESC LIMIT 1",
                (rs, rowNum) -> {
                    Map<String, Object> map = new LinkedHashMap<>();
                    map.put("serverName", rs.getString("server_name"));
                    map.put("playerName", rs.getString("player_name"));
                    map.put("joinedAt", rs.getTimestamp("joined_at").toInstant().toString());
                    return map;
                }, userId);
        summary.put("playingNow", playing.isEmpty() ? null : playing.get(0));

        Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM play_sessions WHERE user_id = ?", Integer.class, userId);

        List<Map<String, Object>> sessions = jdbc.query(
                "SELECT session_id, server_name, player_name, joined_at, left_at, duration_seconds FROM play_sessions WHERE user_id = ? ORDER BY joined_at DESC LIMIT ? OFFSET ?",
                (rs, rowNum) -> {
                    Map<String, Object> map = new LinkedHashMap<>();
                    map.put("sessionId", String.valueOf(rs.getObject("session_id")));
                    map.put("serverName", rs.getString("server_name"));
                    map.put("playerName", rs.getString("player_name"));
                    map.put("joinedAt", rs.getTimestamp("joined_at").toInstant().toString());
                    java.sql.Timestamp leftAt = rs.getTimestamp("left_at");
                    map.put("leftAt", leftAt == null ? null : leftAt.toInstant().toString());
                    Object duration = rs.getObject("duration_seconds");
                    map.put("durationSeconds", duration == null ? null : ((Number) duration).longValue());
                    return map;
                }, userId, size, offset);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("summary", summary);
        result.put("sessions", sessions);
        result.put("page", requestedPage);
        result.put("pageSize", size);
        result.put("total", total == null ? 0 : total);
        return result;
    }
}

interface ProfileFlowEvidenceRecorder {
    void recordMemberWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);

    void recordGroupWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);
}

class NoopProfileFlowEvidenceRecorder implements ProfileFlowEvidenceRecorder {
    @Override
    public void recordMemberWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void recordGroupWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }
}

interface ProfilePersistence {
    void resetForTests();

    /**
     * 启动时读回全部成员与分组。读路径走内存 Map，不读回则重启后列表为空，
     * 而库里数据还在——表现为「重启一次数据就没了」。
     */
    java.util.List<MemberProfile> loadMembers();

    java.util.List<MemberGroup> loadGroups();

    void seedGroup(MemberGroup group);

    void seedMember(MemberProfile profile);

    Map<String, Object> replay(String actorUserId, String scope, String idempotencyKey, String fingerprint);

    void persistMemberWrite(HttpServletRequest request, AuthUser actor, MemberProfile profile, String action, String reason, Set<String> changedFields, String beforeState, String afterState, String idempotencyKey, String fingerprint, Map<String, Object> payload, int responseCode);

    void persistGroupWrite(HttpServletRequest request, AuthUser actor, MemberGroup group, String action, String reason, Set<String> changedFields, String beforeState, String afterState, String idempotencyKey, String fingerprint, Map<String, Object> payload, int responseCode);

    void persistMilestonesReplace(HttpServletRequest request, AuthUser actor, MemberProfile profile, String reason, String beforeState, String afterState, int responseCode);

    void persistWorksReplace(HttpServletRequest request, AuthUser actor, MemberProfile profile, String reason, String beforeState, String afterState, int responseCode);
}

class NoopProfilePersistence implements ProfilePersistence {
    @Override
    public void resetForTests() {
    }

    @Override
    public void seedGroup(MemberGroup group) {
    }

    @Override
    public void seedMember(MemberProfile profile) {
    }

    @Override
    public java.util.List<MemberProfile> loadMembers() {
        return java.util.List.of();
    }

    @Override
    public java.util.List<MemberGroup> loadGroups() {
        return java.util.List.of();
    }

    @Override
    public Map<String, Object> replay(String actorUserId, String scope, String idempotencyKey, String fingerprint) {
        return null;
    }

    @Override
    public void persistMemberWrite(HttpServletRequest request, AuthUser actor, MemberProfile profile, String action, String reason, Set<String> changedFields, String beforeState, String afterState, String idempotencyKey, String fingerprint, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void persistGroupWrite(HttpServletRequest request, AuthUser actor, MemberGroup group, String action, String reason, Set<String> changedFields, String beforeState, String afterState, String idempotencyKey, String fingerprint, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void persistMilestonesReplace(HttpServletRequest request, AuthUser actor, MemberProfile profile, String reason, String beforeState, String afterState, int responseCode) {
    }

    @Override
    public void persistWorksReplace(HttpServletRequest request, AuthUser actor, MemberProfile profile, String reason, String beforeState, String afterState, int responseCode) {
    }
}

class ProfilePostgresPersistence implements ProfilePersistence {
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    ProfilePostgresPersistence(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public void resetForTests() {
        jdbc.update("DELETE FROM profile_member_work_snapshots");
        jdbc.update("DELETE FROM profile_member_milestones");
        jdbc.update("DELETE FROM profile_members");
        jdbc.update("DELETE FROM profile_member_groups");
        jdbc.update("DELETE FROM app_idempotency_records WHERE scope LIKE 'profile.%'");
        jdbc.update("DELETE FROM app_audit_logs WHERE action LIKE 'PROFILE_%'");
        jdbc.update("DELETE FROM app_request_logs WHERE path LIKE '/api/v1/profile%'");
    }

    @Override
    @Transactional
    public void seedGroup(MemberGroup group) {
        upsertGroup(group);
    }

    @Override
    @Transactional
    public void seedMember(MemberProfile profile) {
        upsertMember(profile);
        replaceMilestones(profile);
        replaceWorks(profile);
    }

    @Override
    public java.util.List<MemberProfile> loadMembers() {
        java.util.List<MemberProfile> loaded = new java.util.ArrayList<>();
        java.util.Map<String, MemberProfile> byMemberId = new java.util.LinkedHashMap<>();
        jdbc.query("""
                SELECT member_id, user_id, display_name_snapshot, auth_user_status_snapshot, auth_roles_snapshot::text,
                       avatar_url, minecraft_id, minecraft_uuid, skin_url, group_id, status, visibility,
                       joined_at, bio, admin_note, created_at, updated_at, archived_at,
                       review_direction, modpack_tags::text
                FROM profile_members
                """, result -> {
            MemberProfile profile = new MemberProfile(
                    result.getString("member_id"),
                    result.getString("user_id"),
                    result.getString("display_name_snapshot"),
                    result.getString("auth_user_status_snapshot"),
                    readRoles(result.getString("auth_roles_snapshot")),
                    result.getString("avatar_url"),
                    result.getString("minecraft_id"),
                    result.getString("minecraft_uuid"),
                    result.getString("skin_url"),
                    result.getString("group_id"),
                    result.getString("status"),
                    result.getString("visibility"),
                    instantOf(result.getTimestamp("joined_at")),
                    result.getString("bio"),
                    result.getString("admin_note"),
                    instantOf(result.getTimestamp("created_at")),
                    instantOf(result.getTimestamp("updated_at")),
                    result.getTimestamp("archived_at") == null ? null : instantOf(result.getTimestamp("archived_at")));
            profile.reviewDirection = result.getString("review_direction");
            profile.modpackTags = readStringList(result.getString("modpack_tags"));
            byMemberId.put(profile.memberId, profile);
            loaded.add(profile);
        });
        if (byMemberId.isEmpty()) {
            return loaded;
        }
        // 里程碑与作品是成员的子集合，两次整表查询后挂回，避免 N+1
        jdbc.query("""
                SELECT milestone_id, member_id, type, title, description, happened_at, public_visible, sort_order, created_at, updated_at
                FROM profile_member_milestones
                ORDER BY member_id, sort_order
                """, result -> {
            MemberProfile owner = byMemberId.get(result.getString("member_id"));
            if (owner != null) {
                owner.milestones.add(new MemberMilestone(
                        result.getString("milestone_id"),
                        result.getString("type"),
                        result.getString("title"),
                        result.getString("description"),
                        instantOf(result.getTimestamp("happened_at")),
                        result.getBoolean("public_visible"),
                        result.getInt("sort_order"),
                        instantOf(result.getTimestamp("created_at")),
                        instantOf(result.getTimestamp("updated_at"))));
            }
        });
        jdbc.query("""
                SELECT work_id, member_id, type, title, summary, cover_url, source_module, source_id, public_visible, sort_order, created_at, updated_at
                FROM profile_member_work_snapshots
                ORDER BY member_id, sort_order
                """, result -> {
            MemberProfile owner = byMemberId.get(result.getString("member_id"));
            if (owner != null) {
                owner.works.add(new MemberWork(
                        result.getString("work_id"),
                        result.getString("type"),
                        result.getString("title"),
                        result.getString("summary"),
                        result.getString("cover_url"),
                        result.getString("source_module"),
                        result.getString("source_id"),
                        result.getBoolean("public_visible"),
                        result.getInt("sort_order"),
                        instantOf(result.getTimestamp("created_at")),
                        instantOf(result.getTimestamp("updated_at"))));
            }
        });
        return loaded;
    }

    @Override
    public java.util.List<MemberGroup> loadGroups() {
        java.util.List<MemberGroup> loaded = new java.util.ArrayList<>();
        jdbc.query("""
                SELECT group_id, name, description, color, sort_order, archived, created_at, updated_at, archived_at
                FROM profile_member_groups
                """, (org.springframework.jdbc.core.RowCallbackHandler) result -> loaded.add(new MemberGroup(
                result.getString("group_id"),
                result.getString("name"),
                result.getString("description"),
                result.getString("color"),
                result.getInt("sort_order"),
                result.getBoolean("archived"),
                instantOf(result.getTimestamp("created_at")),
                instantOf(result.getTimestamp("updated_at")),
                result.getTimestamp("archived_at") == null ? null : instantOf(result.getTimestamp("archived_at")))));
        return loaded;
    }

    @Override
    public Map<String, Object> replay(String actorUserId, String scope, String idempotencyKey, String fingerprint) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT request_fingerprint, response_body::text
                FROM app_idempotency_records
                WHERE actor_user_id = ? AND scope = ? AND idempotency_key = ?
                """, actorUserId, scope, idempotencyKey);
        if (rows.isEmpty()) {
            return null;
        }
        String storedFingerprint = String.valueOf(rows.getFirst().get("request_fingerprint"));
        if (!Objects.equals(storedFingerprint, fingerprint)) {
            throw new ApiException(43002, HttpStatus.CONFLICT, "idempotency conflict");
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> envelope = objectMapper.readValue(String.valueOf(rows.getFirst().get("response_body")), Map.class);
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) envelope.get("data");
            return data;
        } catch (IOException exception) {
            throw new IllegalStateException("failed to parse profile idempotency response", exception);
        }
    }

    @Override
    @Transactional
    public void persistMemberWrite(HttpServletRequest request, AuthUser actor, MemberProfile profile, String action, String reason, Set<String> changedFields, String beforeState, String afterState, String idempotencyKey, String fingerprint, Map<String, Object> payload, int responseCode) {
        upsertMember(profile);
        replaceMilestones(profile);
        replaceWorks(profile);
        insertAudit(request, actor, profile.memberId, "MEMBER_PROFILE", action, reason, changedFields, beforeState, afterState);
        if (idempotencyKey != null) {
            insertIdempotency(actor.userId, scopeFor(action), idempotencyKey, fingerprint, responseCode, payload);
        }
        insertRequestLog(request, actor.userId, responseCode);
    }

    @Override
    @Transactional
    public void persistGroupWrite(HttpServletRequest request, AuthUser actor, MemberGroup group, String action, String reason, Set<String> changedFields, String beforeState, String afterState, String idempotencyKey, String fingerprint, Map<String, Object> payload, int responseCode) {
        upsertGroup(group);
        insertAudit(request, actor, group.id, "MEMBER_GROUP", action, reason, changedFields, beforeState, afterState);
        if (idempotencyKey != null) {
            insertIdempotency(actor.userId, scopeFor(action), idempotencyKey, fingerprint, responseCode, payload);
        }
        insertRequestLog(request, actor.userId, responseCode);
    }

    @Override
    @Transactional
    public void persistMilestonesReplace(HttpServletRequest request, AuthUser actor, MemberProfile profile, String reason, String beforeState, String afterState, int responseCode) {
        upsertMember(profile);
        replaceMilestones(profile);
        insertAudit(request, actor, profile.memberId, "MEMBER_PROFILE", "PROFILE_MEMBER_MILESTONES_REPLACED", reason, Set.of("items"), beforeState, afterState);
        insertRequestLog(request, actor.userId, responseCode);
    }

    @Override
    @Transactional
    public void persistWorksReplace(HttpServletRequest request, AuthUser actor, MemberProfile profile, String reason, String beforeState, String afterState, int responseCode) {
        upsertMember(profile);
        replaceWorks(profile);
        insertAudit(request, actor, profile.memberId, "MEMBER_PROFILE", "PROFILE_MEMBER_WORKS_REPLACED", reason, Set.of("items"), beforeState, afterState);
        insertRequestLog(request, actor.userId, responseCode);
    }

    private void upsertGroup(MemberGroup group) {
        jdbc.update("""
                INSERT INTO profile_member_groups(id, group_id, name, name_normalized, description, color, sort_order, archived, created_at, updated_at, archived_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (group_id) DO UPDATE SET name = EXCLUDED.name, name_normalized = EXCLUDED.name_normalized, description = EXCLUDED.description, color = EXCLUDED.color, sort_order = EXCLUDED.sort_order, archived = EXCLUDED.archived, updated_at = EXCLUDED.updated_at, archived_at = EXCLUDED.archived_at
                """,
                UUID.randomUUID(), group.id, group.name, normalize(group.name), group.description, group.color, group.sortOrder, group.archived,
                timestamp(group.createdAt), timestamp(group.updatedAt), timestamp(group.archivedAt));
    }

    private void upsertMember(MemberProfile profile) {
        jdbc.update("""
                INSERT INTO profile_members(id, member_id, user_id, display_name_snapshot, auth_user_status_snapshot, auth_roles_snapshot, avatar_url, minecraft_id, minecraft_uuid, skin_url, group_id, status, visibility, joined_at, bio, admin_note, created_at, updated_at, archived_at, review_direction, modpack_tags)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
                ON CONFLICT (member_id) DO UPDATE SET display_name_snapshot = EXCLUDED.display_name_snapshot, auth_user_status_snapshot = EXCLUDED.auth_user_status_snapshot, auth_roles_snapshot = EXCLUDED.auth_roles_snapshot, avatar_url = EXCLUDED.avatar_url, minecraft_id = EXCLUDED.minecraft_id, minecraft_uuid = EXCLUDED.minecraft_uuid, skin_url = EXCLUDED.skin_url, group_id = EXCLUDED.group_id, status = EXCLUDED.status, visibility = EXCLUDED.visibility, joined_at = EXCLUDED.joined_at, bio = EXCLUDED.bio, admin_note = EXCLUDED.admin_note, updated_at = EXCLUDED.updated_at, archived_at = EXCLUDED.archived_at, review_direction = EXCLUDED.review_direction, modpack_tags = EXCLUDED.modpack_tags
                """,
                UUID.randomUUID(), profile.memberId, profile.userId, profile.displayNameSnapshot, profile.authUserStatusSnapshot,
                json(new ArrayList<>(profile.authRolesSnapshot)), profile.avatarUrl, profile.minecraftId, profile.minecraftUuid, profile.skinUrl,
                profile.groupId, profile.status, profile.visibility, timestamp(profile.joinedAt), profile.bio, profile.adminNote,
                timestamp(profile.createdAt), timestamp(profile.updatedAt), timestamp(profile.archivedAt),
                profile.reviewDirection, json(new ArrayList<>(profile.modpackTags)));
    }

    private void replaceMilestones(MemberProfile profile) {
        jdbc.update("DELETE FROM profile_member_milestones WHERE member_id = ?", profile.memberId);
        for (MemberMilestone item : profile.milestones) {
            jdbc.update("""
                    INSERT INTO profile_member_milestones(id, milestone_id, member_id, type, title, description, happened_at, public_visible, sort_order, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    UUID.randomUUID(), item.id, profile.memberId, item.type, item.title, item.description, timestamp(item.happenedAt),
                    item.publicVisible, item.sortOrder, timestamp(item.createdAt), timestamp(item.updatedAt));
        }
    }

    private void replaceWorks(MemberProfile profile) {
        jdbc.update("DELETE FROM profile_member_work_snapshots WHERE member_id = ?", profile.memberId);
        for (MemberWork item : profile.works) {
            jdbc.update("""
                    INSERT INTO profile_member_work_snapshots(id, work_id, member_id, type, title, summary, cover_url, source_module, source_id, public_visible, sort_order, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    UUID.randomUUID(), item.id, profile.memberId, item.type, item.title, item.summary, item.coverUrl, item.sourceModule, item.sourceId,
                    item.publicVisible, item.sortOrder, timestamp(item.createdAt), timestamp(item.updatedAt));
        }
    }

    private void insertAudit(HttpServletRequest request, AuthUser actor, String targetId, String targetType, String action, String reason, Set<String> changedFields, String beforeState, String afterState) {
        jdbc.update("""
                INSERT INTO app_audit_logs(id, request_id, actor_user_id, actor_role, actor_permissions, source_ip, target_type, target_id, action, risk_level, reason, params_summary, before_state, after_state, result, failure_reason, created_at)
                VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, 'MEDIUM', ?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb), 'SUCCESS', NULL, now())
                """,
                UUID.randomUUID(), requestId(request), actor.userId, String.join(",", actor.roles), json(new ArrayList<>(actor.permissions)), sourceIp(request),
                targetType, targetId, action, reason, json(Map.of("fields", changedFields.stream().sorted().toList())), nullableJson(beforeState), nullableJson(afterState));
    }

    private void insertIdempotency(String actorUserId, String scope, String idempotencyKey, String fingerprint, int responseCode, Map<String, Object> payload) {
        jdbc.update("""
                INSERT INTO app_idempotency_records(id, actor_user_id, scope, idempotency_key, request_fingerprint, response_code, response_body, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), now(), now() + interval '24 hours')
                ON CONFLICT (actor_user_id, scope, idempotency_key) DO NOTHING
                """,
                UUID.randomUUID(), actorUserId, scope, idempotencyKey, fingerprint, responseCode, json(ProfileController.envelope(0, "success", payload)));
    }

    private void insertRequestLog(HttpServletRequest request, String actorUserId, int responseCode) {
        // 跨模块调用（白名单审批 → 建档）没有 HTTP 请求可记；请求日志属于真实请求的产物，
        // 此处跳过而不是伪造一条 method/path 为空的记录。
        if (request == null) {
            return;
        }
        jdbc.update("""
                INSERT INTO app_request_logs(id, request_id, method, path, actor_user_id, source_ip, response_code, result, failure_reason, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'SUCCESS', NULL, now())
                ON CONFLICT (request_id) DO NOTHING
                """,
                UUID.randomUUID(), requestId(request), request.getMethod(), request.getRequestURI(), actorUserId, sourceIp(request), responseCode);
    }

    private String scopeFor(String action) {
        return switch (action) {
            case "PROFILE_GROUP_CREATED" -> "profile.group.create";
            case "PROFILE_GROUP_UPDATED" -> "profile.group.patch";
            case "PROFILE_GROUP_ARCHIVED" -> "profile.group.archive";
            case "PROFILE_MEMBER_ACTIVATED" -> "profile.member.activate";
            case "PROFILE_MEMBER_UPDATED" -> "profile.member.patch";
            case "PROFILE_MEMBER_STATUS_CHANGED" -> "profile.member.status";
            default -> "profile.write";
        };
    }

    private String requestId(HttpServletRequest request) {
        // 跨模块调用（白名单审批 → 建档）没有 HttpServletRequest，不能直接解引用。
        if (request == null) {
            return RequestIdFilter.currentRequestId();
        }
        String value = request.getHeader("X-Request-Id");
        return value == null || value.isBlank() ? RequestIdFilter.currentRequestId() : value;
    }

    private String sourceIp(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? null : remote;
    }

    private String normalize(String value) {
        return value.toLowerCase(Locale.ROOT);
    }

    private String nullableJson(String value) {
        return value == null ? null : json(Map.of("value", value));
    }

    private OffsetDateTime timestamp(Instant value) {
        return value == null ? null : OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("failed to serialize profile PostgreSQL jsonb value", exception);
        }
    }

    /** 读 jsonb 角色数组。用 TypeReference 保留元素类型，List.class 会擦除泛型。 */
    private Set<String> readRoles(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return new LinkedHashSet<>();
        }
        try {
            return new LinkedHashSet<>(objectMapper.readValue(rawJson,
                    new com.fasterxml.jackson.core.type.TypeReference<ArrayList<String>>() { }));
        } catch (Exception exception) {
            throw new IllegalStateException("failed to read profile roles snapshot", exception);
        }
    }

    /** 读 jsonb 字符串数组（整合包服标签）。 */
    private List<String> readStringList(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return new ArrayList<>();
        }
        try {
            return new ArrayList<>(objectMapper.readValue(rawJson,
                    new com.fasterxml.jackson.core.type.TypeReference<ArrayList<String>>() { }));
        } catch (Exception exception) {
            throw new IllegalStateException("failed to read profile string list", exception);
        }
    }

    private static Instant instantOf(java.sql.Timestamp value) {
        return value == null ? Instant.now() : value.toInstant();
    }
}

@Service
class ProfileAuthContextProvider {
    private static final Pattern REQUEST_ID_PATTERN = Pattern.compile("[A-Za-z0-9_.:-]{1,128}");
    private static final Pattern MINECRAFT_UUID_PATTERN = Pattern.compile("[a-f0-9]{32}");
    private static final Set<String> VALID_ROLES = Set.of("OWNER", "ADMIN", "HELPER", "USER");
    private static final Set<String> VALID_PERMISSIONS = Set.of("NODE_READ", "NODE_WRITE", "CONTAINER_OPERATE", "VM_OPERATE", "FILE_MANAGE", "TERMINAL_ACCESS", "HIGH_RISK_APPROVE");
    private final Map<String, AuthUser> usersByToken = new ConcurrentHashMap<>();
    private final Map<String, AuthUser> targetsByUserId = new ConcurrentHashMap<>();
    private final Set<String> missingTargets = ConcurrentHashMap.newKeySet();
    private boolean failCurrentUnavailable;
    private boolean failCurrentTimeout;
    private boolean failCurrentIncompatible;
    private boolean failTargetUnavailable;
    private boolean failTargetTimeout;
    private boolean failTargetIncompatible;
    private int writeCallCount;

    /**
     * 真实会话解析入口。
     *
     * <p>可选注入：只加载 profile 的测试上下文里没有 auth 模块，强制依赖会让应用起不来。
     * 拿不到时退回原有的 {@code usersByToken} 行为。
     */
    private final org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> sessionResolver;
    private final boolean stubTokensEnabled;
    /**
     * 账号快照查询（2026-12-16）。可选注入：只加载 profile 的测试上下文没有 auth 模块，
     * 拿不到实现时 targetUser 退回原有内存桩 / defaultTarget 行为。
     */
    private final org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthUserSnapshotLookup> userSnapshotLookup;

    ProfileAuthContextProvider(
            org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> sessionResolver,
            org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthUserSnapshotLookup> userSnapshotLookup,
            @org.springframework.beans.factory.annotation.Value("${profile.auth.stub-tokens-enabled:false}") boolean stubTokensEnabled) {
        this.sessionResolver = sessionResolver;
        this.userSnapshotLookup = userSnapshotLookup;
        this.stubTokensEnabled = stubTokensEnabled;
        // 桩 token 仍要预置，测试靠它认证；生产走真实会话解析，桩不会被命中。
        reset();
    }

    synchronized void reset() {
        usersByToken.clear();
        targetsByUserId.clear();
        missingTargets.clear();
        failCurrentUnavailable = false;
        failCurrentTimeout = false;
        failCurrentIncompatible = false;
        failTargetUnavailable = false;
        failTargetTimeout = false;
        failTargetIncompatible = false;
        writeCallCount = 0;
        seedToken("owner-token", "owner", "Owner", List.of("OWNER"), "ACTIVE", null);
        seedToken("admin-token", "admin", "Admin", List.of("ADMIN"), "ACTIVE", null);
        seedToken("helper-token", "helper", "Helper", List.of("HELPER"), "ACTIVE", null);
        seedToken("user-token", "user", "User", List.of("USER"), "ACTIVE", null);
        seedToken("active-member-token", "active_member", "Active Member", List.of("USER"), "ACTIVE", mc("ActiveMc", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
        seedToken("no-profile-token", "user_without_profile", "No Profile", List.of("USER"), "ACTIVE", null);
        seedToken("archived-member-token", "archived_member", "Archived Member", List.of("USER"), "ACTIVE", null);
        seedTarget("target_user", "Target User", "PENDING_PROFILE", mc("TargetMc", "dddddddddddddddddddddddddddddddd"));
        seedTarget("another_target", "Another Target", "PENDING_PROFILE", mc("AnotherMc", "eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee"));
        seedTarget("owner_target", "Owner Target", "ACTIVE", mc("OwnerMc", "ffffffffffffffffffffffffffffffff"));
        seedTarget("group_target", "Group Target", "ACTIVE", mc("GroupTargetMc", "11111111111111111111111111111111"));
        seedTarget("mc_conflict_user", "Conflict User", "ACTIVE", mc("ActiveMc", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
        seedTarget("race_user", "Race User", "ACTIVE", mc("RaceMc", "22222222222222222222222222222222"));
        seedTarget("audit_fail_target", "Audit Fail", "ACTIVE", mc("AuditFailMc", "33333333333333333333333333333333"));
        seedTarget("unavailable_target", "Unavailable Target", "ACTIVE", mc("UnavailableMc", "44444444444444444444444444444444"));
        seedTarget("timeout_target", "Timeout Target", "ACTIVE", mc("TimeoutMc", "55555555555555555555555555555555"));
        seedTarget("bad_target", "Bad Target", "ACTIVE", mc("BadMc", "66666666666666666666666666666666"));
        seedTarget("helper_target", "Helper Target", "ACTIVE", mc("HelperMc", "77777777777777777777777777777777"));
    }

    private void seedToken(String token, String userId, String displayName, List<String> roles, String status, MinecraftBinding binding) {
        usersByToken.put(token, new AuthUser(userId, displayName, new LinkedHashSet<>(roles), new LinkedHashSet<>(), status, binding));
    }

    private void seedTarget(String userId, String displayName, String status, MinecraftBinding binding) {
        targetsByUserId.put(userId, new AuthUser(userId, displayName, new LinkedHashSet<>(List.of("USER")), new LinkedHashSet<>(), status, binding));
    }

    AuthUser requireCurrent(HttpServletRequest request) {
        String gatewayRequestId = request.getHeader("X-Gateway-Internal-Request-Id");
        if (gatewayRequestId != null) {
            return requireGatewayContext(request, gatewayRequestId);
        }
        return requireCurrent(request.getHeader("Authorization"));
    }

    /**
     * 可选会话解析（2026-12-14）：没头、格式错、过期、下游不可用统统返回 empty，不抛异常。
     *
     * <p>给「匿名也能访问、但登录后行为不同」的端点用 —— 目前只有公开成员详情要算
     * {@code canMessage}。单独写一个而不是让调用方 try/catch：{@link #requireCurrent(String)}
     * 抛的 {@code ApiException} 有 41000/41003/46200 三种语义，逐个捕获会把
     * 「哪个失败该被当成匿名」这件事散到每个端点里去。
     */
    Optional<AuthUser> optionalCurrentUser(String authorization) {
        if (authorization == null || authorization.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(requireCurrent(authorization));
        } catch (ApiException exception) {
            return Optional.empty();
        }
    }

    AuthUser requireCurrent(String authorization) {
        if (authorization == null || authorization.isBlank()) {
            throw new ApiException(41000, HttpStatus.UNAUTHORIZED, "unauthenticated");
        }
        if (!authorization.startsWith("Bearer ")) {
            throw new ApiException(41003, HttpStatus.UNAUTHORIZED, "invalid token format");
        }
        if (failCurrentUnavailable) {
            failCurrentUnavailable = false;
            throw new ApiException(46200, HttpStatus.BAD_GATEWAY, "auth unavailable");
        }
        if (failCurrentTimeout) {
            failCurrentTimeout = false;
            throw new ApiException(46201, HttpStatus.GATEWAY_TIMEOUT, "auth timeout");
        }
        if (failCurrentIncompatible) {
            failCurrentIncompatible = false;
            throw new ApiException(46202, HttpStatus.BAD_GATEWAY, "auth incompatible");
        }
        String rawToken = authorization.substring("Bearer ".length());

        // 真实会话优先：登录拿到的 ses_* token 由核心 auth 解析出真实用户。
        // 不先走这一步，profile 对真实用户永远返回 41001 —— 因为 usersByToken
        // 只是内存里的测试桩，真实 token 从来不在里面。
        cn.beiming.core.AuthSessionResolver resolver = sessionResolver.getIfAvailable();
        if (resolver != null) {
            cn.beiming.core.AuthSessionResolver.ResolvedSession resolved = resolver.resolve(authorization);
            if (resolved != null) {
                java.util.Set<String> roles = new java.util.LinkedHashSet<>();
                if (resolved.role() != null && !resolved.role().isBlank()) {
                    roles.add(resolved.role());
                }
                return new AuthUser(resolved.userId(),
                        resolved.displayName() == null || resolved.displayName().isBlank()
                                ? resolved.username() : resolved.displayName(),
                        roles,
                        new java.util.LinkedHashSet<>(resolved.permissions()), "ACTIVE",
                        bindingFromMap(resolved.minecraftBinding()));
            }
        }

        // 真实会话没解析出来，才考虑桩 token —— 且必须开关打开。
        // 开关关闭时不回落，直接报无效会话（生产语义）。
        if (!stubTokensEnabled) {
            throw new ApiException(41001, HttpStatus.UNAUTHORIZED, "invalid session");
        }

        AuthUser user = usersByToken.get(rawToken);
        if (user == null) {
            throw new ApiException(41001, HttpStatus.UNAUTHORIZED, "invalid session");
        }
        if (user.userId == null || user.userId.isBlank()) {
            throw new ApiException(46202, HttpStatus.BAD_GATEWAY, "auth incompatible");
        }
        if ("DISABLED".equals(user.status) || "BANNED".equals(user.status)) {
            throw new ApiException(41001, HttpStatus.UNAUTHORIZED, "invalid session");
        }
        return user.copy();
    }

    private AuthUser requireGatewayContext(HttpServletRequest request, String gatewayRequestId) {
        if (!REQUEST_ID_PATTERN.matcher(gatewayRequestId).matches()) {
            throw incompatibleGatewayContext();
        }
        String userId = request.getHeader("X-Beiming-Actor-User-Id");
        if (userId == null || userId.isBlank()) {
            throw incompatibleGatewayContext();
        }
        LinkedHashSet<String> roles = parseCsvHeader(request.getHeader("X-Beiming-Actor-Roles"), VALID_ROLES);
        LinkedHashSet<String> permissions = parseCsvHeader(request.getHeader("X-Beiming-Actor-Permissions"), VALID_PERMISSIONS);
        String minecraftId = blankToNull(request.getHeader("X-Beiming-Actor-Minecraft-Id"));
        String minecraftUuid = blankToNull(request.getHeader("X-Beiming-Actor-Minecraft-Uuid"));
        MinecraftBinding binding = null;
        if (minecraftId != null || minecraftUuid != null) {
            if (minecraftId == null || minecraftUuid == null || !MINECRAFT_UUID_PATTERN.matcher(minecraftUuid).matches()) {
                throw incompatibleGatewayContext();
            }
            binding = mc(minecraftId, minecraftUuid);
        }
        // 只有经外部 api-gateway 代理进来的请求才走这里（它自己也不发显示名头），
        // 所以显示名只能用 userId 顶上 —— 这是旧网关契约，不是「编造档案名」。
        // 统一后端内进程直连时没有 X-Gateway-Internal-Request-Id，走的是 requireCurrent(authorization)，
        // 那时显示名来自 auth 的真实快照（AuthUserSnapshotLookup），跟这条路径无关。
        return new AuthUser(userId.trim(), userId.trim(), roles, permissions, "ACTIVE", binding);
    }

    private LinkedHashSet<String> parseCsvHeader(String value, Set<String> allowed) {
        LinkedHashSet<String> parsed = new LinkedHashSet<>();
        if (value == null || value.isBlank()) {
            return parsed;
        }
        for (String part : value.split(",")) {
            String item = part.trim();
            if (item.isEmpty()) {
                continue;
            }
            if (!allowed.contains(item)) {
                throw incompatibleGatewayContext();
            }
            parsed.add(item);
        }
        return parsed;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private ApiException incompatibleGatewayContext() {
        return new ApiException(46202, HttpStatus.BAD_GATEWAY, "auth incompatible");
    }

    AuthUser targetUser(String userId) {
        if (failTargetUnavailable) {
            failTargetUnavailable = false;
            throw new ApiException(46200, HttpStatus.BAD_GATEWAY, "auth unavailable");
        }
        if (failTargetTimeout) {
            failTargetTimeout = false;
            throw new ApiException(46201, HttpStatus.GATEWAY_TIMEOUT, "auth timeout");
        }
        if (failTargetIncompatible) {
            failTargetIncompatible = false;
            throw new ApiException(46202, HttpStatus.BAD_GATEWAY, "auth incompatible");
        }
        if (missingTargets.contains(userId)) {
            throw new ApiException(43204, HttpStatus.NOT_FOUND, "auth user not found");
        }
        // 测试桩（seedTarget / setTargetStatus）优先：这些 userId 是内存里预置的，
        // 只存在于 targetsByUserId，不走真实账号快照。
        AuthUser seeded = targetsByUserId.get(userId);
        if (seeded != null) {
            if (seeded.displayName == null || seeded.roles == null) {
                throw new ApiException(46202, HttpStatus.BAD_GATEWAY, "auth incompatible");
            }
            return seeded.copy();
        }
        // 真实账号快照（2026-12-16 漏洞 A）：此前这里无条件走 defaultTarget，用 userId
        // 拼出 "Usr 9d755960-…" 当显示名、按 userId 编一个假 MC UUID —— 每个真实玩家
        // 审核通过后，公开名录与档案都是占位名和假身份。装配了 auth 就取真实账号；
        // 取不到说明账号不存在，必须报 43204，不能再凭空造一个占位人。
        cn.beiming.core.AuthUserSnapshotLookup lookup = userSnapshotLookup.getIfAvailable();
        if (lookup != null) {
            java.util.Optional<cn.beiming.core.AuthUserSnapshotLookup.Snapshot> found = lookup.findByUserId(userId);
            if (found.isEmpty()) {
                throw new ApiException(43204, HttpStatus.NOT_FOUND, "auth user not found");
            }
            cn.beiming.core.AuthUserSnapshotLookup.Snapshot snapshot = found.get();
            MinecraftBinding binding = snapshot.minecraftId() == null && snapshot.minecraftUuid() == null
                    ? null
                    : mcAt(snapshot.minecraftId(), snapshot.minecraftUuid(), snapshot.verifiedAt(), snapshot.bindingSource());
            return new AuthUser(snapshot.userId(), snapshot.displayName(), new LinkedHashSet<>(snapshot.roles()),
                    new LinkedHashSet<>(), snapshot.status(), binding);
        }
        AuthUser fallback = targetsByUserId.computeIfAbsent(userId, this::defaultTarget);
        if (fallback.displayName == null || fallback.roles == null) {
            throw new ApiException(46202, HttpStatus.BAD_GATEWAY, "auth incompatible");
        }
        return fallback.copy();
    }

    /** 把 auth 会话里的 Minecraft 绑定 map 转成 profile 侧的绑定记录；为空或字段不全时返回 null。 */
    private static MinecraftBinding bindingFromMap(java.util.Map<String, Object> raw) {
        if (raw == null) {
            return null;
        }
        Object id = raw.get("minecraftId");
        Object uuid = raw.get("minecraftUuid");
        if (id == null && uuid == null) {
            return null;
        }
        return mcAt(id == null ? null : String.valueOf(id), uuid == null ? null : String.valueOf(uuid),
                raw.get("verifiedAt") == null ? null : String.valueOf(raw.get("verifiedAt")),
                raw.get("source") == null ? null : String.valueOf(raw.get("source")));
    }

    private static MinecraftBinding mcAt(String minecraftId, String minecraftUuid, String verifiedAt, String source) {
        Instant at = null;
        if (verifiedAt != null && !verifiedAt.isBlank()) {
            try {
                at = Instant.parse(verifiedAt);
            } catch (java.time.format.DateTimeParseException ignored) {
                at = null;
            }
        }
        return new MinecraftBinding(minecraftId, minecraftUuid, at, source);
    }

    private AuthUser defaultTarget(String userId) {
        String clean = userId.replace("_", " ");
        String display = java.util.Arrays.stream(clean.split(" "))
                .filter(part -> !part.isBlank())
                .map(part -> part.substring(0, 1).toUpperCase(Locale.ROOT) + part.substring(1))
                .reduce((left, right) -> left + " " + right)
                .orElse(userId);
        String hex = UUID.nameUUIDFromBytes(userId.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString().replace("-", "").substring(0, 32);
        return new AuthUser(userId, display, new LinkedHashSet<>(List.of("USER")), new LinkedHashSet<>(), "ACTIVE", mc(display.replace(" ", ""), hex));
    }

    void failNextCurrentUnavailable() {
        failCurrentUnavailable = true;
    }

    void failNextCurrentTimeout() {
        failCurrentTimeout = true;
    }

    void failNextCurrentIncompatible() {
        failCurrentIncompatible = true;
    }

    void failNextTargetUnavailable() {
        failTargetUnavailable = true;
    }

    void failNextTargetTimeout() {
        failTargetTimeout = true;
    }

    void failNextTargetIncompatible() {
        failTargetIncompatible = true;
    }

    void setTokenRoles(String token, List<String> roles) {
        AuthUser user = usersByToken.get(token);
        usersByToken.put(token, new AuthUser(user.userId, user.displayName, new LinkedHashSet<>(roles), user.permissions, user.status, user.minecraftBinding));
    }

    void setTargetMissing(String userId) {
        missingTargets.add(userId);
    }

    void setTargetStatus(String userId, String status) {
        AuthUser current = targetsByUserId.computeIfAbsent(userId, this::defaultTarget);
        targetsByUserId.put(userId, new AuthUser(current.userId, current.displayName, current.roles, current.permissions, status, current.minecraftBinding));
    }

    int writeCallCount() {
        return writeCallCount;
    }

    static MinecraftBinding mc(String minecraftId, String minecraftUuid) {
        return new MinecraftBinding(minecraftId, minecraftUuid, Instant.parse("2026-05-21T00:00:00Z"), "MANUAL_VERIFICATION");
    }
}

@Service
class ProfileStore {
    private static final Set<String> PUBLIC_STATUSES = Set.of("ACTIVE", "INACTIVE", "SUSPENDED");
    private static final Set<String> ALL_STATUSES = Set.of("PENDING_ACTIVATION", "ACTIVE", "INACTIVE", "SUSPENDED", "REMOVED", "ARCHIVED");
    private static final Set<String> PUBLIC_SORTS = Set.of("joinedAt_desc", "joinedAt_asc", "updatedAt_desc", "displayName_asc");
    private static final Set<String> ADMIN_SORTS = Set.of("createdAt_desc", "updatedAt_desc", "joinedAt_desc", "displayName_asc");
    private static final Set<String> MILESTONE_TYPES = Set.of("JOINED", "PROJECT", "EVENT", "AWARD", "MANAGEMENT", "OTHER");
    private static final Set<String> WORK_TYPES = Set.of("BUILD", "REDSTONE", "FARM", "ARTICLE", "IMAGE", "VIDEO", "OTHER");
    /** 生电准入方向；TRAINEE = 见习观察期。 */
    private static final Set<String> REVIEW_DIRECTIONS = Set.of("REDSTONE", "BUILDING", "LATE_GAME", "GENERAL", "TRAINEE");
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ProfilePersistence persistence;
    private final AvatarStorage avatarStorage;
    /** 活动参与概况（只读）：报名/到场/获奖计数在 activity 模块，这里只取数。 */
    private final org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ActivityParticipationLookup> activityParticipation;
    private final Map<String, MemberProfile> profilesById = new ConcurrentHashMap<>();
    private final Map<String, String> memberIdByUserId = new ConcurrentHashMap<>();
    private final Map<String, MemberGroup> groupsById = new ConcurrentHashMap<>();
    private final List<ProfileAudit> audits = new ArrayList<>();
    private final Map<String, IdempotencyRecord> idempotency = new ConcurrentHashMap<>();
    private boolean failNextPublicRead;
    private boolean failNextAudit;

    ProfileStore(ProfilePersistence persistence, AvatarStorage avatarStorage,
                 org.springframework.beans.factory.ObjectProvider<cn.beiming.core.ActivityParticipationLookup> activityParticipation) {
        this.persistence = persistence;
        this.avatarStorage = avatarStorage;
        this.activityParticipation = activityParticipation;
    }

    synchronized void reset() {
        profilesById.clear();
        memberIdByUserId.clear();
        groupsById.clear();
        audits.clear();
        idempotency.clear();
        failNextPublicRead = false;
        failNextAudit = false;
        persistence.resetForTests();
    }

    /** 从正式库读回成员与分组。没有任何持久化后端时两个 load 都返回空列表，行为不变。 */
    synchronized void hydrateFromStore() {
        for (MemberGroup group : persistence.loadGroups()) {
            groupsById.put(group.id, group);
        }
        for (MemberProfile profile : persistence.loadMembers()) {
            profilesById.put(profile.memberId, profile);
            memberIdByUserId.put(profile.userId, profile.memberId);
        }
    }

    synchronized void seedTestData(ProfileAuthContextProvider auth) {
        MemberGroup builder = seedGroup("grp_builder", "Builder", "Build team", "#123ABC", 1, false);
        MemberGroup redstone = seedGroup("grp_redstone", "Redstone", "Redstone team", "#AA0000", 2, false);
        seedGroup("grp_archived", "Old Group", "Archived", "#CCCCCC", 99, true);
        seedProfile("active_member", "Active Member", "ACTIVE", "PUBLIC", builder.id, "ActiveMc", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "Active bio", "internal");
        seedProfile("private_member", "Private Member", "ACTIVE", "PRIVATE", null, "PrivateMc", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", "Private bio", "private note");
        seedProfile("removed_member", "Removed Member", "REMOVED", "PUBLIC", null, "RemovedMc", "88888888888888888888888888888888", "Removed bio", "removed note");
        seedProfile("archived_member", "Archived Member", "ARCHIVED", "PUBLIC", null, "ArchivedMc", "99999999999999999999999999999999", "Archived bio", "archived note");
        seedProfile("pending_member", "Pending Member", "PENDING_ACTIVATION", "PUBLIC", null, "PendingMc", "12121212121212121212121212121212", "Pending bio", "pending note");
        seedProfile("member_with_group", "Grouped Member", "ACTIVE", "PUBLIC", redstone.id, "GroupMc", "abababababababababababababababab", "Grouped bio", "group note");
        MemberProfile milestoneProfile = seedProfile("member_with_milestones", "Milestone Member", "ACTIVE", "PUBLIC", builder.id, "MileMc", "cdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcd", "Milestone bio", "milestone note");
        milestoneProfile.milestones.add(new MemberMilestone("milestone_seed_1", "PROJECT", "Seed Project", "Seed", Instant.parse("2026-05-20T00:00:00Z"), true, 1, now(), now()));
        milestoneProfile.works.add(new MemberWork("work_seed_1", "BUILD", "Seed Work", "Seed work", "/covers/seed.png", "content", "content-seed", true, 1, now(), now()));
        MemberProfile workProfile = seedProfile("member_with_work_snapshots", "Work Member", "ACTIVE", "PUBLIC", builder.id, "WorkMc", "efefefefefefefefefefefefefefefef", "Work bio", "work note");
        workProfile.works.add(new MemberWork("work_seed_2", "BUILD", "Old Work", "Old", "/covers/old.png", "content", "content-old", true, 1, now(), now()));
        persistence.seedMember(milestoneProfile);
        persistence.seedMember(workProfile);
    }

    private MemberGroup seedGroup(String id, String name, String description, String color, int sortOrder, boolean archived) {
        MemberGroup group = new MemberGroup(id, name, description, color, sortOrder, archived, now(), now(), archived ? now() : null);
        groupsById.put(id, group);
        persistence.seedGroup(group);
        return group;
    }

    private MemberProfile seedProfile(String userId, String displayName, String status, String visibility, String groupId, String minecraftId, String minecraftUuid, String bio, String adminNote) {
        MemberProfile profile = new MemberProfile("mem_" + userId, userId, displayName, "ACTIVE", new LinkedHashSet<>(List.of("USER")), null, minecraftId, minecraftUuid, null, groupId, status, visibility, Instant.parse("2026-05-01T00:00:00Z"), bio, adminNote, now(), now(), "ARCHIVED".equals(status) ? now() : null);
        profilesById.put(profile.memberId, profile);
        memberIdByUserId.put(userId, profile.memberId);
        persistence.seedMember(profile);
        return profile;
    }

    /**
     * 公开组清单。成员数只数 PUBLIC 档案——和 {@link #publicMembers} 的可见性口径保持一致，
     * 否则标签上的「12 人」点进去只有 3 个人，玩家会以为漏了。
     */
    synchronized Map<String, Object> publicGroups() {
        List<Map<String, Object>> items = groups(false).stream().map(group -> {
            String groupId = String.valueOf(group.get("id"));
            long memberCount = profilesById.values().stream()
                    .filter(profile -> "PUBLIC".equals(profile.visibility))
                    .filter(profile -> groupId.equals(profile.groupId))
                    .count();
            Map<String, Object> item = new java.util.LinkedHashMap<>();
            item.put("groupId", groupId);
            item.put("name", group.get("name"));
            item.put("description", group.get("description"));
            item.put("color", group.get("color"));
            item.put("sortOrder", group.get("sortOrder"));
            item.put("memberCount", memberCount);
            return item;
        }).toList();
        return Map.of("items", items, "total", items.size());
    }

    synchronized Map<String, Object> publicMembers(int page, int pageSize, String keyword, String groupId, String status, String sort) {
        if (failNextPublicRead) {
            failNextPublicRead = false;
            throw new ApiException(51200, HttpStatus.INTERNAL_SERVER_ERROR, "profile internal error");
        }
        validatePage(page, pageSize);
        if (status != null && !PUBLIC_STATUSES.contains(status)) {
            throw ApiException.badRequest("status");
        }
        validateKeyword(keyword);
        validateSort(sort, PUBLIC_SORTS);
        List<MemberProfile> rows = profilesById.values().stream()
                .filter(profile -> "PUBLIC".equals(profile.visibility))
                .filter(profile -> PUBLIC_STATUSES.contains(profile.status))
                .filter(profile -> status == null || status.equals(profile.status))
                .filter(profile -> groupId == null || Objects.equals(groupId, profile.groupId))
                .filter(profile -> keyword == null || matches(profile, keyword))
                .sorted(publicComparator(sort))
                .toList();
        return page(rows.stream().map(this::publicSummary).toList(), page, pageSize);
    }

    synchronized Map<String, Object> publicMember(String memberId) {
        MemberProfile profile = profile(memberId);
        if (!"PUBLIC".equals(profile.visibility) || !PUBLIC_STATUSES.contains(profile.status)) {
            throw new ApiException(43213, HttpStatus.CONFLICT, "profile not public");
        }
        return publicDetail(profile);
    }

    /**
     * 成员档案对应的账号 id（2026-12-09）。
     *
     * <p>公开详情要补「正在游玩」就得查 {@code play_sessions}，那张表按 userId 建索引，
     * 而公开接口刻意不吐 userId。给 controller 一条只读的转换，不把 userId 塞进返回体。
     */
    synchronized String userIdOf(String memberId) {
        MemberProfile profile = profilesById.get(memberId);
        return profile == null ? null : profile.userId;
    }

    synchronized Map<String, Object> currentUserProfile(String userId) {
        return currentView(profileByUserId(userId));
    }

    /** 是否已有成员档案。没有档案的账号（PENDING_PROFILE）走账号级接口。 */
    synchronized boolean hasProfile(String userId) {
        return memberIdByUserId.containsKey(userId);
    }

    /** 有档案返回成员视图，没有返回 null；档案无头像时回落到账号头像。 */
    synchronized Map<String, Object> memberProfileOrNull(String userId, String fallbackAvatar) {
        String memberId = memberIdByUserId.get(userId);
        if (memberId == null) {
            return null;
        }
        MemberProfile profile = profilesById.get(memberId);
        if (profile == null) {
            return null;
        }
        Map<String, Object> view = currentView(profile);
        if (view.get("avatarUrl") == null && fallbackAvatar != null) {
            view.put("avatarUrl", fallbackAvatar);
        }
        return view;
    }

    /** 账号对应的成员号；没有档案（PENDING_PROFILE）返回 null。 */
    synchronized String memberIdOfUser(String userId) {
        return memberIdByUserId.get(userId);
    }

    /**
     * 账号对应的成员档案状态（{@link cn.beiming.core.MemberStatusLookup} 的实现，2026-12-16）。
     *
     * <p>onboarding / exam 靠它分辨「这个人已经是成员」：此前真实会话拿不到档案状态，
     * 已通过白名单的人还能重走 onboarding、还能点开考（409/43911 永远不触发）。
     */
    synchronized java.util.Optional<cn.beiming.core.MemberStatusLookup.MemberStatus> memberStatusOf(String userId) {
        if (userId == null || userId.isBlank()) {
            return java.util.Optional.empty();
        }
        String memberId = memberIdByUserId.get(userId);
        if (memberId == null) {
            return java.util.Optional.empty();
        }
        MemberProfile profile = profilesById.get(memberId);
        if (profile == null) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(new cn.beiming.core.MemberStatusLookup.MemberStatus(memberId, profile.status));
    }

    /** 档案当前的显示名快照；档案不存在时返回空串，方便调用方直接 equals 比较。 */
    synchronized String displayNameSnapshotOf(String memberId) {
        MemberProfile profile = profilesById.get(memberId);
        return profile == null || profile.displayNameSnapshot == null ? "" : profile.displayNameSnapshot;
    }

    /**
     * 只替换内存里的显示名快照，落库由调用方负责。
     *
     * <p>单独开一个方法而不是复用 {@code persistMemberWrite}：后者要 request/actor/审计，
     * 而改名这条链上那些都已经在 auth 那边记过账了，重复记一条会让审计里出现两次改名。
     */
    synchronized void replaceDisplayNameSnapshot(String memberId, String displayName) {
        MemberProfile profile = profilesById.get(memberId);
        if (profile == null) {
            return;
        }
        MemberProfile updated = profile.copy();
        updated.displayNameSnapshot = displayName;
        updated.updatedAt = now();
        profilesById.put(memberId, updated);
    }

    synchronized Map<String, Object> updateSelf(AuthUser actor, HttpServletRequest request, Map<String, Object> body) {
        MemberProfile profile = profileByUserId(actor.userId);
        if ("REMOVED".equals(profile.status) || "ARCHIVED".equals(profile.status)) {
            throw new ApiException(43212, HttpStatus.CONFLICT, "invalid status");
        }
        for (String field : List.of("status", "groupId", "memberGroupId", "joinedAt", "adminNote", "userId", "minecraftId", "minecraftUuid", "displayNameSnapshot")) {
            if (body.containsKey(field)) {
                throw ApiException.badRequest(field);
            }
        }
        String reason = requiredString(body, "reason");
        String avatarUrl = optionalString(body, "avatarUrl");
        String skinUrl = optionalString(body, "skinUrl");
        String bio = optionalString(body, "bio");
        String visibility = optionalString(body, "visibility");
        String reviewDirection = optionalString(body, "reviewDirection");
        validateUrlNullable(avatarUrl, "avatarUrl");
        validateUrlNullable(skinUrl, "skinUrl");
        validateLengthNullable(bio, 1000, "bio");
        if (visibility != null && !Set.of("PUBLIC", "PRIVATE").contains(visibility)) {
            throw ApiException.badRequest("visibility");
        }
        if (reviewDirection != null && !REVIEW_DIRECTIONS.contains(reviewDirection)) {
            throw ApiException.badRequest("reviewDirection");
        }
        List<String> modpackTags = body.containsKey("modpackTags") ? parseModpackTags(body.get("modpackTags")) : null;
        MemberProfile next = profile.copy();
        if (body.containsKey("avatarUrl")) next.avatarUrl = avatarUrl;
        if (body.containsKey("skinUrl")) next.skinUrl = skinUrl;
        if (body.containsKey("bio")) next.bio = bio;
        if (body.containsKey("reviewDirection")) next.reviewDirection = reviewDirection;
        if (modpackTags != null) next.modpackTags = modpackTags;
        if (visibility != null) next.visibility = visibility;
        next.updatedAt = now();
        String beforeState = state(profile);
        String afterState = state(next);
        Set<String> changedFields = Set.of("avatarUrl", "skinUrl", "bio", "visibility", "reviewDirection", "modpackTags");
        audit("PROFILE_SELF_UPDATED", actor, request, profile.memberId, reason, changedFields, beforeState, afterState);
        profilesById.put(profile.memberId, next);
        Map<String, Object> payload = currentView(next);
        persistence.persistMemberWrite(request, actor, next, "PROFILE_SELF_UPDATED", reason, changedFields, beforeState, afterState, null, null, payload, 200);
        return payload;
    }

    /**
     * 上传头像。文件先落盘、再写库；写库失败就把刚写的文件删掉。
     *
     * <p>不能只写库不落盘（图裂），也不能只落盘不写库（重启后地址消失）。
     */
    synchronized Map<String, Object> uploadAvatar(AuthUser actor, HttpServletRequest request, byte[] bytes, String reason) throws java.io.IOException {
        MemberProfile profile = profileByUserId(actor.userId);
        if ("REMOVED".equals(profile.status) || "ARCHIVED".equals(profile.status)) {
            throw new ApiException(43212, HttpStatus.CONFLICT, "invalid status");
        }
        if (bytes.length > AvatarStorage.MAX_BYTES) {
            throw ApiException.badRequest("file");
        }
        String extension = AvatarStorage.detectExtension(bytes);
        if (extension == null) {
            throw ApiException.badRequest("file");
        }
        String fileName = avatarStorage.store(actor.userId, bytes, extension);
        MemberProfile next = profile.copy();
        next.avatarUrl = AvatarStorage.urlOf(fileName);
        next.updatedAt = now();
        String beforeState = state(profile);
        String afterState = state(next);
        Map<String, Object> payload = currentView(next);
        try {
            profilesById.put(profile.memberId, next);
            audit("PROFILE_AVATAR_UPLOADED", actor, request, profile.memberId, reason, Set.of("avatarUrl"), beforeState, afterState);
            persistence.persistMemberWrite(request, actor, next, "PROFILE_AVATAR_UPLOADED", reason, Set.of("avatarUrl"), beforeState, afterState, null, null, payload, 200);
        } catch (RuntimeException failure) {
            // 回滚内存与磁盘，绝不留下半截状态。
            profilesById.put(profile.memberId, profile);
            avatarStorage.delete(fileName);
            throw failure;
        }
        return payload;
    }

    /** 清除头像：只置空地址，磁盘旧文件保留（并发读不会突然 404）。 */
    synchronized Map<String, Object> removeAvatar(AuthUser actor, HttpServletRequest request, String reason) {
        MemberProfile profile = profileByUserId(actor.userId);
        if ("REMOVED".equals(profile.status) || "ARCHIVED".equals(profile.status)) {
            throw new ApiException(43212, HttpStatus.CONFLICT, "invalid status");
        }
        if (profile.avatarUrl == null || profile.avatarUrl.isBlank()) {
            throw new ApiException(43216, HttpStatus.NOT_FOUND, "avatar not set");
        }
        MemberProfile next = profile.copy();
        next.avatarUrl = null;
        next.updatedAt = now();
        String beforeState = state(profile);
        String afterState = state(next);
        Map<String, Object> payload = currentView(next);
        profilesById.put(profile.memberId, next);
        audit("PROFILE_AVATAR_REMOVED", actor, request, profile.memberId, reason, Set.of("avatarUrl"), beforeState, afterState);
        persistence.persistMemberWrite(request, actor, next, "PROFILE_AVATAR_REMOVED", reason, Set.of("avatarUrl"), beforeState, afterState, null, null, payload, 200);
        return payload;
    }

    synchronized Map<String, Object> adminMembers(int page, int pageSize, String keyword, String groupId, String status, String visibility, String sort) {
        validatePage(page, pageSize);
        if (status != null && !ALL_STATUSES.contains(status)) {
            throw ApiException.badRequest("status");
        }
        if (visibility != null && !Set.of("PUBLIC", "PRIVATE").contains(visibility)) {
            throw ApiException.badRequest("visibility");
        }
        validateKeyword(keyword);
        validateSort(sort, ADMIN_SORTS);
        List<MemberProfile> rows = profilesById.values().stream()
                .filter(profile -> status == null || status.equals(profile.status))
                .filter(profile -> visibility == null || visibility.equals(profile.visibility))
                .filter(profile -> groupId == null || Objects.equals(groupId, profile.groupId))
                .filter(profile -> keyword == null || matches(profile, keyword) || contains(profile.adminNote, keyword) || contains(profile.userId, keyword))
                .sorted(adminComparator(sort))
                .toList();
        return page(rows.stream().map(this::adminProfile).toList(), page, pageSize);
    }

    synchronized Map<String, Object> adminMember(String memberId) {
        return adminProfile(profile(memberId));
    }

    /**
     * 白名单审批通过后真实建档（由 {@link cn.beiming.core.ProfileActivationResolver} 调进来）。
     *
     * <p>此前 whitelist 只往 {@code profileActivation} 写了串编造字段，实际没建档：
     * 成员走完全部准入流程后 {@code GET /profile/me} 仍回 43200。这里补上真正的写入。
     *
     * <p>幂等：已有档案直接返回 ALREADY_ACTIVE，不重复创建、不报 43210。
     * 不抛异常：失败以 {@code status=FAILED} 返回，让调用方决定是否把申请置 APPROVAL_BLOCKED。
     */
    synchronized cn.beiming.core.ProfileActivationResolver.ActivationResult activateFromWhitelist(
            String userId, ProfileAuthContextProvider auth, String reason,
            cn.beiming.core.UserActivationResolver userActivationResolver) {
        if (userId == null || userId.isBlank()) {
            return cn.beiming.core.ProfileActivationResolver.ActivationResult.failed("43204", "auth user not found");
        }
        String existingMemberId = memberIdByUserId.get(userId);
        if (existingMemberId != null) {
            MemberProfile existing = profilesById.get(existingMemberId);
            return cn.beiming.core.ProfileActivationResolver.ActivationResult.alreadyActive(
                    existingMemberId, existing == null ? null : existing.status);
        }
        AuthUser target;
        try {
            target = auth.targetUser(userId);
        } catch (ApiException exception) {
            return cn.beiming.core.ProfileActivationResolver.ActivationResult.failed(
                    String.valueOf(exception.code), exception.getMessage());
        }
        if (!Set.of("PENDING_PROFILE", "ACTIVE").contains(target.status)) {
            return cn.beiming.core.ProfileActivationResolver.ActivationResult.failed(
                    "43215", "auth user status invalid");
        }
        // 建档前先把 auth 状态提升为 ACTIVE：否则档案里记下的还是 PENDING_PROFILE，
        // 而 GET /auth/me 也一直停在待审——成员走完全部流程却仍不是成员。
        if (userActivationResolver != null) {
            cn.beiming.core.UserActivationResolver.ActivationOutcome outcome =
                    userActivationResolver.activate(userId);
            if (!outcome.activated()) {
                return cn.beiming.core.ProfileActivationResolver.ActivationResult.failed(
                        outcome.failureCode() == null ? "44020" : outcome.failureCode(),
                        outcome.failureReason());
            }
            // 状态已改写，重新读一次目标用户，让档案带上正确的 ACTIVE。
            try {
                target = auth.targetUser(userId);
            } catch (ApiException exception) {
                return cn.beiming.core.ProfileActivationResolver.ActivationResult.failed(
                        String.valueOf(exception.code), exception.getMessage());
            }
        }
        String minecraftId = target.minecraftBinding == null ? null : target.minecraftBinding.minecraftId;
        String minecraftUuid = target.minecraftBinding == null ? null : target.minecraftBinding.minecraftUuid;
        try {
            ensureMinecraftUnique(null, minecraftId, minecraftUuid);
        } catch (ApiException exception) {
            return cn.beiming.core.ProfileActivationResolver.ActivationResult.failed(
                    String.valueOf(exception.code), exception.getMessage());
        }
        MemberProfile profile = new MemberProfile("mem_" + UUID.randomUUID(), userId, target.displayName,
                target.status, target.roles, null, minecraftId, minecraftUuid, null, null, "ACTIVE",
                "PUBLIC", now(), null, null, now(), now(), null);
        String afterState = state(profile);
        profilesById.put(profile.memberId, profile);
        memberIdByUserId.put(userId, profile.memberId);
        persistence.persistMemberWrite(null, target, profile, "PROFILE_MEMBER_ACTIVATED",
                reason == null ? "whitelist approved" : reason,
                Set.of("userId"), null, afterState, null, null, adminProfile(profile), 201);
        return cn.beiming.core.ProfileActivationResolver.ActivationResult.activated(
                profile.memberId, profile.status);
    }

    synchronized Map<String, Object> activateMember(AuthUser actor, ProfileAuthContextProvider auth, HttpServletRequest request, Map<String, Object> body) {
        String userId = requiredString(body, "userId");
        String reason = requiredString(body, "reason");
        String idempotencyKey = optionalString(body, "idempotencyKey");
        String idemKey = actor.userId + ":activate:" + idempotencyKey;
        String signature = signature(body);
        if (idempotencyKey != null && idempotency.containsKey(idemKey)) {
            IdempotencyRecord record = idempotency.get(idemKey);
            if (!record.signature.equals(signature)) {
                throw new ApiException(43002, HttpStatus.CONFLICT, "idempotency conflict");
            }
            return record.payload;
        }
        if (idempotencyKey != null) {
            Map<String, Object> replay = persistence.replay(actor.userId, "profile.member.activate", idempotencyKey, signature);
            if (replay != null) {
                return replay;
            }
        }
        if (memberIdByUserId.containsKey(userId)) {
            throw new ApiException(43210, HttpStatus.CONFLICT, "profile exists");
        }
        String groupId = optionalString(body, "groupId");
        if (groupId != null && !groupsById.containsKey(groupId)) {
            throw new ApiException(43201, HttpStatus.NOT_FOUND, "group not found");
        }
        AuthUser target = auth.targetUser(userId);
        if (!Set.of("PENDING_PROFILE", "ACTIVE").contains(target.status)) {
            throw new ApiException(43215, HttpStatus.CONFLICT, "auth user status invalid");
        }
        String minecraftId = target.minecraftBinding == null ? null : target.minecraftBinding.minecraftId;
        String minecraftUuid = target.minecraftBinding == null ? null : target.minecraftBinding.minecraftUuid;
        ensureMinecraftUnique(null, minecraftId, minecraftUuid);
        // MC 名是「Usr <user_id>」这类自动串时不抄进档案：名录上会显示成一串看着像
        // 另一个人（2026-12-05 花蝉发现 huachan 那条就是这样）。宁可空着，等本人去绑。
        if (looksLikePlaceholder(minecraftId)) {
            minecraftId = null;
            minecraftUuid = null;
        }
        MemberProfile profile = new MemberProfile("mem_" + UUID.randomUUID(), userId, target.displayName, target.status, target.roles, optionalString(body, "avatarUrl"), minecraftId, minecraftUuid, optionalString(body, "skinUrl"), groupId, "ACTIVE", optionalStringOrDefault(body, "visibility", "PUBLIC"), optionalInstant(body, "joinedAt", now()), optionalString(body, "bio"), null, now(), now(), null);
        validateUrlNullable(profile.avatarUrl, "avatarUrl");
        validateUrlNullable(profile.skinUrl, "skinUrl");
        validateLengthNullable(profile.bio, 1000, "bio");
        String afterState = state(profile);
        audit("PROFILE_MEMBER_ACTIVATED", actor, request, profile.memberId, reason, Set.of("userId", "groupId", "joinedAt", "visibility"), null, afterState);
        profilesById.put(profile.memberId, profile);
        memberIdByUserId.put(userId, profile.memberId);
        Map<String, Object> payload = adminProfile(profile);
        if (idempotencyKey != null) {
            idempotency.put(idemKey, new IdempotencyRecord(signature, payload));
        }
        persistence.persistMemberWrite(request, actor, profile, "PROFILE_MEMBER_ACTIVATED", reason, Set.of("userId", "groupId", "joinedAt", "visibility"), null, afterState, idempotencyKey, signature, payload, 201);
        return payload;
    }

    /** 「Usr <uuid>」这类系统自动拼的占位串，不该当成人名写进档案快照。 */
    private static boolean looksLikePlaceholder(String value) {
        return value != null && value.matches("(?i)^usr[\\s_-]*[0-9a-f]{8}[-0-9a-f]*$");
    }

    synchronized Map<String, Object> updateMember(AuthUser actor, HttpServletRequest request, String memberId, Map<String, Object> body) {
        MemberProfile current = profile(memberId);
        String reason = requiredString(body, "reason");
        if ("ARCHIVED".equals(current.status) && "PUBLIC".equals(optionalString(body, "visibility"))) {
            throw new ApiException(43212, HttpStatus.CONFLICT, "archived profile");
        }
        MemberProfile next = current.copy();
        if (body.containsKey("displayNameSnapshot")) {
            next.displayNameSnapshot = requiredString(body, "displayNameSnapshot");
            validateLength(next.displayNameSnapshot, 2, 24, "displayNameSnapshot");
        }
        if (body.containsKey("avatarUrl")) next.avatarUrl = optionalString(body, "avatarUrl");
        if (body.containsKey("minecraftId")) next.minecraftId = optionalString(body, "minecraftId");
        if (body.containsKey("minecraftUuid")) next.minecraftUuid = optionalString(body, "minecraftUuid");
        if (body.containsKey("skinUrl")) next.skinUrl = optionalString(body, "skinUrl");
        if (body.containsKey("groupId")) next.groupId = optionalString(body, "groupId");
        if (body.containsKey("joinedAt")) next.joinedAt = optionalInstant(body, "joinedAt", null);
        if (body.containsKey("bio")) next.bio = optionalString(body, "bio");
        if (body.containsKey("visibility")) next.visibility = requiredString(body, "visibility");
        if (body.containsKey("adminNote")) next.adminNote = optionalString(body, "adminNote");
        if (body.containsKey("reviewDirection")) {
            String direction = optionalString(body, "reviewDirection");
            if (direction != null && !REVIEW_DIRECTIONS.contains(direction)) {
                throw ApiException.badRequest("reviewDirection");
            }
            next.reviewDirection = direction;
        }
        if (body.containsKey("modpackTags")) {
            next.modpackTags = parseModpackTags(body.get("modpackTags"));
        }
        validateProfilePatch(next);
        ensureMinecraftUnique(memberId, next.minecraftId, next.minecraftUuid);
        next.updatedAt = now();
        Set<String> changedFields = changedFields(body);
        String beforeState = state(current);
        String afterState = state(next);
        audit("PROFILE_MEMBER_UPDATED", actor, request, memberId, reason, changedFields, beforeState, afterState);
        profilesById.put(memberId, next);
        Map<String, Object> payload = adminProfile(next);
        persistence.persistMemberWrite(request, actor, next, "PROFILE_MEMBER_UPDATED", reason, changedFields, beforeState, afterState, optionalString(body, "idempotencyKey"), signature(body), payload, 200);
        return payload;
    }

    synchronized Map<String, Object> updateStatus(AuthUser actor, HttpServletRequest request, String memberId, Map<String, Object> body) {
        MemberProfile current = profile(memberId);
        String status = requiredString(body, "status");
        String reason = requiredString(body, "reason");
        if (!ALL_STATUSES.contains(status)) {
            throw ApiException.badRequest("status");
        }
        if (!canTransition(current.status, status)) {
            throw new ApiException(43212, HttpStatus.CONFLICT, "invalid status transition");
        }
        MemberProfile next = current.copy();
        next.status = status;
        next.updatedAt = now();
        if ("ARCHIVED".equals(status)) {
            next.archivedAt = now();
        }
        audit("PROFILE_MEMBER_STATUS_CHANGED", actor, request, memberId, reason, Set.of("status"), current.status, status);
        profilesById.put(memberId, next);
        Map<String, Object> payload = adminProfile(next);
        persistence.persistMemberWrite(request, actor, next, "PROFILE_MEMBER_STATUS_CHANGED", reason, Set.of("status"), current.status, status, optionalString(body, "idempotencyKey"), signature(body), payload, 200);
        return payload;
    }

    synchronized List<Map<String, Object>> groups(boolean includeArchived) {
        return groupsById.values().stream()
                .filter(group -> includeArchived || !group.archived)
                .sorted(Comparator.comparingInt(group -> group.sortOrder))
                .map(this::groupMap)
                .toList();
    }

    synchronized Map<String, Object> createGroup(AuthUser actor, HttpServletRequest request, Map<String, Object> body) {
        String name = requiredString(body, "name");
        String reason = requiredString(body, "reason");
        validateGroupFields(name, optionalString(body, "description"), optionalString(body, "color"));
        String idempotencyKey = optionalString(body, "idempotencyKey");
        String idemKey = actor.userId + ":group:" + idempotencyKey;
        String signature = signature(body);
        if (idempotencyKey != null && idempotency.containsKey(idemKey)) {
            IdempotencyRecord record = idempotency.get(idemKey);
            if (!record.signature.equals(signature)) {
                throw new ApiException(43002, HttpStatus.CONFLICT, "idempotency conflict");
            }
            return record.payload;
        }
        if (idempotencyKey != null) {
            Map<String, Object> replay = persistence.replay(actor.userId, "profile.group.create", idempotencyKey, signature);
            if (replay != null) {
                return replay;
            }
        }
        ensureGroupNameAvailable(name, null);
        MemberGroup group = new MemberGroup("grp_" + UUID.randomUUID(), name, optionalString(body, "description"), optionalString(body, "color"), intOrDefault(body, "sortOrder", 100), false, now(), now(), null);
        audit("PROFILE_GROUP_CREATED", actor, request, group.id, reason, Set.of("name", "description", "color", "sortOrder"), null, group.name);
        groupsById.put(group.id, group);
        Map<String, Object> payload = groupMap(group);
        if (idempotencyKey != null) {
            idempotency.put(idemKey, new IdempotencyRecord(signature, payload));
        }
        persistence.persistGroupWrite(request, actor, group, "PROFILE_GROUP_CREATED", reason, Set.of("name", "description", "color", "sortOrder"), null, group.name, idempotencyKey, signature, payload, 201);
        return payload;
    }

    synchronized Map<String, Object> updateGroup(AuthUser actor, HttpServletRequest request, String groupId, Map<String, Object> body) {
        MemberGroup group = group(groupId);
        String reason = requiredString(body, "reason");
        MemberGroup next = group.copy();
        if (body.containsKey("name")) next.name = requiredString(body, "name");
        if (body.containsKey("description")) next.description = optionalString(body, "description");
        if (body.containsKey("color")) next.color = optionalString(body, "color");
        if (body.containsKey("sortOrder")) next.sortOrder = intValue(body, "sortOrder");
        validateGroupFields(next.name, next.description, next.color);
        ensureGroupNameAvailable(next.name, groupId);
        next.updatedAt = now();
        Set<String> changedFields = changedFields(body);
        audit("PROFILE_GROUP_UPDATED", actor, request, groupId, reason, changedFields, group.name, next.name);
        groupsById.put(groupId, next);
        Map<String, Object> payload = groupMap(next);
        persistence.persistGroupWrite(request, actor, next, "PROFILE_GROUP_UPDATED", reason, changedFields, group.name, next.name, optionalString(body, "idempotencyKey"), signature(body), payload, 200);
        return payload;
    }

    synchronized Map<String, Object> archiveGroup(AuthUser actor, HttpServletRequest request, String groupId, Map<String, Object> body) {
        MemberGroup group = group(groupId);
        String reason = requiredString(body, "reason");
        if (group.archived) {
            return groupMap(group);
        }
        boolean used = profilesById.values().stream().anyMatch(profile -> Objects.equals(profile.groupId, groupId) && !"ARCHIVED".equals(profile.status));
        if (used) {
            throw new ApiException(43214, HttpStatus.CONFLICT, "group is used");
        }
        MemberGroup next = group.copy();
        next.archived = true;
        next.archivedAt = now();
        next.updatedAt = now();
        audit("PROFILE_GROUP_ARCHIVED", actor, request, groupId, reason, Set.of("archived"), group.name, "archived");
        groupsById.put(groupId, next);
        Map<String, Object> payload = groupMap(next);
        persistence.persistGroupWrite(request, actor, next, "PROFILE_GROUP_ARCHIVED", reason, Set.of("archived"), group.name, "archived", optionalString(body, "idempotencyKey"), signature(body), payload, 200);
        return payload;
    }

    synchronized Map<String, Object> replaceMilestones(AuthUser actor, HttpServletRequest request, String memberId, Map<String, Object> body) {
        MemberProfile profile = profile(memberId);
        String reason = requiredString(body, "reason");
        List<MemberMilestone> nextItems = milestoneItems(body.get("items"));
        MemberProfile next = profile.copy();
        next.milestones = nextItems;
        next.updatedAt = now();
        String beforeState = String.valueOf(profile.milestones.size());
        String afterState = String.valueOf(nextItems.size());
        audit("PROFILE_MEMBER_MILESTONES_REPLACED", actor, request, memberId, reason, Set.of("items"), beforeState, afterState);
        profilesById.put(memberId, next);
        Map<String, Object> payload = adminProfile(next);
        persistence.persistMilestonesReplace(request, actor, next, reason, beforeState, afterState, 200);
        return payload;
    }

    synchronized Map<String, Object> replaceWorks(AuthUser actor, HttpServletRequest request, String memberId, Map<String, Object> body) {
        MemberProfile profile = profile(memberId);
        String reason = requiredString(body, "reason");
        List<MemberWork> nextItems = workItems(body.get("items"));
        MemberProfile next = profile.copy();
        next.works = nextItems;
        next.updatedAt = now();
        String beforeState = String.valueOf(profile.works.size());
        String afterState = String.valueOf(nextItems.size());
        audit("PROFILE_MEMBER_WORKS_REPLACED", actor, request, memberId, reason, Set.of("items"), beforeState, afterState);
        profilesById.put(memberId, next);
        Map<String, Object> payload = adminProfile(next);
        persistence.persistWorksReplace(request, actor, next, reason, beforeState, afterState, 200);
        return payload;
    }

    synchronized Map<String, Object> auditLogs(String memberId, int page, int pageSize) {
        profile(memberId);
        validatePage(page, pageSize);
        List<Map<String, Object>> rows = audits.stream()
                .filter(audit -> Objects.equals(audit.targetId, memberId))
                .sorted(Comparator.comparing((ProfileAudit audit) -> audit.createdAt).reversed())
                .map(this::auditMap)
                .toList();
        return page(rows, page, pageSize);
    }

    private List<MemberMilestone> milestoneItems(Object raw) {
        if (!(raw instanceof List<?> rows) || rows.size() > 50) {
            throw ApiException.badRequest("items");
        }
        List<MemberMilestone> items = new ArrayList<>();
        for (Object item : rows) {
            if (!(item instanceof Map<?, ?> rawMap)) {
                throw ApiException.badRequest("items");
            }
            Map<String, Object> map = normalizeMap(rawMap);
            String type = requiredString(map, "type");
            String title = requiredString(map, "title");
            if (!MILESTONE_TYPES.contains(type)) throw ApiException.badRequest("type");
            validateLength(title, 2, 80, "title");
            String id = optionalString(map, "id");
            items.add(new MemberMilestone(id == null ? "milestone_" + UUID.randomUUID() : id, type, title, optionalString(map, "description"), requiredInstant(map, "happenedAt"), booleanValue(map, "publicVisible"), intValue(map, "sortOrder"), now(), now()));
        }
        return items.stream().sorted(Comparator.comparingInt((MemberMilestone item) -> item.sortOrder).thenComparing(item -> item.happenedAt)).toList();
    }

    private List<MemberWork> workItems(Object raw) {
        if (!(raw instanceof List<?> rows) || rows.size() > 30) {
            throw ApiException.badRequest("items");
        }
        List<MemberWork> items = new ArrayList<>();
        for (Object item : rows) {
            if (!(item instanceof Map<?, ?> rawMap)) {
                throw ApiException.badRequest("items");
            }
            Map<String, Object> map = normalizeMap(rawMap);
            String type = requiredString(map, "type");
            String title = requiredString(map, "title");
            if (!WORK_TYPES.contains(type)) throw ApiException.badRequest("type");
            validateLength(title, 2, 80, "title");
            String coverUrl = optionalString(map, "coverUrl");
            validateUrlNullable(coverUrl, "coverUrl");
            String id = optionalString(map, "id");
            items.add(new MemberWork(id == null ? "work_" + UUID.randomUUID() : id, type, title, optionalString(map, "summary"), coverUrl, optionalString(map, "sourceModule"), optionalString(map, "sourceId"), booleanValue(map, "publicVisible"), intValue(map, "sortOrder"), now(), now()));
        }
        return items.stream().sorted(Comparator.comparingInt((MemberWork item) -> item.sortOrder).thenComparing(item -> item.title)).toList();
    }

    private Map<String, Object> normalizeMap(Map<?, ?> rawMap) {
        Map<String, Object> map = new LinkedHashMap<>();
        rawMap.forEach((key, value) -> map.put(String.valueOf(key), value));
        return map;
    }

    private boolean canTransition(String from, String to) {
        if (from.equals(to)) return true;
        return switch (from) {
            case "PENDING_ACTIVATION" -> Set.of("ACTIVE", "REMOVED", "ARCHIVED").contains(to);
            case "ACTIVE" -> Set.of("INACTIVE", "SUSPENDED", "REMOVED", "ARCHIVED").contains(to);
            case "INACTIVE" -> Set.of("ACTIVE", "SUSPENDED", "REMOVED", "ARCHIVED").contains(to);
            case "SUSPENDED" -> Set.of("ACTIVE", "INACTIVE", "REMOVED", "ARCHIVED").contains(to);
            case "REMOVED" -> "ARCHIVED".equals(to);
            default -> false;
        };
    }

    private Comparator<MemberProfile> publicComparator(String sort) {
        if ("displayName_asc".equals(sort)) return Comparator.comparing(profile -> profile.displayNameSnapshot);
        if ("joinedAt_asc".equals(sort)) return Comparator.comparing(profile -> profile.joinedAt);
        if ("updatedAt_desc".equals(sort)) return Comparator.comparing((MemberProfile profile) -> profile.updatedAt).reversed();
        return Comparator.comparing((MemberProfile profile) -> profile.joinedAt).reversed();
    }

    private Comparator<MemberProfile> adminComparator(String sort) {
        if ("displayName_asc".equals(sort)) return Comparator.comparing(profile -> profile.displayNameSnapshot);
        if ("joinedAt_desc".equals(sort)) return Comparator.comparing((MemberProfile profile) -> profile.joinedAt).reversed();
        if ("updatedAt_desc".equals(sort)) return Comparator.comparing((MemberProfile profile) -> profile.updatedAt).reversed();
        return Comparator.comparing((MemberProfile profile) -> profile.createdAt).reversed();
    }

    private boolean matches(MemberProfile profile, String keyword) {
        return contains(profile.displayNameSnapshot, keyword) || contains(profile.minecraftId, keyword) || contains(profile.bio, keyword);
    }

    private boolean contains(String value, String keyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(keyword.toLowerCase(Locale.ROOT));
    }


    private Map<String, Object> publicSummary(MemberProfile profile) {
        return ProfileController.mapOf(
                "memberId", profile.memberId,
                "displayName", profile.displayNameSnapshot,
                "avatarUrl", profile.avatarUrl,
                "minecraftId", profile.minecraftId,
                "minecraftUuid", profile.minecraftUuid,
                "skinUrl", profile.skinUrl,
                "group", groupSummary(profile.groupId),
                "status", profile.status,
                // 2026-12-09 花蝉：档案里那句「在线」以后只表示在官网在线（5 分钟内有请求），
                // 别人看成员名录、点进详情都看得到；游戏在线另开一张「正在游玩」卡片。
                "onlineNow", cn.beiming.core.OnlinePresence.isOnline(profile.userId),
                "joinedAt", profile.joinedAt == null ? null : profile.joinedAt.toString(),
                "bio", profile.bio == null ? null : profile.bio.substring(0, Math.min(160, profile.bio.length())),
                "reviewDirection", profile.reviewDirection,
                "modpackTags", new ArrayList<>(profile.modpackTags),
                "featuredWorkCount", (int) profile.works.stream().filter(work -> work.publicVisible).count(),
                "milestoneCount", (int) profile.milestones.stream().filter(milestone -> milestone.publicVisible).count(),
                "updatedAt", profile.updatedAt.toString()
        );
    }

    private Map<String, Object> publicDetail(MemberProfile profile) {
        Map<String, Object> detail = publicSummary(profile);
        detail.put("bio", profile.bio);
        detail.put("milestones", profile.milestones.stream().filter(item -> item.publicVisible).map(this::milestoneMap).toList());
        detail.put("workSnapshots", profile.works.stream().filter(item -> item.publicVisible).map(this::workMap).toList());
        cn.beiming.core.ActivityParticipationLookup lookup = activityParticipation.getIfAvailable();
        cn.beiming.core.ActivityParticipationLookup.Participation participation = lookup == null
                ? cn.beiming.core.ActivityParticipationLookup.Participation.EMPTY
                : lookup.summaryOf(profile.userId);
        Map<String, Object> activitySummary = new LinkedHashMap<>();
        activitySummary.put("eventsJoined", participation.registrations());
        activitySummary.put("eventsAttended", participation.attended());
        activitySummary.put("awardsWon", participation.awards());
        activitySummary.put("lastParticipatedAt", participation.lastParticipatedAt());
        detail.put("activitySummary", activitySummary);

        Map<String, Object> contributionSummary = new LinkedHashMap<>();
        contributionSummary.put("works", (int) profile.works.stream().filter(item -> item.publicVisible).count());
        contributionSummary.put("milestones", (int) profile.milestones.stream().filter(item -> item.publicVisible).count());
        contributionSummary.put("memberSinceDays", profile.joinedAt == null ? 0
                : (int) java.time.temporal.ChronoUnit.DAYS.between(profile.joinedAt, java.time.Instant.now()));
        detail.put("contributionSummary", contributionSummary);
        detail.put("createdAt", profile.createdAt.toString());
        return detail;
    }

    private Map<String, Object> currentView(MemberProfile profile) {
        Map<String, Object> map = adminProfile(profile);
        map.remove("adminNote");
        return map;
    }

    private Map<String, Object> adminProfile(MemberProfile profile) {
        return ProfileController.mapOf(
                "memberId", profile.memberId,
                "userId", profile.userId,
                "displayNameSnapshot", profile.displayNameSnapshot,
                "authUserStatusSnapshot", profile.authUserStatusSnapshot,
                "authRolesSnapshot", new ArrayList<>(profile.authRolesSnapshot),
                "avatarUrl", profile.avatarUrl,
                "minecraftId", profile.minecraftId,
                "minecraftUuid", profile.minecraftUuid,
                "skinUrl", profile.skinUrl,
                "group", groupSummary(profile.groupId),
                "status", profile.status,
                "visibility", profile.visibility,
                "joinedAt", profile.joinedAt == null ? null : profile.joinedAt.toString(),
                "bio", profile.bio,
                "reviewDirection", profile.reviewDirection,
                "modpackTags", new ArrayList<>(profile.modpackTags),
                "adminNote", profile.adminNote,
                "milestones", profile.milestones.stream().map(this::milestoneMap).toList(),
                "workSnapshots", profile.works.stream().map(this::workMap).toList(),
                "createdAt", profile.createdAt.toString(),
                "updatedAt", profile.updatedAt.toString(),
                "archivedAt", profile.archivedAt == null ? null : profile.archivedAt.toString()
        );
    }

    private Map<String, Object> groupSummary(String groupId) {
        return groupId == null ? null : groupMap(groupsById.get(groupId));
    }

    private Map<String, Object> groupMap(MemberGroup group) {
        return ProfileController.mapOf(
                "id", group.id,
                "name", group.name,
                "description", group.description,
                "color", group.color,
                "sortOrder", group.sortOrder,
                "archived", group.archived,
                "createdAt", group.createdAt.toString(),
                "updatedAt", group.updatedAt.toString(),
                "archivedAt", group.archivedAt == null ? null : group.archivedAt.toString()
        );
    }

    private Map<String, Object> milestoneMap(MemberMilestone item) {
        return ProfileController.mapOf("id", item.id, "type", item.type, "title", item.title, "description", item.description, "happenedAt", item.happenedAt.toString(), "publicVisible", item.publicVisible, "sortOrder", item.sortOrder, "createdAt", item.createdAt.toString(), "updatedAt", item.updatedAt.toString());
    }

    private Map<String, Object> workMap(MemberWork item) {
        return ProfileController.mapOf("id", item.id, "type", item.type, "title", item.title, "summary", item.summary, "coverUrl", item.coverUrl, "sourceModule", item.sourceModule, "sourceId", item.sourceId, "publicVisible", item.publicVisible, "sortOrder", item.sortOrder, "createdAt", item.createdAt.toString(), "updatedAt", item.updatedAt.toString());
    }

    private Map<String, Object> auditMap(ProfileAudit audit) {
        return ProfileController.mapOf(
                "id", audit.id,
                "requestId", audit.requestId,
                "actorUserId", audit.actorUserId,
                "actorRole", audit.actorRole,
                "actorPermissions", audit.actorPermissions,
                "sourceIp", audit.sourceIp,
                "targetType", "MEMBER_PROFILE",
                "targetId", audit.targetId,
                "action", audit.action,
                "riskLevel", audit.riskLevel,
                "reason", audit.reason,
                "paramsSummary", audit.paramsSummary,
                "beforeState", audit.beforeState,
                "afterState", audit.afterState,
                "result", audit.result,
                "failureReason", audit.failureReason,
                "createdAt", audit.createdAt.toString()
        );
    }

    private MemberProfile profile(String memberId) {
        MemberProfile profile = profilesById.get(memberId);
        if (profile == null) {
            throw new ApiException(43200, HttpStatus.NOT_FOUND, "profile not found");
        }
        return profile;
    }

    private MemberProfile profileByUserId(String userId) {
        String memberId = memberIdByUserId.get(userId);
        if (memberId == null) {
            throw new ApiException(43200, HttpStatus.NOT_FOUND, "profile not found");
        }
        return profile(memberId);
    }

    private MemberGroup group(String groupId) {
        MemberGroup group = groupsById.get(groupId);
        if (group == null) {
            throw new ApiException(43201, HttpStatus.NOT_FOUND, "group not found");
        }
        return group;
    }

    private void validateProfilePatch(MemberProfile profile) {
        validateUrlNullable(profile.avatarUrl, "avatarUrl");
        validateUrlNullable(profile.skinUrl, "skinUrl");
        validateLengthNullable(profile.bio, 1000, "bio");
        validateLengthNullable(profile.adminNote, 1000, "adminNote");
        if (profile.groupId != null && !groupsById.containsKey(profile.groupId)) throw new ApiException(43201, HttpStatus.NOT_FOUND, "group not found");
        if (profile.visibility != null && !Set.of("PUBLIC", "PRIVATE").contains(profile.visibility)) throw ApiException.badRequest("visibility");
        if (profile.minecraftId != null && !Pattern.matches("[A-Za-z0-9_]{3,16}", profile.minecraftId)) throw ApiException.badRequest("minecraftId");
        if (profile.minecraftUuid != null && !Pattern.matches("[a-f0-9]{32}", profile.minecraftUuid)) throw ApiException.badRequest("minecraftUuid");
    }

    private void ensureMinecraftUnique(String selfMemberId, String minecraftId, String minecraftUuid) {
        for (MemberProfile profile : profilesById.values()) {
            if (Objects.equals(profile.memberId, selfMemberId) || "ARCHIVED".equals(profile.status)) continue;
            if (minecraftId != null && minecraftId.equals(profile.minecraftId)) {
                throw new ApiException(43211, HttpStatus.CONFLICT, "minecraft conflict");
            }
            if (minecraftUuid != null && minecraftUuid.equals(profile.minecraftUuid)) {
                throw new ApiException(43211, HttpStatus.CONFLICT, "minecraft conflict");
            }
        }
    }

    private void ensureGroupNameAvailable(String name, String selfGroupId) {
        for (MemberGroup group : groupsById.values()) {
            if (!group.archived && !Objects.equals(group.id, selfGroupId) && group.name.equalsIgnoreCase(name)) {
                throw new ApiException(43001, HttpStatus.CONFLICT, "group name conflict");
            }
        }
    }

    private void validateGroupFields(String name, String description, String color) {
        validateLength(name, 2, 24, "name");
        validateLengthNullable(description, 200, "description");
        if (color != null && !Pattern.matches("#[A-Fa-f0-9]{6}", color)) {
            throw ApiException.badRequest("color");
        }
    }

    private void audit(String action, AuthUser actor, HttpServletRequest request, String targetId, String reason, Set<String> changedFields, String before, String after) {
        if (failNextAudit) {
            failNextAudit = false;
            throw new AuditWriteException("profile audit failed");
        }
        audits.add(new ProfileAudit(
                "aud_" + UUID.randomUUID(),
                RequestIdFilter.currentRequestId(),
                actor.userId,
                String.join(",", actor.roles),
                String.join(",", actor.permissions),
                sourceIp(request),
                targetId,
                action,
                reason,
                paramsSummary(changedFields),
                before,
                after,
                "MEDIUM",
                "SUCCESS",
                null,
                now()
        ));
    }

    private Map<String, Object> page(List<Map<String, Object>> rows, int page, int pageSize) {
        int from = Math.min((page - 1) * pageSize, rows.size());
        int to = Math.min(from + pageSize, rows.size());
        return ProfileController.mapOf("items", rows.subList(from, to), "page", page, "pageSize", pageSize, "total", rows.size());
    }

    private void validatePage(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ApiException(40002, HttpStatus.BAD_REQUEST, "invalid page");
        }
    }

    private void validateKeyword(String keyword) {
        if (keyword != null && keyword.length() > 50) {
            throw ApiException.badRequest("keyword");
        }
    }

    private void validateSort(String sort, Set<String> allowed) {
        if (sort != null && !allowed.contains(sort)) {
            throw ApiException.badRequest("sort");
        }
    }

    /** 整合包服标签：最多 3 个，每个 1–16 字，去重保序；不接受空串与非数组。 */
    private List<String> parseModpackTags(Object raw) {
        if (!(raw instanceof List<?> list)) {
            throw ApiException.badRequest("modpackTags");
        }
        LinkedHashSet<String> tags = new LinkedHashSet<>();
        for (Object item : list) {
            String value = item == null ? "" : item.toString().trim();
            if (value.isEmpty() || value.length() > 16) {
                throw ApiException.badRequest("modpackTags");
            }
            tags.add(value);
        }
        if (tags.size() > 3) {
            throw ApiException.badRequest("modpackTags");
        }
        return new ArrayList<>(tags);
    }

    private String requiredString(Map<String, Object> body, String field) {
        String value = optionalString(body, field);
        if (value == null || value.isBlank()) {
            throw ApiException.badRequest(field);
        }
        return value;
    }

    private String optionalString(Map<String, Object> body, String field) {
        if (!body.containsKey(field) || body.get(field) == null) return null;
        return String.valueOf(body.get(field));
    }

    private String optionalStringOrDefault(Map<String, Object> body, String field, String fallback) {
        String value = optionalString(body, field);
        return value == null ? fallback : value;
    }

    private int intValue(Map<String, Object> body, String field) {
        Object value = body.get(field);
        if (value instanceof Number number) return number.intValue();
        throw ApiException.badRequest(field);
    }

    private int intOrDefault(Map<String, Object> body, String field, int fallback) {
        return body.containsKey(field) ? intValue(body, field) : fallback;
    }

    private boolean booleanValue(Map<String, Object> body, String field) {
        Object value = body.get(field);
        if (value instanceof Boolean bool) return bool;
        throw ApiException.badRequest(field);
    }

    private Instant optionalInstant(Map<String, Object> body, String field, Instant fallback) {
        String value = optionalString(body, field);
        if (value == null) {
            return fallback;
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ex) {
            throw ApiException.badRequest(field);
        }
    }

    private Instant requiredInstant(Map<String, Object> body, String field) {
        String value = requiredString(body, field);
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ex) {
            throw ApiException.badRequest(field);
        }
    }

    private void validateUrlNullable(String value, String field) {
        if (value == null) return;
        if (value.length() > 500 || !(value.startsWith("http://") || value.startsWith("https://") || value.startsWith("/"))) {
            throw ApiException.badRequest(field);
        }
    }

    private void validateLength(String value, int min, int max, String field) {
        if (value == null || value.length() < min || value.length() > max) {
            throw ApiException.badRequest(field);
        }
    }

    private void validateLengthNullable(String value, int max, String field) {
        if (value != null && value.length() > max) {
            throw ApiException.badRequest(field);
        }
    }

    private String signature(Object value) {
        try {
            return objectMapper.writeValueAsString(canonicalize(value));
        } catch (JsonProcessingException e) {
            return String.valueOf(value);
        }
    }

    private Object canonicalize(Object value) {
        if (value instanceof Map<?, ?> rawMap) {
            Map<String, Object> sorted = new java.util.TreeMap<>();
            rawMap.forEach((key, item) -> sorted.put(String.valueOf(key), canonicalize(item)));
            return sorted;
        }
        if (value instanceof List<?> rows) {
            return rows.stream().map(this::canonicalize).toList();
        }
        return value;
    }

    private Set<String> changedFields(Map<String, Object> body) {
        LinkedHashSet<String> fields = new LinkedHashSet<>(body.keySet());
        fields.remove("reason");
        fields.remove("idempotencyKey");
        return fields;
    }

    private String paramsSummary(Set<String> changedFields) {
        return "fields=" + changedFields.stream().sorted().toList();
    }

    private String sourceIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        String remote = request.getRemoteAddr();
        return remote == null || remote.isBlank() ? null : remote;
    }

    private String state(MemberProfile profile) {
        return profile.memberId + "|" + profile.userId + "|" + profile.displayNameSnapshot + "|" + profile.status + "|" + profile.visibility + "|" + profile.groupId + "|" + profile.minecraftUuid;
    }

    private Instant now() {
        return Instant.now();
    }

    void failNextPublicRead() {
        failNextPublicRead = true;
    }

    void failNextAudit() {
        failNextAudit = true;
    }

    List<String> auditActions() {
        return audits.stream().map(audit -> audit.action).toList();
    }

    boolean usesAuthImplementation() {
        return false;
    }

    String memberIdByUserId(String userId) {
        return memberIdByUserId.get(userId);
    }

    /**
     * 按账号查档案显示名。没建档返回 null —— 调用方自己决定回落。
     */
    String displayNameSnapshotByUserId(String userId) {
        String memberId = memberIdByUserId.get(userId);
        if (memberId == null) return null;
        MemberProfile profile = profilesById.get(memberId);
        return profile == null ? null : profile.displayNameSnapshot;
    }

    boolean memberExistsByUserId(String userId) {
        return memberIdByUserId.containsKey(userId);
    }

    String groupIdByName(String name) {
        return groupsById.values().stream().filter(group -> group.name.equals(name)).findFirst().orElseThrow().id;
    }

    String minecraftUuidByUserId(String userId) {
        return profileByUserId(userId).minecraftUuid;
    }

    String profileBioByUserId(String userId) {
        return profileByUserId(userId).bio;
    }

    String firstMilestoneId(String memberId) {
        return profile(memberId).milestones.getFirst().id;
    }

    String firstWorkId(String memberId) {
        return profile(memberId).works.getFirst().id;
    }

    int milestoneCount(String memberId) {
        return profile(memberId).milestones.size();
    }

    int workCount(String memberId) {
        return profile(memberId).works.size();
    }
}

@RestControllerAdvice(assignableTypes = ProfileController.class)
class ProfileExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ProfileExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Map<String, Object>> api(ApiException exception) {
        Map<String, Object> body = ProfileController.envelope(exception.code, exception.getMessage(), null);
        body.put("requestId", RequestIdFilter.currentRequestId());
        if (exception.code == 40001) {
            body.put("errors", List.of(Map.of("field", exception.field == null ? "request" : exception.field, "reason", exception.getMessage())));
        }
        return ResponseEntity.status(exception.status).body(body);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<Map<String, Object>> methodNotSupported(HttpRequestMethodNotSupportedException exception) {
        Map<String, Object> body = ProfileController.envelope(40000, "invalid request", null);
        body.put("requestId", RequestIdFilter.currentRequestId());
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(body);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, Object>> any(Exception exception) {
        log.error("profile 未预期异常 → 51200，requestId={}", RequestIdFilter.currentRequestId(), exception);

        int code = exception instanceof AuditWriteException ? 51201 : 51200;
        Map<String, Object> body = ProfileController.envelope(code, exception instanceof AuditWriteException ? "profile audit failed" : "profile internal error", null);
        body.put("requestId", RequestIdFilter.currentRequestId());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }
}

@Component
class RequestIdFilter extends OncePerRequestFilter {
    private static final ThreadLocal<String> REQUEST_ID = new ThreadLocal<>();
    private static final Pattern REQUEST_ID_PATTERN = Pattern.compile("[A-Za-z0-9_.:-]{1,128}");

    static String currentRequestId() {
        String id = REQUEST_ID.get();
        return id == null ? "req_unknown" : id;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        String requestId = request.getHeader("X-Request-Id");
        if (requestId == null || requestId.isBlank()) {
            requestId = "req_" + UUID.randomUUID();
        } else if (!REQUEST_ID_PATTERN.matcher(requestId).matches()) {
            REQUEST_ID.set("req_invalid");
            response.setStatus(HttpStatus.BAD_REQUEST.value());
            response.setHeader("X-Request-Id", "req_invalid");
            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write("{\"code\":40001,\"message\":\"invalid request\",\"data\":null,\"requestId\":\"req_invalid\",\"errors\":[{\"field\":\"X-Request-Id\",\"reason\":\"invalid request\"}]}");
            REQUEST_ID.remove();
            return;
        }
        REQUEST_ID.set(requestId);
        response.setHeader("X-Request-Id", requestId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            REQUEST_ID.remove();
        }
    }
}

class ApiException extends RuntimeException {
    final int code;
    final HttpStatus status;
    final String field;

    ApiException(int code, HttpStatus status, String message) {
        this(code, status, message, null);
    }

    ApiException(int code, HttpStatus status, String message, String field) {
        super(message);
        this.code = code;
        this.status = status;
        this.field = field;
    }

    static ApiException badRequest(String field) {
        return new ApiException(40001, HttpStatus.BAD_REQUEST, "invalid request", field);
    }
}

class AuditWriteException extends RuntimeException {
    AuditWriteException(String message) {
        super(message);
    }
}

class AuthUser {
    final String userId;
    final String displayName;
    final LinkedHashSet<String> roles;
    final LinkedHashSet<String> permissions;
    final String status;
    final MinecraftBinding minecraftBinding;

    AuthUser(String userId, String displayName, Set<String> roles, Set<String> permissions, String status, MinecraftBinding minecraftBinding) {
        this.userId = userId;
        this.displayName = displayName;
        this.roles = new LinkedHashSet<>(roles);
        this.permissions = new LinkedHashSet<>(permissions);
        this.status = status;
        this.minecraftBinding = minecraftBinding;
    }

    AuthUser copy() {
        return new AuthUser(userId, displayName, roles, permissions, status, minecraftBinding);
    }
}

class MinecraftBinding {
    final String minecraftId;
    final String minecraftUuid;
    final Instant verifiedAt;
    final String source;

    MinecraftBinding(String minecraftId, String minecraftUuid, Instant verifiedAt, String source) {
        this.minecraftId = minecraftId;
        this.minecraftUuid = minecraftUuid;
        this.verifiedAt = verifiedAt;
        this.source = source;
    }
}

class MemberGroup {
    final String id;
    String name;
    String description;
    String color;
    int sortOrder;
    boolean archived;
    final Instant createdAt;
    Instant updatedAt;
    Instant archivedAt;

    MemberGroup(String id, String name, String description, String color, int sortOrder, boolean archived, Instant createdAt, Instant updatedAt, Instant archivedAt) {
        this.id = id;
        this.name = name;
        this.description = description;
        this.color = color;
        this.sortOrder = sortOrder;
        this.archived = archived;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.archivedAt = archivedAt;
    }

    MemberGroup copy() {
        return new MemberGroup(id, name, description, color, sortOrder, archived, createdAt, updatedAt, archivedAt);
    }
}

class MemberProfile {
    final String memberId;
    final String userId;
    String displayNameSnapshot;
    String authUserStatusSnapshot;
    LinkedHashSet<String> authRolesSnapshot;
    String avatarUrl;
    String minecraftId;
    String minecraftUuid;
    String skinUrl;
    String groupId;
    String status;
    String visibility;
    Instant joinedAt;
    String bio;
    String adminNote;
    final Instant createdAt;
    Instant updatedAt;
    Instant archivedAt;
    List<MemberMilestone> milestones = new ArrayList<>();
    List<MemberWork> works = new ArrayList<>();
    /** 生电审核方向：REDSTONE / BUILDING / LATE_GAME / GENERAL / TRAINEE；整合包玩家为空。 */
    String reviewDirection;
    /** 整合包服标签（愚者服 / 终焉决斗 / 方可梦 …），生电玩家为空。 */
    List<String> modpackTags = new ArrayList<>();

    MemberProfile(String memberId, String userId, String displayNameSnapshot, String authUserStatusSnapshot, Set<String> authRolesSnapshot, String avatarUrl, String minecraftId, String minecraftUuid, String skinUrl, String groupId, String status, String visibility, Instant joinedAt, String bio, String adminNote, Instant createdAt, Instant updatedAt, Instant archivedAt) {
        this.memberId = memberId;
        this.userId = userId;
        this.displayNameSnapshot = displayNameSnapshot;
        this.authUserStatusSnapshot = authUserStatusSnapshot;
        this.authRolesSnapshot = new LinkedHashSet<>(authRolesSnapshot);
        this.avatarUrl = avatarUrl;
        this.minecraftId = minecraftId;
        this.minecraftUuid = minecraftUuid;
        this.skinUrl = skinUrl;
        this.groupId = groupId;
        this.status = status;
        this.visibility = visibility;
        this.joinedAt = joinedAt;
        this.bio = bio;
        this.adminNote = adminNote;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.archivedAt = archivedAt;
    }

    MemberProfile copy() {
        MemberProfile copy = new MemberProfile(memberId, userId, displayNameSnapshot, authUserStatusSnapshot, authRolesSnapshot, avatarUrl, minecraftId, minecraftUuid, skinUrl, groupId, status, visibility, joinedAt, bio, adminNote, createdAt, updatedAt, archivedAt);
        copy.milestones = new ArrayList<>(milestones);
        copy.works = new ArrayList<>(works);
        copy.reviewDirection = reviewDirection;
        copy.modpackTags = new ArrayList<>(modpackTags);
        return copy;
    }
}

class MemberMilestone {
    final String id;
    final String type;
    final String title;
    final String description;
    final Instant happenedAt;
    final boolean publicVisible;
    final int sortOrder;
    final Instant createdAt;
    final Instant updatedAt;

    MemberMilestone(String id, String type, String title, String description, Instant happenedAt, boolean publicVisible, int sortOrder, Instant createdAt, Instant updatedAt) {
        this.id = id;
        this.type = type;
        this.title = title;
        this.description = description;
        this.happenedAt = happenedAt;
        this.publicVisible = publicVisible;
        this.sortOrder = sortOrder;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }
}

class MemberWork {
    final String id;
    final String type;
    final String title;
    final String summary;
    final String coverUrl;
    final String sourceModule;
    final String sourceId;
    final boolean publicVisible;
    final int sortOrder;
    final Instant createdAt;
    final Instant updatedAt;

    MemberWork(String id, String type, String title, String summary, String coverUrl, String sourceModule, String sourceId, boolean publicVisible, int sortOrder, Instant createdAt, Instant updatedAt) {
        this.id = id;
        this.type = type;
        this.title = title;
        this.summary = summary;
        this.coverUrl = coverUrl;
        this.sourceModule = sourceModule;
        this.sourceId = sourceId;
        this.publicVisible = publicVisible;
        this.sortOrder = sortOrder;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }
}

class ProfileAudit {
    final String id;
    final String requestId;
    final String actorUserId;
    final String actorRole;
    final String actorPermissions;
    final String sourceIp;
    final String targetId;
    final String action;
    final String reason;
    final String paramsSummary;
    final String beforeState;
    final String afterState;
    final String riskLevel;
    final String result;
    final String failureReason;
    final Instant createdAt;

    ProfileAudit(String id, String requestId, String actorUserId, String actorRole, String actorPermissions, String sourceIp, String targetId, String action, String reason, String paramsSummary, String beforeState, String afterState, String riskLevel, String result, String failureReason, Instant createdAt) {
        this.id = id;
        this.requestId = requestId;
        this.actorUserId = actorUserId;
        this.actorRole = actorRole;
        this.actorPermissions = actorPermissions;
        this.sourceIp = sourceIp;
        this.targetId = targetId;
        this.action = action;
        this.reason = reason;
        this.paramsSummary = paramsSummary;
        this.beforeState = beforeState;
        this.afterState = afterState;
        this.riskLevel = riskLevel;
        this.result = result;
        this.failureReason = failureReason;
        this.createdAt = createdAt;
    }
}

class IdempotencyRecord {
    final String signature;
    final Map<String, Object> payload;

    IdempotencyRecord(String signature, Map<String, Object> payload) {
        this.signature = signature;
        this.payload = payload;
    }
}

/**
 * 头像文件的落盘与读取。
 *
 * <p>只按**魔术字节**判定图片类型，绝不信任声明的 Content-Type 或扩展名：
 * 放 svg/html 进来等于给站内多开一个可执行脚本的 XSS 面。
 */
@Service
class AvatarStorage {

    static final long MAX_BYTES = 2L * 1024 * 1024;

    /** 文件名白名单：{@code av-} 前缀 + 字母数字点下划线横线。读取端点靠它防路径穿越。 */
    private static final java.util.regex.Pattern FILE_NAME =
            java.util.regex.Pattern.compile("^av-[A-Za-z0-9._-]+\\.(png|jpg|jpeg|gif|webp)$");

    private final java.nio.file.Path directory;

    AvatarStorage(@org.springframework.beans.factory.annotation.Value("${beiming.profile.avatar-dir:./data/profile-avatars}") String directory) {
        this.directory = java.nio.file.Paths.get(directory).toAbsolutePath().normalize();
    }

    /** 按魔术字节判定图片类型；不认识返回 null。 */
    static String detectExtension(byte[] bytes) {
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G'
                && bytes[4] == 0x0D && bytes[5] == 0x0A && bytes[6] == 0x1A && bytes[7] == 0x0A) {
            return "png";
        }
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if (bytes.length >= 6 && bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8'
                && (bytes[4] == '7' || bytes[4] == '9') && bytes[5] == 'a') {
            return "gif";
        }
        if (bytes.length >= 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "webp";
        }
        return null;
    }

    /** 落盘并返回文件名（{@code av-<userId>-<epochMillis>.<ext>}）。 */
    synchronized String store(String userId, byte[] bytes, String extension) throws java.io.IOException {
        java.nio.file.Files.createDirectories(directory);
        long stamp = System.currentTimeMillis();
        while (true) {
            String fileName = "av-" + safeSegment(userId) + "-" + stamp + "." + extension;
            java.nio.file.Path target = directory.resolve(fileName).normalize();
            if (!target.startsWith(directory)) {
                throw new java.io.IOException("avatar path escapes storage directory");
            }
            try {
                java.nio.file.Files.write(target, bytes, java.nio.file.StandardOpenOption.CREATE_NEW);
                return fileName;
            } catch (java.nio.file.FileAlreadyExistsException conflict) {
                // 同毫秒重复上传：时间戳 +1ms 重试，文件名仍是契约格式。
                stamp++;
            }
        }
    }

    /** 解析待读取的文件名；不在白名单或不存在则返回空。 */
    java.util.Optional<java.nio.file.Path> resolve(String fileName) {
        if (fileName == null || !FILE_NAME.matcher(fileName).matches()) {
            return java.util.Optional.empty();
        }
        java.nio.file.Path target = directory.resolve(fileName).normalize();
        if (!target.startsWith(directory) || !java.nio.file.Files.isRegularFile(target)) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(target);
    }

    static String contentType(String fileName) {
        String lower = fileName.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lower.endsWith(".gif")) {
            return "image/gif";
        }
        if (lower.endsWith(".webp")) {
            return "image/webp";
        }
        return "application/octet-stream";
    }

    /** 只留安全字符，防止 userId 里的怪字符影响文件名。 */
    private static String safeSegment(String value) {
        String cleaned = value == null ? "" : value.replaceAll("[^A-Za-z0-9._-]", "_");
        return cleaned.isEmpty() ? "user" : cleaned;
    }

    /** 删除落盘文件；只用于写库失败时的回滚，删不掉也不盖住原始异常。 */
    void delete(String fileName) {
        resolve(fileName).ifPresent(path -> {
            try {
                java.nio.file.Files.deleteIfExists(path);
            } catch (java.io.IOException ignored) {
                // 回滚尽力而为。
            }
        });
    }

    static String urlOf(String fileName) {
        return "/api/v1/profile/avatars/" + fileName;
    }
}
