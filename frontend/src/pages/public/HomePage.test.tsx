/**
 * 首页测试（聚焦数据/空态/登录态切换，不测视差动效）：
 *   - 未登录：顶栏是首页内锚点 + 「登录」按钮，没有完整 PublicNav
 *   - 有服务器地址：首屏出现「复制地址，加入服务器」，状态块显示在线/人数
 *   - 没有地址：首屏不给「加入服务器」，改给「查看服务器状态」
 *   - 各区块空态：暂无公告/指南/资源/成员/活动/更新
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

const emptyPage = { items: [], page: 1, pageSize: 10, total: 0 }

const pub = {
  getServerOverview: vi.fn(async () => ({
    online: false,
    playerCount: 0,
    maxPlayers: 20,
    version: '',
    motd: '',
    lines: [] as { address: string; online: boolean }[],
  })),
  getContentItems: vi.fn(async (_p?: unknown) => emptyPage),
  getGuides: vi.fn(async (_p?: unknown) => emptyPage),
  getResources: vi.fn(async (_p?: unknown) => emptyPage),
  getMembers: vi.fn(async (_p?: unknown) => emptyPage),
  getActivities: vi.fn(async (_p?: unknown) => emptyPage),
  getChangelogReleases: vi.fn(async (_p?: unknown) => emptyPage),
}
vi.mock('../../api/modules/public', () => ({
  getServerOverview: () => pub.getServerOverview(),
  getContentItems: (p?: unknown) => pub.getContentItems(p),
  getGuides: (p?: unknown) => pub.getGuides(p),
  getResources: (p?: unknown) => pub.getResources(p),
  getMembers: (p?: unknown) => pub.getMembers(p),
  getActivities: (p?: unknown) => pub.getActivities(p),
  getChangelogReleases: (p?: unknown) => pub.getChangelogReleases(p),
}))

import { useAuthStore } from '../../store/authStore'
import { HomePage } from './HomePage'

function renderPage() {
  return render(
    <MemoryRouter>
      <HomePage />
    </MemoryRouter>,
  )
}

describe('HomePage 首页', () => {
  beforeEach(() => {
    cleanup()
    useAuthStore.setState({ user: null, token: null, isAuthenticated: false })
    Object.values(pub).forEach((fn) => fn.mockClear())
    pub.getServerOverview.mockImplementation(async () => ({
      online: false, playerCount: 0, maxPlayers: 20, version: '', motd: '', lines: [],
    }))
    pub.getContentItems.mockImplementation(async () => emptyPage)
    pub.getGuides.mockImplementation(async () => emptyPage)
    pub.getResources.mockImplementation(async () => emptyPage)
    pub.getMembers.mockImplementation(async () => emptyPage)
    pub.getActivities.mockImplementation(async () => emptyPage)
    pub.getChangelogReleases.mockImplementation(async () => emptyPage)
  })

  it('未登录显示品牌标题与登录入口', async () => {
    renderPage()
    expect(screen.getByText('山水之间，自有江湖')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '登录' })).toBeInTheDocument()
  })

  it('没有服务器地址时首屏给「查看服务器状态」而不是加入服务器', async () => {
    renderPage()
    await waitFor(() =>
      expect(screen.getByRole('link', { name: '查看服务器状态' })).toBeInTheDocument(),
    )
    expect(screen.queryByText('复制地址，加入服务器')).not.toBeInTheDocument()
  })

  it('有服务器地址且在线时显示地址条与加入按钮', async () => {
    pub.getServerOverview.mockImplementation(async () => ({
      online: true,
      playerCount: 3,
      maxPlayers: 20,
      version: '1.20.1',
      motd: '欢迎来到北冥',
      lines: [{ address: 'mc.beiming.games', online: true }],
    }))
    renderPage()
    await waitFor(() => expect(screen.getByText('mc.beiming.games')).toBeInTheDocument())
    expect(screen.getByText('复制地址，加入服务器')).toBeInTheDocument()
    // 地址条下方的「在线 · 3/20 人 · 1.20.1」
    expect(screen.getByText(/在线 · 3\/20 人 · 1\.20\.1/)).toBeInTheDocument()
  })

  // 2026-12-13：线路已录入、采集器未接时后端返回 UNKNOWN。不能对访客断言「当前离线」。
  it('有地址但没有快照时首屏写「暂无实时数据」而不是「当前离线」', async () => {
    pub.getServerOverview.mockImplementation(async () => ({
      online: false,
      playerCount: 0,
      maxPlayers: 0,
      version: '',
      motd: '',
      statusKnown: false,
      lines: [{ address: 'v4.mc-4.beiming.games', online: false }],
    }))
    renderPage()
    await waitFor(() => expect(screen.getByText('v4.mc-4.beiming.games')).toBeInTheDocument())
    expect(screen.getByText('地址已公布 · 实时状态待采集')).toBeInTheDocument()
    expect(screen.queryByText('当前离线')).not.toBeInTheDocument()
  })

  // 2026-12-13：探测跑过、但一条线路都没连上。这跟「还没开始采集」是两件事，
  // 页面不能糊成同一句「待采集」，也不能升级成「当前离线」——我们并不知道它挂没挂。
  it('探测跑过但一条没通时写「无法确认状态」', async () => {
    pub.getServerOverview.mockImplementation(async () => ({
      online: false,
      playerCount: 0,
      maxPlayers: 0,
      version: '',
      motd: '',
      statusKnown: false,
      degradeReasons: ['NO_REACHABLE_TARGET'],
      lines: [{ address: 'v4.mc-4.beiming.games', online: false }],
    }))
    renderPage()
    await waitFor(() => expect(screen.getByText('v4.mc-4.beiming.games')).toBeInTheDocument())
    expect(screen.getByText('无法确认状态 · 探测未连通')).toBeInTheDocument()
    expect(screen.queryByText('地址已公布 · 实时状态待采集')).not.toBeInTheDocument()
    expect(screen.queryByText('当前离线')).not.toBeInTheDocument()
  })

  it('有快照且离线时才写「当前离线」', async () => {
    pub.getServerOverview.mockImplementation(async () => ({
      online: false,
      playerCount: 0,
      maxPlayers: 20,
      version: '',
      motd: '',
      statusKnown: true,
      lines: [{ address: 'v4.mc-4.beiming.games', online: false }],
    }))
    renderPage()
    await waitFor(() => expect(screen.getByText('当前离线')).toBeInTheDocument())
  })

  it('各内容区块为空时显示对应空态', async () => {
    renderPage()
    await waitFor(() => expect(screen.getByText('暂无公告')).toBeInTheDocument())
    expect(screen.getByText('暂无指南')).toBeInTheDocument()
    expect(screen.getByText('暂无资源')).toBeInTheDocument()
    expect(screen.getByText('暂无成员')).toBeInTheDocument()
    expect(screen.getByText('暂无活动')).toBeInTheDocument()
    expect(screen.getByText('暂无更新')).toBeInTheDocument()
  })
})
