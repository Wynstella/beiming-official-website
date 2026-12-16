/**
 * 更新日志详情页 —— 验证版本元信息与变更分组都能读出来，空记录落到具体空态。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { ApiError } from '../../types/api'

const release = {
  releaseId: 'r-1',
  versionName: 'v1.2.0',
  title: '十二月版本更新',
  type: 'SERVER_VERSION',
  impactLevel: 'MEDIUM',
  releasedAt: '2026-12-01T09:00:00+08:00',
  body: '## 升级说明\n\n本次更新需要重启服务端。',
  groups: [
    {
      type: 'ADDED',
      items: [{ title: '活动报名', description: '支持在活动页直接报名。', severity: 'MINOR', component: 'activity' }],
    },
  ],
}

const getChangelogRelease = vi.fn(async (_id: string): Promise<unknown> => release)
const getChangelogReleases = vi.fn(async (_params?: Record<string, unknown>) => ({
  items: [{ releaseId: 'r-1', versionName: 'v1.2.0', title: '十二月版本更新' }],
  page: 1,
  pageSize: 100,
  total: 1,
}))

vi.mock('../../api/modules/public', () => ({
  getChangelogRelease: (id: string) => getChangelogRelease(id),
  getChangelogReleases: (params?: Record<string, unknown>) => getChangelogReleases(params),
}))

/* 收藏相关（2026-12-13）：详情页会反查书签判断「已收藏」，并调收藏/取消接口 */
const getMyBookmarks = vi.fn(async (_params?: unknown): Promise<{ items: unknown[]; page: number; pageSize: number; total: number }> => ({
  items: [], page: 1, pageSize: 200, total: 0,
}))
const bookmarkRelease = vi.fn(async (_id: string): Promise<unknown> => ({}))
const unbookmarkRelease = vi.fn(async (_id: string): Promise<unknown> => ({}))
vi.mock('../../api/modules/community', () => ({
  getMyBookmarks: (params?: unknown) => getMyBookmarks(params),
  bookmarkRelease: (id: string) => bookmarkRelease(id),
  unbookmarkRelease: (id: string) => unbookmarkRelease(id),
}))

/* 管理侧栏只在 staff 登录后出现；mockUser 用来单独模拟「普通登录用户」。
   mockRole 决定 staff 的具体身份：ADMIN 能发布/下线/归档，HELPER 只能推审核链。 */
let mockStaff = false
let mockRole = 'ADMIN'
let mockUser: { userId: string; role: string } | null = null
const ROLE_RANK: Record<string, number> = { OWNER: 3, ADMIN: 2, HELPER: 1, USER: 0 }
vi.mock('../../hooks/usePermissions', () => ({
  usePermissions: () => {
    const role = mockStaff ? mockRole : mockUser?.role ?? 'USER'
    return {
      user: mockStaff ? { userId: 'usr_admin', role } : mockUser,
      canAccessAdmin: mockStaff,
      hasRole: (required: string) => (ROLE_RANK[role] ?? 0) >= (ROLE_RANK[required] ?? 99),
      hasCapability: () => false,
    }
  },
}))

const getAdminRelease = vi.fn(async (_id: string): Promise<unknown> => ({
  release: {
    releaseId: 'r-1',
    slug: 'v1-2-0',
    versionName: 'v1.2.0',
    title: '十二月版本更新',
    type: 'SERVER_VERSION',
    status: 'DRAFT',
    visibility: 'PUBLIC',
    impactLevel: 'MEDIUM',
    groups: [{ type: 'ADDED', items: [{ title: '活动报名' }] }],
  },
}))
const transitionAdminRelease = vi.fn(async (_id: string, _action: string, _payload: unknown) => ({}))

vi.mock('../../api/modules/changelogAdmin', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../../api/modules/changelogAdmin')>()
  return {
    ...actual,
    getAdminRelease: (...args: unknown[]) => getAdminRelease(...(args as [string])),
    transitionAdminRelease: (...args: unknown[]) => transitionAdminRelease(...(args as [string, string, unknown])),
  }
})

