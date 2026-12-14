package cn.beiming.dm;

import cn.beiming.core.AuthSessionResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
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
import java.util.UUID;

/**
 * 站内私信：一对一会话，不做群聊、附件、实时推送与撤回。
 *
 * <p>内存里维护会话/参与人/消息，写操作同步落 Postgres；构造时读回。
 * 鉴权统一走 {@link AuthSessionResolver}，不自己解析令牌。
 */
@RestController
@RequestMapping("/api/v1/messages")
public class DirectMessageModule {

    private static final int MAX_BODY = 2000;
    private static final int MAX_PAGE_SIZE = 100;

    private final AuthSessionResolver sessions;
    private final DmPersistence persistence;
    // 显示名走 core 的静态持有者，不注入任何 bean —— 见 AccountDisplayNameHolder 的注释。
    // 成员号 → 账号 id 同理走 MemberAccountHolder：后序查前序一律持有者，
    // 别试 ObjectProvider（2026-12-14 那次就是栽在这里，容器成环连挂四轮）。

    private final Map<String, DmConversation> conversations = new LinkedHashMap<>();
    private final Map<String, List<DmMessage>> messages = new LinkedHashMap<>();
    private final Map<String, DmParticipant> participants = new LinkedHashMap<>();

    public DirectMessageModule(AuthSessionResolver sessions, DmPersistence persistence) {
        this.sessions = sessions;
        this.persistence = persistence;
        hydrate();
    }

    /** 显示名兜底查询：查不到返回 null，调用方自己决定怎么显示。 */
    private String displayNameOf(String userId) {
        return cn.beiming.core.AccountDisplayNameHolder.displayNameOf(userId);
    }

    /**
     * 把建会话的目标换算成一个**确实存在的**账号 id（2026-12-14）。
     *
     * <p>以前这里只读 {@code targetUserId} 且不校验存在性：随手传个
     * {@code mem_xxx} 也能 200 + created，凭空造出一条双方都不存在的脏会话
     * （当天实测复现过，已清库）。所以两步都要做：
     *
     * <ol>
     *   <li>只给 {@code memberId} 时，先经 {@link cn.beiming.core.MemberAccountHolder}
     *       翻成 {@code userId}；翻不到 = 没有这个成员档案 → 404。</li>
     *   <li>不管哪种入参，最后都用显示名持有者回查一次账号：查不到 = 账号不存在 → 404。
     *       这一步挡的是「瞎编一串 usr_xxx」。回查用显示名而不是新增一个存在性接口，
     *       是因为它已经在 auth 侧接的是 {@code auth_users} 直查，语义正好是「这号还在不在」。</li>
     * </ol>
     *
     * <p>刻意**不**拒绝 {@code PENDING_PROFILE}（还没建档的新账号）：他虽然没有公开主页，
     * 但确实是注册过的真人，拦掉会让「管理员私信新用户」变成不可能。
     */
    private String resolveTarget(String targetUserId, String memberId) {
        String resolved = null;
        if (targetUserId != null && !targetUserId.isBlank()) {
            resolved = targetUserId.trim();
        } else if (memberId != null && !memberId.isBlank()) {
            resolved = cn.beiming.core.MemberAccountHolder.userIdOfMember(memberId.trim())
                    .orElseThrow(() -> new DmException(HttpStatus.NOT_FOUND, 49401, "member not found"));
        }
        if (resolved == null) {
            throw new DmException(HttpStatus.BAD_REQUEST, 40001, "targetUserId or memberId is required");
        }
        if (displayNameOf(resolved) == null) {
            throw new DmException(HttpStatus.NOT_FOUND, 49401, "target user not found");
        }
        return resolved;
    }

    // ── 端点 ──────────────────────────────────────────────────────────────

