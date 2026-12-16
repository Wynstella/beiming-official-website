/**
 * 内容管理 —— 后台内容编辑器。
 *
 * 页面只做三件事：按状态/分类筛选列表、按后端状态机流转、在右侧面板里写稿。
 * 几条不能凭直觉改的地方：
 *
 * 1. 状态不是 `DRAFT/PUBLISHED` 那套通用枚举。后端用的是 `DRAFT → PENDING_REVIEW →
 *    APPROVED → (publish 补 publishedAt) → OFFLINE`，另有 `REJECTED/NEEDS_CHANGES/ARCHIVED/DELETED`。
 *    `APPROVED` 只代表审核通过，`publishedAt` 为空时对外仍不可见——所以徽标要分
 *    「已发布」与「已通过 · 待发布」，不能一律写「已发布」。
 * 2. 每条写操作都要 `reason`（审计，1~200 字），审核动作还要 `reviewOpinion`。
 *    缺字段后端回 400/40001，页面上必须先在表单里拦住，别让人点了才看到英文报错。
 * 3. 非法流转的按钮不渲染：提交审核只给草稿/已驳回/待修改，发布只给已通过未发布或已下线，
 *    下线只给真正发布过的内容。归档与删除在抽屉里，删除必须二次确认。
 * 4. 分类下拉来自公开接口 `GET /content/categories`；列表只给 categoryId，
 *    没有名称可显示时退回 id，不编一个分类名。
 */

import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { PortalLayer } from '../../components/common/PortalLayer'
import type { ReactNode } from 'react'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { Pagination } from '../../components/data-display/Pagination'
import { Prose } from '../../components/content/Prose'
import { MarkdownToolbar } from '../../components/content/MarkdownToolbar'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { useCurrentUser } from '../../hooks/useCurrentUser'
import { useConfirmAction } from '../../hooks/useConfirmAction'
import { describeApiError } from '../../api/errorMessages'
import { ApiError } from '../../types/api'
import {
  approveAdminContent,
  archiveAdminContent,
  createAdminContent,
  deleteAdminContent,
  getContentCategories,
  listAdminContent,
  offlineAdminContent,
  publishAdminContent,
  rejectAdminContent,
  requestContentChanges,
  submitContentReview,
  updateAdminContent,
} from '../../api/modules/adminContent'
import type {
  AdminContentCategory,
  AdminContentItem,
  AdminContentStatus,
  AdminContentType,
} from '../../api/modules/adminContent'

const PAGE_SIZE = 20

const STATUS_TABS = [
  { key: 'ALL', label: '全部' },
  { key: 'DRAFT', label: '草稿' },
  { key: 'PENDING_REVIEW', label: '待审' },
  { key: 'APPROVED', label: '已通过' },
  { key: 'OFFLINE', label: '已下线' },
  { key: 'ARCHIVED', label: '已归档' },
] as const

type StatusFilter = (typeof STATUS_TABS)[number]['key']

const STATUS_TONE: Record<AdminContentStatus, string> = {
  DRAFT: 'bg-ink-600 text-rice-50',
  PENDING_REVIEW: 'bg-ochre text-rice-50',
  APPROVED: 'bg-indigo text-rice-50',
  REJECTED: 'bg-cinnabar text-rice-50',
  NEEDS_CHANGES: 'bg-ochre text-rice-50',
  OFFLINE: 'bg-ink-wash text-rice-50',
  ARCHIVED: 'bg-ink-700 text-text-muted',
  DELETED: 'bg-cinnabar text-rice-50',
}

/** 状态说明：每个状态只写「当前能做什么、下一步是什么」，不写通用解释。 */
const STATUS_HINTS: Record<AdminContentStatus, string> = {
  DRAFT: '草稿可继续编辑；后台管理员可直接发布，也可提交审核。',
  PENDING_REVIEW: '待审内容需要管理员填写审核意见后通过、驳回或要求修改。',
  APPROVED: '已通过审核；尚未发布时点「发布」才会出现在公开站点。',
  REJECTED: '已驳回；按审核意见修改后可重新提交审核。',
  NEEDS_CHANGES: '需要修改；改完可重新提交审核。',
  OFFLINE: '已下线，公开站点不可见；重新发布即可恢复。',
  ARCHIVED: '已归档，后端不接受修改，只能删除。',
  DELETED: '已删除，只读。',
}

const TYPE_LABELS: Record<AdminContentType, string> = {
  ANNOUNCEMENT: '公告',
  ARTICLE: '文章',
  PAGE: '页面',
  PHOTO: '图片',
  MEMBER_WORK: '成员作品',
  PROGRESS: '进度',
  ACHIEVEMENT: '成就',
  MILESTONE: '里程碑',
  TOPIC_ENTRY: '专题入口',
}

