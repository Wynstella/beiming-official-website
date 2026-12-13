/** 私信页：空态、会话渲染、Enter 发送。 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

import type { DmConversation, DmMessage } from '../../api/modules/messages'

const conversation: DmConversation = {
  conversationId: 'conv-1',
  peerUserId: 'usr_peer',
  lastMessage: { messageId: 'm-1', conversationId: 'conv-1', senderId: 'usr_peer', body: '在吗', createdAt: '2026-12-13T08:00:00Z' },
  unreadCount: 2,
  blockedByMe: false,
  blockedByPeer: false,
  lastMessageAt: '2026-12-13T08:00:00Z',
}

const message: DmMessage = { messageId: 'm-1', conversationId: 'conv-1', senderId: 'usr_peer', body: '在吗', createdAt: '2026-12-13T08:00:00Z' }

const mocks = vi.hoisted(() => ({
  listConversations: vi.fn(),
  getMessages: vi.fn(),
  sendMessage: vi.fn(),
  markRead: vi.fn(),
  setBlocked: vi.fn(),
  get: vi.fn(),
}))

vi.mock('../../api/modules/messages', () => ({
  listConversations: mocks.listConversations,
  getMessages: mocks.getMessages,
  sendMessage: mocks.sendMessage,
  markRead: mocks.markRead,
  setBlocked: mocks.setBlocked,
  getUnreadCount: async () => ({ count: 2 }),
}))

vi.mock('../../api/client', () => ({ get: mocks.get }))

vi.mock('../../hooks/useCurrentUser', () => ({
  useCurrentUser: () => ({ userId: 'usr_me', username: 'owner' }),
}))

import { MessagesPage } from './MessagesPage'

function renderPage() {
  return render(<MemoryRouter><MessagesPage /></MemoryRouter>)
}

describe('MessagesPage 私信', () => {
  beforeEach(() => {
    cleanup()
    mocks.listConversations.mockReset().mockResolvedValue({ items: [conversation], total: 1 })
    mocks.getMessages.mockReset().mockResolvedValue({ items: [message], page: 1, pageSize: 50, total: 1 })
    mocks.sendMessage.mockReset().mockResolvedValue(message)
    mocks.markRead.mockReset().mockResolvedValue({ conversationId: 'conv-1', unreadCount: 0 })
    mocks.setBlocked.mockReset().mockResolvedValue({ conversationId: 'conv-1', blocked: true })
    mocks.get.mockReset().mockResolvedValue({ items: [{ memberId: 'usr_peer', displayName: '橙子' }] })
  })

  it('渲染会话与消息，显示对方昵称与未读数', async () => {
    renderPage()

    await waitFor(() => expect(screen.getAllByText('橙子').length).toBeGreaterThan(0))
    expect(screen.getAllByText('在吗').length).toBeGreaterThan(0)
    expect(screen.getByText('2')).toBeInTheDocument()
  })

  it('没会话时给空态与去成员名录的入口', async () => {
    mocks.listConversations.mockResolvedValue({ items: [], total: 0 })
    renderPage()

    await waitFor(() => expect(screen.getByText('还没有会话')).toBeInTheDocument())
    expect(screen.getByRole('link', { name: '成员名录' })).toHaveAttribute('href', '/members')
  })

  it('Enter 发送调用发送接口', async () => {
    renderPage()
    const input = await screen.findByPlaceholderText(/写点什么/)
    fireEvent.change(input, { target: { value: '在的' } })
    fireEvent.keyDown(input, { key: 'Enter' })

    await waitFor(() => expect(mocks.sendMessage).toHaveBeenCalledWith('conv-1', '在的'))
  })
})