    @GetMapping("/conversations")
    public ResponseEntity<Map<String, Object>> list(@RequestHeader(value = "Authorization", required = false) String authorization) {
        AuthSessionResolver.ResolvedSession me = require(authorization);
        List<Map<String, Object>> items = new ArrayList<>();
        for (DmConversation conversation : conversations.values()) {
            DmParticipant mine = participants.get(key(conversation.conversationId, me.userId()));
            if (mine == null) continue;
            String peerId = peerOf(conversation.conversationId, me.userId());
            DmParticipant peer = peerId == null ? null : participants.get(key(conversation.conversationId, peerId));
            DmMessage last = lastMessage(conversation.conversationId);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("conversationId", conversation.conversationId);
            row.put("peerUserId", peerId);
            // 名字在后端拼好再下发：前端拿不到按 userId 查人的公开接口
            row.put("peerDisplayName", displayNameOf(peerId));
            row.put("lastMessage", last == null ? null : view(last));
            row.put("unreadCount", unread(conversation.conversationId, me.userId()));
            row.put("blockedByMe", mine.blocked);
            row.put("blockedByPeer", peer != null && peer.blocked);
            row.put("lastMessageAt", conversation.lastMessageAt == null ? null : conversation.lastMessageAt.toString());
            items.add(row);
        }
        items.sort(Comparator.comparing((Map<String, Object> row) -> String.valueOf(row.getOrDefault("lastMessageAt", ""))).reversed());
        return ok(Map.of("items", items, "total", items.size()));
    }

    @PostMapping("/conversations")
    public ResponseEntity<Map<String, Object>> open(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                    @RequestBody(required = false) Map<String, Object> body) {
        AuthSessionResolver.ResolvedSession me = require(authorization);
        // 两种入参：内部主键 targetUserId（usr_xxx），或公开编号 memberId（mem_xxx）。
        // 公开成员详情按隐私契约不下发 userId，前端从成员主页发私信时手里只有 memberId，
        // 所以这里必须能收 —— 但只收「查得到账号」的，见下面的 resolveTarget。
        String target = resolveTarget(text(body, "targetUserId"), text(body, "memberId"));
        if (target.equals(me.userId())) {
            throw new DmException(HttpStatus.BAD_REQUEST, 40001, "cannot message yourself");
        }
        synchronized (this) {
            for (DmConversation conversation : conversations.values()) {
                if (hasParticipants(conversation.conversationId, me.userId(), target)) {
                    return ok(Map.of("conversationId", conversation.conversationId, "created", false));
                }
            }
            String id = "conv-" + UUID.randomUUID();
            Instant now = Instant.now();
            DmConversation conversation = new DmConversation();
            conversation.conversationId = id;
            conversation.createdAt = now;
            conversations.put(id, conversation);
            persistence.insertConversation(conversation);
            addParticipant(id, me.userId(), now);
            addParticipant(id, target, now);
            return ok(Map.of("conversationId", id, "created", true));
        }
    }