const TYPE_OPTIONS = Object.keys(TYPE_LABELS) as AdminContentType[]

const QUICK_LABELS = {
  submit: '提交审核',
  publish: '发布',
  offline: '下线',
} as const

type QuickAction = keyof typeof QUICK_LABELS

const SLUG_PATTERN = /^[a-z0-9/-]+$/

const INPUT_CLASS =
  'w-full rounded-md border border-rim bg-surface px-3 py-2 text-sm text-text-primary placeholder:text-text-muted outline-none focus:border-indigo disabled:opacity-60'

interface EditorForm {
  title: string
  slug: string
  type: AdminContentType
  categoryId: string
  summary: string
  body: string
  reason: string
}

type FieldKey = 'title' | 'slug' | 'body' | 'reason'
type FieldErrors = Partial<Record<FieldKey, string>>

function blankForm(): EditorForm {
  return {
    title: '',
    slug: '',
    type: 'ARTICLE',
    categoryId: '',
    summary: '',
    body: '',
    // 审计理由预填成这次操作本身；同事仍需按实际情况改写，不必从空框开始猜。
    reason: '新建内容',
  }
}

/** 与后端 `validateCreateBody` / `validSlug` 同口径：3~120、小写字母数字连字符斜线、不以斜线结尾。 */
function validateForm(form: EditorForm): FieldErrors {
  const errors: FieldErrors = {}

  const title = form.title.trim()
  if (!title) errors.title = '请填写标题'
  else if (title.length < 2) errors.title = '标题至少 2 个字符'

  const slug = form.slug.trim()
  if (!slug) errors.slug = '请填写 slug'
  else if (slug.length < 3 || slug.length > 120) errors.slug = 'slug 长度需在 3 到 120 个字符之间'
  else if (!SLUG_PATTERN.test(slug)) errors.slug = 'slug 只能包含小写字母、数字、连字符和斜线'
  else if (slug.endsWith('/')) errors.slug = 'slug 不能以斜线结尾'

  if (!form.body.trim()) errors.body = '请填写正文'

  const reason = form.reason.trim()
  if (!reason) errors.reason = '请填写变更理由，写入审计记录'
  else if (reason.length > 200) errors.reason = '变更理由不能超过 200 个字符'

  return errors
}

/** 后端审核通过后 `publishedAt` 才有值；同一个 APPROVED 要分两种说法。 */
function statusLabel(item: Pick<AdminContentItem, 'status' | 'publishedAt'>): string {
  switch (item.status) {
    case 'DRAFT':
      return '草稿'
    case 'PENDING_REVIEW':
      return '待审核'
    case 'APPROVED':
      return item.publishedAt ? '已发布' : '已通过 · 待发布'
    case 'REJECTED':
      return '已驳回'
    case 'NEEDS_CHANGES':
      return '待修改'
    case 'OFFLINE':
      return '已下线'
    case 'ARCHIVED':
      return '已归档'
    case 'DELETED':
      return '已删除'
  }
}

/** 按后端 `ContentStore` 的真实判断列出合法动作，非法转换直接不出按钮。 */
function legalActions(item: AdminContentItem) {
  const editableState = item.status === 'DRAFT' || item.status === 'REJECTED' || item.status === 'NEEDS_CHANGES'
  const published = item.status === 'APPROVED' && Boolean(item.publishedAt)
  return {
    edit: item.status !== 'ARCHIVED' && item.status !== 'DELETED',
    submit: editableState,
    // 后台只有 ADMIN/OWNER，发布权在他们手里：草稿/驳回/待修改也能一步发布（后端同样允许）。
    publish: editableState || item.status === 'OFFLINE' || (item.status === 'APPROVED' && !item.publishedAt),
    offline: published,
    archive: editableState || item.status === 'OFFLINE' || (item.status === 'APPROVED' && !item.publishedAt),
    // 后端只拦「已发布」的删除；归档、待审都允许软删。
    delete: item.status !== 'DELETED' && !published,
    review: item.status === 'PENDING_REVIEW',
  }
}

function apiMessage(error: unknown): string {
  if (error instanceof ApiError) return describeApiError(error.code, error.message)
  return '请求失败，请稍后重试。'
}

/** 后端只要求非空的幂等键；随机键让双击与重试都不会建出两条草稿。 */
function newIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') return crypto.randomUUID()
  return `content-${Date.now()}-${Math.random().toString(36).slice(2)}`
}

