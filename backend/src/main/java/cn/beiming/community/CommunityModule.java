package cn.beiming.community;

import cn.beiming.engagement.persistence.CommunityPersistence;
import cn.beiming.engagement.TrustedGatewayAuth;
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
import org.springframework.web.bind.annotation.DeleteMapping;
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
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import cn.beiming.auth.AuthRecipientDirectory;
import cn.beiming.notification.NotificationDelivery;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Configuration
class CommunityModule {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(CommunityModule.class);

    /** 附件目录：默认落在 /app/data/community-media（volume 已覆盖 /app/data）。 */
    @Bean
    CommunityMediaStorage communityMediaStorage(
            @Value("${beiming.community.media-dir:./data/community-media}") String directory) {
        return new CommunityMediaStorage(directory);
    }

    @Bean
    CommunityStore communityStore(CommunityTestControls testControls, CommunityPersistence persistence,
                                  CommunityMediaStorage mediaStorage,
                                  org.springframework.beans.factory.ObjectProvider<cn.beiming.notification.NotificationDelivery> notificationDelivery,
                                  org.springframework.beans.factory.ObjectProvider<cn.beiming.auth.AuthRecipientDirectory> recipientDirectory,
                                  org.springframework.beans.factory.ObjectProvider<cn.beiming.core.MemberStatusLookup> memberStatusLookup,
                                  org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthUserSnapshotLookup> userSnapshotLookup,
                                  @Value("${beiming.community.post-interval-seconds:10}") long postIntervalSeconds,
                                  @Value("${beiming.community.post-edit-window-hours:24}") long postEditWindowHours) {
        CommunityStore store = new CommunityStore(testControls, persistence);
        store.setPostIntervalSeconds(postIntervalSeconds);
        store.setPostEditWindowHours(postEditWindowHours);
        store.wireMediaStorage(mediaStorage);
        // 启动回读：让库成为真实存储，而不是只在写的时候碰一下库。
        // 漏了这行，接口照旧 200、库里有行、审计也写，但重启后全部静默消失（第五次假持久化）。
        store.hydrate();
        // 举报链路通知（进队列提醒管理员 / 结案回执与警告）。用 ObjectProvider：
        // 只跑社区包的切片测试时不装配通知模块，这里拿到 null，业务照旧。
        store.wireNotifications(notificationDelivery.getIfAvailable(), recipientDirectory.getIfAvailable());
        // 作者快照取真实档案 / Minecraft 绑定（2026-12-17）：用 ObjectProvider，
        // 只跑社区切片测试时不装配 profile/auth，拿到 null 就退回旧口径。
        store.wireIdentityLookups(memberStatusLookup.getIfAvailable(), userSnapshotLookup.getIfAvailable());
        return store;
    }

    @Bean
    TestCommunityAuthProvider communityAuthProvider(
            org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> sessionResolver,
            org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthUserSnapshotLookup> userSnapshotLookup) {
        // 2026-12-03：同 content —— 只认硬编码 token 时真实会话恒 41001，
        // 举报处理台一打开就登出。测试桩仍然优先。
        // 2026-12-17：真实会话的 status 取自 auth 账号快照，不再写死 ACTIVE ——
        // 否则注册后还没建档的账号（auth 状态 PENDING_PROFILE）能发帖，
        // 待激活档案限制在真实用户身上永远不生效。
        return new TestCommunityAuthProvider(sessionResolver, userSnapshotLookup);
    }

    @Bean
    CommunityTestControls communityTestControls(@Value("${community.test-controls.enabled:false}") boolean enabled) {
        return new CommunityTestControls(enabled);
    }

    @Bean
    @ConditionalOnMissingBean
    CommunityFlowEvidenceRecorder communityFlowEvidenceRecorder() {
        return new NoopCommunityFlowEvidenceRecorder();
    }
}

@RestController
@RequestMapping("/api/v1/community")
class CommunityController {
    private final CommunityStore store;
    private final TestCommunityAuthProvider auth;
    private final CommunityFlowEvidenceRecorder evidenceRecorder;
    private final CommunityMediaStorage mediaStorage;

    CommunityController(CommunityStore store, TestCommunityAuthProvider auth,
                        CommunityFlowEvidenceRecorder evidenceRecorder, CommunityMediaStorage mediaStorage) {
        this.store = store;
        this.auth = auth;
        this.evidenceRecorder = evidenceRecorder;
        this.mediaStorage = mediaStorage;
    }

    /**
     * 上传社区附件（图片或视频）。
     *
     * <p>登录即可传，不要求任何角色 —— 发帖和评论都要用，卡角色等于把
     * 「能不能发图」和「是不是会员」绑在一起，没这个必要。
     */
    @PostMapping("/me/media")
    ResponseEntity<Map<String, Object>> uploadMedia(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(value = "file", required = false) org.springframework.web.multipart.MultipartFile file,
            HttpServletRequest request) throws java.io.IOException {
        CommunityUser actor = auth.requireUser(authorization);
        ResponseEntity<Map<String, Object>> response =
                ResponseEntity.status(org.springframework.http.HttpStatus.CREATED)
                        .body(okBody(store.uploadMedia(actor, file, request)));
        evidenceRecorder.recordPostWrite(request, "COMMUNITY_MEDIA_UPLOADED", response.getBody(), 201);
        return response;
    }

