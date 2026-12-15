/**
 * 内容后台 API —— 列表、详情与全部写操作。
 *
 * 为什么另开一个文件而不是复用 `admin.ts` 里的 content 包装：那一组
 * `publishContent` / `offlineContent` 是不带请求体的 PATCH，而后端 `ContentStore`
 * 里每条状态流转都先 `requireReason(body)` —— 没有 body.reason 一律 400/40001，
 * 点下去只会「看着成功、实际报错」。这里按后端真实契约重新声明请求体，
 * 字段名逐个对过 `ContentModule.java` 的 `createItem` / `patchItem` /
 * `submitReview` / `publish` / `offline` / `archive` / `softDelete`。
 *
 * 类型同样按后端 `adminItemMap` 手写：该响应是 Map 拼的，仓库里的
 * `AdminContentView` 只有标题/状态/分类字符串，直接套会读到 undefined。
 */

import { get, patch, post } from '../client'

/** 后端 `ContentItem.status` 的全部取值（含软删除）。 */
export type AdminContentStatus =
  | 'DRAFT'
  | 'PENDING_REVIEW'
  | 'APPROVED'
  | 'REJECTED'
  | 'NEEDS_CHANGES'
  | 'OFFLINE'
  | 'ARCHIVED'
  | 'DELETED'

/** 后端 `validateCreateBody` 放行的类型；创建后 PATCH 不接受修改。 */
export type AdminContentType =
  | 'ANNOUNCEMENT'
  | 'ARTICLE'
  | 'PAGE'
  | 'PHOTO'
  | 'MEMBER_WORK'
  | 'PROGRESS'
  | 'ACHIEVEMENT'
  | 'MILESTONE'
  | 'TOPIC_ENTRY'

export type AdminContentVisibility = 'PUBLIC' | 'MEMBER_ONLY' | 'PRIVATE'

export interface AdminContentItem {
  contentId: string
  type: AdminContentType
  status: AdminContentStatus
  visibility: AdminContentVisibility
  slug: string
  title: string
  summary: string | null
  body: string
  coverUrl: string | null
  categoryId: string | null
  tagIds: string[]
  authorUserId: string | null
  /** 作者显示名快照；作者改名后这里仍是提交时的名字，缺省时页面不回填作者 id。 */
  authorDisplayNameSnapshot: string | null
  reviewOpinion: string | null
  submittedAt: string | null
  reviewedAt: string | null
  publishedAt: string | null
  createdAt: string
  updatedAt: string
  deletedAt: string | null
}

export interface AdminContentList {
  items: AdminContentItem[]
  page: number
  pageSize: number
  total: number
}

export interface AdminContentCategory {
  categoryId: string
  name: string
  slug: string
  archived?: boolean
}

/** 所有写操作都必须带审计理由，1~200 字，超出后端 400/40001。 */
export interface ContentReasonBody {
  reason: string
}

export interface ContentCreateBody extends ContentReasonBody {
  type: AdminContentType
  slug: string
  title: string
  body: string
  summary?: string
  /** 新建时 null 与不传等价（都是未分类）。 */
  categoryId?: string | null
  visibility?: AdminContentVisibility
  /** 同一把钥匙重放返回原结果，防止双击建出两条。 */
  idempotencyKey?: string
}

export interface ContentUpdateBody extends ContentReasonBody {
  slug?: string
  title?: string
  summary?: string
  body?: string
  /** 传 null 才是「清空分类」；不传这个键后端保留旧值，空串会被当成 categoryId 查不到 404。 */
  categoryId?: string | null
  coverUrl?: string
  visibility?: AdminContentVisibility
}

/** 审核三兄弟（通过 / 驳回 / 要求修改）都要求审核意见，会随通知发给作者。 */
export interface ContentReviewBody extends ContentReasonBody {
  reviewOpinion: string
}

export interface ContentPublishBody extends ContentReasonBody {
  visibleFrom?: string
  visibleUntil?: string
}

type Query = Record<string, string | number | boolean | undefined>

/** 列表。后端只支持单状态精确匹配，`status=ALL` 这类聚合值会查不到任何东西。 */
export const listAdminContent = (params?: Query) =>
  get<AdminContentList>('/api/v1/content/admin/items', { params })

export const getAdminContentItem = (contentId: string) =>
  get<AdminContentItem>(`/api/v1/content/admin/items/${encodeURIComponent(contentId)}`)

export const createAdminContent = (body: ContentCreateBody) =>
  post<AdminContentItem>('/api/v1/content/admin/items', body)

export const updateAdminContent = (contentId: string, body: ContentUpdateBody) =>
  patch<AdminContentItem>(`/api/v1/content/admin/items/${encodeURIComponent(contentId)}`, body)

export const submitContentReview = (contentId: string, body: ContentReasonBody) =>
  patch<AdminContentItem>(`/api/v1/content/admin/items/${encodeURIComponent(contentId)}/submit-review`, body)

export const approveAdminContent = (contentId: string, body: ContentReviewBody) =>
  patch<AdminContentItem>(`/api/v1/content/admin/items/${encodeURIComponent(contentId)}/approve`, body)

export const rejectAdminContent = (contentId: string, body: ContentReviewBody) =>
  patch<AdminContentItem>(`/api/v1/content/admin/items/${encodeURIComponent(contentId)}/reject`, body)

export const requestContentChanges = (contentId: string, body: ContentReviewBody) =>
  patch<AdminContentItem>(`/api/v1/content/admin/items/${encodeURIComponent(contentId)}/request-changes`, body)

export const publishAdminContent = (contentId: string, body: ContentPublishBody) =>
  patch<AdminContentItem>(`/api/v1/content/admin/items/${encodeURIComponent(contentId)}/publish`, body)

export const offlineAdminContent = (contentId: string, body: ContentReasonBody) =>
  patch<AdminContentItem>(`/api/v1/content/admin/items/${encodeURIComponent(contentId)}/offline`, body)

export const archiveAdminContent = (contentId: string, body: ContentReasonBody) =>
  patch<AdminContentItem>(`/api/v1/content/admin/items/${encodeURIComponent(contentId)}/archive`, body)

export const deleteAdminContent = (contentId: string, body: ContentReasonBody) =>
  patch<AdminContentItem>(`/api/v1/content/admin/items/${encodeURIComponent(contentId)}/delete`, body)

/** 分类下拉：后端公开接口返回 `{ items: [...] }`，含已归档分类，页面按 archived 过滤。 */
export const getContentCategories = () =>
  get<{ items: AdminContentCategory[] }>('/api/v1/content/categories')