function LabeledField({
  id,
  label,
  error,
  hint,
  children,
}: {
  id: string
  label: string
  error?: string
  hint?: string
  children: ReactNode
}) {
  return (
    <div className="flex flex-col gap-1">
      <label htmlFor={id} className="font-display text-xs uppercase tracking-wider text-text-muted">
        {label}
      </label>
      {children}
      {error ? (
        <span className="text-xs text-cinnabar" role="alert">
          {error}
        </span>
      ) : (
        hint && <span className="text-xs text-text-muted">{hint}</span>
      )}
    </div>
  )
}

export function AdminContentPage() {
  const user = useCurrentUser()
  // 列表接口 HELPER 也能读；创建 / 修改 / 流转只放行 ADMIN、OWNER，界面提前对齐，避免点了吃 403。
  const canWrite = user?.role === 'ADMIN' || user?.role === 'OWNER'
  const { confirm, dialog } = useConfirmAction()

  const [items, setItems] = useState<AdminContentItem[]>([])
  const [total, setTotal] = useState(0)
  const [loading, setLoading] = useState(true)
  const [listError, setListError] = useState('')
  const [notice, setNotice] = useState('')
  const [page, setPage] = useState(1)
  const [statusFilter, setStatusFilter] = useState<StatusFilter>('ALL')
  const [categoryFilter, setCategoryFilter] = useState('')
  const [keyword, setKeyword] = useState('')
  const [keywordInput, setKeywordInput] = useState('')
  const [categories, setCategories] = useState<AdminContentCategory[]>([])
  const [busyId, setBusyId] = useState('')

  // 快速切筛选时旧请求可能后到；只认最后一次发出的请求，避免列表闪回上一个筛选条件。
  const requestSeq = useRef(0)
  const contentBodyRef = useRef<HTMLTextAreaElement | null>(null)

  const loadList = useCallback(async () => {
    const seq = ++requestSeq.current
    setLoading(true)
    setListError('')
    try {
      const result = await listAdminContent({
        page,
        pageSize: PAGE_SIZE,
        ...(statusFilter === 'ALL' ? {} : { status: statusFilter }),
        ...(categoryFilter ? { categoryId: categoryFilter } : {}),
        ...(keyword ? { keyword } : {}),
      })
      if (seq !== requestSeq.current) return
      setItems(result?.items ?? [])
      setTotal(result?.total ?? 0)
    } catch (error) {
      if (seq !== requestSeq.current) return
      setItems([])
      setTotal(0)
      setListError(apiMessage(error))
    } finally {
      if (seq === requestSeq.current) setLoading(false)
    }
  }, [page, statusFilter, categoryFilter, keyword])

  useEffect(() => {
    void loadList()
  }, [loadList])

  useEffect(() => {
    let alive = true
    getContentCategories()
      .then((result) => {
        if (!alive) return
        setCategories((result?.items ?? []).filter((category) => !category.archived))
      })
      .catch(() => {
        // 分类拉不到不影响列表本身，行内退回 categoryId，筛选下拉只剩「全部分类」。
        if (alive) setCategories([])
      })
    return () => {
      alive = false
    }
  }, [])

  const categoryNames = useMemo(
    () => new Map(categories.map((category) => [category.categoryId, category.name])),
    [categories],
  )

  // ── 编辑抽屉 ──
  const [editorOpen, setEditorOpen] = useState(false)
  const [editing, setEditing] = useState<AdminContentItem | null>(null)
  const [form, setForm] = useState<EditorForm>(blankForm)
  const [errors, setErrors] = useState<FieldErrors>({})
  const [editorError, setEditorError] = useState('')
  const [saving, setSaving] = useState(false)
  const [acting, setActing] = useState(false)
  const [reviewOpinion, setReviewOpinion] = useState('')
  const [opinionError, setOpinionError] = useState('')

  const readOnly = editing ? !legalActions(editing).edit : false
  const actions = editing ? legalActions(editing) : null

  const openCreate = () => {
    setEditing(null)
    setForm(blankForm())
    setErrors({})
    setEditorError('')
    setReviewOpinion('')
    setOpinionError('')
    setEditorOpen(true)
  }

  const openItem = (item: AdminContentItem) => {
    setEditing(item)
    setForm({
      title: item.title,
      slug: item.slug,
      type: item.type,
      categoryId: item.categoryId ?? '',
      summary: item.summary ?? '',
      body: item.body,
      reason: '内容编辑',
    })
    setErrors({})
    setEditorError('')
    setReviewOpinion(item.reviewOpinion ?? '')
    setOpinionError('')
    setEditorOpen(true)
  }

  const closeEditor = () => {
    setEditorOpen(false)
    setEditorError('')
  }

  const patchForm = (key: keyof EditorForm, value: string) => {
    setForm((prev) => ({ ...prev, [key]: value }))
    // 改哪个字段清哪个字段的错误；别让一次旧错误一直挂在已经填好的字段下面。
    if (key === 'title' || key === 'slug' || key === 'body' || key === 'reason') {
      setErrors((prev) => ({ ...prev, [key]: undefined }))
    }
  }

  /** 流转复用表单里的理由；理由不合规时只给理由字段报错，不拦别的字段。 */
  const takeReason = (): string | null => {
    const reason = form.reason.trim()
    if (!reason) {
      setErrors((prev) => ({ ...prev, reason: '请填写变更理由，写入审计记录' }))
      return null
    }
    if (reason.length > 200) {
      setErrors((prev) => ({ ...prev, reason: '变更理由不能超过 200 个字符' }))
      return null
    }
    return reason
  }

  const save = async () => {
    if (!canWrite || readOnly) return
    const nextErrors = validateForm(form)
    setErrors(nextErrors)
    if (Object.keys(nextErrors).length > 0) return

    setSaving(true)
    setEditorError('')
    setNotice('')
    try {
      const payload: import('../../api/modules/adminContent').ContentUpdateBody & {
        title: string
        slug: string
        body: string
      } = {
        title: form.title.trim(),
        slug: form.slug.trim(),
        body: form.body,
        summary: form.summary.trim(),
        reason: form.reason.trim(),
        // 清空分类要显式传 null：不传这个键后端 containsKey 为 false，旧分类原样留着；
        // 传 "" 又会被当成 categoryId 去查，直接 404 category not found。
        categoryId: form.categoryId ? form.categoryId : null,
      }
      const saved = editing
        ? await updateAdminContent(editing.contentId, payload)
        : await createAdminContent({
            ...payload,
            type: form.type,
            idempotencyKey: newIdempotencyKey(),
          })
      const created = !editing
      setEditing(saved)
      setForm((prev) => ({
        ...prev,
        title: saved.title,
        slug: saved.slug,
        body: saved.body,
        summary: saved.summary ?? '',
        categoryId: saved.categoryId ?? '',
        reason: '内容编辑',
      }))
      setNotice(created ? '内容已建好并审核通过（管理员免审），点「发布」即可上线。' : '已保存修改。')
      if (created) setPage(1)
      await loadList()
    } catch (error) {
      setEditorError(apiMessage(error))
    } finally {
      setSaving(false)
    }
  }

  const applyTransition = async (
    label: string,
    run: () => Promise<AdminContentItem>,
    options: { confirm?: boolean; closeAfter?: boolean } = {},
  ) => {
    if (!canWrite) return
    if (options.confirm) {
      const ok = await confirm({
        title: label,
        message: `确认对《${editing?.title ?? ''}》执行「${label}」？该操作会写入审计记录。`,
        risk: 'MEDIUM',
        confirmText: `确认${label}`,
      })
      if (!ok) return
    }
    setActing(true)
    setEditorError('')
    setNotice('')
    try {
      const updated = await run()
      setEditing(updated)
      setForm((prev) => ({ ...prev, reason: '内容编辑' }))
      setNotice(`${label}成功。`)
      if (options.closeAfter) setEditorOpen(false)
      await loadList()
    } catch (error) {
      setEditorError(apiMessage(error))
    } finally {
      setActing(false)
    }
  }

  const runReview = (kind: 'approve' | 'reject' | 'changes') => {
    if (!editing) return
    const opinion = reviewOpinion.trim()
    if (!opinion) {
      setOpinionError('请填写审核意见，会随通知发给作者')
      return
    }
    setOpinionError('')
    const reason = takeReason()
    if (!reason) return
    const body = { reason, reviewOpinion: opinion }
    const labels = { approve: '审核通过', reject: '驳回', changes: '要求修改' } as const
    void applyTransition(
      labels[kind],
      () =>
        kind === 'approve'
          ? approveAdminContent(editing.contentId, body)
          : kind === 'reject'
            ? rejectAdminContent(editing.contentId, body)
            : requestContentChanges(editing.contentId, body),
      { confirm: kind !== 'approve' },
    )
  }

  const runQuick = async (item: AdminContentItem, action: QuickAction) => {
    if (!canWrite) return
    const label = QUICK_LABELS[action]
    const ok = await confirm({
      title: label,
      message: `确认将《${item.title}》${label}？`,
      risk: action === 'offline' ? 'MEDIUM' : 'LOW',
      confirmText: `确认${label}`,
    })
    if (!ok) return

    setBusyId(item.contentId)
    setListError('')
    setNotice('')
    try {
      // 列表里的快捷键没有单独输入框，理由写清来源；审计里能区分「列表操作」和抽屉里的正式编辑。
      const body = { reason: `列表页操作：${label}` }
      const updated =
        action === 'submit'
          ? await submitContentReview(item.contentId, body)
          : action === 'publish'
            ? await publishAdminContent(item.contentId, body)
            : await offlineAdminContent(item.contentId, body)
      setNotice(`《${updated.title}》${label}成功。`)
      if (editing?.contentId === item.contentId) setEditing(updated)
      await loadList()
    } catch (error) {
      setListError(apiMessage(error))
    } finally {
      setBusyId('')
    }
  }

  const hasFilter = statusFilter !== 'ALL' || categoryFilter !== '' || keyword !== ''

  const clearFilters = () => {
    setStatusFilter('ALL')
    setCategoryFilter('')
    setKeyword('')
    setKeywordInput('')
    setPage(1)
  }

  return (
    <PageLayout variant="admin">
      <div className="mb-6 flex flex-wrap items-end justify-between gap-3">
        <div>
          <div className="mb-2 flex items-center gap-3">
            <Seal text="内" />
            <h1 className="font-display text-2xl text-indigo">内容管理</h1>
          </div>
          <InkStroke />
          <p className="mt-3 max-w-2xl text-sm text-text-muted">
            草稿提交审核、通过后才能发布；已发布内容需先下线才能归档或删除。「已通过」包含已发布与待发布两种，行内徽标会区分。
          </p>
        </div>
        {canWrite && (
          <button className="btn-ink text-sm" onClick={openCreate}>
            新建内容
          </button>
        )}
      </div>

      <div className="panel-ink mb-4 flex flex-wrap items-center gap-3 p-3">
        <div className="flex flex-wrap gap-2">
          {STATUS_TABS.map((tab) => (
            <button
              key={tab.key}
              onClick={() => {
                setStatusFilter(tab.key)
                setPage(1)
              }}
              className={`btn-ink-ghost px-3 py-1 text-xs ${statusFilter === tab.key ? 'btn-ink-ghost-active' : ''}`}
              aria-pressed={statusFilter === tab.key}
            >
              {tab.label}
            </button>
          ))}
        </div>

        <label className="ml-auto flex items-center gap-2 text-xs text-text-muted">
          分类
          <select
            aria-label="按分类筛选"
            className="rounded-md border border-rim bg-surface px-2 py-1 text-sm text-text-primary outline-none focus:border-indigo"
            value={categoryFilter}
            onChange={(event) => {
              setCategoryFilter(event.target.value)
              setPage(1)
            }}
          >
            <option value="">全部分类</option>
            {categories.map((category) => (
              <option key={category.categoryId} value={category.categoryId}>
                {category.name}
              </option>
            ))}
          </select>
        </label>

        <div className="flex gap-2">
          <input
            aria-label="搜索内容"
            className="w-56 rounded-md border border-rim bg-surface px-2 py-1 text-sm text-text-primary placeholder:text-text-muted outline-none focus:border-indigo"
            placeholder="标题 / slug / 摘要"
            value={keywordInput}
            onChange={(event) => setKeywordInput(event.target.value)}
            onKeyDown={(event) => {
              if (event.key !== 'Enter') return
              setKeyword(keywordInput.trim())
              setPage(1)
            }}
          />
          <button
            className="btn-ink-ghost px-3 py-1 text-xs"
            onClick={() => {
              setKeyword(keywordInput.trim())
              setPage(1)
            }}
          >
            搜索
          </button>
        </div>
      </div>

      {notice && <p className="mb-3 text-sm text-indigo">{notice}</p>}
      {listError && (
        <p className="mb-3 flex items-center gap-3 text-sm text-cinnabar" role="alert">
          {listError}
          <button className="btn-ink-ghost px-2 py-1 text-xs" onClick={() => void loadList()}>
            重试
          </button>
        </p>
      )}

      {loading ? (
        <LoadingState />
      ) : items.length === 0 ? (
        <div className="panel-ink">
          <EmptyState
            title={hasFilter ? '筛选后没有内容' : '还没有内容'}
            text={
              hasFilter
                ? '当前状态、分类或关键词下没有匹配的内容。清除筛选可查看全部条目。'
                : '站点还没有任何内容条目。新建第一条内容（管理员免审，直接已通过），点「发布」即可上线。'
            }
            action={
              hasFilter ? (
                <button className="btn-ink-ghost text-sm" onClick={clearFilters}>
                  清除筛选
                </button>
              ) : canWrite ? (
                <button className="btn-ink text-sm" onClick={openCreate}>
                  新建内容
                </button>
              ) : undefined
            }
          />
        </div>
      ) : (
        <>
          <div className="panel-ink overflow-x-auto">
            <table className="w-full text-sm">
              <thead>
                <tr className="border-b border-rim text-left font-display text-xs uppercase tracking-wider text-text-muted">
                  <th className="px-4 py-2">标题</th>
                  <th className="px-3 py-2">类型</th>
                  <th className="px-3 py-2">分类</th>
                  <th className="px-3 py-2">状态</th>
                  <th className="px-3 py-2">作者</th>
                  <th className="px-3 py-2">更新时间</th>
                  <th className="px-4 py-2 text-right">操作</th>
                </tr>
              </thead>
              <tbody>
                {items.map((item) => {
                  const allowed = legalActions(item)
                  return (
                    <tr key={item.contentId} className="border-b border-rim align-top last:border-b-0">
                      <td className="px-4 py-2">
                        <button
                          className="text-left text-text-primary hover:text-indigo"
                          onClick={() => openItem(item)}
                        >
                          {item.title}
                        </button>
                        <div className="mt-1 font-mono text-xs text-text-muted">{item.slug}</div>
                      </td>
                      <td className="px-3 py-2 text-xs text-text-muted">{TYPE_LABELS[item.type] ?? item.type}</td>
                      <td className="px-3 py-2 text-xs text-text-muted">
                        {item.categoryId ? (categoryNames.get(item.categoryId) ?? item.categoryId) : '未分类'}
                      </td>
                      <td className="px-3 py-2">
                        <span className={`inline-block whitespace-nowrap rounded-sm px-2 py-0.5 text-caption ${STATUS_TONE[item.status]}`}>
                          {statusLabel(item)}
                        </span>
                      </td>
                      <td className="px-3 py-2 text-xs text-text-muted">
                        {item.authorDisplayNameSnapshot ||
                          (item.authorUserId ? `用户 ${item.authorUserId.slice(0, 8)}` : '—')}
                      </td>
                      <td className="px-3 py-2">
                        <TimeDisplay iso={item.updatedAt} />
                      </td>
                      <td className="px-4 py-2">
                        <div className="flex flex-wrap justify-end gap-2">
                          {allowed.edit && (
                            <button
                              className="rounded-md border border-rim px-2 py-1 text-xs text-text-secondary hover:border-indigo hover:text-text-primary"
                              onClick={() => openItem(item)}
                            >
                              {canWrite ? '编辑' : '查看'}
                            </button>
                          )}
                          {canWrite &&
                            (Object.keys(QUICK_LABELS) as QuickAction[])
                              .filter((action) => allowed[action])
                              .map((action) => (
                                <button
                                  key={action}
                                  className="rounded-md border border-rim px-2 py-1 text-xs text-text-secondary hover:border-indigo hover:text-text-primary disabled:opacity-40"
                                  disabled={busyId === item.contentId}
                                  onClick={() => void runQuick(item, action)}
                                >
                                  {QUICK_LABELS[action]}
                                </button>
                              ))}
                        </div>
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
          <div className="mt-3 flex items-center justify-between">
            <span className="text-xs text-text-muted">共 {total} 条</span>
            {total > PAGE_SIZE && (
              <Pagination page={page} pageSize={PAGE_SIZE} total={total} onChange={setPage} />
            )}
          </div>
        </>
      )}

      {/* 挂 body：内容区带 isolate，留在里面压不住 sticky 导航（2026-12-13）。 */}
      {editorOpen && (
        <PortalLayer>
        <div
          className="scrim z-40 flex justify-end"
          role="dialog"
          aria-modal="true"
          aria-label={editing ? '编辑内容' : '新建内容'}
          onClick={closeEditor}
        >
          {/* 卷轴结构，与 SideDrawer 同一套（2026-12-13） */}
          <div className="bm-scroll w-full max-w-4xl" onClick={(event) => event.stopPropagation()}>
            <i className="bm-scroll-rod top" aria-hidden="true" />
            <div className="bm-scroll-paper flex flex-col">
              <span className="bm-scroll-stack" aria-hidden="true" />
            <div className="flex items-start justify-between gap-3 border-b border-rim px-6 py-4">
              <div>
                <h2 className="font-display text-lg text-text-primary">{editing ? '编辑内容' : '新建内容'}</h2>
                <p className="mt-1 text-xs text-text-muted">
                  {editing ? `ID ${editing.contentId}` : '新建后先存为草稿，提交审核前不会出现在公开站点。'}
                </p>
              </div>
              {editing && (
                <span className={`inline-block whitespace-nowrap rounded-sm px-2 py-0.5 text-caption ${STATUS_TONE[editing.status]}`}>
                  {statusLabel(editing)}
                </span>
              )}
            </div>

            <div className="flex-1 overflow-y-auto px-6 py-4">
              {editorError && (
                <p className="mb-4 rounded-md border border-cinnabar px-3 py-2 text-sm text-cinnabar" role="alert">
                  {editorError}
                </p>
              )}
              {readOnly && (
                <p className="mb-4 rounded-md border border-rim px-3 py-2 text-xs text-text-muted">
                  {STATUS_HINTS[editing?.status ?? 'ARCHIVED']} 该状态下表单只读。
                </p>
              )}

              <div className="grid gap-6 lg:grid-cols-2">
                <div className="flex flex-col gap-4">
                  {editing ? (
                    <div className="flex flex-col gap-1">
                      <span className="font-display text-xs uppercase tracking-wider text-text-muted">类型</span>
                      <span className="text-sm text-text-primary">{TYPE_LABELS[form.type] ?? form.type}</span>
                      <span className="text-xs text-text-muted">内容类型创建后不可修改；需要更换请新建一条。</span>
                    </div>
                  ) : (
                    <LabeledField id="content-type" label="类型">
                      <select
                        id="content-type"
                        className={INPUT_CLASS}
                        value={form.type}
                        onChange={(event) => patchForm('type', event.target.value)}
                      >
                        {TYPE_OPTIONS.map((type) => (
                          <option key={type} value={type}>
                            {TYPE_LABELS[type]}
                          </option>
                        ))}
                      </select>
                    </LabeledField>
                  )}

                  <LabeledField id="content-title" label="标题" error={errors.title} hint={`${form.title.length} 字`}>
                    <input
                      id="content-title"
                      className={INPUT_CLASS}
                      value={form.title}
                      disabled={readOnly}
                      placeholder="对外显示的标题"
                      onChange={(event) => patchForm('title', event.target.value)}
                    />
                  </LabeledField>

                  <LabeledField
                    id="content-slug"
                    label="slug"
                    error={errors.slug}
                    hint="小写字母、数字、连字符或斜线，3 到 120 个字符。"
                  >
                    <input
                      id="content-slug"
                      className={`${INPUT_CLASS} font-mono`}
                      value={form.slug}
                      disabled={readOnly}
                      placeholder="例如 guide/getting-started"
                      onChange={(event) => patchForm('slug', event.target.value)}
                    />
                  </LabeledField>

                  <LabeledField id="content-category" label="分类">
                    <select
                      id="content-category"
                      className={INPUT_CLASS}
                      value={form.categoryId}
                      disabled={readOnly}
                      onChange={(event) => patchForm('categoryId', event.target.value)}
                    >
                      <option value="">未分类</option>
                      {categories.map((category) => (
                        <option key={category.categoryId} value={category.categoryId}>
                          {category.name}
                        </option>
                      ))}
                      {form.categoryId && !categories.some((category) => category.categoryId === form.categoryId) && (
                        <option value={form.categoryId}>{form.categoryId}</option>
                      )}
                    </select>
                  </LabeledField>

                  <LabeledField id="content-summary" label="摘要" hint="列表与分享卡片用；留空则只显示标题。">
                    <textarea
                      id="content-summary"
                      className={INPUT_CLASS}
                      rows={2}
                      value={form.summary}
                      disabled={readOnly}
                      onChange={(event) => patchForm('summary', event.target.value)}
                    />
                  </LabeledField>

                  <LabeledField
                    id="content-body"
                    label="正文"
                    error={errors.body}
                    hint={`${form.body.length} 字符；支持 # 标题、- 列表、\`\`\` 代码块、![](图片) 与 [](链接)。`}
                  >
                    <MarkdownToolbar
                      value={form.body}
                      onChange={(next) => patchForm('body', next)}
                      textareaRef={contentBodyRef}
                      disabled={readOnly}
                    />
                    <textarea
                      id="content-body"
                      ref={contentBodyRef}
                      className={`${INPUT_CLASS} font-mono text-caption leading-6`}
                      rows={14}
                      value={form.body}
                      disabled={readOnly}
                      placeholder="在这里写正文，右侧会同步预览排版效果。"
                      onChange={(event) => patchForm('body', event.target.value)}
                    />
                  </LabeledField>

                  <LabeledField
                    id="content-reason"
                    label="变更理由"
                    error={errors.reason}
                    hint={`${form.reason.length}/200 字，保存与状态流转都会写入审计记录。`}
                  >
                    <input
                      id="content-reason"
                      className={INPUT_CLASS}
                      value={form.reason}
                      disabled={readOnly}
                      onChange={(event) => patchForm('reason', event.target.value)}
                    />
                  </LabeledField>
                </div>

                <div className="flex flex-col gap-2">
                  <span className="font-display text-xs uppercase tracking-wider text-text-muted">实时预览</span>
                  <div className="min-h-[360px] rounded-md border border-rim bg-surface p-4">
                    {form.title.trim() && (
                      <h2 className="mb-3 font-display text-xl tracking-wide text-text-primary">{form.title}</h2>
                    )}
                    {form.body.trim() ? (
                      <Prose text={form.body} />
                    ) : (
                      <p className="text-sm text-text-muted">正文为空，预览区暂无内容。</p>
                    )}
                  </div>
                </div>
              </div>

              {editing && actions && (
                <section className="mt-8 border-t border-rim pt-4">
                  <h3 className="font-display text-sm text-text-primary">状态流转</h3>
                  <p className="mt-1 text-xs text-text-muted">{STATUS_HINTS[editing.status]}</p>

                  {actions.review && (
                    <div className="mt-3 flex flex-col gap-2">
                      <LabeledField
                        id="review-opinion"
                        label="审核意见"
                        error={opinionError}
                        hint="通过、驳回、要求修改都必须填写，会随通知发送给作者。"
                      >
                        <textarea
                          id="review-opinion"
                          className={INPUT_CLASS}
                          rows={3}
                          value={reviewOpinion}
                          disabled={!canWrite}
                          onChange={(event) => {
                            setReviewOpinion(event.target.value)
                            setOpinionError('')
                          }}
                        />
                      </LabeledField>
                      <div className="flex flex-wrap gap-2">
                        <button className="btn-ink text-xs" disabled={!canWrite || acting} onClick={() => runReview('approve')}>
                          通过
                        </button>
                        <button
                          className="btn-ink-ghost text-xs"
                          disabled={!canWrite || acting}
                          onClick={() => runReview('changes')}
                        >
                          要求修改
                        </button>
                        <button
                          className="btn-ink-danger text-xs"
                          disabled={!canWrite || acting}
                          onClick={() => runReview('reject')}
                        >
                          驳回
                        </button>
                      </div>
                    </div>
                  )}

                  <div className="mt-3 flex flex-wrap gap-2">
                    {actions.submit && (
                      <button
                        className="btn-ink-ghost text-xs"
                        disabled={!canWrite || acting}
                        onClick={() => {
                          const reason = takeReason()
                          if (!reason || !editing) return
                          void applyTransition('提交审核', () => submitContentReview(editing.contentId, { reason }))
                        }}
                      >
                        提交审核
                      </button>
                    )}
                    {actions.publish && (
                      <button
                        className="btn-ink text-xs"
                        disabled={!canWrite || acting}
                        onClick={() => {
                          const reason = takeReason()
                          if (!reason || !editing) return
                          void applyTransition('发布', () => publishAdminContent(editing.contentId, { reason }), {
                            confirm: true,
                          })
                        }}
                      >
                        发布
                      </button>
                    )}
                    {actions.offline && (
                      <button
                        className="btn-ink-ghost text-xs"
                        disabled={!canWrite || acting}
                        onClick={() => {
                          const reason = takeReason()
                          if (!reason || !editing) return
                          void applyTransition('下线', () => offlineAdminContent(editing.contentId, { reason }), {
                            confirm: true,
                          })
                        }}
                      >
                        下线
                      </button>
                    )}
                    {actions.archive && (
                      <button
                        className="btn-ink-ghost text-xs"
                        disabled={!canWrite || acting}
                        onClick={() => {
                          const reason = takeReason()
                          if (!reason || !editing) return
                          void applyTransition('归档', () => archiveAdminContent(editing.contentId, { reason }), {
                            confirm: true,
                          })
                        }}
                      >
                        归档
                      </button>
                    )}
                    {actions.delete && (
                      <button
                        className="btn-ink-danger text-xs"
                        disabled={!canWrite || acting}
                        onClick={() => {
                          const reason = takeReason()
                          if (!reason || !editing) return
                          void applyTransition('删除', () => deleteAdminContent(editing.contentId, { reason }), {
                            confirm: true,
                            closeAfter: true,
                          })
                        }}
                      >
                        删除
                      </button>
                    )}
                    {!actions.review && !actions.submit && !actions.publish && !actions.offline && !actions.archive && !actions.delete && (
                      <span className="text-xs text-text-muted">当前状态没有可执行的流转。</span>
                    )}
                  </div>
                </section>
              )}
            </div>

            <div className="flex items-center justify-between gap-3 border-t border-rim px-6 py-4">
              <span className="text-xs text-text-muted">
                {readOnly ? '该状态只读，后端不接受修改。' : '保存与状态流转都会写入审计记录。'}
              </span>
              <div className="flex gap-2">
                <button className="btn-ink-ghost text-sm" onClick={closeEditor}>
                  关闭
                </button>
                {canWrite && !readOnly && (
                  <button className="btn-ink text-sm" disabled={saving} onClick={() => void save()}>
                    {saving ? '保存中…' : '保存'}
                  </button>
                )}
              </div>
            </div>
            </div>
            <i className="bm-scroll-rod bot" aria-hidden="true" />
          </div>
        </div>
    </PortalLayer>
  )}

      {dialog}
    </PageLayout>
  )
}