    /**
     * 读取附件。**免鉴权**：{@code <img src>} 和 {@code <video src>} 都带不上
     * Authorization 头，加鉴权的结果是全站裂图裂视频。
     *
     * <p>返回 {@code Resource} 而不是 {@code byte[]}：视频动辄上百 MB，
     * 读进内存会直接 OOM；交给 Spring 的 Resource 转换器还能自动支持
     * Range 请求，视频才能拖动进度条。
     */
    @GetMapping("/media/{fileName}")
    ResponseEntity<org.springframework.core.io.Resource> media(@PathVariable String fileName) {
        java.nio.file.Path path = mediaStorage.resolve(fileName)
                .orElseThrow(() -> new CommunityException(404, 40401, "media not found"));
        return ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(
                        CommunityMediaStorage.contentType(fileName)))
                .header("Cache-Control", "public, max-age=31536000, immutable")
                .header("Accept-Ranges", "bytes")
                .body(new org.springframework.core.io.FileSystemResource(path));
    }

    @GetMapping("/boards")
    Map<String, Object> publicBoards(@RequestParam Map<String, String> query) {
        return ok(store.publicBoards(query));
    }

    /** 话题由帖子标签自然聚合而来，没有独立的建板流程，所以这里只读；支持分页、关键词与排序。 */
    @GetMapping("/topics")
    Map<String, Object> publicTopics(@RequestParam Map<String, String> query) {
        return ok(store.publicTopics(query));
    }

    @GetMapping("/boards/{boardId}")
    Map<String, Object> publicBoard(@PathVariable String boardId) {
        return ok(store.publicBoard(boardId));
    }

    @GetMapping("/posts")
    Map<String, Object> publicPosts(@RequestParam Map<String, String> query) {
        return ok(store.publicPosts(query));
    }

    @GetMapping("/posts/{postId}")
    Map<String, Object> publicPost(@PathVariable String postId,
                                   @RequestHeader(value = "Authorization", required = false) String authorization,
                                   HttpServletRequest request) {
        // 2026-12-09：作者本人要能看到自己那条待审帖。
        // 改之前只有 APPROVED 能读，普通用户命中「可疑」词后点自己刚发的帖子是 404，
        // 会以为发丢了然后重复提交 —— 评论早就是「作者可见 + 审核中标记」，帖子没跟上。
        CommunityUser me = optionalUser(authorization);
        Map<String, Object> view = store.publicPost(postId, me, request);
        // 2026-12-03：已登录时补「我是否点过赞」。之前不回传，用户点完赞一刷新按钮
        // 又显示「点赞」，再点一次其实是取消 —— 按钮在骗人。游客不带这个字段。
        if (me != null) {
            view.put("likedByMe", store.hasPostLike(me.userId(), postId));
            // 收藏同理：不回传的话，收藏按钮刷新后又会变回「未收藏」，点一下反而是取消。
            view.put("favoritedByMe", store.hasPostFavorite(me.userId(), postId));
        }
        return ok(view);
    }

    /**
     * 可选登录态：认得出就返回用户，没带或认不出返回 null，**不抛错**。
     * 公开端点用它补「我是否点过赞」这类既跟当前用户有关、对游客也必须能用的字段。
     */
    private CommunityUser optionalUser(String authorization) {
        if (authorization == null || authorization.isBlank()) return null;
        try {
            return auth.requireUser(authorization);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    @GetMapping("/posts/{postId}/comments")
    Map<String, Object> publicComments(@PathVariable String postId,
                                       @RequestParam Map<String, String> query,
                                       @RequestHeader(value = "Authorization", required = false) String authorization) {
        return ok(store.publicComments(postId, query, optionalUser(authorization)));
    }

    @GetMapping("/polls")
    Map<String, Object> listPolls(@RequestParam Map<String, String> query,
                                  @RequestHeader(value = "Authorization", required = false) String authorization) {
        return ok(store.listPolls(query, optionalUser(authorization)));
    }

    /**
     * 普通用户发起投票（2026-12-09 花蝉：「普通用户和管理员都可以直接发起」）。
     * 跟 `/admin/polls` 的区别：带 postId 时必须是自己且已审核通过的帖子；不带就是独立投票。
     */
    @PostMapping("/me/polls")
    ResponseEntity<Map<String, Object>> createOwnPoll(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                      @RequestBody(required = false) Map<String, Object> body,
                                                      HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ResponseEntity.status(HttpStatus.CREATED).body(okBody(store.createOwnPoll(actor, bodyOrEmpty(body), request)));
    }

    @GetMapping("/polls/{pollId}")
    Map<String, Object> publicPoll(@PathVariable String pollId,
                                   @RequestHeader(value = "Authorization", required = false) String authorization) {
        return ok(store.publicPoll(pollId, optionalUser(authorization)));
    }

    @GetMapping("/search")
    Map<String, Object> search(@RequestParam Map<String, String> query) {
        return ok(store.search(query));
    }

    @PostMapping("/me/posts")
    ResponseEntity<Map<String, Object>> createPost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                   @RequestBody(required = false) Map<String, Object> body,
                                                   HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        MutationResult result = store.createPost(actor, bodyOrEmpty(body), request);
        int responseCode = result.created() ? HttpStatus.CREATED.value() : HttpStatus.OK.value();
        if (result.created()) {
            evidenceRecorder.recordPostWrite(request, "COMMUNITY_POST_CREATED", result.value(), responseCode);
        }
        return ResponseEntity.status(responseCode).body(okBody(result.value()));
    }

    @PatchMapping("/me/posts/{postId}")
    Map<String, Object> updatePost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                   @PathVariable String postId,
                                   @RequestBody(required = false) Map<String, Object> body,
                                   HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.updatePost(actor, postId, bodyOrEmpty(body), request));
    }

    @PostMapping("/me/posts/{postId}/submit")
    Map<String, Object> submitPost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                   @PathVariable String postId,
                                   @RequestBody(required = false) Map<String, Object> body,
                                   HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.submitPost(actor, postId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/me/posts/{postId}/withdraw")
    Map<String, Object> withdrawPost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                     @PathVariable String postId,
                                     @RequestBody(required = false) Map<String, Object> body,
                                     HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.withdrawPost(actor, postId, bodyOrEmpty(body), request));
    }

    @PostMapping("/me/posts/{postId}/comments")
    ResponseEntity<Map<String, Object>> createComment(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                      @PathVariable String postId,
                                                      @RequestBody(required = false) Map<String, Object> body,
                                                      HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        Map<String, Object> payload = store.createComment(actor, postId, bodyOrEmpty(body), request);
        evidenceRecorder.recordCommentWrite(request, "COMMUNITY_COMMENT_CREATED", payload, HttpStatus.CREATED.value());
        return ResponseEntity.status(HttpStatus.CREATED).body(okBody(payload));
    }

    @PatchMapping("/me/comments/{commentId}")
    Map<String, Object> updateComment(@RequestHeader(value = "Authorization", required = false) String authorization,
                                      @PathVariable String commentId,
                                      @RequestBody(required = false) Map<String, Object> body,
                                      HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.updateComment(actor, commentId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/me/comments/{commentId}/archive")
    Map<String, Object> archiveComment(@RequestHeader(value = "Authorization", required = false) String authorization,
                                       @PathVariable String commentId,
                                       @RequestBody(required = false) Map<String, Object> body,
                                       HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.archiveComment(actor, commentId, bodyOrEmpty(body), request));
    }

    @PostMapping("/me/posts/{postId}/like")
    Map<String, Object> likePost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                 @PathVariable String postId,
                                 @RequestBody(required = false) Map<String, Object> body,
                                 HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.setPostLike(actor, postId, true, bodyOrEmpty(body), request));
    }

    @DeleteMapping("/me/posts/{postId}/like")
    Map<String, Object> unlikePost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                   @PathVariable String postId,
                                   HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.setPostLike(actor, postId, false, Map.of(), request));
    }

    @PostMapping("/me/comments/{commentId}/like")
    Map<String, Object> likeComment(@RequestHeader(value = "Authorization", required = false) String authorization,
                                    @PathVariable String commentId,
                                    @RequestBody(required = false) Map<String, Object> body,
                                    HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.setCommentLike(actor, commentId, true, bodyOrEmpty(body), request));
    }

    @DeleteMapping("/me/comments/{commentId}/like")
    Map<String, Object> unlikeComment(@RequestHeader(value = "Authorization", required = false) String authorization,
                                      @PathVariable String commentId,
                                      HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.setCommentLike(actor, commentId, false, Map.of(), request));
    }

    @PostMapping("/me/posts/{postId}/favorite")
    Map<String, Object> favorite(@RequestHeader(value = "Authorization", required = false) String authorization,
                                 @PathVariable String postId,
                                 @RequestBody(required = false) Map<String, Object> body,
                                 HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.setFavorite(actor, postId, true, bodyOrEmpty(body), request));
    }

    @DeleteMapping("/me/posts/{postId}/favorite")
    Map<String, Object> unfavorite(@RequestHeader(value = "Authorization", required = false) String authorization,
                                   @PathVariable String postId,
                                   HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.setFavorite(actor, postId, false, Map.of(), request));
    }

    @PostMapping("/me/polls/{pollId}/votes")
    Map<String, Object> vote(@RequestHeader(value = "Authorization", required = false) String authorization,
                             @PathVariable String pollId,
                             @RequestBody(required = false) Map<String, Object> body,
                             HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.vote(actor, pollId, bodyOrEmpty(body), request));
    }

    @PostMapping("/me/posts/{postId}/reports")
    ResponseEntity<Map<String, Object>> reportPost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                   @PathVariable String postId,
                                                   @RequestBody(required = false) Map<String, Object> body,
                                                   HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        Map<String, Object> payload = store.createReport(actor, "POST", postId, bodyOrEmpty(body), request);
        evidenceRecorder.recordReportWrite(request, "COMMUNITY_REPORT_CREATED", payload, HttpStatus.CREATED.value());
        return ResponseEntity.status(HttpStatus.CREATED).body(okBody(payload));
    }

    @PostMapping("/me/comments/{commentId}/reports")
    ResponseEntity<Map<String, Object>> reportComment(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                      @PathVariable String commentId,
                                                      @RequestBody(required = false) Map<String, Object> body,
                                                      HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        Map<String, Object> payload = store.createReport(actor, "COMMENT", commentId, bodyOrEmpty(body), request);
        evidenceRecorder.recordReportWrite(request, "COMMUNITY_REPORT_CREATED", payload, HttpStatus.CREATED.value());
        return ResponseEntity.status(HttpStatus.CREATED).body(okBody(payload));
    }

    @GetMapping("/me/posts")
    Map<String, Object> myPosts(@RequestHeader(value = "Authorization", required = false) String authorization,
                                @RequestParam Map<String, String> query) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.myPosts(actor, query));
    }

    @GetMapping("/me/favorites")
    Map<String, Object> myFavorites(@RequestHeader(value = "Authorization", required = false) String authorization,
                                    @RequestParam Map<String, String> query) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.myFavorites(actor, query));
    }

    @GetMapping("/me/reports")
    Map<String, Object> myReports(@RequestHeader(value = "Authorization", required = false) String authorization,
                                  @RequestParam Map<String, String> query) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.myReports(actor, query));
    }

    @PostMapping("/me/tickets")
    ResponseEntity<Map<String, Object>> createTicket(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                     @RequestBody(required = false) Map<String, Object> body,
                                                     HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ResponseEntity.status(HttpStatus.CREATED).body(okBody(store.createTicket(actor, bodyOrEmpty(body), request)));
    }

    @GetMapping("/me/tickets")
    Map<String, Object> myTickets(@RequestHeader(value = "Authorization", required = false) String authorization,
                                  @RequestParam Map<String, String> query) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.myTickets(actor, query));
    }

    @GetMapping("/me/tickets/{ticketId}")
    Map<String, Object> myTicket(@RequestHeader(value = "Authorization", required = false) String authorization,
                                 @PathVariable String ticketId) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.myTicket(actor, ticketId));
    }

    @PatchMapping("/me/tickets/{ticketId}")
    Map<String, Object> appendTicket(@RequestHeader(value = "Authorization", required = false) String authorization,
                                     @PathVariable String ticketId,
                                     @RequestBody(required = false) Map<String, Object> body,
                                     HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.appendTicket(actor, ticketId, bodyOrEmpty(body), request));
    }

    @PostMapping("/me/tickets/{ticketId}/close")
    Map<String, Object> closeTicket(@RequestHeader(value = "Authorization", required = false) String authorization,
                                    @PathVariable String ticketId,
                                    @RequestBody(required = false) Map<String, Object> body,
                                    HttpServletRequest request) {
        CommunityUser actor = auth.requireUser(authorization);
        return ok(store.closeTicket(actor, ticketId, bodyOrEmpty(body), request));
    }

    @GetMapping("/admin/boards")
    Map<String, Object> adminBoards(@RequestHeader(value = "Authorization", required = false) String authorization,
                                    @RequestParam Map<String, String> query) {
        auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.adminBoards(query));
    }

    @PostMapping("/admin/boards")
    ResponseEntity<Map<String, Object>> createBoard(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                    @RequestBody(required = false) Map<String, Object> body,
                                                    HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        MutationResult result = store.createBoard(actor, bodyOrEmpty(body), request);
        int responseCode = result.created() ? HttpStatus.CREATED.value() : HttpStatus.OK.value();
        if (result.created()) {
            evidenceRecorder.recordBoardWrite(request, "COMMUNITY_BOARD_CREATED", result.value(), responseCode);
        }
        return ResponseEntity.status(responseCode).body(okBody(result.value()));
    }

    @PatchMapping("/admin/boards/{boardId}")
    Map<String, Object> updateBoard(@RequestHeader(value = "Authorization", required = false) String authorization,
                                    @PathVariable String boardId,
                                    @RequestBody(required = false) Map<String, Object> body,
                                    HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ok(store.updateBoard(actor, boardId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/boards/{boardId}/archive")
    Map<String, Object> archiveBoard(@RequestHeader(value = "Authorization", required = false) String authorization,
                                     @PathVariable String boardId,
                                     @RequestBody(required = false) Map<String, Object> body,
                                     HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ok(store.archiveBoard(actor, boardId, bodyOrEmpty(body), request));
    }

    @GetMapping("/admin/posts")
    Map<String, Object> adminPosts(@RequestHeader(value = "Authorization", required = false) String authorization,
                                   @RequestParam Map<String, String> query) {
        auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.adminPosts(query));
    }

    @GetMapping("/admin/posts/{postId}")
    Map<String, Object> adminPost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                  @PathVariable String postId) {
        auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.adminPost(postId));
    }

    @PatchMapping("/admin/posts/{postId}/approve")
    Map<String, Object> approvePost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                    @PathVariable String postId,
                                    @RequestBody(required = false) Map<String, Object> body,
                                    HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.reviewPost(actor, postId, "APPROVED", bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/posts/{postId}/reject")
    Map<String, Object> rejectPost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                   @PathVariable String postId,
                                   @RequestBody(required = false) Map<String, Object> body,
                                   HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.reviewPost(actor, postId, "REJECTED", bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/posts/{postId}/request-changes")
    Map<String, Object> requestPostChanges(@RequestHeader(value = "Authorization", required = false) String authorization,
                                           @PathVariable String postId,
                                           @RequestBody(required = false) Map<String, Object> body,
                                           HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.reviewPost(actor, postId, "NEEDS_CHANGES", bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/posts/{postId}/offline")
    Map<String, Object> offlinePost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                    @PathVariable String postId,
                                    @RequestBody(required = false) Map<String, Object> body,
                                    HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ok(store.offlinePost(actor, postId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/posts/{postId}/archive")
    Map<String, Object> archivePost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                    @PathVariable String postId,
                                    @RequestBody(required = false) Map<String, Object> body,
                                    HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ok(store.archivePost(actor, postId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/posts/{postId}/delete")
    Map<String, Object> deletePost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                   @PathVariable String postId,
                                   @RequestBody(required = false) Map<String, Object> body,
                                   HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ok(store.deletePost(actor, postId, bodyOrEmpty(body), request));
    }

    // 置顶会改变所有用户看到的列表首位，属于展示权重，不是审核动作：
    // 与 offline/delete 同档只放 ADMIN/OWNER，HELPER 的审核权限不外溢到这里。
    @PostMapping("/admin/posts/{postId}/pin")
    Map<String, Object> pinPost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                @PathVariable String postId,
                                @RequestBody(required = false) Map<String, Object> body,
                                HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ok(store.pinPost(actor, postId, bodyOrEmpty(body), request));
    }

    @PostMapping("/admin/posts/{postId}/unpin")
    Map<String, Object> unpinPost(@RequestHeader(value = "Authorization", required = false) String authorization,
                                  @PathVariable String postId,
                                  @RequestBody(required = false) Map<String, Object> body,
                                  HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ok(store.unpinPost(actor, postId, bodyOrEmpty(body), request));
    }

    @GetMapping("/admin/comments")
    Map<String, Object> adminComments(@RequestHeader(value = "Authorization", required = false) String authorization,
                                      @RequestParam Map<String, String> query) {
        auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.adminComments(query));
    }

    @PatchMapping("/admin/comments/{commentId}/approve")
    Map<String, Object> approveComment(@RequestHeader(value = "Authorization", required = false) String authorization,
                                       @PathVariable String commentId,
                                       @RequestBody(required = false) Map<String, Object> body,
                                       HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.reviewComment(actor, commentId, "APPROVED", bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/comments/{commentId}/reject")
    Map<String, Object> rejectComment(@RequestHeader(value = "Authorization", required = false) String authorization,
                                      @PathVariable String commentId,
                                      @RequestBody(required = false) Map<String, Object> body,
                                      HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.reviewComment(actor, commentId, "REJECTED", bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/comments/{commentId}/offline")
    Map<String, Object> offlineComment(@RequestHeader(value = "Authorization", required = false) String authorization,
                                       @PathVariable String commentId,
                                       @RequestBody(required = false) Map<String, Object> body,
                                       HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ok(store.offlineComment(actor, commentId, bodyOrEmpty(body), request));
    }

    @GetMapping("/admin/reports")
    Map<String, Object> adminReports(@RequestHeader(value = "Authorization", required = false) String authorization,
                                     @RequestParam Map<String, String> query) {
        auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.adminReports(query));
    }

    @GetMapping("/admin/reports/{reportId}")
    Map<String, Object> adminReport(@RequestHeader(value = "Authorization", required = false) String authorization,
                                    @PathVariable String reportId) {
        auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.adminReport(reportId));
    }

    @PatchMapping("/admin/reports/{reportId}/assign")
    Map<String, Object> assignReport(@RequestHeader(value = "Authorization", required = false) String authorization,
                                     @PathVariable String reportId,
                                     @RequestBody(required = false) Map<String, Object> body,
                                     HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.assignReport(actor, reportId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/reports/{reportId}/resolve")
    Map<String, Object> resolveReport(@RequestHeader(value = "Authorization", required = false) String authorization,
                                      @PathVariable String reportId,
                                      @RequestBody(required = false) Map<String, Object> body,
                                      HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.finishReport(actor, reportId, "RESOLVED", bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/reports/{reportId}/dismiss")
    Map<String, Object> dismissReport(@RequestHeader(value = "Authorization", required = false) String authorization,
                                      @PathVariable String reportId,
                                      @RequestBody(required = false) Map<String, Object> body,
                                      HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.finishReport(actor, reportId, "DISMISSED", bodyOrEmpty(body), request));
    }

    @GetMapping("/admin/tickets")
    Map<String, Object> adminTickets(@RequestHeader(value = "Authorization", required = false) String authorization,
                                     @RequestParam Map<String, String> query) {
        auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.adminTickets(query));
    }

    @GetMapping("/admin/tickets/{ticketId}")
    Map<String, Object> adminTicket(@RequestHeader(value = "Authorization", required = false) String authorization,
                                    @PathVariable String ticketId) {
        auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.adminTicket(ticketId));
    }

    @PatchMapping("/admin/tickets/{ticketId}/assign")
    Map<String, Object> assignTicket(@RequestHeader(value = "Authorization", required = false) String authorization,
                                     @PathVariable String ticketId,
                                     @RequestBody(required = false) Map<String, Object> body,
                                     HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.assignTicket(actor, ticketId, bodyOrEmpty(body), request));
    }

    @PostMapping("/admin/tickets/{ticketId}/messages")
    ResponseEntity<Map<String, Object>> replyTicket(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                    @PathVariable String ticketId,
                                                    @RequestBody(required = false) Map<String, Object> body,
                                                    HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ResponseEntity.status(HttpStatus.CREATED).body(okBody(store.replyTicket(actor, ticketId, bodyOrEmpty(body), request)));
    }

    @PatchMapping("/admin/tickets/{ticketId}/status")
    Map<String, Object> ticketStatus(@RequestHeader(value = "Authorization", required = false) String authorization,
                                     @PathVariable String ticketId,
                                     @RequestBody(required = false) Map<String, Object> body,
                                     HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.ticketStatus(actor, ticketId, bodyOrEmpty(body), request));
    }

    @PostMapping("/admin/penalties")
    ResponseEntity<Map<String, Object>> createPenalty(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                      @RequestBody(required = false) Map<String, Object> body,
                                                      HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ResponseEntity.status(HttpStatus.CREATED).body(okBody(store.createPenalty(actor, bodyOrEmpty(body), request)));
    }

    @PatchMapping("/admin/penalties/{penaltyId}")
    Map<String, Object> updatePenalty(@RequestHeader(value = "Authorization", required = false) String authorization,
                                      @PathVariable String penaltyId,
                                      @RequestBody(required = false) Map<String, Object> body,
                                      HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ok(store.updatePenalty(actor, penaltyId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/penalties/{penaltyId}/revoke")
    Map<String, Object> revokePenalty(@RequestHeader(value = "Authorization", required = false) String authorization,
                                      @PathVariable String penaltyId,
                                      @RequestBody(required = false) Map<String, Object> body,
                                      HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ok(store.revokePenalty(actor, penaltyId, bodyOrEmpty(body), request));
    }

    @PostMapping("/admin/polls")
    ResponseEntity<Map<String, Object>> createPoll(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                   @RequestBody(required = false) Map<String, Object> body,
                                                   HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ResponseEntity.status(HttpStatus.CREATED).body(okBody(store.createPoll(actor, bodyOrEmpty(body), request)));
    }

    @PatchMapping("/admin/polls/{pollId}")
    Map<String, Object> updatePoll(@RequestHeader(value = "Authorization", required = false) String authorization,
                                   @PathVariable String pollId,
                                   @RequestBody(required = false) Map<String, Object> body,
                                   HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ok(store.updatePoll(actor, pollId, bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/polls/{pollId}/open")
    Map<String, Object> openPoll(@RequestHeader(value = "Authorization", required = false) String authorization,
                                 @PathVariable String pollId,
                                 @RequestBody(required = false) Map<String, Object> body,
                                 HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ok(store.pollStatus(actor, pollId, "OPEN", bodyOrEmpty(body), request));
    }

    @PatchMapping("/admin/polls/{pollId}/close")
    Map<String, Object> closePoll(@RequestHeader(value = "Authorization", required = false) String authorization,
                                  @PathVariable String pollId,
                                  @RequestBody(required = false) Map<String, Object> body,
                                  HttpServletRequest request) {
        CommunityUser actor = auth.requireAny(authorization, "ADMIN", "OWNER");
        return ok(store.pollStatus(actor, pollId, "CLOSED", bodyOrEmpty(body), request));
    }

    @GetMapping("/admin/audit-logs")
    Map<String, Object> auditLogs(@RequestHeader(value = "Authorization", required = false) String authorization,
                                  @RequestParam Map<String, String> query) {
        auth.requireAny(authorization, "ADMIN", "OWNER");
        return ok(store.auditLogs(query));
    }

    /**
     * 审核轨迹：管理台「处理记录」的数据源。
     *
     * <p>和上面的 /admin/audit-logs 不是一回事 —— 那个读的是内存 audits，
     * 后端一重启就空；这里读 app_audit_logs，是跨重启还在的账。
     * 也正因为要跨重启，权限放到 HELPER：审核员得能看到自己上周处理了什么。
     */
    @GetMapping("/admin/moderation-history")
    Map<String, Object> moderationHistory(@RequestHeader(value = "Authorization", required = false) String authorization,
                                          @RequestParam Map<String, String> query) {
        auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.moderationHistory(query));
    }

    @GetMapping("/admin/ops/summary")
    Map<String, Object> opsSummary(@RequestHeader(value = "Authorization", required = false) String authorization) {
        CommunityUser actor = auth.requireAny(authorization, "HELPER", "ADMIN", "OWNER");
        return ok(store.opsSummary(actor));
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

    /** 处置人填的文案优先，没填才退回英文动作名 —— 审计里写「review post」等于没写。 */
    static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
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

class CommunityStore {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(CommunityStore.class);

    /** 处置人填的文案优先，没填才退回英文动作名 —— 审计里写「review post」等于没写。 */
    private static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
    /** 仅 {@link #seedBoard()} 的默认板块用它；运行时字段一律走 nowIso()。
     *  以前 68 处全引用这个常量，社区里所有时间（发帖/评论/点赞/审核/最后活跃）
     *  都停在 2026-05-24T12:00:00Z，按时间排序实际退化成了插入顺序。 */
    private static final String NOW = "2026-05-24T12:00:00Z";
    /** 运行时的真实时间戳（UTC 带 Z）。 */
    private static String nowIso() { return java.time.Instant.now().toString(); }
    /** 回读 jsonb 列用；只做反序列化，不带任何配置。 */
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();
    private static final Set<String> BOARD_STATUSES = Set.of("DRAFT", "ACTIVE", "LOCKED", "ARCHIVED");
    private static final Set<String> VISIBILITIES = Set.of("PUBLIC", "MEMBER_ONLY", "STAFF_ONLY");
    private static final Set<String> POST_TYPES = Set.of("DISCUSSION", "QUESTION", "GUIDE", "SHOWCASE", "SUGGESTION", "ANNOUNCEMENT_DISCUSSION", "RESOURCE_DISCUSSION");
    private static final Set<String> POST_STATUSES = Set.of("DRAFT", "PENDING_REVIEW", "APPROVED", "NEEDS_CHANGES", "REJECTED", "LOCKED", "OFFLINE", "ARCHIVED", "DELETED");
    private static final Set<String> COMMENT_STATUSES = Set.of("PENDING_REVIEW", "APPROVED", "NEEDS_CHANGES", "REJECTED", "OFFLINE", "ARCHIVED", "DELETED");
    private static final Set<String> REPORT_STATUSES = Set.of("OPEN", "UNDER_REVIEW", "RESOLVED", "DISMISSED", "ESCALATED", "ARCHIVED");
    private static final Set<String> TICKET_STATUSES = Set.of("OPEN", "WAITING_STAFF", "WAITING_USER", "RESOLVED", "CLOSED", "ARCHIVED");
    private static final Set<String> TICKET_TYPES = Set.of("BAN_APPEAL", "WHITELIST_ISSUE", "ACCOUNT_ISSUE", "RESOURCE_ISSUE", "BUG_REPORT", "CONTENT_DISPUTE", "OTHER");
    private static final Set<String> PENALTY_TYPES = Set.of("WARNING", "MUTE", "BAN", "WHITELIST_REVIEW_REQUIRED", "POST_RESTRICTED", "SUBMISSION_RESTRICTED");
    private static final Set<String> PENALTY_STATUSES = Set.of("ACTIVE", "EXPIRED", "REVOKED", "ARCHIVED");
    private static final Set<String> POLL_STATUSES = Set.of("DRAFT", "OPEN", "CLOSED", "ARCHIVED");
    private final Map<String, BoardRecord> boards = new ConcurrentHashMap<>();
    private final Map<String, PostRecord> posts = new ConcurrentHashMap<>();
    private final Map<String, CommentRecord> comments = new ConcurrentHashMap<>();
    private final Map<String, PollRecord> polls = new ConcurrentHashMap<>();
    private final Map<String, ReportRecord> reports = new ConcurrentHashMap<>();
    private final Map<String, TicketRecord> tickets = new ConcurrentHashMap<>();
    private final Map<String, PenaltyRecord> penalties = new ConcurrentHashMap<>();
    private final Map<String, IdempotencyRecord> idempotency = new ConcurrentHashMap<>();
    private final Set<String> postLikes = ConcurrentHashMap.newKeySet();
    private final Set<String> commentLikes = ConcurrentHashMap.newKeySet();
    private final Set<String> favorites = ConcurrentHashMap.newKeySet();
    // 2026-12-09：从 Set<String> 改成 Map<userId:pollId, optionIds>。
    // 原来只记「投过没」，用户刷新后就不知道自己选了哪几项（跟点赞 likedByMe 那个坑一样），
    // 也不能在界面上把已选项标出来。库里 community_poll_votes.option_ids 本来就存着，
    // 只是回读时被丢掉了 —— 换成 Map 就能原样接回来，不用写回填脚本。
    private final Map<String, List<String>> pollVotes = new ConcurrentHashMap<>();
    private final Set<String> postViewFingerprints = ConcurrentHashMap.newKeySet();
    /**
     * 发帖限频：userId → 上次真正提交成功的时间戳（毫秒）。
     *
     * <p>2026-12-09 花蝉：「发帖加10s限制频率吧」。放 submit 不放 create：草稿是作者
     * 私下的半成品，写十遍草稿也只是自己看着；真正「发出去」的是 submit，那才是
     * 需要节流的动作。放 submit 也意味着改完「需修改」重投同样受限制 —— 那确实
     * 是又一次对外发布。
     *
     * <p><b>只在成功时记录</b>：命中违规被 400 拒掉的提交不该占用用户额度，否则
     * 用户改完一个错字还得干等 10 秒。
     */
    private final Map<String, Long> lastSubmitAt = new ConcurrentHashMap<>();
    /** 两次提交的最小间隔（毫秒）；<=0 关闭限频，测试里设 0。 */
    private volatile long postIntervalMillis = 10_000L;
    /**
     * 已发布帖子的可编辑窗口（毫秒），默认 24 小时。
     *
     * <p>2026-12-09 花蝉：「已发帖子在一天内允许修改」。
     *
     * <p>窗口从 {@code submittedAt} 算，<b>不从 updatedAt 算</b> —— 否则改一次就续期一次，
     * 一篇帖子可以永远改下去，「一天内」就变成了「永远」。submittedAt 只在 submit 写，
     * 编辑不碰它，窗口因此是固定的。
     */
    private volatile long postEditWindowMillis = 24L * 60 * 60 * 1000;
    private final List<Map<String, Object>> audits = java.util.Collections.synchronizedList(new ArrayList<>());
    private final CommunityTestControls testControls;
    private final CommunityPersistence persistence;
    /** 站内通知投递口。**可为 null**：单元测试不装配 Spring 时不接通知，业务照旧。 */
    private NotificationDelivery notificationDelivery;
    /** 按角色取收件人（举报提醒发给有审核权限的人）。同样可为 null。 */
    private AuthRecipientDirectory recipientDirectory;
    private int idSeq = 1000;
    /** 附件存储。**可为 null**：只跑社区切片测试时不装配，上传接口会明确报错而不是 NPE。 */
    private CommunityMediaStorage mediaStorage;
    /** 账号 → 真实成员编号与档案状态。**可为 null**：社区切片测试未装配 profile。 */
    private cn.beiming.core.MemberStatusLookup memberStatusLookup;
    /** 账号 → 真实 Minecraft 绑定。**可为 null**：社区切片测试未装配 auth。 */
    private cn.beiming.core.AuthUserSnapshotLookup userSnapshotLookup;

    CommunityStore(CommunityTestControls testControls, CommunityPersistence persistence) {
        this.testControls = testControls;
        this.persistence = persistence;
        seedBoard();
    }

    /**
     * 由 {@code @Bean} 在 Spring 装配后调一次。
     *
     * <p>用 setter 而不是构造参数：{@code new CommunityStore(...)} 在几十个测试里被直接调用，
     * 改构造签名要同步改一遍，且测试本来就不需要通知。
     */
    void wireMediaStorage(CommunityMediaStorage mediaStorage) {
        this.mediaStorage = mediaStorage;
    }

    void wireNotifications(NotificationDelivery delivery, AuthRecipientDirectory directory) {
        this.notificationDelivery = delivery;
        this.recipientDirectory = directory;
    }

    void wireIdentityLookups(cn.beiming.core.MemberStatusLookup memberStatusLookup,
                             cn.beiming.core.AuthUserSnapshotLookup userSnapshotLookup) {
        this.memberStatusLookup = memberStatusLookup;
        this.userSnapshotLookup = userSnapshotLookup;
    }

    private void seedBoard() {
        BoardRecord board = new BoardRecord();
        board.boardId = "board-general";
        board.slug = "general";
        board.name = "综合讨论";
        board.description = "默认公开社区板块";
        board.visibility = "PUBLIC";
        board.status = "ACTIVE";
        board.allowedPostTypes = new ArrayList<>(List.of("DISCUSSION", "QUESTION", "SUGGESTION", "RESOURCE_DISCUSSION"));
        board.tags = new ArrayList<>(List.of("general"));
        board.sortOrder = 1;
        board.createdAt = NOW;
        board.updatedAt = NOW;
        boards.put(board.boardId, board);
    }

    /**
     * 话题榜。之前是 `.limit(50)` 写死、不认任何参数，前端只能拿 50 条自己筛。
     * 现在真分页：`total` 是全站去重后的标签总数，不再等于 items.size()。
     */
    Map<String, Object> publicTopics(Map<String, String> query) {
        int page = page(query);
        int pageSize = pageSize(query);
        String sortKey = sort(query, Set.of("postCount_desc", "postCount_asc", "tag_asc", "tag_desc"), "postCount_desc");
        String keyword = lower(query.get("keyword"));
        Map<String, Integer> counts = new java.util.HashMap<>();
        for (PostRecord p : posts.values()) {
            // 草稿和待审不进话题榜：还没公开的内容不该给话题带流量
            if ("DELETED".equals(p.status) || "DRAFT".equals(p.status) || "PENDING_REVIEW".equals(p.status)) continue;
            for (String t : p.tags) {
                String norm = normalizeTopic(t);
                if (!norm.isEmpty()) counts.merge(norm, 1, Integer::sum);
            }
        }
        java.util.Comparator<Map.Entry<String, Integer>> order = switch (sortKey) {
            case "postCount_asc" -> java.util.Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue)
                    .thenComparing(Map.Entry::getKey);
            case "tag_asc" -> java.util.Comparator.comparing(Map.Entry::getKey);
            case "tag_desc" -> java.util.Comparator.<Map.Entry<String, Integer>, String>comparing(Map.Entry::getKey).reversed();
            default -> java.util.Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed()
                    .thenComparing(Map.Entry::getKey);
        };
        List<Map<String, Object>> rows = counts.entrySet().stream()
                .filter(e -> keyword == null || e.getKey().contains(keyword))
                .sorted(order)
                .map(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("tag", e.getKey());
                    m.put("postCount", e.getValue());
                    return m;
                })
                .toList();
        return pageRows(rows, page, pageSize);
    }

    Map<String, Object> publicBoards(Map<String, String> query) {
        int page = page(query);
        int pageSize = pageSize(query);
        String sortKey = sort(query, Set.of("sortOrder_asc", "lastPostAt_desc", "postCount_desc", "createdAt_desc"), "sortOrder_asc");
        String visibility = enumQuery(query, "visibility", VISIBILITIES);
        String keyword = lower(query.get("keyword"));
        // 2026-12-08：原来只校验了 sort 白名单，排序却写死 sortOrder —— 前端传了也不会变序。
        // `postCount` 不在 BoardRecord 上（是 boardView 每次现算的已发布帖数），
        // 所以按帖数排要先单独数一遍，不能拿字段比。
        Map<String, Integer> approvedCounts = null;
        if ("postCount_desc".equals(sortKey)) {
            approvedCounts = new java.util.HashMap<>();
            for (PostRecord post : posts.values()) {
                if (!"APPROVED".equals(post.status)) continue;
                approvedCounts.merge(post.boardId, 1, Integer::sum);
            }
        }
        final Map<String, Integer> counts = approvedCounts;
        // 时间字段用「空串」当缺失值并反序：nulls 若排最前，没活跃的板块会顶到第一页。
        java.util.Comparator<BoardRecord> order = switch (sortKey) {
            case "lastPostAt_desc" -> java.util.Comparator
                    .comparing((BoardRecord b) -> Objects.toString(b.lastPostAt, ""), java.util.Comparator.reverseOrder());
            case "postCount_desc" -> java.util.Comparator
                    .comparingInt((BoardRecord b) -> counts.getOrDefault(b.boardId, 0))
                    .reversed()
                    .thenComparingInt(b -> b.sortOrder);
            case "createdAt_desc" -> java.util.Comparator
                    .comparing((BoardRecord b) -> Objects.toString(b.createdAt, ""), java.util.Comparator.reverseOrder());
            default -> java.util.Comparator.comparingInt((BoardRecord b) -> b.sortOrder);
        };
        List<Map<String, Object>> rows = boards.values().stream()
                .filter(board -> "ACTIVE".equals(board.status))
                .filter(board -> visibility == null || visibility.equals(board.visibility))
                .filter(board -> "PUBLIC".equals(board.visibility))
                .filter(board -> keyword == null || board.name.toLowerCase().contains(keyword) || board.slug.toLowerCase().contains(keyword))
                .sorted(order)
                .map(this::boardView)
                .toList();
        return pageRows(rows, page, pageSize);
    }

    /**
     * 站内搜索：导出全部「已通过审核」的帖子，供 Lucene 建索引。
     *
     * <p>只收 APPROVED 且未下线未删除的：待审、驳回、下线的帖子搜到点进去是 404/403，
     * 比搜不到更糟。话题标签原样导出 —— 搜「公告」要能出所有带 #公告 的帖子。
     */
    List<Map<String, Object>> indexDocs() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (PostRecord post : posts.values()) {
            if (!"APPROVED".equals(post.status)) continue;
            if (post.deletedAt != null || post.offlineAt != null) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", post.postId);
            row.put("title", post.title);
            row.put("summary", post.summary);
            row.put("body", post.body);
            row.put("boardId", post.boardId);
            row.put("tags", post.tags == null ? List.of() : new ArrayList<>(post.tags));
            String boardName = null;
            if (post.boardId != null && boards.containsKey(post.boardId)) {
                BoardRecord board = boards.get(post.boardId);
                if (board != null && board.name != null) boardName = board.name;
            }
            row.put("boardName", boardName);
            rows.add(row);
        }
        return rows;
    }

    Map<String, Object> publicBoard(String boardId) {
        BoardRecord board = requirePublicBoard(boardId);
        Map<String, Object> view = boardView(board);
        // 板块卡片的「最新一帖」保持按时间取，不能让一条被置顶的旧帖冒充最新。
        view.put("recentPosts", publicPostRows(Map.of("boardId", boardId), 1, 5, false));
        return view;
    }

    Map<String, Object> publicPosts(Map<String, String> query) {
        int page = page(query);
        int pageSize = pageSize(query);
        sort(query, Set.of("lastCommentAt_desc", "createdAt_desc", "likeCount_desc", "viewCount_desc"), "createdAt_desc");
        return pageRows(publicPostRows(query, page, pageSize, true), page, pageSize);
    }

    /**
     * 公开详情。2026-12-09 起：作者本人也能打开自己那条 PENDING_REVIEW 的帖子，
     * 响应里带 {@code pendingReview: true} 和 {@code status}，前端据此显示「审核中 · 仅自己可见」。
     * 别人（含游客）读待审帖仍是 404 —— 否则等于没审。
     */
    Map<String, Object> publicPost(String postId, CommunityUser viewer, HttpServletRequest request) {
        PostRecord post = requirePost(postId);
        String viewerId = viewer == null ? null : viewer.userId();
        boolean isAuthor = viewerId != null
                && post.author != null
                && viewerId.equals(String.valueOf(post.author.get("userId")));
        // 作者本人能读回自己的「还没公开」的帖子：待审、草稿、待修改、被退回。
        // 2026-12-09 放开编辑权之后必须有这条 —— 编辑入口要先能取到正文去预填，
        // 否则「我的帖子」列表里点了编辑，发帖页是空的。开放状态本来就不用靠它。
        boolean authorOwnDraft = isAuthor && Set.of("PENDING_REVIEW", "DRAFT", "NEEDS_CHANGES", "REJECTED").contains(post.status);
        if (!"APPROVED".equals(post.status) && !authorOwnDraft) {
            throw new CommunityException(404, 49001, "post not found");
        }
        // 作者读自己的未公开稿不记浏览：自己刷自己的草稿不该攒阅读数。
        if (!authorOwnDraft) {
            // 2026-12-03：原来是「同一指纹一辈子只算一次」，浏览量永远停在 1，
            // 看板上「0 阅读 1 阅读」毫无变化。改成按 30 分钟时间桶去重：
            // 同一个人隔一会儿再来算新的一次，刷屏也不会灌水。
            String viewBucket = String.valueOf(java.time.Instant.now().getEpochSecond() / 1800L);
            if (postViewFingerprints.add(postId + ":" + accessFingerprint(request) + "#" + viewBucket)) post.viewCount++;
        }
        Map<String, Object> view = postView(post, false);
        if (authorOwnDraft) view.put("pendingReview", true);
        return view;
    }

    /** 当前用户是否点过这条帖子的赞。键格式与 setPostLike 一致：userId + ":POST:" + postId。 */
    boolean hasPostLike(String userId, String postId) {
        return postLikes.contains(userId + ":POST:" + postId);
    }

    /** 当前用户是否收藏了这条帖子。键格式与 setPostFavorite 一致。 */
    boolean hasPostFavorite(String userId, String postId) {
        return favorites.contains(userId + ":POST:" + postId);
    }

    Map<String, Object> publicComments(String postId, Map<String, String> query, CommunityUser viewer) {
        PostRecord post = requirePost(postId);
        if (!"APPROVED".equals(post.status)) throw new CommunityException(404, 49001, "post not found");
        int page = page(query);
        int pageSize = pageSize(query);
        sort(query, Set.of("createdAt_asc", "createdAt_desc", "likeCount_desc"), "createdAt_asc");
        String parent = query.get("parentCommentId");
        String viewerId = viewer == null ? null : viewer.userId();
        List<Map<String, Object>> rows = comments.values().stream()
                .filter(comment -> postId.equals(comment.postId))
                .filter(comment -> "APPROVED".equals(comment.status) || visiblePending(comment, viewerId))
                .filter(comment -> parent == null || Objects.equals(parent, comment.parentCommentId))
                .sorted(Comparator.comparing(comment -> comment.createdAt))
                .map(comment -> {
                    Map<String, Object> view = commentView(comment, false);
                    // 让作者知道「已经发出去了，只是在等机器/人工确认」，而不是以为丢了。
                    if ("PENDING_REVIEW".equals(comment.status)) view.put("pendingReview", true);
                    return view;
                })
                .toList();
        return pageRows(rows, page, pageSize);
    }

    /** 待审评论只对作者本人可见；其他人看到的是「不存在」。 */
    private boolean visiblePending(CommentRecord comment, String viewerId) {
        return "PENDING_REVIEW".equals(comment.status)
                && viewerId != null
                && comment.author != null
                && viewerId.equals(String.valueOf(comment.author.get("userId")));
    }

    Map<String, Object> publicPoll(String pollId, CommunityUser viewer) {
        PollRecord poll = requirePoll(pollId);
        if (!Set.of("OPEN", "CLOSED").contains(poll.status)) throw new CommunityException(404, 49003, "poll not found");
        return pollView(poll, viewer);
    }

    Map<String, Object> search(Map<String, String> query) {
        String keyword = query.get("keyword");
        if (keyword == null || keyword.isBlank() || keyword.length() > 80) throw new CommunityException(400, 40001, "invalid keyword");
        enumQuery(query, "scope", Set.of("ALL", "POST", "COMMENT", "BOARD"));
        return publicPosts(Map.of("keyword", keyword));
    }

    Map<String, Object> adminBoards(Map<String, String> query) {
        int page = page(query);
        int pageSize = pageSize(query);
        sort(query, Set.of("sortOrder_asc", "lastPostAt_desc", "postCount_desc", "createdAt_desc"), "sortOrder_asc");
        String status = enumQuery(query, "status", BOARD_STATUSES);
        List<Map<String, Object>> rows = boards.values().stream()
                .filter(board -> status == null || status.equals(board.status))
                .sorted(Comparator.comparingInt(board -> board.sortOrder))
                .map(this::boardView)
                .toList();
        return pageRows(rows, page, pageSize);
    }

    synchronized MutationResult createBoard(CommunityUser actor, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        IdempotencyRecord existing = replay(actor.userId(), "createBoard", body);
        if (existing != null) return new MutationResult(false, existing.value());
        failBeforeWrite(request);
        BoardRecord board = new BoardRecord();
        board.boardId = "board-" + (++idSeq);
        board.slug = validateSlug(body);
        if (boards.values().stream().anyMatch(item -> item.slug.equals(board.slug))) throw new CommunityException(409, 49010, "board slug exists");
        board.name = validateRequiredString(body, "name", 2, 40);
        board.description = validateRequiredString(body, "description", 1, 300);
        board.visibility = enumBody(body, "visibility", VISIBILITIES, "PUBLIC");
        board.status = enumBody(body, "status", BOARD_STATUSES, "ACTIVE");
        board.allowedPostTypes = stringList(body, "allowedPostTypes", POST_TYPES, 1, 10);
        board.tags = looseStringList(body, "tags", 0, 12, 24);
        board.sortOrder = intBody(body, "sortOrder", 0);
        board.createdAt = nowIso();
        board.updatedAt = nowIso();
        boards.put(board.boardId, board);
        audit(actor, "COMMUNITY_BOARD", board.boardId, "COMMUNITY_BOARD_CREATED", "MEDIUM", null, board.status, "create board");
        Map<String, Object> value = boardView(board);
        remember(actor.userId(), "createBoard", body, value);
        persist(request, actor, "community.board.create", "COMMUNITY_BOARD_CREATED", "COMMUNITY_BOARD", board.boardId, "MEDIUM", null, board.status, "create board", withSnapshotType("BOARD", value), body, value, 201);
        return new MutationResult(true, value);
    }

    synchronized Map<String, Object> updateBoard(CommunityUser actor, String boardId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        failBeforeWrite(request);
        BoardRecord board = requireBoard(boardId);
        if ("ARCHIVED".equals(board.status)) throw new CommunityException(409, 49010, "board archived");
        if (body.containsKey("name")) board.name = validateRequiredString(body, "name", 2, 40);
        if (body.containsKey("description")) board.description = validateRequiredString(body, "description", 1, 300);
        if (body.containsKey("visibility")) board.visibility = enumBody(body, "visibility", VISIBILITIES, board.visibility);
        if (body.containsKey("status")) board.status = enumBody(body, "status", BOARD_STATUSES, board.status);
        if (body.containsKey("allowedPostTypes")) board.allowedPostTypes = stringList(body, "allowedPostTypes", POST_TYPES, 1, 10);
        if (body.containsKey("tags")) board.tags = looseStringList(body, "tags", 0, 12, 24);
        if (body.containsKey("sortOrder")) board.sortOrder = intBody(body, "sortOrder", board.sortOrder);
        board.updatedAt = nowIso();
        audit(actor, "COMMUNITY_BOARD", board.boardId, "COMMUNITY_BOARD_UPDATED", "MEDIUM", null, board.status, "update board");
        Map<String, Object> value = boardView(board);
        persist(request, actor, "community.board.update", "COMMUNITY_BOARD_UPDATED", "COMMUNITY_BOARD", board.boardId, "MEDIUM", null, board.status, "update board", withSnapshotType("BOARD", value), body, value, 200);
        return value;
    }

    synchronized Map<String, Object> archiveBoard(CommunityUser actor, String boardId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        failBeforeWrite(request);
        BoardRecord board = requireBoard(boardId);
        board.status = "ARCHIVED";
        board.archivedAt = nowIso();
        board.updatedAt = nowIso();
        audit(actor, "COMMUNITY_BOARD", board.boardId, "COMMUNITY_BOARD_ARCHIVED", "MEDIUM", null, board.status, "archive board");
        Map<String, Object> value = boardView(board);
        persist(request, actor, "community.board.archive", "COMMUNITY_BOARD_ARCHIVED", "COMMUNITY_BOARD", board.boardId, "MEDIUM", null, board.status, "archive board", withSnapshotType("BOARD", value), body, value, 200);
        return value;
    }

    /** 新话题要「连续三天每天至少发一帖」才允许开；已经在用的话题不受限。 */
    private static final int TOPIC_STREAK_DAYS = 3;
    /** 不受话题活跃度门槛、可自由开设新话题的角色。 */
    private static final Set<String> STAFF_ROLES = Set.of("HELPER", "ADMIN", "OWNER");
    private static final java.time.ZoneId TOPIC_ZONE = java.time.ZoneId.of("Asia/Shanghai");

    private static String normalizeTopic(String tag) {
        if (tag == null) return "";
        String s = tag.trim();
        while (s.startsWith("#")) s = s.substring(1).trim();
        return s.toLowerCase(java.util.Locale.ROOT);
    }

    private Set<String> knownTopicTags() {
        Set<String> set = new java.util.HashSet<>();
        for (PostRecord p : posts.values()) {
            if ("DELETED".equals(p.status)) continue;
            for (String t : p.tags) {
                String norm = normalizeTopic(t);
                if (!norm.isEmpty()) set.add(norm);
            }
        }
        return set;
    }

    /** 从今天往前数，连续有发帖的自然日天数；当前这一条算今天。 */
    private int topicStreakDays(String userId) {
        Set<java.time.LocalDate> days = new java.util.HashSet<>();
        for (PostRecord p : posts.values()) {
            if ("DELETED".equals(p.status)) continue;
            if (!userId.equals(p.authorUserId())) continue;
            try {
                days.add(Instant.parse(p.createdAt).atZone(TOPIC_ZONE).toLocalDate());
            } catch (RuntimeException ignored) {
                // 时间戳解析失败的脏数据不参与活跃度统计
            }
        }
        java.time.LocalDate today = java.time.LocalDate.now(TOPIC_ZONE);
        days.add(today);
        int streak = 0;
        java.time.LocalDate cursor = today;
        while (days.contains(cursor)) {
            streak++;
            cursor = cursor.minusDays(1);
        }
        return streak;
    }

    /**
     * 谁能直接开设新话题。
     *
     * <p>活跃度门槛是给普通用户设的防刷：一个人连发三天才证明他真的在参与，而不是随手甩个标签
     * 占坑。但 HELPER/ADMIN/OWNER 本来就有建板块、管标签的权限，再用三天门槛拦他们没有意义 ——
     * 他们开的标签是社区运营动作，不是刷出来的。
     */
    private boolean canOpenTopicFreely(CommunityUser actor) {
        return actor != null && actor.roles() != null && isStaff(actor);
    }

    /**
     * 新话题要「连续三天每天至少发一帖」才允许开。
     * 门槛不够时不拦发帖（发帖是主操作），只把新标签剔除，交给上层回传给用户。
     *
     * <p>HELPER/ADMIN/OWNER 不受此限：见 {@link #canOpenTopicFreely}。
     */
    private List<String> filterTopicsByStreak(CommunityUser actor, List<String> tags, List<String> skippedOut) {
        if (tags == null || tags.isEmpty()) return tags;
        if (canOpenTopicFreely(actor)) return tags;
        Set<String> known = knownTopicTags();
        boolean hasFresh = false;
        for (String tag : tags) {
            String norm = normalizeTopic(tag);
            if (!norm.isEmpty() && !known.contains(norm)) {
                hasFresh = true;
                break;
            }
        }
        if (!hasFresh) return tags;
        if (topicStreakDays(actor.userId()) >= TOPIC_STREAK_DAYS) return tags;
        // 门槛不够：只留已有话题。返回值直接赋给 post.tags，不原地改传进来的列表
        // （looseStringList 可能给出不可变实现），否则会出现「保留了又报跳过」的自相矛盾。
        List<String> kept = new ArrayList<>();
        for (String tag : tags) {
            String norm = normalizeTopic(tag);
            if (norm.isEmpty() || known.contains(norm)) kept.add(tag);
            else skippedOut.add(tag);
        }
        return kept;
    }

    synchronized MutationResult createPost(CommunityUser actor, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        IdempotencyRecord existing = replay(actor.userId(), "createPost", body);
        if (existing != null) return new MutationResult(false, existing.value());
        ensureCanWritePost(actor);
        failProfile(request);
        failLinked(body, request);
        BoardRecord board = requireBoard(stringRequired(body, "boardId"));
        if (!"ACTIVE".equals(board.status)) throw new CommunityException(409, 49010, "board not writable");
        String type = enumBody(body, "type", POST_TYPES, "DISCUSSION");
        if (!board.allowedPostTypes.contains(type)) throw new CommunityException(409, 49010, "post type denied");
        PostRecord post = new PostRecord();
        post.postId = "post-" + (++idSeq);
        post.boardId = board.boardId;
        post.type = type;
        post.title = validateRequiredString(body, "title", 2, 80);
        post.summary = optionalString(body, "summary", 200);
        post.body = validateRequiredString(body, "body", 1, 20000);
        post.tags = looseStringList(body, "tags", 0, 8, 24);
        // 2026-12-09：明确违规在建草稿时就拒绝，不入库。跟评论同一口径 ——
        // 违规内容躺在库里（哪怕只是作者自己的草稿）迟早会被后台误放，或者跟着
        // 提交动作流出去。可疑与正常不在这里拦，交给 submitPost 判。
        if (CommentModeration.check(post.title + "\n" + post.body).blocked()) {
            throw new CommunityException(400, 49024, "帖子包含违规内容，请修改后再发");
        }
        List<String> skippedTopics = new ArrayList<>();
        post.tags = filterTopicsByStreak(actor, post.tags, skippedTopics);
        post.status = "DRAFT";
        post.author = author(actor, false);
        post.linkedContentSnapshot = linkedContent(body);
        post.linkedResourceSnapshot = linkedResource(body);
        post.createdAt = nowIso();
        post.updatedAt = nowIso();
        posts.put(post.postId, post);
        audit(actor, "COMMUNITY_POST", post.postId, "COMMUNITY_POST_CREATED", "LOW", null, post.status, "create post");
        Map<String, Object> value = postView(post, true);
        if (!skippedTopics.isEmpty()) value.put("skippedTopics", new ArrayList<>(skippedTopics));
        remember(actor.userId(), "createPost", body, value);
        persist(request, actor, "community.post.create", "COMMUNITY_POST_CREATED", "COMMUNITY_POST", post.postId, "LOW", null, post.status, "create post", withSnapshotType("POST", value), body, value, 201);
        return new MutationResult(true, value);
    }

    synchronized Map<String, Object> updatePost(CommunityUser actor, String postId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        PostRecord post = requirePost(postId);
        requireOwner(actor, post.authorUserId(), 49001);
        // 2026-12-09 花蝉：「已发帖子在一天内允许修改」。
        // 草稿、「需修改」、「待审」照旧随时可改 —— 待审的帖子还没生效，作者发觉
        // 写错字或者被判定可疑后想改回来，这时候不让改等于逼他去找管理员。
        // 已发布的帖子只在提交后 24 小时内可改，过期就锁死，改错字只能删了重发 ——
        // 否则一篇半年前的帖子还能被悄悄换内容，看过的、引用过的、举报过的全都对不上。
        boolean published = "APPROVED".equals(post.status);
        boolean freelyEditable = Set.of("DRAFT", "NEEDS_CHANGES", "PENDING_REVIEW").contains(post.status);
        if (!freelyEditable && !published) {
            throw new CommunityException(409, 49011, "post state denied");
        }
        if (published && !withinEditWindow(post)) {
            throw new CommunityException(409, 49011, "post edit window closed");
        }
        String nextTitle = body.containsKey("title") ? validateRequiredString(body, "title", 2, 80) : post.title;
        String nextSummary = body.containsKey("summary") ? optionalString(body, "summary", 200) : post.summary;
        String nextBody = body.containsKey("body") ? validateRequiredString(body, "body", 1, 20000) : post.body;
        List<String> nextTags = body.containsKey("tags") ? looseStringList(body, "tags", 0, 8, 24) : post.tags;
        // 改内容必须重新过初筛 —— 否则「先发正常内容直发，再改成广告」就是一条绕过
        // 审核的暗道。违规直接拒，可疑就打回待审等人工看一眼。
        //
        // 判据是「这条帖子有没有提交过」：草稿（DRAFT）和待修改（NEEDS_CHANGES）是
        // 作者私下的半成品，随便写不拦 —— 拦了只会让人写一半被拒、存不下自己的东西，
        // 它们反正会在 submit 时统一判定。已发布（APPROVED）和待审（PENDING_REVIEW）
        // 都提交过了，改一个字也要重新过一遍。
        //
        // 顺序很要紧：先在候选值上判，判过了才写回 post。反过来先写再判的话，
        // 被 400 拒掉的那份违规正文已经躺在内存对象里了 —— 之后任何人 GET 都能读到，
        // 下一次任何 persist（点赞、置顶、审核）都会顺带把它存进库。
        boolean submitted = published || "PENDING_REVIEW".equals(post.status);
        if (submitted && (body.containsKey("title") || body.containsKey("body"))) {
            CommentModeration.Verdict verdict = CommentModeration.check(nextTitle + "\n" + nextBody);
            if (verdict.blocked()) throw new CommunityException(400, 49024, "帖子包含违规内容，请修改后再发");
            // 打回待审只对已发布的帖子有意义：待审帖本来就还在队列里，
            // 改完继续待审即可，不能靠反复修改把自己「改」上线。
            if (published && verdict.needsReview()) {
                post.status = "PENDING_REVIEW";
                post.submittedAt = nowIso();
            }
        }
        post.title = nextTitle;
        post.summary = nextSummary;
        post.body = nextBody;
        post.tags = nextTags;
        post.updatedAt = nowIso();
        // 「改过」用显式 edited_at 记，不再拿 updatedAt != submittedAt 推导：
        // ① Windows 时钟刻度粗，submit 后紧接着改会撞出同一个时间戳，改过的帖被标成没改过；
        // ② 审核/置顶/下架/归档也会刷 updatedAt，没改过的帖被误标成「已编辑」。
        // 只有作者编辑已提交（APPROVED / PENDING_REVIEW）的帖子才写它；草稿、待修改随手改不算。
        if (submitted) post.editedAt = nowIso();
        audit(actor, "COMMUNITY_POST", post.postId, "COMMUNITY_POST_UPDATED", "LOW", null, post.status, "update post");
        Map<String, Object> value = postView(post, true);
        persist(request, actor, "community.post.update", "COMMUNITY_POST_UPDATED", "COMMUNITY_POST", post.postId, "LOW", null, post.status, "update post", withSnapshotType("POST", value), body, value, 200);
        return value;
    }

    /** 已发布帖子的编辑窗口是否还开着；submittedAt 缺失时按「不可改」处理。 */
    private boolean withinEditWindow(PostRecord post) {
        if (postEditWindowMillis <= 0) return false;
        if (post.submittedAt == null || post.submittedAt.isBlank()) return false;
        try {
            long submitted = java.time.Instant.parse(post.submittedAt).toEpochMilli();
            return System.currentTimeMillis() - submitted <= postEditWindowMillis;
        } catch (RuntimeException e) {
            // 时间戳坏了就当窗口已关：宁可让作者找管理员，也别放开无限制改。
            return false;
        }
    }

    /** 编辑窗口的截止时刻；只对 APPROVED 帖返回，其余状态没有窗口概念。 */
    private String editDeadline(PostRecord post) {
        if (postEditWindowMillis <= 0 || !"APPROVED".equals(post.status)) return null;
        if (post.submittedAt == null || post.submittedAt.isBlank()) return null;
        try {
            long submitted = java.time.Instant.parse(post.submittedAt).toEpochMilli();
            return java.time.Instant.ofEpochMilli(submitted + postEditWindowMillis).toString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    synchronized Map<String, Object> submitPost(CommunityUser actor, String postId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        PostRecord post = requirePost(postId);
        requireOwner(actor, post.authorUserId(), 49001);
        ensureCanWritePost(actor);
        if (!Set.of("DRAFT", "NEEDS_CHANGES", "PENDING_REVIEW").contains(post.status)) throw new CommunityException(409, 49011, "post state denied");
        // 2026-12-09 花蝉：「发帖加10s限制频率吧」。
        // 放在状态检查之后：状态不对该先报 409，不该被说成「太频繁」，否则用户
        // 会以为是自己点快了。放在违规判定之前、成功标记之前 —— 下面被 400 拒掉
        // 的那次不写时间戳，改完错字能立刻重发。
        ensurePostInterval(actor);
        // 2026-12-09 花蝉：「普通用户的帖子如果没有敏感词也可以直接发布的，
        // 有存疑的才需要交给管理员审核，不然这样发出去的消息到别人看到太慢了」。
        // 所以这里不再按角色分叉，跟评论用同一套三级判定：
        //   明确违规（BLOCK）→ 拒绝且不入库；
        //   可疑（REVIEW）  → PENDING_REVIEW，进人工队列；
        //   正常（PASS）    → 直接 APPROVED，谁发都一样。
        // 早先那版「STAFF 才直发」的规则作废 —— 它让普通用户每条都排人工，
        // 一个纯分享帖也要等管理员上线才有人看见。
        CommentModeration.Verdict verdict = CommentModeration.check(post.title + "\n" + post.body);
        if (verdict.blocked()) {
            throw new CommunityException(400, 49024, "帖子包含违规内容，请修改后再发");
        }
        post.status = verdict.needsReview() ? "PENDING_REVIEW" : "APPROVED";
        // 两个时间戳必须是同一个值：postView 里用 updatedAt != submittedAt 推导「改过」，
        // 分两次 nowIso() 会差几毫秒，刚发出去的帖子马上就被标成「已编辑」。
        String submittedNow = nowIso();
        post.submittedAt = submittedNow;
        post.updatedAt = submittedNow;
        // lastPostAt 选在 submit 写，不选建草稿：
        // DRAFT 只是作者私下的半成品，可能永远不投出去，写进去等于给板块刷假活跃；
        // submit 是「这次发帖真的发生了」的时刻，NEEDS_CHANGES 改完重投也会再走这里，反映最近一次投稿。
        // 不放在 approve：审核通过是管理员动作，不是用户发帖，且当前需求只覆盖创建/提交两步。
        // 只前进不后退：并发或重放不能把已有时间改旧。
        BoardRecord board = requireBoard(post.boardId);
        String lastPostAt = board.lastPostAt == null || board.lastPostAt.compareTo(nowIso()) < 0 ? nowIso() : board.lastPostAt;
        board.lastPostAt = lastPostAt;
        persistence.touchBoardLastPostAt(board.boardId, lastPostAt);
        audit(actor, "COMMUNITY_POST", post.postId, "COMMUNITY_POST_SUBMITTED", "LOW", null, post.status, "submit post");
        Map<String, Object> value = postView(post, true);
        persist(request, actor, "community.post.submit", "COMMUNITY_POST_SUBMITTED", "COMMUNITY_POST", post.postId, "LOW", null, post.status, "submit post", withSnapshotType("POST", value), body, value, 200);
        // 只有走到这里才算「这次真的发出去了」—— 上面任何一步抛异常（违规 400、
        // 持久化失败）都不占用户的下一次额度。
        markPostSubmitted(actor);
        return value;
    }

    synchronized Map<String, Object> withdrawPost(CommunityUser actor, String postId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 200);
        PostRecord post = requirePost(postId);
        requireOwner(actor, post.authorUserId(), 49001);
        if (!Set.of("DRAFT", "PENDING_REVIEW", "NEEDS_CHANGES").contains(post.status)) throw new CommunityException(409, 49011, "post state denied");
        post.status = "DRAFT";
        post.updatedAt = nowIso();
        audit(actor, "COMMUNITY_POST", post.postId, "COMMUNITY_POST_WITHDRAWN", "LOW", null, post.status, "withdraw post");
        Map<String, Object> value = postView(post, true);
        persist(request, actor, "community.post.withdraw", "COMMUNITY_POST_WITHDRAWN", "COMMUNITY_POST", post.postId, "LOW", null, post.status, "withdraw post", withSnapshotType("POST", value), body, value, 200);
        return value;
    }

    Map<String, Object> adminPosts(Map<String, String> query) {
        int page = page(query);
        int pageSize = pageSize(query);
        sort(query, Set.of("lastCommentAt_desc", "createdAt_desc", "likeCount_desc", "viewCount_desc"), "createdAt_desc");
        String status = enumQuery(query, "status", POST_STATUSES);
        List<Map<String, Object>> rows = posts.values().stream()
                .filter(post -> status == null || status.equals(post.status))
                .sorted(postListOrder())
                .map(post -> postView(post, true))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    Map<String, Object> adminPost(String postId) {
        return postView(requirePost(postId), true);
    }

    synchronized Map<String, Object> reviewPost(CommunityUser actor, String postId, String targetStatus, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        validateRequiredString(body, "reviewComment", 1, 1000);
        failBeforeWrite(request);
        PostRecord post = requirePost(postId);
        if (!Set.of("PENDING_REVIEW", "NEEDS_CHANGES").contains(post.status)) throw new CommunityException(409, 49011, "post state denied");
        post.status = targetStatus;
        post.reviewComment = string(body.get("reviewComment"));
        post.reviewerUserId = actor.userId();
        post.reviewedAt = nowIso();
        post.updatedAt = nowIso();
        post.notificationStatus = notificationStatus(request);
        post.notificationFailure = notificationFailure(request);
        audit(actor, "COMMUNITY_POST", post.postId, "COMMUNITY_POST_" + targetStatus, "MEDIUM", null, post.status, orDefault(string(body.get("reviewComment")), "review post"));
        auditNotificationFailure(actor, "COMMUNITY_POST", post.postId, post.notificationFailure);
        Map<String, Object> value = postView(post, true);
        persist(request, actor, "community.post.review", "COMMUNITY_POST_" + targetStatus, "COMMUNITY_POST", post.postId, "MEDIUM", null, post.status, orDefault(string(body.get("reviewComment")), "review post"), withSnapshotType("POST", value), body, value, 200);
        if (post.notificationFailure != null) {
            persist(request, actor, null, "COMMUNITY_NOTIFICATION_FAILED", "COMMUNITY_POST", post.postId, "LOW", null, "FAILED", "notification failed", withSnapshotType("POST", value), Map.of(), value, 200);
        }
        return value;
    }

    synchronized Map<String, Object> offlinePost(CommunityUser actor, String postId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        validateRequiredString(body, "publicReason", 1, 200);
        failBeforeWrite(request);
        PostRecord post = requirePost(postId);
        if (!Set.of("APPROVED", "LOCKED").contains(post.status)) throw new CommunityException(409, 49011, "post state denied");
        post.status = "OFFLINE";
        post.offlineAt = nowIso();
        post.updatedAt = nowIso();
        post.notificationStatus = notificationStatus(request);
        post.notificationFailure = notificationFailure(request);
        audit(actor, "COMMUNITY_POST", post.postId, "COMMUNITY_POST_OFFLINE", "MEDIUM", null, post.status, orDefault(string(body.get("publicReason")), "offline post"));
        auditNotificationFailure(actor, "COMMUNITY_POST", post.postId, post.notificationFailure);
        Map<String, Object> value = postView(post, true);
        persist(request, actor, "community.post.offline", "COMMUNITY_POST_OFFLINE", "COMMUNITY_POST", post.postId, "MEDIUM", null, post.status, orDefault(string(body.get("publicReason")), "offline post"), withSnapshotType("POST", value), body, value, 200);
        if (post.notificationFailure != null) {
            persist(request, actor, null, "COMMUNITY_NOTIFICATION_FAILED", "COMMUNITY_POST", post.postId, "LOW", null, "FAILED", "notification failed", withSnapshotType("POST", value), Map.of(), value, 200);
        }
        return value;
    }

    synchronized Map<String, Object> archivePost(CommunityUser actor, String postId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        PostRecord post = requirePost(postId);
        post.status = "ARCHIVED";
        post.archivedAt = nowIso();
        post.updatedAt = nowIso();
        audit(actor, "COMMUNITY_POST", post.postId, "COMMUNITY_POST_ARCHIVED", "MEDIUM", null, post.status, "archive post");
        Map<String, Object> value = postView(post, true);
        persist(request, actor, "community.post.archive", "COMMUNITY_POST_ARCHIVED", "COMMUNITY_POST", post.postId, "MEDIUM", null, post.status, "archive post", withSnapshotType("POST", value), body, value, 200);
        return value;
    }

    synchronized Map<String, Object> deletePost(CommunityUser actor, String postId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        if (!"DELETE_COMMUNITY_POST".equals(string(body.get("confirmText")))) throw new CommunityException(403, 42003, "missing confirmation");
        PostRecord post = requirePost(postId);
        post.status = "DELETED";
        post.deletedAt = nowIso();
        post.updatedAt = nowIso();
        audit(actor, "COMMUNITY_POST", post.postId, "COMMUNITY_POST_DELETED", "HIGH", null, post.status, orDefault(string(body.get("reason")), "delete post"));
        Map<String, Object> value = postView(post, true);
        persist(request, actor, "community.post.delete", "COMMUNITY_POST_DELETED", "COMMUNITY_POST", post.postId, "HIGH", null, post.status, orDefault(string(body.get("reason")), "delete post"), withSnapshotType("POST", value), body, value, 200);
        return value;
    }

    /**
     * 置顶。只允许 APPROVED 帖子：置顶位在公开列表最前，等于替它加曝光，
     * 把还在审核/已下架的帖子放上去会绕过审核结果。
     * 已置顶时重复调用直接返回当前视图，不重复写审计（幂等重试不该堆假记录）。
     */
    synchronized Map<String, Object> pinPost(CommunityUser actor, String postId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        failBeforeWrite(request);
        PostRecord post = requirePost(postId);
        if (!"APPROVED".equals(post.status)) throw new CommunityException(409, 49011, "post state denied");
        if (!post.pinned) {
            post.pinned = true;
            post.pinnedAt = nowIso();
            post.updatedAt = nowIso();
            audit(actor, "COMMUNITY_POST", post.postId, "COMMUNITY_POST_PINNED", "MEDIUM", null, post.status, string(body.get("reason")));
            Map<String, Object> value = postView(post, true);
            persist(request, actor, "community.post.pin", "COMMUNITY_POST_PINNED", "COMMUNITY_POST", post.postId, "MEDIUM", null, post.status, string(body.get("reason")), withSnapshotType("POST", value), body, value, 200);
            return value;
        }
        return postView(post, true);
    }

    /** 取消置顶：pinned_at 一并置空，避免列表里留下一颗没有置顶时间的「置顶」标记。 */
    synchronized Map<String, Object> unpinPost(CommunityUser actor, String postId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        failBeforeWrite(request);
        PostRecord post = requirePost(postId);
        if (!post.pinned) return postView(post, true);
        post.pinned = false;
        post.pinnedAt = null;
        post.updatedAt = nowIso();
        audit(actor, "COMMUNITY_POST", post.postId, "COMMUNITY_POST_UNPINNED", "MEDIUM", null, post.status, string(body.get("reason")));
        Map<String, Object> value = postView(post, true);
        persist(request, actor, "community.post.unpin", "COMMUNITY_POST_UNPINNED", "COMMUNITY_POST", post.postId, "MEDIUM", null, post.status, string(body.get("reason")), withSnapshotType("POST", value), body, value, 200);
        return value;
    }

    synchronized Map<String, Object> createComment(CommunityUser actor, String postId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        ensureCanComment(actor);
        failProfile(request);
        PostRecord post = requirePost(postId);
        if (!"APPROVED".equals(post.status)) throw new CommunityException(409, 49011, "post not commentable");
        String parent = string(body.get("parentCommentId"));
        if (parent != null) {
            CommentRecord parentComment = requireComment(parent);
            if (parentComment.parentCommentId != null) throw new CommunityException(409, 49023, "comment depth exceeded");
        }
        CommentRecord comment = new CommentRecord();
        comment.commentId = "comment-" + (++idSeq);
        comment.postId = postId;
        comment.parentCommentId = parent;
        comment.body = validateRequiredString(body, "body", 1, 10000);
        // 2026-12-03：不再「先全部送审」。机器先判三级：
        //   明确违规 → 拒绝且不入库；可疑 → 待审（作者本人能看到自己那条）；
        //   正常 → 立即公开。人工只管机器拿不准的那一小部分。
        CommentModeration.Verdict verdict = CommentModeration.check(comment.body);
        if (verdict.blocked()) {
            throw new CommunityException(400, 49024, "评论包含违规内容，请修改后再发");
        }
        comment.status = verdict.needsReview() ? "PENDING_REVIEW" : "APPROVED";
        comment.author = author(actor, false);
        comment.createdAt = nowIso();
        comment.updatedAt = nowIso();
        comment.submittedAt = nowIso();
        comments.put(comment.commentId, comment);
        audit(actor, "COMMUNITY_COMMENT", comment.commentId, "COMMUNITY_COMMENT_CREATED", "LOW", null, comment.status, "create comment");
        Map<String, Object> value = commentView(comment, true);
        persist(request, actor, "community.comment.create", "COMMUNITY_COMMENT_CREATED", "COMMUNITY_COMMENT", comment.commentId, "LOW", null, comment.status, "create comment", withSnapshotType("COMMENT", value), body, value, 201);
        return value;
    }

    synchronized Map<String, Object> updateComment(CommunityUser actor, String commentId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        CommentRecord comment = requireComment(commentId);
        requireOwner(actor, comment.authorUserId(), 49002);
        if (!Set.of("PENDING_REVIEW", "NEEDS_CHANGES", "APPROVED").contains(comment.status)) throw new CommunityException(409, 49012, "comment state denied");
        comment.body = validateRequiredString(body, "body", 1, 10000);
        comment.status = "PENDING_REVIEW";
        comment.updatedAt = nowIso();
        audit(actor, "COMMUNITY_COMMENT", comment.commentId, "COMMUNITY_COMMENT_UPDATED", "LOW", null, comment.status, "update comment");
        Map<String, Object> value = commentView(comment, true);
        persist(request, actor, "community.comment.update", "COMMUNITY_COMMENT_UPDATED", "COMMUNITY_COMMENT", comment.commentId, "LOW", null, comment.status, "update comment", withSnapshotType("COMMENT", value), body, value, 200);
        return value;
    }

    synchronized Map<String, Object> archiveComment(CommunityUser actor, String commentId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 200);
        CommentRecord comment = requireComment(commentId);
        requireOwner(actor, comment.authorUserId(), 49002);
        comment.status = "ARCHIVED";
        comment.deletedAt = nowIso();
        comment.updatedAt = nowIso();
        audit(actor, "COMMUNITY_COMMENT", comment.commentId, "COMMUNITY_COMMENT_ARCHIVED", "LOW", null, comment.status, "archive comment");
        Map<String, Object> value = commentView(comment, true);
        persist(request, actor, "community.comment.archive", "COMMUNITY_COMMENT_ARCHIVED", "COMMUNITY_COMMENT", comment.commentId, "LOW", null, comment.status, "archive comment", withSnapshotType("COMMENT", value), body, value, 200);
        return value;
    }

    Map<String, Object> adminComments(Map<String, String> query) {
        int page = page(query);
        int pageSize = pageSize(query);
        String status = enumQuery(query, "status", COMMENT_STATUSES);
        List<Map<String, Object>> rows = comments.values().stream()
                .filter(comment -> status == null || status.equals(comment.status))
                .sorted(Comparator.comparing((CommentRecord comment) -> comment.createdAt).reversed())
                .map(comment -> commentView(comment, true))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    synchronized Map<String, Object> reviewComment(CommunityUser actor, String commentId, String status, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        failBeforeWrite(request);
        CommentRecord comment = requireComment(commentId);
        if (!Set.of("PENDING_REVIEW", "NEEDS_CHANGES").contains(comment.status)) throw new CommunityException(409, 49012, "comment state denied");
        comment.status = status;
        comment.reviewComment = string(body.getOrDefault("reviewComment", "审核完成"));
        comment.reviewedAt = nowIso();
        comment.updatedAt = nowIso();
        audit(actor, "COMMUNITY_COMMENT", comment.commentId, "COMMUNITY_COMMENT_" + status, "MEDIUM", null, status, "review comment");
        Map<String, Object> value = commentView(comment, true);
        persist(request, actor, "community.comment.review", "COMMUNITY_COMMENT_" + status, "COMMUNITY_COMMENT", comment.commentId, "MEDIUM", null, status, "review comment", withSnapshotType("COMMENT", value), body, value, 200);
        return value;
    }

    synchronized Map<String, Object> offlineComment(CommunityUser actor, String commentId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        validateRequiredString(body, "publicReason", 1, 200);
        failBeforeWrite(request);
        CommentRecord comment = requireComment(commentId);
        comment.status = "OFFLINE";
        comment.updatedAt = nowIso();
        audit(actor, "COMMUNITY_COMMENT", comment.commentId, "COMMUNITY_COMMENT_OFFLINE", "MEDIUM", null, comment.status, "offline comment");
        Map<String, Object> value = commentView(comment, true);
        persist(request, actor, "community.comment.offline", "COMMUNITY_COMMENT_OFFLINE", "COMMUNITY_COMMENT", comment.commentId, "MEDIUM", null, comment.status, "offline comment", withSnapshotType("COMMENT", value), body, value, 200);
        return value;
    }

    synchronized Map<String, Object> setPostLike(CommunityUser actor, String postId, boolean enabled, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        failReaction(request);
        PostRecord post = requireVisiblePost(postId);
        String key = actor.userId() + ":POST:" + postId;
        if (enabled) postLikes.add(key); else postLikes.remove(key);
        post.likeCount = countPrefix(postLikes, ":POST:" + postId);
        audit(actor, "COMMUNITY_POST", post.postId, enabled ? "COMMUNITY_POST_LIKED" : "COMMUNITY_POST_UNLIKED", "LOW", null, post.status, "post reaction");
        Map<String, Object> value = linkedMap("postId", postId, "likeCount", post.likeCount);
        persist(request, actor, "community.reaction.post", enabled ? "COMMUNITY_POST_LIKED" : "COMMUNITY_POST_UNLIKED", "COMMUNITY_POST", post.postId, "LOW", null, post.status, "post reaction", reactionSnapshot("POST", postId, actor, enabled), body, value, 200);
        persist(request, actor, null, "COMMUNITY_POST_REACTION_COUNTED", "COMMUNITY_POST", post.postId, "LOW", null, post.status, "post reaction count", withSnapshotType("POST", postView(post, true)), Map.of(), value, 200);
        return value;
    }

    synchronized Map<String, Object> setCommentLike(CommunityUser actor, String commentId, boolean enabled, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        failReaction(request);
        CommentRecord comment = requireComment(commentId);
        if (!"APPROVED".equals(comment.status)) throw new CommunityException(404, 49002, "comment not visible");
        String key = actor.userId() + ":COMMENT:" + commentId;
        if (enabled) commentLikes.add(key); else commentLikes.remove(key);
        comment.likeCount = countPrefix(commentLikes, ":COMMENT:" + commentId);
        audit(actor, "COMMUNITY_COMMENT", comment.commentId, enabled ? "COMMUNITY_COMMENT_LIKED" : "COMMUNITY_COMMENT_UNLIKED", "LOW", null, comment.status, "comment reaction");
        Map<String, Object> value = linkedMap("commentId", commentId, "likeCount", comment.likeCount);
        persist(request, actor, "community.reaction.comment", enabled ? "COMMUNITY_COMMENT_LIKED" : "COMMUNITY_COMMENT_UNLIKED", "COMMUNITY_COMMENT", comment.commentId, "LOW", null, comment.status, "comment reaction", reactionSnapshot("COMMENT", commentId, actor, enabled), body, value, 200);
        persist(request, actor, null, "COMMUNITY_COMMENT_REACTION_COUNTED", "COMMUNITY_COMMENT", comment.commentId, "LOW", null, comment.status, "comment reaction count", withSnapshotType("COMMENT", commentView(comment, true)), Map.of(), value, 200);
        return value;
    }

    synchronized Map<String, Object> setFavorite(CommunityUser actor, String postId, boolean enabled, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        PostRecord post = requireVisiblePost(postId);
        String key = actor.userId() + ":POST:" + postId;
        if (enabled) favorites.add(key); else favorites.remove(key);
        post.favoriteCount = countPrefix(favorites, ":POST:" + postId);
        audit(actor, "COMMUNITY_POST", post.postId, enabled ? "COMMUNITY_POST_FAVORITED" : "COMMUNITY_POST_UNFAVORITED", "LOW", null, post.status, "favorite post");
        Map<String, Object> value = linkedMap("postId", postId, "favoriteCount", post.favoriteCount);
        persist(request, actor, "community.favorite.post", enabled ? "COMMUNITY_POST_FAVORITED" : "COMMUNITY_POST_UNFAVORITED", "COMMUNITY_POST", post.postId, "LOW", null, post.status, "favorite post", favoriteSnapshot(postId, actor, enabled), body, value, 200);
        persist(request, actor, null, "COMMUNITY_POST_FAVORITE_COUNTED", "COMMUNITY_POST", post.postId, "LOW", null, post.status, "favorite count", withSnapshotType("POST", postView(post, true)), Map.of(), value, 200);
        return value;
    }

    synchronized Map<String, Object> createPoll(CommunityUser actor, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        failBeforeWrite(request);
        PollRecord poll = new PollRecord();
        poll.pollId = "poll-" + (++idSeq);
        poll.postId = string(body.get("postId"));
        poll.title = validateRequiredString(body, "title", 2, 80);
        poll.description = optionalString(body, "description", 500);
        poll.status = "DRAFT";
        poll.multipleChoice = boolBody(body, "multipleChoice", false);
        poll.minChoices = intBody(body, "minChoices", 1);
        poll.maxChoices = intBody(body, "maxChoices", 1);
        poll.eligibleVisibility = enumBody(body, "eligibleVisibility", VISIBILITIES, "PUBLIC");
        poll.anonymousResult = boolBody(body, "anonymousResult", true);
        poll.resultsVisibility = enumBody(body, "resultsVisibility", Set.of("ALWAYS", "AFTER_VOTE", "CLOSED_ONLY"), "AFTER_VOTE");
        poll.allowOther = boolBody(body, "allowOther", false);
        poll.coverImages = coverImageList(body);
        poll.opensAt = optionalInstant(body, "opensAt");
        poll.closesAt = optionalInstant(body, "closesAt");
        validatePollWindow(poll.opensAt, poll.closesAt);
        poll.options = pollOptions(body);
        poll.createdAt = nowIso();
        poll.updatedAt = nowIso();
        polls.put(poll.pollId, poll);
                audit(actor, "COMMUNITY_POLL", poll.pollId, "COMMUNITY_POLL_CREATED", "MEDIUM", null, poll.status, "create poll");
                Map<String, Object> snapshot = pollSnapshotView(poll);
                Map<String, Object> value = pollView(poll, actor);
                persist(request, actor, "community.poll.create", "COMMUNITY_POLL_CREATED", "COMMUNITY_POLL", poll.pollId, "MEDIUM", null, poll.status, "create poll", withSnapshotType("POLL", snapshot), body, value, 201);
                // 2026-12-09：挂帖子的投票必须把 pollId 写回帖子，否则帖子详情里的 `postView.pollId`
                // 永远是 null，前端拿不到投票 id，这票建了等于没建。单独落一次 POST 快照 ——
                // upsertPost 的 snapshot 里带 pollId 才会写进 community_posts.poll_id 列。
                if (poll.postId != null && !poll.postId.isBlank() && posts.containsKey(poll.postId)) {
                    PostRecord attached = posts.get(poll.postId);
                    attached.pollId = poll.pollId;
                    attached.updatedAt = nowIso();
                    Map<String, Object> attachedView = postView(attached, true);
                    persist(request, actor, "community.post.attach-poll", "COMMUNITY_POST_POLL_ATTACHED", "COMMUNITY_POST", attached.postId, "LOW", attached.status, attached.status, "attach poll to post", withSnapshotType("POST", attachedView), Map.of(), attachedView, 200);
                }
                return value;
            }

    synchronized Map<String, Object> updatePoll(CommunityUser actor, String pollId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        PollRecord poll = requirePoll(pollId);
        if (!"DRAFT".equals(poll.status)) throw new CommunityException(409, 49013, "poll state denied");
        if (body.containsKey("title")) poll.title = validateRequiredString(body, "title", 2, 80);
        if (body.containsKey("description")) poll.description = optionalString(body, "description", 500);
        poll.updatedAt = nowIso();
        audit(actor, "COMMUNITY_POLL", poll.pollId, "COMMUNITY_POLL_UPDATED", "MEDIUM", null, poll.status, "update poll");
        Map<String, Object> snapshot = pollSnapshotView(poll);
        Map<String, Object> value = pollView(poll, actor);
        persist(request, actor, "community.poll.update", "COMMUNITY_POLL_UPDATED", "COMMUNITY_POLL", poll.pollId, "MEDIUM", null, poll.status, "update poll", withSnapshotType("POLL", snapshot), body, value, 200);
        return value;
    }

    synchronized Map<String, Object> pollStatus(CommunityUser actor, String pollId, String status, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        PollRecord poll = requirePoll(pollId);
        if ("OPEN".equals(status) && !"DRAFT".equals(poll.status)) throw new CommunityException(409, 49013, "poll state denied");
        if ("CLOSED".equals(status) && !"OPEN".equals(poll.status)) throw new CommunityException(409, 49013, "poll state denied");
        poll.status = status;
        poll.updatedAt = nowIso();
        audit(actor, "COMMUNITY_POLL", poll.pollId, "COMMUNITY_POLL_" + status, "MEDIUM", null, poll.status, "poll status");
        Map<String, Object> snapshot = pollSnapshotView(poll);
        Map<String, Object> value = pollView(poll, actor);
        persist(request, actor, "community.poll.status", "COMMUNITY_POLL_" + status, "COMMUNITY_POLL", poll.pollId, "MEDIUM", null, poll.status, "poll status", withSnapshotType("POLL", snapshot), body, value, 200);
        return value;
    }

    synchronized Map<String, Object> vote(CommunityUser actor, String pollId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        PollRecord poll = requirePoll(pollId);
        if (!"OPEN".equals(poll.status)) throw new CommunityException(409, 49020, "poll not open");
        ensurePollEligible(actor, poll);
        ensurePollWithinWindow(poll);
        String voteKey = actor.userId() + ":" + pollId;
        // 先判已投：下面处理「其他」时会往 poll.options 里加新选项，
        // 已投的人再提交一次会让这个副作用留下来。
        if (pollVotes.containsKey(voteKey)) throw new CommunityException(409, 49020, "already voted");
        // min 传 0 —— 开了「其他」又没勾任何现有选项时，只填的 customText 也要能成立。
        // 上下限在并入 customText 之后统一校验，否则「单选 + 填其他」会被判成 0 个选项。
        List<String> optionIds = new ArrayList<>(looseStringList(body, "optionIds", 0, poll.maxChoices, 100));
        if (poll.allowOther) {
            String customText = optionalString(body, "customText", 80);
            if (customText != null && !customText.isBlank()) {
                // 同文本并入同一个选项：两条「想玩 1.22」是一票，不该各占一行。
                String label = customText.trim();
                PollOption target = null;
                for (PollOption option : poll.options) {
                    if (label.equals(option.label)) { target = option; break; }
                }
                if (target == null) {
                    target = new PollOption();
                    target.optionId = "option-" + (++idSeq);
                    target.label = label;
                    poll.options.add(target);
                }
                if (!optionIds.contains(target.optionId)) optionIds.add(target.optionId);
            }
        }
        if (optionIds.size() < poll.minChoices || optionIds.size() > poll.maxChoices) {
            throw new CommunityException(400, 40001, "invalid optionIds");
        }
        Set<String> available = new LinkedHashSet<>();
        for (PollOption option : poll.options) available.add(option.optionId);
        if (!available.containsAll(optionIds)) throw new CommunityException(409, 49020, "invalid option");
        if (pollVotes.putIfAbsent(voteKey, List.copyOf(optionIds)) != null) throw new CommunityException(409, 49020, "already voted");
        for (PollOption option : poll.options) {
            if (optionIds.contains(option.optionId)) option.voteCount++;
        }
        poll.voteCount++;
        audit(actor, "COMMUNITY_POLL", poll.pollId, "COMMUNITY_POLL_VOTED", "LOW", null, poll.status, "vote");
        Map<String, Object> snapshot = pollSnapshotView(poll);
        // 投票成功后本人立刻能看结果（hasVoted=true 自动开闸），别给他 null。
        Map<String, Object> value = pollView(poll, actor);
        persist(request, actor, "community.poll.vote", "COMMUNITY_POLL_VOTED", "COMMUNITY_POLL", poll.pollId, "LOW", null, poll.status, "vote", pollVoteSnapshot(pollId, actor, optionIds), body, value, 200);
        persist(request, actor, null, "COMMUNITY_POLL_COUNTED", "COMMUNITY_POLL", poll.pollId, "LOW", null, poll.status, "poll count", withSnapshotType("POLL", snapshot), Map.of(), value, 200);
        return value;
    }

    /**
     * 2026-12-09 花蝉：普通用户也能发起投票（原话「普通用户和管理员都可以直接发起」）。
     *
     * 跟管理员那条 `/admin/polls` 的区别在归属校验：带了 `postId` 就必须是**自己**的帖子。
     * 不校验的话，任何人都能把投票挂到别人的帖子下面。不带 `postId` 就是独立投票。
     * 帖子的状态不要求 `APPROVED` —— 草稿/待审帖上挂的投票本身也只是 `DRAFT`，不会公开。
     */
    synchronized Map<String, Object> createOwnPoll(CommunityUser actor, Map<String, Object> body, HttpServletRequest request) {
        String postId = string(body.get("postId"));
        if (postId != null && !postId.isBlank()) {
            PostRecord post = requirePost(postId);
            requireOwner(actor, post.authorUserId(), 49001);
            // 2026-12-09：不要求帖子已经 APPROVED。发帖时顺手带投票是花蝉要的入口，
            // 而帖子可能先落在待审（PENDING_REVIEW）或草稿上 —— 那时投票本身也只是
            // DRAFT，不会公开，给作者挂在自己半成品上的投票草稿不算越权。
            // 只有 REJECTED / LOCKED / OFFLINE / ARCHIVED / DELETED 这些已定性的状态才拦。
            if (Set.of("REJECTED", "LOCKED", "OFFLINE", "ARCHIVED", "DELETED").contains(post.status)) {
                throw new CommunityException(409, 49013, "post state denied for poll");
            }
        } else {
            // 独立投票：显式清掉，别让 body 里一个空串混进 poll.postId
            body.put("postId", null);
        }
        return createPoll(actor, body, request);
    }

    /**
     * 投票列表。2026-12-09 加 —— 独立投票没有帖子可挂，建完必须有个地方能被找到，
     * 否则发出去就是死链。
     *
     * 默认只列 OPEN / CLOSED（DRAFT 是发起人还没放出来的半成品，不该出现在公共列表里）。
     * 排序按「进行中优先、再按创建时间新→旧」，因为进行中的才是能参与的东西。
     */
    Map<String, Object> listPolls(Map<String, String> query, CommunityUser viewer) {
        String status = query.get("status");
        int page = page(query);
        int pageSize = pageSize(query);
        boolean wantDraft = "DRAFT".equals(status);

        List<PollRecord> all = new ArrayList<>(polls.values());
        List<PollRecord> filtered = all.stream()
                .filter(poll -> {
                    if (wantDraft) {
                        // 草稿只有发起人自己看得到。这里没有「发起人」字段可查，
                        // 所以对普通阅者一律不返回草稿，staff 才放行。
                        return "DRAFT".equals(poll.status) && viewer != null && isStaff(viewer);
                    }
                    if (status != null && !status.isBlank()) return status.equals(poll.status);
                    return Set.of("OPEN", "CLOSED").contains(poll.status);
                })
                .sorted((a, b) -> {
                    boolean aOpen = "OPEN".equals(a.status);
                    boolean bOpen = "OPEN".equals(b.status);
                    if (aOpen != bOpen) return aOpen ? -1 : 1;
                    return String.valueOf(b.createdAt).compareTo(String.valueOf(a.createdAt));
                })
                .toList();

        int from = Math.min((page - 1) * pageSize, filtered.size());
        int to = Math.min(from + pageSize, filtered.size());
        List<Map<String, Object>> items = filtered.subList(from, to).stream()
                .map(poll -> pollView(poll, viewer))
                .toList();
        return linkedMap(
                "items", items,
                "total", filtered.size(),
                "page", page,
                "pageSize", pageSize,
                "hasMore", to < filtered.size()
        );
    }

    synchronized Map<String, Object> createReport(CommunityUser actor, String targetType, String targetId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        if ("POST".equals(targetType)) requireVisiblePost(targetId); else {
            CommentRecord comment = requireComment(targetId);
            if (!"APPROVED".equals(comment.status)) throw new CommunityException(404, 49002, "comment not visible");
        }
        String reasonType = enumBody(body, "reasonType", Set.of("SPAM", "HARASSMENT", "INAPPROPRIATE", "COPYRIGHT", "IMPERSONATION", "GAME_VIOLATION", "OTHER"), "OTHER");
        if (reports.values().stream().anyMatch(report -> report.reporterUserId().equals(actor.userId()) && report.targetType.equals(targetType) && report.targetId.equals(targetId) && report.reasonType.equals(reasonType) && Set.of("OPEN", "UNDER_REVIEW").contains(report.status))) {
            throw new CommunityException(409, 49021, "duplicate report");
        }
        ReportRecord report = new ReportRecord();
        report.reportId = "report-" + (++idSeq);
        report.targetType = targetType;
        report.targetId = targetId;
        report.reasonType = reasonType;
        report.description = validateRequiredString(body, "description", 5, 2000);
        report.evidenceLinks = evidenceLinks(body);
        report.status = "OPEN";
        report.reporter = author(actor, false);
        report.createdAt = nowIso();
        report.updatedAt = nowIso();
        reports.put(report.reportId, report);
        audit(actor, "COMMUNITY_REPORT", report.reportId, "COMMUNITY_REPORT_CREATED", "LOW", null, report.status, "create report");
        Map<String, Object> value = reportView(report, false);
        persist(request, actor, "community.report.create", "COMMUNITY_REPORT_CREATED", "COMMUNITY_REPORT", report.reportId, "LOW", null, report.status, "create report", withSnapshotType("REPORT", reportView(report, true)), body, value, 201);
        notifyStaffOfReport(report);
        return value;
    }

    /**
     * 举报进队列时提醒有审核权限的人。
     *
     * <p>以前这条链路是断的：举报只是库里多一行，管理员不开举报页就永远不知道。
     * 通知失败绝不阻断举报 —— 举报本身已经成功落库，通知只是副作用。
     */
    private void notifyStaffOfReport(ReportRecord report) {
        if (notificationDelivery == null || recipientDirectory == null) return;
        try {
            List<String> staff = recipientDirectory.userIdsWithAnyRole(Set.of("OWNER", "ADMIN", "HELPER"));
            // 不给举报人自己发：他本来就知道自己举报了
            List<String> targets = staff.stream().filter(id -> !id.equals(report.reporterUserId())).toList();
            if (targets.isEmpty()) return;
            String kind = "POST".equals(report.targetType) ? "帖子" : "评论";
            notificationDelivery.deliver(
                    "新的社区举报",
                    "有人举报了一条" + kind + "，原因：" + reasonLabel(report.reasonType) + "。请到举报处理台查看。",
                    // type 必须是 notification_messages_type_check 白名单内的值；
                    // 细分值 COMMUNITY_REPORT 会被 CHECK 拒掉，异常被下面 catch 静默吞掉。
                    "COMMUNITY",
                    "COMMUNITY",
                    report.reportId,
                    "/admin/reports",
                    targets);
        } catch (RuntimeException exception) {
            // 通知是副作用：投递失败不能让举报本身报错；但必须留痕，
            // 静默吞掉会让「通知从来没到」这类事故一直没人发现。
            LOG.warn("community report notification failed: report={}", report.reportId, exception);
        }
    }

    private static String reasonLabel(String reasonType) {
        return switch (reasonType == null ? "" : reasonType) {
            case "SPAM" -> "垃圾信息";
            case "HARASSMENT" -> "骚扰攻击";
            case "INAPPROPRIATE" -> "不当内容";
            case "COPYRIGHT" -> "侵权";
            case "IMPERSONATION" -> "冒充他人";
            case "GAME_VIOLATION" -> "游戏违规";
            default -> "其他";
        };
    }

    /** 举报目标内容的作者 userId；目标已删时返回 null。 */
    private String targetAuthorUserId(ReportRecord report) {
        if ("POST".equals(report.targetType)) {
            PostRecord post = posts.get(report.targetId);
            return post == null ? null : post.authorUserId();
        }
        CommentRecord comment = comments.get(report.targetId);
        if (comment == null) return null;
        return Objects.toString(comment.author.get("userId"), null);
    }

    Map<String, Object> myReports(CommunityUser actor, Map<String, String> query) {
        int page = page(query);
        int pageSize = pageSize(query);
        String status = enumQuery(query, "status", REPORT_STATUSES);
        List<Map<String, Object>> rows = reports.values().stream()
                .filter(report -> report.reporterUserId().equals(actor.userId()))
                .filter(report -> status == null || status.equals(report.status))
                .sorted(Comparator.comparing((ReportRecord report) -> report.createdAt).reversed())
                .map(report -> reportView(report, false))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    /**
     * 我的帖子：草稿、待审、已发、被退回、下架、归档，作者本人全都看得到；
     * 只有软删除（DELETED）不返回 —— 那已经不算「我的内容」了。
     *
     * <p>公开列表只列 APPROVED，所以这个接口是作者看到自己草稿箱的唯一入口。
     */
    Map<String, Object> myPosts(CommunityUser actor, Map<String, String> query) {
        int page = page(query);
        int pageSize = pageSize(query);
        String status = enumQuery(query, "status", POST_STATUSES);
        List<Map<String, Object>> rows = posts.values().stream()
                .filter(post -> actor.userId().equals(post.authorUserId()))
                .filter(post -> !"DELETED".equals(post.status))
                .filter(post -> status == null || status.equals(post.status))
                .sorted(Comparator.comparing((PostRecord post) -> post.createdAt).reversed())
                .map(post -> postView(post, false))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    /**
     * 我收藏的帖子。
     *
     * <p>收藏集合只存 `用户:类型:对象` 字符串，**没有收藏时间**，所以只能按发帖时间倒序；
     * 想按「最近收藏」排，得先给收藏加时间戳（存储结构要一起改）。
     * 只返回仍然 APPROVED 的帖子 —— 否则列表里会挂着点进去 404 的死链。
     */
    Map<String, Object> myFavorites(CommunityUser actor, Map<String, String> query) {
        int page = page(query);
        int pageSize = pageSize(query);
        String prefix = actor.userId() + ":POST:";
        List<Map<String, Object>> rows = favorites.stream()
                .filter(key -> key.startsWith(prefix))
                .map(key -> posts.get(key.substring(prefix.length())))
                .filter(Objects::nonNull)
                .filter(post -> "APPROVED".equals(post.status))
                .sorted(Comparator.comparing((PostRecord post) -> post.createdAt).reversed())
                .map(post -> postView(post, false))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    Map<String, Object> adminReports(Map<String, String> query) {
        int page = page(query);
        int pageSize = pageSize(query);
        String status = enumQuery(query, "status", REPORT_STATUSES);
        // 帖子页要能问「这一篇被举报了几次」，没有 targetId 过滤就只能拉全量再筛。
        String targetId = query.get("targetId");
        if (targetId != null && targetId.isBlank()) targetId = null;
        String targetType = query.get("targetType");
        if (targetType != null && targetType.isBlank()) targetType = null;
        String finalTargetId = targetId;
        String finalTargetType = targetType;
        List<Map<String, Object>> rows = reports.values().stream()
                .filter(report -> status == null || status.equals(report.status))
                .filter(report -> finalTargetId == null || finalTargetId.equals(report.targetId))
                .filter(report -> finalTargetType == null || finalTargetType.equals(report.targetType))
                .sorted(Comparator.comparing((ReportRecord report) -> report.createdAt).reversed())
                .map(report -> reportView(report, true))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    Map<String, Object> adminReport(String reportId) {
        return reportView(requireReport(reportId), true);
    }

    synchronized Map<String, Object> assignReport(CommunityUser actor, String reportId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 200);
        ReportRecord report = requireReport(reportId);
        if (!Set.of("OPEN", "UNDER_REVIEW").contains(report.status)) throw new CommunityException(409, 49014, "report state denied");
        String assignee = string(body.get("assigneeUserId"));
        if (assignee == null) assignee = actor.userId();
        if (actor.roles().contains("HELPER") && !assignee.equals(actor.userId())) throw new CommunityException(403, 42001, "helper assignment denied");
        report.assigneeUserId = assignee;
        report.status = "UNDER_REVIEW";
        report.updatedAt = nowIso();
        audit(actor, "COMMUNITY_REPORT", report.reportId, "COMMUNITY_REPORT_ASSIGNED", "MEDIUM", null, report.status, "assign report");
        Map<String, Object> value = reportView(report, true);
        persist(request, actor, "community.report.assign", "COMMUNITY_REPORT_ASSIGNED", "COMMUNITY_REPORT", report.reportId, "MEDIUM", null, report.status, "assign report", withSnapshotType("REPORT", value), body, value, 200);
        return value;
    }

    /**
     * 上传一张图片或一段视频，返回可嵌进正文的地址。
     *
     * <p>三道关，顺序不能换：**先判型**（魔术字节），再**看单文件上限**，
     * 最后**算每日视频配额**。反过来先算配额的话，一个伪装成 mp4 的
     * 200 MB 压缩包也能把额度吃掉。
     *
     * <p>配额按自然日、只算视频。图片不算 —— 5 MB 上限本身就把滥用空间压得
     * 很小，再给图片也套日配额，正常用户发个图帖就会被拦，体验很差。
     */
    synchronized Map<String, Object> uploadMedia(CommunityUser actor,
                                                 org.springframework.web.multipart.MultipartFile file,
                                                 HttpServletRequest request) throws java.io.IOException {
        if (mediaStorage == null) {
            throw new CommunityException(503, 50301, "media storage unavailable");
        }
        if (file == null || file.isEmpty()) {
            throw new CommunityException(400, 40001, "file is required");
        }

        CommunityMediaStorage.Sniff sniff;
        try (java.io.InputStream in = file.getInputStream()) {
            sniff = CommunityMediaStorage.sniffStream(in).orElse(null);
        }
        if (sniff == null) {
            throw new CommunityException(400, 40002, "只支持 png/jpg/gif/webp 图片与 mp4/webm/mov 视频");
        }

        boolean video = sniff.kind() == CommunityMediaStorage.Kind.VIDEO;
        long maxBytes = video ? CommunityMediaStorage.MAX_VIDEO_BYTES : CommunityMediaStorage.MAX_IMAGE_BYTES;
        if (file.getSize() > maxBytes) {
            throw new CommunityException(413, 41301, video ? "视频超过 200 MB" : "图片超过 5 MB");
        }

        if (video) {
            long used = persistence.videoBytesToday(actor.userId());
            if (used + file.getSize() > CommunityMediaStorage.DAILY_VIDEO_QUOTA) {
                long leftMb = Math.max(0, CommunityMediaStorage.DAILY_VIDEO_QUOTA - used) / (1024 * 1024);
                throw new CommunityException(429, 42901, "今天的视频额度只剩 " + leftMb + " MB");
            }
        }

        String fileName = CommunityMediaStorage.newFileName(sniff.extension());
        long written;
        try (java.io.InputStream in = file.getInputStream()) {
            written = mediaStorage.store(fileName, in, maxBytes);
        } catch (CommunityMediaStorage.MediaTooLargeException error) {
            throw new CommunityException(413, 41301, video ? "视频超过 200 MB" : "图片超过 5 MB");
        }

        String mediaId = "media-" + (++idSeq);
        try {
            persistence.insertMedia(mediaId, actor.userId(), sniff.kind().name(), fileName, sniff.mimeType(), written);
        } catch (RuntimeException error) {
            // 先落盘再写库，写库失败必须把文件删掉，否则留下一个谁都不知道的孤儿
            mediaStorage.delete(fileName);
            throw error;
        }

        audit(actor, "COMMUNITY_MEDIA", mediaId, "COMMUNITY_MEDIA_UPLOADED", "LOW", null, sniff.kind().name(), "upload media");
        return linkedMap(
                "mediaId", mediaId,
                "url", "/api/v1/community/media/" + fileName,
                "kind", sniff.kind().name(),
                "mimeType", sniff.mimeType(),
                "bytes", written);
    }

    synchronized Map<String, Object> finishReport(CommunityUser actor, String reportId, String status, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        failBeforeWrite(request);
        ReportRecord report = requireReport(reportId);
        if (!Set.of("OPEN", "UNDER_REVIEW").contains(report.status)) throw new CommunityException(409, 49014, "report state denied");
        report.status = status;
        report.resolution = validateRequiredString(body, "resolution", 1, 1000);
        String linkedPenaltyId = string(body.get("linkedPenaltyId"));
        if (linkedPenaltyId != null) {
            requirePenalty(linkedPenaltyId);
            report.linkedPenaltyId = linkedPenaltyId;
        }
        report.updatedAt = nowIso();
        report.resolvedAt = nowIso();
        audit(actor, "COMMUNITY_REPORT", report.reportId, "COMMUNITY_REPORT_" + status, "MEDIUM", null, report.status, orDefault(string(body.get("resolution")), "finish report"));
        Map<String, Object> value = reportView(report, true);
        persist(request, actor, "community.report.finish", "COMMUNITY_REPORT_" + status, "COMMUNITY_REPORT", report.reportId, "MEDIUM", null, report.status, orDefault(string(body.get("resolution")), "finish report"), withSnapshotType("REPORT", value), body, value, 200);
        notifyReportFinished(report, actor);
        return value;
    }

    /**
     * 结案后两路通知：举报人收回执，被举报人收警告。
     *
     * <p>只有 {@code RESOLVED}（判定成立）才通知被举报人 —— 忽略（DISMISSED）说明内容没问题，
     * 这时候给他发「你被举报了」属于平白施压，不发。
     */
    private void notifyReportFinished(ReportRecord report, CommunityUser actor) {
        if (notificationDelivery == null) return;
        String kind = "POST".equals(report.targetType) ? "帖子" : "评论";
        boolean resolved = "RESOLVED".equals(report.status);
        String reporterId = report.reporterUserId();

        try {
            if (reporterId != null && !reporterId.isBlank()) {
                String verdict = resolved ? "举报成立，内容已按社区规则处理。" : "经核查未发现违规，本次举报不予处理。";
                // 跳转到被举报的那条帖子。评论没有单条详情页，就不给链接 ——
                // 指向不存在的路由比不给链接更糟（点进去 404）。
                String target = "POST".equals(report.targetType) ? "/community/posts/" + report.targetId : null;
                notificationDelivery.deliver(
                        "你的举报已处理",
                        "你举报的" + kind + "已由管理员处理：" + verdict + "处理说明：" + safeText(report.resolution),
                        "COMMUNITY_REPORT_RESULT",
                        "COMMUNITY",
                        report.reportId,
                        target,
                        List.of(reporterId));
            }
        } catch (RuntimeException ignored) {
            // 同上：回执失败不影响结案
        }

        if (!resolved) return;
        try {
            String authorId = targetAuthorUserId(report);
            if (authorId == null || authorId.isBlank()) return;
            // 自己举报自己的内容、或管理员处理自己内容时不重复发
            if (authorId.equals(reporterId) || authorId.equals(actor.userId())) return;
            notificationDelivery.deliver(
                    "你的内容被举报并判定违规",
                    "管理员判定针对你" + kind + "的举报成立，已作出处理。处理说明：" + safeText(report.resolution)
                            + "。请遵守社区规则，再次违规将受到更严格的处罚。",
                    "COMMUNITY_WARNING",
                    "COMMUNITY",
                    report.reportId,
                    "POST".equals(report.targetType) ? "/community/posts/" + report.targetId : "/me/notifications",
                    List.of(authorId));
        } catch (RuntimeException ignored) {
            // 警告发送失败同样不该让结案失败
        }
    }

    private static String safeText(String value) {
        return value == null ? "无" : value;
    }

    synchronized Map<String, Object> createTicket(CommunityUser actor, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        String type = enumBody(body, "type", TICKET_TYPES, "OTHER");
        if ("PENDING_PROFILE".equals(actor.status()) && !Set.of("ACCOUNT_ISSUE", "WHITELIST_ISSUE", "RESOURCE_ISSUE").contains(type)) {
            throw new CommunityException(409, 49022, "pending profile ticket type denied");
        }
        TicketRecord ticket = new TicketRecord();
        ticket.ticketId = "ticket-" + (++idSeq);
        ticket.type = type;
        ticket.title = validateRequiredString(body, "title", 2, 80);
        ticket.status = "WAITING_STAFF";
        ticket.priority = "NORMAL";
        ticket.creator = author(actor, false);
        ticket.relatedObject = safeRelatedObject(body.get("relatedObject"));
        ticket.createdAt = nowIso();
        ticket.updatedAt = nowIso();
        ticket.messages.add(ticketMessage(ticket.ticketId, "USER_REPLY", validateRequiredString(body, "body", 1, 10000), actor, attachments(body)));
        tickets.put(ticket.ticketId, ticket);
        audit(actor, "COMMUNITY_TICKET", ticket.ticketId, "COMMUNITY_TICKET_CREATED", "LOW", null, ticket.status, "create ticket");
        Map<String, Object> value = ticketView(ticket, false);
        persist(request, actor, "community.ticket.create", "COMMUNITY_TICKET_CREATED", "COMMUNITY_TICKET", ticket.ticketId, "LOW", null, ticket.status, "create ticket", withSnapshotType("TICKET", value), body, value, 201);
        return value;
    }

    Map<String, Object> myTickets(CommunityUser actor, Map<String, String> query) {
        int page = page(query);
        int pageSize = pageSize(query);
        String status = enumQuery(query, "status", TICKET_STATUSES);
        List<Map<String, Object>> rows = tickets.values().stream()
                .filter(ticket -> ticket.creatorUserId().equals(actor.userId()))
                .filter(ticket -> status == null || status.equals(ticket.status))
                .sorted(Comparator.comparing((TicketRecord ticket) -> ticket.createdAt).reversed())
                .map(ticket -> ticketView(ticket, false))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    Map<String, Object> myTicket(CommunityUser actor, String ticketId) {
        TicketRecord ticket = requireTicket(ticketId);
        requireOwner(actor, ticket.creatorUserId(), 49005);
        return ticketView(ticket, false);
    }

    synchronized Map<String, Object> appendTicket(CommunityUser actor, String ticketId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        TicketRecord ticket = requireTicket(ticketId);
        requireOwner(actor, ticket.creatorUserId(), 49005);
        if (!Set.of("OPEN", "WAITING_USER", "WAITING_STAFF").contains(ticket.status)) throw new CommunityException(409, 49015, "ticket state denied");
        ticket.messages.add(ticketMessage(ticket.ticketId, "USER_REPLY", validateRequiredString(body, "body", 1, 10000), actor, attachments(body)));
        ticket.status = "WAITING_STAFF";
        ticket.updatedAt = nowIso();
        ticket.lastReplyAt = nowIso();
        audit(actor, "COMMUNITY_TICKET", ticket.ticketId, "COMMUNITY_TICKET_USER_REPLIED", "LOW", null, ticket.status, "append ticket");
        Map<String, Object> value = ticketView(ticket, false);
        persist(request, actor, "community.ticket.user-reply", "COMMUNITY_TICKET_USER_REPLIED", "COMMUNITY_TICKET", ticket.ticketId, "LOW", null, ticket.status, "append ticket", withSnapshotType("TICKET", value), body, value, 200);
        return value;
    }

    synchronized Map<String, Object> closeTicket(CommunityUser actor, String ticketId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 200);
        TicketRecord ticket = requireTicket(ticketId);
        requireOwner(actor, ticket.creatorUserId(), 49005);
        ticket.status = "CLOSED";
        ticket.closedAt = nowIso();
        ticket.updatedAt = nowIso();
        audit(actor, "COMMUNITY_TICKET", ticket.ticketId, "COMMUNITY_TICKET_CLOSED", "LOW", null, ticket.status, "close ticket");
        Map<String, Object> value = ticketView(ticket, false);
        persist(request, actor, "community.ticket.close", "COMMUNITY_TICKET_CLOSED", "COMMUNITY_TICKET", ticket.ticketId, "LOW", null, ticket.status, "close ticket", withSnapshotType("TICKET", value), body, value, 200);
        return value;
    }

    Map<String, Object> adminTickets(Map<String, String> query) {
        int page = page(query);
        int pageSize = pageSize(query);
        String status = enumQuery(query, "status", TICKET_STATUSES);
        List<Map<String, Object>> rows = tickets.values().stream()
                .filter(ticket -> status == null || status.equals(ticket.status))
                .sorted(Comparator.comparing((TicketRecord ticket) -> ticket.createdAt).reversed())
                .map(ticket -> ticketView(ticket, true))
                .toList();
        return pageRows(rows, page, pageSize);
    }

    Map<String, Object> adminTicket(String ticketId) {
        return ticketView(requireTicket(ticketId), true);
    }

    synchronized Map<String, Object> assignTicket(CommunityUser actor, String ticketId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 200);
        TicketRecord ticket = requireTicket(ticketId);
        String assignee = string(body.get("assigneeUserId"));
        if (assignee == null) assignee = actor.userId();
        if (actor.roles().contains("HELPER") && !assignee.equals(actor.userId())) throw new CommunityException(403, 42001, "helper assignment denied");
        ticket.assigneeUserId = assignee;
        ticket.status = "WAITING_STAFF";
        ticket.updatedAt = nowIso();
        audit(actor, "COMMUNITY_TICKET", ticket.ticketId, "COMMUNITY_TICKET_ASSIGNED", "MEDIUM", null, ticket.status, "assign ticket");
        Map<String, Object> value = ticketView(ticket, true);
        persist(request, actor, "community.ticket.assign", "COMMUNITY_TICKET_ASSIGNED", "COMMUNITY_TICKET", ticket.ticketId, "MEDIUM", null, ticket.status, "assign ticket", withSnapshotType("TICKET", value), body, value, 200);
        return value;
    }

    synchronized Map<String, Object> replyTicket(CommunityUser actor, String ticketId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        failBeforeWrite(request);
        TicketRecord ticket = requireTicket(ticketId);
        String messageType = enumBody(body, "messageType", Set.of("USER_REPLY", "STAFF_REPLY", "INTERNAL_NOTE", "SYSTEM_EVENT"), "STAFF_REPLY");
        if ("INTERNAL_NOTE".equals(messageType) && actor.roles().contains("HELPER")) throw new CommunityException(403, 42001, "internal note denied");
        ticket.messages.add(ticketMessage(ticket.ticketId, messageType, validateRequiredString(body, "body", 1, 10000), actor, attachments(body)));
        ticket.status = "STAFF_REPLY".equals(messageType) ? "WAITING_USER" : ticket.status;
        ticket.updatedAt = nowIso();
        ticket.lastReplyAt = nowIso();
        audit(actor, "COMMUNITY_TICKET", ticket.ticketId, "COMMUNITY_TICKET_STAFF_REPLIED", "MEDIUM", null, ticket.status, "reply ticket");
        Map<String, Object> value = ticketView(ticket, true);
        persist(request, actor, "community.ticket.staff-reply", "COMMUNITY_TICKET_STAFF_REPLIED", "COMMUNITY_TICKET", ticket.ticketId, "MEDIUM", null, ticket.status, "reply ticket", withSnapshotType("TICKET", value), body, value, 201);
        return value;
    }

    synchronized Map<String, Object> ticketStatus(CommunityUser actor, String ticketId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        TicketRecord ticket = requireTicket(ticketId);
        String status = enumBody(body, "status", TICKET_STATUSES, null);
        if (!ticketTransitionAllowed(actor, ticket.status, status)) throw new CommunityException(409, 49015, "ticket state denied");
        ticket.status = status;
        if ("RESOLVED".equals(status)) ticket.resolvedAt = nowIso();
        if ("CLOSED".equals(status)) ticket.closedAt = nowIso();
        ticket.updatedAt = nowIso();
        audit(actor, "COMMUNITY_TICKET", ticket.ticketId, "COMMUNITY_TICKET_STATUS_CHANGED", "MEDIUM", null, ticket.status, "ticket status");
        Map<String, Object> value = ticketView(ticket, true);
        persist(request, actor, "community.ticket.status", "COMMUNITY_TICKET_STATUS_CHANGED", "COMMUNITY_TICKET", ticket.ticketId, "MEDIUM", null, ticket.status, "ticket status", withSnapshotType("TICKET", value), body, value, 200);
        return value;
    }

    synchronized Map<String, Object> createPenalty(CommunityUser actor, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        validateRequiredString(body, "publicReason", 1, 200);
        if (!"CREATE_COMMUNITY_PENALTY".equals(string(body.get("confirmText")))) throw new CommunityException(403, 42003, "missing confirmation");
        failBeforeWrite(request);
        PenaltyRecord penalty = new PenaltyRecord();
        penalty.penaltyId = "penalty-" + (++idSeq);
        penalty.targetUserId = validateRequiredString(body, "targetUserId", 1, 80);
        // 2026-12-17：targetMemberId 必须是请求里明确给的，不再由服务端按 targetUserId 拼接。
        // profile 已装配且目标已建档时还要与真实成员编号一致，不一致按字段校验失败处理。
        penalty.targetMemberId = validateRequiredString(body, "targetMemberId", 1, 80);
        if (memberStatusLookup != null) {
            java.util.Optional<cn.beiming.core.MemberStatusLookup.MemberStatus> found =
                    memberStatusLookup.statusOf(penalty.targetUserId);
            if (found.isPresent() && !found.get().memberId().equals(penalty.targetMemberId)) {
                throw new CommunityException(400, 40001, "targetMemberId mismatch");
            }
        }
        penalty.type = enumBody(body, "type", PENALTY_TYPES, "WARNING");
        penalty.status = "ACTIVE";
        penalty.publicReason = string(body.get("publicReason"));
        penalty.reason = string(body.get("reason"));
        penalty.startsAt = nowIso();
        penalty.expiresAt = string(body.get("expiresAt"));
        penalty.createdBy = actor.userId();
        penalty.createdAt = nowIso();
        penalty.updatedAt = nowIso();
        penalties.put(penalty.penaltyId, penalty);
        audit(actor, "COMMUNITY_PENALTY", penalty.penaltyId, "COMMUNITY_PENALTY_CREATED", "HIGH", null, penalty.status, "create penalty");
        Map<String, Object> value = penaltyView(penalty);
        persist(request, actor, "community.penalty.create", "COMMUNITY_PENALTY_CREATED", "COMMUNITY_PENALTY", penalty.penaltyId, "HIGH", null, penalty.status, "create penalty", withSnapshotType("PENALTY", value), body, value, 201);
        return value;
    }

    synchronized Map<String, Object> updatePenalty(CommunityUser actor, String penaltyId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        PenaltyRecord penalty = requirePenalty(penaltyId);
        if (!"ACTIVE".equals(penalty.status)) throw new CommunityException(409, 49016, "penalty state denied");
        if (body.containsKey("publicReason")) penalty.publicReason = validateRequiredString(body, "publicReason", 1, 200);
        if (body.containsKey("expiresAt")) penalty.expiresAt = string(body.get("expiresAt"));
        penalty.updatedAt = nowIso();
        audit(actor, "COMMUNITY_PENALTY", penalty.penaltyId, "COMMUNITY_PENALTY_UPDATED", "HIGH", null, penalty.status, "update penalty");
        Map<String, Object> value = penaltyView(penalty);
        persist(request, actor, "community.penalty.update", "COMMUNITY_PENALTY_UPDATED", "COMMUNITY_PENALTY", penalty.penaltyId, "HIGH", null, penalty.status, "update penalty", withSnapshotType("PENALTY", value), body, value, 200);
        return value;
    }

    synchronized Map<String, Object> revokePenalty(CommunityUser actor, String penaltyId, Map<String, Object> body, HttpServletRequest request) {
        validateIdempotencyKey(body);
        validateReason(body, 500);
        validateRequiredString(body, "publicReason", 1, 200);
        if (!"REVOKE_COMMUNITY_PENALTY".equals(string(body.get("confirmText")))) throw new CommunityException(403, 42003, "missing confirmation");
        failBeforeWrite(request);
        PenaltyRecord penalty = requirePenalty(penaltyId);
        if (!Set.of("ACTIVE", "EXPIRED").contains(penalty.status)) throw new CommunityException(409, 49016, "penalty state denied");
        penalty.status = "REVOKED";
        penalty.revokedBy = actor.userId();
        penalty.revokedAt = nowIso();
        penalty.revokeReason = string(body.get("publicReason"));
        penalty.updatedAt = nowIso();
        audit(actor, "COMMUNITY_PENALTY", penalty.penaltyId, "COMMUNITY_PENALTY_REVOKED", "HIGH", null, penalty.status, "revoke penalty");
        Map<String, Object> value = penaltyView(penalty);
        persist(request, actor, "community.penalty.revoke", "COMMUNITY_PENALTY_REVOKED", "COMMUNITY_PENALTY", penalty.penaltyId, "HIGH", null, penalty.status, "revoke penalty", withSnapshotType("PENALTY", value), body, value, 200);
        return value;
    }

    Map<String, Object> auditLogs(Map<String, String> query) {
        int page = page(query);
        int pageSize = pageSize(query);
        sort(query, Set.of("createdAt_desc", "createdAt_asc"), "createdAt_desc");
        validateTimeRange(query);
        String result = enumQuery(query, "result", Set.of("SUCCESS", "FAILED"));
        String action = query.get("action");
        List<Map<String, Object>> rows = audits.stream()
                .filter(audit -> result == null || result.equals(audit.get("result")))
                .filter(audit -> action == null || action.equals(audit.get("action")))
                .sorted(Comparator.comparing((Map<String, Object> audit) -> Objects.toString(audit.get("createdAt"))).reversed())
                .toList();
        return pageRows(rows, page, pageSize);
    }

    /**
     * 审核轨迹：从库里读跨重启仍在的处置记录。
     *
     * <p>内存 audits 只服务 /admin/audit-logs 那种「本次运行内」的调试视角；
     * 管理台要回答的是「上周谁把这篇下线了」，重启就清零的账答不了。
     *
     * <p>afterState 是 jsonb 原样文本，前端拿它取标题；这里不解析，
     * 免得后端为了拼一个展示字符串去理解每个模块的快照结构。
     */
    Map<String, Object> moderationHistory(Map<String, String> query) {
        int page = page(query);
        int pageSize = pageSize(query);
        long total = persistence.countModerationAudits();
        List<Map<String, Object>> items = persistence.loadModerationAudits(pageSize, (page - 1) * pageSize);
        return linkedMap(
                "items", items,
                "total", total,
                "page", page,
                "pageSize", pageSize,
                "hasMore", (long) page * pageSize < total);
    }

    Map<String, Object> opsSummary(CommunityUser actor) {
        Map<String, Object> summary = linkedMap(
                "service", "community",
                "port", 8132,
                "legacyPort", 8112,
                "storageMode", "IN_MEMORY",
                "authMode", actor.authMode(),
                "actorUserId", actor.userId(),
                "profileMode", "TEST_STUB",
                "notificationMode", "TEST_STUB",
                "contentMode", "TEST_STUB",
                "resourceMode", "TEST_STUB",
                "attendanceMode", "SKIPPED",
                "testControlsEnabled", testControls.enabled(),
                "boardsTotal", boards.size(),
                "postsTotal", posts.size(),
                "pendingReviewPostsTotal", posts.values().stream().filter(post -> "PENDING_REVIEW".equals(post.status)).count(),
                "commentsTotal", comments.size(),
                "openReportsTotal", reports.values().stream().filter(report -> "OPEN".equals(report.status)).count(),
                "openTicketsTotal", tickets.values().stream().filter(ticket -> Set.of("OPEN", "WAITING_STAFF", "WAITING_USER").contains(ticket.status)).count(),
                "activePenaltiesTotal", penalties.values().stream().filter(penalty -> "ACTIVE".equals(penalty.status)).count(),
                "pollsOpenTotal", polls.values().stream().filter(poll -> "OPEN".equals(poll.status)).count(),
                "auditsTotal", audits.size(),
                "idempotencyRecordsTotal", idempotency.size(),
                "lastAuditAt", audits.isEmpty() ? null : audits.get(audits.size() - 1).get("createdAt"),
                "productionGaps", List.of("P1_IN_MEMORY_STORAGE", "P1_AUTH_STUB", "P1_PROFILE_STUB", "P1_NOTIFICATION_STUB", "P1_CONTENT_STUB", "P1_RESOURCE_STUB", "ATTENDANCE_CONTRIBUTION_NOT_CONNECTED", "TEST_CONTROLS_DISABLED_OUTSIDE_TEST")
        );
        summary.putAll(persistence.counts());
        return summary;
    }

    private List<Map<String, Object>> publicPostRows(Map<String, String> query, int page, int pageSize, boolean pinnedFirst) {
        String boardId = query.get("boardId");
        String type = enumQuery(query, "type", POST_TYPES);
        String keyword = lower(query.get("keyword"));
        // 2026-12-03：前端 PostListPage 一直在传 tag，后端从来没读，点话题等于没筛。
        // 归一化口径与话题聚合一致（去 #、去空白、小写），否则「#公告」和「公告」会筛不到一起。
        String tagNorm = normalizeTopic(query.get("tag"));
        return posts.values().stream()
                .filter(post -> "APPROVED".equals(post.status))
                .filter(post -> boardId == null || boardId.equals(post.boardId))
                .filter(post -> type == null || type.equals(post.type))
                .filter(post -> tagNorm.isEmpty() || post.tags.stream().anyMatch(t -> normalizeTopic(t).equals(tagNorm)))
                .filter(post -> keyword == null || post.title.toLowerCase().contains(keyword) || post.body.toLowerCase().contains(keyword))
                .sorted(pinnedFirst ? postListOrder() : createdAtDesc())
                .map(post -> postView(post, false))
                .toList();
    }

    /**
     * 列表顺序：置顶帖永远排最前。前端 PostListPage 按 pinned 字段切「置顶」分组，
     * 后端顺序必须与之一致，否则分组会把普通帖夹在置顶帖中间。
     * 置顶组内部按 pinned_at 倒序（最近置顶的靠前），时间再相同才退回 created_at 倒序，保证稳定。
     */
    private Comparator<PostRecord> postListOrder() {
        return Comparator
                .comparing((PostRecord post) -> post.pinned).reversed()
                .thenComparing(post -> post.pinned ? Objects.toString(post.pinnedAt, "") : "", Comparator.reverseOrder())
                .thenComparing(post -> Objects.toString(post.createdAt, ""), Comparator.reverseOrder());
    }

    private Comparator<PostRecord> createdAtDesc() {
        return Comparator.comparing((PostRecord post) -> Objects.toString(post.createdAt, ""), Comparator.reverseOrder());
    }

    private BoardRecord requireBoard(String boardId) {
        BoardRecord board = boards.get(boardId);
        if (board == null) throw new CommunityException(404, 49000, "board not found");
        return board;
    }

    private BoardRecord requirePublicBoard(String boardId) {
        BoardRecord board = requireBoard(boardId);
        if (!"ACTIVE".equals(board.status) || !"PUBLIC".equals(board.visibility)) throw new CommunityException(404, 49000, "board not found");
        return board;
    }

    private PostRecord requirePost(String postId) {
        PostRecord post = posts.get(postId);
        if (post == null) throw new CommunityException(404, 49001, "post not found");
        return post;
    }

    private PostRecord requireVisiblePost(String postId) {
        PostRecord post = requirePost(postId);
        if (!"APPROVED".equals(post.status)) throw new CommunityException(404, 49001, "post not visible");
        return post;
    }

    private CommentRecord requireComment(String commentId) {
        CommentRecord comment = comments.get(commentId);
        if (comment == null) throw new CommunityException(404, 49002, "comment not found");
        return comment;
    }

    private PollRecord requirePoll(String pollId) {
        PollRecord poll = polls.get(pollId);
        if (poll == null) throw new CommunityException(404, 49003, "poll not found");
        return poll;
    }

    private ReportRecord requireReport(String reportId) {
        ReportRecord report = reports.get(reportId);
        if (report == null) throw new CommunityException(404, 49004, "report not found");
        return report;
    }

    private TicketRecord requireTicket(String ticketId) {
        TicketRecord ticket = tickets.get(ticketId);
        if (ticket == null) throw new CommunityException(404, 49005, "ticket not found");
        return ticket;
    }

    private PenaltyRecord requirePenalty(String penaltyId) {
        PenaltyRecord penalty = penalties.get(penaltyId);
        if (penalty == null) throw new CommunityException(404, 49006, "penalty not found");
        return penalty;
    }

    private void ensureCanWritePost(CommunityUser actor) {
        if ("PENDING_PROFILE".equals(actor.status())) throw new CommunityException(409, 49022, "pending profile cannot post");
        if (hasActivePenalty(actor.userId(), Set.of("BAN", "POST_RESTRICTED"))) throw new CommunityException(409, 49022, "post restricted");
    }

    /** 两次提交的最小间隔；<=0 关闭（测试里用）。 */
    void setPostIntervalSeconds(long seconds) {
        this.postIntervalMillis = Math.max(0L, seconds) * 1000L;
    }

    /**
     * 已发布帖子的可编辑窗口；<=0 关闭（等价于「发出去就锁死」，是改动前的行为）。
     * 测试里按需要设成 0 或很大。
     */
    void setPostEditWindowHours(long hours) {
        this.postEditWindowMillis = Math.max(0L, hours) * 60L * 60L * 1000L;
    }

    /**
     * 发帖限频：同一人两次「提交」之间至少隔 {@code postIntervalMillis}。
     *
     * <p>只查不记 —— 记录留给 {@link #markPostSubmitted}，在真正成功之后调用。
     * 这样命中违规被 400 拒掉的一次不占额度，用户改完错字能马上再发。
     *
     * <p>用 429/42902：429 是「请求太频繁」的标准语义，前端按状态码就能识别；
     * 42901 已被「今天的视频额度」占用，不混用。
     */
    private void ensurePostInterval(CommunityUser actor) {
        if (postIntervalMillis <= 0) return;
        Long last = lastSubmitAt.get(actor.userId());
        if (last == null) return;
        long elapsed = System.currentTimeMillis() - last;
        if (elapsed < postIntervalMillis) {
            long waitSeconds = Math.max(1L, (postIntervalMillis - elapsed + 999) / 1000);
            throw new CommunityException(429, 42902, "发帖太频繁了，请等 " + waitSeconds + " 秒后再试");
        }
    }

    private void markPostSubmitted(CommunityUser actor) {
        if (postIntervalMillis > 0) lastSubmitAt.put(actor.userId(), System.currentTimeMillis());
    }

    private void ensureCanComment(CommunityUser actor) {
        if (hasActivePenalty(actor.userId(), Set.of("BAN", "MUTE"))) throw new CommunityException(409, 49022, "comment restricted");
    }

    private boolean hasActivePenalty(String userId, Set<String> types) {
        return penalties.values().stream().anyMatch(penalty -> userId.equals(penalty.targetUserId) && "ACTIVE".equals(penalty.status) && types.contains(penalty.type));
    }

    private String accessFingerprint(HttpServletRequest request) {
        if (request == null) return "unknown";
        String forwarded = string(request.getHeader("X-Forwarded-For"));
        String ip = forwarded == null || forwarded.isBlank() ? request.getRemoteAddr() : forwarded.split(",")[0].trim();
        String userAgent = string(request.getHeader("User-Agent"));
        return Objects.toString(ip, "unknown") + ":" + Objects.toString(userAgent, "unknown");
    }

    private void ensurePollEligible(CommunityUser actor, PollRecord poll) {
        if ("STAFF_ONLY".equals(poll.eligibleVisibility) && !isStaff(actor)) throw new CommunityException(403, 42001, "poll staff only");
        if ("PENDING_PROFILE".equals(actor.status())) throw new CommunityException(409, 49020, "poll eligibility denied");
    }

    private boolean isStaff(CommunityUser actor) {
        return actor.roles().stream().anyMatch(Set.of("HELPER", "ADMIN", "OWNER")::contains);
    }

    private void ensurePollWithinWindow(PollRecord poll) {
        Instant now = Instant.parse(nowIso());
        if (poll.opensAt != null && now.isBefore(Instant.parse(poll.opensAt))) throw new CommunityException(409, 49020, "poll not opened");
        if (poll.closesAt != null && !now.isBefore(Instant.parse(poll.closesAt))) throw new CommunityException(409, 49020, "poll closed");
    }

    private void validatePollWindow(String opensAt, String closesAt) {
        if (opensAt != null && closesAt != null && !Instant.parse(closesAt).isAfter(Instant.parse(opensAt))) {
            throw new CommunityException(400, 40001, "invalid poll window");
        }
    }

    private String optionalInstant(Map<String, Object> body, String field) {
        String value = string(body.get(field));
        if (value == null || value.isBlank()) return null;
        try {
            Instant.parse(value);
            return value;
        } catch (DateTimeParseException exception) {
            throw new CommunityException(400, 40001, "invalid " + field);
        }
    }

    private List<String> evidenceLinks(Map<String, Object> body) {
        List<String> links = looseStringList(body, "evidenceLinks", 0, 10, 500);
        for (String link : links) {
            if (!safeLink(link)) throw new CommunityException(400, 40001, "invalid evidence link");
        }
        return links;
    }

    private List<Map<String, Object>> attachments(Map<String, Object> body) {
        Object raw = body.get("attachments");
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list) || list.size() > 5) throw new CommunityException(400, 40001, "invalid attachments");
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) throw new CommunityException(400, 40001, "invalid attachment");
            String attachmentId = requiredObjectString(map, "attachmentId", 1, 80);
            String name = requiredObjectString(map, "name", 1, 120);
            String url = requiredObjectString(map, "url", 1, 500);
            if (!safeInternalLink(url)) throw new CommunityException(400, 40001, "invalid attachment url");
            result.add(linkedMap("attachmentId", attachmentId, "name", name, "url", url));
        }
        return result;
    }

    private Map<String, Object> safeRelatedObject(Object raw) {
        if (raw == null) return null;
        if (!(raw instanceof Map<?, ?> map)) throw new CommunityException(400, 40001, "invalid related object");
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : List.of("type", "id", "targetId", "title", "summary", "sourceModule")) {
            Object value = map.get(key);
            if (value != null) result.put(key, Objects.toString(value));
        }
        return result.isEmpty() ? null : result;
    }

    private String requiredObjectString(Map<?, ?> map, String field, int min, int max) {
        Object raw = map.get(field);
        String value = raw == null ? null : raw.toString();
        if (value == null || value.isBlank() || value.length() < min || value.length() > max) {
            throw new CommunityException(400, 40001, "invalid " + field);
        }
        return value;
    }

    private boolean safeLink(String link) {
        return link != null && !link.isBlank() && (link.startsWith("http://") || link.startsWith("https://") || safeInternalLink(link));
    }

    private boolean safeInternalLink(String link) {
        return link != null && link.startsWith("/") && !link.startsWith("//") && !link.contains("\\");
    }

    private boolean ticketTransitionAllowed(CommunityUser actor, String current, String target) {
        if ("ARCHIVED".equals(target)) return "CLOSED".equals(current) && actor.roles().stream().anyMatch(Set.of("ADMIN", "OWNER")::contains);
        if ("ARCHIVED".equals(current) || "CLOSED".equals(current)) return false;
        if ("RESOLVED".equals(current)) return "CLOSED".equals(target);
        return Set.of("WAITING_STAFF", "WAITING_USER", "RESOLVED", "CLOSED").contains(target);
    }

    private Map<String, Object> boardView(BoardRecord board) {
        // 2026-12-03：一次遍历同时拿「已发布帖数」和「最新一帖」。
        // 以前只有计数，板块列表拿不到最新帖标题，前端只好对每个板块再请求一次详情
        // （N 个板块 = 1+N 个请求）。这里多带上 latestPostId/Title/At，前端就不必再问。
        // 取的是时间最新的已发布帖，不受置顶影响 —— 「最新」就是最新。
        long approvedPosts = 0;
        PostRecord latest = null;
        for (PostRecord post : posts.values()) {
            if (!board.boardId.equals(post.boardId) || !"APPROVED".equals(post.status)) continue;
            approvedPosts++;
            if (latest == null) { latest = post; continue; }
            String a = post.createdAt == null ? "" : post.createdAt;
            String b = latest.createdAt == null ? "" : latest.createdAt;
            if (a.compareTo(b) > 0) latest = post;
        }
        return linkedMap(
                "boardId", board.boardId,
                "slug", board.slug,
                "name", board.name,
                "description", board.description,
                "visibility", board.visibility,
                "status", board.status,
                "allowedPostTypes", board.allowedPostTypes,
                "tags", board.tags,
                "sortOrder", board.sortOrder,
                "postCount", approvedPosts,
                "latestPostId", latest == null ? null : latest.postId,
                "latestPostTitle", latest == null ? null : latest.title,
                "latestPostAt", latest == null ? null : latest.createdAt,
                "lastPostAt", board.lastPostAt,
                "createdAt", board.createdAt,
                "updatedAt", board.updatedAt,
                "archivedAt", board.archivedAt
        );
    }

    private Map<String, Object> postView(PostRecord post, boolean admin) {
        Map<String, Object> view = linkedMap(
                "postId", post.postId,
                "boardId", post.boardId,
                "type", post.type,
                "title", post.title,
                "summary", post.summary,
                "body", post.body,
                "tags", post.tags,
                "status", post.status,
                "pinned", post.pinned,
                "pinnedAt", post.pinnedAt,
                "author", post.author,
                "linkedContentSnapshot", post.linkedContentSnapshot,
                "linkedResourceSnapshot", post.linkedResourceSnapshot,
                "pollId", post.pollId,
                "commentCount", comments.values().stream().filter(comment -> post.postId.equals(comment.postId) && "APPROVED".equals(comment.status)).count(),
                "likeCount", post.likeCount,
                "favoriteCount", post.favoriteCount,
                "viewCount", post.viewCount,
                "acceptedCommentId", post.acceptedCommentId,
                "lastCommentAt", post.lastCommentAt,
                "submittedAt", post.submittedAt,
                "reviewedAt", post.reviewedAt,
                "reviewComment", post.reviewComment,
                "notificationStatus", post.notificationStatus,
                "createdAt", post.createdAt,
                "updatedAt", post.updatedAt,
                "offlineAt", post.offlineAt,
                "archivedAt", post.archivedAt,
                "deletedAt", post.deletedAt
        );
        // 前端要判断「这条帖子还能不能点编辑」以及「要不要显示已编辑」。
        // 都从既有字段推导，不加数据库列。
        view.put("edited", post.editedAt != null);
        view.put("editedAt", post.editedAt);
        view.put("editDeadline", editDeadline(post));
        if (admin) {
            view.put("reviewerUserId", post.reviewerUserId);
            view.put("notificationFailure", post.notificationFailure);
        }
        return view;
    }

    private Map<String, Object> commentView(CommentRecord comment, boolean admin) {
        Map<String, Object> view = linkedMap(
                "commentId", comment.commentId,
                "postId", comment.postId,
                "parentCommentId", comment.parentCommentId,
                "body", comment.body,
                "status", comment.status,
                "author", comment.author,
                "likeCount", comment.likeCount,
                "isAcceptedAnswer", comment.isAcceptedAnswer,
                "submittedAt", comment.submittedAt,
                "reviewedAt", comment.reviewedAt,
                "reviewComment", comment.reviewComment,
                "createdAt", comment.createdAt,
                "updatedAt", comment.updatedAt,
                "deletedAt", comment.deletedAt
        );
        return view;
    }

    private Map<String, Object> pollView(PollRecord poll) {
        return pollView(poll, null);
    }

    /**
     * 持久化 / 审计用的完整视图：票数一律完整，不按谁在看裁剪。
     * 库里的快照要是被裁剪过的，重启回读后票数就少了 —— 数据坏了查不出来。
     */
    private Map<String, Object> pollSnapshotView(PollRecord poll) {
        Map<String, Object> view = pollView(poll, null);
        // pollView(poll, null) 已经走的是「无阅者」分支：hasVoted=false，
        // 若 resultsVisibility=AFTER_VOTE 且还 OPEN，票数会被 null 掉。快照不能这样。
        List<Map<String, Object>> options = new ArrayList<>();
        for (PollOption option : poll.options) {
            Map<String, Object> optionView = linkedMap("optionId", option.optionId,
                    "label", option.label, "description", option.description, "imageUrl", option.imageUrl);
            optionView.put("voteCount", option.voteCount);
            options.add(optionView);
        }
        view.put("options", options);
        view.put("voteCount", poll.voteCount);
        return view;
    }

    /**
     * 2026-12-09：带阅者版本的投票视图。
     *
     * 两件事必须按阅者身份算，不能笼统返回：
     * 1. `myOptions` / `hasVoted` —— 刷新后要知道自己选了哪几项（原来只记「投过没」）。
     * 2. 结果可见性 —— `AFTER_VOTE` 时，没投票的人看不到票数，否则大家看你投哪边票多就跟着投，
     *    投票就失去了意义。`ALWAYS` 或已 CLOSED 则一律公开。
     *
     * 注意票数**只藏 count 不藏选项本身**：连选项都不给，前端就没法渲染投票按钮了。
     */
    private Map<String, Object> pollView(PollRecord poll, CommunityUser viewer) {
        List<String> myOptions = viewer == null ? List.of()
                : pollVotes.getOrDefault(viewer.userId() + ":" + poll.pollId, List.of());
        boolean hasVoted = !myOptions.isEmpty();
        boolean closed = !"OPEN".equals(poll.status);
        // 三档：ALWAYS 一直公开；AFTER_VOTE 投过就公开（防没投的人跟风）；
        // CLOSED_ONLY 连投过的人也要等到结束（防所有人中途被票数带节奏）。
        boolean revealCounts = closed
                || "ALWAYS".equals(poll.resultsVisibility)
                || ("AFTER_VOTE".equals(poll.resultsVisibility) && hasVoted);

        List<Map<String, Object>> options = new ArrayList<>();
        for (PollOption option : poll.options) {
            Map<String, Object> optionView = linkedMap("optionId", option.optionId,
                    "label", option.label, "description", option.description, "imageUrl", option.imageUrl);
            // 未到公开时机时给 null，而不是 0 —— 0 会被读成「这项没人投」，
            // null 才是「还不知道」，前端据 null 显示「投票后可见」。
            optionView.put("voteCount", revealCounts ? option.voteCount : null);
            options.add(optionView);
        }
        Map<String, Object> view = linkedMap(
                "pollId", poll.pollId,
                "postId", poll.postId,
                "title", poll.title,
                "description", poll.description,
                "status", poll.status,
                "options", options,
                "multipleChoice", poll.multipleChoice,
                "minChoices", poll.minChoices,
                "maxChoices", poll.maxChoices,
                "eligibleVisibility", poll.eligibleVisibility,
                "anonymousResult", poll.anonymousResult,
                "resultsVisibility", poll.resultsVisibility,
                "coverImages", poll.coverImages,
                "allowOther", poll.allowOther,
                "voteCount", revealCounts ? poll.voteCount : null,
                "hasVoted", hasVoted,
                "myOptions", myOptions,
                "opensAt", poll.opensAt,
                "closesAt", poll.closesAt,
                "createdAt", poll.createdAt,
                "updatedAt", poll.updatedAt
        );
        return view;
    }

    private Map<String, Object> reportView(ReportRecord report, boolean admin) {
        Map<String, Object> view = linkedMap(
                "reportId", report.reportId,
                "targetType", report.targetType,
                "targetId", report.targetId,
                "reasonType", report.reasonType,
                "description", report.description,
                "evidenceLinks", report.evidenceLinks,
                "status", report.status,
                "reporter", admin ? report.reporter : null,
                "resolution", report.resolution,
                "notificationStatus", report.notificationStatus,
                "createdAt", report.createdAt,
                "updatedAt", report.updatedAt,
                "resolvedAt", report.resolvedAt
        );
        if (admin) {
            view.put("assigneeUserId", report.assigneeUserId);
            view.put("linkedPenaltyId", report.linkedPenaltyId);
        }
        return view;
    }

    private Map<String, Object> ticketView(TicketRecord ticket, boolean admin) {
        List<Map<String, Object>> visibleMessages = ticket.messages.stream()
                .filter(message -> admin || !"INTERNAL_NOTE".equals(message.messageType))
                .map(message -> linkedMap(
                        "messageId", message.messageId,
                        "ticketId", message.ticketId,
                        "messageType", message.messageType,
                        "body", message.body,
                        "author", message.author,
                        "attachments", message.attachments,
                        "createdAt", message.createdAt))
                .toList();
        Map<String, Object> view = linkedMap(
                "ticketId", ticket.ticketId,
                "type", ticket.type,
                "title", ticket.title,
                "status", ticket.status,
                "priority", ticket.priority,
                "creator", ticket.creator,
                "relatedObject", ticket.relatedObject,
                "messages", visibleMessages,
                "lastReplyAt", ticket.lastReplyAt,
                "resolvedAt", ticket.resolvedAt,
                "closedAt", ticket.closedAt,
                "createdAt", ticket.createdAt,
                "updatedAt", ticket.updatedAt
        );
        if (admin) view.put("assigneeUserId", ticket.assigneeUserId);
        return view;
    }

    private Map<String, Object> penaltyView(PenaltyRecord penalty) {
        return linkedMap(
                "penaltyId", penalty.penaltyId,
                "targetUserId", penalty.targetUserId,
                "targetMemberId", penalty.targetMemberId,
                "type", penalty.type,
                "status", penalty.status,
                "reason", penalty.reason,
                "publicReason", penalty.publicReason,
                "evidenceReportId", penalty.evidenceReportId,
                "relatedPostId", penalty.relatedPostId,
                "relatedCommentId", penalty.relatedCommentId,
                "startsAt", penalty.startsAt,
                "expiresAt", penalty.expiresAt,
                "createdBy", penalty.createdBy,
                "revokedBy", penalty.revokedBy,
                "revokedAt", penalty.revokedAt,
                "revokeReason", penalty.revokeReason,
                "createdAt", penalty.createdAt,
                "updatedAt", penalty.updatedAt
        );
    }

    /**
     * 作者显示名：优先真名，实在没有才退回 userId（2026-12-14）。
     *
     * <p>踩过的坑：`resolveRealSession` 在 displayName 为空时直接拿 userId 顶替，
     * 于是 `displayNameSnapshot` 落库落成 `usr_xxx`，帖子/工单里作者就显示成一串 ID。
     * 现在多兜一层 `AccountDisplayNameHolder`（读 `auth_users.display_name`，那是权威来源），
     * 只有连它都查不到时才用 userId。
     */
    private String resolvedDisplayName(CommunityUser user) {
        String name = user.displayName();
        boolean looksLikeId = name == null || name.isBlank() || name.equals(user.userId());
        if (!looksLikeId) return name;
        String real = cn.beiming.core.AccountDisplayNameHolder.displayNameOf(user.userId());
        if (real != null && !real.isBlank()) return real;
        return name;
    }
    /**
     * 作者快照（2026-12-17 收口）。此前 memberId 拼 `"member-" + userId`、
     * minecraftIdSnapshot 拼 `userId + "_mc"`，都是按账号编出来的假值。
     * 现在取 profile 的真实成员编号 / 档案状态与 auth 的真实 Minecraft 绑定；
     * 查不到（未建档 / 未绑定 / 切片上下文未装配）就如实给 null，不再编造。
     */
    private Map<String, Object> author(CommunityUser user, boolean stale) {
        String memberId = null;
        String memberStatus = "PENDING_PROFILE".equals(user.status()) ? "PENDING_PROFILE" : "ACTIVE";
        if (memberStatusLookup != null) {
            java.util.Optional<cn.beiming.core.MemberStatusLookup.MemberStatus> found =
                    memberStatusLookup.statusOf(user.userId());
            if (found.isPresent()) {
                memberId = found.get().memberId();
                memberStatus = found.get().status();
            } else {
                memberStatus = "PENDING_PROFILE";
            }
        }
        String minecraftId = null;
        if (userSnapshotLookup != null) {
            minecraftId = userSnapshotLookup.findByUserId(user.userId())
                    .map(cn.beiming.core.AuthUserSnapshotLookup.Snapshot::minecraftId)
                    .orElse(null);
        }
        return linkedMap(
                "userId", user.userId(),
                "memberId", memberId,
                "displayNameSnapshot", resolvedDisplayName(user),
                "avatarUrlSnapshot", null,
                "memberGroupSnapshot", user.roles().contains("HELPER") ? "staff" : "default",
                "memberStatusSnapshot", memberStatus,
                "minecraftIdSnapshot", minecraftId,
                "profileSnapshotStale", stale
        );
    }

    private TicketMessageRecord ticketMessage(String ticketId, String messageType, String body, CommunityUser actor, List<Map<String, Object>> attachments) {
        TicketMessageRecord message = new TicketMessageRecord();
        message.messageId = "ticket-message-" + (++idSeq);
        message.ticketId = ticketId;
        message.messageType = messageType;
        message.body = body;
        message.author = actor == null ? null : author(actor, false);
        message.attachments = attachments;
        message.createdAt = nowIso();
        return message;
    }

    private List<PollOption> pollOptions(Map<String, Object> body) {
        Object raw = body.get("options");
        if (!(raw instanceof List<?> list) || list.size() < 2 || list.size() > 10) throw new CommunityException(400, 40001, "invalid options");
        List<PollOption> options = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) throw new CommunityException(400, 40001, "invalid option");
            PollOption option = new PollOption();
            option.optionId = "option-" + (++idSeq);
            option.label = Objects.toString(map.get("label"), "");
            if (option.label.isBlank() || option.label.length() > 80) throw new CommunityException(400, 40001, "invalid option label");
            option.description = string(map.get("description"));
            option.imageUrl = string(map.get("imageUrl"));
            options.add(option);
        }
        return options;
    }

    /**
     * 投票封面图，最多 6 张。
     * 只收非空短字符串 —— 这个值会原样进 options_payload 旁边的 jsonb，
     * 不做收窄的话调用方塞什么结构都能存进去，回读时前端拿到 object 会炸。
     */
    private List<String> coverImageList(Map<String, Object> body) {
        List<String> images = new ArrayList<>();
        Object raw = body.get("coverImages");
        if (!(raw instanceof List<?> list)) return images;
        for (Object item : list) {
            String url = item instanceof String s ? s.trim() : "";
            if (url.isEmpty() || url.length() > 500) continue;
            images.add(url);
            if (images.size() >= 6) break;
        }
        return images;
    }

    private Map<String, Object> linkedContent(Map<String, Object> body) {
        String id = string(body.get("linkedContentId"));
        if (id == null) return null;
        return linkedMap("contentId", id, "title", "关联内容", "slug", "linked-content", "publicStatus", "APPROVED", "linkedContentSnapshotStale", false);
    }

    private Map<String, Object> linkedResource(Map<String, Object> body) {
        String id = string(body.get("linkedResourceId"));
        if (id == null) return null;
        return linkedMap("resourceId", id, "title", "关联资源", "slug", "linked-resource", "version", "1.0.0", "publicStatus", "APPROVED", "linkedResourceSnapshotStale", false);
    }

    private void failLinked(Map<String, Object> body, HttpServletRequest request) {
        if (body.containsKey("linkedContentId")) {
            switch (testHeader(request, "X-Test-Content-Mode")) {
                case "unavailable" -> throw new CommunityException(502, 49230, "content unavailable");
                case "timeout" -> throw new CommunityException(504, 49231, "content timeout");
                case "bad-schema" -> throw new CommunityException(502, 49232, "content incompatible");
                default -> {
                }
            }
        }
        if (body.containsKey("linkedResourceId")) {
            switch (testHeader(request, "X-Test-Resource-Mode")) {
                case "unavailable" -> throw new CommunityException(502, 49240, "resource unavailable");
                case "timeout" -> throw new CommunityException(504, 49241, "resource timeout");
                case "bad-schema" -> throw new CommunityException(502, 49242, "resource incompatible");
                default -> {
                }
            }
        }
    }

    private void failProfile(HttpServletRequest request) {
        switch (testHeader(request, "X-Test-Profile-Mode")) {
            case "unavailable" -> throw new CommunityException(502, 49210, "profile unavailable");
            case "timeout" -> throw new CommunityException(504, 49211, "profile timeout");
            case "bad-schema" -> throw new CommunityException(502, 49212, "profile incompatible");
            default -> {
            }
        }
    }

    private String notificationStatus(HttpServletRequest request) {
        return notificationFailure(request) == null ? "DELIVERED" : "FAILED";
    }

    private Map<String, Object> notificationFailure(HttpServletRequest request) {
        return switch (testHeader(request, "X-Test-Notification-Mode")) {
            case "unavailable" -> linkedMap("status", "FAILED", "failureCode", "49220", "failureType", "UNAVAILABLE", "failureReason", "notification unavailable", "failedAt", nowIso());
            case "timeout" -> linkedMap("status", "FAILED", "failureCode", "49221", "failureType", "TIMEOUT", "failureReason", "notification timeout", "failedAt", nowIso());
            case "bad-schema" -> linkedMap("status", "FAILED", "failureCode", "49222", "failureType", "BAD_SCHEMA", "failureReason", "notification response incompatible", "failedAt", nowIso());
            default -> null;
        };
    }

    private void auditNotificationFailure(CommunityUser actor, String targetType, String targetId, Map<String, Object> failure) {
        if (failure != null) audit(actor, targetType, targetId, "COMMUNITY_NOTIFICATION_FAILED", "LOW", null, "FAILED", Objects.toString(failure.get("failureType")) + ":" + failure.get("failureCode"));
    }

    private void audit(CommunityUser actor, String targetType, String targetId, String action, String risk, String beforeState, String afterState, String reason) {
        audits.add(linkedMap(
                "id", "audit-" + (++idSeq),
                "requestId", CommunityController.requestId(),
                "actorUserId", actor == null ? null : actor.userId(),
                "actorRole", actor == null ? null : actor.roles().stream().findFirst().orElse("USER"),
                "actorPermissions", List.of(),
                "sourceIp", "127.0.0.1",
                "targetType", targetType,
                "targetId", targetId,
                "action", action,
                "riskLevel", risk,
                "reason", reason,
                "paramsSummary", "summary",
                "beforeState", beforeState,
                "afterState", afterState,
                "result", "SUCCESS",
                "failureReason", null,
                "createdAt", nowIso()
        ));
    }

    private void persist(HttpServletRequest request, CommunityUser actor, String scope, String action, String targetType, String targetId, String risk, String beforeState, String afterState, String reason, Map<String, Object> snapshot, Map<String, Object> body, Map<String, Object> responseBody, int responseCode) {
        persistence.persistWrite(request, actor.userId(), actor.roles().stream().findFirst().orElse("USER"), scope, action, targetType, targetId, risk,
                beforeState, afterState, reason, idempotencyKey(body), canonical(body), snapshot, responseBody, responseCode);
    }

    private Map<String, Object> withSnapshotType(String type, Map<String, Object> value) {
        Map<String, Object> snapshot = new LinkedHashMap<>(value);
        snapshot.put("snapshotType", type);
        return snapshot;
    }

    private Map<String, Object> reactionSnapshot(String targetType, String targetId, CommunityUser actor, boolean active) {
        return linkedMap("snapshotType", "REACTION", "targetType", targetType, "targetId", targetId, "actorUserId", actor.userId(), "active", active);
    }

    private Map<String, Object> favoriteSnapshot(String postId, CommunityUser actor, boolean active) {
        return linkedMap("snapshotType", "FAVORITE", "postId", postId, "actorUserId", actor.userId(), "active", active);
    }

    private Map<String, Object> pollVoteSnapshot(String pollId, CommunityUser actor, List<String> optionIds) {
        return linkedMap("snapshotType", "POLL_VOTE", "pollId", pollId, "actorUserId", actor.userId(), "optionIds", optionIds);
    }

    private void failBeforeWrite(HttpServletRequest request) {
        if ("true".equals(testHeader(request, "X-Test-Fail-Audit"))) throw new CommunityException(500, 54001, "community audit failed");
        if ("true".equals(testHeader(request, "X-Test-Fail-Store"))) throw new CommunityException(500, 54002, "community state failed");
    }

    private void failReaction(HttpServletRequest request) {
        if ("true".equals(testHeader(request, "X-Test-Fail-Reaction"))) throw new CommunityException(500, 54003, "community reaction failed");
    }

    private String testHeader(HttpServletRequest request, String name) {
        return testControls.enabled() && request != null ? Objects.toString(request.getHeader(name), "") : "";
    }

    private int page(Map<String, String> query) {
        return intQuery(query, "page", 1, 1, Integer.MAX_VALUE, 40002);
    }

    private int pageSize(Map<String, String> query) {
        return intQuery(query, "pageSize", 20, 1, 100, 40002);
    }

    private int intQuery(Map<String, String> query, String key, int fallback, int min, int max, int code) {
        if (!query.containsKey(key)) return fallback;
        try {
            int value = Integer.parseInt(query.get(key));
            if (value < min || value > max) throw new CommunityException(400, code, "invalid number");
            return value;
        } catch (NumberFormatException ex) {
            throw new CommunityException(400, code, "invalid number");
        }
    }

    private String sort(Map<String, String> query, Set<String> allowed, String fallback) {
        String value = query.getOrDefault("sort", fallback);
        if (!allowed.contains(value)) throw new CommunityException(400, 40003, "invalid sort");
        return value;
    }

    private String enumQuery(Map<String, String> query, String key, Set<String> allowed) {
        if (!query.containsKey(key)) return null;
        String value = query.get(key);
        if (!allowed.contains(value)) throw new CommunityException(400, 40001, "invalid " + key);
        return value;
    }

    private String enumBody(Map<String, Object> body, String field, Set<String> allowed, String fallback) {
        String value = string(body.get(field));
        if (value == null) {
            if (fallback == null) throw new CommunityException(400, 40001, "invalid " + field);
            return fallback;
        }
        if (!allowed.contains(value)) throw new CommunityException(400, 40001, "invalid " + field);
        return value;
    }

    private String validateSlug(Map<String, Object> body) {
        String value = validateRequiredString(body, "slug", 2, 60);
        if (!value.matches("[a-z0-9-]+")) throw new CommunityException(400, 40001, "invalid slug");
        return value;
    }

    private String stringRequired(Map<String, Object> body, String field) {
        return validateRequiredString(body, field, 1, 120);
    }

    private void validateReason(Map<String, Object> body, int max) {
        validateRequiredString(body, "reason", 1, max);
    }

    private void validateIdempotencyKey(Map<String, Object> body) {
        if (!body.containsKey("idempotencyKey")) return;
        String value = string(body.get("idempotencyKey"));
        if (value == null || value.length() < 8 || value.length() > 80) throw new CommunityException(400, 40001, "invalid idempotency key");
    }

    private String idempotencyKey(Map<String, Object> body) {
        Object value = body.get("idempotencyKey");
        return value == null ? null : value.toString();
    }

    private IdempotencyRecord replay(String actorId, String operation, Map<String, Object> body) {
        String key = idempotencyKey(body);
        if (key == null) return null;
        IdempotencyRecord existing = idempotency.get(actorId + ":" + operation + ":" + key);
        if (existing != null && !existing.fingerprint().equals(canonical(body))) throw new CommunityException(409, 49017, "idempotency conflict");
        return existing;
    }

    private void remember(String actorId, String operation, Map<String, Object> body, Map<String, Object> value) {
        String key = idempotencyKey(body);
        if (key != null) idempotency.put(actorId + ":" + operation + ":" + key, new IdempotencyRecord(canonical(body), value));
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

    private int countPrefix(Set<String> values, String suffix) {
        return (int) values.stream().filter(value -> value.endsWith(suffix)).count();
    }

    private void requireOwner(CommunityUser actor, String ownerUserId, int code) {
        if (!actor.userId().equals(ownerUserId)) throw new CommunityException(404, code, "not found");
    }

    private void validateTimeRange(Map<String, String> query) {
        try {
            Instant from = query.containsKey("from") ? Instant.parse(query.get("from")) : null;
            Instant to = query.containsKey("to") ? Instant.parse(query.get("to")) : null;
            if (from != null && to != null && from.isAfter(to)) throw new CommunityException(400, 40001, "invalid time range");
        } catch (DateTimeParseException ex) {
            throw new CommunityException(400, 40001, "invalid time");
        }
    }

    private List<String> stringList(Map<String, Object> body, String field, Set<String> allowed, int min, int max) {
        List<String> values = looseStringList(body, field, min, max, 80);
        for (String value : values) {
            if (!allowed.contains(value)) throw new CommunityException(400, 40001, "invalid " + field);
        }
        return values;
    }

    /**
     * 启动回读：把库里已有的社区状态读回内存。
     *
     * <p>此前 {@link CommunityPersistence} 只有写方法、一个 load 都没有：接口 200、库里有行、
     * 审计也写了，但后端一重启 {@code CommunityStore} 的内存集合全空，板块/帖子/评论/工单/处罚
     * 静默消失，无异常无告警。与 auth、exam、whitelist、attendance 是同一个「假持久化」形态（第五例）。
     *
     * <p><b>覆盖而非合并</b>：库里那份是运维的真实状态，包含「已归档 / 已删除」这类决定，
     * 合并会让已删除的记录复活。读回为空（内存模式、或空库首次启动）就什么都不做，
     * 保持初始状态连同 {@link #seedBoard()} 的默认板块。
     *
     * <p>回读后必须重建派生索引并推进 {@code idSeq}——否则重启后新建的 {@code board-1001}
     * 会撞库里已有的同号主键（whitelist、attendance 都踩过这个坑）。
     */
    synchronized void hydrate() {
        List<Map<String, Object>> storedBoards = persistence.loadBoards();
        if (storedBoards != null && !storedBoards.isEmpty()) {
            Map<String, BoardRecord> loaded = new LinkedHashMap<>();
            for (Map<String, Object> row : storedBoards) {
                BoardRecord board = boardFromRow(row);
                if (board != null) loaded.put(board.boardId, board);
            }
            if (!loaded.isEmpty()) {
                boards.clear();
                boards.putAll(loaded);
            }
        }

        List<Map<String, Object>> storedPosts = persistence.loadPosts();
        if (storedPosts != null && !storedPosts.isEmpty()) {
            Map<String, PostRecord> loaded = new LinkedHashMap<>();
            for (Map<String, Object> row : storedPosts) {
                PostRecord post = postFromRow(row);
                if (post != null) loaded.put(post.postId, post);
            }
            if (!loaded.isEmpty()) {
                posts.clear();
                posts.putAll(loaded);
            }
        }

        List<Map<String, Object>> storedComments = persistence.loadComments();
        if (storedComments != null && !storedComments.isEmpty()) {
            Map<String, CommentRecord> loaded = new LinkedHashMap<>();
            for (Map<String, Object> row : storedComments) {
                CommentRecord comment = commentFromRow(row);
                if (comment != null) loaded.put(comment.commentId, comment);
            }
            if (!loaded.isEmpty()) {
                comments.clear();
                comments.putAll(loaded);
            }
        }

        // 互动三类：重建去重键集合。不重建的话重启后「重复点赞」会被判成首次，
        // 「取消点赞」也找不到记录，计数会越点越多。
        List<Map<String, Object>> storedReactions = persistence.loadReactions();
        if (storedReactions != null && !storedReactions.isEmpty()) {
            postLikes.clear();
            commentLikes.clear();
            for (Map<String, Object> row : storedReactions) {
                String targetType = text(row, "targetType");
                String targetId = text(row, "targetId");
                String actorUserId = text(row, "actorUserId");
                if (targetType == null || targetId == null || actorUserId == null) continue;
                if (!truthy(row.get("active"))) continue;
                if ("POST".equals(targetType)) postLikes.add(actorUserId + ":POST:" + targetId);
                else if ("COMMENT".equals(targetType)) commentLikes.add(actorUserId + ":COMMENT:" + targetId);
            }
        }

        List<Map<String, Object>> storedFavorites = persistence.loadFavorites();
        if (storedFavorites != null && !storedFavorites.isEmpty()) {
            favorites.clear();
            for (Map<String, Object> row : storedFavorites) {
                String postId = text(row, "postId");
                String actorUserId = text(row, "actorUserId");
                if (postId == null || actorUserId == null) continue;
                if (!truthy(row.get("active"))) continue;
                favorites.add(actorUserId + ":POST:" + postId);
            }
        }

        List<Map<String, Object>> storedPollVotes = persistence.loadPollVotes();
        if (storedPollVotes != null && !storedPollVotes.isEmpty()) {
            pollVotes.clear();
            for (Map<String, Object> row : storedPollVotes) {
                String pollId = text(row, "pollId");
                String actorUserId = text(row, "actorUserId");
                if (pollId == null || actorUserId == null) continue;
                // option_ids 是 jsonb 文本数组，jsonMapList 会把字符串元素包成 __value。
                List<String> chosen = new ArrayList<>();
                for (Map<String, Object> item : jsonMapList(row.get("optionIds"))) {
                    String optionId = text(item, "__value");
                    if (optionId != null) chosen.add(optionId);
                }
                pollVotes.put(actorUserId + ":" + pollId, chosen);
            }
        }

        List<Map<String, Object>> storedPolls = persistence.loadPolls();
        if (storedPolls != null && !storedPolls.isEmpty()) {
            Map<String, PollRecord> loaded = new LinkedHashMap<>();
            for (Map<String, Object> row : storedPolls) {
                PollRecord poll = pollFromRow(row);
                if (poll != null) loaded.put(poll.pollId, poll);
            }
            if (!loaded.isEmpty()) {
                polls.clear();
                polls.putAll(loaded);
            }
        }

        List<Map<String, Object>> storedReports = persistence.loadReports();
        if (storedReports != null && !storedReports.isEmpty()) {
            Map<String, ReportRecord> loaded = new LinkedHashMap<>();
            for (Map<String, Object> row : storedReports) {
                ReportRecord report = reportFromRow(row);
                if (report != null) loaded.put(report.reportId, report);
            }
            if (!loaded.isEmpty()) {
                reports.clear();
                reports.putAll(loaded);
            }
        }

        List<Map<String, Object>> storedTickets = persistence.loadTickets();
        if (storedTickets != null && !storedTickets.isEmpty()) {
            Map<String, TicketRecord> loaded = new LinkedHashMap<>();
            for (Map<String, Object> row : storedTickets) {
                TicketRecord ticket = ticketFromRow(row);
                if (ticket != null) loaded.put(ticket.ticketId, ticket);
            }
            if (!loaded.isEmpty()) {
                tickets.clear();
                tickets.putAll(loaded);
            }
        }

        // 工单消息按 ticketId 归集回各自的 TicketRecord.messages —— 消息不在 tickets 表里，
        // 漏了这步重启后所有工单都会变成「没有对话记录」。
        List<Map<String, Object>> storedMessages = persistence.loadTicketMessages();
        if (storedMessages != null && !storedMessages.isEmpty()) {
            for (Map<String, Object> row : storedMessages) {
                String ticketId = text(row, "ticketId");
                if (ticketId == null) continue;
                TicketRecord ticket = tickets.get(ticketId);
                if (ticket == null) continue;
                TicketMessageRecord message = ticketMessageFromRow(row);
                if (message != null && ticket.messages.stream().noneMatch(existing -> Objects.equals(existing.messageId, message.messageId))) {
                    ticket.messages.add(message);
                }
            }
            for (TicketRecord ticket : tickets.values()) {
                ticket.messages.sort(Comparator.comparing(message -> message.createdAt == null ? "" : message.createdAt));
            }
        }

        List<Map<String, Object>> storedPenalties = persistence.loadPenalties();
        if (storedPenalties != null && !storedPenalties.isEmpty()) {
            Map<String, PenaltyRecord> loaded = new LinkedHashMap<>();
            for (Map<String, Object> row : storedPenalties) {
                PenaltyRecord penalty = penaltyFromRow(row);
                if (penalty != null) loaded.put(penalty.penaltyId, penalty);
            }
            if (!loaded.isEmpty()) {
                penalties.clear();
                penalties.putAll(loaded);
            }
        }

        advanceIdSeq();
    }

    /**
     * 把所有 {@code xxx-<n>} 形式标识里最大的 n 抬到 {@code idSeq} 之上，
     * 保证重启后新建记录不会撞库里已有的同号主键。解析不出来的忽略即可。
     */
    private void advanceIdSeq() {
        int max = idSeq;
        for (String id : boards.keySet()) max = Math.max(max, numericSuffix(id));
        for (String id : posts.keySet()) max = Math.max(max, numericSuffix(id));
        for (String id : comments.keySet()) max = Math.max(max, numericSuffix(id));
        for (String id : polls.keySet()) max = Math.max(max, numericSuffix(id));
        for (String id : reports.keySet()) max = Math.max(max, numericSuffix(id));
        for (String id : tickets.keySet()) max = Math.max(max, numericSuffix(id));
        for (String id : penalties.keySet()) max = Math.max(max, numericSuffix(id));
        idSeq = max;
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

    /**
     * 清空内存态回到初始（仅同包可见，供测试建立干净基线）。
     *
     * <p>有了 {@link #hydrate()} 之后，「删库」不再等于「内存也空」——启动时已把库读进内存。
     * 测试若只用 SQL 删库、不重置内存，就会在幽灵数据上继续跑。生产路径不会调用它。
     */
    synchronized void reset() {
        boards.clear();
        posts.clear();
        comments.clear();
        polls.clear();
        reports.clear();
        tickets.clear();
        penalties.clear();
        idempotency.clear();
        postLikes.clear();
        commentLikes.clear();
        favorites.clear();
        pollVotes.clear();
        postViewFingerprints.clear();
        audits.clear();
        idSeq = 1000;
    }

    /** 测试用：内存快照，断言回读时必须看它，不能走 HTTP（HTTP 会被内存响应模型冒充成持久化）。 */
    Map<String, BoardRecord> boardsSnapshot() {
        return boards;
    }

    Map<String, PostRecord> postsSnapshot() {
        return posts;
    }

    Map<String, CommentRecord> commentsSnapshot() {
        return comments;
    }

    Map<String, PollRecord> pollsSnapshot() {
        return polls;
    }

    Map<String, ReportRecord> reportsSnapshot() {
        return reports;
    }

    Map<String, TicketRecord> ticketsSnapshot() {
        return tickets;
    }

    Map<String, PenaltyRecord> penaltiesSnapshot() {
        return penalties;
    }

    Set<String> postLikesSnapshot() {
        return postLikes;
    }

    Set<String> commentLikesSnapshot() {
        return commentLikes;
    }

    Set<String> favoritesSnapshot() {
        return favorites;
    }

    Map<String, List<String>> pollVotesSnapshot() {
        return pollVotes;
    }

    int currentIdSeq() {
        return idSeq;
    }

    // ── 行 → 记录对象 ──────────────────────────────────────────────────────

    private BoardRecord boardFromRow(Map<String, Object> row) {
        String boardId = text(row, "boardId");
        if (boardId == null) return null;
        BoardRecord board = new BoardRecord();
        board.boardId = boardId;
        board.slug = text(row, "slug");
        board.name = text(row, "name");
        board.description = text(row, "description");
        board.visibility = text(row, "visibility");
        board.status = text(row, "status");
        board.allowedPostTypes = new ArrayList<>(stringList(row.get("allowedPostTypes")));
        board.tags = new ArrayList<>(stringList(row.get("tags")));
        board.sortOrder = intValue(row.get("sortOrder"), 0);
        board.lastPostAt = iso(row.get("lastPostAt"));
        board.createdAt = iso(row.get("createdAt"));
        board.updatedAt = iso(row.get("updatedAt"));
        board.archivedAt = iso(row.get("archivedAt"));
        return board;
    }

    private PostRecord postFromRow(Map<String, Object> row) {
        String postId = text(row, "postId");
        if (postId == null) return null;
        PostRecord post = new PostRecord();
        post.postId = postId;
        post.boardId = text(row, "boardId");
        post.type = text(row, "type");
        post.title = text(row, "title");
        post.summary = text(row, "summary");
        post.body = text(row, "body");
        post.tags = new ArrayList<>(stringList(row.get("tags")));
        post.status = text(row, "status");
        post.pinned = Boolean.TRUE.equals(row.get("pinned"));
        post.pinnedAt = iso(row.get("pinnedAt"));
        post.author = jsonMap(row.get("authorSnapshot"), text(row, "authorUserId"));
        post.linkedContentSnapshot = jsonMap(row.get("linkedContentSnapshot"), null);
        post.linkedResourceSnapshot = jsonMap(row.get("linkedResourceSnapshot"), null);
        post.pollId = text(row, "pollId");
        post.likeCount = intValue(row.get("likeCount"), 0);
        post.favoriteCount = intValue(row.get("favoriteCount"), 0);
        post.viewCount = intValue(row.get("viewCount"), 0);
        post.acceptedCommentId = text(row, "acceptedCommentId");
        post.lastCommentAt = iso(row.get("lastCommentAt"));
        post.submittedAt = iso(row.get("submittedAt"));
        post.reviewedAt = iso(row.get("reviewedAt"));
        post.reviewerUserId = text(row, "reviewerUserId");
        post.reviewComment = text(row, "reviewComment");
        post.notificationStatus = text(row, "notificationStatus");
        post.notificationFailure = jsonMap(row.get("notificationFailure"), null);
        post.createdAt = iso(row.get("createdAt"));
        post.updatedAt = iso(row.get("updatedAt"));
        post.editedAt = iso(row.get("editedAt"));
        post.offlineAt = iso(row.get("offlineAt"));
        post.archivedAt = iso(row.get("archivedAt"));
        post.deletedAt = iso(row.get("deletedAt"));
        return post;
    }

    private CommentRecord commentFromRow(Map<String, Object> row) {
        String commentId = text(row, "commentId");
        if (commentId == null) return null;
        CommentRecord comment = new CommentRecord();
        comment.commentId = commentId;
        comment.postId = text(row, "postId");
        comment.parentCommentId = text(row, "parentCommentId");
        comment.body = text(row, "body");
        comment.status = text(row, "status");
        comment.author = jsonMap(row.get("authorSnapshot"), text(row, "authorUserId"));
        comment.likeCount = intValue(row.get("likeCount"), 0);
        comment.isAcceptedAnswer = truthy(row.get("isAcceptedAnswer"));
        comment.submittedAt = iso(row.get("submittedAt"));
        comment.reviewedAt = iso(row.get("reviewedAt"));
        comment.reviewComment = text(row, "reviewComment");
        comment.createdAt = iso(row.get("createdAt"));
        comment.updatedAt = iso(row.get("updatedAt"));
        comment.deletedAt = iso(row.get("deletedAt"));
        return comment;
    }

    private PollRecord pollFromRow(Map<String, Object> row) {
        String pollId = text(row, "pollId");
        if (pollId == null) return null;
        PollRecord poll = new PollRecord();
        poll.pollId = pollId;
        poll.postId = text(row, "postId");
        poll.title = text(row, "title");
        poll.description = text(row, "description");
        poll.status = text(row, "status");
        for (Map<String, Object> option : jsonMapList(row.get("options"))) {
            PollOption parsed = new PollOption();
            parsed.optionId = text(option, "optionId");
            parsed.label = text(option, "label");
            parsed.description = text(option, "description");
            parsed.imageUrl = text(option, "imageUrl");
            parsed.voteCount = intValue(option.get("voteCount"), 0);
            poll.options.add(parsed);
        }
        poll.multipleChoice = truthy(row.get("multipleChoice"));
        poll.minChoices = intValue(row.get("minChoices"), 1);
        poll.maxChoices = intValue(row.get("maxChoices"), 1);
        poll.eligibleVisibility = text(row, "eligibleVisibility");
        poll.anonymousResult = truthy(row.get("anonymousResult"));
        String resultsVisibility = text(row, "resultsVisibility");
        poll.resultsVisibility = resultsVisibility == null ? "AFTER_VOTE" : resultsVisibility;
        for (String cover : stringList(row.get("coverImages"))) poll.coverImages.add(cover);
        poll.allowOther = truthy(row.get("allowOther"));
        poll.voteCount = intValue(row.get("voteCount"), 0);
        poll.opensAt = iso(row.get("opensAt"));
        poll.closesAt = iso(row.get("closesAt"));
        poll.createdAt = iso(row.get("createdAt"));
        poll.updatedAt = iso(row.get("updatedAt"));
        return poll;
    }

    private ReportRecord reportFromRow(Map<String, Object> row) {
        String reportId = text(row, "reportId");
        if (reportId == null) return null;
        ReportRecord report = new ReportRecord();
        report.reportId = reportId;
        report.targetType = text(row, "targetType");
        report.targetId = text(row, "targetId");
        report.reasonType = text(row, "reasonType");
        report.description = text(row, "description");
        report.evidenceLinks = new ArrayList<>(stringList(row.get("evidenceLinks")));
        report.status = text(row, "status");
        report.reporter = jsonMap(row.get("reporterSnapshot"), text(row, "reporterUserId"));
        report.assigneeUserId = text(row, "assigneeUserId");
        report.resolution = text(row, "resolution");
        report.linkedPenaltyId = text(row, "linkedPenaltyId");
        report.notificationStatus = text(row, "notificationStatus");
        report.createdAt = iso(row.get("createdAt"));
        report.updatedAt = iso(row.get("updatedAt"));
        report.resolvedAt = iso(row.get("resolvedAt"));
        return report;
    }

    private TicketRecord ticketFromRow(Map<String, Object> row) {
        String ticketId = text(row, "ticketId");
        if (ticketId == null) return null;
        TicketRecord ticket = new TicketRecord();
        ticket.ticketId = ticketId;
        ticket.type = text(row, "type");
        ticket.title = text(row, "title");
        ticket.status = text(row, "status");
        ticket.priority = text(row, "priority");
        ticket.creator = jsonMap(row.get("creatorSnapshot"), text(row, "creatorUserId"));
        ticket.assigneeUserId = text(row, "assigneeUserId");
        ticket.relatedObject = jsonMap(row.get("relatedObject"), null);
        ticket.lastReplyAt = iso(row.get("lastReplyAt"));
        ticket.resolvedAt = iso(row.get("resolvedAt"));
        ticket.closedAt = iso(row.get("closedAt"));
        ticket.createdAt = iso(row.get("createdAt"));
        ticket.updatedAt = iso(row.get("updatedAt"));
        return ticket;
    }

    private TicketMessageRecord ticketMessageFromRow(Map<String, Object> row) {
        String messageId = text(row, "messageId");
        if (messageId == null) return null;
        TicketMessageRecord message = new TicketMessageRecord();
        message.messageId = messageId;
        message.ticketId = text(row, "ticketId");
        message.messageType = text(row, "messageType");
        message.body = text(row, "body");
        message.author = jsonMap(row.get("authorSnapshot"), text(row, "authorUserId"));
        message.attachments = jsonMapList(row.get("attachments"));
        message.createdAt = iso(row.get("createdAt"));
        return message;
    }

    private PenaltyRecord penaltyFromRow(Map<String, Object> row) {
        String penaltyId = text(row, "penaltyId");
        if (penaltyId == null) return null;
        PenaltyRecord penalty = new PenaltyRecord();
        penalty.penaltyId = penaltyId;
        penalty.targetUserId = text(row, "targetUserId");
        penalty.targetMemberId = text(row, "targetMemberId");
        penalty.type = text(row, "type");
        penalty.status = text(row, "status");
        penalty.reason = text(row, "reason");
        penalty.publicReason = text(row, "publicReason");
        penalty.evidenceReportId = text(row, "evidenceReportId");
        penalty.relatedPostId = text(row, "relatedPostId");
        penalty.relatedCommentId = text(row, "relatedCommentId");
        penalty.startsAt = iso(row.get("startsAt"));
        penalty.expiresAt = iso(row.get("expiresAt"));
        penalty.createdBy = text(row, "createdBy");
        penalty.revokedBy = text(row, "revokedBy");
        penalty.revokedAt = iso(row.get("revokedAt"));
        penalty.revokeReason = text(row, "revokeReason");
        penalty.createdAt = iso(row.get("createdAt"));
        penalty.updatedAt = iso(row.get("updatedAt"));
        return penalty;
    }

    private static String text(Map<String, Object> row, String key) {
        if (row == null) return null;
        Object value = row.get(key);
        return value == null ? null : value.toString();
    }

    private static int intValue(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        if (value == null) return fallback;
        try {
            return Integer.parseInt(value.toString());
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private static boolean truthy(Object value) {
        if (value instanceof Boolean bool) return bool;
        if (value == null) return false;
        if (value instanceof Number number) return number.intValue() != 0;
        return Boolean.parseBoolean(value.toString());
    }

    /**
     * 统一把时间列转成与内存记录同构的 ISO-8601 字符串。
     * 库里是 timestamptz，驱动可能给 OffsetDateTime / Timestamp / String，三种都要接住。
     */
    private static String iso(Object value) {
        if (value == null) return null;
        if (value instanceof java.time.OffsetDateTime odt) return odt.toInstant().toString();
        if (value instanceof java.time.Instant instant) return instant.toString();
        if (value instanceof java.sql.Timestamp timestamp) return timestamp.toInstant().toString();
        if (value instanceof java.time.LocalDateTime local) return local.atOffset(java.time.ZoneOffset.UTC).toInstant().toString();
        String raw = value.toString();
        return raw.isBlank() || "null".equals(raw) ? null : raw;
    }

    /** jsonb 字符串数组列（tags / allowedPostTypes / evidenceLinks）读回。 */
    private static List<String> stringList(Object value) {
        List<String> result = new ArrayList<>();
        if (value == null) return result;
        String raw = value.toString().trim();
        if (raw.isEmpty() || "null".equals(raw)) return result;
        try {
            com.fasterxml.jackson.databind.JsonNode node = JSON.readTree(raw);
            if (node.isArray()) {
                for (com.fasterxml.jackson.databind.JsonNode element : node) {
                    if (element.isNull()) continue;
                    if (element.isTextual()) result.add(element.asText());
                    else result.add(element.asText(""));
                }
                return result;
            }
            if (node.isTextual()) {
                result.add(node.asText());
                return result;
            }
        } catch (Exception ignored) {
            // 不是 JSON 就当作单个值（内存模式可能直接传 List<String>）
        }
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof String textValue) result.add(textValue);
            }
        }
        return result;
    }

    /** jsonb 列表列（附件、选项、证据链接）读回。 */
    private static List<Map<String, Object>> jsonMapList(Object value) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (value == null) return result;
        String raw = value.toString().trim();
        if (raw.isEmpty() || "null".equals(raw)) return result;
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = JSON;
            com.fasterxml.jackson.databind.JsonNode node = mapper.readTree(raw);
            if (node.isArray()) {
                for (com.fasterxml.jackson.databind.JsonNode element : node) {
                    if (element.isObject()) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> map = mapper.convertValue(element, Map.class);
                        result.add(map);
                    } else if (element.isTextual()) {
                        result.add(linkedMap("__value", element.asText()));
                    }
                }
            }
        } catch (Exception exception) {
            return result;
        }
        return result;
    }

    /** jsonb 对象列读回；作者类快照缺失时用 fallbackUserId 兜一个最小快照，避免 NPE。 */
    private static Map<String, Object> jsonMap(Object value, String fallbackUserId) {
        if (value != null) {
            String raw = value.toString().trim();
            if (!raw.isEmpty() && !"null".equals(raw)) {
                try {
                    com.fasterxml.jackson.databind.ObjectMapper mapper = JSON;
                    com.fasterxml.jackson.databind.JsonNode node = mapper.readTree(raw);
                    if (node.isObject()) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> map = mapper.convertValue(node, Map.class);
                        return map;
                    }
                } catch (Exception ignored) {
                    // 落到下面的兜底
                }
            }
        }
        if (fallbackUserId == null) return new LinkedHashMap<>();
        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("userId", fallbackUserId);
        return fallback;
    }

    private List<String> looseStringList(Map<String, Object> body, String field, int min, int max, int maxLength) {
        Object raw = body.get(field);
        if (raw == null) {
            if (min == 0) return new ArrayList<>();
            throw new CommunityException(400, 40001, "invalid " + field);
        }
        if (!(raw instanceof List<?> list) || list.size() < min || list.size() > max) throw new CommunityException(400, 40001, "invalid " + field);
        List<String> values = new ArrayList<>();
        for (Object item : list) {
            String value = string(item);
            if (value == null || value.isBlank() || value.length() > maxLength) throw new CommunityException(400, 40001, "invalid " + field);
            values.add(value);
        }
        return values;
    }

    private String validateRequiredString(Map<String, Object> body, String field, int min, int max) {
        String value = string(body.get(field));
        if (value == null || value.isBlank() || value.length() < min || value.length() > max) throw new CommunityException(400, 40001, "invalid " + field);
        return value;
    }

    private String optionalString(Map<String, Object> body, String field, int max) {
        String value = string(body.get(field));
        if (value == null) return null;
        if (value.length() > max) throw new CommunityException(400, 40001, "invalid " + field);
        return value;
    }

    private int intBody(Map<String, Object> body, String field, int fallback) {
        if (!body.containsKey(field)) return fallback;
        Object value = body.get(field);
        if (value instanceof Number number) return number.intValue();
        try {
            return Integer.parseInt(Objects.toString(value));
        } catch (NumberFormatException ex) {
            throw new CommunityException(400, 40001, "invalid " + field);
        }
    }

    private boolean boolBody(Map<String, Object> body, String field, boolean fallback) {
        if (!body.containsKey(field)) return fallback;
        Object value = body.get(field);
        if (value instanceof Boolean bool) return bool;
        return Boolean.parseBoolean(Objects.toString(value));
    }

    private String lower(String value) {
        return value == null || value.isBlank() ? null : value.toLowerCase();
    }

    private static String string(Object value) {
        return value == null ? null : value.toString();
    }

    static Map<String, Object> linkedMap(Object... values) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) map.put(values[i].toString(), values[i + 1]);
        return map;
    }
}

class TestCommunityAuthProvider {
    private final org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> sessionResolver;
    private final org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthUserSnapshotLookup> userSnapshotLookup;

    TestCommunityAuthProvider() {
        this(null, null);
    }

    TestCommunityAuthProvider(org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> sessionResolver) {
        this(sessionResolver, null);
    }

    TestCommunityAuthProvider(org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthSessionResolver> sessionResolver,
                              org.springframework.beans.factory.ObjectProvider<cn.beiming.core.AuthUserSnapshotLookup> userSnapshotLookup) {
        this.sessionResolver = sessionResolver;
        this.userSnapshotLookup = userSnapshotLookup;
    }

    CommunityUser requireUser(String authorization) {
        try {
            var trusted = TrustedGatewayAuth.from(currentRequest());
            if (trusted.isPresent()) {
                TrustedGatewayAuth.Actor actor = trusted.get();
                return new CommunityUser(actor.userId(), actor.userId(), actor.roles(), "ACTIVE", actor.authMode());
            }
        } catch (TrustedGatewayAuth.MalformedContextException exception) {
            throw new CommunityException(502, 49202, "auth incompatible");
        }
        if (authorization == null || authorization.isBlank()) throw new CommunityException(401, 41000, "not logged in");
        if (!authorization.startsWith("Bearer ")) throw new CommunityException(401, 41003, "bad token format");
        String token = authorization.substring("Bearer ".length());
        // 真实登录会话先于测试桩判断会挤掉 owner-token 之类用例，所以放在 switch 之后：
        // 命中不到任何桩 token 时才去问会话解析器。
        CommunityUser real = resolveRealSession(authorization);
        if (real != null) return real;
        return switch (token) {
            case "auth-unavailable-token", "disabled-token", "banned-token", "deleted-token" -> throw new CommunityException(502, 49200, "auth unavailable");
            case "auth-timeout-token" -> throw new CommunityException(504, 49201, "auth timeout");
            case "auth-bad-token" -> throw new CommunityException(502, 49202, "auth incompatible");
            case "owner-token" -> local("owner", "Owner", Set.of("OWNER"), "ACTIVE");
            case "admin-token" -> local("admin", "Admin", Set.of("ADMIN"), "ACTIVE");
            case "helper-token" -> local("helper", "Helper", Set.of("HELPER"), "ACTIVE");
            case "user-token" -> local("user", "User", Set.of("USER"), "ACTIVE");
            case "member-user-1-token" -> local("member-user-1", "Member One", Set.of("USER"), "ACTIVE");
            case "member-user-2-token" -> local("member-user-2", "Member Two", Set.of("USER"), "ACTIVE");
            case "pending-profile-token" -> local("pending-profile", "Pending Profile", Set.of("USER"), "PENDING_PROFILE");
            case "other-token" -> local("other", "Other", Set.of("USER"), "ACTIVE");
            default -> throw new CommunityException(401, 41001, "invalid session");
        };
    }

    CommunityUser requireAny(String authorization, String... roles) {
        CommunityUser user = requireUser(authorization);
        Set<String> allowed = new LinkedHashSet<>(List.of(roles));
        if (user.roles().stream().noneMatch(allowed::contains)) throw new CommunityException(403, 42001, "role permission denied");
        return user;
    }

    private CommunityUser resolveRealSession(String authorization) {
        if (sessionResolver == null) return null;
        cn.beiming.core.AuthSessionResolver resolver = sessionResolver.getIfAvailable();
        if (resolver == null) return null;
        cn.beiming.core.AuthSessionResolver.ResolvedSession resolved = resolver.resolve(authorization);
        if (resolved == null) return null;
        Set<String> roles = new LinkedHashSet<>();
        if (resolved.role() != null && !resolved.role().isBlank()) roles.add(resolved.role());
        // 用真名而不是 userId：displayNameSnapshot 会落库、会在帖子上显示，
        // 拿 userId 顶替就会显示成 usr_ 长串（2026-12-09 花蝉反馈的「作者显示成测试账号」）。
        String displayName = resolved.displayName() == null || resolved.displayName().isBlank()
                ? resolved.userId() : resolved.displayName();
        // 2026-12-17：真实会话的账号状态取自 auth 快照，不再写死 ACTIVE ——
        // 注册后还没建档的账号 auth 状态是 PENDING_PROFILE，必须被 49022 拦住；
        // 建档流程激活账号后它变 ACTIVE 才放行。查不到快照（切片/无 auth 上下文）才退回 ACTIVE。
        String status = "ACTIVE";
        if (userSnapshotLookup != null) {
            cn.beiming.core.AuthUserSnapshotLookup lookup = userSnapshotLookup.getIfAvailable();
            if (lookup != null) {
                status = lookup.findByUserId(resolved.userId())
                        .map(cn.beiming.core.AuthUserSnapshotLookup.Snapshot::status)
                        .orElse("ACTIVE");
            }
        }
        return new CommunityUser(resolved.userId(), displayName, roles, status, "REAL_SESSION");
    }

    private CommunityUser local(String userId, String displayName, Set<String> roles, String status) {
        return new CommunityUser(userId, displayName, roles, status, "TEST_STUB");
    }

    private HttpServletRequest currentRequest() {
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        return attrs == null ? null : attrs.getRequest();
    }
}

record CommunityUser(String userId, String displayName, Set<String> roles, String status, String authMode) {
}

record CommunityTestControls(boolean enabled) {
}

interface CommunityFlowEvidenceRecorder {
    void recordBoardWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);

    void recordPostWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);

    void recordCommentWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);

    void recordReportWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode);
}

