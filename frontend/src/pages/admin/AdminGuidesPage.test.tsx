/**
 * 指南管理页 —— 锁住本轮新增的两块写入口：
 * 1. 新建草稿（POST /guides/admin/articles），必填项在本地先拦；
 * 2. 状态流转按钮按状态给、按角色收（审核三件套 HELPER 可做，发布/下线/归档只 ADMIN）。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

const h = vi.hoisted(() => ({
  listAdminGuides: vi.fn(),
  getAdminGuide: vi.fn(),
  patchAdminGuide: vi.fn(),
  listGuideVersions: vi.fn(),
  restoreGuideVersion: vi.fn(),
  createAdminGuide: vi.fn(),
  transitionAdminGuide: vi.fn(),
  getGuideCategories: vi.fn(),
  role: { value: 'ADMIN' as string },
}))

vi.mock('../../api/modules/guideAdmin', () => ({
  listAdminGuides: h.listAdminGuides,
  getAdminGuide: h.getAdminGuide,
  patchAdminGuide: h.patchAdminGuide,
  listGuideVersions: h.listGuideVersions,
  restoreGuideVersion: h.restoreGuideVersion,
  createAdminGuide: h.createAdminGuide,
  transitionAdminGuide: h.transitionAdminGuide,
}))
vi.mock('../../api/modules/public', () => ({ getGuideCategories: h.getGuideCategories }))
vi.mock('../../hooks/usePermissions', () => ({
  usePermissions: () => {
    const rank: Record<string, number> = { USER: 0, HELPER: 1, ADMIN: 2, OWNER: 3 }
    return {
      user: { role: h.role.value },
      hasRole: (required: string) => rank[h.role.value] >= (rank[required] ?? 99),
      hasCapability: () => false,
      canAccessAdmin: rank[h.role.value] >= 1,
      canAccessOps: false,
    }
  },
}))

import { AdminGuidesPage } from './AdminGuidesPage'

const draftArticle = {
  guideId: 'guide-basic-1-1',
  slug: 'guide-basic-1-1',
  title: '1.1 客户端安装',
  body: '# 安装',
  status: 'DRAFT',
  visibility: 'PUBLIC',
  type: 'CLIENT_SETUP',
  categoryId: 'cat-basic',
  category: { categoryId: 'cat-basic', name: '1-基本信息' },
  currentVersion: 1,
}

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/admin/guides']}>
      <AdminGuidesPage />
    </MemoryRouter>,
  )
}

beforeEach(() => {
  Object.values(h).forEach((item) => {
    if (typeof item === 'object' && item !== null && 'mockReset' in item) {
      ;(item as { mockReset: () => void }).mockReset()
    }
  })
  h.role.value = 'ADMIN'
  h.listAdminGuides.mockResolvedValue({ items: [draftArticle], page: 1, pageSize: 100, total: 1 })
  h.getAdminGuide.mockResolvedValue(draftArticle)
  h.listGuideVersions.mockResolvedValue({ items: [] })
  h.getGuideCategories.mockResolvedValue({ items: [{ categoryId: 'cat-basic', name: '1-基本信息' }] })
  h.createAdminGuide.mockResolvedValue({ ...draftArticle, guideId: 'guide-new', title: '新指南' })
  h.transitionAdminGuide.mockResolvedValue({ ...draftArticle, status: 'PENDING_REVIEW' })
})

describe('指南管理 · 写入口', () => {
  it('管理员能看到「新建指南」，必填没填时本地拦下、不打接口', async () => {
    renderPage()
    await screen.findByText('1.1 客户端安装')

    fireEvent.click(screen.getByRole('button', { name: '新建指南' }))
    fireEvent.click(screen.getByRole('button', { name: '创建指南' }))

    expect(await screen.findByText('slug、标题、分类、正文都是必填项。')).toBeTruthy()
    expect(h.createAdminGuide).not.toHaveBeenCalled()
  })

  it('填完必填项后按后端字段提交新建', async () => {
    renderPage()
    await screen.findByText('1.1 客户端安装')
    // 分类下拉要先加载到选项
    await waitFor(() => expect(h.getGuideCategories).toHaveBeenCalled())

    fireEvent.click(screen.getByRole('button', { name: '新建指南' }))
    fireEvent.change(screen.getByPlaceholderText('guide-client-setup-windows'), {
      target: { value: 'guide-client-setup-mac' },
    })
    fireEvent.change(screen.getByPlaceholderText('例如：补充 Windows 客户端安装步骤'), {
      target: { value: '补充 Mac 安装步骤' },
    })

    const inputs = screen.getAllByRole('textbox')
    // 标题、摘要、正文三个输入按渲染顺序排在 slug 之后
    fireEvent.change(inputs[2], { target: { value: 'Mac 客户端安装' } })
    fireEvent.change(inputs[4], { target: { value: '## 步骤\n\n1. 装 Java' } })

    const categorySelect = screen.getAllByRole('combobox')[1]
    await waitFor(() => expect(categorySelect.querySelectorAll('option').length).toBeGreaterThan(1))
    fireEvent.change(categorySelect, { target: { value: 'cat-basic' } })

    fireEvent.click(screen.getByRole('button', { name: '创建指南' }))

    await waitFor(() => expect(h.createAdminGuide).toHaveBeenCalledTimes(1))
    expect(h.createAdminGuide).toHaveBeenCalledWith(
      expect.objectContaining({
        slug: 'guide-client-setup-mac',
        title: 'Mac 客户端安装',
        categoryId: 'cat-basic',
        reason: '补充 Mac 安装步骤',
        type: 'PLAY_GUIDE',
      }),
    )
  })

  it('草稿只给「提交审核」和「归档」，不给发布', async () => {
    renderPage()
    await screen.findByText('1.1 客户端安装')
    fireEvent.click(screen.getByRole('button', { name: /1\.1 客户端安装/ }))

    expect(await screen.findByRole('button', { name: '提交审核' })).toBeTruthy()
    expect(screen.getByRole('button', { name: '归档' })).toBeTruthy()
    expect(screen.queryByRole('button', { name: '发布' })).toBeNull()
  })

  it('待审核的文章给审核三件套，「要求修改」必须带说明', async () => {
    h.listAdminGuides.mockResolvedValue({
      items: [{ ...draftArticle, status: 'PENDING_REVIEW' }],
      page: 1,
      pageSize: 100,
      total: 1,
    })
    h.getAdminGuide.mockResolvedValue({ ...draftArticle, status: 'PENDING_REVIEW' })
    const prompt = vi.spyOn(window, 'prompt')

    renderPage()
    await screen.findByText('1.1 客户端安装')
    fireEvent.click(screen.getByRole('button', { name: /1\.1 客户端安装/ }))

    expect(await screen.findByRole('button', { name: '审核通过' })).toBeTruthy()
    expect(screen.getByRole('button', { name: '驳回' })).toBeTruthy()

    // 第一次填原因，第二次留空 → 应被拦
    prompt.mockReturnValueOnce('检查过内容')
    prompt.mockReturnValueOnce('   ')
    fireEvent.click(screen.getByRole('button', { name: '要求修改' }))

    expect(await screen.findByText('「要求修改」必须写一段给作者看的说明。')).toBeTruthy()
    expect(h.transitionAdminGuide).not.toHaveBeenCalled()
    prompt.mockRestore()
  })

  it('审核通过后调 transition，原因随请求一起发', async () => {
    h.listAdminGuides.mockResolvedValue({
      items: [{ ...draftArticle, status: 'PENDING_REVIEW' }],
      page: 1,
      pageSize: 100,
      total: 1,
    })
    h.getAdminGuide.mockResolvedValue({ ...draftArticle, status: 'PENDING_REVIEW' })
    const prompt = vi.spyOn(window, 'prompt').mockReturnValue('内容没问题')

    renderPage()
    await screen.findByText('1.1 客户端安装')
    fireEvent.click(screen.getByRole('button', { name: /1\.1 客户端安装/ }))
    fireEvent.click(await screen.findByRole('button', { name: '审核通过' }))

    await waitFor(() => expect(h.transitionAdminGuide).toHaveBeenCalledTimes(1))
    expect(h.transitionAdminGuide).toHaveBeenCalledWith('guide-basic-1-1', 'approve', {
      reason: '内容没问题',
      publicComment: undefined,
    })
    prompt.mockRestore()
  })

  it('HELPER 能审核，但看不到发布/下线/归档，也看不到新建', async () => {
    h.role.value = 'HELPER'
    h.listAdminGuides.mockResolvedValue({
      items: [{ ...draftArticle, status: 'PENDING_REVIEW' }],
      page: 1,
      pageSize: 100,
      total: 1,
    })
    h.getAdminGuide.mockResolvedValue({ ...draftArticle, status: 'PENDING_REVIEW' })

    renderPage()
    await screen.findByText('1.1 客户端安装')
    expect(screen.queryByRole('button', { name: '新建指南' })).toBeNull()

    fireEvent.click(screen.getByRole('button', { name: /1\.1 客户端安装/ }))
    expect(await screen.findByRole('button', { name: '审核通过' })).toBeTruthy()
    expect(screen.queryByRole('button', { name: '发布' })).toBeNull()
  })

  it('列表接口失败时报错，不是显示成空列表', async () => {
    h.listAdminGuides.mockRejectedValueOnce(new Error('boom'))

    renderPage()

    expect(await screen.findByText('请求失败，请稍后重试。')).toBeTruthy()
    expect(screen.queryByText('没有匹配的指南')).toBeNull()
  })

  it('已归档 / 已删除的文章打开后表单只读，不再让人点了保存才吃 409/43910', async () => {
    // 后端 patchArticle 对 ARCHIVED / DELETED 直接回 409/43910；
    // 后台列表会把它们列出来，所以表单必须锁住并说明原因。
    h.listAdminGuides.mockResolvedValue({
      items: [{ ...draftArticle, status: 'ARCHIVED' }],
      page: 1,
      pageSize: 100,
      total: 1,
    })
    h.getAdminGuide.mockResolvedValue({ ...draftArticle, status: 'ARCHIVED' })

    renderPage()
    await screen.findByText('1.1 客户端安装')
    fireEvent.click(screen.getByRole('button', { name: /1\.1 客户端安装/ }))

    expect(await screen.findByText(/后端不接受修改/)).toBeTruthy()
    expect(screen.queryByRole('button', { name: '保存修改' })).toBeNull()
    const bodyArea = document.querySelector('textarea')
    expect(bodyArea?.disabled).toBe(true)
  })

  it('正文编辑区并排显示实时预览，改正文预览跟着变', async () => {
    renderPage()
    await screen.findByText('1.1 客户端安装')
    fireEvent.click(screen.getByRole('button', { name: /1\.1 客户端安装/ }))

    expect(await screen.findByText('实时预览')).toBeTruthy()
    // Prose 把 1~2 级标题统一渲染成 h2，并剥掉 # 号
    await waitFor(() => {
      expect(screen.getByRole('heading', { level: 2, name: '安装' })).toBeTruthy()
    })

    const bodyArea = screen.getByDisplayValue('# 安装')
    fireEvent.change(bodyArea, { target: { value: '## 新标题\n\n新正文' } })

    await waitFor(() => {
      expect(screen.getByRole('heading', { level: 2, name: '新标题' })).toBeTruthy()
    })
    expect(screen.getByText('新正文')).toBeTruthy()
  })
})
