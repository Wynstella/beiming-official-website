/** 更新日志详情页 —— 版本元信息 + 正文排版 + 变更分组 + 相邻版本 */
import { useEffect, useState } from 'react'
import { useParams } from 'react-router-dom'
import { BackNav } from '../../components/content/BackNav'
import { SideDrawer } from '../../components/common/SideDrawer'
import { StatusTransitionPanel, type TransitionAction } from '../../components/admin/StatusTransitionPanel'
import { contentStatusLabel } from '../../components/content/ContentEditorDrawer'
import { usePermissions } from '../../hooks/usePermissions'
import {
  ACTION_META,
  allowedActionsFor,
  getAdminRelease,
  transitionAdminRelease,
  type AdminChangelogRelease,
  type ChangelogAction,
} from '../../api/modules/changelogAdmin'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { Prose } from '../../components/content/Prose'
import { AdjacentNav } from '../../components/content/navigation'
import { useRequest } from '../../hooks/useRequest'
import { useDocumentMeta } from '../../app/useDocumentMeta'
import { getChangelogRelease, getChangelogReleases } from '../../api/modules/public'
import { bookmarkRelease, getMyBookmarks, unbookmarkRelease } from '../../api/modules/community'
import { ROUTES } from '../../constants/routes'
import { changelogTypeLabel, impactLabel } from '../../components/content/format'
import type { PageResult } from '../../types/api'

/** 后端返回的结构（只取页面要用的字段，避免为未知字段写死类型） */
interface ChangelogReleaseDetail {
  releaseId: string
  versionName?: string
  title: string
  summary?: string
  body?: string
  type?: string
  impactLevel?: string
  releasedAt?: string
  effectiveAt?: string
  minecraftVersion?: string
  groups?: Array<{
    type?: string
    title?: string
    description?: string
    items?: Array<{ title?: string; description?: string; severity?: string; component?: string }>
  }>
  knownIssues?: string[]
  compatibilityNotes?: string[]
}

interface ReleaseBrief {
  releaseId: string
  versionName: string
  title: string
}

/** 分组类型是后端枚举（ADDED/CHANGED/...），直接显示英文对中文站点没有意义 */
const GROUP_LABELS: Record<string, string> = {
  ADDED: '新增',
  CHANGED: '变更',
  DEPRECATED: '弃用',
  REMOVED: '移除',
  FIXED: '修复',
  SECURITY: '安全',
  PERFORMANCE: '性能',
  KNOWN_ISSUE: '已知问题',
}

const SEVERITY_LABELS: Record<string, string> = {
  INFO: '提示',
  MINOR: '次要',
  MAJOR: '重要',
  BREAKING: '破坏性',
  SECURITY: '安全',
}