    @GetMapping("/conversations/{conversationId}/messages")
    public ResponseEntity<Map<String, Object>> messages(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                        @PathVariable String conversationId,
                                                        @RequestParam(defaultValue = "1") int page,
                                                        @RequestParam(defaultValue = "50") int pageSize) {
        AuthSessionResolver.ResolvedSession me = require(authorization);
        requireParticipant(conversationId, me.userId());
        if (page < 1) throw new DmException(HttpStatus.BAD_REQUEST, 40001, "invalid page");
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) throw new DmException(HttpStatus.BAD_REQUEST, 40001, "invalid page size");
        List<DmMessage> all = messages.getOrDefault(conversationId, List.of()).stream()
                .filter(message -> message.deletedAt == null)
                .sorted(Comparator.comparing(message -> message.createdAt))
                .toList();
        int from = Math.min((page - 1) * pageSize, all.size());
        int to = Math.min(from + pageSize, all.size());
        List<Map<String, Object>> items = all.subList(from, to).stream().map(DirectMessageModule::view).toList();
        return ok(Map.of("items", items, "page", page, "pageSize", pageSize, "total", all.size()));
    }

    @PostMapping("/conversations/{conversationId}/messages")
    public ResponseEntity<Map<String, Object>> send(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                    @PathVariable String conversationId,
                                                    @RequestBody(required = false) Map<String, Object> body) {
        AuthSessionResolver.ResolvedSession me = require(authorization);
        requireParticipant(conversationId, me.userId());
        String peerId = peerOf(conversationId, me.userId());
        DmParticipant peer = peerId == null ? null : participants.get(key(conversationId, peerId));
        DmParticipant mine = participants.get(key(conversationId, me.userId()));
        if (mine != null && mine.blocked) {
            throw new DmException(HttpStatus.CONFLICT, 49501, "you blocked this conversation");
        }
        if (peer != null && peer.blocked) {
            throw new DmException(HttpStatus.CONFLICT, 49502, "you are blocked by the peer");
        }
        String content = text(body, "body");
        if (content == null || content.isBlank() || content.length() > MAX_BODY) {
            throw new DmException(HttpStatus.BAD_REQUEST, 40001, "body must be 1-" + MAX_BODY + " characters");
        }
        synchronized (this) {
            DmMessage message = new DmMessage();
            message.messageId = "msg-" + UUID.randomUUID();
            message.conversationId = conversationId;
            message.senderId = me.userId();
            message.body = content.trim();
            message.createdAt = Instant.now();
            messages.computeIfAbsent(conversationId, ignored -> new ArrayList<>()).add(message);
            DmConversation conversation = conversations.get(conversationId);
            conversation.lastMessageAt = message.createdAt;
            persistence.insertMessage(message);
            persistence.touchConversation(conversation);
            return ok(view(message));
        }
    }

    @PostMapping("/conversations/{conversationId}/read")
    public ResponseEntity<Map<String, Object>> read(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                    @PathVariable String conversationId) {
        AuthSessionResolver.ResolvedSession me = require(authorization);
        requireParticipant(conversationId, me.userId());
        synchronized (this) {
            DmParticipant mine = participants.get(key(conversationId, me.userId()));
            mine.lastReadAt = Instant.now();
            persistence.updateParticipant(mine);
            return ok(Map.of("conversationId", conversationId, "unreadCount", 0));
        }
    }

    @PostMapping("/conversations/{conversationId}/block")
    public ResponseEntity<Map<String, Object>> block(@RequestHeader(value = "Authorization", required = false) String authorization,
                                                     @PathVariable String conversationId,
                                                     @RequestBody(required = false) Map<String, Object> body) {
        AuthSessionResolver.ResolvedSession me = require(authorization);
        requireParticipant(conversationId, me.userId());
        Object raw = body == null ? null : body.get("blocked");
        if (!(raw instanceof Boolean blocked)) {
            throw new DmException(HttpStatus.BAD_REQUEST, 40001, "blocked must be boolean");
        }
        synchronized (this) {
            DmParticipant mine = participants.get(key(conversationId, me.userId()));
            mine.blocked = blocked;
            persistence.updateParticipant(mine);
            return ok(Map.of("conversationId", conversationId, "blocked", blocked));
        }
    }

    @GetMapping("/unread-count")
    public ResponseEntity<Map<String, Object>> unreadCount(@RequestHeader(value = "Authorization", required = false) String authorization) {
        AuthSessionResolver.ResolvedSession me = require(authorization);
        int total = conversations.keySet().stream().mapToInt(id -> unread(id, me.userId())).sum();
        return ok(Map.of("count", total));
    }

    // ── 内部 ──────────────────────────────────────────────────────────────

    private AuthSessionResolver.ResolvedSession require(String authorization) {
        AuthSessionResolver.ResolvedSession session = sessions.resolve(authorization);
        if (session == null) throw new DmException(HttpStatus.UNAUTHORIZED, 41001, "unauthenticated");
        return session;
    }

    private void requireParticipant(String conversationId, String userId) {
        if (!conversations.containsKey(conversationId)) {
            throw new DmException(HttpStatus.NOT_FOUND, 49400, "conversation not found");
        }
        if (!participants.containsKey(key(conversationId, userId))) {
            throw new DmException(HttpStatus.FORBIDDEN, 42001, "not a participant");
        }
    }

    private void addParticipant(String conversationId, String userId, Instant now) {
        DmParticipant participant = new DmParticipant();
        participant.conversationId = conversationId;
        participant.userId = userId;
        participant.joinedAt = now;
        participants.put(key(conversationId, userId), participant);
        persistence.insertParticipant(participant);
    }

    private boolean hasParticipants(String conversationId, String a, String b) {
        return participants.containsKey(key(conversationId, a)) && participants.containsKey(key(conversationId, b));
    }

    private String peerOf(String conversationId, String userId) {
        for (DmParticipant participant : participants.values()) {
            if (participant.conversationId.equals(conversationId) && !participant.userId.equals(userId)) {
                return participant.userId;
            }
        }
        return null;
    }

    private DmMessage lastMessage(String conversationId) {
        List<DmMessage> list = messages.get(conversationId);
        if (list == null || list.isEmpty()) return null;
        return list.stream().filter(message -> message.deletedAt == null)
                .max(Comparator.comparing(message -> message.createdAt)).orElse(null);
    }

    private int unread(String conversationId, String userId) {
        DmParticipant mine = participants.get(key(conversationId, userId));
        if (mine == null) return 0;
        Instant since = mine.lastReadAt;
        return (int) messages.getOrDefault(conversationId, List.of()).stream()
                .filter(message -> message.deletedAt == null)
                .filter(message -> !message.senderId.equals(userId))
                .filter(message -> since == null || message.createdAt.isAfter(since))
                .count();
    }

    private static String key(String conversationId, String userId) {
        return conversationId + "|" + userId;
    }

    private static String text(Map<String, Object> body, String field) {
        if (body == null) return null;
        Object value = body.get(field);
        return value == null ? null : String.valueOf(value);
    }

    private static Map<String, Object> view(DmMessage message) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("messageId", message.messageId);
        view.put("conversationId", message.conversationId);
        view.put("senderId", message.senderId);
        view.put("body", message.body);
        view.put("createdAt", message.createdAt.toString());
        return view;
    }

    private static ResponseEntity<Map<String, Object>> ok(Map<String, Object> data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", 0);
        body.put("message", "ok");
        body.put("data", data);
        return ResponseEntity.ok(body);
    }

    private void hydrate() {
        for (DmConversation conversation : persistence.loadConversations()) {
            conversations.put(conversation.conversationId, conversation);
        }
        for (DmParticipant participant : persistence.loadParticipants()) {
            participants.put(key(participant.conversationId, participant.userId), participant);
        }
        for (DmMessage message : persistence.loadMessages()) {
            messages.computeIfAbsent(message.conversationId, ignored -> new ArrayList<>()).add(message);
        }
    }
}

