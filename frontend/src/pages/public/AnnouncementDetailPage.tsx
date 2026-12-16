/** 公告详情页 —— 面包屑 + 正文排版 + 相邻公告 */
import { useEffect, useState } from 'react'
import { Link, useParams, useLocation } from 'react-router-dom'
import { BackNav } from '../../components/content/BackNav'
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
import { getCategories, getContentDetail, getContentItems } from '../../api/modules/public'
import {
  approveAdminContent,
  archiveAdminContent,
  deleteAdminContent,
  getAdminContentItem,
  offlineAdminContent,
  publishAdminContent,
  rejectAdminContent,
  requestContentChanges,
  submitContentReview,
  updateAdminContent,
  type AdminContentItem,
} from '../../api/modules/adminContent'
import { ContentEditorDrawer, contentStatusLabel } from '../../components/content/ContentEditorDrawer'
import type { TransitionAction } from '../../components/admin/StatusTransitionPanel'
import { useAuth } from '../../hooks/useAuth'
import { ROUTES } from '../../constants/routes'
import { NOTICE_CATEGORY_PREFIX, categoriesOf, tagsOf, textOf } from '../../components/content/format'
import type { PageResult } from '../../types/api'

/**
 * 详情接口比前端 ContentDetailView 多返回分类、标签和作者，按实际形状读。
 *
 * 字段取自 ContentModule.detailMap()：contentId / type / slug / title / summary /
 * coverUrl / category{...}|null / tags[{...}] / visibility / authorDisplayName /
 * memberSnapshot / publishedAt / updatedAt / createdAt / visibleFrom / visibleUntil /
 * body / seo —— **没有 `content` 字段**，旧实现回退读它，那个分支永远拿不到值。
 */
interface AnnouncementDetail {
  title: string
  summary?: string
  body?: string
  publishedAt?: string
  updatedAt?: string
  category?: unknown
  tags?: unknown
  authorDisplayName?: string
}

interface AnnouncementBrief {
  contentId: string
  title: string
}

/** 公告状态机：和 ContentModule 的 from 列表对齐。编辑入口只给 ADMIN/OWNER，发布权在他们手里，草稿也能一步发布。 */
function contentActions(status: string): TransitionAction[] {
  const list: TransitionAction[] = []
  if (['DRAFT', 'NEEDS_CHANGES', 'REJECTED'].includes(status)) {
    list.push({ key: 'publish', label: '直接发布', tone: 'primary' })
    list.push({ key: 'submit', label: '提交审核' })
  }
  if (status === 'PENDING_REVIEW') {
    list.push({ key: 'approve', label: '审核通过', tone: 'primary', needOpinion: true })
    list.push({ key: 'reject', label: '驳回', tone: 'danger', needOpinion: true })
    list.push({ key: 'request-changes', label: '要求修改', needOpinion: true })
  }
  if (status === 'APPROVED') {
    list.push({ key: 'publish', label: '发布', tone: 'primary' })
  }
  if (status === 'PUBLISHED') {
    list.push({ key: 'offline', label: '下线' })
  }
  if (!['DELETED', 'ARCHIVED'].includes(status)) {
    list.push({ key: 'archive', label: '归档' })
    list.push({ key: 'delete', label: '删除', tone: 'danger' })
  }
  return list
}

