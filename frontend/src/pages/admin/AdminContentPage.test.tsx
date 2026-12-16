/**
 * 内容管理页 —— 列表状态、按状态机出按钮、表单校验。
 *
 * 这页最容易写错的三处：状态徽标把「已通过未发布」写成「已发布」、
 * 给草稿或归档内容渲染点了必 409 的按钮、校验只弹一句「请填写完整」。
 * 三条测试各盯一处。
 */
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { render, screen, waitFor, cleanup, fireEvent, within } from '@testing-library/react'

import type { AdminContentItem, AdminContentList } from '../../api/modules/adminContent'

vi.mock('../../hooks/useCurrentUser', () => ({
  useCurrentUser: () => ({ userId: 'user_admin', username: 'admin', role: 'OWNER', permissions: [] }),
}))

const listAdminContentMock = vi.fn(
  async (_params?: Record<string, string | number | boolean | undefined>): Promise<AdminContentList> => page,
)
const getContentCategoriesMock = vi.fn(async () => ({
  items: [{ categoryId: 'cat_news', name: '新闻', slug: 'news' }],
}))
const createAdminContentMock = vi.fn(async (_body: unknown): Promise<AdminContentItem> =>
  contentItem({ contentId: 'content_new', title: '新内容', slug: 'new-content', status: 'DRAFT' }),
)
const updateAdminContentMock = vi.fn(async (_contentId: string, _body: unknown): Promise<AdminContentItem> =>
  contentItem({ contentId: 'content_draft', title: '草稿条目', slug: 'draft-entry', status: 'DRAFT' }),
)
const transitionMock = vi.fn(async (_contentId: string, _body: unknown): Promise<AdminContentItem> =>
  contentItem({ contentId: 'content_draft', title: '草稿条目', slug: 'draft-entry', status: 'PENDING_REVIEW' }),
)

vi.mock('../../api/modules/adminContent', () => ({
  listAdminContent: (params?: Record<string, string | number | boolean | undefined>) => listAdminContentMock(params),
  getContentCategories: () => getContentCategoriesMock(),
  createAdminContent: (body: unknown) => createAdminContentMock(body),
  updateAdminContent: (contentId: string, body: unknown) => updateAdminContentMock(contentId, body),
  submitContentReview: (contentId: string, body: unknown) => transitionMock(contentId, body),
  approveAdminContent: (contentId: string, body: unknown) => transitionMock(contentId, body),
  rejectAdminContent: (contentId: string, body: unknown) => transitionMock(contentId, body),
  requestContentChanges: (contentId: string, body: unknown) => transitionMock(contentId, body),
  publishAdminContent: (contentId: string, body: unknown) => transitionMock(contentId, body),
  offlineAdminContent: (contentId: string, body: unknown) => transitionMock(contentId, body),
  archiveAdminContent: (contentId: string, body: unknown) => transitionMock(contentId, body),
  deleteAdminContent: (contentId: string, body: unknown) => transitionMock(contentId, body),
}))

import { AdminContentPage } from './AdminContentPage'

function contentItem(over: Partial<AdminContentItem> & Pick<AdminContentItem, 'contentId' | 'title' | 'slug' | 'status'>): AdminContentItem {
  return {
    type: 'ARTICLE',
    visibility: 'PUBLIC',
    summary: null,
    body: '正文',
    coverUrl: null,
    categoryId: null,
    tagIds: [],
    authorUserId: 'user_author',
    authorDisplayNameSnapshot: '撰稿人',
    reviewOpinion: null,
    submittedAt: null,
    reviewedAt: null,
    publishedAt: null,
    createdAt: '2026-12-01T00:00:00Z',
    updatedAt: '2026-12-02T00:00:00Z',
    deletedAt: null,
    ...over,
  }
}

let page: AdminContentList = {
  items: [
    contentItem({ contentId: 'content_draft', title: '草稿条目', slug: 'draft-entry', status: 'DRAFT' }),
    contentItem({ contentId: 'content_pending', title: '待审条目', slug: 'pending-entry', status: 'PENDING_REVIEW' }),
    contentItem({ contentId: 'content_approved', title: '已通过条目', slug: 'approved-entry', status: 'APPROVED' }),
    contentItem({
      contentId: 'content_published',
      title: '已发布条目',
      slug: 'published-entry',
      status: 'APPROVED',
      publishedAt: '2026-12-02T08:00:00Z',
    }),
    contentItem({ contentId: 'content_offline', title: '已下线条目', slug: 'offline-entry', status: 'OFFLINE' }),
    contentItem({ contentId: 'content_archived', title: '归档条目', slug: 'archived-entry', status: 'ARCHIVED' }),
  ],
  page: 1,
  pageSize: 20,
  total: 6,
}

const renderPage = () => render(<AdminContentPage />)

const rowOf = (title: string) => screen.getByText(title).closest('tr') as HTMLElement