class NoopCommunityFlowEvidenceRecorder implements CommunityFlowEvidenceRecorder {
    @Override
    public void recordBoardWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void recordPostWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void recordCommentWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }

    @Override
    public void recordReportWrite(HttpServletRequest request, String action, Map<String, Object> payload, int responseCode) {
    }
}

record IdempotencyRecord(String fingerprint, Map<String, Object> value) {
}

record MutationResult(boolean created, Map<String, Object> value) {
}

class BoardRecord {
    String boardId;
    String slug;
    String name;
    String description;
    String visibility;
    String status;
    List<String> allowedPostTypes = new ArrayList<>();
    List<String> tags = new ArrayList<>();
    int sortOrder;
    String lastPostAt;
    String createdAt;
    String updatedAt;
    String archivedAt;
}

class PostRecord {
    String postId;
    String boardId;
    String type;
    String title;
    String summary;
    String body;
    List<String> tags = new ArrayList<>();
    String status;
    boolean pinned;
    String pinnedAt;
    Map<String, Object> author;
    Map<String, Object> linkedContentSnapshot;
    Map<String, Object> linkedResourceSnapshot;
    String pollId;
    int likeCount;
    int favoriteCount;
    int viewCount;
    String acceptedCommentId;
    String lastCommentAt;
    String submittedAt;
    String reviewedAt;
    String reviewerUserId;
    String reviewComment;
    String notificationStatus;
    Map<String, Object> notificationFailure;
    String createdAt;
    String updatedAt;
    /** 作者编辑过已提交帖子（APPROVED / PENDING_REVIEW）的时刻；别的动作不写。 */
    String editedAt;
    String offlineAt;
    String archivedAt;
    String deletedAt;

