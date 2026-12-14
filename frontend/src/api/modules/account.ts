/**
 * 账号与用户中心 API — auth / profile / notification / onboarding / whitelist / exam / attendance
 * 供 pages/account/、pages/onboarding/、store/authStore.ts 引用
 */

import { get, post, put, patch, del } from '../client'
import * as ep from '../endpoints'
import { ApiError, type PageResult } from '../../types/api'
import type { CurrentUser } from '../../types/common'
import type { OpsCapability, Role } from '../../types/common'
import type { NotificationSummary } from '../../types/domain'
import type {
  AttendanceAccountView,
  ExamSessionDetailView,
  ExamSessionPage,
  ExamSessionView,
  InvitationPage,
  InvitationUsageRecordPage,
  NextActionView,
  OnboardingProgressView,
  ProfileView,
  RankingView,
  WhitelistApplicationPage,
  WhitelistApplicationView,
} from '../../types/view-models'

const ROLE_PRIORITY: Role[] = ['OWNER', 'ADMIN', 'HELPER', 'USER']

interface BackendMinecraftBinding {
  minecraftId?: string
  minecraftUuid?: string
}

export interface BackendUserSummary {
  id: string
  /** 后端 2026-12-02 起返回；老响应没有这一列时前端回落到 userId。 */
  publicId?: string | null
  createdAt?: string
  username: string
  /** `/auth/me` 从 2026-12-10 起稳定返回显示名；老响应没有时按 username 显示。 */
  displayName?: string
  roles?: string[]
  permissions?: string[]
  minecraftBinding?: BackendMinecraftBinding | null
  qqNumber?: string | null
  qqVerified?: boolean
  email?: string | null
  emailVerified?: boolean
}

interface BackendSessionPayload {
  accessToken: string
  user: BackendUserSummary
}

interface LoginResult {
  token: string
  user: CurrentUser
}

export function mapBackendUser(user: BackendUserSummary): CurrentUser {
  const roles = user.roles ?? []
  const role = ROLE_PRIORITY.find((candidate) => roles.includes(candidate)) ?? 'USER'
  const minecraftBinding = user.minecraftBinding ?? null

  return {
    userId: user.id,
    publicId: user.publicId ?? null,
    createdAt: user.createdAt,
    username: user.username,
    displayName: typeof user.displayName === 'string' && user.displayName ? user.displayName : undefined,
    role,
    permissions: (user.permissions ?? []) as OpsCapability[],
    minecraftName: minecraftBinding?.minecraftId,
    minecraftUuid: minecraftBinding?.minecraftUuid,
    qqNumber: user.qqNumber ?? null,
    qqVerified: user.qqVerified ?? false,
    email: user.email ?? null,
    emailVerified: user.emailVerified ?? false,
  }
}

function ensureObject(value: unknown): Record<string, unknown> {
  return value && typeof value === 'object' ? value as Record<string, unknown> : {}
}

// ── auth ──
export const register = async (body: unknown): Promise<LoginResult> => {
  const payload = ensureObject(body)
  // 后端 register 直接返回 accessToken + 完整 user，和 login 是同一种 payload。
  // 之前这里吞掉了 token 只当 unknown 透传，导致注册成功后还得让用户再登录一遍。
  const session = await post<BackendSessionPayload>(ep.auth.register(), {
    ...payload,
    displayName: payload.displayName ?? payload.username,
  })
  return { token: session.accessToken, user: mapBackendUser(session.user) }
}
export type LoginMfaChallenge = { mfaRequired: true; mfaTicket: string }
export const login = async (body: unknown): Promise<LoginResult | LoginMfaChallenge> => {
  const session = await post<BackendSessionPayload & { mfaRequired?: boolean; mfaTicket?: string }>(ep.auth.login(), body)
  // 已启用两步验证：密码通过只给短期票据，真正发 token 的是 /auth/login/mfa
  if (session.mfaRequired) return { mfaRequired: true, mfaTicket: session.mfaTicket ?? '' }
  return { token: session.accessToken, user: mapBackendUser(session.user) }
}
export const loginMfa = async (body: { mfaTicket: string; code: string }): Promise<LoginResult> => {
  const session = await post<BackendSessionPayload>(ep.auth.loginMfa(), body)
  return { token: session.accessToken, user: mapBackendUser(session.user) }
}
export type MfaStatus = { enabled: boolean; pendingSetup: boolean; recoveryCodesRemaining: number }
export const getMfaStatus = () => get<MfaStatus>(ep.auth.mfaStatus())
export const setupMfa = () => post<{ secret: string; otpauthUri: string }>(ep.auth.mfaSetup())
export const enableMfa = (code: string) => post<{ enabled: boolean; recoveryCodes: string[] }>(ep.auth.mfaEnable(), { code })
export const disableMfa = (password: string, code: string) => post<{ enabled: boolean }>(ep.auth.mfaDisable(), { password, code })
/**
 * 注册前发邮箱验证码，不需要登录态。
 * 花蝉 2026-12-01：注册时就绑 QQ 邮箱，以后可以用邮箱登录。
 */
