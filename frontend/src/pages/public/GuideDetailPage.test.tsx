/**
 * 指南详情 — 元信息、目录、指令速查、404 与登录态文案。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { ApiError } from '../../types/api'

const detail = {
  guideId: 'g-1',
  title: '1.1 客户端安装',
  slug: 'guide-basic-1-1-client-install',
  updatedAt: '2026-12-03T10:00:00Z',
  verifiedAt: '2026-12-01T10:00:00Z',
  body: '# 安装\n\n先装 Java，再导整合包。',
  summary: '三步装好客户端。',
  category: '1-基本信息',
  pinned: true,
  audience: 'VISITOR',
  maintainerName: '花蝉',
  tags: ['安装', 'Java'],
  toc: [
    { title: '安装', anchor: 'install', level: 2 },
    { title: '导入整合包', anchor: 'import', level: 2 },
  ],
  commandEntries: [
    { command: '/spawn', usage: '/spawn', permissionHint: '所有玩家' },
  ],
}

const getGuideDetail = vi.fn(async (_guideId: string) => detail)

vi.mock('../../api/modules/public', () => ({
  getGuideDetail: (guideId: string) => getGuideDetail(guideId),
  // 页面底部现在挂了交流入口卡片，它会调这条；不 mock 会直接抛 undefined is not a function
  getExternalChannels: async () => ({ items: [] }),
}))
vi.mock('../../api/modules/guideAdmin', () => ({
  submitGuideFeedback: async () => ({}),
}))
vi.mock('../../hooks/useAuth', () => ({
  useAuth: () => ({ isAuthenticated: false, user: null, token: null, login: vi.fn(), logout: vi.fn() }),
}))

import { GuideDetailPage } from './GuideDetailPage'

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/guides/g-1']}>
      <Routes>
        <Route path="/guides/:id" element={<GuideDetailPage />} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('指南详情', () => {
  beforeEach(() => {
    getGuideDetail.mockClear()
    getGuideDetail.mockResolvedValue(detail)
  })

  it('渲染标题、摘要、元信息与正文', async () => {
    renderPage()
    expect(await screen.findByText('1.1 客户端安装')).toBeTruthy()
    expect(screen.getByText('三步装好客户端。')).toBeTruthy()
    expect(screen.getByText('置顶')).toBeTruthy()
    expect(screen.getAllByText('1-基本信息').length).toBeGreaterThan(0)
    expect(screen.getByText('维护人 花蝉')).toBeTruthy()
    expect(await screen.findByText(/先装 Java/)).toBeTruthy()
  })

  it('有目录与指令时分别渲染章节概览和指令表', async () => {
    renderPage()
    expect(await screen.findByText('本篇章节')).toBeTruthy()
    expect(screen.getByText('导入整合包')).toBeTruthy()
    expect(screen.getAllByText('指令速查').length).toBeGreaterThan(0)
    expect(screen.getAllByText('/spawn').length).toBe(2)
    expect(screen.getByText('所有玩家')).toBeTruthy()
  })

  it('未登录时点开修正建议才提示登录，不直接摆表单', async () => {
    renderPage()
    await screen.findByText('1.1 客户端安装')
    expect(screen.queryByText('登录后可以给这篇指南提修正建议。')).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: '这篇有错？提个修正建议' }))
    expect(await screen.findByText('登录后可以给这篇指南提修正建议。')).toBeTruthy()
  })

  it('指南不存在时给出 404 文案并可重试', async () => {
    getGuideDetail.mockRejectedValueOnce(new ApiError(43900, 'guide not found'))
    renderPage()
    expect(await screen.findByText('这篇指南不存在，或还没有公开。')).toBeTruthy()
    getGuideDetail.mockResolvedValueOnce(detail)
    fireEvent.click(screen.getByRole('button', { name: '重试' }))
    expect(await screen.findByText('1.1 客户端安装')).toBeTruthy()
  })

  it('网络失败时提示检查连接', async () => {
    getGuideDetail.mockRejectedValueOnce(new ApiError(-1, 'boom'))
    renderPage()
    expect(await screen.findByText('网络异常，请检查连接后重试')).toBeTruthy()
  })
})
