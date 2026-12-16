package cn.beiming.follows;

import cn.beiming.core.AccountDisplayNameHolder;
import cn.beiming.core.AuthSessionResolver;
import cn.beiming.core.MemberAccountHolder;
import cn.beiming.follows.persistence.FollowsIdempotencyConflict;
import cn.beiming.follows.persistence.FollowsPersistence;
import cn.beiming.follows.persistence.FollowRecord;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 关注关系（follows）：单向关注，关注者是当前登录账号，被关注者是公开成员编号 mem_*。
 *
 * <p>契约见 docs/api-reference.md「关注关系（/follows）」。
 * 跨模块只读：成员编号 → 账号走 {@link MemberAccountHolder}，显示名走
 * {@link AccountDisplayNameHolder}（都由 profile / auth 在启动时安装，缺省返回空）。
 * 不读写 profile / auth 的表。
 *
 * <p>持久化：follows 表 + 公共审计 / 幂等 / 请求日志同事务；启动时从库读回。
 */
@RestController
@RequestMapping("/api/v1/follows")
class FollowsController {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_IDEMPOTENCY_KEY = 80;
    private static final int MIN_IDEMPOTENCY_KEY = 8;

    private final ObjectProvider<AuthSessionResolver> sessionResolver;
    private final ObjectProvider<cn.beiming.core.MemberLookup> memberLookup;
    private final FollowsPersistence persistence;
    private final FollowsStore store;

    FollowsController(ObjectProvider<AuthSessionResolver> sessionResolver,
                      ObjectProvider<cn.beiming.core.MemberLookup> memberLookup,
                      FollowsPersistence persistence) {
        this.sessionResolver = sessionResolver;
        this.memberLookup = memberLookup;
        this.persistence = persistence;
        this.store = new FollowsStore(persistence);
    }

    // ── 当前用户：关注列表 / 粉丝列表 ────────────────────────────────────

    @GetMapping("/me/following")
    ResponseEntity<Map<String, Object>> myFollowing(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                    @RequestParam(required = false) String page,
                                                    @RequestParam(required = false) String pageSize) {
        Resolved me = require(authorization);
        Paging paging = paging(page, pageSize);
        List<FollowRecord> all = store.followingOf(me.userId);
        List<Map<String, Object>> items = new ArrayList<>();
        int from = Math.min((paging.page - 1) * paging.pageSize, all.size());
        int to = Math.min(from + paging.pageSize, all.size());
        for (FollowRecord record : all.subList(from, to)) {
            items.add(row(record.followeeMemberId, record.createdAt));
        }
        return ok(pageBody(items, paging, all.size()));
    }

    @GetMapping("/me/followers")
    ResponseEntity<Map<String, Object>> myFollowers(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                    @RequestParam(required = false) String page,
                                                    @RequestParam(required = false) String pageSize) {
        Resolved me = require(authorization);
        Paging paging = paging(page, pageSize);
        String myMemberId = memberIdOfUser(me.userId);
        if (myMemberId == null) {
            return ok(pageBody(List.of(), paging, 0));
        }
        List<FollowRecord> all = store.followersOf(myMemberId);
        List<Map<String, Object>> items = new ArrayList<>();
        int from = Math.min((paging.page - 1) * paging.pageSize, all.size());
        int to = Math.min(from + paging.pageSize, all.size());
        for (FollowRecord record : all.subList(from, to)) {
            // 粉丝行：列表项显示的是 follower 的成员编号
            items.add(row(record.followerMemberId, record.createdAt));
        }
        return ok(pageBody(items, paging, all.size()));
    }

    // ── 当前用户：关注 / 取消关注 ────────────────────────────────────────