    String authorUserId() {
        return Objects.toString(author.get("userId"));
    }
}

class CommentRecord {
    String commentId;
    String postId;
    String parentCommentId;
    String body;
    String status;
    Map<String, Object> author;
    int likeCount;
    boolean isAcceptedAnswer;
    String submittedAt;
    String reviewedAt;
    String reviewComment;
    String createdAt;
    String updatedAt;
    String deletedAt;

    String authorUserId() {
        return Objects.toString(author.get("userId"));
    }
}

class PollRecord {
    String pollId;
    String postId;
    String title;
    String description;
    String status;
    List<PollOption> options = new ArrayList<>();
    boolean multipleChoice;
    int minChoices;
    int maxChoices;
    String eligibleVisibility;
    boolean anonymousResult;
    /**
     * 结果什么时候能看见：ALWAYS = 一直可见；AFTER_VOTE = 投完才可见（默认，防从众）。
     * 2026-12-09 花蝉定的默认值。注意跟 anonymousResult 不是一回事 —— 后者说的是
     * 「不显示是谁投的」，这个说的是「票数什么时候放出来」。
     * 截至这个字段只对 OPEN 状态的投票有意义，CLOSED 之后一律全公开。
     */
    String resultsVisibility = "AFTER_VOTE";
    /** 投票级封面图，多张。选项级配图在 PollOption.imageUrl 上，两者不是一回事。 */
    List<String> coverImages = new ArrayList<>();
    /** 允许投票人自己填一个「其他」；填过且没有同名选项时，会作为新选项并入 options。 */
    boolean allowOther;
    int voteCount;
    String opensAt;
    String closesAt;
    String createdAt;
    String updatedAt;
}