class DmConversation {
    String conversationId;
    Instant createdAt;
    Instant lastMessageAt;

    Instant createdAt() {
        return createdAt;
    }
}

class DmParticipant {
    String conversationId;
    String userId;
    Instant joinedAt;
    Instant lastReadAt;
    boolean muted;
    boolean blocked;
}

class DmMessage {
    String messageId;
    String conversationId;
    String senderId;
    String body;
    Instant createdAt;
    Instant deletedAt;
}

class DmException extends RuntimeException {
    final HttpStatus status;
    final int code;

    DmException(HttpStatus status, int code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
}

@org.springframework.web.bind.annotation.RestControllerAdvice
class DmExceptionHandler {
    @ExceptionHandler(DmException.class)
    ResponseEntity<Map<String, Object>> handle(DmException exception) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", exception.code);
        body.put("message", exception.getMessage());
        body.put("data", null);
        return ResponseEntity.status(exception.status).body(body);
    }
}

interface DmPersistence {
    List<DmConversation> loadConversations();

    List<DmParticipant> loadParticipants();

    List<DmMessage> loadMessages();

    void insertConversation(DmConversation conversation);

    void touchConversation(DmConversation conversation);

    void insertParticipant(DmParticipant participant);

    void updateParticipant(DmParticipant participant);

    void insertMessage(DmMessage message);
}

class NoopDmPersistence implements DmPersistence {
    @Override
    public List<DmConversation> loadConversations() {
        return List.of();
    }

    @Override
    public List<DmParticipant> loadParticipants() {
        return List.of();
    }

    @Override
    public List<DmMessage> loadMessages() {
        return List.of();
    }

    @Override
    public void insertConversation(DmConversation conversation) {
    }

    @Override
    public void touchConversation(DmConversation conversation) {
    }

    @Override
    public void insertParticipant(DmParticipant participant) {
    }

    @Override
    public void updateParticipant(DmParticipant participant) {
    }

    @Override
    public void insertMessage(DmMessage message) {
    }
}

class PostgresDmPersistence implements DmPersistence {

    private final JdbcTemplate jdbc;

