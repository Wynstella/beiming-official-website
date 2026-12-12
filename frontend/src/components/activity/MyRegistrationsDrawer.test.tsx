import { describe, expect, it, vi, beforeEach } from 'vitest'
import { render, screen, waitFor, fireEvent, within } from '@testing-library/react'
import { MyRegistrationsDrawer } from './MyRegistrationsDrawer'

const getMyRegistrations = vi.fn()
const cancelRegistration = vi.fn()

vi.mock('../../api/modules/community', () => ({
  getMyRegistrations: (...args: unknown[]) => getMyRegistrations(...args),
  cancelRegistration: (...args: unknown[]) => cancelRegistration(...args),
}))

const reg = (over: Record<string, unknown> = {}) => ({
  registrationId: 'areg-1',
  activityId: 'act-1',
  status: 'CONFIRMED',
  createdAt: '2026-12-13T02:00:00Z',
  activityTitle: '冬季建造赛',
  activityStartAt: '2026-12-20T12:00:00Z',
  activityEndAt: '2026-12-20T14:00:00Z',
  activityLocationText: '北冥主服',
  activityStatus: 'REGISTRATION_OPEN',
  ...over,
})

beforeEach(() => {
  vi.clearAllMocks()
  getMyRegistrations.mockResolvedValue({ items: [] })
  cancelRegistration.mockResolvedValue({})
})

function rowOf(title: string) {
  const node = screen.getByText(title).closest('li')
  if (!node) throw new Error('没找到这一行')
  return within(node)
}

describe('MyRegistrationsDrawer', () => {
  it('没报过名给空态', async () => {
    render(<MyRegistrationsDrawer onClose={() => {}} onNotice={() => {}} />)
    await waitFor(() => expect(getMyRegistrations).toHaveBeenCalled())
    expect(await screen.findByText('还没有报名过活动。')).toBeTruthy()
  })

  it('列出报名，带活动标题、时间、地点和状态', async () => {
    getMyRegistrations.mockResolvedValue({ items: [reg()] })
    render(<MyRegistrationsDrawer onClose={() => {}} onNotice={() => {}} />)
    expect(await screen.findByText('冬季建造赛')).toBeTruthy()
    expect(rowOf('冬季建造赛').getByText('已确认')).toBeTruthy()
    // 地点和日期在同一行
    expect(screen.getByText(/北冥主服/)).toBeTruthy()
  })

  it('候补要显示排在第几位', async () => {
    getMyRegistrations.mockResolvedValue({ items: [reg({ status: 'WAITLISTED', waitlistRank: 3 })] })
    render(<MyRegistrationsDrawer onClose={() => {}} onNotice={() => {}} />)
    await screen.findByText('冬季建造赛')
    expect(rowOf('冬季建造赛').getByText('候补第 3 位')).toBeTruthy()
  })

  it('报名窗口开着时给取消按钮', async () => {
    getMyRegistrations.mockResolvedValue({ items: [reg()] })
    render(<MyRegistrationsDrawer onClose={() => {}} onNotice={() => {}} />)
    await screen.findByText('冬季建造赛')
    expect(rowOf('冬季建造赛').getByText('取消报名')).toBeTruthy()
  })

  it('活动已开始时不给取消（后端会回 49613，索性不让人点）', async () => {
    getMyRegistrations.mockResolvedValue({ items: [reg({ activityStatus: 'RUNNING' })] })
    render(<MyRegistrationsDrawer onClose={() => {}} onNotice={() => {}} />)
    await screen.findByText('冬季建造赛')
    expect(rowOf('冬季建造赛').queryByText('取消报名')).toBeNull()
  })

  it('已取消的那条不再给取消按钮', async () => {
    getMyRegistrations.mockResolvedValue({ items: [reg({ status: 'CANCELED' })] })
    render(<MyRegistrationsDrawer onClose={() => {}} onNotice={() => {}} />)
    await screen.findByText('冬季建造赛')
    expect(rowOf('冬季建造赛').getByText('已取消')).toBeTruthy()
    expect(rowOf('冬季建造赛').queryByText('取消报名')).toBeNull()
  })

  it('点取消会调接口并回提示语', async () => {
    getMyRegistrations.mockResolvedValue({ items: [reg()] })
    const onNotice = vi.fn()
    render(<MyRegistrationsDrawer onClose={() => {}} onNotice={onNotice} />)
    await screen.findByText('冬季建造赛')
    fireEvent.click(rowOf('冬季建造赛').getByText('取消报名'))
    await waitFor(() => expect(cancelRegistration).toHaveBeenCalledWith('areg-1', expect.any(String)))
    await waitFor(() => expect(onNotice).toHaveBeenCalledWith(expect.stringContaining('冬季建造赛')))
  })

  it('活动已经不能取消时把 49613 翻成人话', async () => {
    getMyRegistrations.mockResolvedValue({ items: [reg()] })
    cancelRegistration.mockRejectedValue({ code: 49613, message: 'registration locked' })
    render(<MyRegistrationsDrawer onClose={() => {}} onNotice={() => {}} />)
    await screen.findByText('冬季建造赛')
    fireEvent.click(rowOf('冬季建造赛').getByText('取消报名'))
    expect(await screen.findByText('活动已经开始，不能再取消')).toBeTruthy()
  })

  it('活动没了也保留记录，标题位置给占位而不是空白', async () => {
    getMyRegistrations.mockResolvedValue({ items: [reg({ activityTitle: null, activityStatus: null })] })
    render(<MyRegistrationsDrawer onClose={() => {}} onNotice={() => {}} />)
    expect(await screen.findByText('（活动已不存在）')).toBeTruthy()
  })

  it('读列表失败要报错，不能装成没报过名', async () => {
    getMyRegistrations.mockRejectedValue({ message: '登录已过期' })
    render(<MyRegistrationsDrawer onClose={() => {}} onNotice={() => {}} />)
    expect(await screen.findByText('登录已过期')).toBeTruthy()
  })
})
