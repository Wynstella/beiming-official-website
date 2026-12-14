package cn.beiming.admission.persistence;

import jakarta.servlet.http.HttpServletRequest;

import java.util.List;
import java.util.Map;

public interface ExamPersistence {
    void seed(List<Map<String, Object>> questions, List<Map<String, Object>> templates, List<Map<String, Object>> audits);

    Map<String, Object> replay(String actorUserId, String scope, String idempotencyKey, String fingerprint);

    void persistSessionWrite(HttpServletRequest request, String actorUserId, String actorRole, String scope, String action, String riskLevel, String beforeStatus, String afterStatus, String reason, String idempotencyKey, String fingerprint, Map<String, Object> session, Map<String, Object> responseBody, int responseCode);

    void persistAnswerWrite(HttpServletRequest request, String actorUserId, String actorRole, String scope, String action, String idempotencyKey, String fingerprint, Map<String, Object> answerSheet, Map<String, Object> responseBody, int responseCode);

    void persistReviewWrite(HttpServletRequest request, String actorUserId, String actorRole, String scope, String action, String beforeStatus, String afterStatus, String reason, String idempotencyKey, String fingerprint, Map<String, Object> session, Map<String, Object> responseBody, int responseCode);

    void persistQuestionWrite(HttpServletRequest request, String actorUserId, String actorRole, String scope, String action, String beforeStatus, String afterStatus, String reason, String idempotencyKey, String fingerprint, Map<String, Object> question, Map<String, Object> responseBody, int responseCode);

    void persistTemplateWrite(HttpServletRequest request, String actorUserId, String actorRole, String scope, String action, String beforeStatus, String afterStatus, String reason, String idempotencyKey, String fingerprint, Map<String, Object> template, Map<String, Object> responseBody, int responseCode);

    void persistHandoff(HttpServletRequest request, String actorUserId, Map<String, Object> snapshot);

    /**
     * 启动时从正式库读回题目。
     *
     * <p>此前只有 {@link #seed} 往库里写、没有任何读回路径：进程重启后内存里只剩硬编码的
     * 种子题，管理员通过接口新建的题全部消失——接口 200、库里有行，但考生永远考不到。
     * 这是「假持久化」的典型：写是真的，读是缺的。
     *
     * <p>返回空表示没有持久化后端（内存模式），此时沿用 seed 的硬编码数据。
     */
    List<Map<String, Object>> loadQuestions();

    /**
     * 启动时从正式库读回试卷模板。理由同 {@link #loadQuestions()}——
     * 模板丢了会让 {@code latestTemplate} 撞 43914 no published template。
     */
    List<Map<String, Object>> loadTemplates();

    /**
     * 启动时从正式库读回考试场次。
     *
     * <p>2026-12-05 补：此前场次只有写没有读，重启后内存里一场都不剩，而 idSeq 又从 3000
     * 重新计数 —— 新建的场次直接拿 {@code exam-3001} 去 upsert，把历史考卷原地覆盖掉
     * （考生和管理员都看不到旧记录，也没有任何报错）。这是同一类「假持久化」的第四次复发。
     *
     * <p>返回空表示没有持久化后端（内存模式），行为与从前一致。
     */
    List<Map<String, Object>> loadSessions();

    Map<String, Object> counts();

    // ── 阅卷人申请（花蝉 2026-12-14 定）────────────────────────────────
    //
    // 这几个方法放在持久化层而不是控制器里直接查库：admission-core 的模块源码
    // 禁止出现直连数据访问类（AdmissionCoreApiContractTest 的架构边界扫描会红）。
    // 内存模式（Noop）一律返回空 / 空集合，控制器按「没有记录」处理。

    /** 按账号查最近一条阅卷人申请；没有返回 null。 */
    default Map<String, Object> findReviewerApplicationByUser(String userId) {
        return null;
    }

    /** 按申请号查阅卷人申请；没有返回 null。 */
    default Map<String, Object> findReviewerApplicationById(String applicationId) {
        return null;
    }

    /** 后台列表：总数。 */
    default long countReviewerApplications(String status) {
        return 0L;
    }

    /** 后台列表：分页结果。 */
    default List<Map<String, Object>> listReviewerApplications(String status, String keyword, int offset, int limit) {
        return List.of();
    }

    /** 新建一条阅卷人申请，返回落库后的行。 */
    default Map<String, Object> insertReviewerApplication(Map<String, Object> row) {
        throw new UnsupportedOperationException("reviewer persistence unavailable");
    }

    /** 更新阅卷人申请，返回落库后的行；找不到返回 null。 */
    default Map<String, Object> updateReviewerApplication(String applicationId, Map<String, Object> patch) {
        return null;
    }
}