export const sendRegisterEmailCode = (email: string) =>
  post<unknown>('/api/v1/auth/email/code', { email })
export const logout = () => post<unknown>(ep.auth.logout())
export const getMe = async () => mapBackendUser(await get<BackendUserSummary>(ep.auth.me()))
export const verifySession = () => get<unknown>(ep.auth.sessionVerify())
export const getMeSessions = () => get<unknown>(ep.auth.meSessions())
export const deleteMeSession = (sessionId: string) => del<unknown>(ep.auth.meSession(sessionId), { reason: 'USER_SESSION_REVOKE' })
export const changePassword = (body: unknown) => {
  const payload = ensureObject(body)
  return post<unknown>(ep.auth.mePassword(), {
    currentPassword: payload.currentPassword ?? payload.oldPassword,
    newPassword: payload.newPassword,
    reason: payload.reason ?? 'USER_PASSWORD_CHANGE',
  })
}
export const requestPasswordReset = (body: unknown) => post<unknown>(ep.auth.passwordResetRequest(), body)
export const confirmPasswordReset = (body: unknown) => post<unknown>(ep.auth.passwordResetConfirm(), body)
/**
 * 绑定游戏账号。
 *
 * 两条路径：
 * - 主路径：只传 minecraftName + minecraftPlatform，UUID 由服务端按平台去查。
 *   玩家不需要知道自己的 UUID 是多少，也不该被要求填。
 * - 兼容路径：调用方自带 minecraftId + minecraftUuid（管理员手工写入场景）时直传。
 *
 * 旧版这里强制要求 minecraftUuid 和 verificationCode，而 verificationCode 后端
 * 从未校验过——等于逼前端凑一个假验证码，主路径反而走不通。
 */
export const bindMinecraft = (body: unknown) => {
  const payload = ensureObject(body)
  if (payload.minecraftId && payload.minecraftUuid) {
    return put<unknown>(ep.auth.minecraftBinding(), {
      minecraftId: payload.minecraftId,
      minecraftUuid: payload.minecraftUuid,
    })
  }
  const name = payload.minecraftName
  const platform = payload.minecraftPlatform
  if (!name || !platform) {
    return Promise.reject(new ApiError(40001, '请选择游戏平台并填写游戏昵称'))
  }
  return put<unknown>(ep.auth.minecraftBinding(), {
    minecraftName: name,
    minecraftPlatform: platform,
  })
}
export const unbindMinecraft = () => del<unknown>(ep.auth.minecraftBinding(), { reason: 'USER_MINECRAFT_UNBIND' })

// ── profile ──
/**
 * `/profile/me` 的后端原始形状。
 *
 * <p>后端这个端点是用 `LinkedHashMap` 拼出来的（见 `ProfileModule.accountView` / `adminProfile`），
 * 不是 DTO 序列化：字段叫 `displayNameSnapshot`、`group`（对象），跟页面想要的
 * `displayName` / `groupName` 不是一套。照 `ProfileView` 直读会静默拿到 `undefined`
 * ——`tsc` 校验的是 interface，不校验运行时，所以这类错必须靠适配层拦住。
 */
interface RawMyProfile {
  memberId?: string
  displayNameSnapshot?: string | null
  avatarUrl?: string | null
  bio?: string | null
  group?: { name?: string } | null
  reviewDirection?: string | null
  modpackTags?: string[]
  onlineNow?: boolean
  milestones?: unknown[]
}

export const getMyProfile = async (): Promise<ProfileView> => {
  const raw = await get<RawMyProfile>(ep.profile.me())
  return {
    ...raw,
    displayName: typeof raw.displayNameSnapshot === 'string' ? raw.displayNameSnapshot : undefined,
    groupName: raw.group && typeof raw.group.name === 'string' ? raw.group.name : undefined,
  }
}
export const updateMyProfile = (body: unknown) => patch<unknown>(ep.profile.me(), body)

