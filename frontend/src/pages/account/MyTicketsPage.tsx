/**
 * 我的工单 — 列表 / 详情 / 回复 / 关闭
 *
 * 接口（2026-12-14 核对源码，全部已存在，属零后端改动）：
 *   GET    /community/me/tickets?page&pageSize&status
 *   POST   /community/me/tickets            { type, title, body }  → 201
 *   GET    /community/me/tickets/{id}
 *   PATCH  /community/me/tickets/{id}       { body }（追加回复）
 *   POST   /community/me/tickets/{id}/close
 *
 * 关键约束（照后端 CommunityModule 抄的，别自己放宽）：
 * - 后端只给 `ticketView(ticket, false)`，INTERNAL_NOTE 类型的内部备注不会下发，所以前端不需要过滤。
 * - 追加回复只允许 OPEN / WAITING_STAFF / WAITING_USER，其余状态返回 409/49015。
 * - 资料未确认（PENDING_PROFILE）的账号只能提 ACCOUNT_ISSUE / WHITELIST_ISSUE / RESOURCE_ISSUE，否则 409/49022。
 * - title 2–80 字、body 1–10000 字，超了后端 400，前端先挡一道省一次往返。
 */

import { useCallback, useEffect, useState } from 'react'
import { ChevronDown, ChevronUp, LifeBuoy, Send } from 'lucide-react'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { Pagination } from '../../components/data-display/Pagination'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { closeMyTicket, createMyTicket, getMyTicket, getMyTickets, replyMyTicket } from '../../api/modules/community'
import { get } from '../../api/client'
import { describeApiError } from '../../api/errorMessages'
import { ApiError, type PageResult } from '../../types/api'

/** describeApiError 收的是 (code, message)；直接把 err 对象塞进去会变成「错误码 undefined」。 */
function ticketErrorText(err: unknown, fallback: string): string {
  if (err instanceof ApiError) return describeApiError(err.code, err.message)
  if (err && typeof err === 'object' && 'message' in err) {
    return String((err as { message?: unknown }).message ?? fallback) || fallback
  }
  return fallback
}

const PAGE_SIZE = 10

const TYPE_LABEL: Record<string, string> = {
  BAN_APPEAL: '封禁申诉',
  WHITELIST_ISSUE: '白名单问题',
  ACCOUNT_ISSUE: '账号问题',
  RESOURCE_ISSUE: '资源问题',
  BUG_REPORT: 'Bug 反馈',
  CONTENT_DISPUTE: '内容争议',
  OTHER: '其他',
}

const STATUS_LABEL: Record<string, string> = {
  OPEN: '待处理',
  WAITING_STAFF: '等我们回',
  WAITING_USER: '等你回',
  RESOLVED: '已解决',
  CLOSED: '已关闭',
  ARCHIVED: '已归档',
}

/** 能继续追加回复的状态，与后端 `appendTicket` 的白名单一致。 */
const REPLYABLE = new Set(['OPEN', 'WAITING_STAFF', 'WAITING_USER'])

const STATUS_TONE: Record<string, string> = {
  OPEN: 'text-ochre border-ochre/40 bg-ochre/10',
  WAITING_STAFF: 'text-ochre border-ochre/40 bg-ochre/10',
  WAITING_USER: 'text-indigo border-indigo/40 bg-indigo/10',
  RESOLVED: 'text-emerald-700 border-emerald-600/40 bg-emerald-600/10',
  CLOSED: 'text-text-faint border-rim bg-surface-light',
  ARCHIVED: 'text-text-faint border-rim bg-surface-light',
}

interface TicketMessage {
  messageId: string
  messageType?: string
  body?: string
  /**
   * 后端 `author(actor, false)` 给的键是 `userId` + `displayNameSnapshot`（不是 displayName）。
   * 两个都留着当兜底：displayName 是给历史数据用的，别删。
   */
  author?: { userId?: string; displayNameSnapshot?: string; displayName?: string } | string
  createdAt?: string
}

interface Ticket {
  ticketId: string
  type?: string
  title?: string
  status?: string
  priority?: string
  messages?: TicketMessage[]
  lastReplyAt?: string
  resolvedAt?: string
  closedAt?: string
  createdAt?: string
}

/**
 * 作者名。后端 ticketView 给的是 `author(actor, false)`，displayName 可能为空，
 * 此时只剩一长串 `usr_xxx`。直接甩出来在页面上很难看，所以退化成短标识。
 */
