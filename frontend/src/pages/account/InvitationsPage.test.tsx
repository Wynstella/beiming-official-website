/**
 * 我的邀请码页：列表渲染、分角色空态、展开使用记录。
 * 数据层整模块 mock，只验页面行为，不打真接口。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { ApiError } from '../../types/api'
import type {
  InvitationPage,
  InvitationUsageRecordPage,
  InvitationView,
} from '../../types/view-models'

const activeInvitation: InvitationView = {
  id: 'inv-active',
  code: 'BM-7K2Q-9XPD',
  codePrefix: 'BM-7K2Q',
  type: 'PLAYER',
  status: 'ACTIVE',
  maxUses: 10,
  usedCount: 3,
  remainingUses: 7,
  createdAt: '2026-11-20T08:00:00Z',
  expiresAt: null,
}

/** 老码：没有明文，只有前缀，且额度已用尽。 */
const legacyInvitation: InvitationView = {
  id: 'inv-old',
  code: null,
  codePrefix: 'BM-OLD-PREFIX',
  type: 'PLAYER',
  status: 'EXHAUSTED',
  maxUses: 5,
  usedCount: 5,
  remainingUses: 0,
  createdAt: '2026-10-01T08:00:00Z',
  expiresAt: '2026-12-31T00:00:00Z',
}

const filledPage: InvitationPage = {
  items: [activeInvitation, legacyInvitation],
  page: 1,
  pageSize: 20,
  total: 2,
}

const emptyPage: InvitationPage = { items: [], page: 1, pageSize: 20, total: 0 }

const emptyRecords: InvitationUsageRecordPage = { items: [], page: 1, pageSize: 10, total: 0 }

const getMyInvitations = vi.fn(
  async (_page?: number, _pageSize?: number): Promise<InvitationPage> => filledPage,
)
const getMyInvitationUsageRecords = vi.fn(
  async (_invitationId: string, _page?: number, _pageSize?: number): Promise<InvitationUsageRecordPage> => emptyRecords,
)

vi.mock('../../api/modules/account', () => ({
  getMyInvitations: (page?: number, pageSize?: number) => getMyInvitations(page, pageSize),
  getMyInvitationUsageRecords: (invitationId: string, page?: number, pageSize?: number) =>
    getMyInvitationUsageRecords(invitationId, page, pageSize),
}))

let currentUser: { role: string } | null = { role: 'ADMIN' }
vi.mock('../../store/authStore', () => ({
  useAuthStore: () => ({ user: currentUser }),
}))

import { InvitationsPage } from './InvitationsPage'

describe('InvitationsPage', () => {
  beforeEach(() => {
    cleanup()
    getMyInvitations.mockClear()
    getMyInvitationUsageRecords.mockClear()
    currentUser = { role: 'ADMIN' }
  })

  it('列表渲染明文码、无明文码的前缀、四种状态与额度', async () => {
    render(<MemoryRouter><InvitationsPage /></MemoryRouter>)

    expect(await screen.findByText('BM-7K2Q-9XPD')).toBeTruthy()
    expect(screen.getByText('BM-OLD-PREFIX')).toBeTruthy()
    expect(screen.getByText('完整码不可见')).toBeTruthy()
    expect(screen.getByText('可用')).toBeTruthy()
    expect(screen.getByText('已用尽')).toBeTruthy()
    expect(screen.getByText('已用 3 / 10')).toBeTruthy()
    // expiresAt 为空的码必须写「长期有效」，不能显示空白或占位符。
    expect(screen.getByText('长期有效')).toBeTruthy()
    expect(getMyInvitations).toHaveBeenCalledWith(1, 20)
  })

  /**
   * 2026-12-15 花蝉定「收掉」：普通 USER 已经看不到这个入口（侧栏过滤 + 路由 requiredRole=ADMIN），
   * 所以「你不会有码」那种空态文案一并删了，只剩「你还没发过码」。
   * 这条用例改成守这个新口径：页面本身不再按角色分叉，恒给同一种空态。
   */
  it('空列表只有一个空态，不再按角色分岔', async () => {
    currentUser = { role: 'ADMIN' }
    getMyInvitations.mockResolvedValueOnce(emptyPage)
    render(<MemoryRouter><InvitationsPage /></MemoryRouter>)

    expect(await screen.findByText('还没有发放过邀请码')).toBeTruthy()
    expect(screen.queryByText('邀请码由管理员发放，你还没有可用的码。')).toBeNull()
    expect(screen.queryByText(/当前账号不具备发放权限/)).toBeNull()
  })

  it('点开某张码后调用 usage-records 并显示注册者', async () => {
    currentUser = { role: 'ADMIN' }
    getMyInvitations.mockResolvedValueOnce({ ...filledPage, items: [activeInvitation], total: 1 })
    getMyInvitationUsageRecords.mockResolvedValueOnce({
      items: [{ publicId: 'u_pub_001', registeredAt: '2026-11-21T10:00:00Z', status: 'ACTIVE' }],
      page: 1,
      pageSize: 10,
      total: 1,
    })
    render(<MemoryRouter><InvitationsPage /></MemoryRouter>)

    fireEvent.click(await screen.findByRole('button', { name: /使用记录/ }))

    await waitFor(() =>
      expect(getMyInvitationUsageRecords).toHaveBeenCalledWith('inv-active', 1, 10),
    )
    expect(await screen.findByText('u_pub_001')).toBeTruthy()
  })

  it('没有使用记录时写「还没有人使用这个码」', async () => {
    getMyInvitations.mockResolvedValueOnce({ ...filledPage, items: [activeInvitation], total: 1 })
    render(<MemoryRouter><InvitationsPage /></MemoryRouter>)

    fireEvent.click(await screen.findByRole('button', { name: /使用记录/ }))

    expect(await screen.findByText('还没有人使用这个码')).toBeTruthy()
  })

  it('加载失败时显示可读原因并可重试，不把失败当成空列表', async () => {
    getMyInvitations.mockRejectedValueOnce(new ApiError(41001, 'session invalid'))
    render(<MemoryRouter><InvitationsPage /></MemoryRouter>)

    expect(await screen.findByText(/登录状态已失效/)).toBeTruthy()
    expect(screen.queryByText('没有可显示的邀请码')).toBeNull()
    expect(screen.queryByRole('button', { name: '重试' })).toBeNull()
  })

  it('网络异常时给出重试按钮，重试后显示列表', async () => {
    getMyInvitations.mockRejectedValueOnce(Object.assign(new Error('boom'), { code: -1 }))
    render(<MemoryRouter><InvitationsPage /></MemoryRouter>)

    expect(await screen.findByText(/网络异常/)).toBeTruthy()
    getMyInvitations.mockResolvedValueOnce(filledPage)
    fireEvent.click(screen.getByRole('button', { name: '重试' }))
    expect(await screen.findByText('BM-7K2Q-9XPD')).toBeTruthy()
  })

  it('总数超过一页时渲染分页', async () => {
    getMyInvitations.mockResolvedValueOnce({ items: [activeInvitation], page: 1, pageSize: 20, total: 45 })
    render(<MemoryRouter><InvitationsPage /></MemoryRouter>)
    expect(await screen.findByText('1 / 3')).toBeTruthy()
  })
})
