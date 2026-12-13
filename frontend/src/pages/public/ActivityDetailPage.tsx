/** 活动详情页 —— 面包屑 + 活动信息 + 正文排版 + 相邻活动 */
import { useEffect, useState } from 'react'
import { useParams, Link } from 'react-router-dom'
import { BackNav } from '../../components/content/BackNav'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { DetailPanel } from '../../components/data-display/DetailPanel'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { Prose } from '../../components/content/Prose'
import { AdjacentNav } from '../../components/content/navigation'
import { useRequest } from '../../hooks/useRequest'
import { useDocumentMeta } from '../../app/useDocumentMeta'
import { useAuthStore } from '../../store/authStore'
import { ActivityAdminDrawer } from '../../components/activity/ActivityAdminDrawer'
import {
  cancelActivityRegistration,
  createActivityRegistration,
  getActivityDetail,
  getMyActivityRegistrations,
} from '../../api/modules/public'
import { ROUTES } from '../../constants/routes'
import { notify } from '../../notify/notifyStore'
import {
  activityRegistrationPhase,
  activityStatusLabel,
  formatMoment,
  formatRange,
  isActivityRegistrationOpen,
  textOf,
} from '../../components/content/format'

/** 后端活动视图：时间字段是 startAt / endAt，没有前端声明里的 startTime / endTime */
interface ActivityDetail {
  activityId?: string
  title: string
  summary?: string
  description?: string
  type?: string
  status?: string
  startAt?: string
  endAt?: string
  registrationOpenAt?: string
  registrationCloseAt?: string
  locationText?: string
  capacity?: number | null
  confirmedCount?: number
  /** 相邻活动由详情接口按时间线算好下发，到头为 null */
  prevEvent?: ActivityBrief | null
  nextEvent?: ActivityBrief | null
}

interface ActivityBrief {
  activityId: string
  slug?: string
  title: string
  startAt?: string
}

/**
 * 详情接口的三种「不能看」在响应里是不同错误码：
 * · 49600 —— 这个活动根本不存在（编号写错、已删除）；
 * · 49623 —— 活动存在，但不在公开状态（下架 / 归档 / 还没发布），也就是「已下线」；
 * · 41000/41001/41003 —— 未登录 / 会话失效 / token 格式错误。
 * 把前两种混成一句「不存在或已下线」，用户永远分不清是链接坏了还是活动结束了。
 */
const ACTIVITY_NOT_FOUND = 49600
const ACTIVITY_NOT_PUBLISHED = 49623
const AUTH_ERROR_CODES = [41000, 41001, 41003]

