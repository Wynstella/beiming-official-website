/**
 * 路由常量 — 路径和权限要求
 * 供 router.tsx 和导航组件引用
 */

/** 前端路由路径 */
export const ROUTES = {
  HOME: '/',
  LOGIN: '/login',
  REGISTER: '/register',

  // 公开内容
  SEARCH: '/search',
  ANNOUNCEMENTS: '/announcements',
  ANNOUNCEMENT_DETAIL: '/announcements/:id',
  GUIDES: '/guides',
  GUIDE_DETAIL: '/guides/:id',
  RESOURCES: '/resources',
  RESOURCE_DETAIL: '/resources/:id',
  SERVER_STATUS: '/status',
  MEMBERS: '/members',
  /** 成员详情（2026-12-08）：名录卡片点进来，看某人的公开档案。 */
  MEMBER_DETAIL: '/members/:memberId',
  MATERIALS: '/materials',
  MATERIAL_DETAIL: '/materials/:materialId',
  MAP: '/map',
  ACTIVITIES: '/activities',
  ACTIVITY_DETAIL: '/activities/:id',
  CALENDAR: '/calendar',
  /** 独立考试页（2026-12-04）：顶栏在未通过考核时出现入口，通过后收进个人中心 */
  EXAM: '/exam',
  /** 独立作答页：无顶栏侧栏的全屏卷面（2026-12-14）。 */
  EXAM_TAKE: '/exam/take/:sessionId',
  CHANGELOG: '/changelog',
  CHANGELOG_DETAIL: '/changelog/:id',

  // 用户中心
  PROFILE: '/me/profile',
  /** 我的内容（2026-12-08）：我的帖子 / 收藏 / 举报三合一一页。 */
  MY_CONTENT: '/me/content',
  MY_TICKETS: '/me/tickets',
  NOTIFICATIONS: '/me/notifications',
  SECURITY: '/me/security',
  ONBOARDING: '/me/onboarding',
  MY_EXAMS: '/me/exams',
  MY_WHITELIST: '/me/whitelist',
  MY_INVITATIONS: '/me/invitations',
  MESSAGES: '/me/messages',
  MY_ATTENDANCE: '/me/attendance',

  // 社区
  BOARDS: '/community',
  BOARD: '/community/boards/:boardId',
  TOPICS: '/community/topics',
  TOPIC: '/community/topics/:tag',
  POST: '/community/posts/:postId',
  NEW_POST: '/community/new',
  /** 投票列表（2026-12-09 加） */
  POLLS: '/community/polls',
  /** 发起投票（单独发起，不挂帖子） */
  NEW_POLL: '/community/polls/new',
  /** 独立投票的详情页。静态段 /new 与 :pollId 不冲突，React Router 静态优先。 */
  POLL_DETAIL: '/community/polls/:pollId',
  /** 社区管理台：审核帖子、处理举报、复查评论。HELPER 及以上。 */
  COMMUNITY_MODERATION: '/community/moderation',

  // 后台
  ADMIN: '/admin',
  ADMIN_TODOS: '/admin/todos',
  ADMIN_MODULES: '/admin/modules',
  ADMIN_MODULE: '/admin/modules/:moduleKey',
  ADMIN_AUDIT_LOGS: '/admin/audit-logs',
  ADMIN_SETTINGS: '/admin/settings',
  ADMIN_USERS: '/admin/users',
  ADMIN_CONTENT: '/admin/content',
  ADMIN_APPROVALS: '/admin/approvals',
  ADMIN_EXAMS: '/admin/exams',
  ADMIN_INVITATIONS: '/admin/invitations',
  ADMIN_WHITELIST_DIRECT: '/admin/whitelist-direct',
  ADMIN_REPORTS: '/admin/reports',
  ADMIN_BOARDS: '/admin/boards',
  ADMIN_GUIDES: '/admin/guides',
  ADMIN_MATERIALS: '/admin/materials',
  ADMIN_RESOURCES: '/admin/resources',
  ADMIN_GUIDE_DETAIL: '/admin/guides/:guideId',
  ADMIN_GUIDE_FEEDBACK: '/admin/guides/feedback',
  ADMIN_NOTIFICATIONS: '/admin/notifications',
  ADMIN_COMMENTS: '/admin/comments',

  // 运维
  OPS: '/ops',
  OPS_NODES: '/ops/nodes',
  OPS_ASSETS: '/ops/assets',
  OPS_NODE_DETAIL: '/ops/nodes/:nodeId',
  OPS_TASKS: '/ops/tasks',
  OPS_TASK_NEW: '/ops/tasks/new',
  OPS_APPROVALS: '/ops/approvals',
  OPS_AUDIT_LOGS: '/ops/audit-logs',
  OPS_SUMMARY: '/ops/summary',
  OPS_GATEWAY: '/ops/gateway',
  OPS_FILES: '/ops/files',
  OPS_LOGS: '/ops/logs',
  OPS_EXTENSIONS: '/ops/extensions',
  OPS_EXTENSION_DETAIL: '/ops/extensions/:module',
} as const

/** 需要登录才能访问的路由前缀 */
export const PROTECTED_PREFIXES = ['/me', '/admin', '/ops']

/** 需要后台角色（HELPER+）的路由前缀 */
export const ADMIN_PREFIXES = ['/admin']

/** 需要运维能力点的路由前缀 */
export const OPS_PREFIXES = ['/ops']
