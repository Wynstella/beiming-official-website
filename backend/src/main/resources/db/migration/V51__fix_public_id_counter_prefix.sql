-- 修正 public_id 计数器键不一致（2026-12-14 注册 50000 事故）。
--
-- 事故：V27 用 split_part(public_id, '-', 1) 把计数器主键写成「丙午」（不带横杠），
-- 运行时 nextPublicId() 用的前缀是 ganzhi + "-"，即「丙午-」。两边对不上，
-- 运行时查不到行就新建一行从 1 起算，第一次分配拿到 丙午-0001，
-- 而 huachan 已占该号 → 撞 uq_auth_users_public_id → 兜底成 50000。
--
-- 修法：
--   1. 统一成带横杠的键（与运行时一致），旧的裸干支行并入后删除。
--   2. 把计数器的序号顶上「库里该前缀已用过的最大号」，这样下次分配
--      不会落到已占用的号上。
--   3. 运行时另有兜底（nextPublicIdSeq 分配后验占位），迁移漏了也不会 500。

-- 1) 统一键格式：裸干支 → 带横杠
INSERT INTO auth_public_id_counters (prefix, last_seq, updated_at)
SELECT prefix || '-', last_seq, updated_at
FROM auth_public_id_counters
WHERE prefix NOT LIKE '%-'
ON CONFLICT (prefix) DO UPDATE
    SET last_seq   = GREATEST(auth_public_id_counters.last_seq, EXCLUDED.last_seq),
        updated_at = now();

DELETE FROM auth_public_id_counters WHERE prefix NOT LIKE '%-';

-- 2) 让计数器不低于库里已用过的最大序号。
--    只统计 1~8999 的正式号段：9001+ 是 seed 账号手工写死的测试段，
--    真实注册不该被它顶到 9xxx（知识库 2026-12-04 已核过这个口径）。
INSERT INTO auth_public_id_counters (prefix, last_seq, updated_at)
SELECT split_part(public_id, '-', 1) || '-',
       MAX(split_part(public_id, '-', 2)::int),
       now()
FROM auth_users
WHERE public_id ~ '^[^-]+-[0-9]{4}$'
  AND split_part(public_id, '-', 2)::int < 9000
GROUP BY 1
ON CONFLICT (prefix) DO UPDATE
    SET last_seq   = GREATEST(auth_public_id_counters.last_seq, EXCLUDED.last_seq),
        updated_at = now();
