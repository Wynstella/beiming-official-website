-- 2026-12-13：通用卷不再需要入服申请。
-- 花蝉 2026-11-27 原话：「开始考试应该是统一发卷考试才会有的，不需要有入服申请。」
-- 通用测试是注册后的第一件事，此时玩家还没有（也不需要）入服申请，
-- application_id 必须允许为空，否则通用卷根本落不了库。
-- 方向卷不受影响：那条路径仍然强制 applicationId，卷子要靠它挑方向与服型。
ALTER TABLE exam_sessions ALTER COLUMN application_id DROP NOT NULL;
