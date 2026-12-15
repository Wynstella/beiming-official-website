import { describe, expect, it, vi, beforeEach } from 'vitest'
import { render, screen, waitFor, fireEvent, within } from '@testing-library/react'
import { MyGuidesDrawer } from './MyGuidesDrawer'

const listMyGuides = vi.fn()
const submitMyGuide = vi.fn()
const getGuideCategories = vi.fn()

vi.mock('../../api/modules/guideAdmin', () => ({
  listMyGuides: (...args: unknown[]) => listMyGuides(...args),
  submitMyGuide: (...args: unknown[]) => submitMyGuide(...args),
  createMyGuide: vi.fn(),
  patchMyGuide: vi.fn(),
}))

vi.mock('../../api/modules/public', () => ({
  getGuideCategories: () => getGuideCategories(),
}))

const article = (over: Record<string, unknown> = {}) => ({
  guideId: 'g-1',
  slug: 's-1',
  title: '红石入门',
  body: '正文内容够长',
  status: 'DRAFT',
  visibility: 'PUBLIC',
  type: 'PLAY_GUIDE',
  categoryId: 'cat-guide-basics',
  category: { categoryId: 'cat-guide-basics', name: '1-基本信息' },
  currentVersion: 1,
  updatedAt: '2026-12-13T02:00:00Z',
  ...over,
})

beforeEach(() => {
  vi.clearAllMocks()
  getGuideCategories.mockResolvedValue({ items: [] })
  listMyGuides.mockResolvedValue({ items: [] })
  submitMyGuide.mockResolvedValue({ guideId: 'g-1', status: 'PENDING_REVIEW' })
})

function rowOf(title: string) {
  const node = screen.getByText(title).closest('li')
  if (!node) throw new Error('没找到这一行')
  return within(node)
}

describe('MyGuidesDrawer', () => {
  it('没有投稿时给空态，不渲染空白', async () => {
    render(<MyGuidesDrawer onClose={() => {}} onNotice={() => {}} />)
    await waitFor(() => expect(listMyGuides).toHaveBeenCalled())
    expect(await screen.findByText('还没有投过稿。')).toBeTruthy()
  })

  it('列出自己的稿，带状态和章节名', async () => {
    listMyGuides.mockResolvedValue({ items: [article()] })
    render(<MyGuidesDrawer onClose={() => {}} onNotice={() => {}} />)
    expect(await screen.findByText('红石入门')).toBeTruthy()
    // 状态词和按钮文案可能撞词，用行内 within 断言，别裸 getByText
    expect(rowOf('红石入门').getByText('草稿')).toBeTruthy()
    expect(screen.getByText(/1-基本信息/)).toBeTruthy()
  })

  it('草稿能改也能提交', async () => {
    listMyGuides.mockResolvedValue({ items: [article()] })
    render(<MyGuidesDrawer onClose={() => {}} onNotice={() => {}} />)
    await screen.findByText('红石入门')
    expect(rowOf('红石入门').getByText('修改')).toBeTruthy()
    expect(rowOf('红石入门').getByText('提交审核')).toBeTruthy()
  })

  it('待审核不给改，也不给重复提交', async () => {
    listMyGuides.mockResolvedValue({ items: [article({ status: 'PENDING_REVIEW' })] })
    render(<MyGuidesDrawer onClose={() => {}} onNotice={() => {}} />)
    await screen.findByText('红石入门')
    expect(rowOf('红石入门').getByText('待审核')).toBeTruthy()
    expect(rowOf('红石入门').queryByText('修改')).toBeNull()
    expect(rowOf('红石入门').queryByText('提交审核')).toBeNull()
  })

  it('被驳回的稿可以改（后端允许 REJECTED 走 PATCH）', async () => {
    listMyGuides.mockResolvedValue({ items: [article({ status: 'REJECTED' })] })
    render(<MyGuidesDrawer onClose={() => {}} onNotice={() => {}} />)
    await screen.findByText('红石入门')
    expect(rowOf('红石入门').getByText('已驳回')).toBeTruthy()
    expect(rowOf('红石入门').getByText('修改')).toBeTruthy()
  })

  it('点提交审核会调 submitMyGuide 并回提示语', async () => {
    listMyGuides.mockResolvedValue({ items: [article({ status: 'NEEDS_CHANGES' })] })
    const onNotice = vi.fn()
    render(<MyGuidesDrawer onClose={() => {}} onNotice={onNotice} />)
    await screen.findByText('红石入门')
    fireEvent.click(rowOf('红石入门').getByText('提交审核'))
    await waitFor(() => expect(submitMyGuide).toHaveBeenCalledWith('g-1', expect.any(String)))
    await waitFor(() => expect(onNotice).toHaveBeenCalledWith(expect.stringContaining('红石入门')))
  })

  it('点修改会换成编辑抽屉，且正文带进来', async () => {
    listMyGuides.mockResolvedValue({ items: [article()] })
    render(<MyGuidesDrawer onClose={() => {}} onNotice={() => {}} />)
    await screen.findByText('红石入门')
    fireEvent.click(rowOf('红石入门').getByText('修改'))
    // 编辑态：标题变成「修改投稿」，正文 textarea 里是该稿的 body
    expect(await screen.findByText('修改投稿')).toBeTruthy()
    const body = screen.getByDisplayValue('正文内容够长')
    expect((body as HTMLTextAreaElement).tagName).toBe('TEXTAREA')
  })

  it('列表只给 category.categoryId 时，编辑抽屉仍选中原来的章节（不悄悄换成第一个）', async () => {
    // 后端 /me/articles 走 adminView，不返回顶层 categoryId，只给 category:{categoryId}。
    // 只读 article.categoryId 会 undefined → GuideSubmitDrawer 回退到分类列表第一项 →
    // 一保存就把投稿的章节改掉了。
    listMyGuides.mockResolvedValue({
      items: [
        {
          ...article(),
          categoryId: undefined,
          category: { categoryId: 'cat-guide-vanilla', name: '2-原版群组服' },
        },
      ],
    })
    getGuideCategories.mockResolvedValue({
      items: [
        { categoryId: 'cat-guide-basics', name: '1-基本信息', archived: false },
        { categoryId: 'cat-guide-vanilla', name: '2-原版群组服', archived: false },
      ],
    })
    render(<MyGuidesDrawer onClose={() => {}} onNotice={() => {}} />)
    await screen.findByText('红石入门')
    fireEvent.click(rowOf('红石入门').getByText('修改'))
    await screen.findByText('修改投稿')
    await waitFor(() => {
      const selects = screen.getAllByRole('combobox')
      const chapter = selects.find((el) =>
        Array.from((el as HTMLSelectElement).options).some((o) => o.textContent === '2-原版群组服'),
      ) as HTMLSelectElement | undefined
      expect(chapter?.value).toBe('cat-guide-vanilla')
    })
  })

  it('读列表失败要报错，不能伪装成空列表', async () => {
    listMyGuides.mockRejectedValue({ message: '登录已过期' })
    render(<MyGuidesDrawer onClose={() => {}} onNotice={() => {}} />)
    expect(await screen.findByText('登录已过期')).toBeTruthy()
  })
})
