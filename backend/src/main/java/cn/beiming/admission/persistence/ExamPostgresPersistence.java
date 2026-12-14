package cn.beiming.admission.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public class ExamPostgresPersistence implements ExamPersistence {
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public ExamPostgresPersistence(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public void seed(List<Map<String, Object>> questions, List<Map<String, Object>> templates, List<Map<String, Object>> audits) {
        // 只重置种子内容（题库/模板/审计）。考场次、答卷、批阅、交接快照是业务数据，
        // 种子没有资格删它们 —— 以前这里 DELETE 一遍，重启就等于抹掉所有历史考卷。
        jdbc.update("DELETE FROM exam_question_versions");
        jdbc.update("DELETE FROM exam_questions");
        jdbc.update("DELETE FROM exam_paper_templates");
        jdbc.update("DELETE FROM app_idempotency_records WHERE scope LIKE 'exam.%'");
        jdbc.update("DELETE FROM app_audit_logs WHERE target_type LIKE 'EXAM%'");
        jdbc.update("DELETE FROM app_request_logs WHERE path LIKE '/api/v1/exams%'");
        for (Map<String, Object> question : questions) {
            upsertQuestion(question);
            upsertQuestionVersion(question);
        }
        for (Map<String, Object> template : templates) {
            upsertTemplate(template);
        }
        for (Map<String, Object> audit : audits) {
            insertSeedAudit(audit);
        }
    }

    @Override
    public Map<String, Object> replay(String actorUserId, String scope, String idempotencyKey, String fingerprint) {
        if (idempotencyKey == null) {
            return null;
        }
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT request_fingerprint, response_body::text
                FROM app_idempotency_records
                WHERE actor_user_id = ? AND scope = ? AND idempotency_key = ?
                """, actorUserId, scope, idempotencyKey);
        if (rows.isEmpty()) {
            return null;
        }
        String storedFingerprint = Objects.toString(rows.getFirst().get("request_fingerprint"), null);
        if (!Objects.equals(storedFingerprint, fingerprint)) {
            throw new IllegalStateException("idempotency conflict");
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> envelope = objectMapper.readValue(Objects.toString(rows.getFirst().get("response_body")), Map.class);
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) envelope.get("data");
            return data;
        } catch (Exception exception) {
            throw new IllegalStateException("failed to parse exam idempotency response", exception);
        }
    }

    @Override
    @Transactional
    public void persistSessionWrite(HttpServletRequest request, String actorUserId, String actorRole, String scope, String action, String riskLevel, String beforeStatus, String afterStatus, String reason, String idempotencyKey, String fingerprint, Map<String, Object> session, Map<String, Object> responseBody, int responseCode) {
        upsertSession(session);
        insertAudit(request, actorUserId, actorRole, "EXAM_SESSION", text(session, "sessionId"), action, riskLevel, beforeStatus, afterStatus, reason);
        insertIdempotency(actorUserId, scope, idempotencyKey, fingerprint, responseCode, responseBody);
        insertRequestLog(request, actorUserId, responseCode);
    }

    @Override
    @Transactional
    public void persistAnswerWrite(HttpServletRequest request, String actorUserId, String actorRole, String scope, String action, String idempotencyKey, String fingerprint, Map<String, Object> answerSheet, Map<String, Object> responseBody, int responseCode) {
        // answerSheet 里带着整份场次字段（见 ExamModule.answerPersistenceView）：
        // 草稿的答案与 last_saved_at 必须落到 exam_sessions 那一行，否则重启读不回来。
        upsertSession(answerSheet);
        insertAnswerSheet(request, actorUserId, answerSheet);
        insertAudit(request, actorUserId, actorRole, "EXAM_SESSION", text(answerSheet, "sessionId"), action, "LOW", text(answerSheet, "status"), text(answerSheet, "status"), null);
        insertIdempotency(actorUserId, scope, idempotencyKey, fingerprint, responseCode, responseBody);
        insertRequestLog(request, actorUserId, responseCode);
    }

    @Override
    @Transactional
    public void persistReviewWrite(HttpServletRequest request, String actorUserId, String actorRole, String scope, String action, String beforeStatus, String afterStatus, String reason, String idempotencyKey, String fingerprint, Map<String, Object> session, Map<String, Object> responseBody, int responseCode) {
        upsertSession(session);
        insertReview(request, actorUserId, session, responseBody);
        insertAudit(request, actorUserId, actorRole, "EXAM_SESSION", text(session, "sessionId"), action, "MEDIUM", beforeStatus, afterStatus, reason);
        insertIdempotency(actorUserId, scope, idempotencyKey, fingerprint, responseCode, responseBody);
        insertRequestLog(request, actorUserId, responseCode);
    }

    @Override
    @Transactional
    public void persistQuestionWrite(HttpServletRequest request, String actorUserId, String actorRole, String scope, String action, String beforeStatus, String afterStatus, String reason, String idempotencyKey, String fingerprint, Map<String, Object> question, Map<String, Object> responseBody, int responseCode) {
        upsertQuestion(question);
        upsertQuestionVersion(question);
        insertAudit(request, actorUserId, actorRole, "EXAM_QUESTION", text(question, "questionId"), action, "MEDIUM", beforeStatus, afterStatus, reason);
        insertIdempotency(actorUserId, scope, idempotencyKey, fingerprint, responseCode, responseBody);
        insertRequestLog(request, actorUserId, responseCode);
    }

    @Override
    @Transactional
    public void persistTemplateWrite(HttpServletRequest request, String actorUserId, String actorRole, String scope, String action, String beforeStatus, String afterStatus, String reason, String idempotencyKey, String fingerprint, Map<String, Object> template, Map<String, Object> responseBody, int responseCode) {
        upsertTemplate(template);
        insertAudit(request, actorUserId, actorRole, "EXAM_TEMPLATE", text(template, "templateId"), action, "MEDIUM", beforeStatus, afterStatus, reason);
        insertIdempotency(actorUserId, scope, idempotencyKey, fingerprint, responseCode, responseBody);
        insertRequestLog(request, actorUserId, responseCode);
    }

    @Override
    @Transactional
    public void persistHandoff(HttpServletRequest request, String actorUserId, Map<String, Object> snapshot) {
        jdbc.update("""
                INSERT INTO exam_handoff_snapshots(id, handoff_id, session_id, target_module, handoff_version, snapshot_payload, generated_by, request_id, generated_at)
                VALUES (?, ?, ?, 'WHITELIST', ?, CAST(? AS jsonb), ?, ?, now())
                """, UUID.randomUUID(), "exam-handoff-" + UUID.randomUUID(), text(snapshot, "sessionId"), intValue(snapshot.get("handoffVersion"), 1), json(snapshot), actorUserId, requestId(request));
        insertRequestLog(request, actorUserId, 200);
    }

    // ── 阅卷人申请（花蝉 2026-12-14 定）────────────────────────────────

    private static final String REVIEWER_COLUMNS = """
            application_id, user_id, display_name_snapshot, motivation, weekly_hours,
            whitelist_application_id, probation_passed_at, status, reviewer_user_id,
            reviewer_display_name_snapshot, review_comment, granted_at, revoked_at,
            revoke_reason, created_at, updated_at, submitted_at, reviewed_at
            """;

    @Override
    public Map<String, Object> findReviewerApplicationByUser(String userId) {
        if (userId == null || userId.isBlank()) return null;
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT " + REVIEWER_COLUMNS + " FROM reviewer_applications WHERE user_id = ? "
                        + "ORDER BY created_at DESC LIMIT 1", userId);
        return rows.isEmpty() ? null : reviewerRow(rows.get(0));
    }

    @Override
    public Map<String, Object> findReviewerApplicationById(String applicationId) {
        if (applicationId == null || applicationId.isBlank()) return null;
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT " + REVIEWER_COLUMNS + " FROM reviewer_applications WHERE application_id = ?", applicationId);
        return rows.isEmpty() ? null : reviewerRow(rows.get(0));
    }

    @Override
    public long countReviewerApplications(String status) {
        StringBuilder sql = new StringBuilder("SELECT count(*) FROM reviewer_applications");
        List<Object> args = new java.util.ArrayList<>();
        if (status != null && !status.isBlank()) {
            sql.append(" WHERE status = ?");
            args.add(status);
        }
        Long total = jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
        return total == null ? 0L : total;
    }

    @Override
    public List<Map<String, Object>> listReviewerApplications(String status, String keyword, int offset, int limit) {
        StringBuilder sql = new StringBuilder("SELECT " + REVIEWER_COLUMNS + " FROM reviewer_applications");
        List<Object> args = new java.util.ArrayList<>();
        java.util.List<String> conditions = new java.util.ArrayList<>();
        if (status != null && !status.isBlank()) {
            conditions.add("status = ?");
            args.add(status);
        }
        if (keyword != null && !keyword.isBlank()) {
            conditions.add("(display_name_snapshot ILIKE ? OR motivation ILIKE ?)");
            args.add("%" + keyword.trim() + "%");
            args.add("%" + keyword.trim() + "%");
        }
        if (!conditions.isEmpty()) sql.append(" WHERE ").append(String.join(" AND ", conditions));
        sql.append(" ORDER BY created_at DESC OFFSET ? LIMIT ?");
        args.add(Math.max(offset, 0));
        args.add(Math.max(limit, 1));
        return jdbc.queryForList(sql.toString(), args.toArray()).stream().map(this::reviewerRow).toList();
    }

    @Override
    public Map<String, Object> insertReviewerApplication(Map<String, Object> row) {
        jdbc.update("""
                INSERT INTO reviewer_applications
                    (id, application_id, user_id, display_name_snapshot, motivation, weekly_hours,
                     whitelist_application_id, probation_passed_at, status, created_at, updated_at, submitted_at)
                VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, ?, ?, ?, now(), now(), now())
                """,
                row.get("applicationId"), row.get("userId"), row.get("displayName"),
                row.get("motivation"), row.get("weeklyHours"),
                row.get("whitelistApplicationId"), asTimestamp(row.get("probationPassedAt")),
                row.get("status"));
        return findReviewerApplicationById(String.valueOf(row.get("applicationId")));
    }

    @Override
    public Map<String, Object> updateReviewerApplication(String applicationId, Map<String, Object> patch) {
        if (patch == null || patch.isEmpty()) return findReviewerApplicationById(applicationId);
        // 固定字段更新：不拼动态列名，避免拼错一个键就静默少写一列。
        jdbc.update("""
                UPDATE reviewer_applications SET
                    status = COALESCE(?, status),
                    reviewer_user_id = COALESCE(?, reviewer_user_id),
                    reviewer_display_name_snapshot = COALESCE(?, reviewer_display_name_snapshot),
                    review_comment = COALESCE(?, review_comment),
                    granted_at = COALESCE(?, granted_at),
                    revoked_at = COALESCE(?, revoked_at),
                    revoke_reason = COALESCE(?, revoke_reason),
                    reviewed_at = COALESCE(?, reviewed_at),
                    updated_at = now()
                WHERE application_id = ?
                """,
                patch.get("status"), patch.get("reviewerUserId"), patch.get("reviewerDisplayName"),
                patch.get("reviewComment"), asTimestamp(patch.get("grantedAt")),
                asTimestamp(patch.get("revokedAt")), patch.get("revokeReason"),
                asTimestamp(patch.get("reviewedAt")), applicationId);
        return findReviewerApplicationById(applicationId);
    }

    private java.sql.Timestamp asTimestamp(Object value) {
        if (value == null) return null;
        if (value instanceof java.sql.Timestamp timestamp) return timestamp;
        if (value instanceof java.time.Instant instant) return java.sql.Timestamp.from(instant);
        if (value instanceof java.time.OffsetDateTime odt) return java.sql.Timestamp.from(odt.toInstant());
        String text = String.valueOf(value);
        if (text.isBlank()) return null;
        try {
            return java.sql.Timestamp.from(java.time.Instant.parse(text));
        } catch (java.time.format.DateTimeParseException ignored) {
            return null;
        }
    }

    /** 把结果行里的时间列统一转成 ISO 字符串，控制器直接下发不用再判类型。 */
    private Map<String, Object> reviewerRow(Map<String, Object> raw) {
        Map<String, Object> row = new java.util.LinkedHashMap<>(raw);
        for (String key : List.of("probation_passed_at", "granted_at", "revoked_at",
                "created_at", "updated_at", "submitted_at", "reviewed_at")) {
            Object value = row.get(key);
            if (value instanceof java.sql.Timestamp timestamp) {
                row.put(key, timestamp.toInstant().toString());
            } else if (value instanceof java.time.OffsetDateTime odt) {
                row.put(key, odt.toInstant().toString());
            }
        }
        return row;
    }

    @Override
    public List<Map<String, Object>> loadQuestions() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT question_id, version, type, review_direction, difficulty, stem, options::text AS options,
                       correct_option_ids::text AS correct_option_ids, reference_answer, score, tags::text AS tags,
                       status, server_type, created_at, updated_at, archived_at
                  FROM exam_questions
                 ORDER BY question_id
                """);
        List<Map<String, Object>> questions = new java.util.ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> question = new java.util.LinkedHashMap<>();
            question.put("questionId", row.get("question_id"));
            question.put("version", row.get("version"));
            question.put("type", row.get("type"));
            question.put("reviewDirection", row.get("review_direction"));
            question.put("difficulty", row.get("difficulty"));
            question.put("stem", row.get("stem"));
            // jsonb 读回来是字符串，必须解回对象，否则 options/correctOptionIds 会变成 String
            question.put("options", readJson(row.get("options")));
            question.put("correctOptionIds", readJson(row.get("correct_option_ids")));
            question.put("referenceAnswer", row.get("reference_answer"));
            question.put("score", row.get("score"));
            question.put("tags", readJson(row.get("tags")));
            question.put("status", row.get("status"));
            question.put("serverType", row.get("server_type"));
            question.put("createdAt", isoTime(row.get("created_at")));
            question.put("updatedAt", isoTime(row.get("updated_at")));
            question.put("archivedAt", isoTime(row.get("archived_at")));
            questions.add(question);
        }
        return questions;
    }

    @Override
    public List<Map<String, Object>> loadTemplates() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT template_id, version, name, review_direction, difficulty, status, server_type,
                       time_limit_minutes, pass_score, objective_pass_score, question_rules::text AS question_rules,
                       content_rule_version, retake_cooldown_hours, created_at, updated_at, published_at
                  FROM exam_paper_templates
                 ORDER BY template_id
                """);
        List<Map<String, Object>> templates = new java.util.ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> template = new java.util.LinkedHashMap<>();
            template.put("templateId", row.get("template_id"));
            template.put("version", row.get("version"));
            template.put("name", row.get("name"));
            template.put("reviewDirection", row.get("review_direction"));
            template.put("difficulty", row.get("difficulty"));
            template.put("status", row.get("status"));
            template.put("serverType", row.get("server_type"));
            template.put("timeLimitMinutes", row.get("time_limit_minutes"));
            template.put("passScore", row.get("pass_score"));
            template.put("objectivePassScore", row.get("objective_pass_score"));
            template.put("questionRules", readJson(row.get("question_rules")));
            template.put("contentRuleVersion", row.get("content_rule_version"));
            template.put("retakeCooldownHours", row.get("retake_cooldown_hours"));
            template.put("createdAt", isoTime(row.get("created_at")));
            template.put("updatedAt", isoTime(row.get("updated_at")));
            template.put("publishedAt", isoTime(row.get("published_at")));
            templates.add(template);
        }
        return templates;
    }

    /**
     * 读回考试场次。表里没有 origin / server_type 两列（一直只活在内存对象里），
     * 读回时由 {@code ExamStore.sessionFromRow} 给默认值，不要在这里编。
     */
    @Override
    public List<Map<String, Object>> loadSessions() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT session_id, application_id, onboarding_handoff_version, user_id, display_name_snapshot,
                       minecraft_binding_snapshot::text AS minecraft_binding_snapshot, review_direction, stage, origin, attempt_type,
                       difficulty, status, result, template_id, template_version, paper_id,
                       paper_snapshot::text AS paper_snapshot, answer_snapshot::text AS answer_snapshot,
                       score_summary::text AS score_summary, pass_score, objective_pass_score,
                       time_limit_minutes, server_type, retake_authorized,
                       qualification_revocation::text AS qualification_revocation,
                       manual_review::text AS manual_review, supplement_request::text AS supplement_request,
                       notification_status, started_at, last_saved_at, submitted_at, reviewed_at, expires_at,
                       passed_at, cancelled_at, created_at, updated_at
                  FROM exam_sessions
                 ORDER BY created_at
                """);
        List<Map<String, Object>> sessions = new java.util.ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> session = new java.util.LinkedHashMap<>();
            session.put("sessionId", row.get("session_id"));
            session.put("applicationId", row.get("application_id"));
            session.put("handoffVersion", row.get("onboarding_handoff_version"));
            session.put("userId", row.get("user_id"));
            session.put("displayNameSnapshot", row.get("display_name_snapshot"));
            session.put("minecraftBindingSnapshot", readJson(row.get("minecraft_binding_snapshot")));
            session.put("reviewDirection", row.get("review_direction"));
            // stage 缺省给 DIRECTION：V36 之前的存量场次都是方向卷，与迁移里的
            // DEFAULT 口径一致，别让 null 漏进比较逻辑。
            session.put("stage", row.get("stage") == null ? "DIRECTION" : row.get("stage"));
            // origin 同理：不回填的话重启后「统一考试」的场次会被算进「即时考核」。
            session.put("origin", row.get("origin") == null ? "IMMEDIATE" : row.get("origin"));
            session.put("attemptType", row.get("attempt_type"));
            session.put("difficulty", row.get("difficulty"));
            session.put("status", row.get("status"));
            session.put("result", row.get("result"));
            session.put("templateId", row.get("template_id"));
            session.put("templateVersion", row.get("template_version"));
            session.put("paperId", row.get("paper_id"));
            session.put("paperSnapshot", readJson(row.get("paper_snapshot")));
            // answer_snapshot 落的是「这一场当前有效答案」；exam_answer_sheets 只作追加留痕，
            // 会累积多行草稿和终版，直接当答案来源会把两者混在一起。
            session.put("answers", readJson(row.get("answer_snapshot")));
            session.put("scoreSummary", readJson(row.get("score_summary")));
            // 判分阈值有独立列；列是 0 而快照里有值时以快照为准（V38 之前的存量场次）。
            Object psRow = row.get("pass_score");
            Object opsRow = row.get("objective_pass_score");
            session.put("passScore", psRow);
            session.put("objectivePassScore", opsRow);
            // 限时同理：0 表示不限时，列缺省就是 0，不做快照回落（快照里的值时创建时就已拷过来）。
            session.put("timeLimitMinutes", row.get("time_limit_minutes"));
            // 规则型字段：服型决定「这卷按哪个服出」，放行位决定「没过的能不能再考」，
            // 撤销块回答「这人为什么在重考」。三个都只在内存里的话，重启就全丢。
            session.put("serverType", row.get("server_type"));
            session.put("retakeAuthorized", row.get("retake_authorized"));
            // jsonb 为 NULL 时 readJson 给空 List；这里归一成 null —— 「从没被撤销过」和
            // 「撤销了但内容空」语义不同，混成同一个会让 sessionView 里多一个空壳字段。
            Object revocation = readJson(row.get("qualification_revocation"));
            boolean emptyRevocation = revocation == null
                    || (revocation instanceof java.util.Collection<?> collection && collection.isEmpty())
                    || (revocation instanceof Map<?, ?> map && map.isEmpty());
            session.put("qualificationRevocation", emptyRevocation ? null : revocation);
            session.put("manualReview", readJson(row.get("manual_review")));
            session.put("supplementRequest", readJson(row.get("supplement_request")));
            session.put("notificationStatus", row.get("notification_status"));
            session.put("startedAt", isoTime(row.get("started_at")));
            session.put("lastSavedAt", isoTime(row.get("last_saved_at")));
            session.put("submittedAt", isoTime(row.get("submitted_at")));
            session.put("reviewedAt", isoTime(row.get("reviewed_at")));
            session.put("expiresAt", isoTime(row.get("expires_at")));
            session.put("passedAt", isoTime(row.get("passed_at")));
            session.put("cancelledAt", isoTime(row.get("cancelled_at")));
            session.put("createdAt", isoTime(row.get("created_at")));
            session.put("updatedAt", isoTime(row.get("updated_at")));
            sessions.add(session);
        }
        return sessions;
    }

    /** jsonb 列读回来是字符串，解回 List/Map；空值给空集合，别让下游 NPE。 */
    private Object readJson(Object raw) {
        if (raw == null) return List.of();
        try {
            return objectMapper.readValue(raw.toString(), Object.class);
        } catch (Exception exception) {
            return List.of();
        }
    }

    private String stringOf(Object value) {
        return value == null ? null : value.toString();
    }

    /**
     * 时间列回读一律转 ISO-8601（知识库既有判据：写路径存什么格式，回读就必须还原成同一个格式）。
     *
     * <p>JDBC 取 {@code timestamptz} 回来是 {@link java.sql.Timestamp}，{@code toString()} 得到
     * 「2026-12-04 16:58:48.869496」这种空格分隔、没时区的串；而 {@code OffsetDateTime.parse} 只认 ISO，
     * 于是「读回整行再写回」的操作（archive 模板、更新题目）会在解析这一步 500。
     */
    private String isoTime(Object value) {
        if (value == null) return null;
        if (value instanceof java.sql.Timestamp timestamp) return timestamp.toInstant().toString();
        if (value instanceof java.time.OffsetDateTime offsetDateTime) return offsetDateTime.toInstant().toString();
        if (value instanceof java.time.ZonedDateTime zonedDateTime) return zonedDateTime.toInstant().toString();
        if (value instanceof java.time.LocalDateTime localDateTime) return localDateTime.toInstant(java.time.ZoneOffset.UTC).toString();
        return value.toString();
    }

    @Override
    public Map<String, Object> counts() {
        return Map.of(
                "storageMode", "POSTGRESQL_PRIMARY",
                "sessionsTotal", count("exam_sessions"),
                "questionsTotal", count("exam_questions"),
                "publishedTemplatesTotal", countWhere("exam_paper_templates", "status = 'PUBLISHED'"),
                "whitelistHandoffSnapshotsTotal", count("exam_handoff_snapshots"),
                "auditsTotal", countWhere("app_audit_logs", "target_type LIKE 'EXAM%'"),
                "idempotencyRecordsTotal", countWhere("app_idempotency_records", "scope LIKE 'exam.%'"),
                "requestLogsTotal", countWhere("app_request_logs", "path LIKE '/api/v1/exams%'")
        );
    }

    private void upsertSession(Map<String, Object> session) {
        jdbc.update("""
                INSERT INTO exam_sessions(id, session_id, application_id, onboarding_handoff_version, user_id, display_name_snapshot, minecraft_binding_snapshot, review_direction, stage, origin, attempt_type, difficulty, status, result, template_id, template_version, paper_id, paper_snapshot, answer_snapshot, score_summary, pass_score, objective_pass_score, time_limit_minutes, server_type, retake_authorized, qualification_revocation, manual_review, supplement_request, notification_status, started_at, last_saved_at, submitted_at, reviewed_at, expires_at, passed_at, cancelled_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (session_id) DO UPDATE SET
                    stage = EXCLUDED.stage,
                    origin = EXCLUDED.origin,
                    status = EXCLUDED.status,
                    result = EXCLUDED.result,
                    answer_snapshot = EXCLUDED.answer_snapshot,
                    score_summary = EXCLUDED.score_summary,
                    pass_score = EXCLUDED.pass_score,
                    objective_pass_score = EXCLUDED.objective_pass_score,
                    time_limit_minutes = EXCLUDED.time_limit_minutes,
                    server_type = EXCLUDED.server_type,
                    retake_authorized = EXCLUDED.retake_authorized,
                    qualification_revocation = EXCLUDED.qualification_revocation,
                    manual_review = EXCLUDED.manual_review,
                    supplement_request = EXCLUDED.supplement_request,
                    notification_status = EXCLUDED.notification_status,
                    last_saved_at = EXCLUDED.last_saved_at,
                    submitted_at = EXCLUDED.submitted_at,
                    reviewed_at = EXCLUDED.reviewed_at,
                    passed_at = EXCLUDED.passed_at,
                    cancelled_at = EXCLUDED.cancelled_at,
                    updated_at = EXCLUDED.updated_at
                """, UUID.randomUUID(), text(session, "sessionId"), text(session, "applicationId"), intValue(session.get("handoffVersion"), 1),
                text(session, "userId"), text(session, "displayNameSnapshot"), json(session.get("minecraftBindingSnapshot")), text(session, "reviewDirection"),
                textOrDefault(session, "stage", "DIRECTION"),
                textOrDefault(session, "origin", "IMMEDIATE"),
                text(session, "attemptType"), text(session, "difficulty"), text(session, "status"), text(session, "result"), text(session, "templateId"),
                intValue(session.get("templateVersion"), 1), text(session, "paperId"), json(paperSnapshot(session)), json(session.get("answers")), json(session.get("scoreSummary")), intValue(session.get("passScore"), 0), intValue(session.get("objectivePassScore"), 0),
                intValue(session.get("timeLimitMinutes"), 0),
                text(session, "serverType"), Boolean.TRUE.equals(session.get("retakeAuthorized")), json(session.get("qualificationRevocation")),
                json(session.get("manualReview")), json(session.get("supplementRequest")), text(session, "notificationStatus"), ts(text(session, "startedAt")),
                ts(text(session, "lastSavedAt")), ts(text(session, "submittedAt")), ts(text(session, "reviewedAt")), ts(text(session, "expiresAt")),
                ts(text(session, "passedAt")), ts(text(session, "cancelledAt")), ts(text(session, "createdAt")), ts(text(session, "updatedAt")));
    }

    private Map<String, Object> paperSnapshot(Map<String, Object> session) {
        return Map.of(
                "paperId", text(session, "paperId"),
                "templateId", text(session, "templateId"),
                "templateVersion", intValue(session.get("templateVersion"), 1),
                "questions", session.getOrDefault("questions", List.of())
        );
    }

    private void insertAnswerSheet(HttpServletRequest request, String actorUserId, Map<String, Object> answerSheet) {
        jdbc.update("""
                INSERT INTO exam_answer_sheets(id, answer_sheet_id, session_id, actor_user_id, draft, answers_payload, request_id, saved_at)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, now())
                """, UUID.randomUUID(), "answer-" + UUID.randomUUID(), text(answerSheet, "sessionId"), actorUserId, Boolean.TRUE.equals(answerSheet.get("draft")), json(answerSheet.get("answers")), requestId(request));
    }

    private void insertReview(HttpServletRequest request, String actorUserId, Map<String, Object> session, Map<String, Object> responseBody) {
        Map<String, Object> review = mapValue(session.get("manualReview"));
        if (review.isEmpty()) {
            return;
        }
        jdbc.update("""
                INSERT INTO exam_reviews(id, review_id, session_id, reviewer_user_id, result, review_payload, request_id, reviewed_at)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?)
                ON CONFLICT (review_id) DO NOTHING
                """, UUID.randomUUID(), textOrDefault(review, "reviewId", "review-" + UUID.randomUUID()), text(session, "sessionId"), actorUserId, text(review, "result"), json(responseBody), requestId(request), ts(text(review, "reviewedAt")));
    }

    private void upsertQuestion(Map<String, Object> question) {
        jdbc.update("""
                INSERT INTO exam_questions(id, question_id, version, type, review_direction, difficulty, stem, options, correct_option_ids, reference_answer, score, tags, status, server_type, created_at, updated_at, archived_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?)
                ON CONFLICT (question_id) DO UPDATE SET
                    version = EXCLUDED.version,
                    stem = EXCLUDED.stem,
                    server_type = EXCLUDED.server_type,
                    options = EXCLUDED.options,
                    correct_option_ids = EXCLUDED.correct_option_ids,
                    reference_answer = EXCLUDED.reference_answer,
                    score = EXCLUDED.score,
                    tags = EXCLUDED.tags,
                    status = EXCLUDED.status,
                    updated_at = EXCLUDED.updated_at,
                    archived_at = EXCLUDED.archived_at
                """, UUID.randomUUID(), text(question, "questionId"), intValue(question.get("version"), 1), text(question, "type"), text(question, "reviewDirection"),
                text(question, "difficulty"), text(question, "stem"), json(question.get("options")), json(question.get("correctOptionIds")), text(question, "referenceAnswer"),
                intValue(question.get("score"), 0), json(question.get("tags")), text(question, "status"), text(question, "serverType"), ts(text(question, "createdAt")), ts(text(question, "updatedAt")), ts(text(question, "archivedAt")));
    }

    private void upsertQuestionVersion(Map<String, Object> question) {
        jdbc.update("""
                INSERT INTO exam_question_versions(id, question_id, version, question_snapshot, created_at)
                VALUES (?, ?, ?, CAST(? AS jsonb), ?)
                ON CONFLICT (question_id, version) DO UPDATE SET question_snapshot = EXCLUDED.question_snapshot
                """, UUID.randomUUID(), text(question, "questionId"), intValue(question.get("version"), 1), json(question), ts(text(question, "updatedAt")));
    }

    private void upsertTemplate(Map<String, Object> template) {
        jdbc.update("""
                INSERT INTO exam_paper_templates(id, template_id, version, name, review_direction, difficulty, status, server_type, time_limit_minutes, pass_score, objective_pass_score, question_rules, content_rule_version, retake_cooldown_hours, created_at, updated_at, published_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?)
                ON CONFLICT (template_id) DO UPDATE SET
                    version = EXCLUDED.version,
                    name = EXCLUDED.name,
                    status = EXCLUDED.status,
                    server_type = EXCLUDED.server_type,
                    time_limit_minutes = EXCLUDED.time_limit_minutes,
                    pass_score = EXCLUDED.pass_score,
                    objective_pass_score = EXCLUDED.objective_pass_score,
                    question_rules = EXCLUDED.question_rules,
                    content_rule_version = EXCLUDED.content_rule_version,
                    retake_cooldown_hours = EXCLUDED.retake_cooldown_hours,
                    updated_at = EXCLUDED.updated_at,
                    published_at = EXCLUDED.published_at
                """, UUID.randomUUID(), text(template, "templateId"), intValue(template.get("version"), 1), text(template, "name"), text(template, "reviewDirection"),
                text(template, "difficulty"), text(template, "status"), text(template, "serverType"), intValue(template.get("timeLimitMinutes"), 0), intValue(template.get("passScore"), 0),
                intValue(template.get("objectivePassScore"), 0), json(template.get("questionRules")), text(template, "contentRuleVersion"), intValue(template.get("retakeCooldownHours"), 0),
                ts(text(template, "createdAt")), ts(text(template, "updatedAt")), ts(text(template, "publishedAt")));
    }

    private void insertAudit(HttpServletRequest request, String actorUserId, String actorRole, String targetType, String targetId, String action, String riskLevel, String beforeStatus, String afterStatus, String reason) {
        jdbc.update("""
                INSERT INTO app_audit_logs(id, request_id, actor_user_id, actor_role, actor_permissions, source_ip, target_type, target_id, action, risk_level, reason, params_summary, before_state, after_state, result, failure_reason, created_at)
                VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb), 'SUCCESS', NULL, now())
                """, UUID.randomUUID(), requestId(request), actorUserId, actorRole == null ? "USER" : actorRole, json(List.of()), sourceIp(request), targetType, targetId, action, riskLevel, reason,
                json(Map.of("action", action)), json(stateRow(beforeStatus)), json(stateRow(afterStatus)));
    }

    private void insertSeedAudit(Map<String, Object> audit) {
        jdbc.update("""
                INSERT INTO app_audit_logs(id, request_id, actor_user_id, actor_role, actor_permissions, source_ip, target_type, target_id, action, risk_level, reason, params_summary, before_state, after_state, result, failure_reason, created_at)
                VALUES (?, ?, ?, ?, CAST(? AS jsonb), NULL, ?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, ?)
                """, UUID.randomUUID(), text(audit, "requestId"), text(audit, "actorUserId"), textOrDefault(audit, "actorRole", "ADMIN"), json(List.of()),
                text(audit, "targetType"), text(audit, "targetId"), text(audit, "action"), text(audit, "riskLevel"), text(audit, "reason"),
                json(Map.of("seed", true)), json(stateRow(text(audit, "beforeState"))), json(stateRow(text(audit, "afterState"))),
                text(audit, "result"), text(audit, "failureReason"), ts(text(audit, "createdAt")));
    }

    private void insertIdempotency(String actorUserId, String scope, String idempotencyKey, String fingerprint, int responseCode, Map<String, Object> responseBody) {
        if (idempotencyKey == null) {
            return;
        }
        jdbc.update("""
                INSERT INTO app_idempotency_records(id, actor_user_id, scope, idempotency_key, request_fingerprint, response_code, response_body, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), now(), now() + interval '24 hours')
                ON CONFLICT (actor_user_id, scope, idempotency_key) DO NOTHING
                """, UUID.randomUUID(), actorUserId, scope, idempotencyKey, fingerprint, responseCode, json(Map.of("code", 0, "message", "success", "data", responseBody)));
    }

    private void insertRequestLog(HttpServletRequest request, String actorUserId, int responseCode) {
        jdbc.update("""
                INSERT INTO app_request_logs(id, request_id, method, path, actor_user_id, source_ip, response_code, result, failure_reason, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'SUCCESS', NULL, now())
                ON CONFLICT (request_id) DO NOTHING
                """, UUID.randomUUID(), requestId(request), request.getMethod(), request.getRequestURI(), actorUserId, sourceIp(request), responseCode);
    }

    private String requestId(HttpServletRequest request) {
        Object value = request.getAttribute("requestId");
        return value == null ? Objects.toString(request.getHeader("X-Request-Id"), "req-" + UUID.randomUUID()) : value.toString();
    }

    private String sourceIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }

    private long countWhere(String table, String where) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE " + where, Long.class);
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? Map.of() : value);
        } catch (Exception exception) {
            throw new IllegalStateException("failed to serialize exam json", exception);
        }
    }

    private Map<String, Object> stateRow(String status) {
        Map<String, Object> row = new java.util.LinkedHashMap<>();
        row.put("status", status);
        return row;
    }

    private OffsetDateTime ts(String value) {
        if (value == null || value.isBlank() || "null".equals(value)) return null;
        try {
            return OffsetDateTime.parse(value);
        } catch (java.time.format.DateTimeParseException ignored) {
            // 库内老数据（psql / 早期 seed 直接插的行）读回来是 java.sql.Timestamp.toString()：
            // "2026-12-04 16:58:48.869496" —— 空格分隔、没有时区。直接 OffsetDateTime.parse 必抛，
            // 表现就是 archive 这类「读回整行再写回」的操作稳定 500（2026-12-05 实测复现）。
            // 这类值本来就是 UTC 写进去的，按 UTC 补偏移。
            return java.time.LocalDateTime.parse(value.trim().replace(' ', 'T'))
                    .atOffset(java.time.ZoneOffset.UTC);
        }
    }

    private int intValue(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return fallback;
        }
        return Integer.parseInt(value.toString());
    }

    private Map<String, Object> mapValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new java.util.LinkedHashMap<>();
            map.forEach((key, item) -> result.put(Objects.toString(key), item));
            return result;
        }
        return Map.of();
    }

    private String text(Map<String, Object> source, String key) {
        if (source == null) {
            return null;
        }
        Object value = source.get(key);
        return value == null ? null : value.toString();
    }

    private String textOrDefault(Map<String, Object> source, String key, String fallback) {
        String value = text(source, key);
        return value == null ? fallback : value;
    }
}