class PollOption {
    String optionId;
    String label;
    String description;
    /** 选项配图。存在 options_payload 这个 jsonb 里，所以不需要单独加列。 */
    String imageUrl;
    int voteCount;
}

class ReportRecord {
    String reportId;
    String targetType;
    String targetId;
    String reasonType;
    String description;
    List<String> evidenceLinks = new ArrayList<>();
    String status;
    Map<String, Object> reporter;
    String assigneeUserId;
    String resolution;
    String linkedPenaltyId;
    String notificationStatus;
    String createdAt;
    String updatedAt;
    String resolvedAt;

    String reporterUserId() {
        return Objects.toString(reporter.get("userId"));
    }
}

class TicketRecord {
    String ticketId;
    String type;
    String title;
    String status;
    String priority;
    Map<String, Object> creator;
    String assigneeUserId;
    Map<String, Object> relatedObject;
    List<TicketMessageRecord> messages = new ArrayList<>();
    String lastReplyAt;
    String resolvedAt;
    String closedAt;
    String createdAt;
    String updatedAt;

    String creatorUserId() {
        return Objects.toString(creator.get("userId"));
    }
}

class TicketMessageRecord {
    String messageId;
    String ticketId;
    String messageType;
    String body;
    Map<String, Object> author;
    List<Map<String, Object>> attachments = List.of();
    String createdAt;
}