    @PostMapping("/me/following/{memberId}")
    ResponseEntity<Map<String, Object>> follow(HttpServletRequest request,
                                                @RequestHeader(value = "Authorization", required = false) String authorization,
                                                @PathVariable String memberId,
                                                @RequestBody(required = false) Map<String, Object> body) {
        Resolved me = require(authorization);
        String targetMemberId = requireMemberId(memberId);
        Target target = resolveTarget(targetMemberId);

        // 关注是「成员之间」的关系：两端都得是已建档成员，否则粉丝列表只能出 null。
        String myMemberId = memberIdOfUser(me.userId);
        if (myMemberId == null) {
            throw new FollowsException(HttpStatus.BAD_REQUEST, 40001, "member profile required");
        }
        if (target.userId.equals(me.userId()) || myMemberId.equals(targetMemberId)) {
            throw new FollowsException(HttpStatus.BAD_REQUEST, 40001, "cannot follow yourself");
        }

        String key = idempotencyKey(body);
        String fingerprint = fingerprint("follow", targetMemberId);
        Map<String, Object> replay = replayOrConflict(me.userId, "follows.follow", key, fingerprint);
        if (replay != null) {
            return ok(replay);
        }

        // 先落库再改内存：写库失败时不能留下「内存里关注了、库里没有」的脏状态。
        FollowRecord pending = store.prepare(me.userId(), myMemberId, target.userId, targetMemberId);
        Map<String, Object> data = followView(targetMemberId, true, store.followerCount(targetMemberId) + (pending == null ? 0 : 1),
                pending == null ? store.createdAt(me.userId(), target.userId()) : pending.createdAt);
        if (pending != null) {
            persistence.insertFollow(request, pending, me.role, "follows.follow", "FOLLOW_ADDED",
                    null, key, fingerprint, null, data);
        }
        store.commit(pending);
        return ok(data);
    }

    @DeleteMapping("/me/following/{memberId}")
    ResponseEntity<Map<String, Object>> unfollow(HttpServletRequest request,
                                                 @RequestHeader(value = "Authorization", required = false) String authorization,
                                                 @PathVariable String memberId,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        Resolved me = require(authorization);
        String targetMemberId = requireMemberId(memberId);
        Target target = resolveTarget(targetMemberId);

        String key = idempotencyKey(body);
        String fingerprint = fingerprint("unfollow", targetMemberId);
        Map<String, Object> replay = replayOrConflict(me.userId(), "follows.unfollow", key, fingerprint);
        if (replay != null) {
            return ok(replay);
        }

        // 同样先落库再改内存。
        FollowRecord existing = store.existing(me.userId(), target.userId());
        if (existing != null) {
            persistence.deleteFollow(request, existing, me.role, "follows.unfollow", "FOLLOW_REMOVED",
                    null, key, fingerprint, null, followView(targetMemberId, false, store.followerCount(targetMemberId) - 1, null));
        }
        store.remove(existing);
        return ok(followView(targetMemberId, false, store.followerCount(targetMemberId), null));
    }

    // ── 公开：成员关系摘要 ───────────────────────────────────────────────

    @GetMapping("/members/{memberId}")
    ResponseEntity<Map<String, Object>> memberSummary(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                      @PathVariable String memberId) {
        String targetMemberId = requireMemberId(memberId);
        Target target = resolveTarget(targetMemberId);
        String viewerId = optionalViewer(authorization);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("memberId", targetMemberId);
        data.put("displayName", target.displayName);
        data.put("followersCount", store.followerCount(targetMemberId));
        data.put("followingCount", store.followingCount(target.userId));
        data.put("following", viewerId != null && store.isFollowing(viewerId, target.userId));
        return ok(data);
    }

    // ── 内部 ─────────────────────────────────────────────────────────────

