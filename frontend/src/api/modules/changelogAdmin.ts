/**
 * 更新日志后台接口 —— 建版本、改内容、走状态机、发布。
 *
 * 后端 `ChangelogModule` 早就写全了（23 个端点、完整状态机、4 个测试类），
 * 前端一直只有 4 个只读封装，等于这套能力躺在库里没人调用。这里补齐写侧。
 *
 * 三条后端校验必须先在表单里拦住，别让人点了按钮才看见英文错误码：
 *
 * 1. `reason` 必填（进审计）。
 * 2. `idempotencyKey` 长度 8~80 —— 这里统一生成，调用方不用管。
 * 3. `groups` 不能为空，且**每组必须有至少一个 item**（`49315`）。
 *    只建一个空分组、不填条目，后端会拒。
 *
 * 另外 `SECURITY` 类型必须有 `securityPublicSummary`，且不能含敏感词
 * （`49314`）—— 安全公告对外只说「修了哪类问题」，不写细节，这层由后端判。
 */

import { get, patch, post } from '../client'
import * as ep from '../endpoints'
import type { PageResult } from '../../types/api'

/** 分组类型。后端 `parseGroups` 的枚举，不能自己编新值。 */
export type ChangelogGroupType =
  | 'ADDED'
  | 'CHANGED'
  | 'DEPRECATED'
  | 'REMOVED'
  | 'FIXED'
  | 'SECURITY'
  | 'PERFORMANCE'
  | 'KNOWN_ISSUE'

/** 版本类型。 */
export type ChangelogReleaseType =
  | 'SERVER_VERSION'
  | 'PLUGIN_CHANGE'
  | 'RULE_CHANGE'
  | 'RESOURCE_PACK'
  | 'MAP_UPDATE'
  | 'MAINTENANCE'
  | 'SECURITY'
  | 'OTHER'

export type ChangelogStatus =
  | 'DRAFT'
  | 'PENDING_REVIEW'
  | 'APPROVED'
  | 'REJECTED'
  | 'NEEDS_CHANGES'
  | 'PUBLISHED'
  | 'OFFLINE'
  | 'ARCHIVED'
  | 'DELETED'

export type ChangelogImpact = 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL'
export type ChangelogVisibility = 'PUBLIC' | 'MEMBER_ONLY' | 'STAFF_ONLY'

export interface ChangelogItem {
  itemId?: string
  title: string
  description?: string
  severity?: string
  component?: string
  publicSafe?: boolean
  sortOrder?: number
}

export interface ChangelogGroup {
  groupId?: string
  type: ChangelogGroupType
  title?: string
  description?: string
  items: ChangelogItem[]
}

/** 后台视图（`adminView()`），比公开视图多出状态、归属和内部备注。 */
export interface AdminChangelogRelease {
  releaseId: string
  slug: string
  versionName: string
  title: string
  summary?: string | null
  body?: string | null
  type: ChangelogReleaseType
  status: ChangelogStatus
  visibility: ChangelogVisibility
  impactLevel: ChangelogImpact
  releasedAt?: string | null
  effectiveAt?: string | null
  minecraftVersion?: string | null
  pluginVersions?: Record<string, string> | null
  resourcePackVersions?: Record<string, string> | null
  mapVersion?: string | null
  groups?: ChangelogGroup[]
  compatibilityNotes?: string[] | null
  knownIssues?: string[] | null
  rollbackNotes?: string | null
  securityPublicSummary?: string | null
  createdBy?: string | null
  updatedBy?: string | null
  reviewedBy?: string | null
  internalNote?: string | null
  createdAt?: string | null
  updatedAt?: string | null
}

export interface AdminChangelogListParams {
  page?: number
  pageSize?: number
  keyword?: string
  type?: string
  status?: string
  visibility?: string
  impactLevel?: string
  sort?: 'updatedAt_desc' | 'releasedAt_desc' | 'releasedAt_asc' | 'impactLevel_desc'
}

export async function listAdminReleases(params?: AdminChangelogListParams) {
  return get<PageResult<AdminChangelogRelease>>(ep.changelog.adminReleases(), {
    params: params as Record<string, string | number | undefined>,
  })
}

/** 单条详情多带书签数、依赖状态和最近审计 —— 详情侧栏用得上。 */
export async function getAdminRelease(releaseId: string) {
  return get<{
    release: AdminChangelogRelease
    bookmarksTotal?: number
    dependencySummary?: Record<string, string>
    recentAudits?: Array<{ action: string; status: string; createdAt?: string; actorUserId?: string }>
  }>(ep.changelog.adminRelease(releaseId))
}