class PenaltyRecord {
    String penaltyId;
    String targetUserId;
    String targetMemberId;
    String type;
    String status;
    String reason;
    String publicReason;
    String evidenceReportId;
    String relatedPostId;
    String relatedCommentId;
    String startsAt;
    String expiresAt;
    String createdBy;
    String revokedBy;
    String revokedAt;
    String revokeReason;
    String createdAt;
    String updatedAt;
}

class CommunityException extends RuntimeException {
    final int httpStatus;
    final int code;

    CommunityException(int httpStatus, int code, String message) {
        super(message);
        this.httpStatus = httpStatus;
        this.code = code;
    }
}

@RestControllerAdvice(basePackageClasses = CommunityController.class)
class CommunityExceptionHandler {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(CommunityExceptionHandler.class);

    @ExceptionHandler(CommunityException.class)
    ResponseEntity<Map<String, Object>> handleCommunity(CommunityException ex) {
        return ResponseEntity.status(ex.httpStatus).body(error(ex.code, ex.getMessage()));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<Map<String, Object>> handleNotFound(NoResourceFoundException ex) {
        return ResponseEntity.status(404).body(error(40400, "not found"));
    }

    /**
     * 未预期异常必须落日志。
     *
     * <p>原先只 {@code return 500} 不打日志，线上 500 是哑巴——容器日志里一条线索都没有，
     * 只能靠猜。whitelist 那轮三次 52000 全靠补了这条 {@code LOG.error} 才定位到根因
     * （真实约束冲突在 Flyway 迁移里，内存测试根本碰不到）。同一个错别再犯第二次。
     *
     * <p>响应体仍只返回「community internal error」——堆栈可能含 SQL 和内部字段，
     * 不能出到客户端；但服务端日志要带 requestId 和完整堆栈。
     */
    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex) {
        String requestId = CommunityController.requestId();
        LOG.error("community unhandled exception requestId={} type={} message={}",
                requestId, ex.getClass().getName(), ex.getMessage(), ex);
        return ResponseEntity.status(500).body(error(54000, "community internal error"));
    }

    private Map<String, Object> error(int code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", message);
        body.put("data", null);
        body.put("errors", List.of());
        body.put("requestId", CommunityController.requestId());
        return body;
    }
}

@Configuration
class CommunityRequestIdFilterConfig {
    @Bean
    CommunityRequestIdFilter communityRequestIdFilter() {
        return new CommunityRequestIdFilter();
    }
}

class CommunityRequestIdFilter extends OncePerRequestFilter {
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