    PostgresDmPersistence(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<DmConversation> loadConversations() {
        return jdbc.query("SELECT conversation_id, created_at, last_message_at FROM dm_conversations", (rs, index) -> {
            DmConversation conversation = new DmConversation();
            conversation.conversationId = rs.getString("conversation_id");
            conversation.createdAt = rs.getTimestamp("created_at") == null ? null : rs.getTimestamp("created_at").toInstant();
            conversation.lastMessageAt = rs.getTimestamp("last_message_at") == null ? null : rs.getTimestamp("last_message_at").toInstant();
            return conversation;
        });
    }

    @Override
    public List<DmParticipant> loadParticipants() {
        return jdbc.query("SELECT conversation_id, user_id, joined_at, last_read_at, muted, blocked FROM dm_participants", (rs, index) -> {
            DmParticipant participant = new DmParticipant();
            participant.conversationId = rs.getString("conversation_id");
            participant.userId = rs.getString("user_id");
            participant.joinedAt = rs.getTimestamp("joined_at") == null ? null : rs.getTimestamp("joined_at").toInstant();
            participant.lastReadAt = rs.getTimestamp("last_read_at") == null ? null : rs.getTimestamp("last_read_at").toInstant();
            participant.muted = rs.getBoolean("muted");
            participant.blocked = rs.getBoolean("blocked");
            return participant;
        });
    }

    @Override
    public List<DmMessage> loadMessages() {
        return jdbc.query("SELECT message_id, conversation_id, sender_id, body, created_at, deleted_at FROM dm_messages", (rs, index) -> {
            DmMessage message = new DmMessage();
            message.messageId = rs.getString("message_id");
            message.conversationId = rs.getString("conversation_id");
            message.senderId = rs.getString("sender_id");
            message.body = rs.getString("body");
            message.createdAt = rs.getTimestamp("created_at") == null ? null : rs.getTimestamp("created_at").toInstant();
            message.deletedAt = rs.getTimestamp("deleted_at") == null ? null : rs.getTimestamp("deleted_at").toInstant();
            return message;
        });
    }

    @Override
    public void insertConversation(DmConversation conversation) {
        jdbc.update("INSERT INTO dm_conversations (conversation_id, created_at, last_message_at) VALUES (?, ?, ?)",
                conversation.conversationId, timestamp(conversation.createdAt), timestamp(conversation.lastMessageAt));
    }

    @Override
    public void touchConversation(DmConversation conversation) {
        jdbc.update("UPDATE dm_conversations SET last_message_at = ? WHERE conversation_id = ?",
                timestamp(conversation.lastMessageAt), conversation.conversationId);
    }

    @Override
    public void insertParticipant(DmParticipant participant) {
        jdbc.update("INSERT INTO dm_participants (conversation_id, user_id, joined_at, last_read_at, muted, blocked) VALUES (?, ?, ?, ?, ?, ?)",
                participant.conversationId, participant.userId, timestamp(participant.joinedAt),
                timestamp(participant.lastReadAt), participant.muted, participant.blocked);
    }

    @Override
    public void updateParticipant(DmParticipant participant) {
        jdbc.update("UPDATE dm_participants SET last_read_at = ?, muted = ?, blocked = ? WHERE conversation_id = ? AND user_id = ?",
                timestamp(participant.lastReadAt), participant.muted, participant.blocked,
                participant.conversationId, participant.userId);
    }

    @Override
    public void insertMessage(DmMessage message) {
        jdbc.update("INSERT INTO dm_messages (message_id, conversation_id, sender_id, body, created_at, deleted_at) VALUES (?, ?, ?, ?, ?, ?)",
                message.messageId, message.conversationId, message.senderId, message.body,
                timestamp(message.createdAt), timestamp(message.deletedAt));
    }

    private static java.sql.Timestamp timestamp(Instant instant) {
        return instant == null ? null : java.sql.Timestamp.from(instant);
    }
}

@org.springframework.context.annotation.Configuration
class DmPersistenceConfiguration {
    @org.springframework.context.annotation.Bean
    DmPersistence dmPersistence(ObjectProvider<JdbcTemplate> jdbcTemplate) {
        JdbcTemplate available = jdbcTemplate.getIfAvailable();
        return available == null ? new NoopDmPersistence() : new PostgresDmPersistence(available);
    }
}
