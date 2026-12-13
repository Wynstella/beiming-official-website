/**
 * 社区与活动 API — community / activity / calendar 用户侧接口
 * 供 pages/community/ 引用
 */

import { get, post, patch, del } from '../client'
import * as ep from '../endpoints'
import type { PageResult } from '../../types/api'
import type { PostSummary } from '../../types/domain'
import type { BoardDetailView, BoardView, CommentView, PostDetailView } from '../../types/view-models'

// ── 板块 ──
export interface TopicView {
  tag: string
  postCount: number
}

/**
 * 话题广场（真分页）。后端 2026-12-06 起支持 page / pageSize / keyword / sort，
 * `sort` 白名单 `postCount_desc` / `postCount_asc` / `tag_asc` / `tag_desc`；
 * `total` 是全站去重后的标签总数，不是本页条数。
 */
export const getTopicPage = (params?: Record<string, string | number | undefined>) =>
  get<PageResult<TopicView>>(ep.community.topics(), { params })

/** 只要标签列表（发帖页做候选标签用）：取第一页 100 条，足够覆盖常用标签。 */
export const getTopics = async (params?: Record<string, string | number | undefined>) =>
  (await getTopicPage({ page: 1, pageSize: 100, ...params })).items

/**
 * 板块列表。`keyword` 真生效（名称 / slug 双匹配，忽略大小写）；
 * ⚠ `sort` 只过白名单校验、后端实际排序仍写死 sortOrder，传了不会变序。
 */
export const getBoards = async (params?: Record<string, string | number | undefined>) =>
  (await get<PageResult<BoardView>>(ep.community.boards(), { params })).items
export const getBoard = (boardId: string) => get<BoardDetailView>(ep.community.board(boardId))

// ── 帖子 ──
export const getPosts = (params?: Record<string, string | number | boolean | undefined>) => get<PageResult<PostSummary>>(ep.community.posts(), { params })
export const getPost = (postId: string) => get<PostDetailView>(ep.community.post(postId))
export const getComments = (postId: string, params?: Record<string, string | number | boolean | undefined>) => get<PageResult<CommentView>>(ep.community.comments(postId), { params })
export const searchCommunity = (q: string) => get<unknown>(ep.community.search(), { params: { q } })

// ── 我的帖子 ──
/**
 * 「我的内容」三项 —— 帖子、收藏、举报。
 *
 * 后端这三条响应都是 `linkedMap(...)` 拼出来的 Map，不是 DTO 序列化；
 * 字段随时可能增删（社区侧的类型撒谎过一次），所以除主键外全部可选，
 * 页面取值一律 `typeof` 兜底，不假设字段一定在。
 */

/** 我的帖子 / 我的收藏共用的帖子视图（作者本人视图，含草稿、正文、审核意见）。 */
export interface MyContentPost {
  postId: string
  boardId?: string
  type?: string
  title?: string
  summary?: string | null
  tags?: string[]
  status?: string
  commentCount?: number
  likeCount?: number
  favoriteCount?: number
  viewCount?: number
  reviewComment?: string | null
  createdAt?: string
  updatedAt?: string
  submittedAt?: string | null
  /** 改过没：后端用 updatedAt != submittedAt 推导，不加数据库列。 */
  edited?: boolean
  /** 已发布帖的编辑截止时刻（ISO）；草稿/待审为 null，「已发帖一天内可改」用它判断。 */
  editDeadline?: string | null
}

/** 我提交的举报。用户侧 `reporter` 恒为 null，别读它。 */
export interface MyContentReport {
  reportId: string
  targetType?: string
  targetId?: string
  reasonType?: string
  description?: string | null
  status?: string
  resolution?: string | null
  createdAt?: string
  resolvedAt?: string | null
}

/** 我的帖子：含草稿 / 待审 / 被退回 / 已发；软删除的不返回。 */
export const getMyPosts = (params?: Record<string, string | number | undefined>) =>
  get<PageResult<MyContentPost>>(ep.community.mePosts(), { params })

/** 我的收藏：只含仍公开的帖子（后端已滤掉下架/删除的，避免点进去 404）。按发帖时间倒序。 */
export const getMyFavorites = (params?: Record<string, string | number | undefined>) =>
  get<PageResult<MyContentPost>>(ep.community.meFavorites(), { params })
export const createPost = (body: unknown) => post<unknown>(ep.community.mePosts(), body)
export const updateMyPost = (postId: string, body: unknown) => patch<unknown>(ep.community.mePost(postId), body)
export const submitPost = (postId: string) => post<unknown>(ep.community.meSubmitPost(postId))
export const withdrawPost = (postId: string) => patch<unknown>(ep.community.meWithdrawPost(postId))

// ── 评论 ──
export const createComment = (postId: string, body: unknown) => post<unknown>(ep.community.meComment(postId), body)

// ── 互动 ──
export const likePost = (postId: string) => post<unknown>(ep.community.meLikePost(postId))
export const unlikePost = (postId: string) => del<unknown>(ep.community.meLikePost(postId))
export const favoritePost = (postId: string) => post<unknown>(ep.community.meFavoritePost(postId))
export const unfavoritePost = (postId: string) => del<unknown>(ep.community.meFavoritePost(postId))

// ── 举报 ──
export const reportPost = (postId: string, body: unknown) => post<unknown>(ep.community.meReportPost(postId), body)
export const getMyReports = (params?: Record<string, string | number | undefined>) =>
  get<PageResult<MyContentReport>>(ep.community.meReports(), { params })

