/** 活动列表页 —— 关键词检索 + 分页 */
import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { useAuthStore } from '../../store/authStore'
import { MyRegistrationsDrawer } from '../../components/activity/MyRegistrationsDrawer'
import { ActivityCreateDrawer } from '../../components/activity/ActivityCreateDrawer'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { Pagination } from '../../components/data-display/Pagination'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { useRequest } from '../../hooks/useRequest'
import { usePagination } from '../../hooks/usePagination'
import { getActivities } from '../../api/modules/public'
import { ROUTES } from '../../constants/routes'
import { activityStatusLabel, formatRange, isActivityRegistrationOpen, textOf } from '../../components/content/format'
import type { PageResult } from '../../types/api'
import { leadSentence } from '../../lib/leadText'
import { RevealOnScroll } from '../../lib/scrollMotion'

/** 后端活动视图的时间字段是 startAt / endAt，没有前端类型里的 startTime / endTime */
interface ActivityItem {
  activityId: string
  title: string
  summary?: string
  type?: string
  status?: string
  startAt?: string
  endAt?: string
  registrationOpenAt?: string
  registrationCloseAt?: string
  locationText?: string
}

const PAGE_SIZE = 12

/** 活动类型：与后端 ActivityRecord.type 同一套枚举，中文只做展示。 */
const ACTIVITY_TYPES = [
  { value: '', label: '全部' },
  { value: 'BUILD', label: '建造' },
  { value: 'REDSTONE', label: '红石' },
  { value: 'PVE', label: 'PVE' },
  { value: 'PVP', label: 'PVP' },
  { value: 'COMMUNITY', label: '社区' },
  { value: 'MAINTENANCE', label: '维护' },
  { value: 'OTHER', label: '其他' },
]

/** 后端 sort 白名单，改了这里要同步 api-reference 的 activity 章节。 */
const SORTS = [
  { value: 'createdAt_desc', label: '最新创建' },
  { value: 'startAt_asc', label: '开始时间 · 早到晚' },
  { value: 'startAt_desc', label: '开始时间 · 晚到早' },
  { value: 'publishedAt_desc', label: '最近发布' },
]

