/** 日历页 —— 按月网格展示公开日程，可切换月份 */
import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { useRequest } from '../../hooks/useRequest'
import { useAuth } from '../../hooks/useAuth'
import { ContentEditorDrawer } from '../../components/content/ContentEditorDrawer'
import { usePageMenu } from '../../hooks/usePageMenu'
import type { MenuItem } from '../../components/context-menu/StationMenu'
import type { TransitionAction } from '../../components/admin/StatusTransitionPanel'
import {
  createAdminEvent,
  getAdminEvent,
  listAdminEvents,
  transitionAdminEvent,
  updateAdminEvent,
  type AdminCalendarEvent,
} from '../../api/modules/calendarAdmin'
import { getCalendarMonth } from '../../api/modules/public'
import { getMyWatchlist, unwatchEvent, watchEvent } from '../../api/modules/community'
import { ROUTES } from '../../constants/routes'
import { dayKey, formatMoment, monthKey, textOf } from '../../components/content/format'
import { cn } from '../../utils/cn'
import { lunarDayText, mainLunarText } from '../../lib/lunar'

/** 后端 /calendar/month 返回的 summaryView：时间字段是 startAt / endAt，来源在 source 里 */
interface CalendarEvent {
  eventId: string
  title: string
  type?: string
  startAt?: string
  endAt?: string
  allDay?: boolean
  location?: string
  source?: { sourceType?: string; sourceId?: string }
}

interface CalendarMonth {
  month: string
  timezone?: string
  items: CalendarEvent[]
}

const WEEKDAYS = ['一', '二', '三', '四', '五', '六', '日']

/** 周一起算：getDay() 的周日是 0，直接当列号会把整月错开一天 */
function leadingBlanks(year: number, month: number): number {
  return (new Date(year, month - 1, 1).getDay() + 6) % 7
}

function daysInMonth(year: number, month: number): number {
  return new Date(year, month, 0).getDate()
}

/** 活动来源的日程才有详情页可跳；手工日程没有对应页面，保持纯文本 */
function eventTarget(event: CalendarEvent): string | null {
  const sourceType = textOf(event.source?.sourceType)
  const sourceId = textOf(event.source?.sourceId)
  return sourceType === 'ACTIVITY' && sourceId ? `${ROUTES.ACTIVITIES}/${sourceId}` : null
}

const EVENT_TYPES = [
  { value: 'ACTIVITY', label: '活动' },
  { value: 'MAINTENANCE', label: '维护' },
  { value: 'ENGINEERING_MILESTONE', label: '工程里程碑' },
  { value: 'VOTE_DEADLINE', label: '投票截止' },
  { value: 'VERSION_RELEASE', label: '版本发布' },
  { value: 'SERVER_SCHEDULE', label: '服务器排期' },
]

const EVENT_VISIBILITY = [
  { value: 'PUBLIC', label: '公开' },
  { value: 'MEMBER_ONLY', label: '仅成员' },
  { value: 'STAFF_ONLY', label: '仅管理' },
]

function calendarActions(status: string): TransitionAction[] {
  const list: TransitionAction[] = []
  if (['DRAFT', 'NEEDS_CHANGES', 'REJECTED'].includes(status)) {
    list.push({ key: 'submit', label: '提交审核', tone: 'primary' })
  }
  if (status === 'PENDING_REVIEW') {
    list.push({ key: 'approve', label: '审核通过', tone: 'primary' })
    list.push({ key: 'reject', label: '驳回', tone: 'danger' })
  }
  if (status === 'APPROVED') list.push({ key: 'publish', label: '发布', tone: 'primary' })
  if (status === 'PUBLISHED') list.push({ key: 'offline', label: '下线' })
  if (!['ARCHIVED', 'DELETED'].includes(status)) list.push({ key: 'archive', label: '归档' })
  return list
}

