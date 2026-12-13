/**
 * 消息中心（收件箱）—— 左文件夹 / 中列表 / 右正文。
 *
 * 后端 `GET /notifications/me` 默认不返回已归档与已过期通知，状态用
 * `UNREAD|READ|ARCHIVED` 表达（已由 account.ts 归一成 read/archived 布尔）。
 * 未登录或 token 失效返回 401/41000：这里给登录引导，不冒充「暂无通知」。
 *
 * 为什么是邮箱三栏而不是列表：指南投稿、社区举报、白名单、考勤都往这里投，
 * 平铺一张长表分不清「哪条要处理」，也看不出正文。左栏按 sourceModule 分文件夹，
 * 右栏读全文，处理动作贴着正文放。
 */
import { useEffect, useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import { Bell, Check, Archive, Inbox } from 'lucide-react'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { Pagination } from '../../components/data-display/Pagination'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { useRequest } from '../../hooks/useRequest'
import { usePagination } from '../../hooks/usePagination'
import {
  archiveNotification,
  getMyNotifications,
  getUnreadCount,
  markAllNotificationsRead,
  markNotificationRead,
} from '../../api/modules/account'
import { describeApiError } from '../../api/errorMessages'
import { ROUTES } from '../../constants/routes'
import { useNotifyStore } from '../../notify/notifyStore'
import type { NotificationSummary } from '../../types/domain'
import type { PageResult } from '../../types/api'
import { NotificationPreferenceDrawer } from '../../components/notification/PreferenceDrawer'

const TYPE_LABEL: Record<string, string> = {
  SYSTEM: '系统',
  AUDIT: '审计',
  WHITELIST: '白名单',
  EXAM: '考核',
  CONTENT: '内容',
  RESOURCE: '资源',
  ATTENDANCE: '考勤',
  COMMUNITY: '社区',
  ACTIVITY: '活动',
  OPS: '运维',
}

/** sourceModule → 中文。后端新增模块时补一行，没补的直接显示原值。 */
const MODULE_LABEL: Record<string, string> = {
  GUIDE: '指南',
  COMMUNITY: '社区',
  CALENDAR: '日历',
  CONTENT: '内容',
  RESOURCE: '资源',
  ACTIVITY: '活动',
  EXAM: '考核',
  WHITELIST: '白名单',
  ATTENDANCE: '考勤',
  OPS: '运维',
  PROFILE: '成员档案',
  NOTIFICATION: '系统',
}

const RISK_LABEL: Record<string, string> = { LOW: '低', MEDIUM: '中', HIGH: '高', CRITICAL: '严重' }

/**
 * 列表里的时间要短。`TimeDisplay` 给的是完整「2026-12-12 22:22」，
 * 在中栏那一行里会把标题挤成一个省略号 —— 邮箱都只写「22:22」或「12/12」。
 */
function shortTime(iso: string): string {
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return ''
  const now = new Date()
  if (date.toDateString() === now.toDateString()) {
    return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
  }
  if (date.getFullYear() === now.getFullYear()) {
    return `${date.getMonth() + 1}/${date.getDate()}`
  }
  return `${String(date.getFullYear()).slice(2)}/${date.getMonth() + 1}/${date.getDate()}`
}

function isLoginError(code?: number) {
  return code === 41000 || code === 41001 || code === 41003
}

export function NotificationPage() {
  const { page, pageSize, goTo, reset } = usePagination({ defaultPageSize: 20 })
  const { data, loading, error, run, reset: resetRequest } =
    useRequest<PageResult<NotificationSummary>>()
  const { data: unread, run: runUnread } = useRequest<{ unreadCount: number }>()
  const [status, setStatus] = useState('')
  const [type, setType] = useState('')
  const [sourceModule, setSourceModule] = useState('')
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [preferencesOpen, setPreferencesOpen] = useState(false)
  const [busyId, setBusyId] = useState<string | null>(null)
  const [actionError, setActionError] = useState<string | null>(null)

  useEffect(() => {
    runUnread(() => getUnreadCount())
  }, [runUnread])

  /**
   * 未读数同步到公共 store：侧栏「通知」徽标读的是那一份。
   * 这里读、那里显示 —— 各存一份迟早对不上（读完一条侧栏还挂着旧数字）。
   */
  const setUnread = useNotifyStore((state) => state.setUnread)
  useEffect(() => {
    if (typeof unread?.unreadCount === 'number') setUnread(unread.unreadCount)
  }, [unread, setUnread])

  const query = () =>
    getMyNotifications({
      page,
      pageSize,
      status: status || undefined,
      type: type || undefined,
      sourceModule: sourceModule || undefined,
    })

  useEffect(() => {
    run(() => query())
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [run, page, pageSize, status, type, sourceModule])

  const items = data?.items ?? []

  /** 当前选中的那封。列表刷新后如果它没了（归档/翻页），退回第一条。 */
  const selected = useMemo(() => {
    if (selectedId) {
      const hit = items.find((item) => item.notificationId === selectedId)
      if (hit) return hit
    }
    return items[0] ?? null
  }, [items, selectedId])

  const refreshUnread = () => runUnread(() => getUnreadCount())

  const refresh = () => {
    run(() => query())
    refreshUnread()
  }

  const handleMarkRead = async (notification: NotificationSummary) => {
    setBusyId(notification.notificationId)
    setActionError(null)
    try {
      await markNotificationRead(notification.notificationId)
      // 页面上读过了，右上角那张卡还挂着就是两份状态
      useNotifyStore.getState().dismissNotice(notification.notificationId)
      refresh()
    } catch (e) {
      const apiError = e as { code?: number; message?: string }
      setActionError(
        apiError?.code === 43311
          ? '这条通知已经归档，不能再标记为已读。'
          : apiError?.code != null
            ? describeApiError(apiError.code, apiError.message)
            : '操作失败，请稍后重试。',
      )
    } finally {
      setBusyId(null)
    }
  }

  const handleArchive = async (notification: NotificationSummary) => {
    setBusyId(notification.notificationId)
    setActionError(null)
    try {
      await archiveNotification(notification.notificationId)
      setSelectedId(null)
      refresh()
    } catch (e) {
      const apiError = e as { code?: number; message?: string }
      setActionError(
        apiError?.code != null
          ? describeApiError(apiError.code, apiError.message)
          : '归档失败，请稍后重试。',
      )
    } finally {
      setBusyId(null)
    }
  }

  const handleMarkAll = async () => {
    setBusyId('__all__')
    setActionError(null)
    try {
      await markAllNotificationsRead()
      useNotifyStore.getState().clearNotices()
      reset()
      refresh()
    } catch (e) {
      const apiError = e as { code?: number; message?: string }
      setActionError(
        apiError?.code != null
          ? describeApiError(apiError.code, apiError.message)
          : '全部标记已读失败，请稍后重试。',
      )
    } finally {
      setBusyId(null)
    }
  }

  /** 点列表里的一封：选中，未读就顺手标掉。标已读失败不挡住阅读。 */
  const open = (notification: NotificationSummary) => {
    setSelectedId(notification.notificationId)
    if (!notification.read) void handleMarkRead(notification)
  }

  const loginRequired = error ? isLoginError(error.code) : false
  const filtered = Boolean(status || type || sourceModule)
  const unreadCount = unread?.unreadCount ?? 0

  /** 左栏文件夹：固定几个快捷入口 + 出现过的模块（按当前页推断，够用且不额外请求）。 */
  const moduleFolders = useMemo(() => {
    const seen = new Set<string>()
    for (const item of items) {
      if (item.sourceModule) seen.add(item.sourceModule)
    }
    return Array.from(seen)
  }, [items])

  return (
    <PageLayout variant="account">
      <div className="mb-5">
        <div className="flex items-center justify-between gap-3 mb-2 flex-wrap">
          <div className="flex items-center gap-3">
            <Seal text="消" />
            <h1 className="font-display text-2xl text-indigo">消息中心</h1>
            {unreadCount > 0 && (
              <span className="text-[11px] px-2 py-0.5 bg-cinnabar/15 text-cinnabar border border-cinnabar/40">
                {unreadCount} 条未读
              </span>
            )}
          </div>
          <div className="flex items-center gap-2">
            <button
              onClick={() => setPreferencesOpen(true)}
              className="btn-ink-ghost text-xs"
            >
              通知设置
            </button>
            <button
              onClick={handleMarkAll}
              disabled={busyId === '__all__' || unreadCount === 0}
              className="btn-ink-ghost text-xs disabled:opacity-40"
            >
              全部标记已读
            </button>
          </div>
        </div>
        <InkStroke />
      </div>

      {actionError && <p className="text-xs text-cinnabar mb-3">{actionError}</p>}

      {loading && <LoadingState />}

      {!loading && loginRequired && (
        <div className="panel-ink p-5 text-center">
          <p className="text-sm text-text-secondary">登录后才能查看你的站内通知。</p>
          <Link
            to={`${ROUTES.LOGIN}?next=${encodeURIComponent(ROUTES.NOTIFICATIONS)}`}
            className="btn-ink text-xs px-4 py-1.5 mt-3 inline-block"
          >
            去登录
          </Link>
        </div>
      )}

      {!loading && error && !loginRequired && (
        <ErrorState
          message={
            error.code < 0
              ? '网络异常，请检查连接后重试'
              : describeApiError(error.code, error.message)
          }
          onRetry={() => {
            resetRequest()
            refresh()
          }}
        />
      )}

      {!loading && !error && (
        <div className="grid gap-5 lg:grid-cols-[150px_minmax(0,1fr)_minmax(0,1.15fr)]">
          {/* 左：文件夹 */}
          <nav className="space-y-0.5" aria-label="消息文件夹">
            <button
              onClick={() => {
                setStatus('')
                setSourceModule('')
                reset()
              }}
              className={`flex w-full items-center justify-between px-2.5 py-1.5 text-left text-[13px] transition-colors ${
                !status && !sourceModule ? 'bg-indigo/10 text-indigo' : 'text-text-secondary hover:bg-surface-light'
              }`}
            >
              <span className="flex items-center gap-1.5">
                <Inbox size={13} /> 收件箱
              </span>
            </button>
            <button
              onClick={() => {
                setStatus('UNREAD')
                setSourceModule('')
                reset()
              }}
              className={`flex w-full items-center justify-between px-2.5 py-1.5 text-left text-[13px] transition-colors ${
                status === 'UNREAD' ? 'bg-indigo/10 text-indigo' : 'text-text-secondary hover:bg-surface-light'
              }`}
            >
              <span>未读</span>
              {unreadCount > 0 && (
                <span className="bg-cinnabar px-1.5 text-[10.5px] leading-[16px] text-white">{unreadCount}</span>
              )}
            </button>
            <button
              onClick={() => {
                setStatus('ARCHIVED')
                setSourceModule('')
                reset()
              }}
              className={`flex w-full items-center justify-between px-2.5 py-1.5 text-left text-[13px] transition-colors ${
                status === 'ARCHIVED' ? 'bg-indigo/10 text-indigo' : 'text-text-secondary hover:bg-surface-light'
              }`}
            >
              <span className="flex items-center gap-1.5">
                <Archive size={13} /> 已归档
              </span>
            </button>

            {moduleFolders.length > 0 && (
              <>
                <p className="px-2.5 pt-3 pb-1 text-[10.5px] tracking-[0.14em] text-text-muted">按来源</p>
                {moduleFolders.map((module) => (
                  <button
                    key={module}
                    onClick={() => {
                      setSourceModule(module)
                      setStatus('')
                      reset()
                    }}
                    className={`block w-full px-2.5 py-1.5 text-left text-[13px] transition-colors ${
                      sourceModule === module
                        ? 'bg-indigo/10 text-indigo'
                        : 'text-text-secondary hover:bg-surface-light'
                    }`}
                  >
                    {MODULE_LABEL[module] ?? module}
                  </button>
                ))}
              </>
            )}

            <p className="px-2.5 pt-3 pb-1 text-[10.5px] tracking-[0.14em] text-text-muted">按类型</p>
            <select
              value={type}
              onChange={(event) => {
                setType(event.target.value)
                reset()
              }}
              aria-label="按类型筛选"
              className="w-full bg-surface border border-rim text-text-primary px-2 py-1.5 text-xs outline-none focus:border-indigo"
            >
              <option value="">全部类型</option>
              {Object.entries(TYPE_LABEL).map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </select>

            {filtered && (
              <button
                onClick={() => {
                  setStatus('')
                  setType('')
                  setSourceModule('')
                  reset()
                }}
                className="px-2.5 pt-2 text-left text-[11.5px] text-ochre hover:text-indigo"
              >
                清除筛选
              </button>
            )}
          </nav>

          {/* 中：列表 */}
          <div className="min-w-0 border-y border-rim/60">
            {items.length === 0 && (
              <EmptyState
                icon={<Bell size={26} />}
                title={filtered ? '没有符合条件的通知' : '收件箱是空的'}
                text={
                  filtered
                    ? '换个状态、类型或来源再试，也可以清除筛选查看全部。'
                    : '入服审核、考核、内容审核、指南投稿等消息会推送到这里。'
                }
              />
            )}
            <ul className="divide-y divide-rim/50">
              {items.map((notification) => {
                const isActive = selected?.notificationId === notification.notificationId
                return (
                  <li key={notification.notificationId}>
                    <button
                      onClick={() => open(notification)}
                      className={`block w-full px-3 py-2.5 text-left transition-colors ${
                        isActive ? 'bg-indigo/[0.07]' : 'hover:bg-surface-light/70'
                      }`}
                    >
                      <div className="flex items-baseline gap-1.5">
                        {!notification.read && (
                          <span className="mt-1 h-1.5 w-1.5 shrink-0 rounded-full bg-cinnabar" />
                        )}
                        <span
                          className={`min-w-0 flex-1 truncate text-[13px] ${
                            notification.read ? 'text-text-secondary' : 'font-medium text-text-primary'
                          }`}
                        >
                          {notification.title}
                        </span>
                        <span className="shrink-0 text-[10.5px] tabular-nums text-text-muted">
                          {shortTime(notification.createdAt)}
                        </span>
                      </div>
                      {notification.body && (
                        <p className="mt-0.5 truncate text-[11.5px] text-text-muted">{notification.body}</p>
                      )}
                      <div className="mt-1 flex flex-wrap gap-1 text-[10px] text-text-muted">
                        {notification.sourceModule && (
                          <span className="border border-rim px-1 py-px">
                            {MODULE_LABEL[notification.sourceModule] ?? notification.sourceModule}
                          </span>
                        )}
                        {notification.type && (
                          <span className="border border-rim px-1 py-px text-ochre">
                            {TYPE_LABEL[notification.type] ?? notification.type}
                          </span>
                        )}
                        {notification.riskLevel && notification.riskLevel !== 'LOW' && (
                          <span className="border border-cinnabar/40 px-1 py-px text-cinnabar">
                            风险{RISK_LABEL[notification.riskLevel] ?? notification.riskLevel}
                          </span>
                        )}
                      </div>
                    </button>
                  </li>
                )
              })}
            </ul>
            {data && data.total > pageSize && (
              <div className="py-3">
                <Pagination page={page} pageSize={pageSize} total={data.total} onChange={goTo} />
              </div>
            )}
          </div>

          {/* 右：正文 */}
          <section className="min-w-0 border-y border-rim/60">
            {!selected && <p className="py-10 text-center text-xs text-text-muted">选一条消息</p>}
            {selected && (
              <article className="px-1 py-3">
                <h2 className="text-[15px] font-medium text-text-primary">{selected.title}</h2>
                <p className="mt-1 flex flex-wrap items-center gap-2 text-[11px] text-text-muted">
                  <TimeDisplay iso={selected.createdAt} />
                  {selected.sourceModule && <span>· {MODULE_LABEL[selected.sourceModule] ?? selected.sourceModule}</span>}
                  {selected.archived && <span className="text-ochre">· 已归档</span>}
                </p>
                {selected.body && (
                  <p className="mt-3 whitespace-pre-wrap text-[13px] leading-[1.85] text-text-secondary">
                    {selected.body}
                  </p>
                )}
                <div className="mt-4 flex flex-wrap items-center gap-2">
                  {selected.actionUrl && (
                    <a
                      href={selected.actionUrl}
                      className="btn-ink text-xs px-3 py-1"
                      rel="noreferrer"
                    >
                      去处理
                    </a>
                  )}
                  {!selected.read && !selected.archived && (
                    <button
                      onClick={() => void handleMarkRead(selected)}
                      disabled={busyId === selected.notificationId}
                      className="btn-ink-ghost text-[11.5px] px-2.5 py-1 flex items-center gap-1 disabled:opacity-40"
                    >
                      <Check size={12} /> 标记已读
                    </button>
                  )}
                  {!selected.archived && (
                    <button
                      onClick={() => void handleArchive(selected)}
                      disabled={busyId === selected.notificationId}
                      className="text-[11.5px] text-text-muted hover:text-cinnabar flex items-center gap-1 disabled:opacity-40"
                    >
                      <Archive size={12} /> 归档
                    </button>
                  )}
                </div>
              </article>
            )}
          </section>
        </div>
      )}
      <NotificationPreferenceDrawer open={preferencesOpen} onClose={() => setPreferencesOpen(false)} />
    </PageLayout>
  )
}
