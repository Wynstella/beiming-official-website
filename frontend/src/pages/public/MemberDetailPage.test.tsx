/**
 * 成员详情页 — 公开档案字段、里程碑/作品、不公开的 43213、网络错误重试。
 *
 * 后端字段口径：`minecraftId`（不是列表里的 `minecraftName`）、`group` 是对象、
 * `bio` 是完整正文（列表里那份是 160 字截断版）。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter, Routes, Route, useLocation } from 'react-router-dom'

const detail = {
  memberId: 'member-1',
  displayName: '落影',
  minecraftId: 'Steve',
  group: { id: 'g-1', name: '建筑师' },
  status: 'ACTIVE',
  joinedAt: '2026-03-01T10:00:00Z',
  bio: '喜欢红石和建筑，负责了出生点那一片。',
  featuredWorkCount: 1,
  milestoneCount: 1,
  milestones: [
    {
      id: 'ms-1',
      type: 'JOIN',
      title: '加入北冥',
      description: '第一座小屋盖在河边。',
      happenedAt: '2026-03-02T08:00:00Z',
    },
  ],
  workSnapshots: [
    { id: 'w-1', type: 'BUILD', title: '河畔小居', summary: '整块红石灯控。' },
  ],
  activitySummary: { eventsJoined: 3, eventsAttended: 2, awardsWon: 1, lastParticipatedAt: null },
  contributionSummary: { works: 1, milestones: 1, memberSinceDays: 40 },
}

const getMemberDetail = vi.fn(async (_id: string) => detail as unknown)

vi.mock('../../api/modules/public', () => ({
  getMemberDetail: (id: string) => getMemberDetail(id),
}))

import { MemberDetailPage } from './MemberDetailPage'
import { useAuthStore } from '../../store/authStore'

function renderPage(memberId = 'member-1') {
  return render(
    <MemoryRouter initialEntries={[`/members/${memberId}`]}>
      <Routes>
        <Route path="/members/:memberId" element={<MemberDetailPage />} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('成员详情页', () => {
  beforeEach(() => {
    getMemberDetail.mockClear()
    getMemberDetail.mockImplementation(async () => detail)
  })

  it('渲染名字、游戏 ID、组别、加入时间与完整简介', async () => {
    renderPage()
    expect(await screen.findByRole('heading', { level: 1, name: '落影' })).toBeInTheDocument()
    expect(screen.getByText('Steve')).toBeInTheDocument()
    expect(screen.getAllByText('建筑师').length).toBeGreaterThan(0)
    expect(screen.getByText('喜欢红石和建筑，负责了出生点那一片。')).toBeInTheDocument()
    expect(getMemberDetail).toHaveBeenCalledWith('member-1')
  })

  it('渲染里程碑与作品，不只是计数', async () => {
    renderPage()
    expect(await screen.findByText('加入北冥')).toBeInTheDocument()
    expect(screen.getByText('第一座小屋盖在河边。')).toBeInTheDocument()
    expect(screen.getByText('河畔小居')).toBeInTheDocument()
    expect(screen.getByText('整块红石灯控。')).toBeInTheDocument()
  })

  it('档案不公开（43213）时给一句人话，不甩错误码', async () => {
    const { ApiError } = await import('../../types/api')
    getMemberDetail.mockImplementation(async () => {
      throw new ApiError(43213, 'profile not public')
    })
    renderPage()
    expect(await screen.findByText(/没有公开/)).toBeInTheDocument()
    expect(screen.queryByText(/43213/)).not.toBeInTheDocument()
  })

  it('网络错误时给重试按钮，点一下重新请求', async () => {
    const { ApiError } = await import('../../types/api')
    getMemberDetail.mockImplementationOnce(async () => {
      throw new ApiError(0, '无法连接')
    })
    renderPage()
    const retry = await screen.findByRole('button', { name: /重试/ })
    fireEvent.click(retry)
    await waitFor(() => expect(getMemberDetail).toHaveBeenCalledTimes(2))
    expect(await screen.findByText('落影')).toBeInTheDocument()
  })
})

describe('成员详情页 · 档案管理入口与统计', () => {
  beforeEach(() => {
    getMemberDetail.mockClear()
    useAuthStore.setState({ token: null, user: null, isAuthenticated: false })
  })

  it('渲染活动与加入天数统计', async () => {
    renderPage()
    await screen.findByText('落影')
    expect(screen.getByText(/3 次/)).toBeTruthy()
    expect(screen.getByText(/获奖 1/)).toBeTruthy()
    expect(screen.getByText(/40 天/)).toBeTruthy()
  })

  it('管理员看到编辑档案按钮，普通成员看不到', async () => {
    useAuthStore.setState({
      token: 't',
      isAuthenticated: true,
      user: { userId: 'u-1', username: 'admin', displayName: '管理', role: 'ADMIN', permissions: [] } as never,
    })
    const { unmount } = renderPage()
    expect(await screen.findByText('编辑档案')).toBeTruthy()
    unmount()

    useAuthStore.setState({
      token: 't',
      isAuthenticated: true,
      user: { userId: 'u-2', username: 'fan', displayName: '路人', role: 'USER', permissions: [] } as never,
    })
    renderPage()
    await screen.findByText('落影')
    expect(screen.queryByText('编辑档案')).toBeNull()
  })
})

/**
 * 「发私信」按钮只认后端那个布尔（2026-12-14）。
 *
 * 特意让登录状态和 canMessage 反着来：页面已登录但 canMessage=false（比如看的是自己），
 * 按钮就不能出现。如果哪天有人改成「登录了就显示」，这几条会立刻红。
 */
