-- 场次限时真落库。
--
-- 起因：ExamModule 建卷时把模板的 timeLimitMinutes 赋给场次（ExamModule.java:951），
-- expiresAt 也按它算，但 exam_sessions 从来没有这一列 —— 内存里写对了，重启后
-- sessionFromRow 读不回来，限时一律变 0，前端显示「不限时」，过期判定也跟着失效。
--
-- 与 V38 同一族问题：判分阈值 / 限时都属于「这一场按什么规则判」，必须独立成列，
-- 不能只活在内存对象里。默认 0 表示不限时（与 ExamSessionRecord 的 int 默认同口径）。
ALTER TABLE exam_sessions
    ADD COLUMN IF NOT EXISTS time_limit_minutes integer NOT NULL DEFAULT 0;

COMMENT ON COLUMN exam_sessions.time_limit_minutes IS '本场限时（分钟）；0 表示不限时。建卷时从 paper 模板拷一份，用于 expiresAt 与前端倒计时。';