/**
 * 改昵称。只放行 displayName 一个字段，1–24 字，重名回 43111。
 * 以前这功能只有管理后台有，用户在自己档案页看得到昵称却改不了。
 */
export const updateDisplayName = (displayName: string) =>
  patch<unknown>(ep.auth.meProfile(), { displayName, reason: '用户修改昵称' })

/** 一条游玩会话。leftAt 为空表示还在线上，此时 durationSeconds 也为空。 */
export interface PlaySession {
  sessionId: string
  serverName: string
  playerName: string | null
  joinedAt: string
  leftAt: string | null
  durationSeconds: number | null
}

export interface PlaySessionsView {
  summary: {
    totalSeconds: number
    sessionCount: number
    playingNow: { serverName: string; playerName: string | null; joinedAt: string } | null
    lastPlayedAt: string | null
  }
  sessions: PlaySession[]
  page: number
  pageSize: number
  total: number
}

/** 我的游玩记录。数据由游戏服上报，官网只读，没有记录时返回空列表而不是 404。 */
export const getMyPlaySessions = (page = 1, pageSize = 20) =>
  get<PlaySessionsView>(ep.profile.mePlaySessions(), { params: { page, pageSize } })

/** 上传头像。后端只认魔术字节（png/jpg/gif/webp，≤2 MB），失败回 400/40001。 */
export const uploadAvatar = (file: File) => {
  const form = new FormData()
  form.append('file', file)
  return post<ProfileView>(ep.profile.meAvatar(), form)
}
export const deleteAvatar = (reason?: string) => del<unknown>(ep.profile.meAvatar(), { reason: reason ?? '用户清除头像' })

/**
 * 绑定 QQ / QQ 邮箱。两者可以只给一个；同给时 QQ 号前缀必须与邮箱一致。
 * 注意：后端恒回 qqVerified/emailVerified = false（腾讯没开放验证接口，仓库也没有 SMTP），
 * 界面必须如实显示「未验证」，不能用绿勾或「已绑定」话术掩盖。
 */
export const updateContacts = (body: { qqNumber?: string; email?: string; reason?: string }) =>
  patch<unknown>(ep.auth.meContacts(), body)
export const clearContact = (resetting: 'qq' | 'email', reason?: string) =>
  del<unknown>(ep.auth.meContacts(), { resetting, reason: reason ?? '用户清除联系方式' })

/** 发一封邮箱验证码（真 SMTP，未配置通道时后端回 43121，不会假装成功）。 */
export const sendEmailCode = (email: string) =>
  post<null>('/auth/me/email/code', { email })
/** 校验验证码；通过后后端把 email_verified 置 true 并返回最新用户。 */
export const verifyEmailCode = (email: string, code: string) =>
  post<unknown>('/auth/me/email/verify', { email, code })

// ── notification ──
/**
 * 后端用 `status: UNREAD|READ|ARCHIVED` 表达收件人状态，页面里的 read/archived
 * 是旧内存态的布尔口径。这里统一归一，页面只认布尔，避免直接读 status 漏字段。
 */
function mapNotification(raw: Record<string, unknown>): NotificationSummary {
  const status = typeof raw.status === 'string' ? raw.status : undefined
  const textOf = (value: unknown) => (typeof value === 'string' && value.length > 0 ? value : undefined)
  return {
    notificationId: String(raw.notificationId ?? ''),
    title: String(raw.title ?? ''),
    read: status ? status === 'READ' || status === 'ARCHIVED' : raw.read === true,
    archived: status ? status === 'ARCHIVED' : raw.archived === true,
    createdAt: String(raw.createdAt ?? ''),
    body: textOf(raw.body),
    type: textOf(raw.type),
    sourceModule: textOf(raw.sourceModule),
    riskLevel: textOf(raw.riskLevel),
    actionUrl: textOf(raw.actionUrl),
    readAt: textOf(raw.readAt),
    expiresAt: textOf(raw.expiresAt),
    deliveryStatus: textOf(raw.deliveryStatus),
  }
}

