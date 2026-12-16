/** 公告列表页 —— 分类筛选 + 分页 */
import { useEffect, useState } from 'react'
import { TransitionLink } from '../../components/common/TransitionLink'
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
import { getCategories, getContentItems } from '../../api/modules/public'
import { ROUTES } from '../../constants/routes'
import { NOTICE_CATEGORY_PREFIX, categoriesOf, textOf } from '../../components/content/format'
import { cn } from '../../utils/cn'
import type { PageResult } from '../../types/api'
import { leadSentence } from '../../lib/leadText'
import { RevealOnScroll } from '../../lib/scrollMotion'
import { ContentEditorDrawer } from '../../components/content/ContentEditorDrawer'
import { usePageMenu } from '../../hooks/usePageMenu'
import { usePermissions } from '../../hooks/usePermissions'
import { createAdminContent } from '../../api/modules/adminContent'
import type { MenuItem } from '../../components/context-menu/StationMenu'

/** 按后端实际返回的形状读：分类是对象，摘要字段前端类型里还没有 */
interface AnnouncementItem {
  contentId: string
  title: string
  summary?: string
  category?: unknown
  publishedAt?: string
}

const PAGE_SIZE = 12

export function AnnouncementListPage() {
  const { page, pageSize, goTo, reset } = usePagination({ defaultPageSize: PAGE_SIZE })
  const [categoryId, setCategoryId] = useState('')
  // 失败后靠这个计数重跑同一个 effect，比把 run 放进按钮回调更不容易漏依赖
  const [reloadKey, setReloadKey] = useState(0)
  /** 右键「新建公告」 */
  const [createOpen, setCreateOpen] = useState(false)
  const [createBusy, setCreateBusy] = useState(false)
  const [createError, setCreateError] = useState<string | null>(null)
  const [createNotice, setCreateNotice] = useState<string | null>(null)
  const { hasRole } = usePermissions()
  // 「新建公告」走 POST /content/admin/items，后端只收 ADMIN/OWNER；用 HELPER 判会让 HELPERS
  // 看到入口却一点 403。hasRole('ADMIN') 是 >= ADMIN，即 ADMIN/OWNER。
  const canPublish = hasRole('ADMIN')
  const { data, loading, error, run } = useRequest<PageResult<AnnouncementItem>>()
  const { data: categoryData, run: runCategories } = useRequest<unknown>()

  useEffect(() => { runCategories(() => getCategories()) }, [runCategories])

  useEffect(() => {
    run(() => getContentItems({
      page,
      pageSize,
      categoryId: categoryId || undefined,
    }) as unknown as Promise<PageResult<AnnouncementItem>>)
  }, [run, page, pageSize, categoryId, reloadKey])

  // 共表里既有 guide-* 又有 notice-*，公告只显示自己那套（全服通告 / 各服务器）
  const categories = categoriesOf(categoryData).filter((item) =>
    item.slug.startsWith(NOTICE_CATEGORY_PREFIX),
  )

  /** 右键空白处给「新建公告」——只有能写内容的人才看得到。 */
  const pageMenu: MenuItem[] = canPublish
    ? [
        {
          kind: 'item',
          label: '新建公告',
          onSelect: () => {
            setCreateError(null)
            setCreateNotice(null)
            setCreateOpen(true)
          },
        },
      ]
    : []
  usePageMenu(pageMenu)

  /** 建的是草稿：发布要走后台的状态流转，页内不假装一步到位。 */
  const saveNewNotice = async (payload: {
    title: string
    summary: string
    body: string
    reason: string
    categoryId?: string
  }) => {
    setCreateBusy(true)
    setCreateError(null)
    try {
      await createAdminContent({
        type: 'ANNOUNCEMENT',
        slug: `notice-${Date.now()}`,
        title: payload.title.trim(),
        summary: payload.summary.trim(),
        body: payload.body,
        // 清空分类必须显式传 null（undefined 会被 JSON 丢掉，后端保留旧值）。
        categoryId: payload.categoryId || null,
        visibility: 'PUBLIC',
        reason: payload.reason.trim(),
      })
      setCreateOpen(false)
      setCreateNotice('公告已建好并审核通过（管理员免审），到详情页点「发布」即可上线。')
      setReloadKey((current) => current + 1)
    } catch (err) {
      setCreateError(
        err && typeof err === 'object' && 'message' in err
          ? String((err as { message?: unknown }).message ?? '新建失败')
          : '新建失败',
      )
    } finally {
      setCreateBusy(false)
    }
  }

  const chooseCategory = (next: string) => {
    if (next === categoryId) return
    setCategoryId(next)
    // 换分类必须回到第一页：停在第 3 页会看到空列表，用户会以为这个分类没有内容
    reset()
  }

  return (
    <PageLayout variant="public">
      <div className="mx-auto max-w-3xl">
        <header className="mb-8">
          <p className="font-display text-[11px] tracking-[0.4em] text-text-muted">ANNOUNCEMENTS</p>
          <h1 className="mt-2 flex items-center gap-2 font-display text-2xl text-indigo">
            <Seal text="公" />
            公告
          </h1>
          <p className="mt-3 max-w-2xl text-sm leading-relaxed text-text-secondary">
            站点公告、维护安排与规则修订的正式发布栏。
          </p>
          <InkStroke className="mt-5" />
        </header>

        {!!categories.length && (
          <div role="group" aria-label="按分类筛选" className="mb-6 flex flex-wrap gap-2">
            {[{ categoryId: '', name: '全部' }, ...categories].map((category) => {
              const active = category.categoryId === categoryId
              return (
                <button
                  key={category.categoryId || 'all'}
                  type="button"
                  aria-pressed={active}
                  onClick={() => chooseCategory(category.categoryId)}
                  className={cn('chip-ink', active && 'chip-ink-active')}
                >
                  {category.name}
                </button>
              )
            })}
          </div>
        )}

        {loading && <LoadingState text="正在加载公告" />}
        {!loading && error && (
          <ErrorState message="公告加载失败" onRetry={() => setReloadKey((key) => key + 1)} />
        )}
        {!loading && !error && data && data.items.length === 0 && (
          <EmptyState
            title={categoryId ? '该分类暂无公告' : '暂无公告'}
            text={categoryId ? '这个分类下还没有发布内容，可以切换到其他分类或查看全部。' : '站点还没有发布公告，新的通知会出现在这里。'}
            action={categoryId ? (
              <button type="button" onClick={() => chooseCategory('')} className="btn-ink-ghost px-4 py-1.5 text-xs">
                查看全部公告
              </button>
            ) : undefined}
          />
        )}
        {!loading && !error && !!data?.items.length && (
          <ol className="space-y-3">
            {data.items.map((item, i) => {
              const category = textOf(item.category)
              return (
                <RevealOnScroll as="li" key={item.contentId} delay={(i % 6) * 60}>
                  <TransitionLink
                    to={`${ROUTES.ANNOUNCEMENTS}/${item.contentId}`}
                    state={{ title: item.title }}
                    className="group block panel-ink p-5 transition-colors hover:border-indigo"
                  >
                    <div className="flex flex-wrap items-baseline gap-x-3 gap-y-1">
                      {category && <span className="text-xs text-ochre">{category}</span>}
                      {/* 共享元素：点进去时这个标题会原地放大成详情页标题 */}
                      <h2
                        style={{ viewTransitionName: `ann-title-${item.contentId}` }}
                        className="font-display text-lg text-text-primary transition-colors group-hover:text-indigo"
                      >
                        {item.title}
                      </h2>
                    </div>
                    {item.summary && (
                      <p className="mt-2 text-sm leading-relaxed text-text-secondary">{leadSentence(item.summary)}</p>
                    )}
                    {item.publishedAt && (
                      <p className="mt-3 text-xs text-text-muted">
                        <TimeDisplay iso={item.publishedAt} />
                      </p>
                    )}
                  </TransitionLink>
                </RevealOnScroll>
              )
            })}
          </ol>
        )}

        {!!data && data.total > pageSize && (
          <Pagination page={page} pageSize={pageSize} total={data.total} onChange={goTo} />
        )}

        {createNotice && (
          <p className="mt-4 rounded-sm border border-jade/40 bg-jade/5 px-3 py-2 text-[12.5px] text-jade">
            {createNotice}
          </p>
        )}
      </div>

      {createOpen && (
        <ContentEditorDrawer
          title="新建公告"
          subtitle="管理员发布免审：建好就是已通过状态，再点「发布」才上线。"
          status="APPROVED"
          actions={[]}
          saveLabel="创建公告"
          showTransitions={false}
          busy={createBusy}
          error={createError}
          categoryOptions={categories.map((item) => ({ categoryId: item.categoryId, name: item.name }))}
          onClose={() => setCreateOpen(false)}
          onSave={(payload) => void saveNewNotice(payload)}
          onAction={() => undefined}
        />
      )}
    </PageLayout>
  )
}