/** datetime-local 的 "2026-12-12T18:00" → 后端要的 "2026-12-12T18:00:00Z" */
function toIso(local: string): string {
  if (!local) return ''
  return local.length === 16 ? `${local}:00Z` : local
}

function toLocalInput(iso?: string): string {
  if (!iso) return ''
  return iso.slice(0, 16)
}

export function CalendarPage() {
  const today = new Date()
  const [cursor, setCursor] = useState({ year: today.getFullYear(), month: today.getMonth() + 1 })
  const [reloadKey, setReloadKey] = useState(0)

  const { user } = useAuth()
  const canEdit = user?.role === 'ADMIN' || user?.role === 'OWNER'
  const [drawerOpen, setDrawerOpen] = useState(false)
  const [editingEvent, setEditingEvent] = useState<AdminCalendarEvent | null>(null)
  const [creating, setCreating] = useState(false)
  const [busy, setBusy] = useState(false)
  const [drawerError, setDrawerError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [extra, setExtra] = useState({ startAt: '', endAt: '', type: 'ACTIVITY', visibility: 'PUBLIC' })

  /**
   * 格子里显示哪些层。默认农历+节气+假日全开、日程本来就该显示。
   * 存 localStorage，各人各一套，别每次进来重新勾。
   */
  const [layers, setLayers] = useState<{ lunar: boolean; jieqi: boolean; festival: boolean }>(() => {
    try {
      const raw = localStorage.getItem('beiming-calendar-layers')
      if (raw) {
        const parsed = JSON.parse(raw) as Partial<{ lunar: boolean; jieqi: boolean; festival: boolean }>
        return { lunar: parsed.lunar ?? true, jieqi: parsed.jieqi ?? true, festival: parsed.festival ?? true }
      }
    } catch {
      // 存坏了就用默认值，不该因为一条脏数据把日历打不开
    }
    return { lunar: true, jieqi: true, festival: true }
  })

  useEffect(() => {
    try {
      localStorage.setItem('beiming-calendar-layers', JSON.stringify(layers))
    } catch {
      // 隐私模式下写不进去，不影响使用
    }
  }, [layers])



  const describeError = (err: unknown) => {
    if (err && typeof err === 'object' && 'message' in err) {
      return String((err as { message?: unknown }).message ?? '操作失败')
    }
    return '操作失败'
  }

  const openCreate = () => {
    setCreating(true)
    setEditingEvent(null)
    setDrawerError(null)
    setNotice(null)
    setExtra({ startAt: '', endAt: '', type: 'ACTIVITY', visibility: 'PUBLIC' })
    setDrawerOpen(true)
  }

  /** 右键空白处：管理员能直接开新建抽屉；普通用户没有可建的东西，返回空数组让原生菜单接手。 */
  const pageMenu: MenuItem[] = canEdit
    ? [
        {
          kind: 'item',
          label: '新建日程',
          onSelect: () => openCreate(),
        },
      ]
    : []
  usePageMenu(pageMenu)

  const openEdit = async (eventId: string) => {
    setDrawerError(null)
    setNotice(null)
    setCreating(false)
    setDrawerOpen(true)
    setEditingEvent(null)
    try {
      const res = await getAdminEvent(eventId)
      const item = (res as { event?: AdminCalendarEvent }).event ?? (res as AdminCalendarEvent)
      setEditingEvent(item)
      setExtra({
        startAt: toLocalInput(item.startAt),
        endAt: toLocalInput(item.endAt),
        type: item.type,
        visibility: item.visibility,
      })
    } catch (err) {
      setDrawerError(describeError(err))
    }
  }

  const saveEvent = async (payload: { title: string; summary: string; body: string; reason: string }) => {
    if (payload.title.trim().length < 2) {
      setDrawerError('标题至少 2 个字')
      return
    }
    if (!payload.summary.trim()) {
      setDrawerError('摘要必填（1~300 字），日历列表要显示它')
      return
    }
    if (!extra.startAt || !extra.endAt) {
      setDrawerError('要填开始和结束时间')
      return
    }
    if (!payload.reason.trim()) {
      setDrawerError('先填操作理由')
      return
    }
    setBusy(true)
    setDrawerError(null)
    try {
      const body = {
        reason: payload.reason.trim(),
        title: payload.title.trim(),
        summary: payload.summary.trim(),
        description: payload.body,
        type: extra.type,
        visibility: extra.visibility,
        startAt: toIso(extra.startAt),
        endAt: toIso(extra.endAt),
      }
      if (creating) await createAdminEvent(body)
      else if (editingEvent) await updateAdminEvent(editingEvent.eventId, body)
      setNotice(creating ? '日程已建好并审核通过（管理员免审），点「发布」即可上线' : '已保存')
      setReloadKey((key) => key + 1)
      if (!creating) {
        const refreshed = await getAdminEvent(editingEvent!.eventId)
        setEditingEvent((refreshed as { event?: AdminCalendarEvent }).event ?? (refreshed as AdminCalendarEvent))
      }
    } catch (err) {
      setDrawerError(describeError(err))
    } finally {
      setBusy(false)
    }
  }

  const runAction = async (key: string, payload: { reason: string; reviewOpinion: string }) => {
    if (!editingEvent) return
    if (!payload.reason.trim()) {
      setDrawerError('先填操作理由')
      return
    }
    setBusy(true)
    setDrawerError(null)
    try {
      await transitionAdminEvent(editingEvent.eventId, key as never, payload.reason.trim())
      const refreshed = await getAdminEvent(editingEvent.eventId)
      setEditingEvent((refreshed as { event?: AdminCalendarEvent }).event ?? (refreshed as AdminCalendarEvent))
      setNotice('已执行')
      setReloadKey((k) => k + 1)
    } catch (err) {
      setDrawerError(describeError(err))
    } finally {
      setBusy(false)
    }
  }
  /**
   * 日程关注（2026-12-13）。接口 /calendar/me/watchlist 一直有，页面没接，
   * 结果「关注」这个动作在站内根本不存在。这里只做本月的关注，跨月的等我关注页再接。
   */
  const [watchedIds, setWatchedIds] = useState<Set<string>>(() => new Set())
  const [watchBusy, setWatchBusy] = useState<string | null>(null)

  useEffect(() => {
    if (!user) {
      setWatchedIds(new Set())
      return
    }
    let alive = true
    getMyWatchlist()
      .then((raw) => {
        if (!alive) return
        // 后端返回结构可能是 {items:[...]} 或直接数组，两种都认，别赌一种。
        const list = Array.isArray(raw) ? raw : ((raw as { items?: unknown[] })?.items ?? [])
        const ids = list
          .map((item) => {
            if (!item || typeof item !== 'object') return ''
            const row = item as { eventId?: string; event?: { eventId?: string } }
            return row.eventId ?? row.event?.eventId ?? ''
          })
          .filter(Boolean)
        setWatchedIds(new Set(ids))
      })
      .catch(() => {
        if (alive) setWatchedIds(new Set())
      })
    return () => {
      alive = false
    }
  }, [user])

  const toggleWatch = async (eventId: string) => {
    if (watchBusy) return
    const watching = watchedIds.has(eventId)
    setWatchBusy(eventId)
    try {
      if (watching) await unwatchEvent(eventId)
      else await watchEvent(eventId)
      // 局部更新：只动这一个 id，不重绘整页 —— 跟收藏按钮同一个坑。
      setWatchedIds((prev) => {
        const next = new Set(prev)
        if (watching) next.delete(eventId)
        else next.add(eventId)
        return next
      })
    } catch {
      setNotice('关注没成功，稍后再试。')
    } finally {
      setWatchBusy(null)
    }
  }
  const { data, loading, error, run } = useRequest<CalendarMonth>()

  const key = monthKey(cursor.year, cursor.month)

  useEffect(() => {
    run(() => getCalendarMonth(key) as Promise<CalendarMonth>)
  }, [run, key, reloadKey])

  const shift = (delta: number) => {
    setCursor((current) => {
      const next = new Date(current.year, current.month - 1 + delta, 1)
      return { year: next.getFullYear(), month: next.getMonth() + 1 }
    })
  }

  const backToThisMonth = () => setCursor({ year: today.getFullYear(), month: today.getMonth() + 1 })

  /**
   * 格子里那行小字：法定节假日/节气用重一点的色，农历那种日常信息压到最淡。
   * 三层开关各管各的，关掉就整行不显示。
   */
  const lunarLabel = (date: string): { text: string; className: string; isMain: boolean } | null => {
    const info = mainLunarText(date)
    if (info.kind === 'holiday') {
      if (!layers.festival) return null
      return { text: info.text, className: 'text-oxblood', isMain: true }
    }
    if (info.kind === 'jieqi') {
      if (!layers.jieqi) return null
      return { text: info.text, className: 'text-jade', isMain: true }
    }
    if (info.kind === 'festival') {
      if (!layers.festival) return null
      return { text: info.text, className: 'text-oxblood', isMain: true }
    }
    if (!layers.lunar) return null
    return { text: info.text, className: 'text-text-muted', isMain: false }
  }

  /** 节日/节气顶掉农历时，把农历日另起一行补上，别让人以为这天没有农历 */
  const secondaryLunar = (date: string): string => {
    if (!layers.lunar) return ''
    const main = lunarLabel(date)
    if (!main?.isMain) return ''
    return mainLunarText(date).kind === 'day' ? '' : lunarDayText(date)
  }

  const openDay = (date: string) => {
    if (canEdit) {
      // 管理员双击直接开新建，日期预填当天 09:00-10:00
      setExtra({ startAt: `${date}T09:00`, endAt: `${date}T10:00`, type: 'ACTIVITY', visibility: 'PUBLIC' })
      setDrawerError(null)
      setDrawerOpen(true)
    }
  }

  const events = data?.items ?? []

  /** 公开月视图只返回已发布的，草稿/待审要单独拉一次，否则刚建完就找不到了 */
  const [adminEvents, setAdminEvents] = useState<AdminCalendarEvent[]>([])
  useEffect(() => {
    if (!canEdit) {
      setAdminEvents([])
      return
    }
    let alive = true
    void listAdminEvents({ page: 1, pageSize: 50 })
      .then((res) => {
        if (alive) setAdminEvents(res.items ?? [])
      })
      .catch(() => {
        if (alive) setAdminEvents([])
      })
    return () => {
      alive = false
    }
  }, [canEdit, reloadKey])

  const unpublished = adminEvents.filter((item) => item.status !== 'PUBLISHED')

  const eventsByDay = new Map<string, CalendarEvent[]>()
  for (const event of events) {
    const date = dayKey(event.startAt)
    if (!date) continue
    const list = eventsByDay.get(date)
    if (list) list.push(event)
    else eventsByDay.set(date, [event])
  }

  const total = daysInMonth(cursor.year, cursor.month)
  const blanks = leadingBlanks(cursor.year, cursor.month)
  // 直接拼本地日期，不经过 Date 解析：带时区偏移的午夜串在非东八区会落到前一天
  const pad = (value: number) => String(value).padStart(2, '0')
  const todayKey = `${today.getFullYear()}-${pad(today.getMonth() + 1)}-${pad(today.getDate())}`

  return (
    <PageLayout variant="public">
      <div className="mx-auto max-w-5xl">
        <header className="mb-8">
          <p className="font-display text-[11px] tracking-[0.4em] text-text-muted">CALENDAR</p>
          <h1 className="mt-2 flex items-center gap-2 font-display text-2xl text-indigo">
            <Seal text="历" />
            日程
          </h1>
          <p className="mt-3 max-w-2xl text-sm leading-relaxed text-text-secondary">
            公开活动、维护窗口与版本发布的月度安排，切换月份查看历史与后续计划。
          </p>
          <InkStroke className="mt-5" />
        </header>

        <div className="mb-4 flex flex-wrap items-center gap-3">
          <h2 className="font-display text-lg text-text-primary">
            {cursor.year} 年 {cursor.month} 月
          </h2>
          <div className="ml-auto flex items-center gap-2">
            <button type="button" onClick={() => shift(-1)} aria-label="上一月" className="btn-ink-ghost px-3 py-1 text-sm">←</button>
            <button type="button" onClick={backToThisMonth} className="btn-ink-ghost px-3 py-1 text-xs">本月</button>
            <button type="button" onClick={() => shift(1)} aria-label="下一月" className="btn-ink-ghost px-3 py-1 text-sm">→</button>
          </div>
        </div>

        <div className="mb-2 flex flex-wrap items-center gap-3">
          <span className="text-[11px] tracking-[0.14em] text-text-muted">显示</span>
          {([
            ['lunar', '农历'],
            ['jieqi', '节气'],
            ['festival', '节日'],
          ] as const).map(([key, label]) => (
            <button
              key={key}
              type="button"
              aria-pressed={layers[key]}
              className={cn(
                'rounded-sm border px-2 py-0.5 text-[11.5px] transition-colors',
                layers[key]
                  ? 'border-indigo/60 bg-indigo/10 text-indigo'
                  : 'border-rim text-text-muted line-through hover:border-indigo/40 hover:text-indigo',
              )}
              onClick={() => setLayers({ ...layers, [key]: !layers[key] })}
            >
              {label}
            </button>
          ))}
          {canEdit && (
            <span className="ml-auto text-[11px] text-text-muted">双击格子可新建当天日程</span>
          )}
        </div>

        <div className="overflow-hidden rounded-lg border border-rim">
          <div className="grid grid-cols-7 border-b border-rim bg-surface-light/40">
            {WEEKDAYS.map((day, index) => (
              <div
                key={day}
                className={cn(
                  'px-2 py-2 text-center font-display text-xs',
                  index >= 5 ? 'text-ochre' : 'text-text-secondary',
                )}
              >
                {day}
              </div>
            ))}
          </div>

          {loading && <LoadingState text="正在加载日程" />}
          {!loading && error && (
            <ErrorState message="日程加载失败" onRetry={() => setReloadKey((count) => count + 1)} />
          )}
          {!loading && !error && (
            <div role="grid" aria-label={`${cursor.year} 年 ${cursor.month} 月日程`} className="grid grid-cols-7">
              {Array.from({ length: blanks }).map((_, index) => (
                <div key={`blank-${index}`} className="min-h-[5rem] border-b border-r border-rim bg-surface-light/30 sm:min-h-[7rem]" aria-hidden="true" />
              ))}
              {Array.from({ length: total }).map((_, index) => {
                const day = index + 1
                const date = `${cursor.year}-${String(cursor.month).padStart(2, '0')}-${String(day).padStart(2, '0')}`
                const dayEvents = eventsByDay.get(date) ?? []
                const isToday = date === todayKey
                const weekday = new Date(cursor.year, cursor.month - 1, day).getDay()
                const isWeekend = weekday === 0 || weekday === 6
                return (
                  <div
                    key={date}
                    role="gridcell"
                    aria-current={isToday ? 'date' : undefined}
                    className={cn(
                      'flex min-h-[5rem] cursor-default flex-col gap-1 border-b border-r border-rim p-1.5 transition-colors sm:min-h-[7rem] sm:p-2',
                      isWeekend ? 'bg-ochre/[0.04]' : '',
                      isToday ? 'bg-indigo/[0.07]' : 'hover:bg-surface-light/60',
                    )}
                    onDoubleClick={() => openDay(date)}
                  >
                    <div className="flex items-baseline gap-1">
                      <span
                        className={cn(
                          'text-[12.5px] leading-none',
                          isToday
                            ? 'rounded-sm bg-indigo px-1 py-0.5 font-display text-[11.5px] text-surface'
                            : 'text-text-primary',
                        )}
                      >
                        {day}
                      </span>
                      {lunarLabel(date) && (
                        <span
                          className={cn(
                            'ml-auto truncate text-[11px] leading-none',
                            lunarLabel(date)!.className,
                            lunarLabel(date)!.isMain && 'font-medium',
                          )}
                        >
                          {lunarLabel(date)!.text}
                        </span>
                      )}
                    </div>
                    {!!secondaryLunar(date) && (
                      <span className="text-[10px] leading-none text-text-muted">{secondaryLunar(date)}</span>
                    )}
                    {!!dayEvents.length && (
                      <span className="flex flex-wrap gap-1" aria-label={`${dayEvents.length} 项日程`}>
                        {dayEvents.slice(0, 3).map((event) => (
                          <span key={event.eventId} className="h-1.5 w-1.5 rounded-full bg-ochre" />
                        ))}
                      </span>
                    )}
                    <div className="hidden flex-col gap-0.5 sm:flex">
                      {dayEvents.slice(0, 2).map((event) => {
                        const target = eventTarget(event)
                        const label = event.allDay ? event.title : `${formatMoment(event.startAt).slice(11)} ${event.title}`
                        return target ? (
                          <Link key={event.eventId} to={target} className="truncate text-[11px] leading-tight text-text-secondary transition-colors hover:text-indigo">
                            {label}
                          </Link>
                        ) : (
                          <span key={event.eventId} title={event.title} className="truncate text-[11px] leading-tight text-text-muted">{label}</span>
                        )
                      })}
                      {dayEvents.length > 2 && (
                        <span className="text-[11px] text-text-muted">另有 {dayEvents.length - 2} 项</span>
                      )}
                    </div>
                  </div>
                )
              })}
            </div>
          )}
        </div>

        {canEdit && unpublished.length > 0 && (
          <section className="mb-6">
            <h2 className="mb-2 text-[11px] tracking-[0.14em] text-text-muted">
              未发布（仅管理可见）
            </h2>
            <ul className="space-y-1.5">
              {unpublished.map((item) => (
                <li key={item.eventId} className="rounded-lg border border-rim px-4 py-2">
                  <div className="flex items-center gap-3">
                    <span className="w-16 shrink-0 text-[11px] text-ochre">{item.status}</span>
                    <span className="min-w-0 flex-1 truncate text-sm text-text-secondary">{item.title}</span>
                    <button
                      type="button"
                      className="shrink-0 text-[11.5px] text-text-muted hover:text-indigo"
                      onClick={() => void openEdit(item.eventId)}
                    >
                      编辑
                    </button>
                  </div>
                </li>
              ))}
            </ul>
          </section>
        )}

        {!loading && !error && !!events.length && (
          <section className="mt-8">
            <h2 className="font-display text-lg text-text-primary">本月日程</h2>
            <ul className="mt-3 space-y-2">
              {events.map((event) => {
                const target = eventTarget(event)
                const content = (
                  <>
                    <span className="w-20 shrink-0 text-xs text-text-muted">{formatMoment(event.startAt).slice(5)}</span>
                    <span className="min-w-0 flex-1 truncate text-sm text-text-secondary">{event.title}</span>
                    {textOf(event.location) && <span className="shrink-0 text-xs text-text-muted">{textOf(event.location)}</span>}
                  </>
                )
                return (
                  <li key={event.eventId} className="rounded-lg border border-rim px-4 py-2">
                    <div className="flex items-center gap-3">
                      <div className="min-w-0 flex-1">
                        {target ? (
                          <Link to={target} className="flex items-center gap-3 transition-colors hover:text-indigo">{content}</Link>
                        ) : (
                          <div className="flex items-center gap-3">{content}</div>
                        )}
                      </div>
                      {/* 关注：只有登录用户才有意义，未登录不摆一个点了 401 的按钮 */}
                      {user && (
                        <button
                          type="button"
                          disabled={watchBusy === event.eventId}
                          aria-pressed={watchedIds.has(event.eventId)}
                          className={`shrink-0 text-[11.5px] transition-colors disabled:opacity-50 ${
                            watchedIds.has(event.eventId)
                              ? 'text-ochre hover:text-ochre/70'
                              : 'text-text-muted hover:text-indigo'
                          }`}
                          onClick={() => void toggleWatch(event.eventId)}
                        >
                          {watchedIds.has(event.eventId) ? '已关注' : '关注'}
                        </button>
                      )}
                      {canEdit && (
                        <button
                          type="button"
                          className="shrink-0 text-[11.5px] text-text-muted hover:text-indigo"
                          onClick={() => void openEdit(event.eventId)}
                        >
                          编辑
                        </button>
                      )}
                    </div>
                  </li>
                )
              })}
            </ul>
          </section>
        )}

        {!loading && !error && !events.length && (
          <EmptyState
            title="本月暂无日程"
            text={`${cursor.year} 年 ${cursor.month} 月没有公开日程，可以切换月份查看其他时间段。`}
          />
        )}
        {canEdit && (
          <div className="mt-6">
            <button
              type="button"
              className="rounded-sm border border-rim px-3 py-1 text-[12.5px] text-text-secondary hover:border-indigo hover:text-indigo"
              onClick={openCreate}
            >
              新建日程
            </button>
          </div>
        )}

        {drawerOpen && (
          <ContentEditorDrawer
            title={creating ? '新建日程' : '编辑日程'}
            subtitle={editingEvent ? `当前状态：${editingEvent.status}` : undefined}
            status={editingEvent?.status ?? ''}
            actions={creating ? [] : calendarActions(editingEvent?.status ?? '')}
            showTransitions={!creating}
            saveLabel={creating ? '创建日程' : '保存'}
            busy={busy}
            error={drawerError}
            notice={notice}
            onClose={() => setDrawerOpen(false)}
            onSave={(payload) => void saveEvent(payload)}
            onAction={(key, payload) => void runAction(key, payload)}
            initial={{
              title: editingEvent?.title ?? '',
              summary: editingEvent?.summary ?? '',
              body: editingEvent?.description ?? '',
            }}
            extraFields={
              <div className="grid grid-cols-2 gap-3">
                <label className="block">
                  <span className="text-[11px] tracking-[0.14em] text-text-muted">开始</span>
                  <input
                    type="datetime-local"
                    className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[12.5px]"
                    value={extra.startAt}
                    onChange={(event) => setExtra({ ...extra, startAt: event.target.value })}
                  />
                </label>
                <label className="block">
                  <span className="text-[11px] tracking-[0.14em] text-text-muted">结束</span>
                  <input
                    type="datetime-local"
                    className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[12.5px]"
                    value={extra.endAt}
                    onChange={(event) => setExtra({ ...extra, endAt: event.target.value })}
                  />
                </label>
                <label className="block">
                  <span className="text-[11px] tracking-[0.14em] text-text-muted">类型</span>
                  <select
                    className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[12.5px]"
                    value={extra.type}
                    onChange={(event) => setExtra({ ...extra, type: event.target.value })}
                  >
                    {EVENT_TYPES.map((item) => (
                      <option key={item.value} value={item.value}>{item.label}</option>
                    ))}
                  </select>
                </label>
                <label className="block">
                  <span className="text-[11px] tracking-[0.14em] text-text-muted">可见性</span>
                  <select
                    className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[12.5px]"
                    value={extra.visibility}
                    onChange={(event) => setExtra({ ...extra, visibility: event.target.value })}
                  >
                    {EVENT_VISIBILITY.map((item) => (
                      <option key={item.value} value={item.value}>{item.label}</option>
                    ))}
                  </select>
                </label>
              </div>
            }
          />
        )}
      </div>
    </PageLayout>
  )
}
