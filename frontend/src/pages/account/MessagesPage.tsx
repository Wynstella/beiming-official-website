/**
 * 站内私信 — 左会话、右消息流。
 *
 * 5 秒轮询，页面隐藏（document.hidden）时暂停；不做 WebSocket、附件、撤回。
 * 对方昵称从成员名录取一次做映射，取不到就显示 userId 前缀，不编名字。
 */

import { useCallback, useEffect, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { useCurrentUser } from '../../hooks/useCurrentUser'
import { get } from '../../api/client'
import {
  getMessages, listConversations, markRead, openConversation, sendMessage, setBlocked,
} from '../../api/modules/messages'
import type { DmConversation, DmMessage } from '../../api/modules/messages'

const POLL_MS = 5000

/**
 * 成员名录一行。**注意 id 有两套**：
 * 私信会话给的是 `userId`（usr_ 主键），而公开成员列表历史上只给 `memberId`（mem_ 档案 id），
 * 于是名字映射永远落空、页面只能显示 `usr_a763` 这种截断串。
 * 2026-12-14 已在后端 `publicSummary` 补上 `userId`，这里优先用它。
 */
type MemberRow = { memberId?: string; userId?: string; displayName?: string; username?: string }

export function MessagesPage() {
  const currentUser = useCurrentUser()
  const [searchParams] = useSearchParams()
  const peerParam = searchParams.get('peer')
  const [conversations, setConversations] = useState<DmConversation[]>([])
  const [activeId, setActiveId] = useState<string | null>(null)
  const [messages, setMessages] = useState<DmMessage[]>([])
  const [names, setNames] = useState<Record<string, string>>({})
  const [draft, setDraft] = useState('')
  const [loading, setLoading] = useState(true)
  const [hint, setHint] = useState('')
  const bottomRef = useRef<HTMLDivElement | null>(null)

  const loadConversations = useCallback(async () => {
    try {
      const page = await listConversations()
      setConversations(page.items)
      setActiveId((current) => current ?? page.items[0]?.conversationId ?? null)
    } catch (error) {
      setHint(error instanceof Error ? error.message : '会话列表读取失败')
    } finally {
      setLoading(false)
    }
  }, [])

  // 从成员名录「发私信」过来会带 ?peer=<memberId>，先开会话再选中
  useEffect(() => {
    if (!peerParam) return
    let cancelled = false
    openConversation(peerParam)
      .then((opened) => { if (!cancelled) setActiveId(opened.conversationId) })
      .catch((error) => { if (!cancelled) setHint(error instanceof Error ? error.message : '开会话失败') })
      .finally(() => { if (!cancelled) void loadConversations() })
    return () => { cancelled = true }
  }, [peerParam, loadConversations])

  useEffect(() => {
    void loadConversations()
    get<{ items: MemberRow[] }>('/api/v1/profile/members', { params: { page: 1, pageSize: 100 } })
      .then((page) => {
        const map: Record<string, string> = {}
        for (const row of page.items) {
          const name = row.displayName ?? row.username
          // 两个 id 都登记一次：会话里的 peerUserId 是 usr_，别的页面传过来的可能是 mem_
          if (row.userId && name) map[row.userId] = name
          if (row.memberId && name) map[row.memberId] = name
        }
        setNames(map)
      })
      .catch(() => { /* 名录取不到就退回 userId 前缀 */ })
  }, [loadConversations])

  const loadMessages = useCallback(async (conversationId: string) => {
    try {
      const page = await getMessages(conversationId)
      setMessages(page.items)
    } catch (error) {
      setHint(error instanceof Error ? error.message : '消息读取失败')
    }
  }, [])

  useEffect(() => {
    if (!activeId) return
    void loadMessages(activeId)
  }, [activeId, loadMessages])

  // 轮询：页面隐藏时暂停
  useEffect(() => {
    const timer = window.setInterval(() => {
      if (document.hidden) return
      void loadConversations()
      if (activeId) void loadMessages(activeId)
    }, POLL_MS)
    return () => window.clearInterval(timer)
  }, [activeId, loadConversations, loadMessages])

  useEffect(() => {
    // jsdom 里没有 scrollIntoView，测试环境要能跑；浏览器里照常滚到底
    bottomRef.current?.scrollIntoView?.({ block: 'end' })
  }, [messages])

  const selectConversation = async (conversationId: string) => {
    setActiveId(conversationId)
    setHint('')
    try {
      await markRead(conversationId)
      await loadConversations()
    } catch { /* 已读失败不挡消息阅读 */ }
  }

  const submit = async () => {
    if (!activeId || draft.trim().length === 0) return
    setHint('')
    try {
      await sendMessage(activeId, draft.trim())
      setDraft('')
      await loadMessages(activeId)
      await loadConversations()
    } catch (error) {
      setHint(error instanceof Error ? error.message : '发送失败')
    }
  }

  const toggleBlock = async () => {
    if (!activeId) return
    const active = conversations.find((item) => item.conversationId === activeId)
    if (!active) return
    try {
      await setBlocked(activeId, !active.blockedByMe)
      await loadConversations()
    } catch (error) {
      setHint(error instanceof Error ? error.message : '操作失败')
    }
  }

  const active = conversations.find((item) => item.conversationId === activeId)
  const peerName = active?.peerDisplayName
    || (active?.peerUserId ? (names[active.peerUserId] ?? active.peerUserId.slice(0, 8)) : '成员')

  return (
    <PageLayout variant="account">
      <div className="mb-4 flex items-baseline justify-between">
        <h1 className="font-display text-xl text-indigo">私信</h1>
        <span className="text-xs text-text-muted">每 5 秒刷新一次，页面切走就暂停</span>
      </div>

      {hint && <p className="text-xs text-cinnabar mb-3">{hint}</p>}
      {loading && <LoadingState />}

      {!loading && conversations.length === 0 && (
        <EmptyState title="还没有会话" text="去成员名录找人，点「发私信」开一个。" />
      )}

      {conversations.length > 0 && (
        <div className="grid gap-4 md:grid-cols-[260px_1fr]">
          <aside className="panel-ink p-2 max-h-[560px] overflow-y-auto">
            {conversations.map((item) => {
              const name = item.peerDisplayName
                || (item.peerUserId ? (names[item.peerUserId] ?? item.peerUserId.slice(0, 8)) : '成员')
              return (
                <button
                  key={item.conversationId}
                  onClick={() => selectConversation(item.conversationId)}
                  className={`w-full text-left px-3 py-2 rounded-sm mb-1 ${item.conversationId === activeId ? 'bg-ink-600/30' : 'hover:bg-ink-600/20'}`}
                >
                  <div className="flex items-baseline justify-between gap-2">
                    <span className="text-sm text-text-primary truncate">{name}</span>
                    {item.unreadCount > 0 && (
                      <span className="text-xs text-cinnabar">{item.unreadCount}</span>
                    )}
                  </div>
                  <p className="text-xs text-text-muted truncate">{item.lastMessage?.body ?? '还没有消息'}</p>
                </button>
              )
            })}
          </aside>

          <section className="panel-ink p-3 flex flex-col max-h-[560px]">
            <div className="flex items-center justify-between mb-2 pb-2 border-b border-ink-600/30">
              <span className="text-sm text-text-primary">{peerName}</span>
              <button onClick={toggleBlock} className="text-xs text-text-muted hover:text-ochre">
                {active?.blockedByMe ? '解除屏蔽' : '屏蔽'}
              </button>
            </div>

            <div className="flex-1 overflow-y-auto space-y-2 pr-1">
              {messages.length === 0 && <p className="text-xs text-text-muted">还没有消息，说第一句吧。</p>}
              {messages.map((message) => {
                const mine = message.senderId === currentUser?.userId
                return (
                  <div key={message.messageId} className={`flex ${mine ? 'justify-end' : 'justify-start'}`}>
                    <div className={`max-w-[80%] px-3 py-1.5 rounded-md text-sm ${mine ? 'bg-indigo/20 text-text-primary' : 'bg-ink-600/25 text-text-secondary'}`}>
                      {message.body}
                    </div>
                  </div>
                )
              })}
              <div ref={bottomRef} />
            </div>

            <div className="mt-2 flex gap-2">
              <input
                value={draft}
                onChange={(event) => setDraft(event.target.value)}
                onKeyDown={(event) => { if (event.key === 'Enter' && !event.shiftKey) { event.preventDefault(); void submit() } }}
                placeholder={active?.blockedByMe ? '你已屏蔽这段会话' : '写点什么，Enter 发送'}
                className="flex-1 px-3 py-1.5 text-sm bg-surface border border-ink-600/40 rounded-md"
              />
              <button onClick={submit} className="btn-ink text-sm px-4 py-1.5">发送</button>
            </div>
            {active?.blockedByPeer && <p className="text-xs text-cinnabar mt-1">对方已屏蔽你，消息发不出去。</p>}
          </section>
        </div>
      )}

      <p className="text-xs text-text-muted mt-4">
        找人：<Link to="/members" className="underline hover:text-indigo">成员名录</Link>
      </p>
    </PageLayout>
  )
}