export function AnnouncementDetailPage() {
  const { id } = useParams<{ id: string }>()
  const location = useLocation()
  /** 从列表点进来时标题随 state 带过来，新页面一挂载就有 —— 共享元素过渡靠它匹配。 */
  const initialTitle = (location.state as { title?: string } | null)?.title
  const [reloadKey, setReloadKey] = useState(0)
  const { data, loading, error, run } = useRequest<AnnouncementDetail>()

  useDocumentMeta(data ? { title: `${data.title} · 北冥`, description: data.summary, type: 'article' } : null)
  const { data: list, run: runList } = useRequest<PageResult<AnnouncementBrief>>()

  const { user } = useAuth()
  const canEdit = user?.role === 'ADMIN' || user?.role === 'OWNER'
  const [editing, setEditing] = useState(false)
  const [adminItem, setAdminItem] = useState<AdminContentItem | null>(null)
  const [busy, setBusy] = useState(false)
  const [drawerError, setDrawerError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  /** 公告只认 notice-* 那套分类（全服通告 / 各服务器），指南章节不进来 */
  const [noticeCategories, setNoticeCategories] = useState<Array<{ categoryId: string; name: string }>>([])

  useEffect(() => {
    let alive = true
    void getCategories()
      .then((payload: unknown) => {
        if (!alive) return
        setNoticeCategories(
          categoriesOf(payload)
            .filter((item) => item.slug.startsWith(NOTICE_CATEGORY_PREFIX))
            .map((item) => ({ categoryId: item.categoryId, name: item.name })),
        )
      })
      .catch(() => {
        if (alive) setNoticeCategories([])
      })
    return () => {
      alive = false
    }
  }, [])

  const describeError = (err: unknown) => {
    if (err && typeof err === 'object' && 'message' in err) {
      const code = (err as { code?: number }).code
      if (code === 40001) return '内容校验没通过：标题 2~120 字、正文不能为空、理由 1~200 字。'
      return String((err as { message?: unknown }).message ?? '操作失败')
    }
    return '操作失败'
  }

  const openEditor = async () => {
    if (!id) return
    setEditing(true)
    setDrawerError(null)
    setNotice(null)
    try {
      setAdminItem(await getAdminContentItem(id))
    } catch (err) {
      setDrawerError(describeError(err))
    }
  }

  const reload = () => setReloadKey((key) => key + 1)

  const saveContent = async (payload: {
    title: string
    summary: string
    body: string
    reason: string
    categoryId?: string
  }) => {
    if (!id) return
    if (!payload.title.trim() || payload.title.trim().length < 2) {
      setDrawerError('标题至少 2 个字')
      return
    }
    if (!payload.reason.trim()) {
      setDrawerError('先填操作理由，所有写操作都要进审计')
      return
    }
    setBusy(true)
    setDrawerError(null)
    try {
      const next = await updateAdminContent(id, {
        title: payload.title.trim(),
        // 空串照传：undefined 会被 JSON 丢掉，后端 containsKey 判 false → 摘要留着旧值
        summary: payload.summary.trim(),
        body: payload.body,
        // 清空分类必须显式传 null：undefined 会被 JSON 丢掉，后端保留旧分类。
        categoryId: payload.categoryId || null,
        reason: payload.reason.trim(),
      })
      setAdminItem(next)
      setNotice('已保存')
      reload()
    } catch (err) {
      setDrawerError(describeError(err))
    } finally {
      setBusy(false)
    }
  }

  const runTransition = async (key: string, payload: { reason: string; reviewOpinion: string }) => {
    if (!id) return
    if (!payload.reason.trim()) {
      setDrawerError('先填操作理由，所有流转都要进审计')
      return
    }
    setBusy(true)
    setDrawerError(null)
    setNotice(null)
    try {
      const reason = payload.reason.trim()
      if (key === 'submit') await submitContentReview(id, { reason })
      else if (key === 'approve') await approveAdminContent(id, { reason, reviewOpinion: payload.reviewOpinion.trim() })
      else if (key === 'reject') await rejectAdminContent(id, { reason, reviewOpinion: payload.reviewOpinion.trim() })
      else if (key === 'request-changes')
        await requestContentChanges(id, { reason, reviewOpinion: payload.reviewOpinion.trim() })
      else if (key === 'publish') await publishAdminContent(id, { reason })
      else if (key === 'offline') await offlineAdminContent(id, { reason })
      else if (key === 'archive') await archiveAdminContent(id, { reason })
      else if (key === 'delete') await deleteAdminContent(id, { reason })

      setAdminItem(await getAdminContentItem(id))
      setNotice('已执行')
      reload()
    } catch (err) {
      setDrawerError(describeError(err))
    } finally {
      setBusy(false)
    }
  }

  useEffect(() => { if (id) run(() => getContentDetail(id) as unknown as Promise<AnnouncementDetail>) }, [run, id, reloadKey])

  // 相邻条目没有独立接口，只能取同序列表（发布时间倒序）再定位当前条
  useEffect(() => {
    runList(() => getContentItems({ page: 1, pageSize: 100 }) as unknown as Promise<PageResult<AnnouncementBrief>>)
  }, [runList])

  const index = list?.items.findIndex((item) => item.contentId === id) ?? -1
  const previous = index > 0 ? list?.items[index - 1] : undefined
  const next = index >= 0 && list ? list.items[index + 1] : undefined

  const body = data?.body ?? ''
  const category = textOf(data?.category)
  const tags = tagsOf(data?.tags)

  return (
    <PageLayout variant="public">
      <article className="mx-auto max-w-3xl">
        <BackNav to={ROUTES.ANNOUNCEMENTS} label="公告" />

        {loading && <LoadingState text="正在加载公告" />}
        {!loading && error && (
          <div>
            {/* 后端把「不存在」和「不再公开」分成两个码，界面不能都盖成一句「加载失败」 */}
            <ErrorState
              message={
                error.code === 43400
                  ? '找不到这条公告，链接可能已经失效。'
                  : error.code === 43412
                    ? '这条公告已经下线，或者还没到公开时间。'
                    : error.code < 0
                      ? '网络异常，没能加载公告，请检查连接后重试。'
                      : `公告加载失败（错误码 ${error.code}）`
              }
              onRetry={() => setReloadKey((key) => key + 1)}
            />
            <p className="mt-2 text-center text-xs text-text-muted">
              <Link to={ROUTES.ANNOUNCEMENTS} className="text-ochre transition-colors hover:text-indigo">
                先看看其他公告
              </Link>
            </p>
          </div>
        )}

        {/* 标题占位只在加载中出现；请求失败时不能把标题留着，否则看起来像加载成功了 */}
        {(data?.title || (loading && initialTitle)) && (
          <header>
            <h1
              style={{ viewTransitionName: `ann-title-${id ?? 'unknown'}` }}
              className="flex items-center gap-2 font-display text-2xl leading-snug text-indigo"
            >
              <Seal text="文" />
              {data?.title ?? initialTitle}
            </h1>
            {canEdit && (
              <button
                type="button"
                className="mt-3 rounded-sm border border-rim px-3 py-1 text-[12.5px] text-text-secondary hover:border-indigo hover:text-indigo"
                onClick={() => void openEditor()}
              >
                编辑公告
              </button>
            )}
            <InkStroke className="my-5" />
            <div className="flex flex-wrap items-center gap-x-4 gap-y-2 text-xs text-text-muted">
              {category && <span className="text-ochre">{category}</span>}
              {data?.publishedAt && (
                <span>
                  发布于 <TimeDisplay iso={data.publishedAt} />
                </span>
              )}
              {data?.authorDisplayName && <span>{data.authorDisplayName}</span>}
            </div>
            {!!tags.length && (
              <div className="mt-3 flex flex-wrap gap-1.5">
                {tags.map((tag) => <span key={tag} className="chip-ink">{tag}</span>)}
              </div>
            )}
          </header>
        )}

        {data && (
          <div className="mt-8">
            {data.summary && <p className="mb-6 border-l-2 border-indigo pl-4 text-sm leading-relaxed text-text-secondary">{data.summary}</p>}
            {body ? (
              <Prose text={body} />
            ) : (
              <EmptyState title="暂无正文" text="这条公告还没有填写正文内容。" />
            )}
          </div>
        )}

        {editing && (
          <ContentEditorDrawer
            title="编辑公告"
            subtitle={adminItem ? `当前状态：${contentStatusLabel(adminItem.status)}` : undefined}
            status={adminItem?.status ?? ''}
            actions={contentActions(adminItem?.status ?? '')}
            busy={busy}
            error={drawerError}
            notice={notice}
            categoryOptions={noticeCategories}
            onClose={() => setEditing(false)}
            onSave={(payload) => void saveContent(payload)}
            onAction={(key, payload) => void runTransition(key, payload)}
            initial={{
              title: adminItem?.title ?? data?.title ?? '',
              summary: adminItem?.summary ?? data?.summary ?? '',
              body: adminItem?.body ?? body,
              categoryId: adminItem?.categoryId ?? undefined,
            }}
          />
        )}

        <AdjacentNav
          previous={previous && { to: `${ROUTES.ANNOUNCEMENTS}/${previous.contentId}`, title: previous.title }}
          next={next && { to: `${ROUTES.ANNOUNCEMENTS}/${next.contentId}`, title: next.title }}
        />
      </article>
    </PageLayout>
  )
}
