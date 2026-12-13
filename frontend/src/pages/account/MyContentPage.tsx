/**
 * 我的内容 — /me/content（2026-12-08）
 *
 * 三样东西合在一个页面里：我发的帖子、我收藏的帖子、我提交的举报。
 * 之前这三处都「能产生数据、找不到地方看」：
 * - 发帖只跳详情页，草稿/待审/被退回的帖子在公开列表里根本不出现，等于发完就丢；
 * - 收藏按钮在详情页，收藏完没有列表，收藏等于扔进黑洞；
 * - 举报提交成功只弹一句 toast，后续处理到哪一步完全看不到。
 *
 * 后端这两条是我这一轮补的（`GET /community/me/posts`、`/community/me/favorites`），
 * `/community/me/reports` 一直就有、只是没有页面。
 *
 * 三个契约细节：
 * 1. **草稿不能链到详情页**：`GET /community/posts/{id}` 只返回 APPROVED，
 *    草稿点进去是 404。所以只有 `status === 'APPROVED'` 的条目做成链接。
 * 2. **收藏没有收藏时间**：后端收藏集合只存 `用户:类型:对象` 字符串，没有时间戳，
 *    所以列表按发帖时间倒序，不是「最近收藏」。想按收藏时间排得先改存储。
 * 3. **响应是 Map 拼的**：字段全部按可选处理，缺字段时降级显示，不假设一定在。
 */
import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { BookMarked, Bookmark, FileText, Flag, PenLine } from 'lucide-react'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { Pagination } from '../../components/data-display/Pagination'
import { useRequest } from '../../hooks/useRequest'
import { getMyFavorites, getMyPosts, getMyReports } from '../../api/modules/community'
import { getMyBookmarks } from '../../api/modules/community'
import type { ChangelogBookmarkEntry } from '../../api/modules/community'

/** 版本书签条目。后端把书签记录和版本摘要分两层给，字段全是可选的。 */
type BookmarkEntry = ChangelogBookmarkEntry
import type { MyContentPost, MyContentReport } from '../../api/modules/community'
import { describeApiError } from '../../api/errorMessages'
import { ROUTES } from '../../constants/routes'
import type { PageResult } from '../../types/api'

const PAGE_SIZE = 10

type Tab = 'posts' | 'favorites' | 'reports' | 'bookmarks'

const TABS: { key: Tab; label: string; icon: typeof FileText }[] = [
  { key: 'posts', label: '我的帖子', icon: FileText },
  { key: 'favorites', label: '我的收藏', icon: Bookmark },
  { key: 'reports', label: '我的举报', icon: Flag },
  /**
   * 版本书签（2026-12-13）：更新日志详情页的收藏落到这里。
   * 跟「我的收藏」不是一回事 —— 那个收的是社区帖子，走 /community/me/favorites；
   * 这个收的是版本发布，走 /changelog/me/bookmarks，两套存储互不相通。
   */
  { key: 'bookmarks', label: '版本书签', icon: BookMarked },
]

/** 帖子状态 → 中文与配色。后端 POST_STATUSES 里的九个状态一个不漏，未知值保留原文。 */
const POST_STATUS: Record<string, { label: string; className: string }> = {
  DRAFT: { label: '草稿', className: 'text-text-muted border-ink-600/50' },
  PENDING_REVIEW: { label: '待审核', className: 'text-ochre border-ochre/40' },
  APPROVED: { label: '已发布', className: 'text-indigo border-indigo/40' },
  NEEDS_CHANGES: { label: '待修改', className: 'text-cinnabar border-cinnabar/40' },
  REJECTED: { label: '已退回', className: 'text-cinnabar border-cinnabar/40' },
  LOCKED: { label: '已锁定', className: 'text-text-muted border-ink-600/50' },
  OFFLINE: { label: '已下架', className: 'text-text-muted border-ink-600/50' },
  ARCHIVED: { label: '已归档', className: 'text-text-muted border-ink-600/50' },
  DELETED: { label: '已删除', className: 'text-text-muted border-ink-600/50' },
}

/**
 * 这条帖子现在能不能点「编辑」。
 *
 * 后端 updatePost 的规则：草稿 / 待修改 / 待审随时能改；已发布的只在提交后
 * 24 小时内能改，截止时刻由后端算好放在 editDeadline 里（窗口可配置）。
 * 前端只读这个字段，不自己拿 submittedAt 加 24 小时 —— 两边一旦不同步，
 * 就会出现「点进去发现改不了」或者「该能改却看不到入口」。
 */
function isEditable(post: MyContentPost): boolean {
  if (post.status === 'DRAFT' || post.status === 'NEEDS_CHANGES' || post.status === 'PENDING_REVIEW') return true
  if (post.status !== 'APPROVED' || !post.editDeadline) return false
  const deadline = Date.parse(post.editDeadline)
  return Number.isFinite(deadline) && deadline > Date.now()
}

