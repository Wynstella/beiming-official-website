/**
 * 指南后台接口 —— 编辑文章、看版本、撤回、处理用户提的修正建议。
 *
 * 后端每个写操作都要求 `reason`（审计用，1~200 字），撤回还额外受 7 天窗口限制
 * （超过 7 天的版本回 `409/43916`）。页面必须先把这两条拦在表单里，
 * 别让人点了按钮才看到英文错误码。
 */

import { get, patch, post } from '../client'
import * as ep from '../endpoints'
import type { PageResult } from '../../types/api'

/** 后台文章视图，字段与 `adminView()` 对应。 */
export interface AdminGuideArticle {
  guideId: string
  slug: string
  title: string
  summary?: string | null
  body?: string | null
  status: string
  visibility: string
  type: string
  categoryId?: string | null
  category?: { categoryId: string; name: string } | null
  tags?: string[]
  audience?: string[]
  currentVersion: number
  publishedAt?: string | null
  updatedAt?: string | null
  verifiedAt?: string | null
  expiresAt?: string | null
  createdBy?: string | null
  updatedBy?: string | null
}

export interface GuideVersionItem {
  version: number
  sourceAction: string
  createdAt: string
  createdBy: string
  reason?: string | null
  restoredFromVersion?: number | null
}

export interface GuideFeedbackItem {
  feedbackId: string
  guideId: string
  guideVersion: number
  type: string
  status: string
  message?: string | null
  anchor?: string | null
  actorUserId: string
  actorDisplayNameSnapshot?: string | null
  resolvedBy?: string | null
  resolutionNote?: string | null
  createdAt: string
  resolvedAt?: string | null
  /** 玩家随建议一起提上来的修改稿；没有就是普通建议 */
  suggestedBody?: string | null
  suggestedFromVersion?: number | null
  appliedGuideId?: string | null
}

export async function listAdminGuides(params?: Record<string, string | number | undefined>) {
  return get<PageResult<AdminGuideArticle>>(ep.guide.adminArticles(), { params })
}

export async function getAdminGuide(guideId: string) {
  return get<AdminGuideArticle>(ep.guide.adminArticle(guideId))
}

/** 保存正文改动。`reason` 是审计必填项。 */
export async function patchAdminGuide(guideId: string, payload: {
  title?: string
  summary?: string
  body?: string
  reason: string
  idempotencyKey?: string
}) {
  return patch<AdminGuideArticle>(ep.guide.adminArticle(guideId), payload)
}

export async function listGuideVersions(guideId: string) {
  return get<{ items?: GuideVersionItem[] }>(ep.guide.adminVersions(guideId))
}

/** 撤回到某个历史版本。超过 7 天的版本后端会拒绝。 */
export async function restoreGuideVersion(guideId: string, version: number, reason: string) {
  return patch<AdminGuideArticle>(ep.guide.adminRestore(guideId, version), {
    reason,
    idempotencyKey: `restore-${guideId}-${version}-${Date.now()}`,
  })
}

export async function listGuideFeedback(params?: Record<string, string | number | undefined>) {
  return get<PageResult<GuideFeedbackItem>>(ep.guide.adminFeedback(), { params })
}

export async function resolveGuideFeedback(feedbackId: string, reason: string, resolutionNote?: string) {
  return patch<GuideFeedbackItem>(ep.guide.adminFeedbackResolve(feedbackId), {
    reason,
    resolutionNote: resolutionNote ?? null,
    idempotencyKey: `fb-resolve-${feedbackId}-${Date.now()}`,
  })
}

/** 采纳一份带修改稿的建议并把稿子应用成正文（走版本与审计，可在版本记录里撤回）。 */
export async function applyGuideFeedback(feedbackId: string, payload: { reason: string; resolutionNote?: string; title?: string }) {
  return patch<GuideFeedbackItem>(`/api/v1/guides/admin/feedback/${feedbackId}/adopt`, {
    ...payload,
    idempotencyKey: `fbapply-${feedbackId}-${Date.now()}`,
  })
}

export async function ignoreGuideFeedback(feedbackId: string, reason: string, resolutionNote?: string) {
  return patch<GuideFeedbackItem>(ep.guide.adminFeedbackIgnore(feedbackId), {
    reason,
    resolutionNote: resolutionNote ?? null,
    idempotencyKey: `fb-ignore-${feedbackId}-${Date.now()}`,
  })
}

