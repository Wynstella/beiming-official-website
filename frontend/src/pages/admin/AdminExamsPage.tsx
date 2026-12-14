/**
 * 管理员考核后台 —— 待批阅队列 + 答卷判分 + 放行重考 + 剔除考核资格。
 *
 * 队列按来源分两段：
 * - 即时考核（`origin=IMMEDIATE`）：玩家提交入服申请后后端自动发卷；
 * - 统一考试（`origin=UNIFIED`）：管理员从本页「统一发卷」按一批申请主动开卷。
 *
 * 统一发卷只给 ADMIN / OWNER：它决定谁进入考核流程，比阅卷重。出卷逻辑与即时考核完全共用，
 * 两轮制闸门同样生效 —— 没通过通用卷的人，管理员也发不出方向卷（会进 skipped 报 43917）。
 *
 * 权限：判分（manual-review）HELPER 起；放行重考、剔除考核资格只给 ADMIN / OWNER。
 * 剔除资格只重置这一场的成绩（本场改回 FAILED 并直接允许重考），
 * 不碰 profile 的 REMOVED —— 那是踢出成员、整套重审，比这个大得多。
 */
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { usePermissions } from '../../hooks/usePermissions'
import { describeApiError } from '../../api/errorMessages'
import { ApiError } from '../../types/api'
import {
  allowExamRetake,
  createUnifiedExamSessions,
  getAdminExamSession,
  getAdminExamSessions,
  manualReviewExam,
  revokeExamQualification,
} from '../../api/modules/account'
import type { UnifiedIssueResult } from '../../api/modules/account'
import type { ExamSessionDetailView, ExamSessionView } from '../../types/view-models'

const PAGE_SIZE = 20

const PENDING_STATUSES = 'PENDING_MANUAL_REVIEW,SUPPLEMENT_SUBMITTED'

const STATUS_LABELS: Record<string, string> = {
  IN_PROGRESS: '答题中',
  PENDING_MANUAL_REVIEW: '待阅卷',
  NEEDS_SUPPLEMENT: '待补充',
  SUPPLEMENT_SUBMITTED: '补充已交',
  AUTO_PASSED: '自动通过',
  AUTO_FAILED: '自动未过',
  MANUAL_PASSED: '阅卷通过',
  MANUAL_FAILED: '阅卷未过',
  EXPIRED: '已过期',
  CANCELLED: '已取消',
}

const DIRECTION_LABELS: Record<string, string> = {
  REDSTONE: '红石',
  // 2026-12-08 花蝉定：生电四个方向是红石/建筑/后勤/见习。
  // LATE_GAME 后端枚举值不变（题库模板叫「生电服准入考核·后勤向」），只改显示名。
  LATE_GAME: '后勤',
  BUILDING: '建筑',
  GENERAL: '通用',
  TRAINEE: '见习',
  COMMUNITY: '交流',
}

const ATTEMPT_LABELS: Record<string, string> = {
  FIRST_TIME: '首次',
  RECHECK: '复查',
}

const TYPE_LABELS: Record<string, string> = {
  SINGLE_CHOICE: '单选',
  MULTIPLE_CHOICE: '多选',
  TRUE_FALSE: '判断',
  SHORT_TEXT: '问答',
}

function describeError(error: unknown): string {
  if (error instanceof ApiError) return describeApiError(error.code, error.message)
  return '请求失败，请稍后重试。'
}