export const getMyNotifications = async (
  params?: Record<string, string | number | boolean | undefined>,
) => {
  const page = await get<PageResult<Record<string, unknown>>>(ep.notification.meList(), { params })
  return { ...page, items: page.items.map(mapNotification) }
}
export const getUnreadCount = () => get<{ unreadCount: number }>(ep.notification.meUnreadCount())
export const getNotificationDetail = (notificationId: string) => get<unknown>(ep.notification.meDetail(notificationId))
export const markNotificationRead = (notificationId: string) => patch<unknown>(ep.notification.meRead(notificationId))
export const markAllNotificationsRead = () => patch<unknown>(ep.notification.meReadAll())
export const archiveNotification = (notificationId: string) => patch<unknown>(ep.notification.meArchive(notificationId))

export type NotificationPreference = { type: string; inApp: boolean; updatedAt: string | null }
export type NotificationPreferencesView = { preferences: NotificationPreference[]; availableTypes: string[] }
export const getNotificationPreferences = () => get<NotificationPreferencesView>(ep.notification.mePreferences())
export const updateNotificationPreferences = (preferences: { type: string; inApp: boolean }[]) =>
  put<NotificationPreferencesView>(ep.notification.mePreferences(), { preferences })

// ── onboarding ──
export const getOnboardingProgress = () => get<OnboardingProgressView>(ep.onboarding.meProgress())
export const startOnboarding = () => post<unknown>(ep.onboarding.meStart())
export const confirmProfile = (body: unknown) => patch<unknown>(ep.onboarding.meProfileConfirmation(), body)
export const confirmRules = (body: unknown) => patch<unknown>(ep.onboarding.meRulesConfirmation(), body)
export const chooseDirection = (body: unknown) => patch<unknown>(ep.onboarding.meDirection(), body)
export const advanceOnboarding = () => post<unknown>(ep.onboarding.meAdvance())
export const getNextAction = () => get<NextActionView>(ep.onboarding.meNextAction())

// ── exam ──
export const getMyExamSessions = (params?: Record<string, string | number | undefined>) =>
  get<ExamSessionPage>(ep.exam.meSessions(), { params })
export const getCurrentExamSession = () => get<unknown>(ep.exam.meCurrentSession())
/**
 * 创建考试会话。文档要求 `applicationId` + `idempotencyKey`（8-80 字符）：
 * 之前这里不带 body，真发起必然 400/40001，所以「开始考试」一直没接上。
 */
/**
 * 开一场考核。
 * applicationId 自 2026-12-13 起可选：通用卷是注册后第一件事，玩家还没有入服申请
 * （花蝉 2026-11-27：「开始考试……不需要有入服申请」）。方向卷仍然必须带。
 */
export const createExamSession = (body: { applicationId?: string; stage?: 'GENERAL' | 'DIRECTION'; idempotencyKey: string }) =>
  post<unknown>(ep.exam.meSessions(), body)
export const getExamPaper = (sessionId: string) => get<unknown>(ep.exam.meSessionPaper(sessionId))
export const saveExamAnswers = (sessionId: string, body: unknown) => put<unknown>(ep.exam.meSessionAnswers(sessionId), body)
/**
 * 交卷（2026-12-14 修）。
 *
 * 后端 `submit` 走 `answerList(body)` → 必须带 `answers` 数组，否则
 * `objectList` 直接抛 `400 / 40001`（前端文案「填写内容不符合要求」），
 * 表现就是「点提交没反应，顶上冒一行红字」。
 * 这里必须把答案一起递过去，不能只剩 sessionId。
 */
export const submitExam = (sessionId: string, body: unknown) =>
  post<unknown>(ep.exam.meSessionSubmit(sessionId), body)
export const supplementExam = (sessionId: string, body: unknown) => patch<unknown>(ep.exam.meSessionSupplement(sessionId), body)
export const getExamResult = (sessionId: string) => get<unknown>(ep.exam.meSessionResult(sessionId))

// ── 阅卷人申请（花蝉 2026-12-14 定）──
// 规则：考核通过 + 3 周观察期转正的成员，可以自己在考核台申请成为阅卷人。
// 批准之后角色由服主授权（HELPER 只能 OWNER 给），所以状态里有个
// APPROVED_PENDING_GRANT「已通过、待服主授权」——这不是失败，别当失败显示。
export interface ReviewerEligibility {
  eligible: boolean
  reason: string | null
  alreadyReviewer: boolean
  probationPassed: boolean
  probationPassedAt: string | null
  whitelistApplicationId: string | null
}

