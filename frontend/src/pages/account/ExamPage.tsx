/**
 * 考核页（2026-12-02）：
 *   - 所有人：自己的考核记录 + 注册记录
 *   - 阅卷人（OWNER / ADMIN / HELPER）：额外一段「待批阅的新人试卷」
 *   - ADMIN / OWNER：点开待批阅试卷可以打分、写评语、提交阅卷结果
 *
 * 数据都来自真接口：自己的走 `/exams/me/sessions`，待批阅走 `/exams/admin/sessions`，
 * 阅卷详情走 `/exams/admin/sessions/{id}`，提交走 `.../manual-review`。
 * 这里**不造任何示例数据**——没记录就显示空状态。
 *
 * 权限差异：后端 manual-review 只放行 ADMIN、OWNER。HELPER 能看试卷但不能提交，
 * 界面照实写成只读，不给一个点了必然 403 的按钮。
 */

import { useEffect, useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { Pagination } from '../../components/data-display/Pagination'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { useRequest } from '../../hooks/useRequest'
import { useCurrentUser } from '../../hooks/useCurrentUser'
import { usePagination } from '../../hooks/usePagination'
import {
  createExamSession,
  getAdminExamSession,
  getAdminExamSessions,
  getCurrentExamSession,
  getCurrentWhitelistApplication,
  getExamPaper,
  getMyExamSessions,
  manualReviewExam,
  saveExamAnswers,
  submitExam, allowExamRetake, getOnboardingProgress } from '../../api/modules/account'
import { newIdempotencyKey } from '../../utils/idempotency'
import { ROUTES } from '../../constants/routes'
import { notify } from '../../notify/notifyStore'
import { describeApiError } from '../../api/errorMessages'
import { EXAM_STATUS_LABELS, EXAM_STATUS_TONE } from '../../constants/admission'
import { ApiError } from '../../types/api'
import type { WhitelistProbationView } from '../../types/view-models'
import type {
  ExamAnswerView,
  ExamQuestionView,
  ExamSessionDetailView,
  ExamSessionPage,
  ExamSessionView,
  ExamStatus,
} from '../../types/view-models'

/**
 * 考生侧试卷（`GET /exams/me/sessions/{id}/paper`）。
 * 公开响应不会带 correctOptionIds / referenceAnswer，所以这里也不声明，
 * 避免有人顺手在答题界面里把答案渲染出来。
 */
interface ExamPaperQuestion {
  questionId: string
  type?: string
  stem?: string
  score?: number
  options?: { optionId: string; text?: string }[]
}

interface ExamPaperView {
  sessionId?: string
  paperId?: string
  timeLimitMinutes?: number
  passScore?: number
  questions?: ExamPaperQuestion[]
  /** 某些版本的响应把题目放在 items 里，读取时两种都认。 */
  items?: ExamPaperQuestion[]
  answers?: ExamAnswerView[]
  savedAnswers?: ExamAnswerView[]
}

/** 需要人工批改的两个状态：初次交卷待阅 / 补交后待阅。 */
const PENDING_STATUSES = ['PENDING_MANUAL_REVIEW', 'SUPPLEMENT_SUBMITTED'] as const

/**
 * 生电准入方向的中文名，与 ProfilePage / OnboardingPage 同一套口径。
 * LATE_GAME 的后端枚举值不动，显示名是「后勤」（花蝉 2026-12-08 定）。
 */
const DIRECTION_LABELS: Record<string, string> = {
  GENERAL: '通用',
  REDSTONE: '红石',
  BUILDING: '建筑',
  LATE_GAME: '后勤',
  TRAINEE: '见习',
}

/** 服型中文名。`serverType` 一直是前端读过但没拆开显示的字段。 */
const SERVER_TYPE_LABELS: Record<string, string> = {
  SURVIVAL: '原版生电服',
  MODPACK: '整合包服',
}



const QUESTION_TYPE_LABELS: Record<string, string> = {
  SINGLE_CHOICE: '单选',
  MULTIPLE_CHOICE: '多选',
  TRUE_FALSE: '判断',
  SHORT_TEXT: '简答',
}

function StatusPill({ status }: { status?: ExamStatus }) {
  if (!status) return null
  return (
    <span className={`shrink-0 rounded-sm px-2 py-0.5 text-[11px] ${EXAM_STATUS_TONE[status]}`}>
      {EXAM_STATUS_LABELS[status]}
    </span>
  )
}

function SessionRow({ session, showCandidate, onReview }: {
  session: ExamSessionView
  showCandidate?: boolean
  onReview?: () => void
}) {
  const score = session.scoreSummary
  return (
    <div className="panel-ink p-3 mb-2 flex items-center justify-between gap-3">
      <div className="min-w-0">
        <p className="truncate text-sm text-text-primary">
          {showCandidate && session.displayNameSnapshot ? `${session.displayNameSnapshot} · ` : ''}
          {session.title ?? session.direction ?? '考试'}
        </p>
        <p className="text-xs text-text-muted">
          <TimeDisplay iso={session.createdAt} />
          {score?.totalScore != null
            ? <> · 总分 {score.totalScore}{score.passScore != null ? ` / 及格 ${score.passScore}` : ''}</>
            : null}
        </p>
      </div>
      <div className="flex shrink-0 items-center gap-2">
        <StatusPill status={session.status} />
        {onReview && (
          <button
            type="button"
            onClick={onReview}
            className="rounded-full bg-ochre/12 px-3 py-1 text-xs text-ochre transition-colors hover:bg-ochre/20"
          >
            批阅
          </button>
        )}
      </div>
    </div>
  )
}

function optionText(question: ExamQuestionView, optionId?: string): string {
  const option = question.options?.find((item) => item.optionId === optionId)
  return option?.text ?? optionId ?? ''
}

function answerText(answer?: ExamAnswerView): string {
  if (!answer) return '未作答'
  if (answer.textAnswer) return answer.textAnswer
  if (answer.selectedOptionIds?.length) return answer.selectedOptionIds.join('、')
  return '未作答'
}

/** 客观题判定：选项集合完全一致才算得分，与后端 score() 的口径一致。 */
function objectiveCorrect(question: ExamQuestionView, answer?: ExamAnswerView): boolean {
  const selected = new Set(answer?.selectedOptionIds ?? [])
  const correct = new Set(question.correctOptionIds ?? [])
  if (selected.size !== correct.size) return false
  for (const option of selected) {
    if (!correct.has(option)) return false
  }
  return true
}

interface ExamPageProps {
  /**
   * 独立页模式（`/exam`，顶栏「考核台」进来的那一页）。
   *
   * 2026-12-06 花蝉提的：「考核台应该有独立的页面，不能复用个人信息页」。
   * 独立页不再渲染「注册记录」卡（账号 ID / 注册时间 / 当前身份属于个人档案），
   * 也不套 `AccountLayout`；`/me/exams` 仍走个人中心壳、保留那张卡。
   */
  standalone?: boolean
}

export function ExamPage({ standalone = false }: ExamPageProps = {}) {
  const user = useCurrentUser()
  const isReviewer = user?.role === 'OWNER' || user?.role === 'ADMIN' || user?.role === 'HELPER'
  // 后端 manual-review 放行 HELPER / ADMIN / OWNER（ExamApiContractTest 实测 helper-token 可通过），
  // 白名单通过/拒绝才只给 ADMIN 与 OWNER。
  const canReview = user?.role === 'OWNER' || user?.role === 'ADMIN' || user?.role === 'HELPER'

  const { page, pageSize, goTo } = usePagination()
  const { data, loading, error: listError, run } = useRequest<ExamSessionPage>()
  const { data: pending, loading: pendingLoading, run: runPending } = useRequest<ExamSessionPage>()

  const [reviewTargetId, setReviewTargetId] = useState<string | null>(null)
  const [reviewDetail, setReviewDetail] = useState<ExamSessionDetailView | null>(null)
  const [reviewLoading, setReviewLoading] = useState(false)
  const [reviewError, setReviewError] = useState('')
  const [scores, setScores] = useState<Record<string, string>>({})
  const [reviewResult, setReviewResult] = useState<'PASSED' | 'FAILED'>('PASSED')
  const [publicComment, setPublicComment] = useState('')
  const [internalNote, setInternalNote] = useState('')
  const [reviewActionError, setReviewActionError] = useState('')
  const [reviewSubmitting, setReviewSubmitting] = useState(false)
  const [reviewFeedback, setReviewFeedback] = useState<{ tone: 'ok' | 'warn'; text: string } | null>(null)
  // 放行重考（花蝉 2026-12-04：没过的人要等人放行，自己开不出新卷）
  const canApproveRetake = user?.role === 'OWNER' || user?.role === 'ADMIN'
  /** 邀请码管理入口：ADMIN+ 可见（知识库：能发邀请码的最高档是 ADMIN）。 */
  const canManageInvites = user?.role === 'OWNER' || user?.role === 'ADMIN'
  const [retakeSubmitting, setRetakeSubmitting] = useState(false)
  const [retakeNote, setRetakeNote] = useState('')

  useEffect(() => { run(() => getMyExamSessions({ page, pageSize })) }, [run, page, pageSize])

  const loadPending = () => runPending(async () => {
    // 2026-12-03：后端 adminSessions 的 status 支持逗号分隔多值，一次就拿全两个状态。
    // 原来并发查两次、每状态 20 条再合并 —— 待阅卷超过 40 份时，更早提交的那批
    // 会永远排在后面看不见，而漏掉的正是等着人批的卷子。
    // pageSize 从 20 提到 50：好几天堆积的阅卷队列 20 条明显不够一屏。
    return getAdminExamSessions({ status: PENDING_STATUSES.join(','), pageSize: 50 })
  })

  useEffect(() => {
    if (!isReviewer) return
    void loadPending()
    // loadPending 只依赖 runPending，runPending 是稳定的 useCallback。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isReviewer, runPending])

  const approveRetake = async () => {
    if (!reviewTargetId) return
    setRetakeSubmitting(true)
    setRetakeNote('')
    try {
      const updated = await allowExamRetake(reviewTargetId, {
        idempotencyKey: `retake-${reviewTargetId}-${Date.now()}`,
        reason: '管理员放行重考',
      })
      setReviewDetail(updated)
      setRetakeNote('已放行，考生可以再开一次卷。')
    } catch (error) {
      setRetakeNote(error instanceof ApiError ? error.message : '放行失败，稍后再试。')
    } finally {
      setRetakeSubmitting(false)
    }
  }

  const openReview = async (sessionId: string) => {
    setReviewTargetId(sessionId)
    setReviewDetail(null)
    setReviewError('')
    setScores({})
    setReviewResult('PASSED')
    setPublicComment('')
    setInternalNote('')
    setReviewActionError('')
    setReviewFeedback(null)
    setRetakeNote('')
    setReviewLoading(true)
    try {
      const detail = await getAdminExamSession(sessionId)
      setReviewDetail(detail)
    } catch (e) {
      setReviewError(e instanceof ApiError ? describeApiError(e.code, e.message) : '试卷加载失败，请稍后重试。')
    } finally {
      setReviewLoading(false)
    }
  }

  const closeReview = () => {
    setReviewTargetId(null)
    setReviewDetail(null)
    setReviewError('')
    setReviewActionError('')
  }

  const questions = reviewDetail?.paper?.questions ?? []
  const shortQuestions = questions.filter((question) => question.type === 'SHORT_TEXT')
  const answerMap = useMemo(
    () => new Map((reviewDetail?.answerSheet?.answers ?? []).map((answer) => [answer.questionId, answer])),
    [reviewDetail],
  )

  const objectiveScore = reviewDetail?.scoreSummary?.objectiveScore ?? 0
  const manualTotal = shortQuestions.reduce((sum, question) => {
    const raw = scores[question.questionId]
    const value = raw === undefined || raw === '' ? 0 : Number(raw)
    return sum + (Number.isFinite(value) ? value : 0)
  }, 0)
  const totalScore = objectiveScore + manualTotal
  const passScore = reviewDetail?.scoreSummary?.passScore ?? null

  const scoreInvalid = shortQuestions.some((question) => {
    const raw = scores[question.questionId]
    if (raw === undefined || raw === '') return true
    const value = Number(raw)
    return !Number.isFinite(value) || value < 0 || value > (question.score ?? 0)
  })

  const submitReview = async () => {
    if (!reviewDetail) return
    if (shortQuestions.length === 0) {
      setReviewActionError('本卷没有需要人工评分的题目，无法提交阅卷。')
      return
    }
    if (scoreInvalid) {
      setReviewActionError('请为每道简答题打出 0 到该题满分之间的整数分。')
      return
    }
    if (!publicComment.trim()) {
      setReviewActionError('请填写评语，考生可以看到这段内容。')
      return
    }
    setReviewSubmitting(true)
    setReviewActionError('')
    try {
      const updated = await manualReviewExam(reviewDetail.sessionId, {
        result: reviewResult,
        publicComment: publicComment.trim(),
        manualScores: shortQuestions.map((question) => ({
          questionId: question.questionId,
          score: Number(scores[question.questionId]),
        })),
        internalNote: internalNote.trim() || undefined,
        reason: '人工阅卷',
      })
      // 后端会在「选了通过但总分不够」时把结果改成未通过，文案必须以返回值为准。
      const passed = updated?.result === 'PASSED'
      setReviewFeedback({
        tone: passed ? 'ok' : 'warn',
        text: passed ? '阅卷已提交，该考生考核通过。' : '阅卷已提交，该考生本次考核未通过。',
      })
      closeReview()
      await Promise.all([
        run(() => getMyExamSessions({ page, pageSize })),
        loadPending(),
      ])
    } catch (e) {
      setReviewActionError(e instanceof ApiError ? describeApiError(e.code, e.message) : '阅卷提交失败，请稍后重试。')
    } finally {
      setReviewSubmitting(false)
    }
  }

  // ── 考生侧：进行中考试 / 开始考试 / 答题 ──
  const [currentSession, setCurrentSession] = useState<ExamSessionView | null>(null)
  const [currentChecked, setCurrentChecked] = useState(false)
  const [paper, setPaper] = useState<ExamPaperView | null>(null)
  const [answers, setAnswers] = useState<
    Record<string, { selectedOptionIds: string[]; textAnswer: string }>
  >({})
  const [examBusy, setExamBusy] = useState(false)
  const [starting, setStarting] = useState(false)
  const [submittingPaper, setSubmittingPaper] = useState(false)
  const [examError, setExamError] = useState('')
  const [examNotice, setExamNotice] = useState('')

  // 进度链要两份数据：当前入服申请 + 最近一场考核（花蝉 2026-12-05 要的六态）。
  /**
   * 2026-12-13：`reviewDirection` / `serverType` 其实一直在后端响应里（WhitelistModule.view()
   * 下发了它们），只是这里类型没声明、也没读 —— 所以「报考方向」那一格永远说不出方向，
   * 玩家看着就像「根本没有选方向这回事」。补上类型并真正读出来。
   */
  const [application, setApplication] = useState<{
    applicationId?: string
    status?: string
    probation?: WhitelistProbationView | null
    serverType?: string
    reviewDirection?: string
  } | null>(null)
  const [applicationChecked, setApplicationChecked] = useState(false)
  const [recentSession, setRecentSession] = useState<ExamSessionView | null>(null)
  /**
   * onboarding 的步骤链是三步模型的唯一依据（2026-12-06）：
   * ACCOUNT_READY → MINECRAFT_BOUND → PROFILE_CONFIRMED → RULES_CONFIRMED
   * → GENERAL_EXAM_PASSED → DIRECTION_SELECTED → EXAM_READY → WHITELIST_READY。
   * 界面上的「三步」是这三段，别自己另编一套判据。
   */
  const [onboarding, setOnboarding] = useState<{ steps?: Array<{ key?: string; status?: string }> } | null>(null)
  /** null = 跟随当前步；-1 = 用户手动收起了清单。 */
  const [openStep, setOpenStep] = useState<number | null>(null)

  const refreshProgress = () => {
    getCurrentWhitelistApplication()
      .then((raw) =>
        setApplication(
          (raw as {
            applicationId?: string
            status?: string
            probation?: WhitelistProbationView | null
            serverType?: string
            reviewDirection?: string
          } | null) ?? null,
        ),
      )
      .catch(() => setApplication(null))
      .finally(() => setApplicationChecked(true))
    getMyExamSessions({ page: 1, pageSize: 1, sort: 'createdAt_desc' })
      .then((page) => setRecentSession(page.items?.[0] ?? null))
      .catch(() => setRecentSession(null))
    // 步骤链单独拉：拿不到就当「还没登记」，不要用考核记录去猜登记状态。
    getOnboardingProgress()
      .then((raw) => setOnboarding((raw as { steps?: Array<{ key?: string; status?: string }> } | null) ?? null))
      .catch(() => setOnboarding(null))
  }

  const refreshCurrent = () => {
    // 没有进行中考试时后端返回 404/43900，这属于正常情况，不当错误展示。
    getCurrentExamSession()
      .then((raw) => setCurrentSession(raw ? (raw as ExamSessionView) : null))
      .catch(() => setCurrentSession(null))
      .finally(() => setCurrentChecked(true))
  }

  useEffect(() => {
    refreshCurrent()
    refreshProgress()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const paperQuestions = paper?.questions ?? paper?.items ?? []

  /**
   * 三步模型（花蝉 2026-12-06 定的「二加一」）：左栏引导线，点开才出清单。
   * 分段照 onboarding 真实步骤链归并，不另编：
   *   ① 准入登记 = ACCOUNT_READY / MINECRAFT_BOUND / PROFILE_CONFIRMED / RULES_CONFIRMED
   *   ② 通用测试 = GENERAL_EXAM_PASSED
   *   ③ 服务器分流 = DIRECTION_SELECTED / EXAM_READY / WHITELIST_READY
   * 每步的清单项直接读步骤状态，所以清单里的勾不会和真实进度打架。
   */
  const stepStatus = (key: string) =>
    (onboarding?.steps ?? []).find((step) => step.key === key)?.status
  const stepDone = (key: string) => stepStatus(key) === 'COMPLETED'

  /** 通用测试是否已过：既认步骤链，也认考核记录（老账号没有步骤链时靠这条）。 */
  const generalPassed =
    stepDone('GENERAL_EXAM_PASSED') ||
    (recentSession?.stage === 'GENERAL' && recentSession?.result === 'PASSED')

  /** 整合包玩家选完方向就完事，生电还要方向卷。服型从申请里读。 */
  const serverType = application?.serverType ?? ''
  /**
   * 考生报的方向。空串 = 还没选（后端在 DIRECTION_SELECTED 之前给 profile 的默认值）。
   * GENERAL 是整合包/未分流玩家的通用方向，不算具体方向，按「未选」处理。
   */
  const reviewDirection = application?.reviewDirection ?? ''
  /**
   * 方向中文名。GENERAL 是整合包/未分流玩家的通用值，不算具体方向，按「未选」处理。
   * 这两个常量必须定义在 steps 之前 —— steps 的分流清单要用它们。
   */
  const directionName =
    reviewDirection && reviewDirection !== 'GENERAL'
      ? DIRECTION_LABELS[reviewDirection] ?? reviewDirection
      : ''
  const directionChosen = Boolean(directionName)
  /**
   * 后端的 EXAM_READY / WHITELIST_READY 只会返回 AVAILABLE / LOCKED，
   * **从不返回 COMPLETED**（见 OnboardingModule.steps()），所以这两项不能用
   * `status === 'COMPLETED'` 判完成，否则分流那步永远是「没完成」。
   * 改用它们各自真实的结果来源：方向卷成绩、白名单申请状态。
   */
  const whitelistStatus = (application as { status?: string } | null)?.status ?? ''
  const whitelistGranted = ['APPROVED', 'PASSED', 'WHITELISTED'].includes(whitelistStatus)
  const directionExamPassed = recentSession?.stage === 'DIRECTION' && recentSession?.result === 'PASSED'
  const directionSelected = stepDone('DIRECTION_SELECTED')

  const steps = useMemo(() => {
    const registrationItems = [
      { key: 'ACCOUNT_READY', label: '注册账号', done: stepDone('ACCOUNT_READY') },
      { key: 'MINECRAFT_BOUND', label: '绑定游戏内 ID', done: stepDone('MINECRAFT_BOUND') },
      { key: 'PROFILE_CONFIRMED', label: '确认个人资料', done: stepDone('PROFILE_CONFIRMED') },
      { key: 'RULES_CONFIRMED', label: '阅读并确认服务器守则', done: stepDone('RULES_CONFIRMED') },
    ]
    const registrationDone = registrationItems.every((item) => item.done)

    const generalItems = [
      { key: 'GENERAL_EXAM_PASSED', label: '通过通用测试（客观题，即时判分）', done: generalPassed },
    ]

    /**
     * 分流这一步不按 serverType 拆成两套清单：onboarding 的 progress 接口不返回服型，
     * 服型只写在申请记录里，还没申请的新玩家读不到——按它分叉会让清单忽多忽少。
     * 所以固定三项，措辞不预设服型；服型已知时才把最后一项说细。
     */
    const splitItems = [
      {
        key: 'DIRECTION_SELECTED',
        // 已选就把方向写进清单，别只留一个空钩 —— 这一项存在的意义就是让人确认自己报的哪一路。
        label: directionChosen ? `选择服务器与方向（${directionName}）` : '选择服务器与方向',
        done: directionSelected,
      },
      {
        key: 'EXAM_READY',
        label: '完成该服型要求的考核',
        done: directionExamPassed || stepDone('EXAM_READY'),
      },
      {
        key: 'WHITELIST_READY',
        label: serverType === 'MODPACK' ? '白名单自动同步' : serverType === 'SURVIVAL' ? '人工评审与白名单' : '取得白名单',
        done: whitelistGranted,
      },
    ]
    /**
     * 分流这一步的提示只说「现在缺什么」，不能把服型规则当成当前状态写。
     * 之前写成「整合包放行」，玩家其实还没选方向、也没拿到白名单 —— 那是假的。
     */
    const splitHint = !generalPassed
      ? '通过测试后开放'
      : !directionSelected
        ? '待选方向'
        // 已选就报名字，别笼统说「待方向考核」——考生要知道自己在等哪份卷。
        : serverType === 'MODPACK'
          ? (whitelistGranted ? '已放行' : '白名单同步中')
          : (directionExamPassed ? '待人工评审' : '待方向考核')

    return [
      {
        key: 'registration',
        label: '准入登记',
        items: registrationItems,
        done: registrationDone,
        current: !registrationDone,
        locked: false,
        hint: registrationDone ? '已完成' : '待完成',
      },
      {
        key: 'general',
        label: '通用测试',
        items: generalItems,
        done: generalPassed,
        current: registrationDone && !generalPassed,
        locked: !registrationDone,
        hint: generalPassed ? '已通过' : registrationDone ? '待参加' : '完成登记后开放',
      },
      {
        key: 'split',
        label: '服务器分流',
        items: splitItems,
        done: splitItems.every((item) => item.done),
        current: generalPassed && !splitItems.every((item) => item.done),
        locked: !generalPassed,
        hint: splitHint,
      },
    ]
  }, [onboarding, generalPassed, serverType, directionSelected, directionExamPassed, whitelistGranted, directionChosen, directionName])

  /** 当前步：第一个没完成的。全做完了就停在最后一步。 */
  const currentStepIndex = Math.max(0, steps.findIndex((step) => !step.done))

  /** 考籍条用：已走完几步 / 报考志愿。 */
  const doneStepCount = steps.filter((step) => step.done).length
  /**
   * 报考志愿 = 服型 + 方向。以前这里只判了服型，方向字段压根没读，
   * 于是不管你选红石还是建筑，这一格都写「原版生电服」——方向等于没展示过。
   * 整合包的 GENERAL 是「通用」，不是某个具体方向，不拼在后面免得读成「整合包服 · 通用」。
   */
  const serverTypeLabel = SERVER_TYPE_LABELS[serverType] ?? ''
  const directionLabel = serverTypeLabel
    ? directionName
      ? `${serverTypeLabel} · ${directionName}`
      : serverTypeLabel
    : directionName || '未选'

  /**
   * 右侧那一段说明：先讲「这一步现在是什么状态」，再讲这一步本身要做什么。
   * 待阅卷 / 补交 / 未通过 / 已放行 这几种是考核记录上的状态，不是步骤状态，
   * 但考生最需要看到的正是它们 —— 别只剩一句「等阅卷」。
   */
  const stageNote = (() => {
    const step = steps[currentStepIndex]
    if (currentSession) return '卷子在你手上，点下面的「继续答题」回去作答。交卷后自动判分，需要人工复核的题目由评审员批阅。'
    const status = recentSession?.status ?? ''
    if (status === 'PENDING_MANUAL_REVIEW' || status === 'SUPPLEMENT_SUBMITTED') {
      return '客观题已经判完，问答题在等管理员或协助者批阅。批阅完成后结果会出现在下面的考核记录里。'
    }
    if (status === 'NEEDS_SUPPLEMENT') {
      return '管理员要求补充作答，回到这份卷子补交就行。'
    }
    if (recentSession?.result === 'FAILED') {
      return recentSession.retakeAuthorized
        ? '管理员已经放行，可以重新开始考试。'
        : '这次没有通过，评分意见已经公布。需要管理员放行后才能重考，现在点也不会发卷。'
    }
    if (step?.key === 'registration') {
      return '确认服务器守则并绑定游戏内 ID。这一步没有人工审核，提交后立即生效，随后即可参加通用测试。'
    }
    if (step?.key === 'general') {
      return '客观题，原版生电与整合包共用同一套卷。提交后即时判分；未通过可于 24 小时后重新参加，无需申请。'
    }
    return '通过通用测试后按所选服务器分流：整合包服务器直接取得白名单；原版生电服务器另需方向考核与基础考核，由评审员人工批阅。'
  })()


  /**
   * 左栏清单：**默认全部收起**（花蝉 2026-12-06：鼠标点开才显示清单）。
   * null = 没人点过 → 一个都不展开；点某一步就展开那一步，再点收起（记 -1）。
   */
  const openIndex = openStep ?? -1


  /** 没过且没放行：按钮直接禁用，别等人点了才吃 409/43916。 */
  const retakeBlocked =
    !currentSession && recentSession?.result === 'FAILED' && !recentSession.retakeAuthorized

  const answeredCount = paperQuestions.filter((question) => {
    const value = answers[question.questionId]
    if (!value) return false
    return question.type === 'SHORT_TEXT'
      ? value.textAnswer.trim().length > 0
      : value.selectedOptionIds.length > 0
  }).length

  const fillAnswers = (next: ExamPaperView) => {
    const initial: Record<string, { selectedOptionIds: string[]; textAnswer: string }> = {}
    for (const answer of next.answers ?? next.savedAnswers ?? []) {
      initial[answer.questionId] = {
        selectedOptionIds: answer.selectedOptionIds ?? [],
        textAnswer: answer.textAnswer ?? '',
      }
    }
    setAnswers(initial)
  }

  const openPaper = async (sessionId: string) => {
    setExamBusy(true)
    setExamError('')
    setExamNotice('')
    try {
      const next = (await getExamPaper(sessionId)) as ExamPaperView
      setPaper(next)
      fillAnswers(next)
    } catch (e) {
      setExamError(e instanceof ApiError ? describeApiError(e.code, e.message) : '试卷加载失败，请稍后重试。')
    } finally {
      setExamBusy(false)
    }
  }

  const startExam = async () => {
    setStarting(true)
    setExamError('')
    setExamNotice('')
    try {
      // 创建会话必须带 applicationId（onboarding 正式交接），否则后端 400/40001。
      const application = (await getCurrentWhitelistApplication()) as { applicationId?: string } | null
      if (!application?.applicationId) {
        setExamError('还没有入服申请记录。先在「入服申请」页提交申请，再回来开始考核。')
        return
      }
      // 两轮制：通用守则卷先考（所有人），过了才轮到方向卷。后端对显式传 stage 的请求强校验顺序，
      // 所以这里必须按 onboarding 的真实进度选轮次，不能一律按方向出卷。
      const onboarding = (await getOnboardingProgress()) as { steps?: Array<{ key?: string; status?: string }> } | null
      const generalDone = (onboarding?.steps ?? [])
        .some((step) => step.key === 'GENERAL_EXAM_PASSED' && step.status === 'COMPLETED')
      const created = (await createExamSession({
        applicationId: application.applicationId,
        stage: generalDone ? 'DIRECTION' : 'GENERAL',
        idempotencyKey: newIdempotencyKey(),
      })) as ExamSessionView
      setCurrentSession(created)
      await openPaper(created.sessionId)
    } catch (e) {
      setExamError(e instanceof ApiError ? describeApiError(e.code, e.message) : '创建考试失败，请稍后重试。')
    } finally {
      setStarting(false)
    }
  }

  const toggleOption = (questionId: string, optionId: string, multiple: boolean) => {
    setExamError('')
    setAnswers((current) => {
      const previous = current[questionId] ?? { selectedOptionIds: [], textAnswer: '' }
      const selected = previous.selectedOptionIds
      const nextIds = multiple
        ? selected.includes(optionId)
          ? selected.filter((id) => id !== optionId)
          : [...selected, optionId]
        : [optionId]
      return { ...current, [questionId]: { ...previous, selectedOptionIds: nextIds } }
    })
  }

  const answerPayload = () =>
    Object.entries(answers).map(([questionId, value]) => ({
      questionId,
      ...(value.textAnswer.trim() ? { textAnswer: value.textAnswer } : {}),
      ...(value.selectedOptionIds.length ? { selectedOptionIds: value.selectedOptionIds } : {}),
    }))

  const saveDraft = async () => {
    if (!currentSession) return
    setExamBusy(true)
    setExamError('')
    setExamNotice('')
    try {
      await saveExamAnswers(currentSession.sessionId, {
        answers: answerPayload(),
        idempotencyKey: newIdempotencyKey(),
      })
      setExamNotice('草稿已保存，可以关掉页面稍后继续。')
    } catch (e) {
      setExamError(e instanceof ApiError ? describeApiError(e.code, e.message) : '草稿保存失败，请稍后重试。')
    } finally {
      setExamBusy(false)
    }
  }

  const submitPaper = async () => {
    if (!currentSession) return
    const unanswered = paperQuestions.filter((question) => {
      const value = answers[question.questionId]
      if (!value) return true
      return question.type === 'SHORT_TEXT'
        ? value.textAnswer.trim().length === 0
        : value.selectedOptionIds.length === 0
    })
    const tip =
      unanswered.length > 0
        ? `还有 ${unanswered.length} 道题没作答，提交后不能再修改。确定提交吗？`
        : '提交后不能再修改，确定提交吗？'
    if (typeof window !== 'undefined' && !window.confirm(tip)) return

    setSubmittingPaper(true)
    setExamError('')
    setExamNotice('')
    try {
      await submitExam(currentSession.sessionId)
      setPaper(null)
      setCurrentSession(null)
      setExamNotice('试卷已提交。判分完成后，结果会出现在下面的考核记录里。')
      // 页内提示留着（判分是后面的事），右下再给一条「刚刚做成了」的回执
      notify.toast('试卷已提交，判分结果会出现在考核记录里')
      refreshCurrent()
      refreshProgress()
      void run(() => getMyExamSessions({ page, pageSize }))
    } catch (e) {
      setExamError(e instanceof ApiError ? describeApiError(e.code, e.message) : '提交失败，请稍后重试。')
    } finally {
      setSubmittingPaper(false)
    }
  }

  return (
    <PageLayout variant="account">
      <div className={standalone ? 'mx-auto w-full max-w-4xl' : undefined}>
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="考" />
          <h1 className="font-display text-2xl text-indigo">{standalone ? '考核台' : '考核'}</h1>
          {/* 2026-12-08 花蝉：邀请码是常用功能，只放在后台里不合适。
              ADMIN+ 才显示（与 /admin/invitations 的 requiredRole 同口径）。 */}
          {canManageInvites && (
            <Link
              to={ROUTES.ADMIN_INVITATIONS}
              className="ml-auto shrink-0 rounded-md border border-ochre/40 px-3 py-1.5 text-xs font-medium text-ochre transition-colors hover:bg-ochre/10"
            >
              邀请码管理
            </Link>
          )}
        </div>
        <InkStroke />
        <p className="mt-3 text-xs text-text-secondary">
          {standalone
            ? '准入考核的进度、答卷与批阅结果都在这里。'
            : '这里记录你的准入考核进度与批阅结果。'}
        </p>
      </div>

      {!standalone && (
      <section className="panel-ink p-4 mb-4">
        <h2 className="font-display text-sm text-ochre">注册记录</h2>
        <dl className="mt-2 divide-y divide-ink/10 text-sm">
          <div className="flex items-baseline justify-between gap-4 py-2">
            <dt className="text-text-muted">账号 ID</dt>
            <dd className="font-mono text-xs text-text-primary">{user?.publicId || user?.userId || '—'}</dd>
          </div>
          <div className="flex items-baseline justify-between gap-4 py-2">
            <dt className="text-text-muted">注册时间</dt>
            <dd className="text-text-primary">
              {user?.createdAt ? <TimeDisplay iso={user.createdAt} /> : '—'}
            </dd>
          </div>
          <div className="flex items-baseline justify-between gap-4 py-2">
            <dt className="text-text-muted">当前身份</dt>
            <dd className="text-text-primary">{user?.role ?? '—'}</dd>
          </div>
        </dl>
      </section>
      )}

      {/* ── 考籍条（甲·考试系统的档案条）：四格横排，一眼看清「报什么方向、走到第几步、什么状态、考了几场」。
          花蝉 2026-12-08 定：考核台取乙（档案册）的骨架，掺甲的考籍条 + 单栏只放当前一步。 ── */}
      <section className="mb-3 overflow-hidden rounded-lg border border-ink/15 bg-paper-bg">
        <dl className="grid grid-cols-2 sm:grid-cols-4">
          {([
            ['报考方向', directionLabel],
            ['已完成', applicationChecked ? `${doneStepCount} / ${steps.length} 步` : '读取中'],
            ['当前状态', currentSession ? '考试进行中' : (steps[currentStepIndex]?.hint ?? '—')],
            ['考核场次', data?.total ? `${data.total} 场` : '尚无'],
          ] as const).map(([k, v], i) => (
            <div
              key={k}
              className={[
                'px-4 py-3',
                i % 2 === 1 ? 'border-l border-ink/10' : '',
                i >= 2 ? 'border-t border-ink/10 sm:border-t-0' : '',
                i === 2 ? 'sm:border-l sm:border-ink/10' : '',
              ].join(' ')}
            >
              <dt className="text-[10px] tracking-[0.16em] text-text-muted">{k}</dt>
              <dd className="mt-1 font-display text-[15px] text-text-primary">{v}</dd>
            </div>
          ))}
        </dl>
      </section>

      {/* ── 考籍登记表（乙·档案册）：整张表格，左列三步、右列当前步。
           表格线 + 朱砂印 + 汉字序号，都是「档案」的语言，不是「面板」。 ── */}
      <section className="panel-ink relative mb-3 overflow-hidden">
        {/* 朱砂印：压成手盖的样子 —— 边不是规整方框，靠不对称圆角 + 双层描边 + 内阴影做出「印泥压进纸」的感觉。
            纯 border 方框看着像贴图（2026-12-08 视觉评审指出）。 */}
        <span
          aria-hidden="true"
          className="pointer-events-none absolute right-4 top-3 flex h-12 w-12 rotate-[-8deg] select-none flex-col items-center justify-center font-display leading-none"
          style={{
            borderRadius: '38% 22% 34% 26% / 30% 36% 24% 34%',
            border: '2px solid color-mix(in srgb, var(--color-cinnabar) 55%, transparent)',
            boxShadow:
              'inset 0 0 0 1px color-mix(in srgb, var(--color-cinnabar) 28%, transparent), inset 0 2px 4px color-mix(in srgb, var(--color-cinnabar) 18%, transparent)',
            color: 'color-mix(in srgb, var(--color-cinnabar) 72%, transparent)',
          }}
        >
          <span className="text-[13px] tracking-[0.02em]">考籍</span>
        </span>

        <div className="border-b border-ink/20 px-5 py-3.5">
          <h2 className="font-display text-sm text-indigo">考籍登记表</h2>
          <p className="mt-0.5 text-[11px] text-text-muted">
            北冥 · 准入考核
            {applicationChecked ? ` · 第 ${Math.min(currentStepIndex + 1, steps.length)} 步 / 共 ${steps.length} 步` : ''}
          </p>
        </div>

        {!applicationChecked ? (
          <LoadingState text="正在读取考核进度…" />
        ) : (
          <div className="grid lg:grid-cols-[264px_1fr]">
            {/* 左列：三步，表格线分隔，点开才展开清单。
                ⚠ 纸面主题带纹理，结构线必须用【不透明】色 —— ink/25 是半透明，
                  纸纹会从线里透出来，线看着发虚（知识库 2026-12-04 实测）。 */}
            <ol
              className="divide-y border-b lg:border-b-0 lg:border-r"
              style={{
                borderColor: '#CFC7B7',
                ['--tw-divide-color' as string]: '#CFC7B7',
              }}
            >
              {steps.map((step, index) => {
                const isOpen = openIndex === index
                const done = step.done
                const current = index === currentStepIndex && !done
                const numerals = ['一', '二', '三']
                return (
                  <li key={step.key}>
                    <button
                      type="button"
                      onClick={() => setOpenStep(isOpen ? -1 : index)}
                      aria-expanded={isOpen}
                      className="flex w-full items-start gap-3 px-4 py-3 text-left transition-colors hover:bg-ink/[0.025]"
                    >
                      {/* 汉字序号始终可见；完成时在右上角压一枚小勾，而不是把序号换成勾
                          （2026-12-08 视觉评审：序号被勾盖掉，左列就看不出「第几步」）。 */}
                      <span className="relative mt-[1px] shrink-0">
                        <span
                          aria-hidden="true"
                          className={`flex h-6 w-6 items-center justify-center rounded-sm border font-display text-[12px] ${
                            done
                              ? 'border-jade/45 bg-jade/[0.07] text-jade'
                              : current
                                ? 'border-ochre/60 bg-ochre/12 text-ochre'
                                : 'border-ink/25 text-text-muted'
                          }`}
                        >
                          {numerals[index]}
                        </span>
                        {done && (
                          <span
                            aria-hidden="true"
                            className="absolute -right-1.5 -top-1.5 flex h-3.5 w-3.5 items-center justify-center rounded-full bg-jade text-[9px] leading-none text-white"
                          >
                            ✓
                          </span>
                        )}
                      </span>
                      <span className="min-w-0 flex-1">
                        <span
                          className={`block font-display text-[13.5px] ${
                            current ? 'font-semibold text-text-primary' : done ? 'text-text-secondary' : 'text-text-muted'
                          }`}
                        >
                          {step.label}
                        </span>
                        <span className="mt-0.5 block text-[11px] leading-5 text-text-muted">
                          {step.hint}
                          {step.items.length > 1
                            ? ` · ${step.items.filter((item) => item.done).length} / ${step.items.length} 项`
                            : ''}
                        </span>
                      </span>
                    </button>

                    {isOpen && (
                      <ul className="mx-4 mb-3 space-y-1.5 rounded-sm border-l-2 border-ochre/30 bg-ink/[0.03] px-3.5 py-2.5">
                        {step.items.map((item) => (
                          <li key={item.key} className="flex items-start gap-2.5 text-[12px] leading-6">
                            <span
                              aria-hidden="true"
                              className={`mt-[7px] h-[9px] w-[9px] shrink-0 rounded-sm border ${
                                item.done ? 'border-jade bg-jade' : 'border-ink/20'
                              }`}
                            />
                            <span className={item.done ? 'text-text-muted' : 'text-text-secondary'}>
                              {item.label}
                            </span>
                          </li>
                        ))}
                        <li className="pt-1">
                          <button
                            type="button"
                            onClick={() => setOpenStep(-1)}
                            className="text-[11px] text-indigo hover:underline"
                          >
                            收起清单 ›
                          </button>
                        </li>
                      </ul>
                    )}
                  </li>
                )
              })}
            </ol>

            {/* 右列：只放当前这一步。有卷在手时整块换成「这场考试」的说明。 */}
            <div className="p-5">
              <p className="font-display text-[11px] tracking-[0.18em] text-ochre">
                {currentSession ? '这场考试' : `第 ${Math.min(currentStepIndex + 1, steps.length)} 步 · 当前办理`}
              </p>
              <h3 className="mt-2 font-display text-xl text-indigo">
                {/* 有卷在手时不再复述卷名（行动卡已讲过窗口与按钮），这里只说「你在答哪一步」，
                    否则同一个卷名会在页面上出现三次。 */}
                {steps[currentStepIndex]?.label ?? '准入考核'}
              </h3>

              <p className="mt-3.5 text-[13px] leading-8 text-text-secondary">
                {currentSession
                  ? '这一步的卷子已经发到你手上，窗口在下面。交卷后自动判分，需要人工复核的题目由评审员批阅。'
                  : stageNote}
              </p>

              {paper && (
                <p className="mt-2 text-[12px] leading-7 text-text-muted">
                  卷面 {paper.timeLimitMinutes ? `${paper.timeLimitMinutes} 分钟` : '不限时'}
                  {paper.passScore != null ? ` · 及格 ${paper.passScore} 分` : ''} · 共 {paperQuestions.length} 题
                </p>
              )}
            </div>
          </div>
        )}
      </section>

      {/* ── 观察期卡（花蝉 2026-12-08 定的业务规则）：审核通过后的 3 周观察期。
           阶段由后端按时间算（stage），前端只管按 stage 显示，不自己算日期。
           只在「已通过审核」后才出现 —— 没通过的人不该看到这张卡。 ── */}
      {whitelistGranted && application?.probation && application.probation.stage !== 'NOT_STARTED' && (
        <section className="panel-ink mb-4 overflow-hidden">
          <div className="flex flex-wrap items-baseline justify-between gap-2 border-b border-ink/20 px-5 py-3.5">
            <h2 className="font-display text-sm text-indigo">观察期</h2>
            <span className="text-[11px] text-text-muted">通过审核后 3 周，到期由协助者判定是否转正</span>
          </div>
          <div className="px-5 py-4">
            {application.probation.stage === 'ON_PROBATION' && (
              <div className="flex flex-wrap items-center gap-x-6 gap-y-2">
                <p className="text-[13px] text-text-secondary">
                  你正在观察期内，还有{' '}
                  <span className="font-display text-lg text-ochre">{application.probation.daysLeft}</span>{' '}
                  天到期。
                </p>
                {application.probation.dueAt && (
                  <p className="text-[12px] text-text-muted">
                    到期日 <TimeDisplay iso={application.probation.dueAt} />
                  </p>
                )}
              </div>
            )}
            {application.probation.stage === 'DUE' && (
              <p className="text-[13px] leading-7 text-text-secondary">
                观察期已满
                {application.probation.daysOverdue ? `（超期 ${application.probation.daysOverdue} 天）` : ''}
                ，正在等协助者判定是否转正。系统不会自动转正，这一刀由人下。
              </p>
            )}
            {application.probation.stage === 'PASSED' && (
              <p className="text-[13px] leading-7 text-jade">
                观察期已结束，你已转正。
                {application.probation.decidedAt && (
                  <span className="text-text-muted">
                    {' '}（<TimeDisplay iso={application.probation.decidedAt} /> 判定）
                  </span>
                )}
              </p>
            )}
            {application.probation.stage === 'FAILED' && (
              <p className="text-[13px] leading-7 text-cinnabar">
                观察期未通过，本次准入资格已失效。如需再次申请，请联系协助者。
              </p>
            )}
          </div>
        </section>
      )}

      {/* 行动卡：深墨底承托「现在能不能点」，与纸面卡拉开层级 */}
      <section className="mb-4 overflow-hidden rounded-lg bg-indigo px-6 py-5 text-rice-50">
        {!currentChecked && <p className="text-xs text-rice-50/70">正在检查是否有进行中的考试…</p>}

        {currentChecked && !currentSession && !paper && (
          <div className="flex flex-wrap items-center justify-between gap-4">
            <div className="min-w-0">
              <p className="text-[11px] tracking-[0.18em] text-rice-50/60">进行中的考核</p>
              <p className="mt-1.5 font-display text-lg">当前没有进行中的考试</p>
              <p className="mt-1 text-xs leading-relaxed text-rice-50/75">
                {retakeBlocked
                  ? '上一次考核没通过，要等管理员放行后才能重考 —— 现在点也不会发卷。'
                  : '初筛通过后即可发卷；交卷先自动判分，需要人工复核的题目由管理员或协助者批阅。'}
              </p>
            </div>
            <button
              type="button"
              onClick={() => void startExam()}
              disabled={starting || retakeBlocked}
              title={retakeBlocked ? '这次没通过，要等管理员放行才能重考' : undefined}
              className="shrink-0 rounded-md bg-rice-50 px-5 py-2 font-display text-sm text-indigo transition-opacity hover:opacity-90 disabled:opacity-40"
            >
              {starting ? '正在创建…' : '开始考试'}
            </button>
          </div>
        )}

        {currentSession && !paper && (
          <div className="flex flex-wrap items-center justify-between gap-4">
            {/* 2026-12-08：原来这里又写一遍「进行中的考核 + 卷名」，与上方考籍登记表右栏
                的标题完全重复。行动卡只留「什么时候开始/截止 + 按钮」，标题交给上面那张表。 */}
            <div className="min-w-0">
              <p className="text-[11px] tracking-[0.18em] text-rice-50/60">答题窗口</p>
              <p className="mt-1.5 font-display text-lg">
                开始于 <TimeDisplay iso={currentSession.createdAt} />
              </p>
              <p className="mt-1 text-xs text-rice-50/75">
                {currentSession.expiresAt
                  ? <>截止 <TimeDisplay iso={currentSession.expiresAt} /> · 到点自动收卷</>
                  : '不限时，交卷为止'}
              </p>
            </div>
            <div className="flex shrink-0 items-center gap-2">
              <StatusPill status={currentSession.status} />
              <button
                type="button"
                onClick={() => void openPaper(currentSession.sessionId)}
                className="rounded-md bg-rice-50 px-5 py-2 font-display text-sm text-indigo transition-opacity hover:opacity-90"
              >
                继续答题
              </button>
            </div>
          </div>
        )}

        {examError && <p className="mt-3 text-xs text-cinnabar">{examError}</p>}
        {examNotice && (
          <p role="status" className="mt-3 rounded-md bg-rice-50/15 px-3 py-2 text-xs text-rice-50">
            {examNotice}
          </p>
        )}

        {paper && currentSession && (
          <div className="panel-ink mt-3 p-4">
            <div className="flex items-start justify-between gap-3">
              <div>
                <h3 className="font-display text-sm text-ochre">
                  答题 · {currentSession.title ?? currentSession.direction ?? '准入考核'}
                </h3>
                <p className="mt-1 text-xs text-text-muted">
                  {paper.timeLimitMinutes ? `限时 ${paper.timeLimitMinutes} 分钟` : '不限时'}
                  {paper.passScore != null ? ` · 及格 ${paper.passScore} 分` : ''}
                  {' · '}共 {paperQuestions.length} 题
                </p>
              </div>
              <button
                type="button"
                onClick={() => setPaper(null)}
                className="text-xs text-text-secondary underline hover:text-text-primary"
              >
                收起
              </button>
            </div>

            {examBusy && <LoadingState />}

            {!examBusy && paperQuestions.length === 0 && (
              <EmptyState
                title="这份试卷还没有题目"
                text="模板可能还没发布题目，请联系管理员确认后再开始考试。"
              />
            )}

            <div className="mt-3 space-y-4">
              {paperQuestions.map((question, index) => {
                const value = answers[question.questionId] ?? { selectedOptionIds: [], textAnswer: '' }
                const isShort = question.type === 'SHORT_TEXT'
                const multiple = question.type === 'MULTIPLE_CHOICE'
                return (
                  <div key={question.questionId} className="rounded-sm border border-ink/20 p-3">
                    <div className="flex items-start justify-between gap-3">
                      <p className="text-sm text-text-primary">
                        {index + 1}. {question.stem ?? '题干缺失'}
                      </p>
                      <span className="shrink-0 text-[11px] text-text-muted">
                        {QUESTION_TYPE_LABELS[question.type ?? ''] ?? question.type ?? '题目'} · {question.score ?? 0} 分
                      </span>
                    </div>

                    {isShort ? (
                      <textarea
                        value={value.textAnswer}
                        onChange={(event) => {
                          const textAnswer = event.target.value
                          setAnswers((current) => ({
                            ...current,
                            [question.questionId]: { ...value, textAnswer },
                          }))
                          setExamError('')
                        }}
                        rows={4}
                        maxLength={2000}
                        aria-label={`第 ${index + 1} 题作答`}
                        placeholder="写下你的答案（可保存草稿，交卷前都能改）"
                        className="mt-2 w-full rounded-md border border-ink-600 bg-surface-dark px-3 py-2 text-sm text-text-primary outline-none focus:border-indigo"
                      />
                    ) : (
                      <div className="mt-2 space-y-1">
                        {(question.options ?? []).map((option) => (
                          <label
                            key={option.optionId}
                            className="flex items-start gap-2 text-sm text-text-secondary"
                          >
                            <input
                              type={multiple ? 'checkbox' : 'radio'}
                              name={`exam-${question.questionId}`}
                              checked={value.selectedOptionIds.includes(option.optionId)}
                              onChange={() => toggleOption(question.questionId, option.optionId, multiple)}
                              className="mt-1"
                            />
                            <span>{option.text ?? option.optionId}</span>
                          </label>
                        ))}
                        {(question.options ?? []).length === 0 && (
                          <p className="text-xs text-text-muted">这道题还没有选项，请联系管理员。</p>
                        )}
                      </div>
                    )}
                  </div>
                )
              })}
            </div>

            <div className="mt-4 flex flex-wrap items-center gap-3 border-t border-ink/20 pt-3">
              <button
                type="button"
                onClick={() => void saveDraft()}
                disabled={examBusy || submittingPaper}
                className="rounded-full bg-ink-700 px-4 py-1.5 text-xs text-text-secondary transition-colors hover:text-text-primary disabled:opacity-50"
              >
                保存草稿
              </button>
              <button
                type="button"
                onClick={() => void submitPaper()}
                disabled={examBusy || submittingPaper}
                className="rounded-full bg-ochre/12 px-4 py-1.5 text-xs font-medium text-ochre transition-colors hover:bg-ochre/20 disabled:opacity-50"
              >
                {submittingPaper ? '提交中…' : '提交试卷'}
              </button>
              <span className="text-xs text-text-muted">
                已答 {answeredCount} / {paperQuestions.length} 题。交卷后不能再修改，未批阅的简答题会进入人工阅卷。
              </span>
            </div>
          </div>
        )}
      </section>

      <div className="grid gap-3 lg:grid-cols-[1fr_340px]">
        <section className="panel-ink p-5">
          <h2 className="font-display text-sm text-indigo">考试须知</h2>
          <ol className="mt-3 space-y-2.5">
            {[
              ['一', '时长与题量以卷面为准，自发卷起计时；中途离开、断线都不暂停。'],
              ['二', '在线作答，一次交卷，交卷后不能修改；没作答的题按 0 分计。'],
              ['三', '客观题自动判分，主观题由管理员或协助者复核后出结果。'],
              ['四', '未通过可看批阅意见；重考要等管理员放行，放行后即可再考。'],
            ].map(([no, text]) => (
              <li key={no} className="flex gap-3 text-xs leading-7 text-text-secondary">
                <span className="shrink-0 font-display text-ochre">{no}</span>
                <span>{text}</span>
              </li>
            ))}
          </ol>
          <p className="mt-3 rounded-md bg-cinnabar/[0.07] px-3 py-2 text-[11px] leading-relaxed text-cinnabar">
            作弊、代考、泄露题目的，本次成绩作废，并按服规处理。
          </p>
          <div className="mt-4 flex items-center justify-between gap-3 border-t border-ink/10 pt-3">
            <span className="text-[11px] text-text-muted">还没提交入服申请？</span>
            <Link
              to={ROUTES.ONBOARDING}
              className="font-display text-xs text-indigo underline-offset-2 hover:underline"
            >
              去填「入服申请」→
            </Link>
          </div>
        </section>

        <section className="panel-ink p-4">
          <h2 className="mb-3 flex items-baseline justify-between gap-2 font-display text-sm text-indigo">
            我的考核记录
            {data?.total ? <em className="font-sans text-[11px] not-italic text-text-muted">共 {data.total} 场</em> : null}
          </h2>
        {loading && <LoadingState />}

        {!loading && listError && (
          <ErrorState
            message={
              listError.code === 41000 || listError.code === 41001 || listError.code === 41002
                ? '登录状态已失效，请重新登录后再看考核记录。'
                : listError.code < 0
                  ? '网络异常，请检查连接后重试'
                  : describeApiError(listError.code, listError.message)
            }
            onRetry={
              listError.code === 41000 || listError.code === 41001 || listError.code === 41002
                ? undefined
                : () => run(() => getMyExamSessions({ page, pageSize }))
            }
          />
        )}

        {!loading && !listError && !data?.items?.length && (
          <EmptyState
            title="还没有考核记录"
            text="开始一场考核并交卷后，这里会显示判分结果与批阅意见。"
            action={
              <Link to={ROUTES.MY_EXAMS} className="text-xs text-ochre underline-offset-2 hover:underline">
                回到页面顶部开始考试
              </Link>
            }
          />
        )}

        {!loading && !listError && data?.items?.map((session) => (
          <SessionRow key={session.sessionId} session={session} />
        ))}

        {!loading && !listError && data && data.total > pageSize && (
          <Pagination page={page} pageSize={pageSize} total={data.total} onChange={goTo} />
        )}
        </section>
      </div>

      {reviewFeedback && (
        <div
          role="status"
          className={`panel-ink mb-4 px-4 py-3 text-sm ${reviewFeedback.tone === 'warn' ? 'text-cinnabar' : 'text-jade'}`}
        >
          {reviewFeedback.text}
        </div>
      )}

      {isReviewer && (
        <>
          {reviewTargetId && (
            <section className="panel-ink mb-4 p-4">
              <div className="flex items-start justify-between gap-3">
                <div>
                  <h2 className="font-display text-sm text-ochre">人工阅卷</h2>
                  <p className="mt-1 text-xs text-text-muted">
                    {reviewDetail?.displayNameSnapshot ?? '考生'} · 试卷 {reviewTargetId.slice(0, 8)}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={closeReview}
                  className="rounded-full bg-ink-700 px-3 py-1 text-xs text-text-secondary hover:text-text-primary"
                >
                  关闭
                </button>
              </div>

              {reviewLoading && <LoadingState />}
              {reviewError && <p className="mt-3 text-sm text-cinnabar">{reviewError}</p>}

              {reviewDetail && (
                <>
                  <div className="mt-3 flex flex-wrap gap-4 text-xs text-text-muted">
                    <span>客观题得分 <strong className="text-text-primary">{objectiveScore}</strong></span>
                    <span>简答题得分 <strong className="text-text-primary">{manualTotal}</strong></span>
                    <span>
                      合计 <strong className="text-text-primary">{totalScore}</strong>
                      {passScore != null ? ` / 及格 ${passScore}` : ''}
                    </span>
                  </div>

                  {!canReview && (
                    <p className="mt-3 rounded-sm bg-ink-700/60 px-3 py-2 text-xs text-text-secondary">
                      协助者可以查看试卷与评分标准；阅卷结果由 ADMIN 或 OWNER 提交。
                    </p>
                  )}

                  <div className="mt-4 space-y-4">
                    {questions.map((question, index) => {
                      const answer = answerMap.get(question.questionId)
                      const isShort = question.type === 'SHORT_TEXT'
                      return (
                        <div key={question.questionId} className="rounded-sm border border-ink/20 p-3">
                          <div className="flex items-start justify-between gap-3">
                            <p className="text-sm text-text-primary">
                              {index + 1}. {question.stem ?? '题干缺失'}
                            </p>
                            <span className="shrink-0 text-[11px] text-text-muted">
                              {QUESTION_TYPE_LABELS[question.type ?? ''] ?? question.type ?? '题目'} · {question.score ?? 0} 分
                            </span>
                          </div>

                          {isShort ? (
                            <>
                              <div className="mt-2 rounded-sm bg-ink-700/60 p-2">
                                <p className="text-[11px] text-text-muted">考生作答</p>
                                <p className="mt-1 whitespace-pre-wrap text-sm text-text-primary">{answerText(answer)}</p>
                              </div>
                              {question.referenceAnswer && (
                                <div className="mt-2 rounded-sm bg-ink-700/40 p-2">
                                  <p className="text-[11px] text-text-muted">参考答案</p>
                                  <p className="mt-1 whitespace-pre-wrap text-sm text-text-secondary">{question.referenceAnswer}</p>
                                </div>
                              )}
                              <label className="mt-2 flex items-center gap-2 text-xs text-text-muted">
                                得分
                                <input
                                  type="number"
                                  min={0}
                                  max={question.score ?? 0}
                                  step={1}
                                  value={scores[question.questionId] ?? ''}
                                  onChange={(event) => {
                                    setScores((current) => ({ ...current, [question.questionId]: event.target.value }))
                                    setReviewActionError('')
                                  }}
                                  disabled={!canReview}
                                  className="w-20 rounded-md border border-ink-600 bg-surface-dark px-2 py-1 text-sm text-text-primary outline-none focus:border-indigo disabled:opacity-50"
                                />
                                <span>/ {question.score ?? 0}</span>
                              </label>
                            </>
                          ) : (
                            <div className="mt-2 text-xs text-text-muted">
                              <p>考生选择：{answerText(answer)}</p>
                              {question.correctOptionIds?.length ? (
                                <p className="mt-1">
                                  正确答案：{question.correctOptionIds.map((id) => optionText(question, id)).join('、')}
                                  <span className={`ml-2 ${objectiveCorrect(question, answer) ? 'text-jade' : 'text-cinnabar'}`}>
                                    {objectiveCorrect(question, answer) ? '得分' : '未得分'}
                                  </span>
                                </p>
                              ) : null}
                            </div>
                          )}
                        </div>
                      )
                    })}
                  </div>

                  {canReview && (
                    <div className="mt-4 border-t border-ink/20 pt-4">
                      <div className="flex flex-wrap items-center gap-4 text-sm">
                        <span className="text-xs text-text-muted">阅卷结果</span>
                        {(['PASSED', 'FAILED'] as const).map((value) => (
                          <label key={value} className="flex items-center gap-1 text-xs text-text-primary">
                            <input
                              type="radio"
                              name="review-result"
                              value={value}
                              checked={reviewResult === value}
                              onChange={() => setReviewResult(value)}
                            />
                            {value === 'PASSED' ? '通过' : '未通过'}
                          </label>
                        ))}
                        {reviewResult === 'PASSED' && passScore != null && totalScore < passScore && (
                          <span className="text-xs text-cinnabar">总分未达到及格线，提交后会记为未通过。</span>
                        )}
                      </div>

                      <label className="mt-3 block text-xs text-text-muted">
                        评语（考生可见）
                        <textarea
                          value={publicComment}
                          onChange={(event) => { setPublicComment(event.target.value); setReviewActionError('') }}
                          rows={3}
                          maxLength={1000}
                          className="mt-1 w-full rounded-md border border-ink-600 bg-surface-dark px-3 py-2 text-sm text-text-primary outline-none focus:border-indigo"
                        />
                      </label>

                      <label className="mt-2 block text-xs text-text-muted">
                        内部备注（仅管理员可见，可不填）
                        <textarea
                          value={internalNote}
                          onChange={(event) => setInternalNote(event.target.value)}
                          rows={2}
                          maxLength={1000}
                          className="mt-1 w-full rounded-md border border-ink-600 bg-surface-dark px-3 py-2 text-sm text-text-primary outline-none focus:border-indigo"
                        />
                      </label>

                      {reviewActionError && <p className="mt-2 text-xs text-cinnabar">{reviewActionError}</p>}

                      <button
                        type="button"
                        onClick={() => void submitReview()}
                        disabled={reviewSubmitting}
                        className="mt-3 rounded-full bg-ochre/12 px-5 py-1.5 text-xs font-medium text-ochre transition-colors hover:bg-ochre/20 disabled:opacity-50"
                      >
                        {reviewSubmitting ? '提交中…' : '提交阅卷'}
                      </button>
                    </div>
                  )}

                  {canApproveRetake && reviewDetail?.result === 'FAILED' && (
                    <div className="mt-4 border-t border-ink/20 pt-4">
                      <p className="text-xs text-text-muted">重考放行</p>
                      <p className="mt-1 text-xs text-text-secondary">
                        {reviewDetail.retakeAuthorized
                          ? '已放行。考生可以再开一次卷，交卷后会回到待批阅队列。'
                          : '这份卷子没过。按现在的规矩，考生自己开不出新卷，得先放行。'}
                      </p>
                      {!reviewDetail.retakeAuthorized && (
                        <button
                          type="button"
                          onClick={() => void approveRetake()}
                          disabled={retakeSubmitting}
                          className="mt-2 rounded-full bg-ochre/12 px-5 py-1.5 text-xs font-medium text-ochre transition-colors hover:bg-ochre/20 disabled:opacity-50"
                        >
                          {retakeSubmitting ? '放行中…' : '放行重考'}
                        </button>
                      )}
                      {retakeNote && <p className="mt-2 text-xs text-text-secondary">{retakeNote}</p>}
                    </div>
                  )}
                </>
              )}
            </section>
          )}

          <section>
            <h2 className="mb-2 font-display text-sm text-ochre">
              待批阅的新人试卷{pending?.items?.length ? `（${pending.items.length}）` : ''}
            </h2>
            {pendingLoading && <LoadingState />}
            {!pendingLoading && !pending?.items?.length && <EmptyState text="没有待批阅的试卷" />}
            {pending?.items?.map((session) => (
              <SessionRow
                key={session.sessionId}
                session={session}
                showCandidate
                onReview={canReview ? () => void openReview(session.sessionId) : undefined}
              />
            ))}
            {!canReview && pending?.items?.length ? (
              <p className="mt-2 text-xs text-text-muted">协助者可以查看待批阅队列；阅卷结果由 ADMIN 或 OWNER 提交。</p>
            ) : null}
          </section>
        </>
      )}
      </div>
    </PageLayout>
  )
}