    private Map<String, Object> row(String memberId, Instant followedAt) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("memberId", memberId);
        item.put("displayName", AccountDisplayNameHolder.displayNameOf(userIdOfMember(memberId)));
        item.put("followedAt", followedAt == null ? null : followedAt.toString());
        return item;
    }

    private static Map<String, Object> followView(String memberId, boolean following, int followersCount, Instant followedAt) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("memberId", memberId);
        data.put("following", following);
        data.put("followersCount", followersCount);
        data.put("followedAt", followedAt == null ? null : followedAt.toString());
        return data;
    }

    private static Map<String, Object> pageBody(List<Map<String, Object>> items, Paging paging, int total) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("items", items);
        data.put("page", paging.page);
        data.put("pageSize", paging.pageSize);
        data.put("total", total);
        return data;
    }

    private record Paging(int page, int pageSize) {
    }

    private static Paging paging(String page, String pageSize) {
        int parsedPage;
        int parsedPageSize;
        try {
            parsedPage = page == null || page.isBlank() ? 1 : Integer.parseInt(page);
            parsedPageSize = pageSize == null || pageSize.isBlank() ? DEFAULT_PAGE_SIZE : Integer.parseInt(pageSize);
        } catch (NumberFormatException exception) {
            throw new FollowsException(HttpStatus.BAD_REQUEST, 40002, "invalid pagination");
        }
        if (parsedPage < 1 || parsedPageSize < 1 || parsedPageSize > MAX_PAGE_SIZE) {
            throw new FollowsException(HttpStatus.BAD_REQUEST, 40002, "invalid pagination");
        }
        return new Paging(parsedPage, parsedPageSize);
    }

    private String requireMemberId(String memberId) {
        if (memberId == null || memberId.isBlank()) {
            throw new FollowsException(HttpStatus.BAD_REQUEST, 40001, "memberId is required");
        }
        return memberId.trim();
    }

    private record Target(String userId, String displayName) {
    }

    /** 成员编号 → 账号：必须真实存在，否则 404/49970；不把未知字符串当成员。 */
    private Target resolveTarget(String memberId) {
        Optional<String> userId = MemberAccountHolder.userIdOfMember(memberId);
        if (userId.isEmpty()) {
            throw new FollowsException(HttpStatus.NOT_FOUND, 49970, "member not found");
        }
        String name = AccountDisplayNameHolder.displayNameOf(userId.get());
        if (name == null) {
            throw new FollowsException(HttpStatus.NOT_FOUND, 49970, "member not found");
        }
        return new Target(userId.get(), name);
    }

    private String memberIdOfUser(String userId) {
        cn.beiming.core.MemberLookup lookup = memberLookup.getIfAvailable();
        if (lookup == null) {
            return null;
        }
        return lookup.memberIdOf(userId).orElse(null);
    }

    private String userIdOfMember(String memberId) {
        return MemberAccountHolder.userIdOfMember(memberId).orElse(null);
    }

    private String optionalViewer(String authorization) {
        if (authorization == null || authorization.isBlank()) {
            return null;
        }
        AuthSessionResolver resolver = sessionResolver.getIfAvailable();
        if (resolver == null) {
            return null;
        }
        AuthSessionResolver.ResolvedSession session = resolver.resolve(authorization);
        return session == null ? null : session.userId();
    }

    private record Resolved(String userId, String role) {
    }

    private Resolved require(String authorization) {
        if (authorization == null || authorization.isBlank()) {
            throw new FollowsException(HttpStatus.UNAUTHORIZED, 41001, "unauthenticated");
        }
        AuthSessionResolver resolver = sessionResolver.getIfAvailable();
        AuthSessionResolver.ResolvedSession session = resolver == null ? null : resolver.resolve(authorization);
        if (session == null) {
            throw new FollowsException(HttpStatus.UNAUTHORIZED, 41001, "unauthenticated");
        }
        return new Resolved(session.userId(), session.role());
    }

    private static String idempotencyKey(Map<String, Object> body) {
        if (body == null || !body.containsKey("idempotencyKey") || body.get("idempotencyKey") == null) {
            return null;
        }
        String value = String.valueOf(body.get("idempotencyKey"));
        if (value.length() < MIN_IDEMPOTENCY_KEY || value.length() > MAX_IDEMPOTENCY_KEY) {
            throw new FollowsException(HttpStatus.BAD_REQUEST, 40001, "invalid idempotency key");
        }
        return value;
    }

    private static String fingerprint(String operation, String memberId) {
        return operation + ":" + memberId;
    }

    private Map<String, Object> replayOrConflict(String actorUserId, String scope, String key, String fingerprint) {
        if (key == null) {
            return null;
        }
        try {
            return persistence.replayIdempotency(actorUserId, scope, key, fingerprint);
        } catch (FollowsIdempotencyConflict conflict) {
            throw new FollowsException(HttpStatus.CONFLICT, 49972, "idempotency conflict");
        }
    }

    // ── 响应 ─────────────────────────────────────────────────────────────

    private static ResponseEntity<Map<String, Object>> ok(Map<String, Object> data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", 0);
        body.put("message", "ok");
        body.put("data", data);
        return ResponseEntity.ok(body);
    }
}