export interface ReviewerApplication {
  applicationId: string
  displayName: string | null
  motivation: string | null
  weeklyHours: number | null
  status: string
  statusLabel: string
  reviewComment: string | null
  createdAt: string | null
  submittedAt: string | null
  reviewedAt: string | null
  grantedAt: string | null
  needsOwnerGrant: boolean
  reviewerDisplayName?: string | null
}

// 阅卷人路径统一走 ep.reviewer，别在这里手写 '/reviewers/…'：
// 手写会漏掉 /api/v1 前缀，请求打到静态资源兜底，返回 index.html 的 200 —— 前端只看到
// 「服务器返回异常响应（HTTP 200）」，看不出是路由写错了。
export const getReviewerEligibility = () =>
  get<ReviewerEligibility>(ep.reviewer.meEligibility())
export const getMyReviewerApplication = () =>
  get<{ application: ReviewerApplication | null; eligibility: ReviewerEligibility }>(
    ep.reviewer.meApplication(),
  )
export const submitReviewerApplication = (body: { motivation: string; weeklyHours?: number }) =>
  post<ReviewerApplication>(ep.reviewer.meApplication(), body)
export const withdrawReviewerApplication = () =>
  patch<ReviewerApplication>(ep.reviewer.meWithdraw(), {})


// ── whitelist ──
export const getMyWhitelistApplications = () => get<WhitelistApplicationPage>(ep.whitelist.meApplications())
export const getCurrentWhitelistApplication = () => get<unknown>(ep.whitelist.meCurrentApplication())
export const createWhitelistApplication = (body: unknown) => post<unknown>(ep.whitelist.meApplications(), body)
export const getWhitelistApplication = (applicationId: string) => get<unknown>(ep.whitelist.meApplication(applicationId))
export const updateWhitelistApplication = (applicationId: string, body: unknown) => patch<unknown>(ep.whitelist.meApplication(applicationId), body)
export const submitWhitelist = (applicationId: string) => post<unknown>(ep.whitelist.meSubmit(applicationId))
export const supplementWhitelist = (applicationId: string, body: unknown) => patch<unknown>(ep.whitelist.meSupplement(applicationId), body)
export const withdrawWhitelist = (applicationId: string) => patch<unknown>(ep.whitelist.meWithdraw(applicationId))
export const getWhitelistResult = (applicationId: string) => get<unknown>(ep.whitelist.meResult(applicationId))
/** 阅卷人视图：需要我批阅的会话（按状态过滤）。 */
export const getAdminExamSessions = (params?: Record<string, string | number | undefined>) =>
  get<ExamSessionPage>(ep.exam.adminSessions(), { params })

/**
 * 统一发卷的返回。
 *
 * 后端逐条容错：某个申请状态不对（还没审核通过、通用卷没过）只会进 skipped，
 * 不会让整批 4xx —— 所以 issuedTotal 和 skippedTotal 可能同时大于 0。
 */
export interface UnifiedIssueResult {
  stage: string
  issued: ExamSessionView[]
  skipped: Array<{ applicationId: string; code: number; message: string }>
  issuedTotal: number
  skippedTotal: number
}

/**
 * 管理员统一发卷（origin=UNIFIED）。
 *
 * 两个后端硬校验，前端别省：
 * - `reason` 必填，进审计
 * - `idempotencyKey` 长度必须 8~80，短了直接 `400 invalid idempotency key`
 */
export const createUnifiedExamSessions = (body: {
  stage: 'GENERAL' | 'DIRECTION'
  applications: string[]
  reason: string
  idempotencyKey: string
}) => post<UnifiedIssueResult>(ep.exam.adminUnifiedSessions(), body)
/** 阅卷详情：整张卷子 + 考生作答 + 标准答案，只有 ADMIN / OWNER 能提交阅卷。 */
export const getAdminExamSession = (sessionId: string) =>
  get<ExamSessionDetailView>(ep.exam.adminSession(sessionId))
/**
 * 人工阅卷。
 *
 * 后端 manualReview 的硬性要求：result 只能是 PASSED / FAILED、publicComment 必填、
 * manualScores 至少一条且每题分数不得超过该题满分；另外还要一个 reason 写审计日志。
 * 这些字段由调用方显式传入，不在这一层替用户猜默认值。
 */
export const manualReviewExam = (sessionId: string, body: unknown) =>
  patch<ExamSessionDetailView>(ep.exam.adminManualReview(sessionId), body)

