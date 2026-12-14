/**
 * 成员详情页 — 名录里点开某个人的公开档案（2026-12-08 新增）。
 *
 * 来源接口 `GET /profile/members/{memberId}`，只返回 `visibility=PUBLIC` 且状态
 * ACTIVE/INACTIVE/SUSPENDED 的档案；不公开的档案后端回 43213，这里翻成一句人话，
 * 不把错误码甩给访客。
 *
 * 字段口径（后端 `publicDetail`）：bio 是完整正文，milestones / workSnapshots 已经
 * 在后端按 `publicVisible` 过滤过，前端不再筛一遍 —— 两边都筛容易一边改了另一边忘。
 */
import { useEffect, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { BackNav } from '../../components/content/BackNav'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { useRequest } from '../../hooks/useRequest'
import { getMemberDetail } from '../../api/modules/public'
import { MemberProfileEditor } from '../../components/profile/MemberProfileEditor'
import { useAuthStore } from '../../store/authStore'
import { describeApiError } from '../../api/errorMessages'
import { ROUTES } from '../../constants/routes'

/** 后端 `groupSummary` 的形状 */
interface MemberGroupView {
  id?: string
  name?: string
  description?: string
}

interface MemberMilestoneView {
  id?: string
  type?: string
  title?: string
  description?: string
  happenedAt?: string
}

interface MemberWorkView {
  id?: string
  type?: string
  title?: string
  summary?: string
  coverUrl?: string
}

interface MemberDetailView {
  memberId?: string
  displayName?: string
  avatarUrl?: string
  minecraftId?: string
  skinUrl?: string
  group?: MemberGroupView | null
  status?: string
  /** 2026-12-09：官网在线（5 分钟内有请求），后端 publicSummary 统一给。 */
  onlineNow?: boolean
  /** 2026-12-09：正在哪台服玩；不在游戏里时为 null。 */
  playingNow?: { serverName?: string; playerName?: string; joinedAt?: string } | null
  joinedAt?: string
  bio?: string
  reviewDirection?: string
  modpackTags?: string[]
  featuredWorkCount?: number
  milestoneCount?: number
  milestones?: MemberMilestoneView[]
  workSnapshots?: MemberWorkView[]
  activitySummary?: {
    eventsJoined?: number
    eventsAttended?: number
    awardsWon?: number
    lastParticipatedAt?: string | null
  } | null
  contributionSummary?: {
    works?: number
    milestones?: number
    memberSinceDays?: number
  } | null
  /**
   * 能不能给这个人发私信，由后端算好（2026-12-14）。
   *
   * 判定条件在服务端一处：已登录 && 这人确实有账号 && 不是自己。
   * 前端**不许**自己拼「登录了没有 / 是不是本人」—— 公开详情不下发 userId，
   * 压根拿不到判断依据；两边各拼一套必然一边改一边漏。
   */
  canMessage?: boolean
}

const STATUS_LABEL: Record<string, string> = {
  ACTIVE: '成员',
  INACTIVE: '暂离',
  SUSPENDED: '停用',
}

function MemberAvatarLarge({ member }: { member: MemberDetailView }) {
  const [broken, setBroken] = useState(false)
  const showImage = Boolean(member.avatarUrl) && !broken

  return (
    <div className="w-20 h-20 rounded-full border border-rim bg-surface-light flex items-center justify-center overflow-hidden shrink-0">
      {showImage ? (
        <img
          src={member.avatarUrl}
          alt={`${member.displayName ?? '成员'} 的头像`}
          className="w-full h-full object-cover"
          onError={() => setBroken(true)}
        />
      ) : (
        <span className="font-display text-2xl text-indigo">
          {(member.displayName ?? '?').trim().charAt(0) || '?'}
        </span>
      )}
    </div>
  )
}

/** 一行「标签 — 取值」，左右对齐；标签固定宽度，值太长就换行 */
function FactRow({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="flex gap-3 py-1.5 border-b border-rim/40 last:border-0">
      <span className="text-[10.5px] tracking-[0.14em] text-text-muted shrink-0 w-[4.5em] pt-0.5">
        {label}
      </span>
      <span className="text-[12.5px] leading-relaxed text-text-secondary min-w-0 break-words">
        {children}
      </span>
    </div>
  )
}

export function MemberDetailPage() {
  const { memberId } = useParams<{ memberId: string }>()
  const navigate = useNavigate()
  const { data, loading, error, run } = useRequest<MemberDetailView>()

  useEffect(() => {
    if (!memberId) return
    void run(() => getMemberDetail(memberId) as Promise<MemberDetailView>)
  }, [memberId, run])

  const role = useAuthStore((s) => s.user?.role)
  const canManage = role === 'ADMIN' || role === 'OWNER'
  const [editing, setEditing] = useState(false)

  const member = data ?? null
  const milestones = member?.milestones ?? []
  const works = member?.workSnapshots ?? []

  return (
    <PageLayout variant="public">
      <div className="relative">
        <BackNav to={ROUTES.MEMBERS} label="成员名录" />

        {loading && <LoadingState />}

        {!loading && error && (
          <ErrorState
            message={
              error.code === 43213
                ? '这个成员的档案没有公开，或已不再公开。'
                : error.code < 0
                  ? '网络异常，请检查连接后重试'
                  : describeApiError(error.code, error.message)
            }
            onRetry={() => memberId && run(() => getMemberDetail(memberId) as Promise<MemberDetailView>)}
          />
        )}

        {!loading && !error && member && (
          <article className="max-w-3xl">
            <header className="flex items-start gap-5 pb-5 border-b border-rim">
              <MemberAvatarLarge member={member} />
              <div className="min-w-0 flex-1">
                <h1 className="font-display text-2xl text-text-primary">
                  {member.displayName || '未命名成员'}
                </h1>
                <div className="flex items-center gap-2 flex-wrap mt-1.5">
                  {member.group?.name && (
                    <span className="text-[10px] px-1.5 py-0.5 border border-rim text-ochre">
                      {member.group.name}
                    </span>
                  )}
                  {member.status && (
                    <span className="text-[10px] text-text-muted">
                      {STATUS_LABEL[member.status] ?? member.status}
                    </span>
                  )}
                  {member.joinedAt && (
                    <span className="text-[10px] text-text-muted">
                      <TimeDisplay iso={member.joinedAt} /> 加入
                    </span>
                  )}
                </div>
              </div>
              {member.canMessage === true && (
                <button
                  type="button"
                  onClick={() => navigate(`${ROUTES.MESSAGES}?peer=${encodeURIComponent(member.memberId ?? '')}`)}
                  className="shrink-0 text-[11px] px-2.5 py-1 border border-rim text-text-secondary hover:border-ochre hover:text-ochre transition-colors"
                >
                  发私信
                </button>
              )}
              {canManage && (
                <button
                  type="button"
                  onClick={() => setEditing(true)}
                  className="shrink-0 text-[11px] px-2.5 py-1 border border-rim text-text-secondary hover:border-indigo hover:text-indigo transition-colors"
                >
                  编辑档案
                </button>
              )}
            </header>

            <div className="grid gap-6 md:grid-cols-[1fr_16rem] mt-5">
              <div className="min-w-0">
                <section>
                  <h2 className="text-[11px] tracking-[0.18em] text-text-muted mb-2">简介</h2>
                  {member.bio ? (
                    <p className="text-[13px] leading-[1.75] text-text-secondary whitespace-pre-wrap">
                      {member.bio}
                    </p>
                  ) : (
                    <p className="text-[12px] text-text-muted">这位成员还没有写简介。</p>
                  )}
                </section>

                <section className="mt-7">
                  <h2 className="text-[11px] tracking-[0.18em] text-text-muted mb-2">
                    里程碑 <span className="tabular-nums">({milestones.length})</span>
                  </h2>
                  {milestones.length === 0 ? (
                    <p className="text-[12px] text-text-muted">还没有公开的里程碑。</p>
                  ) : (
                    <ol className="border-l border-rim pl-4 space-y-3">
                      {milestones.map((item, index) => (
                        <li key={item.id ?? index} className="relative">
                          <span className="absolute -left-[21px] top-[6px] w-1.5 h-1.5 rounded-full bg-ochre/70" />
                          <p className="text-[13px] text-text-primary">{item.title || '未命名'}</p>
                          {item.happenedAt && (
                            <p className="text-[10px] text-text-muted mt-0.5">
                              <TimeDisplay iso={item.happenedAt} />
                            </p>
                          )}
                          {item.description && (
                            <p className="text-[12px] text-text-secondary mt-1 leading-relaxed">
                              {item.description}
                            </p>
                          )}
                        </li>
                      ))}
                    </ol>
                  )}
                </section>

                <section className="mt-7">
                  <h2 className="text-[11px] tracking-[0.18em] text-text-muted mb-2">
                    作品 <span className="tabular-nums">({works.length})</span>
                  </h2>
                  {works.length === 0 ? (
                    <p className="text-[12px] text-text-muted">还没有公开的作品。</p>
                  ) : (
                    <div className="grid gap-3 sm:grid-cols-2">
                      {works.map((item, index) => (
                        <div key={item.id ?? index} className="panel-ink p-3">
                          {item.coverUrl && (
                            <img
                              src={item.coverUrl}
                              alt={item.title || '作品封面'}
                              className="w-full h-28 object-cover border border-rim mb-2"
                              loading="lazy"
                            />
                          )}
                          <p className="text-[13px] text-text-primary">{item.title || '未命名'}</p>
                          {item.summary && (
                            <p className="text-[11.5px] text-text-muted mt-1 leading-relaxed line-clamp-3">
                              {item.summary}
                            </p>
                          )}
                        </div>
                      ))}
                    </div>
                  )}
                </section>
              </div>

              <aside className="min-w-0">
                {/* 2026-12-09 花蝉：正在玩哪台服对别人也有用 —— 用来找人。
                    所以做成一张卡片，把「在哪台服、游戏里叫什么」一起写出来，
                    而不是只在标签上挂一句「正在游玩」。 */}
                {member.playingNow && (
                  <div className="mb-3 border border-jade/30 bg-jade/[0.06] p-3.5">
                    <p className="text-[10px] tracking-[0.18em] text-jade">正在游玩</p>
                    <p className="mt-1.5 text-[13px] text-text-primary">
                      {member.playingNow.serverName || '游戏服'}
                    </p>
                    <p className="mt-1 text-[11.5px] leading-relaxed text-text-secondary">
                      游戏里叫{' '}
                      <span className="text-text-primary">
                        {member.playingNow.playerName || member.minecraftId || '—'}
                      </span>
                      ，想找他直接进这台服就行。
                    </p>
                  </div>
                )}
                <div className="panel-ink p-4">
                  <h2 className="text-[11px] tracking-[0.18em] text-text-muted mb-1">档案</h2>
                  <FactRow label="官网">
                    {member.onlineNow ? (
                      <span className="text-jade">在线</span>
                    ) : (
                      <span className="text-text-muted">离线</span>
                    )}
                  </FactRow>
                  <FactRow label="游戏 ID">
                    {member.minecraftId || <span className="text-text-muted">未登记</span>}
                  </FactRow>
                  <FactRow label="组别">
                    {member.group?.name || <span className="text-text-muted">未分组</span>}
                  </FactRow>
                  <FactRow label="作品数">{member.featuredWorkCount ?? works.length}</FactRow>
                  <FactRow label="里程碑">{member.milestoneCount ?? milestones.length}</FactRow>
                  {member.activitySummary && (
                    <FactRow label="活动">
                      {member.activitySummary.eventsJoined ?? 0} 次
                      {member.activitySummary.awardsWon
                        ? ` · 获奖 ${member.activitySummary.awardsWon}`
                        : ''}
                    </FactRow>
                  )}
                  {member.contributionSummary && (
                    <FactRow label="加入">
                      {member.contributionSummary.memberSinceDays ?? 0} 天
                    </FactRow>
                  )}
                  {member.reviewDirection && (
                    <FactRow label="方向">{member.reviewDirection}</FactRow>
                  )}
                  {Boolean(member.modpackTags?.length) && (
                    <FactRow label="偏好">
                      <span className="flex flex-wrap gap-1">
                        {member.modpackTags!.map((tag) => (
                          <span key={tag} className="text-[10px] px-1.5 py-0.5 border border-rim text-text-muted">
                            {tag}
                          </span>
                        ))}
                      </span>
                    </FactRow>
                  )}
                </div>
              </aside>
            </div>
          </article>
        )}
      </div>

      {editing && data?.memberId && (
        <MemberProfileEditor
          memberId={data.memberId}
          onClose={() => setEditing(false)}
          onSaved={() => {
            setEditing(false)
            if (memberId) void run(() => getMemberDetail(memberId) as Promise<MemberDetailView>)
          }}
        />
      )}
    </PageLayout>
  )
}
