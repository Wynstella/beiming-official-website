/**
 * 资源管理 —— 条目审核流转 + 版本管理。
 *
 * 版本是这张页面的重点：公开详情页只有「有启用版本」时才给下载按钮，
 * 而本地 28 条资源一个版本都没有，所以这里必须能加第一个版本。
 *
 * 契约：流转动作一律要 `reason`；审核三件套另要 `reviewOpinion`（作者可见）；
 * 新建版本要 `versionName` + `downloadEntry{provider,status,url}`；
 * 归档/删除的资源不能再加版本（409/43610）。
 */
import { useCallback, useEffect, useState } from 'react'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { usePermissions } from '../../hooks/usePermissions'
import { describeApiError } from '../../api/errorMessages'
import { ApiError } from '../../types/api'
import {
  createResourceVersion,
  listAdminResources,
  listResourceVersions,
  setResourceVersionEnabled,
  transitionResource,
  type AdminResource,
  type AdminResourceVersion,
  type ResourceTransition,
} from '../../api/modules/resourceAdmin'

const STATUS_LABELS: Record<string, string> = {
  DRAFT: '草稿',
  PENDING_REVIEW: '待审核',
  APPROVED: '已通过',
  REJECTED: '已驳回',
  NEEDS_CHANGES: '待修改',
  PUBLISHED: '已发布',
  OFFLINE: '已下线',
  ARCHIVED: '已归档',
  DELETED: '已删除',
}

const STATUS_FILTERS = [
  { value: 'PENDING_REVIEW', label: '待审核' },
  { value: 'NEEDS_CHANGES', label: '待修改' },
  { value: 'APPROVED', label: '已通过' },
  { value: 'PUBLISHED', label: '已发布' },
  { value: 'OFFLINE', label: '已下线' },
  { value: '', label: '全部' },
]

/** 状态 → 动作。审核三件套要 reviewOpinion，其余只要 reason。 */
const TRANSITIONS: Record<
  string,
  Array<{ action: ResourceTransition; label: string; needsReview?: boolean; adminOnly?: boolean }>
> = {
  DRAFT: [{ action: 'submit-review', label: '提交审核', adminOnly: true }],
  NEEDS_CHANGES: [{ action: 'submit-review', label: '重新提交审核', adminOnly: true }],
  REJECTED: [{ action: 'submit-review', label: '重新提交审核', adminOnly: true }],
  PENDING_REVIEW: [
    { action: 'approve', label: '审核通过', needsReview: true },
    { action: 'request-changes', label: '要求修改', needsReview: true },
    { action: 'reject', label: '驳回', needsReview: true },
  ],
  APPROVED: [{ action: 'publish', label: '发布', adminOnly: true }],
  PUBLISHED: [{ action: 'offline', label: '下线', adminOnly: true }],
  OFFLINE: [{ action: 'publish', label: '重新发布', adminOnly: true }],
  ARCHIVED: [],
  DELETED: [],
}

const PAGE_SIZE = 20

function describeError(error: unknown): string {
  if (error instanceof ApiError) return describeApiError(error.code, error.message)
  return '请求失败，请稍后重试。'
}

