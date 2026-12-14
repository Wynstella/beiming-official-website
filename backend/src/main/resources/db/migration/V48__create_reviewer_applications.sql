-- V48：阅卷人（REVIEWER）申请
--
-- 花蝉 2026-12-14 定：考核通过、并且熬过 3 周观察期转正的成员，
-- 可以在考核台前台**自己申请**成为阅卷人（协助批改新人试卷）。
--
-- 为什么单独一张表，不塞进 whitelist_applications：
--   白名单那条链路的状态机已经很长（DRAFT → PENDING_REVIEW → … → APPROVED/REMOVED，
--   外加 NEEDS_SUPPLEMENT、APPROVAL_BLOCKED、观察期判定）。阅卷人申请是**另一种申请**，
--   共用一张表会让两套状态机互相污染，查询过滤也全靠 status 魔法值硬猜。
--
-- 权限边界（沿用现有规则，不新开漏洞）：
--   · 批准申请 ≠ 直接给 HELPER。HELPER 是 auth_users.roles 里的角色，
--     改角色只有 OWNER 能操作（PUT /auth/admin/users/{id}/roles，requireOwner）。
--   · 所以这张表的 APPROVED 是「服主已同意」，真正授权由 OWNER 那一步的
--     granted_at + reviewerUserId 留下证据；未授权前 status 停在 APPROVED_PENDING_GRANT。
--   · 观察期没转正的人不能申请：3 周观察期是花蝉 2026-12-08 定的准入规则，
--     转正前连正式成员都不算，不该有批卷权。

CREATE TABLE IF NOT EXISTS reviewer_applications (
    id                    uuid PRIMARY KEY,
    application_id        text        NOT NULL UNIQUE,
    user_id               text        NOT NULL,
    display_name_snapshot text,
    -- 申请时自述：为什么想当阅卷人、能投入多少时间
    motivation            text,
    weekly_hours          integer,
    -- 关联的转正凭证：哪个白名单申请、哪次观察期判定
    whitelist_application_id text,
    probation_passed_at   timestamptz,
    status                text        NOT NULL,
    -- 审核人（服主）
    reviewer_user_id      text,
    reviewer_display_name_snapshot text,
    review_comment        text,
    -- 真正的角色授权时间（OWNER 在 auth 侧操作后回填）
    granted_at            timestamptz,
    revoked_at            timestamptz,
    revoke_reason         text,
    created_at            timestamptz NOT NULL,
    updated_at            timestamptz NOT NULL,
    submitted_at          timestamptz,
    reviewed_at           timestamptz,
    CONSTRAINT reviewer_applications_status_check CHECK (status IN (
        'DRAFT', 'PENDING_REVIEW', 'UNDER_REVIEW',
        'APPROVED_PENDING_GRANT', 'ACTIVE', 'REJECTED', 'WITHDRAWN', 'REVOKED'
    ))
);

CREATE INDEX IF NOT EXISTS idx_reviewer_applications_user
    ON reviewer_applications (user_id);
CREATE INDEX IF NOT EXISTS idx_reviewer_applications_status
    ON reviewer_applications (status, created_at DESC);

COMMENT ON TABLE reviewer_applications IS
    '阅卷人申请：转正成员自愿申请协助批卷；APPROVED_PENDING_GRANT 之后由 OWNER 在 auth 侧授权 HELPER。';
COMMENT ON COLUMN reviewer_applications.granted_at IS
    'OWNER 真正授予 HELPER 角色的时间；为空表示「已批准但还没授权」。';