const REPORT_STATUS: Record<string, { label: string; className: string }> = {
  OPEN: { label: '待处理', className: 'text-ochre border-ochre/40' },
  UNDER_REVIEW: { label: '处理中', className: 'text-indigo border-indigo/40' },
  RESOLVED: { label: '已处理', className: 'text-emerald-500 border-emerald-500/40' },
  DISMISSED: { label: '已驳回', className: 'text-text-muted border-ink-600/50' },
  ESCALATED: { label: '已上报', className: 'text-cinnabar border-cinnabar/40' },
}

/** 后端 `enumBody(body,"reasonType", Set.of(...))` 的白名单，别自己发明（ABUSE / PRIVACY 都不认）。 */
const REASON_LABEL: Record<string, string> = {
  SPAM: '垃圾广告',
  HARASSMENT: '骚扰攻击',
  INAPPROPRIATE: '不当内容',
  COPYRIGHT: '侵权',
  IMPERSONATION: '冒充他人',
  GAME_VIOLATION: '违反服务器规则',
  OTHER: '其他',
}

/** 后端给的是 ISO 字符串；只取到分钟，秒和时区尾巴对用户没意义。 */
function formatTime(value?: string | null): string {
  if (!value) return ''
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return ''
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

/** 状态徽标。未知状态原样显示，别吞掉新状态。 */
function StatusBadge({ status, map }: { status?: string; map: Record<string, { label: string; className: string }> }) {
  if (!status) return null
  const item = map[status] ?? { label: status, className: 'text-text-muted border-ink-600/50' }
  return (
    <span className={`inline-flex items-center rounded border px-1.5 py-0.5 text-[11px] leading-none ${item.className}`}>
      {item.label}
    </span>
  )
}

export function MyContentPage() {
  const [tab, setTab] = useState<Tab>('posts')
  const [page, setPage] = useState(1)

  const postReq = useRequest<PageResult<MyContentPost>>()
  const reportReq = useRequest<PageResult<MyContentReport>>()
  /**
   * 书签条目是 `{bookmark, release}` 两层包着的（后端把书签记录和版本摘要一起给），
   * 不是帖子那种扁平结构，所以单独一个请求容器，别硬塞进 postReq。
   */
  const bookmarkReq = useRequest<PageResult<BookmarkEntry>>()
  const active = tab === 'reports' ? reportReq : tab === 'bookmarks' ? bookmarkReq : postReq
  const { run: runPosts } = postReq
  const { run: runReports } = reportReq
  const { run: runBookmarks } = bookmarkReq

  // 切 tab 回到第一页：停在「第 3 页的收藏」再切到帖子，会是一片空。
  useEffect(() => {
    setPage(1)
  }, [tab])

  useEffect(() => {
    if (tab === 'reports') {
      void runReports(() => getMyReports({ page, pageSize: PAGE_SIZE }))
      return
    }
    if (tab === 'bookmarks') {
      void runBookmarks(() => getMyBookmarks({ page, pageSize: PAGE_SIZE }) as Promise<PageResult<BookmarkEntry>>)
      return
    }
    void runPosts(() =>
      tab === 'favorites'
        ? getMyFavorites({ page, pageSize: PAGE_SIZE })
        : getMyPosts({ page, pageSize: PAGE_SIZE }),
    )
  }, [tab, page, runPosts, runReports, runBookmarks])

  const posts = postReq.data?.items ?? []
  const reports = reportReq.data?.items ?? []
  const bookmarks = bookmarkReq.data?.items ?? []
  const total = active.data?.total ?? 0

  return (
    <PageLayout variant="account">
      <div className="mx-auto w-full max-w-4xl px-4 py-8">
        <header className="mb-6">
          <h1 className="font-calligraphy text-3xl text-text-primary">我的内容</h1>
          <p className="mt-2 text-sm text-text-muted">
            你发的帖、你收的帖、你报的帖，都在这三页里。草稿与待审的帖子只有你自己看得到。
          </p>
        </header>

        <div role="tablist" aria-label="我的内容分类" className="mb-5 flex gap-1 border-b border-ink-600/30">
          {TABS.map(({ key, label, icon: Icon }) => {
            const selected = tab === key
            return (
              <button
                key={key}
                role="tab"
                aria-selected={selected}
                onClick={() => setTab(key)}
                className={`-mb-px flex items-center gap-1.5 border-b-2 px-3 py-2 text-sm transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo/60 focus-visible:ring-offset-2 focus-visible:ring-offset-transparent ${
                  selected
                    ? 'border-ochre text-ochre'
                    : 'border-transparent text-text-muted hover:text-text-primary'
                }`}
              >
                <Icon size={15} aria-hidden="true" />
                {label}
              </button>
            )
          })}
        </div>

        {active.loading && <LoadingState text="正在加载" />}

        {!active.loading && active.error && (
          <ErrorState
            message={describeApiError(active.error.code, active.error.message)}
            onRetry={() => {
              if (tab === 'reports') void runReports(() => getMyReports({ page, pageSize: PAGE_SIZE }))
              else if (tab === 'bookmarks')
                void runBookmarks(() => getMyBookmarks({ page, pageSize: PAGE_SIZE }) as Promise<PageResult<BookmarkEntry>>)
              else
                void runPosts(() =>
                  tab === 'favorites'
                    ? getMyFavorites({ page, pageSize: PAGE_SIZE })
                    : getMyPosts({ page, pageSize: PAGE_SIZE }),
                )
            }}
          />
        )}

        {!active.loading && !active.error && (tab === 'posts' || tab === 'favorites') && posts.length === 0 && (
          <EmptyState
            title={tab === 'posts' ? '还没发过帖子' : '还没有收藏'}
            text={
              tab === 'posts'
                ? '发帖后会出现在这里，草稿、待审、已发布的都能看到。'
                : '在帖子详情页点收藏，收进来的帖子会列在这里。'
            }
            action={
              tab === 'posts' ? (
                <Link
                  to={ROUTES.NEW_POST}
                  className="inline-flex items-center gap-1.5 rounded-md border border-ochre/40 px-3 py-1.5 text-sm text-ochre hover:border-ochre focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ochre/60"
                >
                  <PenLine size={14} aria-hidden="true" />
                  去发帖
                </Link>
              ) : (
                <Link
                  to={ROUTES.BOARDS}
                  className="inline-flex items-center gap-1.5 rounded-md border border-ochre/40 px-3 py-1.5 text-sm text-ochre hover:border-ochre focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ochre/60"
                >
                  去社区逛逛
                </Link>
              )
            }
          />
        )}

        {!active.loading && !active.error && tab === 'reports' && reports.length === 0 && (
          <EmptyState
            title="没提交过举报"
            text="举报过的帖子或评论会列在这里，能看到处理进度。"
          />
        )}

        {!active.loading && !active.error && tab === 'bookmarks' && bookmarks.length === 0 && (
          <EmptyState
            title="还没有收藏版本"
            text="在更新日志详情页点「收藏」，收过的版本会列在这里，版本下线了也还找得到。"
            action={
              <Link
                to={ROUTES.CHANGELOG}
                className="inline-flex items-center gap-1.5 rounded-md border border-ochre/40 px-3 py-1.5 text-sm text-ochre hover:border-ochre focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ochre/60"
              >
                去看更新日志
              </Link>
            }
          />
        )}

        {!active.loading && !active.error && (tab === 'posts' || tab === 'favorites') && posts.length > 0 && (
          <ul className="divide-y divide-ink-600/20">
            {posts.map((post) => (
              <li key={post.postId} className="py-4">
                <div className="flex items-start justify-between gap-4">
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-baseline gap-2">
                      {/* 2026-12-09：待审帖作者本人现在也能打开（后端回 pendingReview + 仅作者可见），
                          所以它也做成链接 —— 点进去能看到「审核中 · 仅自己可见」，比干看着状态猜强。 */}
                      {post.status === 'APPROVED' || post.status === 'PENDING_REVIEW' ? (
                        <Link
                          to={ROUTES.POST.replace(':postId', post.postId)}
                          className="truncate text-[15px] font-medium text-text-primary underline-offset-4 hover:text-ochre hover:underline"
                        >
                          {post.title || '（无标题）'}
                        </Link>
                      ) : (
                        <span className="truncate text-[15px] font-medium text-text-primary">
                          {post.title || '（无标题）'}
                        </span>
                      )}
                      <StatusBadge status={post.status} map={POST_STATUS} />
                    </div>

                    {post.summary && (
                      <p className="mt-1 line-clamp-2 text-[13px] leading-relaxed text-text-muted">
                        {post.summary}
                      </p>
                    )}

                    {/* 审核意见只在被退回 / 待修改时出现：这是作者唯一能看到的「为什么」，
                        其他状态下 reviewComment 通常是空的，别白占一行。 */}
                    {(post.status === 'NEEDS_CHANGES' || post.status === 'REJECTED') && post.reviewComment && (
                      <p className="mt-1.5 rounded border-l-2 border-cinnabar/50 bg-cinnabar/5 px-2 py-1 text-[12px] text-text-secondary">
                        审核意见：{post.reviewComment}
                      </p>
                    )}

                    <div className="mt-1.5 flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] text-text-faint">
                      <span>{formatTime(post.createdAt)}</span>
                      {typeof post.commentCount === 'number' && <span>{post.commentCount} 回复</span>}
                      {typeof post.likeCount === 'number' && <span>{post.likeCount} 赞</span>}
                      {typeof post.favoriteCount === 'number' && <span>{post.favoriteCount} 收藏</span>}
                      {typeof post.viewCount === 'number' && <span>{post.viewCount} 浏览</span>}
                      {/* 2026-12-09：已发布的帖子在提交后 24 小时内作者还能改。
                          能不能改由后端算好的 editDeadline 决定 —— 别在前端自己
                          拿 submittedAt 加 24 小时，两边时钟和窗口配置一改就对不上。 */}
                      {isEditable(post) && (
                        <Link
                          to={`${ROUTES.NEW_POST}?edit=${encodeURIComponent(post.postId)}`}
                          className="text-ochre underline-offset-2 hover:underline"
                        >
                          编辑
                        </Link>
                      )}
                      {post.edited && <span className="text-text-faint">已编辑</span>}
                    </div>
                  </div>
                </div>
              </li>
            ))}
          </ul>
        )}

        {!active.loading && !active.error && tab === 'reports' && reports.length > 0 && (
          <ul className="divide-y divide-ink-600/20">
            {reports.map((report) => (
              <li key={report.reportId} className="py-4">
                <div className="flex flex-wrap items-baseline gap-2">
                  <span className="text-[15px] font-medium text-text-primary">
                    {report.targetType === 'COMMENT' ? '评论' : '帖子'}
                    {' · '}
                    {REASON_LABEL[report.reasonType ?? ''] ?? report.reasonType ?? '举报'}
                  </span>
                  <StatusBadge status={report.status} map={REPORT_STATUS} />
                </div>

                {report.description && (
                  <p className="mt-1 line-clamp-2 text-[13px] leading-relaxed text-text-muted">
                    {report.description}
                  </p>
                )}

                {report.resolution && (
                  <p className="mt-1.5 rounded border-l-2 border-indigo/40 bg-indigo/5 px-2 py-1 text-[12px] text-text-secondary">
                    处理结果：{report.resolution}
                  </p>
                )}

                <div className="mt-1.5 flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] text-text-faint">
                  <span>提交于 {formatTime(report.createdAt)}</span>
                  {report.resolvedAt && <span>处理于 {formatTime(report.resolvedAt)}</span>}
                  {/* 帖子类举报能链过去；但帖子可能已被下架删除，链过去是 404，
                      所以不猜可见性，只给对象 ID 让用户自己认。 */}
                  {report.targetType === 'POST' && report.targetId && (
                    <Link
                      to={ROUTES.POST.replace(':postId', report.targetId)}
                      className="text-ochre underline-offset-2 hover:underline"
                    >
                      查看原帖
                    </Link>
                  )}
                </div>
              </li>
            ))}
          </ul>
        )}


        {/* 版本书签（2026-12-13）：条目是 {bookmark, release} 两层，字段都可能缺，
            所以每一项都做空值兜底，缺版本摘要时至少让人看见「这个版本还在收藏里」。 */}
        {!active.loading && !active.error && tab === 'bookmarks' && bookmarks.length > 0 && (
          <ul className="divide-y divide-ink-600/20">
            {bookmarks.map((entry, index) => {
              const release = entry.release
              const bookmark = entry.bookmark
              const releaseId = release?.releaseId ?? bookmark?.releaseId ?? `bookmark-${index}`
              const title = release?.title || release?.versionName || '（版本信息已不可用）'
              const cancelled = bookmark?.status === 'CANCELED'
              return (
                <li key={bookmark?.bookmarkId ?? releaseId} className="py-4">
                  <div className="flex flex-wrap items-baseline gap-2">
                    {release?.versionName && (
                      <span className="text-[13px] font-medium text-ochre">{release.versionName}</span>
                    )}
                    <Link
                      to={ROUTES.CHANGELOG_DETAIL.replace(':id', releaseId)}
                      className="truncate text-[15px] font-medium text-text-primary underline-offset-4 hover:text-ochre hover:underline"
                    >
                      {title}
                    </Link>
                    {cancelled && <span className="chip-ink">已取消收藏</span>}
                  </div>

                  {release?.summary && (
                    <p className="mt-1 line-clamp-2 text-[13px] leading-relaxed text-text-muted">
                      {release.summary}
                    </p>
                  )}

                  <div className="mt-1.5 flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] text-text-faint">
                    {release?.releasedAt && <span>发布于 {formatTime(release.releasedAt)}</span>}
                    {bookmark?.createdAt && <span>收藏于 {formatTime(bookmark.createdAt)}</span>}
                  </div>
                </li>
              )
            })}
          </ul>
        )}
        {!active.loading && !active.error && total > PAGE_SIZE && (
          <Pagination page={page} pageSize={PAGE_SIZE} total={total} onChange={setPage} />
        )}
      </div>
    </PageLayout>
  )
}