export function ActivityDetailPage() {
  const { id } = useParams<{ id: string }>()
  const [reloadKey, setReloadKey] = useState(0)
  const { data, loading, error, run } = useRequest<ActivityDetail>()

  useDocumentMeta(data ? { title: `${data.title} · 北冥`, description: data.summary, type: 'article' } : null)
  const isAuthenticated = useAuthStore((s) => s.isAuthenticated)
  const role = useAuthStore((s) => s.user?.role)
  const canStaff = role === 'HELPER' || role === 'ADMIN' || role === 'OWNER'
  const canAdmin = role === 'ADMIN' || role === 'OWNER'
  const [managing, setManaging] = useState(false)

  // 报名面板：只有「登录 + 报名窗口开着 + 还没报过」才给按钮
  const [myRegistration, setMyRegistration] = useState<{ registrationId: string; status?: string } | null>(null)
  const [registering, setRegistering] = useState(false)
  const [registerError, setRegisterError] = useState<string | null>(null)
  const [registered, setRegistered] = useState(false)

  useEffect(() => {
    if (id) run(() => getActivityDetail(id) as unknown as Promise<ActivityDetail>)
  }, [run, id, reloadKey])

  // 先查「我报过这个活动没有」，别让用户点了才撞 49614 重复报名
  useEffect(() => {
    if (!isAuthenticated || !id) {
      setMyRegistration(null)
      return
    }
    let alive = true
    getMyActivityRegistrations({ page: 1, pageSize: 100 })
      .then((page) => {
        if (!alive) return
        const rows = (page?.items ?? []) as Array<Record<string, unknown>>
        const mine = rows.find(
          (row) => String(row.activityId ?? '') === id && !['CANCELED', 'REJECTED'].includes(String(row.status ?? '')),
        )
        setMyRegistration(mine ? { registrationId: String(mine.registrationId ?? ''), status: String(mine.status ?? '') } : null)
      })
      .catch(() => {
        // 查不到就当作没报过：真重复了后端会回 49614，比前端自己拿不准更准
        if (alive) setMyRegistration(null)
      })
    return () => {
      alive = false
    }
  }, [isAuthenticated, id])

  // 相邻活动直接取详情接口下发的 prevEvent / nextEvent：不再多拉一页 100 条自己定位（第 101 条之后根本翻不动）
  const previous = data?.prevEvent ?? undefined
  const next = data?.nextEvent ?? undefined
  // 状态 + 时间双条件，对齐后端 isRegistrationOpen(Instant)：只看时间会把 RUNNING 的活动也标成"报名中"
  const open = isActivityRegistrationOpen(data?.status, data?.registrationOpenAt, data?.registrationCloseAt)
  const phase = activityRegistrationPhase(data?.status, data?.registrationOpenAt, data?.registrationCloseAt)
  const body = data?.description ?? data?.summary ?? ''

  const alreadyRegistered = Boolean(myRegistration) || registered

  const submitRegistration = async () => {
    if (!id) return
    setRegistering(true)
    setRegisterError(null)
    try {
      const created = (await createActivityRegistration(id, `act-reg-${id}-${Date.now()}`)) as
        | { registrationId?: string }
        | undefined
      setRegistered(true)
      // 报名成功给一条可撤销的回执：报错了能当场退，不用再翻「我的报名」。
      // 拿不到 registrationId 就不给撤销按钮 —— 点了没反应比没有按钮更糟。
      const registrationId = created?.registrationId
      notify.toast(
        '报名成功',
        registrationId
          ? {
              actionLabel: '撤销',
              onAction: () => {
                void cancelActivityRegistration(registrationId, `act-cancel-${registrationId}-${Date.now()}`)
                  .then(() => {
                    setRegistered(false)
                    notify.toast('已取消报名')
                  })
                  .catch((err: { code?: number }) => {
                    notify.toast(err?.code === 49613 ? '报名已锁定，不能再取消' : '取消失败，请到「我的报名」里处理')
                  })
              },
            }
          : undefined,
      )
    } catch (err) {
      // 按错误码分流：这三条都是用户能理解、也各有出路的，别一律"报名失败"
      const code = (err as { code?: number })?.code
      if (code === 49614) {
        setRegistered(true)
        setRegisterError(null)
      } else if (code === 49612) {
        setRegisterError('报名已经截止了，这个活动不能再报名。')
      } else if (code === 49620) {
        setRegisterError('这个活动只对服务器成员开放，通过考核成为成员后才能报名。')
      } else if (code === 41000 || code === 41001 || code === 41003) {
        setRegisterError('登录状态已失效，请重新登录后再报名。')
      } else {
        setRegisterError('报名没有成功，请稍后重试。')
      }
    } finally {
      setRegistering(false)
    }
  }

  return (
    <PageLayout variant="public">
      <article className="mx-auto max-w-3xl">
        <BackNav to={ROUTES.ACTIVITIES} label="活动" />

        {loading && <LoadingState text="正在加载活动" />}

        {!loading && error && error.code === ACTIVITY_NOT_FOUND && (
          <EmptyState
            title="活动不存在"
            text="链接里的编号对不上任何一个活动，可能是地址打错了，也可能这条活动已经被删除。可以回活动列表看看现在有哪些安排。"
            action={
              <Link to={ROUTES.ACTIVITIES} className="btn-ink-ghost px-4 py-1.5 text-xs">
                查看全部活动
              </Link>
            }
          />
        )}

        {!loading && error && error.code === ACTIVITY_NOT_PUBLISHED && (
          <EmptyState
            title="这个活动已下线"
            text="活动还在，但已经下架或还没公开，当前不能查看。如果链接是别人转给你的，可以问问对方这个活动还有没有后续安排。"
            action={
              <div className="flex flex-wrap items-center gap-3">
                <Link to={ROUTES.ACTIVITIES} className="btn-ink-ghost px-4 py-1.5 text-xs">
                  查看全部活动
                </Link>
                {canStaff && id && (
                  <button
                    type="button"
                    className="rounded-sm border border-rim px-4 py-1.5 text-xs text-text-secondary hover:border-indigo hover:text-indigo"
                    onClick={() => setManaging(true)}
                  >
                    以管理身份打开
                  </button>
                )}
              </div>
            }
          />
        )}

        {!loading && error && AUTH_ERROR_CODES.includes(error.code) && (
          <EmptyState
            title="需要登录后才能查看"
            text="当前还没有登录，或登录状态已经失效。登录之后再回到这一页即可，不需要重新找链接。"
            action={(
              <Link to={ROUTES.LOGIN} className="btn-ink-ghost px-4 py-1.5 text-xs">
                去登录
              </Link>
            )}
          />
        )}

        {!loading && error && ![ACTIVITY_NOT_FOUND, ACTIVITY_NOT_PUBLISHED].includes(error.code) && !AUTH_ERROR_CODES.includes(error.code) && (
          <ErrorState message="活动加载失败" onRetry={() => setReloadKey((key) => key + 1)} />
        )}

        {data && (
          <>
            <header>
              <h1 className="flex flex-wrap items-center gap-2 font-display text-2xl leading-snug text-indigo">
                <Seal text="动" />
                {data.title}
              </h1>
              <InkStroke className="my-5" />
              <div className="flex flex-wrap items-center gap-x-4 gap-y-2 text-xs text-text-muted">
                <span className="chip-ink">{activityStatusLabel(data.status)}</span>
                {phase === 'OPEN' && <span className="text-jade">报名开放中</span>}
                {phase === 'NOT_STARTED' && (
                  <span>{formatMoment(data.registrationOpenAt)} 开始报名</span>
                )}
                {phase === 'CLOSED' && <span>报名已截止</span>}
                {phase === 'OFF' && <span>报名未开放</span>}
                {formatRange(data.startAt, data.endAt) && <span>{formatRange(data.startAt, data.endAt)}</span>}
                {textOf(data.locationText) && <span>{textOf(data.locationText)}</span>}
                {canStaff && id && (
                  <button
                    type="button"
                    className="rounded-sm border border-rim px-2.5 py-0.5 text-[11px] text-text-secondary hover:border-indigo hover:text-indigo"
                    onClick={() => setManaging(true)}
                  >
                    管理
                  </button>
                )}
              </div>
            </header>

            <div className="mt-8">
              <DetailPanel fields={[
                { label: '开始时间', value: formatMoment(data.startAt) || '待定' },
                { label: '结束时间', value: formatMoment(data.endAt) || '待定' },
                { label: '报名开放', value: formatMoment(data.registrationOpenAt) || '未设置' },
                { label: '报名截止', value: formatMoment(data.registrationCloseAt) || '未设置' },
                { label: '活动地点', value: textOf(data.locationText) || '未填写' },
                {
                  label: '名额',
                  value: data.capacity == null ? '不限' : `${data.confirmedCount ?? 0} / ${data.capacity}`,
                },
              ]} />
            </div>

            {/* 报名区：只有登录且窗口开着才给按钮，没登录给去登录的出口，已报名给确认态 */}
            {open && (
              <div className="mt-8 border border-rim p-4">
                {!isAuthenticated && (
                  <div className="flex flex-wrap items-center gap-3 text-xs">
                    <span className="text-text-muted">报名需要先登录。</span>
                    <Link to={ROUTES.LOGIN} className="btn-ink-ghost px-4 py-1.5 text-xs">
                      去登录
                    </Link>
                  </div>
                )}

                {isAuthenticated && alreadyRegistered && (
                  <p className="text-xs text-jade">你已报名这个活动。开始前记得留意时间和地点。</p>
                )}

                {isAuthenticated && !alreadyRegistered && (
                  <div className="flex flex-wrap items-center gap-3">
                    <button
                      className="btn-ink px-5 py-2 text-xs disabled:opacity-50"
                      disabled={registering}
                      onClick={() => void submitRegistration()}
                    >
                      {registering ? '提交中…' : '立即报名'}
                    </button>
                    <span className="text-xs text-text-muted">
                      {data.capacity == null
                        ? '名额不限'
                        : `已报 ${data.confirmedCount ?? 0} / ${data.capacity}`}
                    </span>
                  </div>
                )}

                {registerError && <p className="mt-2 text-xs text-oxblood">{registerError}</p>}
              </div>
            )}

            <div className="mt-8">
              {body ? (
                <Prose text={body} />
              ) : (
                <EmptyState title="暂无活动说明" text="这个活动还没有填写详细介绍，报名信息以上方安排为准。" />
              )}
            </div>
          </>
        )}

        {/* 活动不存在时不该再给上一篇/下一篇，否则用户会顺着导航继续点进 404 */}
        {data && (
          <AdjacentNav
            previous={previous && { to: `${ROUTES.ACTIVITIES}/${previous.activityId}`, title: previous.title }}
            next={next && { to: `${ROUTES.ACTIVITIES}/${next.activityId}`, title: next.title }}
          />
        )}
      </article>

      {managing && id && (
        <ActivityAdminDrawer
          activityId={id}
          canAdmin={canAdmin}
          onClose={() => setManaging(false)}
          onChanged={() => setReloadKey((key) => key + 1)}
        />
      )}
    </PageLayout>
  )
}