/**
 * 放行重考（花蝉 2026-12-04 定的口径：考试没过的人不能自己重考，要等人放行）。
 * 只对 result === 'FAILED' 的卷子有效，且只给 ADMIN/OWNER。
 */
export const allowExamRetake = (sessionId: string, body: { idempotencyKey: string; reason: string }) =>
  patch<ExamSessionDetailView>(ep.exam.adminAllowRetake(sessionId), body)

/**
 * 剔除考核资格（花蝉 2026-12-05：只重置考核，不改 profile 的 REMOVED）。
 *
 * 只对 result === 'PASSED' 且还没生成白名单交接的场次有效：本场改回 FAILED，
 * 同时放行重考，成员身份、白名单状态一概不动。只给 ADMIN/OWNER。
 */
export const revokeExamQualification = (
  sessionId: string,
  body: { idempotencyKey: string; reason: string },
) => patch<ExamSessionDetailView>(ep.exam.adminRevokeQualification(sessionId), body)
/** 管理员视图：全体白名单申请（按状态过滤，用于「待审」「已通过」两段）。 */
export const getAdminWhitelistApplications = (params?: Record<string, string | number | undefined>) =>
  get<WhitelistApplicationPage>(ep.whitelist.adminApplications(), { params })
/** 管理员详情：比列表多审核意见、补材料记录与内部备注。 */
export const getAdminWhitelistApplication = (applicationId: string) =>
  get<WhitelistApplicationView>(ep.whitelist.adminApplication(applicationId))
/**
 * 通过 / 驳回 / 要求补材料。
 *
 * 三条都是 PATCH 且都要求 reason（写审计日志）；通过和驳回另有用户可见的
 * reviewComment，要求补材料用的是 publicComment。少传任何一个后端都回 400/40001。
 */
export const approveWhitelistApplication = (applicationId: string, body: unknown) =>
  patch<WhitelistApplicationView>(ep.whitelist.adminApprove(applicationId), body)
export const rejectWhitelistApplication = (applicationId: string, body: unknown) =>
  patch<WhitelistApplicationView>(ep.whitelist.adminReject(applicationId), body)
export const requestWhitelistSupplement = (applicationId: string, body: unknown) =>
  patch<WhitelistApplicationView>(ep.whitelist.adminRequestSupplement(applicationId), body)

// ── invitation（用户侧，只读） ──
/**
 * 我发出的邀请码。普通 USER 调用恒为空 —— 发码仍只允许 ADMIN / OWNER，
 * 页面必须把这件事写清楚，不能让玩家以为这里能发码。
 */
export const getMyInvitations = (page = 1, pageSize = 20) =>
  get<InvitationPage>(ep.auth.meInvitations(), { params: { page, pageSize } })

/**
 * 某张码的使用记录。别人的码与不存在的码后端一律回 404/43101（防枚举），
 * 页面只对列表里自己的码调用，不做 id 猜测。
 */
export const getMyInvitationUsageRecords = (invitationId: string, page = 1, pageSize = 10) =>
  get<InvitationUsageRecordPage>(ep.auth.meInvitationUsageRecords(invitationId), { params: { page, pageSize } })

// ── attendance ──
export const getLeaderboard = () => get<unknown>(ep.attendance.leaderboard())
/**
 * @deprecated 2026-12-02 花蝉明确舍弃考勤积分（「玩服务器又不是上班」）。
 * 用户中心的「考勤」入口已改成「游玩记录」页，前端不再调用这两个接口。
 * 后端 attendance 模块暂未删除（不属本轮范围），确认后台没有依赖后再一起清。
 */
export const getMyAttendanceAccount = () => get<AttendanceAccountView>(ep.attendance.meAccount())
export const getMyAttendanceLedger = (params?: Record<string, string | number | boolean | undefined>) => get<unknown>(ep.attendance.meLedger(), { params })
export const getMyContributions = () => get<unknown>(ep.attendance.meContributions())
export const getMyRanking = () => get<RankingView>(ep.attendance.meRanking())

/** 个人数据导出：一次拿全，前端自己落成 JSON 文件。 */
export type DataExportSection = { section: string; data: unknown; truncated: boolean }
export type DataExportView = { generatedAt: string; userId: string; sections: DataExportSection[] }
export const exportMyData = () => get<DataExportView>(ep.me.dataExport())