export function AdminResourcesPage() {
  const { hasRole } = usePermissions()
  const canReview = hasRole('HELPER')
  const canManage = hasRole('ADMIN')

  const [status, setStatus] = useState('PENDING_REVIEW')
  const [page, setPage] = useState(1)
  const [items, setItems] = useState<AdminResource[]>([])
  const [total, setTotal] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  const [selected, setSelected] = useState<AdminResource | null>(null)
  const [versions, setVersions] = useState<AdminResourceVersion[]>([])
  const [versionsLoading, setVersionsLoading] = useState(false)
  const [reason, setReason] = useState('')
  const [opinion, setOpinion] = useState('')
  const [busy, setBusy] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)

  const [versionForm, setVersionForm] = useState({
    versionName: '',
    provider: 'EXTERNAL_URL',
    status: 'ACTIVE',
    url: '',
    changelog: '',
    reason: '',
  })

  const load = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      const data = await listAdminResources({
        page,
        pageSize: PAGE_SIZE,
        status: status || undefined,
        sort: 'updatedAt_desc',
      })
      setItems(data.items ?? [])
      setTotal(data.total ?? 0)
    } catch (err) {
      setError(describeError(err))
    } finally {
      setLoading(false)
    }
  }, [page, status])

  useEffect(() => {
    void load()
  }, [load])

  const loadVersions = async (resourceId: string) => {
    setVersionsLoading(true)
    try {
      setVersions(await listResourceVersions(resourceId))
    } catch (err) {
      setFormError(describeError(err))
    } finally {
      setVersionsLoading(false)
    }
  }

  const pick = (item: AdminResource) => {
    setSelected(item)
    setReason('')
    setOpinion('')
    setFormError(null)
    setNotice(null)
    setVersions([])
    void loadVersions(item.resourceId)
  }

  const runTransition = async (
    action: ResourceTransition,
    label: string,
    needsReview?: boolean,
  ) => {
    if (!selected) return
    if (!reason.trim()) {
      setFormError('处理说明必填，会写进审计记录。')
      return
    }
    if (needsReview && !opinion.trim()) {
      setFormError('审核意见必填，作者能看到这段话。')
      return
    }
    setBusy(true)
    setFormError(null)
    try {
      const updated = await transitionResource(selected.resourceId, action, {
        reason: reason.trim(),
        reviewOpinion: needsReview ? opinion.trim() : undefined,
      })
      setSelected(updated)
      setNotice(`已${label}。当前状态：${STATUS_LABELS[updated.status] ?? updated.status}`)
      setReason('')
      setOpinion('')
      await load()
    } catch (err) {
      setFormError(describeError(err))
    } finally {
      setBusy(false)
    }
  }

  const addVersion = async () => {
    if (!selected) return
    const form = versionForm
    if (!form.versionName.trim() || !form.url.trim()) {
      setFormError('版本号与下载地址必填。')
      return
    }
    if (!form.reason.trim()) {
      setFormError('新建版本要填原因，会进审计。')
      return
    }
    setBusy(true)
    setFormError(null)
    try {
      await createResourceVersion(selected.resourceId, {
        versionName: form.versionName.trim(),
        provider: form.provider,
        status: form.status,
        url: form.url.trim(),
        changelog: form.changelog.trim() || undefined,
        reason: form.reason.trim(),
      })
      setNotice(`已添加版本 ${form.versionName}。公开详情页现在可以下载了。`)
      setVersionForm({ versionName: '', provider: 'EXTERNAL_URL', status: 'ACTIVE', url: '', changelog: '', reason: '' })
      await loadVersions(selected.resourceId)
    } catch (err) {
      setFormError(describeError(err))
    } finally {
      setBusy(false)
    }
  }

  const toggleVersion = async (version: AdminResourceVersion, enabled: boolean) => {
    if (!selected) return
    const input = window.prompt(`确定要${enabled ? '启用' : '停用'}版本 ${version.versionName}？请填写原因：`, '')
    if (input === null) return
    if (!input.trim()) {
      setFormError('原因必填。')
      return
    }
    setBusy(true)
    setFormError(null)
    try {
      await setResourceVersionEnabled(selected.resourceId, version.versionId, enabled, input.trim())
      setNotice(`版本 ${version.versionName} 已${enabled ? '启用' : '停用'}。`)
      await loadVersions(selected.resourceId)
    } catch (err) {
      setFormError(describeError(err))
    } finally {
      setBusy(false)
    }
  }

  const totalPages = Math.max(1, Math.ceil(total / PAGE_SIZE))

  return (
    <PageLayout variant="admin">
      <h1 className="mb-2 flex items-center gap-2 font-display text-2xl text-indigo">
        <Seal text="资" />
        资源管理
      </h1>
      <p className="mb-4 text-sm text-text-muted">
        管理员建好即已通过（免审），加好启用版本后点「发布」即可上架；下载按钮只在有启用版本时出现，所以新资源记得加第一个版本。HELPER 提交的仍走审核。
      </p>
      <InkStroke className="mb-4" />

      <div className="panel-ink mb-4 flex flex-wrap items-center gap-2 p-3">
        {STATUS_FILTERS.map((item) => (
          <button
            key={item.value || 'all'}
            className={`border px-3 py-1.5 text-xs ${
              status === item.value
                ? 'border-ochre bg-ochre/10 text-ochre'
                : 'border-rim text-text-muted hover:border-ochre'
            }`}
            onClick={() => {
              setStatus(item.value)
              setPage(1)
            }}
          >
            {item.label}
          </button>
        ))}
        <span className="ml-auto text-xs text-text-muted">共 {total} 条</span>
      </div>

      {error && <p className="mb-3 text-sm text-oxblood">{error}</p>}
      {loading && <LoadingState />}
      {!loading && !error && items.length === 0 && (
        <EmptyState
          title={status ? '这个状态下没有资源' : '还没有资源'}
          text={status ? '换个状态看看。' : '资源上架后会出现在这里。'}
        />
      )}

      <div className="grid gap-4 lg:grid-cols-[22rem_1fr]">
        <div className="panel-ink max-h-[36rem] overflow-auto">
          {items.map((item) => (
            <button
              key={item.resourceId}
              className={`block w-full border-b border-rim px-3 py-2 text-left hover:bg-surface ${
                selected?.resourceId === item.resourceId ? 'bg-surface' : ''
              }`}
              onClick={() => pick(item)}
            >
              <div className="flex items-center justify-between gap-2">
                <span className="truncate text-sm text-text-primary">{item.title}</span>
                <span className="shrink-0 text-xs text-text-muted">
                  {STATUS_LABELS[item.status] ?? item.status}
                </span>
              </div>
              <div className="mt-1 flex items-center gap-2 text-xs text-text-muted">
                <span className="truncate">{item.category?.name ?? item.categoryId ?? '未分类'}</span>
                <span>·</span>
                <span>
                  <TimeDisplay iso={item.updatedAt ?? ''} />
                </span>
              </div>
            </button>
          ))}
        </div>

        <div className="panel-ink p-4">
          {!selected && <p className="text-sm text-text-muted">左侧选一条资源开始处理。</p>}

          {selected && (
            <div className="flex flex-col gap-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <span className="text-sm text-text-primary">{selected.title}</span>
                <span className="border border-rim px-2 py-0.5 text-xs text-ochre">
                  {STATUS_LABELS[selected.status] ?? selected.status}
                </span>
              </div>
              <p className="text-xs text-text-muted">
                {selected.slug} · {selected.type ?? '—'} · {selected.visibility ?? '—'}
              </p>

              <label className="flex flex-col gap-1">
                <span className="text-xs text-text-muted">处理说明（只进审计）</span>
                <input
                  className="border border-rim bg-transparent px-3 py-2 text-sm text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
                  value={reason}
                  onChange={(event) => setReason(event.target.value)}
                />
              </label>

              {(TRANSITIONS[selected.status] ?? []).some((item) => item.needsReview) && (
                <label className="flex flex-col gap-1">
                  <span className="text-xs text-text-muted">审核意见（作者可见，必填）</span>
                  <textarea
                    className="min-h-[3.5rem] border border-rim bg-transparent px-3 py-2 text-sm text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
                    value={opinion}
                    onChange={(event) => setOpinion(event.target.value)}
                  />
                </label>
              )}

              {formError && <p className="text-sm text-oxblood">{formError}</p>}
              {notice && <p className="text-sm text-jade">{notice}</p>}

              <div className="flex flex-wrap gap-2">
                {(TRANSITIONS[selected.status] ?? []).map((item) => {
                  const allowed = item.adminOnly ? canManage : canReview
                  if (!allowed) return null
                  return (
                    <button
                      key={item.action}
                      className="border border-rim px-3 py-1.5 text-xs text-jade hover:border-jade disabled:opacity-50"
                      disabled={busy}
                      onClick={() => void runTransition(item.action, item.label, item.needsReview)}
                    >
                      {item.label}
                    </button>
                  )
                })}
              </div>

              <div className="border-t border-rim pt-3">
                <div className="mb-2 flex items-center justify-between">
                  <span className="text-sm text-text-primary">版本</span>
                  {versionsLoading && <span className="text-xs text-text-muted">加载中…</span>}
                </div>

                {versions.length === 0 && !versionsLoading && (
                  <p className="mb-3 text-xs text-text-muted">
                    还没有版本。没有启用版本时，公开页只显示「暂无下载」。
                  </p>
                )}

                {versions.map((version) => (
                  <div
                    key={version.versionId}
                    className="flex items-center justify-between gap-2 border-b border-rim py-2 text-xs"
                  >
                    <div className="min-w-0">
                      <div className="text-text-primary">
                        {version.versionName}
                        {version.status !== 'ENABLED' && (
                          <span className="ml-2 text-text-muted">（已停用）</span>
                        )}
                      </div>
                      <div className="text-text-muted">
                        {version.downloadEntry?.provider ?? '—'} ·{' '}
                        {version.releasedAt ? <TimeDisplay iso={version.releasedAt} /> : '—'}
                      </div>
                    </div>
                    {canManage && (
                      <button
                        className="shrink-0 border border-rim px-2 py-1 text-ochre hover:border-ochre disabled:opacity-40"
                        disabled={busy}
                        onClick={() => void toggleVersion(version, version.status !== 'ENABLED')}
                      >
                        {version.status !== 'ENABLED' ? '启用' : '停用'}
                      </button>
                    )}
                  </div>
                ))}

                {canManage && !['ARCHIVED', 'DELETED'].includes(selected.status) && (
                  <div className="mt-3 flex flex-col gap-2">
                    <span className="text-xs text-text-muted">新增版本</span>
                    <div className="grid gap-2 sm:grid-cols-3">
                      <input
                        className="border border-rim bg-transparent px-2 py-1.5 text-xs text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
                        placeholder="版本号，如 1.2.0"
                        value={versionForm.versionName}
                        onChange={(event) =>
                          setVersionForm({ ...versionForm, versionName: event.target.value })
                        }
                      />
                      {/* provider 受数据库 check 约束，只有这两个合法值，不能自由输入 */}
                      <select
                        className="border border-rim bg-transparent px-2 py-1.5 text-xs text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
                        value={versionForm.provider}
                        onChange={(event) =>
                          setVersionForm({ ...versionForm, provider: event.target.value })
                        }
                      >
                        <option value="EXTERNAL_URL">外部直链</option>
                        <option value="CLOUDREVE_SHARE">Cloudreve 分享</option>
                      </select>
                      <input
                        className="border border-rim bg-transparent px-2 py-1.5 text-xs text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
                        placeholder="status，如 ACTIVE"
                        value={versionForm.status}
                        onChange={(event) =>
                          setVersionForm({ ...versionForm, status: event.target.value })
                        }
                      />
                    </div>
                    <input
                      className="border border-rim bg-transparent px-2 py-1.5 text-xs text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
                      placeholder="下载地址（https://…）"
                      value={versionForm.url}
                      onChange={(event) => setVersionForm({ ...versionForm, url: event.target.value })}
                    />
                    <input
                      className="border border-rim bg-transparent px-2 py-1.5 text-xs text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
                      placeholder="更新说明（可选）"
                      value={versionForm.changelog}
                      onChange={(event) =>
                        setVersionForm({ ...versionForm, changelog: event.target.value })
                      }
                    />
                    <input
                      className="border border-rim bg-transparent px-2 py-1.5 text-xs text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
                      placeholder="原因（必填，进审计）"
                      value={versionForm.reason}
                      onChange={(event) =>
                        setVersionForm({ ...versionForm, reason: event.target.value })
                      }
                    />
                    <button
                      className="self-start border border-ochre bg-ochre/10 px-3 py-1.5 text-xs text-ochre hover:bg-ochre/20 disabled:opacity-50"
                      disabled={busy}
                      onClick={() => void addVersion()}
                    >
                      添加版本
                    </button>
                  </div>
                )}
              </div>
            </div>
          )}
        </div>
      </div>

      {totalPages > 1 && (
        <div className="mt-4 flex items-center justify-center gap-3">
          <button
            className="border border-rim px-3 py-1 text-xs text-text-secondary disabled:opacity-40"
            disabled={page <= 1}
            onClick={() => setPage((value) => Math.max(1, value - 1))}
          >
            上一页
          </button>
          <span className="text-xs text-text-muted">
            {page} / {totalPages}
          </span>
          <button
            className="border border-rim px-3 py-1 text-xs text-text-secondary disabled:opacity-40"
            disabled={page >= totalPages}
            onClick={() => setPage((value) => value + 1)}
          >
            下一页
          </button>
        </div>
      )}
    </PageLayout>
  )
}
