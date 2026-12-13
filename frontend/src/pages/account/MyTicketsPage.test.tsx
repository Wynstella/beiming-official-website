import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { MyTicketsPage } from './MyTicketsPage'

const waitStaffTicket = {
  ticketId: 'ticket-1', type: 'BUG_REPORT', title: '客户端连不上', status: 'WAITING_STAFF',
  createdAt: '2026-12-13T10:00:00Z', lastReplyAt: '2026-12-13T10:00:00Z',
  messages: [
    { messageId: 'm1', messageType: 'USER_REPLY', body: '进服就掉了', author: { displayName: 'owner' }, createdAt: '2026-12-13T10:00:00Z' },
    { messageId: 'm2', messageType: 'STAFF_REPLY', body: '在看', author: { displayName: 'helper' }, createdAt: '2026-12-13T11:00:00Z' },
  ],
}
const closedTicket = {
  ticketId: 'ticket-2', type: 'OTHER', title: '早年的问题', status: 'CLOSED',
  createdAt: '2026-12-01T10:00:00Z', messages: [],
}
const page1 = { items: [waitStaffTicket, closedTicket], page: 1, pageSize: 10, total: 2 }

const getMyTickets = vi.fn(async (_p?: unknown) => page1)
type AnyTicket = { ticketId: string; type?: string; title?: string; status?: string; createdAt?: string; lastReplyAt?: string; messages?: unknown[] }
const getMyTicket = vi.fn(async (_id: string): Promise<AnyTicket> => waitStaffTicket)
const createMyTicket = vi.fn(async (_body: unknown) => ({}))
const replyMyTicket = vi.fn(async (_id: string, _body: unknown) => ({}))
const closeMyTicket = vi.fn(async (_id: string, _body: unknown) => ({}))

const profileGet = vi.fn(async (_url: string, _opts?: unknown) => ({
  items: [{ memberId: 'mem-1', userId: 'usr_abc123456-ddd', displayName: '花蝉' }],
}))
vi.mock('../../api/client', () => ({
  get: (url: string, opts?: unknown) => profileGet(url, opts),
}))

vi.mock('../../api/modules/community', () => ({
  getMyTickets: (p?: unknown) => getMyTickets(p),
  getMyTicket: (id: string) => getMyTicket(id),
  createMyTicket: (b: unknown) => createMyTicket(b),
  replyMyTicket: (id: string, b: unknown) => replyMyTicket(id, b),
  closeMyTicket: (id: string, b: unknown) => closeMyTicket(id, b),
}))

const renderPage = () => render(<MemoryRouter><MyTicketsPage /></MemoryRouter>)

describe('我的工单', () => {
  beforeEach(() => {
    getMyTickets.mockImplementation(async () => page1)
    getMyTicket.mockImplementation(async () => waitStaffTicket)
    createMyTicket.mockImplementation(async () => ({}))
    replyMyTicket.mockImplementation(async () => ({}))
    closeMyTicket.mockImplementation(async () => ({}))
  })

  it('列出自己的工单，带状态标签', async () => {
    renderPage()
    expect(await screen.findByText('客户端连不上')).toBeTruthy()
    // 「已关闭」既是列表里的状态标签、也是上面的筛选按钮，所以按列表项范围断言
    const rows = screen.getAllByRole('listitem')
    expect(rows.some((row) => row.textContent?.includes('等我们回'))).toBe(true)
    expect(rows.some((row) => row.textContent?.includes('已关闭'))).toBe(true)
  })

  it('展开某条才拉详情，消息按时间列出', async () => {
    renderPage()
    fireEvent.click(await screen.findByText('客户端连不上'))

    expect(getMyTicket).toHaveBeenCalledWith('ticket-1')
    expect(await screen.findByText('进服就掉了')).toBeTruthy()
    expect(screen.getByText('在看')).toBeTruthy()
  })

  it('可回复状态的工单给回复框和关闭按钮', async () => {
    renderPage()
    fireEvent.click(await screen.findByText('客户端连不上'))
    await screen.findByText('进服就掉了')

    expect(screen.getByPlaceholderText('接着说…')).toBeTruthy()
    expect(screen.getByRole('button', { name: '关闭这个工单' })).toBeTruthy()
  })

  it('已关闭的工单不给回复框，并说明原因', async () => {
    getMyTicket.mockImplementation(async () => closedTicket)
    renderPage()
    fireEvent.click(await screen.findByText('早年的问题'))

    expect(await screen.findByText(/已经已关闭，不能再回复了|不能再回复了/)).toBeTruthy()
    expect(screen.queryByPlaceholderText('接着说…')).toBeNull()
  })

  it('标题太短先拦住，不打接口', async () => {
    renderPage()
    await screen.findByText('客户端连不上')

    fireEvent.click(screen.getByRole('button', { name: '我要提一个' }))
    fireEvent.change(screen.getByPlaceholderText('一句话说清问题'), { target: { value: 'x' } })
    fireEvent.change(screen.getByPlaceholderText(/什么时候、哪个账号/), { target: { value: '正文' } })
    fireEvent.click(screen.getByRole('button', { name: '提交' }))

    expect(createMyTicket).not.toHaveBeenCalled()
    expect(screen.getByText('标题要 2–80 个字。')).toBeTruthy()
  })

  it('填对了就提交，并把表单收起来', async () => {
    renderPage()
    await screen.findByText('客户端连不上')

    fireEvent.click(screen.getByRole('button', { name: '我要提一个' }))
    fireEvent.change(screen.getByPlaceholderText('一句话说清问题'), { target: { value: '连不上服务器' } })
    fireEvent.change(screen.getByPlaceholderText(/什么时候、哪个账号/), { target: { value: '一直超时' } })
    fireEvent.click(screen.getByRole('button', { name: '提交' }))

    expect(createMyTicket).toHaveBeenCalledWith({ type: 'OTHER', title: '连不上服务器', body: '一直超时' })
    expect(await screen.findByText('提交好了，我们会尽快回。')).toBeTruthy()
  })

  it('没有工单时给空态，不摆空列表', async () => {
    getMyTickets.mockImplementation(async () => ({ items: [], page: 1, pageSize: 10, total: 0 }))
    renderPage()
    expect(await screen.findByText('还没提过工单')).toBeTruthy()
  })

  it('作者名用成员名录翻成真名，不甩 usr_ 长串', async () => {
    getMyTicket.mockImplementation(async (): Promise<AnyTicket> => ({
      ticketId: 'ticket-1', type: 'BUG_REPORT', title: '客户端连不上', status: 'WAITING_STAFF',
      createdAt: '2026-12-13T10:00:00Z',
      messages: [
        {
          messageId: 'm1', messageType: 'USER_REPLY', body: '进服就掉了',
          author: { userId: 'usr_abc123456-ddd', displayNameSnapshot: 'usr_abc123456-ddd' },
          createdAt: '2026-12-13T10:00:00Z',
        },
      ],
    }))

    renderPage()
    fireEvent.click(await screen.findByText('客户端连不上'))

    // 名录是异步拉的，等它落定再断言
    await waitFor(() => expect(screen.getByText('花蝉')).toBeTruthy())
    expect(screen.queryByText(/usr_abc123456/)).toBeNull()
  })
})