describe('内容管理页', () => {
  beforeEach(() => {
    listAdminContentMock.mockClear()
    createAdminContentMock.mockClear()
    transitionMock.mockClear()
  })

  afterEach(() => cleanup())

  it('列表按状态渲染徽标，并区分「已发布」与「已通过未发布」', async () => {
    renderPage()
    await waitFor(() => {
      expect(screen.getByText('草稿条目')).toBeTruthy()
    })

    // 状态页签也用「草稿」「已下线」这些词，徽标要按行取，不能全局 getByText
    expect(within(rowOf('草稿条目')).getByText('草稿')).toBeTruthy()
    expect(within(rowOf('待审条目')).getByText('待审核')).toBeTruthy()
    expect(within(rowOf('已通过条目')).getByText('已通过 · 待发布')).toBeTruthy()
    expect(within(rowOf('已发布条目')).getByText('已发布')).toBeTruthy()
    expect(within(rowOf('已下线条目')).getByText('已下线')).toBeTruthy()
    expect(within(rowOf('归档条目')).getByText('已归档')).toBeTruthy()

    // 分类名来自分类接口，不是把 categoryId 直接显示出来
    expect(screen.getByText('新闻', { selector: 'option' })).toBeTruthy()
    expect(screen.getByText('共 6 条')).toBeTruthy()
  })

  it('按当前状态只渲染后端允许的动作', async () => {
    renderPage()
    await waitFor(() => {
      expect(screen.getByText('草稿条目')).toBeTruthy()
    })

    // 草稿：可编辑、可提交审核，后台（ADMIN/OWNER）也能一步发布，不能下线
    expect(within(rowOf('草稿条目')).getByRole('button', { name: '编辑' })).toBeTruthy()
    expect(within(rowOf('草稿条目')).getByRole('button', { name: '提交审核' })).toBeTruthy()
    expect(within(rowOf('草稿条目')).getByRole('button', { name: '发布' })).toBeTruthy()
    expect(within(rowOf('草稿条目')).queryByRole('button', { name: '下线' })).toBeNull()

    // 已通过未发布：只出「发布」
    expect(within(rowOf('已通过条目')).getByRole('button', { name: '发布' })).toBeTruthy()
    expect(within(rowOf('已通过条目')).queryByRole('button', { name: '提交审核' })).toBeNull()

    // 已发布：只出「下线」；待审行不给任何快捷流转（审核要填意见，只在抽屉里做）
    expect(within(rowOf('已发布条目')).getByRole('button', { name: '下线' })).toBeTruthy()
    expect(within(rowOf('已发布条目')).queryByRole('button', { name: '发布' })).toBeNull()
    expect(within(rowOf('待审条目')).queryByRole('button', { name: '提交审核' })).toBeNull()

    // 已归档：后端拒绝 PATCH，连编辑入口都不出
    expect(within(rowOf('归档条目')).queryByRole('button', { name: '编辑' })).toBeNull()
    expect(within(rowOf('归档条目')).queryByRole('button', { name: '提交审核' })).toBeNull()
  })

  it('保存前逐字段校验，缺项时不发请求', async () => {
    renderPage()
    await waitFor(() => {
      expect(screen.getByText('草稿条目')).toBeTruthy()
    })

    fireEvent.click(screen.getByRole('button', { name: '新建内容' }))
    fireEvent.click(screen.getByRole('button', { name: '保存' }))

    await waitFor(() => {
      expect(screen.getByText('请填写标题')).toBeTruthy()
    })
    expect(screen.getByText('请填写 slug')).toBeTruthy()
    expect(screen.getByText('请填写正文')).toBeTruthy()
    expect(createAdminContentMock).not.toHaveBeenCalled()

    // slug 格式错误单独报，不并成一句「请填写完整」
    fireEvent.change(screen.getByLabelText('标题'), { target: { value: '第一篇公告' } })
    fireEvent.change(screen.getByLabelText('slug'), { target: { value: 'Bad Slug' } })
    fireEvent.change(screen.getByLabelText('正文'), { target: { value: '# 标题\n正文内容' } })
    fireEvent.click(screen.getByRole('button', { name: '保存' }))

    await waitFor(() => {
      expect(screen.getByText('slug 只能包含小写字母、数字、连字符和斜线')).toBeTruthy()
    })
    expect(createAdminContentMock).not.toHaveBeenCalled()
  })

  it('空列表区分「还没有内容」与「筛选后没有内容」', async () => {
    const previous = page
    page = { items: [], page: 1, pageSize: 20, total: 0 }
    try {
      renderPage()
      await waitFor(() => {
        expect(screen.getByText('还没有内容')).toBeTruthy()
      })

      fireEvent.click(screen.getByRole('button', { name: '草稿' }))
      await waitFor(() => {
        expect(screen.getByText('筛选后没有内容')).toBeTruthy()
      })
      expect(listAdminContentMock).toHaveBeenCalledWith(expect.objectContaining({ status: 'DRAFT', page: 1 }))
    } finally {
      page = previous
    }
  })
})
