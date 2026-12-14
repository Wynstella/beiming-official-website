-- 场次的三个「规则型」字段真落库：server_type / retake_authorized / qualification_revocation。
--
-- 起因：2026-12-14 真机走查补 exam_sessions 假持久化时，把 ExamSessionRecord 的字段名
-- 逐个对 information_schema.columns，发现这三个也不在表里（连同已修的 time_limit_minutes）。
-- 它们不是纯展示字段，都在业务流程里被读：
--
-- 1. server_type —— 建卷时从模板/handoff 抄一份，写进白名单交接快照
--    （ExamModule:1425）。重启后归 null，下游再生成交接就少了「这卷按哪个服型出」的依据。
-- 2. retake_authorized —— 最要命的一个。createSession 的方向卷前检查
--    （ExamModule:910）靠它判「上一场没过的人有没有被管理员放行」：
--    `blocked.result == FAILED && !retakeAuthorized` → 43916 挡住。
--    重启后归 null，等于把管理员已经放行的重考又锁回去，人要再找一次管理员。
-- 3. qualification_revocation —— 撤考核资格时写下的审计块（谁撤的、为什么、从哪个状态撤）。
--    这是「为什么这人要重考」的唯一凭据，重启后丢了就只剩一个 FAILED 说不出原因。
--
-- 默认值口径：
-- - server_type 允许 NULL（与 PaperTemplateRecord.serverType 一致：null = 两服通用）。
-- - retake_authorized NOT NULL DEFAULT false —— 字段本身是 Boolean，业务流程只认 TRUE。
-- - qualification_revocation 允许 NULL（多数场次没被撤过）。
ALTER TABLE exam_sessions
    ADD COLUMN IF NOT EXISTS server_type varchar(32),
    ADD COLUMN IF NOT EXISTS retake_authorized boolean NOT NULL DEFAULT false,
    ADD COLUMN IF NOT EXISTS qualification_revocation jsonb;

COMMENT ON COLUMN exam_sessions.server_type IS '本场按哪个服型出题（SURVIVAL/MODPACK/GUEST）；NULL = 两服通用模板。';
COMMENT ON COLUMN exam_sessions.retake_authorized IS '管理员已放行这一场的重考。方向卷没过时靠它决定能不能再开卷，重启不能丢。';
COMMENT ON COLUMN exam_sessions.qualification_revocation IS '撤考核资格的审计块（revokedBy/revokedAt/reason/revokedFromStatus）；未撤过为 NULL。';
