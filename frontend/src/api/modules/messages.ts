/**
 * 站内私信 API — 与 docs/api-reference.md「站内私信（/messages）」一一对应。
 * 前端 5 秒轮询，页面隐藏时暂停；不做 WebSocket。
 */

import { get, post } from '../client'

export type DmMessage = {
  messageId: string
  conversationId: string
  senderId: string
  body: string
  createdAt: string
}

export type DmConversation = {
  conversationId: string
  peerUserId: string | null
  /**
   * 对方的显示名，后端已拼好（2026-12-14）。
   * 别指望前端自己翻：公开成员名录按隐私契约不下发 `userId`，拿 `usr_` 是查不到人的。
   * 可能为 null（对方还没建档），此时页面做短标识兜底。
   */
  peerDisplayName?: string | null
  lastMessage: DmMessage | null
  unreadCount: number
  blockedByMe: boolean
  blockedByPeer: boolean
  lastMessageAt: string | null
}

export const listConversations = () =>
  get<{ items: DmConversation[]; total: number }>('/api/v1/messages/conversations')

export const openConversation = (targetUserId: string) =>
  post<{ conversationId: string; created: boolean }>('/api/v1/messages/conversations', { targetUserId })

export const getMessages = (conversationId: string, page = 1, pageSize = 50) =>
  get<{ items: DmMessage[]; page: number; pageSize: number; total: number }>(
    `/api/v1/messages/conversations/${encodeURIComponent(conversationId)}/messages`,
    { params: { page, pageSize } },
  )

export const sendMessage = (conversationId: string, body: string) =>
  post<DmMessage>(`/api/v1/messages/conversations/${encodeURIComponent(conversationId)}/messages`, { body })

export const markRead = (conversationId: string) =>
  post<{ conversationId: string; unreadCount: number }>(
    `/api/v1/messages/conversations/${encodeURIComponent(conversationId)}/read`,
    {},
  )

export const setBlocked = (conversationId: string, blocked: boolean) =>
  post<{ conversationId: string; blocked: boolean }>(
    `/api/v1/messages/conversations/${encodeURIComponent(conversationId)}/block`,
    { blocked },
  )

export const getUnreadCount = () => get<{ count: number }>('/api/v1/messages/unread-count')