// ── 工单 ──
/**
 * 我的工单（2026-12-14 接页面时补齐）。
 * 原来只有 list/create/detail 三个，回复和关闭在后端早有路由
 * （PATCH /me/tickets/{id}、POST /me/tickets/{id}/close），前端一直没封装。
 */
export const getMyTickets = (params?: { page?: number; pageSize?: number; status?: string }) =>
  get<PageResult<unknown>>(ep.community.meTickets(), { params })
export const createTicket = (body: unknown) => post<unknown>(ep.community.meTickets(), body)
export const getMyTicket = (ticketId: string) => get<unknown>(ep.community.meTicket(ticketId))
export const replyMyTicket = (ticketId: string, body: unknown) => patch<unknown>(ep.community.meTicket(ticketId), body)
export const closeMyTicket = (ticketId: string, body: unknown) => post<unknown>(ep.community.meTicketClose(ticketId), body)
/** 语义别名：页面里读起来更顺，避免 createTicket 和 createMyTicket 两套命名打架。 */
export const createMyTicket = createTicket

// ── 活动（用户侧） ──
export const getMyRegistrations = () => get<unknown>(ep.activity.meRegistrations())
export const registerActivity = (activityId: string) => post<unknown>(ep.activity.register(activityId))
/**
 * 取消报名。
 *
 * 后端要求 body 带 `reason`（进审计）和 `idempotencyKey`。原来的封装是
 * 无 body 的 POST，一发就 400/40001 —— 和内容模块那批「无 body PATCH」同一个坑。
 * 调用方不传理由时给一句默认的，至少别让用户因为「没写理由」取消不了。
 */
export const cancelRegistration = (registrationId: string, reason = '用户取消报名') =>
  post<unknown>(ep.activity.cancelRegistration(registrationId), {
    reason,
    idempotencyKey: `cancel-${registrationId}-${Date.now()}`,
  })
export const getMyCheckIn = (activityId: string) => get<unknown>(ep.activity.meCheckIn(activityId))
export const getMyRewards = () => get<unknown>(ep.activity.meRewards())

// ── 日历（用户侧） ──
export const getMyWatchlist = () => get<unknown>(ep.calendar.meWatchlist())
export const watchEvent = (eventId: string) => post<unknown>(ep.calendar.watch(eventId))
export const unwatchEvent = (eventId: string) => post<unknown>(ep.calendar.unwatch(eventId))

// ── 更新日志（用户侧） ──
/**
 * 我的版本书签。2026-12-13：原来不带分页，页面要接「我的内容」第四页就必须支持 page/pageSize，
 * 后端 GET /changelog/me/bookmarks 本来就收 page、pageSize、status，这里补齐参数。
 */
export interface ChangelogBookmarkEntry {
  bookmark?: { bookmarkId?: string; releaseId?: string; status?: string; createdAt?: string }
  release?: {
    releaseId?: string
    versionName?: string
    title?: string
    summary?: string
    type?: string
    releasedAt?: string
  }
}
export const getMyBookmarks = (params?: { page?: number; pageSize?: number }) =>
  get<PageResult<ChangelogBookmarkEntry>>(ep.changelog.meBookmarks(), { params })
export const bookmarkRelease = (releaseId: string) => post<unknown>(ep.changelog.bookmark(releaseId))
export const unbookmarkRelease = (releaseId: string) => post<unknown>(ep.changelog.unbookmark(releaseId))

/** 上传成功后的附件信息。url 是可直接嵌进正文的相对地址。 */
export interface CommunityMediaView {
  mediaId: string
  url: string
  kind: 'IMAGE' | 'VIDEO'
  mimeType: string
  bytes: number
}

/**
 * 上传一张图片或一段视频。
 *
 * <p>FormData 交给 client 那层处理 —— 它会跳过手写 Content-Type，
 * 让浏览器自己带 boundary；手写会让后端收到坏请求体。
 *
 * <p>视频每人每天 200 MB，超了后端回 429/42901，错误文案里带剩余额度。
 */
export const uploadCommunityMedia = (file: File) => {
  const form = new FormData()
  form.append('file', file)
  return post<CommunityMediaView>('/api/v1/community/me/media', form)
}

// ── 投票（2026-12-09） ──
//
// 前端只声明「后端 Map 里确实有」的字段；具体归一化在 communityAdapters.toPoll 里做，
// 跟帖子/评论一样 —— 后端这些响应都是 linkedMap 拼的，手写 interface 会撒谎。

/** 投票列表分页 */
export const getPolls = (params?: Record<string, string | number | undefined>) =>
  get<PageResult<unknown>>(ep.community.polls(), { params })

/** 单个投票。带不带登录都能读，但只有带登录且本人投过时才返回 myOptions。 */
export const getPoll = (pollId: string) => get<unknown>(ep.community.poll(pollId))

/**
 * 发起投票。普通用户走这条（管理员也可以）。
 * 带 `postId` 时必须是自己的、已通过审核的帖子；不带就是独立投票。
 */
export const createPoll = (body: Record<string, unknown>) => post<unknown>(ep.community.mePolls(), body)

/** 投票。`optionIds` 数量必须落在 minChoices ~ maxChoices 之间。 */
export const votePoll = (
  pollId: string,
  optionIds: string[],
  idempotencyKey: string,
  /** 只在投票开了「其他」且本人自己填了东西时才有值。 */
  customText?: string,
) =>
  post<unknown>(ep.community.mePollVotes(pollId), {
    optionIds,
    idempotencyKey,
    ...(customText ? { customText } : {}),
  })
