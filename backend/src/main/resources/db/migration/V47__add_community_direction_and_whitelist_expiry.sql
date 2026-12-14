-- V47：新增「交流」方向 + 游客准入 + 白名单有效期
--
-- 背景（花蝉 2026-12-14 10:15 定）：
--   1. 生电服四个方向（红石 / 后勤 / 建筑 / 见习）之外，再补一个 **交流** 方向；
--   2. 其他服的成员只作为**游客**访问，申请时做基础见习问卷，管理员审核后给
--      **1 天 ~ 永久** 的白名单，时长由管理员在通过时选定；
--   3. 白名单因此需要一个真正的到期字段，不能靠人记。
--
-- 为什么要动 5 张表：
--   review_direction 是 CHECK 约束枚举（REDSTONE/LATE_GAME/BUILDING/GENERAL/TRAINEE），
--   「交流」不在里面，不解约束就插不进去。exam_questions / exam_sessions /
--   exam_paper_templates / onboarding_applications / whitelist_applications 五处同源。
--
-- server_type 同理：原来只有 SURVIVAL/MODPACK，游客要 GUEST。
--
-- 白名单有效期放在 whitelist_applications：
--   access_expires_at 为空 = 永久；有值 = 到点自动失效（由后端读取时判定，
--   不靠定时任务删除，历史记录要留着可查）。

-- 1) review_direction 加 COMMUNITY（交流）
ALTER TABLE exam_questions DROP CONSTRAINT IF EXISTS exam_questions_review_direction_check;
ALTER TABLE exam_questions ADD CONSTRAINT exam_questions_review_direction_check
    CHECK (review_direction IN ('REDSTONE','LATE_GAME','BUILDING','GENERAL','TRAINEE','COMMUNITY'));

ALTER TABLE exam_paper_templates DROP CONSTRAINT IF EXISTS exam_paper_templates_review_direction_check;
ALTER TABLE exam_paper_templates ADD CONSTRAINT exam_paper_templates_review_direction_check
    CHECK (review_direction IN ('REDSTONE','LATE_GAME','BUILDING','GENERAL','TRAINEE','COMMUNITY'));

ALTER TABLE exam_sessions DROP CONSTRAINT IF EXISTS exam_sessions_review_direction_check;
ALTER TABLE exam_sessions ADD CONSTRAINT exam_sessions_review_direction_check
    CHECK (review_direction IN ('REDSTONE','LATE_GAME','BUILDING','GENERAL','TRAINEE','COMMUNITY'));

ALTER TABLE onboarding_applications DROP CONSTRAINT IF EXISTS onboarding_applications_review_direction_check;
ALTER TABLE onboarding_applications ADD CONSTRAINT onboarding_applications_review_direction_check
    CHECK (review_direction IS NULL OR review_direction IN ('REDSTONE','LATE_GAME','BUILDING','GENERAL','TRAINEE','COMMUNITY'));

ALTER TABLE whitelist_applications DROP CONSTRAINT IF EXISTS whitelist_applications_review_direction_check;
ALTER TABLE whitelist_applications ADD CONSTRAINT whitelist_applications_review_direction_check
    CHECK (review_direction IN ('REDSTONE','LATE_GAME','BUILDING','GENERAL','TRAINEE','COMMUNITY'));

-- 2) server_type 加 GUEST（游客：其他服的成员，只做基础见习问卷）
ALTER TABLE onboarding_applications DROP CONSTRAINT IF EXISTS onboarding_applications_server_type_check;
ALTER TABLE onboarding_applications ADD CONSTRAINT onboarding_applications_server_type_check
    CHECK (server_type IS NULL OR server_type IN ('SURVIVAL','MODPACK','GUEST'));

-- 3) 白名单有效期：空 = 永久，有值 = 到期失效
ALTER TABLE whitelist_applications ADD COLUMN IF NOT EXISTS access_expires_at timestamptz;
ALTER TABLE whitelist_applications ADD COLUMN IF NOT EXISTS access_duration_days integer;

COMMENT ON COLUMN whitelist_applications.access_expires_at IS
    '白名单到期时间；NULL 表示永久。由管理员在审核通过时按 1 天~永久选定。';
COMMENT ON COLUMN whitelist_applications.access_duration_days IS
    '申请时或审核时选定的有效天数；NULL 表示永久。便于审计与续期。';

CREATE INDEX IF NOT EXISTS idx_whitelist_applications_access_expires_at
    ON whitelist_applications (access_expires_at)
    WHERE access_expires_at IS NOT NULL;
