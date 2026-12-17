-- 指南投稿待审通知的 action_url 从公开页改回后台详情（2026-12-17）
--
-- 背景：投稿提交后给管理员/协助者发的「有新的指南投稿待审核」通知，action_url 写成了
-- /guides/<guideId>（公开详情）。但稿件此刻是 PENDING_REVIEW，公开详情只放行
-- PUBLISHED 且 PUBLIC，点「去处理」必得 404/43900，前端显示「这篇指南不存在，或还没有公开」。
-- 同批的「指南有修改」「指南有撤回」「收到一条修正建议」都指向后台 /admin/guides/...，
-- 只有投稿这条写错端。代码已改（GuideModule.submitMyArticle），这里把历史通知一并回填，
-- 已发出、还没被点开的错链不用重新投一次稿。
UPDATE notification_messages
SET action_url = '/admin/guides/' || source_id
WHERE source_module = 'GUIDE'
  AND source_id IS NOT NULL
  AND action_url = '/guides/' || source_id
  AND title LIKE '有新的指南投稿待审核%';