/** 新建入参。`groups` 至少一组、每组至少一条。 */
export interface CreateReleasePayload {
  slug: string
  versionName: string
  title: string
  type: ChangelogReleaseType
  groups: ChangelogGroup[]
  reason: string
  summary?: string
  body?: string
  visibility?: ChangelogVisibility
  impactLevel?: ChangelogImpact
  minecraftVersion?: string
  securityPublicSummary?: string
  knownIssues?: string[]
  compatibilityNotes?: string[]
  rollbackNotes?: string
}

/**
 * slug 只能是小写字母、数字和连字符。中文标题转不了拼音，所以让填表的人自己起，
 * 界面里给例子（`v1-8-0`、`autumn-update`），不猜。
 */
const SLUG_RE = /^[a-z0-9][a-z0-9-]{1,99}$/

export function isValidSlug(slug: string) {
  return SLUG_RE.test(slug)
}

export async function createAdminRelease(payload: CreateReleasePayload) {
  return post<AdminChangelogRelease>(ep.changelog.adminReleases(), {
    ...payload,
    idempotencyKey: `create-release-${payload.slug}-${Date.now()}`,
  })
}

export async function patchAdminRelease(
  releaseId: string,
  payload: Partial<CreateReleasePayload>,
) {
  return patch<AdminChangelogRelease>(ep.changelog.adminRelease(releaseId), payload)
}

export type ChangelogAction =
  | 'submit'
  | 'approve'
  | 'reject'
  | 'request-changes'
  | 'publish'
  | 'offline'
  | 'archive'
  | 'delete'

/**
 * 状态流转。后端状态机：
 *
 *   submit          DRAFT / NEEDS_CHANGES / REJECTED → PENDING_REVIEW
 *   approve         PENDING_REVIEW → APPROVED
 *   reject          PENDING_REVIEW → REJECTED
 *   request-changes PENDING_REVIEW → NEEDS_CHANGES
 *   publish         APPROVED / OFFLINE → PUBLISHED（会先校验 groups 非空）
 *   offline         PUBLISHED → OFFLINE
 *   archive         DRAFT / REJECTED / NEEDS_CHANGES / OFFLINE → ARCHIVED
 *   delete          软删，落 DELETED
 *
 * 界面按当前状态决定显示哪几个按钮，别把不合法动作摆出来。
 */
export async function transitionAdminRelease(
  releaseId: string,
  action: ChangelogAction,
  payload: { reason: string; publicComment?: string },
) {
  return patch<AdminChangelogRelease>(ep.changelog.adminAction(releaseId, action), {
    reason: payload.reason,
    ...(payload.publicComment ? { publicComment: payload.publicComment } : {}),
    idempotencyKey: `${action}-${releaseId}-${Date.now()}`,
  })
}

/** 当前状态下允许的动作 —— 抽屉和侧栏共用这一份，避免两处判断写岔。 */
export function allowedActionsFor(status: ChangelogStatus): ChangelogAction[] {
  switch (status) {
    case 'DRAFT':
    case 'NEEDS_CHANGES':
    case 'REJECTED':
      return ['submit', 'archive']
    case 'PENDING_REVIEW':
      return ['approve', 'reject', 'request-changes']
    case 'APPROVED':
      return ['publish']
    case 'PUBLISHED':
      return ['offline']
    case 'OFFLINE':
      return ['publish', 'archive']
    case 'ARCHIVED':
      return []
    default:
      return []
  }
}

/** 动作的中文名与危险程度（危险的要二次确认）。 */
export const ACTION_META: Record<ChangelogAction, { label: string; danger?: boolean; hint: string }> = {
  submit: { label: '提交审核', hint: '提交后内容锁定，等管理员处理' },
  approve: { label: '通过', hint: '通过后还需一步「发布」才会公开' },
  reject: { label: '驳回', hint: '驳回后作者可以改完重新提交' },
  'request-changes': { label: '要求修改', hint: '比驳回缓和，作者改完直接回到草稿' },
  publish: { label: '发布', hint: '发布后对可见范围内的所有人开放' },
  offline: { label: '下线', hint: '下线后公开页面不再显示，可再发布', danger: true },
  archive: { label: '归档', hint: '归档后不再出现在常规列表', danger: true },
  delete: { label: '删除', hint: '软删除，审计里仍留痕', danger: true },
}
