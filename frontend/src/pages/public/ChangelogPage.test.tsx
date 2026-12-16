/**
 * 更新日志列表页 —— 类型筛选只在接口有数据时出现，空数据必须落在具体空态上。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

const items = [
  {
    releaseId: 'r-1',
    slug: 'v1-2-0',
    versionName: 'v1.2.0',
    title: '十二月版本更新',
    summary: '新增活动报名与日历同步。',
    type: 'SERVER_VERSION',
    releasedAt: '2026-12-01T09:00:00+08:00',
    groups: [{ groupId: 'g-1', type: 'ADDED', title: '新增' }],
  },
]

const getChangelogReleases = vi.fn(async (_params?: Record<string, unknown>) => ({
  items,
  page: 1,
  pageSize: 12,
  total: items.length,
}))

vi.mock('../../api/modules/public', () => ({
  getChangelogReleases: (params?: Record<string, unknown>) => getChangelogReleases(params),
}))

/* 新建入口只给 staff（HELPER+）：后端 POST /changelog/admin/releases 是 requireStaff，
   普通登录用户点了 403。mockUser 带 role，hasRole 按 role 判。 */
let mockUser: { userId: string; role: string } | null = null
const ROLE_RANK: Record<string, number> = { OWNER: 3, ADMIN: 2, HELPER: 1, USER: 0 }
vi.mock('../../hooks/usePermissions', () => ({
  usePermissions: () => ({
    user: mockUser,
    canAccessAdmin: (ROLE_RANK[mockUser?.role ?? 'USER'] ?? 0) >= 1,
    hasRole: (required: string) => (ROLE_RANK[mockUser?.role ?? 'USER'] ?? 0) >= (ROLE_RANK[required] ?? 99),
    hasCapability: () => false,
  }),
}))
vi.mock('../../hooks/usePageMenu', () => ({ usePageMenu: () => {} }))

const createAdminRelease = vi.fn()
vi.mock('../../api/modules/changelogAdmin', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../api/modules/changelogAdmin')>()
  return { ...actual, createAdminRelease: (...args: unknown[]) => createAdminRelease(...args) }
})

import { ChangelogPage } from './ChangelogPage'

function renderPage() {
  return render(
    <MemoryRouter>
      <ChangelogPage />
    </MemoryRouter>,
  )
}