/**
 * 关注关系内存索引。写路径由 persistence 落库；启动时 {@link #hydrate()} 覆盖式读回。
 */
class FollowsStore {

    private final FollowsPersistence persistence;
    private final Map<String, FollowRecord> byPair = new ConcurrentHashMap<>();

    FollowsStore(FollowsPersistence persistence) {
        this.persistence = persistence;
        hydrate();
    }

    private static String pairKey(String followerUserId, String followeeUserId) {
        return followerUserId + "|" + followeeUserId;
    }

    void hydrate() {
        List<FollowRecord> loaded = persistence.loadFollows();
        if (loaded == null || loaded.isEmpty()) {
            return;
        }
        byPair.clear();
        for (FollowRecord record : loaded) {
            byPair.put(pairKey(record.followerUserId, record.followeeUserId), record);
        }
    }

    /** 已存在的那条关系（幂等重放/取关时用）；没有则 null。 */
    FollowRecord existing(String followerUserId, String followeeUserId) {
        return byPair.get(pairKey(followerUserId, followeeUserId));
    }

    /**
     * 为「待写入」的关系准备一条记录：已存在则返回 null（表示什么都不用写）。
     * 这里只生成、不进索引 —— 必须等 persistence 写库成功后再 commit，
     * 否则写库失败会留下「内存里关注了、库里没有」的脏状态。
     */
    FollowRecord prepare(String followerUserId, String followerMemberId,
                         String followeeUserId, String followeeMemberId) {
        if (byPair.containsKey(pairKey(followerUserId, followeeUserId))) {
            return null;
        }
        return new FollowRecord("flw-" + java.util.UUID.randomUUID(), followerUserId, followerMemberId,
                followeeUserId, followeeMemberId, Instant.now());
    }

    /** 写库成功后才落内存。 */
    synchronized void commit(FollowRecord record) {
        if (record != null) {
            byPair.putIfAbsent(pairKey(record.followerUserId, record.followeeUserId), record);
        }
    }

    /** 写库成功后才从内存移除。 */
    synchronized void remove(FollowRecord record) {
        if (record != null) {
            byPair.remove(pairKey(record.followerUserId, record.followeeUserId));
        }
    }

    /** 现有关系的关注时间；没有则 null。 */
    Instant createdAt(String followerUserId, String followeeUserId) {
        FollowRecord record = byPair.get(pairKey(followerUserId, followeeUserId));
        return record == null ? null : record.createdAt;
    }

    boolean isFollowing(String followerUserId, String followeeUserId) {
        return byPair.containsKey(pairKey(followerUserId, followeeUserId));
    }

    int followerCount(String followeeMemberId) {
        return (int) byPair.values().stream().filter(r -> followeeMemberId.equals(r.followeeMemberId)).count();
    }

    int followingCount(String followerUserId) {
        return (int) byPair.values().stream().filter(r -> followerUserId.equals(r.followerUserId)).count();
    }

    List<FollowRecord> followingOf(String followerUserId) {
        return byPair.values().stream()
                .filter(r -> followerUserId.equals(r.followerUserId))
                .sorted(Comparator.comparing((FollowRecord r) -> r.createdAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    List<FollowRecord> followersOf(String followeeMemberId) {
        return byPair.values().stream()
                .filter(r -> followeeMemberId.equals(r.followeeMemberId))
                .sorted(Comparator.comparing((FollowRecord r) -> r.createdAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }
}

class FollowsException extends RuntimeException {
    final HttpStatus status;
    final int code;

    FollowsException(HttpStatus status, int code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
}

@org.springframework.web.bind.annotation.RestControllerAdvice(assignableTypes = FollowsController.class)
class FollowsExceptionHandler {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(FollowsExceptionHandler.class);

    @ExceptionHandler(FollowsException.class)
    ResponseEntity<Map<String, Object>> handle(FollowsException exception) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", exception.code);
        body.put("message", exception.getMessage());
        body.put("data", null);
        return ResponseEntity.status(exception.status).body(body);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, Object>> handleUnexpected(jakarta.servlet.http.HttpServletRequest request, Exception exception) {
        LOG.error("follows 未预期异常 → 54700, path={} exception={}", request.getRequestURI(), exception, exception);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", 54700);
        body.put("message", "follows internal error");
        body.put("data", null);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }
}
