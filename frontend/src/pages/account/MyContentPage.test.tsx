/**
 * 我的内容页：三个标签各自取数、草稿不链详情、审核意见只在退回态出现、空态分tab。
 * 数据层整模块 mock，只验页面行为，不打真接口。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, fireEvent } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { ApiError } from '../../types/api'
import type { MyContentPost, MyContentReport } from '../../api/modules/community'

const draftPost: MyContentPost = {
  postId: 'post-1',
  boardId: 'board-1001',
  type: 'DISCUSSION',
  title: '我的草稿帖',
  summary: '草稿摘要',
  tags: ['probe'],
  status: 'DRAFT',
  commentCount: 0,
  likeCount: 0,
  favoriteCount: 0,
  viewCount: 0,
  createdAt: '2026-12-08T04:12:00Z',
}

const returnedPost: MyContentPost = {
  postId: 'post-2',
  boardId: 'board-1001',
  type: 'DISCUSSION',
  title: '被退回的帖子',
  status: 'NEEDS_CHANGES',
  reviewComment: '正文太短，请补充服务器规则说明。',
  createdAt: '2026-12-07T09:00:00Z',
}

const approvedPost: MyContentPost = {
  postId: 'post-1002',
  boardId: 'board-1001',
  type: 'DISCUSSION',
  title: '社区开张：这里怎么用',
  status: 'APPROVED',
  createdAt: '2026-12-03T09:52:20Z',
}

const myReport: MyContentReport = {
  reportId: 'report-1',
  targetType: 'POST',
  targetId: 'post-1002',
  reasonType: 'INAPPROPRIATE',
  description: '验收用举报',
  status: 'OPEN',
  createdAt: '2026-12-08T04:12:00Z',
}

const bookmarkEntry = {
  bookmark: { bookmarkId: 'bm-1', releaseId: 'rel-1', status: 'ACTIVE', createdAt: '2026-12-13T10:00:00Z' },
  release: {
    releaseId: 'rel-1', versionName: 'v1.4.0', title: '线路探测上线',
    summary: '服务器状态改成真实探测。', releasedAt: '2026-12-10T00:00:00Z',
  },
}
const bookmarksPage = { items: [bookmarkEntry], page: 1, pageSize: 10, total: 1 }

const postsPage = { items: [draftPost, returnedPost], page: 1, pageSize: 10, total: 2 }
const favoritesPage = { items: [approvedPost], page: 1, pageSize: 10, total: 1 }
const reportsPage = { items: [myReport], page: 1, pageSize: 10, total: 1 }
const emptyPage = { items: [], page: 1, pageSize: 10, total: 0 }

const getMyPosts = vi.fn(async (_params?: unknown) => postsPage)
const getMyFavorites = vi.fn(async (_params?: unknown) => favoritesPage)
const getMyReports = vi.fn(async (_params?: unknown) => reportsPage)
type BookmarkPage = { items: unknown[]; page: number; pageSize: number; total: number }
const getMyBookmarks = vi.fn(async (_params?: unknown): Promise<BookmarkPage> => bookmarksPage)

vi.mock('../../api/modules/community', () => ({
  getMyPosts: (params?: unknown) => getMyPosts(params),
  getMyFavorites: (params?: unknown) => getMyFavorites(params),
  getMyReports: (params?: unknown) => getMyReports(params),
  getMyBookmarks: (params?: unknown) => getMyBookmarks(params),
}))

import { MyContentPage } from './MyContentPage'

function renderPage() {
  return render(
    <MemoryRouter>
      <MyContentPage />
    </MemoryRouter>,
  )
}

describe('MyContentPage', () => {
  beforeEach(() => {
    cleanup()
    getMyPosts.mockClear()
    getMyFavorites.mockClear()
    getMyReports.mockClear()
    getMyPosts.mockImplementation(async () => postsPage)
    getMyFavorites.mockImplementation(async () => favoritesPage)
    getMyReports.mockImplementation(async () => reportsPage)
    getMyBookmarks.mockImplementation(async () => bookmarksPage)
  })

  it('默认在「我的帖子」：草稿与待修改都在列表里，状态徽标与审核意见可见', async () => {
    renderPage()

    expect(await screen.findByText('我的草稿帖')).toBeTruthy()
    expect(screen.getByText('草稿')).toBeTruthy()
    expect(screen.getByText('被退回的帖子')).toBeTruthy()
    expect(screen.getByText('待修改')).toBeTruthy()
    expect(screen.getByText(/正文太短，请补充服务器规则说明/)).toBeTruthy()
    expect(getMyPosts).toHaveBeenCalledTimes(1)
  })

  it('草稿不链到详情页（公开详情只认 APPROVED），已发布的才做成链接', async () => {
    renderPage()
    // 先等数据落地，再查链接 —— 同步查会撞上一个还没渲染完的空列表
    expect(await screen.findByText('我的草稿帖')).toBeTruthy()
    // 草稿与待修改：只渲染 span，不该有指向 /community/posts/post-1 的链接
    const draftLink = screen.queryByRole('link', { name: '我的草稿帖' })
    expect(draftLink).toBeNull()
  })

  it('切到「我的收藏」走收藏接口', async () => {
    renderPage()
    await screen.findByText('我的草稿帖')

    fireEvent.click(screen.getByRole('tab', { name: /我的收藏/ }))

    expect(await screen.findByText('社区开张：这里怎么用')).toBeTruthy()
    expect(screen.getByText('已发布')).toBeTruthy()
    expect(getMyFavorites).toHaveBeenCalledTimes(1)
    // 收藏 tab 不该再去拉我的帖子
    expect(getMyPosts).toHaveBeenCalledTimes(1)
  })

  it('「我的举报」显示原因与处理状态', async () => {
    renderPage()
    await screen.findByText('我的草稿帖')

    fireEvent.click(screen.getByRole('tab', { name: /我的举报/ }))

    expect(await screen.findByText(/帖子 · 不当内容/)).toBeTruthy()
    expect(screen.getByText('待处理')).toBeTruthy()
    expect(getMyReports).toHaveBeenCalledTimes(1)
  })

  it('空列表给空态，不是空白色块', async () => {
    getMyPosts.mockImplementation(async () => emptyPage)
    renderPage()

    expect(await screen.findByText('还没发过帖子')).toBeTruthy()
  })

  it('接口失败给错误态，不伪装成空列表', async () => {
    getMyPosts.mockImplementation(async () => {
      throw new ApiError(46210, 'upstream unavailable')
    })
    renderPage()

    // 错误态出现后，空态文案必须不出现 —— 两者混淆过一次。
    // 46210 没有中文映射（后端原文直出 + 错误码），所以按「重试」按钮判定，不赌文案。
    expect(await screen.findByRole('button', { name: '重试' })).toBeTruthy()
    expect(screen.queryByText('还没发过帖子')).toBeNull()
  })

  it('「版本书签」列出收藏的版本，带版本号与收藏时间', async () => {
    renderPage()
    await screen.findByText('我的草稿帖')

    fireEvent.click(screen.getByRole('tab', { name: /版本书签/ }))

    expect(await screen.findByText('线路探测上线')).toBeTruthy()
    expect(screen.getByText('v1.4.0')).toBeTruthy()
    expect(screen.getByText(/收藏于/)).toBeTruthy()
    expect(getMyBookmarks).toHaveBeenCalledTimes(1)
  })

  it('书签为空时给空态，不跟「我的收藏」搞混', async () => {
    getMyBookmarks.mockImplementation(async () => emptyPage)
    renderPage()
    await screen.findByText('我的草稿帖')

    fireEvent.click(screen.getByRole('tab', { name: /版本书签/ }))

    expect(await screen.findByText('还没有收藏版本')).toBeTruthy()
    // 社区帖子的空态文案不该在这里出现
    expect(screen.queryByText('还没有收藏')).toBeNull()
  })

  it('书签条目缺版本摘要时不崩，降级成「不可用」', async () => {
    getMyBookmarks.mockImplementation(async () => ({
      items: [{ bookmark: { bookmarkId: 'bm-2', releaseId: 'rel-gone', status: 'ACTIVE' } }],
      page: 1, pageSize: 10, total: 1,
    }))
    renderPage()
    await screen.findByText('我的草稿帖')

    fireEvent.click(screen.getByRole('tab', { name: /版本书签/ }))

    expect(await screen.findByText('（版本信息已不可用）')).toBeTruthy()
  })
})