import { ChangelogDetailPage } from './ChangelogDetailPage'

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/changelog/r-1']}>
      <Routes>
        <Route path="/changelog/:id" element={<ChangelogDetailPage />} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('更新日志详情页', () => {
  beforeEach(() => {
    getChangelogRelease.mockResolvedValue(release)
  })

  it('加载后渲染版本标题、正文标题与变更分组', async () => {
    renderPage()
    expect(await screen.findByRole('heading', { level: 1 })).toBeTruthy()
    expect(screen.getByRole('heading', { level: 1 }).textContent).toContain('十二月版本更新')
    expect(screen.getByRole('heading', { level: 2, name: '升级说明' })).toBeTruthy()
    expect(screen.getByText('活动报名')).toBeTruthy()
    expect(screen.getByText('新增')).toBeTruthy()
  })

  it('没有任何说明时渲染「暂无更新说明」空态', async () => {
    getChangelogRelease.mockResolvedValue({ releaseId: 'r-empty', title: '空版本' })
    renderPage()
    expect(await screen.findByText('暂无更新说明')).toBeTruthy()
  })

  it('版本不存在或未公开（404/49300）给专门文案，并保留重试入口', async () => {
    getChangelogRelease.mockRejectedValueOnce(new ApiError(49300, 'changelog release not found'))
    renderPage()

    expect(await screen.findByText('这个版本不存在，或者还没有公开。')).toBeTruthy()
    expect(screen.getByRole('button', { name: '重试' })).toBeTruthy()
    // 失败时不能把标题区留在页面上
    expect(screen.queryByRole('heading', { level: 1 })).toBeNull()
  })

  it('相邻版本列表取不到时详情照常显示，只是不渲染相邻导航', async () => {
    getChangelogReleases.mockRejectedValueOnce(new ApiError(500, 'boom'))
    renderPage()

    expect(await screen.findByRole('heading', { level: 1 })).toBeTruthy()
    expect(screen.getByRole('heading', { level: 1 }).textContent).toContain('十二月版本更新')
    expect(screen.getByText('活动报名')).toBeTruthy()
    expect(screen.queryByRole('navigation', { name: '相邻内容' })).toBeNull()
  })

  it('HELPER 能打开侧栏推审核链，但看不到 requireAdmin 的发布/归档动作', async () => {
    mockStaff = true
    mockRole = 'HELPER'
    // 已通过、待发布：HELPER 打开侧栏时后端 publish 会 403，界面不该摆这个按钮
    getAdminRelease.mockResolvedValueOnce({
      release: {
        releaseId: 'r-1',
        slug: 'v1-2-0',
        versionName: 'v1.2.0',
        title: '十二月版本更新',
        type: 'SERVER_VERSION',
        status: 'APPROVED',
        visibility: 'PUBLIC',
        summary: '本月更新',
        body: '正文',
        createdAt: '2026-12-01T00:00:00Z',
        updatedAt: '2026-12-01T00:00:00Z',
      },
    })
    renderPage()
    expect(await screen.findByText('十二月版本更新')).toBeTruthy()
    fireEvent.click(screen.getByText('管理此版本'))
    await waitFor(() => expect(getAdminRelease).toHaveBeenCalledWith('r-1'))

    expect(await screen.findByText('已通过')).toBeTruthy()
    expect(screen.queryByText('发布')).toBeNull()
    mockRole = 'ADMIN'
  })

  it('未登录看不到管理入口', async () => {
    mockStaff = false
    renderPage()
    expect(await screen.findByText('十二月版本更新')).toBeTruthy()
    expect(screen.queryByText('管理此版本')).toBeNull()
  })

  it('staff 打开侧栏能看到当前状态，且草稿上不出现「发布」', async () => {
    mockStaff = true
    renderPage()
    expect(await screen.findByText('十二月版本更新')).toBeTruthy()

    fireEvent.click(screen.getByText('管理此版本'))
    await waitFor(() => expect(getAdminRelease).toHaveBeenCalledWith('r-1'))

    // 抽屉里要明确告诉人站在哪一步
    expect(await screen.findByText('草稿')).toBeTruthy()
    expect(screen.getByText('提交审核')).toBeTruthy()
    // 草稿直接发布是后端会拒的动作，界面不该给
    expect(screen.queryByText('发布')).toBeNull()
  })

  it('登录用户点「收藏这个版本」会调收藏接口，并就地变成「已收藏」', async () => {
    mockStaff = false
    mockUser = { userId: 'usr_reader', role: 'USER' }
    render(
      <MemoryRouter initialEntries={['/changelog/r-1']}>
        <Routes>
          <Route path="/changelog/:id" element={<ChangelogDetailPage />} />
        </Routes>
      </MemoryRouter>,
    )

    const btn = await screen.findByRole('button', { name: '收藏这个版本' })
    fireEvent.click(btn)

    expect(bookmarkRelease).toHaveBeenCalledWith('r-1')
    // 局部更新：按钮文案就地切换，不重绘整页
    expect(await screen.findByRole('button', { name: '已收藏' })).toBeTruthy()
  })
})
