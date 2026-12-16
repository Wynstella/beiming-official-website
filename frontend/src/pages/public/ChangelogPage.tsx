/** 更新日志页 —— 发布类型筛选 + 分页 */
import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { Pagination } from '../../components/data-display/Pagination'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { useRequest } from '../../hooks/useRequest'
import { usePagination } from '../../hooks/usePagination'
import { getChangelogReleases } from '../../api/modules/public'
import { ROUTES } from '../../constants/routes'
import { CHANGELOG_TYPES, changelogTypeLabel } from '../../components/content/format'
import { cn } from '../../utils/cn'
import type { ChangelogSummary } from '../../types/domain'
import type { PageResult } from '../../types/api'
import { leadSentence } from '../../lib/leadText'
import { RevealOnScroll } from '../../lib/scrollMotion'
import { Plus } from 'lucide-react'
import { ReleaseEditorDrawer, type ReleaseEditorPayload } from '../../components/changelog/ReleaseEditorDrawer'
import { usePageMenu } from '../../hooks/usePageMenu'
import { usePermissions } from '../../hooks/usePermissions'
import type { MenuItem } from '../../components/context-menu/StationMenu'
import { createAdminRelease } from '../../api/modules/changelogAdmin'

const PAGE_SIZE = 12

export function ChangelogPage() {
  const { page, pageSize, goTo, reset } = usePagination({ defaultPageSize: PAGE_SIZE })
  const [type, setType] = useState('')
  const [reloadKey, setReloadKey] = useState(0)
  const { data, loading, error, run } = useRequest<PageResult<ChangelogSummary>>()
  const { hasRole } = usePermissions()
  const [editorOpen, setEditorOpen] = useState(false)
  const [saving, setSaving] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)
  const [notice, setNotice] = useState('')

  /**
   * 右键空白处和标题栏那个按钮共用一份定义 —— 只写一次，
   * 不会出现「右键有、按钮没有」或者反过来。
   * 后端 POST /changelog/admin/releases 是 requireStaff（HELPER/ADMIN/OWNER）：
   * 普通登录用户点了只会 403。HELPER 建出来是 DRAFT 走审核，ADMIN/OWNER 建出来即 APPROVED。
   */
  const canCreate = hasRole('HELPER')
  const pageMenu: MenuItem[] = canCreate
    ? [
        {
          kind: 'item',
          label: '新建更新日志',
          icon: <Plus size={13} />,
          onSelect: () => {
            setSaveError(null)
            setEditorOpen(true)
          },
        },
      ]
    : []
  usePageMenu(pageMenu)

  async function handleCreate(payload: ReleaseEditorPayload) {
    setSaving(true)
    setSaveError(null)
    try {
      await createAdminRelease(payload)
      setEditorOpen(false)
      setNotice(`已创建 ${payload.versionName}：管理员免审，状态已通过，点「发布」即可公开。`)
      setReloadKey((key) => key + 1)
    } catch (err) {
      // 英文错误码对用户没意义，换成人话；原文留控制台给排查
      const code = (err as { code?: number })?.code
      const fallback: Record<number, string> = {
        49311: '这个 slug 或版本号已经有人用了，换一个。',
        49315: '至少要有一组变更，且每组都要有条目。',
        49314: '安全公告必须写一句对外说明。',
        42001: '当前账号没有建版本的权限。',
      }
      setSaveError((code && fallback[code]) || '创建失败，请稍后再试。')
      console.error('[changelog] create failed', err)
    } finally {
      setSaving(false)
    }
  }

  useEffect(() => {
    run(() => getChangelogReleases({ page, pageSize, type: type || undefined }))
  }, [run, page, pageSize, type, reloadKey])

  const chooseType = (next: string) => {
    if (next === type) return
    setType(next)
    // 换类型回到第一页，否则会停在一个超出新结果集的页码上
    reset()
  }

  return (
    <PageLayout variant="public">
      <div className="mx-auto max-w-3xl">
        <header className="mb-8">
          <p className="font-display text-[11px] tracking-[0.4em] text-text-muted">CHANGELOG</p>
          <h1 className="mt-2 flex items-center gap-2 font-display text-2xl text-indigo">
            <Seal text="历" />
            更新日志
          </h1>
          <p className="mt-3 max-w-2xl text-sm leading-relaxed text-text-secondary">
            服务端、插件、规则与资源包的变更记录，按发布时间倒序排列。
          </p>
          <InkStroke className="mt-5" />
          {canCreate ? (
            <button
              type="button"
              className="btn-ink-ghost mt-4 inline-flex items-center gap-1.5 px-3 py-1.5 text-xs"
              onClick={() => {
                setSaveError(null)
                setEditorOpen(true)
              }}
            >
              <Plus size={13} />
              新建更新日志
            </button>
          ) : null}
          {notice ? (
            <p className="mt-3 rounded-sm border border-ink-700/25 bg-ochre/[0.06] px-3 py-2 text-[12.5px] text-text-secondary">
              {notice}
            </p>
          ) : null}
        </header>

        <div role="group" aria-label="按发布类型筛选" className="mb-6 flex flex-wrap gap-2">
          {[{ value: '', label: '全部' }, ...CHANGELOG_TYPES].map((option) => {
            const active = option.value === type
            return (
              <button
                key={option.value || 'all'}
                type="button"
                aria-pressed={active}
                onClick={() => chooseType(option.value)}
                className={cn('chip-ink', active && 'chip-ink-active')}
              >
                {option.label}
              </button>
            )
          })}
        </div>

        {loading && <LoadingState text="正在加载更新日志" />}
        {!loading && error && (
          <ErrorState message="更新日志加载失败" onRetry={() => setReloadKey((key) => key + 1)} />
        )}
        {!loading && !error && data && data.items.length === 0 && (
          data.total > 0 ? (
            // 有数据但当前页为空 = 页码越界（两次请求之间数据变少才会出现），
            // 不能盖成「还没有发布记录」
            <EmptyState
              title="这一页没有更新"
              text={`目前共有 ${data.total} 条更新记录，当前页码已经超出范围。`}
              action={(
                <button type="button" onClick={reset} className="btn-ink-ghost px-4 py-1.5 text-xs">
                  回到第一页
                </button>
              )}
            />
          ) : (
            <EmptyState
              title={type ? '该类型暂无更新' : '暂无更新记录'}
              text={type ? '这个类型下还没有发布记录，可以切换到其他类型或查看全部。' : '项目还没有发布更新日志，版本变更会按时间记录在这里。'}
              action={type ? (
                <button type="button" onClick={() => chooseType('')} className="btn-ink-ghost px-4 py-1.5 text-xs">
                  查看全部更新
                </button>
              ) : undefined}
            />
          )
        )}
        {!loading && !error && !!data?.items.length && (
          <ol className="space-y-3">
            {data.items.map((release, i) => {
              const date = release.releasedAt ?? release.publishedAt
              return (
                <RevealOnScroll as="li" key={release.releaseId} delay={(i % 6) * 60}>
                  <Link to={`${ROUTES.CHANGELOG}/${release.releaseId}`} className="group block panel-ink p-5 transition-colors hover:border-indigo">
                    <div className="flex flex-wrap items-baseline gap-x-3 gap-y-1">
                      <span className="font-display text-sm text-ochre">{release.versionName}</span>
                      <h2 className="font-display text-lg text-text-primary transition-colors group-hover:text-indigo">{release.title}</h2>
                    </div>
                    {release.summary && (
                      <p className="mt-2 text-sm leading-relaxed text-text-secondary">{leadSentence(release.summary)}</p>
                    )}
                    <div className="mt-3 flex flex-wrap items-center gap-x-3 gap-y-2 text-xs text-text-muted">
                      {release.type && <span className="chip-ink">{changelogTypeLabel(release.type)}</span>}
                      {date && <span><TimeDisplay iso={date} /></span>}
                      {!!release.groups?.length && (
                        <span className="ml-auto">
                          {release.groups.map((group, index) => group.title ?? group.type ?? `变更 ${index + 1}`).join(' · ')}
                        </span>
                      )}
                    </div>
                  </Link>
                </RevealOnScroll>
              )
            })}
          </ol>
        )}

        {!!data && data.total > pageSize && (
          <Pagination page={page} pageSize={pageSize} total={data.total} onChange={goTo} />
        )}
        {!!data && data.total > 0 && (
          <p className="mt-2 text-center text-xs text-text-muted">
            共 {data.total} 条更新{type ? '（当前按发布类型筛选）' : ''}
          </p>
        )}
      </div>

      {editorOpen ? (
        <ReleaseEditorDrawer
          onClose={() => setEditorOpen(false)}
          onSubmit={handleCreate}
          busy={saving}
          error={saveError}
        />
      ) : null}
    </PageLayout>
  )
}