export function ChangelogDetailPage() {
  const { id } = useParams<{ id: string }>()
  const [reloadKey, setReloadKey] = useState(0)
  const { data, loading, error, run } = useRequest<ChangelogReleaseDetail>()

  useDocumentMeta(data ? { title: `${data.title} · 北冥`, description: data.summary, type: 'article' } : null)
  const { data: list, run: runList } = useRequest<PageResult<ReleaseBrief>>()
  const { user, hasRole } = usePermissions()
  const [adminOpen, setAdminOpen] = useState(false)
  const [adminRelease, setAdminRelease] = useState<AdminChangelogRelease | null>(null)
  const [adminLoading, setAdminLoading] = useState(false)
  const [adminError, setAdminError] = useState<string | null>(null)
  const [actionBusy, setActionBusy] = useState(false)
  const [actionNotice, setActionNotice] = useState('')
  const [reason, setReason] = useState('')
  const [opinion, setOpinion] = useState('')

  /**
   * 公开接口的视图里没有 status —— 那是内部状态，不该对外。
   * 所以管理面板靠单独一次 `getAdminRelease` 取，别指望从 data 里读。
   */
  async function openAdmin() {
    if (!id) return
    setAdminOpen(true)
    setAdminLoading(true)
    setAdminError(null)
    setActionNotice('')
    setReason('')
    setOpinion('')
    try {
      const result = await getAdminRelease(id)
      setAdminRelease(result.release)
    } catch (err) {
      setAdminError('没能读到这个版本的后台信息，可能没有权限。')
      console.error('[changelog] admin detail failed', err)
    } finally {
      setAdminLoading(false)
    }
  }

  async function handleAction(key: string) {
    if (!id) return
    if (!reason.trim()) {
      setAdminError('先写一句操作理由，它会进审计')
      return
    }
    setActionBusy(true)
    setAdminError(null)
    try {
      const updated = await transitionAdminRelease(id, key as ChangelogAction, {
        reason: reason.trim(),
        ...(opinion.trim() ? { publicComment: opinion.trim() } : {}),
      })
      if (updated && (updated as AdminChangelogRelease).status) {
        setAdminRelease(updated as AdminChangelogRelease)
      } else {
        const refreshed = await getAdminRelease(id)
        setAdminRelease(refreshed.release)
      }
      setReason('')
      setOpinion('')
      setActionNotice(`已${ACTION_META[key as ChangelogAction]?.label ?? '处理'}`)
      // 发布/下线会改变公开可见性，详情要重取
      setReloadKey((value) => value + 1)
    } catch (err) {
      const code = (err as { code?: number })?.code
      const fallback: Record<number, string> = {
        49310: '当前状态不允许这个动作，刷新一下再试。',
        49315: '这个版本还没有变更内容，不能发布。',
        49314: '安全公告缺对外说明，补上才能发布。',
        42001: '当前账号没有这个权限。',
      }
      setAdminError((code && fallback[code]) || '操作失败，请稍后再试。')
      console.error('[changelog] transition failed', err)
    } finally {
      setActionBusy(false)
    }
  }

  // 状态动作按角色分档，和后端对齐：
  // HELPER 只放 submit / approve / reject / request-changes（transitionStaff）；
  // publish / offline / archive / delete 是 requireAdmin —— 给 HELPER 摆出来只会 403。
  const ADMIN_ONLY_ACTIONS: ReadonlySet<string> = new Set(['publish', 'offline', 'archive', 'delete'])
  const canAdmin = hasRole('ADMIN')
  const adminActions: TransitionAction[] = adminRelease
    ? allowedActionsFor(adminRelease.status)
        .filter((action) => canAdmin || !ADMIN_ONLY_ACTIONS.has(action))
        .map((action) => ({
        key: action,
        label: ACTION_META[action].label,
        tone: ACTION_META[action].danger ? ('danger' as const) : undefined,
        needOpinion: action === 'reject' || action === 'request-changes',
      }))
    : []

  /**
   * 收藏（2026-12-13）。两处细节别动：
   * 1. 只更新 bookmarked 这一个 state，不重绘整页 —— 连点时第二下会落在旧节点上，
   *    这是收藏按钮最容易踩的坑（键盘/触屏双击尤其明显）。
   * 2. 收藏状态从 /changelog/me/bookmarks 反查，不新增「单条是否已收藏」接口。
   *    书签量级小，一页 200 条足够覆盖；真过万再说。
   */
  const [bookmarked, setBookmarked] = useState(false)
  const [bookmarkBusy, setBookmarkBusy] = useState(false)
  const [bookmarkHint, setBookmarkHint] = useState('')

  useEffect(() => {
    if (!user || !id) {
      setBookmarked(false)
      return
    }
    let alive = true
    getMyBookmarks({ page: 1, pageSize: 200 })
      .then((res) => {
        if (!alive) return
        const hit = (res.items ?? []).some(
          (entry) => entry.release?.releaseId === id && entry.bookmark?.status !== 'CANCELED',
        )
        setBookmarked(hit)
      })
      .catch(() => {
        // 没登录或接口挂了都不该挡住正文阅读，静默降级成「未收藏」。
        if (alive) setBookmarked(false)
      })
    return () => {
      alive = false
    }
  }, [user, id, reloadKey])

  const toggleBookmark = async () => {
    if (!id || bookmarkBusy) return
    setBookmarkBusy(true)
    setBookmarkHint('')
    const next = !bookmarked
    try {
      if (next) await bookmarkRelease(id)
      else await unbookmarkRelease(id)
      setBookmarked(next)
      setBookmarkHint(next ? '已收进「我的内容 · 版本书签」' : '已取消收藏')
    } catch (err) {
      // 常见是没登录（401/41001）。别弹一整页错误，正文还在，就一行提示。
      setBookmarkHint(err instanceof Error && err.message ? '收藏失败，请稍后再试' : '收藏失败')
    } finally {
      setBookmarkBusy(false)
    }
  }
  useEffect(() => {
    if (id) run(() => getChangelogRelease(id) as Promise<ChangelogReleaseDetail>)
  }, [run, id, reloadKey])

  // 相邻版本没有独立接口：取同一排序（发布时间倒序）的列表再定位当前版本
  useEffect(() => {
    runList(() => getChangelogReleases({ page: 1, pageSize: 100 }) as Promise<PageResult<ReleaseBrief>>)
  }, [runList])

  const index = list?.items.findIndex((item) => item.releaseId === id) ?? -1
  const previous = index > 0 ? list?.items[index - 1] : undefined
  const next = index >= 0 && list ? list.items[index + 1] : undefined
  const hasBody = Boolean(data?.body)
  const hasGroups = Boolean(data?.groups?.length)

  return (
    <PageLayout variant="public">
      <article className="mx-auto max-w-3xl">
        <BackNav to={ROUTES.CHANGELOG} label="更新日志" />

        {/* 只给 staff 看（HELPER/ADMIN/OWNER）—— 后端 admin 端点一律 requireStaff。
            公开页面上摆一个点了 403 的按钮，比不摆更糟。 */}
        {hasRole('HELPER') ? (
          <div className="mt-3 flex justify-end">
            <button
              type="button"
              className="btn-ink-ghost px-3 py-1 text-xs"
              onClick={() => void openAdmin()}
            >
              管理此版本
            </button>
          </div>
        ) : null}

        {loading && <LoadingState text="正在加载更新日志" />}
        {!loading && error && (
          <ErrorState
            message={
              error.code === 49300
                ? '这个版本不存在，或者还没有公开。'
                : error.code === 49130 || error.code === 49131 || error.code === 49132
                  ? '版本信息依赖的内容服务暂时不可用，请稍后再试。'
                  : error.code < 0
                    ? '网络异常，没能加载更新日志，请检查连接后重试。'
                    : `更新日志加载失败（错误码 ${error.code}）`
            }
            onRetry={() => setReloadKey((key) => key + 1)}
          />
        )}

        {data && (
          <>
            <header>
              <h1 className="flex flex-wrap items-center gap-2 font-display text-2xl leading-snug text-indigo">
                <Seal text="版" />
                {data.versionName && <span className="text-ochre">{data.versionName}</span>}
                {data.title}
              </h1>
              <InkStroke className="my-5" />
              <div className="flex flex-wrap items-center gap-x-4 gap-y-2 text-xs text-text-muted">
                {data.type && <span className="chip-ink">{changelogTypeLabel(data.type)}</span>}
                {data.impactLevel && <span>影响等级 {impactLabel(data.impactLevel)}</span>}
                {data.releasedAt && <span>发布于 <TimeDisplay iso={data.releasedAt} /></span>}
                {data.effectiveAt && <span>生效于 <TimeDisplay iso={data.effectiveAt} /></span>}
                {data.minecraftVersion && <span>适配 {data.minecraftVersion}</span>}
                {/* 只有登录用户才给收藏按钮：公开页摆一个点了 401 的按钮比不摆更糟。 */}
                {user && (
                  <button
                    type="button"
                    onClick={() => void toggleBookmark()}
                    disabled={bookmarkBusy}
                    aria-pressed={bookmarked}
                    className={`ml-auto inline-flex items-center gap-1 rounded border px-2 py-1 text-xs transition-colors disabled:opacity-60 ${
                      bookmarked
                        ? 'border-ochre/50 bg-ochre/10 text-ochre'
                        : 'border-rim text-text-muted hover:border-ochre/50 hover:text-ochre'
                    }`}
                  >
                    {bookmarked ? '已收藏' : '收藏这个版本'}
                  </button>
                )}
              </div>
              {bookmarkHint && (
                <p className="mt-2 text-right text-[11px] text-text-faint" role="status">{bookmarkHint}</p>
              )}
            </header>

            {data.summary && (
              <p className="mt-8 border-l-2 border-indigo pl-4 text-sm leading-relaxed text-text-secondary">{data.summary}</p>
            )}

            {hasBody && (
              <div className="mt-8">
                <Prose text={data.body} />
              </div>
            )}

            {!!data.groups?.length && (
              <div className="mt-10 space-y-8">
                {data.groups.map((group, groupIndex) => (
                  <section key={group.title ?? group.type ?? groupIndex}>
                    <h2 className="font-display text-lg text-text-primary">
                      {group.title ?? (group.type ? GROUP_LABELS[group.type] ?? group.type : '变更')}
                    </h2>
                    {group.description && (
                      <p className="mt-2 text-sm leading-relaxed text-text-muted">{group.description}</p>
                    )}
                    {!!group.items?.length && (
                      <ul className="mt-3 space-y-2">
                        {group.items.map((item, itemIndex) => (
                          <li key={item.title ?? itemIndex} className="rounded-lg border border-rim p-3">
                            <div className="flex flex-wrap items-baseline gap-x-2 gap-y-1">
                              <span className="text-sm text-text-primary">{item.title}</span>
                              {item.component && <span className="text-xs text-text-muted">[{item.component}]</span>}
                              {item.severity && (
                                <span className="ml-auto text-xs text-ochre">{SEVERITY_LABELS[item.severity] ?? item.severity}</span>
                              )}
                            </div>
                            {item.description && (
                              <p className="mt-1 text-xs leading-relaxed text-text-muted">{item.description}</p>
                            )}
                          </li>
                        ))}
                      </ul>
                    )}
                  </section>
                ))}
              </div>
            )}

            {!!data.knownIssues?.length && (
              <section className="mt-10">
                <h2 className="font-display text-lg text-cinnabar">已知问题</h2>
                <ul className="mt-3 list-disc space-y-1 pl-6 text-sm leading-relaxed text-text-secondary">
                  {data.knownIssues.map((issue) => <li key={issue}>{issue}</li>)}
                </ul>
              </section>
            )}

            {!!data.compatibilityNotes?.length && (
              <section className="mt-10">
                <h2 className="font-display text-lg text-text-primary">兼容说明</h2>
                <ul className="mt-3 list-disc space-y-1 pl-6 text-sm leading-relaxed text-text-secondary">
                  {data.compatibilityNotes.map((note) => <li key={note}>{note}</li>)}
                </ul>
              </section>
            )}

            {!hasBody && !hasGroups && !data.knownIssues?.length && !data.compatibilityNotes?.length && (
              <EmptyState title="暂无更新说明" text="这个版本还没有填写正文与变更明细。" />
            )}
          </>
        )}

        <AdjacentNav
          previous={previous && { to: `${ROUTES.CHANGELOG}/${previous.releaseId}`, title: `${previous.versionName} ${previous.title}` }}
          next={next && { to: `${ROUTES.CHANGELOG}/${next.releaseId}`, title: `${next.versionName} ${next.title}` }}
        />
      </article>

      {adminOpen ? (
        <SideDrawer
          title="管理这个版本"
          description={adminRelease ? `${adminRelease.versionName} · ${adminRelease.title}` : '正在读取后台信息'}
          onClose={() => setAdminOpen(false)}
        >
          <div className="min-h-0 flex-1 space-y-4 overflow-y-auto px-5 py-4">
            {adminLoading ? <p className="text-[13px] text-text-muted">正在读取…</p> : null}

            {adminRelease ? (
              <>
                <div className="flex items-center gap-2 text-[12.5px] text-text-secondary">
                  <span className="text-text-muted">当前状态</span>
                  <span className="chip-ink">{contentStatusLabel(adminRelease.status)}</span>
                </div>

                <StatusTransitionPanel
                  statusLabel={contentStatusLabel(adminRelease.status)}
                  actions={adminActions}
                  reason={reason}
                  onReasonChange={setReason}
                  reasonPlaceholder="这次操作的理由，会进审计"
                  opinion={opinion}
                  onOpinionChange={setOpinion}
                  busy={actionBusy}
                  error={adminError}
                  notice={actionNotice || null}
                  onAction={(key) => void handleAction(key)}
                  hint="驳回和要求修改要写给作者看的话；其余动作只留内部理由。"
                />

                {adminActions.length === 0 ? (
                  <p className="rounded-sm border border-rim/70 px-3 py-2 text-[12.5px] text-text-muted">
                    这个状态没有可执行的动作。
                  </p>
                ) : null}
              </>
            ) : null}

            {!adminLoading && !adminRelease && adminError ? (
              <p className="text-[12.5px] text-oxblood">{adminError}</p>
            ) : null}
          </div>
        </SideDrawer>
      ) : null}
    </PageLayout>
  )
}