function newKey(prefix: string) {
  return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`
}

export function AdminExamsPage() {
  const [searchParams] = useSearchParams()
  const { hasRole } = usePermissions()
  const canReview = hasRole('HELPER')
  const canManage = hasRole('ADMIN')
  // hasRole 是「>= 该角色」的语义，所以 hasRole('ADMIN') 同时覆盖 OWNER。
  // 统一发卷只给这两档：它决定谁进入考核流程，比阅卷重。
  const canIssue = hasRole('ADMIN')

  const [origin, setOrigin] = useState<'IMMEDIATE' | 'UNIFIED'>('IMMEDIATE')
  const [onlyPending, setOnlyPending] = useState(true)
  const [keyword, setKeyword] = useState('')
  const [page, setPage] = useState(1)

  const [items, setItems] = useState<ExamSessionView[]>([])
  const [total, setTotal] = useState(0)
  const [loading, setLoading] = useState(true)
  const [listError, setListError] = useState<string | null>(null)

  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [detail, setDetail] = useState<ExamSessionDetailView | null>(null)
  const [detailLoading, setDetailLoading] = useState(false)
  const [detailError, setDetailError] = useState<string | null>(null)

  const [scores, setScores] = useState<Record<string, string>>({})
  const [reviewResult, setReviewResult] = useState<'PASSED' | 'FAILED'>('PASSED')
  const [publicComment, setPublicComment] = useState('')
  const [internalNote, setInternalNote] = useState('')
  const [reason, setReason] = useState('')
  const [busy, setBusy] = useState(false)

  // 统一发卷面板。默认收起 —— 它是低频操作，平时不占版面。
  const [issueOpen, setIssueOpen] = useState(false)
  const [issueStage, setIssueStage] = useState<'GENERAL' | 'DIRECTION'>('GENERAL')
  const [issueIds, setIssueIds] = useState('')
  const [issueReason, setIssueReason] = useState('')
  const [issueBusy, setIssueBusy] = useState(false)
  const [issueError, setIssueError] = useState<string | null>(null)
  const [issueResult, setIssueResult] = useState<UnifiedIssueResult | null>(null)
  const [issueKey, setIssueKey] = useState(() => newKey('unified'))
  const [actionError, setActionError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)

  const load = useCallback(async () => {
    setLoading(true)
    setListError(null)
    try {
      const data = await getAdminExamSessions({
        origin,
        ...(onlyPending ? { status: PENDING_STATUSES } : {}),
        ...(keyword.trim() ? { keyword: keyword.trim() } : {}),
        page,
        pageSize: PAGE_SIZE,
        sort: 'submittedAt_desc',
      })
      setItems(data.items ?? [])
      setTotal(data.total ?? 0)
    } catch (error) {
      // 加载失败绝不能显示成空队列：管理员会以为真的没人交卷。
      setListError(describeError(error))
      setItems([])
      setTotal(0)
    } finally {
      setLoading(false)
    }
  }, [origin, onlyPending, keyword, page])

  useEffect(() => {
    void load()
  }, [load])

  /** 把粘贴进来的申请 ID 拆开：换行、逗号、顿号、分号、空格都当分隔符，顺便去重去空。 */
  const parseIssueIds = (raw: string) =>
    Array.from(
      new Set(
        raw
          .split(/[\s,，、;；]+/)
          .map((item) => item.trim())
          .filter(Boolean),
      ),
    )

  const submitUnified = async () => {
    const applications = parseIssueIds(issueIds)
    if (applications.length === 0) {
      setIssueError('先填要发卷的申请 ID，一行一个或逗号隔开都行。')
      return
    }
    if (!issueReason.trim()) {
      setIssueError('要写一句发卷原因，它会进审计记录。')
      return
    }
    setIssueBusy(true)
    setIssueError(null)
    setIssueResult(null)
    try {
      const result = await createUnifiedExamSessions({
        stage: issueStage,
        applications,
        reason: issueReason.trim(),
        // 后端硬校验 8~80 位。带上本次的随机段，同一批重新提交不会因 idempotency 被当成重复、
        // 也不会因为换了一批人却复用了旧 key 而拿到上一次的结果。
        idempotencyKey: issueKey,
      })
      setIssueResult(result)
      setNotice(`统一发卷完成：成功 ${result.issuedTotal} 场，跳过 ${result.skippedTotal} 条。`)
      // 发完立刻刷新列表，新场次当场可见，不用手动刷页面。
      void load()
      setIssueKey(newKey('unified'))
    } catch (err) {
      setIssueError(describeError(err))
    } finally {
      setIssueBusy(false)
    }
  }

  const open = useCallback(async (sessionId: string) => {
    setSelectedId(sessionId)
    setDetail(null)
    setDetailError(null)
    setScores({})
    setReviewResult('PASSED')
    setPublicComment('')
    setInternalNote('')
    setReason('')
    setActionError(null)
    setNotice(null)
    setDetailLoading(true)
    try {
      setDetail(await getAdminExamSession(sessionId))
    } catch (error) {
      setDetailError(describeError(error))
    } finally {
      setDetailLoading(false)
    }
  }, [])

  // 从通知点进来会带 ?session=xxx：直接开那一场。用 ref 记已消费的 id，
  // 免得列表刷新引起的重渲染又把它重新打开一遍（知识库：意图参数只消费一次）。
  const autoOpened = useRef<string | null>(null)
  useEffect(() => {
    const id = searchParams.get('session')
    if (!id || autoOpened.current === id) return
    autoOpened.current = id
    void open(id)
  }, [searchParams, open])

  const questions = detail?.paper?.questions ?? []
  const shortQuestions = useMemo(
    () => questions.filter((question) => question.type === 'SHORT_TEXT'),
    [questions],
  )
  const answerMap = useMemo(
    () => new Map((detail?.answerSheet?.answers ?? []).map((answer) => [answer.questionId, answer])),
    [detail],
  )

  const objectiveScore = detail?.scoreSummary?.objectiveScore ?? 0
  const manualTotal = shortQuestions.reduce((sum, question) => {
    const raw = scores[question.questionId]
    const value = raw === undefined || raw === '' ? 0 : Number(raw)
    return sum + (Number.isFinite(value) ? value : 0)
  }, 0)
  const totalScore = objectiveScore + manualTotal
  const passScore = detail?.scoreSummary?.passScore ?? null

  const scoreInvalid = shortQuestions.some((question) => {
    const raw = scores[question.questionId]
    if (raw === undefined || raw === '') return true
    const value = Number(raw)
    return !Number.isFinite(value) || value < 0 || value > (question.score ?? 0)
  })

  const reviewable = detail
    ? detail.status === 'PENDING_MANUAL_REVIEW' || detail.status === 'SUPPLEMENT_SUBMITTED'
    : false
  const canAllowRetake = detail?.result === 'FAILED' && !detail?.retakeAuthorized
  const canRevoke = detail?.result === 'PASSED'

  const submitReview = async () => {
    if (!detail) return
    if (!reason.trim()) {
      setActionError('处理说明必填，会写进审计记录。')
      return
    }
    if (shortQuestions.length === 0) {
      setActionError('本卷没有需要人工评分的题目，无法提交阅卷。')
      return
    }
    if (scoreInvalid) {
      setActionError('请为每道简答题打出 0 到该题满分之间的整数分。')
      return
    }
    if (!publicComment.trim()) {
      setActionError('请填写评语，考生可以看到这段内容。')
      return
    }
    setBusy(true)
    setActionError(null)
    setNotice(null)
    try {
      const updated = await manualReviewExam(detail.sessionId, {
        result: reviewResult,
        publicComment: publicComment.trim(),
        manualScores: shortQuestions.map((question) => ({
          questionId: question.questionId,
          score: Number(scores[question.questionId]),
        })),
        internalNote: internalNote.trim() || undefined,
        reason: reason.trim(),
        idempotencyKey: newKey('review'),
      })
      // 动作响应不含 paper/answerSheet，只拿它取判定结果做文案；详情必须重拉，
      // 否则右侧答卷同样会被冲成「没有题目记录」。
      await open(detail.sessionId)
      setPublicComment('')
      setInternalNote('')
      setReason('')
      // 后端在「选了通过但总分不到线」时会改成未通过，文案以返回值为准。
      setNotice(
        updated.result === 'PASSED'
          ? `阅卷已提交，考生通过（总分 ${updated.scoreSummary?.totalScore ?? totalScore}）。`
          : `阅卷已提交，考生未通过（总分 ${updated.scoreSummary?.totalScore ?? totalScore}，及格线 ${passScore ?? '—'}）。`,
      )
      await load()
    } catch (error) {
      setActionError(describeError(error))
    } finally {
      setBusy(false)
    }
  }

  const allowRetake = async () => {
    if (!detail) return
    if (!reason.trim()) {
      setActionError('放行重考要写处理说明，会进审计。')
      return
    }
    setBusy(true)
    setActionError(null)
    setNotice(null)
    try {
      await allowExamRetake(detail.sessionId, {
        idempotencyKey: newKey('retake'),
        reason: reason.trim(),
      })
      // 动作响应只是状态快照，不含 paper / answerSheet；直接 setDetail 会把右侧答卷冲成
      // 「这份卷子没有题目记录」。重新拉一次完整详情，题目和考生作答都还在。
      await open(detail.sessionId)
      setReason('')
      setNotice('已放行，考生可以再开一次卷。')
      await load()
    } catch (error) {
      setActionError(describeError(error))
    } finally {
      setBusy(false)
    }
  }

  const revokeQualification = async () => {
    if (!detail) return
    if (!reason.trim()) {
      setActionError('剔除考核资格要写处理说明，会进审计。')
      return
    }
    setBusy(true)
    setActionError(null)
    setNotice(null)
    try {
      await revokeExamQualification(detail.sessionId, {
        idempotencyKey: newKey('revoke'),
        reason: reason.trim(),
      })
      // 同放行重考：动作响应不含答卷，必须重拉，否则右侧立刻变成「没有题目记录」。
      await open(detail.sessionId)
      setReason('')
      setNotice('本场成绩已作废，考生重新考核即可；成员身份没有变动。')
      await load()
    } catch (error) {
      setActionError(describeError(error))
    } finally {
      setBusy(false)
    }
  }

  /**
   * 通用卷和方向卷是两轮完全不同的考试：通用卷考完才轮到选方向、方向卷才定服型，
   * 混在一个平铺列表里，管理员看不出谁该先批。按 stage 分两段列。
   *
   * 缺省按 DIRECTION 处理 —— V36 迁移之前产生的场次都没有 stage，它们本来就是方向卷。
   */
  const grouped = useMemo(() => {
    const general = items.filter((item) => (item.stage ?? 'DIRECTION') === 'GENERAL')
    const direction = items.filter((item) => (item.stage ?? 'DIRECTION') !== 'GENERAL')
    return [
      { key: 'GENERAL', label: '通用卷', hint: '所有人先考这场，过了才能选方向', rows: general },
      { key: 'DIRECTION', label: '方向卷', hint: '按所选方向作答，决定进哪个服', rows: direction },
    ].filter((group) => group.rows.length > 0)
  }, [items])

  const totalPages = Math.max(1, Math.ceil(total / PAGE_SIZE))

  return (
    <PageLayout variant="admin">
      <h1 className="mb-2 flex items-center gap-2 font-display text-2xl text-indigo">
        <Seal text="考" />
        考核后台
      </h1>
      <p className="mb-4 text-sm text-text-muted">
        玩家交卷后进入待阅卷队列，判分后结果立刻生效。没过的人默认不能再开卷，
        要么「放行重考」，要么「剔除考核资格」——后者只作废这一场的成绩，不动成员身份。
      </p>
      <InkStroke className="mb-4" />

      <div className="panel-ink mb-4 flex flex-wrap items-center gap-2 p-3">
        <div className="flex gap-1">
          <button
            className={`border px-3 py-1.5 text-xs ${
              origin === 'IMMEDIATE'
                ? 'border-ochre bg-ochre/10 text-ochre'
                : 'border-rim text-text-muted hover:border-ochre'
            }`}
            onClick={() => {
              setOrigin('IMMEDIATE')
              setPage(1)
            }}
          >
            即时考核
          </button>
          <button
            className={`border px-3 py-1.5 text-xs ${
              origin === 'UNIFIED'
                ? 'border-ochre bg-ochre/10 text-ochre'
                : 'border-rim text-text-muted hover:border-ochre'
            }`}
            onClick={() => {
              setOrigin('UNIFIED')
              setPage(1)
            }}
          >
            统一考试
          </button>
        </div>
        <span className="mx-1 h-4 w-px bg-rim" />
        <button
          className={`border px-3 py-1.5 text-xs ${
            onlyPending
              ? 'border-jade bg-jade/10 text-jade'
              : 'border-rim text-text-muted hover:border-jade'
          }`}
          onClick={() => {
            setOnlyPending(true)
            setPage(1)
          }}
        >
          只看待批阅
        </button>
        <button
          className={`border px-3 py-1.5 text-xs ${
            !onlyPending
              ? 'border-jade bg-jade/10 text-jade'
              : 'border-rim text-text-muted hover:border-jade'
          }`}
          onClick={() => {
            setOnlyPending(false)
            setPage(1)
          }}
        >
          全部场次
        </button>
        {canIssue && (
          <button
            className={`border px-3 py-1.5 text-xs ${
              issueOpen
                ? 'border-ochre bg-ochre/10 text-ochre'
                : 'border-rim text-text-muted hover:border-ochre'
            }`}
            onClick={() => setIssueOpen((open) => !open)}
          >
            {issueOpen ? '收起发卷' : '统一发卷'}
          </button>
        )}
        <input
          className="ml-auto w-48 border border-rim bg-transparent px-2 py-1.5 text-xs text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
          placeholder="搜考生 / 场次号"
          value={keyword}
          onChange={(event) => {
            setKeyword(event.target.value)
            setPage(1)
          }}
        />
        <span className="text-xs text-text-muted">共 {total} 场</span>
      </div>

      {issueOpen && canIssue && (
        <div className="panel-ink mb-4 p-4">
          <h3 className="text-sm text-text-primary">统一发卷</h3>
          <p className="mt-1 text-xs leading-relaxed text-text-muted">
            按 onboarding 申请号给一批人开卷。出卷规则和玩家自己申请时完全相同，
            两轮制闸门照旧——没过通用卷的人发不出方向卷，会进下面的「跳过」清单。
            单个申请不通过不会让整批失败。
          </p>

          <div className="mt-3 flex gap-1">
            <button
              className={`border px-3 py-1.5 text-xs ${
                issueStage === 'GENERAL'
                  ? 'border-ochre bg-ochre/10 text-ochre'
                  : 'border-rim text-text-muted hover:border-ochre'
              }`}
              onClick={() => setIssueStage('GENERAL')}
            >
              通用卷（所有人先考）
            </button>
            <button
              className={`border px-3 py-1.5 text-xs ${
                issueStage === 'DIRECTION'
                  ? 'border-ochre bg-ochre/10 text-ochre'
                  : 'border-rim text-text-muted hover:border-ochre'
              }`}
              onClick={() => setIssueStage('DIRECTION')}
            >
              方向卷（按所选方向）
            </button>
          </div>

          <textarea
            className="mt-3 h-24 w-full border border-rim bg-transparent px-2 py-1.5 text-xs text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
            placeholder="一行一个申请号，也可以逗号隔开：app-2001, app-2002"
            value={issueIds}
            onChange={(event) => setIssueIds(event.target.value)}
          />

          <label className="mt-3 block text-xs text-text-muted" htmlFor="issue-reason">
            发卷原因（必填，会写进审计记录）
          </label>
          <div className="mt-1 flex flex-wrap items-center gap-2">
            <input
              id="issue-reason"
              className="min-w-[16rem] flex-1 border border-rim bg-transparent px-2 py-1.5 text-xs text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
              placeholder="例如：12 月批次新成员统一开考"
              value={issueReason}
              onChange={(event) => setIssueReason(event.target.value)}
            />
            <button
              className="border border-jade px-4 py-1.5 text-xs text-jade hover:bg-jade/10 disabled:opacity-50"
              disabled={issueBusy}
              onClick={() => void submitUnified()}
            >
              {issueBusy ? '发卷中…' : '发卷'}
            </button>
          </div>

          {issueError && <p className="mt-2 text-xs text-oxblood">{issueError}</p>}

          {issueResult && (
            <div className="mt-3 border-t border-rim pt-3">
              <p className="text-xs text-text-muted">
                本次 {issueResult.stage === 'GENERAL' ? '通用卷' : '方向卷'}：
                成功 {issueResult.issuedTotal} 场，跳过 {issueResult.skippedTotal} 条。
              </p>
              {issueResult.issued.length > 0 && (
                <ul className="mt-2 space-y-1">
                  {issueResult.issued.map((row) => (
                    <li key={row.sessionId} className="text-xs text-jade">
                      ✓ {row.sessionId} · {row.displayNameSnapshot ?? '—'}
                    </li>
                  ))}
                </ul>
              )}
              {issueResult.skipped.length > 0 && (
                <ul className="mt-2 space-y-1">
                  {issueResult.skipped.map((row) => (
                    <li key={row.applicationId} className="text-xs text-oxblood">
                      ✗ {row.applicationId} · {row.code} {row.message}
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}
        </div>
      )}

      {listError && (
        <div className="panel-ink mb-3 flex items-center justify-between gap-3 p-3">
          <p className="text-sm text-oxblood">{listError}</p>
          <button
            className="shrink-0 border border-rim px-3 py-1 text-xs text-jade hover:border-jade"
            onClick={() => void load()}
          >
            重试
          </button>
        </div>
      )}

      {loading && <LoadingState />}

      {!loading && !listError && items.length === 0 && (
        <EmptyState
          title={
            origin === 'UNIFIED'
              ? '统一考试还没有场次'
              : onlyPending
                ? '没有待批阅的卷子'
                : '这个来源下还没有场次'
          }
          text={
            origin === 'UNIFIED'
              ? '还没有统一发的卷子。点上面的「统一发卷」，按申请号给一批人开卷。'
              : onlyPending
                ? '玩家交卷后会自动出现在这里。'
                : '玩家提交入服申请后才会发卷。'
          }
        />
      )}

      {!loading && !listError && items.length > 0 && (
        <div className="grid gap-4 lg:grid-cols-[21rem_1fr]">
          <div className="panel-ink max-h-[40rem] overflow-auto">
            {grouped.map((group) => (
              <div key={group.key}>
                {/* 分段头 sticky：长队列翻到下半截也知道自己在批哪一轮 */}
                <div className="sticky top-0 z-10 flex items-center justify-between gap-2 border-b border-rim bg-surface px-3 py-1.5">
                  <span className="text-xs font-medium text-ochre">{group.label}</span>
                  <span className="text-caption text-text-muted">
                    {group.rows.length} 场 · {group.hint}
                  </span>
                </div>
                {group.rows.map((item) => (
                  <button
                    key={item.sessionId}
                    className={`block w-full border-b border-rim px-3 py-2 text-left hover:bg-surface ${
                      selectedId === item.sessionId ? 'bg-surface' : ''
                    }`}
                    onClick={() => void open(item.sessionId)}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="truncate text-sm text-text-primary">
                        {item.displayNameSnapshot ?? item.sessionId}
                      </span>
                      <span className="shrink-0 text-xs text-text-muted">
                        {STATUS_LABELS[item.status ?? ''] ?? item.status ?? '—'}
                      </span>
                    </div>
                    <div className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-text-muted">
                      <span>{DIRECTION_LABELS[item.reviewDirection ?? ''] ?? item.reviewDirection ?? '—'}</span>
                      <span>·</span>
                      <span>{ATTEMPT_LABELS[item.attemptType ?? ''] ?? item.attemptType ?? '—'}</span>
                      <span>·</span>
                      <span>{item.sessionId}</span>
                    </div>
                    <div className="mt-1 text-xs text-text-muted">
                      {item.submittedAt ? (
                        <>
                          交卷 <TimeDisplay iso={item.submittedAt} />
                        </>
                      ) : (
                        '还没交卷'
                      )}
                    </div>
                  </button>
                ))}
              </div>
            ))}
          </div>

          <div className="panel-ink p-4">
            {!selectedId && <p className="text-sm text-text-muted">左侧选一场开始阅卷。</p>}
            {detailLoading && <LoadingState />}
            {detailError && <p className="text-sm text-oxblood">{detailError}</p>}

            {detail && !detailLoading && (
              <div className="flex flex-col gap-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="text-sm text-text-primary">
                    {detail.displayNameSnapshot ?? detail.sessionId}
                  </span>
                  <span className="border border-rim px-2 py-0.5 text-xs text-ochre">
                    {STATUS_LABELS[detail.status ?? ''] ?? detail.status ?? '—'}
                  </span>
                </div>
                <p className="text-xs text-text-muted">
                  {detail.sessionId} · 方向{' '}
                  {DIRECTION_LABELS[detail.reviewDirection ?? ''] ?? detail.reviewDirection ?? '—'} ·{' '}
                  {ATTEMPT_LABELS[detail.attemptType ?? ''] ?? detail.attemptType ?? '—'} ·{' '}
                  {detail.origin === 'UNIFIED' ? '统一考试' : '即时考核'}
                  {detail.submittedAt && (
                    <>
                      {' '}
                      · 交卷 <TimeDisplay iso={detail.submittedAt} />
                    </>
                  )}
                </p>

                {detail.qualificationRevocation && (
                  <p className="border border-oxblood/40 bg-oxblood/5 px-3 py-2 text-xs text-oxblood">
                    本场成绩已被剔除（{detail.qualificationRevocation.revokedByDisplayName ?? '管理员'}，
                    <TimeDisplay iso={detail.qualificationRevocation.revokedAt ?? ''} />
                    ）：{detail.qualificationRevocation.reason ?? '未填原因'}
                  </p>
                )}

                <div className="text-xs text-text-muted">
                  客观 {objectiveScore} + 人工 {manualTotal} = 合计 {totalScore}
                  {passScore !== null && <> · 及格线 {passScore}</>}
                </div>

                <div className="max-h-[24rem] overflow-auto border border-rim">
                  {questions.map((question, index) => {
                    const answer = answerMap.get(question.questionId)
                    return (
                      <div key={question.questionId} className="border-b border-rim px-3 py-2 last:border-b-0">
                        <div className="flex items-start justify-between gap-2">
                          <p className="text-sm text-text-primary">
                            {index + 1}. {question.stem}
                          </p>
                          <span className="shrink-0 text-xs text-text-muted">
                            {TYPE_LABELS[question.type ?? ''] ?? question.type} · {question.score} 分
                          </span>
                        </div>
                        <p className="mt-1 text-xs text-text-muted">
                          考生作答：
                          {answer?.textAnswer?.trim()
                            ? answer.textAnswer
                            : answer?.selectedOptionIds?.length
                              ? answer.selectedOptionIds.join('、')
                              : '（未作答）'}
                        </p>
                        {question.type === 'SHORT_TEXT' ? (
                          <div className="mt-2 flex flex-wrap items-center gap-2">
                            <span className="text-xs text-text-muted">本题得分</span>
                            <input
                              className="w-20 border border-rim bg-transparent px-2 py-1 text-xs text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
                              inputMode="numeric"
                              aria-label={`第 ${index + 1} 题得分`}
                              value={scores[question.questionId] ?? ''}
                              onChange={(event) =>
                                setScores({ ...scores, [question.questionId]: event.target.value })
                              }
                            />
                            <span className="text-xs text-text-muted">/ {question.score}</span>
                            {question.referenceAnswer && (
                              <span className="text-xs text-jade">
                                参考答案：{question.referenceAnswer}
                              </span>
                            )}
                          </div>
                        ) : (
                          <p className="mt-1 text-xs text-jade">
                            正确答案：
                            {question.correctOptionIds?.length
                              ? question.correctOptionIds.join('、')
                              : question.referenceAnswer || '—'}
                          </p>
                        )}
                      </div>
                    )
                  })}
                  {questions.length === 0 && (
                    <p className="px-3 py-4 text-xs text-text-muted">这份卷子没有题目记录。</p>
                  )}
                </div>

                {reviewable && (
                  <>
                    <div className="flex flex-wrap items-center gap-3">
                      <label className="flex items-center gap-1 text-xs text-text-muted">
                        <input
                          type="radio"
                          checked={reviewResult === 'PASSED'}
                          onChange={() => setReviewResult('PASSED')}
                        />
                        通过
                      </label>
                      <label className="flex items-center gap-1 text-xs text-text-muted">
                        <input
                          type="radio"
                          checked={reviewResult === 'FAILED'}
                          onChange={() => setReviewResult('FAILED')}
                        />
                        未通过
                      </label>
                      <span className="text-xs text-text-muted">
                        最终结果由后端按「结果 + 总分」判定，不够线会自动记为未通过。
                      </span>
                    </div>

                    <label className="flex flex-col gap-1">
                      <span className="text-xs text-text-muted">评语（考生可见，必填）</span>
                      <textarea
                        className="min-h-[3.5rem] border border-rim bg-transparent px-3 py-2 text-sm text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
                        value={publicComment}
                        onChange={(event) => setPublicComment(event.target.value)}
                      />
                    </label>
                    <label className="flex flex-col gap-1">
                      <span className="text-xs text-text-muted">内部备注（考生看不到，可选）</span>
                      <input
                        className="border border-rim bg-transparent px-3 py-2 text-sm text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
                        value={internalNote}
                        onChange={(event) => setInternalNote(event.target.value)}
                      />
                    </label>
                  </>
                )}

                <label className="flex flex-col gap-1">
                  <span className="text-xs text-text-muted">处理说明（只进审计，所有动作都要填）</span>
                  <input
                    className="border border-rim bg-transparent px-3 py-2 text-sm text-text-primary outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
                    value={reason}
                    onChange={(event) => setReason(event.target.value)}
                  />
                </label>

                {actionError && <p className="text-sm text-oxblood">{actionError}</p>}
                {notice && <p className="text-sm text-jade">{notice}</p>}

                <div className="flex flex-wrap justify-end gap-2 border-t border-rim pt-3">
                  {reviewable && (
                    <button
                      className="border border-jade bg-jade/10 px-3 py-1.5 text-xs text-jade hover:bg-jade/20 disabled:opacity-50"
                      disabled={busy || !canReview}
                      onClick={() => void submitReview()}
                      title={canReview ? undefined : '协助者及以上才能阅卷'}
                    >
                      {busy ? '提交中…' : '提交判分'}
                    </button>
                  )}
                  {canAllowRetake && (
                    <button
                      className="border border-ochre bg-ochre/10 px-3 py-1.5 text-xs text-ochre hover:bg-ochre/20 disabled:opacity-50"
                      disabled={busy || !canManage}
                      onClick={() => void allowRetake()}
                      title={canManage ? undefined : '只有管理员能放行重考'}
                    >
                      放行重考
                    </button>
                  )}
                  {canRevoke && (
                    <button
                      className="border border-oxblood bg-oxblood/5 px-3 py-1.5 text-xs text-oxblood hover:bg-oxblood/10 disabled:opacity-50"
                      disabled={busy || !canManage}
                      onClick={() => void revokeQualification()}
                      title={
                        canManage
                          ? '只作废本场成绩，不改成员身份；已生成白名单交接的场次会被后端拒绝'
                          : '只有管理员能剔除考核资格'
                      }
                    >
                      剔除考核资格
                    </button>
                  )}
                  {!reviewable && !canAllowRetake && !canRevoke && (
                    <span className="text-xs text-text-muted">这一场没有可执行的动作。</span>
                  )}
                </div>
              </div>
            )}
          </div>
        </div>
      )}

      {totalPages > 1 && (
        <div className="mt-4 flex items-center justify-center gap-3">
          <button
            className="border border-rim px-3 py-1 text-xs text-text-secondary disabled:opacity-40"
            disabled={page <= 1}
            onClick={() => setPage((value) => Math.max(1, value - 1))}
          >
            上一页
          </button>
          <span className="text-xs text-text-muted">
            {page} / {totalPages}
          </span>
          <button
            className="border border-rim px-3 py-1 text-xs text-text-secondary disabled:opacity-40"
            disabled={page >= totalPages}
            onClick={() => setPage((value) => value + 1)}
          >
            下一页
          </button>
        </div>
      )}
    </PageLayout>
  )
}
