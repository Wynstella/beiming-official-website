/**
 * 「我的报名」抽屉 —— 活动列表页的入口。
 *
 * 报名是会留下后果的动作（名额、签到、缺席记录），但在此之前用户报完就
 * 无处可查：详情页报完名，过两天完全不记得报过哪些场次。
 * 后端 `/activity/me/registrations` 一直通着，缺的只是这个入口。
 *
 * 取消报名走 POST /me/registrations/{id}/cancel，活动进入 RUNNING 之后
 * 后端会拒（49613），所以这里按活动状态先把按钮收掉，不让人点了白跑一趟。
 */
import { useCallback, useEffect, useState } from 'react'
import { SideDrawer } from '../common/SideDrawer'
import { cancelRegistration, getMyRegistrations } from '../../api/modules/community'

interface RegistrationItem {
  registrationId: string
  activityId: string
  status: string
  waitlistRank?: number | null
  createdAt?: string
  activityTitle?: string | null
  activityStartAt?: string | null
  activityEndAt?: string | null
  activityLocationText?: string | null
  activityStatus?: string | null
}

interface Props {
  onClose: () => void
  onNotice: (message: string) => void
}

/** 报名状态 → 人话 */
const STATUS_VIEW: Record<string, { label: string; tone: string }> = {
  SUBMITTED: { label: '已提交', tone: 'text-ochre' },
  CONFIRMED: { label: '已确认', tone: 'text-jade' },
  WAITLISTED: { label: '候补中', tone: 'text-ochre' },
  CANCELED: { label: '已取消', tone: 'text-text-muted' },
}

/** 活动还没开始、也没结束，才允许自己取消 */
const CANCELABLE_ACTIVITY = new Set(['REGISTRATION_OPEN', 'REGISTRATION_CLOSED', 'PUBLISHED', 'APPROVED'])

function statusOf(item: RegistrationItem) {
  const base = STATUS_VIEW[item.status] ?? { label: item.status, tone: 'text-text-muted' }
  if (item.status === 'WAITLISTED' && item.waitlistRank != null) {
    return { ...base, label: `候补第 ${item.waitlistRank} 位` }
  }
  return base
}

function whenText(iso?: string | null) {
  if (!iso) return ''
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return ''
  const time = `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
  return `${date.getMonth() + 1} 月 ${date.getDate()} 日 ${time}`
}

export function MyRegistrationsDrawer({ onClose, onNotice }: Props) {
  const [items, setItems] = useState<RegistrationItem[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [busyId, setBusyId] = useState<string | null>(null)

  const load = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      const payload = (await getMyRegistrations()) as { items?: RegistrationItem[] }
      setItems(payload?.items ?? [])
    } catch (err) {
      const message =
        err && typeof err === 'object' && 'message' in err
          ? String((err as { message?: unknown }).message ?? '读不到报名')
          : '读不到报名'
      setError(message)
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    void load()
  }, [load])

  const cancel = async (item: RegistrationItem) => {
    setBusyId(item.registrationId)
    setError(null)
    try {
      await cancelRegistration(item.registrationId, '从「我的报名」取消')
      onNotice(`已取消报名：${item.activityTitle ?? '该活动'}`)
      await load()
    } catch (err) {
      const code = err && typeof err === 'object' && 'code' in err ? Number((err as { code?: unknown }).code) : null
      const message =
        code === 49613
          ? '活动已经开始，不能再取消'
          : err && typeof err === 'object' && 'message' in err
            ? String((err as { message?: unknown }).message ?? '取消失败')
            : '取消失败'
      setError(message)
    } finally {
      setBusyId(null)
    }
  }

  return (
    <SideDrawer
      title="我的报名"
      description="报过的活动都在这里。活动开始前可以自己取消；候补会自动顺位。"
      onClose={onClose}
    >
      {error && <p className="mb-3 text-[12.5px] text-oxblood">{error}</p>}

      {loading ? (
        <p className="py-8 text-center text-[13px] text-text-muted">读取中…</p>
      ) : items.length === 0 ? (
        <div className="py-10 text-center">
          <p className="text-[13px] text-text-muted">还没有报名过活动。</p>
          <p className="mt-1 text-[12px] text-text-muted">在活动详情页点「立即报名」就行。</p>
          {/* 光给一句「去详情页」还得让人自己找路，给个能点的 */}
          <button
            type="button"
            className="mt-4 rounded-sm border border-rim px-3 py-1 text-[12px] text-text-secondary transition-colors hover:border-indigo hover:text-indigo"
            onClick={onClose}
          >
            去看看活动
          </button>
        </div>
      ) : (
        <ul className="space-y-2">
          {items.map((item) => {
            const view = statusOf(item)
            const canCancel =
              item.status !== 'CANCELED' &&
              (item.activityStatus == null || CANCELABLE_ACTIVITY.has(item.activityStatus))
            return (
              <li key={item.registrationId} className="rounded-sm border border-rim px-3.5 py-3">
                <div className="flex items-start justify-between gap-3">
                  <span className="min-w-0 flex-1 truncate text-[13.5px] leading-snug text-text">
                    {item.activityTitle ?? '（活动已不存在）'}
                  </span>
                  <span
                    className={`shrink-0 rounded-full border border-rim px-2 py-0.5 text-[11px] leading-none ${view.tone}`}
                  >
                    {view.label}
                  </span>
                </div>
                <div className="mt-2 flex items-center justify-between gap-3">
                  <span className="text-[11px] text-text-muted">
                    {whenText(item.activityStartAt)}
                    {item.activityLocationText ? ` · ${item.activityLocationText}` : ''}
                  </span>
                  {canCancel && (
                    <button
                      type="button"
                      className="shrink-0 text-[11.5px] text-text-muted hover:text-oxblood disabled:opacity-50"
                      disabled={busyId === item.registrationId}
                      onClick={() => void cancel(item)}
                    >
                      取消报名
                    </button>
                  )}
                </div>
              </li>
            )
          })}
        </ul>
      )}
      {!loading && items.length > 0 && (
        <p className="pt-4 text-center text-[11.5px] text-text-muted">没有更多了</p>
      )}
    </SideDrawer>
  )
}