describe('更新日志页', () => {
  beforeEach(() => {
    getChangelogReleases.mockResolvedValue({ items, page: 1, pageSize: 12, total: items.length })
  })

  it('加载完成后渲染版本号、标题与类型筛选', async () => {
    renderPage()
    expect(screen.getByRole('heading', { level: 1 }).textContent).toContain('更新日志')
    expect(await screen.findByText('十二月版本更新')).toBeTruthy()
    expect(screen.getByText('v1.2.0')).toBeTruthy()
    expect(screen.getByRole('group', { name: '按发布类型筛选' })).toBeTruthy()
  })

  it('没有更新记录时渲染「暂无更新记录」空态', async () => {
    getChangelogReleases.mockResolvedValue({ items: [], page: 1, pageSize: 12, total: 0 })
    renderPage()
    expect(await screen.findByText('暂无更新记录')).toBeTruthy()
  })

  it('真的把 page/pageSize 传给接口，并用响应 total 渲染页码', async () => {
    getChangelogReleases.mockImplementation(async (params?: Record<string, unknown>) => ({
      items,
      page: Number(params?.page ?? 1),
      pageSize: Number(params?.pageSize ?? 12),
      total: 30,
    }))
    renderPage()

    expect(await screen.findByText('十二月版本更新')).toBeTruthy()
    expect(getChangelogReleases).toHaveBeenCalledWith(expect.objectContaining({ page: 1, pageSize: 12 }))
    expect(screen.getByText('共 30 条更新')).toBeTruthy()
    // total=30 / pageSize=12 → 3 页
    expect(screen.getByText('1 / 3')).toBeTruthy()

    fireEvent.click(screen.getByRole('button', { name: '下一页' }))
    await waitFor(() => expect(screen.getByText('2 / 3')).toBeTruthy())
    expect(getChangelogReleases).toHaveBeenLastCalledWith(expect.objectContaining({ page: 2, pageSize: 12 }))
  })

  it('未登录时不给新建入口 —— 没账号的人点进去只能看到 403', async () => {
    mockUser = null
    renderPage()
    expect(await screen.findByText('十二月版本更新')).toBeTruthy()
    expect(screen.queryByText('新建更新日志')).toBeNull()
  })

  it('普通登录用户也不给新建入口 —— 后端 requireStaff，点了只会 403', async () => {
    mockUser = { userId: 'usr_reader', role: 'USER' }
    renderPage()
    expect(await screen.findByText('十二月版本更新')).toBeTruthy()
    expect(screen.queryByText('新建更新日志')).toBeNull()
  })

  it('HELPER 登录后有新建入口', async () => {
    mockUser = { userId: 'usr_helper', role: 'HELPER' }
    renderPage()
    expect(await screen.findByText('新建更新日志')).toBeTruthy()
  })

  it('HELPER 点新建打开抽屉，提交成功刷新列表并提示已通过状态', async () => {
    mockUser = { userId: 'usr_helper', role: 'HELPER' }
    createAdminRelease.mockResolvedValue({ releaseId: 'r-new', status: 'APPROVED' })
    renderPage()

    const entry = await screen.findByText('新建更新日志')
    fireEvent.click(entry)

    // 抽屉里的必填项与后端字段对齐
    fireEvent.change(screen.getByPlaceholderText('v1-8-0'), { target: { value: 'v1-9-0' } })
    fireEvent.change(screen.getByPlaceholderText('v1.8.0'), { target: { value: 'v1.9.0' } })
    fireEvent.change(screen.getByLabelText('版本标题'), { target: { value: '冬季更新' } })
    fireEvent.change(screen.getByLabelText('条目 1'), { target: { value: '新增雪原地图' } })
    fireEvent.change(screen.getByPlaceholderText('为什么建这个版本，会进审计'), {
      target: { value: '冬季内容上线' },
    })
    fireEvent.click(screen.getByText('创建版本'))

    await waitFor(() => expect(createAdminRelease).toHaveBeenCalledTimes(1))
    const payload = createAdminRelease.mock.calls[0][0] as Record<string, unknown>
    expect(payload.slug).toBe('v1-9-0')
    expect(payload.title).toBe('冬季更新')

    // 关抽屉 + 说清「已创建、已通过，发布才公开」，别让人以为已经上线了
    await waitFor(() => expect(screen.queryByLabelText('版本标题')).toBeNull())
    expect(screen.getByText(/已创建 v1\.9\.0/)).toBeTruthy()
  })

  it('页码超出范围（总数不为 0 但当前页为空）不说「暂无记录」', async () => {
    getChangelogReleases.mockImplementation(async (params?: Record<string, unknown>) => {
      const page = Number(params?.page ?? 1)
      return { items: page > 1 ? [] : items, page, pageSize: 12, total: 30 }
    })
    renderPage()

    expect(await screen.findByText('十二月版本更新')).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: '下一页' }))

    expect(await screen.findByText('这一页没有更新')).toBeTruthy()
    expect(screen.queryByText('暂无更新记录')).toBeNull()

    fireEvent.click(screen.getByRole('button', { name: '回到第一页' }))
    expect(await screen.findByText('十二月版本更新')).toBeTruthy()
  })

  it('按类型筛选后无结果时区分「筛选无结果」，并能一键回到全部', async () => {
    getChangelogReleases.mockImplementation(async (params?: Record<string, unknown>) => {
      const type = params?.type as string | undefined
      return type
        ? { items: [], page: 1, pageSize: 12, total: 0 }
        : { items, page: 1, pageSize: 12, total: items.length }
    })
    renderPage()

    expect(await screen.findByText('十二月版本更新')).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: '服务端版本' }))

    expect(await screen.findByText('该类型暂无更新')).toBeTruthy()
    expect(getChangelogReleases).toHaveBeenLastCalledWith(expect.objectContaining({ type: 'SERVER_VERSION', page: 1 }))

    fireEvent.click(screen.getByRole('button', { name: '查看全部更新' }))
    expect(await screen.findByText('十二月版本更新')).toBeTruthy()
    expect(getChangelogReleases).toHaveBeenLastCalledWith(expect.objectContaining({ type: undefined }))
  })
})