function authorName(author: TicketMessage['author'], names: Record<string, string>) {
  if (!author) return '某人'
  if (typeof author === 'string') return names[author] ?? author
  // 快照名优先；快照为空或还是 usr_ 长串时，用名录里的真名兜底
  const snapshot = author.displayNameSnapshot || author.displayName
  if (snapshot && !snapshot.startsWith('usr_')) return snapshot
  if (author.userId) return names[author.userId] ?? snapshot ?? `${author.userId.slice(0, 12)}…`
  return snapshot ?? '某人'
}

export function MyTicketsPage() {
  const [tickets, setTickets] = useState<Ticket[]>([])
  const [total, setTotal] = useState(0)
  const [page, setPage] = useState(1)
  const [statusFilter, setStatusFilter] = useState('')
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  /** 成员名录 id → 名字。工单作者只给 `author.userId`（usr_），不查名字就只能显示长串。 */
  const [names, setNames] = useState<Record<string, string>>({})
  const [expandedId, setExpandedId] = useState('')
  const [detail, setDetail] = useState<Ticket | null>(null)
  const [detailLoading, setDetailLoading] = useState(false)

  const [creating, setCreating] = useState(false)
  const [formType, setFormType] = useState('OTHER')
  const [formTitle, setFormTitle] = useState('')
  const [formBody, setFormBody] = useState('')
  const [submitting, setSubmitting] = useState(false)

  const [replyBody, setReplyBody] = useState('')
  const [replying, setReplying] = useState(false)

  const load = useCallback(() => {
    let alive = true
    setLoading(true)
    setError('')
    const params: Record<string, string | number> = { page, pageSize: PAGE_SIZE }
    if (statusFilter) params.status = statusFilter
    getMyTickets(params as never)
      .then((raw) => {
        if (!alive) return
        const pageData = raw as PageResult<Ticket>
        setTickets(pageData?.items ?? [])
        setTotal(pageData?.total ?? 0)
      })
      .catch((err) => {
        if (alive) setError(ticketErrorText(err, '工单列表暂时取不到。'))
      })
      .finally(() => {
        if (alive) setLoading(false)
      })
    return () => {
      alive = false
    }
  }, [page, statusFilter])

  useEffect(() => load(), [load])

  // 名字映射：一次拉名录，两个 id 都登记（会话/工单给 usr_，别处可能给 mem_）
  useEffect(() => {
    get<{ items: Array<{ memberId?: string; userId?: string; displayName?: string; username?: string }> }>(
      '/api/v1/profile/members',
      { params: { page: 1, pageSize: 100 } },
    )
      .then((page) => {
        const map: Record<string, string> = {}
        for (const row of page.items ?? []) {
          const name = row.displayName ?? row.username
          if (!name) continue
          if (row.userId) map[row.userId] = name
          if (row.memberId) map[row.memberId] = name
        }
        setNames(map)
      })
      .catch(() => {
        // 拿不到名录不影响看工单，名字退化成短标识即可
      })
  }, [])

  const openDetail = (ticketId: string) => {
    if (expandedId === ticketId) {
      setExpandedId('')
      setDetail(null)
      return
    }
    setExpandedId(ticketId)
    setDetail(null)
    setReplyBody('')
    setDetailLoading(true)
    getMyTicket(ticketId)
      .then((raw) => setDetail(raw as Ticket))
      .catch(() => setNotice('这条工单的详情没取到，稍后再试。'))
      .finally(() => setDetailLoading(false))
  }

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault()
    if (submitting) return
    const title = formTitle.trim()
    const body = formBody.trim()
    if (title.length < 2 || title.length > 80) {
      setNotice('标题要 2–80 个字。')
      return
    }
    if (body.length < 1 || body.length > 10000) {
      setNotice('正文写 1–10000 个字。')
      return
    }
    setSubmitting(true)
    setNotice('')
    try {
      await createMyTicket({ type: formType, title, body })
      setFormTitle('')
      setFormBody('')
      setFormType('OTHER')
      setCreating(false)
      setNotice('提交好了，我们会尽快回。')
      setPage(1)
      load()
    } catch (err) {
      setNotice(ticketErrorText(err, '提交失败，稍后再试。'))
    } finally {
      setSubmitting(false)
    }
  }

  const handleReply = async (ticketId: string) => {
    const body = replyBody.trim()
    if (!body || replying) return
    if (body.length > 10000) {
      setNotice('回复最多 10000 字。')
      return
    }
    setReplying(true)
    setNotice('')
    try {
      await replyMyTicket(ticketId, { body })
      setReplyBody('')
      const fresh = (await getMyTicket(ticketId)) as Ticket
      setDetail(fresh)
      load()
    } catch (err) {
      setNotice(ticketErrorText(err, '回复没发出去，稍后再试。'))
    } finally {
      setReplying(false)
    }
  }

  const handleClose = async (ticketId: string) => {
    try {
      await closeMyTicket(ticketId, { reason: 'USER_CLOSED' })
      setNotice('已关闭。')
      const fresh = (await getMyTicket(ticketId)) as Ticket
      setDetail(fresh)
      load()
    } catch (err) {
      setNotice(ticketErrorText(err, '关闭失败，稍后再试。'))
    }
  }

  return (
    <PageLayout>
      <header className="mb-6">
        <div className="flex items-center gap-3">
          <Seal text="单" />
          <h1 className="font-display text-2xl text-text-primary">我的工单</h1>
        </div>
        <InkStroke className="my-4" />
        <p className="max-w-2xl text-sm leading-relaxed text-text-muted">
          封禁申诉、白名单问题、Bug 反馈都走这里。提交后能看到处理进度，也可以接着回话。
        </p>
      </header>

      {notice && (
        <p role="status" className="mb-4 rounded-md border border-indigo/30 bg-indigo/5 px-3 py-2 text-[12.5px] text-indigo">
          {notice}
        </p>
      )}

      {/* 新建 */}
      <section className="panel-ink mb-6 p-4">
        <div className="flex items-center justify-between">
          <h2 className="flex items-center gap-2 font-display text-sm text-ochre">
            <LifeBuoy size={15} /> 新建工单
          </h2>
          <button
            type="button"
            onClick={() => setCreating((v) => !v)}
            className="rounded-md border border-rim px-3 py-1 text-[12.5px] text-text-muted hover:border-ochre/50 hover:text-ochre"
          >
            {creating ? '收起' : '我要提一个'}
          </button>
        </div>

        {creating && (
          <form onSubmit={handleCreate} className="mt-4 space-y-3">
            <div className="grid gap-3 sm:grid-cols-[160px_minmax(0,1fr)]">
              <label className="block text-[12.5px] text-text-muted">
                类型
                <select
                  value={formType}
                  onChange={(e) => setFormType(e.target.value)}
                  className="mt-1 w-full rounded-md border border-rim bg-surface-light px-2 py-1.5 text-[13px] text-text-primary"
                >
                  {Object.entries(TYPE_LABEL).map(([value, label]) => (
                    <option key={value} value={value}>{label}</option>
                  ))}
                </select>
              </label>
              <label className="block text-[12.5px] text-text-muted">
                标题
                <input
                  value={formTitle}
                  onChange={(e) => setFormTitle(e.target.value)}
                  maxLength={80}
                  placeholder="一句话说清问题"
                  className="mt-1 w-full rounded-md border border-rim bg-surface-light px-2 py-1.5 text-[13px] text-text-primary"
                />
              </label>
            </div>
            <label className="block text-[12.5px] text-text-muted">
              具体说明
              <textarea
                value={formBody}
                onChange={(e) => setFormBody(e.target.value)}
                rows={4}
                maxLength={10000}
                placeholder="什么时候、哪个账号、发生了什么，越具体越好。"
                className="mt-1 w-full rounded-md border border-rim bg-surface-light px-2 py-1.5 text-[13px] leading-relaxed text-text-primary"
              />
            </label>
            <div className="flex items-center gap-3">
              <button
                type="submit"
                disabled={submitting}
                className="rounded-md bg-indigo px-4 py-1.5 text-[13px] text-white disabled:opacity-60"
              >
                {submitting ? '提交中…' : '提交'}
              </button>
              <span className="text-[11.5px] text-text-faint">
                {formTitle.trim().length}/80 · {formBody.trim().length}/10000
              </span>
            </div>
          </form>
        )}
      </section>

      {/* 筛选 */}
      <div className="mb-4 flex flex-wrap gap-2">
        <button
          type="button"
          onClick={() => { setStatusFilter(''); setPage(1) }}
          className={`rounded-full border px-3 py-1 text-[12.5px] ${statusFilter === '' ? 'border-indigo bg-indigo text-white' : 'border-rim text-text-muted hover:border-indigo/50'}`}
        >
          全部
        </button>
        {['OPEN', 'WAITING_USER', 'RESOLVED', 'CLOSED'].map((status) => (
          <button
            key={status}
            type="button"
            onClick={() => { setStatusFilter(status); setPage(1) }}
            className={`rounded-full border px-3 py-1 text-[12.5px] ${statusFilter === status ? 'border-indigo bg-indigo text-white' : 'border-rim text-text-muted hover:border-indigo/50'}`}
          >
            {STATUS_LABEL[status]}
          </button>
        ))}
      </div>

      {loading ? (
        <LoadingState text="正在读工单…" />
      ) : error ? (
        <ErrorState message={error} onRetry={load} />
      ) : tickets.length === 0 ? (
        <EmptyState
          title={statusFilter ? '没有这个状态的工单' : '还没提过工单'}
          text={statusFilter ? '换个筛选看看。' : '遇到问题就在上面提一个，我们会看到。'}
        />
      ) : (
        <>
          <ul className="divide-y divide-ink-600/20">
            {tickets.map((ticket) => {
              const open = expandedId === ticket.ticketId
              const status = ticket.status ?? 'OPEN'
              return (
                <li key={ticket.ticketId} className="py-3">
                  <button
                    type="button"
                    onClick={() => openDetail(ticket.ticketId)}
                    className="flex w-full items-start gap-3 text-left"
                  >
                    <div className="min-w-0 flex-1">
                      <div className="flex flex-wrap items-baseline gap-2">
                        <span className="truncate text-[14.5px] font-medium text-text-primary">
                          {ticket.title || ticket.ticketId}
                        </span>
                        <span className={`rounded border px-1.5 py-0.5 text-[11px] ${STATUS_TONE[status] ?? STATUS_TONE.OPEN}`}>
                          {STATUS_LABEL[status] ?? status}
                        </span>
                        <span className="text-[11px] text-text-faint">
                          {TYPE_LABEL[ticket.type ?? ''] ?? ticket.type ?? ''}
                        </span>
                      </div>
                      <div className="mt-1 text-[11.5px] text-text-faint">
                        {ticket.createdAt && <span>提交于 <TimeDisplay iso={ticket.createdAt} /></span>}
                        {ticket.lastReplyAt && <span className="ml-3">最近回复 <TimeDisplay iso={ticket.lastReplyAt} /></span>}
                      </div>
                    </div>
                    {open ? <ChevronUp size={15} className="mt-1 shrink-0 text-text-faint" /> : <ChevronDown size={15} className="mt-1 shrink-0 text-text-faint" />}
                  </button>

                  {open && (
                    <div className="mt-3 rounded-md border border-rim bg-surface-light/60 p-3">
                      {detailLoading ? (
                        <p className="text-[12.5px] text-text-faint">正在读详情…</p>
                      ) : detail ? (
                        <>
                          <ul className="space-y-2.5">
                            {(detail.messages ?? []).map((message) => (
                              <li key={message.messageId} className="text-[13px]">
                                <div className="flex items-baseline gap-2">
                                  <span className="font-medium text-text-primary">{authorName(message.author, names)}</span>
                                  {message.createdAt && (
                                    <span className="text-[11px] text-text-faint"><TimeDisplay iso={message.createdAt} /></span>
                                  )}
                                </div>
                                <p className="mt-0.5 whitespace-pre-wrap leading-relaxed text-text-muted">{message.body}</p>
                              </li>
                            ))}
                          </ul>

                          {REPLYABLE.has(detail.status ?? '') ? (
                            <div className="mt-3 border-t border-rim pt-3">
                              <textarea
                                value={replyBody}
                                onChange={(e) => setReplyBody(e.target.value)}
                                rows={3}
                                maxLength={10000}
                                placeholder="接着说…"
                                className="w-full rounded-md border border-rim bg-white/70 px-2 py-1.5 text-[13px] leading-relaxed text-text-primary"
                              />
                              <div className="mt-2 flex items-center gap-2">
                                <button
                                  type="button"
                                  disabled={replying || !replyBody.trim()}
                                  onClick={() => void handleReply(ticket.ticketId)}
                                  className="inline-flex items-center gap-1.5 rounded-md bg-indigo px-3 py-1.5 text-[12.5px] text-white disabled:opacity-50"
                                >
                                  <Send size={13} /> {replying ? '发送中…' : '发送'}
                                </button>
                                <button
                                  type="button"
                                  onClick={() => void handleClose(ticket.ticketId)}
                                  className="rounded-md border border-rim px-3 py-1.5 text-[12.5px] text-text-muted hover:border-cinnabar/50 hover:text-cinnabar"
                                >
                                  关闭这个工单
                                </button>
                              </div>
                            </div>
                          ) : (
                            <p className="mt-3 border-t border-rim pt-3 text-[12px] text-text-faint">
                              这个工单已经{STATUS_LABEL[detail.status ?? ''] ?? '结束'}，不能再回复了。还有问题就新提一个。
                            </p>
                          )}
                        </>
                      ) : (
                        <p className="text-[12.5px] text-text-faint">详情暂时打不开。</p>
                      )}
                    </div>
                  )}
                </li>
              )
            })}
          </ul>

          {total > PAGE_SIZE && (
            <div className="mt-4">
              <Pagination page={page} pageSize={PAGE_SIZE} total={total} onChange={setPage} />
            </div>
          )}
        </>
      )}
    </PageLayout>
  )
}