/** 普通用户提交修正建议，走公开接口。 */
export async function submitGuideFeedback(
  guideId: string,
  payload: { type: string; message?: string; anchor?: string; suggestedBody?: string },
) {
  return post<GuideFeedbackItem>(ep.guide.feedback(guideId), {
    ...payload,
    idempotencyKey: `fb-${guideId}-${Date.now()}`,
  })
}

/** 新建文章的入参。后端 `validateGuideBody(body, true)` 的必填项都在这里。 */
export interface CreateGuidePayload {
  slug: string
  title: string
  /** 15 种类型之一；SERVER_RULE 必须带 ruleVersion */
  type: string
  body: string
  categoryId: string
  reason: string
  summary?: string
  tags?: string[]
  audience?: string[]
  visibility?: string
  pinned?: boolean
  ruleVersion?: string
}

/** 新建指南。成功返回后台视图（含 guideId 与 currentVersion）。 */
export async function createAdminGuide(payload: CreateGuidePayload) {
  return post<AdminGuideArticle>(ep.guide.adminArticles(), {
    ...payload,
    idempotencyKey: `create-${payload.slug}-${Date.now()}`,
  })
}

export type GuideTransition =
  | 'submit-review'
  | 'approve'
  | 'reject'
  | 'request-changes'
  | 'publish'
  | 'offline'
  | 'archive'

/**
 * 状态流转。后端状态机：
 * submit-review: DRAFT/REJECTED/NEEDS_CHANGES → PENDING_REVIEW
 * approve/reject/request-changes: 只在 PENDING_REVIEW 上可用，其中 request-changes 必须带 publicComment
 * publish: APPROVED/OFFLINE → PUBLISHED；offline: PUBLISHED → OFFLINE
 * archive: DRAFT/REJECTED/NEEDS_CHANGES/OFFLINE → ARCHIVED
 */
export async function transitionAdminGuide(
  guideId: string,
  action: GuideTransition,
  payload: { reason: string; publicComment?: string },
) {
  return patch<AdminGuideArticle>(`${ep.guide.adminArticle(guideId)}/${action}`, {
    reason: payload.reason,
    ...(payload.publicComment ? { publicComment: payload.publicComment } : {}),
    idempotencyKey: `${action}-${guideId}-${Date.now()}`,
  })
}

/**
 * ── 用户投稿 ────────────────────────────────────────────────────────────
 * 走 `/guides/me/articles`，和后台上传共用同一套状态机，但权限只到
 * 「建草稿 / 改自己的草稿 / 提交审核」；通过、驳回、发布都在 admin 侧。
 * 归属由后端按 `createdBy` 判断，改别人的会回 403/43903。
 */
export async function listMyGuides() {
  return get<{ items: AdminGuideArticle[] }>(ep.guide.myArticles())
}

export async function createMyGuide(payload: CreateGuidePayload) {
  return post<AdminGuideArticle>(ep.guide.myArticles(), {
    ...payload,
    idempotencyKey: `my-${payload.slug}-${Date.now()}`,
  })
}

export async function patchMyGuide(
  guideId: string,
  payload: {
    title?: string
    summary?: string
    body?: string
    categoryId?: string
    /** 后端的 copyGuideFields 认 type，之前前端把它限死了，编辑时改不了类型 */
    type?: string
    reason: string
  },
) {
  return patch<AdminGuideArticle>(ep.guide.myArticle(guideId), payload)
}

/** 提交审核。提交后就不能自己改了，只能等管理员。 */
export async function submitMyGuide(guideId: string, reason: string) {
  return patch<AdminGuideArticle>(`${ep.guide.myArticle(guideId)}/submit-review`, { reason })
}

/**
 * 建章节（指南分类）。
 *
 * 后端 `/guides/admin/categories` 只放 ADMIN/OWNER；`reason` 必填（进审计）。
 * slug 只能用 `[a-z0-9-]`，惯例带 `guide-` 前缀（`content_categories` 一表两用，
 * 公告那边靠 `notice-` 区分）。
 */
export async function createGuideCategory(payload: {
  name: string
  slug: string
  description?: string
  sortOrder?: number
  reason: string
}) {
  return post<{ categoryId: string; name: string; slug: string }>(ep.guide.adminCategories(), payload)
}
