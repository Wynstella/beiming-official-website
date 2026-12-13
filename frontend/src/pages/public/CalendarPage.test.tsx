/**
 * 日历页 —— 锁住三件事：按月网格渲染、请求参数必须是 `YYYY-MM`、空月份给具体空态。
 * 月份参数写成 year+month 会被后端直接 400/40001，所以这里单独断言调用形状。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

const getCalendarMonth = vi.fn(async (_month: string): Promise<unknown> => ({
  month: '2026-12',
  timezone: 'Asia/Shanghai',
  items: [],
}))

vi.mock('../../api/modules/public', () => ({
  getCalendarMonth: (month: string) => getCalendarMonth(month),
}))

/* 关注功能（2026-12-13）：页面按登录态决定是否摆「关注」按钮 */
let mockUser: { userId: string; role: string } | null = null
vi.mock('../../hooks/useAuth', () => ({
  useAuth: () => ({ user: mockUser, token: mockUser ? 'tok' : null }),
}))

const getMyWatchlist = vi.fn(async (): Promise<unknown> => ({ items: [] }))
const watchEvent = vi.fn(async (_id: string): Promise<unknown> => ({}))
const unwatchEvent = vi.fn(async (_id: string): Promise<unknown> => ({}))
vi.mock('../../api/modules/community', () => ({
  getMyWatchlist: () => getMyWatchlist(),
  watchEvent: (id: string) => watchEvent(id),
  unwatchEvent: (id: string) => unwatchEvent(id),
}))

import { CalendarPage } from './CalendarPage'

function renderPage() {
  return render(
    <MemoryRouter>
      <CalendarPage />
    </MemoryRouter>,
  )
}

describe('日历页', () => {
  beforeEach(() => {
    getCalendarMonth.mockResolvedValue({ month: '2026-12', timezone: 'Asia/Shanghai', items: [] })
  })

  it('渲染月网格，并按 YYYY-MM 请求当前月份', async () => {
    renderPage()
    expect(screen.getByRole('heading', { level: 1 }).textContent).toContain('日程')
    expect(screen.getByRole('button', { name: '上一月' })).toBeTruthy()
    expect(screen.getByRole('button', { name: '下一月' })).toBeTruthy()

    const now = new Date()
    const days = new Date(now.getFullYear(), now.getMonth() + 1, 0).getDate()
    // 首帧是 loading，网格要等接口回来才挂上
    expect((await screen.findAllByRole('gridcell')).length).toBe(days)
    expect(getCalendarMonth).toHaveBeenCalledWith(expect.stringMatching(/^\d{4}-\d{2}$/))
  })

  it('本月没有日程时渲染「本月暂无日程」空态', async () => {
    getCalendarMonth.mockResolvedValue({ month: '2026-12', items: [] })
    renderPage()
    expect(await screen.findByText('本月暂无日程')).toBeTruthy()
  })

  it('登录用户对本月日程点「关注」会调关注接口，并就地变成「已关注」', async () => {
    mockUser = { userId: 'usr_reader', role: 'USER' }
    getCalendarMonth.mockResolvedValue({
      month: '2026-12', items: [
        { eventId: 'ev-1', title: '周末篝火夜', startAt: '2026-12-20T20:00:00+08:00', allDay: false },
      ],
    })
    getMyWatchlist.mockResolvedValue({ items: [] })
    renderPage()

    // 先找到本月日程里的那条
    expect(await screen.findByText('周末篝火夜')).toBeTruthy()
    const btn = screen.getByRole('button', { name: '关注' })
    fireEvent.click(btn)

    expect(watchEvent).toHaveBeenCalledWith('ev-1')
    expect(await screen.findByRole('button', { name: '已关注' })).toBeTruthy()
  })

  it('未登录不摆「关注」按钮（点了也是 401）', async () => {
    mockUser = null
    getCalendarMonth.mockResolvedValue({
      month: '2026-12', items: [
        { eventId: 'ev-1', title: '周末篝火夜', startAt: '2026-12-20T20:00:00+08:00', allDay: false },
      ],
    })
    renderPage()

    expect(await screen.findByText('周末篝火夜')).toBeTruthy()
    expect(screen.queryByRole('button', { name: '关注' })).toBeNull()
  })
})