describe('成员详情页 · 发私信按钮只认 canMessage', () => {
  beforeEach(() => {
    getMemberDetail.mockClear()
    useAuthStore.setState({ token: null, user: null, isAuthenticated: false })
  })

  it('canMessage=true 时出现按钮，点击跳到带 peer 的私信页', async () => {
    getMemberDetail.mockImplementation(async () => ({ ...detail, canMessage: true }))
    // 直接在落地页把 search 打出来：验的是「带上 peer=memberId」，
    // MessagesPage 靠这个参数去开会话，参数丢了等于点进去空空如也。
    function MessagesProbe() {
      const location = useLocation()
      return <p>私信页 {location.search}</p>
    }
    render(
      <MemoryRouter initialEntries={['/members/member-1']}>
        <Routes>
          <Route path="/members/:memberId" element={<MemberDetailPage />} />
          <Route path="/me/messages" element={<MessagesProbe />} />
        </Routes>
      </MemoryRouter>,
    )
    const button = await screen.findByRole('button', { name: '发私信' })
    fireEvent.click(button)
    expect(await screen.findByText(/peer=member-1/)).toBeInTheDocument()
  })

  it('canMessage=false 时已登录也不出现按钮', async () => {
    getMemberDetail.mockImplementation(async () => ({ ...detail, canMessage: false }))
    useAuthStore.setState({
      token: 't',
      isAuthenticated: true,
      user: { userId: 'u-9', username: 'me', displayName: '本人', role: 'USER', permissions: [] } as never,
    })
    renderPage()
    await screen.findByText('落影')
    expect(screen.queryByRole('button', { name: '发私信' })).toBeNull()
  })

  it('后端没给这个字段时不显示按钮（缺键不等于可以发）', async () => {
    getMemberDetail.mockImplementation(async () => detail)
    useAuthStore.setState({
      token: 't',
      isAuthenticated: true,
      user: { userId: 'u-9', username: 'me', displayName: '本人', role: 'USER', permissions: [] } as never,
    })
    renderPage()
    await screen.findByText('落影')
    expect(screen.queryByRole('button', { name: '发私信' })).toBeNull()
  })
})