export function ActivityListPage() {
  const { page, pageSize, goTo, reset } = usePagination({ defaultPageSize: PAGE_SIZE })
  const [input, setInput] = useState('')
  const [keyword, setKeyword] = useState('')
  const [type, setType] = useState('')
  const [sort, setSort] = useState('createdAt_desc')
  const [reloadKey, setReloadKey] = useState(0)
  const [creating, setCreating] = useState(false)
  /** 「我的报名」抽屉：报名留下后果（名额 / 签到），报完必须能查能退 */
  const [myOpen, setMyOpen] = useState(false)
  const [notice, setNotice] = useState('')
  const role = useAuthStore((state) => state.user?.role)
  const canStaff = role === 'HELPER' || role === 'ADMIN' || role === 'OWNER'
  const navigate = useNavigate()
  const { data, loading, error, run } = useRequest<PageResult<ActivityItem>>()

  useEffect(() => {
    run(() => getActivities({
      page,
      pageSize,
      keyword: keyword || undefined,
      type: type || undefined,
      sort,
    }) as unknown as Promise<PageResult<ActivityItem>>)
  }, [run, page, pageSize, keyword, type, sort, reloadKey])

  const submit = (event: FormEvent) => {
    event.preventDefault()
    const next = input.trim()
    if (next === keyword) return
    setKeyword(next)
    // 检索条件变化后从第一页重新看，页码留在旧值会直接越界
    reset()
  }

  return (
    <PageLayout variant="public">
      <div className="mx-auto max-w-3xl">
        <header className="mb-8">
          <p className="font-display text-[11px] tracking-[0.4em] text-text-muted">EVENTS</p>
          <h1 className="mt-2 flex items-center gap-2 font-display text-2xl text-indigo">
            <Seal text="动" />
            活动
          </h1>
          <p className="mt-3 max-w-2xl text-sm leading-relaxed text-text-secondary">
            服务器活动的报名安排、举办时间与结果发布。
          </p>
          {Boolean(role) && (
            <button
              type="button"
              className="mt-3 mr-2 rounded-sm border border-rim px-2.5 py-1 text-[12px] text-text-secondary transition-colors hover:border-indigo hover:text-indigo"
              onClick={() => {
                setNotice('')
                setMyOpen(true)
              }}
            >
              我的报名
            </button>
          )}
          {notice && <p className="mt-3 text-[12.5px] text-jade">{notice}</p>}
          {canStaff && (
            <button
              type="button"
              className="mt-4 rounded-sm border border-rim px-3 py-1 text-xs text-text-secondary hover:border-indigo hover:text-indigo"
              onClick={() => setCreating(true)}
            >
              新建活动
            </button>
          )}
          <InkStroke className="mt-5" />
        </header>

        <form role="search" onSubmit={submit} className="mb-6 flex flex-wrap gap-2">
          <input
            type="search"
            value={input}
            onChange={(event) => setInput(event.target.value)}
            placeholder="按活动名称检索"
            aria-label="按活动名称检索"
            className="min-w-0 flex-1 rounded-md border border-rim bg-surface px-3 py-2 text-sm text-text-primary outline-none transition-colors placeholder:text-text-muted focus:border-indigo"
          />
          <button type="submit" className="btn-ink px-4 py-1.5 text-sm">检索</button>
          {keyword && (
            <button
              type="button"
              onClick={() => { setInput(''); setKeyword(''); reset() }}
              className="btn-ink-ghost px-3 py-1.5 text-xs"
            >
              清除
            </button>
          )}
        </form>

        <div className="mb-5 flex flex-wrap items-center gap-2">
          {ACTIVITY_TYPES.map((option) => (
            <button
              key={option.value || 'all'}
              type="button"
              className={`border px-3 py-1.5 text-xs transition-colors ${
                type === option.value ? 'border-indigo bg-indigo/10 text-indigo' : 'border-rim text-text-muted hover:border-indigo'
              }`}
              onClick={() => { setType(option.value); reset() }}
            >
              {option.label}
            </button>
          ))}
          <select
            aria-label="活动排序"
            className="ml-auto rounded-md border border-rim bg-surface px-2 py-1.5 text-xs text-text-primary outline-none focus:border-indigo"
            value={sort}
            onChange={(event) => { setSort(event.target.value); reset() }}
          >
            {SORTS.map((option) => (
              <option key={option.value} value={option.value}>{option.label}</option>
            ))}
          </select>
        </div>

        {/* 页码与总数取自响应 total：只有一页时 Pagination 不渲染，这一行保证页码始终可见 */}
        {!loading && !error && !!data && data.total > 0 && (
          <p className="mb-4 text-xs text-text-muted">
            共 {data.total} 个活动 · 第 {page} / {Math.max(1, Math.ceil(data.total / pageSize))} 页
            {keyword && <> · 检索「{keyword}」</>}
          </p>
        )}

        {loading && <LoadingState text="正在加载活动" />}
        {!loading && error && (
          <ErrorState message="活动加载失败" onRetry={() => setReloadKey((key) => key + 1)} />
        )}
        {!loading && !error && data && data.items.length === 0 && (
          <EmptyState
            title={keyword || type ? '没有匹配的活动' : '暂无活动'}
            text={keyword || type
              ? '当前筛选条件下一场活动都没有，换个类型、换个关键词，或者看全部活动。'
              : '当前没有公开的活动安排，新的活动会在这里开放报名。'}
            action={keyword || type ? (
              <button
                type="button"
                onClick={() => { setInput(''); setKeyword(''); setType(''); reset() }}
                className="btn-ink-ghost px-4 py-1.5 text-xs"
              >
                查看全部活动
              </button>
            ) : undefined}
          />
        )}
        {!loading && !error && !!data?.items.length && (
          <ol className="space-y-3">
            {data.items.map((activity, i) => {
              const open = isActivityRegistrationOpen(activity.status, activity.registrationOpenAt, activity.registrationCloseAt)
              const range = formatRange(activity.startAt, activity.endAt)
              return (
                <RevealOnScroll as="li" key={activity.activityId} delay={(i % 6) * 60}>
                  <Link to={`${ROUTES.ACTIVITIES}/${activity.activityId}`} className="group block panel-ink p-5 transition-colors hover:border-indigo">
                    <div className="flex flex-wrap items-baseline gap-x-3 gap-y-1">
                      <h2 className="font-display text-lg text-text-primary transition-colors group-hover:text-indigo">{activity.title}</h2>
                      <span className="text-xs text-text-muted">{activityStatusLabel(activity.status)}</span>
                      {/* 状态本身已经写着「报名中」时不再重复一个绿字 */}
                      {open && activityStatusLabel(activity.status) !== '报名中' && <span className="text-xs text-jade">报名中</span>}
                    </div>
                    {activity.summary && (
                      <p className="mt-2 text-sm leading-relaxed text-text-secondary">{leadSentence(activity.summary)}</p>
                    )}
                    <div className="mt-3 flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-text-muted">
                      {range && <span>{range}</span>}
                      {textOf(activity.locationText) && <span>{textOf(activity.locationText)}</span>}
                    </div>
                  </Link>
                </RevealOnScroll>
              )
            })}
          </ol>
        )}

        {!!data && data.total > pageSize && (
          <Pagination page={page} pageSize={pageSize} total={data.total} onChange={goTo} />
        )}
      </div>
      {creating && (
        <ActivityCreateDrawer
          onClose={() => setCreating(false)}
          onCreated={(activity) => {
            setCreating(false)
            setReloadKey((key) => key + 1)
            if (activity?.activityId) navigate(`${ROUTES.ACTIVITIES}/${activity.activityId}`)
          }}
        />
      )}
      {myOpen && (
        <MyRegistrationsDrawer
          onClose={() => setMyOpen(false)}
          onNotice={(message) => {
            setMyOpen(false)
            setNotice(message)
          }}
        />
      )}
    </PageLayout>
  )
}
